import * as SecureStore from 'expo-secure-store';
import { useEffect, useRef, useState } from 'react';
import { Alert, AppState, Platform, Pressable, ScrollView, Share, StyleSheet, Text, TextInput, View } from 'react-native';

import { suggestArchiveExcerpt } from './conversationArchiveCore';
import type { AssistantMessage } from './assistantTransport';
import {
  ARCHIVE_KEY, ArchiveError, createArchiveStore, MAX_ARCHIVE, MAX_ARCHIVE_SUMMARY, MAX_ARCHIVE_TITLE, prepareConversationExport, searchArchive,
  type ArchiveRow, type ConversationArchive as ArchiveState,
} from './conversationArchiveCore';

const store = createArchiveStore({
  get: () => SecureStore.getItemAsync(ARCHIVE_KEY),
  put: (raw) => SecureStore.setItemAsync(ARCHIVE_KEY, raw, { keychainAccessible: SecureStore.WHEN_UNLOCKED_THIS_DEVICE_ONLY }),
  remove: () => SecureStore.deleteItemAsync(ARCHIVE_KEY),
});
type ExportPreview = { id: number; text: string; generation: number };
type Editor = { kind: 'save'; title: string; messages: AssistantMessage[] } | { kind: 'rename'; id: number; title: string } | { kind: 'summary'; id: number; text: string };
type Props = {
  active: boolean;
  canSave: boolean;
  canLoad: boolean;
  snapshot(): AssistantMessage[];
  hasActiveCredential(text: string): boolean;
  onLoad(row: ArchiveRow): boolean;
};

function Button({ title, disabled = false, onPress }: {
  title: string; disabled?: boolean; onPress(): void;
}) {
  return <Pressable accessibilityRole="button" accessibilityState={{ disabled }} disabled={disabled} onPress={onPress}
    style={({ pressed }) => [styles.button, (pressed || disabled) && styles.dim]}><Text style={styles.buttonText}>{title}</Text></Pressable>;
}
const toMessage = (error: unknown) => error instanceof ArchiveError ? error.message : 'Couldn’t access saved conversations on this device.';

export function ConversationArchive({ active, canSave, canLoad, snapshot, hasActiveCredential, onLoad }: Props) {
  const [opened, setOpened] = useState(false);
  const [data, setData] = useState<ArchiveState | null>(null);
  const [editor, setEditor] = useState<Editor | null>(null);
  const [preview, setPreview] = useState<number | null>(null);
  const [exportPreview, setExportPreview] = useState<ExportPreview | null>(null);
  const pendingExport = useRef<ExportPreview | null>(null);
  const [query, setQuery] = useState('');
  const [error, setError] = useState('');
  const [busy, setBusy] = useState(false);
  const current = useRef({ active, opened, canLoad });
  current.current = { active, opened, canLoad };
  const pending = useRef(false);
  const generation = useRef(0);

  function clearExport() {
    pendingExport.current = null;
    setExportPreview(null);
  }

  function hide() {
    clearExport();
    generation.current++;
    current.current.opened = false;
    setOpened(false);
    setData(null);
    setEditor(null);
    setPreview(null);
    setQuery('');
    setError('');
  }
  useEffect(() => {
    const listener = AppState.addEventListener('change', (state) => { if (state !== 'active') hide(); });
    return () => { listener.remove(); generation.current++; };
  }, []);
  useEffect(() => { if (!active) hide(); }, [active]);
  const foreground = () => current.current.active && current.current.opened && AppState.currentState === 'active';

  async function run(operation: () => Promise<ArchiveState>, success?: () => void) {
    if (!foreground() || pending.current) return;
    clearExport();
    const marker = generation.current;
    pending.current = true;
    setBusy(true);
    setError('');
    try {
      if (!await SecureStore.isAvailableAsync()) throw new ArchiveError('Device-backed storage is unavailable.');
      if (!foreground() || generation.current !== marker) return;
      const next = await operation();
      if (foreground() && generation.current === marker) { setData(next); success?.(); }
    } catch (failure) {
      if (foreground() && generation.current === marker) setError(toMessage(failure));
    } finally {
      pending.current = false;
      if (foreground() && generation.current === marker) setBusy(false);
    }
  }
  function show() {
    if (!current.current.active || AppState.currentState !== 'active') return;
    current.current.opened = true;
    setOpened(true);
    setBusy(false);
    void run(store.load);
  }
  function saveSnapshot() {
    if (!foreground() || !canSave || pending.current) return;
    try {
      const messages = snapshot();
      setPreview(null);
      setEditor({ kind: 'save', title: '', messages });
      setError('');
    } catch (failure) { setError(toMessage(failure)); }
  }
  function saveEditor() {
    if (!editor) return;
    if (hasActiveCredential(editor.kind === 'summary' ? editor.text : editor.title)) {
      setError('Remove the active relay credential before saving.');
      return;
    }
    const op = editor.kind === 'summary' ? { kind: 'summary' as const, id: editor.id, text: editor.text } : editor.kind === 'rename' ? { kind: 'rename' as const, id: editor.id, title: editor.title }
      : { kind: 'save' as const, title: editor.title, messages: editor.messages, now: Date.now() };
    void run(() => store.change(op), () => setEditor(null));
  }
  function remove(row?: ArchiveRow) {
    if (!foreground() || pending.current) return;
    const marker = generation.current;
    Alert.alert(row ? 'Delete saved conversation?' : 'Delete all saved conversations?',
      'This removes the selected local history. It won’t delete the open chat or remove past messages from a relay.',
      [{ text: 'Keep', style: 'cancel' }, { text: 'Delete', style: 'destructive', onPress: () => {
        if (generation.current !== marker) return;
        void run(row ? () => store.change({ kind: 'delete', id: row.id }) : store.erase, () => {
          setEditor(null);
          setPreview(null);
        });
      } }]);
  }

  function reviewExport(row: ArchiveRow) {
    if (!foreground() || pending.current || preview !== row.id) return;
    setError('');
    try {
      const ticket = { id: row.id, text: prepareConversationExport(row, hasActiveCredential), generation: generation.current };
      pendingExport.current = ticket;
      setExportPreview(ticket);
    } catch (failure) {
      clearExport();
      setError(toMessage(failure));
    }
  }

  function shareExport(row: ArchiveRow, ticket: ExportPreview) {
    if (!foreground() || pending.current || pendingExport.current !== ticket ||
      ticket.generation !== generation.current || preview !== ticket.id || row.id !== ticket.id) return;
    clearExport(); // One tap can open at most one OS chooser.
    try {
      if (prepareConversationExport(row, hasActiveCredential) !== ticket.text) {
        setError('Saved messages changed. Review the export again.');
        return;
      }
      void Share.share({ message: ticket.text }).catch(() => {
        if (foreground() && generation.current === ticket.generation) setError('Couldn’t open the Android share menu.');
      });
    } catch (failure) { setError(toMessage(failure)); }
  }

  if (Platform.OS !== 'android') return null;
  const results = data ? searchArchive(data, query) : [];
  const selected = data?.conversations.find((row) => row.id === preview);
  return <View style={styles.panel}>
    <Text accessibilityRole="header" style={styles.heading}>Saved conversations</Text>
    <Text style={styles.body}>Chat is private by default. Only snapshots you explicitly save stay encrypted on this phone. Nothing syncs. Sharing opens Android only after you review the export.</Text>
    <Button title={opened ? 'Hide saved conversations' : 'Open saved conversations'} onPress={opened ? hide : show} />
    {opened && <>
      {busy && <Text accessibilityLiveRegion="polite" style={styles.body}>Updating saved conversations…</Text>}
      {error !== '' && <Text accessibilityLiveRegion="polite" style={styles.error}>{error}</Text>}
      {!data && !busy && <Button title="Reload saved conversations" onPress={() => void run(store.load)} />}
      {data && <>
        <View style={styles.row}>
          <Button title="Save current chat…" disabled={!canSave || busy || data.conversations.length >= MAX_ARCHIVE} onPress={saveSnapshot} />
          <Text style={styles.body}>{data.conversations.length}/{MAX_ARCHIVE} saved</Text>
        </View>
        {data.conversations.length > 0 && <TextInput style={styles.input} value={query} onChangeText={setQuery} maxLength={120}
          accessibilityLabel="Search saved conversations" placeholder="Search titles, summaries, and messages" placeholderTextColor="#56596b" />}
        {!results.length && <Text style={styles.body}>{query.trim() ? 'No saved conversations match.' : 'No snapshots shown.'}</Text>}
        {results.map((row) => (
          <View key={row.id} style={styles.card}>
            <Text style={styles.label}>{row.pinned ? 'Pinned · ' : ''}{row.title}</Text>
            <Text style={styles.body}>{row.messages.length} messages · {new Date(row.savedAt).toLocaleDateString()}</Text>
            <View style={styles.row}>
              <Button title={preview === row.id ? 'Close preview' : 'Preview conversation'} disabled={busy}
                onPress={() => { clearExport(); setEditor(null); setPreview(preview === row.id ? null : row.id); }} />
              <Button title="Rename" disabled={busy} onPress={() => { clearExport(); setPreview(null); setEditor({ kind: 'rename', id: row.id, title: row.title }); }} />
              <Button title={row.pinned ? 'Unpin' : 'Pin'} disabled={busy}
                onPress={() => void run(() => store.change({ kind: 'pin', id: row.id, pinned: !row.pinned }))} />
              <Button title="Delete" disabled={busy} onPress={() => remove(row)} />
            </View>
          </View>
        ))}
      </>}
      {editor?.kind === 'summary' && <View style={styles.card}>
        <Text style={styles.label}>Local summary</Text>
        <Text style={styles.body}>Write or update your own summary. It stays in saved conversations and never becomes chat or relay context. Save a blank summary to remove it.</Text>
        <TextInput value={editor.text} editable={!busy} multiline maxLength={MAX_ARCHIVE_SUMMARY}
          onChangeText={(text) => setEditor((previous) => previous?.kind === 'summary' ? { ...previous, text } : previous)}
          style={[styles.input, styles.summaryInput]} accessibilityLabel="Local conversation summary"
          placeholder="What should you remember about this conversation?" placeholderTextColor="#56596b" />
        <Button title="Suggest a local excerpt from the latest exchange" disabled={busy} onPress={()=>{
          if(!foreground()||editor.kind!=='summary')return;
          const row=data?.conversations.find(r=>r.id===editor.id);
          if(!row)return;
          const marker=generation.current;
          const suggest=()=>{if(!foreground()||generation.current!==marker)return;
            try{const text=suggestArchiveExcerpt(row);
              if(hasActiveCredential(text))throw new ArchiveError('Remove the active credential before saving.');
              setEditor(current=>current?.kind==='summary'&&current.id===editor.id&&current.text===editor.text?{...current,text}:current);}
            catch(failure){setError(toMessage(failure));}};
          if(editor.text.trim())Alert.alert('Replace unsaved summary draft?', 'The excerpt copies part of the last exchange. Your saved summary stays unchanged until you tap Save.',
            [{text:'Keep',style:'cancel'},{text:'Use excerpt',onPress:suggest}]);
          else suggest();
        }} />
        <View style={styles.row}>
          <Button title={editor.text.trim() ? 'Save summary on this phone' : 'Remove summary'} disabled={busy} onPress={saveEditor} />
          <Button title="Cancel" disabled={busy} onPress={() => setEditor(null)} />
        </View>
      </View>}
      {editor && editor.kind !== 'summary' && <View style={styles.card}>
        {editor.kind === 'save' && <Text style={styles.body}>Save {editor.messages.length} complete messages, not your draft or partial replies. Don’t save private or sensitive text you don’t want to keep.</Text>}
        <TextInput value={editor.title} editable={!busy} maxLength={MAX_ARCHIVE_TITLE}
          onChangeText={(title) => setEditor((previous) => previous && previous.kind !== 'summary' ? { ...previous, title } : previous)}
          style={styles.input} accessibilityLabel="Conversation title" placeholder="Conversation title" placeholderTextColor="#56596b" />
        <View style={styles.row}>
          <Button title={editor.kind === 'save' ? 'Save snapshot on this phone' : 'Save new title'} disabled={!editor.title.trim() || busy} onPress={saveEditor} />
          <Button title="Cancel" disabled={busy} onPress={() => setEditor(null)} />
        </View>
      </View>}
      {selected && <View style={styles.card}>
        <Text style={styles.label}>{selected.title}</Text>
        {!!selected.summary && <Text selectable style={styles.body}>Local summary: {selected.summary}</Text>}
        <Button title={selected.summary ? 'Edit local summary' : 'Add local summary'} disabled={busy}
          onPress={() => setEditor({ kind: 'summary', id: selected.id, text: selected.summary ?? '' })} />
        <ScrollView nestedScrollEnabled style={styles.transcript} keyboardShouldPersistTaps="handled">
          {selected.messages.map((message, i) => <Text key={i} selectable style={styles.body}>
            {message.role === 'user' ? 'You' : 'Arrow'}: {message.content}{'\n'}
          </Text>)}
        </ScrollView>
        <Button title="Load messages into chat…" disabled={!canLoad || busy}
          onPress={() => { if (foreground() && current.current.canLoad) { clearExport(); onLoad(selected); } }} />
        <Button title="Review text export…" disabled={busy} onPress={() => reviewExport(selected)} />
        {exportPreview?.id === selected.id && <View style={styles.card}>
          <Text accessibilityRole="header" style={styles.label}>Exact text to share</Text>
          <Text style={styles.body}>This includes only the title and saved messages. Choose the app and recipient yourself.</Text>
          <ScrollView nestedScrollEnabled style={styles.transcript}>
            <Text selectable style={styles.body}>{exportPreview.text}</Text>
          </ScrollView>
          <View style={styles.row}>
            <Button title="Open Android share menu" disabled={busy} onPress={() => shareExport(selected, exportPreview)} />
            <Button title="Cancel export" onPress={clearExport} />
          </View>
        </View>}
      </View>}
      {(error || !!data?.conversations.length) && <Button title="Delete all saved conversations" disabled={busy} onPress={() => remove()} />}
    </>}
  </View>;
}

const styles = StyleSheet.create({
  panel: { backgroundColor: '#fff', borderColor: '#dcdbe5', borderWidth: 1, borderRadius: 20, padding: 16, gap: 10 },
  heading: { color: '#171928', fontSize: 19, fontWeight: '800' }, label: { color: '#171928', fontSize: 16, fontWeight: '700' },
  body: { color: '#56596b', fontSize: 14, lineHeight: 22 }, error: { color: '#9e382d', fontSize: 14 },
  card: { borderColor: '#dcdbe5', borderWidth: 1, borderRadius: 12, padding: 10, gap: 7 },
  button: { minHeight: 46, borderRadius: 12, backgroundColor: '#ece8fd', padding: 10, justifyContent: 'center' },
  buttonText: { color: '#242342', fontWeight: '700', textAlign: 'center' }, dim: { opacity: 0.5 },
  row: { flexDirection: 'row', gap: 8, flexWrap: 'wrap', alignItems: 'center' },
  input: { minHeight: 48, padding: 10, borderWidth: 1, borderColor: '#dcdbe5', borderRadius: 12, color: '#171928' },
  transcript: { maxHeight: 300 },
  summaryInput: { minHeight: 90, maxHeight: 170, textAlignVertical: 'top' },
});
