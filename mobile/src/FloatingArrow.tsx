import * as SecureStore from 'expo-secure-store';
import { type ComponentRef, type ReactNode, useEffect, useMemo, useRef, useState } from 'react';
import {
  AccessibilityInfo, Animated, findNodeHandle, Keyboard, type LayoutChangeEvent, PanResponder, Pressable, ScrollView,
  StyleSheet, Text, TextInput, View,
} from 'react-native';
import { useArrowTheme } from './arrowTheme';
import {
  clampInStage, DEFAULT_CARD, DEFAULT_EDGE, FLOATING_INSET, nearestEdge, placementFraction,
  placementFromFraction, positionFromEdge, shouldStartDrag, type EdgeAnchor, type Point, type Size,
} from './floatingPlacement';

import { decodeCard, decodeDock, placementPreference } from './placementPreferences';

const positionStore = {
  get: (key: string) => SecureStore.getItemAsync(key),
  put: (key: string, value: string) => SecureStore.setItemAsync(key, value, {
    keychainAccessible: SecureStore.WHEN_UNLOCKED_THIS_DEVICE_ONLY,
  }),
};
// Shared across remounts so a previous queued drop cannot win after rotation/remount.
const savedDock = placementPreference(positionStore, 'arrow.ui.launcher-dock.v1', decodeDock);
const savedCard = placementPreference(positionStore, 'arrow.ui.panel-position.v1', decodeCard);

const ORB = { width: 56, height: 56 } as const;
const NO_SIZE = { width: 0, height: 0 };

function useReducedMotion() {
  // Suppress entrance/point motion until the OS preference has been read.
  const [reduced, setReduced] = useState(true);
  useEffect(() => {
    let current = true;
    const changed = AccessibilityInfo.addEventListener('reduceMotionChanged', setReduced);
    void AccessibilityInfo.isReduceMotionEnabled().then((value) => { if (current) setReduced(value); }).catch(() => {});
    return () => { current = false; changed.remove(); };
  }, []);
  return reduced;
}

function useSurfaceDrag(position: Point, stage: Size, surface: Size, onDrop: (next: Point) => Point, animate: boolean) {
  const xy = useRef(new Animated.ValueXY(position)).current;
  const from = useRef<Point | null>(null);
  const geometry = useRef('');
  const pending = useRef(false);
  const options = useRef({ position, stage, surface, onDrop, animate });
  options.current = { position, stage, surface, onDrop, animate };

  useEffect(() => {
    // Size/orientation changes are layout resets rather than continuations of a drag.
    const dimensions = `${stage.width},${stage.height},${surface.width},${surface.height}`;
    const snap = pending.current && geometry.current === dimensions && options.current.animate;
    geometry.current = dimensions;
    pending.current = false;
    from.current = null;
    if (!snap) { xy.setValue(position); return; }
    const motion = Animated.timing(xy, { toValue: position, duration: 140, useNativeDriver: false });
    motion.start();
    return () => motion.stop();
  }, [position.x, position.y, stage.width, stage.height, surface.width, surface.height, xy]);

  const handle = useMemo(() => {
    function at(dx: number, dy: number) {
      const cx = options.current;
      const start = from.current ?? cx.position;
      return clampInStage(cx.stage, cx.surface, { x: start.x + dx, y: start.y + dy });
    }
    return PanResponder.create({
      onMoveShouldSetPanResponderCapture: (_, gesture) =>
        shouldStartDrag(gesture.dx, gesture.dy, gesture.numberActiveTouches),
      onPanResponderGrant: () => {
        xy.stopAnimation();
        from.current = options.current.position;
      },
      onPanResponderMove: (_, gesture) => {
        if (from.current && gesture.numberActiveTouches !== 1) {
          from.current = null;
          xy.setValue(options.current.position);
        } else if (from.current) xy.setValue(at(gesture.dx, gesture.dy));
      },
      onPanResponderRelease: (_, gesture) => {
        if (!from.current) return;
        const next = options.current.onDrop(at(gesture.dx, gesture.dy));
        from.current = null;
        const targetChanges = options.current.position.x !== next.x || options.current.position.y !== next.y;
        if (options.current.animate && targetChanges) pending.current = true;
        else xy.setValue(next);
      },
      onPanResponderTerminate: () => {
        from.current = null;
        xy.setValue(options.current.position);
      },
      onShouldBlockNativeResponder: () => true,
    }).panHandlers;
  }, [xy]);

  return { handle, transform: xy.getTranslateTransform() };
}

function Option({ text, onPress, tone = 'soft', disabled = false }: {
  text: string; onPress: () => void; tone?: 'accent' | 'soft' | 'stop'; disabled?: boolean;
}) {
  const { colors, dark } = useArrowTheme();
  const backgroundColor = tone === 'accent' ? colors.accent : tone === 'stop' ? (dark ? '#FF9A90' : '#AB3027') : colors.soft;
  const color = tone === 'accent' ? colors.onAccent : tone === 'stop' ? (dark ? '#26100E' : '#FFFFFF') : colors.navy;
  return <Pressable accessibilityRole="button" accessibilityState={{ disabled }} disabled={disabled}
    onPress={onPress} style={({ pressed }) => [styles.option, { backgroundColor }, (pressed || disabled) && styles.dim]}>
    <Text style={[styles.optionText, { color }]}>{text}</Text>
  </Pressable>;
}

type Props = {
  children: ReactNode;
  visible: boolean;
  expanded: boolean;
  keyboardVisible: boolean;
  showGuide: boolean;
  onToggle: () => void;
  onMinimize: () => void;
  onClose: () => void;
  onStop: () => void;
  onAsk: (draft?: string) => void;
  onGuide: () => void;
  onTasks: () => void;
};

export function FloatingArrowStage(props: Props) {
  const { colors, dark } = useArrowTheme();
  const reduced = useReducedMotion();
  const [stage, setStage] = useState<Size>(NO_SIZE);
  const [cardMeasuredHeight, setCardMeasuredHeight] = useState(0);
  const [edge, setEdge] = useState<EdgeAnchor>(DEFAULT_EDGE);
  const [cardAnchor, setCardAnchor] = useState<Point>(DEFAULT_CARD);
  useEffect(() => {
    let mounted = true;
    void savedDock.restore((v) => { if (mounted) setEdge(v); });
    void savedCard.restore((v) => { if (mounted) setCardAnchor(v); });
    return () => { mounted = false; };
  }, []);
  function placeEdge(v: EdgeAnchor) { setEdge(v); void savedDock.save(v); }
  function placeCard(v: Point) { setCardAnchor(v); void savedCard.save(v); }
  const [draft, setDraft] = useState('');
  const [paused, setPaused] = useState(false);
  const heading = useRef<ComponentRef<typeof Text> | null>(null);
  const card: Size = {
    width: Math.max(0, Math.min(stage.width - 2 * FLOATING_INSET, 390)),
    height: Math.min(Math.max(0, stage.height - 2 * FLOATING_INSET), cardMeasuredHeight || 330),
  };
  const orbDrag = useSurfaceDrag(positionFromEdge(stage, ORB, edge), stage, ORB, (point) => {
    const next = nearestEdge(stage, ORB, point, edge.side);
    placeEdge(next);
    return positionFromEdge(stage, ORB, next);
  }, !reduced);
  const cardDrag = useSurfaceDrag(placementFromFraction(stage, card, cardAnchor), stage, card, (point) => {
    placeCard(placementFraction(stage, card, point));
    return point;
  }, false);

  useEffect(() => {
    if (!props.expanded || !props.visible) {
      setDraft('');
      setPaused(false);
      setCardMeasuredHeight(0);
    }
  }, [props.expanded, props.visible]);

  function onLayout({ nativeEvent: { layout } }: LayoutChangeEvent) {
    if (stage.width !== layout.width || stage.height !== layout.height) {
      setStage({ width: layout.width, height: layout.height });
    }
  }

  function dock(side: EdgeAnchor['side']) {
    placeEdge({ side, height: edge.height });
    AccessibilityInfo.announceForAccessibility(`Arrow docked to ${side} edge`);
  }

  function moveCard(edge: 'top' | 'bottom' | 'left' | 'right') {
    placeCard(edge === 'top' || edge === 'bottom'
      ? { ...cardAnchor, y: edge === 'top' ? 0 : 1 } :
        { ...cardAnchor, x: edge === 'left' ? 0 : 1 });
    AccessibilityInfo.announceForAccessibility(`Moved panel to ${edge}`);
  }

  const showPanel = props.visible && props.expanded && stage.width >= 64 && stage.height >= 64;
  const showOrb = props.visible && !props.expanded && !props.keyboardVisible && stage.width >= 64 && stage.height >= 64;
  useEffect(() => {
    if (!showPanel) return;
    const frame = requestAnimationFrame(() => {
      const tag = findNodeHandle(heading.current);
      if (tag != null) AccessibilityInfo.setAccessibilityFocus(tag);
    });
    return () => cancelAnimationFrame(frame);
  }, [showPanel]);

  const hide = () => { Keyboard.dismiss(); props.onClose(); };
  return <View style={styles.stage} onLayout={onLayout}>
    {props.children}
    {(showOrb || showPanel) && <View pointerEvents="box-none" style={StyleSheet.absoluteFill}>
      {showPanel && <View pointerEvents="auto" style={[StyleSheet.absoluteFill, {
        backgroundColor: dark ? '#090B1099' : '#2A244554',
      }]} />}
      {showOrb && <Animated.View {...orbDrag.handle} style={[styles.orbAnchor, { transform: orbDrag.transform }]}>
        <Pressable accessibilityRole="button" accessibilityLabel="Open compact Arrow assistant"
          accessibilityHint="Double tap to open. More actions move it to the left or right edge."
          accessibilityActions={[
            { name: 'dock-left', label: 'Dock to left edge' }, { name: 'dock-right', label: 'Dock to right edge' },
            { name: 'dock-top', label: 'Move launcher up' }, { name: 'dock-bottom', label: 'Move launcher down' },
          ]}
          onAccessibilityAction={({ nativeEvent: { actionName } }) => {
            if (actionName === 'dock-left' || actionName === 'dock-right') dock(actionName === 'dock-left' ? 'left' : 'right');
            if (actionName === 'dock-top' || actionName === 'dock-bottom') {
              const upper = actionName === 'dock-top';
              placeEdge({ side: edge.side, height: upper ? 0 : 1 });
              AccessibilityInfo.announceForAccessibility(upper ? 'Launcher moved up' : 'Launcher moved down');
            }
          }}
          onPress={props.onToggle} style={({ pressed }) => [styles.orb, { backgroundColor: colors.accent, borderColor: colors.paper }, pressed && styles.dim]}>
          <Text accessible={false} importantForAccessibility="no" style={[styles.glyph, { color: colors.onAccent }]}>↗</Text>
        </Pressable>
      </Animated.View>}
      {showPanel && <Animated.View accessibilityViewIsModal style={[styles.card, {
        width: card.width, maxHeight: stage.height - 2 * FLOATING_INSET,
        borderColor: colors.border, backgroundColor: colors.paper, transform: cardDrag.transform,
      }]} onLayout={({ nativeEvent: { layout } }) => {
        if (layout.height !== cardMeasuredHeight) setCardMeasuredHeight(layout.height);
      }}>
        <View {...cardDrag.handle} style={[styles.titleRow, { borderBottomColor: colors.border, backgroundColor: colors.surface }]}>
          <View style={[styles.grip, { backgroundColor: colors.muted }]} accessible={false} importantForAccessibility="no" />
          <Text ref={heading} accessibilityRole="header" accessibilityHint="Drag this heading, or use its move actions"
            accessibilityActions={[
              { name: 'move-top', label: 'Move panel to top' }, { name: 'move-bottom', label: 'Move panel to bottom' },
              { name: 'move-left', label: 'Move panel to left' }, { name: 'move-right', label: 'Move panel to right' },
            ]}
            onAccessibilityAction={({ nativeEvent: { actionName } }) => {
              switch (actionName) {
                case 'move-top': moveCard('top'); break;
                case 'move-bottom': moveCard('bottom'); break;
                case 'move-left': moveCard('left'); break;
                case 'move-right': moveCard('right'); break;
              }
            }}
            style={[styles.heading, { color: colors.text }]}>Arrow compact assistant</Text>
        </View>
        <ScrollView keyboardShouldPersistTaps="handled" contentContainerStyle={styles.cardContent}>
          <Text accessibilityLiveRegion="polite" style={[styles.status, { color: colors.muted }]}>
            {paused ? 'Paused. Resume to use the shortcuts; no previous request will restart.' :
              'Ready inside Arrow. Opening this panel stops active Chat and planning requests.'}
          </Text>
          {!paused && <>
            <TextInput accessibilityLabel="Optional draft for Arrow Chat" placeholder="Draft something for Chat"
              placeholderTextColor={colors.muted} value={draft} onChangeText={setDraft}
              maxLength={2_000} multiline style={[styles.input, { color: colors.text, borderColor: colors.border }]} />
            <View style={styles.row}>
              <Option tone="accent" text={draft.trim() ? 'Review draft in Chat' : 'Open Chat'} onPress={() => props.onAsk(draft.trim() || undefined)} />
              <Option text="Voice in Chat" onPress={() => props.onAsk(draft.trim() || undefined)} />
              {props.showGuide && <Option text="Guide" onPress={props.onGuide} />}
              <Option text="Manual task plan" onPress={props.onTasks} />
            </View>
          </>}
          <View style={styles.row}>
            <Option text={paused ? 'Resume shortcuts' : 'Pause shortcuts'} onPress={() => { Keyboard.dismiss(); setPaused(!paused); }} />
            <Option text="Minimize" onPress={() => { Keyboard.dismiss(); props.onMinimize(); }} />
            <Option text="Close" onPress={hide} />
          </View>
          <Text style={[styles.status, { color: colors.muted }]}>No microphone, screenshots, or actions start from the panel itself.</Text>
        </ScrollView>
        <View style={[styles.stopRow, { borderTopColor: colors.border }]}>
          <Option tone="stop" text="Stop" onPress={() => { Keyboard.dismiss(); setDraft(''); setPaused(true); props.onStop(); }} />
        </View>
      </Animated.View>}
    </View>}
  </View>;
}

const styles = StyleSheet.create({
  stage: { flex: 1, overflow: 'hidden' },
  orbAnchor: { position: 'absolute', top: 0, left: 0, width: ORB.width, height: ORB.height },
  orb: { flex: 1, borderRadius: 22, borderWidth: 2, alignItems: 'center', justifyContent: 'center',
    elevation: 5, shadowColor: '#17122B', shadowOpacity: 0.26, shadowRadius: 9, shadowOffset: { width: 0, height: 3 } },
  glyph: { fontSize: 26, fontWeight: '900' },
  card: { position: 'absolute', top: 0, left: 0, borderWidth: 1, borderRadius: 22, overflow: 'hidden',
    elevation: 8, shadowColor: '#17122B', shadowOpacity: 0.28, shadowRadius: 13, shadowOffset: { width: 0, height: 4 } },
  titleRow: { minHeight: 48, paddingVertical: 7, paddingHorizontal: 15, borderBottomWidth: StyleSheet.hairlineWidth, gap: 5, alignItems: 'center' },
  grip: { width: 32, height: 3, borderRadius: 2, opacity: 0.6 },
  heading: { fontSize: 16, fontWeight: '800', textAlign: 'center' },
  cardContent: { padding: 12, gap: 9 },
  stopRow: { borderTopWidth: StyleSheet.hairlineWidth, flexDirection: 'row', justifyContent: 'flex-end', padding: 8 },
  option: { minHeight: 44, paddingHorizontal: 11, paddingVertical: 7, borderRadius: 11, justifyContent: 'center', flexShrink: 1 },
  optionText: { fontSize: 14, fontWeight: '800', textAlign: 'center' },
  input: { minHeight: 48, maxHeight: 88, fontSize: 16, lineHeight: 21, padding: 9, borderWidth: 1, borderRadius: 12 },
  row: { flexDirection: 'row', flexWrap: 'wrap', gap: 7 },
  status: { fontSize: 13, lineHeight: 17 },
  dim: { opacity: 0.70 },
});
