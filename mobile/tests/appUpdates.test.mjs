import test from 'node:test';
import assert from 'node:assert/strict';
import configure from '../app.config.ts';
import app from '../app.json' with { type: 'json' };

const config = app.expo;
delete process.env.ARROW_WORKERS_SUBDOMAIN;

test('unlinked APK stays offline for app updates', () => {
  delete process.env.ARROW_EAS_PROJECT_ID;
  const build = configure({ config });
  assert.deepEqual(build.updates, { enabled: false });
  assert.equal(build.android.package, config.android.package);
});

test('updates use only the linked Expo project, the dev channel and matching runtime', () => {
  const id = '11111111-1111-4111-8111-111111111111';
  process.env.ARROW_EAS_PROJECT_ID = id;
  const build = configure({ config });
  assert.equal(build.extra.eas.projectId, id);
  assert.equal(build.updates.url, 'https://u.expo.dev/' + id);
  assert.equal(build.updates.requestHeaders['expo-channel-name'], 'vansh-dev');
  assert.equal(build.updates.checkAutomatically, 'NEVER');
  assert.equal(build.runtimeVersion.policy, 'fingerprint');
});

test('rejects a URL supplied in place of the Expo project UUID', () => {
  process.env.ARROW_EAS_PROJECT_ID = 'https://example.org';
  assert.throws(() => configure({ config }), /UUID/);
});

test('Cloudflare takes priority and requires a pinned signing certificate', () => {
  process.env.ARROW_WORKERS_SUBDOMAIN = 'arrow-test';
  const { updates } = configure({ config });
  assert.equal(updates.url, 'https://arrow-updates.arrow-test.workers.dev/manifest');
  assert.equal(updates.codeSigningCertificate, './update-cert/certificate.pem');
  assert.equal(updates.checkAutomatically, 'NEVER');
  process.env.ARROW_WORKERS_SUBDOMAIN = 'example.org/path';
  assert.throws(() => configure({ config }), /account label/);
});
