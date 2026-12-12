import { TextToSpeech } from '@capacitor-community/text-to-speech';

let active = false;
let requestId = 0;

export async function speakNativeText(text, lang = 'hu-HU') {
  const clean = String(text || '').trim().slice(0, 12000);
  if (!clean) throw new Error('Nincs felolvasandó szöveg.');

  const currentRequest = ++requestId;
  const support = await TextToSpeech.isLanguageSupported({ lang });
  if (currentRequest !== requestId) return;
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
    if (currentRequest === requestId) active = false;
  }
}

export async function stopNativeSpeech() {
  requestId++;
  if (!active) return;
  try {
    await TextToSpeech.stop();
  } finally {
    active = false;
  }
}
