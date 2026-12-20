import {
  getRecordingPermissionsAsync, RecordingPresets, requestRecordingPermissionsAsync,
  setAudioModeAsync, useAudioRecorder,
} from 'expo-audio';
import { requireOptionalNativeModule } from 'expo';
import { File } from 'expo-file-system';
import { useEffect, useRef, useState } from 'react';
import { AppState, Platform, Pressable, StyleSheet, Text } from 'react-native';

import { maxAudioBytes } from './connection';

type PairedVoiceNative = {
  acquirePairedVoiceMic?: () => Promise<string | null>;
  releasePairedVoiceMic?: (token: string) => Promise<void>;
  addListener?: (event: 'onAssistantEmergencyStop', listener: () => void) => { remove: () => void };
};
const voiceNative = Platform.OS === 'android'
  ? requireOptionalNativeModule<PairedVoiceNative>('ArrowPhoneGuide') : null;

const recordingOptions = {
  ...RecordingPresets.HIGH_QUALITY,
  directory: 'cache' as const,
  sampleRate: 24_000,
  numberOfChannels: 1,
  bitRate: 48_000,
  android: { ...RecordingPresets.HIGH_QUALITY.android, maxFileSize: maxAudioBytes },
};

const recordingDurationSeconds = 15;

type Capture = {
  ready: Promise<void>;
  released: boolean;
  discarded: boolean;
  prepared: boolean;
  previousUri: string | null;
  micLease?: string;
  uri?: string | null;
  startedAt?: number;
  timer?: ReturnType<typeof setTimeout>;
};

export function PushToTalk({ enabled, onClip, onError, onBusyChange }: {
  enabled: boolean;
  onClip: (audio: string) => void;
  onError: (message: string) => void;
  onBusyChange: (busy: boolean) => void;
}) {
  const recorder = useAudioRecorder(recordingOptions);
  const capture = useRef<Capture | null>(null);
  const mounted = useRef(true);
  const currentProps = useRef({ enabled, onClip, onError, onBusyChange });
  const [phase, setPhase] = useState<'idle' | 'starting' | 'recording' | 'limit' | 'finishing'>('idle');
  currentProps.current = { enabled, onClip, onError, onBusyChange };

  async function prepare(current: Capture) {
    let permission = await getRecordingPermissionsAsync();
    if (current.released) return;
    if (!permission.granted) permission = await requestRecordingPermissionsAsync();
    if (!mounted.current) return;
    if (!permission.granted) {
      currentProps.current.onError('Enable microphone access for Arrow in your phone settings.');
      return;
    }
    if (current.released || AppState.currentState !== 'active') return;
    // A reviewed, foreground PC recording must not compete with the optional wake microphone.
    if (voiceNative?.acquirePairedVoiceMic) {
      const lease = await voiceNative.acquirePairedVoiceMic();
      if (!lease) throw new Error('Assistant microphone still active');
      current.micLease = lease;
    }
    if (current.released || AppState.currentState !== 'active') return;
    await setAudioModeAsync({ allowsRecording: true, allowsBackgroundRecording: false, shouldPlayInBackground: false });
    if (current.released || AppState.currentState !== 'active') return;
    await recorder.prepareToRecordAsync();
    current.prepared = true;
    current.uri = recorder.uri;
    if (!current.uri || current.uri === current.previousUri) throw new Error('Voice recording unavailable');
    if (current.released || AppState.currentState !== 'active') return;
    recorder.record({ forDuration: recordingDurationSeconds });
    current.startedAt = Date.now();
    current.timer = setTimeout(() => {
      if (!current.released && mounted.current) setPhase('limit');
    }, recordingDurationSeconds * 1000);
    setPhase('recording');
  }

  async function finish(current: Capture, discard: boolean) {
    current.discarded ||= discard;
    if (current.released) return;
    current.released = true;
    clearTimeout(current.timer);
    if (mounted.current) setPhase('finishing');
    let file: File | undefined;
    let audio: string | undefined;
    try {
      await current.ready;
      if (current.prepared) await recorder.stop();
      if (current.discarded || !current.startedAt || AppState.currentState !== 'active') return;
      if (Date.now() - current.startedAt < 250) {
        currentProps.current.onError('Hold to talk while you say the full question.');
        return;
      }
      const uri = current.uri ?? recorder.uri;
      if (!uri?.startsWith('file://') || !uri.endsWith('.m4a') || uri === current.previousUri) {
        throw new Error('Voice recording unavailable');
      }
      file = new File(uri);
      if (!file.exists || file.size === 0) throw new Error('Voice recording unavailable');
      if (file.size > maxAudioBytes) {
        currentProps.current.onError('This recording is too large. Try a shorter question.');
        return;
      }
      audio = await file.base64();
    } catch {
      if (!current.discarded && mounted.current) currentProps.current.onError('Arrow could not record this question. Try holding to talk again.');
    } finally {
      try {
        const uri = current.uri ?? recorder.uri;
        if (!file && uri?.startsWith('file://') && uri.endsWith('.m4a') && uri !== current.previousUri) file = new File(uri);
        if (file?.exists) file.delete();
      } catch {
        // The native recorder uses the app's cache directory.
      }
      await setAudioModeAsync({ allowsRecording: false }).catch(() => {});
      const microphone = current.micLease;
      if (microphone) await voiceNative?.releasePairedVoiceMic?.(microphone).catch(() => {});
      if (capture.current === current) capture.current = null;
      if (mounted.current) {
        setPhase('idle');
        currentProps.current.onBusyChange(false);
      }
    }
    if (audio && !current.discarded && mounted.current && AppState.currentState === 'active') {
      currentProps.current.onClip(audio);
    }
  }

  function start() {
    if (!currentProps.current.enabled || AppState.currentState !== 'active' || capture.current) return;
    const current: Capture = {
      ready: Promise.resolve(), released: false, discarded: false, prepared: false, previousUri: recorder.uri,
    };
    capture.current = current;
    currentProps.current.onBusyChange(true);
    setPhase('starting');
    current.ready = prepare(current);
    void current.ready.catch(() => void finish(current, false));
  }

  function release() {
    if (capture.current) void finish(capture.current, AppState.currentState !== 'active');
  }

  useEffect(() => {
    mounted.current = true;
    const change = AppState.addEventListener('change', (state) => {
      if (state !== 'active' && capture.current) void finish(capture.current, true);
    });
    const stop = voiceNative?.addListener?.('onAssistantEmergencyStop', () => {
      if (capture.current) void finish(capture.current, true);
    });
    return () => {
      mounted.current = false;
      stop?.remove();
      change.remove();
      if (capture.current) void finish(capture.current, true);
    };
  }, [recorder]);

  useEffect(() => {
    if (!enabled && capture.current) void finish(capture.current, true);
  }, [enabled]);

  const title = {
    idle: 'Hold to talk', starting: 'Starting microphone…', recording: 'Release to ask',
    limit: '15 seconds recorded. Release to ask', finishing: 'Preparing voice question…',
  }[phase];
  return (
    <Pressable
      accessibilityRole="button"
      accessibilityLabel={title}
      accessibilityActions={[{ name: 'talk', label: 'Start or stop a voice question' }]}
      onAccessibilityAction={({ nativeEvent }) => {
        if (nativeEvent.actionName !== 'talk') return;
        if (capture.current) release();
        else start();
      }}
      disabled={!enabled}
      onPressIn={start}
      onPressOut={release}
      style={[styles.button, phase === 'recording' && styles.recording, !enabled && styles.disabled]}
    >
      <Text style={styles.label}>{title}</Text>
    </Pressable>
  );
}

const styles = StyleSheet.create({
  button: { minHeight: 46, justifyContent: 'center', alignItems: 'center', borderRadius: 12, backgroundColor: '#ece8fd', padding: 10 },
  recording: { backgroundColor: '#fbe6e3' },
  disabled: { opacity: 0.45 },
  label: { color: '#242342', fontSize: 15, fontWeight: '700', textAlign: 'center' },
});
