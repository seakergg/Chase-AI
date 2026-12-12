import { SpeechRecognition } from '@capacitor-community/speech-recognition';

let partialHandle = null;
let stateHandle = null;
let sessionId = 0;

function cancelled() {
  return new DOMException('A diktálás indítása megszakítva.', 'AbortError');
}

function isCurrent(id) {
  return id === sessionId;
}

async function removeNativeDictationListeners() {
  const handles = [partialHandle, stateHandle];
  partialHandle = null;
  stateHandle = null;
  await Promise.all(handles.filter(Boolean).map(handle => handle.remove().catch(() => {})));
}

async function stopIfListening() {
  try {
    const state = await SpeechRecognition.isListening();
    if (state?.listening) await SpeechRecognition.stop();
  } catch {
    // Cleanup is best-effort; the original start/stop result remains authoritative.
  }
}

export async function startNativeDictation({ onResult, onState }) {
  const currentSession = ++sessionId;
  await removeNativeDictationListeners();

  const availability = await SpeechRecognition.available();
  if (!isCurrent(currentSession)) throw cancelled();
  if (!availability?.available) {
    throw new Error('Ezen az Android-eszközön nem érhető el beszédfelismerő szolgáltatás.');
  }

  const permission = await SpeechRecognition.checkPermissions();
  if (!isCurrent(currentSession)) throw cancelled();
  if (permission?.speechRecognition !== 'granted') {
    const requested = await SpeechRecognition.requestPermissions();
    if (!isCurrent(currentSession)) throw cancelled();
    if (requested?.speechRecognition !== 'granted') {
      throw new Error('A mikrofon- vagy beszédfelismerési engedély nincs megadva.');
    }
  }

  const partial = await SpeechRecognition.addListener('partialResults', data => {
    if (!isCurrent(currentSession)) return;
    const text = Array.isArray(data?.matches) ? data.matches[0] : '';
    if (text) onResult?.(String(text));
  });
  if (!isCurrent(currentSession)) {
    await partial.remove().catch(() => {});
    throw cancelled();
  }
  partialHandle = partial;

  const state = await SpeechRecognition.addListener('listeningState', data => {
    if (isCurrent(currentSession)) {
      onState?.(data?.status === 'started' ? 'started' : 'stopped');
    }
  });
  if (!isCurrent(currentSession)) {
    await state.remove().catch(() => {});
    await removeNativeDictationListeners();
    throw cancelled();
  }
  stateHandle = state;

  try {
    if (!isCurrent(currentSession)) throw cancelled();
    await SpeechRecognition.start({
      language: 'hu-HU',
      maxResults: 1,
      partialResults: true,
      popup: false
    });
    if (!isCurrent(currentSession)) {
      await stopIfListening();
      await removeNativeDictationListeners();
      throw cancelled();
    }
    onState?.('started');
  } catch (error) {
    if (isCurrent(currentSession)) {
      sessionId++;
      await stopIfListening();
      await removeNativeDictationListeners();
    }
    throw error;
  }
}

export async function stopNativeDictation() {
  // Invalidate pending permission checks/listener registrations immediately.
  sessionId++;
  await stopIfListening();
  await removeNativeDictationListeners();
}
