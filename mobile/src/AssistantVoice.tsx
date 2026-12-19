import { requireOptionalNativeModule } from 'expo';
import { getRecordingPermissionsAsync, requestRecordingPermissionsAsync } from 'expo-audio';
import { useEffect, useImperativeHandle, useRef, useState, type Ref } from 'react';
import { AppState, Platform, Pressable, StyleSheet, Text, View } from 'react-native';
import { loadAssistantLocalPreferences } from './AssistantLocalData';

type VoiceLanguage = 'en-IN' | 'hi-IN';
type VoiceModule = {
  dictate(locale: VoiceLanguage): Promise<string>;
  speak(text: string, locale: VoiceLanguage): Promise<boolean>;
  stop(): Promise<void>;
};
type Pending = { kind: 'dictate' | 'speak' };
export type VoiceControls = { stop(): void };

const voice = Platform.OS === 'android' && Number(Platform.Version) >= 33
  ? requireOptionalNativeModule<VoiceModule>('ArrowLocalAssistantVoice')
  : null;
const MAX_SPEAK_CHARS = 1_500;

function voiceProblem(failure: unknown, kind: Pending['kind']): string {
  const code = failure && typeof failure === 'object' && 'code' in failure ? failure.code : null;
  if (code === 'VOICE_MIC_PERMISSION') return 'Microphone access is off. You can keep typing.';
  if (code === 'VOICE_NO_MATCH') return 'No speech was recognized. Try again or type your message.';
  if (code === 'VOICE_TIMEOUT') return 'Voice timed out. Try again or use text.';
  if (code === 'VOICE_CANCELED') return 'Voice stopped.';
  return kind === 'dictate'
    ? 'Offline dictation couldn’t start or finish. Check that Android’s on-device speech service has the selected language, or keep typing.'
    : 'Read aloud couldn’t finish. Check that an offline voice is installed for your language; the reply is still available as text.';
}

function Control({ title, onPress, disabled = false, selected }: {
  title: string; onPress: () => void; disabled?: boolean; selected?: boolean;
}) {
  return <Pressable accessibilityRole="button" accessibilityState={{ disabled, selected }} disabled={disabled}
    onPress={onPress} style={({ pressed }) => [styles.control, selected && styles.selected, (disabled || pressed) && styles.dim]}>
    <Text style={styles.buttonText}>{title}</Text>
  </Pressable>;
}

export function AssistantVoice({ active, reply, onTranscript, ref }: {
  active: boolean; reply: string; onTranscript: (text: string) => void; ref?: Ref<VoiceControls>;
}) {
  const [language, setLanguage] = useState<VoiceLanguage>('en-IN');
  const [phase, setPhase] = useState<'idle' | 'starting' | 'listening' | 'speaking'>('idle');
  const [notice, setNotice] = useState('');
  const pending = useRef<Pending | null>(null);
  const stopped = useRef<Promise<void>>(Promise.resolve());
  const mounted = useRef(true);
  const current = useRef({ active, onTranscript });
  current.current = { active, onTranscript };

  function cancel(text?: string) {
    if (!pending.current) return;
    pending.current = null;
    // A later tap waits for the previous native session to close. This prevents
    // an old cancellation from affecting a newly started session.
    try { stopped.current = voice?.stop().catch(() => {}) ?? Promise.resolve(); }
    catch { stopped.current = Promise.resolve(); }
    if (mounted.current) {
      setPhase('idle');
      setNotice(text ?? '');
    }
  }

  useImperativeHandle(ref, () => ({ stop: () => cancel() }));
  useEffect(() => {
    mounted.current = true;
    const sub = AppState.addEventListener('change', (state) => {
      if (state !== 'active') cancel('Voice stopped when Arrow left the foreground.');
    });
    return () => {
      sub.remove();
      mounted.current = false;
      cancel();
    };
  }, []);
  useEffect(() => { if (!active) cancel(); }, [active]);

  function owns(request: Pending) {
    return current.current.active && mounted.current && pending.current === request && AppState.currentState === 'active';
  }

  function start(kind: Pending['kind']): Pending | undefined {
    if (!voice || !current.current.active || pending.current || AppState.currentState !== 'active') return;
    const request = { kind };
    pending.current = request;
    setNotice('');
    setPhase('starting');
    return request;
  }

  function finish(request: Pending) {
    if (pending.current !== request) return;
    pending.current = null;
    if (mounted.current) setPhase('idle');
  }

  async function dictate() {
    const request = start('dictate');
    if (!request || !voice) return;
    try {
      await stopped.current;
      if (!owns(request)) return;
      let permission = await getRecordingPermissionsAsync();
      if (!owns(request)) return;
      if (!permission.granted) permission = await requestRecordingPermissionsAsync();
      if (!owns(request)) return;
      if (!permission.granted) {
        setNotice('Microphone access is off. You can keep typing, or enable it for Arrow in Android settings.');
        return;
      }
      setPhase('listening');
      const text = (await voice.dictate(language)).trim();
      if (!owns(request)) return;
      if (!text) {
        setNotice('No speech was recognized. Try again or type your message.');
        return;
      }
      current.current.onTranscript(text);
      setNotice('Dictation added. Review the text and tap Send if you want to share it with your relay.');
    } catch (failure) {
      if (owns(request)) setNotice(voiceProblem(failure, 'dictate'));
    } finally {
      finish(request);
    }
  }

  async function speak() {
    const text = reply.trim();
    if (!text) return;
    const bounded = text.slice(0, MAX_SPEAK_CHARS).replace(/[\uD800-\uDBFF]$/u, '');
    const request = start('speak');
    if (!request || !voice) return;
    try {
      await stopped.current;
      if (!owns(request)) return;
      setPhase('speaking');
      const complete = await voice.speak(bounded, language);
      if (owns(request)) {
        setNotice(complete
          ? (bounded.length < text.length ? 'Finished reading the first part of this long reply.' : 'Finished reading.')
          : 'Read aloud could not finish.');
      }
    } catch (failure) {
      if (owns(request)) setNotice(voiceProblem(failure, 'speak'));
    } finally {
      finish(request);
    }
  }

  async function useSavedLanguage() {
    if (!current.current.active || pending.current) return;
    const preferences = await loadAssistantLocalPreferences();
    if (!mounted.current || !current.current.active || pending.current) return;
    if (preferences.language === 'hindi' || preferences.language === 'english') {
      setLanguage(preferences.language === 'hindi' ? 'hi-IN' : 'en-IN');
      setNotice('Applied the saved on-device voice language.');
    } else {
      setNotice(preferences.language === 'hinglish'
        ? 'Android provides a Hindi or English voice. Pick one; typed chat can still use Hinglish.'
        : 'No local voice language is saved. Choose English or Hindi here.');
    }
  }

  if (!voice) return null;
  const busy = phase !== 'idle';
  return (
    <View style={styles.section}>
      <Text style={styles.label}>Voice on this phone</Text>
      <Text style={styles.body}>Uses Android’s offline voice features when available. Dictation fills the composer; it never sends a message.</Text>
      <View style={styles.row}>
        <Control title="English (India)" disabled={!active || busy} selected={language === 'en-IN'} onPress={() => setLanguage('en-IN')} />
        <Control title="हिन्दी (भारत)" disabled={!active || busy} selected={language === 'hi-IN'} onPress={() => setLanguage('hi-IN')} />
        <Control title="Use saved language" disabled={!active || busy} onPress={() => { void useSavedLanguage(); }} />
      </View>
      <View style={styles.row}>
        {busy ? <Control title={phase === 'speaking' ? 'Stop speaking' : 'Cancel voice'} onPress={() => cancel('Voice stopped.')} />
          : <>
            <Control title="Dictate" disabled={!active} onPress={() => void dictate()} />
            <Control title="Read last complete reply aloud" disabled={!active || !reply.trim()} onPress={() => void speak()} />
          </>}
      </View>
      {(busy || notice) && <Text accessibilityLiveRegion="polite" style={styles.body}>
        {phase === 'starting' ? 'Getting voice ready…' : phase === 'listening' ? 'Listening on this phone…' : phase === 'speaking' ? 'Reading aloud…' : notice}
      </Text>}
    </View>
  );
}

const styles = StyleSheet.create({
  section: { gap: 8, paddingVertical: 4 },
  row: { flexDirection: 'row', flexWrap: 'wrap', gap: 8 },
  label: { color: '#171928', fontSize: 15, fontWeight: '700' },
  control: { minHeight: 46, justifyContent: 'center', alignItems: 'center', borderRadius: 12,
    borderWidth: 1, borderColor: '#dcdbe5', backgroundColor: '#ffffff', paddingHorizontal: 12, paddingVertical: 9 },
  selected: { backgroundColor: '#ece8fd', borderColor: '#5141c9' },
  dim: { opacity: 0.55 },
  buttonText: { color: '#242342', fontWeight: '700', fontSize: 14 },
  body: { color: '#56596b', fontSize: 14, lineHeight: 21 },
});
