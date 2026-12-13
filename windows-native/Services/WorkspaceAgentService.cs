using System.Diagnostics;
using System.IO;
using System.Text;
using System.Text.RegularExpressions;

namespace Chase.Windows.Services;

public sealed record AgentStepResult(bool HasTools, string Output);

public sealed class WorkspaceAgentService
{
    private const int MaxFilesPerTurn = 10;
    private const int MaxFileBytes = 512 * 1024;
    private const int MaxCommandsPerTurn = 6;
    private const int MaxReadBytes = 128 * 1024;
    private const int MaxSearchFiles = 2000;
    private const int MaxSearchBytes = 4 * 1024 * 1024;
    private const int MaxCommandOutputChars = 32000;
    private static readonly Regex FileBlock = new(@"<CHASE_FILE\s+path=""([^""]+)"">\r?\n([\s\S]*?)</CHASE_FILE>", RegexOptions.Compiled);
    private static readonly Regex CommandBlock = new(@"<CHASE_COMMAND\s+name=""([^""]+)""\s+args=""([^""]*)""\s*/>", RegexOptions.Compiled);
    private static readonly Regex ReadBlock = new(@"<CHASE_WORKSPACE_READ\s+path=""([^""]+)""\s*/>", RegexOptions.Compiled);
    private static readonly Regex ListBlock = new(@"<CHASE_WORKSPACE_LIST\s+path=""([^""]*)""\s*/>", RegexOptions.Compiled);
    private static readonly Regex SearchBlock = new(@"<CHASE_WORKSPACE_SEARCH\s+query=""([^""]+)""\s*/>", RegexOptions.Compiled);

    public string WorkspacePath { get; set; } = string.Empty;

    public async Task<AgentStepResult> ExecuteAsync(string response, CancellationToken cancellationToken)
    {
        var files = FileBlock.Matches(response).Cast<Match>().ToArray();
        var commands = CommandBlock.Matches(response).Cast<Match>().ToArray();
        var reads = ReadBlock.Matches(response).Cast<Match>().ToArray();
        var lists = ListBlock.Matches(response).Cast<Match>().ToArray();
        var searches = SearchBlock.Matches(response).Cast<Match>().ToArray();
        if (files.Length + commands.Length + reads.Length + lists.Length + searches.Length == 0)
            return new(false, string.Empty);
        if (string.IsNullOrWhiteSpace(WorkspacePath) || !Directory.Exists(WorkspacePath))
            throw new InvalidOperationException("A CHASE eszközhívást adott ki, de nincs kiválasztva elérhető munkamappa.");
        if (files.Length > MaxFilesPerTurn) throw new InvalidOperationException("Egy lépésben legfeljebb 10 fájl módosítható.");
        if (commands.Length > MaxCommandsPerTurn) throw new InvalidOperationException("Egy lépésben legfeljebb 6 fejlesztői parancs futtatható.");
        if (reads.Length > 6 || lists.Length > 4 || searches.Length > 2)
            throw new InvalidOperationException("Olvasási korlát: legfeljebb 6 fájl, 4 mappalista és 2 keresés lépésenként.");

        var results = new List<string>();
        foreach (var list in lists) results.Add(ListWorkspace(list.Groups[1].Value));
        foreach (var read in reads) results.Add(ReadWorkspaceFile(read.Groups[1].Value));
        foreach (var search in searches) results.Add(SearchWorkspace(search.Groups[1].Value, cancellationToken));
        if (files.Length > 0) results.Add(ApplyFiles(files));
        foreach (var command in commands)
            results.Add(await RunCommandAsync(command.Groups[1].Value, command.Groups[2].Value, cancellationToken));
        return new(true, string.Join("\n\n", results));
    }

    private string ListWorkspace(string relative)
    {
        var directory = ResolveWorkspacePath(relative, allowRoot: true);
        if (!Directory.Exists(directory)) throw new DirectoryNotFoundException("A megadott munkaterületi mappa nem található.");
        RejectReparsePoint(directory);
        var entries = new List<string>();
        foreach (var entry in Directory.EnumerateFileSystemEntries(directory).Take(1000))
        {
            var name = Path.GetFileName(entry);
            if (IsExcludedPath(name)) continue;
            var attributes = File.GetAttributes(entry);
            if ((attributes & FileAttributes.ReparsePoint) != 0) continue;
            var kind = (attributes & FileAttributes.Directory) != 0 ? "[mappa]" : "[fájl]";
            entries.Add($"{kind} {Path.GetRelativePath(Path.GetFullPath(WorkspacePath), entry).Replace('\\', '/')}");
            if (entries.Count == 200) break;
        }
        return $"Mappatartalom ({(string.IsNullOrEmpty(relative) ? "." : relative)}):\n" +
            (entries.Count == 0 ? "(üres vagy csak kizárt elemeket tartalmaz)" : string.Join("\n", entries)) +
            (entries.Count == 200 ? "\n… a lista 200 elemnél csonkolva." : string.Empty);
    }

    private string ReadWorkspaceFile(string relative)
    {
        var path = ResolveWorkspacePath(relative, allowRoot: false);
        if (!File.Exists(path)) throw new FileNotFoundException("A munkaterületi fájl nem található.");
        RejectPathAncestors(path);
        if (IsExcludedPath(Path.GetFileName(path))) throw new InvalidOperationException("Ez a fájl biztonsági okból nem olvasható az agenttel.");
        var info = new FileInfo(path);
        if (info.Length > MaxReadBytes) throw new InvalidOperationException("Egy fájlból legfeljebb 128 KB olvasható be egy lépésben.");
        var bytes = File.ReadAllBytes(path);
        if (bytes.Contains((byte)0)) throw new InvalidOperationException("Bináris fájlt az agent nem olvas be.");
        try
        {
            var content = new UTF8Encoding(false, true).GetString(bytes);
            return $"Fájl: {relative}\n{content}";
        }
        catch (DecoderFallbackException)
        {
            throw new InvalidOperationException("A fájl nem érvényes UTF-8 szöveg.");
        }
    }

    private string SearchWorkspace(string query, CancellationToken cancellationToken)
    {
        query = query.Trim();
        if (query.Length is < 2 or > 100) throw new InvalidOperationException("A keresőkifejezés 2–100 karakteres legyen.");
        var root = Path.GetFullPath(WorkspacePath);
        RejectReparsePoint(root);
        var pending = new Stack<string>();
        pending.Push(root);
        var matches = new List<string>();
        var scannedFiles = 0;
        var scannedBytes = 0;
        var truncated = false;
        while (pending.Count > 0 && scannedFiles < MaxSearchFiles && scannedBytes < MaxSearchBytes && matches.Count < 60)
        {
            cancellationToken.ThrowIfCancellationRequested();
            var directory = pending.Pop();
            IEnumerable<string> entries;
            try { entries = Directory.EnumerateFileSystemEntries(directory).ToArray(); }
            catch (IOException) { continue; }
            catch (UnauthorizedAccessException) { continue; }
            foreach (var entry in entries)
            {
                cancellationToken.ThrowIfCancellationRequested();
                FileAttributes attributes;
                try { attributes = File.GetAttributes(entry); }
                catch (IOException) { continue; }
                catch (UnauthorizedAccessException) { continue; }
                if ((attributes & FileAttributes.ReparsePoint) != 0) continue;
                var name = Path.GetFileName(entry);
                if (IsExcludedPath(name)) continue;
                if ((attributes & FileAttributes.Directory) != 0)
                {
                    pending.Push(entry);
                    continue;
                }
                scannedFiles++;
                if (scannedFiles > MaxSearchFiles) { truncated = true; break; }
                try
                {
                    var info = new FileInfo(entry);
                    if (info.Length > MaxReadBytes || scannedBytes + info.Length > MaxSearchBytes) { truncated = true; continue; }
                    var bytes = File.ReadAllBytes(entry);
                    scannedBytes += bytes.Length;
                    if (bytes.Contains((byte)0)) continue;
                    var content = new UTF8Encoding(false, true).GetString(bytes);
                    var lines = content.Split('\n');
                    for (var index = 0; index < lines.Length && matches.Count < 60; index++)
                    {
                        if (lines[index].Contains(query, StringComparison.OrdinalIgnoreCase))
                        {
                            var line = lines[index].Trim();
                            if (line.Length > 240) line = line[..240] + "…";
                            matches.Add($"{Path.GetRelativePath(root, entry).Replace('\\', '/') }:{index + 1}: {line}");
                        }
                    }
                }
                catch (IOException) { }
                catch (UnauthorizedAccessException) { }
                catch (DecoderFallbackException) { }
                if (matches.Count >= 60) { truncated = true; break; }
            }
        }
        if (pending.Count > 0 || scannedFiles >= MaxSearchFiles || scannedBytes >= MaxSearchBytes) truncated = true;
        return $"Munkaterületi keresés: \"{query}\" · átvizsgált fájlok: {Math.Min(scannedFiles, MaxSearchFiles)} · találatok: {matches.Count}\n" +
            (matches.Count == 0 ? "Nincs találat a beolvasott szövegfájlokban." : string.Join("\n", matches)) +
            (truncated ? "\nA keresés biztonsági korlát miatt részleges." : string.Empty);
    }

    private string ResolveWorkspacePath(string relative, bool allowRoot)
    {
        var root = Path.GetFullPath(WorkspacePath);
        RejectReparsePoint(root);
        if (string.IsNullOrWhiteSpace(relative))
        {
            if (allowRoot) return root;
            throw new InvalidOperationException("A fájl relatív útvonala kötelező.");
        }
        ValidateRelativePath(relative);
        if (relative.Split('/').Any(IsExcludedPath))
            throw new InvalidOperationException("A megadott útvonal kizárt biztonsági vagy generált elemet tartalmaz.");
        var target = Path.GetFullPath(Path.Combine(root, relative.Replace('/', Path.DirectorySeparatorChar)));
        var relativeToRoot = Path.GetRelativePath(root, target);
        if (Path.IsPathRooted(relativeToRoot) || relativeToRoot == ".." ||
            relativeToRoot.StartsWith(".." + Path.DirectorySeparatorChar, StringComparison.Ordinal))
            throw new InvalidOperationException("Az útvonal kilépne a kiválasztott munkamappából.");
        RejectPathAncestors(target);
        return target;
    }

    private void RejectPathAncestors(string path)
    {
        var root = Path.GetFullPath(WorkspacePath);
        var cursor = path;
        while (!string.Equals(cursor, root, StringComparison.OrdinalIgnoreCase))
        {
            if (File.Exists(cursor) || Directory.Exists(cursor)) RejectReparsePoint(cursor);
            cursor = Path.GetDirectoryName(cursor) ?? root;
        }
    }

    private static bool IsExcludedPath(string name)
    {
        var lower = name.ToLowerInvariant();
        return lower is ".git" or ".chase-backups" or "node_modules" or "bin" or "obj" or ".vs" or
            ".env" or "secrets.json" or "credentials.json" or "id_rsa" or "id_ed25519" ||
            lower.StartsWith(".env.") || lower.EndsWith(".pem") || lower.EndsWith(".key") ||
            lower.EndsWith(".p12") || lower.EndsWith(".jks") || lower.EndsWith(".keystore");
    }

    private string ApplyFiles(Match[] matches)
    {
        var root = Path.GetFullPath(WorkspacePath);
        RejectReparsePoint(root);
        var changes = new List<(string Path, string Relative, byte[] Content, byte[]? Original)>();
        foreach (var match in matches)
        {
            var relative = match.Groups[1].Value.Trim();
            ValidateRelativePath(relative);
            var target = ResolveWorkspacePath(relative, allowRoot: false);
            var name = Path.GetFileName(target);
            if (IsExcludedPath(name))
                throw new InvalidOperationException("A munkaterület-ügynök nem módosíthat titok-, kulcs- vagy kizárt mappa fájlokat.");
            var bytes = new UTF8Encoding(false, true).GetBytes(match.Groups[2].Value.TrimEnd('\r', '\n'));
            if (bytes.Length > MaxFileBytes) throw new InvalidOperationException("Egy fájl legfeljebb 512 KB lehet.");
            if (bytes.Contains((byte)0)) throw new InvalidOperationException("Bináris fájl nem írható automatikusan.");
            if (changes.Any(x => string.Equals(x.Path, target, StringComparison.OrdinalIgnoreCase)))
                throw new InvalidOperationException("Ugyanaz a fájl többször szerepel a módosítások között.");

            byte[]? original = null;
            if (File.Exists(target))
            {
                RejectPathAncestors(target);
                original = File.ReadAllBytes(target);
                if (original.Length > MaxFileBytes || original.Contains((byte)0))
                    throw new InvalidOperationException("A meglévő fájl túl nagy vagy bináris; nem írjuk felül.");
            }
            changes.Add((target, relative, bytes, original));
        }

        // Prepare every backup and temporary file before replacing anything.
        var backupBase = Path.Combine(root, ".chase-backups");
        if (Directory.Exists(backupBase)) RejectReparsePoint(backupBase);
        Directory.CreateDirectory(backupBase);
        RejectReparsePoint(backupBase);
        var backupRoot = Path.Combine(backupBase, DateTime.UtcNow.ToString("yyyyMMdd-HHmmss-fff"));
        var staged = new List<(string Target, string Temp)>();
        var applied = new List<(string Target, byte[]? Original)>();
        try
        {
            foreach (var change in changes)
            {
                Directory.CreateDirectory(Path.GetDirectoryName(change.Path)!);
                RejectPathAncestors(change.Path);
                if (change.Original is not null)
                {
                    var backup = Path.Combine(backupRoot, change.Relative.Replace('/', Path.DirectorySeparatorChar)) + ".bak";
                    Directory.CreateDirectory(Path.GetDirectoryName(backup)!);
                    File.WriteAllBytes(backup, change.Original);
                }
                var temp = change.Path + ".chase-tmp";
                if (File.Exists(temp)) throw new IOException("Egy korábbi ideiglenes CHASE fájl már létezik: " + change.Relative);
                File.WriteAllBytes(temp, change.Content);
                staged.Add((change.Path, temp));
            }

            foreach (var item in staged)
            {
                var original = changes.First(change => string.Equals(change.Path, item.Target, StringComparison.OrdinalIgnoreCase)).Original;
                File.Move(item.Temp, item.Target, true);
                applied.Add((item.Target, original));
            }
        }
        catch (Exception applyError)
        {
            var rollbackErrors = new List<string>();
            foreach (var item in applied.AsEnumerable().Reverse())
            {
                try
                {
                    if (item.Original is null) File.Delete(item.Target);
                    else
                    {
                        var rollbackTemp = item.Target + ".chase-rollback";
                        File.WriteAllBytes(rollbackTemp, item.Original);
                        File.Move(rollbackTemp, item.Target, true);
                    }
                }
                catch (Exception rollbackError)
                {
                    rollbackErrors.Add(Path.GetFileName(item.Target) + ": " + rollbackError.Message);
                }
            }
            foreach (var item in staged)
            {
                try { if (File.Exists(item.Temp)) File.Delete(item.Temp); } catch { }
            }
            var detail = rollbackErrors.Count == 0
                ? "A részleges módosításokat visszaállítottuk."
                : "FIGYELEM: néhány fájl visszaállítása nem sikerült: " + string.Join("; ", rollbackErrors);
            throw new IOException("A fájlmódosítási tranzakció megszakadt. " + detail + " Eredeti hiba: " + applyError.Message, applyError);
        }

        var updated = changes.Count(change => change.Original is not null);
        var created = changes.Count - updated;
        return $"Fájlmódosítások kész: {created} új, {updated} frissített fájl. A módosítások előkészítve, biztonsági mentések: .chase-backups.";
    }

    private static void RejectReparsePoint(string path)
    {
        if ((File.GetAttributes(path) & FileAttributes.ReparsePoint) != 0)
            throw new InvalidOperationException("Szimbolikus linket vagy reparse pointot a CHASE nem kezel automatikusan.");
    }

    private static void ValidateRelativePath(string path)
    {
        if (string.IsNullOrWhiteSpace(path) || path.Length > 240 || Path.IsPathRooted(path) ||
            path.Contains(':') || path.Contains('\0') || path.Contains('\\') ||
            path.Split('/').Any(part => string.IsNullOrWhiteSpace(part) || part is "." or ".." || part.Equals(".git", StringComparison.OrdinalIgnoreCase)))
            throw new InvalidOperationException("Csak biztonságos, relatív munkaterületi fájlútvonal használható.");
    }

    private async Task<string> RunCommandAsync(string name, string rawArguments, CancellationToken cancellationToken)
    {
        var args = Regex.Matches(rawArguments, @"""([^""]*)""|([^\s]+)")
            .Cast<Match>().Select(m => m.Groups[1].Success ? m.Groups[1].Value : m.Groups[2].Value).ToArray();
        if (!IsAllowed(name, args))
            throw new InvalidOperationException("Ez a parancs nincs az engedélyezett build/test listán.");

        var start = new ProcessStartInfo
        {
            WorkingDirectory = Path.GetFullPath(WorkspacePath),
            UseShellExecute = false,
            RedirectStandardOutput = true,
            RedirectStandardError = true,
            CreateNoWindow = true
        };
        if (OperatingSystem.IsWindows() && name is "npm" or "flutter" or "gradle" or "mvn")
        {
            // These tools are commonly installed as .cmd/.bat launchers on Windows.
            // The command and every argument are fixed by IsAllowed; arbitrary shell input is never accepted.
            start.FileName = Environment.GetEnvironmentVariable("ComSpec") ?? "cmd.exe";
            start.ArgumentList.Add("/d");
            start.ArgumentList.Add("/s");
            start.ArgumentList.Add("/c");
            var launcher = name switch { "npm" => "npm.cmd", "flutter" => "flutter.bat", "gradle" => "gradle.bat", _ => "mvn.cmd" };
            start.ArgumentList.Add(launcher + " " + string.Join(" ", args));
        }
        else
        {
            start.FileName = name;
            foreach (var arg in args) start.ArgumentList.Add(arg);
        }

        using var process = new Process { StartInfo = start };
        try
        {
            if (!process.Start()) throw new InvalidOperationException("A fejlesztői parancs nem indult el.");
        }
        catch (System.ComponentModel.Win32Exception error)
        {
            throw new InvalidOperationException($"A(z) {name} nem található. Telepítsd, majd ellenőrizd a PATH beállítást. {error.Message}");
        }

        using var timeout = CancellationTokenSource.CreateLinkedTokenSource(cancellationToken);
        timeout.CancelAfter(TimeSpan.FromMinutes(8));
        var stdoutTask = ReadTailAsync(process.StandardOutput, MaxCommandOutputChars / 2, timeout.Token);
        var stderrTask = ReadTailAsync(process.StandardError, MaxCommandOutputChars / 2, timeout.Token);
        try { await process.WaitForExitAsync(timeout.Token); }
        catch (OperationCanceledException)
        {
            try { process.Kill(true); } catch { }
            throw;
        }
        var stdout = await stdoutTask;
        var stderr = await stderrTask;
        var combined = (stdout + "\n" + stderr).Trim();
        if (combined.Length > MaxCommandOutputChars) combined = combined[^MaxCommandOutputChars..];
        return $"Parancs: {name} {string.Join(" ", args)}\nKilépési kód: {process.ExitCode}\n{combined}";
    }

    private static async Task<string> ReadTailAsync(StreamReader reader, int maxChars, CancellationToken cancellationToken)
    {
        var retained = new StringBuilder(maxChars);
        var buffer = new char[2048];
        while (true)
        {
            var count = await reader.ReadAsync(buffer.AsMemory(0, buffer.Length), cancellationToken);
            if (count == 0) break;
            retained.Append(buffer, 0, count);
            if (retained.Length > maxChars)
                retained.Remove(0, retained.Length - maxChars);
        }
        return retained.ToString();
    }

    private static bool IsAllowed(string name, string[] args)
    {
        if (name.Equals("dotnet", StringComparison.OrdinalIgnoreCase))
        {
            if (args.Length < 1 || args[0] is not ("build" or "test" or "restore")) return false;
            if (args.Length == 1) return args[0] == "restore";
            var projectSeen = false;
            var configurationSeen = false;
            for (var index = 1; index < args.Length; index++)
            {
                var argument = args[index];
                if (argument == "--configuration" && !configurationSeen && index + 1 < args.Length && args[index + 1] is "Release" or "Debug")
                {
                    configurationSeen = true;
                    index++;
                    continue;
                }
                if (!projectSeen && !Path.IsPathRooted(argument) && !argument.Split(Path.DirectorySeparatorChar, Path.AltDirectorySeparatorChar).Any(part => part is "." or "..") &&
                    (argument.EndsWith(".sln", StringComparison.OrdinalIgnoreCase) || argument.EndsWith(".csproj", StringComparison.OrdinalIgnoreCase)))
                {
                    projectSeen = true;
                    continue;
                }
                return false;
            }
            return true;
        }
        if (name.Equals("flutter", StringComparison.OrdinalIgnoreCase))
            return args.SequenceEqual(new[] { "analyze" }) || args.SequenceEqual(new[] { "test" }) ||
                args.SequenceEqual(new[] { "build", "apk" }) || args.SequenceEqual(new[] { "pub", "get" });
        if (name.Equals("npm", StringComparison.OrdinalIgnoreCase))
            return args.SequenceEqual(new[] { "test" }) || args.SequenceEqual(new[] { "run", "build" }) ||
                args.SequenceEqual(new[] { "run", "lint" }) || args.SequenceEqual(new[] { "run", "typecheck" }) ||
                args.SequenceEqual(new[] { "run", "check" }) ||
                args.SequenceEqual(new[] { "install", "--no-audit", "--no-fund" }) ||
                args.SequenceEqual(new[] { "ci", "--no-audit", "--no-fund" });
        if (name.Equals("python", StringComparison.OrdinalIgnoreCase))
            return args.SequenceEqual(new[] { "-m", "pytest" }) || args.SequenceEqual(new[] { "-m", "unittest", "discover" });
        if (name.Equals("cargo", StringComparison.OrdinalIgnoreCase))
            return args.SequenceEqual(new[] { "test" }) || args.SequenceEqual(new[] { "build" });
        if (name.Equals("go", StringComparison.OrdinalIgnoreCase))
            return args.SequenceEqual(new[] { "test", "./..." }) || args.SequenceEqual(new[] { "build", "./..." });
        if (name.Equals("gradle", StringComparison.OrdinalIgnoreCase))
            return args.SequenceEqual(new[] { "test" }) || args.SequenceEqual(new[] { "build" }) ||
                args.SequenceEqual(new[] { "check" }) || args.SequenceEqual(new[] { "assembleDebug" }) ||
                args.SequenceEqual(new[] { "assembleRelease" });
        if (name.Equals("mvn", StringComparison.OrdinalIgnoreCase))
            return args.SequenceEqual(new[] { "test" }) || args.SequenceEqual(new[] { "package" }) ||
                args.SequenceEqual(new[] { "verify" }) || args.SequenceEqual(new[] { "compile" });
        if (name.Equals("git", StringComparison.OrdinalIgnoreCase))
        {
            if (args.SequenceEqual(new[] { "status", "--short" }) ||
                args.SequenceEqual(new[] { "diff", "--check" }) ||
                args.SequenceEqual(new[] { "diff", "--stat" }) ||
                args.SequenceEqual(new[] { "diff", "--name-only" }))
                return true;
            if (args.Length == 5 && args[0] == "diff" && args[1] == "--no-ext-diff" &&
                args[2] == "--unified=3" && args[3] == "--")
            {
                var path = args[4];
                return !string.IsNullOrWhiteSpace(path) && !Path.IsPathRooted(path) &&
                    !path.Contains(':') && !path.Contains('\\') &&
                    !path.Split('/').Any(part => string.IsNullOrWhiteSpace(part) || part is "." or ".." || IsExcludedPath(part));
            }
            return false;
        }
        return false;
    }
}
