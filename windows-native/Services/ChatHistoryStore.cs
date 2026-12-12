using System.IO;
using System.Text.Json;
using Chase.Windows.Models;

namespace Chase.Windows.Services;

public static class ChatHistoryStore
{
    private static readonly string HistoryPath = Path.Combine(
        Environment.GetFolderPath(Environment.SpecialFolder.LocalApplicationData), "CHASE", "chat-history.json");
    private const int MaxMessages = 300;
    private const long MaxFileBytes = 16 * 1024 * 1024;
    private static readonly JsonSerializerOptions JsonOptions = new() { WriteIndented = false };

    public static IReadOnlyList<ChatMessage> Load()
    {
        try
        {
            var info = new FileInfo(HistoryPath);
            if (!info.Exists || info.Length == 0 || info.Length > MaxFileBytes) return [];
            var messages = JsonSerializer.Deserialize<List<ChatMessage>>(File.ReadAllText(HistoryPath), JsonOptions);
            return messages is null ? [] : messages
                .Where(m => m is not null && m.Role is "system" or "user" or "assistant" && m.Content is not null)
                .TakeLast(MaxMessages)
                .ToArray();
        }
        catch
        {
            return [];
        }
    }

    public static void Save(IEnumerable<ChatMessage> messages)
    {
        var snapshot = messages.TakeLast(MaxMessages)
            .Select(message => message with { Content = message.Content.Length > 40000 ? message.Content[^40000..] : message.Content })
            .ToArray();
        var directory = Path.GetDirectoryName(HistoryPath)!;
        Directory.CreateDirectory(directory);
        var temporary = HistoryPath + ".tmp";
        try
        {
            File.WriteAllText(temporary, JsonSerializer.Serialize(snapshot, JsonOptions));
            File.Move(temporary, HistoryPath, true);
        }
        finally
        {
            if (File.Exists(temporary)) File.Delete(temporary);
        }
    }
}
