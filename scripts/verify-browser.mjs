import { spawnSync } from 'node:child_process';
import { mkdirSync, writeFileSync, existsSync } from 'node:fs';
import { fileURLToPath } from 'node:url';

const profile = fileURLToPath(new URL('../.runtime/chrome-batch001/', import.meta.url));
const screenshot = fileURLToPath(new URL('../logs/test/BATCH_001_desktop.png', import.meta.url));
mkdirSync(profile, { recursive: true });
const result = spawnSync('C:/Program Files/Google/Chrome/Application/chrome.exe', [
  '--headless', '--disable-gpu', '--no-first-run', '--no-default-browser-check',
  '--disable-background-networking', '--user-data-dir=' + profile,
  '--window-size=1440,1100', '--screenshot=' + screenshot, '--dump-dom',
  'http://localhost:5180/',
], { encoding: 'utf8', timeout: 20000, windowsHide: true, maxBuffer: 4 * 1024 * 1024 });
writeFileSync(new URL('../logs/test/BATCH_001_browser.stdout.html', import.meta.url), result.stdout || '');
writeFileSync(new URL('../logs/test/BATCH_001_browser.stderr.log', import.meta.url), result.stderr || '');
const report = {
  checkedAt: new Date().toISOString(), exitCode: result.status,
  error: result.error?.message || null,
  renderedExpectedPage: Boolean(result.stdout?.includes('开发环境与架构总览')),
  screenshotExists: existsSync(screenshot),
  limitations: '独立 Chrome 渲染；未采集 DevTools 控制台、网络面板或执行自动布局断言',
};
writeFileSync(new URL('../logs/test/BATCH_001_browser.json', import.meta.url), JSON.stringify(report, null, 2));
console.log(JSON.stringify(report, null, 2));
if (result.status !== 0 || !report.renderedExpectedPage || !report.screenshotExists) process.exitCode = 1;
