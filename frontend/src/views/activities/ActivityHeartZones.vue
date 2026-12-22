<script setup lang="ts">
import {computed,onMounted,ref,watch} from 'vue';
import {Empty} from 'ant-design-vue';
import {heartRateZoneApi,type HeartRateZones} from '../../api/hrzones';

// 分区边界与时长统计由后端统一引擎计算（LTHR/HRR/HRMAX/年龄估算），前端只展示。
// 本人详情按 activityId 拉取；共享详情由后端用记录主人参数算好后传入 zones。
const props=defineProps<{activityId?:string;zones?:HeartRateZones|null;ownerNickname?:string}>();
const fetched=ref<HeartRateZones|null>(null);
const error=ref('');
async function load(){
  if(props.zones!==undefined||!props.activityId)return;
  try{fetched.value=await heartRateZoneApi.forActivity(props.activityId);error.value='';}
  catch{fetched.value=null;error.value='心率分区暂时无法读取';}
}
onMounted(load);
watch(()=>props.activityId,load);
const data=computed(()=>props.zones!==undefined?props.zones:fetched.value);
const COLORS=['#7cc4f5','#4aa8e8','#31b2dd','#36a174','#f2c230','#f59e0b','#ef646f'];
function color(count:number,index:number){
  const palette=count===5?['#7cc4f5','#36a174','#f2c230','#f59e0b','#ef646f']
    :count===6?['#4aa8e8','#31b2dd','#36a174','#f2c230','#f0762b','#ef646f']:COLORS;
  return palette[index]??'#999';
}
function range(zone:{minHeartRate:number|null;maxHeartRate:number|null}){
  if(zone.minHeartRate==null)return '≤'+zone.maxHeartRate;
  if(zone.maxHeartRate==null)return '≥'+zone.minHeartRate;
  return zone.minHeartRate+'~'+zone.maxHeartRate;
}
const hasData=computed(()=>!!data.value?.available&&data.value.validSeconds>0);
const sourceLabel=computed(()=>{
  const src=data.value?.source;
  return src==='AGE_ESTIMATE'?'年龄公式估算':src==='COROS'?'设备资料':src==='USER'?'个人资料':src??'';
});
function clock(seconds:number){
  const v=Math.round(seconds);
  const h=Math.floor(v/3600);
  return (h?h+':'+String(Math.floor(v%3600/60)).padStart(2,'0'):Math.floor(v/60))+':'+String(v%60).padStart(2,'0');
}
</script>
<template>
<section class="zones-panel">
  <header><h2>心率分区</h2></header>
  <template v-if="data?.available">
    <div class="zones-columns">
      <div v-for="set in data.sets" :key="set.zoneCount" class="zones-column">
        <h3>{{set.zoneCount}} 区间{{set.zoneCount===6?'（高驰）':''}}</h3>
        <div v-for="(zone,i) in set.zones" :key="zone.name" class="zone-row">
          <div class="zone-name"><strong>{{zone.name}}</strong><span>{{range(zone)}} bpm</span></div>
          <div class="zone-track"><div class="zone-bar" :style="{width:Math.max(zone.percent,zone.seconds?1.5:0)+'%',background:color(set.zoneCount,i)}"/></div>
          <div class="zone-value"><strong>{{zone.percent.toFixed(1)}}%</strong><span>{{clock(zone.seconds)}}</span></div>
        </div>
      </div>
    </div>
    <div class="zones-basis">
      <span>本次分区基于{{ownerNickname?ownerNickname+'的':''}}心率参数计算：<template v-if="data.maxHeartRate">最大心率 {{data.maxHeartRate}} bpm</template><template v-if="data.restingHeartRate">，静息心率 {{data.restingHeartRate}} bpm</template><template v-if="data.lactateThresholdHeartRate">，乳酸阈值心率 {{data.lactateThresholdHeartRate}} bpm</template>；当前模型：{{data.modelLabel}}；参数来源：{{sourceLabel}}。</span>
      <span v-if="data.source==='AGE_ESTIMATE'">最大心率为年龄公式估算值，当前心率分区仅供训练参考，在个人资料填写最大/静息/乳酸阈值心率后自动按你的数值计算。</span>
      <span v-if="!hasData">暂无心率采样，仅显示分区边界。</span>
      <span>占比按 FIT 采样相邻时间差累计，暂停与长间隔不计入。</span>
    </div>
  </template>
  <Empty v-else :image="Empty.PRESENTED_IMAGE_SIMPLE" :description="error||data?.message||'暂无心率采样，无法计算分区'"/>
</section>
</template>
<style scoped>
.zones-panel{background:var(--surface);border:1px solid var(--border);border-radius:14px;padding:22px 26px;margin-bottom:16px;min-width:0}
.zones-panel header{margin-bottom:8px}
.zones-panel h2{font-size:16px;margin:0}
.zones-columns{display:grid;grid-template-columns:1fr 1fr 1fr;gap:0}
.zones-column{padding:0 28px;min-width:0}
.zones-column:first-child{padding-left:0}
.zones-column:last-child{padding-right:0}
.zones-column+.zones-column{border-left:1px solid var(--border)}
.zones-column h3{font-size:14px;margin:10px 0 6px;color:var(--muted)}
.zone-row{display:grid;grid-template-columns:118px minmax(0,1fr) 72px;align-items:center;gap:12px;padding:8px 0}
.zone-name{display:flex;flex-direction:column;gap:2px}
.zone-name strong{font-size:14px;font-weight:600}
.zone-name span{font-size:12px;color:var(--muted);font-variant-numeric:tabular-nums}
.zone-track{height:14px;border-radius:999px;background:var(--soft);overflow:hidden}
.zone-bar{height:100%;border-radius:999px;transition:width .35s ease}
.zone-value{text-align:right;display:flex;flex-direction:column;gap:2px;font-variant-numeric:tabular-nums}
.zone-value strong{font-size:16px}
.zone-value span{font-size:12px;color:var(--muted)}
.zones-basis{display:flex;gap:8px;flex-wrap:wrap;margin-top:16px;font-size:12px;color:var(--muted);line-height:1.7}
@media(max-width:1200px){.zones-columns{grid-template-columns:1fr}.zones-column{padding:0}.zones-column+.zones-column{border-left:0;border-top:1px solid var(--border);margin-top:12px;padding-top:4px}}
@media(max-width:640px){.zone-row{grid-template-columns:118px 1fr 72px;gap:10px}}
</style>
