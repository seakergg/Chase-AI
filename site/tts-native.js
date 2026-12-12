import { TextToSpeech } from '@capacitor-community/text-to-speech';

let active = false;

export async function speakNativeText(text, lang = 'hu-HU') {
  const clean = String(text || '').trim().slice(0, 12000);
  if (!clean) throw new Error('Nincs felolvasandó szöveg.');
  const support = await TextToSpeech.isLanguageSupported({ lang });
  if (!support.supported) {
    throw new Error('Az Android beszédszolgáltatás nem jelez támogatott magyar hangot. Ellenőrizd a rendszer beszédkimeneti beállításait.');
  }
  active = true;
  try {
    await TextToSpeech.speak({
      text: clean,
      lang,
      rate: 1,
      pitch: 1,
      volume: 1,
      queueStrategy: 0
    });
  } finally {
    active = false;
  }
}

export async function stopNativeSpeech() {
  if (!active) return;
  await TextToSpeech.stop();
  active = false;
}
