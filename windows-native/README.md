# CHASE Windows 11 preview

Native Windows desktop client built with .NET 8 WPF. The current UI uses a dark gradient / cyan / violet visual system shared with the Android direction.

## Current functionality
- Native Windows 11 chat shell.
- OpenAI-compatible chat-completions runtime for Ollama, LM Studio and compatible hosted providers.
- Default local Ollama endpoint: `http://localhost:11434/v1`, model `qwen3:8b`. At startup, CHASE checks Ollama's local model list and automatically pulls the configured model if it is missing. Settings also provides a manual **Modell letöltése / ellenőrzése Ollamával** action. Ollama itself must already be installed and running; CHASE does not silently install third-party runtimes.
- Configure the endpoint, model and optional API key through **Modellbeállítások**.
- API keys are encrypted with Windows DPAPI for the current Windows user and are not written in plaintext to the settings file.
- Plain HTTP is accepted only for loopback/local Ollama endpoints; remote endpoints must use HTTPS.
- Adjustable Windows inference strength: **Balanced** (16 messages / 2,048 output tokens), **Strong** (32 / 4,096), and **Maximum** (48 / 8,192). The profile also adjusts temperature and per-message context budget.
- The model name is independently configurable; a stronger profile does not turn a small model into a larger one. Actual reasoning quality depends on the selected model, available RAM/VRAM, provider support and model context limits.
- The default Windows recommendation is Qwen3 8B, while Android keeps its separate smaller-device baseline. Larger models such as 14B/32B can be selected manually when installed and supported by the PC.
- Request timeout and cancellation support.
- The default CHASE persona is prepended to every provider request: natural Hungarian by default, direct, collaborative, proactive, context-aware and honest about results.
- A user-selected project workspace can be opened from the main screen; the **Programozási Autopilot** shortcut selects a folder and enables the explicit YOLO workspace mode, while **Fájlok megnyitása** opens that folder in Explorer. The opt-in Autopilot agent maps folders, reads bounded text files, searches source, edits files with backups, stages multi-file changes before replacement and attempts rollback if a later replacement fails, runs allowlisted builds/tests, receives the output and can repair failures in later turns. It performs up to 64 tool turns per run, with a 90-minute cancellation window and a Continue action when the turn budget is reached.
- The original task and pending/resumable state are stored with the local conversation, so a stopped or interrupted run can be continued after restart. Autopilot now uses sequential planner, implementer and independent-reviewer roles with the configured model; the reviewer inspects the result and can run additional fixes/checks before completion. A separate local-only workspace memory stores up to 6,000 characters of durable project facts and verified decisions per selected folder; memory is keyed by a hash of the canonical folder path, excludes credential-like content, and is rechecked against current files. For safety, the workspace folder must be selected again and YOLO re-enabled before resuming; the app does not silently reuse a previously authorized folder. Secret/key files, generated folders, binaries, Git metadata and reparse points are excluded. The doubled per-turn budgets are up to 10 file writes (512 KB each), 6 developer commands, 6 file reads (128 KB each), 4 folder listings, and 2 searches; each search scans up to 2,000 files / 4 MB and returns up to 60 matches. Command output is capped at 32,000 characters and each command at 8 minutes.
- Allowed verification commands include .NET build/test/restore, Flutter analyze/test/build, npm build/test/lint/typecheck, Python pytest/unittest, Cargo build/test, Go build/test, and Java/Android Gradle and Maven verification. Windows npm/Flutter/Gradle/Maven batch launchers are invoked only with fixed allowlisted arguments; arbitrary shell commands are not exposed. Multi-file edits are staged with backups and rollback is attempted if a replacement fails.
- Build/test scripts in the selected workspace execute code. Use Autopilot only with a workspace whose source and build scripts you trust. Credentials, MFA, OAuth consent, payment, publishing and destructive/security-sensitive actions remain user-controlled.
- Multiple conversations can be created, selected, searched by title or message content, renamed and deleted; up to 100 conversations and 300 messages per conversation are stored locally under `%LocalAppData%\\CHASE\\chat-history.json`.
- Existing single-conversation history files are migrated on load; conversations remain local and are not cloud-synced.

## Hardware-aware model recommendation

- Hardware-aware model recommendation in Modellbeállítások: reads installed Windows physical RAM, currently available RAM, logical CPU count and OS architecture; suggests a conservative Ollama model and engine profile, which the user can apply without overwriting settings until Save.
- Hardware model sizing is an estimate, not a benchmark: dedicated GPU/VRAM and quantization are not reliably detected, and the recommended model is pulled automatically on startup when Ollama is running locally.

## Build, run and portable package
Install the .NET 8 SDK on Windows, then run:
- `dotnet build windows-native/Chase.Windows.csproj --configuration Release`
- `dotnet run --project windows-native/Chase.Windows.csproj`
- `dotnet publish windows-native/Chase.Windows.csproj --configuration Release --runtime win-x64 --self-contained true`

The GitHub Actions workflow publishes a self-contained single-file `CHASE.Windows.exe` and a Hungarian-language installer named **`seakr-setup.exe`**. The installer bundles the application and its .NET runtime, installs per-user under `%LOCALAPPDATA%\\Programs\\SeakR\\CHASE AI`, creates a Start menu shortcut, offers an optional desktop shortcut, and registers an uninstaller. It does not require administrator rights or a separate .NET installation. The setup is still unsigned and is not an MSIX or Microsoft Store package.

For local inference, install Ollama once and start its local server. CHASE automatically downloads the configured model if missing. No cloud API key is required for a local Ollama endpoint.

## Still in development
- Direct bundled llama.cpp/GGUF runtime (the current Windows client connects to an OpenAI-compatible endpoint).
- Shared conversation sync with Android, image generation, speech and GitHub tools.
- Code signing, Microsoft Store submission and physical Windows 11 device testing. The current Inno Setup installer is a single-file EXE but is not yet code-signed.

The Windows preview version is 0.4.2. The portable x64 artifact is intended for local evaluation; SmartScreen and publisher-trust prompts may appear because it is not code-signed.


### CHASE neural-cloud avatar

The Windows header includes an optional animated neural-cloud avatar made from connected nodes and lines. Toggle **CHASE gondolati felhő avatár megjelenítése** in the model settings; the preference is stored alongside local provider settings.
