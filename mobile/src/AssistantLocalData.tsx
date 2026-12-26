import { LocalOrganizer } from './LocalOrganizer';
import { organizerReminderNative, type AlertChange } from './OrganizerReminderAlert';
import { alertCancellation, matchesAlertRow, validReminderAlert, validTimerReceipt } from './reminderAlertCore';
import type { OrganizerEntry } from './organizerCore';
import type {TimerChange} from './OrganizerTimer';
import { discardBuddyOrganizerDraft } from './buddyOrganizerDraft';
import { MemoryCards } from './MemoryCards';
import { repository } from './assistantLocalRepository';
import { beginMusicChange, hydrateBuddyMusic, changesMusicPreference } from './buddyPreferredMusic';
import * as SecureStore from 'expo-secure-store';
import { useCallback, useEffect, useRef, useState } from 'react';
import { Alert, AppState, Pressable, Share, StyleSheet, Text, View } from 'react-native';
import {
  AssistantLocalDataError, assistantLanguages, assistantResponseStyles,
  formatRedactedActivity, assistantLocalActivityStatuses, type AssistantLocalMutation, type AssistantLocalState, type LocalActivityKind,
  type LocalActivityStatus,
} from './assistantLocalDataCore';

export const recordAssistantLocalActivity = (kind: LocalActivityKind, status: LocalActivityStatus) =>
  repository.record(kind, status);

/** Optional local UI integration only; never attach preferences to a network request. */
export async function loadAssistantLocalPreferences(): Promise<Readonly<AssistantLocalState['preferences']>> {
  try {
    const state = await repository.load();
    if (!state.privacyMode && state.memoryEnabled) return Object.freeze({ ...state.preferences });
  } catch { /* Unavailable or corrupt storage falls back to no preferences. */ }
  return Object.freeze({ language: null, responseStyle: null });
}

/** Explicit Account backup UI only. No activity, prompts, transcripts or credentials. */
export async function previewMemoryBackup(){
  const s=await repository.load();
  if(s.privacyMode||!s.memoryEnabled)throw Error('Enable local memory before using backup.');
  return {...(s.memoryCards??{})};
}
export async function restoreEmptyMemory(cards:NonNullable<AssistantLocalState['memoryCards']>){
  await repository.mutate({kind:'restore_empty_cards',cards});
}
const languageNames = { english: 'English', hindi: 'हिन्दी (Hindi)', hinglish: 'Hinglish' } as const;
const styleNames = { brief: 'Brief', step_by_step: 'Step by step', plain_language: 'Plain language' } as const;
const activityNames: Record<LocalActivityKind, string> = {
  settings_handoff: 'Settings shortcut', phone_inspection: 'Phone inspection', device_lab: 'Device Lab',
  phone_guide: 'Phone Guide', pc_pairing: 'PC pairing', workflow: 'Workflow', voice: 'Voice', chat: 'Chat',
};
const statusNames: Record<LocalActivityStatus, string> = {
  opened: 'Opened', completed: 'Completed', cancelled: 'Cancelled', failed: 'Failed',
};

function Action({ title, checked, disabled = false, onPress }: {
  title: string; checked?: boolean; disabled?: boolean; onPress(): void;
}) {
  return <Pressable accessibilityRole="button" accessibilityState={{ disabled, selected: checked }}
    disabled={disabled} onPress={onPress}
    style={({ pressed }) => [styles.button, checked && styles.selected, (pressed || disabled) && styles.dim]}>
    <Text style={styles.buttonText}>{title}</Text>
  </Pressable>;
}

export function AssistantLocalData({ active, section = 'both', defaultOpen = false, buddyOrganizerRequest }: {
  active: boolean; section?: 'both' | 'activity' | 'settings'; defaultOpen?: boolean; buddyOrganizerRequest?:number;
}) {
  const [open, setOpen] = useState(defaultOpen);
  const [status, setStatus] = useState<LocalActivityStatus | 'all'>('all');
  const [today, setToday] = useState(false);
  const [exportPreview, setExportPreview] = useState<string | null>(null);
  const [sharing, setSharing] = useState(false);
  const sharePending = useRef(false);
  const [state, setState] = useState<AssistantLocalState | null>(null);
  const [busy, setBusy] = useState(false);
  const [error, setError] = useState('');
  const [notice, setNotice] = useState('');
  const epoch = useRef(0);
  const queueing = useRef(false);
  const visible = useRef(active && open);
  visible.current = active && open;

  function isForeground() { return visible.current && AppState.currentState === 'active'; }
  const declinedDraft=useRef<number|undefined>(undefined);
  useEffect(()=>{if(active&&section!=='activity'&&buddyOrganizerRequest!==undefined)setOpen(true);},[active,section,buddyOrganizerRequest]);
  useEffect(()=>{
    if(!active||!open||buddyOrganizerRequest===undefined||declinedDraft.current===buddyOrganizerRequest||!state)return;
    if(state.privacyMode||!state.memoryEnabled){declinedDraft.current=buddyOrganizerRequest;void discardBuddyOrganizerDraft();}
  },[active,open,buddyOrganizerRequest,state]);

  const refresh = useCallback(async () => {
    if (!visible.current || AppState.currentState !== 'active') return;
    const revision = epoch.current;
    try {
      if (!await SecureStore.isAvailableAsync()) throw new AssistantLocalDataError('Encrypted device storage is not available.');
      const next = await repository.load();
      if (revision === epoch.current && visible.current && AppState.currentState === 'active') {
        setState(next);
        setError('');
      }
    } catch (failure) {
      if (revision === epoch.current && visible.current && AppState.currentState === 'active') {
        setState(null);
        setError(failure instanceof AssistantLocalDataError ? failure.message : 'Local data is unavailable.');
      }
    }
  }, []);

  useEffect(() => {
    if (!active || !open) {
      epoch.current++;
      setState(null);
      setExportPreview(null);
      setError('');
      setNotice('');
      return;
    }
    const unsubscribe = repository.subscribe(() => { void refresh(); });
    const appState = AppState.addEventListener('change', (value) => {
      if (value === 'active') void refresh();
      else {
        epoch.current++;
        setState(null);
        setExportPreview(null);
        setNotice('');
      }
    });
    void refresh();
    return () => {
      epoch.current++;
      unsubscribe();
      appState.remove();
    };
  }, [active, open, refresh]);

  async function run(mutation: AssistantLocalMutation | 'erase', success?: string): Promise<boolean> {
    if (!isForeground() || queueing.current || sharePending.current) return false;
    setExportPreview(null);
    const revision = ++epoch.current;
    queueing.current = true;
    setBusy(true);
    setError('');
    setNotice('');
    let music: ReturnType<typeof beginMusicChange> | undefined;
    try {
      if (!await SecureStore.isAvailableAsync()) throw new AssistantLocalDataError('Encrypted device storage is not available.');
      if (!isForeground() || revision !== epoch.current) return false;
      if(changesMusicPreference(mutation)){
        music=beginMusicChange(mutation==='erase'||mutation.kind==='privacy'||mutation.kind==='memory');
        await music.revoke();
        if (!isForeground() || revision !== epoch.current) return false;
      }
      // Revoke pending alert generations before privacy/item mutation. Never leave a stale alert after an erase.
      if (organizerReminderNative) {
        const cancellation=alertCancellation(mutation as Parameters<typeof alertCancellation>[0]);
        if(cancellation==='all') await organizerReminderNative.cancelAll();
        else if(cancellation!==null){
          const before=await repository.load();
          if(typeof mutation==='object'&&'expected' in mutation&&JSON.stringify(before.organizer?.items.find(e=>e.id===cancellation))!==JSON.stringify(mutation.expected))throw new AssistantLocalDataError('This reminder changed. Reopen it.');
          if(!await organizerReminderNative.cancel(String(cancellation),null,null))throw new AssistantLocalDataError('Could not cancel the previous alert.');
        }
      }
      const next = mutation === 'erase' ? await repository.erase() : await repository.mutate(mutation);
      if(music){
        music.end();music=undefined;
        // The canonical write completed. If the settings panel left, the old
        // native lease stays revoked; the next explicit Buddy start may read again.
        if ((next.preferences.musicApp||next.preferences.language||next.preferences.responseStyle) && revision===epoch.current && isForeground())
          await hydrateBuddyMusic(isForeground);
      }
      if (revision === epoch.current && isForeground()) {
        setState(next);
        if (success) setNotice(success);
        return true;
      }
    } catch (failure) {
      if (revision === epoch.current && isForeground()) {
        setError(failure instanceof AssistantLocalDataError ? failure.message : 'Local data could not be changed.');
      }
    } finally {
      music?.end();
      queueing.current = false;
      setBusy(false);
    }
    return false;
  }

  async function changeAlert(entry:OrganizerEntry,action:AlertChange):Promise<boolean>{
    if(!organizerReminderNative||!isForeground()||queueing.current||sharePending.current)return false;
    const generation=++epoch.current;queueing.current=true;setBusy(true);setError('');
    try{
      const state=await repository.load();
      if(!isForeground()||generation!==epoch.current||state.privacyMode||!state.memoryEnabled||!matchesAlertRow(state.organizer?.items.find(e=>e.id===entry.id),entry))return false;
      if(action.kind==='cancel')return await organizerReminderNative.cancel(String(entry.id),action.token,action.stopEpoch);
      const {at,zone,repeat}=action.draft;
      const result=await organizerReminderNative.schedule(String(entry.id),at,zone,repeat,action.token,action.stopEpoch);
      return validReminderAlert(result,entry.id)&&result.at===at&&result.zone===zone&&result.repeat===repeat&&result.handlePresent===true;
    }catch{return false;}
    finally{queueing.current=false;setBusy(false);}
  }

  async function changeTimer(action:TimerChange):Promise<boolean>{
    if(!organizerReminderNative||!isForeground()||queueing.current||sharePending.current)return false;
    const generation=++epoch.current;queueing.current=true;setBusy(true);
    try{const state=await repository.load();if(!isForeground()||generation!==epoch.current||state.privacyMode||!state.memoryEnabled||!state.organizer)return false;
      if(action.kind==='cancel')return await organizerReminderNative.cancel('timer',action.token,action.stopEpoch);
      const result=await organizerReminderNative.scheduleTimer(action.seconds,action.token,action.stopEpoch);
      return validTimerReceipt(result)&&result.handlePresent&&result.remainingMs<=action.seconds*1000;
    }catch{return false;}finally{queueing.current=false;setBusy(false);}
  }

  function confirm(title: string, explanation: string, button: string, operation: AssistantLocalMutation | 'erase', success: string) {
    if (!isForeground() || queueing.current) return;
    const generation=epoch.current;
    Alert.alert(title, explanation, [
      { text: 'Cancel', style: 'cancel' },
      { text: button, style: operation!=='erase'&&operation.kind==='preferences'&&!!operation.patch.musicApp?'default':'destructive', onPress: () => { if(generation===epoch.current&&isForeground())void run(operation, success); } },
    ]);
  }

  async function shareReviewed() {
    if (exportPreview === null || !isForeground() || queueing.current || sharePending.current) return;
    const reviewed = exportPreview, revision = epoch.current;
    sharePending.current = true;
    setSharing(true);
    setError('');
    try {
      const latest = formatRedactedActivity(await repository.load());
      if (!isForeground() || revision !== epoch.current) return;
      if (latest !== reviewed) {
        setExportPreview(null);
        setNotice('Activity changed. Review an updated export before sharing.');
        return;
      }
      setExportPreview(null);
      await Share.share({ title: 'Arrow redacted activity', message: reviewed });
    } catch {
      if (isForeground() && revision === epoch.current) setError('Couldn’t open sharing on this device.');
    } finally {
      sharePending.current = false;
      setSharing(false);
    }
  }

  const heading = section === 'activity' ? 'Local activity' : section === 'settings' ? 'Local memory and privacy' : 'Local memory and activity';
  const day = new Date().toDateString();
  const visibleRows = (state?.activity ?? []).map((entry, index) => ({ entry, index }))
    .filter(({ entry }) => (status === 'all' || status === entry.status) &&
      (!today || new Date(entry.minute * 60_000).toDateString() === day)).reverse();
  return <View style={styles.panel}>
    <Text accessibilityRole="header" style={styles.heading}>{heading}</Text>
    <Text style={styles.body}>Optional preferences, reviewed memory cards, and a short activity list. This panel never sends your cards or captures chats or screenshots. Manually saved chats are separate.</Text>
    <Action title={open ? 'Hide local privacy controls' : 'Open local privacy controls'} onPress={() => setOpen(!open)} />
    {open && <>
      {state && <>
        <Text accessibilityRole="header" style={styles.label}>Privacy mode is {state.privacyMode ? 'on' : 'off'} for this panel</Text>
        <Text style={styles.body}>Privacy mode clears this panel’s saved preferences and activity, then blocks new saves. It does not change chat, prompts, or PC pairing.</Text>
        {state.privacyMode
          ? <Action title="Allow local opt-ins" disabled={busy} onPress={() => { void run({ kind: 'privacy', enabled: false }, 'No storage category has been enabled yet.'); }} />
          : <>
            <Action title="Turn on Privacy mode and clear local data" disabled={busy} onPress={() => confirm(
              'Turn on Privacy mode?', 'Erase preferences, memory cards, local organizer and activity, cancel organizer alerts, and stop collecting data. Chat and pairing are not affected.',
              'Turn on and clear', { kind: 'privacy', enabled: true }, 'Privacy mode is on. Local preferences and activity were cleared.',
            )} />
            {section !== 'activity' && <>
            <Text accessibilityRole="header" style={styles.label}>Preferred language and response style</Text>
            <Text style={styles.body}>Save only from these fixed choices. Preferences stay on this phone. Buddy uses language and response style for local navigation recaps, not to change the microphone.</Text>
            <Action disabled={busy} title={state.memoryEnabled ? 'Turn off memory and erase preferences and cards' : 'Enable saved preferences'} onPress={() => {
              if (state.memoryEnabled) confirm('Turn off memory?', 'This erases saved preferences, memory cards and the local organizer and cancels its alerts.', 'Turn off and clear',
                { kind: 'memory', enabled: false }, 'Saved preferences were cleared.');
              else void run({ kind: 'memory', enabled: true });
            }} />
            {state.memoryEnabled && <>
              <MemoryCards state={state} busy={busy} commit={run} />
              <LocalOrganizer state={state} busy={busy} commit={run} changeAlert={changeAlert} changeTimer={changeTimer} buddyOrganizerRequest={buddyOrganizerRequest} />
              <Text style={styles.body}>Preferred language: {state.preferences.language ? languageNames[state.preferences.language] : 'Not saved'}</Text>
              <View style={styles.row}>
                {assistantLanguages.map((value) => <Action key={value} title={`Save ${languageNames[value]}`}
                  disabled={busy} checked={state.preferences.language === value}
                  onPress={() => { void run({ kind: 'preferences', patch: { language: value } }, 'Language preference saved on this device.'); }} />)}
              </View>
              <Text style={styles.body}>Preferred response style: {state.preferences.responseStyle ? styleNames[state.preferences.responseStyle] : 'Not saved'}</Text>
              <View style={styles.row}>
                {assistantResponseStyles.map((value) => <Action key={value} title={`Save ${styleNames[value]}`}
                  disabled={busy} checked={state.preferences.responseStyle === value}
                  onPress={() => { void run({ kind: 'preferences', patch: { responseStyle: value } }, 'Response style saved on this device.'); }} />)}
              </View>
              <Text style={styles.label}>Music search with Buddy</Text>
              <Text style={styles.body}>Optional. Say “Find a song called …” or “Open my music app”. Buddy shows the exact app for review. No app contents are saved. Removing this choice cancels pending uses.</Text>
              {(['youtube','spotify'] as const).map(app=><Action key={app} title={'Use '+(app==='youtube'?'YouTube':'Spotify')+' for music requests'} disabled={busy}
                checked={state.preferences.musicApp===app} onPress={()=>confirm('Remember music application?', 'Save this choice on this phone for reviewed Buddy requests.', 'Save preference',
                  {kind:'preferences',patch:{musicApp:app}},'Music application saved on this phone.')}/>)}
              {state.preferences.musicApp&&<Action title="Delete music application preference" disabled={busy} onPress={()=>void run({kind:'preferences',patch:{musicApp:null}},'Music application forgotten.')}/>}
              {state.preferences.language !== null && <Action title="Delete language preference" disabled={busy}
                onPress={() => { void run({ kind: 'preferences', patch: { language: null } }, 'Language preference deleted.'); }} />}
              {state.preferences.responseStyle !== null && <Action title="Delete response style" disabled={busy}
                onPress={() => { void run({ kind: 'preferences', patch: { responseStyle: null } }, 'Response style deleted.'); }} />}
            </>}
            </>}
            {section !== 'settings' && <>
            <Text accessibilityRole="header" style={styles.label}>Local activity</Text>
            <Text style={styles.body}>When enabled, this shows up to 12 events from the last seven days. Entries include only activity category, result, and time rounded to the minute.</Text>
            <Action disabled={busy} title={state.activityEnabled ? 'Turn off and clear activity' : 'Enable local activity'} onPress={() => {
              if (state.activityEnabled) confirm('Turn off local activity?', 'This clears the activity entries on this phone.', 'Turn off and clear',
                { kind: 'activity', enabled: false }, 'Local activity was cleared.');
              else void run({ kind: 'activity', enabled: true });
            }} />
            {state.activityEnabled && (state.activity.length
              ? <>
                  <View style={styles.row}>
                    <Action title="All results" disabled={busy} checked={status === 'all'} onPress={() => setStatus('all')} />
                    {assistantLocalActivityStatuses.map((value) => <Action key={value} title={statusNames[value]}
                      disabled={busy} checked={status === value} onPress={() => setStatus(value)} />)}
                    <Action title="Today only" disabled={busy} checked={today} onPress={() => setToday(!today)} />
                  </View>
                  {!visibleRows.length && <Text style={styles.body}>No activity matches those filters.</Text>}
                  {visibleRows.map(({ entry, index }) => <View key={index} style={styles.activityRow}>
                    <Text style={styles.body}>{activityNames[entry.kind]} · {statusNames[entry.status]} · {new Date(entry.minute * 60_000).toLocaleString()}</Text>
                    <Action title="Delete entry" disabled={busy} onPress={() => confirm(
                      'Delete activity entry?', 'This removes the selected row from this phone.',
                      'Delete entry', { kind: 'delete_activity', index, expected: entry }, 'Activity entry deleted.',
                    )} />
                  </View>)}
                  <Action title="Review redacted export" disabled={busy || sharing} onPress={() => {
                    if (isForeground()) setExportPreview(formatRedactedActivity(state));
                  }} />
                  {exportPreview !== null && <View style={styles.activityRow}>
                    <Text accessibilityRole="header" style={styles.label}>Exactly what the share sheet will receive</Text>
                    <Text style={styles.body}>All currently saved entries, regardless of filters. No chat text, apps, recipient data, or exact times.</Text>
                    <Text selectable style={styles.body}>{exportPreview}</Text>
                    <View style={styles.row}>
                      <Action title="Open share sheet" disabled={busy || sharing} onPress={() => { void shareReviewed(); }} />
                      <Action title="Cancel export" disabled={sharing} onPress={() => setExportPreview(null)} />
                    </View>
                  </View>}
                  <Action title="Clear activity entries" disabled={busy} onPress={() => confirm(
                    'Clear activity entries?', 'Future activity can still be added while this setting is on.',
                    'Clear entries', { kind: 'clear_activity' }, 'Activity entries cleared.',
                  )} />
                </>
              : <Text style={styles.body}>No recent local activity recorded.</Text>)}
            </>}
          </>}
      </>}
      {!state && !error && <Text accessibilityLiveRegion="polite" style={styles.body}>Loading privacy controls…</Text>}
      {!!error && <>
        <Text accessibilityLiveRegion="polite" style={styles.error}>{error}</Text>
        <Action title="Retry loading privacy controls" disabled={busy} onPress={() => { void refresh(); }} />
      </>}
      {!!notice && <Text accessibilityLiveRegion="polite" style={styles.body}>{notice}</Text>}
      <Action title="Erase all data in this panel" disabled={busy} onPress={() => confirm(
        'Erase local memory and activity?', 'This removes this panel’s data and resets its privacy settings. Chat, prompts, and PC pairing stay unchanged.',
        'Erase and reset', 'erase', 'Local memory and activity were erased; Privacy mode is on.',
      )} />
    </>}
  </View>;
}

const styles = StyleSheet.create({
  panel: { borderRadius: 20, borderColor: '#dcdbe5', borderWidth: 1, backgroundColor: '#fff', padding: 16, gap: 9 },
  heading: { color: '#171928', fontSize: 19, fontWeight: '800' },
  label: { color: '#171928', fontSize: 15, fontWeight: '700', marginTop: 4 },
  body: { color: '#56596b', fontSize: 14, lineHeight: 20 },
  error: { color: '#9e382d', fontSize: 14, lineHeight: 20 },
  button: { minHeight: 44, paddingHorizontal: 11, paddingVertical: 10, backgroundColor: '#ece8fd', borderRadius: 10 },
  selected: { borderWidth: 2, borderColor: '#5141c9' },
  buttonText: { color: '#242342', fontWeight: '700', fontSize: 14 },
  row: { flexDirection: 'row', flexWrap: 'wrap', gap: 8 },
  dim: { opacity: 0.55 },
  activityRow: { borderColor: '#dcdbe5', borderWidth: 1, padding: 8, gap: 5, borderRadius: 10 },
});
