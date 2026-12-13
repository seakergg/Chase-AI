# CHASE native Android

This is the native Kotlin + Jetpack Compose Android application. The earlier web prototype remains available under `site/` and is not removed.

## Implemented
- Native Android activity and Compose chat UI with a dark navy / cyan / violet visual theme and rounded glass-like panels.
- A consistent default CHASE persona is injected into every local-model request: direct, natural Hungarian by default, context-aware, proactive, concise when appropriate and honest about tool/build results.
- GGUF document picker, GGUF magic-header validation and copy into app-private storage.
- Model name and size persisted across app restarts.
- Native chat transcript persisted locally between launches (last 200 messages; per-message text capped at 12,000 characters), with an explicit new-chat action.
- Inference can be cancelled from the chat UI; the native decode loop checks the cancellation flag between prompt batches and generated tokens.
- Recent conversation turns (up to 8 messages and 6,000 characters total) are passed into the model chat template for multi-turn local conversations.
- Removing a model deletes only the app-private copy; the original user file is not deleted.
- llama.cpp is fetched from the pinned upstream revision `bbad387cf9a58ed19722e3a14ea7bdf35331f067` during the Android CMake build; its GGML submodule is fetched with it.
- JNI bridge for CPU model loading, chat-template formatting, prompt tokenization, token sampling and local text generation.
- Generated token pieces are forwarded through a Kotlin callback to the Compose chat bubble as inference runs; the chat auto-scrolls during generation and cancellation remains available. JNI converts complete UTF-8 sequences to UTF-16 before invoking Kotlin, avoiding split multibyte characters.
- Android supports arm64-v8a and x86_64 builds. The initial runtime uses a conservative 2,048-token context and up to four CPU threads.

- Android file workspace uses the Storage Access Framework for user-selected folders; it supports browsing, creating, editing and deleting text files within the granted tree.
- GitHub workspace supports fine-grained personal access tokens, repository listing, folder browsing, text-file editing and explicit commit confirmation to the selected repository's default branch. Tokens are encrypted with an AES-GCM key held by Android Keystore; they are not written to source files or logs. Use the minimum repository permissions: Metadata read-only and Contents read/write. OAuth/device-flow sign-in and branch creation are not implemented yet.

## Runtime notes
- The Android workflow builds both a debug APK and an unsigned release APK artifact. A completed successful workflow and physical-device tests are still required before calling the app release-ready.
- The initial backend uses CPU inference. GPU offload and hardware-specific memory tuning are subsequent stages. Token streaming is implemented but still requires Android CI and physical-device validation.
- GGUF compatibility depends on the architecture and operators supported by the pinned llama.cpp revision. Large models may exceed device memory; start with a small quantized model.
- The runtime does not bypass Android permissions, hardware limits, or model/provider policies.

## Build
The GitHub Actions workflow `.github/workflows/android-debug.yml` installs Android SDK, NDK and CMake, builds both debug and unsigned release APKs, and uploads separate artifacts. The release APK is not signed for Play Store distribution.


## Native skills
- **Programozás:** selectable programming-specialist system instructions are passed into the local llama.cpp model for code writing, debugging, refactoring and project guidance. The skill supports selected project context, opt-in YOLO file editing, bounded Python screen automation and a multi-turn tool-result feedback loop and sequential planner, implementer and independent-reviewer roles using the selected local model. The Android runtime still cannot execute arbitrary project build commands.
- **Képgenerálás:** the Skills screen calls `POST /v1/images/generations` using `gpt-image-2.6-flare`, displays the returned PNG and lets the user export it through Android's document picker. An authorized OpenAI API key must be entered for the current screen session; it is not persisted. Image API usage may incur charges. Do not embed keys in source code or commit them.


### Programming skill: selected project files
The Programming skill can read up to four files explicitly selected with Android's document picker. Files are read as UTF-8 text, binary content is rejected, and combined prompt context is capped at 4,000 characters. The contents are passed directly to the local model and are not uploaded or persisted by this feature. This selected context can be used together with the opt-in YOLO workspace editor. The context itself remains bounded and is not uploaded by the file picker.


### Saving generated code
In Programming mode, assistant replies containing a fenced code block expose a save action. CHASE exports the first fenced block as UTF-8 through Android's `CreateDocument` flow, suggesting an extension based on the language tag. The user chooses the destination and filename; the feature does not overwrite existing files or execute generated code.


### Opt-in YOLO mode
The Programming screen includes an opt-in YOLO switch. When enabled, the model may return complete file replacements using CHASE_FILE path markers; the app applies only those marked files to the previously selected SAF workspace without per-file approval. Paths are relative and traversal is rejected. Each response is limited to ten files and each file to 512 KB. Existing text files are backed up in the workspace's .chase-backups folder before overwrite. Binary files are rejected. The Android agent can also use its restricted Python screen automation in the same multi-step loop. It can keep up to 6,000 characters of durable project memory per selected SAF workspace in app-private storage; credential-like notes are rejected and the memory is never synced to a server. It still cannot run arbitrary shell/build commands or automatically commit to GitHub; GitHub commits retain their explicit confirmation dialog. Turn the switch off to return to the review-first workflow.


### Android call mode and long-form reading
- Call mode uses Android TextToSpeech with the Hungarian locale and streams generated response text into speech chunks while local inference is still running.
- With microphone permission granted, the app uses Android `SpeechRecognizer` directly (without launching a separate dictation screen): recognized speech is submitted automatically, CHASE responds aloud, and listening resumes after speech playback finishes. This is hands-free turn-taking. The optional Hello Chase service adds an explicit, foreground, on-device wake phrase listener; it requires a supported Hungarian offline recognizer, a visible persistent notification and microphone permission. When it hears the phrase it posts a notification; Android requires the user to tap that notification to open the app. After the tap, CHASE stops the wake listener and starts its normal Hungarian voice turn-taking mode. It cannot silently force the locked screen to open.
- The user can disable call mode or stop speech. Android audio routing determines whether playback and microphone input use the phone or a connected Bluetooth headset.
- The PDF action extracts selectable text with PDFBox and queues it to TextToSpeech in bounded chunks. Password-protected PDFs and image-only/scanned PDFs are not supported yet; scanned documents still need OCR. Very large documents are bounded by a one-million-character extraction cap.
- Common exact counting requests such as “számolj el ezerig” are handled deterministically from 1 to 1,000 rather than relying on a language model's output-token budget. Other open-ended long answers still depend on the selected model's context and generation limits.
- These features require successful Android CI validation and physical-device testing. They are not yet release-certified.


## Hello Chase wake phrase
- Settings can start or stop an explicitly user-enabled foreground microphone service. It uses Android's on-device SpeechRecognizer only; it does not fall back to a cloud recognizer.
- The service listens for “Hello Chase” while active and displays a persistent microphone notification with a stop action. On detection it posts a notification that opens CHASE when tapped; the app then switches into its normal voice conversation mode.
- Android may restrict background microphone services, battery optimization may stop recognition, and Hungarian offline language support varies by device. The feature must be validated on the target phone; it is not guaranteed wake-word hardware support or a screen-unlock bypass.

## Python screen automation (YOLO)
- The Android app bundles Python 3.11 using Chaquopy. The programming skill can emit a bounded `<CHASE_PYTHON>` task which runs only when Programming + YOLO are enabled.
- Screen access uses an Android AccessibilityService which the user must explicitly enable in Android Settings. It exposes visible non-password labels and supports coordinate taps, ordinary focused-field text entry and Back navigation.
- The Python task interface is deliberately small: `screen()`, `tap(x, y)`, `type_text(text)`, `back()`, `wait(seconds)`, `continue_task()`, `print(...)`, and bounded `range(n)`. One task is limited to 40 actions; source is limited to 24 KB.
- This is not a general-purpose unrestricted Python sandbox. Imports, file/network/shell access and arbitrary builtins are not exposed through the task DSL. The Python interpreter itself is embedded in the app.
- Password, passcode, OTP, recovery-code and payment credentials must be entered by the user in the official app/site flow. CHASE must not read or populate credential fields or bypass OAuth consent, MFA, CAPTCHA, permission prompts or security checks. After the user completes sign-in, it may continue the remaining permitted workflow.
- Accessibility control is powerful. Enable it only when you want CHASE to automate the screen, and disable it in Android Settings when finished. Physical-device testing is still required.


### Multi-step YOLO agent loop
- In Android Programming + YOLO mode, a single user task can now run through up to 48 model/tool turns without the user manually sending "continue" after each tool call. The same configured local model is prompted in distinct planner, implementer and independent-reviewer roles; this is role separation, not three separate model processes.
- On each turn the model may return bounded Python screen automation and/or complete workspace file replacements. CHASE executes the requested permitted tools, feeds their results back into the next model turn, and asks the model to decide the next step.
- The loop ends when the model returns a response without another tool call or when the 48-turn safety limit is reached. If the limit is reached, a Folytatás button lets the user continue the same task. The doubled limit provides longer autonomous runs while still preventing an accidental infinite loop; it is not proof that the requested project is complete.
- Each Python run is limited to 40 screen actions. Every tap, text entry or Back action must be preceded by `continue_task()`. Python has no general shell, filesystem or network access. The Android app cannot independently run arbitrary Gradle/npm build commands against a project folder; a desktop developer host is required for full build/test automation.
- Android screen automation requires the user to enable CHASE's AccessibilityService in system settings. Credential entry, OAuth consent, MFA and other security challenges remain user-controlled.
- The Windows 11 preview now includes a separate workspace agent host with user-selected folder scope, opt-in YOLO mode, bounded file editing, backups, an allow-listed build/test runner, cancellation, output capture and multi-step result feedback. It is not an unrestricted shell or cloud computer.


## Default CHASE personality
The Android local-model runtime always prepends `ChasePersona.systemInstruction` before the active skill instructions. It defines CHASE as a natural, direct, collaborative assistant that uses the user's language, carries relevant conversation context forward, takes initiative on practical work and reports tool/build outcomes honestly. This is a default behavior prompt, not a guarantee that every third-party or local model will follow it perfectly.


## Visual system
The native Android UI now uses a unified dark navy foundation with cyan primary actions, violet secondary accents, rounded message surfaces and high-contrast text. The design is intentionally responsive to narrow phone layouts; future iterations will consolidate the crowded top-bar actions into a compact navigation/menu surface rather than reducing the chat area.


### CHASE neural-cloud avatar

The Android header includes an optional animated neural-cloud avatar built from a lightweight Compose Canvas network of connected nodes and lines. Toggle it in **Beállítások → Gondolati felhő avatár**; the preference is stored locally on the device.


## Preview package version 0.4.2

The Android Gradle project uses versionCode 5 / versionName 0.4.2. The workflow uploads:
- `chase-android-debug`: debug APK for installation and testing.
- `chase-android-release-unsigned`: optimized unsigned release APK for local validation only.

Neither artifact is signed for public store distribution. Install and test the debug build first on the Moto G15; offline Hungarian recognition, background microphone behavior, heat and battery use must be checked on the actual device.
