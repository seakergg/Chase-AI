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
}