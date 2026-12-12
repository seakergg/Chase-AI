using System.Collections.ObjectModel;
using System.ComponentModel;
using System.IO;
using System.Runtime.CompilerServices;
using System.Windows.Input;
using System.Windows.Data;
using Chase.Windows.Models;
using Chase.Windows.Services;

namespace Chase.Windows.ViewModels;

public sealed class MainViewModel : INotifyPropertyChanged
{
    private readonly IAssistantRuntime _runtime;
    private CancellationTokenSource? _generationCancellation;
    private ChatConversation? _currentConversation;
    private string _prompt = string.Empty;
    private string _conversationSearch = string.Empty;
    private string _renameTitle = string.Empty;
    private string _status = "Windows 11 · állítsd be a modellkapcsolatot a Modellbeállításokban";
    private bool _isBusy;

    public MainViewModel() : this(new UnconfiguredAssistantRuntime()) { }
    public MainViewModel(IAssistantRuntime runtime)
    {
        _runtime = runtime;
        SendCommand = new RelayCommand(async () => await SendAsync(), () => !IsBusy && !string.IsNullOrWhiteSpace(Prompt));
        CancelCommand = new RelayCommand(CancelGeneration, () => IsBusy);
        NewChatCommand = new RelayCommand(StartNewChat, () => !IsBusy);
        DeleteChatCommand = new RelayCommand(DeleteCurrentChat, () => !IsBusy && CurrentConversation is not null);
        RenameChatCommand = new RelayCommand(RenameCurrentChat, () => !IsBusy && CurrentConversation is not null && !string.IsNullOrWhiteSpace(RenameTitle));
        FilteredConversations = CollectionViewSource.GetDefaultView(Conversations);
        FilteredConversations.Filter = FilterConversation;
        foreach (var conversation in ChatHistoryStore.Load()) Conversations.Add(conversation);
        if (Conversations.Count == 0)
        {
            var initial = CreateConversation("Üdvözöl a CHASE");
            initial.Messages.Add(new ChatMessage("assistant", "A CHASE Windows 11 felülete elindult. A Modellbeállításokban csatlakoztathatsz helyi Ollama- vagy LM Studio-szervert, illetve HTTPS-alapú OpenAI-kompatibilis szolgáltatót.", DateTimeOffset.Now));
            Conversations.Add(initial);
        }
        CurrentConversation = Conversations.LastOrDefault();
    }

    public ObservableCollection<ChatConversation> Conversations { get; } = [];
    public ICollectionView FilteredConversations { get; }
    public ICommand RenameChatCommand { get; }
    public string ConversationSearch
    {
        get => _conversationSearch;
        set { if (_conversationSearch == value) return; _conversationSearch = value; OnPropertyChanged(); FilteredConversations.Refresh(); }
    }
    public string RenameTitle
    {
        get => _renameTitle;
        set { if (_renameTitle == value) return; _renameTitle = value; OnPropertyChanged(); (RenameChatCommand as RelayCommand)?.NotifyCanExecuteChanged(); }
    }
    public ObservableCollection<ChatMessage> Messages => CurrentConversation?.Messages ?? [];
    public ICommand SendCommand { get; }
    public ICommand CancelCommand { get; }
    public ICommand NewChatCommand { get; }
    public ICommand DeleteChatCommand { get; }
    public ChatConversation? CurrentConversation
    {
        get => _currentConversation;
        set
        {
            if (ReferenceEquals(_currentConversation, value)) return;
            _currentConversation = value;
            OnPropertyChanged();
            OnPropertyChanged(nameof(Messages));
            (DeleteChatCommand as RelayCommand)?.NotifyCanExecuteChanged();
            RenameTitle = value?.Title ?? string.Empty;
            (RenameChatCommand as RelayCommand)?.NotifyCanExecuteChanged();
            if (value is not null) Status = value.Title;
        }
    }
    public string Prompt
    {
        get => _prompt;
        set { if (_prompt == value) return; _prompt = value; OnPropertyChanged(); (SendCommand as RelayCommand)?.NotifyCanExecuteChanged(); }
    }
    public string Status
    {
        get => _status;
        private set { _status = value; OnPropertyChanged(); }
    }
    public bool IsBusy
    {
        get => _isBusy;
        private set
        {
            if (_isBusy == value) return;
            _isBusy = value;
            OnPropertyChanged();
            (SendCommand as RelayCommand)?.NotifyCanExecuteChanged();
            (CancelCommand as RelayCommand)?.NotifyCanExecuteChanged();
            (NewChatCommand as RelayCommand)?.NotifyCanExecuteChanged();
            (DeleteChatCommand as RelayCommand)?.NotifyCanExecuteChanged();
            (RenameChatCommand as RelayCommand)?.NotifyCanExecuteChanged();
        }
    }

    private bool FilterConversation(object item)
    {
        if (item is not ChatConversation conversation) return false;
        var query = ConversationSearch.Trim();
        if (query.Length == 0) return true;
        return conversation.Title.Contains(query, StringComparison.CurrentCultureIgnoreCase)
            || conversation.Messages.Any(message => message.Content.Contains(query, StringComparison.CurrentCultureIgnoreCase));
    }

    private void RenameCurrentChat()
    {
        if (IsBusy || CurrentConversation is null) return;
        var title = RenameTitle.Trim();
        if (title.Length == 0) return;
        CurrentConversation.Title = title.Length > 60 ? title[..60] : title;
        RenameTitle = CurrentConversation.Title;
        Status = "Beszélgetés átnevezve";
        FilteredConversations.Refresh();
        PersistHistory();
    }

    private static ChatConversation CreateConversation(string title) => new(title, DateTimeOffset.Now);

    private async Task SendAsync()
    {
        var text = Prompt.Trim();
        if (text.Length == 0 || IsBusy || CurrentConversation is null) return;
        var conversation = CurrentConversation;
        Prompt = string.Empty;
        conversation.Messages.Add(new ChatMessage("user", text, DateTimeOffset.Now));
        if (conversation.Title is "Új beszélgetés" or "Üdvözöl a CHASE")
            conversation.Title = text.Length > 36 ? text[..36] + "…" : text;
        OnPropertyChanged(nameof(Conversations));
        PersistHistory();
        IsBusy = true;
        _generationCancellation = new CancellationTokenSource(TimeSpan.FromMinutes(2));
        Status = "CHASE válasza készül…";
        try
        {
            var response = await _runtime.GenerateAsync(text, conversation.Messages.ToArray(), _generationCancellation.Token);
            conversation.Messages.Add(new ChatMessage("assistant", response, DateTimeOffset.Now));
            Status = "Válasz elkészült";
        }
        catch (OperationCanceledException)
        {
            conversation.Messages.Add(new ChatMessage("assistant", "A válaszgenerálás megszakítva.", DateTimeOffset.Now));
            Status = "Generálás megszakítva";
        }
        catch (Exception error)
        {
            conversation.Messages.Add(new ChatMessage("assistant", "A kérés nem teljesült: " + error.Message, DateTimeOffset.Now));
            Status = "Hiba történt";
        }
        finally
        {
            PersistHistory();
            _generationCancellation?.Dispose();
            _generationCancellation = null;
            IsBusy = false;
        }
    }

    private void CancelGeneration()
    {
        if (!IsBusy) return;
        Status = "Megszakítás folyamatban…";
        _generationCancellation?.Cancel();
    }

    private void StartNewChat()
    {
        if (IsBusy) return;
        var conversation = CreateConversation("Új beszélgetés");
        conversation.Messages.Add(new ChatMessage("assistant", "Új beszélgetés indult. Miben segíthetek?", DateTimeOffset.Now));
        Conversations.Add(conversation);
        CurrentConversation = conversation;
        Prompt = string.Empty;
        Status = "Új beszélgetés";
        PersistHistory();
    }

    private void DeleteCurrentChat()
    {
        if (IsBusy || CurrentConversation is null) return;
        var index = Conversations.IndexOf(CurrentConversation);
        Conversations.Remove(CurrentConversation);
        if (Conversations.Count == 0) StartNewChat();
        else CurrentConversation = Conversations[Math.Clamp(index - 1, 0, Conversations.Count - 1)];
        PersistHistory();
    }

    private void PersistHistory()
    {
        try { ChatHistoryStore.Save(Conversations); }
        catch (IOException) { Status = "A beszélgetés mentése nem sikerült"; }
        catch (UnauthorizedAccessException) { Status = "Nincs jogosultság a beszélgetés mentéséhez"; }
    }

    public event PropertyChangedEventHandler? PropertyChanged;
    private void OnPropertyChanged([CallerMemberName] string? propertyName = null) =>
        PropertyChanged?.Invoke(this, new PropertyChangedEventArgs(propertyName));
}
