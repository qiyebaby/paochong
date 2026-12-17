import vm from 'node:vm';
import assert from 'node:assert/strict';
import { readFileSync, writeFileSync } from 'node:fs';

// Isolated DOM harness for behavior checks when browser rendering is unavailable.
// This does not validate layout, computed CSS, or a real browser refresh.
const scriptResponse = await fetch('http://localhost:5180/theme.js');
assert.equal(scriptResponse.status, 200);
const source = await scriptResponse.text();
assert.equal(source, readFileSync(new URL('../docs/preview/theme.js', import.meta.url), 'utf8'));
const values = new Map();
const results = [];
async function load({ stored, blocked = false, offline = false } = {}) {
  if (stored !== undefined) values.set('ai-running-studio-preview-theme', stored);
  const root = { dataset: {} };
  let ready;
  const nodes = new Map(['theme-toggle', 'theme-label', 'health-check', 'health-status', 'health-feedback'].map(id => [id, {
    textContent: '', className: '', disabled: false, attributes: {}, listeners: {},
    setAttribute(key, value) { this.attributes[key] = value; },
    addEventListener(event, fn) { this.listeners[event] = fn; },
  }]));
  const storage = {
    getItem(key) { if (blocked) throw new Error('Storage blocked'); return values.get(key) ?? null; },
    setItem(key, value) { if (blocked) throw new Error('Storage blocked'); values.set(key, value); },
  };
  const sandbox = {
    document: { documentElement: root, getElementById: id => nodes.get(id), addEventListener(event, fn) { if (event === 'DOMContentLoaded') ready = fn; } },
    localStorage: storage, AbortSignal, Date,
    async fetch() { if (offline) throw new Error('Offline'); return { ok: true, async json() { return { service: 'ai-running-studio-batch001-preview', status: 'UP' }; } }; },
  };
  vm.runInNewContext(source, sandbox);
  const beforeDOMReady = root.dataset.theme;
  ready();
  await new Promise(resolve => setImmediate(resolve));
  return { root, nodes, beforeDOMReady, click: id => nodes.get(id).listeners.click() };
}
function pass(check) { results.push({ check, pass: true }); }
values.clear();
let page = await load();
assert.equal(page.beforeDOMReady, 'light'); pass('default light theme set before DOM ready');
assert.equal(page.nodes.get('health-status').textContent, '运行正常'); pass('successful health response shown');
page.click('theme-toggle');
assert.equal(page.root.dataset.theme, 'dark');
assert.equal(page.nodes.get('theme-toggle').attributes['aria-pressed'], 'true');
assert.equal(page.nodes.get('theme-label').textContent, '亮色模式'); pass('dark toggle updates root and accessible labels');
page = await load(); assert.equal(page.beforeDOMReady, 'dark'); pass('new page context restores saved dark theme');
page.click('theme-toggle'); page = await load(); assert.equal(page.beforeDOMReady, 'light'); pass('new page context restores saved light theme');
page = await load({ stored: 'invalid' }); assert.equal(page.root.dataset.theme, 'light'); pass('invalid preference falls back to light');
page = await load({ blocked: true }); page.click('theme-toggle'); assert.equal(page.root.dataset.theme, 'dark'); pass('blocked storage does not break theme toggle');
page = await load({ offline: true });
assert.equal(page.nodes.get('health-status').textContent, '检查失败');
assert.equal(page.nodes.get('health-check').disabled, false); pass('offline failure shown and retry enabled');
page = await load(); await page.click('health-check');
assert.equal(page.nodes.get('health-status').textContent, '运行正常'); pass('manual health check succeeds');
const report = { checkedAt: new Date().toISOString(), scope: 'Node VM DOM harness，非真实浏览器视觉/刷新验收', results };
writeFileSync(new URL('../logs/test/BATCH_001_UI_logic.json', import.meta.url), JSON.stringify(report, null, 2));
console.log(JSON.stringify(report, null, 2));
