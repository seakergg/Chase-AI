import fs from 'node:fs';
import vm from 'node:vm';
import { spawnSync } from 'node:child_process';

const html = fs.readFileSync('site/index.html', 'utf8');
const escapedStopSpeech = String.raw`\\nfunction stopSpeech`;\nif (html.includes(escapedStopSpeech)) {\n  console.error('site/index.html contains a literal escaped newline before stopSpeech.');\n  process.exitCode = 1;\n}\nconst scripts = [...html.matchAll(/<script\b([^>]*)>([\s\S]*?)<\/script>/gi)];
for (let i = 0; i < scripts.length; i++) {
  const attrs = scripts[i][1], source = scripts[i][2];
  if (!source.trim()) continue;
  try {
    if (/\btype\s*=\s*["']module["']/i.test(attrs)) {
      const result = spawnSync(process.execPath, ['--check', '--input-type=module'], { input: source, encoding: 'utf8' });
      if (result.status !== 0) throw new Error(result.stderr || 'Module syntax check failed');
    } else new vm.Script(source, { filename: 'site/index.html#' + (i + 1) });
  } catch (error) {
    console.error('site/index.html#' + (i + 1) + ': ' + error.message);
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
