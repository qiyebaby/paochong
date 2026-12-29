<script setup lang="ts">
import { computed, onBeforeUnmount, onMounted, ref, watch } from 'vue';
import { Alert, Button, Input, Select, Spin, Table, TableColumn, message as toast } from 'ant-design-vue';
import { errorMessage } from '../../api/client';
import { raceApi, type Race } from '../../api/race';
import {
  AI_RACE_FIELDS, aiRaceApi, aiRaceFieldLabel, formatConfidence, isTrustedRow,
  type AiChatMessage, type AiCompleteResult, type AiModelSettings, type AiProposalRow,
  type AiRaceLog, type AiSearchRace, type AiSearchResult,
} from '../../api/aiRace';
import AiRaceProposalTable from './AiRaceProposalTable.vue';
import StudioIcon from '../../components/StudioIcon.vue';

const activeTab = ref<'search' | 'complete' | 'chat'>('search');

// ---- 模型配置状态：未配置明确引导去系统配置；读取失败不冒充未配置 ----
const model = ref<AiModelSettings>();
const modelError = ref('');
const modelLoading = ref(false);
const configured = computed(() => model.value?.configured === true);
async function loadModel() {
  if (modelLoading.value) return;
  modelLoading.value = true; modelError.value = '';
  try { model.value = await aiRaceApi.modelSettings(); }
  catch (e) { modelError.value = errorMessage(e); }
  finally { modelLoading.value = false; }
}

// ---- 真实等待计时：只显示已用秒数，不造假进度 ----
function useElapsed() {
  const seconds = ref(0);
  let timer: ReturnType<typeof setInterval> | undefined;
  const start = () => {
    seconds.value = 0;
    const began = Date.now();
    timer = setInterval(() => { seconds.value = Math.floor((Date.now() - began) / 1000); }, 500);
  };
  const stop = () => { if (timer) clearInterval(timer); timer = undefined; };
  onBeforeUnmount(stop);
  return { seconds, start, stop };
}
const searchElapsed = useElapsed();
const completeElapsed = useElapsed();
const chatElapsed = useElapsed();

// ================= 智能检索 =================
const prompt = ref('');
const searching = ref(false);
const searchResult = ref<AiSearchResult>();
interface SearchCard { race: AiSearchRace; creating: boolean; createdId: number | null; duplicate: boolean }
const searchCards = ref<SearchCard[]>([]);
const promptExamples = [
  '2027年3月广东有哪些马拉松',
  '查找2026上海马拉松的报名时间和官网',
  '下半年华东地区全马赛事，规模万人以上',
];
async function runSearch() {
  const text = prompt.value.trim();
  if (!text || searching.value) return;
  searching.value = true; searchResult.value = undefined; searchCards.value = [];
  searchElapsed.start();
  try {
    const result = await aiRaceApi.search(text);
    searchResult.value = result;
    searchCards.value = result.races.map(race => ({ race, creating: false, createdId: null, duplicate: false }));
    if (!result.races.length) toast.warning(result.message || '未识别到赛事，可换个说法再试', 6);
  } catch (e) { toast.error(errorMessage(e), 6); }
  finally { searching.value = false; searchElapsed.stop(); }
}
function visibleFields(race: AiSearchRace) {
  return AI_RACE_FIELDS
    .map(f => ({ ...f, value: race.fields[f.key], source: race.fieldSources?.[f.key] }))
    .filter(f => f.value !== null && f.value !== undefined && String(f.value).trim() !== '');
}
async function createFromCard(card: SearchCard) {
  if (card.creating || card.createdId) return;
  card.creating = true;
  try {
    const result = await aiRaceApi.create(card.race.fields);
    card.createdId = result.raceId; card.duplicate = result.duplicate;
    toast.success(result.duplicate
      ? `库中已有该赛事（#${result.raceId}），未重复入库`
      : `已入库：${String(card.race.fields.name ?? '赛事')}（#${result.raceId}）`);
    void loadLogs(); void loadRaces();
  } catch (e) { toast.error(errorMessage(e), 6); }
  finally { card.creating = false; }
}
function goComplete(raceId: number) {
  activeTab.value = 'complete';
  selectedRaceId.value = raceId;
}

// ================= 数据补全 =================
const races = ref<Race[]>([]);
const racesLoading = ref(false);
const selectedRaceId = ref<number>();
const completing = ref(false);
const proposal = ref<AiCompleteResult>();
const proposalSelected = ref<string[]>([]);
const applying = ref(false);
const appliedDone = ref(false);
const raceOptions = computed(() => races.value.map(r => ({
  value: r.id,
  label: `${r.name}${r.raceDate ? ' · ' + r.raceDate : ''}${r.city ? ' · ' + r.city : ''}`,
})));
async function loadRaces() {
  if (racesLoading.value) return;
  racesLoading.value = true;
  try { races.value = await raceApi.adminList(); }
  catch (e) { toast.error(errorMessage(e)); }
  finally { racesLoading.value = false; }
}
async function runComplete() {
  if (!selectedRaceId.value || completing.value) return;
  completing.value = true; proposal.value = undefined; proposalSelected.value = []; appliedDone.value = false;
  completeElapsed.start();
  try {
    const result = await aiRaceApi.complete(selectedRaceId.value);
    proposal.value = result;
    proposalSelected.value = result.rows.filter(isTrustedRow).map(r => r.field);
    if (!result.rows.length) toast.warning(result.message || '没有查到可补全的字段', 6);
  } catch (e) { toast.error(errorMessage(e), 6); }
  finally { completing.value = false; completeElapsed.stop(); }
}
async function applyProposal(token: string, fields: string[]): Promise<boolean> {
  const result = await aiRaceApi.apply(token, fields);
  if (result.alreadyApplied) toast.warning('该提案已应用过，未重复写入');
  else toast.success(`已应用 ${result.appliedFields.length} 个字段：${result.appliedFields.map(aiRaceFieldLabel).join('、')}`, 6);
  void loadLogs(); void loadRaces();
  return true;
}
async function applyComplete() {
  if (!proposal.value || !proposalSelected.value.length || applying.value) return;
  applying.value = true;
  try {
    await applyProposal(proposal.value.proposalToken, [...proposalSelected.value]);
    appliedDone.value = true; proposalSelected.value = [];
  } catch (e) { toast.error(errorMessage(e), 6); }
  finally { applying.value = false; }
}

// ================= AI 对话 =================
interface ChatEntry {
  role: 'user' | 'assistant'; content: string;
  proposalToken?: string | null; rows?: AiProposalRow[]; selected: string[];
  applying?: boolean; applied?: boolean;
  cards?: SearchCard[];
}
const chatEntries = ref<ChatEntry[]>([]);
const chatInput = ref('');
const chatting = ref(false);
async function sendChat() {
  const text = chatInput.value.trim();
  if (!text || chatting.value) return;
  chatInput.value = '';
  chatEntries.value = [...chatEntries.value, { role: 'user', content: text, selected: [] }];
  chatting.value = true; chatElapsed.start();
  try {
    const history: AiChatMessage[] = chatEntries.value.map(e => ({ role: e.role, content: e.content }));
    const result = await aiRaceApi.chat(history);
    const entry: ChatEntry = { role: 'assistant', content: result.reply || '（无回复内容）', selected: [] };
    if (result.proposalToken && result.rows?.length) {
      entry.proposalToken = result.proposalToken;
      entry.rows = result.rows;
      entry.selected = result.rows.filter(isTrustedRow).map(r => r.field);
    }
    if (result.races?.length)
      entry.cards = result.races.map(race => ({ race, creating: false, createdId: null, duplicate: false }));
    chatEntries.value = [...chatEntries.value, entry];
  } catch (e) { toast.error(errorMessage(e), 6); }
  finally { chatting.value = false; chatElapsed.stop(); }
}
async function applyChatProposal(entry: ChatEntry) {
  if (!entry.proposalToken || !entry.selected.length || entry.applying || entry.applied) return;
  entry.applying = true;
  try {
    await applyProposal(entry.proposalToken, [...entry.selected]);
    entry.applied = true; entry.selected = [];
  } catch (e) { toast.error(errorMessage(e), 6); }
  finally { entry.applying = false; }
}

// ================= 操作日志 =================
const logs = ref<AiRaceLog[]>([]);
const logsLoading = ref(false);
async function loadLogs() {
  if (logsLoading.value) return;
  logsLoading.value = true;
  try { logs.value = await aiRaceApi.logs(100); }
  catch (e) { toast.error(errorMessage(e)); }
  finally { logsLoading.value = false; }
}


// ================= 会话列表（前端本地会话，刷新保留） =================
interface AiSession { id: string; title: string; updatedAt: number; mode: 'search' | 'complete' | 'chat';
  prompt: string; chatEntries: ChatEntry[] }
const SESSION_KEY = 'paochong-ai-race-sessions';
const sessions = ref<AiSession[]>([]);
const activeSessionId = ref('');
const showLogs = ref(false);
function persistSessions() {
  try { localStorage.setItem(SESSION_KEY, JSON.stringify(sessions.value.slice(0, 30))); } catch { /* 本地存储不可用时忽略 */ }
}
function snapshotSession() {
  const title = (chatEntries.value.find(e => e.role === 'user')?.content || prompt.value || '新对话').slice(0, 24);
  const current: AiSession = { id: activeSessionId.value || String(Date.now()), title,
    updatedAt: Date.now(), mode: activeTab.value, prompt: prompt.value,
    chatEntries: JSON.parse(JSON.stringify(chatEntries.value)) as ChatEntry[] };
  activeSessionId.value = current.id;
  sessions.value = [current, ...sessions.value.filter(s => s.id !== current.id)].slice(0, 30);
  persistSessions();
}
function newSession() {
  activeSessionId.value = String(Date.now());
  chatEntries.value = []; chatInput.value = ''; prompt.value = '';
  searchResult.value = undefined; searchCards.value = []; proposal.value = undefined;
  activeTab.value = 'chat';
}
function openSession(session: AiSession) {
  activeSessionId.value = session.id;
  activeTab.value = session.mode;
  prompt.value = session.prompt || '';
  chatEntries.value = JSON.parse(JSON.stringify(session.chatEntries || [])) as ChatEntry[];
  searchResult.value = undefined; searchCards.value = []; proposal.value = undefined;
}
function removeSession(id: string) {
  sessions.value = sessions.value.filter(s => s.id !== id);
  persistSessions();
  if (activeSessionId.value === id) newSession();
}
watch([chatEntries, prompt, activeTab], () => { if (chatEntries.value.length || prompt.value) snapshotSession(); }, { deep: true });

// ================= 快捷卡片 =================
const quickCards = [
  { key: 'search', icon: 'trophy' as const, title: '智能赛事检索', desc: '搜索全国马拉松赛事，整理官方赛事信息。' },
  { key: 'complete', icon: 'database' as const, title: '赛事数据补全', desc: '自动检查缺失字段，查找可靠来源并完善数据。' },
  { key: 'analysis', icon: 'chart' as const, title: '数据智能分析', desc: '统计赛事数据，识别异常和重复记录。' },
  { key: 'query', icon: 'zap' as const, title: '数据库智能查询', desc: '使用自然语言查询和分析系统数据。' },
];
function runQuick(key: string) {
  if (key === 'search') { activeTab.value = 'search'; if (!prompt.value) prompt.value = '帮我检索 2027 年广东省已经公布的马拉松赛事，并整理完整的赛事信息。'; }
  else if (key === 'complete') activeTab.value = 'complete';
  else if (key === 'analysis') { activeTab.value = 'chat'; chatInput.value = '检查赛事数据完整性，找出可能重复和规模异常的赛事'; }
  else { activeTab.value = 'chat'; chatInput.value = '今年有多少场全马赛事？广东省目前有哪些半马赛事？'; }
}

// ================= 任务步骤与右侧面板（真实状态驱动） =================
const busy = computed(() => searching.value || completing.value || chatting.value);
const busySeconds = computed(() => searching.value ? searchElapsed.seconds.value
  : completing.value ? completeElapsed.seconds.value : chatElapsed.seconds.value);
const taskSteps = computed(() => {
  const labels = activeTab.value === 'complete'
    ? ['读取赛事当前数据', '搜索官方赛事公告', '读取赛事规程', '提取缺失字段', '与现有数据交叉核验']
    : ['分析检索条件', '搜索官方赛事公告', '读取赛事规程', '提取赛事组别及规模', '数据交叉核验'];
  return labels.map((label, i) => ({ label,
    state: busy.value ? (i === 0 ? 'done' : i === 1 ? 'active' : 'pending') : 'done' }));
});
const hasTask = computed(() => busy.value || !!searchResult.value || !!proposal.value
  || chatEntries.value.some(e => e.cards?.length || e.rows?.length));
const taskStats = computed(() => {
  if (searchResult.value) return {
    found: searchResult.value.identifiedCount,
    official: searchResult.value.sources.filter(s => s.official).length,
    pending: searchResult.value.pendingCount,
    completeness: searchCards.value.length
      ? Math.round(searchCards.value.reduce((sum, c) => sum + visibleFields(c.race).length, 0)
          / (searchCards.value.length * AI_RACE_FIELDS.length) * 100) : 0 };
  if (proposal.value) return {
    found: 1, official: proposal.value.sources.filter(s => s.official).length,
    pending: proposal.value.rows.filter(r => !isTrustedRow(r) && r.suggested).length,
    completeness: proposal.value.rows.length
      ? Math.round(proposal.value.rows.filter(r => r.current || r.suggested).length / proposal.value.rows.length * 100) : 0 };
  return { found: 0, official: 0, pending: 0, completeness: 0 };
});
const taskSources = computed(() => searchResult.value?.sources ?? proposal.value?.sources ?? []);
interface PreviewRow { label: string; value: string; state: 'confirmed' | 'pending' | 'missing' | 'conflict' }
const previewRows = computed<PreviewRow[]>(() => {
  const card = searchCards.value[0];
  if (card) {
    const keys = ['name', 'raceDate', 'city', 'events', 'scale'];
    return keys.map(key => {
      const field = AI_RACE_FIELDS.find(f => f.key === key)!;
      const value = card.race.fields[key];
      const conflict = card.race.conflicts.some(c => c.includes(field.label));
      return { label: field.label, value: value ? String(value) : '未找到',
        state: conflict ? 'conflict' : value ? (card.race.fieldSources?.[key]?.sourceUrl ? 'confirmed' : 'pending') : 'missing' };
    });
  }
  if (proposal.value) return proposal.value.rows.slice(0, 8).map(r => ({
    label: r.label, value: r.suggested || r.current || '未找到',
    state: r.status === '冲突' ? 'conflict' : isTrustedRow(r) ? 'confirmed' : r.suggested ? 'pending' : 'missing' }));
  return [];
});
const previewStateLabel = { confirmed: '已确认', pending: '待核验', missing: '未找到', conflict: '存在冲突' } as const;

onMounted(() => {
  try { sessions.value = JSON.parse(localStorage.getItem(SESSION_KEY) || '[]') as AiSession[]; } catch { sessions.value = []; }
  void loadModel(); void loadRaces(); void loadLogs();
});
</script>

<template>
  <div class="ai-workspace" :class="{ 'has-task': hasTask }">
    <!-- 左：AI 会话列表 -->
    <aside class="session-panel panel">
      <Button type="primary" block class="new-session" @click="newSession">＋ 新建对话</Button>
      <div class="session-nav">
        <button :class="{ on: activeTab === 'search' }" @click="activeTab = 'search'"><StudioIcon name="trophy" />赛事数据检索</button>
        <button :class="{ on: activeTab === 'complete' }" @click="activeTab = 'complete'"><StudioIcon name="database" />赛事信息补全</button>
        <button :class="{ on: activeTab === 'chat' }" @click="activeTab = 'chat'"><StudioIcon name="zap" />AI 对话</button>
        <button :class="{ on: showLogs }" @click="showLogs = !showLogs; if (showLogs) loadLogs()"><StudioIcon name="list" />操作日志</button>
      </div>
      <div class="session-title">最近对话</div>
      <div class="session-list">
        <div v-for="s in sessions" :key="s.id" class="session-item" :class="{ on: s.id === activeSessionId }">
          <button class="session-open" @click="openSession(s)"><span class="dot" />{{ s.title }}</button>
          <button class="session-remove" title="删除会话" @click="removeSession(s.id)">×</button>
        </div>
        <p v-if="!sessions.length" class="session-empty">暂无历史对话，发送第一条指令后会自动保存。</p>
      </div>
    </aside>

    <!-- 中：对话区 -->
    <main class="chat-main">
      <div class="ai-heading">
        <div>
          <h1>跑虫 <span>AI</span> 助手</h1>
          <p>懂赛事、懂数据，让赛事管理更简单。所有写入都需管理员确认。</p>
        </div>
        <span v-if="model" class="tag" :class="configured ? 'success' : 'warn'">
          {{ configured ? '模型已配置' + (model.model ? ' · ' + model.model : '') : '模型未配置' }}
        </span>
      </div>

      <Alert v-if="modelError" type="error" show-icon class="page-alert" :message="'读取 AI 模型配置失败：' + modelError">
        <template #action><Button size="small" :loading="modelLoading" @click="loadModel">重试</Button></template>
      </Alert>
      <Alert v-else-if="model && !configured" type="warning" show-icon class="page-alert"
        message="尚未配置 AI 模型，智能检索、数据补全与 AI 对话暂不可用。请先到系统配置的「AI 模型」页签填写接口地址、Key 与模型名，并用「测试连接」确认连通。">
        <template #action><RouterLink to="/admin/settings?tab=ai-model"><Button size="small" type="primary">去系统配置</Button></RouterLink></template>
      </Alert>

      <div class="quick-grid">
        <button v-for="card in quickCards" :key="card.key" class="quick-card"
          :class="{ on: (card.key === 'search' && activeTab === 'search') || (card.key === 'complete' && activeTab === 'complete') }"
          @click="runQuick(card.key)">
          <StudioIcon :name="card.icon" /><strong>{{ card.title }}</strong><small>{{ card.desc }}</small>
        </button>
      </div>

      <!-- 执行步骤：真实状态（已提交/执行中/待执行），不造假进度 -->
      <section v-if="busy" class="panel section steps-panel">
        <div class="chat-bubble assistant-bubble">
          <small>AI 助手</small>
          <p>正在处理，已等待 {{ busySeconds }} 秒，复杂检索可能需要一两分钟，请勿重复提交。</p>
          <ol class="steps">
            <li v-for="step in taskSteps" :key="step.label" :class="step.state">
              <span class="step-dot"><StudioIcon v-if="step.state === 'done'" name="check" /></span>{{ step.label }}
            </li>
          </ol>
        </div>
      </section>

      <!-- 智能检索结果 -->
      <template v-if="activeTab === 'search'">
        <div class="examples">
          <span>试试：</span>
          <button v-for="ex in promptExamples" :key="ex" type="button" :disabled="searching" @click="prompt = ex">{{ ex }}</button>
        </div>
        <template v-if="searchResult && !searching">
          <section class="panel section">
            <div class="counts">
              <span>来源 <strong>{{ searchResult.sourceCount }}</strong></span>
              <span>识别赛事 <strong>{{ searchResult.identifiedCount }}</strong></span>
              <span>已确认 <strong>{{ searchResult.confirmedCount }}</strong></span>
              <span>待确认 <strong>{{ searchResult.pendingCount }}</strong></span>
            </div>
            <p v-if="searchResult.message" class="result-message">{{ searchResult.message }}</p>
          </section>
          <section v-for="(card, i) in searchCards" :key="i" class="panel section race-card">
            <div class="race-card-head">
              <div><h2>{{ card.race.fields.name || '未命名赛事' }}</h2><p v-if="card.race.note">{{ card.race.note }}</p></div>
              <span v-if="card.createdId" class="tag success">{{ card.duplicate ? '已在库中' : '已入库' }} #{{ card.createdId }}</span>
              <span v-else-if="card.race.existingRaceId" class="tag warn">库中已有 #{{ card.race.existingRaceId }}</span>
              <span v-else class="tag neutral">新赛事</span>
            </div>
            <Alert v-if="card.race.conflicts.length" type="warning" show-icon class="card-alert"
              :message="'来源之间有冲突，入库前请核对：' + card.race.conflicts.join('；')" />
            <div class="field-grid">
              <div v-for="f in visibleFields(card.race)" :key="f.key" class="field-item">
                <small>{{ f.label }}</small><span class="field-value">{{ f.value }}</span>
                <span v-if="f.source?.sourceUrl || f.source?.confidence != null" class="field-source">
                  <a v-if="f.source?.sourceUrl" :href="f.source.sourceUrl" target="_blank" rel="noopener noreferrer">来源 ↗</a>
                  <span v-if="f.source?.confidence != null">置信度 {{ formatConfidence(f.source.confidence) }}</span>
                </span>
              </div>
            </div>
            <div class="card-actions">
              <Button v-if="card.race.existingRaceId && !card.createdId" @click="goComplete(card.race.existingRaceId)">去数据补全</Button>
              <Button v-if="!card.createdId" type="primary" :loading="card.creating" :disabled="!configured" @click="createFromCard(card)">
                {{ card.race.existingRaceId ? '仍要确认入库' : '确认入库' }}
              </Button>
            </div>
          </section>
          <section v-if="!searchCards.length" class="panel section empty">未识别到赛事，换个说法或补充年份、城市再试。</section>
        </template>
      </template>

      <!-- 数据补全 -->
      <template v-else-if="activeTab === 'complete'">
        <section class="panel section">
          <div class="complete-row">
            <Select v-model:value="selectedRaceId" show-search allow-clear class="race-select"
              placeholder="选择或搜索要补全的赛事（名称 / 日期 / 城市）"
              :options="raceOptions" :loading="racesLoading" :disabled="completing"
              :filter-option="(input: string, option: any) => String(option?.label ?? '').includes(input)" />
            <Button :loading="racesLoading" @click="loadRaces">刷新赛事列表</Button>
            <Button type="primary" :loading="completing" :disabled="!configured || !selectedRaceId" @click="runComplete">AI 补全</Button>
          </div>
          <template v-if="proposal && !completing">
            <p v-if="proposal.message" class="result-message">{{ proposal.message }}</p>
            <AiRaceProposalTable v-model:selected="proposalSelected" :rows="proposal.rows" :disabled="appliedDone" />
            <div class="card-actions">
              <span v-if="appliedDone" class="tag success">已应用，重新补全可再查一轮</span>
              <Button type="primary" :loading="applying" :disabled="appliedDone || !proposalSelected.length" @click="applyComplete">
                确认应用所选 {{ proposalSelected.length }} 个字段
              </Button>
            </div>
          </template>
        </section>
      </template>

      <!-- AI 对话 -->
      <template v-else>
        <section class="panel section">
          <div v-if="!chatEntries.length" class="empty">
            你好，我是跑虫 AI 助手。可以这样问：「帮我查 2027 年 4 月江苏的马拉松」「把横琴马拉松缺失的报名时间补上」。修改提案需你勾选确认后才会写入。
          </div>
          <div v-for="(entry, i) in chatEntries" :key="i" class="chat-entry" :class="entry.role">
            <div class="chat-bubble">
              <small>{{ entry.role === 'user' ? '我' : 'AI 助手' }}</small><p>{{ entry.content }}</p>
            </div>
            <div v-if="entry.rows?.length" class="chat-proposal">
              <AiRaceProposalTable v-model:selected="entry.selected" :rows="entry.rows" :disabled="entry.applied" />
              <div class="card-actions">
                <span v-if="entry.applied" class="tag success">已应用</span>
                <Button type="primary" :loading="entry.applying" :disabled="entry.applied || !entry.selected.length" @click="applyChatProposal(entry)">
                  确认应用所选 {{ entry.selected.length }} 个字段
                </Button>
              </div>
            </div>
            <div v-for="(card, j) in entry.cards ?? []" :key="j" class="chat-race">
              <div>
                <strong>{{ card.race.fields.name || '未命名赛事' }}</strong>
                <span class="chat-race-meta">{{ [card.race.fields.raceDate, card.race.fields.province, card.race.fields.city].filter(Boolean).join(' · ') }}</span>
                <span v-if="card.race.existingRaceId && !card.createdId" class="tag warn">库中已有 #{{ card.race.existingRaceId }}</span>
                <span v-if="card.createdId" class="tag success">{{ card.duplicate ? '已在库中' : '已入库' }} #{{ card.createdId }}</span>
              </div>
              <Button v-if="!card.createdId" size="small" type="primary" :loading="card.creating" :disabled="!configured" @click="createFromCard(card)">确认入库</Button>
            </div>
          </div>
        </section>
      </template>

      <!-- 操作日志 -->
      <section v-if="showLogs" class="panel section">
        <div class="chat-head"><strong>操作日志</strong><Button size="small" :loading="logsLoading" @click="loadLogs">刷新</Button></div>
        <Table :data-source="logs" row-key="id" size="small" :loading="logsLoading"
          :pagination="{ pageSize: 10, showSizeChanger: true, pageSizeOptions: ['10', '20', '50'], showTotal: (t: number) => '共 ' + t + ' 条' }"
          :scroll="{ x: 980 }" :locale="{ emptyText: '暂无 AI 操作记录' }">
          <TableColumn title="时间" width="160"><template #default="{ record }">{{ record.createdAt?.replace('T', ' ').slice(0, 16) }}</template></TableColumn>
          <TableColumn title="操作" data-index="action" width="130" />
          <TableColumn title="赛事" width="90"><template #default="{ record }">{{ record.raceId ? '#' + record.raceId : '-' }}</template></TableColumn>
          <TableColumn title="字段" width="120"><template #default="{ record }">{{ record.fieldName ? aiRaceFieldLabel(record.fieldName) : '-' }}</template></TableColumn>
          <TableColumn title="变更" width="260"><template #default="{ record }"><span v-if="record.oldValue || record.newValue" class="log-change">{{ record.oldValue || '（空）' }} → {{ record.newValue || '（空）' }}</span><span v-else class="muted">-</span></template></TableColumn>
          <TableColumn title="说明"><template #default="{ record }"><span class="log-detail">{{ record.detail || '-' }}</span></template></TableColumn>
          <TableColumn title="来源" width="110"><template #default="{ record }"><a v-if="record.sourceUrl" :href="record.sourceUrl" target="_blank" rel="noopener noreferrer">查看 ↗</a><span v-else class="muted">-</span></template></TableColumn>
        </Table>
      </section>

      <!-- 输入区 -->
      <div v-if="activeTab !== 'complete'" class="composer panel">
        <Input.TextArea v-if="activeTab === 'search'" v-model:value="prompt" :rows="2" :disabled="searching" class="composer-input"
          placeholder="请输入您的问题，例如：查询 2027 年北京马拉松的赛事信息…"
          @keydown.enter.exact.prevent="runSearch" />
        <Input.TextArea v-else v-model:value="chatInput" :rows="2" :disabled="chatting" class="composer-input"
          placeholder="请输入指令，Enter 发送，Shift+Enter 换行" @keydown.enter.exact.prevent="sendChat" />
        <Button type="primary" size="large" class="send-button"
          :loading="activeTab === 'search' ? searching : chatting"
          :disabled="!configured || !(activeTab === 'search' ? prompt.trim() : chatInput.trim())"
          @click="activeTab === 'search' ? runSearch() : sendChat()">
          <StudioIcon name="arrow" />{{ activeTab === 'search' ? '检索' : '发送' }}
        </Button>
      </div>
      <p v-if="activeTab !== 'complete'" class="composer-hint">支持自然语言提问，如：「统计近三年上海马拉松的参赛人数趋势」「找出没有举办日期的赛事」</p>
    </main>

    <!-- 右：任务详情（有任务时展开） -->
    <aside v-if="hasTask" class="task-panel panel">
      <div class="task-head"><h2>任务详情</h2><span class="tag" :class="busy ? 'warn' : 'success'">{{ busy ? '进行中' : '已完成' }}</span></div>
      <div class="task-stats">
        <div><StudioIcon name="trophy" /><strong>{{ taskStats.found }}</strong><small>已发现赛事</small></div>
        <div><StudioIcon name="file" /><strong>{{ taskStats.official }}</strong><small>官方来源</small></div>
        <div><StudioIcon name="clock" /><strong>{{ taskStats.pending }}</strong><small>待核验</small></div>
        <div><StudioIcon name="check" /><strong>{{ taskStats.completeness }}%</strong><small>数据完整度</small></div>
      </div>
      <h3>数据来源</h3>
      <ul v-if="taskSources.length" class="source-list">
        <li v-for="s in taskSources.slice(0, 10)" :key="s.url">
          <span class="tag" :class="s.official ? 'success' : 'neutral'">{{ s.official ? '官方' : '非官方' }}</span>
          <a :href="s.url" target="_blank" rel="noopener noreferrer">{{ s.title || s.url }}</a>
        </li>
      </ul>
      <p v-else class="muted small">{{ busy ? '正在检索来源…' : '本次任务暂无来源链接' }}</p>
      <h3>数据提取预览</h3>
      <div v-if="previewRows.length" class="preview-list">
        <div v-for="row in previewRows" :key="row.label" class="preview-row">
          <span>{{ row.label }}</span><strong>{{ row.value }}</strong>
          <em :class="row.state">{{ previewStateLabel[row.state] }}</em>
        </div>
      </div>
      <p v-else class="muted small">{{ busy ? '提取完成后在此预览' : '暂无提取数据' }}</p>
      <RouterLink to="/admin/races" class="task-detail-link">查看赛事管理 →</RouterLink>
    </aside>
  </div>
</template>

<style scoped>
.ai-workspace{display:grid;grid-template-columns:220px minmax(0,1fr);gap:18px;align-items:start}
.ai-workspace.has-task{grid-template-columns:220px minmax(0,1fr) 320px}
.session-panel{padding:16px 12px;position:sticky;top:16px}
.new-session{height:42px;border-radius:10px;font-weight:600;background:#178a4c;border-color:#178a4c;color:#fff}.new-session:hover{background:#146c3d!important;border-color:#146c3d!important;color:#fff!important}
.session-nav{display:flex;flex-direction:column;gap:4px;margin:16px 0;padding-bottom:14px;border-bottom:1px solid var(--border)}
.session-nav button{display:flex;align-items:center;gap:10px;background:none;border:none;cursor:pointer;text-align:left;padding:9px 10px;border-radius:8px;color:var(--text);font-size:14px}
.session-nav button svg{width:17px;height:17px;color:var(--muted)}
.session-nav button:hover,.session-nav button.on{background:var(--green-soft);color:var(--green)}
.session-nav button.on svg{color:var(--green)}
.session-title{font-size:12px;color:var(--muted);padding:2px 10px 8px}
.session-list{display:flex;flex-direction:column;gap:2px;max-height:46vh;overflow:auto}
.session-item{display:flex;align-items:center;border-radius:8px}
.session-item.on{background:var(--green-soft)}
.session-open{flex:1;display:flex;align-items:center;gap:8px;background:none;border:none;cursor:pointer;text-align:left;padding:8px 10px;color:var(--text);font-size:13px;overflow:hidden;white-space:nowrap;text-overflow:ellipsis}
.session-open .dot{width:7px;height:7px;border-radius:50%;background:var(--border);flex-shrink:0}
.session-item.on .dot{background:var(--green)}
.session-remove{background:none;border:none;cursor:pointer;color:var(--muted);padding:4px 8px}
.session-empty{font-size:12px;padding:4px 10px}
.chat-main{min-width:0}
.ai-heading{display:flex;justify-content:space-between;align-items:center;gap:16px;margin-bottom:16px}
.ai-heading h1{margin:0;font-size:26px}
.ai-heading h1 span{color:var(--green)}
.ai-heading p{font-size:13px;margin-top:2px}
.quick-grid{display:grid;grid-template-columns:repeat(4,minmax(0,1fr));gap:14px;margin-bottom:18px}
.quick-card{display:flex;flex-direction:column;align-items:flex-start;gap:5px;text-align:left;background:var(--surface);border:1px solid var(--border);border-radius:12px;padding:16px;cursor:pointer;box-shadow:var(--shadow)}
.quick-card svg{width:22px;height:22px;color:var(--green)}
.quick-card strong{font-size:15px;color:var(--text)}
.quick-card small{font-size:12px;color:var(--muted);line-height:1.5}
.quick-card:hover,.quick-card.on{border-color:var(--green);background:var(--green-soft)}
.section{padding:20px 22px;margin-bottom:18px}
.steps{list-style:none;margin:14px 0 0;padding:0;display:flex;flex-direction:column;gap:10px;font-size:14px}
.steps li{display:flex;align-items:center;gap:10px;color:var(--muted)}
.steps li.done{color:var(--text)}
.steps li.active{color:var(--green);font-weight:600}
.step-dot{width:20px;height:20px;border-radius:50%;border:2px solid var(--border);display:grid;place-items:center;flex-shrink:0}
.step-dot svg{width:12px;height:12px}
.steps li.done .step-dot{background:var(--green);border-color:var(--green);color:#fff}
.steps li.active .step-dot{border-color:var(--green);box-shadow:inset 0 0 0 3px var(--surface);background:var(--green)}
.examples{display:flex;gap:8px;flex-wrap:wrap;align-items:center;margin-bottom:14px;font-size:13px;color:var(--muted)}
.examples button{background:var(--green-soft);color:var(--green);border:none;border-radius:99px;padding:4px 12px;cursor:pointer;font-size:13px}
.examples button:disabled{opacity:.55;cursor:wait}
.counts{display:flex;gap:28px;flex-wrap:wrap;font-size:14px;color:var(--muted)}
.counts strong{color:var(--text);font-size:18px;margin-left:4px}
.result-message{margin-top:12px;font-size:13px}
.race-card-head{display:flex;gap:14px;align-items:flex-start}
.race-card-head h2{font-size:17px;margin:0 0 4px}
.race-card-head p{font-size:13px}
.race-card-head>.tag{margin-left:auto;flex-shrink:0}
.card-alert{margin-top:14px}
.field-grid{display:grid;grid-template-columns:repeat(auto-fill,minmax(230px,1fr));gap:14px 22px;margin-top:16px}
.field-item{display:flex;flex-direction:column;gap:2px;min-width:0}
.field-item small{color:var(--muted);font-size:12px}
.field-value{font-size:14px;overflow-wrap:anywhere}
.field-source{display:flex;gap:10px;font-size:12px;color:var(--muted)}
.card-actions{display:flex;gap:10px;justify-content:flex-end;align-items:center;margin-top:18px;flex-wrap:wrap}
.empty{color:var(--muted);font-size:13px;text-align:center;padding:22px 10px}
.complete-row{display:flex;gap:12px;flex-wrap:wrap;align-items:center}
.race-select{flex:1;min-width:280px}
.chat-head{display:flex;justify-content:space-between;align-items:center;gap:12px;margin-bottom:14px}
.chat-entry{margin-bottom:16px}
.chat-bubble{max-width:82%;padding:12px 16px;border-radius:14px;background:var(--soft);border:1px solid var(--border)}
.chat-entry.user{display:flex;flex-direction:column;align-items:flex-end}
.chat-entry.user .chat-bubble{background:var(--green-soft);border-color:transparent}
.chat-bubble small{display:block;color:var(--muted);font-size:12px;margin-bottom:4px}
.chat-bubble p{white-space:pre-wrap;overflow-wrap:anywhere;color:var(--text);font-size:14px}
.assistant-bubble{max-width:100%}
.chat-proposal{margin-top:12px;padding:16px;border:1px solid var(--border);border-radius:12px}
.chat-race{display:flex;justify-content:space-between;align-items:center;gap:12px;margin-top:10px;padding:12px 16px;border:1px solid var(--border);border-radius:12px;flex-wrap:wrap}
.chat-race-meta{color:var(--muted);font-size:13px;margin:0 10px}
.composer{display:flex;gap:12px;align-items:flex-end;padding:14px;border-radius:16px}
.composer-input{flex:1}
.composer :deep(textarea){border:none;box-shadow:none!important;resize:none;font-size:14px}
.send-button{display:inline-flex;align-items:center;gap:7px;border-radius:10px;background:#178a4c;border-color:#178a4c;color:#fff}.send-button:hover{background:#146c3d!important;border-color:#146c3d!important;color:#fff!important}
.send-button svg{width:16px;height:16px}
.composer-hint{font-size:12px;margin-top:10px}
.task-panel{padding:18px;position:sticky;top:16px}
.task-head{display:flex;justify-content:space-between;align-items:center}
.task-head h2{font-size:17px;margin:0}
.task-panel h3{font-size:14px;margin:20px 0 10px}
.task-stats{display:grid;grid-template-columns:1fr 1fr;gap:12px;margin-top:16px}
.task-stats>div{border:1px solid var(--border);border-radius:12px;padding:14px;background:var(--soft);display:flex;flex-direction:column;gap:2px}
.task-stats svg{width:20px;height:20px;color:var(--green)}
.task-stats strong{font-size:22px;line-height:1.2}
.task-stats small{color:var(--muted);font-size:12px}
.source-list{list-style:none;margin:0;padding:0;display:flex;flex-direction:column;gap:8px;font-size:13px}
.source-list li{display:flex;gap:8px;align-items:center;min-width:0}
.source-list a{overflow:hidden;text-overflow:ellipsis;white-space:nowrap}
.preview-list{display:flex;flex-direction:column;gap:10px;font-size:13px}
.preview-row{display:grid;grid-template-columns:76px minmax(0,1fr) auto;gap:10px;align-items:center}
.preview-row span{color:var(--muted)}
.preview-row strong{font-weight:550;overflow:hidden;text-overflow:ellipsis;white-space:nowrap}
.preview-row em{font-style:normal;font-size:12px;padding:2px 8px;border-radius:99px}
.preview-row em.confirmed{background:var(--green-soft);color:var(--green)}
.preview-row em.pending{background:#fff4e0;color:#b45309}
.preview-row em.missing{background:var(--soft);color:var(--muted)}
.preview-row em.conflict{background:#fdecec;color:#b91c1c}
:root[data-theme=dark] .preview-row em.pending{background:#3a2c14;color:#fbbf24}
:root[data-theme=dark] .preview-row em.conflict{background:#3a1a1a;color:#f87171}
.task-detail-link{display:block;text-align:center;margin-top:20px;padding:10px;border:1px solid var(--green);border-radius:10px;color:var(--green);font-weight:600}
.task-detail-link:hover{text-decoration:none;background:var(--green-soft)}
.log-change,.log-detail{overflow-wrap:anywhere;font-size:13px}
.muted{color:var(--muted)}.small{font-size:12px}
@media(max-width:1280px){.ai-workspace.has-task{grid-template-columns:200px minmax(0,1fr) 280px}.quick-grid{grid-template-columns:repeat(2,minmax(0,1fr))}}
@media(max-width:980px){.ai-workspace,.ai-workspace.has-task{grid-template-columns:minmax(0,1fr)}.session-panel,.task-panel{position:static}.session-list{max-height:180px}}
@media(max-width:640px){.quick-grid{grid-template-columns:minmax(0,1fr)}.chat-bubble{max-width:100%}.section{padding:16px}.composer{flex-direction:column;align-items:stretch}}
</style>
