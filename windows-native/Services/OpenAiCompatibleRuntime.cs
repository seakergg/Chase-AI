using System.IO;
using System.Net;
using System.Net.Http;
using System.Net.Http.Headers;
using System.Text;
using System.Text.Json;
using Chase.Windows.Models;

namespace Chase.Windows.Services;

public sealed class OpenAiCompatibleRuntime : IAssistantRuntime
{
    private static readonly HttpClient Client = new() { Timeout = TimeSpan.FromSeconds(120) };

    public async Task<string> GenerateAsync(string prompt, IReadOnlyList<ChatMessage> history, CancellationToken cancellationToken)
    {
        var settings = ProviderSettingsStore.Load();
        var baseAddress = ProviderSettingsStore.ValidateEndpoint(settings.Endpoint);
        if (string.IsNullOrWhiteSpace(settings.Model))
            throw new InvalidOperationException("A modell neve nincs beállítva a Beállításokban.");

        var endpoint = baseAddress.AbsoluteUri.TrimEnd('/');
        if (!endpoint.EndsWith("/chat/completions", StringComparison.OrdinalIgnoreCase))
            endpoint += "/chat/completions";

        var profile = settings.EngineStrength switch
        {
            "balanced" => new { ContextMessages = 16, MaxCharsPerMessage = 10000, MaxOutputTokens = 2048, Temperature = 0.7 },
            "maximum" => new { ContextMessages = 48, MaxCharsPerMessage = 28000, MaxOutputTokens = 8192, Temperature = 0.6 },
            _ => new { ContextMessages = 32, MaxCharsPerMessage = 18000, MaxOutputTokens = 4096, Temperature = 0.65 }
        };

        var messages = history
            .Where(item => item.Role is "system" or "user" or "assistant")
            .TakeLast(profile.ContextMessages)
            .Select(item => new { role = item.Role, content = item.Content.Length > profile.MaxCharsPerMessage ? item.Content[^profile.MaxCharsPerMessage..] : item.Content })
            .ToList();
        messages.Insert(0, new { role = "system", content = ChasePersona.SystemInstruction });
        if (messages.Count == 0 || messages[^1].role != "user" || messages[^1].content != prompt)
            messages.Add(new { role = "user", content = prompt });

        using var request = new HttpRequestMessage(HttpMethod.Post, endpoint);
        request.Headers.Accept.Add(new MediaTypeWithQualityHeaderValue("application/json"));
        if (!string.IsNullOrWhiteSpace(settings.ApiKey))
            request.Headers.Authorization = new AuthenticationHeaderValue("Bearer", settings.ApiKey);
        request.Content = new StringContent(JsonSerializer.Serialize(new
        {
            model = settings.Model.Trim(),
            messages,
            temperature = profile.Temperature,
            max_tokens = profile.MaxOutputTokens,
            stream = false
        }), Encoding.UTF8, "application/json");

        using var response = await Client.SendAsync(request, HttpCompletionOption.ResponseHeadersRead, cancellationToken);
        var body = await response.Content.ReadAsStringAsync(cancellationToken);
        if (!response.IsSuccessStatusCode)
        {
            var detail = body.Length > 900 ? body[..900] : body;
            throw new HttpRequestException($"A modell végpontja {(int)response.StatusCode} ({response.ReasonPhrase}) hibát adott: {detail}");
        }

        using var document = JsonDocument.Parse(body);
        if (!document.RootElement.TryGetProperty("choices", out var choices) ||
            choices.ValueKind != JsonValueKind.Array || choices.GetArrayLength() == 0)
            throw new InvalidDataException("A modell válasza nem tartalmaz choices elemet.");
        var message = choices[0].GetProperty("message");
        if (!message.TryGetProperty("content", out var content) || content.ValueKind != JsonValueKind.String)
            throw new InvalidDataException("A modell válaszának content mezője hiányzik vagy nem szöveg.");
        var result = content.GetString();
        return string.IsNullOrWhiteSpace(result) ? "A modell üres választ adott." : result;
    }
}
