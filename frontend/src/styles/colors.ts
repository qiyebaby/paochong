export function isHexColor(value: unknown): value is string {
  return typeof value === 'string' && /^#[0-9a-f]{6}$/i.test(value);
}

export function normalizeHexColor(value: string): string | undefined {
  const hex = '#' + value.trim().replace(/^#/, '');
  return isHexColor(hex) ? hex.toLowerCase() : undefined;
}

function channels(hex: string): number[] {
  return [1, 3, 5].map(index => parseInt(hex.slice(index, index + 2), 16));
}

export function blendColor(color: string, background: string, weight: number): string {
  const base = channels(background);
  return '#' + channels(color).map((value, index) =>
    Math.round(value * weight + base[index]! * (1 - weight)).toString(16).padStart(2, '0')
  ).join('');
}

export function luminance(hex: string): number {
  return channels(hex).reduce((sum, value, index) => {
    const channel = value / 255;
    const linear = channel <= .04045 ? channel / 12.92 : ((channel + .055) / 1.055) ** 2.4;
    return sum + linear * [.2126, .7152, .0722][index]!;
  }, 0);
}

export function contrastRatio(color: string, background: string): number {
  const left = luminance(color), right = luminance(background);
  return (Math.max(left, right) + .05) / (Math.min(left, right) + .05);
}

export function foreground(background: string): string {
  const preferred = luminance(background) > .179 ? '#1f2937' : '#edf2fa';
  if (contrastRatio(preferred, background) >= 4.5) return preferred;
  return luminance(background) > .179 ? '#000000' : '#ffffff';
}

export function contrastingColor(color: string, background: string, minimum = 4.5): string {
  let result = color;
  const target = luminance(background) > .179 ? '#000000' : '#ffffff';
  for (let step = 0; step < 24; step++) {
    if (contrastRatio(result, background) >= minimum) return result;
    result = blendColor(result, target, .85);
  }
  return target;
}

/** 主按钮文字色：饱和主题色（蓝/绿等）统一白字更专业；只有极浅色（黄/粉彩）才用深字保证可读。 */
export function onAccent(background: string): string {
  return luminance(background) > .45 ? '#1f2937' : '#ffffff';
}
