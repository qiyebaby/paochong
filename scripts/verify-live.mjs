import assert from 'node:assert/strict';
import { existsSync, statSync, writeFileSync } from 'node:fs';
import path from 'node:path';
import { root, dataDirectory } from './runtime.mjs';

const results=[];
async function request(origin,url,status=200,method='GET') {
  const response=await fetch(origin+url,{method,signal:AbortSignal.timeout(10000)});
  assert.equal(response.status,status,method+' '+url);
  const body=await response.json();
  assert.equal(body.code,status===200?0:status);
  results.push({origin,url,method,status:response.status,pass:true});return body.data;
}
const backend='http://127.0.0.1:8080'; const frontend='http://127.0.0.1:5173';
assert.equal((await request(backend,'/api/health')).database,'UP');
const info=await request(backend,'/api/system/info'); assert.equal(info.databaseEngine,'H2');assert.equal(info.databaseMode,'FILE');assert.deepEqual(info.externalServices,[]);
const overview=await request(backend,'/api/dashboard/overview');assert.deepEqual(overview.activities,[]);assert.ok(Object.values(overview.metrics).every(value=>value===null));assert.equal(overview.activityModuleReady,false);
await request(backend,'/api/dashboard/overview?days=0',400);await request(backend,'/api/dashboard/overview?days=abc',400);
await request(backend,'/api/health',403,'POST');await request(backend,'/h2-console',403);
for(const url of ['/api/health','/api/system/info','/api/dashboard/overview']) await request(frontend,url);
for(const url of ['/','/src/main.ts','/src/App.vue','/src/views/dashboard/DashboardView.vue']) {
  const response=await fetch(frontend+url,{signal:AbortSignal.timeout(10000)});assert.equal(response.status,200);const text=await response.text();assert.ok(text.length>100);results.push({origin:frontend,url,status:response.status,pass:true});
}
const file=path.join(dataDirectory,'h2/ai_running_studio.mv.db');assert.ok(existsSync(file));assert.ok(statSync(file).size>0);results.push({check:'H2 official file created outside target/temp',file,bytes:statSync(file).size,pass:true});
writeFileSync(path.join(root,'logs/test/BATCH_002_live.json'),JSON.stringify({checkedAt:new Date().toISOString(),results,info,scope:'HTTP/proxy/resources/file checks; browser visual checks separate'},null,2));
console.log(JSON.stringify({checks:results.length,info},null,2));
