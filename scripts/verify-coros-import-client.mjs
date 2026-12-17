import assert from 'node:assert/strict';
import {spawn,spawnSync} from 'node:child_process';
import {mkdirSync,readFileSync,writeFileSync,openSync,closeSync} from 'node:fs';
import {randomBytes} from 'node:crypto';
import {pathToFileURL} from 'node:url';
import path from 'node:path';
import net from 'node:net';
import {root,java,jar} from './runtime.mjs';
const pause=ms=>new Promise(resolve=>setTimeout(resolve,ms));
async function free(port){await new Promise((resolve,reject)=>{const test=net.createServer();test.once('error',reject);test.listen(port,'127.0.0.1',()=>test.close(resolve));});}
async function health(){try{const response=await fetch('http://127.0.0.1:8081/api/health',{signal:AbortSignal.timeout(1500)});return response.ok?(await response.json()).data:null;}catch{return null;}}
async function wait(check,label){const start=Date.now();while(Date.now()-start<60000){if(await check())return;await pause(250);}throw new Error('Timeout '+label);}
function launch(exe,args,env,cwd,label){const out=openSync(path.join(root,'logs/test/BATCH_008_C2_'+label+'.stdout.log'),'a'),err=openSync(path.join(root,'logs/test/BATCH_008_C2_'+label+'.stderr.log'),'a');const child=spawn(exe,args,{cwd,env,windowsHide:true,detached:true,stdio:['ignore',out,err]});closeSync(out);closeSync(err);child.unref();return child;}
await free(8081);const directory=path.join(root,'data/tests/coros-import-client-'+Date.now());mkdirSync(directory,{recursive:true});const password=randomBytes(18).toString('hex');
const env={...process.env,STUDIO_DATA_DIR:directory.replaceAll('\\','/'),STUDIO_DB_PASSWORD:randomBytes(32).toString('hex'),STUDIO_BACKEND_PORT:'8081',SPRING_PROFILES_ACTIVE:'test'};
const seeded=spawnSync(java,['-Dfile.encoding=UTF-8','-cp','backend/target/classes'+path.delimiter+'.runtime/idea-test-libraries/BOOT-INF/lib/*','scripts/test-support/SeedCorosImportClient.java'],{cwd:root,env,windowsHide:true,encoding:'utf8'});writeFileSync(path.join(root,'logs/test/BATCH_008_C2_seed.log'),(seeded.stdout||'')+(seeded.stderr||''));if(seeded.status!==0)throw new Error('Isolated fixture seed failed');
const seed=JSON.parse(readFileSync(path.join(root,'.runtime/coros-import-client-seed.json'),'utf8'));
const backend=launch(java,['-Dfile.encoding=UTF-8','-jar',jar],env,root,'client-backend');let server;const results=[];
try{
 await wait(health,'test backend');const vite=await import(pathToFileURL(path.join(root,'frontend/node_modules/vite/dist/node/index.js')));server=await vite.createServer({root:path.join(root,'frontend'),server:{middlewareMode:true,hmr:false,watch:null}});
 const client=await server.ssrLoadModule('/src/api/client.ts');const axios=(await import(pathToFileURL(path.join(root,'frontend/node_modules/axios/index.js')))).default;const adapter=axios.getAdapter('http'),cookies=new Map();
 const save=headers=>{for(const line of headers?.['set-cookie']??[]){const pair=line.split(';')[0],index=pair.indexOf('=');const key=pair.slice(0,index),value=pair.slice(index+1);if(value)cookies.set(key,value);else cookies.delete(key);}};
 client.http.defaults.baseURL='http://127.0.0.1:8081/api';client.http.defaults.adapter=async config=>{config.headers.set('Cookie',[...cookies].map(([key,value])=>key+'='+value).join('; '));try{const result=await adapter(config);save(result.headers);return result;}catch(error){save(error.response?.headers);throw error;}};
 const {authApi}=await server.ssrLoadModule('/src/api/auth.ts');const {corosApi}=await server.ssrLoadModule('/src/api/coros.ts');const {activityApi}=await server.ssrLoadModule('/src/api/activities.ts');
 try{await corosApi.preview(seed.deviceId,seed.snapshotId);throw new Error('Expected401');}catch(error){assert.equal(error.response?.status,401);}results.push({check:'anonymous preview401',pass:true});
 await authApi.setup(password);results.push({check:'actual Axios setup/session/CSRF',pass:true});
 const preview=await corosApi.preview(seed.deviceId,seed.snapshotId);assert.equal(preview.ready,4);assert.equal(preview.issues.length,0);assert.equal(preview.existing,0);assert.ok(preview.records.every(row=>typeof row.externalActivityId==='string'));assert.equal((await activityApi.list({provider:'COROS'})).total,0);results.push({check:'real saved MCP format preview4, stable string IDs, no writes',pass:true});
 const imported=await corosApi.importSnapshot(seed.deviceId,seed.snapshotId);assert.equal(imported.created,4);assert.equal(imported.rejected,0);results.push({check:'actual protected import4 via Axios/CSRF',pass:true});
 const repeated=await corosApi.importSnapshot(seed.deviceId,seed.snapshotId);assert.equal(repeated.created,0);assert.equal(repeated.existing,4);results.push({check:'repeated import creates0 existing4',pass:true});
 const page=await activityApi.list({provider:'COROS'});assert.equal(page.total,4);assert.equal(Number(page.summary.distanceM),31960);assert.equal(page.summary.durationS,11171);assert.ok(page.records.every(row=>row.providerCode==='COROS'&&row.editable===false));results.push({check:'actual record API displays4, distance31960/time11171, COROS read-only',pass:true});
 const detail=await activityApi.detail(page.records[0].id);assert.equal(detail.gpsAvailable,false);assert.equal(detail.samplesAvailable,false);assert.equal(detail.vo2max,null);results.push({check:'actual detail does not fabricate samples/VO2max',pass:true});
 const snapshot=await corosApi.snapshot(seed.deviceId,seed.snapshotId);assert.equal(snapshot.mappingStatus,'IMPORTED');assert.equal((await corosApi.preview(seed.deviceId,seed.snapshotId)).existing,4);results.push({check:'snapshot status and preview updated',pass:true});
 await authApi.logout();try{await corosApi.preview(seed.deviceId,seed.snapshotId);throw new Error('Expected401');}catch(error){assert.equal(error.response?.status,401);}results.push({check:'logout protects original snapshots',pass:true});
 if(process.argv.includes('--keep')){await free(5174);const front=launch(process.execPath,[path.join(root,'frontend/node_modules/vite/bin/vite.js'),'--host','127.0.0.1','--port','5174','--strictPort'],{...process.env,STUDIO_API_TARGET:'http://127.0.0.1:8081'},path.join(root,'frontend'),'client-frontend');writeFileSync(path.join(root,'.runtime/coros-client-test.json'),JSON.stringify({directory,password,backendPid:backend.pid,frontendPid:front.pid}));}
 console.log(JSON.stringify({passed:results.length,results},null,2));
}catch(error){results.push({check:'actual client',pass:false,error:error.message});console.error(error.message);process.exitCode=1;}
finally{writeFileSync(path.join(root,'logs/test/BATCH_008_C2_client.json'),JSON.stringify({checkedAt:new Date().toISOString(),results,scope:'Real user MCP snapshot format, isolated H2 fixture; real Axios/cookies/CSRF/HTTP, no simulated server responses or real credentials'},null,2));if(server)await server.close();if(!process.argv.includes('--keep')||process.exitCode){const current=await health();if(current?.pid===backend.pid){writeFileSync(path.join(directory,'backend.stop'),String(current.pid));await wait(async()=>!(await health()),'test stop');}}}
