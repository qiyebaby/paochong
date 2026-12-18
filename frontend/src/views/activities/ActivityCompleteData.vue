<script setup lang="ts">
import {computed,onMounted,ref} from 'vue';
import {Alert,Button,Empty,Spin,message} from 'ant-design-vue';
import {corosDetailApi,type CorosDetail} from '../../api/coros-detail';
import {garminDetailApi} from '../../api/garmin-detail';
import {errorMessage} from '../../api/client';
import type {Activity} from '../../types/activity';

const props=defineProps<{activity:Activity}>();
const detail=ref<CorosDetail>();const loading=ref(false);const error=ref('');
const isCoros=computed(()=>props.activity.providerCode==='COROS');
const isDevice=computed(()=>isCoros.value||props.activity.providerCode==='GARMIN');
const sourceName=computed(()=>isCoros.value?'高驰':'佳明');
const rawJson=computed(()=>isDevice.value?JSON.stringify(detail.value?.raw??{},null,2):JSON.stringify(props.activity,null,2));
const fitUrl=computed(()=>'/api/activities/'+props.activity.id+'/fit');
const fitLink=computed(()=>window.location.origin+fitUrl.value);

async function load(){
  if(!isDevice.value||loading.value)return;
  loading.value=true;error.value='';
  try{detail.value=await (isCoros.value?corosDetailApi:garminDetailApi).get(String(props.activity.id));}
  catch(cause){error.value=errorMessage(cause);}
  finally{loading.value=false;}
}
onMounted(load);

function downloadJson(){
  const url=URL.createObjectURL(new Blob([rawJson.value],{type:'application/json'}));
  const link=document.createElement('a');
  link.href=url;link.download=(isDevice.value?props.activity.providerCode+'_':'activity_')+props.activity.id+'_原始数据.json';link.click();
  URL.revokeObjectURL(url);
}
async function copyText(text:string,label:string){
  try{await navigator.clipboard.writeText(text);message.success(label+'已复制');}
  catch{
    const area=document.createElement('textarea');area.value=text;document.body.appendChild(area);
    area.select();document.execCommand('copy');area.remove();message.success(label+'已复制');
  }
}
</script>
<template>
<section class="complete-panel">
  <h2>完整数据</h2>
  <Alert v-if="error" type="error" show-icon :message="error" class="complete-alert"/>
  <Spin :spinning="loading">
    <div class="complete-group">
      <div class="complete-text">
        <strong>原始数据 JSON</strong>
        <p>{{isDevice?sourceName+(isCoros?'官方详情与分圈的原始返回数据':'活动原始数据与 FIT 汇总'):'本条运动记录的原始数据'}}{{detail?.fetchedAt?'，更新于 '+new Date(detail.fetchedAt).toLocaleString('zh-CN'):''}}。</p>
      </div>
      <div class="complete-actions">
        <Button :disabled="isDevice&&(!detail||detail.status==='NOT_FETCHED')" @click="downloadJson">下载 JSON</Button>
        <Button :disabled="isDevice&&(!detail||detail.status==='NOT_FETCHED')" @click="copyText(rawJson,'原始数据 JSON ')">复制 JSON</Button>
      </div>
    </div>
    <div v-if="isDevice" class="complete-group">
      <div class="complete-text">
        <strong>FIT 文件</strong>
        <p>{{detail?.fitCached?'设备同步保存的原始 FIT 文件，可导入其他运动平台。':isCoros?'原始 FIT 正在由设备同步任务补齐，或此运动暂不提供 FIT。':'可在佳明连接中同步补齐原始 FIT，或此运动暂不提供 FIT。'}}</p>
      </div>
      <div class="complete-actions">
        <Button :disabled="!detail?.fitCached" :href="fitUrl">下载 FIT</Button>
        <Button :disabled="!detail?.fitCached" @click="copyText(fitLink,'FIT 下载链接 ')">复制下载链接</Button>
      </div>
    </div>
    <Empty v-if="isDevice&&!loading&&(!detail||detail.status==='NOT_FETCHED')&&!error" :image="Empty.PRESENTED_IMAGE_SIMPLE" description="暂无完整数据"/>
  </Spin>
</section>
</template>
<style scoped>
.complete-panel{background:var(--surface);border:1px solid var(--border);border-radius:12px;padding:20px;margin-bottom:16px;min-width:0}
.complete-panel h2{font-size:16px;margin:0 0 6px}
.complete-alert{margin-bottom:12px}
.complete-group{display:flex;align-items:center;justify-content:space-between;gap:16px;flex-wrap:wrap;padding:16px 0;border-top:1px solid var(--border)}
.complete-group:first-of-type{border-top:0}
.complete-text strong{font-size:14px}
.complete-text p{font-size:12px;color:var(--muted);margin:4px 0 0;line-height:1.7}
.complete-actions{display:flex;gap:8px;flex-shrink:0}
</style>
