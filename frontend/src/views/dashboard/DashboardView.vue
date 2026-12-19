<script setup lang="ts">
import { computed, onMounted, onBeforeUnmount, onActivated, onDeactivated, ref } from 'vue';
import { useRouter } from 'vue-router';
import { Empty, Spin } from 'ant-design-vue';
import {toastOnError} from '../../error-toast';
import { studioApi } from '../../api/studio';
import { errorMessage } from '../../api/client';
import type { Overview } from '../../types/api';
import { distance, duration, pace, sport } from '../activities/format';
import RunningTrendChart from '../analytics/RunningTrendChart.vue';
import '../analytics/analytics.css';
import StudioIcon from '../../components/StudioIcon.vue';
import VbenWorkbenchHeader from '../../components/vben/VbenWorkbenchHeader.vue';
import VbenOverviewCards from '../../components/vben/VbenOverviewCards.vue';
import SourceBrand from '../../components/SourceBrand.vue';
import ActivityRoutePreview from '../activities/ActivityRoutePreview.vue';
import {useAuthStore} from '../../stores/auth';const auth=useAuthStore();
const router=useRouter();
const clock=ref(new Date());
const greeting=computed(()=>{const hour=clock.value.getHours();return (hour<6?'夜深了':hour<12?'上午好':hour<18?'下午好':'晚上好')+'，跑虫';});
const welcomeDate=computed(()=>clock.value.toLocaleDateString('zh-CN',{year:'numeric',month:'long',day:'numeric',weekday:'long'}));
const data = ref<Overview>(); const loading = ref(false); const error = ref('');toastOnError(error); const updatedAt = ref('');
const current = computed(() => data.value?.current);
const WEEK_GOAL_KM=30;
const weekKm=computed(()=>(data.value?.week.distanceM??0)/1000);
const weekPercent=computed(()=>Math.min(100,Math.round(weekKm.value/WEEK_GOAL_KM*100)));
const ringDash=computed(()=>`${(weekPercent.value/100*2*Math.PI*34).toFixed(1)} ${(2*Math.PI*34).toFixed(1)}`);
function percentChange(now:number|null|undefined,before:number|null|undefined){if(now==null||before==null||before===0)return null;return Math.round((now-before)/before*100);}
const monthDistanceChange=computed(()=>percentChange(data.value?.month.distanceM,data.value?.lastMonth.distanceM));
const paceChange=computed(()=>{const now=data.value?.month.averagePaceSeconds,before=data.value?.lastMonth.averagePaceSeconds;if(now==null||before==null)return null;return Math.round(now-before);});
const cards=computed(()=>[
 {key:'week',title:'本周跑量',value:distance(data.value?.week.distanceM),unit:'km',hint:`${data.value?.week.runCount??0} 次 · 目标 ${WEEK_GOAL_KM}km 已完成 ${weekPercent.value}%`,icon:'route' as const,tone:'blue'},
 {key:'month',title:'本月跑量',value:distance(data.value?.month.distanceM),unit:'km',hint:`${data.value?.month.runCount??0} 次${monthDistanceChange.value==null?'':` · 较上月 ${monthDistanceChange.value>=0?'+':''}${monthDistanceChange.value}%`}`,icon:'dashboard' as const,tone:'green'},
 {key:'streak',title:'连续跑步',value:data.value?.streakDays??0,unit:'天',hint:`累计 ${distance(data.value?.lifetime.distanceM)} km · ${data.value?.lifetime.runCount??0} 次`,icon:'trophy' as const,tone:'amber'},
 {key:'pace',title:'本月平均配速',value:pace(data.value?.month.averagePaceSeconds),hint:paceChange.value==null?'上月无可比数据':paceChange.value===0?'与上月持平':`较上月${paceChange.value<0?'快':'慢'} ${Math.abs(paceChange.value)} 秒/公里`,icon:'gauge' as const,tone:'rose'}]);
const trendMode=ref<'WEEK'|'MONTH'>('MONTH');
const trendPoints=computed(()=>trendMode.value==='WEEK'?(data.value?.weeklyTrend??[]):(current.value?.trend??[]));
const trendEmpty=computed(()=>!trendPoints.value.some(p=>(p.metrics.distanceM??0)>0));
function trendLabel(period:string,index:number){
 if(trendMode.value==='WEEK'){const d=new Date(period+'T00:00:00');return `${d.getMonth()+1}/${d.getDate()}周`;}
 const first=index===0,last=index===trendPoints.value.length-1;
 return period+(first?' 起':last?' 未完':'');
}
const trendExtras=computed(()=>({labels:true,averageLine:true,hideLegend:true,incompleteLast:true,periodLabel:trendLabel}));
let active = false; let request = 0; let timer: ReturnType<typeof setInterval> | undefined;
async function refresh(quiet = false) {
 clock.value=new Date();
 const id = ++request;
 if (!quiet) loading.value = true;
 try { const result = await studioApi.overview('ALL'); if (id === request) { data.value = result; error.value = ''; updatedAt.value = new Date().toLocaleTimeString('zh-CN',{hour12:false}); } }
 catch (cause) { if (id === request) { error.value = errorMessage(cause); data.value = undefined; } }
 finally { if (id === request) loading.value = false; }
}
function backgroundRefresh() { if (document.visibilityState === 'visible' && !loading.value) void refresh(true); }
function date(value: string) { return new Date(value).toLocaleString('zh-CN',{timeZone:'Asia/Shanghai',hour12:false,month:'numeric',day:'numeric',hour:'2-digit',minute:'2-digit'}); }
function recordTitle(name:string,sportType:string){const cleaned=(name||'').replace(/户外跑步/g,'户外跑').trim();return cleaned||sport(sportType);}
function start() { if(active)return;active=true;void refresh(!!data.value);timer=setInterval(backgroundRefresh,15000);window.addEventListener('focus',backgroundRefresh);document.addEventListener('visibilitychange',backgroundRefresh); }
function stop() { active=false;if(timer)clearInterval(timer);timer=undefined;window.removeEventListener('focus',backgroundRefresh);document.removeEventListener('visibilitychange',backgroundRefresh); }
onMounted(start);onActivated(start);onDeactivated(stop);onBeforeUnmount(()=>{stop();++request;});
</script>
<template>
 <Spin :spinning="loading">
  <VbenWorkbenchHeader :title="greeting" :description="welcomeDate">
   <div class="week-ring" :aria-label="`本周跑量 ${weekKm.toFixed(2)} 公里，周目标 ${WEEK_GOAL_KM} 公里，完成 ${weekPercent}%`">
    <svg viewBox="0 0 84 84" aria-hidden="true"><circle cx="42" cy="42" r="34" fill="none" stroke="var(--blue-soft)" stroke-width="8"/><circle cx="42" cy="42" r="34" fill="none" stroke="var(--blue)" stroke-width="8" stroke-linecap="round" :stroke-dasharray="ringDash" transform="rotate(-90 42 42)"/></svg>
    <div class="week-ring-text"><strong>{{weekKm.toFixed(1)}}<small>km</small></strong><span>本周 · 目标 {{WEEK_GOAL_KM}}km</span></div>
   </div>
  </VbenWorkbenchHeader>
  <section v-if="data?.duplicates.length" class="panel duplicate-alert">
   <div class="duplicate-head"><StudioIcon name="heart"/><strong>疑似重复记录待确认（{{data.duplicates.length}} 组）</strong><span>同时间多设备记录可能重复计入累计，请核对后删除多余一条，系统不会自动删除。</span></div>
   <div v-for="group in data.duplicates" :key="group.startTime" class="duplicate-group">
    <span class="duplicate-time">{{date(group.startTime)}}</span>
    <RouterLink v-for="record in group.records" :key="record.id" :to="'/activities/'+record.id" class="duplicate-record">
     <SourceBrand :provider="record.providerCode" compact/><span>{{distance(record.distanceM)}} km · {{duration(record.durationS)}} · {{pace(record.averagePaceSeconds)}}</span>
    </RouterLink>
   </div>
  </section>
  <VbenOverviewCards :items="cards"/>
  <div class="workbench-body">
   <section class="panel workbench-trend">
    <div class="panel-heading"><div><h2 class="color-panel-title"><StudioIcon name="route"/>跑量趋势</h2><p>{{trendMode==='WEEK'?'近 12 周':'每月'}}跑步距离（公里）</p></div>
     <div class="trend-switch"><button type="button" :class="{active:trendMode==='WEEK'}" @click="trendMode='WEEK'">周</button><button type="button" :class="{active:trendMode==='MONTH'}" @click="trendMode='MONTH'">月</button><RouterLink to="/analytics">详细分析 →</RouterLink></div>
    </div>
    <RunningTrendChart :points="trendPoints" metric="distanceM" :empty="trendEmpty" label="跑量趋势" :extras="trendExtras"/>
   </section>
   <section class="panel workbench-recent">
    <div class="panel-heading"><div><h2 class="color-panel-title"><StudioIcon name="run"/>最近跑步</h2><p>最近已保存的跑步记录</p></div><RouterLink to="/activities">全部记录 →</RouterLink></div>
    <div class="recent-list">
     <Empty v-if="!current?.recentActivities.length" :image="Empty.PRESENTED_IMAGE_SIMPLE" :description="error?'运动数据暂时不可用':'当前范围还没有跑步记录'"/>
     <article v-for="record in current?.recentActivities.slice(0,5)??[]" :key="record.id" class="workbench-record">
      <div class="record-thumb"><ActivityRoutePreview :activity-id="record.id" :provider="record.providerCode" :sport-type="record.sportType" :activity-name="record.activityName" :route-status="record.routeStatus" @detail="router.push('/activities/'+record.id)"/></div>
      <RouterLink :to="'/activities/'+record.id" class="record-main">
       <span class="record-name"><strong>{{recordTitle(record.activityName,record.sportType)}}</strong>
       <small class="record-meta"><SourceBrand :provider="record.providerCode" compact/>{{date(record.startTime)}} · {{sport(record.sportType)}}</small>
       <small class="record-detail">{{duration(record.durationS)}}<template v-if="record.averageHeartRate!=null"> · 心率 {{Math.round(record.averageHeartRate)}} bpm</template></small></span>
       <span class="record-result"><strong>{{distance(record.distanceM)}} km</strong><small>{{pace(record.averagePaceSeconds)}}</small></span>
      </RouterLink>
     </article>
     <RouterLink v-if="!current?.recentActivities.length&&!error&&auth.can('device:manage')" to="/devices" class="studio-button empty-connect">管理设备</RouterLink>
    </div>
   </section>
  </div>
  <div class="workbench-updated"><span>运动数据自动更新</span><span v-if="updatedAt">更新于 {{updatedAt}}</span></div>
 </Spin>
</template>
<style scoped>
.week-ring{position:relative;width:96px;height:96px;flex-shrink:0}
.week-ring svg{width:96px;height:96px}
.week-ring-text{position:absolute;inset:0;display:grid;place-content:center;text-align:center}
.week-ring-text strong{font-size:17px;font-variant-numeric:tabular-nums}
.week-ring-text small{font-size:11px;color:var(--muted);margin-left:2px}
.week-ring-text span{font-size:9px;white-space:nowrap;color:var(--muted)}
.duplicate-alert{padding:16px 20px;margin-bottom:16px;border-left:3px solid #f59e0b}
.duplicate-head{display:flex;gap:8px;align-items:center;flex-wrap:wrap}
.duplicate-head svg{width:18px;color:#f59e0b}
.duplicate-head span{font-size:12px;color:var(--muted)}
.duplicate-group{display:flex;gap:10px;align-items:center;flex-wrap:wrap;padding:10px 0 0}
.duplicate-time{font-size:12px;color:var(--muted);min-width:86px}
.duplicate-record{display:inline-flex;gap:8px;align-items:center;font-size:12px;color:var(--text);border:1px solid var(--border);border-radius:8px;padding:6px 10px}
.duplicate-record:hover{color:var(--blue);text-decoration:none}
.trend-switch{display:flex;gap:6px;align-items:center}
.trend-switch button{border:1px solid var(--border);background:var(--surface);color:var(--muted);border-radius:7px;padding:4px 12px;cursor:pointer;font-size:12px}
.trend-switch button.active{background:var(--blue);border-color:var(--blue);color:#fff}
.trend-switch a{margin-left:6px}
.workbench-record{align-items:stretch}
.record-thumb{width:96px;flex-shrink:0;--route-preview-height:64px}
.record-main{display:flex;flex:1;min-width:0;gap:12px;align-items:center;color:var(--text)}
.record-main:hover{text-decoration:none;color:var(--blue)}
.record-detail{color:var(--muted)}
@media(max-width:760px){.record-thumb{width:72px}}
</style>
