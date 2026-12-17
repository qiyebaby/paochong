import assert from 'node:assert/strict';
import {spawn,spawnSync} from 'node:child_process';
import {mkdirSync,readFileSync,writeFileSync,openSync,closeSync} from 'node:fs';
import {createHash} from 'node:crypto';
import net from 'node:net';
import path from 'node:path';
import {root,java,jar} from './runtime.mjs';

// Exercise the Application main/classpath from backend cwd, without launcher-provided credentials.
const extraction=path.join(root,'.runtime/idea-test-libraries');mkdirSync(extraction,{recursive:true});
const jarTool=path.join(path.dirname(java),'jar.exe');
const extracted=spawnSync(jarTool,['xf',jar,'BOOT-INF/lib'],{cwd:extraction,windowsHide:true,encoding:'utf8'});
if(extracted.status!==0)throw new Error('Cannot extract existing packaged dependencies for IDE-equivalent test');
await new Promise((resolve,reject)=>{const test=net.createServer();test.once('error',reject);test.listen(8080,'127.0.0.1',()=>test.close(resolve));});
const env={...process.env};for(const key of ['STUDIO_DB_PASSWORD','STUDIO_DB_USER','STUDIO_CREDENTIAL_KEY','STUDIO_CREDENTIAL_KEY_ID','STUDIO_DATA_DIR','SPRING_PROFILES_ACTIVE'])delete env[key];
const secretFiles=['.runtime/backend-secret.json','.runtime/credential-key.json'];
const hash=relative=>createHash('sha256').update(readFileSync(path.join(root,relative))).digest('hex');
const before=secretFiles.map(hash);const results=[];
async function health(){try{const response=await fetch('http://127.0.0.1:8080/api/health',{signal:AbortSignal.timeout(1500)});return response.ok?(await response.json()).data:null;}catch{return null;}}
const wait=async(check,label)=>{const start=Date.now();while(Date.now()-start<50000){if(await check())return;await new Promise(resolve=>setTimeout(resolve,250));}throw new Error('Timeout '+label);};
async function run(label){
  const output=openSync(path.join(root,'logs/test/IDEA_start_'+label+'.stdout.log'),'a');const error=openSync(path.join(root,'logs/test/IDEA_start_'+label+'.stderr.log'),'a');
  const classpath=path.join(root,'backend/target/classes')+path.delimiter+path.join(extraction,'BOOT-INF/lib/*');
  const child=spawn(java,['-Dfile.encoding=UTF-8','-Duser.timezone=UTC','-cp',classpath,'com.running.studio.RunningStudioApplication'],{cwd:path.join(root,'backend'),env,windowsHide:true,stdio:['ignore',output,error]});closeSync(output);closeSync(error);
  try{await wait(async()=>{if(child.exitCode!==null)throw new Error('IDE-equivalent main exited '+child.exitCode+'; inspect test logs');return !!(await health());},label+' health');
    const current=await health();assert.equal(current.pid,child.pid);assert.equal(current.database,'UP');assert.equal(current.version,'0.8.0');
    const info=await(await fetch('http://127.0.0.1:8080/api/system/info')).json();assert.equal(info.data.schemaVersion,4);assert.equal(info.data.databaseEngine,'H2');
    const proxy=await(await fetch('http://localhost:5173/api/health')).json();assert.equal(proxy.data.pid,child.pid);
    results.push({check:label+' direct Application main, no credential env, H2/schema4/proxy UP',pass:true});
  }finally{const current=await health();if(current?.pid===child.pid){writeFileSync(path.join(root,'data/backend.stop'),String(child.pid));await wait(async()=>!(await health()),label+' graceful shutdown');await new Promise(resolve=>{if(child.exitCode!==null)resolve();else child.once('exit',resolve);});results.push({check:label+' graceful stop and database release',pass:true});}else if(child.exitCode===null)child.kill();}
}
try{await run('first');await run('restart');assert.deepEqual(secretFiles.map(hash),before);results.push({check:'original password/key files unchanged',pass:true});assert.equal(await health(),null);results.push({check:'8080 handed back to user IDEA; frontend remains running',pass:true});console.log(JSON.stringify({passed:results.length,results},null,2));}
catch(error){results.push({check:'IDE startup',pass:false,error:error.message});console.error(error.message);process.exitCode=1;}
finally{writeFileSync(path.join(root,'logs/test/IDEA_start.json'),JSON.stringify({checkedAt:new Date().toISOString(),results,scope:'Direct compiled main, backend working directory, no credential env injected; same formal H2. IntelliJ UI itself not automated.'},null,2));}
