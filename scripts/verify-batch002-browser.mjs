import { spawn } from 'node:child_process';
import { mkdirSync, writeFileSync } from 'node:fs';
import path from 'node:path';
import assert from 'node:assert/strict';
import { root } from './runtime.mjs';

const run=process.argv[2] || 'chrome';
if(!['chrome','edge','software'].includes(run)) throw new Error('Invalid browser variant');
const executable=run==='edge'?'C:/Program Files (x86)/Microsoft/Edge/Application/msedge.exe':'C:/Program Files/Google/Chrome/Application/chrome.exe';
const profile=path.join(root,'.runtime/browser-002-'+run+'-'+Date.now());mkdirSync(profile,{recursive:true});
const flags=['--headless','--disable-gpu','--in-process-gpu','--disable-gpu-compositing','--no-first-run','--no-default-browser-check','--remote-debugging-port=0','--remote-debugging-address=127.0.0.1','--user-data-dir='+profile];
flags.push(run==='software'?'--use-gl=disabled':'--use-angle=swiftshader');
flags.push('http://localhost:5173/dashboard');
const browser=spawn(executable,flags,{windowsHide:true,stdio:['ignore','pipe','pipe']});let stderr='';let processError;
browser.stderr.on('data',data=>stderr+=data.toString());browser.on('error',error=>processError=error.message);
const results=[],errors=[],network=[];let ws;
const pause=ms=>new Promise(resolve=>setTimeout(resolve,ms));
async function until(check,label,timeout=30000){const start=Date.now();while(Date.now()-start<timeout){const value=await check();if(value)return value;await pause(200);}throw new Error('Timeout '+label);}
try{
  const endpoint=await until(()=>{if(processError||browser.exitCode!==null)throw new Error(processError||'Browser exit '+browser.exitCode);return stderr.match(/DevTools listening on (ws:\/\/[^\s]+)/)?.[1];},'browser startup',10000);
  const address='http://'+new URL(endpoint).host;
  const target=await until(async()=>{const list=await(await fetch(address+'/json/list')).json();return list.find(item=>item.type==='page'&&item.url.includes('5173'));},'page target',10000);
  ws=new WebSocket(target.webSocketDebuggerUrl);await new Promise((resolve,reject)=>{ws.addEventListener('open',resolve,{once:true});ws.addEventListener('error',reject,{once:true});});
  let next=0;const pending=new Map();
  ws.addEventListener('message',event=>{const message=JSON.parse(event.data);if(pending.has(message.id)){const item=pending.get(message.id);pending.delete(message.id);clearTimeout(item.timer);message.error?item.reject(new Error(JSON.stringify(message.error))):item.resolve(message.result);}
    if(message.method==='Runtime.exceptionThrown')errors.push(message.params.exceptionDetails);
    if(message.method==='Log.entryAdded'&&message.params.entry.level==='error')errors.push(message.params.entry);
    if(message.method==='Network.responseReceived')network.push({url:message.params.response.url,status:message.params.response.status});});
  const call=(method,params={})=>new Promise((resolve,reject)=>{const id=++next;pending.set(id,{resolve,reject,timer:setTimeout(()=>{pending.delete(id);reject(new Error('CDP timeout '+method));},30000)});ws.send(JSON.stringify({id,method,params}));});
  for(const method of ['Page.enable','Runtime.enable','Log.enable','Network.enable'])await call(method);
  const evaluate=async expression=>{const response=await call('Runtime.evaluate',{expression,returnByValue:true,awaitPromise:true});if(response.exceptionDetails)throw new Error(JSON.stringify(response.exceptionDetails));return response.result.value;};
  const ready=()=>until(()=>evaluate("document.querySelector('#backend-status')?.textContent === '后端已连接'"),'Vue and API ready');
  await call('Page.reload',{ignoreCache:true});await ready();
  await evaluate("localStorage.removeItem('ai-running-studio-preview-theme')");await call('Page.reload',{ignoreCache:true});await ready();
  async function screenshot(name,width=1440,height=1100){await call('Emulation.setDeviceMetricsOverride',{width,height,deviceScaleFactor:1,mobile:width<600});await pause(300);const state=await evaluate("({theme:document.documentElement.dataset.theme,body:getComputedStyle(document.body).backgroundColor,sidebar:getComputedStyle(document.querySelector('.sidebar')).backgroundColor,card:getComputedStyle(document.querySelector('.metric-card')).backgroundColor,overflow:document.documentElement.scrollWidth>innerWidth,metrics:[...document.querySelectorAll('.metric-number')].map(item=>item.textContent.trim())})");assert.equal(state.overflow,false);assert.ok(state.metrics.every(value=>value.includes('—')));const image=await call('Page.captureScreenshot',{format:'png',captureBeyondViewport:true});writeFileSync(path.join(root,'logs/test/BATCH_002_'+name+'.png'),Buffer.from(image.data,'base64'));results.push({check:name,pass:true,...state});return state;}
  const light=await screenshot('light');assert.equal(light.theme,'light');
  await evaluate("document.querySelector('#theme-toggle').click()");const dark=await screenshot('dark');assert.equal(dark.theme,'dark');for(const key of ['body','sidebar','card'])assert.notEqual(light[key],dark[key]);
  await call('Page.reload',{ignoreCache:true});await ready();assert.equal(await evaluate('document.documentElement.dataset.theme'),'dark');results.push({check:'dark persists on real browser reload',pass:true});
  await evaluate("document.querySelector('#theme-toggle').click()");await call('Page.reload',{ignoreCache:true});await ready();assert.equal(await evaluate('document.documentElement.dataset.theme'),'light');results.push({check:'light persists on real browser reload',pass:true});
  await screenshot('light_1920',1920,1200);await screenshot('light_mobile',390,844);
  await evaluate("document.querySelector('#theme-toggle').click()");await screenshot('dark_mobile',390,844);
  await evaluate("document.querySelector('#refresh-dashboard').click()");await ready();
  for(const url of ['/api/health','/api/system/info','/api/dashboard/overview'])assert.ok(network.some(item=>item.url.endsWith(url)&&item.status===200),'Browser API '+url);
  assert.equal(errors.length,0,'Browser errors');results.push({check:'real API network and no console exceptions',pass:true});
  console.log(JSON.stringify(results,null,2));
}catch(error){results.push({check:'browser verification',pass:false,error:error.message});console.error(error.message);process.exitCode=1;}
finally{writeFileSync(path.join(root,'logs/test/BATCH_002_browser_'+run+'.json'),JSON.stringify({checkedAt:new Date().toISOString(),executable,results,errors,network},null,2));writeFileSync(path.join(root,'logs/test/BATCH_002_browser_'+run+'.stderr.log'),stderr);ws?.close();if(browser.exitCode===null)browser.kill();}
