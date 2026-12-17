import assert from 'node:assert/strict';
import { writeFileSync } from 'node:fs';

const results = [];
const origin = 'http://127.0.0.1:5180';
async function check(path, expected, method = 'GET') {
  const res = await fetch(origin + path, { method, signal: AbortSignal.timeout(3000) });
  assert.equal(res.status, expected);
  assert.equal(res.headers.get('x-content-type-options'), 'nosniff');
  results.push({ path, method, status: res.status, pass: true });
  return res;
}
const health = await (await check('/health', 200)).json();
assert.equal(health.service, 'ai-running-studio-batch001-preview');
const page = await (await check('/', 200)).text();
assert.match(page, /AI Running Studio/);
assert.match(page, /环境验收/);
assert.match(page, /没有设备数据/);
await check('/', 200, 'HEAD');
await check('/docs/TECH_DECISIONS.md', 404);
await check('/.git/config', 404);
await check('/%2e%2e/AI_Running_Studio_开发总规范_V1.0.md', 404);
await check('/health', 405, 'POST');
const report = { checkedAt: new Date().toISOString(), results, scope: '开发辅助服务 HTTP 检查，不是前后端业务测试' };
writeFileSync(new URL('../logs/test/BATCH_001_http.json', import.meta.url), JSON.stringify(report, null, 2));
console.log(JSON.stringify(report, null, 2));
