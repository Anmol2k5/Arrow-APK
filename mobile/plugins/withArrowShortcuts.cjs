const { withAndroidManifest, withDangerousMod } = require('expo/config-plugins');
const fs = require('node:fs/promises');
const path = require('node:path');

const APP_ID = 'com.arrowcompanion.apk';
const GUIDE = 'dev.arrow.phone.MainActivity';
const META = 'android.app.shortcuts';
const RESOURCE = '@xml/arrow_launcher_shortcuts';
const XML_START = '<?xml version="1.0" encoding="utf-8"?>\n';
const XML_NS = 'http://schemas.android.com/apk/res/android';

function registerArrowShortcut(manifest) {
  const launchers = (manifest.application ?? []).flatMap((app) => app.activity ?? []).filter(
    (activity) => (activity['intent-filter'] ?? []).some(
      (filter) => (filter.action ?? []).some((a) => a.$['android:name'] === 'android.intent.action.MAIN')
        && (filter.category ?? []).some((c) => c.$['android:name'] === 'android.intent.category.LAUNCHER')));
  if (launchers.length !== 1) throw new Error('Arrow launcher activity is missing or ambiguous.');
  const launcher = launchers[0];
  const meta = launcher['meta-data'] ?? (launcher['meta-data'] = []);
  const existing = meta.filter((node) => node.$['android:name'] === META);
  if (existing.length > 1 || (existing.length && existing[0].$['android:resource'] !== RESOURCE)) {
    throw new Error('Launcher already declares unrelated shortcuts.');
  }
  if (!existing.length) meta.push({ $: { 'android:name': META, 'android:resource': RESOURCE } });
  return manifest;
}

function shortcutXml(supported) {
  // Android launcher shortcuts, not a drawing/monitoring permission. Only route names are passed.
  const routes = ['chat', 'skills'].map((route) => `  <shortcut android:shortcutId="arrow_open_${route}" android:enabled="true"
      android:shortcutShortLabel="@string/arrow_shortcut_${route}">
    <intent android:action="android.intent.action.VIEW" android:data="arrow://open/${route}"
        android:targetPackage="${APP_ID}" android:targetClass="${APP_ID}.MainActivity"/>
  </shortcut>`).join('\n');
  return XML_START + `<shortcuts xmlns:android="${XML_NS}">
${routes}
${supported ? `  <shortcut android:shortcutId="arrow_phone_guide" android:enabled="true"
      android:shortcutShortLabel="@string/arrow_guide_shortcut_label">
    <intent android:action="android.intent.action.VIEW"
        android:targetPackage="${APP_ID}" android:targetClass="${GUIDE}"/>
  </shortcut>` : ''}
</shortcuts>
`;
}

function withArrowShortcuts(config) {
  if (config.android?.package !== APP_ID) throw new Error('Arrow launcher shortcut expects the Arrow app id.');
  config = withAndroidManifest(config, (mod) => {
    registerArrowShortcut(mod.modResults.manifest);
    return mod;
  });
  return withDangerousMod(config, ['android', async (mod) => {
    const res = path.join(mod.modRequest.platformProjectRoot, 'app', 'src', 'main', 'res');
    const targeted = {
      'xml/arrow_launcher_shortcuts.xml': shortcutXml(false),
      'xml-v33/arrow_launcher_shortcuts.xml': shortcutXml(true),
      'values/arrow_launcher_shortcuts.xml': XML_START +
        '<resources><string name="arrow_guide_shortcut_label">Phone Guide</string><string name="arrow_shortcut_chat">Chat</string><string name="arrow_shortcut_skills">Skills</string></resources>\n',
    };
    for (const [relative, body] of Object.entries(targeted)) {
      const destination = path.join(res, relative);
      await fs.mkdir(path.dirname(destination), { recursive: true });
      await fs.writeFile(destination, body);
    }
    return mod;
  }]);
}

module.exports = withArrowShortcuts;
module.exports.registerArrowShortcut = registerArrowShortcut;
module.exports.shortcutXml = shortcutXml;
