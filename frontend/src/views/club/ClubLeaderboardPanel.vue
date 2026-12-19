<script setup lang="ts">
import {computed,onActivated,onMounted,ref,watch} from 'vue';
import {Empty,Segmented,Select,Spin,message} from 'ant-design-vue';
import {clubStatsApi,roleLabels,type ClubLeaderboard} from '../../api/club';
import {errorMessage} from '../../api/client';

const props=defineProps<{clubId:string}>();
const period=ref('WEEK');const metric=ref('DISTANCE');
const data=ref<ClubLeaderboard>();const loading=ref(false);
const periodOptions=[{value:'WEEK',label:'本周'},{value:'MONTH',label:'本月'},{value:'TOTAL',label:'累计'}];
const metricOptions=[
 {value:'DISTANCE',label:'按总跑量'},{value:'COUNT',label:'按跑步次数'},
 {value:'PACE',label:'按平均配速'},{value:'LONGEST',label:'按最长距离'},{value:'DURATION',label:'按总时长'}];
const podium=computed(()=>data.value?.rows.slice(0,3)??[]);
const medals=['🥇','🥈','🥉'];
function km(m:number|null){return m==null?'暂无数据':(m/1000).toFixed(2)+' km';}
function pace(s:number|null){if(s==null)return '暂无数据';const p=Math.round(s);return Math.floor(p/60)+"'"+String(p%60).padStart(2,'0')+'"/km';}
function duration(s:number|null){if(s==null)return '暂无数据';const h=Math.floor(s/3600),m=Math.floor(s%3600/60);return h?h+' 小时 '+m+' 分':m+' 分';}
function headline(row:{totalDistanceM:number;runCount:number;averagePaceSeconds:number|null;longestDistanceM:number|null;totalDurationS:number|null}){
 if(metric.value==='COUNT')return row.runCount+' 次';
 if(metric.value==='PACE')return pace(row.averagePaceSeconds);
 if(metric.value==='LONGEST')return km(row.longestDistanceM);
 if(metric.value==='DURATION')return duration(row.totalDurationS);
 return km(row.totalDistanceM);
}
async function load(){
 loading.value=true;
 try{data.value=await clubStatsApi.leaderboard(props.clubId,period.value,metric.value);}
 catch(cause){message.error(errorMessage(cause));}
 finally{loading.value=false;}
}
onMounted(load);onActivated(load);watch(()=>props.clubId,load);
</script>
<template>
 <Spin :spinning="loading">
  <div class="toolbar">
   <Segmented v-model:value="period" :options="periodOptions" @change="load"/>
   <Select v-model:value="metric" :options="metricOptions" class="metric-select" @change="load"/>
   <span class="hint">只统计成员授权共享的有效跑步记录；自然周/月按北京时间</span>
  </div>
  <template v-if="data&&data.rows.length">
   <div class="podium">
    <div v-for="(row,index) in podium" :key="row.userId" class="podium-card" :class="'place-'+(index+1)">
     <div class="medal">{{medals[index]}}</div>
     <img v-if="row.avatar" :src="row.avatar" alt=""/>
     <div v-else class="avatar-fallback">{{row.nickname.slice(0,1)}}</div>
     <strong>{{row.nickname}}{{row.self?'（我）':''}}</strong>
     <span class="podium-value">{{headline(row)}}</span>
     <small>{{row.runCount}} 次 · {{km(row.totalDistanceM)}}</small>
    </div>
   </div>
   <div class="rank-table">
    <div class="row head"><span>排名</span><span>成员</span><span>跑步次数</span><span>总跑量</span><span>平均配速</span><span>最长距离</span><span>总时长</span></div>
    <div v-for="row in data.rows" :key="row.userId" class="row" :class="{top:row.rank<=3,self:row.self}">
     <span class="rank">{{row.rank<=3?medals[row.rank-1]:row.rank}}</span>
     <span class="person"><img v-if="row.avatar" :src="row.avatar" alt=""/><i v-else>{{row.nickname.slice(0,1)}}</i>
      <span><strong>{{row.nickname}}{{row.self?'（我）':''}}</strong>
      <small>{{row.runnerCode||'—'}} · {{roleLabels[row.role]??row.role}}</small></span></span>
     <span>{{row.runCount}} 次</span><span>{{km(row.totalDistanceM)}}</span>
     <span>{{pace(row.averagePaceSeconds)}}</span><span>{{km(row.longestDistanceM)}}</span>
     <span>{{duration(row.totalDurationS)}}</span>
    </div>
   </div>
  </template>
  <Empty v-else-if="!loading" description="暂无排行榜数据"/>
 </Spin>
</template>
<style scoped>
.toolbar{display:flex;align-items:center;gap:12px;flex-wrap:wrap;margin-bottom:16px}
.metric-select{width:150px}.hint{color:var(--muted);font-size:12px}
.podium{display:grid;grid-template-columns:repeat(3,minmax(0,1fr));gap:16px;margin-bottom:18px}
.podium-card{display:flex;flex-direction:column;align-items:center;gap:5px;padding:20px 14px;border-radius:14px;border:1px solid var(--border);background:var(--surface);text-align:center}
.podium-card.place-1{background:linear-gradient(160deg,#fff7e0,#fff);border-color:#f5d67b;transform:translateY(-6px);box-shadow:0 10px 24px #f59e0b26}
.podium-card.place-2{background:linear-gradient(160deg,#f3f6fb,#fff);border-color:#cbd5e1}
.podium-card.place-3{background:linear-gradient(160deg,#fdf0e4,#fff);border-color:#e8c39a}
.medal{font-size:26px;line-height:1}
.podium-card img,.avatar-fallback{width:52px;height:52px;border-radius:50%;object-fit:cover;background:var(--blue-soft);display:grid;place-items:center;font-weight:700;font-size:20px;color:var(--blue-text)}
.podium-value{font-size:22px;font-weight:700;color:var(--blue-text)}
.podium-card small{color:var(--muted);font-size:12px}
.rank-table{border:1px solid var(--border);border-radius:10px;overflow:hidden}
.row{display:grid;grid-template-columns:64px 2fr 1fr 1fr 1fr 1fr 1fr;gap:12px;align-items:center;padding:12px 16px;border-top:1px solid var(--border);font-size:13px}
.row:first-child{border-top:0}.row.head{background:var(--blue-soft);color:var(--muted);font-size:12px;font-weight:600}
.row.top{background:#fffbeb}.row.self{box-shadow:inset 3px 0 0 var(--blue)}
.rank{font-size:16px;font-weight:700;text-align:center}
.person{display:flex;align-items:center;gap:10px;min-width:0}
.person img,.person i{width:36px;height:36px;border-radius:50%;object-fit:cover;flex-shrink:0}
.person i{display:grid;place-items:center;font-style:normal;font-weight:700;color:#fff;background:linear-gradient(135deg,#2563eb,#38bdf8)}
.person strong{display:block;font-size:14px}.person small{display:block;color:var(--muted);font-size:12px;margin-top:2px}
@media(max-width:900px){.row{grid-template-columns:48px 2fr 1fr 1fr}.row span:nth-child(5),.row span:nth-child(6),.row span:nth-child(7){display:none}.podium{grid-template-columns:1fr}.podium-card.place-1{transform:none}}
</style>
