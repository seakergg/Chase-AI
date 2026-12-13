using System.Diagnostics;
using System.IO;
using System.Text;
using System.Text.RegularExpressions;

namespace Chase.Windows.Services;

public sealed record AgentStepResult(bool HasTools, string Output);

public sealed class WorkspaceAgentService
{
    private const int MaxFilesPerTurn = 5;
    private const int MaxFileBytes = 256 * 1024;
    private const int MaxCommandsPerTurn = 3;
    private static readonly Regex FileBlock = new(@"<CHASE_FILE\s+path=""([^""]+)"">\r?\n([\s\S]*?)</CHASE_FILE>", RegexOptions.Compiled);
    private static readonly Regex CommandBlock = new(@"<CHASE_COMMAND\s+name=""([^""]+)""\s+args=""([^""]*)""\s*/>", RegexOptions.Compiled);

    public string WorkspacePath { get; set; } = string.Empty;

    public async Task<AgentStepResult> ExecuteAsync(string response, CancellationToken cancellationToken)
    {
        var files = FileBlock.Matches(response).Cast<Match>().ToArray();
        var commands = CommandBlock.Matches(response).Cast<Match>().ToArray();
        if (files.Length == 0 && commands.Length == 0) return new(false, string.Empty);
        if (string.IsNullOrWhiteSpace(WorkspacePath) || !Directory.Exists(WorkspacePath))
            throw new InvalidOperationException("A CHASE eszközhívást adott ki, de nincs kiválasztva elérhető munkamappa.");
        if (files.Length > MaxFilesPerTurn) throw new InvalidOperationException("Egy lépésben legfeljebb 5 fájl módosítható.");
        if (commands.Length > MaxCommandsPerTurn) throw new InvalidOperationException("Egy lépésben legfeljebb 3 fejlesztői parancs futtatható.");

        var results = new List<string>();
        if (files.Length > 0) results.Add(ApplyFiles(files));
        foreach (var command in commands)
            results.Add(await RunCommandAsync(command.Groups[1].Value, command.Groups[2].Value, cancellationToken));
        return new(true, string.Join("\n\n", results));
    }

    private string ApplyFiles(Match[] matches)
    {
        var root = Path.GetFullPath(WorkspacePath);
        RejectReparsePoint(root);
        var changes = new List<(string Path, byte[] Content)>();
        foreach (var match in matches)
        {
            var relative = match.Groups[1].Value.Trim();
            ValidateRelativePath(relative);
            var target = Path.GetFullPath(Path.Combine(root, relative));
            if (!target.StartsWith(root + Path.DirectorySeparatorChar, StringComparison.OrdinalIgnoreCase))
                throw new InvalidOperationException("A fájlútvonal kilépne a kiválasztott munkamappából.");
            var cursor = target;
            while (!string.Equals(cursor, root, StringComparison.OrdinalIgnoreCase))
            {
                if (File.Exists(cursor) || Directory.Exists(cursor)) RejectReparsePoint(cursor);
                cursor = Path.GetDirectoryName(cursor) ?? root;
            }
            var name = Path.GetFileName(target);
            var lower = name.ToLowerInvariant();
            if (lower == ".env" || lower.StartsWith(".env.") || lower.EndsWith(".pem") || lower.EndsWith(".key") ||
                lower.EndsWith(".p12") || lower.EndsWith(".jks") || lower.EndsWith(".keystore") ||
                lower is "id_rsa" or "id_ed25519" || relative.Split(Path.DirectorySeparatorChar, Path.AltDirectorySeparatorChar).Any(x => x.Equals(".git", StringComparison.OrdinalIgnoreCase)))
                throw new InvalidOperationException("A munkaterület-ügynök nem módosíthat titok-, kulcs- vagy Git-metaadat fájlokat.");
            var bytes = new UTF8Encoding(false, true).GetBytes(match.Groups[2].Value.TrimEnd('\r', '\n'));
            if (bytes.Length > MaxFileBytes) throw new InvalidOperationException("Egy fájl legfeljebb 256 KB lehet.");
            if (bytes.Contains((byte)0)) throw new InvalidOperationException("Bináris fájl nem írható automatikusan.");
            if (changes.Any(x => string.Equals(x.Path, target, StringComparison.OrdinalIgnoreCase)))
                throw new InvalidOperationException("Ugyanaz a fájl többször szerepel a módosítások között.");
            changes.Add((target, bytes));
        }

        var backupBase = Path.Combine(root, ".chase-backups");
        if (Directory.Exists(backupBase)) RejectReparsePoint(backupBase);
        var backupRoot = Path.Combine(backupBase, DateTime.UtcNow.ToString("yyyyMMdd-HHmmss"));
        var updated = 0;
        var created = 0;
        foreach (var change in changes)
        {
            Directory.CreateDirectory(Path.GetDirectoryName(change.Path)!);
            if (File.Exists(change.Path))
            {
                var old = File.ReadAllBytes(change.Path);
                if (old.Length > MaxFileBytes || old.Contains((byte)0))
                    throw new InvalidOperationException("A meglévő fájl túl nagy vagy bináris; nem írjuk felül.");
                var relative = Path.GetRelativePath(root, change.Path);
                var backup = Path.Combine(backupRoot, relative) + ".bak";
                Directory.CreateDirectory(Path.GetDirectoryName(backup)!);
                File.Copy(change.Path, backup, true);
                updated++;
            }
            else created++;

            var temp = change.Path + ".chase-tmp";
            File.WriteAllBytes(temp, change.Content);
            File.Move(temp, change.Path, true);
        }
        return $"Fájlmódosítások kész: {created} új, {updated} frissített fájl. Biztonsági mentések: .chase-backups.";
    }

    private static void RejectReparsePoint(string path)
    {
        if ((File.GetAttributes(path) & FileAttributes.ReparsePoint) != 0)
            throw new InvalidOperationException("Szimbolikus linket vagy reparse pointot a CHASE nem módosít automatikusan.");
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
            FileName = name,
            WorkingDirectory = Path.GetFullPath(WorkspacePath),
            UseShellExecute = false,
            RedirectStandardOutput = true,
            RedirectStandardError = true,
            CreateNoWindow = true
        };
        foreach (var arg in args) start.ArgumentList.Add(arg);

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
        timeout.CancelAfter(TimeSpan.FromMinutes(4));
        var stdoutTask = process.StandardOutput.ReadToEndAsync(timeout.Token);
        var stderrTask = process.StandardError.ReadToEndAsync(timeout.Token);
        try { await process.WaitForExitAsync(timeout.Token); }
        catch (OperationCanceledException)
        {
            try { process.Kill(true); } catch { }
            throw;
        }
        var stdout = await stdoutTask;
        var stderr = await stderrTask;
        var combined = (stdout + "\n" + stderr).Trim();
        if (combined.Length > 12000) combined = combined[^12000..];
        return $"Parancs: {name} {string.Join(" ", args)}\nKilépési kód: {process.ExitCode}\n{combined}";
    }

    private static bool IsAllowed(string name, string[] args)
    {
        if (name.Equals("dotnet", StringComparison.OrdinalIgnoreCase))
        {
            if (args.Length < 1 || args[0] is not ("build" or "test")) return false;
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
            return args.SequenceEqual(new[] { "test" }) || args.SequenceEqual(new[] { "run", "build" });
        if (name.Equals("git", StringComparison.OrdinalIgnoreCase))
            return args.SequenceEqual(new[] { "status", "--short" });
        return false;
    }
}
