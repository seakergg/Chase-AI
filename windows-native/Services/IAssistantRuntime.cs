using Chase.Windows.Models;
namespace Chase.Windows.Services;
public interface IAssistantRuntime
{
    Task<string> GenerateAsync(string prompt, IReadOnlyList<ChatMessage> history, CancellationToken cancellationToken);
}
