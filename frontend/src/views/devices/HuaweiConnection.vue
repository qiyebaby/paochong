<script setup lang="ts">
import {computed,onMounted,ref,watch} from 'vue';
import {Alert,Button,Input,QRCode,message} from 'ant-design-vue';
import {send,get,errorMessage} from '../../api/client';
import type {DeviceConfig} from '../../types/device';
import SyncScopeSelect from './SyncScopeSelect.vue';
import {DEFAULT_SYNC_SCOPE,syncScopeLabel,syncScopePayload} from './sync-scope';
const props=defineProps<{device:DeviceConfig}>();
const emit=defineEmits<{(e:'updated'):void}>();
const status=ref<{authorizationStatus:string;accountLabel:string;hasCredentials:boolean}>();
const authUrl=ref('');const answer=ref('');const busy=ref(false);const connecting=ref(false);const syncing=ref(false);
const result=ref<{ok:boolean;message:string}>();watch(result,value=>{if(value){if(value.ok)message.success(value.message);else message.warning(value.message);result.value=undefined;}});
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
onMounted(loadStatus);
</script>
<template>
  <div class="huawei-panel">
    <h2>{{device.displayName}} · 华为连接 / 同步</h2>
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
      <Button type="primary" :loading="syncing" :disabled="!status?.hasCredentials||!device.enabled" @click="sync">同步运动记录</Button>
      <span v-if="!device.enabled" class="form-note">华为不是当前数据来源，启用后才能同步</span>
    </div>
    <p class="form-note">同步会拉取{{scopeLabel}}运动记录并去重入库（默认最近 90 天，可在上方下拉选择范围）。先同步距离、时长、心率、步频、卡路里等概要数据，轨迹与详情采样暂未接入。</p>
  </div>
</template>
<style scoped>
.steps{margin:12px 0;padding-left:20px;line-height:1.9}
.huawei-controls{display:flex;gap:10px;margin:14px 0;flex-wrap:wrap}
.auth-qr{display:flex;flex-direction:column;align-items:flex-start;gap:10px;margin:14px 0}
</style>
