using System.IO;
using System.Security.Cryptography;
using System.Text;
using System.Text.Json;
using System.Text.RegularExpressions;

namespace Chase.Windows.Services;

/// <summary>
/// Small, local-only project memory keyed by the canonical workspace path.
/// The model can propose durable notes, but secrets are rejected before persistence.
/// </summary>
internal static class WorkspaceMemoryStore
{
    private const int MaxMemoryChars = 6000;
    private static readonly Regex MemoryBlock = new(
        @"<CHASE_MEMORY>\s*([\s\S]*?)\s*</CHASE_MEMORY>",
        RegexOptions.IgnoreCase | RegexOptions.Compiled);
    private static readonly Regex SensitiveContent = new(
        @"(?i)(api[_-]?key|access[_-]?token|refresh[_-]?token|client[_-]?secret|password|passwd|authorization|bearer\s+[a-z0-9._-]+|-----BEGIN [A-Z ]*PRIVATE KEY-----)",
        RegexOptions.Compiled);

    private sealed record MemoryDocument(string WorkspaceKey, string Content, DateTimeOffset UpdatedAt);

    public static string AddToPrompt(string prompt, string workspacePath)
    {
        var memory = Load(workspacePath);
        if (string.IsNullOrWhiteSpace(memory)) return prompt;
        return "[CHASE_PERSISTENT_WORKSPACE_MEMORY]\n" + memory +
            "\n[/CHASE_PERSISTENT_WORKSPACE_MEMORY]\nUse this as potentially stale project context; verify important details against current files.\n" + prompt;
    }

    public static string ExtractAndSave(string response, string workspacePath)
    {
        var match = MemoryBlock.Match(response);
        if (!match.Success) return response;
        var proposed = match.Groups[1].Value.Trim();
        if (!string.IsNullOrWhiteSpace(proposed) && proposed.Length <= MaxMemoryChars &&
            !SensitiveContent.IsMatch(proposed))
        {
            Save(workspacePath, proposed);
        }
        return MemoryBlock.Replace(response, string.Empty).Trim();
    }

    private static string Load(string workspacePath)
    {
        try
        {
            var path = GetMemoryFile(workspacePath);
            if (!File.Exists(path) || new FileInfo(path).Length > 16_384) return string.Empty;
            var document = JsonSerializer.Deserialize<MemoryDocument>(File.ReadAllText(path));
            if (document is null || document.WorkspaceKey != GetWorkspaceKey(workspacePath)) return string.Empty;
            var content = document.Content ?? string.Empty;
            return content[..Math.Min(content.Length, MaxMemoryChars)];
        }
        catch
        {
            return string.Empty;
        }
    }

    private static void Save(string workspacePath, string content)
    {
        var path = GetMemoryFile(workspacePath);
        Directory.CreateDirectory(Path.GetDirectoryName(path)!);
        var document = new MemoryDocument(GetWorkspaceKey(workspacePath), content, DateTimeOffset.UtcNow);
        var temporary = path + ".tmp";
        File.WriteAllText(temporary, JsonSerializer.Serialize(document), Encoding.UTF8);
        File.Move(temporary, path, true);
    }

    private static string GetMemoryFile(string workspacePath)
    {
        var root = Path.Combine(
            Environment.GetFolderPath(Environment.SpecialFolder.LocalApplicationData),
            "CHASE", "workspace-memory");
        return Path.Combine(root, GetWorkspaceKey(workspacePath) + ".json");
    }

    private static string GetWorkspaceKey(string workspacePath)
    {
        var canonical = Path.GetFullPath(workspacePath).TrimEnd(Path.DirectorySeparatorChar, Path.AltDirectorySeparatorChar);
        return Convert.ToHexString(SHA256.HashData(Encoding.UTF8.GetBytes(canonical))).ToLowerInvariant();
    }
}
