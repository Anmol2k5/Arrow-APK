import { PhoneAgentPanel } from './PhoneAgentPanel';
import { AgentMedia } from './AgentMedia';
import * as SecureStore from 'expo-secure-store';
import { useEffect, useRef, useState } from 'react';
import { AppState, Pressable, StyleSheet, Text, TextInput, View } from 'react-native';
import { useArrowTheme } from './arrowTheme';
import { PhoneCommands } from './PhoneCommands';
import { ReviewedTextShare } from './ReviewedTextShare';
import { PhoneWorkflowPanel } from './PhoneWorkflowPanel';
import { ARCHIVE_KEY, decodeArchive } from './conversationArchiveCore';
import { loadSkills, SKILL_STORE_KEY } from './promptSkillsCore';
import { favoritePreviews, HOME_DRAFT_LIMIT, homeDraft, recentTitles } from './homeWorkspaceCore';

type Props = {
  control?:boolean; locate?:(y:number)=>void; agent?:boolean; locateAgent?:(y:number)=>void;
  active: boolean; onDraft(value: string): void; onChat(): void; onTasks(): void; onSkills(): void;
};
const skills = { getItem: () => SecureStore.getItemAsync(SKILL_STORE_KEY) };
type Shelf = { favorites: { id: number; title: string }[]; recent: { id: number; title: string }[] };
type State = { kind: 'closed' | 'loading' | 'failed' } | { kind: 'ready'; shelf: Shelf };

function Control({ label, primary, disabled, onPress }: {
  label: string; primary?: boolean; disabled?: boolean; onPress(): void;
}) {
  const { colors } = useArrowTheme();
  return <Pressable accessibilityRole="button" accessibilityState={{ disabled: !!disabled }} disabled={disabled}
    onPress={onPress} style={({ pressed }) => [s.button, { backgroundColor: primary ? colors.accent : colors.soft,
      opacity: disabled || pressed ? 0.65 : 1 }]}>
    <Text style={[s.buttonText, { color: primary ? colors.onAccent : colors.navy }]}>{label}</Text>
  </Pressable>;
}

/** Local composer. Neither tapping a template nor a launcher shortcut sends, records, or starts a task. */
export function HomeWorkspace(props: Props) {
  return <><HomeDrafts {...props} /><View onLayout={e=>props.locate?.(e.nativeEvent.layout.y)}><PhoneCommands requested={props.control} active={props.active} /></View><ReviewedTextShare active={props.active} /><View onLayout={e=>props.locateAgent?.(e.nativeEvent.layout.y)}><PhoneAgentPanel active={props.active} requested={props.agent} /></View><AgentMedia active={props.active} /><PhoneWorkflowPanel active={props.active} /></>;
}

function HomeDrafts({ active, onDraft, onChat, onSkills, onTasks }: Props) {
  const { colors } = useArrowTheme();
  const [draft, setDraft] = useState('');
  const [state, setState] = useState<State>({ kind: 'closed' });
  const [notice, setNotice] = useState('');
  const epoch = useRef(0);
  const visible = useRef(active);
  visible.current = active;
  const live = (marker: number) => visible.current && marker === epoch.current && AppState.currentState === 'active';
  function hide() { ++epoch.current; setState({ kind: 'closed' }); setNotice(''); }
  useEffect(() => {
    if (!active) { hide(); setDraft(''); }
    return () => { ++epoch.current; };
  }, [active]);
  async function reveal() {
    const marker = ++epoch.current;
    if (!live(marker)) return;
    setState({ kind: 'loading' }); setNotice('');
    try {
      const [shelf, archive] = await Promise.all([loadSkills(skills), SecureStore.getItemAsync(ARCHIVE_KEY)]);
      if (!live(marker)) return;
      setState({ kind: 'ready', shelf: {
        favorites: favoritePreviews(shelf.skills), recent: recentTitles(decodeArchive(archive).conversations),
      } });
    } catch { if (live(marker)) setState({ kind: 'failed' }); }
  }
  async function reviewFavorite(id: number, title: string) {
    const marker = ++epoch.current;
    if (!live(marker)) return;
    try {
      // Re-read after the explicit tap; don't use a prompt that was subsequently deleted/unfavorited.
      const shelf = await loadSkills(skills);
      if (!live(marker)) return;
      const row = shelf.skills.find(s => s.id === id && s.title === title && s.favorite === true);
      if (!row) { hide(); setNotice('That favorite changed. Show saved items again.'); return; }
      // Populate Home instead of clobbering an existing unsent draft. A second explicit step opens Chat.
      if (draft.trim()) { setNotice('Clear or review your current draft before using a favorite.'); return; }
      setDraft(row.prompt); setNotice('Favorite added to your draft. Review it before sending.');
    } catch { if (live(marker)) setNotice('Could not load that favorite from this device.'); }
  }
  if (!active) return null;
  const body = [s.body, { color: colors.muted }];
  return <View style={[s.workspace, { backgroundColor: colors.paper, borderColor: colors.border }]}>
    <Text accessibilityRole="header" style={[s.heading, { color: colors.text }]}>Start here</Text>
    <Text style={body}>Draft a question here, then review it in Chat. Nothing is sent from Home.</Text>
    <TextInput accessibilityLabel="Question draft on Home" value={draft} onChangeText={(v) => { ++epoch.current; setDraft(v); setNotice(''); if (state.kind === 'loading') setState({ kind: 'closed' }); }}
      placeholder="What would you like to work on?" placeholderTextColor={colors.muted} multiline
      maxLength={HOME_DRAFT_LIMIT} style={[s.input, { color: colors.text, borderColor: colors.border, backgroundColor: colors.surface }]} />
    <View style={s.row}>
      <Control label="Review in Chat" primary disabled={!homeDraft(draft)} onPress={() => {
        const value = homeDraft(draft); if (live(epoch.current) && value) onDraft(value);
      }} />
      <Control label="Plan a task" onPress={() => { if (live(epoch.current)) onTasks(); }} />
    </View>
    <View style={[s.divider, { borderTopColor: colors.border }]}>
      <Text accessibilityRole="header" style={[s.section, { color: colors.text }]}>Your saved workspace</Text>
      <Text style={body}>Favorite prompts and saved chat titles stay hidden until you open this section.</Text>
      <Control label={state.kind === 'closed' || state.kind === 'failed' ? 'Show saved items' : 'Hide saved items'}
        onPress={state.kind === 'closed' || state.kind === 'failed' ? reveal : hide} />
      {state.kind === 'loading' && <Text accessibilityLiveRegion="polite" style={body}>Reading this device…</Text>}
      {state.kind === 'failed' && <Text accessibilityLiveRegion="polite" style={body}>Saved items could not be read. You can still start a chat.</Text>}
      {state.kind === 'ready' && <>
        <Text style={[s.section, { color: colors.text }]}>Favorite prompts</Text>
        {state.shelf.favorites.length === 0 && <Text style={body}>No favorites yet. Mark a prompt as a favorite in Skills.</Text>}
        {state.shelf.favorites.map(r => <Control key={r.id} label={'Use favorite: ' + r.title}
          onPress={() => { void reviewFavorite(r.id, r.title); }} />)}
        <Control label="Manage skills" onPress={onSkills} />
        <Text style={[s.section, { color: colors.text }]}>Recently saved conversations</Text>
        {state.shelf.recent.length === 0 ? <Text style={body}>No conversations have been explicitly saved.</Text> :
          state.shelf.recent.map(r => <Text key={r.id} style={[s.body, { color: colors.text }]}>{r.title}</Text>)}
        {state.shelf.recent.length > 0 && <Control label="Open Chat to review saved conversations" onPress={onChat} />}
      </>}
      {!!notice && <Text accessibilityLiveRegion="polite" style={body}>{notice}</Text>}
    </View>
  </View>;
}
const s = StyleSheet.create({
  workspace: { padding: 18, gap: 12, borderRadius: 22, borderWidth: 1 },
  heading: { fontWeight: '800', fontSize: 22 }, section: { fontWeight: '700', fontSize: 16 },
  input: { minHeight: 72, maxHeight: 176, borderWidth: 1, borderRadius: 12, padding: 12, textAlignVertical: 'top', fontSize: 16 },
  body: { fontSize: 15, lineHeight: 22 }, row: { flexDirection: 'row', flexWrap: 'wrap', gap: 8 },
  divider: { gap: 9, paddingTop: 12, borderTopWidth: StyleSheet.hairlineWidth },
  button: { minHeight: 48, justifyContent: 'center', alignItems: 'center', paddingVertical: 9, paddingHorizontal: 12, borderRadius: 12 },
  buttonText: { fontSize: 15, fontWeight: '700', textAlign: 'center' },
});
