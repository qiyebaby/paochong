import { spawn, spawnSync } from 'node:child_process';
import { existsSync, mkdirSync, openSync, closeSync, readFileSync, writeFileSync, unlinkSync } from 'node:fs';
import net from 'node:net';
import path from 'node:path';
import { root, java, jar, environment, dataDirectory, version } from './runtime.mjs';

const stateFile = path.join(root, '.runtime/services.json');
const command = process.argv[2] || 'status';
const selected = process.argv[3] || 'all';
if (!['start','stop','status'].includes(command) || !['all','backend','frontend'].includes(selected)) throw new Error('Usage: node scripts/services.mjs start|stop|status [backend|frontend]');
const state = existsSync(stateFile) ? JSON.parse(readFileSync(stateFile, 'utf8')) : {};
async function health() { try { const response = await fetch('http://127.0.0.1:8080/api/health', { signal: AbortSignal.timeout(2000) }); const body = await response.json(); return response.ok && body.data?.service === 'ai-running-studio' ? body.data : null; } catch { return null; } }
async function frontend() { try { const response = await fetch('http://127.0.0.1:5173/', { signal: AbortSignal.timeout(2000) }); return response.ok && (await response.text()).includes('<title>跑虫</title>'); } catch { return false; } }
async function wait(check, label, ms=45000) { const start=Date.now(); while(Date.now()-start<ms) { if(await check()) return; await new Promise(resolve=>setTimeout(resolve,300)); } throw new Error('Timeout: '+label+'; inspect logs'); }
async function portFree(port, host='127.0.0.1') { await new Promise((resolve,reject)=>{const test=net.createServer();test.once('error',reject);test.listen(port,host,()=>test.close(resolve));}); }
function portOwner(port) {
  const result=spawnSync('netstat.exe',['-ano','-p','tcp'],{encoding:'utf8',windowsHide:true});
  if(result.status!==0) throw new Error('Cannot verify local port ownership');
  const matches=result.stdout.matchAll(new RegExp('TCP\\s+(?:127\\.0\\.0\\.1|0\\.0\\.0\\.0|\\[::\\]):'+port+'\\s+[^\\r\\n]*LISTENING\\s+(\\d+)\\s*(?:\\r?\\n|$)', 'g'));
  const owners=new Set([...matches].map(match=>Number(match[1])));
  return owners.size===1 ? [...owners][0] : null;
}
function launch(kind, executable, args, cwd, env) {
  mkdirSync(path.join(root,'logs',kind),{recursive:true});
  const batch=env.STUDIO_BATCH_ID || String(Number(version.split('.')[1])).padStart(3,'0');
  if(!/^\d{3}$/.test(batch))throw new Error('STUDIO_BATCH_ID must contain three digits');
  const out=openSync(path.join(root,'logs',kind,'BATCH_'+batch+'.stdout.log'),'a');
  const err=openSync(path.join(root,'logs',kind,'BATCH_'+batch+'.stderr.log'),'a');
  const child=spawn(executable,args,{cwd,env,detached:true,windowsHide:true,stdio:['ignore',out,err]});
  child.on('error',error=>console.error(kind+': '+error.message)); child.unref();closeSync(out);closeSync(err);
  state[kind]={pid:child.pid,startedAt:new Date().toISOString()}; writeFileSync(stateFile,JSON.stringify(state,null,2));
}
if(command==='start') {
  const env=environment();
  if(selected!=='frontend') {
    if(await health()) console.log('Backend already healthy; reused');
    else { await portFree(8080); if(!existsSync(jar)) throw new Error('Build backend package first'); const stopFile=path.join(dataDirectory,'backend.stop'); if(existsSync(stopFile)) unlinkSync(stopFile); launch('backend',java,['-Dfile.encoding=UTF-8','-Duser.timezone=UTC','-jar',jar],root,env); await wait(health,'backend health'); }
  }
  if(selected!=='backend') {
    if(await frontend()) console.log('Frontend already healthy; reused');
    else { await portFree(5173,'0.0.0.0'); const vite=path.join(root,'frontend/node_modules/vite/bin/vite.js'); if(!existsSync(vite)) throw new Error('Install frontend dependencies first'); launch('frontend',process.execPath,[vite,'--host','0.0.0.0','--port','5173','--strictPort'],path.join(root,'frontend'),env); await wait(frontend,'frontend health'); }
  }
} else if(command==='stop') {
  if(selected!=='frontend') {
    const current=await health();
    if(current) { if(current.pid!==state.backend?.pid) throw new Error('Backend process is not owned by this launcher; left running'); mkdirSync(dataDirectory,{recursive:true}); writeFileSync(path.join(dataDirectory,'backend.stop'),String(current.pid)); await wait(async()=>!(await health()),'backend graceful shutdown'); console.log('Backend stopped gracefully'); }
  }
  if(selected!=='backend' && await frontend()) { if(!state.frontend?.pid || portOwner(5173)!==state.frontend.pid) throw new Error('Frontend port is not owned by the recorded process; left running'); process.kill(state.frontend.pid); await wait(async()=>!(await frontend()),'frontend stop'); console.log('Frontend stopped'); }
}
console.log(JSON.stringify({backend:await health(),frontend:await frontend(),urls:{frontend:'http://localhost:5173',backend:'http://localhost:8080',health:'http://localhost:8080/api/health'}},null,2));
