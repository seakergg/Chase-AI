# CHASE native Android

This is the native Kotlin + Jetpack Compose Android application. The earlier web prototype remains available under `site/` and is not removed.

## Implemented
- Native Android activity and Compose chat UI.
- Separate local-inference interface; the UI does not pretend a model is running.
- Android system document picker for GGUF model selection.
- GGUF magic-header validation before import.
- Selected models are copied into the app-private `files/models` directory. The native runtime can therefore load a stable filesystem path instead of depending on a temporary document-provider URI.
- Model name, size and private path are persisted across app restarts.
- Removing a model from the library deletes only the app-private copy; it does not delete the user's original document.
- Java and Kotlin compilation both target JVM 17.

## Current limitation
The actual llama.cpp JNI runtime is **not integrated yet**. Model selection, validation and private-storage import are implemented, but selecting a model does not make the app capable of generating local answers. Do not describe the app as offline-capable until the JNI runtime is built and exercised on real Android hardware.

## Next stages
1. Pin and integrate a maintained llama.cpp Android-compatible source revision through CMake/NDK.
2. Add JNI model load/unload, token streaming and generation cancellation.
3. Add model-aware memory/context defaults and clear out-of-memory handling.
4. Port conversation persistence, settings and native speech input/output.
5. Test on the Moto G15 and at least one other Android device before declaring the Android release ready.

## Build
The Android debug APK is built by the GitHub Actions workflow at `.github/workflows/android-debug.yml`.
