<script setup lang="ts">
import {computed,onBeforeUnmount,onMounted,ref,watch} from 'vue';
import {Alert,Button,QRCode,message} from 'ant-design-vue';
import {send,get,errorMessage} from '../../api/client';
import type {DeviceConfig} from '../../types/device';
import SyncScopeSelect from './SyncScopeSelect.vue';
import SyncProgress from './SyncProgress.vue';
import {DEFAULT_SYNC_SCOPE,syncScopeLabel,syncScopePayload} from './sync-scope';
const props=defineProps<{device:DeviceConfig}>();
const emit=defineEmits<{(e:'updated'):void}>();
const status=ref<{authorizationStatus:string;accountLabel:string;hasCredentials:boolean}>();
const qr=ref('');const loginUrl=ref('');const sessionId=ref('');const qrMessage=ref('');const busy=ref(false);const syncing=ref(false);
const result=ref<{ok:boolean;message:string}>();watch(result,value=>{if(value){if(value.ok)message.success(value.message);else message.warning(value.message);result.value=undefined;}});
const syncScopeKey=ref(DEFAULT_SYNC_SCOPE);const scopeLabel=computed(()=>syncScopeLabel(syncScopeKey.value));
let timer:ReturnType<typeof setInterval>|undefined;
async function loadStatus(){
  try{status.value=await get('/devices/'+props.device.id+'/xiaomi/status');}
  catch(cause){result.value={ok:false,message:errorMessage(cause)};}
}
function stopPoll(){if(timer){clearInterval(timer);timer=undefined;}}
async function startQr(){
  if(busy.value)return;
  busy.value=true;result.value=undefined;qr.value='';stopPoll();
  try{
    const data=await send<{sessionId:string;qr:string;loginUrl?:string;message:string}>('POST','/devices/'+props.device.id+'/xiaomi/qr',{});
    sessionId.value=data.sessionId;qr.value=data.qr;loginUrl.value=data.loginUrl||data.qr;qrMessage.value=data.message;
    timer=setInterval(async()=>{
      try{
        const state=await get<{status:string;message:string}>('/devices/'+props.device.id+'/xiaomi/qr/'+sessionId.value);
        qrMessage.value=state.message;
        if(state.status==='AUTHORIZED'){stopPoll();qr.value='';message.success(state.message);await loadStatus();emit('updated');}
        else if(state.status==='EXPIRED'){stopPoll();qrMessage.value='二维码已过期，正在自动刷新…';startQr();}
        else if(state.status==='FAILED'){stopPoll();result.value={ok:false,message:state.message};}
      }catch{/* 轮询失败下次再试 */}
    },2000);
  }catch(cause){result.value={ok:false,message:errorMessage(cause)};}
  finally{busy.value=false;}
}
async function sync(){
  if(syncing.value)return;
  syncing.value=true;result.value=undefined;
  try{
    const data=await send<{message:string}>('POST','/devices/'+props.device.id+'/xiaomi/sync',syncScopePayload(syncScopeKey.value), {timeout:180000});
    result.value={ok:true,message:data.message};
    await loadStatus();emit('updated');
  }catch(cause){result.value={ok:false,message:errorMessage(cause)};await loadStatus();}
  finally{syncing.value=false;}
}
function openLogin(){if(loginUrl.value)window.open(loginUrl.value,"_blank");}
onMounted(loadStatus);
onBeforeUnmount(stopPoll);
</script>
<template>
  <div class="xiaomi-panel">
    <h2>{{device.displayName}} · 小米连接 / 同步</h2>
    <Alert type="warning" show-icon class="page-alert"
      message="实验功能（非官方）：小米未向个人开放官方 API，这里通过扫码登录读取你自己账号的运动记录。协议可能被小米变更而失效，失效时重新扫码或改用文件导入。账号密码不会经过跑虫，登录凭证加密保存在本机。" />
    <p class="form-note" v-if="status?.hasCredentials">
      已连接{{status.accountLabel?'：'+status.accountLabel:''}}<span v-if="status.authorizationStatus==='EXPIRED'">（登录已失效，请重新扫码）</span>
    </p>
    <p class="form-note" v-else>尚未连接。点击下方按钮生成二维码，用小米账号扫码确认：请用小米手机「设置 → 小米账号」右上角的扫一扫，或小米商城 App 扫码确认。不要用小米运动健康扫一扫（只能绑设备，会提示不支持的二维码），不要用米家添加设备扫码，也不要用系统相机扫。</p>
    <div v-if="qr" class="xiaomi-qr">
      <QRCode :value="qr" :size="220"/>
      <p class="form-note">{{qrMessage}}</p><Button type="primary" @click="openLogin">在浏览器打开登录页（推荐）</Button><p class="form-note">新标签打开小米账号登录页，登录确认后这里会自动完成连接，无需扫码。</p>
    </div>
    <div class="xiaomi-controls">
      <Button :loading="busy" @click="startQr">{{status?.hasCredentials?'重新扫码连接':'扫码连接小米账号'}}</Button>
      <SyncScopeSelect v-model="syncScopeKey" :disabled="syncing"/>
      <Button type="primary" :loading="syncing" :disabled="!status?.hasCredentials" @click="sync">{{syncing?'同步中…':'同步运动记录'}}</Button>
    </div>
    <SyncProgress :active="syncing" :label="scopeLabel"/>
    <p class="form-note">同步会拉取{{scopeLabel}}运动记录并去重入库（默认最近 90 天，可在上方下拉选择范围）。详情采样与 GPS 轨迹暂未接入，先同步距离、时长、心率、卡路里等概要数据。</p>
  </div>
</template>
<style scoped>
.xiaomi-qr{display:flex;flex-direction:column;align-items:center;gap:8px;margin:16px 0}
.xiaomi-controls{display:flex;gap:10px;margin:14px 0;flex-wrap:wrap}
</style>
