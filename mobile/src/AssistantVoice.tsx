import { JoyridePanel } from './JoyridePanel';
import { requestAssistantEmergencyStop,useIslandActivity } from './ActivityIsland';
import { assistantStopWords } from './assistantStopWords';
import { requireOptionalNativeModule } from 'expo';
import { getRecordingPermissionsAsync, requestRecordingPermissionsAsync } from 'expo-audio';
import { useEffect, useImperativeHandle, useRef, useState, type Ref } from 'react';
import { AccessibilityInfo, AppState, Platform, Pressable, StyleSheet, Text, View } from 'react-native';
import { loadAssistantLocalPreferences } from './AssistantLocalData';
import { SPEECH_RATES, heldRelease, voiceChoices, voiceProgress, type SpeechRate, type VoicePhase, type VoiceRequest } from './assistantVoiceState';

import { newForegroundVoiceSession, type VoiceReplyCompletion, type VoiceReplyTicket } from './foregroundVoiceSession';

type VoiceLanguage = 'en-IN' | 'hi-IN';
type VoiceModule = {
  openRealtimeVoice?(): Promise<void>;
  dictate(locale: VoiceLanguage, id: number): Promise<string>;
  finishDictation(id: number): Promise<void>;
  listVoices(locale: VoiceLanguage, id: number): Promise<string[]>;
  speak(text: string, locale: VoiceLanguage, rate: SpeechRate, voiceName: string | null, id: number): Promise<boolean>;
  addListener(event: 'onVoiceProgress', listener: (event: unknown) => void): { remove(): void };
  stopRequest(id: number): Promise<void>;
};
type Pending = VoiceRequest;
let nextVoiceId = 0;
export type VoiceControls = { narrate?(text:string,locale?:VoiceLanguage,narrationRate?:SpeechRate):Promise<boolean|undefined>; stop(): void; stopAndWait?():Promise<void>; armReply(id: number): VoiceReplyTicket | null; closeConversation(): void };

const voice = Platform.OS === 'android' && Number(Platform.Version) >= 33
  ? requireOptionalNativeModule<VoiceModule>('ArrowLocalAssistantVoice')
  : null;
const MAX_SPEAK_CHARS = 1_500;

function voiceProblem(failure: unknown, kind: Pending['kind']): string {
  const code = failure && typeof failure === 'object' && 'code' in failure ? failure.code : null;
  if (code === 'VOICE_MIC_PERMISSION') return 'Microphone access is off. You can keep typing.';
  if (code === 'VOICE_NO_MATCH') return 'No speech was recognized. Try again or type your message.';
  if (code === 'VOICE_NO_LANGUAGE') return 'The selected offline language or voice isn’t installed. Check Android’s speech settings.';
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

export function AssistantVoice({ active, sessionAllowed = active, reply, completedReply, onTranscript, onStopConversation, dictationOnly = false, hidden=false, planVoice=false, ref }: {
  active: boolean; sessionAllowed?: boolean; dictationOnly?: boolean; hidden?:boolean; planVoice?:boolean; reply: string; completedReply?: VoiceReplyCompletion | null;
  onTranscript: (text: string) => void; onStopConversation?: () => void; ref?: Ref<VoiceControls>;
}) {
  const [language, setLanguage] = useState<VoiceLanguage>('en-IN');
  const [phase, setPhase] = useState<VoicePhase>('idle');
  const [notice, setNotice] = useState('');
  const [conversationOn, setConversationOn] = useState(false);
  const conversation = useRef<ReturnType<typeof newForegroundVoiceSession> | null>(null);
  const conversationTimer = useRef<ReturnType<typeof setTimeout> | null>(null);
  const [preview, setPreview] = useState('');
  const [level, setLevel] = useState(0);
  const [reduceMotion, setReduceMotion] = useState(true);
  const [rate, setRate] = useState<SpeechRate>(1);
  const [voices, setVoices] = useState<string[]>([]);
  const [voiceName, setVoiceName] = useState<string | null>(null);
  const phaseRef = useRef<VoicePhase>('idle');
  function updatePhase(next: VoicePhase) {
    phaseRef.current = next;
    setPhase(next);
  }
  function chooseLanguage(next: VoiceLanguage) {
    setLanguage(next);
    setVoices([]);
    setVoiceName(null);
  }
  const pending = useRef<Pending | null>(null);
  const held = useRef<Pending | null>(null);
  const stopped = useRef<Promise<void>>(Promise.resolve());
  const mounted = useRef(true);
  const openingLiveVoice = useRef(false);
  const current = useRef({ active, sessionAllowed, onTranscript });
  current.current = { active, sessionAllowed, onTranscript };

  function cancel(text?: string) {
    const prior = pending.current;
    if (!prior) return;
    pending.current = null;
    held.current = null;
    // A later tap waits for the previous native session to close. This prevents
    // an old cancellation from affecting a newly started session.
    try { stopped.current = voice?.stopRequest(prior.id).catch(() => {}) ?? Promise.resolve(); }
    catch { stopped.current = Promise.resolve(); }
    if (mounted.current) {
      updatePhase('idle');
      setPreview('');
      setLevel(0);
      setNotice(text ?? '');
    }
  }

  function closeConversation(reason?: string) {
    const wasOpen = conversation.current !== null;
    conversation.current?.close();
    conversation.current = null;
    if (conversationTimer.current !== null) clearTimeout(conversationTimer.current);
    conversationTimer.current = null;
    cancel(reason);
    if (wasOpen && mounted.current) {
      setConversationOn(false);
      if (reason) setNotice(reason);
    }
  }

  function openConversation() {
    if (!voice || !current.current.active || !current.current.sessionAllowed || pending.current
      || conversation.current || AppState.currentState !== 'active') return;
    const session = newForegroundVoiceSession(Date.now());
    conversation.current = session;
    setConversationOn(true);
    setNotice('Voice conversation is on. Tap or hold Dictate for each turn.');
    conversationTimer.current = setTimeout(() => {
      if (conversation.current === session) closeConversation('Voice conversation expired and stopped.');
    }, Math.max(0, session.deadline - Date.now()));
  }

  useImperativeHandle(ref, () => ({
    narrate: (text,locale,narrationRate)=>speak(text,locale,narrationRate),
    stop: () => cancel(),
    stopAndWait: () => {cancel();return stopped.current;},
    closeConversation: () => closeConversation(),
    armReply: (id) => current.current.active && current.current.sessionAllowed && AppState.currentState === 'active'
      ? conversation.current?.arm(id, Date.now()) ?? null : null,
  }));
  useEffect(() => {
    mounted.current = true;
    const sub = AppState.addEventListener('change', (state) => {
      if (state !== 'active') closeConversation('Voice conversation stopped when Arrow left the foreground.');
    });
    const blur = Platform.OS === 'android' ? AppState.addEventListener('blur', () => closeConversation('Voice stopped when Arrow lost focus.')) : null;
    const motion = AccessibilityInfo.addEventListener('reduceMotionChanged', setReduceMotion);
    void AccessibilityInfo.isReduceMotionEnabled().then((enabled) => { if (mounted.current) setReduceMotion(enabled); }).catch(() => {});
    const subscription = voice?.addListener('onVoiceProgress', (event) => {
      const request = pending.current;
      if (!request || !owns(request)) return;
      const update = voiceProgress(request, phaseRef.current, event);
      if (!update) return;
      updatePhase(update.phase);
      if (update.preview !== undefined) setPreview(update.preview);
      if (update.level !== undefined) setLevel(update.level);
    });
    return () => {
      sub.remove();
      blur?.remove();
      motion.remove();
      subscription?.remove();
      mounted.current = false;
      closeConversation();
    };
  }, []);
  useEffect(() => { if (!active) closeConversation('Voice stopped when this view closed.'); }, [active]);
  useEffect(() => { if (!sessionAllowed) closeConversation(); }, [sessionAllowed]);
  useEffect(() => {
    if (!completedReply || !active || !sessionAllowed || AppState.currentState !== 'active') return;
    const text = conversation.current?.take(completedReply, Date.now());
    if (text && !pending.current) void speak(text);
  }, [completedReply, active, sessionAllowed]);

  function owns(request: Pending) {
    return current.current.active && mounted.current && pending.current === request && AppState.currentState === 'active';
  }

  function start(kind: Pending['kind']): Pending | undefined {
    if (!voice || !current.current.active || pending.current || AppState.currentState !== 'active') return;
    const request = { kind, id: nextVoiceId = nextVoiceId % 2_000_000_000 + 1 };
    pending.current = request;
    setNotice('');
    setPreview('');
    setLevel(0);
    updatePhase('starting');
    return request;
  }

  function finish(request: Pending) {
    if (pending.current !== request) return;
    pending.current = null;
    if (held.current === request) held.current = null;
    if (mounted.current) { updatePhase('idle'); setPreview(''); setLevel(0); }
  }

  async function dictate(hold = false) {
    const request = start('dictate');
    if (!request || !voice) return;
    if (hold) held.current = request;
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
      const text = (await voice.dictate(language, request.id)).trim();
      if (!owns(request)) return;
      if (!text) {
        setNotice('No speech was recognized. Try again or type your message.');
        return;
      }
      if(assistantStopWords(text,dictationOnly||(!conversation.current&&!planVoice))){
        closeConversation('Assistant stopped.');void requestAssistantEmergencyStop();return;
      }
      current.current.onTranscript(text);
      setNotice(planVoice?'Check what I heard before sharing.':dictationOnly ? 'Dictation added. Review the text before applying an edit.' : 'Dictation added. Review the text and tap Send if you want to share it with your relay.');
    } catch (failure) {
      if (owns(request)) setNotice(voiceProblem(failure, 'dictate'));
    } finally {
      finish(request);
    }
  }

  async function speak(source = reply,narrationLocale?:VoiceLanguage,narrationRate?:SpeechRate) {
    const text = source.trim();
    if (!text) return;
    const bounded = text.slice(0, MAX_SPEAK_CHARS).replace(/[\uD800-\uDBFF]$/u, '');
    const request = start('speak');
    if (!request || !voice) return;
    try {
      await stopped.current;
      if (!owns(request)) return;
      const complete = await voice.speak(bounded, narrationLocale??language, narrationRate??rate, narrationLocale&&narrationLocale!==language?null:voiceName, request.id);
      if (owns(request)) {
        setNotice(complete
          ? (bounded.length < text.length ? 'Finished reading the first part of this long reply.' : 'Finished reading.')
          : 'Read aloud could not finish.');
        return complete;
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
      chooseLanguage(preferences.language === 'hindi' ? 'hi-IN' : 'en-IN');
      setNotice('Applied the saved on-device voice language.');
    } else {
      setNotice(preferences.language === 'hinglish'
        ? 'Choose a Hindi or English voice in Android settings.'
        : 'No local voice language is saved. Choose English or Hindi here.');
    }
  }

  async function finishDictation() {
    const request = pending.current;
    if (!voice || request?.kind !== 'dictate' || !owns(request) || phaseRef.current !== 'listening') return;
    updatePhase('processing');
    try { await voice.finishDictation(request.id); }
    catch { if (owns(request)) cancel('On-device dictation could not finish.'); }
  }

  useIslandActivity(active && sessionAllowed && !dictationOnly && phase!=='idle'?phase:null,
    ()=>closeConversation('Voice stopped.'),phase==='listening'?(reduceMotion ? .45 : level):undefined,()=>void finishDictation(),active&&sessionAllowed);

  function releaseHold() {
    const request = held.current;
    held.current = null;
    if (!request || !owns(request)) return;
    const outcome = heldRelease(request, pending.current, phaseRef.current);
    if (outcome === 'finish') void finishDictation();
    else if (outcome === 'cancel') cancel('Released before the offline mic was ready. Hold again or use Dictate.');
  }

  async function loadVoices() {
    const request = start('list');
    if (!request || !voice) return;
    try {
      await stopped.current;
      if (!owns(request)) return;
      const choices = voiceChoices(await voice.listVoices(language, request.id));
      if (!owns(request)) return;
      setVoices(choices);
      if (!voiceName || !choices.includes(voiceName)) setVoiceName(null);
      setNotice(choices.length ? 'Installed voices are listed below.' : 'No installed offline voices were reported for this language.');
    } catch (failure) {
      if (owns(request)) setNotice(voiceProblem(failure, 'list'));
    } finally { finish(request); }
  }

  if (!voice || hidden) return null;
  const busy = phase !== 'idle';
  return (
    <View style={styles.section}>
      <Text style={styles.label}>Voice on this phone</Text>
      <Text style={styles.body}>{planVoice?'Speak your goal. Nothing is sent until you approve.':dictationOnly ? 'On-device dictation fills the editable command. It never changes the drawing by itself.' : 'Uses Android’s offline voice features when available. Dictation fills the composer; it never sends a message.'}</Text>
      {!dictationOnly && onStopConversation && voice.openRealtimeVoice && <View style={styles.session}>
        <Text style={styles.body}>Optional online audio with OpenAI. Opening setup does not turn on the microphone. A temporary client secret and a separate Start are required each time. Arrow does not share your screen or camera in this mode.</Text>
        <Control title="Open live voice setup · OpenAI" disabled={!active || busy || !sessionAllowed}
          onPress={() => {
            if (!mounted.current || !current.current.active || !current.current.sessionAllowed || pending.current
              || AppState.currentState !== 'active' || openingLiveVoice.current || !voice.openRealtimeVoice) return;
            openingLiveVoice.current = true;
            closeConversation();
            onStopConversation();
            void voice.openRealtimeVoice().catch(() => {
              if (mounted.current && current.current.active && AppState.currentState === 'active') {
                setNotice('OpenAI live voice is unavailable on this device. You can still use on-device dictation.');
              }
            }).finally(() => { openingLiveVoice.current = false; });
          }} />
      </View>}
      {!dictationOnly && onStopConversation && <JoyridePanel enabled={active && !busy && sessionAllowed}
        beforeOpen={() => { closeConversation(); onStopConversation(); }} />}
      {!dictationOnly && onStopConversation && <View style={styles.session}>
        <Text style={styles.body}>{conversationOn
          ? 'Voice conversation is on. Record each turn yourself and tap Send after review. New complete replies are read on this phone.'
          : 'Start a foreground conversation to read new complete replies aloud. No continuous microphone, screen or screenshot sharing.'}</Text>
        <Control title={conversationOn ? 'Stop voice conversation' : 'Start voice conversation'} selected={conversationOn}
          disabled={!conversationOn && (!active || busy || !sessionAllowed)} onPress={() => {
            if (conversationOn) {
              closeConversation('Voice conversation stopped.');
              onStopConversation();
            } else {
              openConversation();
            }
          }} />
      </View>}
      <View style={styles.row}>
        <Control title="English (India)" disabled={!active || busy} selected={language === 'en-IN'} onPress={() => chooseLanguage('en-IN')} />
        <Control title="हिन्दी (भारत)" disabled={!active || busy} selected={language === 'hi-IN'} onPress={() => chooseLanguage('hi-IN')} />
        <Control title="Use saved language" disabled={!active || busy} onPress={() => { void useSavedLanguage(); }} />
      </View>
      {!dictationOnly && <View style={styles.row}>
        {SPEECH_RATES.map((value, index) => <Control key={value} title={['Slower', 'Normal', 'Faster'][index]}
          selected={rate === value} disabled={!active || busy} onPress={() => setRate(value)} />)}
        <Control title="Find installed offline voices" disabled={!active || busy} onPress={() => void loadVoices()} />
      </View>}
      {!dictationOnly && voices.length > 0 && <View style={styles.row}>
        <Control title="Best available voice" selected={!voiceName} disabled={!active || busy} onPress={() => setVoiceName(null)} />
        {voices.map((name, index) => <Control key={name} title={'Offline voice ' + (index + 1)}
          selected={name === voiceName} disabled={!active || busy} onPress={() => setVoiceName(name)} />)}
        <Control title="Preview chosen voice" disabled={!active || busy} onPress={() => void speak(
          language === 'hi-IN' ? 'नमस्ते। यह ऐरो की ऑफ़लाइन आवाज़ का उदाहरण है।' : 'Hello. This is an example of Arrow’s offline voice.')} />
      </View>}
      <View style={styles.row}>
        {phase === 'listening' && <Control title="Finish dictation" onPress={() => void finishDictation()} />}
        {busy ? <Control title={phase === 'speaking' ? 'Stop speaking' : 'Cancel voice'} onPress={() => cancel('Voice stopped.')} />
          : <>
            <Control title={planVoice?'Speak goal':'Dictate'} disabled={!active} onPress={() => void dictate()} />
            {!dictationOnly && <Control title="Read last complete reply aloud" disabled={!active || !reply.trim()} onPress={() => void speak()} />}
          </>}
      </View>
      {(busy || notice) && <Text accessibilityLiveRegion="polite" style={styles.body}>
        {phase === 'starting' ? 'Getting voice ready…' : phase === 'listening' ? 'Listening on this phone…' : phase === 'processing' ? 'Processing speech on this phone…' : phase === 'speaking' ? 'Reading aloud…' : notice}
      </Text>}
      <Pressable accessibilityRole="button" accessibilityLabel="Hold to dictate; use Dictate for tap control"
        accessibilityState={{ disabled: !active || (busy && !held.current) }}
        onPressIn={() => { if (active && !pending.current) void dictate(true); }} onPressOut={releaseHold}
        onAccessibilityAction={({ nativeEvent }) => {
          if (nativeEvent.actionName === 'activate' && active && !pending.current) void dictate();
        }}
        accessibilityActions={[{ name: 'activate', label: 'Start dictation' }]}
        style={({ pressed }) => [styles.control, pressed && styles.selected, (!active || (busy && !held.current)) && styles.dim]}>
        <Text style={styles.buttonText}>Hold to dictate</Text>
      </Pressable>
      {phase === 'listening' && !reduceMotion && <View accessible={false} accessibilityElementsHidden importantForAccessibility="no-hide-descendants" style={styles.levelMeter}>
        {[0.4, 0.7, 1, 0.7, 0.4].map((shape, index) => <View key={index} style={[styles.levelBar, { height: 4 + 20 * shape * level }]} />)}
      </View>}
      {!!preview && <Text style={styles.body}>Preview: {preview}</Text>}
    </View>
  );
}

const styles = StyleSheet.create({
  section: { gap: 8, paddingVertical: 4 },
  session: { gap: 8, padding: 10, borderWidth: 1, borderColor: '#dcdbe5', borderRadius: 12 },
  row: { flexDirection: 'row', flexWrap: 'wrap', gap: 8 },
  label: { color: '#171928', fontSize: 15, fontWeight: '700' },
  control: { minHeight: 46, justifyContent: 'center', alignItems: 'center', borderRadius: 12,
    borderWidth: 1, borderColor: '#dcdbe5', backgroundColor: '#ffffff', paddingHorizontal: 12, paddingVertical: 9 },
  selected: { backgroundColor: '#ece8fd', borderColor: '#5141c9' },
  dim: { opacity: 0.55 },
  levelMeter: { flexDirection: 'row', alignItems: 'center', gap: 4, minHeight: 24 },
  levelBar: { width: 4, backgroundColor: '#5141c9', borderRadius: 2 },
  buttonText: { color: '#242342', fontWeight: '700', fontSize: 14 },
  body: { color: '#56596b', fontSize: 14, lineHeight: 21 },
});
