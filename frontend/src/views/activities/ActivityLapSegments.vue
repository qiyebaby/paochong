<script setup lang="ts">
import {computed,ref} from 'vue';
import {Empty,Segmented,Select} from 'ant-design-vue';
import type {CorosDetail} from '../../api/coros-detail';
import {lapSeries,type FitSample} from './overview-data';
import {pace as formatPace} from './format';

const props=defineProps<{samples?:FitSample[];detail?:CorosDetail}>();
const view=ref<'bar'|'table'>('bar');
const segmentKm=ref(1);

interface Segment{index:number;distanceM:number;seconds:number|null;pace:number|null;heartRate:number|null;cadence:number|null;strideCm:number|null;partial:boolean}

function average(values:(number|null|undefined)[]):number|null{
  const valid=values.filter((v):v is number=>v!=null&&Number.isFinite(v)&&v>0);
  return valid.length?valid.reduce((a,b)=>a+b,0)/valid.length:null;
}
// FIT cadence is rpm (one foot); convert to spm when it looks like rpm.
function spm(value:number|null):number|null{return value==null?null:value<=120?value*2:value;}

const sampleSegments=computed<Segment[]>(()=>{
  const points=(props.samples??[])
    .filter(s=>s.distanceM!=null&&Number.isFinite(s.distanceM)&&s.timestamp)
    .map(s=>({d:s.distanceM!,t:Date.parse(s.timestamp!),hr:s.heartRate,cad:s.cadence}))
    .filter(s=>Number.isFinite(s.t))
    .sort((a,b)=>a.d-b.d);
  if(points.length<2)return [];
  const base=points[0]!.d,total=points[points.length-1]!.d-base;
  if(total<100)return [];
  const step=segmentKm.value*1000;
  const timeAt=(dist:number):number=>{
    const target=base+dist;
    for(let i=1;i<points.length;i++){
      if(points[i]!.d>=target){
        const prev=points[i-1]!,cur=points[i]!;
        const span=cur.d-prev.d;
        return span>0?prev.t+(cur.t-prev.t)*(target-prev.d)/span:cur.t;
      }
    }
    return points[points.length-1]!.t;
  };
  const result:Segment[]=[];
  for(let start=0,index=1;start<total-50;start+=step,index++){
    const end=Math.min(start+step,total);
    const seconds=(timeAt(end)-timeAt(start))/1000;
    const inside=points.filter(p=>p.d>base+start&&p.d<=base+end);
    const cadence=spm(average(inside.map(p=>p.cad)));
    const paceSec=seconds>0?seconds/((end-start)/1000):null;
    result.push({
      index,distanceM:end-start,seconds:seconds>0?seconds:null,pace:paceSec,
      heartRate:average(inside.map(p=>p.hr)),cadence,
      strideCm:paceSec&&cadence?(1000/(paceSec/60))/cadence*100:null,
      partial:end-start<step-50,
    });
  }
  return result;
});

const lapSegments=computed<Segment[]>(()=>{
  const points=lapSeries(props.detail);
  let prev=0;
  return points.map((point,i)=>{
    const distanceM=point.distanceM-prev;prev=point.distanceM;
    const seconds=point.pace!=null?point.pace*distanceM/1000:null;
    return{index:i+1,distanceM,seconds,pace:point.pace,heartRate:point.heartRate,cadence:null,strideCm:null,partial:false};
  }).filter(s=>s.distanceM>0);
});

const fromSamples=computed(()=>sampleSegments.value.length>0);
const segments=computed(()=>fromSamples.value?sampleSegments.value:lapSegments.value);
const fastest=computed(()=>{
  const full=segments.value.filter(s=>!s.partial&&s.pace!=null);
  return full.length?Math.min(...full.map(s=>s.pace!)):null;
});
const maxPace=computed(()=>{
  const values=segments.value.map(s=>s.pace).filter((v):v is number=>v!=null);
  return values.length?Math.max(...values):1;
});
function isFastest(seg:Segment){return !seg.partial&&seg.pace!=null&&fastest.value!=null&&Math.abs(seg.pace-fastest.value)<0.5;}
function barWidth(seg:Segment){return seg.pace==null?8:Math.max(16,Math.min(100,seg.pace/maxPace.value*100));}
function clock(seconds:number|null){if(seconds==null)return '—';const v=Math.round(seconds);return Math.floor(v/60)+':'+String(v%60).padStart(2,'0');}
function summaryAfter(index:number):string|null{
  if((index+1)%5!==0)return null;
  const group=segments.value.slice(index-4,index+1);
  const dist=group.reduce((a,s)=>a+s.distanceM,0);
  const secs=group.reduce((a,s)=>a+(s.seconds??0),0);
  if(!dist||!secs)return null;
  return `近${(dist/1000).toFixed(dist%1000?2:0)}公里 ${clock(secs)} · ${formatPace(secs/(dist/1000)).replace('/km','')}`;
}
const round=(v:number|null)=>v==null?'—':String(Math.round(v));
</script>
<template>
<section class="lap-panel">
  <header>
    <h2>公里分段</h2>
    <div class="lap-tools">
      <Select v-if="fromSamples" v-model:value="segmentKm" class="lap-select" aria-label="分段长度"
        :options="[1,2,3,5].map(km=>({value:km,label:km+'km'}))"/>
      <Segmented v-model:value="view" :options="[{label:'柱状',value:'bar'},{label:'表格',value:'table'}]"/>
    </div>
  </header>
  <p v-if="!fromSamples&&segments.length" class="lap-note">无 FIT 采样，以下为设备原生分圈。</p>
  <template v-if="segments.length">
    <div v-if="view==='bar'" class="lap-bars">
      <div class="lap-head"><span>公里</span><span>慢配速柱长</span><span class="lap-right">步频</span></div>
      <template v-for="(seg,i) in segments" :key="seg.index">
        <div class="lap-row">
          <span class="lap-index">{{seg.partial?(seg.distanceM/1000).toFixed(2):seg.index}}</span>
          <div class="lap-track">
            <div class="lap-bar" :class="{fastest:isFastest(seg)}" :style="{width:barWidth(seg)+'%'}">
              <span>{{formatPace(seg.pace).replace('/km','')}}</span>
              <em v-if="isFastest(seg)">最快</em>
            </div>
          </div>
          <span class="lap-cadence" :class="{fastest:isFastest(seg)}">{{round(seg.cadence)}}</span>
        </div>
        <div v-if="summaryAfter(i)" class="lap-summary">{{summaryAfter(i)}}</div>
      </template>
    </div>
    <div v-else class="lap-table-wrap">
      <table class="lap-table">
        <thead><tr><th>序号</th><th>距离</th><th>配速</th><th>心率</th><th>步幅</th><th>步频</th></tr></thead>
        <tbody>
          <tr v-for="seg in segments" :key="seg.index" :class="{fastest:isFastest(seg)}">
            <td><span v-if="isFastest(seg)" class="lap-fast-tag">最快</span><template v-else>{{seg.index}}</template></td>
            <td>{{(seg.distanceM/1000).toFixed(seg.partial?2:1)}}</td>
            <td>{{formatPace(seg.pace).replace('/km','')}}</td>
            <td>{{round(seg.heartRate)}}</td>
            <td>{{seg.strideCm==null?'—':seg.strideCm.toFixed(1)}}</td>
            <td>{{round(seg.cadence)}}</td>
          </tr>
        </tbody>
      </table>
      <p class="lap-note">距离 km · 步幅 cm · 步频 spm；完整原始字段可在“完整数据”查看。</p>
    </div>
  </template>
  <Empty v-else :image="Empty.PRESENTED_IMAGE_SIMPLE" description="此记录尚未提供可用分圈数据"/>
</section>
</template>
<style scoped>
.lap-panel{background:var(--surface);border:1px solid var(--border);border-radius:12px;padding:20px;margin-bottom:16px;min-width:0}
.lap-panel header{display:flex;align-items:center;justify-content:space-between;gap:12px;flex-wrap:wrap;margin-bottom:14px}
.lap-panel h2{font-size:16px;margin:0}
.lap-tools{display:flex;align-items:center;gap:10px}
.lap-select{width:84px}
.lap-note{font-size:12px;color:var(--muted);margin:10px 0 0}
.lap-head,.lap-row{display:grid;grid-template-columns:52px 1fr 64px;align-items:center;gap:14px}
.lap-head{color:var(--muted);font-size:12px;padding:2px 0 8px}
.lap-right{text-align:right}
.lap-row{padding:5px 0}
.lap-index{color:var(--muted);font-variant-numeric:tabular-nums}
.lap-track{height:34px;border-radius:8px;background:var(--soft);overflow:hidden}
.lap-bar{height:100%;min-width:76px;border-radius:8px;display:flex;align-items:center;gap:8px;padding:0 12px;color:#fff;font-weight:650;font-variant-numeric:tabular-nums;background:linear-gradient(90deg,#1d9bf0,#22c3ee);transition:width .35s ease}
.lap-bar.fastest{background:linear-gradient(90deg,#f59e0b,#fbbf24)}
.lap-bar em{font-style:normal;font-size:11px;font-weight:600;opacity:.95}
.lap-cadence{text-align:right;font-variant-numeric:tabular-nums}
.lap-cadence.fastest{color:#d97706;font-weight:700}
.lap-summary{color:var(--muted);font-size:12px;padding:6px 0 6px 66px;font-variant-numeric:tabular-nums}
.lap-table-wrap{overflow-x:auto}
.lap-table{width:100%;border-collapse:collapse;font-variant-numeric:tabular-nums}
.lap-table th{color:var(--muted);font-size:12px;font-weight:500;text-align:center;padding:8px 6px}
.lap-table td{text-align:center;padding:11px 6px}
.lap-table tbody tr:nth-child(odd){background:var(--soft)}
.lap-table tbody tr.fastest td{color:#d97706;font-weight:650}
.lap-fast-tag{display:inline-block;padding:1px 10px;border-radius:999px;background:#fef3c7;color:#d97706;font-size:12px;font-weight:700}
:root[data-theme='dark'] .lap-fast-tag{background:#3a2a08;color:#fbbf24}
:root[data-theme='dark'] .lap-cadence.fastest,:root[data-theme='dark'] .lap-table tbody tr.fastest td{color:#fbbf24}
@media(max-width:600px){.lap-panel{padding:14px}.lap-head,.lap-row{grid-template-columns:40px 1fr 48px;gap:8px}.lap-summary{padding-left:48px}}
</style>
