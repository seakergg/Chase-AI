using System.Windows;
using Chase.Windows.Services;
using Chase.Windows.ViewModels;

namespace Chase.Windows;

public partial class MainWindow : Window
{
    public MainWindow()
    {
        InitializeComponent();
        DataContext = new MainViewModel(new OpenAiCompatibleRuntime());
        RefreshProviderStatus();
        Loaded += MainWindow_Loaded;
    }

    private void Settings_Click(object sender, RoutedEventArgs e)
    {
        var dialog = new SettingsWindow { Owner = this };
        if (dialog.ShowDialog() == true)
        {
            if (DataContext is MainViewModel viewModel)
                viewModel.ShowThinkingAvatar = ProviderSettingsStore.Load().ShowThinkingAvatar;
            RefreshProviderStatus();
        }
    }

    private void RefreshProviderStatus()
    {
        var settings = ProviderSettingsStore.Load();
        ProviderStatus.Text = $"Végpont: {settings.Endpoint} · Modell: {settings.Model}";
    }

    private async void MainWindow_Loaded(object sender, RoutedEventArgs e)
    {
        var settings = ProviderSettingsStore.Load();
        try
        {
            var endpoint = ProviderSettingsStore.ValidateEndpoint(settings.Endpoint);
            if (!endpoint.IsLoopback || endpoint.Scheme != Uri.UriSchemeHttp) return;
            ProviderStatus.Text = $"CHASE · Ollama modell ellenőrzése: {settings.Model}";
            await OllamaModelManager.EnsureModelAsync(settings.Endpoint, settings.Model);
            ProviderStatus.Text = $"CHASE · helyi modell készen áll: {settings.Model}";
        }
        catch (Exception error)
        {
            ProviderStatus.Text = $"CHASE · a modell automatikus letöltése vár: {error.Message}";
        }
    }
}
