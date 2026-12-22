import assert from 'node:assert/strict';
import test from 'node:test';
import plugin from '../plugins/withArrowAssistantOverlay.cjs';

const SAW = 'android.permission.SYSTEM_ALERT_WINDOW';
const SPECIAL = 'android.permission.FOREGROUND_SERVICE_SPECIAL_USE';
const MIC = 'android.permission.FOREGROUND_SERVICE_MICROPHONE';
const NOTIFY = 'android.permission.POST_NOTIFICATIONS';
const WAKE = 'dev.arrow.apk.WakeService';
const SETUP = 'dev.arrow.apk.WakeSetupActivity';
const AGENT = 'dev.arrow.apk.PhoneAgentService';
const SERVICE = 'dev.arrow.apk.ArrowShortcutOverlayService';
const fixture = () => ({ application: [{ service: [{ $: { 'android:name': 'KeepThis' } }] }],
  'uses-permission': [{ $: { 'android:name': SAW, 'tools:node': 'remove' } }, { $: { 'android:name': 'android.permission.INTERNET' } }] });
const get = (nodes, key) => nodes.map(n => n.$[key]);
test('opt-in overlay has exactly one private special-use foreground service and explicit permission', () => {
  const m = fixture();
  for (let i = 0; i < 2; i++) plugin.applyOverlayPolicy(m, true);
  assert.deepEqual(get(m['uses-permission'], 'android:name'), ['android.permission.INTERNET', SAW, 'android.permission.FOREGROUND_SERVICE', SPECIAL, MIC, NOTIFY]);
  assert.equal(m['uses-permission'][1].$['tools:node'], undefined);
  assert.deepEqual(get(m.application[0].service, 'android:name'), ['KeepThis', SERVICE, WAKE, AGENT]);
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

test('overlay adds only a system-bound opt-in agent and preserves the separate inspector', () => {
  const m = fixture();
  const inspector = { $: { 'android:name': 'dev.arrow.apk.BluetoothSettingsObserver' } };
  m.application[0].service.push(inspector);
  for (const enabled of [true, true, false, true]) {
    plugin.applyOverlayPolicy(m, enabled);
    const services = m.application[0].service;
    assert.equal(services[1], inspector);
    const agents = services.filter(s => s.$['android:name'] === AGENT);
    assert.equal(agents.length, Number(enabled));
    if (!enabled) continue;
    const [agent] = agents;
    assert.equal(agent.$['android:permission'], 'android.permission.BIND_ACCESSIBILITY_SERVICE');
    assert.equal(agent.$['android:exported'], 'true');
    assert.equal(agent.$['android:label'], '@string/arrow_phone_agent_label');
    assert.deepEqual(get(agent['intent-filter'][0].action, 'android:name'), ['android.accessibilityservice.AccessibilityService']);
    assert.deepEqual(get(agent['meta-data'], 'android:resource'), ['@xml/arrow_phone_agent_service']);
  }
});


test('wake service and activity are private, filter-free, and Overlay-only', () => {
  const m = plugin.applyOverlayPolicy(fixture(), true);
  assert.deepEqual(m.application[0].service.find(s => s.$['android:name'] === WAKE), { $: {
    'android:name': WAKE, 'android:exported': 'false', 'android:foregroundServiceType': 'microphone',
    'android:stopWithTask': 'false',
  } });
  assert.deepEqual(m.application[0].activity, [{ $: { 'android:name': SETUP, 'android:exported': 'false' } }]);
  plugin.applyOverlayPolicy(m, false);
  assert.deepEqual(m.application[0].activity, []);
  assert.ok(!get(m['uses-permission'], 'android:name').includes(MIC));
  assert.ok(!get(m['uses-permission'], 'android:name').includes(NOTIFY));
});
