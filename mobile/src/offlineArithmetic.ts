/** One binary expression, evaluated locally with fixed-decimal integer arithmetic. */
export const MAX_CALCULATOR_INPUT = 64;
const DIVISION_PLACES = 12;
const DECIMAL = '([+-]?[0-9]{1,12}(?:\\.[0-9]{1,6})?)';
const EXPRESSION = new RegExp(`^ *${DECIMAL} *([+*/-]) *${DECIMAL} *$`);
const pow10 = (places: number) => BigInt(10) ** BigInt(places);

type Result =
  | { ok: true; value: string; rounded: boolean }
  | { ok: false; error: 'invalid' | 'divide-by-zero' };

function parseDecimal(value: string): [units: bigint, scale: number] {
  const [whole, fraction = ''] = value.split('.');
  const units = BigInt(whole.replace(/^[+-]/, '') + fraction);
  return [whole.startsWith('-') ? -units : units, fraction.length];
}

function formatDecimal(units: bigint, scale: number): string {
  if (units === BigInt(0)) return '0';
  const negative = units < BigInt(0);
  const digits = (negative ? -units : units).toString().padStart(scale + 1, '0');
  const digitsWithPoint = scale === 0 ? digits
    : `${digits.slice(0, -scale)}.${digits.slice(-scale)}`.replace(/\.?0+$/, '');
  return (negative ? '-' : '') + digitsWithPoint;
}

export function calculateOffline(expression: string): Result {
  if (typeof expression !== 'string' || !expression || expression.length > MAX_CALCULATOR_INPUT ||
      /[^0-9०-९ +*×xX÷/−.\-]/.test(expression)) return { ok: false, error: 'invalid' };
  const normalized = expression.replace(/[०-९]/g, (digit) => String(digit.charCodeAt(0) - 0x0966))
    .replace(/[×xX]/g, '*').replace(/÷/g, '/').replace(/−/g, '-');
  const match = EXPRESSION.exec(normalized);
  if (!match) return { ok: false, error: 'invalid' };

  const [a, aScale] = parseDecimal(match[1]);
  const [b, bScale] = parseDecimal(match[3]);
  switch (match[2]) {
    case '*':
      return { ok: true, value: formatDecimal(a * b, aScale + bScale), rounded: false };
    case '/': {
      if (b === BigInt(0)) return { ok: false, error: 'divide-by-zero' };
      const negative = (a < BigInt(0)) !== (b < BigInt(0));
      const numerator = (a < BigInt(0) ? -a : a) * pow10(bScale + DIVISION_PLACES - aScale);
      const denominator = b < BigInt(0) ? -b : b;
      const remainder = numerator % denominator;
      const roundedUnits = numerator / denominator + (remainder * BigInt(2) >= denominator ? BigInt(1) : BigInt(0));
      return { ok: true, value: formatDecimal(negative ? -roundedUnits : roundedUnits, DIVISION_PLACES), rounded: remainder !== BigInt(0) };
    }
    default: {
      const scale = Math.max(aScale, bScale);
      const left = a * pow10(scale - aScale);
      const right = b * pow10(scale - bScale);
      return { ok: true, value: formatDecimal(match[2] === '+' ? left + right : left - right, scale), rounded: false };
    }
  }
}
