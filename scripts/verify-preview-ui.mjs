import { spawn } from 'node:child_process';
import { mkdirSync, writeFileSync } from 'node:fs';
import { fileURLToPath } from 'node:url';
import assert from 'node:assert/strict';

const base = new URL('../logs/test/', import.meta.url);
const profile = fileURLToPath(new URL('../.runtime/chrome-ui-' + Date.now(), import.meta.url));
mkdirSync(profile, { recursive: true });
const executable = process.env.UI_TEST_BROWSER || 'C:/Program Files/Google/Chrome/Application/chrome.exe';
const child = spawn(executable, [
  '--headless', '--disable-gpu', '--in-process-gpu', '--use-angle=swiftshader', '--disable-gpu-compositing',
  '--no-first-run', '--no-default-browser-check', '--disable-background-networking',
  '--remote-debugging-port=0', '--remote-debugging-address=127.0.0.1',
  '--user-data-dir=' + profile, 'about:blank',
], { windowsHide: true, stdio: ['ignore', 'pipe', 'pipe'] });
let stderr = '';
child.stderr.on('data', data => { stderr += data.toString(); });
let browserError;
child.on('error', error => { browserError = error.message; });
const results = [];
const exceptions = [];
const consoleErrors = [];
const network = [];
let ws;
let cdp;
async function pause(ms = 100) { await new Promise(resolve => setTimeout(resolve, ms)); }
async function until(check, label, timeout = 10000) {
  const start = Date.now();
  while (Date.now() - start < timeout) { const value = await check(); if (value) return value; await pause(); }
  throw new Error('Timeout: ' + label);
}
try {
  const endpoint = await until(() => {
    if (browserError || child.exitCode !== null) throw new Error(browserError || 'Browser exit ' + child.exitCode);
    return stderr.match(/DevTools listening on (ws:\/\/[^\s]+)/)?.[1];
  }, 'browser startup');
  ws = new WebSocket(endpoint);
  await new Promise((resolve, reject) => { ws.addEventListener('open', resolve, { once: true }); ws.addEventListener('error', reject, { once: true }); });
  let id = 0;
  const pending = new Map();
  ws.addEventListener('message', ({ data }) => {
    const message = JSON.parse(data);
    if (message.id && pending.has(message.id)) {
      const task = pending.get(message.id); pending.delete(message.id); clearTimeout(task.timer);
      if (message.error) task.reject(new Error(JSON.stringify(message.error))); else task.resolve(message.result);
    }
    if (message.method === 'Runtime.exceptionThrown') exceptions.push(message.params.exceptionDetails);
    if (message.method === 'Runtime.consoleAPICalled' && message.params.type === 'error') consoleErrors.push(message.params);
    if (message.method === 'Log.entryAdded' && message.params.entry.level === 'error') consoleErrors.push(message.params.entry);
    if (message.method === 'Network.responseReceived') network.push({ url: message.params.response.url, status: message.params.response.status });
    if (message.method === 'Network.loadingFailed') network.push({ failed: true, error: message.params.errorText });
  });
  cdp = (method, params = {}, sessionId) => new Promise((resolve, reject) => {
    const callId = ++id;
    const timer = setTimeout(() => { pending.delete(callId); reject(new Error('CDP timeout: ' + method)); }, 15000);
    pending.set(callId, { resolve, reject, timer });
    ws.send(JSON.stringify({ id: callId, method, params, ...(sessionId ? { sessionId } : {}) }));
  });
  const { targetId } = await cdp('Target.createTarget', { url: 'about:blank' });
  const { sessionId } = await cdp('Target.attachToTarget', { targetId, flatten: true });
  const call = (method, params) => cdp(method, params, sessionId);
  for (const method of ['Page.enable', 'Runtime.enable', 'Log.enable', 'Network.enable']) await call(method);
  async function evaluate(expression) {
    const result = await call('Runtime.evaluate', { expression, returnByValue: true, awaitPromise: true });
    if (result.exceptionDetails) throw new Error(JSON.stringify(result.exceptionDetails));
    return result.result.value;
  }
  async function ready() {
    await until(() => evaluate("document.readyState === 'complete' && document.getElementById('health-status')?.textContent === '运行正常'"), 'page and health ready');
    await pause(250);
  }
  async function snapshot(label, width = 1440, height = 1120) {
    await call('Emulation.setDeviceMetricsOverride', { width, height, deviceScaleFactor: 1, mobile: width < 600 });
    await pause(250);
    const layout = await evaluate(`({theme:document.documentElement.dataset.theme,body:getComputedStyle(document.body).backgroundColor,sidebar:getComputedStyle(document.querySelector('aside')).backgroundColor,topbar:getComputedStyle(document.querySelector('.topbar')).backgroundColor,card:getComputedStyle(document.querySelector('.metric')).backgroundColor,text:getComputedStyle(document.body).color,overflow:document.documentElement.scrollWidth>innerWidth,themePressed:document.getElementById('theme-toggle').getAttribute('aria-pressed'),health:document.getElementById('health-status').textContent})`);
    assert.equal(layout.overflow, false, label + ' horizontal overflow');
    const screenshot = await call('Page.captureScreenshot', { format: 'png', captureBeyondViewport: true });
    writeFileSync(new URL('BATCH_001_UI_' + label + '.png', base), Buffer.from(screenshot.data, 'base64'));
    results.push({ check: label, pass: true, ...layout });
    return layout;
  }
  await call('Page.navigate', { url: 'http://localhost:5180/' });
  await ready();
  await evaluate("localStorage.removeItem('ai-running-studio-preview-theme')");
  await call('Page.reload', { ignoreCache: true }); await ready();
  const light = await snapshot('light'); assert.equal(light.theme, 'light');
  await evaluate("document.getElementById('theme-toggle').click()");
  const dark = await snapshot('dark'); assert.equal(dark.theme, 'dark'); assert.equal(dark.themePressed, 'true');
  for (const area of ['body', 'sidebar', 'topbar', 'card', 'text']) assert.notEqual(light[area], dark[area], area + ' theme change');
  await call('Page.reload', { ignoreCache: true }); await ready();
  assert.equal(await evaluate('document.documentElement.dataset.theme'), 'dark');
  results.push({ check: 'dark persists after reload', pass: true });
  await evaluate("document.getElementById('theme-toggle').click()");
  await call('Page.reload', { ignoreCache: true }); await ready();
  assert.equal(await evaluate('document.documentElement.dataset.theme'), 'light');
  results.push({ check: 'light persists after reload', pass: true });
  await evaluate("document.getElementById('health-check').click()"); await ready();
  results.push({ check: 'manual health check HTTP200', pass: true });
  await snapshot('light_1920', 1920, 1200);
  await snapshot('light_mobile', 390, 844);
  await evaluate("document.getElementById('theme-toggle').click()");
  await snapshot('dark_mobile', 390, 844);
  await call('Network.emulateNetworkConditions', { offline: true, latency: 0, downloadThroughput: 0, uploadThroughput: 0 });
  await evaluate("document.getElementById('health-check').click()");
  await until(() => evaluate("document.getElementById('health-status').textContent === '检查失败' && !document.getElementById('health-check').disabled"), 'offline feedback');
  results.push({ check: 'offline health error and retry enabled', pass: true });
  await call('Network.emulateNetworkConditions', { offline: false, latency: 0, downloadThroughput: -1, uploadThroughput: -1 });
  await evaluate("document.getElementById('health-check').click()"); await ready();
  results.push({ check: 'health recovers after network restored', pass: true });
  assert.equal(exceptions.length, 0, 'uncaught page exceptions');
  const unexpectedErrors = consoleErrors.filter(entry => !JSON.stringify(entry).includes('ERR_INTERNET_DISCONNECTED'));
  assert.equal(unexpectedErrors.length, 0, 'unexpected console errors: ' + JSON.stringify(unexpectedErrors));
  for (const path of ['/', '/theme.js', '/health']) assert.ok(network.some(item => item.url === 'http://localhost:5180' + path && item.status === 200), 'HTTP200 ' + path);
  results.push({ check: 'no unexpected console errors; page/script/health HTTP200', pass: true });
  writeFileSync(new URL('BATCH_001_UI_browser.json', base), JSON.stringify({ checkedAt: new Date().toISOString(), executable, results, exceptions, consoleErrors, network }, null, 2));
  console.log(JSON.stringify({ results, unexpectedConsoleErrors: unexpectedErrors.length }, null, 2));
} catch (error) {
  writeFileSync(new URL('BATCH_001_UI_browser.json', base), JSON.stringify({ checkedAt: new Date().toISOString(), executable, error: error.message, results, exceptions, consoleErrors, network }, null, 2));
  console.error(error.message); process.exitCode = 1;
} finally {
  writeFileSync(new URL('BATCH_001_UI_browser.stderr.log', base), stderr);
  if (cdp && ws?.readyState === WebSocket.OPEN) { try { await cdp('Browser.close'); } catch { /* Browser may close before replying. */ } }
  ws?.close();
  if (child.exitCode === null) child.kill();
}
