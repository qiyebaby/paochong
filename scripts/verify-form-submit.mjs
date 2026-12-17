import assert from 'node:assert/strict';
import {createRequire} from 'node:module';
import {readFileSync,writeFileSync} from 'node:fs';
import path from 'node:path';
import {root} from './runtime.mjs';

const require=createRequire(path.join(root,'frontend/package.json'));
const {createSSRApp,defineComponent,h,reactive}=require('vue');
const {renderToString}=require('@vue/server-renderer');
const Form=require('ant-design-vue/lib/form/Form.js').default;
const FormItem=require('ant-design-vue/lib/form/FormItem.js').default;
const results=[];
async function exercise(model,field){
  const events=[];let submit;
  const Probe={...Form,setup(props,context){const render=Form.setup(props,context);return()=>{const vnode=render();function find(node){if(!node)return;if(node.type==='form')submit=node.props.onSubmit;if(Array.isArray(node.children))node.children.forEach(find);}find(vnode);return vnode;};}};
  const app=createSSRApp(defineComponent({setup(){return()=>h(Probe,{model,scrollToFirstError:false,onFinish:values=>events.push({kind:'finish',values}),onFinishFailed:()=>events.push({kind:'failed'})},{default:()=>h(FormItem,{name:field,rules:[{required:true,message:'Required'}]},{default:()=>h('input')})});}}));
  await renderToString(app);assert.equal(typeof submit,'function','actual AntD form submit handler');
  let prevented=false;submit({preventDefault(){prevented=true;},stopPropagation(){}});
  for(let i=0;i<20;i++)await new Promise(resolve=>setTimeout(resolve,10));
  assert.equal(prevented,true);return events;
}
const missing=await exercise(undefined,'password');assert.equal(missing.some(event=>event.kind==='finish'),false);results.push({check:'real AntD reproduces missing-model silent submit',pass:true});
for(const [file,field,value] of [['frontend/src/views/auth/LoginView.vue','password','isolated-fixture'],['frontend/src/views/devices/DevicesView.vue','displayName','isolated-config'],['frontend/src/views/activities/ActivityEditor.vue','activityName','isolated-activity']]){
  const source=readFileSync(path.join(root,file),'utf8');
  const opening=source.match(/<Form\s[^>]*@finish="(?:submit|save)"[^>]*>/)?.[0];assert.ok(opening?.includes(':model="form"'),file+' form model binding');
  assert.ok(source.includes('name="'+field+'"'),file+' field registration');
  const events=await exercise(reactive({[field]:value}),field);assert.equal(events.filter(event=>event.kind==='finish').length,1);assert.equal(events.find(event=>event.kind==='finish').values[field],value);results.push({check:'real AntD bound form submits '+file,pass:true});
  const invalid=await exercise(reactive({[field]:''}),field);assert.equal(invalid.some(event=>event.kind==='finish'),false);assert.equal(invalid.some(event=>event.kind==='failed'),true);results.push({check:'real AntD validation rejects empty '+field+' and reports failure',pass:true});
}
writeFileSync(path.join(root,'logs/test/BATCH_005_forms.json'),JSON.stringify({checkedAt:new Date().toISOString(),results,scope:'Actual AntD Form + FormItem SSR-rendered submit-handler/validation integration; no real browser click or production login'},null,2));
console.log(JSON.stringify(results,null,2));
