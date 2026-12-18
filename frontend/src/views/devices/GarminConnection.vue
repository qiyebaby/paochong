<script setup lang="ts">
import {computed,onMounted,ref} from 'vue';
import {Alert,Button,Input,message,Radio,Select} from 'ant-design-vue';
import {send,get,errorMessage} from '../../api/client';
import type {DeviceConfig} from '../../types/device';
const syncScopeKey=ref('all');
const syncElapsed=ref(0);let syncTimer:ReturnType<typeof setInterval>|undefined;
const scopeLabel=computed(()=>syncScopeKey.value.startsWith('limit:')?'最新 '+syncScopeKey.value.slice(6)+' 条':syncScopeKey.value.startsWith('days:')?'最近 '+syncScopeKey.value.slice(5)+' 天':'近 3 年全部');
const syncScope=computed(()=>syncScopeKey.value.startsWith('limit:')?{limit:Number(syncScopeKey.value.slice(6))}:syncScopeKey.value.startsWith('days:')?{days:Number(syncScopeKey.value.slice(5))}:{});
const props=defineProps<{device:DeviceConfig}>();
const emit=defineEmits<{(e:'updated'):void}>();
const apiKey=ref('');const region=ref('CN');const busy=ref(false);const syncing=ref(false);
const result=ref<{ok:boolean;message:string}>();
const status=ref<{authorizationStatus:string;accountLabel:string;hasCredentials:boolean;region:string}>();
const regionLabel=computed(()=>region.value==='CN'?'中国区':'全球');
const host=computed(()=>region.value==='CN'?'connect.garmin.cn':'connect.garmin.com');
const loginUrl=computed(()=>'https://'+host.value);
const keyUrl=computed(()=>'https://'+host.value+'/app/settings/personalApiToken');
function openExternal(url:string){window.open(url,'_blank','noopener');}
async function loadStatus(){
  try{status.value=await get('/devices/'+props.device.id+'/garmin/status');
    if(status.value?.region)region.value=status.value.region;}catch{/* 状态加载失败不阻塞连接 */}
}
async function connect(){
  if(!apiKey.value.trim()||busy.value)return;
  busy.value=true;result.value=undefined;
  try{
    result.value=await send('POST','/devices/'+props.device.id+'/garmin/connect',{apiKey:apiKey.value.trim(),region:region.value});
    if(result.value?.ok){message.success('佳明连接成功');apiKey.value='';await loadStatus();emit('updated');}
  }catch(cause){result.value={ok:false,message:errorMessage(cause)};}
  finally{busy.value=false;}
}
async function sync(){
  if(syncing.value)return;
  syncing.value=true;result.value=undefined;syncElapsed.value=0;syncTimer=setInterval(()=>syncElapsed.value++,1000);
  try{
    const data=await send<{message:string;status:string}>('POST','/devices/'+props.device.id+'/garmin/sync',syncScope.value,{timeout:600000});
    result.value={ok:data.status!=='PARTIAL',message:data.message};
    if(result.value.ok)message.success('佳明同步完成');else message.warning('部分数据待补齐，请查看同步结果');emit('updated');
  }catch(cause){result.value={ok:false,message:errorMessage(cause)};await loadStatus();}
  finally{syncing.value=false;if(syncTimer)clearInterval(syncTimer);}
}
onMounted(loadStatus);
</script>
<template>
  <div class="garmin-panel">
    <h2>{{device.displayName}} · 佳明连接 / 同步</h2>
    <p class="form-note">佳明官方 Personal API：用你自己账号生成的密钥拉取运动数据（活动记录与 FIT 轨迹）。不需要把佳明账号密码交给任何人，密钥加密保存在本机。</p>
    <p class="form-note" v-if="status?.hasCredentials">已连接{{status.accountLabel?'：'+status.accountLabel:''}}<span v-if="status.authorizationStatus==='EXPIRED'">（密钥已失效，请重新创建密钥后在下方更新）</span></p>
    <div class="garmin-controls">
      <Radio.Group v-model:value="region">
        <Radio.Button value="CN">中国区</Radio.Button>
        <Radio.Button value="GLOBAL">全球</Radio.Button>
      </Radio.Group>
      <span class="form-note">先选账号区域，密钥不跨区通用</span>
    </div>
    <ol class="garmin-steps">
      <li>点下方「打开{{regionLabel}}佳明登录」在新标签登录佳明网页版（{{host}}，手机 App 里没有密钥页面）</li>
      <li>点「打开{{regionLabel}}生成 KEY 页面」直达 Personal API Key 设置（或手动：头像 → 设置 → Personal API Key）</li>
      <li>点 Create Key，阅读并同意条款，有效期选 365 天，再点 Create</li>
      <li>密钥只显示一次，当场复制保存；丢了只能删除旧密钥重新创建</li>
      <li>回到这里确认区域为{{regionLabel}}，粘贴密钥点「保存并连接」</li>
    </ol>
    <div class="garmin-controls">
      <Button @click="openExternal(loginUrl)">打开{{regionLabel}}佳明登录 ↗</Button>
      <Button type="primary" @click="openExternal(keyUrl)">打开{{regionLabel}}生成 KEY 页面 ↗</Button>
    </div>
    <Alert v-if="result" :type="result.ok?'success':'warning'" show-icon :message="result.message" class="page-alert"/>
    <div class="garmin-controls">
      <Input.Password v-model:value="apiKey" placeholder="粘贴佳明 Personal API 密钥" autocomplete="off"/>
      <Button type="primary" :loading="busy" :disabled="!apiKey.trim()" @click="connect">{{status?.hasCredentials?'更新密钥':'保存并连接'}}</Button>
    </div>
    <div class="garmin-controls">
      <Select v-model:value="syncScopeKey" style="width:170px" :options="[{value:'all',label:'全部（近3年）'},{value:'limit:5',label:'最新 5 条'},{value:'limit:10',label:'最新 10 条'},{value:'limit:20',label:'最新 20 条'},{value:'days:7',label:'最近 7 天'},{value:'days:30',label:'最近 30 天'},{value:'days:90',label:'最近 90 天'}]"/>
      <Button type="primary" :loading="syncing" :disabled="!status?.hasCredentials" @click="sync">同步运动记录</Button>
      <span v-if="syncing" class="form-note">同步中…已用 {{syncElapsed}} 秒，正在拉取{{scopeLabel}}并补齐 FIT 轨迹/采样/分圈，请勿重复点击</span>
    </div>
    <p class="form-note">同步会拉取{{scopeLabel}}运动记录并去重入库，同时补齐已有记录的指标、轨迹、采样与分圈；已保存的 FIT 会复用，下载失败会在下次同步重试。密钥最长 365 天有效，到期同步会提示更新密钥。</p>
  </div>
</template>
<style scoped>
.garmin-steps{line-height:1.9;font-size:14px;padding-left:20px}
.garmin-controls{display:flex;gap:10px;margin:14px 0;flex-wrap:wrap}
.garmin-controls .ant-input-password{flex:1;min-width:220px}
</style>
