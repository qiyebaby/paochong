// Development-only, read-only bridge to existing npm tarballs. Never a product service.
const http = require('node:http');
const fs = require('node:fs');
const zlib = require('node:zlib');
const path = require('node:path');
const cacache = require('F:/develop/nodejs/node_modules/npm/node_modules/cacache');
const semver = require('F:/develop/nodejs/node_modules/npm/node_modules/semver');
const cache = 'F:/develop/nodejs/node_cache/_cacache';
const root = path.resolve(__dirname, '..');
const origin = 'http://127.0.0.1:5399';
const packages = new Map(); const sources = {};
function manifest(data) {
  const tar = zlib.gunzipSync(data);
  for (let offset = 0; offset + 512 <= tar.length;) {
    const name = tar.subarray(offset, offset + 100).toString().split('\0')[0];
    const size = parseInt(tar.subarray(offset + 124, offset + 136).toString().replace(/\0/g, '').trim(), 8) || 0;
    if (/^[^/]+\/package\.json$/.test(name.replace(/^\.\//, '')) || name === 'package.json') return JSON.parse(tar.subarray(offset + 512, offset + 512 + size).toString());
    offset += 512 + Math.ceil(size / 512) * 512;
  }
  throw new Error('Tarball has no package manifest');
}
(async () => {
  const entries = await cacache.ls(cache);
  const keys = Object.keys(entries).filter(key => key.endsWith('.tgz'));
  async function metadata(name) {
    if (packages.has(name)) return packages.get(name);
    const versions = {};
    for (const key of keys) {
      const decoded = decodeURIComponent(key);
      if (!decoded.includes('/' + name + '/-/') && !decoded.includes('/packages/' + name + '/')) continue;
      const data = (await cacache.get(cache, key)).data;
      const info = manifest(data); if (info.name !== name) continue;
      const tarball = origin + '/tarball/' + encodeURIComponent(name) + '/' + info.version;
      sources[tarball] = key.replace('make-fetch-happen:request-cache:', '');
      versions[info.version] = { ...info, dist: { tarball, integrity: entries[key].integrity }, _cacheKey: key };
    }
    if (!Object.keys(versions).length) throw new Error('No cached tarballs: ' + name);
    const latest = Object.keys(versions).filter(v => semver.valid(v)).sort(semver.compare).at(-1);
    const result = { name, versions, 'dist-tags': { latest } };
    packages.set(name, result); return result;
  }
  const server = http.createServer(async (request, response) => {
    try {
      const url = new URL(request.url, origin);
      if (request.method !== 'GET') { response.writeHead(405); response.end(); return; }
      if (url.pathname.startsWith('/tarball/')) {
        const [, , encoded, version] = url.pathname.split('/'); const name = decodeURIComponent(encoded);
        const info = (await metadata(name)).versions[version]; if (!info) throw new Error('No cached version');
        const data = (await cacache.get(cache, info._cacheKey)).data;
        response.writeHead(200, { 'Content-Type': 'application/octet-stream' }); response.end(data);
      } else {
        const name = decodeURIComponent(url.pathname.slice(1));
        if (!/^(@[a-z0-9_.-]+\/)?[a-z0-9_.-]+$/i.test(name)) throw new Error('Invalid package');
        const data = await metadata(name);
        response.writeHead(200, { 'Content-Type': 'application/json' }); response.end(JSON.stringify(data));
      }
      fs.writeFileSync(path.join(root, '.runtime/npm-source-map.json'), JSON.stringify(sources, null, 2));
    } catch (error) { console.error(error.message); response.writeHead(404); response.end(JSON.stringify({ error: error.message })); }
  });
  server.listen(5399, '127.0.0.1', () => { fs.writeFileSync(path.join(root, '.runtime/cache-registry.pid'), String(process.pid)); console.log('Read-only cache registry ' + origin); });
  server.on('error', error => { console.error(error.message); process.exitCode = 1; });
})().catch(error => { console.error(error); process.exitCode = 1; });
