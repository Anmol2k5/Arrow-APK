import { requireOptionalNativeModule } from 'expo';
import { getRecordingPermissionsAsync, requestRecordingPermissionsAsync } from 'expo-audio';
import { useEffect, useRef, useState } from 'react';
import { AppState, Platform, Pressable, StyleSheet, Text, TextInput, View } from 'react-native';
import { PhoneWorkflowPanel } from './PhoneWorkflowPanel';
import { parseSettingGoal, type SettingGoal } from './settingGoals';
import { useArrowTheme } from './arrowTheme';
import { nextPhoneSpeechId, stopPhoneSpeech } from './phoneSpeechOwner';
import { ReviewedTextShare } from './ReviewedTextShare';
import { phoneIntent, type VoiceIntent } from './voiceIntent';
import { placeRouteDraft, type PlaceRouteDraft, contactHandoffDraft, type ContactHandoff, whatsappDraft, type WhatsAppDraft, spokenChromeDraft, chromeSearch, appSearchDraft, EMPTY_REVIEW, PHONE_COMMAND_LIMIT, PHONE_REVIEW_MS, YOUTUBE_QUERY_LIMIT, previewToken, spokenYouTubeDraft, youtubeSearch, type PhoneCommand, phoneCommand, pickedApp, reviewStep, type PickedApp } from './phoneCommandCore';

type Launcher = {
  addListener?(event:'onAssistantEmergencyStop',callback:()=>void):{remove():void};
  pickLaunchApp(): Promise<unknown>;
  openAgentMediaEntry?(entry:MediaDraft['entry']):Promise<boolean>;
  reviewDeviceIntent?(type:'OPEN_MAPS',pkg:'com.google.android.apps.maps',args:Readonly<{origin:string;destination:string}>):Promise<{status:string}>;
  reviewPickedContactHandoff?(mode:'dial'|'sms',text:string):Promise<string>;
  findLaunchApp?(name:string): Promise<unknown>;
  previewVoiceLaunch(target: string): Promise<unknown>;
  previewChromeSearch?(query: string): Promise<unknown>;
  previewYouTubeSearch(query: string): Promise<unknown>;
  confirmVoiceLaunch(token: string): Promise<boolean>;
  cancelVoiceLaunch(token: string): Promise<void>;
};
type Speech = {
  dictate(locale: string, id: number): Promise<string>; stopRequest(id: number): Promise<void>;
  finishDictation(id: number): Promise<void>;
  addListener(event: 'onVoiceProgress', fn: (raw: { id?: unknown; phase?: unknown }) => void): { remove(): void };
};
type MediaDraft=Readonly<{mode:'media';entry:Extract<VoiceIntent,{kind:'media'}>['entry']}>;
type HandoffDraft=ContactHandoff|PlaceRouteDraft|MediaDraft;
const launcher = Platform.OS === 'android' ? requireOptionalNativeModule<Launcher>('ArrowPhoneGuide') : null;
const speech = Platform.OS === 'android' && Number(Platform.Version) >= 33 ? requireOptionalNativeModule<Speech>('ArrowLocalAssistantVoice') : null;

export function PhoneCommands({active,requested,initialDraft}:{active:boolean;requested?:boolean;initialDraft?:string}){
  const { colors } = useArrowTheme();
  const [expanded, setExpanded] = useState(!!initialDraft);
  useEffect(()=>{if(requested&&active)setExpanded(true);},[requested,active]);
  const [guided,setGuided]=useState<SettingGoal|null>(null);
  const [selection, setSelection] = useState<PickedApp | null>(null);
  const [draft, setDraft] = useState(()=>initialDraft?.slice(0,PHONE_COMMAND_LIMIT)??'');
  const [message,setMessage] = useState<WhatsAppDraft|null>(null);
  const [contact,setContact]=useState<HandoffDraft|null>(null);
  const [handoffPending,setHandoffPending]=useState(false);
  const handoffEpoch=useRef(0);
  const contactBusy=useRef(false), contactCurrent=useRef<HandoffDraft|null>(null);
  const [provider,setProvider] = useState<'Chrome'|'YouTube'>('YouTube');
  const makeSearch = provider === 'Chrome' ? chromeSearch : youtubeSearch;
  const [search, setSearch] = useState<string | null>(null);
  const [note, setNote] = useState('');
  const [lang, setLang] = useState<'en-IN' | 'hi-IN'>('en-IN');
  const [mic, setMic] = useState<'off' | 'starting' | 'listening' | 'processing'>('off');
  const [picking, setPicking] = useState(false);
  const [review, render] = useState(EMPTY_REVIEW);
  const live = useRef(true), visible = useRef(active), open = useRef(false), current = useRef(EMPTY_REVIEW);
  const voice = useRef<number | null>(null), pick = useRef(0), waitingPicker = useRef(false), stopping = useRef(Promise.resolve());
  visible.current = active; open.current = expanded;
  const foreground = () => live.current && visible.current && open.current && AppState.currentState === 'active';

  function dispatch(e: Parameters<typeof reviewStep>[1]) {
    const prev = current.current, next = reviewStep(prev, e);
    if (next !== prev) {
      if (prev.phase === 'review' && next.phase !== 'opening') void launcher?.cancelVoiceLaunch(prev.preview.token).catch(() => {});
      current.current = next;
      if (live.current) render(next);
    }
    return next;
  }
  function cancelVoice() {
    if (voice.current !== null) {
      const id = voice.current;
      voice.current = null; // disarm callbacks before crossing the native bridge
      stopping.current = stopPhoneSpeech(speech, id);
    }
    if (live.current) setMic('off');
  }
  function clear(focusLost = false) { contactCurrent.current=null; cancelVoice(); dispatch({ type: focusLost ? 'focusLost' : 'invalidate' }); if (live.current) { setDraft(''); setSearch(null); setContact(null); setNote(''); } }
  useEffect(() => {
    live.current = true;
    const stopped=launcher?.addListener?.('onAssistantEmergencyStop',()=>{
      ++handoffEpoch.current;++pick.current;waitingPicker.current=false;contactBusy.current=false;clear();
      if(live.current){setPicking(false);setHandoffPending(false);setSelection(null);setMessage(null);setGuided(null);
        if(visible.current && open.current)setNote('Phone commands stopped. Any handoff already made is unchanged.');}
    });
    const state = AppState.addEventListener('change', next => { if (next !== 'active') { clear(true); setMessage(null); } });
    const blur = Platform.OS === 'android' ? AppState.addEventListener('blur', () => clear(true)) : null;
    const sub = speech?.addListener('onVoiceProgress', (e) => {
      if (!foreground() || !e || e.id !== voice.current || voice.current === null) return;
      if (e.phase === 'listening' || e.phase === 'processing') setMic(e.phase);
    });
    return () => { live.current = false; ++handoffEpoch.current; ++pick.current; clear(); stopped?.remove(); state.remove(); blur?.remove(); sub?.remove(); };
  }, []);
  useEffect(() => { if (!active) { clear(true); setMessage(null); } }, [active]);
  useEffect(() => {
    if (review.phase !== 'review') return;
    const token = setTimeout(() => { if (current.current === review) { dispatch({ type: 'invalidate' }); setNote('Review expired. Preview again.'); } },
      Math.max(0, review.opened + PHONE_REVIEW_MS - performance.now()));
    return () => clearTimeout(token);
  }, [review]);

  async function prepare(input: string) {
    if (!foreground() || !launcher?.previewVoiceLaunch || contactBusy.current || voice.current !== null || waitingPicker.current || current.current.phase === 'opening') return;
    dispatch({ type: 'invalidate' }); setNote('');
    const goal=parseSettingGoal(input);
    if(goal){clear();setGuided(goal);return;}
    const intent=phoneIntent(input);
    const media=intent?.kind==='media'?Object.freeze({mode:'media' as const,entry:intent.entry}):null;
    const handoff=contactHandoffDraft(input)??placeRouteDraft(input)??media;
    if(handoff){clear();contactCurrent.current=handoff;setContact(handoff);return;}
    const messageDraft = whatsappDraft(input);
    if (messageDraft) {
      clear(); setMessage(messageDraft); return;
    }
    const browser = spokenChromeDraft(input);
    const searchDraft = browser ?? spokenYouTubeDraft(input);
    if (searchDraft !== null) {
      const name = browser === null ? 'YouTube' : 'Chrome';
      if (!(browser === null ? launcher.previewYouTubeSearch : launcher.previewChromeSearch)) {
        setNote(name+' search is not available in this build.'); return;
      }
      setProvider(name);
      setSearch(searchDraft); setNote('Search draft prepared on this phone. Edit the words before previewing.'); return;
    }
    setSearch(null);
    const command = phoneCommand(input, selection);
    if (!command) {
      if(appSearchDraft(input)&&launcher.findLaunchApp){setNote('Check the local search below, then choose a matching app.');return;}
      setNote('No exact shortcut matched. Try “open camera”, “camera kholo”, or “open selected app”. Only one action at a time.');
      return;
    }
    await resolveCommand(command);
  }
  async function resolveCommand(command: PhoneCommand) {
    if (!foreground() || !launcher || contactBusy.current || voice.current !== null || waitingPicker.current || current.current.phase === 'opening') return;
    setNote('');
    const pending = dispatch({ type: 'prepare', command });
    if (pending.phase !== 'resolving') return;
    let raw: unknown;
    try {
      raw = command.query === undefined ? await launcher.previewVoiceLaunch(command.target) :
        command.target === 'chrome-search' ? await launcher.previewChromeSearch?.(command.query) :
        await launcher.previewYouTubeSearch(command.query);
    } catch { raw = null; }
    if (!foreground() || current.current !== pending) {
      const stale = previewToken(raw);
      if (stale) void launcher.cancelVoiceLaunch(stale).catch(() => {});
      return;
    }
    const next = dispatch({ type: 'resolved', revision: pending.revision, raw, now: performance.now() });
    if (next.phase === 'unavailable') {
      const stale = previewToken(raw);
      if (stale) void launcher.cancelVoiceLaunch(stale).catch(() => {});
    }
  }

  // Only this explicit tap consumes a native ticket. Dictation, typing, choosing an app,
  // opening the panel, and receiving any model response cannot call it.
  async function confirm() {
    if (!foreground() || !launcher || review.phase !== 'review' || current.current !== review) return;
    const next = dispatch({ type: 'confirm', revision: review.revision, now: performance.now() });
    if (next.phase !== 'opening') return;
    let accepted = false;
    try { accepted = await launcher.confirmVoiceLaunch(review.preview.token) === true; } catch { /* no retry */ }
    if (live.current) dispatch({ type: 'finished', revision: next.revision, accepted });
  }

  async function chooseApp(filter?:string) {
    if (!foreground() || !launcher?.pickLaunchApp || contactBusy.current || waitingPicker.current || current.current.phase === 'opening') return;
    clear(); const id = ++pick.current; waitingPicker.current = true; setPicking(true);
    try {
      const selected = pickedApp(filter ? await launcher.findLaunchApp?.(filter) : await launcher.pickLaunchApp());
      // A picker is allowed to return across its own Android focus change. This is
      // a name/handle only: no pending microphone or approval survives that change.
      if (live.current && id === pick.current && selected) {
        setSelection(selected);
        setDraft('open selected app');
        setNote('App selected. Review the destination with Preview command.');
      }
    } catch { if (live.current && id === pick.current) setNote('No launcher picker is available.'); }
    finally { if (live.current && id === pick.current) { waitingPicker.current = false; setPicking(false); } }
  }

  async function record() {
    if (!foreground() || !speech || contactBusy.current || voice.current !== null || waitingPicker.current || current.current.phase === 'opening') return;
    dispatch({ type: 'invalidate' }); setNote('');
    const id = nextPhoneSpeechId(); voice.current = id; setMic('starting');
    const owns = () => foreground() && voice.current === id;
    try {
      await stopping.current;
      if (!owns()) return;
      const permission = await getRecordingPermissionsAsync();
      if (!owns()) return;
      if (!permission.granted) {
        // First-run permission dialog can blur Arrow. Its result never starts recording.
        voice.current = null; setMic('off');
        const answer = await requestRecordingPermissionsAsync();
        if (live.current && open.current) setNote(answer.granted ? 'Mic enabled. Tap Speak command when ready.' : 'Microphone is off. Type a command instead.');
        return;
      }
      const result = await speech.dictate(lang, id);
      if (!owns()) return;
      voice.current = null; setMic('off');
      if (typeof result !== 'string' || result.length > PHONE_COMMAND_LIMIT) {
        setNote('Command was too long. Try one short action.'); return;
      }
      setDraft(result);
      await prepare(result); // preview only
    } catch { if (owns()) setNote('On-device dictation unavailable or no match. Type the command, or check the installed offline language.'); }
    finally { if (voice.current === id) { voice.current = null; if (live.current) setMic('off'); } }
  }
  async function finish() {
    const id = voice.current; if (!foreground() || !speech || mic !== 'listening' || id === null) return;
    setMic('processing');
    try { await speech.finishDictation(id); } catch { if (voice.current === id) { cancelVoice(); setNote('Dictation stopped.'); } }
  }
  if(message)return <View style={s.card}>
    <ReviewedTextShare active={active} whatsapp={message} onClose={()=>setMessage(null)}/>
  </View>;
  if(guided)return <PhoneWorkflowPanel active={active} initialGoal={guided} onClose={()=>setGuided(null)}/>;
  if (!active || !launcher?.confirmVoiceLaunch || !launcher?.previewVoiceLaunch || !launcher?.cancelVoiceLaunch) return null;
  const filter=launcher.findLaunchApp && !phoneCommand(draft,selection) && search===null ? appSearchDraft(draft) : null;
  const busy = handoffPending || mic !== 'off' || picking || review.phase === 'opening';
  const btn = (label: string, action: () => void, disabled = false, primary = false) =>
    <Pressable accessibilityRole="button" accessibilityState={{ disabled }} disabled={disabled} onPress={action}
      style={({ pressed }) => [s.button, { backgroundColor: primary ? colors.accent : colors.soft, opacity: disabled || pressed ? .6 : 1 }]}>
      <Text style={[s.buttonText, { color: primary ? colors.onAccent : colors.navy }]}>{label}</Text>
    </Pressable>;
  if(contact?.mode==='media')return <View style={[s.card,{backgroundColor:colors.paper,borderColor:colors.border}]}>
    <Text accessibilityRole="header" style={[s.heading,{color:colors.text}]}>Review photo command</Text>
    <Text style={{color:colors.text}}>{contact.entry==='front-camera'?'Front camera':
      contact.entry==='rear-camera'?'Rear camera':contact.entry==='pick'?'Choose one photo':
      contact.entry==='capture'?'Camera photo':'Review a photo'}</Text>
    <Text style={{color:colors.muted}}>Open Arrow’s photo review first. You choose the camera or image, take any photo yourself, and review the JPEG before saving or sharing. No picture is captured or sent by this command.</Text>
    {btn('Open photo review',async()=>{
      if(!foreground()||contactCurrent.current!==contact||contactBusy.current||!launcher.openAgentMediaEntry)return;
      const epoch=++handoffEpoch.current;contactBusy.current=true;setHandoffPending(true);contactCurrent.current=null;setContact(null);setDraft('');
      try{
        const accepted=await launcher.openAgentMediaEntry(contact.entry);
        if(epoch===handoffEpoch.current && foreground())setNote(accepted===true?'Photo review requested. No picture was taken.':'Photo review unavailable.');
      }catch{if(epoch===handoffEpoch.current && foreground())setNote('Photo review unavailable.');}
      finally{if(epoch===handoffEpoch.current){contactBusy.current=false;if(live.current)setHandoffPending(false);}}
    },!launcher.openAgentMediaEntry)}
    {btn('Discard photo command',()=>{clear();setNote('Photo command discarded.');})}
  </View>;
  if(contact?.mode==='route') return <View style={[s.card,{backgroundColor:colors.paper,borderColor:colors.border}]}>
    <Text accessibilityRole="header" style={[s.heading,{color:colors.text}]}>Google Maps route preview</Text>
    <Text style={{color:colors.text}}>From: {contact.origin}{'\n'}To: {contact.destination}</Text>
    <Text style={{color:colors.muted}}>Review the two public places before opening Maps. Arrow doesn’t read your location or start navigation.</Text>
    {btn('Review route with Google Maps',async()=>{
      if(!foreground()||contactCurrent.current!==contact||contactBusy.current||!launcher.reviewDeviceIntent)return;
      const epoch=++handoffEpoch.current;contactBusy.current=true;setHandoffPending(true);contactCurrent.current=null;setContact(null);setDraft('');
      try{
        const result=await launcher.reviewDeviceIntent('OPEN_MAPS','com.google.android.apps.maps',{origin:contact.origin,destination:contact.destination});
        if(epoch===handoffEpoch.current && foreground())setNote(result.status==='EXECUTED_UNVERIFIED'?'Android accepted the route preview request. Check the route in Maps.':
          result.status==='CANCELLED'?'Route preview cancelled.':'No route handoff confirmed. A supported preinstalled Maps app is required.');
      }catch{if(epoch===handoffEpoch.current && foreground())setNote('No route handoff confirmed.');}
      finally{if(epoch===handoffEpoch.current){contactBusy.current=false;if(live.current)setHandoffPending(false);}}
    },!launcher.reviewDeviceIntent)}
    {btn('Discard route',()=>{clear();setNote('Route discarded.');})}
  </View>;
  if(contact) return <View style={[s.card,{backgroundColor:colors.paper,borderColor:colors.border}]}>
    <Text accessibilityRole="header" style={[s.heading,{color:colors.text}]}>{contact.mode==='sms'?'Review SMS draft':'Prepare dialer'}</Text>
    <Text style={{color:colors.text}}>Choose {contact.contact} yourself in Android’s picker. Arrow does not look up or guess a number.</Text>
    {contact.mode==='sms' && <Text style={{color:colors.text}}>Message: {contact.text}</Text>}
    <Text style={{color:colors.muted}}>Next, check the exact number and destination. Arrow will not send a message or place a call.</Text>
    {btn('Choose one contact',async()=>{
      if(!foreground()||contactCurrent.current!==contact||contactBusy.current||!launcher.reviewPickedContactHandoff)return;
      const epoch=++handoffEpoch.current;contactBusy.current=true;setHandoffPending(true);contactCurrent.current=null;setContact(null);setDraft('');
      try{
        const status=await launcher.reviewPickedContactHandoff(contact.mode,contact.text);
        if(epoch===handoffEpoch.current && foreground())setNote(status==='EXECUTED_UNVERIFIED'?'Android accepted the handoff. No call or send was performed by Arrow.':
          status==='CANCELLED'?'Cancelled. Nothing was sent or dialed.':'No handoff confirmed. Check your default app and try again if needed.');
      }catch{if(epoch===handoffEpoch.current && foreground())setNote('Contact handoff unavailable. Nothing was sent or dialed.');}
      finally{if(epoch===handoffEpoch.current){contactBusy.current=false;if(live.current)setHandoffPending(false);}}
    },!launcher.reviewPickedContactHandoff)}
    {btn('Discard draft',()=>{clear();setNote('Draft discarded.');})}
  </View>;
  return <View style={[s.card, { backgroundColor: colors.paper, borderColor: colors.border }]}>
    <Text accessibilityRole="header" style={[s.heading, { color: colors.text }]}>Control this phone</Text>
    <Text style={[s.body, { color: colors.muted }]}>Say “camera kholo” or “open camera”, review the destination, then tap to open. No pairing required.</Text>
    {btn(expanded ? 'Close phone commands' : 'Open phone commands', () => {
      if (expanded) { open.current = false; ++pick.current; waitingPicker.current = false; setPicking(false); clear(); setSelection(null); }
      setExpanded(!expanded);
    })}
    {expanded && <>
      <Text style={[s.body, { color: colors.muted }]}>Open Camera, Video camera, Settings, Bluetooth, Wi-Fi, Display settings, Battery saver, YouTube or Calculator. For another app, choose its launcher first.</Text>
      {btn(selection ? 'Choose a different app' : 'Choose an installed app', () => void chooseApp(), busy)}
      {selection && <Text selectable style={{ color: colors.text }}>Selected: {selection.label} ({selection.packageName}). Say “open selected app” or “open selected app info”.</Text>}
      <Text style={{color:colors.muted}}>For a guided change, try “turn on battery saver”, “screen timeout 2 minutes” or “बैटरी सेवर चालू करो”.</Text>
      <Text style={{color:colors.muted}}>Try “Chrome mein Delhi ka weather search karo”, “Draft an SMS to Rahul saying I am late”, or “Open the dialer for Rahul”. You select the contact yourself.</Text>
      <Text style={{color:colors.muted}}>For directions, try “Show directions from India Gate to Lotus Temple”.</Text>
      <TextInput accessibilityLabel="Local phone command" value={draft} editable={!busy} maxLength={PHONE_COMMAND_LIMIT}
        onChangeText={v => { dispatch({ type: 'invalidate' }); setNote(''); setSearch(null); setDraft(v); }}
        placeholder="open camera" placeholderTextColor={colors.muted} autoCorrect={false} returnKeyType="done"
        style={[s.input, { color: colors.text, borderColor: colors.border, backgroundColor: colors.surface }]} />
      {speech ? <View style={s.row}>
        {btn(lang === 'en-IN' ? 'Voice language: English • switch to Hindi' : 'Voice language: हिन्दी • switch to English',
          () => { dispatch({ type: 'invalidate' }); setLang(lang === 'en-IN' ? 'hi-IN' : 'en-IN'); }, busy)}
        {mic === 'off' ? btn('Speak command', () => void record(), busy, true) : <>
          {mic === 'listening' && btn('Finish command', () => void finish())}
          {btn('Cancel recording', () => { cancelVoice(); setNote('Recording canceled.'); })}
        </>}
      </View> : <Text style={[s.body, { color: colors.muted }]}>Type a command here. Offline speech needs Android 13+ and an installed language.</Text>}
      {mic !== 'off' && <Text accessibilityLiveRegion="polite" style={{ color: colors.text }}>{mic === 'listening' ? 'Listening on this phone…' : mic === 'starting' ? 'Preparing on-device microphone…' : 'Processing locally…'}</Text>}
      {filter ? btn('Find “'+filter+'” on this phone',()=>void chooseApp(filter),busy)
        :btn('Preview command', () => void prepare(draft), busy || !draft.trim())}
      {!!launcher.previewYouTubeSearch && <>
        {search === null ? <View style={s.row}>
          {btn('Prepare YouTube search', () => {
            dispatch({ type: 'invalidate' }); setNote(''); setProvider('YouTube'); setSearch('');
          }, busy)}
          {!!launcher.previewChromeSearch && btn('Prepare Chrome search', () => {
            dispatch({ type: 'invalidate' }); setNote(''); setProvider('Chrome'); setSearch('');
          }, busy)}
        </View> : <View style={[s.card, {borderColor: colors.border, backgroundColor: colors.surface}]}>
          <Text style={[s.body, {color: colors.text}]}>Search draft (local only). Check spelling before opening {provider}.</Text>
          <TextInput accessibilityLabel={provider+' search words'} value={search} maxLength={YOUTUBE_QUERY_LIMIT} editable={!busy}
            onChangeText={v=>{dispatch({type:'invalidate'});setNote('');setSearch(v);}}
            placeholder="Search words" placeholderTextColor={colors.muted} autoCorrect={false}
            style={[s.input,{color:colors.text,borderColor:colors.border,backgroundColor:colors.paper}]}/>
          <View style={s.row}>{btn('Preview '+provider+' search', () => {
            const command=makeSearch(search);
            if (command) void resolveCommand(command);
          }, busy || !makeSearch(search))}
          {btn('Discard search draft', () => {dispatch({type:'invalidate'});setSearch(null);setDraft('');setNote('Search discarded.');},busy)}</View>
        </View>}
      </>}
      {review.phase === 'resolving' && <Text accessibilityLiveRegion="polite" style={{ color: colors.text }}>Resolving Android destination…</Text>}
      {review.phase === 'review' && <View style={[s.card, { borderColor: colors.border, backgroundColor: colors.surface }]}>
        <Text accessibilityLiveRegion="polite" style={[s.heading, { color: colors.text }]}>{review.command.title}</Text>
        {review.command.query !== undefined && <Text selectable style={[s.body,{color:colors.text}]}>Exact search: {review.command.query}</Text>}
        <Text style={[s.body, { color: colors.text }]}>{review.command.effect}</Text>
        <Text selectable style={{ color: colors.muted }}>Reviewed app: {review.preview.label} ({review.preview.packageName})</Text>
        <View style={s.row}>{btn(review.command.query !== undefined ? 'Open search in '+provider : 'Confirm and open', () => void confirm(), false, true)}
          {btn('Cancel preview', () => { dispatch({ type: 'invalidate' }); setNote('Canceled. Nothing opened.'); })}</View>
      </View>}
      {review.phase === 'opening' && <Text accessibilityLiveRegion="polite" style={{ color: colors.text }}>Asking Android to open…</Text>}
      {review.phase === 'accepted' && <Text accessibilityLiveRegion="polite" style={{ color: colors.text }}>Android accepted the request. Arrow did not inspect the other app.</Text>}
      {review.phase === 'unavailable' && <Text accessibilityLiveRegion="polite" style={{ color: colors.error }}>No current, unambiguous destination. Try selecting the app or requesting a fresh preview.</Text>}
      {!!note && <Text accessibilityLiveRegion="polite" style={[s.body, { color: colors.muted }]}>{note}</Text>}
    </>}
  </View>;
}
const s = StyleSheet.create({
  card: { padding: 16, gap: 9, borderWidth: 1, borderRadius: 18 }, heading: { fontSize: 18, fontWeight: '700' },
  body: { fontSize: 15, lineHeight: 21 }, row: { flexDirection: 'row', flexWrap: 'wrap', gap: 8 },
  input: { borderWidth: 1, borderRadius: 12, padding: 12, minHeight: 48, fontSize: 16 },
  button: { minHeight: 48, padding: 12, borderRadius: 12, alignSelf: 'flex-start', justifyContent: 'center' },
  buttonText: { fontWeight: '700', textAlign: 'center', fontSize: 15 },
});
