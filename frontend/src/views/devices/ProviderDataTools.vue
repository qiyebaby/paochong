<script setup lang="ts">
import {ref} from 'vue';
import {Button,Modal,Select,message} from 'ant-design-vue';
import {get,send,errorMessage} from '../../api/client';
import type {DeviceConfig} from '../../types/device';
const props=defineProps<{device:DeviceConfig;showScope?:boolean}>();
const emit=defineEmits<{(e:'updated'):void;(e:'scope',v:{limit?:number;days?:number}):void}>();
const scope=ref('ALL');const deleting=ref(false);
const options=[{value:'ALL',label:'同步全部（近3年）'},{value:'L5',label:'测试：最新 5 条'},{value:'L10',label:'测试：最新 10 条'},{value:'L20',label:'测试：最新 20 条'},{value:'D7',label:'最近 7 天'},{value:'D30',label:'最近 30 天'},{value:'D90',label:'最近 90 天'}];
function change(v:string){scope.value=v;emit('scope',v.startsWith('L')?{limit:Number(v.slice(1))}:v.startsWith('D')?{days:Number(v.slice(1))}:{});}
async function remove(){
  try{
    const info=await get<{displayName:string;count:number}>('/devices/'+props.device.id+'/activities/count');
    Modal.confirm({title:'删除该来源同步的所有数据？',content:`将硬删除「${info.displayName}」同步的 ${info.count} 条运动记录及轨迹/详情，不影响其他来源，删除后重新同步可再次拉取。`,okText:'全部删除',okType:'danger',cancelText:'取消',
      onOk:async()=>{deleting.value=true;try{const r=await send<{message:string}>('DELETE','/devices/'+props.device.id+'/activities');message.success(r.message);emit('updated');}catch(c){message.error(errorMessage(c));}finally{deleting.value=false;}}});
  }catch(c){message.error(errorMessage(c));}
}
</script>
<template><div class="provider-tools">
  <Select v-if="showScope" :value="scope" :options="options" style="width:190px" @change="(v:any)=>change(String(v))"/>
  <Button danger :loading="deleting" @click="remove">删除该来源同步的所有数据</Button>
</div></template>
<style scoped>.provider-tools{display:flex;gap:10px;flex-wrap:wrap;align-items:center;margin:10px 0}</style>
