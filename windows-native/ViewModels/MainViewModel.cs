using System.Collections.ObjectModel;
using System.IO;
using System.ComponentModel;
using System.Runtime.CompilerServices;
using System.Windows.Input;
using Chase.Windows.Models;
using Chase.Windows.Services;

namespace Chase.Windows.ViewModels;

public sealed class MainViewModel : INotifyPropertyChanged
{
    private readonly IAssistantRuntime _runtime;
    private CancellationTokenSource? _generationCancellation;
    private string _prompt = string.Empty;
    private string _status = "Windows 11 · állítsd be a modellkapcsolatot a Modellbeállításokban";
    private bool _isBusy;

    public MainViewModel() : this(new UnconfiguredAssistantRuntime()) { }
    public MainViewModel(IAssistantRuntime runtime)
    {
        _runtime = runtime;
        SendCommand = new RelayCommand(async () => await SendAsync(), () => !IsBusy && !string.IsNullOrWhiteSpace(Prompt));
        CancelCommand = new RelayCommand(CancelGeneration, () => IsBusy);
        NewChatCommand = new RelayCommand(StartNewChat, () => !IsBusy);
        var restored = ChatHistoryStore.Load();
        if (restored.Count > 0)
        {
            foreach (var message in restored) Messages.Add(message);
            Status = "A korábbi beszélgetés visszaállítva";
        }
        else
        {
            Messages.Add(new ChatMessage("assistant", "A CHASE Windows 11 felülete elindult. A Modellbeállításokban csatlakoztathatsz helyi Ollama- vagy LM Studio-szervert, illetve HTTPS-alapú OpenAI-kompatibilis szolgáltatót.", DateTimeOffset.Now));
            PersistHistory();
        }
    }

    public ObservableCollection<ChatMessage> Messages { get; } = [];
    public ICommand SendCommand { get; }
    public ICommand CancelCommand { get; }
    public ICommand NewChatCommand { get; }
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
        }
    }

    private async Task SendAsync()
    {
        var text = Prompt.Trim();
        if (text.Length == 0 || IsBusy) return;
        Prompt = string.Empty;
        Messages.Add(new ChatMessage("user", text, DateTimeOffset.Now));
        PersistHistory();
        IsBusy = true;
        _generationCancellation = new CancellationTokenSource(TimeSpan.FromMinutes(2));
        Status = "CHASE válasza készül…";
        try
        {
            var response = await _runtime.GenerateAsync(text, Messages.ToArray(), _generationCancellation.Token);
            Messages.Add(new ChatMessage("assistant", response, DateTimeOffset.Now));
            Status = "Válasz elkészült";
        }
        catch (OperationCanceledException)
        {
            Messages.Add(new ChatMessage("assistant", "A válaszgenerálás megszakítva.", DateTimeOffset.Now));
            Status = "Generálás megszakítva";
        }
        catch (Exception error)
        {
            Messages.Add(new ChatMessage("assistant", "A kérés nem teljesült: " + error.Message, DateTimeOffset.Now));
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
        Messages.Clear();
        Messages.Add(new ChatMessage("assistant", "Új beszélgetés indult. Miben segíthetek?", DateTimeOffset.Now));
        Prompt = string.Empty;
        Status = "Új beszélgetés";
        PersistHistory();
    }

    private void PersistHistory()
    {
        try { ChatHistoryStore.Save(Messages); }
        catch (IOException) { Status = "A beszélgetés mentése nem sikerült"; }
        catch (UnauthorizedAccessException) { Status = "Nincs jogosultság a beszélgetés mentéséhez"; }
    }

    public event PropertyChangedEventHandler? PropertyChanged;
    private void OnPropertyChanged([CallerMemberName] string? propertyName = null) =>
        PropertyChanged?.Invoke(this, new PropertyChangedEventArgs(propertyName));
}