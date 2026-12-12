using Chase.Windows.Models;
namespace Chase.Windows.Services;

/// <summary>Honest placeholder until the shared CHASE runtime is connected.</summary>
public sealed class UnconfiguredAssistantRuntime : IAssistantRuntime
{
    public Task<string> GenerateAsync(string prompt, IReadOnlyList<ChatMessage> history, CancellationToken cancellationToken)
    {
        cancellationToken.ThrowIfCancellationRequested();
        return Task.FromResult("A Windows 11 felület már elindult, de az AI-motor még nincs csatlakoztatva. A következő fejlesztési lépés a közös CHASE runtime és a helyi modelladapter bekötése.");
    }
}
