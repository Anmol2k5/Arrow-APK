import { fetch } from 'expo/fetch';
import * as SecureStore from 'expo-secure-store';

import { cleanQuestion, isClickTarget, readAskStream, readDevice } from './protocol';
import type { AskRecord, Device, Pairing } from './protocol';

const deviceKey = 'arrow.paired-device.v1';
export const maxAudioBytes = 256 * 1024;

export class ConnectionError extends Error {
  readonly expired: boolean;

  constructor(message: string, expired = false) {
    super(message);
    this.expired = expired;
  }
}

export async function loadDevice(): Promise<Device | null> {
  const saved = await SecureStore.getItemAsync(deviceKey);
  if (!saved) return null;
  try {
    return readDevice(JSON.parse(saved), __DEV__);
  } catch {
    await deleteDevice();
    return null;
  }
}

export async function saveDevice(device: Device): Promise<void> {
  await SecureStore.setItemAsync(deviceKey, JSON.stringify(device), {
    keychainAccessible: SecureStore.WHEN_UNLOCKED_THIS_DEVICE_ONLY,
  });
}

export function deleteDevice(): Promise<void> {
  return SecureStore.deleteItemAsync(deviceKey);
}

async function call(
  origin: string,
  path: '/v1/pair' | '/v1/device' | '/v1/ask' | '/v1/transcribe' | '/v1/click',
  signal: AbortSignal,
  options: { token?: string; body?: object; streamed?: boolean } = {},
) {
  const headers: Record<string, string> = { Accept: options.streamed ? 'application/x-ndjson' : 'application/json' };
  if (options.token) headers.Authorization = `Bearer ${options.token}`;
  if (options.body) headers['Content-Type'] = 'application/json';
  let response: Awaited<ReturnType<typeof fetch>>;
  try {
    response = await fetch(`${origin}${path}`, {
      method: options.body ? 'POST' : 'GET',
      body: options.body ? JSON.stringify(options.body) : undefined,
      headers,
      credentials: 'omit',
      redirect: 'error',
      signal,
    });
  } catch {
    if (signal.aborted) throw new ConnectionError('Request cancelled.');
    throw new ConnectionError('Could not reach your PC. Check that Arrow is running and your network allows the connection.');
  }
  if (response.status === 401 || (response.status === 403 && path !== '/v1/click' && path !== '/v1/transcribe')) {
    throw new ConnectionError(path === '/v1/pair' ? 'This pairing code expired. Open a new code on your PC.' : 'This phone needs to pair again.', path !== '/v1/pair');
  }
  if (!response.ok) {
    if (path === '/v1/click' && [403, 404, 410].includes(response.status)) {
      throw new ConnectionError('This target is no longer available. Ask Arrow to point to it again.');
    }
    if (path === '/v1/click' && response.status === 422) {
      throw new ConnectionError('Arrow could not confirm the click. Check your PC before trying again.');
    }
    if (path === '/v1/transcribe' && response.status === 403) {
      throw new ConnectionError('Voice questions are unavailable on your PC.');
    }
    if (path === '/v1/transcribe' && response.status === 413) {
      throw new ConnectionError('This recording is too large. Hold to talk again for a shorter question.');
    }
    if (path === '/v1/transcribe' && response.status === 422) {
      throw new ConnectionError('Arrow could not transcribe this recording. Try a shorter question.');
    }
    if (path === '/v1/click' && response.status === 409) {
      throw new ConnectionError('Arrow is busy. Ask it to point to the target again after the current request.');
    }
    if (response.status === 429 || ((path === '/v1/ask' || path === '/v1/transcribe') && response.status === 409)) {
      throw new ConnectionError('Arrow is busy. Try again shortly.');
    }
    if (path === '/v1/pair' && response.status === 409) {
      throw new ConnectionError('Your PC has reached its paired phone limit. Use Disconnect phones in Arrow to start again.');
    }
    throw new ConnectionError(`Your PC could not complete the request (${response.status}).`);
  }
  return response;
}

export async function transcribe(device: Device, audio: string, signal: AbortSignal): Promise<string> {
  if (!audio || audio.length > 4 * Math.ceil(maxAudioBytes / 3)) {
    throw new ConnectionError('This recording is too large. Hold to talk again for a shorter question.');
  }
  const response = await call(device.origin, '/v1/transcribe', signal, { token: device.token, body: { audio } });
  const payload = await response.json().catch(() => { throw new ConnectionError('Arrow returned an invalid voice reply.'); });
  if (typeof payload?.text !== 'string' || !payload.text.trim()) {
    throw new ConnectionError('Arrow heard no speech. Hold to talk and try again.');
  }
  return cleanQuestion(payload.text);
}

export async function clickTarget(device: Device, target: string, signal: AbortSignal): Promise<void> {
  if (!isClickTarget(target)) throw new ConnectionError('Ask Arrow to point to the target again.');
  const response = await call(device.origin, '/v1/click', signal, { token: device.token, body: { target } });
  const payload = await response.json().catch(() => { throw new ConnectionError('The PC did not confirm the click.'); });
  if (payload?.ok !== true) throw new ConnectionError('The PC did not confirm the click.');
}

export async function pair(pairing: Pairing, name: string, signal: AbortSignal): Promise<Device> {
  const response = await call(pairing.origin, '/v1/pair', signal, { body: { code: pairing.code, name } });
  const payload = await response.json().catch(() => { throw new ConnectionError('Arrow returned an invalid pairing response.'); });
  return readDevice({ ...payload, origin: pairing.origin }, __DEV__);
}

export async function probe(device: Device, signal: AbortSignal): Promise<Device> {
  const response = await call(device.origin, '/v1/device', signal, { token: device.token });
  const payload = await response.json().catch(() => { throw new ConnectionError('Arrow returned an invalid device response.'); });
  return readDevice({ ...device, name: payload?.name }, __DEV__);
}

export async function ask(
  device: Device,
  question: string,
  screen: boolean,
  signal: AbortSignal,
  receive: (record: AskRecord) => void,
): Promise<void> {
  const response = await call(device.origin, '/v1/ask', signal, {
    token: device.token,
    body: { question: cleanQuestion(question), screen },
    streamed: true,
  });
  if (!response.body || response.headers.get('content-type')?.split(';')[0].trim().toLowerCase() !== 'application/x-ndjson') {
    throw new ConnectionError('Arrow returned an unexpected response type.');
  }
  await readAskStream(response.body, (record) => {
    if (record.type !== 'screen' || screen) receive(record);
  });
}
