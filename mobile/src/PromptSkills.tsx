import { LocalWorkflowShelf } from './LocalWorkflowShelf';
import * as SecureStore from 'expo-secure-store';
import { useEffect, useRef, useState } from 'react';
import { Alert, AppState, Pressable, StyleSheet, Text, TextInput, View } from 'react-native';

import {
  eraseSkills, loadSkills, MAX_SKILL_PROMPT, MAX_SKILL_TITLE, MAX_SKILLS, saveSkillChange,
  SKILL_STORE_KEY, SkillError, skillTemplates, type Skill, type SkillMutation, type SkillShelf,
} from './promptSkillsCore';

type Editor = { id?: number; title: string; prompt: string };
const emptyEditor = () => ({ title: '', prompt: '' });
const secureStorage = {
  getItem: () => SecureStore.getItemAsync(SKILL_STORE_KEY),
  setItem: (value: string) => SecureStore.setItemAsync(SKILL_STORE_KEY, value, {
    keychainAccessible: SecureStore.WHEN_UNLOCKED_THIS_DEVICE_ONLY,
  }),
  deleteItem: () => SecureStore.deleteItemAsync(SKILL_STORE_KEY),
};

function Control({ title, disabled = false, onPress }: {
  title: string; disabled?: boolean; onPress: () => void;
}) {
  return <Pressable accessibilityRole="button" accessibilityState={{ disabled }} disabled={disabled}
    onPress={onPress} style={({ pressed }) => [styles.button, (pressed || disabled) && styles.dim]}>
    <Text style={styles.buttonText}>{title}</Text>
  </Pressable>;
}

export function PromptSkills({ active, canLoad, onLoadDraft }: {
  active: boolean; canLoad: boolean; onLoadDraft: (prompt: string) => void;
}) {
  const [open, setOpen] = useState(false);
  const [shelf, setShelf] = useState<SkillShelf | null>(null);
  const [editor, setEditor] = useState<Editor | null>(null);
  const [working, setWorking] = useState(false);
  const [error, setError] = useState('');
  const [notice, setNotice] = useState('');
  const busy = useRef(false);
  const mounted = useRef(true);
  const visible = useRef(false);
  visible.current = active && open;

  useEffect(() => {
    mounted.current = true;
    return () => { mounted.current = false; };
  }, []);

  const readableError = (e: unknown) => e instanceof SkillError ? e.message : 'Couldn’t access saved prompts. Try again.';
  function inForeground() { return visible.current && AppState.currentState === 'active'; }

  async function run(operation: () => Promise<SkillShelf>, done?: string) {
    if (!inForeground() || busy.current || !mounted.current) return;
    busy.current = true;
    setWorking(true);
    setError('');
    setNotice('');
    try {
      if (!await SecureStore.isAvailableAsync()) throw new SkillError('Device-backed storage is unavailable. You can still use the built-in templates without saving them.');
      const next = await operation();
      if (!mounted.current) return;
      setShelf(next);
      if (done) {
        setEditor(null);
        setNotice(done);
      }
    } catch (failure) {
      if (mounted.current) setError(readableError(failure));
    } finally {
      busy.current = false;
      if (mounted.current) setWorking(false);
    }
  }

  useEffect(() => {
    if (active && open && !shelf && !error) void run(() => loadSkills(secureStorage));
  }, [active, open]); // Load on demand only; Retry handles storage errors.

  function save() {
    if (!editor) return;
    const { id, title, prompt } = editor;
    const input = { title, prompt };
    const mutation: SkillMutation = id === undefined ? { kind: 'create', input } : { kind: 'update', id, input };
    void run(() => saveSkillChange(secureStorage, mutation), id === undefined ? 'Prompt saved on this device.' : 'Prompt updated on this device.');
  }

  function remove(skill: Skill) {
    if (!inForeground() || busy.current) return;
    Alert.alert('Delete saved prompt?', `Delete “${skill.title}” from this phone? Your current draft and chat will stay as they are.`, [
      { text: 'Keep', style: 'cancel' },
      { text: 'Delete', style: 'destructive', onPress: () => void run(() => saveSkillChange(secureStorage, { kind: 'delete', id: skill.id }), 'Saved prompt deleted.') },
    ]);
  }

  function removeAll() {
    if (!inForeground() || busy.current) return;
    Alert.alert('Delete all saved prompts?', 'This removes all your custom prompts from this phone. The built-in templates and chat are not changed.', [
      { text: 'Keep', style: 'cancel' },
      { text: 'Delete all', style: 'destructive', onPress: () => void run(() => eraseSkills(secureStorage), 'All custom prompts deleted.') },
    ]);
  }

  function placeDraft(prompt: string) {
    if (!inForeground() || !canLoad) return;
    onLoadDraft(prompt);
    setNotice('');
  }

  return (
    <View style={styles.panel}>
      <LocalWorkflowShelf active={active} canLoad={canLoad} onLoadDraft={onLoadDraft} />
      <Text accessibilityRole="header" style={styles.heading}>Prompt skills</Text>
      <Text style={styles.body}>Reuse instructions you wrote. Using a prompt only loads your draft; you choose what to send.</Text>
      <Control title={open ? 'Hide prompt skills' : 'Open prompt skills'} onPress={() => {
        setOpen(!open);
        if (open) {
          setEditor(null);
          setNotice('');
        }
      }} />
      {open && <>
        <Text style={styles.label}>Templates</Text>
        <Text style={styles.body}>Fill in the bracketed parts yourself. Templates don’t read articles, settings, or your screen.</Text>
        {skillTemplates.map((template) => (
          <View style={styles.card} key={template.title}>
            <Text style={styles.label}>{template.title}</Text>
            <Text selectable style={styles.body}>{template.prompt}</Text>
            <View style={styles.row}>
              <Control title={`Use ${template.title} as draft`} disabled={!canLoad} onPress={() => placeDraft(template.prompt)} />
              <Control title={`Customize ${template.title}`} disabled={!shelf || working || shelf.skills.length >= MAX_SKILLS}
                onPress={() => setEditor({ title: template.title, prompt: template.prompt })} />
            </View>
          </View>
        ))}
        <Text style={styles.label}>Saved on this device</Text>
        <Text style={styles.body}>No sync. Save your own instructions, not passwords, access tokens, or sensitive screen content.</Text>
        {working && <Text accessibilityLiveRegion="polite" style={styles.body}>Updating saved prompts…</Text>}
        {!working && !shelf && !error && <Control title="Load saved prompts" onPress={() => void run(() => loadSkills(secureStorage))} />}
        {shelf && <>
          <Text style={styles.body}>{shelf.skills.length}/{MAX_SKILLS} prompts</Text>
          <Control title="Create a prompt" disabled={working || shelf.skills.length >= MAX_SKILLS} onPress={() => setEditor(emptyEditor())} />
          {[...shelf.skills].sort((left, right) => Number(!!right.favorite) - Number(!!left.favorite)).map((skill) => (
            <View style={styles.card} key={skill.id}>
              <Text style={styles.label}>{skill.favorite ? 'Favorite · ' : ''}{skill.title}</Text>
              <Text selectable style={styles.body}>{skill.prompt}</Text>
              <View style={styles.row}>
                <Control title={`Use ${skill.title} as draft`} disabled={!canLoad || working} onPress={() => placeDraft(skill.prompt)} />
                <Control title={`Edit ${skill.title}`} disabled={working} onPress={() => setEditor({ ...skill })} />
                <Control title={skill.favorite ? `Unfavorite ${skill.title}` : `Favorite ${skill.title}`}
                  disabled={working} onPress={() => void run(() => saveSkillChange(secureStorage,
                    { kind: 'favorite', id: skill.id, favorite: !skill.favorite }), skill.favorite ? 'Removed from favorites.' : 'Added to favorites.')} />
                <Control title={`Duplicate ${skill.title}`} disabled={working || shelf.skills.length >= MAX_SKILLS}
                  onPress={() => setEditor({ title: skill.title, prompt: skill.prompt })} />
                <Control title={`Delete ${skill.title}`} disabled={working} onPress={() => remove(skill)} />
              </View>
            </View>
          ))}
        </>}
        {editor && <View style={styles.card}>
          <Text accessibilityRole="header" style={styles.label}>{editor.id === undefined ? 'New prompt' : 'Edit saved prompt'}</Text>
          <TextInput accessibilityLabel="Prompt title" placeholder="Title" placeholderTextColor="#56596b"
            editable={!working} maxLength={MAX_SKILL_TITLE} style={styles.input} value={editor.title}
            onChangeText={(title) => setEditor((current) => current && { ...current, title })} />
          <TextInput accessibilityLabel="Prompt instructions" placeholder="Instructions" placeholderTextColor="#56596b"
            editable={!working} maxLength={MAX_SKILL_PROMPT} multiline style={[styles.input, styles.instructions]}
            value={editor.prompt} onChangeText={(prompt) => setEditor((current) => current && { ...current, prompt })} />
          <View style={styles.row}>
            <Control title={editor.id === undefined ? 'Save new prompt' : 'Save changes'}
              disabled={working || !editor.title.trim() || !editor.prompt.trim()} onPress={save} />
            <Control title="Cancel editing" disabled={working} onPress={() => { setEditor(null); setError(''); }} />
          </View>
        </View>}
        {error !== '' && <>
          <Text accessibilityLiveRegion="polite" style={styles.error}>{error}</Text>
          <Control title="Retry loading saved prompts" disabled={working} onPress={() => void run(() => loadSkills(secureStorage))} />
        </>}
        {(error !== '' || (shelf?.skills.length ?? 0) > 0) &&
          <Control title="Delete all saved prompts" disabled={working} onPress={removeAll} />}
        {notice !== '' && <Text accessibilityLiveRegion="polite" style={styles.body}>{notice}</Text>}
      </>}
    </View>
  );
}

const styles = StyleSheet.create({
  panel: { borderRadius: 20, borderColor: '#dcdbe5', borderWidth: 1, backgroundColor: '#ffffff', padding: 16, gap: 10 },
  card: { borderRadius: 12, borderColor: '#dcdbe5', borderWidth: 1, padding: 12, gap: 8 },
  heading: { color: '#171928', fontSize: 19, fontWeight: '800' },
  label: { color: '#171928', fontSize: 15, fontWeight: '700' },
  body: { color: '#56596b', fontSize: 14, lineHeight: 21 },
  error: { color: '#9e382d', fontSize: 14, lineHeight: 21 },
  row: { flexDirection: 'row', gap: 8, flexWrap: 'wrap' },
  button: { minHeight: 46, borderRadius: 12, backgroundColor: '#ece8fd', alignItems: 'center', justifyContent: 'center', padding: 11 },
  buttonText: { color: '#242342', fontSize: 14, textAlign: 'center', fontWeight: '700' },
  dim: { opacity: 0.55 },
  input: { minHeight: 48, borderRadius: 12, borderColor: '#dcdbe5', borderWidth: 1, padding: 12, color: '#171928', fontSize: 16 },
  instructions: { minHeight: 110, maxHeight: 180, textAlignVertical: 'top' },
});
