import fs from 'node:fs';
import { spawnSync } from 'node:child_process';

const html = fs.readFileSync('site/index.html', 'utf8');
const escapedStopSpeech = '\\nfunction stopSpeech';
if (html.includes(escapedStopSpeech)) {
  console.error('site/index.html contains a literal escaped newline before stopSpeech.');
  process.exitCode = 1;
}

const scriptStart = html.indexOf('<script type="module">');
const scriptEnd = html.indexOf('</script>', scriptStart);
if (scriptStart < 0 || scriptEnd < 0) {
  console.error('site/index.html is missing its module script.');
  process.exitCode = 1;
} else {
  const source = html.slice(scriptStart + '<script type="module">'.length, scriptEnd);
  const result = spawnSync(process.execPath, ['--check', '--input-type=module'], { input: source, encoding: 'utf8' });
  if (result.status !== 0) {
    console.error('site/index.html module syntax error: ' + (result.stderr || 'Syntax check failed'));
    process.exitCode = 1;
  }
}

for (const file of ['site/voice-native.js', 'site/tts-native.js', 'scripts/build-voice.mjs']) {
  const result = spawnSync(process.execPath, ['--check', file], { encoding: 'utf8' });
  if (result.status !== 0) {
    console.error(file + ': ' + (result.stderr || 'Syntax check failed'));
    process.exitCode = 1;
  }
}

// Guard the native voice lifecycle against accidental regressions.
const voice = fs.readFileSync('site/voice-native.js', 'utf8');
for (const [label, required] of [
  ['permission check', 'SpeechRecognition.checkPermissions()'],
  ['permission request', 'SpeechRecognition.requestPermissions()'],
  ['session invalidation', 'sessionId++'],
  ['stale-result guard', 'if (!isCurrent(currentSession))'],
  ['native stop', 'SpeechRecognition.stop()'],
  ['partial-result listener cleanup', "handle.remove().catch(() => {})"]
]) {
  if (!voice.includes(required)) {
    console.error('site/voice-native.js is missing its ' + label + ' guard.');
    process.exitCode = 1;
  }
}

// Browser preview call mode must submit voice turns, speak the reply, and resume listening only while enabled.
for (const [label, required] of [
  ['visible call-mode control', 'id="voiceCall"'],
  ['call-mode state', 'callMode=false'],
  ['hands-free listening restart', 'async function startVoiceCallListening()'],
  ['automatic submission after recognition', "$('composer').requestSubmit()"],
  ['automatic answer speech', 'if(callMode&&callAnswerToSpeak)'],
  ['resume listening after browser speech', 'if(callMode)startVoiceCallListening()'],
  ['call-mode cancellation control', "callMode=false;$('voiceCall').setAttribute('aria-pressed','false')"],
  ['foreground-only microphone cleanup', "if(document.visibilityState==='hidden'){if(callMode)endCallMode();else stopSpeech()}"]
]) {
  if (!html.includes(required)) {
    console.error('site/index.html is missing ' + label + '.');
    process.exitCode = 1;
  }
}

// Conversation-style prompt must stay natural in both text and voice interactions.
for (const [label, required] of [
  ['natural conversational persona', 'természetes, figyelmes, gördülékeny beszélgetőtárs'],
  ['context-aware replies', 'vedd figyelembe az előző üzeneteket'],
  ['concise casual chat', 'Hétköznapi csevegésben válaszolj röviden'],
  ['voice-friendly spoken language', 'Hangmódban különösen használj beszélt nyelvi'],
  ['no forced conversation continuation', 'ne erőltesd a beszélgetés folytatását']
]) {
  if (!html.includes(required)) {
    console.error('site/index.html is missing ' + label + '.');
    process.exitCode = 1;
  }
}

// Browser dictation callbacks must ignore results from cancelled sessions.
for (const [label, required] of [
  ['session-aware browser dictation start', 'async function startBrowserVoice(session)'],
  ['stale browser result guard', 'if(session!==voiceSessionId)return;'],
  ['session-aware browser dictation call', 'startBrowserVoice(session)'],
  ['immediate browser stop state reset', 'speechRecognition=null;try{recognition.stop()}catch{}setVoiceState(false)']
]) {
  if (!html.includes(required)) {
    console.error('site/index.html is missing its ' + label + ' guard.');
    process.exitCode = 1;
  }
}

const tts = fs.readFileSync('site/tts-native.js', 'utf8');
if (!tts.includes('currentRequest !== requestId') || !tts.includes('requestId++')) {
  console.error('site/tts-native.js is missing its speech cancellation guard.');
  process.exitCode = 1;
}

// Generation settings must remain user-configurable for local and remote models.
const generationGuards = [
  ['configurable response token limit', 'max_tokens:Number(state.settings.maxTokens)'],
  ['configurable remote response token limit', 'max_tokens:Number(s.maxTokens)'],
  ['configurable conversation context', 'slice(-state.settings.contextMessages)'],
  ['custom assistant instructions', 'state.settings.customInstructions'],
  ['configurable temperature', 'Number(state.settings.temperature)']
];
for (const [label, required] of generationGuards) {
  if (!html.includes(required)) {
    console.error('site/index.html is missing ' + label + '.');
    process.exitCode = 1;
  }
}
if (!html.includes('id="maxTokens"') || !html.includes('id="contextMessages"') || !html.includes('id="customInstructions"')) {
  console.error('site/index.html is missing visible generation/personality controls.');
  process.exitCode = 1;
}

if (!process.exitCode) console.log('CHASE JavaScript syntax checks passed.');

// JNI strings must cross the Java/Kotlin boundary as real UTF-8, not modified UTF-8.
const nativeJni = fs.readFileSync('android-native/app/src/main/cpp/llama_jni.cpp', 'utf8');
for (const [label, required] of [
  ['UTF-16 input decoder', 'static std::string jstring_to_utf8(JNIEnv *env, jstring value)'],
  ['UTF-16 input access', 'env->GetStringChars(value, nullptr)'],
  ['surrogate-pair decoding', '0x10000 + ((cp - 0xD800) << 10) + (low - 0xDC00)'],
  ['model path UTF-8 conversion', 'llama_model_load_from_file(path.c_str(), model_params)'],
  ['prompt UTF-8 conversion', 'const std::string user_prompt = jstring_to_utf8(env, jprompt)'],
  ['history UTF-8 conversion', 'const std::string content = jstring_to_utf8(env, content_value)']
]) {
  if (!nativeJni.includes(required)) {
    console.error('android-native JNI is missing ' + label + '.');
    process.exitCode = 1;
  }
}


// Native GitHub workspace must keep credentials encrypted and commits explicit.
const githubIntegration = fs.readFileSync('android-native/app/src/main/java/ai/chase/assistant/GitHubIntegration.kt', 'utf8');
for (const [label, required] of [
  ['Android Keystore-backed AES key', 'KeyStore.getInstance("AndroidKeyStore")'],
  ['authenticated AES-GCM token encryption', 'Cipher.getInstance("AES/GCM/NoPadding")'],
  ['encrypted token persistence', 'cipher.doFinal(token.toByteArray(Charsets.UTF_8))'],
  ['HTTPS GitHub API endpoint', 'https://api.github.com'],
  ['authenticated GitHub API requests', 'Authorization", "Bearer " + token'],
  ['contents write with current SHA', '.put("sha", file.sha)'],
  ['branch-scoped commits', '.put("branch", repo.defaultBranch)'],
  ['explicit commit confirmation', 'confirmCommit = true'],
  ['commit confirmation dialog', 'Commit jóváhagyása']
]) {
  if (!githubIntegration.includes(required)) {
    console.error('GitHub integration is missing ' + label + '.');
    process.exitCode = 1;
  }
}
const androidManifest = fs.readFileSync('android-native/app/src/main/AndroidManifest.xml', 'utf8');
const automationManifest = fs.readFileSync('android-native/app/src/automation/AndroidManifest.xml', 'utf8');
if (!androidManifest.includes('android.permission.INTERNET')) {
  console.error('Android manifest is missing the Internet permission for GitHub HTTPS.');
  process.exitCode = 1;
}


// Native skill registry: programming mode must reach the llama.cpp system prompt.
const skillSource = fs.readFileSync('android-native/app/src/main/java/ai/chase/assistant/Skills.kt', 'utf8');
for (const [label, required] of [
  ['programming skill', 'id = "programming"'],
  ['programming guidance', 'You are CHASE\'s programming specialist'],
  ['image generation skill', 'id = "image"'],
  ['OpenAI image generation endpoint', 'https://api.openai.com/v1/images/generations'],
  ['current GPT Image model', 'gpt-image-2.6-flare'],
  ['non-persistent API key handling', 'var apiKey by remember { mutableStateOf("") }'],
  ['image export flow', 'ActivityResultContracts.CreateDocument("image/png")']
]) {
  if (!skillSource.includes(required)) {
    console.error('Native skills are missing ' + label + '.');
    process.exitCode = 1;
  }
}
const nativeEngine = fs.readFileSync('android-native/app/src/main/java/ai/chase/assistant/LlamaCppEngine.kt', 'utf8');
const nativeSource = fs.readFileSync('android-native/app/src/main/cpp/llama_jni.cpp', 'utf8');
if (!nativeEngine.includes('systemInstruction: String') || !nativeSource.includes('Active skill instructions:')) {
  console.error('Active skill instructions are not connected to the native model system prompt.');
  process.exitCode = 1;
}


// Programming skill project attachments are explicit, bounded and read-only.
for (const [label, required] of [
  ['multiple-document picker', 'ActivityResultContracts.OpenMultipleDocuments()'],
  ['bounded project file count', 'uris.take(4)'],
  ['bounded project context size', 'var remaining = 4000'],
  ['binary-file rejection', "content.contains('\\u0000')"],
  ['project context is marked in the request', '[CHASE_PROJECT_CONTEXT]'],
  ['read-only project context promise', 'do not claim they were applied.']
]) {
  if (!skillSource.includes(required) && !fs.readFileSync('android-native/app/src/main/java/ai/chase/assistant/MainActivity.kt', 'utf8').includes(required)) {
    console.error('Programming skill is missing ' + label + '.');
    process.exitCode = 1;
  }
}
if (!nativeEngine.includes('if (hasProjectContext) 1200 else 6000') || !nativeEngine.includes('take(if (hasProjectContext) 4 else 8)')) {
  console.error('Programming project context is missing its reduced history budget.');
  process.exitCode = 1;
}


// Programming responses can be explicitly exported as user-chosen source files.
const mainActivity = fs.readFileSync('android-native/app/src/main/java/ai/chase/assistant/MainActivity.kt', 'utf8');
for (const [label, required] of [
  ['fenced code block extraction', 'firstCodeExportBlock'],
  ['language-based extension mapping', '"kt", "kotlin" -> "kt"'],
  ['Android document save picker', 'ActivityResultContracts.CreateDocument("text/plain")'],
  ['explicit code export action', 'Kód mentése…'],
  ['UTF-8 source export', 'code.source.toByteArray(Charsets.UTF_8)']
]) {
  if (!mainActivity.includes(required)) {
    console.error('Programming code export is missing ' + label + '.');
    process.exitCode = 1;
  }
}


// YOLO mode must remain explicitly opt-in and confined to the selected workspace.
const androidMain = fs.readFileSync('android-native/app/src/main/java/ai/chase/assistant/MainActivity.kt', 'utf8');
for (const [label, required] of [
  ['persisted explicit YOLO toggle', 'getSharedPreferences("chase-yolo"'],
  ['user-visible YOLO switch', 'Switch(checked = yoloMode'],
  ['tagged file replacement parser', '<CHASE_FILE\\s+path='],
  ['ten-file limit', 'matches.size <= 10'],
  ['per-file size limit', '524288'],
  ['Android agent prompt matches doubled file budgets', 'Never emit more than ten files, each under 512 KB.'],
  ['path traversal rejection', 'it != ".."'],
  ['workspace tree restriction', 'chase-file-workspace'],
  ['automatic backup directory', '.chase-backups'],
  ['secret file restrictions', 'fileName.endsWith(".pem")'],
  ['write preflight', 'val originalContents = mutableMapOf<String, ByteArray>()'],
  ['no command execution policy', 'Never emit deletions, shell commands, credential changes'],
  ['apply only in programming mode', 'activeSkillId == "programming" && yoloMode']
]) {
  if (!androidMain.includes(required)) {
    console.error('YOLO workspace guard is missing ' + label + '.');
    process.exitCode = 1;
  }
}

// Windows 11 preview must remain a native .NET desktop target with a CI build.
const windowsProject = fs.readFileSync('windows-native/Chase.Windows.csproj', 'utf8');
const windowsWorkflow = fs.readFileSync('.github/workflows/windows-build.yml', 'utf8');
const windowsRuntime = fs.readFileSync('windows-native/Services/UnconfiguredAssistantRuntime.cs', 'utf8');
const windowsApp = fs.readFileSync('windows-native/App.xaml', 'utf8');
for (const [label, ok] of [
  ['.NET 8 Windows target', windowsProject.includes('net8.0-windows')],
  ['WPF native UI', windowsProject.includes('<UseWPF>true</UseWPF>')],
  ['startup window is wired', windowsApp.includes('StartupUri="MainWindow.xaml"')],
  ['Windows CI runner', windowsWorkflow.includes('runs-on: windows-latest')],
  ['honest unconfigured runtime', windowsRuntime.includes('AI-motor még nincs csatlakoztatva')]
]) {
  if (!ok) {
    console.error('Windows preview is missing ' + label + '.');
    process.exitCode = 1;
  }
}


// Windows provider runtime must support OpenAI-compatible local endpoints and protect credentials.
const providerRuntime = fs.readFileSync('windows-native/Services/OpenAiCompatibleRuntime.cs', 'utf8');
const providerStore = fs.readFileSync('windows-native/Services/ProviderSettingsStore.cs', 'utf8');
const settingsWindow = fs.readFileSync('windows-native/SettingsWindow.xaml', 'utf8');
const mainWindow = fs.readFileSync('windows-native/MainWindow.xaml', 'utf8');
for (const [label, ok] of [
  ['OpenAI-compatible chat completions', providerRuntime.includes('/chat/completions') && providerRuntime.includes('choices')],
  ['bounded profile-based Windows chat history', providerRuntime.includes('TakeLast(profile.ContextMessages)') && providerRuntime.includes('profile.MaxCharsPerMessage')],
  ['request cancellation support', providerRuntime.includes('cancellationToken')],
  ['DPAPI current-user encryption', providerStore.includes('DataProtectionScope.CurrentUser') && providerStore.includes('ProtectedData.Protect')],
  ['local-only HTTP policy', providerStore.includes('uri.IsLoopback') && providerStore.includes('HTTPS kell')],
  ['provider settings UI', settingsWindow.includes('ApiKeyBox') && mainWindow.includes('Settings_Click')],
  ['default local Ollama endpoint', providerStore.includes('http://localhost:11434/v1')]
]) {
  if (!ok) {
    console.error('Windows provider runtime is missing ' + label + '.');
    process.exitCode = 1;
  }
}


// Windows chat controls: cancellation, timeout, and conversation reset.
const windowsVm = fs.readFileSync('windows-native/ViewModels/MainViewModel.cs', 'utf8');
const windowsVmMemory = windowsVm;
const windowsPersonaMemory = fs.readFileSync('windows-native/Services/ChasePersona.cs', 'utf8');
const windowsXaml = fs.readFileSync('windows-native/MainWindow.xaml', 'utf8');
for (const [label, ok] of [
  ['Windows generation cancellation token', windowsVm.includes('CancellationTokenSource') && windowsVm.includes('_generationCancellation.Token')],
  ['Windows bounded generation timeout', windowsVm.includes('TimeSpan.FromMinutes(2)')],
  ['Windows cancel command and UI', windowsVm.includes('CancelCommand') && windowsXaml.includes('Content="Leállítás"')],
  ['Windows new conversation command and UI', windowsVm.includes('StartNewChat') && windowsXaml.includes('NewChatCommand')],
  ['Windows cancellation feedback', windowsVm.includes('OperationCanceledException') && windowsVm.includes('Generálás megszakítva')]
]) {
  if (!ok) {
    console.error('Windows chat controls are missing ' + label + '.');
    process.exitCode = 1;
  }
}


// Windows conversation persistence is local, bounded, and independent of provider secrets.
const windowsHistoryStore = fs.readFileSync('windows-native/Services/ChatHistoryStore.cs', 'utf8');
const windowsHistoryVm = fs.readFileSync('windows-native/ViewModels/MainViewModel.cs', 'utf8');
for (const [label, ok] of [
  ['local app-data conversation path', windowsHistoryStore.includes('Environment.SpecialFolder.LocalApplicationData') && windowsHistoryStore.includes('"CHASE", "chat-history.json"')],
  ['bounded persisted conversation and message counts', windowsHistoryStore.includes('MaxConversations = 100') && windowsHistoryStore.includes('MaxMessagesPerConversation = 300') && windowsHistoryStore.includes('TakeLast(MaxMessagesPerConversation)')],
  ['bounded persisted message size', windowsHistoryStore.includes('40000') && windowsHistoryStore.includes('MaxFileBytes')],
  ['atomic history file replacement', windowsHistoryStore.includes('File.Move(temporary, HistoryPath, true)')],
  ['restore history on startup', windowsHistoryVm.includes('ChatHistoryStore.Load()')],
  ['persist user and assistant messages', windowsHistoryVm.includes('PersistHistory();') && windowsHistoryVm.includes('ChatHistoryStore.Save(Conversations)')],
  ['persist reset conversation', windowsHistoryVm.includes('StartNewChat()') && windowsHistoryVm.includes('Status = "Új beszélgetés";\n        PersistHistory();')]
]) {
  if (!ok) {
    console.error('Windows conversation persistence is missing ' + label + '.');
    process.exitCode = 1;
  }
}


// Windows multi-conversation history: bounded local sessions, legacy migration and UI navigation.
const windowsConversationModel = fs.readFileSync('windows-native/Models/ChatConversation.cs', 'utf8');
const windowsMultiStore = fs.readFileSync('windows-native/Services/ChatHistoryStore.cs', 'utf8');
const windowsMultiVm = fs.readFileSync('windows-native/ViewModels/MainViewModel.cs', 'utf8');
const windowsMultiXaml = fs.readFileSync('windows-native/MainWindow.xaml', 'utf8');
for (const [label, ok] of [
  ['conversation model with independent messages', windowsConversationModel.includes('ObservableCollection<ChatMessage> Messages')],
  ['bounded conversation collection', windowsMultiStore.includes('MaxConversations = 100') && windowsMultiStore.includes('MaxMessagesPerConversation = 300')],
  ['single-thread history migration', windowsMultiStore.includes('Korábbi beszélgetés') && windowsMultiStore.includes('TryGetProperty("Role"')],
  ['multiple conversations restored', windowsMultiVm.includes('foreach (var conversation in ChatHistoryStore.Load())')],
  ['conversation selection binding', windowsMultiXaml.includes('SelectedItem="{Binding CurrentConversation, Mode=TwoWay}"')],
  ['create and delete conversation actions', windowsMultiVm.includes('DeleteCurrentChat') && windowsMultiXaml.includes('Command="{Binding DeleteChatCommand}"')],
  ['selected conversation feeds runtime context', windowsMultiVm.includes('conversation.Messages.ToArray()')],
  ['persist all conversations', windowsMultiVm.includes('ChatHistoryStore.Save(Conversations)')]
]) {
  if (!ok) {
    console.error('Windows multi-conversation history is missing ' + label + '.');
    process.exitCode = 1;
  }
}


// Windows conversation search and rename remain local and immediately persisted.
const windowsSearchVm = fs.readFileSync('windows-native/ViewModels/MainViewModel.cs', 'utf8');
const windowsSearchXaml = fs.readFileSync('windows-native/MainWindow.xaml', 'utf8');
for (const [label, ok] of [
  ['conversation title and content search', windowsSearchVm.includes('FilteredConversations.Filter = FilterConversation') && windowsSearchVm.includes('conversation.Messages.Any(message => message.Content.Contains(query')],
  ['case-insensitive conversation search', windowsSearchVm.includes('StringComparison.CurrentCultureIgnoreCase')],
  ['search field bound to view model', windowsSearchXaml.includes('Text="{Binding ConversationSearch, UpdateSourceTrigger=PropertyChanged}"')],
  ['rename action persists locally', windowsSearchVm.includes('RenameCurrentChat') && windowsSearchVm.includes('PersistHistory();')],
  ['rename field and command UI', windowsSearchXaml.includes('Text="{Binding RenameTitle, UpdateSourceTrigger=PropertyChanged}"') && windowsSearchXaml.includes('Command="{Binding RenameChatCommand}"')],
  ['bounded conversation title length', windowsSearchVm.includes('title.Length > 60')]
]) {
  if (!ok) {
    console.error('Windows conversation search/rename is missing ' + label + '.');
    process.exitCode = 1;
  }
}

 
// Android call mode streams speech while tokens arrive; PDF narration is chunked and cancellable.
const androidMainActivity = fs.readFileSync('android-native/app/src/main/java/ai/chase/assistant/MainActivity.kt', 'utf8');
const androidPdfReader = fs.readFileSync('android-native/app/src/main/java/ai/chase/assistant/PdfTextReader.kt', 'utf8');
const androidEngine = fs.readFileSync('android-native/app/src/main/java/ai/chase/assistant/LlamaCppEngine.kt', 'utf8');
const androidGradle = fs.readFileSync('android-native/app/build.gradle.kts', 'utf8');

// Voice state must be declared before callbacks that capture it in Compose.
const voiceStateStart = androidMainActivity.indexOf('var voiceMode by remember');
const voiceCallbackStart = androidMainActivity.indexOf('DisposableEffect(speechRecognizer)');
if (voiceStateStart < 0 || voiceCallbackStart < 0 || voiceStateStart > voiceCallbackStart) {
  console.error('Android voice state must be declared before speech recognizer callbacks.');
  process.exitCode = 1;
}
for (const [label, ok] of [
  ['native Android TTS engine', androidMainActivity.includes('TextToSpeech(context)')],
  ['Hungarian speech locale', androidMainActivity.includes('hu-HU')],
  ['opt-in call mode toggle', androidMainActivity.includes('val enableVoice = !voiceMode')],
  ['streaming speech chunks', androidMainActivity.includes('speechBuffer.append(token)') && androidMainActivity.includes('TextToSpeech.QUEUE_ADD')],
  ['speech cancellation', androidMainActivity.includes('tts.stop()') && androidMainActivity.includes('speechBuffer.clear()')],
  ['PDF document picker', androidMainActivity.includes('application/pdf')],
  ['PDF text extraction', androidPdfReader.includes('PDFTextStripper') && androidPdfReader.includes('PDDocument.load')],
  ['long PDF reading chunking', androidMainActivity.includes('pdfText.chunked(2800)')],
  ['PDF reader dependency', androidGradle.includes('com.tom-roush:pdfbox-android:2.0.27.0')],
  ['extended native response budget', androidEngine.includes('NativeTokenCallback(onToken), 1024)')],
  ['microphone speech recognition', androidMainActivity.includes('RecognizerIntent.ACTION_RECOGNIZE_SPEECH') && androidMainActivity.includes('microphonePermissionLauncher')],
  ['in-app continuous speech recognizer', androidMainActivity.includes('SpeechRecognizer.createSpeechRecognizer(context)') && androidMainActivity.includes('setRecognitionListener') && androidMainActivity.includes('override fun onResults(results: Bundle?)')],
  ['automatic speech turn submission', androidMainActivity.includes('pendingVoiceSend = true') && androidMainActivity.includes('LaunchedEffect(pendingVoiceSend)') && androidMainActivity.includes('submitPrompt()')],
  ['hands-free listening loop', androidMainActivity.includes('LaunchedEffect(voiceMode, voiceAutoListen, busy, voiceTurnPending, voiceListening)') && androidMainActivity.includes('while (tts.isSpeaking) delay(250)')],
  ['voice mode waits for playback before listening', androidMainActivity.includes('if (voiceMode) voiceTurnPending = false')],
  ['exact count-to-1000 handling', androidMainActivity.includes('requestedCountLimit') && androidMainActivity.includes('joinToString(", ")')]
]) {
  if (!ok) {
    console.error('Android voice/PDF support is missing ' + label + '.');
    process.exitCode = 1;
  }
}


// Python screen automation must be opt-in, bounded, and credential-aware.
const pythonRuntime = fs.readFileSync('android-native/app/src/main/java/ai/chase/assistant/ChasePythonRuntime.kt', 'utf8');
const pythonDsl = fs.readFileSync('android-native/app/src/main/python/chase_runtime.py', 'utf8');
const accessibility = fs.readFileSync('android-native/app/src/main/java/ai/chase/assistant/AutomationAccessibilityService.kt', 'utf8');
const pythonBuild = fs.readFileSync('android-native/app/build.gradle.kts', 'utf8');
for (const [label, ok] of [
  ['Chaquopy Kotlin DSL configuration', pythonBuild.includes('com.chaquo.python') && pythonBuild.includes('chaquopy {') && pythonBuild.includes('version = "3.11"') && !pythonBuild.includes('python { version = "3.11"')],
  ['Python runtime bridge', pythonRuntime.includes('Python.start(AndroidPlatform(appContext))')],
  ['bounded Python source size', pythonRuntime.includes('source.length <= 24000')],
  ['restricted Python AST', pythonDsl.includes('if type(node) not in ALLOWED')],
  ['bounded automation actions', pythonDsl.includes('40 képernyőműveletes korlát') && pythonDsl.includes('def require_step():') && pythonDsl.includes('if not armed[0]')],
  ['no password node reads', accessibility.includes('if (node.isPassword) return')],
  ['no password field typing', accessibility.includes('focus.isPassword || !focus.isEditable') || accessibility.includes('isSensitive(focus)')],
  ['accessibility service declared only in Automation flavor', automationManifest.includes('.AutomationAccessibilityService') && !androidManifest.includes('.AutomationAccessibilityService')],
  ['YOLO Python task parser', androidMain.includes('parseYoloPythonBlock')],
  ['Python task only in YOLO programming', androidMain.includes('pythonRuntime.run(pythonTask)')]
]) {
  if (!ok) { console.error('Python screen automation is missing ' + label + '.'); process.exitCode = 1; }
}


// Multi-step YOLO agent must execute tool results and continue until a natural stop or bounded limit.
for (const [label, required] of [
  ['bounded agent iteration loop', 'for (agentStep in 0 until 48)'],
  ['agent continuation button', androidMainActivity.includes('agentContinuationAvailable') && androidMainActivity.includes('Text("Folytatás")')],
  ['tool result feedback into next model turn', '[CHASE_AGENT_CONTINUATION]'],
  ['agent uses Python screen tool', 'pythonRuntime.run(pythonTask)'],
  ['agent applies workspace file edits', 'applyYoloFileChanges(context, changes)'],
  ['Python task block delimiters', androidMainActivity.includes('<CHASE_PYTHON>') && androidMainActivity.includes('</CHASE_PYTHON>') && androidMainActivity.includes('parseYoloPythonBlock')]
]) {
  const ok = typeof required === 'string' ? androidMainActivity.includes(required) : required;
  if (!ok) {
    console.error('YOLO agent loop is missing ' + label + '.');
    process.exitCode = 1;
  }
}


// Hello Chase must remain opt-in, on-device, foreground and user-visible.
const wakeService = fs.readFileSync('android-native/app/src/main/java/ai/chase/assistant/HelloChaseWakeService.kt', 'utf8');
for (const [label, ok] of [
  ['on-device recognition only', wakeService.includes('isOnDeviceRecognitionAvailable') && wakeService.includes('createOnDeviceSpeechRecognizer')],
  ['explicit wake phrase match', wakeService.includes('normalized.contains("hello chase")')],
  ['visible microphone foreground service', wakeService.includes('FOREGROUND_SERVICE_TYPE_MICROPHONE') && wakeService.includes('setOngoing(true)')],
  ['user stop action', wakeService.includes('ACTION_STOP') && wakeService.includes('Leállítás')],
  ['wake detection opens only through notification tap', wakeService.includes('getActivity(') && wakeService.includes('Meghallottam:')],
  ['notification tap is delivered to an already-open activity', androidMainActivity.includes('override fun onNewIntent(intent: Intent)') && androidMainActivity.includes('wakeIntentVersion.intValue++')],
  ['wake state is refreshed when the app resumes', androidMainActivity.includes('override fun onResume()') && androidMainActivity.includes('helloWakeEnabled = wakePrefs.getBoolean("enabled", false)')],
  ['wake activation is reprocessed after new intents', androidMainActivity.includes('LaunchedEffect(wakeIntentVersion)') && androidMainActivity.includes('wakePrefs.edit().putBoolean("enabled", false).apply()')],
  ['settings toggle and permission gate', androidMainActivity.includes('Hello Chase bekapcsolása') && androidMainActivity.includes('helloWakePermissionLauncher')]
]) {
  if (!ok) { console.error('Hello Chase wake service is missing ' + label + '.'); process.exitCode = 1; }
}

// Windows Autopilot memory must be local, workspace-scoped, bounded and secret-aware.
const workspaceMemory = fs.readFileSync('windows-native/Services/WorkspaceMemoryStore.cs', 'utf8');
for (const [label, ok] of [
  ['workspace-path-scoped memory', workspaceMemory.includes('GetWorkspaceKey(workspacePath)') && workspaceMemory.includes('SHA256.HashData')],
  ['local app-data memory storage', workspaceMemory.includes('Environment.SpecialFolder.LocalApplicationData') && workspaceMemory.includes('"workspace-memory"')],
  ['bounded memory size', workspaceMemory.includes('MaxMemoryChars = 6000')],
  ['credential-like memory rejection', workspaceMemory.includes('SensitiveContent.IsMatch(proposed)')],
  ['memory prompt injection', windowsVmMemory.includes('WorkspaceMemoryStore.AddToPrompt')],
  ['memory extraction and persistence', windowsVmMemory.includes('WorkspaceMemoryStore.ExtractAndSave')],
  ['memory protocol documented to agent', windowsPersonaMemory.includes('<CHASE_MEMORY>')],
  ['planner and implementer role', windowsVmMemory.includes('[CHASE_AGENT_ROLE:PLANNER_AND_IMPLEMENTER]')],
  ['independent reviewer pass', windowsVmMemory.includes('reviewPassStarted') && windowsVmMemory.includes('[CHASE_AGENT_ROLE:INDEPENDENT_REVIEWER]')],
  ['reviewer can continue tool-driven fixes', windowsVmMemory.includes('continue the independent review and fixes') || windowsVmMemory.includes('Folytasd a független ellenőrzést és javítást.')]
]) {
  if (!ok) { console.error('Persistent workspace memory is missing ' + label + '.'); process.exitCode = 1; }
}

// Android project memory mirrors the Windows local-only workspace memory.
const androidProjectMemory = fs.readFileSync('android-native/app/src/main/java/ai/chase/assistant/ChaseProjectMemory.kt', 'utf8');
for (const [label, ok] of [
  ['SAF workspace-scoped memory key', androidProjectMemory.includes('chase-file-workspace') && androidProjectMemory.includes('SHA-256')],
  ['local-only Android memory storage', androidProjectMemory.includes('"chase-project-memory"')],
  ['bounded Android memory', androidProjectMemory.includes('MAX_MEMORY_CHARS = 6000')],
  ['reject credential-like Android memory', androidProjectMemory.includes('sensitiveContent.containsMatchIn(proposed)')],
  ['Android memory injected into agent prompt', androidMainActivity.includes('ChaseProjectMemory.addToPrompt')],
  ['Android memory extracted from agent response', androidMainActivity.includes('ChaseProjectMemory.extractAndSave')],
  ['doubled Android continuation threshold', androidMainActivity.includes('toolTurns >= 48') && androidMainActivity.includes('48 lépéses futási korlát')],
  ['Android planner and implementer role', androidMainActivity.includes('[CHASE_AGENT_ROLE:PLANNER_AND_IMPLEMENTER]')],
  ['Android independent reviewer pass', androidMainActivity.includes('reviewPassStarted') && androidMainActivity.includes('[CHASE_AGENT_ROLE:INDEPENDENT_REVIEWER]')]
]) {
  if (!ok) { console.error('Android project memory is missing ' + label + '.'); process.exitCode = 1; }
}

// Default CHASE personality must be applied to both native clients.
const androidPersona = fs.readFileSync('android-native/app/src/main/java/ai/chase/assistant/ChasePersona.kt', 'utf8');
const windowsPersona = fs.readFileSync('windows-native/Services/ChasePersona.cs', 'utf8');
const windowsRuntimeSource = fs.readFileSync('windows-native/Services/OpenAiCompatibleRuntime.cs', 'utf8');
for (const [label, ok] of [
  ['Android default personality', androidPersona.includes('You are CHASE AI') && androidPersona.includes('Speak naturally and directly in Hungarian')],
  ['Android personality wired into generation', androidMainActivity.includes('ChasePersona.systemInstruction +')],
  ['Windows default personality', windowsPersona.includes('You are CHASE AI') && windowsPersona.includes('Take initiative')],
  ['Windows system prompt sent to provider', windowsRuntimeSource.includes('ChasePersona.SystemInstruction')]
]) {
  if (!ok) { console.error('CHASE personality is missing ' + label + '.'); process.exitCode = 1; }
}

// Windows developer workspace is user-selected, scoped, backed up and command-allowlisted.
const windowsAgent = fs.readFileSync('windows-native/Services/WorkspaceAgentService.cs', 'utf8');
const windowsAgentVm = fs.readFileSync('windows-native/ViewModels/MainViewModel.cs', 'utf8');
const windowsAgentUi = fs.readFileSync('windows-native/MainWindow.xaml', 'utf8');
for (const [label, ok] of [
  ['explicit workspace folder selection', windowsAgentVm.includes('OpenFolderDialog') && windowsAgentUi.includes('SelectWorkspaceCommand')],
  ['complete file replacement parser', windowsAgent.includes('<CHASE_FILE') && windowsAgent.includes('</CHASE_FILE>')],
  ['bounded file write count and size', windowsAgent.includes('MaxFilesPerTurn = 10') && windowsAgent.includes('MaxFileBytes = 512 * 1024')],
  ['workspace backups', windowsAgent.includes('.chase-backups') && windowsAgent.includes('File.WriteAllBytes(backup, change.Original)')],
  ['restricted command allowlist', windowsAgent.includes('private static bool IsAllowed') && windowsAgent.includes('args.SequenceEqual(new[] { "build", "apk" })')],
  ['no arbitrary shell and fixed Windows script launchers', windowsAgent.includes('UseShellExecute = false') && windowsAgent.includes('start.ArgumentList.Add(arg)') && windowsAgent.includes('launcher + " " + string.Join(" ", args)') && windowsAgent.includes('name is "npm" or "flutter" or "gradle" or "mvn"') && !windowsAgent.includes('powershell')],
  ['bounded process timeout and output', windowsAgent.includes('TimeSpan.FromMinutes(8)') && windowsAgent.includes('MaxCommandOutputChars = 32000') && windowsAgent.includes('ReadTailAsync') && windowsAgent.includes('retained.Remove(0, retained.Length - maxChars)')],
  ['doubled Windows command and inspection budgets', windowsAgent.includes('MaxCommandsPerTurn = 6') && windowsAgent.includes('MaxReadBytes = 128 * 1024') && windowsAgent.includes('reads.Length > 6 || lists.Length > 4 || searches.Length > 2')],
  ['doubled Windows workspace search budget', windowsAgent.includes('MaxSearchFiles = 2000') && windowsAgent.includes('MaxSearchBytes = 4 * 1024 * 1024') && windowsAgent.includes('matches.Count < 60')],
  ['doubled Windows folder listing budget', windowsAgent.includes('entries.Count == 200') && windowsAgent.includes('Take(1000)')],
  ['multi-step Windows agent loop', windowsAgentVm.includes('const int maxAgentSteps = 64') && windowsAgentVm.includes('step < maxAgentSteps') && windowsAgentVm.includes('[CHASE_AGENT_CONTINUATION]')],
  ['explicit Windows YOLO opt-in', windowsAgentVm.includes('WorkspaceAgentEnabled && !string.IsNullOrWhiteSpace(WorkspacePath)') && windowsAgentVm.includes('WorkspaceAgentEnabled\n                        ? await _workspaceAgent.ExecuteAsync') && windowsAgentUi.includes('IsChecked="{Binding WorkspaceAgentEnabled, Mode=TwoWay}"')],
  ['Windows Continue button', windowsAgentVm.includes('ContinueAgentCommand') && windowsAgentUi.includes('Content="Folytatás"')],
  ['workspace context sent to model', windowsAgentVm.includes('[CHASE_WORKSPACE]')]
]) {
  if (!ok) { console.error('Windows workspace agent is missing ' + label + '.'); process.exitCode = 1; }
}

// Android and Windows clients share the same premium dark visual direction.
const androidTheme = fs.readFileSync('android-native/app/src/main/java/ai/chase/assistant/MainActivity.kt', 'utf8');
const windowsTheme = fs.readFileSync('windows-native/App.xaml', 'utf8');
for (const [label, ok] of [
  ['Android cyan-violet theme', androidTheme.includes('Color(0xFF63E4FF)') && androidTheme.includes('Color(0xFFA78BFA)')],
  ['Windows gradient glass theme', windowsTheme.includes('LinearGradientBrush') && windowsTheme.includes('CornerRadius') && windowsTheme.includes('#63E4FF')]
]) {
  if (!ok) { console.error('CHASE visual overhaul is missing ' + label + '.'); process.exitCode = 1; }
}


// Windows can use a stronger model and larger inference budgets than Android.
const windowsProviderSettings = fs.readFileSync('windows-native/Services/ProviderSettingsStore.cs', 'utf8');
const windowsInference = fs.readFileSync('windows-native/Services/OpenAiCompatibleRuntime.cs', 'utf8');
const windowsSettingsUi = fs.readFileSync('windows-native/SettingsWindow.xaml', 'utf8');
const windowsSettingsCode = fs.readFileSync('windows-native/SettingsWindow.xaml.cs', 'utf8');
for (const [label, ok] of [
  ['stronger Windows model default', windowsProviderSettings.includes('qwen3:8b')],
  ['persisted engine strength setting', windowsProviderSettings.includes('EngineStrength')],
  ['three selectable Windows engine profiles', windowsSettingsUi.includes('balanced') && windowsSettingsUi.includes('strong') && windowsSettingsUi.includes('maximum')],
  ['settings profile is saved', windowsSettingsCode.includes('EngineStrength = EngineStrengthBox.SelectedItem')],
  ['larger context for maximum profile', windowsInference.includes('ContextMessages = 48') && windowsInference.includes('MaxCharsPerMessage = 28000')],
  ['increased output token budget for maximum profile', windowsInference.includes('MaxOutputTokens = 8192') && windowsInference.includes('max_tokens = profile.MaxOutputTokens')],
  ['profile adjusts generation temperature', windowsInference.includes('temperature = profile.Temperature')]
]) {
  if (!ok) { console.error('Windows inference strength is missing ' + label + '.'); process.exitCode = 1; }
}


// Windows model recommendation must inspect real host resources and remain explicitly user-applied.
const hardwareAdvisor = fs.readFileSync('windows-native/Services/HardwareAdvisor.cs', 'utf8');
const hardwareSettings = fs.readFileSync('windows-native/SettingsWindow.xaml.cs', 'utf8');
const hardwareUi = fs.readFileSync('windows-native/SettingsWindow.xaml', 'utf8');
for (const [label, ok] of [
  ['physical RAM detection through Windows API', hardwareAdvisor.includes('GlobalMemoryStatusEx') && hardwareAdvisor.includes('TotalPhysical') && hardwareAdvisor.includes('AvailPhys')],
  ['logical CPU and OS architecture detection', hardwareAdvisor.includes('Environment.ProcessorCount') && hardwareAdvisor.includes('RuntimeInformation.OSArchitecture')],
  ['resource-tiered model recommendations', hardwareAdvisor.includes('qwen2.5:1.5b') && hardwareAdvisor.includes('qwen3:4b') && hardwareAdvisor.includes('qwen3:8b') && hardwareAdvisor.includes('qwen3:14b')],
  ['recommendation does not assume GPU VRAM', hardwareAdvisor.includes('dedikált GPU/VRAM') && hardwareAdvisor.includes('nem minden gépen kérdezhető le megbízhatóan')],
  ['hardware summary shown in settings', hardwareSettings.includes('HardwareSummaryText.Text') && hardwareUi.includes('HardwareSummaryText')],
  ['recommendation applied only on explicit click', hardwareSettings.includes('ApplyRecommendation_Click') && hardwareUi.includes('Click="ApplyRecommendation_Click"')],
  ['user can still manually select model', hardwareUi.includes('x:Name="ModelBox"') && hardwareSettings.includes('ModelBox.Text = _recommendation.Model')]
]) {
  if (!ok) { console.error('Windows hardware model advisor is missing ' + label + '.'); process.exitCode = 1; }
}


// Windows developer agent must inspect the selected workspace before making changes.
const workspaceReadTools = fs.readFileSync('windows-native/Services/WorkspaceAgentService.cs', 'utf8');
const workspacePersona = fs.readFileSync('windows-native/Services/ChasePersona.cs', 'utf8');
for (const [label, ok] of [
  ['bounded workspace file read', workspaceReadTools.includes('MaxReadBytes = 128 * 1024') && workspaceReadTools.includes('ReadWorkspaceFile')],
  ['workspace directory listing', workspaceReadTools.includes('ListWorkspace') && workspaceReadTools.includes('Max 200') || workspaceReadTools.includes('entries.Count == 200')],
  ['bounded text search', workspaceReadTools.includes('MaxSearchFiles = 2000') && workspaceReadTools.includes('MaxSearchBytes = 4 * 1024 * 1024') && workspaceReadTools.includes('SearchWorkspace')],
  ['workspace search cancellation', workspaceReadTools.includes('cancellationToken.ThrowIfCancellationRequested()')],
  ['exclude secrets and generated folders', workspaceReadTools.includes('IsExcludedPath') && workspaceReadTools.includes('node_modules') && workspaceReadTools.includes('credentials.json')],
  ['agent prompt documents read/list/search tools', workspacePersona.includes('<CHASE_WORKSPACE_READ') && workspacePersona.includes('<CHASE_WORKSPACE_LIST') && workspacePersona.includes('<CHASE_WORKSPACE_SEARCH')]
]) {
  if (!ok) { console.error('Windows workspace inspection is missing ' + label + '.'); process.exitCode = 1; }
}

// Workspace inspection must also reject excluded path components, not just sensitive leaf filenames.
if (!workspaceReadTools.includes('relative.Split(\'/\').Any(IsExcludedPath)') || !workspaceReadTools.includes('relativeToRoot.StartsWith(".." + Path.DirectorySeparatorChar')) {
  console.error('Workspace inspection is missing excluded-path or root-containment validation.');
  process.exitCode = 1;
}


// Windows Autopilot must recover from tool failures and run a longer bounded build/test loop.
const autopilotVm = fs.readFileSync('windows-native/ViewModels/MainViewModel.cs', 'utf8');
const autopilotService = fs.readFileSync('windows-native/Services/WorkspaceAgentService.cs', 'utf8');
const autopilotPersona = fs.readFileSync('windows-native/Services/ChasePersona.cs', 'utf8');
for (const [label, ok] of [
  ['extended bounded Autopilot loop', autopilotVm.includes('const int maxAgentSteps = 64') && autopilotVm.includes('step < maxAgentSteps')],
  ['longer Autopilot cancellation window', autopilotVm.includes('WorkspaceAgentEnabled ? TimeSpan.FromMinutes(90)')],
  ['tool failure fed back to agent', autopilotVm.includes('AZ ESZKÖZHÍVÁS HIBÁZOTT') && autopilotVm.includes('toolError.Message')],
  ['build and test failure recovery instructions', autopilotVm.includes('Sikertelen build vagy teszt esetén elemezd')],
  ['Autopilot planning and verification protocol', autopilotPersona.includes('AUTOPILOT LOOP') && autopilotPersona.includes('run the matching build and tests')],
  ['dotnet restore allowlist', autopilotService.includes('"restore"')],
  ['Python test allowlist', autopilotService.includes('SequenceEqual(new[] { "-m", "pytest" })')],
  ['Rust and Go test/build allowlist', autopilotService.includes('name.Equals("cargo"') && autopilotService.includes('name.Equals("go"')],
  ['Java and Android Gradle/Maven verification allowlist', autopilotService.includes('name.Equals("gradle"') && autopilotService.includes('name.Equals("mvn"') && autopilotPersona.includes('args="assembleDebug"') && autopilotPersona.includes('args="verify"')],
  ['Node lint/typecheck scripts allowlist', autopilotService.includes('new[] { "run", "lint" }') && autopilotService.includes('new[] { "run", "typecheck" }') && autopilotPersona.includes('args="run lint"') && autopilotPersona.includes('args="run typecheck"')],
]) {
  if (!ok) { console.error('Windows Autopilot is missing ' + label + '.'); process.exitCode = 1; }
}

// Workspace file batches are staged and rolled back if a later replacement fails.
if (!windowsAgent.includes('var staged = new List<(string Target, string Temp)>();') ||
    !windowsAgent.includes('var applied = new List<(string Target, byte[]? Original)>();') ||
    !windowsAgent.includes('foreach (var item in applied.AsEnumerable().Reverse())') ||
    !windowsAgent.includes('File.Move(rollbackTemp, item.Target, true)') ||
    !windowsAgent.includes('A részleges módosításokat visszaállítottuk.')) {
  console.error('Windows Autopilot file edits are missing transactional staging or rollback.');
  process.exitCode = 1;
}

// Autopilot can review its patch without exposing arbitrary Git operations.
if (!autopilotService.includes('SequenceEqual(new[] { "diff", "--check" })') || !autopilotService.includes('SequenceEqual(new[] { "diff", "--stat" })') || !autopilotService.includes('SequenceEqual(new[] { "diff", "--name-only" })') || !autopilotService.includes('"--unified=3"') || !autopilotPersona.includes('inspect the changed-file list')) {
  console.error('Windows Autopilot is missing bounded patch review commands.');
  process.exitCode = 1;
}

// Autopilot may restore Node dependencies only through fixed, audit-suppressed npm commands.
if (!autopilotService.includes('SequenceEqual(new[] { "ci", "--no-audit", "--no-fund" })') || !autopilotService.includes('SequenceEqual(new[] { "install", "--no-audit", "--no-fund" })') || !autopilotPersona.includes('args="ci --no-audit --no-fund"') || !autopilotPersona.includes('args="install --no-audit --no-fund"')) {
  console.error('Windows Autopilot is missing bounded npm dependency restore.');
  process.exitCode = 1;
}

// Autopilot task checkpoints survive app restarts and can be resumed from conversation history.
const agentConversationModel = fs.readFileSync('windows-native/Models/ChatConversation.cs', 'utf8');
const agentHistoryStore = fs.readFileSync('windows-native/Services/ChatHistoryStore.cs', 'utf8');
const agentResumeVm = fs.readFileSync('windows-native/ViewModels/MainViewModel.cs', 'utf8');
for (const [label, ok] of [
  ['conversation stores original agent task', agentConversationModel.includes('AgentTask') && agentConversationModel.includes('AgentContinuationPending')],
  ['agent checkpoint persisted', agentHistoryStore.includes('conversation.AgentTask') && agentHistoryStore.includes('conversation.AgentContinuationPending')],
  ['agent checkpoint restored', agentHistoryStore.includes('item.AgentTask') && agentHistoryStore.includes('item.AgentContinuationPending')],
  ['pending task restored when selecting conversation', agentResumeVm.includes('value?.AgentContinuationPending == true')],
  ['resume uses original task description', agentResumeVm.includes('CurrentConversation?.AgentTask') && agentResumeVm.includes('Folytasd a félbehagyott Autopilot feladatot')],
  ['successful completion clears checkpoint', agentResumeVm.includes('conversation.AgentContinuationPending = false')]
]) {
  if (!ok) { console.error('Windows Autopilot checkpoint is missing ' + label + '.'); process.exitCode = 1; }
}

// Resuming a checkpoint requires the user to reselect a workspace and re-enable Autopilot.
if (!agentResumeVm.includes('AgentContinuationAvailable && WorkspaceAgentEnabled && !string.IsNullOrWhiteSpace(WorkspacePath)') || !agentResumeVm.includes('WorkspaceAgentEnabled && completedNaturally && conversation.AgentContinuationPending')) {
  console.error('Windows Autopilot resume is missing explicit workspace/YOLO reauthorization.');
  process.exitCode = 1;
}

// Autopilot refuses to start without an existing user-selected workspace.
if (!agentResumeVm.includes('WorkspaceAgentEnabled && (string.IsNullOrWhiteSpace(WorkspacePath) || !Directory.Exists(WorkspacePath))') || !agentResumeVm.includes('Autopilot előtt válassz egy létező fejlesztési munkamappát')) {
  console.error('Windows Autopilot is missing the selected-workspace preflight.');
  process.exitCode = 1;
}


// Optional Buy us a coffee support link must be present in both native settings screens.
if (!androidMainActivity.includes('Text("Beállítások")') ||
    !androidMainActivity.includes('var showSettings by remember') ||
    !androidMainActivity.includes('https://revolut.me/papp_td_g1er') ||
    !androidMainActivity.includes('Buy us a coffee')) {
  console.error('Android settings are missing the optional Buy us a coffee link.');
  process.exitCode = 1;
}
if (!windowsSettingsUi.includes('Buy us a coffee') ||
    !windowsSettingsUi.includes('Click="BuyCoffee_Click"') ||
    !windowsSettingsCode.includes('private void BuyCoffee_Click') ||
    !windowsSettingsCode.includes('https://revolut.me/papp_td_g1er') ||
    !windowsSettingsCode.includes('UseShellExecute = true')) {
  console.error('Windows settings are missing the optional Buy us a coffee link.');
  process.exitCode = 1;
}


// CHASE's optional neural-cloud avatar is configurable and persisted on both native platforms.
const androidAvatarSource = fs.readFileSync('android-native/app/src/main/java/ai/chase/assistant/MainActivity.kt', 'utf8');
const windowsAvatarControl = fs.readFileSync('windows-native/Controls/ThinkingCloudAvatar.xaml', 'utf8');
const windowsAvatarSettings = fs.readFileSync('windows-native/SettingsWindow.xaml', 'utf8');
const windowsAvatarSettingsCode = fs.readFileSync('windows-native/SettingsWindow.xaml.cs', 'utf8');
const windowsAvatarStore = fs.readFileSync('windows-native/Services/ProviderSettingsStore.cs', 'utf8');
const windowsAvatarVm = fs.readFileSync('windows-native/ViewModels/MainViewModel.cs', 'utf8');
const windowsAvatarMain = fs.readFileSync('windows-native/MainWindow.xaml', 'utf8');
for (const [label, ok] of [
  ['Android animated network avatar drawing', androidAvatarSource.includes('private fun ThinkingCloudAvatar') && androidAvatarSource.includes('rememberInfiniteTransition') && androidAvatarSource.includes('drawLine(')],
  ['Android persisted avatar toggle', androidAvatarSource.includes('show-thinking-avatar') && androidAvatarSource.includes('putBoolean("show-thinking-avatar", it)')],
  ['Android avatar header visibility toggle', androidAvatarSource.includes('if (showThinkingAvatar) ThinkingCloudAvatar')],
  ['Windows animated network avatar control', windowsAvatarControl.includes('Storyboard') && windowsAvatarControl.includes('<Line') && windowsAvatarControl.includes('Core')],
  ['Windows persisted avatar setting', windowsAvatarStore.includes('ShowThinkingAvatar') && windowsAvatarStore.includes('ShowThinkingAvatar = settings.ShowThinkingAvatar')],
  ['Windows avatar settings control', windowsAvatarSettings.includes('ShowThinkingAvatarBox') && windowsAvatarSettingsCode.includes('ShowThinkingAvatar = ShowThinkingAvatarBox.IsChecked == true')],
  ['Windows avatar main header binding', windowsAvatarMain.includes('controls:ThinkingCloudAvatar') && windowsAvatarMain.includes('Binding ShowThinkingAvatar')],
  ['Windows avatar view-model property', windowsAvatarVm.includes('public bool ShowThinkingAvatar')]
]) {
  if (!ok) {
    console.error('Neural-cloud avatar is missing ' + label + '.');
    process.exitCode = 1;
  }
}


// Windows sidebar actions must no longer advertise unfinished, disabled placeholders.
const windowsNavigationVm = fs.readFileSync('windows-native/ViewModels/MainViewModel.cs', 'utf8');
const windowsNavigationXaml = fs.readFileSync('windows-native/MainWindow.xaml', 'utf8');
for (const [label, ok] of [
  ['programming mode command', windowsNavigationVm.includes('ProgrammingModeCommand = new RelayCommand(EnableProgrammingMode')],
  ['programming mode enables workspace agent', windowsNavigationVm.includes('WorkspaceAgentEnabled = true')],
  ['workspace opens in Explorer', windowsNavigationVm.includes('new ProcessStartInfo("explorer.exe")') && windowsNavigationVm.includes('start.ArgumentList.Add(WorkspacePath)')],
  ['programming sidebar button is active', windowsNavigationXaml.includes('Command="{Binding ProgrammingModeCommand}"') && windowsNavigationXaml.includes('Content="Programozási Autopilot"')],
  ['files sidebar button is active', windowsNavigationXaml.includes('Command="{Binding OpenWorkspaceCommand}"') && windowsNavigationXaml.includes('Content="Fájlok megnyitása"')],
  ['no disabled navigation placeholders remain', !windowsNavigationXaml.includes('IsEnabled="False" ToolTip="A következő fejlesztési fázisban érkezik"')]
]) {
  if (!ok) {
    console.error('Windows navigation is missing ' + label + '.');
    process.exitCode = 1;
  }
}

// Agent prompts and local project memory must use actual line breaks, not visible backslash-n text.
const androidMemoryPrompt = fs.readFileSync('android-native/app/src/main/java/ai/chase/assistant/ChaseProjectMemory.kt', 'utf8');
if (windowsNavigationVm.includes('PLANNER_AND_IMPLEMENTER]\\\\n') ||
    androidMainActivity.includes('PLANNER_AND_IMPLEMENTER]\\\\n') ||
    androidMemoryPrompt.includes('PERSISTENT_WORKSPACE_MEMORY]\\\\n')) {
  console.error('Agent prompts contain double-escaped newline markers.');
  process.exitCode = 1;
}


// Preview-release packaging must produce clearly labeled, unsigned/test-only artifacts.
const androidWorkflowText = fs.readFileSync('.github/workflows/android-debug.yml', 'utf8');
const windowsWorkflowText = fs.readFileSync('.github/workflows/windows-build.yml', 'utf8');
const androidGradleText = fs.readFileSync('android-native/app/build.gradle.kts', 'utf8');
const windowsProjectText = fs.readFileSync('windows-native/Chase.Windows.csproj', 'utf8');
const rootReadmeText = fs.readFileSync('README.md', 'utf8');
for (const [label, ok] of [
  ['Android Standard debug APK artifact', androidWorkflowText.includes(':app:assembleStandardDebug') && androidWorkflowText.includes('chase-android-standard')],
  ['Android unsigned release APK artifacts for both editions', androidWorkflowText.includes(':app:assembleStandardRelease') && androidWorkflowText.includes(':app:assembleAutomationRelease') && androidWorkflowText.includes('chase-android-standard-release-unsigned') && androidWorkflowText.includes('chase-android-automation-release-unsigned')],
  ['Windows self-contained x64 publish', windowsWorkflowText.includes('--runtime win-x64 --self-contained true') && windowsWorkflowText.includes('chase-windows-x64-single-file')],
  ['Android preview version matches package version', Number(androidGradleText.split('versionCode = ')[1]?.split(' ')[0]) >= 1 && /versionName = "([^"]+)"/.exec(androidGradleText)?.[1] === JSON.parse(fs.readFileSync('package.json', 'utf8')).version],
  ['Automation manifest label override', automationManifest.includes('tools:replace="android:label"')],
  ['Windows preview version matches package version', windowsProjectText.split('<Version>')[1]?.split('</Version>')[0] === JSON.parse(fs.readFileSync('package.json', 'utf8')).version],
  ['Unsigned/store readiness disclosed', rootReadmeText.includes('unsigned') && rootReadmeText.includes('not an MSIX') && rootReadmeText.includes('Microsoft Store submission package')],
  ['Device validation disclosed', rootReadmeText.includes('hands-on testing') && rootReadmeText.includes('target Android') && rootReadmeText.includes('Windows 11 devices')]
]) {
  if (!ok) {
    console.error('Preview release packaging is missing ' + label + '.');
    process.exitCode = 1;
  }
}


// Windows preview must package the app and .NET runtime into one downloadable setup EXE.
const seakrInstaller = fs.readFileSync('windows-native/installer/seakr-setup.iss', 'utf8');
const windowsReleaseWorkflow = fs.readFileSync('.github/workflows/windows-build.yml', 'utf8');
const windowsReleaseReadme = fs.readFileSync('windows-native/README.md', 'utf8');
for (const [label, ok] of [
  ['single-file self-contained .NET publish', windowsReleaseWorkflow.includes('--self-contained true') && windowsReleaseWorkflow.includes('-p:PublishSingleFile=true') && windowsReleaseWorkflow.includes('-p:IncludeNativeLibrariesForSelfExtract=true')],
  ['Inno Setup compiler step', windowsReleaseWorkflow.includes('choco install innosetup') && windowsReleaseWorkflow.includes('ISCC.exe')],
  ['exact setup executable output', windowsReleaseWorkflow.includes('seakr-setup.exe') && windowsReleaseWorkflow.includes('name: seakr-setup-exe')],
  ['installer includes the single-file app', seakrInstaller.includes('CHASE.Windows.exe') && seakrInstaller.includes('Flags: ignoreversion')],
  ['per-user install without elevation', seakrInstaller.includes('PrivilegesRequired=lowest') && seakrInstaller.includes('{localappdata}\\Programs\\SeakR')],
  ['start menu and optional desktop shortcuts', seakrInstaller.includes('{group}\\{#AppName}') && seakrInstaller.includes('Tasks: desktopicon')],
  ['uninstaller and launch option', seakrInstaller.includes('Uninstallable=yes') && seakrInstaller.includes('postinstall nowait')],
  ['Hungarian installer UI', seakrInstaller.includes('Hungarian.isl')],
  ['installer limitations documented', windowsReleaseReadme.includes('not code-signed') && windowsReleaseReadme.includes('Microsoft Store')]
]) {
  if (!ok) {
    console.error('Single-file SeakR installer is missing ' + label + '.');
    process.exitCode = 1;
  }
}
