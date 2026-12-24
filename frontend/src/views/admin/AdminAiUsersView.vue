<script setup lang="ts">
import { computed, onActivated, onMounted, reactive, ref } from 'vue';
import { Alert, Button, Checkbox, Input, InputNumber, Modal, Pagination, Radio, Select, Slider, Switch, Table, message } from 'ant-design-vue';
import { aiUserApi } from '../../api/ai-users';
import type { AiConfig, AiLog, AiOverview, AiUserRow } from '../../api/ai-users';
import { errorMessage } from '../../api/client';
import SourceBrand from '../../components/SourceBrand.vue';

const LEVELS = [
  { value: 'BEGINNER', label: '新手' }, { value: 'NORMAL', label: '普通' },
  { value: 'ADVANCED', label: '进阶' }, { value: 'LONG', label: '长距离' },
];
const SLOTS = [
  { value: 'MORNING', label: '清晨' }, { value: 'FORENOON', label: '上午' },
  { value: 'AFTERNOON', label: '下午' }, { value: 'EVENING', label: '晚上' },
];
const levelName = (v: string) => LEVELS.find(l => l.value === v)?.label ?? v;

const overview = ref<AiOverview>();
const records = ref<AiUserRow[]>([]);
const total = ref(0);
const page = ref(1);
const size = ref(10);
const keyword = ref('');
const cityFilter = ref<string>();
const levelFilter = ref<string>();
const statusFilter = ref<string>();
const sort = ref('active');
const cities = ref<string[]>([]);
const busy = ref(false);
const acting = ref(false);
const error = ref('');
const selected = ref<string[]>([]);

const columns = [
  { title: '', key: 'check', width: 40 }, { title: '用户信息', key: 'user', width: 210 },
  { title: '所在城市', key: 'city', width: 90 }, { title: '数据来源', key: 'provider', width: 110 }, { title: '跑步水平', key: 'level', width: 90 },
  { title: '累计跑量', key: 'totalKm', width: 105 }, { title: '近30天', key: 'recentKm', width: 95 },
  { title: '记录', key: 'acts', width: 70 }, { title: '已加入跑团', key: 'clubs', width: 95 },
  { title: '最近活跃', key: 'active', width: 130 }, { title: '运行状态', key: 'status', width: 95 },
  { title: '操作', key: 'actions', width: 360 },
];

function fmtTime(v: string | null) {
  if (!v) return '—';
  const d = new Date(v);
  const today = new Date().toDateString() === d.toDateString();
  return (today ? '今天 ' : d.toLocaleDateString('zh-CN', { month: 'numeric', day: 'numeric' }) + ' ')
    + d.toLocaleTimeString('zh-CN', { hour: '2-digit', minute: '2-digit', hour12: false });
}

async function load() {
  busy.value = true; error.value = '';
  try {
    const params: Record<string, string> = { page: String(page.value), pageSize: String(size.value), sort: sort.value };
    if (keyword.value.trim()) params.keyword = keyword.value.trim();
    if (cityFilter.value) params.city = cityFilter.value;
    if (levelFilter.value) params.level = levelFilter.value;
    if (statusFilter.value) params.status = statusFilter.value;
    const [ov, list] = await Promise.all([aiUserApi.overview(), aiUserApi.list(params)]);
    overview.value = ov; records.value = list.records; total.value = list.total;
    selected.value = selected.value.filter(id => records.value.some(r => r.id === id));
  } catch (cause) { error.value = errorMessage(cause); } finally { busy.value = false; }
}
function query() { page.value = 1; void load(); }
function paginate(next: number, nextSize: number) {
  page.value = nextSize !== size.value ? 1 : next; size.value = nextSize; void load();
}
const allChecked = computed(() => records.value.length > 0 && records.value.every(r => selected.value.includes(r.id)));
function toggleAll(checked: boolean) {
  selected.value = checked ? records.value.map(r => r.id) : [];
}
function toggleOne(id: string, checked: boolean) {
  selected.value = checked ? [...selected.value, id] : selected.value.filter(v => v !== id);
}

// ---------- 新增 / 编辑 / 行为配置 ----------
function defaultForm(): Omit<AiConfig, 'signature'> & { nickname: string; historyCount: number; signature: string } {
  return {
    nickname: '', historyCount: 12, city: '杭州', level: 'NORMAL', genderPref: 'HIDDEN', ageRange: '20-30',
    distMinKm: 3, distMaxKm: 10, paceMinS: 360, paceMaxS: 450, weeklyDays: 4, longPref: false,
    timeSlots: ['MORNING'], running: true, autoActivity: true, autoClub: true, autoCheckin: true,
    autoPost: false, probability: 70, dailyMax: 1, signature: '',
  };
}
const formOpen = ref(false);
const formMode = ref<'create' | 'edit' | 'behavior'>('create');
const editing = ref<AiUserRow>();
const form = reactive(defaultForm());
const paceRange = computed({
  get: () => [form.paceMinS, form.paceMaxS] as [number, number],
  set: (v: [number, number]) => { form.paceMinS = v[0]; form.paceMaxS = v[1]; },
});
const paceText = (s: number) => `${Math.floor(s / 60)}:${String(s % 60).padStart(2, '0')}`;
const formTitle = computed(() => formMode.value === 'create' ? '新增 AI 用户'
  : formMode.value === 'behavior' ? `行为配置 · ${editing.value?.nickname}` : `编辑 AI 用户 · ${editing.value?.nickname}`);

function openCreate() { formMode.value = 'create'; editing.value = undefined; Object.assign(form, defaultForm()); formOpen.value = true; }
function openEdit(row: AiUserRow, mode: 'edit' | 'behavior') {
  formMode.value = mode; editing.value = row;
  Object.assign(form, { ...row.config, nickname: row.nickname, signature: row.config.signature ?? '', historyCount: 0 });
  formOpen.value = true;
}
async function submitForm() {
  if (acting.value) return;
  acting.value = true;
  try {
    const { nickname, historyCount, ...rest } = form;
    const config: AiConfig = { ...rest, signature: rest.signature || null };
    if (formMode.value === 'create') {
      await aiUserApi.create(nickname.trim(), config, historyCount);
      message.success('AI 用户已创建，历史记录与跑团已生成');
    } else if (editing.value) {
      await aiUserApi.update(editing.value.id, nickname.trim(), config);
      message.success('已保存');
    }
    formOpen.value = false; await load();
  } catch (cause) { message.error(errorMessage(cause)); } finally { acting.value = false; }
}

// ---------- 批量生成 ----------
const batchOpen = ref(false);
const batchForm = reactive({
  count: 20, cityMode: 'RANDOM', city: '杭州', slotMode: 'RANDOM', autoEnable: true, historyMin: 5, historyMax: 25,
  weights: { BEGINNER: 3, NORMAL: 5, ADVANCED: 2, LONG: 1 } as Record<string, number>,
});
const clampInt = (value: unknown, min: number, max: number, fallback: number) => {
  const n = Math.round(Number(value));
  return Number.isFinite(n) ? Math.min(max, Math.max(min, n)) : fallback;
};
async function submitBatch() {
  if (acting.value) return;
  acting.value = true;
  try {
    // 提交前统一钳制到后端取值范围，避免输入框清空/手输超限时整单被校验拒绝
    const count = clampInt(batchForm.count, 1, 200, 20);
    const lo = clampInt(batchForm.historyMin, 0, 200, 5);
    const hi = clampInt(batchForm.historyMax, 0, 200, 25);
    const historyMin = Math.min(lo, hi);
    const historyMax = Math.max(lo, hi);
    const weights = Object.fromEntries(Object.entries(batchForm.weights)
      .map(([key, value]) => [key, clampInt(value, 0, 20, 0)]));
    const base = {
      count, cityMode: batchForm.cityMode, city: batchForm.city,
      levelWeights: weights, slotMode: batchForm.slotMode, autoEnable: batchForm.autoEnable,
    };
    let res;
    try {
      res = await aiUserApi.batch({ ...base, historyMin, historyMax });
    } catch {
      // 本地后端未重启时仍是旧版接口，不认识 historyMin/historyMax 会报参数不合法；
      // 降级用旧参数 historyCount（取范围中值）重试一次，重启后端后自动走范围随机。
      res = await aiUserApi.batch({ ...base, historyCount: Math.round((historyMin + historyMax) / 2) });
    }
    message.success(`已生成 ${res.created} 个 AI 用户`);
    batchOpen.value = false; page.value = 1; await load();
  } catch (cause) { message.error(errorMessage(cause)); } finally { acting.value = false; }
}

// ---------- 批量操作 / 运行控制 ----------
async function batchAction(ids: string[], action: string, confirmText?: string) {
  if (!ids.length) { message.warning('请先勾选 AI 用户'); return; }
  const run = async () => {
    acting.value = true;
    try {
      await aiUserApi.batchAction(ids, action);
      message.success('操作完成'); selected.value = []; await load();
    } catch (cause) { message.error(errorMessage(cause)); } finally { acting.value = false; }
  };
  if (confirmText) Modal.confirm({ title: confirmText, okText: '确认', cancelText: '取消', okType: 'danger', onOk: run });
  else await run();
}
async function toggleMaster(checked: boolean) {
  try { overview.value = await aiUserApi.control(checked); message.success(checked ? 'AI 用户模拟已开启' : 'AI 用户模拟已关闭'); }
  catch (cause) { message.error(errorMessage(cause)); }
}
async function runOnce() {
  acting.value = true;
  try {
    const r = await aiUserApi.runOnce();
    message.success(`执行完成：${r.users} 个用户，生成记录 ${r.activities} 条，加入跑团 ${r.clubJoins} 次，打卡 ${r.checkins} 次`);
    await load();
  } catch (cause) { message.error(errorMessage(cause)); } finally { acting.value = false; }
}

async function loginAs(row: AiUserRow) {
  try {
    const { token } = await aiUserApi.impersonate(row.id);
    window.open('/dashboard#impersonate=' + token, '_blank');
    message.success(`已在新标签页以「${row.nickname}」身份登录，管理端会话不受影响`);
  } catch (cause) { message.error(errorMessage(cause)); }
}

// ---------- 日志 ----------
const logOpen = ref(false);
const logUser = ref<AiUserRow>();
const logs = ref<AiLog[]>([]);
const ACTION_NAMES: Record<string, string> = {
  CREATE: '创建', CONFIG: '配置', ENABLE: '启用', PAUSE: '暂停', CLEAR: '清空数据',
  ACTIVITY: '运动记录', JOIN_CLUB: '加入跑团', APPLY_CLUB: '申请跑团', CREATE_CLUB: '创建跑团',
  CHECKIN: '打卡', POST: '发布动态',
};
async function openLogs(row: AiUserRow) {
  logUser.value = row; logOpen.value = true; logs.value = [];
  try { logs.value = await aiUserApi.logs(row.id); }
  catch (cause) { message.error(errorMessage(cause)); }
}

onMounted(async () => { try { cities.value = await aiUserApi.cities(); } catch { /* 城市列表失败不阻塞 */ } await load(); });
onActivated(() => { void load(); });
</script>

<template>
  <div class="ai-page">
    <div class="ai-heading">
      <div>
        <h1>AI 用户管理</h1>
        <p>管理虚拟跑友，配置行为规则，让跑虫社区持续保持活跃。</p>
      </div>
      <div class="ai-heading-actions">
        <Button class="eco-primary" @click="openCreate">+ 新增 AI 用户</Button>
        <Button @click="batchOpen = true">批量生成用户</Button>
      </div>
    </div>

    <Alert v-if="error" type="error" :message="error" show-icon class="ai-alert" />

    <div class="ai-cards">
      <div class="ai-card"><span>AI 用户总数</span><strong>{{ overview?.total ?? '—' }}</strong></div>
      <div class="ai-card"><span>正常运行</span><strong>{{ overview?.running ?? '—' }}</strong></div>
      <div class="ai-card"><span>已暂停</span><strong>{{ overview?.paused ?? '—' }}</strong></div>
      <div class="ai-card"><span>今日已执行行为</span><strong>{{ overview?.todayActions ?? '—' }}</strong></div>
      <div class="ai-card"><span>今日生成运动记录</span><strong>{{ overview?.todayActivities ?? '—' }}</strong></div>
      <div class="ai-card ai-control">
        <div class="ai-control-top">
          <span>AI 用户模拟总开关</span>
          <Switch :checked="overview?.masterEnabled" @change="(v: any) => toggleMaster(!!v)" />
        </div>
        <div class="ai-control-state">当前状态：<b :class="overview?.masterEnabled ? 'on' : 'off'">{{ overview?.masterEnabled ? '运行中' : '已关闭' }}</b></div>
        <div class="ai-control-actions">
          <Button size="small" :loading="acting" @click="runOnce">立即执行一次</Button>
          <Button size="small" @click="batchAction(records.map(r => r.id), 'PAUSE')">暂停本页</Button>
          <Button size="small" @click="batchAction(records.map(r => r.id), 'ENABLE')">恢复本页</Button>
        </div>
      </div>
    </div>

    <section class="panel ai-panel">
      <div class="ai-filters">
        <Input v-model:value="keyword" placeholder="搜索昵称或跑友编码…" allow-clear style="width:230px" @press-enter="query" @change="query" />
        <label>所在城市<Select v-model:value="cityFilter" allow-clear placeholder="全部" style="width:110px"
          :options="cities.map(c => ({ value: c, label: c }))" @change="query" /></label>
        <label>跑步水平<Select v-model:value="levelFilter" allow-clear placeholder="全部" style="width:110px"
          :options="LEVELS" @change="query" /></label>
        <label>运行状态<Select v-model:value="statusFilter" allow-clear placeholder="全部" style="width:110px"
          :options="[{ value: 'RUNNING', label: '运行中' }, { value: 'PAUSED', label: '已暂停' }]" @change="query" /></label>
        <label class="ai-sort">排序<Select v-model:value="sort" style="width:120px" @change="query"
          :options="[{ value: 'active', label: '最近活跃' }, { value: 'distance', label: '累计跑量' }, { value: 'created', label: '创建时间' }]" /></label>
      </div>
      <div class="ai-batchbar">
        <span>已选 {{ selected.length }} 个</span>
        <Button size="small" :disabled="!selected.length" @click="batchAction(selected, 'ENABLE')">批量启用</Button>
        <Button size="small" :disabled="!selected.length" @click="batchAction(selected, 'PAUSE')">批量暂停</Button>
        <Button size="small" :disabled="!selected.length"
          @click="batchAction(selected, 'CLEAR_ACTIVITIES', `清空所选 ${selected.length} 个 AI 用户的全部运动数据？账号与跑团关系保留。`)">批量清空运动数据</Button>
        <Button size="small" danger :disabled="!selected.length"
          @click="batchAction(selected, 'DELETE', `删除所选 ${selected.length} 个 AI 用户？其运动记录、跑团关系等数据将一并删除。`)">批量删除</Button>
      </div>
      <Table :columns="columns" :data-source="records" :loading="busy" :pagination="false" row-key="id" size="middle" :scroll="{ x: 1530 }">
        <template #headerCell="{ column }">
          <Checkbox v-if="column.key === 'check'" :checked="allChecked" @change="(e: any) => toggleAll(e.target.checked)" />
        </template>
        <template #bodyCell="{ column, record }">
          <Checkbox v-if="column.key === 'check'" :checked="selected.includes(record.id)"
            @change="(e: any) => toggleOne(record.id, e.target.checked)" />
          <div v-else-if="column.key === 'user'" class="ai-user">
            <img v-if="record.avatar" :src="record.avatar" alt="" />
            <i v-else>{{ record.nickname.slice(0, 1) }}</i>
            <div><strong>{{ record.nickname }}</strong><small>{{ record.runnerCode ?? record.username }}</small></div>
          </div>
          <span v-else-if="column.key === 'city'">{{ record.city }}</span>
          <SourceBrand v-else-if="column.key === 'provider'" :provider="record.providerCode || 'COROS'" />
          <span v-else-if="column.key === 'level'" class="ai-tag">{{ levelName(record.level) }}</span>
          <span v-else-if="column.key === 'totalKm'" class="ai-num">{{ record.totalKm }} km</span>
          <span v-else-if="column.key === 'recentKm'" class="ai-num">{{ record.recent30Km }} km</span>
          <span v-else-if="column.key === 'acts'">{{ record.activityCount }} 条</span>
          <span v-else-if="column.key === 'clubs'">{{ record.clubCount }} 个</span>
          <span v-else-if="column.key === 'active'">{{ fmtTime(record.lastActiveAt) }}</span>
          <span v-else-if="column.key === 'status'" :class="record.running ? 'ai-on' : 'ai-off'">
            ● {{ record.running ? '运行中' : '已暂停' }}</span>
          <div v-else-if="column.key === 'actions'" class="ai-actions">
            <button @click="loginAs(record as AiUserRow)">登录该用户</button>
            <button @click="openEdit(record as AiUserRow, 'edit')">编辑</button>
            <button @click="openEdit(record as AiUserRow, 'behavior')">行为配置</button>
            <button @click="openLogs(record as AiUserRow)">日志</button>
            <button @click="batchAction([record.id], record.running ? 'PAUSE' : 'ENABLE')">{{ record.running ? '暂停' : '启用' }}</button>
            <button @click="batchAction([record.id], 'CLEAR_ACTIVITIES', `清空「${record.nickname}」的全部运动数据？`)">清空数据</button>
            <button class="danger" @click="batchAction([record.id], 'DELETE', `删除「${record.nickname}」？其全部数据将一并删除。`)">删除</button>
          </div>
        </template>
      </Table>
      <div class="ai-pagination">
        <span>共 {{ total }} 条</span>
        <Pagination :current="page" :page-size="size" :total="total" show-size-changer
          :page-size-options="['10', '20', '50']" @change="paginate" />
      </div>
    </section>

    <!-- 新增 / 编辑 / 行为配置 -->
    <Modal v-model:open="formOpen" wrap-class-name="ai-modal-wrap" :title="formTitle" :width="760" :confirm-loading="acting"
      :ok-text="formMode === 'create' ? '创建用户' : '保存'" cancel-text="取消" @ok="submitForm">
      <div class="ai-form-grid">
        <section>
          <h3>基础资料</h3>
          <label>昵称<Input v-model:value="form.nickname" placeholder="留空随机生成网名" /></label>
          <label>所在城市<Select v-model:value="form.city" style="width:100%"
            :options="cities.map(c => ({ value: c, label: c }))" /></label>
          <label>性别展示<Radio.Group v-model:value="form.genderPref">
            <Radio value="HIDDEN">不展示</Radio><Radio value="MALE">男</Radio><Radio value="FEMALE">女</Radio>
          </Radio.Group></label>
          <label>年龄段<Select v-model:value="form.ageRange" style="width:100%"
            :options="['18-20', '20-30', '30-40', '40-50', '50+'].map(v => ({ value: v, label: v + '岁' }))" /></label>
          <label>个人简介<Input v-model:value="form.signature" placeholder="留空随机生成" :maxlength="100" /></label>
          <label v-if="formMode === 'create'">历史跑步数据（条）
            <InputNumber v-model:value="form.historyCount" :min="0" :max="200" style="width:100%" />
            <small>创建时按每周天数分布生成到过去日期，含 GPS 轨迹与心率采样</small></label>
        </section>
        <section>
          <h3>跑步能力配置</h3>
          <label>跑步水平<Radio.Group v-model:value="form.level">
            <Radio v-for="l in LEVELS" :key="l.value" :value="l.value">{{ l.label }}</Radio>
          </Radio.Group></label>
          <label>单次距离范围（公里）
            <span class="ai-range"><InputNumber v-model:value="form.distMinKm" :min="1" :max="60" /> –
            <InputNumber v-model:value="form.distMaxKm" :min="1" :max="60" /></span></label>
          <label>参考配速范围 {{ paceText(form.paceMinS) }} – {{ paceText(form.paceMaxS) }} /公里
            <Slider v-model:value="paceRange" range :min="240" :max="600" :step="5" /></label>
          <label>每周跑步天数<InputNumber v-model:value="form.weeklyDays" :min="1" :max="7" style="width:100%" /></label>
          <label>常见跑步时段<Checkbox.Group v-model:value="form.timeSlots" :options="SLOTS" /></label>
          <label class="ai-switch">偏好长距离<Switch v-model:checked="form.longPref" /></label>
        </section>
      </div>
      <section class="ai-form-state">
        <h3>{{ formMode === 'behavior' ? '社区与运行行为' : '初始状态' }}</h3>
        <div class="ai-switch-grid">
          <label class="ai-switch">立即启用<Switch v-model:checked="form.running" /></label>
          <label class="ai-switch">自动生成运动记录<Switch v-model:checked="form.autoActivity" /></label>
          <label class="ai-switch">自动加入跑团<Switch v-model:checked="form.autoClub" /></label>
          <label class="ai-switch">自动打卡<Switch v-model:checked="form.autoCheckin" /></label>
          <label class="ai-switch">自动发布动态<Switch v-model:checked="form.autoPost" /></label>
        </div>
        <div class="ai-form-grid" style="margin-top:12px">
          <label>行为随机概率 {{ form.probability }}%
            <Slider v-model:value="form.probability" :min="0" :max="100" /></label>
          <label>每日最多生成记录<InputNumber v-model:value="form.dailyMax" :min="1" :max="3" style="width:100%" /></label>
        </div>
      </section>
    </Modal>

    <!-- 批量生成 -->
    <Modal v-model:open="batchOpen" wrap-class-name="ai-modal-wrap" title="批量生成 AI 用户" :width="620" :confirm-loading="acting"
      ok-text="确认生成" cancel-text="取消" @ok="submitBatch">
      <div class="ai-form-grid">
        <label>生成数量<InputNumber v-model:value="batchForm.count" :min="1" :max="200" style="width:100%" />
          <small>预计生成 {{ batchForm.count }} 个用户</small></label>
        <label>每人历史跑步数据范围（条）
          <span class="ai-range"><InputNumber v-model:value="batchForm.historyMin" :min="0" :max="200" /><em>至</em><InputNumber v-model:value="batchForm.historyMax" :min="0" :max="200" /></span>
          <small>每人在范围内随机生成，不会人人相同</small></label>
        <label>城市范围<Radio.Group v-model:value="batchForm.cityMode">
          <Radio value="RANDOM">全国随机</Radio><Radio value="FIXED">指定城市</Radio></Radio.Group></label>
        <label v-if="batchForm.cityMode === 'FIXED'">指定城市<Select v-model:value="batchForm.city" style="width:100%"
          :options="cities.map(c => ({ value: c, label: c }))" /></label>
        <label>活跃时间分布<Select v-model:value="batchForm.slotMode" style="width:100%" :options="[
          { value: 'RANDOM', label: '随机' }, { value: 'MORNING', label: '清晨' },
          { value: 'DAYTIME', label: '白天' }, { value: 'EVENING', label: '晚上' }]" /></label>
        <label class="ai-switch">自动启用<Switch v-model:checked="batchForm.autoEnable" /></label>
      </div>
      <h3 style="margin:16px 0 8px">跑步水平分布（权重）</h3>
      <div class="ai-weights">
        <label v-for="l in LEVELS" :key="l.value">{{ l.label }}
          <InputNumber v-model:value="batchForm.weights[l.value]" :min="0" :max="20" /></label>
      </div>
      <p class="ai-note">昵称与头像随机生成；多数人有固定时段与常去地点、偶尔变化，部分人会加入跑团，跑团不足时达标用户会创建跑团。</p>
    </Modal>

    <!-- 行为日志 -->
    <Modal v-model:open="logOpen" wrap-class-name="ai-modal-wrap" :title="`行为日志 · ${logUser?.nickname ?? ''}`" :footer="null" :width="560">
      <div v-if="!logs.length" class="ai-empty">暂无行为日志</div>
      <div v-for="log in logs" :key="log.id" class="ai-log">
        <span class="ai-tag">{{ ACTION_NAMES[log.action] ?? log.action }}</span>
        <span class="ai-log-detail">{{ log.detail }}</span>
        <small>{{ fmtTime(log.createdAt) }}</small>
      </div>
    </Modal>
  </div>
</template>

<style scoped>
.ai-page{--eco:#269B65;--eco-deep:#197A4E;--eco-soft:#E9F5ED;--eco-text:#26352D}
.ai-heading{display:flex;justify-content:space-between;align-items:flex-start;gap:16px;margin-bottom:16px}
.ai-heading h1{font-size:24px;margin:0 0 4px;color:var(--text)}
.ai-heading p{color:var(--muted);font-size:13px;margin:0}
.ai-heading-actions{display:flex;gap:10px}
.eco-primary{background:var(--eco)!important;border-color:var(--eco)!important;color:#fff!important}
.eco-primary:hover{background:var(--eco-deep)!important}
.ai-alert{margin-bottom:14px}
.ai-cards{display:grid;grid-template-columns:repeat(5,minmax(120px,1fr)) minmax(250px,1.4fr);gap:14px;margin-bottom:16px}
.ai-card{background:var(--surface);border:1px solid var(--border);border-radius:12px;padding:16px 18px}
.ai-card span{color:var(--muted);font-size:13px}
.ai-card strong{display:block;font-size:28px;margin-top:6px;color:var(--eco-deep);font-variant-numeric:tabular-nums}
.ai-control{background:var(--eco-soft);border-color:transparent}
.ai-control-top{display:flex;justify-content:space-between;align-items:center;font-weight:600;color:var(--text)}
.ai-control-state{font-size:12px;color:var(--muted);margin:6px 0 10px}
.ai-control-state .on{color:var(--eco-deep)} .ai-control-state .off{color:#b7791f}
.ai-control-actions{display:flex;gap:8px;flex-wrap:wrap}
.ai-panel{padding:16px 18px}
.ai-filters{display:flex;gap:14px;flex-wrap:wrap;align-items:center;margin-bottom:12px}
.ai-filters label{display:flex;gap:8px;align-items:center;font-size:13px;color:var(--muted)}
.ai-sort{margin-left:auto}
.ai-batchbar{display:flex;gap:8px;align-items:center;margin-bottom:12px;font-size:13px;color:var(--muted);flex-wrap:wrap}
.ai-user{display:flex;gap:10px;align-items:center}
.ai-user img,.ai-user i{width:38px;height:38px;border-radius:50%;object-fit:cover;flex-shrink:0}
.ai-user i{display:grid;place-items:center;background:var(--eco-soft);color:var(--eco-deep);font-style:normal;font-weight:700}
.ai-user strong{display:block;font-size:13px}
.ai-user small{color:var(--muted);font-size:11px}
.ai-tag{background:var(--eco-soft);color:var(--eco-deep);border-radius:5px;padding:2px 8px;font-size:12px;white-space:nowrap}
.ai-num{font-variant-numeric:tabular-nums;font-weight:550}
.ai-on{color:var(--eco-deep);font-size:12px;white-space:nowrap}
.ai-off{color:#b7791f;font-size:12px;white-space:nowrap}
.ai-actions{display:flex;gap:10px;flex-wrap:wrap}
.ai-actions button{background:none;border:0;padding:0;color:var(--eco-deep);cursor:pointer;font-size:12px;white-space:nowrap}
.ai-actions button:hover{text-decoration:underline}
.ai-actions .danger{color:#d64545}
.ai-pagination{display:flex;justify-content:space-between;align-items:center;padding-top:14px;color:var(--muted);font-size:13px}
.ai-form-grid{display:grid;grid-template-columns:1fr 1fr;gap:18px}
.ai-form-grid section h3,.ai-form-state h3{font-size:14px;margin:0 0 12px;color:var(--eco-deep)}
.ai-form-grid label,.ai-form-state label{display:grid;gap:6px;font-size:13px;margin-bottom:14px;color:var(--text)}
.ai-form-grid small{color:var(--muted);font-size:11px}
.ai-range{display:flex;gap:8px;align-items:center}
.ai-switch{display:flex!important;justify-content:space-between;align-items:center}
.ai-form-state{margin-top:6px;border-top:1px solid var(--border);padding-top:14px}
.ai-switch-grid{display:grid;grid-template-columns:1fr 1fr;gap:4px 24px}
.ai-weights{display:flex;gap:16px;flex-wrap:wrap}
.ai-weights label{display:grid;gap:6px;font-size:13px}
.ai-note{color:var(--muted);font-size:12px;margin-top:14px}
.ai-log{display:flex;gap:10px;align-items:center;padding:9px 0;border-bottom:1px solid var(--border);font-size:13px}
.ai-log-detail{flex:1}
.ai-log small{color:var(--muted)}
.ai-empty{color:var(--muted);text-align:center;padding:24px}
.ai-form-grid .ant-radio-group,.ai-form-grid .ant-checkbox-group{display:flex;gap:16px;flex-wrap:wrap}
.ai-form-grid .ant-radio-wrapper,.ai-form-grid .ant-checkbox-wrapper{display:inline-flex;align-items:center;gap:6px;margin:0}
.ai-page .ant-switch-checked{background:var(--eco)}
:global(.ai-modal-wrap .ant-switch-checked){background:#269B65}
:global(.ai-modal-wrap .ant-btn-primary){background:#269B65;border-color:#269B65;color:#fff}
:global(.ai-modal-wrap .ant-btn-primary:hover){background:#197A4E;border-color:#197A4E;color:#fff}
:global(.ai-modal-wrap .ant-radio-checked .ant-radio-inner){border-color:#269B65;background:#269B65}
:global(.ai-modal-wrap .ant-checkbox-checked .ant-checkbox-inner){background:#269B65;border-color:#269B65}
:global(.ai-modal-wrap .ant-slider-track){background:#65B985}
:global(.ai-modal-wrap .ant-slider-handle::after){box-shadow:0 0 0 2px #269B65}
@media(max-width:1200px){.ai-cards{grid-template-columns:repeat(3,1fr)}}
@media(max-width:760px){.ai-cards{grid-template-columns:repeat(2,1fr)}.ai-form-grid{grid-template-columns:1fr}}
:global(html[data-theme='dark'] .ai-page){--eco:#3cb179;--eco-deep:#7bd3a5;--eco-soft:#173527;--eco-text:#e6f2ea}
:global(html[data-theme='dark'] .ai-page .ai-control-state .off){color:#e3b341}
:global(html[data-theme='dark'] .ai-page .ai-off){color:#e3b341}
</style>
