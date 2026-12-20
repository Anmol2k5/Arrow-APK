import test from 'node:test';
import assert from 'node:assert/strict';
import { INITIAL_MANUAL_LAUNCH, LAUNCH_PREVIEW_MS, reduceManualLaunch, shortcutPreview } from '../src/manualAppLaunchCore.ts';

const token = 'f9157fb2-77a4-4f06-ba14-841332f17b98';
const resolved = (state, packageName) => reduceManualLaunch(state, {
  type: 'resolved', revision: state.revision, now: 100, raw: { token, packageName },
});
const choose = (target) => reduceManualLaunch(INITIAL_MANUAL_LAUNCH, { type: 'choose', target });

test('only fixed YouTube and Calculator packages can pass the shortcut preview', () => {
  for (const [target, pkg] of [['youtube', 'com.google.android.youtube'], ['calculator', 'com.android.calculator2'],
    ['calculator', 'com.google.android.calculator']]) {
    const state = resolved(choose(target), pkg);
    assert.equal(state.phase, 'preview');
    assert.equal(state.preview.packageName, pkg);
  }
  for (const id of ['com.android.calculator2', 'intent://calculator', '__proto__']) assert.equal(choose(id), INITIAL_MANUAL_LAUNCH);
  for (const pkg of ['com.evil.youtube', 'com.google.android.calculator', 'https://youtube.com']) {
    assert.equal(resolved(choose('youtube'), pkg).phase, 'unavailable');
  }
  assert.equal(shortcutPreview({ token, packageName: 'com.google.android.youtube', uri: 'https://www.youtube.com' }, 'youtube'), null);
});

test('launch is a one-shot action and accepted means only Android accepted the request', () => {
  const pending = choose('youtube');
  assert.equal(reduceManualLaunch(pending, { type: 'confirm', revision: pending.revision, now: 120 }), pending);
  const preview = resolved(pending, 'com.google.android.youtube');
  const opening = reduceManualLaunch(preview, { type: 'confirm', revision: preview.revision, now: 120 });
  assert.equal(opening.phase, 'opening');
  assert.equal('preview' in opening, false);
  for (const event of [{ type: 'confirm', revision: preview.revision, now: 150 },
    { type: 'result', revision: preview.revision, accepted: true }, { type: 'lose-focus' }]) {
    assert.equal(reduceManualLaunch(opening, event), opening);
  }
  assert.equal(reduceManualLaunch(opening, { type: 'result', revision: opening.revision, accepted: true }).phase, 'accepted');
  assert.equal(reduceManualLaunch(opening, { type: 'result', revision: opening.revision, accepted: false }).phase, 'unavailable');
});

test('blur, cancel, expiration and time rollback invalidate outstanding previews', () => {
  const pending = choose('calculator');
  const canceled = reduceManualLaunch(pending, { type: 'stop' });
  assert.equal(reduceManualLaunch(canceled, {
    type: 'resolved', revision: pending.revision, now: 100,
    raw: { token, packageName: 'com.android.calculator2' },
  }), canceled);
  const preview = resolved(pending, 'com.android.calculator2');
  for (const event of [{ type: 'lose-focus' }, { type: 'expire' },
    { type: 'confirm', revision: preview.revision, now: 100 + LAUNCH_PREVIEW_MS },
    { type: 'confirm', revision: preview.revision, now: 99 }]) {
    const cleared = reduceManualLaunch(preview, event);
    assert.equal(cleared.phase, 'idle');
    assert.equal(reduceManualLaunch(cleared, { type: 'confirm', revision: preview.revision, now: 120 }), cleared);
  }
});
