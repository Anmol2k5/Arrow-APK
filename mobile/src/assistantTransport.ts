import {parseProviderJSON} from './providerJSON.ts';
export type AssistantMessage = { role: 'user' | 'assistant'; content: string };
export const ASSISTANT_PROVIDERS = ['openai', 'anthropic', 'gemini', 'openrouter', 'deepseek', 'compatible'] as const;
export type AssistantProvider = typeof ASSISTANT_PROVIDERS[number];
export const ASSISTANT_PROVIDER_LABELS: Record<AssistantProvider, string> = {
  openai: 'OpenAI', anthropic: 'Anthropic', gemini: 'Gemini', openrouter: 'OpenRouter', deepseek: 'DeepSeek', compatible: 'Compatible / local runtime',
};

type Reader = {
  read(): Promise<{ value?: Uint8Array; done: boolean }>;
  cancel(): Promise<unknown>;
  releaseLock(): void;
};

type StreamResponse = {
  ok: boolean;
  status: number;
  redirected?: boolean;
  headers: { get(name: string): string | null };
  body: { getReader(): Reader } | null;
};

type StreamingFetch = (url: string, init: RequestInit) => Promise<StreamResponse>;

type Options = {
  endpoint: string;
  token: string;
  messages: readonly AssistantMessage[];
  provider?: AssistantProvider;
  signal?: AbortSignal;
  onDelta?: (text: string) => void;
  /** Injected only by deterministic transport tests. Production uses Expo's native fetch. */
  fetchImpl?: StreamingFetch;
  timeoutMs?: number;
};

const MAX_REQUEST_BYTES = 160_000;
const MAX_MESSAGES = 24;
const MAX_MESSAGE_CHARS = 4000;
const MAX_HISTORY_CHARS = 24_000;
const MAX_STREAM_BYTES = 384_000;
const MAX_LINE_BYTES = 100_000;
const MAX_ANSWER_CHARS = 8_000;
const MAX_EVENTS = 8_001;
const DEFAULT_TIMEOUT_MS = 60_000;

const providerFailureCopy = {
  denied: 'The selected relay denied access. Check its relay access token.',
  rate_limit: 'The selected relay is rate limited. Try later; no other provider was contacted.',
  unavailable: 'The selected provider is unavailable. No other provider was tried.',
  timeout: 'The selected provider timed out. Nothing further was requested.',
  network: 'Could not contact the selected relay. No other provider was tried.',
  invalid_reply: 'The selected provider returned an invalid or incomplete reply.',
  too_large: 'The selected relay rejected the request as too large.',
  redirect: 'The selected relay redirected the request. Nothing was retried.',
  remote: 'The selected provider could not complete the request. No other provider was tried.',
  stopped: 'Request stopped; no further provider requests were made.',
} as const;
export type AssistantProviderFailure = keyof typeof providerFailureCopy;
class ChatError extends Error {
  readonly providerFailure?:AssistantProviderFailure;
  constructor(message:string,providerFailure?:AssistantProviderFailure){super(message);this.providerFailure=providerFailure;}
}
/** Read-only classification for owning reviewed UIs, never raw remote text. */
export function assistantProviderFailure(error:unknown):AssistantProviderFailure|null{
  return error instanceof ChatError && error.providerFailure!==undefined && Object.hasOwn(providerFailureCopy,error.providerFailure)?error.providerFailure:null;
}
export function reviewedProviderNotice(error:unknown,fallback:string):string {
  const kind=assistantProviderFailure(error);return kind?providerFailureCopy[kind]:fallback;
}
export class AssistantProviderUnavailableError extends ChatError {
  constructor() {
    super('The selected provider is unavailable on this relay. No other provider was tried.','unavailable');
  }
}

export function assistantChatEndpoint(value: string): string {
  const raw = value.trim();
  if (raw.length > 2048 || !/^https:\/\//i.test(raw) || /[\\\u0000-\u0020\u007f#?]/u.test(raw)
    || /^https:\/\/[^/]*@/i.test(raw)) {
    throw new ChatError('Enter the HTTPS relay URL.');
  }
  try {
    const url = new URL(raw);
    if (url.protocol !== 'https:' || !url.hostname || url.username || url.password
      || url.search || url.hash || !['/', '/v1/guide', '/v1/chat'].includes(url.pathname)) {
      throw new Error();
    }
    url.pathname = '/v1/chat';
    return url.toString();
  } catch {
    throw new ChatError('Use the HTTPS relay origin, /v1/guide, or /v1/chat URL.');
  }
}

function requestBody(messages: readonly AssistantMessage[], provider: AssistantProvider): string {
  if (!Array.isArray(messages) || !messages.length || messages.length > MAX_MESSAGES) {
    throw new ChatError('The conversation is too long. Start a new chat.');
  }
  let totalChars = 0;
  const clean = messages.map(item => {
    if (!item || (item.role !== 'user' && item.role !== 'assistant')
      || typeof item.content !== 'string' || item.content.length > 2 * MAX_MESSAGE_CHARS + 200
      || /[\u0000-\u0008\u000b\u000c\u000e-\u001f\uD800-\uDFFF]/u.test(item.content)) {
      throw new ChatError('A conversation message is invalid or too long.');
    }
    const content = item.content.trim();
    const chars = [...content].length;
    if (!chars || chars > MAX_MESSAGE_CHARS) throw new ChatError('A conversation message is invalid or too long.');
    totalChars += chars;
    if (totalChars > MAX_HISTORY_CHARS) throw new ChatError('The conversation is too long. Start a new chat.');
    return { role: item.role, content };
  });
  if (clean.at(-1)?.role !== 'user') throw new ChatError('Write a message first.');
  const body = JSON.stringify(provider === 'openai' ? { messages: clean } : { messages: clean, provider });
  if (new TextEncoder().encode(body).byteLength > MAX_REQUEST_BYTES) {
    throw new ChatError('The conversation is too long. Start a new chat.');
  }
  return body;
}

function statusError(status: number): ChatError {
  if (status === 401 || status === 403) return new ChatError('Relay access denied. Check the relay token.','denied');
  if (status === 429) return new ChatError('Relay limit reached. Try again later.','rate_limit');
  if (status === 503) return new AssistantProviderUnavailableError();
  if (status === 413) return new ChatError('The conversation is too long. Start a new chat.','too_large');
  if (status >= 300 && status < 400) return new ChatError('The relay redirected the request. Check its HTTPS URL.','redirect');
  return new ChatError('The relay could not start chat.','remote');
}

const invalidStream = () => new ChatError('The relay returned an invalid chat stream.','invalid_reply');
const truncatedStream = () => new ChatError('The reply stopped before it finished. Try again.','invalid_reply');

async function readStream(reader: Reader, onDelta: Options['onDelta'], cancelled: () => boolean): Promise<string> {
  const utf8 = new TextDecoder('utf-8', { fatal: true, ignoreBOM: true });
  const line = new Uint8Array(MAX_LINE_BYTES);
  let lineLength = 0;
  let bytes = 0;
  let events = 0;
  let answer = '';
  let ended = false;
  let answerChars = 0;

  const finishLine = () => {
    if (lineLength === 0) return;
    const payload = utf8.decode(line.subarray(0, lineLength)).trim();
    lineLength = 0;
    if (!payload) return;
    if (ended || ++events > MAX_EVENTS) throw invalidStream();
    const parsed: unknown = parseProviderJSON(payload,{chars:MAX_LINE_BYTES,depth:1,fields:2});
    if (!parsed || typeof parsed !== 'object' || Array.isArray(parsed)) throw invalidStream();
    const e = parsed as Record<string, unknown>;
    switch (e.type) {
      case 'delta':
        if (Object.keys(e).length !== 2 || typeof e.text !== 'string'
          || /[\u0000-\u0008\u000b\u000c\u000e-\u001f\uD800-\uDFFF]/u.test(e.text)) throw invalidStream();
        answerChars += [...e.text].length;
        if (answerChars > MAX_ANSWER_CHARS) throw invalidStream();
        answer += e.text;
        if (e.text && !cancelled()) onDelta?.(e.text);
        break;
      case 'done':
        if (Object.keys(e).length !== 1) throw invalidStream();
        ended = true;
        break;
      case 'error':
        if (Object.keys(e).length !== 2 || typeof e.message !== 'string') throw invalidStream();
        // A relay error might contain upstream messages or credentials: render a fixed fallback only.
        throw new ChatError('The relay could not finish the reply. Try again.','remote');
      default:
        throw invalidStream();
    }
  };

  while (!cancelled()) {
    const next = await reader.read();
    if (cancelled()) throw new ChatError('Chat stopped.','stopped');
    if (next.done) {
      // Require each event, including the terminal marker, to arrive as a complete NDJSON line.
      if (lineLength || !ended) throw truncatedStream();
      if (!answer.trim()) throw new ChatError('The relay returned an empty reply.','invalid_reply');
      return answer;
    }
    const chunk = next.value;
    if (!(chunk instanceof Uint8Array)) throw invalidStream();
    bytes += chunk.byteLength;
    if (bytes > MAX_STREAM_BYTES) throw invalidStream();
    try {
      for (const byte of chunk) {
        if (byte === 10) {
          finishLine();
        } else {
          if (lineLength === line.byteLength) throw invalidStream();
          line[lineLength++] = byte;
        }
      }
    } catch (error) {
      if (error instanceof ChatError) throw error;
      throw invalidStream();
    }
  }
  throw new ChatError('Chat stopped.','stopped');
}

export async function streamAssistantChat({
  endpoint, token, messages, provider = 'openai', signal, onDelta, fetchImpl, timeoutMs = DEFAULT_TIMEOUT_MS,
}: Options): Promise<string> {
  const url = assistantChatEndpoint(endpoint);
  const auth = token.trim();
  if (!/^[A-Za-z0-9_-]{32,128}$/.test(auth)) {
    throw new ChatError('Enter a relay token of 32 to 128 letters, digits, hyphens, or underscores.');
  }
  if (!ASSISTANT_PROVIDERS.includes(provider)) throw new ChatError('Choose a supported chat provider.');
  const body = requestBody(messages, provider);
  if (signal?.aborted) throw new ChatError('Chat stopped.','stopped');
  if (!Number.isFinite(timeoutMs) || timeoutMs <= 0 || timeoutMs > 120_000) {
    throw new ChatError('Invalid chat timeout.');
  }
  const abort = new AbortController();
  let rejectAbort!: (reason: ChatError) => void;
  const interrupt = new Promise<never>((_, reject) => { rejectAbort = reject; });
  const stop = (message: string,kind:AssistantProviderFailure) => {
    rejectAbort(new ChatError(message,kind));
    abort.abort();
  };
  const cancelFromUser = () => stop('Chat stopped.','stopped');
  signal?.addEventListener('abort', cancelFromUser, { once: true });
  const timer = setTimeout(() => stop('The reply timed out. Try again.','timeout'), timeoutMs);
  const request = async () => {
    // React Native's global fetch can buffer response bodies. Expo's Android native fetch streams.
    const send = fetchImpl ?? (await import('expo/fetch')).fetch;
    if (abort.signal.aborted) throw new ChatError('Chat stopped.','stopped');
    const response = await send(url, {
      method: 'POST',
      credentials: 'omit',
      redirect: 'error',
      signal: abort.signal,
      headers: {
        Authorization: 'Bearer ' + auth,
        'Content-Type': 'application/json',
        Accept: 'application/x-ndjson',
      },
      body,
    });
    if (response.redirected) throw statusError(307);
    if (!response.ok) throw statusError(response.status);
    const mime = response.headers.get('content-type')?.split(';', 1)[0].trim().toLowerCase();
    if (mime !== 'application/x-ndjson' || !response.body) throw invalidStream();
    const reader = response.body.getReader();
    const cancelReader = () => { void reader.cancel().catch(() => {}); };
    abort.signal.addEventListener('abort', cancelReader, { once: true });
    try {
      return await readStream(reader, onDelta, () => abort.signal.aborted);
    } finally {
      abort.signal.removeEventListener('abort', cancelReader);
      cancelReader();
      reader.releaseLock();
    }
  };
  try {
    return await Promise.race([request(), interrupt]);
  } catch (error) {
    if (error instanceof ChatError) throw error;
    // Do not include transport errors, request URLs, remote bodies, or raw token strings.
    throw new ChatError('Could not contact the chat relay. Check the HTTPS URL and connection.','network');
  } finally {
    clearTimeout(timer);
    signal?.removeEventListener('abort', cancelFromUser);
    abort.abort();
  }
}

const RELAY_CHECK_PROMPT = 'Arrow connection check. Reply with OK.';

export async function checkAssistantRelay(options: Pick<Options, 'endpoint' | 'token' | 'provider' | 'signal' | 'fetchImpl'>): Promise<void> {
  // No conversation, attachments, screen text, PC context or response storage.
  // A complete verified stream demonstrates relay/provider connectivity only.
  await streamAssistantChat({
    endpoint: options.endpoint, token: options.token, provider: options.provider,
    signal: options.signal, fetchImpl: options.fetchImpl, timeoutMs: 12_000,
    messages: [{ role: 'user', content: RELAY_CHECK_PROMPT }],
  });
}
