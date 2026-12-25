import { HandsFree } from './HandsFree';
import { useAssistantStopParticipant, useIslandActivity } from './ActivityIsland';
import { useEffect, useMemo, useRef, useState, type ComponentRef } from 'react';
import { requireOptionalNativeModule } from 'expo';
import {
  ActivityIndicator, Alert, AppState, Platform, Pressable, ScrollView, StyleSheet, Text, TextInput, View,
} from 'react-native';

import {
  ASSISTANT_PROVIDERS, ASSISTANT_PROVIDER_LABELS, AssistantProviderUnavailableError,
  assistantChatEndpoint, streamAssistantChat, type AssistantMessage, type AssistantProvider,
} from './assistantTransport';
import { ApprovedActions } from './ApprovedActions';
import { AssistantVoice, type VoiceControls } from './AssistantVoice';
import type { VoiceReplyCompletion } from './foregroundVoiceSession';
import { PromptSkills } from './PromptSkills';
import { chatPresentation } from './chatPresentation';
import { ConversationArchive } from './ConversationArchive';
import { prepareArchiveMessages, type ArchiveRow } from './conversationArchiveCore';
import { TaskPlanner } from './TaskPlanner';
import { ManualAppShortcuts } from './ManualAppShortcuts';
import { RelayConnectionTest } from './RelayConnectionTest';
import { DirectTextModel } from './DirectTextModel';
import { TextAttachmentPanel } from './TextAttachmentPanel';
import { ReadingCardAction } from './ReadingCardAction';
import { useArrowTheme } from './arrowTheme';
import { dark, light } from './productPalette';
import { recordAssistantLocalActivity } from './AssistantLocalData';

const clipboard = Platform.OS === 'android'
  ? requireOptionalNativeModule<{ copyPlainText(text: string): Promise<void> }>('ArrowChatClipboard') : null;

type Relay = { endpoint: string; token: string; provider: AssistantProvider };
type ReplyState = 'streaming' | 'complete' | 'stopped' | 'failed';
type ChatEntry = AssistantMessage & { id: number; state: ReplyState };
type Request = { controller: AbortController; reply: number; timer: ReturnType<typeof setTimeout> };

function Action({ title, onPress, disabled = false, primary = false }: {
  title: string; onPress: () => void; disabled?: boolean; primary?: boolean;
}) {
  const { styles } = useChatTheme();
  return (
    <Pressable accessibilityRole="button" accessibilityState={{ disabled }} disabled={disabled} onPress={onPress}
      style={({ pressed }) => [styles.button, primary && styles.primary, pressed && styles.pressed, disabled && styles.disabled]}>
      <Text style={[styles.buttonText, primary && styles.primaryText]}>{title}</Text>
    </Pressable>
  );
}

function relaySettings(value: string, token: string, provider: AssistantProvider, prior: Relay | null): Relay {
  const endpoint = assistantChatEndpoint(value);
  const secret = token.trim() || (prior?.endpoint === endpoint ? prior.token : '');
  if (!/^[A-Za-z0-9_-]{32,128}$/.test(secret) ||
    /^(?:sk-|AIza[A-Za-z0-9_-]{35}$|gh[pousr]_|github_pat_)/.test(secret))
    throw new Error('Enter the relay access token, not a model API key.');
  return { endpoint, token: secret, provider };
}

function MessageBody({ content, format, onCopyCode }: {
  content: string; format: boolean; onCopyCode?: (text: string) => void;
}) {
  const { styles } = useChatTheme();
  // User messages remain verbatim; model formatting never enables links, HTML
  // or model-controlled actions. Native selection remains available as a fallback.
  const sections = useMemo(() => format ? chatPresentation(content) : [], [content, format]);
  if (!format) return <Text selectable style={styles.messageText}>{content}</Text>;
  return (
    <View style={styles.messageBody}>
      {sections.map((section, i) => section.kind === 'code'
        ? <View key={i} style={styles.codePanel}>
            {!!section.language && <Text style={styles.codeLanguage}>{section.language}</Text>}
            <Text selectable style={[styles.messageText, styles.code]}>{section.text}</Text>
            {onCopyCode && section.text.trim().length > 0
              && <Action title="Copy code" onPress={() => onCopyCode(section.text)} />}
          </View>
        : <Text key={i} selectable accessibilityRole={section.kind === 'heading' ? 'header' : undefined}
            style={[styles.messageText, section.kind === 'heading' && styles.messageHeading]}>
            {section.text}
          </Text>)}
    </View>
  );
}

function boundedConversation(entries: ChatEntry[]): AssistantMessage[] {
  const newestFirst: AssistantMessage[] = [];
  let remaining = 24_000;
  for (let i = entries.length - 1; i >= 0 && newestFirst.length < 24; i--) {
    const entry = entries[i];
    if (entry.state !== 'complete' || !entry.content.trim()) continue;
    const points = Array.from(entry.content);
    const size = Math.min(remaining, 4_000, points.length);
    if (size === 0) break;
    newestFirst.push({ role: entry.role, content: points.slice(0, size).join('') });
    remaining -= size;
  }
  return newestFirst.reverse();
}

export function AssistantChat({ active, attachmentScope = false, externalDraft, hideSkillShelf, onReveal, onExternalDraftConsumed }: {
  active: boolean;
  attachmentScope?: boolean;
  externalDraft?: { id: number; text: string };
  hideSkillShelf?: boolean;
  onReveal?:(view:ComponentRef<typeof View>)=>void;
  onExternalDraftConsumed?: () => void;
}) {
  const { color, styles } = useChatTheme();
  const [relay, setRelay] = useState<Relay | null>(null);
  const [editingSettings, setEditingSettings] = useState(false);
  const [endpoint, setEndpoint] = useState('');
  const [token, setToken] = useState('');
  const [pendingProvider, setPendingProvider] = useState<AssistantProvider>('openai');
  const [entries, setEntries] = useState<ChatEntry[]>([]);
  const [draft, setDraft] = useState('');
  const [loadedSkill, setLoadedSkill] = useState(false);
  const [editingEntry, setEditingEntry] = useState<number | null>(null);
  const [search, setSearch] = useState('');
  const [searching, setSearching] = useState(false);
  const [working, setWorking] = useState(false);
  const [completedVoiceReply, setCompletedVoiceReply] = useState<VoiceReplyCompletion | null>(null);
  const [notice, setNotice] = useState('');
  const [error, setError] = useState('');
  const sequence = useRef(0);
  const clipboardEvent = useRef(0);
  const recentExternalDraft = useRef<number | null>(null);
  const voice = useRef<VoiceControls | null>(null);
  const taskSection=useRef<ComponentRef<typeof View> | null>(null);
  const messageSection=useRef<ComponentRef<typeof View> | null>(null);
  const composer = useRef<ComponentRef<typeof TextInput> | null>(null);
  const operation = useRef<Request | null>(null);
  const mounted = useRef(true);
  const history = useRef<ComponentRef<typeof ScrollView> | null>(null);
  const followReply = useRef(true);
  const composerState = useRef({ active, draft, editingEntry, editingSettings, working, entries, relay });
  composerState.current = { active, draft, editingEntry, editingSettings, working, entries, relay };

  const [outcome,setOutcome]=useState<'stopped'|'failed'|'done'|null>(null);
  useEffect(()=>{if(!active)setOutcome(null);},[active]);
  useAssistantStopParticipant(active,()=>stop());
  useIslandActivity(!active?null:working?(entries.at(-1)?.content?'replying':'waiting'):outcome,
    working?()=>stop():undefined,undefined,undefined,false);

  function stop(text = 'Reply stopped.') {
    const request = operation.current;
    if (!request) return;
    operation.current = null;
    clearTimeout(request.timer);
    request.controller.abort();
    void recordAssistantLocalActivity('chat', 'cancelled');
    if (mounted.current) {
      setEntries((items) => items.map((entry) => entry.id === request.reply ? { ...entry, state: 'stopped' } : entry));
      setWorking(false);
      setOutcome('stopped');
      setNotice(text);
    }
  }

  useEffect(() => {
    mounted.current = true;
    const listener = AppState.addEventListener('change', (state) => {
      if (state !== 'active') stop('Reply stopped when Arrow left the foreground.');
    });
    const blur = Platform.OS === 'android' ? AppState.addEventListener('blur', () => stop('Reply stopped when Arrow lost focus.')) : null;
    return () => {
      mounted.current = false;
      listener.remove();
      blur?.remove();
      stop();
    };
  }, []);

  useEffect(() => {
    if (!active) {
      clipboardEvent.current++;
      stop('Reply stopped when you switched modes.');
    }
  }, [active]);

  function clearChat() {
    clipboardEvent.current++;
    voice.current?.closeConversation();
    stop();
    setCompletedVoiceReply(null);
    setEntries([]);
    setDraft('');
    setLoadedSkill(false);
    setSearch('');
    setSearching(false);
    setEditingEntry(null);
    setError('');
    setNotice('Open conversation cleared. Saved copies are managed separately.');
  }

  async function copyText(text: string, kind: 'Message' | 'Code') {
    if (!clipboard || !composerState.current.active || AppState.currentState !== 'active') return;
    const request = ++clipboardEvent.current;
    let success = false;
    try {
      await clipboard.copyPlainText(text);
      success = true;
    } catch {
      // Do not surface native exception details alongside private chat.
    }
    if (mounted.current && clipboardEvent.current === request && composerState.current.active
      && AppState.currentState === 'active') {
      setNotice(success ? kind + ' copied to the Android clipboard.' : 'Couldn’t copy. You can select the text instead.');
    }
  }

  function dismissSettings() {
    setEditingSettings(false);
    setEndpoint('');
    setToken('');
    setPendingProvider('openai');
    setError('');
  }

  function configure() {
    voice.current?.stop();
    stop();
    setEndpoint(relay?.endpoint ?? '');
    setToken('');
    setPendingProvider(relay?.provider ?? 'openai');
    setError('');
    setNotice('');
    setEditingSettings(true);
  }

  function applySettings() {
    try {
      const next = relaySettings(endpoint, token, pendingProvider, relay);
      const changed = !relay || relay.endpoint !== next.endpoint
        || relay.provider !== next.provider || relay.token !== next.token;
      // Neither history nor an unsent draft can silently move to a different destination, account or provider.
      if (changed) clearChat();
      setRelay(next);
      dismissSettings();
      setNotice(changed && relay
        ? 'Relay settings saved. This chat and draft were cleared. Nothing was sent.'
        : 'Relay settings saved for this app session. Nothing was sent.');
    } catch (failure) {
      setError(failure instanceof Error ? failure.message : 'Check your relay settings.');
    }
  }

  function forgetRelay() {
    clearChat();
    setRelay(null);
    dismissSettings();
    setNotice('Relay settings and conversation cleared.');
  }

  async function sendConversation(input: ChatEntry[]) {
    if (!active || !relay || editingSettings || operation.current || !mounted.current || AppState.currentState !== 'active') return;
    const messages = boundedConversation(input);
    if (messages[messages.length - 1]?.role !== 'user') return;
    voice.current?.stop();
    const reply = ++sequence.current;
    const voiceTicket = voice.current?.armReply(reply) ?? null;
    setCompletedVoiceReply(null);
    const controller = new AbortController();
    const request: Request = {
      controller, reply,
      timer: setTimeout(() => stop('Reply timed out and stopped. You can try again.'), 60_000),
    };
    operation.current = request;
    void recordAssistantLocalActivity('chat', 'opened');
    followReply.current = true;
    setOutcome(null);
    setWorking(true);
    setNotice('Waiting for Arrow…');
    setError('');
    setEntries([...input.slice(-47), { id: reply, role: 'assistant', content: '', state: 'streaming' }]);
    try {
      const content = await streamAssistantChat({
        endpoint: relay.endpoint, token: relay.token, provider: relay.provider, messages, signal: controller.signal,
        onDelta: (delta) => {
          if (operation.current !== request || !mounted.current || controller.signal.aborted) return;
          setEntries((items) => items.map((entry) => entry.id === reply
            ? { ...entry, content: entry.content + delta } : entry));
        },
      });
      if (operation.current !== request || !mounted.current || controller.signal.aborted) return;
      setEntries((items) => items.map((entry) => entry.id === reply
        ? { ...entry, content, state: 'complete' } : entry));
      if (voiceTicket) setCompletedVoiceReply({ ticket: voiceTicket, text: content });
      setOutcome('done');
      setNotice('Reply complete.');
      void recordAssistantLocalActivity('chat', 'completed');
    } catch (failure) {
      if (operation.current !== request || !mounted.current || controller.signal.aborted) return;
      setEntries((items) => items.map((entry) => entry.id === reply ? { ...entry, state: 'failed' } : entry));
      setNotice('');
      setOutcome('failed');
      void recordAssistantLocalActivity('chat', 'failed');
      setError(failure instanceof AssistantProviderUnavailableError
        ? failure.message
        : 'Arrow couldn’t finish the reply. Check the relay connection and access token, then try again.');
    } finally {
      clearTimeout(request.timer);
      if (operation.current === request) {
        operation.current = null;
        if (mounted.current) setWorking(false);
      }
    }
  }

  function sendDraft() {
    const question = draft.trim();
    if (!question || !active || !relay || editingSettings || operation.current || AppState.currentState !== 'active') return;
    const editIndex = editingEntry === null ? -1 : entries.findIndex((entry) => entry.id === editingEntry);
    const preceding = editIndex >= 0 ? entries.slice(0, editIndex) : entries;
    void sendConversation([...preceding, { id: ++sequence.current, role: 'user', content: question, state: 'complete' }]);
    setDraft('');
    setLoadedSkill(false);
    setEditingEntry(null);
    setSearch('');
    setSearching(false);
  }

  function regenerate() {
    const lastUser = entries.findLastIndex((entry) => entry.role === 'user');
    if (lastUser < 0 || operation.current) return;
    void sendConversation(entries.slice(0, lastUser + 1));
    setSearch('');
    setSearching(false);
  }

  function askToClear() {
    voice.current?.stop();
    Alert.alert('Clear conversation?', 'This clears the open chat without deleting saved snapshots. It can’t recall requests already sent to your relay.', [
      { text: 'Keep conversation', style: 'cancel' },
      { text: 'Clear', style: 'destructive', onPress: clearChat },
    ]);
  }

  function useSkillDraft(prompt: string) {
    const before = composerState.current;
    if (!before.active || before.editingSettings || before.working || operation.current || AppState.currentState !== 'active') return;
    const replace = () => {
      const current = composerState.current;
      if (!current.active || current.draft !== before.draft || current.editingEntry !== before.editingEntry
        || current.editingSettings || current.working || operation.current || AppState.currentState !== 'active') return;
      voice.current?.stop();
      setDraft(prompt);
      setLoadedSkill(true);
      setEditingEntry(null);
      setSearch('');
      setSearching(false);
      setNotice('Prompt loaded as a draft. Fill in any placeholders and review before sending.');
      // Wait for the Chat tab and the populated text field to lay out.
      requestAnimationFrame(()=>{
        const next=composerState.current;
        if(!mounted.current||!next.active||next.editingSettings||next.draft!==prompt||AppState.currentState!=='active')return;
        if(messageSection.current)onReveal?.(messageSection.current);
        composer.current?.focus();
      });
    };
    if (before.draft.trim() || before.editingEntry !== null) {
      Alert.alert('Replace draft?', 'Using this prompt replaces the current unsent draft. Nothing will be sent.', [
        { text: 'Keep draft', style: 'cancel' }, { text: 'Replace draft', onPress: replace },
      ]);
    } else replace();
  }

  useEffect(() => {
    if (!externalDraft || recentExternalDraft.current === externalDraft.id || !active || editingSettings ||
      working || AppState.currentState !== 'active' || operation.current) return;
    recentExternalDraft.current = externalDraft.id;
    useSkillDraft(externalDraft.text);
    onExternalDraftConsumed?.();
  }, [active, editingSettings, working, externalDraft, onExternalDraftConsumed]);

  function loadArchived(row: ArchiveRow): boolean {
    const before = composerState.current;
    if (!before.active || before.editingSettings || before.working || operation.current || AppState.currentState !== 'active') return false;
    const destination = before.relay
      ? `A later Send can include these messages in context for ${ASSISTANT_PROVIDER_LABELS[before.relay.provider]} via ${before.relay.endpoint}.`
      : 'There is no configured relay. Configuring one clears the open chat; you can choose to load the snapshot again afterward.';
    Alert.alert('Load saved messages?', `This replaces your open conversation and unsent draft. Nothing is sent now. ${destination}`, [
      { text: 'Keep current chat', style: 'cancel' },
      { text: 'Load messages', onPress: () => {
        const next = composerState.current;
        if (!next.active || next.editingSettings || next.working || operation.current || AppState.currentState !== 'active'
          || before.entries !== next.entries || before.relay !== next.relay || before.draft !== next.draft
          || before.editingEntry !== next.editingEntry) return;
        clearChat();
        setEntries(row.messages.map((message) => ({ ...message, id: ++sequence.current, state: 'complete' })));
        setNotice('Saved messages loaded into the open chat. Nothing was sent.');
      } },
    ]);
    return true;
  }

  const lastSpokenReply = entries.findLast((entry) => entry.role === 'assistant' && entry.state === 'complete')?.content ?? '';
  const q = search.trim().toLocaleLowerCase();
  const visible = q ? entries.filter((entry) => entry.content.toLocaleLowerCase().includes(q)) : entries;
  return (
    <View style={styles.section}>
      <Text accessibilityRole="header" style={styles.heading}>Ask Arrow</Text>
      <Text style={styles.body}>Chat on this phone in English, Hindi or Hinglish. No PC pairing needed.</Text>
      {onReveal&&!editingSettings&&<View style={styles.row}>
        <Action title="Go to message" onPress={()=>{if(active&&messageSection.current)onReveal(messageSection.current);}}/>
        <Action title="Go to phone tasks" onPress={()=>{if(active&&taskSection.current)onReveal(taskSection.current);}}/>
      </View>}
      <View style={styles.panel}>
        <Text style={styles.label}>{relay ? 'Configured relay' : 'Set up a trusted relay'}</Text>
        <Text style={styles.body}>{relay
          ? 'Send passes the message and recent chat to your relay for the selected provider. No screen or PC context is sent.'
          : 'Use your own HTTPS Arrow relay and its access token. Never paste a model API key here.'}</Text>
        {relay && (
          <Text selectable style={styles.destination}>{ASSISTANT_PROVIDER_LABELS[relay.provider]} via {relay.endpoint}</Text>
        )}
        {!editingSettings && <Action title={relay ? 'Relay settings' : 'Configure relay'} onPress={configure} />}
        {relay && <RelayConnectionTest active={active && !editingSettings && !working} relay={relay} />}
        {editingSettings && (
          <View style={styles.section}>
            <Text style={styles.body}>Settings live only in this session. Saving a different provider, relay or token clears this chat and draft. Provider API keys belong on the relay.</Text>
            <View accessibilityRole="radiogroup" accessibilityLabel="Chat provider" style={styles.row}>
              {ASSISTANT_PROVIDERS.map(provider => (
                <Pressable key={provider} accessibilityRole="radio"
                  accessibilityState={{ checked: provider === pendingProvider }}
                  onPress={() => setPendingProvider(provider)}
                  style={({ pressed }) => [
                    styles.button, provider === pendingProvider && styles.primary, pressed && styles.pressed,
                  ]}>
                  <Text style={[styles.buttonText, provider === pendingProvider && styles.primaryText]}>
                    {ASSISTANT_PROVIDER_LABELS[provider]}
                  </Text>
                </Pressable>
              ))}
            </View>
            <TextInput accessibilityLabel="HTTPS chat relay URL" autoCapitalize="none" autoCorrect={false}
              autoComplete="off" importantForAutofill="no" keyboardType="url" maxLength={512}
              placeholder="https://your-relay.example" placeholderTextColor={color.muted} style={styles.input}
              value={endpoint} onChangeText={setEndpoint} />
            <TextInput accessibilityLabel="Relay access token" autoCapitalize="none" autoCorrect={false}
              autoComplete="off" importantForAutofill="no" secureTextEntry maxLength={128}
              placeholder={relay ? 'Leave blank for the same relay' : 'Relay access token'}
              placeholderTextColor={color.muted} style={styles.input}
              value={token} onChangeText={setToken} />
            <View style={styles.row}>
              <Action title="Save relay" primary onPress={applySettings} />
              <Action title="Cancel settings" onPress={dismissSettings} />
              {relay && <Action title="Forget relay" onPress={forgetRelay} />}
            </View>
          </View>
        )}
      </View>
      <DirectTextModel active={active && !editingSettings && !working} />
      <View style={styles.panel}>
        <View style={styles.row}>
          {entries.length > 0 && <>
            <Action title={searching ? 'Close search' : 'Search chat'} onPress={() => {
              if (searching) setSearch('');
              setSearching(!searching);
            }} />
            <Action title="Clear chat" onPress={askToClear} />
          </>}
        </View>
        {searching && <TextInput accessibilityLabel="Search this conversation" autoCorrect={false} maxLength={160}
          placeholder="Search this chat" placeholderTextColor={color.muted} style={styles.input}
          value={search} onChangeText={setSearch} />}
        {q.length > 0 && !visible.length && <Text style={styles.body}>No matching messages.</Text>}
        {!!visible.length && <ScrollView ref={history} nestedScrollEnabled keyboardShouldPersistTaps="handled"
          scrollEventThrottle={30} style={styles.history} contentContainerStyle={styles.historyContent}
          onScroll={({ nativeEvent: e }) => {
            followReply.current = e.contentSize.height - e.layoutMeasurement.height - e.contentOffset.y < 40;
          }}
          onContentSizeChange={() => { if (followReply.current && !searching) history.current?.scrollToEnd({ animated: false }); }}>
        {visible.map((entry) => (
          <View key={entry.id} style={[styles.message, entry.role === 'user' && styles.userMessage]}>
            <Text style={styles.label}>{entry.role === 'user' ? 'You' : 'Arrow'}</Text>
            {entry.content ? <MessageBody content={entry.content} format={entry.role === 'assistant'}
              onCopyCode={clipboard && active && !editingSettings && !working && entry.state !== 'streaming'
                ? (code) => void copyText(code, 'Code') : undefined} />
              : entry.state === 'streaming' ? <ActivityIndicator color={color.accent} accessibilityLabel="Waiting for reply" />
              : <Text style={styles.body}>No reply text.</Text>}
            {entry.role === 'assistant' && entry.state === 'complete' && <ReadingCardAction id={entry.id} text={entry.content} active={active && !editingSettings && !working} />}
            {entry.state === 'stopped' && <Text style={styles.body}>Stopped · partial reply</Text>}
            {entry.state === 'failed' && <Text style={styles.body}>Couldn’t finish reply</Text>}
            {(!working && (entry.role === 'user' || (!!clipboard && !!entry.content.trim()))) && <View style={styles.row}>
              {!!clipboard && active && !editingSettings && !!entry.content.trim()
                && <Action title="Copy message" onPress={() => void copyText(entry.content, 'Message')} />}
              {entry.role === 'user' && <Action title="Edit message" disabled={editingSettings} onPress={() => {
                setEditingEntry(entry.id);
                setDraft(entry.content);
                setLoadedSkill(false);
                setSearching(false);
                setSearch('');
              }} />}
            </View>}
          </View>
        ))}
        </ScrollView>}
        {editingEntry !== null && <Text style={styles.body}>Sending this edit starts again from that message.</Text>}
        <TextAttachmentPanel active={active && !editingSettings && !working} scope={attachmentScope && !editingSettings && !working}
          relay={relay} history={entries} draft={draft} onDraft={useSkillDraft} />
        <View ref={messageSection} collapsable={false}>
          <TextInput ref={composer} testID="arrow-chat-composer" accessibilityLabel="Message for Arrow" editable={!editingSettings} multiline maxLength={4_000}
            placeholder={relay ? 'Ask anything…' : 'Draft a message here; configure a relay to send'} placeholderTextColor={color.muted}
            style={[styles.input, styles.composer]} value={draft} onChangeText={(text) => { setDraft(text); setLoadedSkill(false); }} />
        </View>
        <HandsFree active={active && !editingSettings && !working} relay={relay} retainLocalDraft={attachmentScope && !editingSettings} beforeStart={()=>voice.current?.closeConversation()}/>
        <AssistantVoice active={active && !editingSettings && !working} sessionAllowed={active && !editingSettings}
          reply={lastSpokenReply} completedReply={completedVoiceReply} ref={voice}
          onStopConversation={() => { setCompletedVoiceReply(null); stop('Voice conversation and reply stopped.'); }}
          onTranscript={(text) => setDraft((existing) => {
            const next = existing.trimEnd() ? existing.trimEnd() + ' ' + text : text;
            return next.slice(0, 4_000).replace(/[\uD800-\uDBFF]$/u, '');
          })} />
        {relay && !editingSettings && (
          <Text style={styles.body}>Send to {ASSISTANT_PROVIDER_LABELS[relay.provider]} via {relay.endpoint}</Text>
        )}
        <View style={styles.row}>
          {working ? <Action title="Stop reply" onPress={() => stop()} /> : <>
            <Action title={editingEntry === null ? 'Send message' : 'Send edit'} primary
              disabled={!draft.trim() || !relay || editingSettings} onPress={sendDraft} />
            {editingEntry !== null ? <Action title="Cancel edit" onPress={() => { setEditingEntry(null); setDraft(''); setLoadedSkill(false); }} />
              : entries.length > 0 && <Action title="Regenerate last reply" disabled={!relay || editingSettings} onPress={regenerate} />}
          </>}
        </View>
        {!!notice && <Text accessibilityLiveRegion="polite" style={styles.body}>{notice}</Text>}
      </View>
      {!!error && <Text accessibilityLiveRegion="polite" style={styles.error}>{error}</Text>}
      <ConversationArchive active={active && !editingSettings} canSave={!editingSettings && !working && entries.some((entry) => entry.state === 'complete')}
        canLoad={!editingSettings && !working} snapshot={() => prepareArchiveMessages(entries, relay?.token)}
        hasActiveCredential={(text) => !!relay?.token && text.includes(relay.token)} onLoad={loadArchived} />
      {!hideSkillShelf && <PromptSkills active={active} canLoad={!editingSettings && !working} onLoadDraft={useSkillDraft} />}
      <View ref={taskSection} collapsable={false}>
        <TaskPlanner active={active && !editingSettings} relay={relay} />
      </View>
      <ManualAppShortcuts active={active && !editingSettings} />
      <ApprovedActions active={active} draft={loadedSkill ? undefined : draft} />
    </View>
  );
}

const chatStyles = (color: typeof light) => StyleSheet.create({
  section: { gap: 10 },
  heading: { color: color.navy, fontSize: 30, fontWeight: '800' },
  panel: { borderColor: color.border, borderWidth: 1, borderRadius: 20, backgroundColor: color.paper, padding: 16, gap: 10 },
  label: { color: color.text, fontSize: 15, fontWeight: '700' },
  body: { color: color.muted, fontSize: 14, lineHeight: 21 },
  destination: { color: color.navy, fontSize: 13 },
  button: { minHeight: 46, alignItems: 'center', justifyContent: 'center', borderRadius: 12, backgroundColor: color.soft, paddingHorizontal: 12, paddingVertical: 9 },
  primary: { backgroundColor: color.accent },
  buttonText: { color: color.navy, fontSize: 14, fontWeight: '700', textAlign: 'center' },
  primaryText: { color: color.onAccent },
  pressed: { opacity: 0.78 },
  disabled: { opacity: 0.45 },
  row: { flexDirection: 'row', flexWrap: 'wrap', gap: 8 },
  input: { minHeight: 48, padding: 12, borderColor: color.border, borderRadius: 12, borderWidth: 1, color: color.text, fontSize: 16 },
  composer: { minHeight: 76, maxHeight: 160, textAlignVertical: 'top' },
  message: { padding: 12, gap: 7, borderColor: color.border, borderWidth: 1, borderRadius: 12, backgroundColor: color.paper },
  userMessage: { backgroundColor: color.soft },
  messageText: { color: color.text, fontSize: 16, lineHeight: 23 },
  messageBody: { gap: 7 },
  messageHeading: { fontWeight: '800', fontSize: 17 },
  codePanel: { backgroundColor: color.soft, padding: 8, borderRadius: 8, gap: 4 },
  codeLanguage: { color: color.muted, fontSize: 13 },
  code: { fontFamily: 'monospace' },
  history: { maxHeight: 350 },
  historyContent: { gap: 8 },
  error: { color: color.error, fontSize: 15, lineHeight: 22 },
});

const lightChat = { color: light, styles: chatStyles(light) };
const darkChat = { color: dark, styles: chatStyles(dark) };
function useChatTheme() { return useArrowTheme().dark ? darkChat : lightChat; }
