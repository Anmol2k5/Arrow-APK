import assert from 'node:assert/strict';
import test from 'node:test';
import {
  clampInStage, DEFAULT_EDGE, FLOATING_INSET, nearestEdge, placementFraction, placementFromFraction,
  positionFromEdge, shouldStartDrag,
} from '../src/floatingPlacement.ts';

const orb = { width: 56, height: 56 };
const portrait = { width: 360, height: 552 };

test('launcher clamps to owned app stage before snapping to the nearest vertical edge', () => {
  assert.deepEqual(clampInStage(portrait, orb, { x: -500, y: 9_000 }), { x: 8, y: 488 });
  assert.deepEqual(nearestEdge(portrait, orb, { x: -500, y: 9_000 }, 'right'), { side: 'left', height: 1 });
  assert.deepEqual(nearestEdge(portrait, orb, { x: 500, y: -30 }, 'left'), { side: 'right', height: 0 });
  assert.deepEqual(nearestEdge(portrait, orb, { x: 152, y: 248 }, 'left'), { side: 'left', height: 0.5 });
});

test('normalized right-edge dock stays within its workspace through layout changes', () => {
  const p = positionFromEdge(portrait, orb, DEFAULT_EDGE);
  assert.equal(p.x, portrait.width - orb.width - FLOATING_INSET);
  const rotated = { width: 552, height: 245 };
  const q = positionFromEdge(rotated, orb, DEFAULT_EDGE);
  assert.equal(q.x, rotated.width - orb.width - FLOATING_INSET);
  assert.ok(q.y < rotated.height - orb.height);
  assert.ok(q.y < p.y);
});

test('moveable panel roundtrips normalized positions and remains bounded on small layouts', () => {
  const card = { width: 260, height: 210 };
  assert.deepEqual(placementFraction(portrait, card, placementFromFraction(portrait, card, { x: 0.5, y: 0.25 })), { x: 0.5, y: 0.25 });
  assert.deepEqual(placementFromFraction({ width: 260, height: 142 }, card, { x: 1, y: 1 }), { x: 0, y: 0 });
  assert.deepEqual(clampInStage(portrait, orb, { x: Infinity, y: NaN }), { x: 8, y: 8 });
});

test('move threshold rejects short taps, non-finite values, and multi-touch drags', () => {
  assert.equal(shouldStartDrag(0, 0, 1), false);
  assert.equal(shouldStartDrag(5, 5, 1), false);
  assert.equal(shouldStartDrag(6, 6, 1), true);
  assert.equal(shouldStartDrag(60, 60, 2), false);
  assert.equal(shouldStartDrag(Infinity, 0, 1), false);
});
