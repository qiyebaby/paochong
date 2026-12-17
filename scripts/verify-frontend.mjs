import assert from 'node:assert/strict';
import vm from 'node:vm';
import { readFileSync, writeFileSync } from 'node:fs';
import { pathToFileURL } from 'node:url';
import path from 'node:path';
import { root } from './runtime.mjs';

const vite=await import(pathToFileURL(path.join(root,'frontend/node_modules/vite/dist/node/index.js')));
const pinia=await import(pathToFileURL(path.join(root,'frontend/node_modules/pinia/dist/pinia.mjs')));
const server=await vite.createServer({root:path.join(root,'frontend'),server:{middlewareMode:true,hmr:false,watch:null}});
const results=[];const values=new Map();
const storage={getItem:key=>values.get(key)??null,setItem:(key,value)=>values.set(key,value)};
const bootstrap=readFileSync(path.join(root,'frontend/index.html'),'utf8').match(/<script>([\s\S]*?)<\/script>/)[1];
function page(){globalThis.document={documentElement:{dataset:{}}};globalThis.localStorage=storage;vm.runInNewContext(bootstrap,{document:globalThis.document,localStorage:storage});}
try{
  const {useThemeStore}=await server.ssrLoadModule('/src/stores/theme.ts');
  page();let theme=useThemeStore(pinia.createPinia());assert.equal(theme.theme,'light');results.push({check:'actual Pinia source initial light',pass:true});
  theme.toggle();assert.equal(theme.theme,'dark');assert.equal(document.documentElement.dataset.theme,'dark');results.push({check:'actual Pinia source switches dark and writes preference',pass:true});
  page();theme=useThemeStore(pinia.createPinia());assert.equal(theme.theme,'dark');results.push({check:'actual HTML bootstrap restores dark in new page context',pass:true});
  theme.toggle();page();theme=useThemeStore(pinia.createPinia());assert.equal(theme.theme,'light');results.push({check:'actual HTML bootstrap restores light in new page context',pass:true});
  globalThis.localStorage={getItem(){throw new Error('blocked');},setItem(){throw new Error('blocked');}};theme.toggle();assert.equal(theme.theme,'dark');results.push({check:'restricted storage does not prevent toggling',pass:true});
  const client=await server.ssrLoadModule('/src/api/client.ts');client.http.defaults.baseURL='http://127.0.0.1:8080/api';
  const {studioApi}=await server.ssrLoadModule('/src/api/studio.ts');
  const health=await studioApi.health();assert.equal(health.database,'UP');results.push({check:'actual Axios wrapper health against running backend',pass:true});
  const info=await studioApi.info();assert.equal(info.databaseEngine,'H2');assert.deepEqual(info.externalServices,[]);results.push({check:'actual Axios wrapper system info',pass:true});
  const overview=await studioApi.overview();assert.ok(Object.values(overview.metrics).every(value=>value===null));assert.deepEqual(overview.activities,[]);results.push({check:'actual Axios wrapper empty overview',pass:true});
  try{await client.get('/dashboard/overview?days=0');throw new Error('Expected validation error');}catch(error){assert.match(client.errorMessage(error),/参数/);results.push({check:'actual Axios wrapper renders backend validation message',pass:true});}
  const css=readFileSync(path.join(root,'frontend/src/styles/theme.css'),'utf8');
  assert.match(css,/:root\[data-theme=dark\]/);assert.match(css,/prefers-reduced-motion/);
  function luminance(hex){const v=hex.slice(1);const color=v.length===3?v.split('').map(c=>c+c).join(''):v;const rgb=[0,2,4].map(i=>parseInt(color.slice(i,i+2),16)/255).map(c=>c<=.04045?c/12.92:((c+.055)/1.055)**2.4);return rgb[0]*.2126+rgb[1]*.7152+rgb[2]*.0722;}
  const declarations=[...css.matchAll(/:root(?:\[data-theme=dark\])?\{([^}]+)\}/g)];
  const merged={light:{},dark:{}};
  for(const [selector,body] of declarations){Object.assign(merged[selector.includes('dark')?'dark':'light'],Object.fromEntries([...body.matchAll(/--([a-z-]+):(#[0-9a-f]{3,6})(?:;|$)/g)].map(([,key,value])=>[key,value])));}
  const palettes=[['light',merged.light],['dark',{...merged.light,...merged.dark}]];
  const contrast=[];
  for(const [selector,colors] of palettes){for(const [fg,bg] of [['text','bg'],['text','surface'],['muted','bg'],['muted','soft'],['blue-text','blue-soft'],['green','green-soft'],['warning','warning-soft']]){const a=luminance(colors[fg]),b=luminance(colors[bg]);const ratio=(Math.max(a,b)+.05)/(Math.min(a,b)+.05);assert.ok(ratio>=4.5);contrast.push({theme:selector,fg,bg,ratio:Number(ratio.toFixed(2))});}}
  results.push({check:'14 light/dark design color contrast checks',pass:true});
  writeFileSync(path.join(root,'logs/test/BATCH_004_theme.json'),JSON.stringify({checkedAt:new Date().toISOString(),results,contrast,scope:'Actual Pinia/HTML/Axios source checks in Node; not real-browser visual/refresh tests'},null,2));
  console.log(JSON.stringify(results,null,2));
}finally{await server.close();delete globalThis.document;delete globalThis.localStorage;}
