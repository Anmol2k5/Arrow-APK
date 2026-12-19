const { withAndroidManifest } = require('expo/config-plugins');
const NAME = 'dev.arrow.apk.ArrowShortcutOverlayService';
const SAW = 'android.permission.SYSTEM_ALERT_WINDOW';
const PERMISSIONS = [SAW, 'android.permission.FOREGROUND_SERVICE', 'android.permission.FOREGROUND_SERVICE_SPECIAL_USE'];
const PROPERTY = 'android.app.PROPERTY_SPECIAL_USE_FGS_SUBTYPE';
const SUBTYPE = 'Arrow user-started local shortcut';

function applyOverlayPolicy(manifest, enabled) {
  const app = manifest.application?.[0];
  if (!app) throw new Error('Arrow application node is missing.');
  app.service = (app.service ?? []).filter(s => s.$?.['android:name'] !== NAME);
  manifest['uses-permission'] = (manifest['uses-permission'] ?? []).filter(p => {
    const name = p.$?.['android:name'];
    if (name === SAW) return !enabled && p.$?.['tools:node'] === 'remove';
    if (name === PERMISSIONS[2]) return false;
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
