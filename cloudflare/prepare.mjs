import { createHash, randomUUID, sign, verify } from 'node:crypto';
import { execFileSync } from 'node:child_process';
import { mkdirSync, readFileSync, writeFileSync } from 'node:fs';
import { join, resolve } from 'node:path';
import { fileURLToPath } from 'node:url';

process.chdir(fileURLToPath(new URL('.', import.meta.url)));
const host = process.env.ARROW_WORKERS_SUBDOMAIN;
if (!host || !process.env.ARROW_UPDATE_KEY) throw Error('Set ARROW_WORKERS_SUBDOMAIN and ARROW_UPDATE_KEY (absolute private key path)');
const mobile = resolve('../mobile');
const run = (tool, ...args) => execFileSync(process.execPath, [
  join(mobile, 'node_modules', tool, tool === 'expo' ? 'bin/cli' : 'bin/cli.js'), ...args,
], {
  cwd: mobile, encoding: 'utf8', stdio: ['ignore', 'pipe', 'inherit'],
});
const { runtimeVersion } = JSON.parse(run('expo-updates', 'runtimeversion:resolve', '--platform', 'android'));
if (!/^[a-f0-9]{40,64}$/.test(runtimeVersion)) throw Error('Expected Android fingerprint');
const origin = 'https://arrow-updates.' + host + '.workers.dev';
const config = JSON.parse(run('expo', 'config', '--type', 'public', '--json'));
if (config.updates.url !== origin + '/manifest') throw Error('Unexpected update origin');
const cert = readFileSync('../mobile/update-cert/certificate.pem');
const key = readFileSync(process.env.ARROW_UPDATE_KEY);
const dist = join(mobile, 'dist');
run('expo', 'export', '--platform', 'android', '--max-workers', '2');
const android = JSON.parse(readFileSync(join(dist, 'metadata.json'))).fileMetadata.android;
mkdirSync('public/assets', { recursive: true });

function asset(path, ext, contentType) {
  if (!/^[a-z0-9]+$/i.test(ext)) throw Error('Invalid asset extension');
  const bytes = readFileSync(join(dist, path));
  if (bytes.length > 25 * 1024 * 1024) throw Error('Worker asset exceeds 25 MiB');
  const hash = createHash('sha256').update(bytes).digest('base64url');
  const fileExtension = '.' + ext;
  const name = '/assets/' + hash + fileExtension;
  writeFileSync('public' + name, bytes);
  return { key: hash, hash, fileExtension, contentType, url: origin + name };
}
const body = JSON.stringify({
  id: randomUUID(), createdAt: new Date().toISOString(), runtimeVersion,
  launchAsset: asset(android.bundle, 'hbc', 'application/javascript'),
  assets: android.assets.map(a => asset(a.path, a.ext, 'application/octet-stream')),
  metadata: {}, extra: { expoClient: config },
});
const signature = sign('sha256', Buffer.from(body), key);
if (!verify('sha256', Buffer.from(body), cert, signature)) throw Error('Signing key does not match APK certificate');
writeFileSync('release.json', JSON.stringify({ body, signature: signature.toString('base64') }));
console.log('Prepared', origin, 'for Android runtime', runtimeVersion);
