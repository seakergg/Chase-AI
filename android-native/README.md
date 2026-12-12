# CHASE native Android

This is the first native Kotlin + Jetpack Compose application shell. It replaces the Capacitor wrapper as the intended Android application architecture.

## Current state
- Native Android activity and Compose chat UI.
- Separate local-inference interface so UI and model runtime remain decoupled.
- The inference implementation is deliberately a placeholder: no model is loaded and replies are not generated locally yet.

## Next implementation stage
Integrate a maintained Android-compatible llama.cpp JNI runtime, GGUF model discovery/import, model metadata and context configuration, streaming token output, cancellation, and device-memory-aware defaults. Do not label the app offline-capable until a real model has been loaded and exercised on target hardware.
