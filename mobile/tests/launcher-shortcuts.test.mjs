import test from 'node:test';
import assert from 'node:assert/strict';
import shortcuts from '../plugins/withArrowShortcuts.cjs';

const attribute = (name) => ({ $: { 'android:name': name } });
function launcher() {
  return { 'intent-filter': [{ action: [attribute('android.intent.action.MAIN')],
    category: [attribute('android.intent.category.LAUNCHER')] }] };
}

test('launcher metadata is idempotent; other activities are not modified', () => {
  const main = launcher();
  const second = {};
  const manifest = { application: [{ activity: [main, second] }] };
  shortcuts.registerArrowShortcut(manifest);
  shortcuts.registerArrowShortcut(manifest);
  assert.deepEqual(main['meta-data'], [{ $: { 'android:name': 'android.app.shortcuts',
    'android:resource': '@xml/arrow_launcher_shortcuts' } }]);
  assert.deepEqual(second, {});
});

test('rejects missing, competing or conflicting launcher entries without overwriting', () => {
  assert.throws(() => shortcuts.registerArrowShortcut({}), /ambiguous/);
  assert.throws(() => shortcuts.registerArrowShortcut({ application: [{ activity: [launcher(), launcher()] }] }), /ambiguous/);
  const main = launcher();
  main['meta-data'] = [{ $: { 'android:name': 'android.app.shortcuts', 'android:resource': '@xml/other' } }];
  assert.throws(() => shortcuts.registerArrowShortcut({ application: [{ activity: [main] }] }), /unrelated/);
  assert.equal(main['meta-data'][0].$['android:resource'], '@xml/other');
});

test('Android 13-only shortcut opens the existing Guide and passes no input', () => {
  const current = shortcuts.shortcutXml(true);
  assert.match(current, /android:targetPackage="com\.arrowcompanion\.apk"/);
  assert.match(current, /android:targetClass="dev\.arrow\.phone\.MainActivity"/);
  assert.doesNotMatch(current.split('shortcutId="arrow_phone_guide"')[1], /extra|android:data=/);
  assert.doesNotMatch(shortcuts.shortcutXml(false), /arrow_phone_guide|dev\.arrow\.phone/);
});

test('fixed navigation shortcuts are available before and after Android 13 without payloads or implicit handlers', () => {
  for (const version of [false, true]) {
    const xml = shortcuts.shortcutXml(version);
    assert.deepEqual(Array.from(xml.matchAll(/android:data="([^"]+)"/g), m => m[1]), ['arrow://open/chat', 'arrow://open/skills']);
    assert.equal((xml.match(/android:targetClass="com\.arrowcompanion\.apk\.MainActivity"/g) ?? []).length, 2);
    assert.doesNotMatch(xml, /<extra|android:permission|:autoVerify/);
  }
});
