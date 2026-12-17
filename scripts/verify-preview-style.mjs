import assert from 'node:assert/strict';
import { writeFileSync } from 'node:fs';

const response = await fetch('http://localhost:5180/');
assert.equal(response.status, 200);
const page = await response.text();
assert.match(response.headers.get('content-security-policy'), /script-src 'self'/);
assert.match(response.headers.get('content-security-policy'), /connect-src 'self'/);
assert.match(page, /<script src="\/theme.js"><\/script>/);
assert.match(page, /id="theme-toggle" type="button"/);
assert.match(page, /prefers-reduced-motion/);
const roots = [...page.matchAll(/:root(?:\[data-theme="dark"\])?\{([^}]+)\}/g)];
assert.equal(roots.length, 2);
const palettes = roots.map(([selector, contents]) => ({
  theme: selector.includes('dark') ? 'dark' : 'light',
  values: Object.fromEntries([...contents.matchAll(/--([a-z-]+):(#[a-f0-9]{3,6})(?:;|$)/g)].map(([, key, value]) => [key, value])),
}));
function luminance(hex) {
  let value = hex.slice(1);
  if (value.length === 3) value = value.split('').map(c => c + c).join('');
  const channels = [0, 2, 4].map(i => parseInt(value.slice(i, i + 2), 16) / 255).map(c => c <= .04045 ? c / 12.92 : ((c + .055) / 1.055) ** 2.4);
  return channels[0] * .2126 + channels[1] * .7152 + channels[2] * .0722;
}
const results = [];
for (const { theme, values } of palettes) {
  for (const [text, background] of [['text','bg'],['text','surface'],['muted','bg'],['muted','surface'],['muted','surface-soft'],['primary','surface'],['primary-text','primary-soft'],['success','success-soft'],['warning','warning-soft']]) {
    const a = luminance(values[text]); const b = luminance(values[background]);
    const ratio = (Math.max(a, b) + .05) / (Math.min(a, b) + .05);
    results.push({ theme, text, background, ratio: Number(ratio.toFixed(2)), pass: ratio >= 4.5 });
  }
}
const report = { checkedAt: new Date().toISOString(), scope: '源码设计颜色对比度与服务HTML检查，非浏览器计算样式验收', results };
writeFileSync(new URL('../logs/test/BATCH_001_UI_style.json', import.meta.url), JSON.stringify(report, null, 2));
console.log(JSON.stringify(report, null, 2));
assert.ok(results.every(item => item.pass), 'Color contrast below 4.5:1');
