<script setup lang="ts">
import {computed,ref} from 'vue';
import {Alert,Button,Select} from 'ant-design-vue';
import CorosSyncPanel from './CorosSyncPanel.vue';
import {corosApi} from '../../api/coros';
import type {CorosLogin} from '../../api/coros';
import type {DeviceConfig} from '../../types/device';
import {errorMessage} from '../../api/client';
const props=defineProps<{device:DeviceConfig}>();const emit=defineEmits<{(event:'updated'):void}>();
const region=ref('CN');const login=ref<CorosLogin>();const busy=ref(false);const error=ref('');const notice=ref('');const disconnected=ref(false);
const authorized=computed(()=>!disconnected.value&&(login.value?.status==='COMPLETED'||props.device.authorizationStatus==='AUTHORIZED'));
async function start(){if(busy.value)return;busy.value=true;error.value='';notice.value='';try{login.value=await corosApi.start(props.device.id,region.value);disconnected.value=false;}catch(cause){error.value=errorMessage(cause);}finally{busy.value=false;}}
async function finish(){if(!login.value||busy.value)return;busy.value=true;error.value='';try{login.value=await corosApi.finish(props.device.id,login.value.sessionId);notice.value=login.value.status==='COMPLETED'?'高驰连接成功，系统将自动同步运动记录':'请先在高驰官方页面完成授权，然后验证连接';if(login.value.status==='COMPLETED')emit('updated');}catch(cause){error.value=errorMessage(cause);}finally{busy.value=false;}}
async function disconnect(){if(busy.value)return;busy.value=true;error.value='';try{await corosApi.disconnect(props.device.id);login.value=undefined;disconnected.value=true;notice.value='本地连接已断开，已同步的运动记录仍保留';emit('updated');}catch(cause){error.value=errorMessage(cause);}finally{busy.value=false;}}
</script>
<template><div class="coros-panel"><Alert v-if="error" type="error" show-icon :message="error" class="page-alert"/><Alert v-if="notice" type="info" show-icon :message="notice" class="page-alert"/><h2>{{device.displayName}} · 高驰连接</h2><Alert :type="authorized?'success':'info'" show-icon :message="authorized?'高驰已连接，系统会自动同步你的运动记录和详情':'连接高驰账号后，系统会自动同步运动记录，无需手动导入'"/><div class="coros-controls"><Select v-model:value="region" :disabled="busy" :options="[{value:'CN',label:'账号地区：中国大陆'},{value:'EU',label:'账号地区：欧洲'},{value:'US',label:'账号地区：美国及其他'},{value:'AUTO',label:'自动选择地区'}]"/><Button :type="authorized?'default':'primary'" id="coros-authorize" :loading="busy" @click="start">{{authorized?'重新连接高驰':'连接高驰账号'}}</Button><Button v-if="authorized" :disabled="busy" danger @click="disconnect">断开连接</Button></div><div v-if="login&&login.status!=='COMPLETED'" class="panel coros-session"><p>{{login.message}}</p><div class="coros-controls"><a v-if="login.loginUrl" class="studio-button" :href="login.loginUrl" target="_blank" rel="noopener noreferrer">前往高驰官方页面登录授权 ↗</a><Button v-if="['PENDING','VERIFYING'].includes(login.status)" :loading="busy" @click="finish">已完成授权，验证连接</Button></div></div><CorosSyncPanel :device="device" :authorized="authorized"/><div class="coros-controls"><a class="studio-button" href="/activities">查看运动记录 →</a><a href="/analytics">查看跑步分析 →</a></div><p class="form-note">设备记录需先上传到 COROS App。同步、数据整理和详情补充由系统自动完成，你只需查看结果。</p></div></template>
