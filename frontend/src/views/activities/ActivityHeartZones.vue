<script setup lang="ts">
import {computed,ref,watch} from 'vue';
import {Empty,InputNumber,Segmented} from 'ant-design-vue';
import type {FitSample} from './overview-data';

const props=defineProps<{samples?:FitSample[];sessionMaxHeartRate?:number|null}>();
const mode=ref<'7'|'5'>('7');

function stored(key:string,fallback:number){
  const value=Number(localStorage.getItem(key));
  return Number.isFinite(value)&&value>0?value:fallback;
}
const maxHr=ref(stored('paochong.hrMax',props.sessionMaxHeartRate&&props.sessionMaxHeartRate>100?props.sessionMaxHeartRate:190));
const restHr=ref(stored('paochong.hrRest',60));
watch(maxHr,value=>{if(value)localStorage.setItem('paochong.hrMax',String(value));});
watch(restHr,value=>{if(value)localStorage.setItem('paochong.hrRest',String(value));});

// 区间边界按最大心率比例（与常见 7/5 区间划分一致），静息心率仅作记录展示
const ZONES7=[
  {name:'恢复/热身',ratio:0.73,color:'#7cc4f5'},
  {name:'轻松跑 (E)',ratio:0.83,color:'#4aa8e8'},
  {name:'马拉松配速 (M)',ratio:0.89,color:'#36a174'},
  {name:'乳酸阈值 (T)',ratio:0.92,color:'#f2c230'},
  {name:'无氧耐力 (A)',ratio:0.96,color:'#f59e0b'},
  {name:'最大摄氧 (I)',ratio:1.0,color:'#f0762b'},
  {name:'爆发力训练 (R)',ratio:Infinity,color:'#ef646f'},
];
const ZONES5=[
  {name:'恢复区',ratio:0.741,color:'#7cc4f5'},
  {name:'有氧基础区',ratio:0.806,color:'#36a174'},
  {name:'有氧动力区',ratio:0.871,color:'#f2c230'},
  {name:'无氧阈值区',ratio:0.935,color:'#f59e0b'},
  {name:'最大摄氧量区',ratio:Infinity,color:'#ef646f'},
];

const durations=computed(()=>{
  const points=(props.samples??[])
    .filter(s=>s.heartRate!=null&&s.heartRate>0&&s.timestamp)
    .map(s=>({t:Date.parse(s.timestamp!),hr:s.heartRate!}))
    .filter(s=>Number.isFinite(s.t))
    .sort((a,b)=>a.t-b.t);
  const zones=mode.value==='7'?ZONES7:ZONES5;
  const bounds=zones.map(z=>z.ratio===Infinity?Infinity:Math.round(z.ratio*maxHr.value));
  const seconds=zones.map(()=>0);
  for(let i=0;i<points.length;i++){
    const next=points[i+1];
    const span=next?Math.min(30,Math.max(0,(next.t-points[i]!.t)/1000)):1;
    const idx=bounds.findIndex(b=>points[i]!.hr<=b);
    seconds[idx<0?zones.length-1:idx]+=span;
  }
  const total=seconds.reduce((a,b)=>a+b,0);
  return zones.map((zone,i)=>({
    ...zone,
    range:i===0?'<='+bounds[0]:bounds[i]===Infinity?'>'+bounds[i-1]:bounds[i-1]+'~'+bounds[i],
    seconds:seconds[i]!,
    percent:total?seconds[i]!/total*100:0,
  }));
});
const hasData=computed(()=>durations.value.some(z=>z.seconds>0));
function clock(seconds:number){
  const v=Math.round(seconds);
  const h=Math.floor(v/3600);
  return (h?h+':'+String(Math.floor(v%3600/60)).padStart(2,'0'):Math.floor(v/60))+':'+String(v%60).padStart(2,'0');
}
</script>
<template>
<section class="zones-panel">
  <header>
    <h2>心率分区</h2>
    <Segmented v-model:value="mode" :options="[{value:'7',label:'7区间'},{value:'5',label:'5区间'}]"/>
  </header>
  <template v-if="hasData">
    <div v-for="zone in durations" :key="zone.name" class="zone-row">
      <div class="zone-name"><strong>{{zone.name}}</strong><span>{{zone.range}} bpm</span></div>
      <div class="zone-track"><div class="zone-bar" :style="{width:Math.max(zone.percent,zone.seconds?1.5:0)+'%',background:zone.color}"/></div>
      <div class="zone-value"><strong>{{zone.percent.toFixed(1)}}%</strong><span>{{clock(zone.seconds)}}</span></div>
    </div>
    <div class="zones-basis">
      <span>区间基于最大心率</span>
      <InputNumber v-model:value="maxHr" :min="120" :max="230" size="small" class="zones-input"/>
      <span>静息心率</span>
      <InputNumber v-model:value="restHr" :min="30" :max="120" size="small" class="zones-input"/>
      <span>（系统未保存个人心率设置，默认按本次最大心率估算，可修改后自动记住；占比按 FIT 采样时长计算）</span>
    </div>
  </template>
  <Empty v-else :image="Empty.PRESENTED_IMAGE_SIMPLE" description="暂无心率采样，无法计算分区"/>
</section>
</template>
<style scoped>
.zones-panel{background:var(--surface);border:1px solid var(--border);border-radius:14px;padding:22px 26px;margin-bottom:16px;min-width:0;max-width:880px}
.zones-panel header{display:flex;align-items:center;justify-content:space-between;gap:12px;flex-wrap:wrap;margin-bottom:16px}
.zones-panel h2{font-size:16px;margin:0}
.zone-row{display:grid;grid-template-columns:170px minmax(0,420px) 96px;align-items:center;gap:18px;padding:9px 0}
.zone-name{display:flex;flex-direction:column;gap:2px}
.zone-name strong{font-size:14px;font-weight:600}
.zone-name span{font-size:12px;color:var(--muted);font-variant-numeric:tabular-nums}
.zone-track{height:14px;border-radius:999px;background:var(--soft);overflow:hidden}
.zone-bar{height:100%;border-radius:999px;transition:width .35s ease}
.zone-value{text-align:right;display:flex;flex-direction:column;gap:2px;font-variant-numeric:tabular-nums}
.zone-value strong{font-size:16px}
.zone-value span{font-size:12px;color:var(--muted)}
.zones-basis{display:flex;align-items:center;gap:8px;flex-wrap:wrap;margin-top:16px;font-size:12px;color:var(--muted);line-height:1.7}
.zones-input{width:76px}
@media(max-width:640px){.zone-row{grid-template-columns:120px 1fr 76px;gap:10px}}
</style>
