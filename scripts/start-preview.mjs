import net from 'node:net';
import { spawn } from 'node:child_process';
import { openSync, closeSync, mkdirSync, writeFileSync } from 'node:fs';
import { fileURLToPath } from 'node:url';

const url = 'http://127.0.0.1:5180';
async function healthy() {
  try {
    const res = await fetch(url + '/health', { signal: AbortSignal.timeout(1500) });
    const json = await res.json();
    return res.ok && json.service === 'ai-running-studio-batch001-preview' && json.status === 'UP';
  } catch { return false; }
}
if (await healthy()) { console.log('Existing Batch 001 preview healthy: http://localhost:5180'); process.exit(0); }
await new Promise((resolve, reject) => {
  const probe = net.createServer();
  probe.once('error', reject);
  probe.listen(5180, '127.0.0.1', () => probe.close(resolve));
}).catch(error => { console.error('Port 5180 unavailable; existing processes were left running:', error.code); process.exit(1); });
mkdirSync(new URL('../logs/frontend/', import.meta.url), { recursive: true });
const out = openSync(new URL('../logs/frontend/BATCH_001_preview.stdout.log', import.meta.url), 'a');
const err = openSync(new URL('../logs/frontend/BATCH_001_preview.stderr.log', import.meta.url), 'a');
const child = spawn(process.execPath, [fileURLToPath(new URL('./preview-server.mjs', import.meta.url))], {
  cwd: fileURLToPath(new URL('../', import.meta.url)), detached: true, windowsHide: true, stdio: ['ignore', out, err],
});
child.on('error', error => { console.error(error.message); process.exitCode = 1; });
child.unref(); closeSync(out); closeSync(err);
for (let i = 0; i < 20; i++) {
  if (await healthy()) {
    writeFileSync(new URL('../logs/frontend/BATCH_001_preview.pid', import.meta.url), String(child.pid));
    console.log('Preview healthy: http://localhost:5180; PID=' + child.pid); process.exit(0);
  }
  await new Promise(resolve => setTimeout(resolve, 250));
}
console.error('Preview did not become healthy. Inspect logs/frontend/BATCH_001_preview.*.log'); process.exitCode = 1;
