<script setup lang="ts">
import {computed,onMounted,ref} from 'vue';
import {Empty} from 'ant-design-vue';
import type {FitSample} from './overview-data';
import {profileApi} from '../../api/profile';

const props=defineProps<{samples?:FitSample[];sessionMaxHeartRate?:number|null;ownerMaxHeartRate?:number|null;ownerRestingHeartRate?:number|null;ownerNickname?:string}>();
const profileMaxHr=ref<number|null>(null);
const profileRestHr=ref<number|null>(null);
const profileLoaded=ref(false);
const sharedOwner=computed(()=>props.ownerNickname!==undefined||props.ownerMaxHeartRate!==undefined);
onMounted(async()=>{if(sharedOwner.value){profileLoaded.value=true;return;}try{const profile=await profileApi.get();profileMaxHr.value=profile.maxHeartRate;profileRestHr.value=profile.restingHeartRate;}catch{/* 读取失败时用估算值 */}finally{profileLoaded.value=true;}});
const maxHr=computed(()=>props.ownerMaxHeartRate??profileMaxHr.value??(props.sessionMaxHeartRate&&props.sessionMaxHeartRate>100?props.sessionMaxHeartRate:190));
const restHr=computed(()=>props.ownerRestingHeartRate??profileRestHr.value??60);
const fromProfile=computed(()=>props.ownerMaxHeartRate!=null||profileMaxHr.value!=null);

// 区间边界按最大心率比例（与常见 7/5 区间划分一致）
const ZONES7=[
  {name:'恢复/热身',ratio:0.73,color:'#7cc4f5'},
  {name:'轻松跑 (E)',ratio:0.83,color:'#4aa8e8'},
  {name:'马拉松配速 (M)',ratio:0.89,color:'#36a174'},
  {name:'乳酸阈值 (T)',ratio:0.92,color:'#f2c230'},
  {name:'无氧耐力 (A)',ratio:0.96,color:'#f59e0b'},
  {name:'最大摄氧 (I)',ratio:1.0,color:'#f0762b'},
  {name:'爆发力训练 (R)',ratio:Infinity,color:'#ef646f'},
];
// 高驰 6 分区（心率版，名称与高驰一致，边界按最大心率比例）
const ZONES6=[
  {name:'积极恢复区',ratio:0.79,color:'#4aa8e8'},
  {name:'有氧耐力区',ratio:0.89,color:'#31b2dd'},
  {name:'有氧动力区',ratio:0.93,color:'#36a174'},
  {name:'乳酸阈区',ratio:0.96,color:'#f2c230'},
  {name:'速度耐力区',ratio:1.0,color:'#f0762b'},
  {name:'无氧动力区',ratio:Infinity,color:'#ef646f'},
];
const ZONES5=[
  {name:'恢复区',ratio:0.741,color:'#7cc4f5'},
  {name:'有氧基础区',ratio:0.806,color:'#36a174'},
  {name:'有氧动力区',ratio:0.871,color:'#f2c230'},
  {name:'无氧阈值区',ratio:0.935,color:'#f59e0b'},
  {name:'最大摄氧量区',ratio:Infinity,color:'#ef646f'},
];

const points=computed(()=>(props.samples??[])
  .filter(s=>s.heartRate!=null&&s.heartRate>0&&s.timestamp)
  .map(s=>({t:Date.parse(s.timestamp!),hr:s.heartRate!}))
  .filter(s=>Number.isFinite(s.t))
  .sort((a,b)=>a.t-b.t));

function durations(zones:typeof ZONES7){
  const bounds=zones.map(z=>z.ratio===Infinity?Infinity:Math.round(z.ratio*maxHr.value));
  const seconds=zones.map(()=>0);
  const list=points.value;
  for(let i=0;i<list.length;i++){
    const next=list[i+1];
    const span=next?Math.min(30,Math.max(0,(next.t-list[i]!.t)/1000)):1;
    const idx=bounds.findIndex(b=>list[i]!.hr<=b);
    seconds[idx<0?zones.length-1:idx]+=span;
  }
  const total=seconds.reduce((a,b)=>a+b,0);
  const raw=zones.map((_,i)=>total?seconds[i]!/total*100:0);
  const floored=raw.map(v=>Math.floor(v*10)/10);
  let remain=Math.round((100-floored.reduce((a,b)=>a+b,0))*10);
  const order=raw.map((v,i)=>({i,frac:v*10-Math.floor(v*10)})).sort((a,b)=>b.frac-a.frac);
  for(const o of order){if(remain<=0)break;floored[o.i]=Math.round((floored[o.i]+0.1)*10)/10;remain--;}
  return zones.map((zone,i)=>({
    ...zone,
    range:i===0?'≤'+bounds[0]:bounds[i]===Infinity?'≥'+(bounds[i-1]+1):(bounds[i-1]+1)+'~'+bounds[i],
    seconds:seconds[i]!,
    percent:total?floored[i]!:0,
  }));
}
const zones7=computed(()=>durations(ZONES7));
const zones5=computed(()=>durations(ZONES5));
const zones6=computed(()=>durations(ZONES6));
const hasData=computed(()=>zones7.value.some(z=>z.seconds>0));
function clock(seconds:number){
  const v=Math.round(seconds);
  const h=Math.floor(v/3600);
  return (h?h+':'+String(Math.floor(v%3600/60)).padStart(2,'0'):Math.floor(v/60))+':'+String(v%60).padStart(2,'0');
}
</script>
<template>
<section class="zones-panel">
  <header><h2>心率分区</h2></header>
  <template v-if="hasData">
    <div class="zones-columns">
      <div class="zones-column">
        <h3>5 区间</h3>
        <div v-for="zone in zones5" :key="zone.name" class="zone-row">
          <div class="zone-name"><strong>{{zone.name}}</strong><span>{{zone.range}} bpm</span></div>
          <div class="zone-track"><div class="zone-bar" :style="{width:Math.max(zone.percent,zone.seconds?1.5:0)+'%',background:zone.color}"/></div>
          <div class="zone-value"><strong>{{zone.percent.toFixed(1)}}%</strong><span>{{clock(zone.seconds)}}</span></div>
        </div>
      </div>
      <div class="zones-column">
        <h3>6 区间（高驰）</h3>
        <div v-for="zone in zones6" :key="zone.name" class="zone-row">
          <div class="zone-name"><strong>{{zone.name}}</strong><span>{{zone.range}} bpm</span></div>
          <div class="zone-track"><div class="zone-bar" :style="{width:Math.max(zone.percent,zone.seconds?1.5:0)+'%',background:zone.color}"/></div>
          <div class="zone-value"><strong>{{zone.percent.toFixed(1)}}%</strong><span>{{clock(zone.seconds)}}</span></div>
        </div>
      </div>
      <div class="zones-column">
        <h3>7 区间</h3>
        <div v-for="zone in zones7" :key="zone.name" class="zone-row">
          <div class="zone-name"><strong>{{zone.name}}</strong><span>{{zone.range}} bpm</span></div>
          <div class="zone-track"><div class="zone-bar" :style="{width:Math.max(zone.percent,zone.seconds?1.5:0)+'%',background:zone.color}"/></div>
          <div class="zone-value"><strong>{{zone.percent.toFixed(1)}}%</strong><span>{{clock(zone.seconds)}}</span></div>
        </div>
      </div>
    </div>
    <div class="zones-basis">
      <span v-if="ownerNickname&&fromProfile">本次区间基于{{ownerNickname}}的心率：最大心率 {{maxHr}}，静息心率 {{restHr}}（对方个人资料）</span>
      <span v-else-if="ownerNickname">本次区间基于：最大心率 {{maxHr}}（对方个人资料未填写，按本次活动估算），静息心率 {{restHr}}。</span>
      <span v-else-if="fromProfile">本次区间基于：最大心率 {{maxHr}}，静息心率 {{restHr}}（个人资料）</span>
      <span v-else>本次区间基于：最大心率 {{maxHr}}（{{profileLoaded?'个人资料未填写，按本次活动估算':'读取个人资料中'}}），静息心率 {{restHr}}。在个人资料中填写最大/静息心率后自动按你的数值计算。</span>
      <span>占比按 FIT 采样时长计算，合计可能与总用时差 1~2 秒（采样取整）。6 区间为高驰心率分区（积极恢复→无氧动力），边界按最大心率比例划分。</span>
    </div>
  </template>
  <Empty v-else :image="Empty.PRESENTED_IMAGE_SIMPLE" description="暂无心率采样，无法计算分区"/>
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
