import assert from 'node:assert/strict';
import test from 'node:test';
import { chatPresentation } from '../src/chatPresentation.ts';

test('format headings and lists without following model-provided links or HTML', () => {
  assert.deepEqual(chatPresentation('# Heading\n- one\n2. two\n[go](https://example.test/) <script>hi</script>'), [
    { kind: 'heading', text: 'Heading' },
    { kind: 'list', text: '• one\n2. two' },
    { kind: 'text', text: '[go](https://example.test/) <script>hi</script>' },
  ]);
});

test('copyable fenced text preserves whitespace and CRLF, and ignores inner shorter fences', () => {
  assert.deepEqual(chatPresentation('\x60\x60\x60\x60js\r\n  नमस्ते 🧪\r\n\x60\x60\x60\r\n\x60\x60\x60\x60\r\nafter'), [
    { kind: 'code', language: 'js', text: '  नमस्ते 🧪\r\n\x60\x60\x60\r\n' },
    { kind: 'text', text: 'after' },
  ]);
});

test('streamed open fence, unsafe language labels, and empty content are inert', () => {
  assert.deepEqual(chatPresentation('~~~<unsafe>\n do not execute'), [
    { kind: 'code', language: '', text: ' do not execute' },
  ]);
  assert.deepEqual(chatPresentation(''), []);
});

test('formatting does not create an unbounded number of native views', () => {
  const blocks = chatPresentation('# Example\n'.repeat(500));
  assert.ok(blocks.length <= 64);
  assert.equal(blocks.at(-1).kind, 'text');
  assert.match(blocks.at(-1).text, /^# Example\n/);
});
