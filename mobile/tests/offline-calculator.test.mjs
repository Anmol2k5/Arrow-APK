import assert from 'node:assert/strict';
import test from 'node:test';
import { calculateOffline } from '../src/offlineArithmetic.ts';

const exact = (value) => ({ ok: true, value, rounded: false });

test('the Arrow-local calculator verifies 125 times 8, including Hindi digits', () => {
  for (const input of ['125×8', '125 * 8', '125 X 8', '१२५ × ८']) {
    assert.deepEqual(calculateOffline(input), exact('1000'));
  }
});

test('decimal operations are exact, including large products and signed operands', () => {
  for (const [input, value] of [
    ['0.1 + 0.2', '0.3'], ['1 − -1.5', '2.5'], ['1 - +1', '0'], ['-0.00 * -1', '0'],
    ['-5*+6.1', '-30.5'], ['0.000001*0.000001', '0.000000000001'],
    ['999999999999 × 999999999999', '999999999998000000000001'], ['-1.23 + 1.20', '-0.03'],
  ]) assert.deepEqual(calculateOffline(input), exact(value), input);
});

test('division marks genuine rounding and refuses zero divisors', () => {
  assert.deepEqual(calculateOffline('3 ÷ 2'), exact('1.5'));
  assert.deepEqual(calculateOffline('1/100000000000'), exact('0.00000000001'));
  assert.deepEqual(calculateOffline('1/-6'), { ok: true, value: '-0.166666666667', rounded: true });
  assert.deepEqual(calculateOffline('1/8192'), { ok: true, value: '0.000122070313', rounded: true });
  assert.deepEqual(calculateOffline('3/-0.000'), { ok: false, error: 'divide-by-zero' });
});

test('only one bounded arithmetic expression is accepted, never code or controls', () => {
  for (const input of [
    '', '.2+3', '1+2+3', '1e8+2', '4 ** 2', 'Infinity/2', '1000000000000*2', '1.0000001+2',
    '1+2\n', '1+2\u200b', '1\t+2', '1 + prompt("send")', '1/1'.padEnd(65, ' '), null,
  ]) assert.deepEqual(calculateOffline(input), { ok: false, error: 'invalid' }, String(input));
});
