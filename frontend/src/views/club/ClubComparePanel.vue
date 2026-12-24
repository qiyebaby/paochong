<script setup lang="ts">
import {computed,nextTick,onActivated,onBeforeUnmount,onMounted,ref,watch} from 'vue';
import {DatePicker,Empty,Segmented,Select,Spin,message} from 'ant-design-vue';
import {init,use,type EChartsType} from 'echarts/core';
import {BarChart} from 'echarts/charts';
import {GridComponent,LegendComponent,TooltipComponent} from 'echarts/components';
import {SVGRenderer} from 'echarts/renderers';
import {clubMemberApi,clubStatsApi,type ClubComparePerson,type ClubCompareResult,type ClubMember} from '../../api/club';
import {errorMessage} from '../../api/client';

use([BarChart,GridComponent,LegendComponent,TooltipComponent,SVGRenderer]);
const props=defineProps<{clubId:string}>();
const members=ref<ClubMember[]>([]);
const selected=ref<string[]>([]);
const type=ref('MONTH');
const range=ref<[string,string]|undefined>(undefined);
const result=ref<ClubCompareResult>();
const loading=ref(false);
const chosenActivity=ref<Record<string,string>>({});
const chartMetric=ref('distance');
const host=ref<HTMLDivElement>();let chart:EChartsType|undefined;let observer:ResizeObserver|undefined;
const typeOptions=[
 {value:'SINGLE',label:'单次运动'},{value:'WEEK',label:'本周'},{value:'MONTH',label:'本月'},
 {value:'TOTAL',label:'累计'},{value:'CUSTOM',label:'自定义区间'}];
const memberOptions=computed(()=>members.value.map(m=>({
 value:m.userId,label:m.nickname+(m.self?'（我）':'')+' · '+(m.runnerCode||'')})));
const persons=computed(()=>result.value?.persons??[]);
const colors=['#2563eb','#f59e0b','#10b981','#ef646f'];
function km(m:number|null){return m==null?'暂无数据':(m/1000).toFixed(2)+' km';}
function pace(s:number|null){if(s==null)return '暂无数据';const p=Math.round(s);return Math.floor(p/60)+"'"+String(p%60).padStart(2,'0')+'"/km';}
function clock(s:number|null){if(s==null)return '暂无数据';const h=Math.floor(s/3600),m=Math.floor(s%3600/60),sec=s%60;
 return (h?h+':':'')+String(m).padStart(2,'0')+':'+String(sec).padStart(2,'0');}
function num(v:number|null,unit:string,digits=0){return v==null?'暂无数据':v.toFixed(digits)+' '+unit;}
const metricRows:{label:string;value:(p:ClubComparePerson)=>string}[]=[
 {label:'总跑量',value:p=>km(p.totalDistanceM)},
 {label:'跑步次数',value:p=>p.runCount?p.runCount+' 次':'暂无数据'},
 {label:'平均距离',value:p=>km(p.averageDistanceM)},
 {label:'平均配速',value:p=>pace(p.averagePaceSeconds)},
 {label:'平均心率',value:p=>num(p.averageHeartRate,'bpm')},
 {label:'平均功率',value:p=>num(p.averagePowerW,'W')},
 {label:'平均步频',value:p=>num(p.averageCadence,'spm')},
 {label:'VO₂max',value:p=>num(p.vo2max,'',1)},
 {label:'最长距离',value:p=>km(p.longestDistanceM)},
 {label:'最佳 5km',value:p=>clock(p.best5kSeconds)},
 {label:'最佳 10km',value:p=>clock(p.best10kSeconds)},
 {label:'最佳半马',value:p=>clock(p.bestHalfSeconds)},
 {label:'最佳全马',value:p=>clock(p.bestFullSeconds)},
];

// 单次 PK：逐项判胜负。心率不直接比大小，按跑步效率（速度/心率）计分；
// 差距在平局阈值内不计分；缺失项跳过不判负。用时只展示不计分（距离+配速已覆盖）。
interface PkRow{label:string;scored:boolean;value:(p:ClubComparePerson)=>string;
 score:(p:ClubComparePerson)=>number|null;higher:boolean;tie:(best:number,second:number)=>boolean;}
const relTie=(ratio:number)=>(best:number,second:number)=>Math.abs(best-second)<=Math.abs(best)*ratio;
const pkRows:PkRow[]=[
 {label:'距离',scored:true,value:p=>p.totalDistanceM==null?'-':km(p.totalDistanceM),
  score:p=>p.totalDistanceM,higher:true,tie:relTie(0.01)},
 {label:'平均配速',scored:true,value:p=>p.averagePaceSeconds==null?'-':pace(p.averagePaceSeconds),
  score:p=>p.averagePaceSeconds,higher:false,tie:(b,s2)=>Math.abs(b-s2)<1},
 {label:'用时',scored:false,value:p=>p.totalDurationS==null?'-':clock(p.totalDurationS),
  score:p=>p.totalDurationS,higher:true,tie:()=>true},
 {label:'平均心率',scored:true,
  value:p=>p.averageHeartRate==null?'-':Math.round(p.averageHeartRate)+' bpm',
  score:p=>(p.averageHeartRate&&p.averagePaceSeconds)?(1000/p.averagePaceSeconds)/p.averageHeartRate:null,
  higher:true,tie:relTie(0.01)},
 {label:'累计爬升',scored:true,value:p=>p.totalAscentM==null?'-':Math.round(p.totalAscentM)+' m',
  score:p=>p.totalAscentM,higher:true,tie:(b,s2)=>Math.abs(b-s2)<5||relTie(0.01)(b,s2)},
 {label:'卡路里',scored:true,value:p=>p.calories==null?'-':Math.round(p.calories)+' kcal',
  score:p=>p.calories,higher:true,tie:relTie(0.01)},
 {label:'平均步频',scored:true,value:p=>p.averageCadence==null?'-':Math.round(p.averageCadence)+' spm',
  score:p=>p.averageCadence,higher:true,tie:(b,s2)=>Math.abs(b-s2)<1},
 {label:'平均功率',scored:true,value:p=>p.averagePowerW==null?'-':Math.round(p.averagePowerW)+' W',
  score:p=>p.averagePowerW,higher:true,tie:(b,s2)=>Math.abs(b-s2)<2||relTie(0.01)(b,s2)},
];
const isSingle=computed(()=>result.value?.type==='SINGLE');
function rowWinner(row:PkRow):string|null{ // userId or null(draw/no data)
 if(!row.scored)return null;
 const scored=persons.value.map(p=>({id:p.userId,v:row.score(p)}))
  .filter((x):x is {id:string;v:number}=>x.v!=null&&x.v>0);
 if(scored.length<2)return null;
 scored.sort((a,b)=>row.higher?b.v-a.v:a.v-b.v);
 if(row.tie(scored[0].v,scored[1].v))return null;
 return scored[0].id;
}
const pkPoints=computed(()=>{const pts:Record<string,number>={};
 for(const p of persons.value)pts[p.userId]=0;
 for(const row of pkRows){const w=rowWinner(row);if(w)pts[w]++;}
 return pts;});
const pkRanking=computed(()=>[...persons.value]
 .sort((a,b)=>(pkPoints.value[b.userId]??0)-(pkPoints.value[a.userId]??0)));
const pkTotalPoints=computed(()=>Object.values(pkPoints.value).reduce((a,b)=>a+b,0));
function wonLabels(userId:string){return pkRows.filter(r=>rowWinner(r)===userId).map(r=>r.label);}
const pkVerdict=computed(()=>{
 if(persons.value.length<2)return '';
 const [first,second]=pkRanking.value;
 const fp=pkPoints.value[first.userId]??0,sp=pkPoints.value[second.userId]??0;
 if(fp===sp){
  const tied=pkRanking.value.filter(p=>(pkPoints.value[p.userId]??0)===fp);
  const detail=tied.filter(p=>wonLabels(p.userId).length)
   .map(p=>p.nickname+' 赢在'+wonLabels(p.userId).join('、')).join('，');
  return '势均力敌，'+tied.map(p=>p.nickname).join('、')+' 以 '+fp+' 分并列'+(persons.value.length>2?'第一':'战平')+
   (detail?'——'+detail:'——各项差距都在平局范围内');
 }
 const loserItems=wonLabels(second.userId);
 return first.nickname+' 以 '+fp+' : '+sp+' 获胜，赢在'+wonLabels(first.userId).join('、')+
  (loserItems.length?'；'+second.nickname+' 的'+loserItems.join('、')+'更强':'，全面领先');
});
function activityOptions(p:ClubComparePerson){
 return p.availableActivities.map(a=>({value:a.activityId,
  label:new Date(a.startTime).toLocaleDateString('zh-CN')+' · '+a.label+' · '+km(a.distanceM)}));
}
async function loadMembers(){
 try{
  members.value=await clubMemberApi.members(props.clubId);
  const self=members.value.find(m=>m.self);
  const others=members.value.filter(m=>!m.self);
  selected.value=[self,...others].filter(Boolean).slice(0,2).map(m=>m!.userId);
  if(selected.value.length>=2)await compare();
 }catch(cause){message.error(errorMessage(cause));}
}
async function compare(){
 if(selected.value.length<2||selected.value.length>4){message.warning('请选择 2～4 名成员对比');return;}
 if(type.value==='CUSTOM'&&!range.value){message.warning('请选择自定义时间区间');return;}
 loading.value=true;
 try{
  const activityIds:Record<string,string>={};
  for(const [userId,activityId] of Object.entries(chosenActivity.value))
   if(selected.value.includes(userId)&&activityId)activityIds[userId]=activityId;
  result.value=await clubStatsApi.compare(props.clubId,{
   userIds:selected.value,type:type.value,
   startDate:type.value==='CUSTOM'?range.value![0]:null,
   endDate:type.value==='CUSTOM'?range.value![1]:null,activityIds});
  for(const p of result.value.persons)if(p.activityId)chosenActivity.value[p.userId]=p.activityId;
  await nextTick();renderChart();
 }catch(cause){message.error(errorMessage(cause));}
 finally{loading.value=false;}
}
function chartValue(p:ClubComparePerson){
 if(chartMetric.value==='pace')return p.averagePaceSeconds;
 if(chartMetric.value==='count')return p.runCount||null;
 if(chartMetric.value==='longest')return p.longestDistanceM==null?null:p.longestDistanceM/1000;
 return p.totalDistanceM==null?null:p.totalDistanceM/1000;
}
function renderChart(){
 if(!host.value||!persons.value.length)return;
 chart??=init(host.value,undefined,{renderer:'svg'});
 const css=getComputedStyle(document.documentElement);
 const unit=chartMetric.value==='pace'?'s/km':chartMetric.value==='count'?'次':'km';
 chart.setOption({animation:false,color:colors,
  grid:{left:56,right:24,top:36,bottom:36},
  tooltip:{trigger:'axis',formatter:(rows:unknown)=>{
   const list=rows as {name:string;value:number|null;marker:string}[];
   return list.map(r=>r.marker+r.name+'：'+(r.value==null?'暂无数据':chartMetric.value==='pace'?pace(r.value):r.value.toFixed(2)+' '+unit)).join('<br/>');}},
  legend:{textStyle:{color:css.getPropertyValue('--muted').trim()}},
  xAxis:{type:'category',data:['对比'],axisLabel:{color:css.getPropertyValue('--muted').trim()}},
  yAxis:{type:'value',name:unit,nameTextStyle:{color:css.getPropertyValue('--muted').trim()},
   axisLabel:{color:css.getPropertyValue('--muted').trim(),
    formatter:(v:number)=>chartMetric.value==='pace'?pace(v).replace('/km',''):String(v)},
   splitLine:{lineStyle:{color:css.getPropertyValue('--border').trim(),type:'dashed'}}},
  series:persons.value.map(p=>({name:p.nickname,type:'bar',barMaxWidth:56,
   label:{show:true,position:'top',color:css.getPropertyValue('--muted').trim(),
    formatter:(r:{value:number|null})=>r.value==null?'暂无':chartMetric.value==='pace'?pace(r.value):r.value.toFixed(1)},
   data:[chartValue(p)]}))},true);
 chart.resize();
}
watch(chartMetric,()=>renderChart());
onMounted(async()=>{
 await loadMembers();
 if(host.value){observer=new ResizeObserver(()=>chart?.resize());observer.observe(host.value);}
});
onBeforeUnmount(()=>{observer?.disconnect();chart?.dispose();});
</script>
<template>
 <Spin :spinning="loading">
  <div class="toolbar">
   <Select v-model:value="selected" mode="multiple" :max-tag-count="4" :options="memberOptions"
    placeholder="选择 2～4 名成员" class="member-select"/>
   <Segmented v-model:value="type" :options="typeOptions"/>
   <DatePicker.RangePicker v-if="type==='CUSTOM'" v-model:value="range" value-format="YYYY-MM-DD"/>
   <button type="button" class="studio-button primary" :disabled="loading" @click="compare">开始对比</button>
  </div>
  <p class="hint" v-if="type==='SINGLE'">单次 PK：逐项判胜负，每项胜者得 1 分；心率按跑步效率（同等心率下速度越快越好）计分，差距太小判平局，缺失项不判负。只对比成员授权共享的记录。</p>
  <p class="hint" v-else>只对比成员授权共享的记录；未共享或无真实数据的指标显示「暂无数据」。最佳成绩按达标记录平均配速折算。</p>
  <template v-if="persons.length">
   <div v-if="type==='SINGLE'" class="single-pickers">
    <label v-for="p in persons" :key="p.userId"><span>{{p.nickname}} 的运动记录</span>
     <Select v-model:value="chosenActivity[p.userId]" :options="activityOptions(p)"
      placeholder="暂无共享记录" class="activity-select" @change="compare"/></label>
   </div>
   <div class="person-heads" :style="{gridTemplateColumns:'150px repeat('+persons.length+',minmax(0,1fr))'}">
    <span></span>
    <div v-for="(p,index) in persons" :key="p.userId" class="person-head">
     <img v-if="p.avatar" :src="p.avatar" alt=""/><i v-else :style="{background:colors[index]}">{{p.nickname.slice(0,1)}}</i>
     <strong>{{p.nickname}}{{p.self?'（我）':''}}
      <span v-if="isSingle" class="pk-score" :class="{champion:pkRanking[0]?.userId===p.userId&&(pkPoints[p.userId]??0)>(pkPoints[pkRanking[1]?.userId]??0)}">{{pkPoints[p.userId]??0}} 分<span v-if="pkRanking[0]?.userId===p.userId&&(pkPoints[p.userId]??0)>(pkPoints[pkRanking[1]?.userId]??0)"> · 胜者</span></span></strong>
     <small>{{type==='SINGLE'?(p.activityLabel||'暂无共享记录'):(p.runnerCode||'—')}}</small>
    </div>
   </div>
   <div v-if="isSingle" class="pk-summary">
    <div class="pk-bar" v-if="pkTotalPoints>0">
     <i v-for="(p,index) in persons" :key="p.userId"
      :style="{flexGrow:pkPoints[p.userId]??0,background:colors[index]}"></i>
    </div>
    <p class="pk-verdict">{{pkVerdict}}</p>
    <p v-if="persons.length>2" class="pk-ranking">排名：{{pkRanking.map((p,i)=>(i+1)+'. '+p.nickname+'（'+(pkPoints[p.userId]??0)+' 分）').join('　')}}</p>
   </div>
   <div class="compare-table">
    <template v-if="isSingle">
     <div v-for="row in pkRows" :key="row.label" class="compare-row"
      :style="{gridTemplateColumns:'150px repeat('+persons.length+',minmax(0,1fr))'}">
      <span class="metric-label">{{row.label}}<small v-if="!row.scored">（不计分）</small></span>
      <span v-for="p in persons" :key="p.userId"
       :class="{missing:row.value(p)==='-',winner:rowWinner(row)===p.userId}">
       {{row.value(p)}}<em v-if="rowWinner(row)===p.userId" class="win-badge">胜</em></span>
     </div>
    </template>
    <template v-else>
     <div v-for="row in metricRows" :key="row.label" class="compare-row"
      :style="{gridTemplateColumns:'150px repeat('+persons.length+',minmax(0,1fr))'}">
      <span class="metric-label">{{row.label}}</span>
      <span v-for="p in persons" :key="p.userId" :class="{missing:row.value(p)==='暂无数据'}">{{row.value(p)}}</span>
     </div>
    </template>
   </div>
   <template v-if="!isSingle">
   <div class="chart-head">
    <h3>图表对比</h3>
    <Segmented v-model:value="chartMetric" :options="[
     {value:'distance',label:'总跑量'},{value:'pace',label:'平均配速'},
     {value:'count',label:'次数'},{value:'longest',label:'最长距离'}]"/>
   </div>
   <div ref="host" class="compare-chart"></div>
   </template>
  </template>
  <Empty v-else-if="!loading" description="选择 2～4 名成员后开始对比"/>
 </Spin>
</template>
<style scoped>
.toolbar{display:flex;align-items:center;gap:12px;flex-wrap:wrap;margin-bottom:8px}
.member-select{min-width:320px;max-width:480px;flex:1}
.studio-button.primary{background:var(--accent);border-color:var(--accent);color:var(--on-accent,#fff)}
.hint{color:var(--muted);font-size:12px;margin:0 0 16px}
.single-pickers{display:flex;gap:16px;flex-wrap:wrap;margin-bottom:16px}
.single-pickers label{display:flex;flex-direction:column;gap:6px;font-size:12px;color:var(--muted)}
.activity-select{width:300px}
.person-heads{display:grid;gap:12px;margin-bottom:10px}
.person-head{display:flex;flex-direction:column;align-items:center;gap:4px;text-align:center}
.person-head img,.person-head i{width:48px;height:48px;border-radius:50%;object-fit:cover}
.person-head i{display:grid;place-items:center;font-style:normal;font-weight:700;color:#fff;font-size:19px}
.person-head small{color:var(--muted);font-size:12px}
.compare-table{border:1px solid var(--border);border-radius:10px;overflow:hidden}
.compare-row{display:grid;gap:12px;align-items:center;padding:11px 16px;border-top:1px solid var(--border);font-size:14px;text-align:center}
.compare-row:first-child{border-top:0}
.metric-label{text-align:left;color:var(--muted);font-size:13px;font-weight:600}
.compare-row .missing{color:var(--muted);font-size:12px}
.chart-head{display:flex;align-items:center;justify-content:space-between;gap:12px;flex-wrap:wrap;margin:20px 0 4px}
.chart-head h3{margin:0;font-size:16px}
.compare-chart{width:100%;height:320px}
.pk-score{display:inline-block;margin-left:6px;padding:1px 8px;border-radius:999px;font-size:12px;
 background:var(--surface-muted,rgba(127,127,127,.14));color:var(--muted);vertical-align:2px}
.pk-score.champion{background:var(--accent);color:var(--on-accent,#fff)}
.pk-summary{margin:0 0 14px}
.pk-bar{display:flex;gap:3px;height:8px;border-radius:999px;overflow:hidden;margin-bottom:8px}
.pk-bar i{display:block;min-width:0;flex-basis:0}
.pk-verdict{margin:0;font-size:14px;font-weight:600}
.pk-ranking{margin:4px 0 0;color:var(--muted);font-size:12px}
.compare-row .winner{font-weight:700;color:var(--accent)}
.win-badge{display:inline-block;margin-left:6px;padding:0 6px;border-radius:999px;font-style:normal;
 font-size:11px;line-height:18px;background:var(--accent);color:var(--on-accent,#fff);vertical-align:1px}
.metric-label small{font-weight:400}
.compare-chart :deep(svg){width:100%;height:100%;fill:initial;stroke:none;stroke-width:initial}
@media(max-width:900px){.member-select{min-width:100%}.activity-select{width:100%}}
</style>
