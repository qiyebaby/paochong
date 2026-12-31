<script setup lang="ts">
import { computed, nextTick, onBeforeUnmount, onMounted, ref, watch } from 'vue';
import { useRouter } from 'vue-router';
const router = useRouter();
import { Alert, Button, Input, Select, Spin, Table, TableColumn, message as toast } from 'ant-design-vue';
import { errorMessage } from '../../api/client';
import { raceApi, type Race } from '../../api/race';
import {
  AI_RACE_FIELDS, agentStream, aiRaceApi, aiRaceFieldLabel, formatConfidence, isAiImageField, isImageValue, isTrustedRow, proposalTokenOf,
  type AiAgentEvent, type AiBatchResult, type AiChatMessage, type AiCompleteResult, type AiModelSettings,
  type AiProposalRow, type AiRaceLog, type AiSearchRace, type AiSearchResult,
} from '../../api/aiRace';
import AiRaceProposalTable from './AiRaceProposalTable.vue';
import AiBatchChecklist from './AiBatchChecklist.vue';
import StudioIcon from '../../components/StudioIcon.vue';

type AiTab = 'search' | 'complete' | 'batch' | 'chat';
const activeTab = ref<AiTab>('chat'); // 聊天优先：默认普通对话，不预设检索任务
const chatScrollEl = ref<HTMLElement>();
const showLogs = ref(false);
const tabScrollTop: Record<AiTab, number> = { search: 0, complete: 0, batch: 0, chat: 0 };
function switchTab(tab: AiTab) {
  if (chatScrollEl.value) tabScrollTop[activeTab.value] = chatScrollEl.value.scrollTop;
  showLogs.value = false;
  activeTab.value = tab;
  void nextTick(() => { if (chatScrollEl.value) chatScrollEl.value.scrollTop = tabScrollTop[tab]; });
}

// ---- 模型配置状态：未配置明确引导去系统配置；读取失败不冒充未配置 ----
const model = ref<AiModelSettings>();
const modelError = ref('');
const modelLoading = ref(false);
const configured = computed(() => model.value?.configured === true);
async function loadModel() {
  if (modelLoading.value) return;
  modelLoading.value = true; modelError.value = '';
  try { model.value = await aiRaceApi.modelSettings();
    if (!selectedModel.value) {
      let stored = '';
      try { stored = localStorage.getItem(SELECTED_MODEL_KEY) || ''; } catch { /* 忽略 */ }
      selectedModel.value = stored || model.value.model || '';
    } }
  catch (e) { modelError.value = errorMessage(e); }
  finally { modelLoading.value = false; }
}

// ---- 模型切换：默认取系统配置，聊天窗口可切换并记住（localStorage） ----
const SELECTED_MODEL_KEY = 'paochong-ai-selected-model';
const selectedModel = ref('');
const pulledModels = ref<string[]>([]);
const modelsPulling = ref(false);
const modelOptions = computed(() => {
  const ids = [...pulledModels.value];
  for (const id of [model.value?.model, selectedModel.value])
    if (id && !ids.includes(id)) ids.unshift(id);
  return ids.map(id => ({ value: id, label: id + (id === model.value?.model ? '（默认）' : '') }));
});
function chooseModel(id: string) {
  selectedModel.value = id || '';
  try { localStorage.setItem(SELECTED_MODEL_KEY, selectedModel.value); } catch { /* 忽略 */ }
}
async function pullModels(force = false) {
  if (modelsPulling.value || (!force && pulledModels.value.length)) return;
  modelsPulling.value = true;
  try {
    const result = await aiRaceApi.modelList();
    pulledModels.value = result.models;
    if (force) toast.success('已拉取 ' + result.models.length + ' 个模型');
  } catch (e) { toast.error(errorMessage(e), 6); }
  finally { modelsPulling.value = false; }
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
const batchElapsed = useElapsed();
const chatElapsed = useElapsed();
// 四个入口各自独立的进度与取消控制器：互不覆盖、互不串扰，切走再回来保留各自进度。
const searchProgress = ref('');
const completeProgress = ref('');
const batchProgress = ref('');
let searchAbort: AbortController | undefined;
let completeAbort: AbortController | undefined;
let batchAbort: AbortController | undefined;
function cancelSearch() { searchAbort?.abort(); }
function cancelComplete() { completeAbort?.abort(); }
function cancelBatch() { batchAbort?.abort(); }

// ================= 智能检索 =================
const prompt = ref('');
const searching = ref(false);
const searchResult = ref<AiSearchResult>();
const searchError = ref('');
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
  searching.value = true; searchResult.value = undefined; searchCards.value = []; searchError.value = '';
  searchElapsed.start();
  try {
    searchAbort = new AbortController(); searchProgress.value = '正在联网检索赛事信息…';
    const result = await aiRaceApi.searchStream(text, selectedModel.value || undefined, t => { searchProgress.value = t; }, searchAbort.signal);
    searchResult.value = result;
    searchCards.value = result.races.map(race => ({ race, creating: false, createdId: null, duplicate: false }));
    if (!result.races.length) toast.warning(result.message || '未识别到赛事，可换个说法再试', 6);
  } catch (e) { if ((e as Error)?.name !== 'AbortError') { searchError.value = errorMessage(e); toast.error(searchError.value, 6); } else toast.info('已取消检索'); void scrollChatToBottom('search'); }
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
    toast.success(result.message || (result.updated
      ? `已自动替换更新（#${result.raceId}）`
      : `已入库：${String(card.race.fields.name ?? '赛事')}（#${result.raceId}）`));
    void loadLogs(); void loadRaces();
  } catch (e) { toast.error(errorMessage(e), 6); }
  finally { card.creating = false; }
}
function goComplete(raceId: number) {
  switchTab('complete');
  selectedRaceIds.value = [raceId];
}

// ================= 数据补全（可多选批量，每场独立确认卡） =================
const races = ref<Race[]>([]);
const racesLoading = ref(false);
const selectedRaceIds = ref<number[]>([]);
const completing = ref(false);
const completeError = ref('');
const completeMessage = ref('');
const completeFailures = ref<string[]>([]);
interface ProposalCard {
  token: string; raceId: number; raceName: string; message?: string;
  rows: AiProposalRow[]; selected: string[]; applying: boolean; applied: boolean;
}
const proposalCards = ref<ProposalCard[]>([]);
const raceOptions = computed(() => races.value.map(r => ({
  value: r.id,
  label: `${r.name}${r.raceDate ? ' · ' + r.raceDate : ''}${r.city ? ' · ' + r.city : ''}`,
})));
function toProposalCard(result: AiCompleteResult | import('../../api/aiRace').AiAgentProposal): ProposalCard {
  const rows = result.rows ?? [];
  return {
    token: proposalTokenOf(result), raceId: result.raceId,
    raceName: result.raceName || ('赛事 #' + result.raceId),
    message: result.message || undefined, rows,
    selected: rows.filter(isTrustedRow).map(r => r.field),
    applying: false, applied: false,
  };
}
async function loadRaces() {
  if (racesLoading.value) return;
  racesLoading.value = true;
  try { races.value = await raceApi.adminList(); }
  catch (e) { toast.error(errorMessage(e)); }
  finally { racesLoading.value = false; }
}
async function runComplete() {
  if (!selectedRaceIds.value.length || completing.value) return;
  if (selectedRaceIds.value.length > 20) { toast.warning('一次最多批量补全 20 场，请分批进行'); return; }
  completing.value = true; proposalCards.value = []; completeError.value = '';
  completeMessage.value = ''; completeFailures.value = [];
  completeElapsed.start();
  try {
    completeAbort = new AbortController(); completeProgress.value = '正在联网核验并逐场生成补全方案…';
    const result = await aiRaceApi.completeBatchStream([...selectedRaceIds.value], selectedModel.value || undefined, t => { completeProgress.value = t; }, completeAbort.signal);
    proposalCards.value = result.proposals.map(toProposalCard);
    completeMessage.value = result.message;
    completeFailures.value = result.failures ?? [];
    if (!result.proposals.length) toast.warning(result.message || '没有生成补全方案', 6);
  } catch (e) { if ((e as Error)?.name !== 'AbortError') { completeError.value = errorMessage(e); toast.error(completeError.value, 6); } else toast.info('已取消补全'); }
  finally { completing.value = false; completeElapsed.stop(); }
}
async function applyProposal(token: string, fields: string[]): Promise<boolean> {
  const result = await aiRaceApi.apply(token, fields);
  if (result.alreadyApplied) toast.warning('该提案已应用过，未重复写入');
  else toast.success(`已应用 ${result.appliedFields.length} 个字段：${result.appliedFields.map(aiRaceFieldLabel).join('、')}`, 6);
  void loadLogs(); void loadRaces();
  return true;
}
/** 应用单张确认卡：token 缺失明确提示且不发空请求（修复「缺少方案标识」）。 */
async function applyCard(card: ProposalCard) {
  if (card.applying || card.applied || !card.selected.length) return;
  if (!card.token) {
    toast.error(`「${card.raceName}」确认卡缺少方案标识（token），无法应用，请重新生成补全方案`, 6);
    return;
  }
  card.applying = true;
  try {
    await applyProposal(card.token, [...card.selected]);
    card.applied = true; card.selected = [];
  } catch (e) { toast.error(errorMessage(e), 6); }
  finally { card.applying = false; }
}
const applyingAll = ref(false);
async function applyAllCards() {
  if (applyingAll.value) return;
  applyingAll.value = true;
  try {
    for (const card of proposalCards.value)
      if (!card.applied && card.selected.length) await applyCard(card);
  } finally { applyingAll.value = false; }
}

// ================= 批量更新（按月/省份清单卡） =================
const batchYear = ref<number>(new Date().getFullYear());
const batchMonth = ref<number>();
const batchProvince = ref<string>();
const batchPrompt = ref('');
const batchSearching = ref(false);
const batchError = ref('');
const batchOutcome = ref<AiBatchResult>();
const yearOptions = computed(() => {
  const y = new Date().getFullYear();
  return [y - 1, y, y + 1, y + 2].map(v => ({ value: v, label: v + ' 年' }));
});
const monthOptions = Array.from({ length: 12 }, (_, i) => ({ value: i + 1, label: (i + 1) + ' 月' }));
const provinceOptions = ['北京', '天津', '上海', '重庆', '河北', '山西', '辽宁', '吉林', '黑龙江',
  '江苏', '浙江', '安徽', '福建', '江西', '山东', '河南', '湖北', '湖南', '广东', '海南', '四川',
  '贵州', '云南', '陕西', '甘肃', '青海', '内蒙古', '广西', '西藏', '宁夏', '新疆', '香港', '澳门', '台湾']
  .map(v => ({ value: v, label: v }));
async function runBatchSearch() {
  if (batchSearching.value) return;
  batchSearching.value = true; batchError.value = ''; batchOutcome.value = undefined;
  batchElapsed.start();
  try {
    batchAbort = new AbortController(); batchProgress.value = '正在批量检索并与库中比对分类…';
    batchOutcome.value = await aiRaceApi.batchSearchStream({
      prompt: batchPrompt.value.trim() || undefined,
      year: batchYear.value, month: batchMonth.value, province: batchProvince.value,
      model: selectedModel.value || undefined,
    }, t => { batchProgress.value = t; }, batchAbort.signal);
    if (!batchOutcome.value.items.length) toast.warning(batchOutcome.value.message, 6);
  } catch (e) { if ((e as Error)?.name !== 'AbortError') { batchError.value = errorMessage(e); toast.error(batchError.value, 6); } else toast.info('已取消批量检索'); }
  finally { batchSearching.value = false; batchElapsed.stop(); }
}
function onBatchExecuted() { void loadLogs(); void loadRaces(); }

// ================= AI 对话（Agent SSE 流式：过程行实时追加、回复逐段渲染） =================
interface ProcessLine {
  id: string; kind: 'step' | 'tool' | 'tool_result' | 'retry' | 'retry_recovered'; text: string; detail?: string; done?: boolean;
}
interface ChatEntry {
  id: string;
  role: 'user' | 'assistant'; content: string;
  proposals: ProposalCard[]; batch?: AiBatchResult; error?: boolean;
  cards?: SearchCard[];
  process?: ProcessLine[]; streaming?: boolean;
  errorText?: string; searchMessage?: string;
}
const chatEntries = ref<ChatEntry[]>([]);
let entrySeq = 0;
function entryId() { return Date.now().toString(36) + '-' + (++entrySeq).toString(36); }
async function scrollChatToBottom(tab: AiTab = 'chat') {
  if (activeTab.value !== tab) return; // 后台入口的事件不滚动当前入口
  await nextTick();
  if (activeTab.value !== tab) return;
  const el = chatScrollEl.value;
  if (el) el.scrollTop = el.scrollHeight;
}
const chatInput = ref('');
const chatting = ref(false);
// 当前聊天是否为明确任务（检索/补全/查询）：普通对话不显示任务步骤
const chatTaskActive = ref(false);
function isTaskIntent(text: string): boolean {
  const t = text.trim().toLowerCase();
  if (/^(hi|hello|hey|你好|您好|哈喽|在吗|早上好|下午好|晚上好|谢谢|好的|嗯|ok)[\s!！。,.，~～?？]*$/.test(t)) return false;
  return /(补全|补上|完善|批量|检索|查找|搜一下|搜索|查一下|找一下|有哪些|统计|多少场|重复|异常|完整性|缺失|没有.*日期|报名时间|官网)/.test(t)
    || (/(马拉松|半马|全马|赛事)/.test(t) && /(20\d\d|广东|上海|北京|江苏|浙江|福建|山东|四川|湖北|湖南|河南|河北|安徽|江西|陕西|重庆|天津)/.test(t));
}
let chatAbort: AbortController | undefined;
let chatRunSeq = 0; // 新建/切换会话时递增，旧流的事件与收尾不再写入新会话
// 闲置断开：5 分钟无消息/无事件自动断开链接不占用中转，发消息自动重连；关窗口/离开页面立即取消。
const IDLE_MS = 5 * 60 * 1000;
const linkConnected = ref(true);
let idleTimer: ReturnType<typeof setTimeout> | undefined;
let idleAborted = false;
function armIdleTimer() {
  if (idleTimer) clearTimeout(idleTimer);
  idleTimer = setTimeout(() => {
    linkConnected.value = false;
    if (chatting.value) {
      idleAborted = true;
      chatAbort?.abort();
    }
    toast.warning('已闲置 5 分钟，AI 链接已断开；发送消息将自动重连');
  }, IDLE_MS);
}
function noteChatActivity() { linkConnected.value = true; armIdleTimer(); }
function disconnectChat() {
  if (idleTimer) clearTimeout(idleTimer);
  chatAbort?.abort();
}
onMounted(() => {
  armIdleTimer();
  window.addEventListener('pagehide', disconnectChat);
  window.addEventListener('beforeunload', disconnectChat);
});
onBeforeUnmount(() => {
  disconnectChat();
  window.removeEventListener('pagehide', disconnectChat);
  window.removeEventListener('beforeunload', disconnectChat);
});
async function sendChat() {
  const text = chatInput.value.trim();
  if (!text || chatting.value) return;
  chatInput.value = '';
  if (!linkConnected.value) toast.success('AI 链接已重新连接');
  idleAborted = false;
  noteChatActivity();
  chatTaskActive.value = isTaskIntent(text);
  chatEntries.value = [...chatEntries.value, { id: entryId(), role: 'user', content: text, proposals: [] }];
  // 对话记忆在后端：只发本轮新消息 + 会话 ID，后端拼完整历史上下文（超长摘要+近期）。
  const history: AiChatMessage[] = [{ role: 'user', content: text }];
  // 先放一条流式占位回复：过程行与正文都实时追加到它上面，长等待也看得见进度。
  chatEntries.value = [...chatEntries.value,
    { id: entryId(), role: 'assistant', content: '', proposals: [], process: [], streaming: true }];
  const entry = chatEntries.value[chatEntries.value.length - 1];
  void scrollChatToBottom();
  chatting.value = true; chatElapsed.start();
  const runSeq = ++chatRunSeq;
  chatAbort = new AbortController();
  // SSE 结束/错误后过程行收尾：思考状态清理、每行标记完成，不再停在「AI 正在思考…」。
  const finishProcess = (failed: boolean) => {
    entry.streaming = false;
    entry.process = (entry.process ?? []).map(line => ({
      ...line, done: true,
      text: line.text.replace(/AI 正在思考…$/, failed ? 'AI 处理结束（失败）' : 'AI 思考完成')
        .replace(/重试中…（约 [\d.]+ 秒后重试）$/, failed ? '重试后仍失败' : '重试后已恢复')
        .replace(/AI 根据工具结果继续处理（第 (\d+) 轮）…$/,
          failed ? 'AI 处理结束（失败）' : 'AI 已根据工具结果处理（第 $1 轮）'),
    }));
  };
  const onEvent = (event: AiAgentEvent) => {
    if (runSeq !== chatRunSeq) return; // 已新建/切换会话，旧流事件不串入新会话
    if (event.type === 'heartbeat') return; // 心跳只探活，不算聊天活动、不重置闲置计时
    noteChatActivity();
    if (event.type === 'conversation' && event.conversationId) {
      activeSessionId.value = event.conversationId;
      return;
    }
    if (event.type === 'step' || event.type === 'tool' || event.type === 'tool_result' || event.type === 'retry' || event.type === 'retry_recovered') {
      const label = event.type === 'step' || event.type === 'retry' || event.type === 'retry_recovered'
        ? (event.text || event.summary || '')
        : [event.tool, event.summary || event.text].filter(Boolean).join(' — ');
      if (label) entry.process = [...(entry.process ?? []),
        { id: entryId(), kind: event.type, text: label, detail: event.detail || undefined }];
      if (event.type !== 'step' && event.type !== 'retry' && event.type !== 'retry_recovered' && !chatTaskActive.value) { chatTaskActive.value = true; }
    } else if (event.type === 'done') {
      finishProcess(!!entry.errorText);
    } else if (event.type === 'text') {
      entry.content += event.text ?? '';
    } else if (event.type === 'proposal' && event.proposal) {
      // 每场一张独立确认卡追加，不覆盖先前方案（修复多 proposal 互相覆盖 token/rows）。
      chatTaskActive.value = true;
      const card = toProposalCard(event.proposal);
      if (!entry.proposals.some(c => (c.token && c.token === card.token) || (card.raceId && c.raceId === card.raceId)))
        entry.proposals = [...entry.proposals, card];
    } else if (event.type === 'batch' && event.batch) {
      chatTaskActive.value = true;
      entry.batch = entry.batch
        ? { ...event.batch, items: [...entry.batch.items, ...event.batch.items] }
        : event.batch;
    } else if (event.type === 'search' && event.search) {
      chatTaskActive.value = true;
      entry.cards = [...(entry.cards ?? []),
        ...event.search.races.map(race => ({ race, creating: false, createdId: null, duplicate: false }))];
      entry.searchMessage = event.search.message || undefined;
    } else if (event.type === 'error') {
      // 错误原文留在对话里红色显示，不只 toast；已流出的正文/过程行保留。
      entry.errorText = event.text || event.summary || event.detail || '请求失败';
      finishProcess(true);
      toast.error(entry.errorText, 6);
    }
    void scrollChatToBottom();
  };
  try {
    await agentStream(history, selectedModel.value || undefined, onEvent, chatAbort.signal, activeSessionId.value || undefined);
    if (!entry.content && !entry.errorText && !entry.cards?.length && !entry.proposals.length && !entry.batch)
      entry.content = '（无回复内容）';
  } catch (e) {
    if ((e as Error)?.name === 'AbortError' && idleAborted && !entry.errorText) {
      entry.errorText = '已闲置 5 分钟自动断开链接，中转请求已取消。发送消息将自动重连，对话记忆保留。';
    } else if ((e as Error)?.name !== 'AbortError' && !entry.errorText) {
      entry.errorText = errorMessage(e);
      toast.error(entry.errorText, 6);
    }
  }
  finally {
    finishProcess(!!entry.errorText);
    if (runSeq === chatRunSeq) {
      chatting.value = false; chatTaskActive.value = false; chatElapsed.stop();
      void scrollChatToBottom();
    }
    void loadSessions(false);
  }
}
async function applyChatProposal(card: ProposalCard) { await applyCard(card); }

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


// ================= 会话列表（后端持久化：刷新/隔天回来恢复同一对话） =================
interface AiSession { id: string; title: string; updatedAt: string; messageCount: number }
const sessions = ref<AiSession[]>([]);
const activeSessionId = ref('');
async function loadSessions(openLatest: boolean) {
  try {
    sessions.value = await aiRaceApi.conversations(30);
    if (openLatest && sessions.value.length && !chatEntries.value.length)
      await openSession(sessions.value[0]);
  } catch { /* 会话列表加载失败不阻断聊天，新对话仍可发送 */ }
}
function entriesFromStored(messages: import('../../api/aiRace').AiStoredMessage[]): ChatEntry[] {
  const out: ChatEntry[] = [];
  let current: ChatEntry | undefined;
  const ensureAssistant = () => {
    if (!current) {
      current = { id: entryId(), role: 'assistant', content: '', proposals: [], process: [], streaming: false };
      out.push(current);
    }
    return current;
  };
  for (const m of messages) {
    if (m.role === 'user' && m.kind === 'text') {
      out.push({ id: 'm' + m.id, role: 'user', content: m.content ?? '', proposals: [] });
      current = undefined;
    } else if (m.kind === 'tool' || m.kind === 'tool_result') {
      const entry = ensureAssistant();
      entry.process = [...(entry.process ?? []), {
        id: 'm' + m.id, kind: m.kind, done: true,
        text: m.kind === 'tool' ? (m.content || ('调用工具 ' + (m.toolName ?? '')))
          : (m.content || '工具执行完成'),
        detail: m.detail || undefined,
      }];
    } else if (m.kind === 'proposal' || m.kind === 'search' || m.kind === 'batch') {
      const entry = ensureAssistant();
      try {
        const payload = JSON.parse(m.detail || '{}');
        if (m.kind === 'proposal') {
          // 恢复时每条 proposal 消息一张独立卡，不互相覆盖。
          const card = toProposalCard({ ...payload, message: payload.message || m.content || '' });
          if (!entry.proposals.some(c => (c.token && c.token === card.token) || (card.raceId && c.raceId === card.raceId)))
            entry.proposals = [...entry.proposals, card];
        } else if (m.kind === 'batch') {
          entry.batch = entry.batch
            ? { ...payload, items: [...entry.batch.items, ...(payload.items ?? [])] }
            : payload;
        } else {
          entry.cards = [...(entry.cards ?? []), ...(payload.races ?? []).map((race: AiSearchRace) =>
            ({ race, creating: false, createdId: null, duplicate: false }))];
          entry.searchMessage = payload.message || m.content || undefined;
        }
      } catch { entry.content += m.content ?? ''; }
    } else if (m.kind === 'error') {
      ensureAssistant().errorText = m.content ?? '请求失败';
      current = undefined;
    } else if (m.role === 'assistant' && m.content) {
      ensureAssistant().content += m.content;
      current = undefined;
    }
  }
  return out;
}
function newSession() {
  // 只开新聊天：不清除检索/补全/批量各自正在进行或已完成的内容。
  chatRunSeq++; chatAbort?.abort();
  chatting.value = false; chatTaskActive.value = false; chatElapsed.stop();
  activeSessionId.value = '';
  chatEntries.value = []; chatInput.value = ''; tabScrollTop.chat = 0;
  switchTab('chat');
}
async function openSession(session: AiSession) {
  try {
    const detail = await aiRaceApi.conversation(session.id);
    chatRunSeq++; chatAbort?.abort();
    chatting.value = false; chatTaskActive.value = false; chatElapsed.stop();
    activeSessionId.value = detail.id;
    switchTab('chat');
    chatEntries.value = entriesFromStored(detail.messages);
    void scrollChatToBottom();
  } catch (e) { toast.error(errorMessage(e)); }
}
async function removeSession(id: string) {
  try {
    await aiRaceApi.deleteConversation(id);
    sessions.value = sessions.value.filter(s => s.id !== id);
    if (activeSessionId.value === id) newSession();
  } catch (e) { toast.error(errorMessage(e)); }
}

// ================= 快捷卡片 =================
const quickCards = [
  { key: 'search', icon: 'trophy' as const, title: '智能赛事检索', desc: '搜索全国马拉松赛事，整理官方赛事信息。' },
  { key: 'complete', icon: 'database' as const, title: '赛事数据补全', desc: '可多选批量补全，每场独立确认卡勾选应用。' },
  { key: 'batch', icon: 'list' as const, title: '批量更新清单', desc: '按月/省份检索：新赛事入库、已有补空缺、冲突不合并。' },
  { key: 'analysis', icon: 'chart' as const, title: '数据智能分析', desc: '统计赛事数据，识别异常和重复记录。' },
  { key: 'query', icon: 'zap' as const, title: '数据库智能查询', desc: '使用自然语言查询和分析系统数据。' },
];
function runQuick(key: string) {
  if (key === 'search') { switchTab('search'); if (!prompt.value) prompt.value = '帮我检索 2027 年广东省已经公布的马拉松赛事，并整理完整的赛事信息。'; }
  else if (key === 'complete') switchTab('complete');
  else if (key === 'batch') switchTab('batch');
  else if (key === 'analysis') { switchTab('chat'); chatInput.value = '检查赛事数据完整性，找出可能重复和规模异常的赛事'; }
  else { switchTab('chat'); chatInput.value = '今年有多少场全马赛事？广东省目前有哪些半马赛事？'; }
}

// ================= 任务步骤（聊天流内真实状态） =================
const busy = computed(() => searching.value || completing.value || batchSearching.value || chatting.value);
watch(busy, (v) => { if (v) void scrollChatToBottom(activeTab.value); });
const busySeconds = computed(() => activeTab.value === 'search' ? searchElapsed.seconds.value
  : activeTab.value === 'complete' ? completeElapsed.seconds.value
  : activeTab.value === 'batch' ? batchElapsed.seconds.value : chatElapsed.seconds.value);
const taskBusy = computed(() => searching.value || completing.value || batchSearching.value || (chatting.value && chatTaskActive.value));
const taskSteps = computed(() => {
  // 无后端流式阶段回报时只显示当前真实阶段，不写死五步假进度。
  const label = completing.value ? '正在联网核验并逐场生成补全方案…'
    : batchSearching.value ? '正在按月/省份批量检索并与库中比对分类…'
    : searching.value ? '正在联网检索并交叉核验赛事信息…'
    : '正在处理任务（检索 / 查询 / 分析）…';
  return [{ label, state: 'active' as 'active' | 'done' | 'pending' }];
});

// ---- AI 回应 Markdown 渲染（先转义防注入，再渲染标题/加粗/列表/表格/代码/链接） ----
function escapeHtml(t: string) {
  return t.replace(/&/g, '&amp;').replace(/</g, '&lt;').replace(/>/g, '&gt;').replace(/"/g, '&quot;');
}
function inlineMd(t: string) {
  return t
    .replace(/`([^`]+)`/g, '<code>$1</code>')
    .replace(/\*\*([^*]+)\*\*/g, '<strong>$1</strong>')
    .replace(/\[([^\]]+)\]\((https?:[^)\s]+)\)/g, '<a href="$2" target="_blank" rel="noopener noreferrer">$1</a>');
}
function renderMarkdown(text: string): string {
  const lines = escapeHtml(text ?? '').split('\n');
  const out: string[] = []; let list: string[] = []; let table: string[][] = []; let code: string[] = []; let inCode = false;
  const flushList = () => { if (list.length) { out.push('<ul>' + list.map(i => `<li>${inlineMd(i)}</li>`).join('') + '</ul>'); list = []; } };
  const flushTable = () => {
    if (!table.length) return;
    const [head, ...body] = table;
    out.push('<div class="md-table-wrap"><table><thead><tr>' + head.map(c => `<th>${inlineMd(c)}</th>`).join('') + '</tr></thead><tbody>'
      + body.map(r => '<tr>' + r.map(c => `<td>${inlineMd(c)}</td>`).join('') + '</tr>').join('') + '</tbody></table></div>');
    table = [];
  };
  for (const raw of lines) {
    const line = raw.trimEnd();
    if (line.trim().startsWith('```')) {
      if (inCode) { out.push('<pre><code>' + code.join('\n') + '</code></pre>'); code = []; inCode = false; }
      else { flushList(); flushTable(); inCode = true; }
      continue;
    }
    if (inCode) { code.push(line); continue; }
    if (/^\|.*\|$/.test(line.trim())) {
      if (/^\|[\s:|-]+\|$/.test(line.trim())) continue;
      flushList(); table.push(line.trim().slice(1, -1).split('|').map(c => c.trim())); continue;
    }
    flushTable();
    const h = line.match(/^(#{1,4})\s+(.*)$/);
    if (h) { flushList(); out.push(`<h${h[1].length + 2}>${inlineMd(h[2])}</h${h[1].length + 2}>`); continue; }
    const li = line.match(/^\s*(?:[-*+]|\d+[.、)])\s+(.*)$/);
    if (li) { list.push(li[1]); continue; }
    flushList();
    if (line.trim()) out.push(`<p>${inlineMd(line.trim())}</p>`);
  }
  if (inCode && code.length) out.push('<pre><code>' + code.join('\n') + '</code></pre>');
  flushList(); flushTable();
  return out.join('');
}

onMounted(() => {
  void loadSessions(true); // 恢复最近对话，隔天回来接着聊
  void loadModel(); void loadRaces(); void loadLogs();
});
</script>

<template>
  <div class="ai-workspace">
    <!-- 左：AI 会话列表 -->
    <aside class="session-panel panel">
      <Button type="primary" block class="new-session" @click="newSession">＋ 新建对话</Button>
      <div class="session-nav">
        <button :class="{ on: activeTab === 'search' }" @click="switchTab('search')"><StudioIcon name="trophy" />赛事数据检索</button>
        <button :class="{ on: activeTab === 'complete' }" @click="switchTab('complete')"><StudioIcon name="database" />赛事信息补全</button>
        <button :class="{ on: activeTab === 'batch' }" @click="switchTab('batch')"><StudioIcon name="list" />批量更新</button>
        <button :class="{ on: activeTab === 'chat' }" @click="switchTab('chat')"><StudioIcon name="zap" />AI 对话</button>
        <button :class="{ on: showLogs }" @click="showLogs = !showLogs; if (showLogs) loadLogs()"><StudioIcon name="list" />操作日志</button>
      </div>
      <div class="session-title">最近对话</div>
      <div class="session-list">
        <div v-for="s in sessions" :key="s.id" class="session-item" :class="{ on: s.id === activeSessionId }">
          <button class="session-open" @click="openSession(s)"><span class="dot" />{{ s.title }}</button>
          <button class="session-remove" title="删除会话" @click="removeSession(s.id)">×</button>
        </div>
        <p v-if="!sessions.length" class="session-empty">暂无历史对话，发送第一条指令后会保存在后端。</p>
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
          {{ configured ? '模型已配置' + (selectedModel ? ' · 当前 ' + selectedModel : model.model ? ' · ' + model.model : '') : '模型未配置' }}
        </span>
        <span class="tag" :class="linkConnected ? 'success' : 'neutral'">
          {{ linkConnected ? '链接已连接' : '链接已断开（闲置）· 发消息自动重连' }}
        </span>
      </div>

      <div ref="chatScrollEl" class="chat-scroll">
      <Alert v-if="modelError" type="error" show-icon class="page-alert" :message="'读取 AI 模型配置失败：' + modelError">
        <template #action><Button size="small" :loading="modelLoading" @click="loadModel">重试</Button></template>
      </Alert>
      <Alert v-else-if="model && !configured" type="warning" show-icon class="page-alert"
        message="尚未配置 AI 模型，智能检索、数据补全与 AI 对话暂不可用。请先到系统配置的「AI 模型」页签填写接口地址、Key 与模型名，并用「测试连接」确认连通。">
        <template #action><RouterLink to="/admin/settings?tab=ai-model"><Button size="small" type="primary">去系统配置</Button></RouterLink></template>
      </Alert>

      <div v-if="activeTab === 'chat' && !chatEntries.length" class="quick-grid">
        <button v-for="card in quickCards" :key="card.key" class="quick-card" @click="runQuick(card.key)">
          <span class="quick-icon"><StudioIcon :name="card.icon" /></span><strong>{{ card.title }}</strong><small>{{ card.desc }}</small>
        </button>
      </div>

      <!-- 智能检索结果 -->
      <template v-if="activeTab === 'search'">
        <div class="examples">
          <span>试试：</span>
          <button v-for="ex in promptExamples" :key="ex" type="button" :disabled="searching" @click="prompt = ex">{{ ex }}</button>
        </div>
        <div v-if="searchError && !searching" class="error-card"><strong>检索失败</strong><p>{{ searchError }}</p></div>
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
              <span v-if="card.createdId" class="tag success">{{ card.duplicate ? '已更新替换' : '已入库' }} #{{ card.createdId }}</span>
              <span v-else-if="card.race.existingRaceId" class="tag warn">库中已有 #{{ card.race.existingRaceId }}</span>
              <span v-else class="tag neutral">新赛事</span>
            </div>
            <Alert v-if="card.race.conflicts.length" type="warning" show-icon class="card-alert"
              :message="'来源之间有冲突，入库前请核对：' + card.race.conflicts.join('；')" />
            <div class="field-grid">
              <div v-for="f in visibleFields(card.race)" :key="f.key" class="field-item"
                :class="{ wide: f.key === 'intro' || isAiImageField(f.key) }">
                <small>{{ f.label }}</small>
                <span v-if="isAiImageField(f.key) && isImageValue(f.value)" class="field-image">
                  <img v-if="f.key !== 'routeMapUrl' || card.race.routeMapPreview" :src="(f.key === 'routeMapUrl' ? card.race.routeMapPreview : f.value) || undefined" :alt="f.label" />
                  <a :href="f.value" target="_blank" rel="noopener noreferrer">查看原图 ↗</a>
                </span>
                <span v-else class="field-value">{{ f.value }}</span>
                <span v-if="f.source?.sourceUrl || f.source?.confidence != null" class="field-source">
                  <a v-if="f.source?.sourceUrl" :href="f.source.sourceUrl" target="_blank" rel="noopener noreferrer">来源 ↗</a>
                  <span v-if="f.source?.confidence != null">置信度 {{ formatConfidence(f.source.confidence) }}</span>
                </span>
              </div>
            </div>
            <div class="card-actions">
              <Button v-if="card.createdId" @click="router.push('/races/' + card.createdId)">查看赛事</Button>
              <Button v-if="!card.createdId" type="primary" :loading="card.creating" :disabled="!configured" @click="createFromCard(card)">
                {{ card.race.existingRaceId ? '一键更新替换' : '一键入库' }}
              </Button>
            </div>
          </section>
          <section v-if="!searchCards.length" class="panel section empty">未识别到赛事，换个说法或补充年份、城市再试。</section>
        </template>
      </template>

      <!-- 数据补全（多选批量，每场独立确认卡） -->
      <template v-else-if="activeTab === 'complete'">
        <section class="panel section">
          <div class="complete-row">
            <Select v-model:value="selectedRaceIds" mode="multiple" show-search allow-clear class="race-select"
              placeholder="选择或搜索要补全的赛事，可多选（最多 20 场）"
              :options="raceOptions" :loading="racesLoading" :disabled="completing"
              :max-tag-count="3"
              :filter-option="(input: string, option: any) => String(option?.label ?? '').includes(input)" />
            <Select class="model-switch" :dropdown-match-select-width="false" popup-class-name="model-dropdown" :value="selectedModel || undefined" show-search placeholder="选择模型"
              :options="modelOptions" :loading="modelsPulling" :disabled="completing"
              :filter-option="(input: string, option: any) => String(option?.value ?? '').toLowerCase().includes(input.toLowerCase())"
              @dropdown-visible-change="(open: boolean) => { if (open) pullModels(); }"
              @change="(v: any) => chooseModel(String(v ?? ''))" />
            <Button :loading="modelsPulling" title="重新拉取中转站模型列表" @click="pullModels(true)">拉取模型</Button>
            <Button :loading="racesLoading" @click="loadRaces">刷新赛事列表</Button>
            <Button type="primary" :loading="completing" :disabled="!configured || !selectedRaceIds.length" @click="runComplete">
              AI 补全{{ selectedRaceIds.length > 1 ? '（' + selectedRaceIds.length + ' 场）' : '' }}
            </Button>
          </div>
          <div v-if="completeError && !completing" class="error-card"><strong>补全失败</strong><p>{{ completeError }}</p></div>
          <template v-if="!completing && (proposalCards.length || completeMessage)">
            <p v-if="completeMessage" class="result-message">{{ completeMessage }}</p>
            <div v-if="completeFailures.length" class="error-card"><strong>以下赛事补全失败</strong><p>{{ completeFailures.join('\n') }}</p></div>
            <div v-if="proposalCards.length > 1" class="card-actions">
              <Button type="primary" :loading="applyingAll"
                :disabled="!proposalCards.some(c => !c.applied && c.selected.length)" @click="applyAllCards">
                逐场应用全部已勾选方案
              </Button>
            </div>
            <div v-for="card in proposalCards" :key="card.token || card.raceId" class="confirm-card">
              <div class="confirm-head"><StudioIcon name="pen" /><strong>补全确认 · {{ card.raceName }}</strong><span>原值 → 建议值，勾选后应用</span></div>
              <p v-if="card.message" class="result-message">{{ card.message }}</p>
              <Alert v-if="!card.token" type="error" show-icon class="card-alert"
                message="该确认卡缺少方案标识（token），无法应用，请重新生成补全方案。" />
              <AiRaceProposalTable v-model:selected="card.selected" :rows="card.rows" :disabled="card.applied" />
              <div class="card-actions">
                <span v-if="card.applied" class="tag success">已应用，重新补全可再查一轮</span>
                <Button type="primary" :loading="card.applying" :disabled="card.applied || !card.selected.length" @click="applyCard(card)">
                  确认应用所选 {{ card.selected.length }} 个字段
                </Button>
              </div>
            </div>
          </template>
        </section>
      </template>

      <!-- 批量更新（按月/省份清单卡） -->
      <template v-else-if="activeTab === 'batch'">
        <section class="panel section">
          <div class="complete-row">
            <Select v-model:value="batchYear" class="batch-select" :options="yearOptions" :disabled="batchSearching" />
            <Select v-model:value="batchMonth" allow-clear class="batch-select" placeholder="全部月份"
              :options="monthOptions" :disabled="batchSearching" />
            <Select v-model:value="batchProvince" allow-clear show-search class="batch-select" placeholder="全部省份"
              :options="provinceOptions" :disabled="batchSearching" />
            <Select class="model-switch" :dropdown-match-select-width="false" popup-class-name="model-dropdown" :value="selectedModel || undefined" show-search placeholder="选择模型"
              :options="modelOptions" :loading="modelsPulling" :disabled="batchSearching"
              :filter-option="(input: string, option: any) => String(option?.value ?? '').toLowerCase().includes(input.toLowerCase())"
              @dropdown-visible-change="(open: boolean) => { if (open) pullModels(); }"
              @change="(v: any) => chooseModel(String(v ?? ''))" />
            <Button type="primary" :loading="batchSearching" :disabled="!configured" @click="runBatchSearch">检索批量清单</Button>
          </div>
          <Input v-model:value="batchPrompt" class="batch-prompt" :disabled="batchSearching"
            placeholder="可选：补充检索需求，如「2027年4月江苏马拉松官方报名信息」（留空按上方年月/省份检索）"
            @keydown.enter.exact.prevent="runBatchSearch" />
          <p class="result-message">清单分类：新赛事一键入库、已有只补空缺/官方变更（不覆盖人工填写）、已最新跳过、同年同名日期不同标冲突不自动合并。默认全选可信，冲突与低可信默认不选，执行逐场出结果并写操作日志。</p>
          <div v-if="batchError && !batchSearching" class="error-card"><strong>批量检索失败</strong><p>{{ batchError }}</p></div>
          <AiBatchChecklist v-if="batchOutcome && !batchSearching" :outcome="batchOutcome" @executed="onBatchExecuted" />
        </section>
      </template>

      <!-- AI 对话 -->
      <template v-else>
        <div v-if="!chatEntries.length" class="welcome">
          <div class="avatar ai-avatar big"><StudioIcon name="run" /></div>
          <h2>你好！我是跑虫管理端 AI 赛事助手</h2>
          <p>你想查询赛事、检查数据，还是为某场赛事生成补全方案？请告诉我赛事名称或查询范围。也可以直接和我聊天。</p>
          <div class="welcome-prompts">
            <button @click="chatInput = '帮我查 2027 年 4 月江苏的马拉松'">查 2027 年 4 月江苏的马拉松</button>
            <button @click="chatInput = '把横琴马拉松缺失的报名时间补上'">补上横琴马拉松缺失的报名时间</button>
            <button @click="chatInput = '找出没有举办日期的赛事'">找出没有举办日期的赛事</button>
            <button @click="chatInput = '批量更新 2027 年 4 月江苏的马拉松'">批量更新 2027 年 4 月江苏马拉松</button>
          </div>
        </div>
        <div v-for="entry in chatEntries" :key="entry.id" class="msg-row" :class="entry.role">
          <template v-if="entry.role === 'user'">
            <div class="msg-body user-body"><div class="user-bubble">{{ entry.content }}</div></div>
            <div class="avatar user-avatar"><StudioIcon name="user" /></div>
          </template>
          <template v-else>
            <div class="avatar ai-avatar"><StudioIcon name="run" /></div>
            <div class="msg-body">
              <div class="msg-name">跑虫 AI <span v-if="entry.streaming" class="thinking"><i /><i /><i /></span></div>
              <div v-if="entry.process?.length" class="process-lines">
                <template v-for="line in entry.process" :key="line.id">
                  <details v-if="line.detail" class="process-line" :class="[line.kind, { done: line.done }]">
                    <summary><span class="process-mark">{{ line.done || line.kind === 'tool_result' ? '✓' : line.kind === 'tool' ? '▸' : '›' }}</span>{{ line.text }}</summary>
                    <pre>{{ line.detail }}</pre>
                  </details>
                  <div v-else class="process-line" :class="[line.kind, { done: line.done }]">
                    <span class="process-mark">{{ line.done || line.kind === 'tool_result' ? '✓' : line.kind === 'tool' ? '▸' : '›' }}</span>{{ line.text }}
                  </div>
                </template>
              </div>
              <div v-if="entry.content && !entry.error" class="md" v-html="renderMarkdown(entry.content)" />
              <div v-if="entry.error || entry.errorText" class="error-card"><strong>请求失败</strong><p>{{ entry.errorText || entry.content }}</p></div>
              <p v-if="entry.streaming" class="stream-wait">正在处理，已等待 {{ chatElapsed.seconds }} 秒，中转站较慢时会一直等待，请勿重复提交。</p>
              <div v-for="card in entry.proposals" :key="card.token || card.raceId" class="confirm-card">
                <div class="confirm-head"><StudioIcon name="pen" /><strong>修改确认 · {{ card.raceName }}</strong><span>勾选后应用，未勾选不写入</span></div>
                <p v-if="card.message" class="result-message">{{ card.message }}</p>
                <Alert v-if="!card.token" type="error" show-icon class="card-alert"
                  message="该确认卡缺少方案标识（token），无法应用，请重新生成补全方案。" />
                <AiRaceProposalTable v-model:selected="card.selected" :rows="card.rows" :disabled="card.applied" />
                <div class="card-actions">
                  <span v-if="card.applied" class="tag success">已应用</span>
                  <Button type="primary" :loading="card.applying" :disabled="card.applied || !card.selected.length" @click="applyChatProposal(card)">
                    确认应用所选 {{ card.selected.length }} 个字段
                  </Button>
                </div>
              </div>
              <AiBatchChecklist v-if="entry.batch" :outcome="entry.batch" @executed="onBatchExecuted" />
              <p v-if="entry.searchMessage && entry.cards?.length" class="result-message">{{ entry.searchMessage }}</p>
              <div v-for="(card, j) in entry.cards ?? []" :key="j" class="chat-race">
                <div class="chat-race-main">
                  <strong>{{ card.race.fields.name || '未命名赛事' }}</strong>
                  <span class="chat-race-meta">{{ [card.race.fields.raceDate, card.race.fields.province, card.race.fields.city, card.race.fields.events].filter(Boolean).join(' · ') }}</span>
                  <span v-if="card.race.existingRaceId && !card.createdId" class="tag warn">库中已有 #{{ card.race.existingRaceId }}</span>
                  <span v-if="card.createdId" class="tag success">{{ card.duplicate ? '已更新替换' : '已入库' }} #{{ card.createdId }}</span>
                </div>
                <Button v-if="!card.createdId" size="small" type="primary" :loading="card.creating" :disabled="!configured" @click="createFromCard(card)">一键入库</Button>
              </div>
            </div>
          </template>
        </div>
      </template>

      <!-- 执行进度只显示在所属入口内，不串到其他入口；聊天走流式占位回复内的过程行 -->
      <section v-if="(activeTab === 'search' && searching) || (activeTab === 'complete' && completing) || (activeTab === 'batch' && batchSearching)" class="msg-row assistant">
        <div class="avatar ai-avatar"><StudioIcon name="run" /></div>
        <div class="msg-body">
          <div class="msg-name">跑虫 AI <span class="thinking"><i /><i /><i /></span></div>
          <p class="msg-text muted">{{ (activeTab === 'search' ? searchProgress : activeTab === 'complete' ? completeProgress : batchProgress) || '正在处理…' }}（已等待 {{ busySeconds }} 秒）</p>
          <Button size="small" @click="activeTab === 'search' ? cancelSearch() : activeTab === 'complete' ? cancelComplete() : cancelBatch()">取消</Button>
        </div>
      </section>

      <!-- 操作日志 -->
      <section v-if="showLogs" class="panel section">
        <div class="chat-head"><strong>操作日志</strong><Button size="small" :loading="logsLoading" @click="loadLogs">刷新</Button></div>
        <Table class="log-table" :data-source="logs" row-key="id" size="small" :loading="logsLoading"
          :pagination="{ pageSize: 10, showSizeChanger: true, pageSizeOptions: ['10', '20', '50'], showTotal: (t: number) => '共 ' + t + ' 条' }"
          :locale="{ emptyText: '暂无 AI 操作记录' }">
          <TableColumn title="时间" width="13%"><template #default="{ record }">{{ record.createdAt?.replace('T', ' ').slice(0, 16) }}</template></TableColumn>
          <TableColumn title="操作" data-index="action" width="11%" />
          <TableColumn title="赛事" width="8%"><template #default="{ record }">{{ record.raceId ? '#' + record.raceId : '-' }}</template></TableColumn>
          <TableColumn title="字段" width="11%"><template #default="{ record }">{{ record.fieldName ? aiRaceFieldLabel(record.fieldName) : '-' }}</template></TableColumn>
          <TableColumn title="变更" width="24%"><template #default="{ record }"><span v-if="record.oldValue || record.newValue" class="log-change">{{ record.oldValue || '（空）' }} → {{ record.newValue || '（空）' }}</span><span v-else class="muted">-</span></template></TableColumn>
          <TableColumn title="说明" width="23%"><template #default="{ record }"><span class="log-detail">{{ record.detail || '-' }}</span></template></TableColumn>
          <TableColumn title="来源" width="10%"><template #default="{ record }"><a v-if="record.sourceUrl" :href="record.sourceUrl" target="_blank" rel="noopener noreferrer">查看 ↗</a><span v-else class="muted">-</span></template></TableColumn>
        </Table>
      </section>

      </div>
      <!-- 输入区 -->
      <div v-if="activeTab !== 'complete' && activeTab !== 'batch'" class="composer">
        <span class="composer-mode">{{ activeTab === 'search' ? '智能检索' : 'AI 对话' }}</span>
        <Select class="model-switch composer-model" :dropdown-match-select-width="false" popup-class-name="model-dropdown" :value="selectedModel || undefined" show-search placeholder="选择模型"
          :options="modelOptions" :loading="modelsPulling"
          :disabled="activeTab === 'search' ? searching : chatting"
          :filter-option="(input: string, option: any) => String(option?.value ?? '').toLowerCase().includes(input.toLowerCase())"
          @dropdown-visible-change="(open: boolean) => { if (open) pullModels(); }"
          @change="(v: any) => chooseModel(String(v ?? ''))" />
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
      <p v-if="activeTab !== 'complete' && activeTab !== 'batch'" class="composer-hint">支持自然语言提问，如：「统计近三年上海马拉松的参赛人数趋势」「找出没有举办日期的赛事」</p>
    </main>
  </div>
</template>

<style scoped>
.ai-workspace{display:grid;grid-template-columns:228px minmax(0,1fr);gap:20px;align-items:stretch;height:calc(100dvh - 142px);min-height:520px}
/* 左会话 */
.session-panel{padding:16px 12px;border-radius:16px;height:100%;min-height:0;display:flex;flex-direction:column;overflow:hidden}
.new-session{height:42px;border-radius:11px;font-weight:600;background:#178a4c;border-color:#178a4c;color:#fff;box-shadow:0 6px 16px #178a4c2e}
.new-session:hover{background:#146c3d!important;border-color:#146c3d!important;color:#fff!important}
.session-nav{display:flex;flex-direction:column;gap:3px;margin:16px 0;padding-bottom:14px;border-bottom:1px solid var(--border)}
.session-nav button{display:flex;align-items:center;gap:10px;background:none;border:none;cursor:pointer;text-align:left;padding:9px 11px;border-radius:9px;color:var(--text);font-size:14px;transition:background .15s}
.session-nav button svg{width:17px;height:17px;color:var(--muted)}
.session-nav button:hover{background:var(--soft)}
.session-nav button.on{background:var(--green-soft);color:var(--green);font-weight:600}
.session-nav button.on svg{color:var(--green)}
.session-title{font-size:12px;color:var(--muted);padding:2px 11px 8px;letter-spacing:.4px}
.session-list{display:flex;flex-direction:column;gap:2px;flex:1;min-height:0;overflow-y:auto}
.session-item{display:flex;align-items:center;border-radius:9px}
.session-item:hover{background:var(--soft)}
.session-item.on{background:var(--green-soft)}
.session-open{flex:1;display:flex;align-items:center;gap:8px;background:none;border:none;cursor:pointer;text-align:left;padding:8px 11px;color:var(--text);font-size:13px;overflow:hidden;white-space:nowrap;text-overflow:ellipsis}
.session-open .dot{width:7px;height:7px;border-radius:50%;background:var(--border);flex-shrink:0}
.session-item.on .dot{background:var(--green)}
.session-remove{background:none;border:none;cursor:pointer;color:var(--muted);padding:4px 8px;opacity:0}
.session-item:hover .session-remove{opacity:1}
.session-empty{font-size:12px;padding:4px 11px;color:var(--muted);line-height:1.6}
/* 中间列：全宽利用空间，数据结果不留大片空白 */
.chat-main{min-width:0;width:100%;height:100%;min-height:0;display:flex;flex-direction:column}
.error-card{border:1px solid #f3b8b8;background:#fdf0f0;color:#c81e1e;border-radius:12px;padding:12px 16px;margin:10px 0;font-size:14px;line-height:1.7;word-break:break-word}.error-card p{margin:4px 0 0;white-space:pre-wrap;color:#c81e1e}:root[data-theme=dark] .error-card{background:#3a1717;border-color:#7f2d2d;color:#fca5a5}
.chat-scroll{flex:1;min-height:0;overflow-y:auto;overscroll-behavior:contain;padding:2px 6px 18px 2px;scrollbar-gutter:stable}
.ai-heading{display:flex;justify-content:space-between;align-items:center;gap:16px;margin:2px 0 14px;flex-shrink:0}
.ai-heading h1{margin:0;font-size:27px;letter-spacing:.2px}
.ai-heading h1 span{color:var(--green)}
.ai-heading p{font-size:13px;margin-top:3px;color:var(--muted)}
.page-alert{margin-bottom:16px;border-radius:12px}
.quick-grid{display:grid;grid-template-columns:repeat(4,minmax(0,1fr));gap:14px;margin-bottom:22px}
.quick-card{display:flex;flex-direction:column;align-items:flex-start;gap:7px;text-align:left;background:var(--surface);border:1px solid var(--border);border-radius:14px;padding:17px;cursor:pointer;box-shadow:var(--shadow);transition:transform .16s,border-color .16s,box-shadow .16s}
.quick-card:hover{transform:translateY(-2px);border-color:#178a4c66;box-shadow:0 10px 24px #14532d14}
.quick-card.on{border-color:var(--green);background:var(--green-soft)}
.quick-icon{display:grid;place-items:center;width:38px;height:38px;border-radius:11px;background:var(--green-soft);color:var(--green)}
.quick-icon svg{width:20px;height:20px}
.quick-card strong{font-size:15px;color:var(--text)}
.quick-card small{font-size:12px;color:var(--muted);line-height:1.55}
/* 消息流 */
.msg-row{display:flex;gap:12px;margin-bottom:22px;align-items:flex-start}
.msg-row.user{justify-content:flex-end}
.avatar{width:36px;height:36px;border-radius:50%;display:grid;place-items:center;flex-shrink:0}
.avatar svg{width:19px;height:19px}
.ai-avatar{background:linear-gradient(145deg,#1da35a,#0f6b3a);color:#fff;box-shadow:0 6px 14px #178a4c33}
.ai-avatar.big{width:56px;height:56px}
.ai-avatar.big svg{width:29px;height:29px}
.user-avatar{background:var(--soft);border:1px solid var(--border);color:var(--muted)}
.msg-body{flex:1;min-width:0;padding-top:3px}
.user-body{flex:0 1 auto;display:flex;justify-content:flex-end}
.msg-name{font-size:13px;font-weight:650;margin-bottom:7px;display:flex;align-items:center;gap:9px}
.user-bubble{background:var(--green-soft);color:var(--text);padding:12px 17px;border-radius:18px 18px 5px 18px;font-size:14.5px;line-height:1.65;max-width:640px;overflow-wrap:anywhere;white-space:pre-wrap}
.msg-text{font-size:14px}
/* Agent 终端式过程行：等宽小字、弱化底色，detail 可折叠展开 */
.process-lines{background:var(--soft);border:1px solid var(--border);border-radius:11px;padding:9px 13px;margin-bottom:11px;font-family:ui-monospace,SFMono-Regular,Menlo,Consolas,monospace;font-size:12.5px;line-height:1.75;color:var(--muted);overflow-wrap:anywhere}
.process-line{display:block}
.process-line.tool{color:var(--text)}
.process-line.tool_result{color:var(--green)}
.process-line.retry{color:#d97706}
.process-line.retry_recovered{color:var(--green)}
.process-line.done{color:var(--muted)}
.process-line.done .process-mark{color:var(--green)}
.process-mark{display:inline-block;width:16px;flex-shrink:0}
details.process-line summary{cursor:pointer;list-style:none}
details.process-line summary::-webkit-details-marker{display:none}
details.process-line summary:hover{color:var(--green)}
details.process-line pre{margin:5px 0 7px 16px;padding:9px 11px;background:var(--surface);border:1px solid var(--border);border-radius:8px;font-size:12px;line-height:1.6;white-space:pre-wrap;overflow-wrap:anywhere;max-height:320px;overflow:auto;color:var(--text)}
.stream-wait{font-size:12.5px;color:var(--muted);margin-top:9px}
.thinking{display:inline-flex;gap:4px}
.thinking i{width:6px;height:6px;border-radius:50%;background:var(--green);animation:blink 1.2s infinite}
.thinking i:nth-child(2){animation-delay:.2s}.thinking i:nth-child(3){animation-delay:.4s}
@keyframes blink{0%,80%,100%{opacity:.25;transform:translateY(0)}40%{opacity:1;transform:translateY(-2px)}}
/* Markdown 回应 */
.md{font-size:14.5px;line-height:1.75;color:var(--text);overflow-wrap:anywhere}
.md :deep(p){margin:0 0 10px;color:var(--text)}
.md :deep(p:last-child){margin-bottom:0}
.md :deep(h3),.md :deep(h4),.md :deep(h5){margin:16px 0 8px;font-size:15.5px}
.md :deep(ul){margin:4px 0 12px;padding-left:20px}
.md :deep(li){margin:3px 0}
.md :deep(code){background:var(--soft);border:1px solid var(--border);border-radius:6px;padding:1px 6px;font-size:13px}
.md :deep(pre){background:var(--soft);border:1px solid var(--border);border-radius:12px;padding:14px 16px;overflow:auto;margin:10px 0}
.md :deep(pre code){background:none;border:none;padding:0}
.md :deep(.md-table-wrap){overflow:hidden;border:1px solid var(--border);border-radius:12px;margin:10px 0}
.md :deep(table){border-collapse:collapse;width:100%;font-size:13.5px;table-layout:fixed}
.md :deep(th){background:var(--soft);text-align:left;padding:9px 13px;border-bottom:1px solid var(--border);overflow-wrap:anywhere;word-break:break-word}
.md :deep(td){padding:9px 13px;border-bottom:1px solid var(--border);overflow-wrap:anywhere;word-break:break-word}
.md :deep(tr:last-child td){border-bottom:none}
/* 步骤指示器：竖线串联 */
.steps{list-style:none;margin:16px 0 0;padding:0;display:flex;flex-direction:column;font-size:14px}
.steps li{position:relative;display:flex;align-items:center;gap:12px;color:var(--muted);padding:0 0 16px}
.steps li:last-child{padding-bottom:2px}
.steps li::before{content:'';position:absolute;left:10px;top:24px;bottom:0;width:2px;background:var(--border)}
.steps li:last-child::before{display:none}
.steps li.done{color:var(--text)}
.steps li.done::before{background:var(--green)}
.steps li.active{color:var(--green);font-weight:600}
.step-dot{width:22px;height:22px;border-radius:50%;border:2px solid var(--border);background:var(--surface);display:grid;place-items:center;flex-shrink:0;z-index:1}
.step-dot svg{width:12px;height:12px}
.steps li.done .step-dot{background:var(--green);border-color:var(--green);color:#fff}
.steps li.active .step-dot{border-color:var(--green);background:var(--green);box-shadow:0 0 0 5px var(--green-soft)}
/* 欢迎态 */
.welcome{text-align:center;padding:34px 20px 8px}
.welcome .avatar{margin:0 auto 16px}
.welcome h2{font-size:21px;margin:0 0 8px}
.welcome p{color:var(--muted);font-size:13.5px;max-width:560px;margin:0 auto;line-height:1.7}
.welcome-prompts{display:flex;gap:10px;justify-content:center;flex-wrap:wrap;margin-top:20px}
.welcome-prompts button{background:var(--surface);border:1px solid var(--border);border-radius:99px;padding:8px 16px;cursor:pointer;color:var(--text);font-size:13px;transition:border-color .15s,background .15s}
.welcome-prompts button:hover{border-color:var(--green);background:var(--green-soft);color:var(--green)}
/* 结果与确认卡 */
.section{padding:20px 22px;margin-bottom:18px;border-radius:16px}
.examples{display:flex;gap:8px;flex-wrap:wrap;align-items:center;margin-bottom:14px;font-size:13px;color:var(--muted)}
.examples button{background:var(--surface);color:var(--text);border:1px solid var(--border);border-radius:99px;padding:5px 13px;cursor:pointer;font-size:13px}
.examples button:hover{border-color:var(--green);color:var(--green);background:var(--green-soft)}
.examples button:disabled{opacity:.55;cursor:wait}
.counts{display:flex;gap:30px;flex-wrap:wrap;font-size:13px;color:var(--muted)}
.counts strong{color:var(--text);font-size:19px;margin-left:5px}
.result-message{margin-top:12px;font-size:13px;color:var(--muted);line-height:1.65}
.race-card{transition:border-color .15s,box-shadow .15s}
.race-card:hover{border-color:#178a4c55;box-shadow:0 10px 26px #14532d12}
.race-card-head{display:flex;gap:14px;align-items:flex-start}
.race-card-head h2{font-size:17px;margin:0 0 4px}
.race-card-head p{font-size:13px;color:var(--muted)}
.race-card-head>.tag{margin-left:auto;flex-shrink:0}
.card-alert{margin-top:14px;border-radius:11px}
.field-grid{display:grid;grid-template-columns:repeat(auto-fill,minmax(215px,1fr));gap:15px 24px;margin-top:17px;padding-top:16px;border-top:1px solid var(--border)}
.field-item{display:flex;flex-direction:column;gap:2px;min-width:0}
.field-item.wide{grid-column:1/-1}
.field-image{display:flex;flex-direction:column;gap:6px;align-items:flex-start}
.field-image img{max-width:340px;max-height:190px;object-fit:contain;border-radius:8px;border:1px solid var(--border)}
.field-image a{font-size:12px}
.field-item small{color:var(--muted);font-size:12px}
.field-value{font-size:14px;font-weight:550;overflow-wrap:anywhere;white-space:pre-line}
.field-source{display:flex;gap:10px;font-size:12px;color:var(--muted)}
.card-actions{display:flex;gap:10px;justify-content:flex-end;align-items:center;margin-top:17px;flex-wrap:wrap}
.empty{color:var(--muted);font-size:13px;text-align:center;padding:22px 10px}
.complete-row{display:flex;gap:12px;flex-wrap:wrap;align-items:center}
.race-select{flex:1;min-width:280px}
.batch-select{width:128px;flex-shrink:0}
.batch-prompt{margin-top:12px}
.chat-head{display:flex;justify-content:space-between;align-items:center;gap:12px;margin-bottom:14px}
.confirm-card{margin-top:14px;border:1px solid var(--border);border-radius:14px;padding:16px 18px;background:var(--surface);box-shadow:var(--shadow)}
.confirm-head{display:flex;align-items:center;gap:9px;margin-bottom:12px}
.confirm-head svg{width:17px;height:17px;color:var(--green)}
.confirm-head strong{font-size:14.5px}
.confirm-head span{font-size:12px;color:var(--muted)}
.chat-race{display:flex;justify-content:space-between;align-items:center;gap:12px;margin-top:12px;padding:14px 17px;border:1px solid var(--border);border-radius:14px;background:var(--surface);flex-wrap:wrap;box-shadow:var(--shadow)}
.chat-race-main{display:flex;align-items:center;gap:10px;flex-wrap:wrap;min-width:0}
.chat-race-meta{color:var(--muted);font-size:13px}
/* 输入框：悬浮大圆角，聚焦品牌绿光环 */
.composer{flex-shrink:0;display:flex;gap:12px;align-items:flex-end;padding:13px 13px 13px 18px;border-radius:20px;background:var(--surface);border:1px solid var(--border);box-shadow:0 14px 38px #14532d1c;transition:border-color .16s,box-shadow .16s;margin-top:10px}
.composer:focus-within{border-color:var(--green);box-shadow:0 14px 38px #178a4c26,0 0 0 4px var(--green-soft)}
.model-switch{width:210px;flex-shrink:0}.composer-model{align-self:flex-start;margin-top:1px}.composer-model :deep(.ant-select-selector){border-radius:99px!important;background:var(--green-soft)!important;border-color:transparent!important;color:var(--green);font-weight:600;font-size:12.5px}
.composer-mode{align-self:flex-start;flex-shrink:0;font-size:12px;font-weight:600;color:var(--green);background:var(--green-soft);border-radius:99px;padding:4px 11px;margin-top:4px}
.composer-input{flex:1}
.composer :deep(textarea){border:none;box-shadow:none!important;resize:none;font-size:14.5px;line-height:1.6;padding:5px 0;background:transparent}
.send-button{display:inline-flex;align-items:center;gap:7px;border-radius:13px;height:44px;padding:0 20px;background:#178a4c;border-color:#178a4c;color:#fff;font-weight:600;box-shadow:0 7px 17px #178a4c30}
.send-button:hover{background:#146c3d!important;border-color:#146c3d!important;color:#fff!important}
.send-button:disabled{box-shadow:none}
.send-button svg{width:16px;height:16px}
.composer-hint{font-size:12px;margin-top:8px;text-align:center;color:var(--muted);flex-shrink:0}
/* 右任务面板 */
:root[data-theme=dark] :root[data-theme=dark] .log-change,.log-detail{overflow-wrap:anywhere;font-size:13px}
.log-table :deep(table){table-layout:fixed;width:100%}.log-table :deep(th){white-space:nowrap}.log-table :deep(td){overflow-wrap:anywhere;word-break:break-word}
.muted{color:var(--muted)}.small{font-size:12px}
@media(max-width:1280px){.quick-grid{grid-template-columns:repeat(2,minmax(0,1fr))}}
@media(max-width:980px){.ai-workspace{grid-template-columns:minmax(0,1fr);height:auto;min-height:0}.session-panel{height:auto}.session-list{max-height:180px;flex:none}.chat-main{max-width:none;height:calc(100dvh - 150px);min-height:480px}}
@media(max-width:640px){.quick-grid{grid-template-columns:minmax(0,1fr)}.section{padding:16px}.composer{flex-wrap:wrap}.composer-mode{display:none}.model-switch{width:100%}.user-bubble{max-width:100%}}
:global(.model-dropdown){min-width:340px;max-width:90vw}
</style>
