<script setup lang="ts">
import {computed,onActivated,onMounted,reactive,ref, watch} from 'vue';
import {Alert,AutoComplete,Button,Input,InputNumber,message as toast,Select,Spin,Switch} from 'ant-design-vue';
import {imageGenApi,type ImageGenSettings} from '../../api/imagegen';
import {aiRaceApi,type AiModelFormat,type AiModelSettings} from '../../api/aiRace';
import {useRoute} from 'vue-router';
import {settingsApi,type MapSettings,type MapVerification,type MapDisplay,type MapDisplayMode,type RouteDownloads} from '../../api/settings';
import {mapDisplayOptions} from '../activities/map/display';
import {errorMessage} from '../../api/client';
import {useAuthStore} from '../../stores/auth';
import StudioIcon from '../../components/StudioIcon.vue';

const auth=useAuthStore();const saved=ref<MapSettings>();const loading=ref(false);const saving=ref(false);const checking=ref(false);const error=ref('');const message=ref('');const verification=ref<MapVerification>();
const form=reactive({enabled:false,apiKey:'',securityCode:''});
const canWrite=computed(()=>auth.can('settings:write'));const dirty=computed(()=>form.enabled!==saved.value?.enabled||!!form.apiKey||!!form.securityCode);
const displaySaved=ref<MapDisplay>();const displayLoading=ref(false);const displaySaving=ref(false);const displayError=ref('');const displayMessage=ref('');const selectedMode=ref<MapDisplayMode>('SIMPLE');
const displayDirty=computed(()=>selectedMode.value!==displaySaved.value?.mode||selectedDetailMode.value!==detailSaved.value?.mode);
const detailSaved=ref<MapDisplay>();const selectedDetailMode=ref<MapDisplayMode>('STANDARD');const detailDirty=computed(()=>selectedDetailMode.value!==detailSaved.value?.mode);const detailModeDescription=computed(()=>mapDisplayOptions.find(item=>item.value===selectedDetailMode.value)?.description??'');
const modeDescription=computed(()=>mapDisplayOptions.find(item=>item.value===selectedMode.value)?.description??'');
const downloadsSaved=ref<RouteDownloads>();const downloadsLoading=ref(false);const downloadsSaving=ref(false);const downloadsError=ref('');const downloadsMessage=ref('');
const route=useRoute();const activeTab=ref<'basic'|'map'|'sync'|'ai'|'ai-model'|'security'>(route.query.tab==='ai-model'?'ai-model':'map');const guideOpen=ref(false);const syncGuideOpen=ref(false);
const downloadsForm=reactive({autoEnabled:true,dailyLimit:20 as number|undefined});const downloadsDirty=computed(()=>downloadsForm.autoEnabled!==downloadsSaved.value?.autoEnabled||downloadsForm.dailyLimit!==downloadsSaved.value?.dailyLimit);
function accept(value:MapSettings){saved.value=value;form.enabled=value.enabled;form.apiKey='';form.securityCode='';}
async function load(){if(loading.value)return;loading.value=true;error.value='';try{accept(await settingsApi.maps());}catch(cause){error.value=errorMessage(cause);}finally{loading.value=false;}}
async function save(){
 if(!saved.value||saving.value)return;error.value='';message.value='';verification.value=undefined;
 for(const [label,value] of [['Web Key',form.apiKey],['安全密钥',form.securityCode]])if(value.trim()&&!/^[a-f\d]{32}$/i.test(value.trim())){error.value=label+'须为32位高德凭证';return;}
 saving.value=true;try{accept(await settingsApi.saveMaps({...form,apiKey:form.apiKey.trim(),securityCode:form.securityCode.trim(),revision:saved.value.revision}));message.value='配置已保存。刷新运动记录页面即可读取新配置，无需重启后端。';}catch(cause){error.value=errorMessage(cause);}finally{saving.value=false;}
}
async function check(){checking.value=true;error.value='';try{verification.value=await settingsApi.verifyMaps();}catch(cause){error.value=errorMessage(cause);}finally{checking.value=false;}}
async function loadDisplay(){if(displayLoading.value)return;displayLoading.value=true;displayError.value='';try{const [value,detail]=await Promise.all([settingsApi.display(),settingsApi.detailDisplay()]);displaySaved.value=value;selectedMode.value=value.mode;detailSaved.value=detail;selectedDetailMode.value=detail.mode;}catch(cause){displayError.value=errorMessage(cause);}finally{displayLoading.value=false;}}
async function saveDisplay(){if(!displaySaved.value||displaySaving.value)return;displaySaving.value=true;displayError.value='';displayMessage.value='';try{if(selectedMode.value!==displaySaved.value.mode){const value=await settingsApi.saveDisplay(selectedMode.value,displaySaved.value.revision);displaySaved.value=value;selectedMode.value=value.mode;}if(detailSaved.value&&selectedDetailMode.value!==detailSaved.value.mode){const detail=await settingsApi.saveDetailDisplay(selectedDetailMode.value,detailSaved.value.revision);detailSaved.value=detail;selectedDetailMode.value=detail.mode;}displayMessage.value='显示配置已保存，刷新运动记录页面即可应用。';}catch(cause){displayError.value=errorMessage(cause);}finally{displaySaving.value=false;}}
async function loadDownloads(){if(downloadsLoading.value)return;downloadsLoading.value=true;downloadsError.value='';try{const value=await settingsApi.downloads();downloadsSaved.value=value;downloadsForm.autoEnabled=value.autoEnabled;downloadsForm.dailyLimit=value.dailyLimit;}catch(cause){downloadsError.value=errorMessage(cause);}finally{downloadsLoading.value=false;}}
async function saveDownloads(){if(!downloadsSaved.value||downloadsSaving.value)return;const limit=downloadsForm.dailyLimit;if(limit==null||!Number.isInteger(limit)||limit<1||limit>50){downloadsError.value='每日自动获取上限须为1–50的整数';return;}downloadsSaving.value=true;downloadsError.value='';downloadsMessage.value='';try{const value=await settingsApi.saveDownloads(downloadsForm.autoEnabled,limit,downloadsSaved.value.revision);downloadsSaved.value=value;downloadsForm.autoEnabled=value.autoEnabled;downloadsForm.dailyLimit=value.dailyLimit;downloadsMessage.value='配置已保存。新请求按此设置执行，今日已用次数保留；刷新运动记录标签可重新检查额度。';}catch(cause){downloadsError.value=errorMessage(cause);}finally{downloadsSaving.value=false;}}
const publicOrigin=ref('');const publicOriginSaved=ref('');const publicOriginMsg=ref('');const publicOriginSaving=ref(false);
async function loadPublicOrigin(){try{const v=await settingsApi.publicOrigin();publicOrigin.value=v.publicOrigin;publicOriginSaved.value=v.publicOrigin;}catch{/* 旧后端无此接口 */}}
async function savePublicOrigin(){if(publicOriginSaving.value)return;publicOriginSaving.value=true;publicOriginMsg.value='';try{const v=await settingsApi.savePublicOrigin(publicOrigin.value.trim());publicOrigin.value=v.publicOrigin;publicOriginSaved.value=v.publicOrigin;publicOriginMsg.value=v.publicOrigin?'已保存，华为书签将回传到 '+v.publicOrigin:'已清空，华为书签回传地址自动识别';}catch(cause){toast.error(errorMessage(cause));}finally{publicOriginSaving.value=false;}}

// ---- AI 生图（通用配置，赛事配图等功能共用） ----
const aiSaved=ref<ImageGenSettings>();const aiLoading=ref(false);const aiSaving=ref(false);
const aiForm=reactive({baseUrl:'https://image.mlgb7.com',apiKey:'',model:'image-2.6',size:'1536x1024',quality:'auto' as ImageGenSettings['quality']});
const aiQualityOptions=[{value:'auto',label:'auto（自动，推荐）'},{value:'low',label:'low（快）'},{value:'medium',label:'medium'},{value:'high',label:'high（精细，较慢）'}];
const aiDirty=computed(()=>!!aiSaved.value&&(aiForm.baseUrl!==aiSaved.value.baseUrl||!!aiForm.apiKey||aiForm.model!==aiSaved.value.model||aiForm.size!==aiSaved.value.size||aiForm.quality!==aiSaved.value.quality));
function acceptAi(value:ImageGenSettings){aiSaved.value=value;aiForm.baseUrl=value.baseUrl;aiForm.apiKey='';aiForm.model=value.model;aiForm.size=value.size;aiForm.quality=value.quality;}
async function loadAi(){if(aiLoading.value)return;aiLoading.value=true;try{acceptAi(await imageGenApi.settings());}catch(cause){toast.error(errorMessage(cause));}finally{aiLoading.value=false;}}
async function saveAi(){if(!aiSaved.value||aiSaving.value)return;aiSaving.value=true;try{acceptAi(await imageGenApi.saveSettings({baseUrl:aiForm.baseUrl.trim(),apiKey:aiForm.apiKey.trim(),model:aiForm.model.trim(),size:aiForm.size.trim(),quality:aiForm.quality,revision:aiSaved.value.revision}));toast.success('AI 生图配置已保存');}catch(cause){toast.error(errorMessage(cause));}finally{aiSaving.value=false;}}
async function clearAiKey(){if(!aiSaved.value||aiSaving.value)return;aiSaving.value=true;try{acceptAi(await imageGenApi.saveSettings({baseUrl:aiForm.baseUrl.trim(),apiKey:'',clearKey:true,model:aiForm.model.trim(),size:aiForm.size.trim(),quality:aiForm.quality,revision:aiSaved.value.revision}));toast.success('AI 生图 Key 已清除');}catch(cause){toast.error(errorMessage(cause));}finally{aiSaving.value=false;}}

// ---- AI 模型（AI 赛事助手等功能共用，Key 加密保存不回显） ----
const modelSaved=ref<AiModelSettings>();const modelLoading=ref(false);const modelSaving=ref(false);const modelTesting=ref(false);const modelPulling=ref(false);const pulledModels=ref<string[]>([]);const modelTestResult=ref<import('../../api/aiRace').AiModelTestResult>();
const modelForm=reactive({format:'RESPONSES' as AiModelFormat,baseUrl:'',apiKey:'',model:'',timeoutSeconds:900 as number|undefined,maxRetries:2 as number|undefined,temperature:undefined as number|undefined,userAgent:''});
const modelFormatOptions=[{value:'RESPONSES',label:'OpenAI Responses 接口（推荐）'},{value:'OPENAI',label:'OpenAI 兼容接口'},{value:'ANTHROPIC',label:'Anthropic 接口'}];
const modelDirty=computed(()=>!!modelSaved.value&&(modelForm.format!==modelSaved.value.format||modelForm.baseUrl!==modelSaved.value.baseUrl||!!modelForm.apiKey||modelForm.model!==modelSaved.value.model||modelForm.timeoutSeconds!==modelSaved.value.timeoutSeconds||modelForm.maxRetries!==modelSaved.value.maxRetries||(modelForm.temperature??null)!==modelSaved.value.temperature||modelForm.userAgent!==modelSaved.value.userAgent));
const pulledModelOptions=computed(()=>pulledModels.value.map(id=>({value:id,label:id+(id===modelSaved.value?.model?'（当前默认）':'')})));
async function pullModels(){if(modelPulling.value)return;if(modelDirty.value){toast.warning('有未保存的修改，请先保存配置再拉取模型（拉取用已保存的地址与 Key）');return;}modelPulling.value=true;try{const result=await aiRaceApi.modelList();pulledModels.value=result.models;toast.success('已拉取 '+result.models.length+' 个模型，点模型名下拉选择，或继续手动填写');}catch(cause){toast.error(errorMessage(cause),6);}finally{modelPulling.value=false;}}
function acceptModel(value:AiModelSettings){modelSaved.value=value;modelForm.format=value.format;modelForm.baseUrl=value.baseUrl;modelForm.apiKey='';modelForm.model=value.model;modelForm.timeoutSeconds=value.timeoutSeconds;modelForm.maxRetries=value.maxRetries;modelForm.temperature=value.temperature??undefined;modelForm.userAgent=value.userAgent??'';}
async function loadModel(){if(modelLoading.value)return;modelLoading.value=true;try{acceptModel(await aiRaceApi.modelSettings());}catch(cause){toast.error(errorMessage(cause));}finally{modelLoading.value=false;}}
function modelPayload(clearKey=false){return{format:modelForm.format,baseUrl:modelForm.baseUrl.trim(),apiKey:clearKey?'':modelForm.apiKey.trim(),clearKey,model:modelForm.model.trim(),timeoutSeconds:modelForm.timeoutSeconds??900,maxRetries:modelForm.maxRetries??2,temperature:modelForm.temperature??null,userAgent:modelForm.userAgent.trim(),revision:modelSaved.value!.revision};}
async function saveModel(){if(!modelSaved.value||modelSaving.value)return;if(!modelForm.baseUrl.trim()){toast.warning('请填写 API 地址');return;}if(!modelForm.model.trim()){toast.warning('请填写模型名');return;}if(modelForm.timeoutSeconds==null||modelForm.timeoutSeconds<5||modelForm.timeoutSeconds>900){toast.warning('超时须为 5–900 秒');return;}if(modelForm.maxRetries==null||modelForm.maxRetries<0||modelForm.maxRetries>10){toast.warning('重试次数须为 0–10');return;}if(modelForm.temperature!=null&&(modelForm.temperature<0||modelForm.temperature>2)){toast.warning('温度须为 0–2，或留空不传');return;}modelSaving.value=true;try{acceptModel(await aiRaceApi.saveModelSettings(modelPayload()));toast.success('AI 模型配置已保存');}catch(cause){toast.error(errorMessage(cause));}finally{modelSaving.value=false;}}
async function testModel(){if(modelTesting.value)return;if(modelDirty.value){toast.warning('有未保存的修改，请先保存配置再测试连接');return;}modelTesting.value=true;modelTestResult.value=undefined;try{modelTestResult.value=await aiRaceApi.testModel();if(modelTestResult.value.ok)toast.success('AI 模型连接成功');else toast.error('AI 模型连接失败，原因见下方',6);}catch(cause){toast.error(errorMessage(cause),6);}finally{modelTesting.value=false;}}
async function clearModelKey(){if(!modelSaved.value||modelSaving.value)return;modelSaving.value=true;try{acceptModel(await aiRaceApi.saveModelSettings(modelPayload(true)));toast.success('AI 模型 Key 已清除');}catch(cause){toast.error(errorMessage(cause));}finally{modelSaving.value=false;}}
onMounted(()=>{void loadModel();void loadAi();void load();void loadDisplay();void loadDownloads();void loadPublicOrigin();});onActivated(()=>{if(modelSaved.value&&!modelDirty.value)void loadModel();if(aiSaved.value&&!aiDirty.value)void loadAi();if(saved.value&&!dirty.value)void load();if(displaySaved.value&&!displayDirty.value)void loadDisplay();if(downloadsSaved.value&&!downloadsDirty.value)void loadDownloads();});
watch(()=>route.query.tab,v=>{if(v==='ai-model')activeTab.value='ai-model';});
watch(message,v=>{if(v){toast.success(v);message.value='';}});
watch(displayMessage,v=>{if(v){toast.success(v);displayMessage.value='';}});
watch(downloadsMessage,v=>{if(v){toast.success(v);downloadsMessage.value='';}});
watch(publicOriginMsg,v=>{if(v){toast.success(v);publicOriginMsg.value='';}});
</script>

<template>
 <div class="settings-page">
  <div class="admin-heading"><div><h1>系统配置</h1><p>统一管理平台服务配置，修改后由系统直接读取。</p></div><span class="tag neutral">{{canWrite?'可维护配置':'只读权限'}}</span></div>
  <div class="panel settings-layout">
   <aside class="settings-nav">
    <button class="settings-tab" :class="{on:activeTab==='basic'}" @click="activeTab='basic'"><span class="tab-title">基础配置</span><small>公开访问地址等</small></button>
    <button class="settings-tab" :class="{on:activeTab==='map'}" @click="activeTab='map'"><span class="tab-title">地图配置</span><small>高德授权与底图显示</small></button>
    <button class="settings-tab" :class="{on:activeTab==='sync'}" @click="activeTab='sync'"><span class="tab-title">轨迹与同步</span><small>自动获取额度与频率</small></button>
    <button class="settings-tab" :class="{on:activeTab==='ai'}" @click="activeTab='ai'"><span class="tab-title">AI 生图</span><small>通用生图接口与模型</small></button>
    <button class="settings-tab" :class="{on:activeTab==='ai-model'}" @click="activeTab='ai-model'"><span class="tab-title">AI 模型</span><small>赛事助手等 AI 功能共用</small></button>
    <button class="settings-tab" :class="{on:activeTab==='security'}" @click="activeTab='security'"><span class="tab-title">安全与凭证<em>规划中</em></span><small>密钥状态与会话策略</small></button>
   </aside>
   <div class="settings-content">
    <section v-if="activeTab==='security'" class="panel settings-card settings-placeholder">
     <h2>安全与凭证</h2><p>密钥状态、会话策略等安全配置规划中，后续统一在此维护。</p>
    </section>
    <section v-if="activeTab==='basic'" class="panel settings-card">
     <div class="settings-card-heading"><div><h2>公开访问地址（可选）</h2><p>默认留空自动识别：本地 localhost/127.0.0.1/局域网 IP 访问时，华为训练营书签自动回传本机；部署 https 域名后自动用该域名。只有反向代理后访问地址与对外地址不一致时才需要填，如 https://run.example.com。</p></div></div>
     
     <form @submit.prevent="savePublicOrigin">
      <div class="settings-row"><div><strong>公开访问地址</strong><p>留空 = 自动识别（推荐）</p></div><Input class="settings-input" v-model:value="publicOrigin" :disabled="!canWrite||publicOriginSaving" placeholder="留空自动识别，或填 https://你的域名"/></div>
      <div class="settings-savebar"><small>{{publicOrigin!==publicOriginSaved?'有未保存的修改':'所有修改已保存'}}</small><div><Button v-if="canWrite" type="primary" html-type="submit" :loading="publicOriginSaving" :disabled="publicOrigin===publicOriginSaved">保存配置</Button></div></div>
     </form>
    </section>

    <section v-if="activeTab==='ai'" class="panel settings-card"><Spin :spinning="aiLoading">
     <div class="settings-card-heading"><div><h2>AI 生图</h2><p>通用生图服务（OpenAI 兼容接口），赛事配图等功能共用。Key 加密保存、不回显。{{aiSaved?.updatedAt?'最后更新 '+new Date(aiSaved.updatedAt).toLocaleString('zh-CN'):''}}</p></div><span class="tag" :class="aiSaved?.configured?'success':'neutral'">{{aiSaved?.configured?'Key 已配置':'Key 未配置'}}</span></div>
     <form @submit.prevent="saveAi">
      <div class="settings-row"><div><strong>接口 URL</strong><p>服务商地址，填域名即可（不要带 /v1）</p></div><Input class="settings-input" v-model:value="aiForm.baseUrl" :disabled="!canWrite||aiSaving" placeholder="https://image.mlgb7.com"/></div>
      <div class="settings-row"><div><strong>Key</strong><p>{{aiSaved?.configured?'已配置，留空保留；填写新 Key 则替换':'填写服务商提供的 Key 后才能生图'}}</p></div><Input.Password class="settings-input" v-model:value="aiForm.apiKey" :disabled="!canWrite||aiSaving" autocomplete="new-password" :placeholder="aiSaved?.configured?'已配置，留空保留':'填写生图 Key'"/></div>
      <div class="settings-row"><div><strong>模型</strong><p>服务商模型名</p></div><Input class="settings-input" v-model:value="aiForm.model" :disabled="!canWrite||aiSaving" placeholder="image-2.6"/></div>
      <div class="settings-row"><div><strong>尺寸</strong><p>宽x高，赛事横图推荐 1536x1024</p></div><Input class="settings-input" v-model:value="aiForm.size" :disabled="!canWrite||aiSaving" placeholder="1536x1024"/></div>
      <div class="settings-row"><div><strong>质量</strong><p>auto 不传质量参数，由服务商决定</p></div><Select class="settings-input" v-model:value="aiForm.quality" aria-label="AI 生图质量" :options="aiQualityOptions" :disabled="!canWrite||aiSaving"/></div>
      <div class="settings-savebar"><small>{{aiDirty?'有未保存的修改':'所有修改已保存'}}</small><div><Button :disabled="aiLoading||aiSaving" @click="loadAi">重新加载</Button><Button v-if="canWrite&&aiSaved?.configured" danger :loading="aiSaving" @click="clearAiKey">清除 Key</Button><Button v-if="canWrite" type="primary" html-type="submit" :loading="aiSaving" :disabled="!aiSaved||aiLoading||!aiDirty">保存配置</Button></div></div>
     </form>
    </Spin></section>
    <section v-if="activeTab==='ai-model'" class="panel settings-card"><Spin :spinning="modelLoading">
     <div class="settings-card-heading"><div><h2>AI 模型</h2><p>AI 赛事助手等功能共用的大模型接口。Key 加密保存、不回显；保存后立即生效，无需重启后端。{{modelSaved?.updatedAt?'最后更新 '+new Date(modelSaved.updatedAt).toLocaleString('zh-CN'):''}}</p></div><span class="tag" :class="modelSaved?.configured?'success':'neutral'">{{modelSaved?.configured?'Key 已配置':'Key 未配置'}}</span></div>
     <form @submit.prevent="saveModel">
      <div class="settings-row"><div><strong>接口形式</strong><p>按服务商提供的协议选择，换服务商时改这里与地址、模型名即可</p></div><Select class="settings-input" v-model:value="modelForm.format" aria-label="AI 模型接口形式" :options="modelFormatOptions" :disabled="!canWrite||modelSaving"/></div>
      <div class="settings-row"><div><strong>API 地址</strong><p>{{modelForm.format==='ANTHROPIC'?'Anthropic 接口地址，如 https://api.anthropic.com':'中转站地址原样填写：根地址或带 /v1 均可，如 https://relay.example.com 或 https://relay.example.com/v1；https 更安全，中转站只给 http 也可填'}}</p></div><Input class="settings-input" v-model:value="modelForm.baseUrl" :disabled="!canWrite||modelSaving" :placeholder="modelForm.format==='ANTHROPIC'?'https://api.anthropic.com':'https://api.openai.com/v1'"/></div>
      <div class="settings-row"><div><strong>Key</strong><p>{{modelSaved?.configured?'已配置，留空保留；填写新 Key 则替换':'填写服务商提供的 Key 后 AI 功能才能使用'}}</p></div><Input.Password class="settings-input" v-model:value="modelForm.apiKey" :disabled="!canWrite||modelSaving" autocomplete="new-password" :placeholder="modelSaved?.configured?'已配置，留空保留':'填写模型 Key'"/></div>
      <div class="settings-row"><div><strong>默认模型</strong><p>服务商模型名，如 gpt-4o、claude-sonnet-4-5；可手动填写，或先保存地址与 Key 后点「拉取模型」下拉选择。AI 助手聊天窗口可临时切换，不改这里的默认</p></div><div class="model-picker"><AutoComplete class="model-picker-input" :dropdown-match-select-width="false" popup-class-name="model-dropdown" v-model:value="modelForm.model" :options="pulledModelOptions" :disabled="!canWrite||modelSaving" placeholder="填写或选择模型名" :filter-option="(input:string,option:any)=>String(option?.value??'').toLowerCase().includes(input.toLowerCase())"/><Button :loading="modelPulling" :disabled="!canWrite||modelSaving||modelLoading" @click="pullModels">拉取模型</Button></div></div>
      <div class="settings-row"><div><strong>超时（秒）</strong><p>单次模型调用最长等待，中转站较慢，默认 900 秒一直等待</p></div><div class="downloads-limit"><InputNumber v-model:value="modelForm.timeoutSeconds" aria-label="AI 模型超时秒数" :min="5" :max="900" :precision="0" :disabled="!canWrite||modelSaving"/><span>秒</span></div></div>
      <div class="settings-row"><div><strong>失败重试</strong><p>调用失败时自动重试次数，0 表示不重试</p></div><div class="downloads-limit"><InputNumber v-model:value="modelForm.maxRetries" aria-label="AI 模型失败重试次数" :min="0" :max="10" :precision="0" :disabled="!canWrite||modelSaving"/><span>次</span></div></div>
      <div class="settings-row"><div><strong>温度（可选）</strong><p>留空不传（推荐，部分模型不支持该参数、传了会报错）；填 0–2 越低越稳定</p></div><div class="downloads-limit"><InputNumber v-model:value="modelForm.temperature" aria-label="AI 模型温度" :min="0" :max="2" :step="0.1" placeholder="留空不传" :disabled="!canWrite||modelSaving"/></div></div>
      <div class="settings-row"><div><strong>User-Agent</strong><p>中转站常按 UA 放行，默认已填实测可用值；连不上时可按服务商要求改，留空恢复默认</p></div><Input class="settings-input" v-model:value="modelForm.userAgent" :disabled="!canWrite||modelSaving" :maxlength="300" placeholder="codex-tui/0.140.0"/></div>
      <Alert v-if="modelTestResult" :type="modelTestResult.ok?'success':'error'" show-icon class="settings-verification" :message="(modelTestResult.ok?'连接成功':'连接失败')+' · '+(modelTestResult.status?'HTTP '+modelTestResult.status+' · ':'')+modelTestResult.elapsedMs+'ms'" :description="modelTestResult.message+(modelTestResult.endpoint?'（请求地址 '+modelTestResult.endpoint+'，模型 '+modelTestResult.model+'）':'')"/>
      <div class="settings-savebar"><small>{{modelDirty?'有未保存的修改':'所有修改已保存'}}</small><div><Button :disabled="modelLoading||modelSaving" @click="loadModel">重新加载</Button><Button v-if="canWrite" :loading="modelTesting" :disabled="modelSaving||modelLoading" @click="testModel">测试连接</Button><Button v-if="canWrite&&modelSaved?.configured" danger :loading="modelSaving" @click="clearModelKey">清除 Key</Button><Button v-if="canWrite" type="primary" html-type="submit" :loading="modelSaving" :disabled="!modelSaved||modelLoading||!modelDirty">保存配置</Button></div></div>
     </form>
    </Spin></section>
    <template v-if="activeTab==='map'">
    <Alert v-if="error" type="error" show-icon :message="error" class="page-alert"/>
    <section class="panel settings-card"><Spin :spinning="loading">
     <div class="settings-card-heading"><div><h2>高德地图授权</h2><p>为运动记录展示真实轨迹与地图底图。{{saved?.updatedAt?'最后更新 '+new Date(saved.updatedAt).toLocaleString('zh-CN'):''}}</p></div><span class="tag" :class="saved?.enabled&&saved?.configured?'success':'neutral'">{{saved?.enabled&&saved?.configured?'已启用':saved?.configured?'已配置 · 未启用':'待配置'}}</span></div>
     <form @submit.prevent="save">
      <div class="settings-row"><div><strong>启用高德地图</strong><p>关闭后保留授权配置和已有运动轨迹</p></div><Switch v-model:checked="form.enabled" :disabled="!canWrite||loading||saving"/></div>
      <div class="settings-row"><div><strong>Web Key</strong><p>Web 端（JS API），留空保留已配置的 Key；Android SDK Key 不适用</p></div><Input class="settings-input" v-model:value="form.apiKey" :disabled="!canWrite||saving" :maxlength="64" autocomplete="off" :placeholder="saved?.keyMasked?'已配置 '+saved.keyMasked+'，留空保留':'填写高德 Web端（JS API）Key'"/></div>
      <div class="settings-row"><div><strong>安全密钥</strong><p>securityJsCode，加密保存、只在后端代理中使用，留空保留</p></div><Input.Password class="settings-input" v-model:value="form.securityCode" :disabled="!canWrite||saving" :maxlength="64" autocomplete="new-password" :placeholder="saved?.securityConfigured?'已配置，留空保留':'填写该 Web Key 对应的安全密钥'"/></div>
      <button type="button" class="settings-guide-toggle" @click="guideOpen=!guideOpen">{{guideOpen?'▾':'▸'}} 高德控制台配置指南（域名白名单等）</button>
      <div v-if="guideOpen" class="settings-guide"><p>在“应用管理 → 我的应用”中维护 Web端（JS API）Key 及安全密钥。使用域名白名单时，请允许本系统访问域名，例如 localhost、127.0.0.1。</p><a href="https://console.amap.com/" target="_blank" rel="noopener noreferrer">打开高德控制台 ↗</a></div>
      <Alert v-if="verification" :type="verification.authorized?'success':verification.reachable?'info':'warning'" show-icon :message="verification.message" class="settings-verification"/>
      <div class="settings-savebar"><small>{{dirty?'有未保存的修改':'所有修改已保存'}}</small><div><Button :disabled="saving||loading" @click="load">重新加载</Button><Button v-if="canWrite" :loading="checking" :disabled="!saved?.configured||!saved?.enabled||dirty||saving" @click="check">检查连接</Button><Button v-if="canWrite" type="primary" html-type="submit" :loading="saving" :disabled="!saved||loading||!dirty">保存配置</Button></div></div>
     </form>
    </Spin></section>
    <section class="panel settings-card"><Spin :spinning="displayLoading">
     <div class="settings-card-heading"><div><h2>地图显示方式</h2><p>列表小地图与详情大地图可分别配置，原始轨迹始终保留。{{displaySaved?.updatedAt?'最后更新 '+new Date(displaySaved.updatedAt).toLocaleString('zh-CN'):''}}</p></div></div>
     <Alert v-if="displayError" type="error" show-icon :message="displayError" class="settings-verification"/>
     <form @submit.prevent="saveDisplay">
      <div class="settings-row"><div><strong>列表小地图</strong><p>{{modeDescription}}</p></div><Select class="settings-input" v-model:value="selectedMode" aria-label="运动记录列表地图显示方式" :options="mapDisplayOptions" :disabled="!canWrite||displayLoading||displaySaving"/></div>
      <div class="settings-row"><div><strong>详情大地图</strong><p>{{detailModeDescription}}</p></div><Select class="settings-input" v-model:value="selectedDetailMode" aria-label="运动详情地图显示方式" :options="mapDisplayOptions" :disabled="!canWrite||displayLoading||displaySaving"/></div>
      <div class="settings-savebar"><small>{{displayDirty?'有未保存的修改':'所有修改已保存'}}</small><div><Button :disabled="displaySaving||displayLoading" @click="loadDisplay">重新加载</Button><Button v-if="canWrite" type="primary" html-type="submit" :loading="displaySaving" :disabled="!displaySaved||displayLoading||!displayDirty">保存显示配置</Button></div></div>
     </form>
    </Spin></section>
    </template>
    <template v-if="activeTab==='sync'">
    <section class="panel settings-card"><Spin :spinning="downloadsLoading">
     <div class="settings-card-heading"><div><h2>轨迹自动获取</h2><p>控制未缓存轨迹的自动获取频率，保护官方共享额度。{{downloadsSaved?.updatedAt?'最后更新 '+new Date(downloadsSaved.updatedAt).toLocaleString('zh-CN'):''}}</p></div><span class="tag neutral">{{downloadsSaved?.autoEnabled?'每日 '+downloadsSaved.dailyLimit+' 次':'已暂停'}}</span></div>
     <Alert v-if="downloadsError" type="error" show-icon :message="downloadsError" class="settings-verification"/>
     <form @submit.prevent="saveDownloads">
      <div class="settings-row"><div><strong>自动获取新轨迹</strong><p>关闭后停止发起新获取，已缓存轨迹仍可查看；在途请求可正常完成</p></div><Switch v-model:checked="downloadsForm.autoEnabled" :disabled="!canWrite||downloadsLoading||downloadsSaving"/></div>
      <div class="settings-row"><div><strong>每日自动获取上限</strong><p>可设置 1–50 次，默认 20 次；按北京时间每天重置，失败也计入，缓存读取不计入</p></div><div class="downloads-limit"><InputNumber v-model:value="downloadsForm.dailyLimit" aria-label="每日自动轨迹获取次数" :min="1" :max="50" :precision="0" :disabled="!canWrite||downloadsSaving"/><span>次 / 用户 / 天</span></div></div>
      <button type="button" class="settings-guide-toggle" @click="syncGuideOpen=!syncGuideOpen">{{syncGuideOpen?'▾':'▸'}} 为什么默认 20 次</button>
      <div v-if="syncGuideOpen" class="settings-guide"><p>20 次是应用的保守默认值，给其他 FIT 操作及其他客户端留出额度，并避免反复失败消耗请求。高驰官方文件和下载链接共享每账号 24 小时 50 份额度；本设置不能提高官方额度，也无法获知其他客户端的使用量。</p></div>
      <div class="settings-savebar"><small>{{downloadsDirty?'有未保存的修改':'所有修改已保存'}}</small><div><Button :disabled="downloadsLoading||downloadsSaving" @click="loadDownloads">重新加载</Button><Button v-if="canWrite" type="primary" html-type="submit" :loading="downloadsSaving" :disabled="!downloadsSaved||downloadsLoading||!downloadsDirty">保存获取配置</Button></div></div>
     </form>
    </Spin></section>
    </template>
   </div>
  </div>
 </div>
</template>

<style scoped>
.settings-layout{display:grid;grid-template-columns:224px minmax(0,1fr);align-items:stretch;overflow:hidden}
.settings-content{display:flex;flex-direction:column;min-width:0}
.settings-content .settings-card{border:none;box-shadow:none;background:transparent;border-radius:0;max-width:none}
.settings-content .settings-card+.settings-card{border-top:1px solid var(--border)}
.settings-content>.page-alert{margin:18px 30px 0}
.settings-nav{padding:16px 12px;border-right:1px solid var(--border);background:var(--soft);display:flex;flex-direction:column;gap:2px}
.settings-tab{display:flex;flex-direction:column;align-items:flex-start;text-align:left;background:none;border:none;cursor:pointer;padding:12px 14px;border-radius:11px;color:inherit;width:100%}
.settings-tab.on{background:var(--blue-soft)}
.settings-tab .tab-title{display:block;font-size:15px;font-weight:600;text-align:left;padding:0;max-width:none;white-space:normal}
.settings-tab.on .tab-title{color:var(--blue-text)}
.tab-title em{font-style:normal;font-size:11px;font-weight:400;color:var(--muted);border:1px solid var(--border);border-radius:99px;padding:1px 7px;margin-left:6px;vertical-align:2px}
.settings-tab small{display:block;font-size:12px;color:var(--muted);margin-top:3px;text-align:left}
.settings-card{padding:26px 30px}
.settings-card-heading{display:flex;gap:14px;align-items:flex-start;padding-bottom:6px}
.settings-card-heading h2{font-size:17px;margin:0 0 5px}
.settings-card-heading p{font-size:13px;color:var(--muted)}
.settings-card-heading>.tag{margin-left:auto;flex-shrink:0}
.settings-row{display:flex;align-items:center;justify-content:space-between;gap:28px;padding:16px 0;border-top:1px solid var(--border)}
.settings-row strong{font-size:14px}
.settings-row p{font-size:12px;color:var(--muted);margin-top:3px}
.settings-input{width:380px;max-width:46%;flex-shrink:0}
.model-picker{display:flex;gap:8px;width:380px;max-width:46%;flex-shrink:0}.model-picker-input{flex:1;min-width:0}.model-picker-input :deep(.ant-input){min-height:38px}
.settings-input :deep(.ant-input){min-height:38px}
.settings-guide-toggle{background:none;border:none;cursor:pointer;color:var(--blue-text);font-size:13px;padding:14px 0 4px;border-top:1px solid var(--border);width:100%;text-align:left}
.settings-guide{padding:4px 0 10px;font-size:12px;color:var(--muted)}
.settings-guide p{margin-bottom:6px}
.settings-verification{margin-top:14px}
.settings-savebar{position:sticky;bottom:16px;display:flex;align-items:center;justify-content:space-between;gap:16px;flex-wrap:wrap;background:var(--panel,var(--soft));border:1px solid var(--border);border-radius:14px;padding:13px 18px;margin-top:18px;box-shadow:0 6px 20px rgba(0,0,0,.07)}
.settings-savebar>small{color:var(--muted);font-size:13px}
.settings-savebar>div{display:flex;gap:8px;flex-wrap:wrap}
.settings-placeholder h2{font-size:17px;margin:0 0 8px}
.settings-placeholder p{font-size:13px;color:var(--muted)}
.downloads-limit{display:flex;gap:10px;align-items:center;color:var(--muted);font-size:13px;flex-shrink:0}
.downloads-limit :deep(.ant-input-number){width:130px}
@media(max-width:850px){.model-picker{width:100%;max-width:100%}.settings-layout{grid-template-columns:1fr}.settings-nav{border-right:none;border-bottom:1px solid var(--border);flex-direction:row;flex-wrap:wrap}.settings-tab{width:auto}.settings-card{padding:20px}.settings-row{flex-direction:column;align-items:flex-start;gap:12px}.settings-input{width:100%;max-width:100%}}
:global(.model-dropdown){min-width:340px;max-width:90vw}
</style>
