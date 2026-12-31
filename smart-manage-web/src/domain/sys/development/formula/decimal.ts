/** 十进制值只用字符串和定点整数表示，计算、列表预览与分录合计使用相同精度。 */
export function fraction(value: string) {
  return value.split('.')[1]?.length ?? 0;
}
export function scaled(value: string, scale: number) {
  const [whole = '0', part = ''] = value.replace(/^-/, '').split('.');
  return BigInt(whole + part.padEnd(scale, '0')) * (value.startsWith('-') ? -1n : 1n);
}
export function plain(value: bigint, scale: number) {
  if (!scale) return String(value);
  const digits = String(value < 0n ? -value : value).padStart(scale + 1, '0');
  return (value < 0n ? '-' : '') + digits.slice(0, -scale) + '.' + digits.slice(-scale);
}

export function decimalOperation(key: string, args: unknown[]) {
  const [left = '', right = '', places = ''] = args.map(String);
  if (![left, right].every((text) => text.length <= 128 && /^-?\d+(\.\d+)?$/.test(text)))
    return undefined;
  if (key === 'multiply.v1' || key === 'multiplyRound.v1') {
    const product = scaled(left, fraction(left)) * scaled(right, fraction(right));
    const precision = fraction(left) + fraction(right);
    if (key === 'multiply.v1') return plain(product, precision);
    if (!/^\d+$/.test(places) || Number(places) > 18) return undefined;
    const scale = Number(places);
    if (precision <= scale) return plain(product * 10n ** BigInt(scale - precision), scale);
    // HALF_UP 在负数恰好居中时也远离零舍入。
    const factor = 10n ** BigInt(precision - scale);
    const half = factor / 2n;
    return plain((product + (product < 0n ? -half : half)) / factor, scale);
  }
  const scale = Math.max(fraction(left), fraction(right));
  const first = scaled(left, scale),
    second = scaled(right, scale);
  switch (key) {
    case 'exceeds.v1':
      return first > second;
    case 'add.v1':
      return plain(first + second, scale);
    case 'subtract.v1':
      return plain(first - second, scale);
  }
}
