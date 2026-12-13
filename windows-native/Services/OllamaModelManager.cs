using System.Net.Http;
using System.Net.Http.Json;
using System.Text.Json;

namespace Chase.Windows.Services;

/// <summary>Downloads a local Ollama model through Ollama's documented local API.</summary>
public static class OllamaModelManager
{
    private static readonly HttpClient Client = new()
    {
        Timeout = Timeout.InfiniteTimeSpan
    };

    public static async Task EnsureModelAsync(string endpoint, string model, CancellationToken cancellationToken = default)
    {
        var configured = ProviderSettingsStore.ValidateEndpoint(endpoint);
        if (!configured.IsLoopback || configured.Scheme != Uri.UriSchemeHttp)
            throw new InvalidOperationException("Automatikus modellletöltés csak a helyi Ollama-végponton engedélyezett.");
        if (string.IsNullOrWhiteSpace(model) || model.Length > 160)
            throw new ArgumentException("Érvénytelen modellnév.");

        var root = new UriBuilder(configured) { Path = "", Query = "", Fragment = "" }.Uri;
        var tagsUri = new Uri(root, "api/tags");
        using var tagsResponse = await Client.GetAsync(tagsUri, cancellationToken);
        tagsResponse.EnsureSuccessStatusCode();
        await using var tagsStream = await tagsResponse.Content.ReadAsStreamAsync(cancellationToken);
        using var tags = await JsonDocument.ParseAsync(tagsStream, cancellationToken: cancellationToken);
        if (tags.RootElement.TryGetProperty("models", out var models) &&
            models.ValueKind == JsonValueKind.Array &&
            models.EnumerateArray().Any(item =>
                item.TryGetProperty("name", out var name) &&
                string.Equals(name.GetString(), model, StringComparison.OrdinalIgnoreCase)))
            return;

        using var request = new HttpRequestMessage(HttpMethod.Post, new Uri(root, "api/pull"))
        {
            Content = JsonContent.Create(new { name = model, stream = false })
        };
        using var response = await Client.SendAsync(request, HttpCompletionOption.ResponseHeadersRead, cancellationToken);
        var body = await response.Content.ReadAsStringAsync(cancellationToken);
        response.EnsureSuccessStatusCode();
        if (body.Contains("\"error\"", StringComparison.OrdinalIgnoreCase))
            throw new InvalidOperationException("Az Ollama nem tudta letölteni a modellt: " + body[..Math.Min(body.Length, 500)]);
    }
}
