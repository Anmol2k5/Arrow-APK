import { useEffect, useRef, useState } from 'react';
import { Pressable, StyleSheet, Text, View } from 'react-native';
import type { DimensionValue } from 'react-native';
import { createAssistantTaskCoordinator } from './assistantTasks';
import type { AssistantTaskBounds } from './assistantTasks';
import { recordAssistantLocalActivity } from './AssistantLocalData';

function Button({ label, run }: { label: string; run(): void }) {
  return <Pressable accessibilityRole="button" onPress={run} style={styles.button}>
    <Text style={styles.title}>{label}</Text>
  </Pressable>;
}
const percent = (n: number): DimensionValue => `${n * 100}%`;

/** This local guide cannot dispatch actions, change Settings, or send screen data. */
export function BluetoothGuideTask({ observationId, box }: { observationId: string; box: AssistantTaskBounds }) {
  const ref = useRef<ReturnType<typeof createAssistantTaskCoordinator> | null>(null);
  if (!ref.current) ref.current = createAssistantTaskCoordinator();
  const task = ref.current;
  const [state, setState] = useState(task.snapshot);
  const sync = () => setState(task.snapshot());
  useEffect(() => {
    const timer = setInterval(() => {
      const next = task.snapshot();
      setState(prev => prev.phase === next.phase && prev.observation === next.observation && prev.preview === next.preview ? prev : next);
    }, 500);
    return () => { clearInterval(timer); task.stop(task.snapshot().epoch); };
  }, [task]);

  function start() {
    const current = task.start('bluetooth-settings');
    const ticket = task.requestObservation(current.epoch, observationId);
    if (ticket && task.observe(ticket, { id: observationId, scope: 'bluetooth-settings', regions: [{ id: 'pair_new_device', box }] })) {
      task.propose(current.epoch, observationId, { kind: 'highlight', regionId: 'pair_new_device' });
      void recordAssistantLocalActivity('workflow', 'opened');
    }
    sync();
  }

  const region = state.guidance?.kind === 'highlight' ? state.guidance.region.box : null;
  const busy = ['ready', 'waiting-observation', 'awaiting-human'].includes(state.phase);
  return <View style={styles.panel}>
    <Text accessibilityRole="header" style={styles.title}>Pairing walkthrough</Text>
    <Text style={styles.body}>This preview points to a recorded control. You make all changes in Android Settings.</Text>
    {state.phase === 'idle' && <Button label="Start walkthrough" run={start} />}
    {state.preview?.step.kind === 'highlight' && <Button label="Point to Pair new device" run={() => {
      if (state.preview) task.confirm(state.preview);
      sync();
    }} />}
    {region && <View style={styles.preview} accessible accessibilityLabel="Pair new device location in the recorded Settings layout">
      <View style={[styles.box, { left: percent(region.left), top: percent(region.top), width: percent(region.right - region.left), height: percent(region.bottom - region.top) }]} />
    </View>}
    {state.phase === 'ready' && state.steps > 0 && <Button label="Review completion" run={() => {
      task.propose(state.epoch, observationId, { kind: 'finish' });
      sync();
    }} />}
    {state.preview?.step.kind === 'finish' && <>
      <Text style={styles.body}>Did you locate the pairing control? Arrow has not verified a connected device.</Text>
      <View style={styles.row}>{(['done', 'not-done'] as const).map(outcome =>
        <Button key={outcome} label={outcome === 'done' ? 'Yes, I found it' : 'Not completed'} run={() => {
          if (state.preview && task.verifyFinished(state.preview, outcome)) {
            void recordAssistantLocalActivity('workflow', outcome === 'done' ? 'completed' : 'cancelled');
          }
          sync();
        }} />)}
      </View>
    </>}
    {busy && <Button label="Stop walkthrough" run={() => {
      if (task.stop(state.epoch)) void recordAssistantLocalActivity('workflow', 'cancelled');
      sync();
    }} />}
    {state.phase === 'waiting-observation' && <Text accessibilityLiveRegion="polite" style={styles.body}>This observation expired. Request a fresh Bluetooth inspection.</Text>}
    {(state.phase === 'stopped' || state.phase === 'expired') && <Text accessibilityLiveRegion="polite" style={styles.body}>Walkthrough ended. Request a fresh inspection to start again.</Text>}
    {state.phase === 'finished' && <Text accessibilityLiveRegion="polite" style={styles.body}>{state.outcome === 'done'
      ? 'You confirmed finding the pairing control.' : 'You marked the walkthrough not completed.'}</Text>}
  </View>;
}
const styles = StyleSheet.create({
  panel: { borderTopWidth: 1, borderTopColor: '#dcdbe5', paddingTop: 12, gap: 8 },
  title: { color: '#242342', fontSize: 15, fontWeight: '700' },
  body: { color: '#56596b', fontSize: 14, lineHeight: 20 },
  button: { minHeight: 44, justifyContent: 'center', padding: 9, borderRadius: 10, backgroundColor: '#ece8fd' },
  row: { flexDirection: 'row', flexWrap: 'wrap', gap: 8 },
  preview: { height: 150, width: 95, overflow: 'hidden', borderWidth: 1, borderColor: '#a49fbd', borderRadius: 6 },
  box: { position: 'absolute', borderWidth: 2, borderColor: '#5141c9', backgroundColor: '#ece8fd' },
});
