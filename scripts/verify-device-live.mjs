import assert from 'node:assert/strict';
import {readFileSync,writeFileSync,existsSync,statSync} from 'node:fs';
import {createHash} from 'node:crypto';
import path from 'node:path';
import {root,dataDirectory} from './runtime.mjs';

const results=[];
async function json(origin,url,status=200){const response=await fetch(origin+url,{signal:AbortSignal.timeout(10000)});assert.equal(response.status,status);const body=await response.json();assert.equal(body.code,status===200?0:status);results.push({origin,url,status,pass:true});return body.data;}
const backend='http://127.0.0.1:8080',frontend='http://127.0.0.1:5173';
const health=await json(backend,'/api/health');assert.equal(health.status,'UP');assert.equal(health.version,'0.4.0');
const info=await json(backend,'/api/system/info');assert.equal(info.schemaVersion,2);assert.equal(info.databaseEngine,'H2');assert.deepEqual(info.externalServices,[]);
await json(backend,'/api/dashboard/overview');await json(backend,'/api/auth/status');await json(backend,'/api/devices',401);
await json(frontend,'/api/health');await json(frontend,'/api/auth/status');await json(frontend,'/api/devices',401);
for(const url of ['/devices','/login','/src/views/devices/DevicesView.vue','/src/views/auth/LoginView.vue','/src/router/index.ts']){const response=await fetch(frontend+url,{signal:AbortSignal.timeout(10000)});assert.equal(response.status,200);const text=await response.text();assert.ok(text.length>100);if(url.includes('DevicesView'))assert.ok(text.includes('设备与数据来源'));results.push({origin:frontend,url,status:response.status,pass:true});}
const design=readFileSync(path.join(root,'docs/BATCH_003_DESIGN.md'));assert.equal(createHash('sha256').update(design).digest('hex').toUpperCase(),'AC34C0DF3DED8EB32DF2A1E87998C17432EC7B38BD200ED19DAF9785C717FCBB');results.push({check:'Batch003 original design preserved',pass:true});
const file=path.join(dataDirectory,'h2/ai_running_studio.mv.db');assert.ok(existsSync(file));assert.ok(statSync(file).size>0);results.push({check:'Official persistent H2 file present',bytes:statSync(file).size,pass:true});
const client=JSON.parse(readFileSync(path.join(root,'logs/test/BATCH_004_client.json'),'utf8'));assert.equal(client.results.length,9);assert.ok(client.results.every(value=>value.pass));
const theme=JSON.parse(readFileSync(path.join(root,'logs/test/BATCH_004_theme.json'),'utf8'));assert.equal(theme.results.length,10);assert.ok(theme.results.every(value=>value.pass));
writeFileSync(path.join(root,'logs/test/BATCH_004_live.json'),JSON.stringify({checkedAt:new Date().toISOString(),results,health,info,scope:'Official HTTP/resources/DB file checks; unauthorized401 intentional; no production password or config written'},null,2));
console.log(JSON.stringify({passed:results.length,health,info},null,2));
