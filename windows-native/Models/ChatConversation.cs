using System.Collections.ObjectModel;
using System.ComponentModel;
using System.Runtime.CompilerServices;

namespace Chase.Windows.Models;

public sealed class ChatConversation : INotifyPropertyChanged
{
    private string _title;

    public ChatConversation(string title, DateTimeOffset createdAt, IEnumerable<ChatMessage>? messages = null, string? id = null)
    {
        Id = string.IsNullOrWhiteSpace(id) ? Guid.NewGuid().ToString("N") : id;
        _title = string.IsNullOrWhiteSpace(title) ? "Új beszélgetés" : title;
        CreatedAt = createdAt;
        Messages = new ObservableCollection<ChatMessage>(messages ?? []);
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

    public event PropertyChangedEventHandler? PropertyChanged;
}
