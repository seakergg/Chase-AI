using System.IO;
using System.Text.Json;
using Chase.Windows.Models;

namespace Chase.Windows.Services;

public static class ChatHistoryStore
{
    private sealed record SavedConversation(string Id, string Title, DateTimeOffset CreatedAt, List<ChatMessage> Messages, string? AgentTask = null, bool AgentContinuationPending = false);
    private static readonly string HistoryPath = Path.Combine(
        Environment.GetFolderPath(Environment.SpecialFolder.LocalApplicationData), "CHASE", "chat-history.json");
    private const int MaxConversations = 100;
    private const int MaxMessagesPerConversation = 300;
    private const long MaxFileBytes = 16 * 1024 * 1024;
    private static readonly JsonSerializerOptions JsonOptions = new() { WriteIndented = false };

    public static IReadOnlyList<ChatConversation> Load()
    {
        try
        {
            var info = new FileInfo(HistoryPath);
            if (!info.Exists || info.Length == 0 || info.Length > MaxFileBytes) return [];
            using var document = JsonDocument.Parse(File.ReadAllText(HistoryPath));
            if (document.RootElement.ValueKind != JsonValueKind.Array) return [];
            var first = document.RootElement.EnumerateArray().FirstOrDefault();
            if (first.ValueKind == JsonValueKind.Object && first.TryGetProperty("Role", out _))
            {
                var legacy = JsonSerializer.Deserialize<List<ChatMessage>>(document.RootElement.GetRawText(), JsonOptions) ?? [];
                return [new ChatConversation("Korábbi beszélgetés", DateTimeOffset.Now, legacy.TakeLast(MaxMessagesPerConversation))];
            }
            var saved = JsonSerializer.Deserialize<List<SavedConversation>>(document.RootElement.GetRawText(), JsonOptions) ?? [];
            return saved.TakeLast(MaxConversations)
                .Where(item => item is not null && item.Messages is not null)
                .Select(item => new ChatConversation(item.Title, item.CreatedAt,
                    item.Messages.Where(message => message is not null && message.Role is "system" or "user" or "assistant")
                        .TakeLast(MaxMessagesPerConversation), item.Id, item.AgentTask, item.AgentContinuationPending))
                .ToArray();
        }
        catch
        {
            return [];
        }
    }

    public static void Save(IEnumerable<ChatConversation> conversations)
    {
        var snapshot = conversations.TakeLast(MaxConversations).Select(conversation =>
            new SavedConversation(conversation.Id, conversation.Title, conversation.CreatedAt,
                conversation.Messages.TakeLast(MaxMessagesPerConversation)
                    .Select(message => message with { Content = message.Content.Length > 40000 ? message.Content[^40000..] : message.Content })
                    .ToList(),
                conversation.AgentTask.Length > 12000 ? conversation.AgentTask[..12000] : conversation.AgentTask,
                conversation.AgentContinuationPending)).ToArray();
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
