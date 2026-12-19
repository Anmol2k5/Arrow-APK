// In-app layout only. No device screen coordinates or external targets.
export type Size = Readonly<{ width: number; height: number }>;
export type Point = Readonly<{ x: number; y: number }>;
export type Side = 'left' | 'right';
export type EdgeAnchor = Readonly<{ side: Side; height: number }>;
export const FLOATING_INSET = 8;
export const DEFAULT_EDGE: EdgeAnchor = { side: 'right', height: 0.92 };
export const DEFAULT_CARD: Point = { x: 0.5, y: 0.58 };
const finite = (value: number) => Number.isFinite(value) ? value : 0;
const clamp = (n: number, max: number) => Math.max(0, Math.min(max, finite(n)));

function span(stage: number, widget: number) {
  const available = Math.max(0, finite(stage) - Math.max(0, finite(widget)));
  const inset = Math.min(FLOATING_INSET, available / 2);
  return { inset, travel: available - 2 * inset };
}

export function clampInStage(stage: Size, widget: Size, point: Point): Point {
  const x = span(stage.width, widget.width), y = span(stage.height, widget.height);
  return { x: x.inset + clamp(point.x - x.inset, x.travel), y: y.inset + clamp(point.y - y.inset, y.travel) };
}

export function placementFromFraction(stage: Size, widget: Size, fraction: Point): Point {
  const x = span(stage.width, widget.width), y = span(stage.height, widget.height);
  return { x: x.inset + x.travel * clamp(fraction.x, 1), y: y.inset + y.travel * clamp(fraction.y, 1) };
}

export function placementFraction(stage: Size, widget: Size, point: Point): Point {
  const x = span(stage.width, widget.width), y = span(stage.height, widget.height);
  const inside = clampInStage(stage, widget, point);
  return { x: x.travel === 0 ? 0.5 : (inside.x - x.inset) / x.travel,
    y: y.travel === 0 ? 0.5 : (inside.y - y.inset) / y.travel };
}

export function positionFromEdge(stage: Size, widget: Size, edge: EdgeAnchor): Point {
  return placementFromFraction(stage, widget, { x: edge.side === 'right' ? 1 : 0, y: edge.height });
}

export function nearestEdge(stage: Size, widget: Size, point: Point, fallback: Side): EdgeAnchor {
  const relative = placementFraction(stage, widget, point);
  return { side: relative.x === 0.5 ? fallback : relative.x > 0.5 ? 'right' : 'left', height: relative.y };
}

export function shouldStartDrag(dx: number, dy: number, touches: number): boolean {
  return touches === 1 && Number.isFinite(dx) && Number.isFinite(dy) && Math.hypot(dx, dy) >= 8;
}
