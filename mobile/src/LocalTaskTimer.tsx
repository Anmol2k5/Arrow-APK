import { useEffect, useRef, useState } from 'react';
import { AppState, Pressable, StyleSheet, Text, View } from 'react-native';
import {
  INITIAL_TIMER_TASK, reduceTimerTask, TIMER_CHOICES, timerMilliseconds, type TimerEvent, type TimerStep,
} from './TimerTaskLoop';

type InputEvent = TimerEvent extends infer E ? E extends { now: number } ? Omit<E, 'now'> : never : never;
const notes: Record<TimerStep, string> = {
  'preview-start': 'Previewed a local countdown.',
  started: 'You started the countdown.',
  paused: 'Countdown paused.',
  'fresh-read': 'Read the current remaining time for review.',
  resumed: 'You confirmed on a fresh preview.',
  'ready-to-verify': 'Local clock reached the time limit.',
  'elapsed-verified': 'You checked the elapsed countdown.',
  stopped: 'Stopped and cleared the countdown.',
  expired: 'Task expired. Start a new countdown.',
  'evidence-expired': 'Resume preview invalidated. Read the remaining time again.',
};

function TimerButton({ title, onPress }: { title: string; onPress: () => void }) {
  return <Pressable accessibilityRole="button" onPress={onPress}
    style={({ pressed }) => [styles.button, pressed && styles.pressed]}><Text style={styles.buttonText}>{title}</Text></Pressable>;
}

export function LocalTaskTimer({ onClose }: { onClose: () => void }) {
  const [view, setView] = useState(INITIAL_TIMER_TASK);
  const current = useRef(INITIAL_TIMER_TASK);
  const focused = useRef(AppState.currentState === 'active');
  function apply(event: InputEvent, user = true) {
    if (user && (!focused.current || AppState.currentState !== 'active')) return;
    const next = reduceTimerTask(current.current, { ...event, now: performance.now() } as TimerEvent);
    if (next !== current.current) { current.current = next; setView(next); }
  }
  useEffect(() => {
    const lose = () => { focused.current = false; apply({ type: 'blur' }, false); };
    const gain = () => {
      if (AppState.currentState !== 'active') return;
      focused.current = true;
      apply({ type: 'tick' }, false);
    };
    const app = AppState.addEventListener('change', (status) => { if (status === 'active') gain(); else lose(); });
    const blur = AppState.addEventListener('blur', lose);
    const focus = AppState.addEventListener('focus', gain);
    return () => { app.remove(); blur.remove(); focus.remove(); };
  }, []);
  const ticking = 'deadline' in view && view.phase !== 'verified';
  useEffect(() => {
    if (!ticking) return;
    const interval = setInterval(() => {
      if (focused.current && AppState.currentState === 'active') apply({ type: 'tick' }, false);
    }, 250);
    return () => clearInterval(interval);
  }, [ticking]);

  const remaining = Math.ceil(timerMilliseconds(view) / 1000);
  const displayTime = (value: number) => `${value}s`;
  const choosing = view.phase === 'idle' || view.phase === 'stopped' || view.phase === 'expired' || view.phase === 'verified';
  const preview = view.phase === 'preview';
  const paused = view.phase === 'paused';
  const resume = view.phase === 'resume-preview';
  return <View style={styles.panel}>
    <Text accessibilityRole="header" style={styles.title}>Arrow countdown task</Text>
    <Text style={styles.body}>Local and foreground-only. No alarm, external Clock app, or network.</Text>
    <View style={styles.row}>
      <TimerButton title="Back to planner" onPress={() => { apply({ type: 'stop' }); onClose(); }} />
      {!choosing && <TimerButton title="Stop countdown" onPress={() => apply({ type: 'stop' })} />}
    </View>
    {choosing && <>
      {view.phase === 'verified' && <Text accessibilityLiveRegion="polite" style={styles.body}>Verified from Arrow’s local countdown: {view.seconds} seconds elapsed.</Text>}
      {view.phase === 'expired' && <Text accessibilityLiveRegion="polite" style={styles.body}>This task expired without verification.</Text>}
      <View style={styles.row}>
        {TIMER_CHOICES.map((seconds) => <TimerButton key={seconds} title={`Preview ${seconds}s`}
          onPress={() => apply({ type: 'choose', seconds })} />)}
      </View>
    </>}
    {preview && <>
      <Text style={styles.body}>Start an in-app {displayTime(remaining)} countdown now?</Text>
      <TimerButton title="Start countdown" onPress={() => apply({ type: 'start', revision: view.revision })} />
    </>}
    {view.phase === 'counting' && <>
      <Text style={styles.timer}>{displayTime(remaining)}</Text>
      <TimerButton title="Pause" onPress={() => apply({ type: 'pause', revision: view.revision })} />
    </>}
    {(paused || resume) && <>
      <Text style={styles.body}>{paused ? 'Paused. Read the remaining time before resuming.' : `Fresh preview: resume with ${displayTime(remaining)} remaining?`}</Text>
      {paused
        ? <TimerButton title="Read remaining time" onPress={() => apply({ type: 'inspect', revision: view.revision })} />
        : <TimerButton title="Resume countdown" onPress={() => apply({ type: 'resume', revision: view.revision })} />}
    </>}
    {view.phase === 'ready-to-verify' && <>
      <Text accessibilityLiveRegion="polite" style={styles.body}>Countdown reached zero. Check the result to mark it verified.</Text>
      <TimerButton title="Verify elapsed time" onPress={() => apply({ type: 'verify', revision: view.revision })} />
    </>}
    {view.history.length > 0 && <View>
      <Text style={styles.title}>This task’s recent steps</Text>
      {view.history.map((item, i) => <Text key={`${item}-${i}`} style={styles.body}>• {notes[item]}</Text>)}
    </View>}
  </View>;
}

const styles = StyleSheet.create({
  panel: { borderRadius: 14, padding: 12, gap: 8, backgroundColor: '#f5f2fd' },
  title: { color: '#262143', fontSize: 16, fontWeight: '700' },
  timer: { color: '#262143', fontSize: 28, fontWeight: '700' },
  body: { color: '#514c65', fontSize: 14, lineHeight: 20 },
  row: { flexDirection: 'row', flexWrap: 'wrap', gap: 8 },
  button: { alignSelf: 'flex-start', justifyContent: 'center', minHeight: 48, paddingHorizontal: 12, backgroundColor: '#e8e3f8', borderRadius: 12 },
  buttonText: { color: '#32265b', fontSize: 14, fontWeight: '600' },
  pressed: { opacity: 0.62 },
});
