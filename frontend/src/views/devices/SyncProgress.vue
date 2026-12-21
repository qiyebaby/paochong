<script setup lang="ts">
import {computed,onBeforeUnmount,ref,watch} from 'vue';
const props=defineProps<{active:boolean;label?:string}>();
const elapsed=ref(0);let timer:ReturnType<typeof setInterval>|undefined;
watch(()=>props.active,on=>{if(on){elapsed.value=0;timer=setInterval(()=>elapsed.value++,1000);}else if(timer){clearInterval(timer);timer=undefined;}},{immediate:true});
onBeforeUnmount(()=>{if(timer)clearInterval(timer);});
const stage=computed(()=>elapsed.value<5?'正在连接服务…':elapsed.value<20?'正在拉取运动记录…':'正在补齐详情与轨迹…');
</script>
<template>
  <div v-if="active" class="sync-progress" role="status">
    <div class="sync-progress-bar"><span/></div>
    <span class="form-note">同步中…{{stage}}{{label?'（'+label+'）':''}}已用 {{elapsed}} 秒，请勿重复点击</span>
  </div>
</template>
<style scoped>
.sync-progress{display:flex;align-items:center;gap:10px;margin:8px 0;flex-wrap:wrap}
.sync-progress-bar{width:180px;height:6px;border-radius:3px;background:var(--soft,#eef2f7);overflow:hidden}
.sync-progress-bar span{display:block;width:40%;height:100%;border-radius:3px;background:var(--accent,var(--blue,#1677ff));animation:sync-slide 1.2s ease-in-out infinite alternate}
@keyframes sync-slide{from{transform:translateX(-60%)}to{transform:translateX(210%)}}
</style>
