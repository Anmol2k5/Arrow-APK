import { AppSequencePanel } from './AppSequencePanel';
import { requireOptionalNativeModule } from 'expo';
import { useEffect, useRef, useState } from 'react';
import { AppState, Platform, Pressable, StyleSheet, Text, TextInput, View } from 'react-native';
import { getSettingsAction, SETTINGS_ACTIONS } from './assistantPlan';
import { GuidedRunPanel } from './GuidedRunPanel';
import { LocalTaskTimer } from './LocalTaskTimer';
import { ASSISTANT_PROVIDER_LABELS, streamAssistantChat, type AssistantProvider } from './assistantTransport';
import {
  buildTaskPlannerMessage, INITIAL_TASK_PHONE, normalizeTaskGoal, reduceTaskPhone, TASK_GOAL_MAX,
  TASK_PLAN_REQUEST_MS, type BatteryRead, type TaskPhoneEvent, type TaskGoal,
} from './TaskPlanning';

type Relay = Readonly<{ endpoint: string; token: string; provider: AssistantProvider }>;
type InputEvent = TaskPhoneEvent extends infer E ? E extends { now: number } ? Omit<E, 'now'> : never : never;

const batteryDevice = Platform.OS === 'android'
  ? requireOptionalNativeModule<{ readBatterySaverState?(): Promise<boolean> }>('ArrowPhoneGuide')
  : null;
const batteryLabel = (value: boolean) => value ? 'on' : 'off';

function BatteryResult({ data }: { data: BatteryRead }) {
  return <Text accessibilityLiveRegion="polite" style={styles.body}>{
    data.after !== null && data.before !== null
      ? `Android reported Battery Saver ${batteryLabel(data.before)} before and ${batteryLabel(data.after)} after. ${data.before === data.after ? 'No change observed.' : 'A change was observed.'}`
      : data.before !== null ? `Android reported Battery Saver ${batteryLabel(data.before)} before your change.`
        : ''
  }</Text>;
}

const goalLabel: Record<TaskGoal, string> = { find: 'Find it', check: 'Check its state', change: 'Make a manual change' };
const outcomeQuestion: Record<TaskGoal, string> = {
  find: 'Did you find the control you wanted?',
  check: 'Were you able to check the state you wanted?',
  change: 'After your own change, did Android show the state you intended?',
};

function Button({ title, onPress, disabled = false }: { title: string; onPress: () => void; disabled?: boolean }) {
  return <Pressable accessibilityRole="button" accessibilityState={{ disabled }} disabled={disabled}
    onPress={onPress} style={({ pressed }) => [styles.button, (disabled || pressed) && styles.faded]}>
    <Text style={styles.buttonText}>{title}</Text>
  </Pressable>;
}

export function TaskPlanner({ active, relay }: { active: boolean; relay?: Relay | null }) {
  const [draft, setDraft] = useState('');
  const [goal, setGoal] = useState<TaskGoal>('find');
  const [expanded, setExpanded] = useState(false);
  const [sequence,setSequence]=useState(false);
  const [guided,setGuided]=useState(false);
  const [localTimer, setLocalTimer] = useState(false);
  const [view, setView] = useState(INITIAL_TASK_PHONE);
  const current = useRef(INITIAL_TASK_PHONE);
  const request = useRef<AbortController | null>(null);
  const reading = useRef<object | null>(null);
  const mounted = useRef(false);
  const context = useRef({ active, relay });
  context.current = { active, relay };

  function apply(event: InputEvent) {
    const next = reduceTaskPhone(current.current, { ...event, now: performance.now() } as TaskPhoneEvent);
    if (next !== current.current) {
      current.current = next;
      if (mounted.current) setView(next);
    }
    return next;
  }
  function stop() {
    request.current?.abort();
    request.current = null;
    reading.current = null;
    apply({ type: 'stop' });
  }

  function interruptBatteryRead() {
    if (!reading.current) return;
    reading.current = null;
    apply({ type: 'battery-interrupt', rev: current.current.rev });
  }

  useEffect(() => {
    mounted.current = true;
    const listener = AppState.addEventListener('change', (state) => {
      if (state !== 'active') {
        if (current.current.phase === 'planning') stop();
        interruptBatteryRead();
      } else apply({ type: 'tick' });
    });
    // Notification shade and other overlays can blur Android's window while AppState stays active.
    const focus = AppState.addEventListener('blur', interruptBatteryRead);
    return () => {
      mounted.current = false;
      stop();
      listener.remove();
      focus.remove();
    };
  }, []);
  useEffect(() => {
    stop();
    setDraft('');
    setExpanded(false);
    setLocalTimer(false);
  }, [active, relay?.endpoint, relay?.provider, relay?.token]);
  useEffect(() => {
    if (!('due' in view)) return;
    const timer = setTimeout(() => {
      const next = apply({ type: 'tick' });
      if (next.phase === 'failed') { request.current?.abort(); reading.current = null; }
    }, Math.max(0, view.due - performance.now()) + 10);
    return () => clearTimeout(timer);
  }, [view]);

  async function sendPlan() {
    const chosen = context.current.relay;
    const input = buildTaskPlannerMessage(draft);
    if (!chosen || !input || !context.current.active || AppState.currentState !== 'active' || request.current) return;
    const previous = current.current;
    const next = apply({ type: 'request' });
    if (next.phase !== 'planning' || next === previous) return;
    const controller = new AbortController();
    request.current = controller;
    setDraft('');
    try {
      const raw = await streamAssistantChat({
        endpoint: chosen.endpoint, token: chosen.token, provider: chosen.provider,
        messages: [{ role: 'user', content: input }], signal: controller.signal, timeoutMs: TASK_PLAN_REQUEST_MS,
      });
      const latest = context.current.relay;
      if (request.current === controller && context.current.active && AppState.currentState === 'active'
        && latest?.endpoint === chosen.endpoint && latest?.provider === chosen.provider && latest?.token === chosen.token) {
        apply({ type: 'receive', rev: next.rev, raw });
      }
    } catch {
      if (request.current === controller && !controller.signal.aborted) apply({ type: 'fail', rev: next.rev });
    } finally {
      if (request.current === controller) request.current = null;
    }
  }

  async function readBattery(rev: number, stage: 'before' | 'after') {
    if (!batteryDevice?.readBatterySaverState || !context.current.active
      || AppState.currentState !== 'active' || reading.current) return;
    const old = current.current;
    const pending = apply({ type: 'battery-request', rev, stage });
    if (pending === old || (pending.phase !== 'observe' && pending.phase !== 'verify')
      || pending.battery?.pending !== stage) return;
    const token = {};
    reading.current = token;
    let value: unknown = null;
    try { value = await batteryDevice.readBatterySaverState(); } catch { /* never expose native errors */ }
    if (reading.current !== token) return;
    reading.current = null;
    if (context.current.active && AppState.currentState === 'active') {
      apply({ type: 'battery-read', rev: pending.rev, stage, value });
    } else {
      apply({ type: 'battery-interrupt', rev: pending.rev });
    }
  }

  // Keep the in-memory receipt channel mounted across the Android handoff.
  // Hidden panels cannot issue commands; background clears live approvals.
  if (Platform.OS !== 'android') return null;
  if (guided) return <GuidedRunPanel active={active} relay={relay} onClose={()=>setGuided(false)} />;
  if (!active) return null;
  if(sequence&&relay)return <AppSequencePanel relay={relay} close={()=>setSequence(false)}/>;
  const settings = 'plan' in view ? getSettingsAction(view.plan.target) : null;
  const battery = 'battery' in view ? view.battery : undefined;
  const choosing = view.phase === 'idle' || view.phase === 'failed' || view.phase === 'finished';
  return <View style={styles.panel}>
    <Text accessibilityRole="header" style={styles.title}>Manual task planner</Text>
    {localTimer ? <LocalTaskTimer onClose={() => setLocalTimer(false)} /> : !expanded ? <>
      <Text style={styles.body}>Plan a Settings task and check the result yourself. Arrow never changes a setting.</Text>
      <View style={styles.row}>
        {relay&&Platform.OS==='android'&&Number(Platform.Version)>=33&&
          <Button title="Plan across apps" onPress={()=>{stop();setSequence(true);}}/>}
        <Button title="Open verified tasks" onPress={()=>{stop();setGuided(true);}} />
        <Button title="Open Settings planner" onPress={() => setExpanded(true)} />
        <Button title="Start an Arrow countdown task" onPress={() => { stop(); setLocalTimer(true); }} />
      </View>
    </> : <>
      <View style={styles.row}>
        <Button title="Close" onPress={() => { stop(); setDraft(''); setExpanded(false); }} />
        {!choosing && <Button title="Stop task" onPress={stop} />}
        {(view.phase === 'observe' || view.phase === 'verify') && <Button title="Pause guide"
          onPress={() => { reading.current = null; apply({ type: 'pause', rev: view.rev }); }} />}
      </View>
      {choosing && <>
        {view.phase === 'failed' && <Text accessibilityLiveRegion="polite" style={styles.body}>No current, supported plan. Choose a setting below or send a clearer goal.</Text>}
        {view.phase === 'finished' && <Text accessibilityLiveRegion="polite" style={styles.body}>{
          view.outcome === 'done' ? 'You reported that this task succeeded. This is your confirmation, separate from any Android reading.'
            : view.outcome === 'not-done' ? 'Not complete. No device changes were made by Arrow.'
              : 'Result uncertain. Arrow did not mark this task complete.'}</Text>}
        {view.phase === 'finished' && battery && (battery.before !== null || battery.after !== null) && <BatteryResult data={battery} />}
        <Text style={styles.body}>Choose a goal, then a setting. This path works offline.</Text>
        <View style={styles.row}>
          {(Object.keys(goalLabel) as TaskGoal[]).map((id) => (
            <Button disabled={goal === id} key={id} onPress={() => setGoal(id)} title={goalLabel[id]} />
          ))}
        </View>
        <View style={styles.row}>
          {SETTINGS_ACTIONS.map((item) => <Button key={item.id} title={item.label}
            onPress={() => apply({ type: 'choose', plan: { v: 1, target: item.id, goal } })} />)}
        </View>
        {relay && <>
          <Text style={styles.body}>Or ask {ASSISTANT_PROVIDER_LABELS[relay.provider]} to choose a guide via {relay.endpoint}. Only the goal below is sent, not your chat, screen, or device data. Don’t enter passwords or other secrets.</Text>
          <TextInput accessibilityLabel="Optional task goal to send to relay" style={styles.input}
            maxLength={TASK_GOAL_MAX} value={draft} onChangeText={setDraft}
            placeholder="Example: Check if Battery Saver is on" placeholderTextColor="#59536a" />
          <Button title="Send goal for plan" disabled={!normalizeTaskGoal(draft)} onPress={() => void sendPlan()} />
        </>}
      </>}
      {view.phase === 'planning' && <Text style={styles.body} accessibilityLiveRegion="polite">Waiting for the proposed guide…</Text>}
      {view.phase === 'preview' && settings && <>
        <Text style={styles.body}>{goalLabel[view.plan.goal]}: {settings.destination}. This opens no apps and changes nothing.</Text>
        <Button title="Start this manual guide" onPress={() => apply({ type: 'accept', rev: view.rev })} />
      </>}
      {view.phase === 'paused' && <>
        <Text style={styles.body}>Paused. Earlier observations are cleared. On resume, check Settings again before reporting an outcome.</Text>
        <Button title="Resume with a new check" onPress={() => apply({ type: 'resume', rev: view.rev })} />
      </>}
      {view.phase === 'observe' && settings && <>
        <Text style={styles.body}>{settings.guide} Open Settings yourself. Return here after checking the screen.</Text>
        {battery && batteryDevice?.readBatterySaverState && <>
          {battery.before === null && <>
            <Text style={styles.body}>Before making any change, you can ask Android for the current Battery Saver state. This stays on your device.</Text>
            <Button title="Read Battery Saver before change" disabled={!!battery.pending}
              onPress={() => void readBattery(view.rev, 'before')} />
          </>}
          {battery.before !== null && <BatteryResult data={battery} />}
          {battery.unavailable && <Text accessibilityLiveRegion="polite" style={styles.body}>Couldn’t read Android’s state. You can retry or continue manually.</Text>}
        </>}
        <View style={styles.row}>
          <Button title="I see the relevant control" disabled={!!battery?.pending}
            onPress={() => apply({ type: 'observe', rev: view.rev, finding: 'seen' })} />
          <Button title="I don’t see it" disabled={!!battery?.pending}
            onPress={() => apply({ type: 'observe', rev: view.rev, finding: 'not-seen' })} />
        </View>
      </>}
      {view.phase === 'verify' && <>
        {battery && battery.before !== null && <>
          {battery.after === null && <Button title="Read Battery Saver after my change" disabled={!!battery.pending}
            onPress={() => void readBattery(view.rev, 'after')} />}
          {battery.after !== null && <BatteryResult data={battery} />}
          {battery.unavailable && <Text accessibilityLiveRegion="polite" style={styles.body}>Couldn’t read Android’s state. You can retry or finish manually.</Text>}
        </>}
        <Text style={styles.body}>{outcomeQuestion[view.plan.goal]}</Text>
        <View style={styles.row}>
          <Button title="Yes" disabled={!!battery?.pending} onPress={() => apply({ type: 'verify', rev: view.rev, outcome: 'done' })} />
          <Button title="No" disabled={!!battery?.pending} onPress={() => apply({ type: 'verify', rev: view.rev, outcome: 'not-done' })} />
          <Button title="Not sure" disabled={!!battery?.pending} onPress={() => apply({ type: 'verify', rev: view.rev, outcome: 'unsure' })} />
        </View>
      </>}
    </>}
  </View>;
}

const styles = StyleSheet.create({
  panel: { backgroundColor: '#fff', borderColor: '#dddbea', borderWidth: 1, borderRadius: 16, padding: 14, gap: 8 },
  title: { fontSize: 16, fontWeight: '700', color: '#262143' },
  body: { fontSize: 14, lineHeight: 20, color: '#514c65' },
  row: { flexDirection: 'row', flexWrap: 'wrap', gap: 8 },
  button: { alignSelf: 'flex-start', justifyContent: 'center', minHeight: 48, paddingHorizontal: 12, backgroundColor: '#edebf8', borderRadius: 12 },
  buttonText: { color: '#32265b', fontSize: 14, fontWeight: '600' },
  input: { color: '#262143', minHeight: 48, padding: 10, borderWidth: 1, borderColor: '#b0a9c8', borderRadius: 10 },
  faded: { opacity: 0.62 },
});
