<script setup lang="ts">
import {computed,onBeforeUnmount,onMounted,ref,watch} from 'vue';
import {Alert,Button,Input,Modal,QRCode,Radio,message} from 'ant-design-vue';
import {send,get,errorMessage} from '../../api/client';
import type {DeviceConfig} from '../../types/device';
import SyncScopeSelect from './SyncScopeSelect.vue';
import SyncProgress from './SyncProgress.vue';
import {classifyBookmarkAccess,resolveBookmarkTarget} from './bookmark-origin';
import {DEFAULT_SYNC_SCOPE,syncScopeLabel,syncScopePayload} from './sync-scope';
const props=defineProps<{device:DeviceConfig}>();
const emit=defineEmits<{(e:'updated'):void}>();
const status=ref<{authorizationStatus:string;accountLabel:string;hasCredentials:boolean}>();
const authUrl=ref('');const answer=ref('');const busy=ref(false);const connecting=ref(false);const syncing=ref(false);
const result=ref<{ok:boolean;message:string}>();watch(result,value=>{if(value){if(value.ok)message.success(value.message);else message.warning(value.message);result.value=undefined;}});
const mode=ref<'cloud'|'trainingcamp'>('trainingcamp');
const tcStatus=ref<{hasCredentials:boolean;expired?:boolean;state?:string;loginUrl:string;hasRefreshToken?:boolean;expiresAtMs?:number;lastKeepaliveAt?:string}>();const tcDisconnecting=ref(false);
const tcHeaders=ref('');const tcConnecting=ref(false);const tcSyncing=ref(false);
const accessKind=classifyBookmarkAccess(window.location.origin);
// 只显示当前访问模式对应的一套操作：本机/https 自动回传；http 公网复制粘贴；
// 局域网 IP 无法自动区分同机/其他电脑，给一个小切换，默认其他电脑（复制模式）。
const lanSameMachine=ref(false);
const delivery=computed<'auto'|'copy'>(()=>accessKind==='loopback'||accessKind==='https'?'auto'
  :accessKind==='lan'?(lanSameMachine.value?'auto':'copy'):'copy');
const showManualPaste=ref(false);const showReconnect=ref(false);
watch(delivery,()=>{bookmarklet.value='';copyBookmarkletHref.value='';});
function openTrainingCamp(){window.open('https://health.cloud.huawei.com/TrainingCamp','_blank');}
async function loadTcStatus(){try{tcStatus.value=await get('/devices/'+props.device.id+'/huawei/trainingcamp/status');}catch(cause){message.warning('训练营连接状态查询失败：'+errorMessage(cause));}}
async function tcConnect(){
  if(tcConnecting.value||!tcHeaders.value.trim())return;
  tcConnecting.value=true;
  try{
    const data=await send<{message:string}>('POST','/devices/'+props.device.id+'/huawei/trainingcamp/connect',{headers:tcHeaders.value.trim()});
    tcHeaders.value='';
    await loadTcStatus();
    if(!tcStatus.value?.hasCredentials){result.value={ok:false,message:'连接未保存成功，请重新粘贴连接'};return;}
    result.value={ok:true,message:data.message};emit('updated');
  }catch(cause){result.value={ok:false,message:errorMessage(cause)};}
  finally{tcConnecting.value=false;}
}
async function pasteAndConnect(){
  try{
    const text=await navigator.clipboard.readText();
    if(!text.trim()){message.warning('剪贴板是空的：先去训练营点书签，再回来粘贴');return;}
    tcHeaders.value=text;
  }catch{message.warning('请在输入框按 Ctrl+V 粘贴，再点「完成连接」');return;}
  await tcConnect();
}
function tcDisconnect(){
  Modal.confirm({title:'断开训练营连接？',content:'将清除已保存的训练营凭证，之后同步需重新连接。已同步的运动记录不受影响。',okText:'断开并清除',okType:'danger',cancelText:'取消',
    onOk:async()=>{tcDisconnecting.value=true;
      try{const data=await send<{message:string}>('POST','/devices/'+props.device.id+'/huawei/trainingcamp/disconnect',{});
        await loadTcStatus();result.value={ok:true,message:data.message};emit('updated');}
      catch(cause){result.value={ok:false,message:errorMessage(cause)};}
      finally{tcDisconnecting.value=false;}}});
}
async function tcSync(){
  if(tcSyncing.value)return;
  tcSyncing.value=true;
  try{
    const data=await send<{message:string}>('POST','/devices/'+props.device.id+'/huawei/trainingcamp/sync',syncScopePayload(syncScopeKey.value),{timeout:300000});
    result.value={ok:true,message:data.message};
    await loadTcStatus();emit('updated');
  }catch(cause){result.value={ok:false,message:errorMessage(cause)};await loadTcStatus();}
  finally{tcSyncing.value=false;}
}

// 一键书签：脚本在训练营页面上下文运行，先扫描 local/sessionStorage 与 cookie 里的
// 会话凭证；找不到则拦截页面自身发出的 activityRecord 请求头（用户点一次运动记录触发），
// 再凭一次性配对码把凭证直接发回本机跑虫，全程不用手动复制。
const bookmarklet=ref('');const copyBookmarkletHref=ref('');const pairingBusy=ref(false);let pollTimer:number|undefined;
function buildBookmarklet(code:string,configuredOrigin?:string|null,delivery:'auto'|'copy'='auto'){
  // 回传地址自动识别：局域网IP改localhost同端口、https域名直用、后台配置优先
  const resolved=resolveBookmarkTarget(window.location.origin,configuredOrigin);
  const target=resolved.origin+'/api/huawei/trainingcamp/bookmark-connect';
  const loopbackOpt=resolved.loopback?",targetAddressSpace:'loopback'":'';
  const script=`(function(){var CODE=${JSON.stringify(code)},TARGET=${JSON.stringify(target)};
if(location.hostname!=='health.cloud.huawei.com'){alert('请先打开华为训练营并登录，再点这个书签');return;}
function box(t){var d=document.getElementById('pc-hw-box');if(!d){d=document.createElement('div');d.id='pc-hw-box';d.style.cssText='position:fixed;z-index:999999;top:16px;right:16px;max-width:340px;background:#fff;color:#222;border:2px solid #269B65;border-radius:10px;padding:14px 16px;font:14px/1.6 sans-serif;box-shadow:0 8px 30px rgba(0,0,0,.25)';document.body.appendChild(d);}d.textContent=t;}
var sent=false;
function send(auth,cid,ver,refresh){if(sent||!auth||!cid)return;sent=true;
${delivery==='copy'
?`var text='Authorization: '+auth+'\\nx-client-id: '+cid+(ver?'\\nx-version: '+ver:'')+(refresh?'\\nX-Refresh-Token: '+refresh:'')+(document.cookie?'\\nCookie: '+document.cookie:'');
function done(){box('✅ 连接信息已复制！回到跑虫页面，点「粘贴并连接」（或在输入框 Ctrl+V 后点完成连接）。不要把这段内容发给任何人。');}
function fallback(){var ta=document.createElement('textarea');ta.value=text;ta.style.cssText='position:fixed;top:70px;right:16px;z-index:999999;width:340px;height:110px';document.body.appendChild(ta);ta.focus();ta.select();try{document.execCommand('copy');done();}catch(e){box('自动复制失败：请手动复制右上角文本框内容，回跑虫粘贴。');}}
if(navigator.clipboard&&navigator.clipboard.writeText)navigator.clipboard.writeText(text).then(done,fallback);else fallback();`
:`box('正在连接跑虫…');
fetch(TARGET,{method:'POST'${loopbackOpt},headers:{'Content-Type':'application/json'},body:JSON.stringify({code:CODE,authorization:auth,clientId:cid,version:ver||'',cookie:document.cookie||'',refreshToken:refresh||''})})
.then(function(r){return r.json();}).then(function(j){box(j&&j.code===0?'✅ 连接成功！回到跑虫页面即可同步运动记录。':'连接失败：'+((j&&j.message)||'未知错误')+'（配对码可能已过期，回跑虫重新生成书签）');})
.catch(function(){box('连接失败，请回跑虫重新生成书签重试。');});`}}
function scan(){var auth='',cid='',ver='',refresh='';
function eat(k,v){if(!v||typeof v!=='string')return;var m=v.match(/Bearer\\s+[A-Za-z0-9._~+\\/-]+/);if(m&&!auth)auth=m[0];
if(!auth&&/token|auth/i.test(k)){var j=v.match(/eyJ[A-Za-z0-9._-]+/);if(j)auth='Bearer '+j[0];}
if(!cid&&/client.?id/i.test(k)&&v.length>4&&v.length<200&&!/\\s/.test(v))cid=v;
if(!ver&&/version/i.test(k)&&/HealthKit/i.test(v))ver=v;
if(!refresh&&/refresh/i.test(k)){var rj=v.match(/[A-Za-z0-9._~+\/-]{20,}/);if(rj)refresh=rj[0];}}
[localStorage,sessionStorage].forEach(function(st){try{for(var i=0;i<st.length;i++){var k=st.key(i),v=st.getItem(k);eat(k,v);
try{var o=JSON.parse(v);(function walk(x,key){if(!x)return;if(typeof x==='string')eat(key,x);else if(typeof x==='object')Object.keys(x).forEach(function(kk){walk(x[kk],kk);});})(o,k);}catch(e){}}}catch(e){}});
eat('cookie',document.cookie);return[auth,cid,ver,refresh];}
var f=scan();if(f[0]&&f[1]){send(f[0],f[1],f[2],f[3]);return;}
box('请点击「运动记录」或切换月份，不要刷新整个页面。');
var of=window.fetch;window.fetch=function(input,init){try{var url=typeof input==='string'?input:(input&&input.url)||'';
var h=new Headers((init&&init.headers)||(input&&input.headers)||{});var a=h.get('authorization'),c=h.get('x-client-id');
if(a&&c&&(url.indexOf('activityRecord')>-1||url.indexOf('dbankcloud')>-1))setTimeout(function(){var f2=scan();send(a,c,h.get('x-version'),f2[3]);},0);}catch(e){}
return of.apply(this,arguments);};
var oo=XMLHttpRequest.prototype.open,os=XMLHttpRequest.prototype.setRequestHeader,od=XMLHttpRequest.prototype.send;
XMLHttpRequest.prototype.open=function(m,u){this.__pcUrl=u;this.__pcH={};return oo.apply(this,arguments);};
XMLHttpRequest.prototype.setRequestHeader=function(k,v){if(this.__pcH)this.__pcH[k.toLowerCase()]=v;return os.apply(this,arguments);};
XMLHttpRequest.prototype.send=function(){var h=this.__pcH||{};if(h.authorization&&h['x-client-id'])setTimeout(function(){send(h.authorization,h['x-client-id'],h['x-version']);},0);return od.apply(this,arguments);};
})();`;
  return 'javascript:'+encodeURIComponent(script);
}
async function genBookmarklet(){
  if(pairingBusy.value)return;pairingBusy.value=true;
  try{
    const data=await send<{code:string;publicOrigin?:string}>('POST','/devices/'+props.device.id+'/huawei/trainingcamp/pairing',{});
    bookmarklet.value=buildBookmarklet(data.code,data.publicOrigin);
    message.success('书签已生成（10 分钟内有效），拖到书签栏后去训练营点它');
    window.clearInterval(pollTimer);
    pollTimer=window.setInterval(async()=>{await loadTcStatus();if(tcStatus.value?.hasCredentials){window.clearInterval(pollTimer);message.success('训练营连接成功，可以同步了');emit('updated');}},3000);
  }catch(cause){result.value={ok:false,message:errorMessage(cause)};}
  finally{pairingBusy.value=false;}
}
function genCopyBookmarklet(){
  copyBookmarkletHref.value=buildBookmarklet('','', 'copy');
  message.success('书签已生成，拖到书签栏后去训练营点它');
}
async function copyBookmarkletScript(text:string){
  try{await navigator.clipboard.writeText(text);message.success('书签脚本已复制，可在书签管理器里新建书签粘贴为网址');}
  catch{message.warning('自动复制失败，请直接拖动按钮到书签栏');}
}
async function copyBookmarklet(){
  try{await navigator.clipboard.writeText(bookmarklet.value);message.success('书签脚本已复制，可在书签管理器里新建书签粘贴为网址');}
  catch{message.warning('自动复制失败，请直接拖动按钮到书签栏');}
}
onBeforeUnmount(()=>window.clearInterval(pollTimer));
const syncScopeKey=ref(DEFAULT_SYNC_SCOPE);const scopeLabel=computed(()=>syncScopeLabel(syncScopeKey.value));
async function loadStatus(){
  try{status.value=await get('/devices/'+props.device.id+'/huawei/status');}
  catch(cause){result.value={ok:false,message:errorMessage(cause)};}
}
async function genUrl(){
  if(busy.value)return;
  busy.value=true;result.value=undefined;
  try{
    const data=await send<{url:string;message:string}>('POST','/devices/'+props.device.id+'/huawei/authorize-url',{});
    authUrl.value=data.url;
    window.open(data.url,'_blank');
  }catch(cause){result.value={ok:false,message:errorMessage(cause)};}
  finally{busy.value=false;}
}
async function copyAuthUrl(){
  if(!authUrl.value)return;
  try{await navigator.clipboard.writeText(authUrl.value);message.success('授权链接已复制');}
  catch{message.warning('自动复制失败，请长按/选中下方链接手动复制');}
}
async function connect(){
  if(connecting.value||!answer.value.trim())return;
  connecting.value=true;result.value=undefined;
  try{
    const data=await send<{message:string}>('POST','/devices/'+props.device.id+'/huawei/connect',{answer:answer.value.trim()});
    answer.value='';result.value={ok:true,message:data.message};
    await loadStatus();emit('updated');
  }catch(cause){result.value={ok:false,message:errorMessage(cause)};}
  finally{connecting.value=false;}
}
async function sync(){
  if(syncing.value)return;
  syncing.value=true;result.value=undefined;
  try{
    const data=await send<{message:string}>('POST','/devices/'+props.device.id+'/huawei/sync',syncScopePayload(syncScopeKey.value), {timeout:300000});
    result.value={ok:true,message:data.message};
    await loadStatus();emit('updated');
  }catch(cause){result.value={ok:false,message:errorMessage(cause)};await loadStatus();}
  finally{syncing.value=false;}
}
onMounted(()=>{loadStatus();loadTcStatus();});
</script>
<template>
  <div class="huawei-panel">
    <h2>{{device.displayName}} · 华为连接 / 同步</h2>
    <div class="huawei-controls">
      <span class="form-note">拉取方式：</span>
      <Radio.Group v-model:value="mode">
        <Radio value="cloud">华为云同步（旧）</Radio>
        <Radio value="trainingcamp">训练营网页（含GPS，默认）</Radio>
      </Radio.Group>
    </div>
    <template v-if="mode==='trainingcamp'">
      <Alert v-if="!tcStatus?.hasCredentials||tcStatus?.expired" type="warning" show-icon class="page-alert"
        message="用华为训练营网页读取运动记录（含 GPS 轨迹、心率、步频）。登录凭证加密保存在本机。" />
      <Alert v-if="tcStatus?.hasCredentials&&!tcStatus?.expired" type="success" show-icon class="page-alert" message="训练营已连接，可以同步运动记录了。凭证失效前不用重新连接。"/>
      <Alert v-if="tcStatus?.expired" type="error" show-icon class="page-alert" message="训练营登录已失效，请重新登录训练营后重新连接。"/>
      <div v-if="tcStatus?.hasCredentials" class="huawei-controls">
        <Button danger :loading="tcDisconnecting" @click="tcDisconnect">断开连接（清除凭证）</Button>
      </div>
      <p v-if="tcStatus?.hasCredentials&&!tcStatus?.expired" class="form-note">系统每 6 小时自动保活{{tcStatus.hasRefreshToken?'，并尝试自动续签':''}}；失效时会提示重新连接。<span v-if="tcStatus.expiresAtMs">当前凭证到期 {{new Date(tcStatus.expiresAtMs).toLocaleString()}}。</span></p>
      <a v-if="tcStatus?.hasCredentials&&!tcStatus?.expired" class="manual-toggle" @click.prevent="showReconnect=!showReconnect">{{showReconnect?'收起重新连接':'重新连接'}}</a>
      <template v-if="!tcStatus?.hasCredentials||tcStatus?.expired||showReconnect">
      <div v-if="accessKind==='lan'" class="lan-toggle"><p class="form-note">你在哪台电脑上操作？</p>
        <Radio.Group v-model:value="lanSameMachine">
          <Radio :value="true">这台电脑就是跑虫所在电脑</Radio>
          <Radio :value="false">其他电脑</Radio>
        </Radio.Group>
      </div>
      <template v-if="delivery==='auto'">
        <ol class="steps">
          <li>生成书签，拖到书签栏。</li>
          <li>打开训练营登录。</li>
          <li>点书签栏里的书签。</li>
          <li>回跑虫看「训练营已连接」。</li>
        </ol>
        <div class="huawei-controls">
          <Button type="primary" :loading="pairingBusy" @click="genBookmarklet">生成书签</Button>
          <a v-if="bookmarklet" :href="bookmarklet" class="bookmarklet" @click.prevent="message.info('把这个按钮拖到书签栏，再去训练营页面点它')">🔖 连接跑虫（拖到书签栏）</a>
          <Button v-if="bookmarklet" @click="copyBookmarklet">复制书签脚本</Button>
          <Button @click="openTrainingCamp">打开华为训练营登录</Button>
        </div>
        <a class="manual-toggle" @click.prevent="showManualPaste=!showManualPaste">手动粘贴</a>
        <template v-if="showManualPaste">
          <Input.TextArea v-model:value="tcHeaders" :rows="4" placeholder="粘贴连接信息"/>
          <div class="huawei-controls">
            <Button type="primary" :loading="tcConnecting" @click="pasteAndConnect">粘贴并连接</Button>
            <Button :loading="tcConnecting" :disabled="!tcHeaders.trim()" @click="tcConnect">完成连接</Button>
          </div>
        </template>
      </template>
      <template v-else>
        <ol class="steps">
          <li>生成书签，拖到书签栏。</li>
          <li>打开训练营登录。</li>
          <li>点书签栏里的书签。</li>
          <li>回跑虫粘贴连接。</li>
        </ol>
        <div class="huawei-controls">
          <Button type="primary" @click="genCopyBookmarklet">生成书签</Button>
          <a v-if="copyBookmarkletHref" :href="copyBookmarkletHref" class="bookmarklet copy" @click.prevent="message.info('把这个按钮拖到书签栏，再去训练营页面点它复制连接信息')">📋 连接跑虫（拖到书签栏）</a>
          <Button v-if="copyBookmarkletHref" @click="copyBookmarkletScript(copyBookmarkletHref)">复制该书签脚本</Button>
          <Button @click="openTrainingCamp">打开华为训练营登录</Button>
        </div>
        <Input.TextArea v-model:value="tcHeaders" :rows="4" placeholder="粘贴连接信息"/>
        <div class="huawei-controls">
          <Button type="primary" :loading="tcConnecting" @click="pasteAndConnect">粘贴并连接</Button>
          <Button :loading="tcConnecting" :disabled="!tcHeaders.trim()" @click="tcConnect">完成连接</Button>
        </div>
      </template>
      </template>
      <div class="huawei-controls">
        <SyncScopeSelect v-model="syncScopeKey" :disabled="tcSyncing"/>
        <Button type="primary" :loading="tcSyncing" :disabled="!tcStatus?.hasCredentials||tcStatus?.expired" @click="tcSync">{{tcSyncing?'同步中…':'同步运动记录'}}</Button>
      </div>
      <SyncProgress :active="tcSyncing" :label="scopeLabel"/>
      <p class="form-note">{{tcSyncing?'正在拉取'+scopeLabel+'运动记录与轨迹详情，请稍候…':'同步'+scopeLabel+'运动记录，含 GPS 轨迹与心率。手动同步随时可点，自动同步只跑当前启用的来源。'}}</p>
    </template>
    <template v-else>
    <Alert type="warning" show-icon class="page-alert"
      message="实验功能（非官方）：华为未向个人网页应用开放官方 API，这里借用华为运动健康 App 的授权方式读取你自己账号的运动记录。协议可能被华为变更而失效，失效时重新授权或改用文件导入。账号密码不会经过跑虫，登录凭证加密保存在本机。" />
    <p class="form-note" v-if="status?.hasCredentials">
      已连接{{status.accountLabel?'：'+status.accountLabel:''}}<span v-if="status.authorizationStatus==='EXPIRED'">（登录已失效，请重新授权）</span>
    </p>
    <Alert type="warning" show-icon class="page-alert"
      message="电脑上点「允许」没反应是正常的：华为授权页只认触摸，鼠标点不动。二选一：①推荐——生成链接后用手机扫下方二维码，在手机浏览器里点「允许」；②电脑 Chrome 打开授权页后按 F12、再按 Ctrl+Shift+M 切到触摸模拟，然后再点「允许」。" />
    <ol class="steps">
      <li>点击下方按钮生成授权链接（会自动在新标签打开，并显示二维码）。</li>
      <li>推荐：手机扫下方二维码，在手机浏览器登录华为账号并点「允许」；或电脑 Chrome 按 F12、Ctrl+Shift+M 切触摸模拟后再点「允许」。</li>
      <li>点「允许」后会跳转到一个打不开的地址（hms://redirect_url?code=...），这是正常的。手机操作时，把地址栏的完整链接发回电脑（如微信文件传输助手）；电脑触摸模拟时直接复制地址栏。</li>
      <li>把完整链接粘贴到下面输入框，点「完成连接」。授权码有效期短，请尽快粘贴。</li>
    </ol>
    <div class="huawei-controls">
      <Button :loading="busy" @click="genUrl">{{status?.hasCredentials?'重新授权连接':'生成授权链接并打开'}}</Button>
    </div>
    <div v-if="authUrl" class="auth-qr">
      <QRCode :value="authUrl" :size="200"/>
      <p class="form-note">手机扫码打开授权页，在手机上点「允许」（推荐）。点完后把手机地址栏的完整链接发回电脑，粘贴到下面输入框。</p>
      <Button @click="copyAuthUrl">复制授权链接</Button>
      <p class="form-note">没自动打开时，也可复制链接到浏览器打开：<span style="word-break:break-all">{{authUrl}}</span></p>
    </div>
    <Input.TextArea v-model:value="answer" :rows="3" placeholder="粘贴授权后地址栏的完整链接（hms://redirect_url?code=...）"/>
    <div class="huawei-controls">
      <Button type="primary" :loading="connecting" :disabled="!answer.trim()" @click="connect">完成连接</Button>
      <SyncScopeSelect v-model="syncScopeKey" :disabled="syncing"/>
      <Button type="primary" :loading="syncing" :disabled="!status?.hasCredentials" @click="sync">{{syncing?'同步中…':'同步运动记录'}}</Button>
    </div>
    <SyncProgress :active="syncing" :label="scopeLabel"/>
    <p class="form-note">同步会拉取{{scopeLabel}}运动记录并去重入库（默认最近 90 天，可在上方下拉选择范围）。先同步距离、时长、心率、步频、卡路里等概要数据，轨迹与详情采样暂未接入。</p>
    </template>
  </div>
</template>
<style scoped>
.steps{margin:12px 0;padding-left:20px;line-height:1.9}
.huawei-controls{display:flex;gap:10px;margin:14px 0;flex-wrap:wrap}
.bookmarklet.copy{background:#1677ff}
.bookmarklet{display:inline-flex;align-items:center;height:32px;padding:0 14px;border-radius:6px;background:#269B65;color:#fff;font-weight:600;cursor:grab;text-decoration:none}
.access-label{font-weight:600;margin:10px 0 0}
.lan-toggle{margin:8px 0 0}
.manual-toggle{display:inline-block;margin:4px 0 10px;cursor:pointer;font-size:13px}
.huawei-panel :deep(.ant-btn-loading){opacity:1}.huawei-panel :deep(.ant-btn-loading-icon){display:inline-flex;margin-right:6px}.huawei-panel :deep(.ant-btn-loading-icon svg){width:14px;height:14px;fill:currentColor;stroke:none;animation:hw-spin 1s linear infinite}@keyframes hw-spin{to{transform:rotate(360deg)}}
.auth-qr{display:flex;flex-direction:column;align-items:flex-start;gap:10px;margin:14px 0}
</style>
