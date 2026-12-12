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
if (!process.exitCode) console.log('CHASE JavaScript syntax checks passed.');
