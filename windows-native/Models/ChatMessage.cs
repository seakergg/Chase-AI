namespace Chase.Windows.Models;
public sealed record ChatMessage(string Role, string Content, DateTimeOffset CreatedAt)
{
    public bool IsUser => Role == "user";
}
