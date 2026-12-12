# CHASE Windows 11 preview

This folder starts the native Windows desktop client using .NET 8 WPF. It is an initial Windows 11 shell, not a finished AI client.

## Included in this stage
- Native Windows desktop window and responsive chat layout.
- View-model and assistant-runtime interface separated from the UI.
- Honest placeholder runtime: it reports that inference is not connected instead of fabricating an AI response.
- Windows 11 manifest compatibility declaration.
- Windows CI build workflow.

## Build
Install the .NET 8 SDK on Windows, then run:
- dotnet build windows-native/Chase.Windows.csproj --configuration Release
- dotnet run --project windows-native/Chase.Windows.csproj

## Next stages
1. Connect the shared CHASE conversation/runtime contract.
2. Add local GGUF inference using the same pinned llama.cpp revision and bounded context policy as Android.
3. Add Windows Credential Manager/DPAPI-backed provider secrets.
4. Add user-selected workspace access, diff previews and the opt-in YOLO policy.
5. Add notifications, speech and startup/background behavior only with explicit Windows permissions.

The first version does not yet include model inference, GitHub actions, image generation, filesystem tools or voice input.
