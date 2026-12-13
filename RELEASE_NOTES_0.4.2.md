# CHASE AI 0.4.2 — Development Preview

## Highlights
- Native Android and Windows 11 preview applications.
- Optional animated neural-cloud avatar on both platforms, with a persistent visibility preference.
- Android local GGUF inference through llama.cpp, token streaming, Hungarian speech conversation and optional Hello Chase foreground wake listener.
- Android Programming skill with selected project context, bounded YOLO file editing, local workspace memory and restricted Accessibility-based screen automation.
- Windows OpenAI-compatible provider runtime, DPAPI-protected API key, hardware-aware model recommendation and local conversation history.
- Windows workspace Autopilot with explicit workspace selection, opt-in YOLO, backups, bounded multi-file changes, allow-listed build/test commands, multi-step continuation and local project memory.
- Windows navigation shortcuts for Programming Autopilot and opening the selected workspace.
- Voluntary Buy us a coffee link in application settings.

## Build artifacts
The GitHub Actions workflows publish temporary artifacts:
- `chase-android-debug`: Android debug APK for device testing.
- `chase-android-release-unsigned`: unsigned Android release APK for local validation only.
- `seakr-setup-exe`: one-file Hungarian `seakr-setup.exe` installer bundling the self-contained Windows app and .NET runtime.
- `chase-windows-x64-single-file`: standalone self-contained `CHASE.Windows.exe`.

Artifacts are retained for 14 days. They are not permanent GitHub Releases. The Android release APK is unsigned; the Windows application is not packaged as MSIX and is not code-signed.

## Important limitations
- Physical Moto G15 and Windows 11 validation is still required.
- Hello Chase depends on Android's on-device Hungarian speech recognition and foreground microphone rules. Detection posts a notification; the user must tap it to open CHASE. Battery use can be significant.
- Android local inference is CPU-based; model size and available RAM strongly affect speed.
- Android YOLO does not provide unrestricted shell or build-command execution.
- Windows currently uses an OpenAI-compatible endpoint; the local Ollama model must be installed separately.
- The two native apps do not yet share one compiled inference core or synchronized conversations.
- MSIX packaging, code signing, Microsoft Store submission and Play Store signing are not included.

## Version
- Android: versionCode 5 / versionName 0.4.2.
- Windows: 0.4.2.
