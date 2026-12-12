# NOVA preview implementation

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
