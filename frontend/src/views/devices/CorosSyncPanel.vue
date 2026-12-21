<script setup lang="ts">
import { computed, onMounted, onBeforeUnmount, onActivated, onDeactivated, ref, watch } from 'vue';
import { Alert, Button, DatePicker, Progress, Select, Switch } from 'ant-design-vue';
import { corosDetailApi } from '../../api/coros-detail';
import type { CorosSync } from '../../api/coros-detail';
import type { DeviceConfig } from '../../types/device';
import { errorMessage } from '../../api/client';
import SyncScopeSelect from './SyncScopeSelect.vue';
import { DEFAULT_SYNC_SCOPE, syncScopeLabel, syncScopePayload } from './sync-scope';

const props = defineProps<{ device: DeviceConfig; authorized: boolean }>();
const state = ref<CorosSync>();
const error = ref('');
const busy = ref(false);
const auto = ref(true);
const interval = ref(15);
const history = ref(90);
const dates = ref<[string, string]>();
const showAdvanced = ref(false);
const syncScopeKey = ref(DEFAULT_SYNC_SCOPE);
let timer: ReturnType<typeof setInterval> | undefined;
let generation = 0;
let active = false;

const historyOptions = [
  { value: 7, label: '近7天' },
  { value: 30, label: '近30天' },
  { value: 90, label: '近90天（默认）' },
  { value: 180, label: '近半年' },
  { value: 365, label: '近1年' },
  { value: 0, label: '全部历史' },
];
const percent = computed(() => state.value?.plannedDays
  ? Math.min(100, Math.round((state.value.processedDays ?? 0) / state.value.plannedDays * 100))
  : 0);
// 当前来源不是高驰、未授权或平台关闭时，整个面板只读并说明原因，不再出现一排灰按钮。
const localEnabled = ref(props.device.enabled);
watch(() => props.device.enabled, v => { localEnabled.value = v; });
const canSync = computed(() => props.authorized && state.value?.platformEnabled !== false);
const running = computed(() => state.value?.status === 'RUNNING' || state.value?.status === 'QUEUED');
const blockedReason = computed(() => {
  if (!props.authorized) return '尚未完成高驰授权，连接账号后才能同步。';
  if (state.value?.platformEnabled === false) return '高驰平台已由管理员关闭，已保存数据仍可查看。';
  return '';
});
const label = computed(() => {
  if (!localEnabled.value) return '非当前来源';
  if (!props.authorized) return '等待授权';
  if (state.value?.platformEnabled === false) return '平台已关闭';
  return ({
    IDLE: '准备同步', QUEUED: '已排队', RUNNING: '正在同步', SUCCEEDED: '同步完成',
    SUPPLEMENTING: '正在补充详情和轨迹', PARTIAL: '部分待补齐', FAILED: '系统将自动重试',
    PAUSED: '自动同步已暂停',
  } as Record<string, string>)[state.value?.status ?? 'IDLE'] ?? state.value?.status;
});

function assign(value: CorosSync) {
  state.value = value;
  auto.value = value.autoEnabled;
  interval.value = value.intervalMinutes;
  history.value = value.historyDays;
}
async function load() {
  if (busy.value) return;
  const current = ++generation;
  try {
    const result = await corosDetailApi.sync(props.device.id);
    if (current === generation) { assign(result); error.value = ''; }
  } catch (cause) {
    if (current === generation) error.value = errorMessage(cause);
  }
}
async function save() {
  generation++;
  busy.value = true;
  error.value = '';
  try {
    assign(await corosDetailApi.settings(props.device.id, auto.value, interval.value, history.value));
  } catch (cause) {
    error.value = errorMessage(cause);
  } finally {
    busy.value = false;
  }
}
async function request(custom = false) {
  generation++;
  busy.value = true;
  error.value = '';
  try {
    assign(await corosDetailApi.request(
      props.device.id,
      custom ? dates.value?.[0] : undefined,
      custom ? dates.value?.[1] : undefined,
      custom ? undefined : syncScopePayload(syncScopeKey.value),
    ));
  } catch (cause) {
    error.value = errorMessage(cause);
  } finally {
    busy.value = false;
  }
}
function start() {
  if (active) return;
  active = true;
  void load();
  timer = setInterval(load, 5000);
}
function stop() {
  active = false;
  if (timer) clearInterval(timer);
  timer = undefined;
}
onMounted(start);
onActivated(start);
onDeactivated(stop);
onBeforeUnmount(() => { stop(); generation++; });
watch(() => props.authorized, load);
</script>
<template>
  <section class="panel coros-auto-panel">
    <div class="coros-auto-heading">
      <h3>高驰同步</h3>
      <span class="tag" :class="state?.status === 'FAILED' || state?.status === 'PARTIAL' ? 'warn' : 'blue'">{{ label }}</span>
    </div>
    <Alert v-if="error" type="error" show-icon :message="error" class="page-alert" />
    <Alert v-if="blockedReason" type="info" show-icon :message="blockedReason" class="page-alert" />
    <Alert v-else-if="state?.message" :type="state.status === 'FAILED' || state.status === 'PARTIAL' ? 'warning' : state.status === 'SUCCEEDED' ? 'success' : 'info'"
      show-icon :message="state.message" class="page-alert" />

    <div class="coros-controls">
      <span>自动同步</span>
      <Switch v-model:checked="auto" :disabled="busy || !canSync || !localEnabled" @change="save" />
      <span class="form-note">{{ !localEnabled ? '自动同步只跑当前启用的来源；手动同步随时可点' : auto ? '开启后定时同步，进入工作台/运动记录也会自动补同步' : '已暂停自动同步，仍可手动同步' }}</span>
    </div>
    <div class="coros-controls">
      <span>同步间隔</span>
      <Select v-model:value="interval" :disabled="busy || !canSync || !auto"
        :options="[{ value: 5, label: '每5分钟' }, { value: 15, label: '每15分钟' }, { value: 30, label: '每30分钟' }, { value: 60, label: '每小时' }]"
        @change="save" />
      <span>历史范围</span>
      <Select v-model:value="history" :disabled="busy || !canSync" :options="historyOptions" @change="save" />
    </div>
    <div class="coros-controls">
      <span>立即同步</span>
      <SyncScopeSelect v-model="syncScopeKey" :disabled="busy || !canSync || running" />
      <Button type="primary" :loading="busy||running" :disabled="!canSync || running" @click="request(false)">
        {{ running ? '同步中…' : '同步' + syncScopeLabel(syncScopeKey) }}
      </Button>
      <span v-if="running" class="form-note">正在同步，请稍候</span>
    </div>

    <template v-if="canSync">
      <Progress :percent="percent" :status="state?.status === 'FAILED' ? 'exception' : 'normal'" />
      <div class="coros-sync-counts">
        <span>已同步 {{ state?.syncedRecords ?? '—' }} 条</span>
        <span>本轮新增 {{ state?.created ?? 0 }} 条</span>
        <span>详情与轨迹已齐 {{ state?.completeRecords ?? 0 }} 条</span>
        <span v-if="state?.pendingDetails">{{ state.pendingDetails }} 条详情待补齐</span>
        <span v-if="state?.pendingRoutes">{{ state.pendingRoutes }} 条轨迹待补齐</span>
      </div>
      <p class="form-note">
        <span v-if="running">正在同步 {{ state?.activeDate }}<template v-if="state?.activeEndDate && state.activeEndDate !== state.activeDate"> 至 {{ state.activeEndDate }}</template></span>
        <span v-else-if="state?.lastSuccessAt">上次同步完成：{{ new Date(state.lastSuccessAt).toLocaleString('zh-CN') }}</span>
        <span v-if="auto && state?.nextRunAt && !running"> · 下次自动同步：{{ new Date(state.nextRunAt).toLocaleString('zh-CN') }}</span>
        <span v-if="state?.failedDates?.length"> · {{ state.failedDates.length }} 个日期由系统自动重试</span>
      </p>
    </template>

    <button type="button" class="advanced-toggle" @click="showAdvanced = !showAdvanced">
      按日期同步 {{ showAdvanced ? '收起' : '展开' }}
    </button>
    <template v-if="showAdvanced">
      <div class="coros-controls">
        <DatePicker.RangePicker v-model:value="dates" value-format="YYYY-MM-DD" class="coros-date"
          :disabled="!canSync || running" :placeholder="['开始日期', '结束日期']" />
        <Button :loading="busy" :disabled="!canSync || !dates || running" @click="request(true)">同步所选日期</Button>
      </div>
      <p class="form-note">{{ dates ? '只同步所选日期范围，不会删除已保存数据。' : '先选择开始和结束日期，再点「同步所选日期」。' }}</p>
    </template>
  </section>
</template>
<style scoped>
.advanced-toggle{border:0;background:none;padding:4px 0;color:var(--blue);cursor:pointer;font-size:13px}
.coros-date{flex:1;min-width:240px}
:deep(.ant-switch-disabled){opacity:.4}
</style>
