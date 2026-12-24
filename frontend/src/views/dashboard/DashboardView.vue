<script setup lang="ts">
import { computed, onMounted, onBeforeUnmount, onActivated, onDeactivated, ref, watch } from 'vue';
import { useRouter } from 'vue-router';
import { Empty, Spin, message } from 'ant-design-vue';
import {toastOnError} from '../../error-toast';
import { studioApi } from '../../api/studio';
import { errorMessage } from '../../api/client';
import type { Overview } from '../../types/api';
import { distance, duration, pace, sport } from '../activities/format';
import RunningTrendChart from '../analytics/RunningTrendChart.vue';
import '../analytics/analytics.css';
import StudioIcon from '../../components/StudioIcon.vue';
import type {StudioIconName} from '../../types/icon';
import VbenWorkbenchHeader from '../../components/vben/VbenWorkbenchHeader.vue';
import VbenOverviewCards from '../../components/vben/VbenOverviewCards.vue';
import SourceBrand from '../../components/SourceBrand.vue';
import ActivityRoutePreview from '../activities/ActivityRoutePreview.vue';
import {useAuthStore} from '../../stores/auth';const auth=useAuthStore();
import {useAutoSyncStore} from '../../stores/auto-sync';const autoSync=useAutoSyncStore();
import AutoSyncStatus from '../../components/AutoSyncStatus.vue';
const router=useRouter();
const clock=ref(new Date());
const greeting=computed(()=>{const hour=clock.value.getHours();return (hour<6?'夜深了':hour<12?'上午好':hour<18?'下午好':'晚上好')+'，跑虫';});
const welcomeDate=computed(()=>clock.value.toLocaleDateString('zh-CN',{year:'numeric',month:'long',day:'numeric',weekday:'long'}));
const data = ref<Overview>(); const loading = ref(false); const error = ref('');toastOnError(error); const updatedAt = ref('');
const current = computed(() => data.value?.current);
const weekKm=computed(()=>(data.value?.week.distanceM??0)/1000);
const goals=computed(()=>data.value?.goals);
const weekGoalKm=computed(()=>goals.value?.weekGoalKm??null);
const weekPercent=computed(()=>weekGoalKm.value?Math.min(100,Math.round(weekKm.value/weekGoalKm.value*100)):0);
type GoalKey='week'|'month'|'year';
const goalRows=computed(()=>[
 {key:'week' as GoalKey,label:'周目标',goal:goals.value?.weekGoalKm??null,done:goals.value?.weekDoneKm??weekKm.value,max:500,tone:'var(--blue)'},
 {key:'month' as GoalKey,label:'月目标',goal:goals.value?.monthGoalKm??null,done:goals.value?.monthDoneKm??0,max:2000,tone:'#16a34a'},
 {key:'year' as GoalKey,label:'年目标',goal:goals.value?.yearGoalKm??null,done:goals.value?.yearDoneKm??0,max:20000,tone:'#d97706'}]);
const editingGoal=ref<GoalKey|null>(null);const goalInput=ref('');const savingGoal=ref(false);
function goalPercent(row:{goal:number|null;done:number}){return row.goal?Math.round(row.done/row.goal*100):0;}
function startEditGoal(row:{key:GoalKey;goal:number|null}){editingGoal.value=row.key;goalInput.value=row.goal==null?'':String(row.goal);}
async function saveGoal(row:{key:GoalKey;label:string;max:number},clear=false){
 const raw=String(goalInput.value).trim();const value=clear||raw===''?null:Number(raw);
 if(value!=null&&(!Number.isFinite(value)||value<=0||value>row.max)){message.error(`${row.label}需在 0-${row.max} km 之间，留空表示未设置`);return;}
 const next={weekGoalKm:goals.value?.weekGoalKm??null,monthGoalKm:goals.value?.monthGoalKm??null,yearGoalKm:goals.value?.yearGoalKm??null};
 next[`${row.key}GoalKm` as const]=value;savingGoal.value=true;
 try{const updated=await studioApi.updateGoals(next);if(data.value)data.value={...data.value,goals:updated};editingGoal.value=null;message.success(clear?`${row.label}已清空`:`${row.label}已保存`);}
 catch(cause){message.error(errorMessage(cause));}finally{savingGoal.value=false;}
}
function percentChange(now:number|null|undefined,before:number|null|undefined){if(now==null||before==null||before===0)return null;return Math.round((now-before)/before*100);}
const monthDistanceChange=computed(()=>percentChange(data.value?.month.distanceM,data.value?.lastMonth.distanceM));
const paceChange=computed(()=>{const now=data.value?.month.averagePaceSeconds,before=data.value?.lastMonth.averagePaceSeconds;if(now==null||before==null)return null;return Math.round(now-before);});
const cards=computed(()=>[
 {key:'week',title:'本周跑量',value:distance(data.value?.week.distanceM),unit:'km',hint:`${data.value?.week.runCount??0} 次${weekGoalKm.value?` · 目标 ${weekGoalKm.value}km 已完成 ${weekPercent.value}%`:' · 未设置周目标'}`,icon:'route' as const,tone:'blue'},
 {key:'month',title:'本月跑量',value:distance(data.value?.month.distanceM),unit:'km',hint:`${data.value?.month.runCount??0} 次${monthDistanceChange.value==null?'':` · 较上月 ${monthDistanceChange.value>=0?'+':''}${monthDistanceChange.value}%`}`,icon:'dashboard' as const,tone:'green'},
 {key:'streak',title:'连续跑步',value:data.value?.streakDays??0,unit:'天',hint:`累计 ${distance(data.value?.lifetime.distanceM)} km · ${data.value?.lifetime.runCount??0} 次`,icon:'trophy' as const,tone:'amber'},
 {key:'pace',title:'本月平均配速',value:pace(data.value?.month.averagePaceSeconds),hint:paceChange.value==null?'上月无可比数据':paceChange.value===0?'与上月持平':`较上月${paceChange.value<0?'快':'慢'} ${Math.abs(paceChange.value)} 秒/公里`,icon:'gauge' as const,tone:'rose'}]);
const quickNav=computed(()=>{const items:{label:string;to:string;icon:StudioIconName;permission:string;tone:string}[]=[
 {label:'运动记录',to:'/activities',icon:'run',permission:'running:access',tone:'#2563eb'},
 {label:'设备管理',to:'/devices',icon:'server',permission:'device:manage',tone:'#0891b2'},
 {label:'数据分析',to:'/analytics',icon:'chart',permission:'running:access',tone:'#7c3aed'},
 {label:'手动导入',to:'/fit-import',icon:'file',permission:'fit:import',tone:'#d97706'},
 {label:'跑团广场',to:'/club/plaza',icon:'users',permission:'club:access',tone:'#16a34a'},
 {label:'全站排行榜',to:'/ranking',icon:'trophy',permission:'ranking:access',tone:'#ca8a04'},
 {label:'马拉松日历',to:'/races',icon:'calendar',permission:'race:access',tone:'#db2777'},
 {label:'个人中心',to:'/profile',icon:'user',permission:'running:access',tone:'#64748b'},
 ];return items.filter(item=>auth.can(item.permission));});
const trendMode=ref<'WEEK'|'MONTH'>('MONTH');
const trendPoints=computed(()=>{
 if(trendMode.value==='WEEK')return data.value?.weeklyTrend??[];
 const byMonth=new Map<string,{period:string;metrics:{distanceM:number}}>();
 for(const point of current.value?.trend??[]){
  const month=point.period.slice(0,7);
  const entry=byMonth.get(month)??{period:month,metrics:{distanceM:0}};
  entry.metrics.distanceM+=point.metrics.distanceM??0;byMonth.set(month,entry);
 }
 return [...byMonth.values()] as unknown as NonNullable<typeof data.value>['weeklyTrend'];
});
const trendEmpty=computed(()=>!trendPoints.value.some(p=>(p.metrics.distanceM??0)>0));
function trendLabel(period:string,index:number){
 if(trendMode.value==='WEEK'){const d=new Date(period+'T00:00:00');return `${d.getMonth()+1}/${d.getDate()}周`;}
 const first=index===0,last=index===trendPoints.value.length-1;
 return period+(first?' 起':last?' 未完':'');
}
const trendExtras=computed(()=>({labels:true,averageLine:true,hideLegend:true,incompleteLast:true,periodLabel:trendLabel}));
let active = false; let request = 0;
watch(()=>autoSync.finishedCount,()=>{if(active)void refresh(true);}); let timer: ReturnType<typeof setInterval> | undefined;
async function refresh(quiet = false) {
 clock.value=new Date();
 const id = ++request;
 if (!quiet) loading.value = true;
 try { const result = await studioApi.overview('ALL'); if (id === request) { data.value = result; error.value = ''; updatedAt.value = new Date().toLocaleTimeString('zh-CN',{hour12:false}); } }
 catch (cause) { if (id === request) { error.value = errorMessage(cause); data.value = undefined; } }
 finally { if (id === request) loading.value = false; }
}
function backgroundRefresh() { if (document.visibilityState === 'visible' && !loading.value) { void autoSync.ensure(); void refresh(true); } }
function date(value: string) { return new Date(value).toLocaleString('zh-CN',{timeZone:'Asia/Shanghai',hour12:false,month:'numeric',day:'numeric',hour:'2-digit',minute:'2-digit'}); }
function recordTitle(name:string,sportType:string){const cleaned=(name||'').replace(/户外跑步/g,'户外跑').trim();return cleaned||sport(sportType);}
function start() { if(active)return;active=true;void autoSync.ensure();void refresh(!!data.value);timer=setInterval(backgroundRefresh,15000);window.addEventListener('focus',backgroundRefresh);document.addEventListener('visibilitychange',backgroundRefresh); }
function stop() { active=false;if(timer)clearInterval(timer);timer=undefined;window.removeEventListener('focus',backgroundRefresh);document.removeEventListener('visibilitychange',backgroundRefresh); }
onMounted(start);onActivated(start);onDeactivated(stop);onBeforeUnmount(()=>{stop();++request;});
</script>
<template>
 <Spin :spinning="loading">
  <VbenWorkbenchHeader :title="greeting" :description="welcomeDate">
   <div v-if="weekGoalKm" class="week-goal" :aria-label="`本周跑量 ${weekKm.toFixed(2)} 公里，周目标 ${weekGoalKm} 公里，完成 ${weekPercent}%`">
    <div class="week-goal-head"><span>本周跑量</span><strong>{{weekKm.toFixed(1)}}<small> / {{weekGoalKm}} km</small></strong><em>{{weekPercent}}%</em></div>
    <div class="week-goal-bar"><i :style="{width:weekPercent+'%'}"/></div>
   </div>
  </VbenWorkbenchHeader>
  <div class="dashboard-sync-row"><AutoSyncStatus/></div>
  <VbenOverviewCards :items="cards"/>
  <nav v-if="quickNav.length" class="quick-nav" aria-label="快捷导航">
   <RouterLink v-for="item in quickNav" :key="item.to" :to="item.to" class="quick-nav-item" :style="{'--tone':item.tone}">
    <span class="quick-nav-icon"><StudioIcon :name="item.icon"/></span><span>{{item.label}}</span>
   </RouterLink>
  </nav>
  <div class="workbench-body">
   <div class="workbench-left">
   <section class="panel workbench-goals">
    <div class="panel-heading"><div><h2 class="color-panel-title"><StudioIcon name="trophy"/>跑步目标</h2><p>周 / 月 / 年目标完成进度</p></div></div>
    <div class="goal-list">
     <div v-for="row in goalRows" :key="row.key" class="goal-row">
      <div class="goal-head"><span class="goal-label">{{row.label}}</span>
       <template v-if="editingGoal===row.key">
        <span class="goal-edit"><input v-model="goalInput" type="number" min="0" :max="row.max" step="any" placeholder="km" @keyup.enter="saveGoal(row)"/><small>km</small>
        <button type="button" class="goal-btn primary" :disabled="savingGoal" @click="saveGoal(row)">保存</button>
        <button v-if="row.goal!=null" type="button" class="goal-btn" :disabled="savingGoal" @click="saveGoal(row,true)">清空</button>
        <button type="button" class="goal-btn" :disabled="savingGoal" @click="editingGoal=null">取消</button></span>
       </template>
       <template v-else>
        <span v-if="row.goal!=null" class="goal-value"><strong>{{row.done.toFixed(1)}}</strong> / {{row.goal}} km<em :class="{done:goalPercent(row)>=100}">{{goalPercent(row)>=100?'✓ 已完成':goalPercent(row)+'%'}}</em></span>
        <span v-else class="goal-unset">未设置，点右侧设置{{row.label}}</span>
        <button type="button" class="goal-btn" @click="startEditGoal(row)">{{row.goal!=null?'修改':'设置'}}</button>
       </template>
      </div>
      <div v-if="row.goal!=null" class="goal-bar"><i :style="{width:Math.min(100,goalPercent(row))+'%',background:goalPercent(row)>=100?'#16a34a':row.tone}"/></div>
     </div>
    </div>
   </section>
   <section class="panel workbench-trend">
    <div class="panel-heading"><div><h2 class="color-panel-title"><StudioIcon name="route"/>跑量趋势</h2><p>{{trendMode==='WEEK'?'近 12 周':'每月'}}跑步距离（公里）</p></div>
     <div class="trend-switch"><button type="button" :class="{active:trendMode==='WEEK'}" @click="trendMode='WEEK'">周</button><button type="button" :class="{active:trendMode==='MONTH'}" @click="trendMode='MONTH'">月</button><RouterLink to="/analytics">详细分析 →</RouterLink></div>
    </div>
    <RunningTrendChart :points="trendPoints" metric="distanceM" :empty="trendEmpty" label="跑量趋势" :extras="trendExtras"/>
   </section>
   </div>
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
.dashboard-sync-row{display:flex;justify-content:flex-end;min-height:0;margin:2px 0 6px}.dashboard-sync-row:empty{display:none}
.week-goal{width:240px;max-width:100%;flex-shrink:0}
.week-goal-head{display:flex;align-items:baseline;gap:8px;white-space:nowrap}
.week-goal-head span{font-size:12px;color:var(--muted)}
.week-goal-head strong{font-size:20px;font-variant-numeric:tabular-nums}
.week-goal-head small{font-size:12px;font-weight:400;color:var(--muted)}
.week-goal-head em{margin-left:auto;font-size:12px;font-style:normal;font-weight:600;color:var(--blue)}
.week-goal-bar{height:6px;margin-top:8px;border-radius:999px;background:var(--blue-soft);overflow:hidden}
.week-goal-bar i{display:block;height:100%;border-radius:inherit;background:var(--blue);transition:width .4s ease}
@media(max-width:760px){.week-goal{width:100%}}
.trend-switch{display:flex;gap:6px;align-items:center}
.trend-switch button{border:1px solid var(--border);background:var(--surface);color:var(--muted);border-radius:7px;padding:4px 12px;cursor:pointer;font-size:12px}
.trend-switch button.active{background:var(--accent);border-color:var(--accent);color:var(--on-accent,#fff)}
.trend-switch a{margin-left:6px}
.workbench-record{align-items:stretch}
.record-thumb{width:96px;flex-shrink:0;--route-preview-height:64px}
.record-main{display:flex;flex:1;min-width:0;gap:12px;align-items:center;color:var(--text)}
.record-main:hover{text-decoration:none;color:var(--blue)}
.record-detail{color:var(--muted)}
@media(max-width:760px){.record-thumb{width:72px}}

.quick-nav{display:flex;flex-wrap:wrap;gap:6px;margin-bottom:16px;padding:8px;background:var(--surface);border:1px solid var(--border);border-radius:10px;box-shadow:var(--shadow)}
.quick-nav-item{flex:1 1 118px;display:flex;align-items:center;justify-content:center;gap:9px;min-width:0;padding:8px 10px;border-radius:8px;color:var(--text);font-size:13px;font-weight:550;white-space:nowrap;transition:background-color .15s ease,color .15s ease}
.quick-nav-item:hover{background:var(--soft);color:var(--blue);text-decoration:none}
.quick-nav-icon{display:grid;place-items:center;width:32px;height:32px;flex-shrink:0;border-radius:9px;color:var(--tone);background:color-mix(in srgb,var(--tone) 12%,transparent)}
.quick-nav-icon svg{width:18px;height:18px}
@media(max-width:760px){.quick-nav-item{flex-basis:calc(50% - 6px);justify-content:flex-start}}
.workbench-left{display:flex;flex-direction:column;gap:16px;min-width:0}
.workbench-goals{padding-bottom:14px}
.goal-list{display:flex;flex-direction:column;gap:14px;padding:2px 22px 0}
.goal-head{display:flex;align-items:center;gap:10px;min-height:28px}
.goal-label{width:52px;flex-shrink:0;font-size:13px;font-weight:600}
.goal-value{font-size:13px;color:var(--muted);font-variant-numeric:tabular-nums}
.goal-value strong{font-size:16px;color:var(--text)}
.goal-value em{margin-left:8px;font-style:normal;font-weight:600;color:var(--blue)}
.goal-value em.done{color:#16a34a}
.goal-unset{font-size:12px;color:var(--muted)}
.goal-head .goal-btn{margin-left:auto}
.goal-edit{display:flex;align-items:center;gap:6px;margin-left:auto}
.goal-edit input{width:96px;padding:4px 8px;border:1px solid var(--border);border-radius:7px;background:var(--surface);color:var(--text);font-size:13px}
.goal-edit small{color:var(--muted)}
.goal-btn{border:1px solid var(--border);background:var(--surface);color:var(--muted);border-radius:7px;padding:3px 10px;cursor:pointer;font-size:12px;flex-shrink:0}
.goal-btn:hover{color:var(--blue);border-color:var(--blue)}
.goal-btn.primary{background:var(--accent);border-color:var(--accent);color:var(--on-accent,#fff)}
.goal-btn:disabled{opacity:.6;cursor:default}
.goal-bar{height:8px;margin-top:6px;border-radius:999px;background:var(--soft);overflow:hidden}
.goal-bar i{display:block;height:100%;border-radius:inherit;transition:width .4s ease}
:deep(.vben-overview-cards){gap:14px;margin-bottom:14px}
:deep(.vben-stat-card){padding:14px 18px}
:deep(.vben-stat-card .metric-number){font-size:24px;margin:7px 0 6px;line-height:1.25}
:deep(.vben-stat-card .stat-icon){width:32px;height:32px;border-radius:9px}
:deep(.vben-stat-card .stat-icon svg){width:20px;height:20px}
:deep(.vben-stat-card .stat-footer){padding-top:8px}
@media(max-width:760px){:deep(.vben-stat-card){padding:12px 14px}:deep(.vben-stat-card .metric-number){font-size:21px}}
</style>
