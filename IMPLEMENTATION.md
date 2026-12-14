# CHASE preview implementation

## Included
- Standalone responsive browser UI in `site/index.html`.
- Local conversation history, rename/delete, settings, JSON export and validated import.
- Browser-local WebLLM, OpenAI API, and OpenAI-compatible endpoint providers.
- API credentials held only in page memory; excluded from local storage and exports.
- HTTPS validation for remote endpoints (HTTP allowed only for localhost/loopback).
- Remote request timeout and cancellation.
- Explicit Hungarian browser dictation and a Capacitor native speech-recognition adapter. Both insert recognized text into the composer without auto-sending.

## Build
`npm install` followed by `npm run build`. The build bundles the native voice adapter and checks inline/module JavaScript syntax.

## Limitations
- Browser-local inference depends on WebGPU support and device memory.
- Compatible endpoints must be browser-reachable and allow CORS.
- Browser speech support varies. Native speech recognition requires an available Android speech service and user-granted permission.
- Bluetooth microphone routing and earbud controls need real-device testing.
- Always-on/background listening, headset gesture activation, native Android actions, cloud sync, desktop-native tools, and a distributable Android release are not implemented yet.
- This is a standalone preview, not a finished Android or desktop application.

## Browser preview call mode
- Added an explicit **Hívás mód** toggle for a foreground, user-started, Hungarian voice conversation.
- Recognized speech is submitted automatically after the recognition service ends the turn; the assistant reply is spoken, then listening resumes while call mode remains enabled.
- The user can end the session at any time. The microphone is not active in the background; ending the session, hiding the page, or leaving the page stops both microphone capture and speech output.
- A no-speech timeout retries listening; permission/service errors end call mode and show a status message.
- Browser speech recognition and speech synthesis availability vary by browser/device. This preview behavior is not a guarantee of full-duplex audio or always-on listening.

## Optional speech output
Assistant messages expose a per-message **Felolvasás** control only when the browser provides `speechSynthesis`. Playback uses the `hu-HU` language tag, prefers an installed Hungarian voice when available, and is user-initiated only. The same control stops the active utterance. Playback is cancelled when a new prompt is submitted, the user switches conversations, or the page is hidden/unloaded. Browser/WebView support and voice availability vary by device; native Android TTS is not yet implemented or device-tested.


## Native Android speech output
The Capacitor Android path uses `@capacitor-community/text-to-speech` 6.x (Capacitor 7-compatible). It checks whether `hu-HU` is reported as supported before speaking, uses a flush queue so a new utterance replaces an old one, and exposes an explicit stop control. The plugin's `speak()` promise resolves when playback ends; actual Android engine availability and Bluetooth audio routing still require device verification.


## Native Android skills (first stage)
- Skills screen and registry for programming and image generation.
- Programming skill instructions are passed through Kotlin/JNI into the llama.cpp system message.
- Image generation uses the OpenAI Images API with `gpt-image-2.6-flare`; the API key is held only in Compose screen state and is not persisted. Generated images can be exported as PNG using Android's document picker.
- The programming skill is currently a specialist prompt, not yet an autonomous agent with permissioned file editing, terminal execution or test-running tools.
- Image generation requires a separately authorized API key and may incur API charges; it is not included automatically with a ChatGPT subscription.


### Programming skill project context
- Added explicit multi-file selection through Android's Storage Access Framework.
- Up to four selected files are read as UTF-8; binary files and files above the per-file byte limit are rejected.
- Total attached source context is capped at 4,000 characters and recent chat history is reduced for these requests to protect the small local model context window.
- File contents are passed to local inference only and are not persisted by this feature. The skill is read-only and must propose changes rather than claiming to have edited files.


### Programming code export
- Added first-fenced-code-block extraction with a language-to-extension mapping.
- Programming-mode assistant messages can save that code block as UTF-8 using Android's Storage Access Framework document picker.
- The user explicitly chooses the destination and filename; CHASE does not overwrite files or execute generated code.
- The programming prompt asks for a complete file in one language-tagged code block when the user requests a complete source file.
