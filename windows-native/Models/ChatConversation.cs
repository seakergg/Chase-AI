using System.Collections.ObjectModel;
using System.ComponentModel;
using System.Runtime.CompilerServices;

namespace Chase.Windows.Models;

public sealed class ChatConversation : INotifyPropertyChanged
{
    private string _title;

    public ChatConversation(string title, DateTimeOffset createdAt, IEnumerable<ChatMessage>? messages = null, string? id = null, string? agentTask = null, bool agentContinuationPending = false)
    {
        Id = string.IsNullOrWhiteSpace(id) ? Guid.NewGuid().ToString("N") : id;
        _title = string.IsNullOrWhiteSpace(title) ? "Új beszélgetés" : title;
        CreatedAt = createdAt;
        Messages = new ObservableCollection<ChatMessage>(messages ?? []);
        AgentTask = agentTask ?? string.Empty;
        AgentContinuationPending = agentContinuationPending;
    }

    public string Id { get; }
    public string Title
    {
        get => _title;
        set
        {
            if (_title == value) return;
            _title = value;
            PropertyChanged?.Invoke(this, new PropertyChangedEventArgs(nameof(Title)));
        }
    }
    public DateTimeOffset CreatedAt { get; }
    public ObservableCollection<ChatMessage> Messages { get; }
    public string AgentTask { get; set; }
    public bool AgentContinuationPending { get; set; }

    public event PropertyChangedEventHandler? PropertyChanged;
}
