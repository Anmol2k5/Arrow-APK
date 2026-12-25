import { requireOptionalNativeModule } from 'expo';
import { getRecordingPermissionsAsync } from 'expo-audio';
import { assistantPermissions } from './assistantControlStatus';
import { useEffect, useRef, useState } from 'react';
import { AppState, Platform, Pressable, StyleSheet, Text, View } from 'react-native';
import { attachNativeAssistantStop, stopCurrentIslandActivity } from './ActivityIsland';
import { useArrowTheme } from './arrowTheme';

type WakeStatus = Readonly<{ available: boolean; state: string }>;
type AssistantNative = {
  systemShortcutStatus?: () => Promise<unknown>;
  agentStatus?: () => Promise<{available:boolean;connected:boolean;running:boolean}>;
  assistantWakeStatus?: () => Promise<WakeStatus>;
  manageBuddyShortcuts?: () => Promise<boolean>;
  openAssistantWakeSettings?: () => Promise<boolean>;
  stopAssistantParticipants?: () => Promise<boolean>;
  addListener?: (event: 'onAssistantEmergencyStop', listener: (value: { epoch: number }) => void)
    => { remove: () => void };
};

const native = Platform.OS === 'android'
  ? requireOptionalNativeModule<AssistantNative>('ArrowPhoneGuide') : null;
const labels: Readonly<Record<string, string>> = {
  off: 'Wake word is off.',
  listening: 'Listening locally for Hey Arrow.',
  starting: 'Starting the local microphone.',
  command: 'Buddy is handling a voice command. Tap Buddy to cancel.',
  interrupted: 'Android interrupted the microphone. Wake detection is temporarily unavailable.',
  paused: 'Wake listening is paused.',
  detected: 'Wake phrase detected. Open Voice to continue.',
  error: 'Wake listening stopped. Check permissions and microphone availability.',
};

export function subscribeToAssistantStop() {
  const detach=native?.stopAssistantParticipants?attachNativeAssistantStop(()=>native.stopAssistantParticipants!()):undefined;
  try {
    const subscription = native?.addListener?.('onAssistantEmergencyStop', stopCurrentIslandActivity);
    return () => { subscription?.remove(); detach?.(); };
  } catch { return detach; }
}

export function usePhoneAgentAvailable(active: boolean):boolean {
  const [available,setAvailable]=useState(false);
  useEffect(()=>{
    if(!active)return;
    let live=true;
    void native?.agentStatus?.().then(value=>{if(live) setAvailable(value?.available===true);},()=>{if(live)setAvailable(false);});
    return ()=>{live=false;};
  },[active]);
  return active&&available;
}

export function AssistantControls({ active, onPhoneAgent, onVoice }: {
  active: boolean; onPhoneAgent?:()=>void; onVoice?:()=>void;
}) {
  const { colors } = useArrowTheme();
  const [wake, setWake] = useState<WakeStatus>();
  const [access,setAccess]=useState<ReturnType<typeof assistantPermissions>>();
  const hasAgent=usePhoneAgentAvailable(active);
  const [note, setNote] = useState('');
  const epoch = useRef(0);
  const pending = useRef(false);
  useEffect(() => {
    if (!active) return;
    const id = ++epoch.current;
    let sequence=0;
    const refresh = async () => {
      if (AppState.currentState !== 'active') return;
      const request=++sequence;
      const [nextWake,microphone,overlay,agent]=await Promise.allSettled([
        native?.assistantWakeStatus?.(),getRecordingPermissionsAsync(),native?.systemShortcutStatus?.(),native?.agentStatus?.(),
      ]);
      if(epoch.current!==id || request!==sequence||AppState.currentState!=='active')return;
      const settled=<T,>(r:PromiseSettledResult<T>)=>r.status==='fulfilled'?r.value:undefined;
      setWake(settled(nextWake));setAccess(assistantPermissions({microphone:settled(microphone),overlay:settled(overlay),agent:settled(agent)}));
    };
    refresh();
    const state = AppState.addEventListener('change', next => { if (next === 'active') refresh(); });
    const timer = setInterval(()=>{void refresh();}, 2_000);
    return () => { ++epoch.current; state.remove(); clearInterval(timer); };
  }, [active]);

  async function act(kind: 'stop' | 'setup') {
    if (!active || AppState.currentState !== 'active' || (kind === 'setup' && pending.current)) return;
    if (kind === 'setup') pending.current = true;
    const id = epoch.current;
    let text = '';
    try {
      if (kind === 'stop') {
        stopCurrentIslandActivity();
        text = native?.stopAssistantParticipants
          ? (await native.stopAssistantParticipants() ? 'Assistant stop requested.' : 'Could not stop the Android assistant here.')
          : 'In-app assistant stop requested.';
      } else if (!await native?.openAssistantWakeSettings?.()) {
        text = 'Wake word setup is unavailable.';
      }
    } catch {
      text = kind === 'stop' ? 'Check the assistant notification if it is still active.' : 'Could not open wake word setup.';
    } finally {
      if (kind === 'setup') pending.current = false;
      if (epoch.current === id) setNote(text);
    }
  }

  if (!active) return null;
  const btn = (text: string, kind: 'stop' | 'setup') =>
    <Pressable accessibilityRole="button" testID={kind === 'stop' ? 'arrow-assistant-stop' : 'arrow-wake-setup'}
      style={[styles.button, { backgroundColor: colors.soft }]} onPress={() => { void act(kind); }}>
      <Text style={{ color: colors.text, fontWeight: '700' }}>{text}</Text>
    </Pressable>;

  return <View style={[styles.panel, { borderColor: colors.border, backgroundColor: colors.paper }]}>
    <Text accessibilityRole="header" style={[styles.heading, { color: colors.text }]}>Assistant controls</Text>
    <Text style={{ color: colors.muted }}>Stop active voice, wake listening, and Phone Agent sessions.</Text>
    {!!access&&<View accessibilityLabel="Assistant access status">
      {access.map(row=><Text key={row.label} style={{color:colors.text}}>{row.label} · {row.state}</Text>)}
    </View>}
    <Text accessibilityRole="header" style={{color:colors.text,fontWeight:'700'}}>What the assistant can use</Text>
    <Text style={{color:colors.muted}}>Guide suggests an action. Assist waits for your approval before acting. Each reviewed task is limited to one app you pick on this device. Passwords, purchases, and other protected actions stay outside the agent.</Text>
    <Text style={{color:colors.muted}}>Screen content stays local. A separate voice or task review names the provider before sending any text. Manage opt-in history in Privacy below.</Text>
    <View style={styles.row}>
      {hasAgent&&onPhoneAgent&&<Pressable accessibilityRole="button" style={[styles.button,{backgroundColor:colors.soft}]} onPress={onPhoneAgent}><Text style={{color:colors.text,fontWeight:'700'}}>Review Phone Agent settings</Text></Pressable>}
      {onVoice&&Platform.OS==='android'&&Number(Platform.Version)>=33&&<Pressable accessibilityRole="button" style={[styles.button,{backgroundColor:colors.soft}]} onPress={onVoice}><Text style={{color:colors.text,fontWeight:'700'}}>Open voice controls</Text></Pressable>}
    </View>
    {wake?.available && <>
      <Text style={{ color: colors.muted }}>Optional Hey Arrow listening uses a local enrolled voice sample. Android shows a notification while the microphone is active.</Text>
      <Text accessibilityLiveRegion="polite" style={{ color: colors.text }}>
        {Object.prototype.hasOwnProperty.call(labels, wake.state) ? labels[wake.state] : 'Wake word status is unavailable.'}
      </Text>
    </>}
    {!!note && <Text testID="arrow-stop-feedback" accessibilityLiveRegion="polite" style={{ color: colors.text }}>{note}</Text>}
    <View style={styles.row}>
      {wake?.available && native?.manageBuddyShortcuts && <Pressable accessibilityRole="button" style={[styles.button,{backgroundColor:colors.soft}]}
        onPress={()=>void native.manageBuddyShortcuts?.().then(ok=>{if(!ok)setNote('Open Arrow to manage shortcuts.');},()=>setNote('Shortcuts are unavailable.'))}>
        <Text style={{color:colors.text,fontWeight:'700'}}>Saved Buddy voice shortcuts</Text>
      </Pressable>}
      {wake?.available && btn('Set up Hey Arrow', 'setup')}
      {btn('Emergency Stop', 'stop')}
    </View>
  </View>;
}

const styles = StyleSheet.create({
  panel: { borderWidth: 1, borderRadius: 18, padding: 14, gap: 8 },
  heading: { fontSize: 18, fontWeight: '700' },
  row: { flexDirection: 'row', flexWrap: 'wrap', gap: 8 },
  button: { minHeight: 48, paddingHorizontal: 12, borderRadius: 12, justifyContent: 'center' },
});
