<script setup lang="ts">
import {computed,onActivated,onMounted,reactive,ref} from 'vue';
import {Alert,Button,Input,InputNumber,Select,Spin,Switch} from 'ant-design-vue';
import {settingsApi,type MapSettings,type MapVerification,type MapDisplay,type MapDisplayMode,type RouteDownloads} from '../../api/settings';
import {mapDisplayOptions} from '../activities/map/display';
import {errorMessage} from '../../api/client';
import {useAuthStore} from '../../stores/auth';
import StudioIcon from '../../components/StudioIcon.vue';

const auth=useAuthStore();const saved=ref<MapSettings>();const loading=ref(false);const saving=ref(false);const checking=ref(false);const error=ref('');const message=ref('');const verification=ref<MapVerification>();
const form=reactive({enabled:false,apiKey:'',securityCode:''});
const canWrite=computed(()=>auth.can('settings:write'));const dirty=computed(()=>form.enabled!==saved.value?.enabled||!!form.apiKey||!!form.securityCode);
const displaySaved=ref<MapDisplay>();const displayLoading=ref(false);const displaySaving=ref(false);const displayError=ref('');const displayMessage=ref('');const selectedMode=ref<MapDisplayMode>('SIMPLE');
const displayDirty=computed(()=>selectedMode.value!==displaySaved.value?.mode);
const modeDescription=computed(()=>mapDisplayOptions.find(item=>item.value===selectedMode.value)?.description??'');
const downloadsSaved=ref<RouteDownloads>();const downloadsLoading=ref(false);const downloadsSaving=ref(false);const downloadsError=ref('');const downloadsMessage=ref('');
const downloadsForm=reactive({autoEnabled:true,dailyLimit:20 as number|undefined});const downloadsDirty=computed(()=>downloadsForm.autoEnabled!==downloadsSaved.value?.autoEnabled||downloadsForm.dailyLimit!==downloadsSaved.value?.dailyLimit);
function accept(value:MapSettings){saved.value=value;form.enabled=value.enabled;form.apiKey='';form.securityCode='';}
async function load(){if(loading.value)return;loading.value=true;error.value='';try{accept(await settingsApi.maps());}catch(cause){error.value=errorMessage(cause);}finally{loading.value=false;}}
async function save(){
 if(!saved.value||saving.value)return;error.value='';message.value='';verification.value=undefined;
 for(const [label,value] of [['Web Key',form.apiKey],['安全密钥',form.securityCode]])if(value.trim()&&!/^[a-f\d]{32}$/i.test(value.trim())){error.value=label+'须为32位高德凭证';return;}
 saving.value=true;try{accept(await settingsApi.saveMaps({...form,apiKey:form.apiKey.trim(),securityCode:form.securityCode.trim(),revision:saved.value.revision}));message.value='配置已保存。刷新运动记录页面即可读取新配置，无需重启后端。';}catch(cause){error.value=errorMessage(cause);}finally{saving.value=false;}
}
async function check(){checking.value=true;error.value='';try{verification.value=await settingsApi.verifyMaps();}catch(cause){error.value=errorMessage(cause);}finally{checking.value=false;}}
async function loadDisplay(){if(displayLoading.value)return;displayLoading.value=true;displayError.value='';try{const value=await settingsApi.display();displaySaved.value=value;selectedMode.value=value.mode;}catch(cause){displayError.value=errorMessage(cause);}finally{displayLoading.value=false;}}
async function saveDisplay(){if(!displaySaved.value||displaySaving.value)return;displaySaving.value=true;displayError.value='';displayMessage.value='';try{const value=await settingsApi.saveDisplay(selectedMode.value,displaySaved.value.revision);displaySaved.value=value;selectedMode.value=value.mode;displayMessage.value='显示配置已保存，刷新运动记录页面即可应用。';}catch(cause){displayError.value=errorMessage(cause);}finally{displaySaving.value=false;}}
async function loadDownloads(){if(downloadsLoading.value)return;downloadsLoading.value=true;downloadsError.value='';try{const value=await settingsApi.downloads();downloadsSaved.value=value;downloadsForm.autoEnabled=value.autoEnabled;downloadsForm.dailyLimit=value.dailyLimit;}catch(cause){downloadsError.value=errorMessage(cause);}finally{downloadsLoading.value=false;}}
async function saveDownloads(){if(!downloadsSaved.value||downloadsSaving.value)return;const limit=downloadsForm.dailyLimit;if(limit==null||!Number.isInteger(limit)||limit<1||limit>50){downloadsError.value='每日自动获取上限须为1–50的整数';return;}downloadsSaving.value=true;downloadsError.value='';downloadsMessage.value='';try{const value=await settingsApi.saveDownloads(downloadsForm.autoEnabled,limit,downloadsSaved.value.revision);downloadsSaved.value=value;downloadsForm.autoEnabled=value.autoEnabled;downloadsForm.dailyLimit=value.dailyLimit;downloadsMessage.value='配置已保存。新请求按此设置执行，今日已用次数保留；刷新运动记录标签可重新检查额度。';}catch(cause){downloadsError.value=errorMessage(cause);}finally{downloadsSaving.value=false;}}
onMounted(()=>{void load();void loadDisplay();void loadDownloads();});onActivated(()=>{if(saved.value&&!dirty.value)void load();if(displaySaved.value&&!displayDirty.value)void loadDisplay();if(downloadsSaved.value&&!downloadsDirty.value)void loadDownloads();});
</script>

<template>
 <div class="settings-page">
  <div class="admin-heading"><div><h1>系统配置</h1><p>统一管理平台服务配置，修改后由系统直接读取。</p></div><span class="tag neutral">{{canWrite?'可维护配置':'只读权限'}}</span></div>
  <Alert v-if="error" type="error" show-icon :message="error" class="page-alert"/><Alert v-if="message" type="success" show-icon :message="message" closable class="page-alert" @close="message=''"/>
  <div class="settings-layout">
   <aside class="panel settings-nav"><div class="settings-nav-title">配置分类</div><a href="#map-settings" class="settings-nav-item"><StudioIcon name="route"/><span>地图服务<small>高德地图授权</small></span></a><a href="#activity-map-settings" class="settings-nav-item"><StudioIcon name="dashboard"/><span>运动记录地图<small>底图样式与显示方式</small></span></a><a href="#activity-download-settings" class="settings-nav-item"><StudioIcon name="database"/><span>轨迹自动获取<small>每日额度与自动获取</small></span></a><p>后续配置将统一在此维护。</p></aside>
   <div class="settings-content">
    <section id="map-settings" class="panel settings-card"><Spin :spinning="loading">
     <div class="settings-card-heading"><div class="settings-service-icon"><StudioIcon name="route"/></div><div><h2>高德地图</h2><p>为运动记录展示真实轨迹与地图底图。</p></div><span class="tag" :class="saved?.enabled&&saved?.configured?'success':'neutral'">{{saved?.enabled&&saved?.configured?'已启用':saved?.configured?'已配置 · 未启用':'待配置'}}</span></div>
     <form @submit.prevent="save">
      <div class="settings-enable"><div><strong>启用高德地图</strong><p>关闭后保留授权配置和已有运动轨迹。</p></div><Switch v-model:checked="form.enabled" :disabled="!canWrite||loading||saving"/></div>
      <label class="settings-field"><span>Web Key <small>Web端（JS API）</small></span><Input v-model:value="form.apiKey" :disabled="!canWrite||saving" :maxlength="64" autocomplete="off" :placeholder="saved?.keyMasked?'已配置 '+saved.keyMasked+'，留空保留':'填写高德 Web端（JS API）Key'"/><small>请使用网页应用的 Key，Android SDK Key 不适用于本系统。</small></label>
      <label class="settings-field"><span>安全密钥 <small>securityJsCode</small></span><Input.Password v-model:value="form.securityCode" :disabled="!canWrite||saving" :maxlength="64" autocomplete="new-password" :placeholder="saved?.securityConfigured?'已配置，留空保留':'填写该 Web Key 对应的安全密钥'"/><small>凭证加密保存；安全密钥只在后端代理中使用，不回传到浏览器。</small></label>
      <div class="settings-guide"><StudioIcon name="info"/><div><strong>高德控制台设置</strong><p>在“应用管理 → 我的应用”中维护 Web端（JS API）Key 及安全密钥。使用域名白名单时，请允许本系统访问域名，例如 localhost、127.0.0.1。</p><a href="https://console.amap.com/" target="_blank" rel="noopener noreferrer">打开高德控制台 ↗</a></div></div>
      <Alert v-if="verification" :type="verification.authorized?'success':verification.reachable?'info':'warning'" show-icon :message="verification.message" class="settings-verification"/>
      <div class="settings-footer"><small>{{saved?.updatedAt?'最后更新：'+new Date(saved.updatedAt).toLocaleString('zh-CN'):'尚未保存地图配置'}}</small><div><Button :disabled="saving||loading" @click="load">重新加载</Button><Button v-if="canWrite" :loading="checking" :disabled="!saved?.configured||!saved?.enabled||dirty||saving" @click="check">检查连接</Button><Button v-if="canWrite" type="primary" html-type="submit" :loading="saving" :disabled="!saved||loading||!dirty">保存配置</Button></div></div>
     </form>
    </Spin></section>
    <section id="activity-map-settings" class="panel settings-card"><Spin :spinning="displayLoading">
     <div class="settings-card-heading"><div class="settings-service-icon"><StudioIcon name="dashboard"/></div><div><h2>运动记录地图显示配置</h2><p>选择列表小地图的显示方式，原始轨迹始终保留。</p></div></div>
     <Alert v-if="displayError" type="error" show-icon :message="displayError" class="settings-verification"/><Alert v-if="displayMessage" type="success" show-icon :message="displayMessage" closable class="settings-verification" @close="displayMessage=''"/>
     <form class="display-form" @submit.prevent="saveDisplay">
      <label class="settings-field"><span>地图显示方式</span><Select v-model:value="selectedMode" aria-label="运动记录地图显示方式" :options="mapDisplayOptions" :disabled="!canWrite||displayLoading||displaySaving"/><small>{{modeDescription}}</small></label>
      <div class="settings-guide"><StudioIcon name="info"/><div><strong>简洁与流畅</strong><p>默认使用简洁底图。希望减少地图加载时，可选择“仅轨迹”，直接显示真实路线和起终点；有底图的模式仍保留高德标识与版权。</p></div></div>
      <div class="settings-footer"><small>{{displaySaved?.updatedAt?'最后更新：'+new Date(displaySaved.updatedAt).toLocaleString('zh-CN'):'默认：简洁底图'}}</small><div><Button :disabled="displaySaving||displayLoading" @click="loadDisplay">重新加载</Button><Button v-if="canWrite" type="primary" html-type="submit" :loading="displaySaving" :disabled="!displaySaved||displayLoading||!displayDirty">保存显示配置</Button></div></div>
     </form>
    </Spin></section>
    <section id="activity-download-settings" class="panel settings-card"><Spin :spinning="downloadsLoading">
     <div class="settings-card-heading"><div class="settings-service-icon"><StudioIcon name="database"/></div><div><h2>轨迹自动获取配置</h2><p>控制未缓存轨迹的自动获取频率，保护官方共享额度。</p></div><span class="tag neutral">{{downloadsSaved?.autoEnabled?'每日 '+downloadsSaved.dailyLimit+' 次':'已暂停'}}</span></div>
     <Alert v-if="downloadsError" type="error" show-icon :message="downloadsError" class="settings-verification"/><Alert v-if="downloadsMessage" type="success" show-icon :message="downloadsMessage" closable class="settings-verification" @close="downloadsMessage=''"/>
     <form @submit.prevent="saveDownloads"><div class="settings-enable"><div><strong>自动获取新轨迹</strong><p>关闭后停止发起新获取，已缓存轨迹仍可查看；在途请求可正常完成。</p></div><Switch v-model:checked="downloadsForm.autoEnabled" :disabled="!canWrite||downloadsLoading||downloadsSaving"/></div>
      <label class="settings-field"><span>每日自动获取上限</span><div class="downloads-limit"><InputNumber v-model:value="downloadsForm.dailyLimit" aria-label="每日自动轨迹获取次数" :min="1" :max="50" :precision="0" :disabled="!canWrite||downloadsSaving"/><span>次 / 用户 / 天</span></div><small>可设置1–50次，默认20次；按北京时间每天重置。一次新轨迹获取尝试计一次，失败也计入，缓存读取不计入。</small></label>
      <div class="settings-guide"><StudioIcon name="info"/><div><strong>为什么默认20次</strong><p>20次是应用的保守默认值，给其他 FIT 操作及其他客户端留出额度，并避免反复失败消耗请求。高驰官方文件和下载链接共享每账号24小时50份额度；本设置不能提高官方额度，也无法获知其他客户端的使用量。</p></div></div>
      <div class="settings-footer"><small>{{downloadsSaved?.updatedAt?'最后更新：'+new Date(downloadsSaved.updatedAt).toLocaleString('zh-CN'):'默认：开启自动获取，每日20次'}}</small><div><Button :disabled="downloadsLoading||downloadsSaving" @click="loadDownloads">重新加载</Button><Button v-if="canWrite" type="primary" html-type="submit" :loading="downloadsSaving" :disabled="!downloadsSaved||downloadsLoading||!downloadsDirty">保存获取配置</Button></div></div>
     </form>
    </Spin></section>
   </div>
  </div>
 </div>
</template>

<style scoped>
.settings-layout{display:grid;grid-template-columns:200px minmax(0,1fr);gap:20px;align-items:start}.settings-content{display:flex;flex-direction:column;gap:20px;min-width:0}.settings-nav{padding:18px 12px;position:sticky;top:116px}.settings-nav-title{font-size:11px;color:var(--muted);padding:0 10px 14px}.settings-nav-item{display:flex;align-items:center;gap:10px;padding:13px 12px;background:var(--blue-soft);color:var(--blue-text);border-radius:8px;font-size:13px;text-decoration:none;margin-bottom:8px}.settings-nav-item small{display:block;font-size:10px;margin-top:3px}.settings-nav>p{font-size:11px;margin:22px 10px 5px;color:var(--muted)}.settings-card{padding:24px 28px;max-width:1000px;scroll-margin-top:120px}.settings-card-heading{display:flex;gap:14px;align-items:center;padding-bottom:22px;border-bottom:1px solid var(--border)}.settings-card-heading h2{font-size:19px;margin:0 0 4px}.settings-card-heading p{font-size:12px}.settings-card-heading>.tag{margin-left:auto}.settings-service-icon{width:46px;height:46px;display:grid;place-items:center;background:var(--blue-soft);color:var(--blue);border-radius:12px}.settings-service-icon svg{width:26px;height:26px}.settings-enable{display:flex;align-items:center;justify-content:space-between;padding:22px 0}.settings-enable strong{font-size:13px}.settings-enable p{font-size:11px;margin-top:4px}.settings-field{display:flex;flex-direction:column;gap:9px;margin-bottom:24px}.settings-field>span{font-size:13px;font-weight:550}.settings-field small{font-size:11px;color:var(--muted);font-weight:400}.settings-field>span small{margin-left:8px}.settings-field :deep(.ant-input),.settings-field :deep(.ant-input-affix-wrapper){min-height:38px}.settings-field :deep(.ant-input-affix-wrapper .ant-input){min-height:unset}.settings-guide{display:flex;gap:11px;padding:16px;background:var(--soft);border:1px solid var(--border);border-radius:9px}.settings-guide>svg{width:18px;color:var(--blue);margin-top:3px}.settings-guide strong{font-size:12px}.settings-guide p{font-size:11px;margin:5px 0 8px}.settings-guide a{font-size:11px}.settings-verification{margin-top:18px}.settings-footer{display:flex;align-items:center;justify-content:space-between;gap:16px;flex-wrap:wrap;border-top:1px solid var(--border);padding-top:20px;margin-top:24px}.settings-footer>small{color:var(--muted);font-size:11px}.settings-footer>div{display:flex;gap:8px;flex-wrap:wrap}.display-form{padding-top:22px}.display-form :deep(.ant-select){width:100%;max-width:350px}@media(max-width:850px){.settings-layout{grid-template-columns:1fr}.settings-nav{display:none}.settings-card{padding:20px}.settings-card-heading{flex-wrap:wrap}}@media(max-width:500px){.settings-footer>div{width:100%}.settings-footer :deep(.ant-btn){flex:1}.settings-card{padding:16px}}
</style>
<style scoped>
.settings-nav-title,.settings-nav-item small,.settings-nav>p,.settings-field small,.settings-enable p,.settings-guide p,.settings-guide a,.settings-footer>small{font-size:12px}.settings-nav-item,.settings-guide strong{font-size:14px}.settings-field>span,.settings-enable strong{font-size:14px}.downloads-limit{display:flex;gap:10px;align-items:center;color:var(--muted);font-size:13px}.downloads-limit :deep(.ant-input-number){width:130px}
</style>
