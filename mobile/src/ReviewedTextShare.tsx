import { requireOptionalNativeModule } from 'expo';
import { useEffect, useRef, useState } from 'react';
import { AppState, Platform, Pressable, StyleSheet, Text, TextInput, View } from 'react-native';
import type { WhatsAppDraft } from './phoneCommandCore';
import { useArrowTheme } from './arrowTheme';

type Recipient = { id: string; label: string; packageName: string };
type Preview = Omit<Recipient, 'id'> & { token: string; text: string };
type Native = {
  reviewPickedContactHandoff?(mode:'whatsapp', text: string): Promise<string>;
  pickTextShareApp(): Promise<unknown>;
  previewTextShare(id: string, text: string): Promise<unknown>;
  confirmVoiceLaunch(token: string): Promise<boolean>;
  cancelVoiceLaunch(token: string): Promise<void>;
};
const uuid = '[0-9a-f]{8}-[0-9a-f]{4}-4[0-9a-f]{3}-[89ab][0-9a-f]{3}-[0-9a-f]{12}';
const token = new RegExp('^' + uuid + '$');
const shareId = new RegExp('^share:' + uuid + '$');
const pkg = /^[A-Za-z][A-Za-z0-9_]*(?:\.[A-Za-z][A-Za-z0-9_]*)*$/;
const safe = (s: unknown, max: number): s is string => typeof s === 'string' && s.length > 0 && s.length <= max
  && s === s.trim() && !/[\p{Cc}\p{Cf}\p{Cs}\p{Zl}\p{Zp}]/u.test(s);
const native = Platform.OS === 'android' ? requireOptionalNativeModule<Native>('ArrowPhoneGuide') : null;
function selected(value: unknown): Recipient | null {
  if (!value || typeof value !== 'object') return null;
  const { id, label, packageName } = value as Partial<Recipient>;
  return typeof id === 'string' && shareId.test(id) && safe(label, 100) && safe(packageName, 255) && pkg.test(packageName)
    ? { id, label, packageName } : null;
}
function verified(value: unknown, r: Recipient, exact: string): Preview | null {
  if (!value || typeof value !== 'object') return null;
  const { label, packageName, token: t, text } = value as Partial<Preview>;
  return typeof t === 'string' && token.test(t) && label === r.label && packageName === r.packageName && text === exact
    ? { token: t, label, packageName, text } : null;
}

export function ReviewedTextShare({ active, whatsapp, onClose }: {
  active: boolean;
  whatsapp?: WhatsAppDraft;
  onClose?: () => void;
}) {
  const { colors } = useArrowTheme();
  const [expanded, setExpanded] = useState(!!whatsapp);
  const [text, setText] = useState(whatsapp?.text ?? '');
  const [app, setApp] = useState<Recipient | null>(null);
  const [review, setReview] = useState<Preview | null>(null);
  const [busy, setBusy] = useState(false);
  const [note, setNote] = useState('');
  const front = useRef(false), open = useRef(expanded), picker = useRef(0), selecting = useRef(false);
  const pending = useRef(false), revision = useRef(0), current = useRef<Preview | null>(null);
  open.current = expanded;
  const usable = () => front.current && open.current && AppState.currentState === 'active';
  function invalidate(render = true) {
    revision.current++;
    if (current.current) void native?.cancelVoiceLaunch(current.current.token).catch(() => {});
    current.current = null;
    if (render) setReview(null);
  }
  function closePicker() { picker.current++; selecting.current = false; pending.current = false; }
  useEffect(() => {
    front.current = active;
    if (!active) { invalidate(); closePicker(); setBusy(false); setText(''); setApp(null); setNote(''); setExpanded(false); return; }
    const blur = AppState.addEventListener('blur', () => invalidate());
    const bg = AppState.addEventListener('change', s => {
      if (s !== 'active') { invalidate(); closePicker(); setBusy(false); setText(''); setApp(null); }
    });
    return () => { front.current = false; invalidate(false); closePicker(); blur.remove(); bg.remove(); };
  }, [active]);
  useEffect(() => {
    if (!review) return;
    const timer = setTimeout(() => { if (current.current === review) { invalidate(); setNote('Review expired. Preview again.'); } }, 12_000);
    return () => clearTimeout(timer);
  }, [review]);
  // Native owns the actual contact URI, number, final review, Stop and the only dispatch.
  // This branch cannot fall back to opening a browser or the general share chooser.
  async function chooseContact() {
    if (!usable() || !whatsapp || !native?.reviewPickedContactHandoff || pending.current || selecting.current || !safe(text,480)) return;
    invalidate(); setApp(null); setNote(''); pending.current=true; setBusy(true);
    const version=revision.current;
    try {
      const result=await native.reviewPickedContactHandoff('whatsapp',text);
      if(usable() && revision.current===version) setNote(
        result==='EXECUTED_UNVERIFIED'?'Android accepted the chat request. Arrow did not press Send or verify delivery.':
        result==='CANCELLED'?'Contact handoff cancelled. Nothing was sent by Arrow.':
        'No WhatsApp handoff confirmed. This needs an international number and a verified WhatsApp app link.');
    } catch { if(usable() && revision.current===version)setNote('Contact handoff unavailable.'); }
    finally { pending.current=false; if(front.current)setBusy(false); }
  }
  async function pick() {
    if (!usable() || !native || pending.current || selecting.current) return;
    invalidate(); setNote(''); setApp(null); selecting.current = true; setBusy(true);
    const id = ++picker.current;
    try {
      // The native dialogue changes window focus but cannot produce a ticket.
      const result = selected(await native.pickTextShareApp());
      if (usable() && picker.current === id && result) {
        if (whatsapp && result.packageName !== 'com.whatsapp') {
          setNote('Select WhatsApp (com.whatsapp) to continue. Nothing was shared.');
        } else setApp(result);
      }
    } catch { if (usable() && picker.current === id) setNote('No supported app picker was available.'); }
    finally { if (picker.current === id) { selecting.current = false; if (front.current) setBusy(false); } }
  }
  async function prepare() {
    if (!usable() || !native || !app || (whatsapp && app.packageName !== 'com.whatsapp') || !safe(text, 480) || pending.current || selecting.current) return;
    invalidate(); setNote(''); pending.current = true; setBusy(true);
    const version = revision.current;
    let raw: unknown = null;
    try { raw = await native.previewTextShare(app.id, text); } catch { /* no raw error */ }
    const result = verified(raw, app, text);
    pending.current = false;
    if (front.current) setBusy(false);
    if (!usable() || revision.current !== version || !result) {
      const stale = (raw as Partial<Preview> | null)?.token;
      if (typeof stale === 'string' && token.test(stale)) void native.cancelVoiceLaunch(stale).catch(() => {});
      if (usable() && revision.current === version) setNote('Could not recheck this app. Choose it again.');
      return;
    }
    current.current = result; setReview(result);
  }
  async function confirm() {
    if (!usable() || !native || !review || review !== current.current || pending.current) return;
    current.current = null; setReview(null); pending.current = true; setBusy(true);
    let ok = false;
    try { ok = await native.confirmVoiceLaunch(review.token); } catch { /* no retry */ }
    pending.current = false;
    if (!front.current) return;
    setBusy(false); setText('');
    setNote(ok ? 'Android accepted the handoff. Arrow cannot verify what the app did with it.' : 'No handoff confirmed. Review again before retrying.');
  }
  if (!active || !native?.pickTextShareApp || !native?.previewTextShare || !native?.confirmVoiceLaunch || !native?.cancelVoiceLaunch) return null;
  const btn = (label: string, onPress: () => void, disabled = false) =>
    <Pressable accessibilityRole="button" disabled={disabled} accessibilityState={{ disabled }}
      style={[styles.button, { backgroundColor: colors.soft, opacity: disabled ? .55 : 1 }]} onPress={onPress}>
      <Text style={{ color: colors.text, fontWeight: '700' }}>{label}</Text>
    </Pressable>;
  return <View style={[styles.panel, { backgroundColor: colors.paper, borderColor: colors.border }]}>
    <Text accessibilityRole="header" style={[styles.heading, { color: colors.text }]}>{whatsapp ? 'WhatsApp draft' : 'Share text with an app'}</Text>
    {btn(expanded ? 'Close text share' : 'Open text share', () => {
      if (expanded) { invalidate(); closePicker(); setBusy(false); setText(''); setApp(null); setNote(''); }
      if (whatsapp && onClose) onClose();
      else setExpanded(!expanded);
    })}
    {expanded && <>
      {whatsapp && <Text style={{ color: colors.text }}>Choose WhatsApp (com.whatsapp) below. Inside WhatsApp, check and select {whatsapp.contact} yourself. Only the edited message goes to the selected app.</Text>}
      <Text style={{ color: colors.muted }}>Type or paste only the text you want to share. Do not include passwords or private details. Arrow does not read your clipboard or pick a recipient automatically.</Text>
      {btn(app ? 'Choose a different app' : 'Choose an app for text', () => void pick(), busy)}
      {app && <>
        <Text style={{ color: colors.text }}>{app.label}</Text>
        <Text style={{ color: colors.text, writingDirection: 'ltr' }}>{app.packageName}</Text>
      </>}
      <TextInput accessibilityLabel="Text to share" value={text} editable={!busy}
        style={[styles.input, { borderColor: colors.border, color: colors.text }]}
        maxLength={480} onChangeText={v => { invalidate(); setText(v); }}
        placeholder="Text to hand to the chosen app" placeholderTextColor={colors.muted} />
      {whatsapp && native.reviewPickedContactHandoff && <>
        <Text style={{ color: colors.muted }}>Or use Android’s contact picker to choose {whatsapp.contact}. Review the exact name, international number and edited text before opening WhatsApp. No message is sent by Arrow.</Text>
        {btn('Choose a contact for WhatsApp draft', () => void chooseContact(), busy || !safe(text,480))}
      </>}
      {btn('Review text handoff', () => void prepare(), busy || !app || !safe(text, 480))}
      {review && <>
        <Text style={[styles.heading, { color: colors.text }]}>Give this exact text to {review.label}?</Text>
        <Text style={{ color: colors.text, writingDirection: 'ltr' }}>{review.packageName}</Text>
        <Text selectable style={{ color: colors.text }}>{review.text}</Text>
        <Text style={{ color: colors.muted }}>The app receives this text right away and may use or transmit it. Arrow does not press Send or choose a contact.</Text>
        {btn('Hand text to app', () => void confirm(), busy)}
        {btn('Cancel text handoff', () => { invalidate(); setNote('Canceled. Nothing was handed off.'); }, busy)}
      </>}
      {!!note && <Text accessibilityLiveRegion="polite" style={{ color: colors.text }}>{note}</Text>}
    </>}
  </View>;
}

const styles = StyleSheet.create({ panel: { borderWidth: 1, borderRadius: 18, padding: 14, gap: 8 },
  heading: { fontSize: 17, fontWeight: '700' }, input: { borderWidth: 1, borderRadius: 12, minHeight: 48, padding: 10 },
  button: { alignSelf: 'flex-start', paddingHorizontal: 12, minHeight: 48, borderRadius: 12, justifyContent: 'center' } });
