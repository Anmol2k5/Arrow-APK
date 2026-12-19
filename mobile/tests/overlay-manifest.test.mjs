import assert from 'node:assert/strict';
import test from 'node:test';
import plugin from '../plugins/withArrowAssistantOverlay.cjs';

const SAW = 'android.permission.SYSTEM_ALERT_WINDOW';
const SPECIAL = 'android.permission.FOREGROUND_SERVICE_SPECIAL_USE';
const SERVICE = 'dev.arrow.apk.ArrowShortcutOverlayService';
const fixture = () => ({ application: [{ service: [{ $: { 'android:name': 'KeepThis' } }] }],
  'uses-permission': [{ $: { 'android:name': SAW, 'tools:node': 'remove' } }, { $: { 'android:name': 'android.permission.INTERNET' } }] });
const get = (nodes, key) => nodes.map(n => n.$[key]);
test('opt-in overlay has exactly one private special-use foreground service and explicit permission', () => {
  const m = fixture();
  for (let i = 0; i < 2; i++) plugin.applyOverlayPolicy(m, true);
  assert.deepEqual(get(m['uses-permission'], 'android:name'), ['android.permission.INTERNET', SAW, 'android.permission.FOREGROUND_SERVICE', SPECIAL]);
  assert.equal(m['uses-permission'][1].$['tools:node'], undefined);
  assert.deepEqual(get(m.application[0].service, 'android:name'), ['KeepThis', SERVICE]);
  const svc = m.application[0].service[1];
  assert.equal(svc.$['android:foregroundServiceType'], 'specialUse');
  assert.equal(svc.$['android:stopWithTask'], 'true');
  assert.equal(svc.$['android:exported'], 'false');
  assert.equal(svc['intent-filter'], undefined);
  assert.equal(svc.property[0].$['android:name'], 'android.app.PROPERTY_SPECIAL_USE_FGS_SUBTYPE');
});
test('standard build does not register or permit the overlay and preserves Expo removal marker', () => {
  const m = plugin.applyOverlayPolicy(fixture(), false);
  assert.equal(m['uses-permission'][0].$['tools:node'], 'remove');
  assert.deepEqual(get(m.application[0].service, 'android:name'), ['KeepThis']);
  plugin.applyOverlayPolicy(m, true);
  plugin.applyOverlayPolicy(m, false);
  assert.ok(!get(m['uses-permission'], 'android:name').includes(SAW));
  assert.ok(!get(m['uses-permission'], 'android:name').includes(SPECIAL));
  assert.deepEqual(get(m.application[0].service, 'android:name'), ['KeepThis']);
});
