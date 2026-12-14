using System.Collections.ObjectModel;
using System.Text;
using System.ComponentModel;
using System.IO;
using System.Diagnostics;
using System.Runtime.CompilerServices;
using System.Windows.Input;
using Microsoft.Win32;
using System.Windows.Data;
using Chase.Windows.Models;
using Chase.Windows.Services;

namespace Chase.Windows.ViewModels;

public sealed class MainViewModel : INotifyPropertyChanged
{
    private readonly IAssistantRuntime _runtime;
    private readonly WorkspaceAgentService _workspaceAgent = new();
    private bool _agentContinuationAvailable;
    private string _workspacePath = string.Empty;
    private bool _workspaceAgentEnabled;
    private CancellationTokenSource? _generationCancellation;
    private ChatConversation? _currentConversation;
    private string _prompt = string.Empty;
    private string _conversationSearch = string.Empty;
    private string _renameTitle = string.Empty;
    private string _status = "Windows 11 · állítsd be a modellkapcsolatot a Modellbeállításokban";
    private bool _isBusy;
    private bool _showThinkingAvatar = ProviderSettingsStore.Load().ShowThinkingAvatar;

    public MainViewModel() : this(new UnconfiguredAssistantRuntime()) { }
    public MainViewModel(IAssistantRuntime runtime)
    {
        _runtime = runtime;
        SendCommand = new RelayCommand(async () => await SendAsync(), () => !IsBusy && !string.IsNullOrWhiteSpace(Prompt));
        CancelCommand = new RelayCommand(CancelGeneration, () => IsBusy);
        NewChatCommand = new RelayCommand(StartNewChat, () => !IsBusy);
        DeleteChatCommand = new RelayCommand(DeleteCurrentChat, () => !IsBusy && CurrentConversation is not null);
        RenameChatCommand = new RelayCommand(RenameCurrentChat, () => !IsBusy && CurrentConversation is not null && !string.IsNullOrWhiteSpace(RenameTitle));
        ExportChatCommand = new RelayCommand(ExportCurrentChat, () => !IsBusy && CurrentConversation is { Messages.Count: > 0 });
        SelectWorkspaceCommand = new RelayCommand(SelectWorkspace, () => !IsBusy);
        ContinueAgentCommand = new RelayCommand(ContinueAgent, () => !IsBusy && AgentContinuationAvailable && WorkspaceAgentEnabled && !string.IsNullOrWhiteSpace(WorkspacePath));
        ProgrammingModeCommand = new RelayCommand(EnableProgrammingMode, () => !IsBusy);
        OpenWorkspaceCommand = new RelayCommand(OpenWorkspace, () => !IsBusy && !string.IsNullOrWhiteSpace(WorkspacePath) && Directory.Exists(WorkspacePath));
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
    public ICommand ExportChatCommand { get; }
    public ICommand SelectWorkspaceCommand { get; }
    public ICommand ContinueAgentCommand { get; }
    public ICommand ProgrammingModeCommand { get; }
    public ICommand OpenWorkspaceCommand { get; }
    public bool ShowThinkingAvatar
    {
        get => _showThinkingAvatar;
        set { if (_showThinkingAvatar == value) return; _showThinkingAvatar = value; OnPropertyChanged(); }
    }
    public string WorkspacePath
    {
        get => _workspacePath;
        private set { _workspacePath = value; _workspaceAgent.WorkspacePath = value; OnPropertyChanged(); (ContinueAgentCommand as RelayCommand)?.NotifyCanExecuteChanged(); (OpenWorkspaceCommand as RelayCommand)?.NotifyCanExecuteChanged(); }
    }
    public bool WorkspaceAgentEnabled
    {
        get => _workspaceAgentEnabled;
        set { if (_workspaceAgentEnabled == value) return; _workspaceAgentEnabled = value; OnPropertyChanged(); (ContinueAgentCommand as RelayCommand)?.NotifyCanExecuteChanged(); }
    }
    public bool AgentContinuationAvailable
    {
        get => _agentContinuationAvailable;
        private set { _agentContinuationAvailable = value; OnPropertyChanged(); (ContinueAgentCommand as RelayCommand)?.NotifyCanExecuteChanged(); }
    }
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
            (ExportChatCommand as RelayCommand)?.NotifyCanExecuteChanged();
            AgentContinuationAvailable = value?.AgentContinuationPending == true;
            if (value is not null) Status = value.AgentContinuationPending ? "Félbehagyott Autopilot feladat · folytatásra vár" : value.Title;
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
            (SelectWorkspaceCommand as RelayCommand)?.NotifyCanExecuteChanged();
            (ContinueAgentCommand as RelayCommand)?.NotifyCanExecuteChanged();
            (ProgrammingModeCommand as RelayCommand)?.NotifyCanExecuteChanged();
            (OpenWorkspaceCommand as RelayCommand)?.NotifyCanExecuteChanged();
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

    private void ExportCurrentChat()
    {
        if (IsBusy || CurrentConversation is null || CurrentConversation.Messages.Count == 0) return;
        var conversation = CurrentConversation;
        var safeName = string.Concat(conversation.Title.Select(ch => Path.GetInvalidFileNameChars().Contains(ch) ? '_' : ch)).Trim();
        var dialog = new SaveFileDialog
        {
            Title = "CHASE beszélgetés exportálása",
            FileName = string.IsNullOrWhiteSpace(safeName) ? "CHASE-beszelgetes" : safeName,
            DefaultExt = ".md",
            Filter = "Markdown dokumentum (*.md)|*.md|Szövegfájl (*.txt)|*.txt",
            AddExtension = true
        };
        if (dialog.ShowDialog() != true) return;
        try
        {
            var markdown = new StringBuilder();
            markdown.Append("# ").AppendLine(conversation.Title);
            markdown.AppendLine();
            foreach (var message in conversation.Messages)
            {
                markdown.Append("## ").AppendLine(message.Role == "user" ? "Te" : "CHASE");
                markdown.AppendLine();
                markdown.AppendLine(message.Content);
                markdown.AppendLine();
            }
            File.WriteAllText(dialog.FileName, markdown.ToString(), new System.Text.UTF8Encoding(false));
            Status = "Beszélgetés exportálva: " + Path.GetFileName(dialog.FileName);
        }
        catch (Exception error) when (error is IOException or UnauthorizedAccessException)
        {
            Status = "Az exportálás nem sikerült: " + error.Message;
        }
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
        if (WorkspaceAgentEnabled && (string.IsNullOrWhiteSpace(WorkspacePath) || !Directory.Exists(WorkspacePath)))
        {
            Status = "Autopilot előtt válassz egy létező fejlesztési munkamappát.";
            return;
        }
        var conversation = CurrentConversation;
        Prompt = string.Empty;
        conversation.Messages.Add(new ChatMessage("user", text, DateTimeOffset.Now));
        if (WorkspaceAgentEnabled && !string.IsNullOrWhiteSpace(WorkspacePath))
        {
            conversation.AgentTask = text;
            conversation.AgentContinuationPending = true;
        }
        if (conversation.Title is "Új beszélgetés" or "Üdvözöl a CHASE")
            conversation.Title = text.Length > 36 ? text[..36] + "…" : text;
        OnPropertyChanged(nameof(Conversations));
        PersistHistory();
        IsBusy = true;
        _generationCancellation = new CancellationTokenSource(
            WorkspaceAgentEnabled ? TimeSpan.FromMinutes(90) : TimeSpan.FromMinutes(2));
        Status = WorkspaceAgentEnabled ? "Autopilot · feladat indítása…" : "CHASE válasza készül…";
        try
        {
            AgentContinuationAvailable = false;
            var nextPrompt = WorkspaceAgentEnabled && !string.IsNullOrWhiteSpace(WorkspacePath)
                ? "[CHASE_AGENT_ROLE:PLANNER_AND_IMPLEMENTER]\nElőször térképezd fel a projektet, készíts rövid tervet, majd hajtsd végre és ellenőrizd a feladatot.\n[CHASE_WORKSPACE]\nA felhasználó által kiválasztott projektmappa: " + WorkspacePath +
                  "\nA felhasználó kifejezetten engedélyezte a YOLO fejlesztői módot. A mappában dolgozhatsz a CHASE_FILE és az engedélyezett CHASE_COMMAND eszközökkel. A feladatot folytasd önállóan, amíg kész nem lesz vagy valódi akadályba ütközöl.\nFelhasználói kérés: " + text
                : text;
            var completedNaturally = false;
            var reviewPassStarted = false;
            var toolTurns = 0;
            string response = string.Empty;
            // Windows desktop Autopilot gets a longer bounded run than the Android client.
            const int maxAgentSteps = 64;
            for (var step = 0; step < maxAgentSteps; step++)
            {
                _generationCancellation.Token.ThrowIfCancellationRequested();
                Status = WorkspaceAgentEnabled
                    ? $"Autopilot · gondolkodás és végrehajtás ({step + 1}/{maxAgentSteps})…"
                    : "CHASE válasza készül…";
                var promptForStep = WorkspaceAgentEnabled && !string.IsNullOrWhiteSpace(WorkspacePath)
                    ? WorkspaceMemoryStore.AddToPrompt(nextPrompt, WorkspacePath)
                    : nextPrompt;
                response = await _runtime.GenerateAsync(promptForStep, conversation.Messages.ToArray(), _generationCancellation.Token);
                if (WorkspaceAgentEnabled && !string.IsNullOrWhiteSpace(WorkspacePath))
                    response = WorkspaceMemoryStore.ExtractAndSave(response, WorkspacePath);
                AgentStepResult toolResult;
                try
                {
                    toolResult = WorkspaceAgentEnabled
                        ? await _workspaceAgent.ExecuteAsync(response, _generationCancellation.Token)
                        : new AgentStepResult(false, string.Empty);
                }
                catch (OperationCanceledException) when (_generationCancellation.IsCancellationRequested)
                {
                    throw;
                }
                catch (Exception toolError)
                {
                    toolResult = new AgentStepResult(true,
                        "AZ ESZKÖZHÍVÁS HIBÁZOTT. Ne ismételd vakon ugyanazt a hívást. Elemezd az okot, javítsd a tervet vagy kérj egy másik biztonságos műveletet. Hiba: " +
                        toolError.GetType().Name + ": " + toolError.Message);
                }
                if (!toolResult.HasTools)
                {
                    if (WorkspaceAgentEnabled && !reviewPassStarted)
                    {
                        reviewPassStarted = true;
                        nextPrompt = "[CHASE_AGENT_ROLE:INDEPENDENT_REVIEWER]\nMost független reviewer szerepben ellenőrizd az előző megvalósítást. Vizsgáld át a módosított fájlokat, a diffet és a releváns build/teszt eredményeket. Ha hibát, hiányzó követelményt vagy nem ellenőrzött állítást találsz, javítsd az engedélyezett eszközökkel, majd futtasd újra a megfelelő ellenőrzést. Ha minden rendben, adj tömör végső összefoglalót. Ne ismételd meg a sikeres munkát. Eredeti kérés: " + text;
                        continue;
                    }
                    completedNaturally = true;
                    break;
                }
                toolTurns++;
                conversation.Messages.Add(new ChatMessage("assistant", response, DateTimeOffset.Now));
                conversation.Messages.Add(new ChatMessage("assistant", "[CHASE_TOOL_RESULT]\n" + toolResult.Output, DateTimeOffset.Now));
                PersistHistory();
                nextPrompt = (reviewPassStarted ? "[CHASE_AGENT_ROLE:INDEPENDENT_REVIEWER]\nFolytasd a független ellenőrzést és javítást.\n" : "[CHASE_AGENT_ROLE:IMPLEMENTER]\nFolytasd a megvalósítást.\n") + "[CHASE_AGENT_CONTINUATION]\nAz előző eszközlépés eredménye:\n" + toolResult.Output +
                    "\nFolytasd az eredeti feladatot. Értékeld az eredményt, szükség esetén javítsd a hibákat és futtasd újra az engedélyezett ellenőrzéseket. Sikertelen build vagy teszt esetén elemezd a pontos hibát, javítsd a forráskódot, majd futtasd újra a megfelelő ellenőrzést. Ha elkészültél, adj eszközhívás nélküli összefoglalót. Ne ismételd meg a sikeres lépéseket. Eredeti kérés: " + text;
            }
            if (!completedNaturally && toolTurns >= maxAgentSteps)
            {
                AgentContinuationAvailable = true;
                response = $"A CHASE elérte a {maxAgentSteps} eszközlépéses Autopilot-keretet. A Folytatás gombbal ugyanennek a feladatnak a munkáját tovább tudja vinni.";
            }
            if (WorkspaceAgentEnabled && completedNaturally && conversation.AgentContinuationPending)
            {
                conversation.AgentContinuationPending = false;
                AgentContinuationAvailable = false;
            }
            else if (conversation.AgentContinuationPending)
            {
                AgentContinuationAvailable = true;
            }
            conversation.Messages.Add(new ChatMessage("assistant", response, DateTimeOffset.Now));
            Status = toolTurns > 0 ? $"Fejlesztési munkamenet: {toolTurns} eszközlépés. " + (completedNaturally ? "A CHASE befejezte." : "Folytatás szükséges.") : "Válasz elkészült";
        }
        catch (OperationCanceledException)
        {
            conversation.Messages.Add(new ChatMessage("assistant", "A válaszgenerálás megszakítva.", DateTimeOffset.Now));
            AgentContinuationAvailable = conversation.AgentContinuationPending;
            Status = conversation.AgentContinuationPending ? "Autopilot megállítva · a feladat folytatható" : "Generálás megszakítva";
        }
        catch (Exception error)
        {
            conversation.Messages.Add(new ChatMessage("assistant", "A kérés nem teljesült: " + error.Message, DateTimeOffset.Now));
            AgentContinuationAvailable = conversation.AgentContinuationPending;
            Status = conversation.AgentContinuationPending ? "Autopilot hiba · a feladat folytatható" : "Hiba történt";
        }
        finally
        {
            PersistHistory();
            _generationCancellation?.Dispose();
            _generationCancellation = null;
            IsBusy = false;
        }
    }

    private void EnableProgrammingMode()
    {
        if (IsBusy) return;
        if (string.IsNullOrWhiteSpace(WorkspacePath) || !Directory.Exists(WorkspacePath))
        {
            SelectWorkspace();
            if (string.IsNullOrWhiteSpace(WorkspacePath) || !Directory.Exists(WorkspacePath)) return;
        }
        WorkspaceAgentEnabled = true;
        Status = "Programozási Autopilot bekapcsolva · a következő kérés a kiválasztott munkamappában dolgozhat.";
    }

    private void OpenWorkspace()
    {
        if (IsBusy || string.IsNullOrWhiteSpace(WorkspacePath) || !Directory.Exists(WorkspacePath)) return;
        try
        {
            var start = new ProcessStartInfo("explorer.exe") { UseShellExecute = false };
            start.ArgumentList.Add(WorkspacePath);
            Process.Start(start);
        }
        catch (Exception error)
        {
            Status = "A munkamappa nem nyitható meg: " + error.Message;
        }
    }

    private void SelectWorkspace()
    {
        if (IsBusy) return;
        var dialog = new OpenFolderDialog { Title = "CHASE fejlesztési munkamappa kiválasztása", Multiselect = false };
        if (dialog.ShowDialog() != true) return;
        WorkspacePath = Path.GetFullPath(dialog.FolderName);
        Status = "Fejlesztési munkamappa: " + WorkspacePath;
    }

    private void ContinueAgent()
    {
        if (IsBusy || !AgentContinuationAvailable) return;
        AgentContinuationAvailable = false;
        var task = CurrentConversation?.AgentTask;
        Prompt = string.IsNullOrWhiteSpace(task)
            ? "Folytasd az előző fejlesztési feladatot az eddigi eszközeredmények alapján. Ellenőrizd, mi maradt hátra, és dolgozz tovább a befejezésig."
            : "Folytasd a félbehagyott Autopilot feladatot. Eredeti feladat: " + task + ". Olvasd át az előzményeket és az eszközeredményeket, majd folytasd a befejezésig.";
        _ = SendAsync();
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
