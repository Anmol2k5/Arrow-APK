import type { AssistantMessage } from './assistantTransport';

export const ARCHIVE_KEY = 'arrow.assistant.conversation-archive.v1';
export const MAX_ARCHIVE = 8;
export const MAX_ARCHIVE_TITLE = 64;
export const MAX_ARCHIVE_SUMMARY = 650;
const MAX_CONTENT = 8_000;
const MAX_ROW_BYTES = 28_000;
const MAX_ARCHIVE_BYTES = 92_000;
const MAX_MESSAGES = 24;
const MAX_ID = Number.MAX_SAFE_INTEGER;
const controls = /[\u0000-\u0008\u000b\u000c\u000e-\u001f\u007f\uD800-\uDFFF]/u;
const secret = /(?:-----BEGIN [^\n-]{0,40}PRIVATE KEY-----|\bBearer[ \t]+[\w.+~=/:-]{16,}|\b(?:sk-[A-Za-z0-9_-]{20,}|AIza[A-Za-z0-9_-]{30,}|gh[pousr]_[A-Za-z0-9_]{20,}|github_pat_[A-Za-z0-9_]{20,})|(?:password|passcode|\botp|api[_ -]?key|access[_ -]?token)\s*[:=]\s*\S+)/iu;
const size = (value: string) => value.length <= MAX_ARCHIVE_BYTES
  ? new TextEncoder().encode(value).byteLength : Infinity;
export type ArchiveRow = {
  id: number; title: string; pinned: boolean; savedAt: number; messages: AssistantMessage[]; summary?: string;
};
export type ConversationArchive = { version: 2; nextId: number; conversations: ArchiveRow[] };
export type ArchiveStorage = { get(): Promise<string | null>; put(raw: string): Promise<void>; remove(): Promise<void> };
export type ArchiveOperation =
  | { kind: 'save'; title: string; messages: AssistantMessage[]; now: number }
  | { kind: 'rename'; id: number; title: string }
  | { kind: 'pin'; id: number; pinned: boolean }
  | { kind: 'summary'; id: number; text: string }
  | { kind: 'delete'; id: number };
export class ArchiveError extends Error {}
const empty = (): ConversationArchive => ({ version: 2, nextId: 1, conversations: [] });
const invalid = () => new ArchiveError('Saved conversations couldn’t be read. Retry or delete all saved conversations to reset storage.');
const safeInteger = (x: unknown, min: number): x is number => typeof x === 'number' && Number.isSafeInteger(x) && x >= min;
function exact(row: unknown, keys: string[]): row is Record<string, unknown> {
  return !!row && typeof row === 'object' && !Array.isArray(row) &&
    Object.keys(row).length === keys.length && keys.every((k) => Object.prototype.hasOwnProperty.call(row, k));
}
function cleanTitle(title: string): string {
  if (typeof title !== 'string' || !title.trim() || title.trim().length > MAX_ARCHIVE_TITLE || /[\t\r\n]/u.test(title) || controls.test(title))
    throw new ArchiveError('Enter a single-line title between 1 and 64 characters.');
  if (secret.test(title)) throw new ArchiveError('Remove the recognizable credential before saving.');
  return title.trim();
}
function cleanSummary(text: string): string {
  if (typeof text !== 'string' || controls.test(text) || text.trim().length > MAX_ARCHIVE_SUMMARY)
    throw new ArchiveError('Use no more than 650 characters in the local summary.');
  if (secret.test(text)) throw new ArchiveError('Remove the recognizable credential before saving.');
  return text.replace(/\r\n?/g, '\n').trim();
}
function cleanMessages(list: unknown, forbiddenSecret?: string): AssistantMessage[] {
  if (!Array.isArray(list) || !list.length || list.length > MAX_MESSAGES)
    throw new ArchiveError('A saved conversation must contain 1–24 complete messages.');
  const messages = list.map((msg): AssistantMessage => {
    if (!exact(msg, ['role', 'content']) || (msg.role !== 'user' && msg.role !== 'assistant') ||
      typeof msg.content !== 'string' || !msg.content.trim() || msg.content.length > MAX_CONTENT || controls.test(msg.content))
      throw new ArchiveError('A message is empty, too long, or uses unsupported characters.');
    if (secret.test(msg.content) || (forbiddenSecret && msg.content.includes(forbiddenSecret)))
      throw new ArchiveError('Remove the recognizable credential before saving.');
    return { role: msg.role, content: msg.content };
  });
  if (!messages.some((m) => m.role === 'user')) throw new ArchiveError('A saved conversation needs at least one user message.');
  if (size(JSON.stringify(messages)) > MAX_ROW_BYTES) throw new ArchiveError('This conversation is too large to save.');
  return messages;
}
export function prepareArchiveMessages(
  list: readonly (AssistantMessage & { state: string })[], relayToken?: string,
): AssistantMessage[] {
  return cleanMessages(list.filter((item) => item.state === 'complete' && item.content.trim())
    .map(({ role, content }) => ({ role, content })), relayToken);
}
export function decodeArchive(raw: string | null): ConversationArchive {
  if (raw === null) return empty();
  if (size(raw) > MAX_ARCHIVE_BYTES) throw invalid();
  try {
    const item: unknown = JSON.parse(raw);
    if (!exact(item, ['version', 'nextId', 'conversations']) || (item.version !== 1 && item.version !== 2) || !safeInteger(item.nextId, 1)
      || !Array.isArray(item.conversations) || item.conversations.length > MAX_ARCHIVE)
      throw invalid();
    const nextId = item.nextId;
    const sourceVersion = item.version;
    const ids = new Set<number>();
    const conversations = item.conversations.map((row: unknown): ArchiveRow => {
      if (!(exact(row, ['id', 'title', 'pinned', 'savedAt', 'messages']) ||
        (sourceVersion === 2 && exact(row, ['id', 'title', 'pinned', 'savedAt', 'messages', 'summary']))) || !safeInteger(row.id, 1)
        || row.id >= nextId || ids.has(row.id) || typeof row.title !== 'string' ||
        cleanTitle(row.title) !== row.title || typeof row.pinned !== 'boolean' || !safeInteger(row.savedAt, 0)
        || row.savedAt > 8_640_000_000_000_000)
        throw invalid();
      ids.add(row.id);
      let summary: string | undefined;
      if (Object.hasOwn(row, 'summary')) {
        if (typeof row.summary !== 'string' || !row.summary || cleanSummary(row.summary) !== row.summary) throw invalid();
        summary = row.summary;
      }
      return { id: row.id, title: row.title, pinned: row.pinned, savedAt: row.savedAt, messages: cleanMessages(row.messages),
        ...(summary === undefined ? {} : { summary }) };
    });
    return { version: 2, nextId, conversations };
  } catch { throw invalid(); }
}
export function changeArchive(state: ConversationArchive, op: ArchiveOperation): ConversationArchive {
  if (op.kind === 'save') {
    if (state.conversations.length >= MAX_ARCHIVE || state.nextId === MAX_ID) throw new ArchiveError('Saved conversations are full. Delete one before saving.');
    if (!safeInteger(op.now, 0) || op.now > 8_640_000_000_000_000) throw new ArchiveError('The device clock is invalid.');
    const row: ArchiveRow = {
      id: state.nextId, pinned: false, title: cleanTitle(op.title), messages: cleanMessages(op.messages), savedAt: op.now,
    };
    return { version: 2, nextId: state.nextId + 1, conversations: [...state.conversations, row] };
  }
  if (!state.conversations.some((row) => row.id === op.id)) throw new ArchiveError('That conversation changed. Reload and try again.');
  if (op.kind === 'delete') return { ...state, conversations: state.conversations.filter((row) => row.id !== op.id) };
  if (op.kind === 'summary') {
    const text = cleanSummary(op.text);
    return { ...state, conversations: state.conversations.map((row) => {
      if (row.id !== op.id) return row;
      const { summary: _, ...remaining } = row;
      return text ? { ...remaining, summary: text } : remaining;
    }) };
  }
  const updates = op.kind === 'rename' ? { title: cleanTitle(op.title) } : { pinned: op.pinned };
  return { ...state, conversations: state.conversations.map((row) => row.id === op.id ? { ...row, ...updates } : row) };
}
/** A local excerpt, not a generated synthesis. Never writes storage until the user explicitly saves. */
export function suggestArchiveExcerpt(row:ArchiveRow):string{
  const messages=cleanMessages(row.messages);
  const lastQuestion=messages.findLastIndex(m=>m.role==='user');
  const answer=messages.slice(lastQuestion+1).findLast(m=>m.role==='assistant');
  const clip=(raw:string,n:number)=>{
    const compact=raw.replace(/\s+/gu,' ').trim();
    if(compact.length<=n)return compact;
    let s='';
    for(const char of compact){if(s.length+char.length>n-1)break;s+=char;}
    return s.trimEnd()+'…';
  };
  return cleanSummary('Latest question: '+clip(messages[lastQuestion].content,224)+(answer?'\nReply excerpt: '+clip(answer.content,330):''));
}

export function searchArchive(state: ConversationArchive, query: string): ArchiveRow[] {
  const q = query.trim().toLocaleLowerCase();
  return state.conversations.filter((row) => !q || row.title.toLocaleLowerCase().includes(q) || row.summary?.toLocaleLowerCase().includes(q) ||
    row.messages.some((message) => message.content.toLocaleLowerCase().includes(q)))
    .sort((a, b) => Number(b.pinned) - Number(a.pinned) || b.savedAt - a.savedAt || b.id - a.id);
}
export function createArchiveStore(store: ArchiveStorage) {
  let operations: Promise<unknown> = Promise.resolve();
  function queue<T>(op: () => Promise<T>) {
    const work = operations.then(op);
    operations = work.catch(() => {});
    return work;
  }
  async function load() {
    let raw: string | null;
    try { raw = await store.get(); }
    catch { throw new ArchiveError('Device-backed storage is unavailable.'); }
    return decodeArchive(raw);
  }
  return {
    load: () => queue(load),
    change: (op: ArchiveOperation) => queue(async () => {
      const next = changeArchive(await load(), op);
      const raw = JSON.stringify(next);
      if (size(raw) > MAX_ARCHIVE_BYTES) throw new ArchiveError('Saved conversations are full. Delete one before saving.');
      try { await store.put(raw); }
      catch { throw new ArchiveError('The change couldn’t be saved on this device.'); }
      return next;
    }),
    erase: () => queue(async () => {
      try { await store.remove(); }
      catch { throw new ArchiveError('Saved conversations couldn’t be deleted.'); }
      return empty();
    }),
  };
}

/** Render only a selected saved snapshot. Do not include relay or archive metadata. */
export function prepareConversationExport(row: ArchiveRow, activeCredential?: (text: string) => boolean): string {
  const title = cleanTitle(row.title);
  const messages = cleanMessages(row.messages);
  const text = [
    title,
    ...messages.map((message) => `${message.role === 'user' ? 'You' : 'Arrow'}:\n${message.content}`),
  ].join('\n\n');
  if (activeCredential?.(text)) throw new ArchiveError('Remove the active relay credential before sharing.');
  return text;
}
