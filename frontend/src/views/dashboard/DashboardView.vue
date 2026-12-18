<script setup lang="ts">
import { computed, onMounted, onBeforeUnmount, onActivated, onDeactivated, ref } from 'vue';
import { Alert, Empty, Spin } from 'ant-design-vue';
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
import {useAuthStore} from '../../stores/auth';const auth=useAuthStore();
const clock=ref(new Date());
const greeting=computed(()=>{const hour=clock.value.getHours();return (hour<6?'夜深了':hour<12?'上午好':hour<18?'下午好':'晚上好')+'，跑虫';});
const welcomeDate=computed(()=>clock.value.toLocaleDateString('zh-CN',{year:'numeric',month:'long',day:'numeric',weekday:'long'})+' · 每一步，都是给自己的奖励。');
const data = ref<Overview>(); const loading = ref(false); const error = ref(''); const updatedAt = ref('');
const current = computed(() => data.value?.current); const metrics = computed(() => current.value?.metrics);
const cards=computed(()=>[{key:'distance',title:'累计跑量',value:distance(metrics.value?.distanceM),unit:'km',hint:'所有已保存的跑步记录',icon:'route' as const,tone:'blue'},{key:'runs',title:'跑步次数',value:metrics.value?.runCount??'—',unit:'次',hint:'训练时长 '+duration(metrics.value?.durationS),icon:'run' as const,tone:'green'},{key:'pace',title:'平均配速',value:pace(metrics.value?.averagePaceSeconds),hint:'按有效跑步距离加权',icon:'gauge' as const,tone:'amber'},{key:'heart',title:'平均心率',value:metrics.value?.averageHeartRate==null?'—':Math.round(metrics.value.averageHeartRate),unit:'bpm',hint:'按有效训练时长加权',icon:'heart' as const,tone:'rose'}]);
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
function start() { if(active)return;active=true;void refresh(!!data.value);timer=setInterval(backgroundRefresh,15000);window.addEventListener('focus',backgroundRefresh);document.addEventListener('visibilitychange',backgroundRefresh); }
function stop() { active=false;if(timer)clearInterval(timer);timer=undefined;window.removeEventListener('focus',backgroundRefresh);document.removeEventListener('visibilitychange',backgroundRefresh); }
onMounted(start);onActivated(start);onDeactivated(stop);onBeforeUnmount(()=>{stop();++request;});
</script>
<template>
 <Alert v-if="error" type="error" show-icon :message="error" description="暂时无法更新运动数据，请稍后重试。" class="page-alert"/>
 <Spin :spinning="loading">
  <VbenWorkbenchHeader :title="greeting" :description="welcomeDate"><div class="welcome-total"><span><StudioIcon name="route"/>累计跑量</span><strong>{{distance(data?.lifetime.distanceM)}}<small>km</small></strong></div><div class="welcome-total"><span><StudioIcon name="trophy"/>累计跑步</span><strong>{{data?.lifetime.runCount??'—'}}<small>次</small></strong></div></VbenWorkbenchHeader>
  <VbenOverviewCards :items="cards"/>
  <div class="workbench-body"><section class="panel workbench-trend"><div class="vben-quick-nav workbench-actions"><RouterLink to="/activities"><span class="nav-tile-icon tone-blue"><StudioIcon name="run"/></span><div><strong>运动记录</strong><small>查看每次跑步的完整详情</small></div><StudioIcon name="arrow"/></RouterLink><RouterLink to="/analytics"><span class="nav-tile-icon tone-green"><StudioIcon name="dashboard"/></span><div><strong>数据分析</strong><small>看见跑量、配速与心率趋势</small></div><StudioIcon name="arrow"/></RouterLink><RouterLink v-if="auth.can('device:manage')" to="/devices"><span class="nav-tile-icon tone-amber"><StudioIcon name="server"/></span><div><strong>设备管理</strong><small>连接设备，自动同步运动</small></div><StudioIcon name="arrow"/></RouterLink></div><div class="panel-heading"><div><h2 class="color-panel-title"><StudioIcon name="route"/>跑量趋势</h2><p>{{current?.granularity==='MONTH'?'每月':'每日'}}跑步距离</p></div><RouterLink to="/analytics">详细分析 →</RouterLink></div><RunningTrendChart :points="current?.trend??[]" metric="distanceM" :empty="!metrics?.runCount||metrics.distanceM===null" label="跑量趋势"/></section>
   <section class="panel workbench-recent"><div class="panel-heading"><div><h2 class="color-panel-title"><StudioIcon name="run"/>最近跑步</h2><p>最近已保存的跑步记录</p></div><RouterLink to="/activities">全部记录 →</RouterLink></div><div class="recent-list"><Empty v-if="!current?.recentActivities.length" :image="Empty.PRESENTED_IMAGE_SIMPLE" :description="error?'运动数据暂时不可用':'当前范围还没有跑步记录'"/><RouterLink v-for="record in current?.recentActivities.slice(0,5)??[]" :key="record.id" :to="'/activities/'+record.id" class="workbench-record"><span class="record-icon"><StudioIcon name="run"/></span><div class="record-name"><strong>{{record.activityName}}</strong><small class="record-meta"><SourceBrand :provider="record.providerCode" compact/>{{date(record.startTime)}} · {{sport(record.sportType)}}</small></div><div class="record-result"><strong>{{distance(record.distanceM)}} km</strong><small>{{pace(record.averagePaceSeconds)}}</small></div></RouterLink><RouterLink v-if="!current?.recentActivities.length&&!error&&auth.can('device:manage')" to="/devices" class="studio-button empty-connect">管理设备</RouterLink></div></section>
  </div>

  <div class="workbench-updated"><span>运动数据自动更新</span><span v-if="updatedAt">更新于 {{updatedAt}}</span></div>
 </Spin>
</template>
