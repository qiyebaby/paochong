import { spawnSync } from 'node:child_process';
import net from 'node:net';
import { mkdirSync, writeFileSync } from 'node:fs';
import { fileURLToPath } from 'node:url';

const root = fileURLToPath(new URL('../', import.meta.url));
function command(exe, args) {
  const result = spawnSync(exe, args, { cwd: root, encoding: 'utf8', timeout: 10000, windowsHide: true });
  return { ok: result.status === 0, output: [result.stdout, result.stderr, result.error?.message].filter(Boolean).join('\n').trim() };
}
function probe(port, payload) {
  return new Promise(resolve => {
    const socket = net.createConnection({ host: '127.0.0.1', port });
    let settled = false;
    function finish(result) { if (!settled) { settled = true; socket.destroy(); resolve(result); } }
    socket.setTimeout(2000);
    socket.on('connect', () => { if (payload) socket.write(payload); else if (port !== 3306) finish({ port, reachable: true }); });
    socket.on('data', data => {
      if (port === 3306) {
        const end = data.indexOf(0, 5);
        finish({ port, reachable: true, serverVersion: end > 5 ? data.subarray(5, end).toString() : 'greeting unavailable' });
      } else finish({ port, reachable: true, response: data.toString().trim() });
    });
    socket.on('timeout', () => finish({ port, reachable: !socket.connecting, error: 'timeout' }));
    socket.on('error', error => finish({ port, reachable: false, error: error.code }));
  });
}
const report = {
  checkedAt: new Date().toISOString(),
  node: process.version,
  defaultJava: command('java', ['-version']),
  projectJava: command('C:/Program Files/Java/jdk-17.0.12/bin/java.exe', ['-version']),
  projectJavac: command('C:/Program Files/Java/jdk-17.0.12/bin/javac.exe', ['-version']),
  maven: command('mvn', ['-version']),
  git: command('git', ['-c', 'safe.directory=F:/project/paochong', 'status', '--short']),
  ports: await Promise.all([probe(5173), probe(5180), probe(8080), probe(3306), probe(6379, '*1\r\n$4\r\nPING\r\n')]),
};
mkdirSync(new URL('../logs/test/', import.meta.url), { recursive: true });
writeFileSync(new URL('../logs/test/BATCH_001_environment.json', import.meta.url), JSON.stringify(report, null, 2) + '\n');
console.log(JSON.stringify(report, null, 2));
