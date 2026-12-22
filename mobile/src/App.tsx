import { PhoneCommands } from './PhoneCommands';
import { keyFormat } from './personalChat';
import * as Updates from 'expo-updates';
import { CameraView, useCameraPermissions } from 'expo-camera';
import { StatusBar } from 'expo-status-bar';
import { type ComponentRef, type ReactNode, useEffect, useMemo, useReducer, useRef, useState } from 'react';
import {
  AccessibilityInfo, ActivityIndicator, Alert, AppState, BackHandler, Image, Keyboard, KeyboardAvoidingView, Linking, Platform, Pressable,
  ScrollView, StyleSheet, Switch, Text, TextInput, View,
} from 'react-native';
import { SafeAreaProvider, SafeAreaView } from 'react-native-safe-area-context';

import { ask, clickTarget, ConnectionError, deleteDevice, loadDevice, pair, probe, saveDevice, transcribe } from './connection';
import { parsePairingLink } from './protocol';
import { createPcForegroundLease } from './pcForegroundLease';
import type { Device, Screen } from './protocol';
import { PushToTalk } from './PushToTalk';
import { deviceFixtureAvailable, openDeviceFixture, openPhoneGuide, phoneGuideAvailable } from './phoneGuide';
import { AssistantChat } from './AssistantChat';
import { OfflineCalculator } from './OfflineCalculator';
import { NanoLocalText } from './NanoLocalText';
import { PromptSkills } from './PromptSkills';
import { TeachingWhiteboard } from './TeachingWhiteboard';
import { SketchStudio } from './SketchStudio';
import { SystemShortcutOverlay, takeShortcutDestination } from './SystemShortcutOverlay';
import { BluetoothInspector } from './BluetoothInspector';
import { AssistantLocalData, loadAssistantLocalPreferences, recordAssistantLocalActivity } from './AssistantLocalData';
import { ArrowThemeProvider, themeChoices, useArrowTheme } from './arrowTheme';
import { HomeWorkspace } from './HomeWorkspace';
import { launcherDestination } from './homeWorkspaceCore';
import { FloatingArrowStage } from './FloatingArrow';
import { initialNavigation, nextNavigation, phoneInteractionActive, phoneTabs, type PhoneTab } from './arrowNavigation';

function useStyles() {
  const theme = useArrowTheme();
  const styles = useMemo(() => makeStyles(theme.colors), [theme.colors]);
  return { ...theme, styles, color: theme.colors };
}


type ConnectionStatus = 'unpaired' | 'checking' | 'connected' | 'offline' | 'expired' | 'disconnected';
type OperationKind = 'pair' | 'probe' | 'ask' | 'transcribe' | 'click';
type Operation = { controller: AbortController; kind: OperationKind; lease: number; timeout: ReturnType<typeof setTimeout> };
type ClickOffer = { target: string; label: string };

function Button({ title, onPress, secondary, disabled }: {
  title: string; onPress: () => void; secondary?: boolean; disabled?: boolean;
}) {
  const { styles } = useStyles();
  return (
    <Pressable
      accessibilityRole="button"
      accessibilityState={{ disabled }}
      disabled={disabled}
      onPress={onPress}
      style={({ pressed }) => [styles.button, secondary && styles.secondary, pressed && styles.pressed, disabled && styles.disabled]}
    >
      <Text style={[styles.buttonText, secondary && styles.secondaryText]}>{title}</Text>
    </Pressable>
  );
}

function AppUpdates() {
  const { styles } = useStyles();
  const { isUpdatePending, isUpdateAvailable, isChecking, isDownloading, downloadProgress } = Updates.useUpdates();
  const [message, setMessage] = useState('');
  const busy = useRef(false);

  async function check() {
    if (busy.current) return;
    busy.current = true;
    setMessage('');
    try {
      const result = await Updates.checkForUpdateAsync();
      if (!result.isAvailable && !result.isRollBackToEmbedded) setMessage('You’re up to date for this version of Arrow.');
    } catch {
      setMessage('Couldn’t check for updates. Check your connection and try again.');
    } finally {
      busy.current = false;
    }
  }

  useEffect(() => {
    if (Updates.isEnabled && !isUpdatePending && !isUpdateAvailable && !isChecking && !isDownloading) void check();
  }, []);

  async function download() {
    if (busy.current) return;
    busy.current = true;
    setMessage('');
    try {
      const result = await Updates.fetchUpdateAsync();
      if (!result.isNew && !result.isRollBackToEmbedded) setMessage('No newer update was downloaded.');
    } catch {
      setMessage('Download failed. You can keep using Arrow and try again.');
    } finally {
      busy.current = false;
    }
  }

  const working = isChecking || isDownloading;
  const title = isDownloading ? 'Downloading… ' + Math.round((downloadProgress ?? 0) * 100) + '%'
    : isChecking ? 'Checking…' : isUpdatePending ? 'Restart Arrow'
    : isUpdateAvailable ? 'Update available' : 'Check for updates';
  return (
    <View style={styles.panel}>
      <Text accessibilityRole="header" style={styles.label}>App updates</Text>
      <Text accessibilityLiveRegion="polite" style={styles.body}>
        {!Updates.isEnabled ? 'In-app updates aren’t enabled in this build.'
          : isUpdatePending ? 'Update downloaded. Restart now or reopen Arrow later. Save unfinished work first.'
          : message || (isUpdateAvailable ? 'Tap to download the latest compatible update.' : 'Check for fixes and new features.')}
      </Text>
      {Updates.isEnabled && <Text selectable style={styles.body}>
        {Updates.isEmbeddedLaunch ? 'Installed APK' : 'Update ' + Updates.updateId?.slice(0, 8)}
        {' · Runtime '}{Updates.runtimeVersion?.slice(0, 8)}
      </Text>}
      {Updates.isEnabled && <Button title={title} disabled={working} onPress={() => {
        if (isUpdatePending) {
          void Updates.reloadAsync().catch(() => Alert.alert('Update ready', 'Close Arrow completely and reopen it to finish.'));
        } else if (isUpdateAvailable) void download();
        else void check();
      }} />}
    </View>
  );
}

function ScreenPreview({ screen, click, disabled }: { screen: Screen; click?: () => void; disabled: boolean }) {
  const { styles } = useStyles();
  const [dimensions, setDimensions] = useState<{ width: number; height: number }>();
  const point = screen.point;
  const aspect = dimensions ? dimensions.width / dimensions.height : 16 / 9;
  return (
    <View style={styles.preview}>
      <View style={[styles.imageFrame, { aspectRatio: aspect }]}>
        <Image
          accessibilityLabel="Screenshot from your paired PC"
          resizeMode="contain"
          source={{ uri: `data:image/jpeg;base64,${screen.jpeg}` }}
          style={StyleSheet.absoluteFill}
          onLoad={({ nativeEvent: { source } }) => {
            if (source.width > 0 && source.height > 0) setDimensions({ width: source.width, height: source.height });
          }}
        />
        {dimensions && point && (
          <View pointerEvents="none" style={[styles.point, { left: `${point.x * 100}%`, top: `${point.y * 100}%` }]} />
        )}
      </View>
      {point?.label && <Text style={styles.previewLabel}>{point.label}</Text>}
      {click && dimensions && <View style={styles.clickAction}><Button title="Click on PC" secondary disabled={disabled} onPress={click} /></View>}
    </View>
  );
}

function Remote({ pairingLink, onPairingLinkUsed }: { pairingLink: string; onPairingLinkUsed: () => void }) {
  const { styles, color } = useStyles();
  const [permission, requestPermission] = useCameraPermissions();
  const [device, setDevice] = useState<Device | null>(null);
  const [status, setStatus] = useState<ConnectionStatus>('unpaired');
  const [working, setWorking] = useState<OperationKind | null>(null);
  const [loading, setLoading] = useState(true);
  const [link, setLink] = useState(pairingLink);
  const [scanning, setScanning] = useState(false);
  const [question, setQuestion] = useState('');
  const [includeScreen, setIncludeScreen] = useState(false);
  const [answer, setAnswer] = useState('');
  const [screen, setScreen] = useState<Screen>();
  const [screenId, setScreenId] = useState(0);
  const [clickOffer, setClickOffer] = useState<ClickOffer>();
  const [clickMessage, setClickMessage] = useState('');
  const [voiceActive, setVoiceActive] = useState(false);
  const [error, setError] = useState('');
  const operation = useRef<Operation | null>(null);
  const currentOffer = useRef<ClickOffer | undefined>(undefined);
  const screenCounter = useRef(0);
  const ownership = useRef(true);
  const disconnected = useRef(false);
  const interruptedClick = useRef(false);
  const foregroundLease = useRef(createPcForegroundLease(AppState.currentState === 'active'));

  function hasOperation(current: Operation) {
    return operation.current === current && ownership.current &&
      AppState.currentState === 'active' && foregroundLease.current.owns(current.lease);
  }

  function begin(kind: OperationKind, ms: number): Operation | undefined {
    if (operation.current || !ownership.current || AppState.currentState !== 'active') return;
    foregroundLease.current.transition(true);
    const lease = foregroundLease.current.acquire();
    if (lease === undefined) return;
    const controller = new AbortController();
    const next = { kind, controller, lease, timeout: setTimeout(() => controller.abort(), ms) };
    operation.current = next;
    setWorking(kind);
    setError('');
    return next;
  }

  function finish(current: Operation) {
    clearTimeout(current.timeout);
    if (operation.current === current) {
      operation.current = null;
      if (ownership.current) setWorking(null);
    }
  }

  function fail(current: Operation, failure: unknown) {
    if (!hasOperation(current)) return;
    if (current.controller.signal.aborted) {
      setError('Request expired. Try again.');
    } else if (failure instanceof ConnectionError) {
      if (failure.expired) setStatus('expired');
      setError(failure.message);
    } else {
      setError('Arrow could not process this request. Try again.');
    }
  }

  async function reconnect(target: Device) {
    const current = begin('probe', 8_000);
    if (!current) return;
    setStatus('checking');
    try {
      const ready = await probe(target, current.controller.signal);
      if (hasOperation(current)) {
        setDevice(ready);
        setStatus('connected');
      }
    } catch (failure) {
      if (hasOperation(current)) setStatus('offline');
      fail(current, failure);
    } finally {
      finish(current);
    }
  }

  useEffect(() => {
    ownership.current = true;
    loadDevice().then((saved) => {
      if (!ownership.current) return;
      if (saved) {
        setDevice(saved);
        void reconnect(saved);
      }
    }).catch(() => {
      if (ownership.current) setError('Arrow could not access secure storage on this phone.');
    }).finally(() => {
      if (ownership.current) setLoading(false);
    });
    return () => {
      ownership.current = false;
      currentOffer.current = undefined;
      const current = operation.current;
      operation.current = null;
      if (current) {
        clearTimeout(current.timeout);
        current.controller.abort();
      }
    };
  }, []);

  useEffect(() => {
    if (pairingLink) {
      setLink(pairingLink);
      onPairingLinkUsed();
    }
  }, [pairingLink, onPairingLinkUsed]);

  useEffect(() => {
    const listen = AppState.addEventListener('change', (next) => {
      const active = next === 'active';
      foregroundLease.current.transition(active);
      if (active) {
        if (interruptedClick.current) {
          interruptedClick.current = false;
          setClickMessage('Arrow could not confirm the click result. Check the PC before trying again.');
        }
        if (device && status !== 'expired' && !disconnected.current) void reconnect(device);
      } else {
        interruptedClick.current ||= operation.current?.kind === 'click';
        cancel();
        clearClickOffer();
        setScanning(false);
        setIncludeScreen(false);
        setScreen(undefined);
        setAnswer('');
        setClickMessage('');
      }
    });
    return () => listen.remove();
  }, [device, status]);

  async function openCamera() {
    const allowed = permission?.granted || (await requestPermission()).granted;
    if (!ownership.current || AppState.currentState !== 'active') return;
    if (allowed) setScanning(true);
    else setError('Camera access is optional. Paste the pairing link to continue.');
  }

  async function connect() {
    let pairing;
    try {
      pairing = parsePairingLink(link, __DEV__);
    } catch (failure) {
      setError(failure instanceof Error ? failure.message : 'Enter a valid Arrow pairing link.');
      return;
    }
    const current = begin('pair', 12_000);
    if (!current) return;
    try {
      const paired = await pair(pairing, Platform.OS === 'ios' ? 'iPhone or iPad' : 'Android phone', current.controller.signal);
      if (!hasOperation(current)) return;
      try {
        await saveDevice(paired);
      } catch {
        throw new ConnectionError('Pairing succeeded, but this phone could not save the device credential.');
      }
      if (hasOperation(current)) {
        disconnected.current = false;
        setDevice(paired);
        setStatus('connected');
        setLink('');
      }
    } catch (failure) {
      fail(current, failure);
    } finally {
      finish(current);
    }
  }

  function cancel() {
    const current = operation.current;
    if (!current) return;
    current.controller.abort();
    finish(current);
  }

  function clearClickOffer() {
    currentOffer.current = undefined;
    setClickOffer(undefined);
  }

  function disconnect() {
    disconnected.current = true;
    interruptedClick.current = false;
    cancel();
    clearClickOffer();
    setQuestion('');
    setIncludeScreen(false);
    setVoiceActive(false);
    setAnswer('');
    setScreen(undefined);
    setClickMessage('');
    setError('');
    setStatus('disconnected');
  }

  async function forget() {
    cancel();
    try {
      await deleteDevice();
    } catch {
      setError('Arrow could not remove the saved device from this phone.');
      return;
    }
    disconnected.current = false;
    interruptedClick.current = false;
    setDevice(null);
    setStatus('unpaired');
    setError('');
    setQuestion('');
    setIncludeScreen(false);
    setAnswer('');
    setScreen(undefined);
    setClickMessage('');
    clearClickOffer();
  }

  async function sendQuestion(text: string) {
    if (!device || status !== 'connected' || !text.trim() || AppState.currentState !== 'active') return;
    const current = begin('ask', 120_000);
    if (!current) return;
    clearClickOffer();
    setClickMessage('');
    setAnswer('');
    setScreen(undefined);
    setIncludeScreen(false);
    setQuestion('');
    let offer: ClickOffer | undefined;
    let complete = false;
    try {
      await ask(device, text, includeScreen, current.controller.signal, (event) => {
        if (!hasOperation(current)) return;
        if (event.type === 'delta') setAnswer((previous) => previous + event.text);
        if (event.type === 'screen') {
          setScreen(event);
          setScreenId(++screenCounter.current);
          offer = event.target && event.point?.label ? { target: event.target, label: event.point.label } : undefined;
        }
        if (event.type === 'error') setError(event.message || 'Your PC could not answer this question.');
        if (event.type === 'done') complete = true;
      });
      if (complete && offer && hasOperation(current)) {
        currentOffer.current = offer;
        setClickOffer(offer);
      }
    } catch (failure) {
      if (hasOperation(current)) setQuestion(text);
      fail(current, failure);
    } finally {
      finish(current);
    }
  }

  async function sendVoice(audio: string) {
    if (!device || status !== 'connected' || AppState.currentState !== 'active') return;
    const current = begin('transcribe', 80_000);
    if (!current) return;
    clearClickOffer();
    try {
      const text = await transcribe(device, audio, current.controller.signal);
      if (!hasOperation(current)) return;
      finish(current);
      setQuestion(text);
      void sendQuestion(text);
    } catch (failure) {
      fail(current, failure);
    } finally {
      finish(current);
    }
  }

  function confirmClick(offer: ClickOffer) {
    if (!device || status !== 'connected' || currentOffer.current !== offer || operation.current) return;
    Alert.alert('Click on PC?', `Click “${offer.label}” on ${device.name}?`, [
      { text: 'Cancel', style: 'cancel' },
      {
        text: 'Click on PC',
        onPress: () => {
          if (!ownership.current || currentOffer.current !== offer || AppState.currentState !== 'active') return;
          const current = begin('click', 10_000);
          if (!current) return;
          clearClickOffer();
          setClickMessage('');
          clickTarget(device, offer.target, current.controller.signal).then(() => {
            if (hasOperation(current)) setClickMessage('Click sent to your PC.');
          }).catch((failure) => fail(current, failure)).finally(() => finish(current));
        },
      },
    ]);
  }

  const connected = status === 'connected';
  const statusText = { unpaired: 'Unpaired', checking: 'Checking connection', connected: 'Connected', offline: 'Offline', expired: 'Pairing required', disconnected: 'Disconnected' }[status];
  return (
    <View style={styles.safe}>
      <KeyboardAvoidingView behavior={Platform.OS === 'ios' ? 'padding' : undefined} style={styles.safe}>
        <ScrollView keyboardShouldPersistTaps="handled" contentContainerStyle={styles.content}>
          {phoneGuideAvailable && (
            <View style={styles.panel}>
              <Text accessibilityRole="header" style={styles.title}>This Phone</Text>
              <Text style={styles.body}>Point at a screenshot. No PC pairing needed.</Text>
              <Button title="Open Phone Guide" secondary disabled={working !== null} onPress={() => {
                // Never leave a live PC approval available behind the Guide.
                clearClickOffer();
                setScanning(false);
                void openPhoneGuide().catch(() => Alert.alert('Phone Guide', 'Could not open the Android guide.'));
              }} />
            </View>
          )}
          {loading && <ActivityIndicator accessibilityLabel="Loading saved connection" color={color.accent} />}
          {!loading && !device && (
            <View style={styles.panel}>
              <Text accessibilityRole="header" style={styles.title}>Pair your PC</Text>
              <Text style={styles.body}>Choose Pair a phone in the Arrow tray on your PC. Then scan its QR code or paste the pairing link here.</Text>
              {scanning && (
                <View style={styles.cameraFrame}>
                  <CameraView
                    facing="back"
                    style={StyleSheet.absoluteFill}
                    barcodeScannerSettings={{ barcodeTypes: ['qr'] }}
                    onBarcodeScanned={({ data }) => {
                      try {
                        parsePairingLink(data, __DEV__);
                        setLink(data);
                        setScanning(false);
                        setError('');
                      } catch {
                        setError('Scan the pairing QR code shown by Arrow on your PC.');
                      }
                    }}
                  />
                </View>
              )}
              <Button secondary title={scanning ? 'Close camera' : 'Scan QR code'} disabled={working !== null}
                onPress={() => scanning ? setScanning(false) : void openCamera()} />
              <Text style={styles.label}>Pairing link</Text>
              <TextInput
                accessibilityLabel="Pairing link"
                autoCapitalize="none"
                autoCorrect={false}
                keyboardType="url"
                maxLength={2048}
                onChangeText={setLink}
                placeholder="arrow://pair?…"
                placeholderTextColor={color.muted}
                style={styles.input}
                value={link}
              />
              <Button title={working === 'pair' ? 'Pairing…' : 'Pair with PC'} disabled={!link.trim() || working !== null}
                onPress={() => void connect()} />
            </View>
          )}
          {!loading && device && (
            <>
              <View style={styles.connection}>
                <View style={styles.connectionCopy}>
                  <Text style={[styles.status, connected && styles.connected]} accessibilityLiveRegion="polite">{statusText}</Text>
                  <Text numberOfLines={1} style={styles.device}>{device.name}</Text>
                </View>
                <Button secondary title={status === 'disconnected' ? 'Reconnect' : 'Check connection'}
                  disabled={working !== null || status === 'expired'}
                  onPress={() => { disconnected.current = false; void reconnect(device); }} />
              </View>
              <View style={styles.panel}>
                <Text accessibilityRole="header" style={styles.title}>Ask Arrow</Text>
                <TextInput
                  accessibilityLabel="Question for Arrow"
                  editable={connected && working === null && !voiceActive}
                  maxLength={2000}
                  multiline
                  onChangeText={setQuestion}
                  placeholder="What would you like help with?"
                  placeholderTextColor={color.muted}
                  style={[styles.input, styles.question]}
                  value={question}
                />
                <View style={styles.screenSetting}>
                  <Text style={styles.label}>Include PC screen</Text>
                  <Switch accessibilityLabel="Include PC screen for this question" disabled={!connected || working !== null || voiceActive}
                    value={includeScreen} onValueChange={setIncludeScreen} trackColor={{ true: color.accent }} />
                </View>
                <PushToTalk enabled={connected && working === null} onClip={(audio) => void sendVoice(audio)}
                  onError={setError} onBusyChange={setVoiceActive} />
                {working === 'transcribe' && <Text accessibilityLiveRegion="polite" style={styles.status}>Transcribing on your PC…</Text>}
                {working === 'ask' && !answer && <ActivityIndicator color={color.accent} accessibilityLabel="Waiting for Arrow’s reply" />}
                {working === 'ask' || working === 'transcribe'
                  ? <Button secondary title="Cancel request" onPress={cancel} />
                  : <Button title="Send question" disabled={!connected || !question.trim() || working !== null || voiceActive} onPress={() => void sendQuestion(question)} />}
              </View>
              {(answer || screen || clickMessage) && (
                <View style={styles.panel}>
                  <Text accessibilityRole="header" style={styles.label}>Arrow’s reply</Text>
                  {answer.length > 0 && <Text selectable style={styles.answer}>{answer}</Text>}
                  {screen && <ScreenPreview screen={screen} key={screenId} disabled={!connected || working !== null || voiceActive}
                    click={clickOffer ? () => confirmClick(clickOffer) : undefined} />}
                  {clickMessage && <Text accessibilityLiveRegion="polite" style={styles.status}>{clickMessage}</Text>}
                </View>
              )}
              <View style={styles.flowRow}>
                {status !== 'expired' && status !== 'disconnected' && <Button title="Disconnect" secondary onPress={disconnect} />}
                <Pressable accessibilityRole="button" onPress={() => void forget()} style={styles.forget}>
                  <Text style={styles.forgetText}>Forget this PC</Text>
                </Pressable>
              </View>
            </>
          )}
          {error.length > 0 && <Text accessibilityLiveRegion="polite" style={styles.error}>{error}</Text>}
        </ScrollView>
      </KeyboardAvoidingView>
    </View>
  );
}

const tabs: Record<PhoneTab, string> = { home: 'Home', api: 'API key', chat: 'Chat', skills: 'Tools', activity: 'Activity', settings: 'Settings' };
const tabHints: Record<PhoneTab, string> = { home: '⌂', api: '◇', chat: '···', skills: '✦', activity: '≡', settings: '⚙' };

function Brand({ right }: { right?: ReactNode }) {
  const { styles } = useStyles();
  return <View style={styles.header}>
    <View style={styles.brandMark} accessible={false} importantForAccessibility="no"><Text accessible={false} style={styles.brandGlyph}>↗</Text></View>
    <Text accessibilityRole="header" style={styles.brand}>Arrow</Text>
    {!!right && <View style={styles.headerRight}>{right}</View>}
  </View>;
}

function Heading({ eyebrow, title, description }: { eyebrow: string; title: string; description: string }) {
  const { styles } = useStyles();
  return <View style={styles.pageHeading}>
    <Text style={styles.eyebrow}>{eyebrow}</Text>
    <Text accessibilityRole="header" style={styles.title}>{title}</Text>
    <Text style={styles.body}>{description}</Text>
  </View>;
}

function HomeGreeting({ active }: { active: boolean }) {
  const { styles } = useStyles();
  const [greeting, setGreeting] = useState('What are we working on?');
  useEffect(() => {
    let current = true;
    if (active) void loadAssistantLocalPreferences().then(({ language }) => {
      if (!current) return;
      setGreeting(language === 'hindi' ? 'आज किस काम में मदद करूँ?' :
        language === 'hinglish' ? 'Aaj kis kaam mein help chahiye?' : 'What are we working on?');
    });
    return () => { current = false; };
  }, [active]);
  return <Text accessibilityRole="header" style={styles.heroTitle}>{greeting}</Text>;
}

function KeyPanel({ connected, change, chat }: {
  connected: boolean; change: (value: string) => void; chat: () => void;
}) {
  const { styles, color } = useStyles();
  const [value, setValue] = useState('');
  const [invalid, setInvalid] = useState(false);
  return <View style={styles.panel}>
    <Text accessibilityRole="header" style={styles.title}>OpenAI</Text>
    <Text style={styles.body}>GPT-4.1 mini · Text chat</Text>
    <Text style={styles.body}>Sending a message shares recent chat with OpenAI. API usage may cost money. Your key stays in memory until you remove it or the app restarts.</Text>
    {connected ? <>
      <Text style={styles.label}>Key set for this session</Text>
      <Button title="Open chat" onPress={chat} />
      <Button title="Remove key" secondary onPress={() => change('')} />
    </> : <>
      <TextInput accessibilityLabel="OpenAI API key" value={value} secureTextEntry
        style={styles.input} placeholder="sk-…" placeholderTextColor={color.muted}
        autoComplete="off" importantForAutofill="no" autoCapitalize="none" autoCorrect={false}
        onChangeText={v => { setValue(v); setInvalid(false); }} />
      {invalid && <Text accessibilityLiveRegion="polite" style={styles.error}>Enter an OpenAI API key beginning with sk-.</Text>}
      <Button title="Use key for this session" disabled={!value.trim()} onPress={() => {
        if (!keyFormat.test(value.trim())) return setInvalid(true);
        change(value.trim());
      }} />
      <Button secondary title="Use a relay instead" onPress={chat} />
    </>}
    <Text style={styles.body}>Changing connections clears open chat, drafts and relay settings.</Text>
  </View>;
}

const tools = ['Phone commands', 'Whiteboard', 'Sketch studio', 'Calculator', 'Local model', 'Prompts'] as const;
type Tool = typeof tools[number];

function ArrowHome() {
  const { styles, dark, choice, setChoice, saveFailed } = useStyles();
  const [nav, dispatch] = useReducer(nextNavigation, initialNavigation);
  const [pairingLink, setPairingLink] = useState('');
  const onPhone = nav.scope === 'phone';
  const [personalKey, setPersonalKey] = useState('');
  const [workspaceOpen, setWorkspaceOpen] = useState(false);
  const selectedTab = nav.tab === 'chat' ? 'home' : nav.tab === 'activity' ? 'settings' : nav.tab;
  const [advanced, setAdvanced] = useState(false);
  const [keyboardVisible, setKeyboardVisible] = useState(false);
  const [externalDraft, setExternalDraft] = useState<{ id: number; text: string }>();
  const draftSequence = useRef(0);
  const phoneScroll = useRef<ComponentRef<typeof ScrollView> | null>(null);
  const [floatingEnabled, setFloatingEnabled] = useState(true);
  const [foreground, setForeground] = useState(AppState.currentState === null || AppState.currentState === 'active');
  const [focusTasks, setFocusTasks] = useState(false);
  const canUseFloating = onPhone && foreground && floatingEnabled;
  const compactActive = nav.quick && canUseFloating;
  const activePhoneTab = (tab: PhoneTab) => foreground && phoneInteractionActive(nav, tab);

  useEffect(() => {
    if (onPhone) phoneScroll.current?.scrollTo({ y: 0, animated: false });
  }, [onPhone, nav.tab]);

  const [tool, setTool] = useState<Tool>();
  const [shortcut,setShortcut] = useState<'Draw'|'Explain'|'Control'>();
  const locating = useRef<typeof shortcut>(undefined);
  const offsets = useRef<Partial<Record<'Draw'|'Explain'|'Control',number>>>({});
  function locate(tool:'Draw'|'Explain'|'Control', y:number) {
    offsets.current[tool]=y;
    if(shortcut===tool && locating.current===tool){
      locating.current=undefined;
      phoneScroll.current?.scrollTo({y,animated:false});
    }
  }
  useEffect(() => {
    if(!shortcut)return;
    const frame=requestAnimationFrame(()=>{
      const y=offsets.current[shortcut];
      if(y!==undefined)locate(shortcut,y);
    });
    return ()=>cancelAnimationFrame(frame);
  },[shortcut]);
  useEffect(() => {
    let live=true;
    async function route(){
      const destination=await takeShortcutDestination();
      if(!live||AppState.currentState!=='active')return;
      if(destination==='Ask')go('chat');
      if(destination==='Control'||destination==='Draw'||destination==='Explain'){
        go(destination==='Control'?'home':'skills');
        if (destination === 'Control') setWorkspaceOpen(true);
        else setTool(destination === 'Draw' ? 'Sketch studio' : 'Whiteboard');
        locating.current=destination;
        setShortcut(destination);
      }
    }
    const subscription=AppState.addEventListener('change', state=>{
      if(state==='active')void route();
      else setShortcut(undefined);
    });
    if(AppState.currentState==='active')void route();
    return ()=>{live=false;subscription.remove();};
  },[]);

  function go(tab: PhoneTab) {
    setTool(undefined);
    setWorkspaceOpen(false);
    locating.current=undefined;
    setShortcut(undefined);
    Keyboard.dismiss();
    setFocusTasks(false);
    dispatch({ type: 'tab', tab });
  }

  function revealChatSection(view:ComponentRef<typeof View>) {
    const scroll=phoneScroll.current;
    const inner=scroll?.getInnerViewRef();
    if(!scroll||!inner||!activePhoneTab('chat'))return;
    view.measureLayout(inner,(_x,y)=>{
      if(scroll===phoneScroll.current&&Number.isFinite(y))scroll.scrollTo({y:Math.max(0,y-18),animated:false});
    });
  }

  function openTaskPlan() {
    go('chat');
    setFocusTasks(true);
  }

  useEffect(() => {
    if (!focusTasks || !onPhone || nav.tab !== 'chat' || compactActive) return;
    const frame = requestAnimationFrame(() => phoneScroll.current?.scrollToEnd({ animated: false }));
    return () => cancelAnimationFrame(frame);
  }, [focusTasks, onPhone, nav.tab, compactActive]);

  useEffect(() => {
    const change = AppState.addEventListener('change', (next) => {
      setForeground(next === 'active');
      if (next !== 'active') {
        dispatch({ type: 'close-quick' });
        setFocusTasks(false);
      }
    });
    const blur = Platform.OS === 'android' ? AppState.addEventListener('blur', () => {
      setForeground(false);
      dispatch({ type: 'close-quick' });
      setFocusTasks(false);
    }) : null;
    const focus = Platform.OS === 'android' ? AppState.addEventListener('focus', () => {
      setForeground(AppState.currentState === 'active');
    }) : null;
    return () => { change.remove(); blur?.remove(); focus?.remove(); };
  }, []);

  useEffect(() => {
    const show = Keyboard.addListener('keyboardDidShow', () => setKeyboardVisible(true));
    const hide = Keyboard.addListener('keyboardDidHide', () => setKeyboardVisible(false));
    return () => { show.remove(); hide.remove(); };
  }, []);

  useEffect(() => {
    let mounted = true;
    const fromLink = (url: string) => {
      if (!mounted) return;
      const tab = launcherDestination(url);
      if (tab) {
        go(tab);
        return;
      }
      if (url.startsWith('arrow://pair?')) {
        Keyboard.dismiss();
        setPairingLink(url);
        dispatch({ type: 'pairing-link' });
      }
    };
    const listener = Linking.addEventListener('url', ({ url }) => fromLink(url));
    Linking.getInitialURL().then((url) => { if (url) fromLink(url); }).catch(() => {});
    return () => { mounted = false; listener.remove(); };
  }, []);

  useEffect(() => {
    if (keyboardVisible || nextNavigation(nav, { type: 'back' }) === nav) return;
    const listener = BackHandler.addEventListener('hardwareBackPress', () => {
      if (tool && phoneInteractionActive(nav, 'skills')) setTool(undefined);
      else dispatch({ type: 'back' });
      return true;
    });
    return () => listener.remove();
  }, [nav, keyboardVisible, tool]);

  const openGuide = () => {
    dispatch({ type: 'close-quick' });
    void openPhoneGuide().then(
      () => { void recordAssistantLocalActivity('phone_guide', 'opened'); },
      () => { void recordAssistantLocalActivity('phone_guide', 'failed'); Alert.alert('Phone Guide', 'Could not open the Android guide.'); },
    );
  };

  return (
    <SafeAreaView style={styles.safe}>
      <StatusBar style={dark ? 'light' : 'dark'} />
      {!(compactActive && keyboardVisible) && <View style={styles.chrome}>
        <Brand right={<Pressable accessibilityRole="button" style={styles.deviceSwitch}
          testID={onPhone ? 'arrow-scope-pc' : 'arrow-scope-phone'}
          onPress={() => { Keyboard.dismiss(); dispatch({ type: 'scope', scope: onPhone ? 'pc' : 'phone' }); }}>
          <Text style={styles.deviceText}>{onPhone ? 'Connect PC' : 'This Phone'}</Text>
        </Pressable>} />
      </View>}
      <View testID={onPhone ? "arrow-scope-phone" : undefined} style={[styles.safe, !onPhone && styles.hiddenMode]}>
      <FloatingArrowStage visible={canUseFloating} expanded={compactActive} keyboardVisible={keyboardVisible}
        showGuide={phoneGuideAvailable} onToggle={() => { if (canUseFloating) dispatch({ type: 'toggle-quick' }); }}
        onMinimize={() => dispatch({ type: 'close-quick' })}
        onClose={() => { setFloatingEnabled(false); dispatch({ type: 'close-quick' }); }}
        onStop={() => AccessibilityInfo.announceForAccessibility('Stopped. No compact assistant shortcuts are active.')}
        onAsk={(draft) => {
          if (!compactActive) return;
          if (draft) setExternalDraft({ id: ++draftSequence.current, text: draft });
          go('chat');
        }}
        onGuide={() => { if (compactActive) openGuide(); }} onTasks={() => { if (compactActive) openTaskPlan(); }}>
      <KeyboardAvoidingView pointerEvents={compactActive ? 'none' : 'auto'} accessibilityElementsHidden={!onPhone || compactActive}
        importantForAccessibility={onPhone && !compactActive ? 'auto' : 'no-hide-descendants'}
        behavior={Platform.OS === 'ios' ? 'padding' : undefined}
        style={styles.safe}>
        <ScrollView ref={phoneScroll} keyboardShouldPersistTaps="handled" contentContainerStyle={styles.content}
          onContentSizeChange={() => {
            if (focusTasks && onPhone && nav.tab === 'chat' && !compactActive) {
              phoneScroll.current?.scrollToEnd({ animated: false });
              setFocusTasks(false);
            }
          }}>
          {nav.tab === 'api' && onPhone && <KeyPanel connected={!!personalKey} chat={() => go('chat')}
            change={value => Alert.alert(value ? 'Use this key?' : 'Remove this key?',
              'This clears the current chat, drafts and relay settings.', [
                { text: 'Cancel', style: 'cancel' },
                { text: 'Continue', onPress: () => {
                  setExternalDraft(undefined);
                  setPersonalKey(value);
                  go(value ? 'chat' : 'home');
                } },
              ])} />}
          {nav.tab === 'home' && <>
            <View style={styles.hero}>
              <View accessible={false} importantForAccessibility="no-hide-descendants" style={styles.orbit}>
                <View style={styles.core}><Text style={styles.star}>✦</Text></View>
              </View>
              <HomeGreeting active={activePhoneTab('home')} />
              <Pressable accessibilityRole="button" testID="arrow-tab-chat" onPress={() => go('chat')}
                style={({ pressed }) => [styles.start, pressed && styles.pressed]}>
                <Text style={styles.startText}>Start chat</Text>
                <Text style={styles.startText}>↗</Text>
              </Pressable>
            </View>
            <View style={styles.shortcuts}>
              {phoneGuideAvailable && <Pressable accessibilityRole="button" onPress={openGuide} style={styles.shortcut}>
                <Text style={styles.shortcutIcon}>◎</Text><Text style={styles.label}>Screen guide</Text>
              </Pressable>}
              <Pressable accessibilityRole="button" accessibilityState={{ expanded: workspaceOpen }}
                onPress={() => setWorkspaceOpen(!workspaceOpen)} style={styles.shortcut}>
                <Text style={styles.shortcutIcon}>{workspaceOpen ? '−' : '+'}</Text>
                <Text style={styles.label}>Quick tools</Text>
              </Pressable>
            </View>
            {workspaceOpen &&
            <HomeWorkspace control={shortcut==='Control'} locate={y=>locate('Control',y)} active={activePhoneTab('home')} onDraft={(text) => {
              setExternalDraft({ id: ++draftSequence.current, text }); go('chat');
            }} onChat={() => go('chat')} onSkills={() => go('skills')} onTasks={openTaskPlan} />}
          </>}
          <View style={nav.tab === 'chat' ? styles.chatSection : styles.hiddenMode}
            accessibilityElementsHidden={!activePhoneTab('chat')}
            importantForAccessibility={activePhoneTab('chat') ? 'auto' : 'no-hide-descendants'}>
            <AssistantChat key={personalKey ? 'personal' : 'relay'} personalKey={personalKey} active={activePhoneTab('chat')} hideSkillShelf onReveal={revealChatSection}
              attachmentScope={onPhone && nav.tab === 'chat' && !nav.quick}
              externalDraft={externalDraft} onExternalDraftConsumed={() => setExternalDraft(undefined)} />
          </View>
          {nav.tab === 'skills' && <>
            {!tool ? <>
              <Text accessibilityRole="header" style={styles.title}>Tools</Text>
              <Pressable accessibilityRole="button" style={styles.cursorCard} onPress={() => {
                void Linking.openURL('arrowcursor://setup').catch(() =>
                  Alert.alert('Voice cursor', 'Install the Arrow Voice Cursor companion on Android 13 or later, then open it to enable voice control.'));
              }}>
                <Text style={styles.cursorIcon}>↖</Text>
                <View style={{ flex: 1 }}>
                  <Text style={styles.cursorTitle}>Voice cursor</Text>
                  <Text style={styles.cursorHint}>Move, tap and scroll across apps</Text>
                </View>
              </Pressable>
              <View style={styles.shortcuts}>
                {tools.map(name => <Pressable key={name} accessibilityRole="button" style={styles.shortcut}
                  onPress={() => { setTool(name); phoneScroll.current?.scrollTo({ y: 0, animated: false }); }}>
                  <Text style={styles.label}>{name}</Text>
                </Pressable>)}
              </View>
              {phoneGuideAvailable && <Button title="Open Phone Guide" secondary onPress={openGuide} />}
            </> : <Button title="‹  All tools" secondary onPress={() => setTool(undefined)} />}
            {tool === 'Phone commands' && <PhoneCommands requested active={activePhoneTab('skills')} />}
            {tool === 'Whiteboard' && <View onLayout={e=>locate('Explain',e.nativeEvent.layout.y)}>
              <TeachingWhiteboard requested active={activePhoneTab('skills')} />
            </View>}
            {tool === 'Sketch studio' && <View onLayout={e=>locate('Draw',e.nativeEvent.layout.y)}>
              <SketchStudio requested active={activePhoneTab('skills')} />
            </View>}
            {tool === 'Calculator' && <OfflineCalculator active={activePhoneTab('skills')} />}
            {tool === 'Local model' && <NanoLocalText active={activePhoneTab('skills')} />}
            {tool === 'Prompts' && <PromptSkills active={activePhoneTab('skills')} canLoad
              onLoadDraft={(value) => {
                if (!activePhoneTab('skills') || AppState.currentState !== 'active') return;
                setExternalDraft({ id: ++draftSequence.current, text: value });
                go('chat');
              }} />}
          </>}
          {nav.tab === 'activity' && <>
            <Heading eyebrow="ON THIS DEVICE" title="Activity" description="An optional, redacted list of recent Arrow activity. No raw screenshot or transcript history." />
            <AssistantLocalData active={activePhoneTab('activity')} section="activity" defaultOpen />
          </>}
          {nav.tab === 'settings' && <>
            <Text accessibilityRole="header" style={styles.title}>Settings</Text>
            <AppUpdates />
            <Button title="Activity" secondary onPress={() => go('activity')} />
            <View style={styles.panel}>
              <Text accessibilityRole="header" style={styles.label}>Appearance</Text>
              <View accessibilityRole="radiogroup" style={styles.flowRow}>{themeChoices.map((next) => (
                <Pressable key={next} accessibilityRole="radio" accessibilityState={{ checked: choice === next }}
                  onPress={() => setChoice(next)} style={[styles.modeTab, styles.themeOption, choice === next && styles.selectedModeTab]}>
                  <Text style={styles.modeText}>{next[0].toUpperCase() + next.slice(1)}</Text>
                </Pressable>
              ))}</View>
              {saveFailed && <Text accessibilityLiveRegion="polite" style={styles.error}>Appearance changed for now, but could not be saved on this device.</Text>}
              <View style={styles.screenSetting}>
                <Text style={styles.body}>Show compact Arrow assistant inside the app</Text>
                <Switch accessibilityLabel="Show compact Arrow assistant inside the app" value={floatingEnabled}
                  onValueChange={(enabled) => {
                    setFloatingEnabled(enabled);
                    if (!enabled) dispatch({ type: 'close-quick' });
                  }} />
              </View>
            </View>
            <View style={styles.panel}>
              <Text accessibilityRole="header" style={styles.label}>Connections and permissions</Text>
              <Text style={styles.body}>Phone Chat and Phone Guide use separate relay settings. PC pairing is independent from access on this phone.</Text>
              <View style={styles.flowRow}>
                <Button title="Chat connection" secondary onPress={() => go('api')} />
                <Button title="Open Android app settings" secondary onPress={() => { void Linking.openSettings().catch(() => Alert.alert('Settings', 'Could not open app settings.')); }} />
              </View>
            </View>
            <SystemShortcutOverlay active={activePhoneTab('settings')} />
            <AssistantLocalData active={activePhoneTab('settings')} section="settings" />
            {deviceFixtureAvailable && <View style={styles.panel}>
              <Text accessibilityRole="header" style={styles.label}>Advanced and diagnostics</Text>
              <Button title={advanced ? 'Hide diagnostics' : 'Show diagnostics'} secondary onPress={() => setAdvanced((current) => !current)} />
              {advanced && <>
                <Text style={styles.body}>Device Engine Lab points and confirms one action inside Arrow’s own demo. It does not act in other apps.</Text>
                <Button title="Open local lab" secondary onPress={() => {
                  void openDeviceFixture().then(
                    () => { void recordAssistantLocalActivity('device_lab', 'opened'); },
                    () => { void recordAssistantLocalActivity('device_lab', 'failed'); Alert.alert('Device Engine Lab', 'Could not open the local demo.'); },
                  );
                }} />
                <BluetoothInspector active={activePhoneTab('settings')} />
              </>}
            </View>}
            <View style={styles.panel}>
              <Text accessibilityRole="header" style={styles.label}>About Arrow</Text>
              <Text style={styles.body}>An assistant for this phone, with an optional paired PC. The compact assistant stays inside Arrow.</Text>
              <Text accessibilityRole="header" style={styles.label}>Open-source components</Text>
              <Text style={styles.body}>Arrow is MIT licensed. This app includes React Native and Expo, and the optional OCR build uses Google ML Kit. Device automation reference projects were not copied into Arrow.</Text>
            </View>
          </>}
        </ScrollView>
      </KeyboardAvoidingView>
      </FloatingArrowStage>
      </View>
      {!onPhone && <Remote pairingLink={pairingLink} onPairingLinkUsed={() => setPairingLink('')} />}
      {onPhone && !keyboardVisible && <View style={styles.footer}>
        <View accessibilityRole="tablist" accessibilityLabel="Phone navigation" style={styles.tabs}>
          {phoneTabs.map((tab) => <Pressable key={tab} testID={`arrow-tab-${tab}`} accessibilityRole="tab" accessibilityLabel={tabs[tab]}
            accessibilityState={{ selected: selectedTab === tab }} onPress={() => go(tab)}
            style={[styles.tab, selectedTab === tab && styles.tabSelected]}>
            <Text accessible={false} importantForAccessibility="no" style={styles.tabIcon}>{tabHints[tab]}</Text>
            <Text style={styles.tabLabel}>{tabs[tab]}</Text>
          </Pressable>)}
        </View>
      </View>}
    </SafeAreaView>
  );
}

export default function App() {
  return <SafeAreaProvider><ArrowThemeProvider><ArrowHome /></ArrowThemeProvider></SafeAreaProvider>;
}

const makeStyles = (color: ReturnType<typeof useArrowTheme>['colors']) => StyleSheet.create({
  safe: { flex: 1, backgroundColor: color.page },
  hiddenMode: { display: 'none' },
  chrome: { width: '100%', maxWidth: 680, alignSelf: 'center', paddingHorizontal: 18, borderBottomWidth: StyleSheet.hairlineWidth, borderBottomColor: color.border },
  headerRight: { marginLeft: 'auto', flexShrink: 1, alignItems: 'flex-end' },
  modeTab: { flex: 1, minHeight: 48, justifyContent: 'center', alignItems: 'center', paddingHorizontal: 9, paddingVertical: 8, borderRadius: 12, borderWidth: 1, borderColor: color.border },
  selectedModeTab: { backgroundColor: color.soft, borderColor: color.accent },
  modeText: { color: color.navy, fontSize: 15, fontWeight: '700', textAlign: 'center' },
  content: { width: '100%', maxWidth: 640, alignSelf: 'center', padding: 20, paddingBottom: 78, gap: 16 },
  header: { flexDirection: 'row', alignItems: 'center', gap: 12, paddingTop: 8, paddingBottom: 10 },
  brandMark: { width: 44, height: 44, borderRadius: 14, backgroundColor: color.accent, alignItems: 'center', justifyContent: 'center' },
  brandGlyph: { color: color.onAccent, fontSize: 26, fontWeight: '700', lineHeight: 32 },
  brand: { color: color.navy, fontSize: 27, fontWeight: '800', letterSpacing: -1.1 },
  chatSection: { gap: 12 },
  pageHeading: { gap: 7 },
  eyebrow: { color: color.accent, fontSize: 12, letterSpacing: 1.7, fontWeight: '800' },
  deviceSwitch: { minHeight: 44, justifyContent: 'center', paddingHorizontal: 16, borderRadius: 24, backgroundColor: color.soft },
  deviceText: { color: color.navy, fontSize: 14, fontWeight: '600' },
  hero: { alignItems: 'center', justifyContent: 'center', paddingHorizontal: 26, paddingVertical: 42, gap: 30, borderRadius: 32, backgroundColor: color.hero },
  orbit: { width: 96, height: 96, alignItems: 'center', justifyContent: 'center', borderRadius: 48, borderWidth: 1, borderColor: '#B9AAFF55' },
  core: { width: 72, height: 72, borderRadius: 36, alignItems: 'center', justifyContent: 'center', backgroundColor: '#B9AAFF22' },
  star: { color: color.glow, fontSize: 46, lineHeight: 56 },
  start: { backgroundColor: color.heroText, alignSelf: 'stretch', minHeight: 58, borderRadius: 29, paddingHorizontal: 24, flexDirection: 'row', alignItems: 'center', justifyContent: 'space-between' },
  startText: { fontWeight: '700', fontSize: 18, color: color.hero },
  cursorCard: { flexDirection: 'row', alignItems: 'center', gap: 18, borderRadius: 24, backgroundColor: color.hero, padding: 24 },
  cursorIcon: { fontSize: 38, color: color.glow },
  cursorTitle: { fontSize: 22, color: color.heroText, fontWeight: '700' },
  cursorHint: { fontSize: 14, marginTop: 5, color: color.onHeroMuted },
  shortcuts: { flexDirection: 'row', gap: 12, flexWrap: 'wrap' },
  shortcut: { flexGrow: 1, flexBasis: 126, padding: 18, gap: 10, backgroundColor: color.paper, borderRadius: 22, borderColor: color.border, borderWidth: 1 },
  shortcutIcon: { color: color.accent, fontSize: 25 },

  heroTitle: { textAlign: 'center', color: color.heroText, fontSize: 32, fontWeight: '600', letterSpacing: -1.2 },
  flowRow: { flexDirection: 'row', flexWrap: 'wrap', gap: 8 },
  themeOption: { minWidth: 84 },
  footer: { width: '100%', maxWidth: 680, alignSelf: 'center', paddingHorizontal: 10, paddingBottom: 3, gap: 5 },
  tabs: { flexDirection: 'row', flexWrap: 'wrap', gap: 2, justifyContent: 'center', backgroundColor: color.paper, padding: 4, borderRadius: 15, borderWidth: 1, borderColor: color.border },
  tab: { flexGrow: 1, flexBasis: '18%', minWidth: 54, minHeight: 50, gap: 1, alignItems: 'center', justifyContent: 'center', paddingVertical: 4, paddingHorizontal: 3, borderRadius: 10 },
  tabSelected: { backgroundColor: color.soft },
  tabIcon: { color: color.accent, fontWeight: '800', fontSize: 20, lineHeight: 24 },
  tabLabel: { color: color.navy, fontWeight: '700', fontSize: 12, textAlign: 'center' },
  panel: { gap: 14, borderRadius: 24, backgroundColor: color.paper, borderWidth: 1, borderColor: color.border, padding: 20 },
  title: { color: color.text, fontSize: 28, fontWeight: '800', letterSpacing: -0.9 },
  body: { color: color.muted, fontSize: 16, lineHeight: 23 },
  label: { color: color.text, fontSize: 15, fontWeight: '700' },
  input: { minHeight: 48, padding: 12, borderWidth: 1, borderColor: color.border, borderRadius: 12, color: color.text, fontSize: 16 },
  button: { minHeight: 46, paddingHorizontal: 14, paddingVertical: 10, justifyContent: 'center', alignItems: 'center', backgroundColor: color.accent, borderRadius: 12 },
  secondary: { backgroundColor: color.soft },
  pressed: { opacity: 0.8 },
  disabled: { opacity: 0.45 },
  buttonText: { color: color.onAccent, fontSize: 15, fontWeight: '700', textAlign: 'center' },
  secondaryText: { color: color.navy },
  cameraFrame: { width: '100%', height: 220, borderRadius: 16, backgroundColor: color.navy, overflow: 'hidden' },
  connection: { paddingHorizontal: 2, flexDirection: 'row', gap: 12, alignItems: 'center' },
  connectionCopy: { flex: 1, gap: 2 },
  device: { color: color.text, fontSize: 19, fontWeight: '700' },
  status: { color: color.muted, fontSize: 13, fontWeight: '600' },
  connected: { color: color.success },
  question: { minHeight: 105, textAlignVertical: 'top' },
  screenSetting: { flexDirection: 'row', alignItems: 'center', justifyContent: 'space-between', gap: 8 },
  answer: { color: color.text, fontSize: 16, lineHeight: 24 },
  preview: { borderWidth: 1, borderColor: color.border, borderRadius: 14, overflow: 'hidden' },
  imageFrame: { backgroundColor: color.page },
  previewLabel: { padding: 10, color: color.text, fontSize: 14 },
  clickAction: { paddingHorizontal: 10, paddingBottom: 10 },
  point: { position: 'absolute', width: 22, height: 22, borderRadius: 11, borderColor: '#ffffff', borderWidth: 2, backgroundColor: '#5748ed9c', marginLeft: -11, marginTop: -11 },
  error: { color: color.error, fontSize: 15, lineHeight: 22, paddingHorizontal: 4 },
  forget: { alignSelf: 'flex-start', minHeight: 44, justifyContent: 'center', paddingHorizontal: 5 },
  forgetText: { color: color.accent, fontSize: 14, fontWeight: '700' },
});
