import assert from 'node:assert/strict';
import {spawn,spawnSync} from 'node:child_process';
import {mkdirSync,openSync,closeSync,writeFileSync,readFileSync,existsSync} from 'node:fs';
import {randomBytes} from 'node:crypto';
import {pathToFileURL} from 'node:url';
import path from 'node:path';
import net from 'node:net';
import {root,java,jar} from './runtime.mjs';

const stateFile=path.join(root,'.runtime/device-client-test.json');
const pause=ms=>new Promise(resolve=>setTimeout(resolve,ms));
async function healthy(){try{const response=await fetch('http://127.0.0.1:8081/api/health',{signal:AbortSignal.timeout(1500)});return response.ok?(await response.json()).data:null;}catch{return null;}}
async function wait(check,label,timeout=60000){const start=Date.now();while(Date.now()-start<timeout){if(await check())return;await pause(250);}throw new Error('Timeout '+label);}
async function free(port){await new Promise((resolve,reject)=>{const server=net.createServer();server.once('error',reject);server.listen(port,'127.0.0.1',()=>server.close(resolve));});}
function launch(exe,args,cwd,env,label){const out=openSync(path.join(root,'logs/test/BATCH_004_'+label+'.stdout.log'),'a');const err=openSync(path.join(root,'logs/test/BATCH_004_'+label+'.stderr.log'),'a');const child=spawn(exe,args,{cwd,env,windowsHide:true,detached:true,stdio:['ignore',out,err]});closeSync(out);closeSync(err);child.on('error',error=>console.error(error.message));child.unref();return child;}
if(process.argv.includes('--stop')){
  if(!existsSync(stateFile))process.exit(0);
  const state=JSON.parse(readFileSync(stateFile,'utf8'));const current=await healthy();
  if(current&&current.pid===state.backendPid){writeFileSync(path.join(state.directory,'backend.stop'),String(current.pid));await wait(async()=>!(await healthy()),'isolated backend shutdown');}
  if(state.frontendPid){const ports=spawnSync('netstat.exe',['-ano','-p','tcp'],{encoding:'utf8',windowsHide:true});const owner=ports.stdout.match(/TCP\s+127\.0\.0\.1:5174\s+[^\r\n]*LISTENING\s+(\d+)\s*(?:\r?\n|$)/);if(owner&&Number(owner[1])===state.frontendPid){try{process.kill(state.frontendPid);}catch(error){if(error.code!=='ESRCH')throw error;}}else if(owner)throw new Error('Isolated frontend ownership changed; left running');}
  console.log('Stopped owned isolated test services');process.exit(0);
}
await free(8081);
const directory=path.join(root,'data/tests/device-client-'+Date.now());mkdirSync(directory,{recursive:true});
const password=randomBytes(18).toString('hex');
const backend=launch(java,['-Dfile.encoding=UTF-8','-Duser.timezone=UTC','-jar',jar],root,{...process.env,STUDIO_DATA_DIR:directory.replaceAll('\\','/'),STUDIO_DB_PASSWORD:randomBytes(32).toString('hex'),STUDIO_BACKEND_PORT:'8081',SPRING_PROFILES_ACTIVE:'test'},'client-backend');
const state={directory,password,backendPid:backend.pid,frontendPid:null};
writeFileSync(stateFile,JSON.stringify(state));
const results=[];let viteServer;
try{
  await wait(healthy,'isolated H2 backend');
  const vite=await import(pathToFileURL(path.join(root,'frontend/node_modules/vite/dist/node/index.js')));
  viteServer=await vite.createServer({root:path.join(root,'frontend'),server:{middlewareMode:true,hmr:false,watch:null}});
  const client=await viteServer.ssrLoadModule('/src/api/client.ts');
  const axios=(await import(pathToFileURL(path.join(root,'frontend/node_modules/axios/index.js')))).default;
  const transport=axios.getAdapter('http');const cookies=new Map();
  const saveCookies=headers=>{for(const line of headers?.['set-cookie']??[]){const pair=line.split(';')[0];const index=pair.indexOf('=');const key=pair.slice(0,index),value=pair.slice(index+1);if(value)cookies.set(key,value);else cookies.delete(key);}};
  client.http.defaults.baseURL='http://127.0.0.1:8081/api';
  // Real Axios HTTP transport, adding Node's missing cookie jar after CSRF resolution.
  client.http.defaults.adapter=async config=>{config.headers.set('Cookie',[...cookies].map(([key,value])=>key+'='+value).join('; '));try{const response=await transport(config);saveCookies(response.headers);return response;}catch(error){saveCookies(error.response?.headers);throw error;}};
  const {authApi}=await viteServer.ssrLoadModule('/src/api/auth.ts');const {deviceApi}=await viteServer.ssrLoadModule('/src/api/devices.ts');
  const initial=await authApi.status();assert.equal(initial.setupRequired,true);const signed=await authApi.setup(password);assert.equal(signed.authenticated,true);assert.ok(!JSON.stringify(signed).includes(password));results.push({check:'real frontend setup/CSRF/session',pass:true});
  const providers=await deviceApi.providers();assert.equal(providers.length,4);assert.ok(providers.every(value=>value.capabilities.canSync===false));results.push({check:'real provider catalog unintegrated',pass:true});
  const created=await deviceApi.create({providerCode:'COROS',displayName:'隔离客户端验证配置',deviceModel:null,notes:null,enabled:true});assert.equal(typeof created.id,'string');assert.equal(created.authorizationStatus,'NOT_AUTHORIZED');assert.equal(created.lastSuccessfulSyncAt,null);results.push({check:'real frontend create and honest state',pass:true});
  const updated=await deviceApi.update(created.id,{displayName:'隔离客户端验证配置-修改',deviceModel:'用户填写型号',notes:'仅隔离测试数据',enabled:false,version:created.version});assert.equal(updated.version,1);assert.equal(updated.enabled,false);results.push({check:'real frontend update and version',pass:true});
  const first=await client.send('POST','/devices/'+created.id+'/sync-check',undefined,{headers:{'Idempotency-Key':'isolated-client-idempotency'}});const repeated=await client.send('POST','/devices/'+created.id+'/sync-check',undefined,{headers:{'Idempotency-Key':'isolated-client-idempotency'}});assert.deepEqual(first,repeated);assert.equal(first.allowed,false);results.push({check:'real frontend blocked check and idempotency',pass:true});
  try{await client.send('POST','/devices/'+created.id+'/sync');throw new Error('Expected blocked sync');}catch(error){assert.equal(error.response?.status,409);results.push({check:'real sync request rejected with409',pass:true});}
  const logs=await deviceApi.logs({});assert.equal(logs.total,2);assert.ok(logs.records.every(value=>value.status==='BLOCKED'&&value.totalCount===null));results.push({check:'real log query no success or fabricated counts',pass:true});
  await deviceApi.delete(created.id,updated.version);assert.equal((await deviceApi.list({})).total,0);assert.ok((await deviceApi.logs({})).records.every(value=>value.deviceDeleted));results.push({check:'real frontend delete preserves audit',pass:true});
  await authApi.logout();assert.equal((await authApi.status()).authenticated,false);try{await deviceApi.list({});throw new Error('Expected login required');}catch(error){assert.equal(error.response?.status,401);results.push({check:'logout revokes private API access',pass:true});}
  if(process.argv.includes('--keep')){
    await authApi.login('local',password);
    for(const providerCode of ['COROS','FIT_FILE'])await deviceApi.create({providerCode,displayName:'隔离浏览器测试-'+providerCode,deviceModel:null,notes:'测试夹具，非正式设备',enabled:true});
    await free(5174);
    const frontend=launch(process.execPath,[path.join(root,'frontend/node_modules/vite/bin/vite.js'),'--host','127.0.0.1','--port','5174','--strictPort'],path.join(root,'frontend'),{...process.env,STUDIO_API_TARGET:'http://127.0.0.1:8081'},'client-frontend');state.frontendPid=frontend.pid;writeFileSync(stateFile,JSON.stringify(state));
    await wait(async()=>{try{return (await fetch('http://127.0.0.1:5174/devices')).ok;}catch{return false;}},'isolated frontend');
  }
  writeFileSync(path.join(root,'logs/test/BATCH_004_client.json'),JSON.stringify({checkedAt:new Date().toISOString(),results,scope:'Actual frontend Axios modules + isolated H2 HTTP server; cookies/CSRF real, no fake HTTP responses; not browser visual tests'},null,2));console.log(JSON.stringify({passed:results.length,results},null,2));
}catch(error){writeFileSync(path.join(root,'logs/test/BATCH_004_client.json'),JSON.stringify({error:error.message,results},null,2));console.error(error.message);process.exitCode=1;}
finally{
  if(viteServer)await viteServer.close();
  if(!process.argv.includes('--keep')||process.exitCode){const current=await healthy();if(current?.pid===backend.pid){writeFileSync(path.join(directory,'backend.stop'),String(backend.pid));await wait(async()=>!(await healthy()),'test backend stop');}}
}
