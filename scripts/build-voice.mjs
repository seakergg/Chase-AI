import { build } from 'esbuild';

await build({
  entryPoints: ['site/voice-native.js'],
  outfile: 'site/voice-native.bundle.js',
  bundle: true,
  minify: true,
  sourcemap: false,
  format: 'esm',
  platform: 'browser',
  target: ['es2020'],
  legalComments: 'none'
});
console.log('NOVA native voice adapter bundled.');
