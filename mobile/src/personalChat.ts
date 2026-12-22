import type { AssistantMessage } from './assistantTransport';

export const keyFormat = /^sk-[A-Za-z0-9_-]{16,250}$/;

export async function personalChat(key: string, messages: AssistantMessage[], signal: AbortSignal) {
  if (!keyFormat.test(key) || messages.some(m => m.content.includes(key))) {
    throw new Error('Invalid request');
  }
  const response = await fetch('https://api.openai.com/v1/chat/completions', {
    method: 'POST', signal, redirect: 'error', credentials: 'omit',
    headers: { Authorization: 'Bearer ' + key, 'Content-Type': 'application/json' },
    body: JSON.stringify({
      model: 'gpt-4.1-mini', store: false, max_completion_tokens: 2048,
      messages: messages.map(({ role, content }) => ({ role, content })),
    }),
  });
  if (!response.ok) throw new Error('Request failed');
  const content = (await response.json())?.choices?.[0]?.message?.content;
  if (typeof content !== 'string' || !content.trim() || content.includes(key)) throw new Error('Invalid reply');
  return content;
}
