<script setup lang="ts">
import {computed,onMounted,ref} from 'vue';
import {Alert,Button,Input,message,Radio} from 'ant-design-vue';
import {send,get,errorMessage} from '../../api/client';
import type {DeviceConfig} from '../../types/device';
import ProviderDataTools from './ProviderDataTools.vue';
const syncScope=ref<{limit?:number;days?:number}>({});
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
  syncing.value=true;result.value=undefined;
  try{
    const data=await send<{message:string}>('POST','/devices/'+props.device.id+'/garmin/sync',syncScope.value,{timeout:600000});
    result.value={ok:true,message:data.message};message.success('佳明同步完成');emit('updated');
    const data=await send<{message:string;status:string}>('POST','/devices/'+props.device.id+'/garmin/sync',{},{timeout:600000});
    result.value={ok:data.status!=='PARTIAL',message:data.message};
    if(result.value.ok)message.success('佳明同步完成');else message.warning('部分数据待补齐，请查看同步结果');emit('updated');
  }catch(cause){result.value={ok:false,message:errorMessage(cause)};await loadStatus();}
  finally{syncing.value=false;}
}
onMounted(loadStatus);
</script>
<template>
  <div class="garmin-panel">
    <h2>{{device.displayName}} · 佳明连接 / 同步</h2>
    <p class="form-note">佳明官方 Personal API：用你自己账号生成的密钥拉取运动数据（活动记录与 FIT 轨迹）。不需要把佳明账号密码交给任何人，密钥加密保存在本机。</p>
    <p class="form-note" v-if="status?.hasCredentials">已连接{{status.accountLabel?'：'+status.accountLabel:''}}<span v-if="status.authorizationStatus==='EXPIRED'">（密钥已失效，请重新创建密钥后在下方更新）</span></p>
    <ol class="garmin-steps">
      <li>电脑浏览器登录佳明网页版（中国区 connect.garmin.cn / 全球 connect.garmin.com），打开 Personal API Key 页面</li>
      <li>点 Create Key，同意条款，有效期选 365 天（到期需重新创建并更新）</li>
      <li>密钥只显示一次，复制后选择对应区域粘贴保存</li>
    </ol>
    <Alert v-if="result" :type="result.ok?'success':'warning'" show-icon :message="result.message" class="page-alert"/>
    <div class="garmin-controls">
      <Radio.Group v-model:value="region">
        <Radio.Button value="CN">中国区</Radio.Button>
        <Radio.Button value="GLOBAL">全球</Radio.Button>
      </Radio.Group>
    </div>
    <div class="garmin-controls">
      <Input.Password v-model:value="apiKey" placeholder="粘贴佳明 Personal API 密钥" autocomplete="off"/>
      <Button type="primary" :loading="busy" :disabled="!apiKey.trim()" @click="connect">{{status?.hasCredentials?'更新密钥':'保存并连接'}}</Button>
    </div>
    <div class="garmin-controls">
      <Button type="primary" :loading="syncing" :disabled="!status?.hasCredentials" @click="sync">同步运动记录</Button><ProviderDataTools :device="device" show-scope @scope="(v:any)=>syncScope=v" @updated="emit('updated')"/>
    </div>
    <p class="form-note">同步会拉取近 3 年运动记录并去重入库，同时补齐已有记录的指标、轨迹、采样与分圈；已保存的 FIT 会复用，下载失败会在下次同步重试。密钥最长 365 天有效，到期同步会提示更新密钥。</p>
  </div>
</template>
<style scoped>
.garmin-steps{line-height:1.9;font-size:14px;padding-left:20px}
.garmin-controls{display:flex;gap:10px;margin:14px 0;flex-wrap:wrap}
.garmin-controls .ant-input-password{flex:1;min-width:220px}
</style>
