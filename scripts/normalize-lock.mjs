import { readFileSync, writeFileSync } from 'node:fs';
import { root } from './runtime.mjs';
import path from 'node:path';

const file=path.join(root,'frontend/package-lock.json');
const lock=JSON.parse(readFileSync(file,'utf8'));
const sources=JSON.parse(readFileSync(path.join(root,'.runtime/npm-source-map.json'),'utf8'));
let count=0;
for(const entry of Object.values(lock.packages)) {
  if(entry.resolved?.startsWith('http://127.0.0.1:5399/')) {
    if(!sources[entry.resolved]) throw new Error('Missing original tarball URL: '+entry.resolved);
    entry.resolved=sources[entry.resolved];count++;
  }
}
writeFileSync(file,JSON.stringify(lock,null,2)+'\n');
console.log('Restored original registry URLs for '+count+' lockfile entries; integrity values unchanged');
