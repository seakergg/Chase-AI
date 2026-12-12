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
