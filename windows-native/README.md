# CHASE Windows 11 preview

Native Windows desktop client built with .NET 8 WPF. The current UI uses a dark gradient / cyan / violet visual system shared with the Android direction.

## Current functionality
- Native Windows 11 chat shell.
- OpenAI-compatible chat-completions runtime for Ollama, LM Studio and compatible hosted providers.
- Default local Ollama endpoint: `http://localhost:11434/v1`, model `qwen2.5:3b`.
- Configure the endpoint, model and optional API key through **Modellbeállítások**.
- API keys are encrypted with Windows DPAPI for the current Windows user and are not written in plaintext to the settings file.
- Plain HTTP is accepted only for loopback/local Ollama endpoints; remote endpoints must use HTTPS.
- Bounded conversation context (last 20 messages, 12,000 characters per message), request timeout and cancellation support.
- The default CHASE persona is prepended to every provider request: natural Hungarian by default, direct, collaborative, proactive, context-aware and honest about results.
- A user-selected project workspace can be opened from the main screen. The selected folder is the boundary for agent file operations.
- Multiple conversations can be created, selected, searched by title or message content, renamed and deleted; up to 100 conversations and 300 messages per conversation are stored locally under `%LocalAppData%\\CHASE\\chat-history.json`.
- Existing single-conversation history files are migrated on load; conversations remain local and are not cloud-synced.

## Build and run
Install the .NET 8 SDK on Windows, then run:
- `dotnet build windows-native/Chase.Windows.csproj --configuration Release`
- `dotnet run --project windows-native/Chase.Windows.csproj`

For local inference, install Ollama separately, start its local server, and pull a model compatible with your device. No cloud API key is required for a local Ollama endpoint.

## Still in development
- Direct bundled llama.cpp/GGUF runtime (the current Windows client connects to an OpenAI-compatible endpoint).
- Shared conversation sync with Android, image generation, speech, GitHub tools and workspace/YOLO integration.
- Installer/package signing and physical Windows 11 device testing.
