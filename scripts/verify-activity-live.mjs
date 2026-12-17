import assert from 'node:assert/strict';
import {readFileSync,writeFileSync,existsSync,statSync} from 'node:fs';
import {createHash} from 'node:crypto';
import path from 'node:path';
import {root,dataDirectory} from './runtime.mjs';
const results=[];
async function json(origin,url,status=200){const response=await fetch(origin+url,{signal:AbortSignal.timeout(10000)});assert.equal(response.status,status);const body=await response.json();assert.equal(body.code,status===200?0:status);results.push({origin,url,status,pass:true});return body.data;}
const backend='http://127.0.0.1:8080',frontend='http://127.0.0.1:5173';
const health=await json(backend,'/api/health');assert.equal(health.version,'0.5.0');assert.equal(health.database,'UP');const info=await json(backend,'/api/system/info');assert.equal(info.schemaVersion,3);assert.equal(info.databaseEngine,'H2');assert.deepEqual(info.externalServices,[]);
await json(backend,'/api/activities',401);await json(backend,'/api/devices',401);await json(frontend,'/api/auth/status');await json(frontend,'/api/activities',401);const dashboard=await json(frontend,'/api/dashboard/overview');assert.equal(dashboard.activitiesUrl,'/activities');
for(const url of ['/activities','/activities/1','/login','/src/views/activities/ActivitiesView.vue','/src/views/activities/ActivityEditor.vue','/src/views/activities/ActivityDetailView.vue','/src/router/index.ts']){const response=await fetch(frontend+url,{signal:AbortSignal.timeout(10000)});assert.equal(response.status,200);const content=await response.text();assert.ok(content.length>100);results.push({url,status:200,pass:true});}
const design=readFileSync(path.join(root,'docs/BATCH_003_DESIGN.md'));assert.equal(createHash('sha256').update(design).digest('hex').toUpperCase(),'AC34C0DF3DED8EB32DF2A1E87998C17432EC7B38BD200ED19DAF9785C717FCBB');results.push({check:'deferred design unchanged',pass:true});const file=path.join(dataDirectory,'h2/ai_running_studio.mv.db');assert.ok(existsSync(file)&&statSync(file).size>0);results.push({check:'official H2 file persists',pass:true});
const client=JSON.parse(readFileSync(path.join(root,'logs/test/BATCH_005_client.json'),'utf8'));assert.equal(client.results.length,11);assert.ok(client.results.every(value=>value.pass));const forms=JSON.parse(readFileSync(path.join(root,'logs/test/BATCH_005_forms.json'),'utf8'));assert.equal(forms.results.length,7);assert.ok(forms.results.every(value=>value.pass));
writeFileSync(path.join(root,'logs/test/BATCH_005_live.json'),JSON.stringify({checkedAt:new Date().toISOString(),results,health,info,scope:'Official health/routes/modules/401 protection; no production records/passwords written'},null,2));console.log(JSON.stringify({passed:results.length,health,info},null,2));
