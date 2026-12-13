# CHASE native Android

This is the native Kotlin + Jetpack Compose Android application. The earlier web prototype remains available under `site/` and is not removed.

## Implemented
- Native Android activity and Compose chat UI with a dark navy / cyan / violet visual theme and rounded glass-like panels.
- A consistent default CHASE persona is injected into every local-model request: direct, natural Hungarian by default, context-aware, proactive, concise when appropriate and honest about tool/build results.
- First launch automatically downloads the Apache-2.0 Qwen2.5 1.5B Q4_K_M GGUF model (approximately 0.99 GB) from Hugging Face after legal acceptance, validates the GGUF header, and stores it in app-private storage. Download progress is shown and the user can retry from the Modell action. Manual GGUF import remains available.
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
- GitHub workspace supports fine-grained personal access tokens, repository listing, folder browsing, text-file editing and explicit commit confirmation to the selected repository's default branch. Tokens are encrypted with an AES-GCM key held by Android Keystore; they are not written to source files or logs. Use the minimum repository permissions: Metadata read-only and Contents read/write.

## Android editions and Play Protect
The app now has two separately built editions:
- **CHASE AI Standard** (`standard` flavor): normal chat, local models, voice/call mode, Hello Chase, file workspace, GitHub integration and YOLO file editing. It does **not declare an Android AccessibilityService**, so it cannot read other apps' screen contents or automate their taps.
- **CHASE AI Automation** (`automation` flavor): includes the optional AccessibilityService for user-enabled screen automation. Android Settings displays this additional capability. Enable it only when needed.

This separation reduces the sensitive capabilities declared by the Standard APK. It does not guarantee Play Protect approval; Google makes its own reputation and behavior assessment. Do not disable Play Protect. If it still blocks Standard, use Google's official Play Protect appeal/review flow and provide the exact detection text.

The editions use different application IDs and can be installed side by side. Both are branded **CHASE AI**.

## Runtime notes
- The workflow builds debug APKs for both editions, plus unsigned release APKs. Debug APKs are signed with the CI debug key and are for testing, not public production distribution.
- A successful CI run and physical-device tests are still required before calling the app release-ready.
- The initial backend uses CPU inference. GPU offload and hardware-specific memory tuning are subsequent stages. Token streaming is implemented but still requires Android CI and physical-device validation.
- GGUF compatibility depends on the architecture and operators supported by the pinned llama.cpp revision. Large models may exceed device memory; start with a small quantized model.
- The runtime does not bypass Android permissions, hardware limits, or model/provider policies.

## Build
The GitHub Actions workflow `.github/workflows/android-debug.yml` builds four artifacts:
- `chase-android-standard`: installable Standard debug APK (no AccessibilityService).
- `chase-android-automation`: installable Automation debug APK (includes AccessibilityService).
- `chase-android-standard-release-unsigned`: unsigned Standard release APK.
- `chase-android-automation-release-unsigned`: unsigned Automation release APK.

Workflow artifacts are temporary downloads (14-day retention). Release APKs still require a stable release signing key before distribution or updating existing installations.

## Native skills
- **Programozás:** selectable programming-specialist system instructions are passed into the local llama.cpp model for code writing, debugging, refactoring and project guidance. The skill supports selected project context, opt-in YOLO file editing and a multi-turn tool-result feedback loop with sequential planner, implementer and reviewer roles. The Standard edition can edit user-selected workspace files but cannot automate other apps' screens. Screen automation is available only in the Automation edition.
- **Képgenerálás:** the Skills screen calls `POST /v1/images/generations` using `gpt-image-2.6-flare`, displays the returned PNG and lets the user export it through Android's document picker. An authorized OpenAI API key must be entered for the current screen session; it is not persisted. Image API usage may incur charges. Do not embed keys in source code or commit them.

### Programming skill: selected project files
The Programming skill can read up to four files explicitly selected with Android's document picker. Files are read as UTF-8 text, binary content is rejected, and combined prompt context is capped at 4,000 characters. The contents are passed directly to the local model and are not uploaded or persisted by this feature.

### Saving generated code
In Programming mode, assistant replies containing a fenced code block expose a save action. CHASE exports the first fenced block as UTF-8 through Android's `CreateDocument` flow, suggesting an extension based on the language tag. The user chooses the destination and filename; the feature does not overwrite existing files or execute generated code.

### Opt-in YOLO mode
The Programming screen includes an opt-in YOLO switch. When enabled, the model may return complete file replacements using CHASE_FILE path markers; the app applies only those marked files to the previously selected SAF workspace without per-file approval. Paths are relative and traversal is rejected. Each response is limited to ten files and each file to 512 KB. Existing text files are backed up in the workspace's .chase-backups folder before overwrite. Binary files are rejected. The agent can keep up to 6,000 characters of durable project memory per selected SAF workspace in app-private storage; credential-like notes are rejected and the memory is never synced to a server. GitHub commits retain their explicit confirmation dialog.

### Android call mode and long-form reading
- Call mode uses Android TextToSpeech with the Hungarian locale and streams generated response text into speech chunks while local inference is still running.
- With microphone permission granted, the app uses Android `SpeechRecognizer` directly: recognized speech is submitted automatically, CHASE responds aloud, and listening resumes after speech playback finishes. The optional Hello Chase service adds an explicit, foreground, on-device wake phrase listener; it requires a supported Hungarian offline recognizer, a visible persistent notification and microphone permission. When it hears the phrase it posts a notification; Android requires the user to tap that notification to open the app.
- The user can disable call mode or stop speech. Android audio routing determines whether playback and microphone input use the phone or a connected Bluetooth headset.
- The PDF action extracts selectable text with PDFBox and queues it to TextToSpeech in bounded chunks. Password-protected PDFs and image-only/scanned PDFs are not supported yet; scanned documents still need OCR. Very large documents are bounded by a one-million-character extraction cap.
- Common exact counting requests such as “számolj el ezerig” are handled deterministically from 1 to 1,000 rather than relying on a language model's output-token budget. Other open-ended long answers still depend on the selected model and generation limits.

## Hello Chase wake phrase
- Settings can start or stop an explicitly user-enabled foreground microphone service. It uses Android's on-device SpeechRecognizer only; it does not fall back to a cloud recognizer.
- The service listens for “Hello Chase” while active and displays a persistent microphone notification with a stop action. On detection it posts a notification that opens CHASE when tapped; the app then switches into its normal voice conversation mode.
- Android may restrict background microphone services, battery optimization may stop recognition, and Hungarian offline language support varies by device. The feature must be validated on the target phone; it is not guaranteed wake-word hardware support or a screen-unlock bypass.

## Python screen automation (Automation edition only)
- The Automation edition bundles Python 3.11 using Chaquopy and declares an Android AccessibilityService. The user must explicitly enable CHASE's service in Android Settings.
- It exposes visible non-password labels and supports coordinate taps, ordinary focused-field text entry and Back navigation. Password, passcode, OTP, recovery-code and payment credentials must be entered by the user in the official app/site flow.
- OAuth consent, MFA, CAPTCHA, permission prompts and security checks remain user-controlled. The Python task interface is deliberately bounded; it is not a general-purpose unrestricted Python runtime.

## Explicit screen-automation opt-in
- Screen automation is off by default. The app does not open Android Accessibility settings automatically.
- The first time CHASE needs screen automation, it displays a separate in-app explanation and asks the user to continue. Only after confirmation does it open Android's Accessibility settings; the user must enable CHASE there as a second, system-controlled step.
- The service checks a separate app opt-in preference when connecting and disables itself if the user has not confirmed inside CHASE. Python screen tasks are not run unless both the app opt-in is present and the Android service is connected.
- Declining the prompt leaves screen automation disabled. The user can later start the flow from Settings -> Képernyővezérlés.
- This opt-in improves transparency and ensures the feature is not active by default. It does not guarantee Play Protect approval; Google independently evaluates app behavior and distribution reputation.


## Legal documents
- The first launch displays mandatory acceptance of the Terms of Service and acknowledgement of the Privacy Policy. The app stores the accepted document version locally and asks again when the version changes.
- Full documents are maintained at the repository root: `TERMS_OF_SERVICE.md` and `PRIVACY_POLICY.md`.
- The current privacy notice describes the observed implementation. Before public distribution, the publisher must add its legal identity and direct contact details and verify the legal basis, retention periods and exact third-party processor list with qualified counsel.
