import * as SecureStore from 'expo-secure-store';
import { useEffect, useRef, useState } from 'react';
import { Alert, AppState, Platform, Pressable, ScrollView, StyleSheet, Text, TextInput, View } from 'react-native';

import type { AssistantMessage } from './assistantTransport';
import {
  ARCHIVE_KEY, ArchiveError, createArchiveStore, MAX_ARCHIVE, MAX_ARCHIVE_SUMMARY, MAX_ARCHIVE_TITLE, searchArchive,
  type ArchiveRow, type ConversationArchive as ArchiveState,
} from './conversationArchiveCore';

const store = createArchiveStore({
  get: () => SecureStore.getItemAsync(ARCHIVE_KEY),
  put: (raw) => SecureStore.setItemAsync(ARCHIVE_KEY, raw, { keychainAccessible: SecureStore.WHEN_UNLOCKED_THIS_DEVICE_ONLY }),
  remove: () => SecureStore.deleteItemAsync(ARCHIVE_KEY),
});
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
  const [query, setQuery] = useState('');
  const [error, setError] = useState('');
  const [busy, setBusy] = useState(false);
  const current = useRef({ active, opened, canLoad });
  current.current = { active, opened, canLoad };
  const pending = useRef(false);
  const generation = useRef(0);

  function hide() {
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

  if (Platform.OS !== 'android') return null;
  const results = data ? searchArchive(data, query) : [];
  const selected = data?.conversations.find((row) => row.id === preview);
  return <View style={styles.panel}>
    <Text accessibilityRole="header" style={styles.heading}>Saved conversations</Text>
    <Text style={styles.body}>Chat is private by default. Only snapshots you explicitly save stay encrypted on this phone. Nothing syncs or sends from this view.</Text>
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
                onPress={() => { setEditor(null); setPreview(preview === row.id ? null : row.id); }} />
              <Button title="Rename" disabled={busy} onPress={() => { setPreview(null); setEditor({ kind: 'rename', id: row.id, title: row.title }); }} />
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
          onPress={() => { if (foreground() && current.current.canLoad) onLoad(selected); }} />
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
