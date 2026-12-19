import { CameraView, useCameraPermissions } from 'expo-camera';
import { StatusBar } from 'expo-status-bar';
import { useEffect, useRef, useState } from 'react';
import {
  ActivityIndicator, Alert, AppState, BackHandler, Image, KeyboardAvoidingView, Linking, Platform, Pressable,
  ScrollView, StyleSheet, Switch, Text, TextInput, View,
} from 'react-native';
import { SafeAreaProvider, SafeAreaView } from 'react-native-safe-area-context';

import { ask, clickTarget, ConnectionError, deleteDevice, loadDevice, pair, probe, saveDevice, transcribe } from './connection';
import { parsePairingLink } from './protocol';
import type { Device, Screen } from './protocol';
import { PushToTalk } from './PushToTalk';
import { deviceFixtureAvailable, openDeviceFixture, openPhoneGuide, phoneGuideAvailable } from './phoneGuide';
import { AssistantChat } from './AssistantChat';
import { OfflineCalculator } from './OfflineCalculator';
import { BluetoothInspector } from './BluetoothInspector';
import { AssistantLocalData, recordAssistantLocalActivity } from './AssistantLocalData';

const color = {
  page: '#f3f1eb', paper: '#ffffff', text: '#171928', muted: '#56596b', navy: '#242342',
  accent: '#5141c9', border: '#dcdbe5', soft: '#ece8fd', success: '#236759', error: '#9e382d',
};

type ConnectionStatus = 'unpaired' | 'checking' | 'connected' | 'offline' | 'expired';
type OperationKind = 'pair' | 'probe' | 'ask' | 'transcribe' | 'click';
type Operation = { controller: AbortController; kind: OperationKind; timeout: ReturnType<typeof setTimeout> };
type ClickOffer = { target: string; label: string };

function Button({ title, onPress, secondary, disabled }: {
  title: string; onPress: () => void; secondary?: boolean; disabled?: boolean;
}) {
  return (
    <Pressable
      accessibilityRole="button"
      disabled={disabled}
      onPress={onPress}
      style={({ pressed }) => [styles.button, secondary && styles.secondary, pressed && styles.pressed, disabled && styles.disabled]}
    >
      <Text style={[styles.buttonText, secondary && styles.secondaryText]}>{title}</Text>
    </Pressable>
  );
}

function ScreenPreview({ screen, click, disabled }: { screen: Screen; click?: () => void; disabled: boolean }) {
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

  function begin(kind: OperationKind, ms: number): Operation | undefined {
    if (operation.current) return;
    const controller = new AbortController();
    const next = { kind, controller, timeout: setTimeout(() => controller.abort(), ms) };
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
    if (operation.current !== current || !ownership.current) return;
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
      if (operation.current === current && ownership.current) {
        setDevice(ready);
        setStatus('connected');
      }
    } catch (failure) {
      if (operation.current === current && ownership.current) setStatus('offline');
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
    if (!device || status === 'expired') return;
    const listen = AppState.addEventListener('change', (next) => {
      if (next === 'active') void reconnect(device);
      else {
        if (operation.current?.kind === 'transcribe') cancel();
        clearClickOffer();
      }
    });
    return () => listen.remove();
  }, [device, status]);

  async function openCamera() {
    const allowed = permission?.granted || (await requestPermission()).granted;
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
      if (operation.current !== current || !ownership.current) return;
      try {
        await saveDevice(paired);
      } catch {
        throw new ConnectionError('Pairing succeeded, but this phone could not save the device credential.');
      }
      if (operation.current === current && ownership.current) {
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

  async function forget() {
    cancel();
    try {
      await deleteDevice();
    } catch {
      setError('Arrow could not remove the saved device from this phone.');
      return;
    }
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
        if (operation.current !== current || !ownership.current) return;
        if (event.type === 'delta') setAnswer((previous) => previous + event.text);
        if (event.type === 'screen') {
          setScreen(event);
          setScreenId(++screenCounter.current);
          offer = event.target && event.point?.label ? { target: event.target, label: event.point.label } : undefined;
        }
        if (event.type === 'error') setError(event.message || 'Your PC could not answer this question.');
        if (event.type === 'done') complete = true;
      });
      if (complete && offer && operation.current === current && ownership.current && AppState.currentState === 'active') {
        currentOffer.current = offer;
        setClickOffer(offer);
      }
    } catch (failure) {
      if (operation.current === current && ownership.current) setQuestion(text);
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
      if (operation.current !== current || !ownership.current || AppState.currentState !== 'active') return;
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
            if (operation.current === current && ownership.current) setClickMessage('Click sent to your PC.');
          }).catch((failure) => fail(current, failure)).finally(() => finish(current));
        },
      },
    ]);
  }

  const connected = status === 'connected';
  const statusText = { unpaired: 'Unpaired', checking: 'Checking connection', connected: 'Connected', offline: 'Offline', expired: 'Pairing required' }[status];
  return (
    <View style={styles.safe}>
      <KeyboardAvoidingView behavior={Platform.OS === 'ios' ? 'padding' : undefined} style={styles.safe}>
        <ScrollView keyboardShouldPersistTaps="handled" contentContainerStyle={styles.content}>
          <View style={styles.header}>
            <View style={styles.brandMark} accessibilityElementsHidden><Text style={styles.brandGlyph}>↗</Text></View>
            <Text style={styles.brand}>Arrow</Text>
          </View>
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
                <Button secondary title="Check connection" disabled={working !== null || status === 'expired'}
                  onPress={() => void reconnect(device)} />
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
              {(answer || screen) && (
                <View style={styles.panel}>
                  <Text accessibilityRole="header" style={styles.label}>Arrow’s reply</Text>
                  {answer.length > 0 && <Text selectable style={styles.answer}>{answer}</Text>}
                  {screen && <ScreenPreview screen={screen} key={screenId} disabled={!connected || working !== null || voiceActive}
                    click={clickOffer ? () => confirmClick(clickOffer) : undefined} />}
                  {clickMessage && <Text accessibilityLiveRegion="polite" style={styles.status}>{clickMessage}</Text>}
                </View>
              )}
              <Pressable accessibilityRole="button" onPress={() => void forget()} style={styles.forget}>
                <Text style={styles.forgetText}>Forget this PC</Text>
              </Pressable>
            </>
          )}
          {error.length > 0 && <Text accessibilityLiveRegion="polite" style={styles.error}>{error}</Text>}
        </ScrollView>
      </KeyboardAvoidingView>
    </View>
  );
}

function ArrowHome() {
  const [mode, setMode] = useState<'ask'|'pc'>('ask');
  const [pairingLink, setPairingLink] = useState('');
  useEffect(() => {
    let mounted = true;
    const fromLink = (url: string) => {
      if (mounted && url.startsWith('arrow://pair?')) {
        setPairingLink(url);
        setMode('pc');
      }
    };
    const listener = Linking.addEventListener('url', ({ url }) => fromLink(url));
    Linking.getInitialURL().then((url) => { if (url) fromLink(url); }).catch(() => {});
    return () => { mounted = false; listener.remove(); };
  }, []);
  useEffect(() => {
    if (mode !== 'pc') return;
    const listener = BackHandler.addEventListener('hardwareBackPress', () => { setMode('ask'); return true; });
    return () => listener.remove();
  }, [mode]);
  return (
    <SafeAreaView style={styles.safe}>
      <StatusBar style="dark" />
      <View accessibilityRole="tablist" style={styles.modeBar}>
        {(['ask', 'pc'] as const).map((next) => (
          <Pressable key={next} accessibilityRole="tab" accessibilityState={{ selected: mode === next }}
            onPress={() => setMode(next)} style={[styles.modeTab, mode === next && styles.selectedModeTab]}>
            <Text style={styles.modeText}>{next === 'ask' ? 'This Phone' : 'Paired PC'}</Text>
          </Pressable>
        ))}
      </View>
      <KeyboardAvoidingView accessibilityElementsHidden={mode !== 'ask'}
        importantForAccessibility={mode === 'ask' ? 'auto' : 'no-hide-descendants'}
        behavior={Platform.OS === 'ios' ? 'padding' : undefined}
        style={[styles.safe, mode !== 'ask' && styles.hiddenMode]}>
        <ScrollView keyboardShouldPersistTaps="handled" contentContainerStyle={styles.content}>
          <View style={styles.header}>
            <View style={styles.brandMark} accessibilityElementsHidden><Text style={styles.brandGlyph}>↗</Text></View>
            <Text style={styles.brand}>Arrow</Text>
          </View>
          <AssistantChat active={mode === 'ask'} />
          <OfflineCalculator active={mode === 'ask'} />
          {deviceFixtureAvailable && (
            <View style={styles.panel}>
              <Text accessibilityRole="header" style={styles.label}>Device Engine Lab</Text>
              <Text style={styles.body}>Try pointing and approving one action inside Arrow’s local demo. It does not interact with other apps.</Text>
              <Button title="Open local lab" secondary onPress={() => {
                void openDeviceFixture().then(
                  () => { void recordAssistantLocalActivity('device_lab', 'opened'); },
                  () => { void recordAssistantLocalActivity('device_lab', 'failed'); Alert.alert('Device Engine Lab', 'Could not open the local demo.'); },
                );
              }} />
              <BluetoothInspector active={mode === 'ask'} />
            </View>
          )}

          {phoneGuideAvailable && (
            <View style={styles.panel}>
              <Text accessibilityRole="header" style={styles.label}>Phone Guide</Text>
              <Text style={styles.body}>Import a screenshot and ask about a selected region. The Guide’s relay settings are separate.</Text>
              <Button title="Open Phone Guide" secondary onPress={() => {
                void openPhoneGuide().then(
                  () => { void recordAssistantLocalActivity('phone_guide', 'opened'); },
                  () => { void recordAssistantLocalActivity('phone_guide', 'failed'); Alert.alert('Phone Guide', 'Could not open the Android guide.'); },
                );
              }} />
            </View>
          )}
          <AssistantLocalData active={mode === 'ask'} />
        </ScrollView>
      </KeyboardAvoidingView>
      {mode === 'pc' && <Remote pairingLink={pairingLink} onPairingLinkUsed={() => setPairingLink('')} />}
    </SafeAreaView>
  );
}

export default function App() {
  return <SafeAreaProvider><ArrowHome /></SafeAreaProvider>;
}

const styles = StyleSheet.create({
  safe: { flex: 1, backgroundColor: color.page },
  hiddenMode: { display: 'none' },
  modeBar: { flexDirection: 'row', alignSelf: 'center', gap: 8, paddingHorizontal: 20, paddingTop: 8 },
  modeTab: { flexShrink: 1, minHeight: 45, justifyContent: 'center', paddingHorizontal: 14, paddingVertical: 8, borderRadius: 12 },
  selectedModeTab: { backgroundColor: color.soft },
  modeText: { color: color.navy, fontSize: 15, fontWeight: '700' },
  content: { width: '100%', maxWidth: 640, alignSelf: 'center', padding: 20, paddingBottom: 32, gap: 16 },
  header: { flexDirection: 'row', alignItems: 'center', gap: 12, paddingTop: 8, paddingBottom: 10 },
  brandMark: { width: 44, height: 44, borderRadius: 14, backgroundColor: color.navy, alignItems: 'center', justifyContent: 'center' },
  brandGlyph: { color: color.paper, fontSize: 26, fontWeight: '700', lineHeight: 32 },
  brand: { color: color.navy, fontSize: 27, fontWeight: '800', letterSpacing: -1.1 },
  panel: { gap: 14, borderRadius: 24, backgroundColor: color.paper, borderWidth: 1, borderColor: color.border, padding: 20 },
  title: { color: color.text, fontSize: 28, fontWeight: '800', letterSpacing: -0.9 },
  body: { color: color.muted, fontSize: 16, lineHeight: 23 },
  label: { color: color.text, fontSize: 15, fontWeight: '700' },
  input: { minHeight: 48, padding: 12, borderWidth: 1, borderColor: color.border, borderRadius: 12, color: color.text, fontSize: 16 },
  button: { minHeight: 46, paddingHorizontal: 14, paddingVertical: 10, justifyContent: 'center', alignItems: 'center', backgroundColor: color.accent, borderRadius: 12 },
  secondary: { backgroundColor: color.soft },
  pressed: { opacity: 0.8 },
  disabled: { opacity: 0.45 },
  buttonText: { color: color.paper, fontSize: 15, fontWeight: '700', textAlign: 'center' },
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
