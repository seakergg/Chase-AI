# CHASE AI architecture

## Components
- **Client shell:** responsive conversation UI, settings, task timeline, memory manager, and connection status.
- **Assistant runtime:** orchestration, context assembly, tool registry, cancellation, and structured action results.
- **Model adapters:** hosted APIs and local runtimes. Credentials belong in platform secure storage or a trusted server-side secret store.
- **Search adapter:** query execution, source extraction, freshness metadata, and citations.
- **Memory service:** explicit user-approved facts/preferences, scoped retrieval, retention controls, export, and deletion.
- **Tool broker:** typed capability registry with per-tool permission checks, confirmation policy, audit trail, and timeouts.
- **Platform bridges:** Android first; desktop adapters follow. Unsupported capabilities return a structured unsupported result.
- **Voice pipeline:** speech recognition, turn-taking, text-to-speech, audio focus, and Bluetooth route awareness.

## Action contract
Every tool invocation carries a stable name/version, validated bounded arguments, required permissions, confirmation requirements, a cancellation signal, and a structured result: `success`, `failed`, `cancelled`, or `unsupported`. The assistant must wait for the bridge/provider result before reporting success.

## Permission tiers
1. **Read-only:** public web search, capability discovery, and user-selected files.
2. **Reversible:** opening an app, creating a draft, or changing a reversible preference.
3. **Consequential:** sending messages, publishing, deleting data, purchases, account changes, and security-sensitive settings. Require clear just-in-time confirmation.
4. **Unavailable/prohibited:** bypassing OS security boundaries, covert surveillance, credential theft, or disabling protections.

## Android and Bluetooth
Treat earbuds as standard Bluetooth audio devices and use Android audio routing rather than depending on Xiaomi-only APIs. Microphone/speaker support depends on the active route and Android version. Headset tap activation is possible only if the earbud firmware, vendor settings, Android assistant integration, and installed app expose it; verify on the actual device. Background microphone listening is not assumed or promised.

## Voice
Browser preview uses feature-detected Web Speech API. Capacitor builds load a separate adapter using `@capacitor-community/speech-recognition`; it checks availability and permissions after the user presses the microphone control. Recognition writes into the composer and never submits automatically. It is a visible foreground session, not always-on listening.

## Integration
SeakR integration should remain a thin optional layer: reuse CHASE runtime packages, provide a SeakR authentication adapter, isolate per-user memory and credentials, and retain a feature-flagged rollback path. Do not replace existing SeakR AI until standalone CHASE passes automated and real-device tests.


## Skills
Skills are modular capabilities with a stable ID, user-facing description and bounded system instruction. The first Android skills are programming assistance (prompt injection into the selected local model) and image generation (an explicit OpenAI Images API adapter). Provider credentials remain user-supplied and ephemeral. A future tool-capable skill runtime should expose typed tools with permission checks, confirmation policy, cancellation and structured results rather than pretending that prompt instructions alone can edit files or run commands.


## Opt-in autonomous workspace edits
The Android programming skill may expose an explicit YOLO toggle. When enabled, the assistant can apply only complete, tagged text-file replacements inside the user-selected Storage Access Framework workspace. The writer validates relative paths, blocks traversal and binary content, limits each response to five files and 256 KB per file, and stores backups under .chase-backups before overwriting. It never deletes files, runs shell commands, changes credentials, publishes messages, or commits to GitHub. GitHub commits and other consequential actions retain their separate confirmation flow. Users can disable YOLO at any time.

## Windows 11 client
The first Windows client lives in windows-native/ as a .NET 8 WPF desktop shell. It depends on the shared assistant-runtime contract rather than duplicating model orchestration. The current shell deliberately reports that inference is not connected; Windows local GGUF inference, secure credential storage and workspace tools are subsequent stages.
