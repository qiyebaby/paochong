<script setup lang="ts">
import {computed,ref} from 'vue';
import {Empty,Segmented,Select} from 'ant-design-vue';
import type {CorosDetail} from '../../api/coros-detail';
import {lapSeries,type FitSample} from './overview-data';
import {pace as formatPace} from './format';

const props=defineProps<{samples?:FitSample[];detail?:CorosDetail}>();
const view=ref<'table'|'bar'|'line'>('table');
const segmentKm=ref(1);

interface Segment{index:number;distanceM:number;seconds:number|null;cumulativeSeconds:number|null;pace:number|null;gapPace:number|null;heartRate:number|null;maxHeartRate:number|null;cadence:number|null;strideCm:number|null;ascentM:number|null;descentM:number|null;powerW:number|null;stanceMs:number|null;partial:boolean}

function average(values:(number|null|undefined)[]):number|null{
  const valid=values.filter((v):v is number=>v!=null&&Number.isFinite(v)&&v>0);
  return valid.length?valid.reduce((a,b)=>a+b,0)/valid.length:null;
}
function spm(value:number|null):number|null{return value==null?null:value<=120?value*2:value;}

const sampleSegments=computed<Segment[]>(()=>{
  const points=(props.samples??[])
    .filter(s=>s.distanceM!=null&&Number.isFinite(s.distanceM)&&s.timestamp)
    .map(s=>({d:s.distanceM!,t:Date.parse(s.timestamp!),hr:s.heartRate,cad:s.cadence,alt:s.altitudeM,power:s.powerW,stance:s.stanceTimeMs}))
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
  const startTime=timeAt(0);
  const result:Segment[]=[];
  for(let start=0,index=1;start<total-50;start+=step,index++){
    const end=Math.min(start+step,total);
    const seconds=(timeAt(end)-timeAt(start))/1000;
    const inside=points.filter(p=>p.d>base+start&&p.d<=base+end);
    const cadence=spm(average(inside.map(p=>p.cad)));
    const paceSec=seconds>0?seconds/((end-start)/1000):null;
    let ascent:number|null=null,descent:number|null=null;
    const alts=inside.map(p=>p.alt).filter((v):v is number=>v!=null&&Number.isFinite(v));
    if(alts.length>1){ascent=0;descent=0;for(let i=1;i<alts.length;i++){const diff=alts[i]!-alts[i-1]!;if(diff>0)ascent+=diff;else descent-=diff;}}
    // 等强配速估算：按净坡度修正（上坡等强更快），无海拔数据则为空
    let gapPace:number|null=null;
    if(paceSec!=null&&alts.length>1){
      const grade=(alts[alts.length-1]!-alts[0]!)/(end-start);
      gapPace=paceSec/(1+Math.max(-0.3,Math.min(0.5,grade*4.5)));
    }
    const hrs=inside.map(p=>p.hr).filter((v):v is number=>v!=null&&v>0);
    result.push({
      index,distanceM:end-start,seconds:seconds>0?seconds:null,
      cumulativeSeconds:(timeAt(end)-startTime)/1000,pace:paceSec,gapPace,
      heartRate:average(inside.map(p=>p.hr)),maxHeartRate:hrs.length?Math.max(...hrs):null,cadence,
      strideCm:paceSec&&cadence?(1000/(paceSec/60))/cadence*100:null,
      ascentM:ascent,descentM:descent,powerW:average(inside.map(p=>p.power).filter(v=>v!=null&&v>0)),stanceMs:average(inside.map(p=>p.stance).filter(v=>v!=null&&v>0)),
      partial:end-start<step-50,
    });
  }
  return result;
});

const lapSegments=computed<Segment[]>(()=>{
  const points=lapSeries(props.detail);
  let prev=0,cumulative=0;
  return points.map((point,i)=>{
    const distanceM=point.distanceM-prev;prev=point.distanceM;
    const seconds=point.pace!=null?point.pace*distanceM/1000:null;
    if(seconds)cumulative+=seconds;
    return{index:i+1,distanceM,seconds,cumulativeSeconds:seconds?cumulative:null,pace:point.pace,gapPace:null,heartRate:point.heartRate,maxHeartRate:null,cadence:null,strideCm:null,ascentM:null,descentM:null,powerW:null,stanceMs:null,partial:false};
  }).filter(s=>s.distanceM>0);
});

const fromSamples=computed(()=>sampleSegments.value.length>0);
const segments=computed(()=>fromSamples.value?sampleSegments.value:lapSegments.value);
const hasPower=computed(()=>segments.value.some(s=>s.powerW!=null));
const hasStance=computed(()=>segments.value.some(s=>s.stanceMs!=null));
const fastestIndex=computed(()=>{
  let best:Segment|null=null;
  for(const seg of segments.value)if(!seg.partial&&seg.pace!=null&&(best==null||seg.pace<best.pace!))best=seg;
  return best?.index??null;
});
const maxPace=computed(()=>{
  const values=segments.value.map(s=>s.pace).filter((v):v is number=>v!=null);
  return values.length?Math.max(...values):1;
});
function isFastest(seg:Segment){return seg.index===fastestIndex.value;}
// 柱长最大约 60% 容器宽
function barWidth(seg:Segment){return seg.pace==null?8:Math.max(14,Math.min(60,seg.pace/maxPace.value*60));}
function clock(seconds:number|null){if(seconds==null)return '—';const v=Math.round(seconds);const h=Math.floor(v/3600);return (h?h+':'+String(Math.floor(v%3600/60)).padStart(2,'0'):Math.floor(v/60))+':'+String(v%60).padStart(2,'0');}
function summaryAfter(index:number):string|null{
  if((index+1)%5!==0)return null;
  const group=segments.value.slice(index-4,index+1);
  const dist=group.reduce((a,s)=>a+s.distanceM,0);
  const secs=group.reduce((a,s)=>a+(s.seconds??0),0);
  if(!dist||!secs)return null;
  return `近${(dist/1000).toFixed(dist%1000?2:0)}公里 ${clock(secs)} · ${formatPace(secs/(dist/1000)).replace('/km','')}`;
}
function tip(seg:Segment){return [`第${seg.index}段 ${(seg.distanceM/1000).toFixed(2)}km`,`配速 ${formatPace(seg.pace)}`,`平均心率 ${round(seg.heartRate)} bpm`,`步频 ${round(seg.cadence)} spm`,seg.powerW!=null?`功率 ${round(seg.powerW)} W`:null,seg.stanceMs!=null?`触地 ${round(seg.stanceMs)} ms`:null].filter(Boolean).join('\n');}
const round=(v:number|null)=>v==null?'—':String(Math.round(v));
const one=(v:number|null)=>v==null?'—':v.toFixed(1);

// 折线图（SVG）：配速越快位置越高
const linePoints=computed(()=>{
  const valid=segments.value.filter(s=>s.pace!=null);
  if(valid.length<2)return {path:'',area:'',dots:[] as {x:number;y:number;seg:Segment}[],min:0,max:0};
  const paces=valid.map(s=>s.pace!);
  const min=Math.min(...paces),max=Math.max(...paces),span=Math.max(10,max-min);
  const W=720,H=260,PAD=44;
  const dots=valid.map((seg,i)=>({x:PAD+i*(W-PAD*2)/(valid.length-1),y:PAD+(seg.pace!-min)/span*(H-PAD*2),seg}));
  const path=dots.map((d,i)=>(i?'L':'M')+d.x.toFixed(1)+' '+d.y.toFixed(1)).join(' ');return {path,area:path+` L${dots[dots.length-1]!.x} ${H-PAD+8} L${dots[0]!.x} ${H-PAD+8} Z`,dots,min,max};
});
</script>
<template>
<section class="lap-panel">
  <header>
    <h2>公里分段</h2>
    <div class="lap-tools">
      <Select v-if="fromSamples" v-model:value="segmentKm" class="lap-select" aria-label="分段长度"
        :options="[{value:1,label:'1km'},{value:2,label:'2km'},{value:3,label:'3km'},{value:5,label:'5km'},{value:10,label:'10km'},{value:21.095,label:'半马'},{value:42.19,label:'全马'}]">
        <template #suffixIcon><svg class="lap-chevron" viewBox="0 0 24 24" aria-hidden="true"><path d="m6 9 6 6 6-6" fill="none" stroke="currentColor" stroke-width="2.4" stroke-linecap="round" stroke-linejoin="round"/></svg></template>
      </Select>
      <Segmented v-model:value="view" :options="[{value:'table'},{value:'bar'},{value:'line'}]">
        <template #label="option">
          <span class="lap-view-label">
            <svg v-if="option.value==='table'" viewBox="0 0 24 24" aria-hidden="true"><path d="M4 5h16M4 12h16M4 19h16M9 5v14M15 5v14" fill="none" stroke="currentColor" stroke-width="1.8" stroke-linecap="round"/></svg>
            <svg v-else-if="option.value==='bar'" viewBox="0 0 24 24" aria-hidden="true"><path d="M5 20V10M12 20V4M19 20v-7" fill="none" stroke="currentColor" stroke-width="2.4" stroke-linecap="round"/></svg>
            <svg v-else viewBox="0 0 24 24" aria-hidden="true"><path d="M4 18 9 10l4 4 7-9" fill="none" stroke="currentColor" stroke-width="2" stroke-linecap="round" stroke-linejoin="round"/></svg>
            {{option.value==='table'?'表格':option.value==='bar'?'柱状':'折线'}}
          </span>
        </template>
      </Segmented>
    </div>
  </header>
  <p v-if="!fromSamples&&segments.length" class="lap-note">无 FIT 采样，以下为设备原生分圈。</p>
  <template v-if="segments.length">
    <div v-if="view==='table'" class="lap-table-wrap">
      <table class="lap-table">
        <thead><tr>
          <th>序号</th><th>距离</th><th>配速</th><th>平均心率</th><th>累计时间</th><th>等强配速</th>
          <th>最大心率</th><th>步频</th><th>步幅</th><th v-if="hasStance">触地时间</th><th>上升</th><th>下降</th>
          <th v-if="hasPower">跑步功率</th>
        </tr></thead>
        <tbody>
          <tr v-for="seg in segments" :key="seg.index" :class="{fastest:isFastest(seg)}">
            <td><span v-if="isFastest(seg)" class="lap-fast-tag">最快</span><template v-else>{{seg.index}}</template></td>
            <td>{{(seg.distanceM/1000).toFixed(seg.partial?2:1)}} km</td>
            <td class="lap-strong">{{formatPace(seg.pace)}}</td>
            <td>{{round(seg.heartRate)}}</td>
            <td>{{clock(seg.cumulativeSeconds)}}</td>
            <td>{{seg.gapPace==null?'—':formatPace(seg.gapPace)}}</td>
            <td>{{round(seg.maxHeartRate)}}</td>
            <td>{{round(seg.cadence)}}</td>
            <td>{{one(seg.strideCm)}}</td>
            <td v-if="hasStance">{{round(seg.stanceMs)}}</td>
            <td>{{round(seg.ascentM)}}</td>
            <td>{{round(seg.descentM)}}</td>
            <td v-if="hasPower">{{round(seg.powerW)}}</td>
          </tr>
        </tbody>
      </table>
      <p class="lap-note">心率 bpm · 步频 spm · 步幅 cm · 触地时间 ms · 上升/下降 m<span v-if="hasPower"> · 功率 W</span>；等强配速按坡度估算。完整原始字段可在“完整数据”查看。</p>
    </div>
    <div v-else-if="view==='bar'" class="lap-bars">
      <div class="lap-head"><span>公里</span><span>慢配速柱长</span><span class="lap-right">步频</span></div>
      <template v-for="(seg,i) in segments" :key="seg.index">
        <div class="lap-row" :title="tip(seg)">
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
    <div v-else class="lap-line">
      <svg viewBox="0 0 720 260" role="img" aria-label="每段配速折线图">
        <defs><linearGradient id="lapArea" x1="0" y1="0" x2="0" y2="1"><stop offset="0" stop-color="#36a174" stop-opacity=".28"/><stop offset="1" stop-color="#36a174" stop-opacity="0"/></linearGradient></defs>
        <g v-for="g in 4" :key="g"><line x1="44" x2="676" :y1="44+(g-1)*57" :y2="44+(g-1)*57" stroke="var(--border)" stroke-dasharray="3 4"/></g>
        <path :d="linePoints.area" fill="url(#lapArea)"/>
        <path :d="linePoints.path" fill="none" stroke="#2b8a62" stroke-width="2.5" stroke-linejoin="round" stroke-linecap="round"/>
        <g v-for="dot in linePoints.dots" :key="dot.seg.index" class="lap-dot">
          <title>{{tip(dot.seg)}}</title>
          <circle :cx="dot.x" :cy="dot.y" r="14" fill="transparent" stroke="none"/>
          <circle :cx="dot.x" :cy="dot.y" r="5" :fill="isFastest(dot.seg)?'#f59e0b':'#2b8a62'" stroke="#fff" stroke-width="1.8"/>
          <text :x="dot.x" :y="dot.y-13" text-anchor="middle" class="lap-line-label">{{formatPace(dot.seg.pace).replace('/km','')}}</text>
          <text :x="dot.x" :y="248" text-anchor="middle" class="lap-line-index">{{dot.seg.partial?(dot.seg.distanceM/1000).toFixed(2):dot.seg.index}}</text>
        </g>
      </svg>
      <p class="lap-note">每段平均配速，位置越高配速越快；橙色点为最快段。</p>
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
.lap-select{width:104px}
.lap-chevron{width:14px;height:14px;color:var(--muted)}
.lap-view-label{display:inline-flex;align-items:center;gap:5px}
.lap-view-label svg{width:15px;height:15px}
.lap-note{font-size:12px;color:var(--muted);margin:10px 0 0}
.lap-head,.lap-row{display:grid;grid-template-columns:52px 1fr 64px;align-items:center;gap:14px}
.lap-head{color:var(--muted);font-size:12px;padding:2px 0 8px}
.lap-right{text-align:right}
.lap-row{padding:5px 0;border-radius:8px}.lap-row:hover{background:var(--soft)}.lap-row:hover .lap-bar{filter:brightness(1.08)}
.lap-index{color:var(--muted);font-variant-numeric:tabular-nums}
.lap-track{height:34px;border-radius:8px;background:transparent;overflow:hidden}
.lap-bar{height:100%;min-width:76px;border-radius:8px;display:flex;align-items:center;gap:8px;padding:0 12px;color:#fff;font-weight:650;font-variant-numeric:tabular-nums;background:linear-gradient(90deg,#2b8a62,#36a174 55%,#57bc8f);transition:width .35s ease}
.lap-bar.fastest{background:linear-gradient(90deg,#f59e0b,#fbbf24)}
.lap-bar em{font-style:normal;font-size:11px;font-weight:600;opacity:.95}
.lap-cadence{text-align:right;font-variant-numeric:tabular-nums}
.lap-cadence.fastest{color:#d97706;font-weight:700}
.lap-summary{color:var(--muted);font-size:12px;padding:6px 0 6px 66px;font-variant-numeric:tabular-nums}
.lap-table-wrap{overflow-x:auto}
.lap-table{width:auto;min-width:760px;border-collapse:collapse;font-variant-numeric:tabular-nums;white-space:nowrap}
.lap-table th{color:var(--muted);font-size:12px;font-weight:500;text-align:center;padding:8px 6px}
.lap-table td{text-align:center;padding:11px 6px}
.lap-table tbody tr:nth-child(odd){background:var(--soft)}
.lap-table tbody tr.fastest td{color:#d97706;font-weight:650}
.lap-strong{font-weight:650}
.lap-fast-tag{display:inline-block;padding:1px 10px;border-radius:999px;background:#fef3c7;color:#d97706;font-size:12px;font-weight:700}
.lap-line svg{width:100%;max-width:920px;height:auto;display:block;margin:0 auto}
.lap-dot{cursor:pointer}.lap-dot:hover circle:last-of-type{r:7}.lap-line-label{font-size:12px;font-weight:600;fill:var(--text);font-variant-numeric:tabular-nums}
.lap-line-index{font-size:11px;fill:var(--muted)}
:root[data-theme='dark'] .lap-fast-tag{background:#3a2a08;color:#fbbf24}
:root[data-theme='dark'] .lap-cadence.fastest,:root[data-theme='dark'] .lap-table tbody tr.fastest td{color:#fbbf24}
@media(max-width:600px){.lap-panel{padding:14px}.lap-head,.lap-row{grid-template-columns:40px 1fr 48px;gap:8px}.lap-summary{padding-left:48px}}
</style>
