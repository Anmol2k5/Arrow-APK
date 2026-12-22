const { withAndroidManifest } = require('expo/config-plugins');
const NAME = 'dev.arrow.apk.ArrowShortcutOverlayService';
const AGENT = 'dev.arrow.apk.PhoneAgentService';
const WAKE = 'dev.arrow.apk.WakeService';
const WAKE_SETUP = 'dev.arrow.apk.WakeSetupActivity';
const MICROPHONE_FGS = 'android.permission.FOREGROUND_SERVICE_MICROPHONE';
const NOTIFICATIONS = 'android.permission.POST_NOTIFICATIONS';
const addedNotifications = new WeakSet();
const SAW = 'android.permission.SYSTEM_ALERT_WINDOW';
const PERMISSIONS = [SAW, 'android.permission.FOREGROUND_SERVICE', 'android.permission.FOREGROUND_SERVICE_SPECIAL_USE'];
const PROPERTY = 'android.app.PROPERTY_SPECIAL_USE_FGS_SUBTYPE';
const SUBTYPE = 'Arrow user-started local shortcut';

function applyOverlayPolicy(manifest, enabled) {
  const app = manifest.application?.[0];
  if (!app) throw new Error('Arrow application node is missing.');
  app.service = (app.service ?? []).filter(s => ![NAME, AGENT, WAKE].includes(s.$?.['android:name']));
  app.activity = (app.activity ?? []).filter(a => a.$?.['android:name'] !== WAKE_SETUP);
  manifest['uses-permission'] = (manifest['uses-permission'] ?? []).filter(p => {
    const name = p.$?.['android:name'];
    if (name === SAW) return !enabled && p.$?.['tools:node'] === 'remove';
    if (name === PERMISSIONS[2] || name === MICROPHONE_FGS) return false;
    if (name === NOTIFICATIONS && addedNotifications.has(p)) return false;
    return !enabled || !PERMISSIONS.includes(name);
  });
  if (enabled) {
    manifest['uses-permission'].push(...PERMISSIONS.map(n => ({ $: { 'android:name': n } })));
    app.service.push({
      $: {
        'android:name': NAME, 'android:exported': 'false', 'android:foregroundServiceType': 'specialUse',
        'android:stopWithTask': 'true',
      },
      property: [{ $: { 'android:name': PROPERTY, 'android:value': SUBTYPE } }],
    });
    manifest['uses-permission'].push({ $: { 'android:name': MICROPHONE_FGS } });
    if (!manifest['uses-permission'].some(p => p.$?.['android:name'] === NOTIFICATIONS)) {
      const notification = { $: { 'android:name': NOTIFICATIONS } };
      addedNotifications.add(notification);
      manifest['uses-permission'].push(notification);
    }
    app.activity.push({ $: { 'android:name': WAKE_SETUP, 'android:exported': 'false' } });
    app.service.push({ $: {
      'android:name': WAKE, 'android:exported': 'false', 'android:foregroundServiceType': 'microphone',
      'android:stopWithTask': 'false',
    } });
    // Android binds this separately from the read-only Bluetooth inspector.
    // Registering the service does not enable it or start a control session.
    app.service.push({
      $: {
        'android:name': AGENT, 'android:exported': 'true',
        'android:label': '@string/arrow_phone_agent_label',
        'android:permission': 'android.permission.BIND_ACCESSIBILITY_SERVICE',
      },
      'intent-filter': [{ action: [{ $: { 'android:name': 'android.accessibilityservice.AccessibilityService' } }] }],
      'meta-data': [{ $: {
        'android:name': 'android.accessibilityservice',
        'android:resource': '@xml/arrow_phone_agent_service',
      } }],
    });
  }
  return manifest;
}
module.exports = function withArrowAssistantOverlay(config) {
  const enabled = process.env.ARROW_ENABLE_ASSISTANT_OVERLAY === '1';
  if (enabled && config.android?.blockedPermissions) {
    config.android.blockedPermissions = config.android.blockedPermissions.filter(p => p !== SAW);
  }
  return withAndroidManifest(config, mod => {
    applyOverlayPolicy(mod.modResults.manifest, enabled);
    return mod;
  });
};
module.exports.applyOverlayPolicy = applyOverlayPolicy;
