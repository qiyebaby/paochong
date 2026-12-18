<script setup lang="ts">
import {ref} from 'vue';
import {Alert,Button,Input,message} from 'ant-design-vue';
import {send} from '../../api/client';
import {errorMessage} from '../../api/client';
import type {DeviceConfig} from '../../types/device';
const props=defineProps<{device:DeviceConfig}>();
const apiKey=ref('');const busy=ref(false);const result=ref<{ok:boolean;message:string}>();
async function test(){
  if(!apiKey.value.trim()||busy.value)return;
  busy.value=true;result.value=undefined;
  try{
    result.value=await send<{ok:boolean;message:string}>('POST','/devices/'+props.device.id+'/garmin/test-key',{apiKey:apiKey.value.trim()});
    if(result.value.ok)message.success(result.value.message);
  }catch(cause){result.value={ok:false,message:errorMessage(cause)};}
  finally{busy.value=false;}
}
</script>
<template>
  <div class="garmin-panel">
    <h2>{{device.displayName}} · 佳明连接</h2>
    <p class="form-note">佳明官方 Personal API：用你自己账号生成的密钥，拉取你自己的运动数据（活动 JSON 与 FIT 文件）。不需要把佳明账号密码交给任何人。</p>
    <ol class="garmin-steps">
      <li>电脑浏览器登录 <a href="https://connect.garmin.com" target="_blank" rel="noopener noreferrer">Garmin Connect 网页版</a>，打开 Personal API Key 页面</li>
      <li>点 Create Key，同意条款，有效期选 365 天（到期需重新创建）</li>
      <li>密钥只显示一次，复制后粘贴到下面测试连接</li>
    </ol>
    <Alert v-if="result" :type="result.ok?'success':'warning'" show-icon :message="result.message" class="page-alert"/>
    <div class="garmin-controls">
      <Input.Password v-model:value="apiKey" placeholder="粘贴佳明 Personal API 密钥" autocomplete="off"/>
      <Button type="primary" :loading="busy" :disabled="!apiKey.trim()" @click="test">测试连接</Button>
    </div>
    <p class="form-note">当前为连接测试：密钥只用于本次验证、不保存。验证通过后，下一步接入密钥加密保存与运动记录自动同步。</p>
  </div>
</template>
<style scoped>
.garmin-steps{line-height:1.9;font-size:14px;padding-left:20px}
.garmin-controls{display:flex;gap:10px;margin:14px 0}
.garmin-controls .ant-input-password{flex:1}
</style>
