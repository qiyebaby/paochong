<script setup lang="ts">
import {onMounted,ref} from 'vue';
import {Alert,Button,Input,message} from 'ant-design-vue';
import {send,get,errorMessage} from '../../api/client';
import type {DeviceConfig} from '../../types/device';
const props=defineProps<{device:DeviceConfig}>();
const emit=defineEmits<{(e:'updated'):void}>();
const status=ref<{authorizationStatus:string;accountLabel:string;hasCredentials:boolean}>();
const authUrl=ref('');const answer=ref('');const busy=ref(false);const connecting=ref(false);const syncing=ref(false);
const result=ref<{ok:boolean;message:string}>();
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
async function connect(){
  if(connecting.value||!answer.value.trim())return;
  connecting.value=true;result.value=undefined;
  try{
    const data=await send<{message:string}>('POST','/devices/'+props.device.id+'/huawei/connect',{answer:answer.value.trim()});
    answer.value='';result.value={ok:true,message:data.message};message.success(data.message);
    await loadStatus();emit('updated');
  }catch(cause){result.value={ok:false,message:errorMessage(cause)};}
  finally{connecting.value=false;}
}
async function sync(){
  if(syncing.value)return;
  syncing.value=true;result.value=undefined;
  try{
    const data=await send<{message:string}>('POST','/devices/'+props.device.id+'/huawei/sync',{}, {timeout:300000});
    result.value={ok:true,message:data.message};message.success(data.message);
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
    <ol class="steps">
      <li>点击下方按钮，在新标签打开华为账号授权页，登录并同意授权。</li>
      <li>同意后浏览器会跳转到一个打不开的地址（hms://redirect_url?code=...），这是正常的。</li>
      <li>复制地址栏的完整链接，粘贴到下面输入框，点「完成连接」。授权码有效期短，请尽快粘贴。</li>
    </ol>
    <Alert v-if="result" :type="result.ok?'success':'warning'" show-icon :message="result.message" class="page-alert"/>
    <div class="huawei-controls">
      <Button :loading="busy" @click="genUrl">{{status?.hasCredentials?'重新授权连接':'生成授权链接并打开'}}</Button>
    </div>
    <p v-if="authUrl" class="form-note">没自动打开时，可复制链接到浏览器打开：<span style="word-break:break-all">{{authUrl}}</span></p>
    <Input.TextArea v-model:value="answer" :rows="3" placeholder="粘贴授权后地址栏的完整链接（hms://redirect_url?code=...）"/>
    <div class="huawei-controls">
      <Button type="primary" :loading="connecting" :disabled="!answer.trim()" @click="connect">完成连接</Button>
      <Button type="primary" :loading="syncing" :disabled="!status?.hasCredentials" @click="sync">同步运动记录</Button>
    </div>
    <p class="form-note">同步会一次性拉取近 3 年运动记录并去重入库，之后每次点击增量补齐。先同步距离、时长、心率、步频、卡路里等概要数据，轨迹与详情采样暂未接入。</p>
  </div>
</template>
<style scoped>
.steps{margin:12px 0;padding-left:20px;line-height:1.9}
.huawei-controls{display:flex;gap:10px;margin:14px 0;flex-wrap:wrap}
</style>
