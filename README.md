# CHASE AI

Standalone Hungarian-first AI assistant for Android and Windows 11. The native apps share the CHASE product direction and agent protocol concepts, but they do **not** yet share one compiled cross-platform inference core.

## Preview release 0.4.2

See [RELEASE_NOTES_0.4.2.md](RELEASE_NOTES_0.4.2.md) for the version summary and known limitations.

This is a feature-complete **development preview**, not a certified public release. The repository builds separate native packages:

- **Android:** Kotlin + Jetpack Compose, JNI bridge to llama.cpp, local GGUF inference, Hungarian voice conversation, optional Hello Chase foreground wake listener, programming tools, and optional neural-cloud avatar.
- **Windows 11:** .NET 8 WPF client, configurable OpenAI-compatible provider, local Ollama/LM Studio support, DPAPI-protected API key storage, hardware-aware model recommendation, multi-conversation history, programming workspace Autopilot and optional neural-cloud avatar.
- **Browser prototype:** retained under `site/` for the earlier WebLLM/OpenAI-compatible workflow.

## Downloads from GitHub Actions

After a workflow completes, open the repository's **Actions** tab, select the latest successful run, and download its artifact:

- `chase-android-debug`: installable development APK for device testing.
- `chase-android-release-unsigned`: optimized but **unsigned** release APK; it is not ready for Play Store submission.
- `seakr-setup-exe`: one-file Hungarian Windows installer (`seakr-setup.exe`) bundling the app and .NET runtime; installs per-user and adds Start menu/uninstall entries.
- `chase-windows-x64-single-file`: the standalone `CHASE.Windows.exe` without the installer wrapper.

Artifacts are temporary workflow downloads (14-day retention), not permanent GitHub Releases. The Windows installer is currently unsigned and is not an MSIX/MS Store submission package. Windows may show an unknown-publisher warning until code signing is configured.

## Android setup and limitations

- Select/import a compatible quantized GGUF model. Inference currently uses CPU; device RAM, heat and model size determine practical performance.
- Programming + YOLO can edit a selected SAF workspace with backups and bounded file changes. Screen automation requires the user to enable CHASE's AccessibilityService. Android cannot run arbitrary project build commands from the workspace agent.
- Call mode uses Android SpeechRecognizer and TextToSpeech. Hello Chase is an explicitly enabled foreground on-device recognizer; it requires a compatible Hungarian offline speech package and microphone permission. Detection posts a notification that the user must tap; it cannot silently unlock or force-open the app.
- Bluetooth microphone and playback routing depend on Android and the connected headset.
- Image generation requires an authorized OpenAI Images API key entered at runtime; API usage may incur separate charges. The key is not persisted by the Android feature.
- Scanned PDFs need OCR, which is not included yet.

## Windows setup and limitations

- Install Ollama or another OpenAI-compatible endpoint separately. Default local endpoint: `http://localhost:11434/v1`; default suggested model: `qwen3:8b`. The model must be downloaded separately.
- Hardware recommendation reads RAM, available RAM, CPU thread count and architecture. It cannot reliably estimate dedicated GPU VRAM or model quantization.
- Workspace Autopilot works only inside a user-selected folder, with bounded file edits, backups and allow-listed build/test commands. Build scripts execute code, so only use trusted workspaces.
- API keys are protected using Windows DPAPI for the current Windows user. Local HTTP is limited to loopback; remote endpoints require HTTPS.

## Build from source

Requirements: Node.js 22+, Android SDK/NDK + Java 21 for Android, and .NET 8 SDK on Windows.

```sh
npm install
npm run build
```

Android:
```sh
cd android-native
gradle --no-daemon :app:assembleDebug
```

Windows:
```sh
dotnet publish windows-native/Chase.Windows.csproj --configuration Release --runtime win-x64 --self-contained true
```

## Security and honest capability boundaries

CHASE requests operating-system permissions when needed, keeps credentials out of source control, and reports tool/build outcomes honestly. OAuth consent, MFA, CAPTCHA, passwords, publishing, payments and destructive/security-sensitive actions remain user-controlled. YOLO means bounded automatic workspace edits after explicit opt-in; it does not mean unrestricted shell, hidden access or bypassing platform security.

## Before public release

The current 0.4.2 preview still needs successful release-build verification and hands-on testing on the target Moto G15 and a Windows 11 machine. Android wake-word reliability, microphone routing, battery impact, Windows installer/signing, MSIX packaging and Microsoft Store submission have not been certified. Conversation sync and a genuinely shared cross-platform core are also still future work.
