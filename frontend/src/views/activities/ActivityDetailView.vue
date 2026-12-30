<script setup lang="ts">
import { computed, onMounted, onBeforeUnmount, onActivated, onDeactivated, ref, watch } from 'vue';
import { useRoute, useRouter } from 'vue-router';
import { Alert, Button, Descriptions, Empty, Modal, Spin, Tabs, message } from 'ant-design-vue';
import { activityApi } from '../../api/activities';
import { errorMessage } from '../../api/client';
import { useTabsStore } from '../../stores/tabs';
import type { Activity } from '../../types/activity';
import {corosDetailApi,type CorosDetail,type CorosSummary} from '../../api/coros-detail';
import {garminDetailApi} from '../../api/garmin-detail';
import {get as apiGet} from '../../api/client';
const fitDetailApi={get:(id:string)=>apiGet<any>('/activities/'+id+'/fit-detail')};
import {huaweiDetailApi} from '../../api/huawei-detail';
import {get} from '../../api/client';
import type {ActivityRoute} from '../../api/activity-route';
import ActivityOverviewHeader from './ActivityOverviewHeader.vue';
import StudioIcon from '../../components/StudioIcon.vue';
import ActivityOverview from './ActivityOverview.vue';
import ActivityLapSegments from './ActivityLapSegments.vue';
import ActivityHeartZones from './ActivityHeartZones.vue';
import ActivityCompleteData from './ActivityCompleteData.vue';
import ActivitySeriesChart from './ActivitySeriesChart.vue';
import {fitSeries,gapPaceSeconds,lapSeries,seriesFor,sampleSourceLabel,bestPaceOf,type ActivitySamples} from './overview-data';
import ActivityEditor from './ActivityEditor.vue';
import ActivityRaceTagModal from './ActivityRaceTagModal.vue';
import SharePosterModal from './SharePosterModal.vue';
import type {PosterData} from '../../api/poster';
import {useAuthStore} from '../../stores/auth';
import {activityTabTitle} from './tab-title';
import {closeWorkspaceTab} from '../../router/tab-navigation';
import {clubApi,sharedDetailApi,type SharedFullDetail} from '../../api/club';
const props = defineProps<{ id: string; ownerId?: string }>(); const router = useRouter(); const routeQuery = useRoute();
const sharedMode=computed(()=>!!props.ownerId);
const shared=ref<SharedFullDetail>();
const ownGpsMode=ref<string>('DEFAULT');
const sharing=computed(()=>shared.value?.sharing??{detail:true,heartRate:true,dynamics:true,gps:true,gpsDisplayMode:ownGpsMode.value});
const backPath=computed(()=>{const from=routeQuery.query.from;return typeof from==='string'&&from.startsWith('/')?from:(props.ownerId?'/profile/friend/'+props.ownerId:'/activities');});
const backLabel=computed(()=>backPath.value.startsWith('/club/')?'返回跑团':props.ownerId?'返回跑友主页':'返回列表'); const tabs = useTabsStore(); const data = ref<Activity>(); const summary = ref<CorosSummary>({}); const loading = ref(false); const error = ref(''); const editorOpen = ref(false); const posterOpen = ref(false); const authStore = useAuthStore(); const raceTagOpen = ref(false); const raceTagEligible = ref(false); const deleteOpen = ref(false); const removing = ref(false); let request = 0; let active = false;
const detail=ref<CorosDetail>();const route=ref<ActivityRoute>();const samples=ref<ActivitySamples>();const extraError=ref('');const selectedTab=ref('overview');let timer:ReturnType<typeof setInterval>|undefined;
const sampled=computed(()=>fitSeries(samples.value)),laps=computed(()=>lapSeries(detail.value));const paceSeries=computed(()=>seriesFor('pace',sampled.value,laps.value,samples.value?.source)),heartSeries=computed(()=>seriesFor('heartRate',sampled.value,laps.value,samples.value?.source));const sampleSource=computed(()=>sampleSourceLabel(samples.value?.source));const bestPace=computed(()=>bestPaceOf(paceSeries.value.points)??samples.value?.bestPaceSeconds??null);
// 等强/调整配速：高驰 summary 已有则保持；佳明 FIT 无此字段，按采样坡度 Minetti 模型计算补齐
const effectiveSummary=computed<CorosSummary>(()=>{
  const hasAltitude=(samples.value?.samples??[]).some(x=>x.altitudeM!=null);
  const base=(!hasAltitude&&summary.value.totalDescentM===0)?{...summary.value,totalDescentM:undefined}:summary.value;
  if(base.adjustedPaceSeconds!=null)return base;
  const rows=(samples.value?.samples??[]).filter(x=>x.distanceM!=null&&x.timestamp).sort((a,b)=>a.distanceM!-b.distanceM!);
  if(rows.length<2)return base;
  const seconds=(Date.parse(rows[rows.length-1]!.timestamp!)-Date.parse(rows[0]!.timestamp!))/1000;
  const gap=gapPaceSeconds(rows.map(x=>({d:x.distanceM!,alt:x.altitudeM})),seconds);
  return gap==null?base:{...base,adjustedPaceSeconds:gap};
});
const display = computed(() => { if(!data.value)return undefined; const merged={...data.value,...effectiveSummary.value};
  // 旧版小米 GPX 把缺失爬升填 0：无海拔采样时 0 视为未提供，显示 —
  const hasAltitude=(samples.value?.samples??[]).some(s=>s.altitudeM!=null);
  if(!hasAltitude&&merged.totalAscent===0)merged.totalAscent=null;
  return merged; });
// 垂直振幅/垂直比/触地平衡：优先 summary，旧快照无此字段时从详情原始数据兜底提取
const dynamicsExtra = computed(() => {
    const find = (keys: string[], min: number, max: number): number | undefined => {
        const seen = new Set<unknown>();
        const walk = (node: unknown, depth: number): number | undefined => {
            if (!node || typeof node !== 'object' || depth > 4 || seen.has(node)) return undefined;
            seen.add(node);
            for (const [key, value] of Object.entries(node as Record<string, unknown>)) {
                if (keys.includes(key)) { const n = Number(value); if (Number.isFinite(n) && n >= min && n <= max) return n; }
            }
            for (const value of Object.values(node as Record<string, unknown>)) { const hit = walk(value, depth + 1); if (hit != null) return hit; }
            return undefined;
        };
        return walk(detail.value?.raw, 0);
    };
    const stance = (samples.value?.samples ?? []).map(s => s.stanceTimeMs).filter((v): v is number => v != null && v >= 150 && v <= 400);
    return {
        verticalOscillationCm: summary.value.averageVerticalOscillationCm ?? find(['avgVerticalOscillation', 'averageVerticalOscillation', 'averageVerticalOscillationCm', 'strideHeight'], 1, 30),
        verticalRatio: summary.value.averageVerticalRatio ?? find(['avgVerticalRatio', 'averageVerticalRatio'], 1, 30),
        groundBalance: find(['avgGroundContactBalance', 'averageGroundContactBalance', 'groundBalance'], 30, 70),
        groundContactMs: summary.value.averageGroundContactTimeMs ?? (stance.length ? stance.reduce((a, b) => a + b, 0) / stance.length : undefined),
    };
});
const averagePace = computed(() => { const row = display.value; if (!row || !['OUTDOOR_RUN', 'INDOOR_RUN', 'TRAIL_RUN'].includes(row.sportType) || row.distanceM == null || row.distanceM <= 0) return summary.value.deviceAveragePaceSeconds ?? null; const seconds = row.durationS; return seconds != null && seconds > 0 ? seconds * 1000 / row.distanceM : summary.value.deviceAveragePaceSeconds ?? null; }); // 平均配速按总用时，与列表同口径；移动/调整配速单独展示

const posterData = computed<PosterData>(() => {
  const d: any = display.value ?? {}; const s: any = effectiveSummary.value ?? {};
  const num = (v: any, digits = 0) => v == null || !Number.isFinite(Number(v)) ? null : Number(v).toFixed(digits);
  const pace = (sec: any) => sec == null || !(sec > 0) ? null : Math.floor(sec / 60) + "'" + String(Math.round(sec % 60)).padStart(2, '0') + '"';
  const dur = (sec: any) => { if (sec == null || !(sec > 0)) return null; const h = Math.floor(sec / 3600), m = Math.floor(sec % 3600 / 60), ss = Math.round(sec % 60);
    return (h > 0 ? h + ':' + String(m).padStart(2, '0') : String(m)) + ':' + String(ss).padStart(2, '0'); };
  const item = (value: string | null, unit = '') => value == null ? null : { value, unit };
  const date = d.startTime ? new Date(d.startTime) : null;
  const dateText = date && !Number.isNaN(date.getTime()) ? date.toLocaleDateString('zh-CN', { timeZone: 'Asia/Shanghai' }).split('/').join('-') : null;
  const paceRoute = (route.value?.segments?.length && (samples.value?.samples ?? []).some(x => x.latitude != null && x.longitude != null && x.paceSeconds != null))
    ? [(samples.value!.samples).filter(x => x.latitude != null && x.longitude != null && !(x.latitude === 0 && x.longitude === 0))
        .map(x => ({ latitude: x.latitude!, longitude: x.longitude!, paceSeconds: x.paceSeconds }))]
    : (route.value?.segments ?? []);
  return { route: paceRoute, values: {
    distance: item(d.distanceM == null ? null : (d.distanceM / 1000).toFixed(2), 'km'),
    duration: item(dur(d.durationS)), avgPace: item(pace(averagePace.value), '/km'),
    bestPace: item(pace(bestPace.value), '/km'),
    avgHeartRate: item(num(d.averageHeartRate), 'bpm'), maxHeartRate: item(num(d.maxHeartRate ?? samples.value?.maxHeartRate), 'bpm'),
    avgCadence: item(num(d.averageCadence), 'spm'), avgStride: item(num(s.averageStrideLengthM, 2), 'm'),
    calories: item(num(d.calories), 'kcal'), elevationGain: item(num(d.totalAscent), 'm'),
    elevationLoss: item(num(s.totalDescentM), 'm'), avgPower: item(num(s.averagePowerW), 'W'),
    movingPace: item(pace(s.movingAveragePaceSeconds ?? (d.movingDurationS && d.distanceM ? d.movingDurationS * 1000 / d.distanceM : null)), '/km'),
    location: item(d.raceName ?? null), sportDate: item(dateText),
    nickname: item((authStore as any).status?.user?.nickname ?? null), activityName: item(d.activityName ?? null),
  } };
});
const posterFileLabel = computed(() => {
  const d: any = display.value ?? {};
  const km = d.distanceM == null ? '' : (d.distanceM / 1000).toFixed(2) + 'km_';
  const date = d.startTime ? String(d.startTime).slice(0, 10).split('-').join('') : '';
  return '跑虫_运动分享_' + km + date + '.png';
});

async function load(quiet=false){
    const id=props.id;const generation=++request;if(!quiet)loading.value=true;error.value='';
    try{
        if(props.ownerId){
            const bundle=await sharedDetailApi.full(props.ownerId,id);
            if(generation!==request||id!==props.id)return;
            shared.value=bundle;data.value=bundle.activity;
            detail.value=bundle.providerDetail??undefined;summary.value=bundle.providerDetail?.summary??{};
            route.value=bundle.route;samples.value=bundle.samples??undefined;extraError.value='';
            tabs.rename('/profile/friend/'+props.ownerId+'/activities/'+id,activityTabTitle(bundle.activity.sportType,bundle.activity.startTime));
            return;
        }
        clubApi.sharing().then(s=>{ownGpsMode.value=s.gpsDisplayMode??'DEFAULT';}).catch(()=>{});
        const result=await activityApi.detail(id);
        if(generation!==request||id!==props.id)return;
        if(result.id!==id)throw new Error('运动记录编号不匹配，请重新打开详情');
        data.value=result;tabs.rename('/activities/'+id,activityTabTitle(result.sportType,result.startTime));
        activityApi.raceTagEligibility(id).then(e=>{if(generation===request)raceTagEligible.value=e.eligible;}).catch(()=>{raceTagEligible.value=false;});
        if(result.providerCode==='COROS'||result.providerCode==='GARMIN'||result.providerCode==='HUAWEI'||result.providerCode==='FIT_FILE'){
            const provider=result.providerCode==='GARMIN'?garminDetailApi:result.providerCode==='HUAWEI'?huaweiDetailApi:result.providerCode==='FIT_FILE'?fitDetailApi:corosDetailApi;
            const values=await Promise.allSettled([provider.get(id),get<ActivityRoute>('/activities/'+id+'/route'),get<ActivitySamples>('/activities/'+id+'/samples')]);
            if(generation!==request||id!==props.id)return;
            const messages:string[]=[];
            if(values[0].status==='fulfilled'){detail.value=values[0].value;summary.value=values[0].value.summary??{};}
            else{detail.value=undefined;summary.value={};messages.push('运动详情：'+errorMessage(values[0].reason));}
            if(values[1].status==='fulfilled')route.value=values[1].value;
            else{route.value=undefined;messages.push('GPS轨迹：'+errorMessage(values[1].reason));}
            if(values[2].status==='fulfilled')samples.value=values[2].value;
            else{samples.value=undefined;messages.push('采样：'+errorMessage(values[2].reason));}
            extraError.value=messages.join('；');
        }else{detail.value=undefined;summary.value={};route.value=undefined;samples.value=undefined;extraError.value='';}
    }catch(cause){if(generation===request){error.value=errorMessage(cause);if(!quiet)data.value=undefined;}}
    finally{if(generation===request)loading.value=false;}
}
async function saved() { message.success('运动记录已更新'); await load(true); }
async function remove() { if (!data.value) return; removing.value = true; try { await activityApi.delete(data.value.id, data.value.version); deleteOpen.value = false;const closed=await closeWorkspaceTab(tabs,router,'/activities/'+props.id,true);if(!closed){data.value=undefined;error.value='记录已删除，标签切换未完成，请重新关闭此标签';}} catch (cause) { error.value = errorMessage(cause); } finally { removing.value = false; } }
function start(){if(active)return;active=true;void load(!!data.value);if(sharedMode.value)return;timer=setInterval(()=>{if(active&&document.visibilityState==='visible'&&!loading.value)void load(true);},15000);}
function stop(){active=false;request++;loading.value=false;if(timer)clearInterval(timer);timer=undefined;}
onMounted(start);onActivated(start);onDeactivated(stop);onBeforeUnmount(stop);watch(()=>[props.id,props.ownerId],()=>{shared.value=undefined;summary.value={};data.value=undefined;detail.value=undefined;route.value=undefined;samples.value=undefined;extraError.value='';selectedTab.value='overview';if(active)void load();});
</script>
<template>
    <div class="activity-detail-page">
        <Alert v-if="error" type="error" show-icon :message="error" class="page-alert"><template #action><Button size="small" @click="load()">重试</Button></template></Alert>
        <Alert v-if="extraError" type="warning" show-icon :message="extraError" class="page-alert"><template #action><Button size="small" @click="load(true)">重新读取</Button></template></Alert>
        <Spin :spinning="loading"><template v-if="display">
                <p v-if="sharedMode&&shared&&!sharing.detail" class="shared-owner">对方未开放详细指标，仅显示基础数据</p><ActivityOverviewHeader :activity="display" :average-pace="averagePace" :show-share="!sharedMode" @share="posterOpen=true"/>
                <Tabs v-model:active-key="selectedTab" class="activity-overview-tabs" :destroy-inactive-tab-pane="true">
                    <template #rightExtra><div class="detail-tab-actions"><Button size="small" @click="router.push(backPath)">{{backLabel}}</Button><Button v-if="!sharedMode&&(raceTagEligible||display.raceEventId!=null)" size="small" @click="raceTagOpen=true">{{display.raceEventId!=null?'赛事标注':'标注赛事'}}</Button><Button v-if="!sharedMode&&display.editable" size="small" @click="editorOpen=true">编辑</Button><Button v-if="!sharedMode" size="small" danger @click="deleteOpen=true">删除</Button></div></template>
                    <Tabs.TabPane key="overview"><template #tab><span class="detail-tab-label"><StudioIcon name="dashboard"/>运动概览</span></template><ActivityOverview :activity="display" :summary="effectiveSummary" :average-pace="averagePace" :detail="detail" :route="route" :samples="samples" :loading="loading" :route-error="extraError" :hide-heart-chart="sharedMode&&!sharing.heartRate" :hide-pace-chart="sharedMode&&!sharing.detail" :gps-display-mode="sharing.gpsDisplayMode"/></Tabs.TabPane>
                    <Tabs.TabPane v-if="!sharedMode||sharing.detail" key="laps"><template #tab><span class="detail-tab-label"><StudioIcon name="list"/>分圈详情</span></template><ActivityLapSegments :samples="samples?.samples" :detail="detail" :fit-laps="samples?.laps"/></Tabs.TabPane>
                    <Tabs.TabPane v-if="!sharedMode||sharing.detail&&sharing.heartRate" key="zones"><template #tab><span class="detail-tab-label"><StudioIcon name="zones"/>跑步分区</span></template><ActivityHeartZones :activity-id="String(props.id)" :zones="sharedMode?shared?.heartRateZones:undefined" :owner-nickname="sharedMode&&!shared?.self?shared?.ownerNickname:undefined"/></Tabs.TabPane>
                    <Tabs.TabPane v-if="!sharedMode||sharing.detail" key="pace"><template #tab><span class="detail-tab-label"><StudioIcon name="gauge"/>配速分析</span></template><ActivitySeriesChart resizable title="配速变化趋势" metric="pace" :points="paceSeries.points" :source="paceSeries.source" :average="averagePace" :best="bestPace"/></Tabs.TabPane>
                    <Tabs.TabPane v-if="!sharedMode||sharing.detail&&sharing.heartRate" key="heart"><template #tab><span class="detail-tab-label"><StudioIcon name="heart"/>心率分析</span></template><ActivitySeriesChart resizable title="心率变化趋势" metric="heartRate" :points="heartSeries.points" :source="heartSeries.source" :average="display.averageHeartRate" :best="display.maxHeartRate??samples?.maxHeartRate"/></Tabs.TabPane>
                    <Tabs.TabPane v-if="!sharedMode||sharing.detail&&sharing.dynamics" key="dynamics"><template #tab><span class="detail-tab-label"><StudioIcon name="footprints"/>跑步动态</span></template><section class="overview-tab-panel"><h2>跑姿指标</h2><Descriptions :column="{xs:1,sm:2}" size="small"><Descriptions.Item label="平均步频">{{display.averageCadence==null?'—':Math.round(display.averageCadence)}} spm</Descriptions.Item><Descriptions.Item label="平均步幅">{{summary.averageStrideLengthM==null?'—':summary.averageStrideLengthM.toFixed(2)}} m</Descriptions.Item><Descriptions.Item label="平均功率">{{summary.averagePowerW==null?'—':Math.round(summary.averagePowerW)}} W</Descriptions.Item><Descriptions.Item label="平均触地时间">{{dynamicsExtra.groundContactMs==null?'—':Math.round(dynamicsExtra.groundContactMs)}} ms</Descriptions.Item><Descriptions.Item v-if="dynamicsExtra.verticalOscillationCm!=null" label="平均垂直振幅">{{dynamicsExtra.verticalOscillationCm.toFixed(1)}} cm</Descriptions.Item><Descriptions.Item v-if="dynamicsExtra.verticalRatio!=null" label="平均垂直比">{{dynamicsExtra.verticalRatio.toFixed(1)}} %</Descriptions.Item><Descriptions.Item v-if="dynamicsExtra.groundBalance!=null" label="触地时间平衡">左 {{dynamicsExtra.groundBalance.toFixed(1)}}% / 右 {{(100-dynamicsExtra.groundBalance).toFixed(1)}}%</Descriptions.Item></Descriptions><p>未提供的跑姿指标保持空缺。</p></section><ActivitySeriesChart title="步频采样（spm）" metric="cadence" :points="sampled" :source="sampleSource"/></Tabs.TabPane>
                    <Tabs.TabPane v-if="!sharedMode||sharing.detail" key="altitude"><template #tab><span class="detail-tab-label"><StudioIcon name="mountain"/>海拔分析</span></template><section class="overview-tab-panel"><Descriptions :column="2"><Descriptions.Item label="累计爬升">{{display.totalAscent==null?'—':Math.round(display.totalAscent)+' m'}}</Descriptions.Item><Descriptions.Item label="累计下降">{{summary.totalDescentM==null?'—':Math.round(summary.totalDescentM)+' m'}}</Descriptions.Item></Descriptions></section><ActivitySeriesChart title="海拔变化趋势" metric="altitude" :points="sampled" :source="sampleSource"/></Tabs.TabPane>
                    <Tabs.TabPane v-if="!sharedMode||sharing.detail" key="complete"><template #tab><span class="detail-tab-label"><StudioIcon name="file"/>完整数据</span></template><ActivityCompleteData :activity="display"/></Tabs.TabPane>
                </Tabs>

            </template>
            <Empty v-else-if="!loading" :image="Empty.PRESENTED_IMAGE_SIMPLE" description="运动记录不存在或暂时无法读取" />
        </Spin>
        <SharePosterModal v-model:open="posterOpen" :data="posterData" :file-label="posterFileLabel" />
        <ActivityEditor v-model:open="editorOpen" :activity="data" @saved="saved" />
        <ActivityRaceTagModal v-model:open="raceTagOpen" :activity="data" @saved="saved" />
        <Modal v-model:open="deleteOpen" title="删除运动记录" ok-text="删除" cancel-text="取消" :confirm-loading="removing"
            :ok-button-props="{ danger: true }" @ok="remove">
            <p>确定永久删除此记录及本地详情、轨迹缓存？设备来源记录重新同步后会作为新记录导入，运动平台上的原始记录保留。</p>
        </Modal>
    </div>
</template>
<style scoped>
.activity-detail-page{height:auto;min-height:calc(100dvh - 230px);display:block;min-width:0}.activity-detail-heading{gap:14px;margin-bottom:16px}.activity-detail-heading>div:first-child{min-width:0}.activity-detail-heading h1{font-size:21px;overflow-wrap:anywhere}.activity-detail-heading .page-actions{flex-shrink:0}.activity-detail-page :deep(>.ant-spin-nested-loading>.ant-spin-container){height:auto}.activity-overview-tabs{height:auto!important;display:block!important;margin-top:16px}.detail-tab-actions{display:flex;align-items:center;gap:8px;margin-left:12px;padding-right:64px}.detail-tab-actions .studio-button{font-size:12px;padding:5px 8px}.activity-overview-tabs :deep(>.ant-tabs-nav){background:var(--surface);border:1px solid var(--border);border-radius:12px;margin-bottom:16px;padding:8px 14px}.activity-overview-tabs :deep(.ant-tabs-tab){padding:10px 14px;margin-left:6px;font-size:13px;font-weight:600;border-radius:8px}.activity-overview-tabs :deep(.ant-tabs-tab-active){background:var(--accent,var(--blue));color:white}.activity-overview-tabs :deep(.ant-tabs-tab-active .ant-tabs-tab-btn){color:white!important;text-shadow:none}.activity-overview-tabs :deep(.ant-tabs-ink-bar){display:none}.activity-overview-tabs :deep(>.ant-tabs-content-holder){overflow:visible;flex:none}.activity-overview-tabs :deep(.coros-full-detail){height:auto!important;display:block!important}.overview-tab-panel{background:var(--surface);border:1px solid var(--border);border-radius:12px;padding:20px;margin-bottom:16px;min-width:0}.overview-tab-panel h2{font-size:16px;margin:0 0 16px}.overview-tab-panel p{font-size:12px;color:var(--muted);line-height:1.8;margin:15px 0 0}@media(max-width:600px){.activity-detail-heading{align-items:flex-start;flex-direction:column}.activity-detail-heading .page-actions{align-self:flex-end;flex-wrap:wrap}.activity-overview-tabs :deep(.ant-tabs-tab){padding:9px 11px}}
.shared-owner{font-size:13px;color:var(--muted);margin:0 0 10px}.detail-tab-label{display:inline-flex;align-items:center;gap:6px}.detail-tab-label svg{width:15px;height:15px}
</style>
