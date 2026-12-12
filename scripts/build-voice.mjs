import { build } from 'esbuild';

await build({
  entryPoints: {
    'voice-native.bundle': 'site/voice-native.js',
    'tts-native.bundle': 'site/tts-native.js'
  },
  outdir: 'site',
  bundle: true,
  minify: true,
  sourcemap: false,
  format: 'esm',
  platform: 'browser',
  target: ['es2020'],
  legalComments: 'none'
});
console.log('CHASE native voice input and speech output adapters bundled.');
