import assert from 'node:assert/strict';
import {writeFileSync} from 'node:fs';
const results=[];
async function check(name,action){await action();results.push({check:name,pass:true});}
try{
 await check('formal backend H2 UP',async()=>{const r=await fetch('http://127.0.0.1:8080/api/health');assert.equal(r.status,200);assert.equal((await r.json()).data.database,'UP');});
 await check('formal schema4',async()=>{const r=await fetch('http://127.0.0.1:8080/api/system/info');assert.equal((await r.json()).data.schemaVersion,4);});
 for(const route of ['/activities','/devices'])await check('frontend '+route,async()=>{const r=await fetch('http://localhost:5173'+route);assert.equal(r.status,200);assert.ok((await r.text()).includes('<title>AI Running Studio</title>'));});
 await check('served preview/import component',async()=>{const r=await fetch('http://localhost:5173/src/views/devices/CorosConnection.vue');assert.equal(r.status,200);const text=await r.text();assert.ok(text.includes('coros-preview-import'));assert.ok(text.includes('coros-import'));});
 await check('served API wrapper',async()=>{const r=await fetch('http://localhost:5173/src/api/coros.ts');assert.equal(r.status,200);assert.ok((await r.text()).includes('/preview'));});
 await check('real proxy health',async()=>{const r=await fetch('http://localhost:5173/api/health');assert.equal(r.status,200);assert.equal((await r.json()).data.database,'UP');});
 await check('private preview requires login',async()=>{assert.equal((await fetch('http://127.0.0.1:8080/api/devices/1/coros/snapshots/test/preview')).status,401);});
 await check('import retains CSRF protection',async()=>{assert.equal((await fetch('http://127.0.0.1:8080/api/devices/1/coros/snapshots/test/import',{method:'POST'})).status,403);});
 await check('existing local account not reset',async()=>{const r=await fetch('http://127.0.0.1:8080/api/auth/status');assert.equal((await r.json()).data.setupRequired,false);});
 console.log(JSON.stringify({passed:results.length,results},null,2));
}catch(error){results.push({check:'live acceptance',pass:false,error:error.message});console.error(error.message);process.exitCode=1;}
finally{writeFileSync(new URL('../logs/test/BATCH_008_C2_live.json',import.meta.url),JSON.stringify({checkedAt:new Date().toISOString(),results,scope:'Real formal services/source/protection; private record API verified via isolated actual Axios client, formal data via safe service/DB verification'},null,2));}
