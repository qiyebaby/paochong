<script setup lang="ts">
import {computed,ref,watch} from 'vue';
import {Empty,Segmented,Select} from 'ant-design-vue';
import type {CorosDetail} from '../../api/coros-detail';
import {gapPaceSeconds,lapSeries,type FitLap,type FitSample} from './overview-data';
import {pace as formatPace} from './format';

const props=defineProps<{samples?:FitSample[];detail?:CorosDetail;fitLaps?:FitLap[]}>();
const view=ref<'table'|'bar'>('table');
const barMode=ref<'slow'|'fast'>('slow');
const segmentKm=ref<number|'training'>(1);
const segmentTouched=ref(false);
const typeFilter=ref('全部');

interface Segment{index:number;type?:string;distanceM:number;seconds:number|null;cumulativeSeconds:number|null;pace:number|null;gapPace:number|null;heartRate:number|null;maxHeartRate:number|null;cadence:number|null;strideCm:number|null;ascentM:number|null;descentM:number|null;powerW:number|null;stanceMs:number|null;partial:boolean}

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
  const step=(typeof segmentKm.value==='number'?segmentKm.value:1)*1000;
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
    // 1km 分段优先用 FIT lap 的 total_ascent/total_descent（设备口径，避免采样海拔噪声累计）
    if(segmentKm.value===1){
      const lap=(props.fitLaps??[])[index-1];
      if(lap&&lap.distanceM!=null&&Math.abs(lap.distanceM-(end-start))<250){
        if(lap.totalAscentM!=null)ascent=lap.totalAscentM;
        if(lap.totalDescentM!=null)descent=lap.totalDescentM;
      }
    }
    // 等强配速 GAP：Minetti 能耗模型按采样坡度计算（佳明 FIT 无此字段）
    const gapPace=gapPaceSeconds(inside.map(p=>({d:p.d,alt:p.alt})),seconds>0?seconds:null);
    const hrs=inside.map(p=>p.hr).filter((v):v is number=>v!=null&&v>0);
    result.push({
      index,distanceM:end-start,seconds:seconds>0?seconds:null,
      cumulativeSeconds:(timeAt(end)-startTime)/1000,pace:paceSec,gapPace,
      heartRate:average(inside.map(p=>p.hr)),maxHeartRate:hrs.length?Math.max(...hrs):null,cadence,
      strideCm:paceSec&&cadence?(1000/(paceSec/60))/cadence*100:null,
      ascentM:ascent,descentM:descent,powerW:average(inside.map(p=>p.power).filter(v=>v!=null&&v>0)),stanceMs:average(inside.map(p=>p.stance).filter(v=>v!=null&&v>=150&&v<=400)),
      partial:end-start<step-50,
    });
  }
  if(result.length>1&&result[result.length-1]!.distanceM<200){const tail=result.pop()!;const prev=result[result.length-1]!;prev.distanceM+=tail.distanceM;prev.seconds=(prev.seconds??0)+(tail.seconds??0);prev.cumulativeSeconds=tail.cumulativeSeconds;prev.pace=prev.seconds?prev.seconds/(prev.distanceM/1000):prev.pace;prev.partial=false;if(tail.ascentM!=null)prev.ascentM=(prev.ascentM??0)+tail.ascentM;if(tail.descentM!=null)prev.descentM=(prev.descentM??0)+tail.descentM;}
  return result;
});


// 训练类型：FIT lap intensity（0训练 1恢复 2热身 3放松 4恢复 5训练）或高驰分圈类型字段
const TYPE_COLORS:Record<string,string>={'热身':'#f0762b','训练':'#d9a514','恢复':'#36a174','放松':'#8b5cf6'};
function typeName(raw:unknown):string|undefined{
  if(raw==null)return undefined;
  const text=String(raw).trim();
  const byNumber:Record<string,string>={'0':'训练','1':'恢复','2':'热身','3':'放松','4':'恢复','5':'训练'};
  if(byNumber[text])return byNumber[text];
  const lower=text.toLowerCase();
  if(/warm|热身/.test(lower))return '热身';
  if(/cool|放松|冷身/.test(lower))return '放松';
  if(/rest|recover|恢复/.test(lower))return '恢复';
  if(/active|interval|train|训练|间歇/.test(lower))return '训练';
  return undefined;
}
function corosModeName(raw:unknown):string|undefined{
  // 高驰 queryActivityLapData 的 mode: 2训练 3恢复 4热身 5放松; 0/8 普通分圈
  return ({'2':'训练','3':'恢复','4':'热身','5':'放松'} as Record<string,string>)[String(raw)];
}
const typedSegments=computed<Segment[]>(()=>{
  // 优先高驰分圈 mode（真实训练分段），FIT intensity 兜底
  const rows0=props.detail?.laps??[];
  if(rows0.some(row=>corosModeName(row.mode))){
    let cumulative=0;
    return rows0.filter(row=>corosModeName(row.mode)).map((row,i)=>{
      const distanceM=Number(row.distance)>0?Number(row.distance)/100:null;
      const seconds=Number(row.time)>0?Number(row.time):null;
      if(seconds)cumulative+=seconds;
      const num=(v:unknown)=>{const n=Number(v);return Number.isFinite(n)&&n>0?n:null;};
      return{index:i+1,type:corosModeName(row.mode),distanceM:distanceM??0,seconds,cumulativeSeconds:seconds?cumulative:null,
        pace:seconds&&distanceM?seconds/(distanceM/1000):num(row.avgPace),gapPace:num(row.adjustedPace),heartRate:num(row.avgHr),maxHeartRate:num(row.maxHr),
        cadence:num(row.avgCadence),strideCm:num(row.avgStrideLength),ascentM:(()=>{const n=Number(row.elevGain);return Number.isFinite(n)&&n>=0&&row.elevGain!=null?n:null;})(),descentM:(()=>{const n=Number(row.totalDescent);return Number.isFinite(n)&&n>=0&&row.totalDescent!=null?n:null;})(),powerW:num(row.avgPower),stanceMs:(()=>{const n=num(row.groundTime);return n!=null&&n>=150&&n<=400?n:null;})(),partial:false};
    }).filter(seg=>seg.distanceM>0);
  }
  const laps=(props.fitLaps??[]).filter(l=>l.distanceM!=null&&l.distanceM>=50);
  if(laps.some(l=>typeName(l.intensity))){
    let cumulative=0,covered=0;
    const pts=(props.samples??[]).filter(x=>x.distanceM!=null).map(x=>({d:x.distanceM!,alt:x.altitudeM})).sort((a,b)=>a.d-b.d);
    const base=pts[0]?.d??0;
    return laps.map((lap,i)=>{
      const seconds=lap.seconds;
      if(seconds)cumulative+=seconds;
      const from=covered;covered+=lap.distanceM!;
      const inside=pts.filter(x=>x.d>base+from&&x.d<=base+covered);
      return{index:i+1,type:typeName(lap.intensity),distanceM:lap.distanceM!,seconds,cumulativeSeconds:seconds?cumulative:null,
        pace:seconds?seconds/(lap.distanceM!/1000):null,gapPace:gapPaceSeconds(inside,seconds),heartRate:lap.avgHeartRate,maxHeartRate:lap.maxHeartRate,
        cadence:spm(lap.avgCadence),strideCm:(()=>{const c=spm(lap.avgCadence);const pc=seconds?seconds/(lap.distanceM!/1000):null;return pc&&c?(1000/(pc/60))/c*100:null;})(),ascentM:lap.totalAscentM??null,descentM:lap.totalDescentM??null,powerW:lap.avgPowerW,stanceMs:null,partial:false};
    });
  }
  // 高驰分圈原始字段兜底
  const rows=props.detail?.laps??[];
  const typed=rows.map(row=>typeName(row.type??row.lapType??row.intensity??row.segmentType??row.trainingType??row.lap_type));
  if(!typed.some(Boolean))return [];
  const base=lapSegments.value;
  return base.map((seg,i)=>({...seg,type:typed[i]}));
});
// 全为「训练」/普通公里圈（如佳明自动 1km 分圈）不算训练结构，不提供训练分段视图与筛选；
// 只有出现热身/恢复/放松等真实训练类型时才区分
const hasTypes=computed(()=>typedSegments.value.some(s=>s.type&&s.type!=='训练'));
watch(hasTypes,has=>{if(has&&!segmentTouched.value)segmentKm.value='training';},{immediate:true});
const typeOptions=computed(()=>['全部',...new Set(typedSegments.value.map(s=>s.type).filter((t):t is string=>!!t))]);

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
const segments=computed(()=>{
  if(segmentKm.value==='training'&&hasTypes.value&&typedSegments.value.length)
    return typeFilter.value==='全部'?typedSegments.value:typedSegments.value.filter(s=>s.type===typeFilter.value);
  return fromSamples.value?sampleSegments.value:lapSegments.value;
});
const showType=computed(()=>segmentKm.value==='training'&&hasTypes.value);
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
function isFastest(seg:Segment){return segmentKm.value!=='training'&&seg.index===fastestIndex.value;}
// 柱长最大约 60% 容器宽
const minPace=computed(()=>{const v=segments.value.map(s=>s.pace).filter((x):x is number=>x!=null);return v.length?Math.min(...v):1;});
function barWidth(seg:Segment){if(seg.pace==null)return 8;const ratio=barMode.value==='slow'?seg.pace/maxPace.value:minPace.value/seg.pace;return Math.max(14,Math.min(60,ratio*60));}
function clock(seconds:number|null){if(seconds==null)return '—';const v=Math.round(seconds);const h=Math.floor(v/3600);return (h?h+':'+String(Math.floor(v%3600/60)).padStart(2,'0'):Math.floor(v/60))+':'+String(v%60).padStart(2,'0');}
function summaryAfter(index:number):string|null{
  if(segmentKm.value==='training'||(index+1)%5!==0)return null;
  const group=segments.value.slice(index-4,index+1);
  const dist=group.reduce((a,s)=>a+s.distanceM,0);
  const secs=group.reduce((a,s)=>a+(s.seconds??0),0);
  if(!dist||!secs)return null;
  const startKm=segments.value.slice(0,index-4).reduce((a,s)=>a+s.distanceM,0)/1000;
  const endKm=startKm+dist/1000;
  const label=startKm<0.01?`前${endKm.toFixed(endKm%1?2:0)}公里`:`第${startKm.toFixed(startKm%1?2:0)}–${endKm.toFixed(endKm%1?2:0)}公里`;
  return `${label} ${clock(secs)} · ${formatPace(secs/(dist/1000)).replace('/km','')}`;
}
function tip(seg:Segment){return [`第${seg.index}段${seg.type?' '+seg.type:''} ${(seg.distanceM/1000).toFixed(2)}km`,`配速 ${formatPace(seg.pace)}`,`平均心率 ${round(seg.heartRate)} bpm`,`步频 ${round(seg.cadence)} spm`,seg.powerW!=null?`功率 ${round(seg.powerW)} W`:null,seg.stanceMs!=null?`触地 ${round(seg.stanceMs)} ms`:null].filter(Boolean).join('\n');}
const round=(v:number|null)=>v==null?'—':String(Math.round(v));
const one=(v:number|null)=>v==null?'—':v.toFixed(1);

</script>
<template>
<section class="lap-panel">
  <header>
    <h2>{{segmentKm==='training'&&hasTypes?'训练分段':'公里分段'}}</h2>
    <div class="lap-tools">
      <Select v-if="fromSamples||hasTypes" v-model:value="segmentKm" @change="segmentTouched=true" class="lap-select" aria-label="分段长度"
        :options="[...(hasTypes?[{value:'training',label:'训练分段'}]:[]),{value:1,label:'1km'},{value:2,label:'2km'},{value:3,label:'3km'},{value:5,label:'5km'},{value:10,label:'10km'},{value:21.095,label:'半马'},{value:42.19,label:'全马'}]">
        <template #suffixIcon><svg class="lap-chevron" viewBox="0 0 24 24" aria-hidden="true"><path d="m6 9 6 6 6-6" fill="none" stroke="currentColor" stroke-width="2.4" stroke-linecap="round" stroke-linejoin="round"/></svg></template>
      </Select>
      <Segmented v-model:value="view" :options="[{value:'table'},{value:'bar'}]">
        <template #label="option">
          <span class="lap-view-label">
            <svg v-if="option.value==='table'" viewBox="0 0 24 24" aria-hidden="true"><path d="M4 5h16M4 12h16M4 19h16M9 5v14M15 5v14" fill="none" stroke="currentColor" stroke-width="1.8" stroke-linecap="round"/></svg>
            <svg v-else-if="option.value==='bar'" viewBox="0 0 24 24" aria-hidden="true"><path d="M5 20V10M12 20V4M19 20v-7" fill="none" stroke="currentColor" stroke-width="2.4" stroke-linecap="round"/></svg>
            {{option.value==='table'?'表格':'柱状'}}
          </span>
        </template>
      </Segmented>
    </div>
  </header>
  <div v-if="showType" class="lap-type-filter">
    <button v-for="option in typeOptions" :key="option" type="button" :class="{active:typeFilter===option}" @click="typeFilter=option">{{option}}</button>
  </div>
  <p v-if="!fromSamples&&segments.length&&segmentKm!=='training'" class="lap-note">无轨迹采样，以下为设备原生分圈。</p>
  <template v-if="segments.length">
    <div v-if="view==='table'" class="lap-table-wrap">
      <table class="lap-table">
        <thead><tr>
          <th>序号</th><th v-if="showType">类型</th><th>距离 (km)</th><th>配速 (min/km)</th><th>平均心率</th><th>累计时间</th><th>等强配速 (min/km)</th>
          <th>最大心率</th><th>步频</th><th>步幅</th><th v-if="hasStance">触地时间</th><th>上升</th><th>下降</th>
          <th v-if="hasPower">跑步功率</th>
        </tr></thead>
        <tbody>
          <tr v-for="seg in segments" :key="seg.index" :class="{fastest:isFastest(seg)}">
            <td>{{seg.index}}<span v-if="isFastest(seg)&&segmentKm!=='training'" class="lap-fast-tag">最快</span></td>
            <td v-if="showType"><span class="lap-type" :style="{color:seg.type?TYPE_COLORS[seg.type]:undefined}">{{seg.type??'—'}}</span></td>
            <td>{{(seg.distanceM/1000).toFixed(2)}}</td>
            <td class="lap-strong">{{formatPace(seg.pace).replace('/km','')}}</td>
            <td>{{round(seg.heartRate)}}</td>
            <td>{{clock(seg.cumulativeSeconds)}}</td>
            <td>{{seg.gapPace==null?'—':formatPace(seg.gapPace).replace('/km','')}}</td>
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
      <p class="lap-note">心率 bpm · 步频 spm · 步幅 cm · 触地时间 ms · 上升/下降 m<span v-if="hasPower"> · 功率 W</span>；等强配速按 Minetti 能耗模型由采样坡度计算。完整原始字段可在“完整数据”查看。</p>
    </div>
    <div v-else-if="view==='bar'" class="lap-bars">
      <div class="lap-head"><span>{{segmentKm==='training'?'分段':'公里'}}</span><span class="lap-bar-mode"><button type="button" :class="{active:barMode==='slow'}" @click="barMode='slow'">慢配速柱长</button><button type="button" :class="{active:barMode==='fast'}" @click="barMode='fast'">快配速柱长</button></span><span class="lap-right">步频</span></div>
      <template v-for="(seg,i) in segments" :key="seg.index">
        <div class="lap-row" :title="tip(seg)">
          <span class="lap-index">{{seg.partial?(seg.distanceM/1000).toFixed(2):seg.index}}<em v-if="showType&&seg.type" class="lap-type" :style="{color:TYPE_COLORS[seg.type]}">{{seg.type}}</em></span>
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
.lap-row{padding:7px 0;border-radius:8px}.lap-row:hover{background:var(--soft)}.lap-row:hover .lap-bar{filter:brightness(1.08)}
.lap-index{color:var(--muted);font-variant-numeric:tabular-nums}
.lap-track{height:24px;border-radius:8px;background:transparent;overflow:hidden}
.lap-bar{height:100%;min-width:76px;border-radius:6px;font-size:13px;display:flex;align-items:center;gap:8px;padding:0 12px;color:#fff;font-weight:650;font-variant-numeric:tabular-nums;background:linear-gradient(90deg,#2b8a62,#36a174 55%,#57bc8f);transition:width .35s ease}
.lap-bar.fastest{background:linear-gradient(90deg,#f59e0b,#fbbf24)}
.lap-bar em{font-style:normal;font-size:11px;font-weight:600;opacity:.95}
.lap-cadence{text-align:right;font-variant-numeric:tabular-nums}
.lap-cadence.fastest{color:#d97706;font-weight:700}
.lap-summary{color:var(--muted);font-size:12px;padding:6px 0 6px 66px;font-variant-numeric:tabular-nums}
.lap-table-wrap{overflow-x:auto}
.lap-table{width:100%;min-width:900px;font-size:14px;border-collapse:collapse;font-variant-numeric:tabular-nums;white-space:nowrap}
.lap-table th{color:var(--muted);font-size:13px;font-weight:500;text-align:center;padding:10px 12px}
.lap-table td{text-align:center;padding:14px 12px}
.lap-table tbody tr:nth-child(odd){background:var(--soft)}
.lap-table tbody tr.fastest td{color:#d97706;font-weight:650}
.lap-strong{font-weight:650}
.lap-fast-tag{display:inline-block;margin-left:6px;padding:1px 8px;border-radius:999px;background:#fef3c7;color:#d97706;font-size:12px;font-weight:700}
:root[data-theme='dark'] .lap-cadence.fastest,:root[data-theme='dark'] .lap-table tbody tr.fastest td{color:#fbbf24}
@media(max-width:600px){.lap-panel{padding:14px}.lap-head,.lap-row{grid-template-columns:40px 1fr 48px;gap:8px}.lap-summary{padding-left:48px}}
.lap-bar-mode{display:inline-flex;gap:4px}.lap-bar-mode button{border:1px solid var(--border);background:var(--surface);color:var(--muted);border-radius:6px;padding:2px 10px;font-size:12px;cursor:pointer}.lap-bar-mode button.active{background:#36a174;border-color:#36a174;color:#fff}
.lap-type{font-weight:700;font-style:normal}
.lap-index em{display:block;font-size:12px;margin-top:2px}
.lap-type-filter{display:flex;gap:8px;flex-wrap:wrap;margin-bottom:14px}
.lap-type-filter button{border:1px solid var(--border);background:var(--surface);color:var(--muted);border-radius:999px;padding:5px 18px;font-size:13px;cursor:pointer}
.lap-type-filter button.active{background:#36a174;border-color:#36a174;color:#fff;font-weight:650}
</style>
