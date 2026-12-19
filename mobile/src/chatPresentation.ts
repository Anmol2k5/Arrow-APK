export type ChatBlock =
  | { kind: 'text'; text: string }
  | { kind: 'heading'; text: string }
  | { kind: 'list'; text: string }
  | { kind: 'code'; text: string; language: string };

const MAX_BLOCKS = 64;
const fenceStart = /^ {0,3}(`{3,}|~{3,})([^`~\r\n]*)$/u;
const fenceEnd = /^ {0,3}(`{3,}|~{3,})[ \t]*$/u;
const heading = /^ {0,3}#{1,6}[ \t]+(\S.*)$/u;
const listItem = /^ {0,3}([-+*]|\d{1,9}[.)])[ \t]+(\S.*)$/u;

// This is display formatting only. No link resolution, HTML, media loading,
// syntax evaluation, or tool execution. Copy message always uses the original.
export function chatPresentation(content: string): ChatBlock[] {
  // Keep the original line endings, including inside copied code.
  const lines = content.match(/[^\r\n]*(?:\r\n|\r|\n)|[^\r\n]+$/gu) ?? [];
  const blocks: ChatBlock[] = [];
  let buffer = '';
  let kind: 'text' | 'list' = 'text';
  function flush() {
    if (buffer.trim()) blocks.push({ kind, text: buffer.replace(/(?:\r\n|\r|\n)$/u, '') });
    buffer = '';
  }
  for (let i = 0; i < lines.length; i++) {
    if (blocks.length >= MAX_BLOCKS - 2) {
      flush();
      blocks.push({ kind: 'text', text: lines.slice(i).join('') });
      break;
    }
    const line = lines[i].replace(/[\r\n]+$/u, '');
    const opening = fenceStart.exec(line);
    if (opening) {
      flush();
      const marker = opening[1];
      const label = opening[2].trim().split(/\s+/u)[0];
      const language = /^[a-z0-9_+#.-]{1,24}$/iu.test(label) ? label : '';
      const start = i + 1;
      for (i = start; i < lines.length; i++) {
        const closing = fenceEnd.exec(lines[i].replace(/[\r\n]+$/u, ''));
        if (closing && closing[1][0] === marker[0] && closing[1].length >= marker.length) break;
      }
      const text = lines.slice(start, i).join('');
      blocks.push({ kind: 'code', language, text });
      continue;
    }
    const title = heading.exec(line);
    if (title) {
      flush();
      blocks.push({ kind: 'heading', text: title[1] });
      continue;
    }
    const item = listItem.exec(line);
    const nextKind = item ? 'list' : 'text';
    if (nextKind !== kind) flush();
    kind = nextKind;
    buffer += item
      ? (/^[-+*]$/u.test(item[1]) ? '•' : item[1]) + ' ' + item[2] + lines[i].slice(line.length)
      : lines[i];
  }
  flush();
  return blocks;
}
