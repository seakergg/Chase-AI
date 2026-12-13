using System.Diagnostics;
using System.Windows;
using System.Windows.Controls;
using Chase.Windows.Services;

namespace Chase.Windows;

public partial class SettingsWindow : Window
{
    private readonly HardwareRecommendation _recommendation;

    public SettingsWindow()
    {
        InitializeComponent();
        var settings = ProviderSettingsStore.Load();
        EndpointBox.Text = settings.Endpoint;
        ModelBox.Text = settings.Model;
        ApiKeyBox.Password = settings.ApiKey;
        ShowThinkingAvatarBox.IsChecked = settings.ShowThinkingAvatar;
        EngineStrengthBox.SelectedIndex = settings.EngineStrength switch
        {
            "balanced" => 0,
            "maximum" => 2,
            _ => 1
        };

        _recommendation = HardwareAdvisor.DetectAndRecommend();
        HardwareSummaryText.Text = _recommendation.HardwareSummary;
        RecommendationText.Text = $"Ajánlott modell: {_recommendation.Model} · motorprofil: {ProfileLabel(_recommendation.EngineStrength)}";
        RecommendationExplanationText.Text = _recommendation.Explanation;
    }

    private void ApplyRecommendation_Click(object sender, RoutedEventArgs e)
    {
        ModelBox.Text = _recommendation.Model;
        EngineStrengthBox.SelectedIndex = _recommendation.EngineStrength switch
        {
            "balanced" => 0,
            "maximum" => 2,
            _ => 1
        };
        ErrorText.Text = "Az ajánlás alkalmazva. Mentéshez kattints a Mentés gombra.";
    }

    private static string ProfileLabel(string profile) => profile switch
    {
        "balanced" => "Kiegyensúlyozott",
        "maximum" => "Maximum",
        _ => "Erős"
    };

    private void BuyCoffee_Click(object sender, RoutedEventArgs e)
    {
        try
        {
            Process.Start(new ProcessStartInfo("https://revolut.me/papp_td_g1er")
            {
                UseShellExecute = true
            });
        }
        catch (Exception error)
        {
            ErrorText.Text = "A támogatási oldal nem nyitható meg: " + error.Message;
        }
    }

    private async void DownloadModel_Click(object sender, RoutedEventArgs e)
    {
        try
        {
            var endpoint = EndpointBox.Text;
            var model = ModelBox.Text.Trim();
            ErrorText.Text = $"Modell ellenőrzése / letöltése: {model}…";
            await OllamaModelManager.EnsureModelAsync(endpoint, model);
            ErrorText.Text = $"A(z) {model} modell telepítve és használatra kész.";
        }
        catch (Exception error)
        {
            ErrorText.Text = "A modell nem tölthető le. Ellenőrizd, hogy az Ollama telepítve van-e és fut-e. " + error.Message;
        }
    }

    private void Save_Click(object sender, RoutedEventArgs e)
    {
        try
        {
            ProviderSettingsStore.Save(new ProviderSettings
            {
                Endpoint = EndpointBox.Text,
                Model = ModelBox.Text,
                ApiKey = ApiKeyBox.Password,
                ShowThinkingAvatar = ShowThinkingAvatarBox.IsChecked == true,
                EngineStrength = EngineStrengthBox.SelectedItem is ComboBoxItem selected && selected.Tag is string profile
                    ? profile
                    : "strong"
            });
            DialogResult = true;
            Close();
        }
        catch (Exception error)
        {
            ErrorText.Text = error.Message;
        }
    }
}
