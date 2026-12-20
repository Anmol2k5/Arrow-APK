export const MAX_SKILLS = 10;
export const MAX_SKILL_TITLE = 60;
export const MAX_SKILL_PROMPT = 1_200;
export const SKILL_STORE_KEY = 'arrow.assistant.prompt-skills.v1';
const MAX_STORE_BYTES = 14_000;
const MAX_ID = 1_000_000;

export type Skill = { id: number; title: string; prompt: string; favorite?: true };
export type SkillShelf = { version: 1; nextId: number; skills: Skill[] };
export type SkillInput = Pick<Skill, 'title' | 'prompt'>;
export type SkillReader = { getItem(): Promise<string | null> };
export type SkillStore = SkillReader & { setItem(value: string): Promise<void>; deleteItem(): Promise<void> };
export type SkillMutation = { kind: 'create'; input: SkillInput } | { kind: 'update'; id: number; input: SkillInput } | { kind: 'delete'; id: number } | { kind: 'favorite'; id: number; favorite: boolean };

export class SkillError extends Error {}
export const skillTemplates = [
  { title: 'Study coach', prompt: 'Teach me [topic] in [language]. Start with a short example. Then ask one practice question at a time and explain mistakes without giving away the next answer.' },
  { title: 'Settings guide', prompt: 'Explain how I can change [setting] in [app or Android version]. Give safe manual steps, say how I can verify them, and ask if the screen differs.' },
  { title: 'Article summary', prompt: 'Summarize the article text I paste below in three bullets. Separate its claims from conclusions, and point out anything uncertain.\n\n[Paste article text]' },
] as const;

const cleanControls = /[\u0000-\u0008\u000b\u000c\u000e-\u001f\u007f\uD800-\uDFFF]/u;
const recognizablySecret = /(?:-----BEGIN [^\n-]{0,40}PRIVATE KEY-----|\bBearer[ \t]+[\w.+~=/:-]{20,}|\b(?:sk-(?:proj-|ant-)?[A-Za-z0-9_-]{20,}|AIza[A-Za-z0-9_-]{30,}|gh[pousr]_[A-Za-z0-9_]{20,}))/i;
const damaged = () => new SkillError('Saved prompts couldn’t be read. Retry, or choose Delete all to reset the shelf.');

function blank(): SkillShelf { return { version: 1, nextId: 1, skills: [] }; }

export function cleanSkill(input: SkillInput): SkillInput {
  if (typeof input.title !== 'string' || typeof input.prompt !== 'string') throw new SkillError('Enter a title and a prompt.');
  const title = input.title.trim();
  const prompt = input.prompt.replace(/\r\n?/g, '\n').trim();
  if (!title || title.length > MAX_SKILL_TITLE || cleanControls.test(title) || /[\r\n\t]/.test(title)) {
    throw new SkillError('Use a single-line title between 1 and 60 characters.');
  }
  if (!prompt || prompt.length > MAX_SKILL_PROMPT || cleanControls.test(prompt)) {
    throw new SkillError('Use a prompt between 1 and 1,200 characters.');
  }
  if (recognizablySecret.test(title) || recognizablySecret.test(prompt)) {
    throw new SkillError('Remove the credential from this prompt before saving it.');
  }
  return { title, prompt };
}

function matchesKeys(row: unknown, keys: string[]): row is Record<string, unknown> {
  return !!row && typeof row === 'object' && !Array.isArray(row)
    && Object.keys(row).length === keys.length && keys.every((key) => Object.prototype.hasOwnProperty.call(row, key));
}

function validId(value: unknown): value is number {
  return typeof value === 'number' && Number.isSafeInteger(value) && value > 0 && value <= MAX_ID;
}

function withinQuota(raw: string): boolean {
  return raw.length <= MAX_STORE_BYTES && new TextEncoder().encode(raw).byteLength <= MAX_STORE_BYTES;
}

export function decodeSkills(raw: string | null): SkillShelf {
  if (raw === null) return blank();
  if (!withinQuota(raw)) throw damaged();
  try {
    const item: unknown = JSON.parse(raw);
    if (!matchesKeys(item, ['version', 'nextId', 'skills']) || item.version !== 1 || !validId(item.nextId)
      || !Array.isArray(item.skills) || item.skills.length > MAX_SKILLS) throw damaged();
    const nextId = item.nextId;
    const ids = new Set<number>();
    const skills = item.skills.map((row: unknown): Skill => {
      if (!(matchesKeys(row, ['id', 'title', 'prompt']) ||
        (matchesKeys(row, ['id', 'title', 'prompt', 'favorite']) && row.favorite === true)) || !validId(row.id) || row.id >= nextId
        || ids.has(row.id) || typeof row.title !== 'string' || typeof row.prompt !== 'string') throw damaged();
      ids.add(row.id);
      const { title, prompt } = cleanSkill({ title: row.title, prompt: row.prompt });
      if (title !== row.title || prompt !== row.prompt) throw damaged();
      return { id: row.id, title, prompt, ...(row.favorite === true ? { favorite: true as const } : {}) };
    });
    return { version: 1, nextId, skills };
  } catch { throw damaged(); }
}

export function encodeSkills(shelf: SkillShelf): string {
  const raw = JSON.stringify(shelf);
  if (!withinQuota(raw)) throw new SkillError('The shelf is full. Shorten a prompt or delete one first.');
  return raw;
}

export function changeSkills(shelf: SkillShelf, mutation: SkillMutation): SkillShelf {
  if (mutation.kind === 'create') {
    if (shelf.skills.length >= MAX_SKILLS || shelf.nextId >= MAX_ID) {
      throw new SkillError('The shelf is full. Delete an item before creating a new one.');
    }
    const input = cleanSkill(mutation.input);
    return { version: 1, nextId: shelf.nextId + 1, skills: [...shelf.skills, { id: shelf.nextId, ...input }] };
  }
  if (!validId(mutation.id) || !shelf.skills.some((row) => row.id === mutation.id)) {
    throw new SkillError('That prompt changed. Reload the shelf and try again.');
  }
  if (mutation.kind === 'delete') return { ...shelf, skills: shelf.skills.filter((row) => row.id !== mutation.id) };
  if (mutation.kind === 'favorite') {
    return { ...shelf, skills: shelf.skills.map((row) => row.id === mutation.id
      ? { id: row.id, title: row.title, prompt: row.prompt, ...(mutation.favorite ? { favorite: true as const } : {}) } : row) };
  }
  const input = cleanSkill(mutation.input);
  return { ...shelf, skills: shelf.skills.map((row) => row.id === mutation.id ? { ...row, ...input } : row) };
}

export async function loadSkills(store: SkillReader): Promise<SkillShelf> {
  let raw: string | null;
  try { raw = await store.getItem(); }
  catch { throw new SkillError('Couldn’t open saved prompts on this device. Try again.'); }
  return decodeSkills(raw);
}

export async function saveSkillChange(store: SkillStore, mutation: SkillMutation): Promise<SkillShelf> {
  const next = changeSkills(await loadSkills(store), mutation);
  const raw = encodeSkills(next);
  try { await store.setItem(raw); }
  catch { throw new SkillError('That change couldn’t be saved. Try again.'); }
  return next;
}

export async function eraseSkills(store: SkillStore): Promise<SkillShelf> {
  try { await store.deleteItem(); }
  catch { throw new SkillError('Saved prompts couldn’t be deleted. Try again.'); }
  return blank();
}
