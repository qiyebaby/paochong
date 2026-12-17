import http from 'node:http';
import { readFileSync } from 'node:fs';

const server = http.createServer((req, res) => {
  const headers = {
    'Cache-Control': 'no-store',
    'X-Content-Type-Options': 'nosniff',
    'Content-Security-Policy': "default-src 'none'; script-src 'self'; connect-src 'self'; style-src 'unsafe-inline'; base-uri 'none'; frame-ancestors 'none'",
  };
  const path = req.url?.split('?')[0];
  if (!['GET', 'HEAD'].includes(req.method)) {
    res.writeHead(405, { ...headers, Allow: 'GET, HEAD' }); res.end(); return;
  }
  let body;
  if (path === '/') { body = readFileSync(new URL('../docs/preview/index.html', import.meta.url)); headers['Content-Type'] = 'text/html; charset=utf-8'; }
  else if (path === '/theme.js') {
    body = readFileSync(new URL('../docs/preview/theme.js', import.meta.url));
    headers['Content-Type'] = 'text/javascript; charset=utf-8';
  }
  else if (path === '/health') {
    body = JSON.stringify({ service: 'ai-running-studio-batch001-preview', status: 'UP', batch: '001' });
    headers['Content-Type'] = 'application/json; charset=utf-8';
  } else { res.writeHead(404, headers); res.end(); return; }
  res.writeHead(200, headers);
  res.end(req.method === 'HEAD' ? undefined : body);
});
server.on('error', error => { console.error(new Date().toISOString(), error.message); process.exitCode = 1; });
server.listen(5180, '127.0.0.1', () => console.log(new Date().toISOString(), 'Batch 001 preview listening http://localhost:5180'));
