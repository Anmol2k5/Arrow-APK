import { requireOptionalNativeModule } from 'expo';
import { useEffect, useRef, useState } from 'react';
import { AppState, Platform, Pressable, StyleSheet, Text, TextInput, View } from 'react-native';
import { nanoDelta, nanoPrompt, parseNanoStatus, type NanoStatus } from './nanoLocalTextCore';

type Native = {
  getLocalStatus(): Promise<unknown>;
  generateLocalText(id: string, prompt: string): Promise<boolean>;
  cancelLocalText(id: string): Promise<void>;
  addListener(event: 'onLocalText', handler: (e: unknown) => void): { remove(): void };
};
const native = Platform.OS === 'android' ? requireOptionalNativeModule<Native>('ArrowLocalModel') : null;
let serial = 0;
const statusText: Record<NanoStatus, string> = {
  available: 'An installed on-device model is ready.',
  unavailable: 'Android did not report a supported on-device model ready here.',
  downloading: 'Android reports an ongoing model download. Arrow did not start it.',
  downloadable: 'Android reports that a model can be downloaded. Arrow will not download it or fall back to the internet.',
  not_bundled: 'This Android build does not include the optional Gemini Nano adapter.',
};

function Action({ title, onPress, disabled = false }: { title: string; onPress(): void; disabled?: boolean }) {
  return <Pressable accessibilityRole="button" accessibilityState={{ disabled }} disabled={disabled}
    style={[styles.action, disabled && styles.disabled]} onPress={onPress}><Text style={styles.buttonText}>{title}</Text></Pressable>;
}

export function NanoLocalText({ active }: { active: boolean }) {
  const [open, setOpen] = useState(false);
  const [draft, setDraft] = useState('');
  const [status, setStatus] = useState<NanoStatus | null>(null);
  const [answer, setAnswer] = useState('');
  const [notice, setNotice] = useState('');
  const [working, setWorking] = useState(false);
  const current = useRef({ active, open });
  const id = useRef<string | null>(null);
  const text = useRef('');
  const revision = useRef(0);
  current.current = { active, open };
  const foreground = () => current.current.active && current.current.open && AppState.currentState === 'active';

  function stop(clear = false) {
    revision.current++;
    const pending = id.current;
    id.current = null;
    if (pending) void native?.cancelLocalText(pending).catch(() => {});
    setWorking(false);
    if (clear) { setDraft(''); setAnswer(''); setNotice(''); text.current = ''; setStatus(null); }
    else if (pending) setNotice('Stopped. Any displayed text is incomplete.');
  }

  useEffect(() => {
    const stream = native?.addListener('onLocalText', (event) => {
      if (!foreground()) return;
      const next = nanoDelta(id.current, text.current, event);
      if (next !== null) { text.current = next; setAnswer(next); }
    });
    const app = AppState.addEventListener('change', (state) => { if (state !== 'active') stop(true); });
    return () => {
      stream?.remove(); app.remove();
      if (id.current) void native?.cancelLocalText(id.current).catch(() => {});
      id.current = null;
      revision.current++;
    };
  }, []);
  useEffect(() => {
    if (!active) { stop(true); setOpen(false); }
  }, [active]);

  async function check() {
    if (!foreground() || !native || id.current) return;
    const ticket = ++revision.current;
    setNotice('Checking Android model availability…');
    let value: unknown;
    try { value = await native.getLocalStatus(); } catch { value = 'unavailable'; }
    if (!foreground() || revision.current !== ticket) return;
    setStatus(parseNanoStatus(value));
    setNotice('');
  }

  async function send() {
    const input = nanoPrompt(draft);
    if (!foreground() || !native || id.current || !input || status !== 'available') return;
    const pending = `nano-${Date.now()}-${++serial}`;
    id.current = pending;
    text.current = '';
    setAnswer(''); setNotice('Generating on this phone…'); setWorking(true);
    try {
      const done = await native.generateLocalText(pending, input);
      if (foreground() && id.current === pending) setNotice(done && text.current.trim() ? 'On-device reply complete.' : 'No complete on-device reply.');
    } catch {
      if (foreground() && id.current === pending) setNotice('On-device reply did not complete. No relay was used.');
    } finally {
      if (id.current === pending) { id.current = null; setWorking(false); }
    }
  }

  if (Platform.OS !== 'android' || !native || !active) return null;
  return <View style={styles.panel}>
    <Text accessibilityRole="header" style={styles.title}>On-device text</Text>
    <Action title={open ? 'Close on-device text' : 'Open Gemini Nano'} onPress={() => {
      if (open) stop(true);
      setOpen(!open);
    }} />
    {open && <>
      <Text style={styles.text}>Uses Android’s installed Gemini Nano through AICore when available. Sends no screenshot, chat history, credentials or PC data to Arrow’s relay. Replies aren’t saved.</Text>
      <Action title="Check this device" disabled={working} onPress={() => void check()} />
      {status && <Text accessibilityLiveRegion="polite" style={styles.text}>{statusText[status]}</Text>}
      {status === 'available' && <>
        <TextInput value={draft} onChangeText={setDraft} editable={!working} multiline maxLength={900}
          accessibilityLabel="On-device prompt" placeholder="Your local text question" placeholderTextColor="#52496f"
          style={styles.input} />
        <Action title={working ? 'Stop local response' : 'Send text to on-device model'}
          disabled={!working && !nanoPrompt(draft)} onPress={() => working ? stop() : void send()} />
      </>}
      {!!notice && <Text accessibilityLiveRegion="polite" style={styles.text}>{notice}</Text>}
      {!!answer && <Text selectable style={styles.reply}>{answer}</Text>}
    </>}
  </View>;
}
const styles = StyleSheet.create({
  panel: { backgroundColor: '#ffffff', borderColor: '#cbc1e3', borderWidth: 1, padding: 12, gap: 8, borderRadius: 14 },
  title: { fontSize: 17, fontWeight: '700', color: '#242342' },
  text: { color: '#302b46', fontSize: 14 },
  action: { backgroundColor: '#eee6ff', minHeight: 48, paddingHorizontal: 12, alignSelf: 'flex-start', justifyContent: 'center', borderRadius: 10 },
  disabled: { opacity: 0.55 },
  buttonText: { color: '#23184a', fontWeight: '600' },
  input: { padding: 10, minHeight: 48, backgroundColor: '#f3f0fa', color: '#211a3b', borderRadius: 8 },
  reply: { fontSize: 16, color: '#181426' },
});
