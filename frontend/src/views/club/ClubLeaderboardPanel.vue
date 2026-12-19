<script setup lang="ts">
import {computed,onActivated,onMounted,ref,watch} from 'vue';
import {Empty,Pagination,Segmented,Select,Spin,message} from 'ant-design-vue';
import {clubStatsApi,roleLabels,type ClubLeaderboard} from '../../api/club';
import {errorMessage} from '../../api/client';

const props=defineProps<{clubId:string}>();
const period=ref('WEEK');const metric=ref('DISTANCE');
const data=ref<ClubLeaderboard>();const loading=ref(false);
const page=ref(1);const pageSize=ref(10);
const periodOptions=[{value:'WEEK',label:'本周'},{value:'MONTH',label:'本月'},{value:'TOTAL',label:'累计'}];
const metricOptions=[
 {value:'DISTANCE',label:'按总跑量'},{value:'COUNT',label:'按跑步次数'},
 {value:'PACE',label:'按平均配速'},{value:'LONGEST',label:'按最长距离'},{value:'DURATION',label:'按总时长'}];
const medals=['🥇','🥈','🥉'];
// 领奖台视觉顺序：左第二、中间第一、右第三
const podium=computed(()=>{
 const top=data.value?.rows.slice(0,3)??[];
 return [top[1],top[0],top[2]].filter(Boolean).map(row=>({row,place:row.rank}));
});
// 前三名已在领奖台展示，列表只显示第 4 名起的其余成员
const listRows=computed(()=>(data.value?.rows??[]).slice(3));
const pageRows=computed(()=>{
 const start=(page.value-1)*pageSize.value;
 return listRows.value.slice(start,start+pageSize.value);
});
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
 loading.value=true;page.value=1;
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
   <div class="toolbar-end"><slot name="toolbar-end"/></div>
  </div>
  <template v-if="data&&data.rows.length">
   <div class="podium">
    <div v-for="{row,place} in podium" :key="row.userId" class="podium-slot" :class="'place-'+place">
     <div class="podium-card">
      <div class="medal">{{medals[place-1]}}</div>
      <img v-if="row.avatar" :src="row.avatar" alt=""/>
      <div v-else class="avatar-fallback">{{row.nickname.slice(0,1)}}</div>
      <strong>{{row.nickname}}{{row.self?'（我）':''}}</strong>
      <span class="podium-value">{{headline(row)}}</span>
      <small>{{row.runCount}} 次 · {{pace(row.averagePaceSeconds)}}</small>
     </div>
     <div class="pedestal">{{place}}</div>
    </div>
   </div>
   <div class="rank-table">
    <div class="row head"><span>排名</span><span>成员</span><span>跑步次数</span><span>总跑量</span><span>平均配速</span><span>最长距离</span><span>总时长</span></div>
    <div v-for="row in pageRows" :key="row.userId" class="row" :class="{self:row.self}">
     <span class="rank">{{row.rank}}</span>
     <span class="person"><img v-if="row.avatar" :src="row.avatar" alt=""/><i v-else>{{row.nickname.slice(0,1)}}</i>
      <span class="person-text"><strong>{{row.nickname}}{{row.self?'（我）':''}}</strong>
      <small>{{row.runnerCode||'—'}} · {{roleLabels[row.role]??row.role}}</small></span></span>
     <span>{{row.runCount}} 次</span><span>{{km(row.totalDistanceM)}}</span>
     <span>{{pace(row.averagePaceSeconds)}}</span><span>{{km(row.longestDistanceM)}}</span>
     <span>{{duration(row.totalDurationS)}}</span>
    </div>
    <div v-if="listRows.length&&pageRows.length<pageSize" class="blank-space" :style="{height:((pageSize-pageRows.length)*40)+'px'}" aria-hidden="true"></div>
   </div>
   <div class="pager">
    <Pagination v-model:current="page" v-model:page-size="pageSize" :total="listRows.length"
     :page-size-options="['10','20']" show-size-changer size="small"
     :show-total="(total:number)=>'其余 '+total+' 人'"/>
   </div>
  </template>
  <Empty v-else-if="!loading" description="暂无排行榜数据"/>
 </Spin>
</template>
<style scoped>
.toolbar{display:flex;align-items:center;gap:12px;flex-wrap:wrap;margin-bottom:8px}
.metric-select{width:150px}
.toolbar-end{margin-left:auto;display:flex;align-items:center}
/* 领奖台：中间第一最高，左第二、右第三逐级降低，底部对齐 */
.podium{display:flex;align-items:flex-end;justify-content:center;gap:10px;max-width:640px;margin:0 auto 8px}
.podium-slot{flex:1;max-width:195px;display:flex;flex-direction:column}
.podium-card{display:flex;flex-direction:column;align-items:center;gap:1px;padding:6px 8px 6px;border-radius:14px 14px 0 0;border:1px solid var(--border);border-bottom:0;background:var(--surface);text-align:center}
.place-1 .podium-card{background:linear-gradient(160deg,#fff3cf,#fff);border-color:#f0cd6e;padding-top:8px}
.place-2 .podium-card{background:linear-gradient(160deg,#eef2f8,#fff);border-color:#c3cede}
.place-3 .podium-card{background:linear-gradient(160deg,#fbe9d7,#fff);border-color:#e2b98c}
.pedestal{display:grid;place-items:center;font-size:16px;line-height:1;font-weight:800;color:#fff;border-radius:0 0 10px 10px}
.place-1 .pedestal{height:28px;background:linear-gradient(180deg,#f6c453,#e8a91c)}
.place-2 .pedestal{height:22px;background:linear-gradient(180deg,#b8c4d6,#93a5bd)}
.place-3 .pedestal{height:16px;background:linear-gradient(180deg,#e0aa72,#c98a4b)}
.medal{font-size:16px;line-height:1}
.place-1 .medal{font-size:20px}
.podium-card img,.avatar-fallback{width:30px;height:30px;border-radius:50%;object-fit:cover;background:var(--blue-soft);display:grid;place-items:center;font-weight:700;font-size:14px;color:var(--blue-text)}
.place-1 .podium-card img,.place-1 .avatar-fallback{width:36px;height:36px;font-size:16px}
.podium-card strong{font-size:14px;max-width:100%;overflow:hidden;text-overflow:ellipsis;white-space:nowrap}
.place-1 .podium-card strong{font-size:15px}
.podium-value{font-size:15px;font-weight:700;color:var(--blue-text);line-height:1.2}
.place-1 .podium-value{font-size:18px}
.podium-card small{color:var(--muted);font-size:12px}
/* 列表：列宽放宽、数字右对齐，空白占位为纯空白不画行线 */
.rank-table{border:1px solid var(--border);border-radius:12px;overflow:hidden;background:var(--surface)}
.row{display:grid;grid-template-columns:64px minmax(220px,1.05fr) minmax(110px,.8fr) minmax(130px,.95fr) minmax(130px,.95fr) minmax(130px,.95fr) minmax(140px,1fr);column-gap:24px;align-items:center;height:40px;box-sizing:border-box;padding:0 22px;border-top:1px solid color-mix(in srgb,var(--border) 72%,transparent);font-size:14px;transition:background .15s}
.row>span:nth-child(n+3){text-align:right;font-variant-numeric:tabular-nums;white-space:nowrap}
.row:not(.head):hover{background:var(--blue-soft)}
.blank-space{background:transparent;border-top:1px solid color-mix(in srgb,var(--border) 72%,transparent)}
.row:first-child{border-top:0}.row.head{background:var(--blue-soft);color:var(--muted);font-size:12px;font-weight:600;height:34px;letter-spacing:.02em}
.row.self{box-shadow:inset 3px 0 0 var(--blue)}
.rank{font-size:16px;font-weight:700;text-align:center}
.person{display:flex;align-items:center;gap:11px;min-width:0}
.person img,.person i{width:28px;height:28px;border-radius:50%;object-fit:cover;flex-shrink:0}
.person i{display:grid;place-items:center;font-style:normal;font-weight:700;font-size:14px;color:#fff;background:linear-gradient(135deg,#2563eb,#38bdf8)}
.person-text{display:flex;flex-direction:column;gap:1px;min-width:0;line-height:1.25}
.person strong{font-size:14px;white-space:nowrap;overflow:hidden;text-overflow:ellipsis}
.person small{color:var(--muted);font-size:12px;white-space:nowrap;overflow:hidden;text-overflow:ellipsis}
.pager{display:flex;justify-content:flex-end;align-items:center;height:28px;margin-top:6px}
@media(max-width:1100px){.row{grid-template-columns:52px minmax(190px,1.4fr) repeat(5,minmax(96px,.75fr));column-gap:14px;padding:0 16px}}
@media(max-width:900px){.row{grid-template-columns:44px 2fr 1fr 1fr}.row>span:nth-child(5),.row>span:nth-child(6),.row>span:nth-child(7){display:none}.podium{gap:8px}}
</style>
