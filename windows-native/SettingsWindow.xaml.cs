using System.Windows;
using Chase.Windows.Services;

namespace Chase.Windows;

public partial class SettingsWindow : Window
{
    public SettingsWindow()
    {
        InitializeComponent();
        var settings = ProviderSettingsStore.Load();
        EndpointBox.Text = settings.Endpoint;
        ModelBox.Text = settings.Model;
        ApiKeyBox.Password = settings.ApiKey;
    }

    private void Save_Click(object sender, RoutedEventArgs e)
    {
        try
        {
            ProviderSettingsStore.Save(new ProviderSettings
            {
                Endpoint = EndpointBox.Text,
                Model = ModelBox.Text,
                ApiKey = ApiKeyBox.Password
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