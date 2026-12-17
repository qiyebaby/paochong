import assert from 'node:assert/strict';
import {readFileSync,existsSync,writeFileSync} from 'node:fs';
import path from 'node:path';
import {root} from './runtime.mjs';
const results=[];
async function check(name,fn){await fn();results.push({check:name,pass:true});}
try{
  const health=await(await fetch('http://localhost:8080/api/health')).json();await check('running backend0.8 H2 UP',()=>{assert.equal(health.data.version,'0.8.0');assert.equal(health.data.database,'UP');assert.equal(health.data.status,'UP');});
  const info=await(await fetch('http://localhost:8080/api/system/info')).json();await check('real schema4 and no external database services',()=>{assert.equal(info.data.databaseEngine,'H2');assert.equal(info.data.schemaVersion,4);assert.deepEqual(info.data.externalServices,[]);});
  for(const route of ['/devices','/login','/activities','/dashboard'])await check('frontend '+route,async()=>{const response=await fetch('http://localhost:5173'+route);assert.equal(response.status,200);assert.ok((await response.text()).includes('<title>AI Running Studio</title>'));});
  await check('frontend proxy reaches new backend',async()=>{const response=await fetch('http://localhost:5173/api/health');assert.equal(response.status,200);assert.equal((await response.json()).data.version,'0.8.0');});
  for(const route of ['/api/devices/1/coros/snapshots','/api/devices/1/coros/tools'])await check('private COROS API rejects anonymous '+route,async()=>{assert.equal((await fetch('http://localhost:5173'+route)).status,401);});
  await check('served COROS component and valid template',async()=>{let response=await fetch('http://localhost:5173/src/views/devices/CorosConnection.vue');assert.equal(response.status,200);assert.ok((await response.text()).includes('coros-authorize'));response=await fetch('http://localhost:5173/src/views/devices/DevicesView.vue');assert.equal(response.status,200);assert.ok((await response.text()).includes('CorosConnection'));});
  await check('formal persistent H2 file',()=>{assert.ok(existsSync(path.join(root,'data/h2/ai_running_studio.mv.db')));assert.equal(readFileSync(path.join(root,'data/h2/.initialized'),'utf8').trim(),'schema=4');});
  await check('data/key files excluded from Git',()=>{const ignore=readFileSync(path.join(root,'.gitignore'),'utf8');assert.match(ignore,/^data\/$/m);assert.match(ignore,/^\.runtime\/$/m);});
  await check('no Redis/Redisson/MySQL dependencies',()=>{assert.ok(!/redis|redisson|mysql-connector/i.test(readFileSync(path.join(root,'backend/pom.xml'),'utf8')));});
  console.log(JSON.stringify({passed:results.length,results},null,2));
}catch(error){results.push({check:'live acceptance',pass:false,error:error.message});console.error(error.message);process.exitCode=1;}
finally{writeFileSync(path.join(root,'logs/test/BATCH_008_live.json'),JSON.stringify({checkedAt:new Date().toISOString(),results,scope:'Real running production services and served Vue modules; no account password reset or test records inserted'},null,2));}
