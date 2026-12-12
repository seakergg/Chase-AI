import { SpeechRecognition } from '@capacitor-community/speech-recognition';

let partialHandle = null;
let stateHandle = null;

export async function startNativeDictation({ onResult, onState }) {
  const availability = await SpeechRecognition.available();
  if (!availability?.available) throw new Error('Ezen az Android-eszközön nem érhető el beszédfelismerő szolgáltatás.');
  const permission = await SpeechRecognition.checkPermissions();
  if (permission?.speechRecognition !== 'granted') {
    const requested = await SpeechRecognition.requestPermissions();
    if (requested?.speechRecognition !== 'granted') {
      throw new Error('A mikrofon- vagy beszédfelismerési engedély nincs megadva.');
    }
  }

  await removeNativeDictationListeners();
  partialHandle = await SpeechRecognition.addListener('partialResults', data => {
    const text = Array.isArray(data?.matches) ? data.matches[0] : '';
    if (text) onResult?.(String(text));
  });
  stateHandle = await SpeechRecognition.addListener('listeningState', data => {
    onState?.(data?.status === 'started' ? 'started' : 'stopped');
  });

  try {
    await SpeechRecognition.start({
      language: 'hu-HU',
      maxResults: 1,
      partialResults: true,
      popup: false
    });
    onState?.('started');
  } catch (error) {
    await removeNativeDictationListeners();
    throw error;
  }
}

export async function stopNativeDictation() {
  try {
    const state = await SpeechRecognition.isListening();
    if (state?.listening) await SpeechRecognition.stop();
  } finally {
    await removeNativeDictationListeners();
  }
}

async function removeNativeDictationListeners() {
  const handles = [partialHandle, stateHandle];
  partialHandle = null;
  stateHandle = null;
  await Promise.all(handles.filter(Boolean).map(handle => handle.remove().catch(() => {})));
}
