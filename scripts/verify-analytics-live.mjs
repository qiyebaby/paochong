import assert from 'node:assert/strict';
import {readFileSync,writeFileSync} from 'node:fs';
const results=[];
async function check(name,action){await action();results.push({check:name,pass:true});}
try{
 await check('backend H2 UP',async()=>{const r=await fetch('http://127.0.0.1:8080/api/health');assert.equal(r.status,200);assert.equal((await r.json()).data.database,'UP');});
 await check('schema4 preserved',async()=>{const r=await fetch('http://127.0.0.1:8080/api/system/info');assert.equal((await r.json()).data.schemaVersion,4);});
 for(const route of ['/analytics','/activities','/devices','/dashboard'])await check('frontend '+route,async()=>{const r=await fetch('http://localhost:5173'+route);assert.equal(r.status,200);assert.ok((await r.text()).includes('<title>AI Running Studio</title>'));});
 await check('served analytics view and chart module',async()=>{let r=await fetch('http://localhost:5173/src/views/analytics/RunningAnalyticsView.vue');assert.equal(r.status,200);assert.ok((await r.text()).includes('analyticsApi'));r=await fetch('http://localhost:5173/src/views/analytics/RunningTrendChart.vue');assert.equal(r.status,200);assert.ok((await r.text()).includes('buildTrendOption'));});
 await check('frontend proxy',async()=>{const r=await fetch('http://localhost:5173/api/health');assert.equal(r.status,200);assert.equal((await r.json()).data.database,'UP');});
 await check('private analytics requires login',async()=>{assert.equal((await fetch('http://localhost:5173/api/analytics/running-overview')).status,401);});
 await check('ECharts dependency version',()=>{assert.equal(JSON.parse(readFileSync(new URL('../frontend/package.json',import.meta.url),'utf8')).dependencies.echarts,'5.6.0');});
 await check('real COROS metrics verified independently',()=>{const data=JSON.parse(readFileSync(new URL('../.runtime/analytics-real-overview.json',import.meta.url),'utf8'));assert.equal(data.metrics.runCount,4);assert.equal(Number(data.metrics.distanceM),31960);assert.equal(data.metrics.durationS,11171);assert.equal(Number(data.metrics.averagePaceSeconds),349.531);assert.equal(Number(data.metrics.averageHeartRate),142.8);});
 console.log(JSON.stringify({passed:results.length,results},null,2));
}catch(error){results.push({check:'live checks',pass:false,error:error.message});console.error(error.message);process.exitCode=1;}
finally{writeFileSync(new URL('../logs/test/BATCH_007_live.json',import.meta.url),JSON.stringify({checkedAt:new Date().toISOString(),results,scope:'Formal HTTP/modules/protection and independently verified real H2 metrics; not browser screenshots'},null,2));}
