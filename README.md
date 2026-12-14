# CHASE AI

CHASE AI is a standalone AI assistant for Android and Windows 11. The native apps share the same product direction and agent-protocol concepts, but they do not yet use one compiled cross-platform inference core.

## Development preview

This repository contains separate native applications:

- **Android:** Kotlin and Jetpack Compose, JNI integration with llama.cpp, local GGUF inference, voice conversation, optional foreground wake listener, programming tools, and an optional neural-cloud avatar.
- **Windows 11:** .NET 8 WPF client, configurable OpenAI-compatible providers, local Ollama/LM Studio support, DPAPI-protected API-key storage, hardware-aware model recommendations, multi-conversation history, workspace Autopilot, and an optional neural-cloud avatar.
- **Browser prototype:** the earlier WebLLM/OpenAI-compatible prototype is retained under `site/`.

This is a development preview, not a certified public release.

## Downloads

Successful workflow runs publish build artifacts. The download hub is maintained in the [SeakR / CHASE AI download repository](https://github.com/seakergg/SeakR-Chase_AI-download).

Available Android artifacts include:

- `chase-android-standard` — installable Standard development APK without an AccessibilityService declaration.
- `chase-android-automation` — installable Automation development APK with the optional AccessibilityService.
- `chase-android-standard-release-unsigned` and `chase-android-automation-release-unsigned` — unsigned release APKs; these are not ready for public distribution.

Available Windows artifacts include:

- `seakr-setup-exe` — one-file Windows installer named `seakr-setup.exe`, bundling the app and .NET runtime. It installs per-user and adds Start menu and uninstall entries.
- `chase-windows-x64-single-file` — standalone `CHASE.Windows.exe` without the installer wrapper.

Actions artifacts are temporary workflow downloads. Persistent downloads are published separately as GitHub Release assets. The Windows installer is currently unsigned and is not an MSIX or Microsoft Store submission package. Windows may show an unknown-publisher warning until code signing is configured.

## Android setup and limitations

- On first launch, the app downloads the Qwen2.5 1.5B Q4_K_M GGUF model (approximately 1 GB) into app-private storage after Terms of Service and Privacy Policy acceptance. Download progress is shown; use **Download AI model** to retry if needed. Inference runs locally on the CPU, so performance depends on device memory, temperature, and model size.
- Programming and YOLO can edit files in a user-selected Storage Access Framework workspace. Changes are bounded and backed up. The Standard edition does not declare an AccessibilityService. Screen automation is available only in the separate Automation edition and requires explicit user enablement.
- Call mode uses Android SpeechRecognizer and TextToSpeech. Hello Chase is an explicitly enabled foreground on-device recognizer and requires a compatible Hungarian offline speech package and microphone permission. Detection sends a notification that the user must tap; it cannot silently unlock or force-open the app.
- Bluetooth microphone and playback routing depend on Android and the connected headset.
- Image generation requires an authorized OpenAI Images API key entered at runtime; API usage may incur separate charges. The Android feature does not persist the key.
- Scanned PDFs require OCR, which is not included yet.

## Windows setup and limitations

- Install and start Ollama. The AI runtime is not bundled. At startup, CHASE checks the configured local Ollama model and downloads it through Ollama if it is missing. Settings also provides a **Download / check model with Ollama** action.
- Default local endpoint: `http://localhost:11434/v1`.
- Default model: `qwen3:8b`.
- Remote OpenAI-compatible providers are not automatically downloaded.
- Hardware recommendations use RAM, available RAM, CPU thread count, and architecture. Dedicated GPU VRAM and model quantization cannot always be detected reliably.
- Workspace Autopilot operates only inside a folder selected by the user. It uses bounded file edits, backups, and allow-listed build/test commands. Build scripts execute code, so only use trusted workspaces.
- API keys are protected with Windows DPAPI for the current Windows user. Local HTTP is limited to loopback; remote endpoints require HTTPS.

## Build from source

Requirements: Node.js 22+, Android SDK/NDK and Java 21 for Android, and the .NET 8 SDK on Windows.

```sh
npm install
npm run build
```

Build Android:

```sh
cd android-native
gradle --no-daemon :app:assembleStandardDebug :app:assembleAutomationDebug
# Unsigned release validation:
gradle --no-daemon :app:assembleStandardRelease :app:assembleAutomationRelease
```

Build Windows:

```sh
dotnet publish windows-native/Chase.Windows.csproj --configuration Release --runtime win-x64 --self-contained true
```

## Security and capability boundaries

CHASE requests operating-system permissions when required and keeps credentials out of source control. OAuth consent, MFA, CAPTCHA, passwords, publishing, payments, and destructive or security-sensitive actions remain user-controlled.

YOLO means bounded automatic workspace edits after explicit opt-in. It does not mean unrestricted shell access, hidden access, or bypassing platform security.

## Before public release

The development preview still requires successful release-build verification and hands-on testing on target Android and Windows 11 devices. Play Protect assessment, wake-word reliability, microphone routing, battery impact, Windows installer signing, MSIX packaging, and Microsoft Store submission have not been certified. Conversation sync and a genuinely shared cross-platform core remain future work.

## Legal

- [Terms of Service](TERMS_OF_SERVICE.md)
- [Privacy Policy](PRIVACY_POLICY.md)
