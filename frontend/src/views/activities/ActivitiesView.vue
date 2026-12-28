<script setup lang="ts">
import { computed, nextTick, onMounted, onBeforeUnmount, onActivated, onDeactivated, reactive, ref, watch } from 'vue';
import {byBrandOrder} from '../../brand-order';
import { useRouter } from 'vue-router';
import { Button, DatePicker, Empty, Pagination, Select, Spin, message } from 'ant-design-vue';
import {toastOnError} from '../../error-toast';
import StudioIcon from '../../components/StudioIcon.vue';
import ActivityRecordCard from './ActivityRecordCard.vue';
import { activityApi } from '../../api/activities';
import { deviceApi } from '../../api/devices';
import { errorMessage } from '../../api/client';
import { useTabsStore } from '../../stores/tabs';
import { useAuthStore } from '../../stores/auth';
import { useAutoSyncStore } from '../../stores/auto-sync';
import AutoSyncStatus from '../../components/AutoSyncStatus.vue';
import { useAppearanceStore } from '../../stores/appearance';
import type { Activity, ActivityPage } from '../../types/activity';
import {readCompactView,saveCompactView} from './view-preference';
import {activityTabTitle} from './tab-title';
const router = useRouter(); const tabs = useTabsStore(); const auth = useAuthStore(); const appearance = useAppearanceStore(); const autoSync = useAutoSyncStore();
const data = ref<ActivityPage>(); const loading = ref(false); const inFlight = ref(false); const error = ref('');toastOnError(error); const page = ref(1); const size = ref(10); const compact = ref(readCompactView()); const updatedAt = ref('');
watch(compact,saveCompactView,{immediate:true});
const recordsScroll = ref<HTMLElement>();
const rescanning = ref(false);
async function rescanRaces() {
    rescanning.value = true;
    try {
        const result = await activityApi.raceRescan();
        message.success(result.newlyTagged > 0
            ? '赛事识别完成：新增标注 ' + result.newlyTagged + ' 条（共 ' + result.matched + ' 条已标注）'
            : '赛事识别完成：没有新的赛事记录（共 ' + result.matched + ' 条已标注）');
        await load(true);
    } catch (cause) { message.error(errorMessage(cause)); }
    finally { rescanning.value = false; }
}
type Period = 'TODAY' | 'WEEK' | 'MONTH' | 'YEAR' | 'ALL' | 'CUSTOM';
const period = ref<Period>('ALL');
const periods: { value: Period; label: string }[] = [{ value: 'TODAY', label: '当天' }, { value: 'WEEK', label: '本周' }, { value: 'MONTH', label: '本月' }, { value: 'YEAR', label: '今年' }, { value: 'ALL', label: '全部' }, { value: 'CUSTOM', label: '自定义' }];
const form = reactive({ range: null as [string, string] | null, sportType: undefined as string | undefined, provider: undefined as string | undefined });
const applied = ref<Record<string, unknown>>({ sort: 'DATE', direction: 'DESC' });
let request = 0; let active = false;
watch(() => autoSync.finishedCount, () => { if (active) void load(true); }); let timer: ReturnType<typeof setInterval> | undefined;
const sports = [{ value: 'OUTDOOR_RUN', label: '户外跑' }, { value: 'INDOOR_RUN', label: '室内跑' }, { value: 'TRAIL_RUN', label: '越野跑' }, { value: 'CYCLING', label: '骑行' }, { value: 'SWIMMING', label: '游泳' }, { value: 'WALKING', label: '步行' }, { value: 'STRENGTH', label: '力量训练' }, { value: 'OTHER', label: '其他运动' }];
const sourceNames: Record<string,string> = { COROS:'高驰', GARMIN:'佳明', HUAWEI:'华为运动健康', XIAOMI:'小米运动健康', FIT_FILE:'手动录入', LOCAL_IMPORT:'文件导入' };
const configuredSources = ref<{value:string;label:string}[]>([]);
const sources = computed(() => [...configuredSources.value].sort(byBrandOrder(item => item.value)).concat([{ value:'MANUAL', label:'手动录入' }]));
async function loadSources(){ try{ const page=await deviceApi.list({page:1,pageSize:100}); const seen=new Map<string,string>(); for(const d of page.records){ if(d.providerCode!=='FIT_FILE'&&!seen.has(d.providerCode)) seen.set(d.providerCode, sourceNames[d.providerCode] ?? d.providerName ?? d.providerCode); } /* 手动录入（含手动导入文件）由后端 MANUAL 筛选合并，固定选项已覆盖 */ configuredSources.value=[...seen].map(([value,label])=>({value,label})); if(form.provider && form.provider!=='MANUAL' && !seen.has(form.provider)) form.provider=undefined; }catch{ /* 来源加载失败不阻塞列表 */ } }
const sorts = [{ value: 'DATE:DESC', label: '日期 · 由近到远' }, { value: 'DATE:ASC', label: '日期 · 由远到近' }, { value: 'DISTANCE:DESC', label: '距离 · 由大到小' }, { value: 'DISTANCE:ASC', label: '距离 · 由小到大' }, { value: 'PACE:ASC', label: '配速 · 由快到慢' }, { value: 'PACE:DESC', label: '配速 · 由慢到快' }, { value: 'HEART_RATE:DESC', label: '心率 · 由高到低' }, { value: 'HEART_RATE:ASC', label: '心率 · 由低到高' }];
const sortValue = computed(() => applied.value.sort + ':' + applied.value.direction);
const hasFilters = computed(() => Object.entries(applied.value).some(([key, value]) => !['sort', 'direction'].includes(key) && value != null && value !== ''));
function today() { return new Date().toLocaleDateString('en-CA', { timeZone: 'Asia/Shanghai' }); }
function rangeForPeriod(): [string, string] | null {
    if (period.value === 'ALL') return null; if (period.value === 'CUSTOM') return form.range;
    const end = today(); const start = new Date(end + 'T00:00:00Z');
    if (period.value === 'TODAY') return [end, end];
    if (period.value === 'WEEK') { start.setUTCDate(start.getUTCDate() - ((start.getUTCDay() + 6) % 7)); const sunday = new Date(start); sunday.setUTCDate(sunday.getUTCDate() + 6); return [start.toISOString().slice(0, 10), sunday.toISOString().slice(0, 10)]; }
    if (period.value === 'MONTH') start.setUTCDate(1); else start.setUTCMonth(0, 1);
    return [start.toISOString().slice(0, 10), end];
}
async function load(quiet = false) { const id = ++request; inFlight.value = true; if (!quiet) loading.value = true; error.value = ''; try { const result = await activityApi.list({ page: page.value, pageSize: size.value, ...applied.value }); if (id !== request) return; const last = Math.max(1, Math.ceil(result.total / size.value)); if (page.value > last) { page.value = last; await load(quiet); return; } data.value = result; updatedAt.value = new Date().toLocaleTimeString('zh-CN', { hour12: false }); if (!quiet) { await nextTick(); if (id === request) recordsScroll.value?.scrollTo({ top: 0 }); } } catch (cause) { if (id === request) error.value = errorMessage(cause); } finally { if (id === request) { loading.value = false; inFlight.value = false; } } }
function search() {
    if (period.value === 'CUSTOM' && !form.range) { error.value = '请选择完整的开始和结束日期'; return; }
    let bounds: Record<string, string> = {}; const range = rangeForPeriod(); if (range) { const start = new Date(range[0] + 'T00:00:00+08:00'); const end = new Date(range[1] + 'T00:00:00+08:00'); end.setUTCDate(end.getUTCDate() + 1); if (!Number.isFinite(start.getTime()) || !Number.isFinite(end.getTime()) || start >= end) { error.value = '开始日期不能晚于结束日期'; return; } bounds = { start: start.toISOString(), end: end.toISOString() }; }
    applied.value = { ...bounds, sportType: form.sportType, provider: form.provider, sort: applied.value.sort, direction: applied.value.direction }; page.value = 1; void load();
}
function selectPeriod(value: Period) { period.value = value; if (value !== 'CUSTOM') search(); }
function reset() { Object.assign(form, { range: null, sportType: undefined, provider: undefined }); period.value = 'ALL'; applied.value = { sort: 'DATE', direction: 'DESC' }; search(); }
function updateRange(value: unknown) { form.range = Array.isArray(value) && typeof value[0] === 'string' && typeof value[1] === 'string' ? [value[0], value[1]] : null; }
async function open(record:Activity){const path='/activities/'+record.id;tabs.open(path,activityTabTitle(record.sportType,record.startTime));try{const failure=await router.push(path);await nextTick();if(!failure&&router.currentRoute.value.path===path)tabs.rename(path,activityTabTitle(record.sportType,record.startTime));}catch{error.value='详情页面打开失败，请重试';}}
function paginate(next: number, nextSize: number) { page.value = nextSize !== size.value ? 1 : next; size.value = nextSize; void load(); }
function sortRecords(value: string) { const [sort, direction] = value.split(':'); if (!sorts.some(item => item.value === value)) return; applied.value = { ...applied.value, sort, direction }; page.value = 1; void load(); }
function backgroundRefresh() { if (active && document.visibilityState === 'visible' && !inFlight.value) { void autoSync.ensure(); void load(true); } }
function start() { if (active) return; active = true; void autoSync.ensure(); void load(!!data.value); timer = setInterval(backgroundRefresh, 15000); window.addEventListener('focus', backgroundRefresh); document.addEventListener('visibilitychange', backgroundRefresh); }
function stop() { active = false; ++request; inFlight.value = false; loading.value = false; if (timer) clearInterval(timer); timer = undefined; window.removeEventListener('focus', backgroundRefresh); document.removeEventListener('visibilitychange', backgroundRefresh); }
onMounted(()=>{ void loadSources(); start(); }); onActivated(()=>{ void loadSources(); start(); }); onDeactivated(stop); onBeforeUnmount(stop);
</script>
<template>
    <div class="activities-page records-studio" :style="{ '--records-on-accent': appearance.buttonText }">
        <section class="records-filters" aria-label="筛选运动记录">
            <form @submit.prevent="search">
                <div class="records-filter-top">
                    <div class="period-options" role="group" aria-label="时间范围"><button v-for="option in periods"
                            :key="option.value" type="button" :class="{ selected: period === option.value }"
                            :aria-pressed="period === option.value" @click="selectPeriod(option.value)">{{ option.label }}
                            <StudioIcon v-if="option.value === 'CUSTOM'" name="calendar" />
                        </button></div><label class="sport-filter"><span>运动类型</span><Select
                            v-model:value="form.sportType" aria-label="运动类型" placeholder="全部类型" allow-clear
                            :options="sports" /></label>
                    <label class="source-filter"><span>数据来源</span><Select v-model:value="form.provider"
                        aria-label="数据来源" placeholder="全部来源" allow-clear :options="sources" /></label>
                    <DatePicker.RangePicker v-if="period === 'CUSTOM'" class="records-date-range" aria-label="自定义日期范围"
                        :value="form.range ?? undefined" @update:value="updateRange" value-format="YYYY-MM-DD"
                        format="YYYY-MM-DD" :placeholder="['开始日期', '结束日期']" />
                    <div class="records-query-actions"><Button @click="reset">重置</Button><Button type="primary"
                            html-type="submit" :loading="loading">查询</Button></div>
                </div>
            </form>
        </section>
        <section class="records-results" aria-label="运动记录列表">
            <div class="records-list-toolbar">
                <div><strong>{{ hasFilters ? '筛选结果' : '全部运动' }}</strong><span aria-live="polite">{{ data?.total ?? 0 }}
                        条记录</span><AutoSyncStatus :provider-filter="form.provider"/><span class="records-updated" v-if="updatedAt">{{ error ? '上次成功更新' : '更新于' }}
                        {{ updatedAt }}</span></div>
                <div class="records-list-options"><Button size="small" :loading="rescanning"
                        title="按日期、距离和轨迹起点扫描全部记录，自动标注马拉松赛事" @click="rescanRaces">识别赛事</Button><Button size="small" :aria-pressed="compact"
                        @click="compact = !compact">{{ compact ? '舒适视图' : '紧凑视图' }}</Button><Select :value="sortValue"
                        aria-label="记录排序" :options="sorts" @change="value => sortRecords(String(value))" /></div>
            </div>
            <div ref="recordsScroll" class="records-scroll" :aria-busy="loading">
                <Spin :spinning="loading">
                    <div v-if="data?.records.length" class="record-cards" :class="{ compact }">
                        <ActivityRecordCard v-for="record in data.records" :key="record.id" :record="record"
                            @detail="open(record)" />
                    </div>
                    <div v-else class="records-empty">
                        <Empty :image="Empty.PRESENTED_IMAGE_SIMPLE" :description="error ? '运动记录暂时不可用' : '暂无符合条件的运动记录'" />
                        <p>{{ error ? '页面会自动重试，也可以重新查询。' : '试试调整日期或数据来源。' }}</p><Button v-if="hasFilters"
                            @click="reset">清除筛选</Button><Button v-else-if="auth.can('device:manage') && !error"
                            @click="router.push('/devices')">连接设备</Button>
                    </div>
                </Spin>
            </div>
            <div class="records-pagination">
                <Pagination :current="page" :page-size="size" :total="data?.total ?? 0"
                    :show-total="(total: number, range: [number, number]) => total ? '共 ' + total + ' 条记录 · 当前 ' + range[0] + '–' + range[1] + ' 条' : '共 0 条记录'"
                    show-size-changer show-quick-jumper :page-size-options="['10', '20', '50', '100']"
                    @change="paginate" />
            </div>
        </section>
    </div>
</template>
<style scoped src="./records.css"></style>
