using System.Collections.ObjectModel;
using Chase.Windows.Models;

namespace Chase.Windows.Models;

public sealed class ChatConversation
{
    public ChatConversation(string title, DateTimeOffset createdAt, IEnumerable<ChatMessage>? messages = null, string? id = null)
    {
        Id = string.IsNullOrWhiteSpace(id) ? Guid.NewGuid().ToString("N") : id;
        Title = string.IsNullOrWhiteSpace(title) ? "Új beszélgetés" : title;
        CreatedAt = createdAt;
        Messages = new ObservableCollection<ChatMessage>(messages ?? []);
    }

    public string Id { get; }
    public string Title { get; set; }
    public DateTimeOffset CreatedAt { get; }
    public ObservableCollection<ChatMessage> Messages { get; }
}

internal sealed record SavedConversation(string Id, string Title, DateTimeOffset CreatedAt, List<ChatMessage> Messages);
