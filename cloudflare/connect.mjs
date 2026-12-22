import { execFileSync } from 'node:child_process';
import { existsSync, mkdirSync, copyFileSync, constants } from 'node:fs';
import { homedir } from 'node:os';
import { join, resolve } from 'node:path';
import { fileURLToPath } from 'node:url';

process.chdir(fileURLToPath(new URL('.', import.meta.url)));
if (execFileSync('git', ['branch', '--show-current'], { encoding: 'utf8' }).trim() !== 'vansh-dev') {
  throw Error('Switch to vansh-dev before preparing an update.');
}
const dry = process.argv.includes('--dry-run');
const mobile = resolve('../mobile');
const signing = join(homedir(), 'arrow-signing');
const key = join(signing, 'private-key.pem');
const certificate = join(mobile, 'update-cert/certificate.pem');
const run = (file, ...args) => execFileSync(process.execPath, [file, ...args], { stdio: 'inherit' });
const wrangler = resolve('node_modules/wrangler/bin/wrangler.js');
const expo = join(mobile, 'node_modules/expo/bin/cli');
if (![expo, wrangler].every(file => existsSync(file))) throw Error('Run npm ci in both mobile and cloudflare first.');
process.env.ARROW_WORKERS_SUBDOMAIN = 'vansh10180410';
process.env.ARROW_UPDATE_KEY = key;
process.env.EXPO_NO_TELEMETRY = '1';
if (!existsSync(certificate)) {
  const backup = join(signing, 'certificate.pem');
  if (!existsSync(key) && !existsSync(backup)) {
    mkdirSync(signing, { mode: 0o700 });
    process.umask(0o077);
    run(join(mobile, 'node_modules/expo-updates/bin/cli.js'), 'codesigning:generate',
      '--key-output-directory', signing, '--certificate-output-directory', signing,
      '--certificate-validity-duration-years', '5', '--certificate-common-name', 'ArrowDev');
  }
  if (!existsSync(key)) throw Error('Restore your arrow-signing backup.');
  mkdirSync(join(mobile, 'update-cert'), { recursive: true });
  copyFileSync(backup, certificate, constants.COPYFILE_EXCL);
}
if (!existsSync(key)) throw Error('Restore the original arrow-signing folder from backup.');
console.log('Keep a private backup of', signing);
// Wrangler reuses its cached session. Login separately with --browser=false if needed.
process.chdir(mobile);
if (!existsSync('android')) run(expo, 'prebuild', '--platform', 'android', '--no-install');
process.chdir('../cloudflare');
run('prepare.mjs');
run(wrangler, 'deploy', '--dry-run');
if (!dry) run(wrangler, 'deploy');
