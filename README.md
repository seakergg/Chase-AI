# CHASE AI

Standalone, Hungarian-first, cross-platform personal AI assistant. This repository is the independent home of CHASE; it is no longer developed inside the SeakR source tree.

## Current preview

The first runnable browser prototype is in `site/index.html`. The product is named CHASE AI.

### Included
- Rebranded product identity: CHASE AI (the legacy NOVA storage/export identifiers remain supported to preserve existing conversations).
- Responsive standalone chat UI.
- Local conversation history, rename/delete, JSON export and validated import.
- Provider choices: browser-local WebLLM, OpenAI API, and OpenAI-compatible endpoints (for example Ollama / LM Studio with CORS configured).
- User-configurable generation settings: response token budget (128–32768, subject to model/device limits), conversation context window (1–200 messages), temperature, and custom personality/work-style instructions.
- API keys are held only in page memory and are excluded from local storage and exports.
- Remote request timeout and cancellation.
- Explicit Hungarian voice dictation and optional browser/native Android speech playback. In a Capacitor native build, the speech-recognition adapter requests permission after the user starts dictation. Recognized text is inserted into the composer and is never sent automatically.

## Development

Requirements: Node.js 22+ and npm.

```sh
npm install
npm run build
```

Serve the `site` directory over HTTPS or localhost and open the page. WebGPU and browser speech recognition depend on browser/device support.

## Roadmap
1. Stabilize the conversation/provider runtime and add automated tests.
2. Verify native Android speech recognition and text-to-speech on real devices, including cancellation, permissions, and Bluetooth audio routing.
3. Add permission-gated Android capabilities and user-confirmed actions.
4. Add desktop packaging and cross-device sync.
5. Integrate CHASE into SeakR AI only after the standalone application is stable and tested.

## Security and honest capability boundaries
CHASE must request permissions when needed, keep credentials out of source control, and wait for explicit operation results before reporting success. Destructive, financial, account-security, and message-sending actions require appropriate confirmation. It must not bypass OS security, silently collect private data, or claim literally unlimited access.

## Current limitations
The Android app is a native Kotlin + Jetpack Compose application with a JNI bridge to llama.cpp for local GGUF inference, including token streaming and bounded conversation history. The latest skill changes are awaiting Android CI validation; real-device performance and compatibility still require testing. The previous browser/WebGPU prototype remains in `site/`. Native Android speech-recognition and text-to-speech adapters are included, but they have not yet been verified on physical devices. Background/always-on listening, headset gesture activation, native device actions, cloud sync, and desktop-native tools are not implemented. Bluetooth routing and speech behavior require real-device verification.

- Optional, user-triggered Hungarian speech playback for assistant replies through browser speech synthesis or the Capacitor Android text-to-speech adapter. Playback never starts automatically and can be stopped from the same message control.


## Android debug build

Every push to `main` and every manual run of the **CHASE native Android debug APK** workflow compiles the Kotlin + Jetpack Compose application in `android-native/` and uploads it as the `chase-android-debug` workflow artifact. The APK is an unsigned development build, not a Play Store release. Install and test it on a physical Android device before treating microphone, speech output, and Bluetooth routing as verified.


## Native skills

The Android **Skillek** screen currently includes a programming mode that injects specialist instructions into the local model's system message, plus image generation through the OpenAI Images API (`gpt-image-2.6-flare`). Image generation requires an API key supplied by the user at runtime; CHASE keeps it only in screen memory and does not persist it. API use may incur charges. Generated PNGs can be exported through Android's document picker. The programming skill currently guides code generation, review and debugging; autonomous multi-file editing and build/test execution by the model are follow-up work.


### Programming skill project context
The native programming skill can now attach up to four text files selected through Android's document picker. Their combined context is capped at 4,000 characters, binary files are rejected, and file contents stay on-device for the local model request. The attached files are read-only context: this stage does not silently edit or overwrite them. The programming response can propose patches or replacement code for review.


### Saving generated code
When Programming mode is active, assistant messages containing a fenced code block show a **Kód mentése…** action. It exports the first code block through Android's document picker, using a file extension inferred from its language tag. The user chooses the destination and filename; no existing file is overwritten automatically.


## Windows 11 preview
The native Windows 11 .NET 8 WPF client now has an OpenAI-compatible chat runtime for local Ollama/LM Studio endpoints and HTTPS providers. Provider settings are configurable in-app; API keys are encrypted with Windows DPAPI for the current user. Direct bundled llama.cpp/GGUF inference, workspace tools and device integrations remain in development. See windows-native/README.md for setup details.

## Android YOLO mode
The programming skill includes an opt-in YOLO mode for automatic tagged text-file replacements in a user-selected workspace. It creates backups and limits each response to five files (256 KB each); it does not execute commands, delete files, modify credentials or bypass separate GitHub commit confirmation.
