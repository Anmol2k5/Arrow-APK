import type { Skill } from './promptSkillsCore';
import type { ArchiveRow } from './conversationArchiveCore';

export const HOME_DRAFT_LIMIT = 4_000;
export function homeDraft(value: string): string | null {
  if (typeof value !== 'string' || value.length > HOME_DRAFT_LIMIT) return null;
  return value.trim() || null;
}

/** Launcher links select a screen only. Never import text, targets, tokens, prompts or command parameters. */
export function launcherDestination(url: string): 'chat' | 'skills' | null {
  if (url === 'arrow://open/chat') return 'chat';
  if (url === 'arrow://open/skills') return 'skills';
  return null;
}
export const favoritePreviews = (rows: readonly Skill[]) => rows.filter(r => r.favorite === true)
  .slice(0, 5).map(({ id, title }) => ({ id, title }));
export const recentTitles = (rows: readonly ArchiveRow[]) => [...rows].sort((a,b) => b.savedAt - a.savedAt || b.id - a.id)
  .slice(0,3).map(({ id, title }) => ({ id, title }));

/** Fixed, navigate-only destinations. Never parse arbitrary command, text or narrator parameters. */
export function buddyDestination(url:string):'chat'|'settings'|'solar'|null {
  return url==='arrow://buddy/chat'?'chat':url==='arrow://buddy/settings'?'settings':
    url==='arrow://lesson/solar-system'?'solar':null;
}
