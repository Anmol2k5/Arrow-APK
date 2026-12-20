// Private, transient learner markings. Coordinates are in the scene's 16:9 view, never display pixels.
export type InkPoint = readonly [number, number];
export type InkLine = readonly InkPoint[];
export const MAX_INK_LINES = 16;
export const MAX_INK_POINTS = 40;
export const MAX_INK_HISTORY_POINTS = MAX_INK_LINES * MAX_INK_POINTS;
export function inkPoint(x: number, y: number, width: number, height: number): InkPoint | null {
  if (![x, y, width, height].every(Number.isFinite) || width < 1 || height < 1 ||
    x < 0 || x > width || y < 0 || y > height) return null;
  return [x / width, y / height];
}
export function appendInk(line: InkLine, next: InkPoint | null): InkLine {
  if (!next || line.length >= MAX_INK_POINTS) return line;
  const prev = line.at(-1);
  if (prev && Math.hypot((prev[0] - next[0]) * 16 / 9, prev[1] - next[1]) < .012) return line;
  return [...line, next];
}
export function keepInk(lines: readonly InkLine[], line: InkLine): readonly InkLine[] {
  if (!line.length || lines.length >= MAX_INK_LINES) return lines;
  return [...lines, line.slice(0, MAX_INK_POINTS)];
}
