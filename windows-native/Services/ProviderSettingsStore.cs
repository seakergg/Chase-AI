using System.IO;
using System.Security.Cryptography;
using System.Text;
using System.Text.Json;

namespace Chase.Windows.Services;

public sealed class ProviderSettings
{
    public string Endpoint { get; set; } = "http://localhost:11434/v1";
    public string Model { get; set; } = "qwen3:8b";
    public string EngineStrength { get; set; } = "strong";
    public bool ShowThinkingAvatar { get; set; } = true;
    public string ApiKey { get; set; } = string.Empty;
}

internal sealed class PersistedProviderSettings
{
    public string Endpoint { get; set; } = "http://localhost:11434/v1";
    public string Model { get; set; } = "qwen3:8b";
    public string EngineStrength { get; set; } = "strong";
    public bool ShowThinkingAvatar { get; set; } = true;
    public string ProtectedApiKey { get; set; } = string.Empty;
}

public static class ProviderSettingsStore
{
    private static readonly string SettingsPath = Path.Combine(
        Environment.GetFolderPath(Environment.SpecialFolder.LocalApplicationData), "CHASE", "provider.json");

    public static ProviderSettings Load()
    {
        try
        {
            if (!File.Exists(SettingsPath)) return new ProviderSettings();
            var saved = JsonSerializer.Deserialize<PersistedProviderSettings>(File.ReadAllText(SettingsPath));
            if (saved is null) return new ProviderSettings();
            var key = string.IsNullOrWhiteSpace(saved.ProtectedApiKey)
                ? string.Empty
                : Encoding.UTF8.GetString(ProtectedData.Unprotect(Convert.FromBase64String(saved.ProtectedApiKey), null, DataProtectionScope.CurrentUser));
            return new ProviderSettings { Endpoint = saved.Endpoint, Model = saved.Model, EngineStrength = saved.EngineStrength, ShowThinkingAvatar = saved.ShowThinkingAvatar, ApiKey = key };
        }
        catch
        {
            return new ProviderSettings();
        }
    }

    public static void Save(ProviderSettings settings)
    {
        var endpoint = ValidateEndpoint(settings.Endpoint);
        if (string.IsNullOrWhiteSpace(settings.Model) || settings.Model.Trim().Length > 160)
            throw new ArgumentException("Adj meg egy érvényes, legfeljebb 160 karakteres modellnevet.");
        if (settings.EngineStrength is not ("balanced" or "strong" or "maximum"))
            throw new ArgumentException("Válassz érvényes motorteljesítmény-profilt.");
        var encrypted = string.IsNullOrEmpty(settings.ApiKey)
            ? string.Empty
            : Convert.ToBase64String(ProtectedData.Protect(Encoding.UTF8.GetBytes(settings.ApiKey), null, DataProtectionScope.CurrentUser));
        var persisted = new PersistedProviderSettings
        {
            Endpoint = endpoint.AbsoluteUri.TrimEnd('/'),
            Model = settings.Model.Trim(),
            EngineStrength = settings.EngineStrength,
            ShowThinkingAvatar = settings.ShowThinkingAvatar,
            ProtectedApiKey = encrypted
        };
        Directory.CreateDirectory(Path.GetDirectoryName(SettingsPath)!);
        var temporary = SettingsPath + ".tmp";
        File.WriteAllText(temporary, JsonSerializer.Serialize(persisted));
        File.Move(temporary, SettingsPath, true);
    }

    public static Uri ValidateEndpoint(string? value)
    {
        if (!Uri.TryCreate(value?.Trim(), UriKind.Absolute, out var uri) ||
            !string.IsNullOrEmpty(uri.UserInfo) || !string.IsNullOrEmpty(uri.Query) || !string.IsNullOrEmpty(uri.Fragment))
            throw new ArgumentException("A végpontnak érvényes URL-nek kell lennie, felhasználónév/jelszó és query nélkül.");
        var isLocalHttp = uri.Scheme == Uri.UriSchemeHttp &&
            (uri.IsLoopback);
        if (uri.Scheme != Uri.UriSchemeHttps && !isLocalHttp)
            throw new ArgumentException("Nem titkosított HTTP csak helyi Ollama-végponthoz engedélyezett. Távoli szolgáltatáshoz HTTPS kell.");
        return uri;
    }
}
