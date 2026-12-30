<script setup lang="ts">
import { computed, nextTick, onBeforeUnmount, onMounted, ref, watch } from 'vue';
import { Alert, Button, Input, Select, Spin, Table, TableColumn, message as toast } from 'ant-design-vue';
import { errorMessage } from '../../api/client';
import { raceApi, type Race } from '../../api/race';
import {
  AI_RACE_FIELDS, agentStream, aiRaceApi, aiRaceFieldLabel, formatConfidence, isTrustedRow,
  type AiAgentEvent, type AiChatMessage, type AiCompleteResult, type AiModelSettings, type AiProposalRow,
  type AiRaceLog, type AiSearchRace, type AiSearchResult,
} from '../../api/aiRace';
import AiRaceProposalTable from './AiRaceProposalTable.vue';
import StudioIcon from '../../components/StudioIcon.vue';

const activeTab = ref<'search' | 'complete' | 'chat'>('chat'); // 聊天优先：默认普通对话，不预设检索任务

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
const chatElapsed = useElapsed();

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
  searching.value = true; taskPanelClosed.value = false; searchResult.value = undefined; searchCards.value = []; searchError.value = '';
  searchElapsed.start();
  try {
    const result = await aiRaceApi.search(text, selectedModel.value || undefined);
    searchResult.value = result;
    searchCards.value = result.races.map(race => ({ race, creating: false, createdId: null, duplicate: false }));
    if (!result.races.length) toast.warning(result.message || '未识别到赛事，可换个说法再试', 6);
  } catch (e) { searchError.value = errorMessage(e); toast.error(searchError.value, 6); void scrollChatToBottom(); }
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
const completeError = ref('');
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
  completing.value = true; taskPanelClosed.value = false; proposal.value = undefined; proposalSelected.value = []; appliedDone.value = false; completeError.value = '';
  completeElapsed.start();
  try {
    const result = await aiRaceApi.complete(selectedRaceId.value, selectedModel.value || undefined);
    proposal.value = result;
    proposalSelected.value = result.rows.filter(isTrustedRow).map(r => r.field);
    if (!result.rows.length) toast.warning(result.message || '没有查到可补全的字段', 6);
  } catch (e) { completeError.value = errorMessage(e); toast.error(completeError.value, 6); void scrollChatToBottom(); }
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

// ================= AI 对话（Agent SSE 流式：过程行实时追加、回复逐段渲染） =================
interface ProcessLine {
  id: string; kind: 'step' | 'tool' | 'tool_result'; text: string; detail?: string; done?: boolean;
}
interface ChatEntry {
  id: string;
  role: 'user' | 'assistant'; content: string;
  proposalToken?: string | null; rows?: AiProposalRow[]; selected: string[];
  applying?: boolean; applied?: boolean; error?: boolean;
  cards?: SearchCard[];
  process?: ProcessLine[]; streaming?: boolean;
  errorText?: string; proposalMessage?: string; searchMessage?: string;
}
const chatEntries = ref<ChatEntry[]>([]);
let entrySeq = 0;
function entryId() { return Date.now().toString(36) + '-' + (++entrySeq).toString(36); }
const chatScroll = ref<HTMLElement>();
async function scrollChatToBottom() {
  await nextTick();
  const el = chatScroll.value;
  if (el) el.scrollTop = el.scrollHeight;
}
const chatInput = ref('');
const chatting = ref(false);
// 当前聊天是否为明确任务（检索/补全/查询）：普通对话不显示步骤与右侧面板
const chatTaskActive = ref(false);
const taskPanelClosed = ref(false);
function isTaskIntent(text: string): boolean {
  const t = text.trim().toLowerCase();
  if (/^(hi|hello|hey|你好|您好|哈喽|在吗|早上好|下午好|晚上好|谢谢|好的|嗯|ok)[\s!！。,.，~～?？]*$/.test(t)) return false;
  return /(补全|补上|完善|检索|查找|搜一下|搜索|查一下|找一下|有哪些|统计|多少场|重复|异常|完整性|缺失|没有.*日期|报名时间|官网)/.test(t)
    || (/(马拉松|半马|全马|赛事)/.test(t) && /(20\d\d|广东|上海|北京|江苏|浙江|福建|山东|四川|湖北|湖南|河南|河北|安徽|江西|陕西|重庆|天津)/.test(t));
}
let chatAbort: AbortController | undefined;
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
  if (chatTaskActive.value) taskPanelClosed.value = false;
  chatEntries.value = [...chatEntries.value, { id: entryId(), role: 'user', content: text, selected: [] }];
  // 对话记忆在后端：只发本轮新消息 + 会话 ID，后端拼完整历史上下文（超长摘要+近期）。
  const history: AiChatMessage[] = [{ role: 'user', content: text }];
  // 先放一条流式占位回复：过程行与正文都实时追加到它上面，长等待也看得见进度。
  chatEntries.value = [...chatEntries.value,
    { id: entryId(), role: 'assistant', content: '', selected: [], process: [], streaming: true }];
  const entry = chatEntries.value[chatEntries.value.length - 1];
  void scrollChatToBottom();
  chatting.value = true; chatElapsed.start();
  chatAbort = new AbortController();
  // SSE 结束/错误后过程行收尾：思考状态清理、每行标记完成，不再停在「AI 正在思考…」。
  const finishProcess = (failed: boolean) => {
    entry.streaming = false;
    entry.process = (entry.process ?? []).map(line => ({
      ...line, done: true,
      text: line.text.replace(/AI 正在思考…$/, failed ? 'AI 处理结束（失败）' : 'AI 思考完成')
        .replace(/AI 根据工具结果继续处理（第 (\d+) 轮）…$/,
          failed ? 'AI 处理结束（失败）' : 'AI 已根据工具结果处理（第 $1 轮）'),
    }));
  };
  const onEvent = (event: AiAgentEvent) => {
    if (event.type === 'heartbeat') return; // 心跳只探活，不算聊天活动、不重置闲置计时
    noteChatActivity();
    if (event.type === 'conversation' && event.conversationId) {
      activeSessionId.value = event.conversationId;
      return;
    }
    if (event.type === 'step' || event.type === 'tool' || event.type === 'tool_result') {
      const label = event.type === 'step'
        ? (event.text || event.summary || '')
        : [event.tool, event.summary || event.text].filter(Boolean).join(' — ');
      if (label) entry.process = [...(entry.process ?? []),
        { id: entryId(), kind: event.type, text: label, detail: event.detail || undefined }];
      if (event.type !== 'step' && !chatTaskActive.value) { chatTaskActive.value = true; taskPanelClosed.value = false; }
    } else if (event.type === 'done') {
      finishProcess(!!entry.errorText);
    } else if (event.type === 'text') {
      entry.content += event.text ?? '';
    } else if (event.type === 'proposal' && event.proposal) {
      chatTaskActive.value = true; taskPanelClosed.value = false;
      entry.proposalToken = event.proposal.proposalToken;
      entry.rows = event.proposal.rows;
      entry.selected = event.proposal.rows.filter(isTrustedRow).map(r => r.field);
      entry.proposalMessage = event.proposal.message || undefined;
    } else if (event.type === 'search' && event.search) {
      chatTaskActive.value = true; taskPanelClosed.value = false;
      entry.cards = event.search.races.map(race => ({ race, creating: false, createdId: null, duplicate: false }));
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
    if (!entry.content && !entry.errorText && !entry.cards?.length && !entry.rows?.length)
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
    chatting.value = false; chatTaskActive.value = false; chatElapsed.stop();
    void loadSessions(false);
    void scrollChatToBottom();
  }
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


// ================= 会话列表（后端持久化：刷新/隔天回来恢复同一对话） =================
interface AiSession { id: string; title: string; updatedAt: string; messageCount: number }
const sessions = ref<AiSession[]>([]);
const activeSessionId = ref('');
const showLogs = ref(false);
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
      current = { id: entryId(), role: 'assistant', content: '', selected: [], process: [], streaming: false };
      out.push(current);
    }
    return current;
  };
  for (const m of messages) {
    if (m.role === 'user' && m.kind === 'text') {
      out.push({ id: 'm' + m.id, role: 'user', content: m.content ?? '', selected: [] });
      current = undefined;
    } else if (m.kind === 'tool' || m.kind === 'tool_result') {
      const entry = ensureAssistant();
      entry.process = [...(entry.process ?? []), {
        id: 'm' + m.id, kind: m.kind, done: true,
        text: m.kind === 'tool' ? (m.content || ('调用工具 ' + (m.toolName ?? '')))
          : (m.content || '工具执行完成'),
        detail: m.detail || undefined,
      }];
    } else if (m.kind === 'proposal' || m.kind === 'search') {
      const entry = ensureAssistant();
      try {
        const payload = JSON.parse(m.detail || '{}');
        if (m.kind === 'proposal') {
          entry.proposalToken = payload.proposalToken ?? payload.token;
          entry.rows = payload.rows;
          entry.selected = (payload.rows ?? []).filter(isTrustedRow).map((r: AiProposalRow) => r.field);
          entry.proposalMessage = payload.message || m.content || undefined;
        } else {
          entry.cards = (payload.races ?? []).map((race: AiSearchRace) =>
            ({ race, creating: false, createdId: null, duplicate: false }));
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
  activeSessionId.value = '';
  chatEntries.value = []; chatInput.value = ''; prompt.value = '';
  searchResult.value = undefined; searchCards.value = []; proposal.value = undefined; taskPanelClosed.value = false;
  activeTab.value = 'chat';
}
async function openSession(session: AiSession) {
  try {
    const detail = await aiRaceApi.conversation(session.id);
    activeSessionId.value = detail.id;
    activeTab.value = 'chat';
    chatEntries.value = entriesFromStored(detail.messages);
    searchResult.value = undefined; searchCards.value = []; proposal.value = undefined;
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
watch(busy, (v) => { if (v) void scrollChatToBottom(); });
const busySeconds = computed(() => searching.value ? searchElapsed.seconds.value
  : completing.value ? completeElapsed.seconds.value : chatElapsed.seconds.value);
const taskBusy = computed(() => searching.value || completing.value || (chatting.value && chatTaskActive.value));
const taskSteps = computed(() => {
  // 无后端流式阶段回报时只显示当前真实阶段，不写死五步假进度。
  const label = completing.value ? '正在联网核验并生成补全方案…'
    : searching.value ? '正在联网检索并交叉核验赛事信息…'
    : '正在处理任务（检索 / 查询 / 分析）…';
  return [{ label, state: 'active' as 'active' | 'done' | 'pending' }];
});
const hasTask = computed(() => !taskPanelClosed.value && (taskBusy.value || !!searchResult.value || !!proposal.value
  || chatEntries.value.some(e => e.cards?.length || e.rows?.length)));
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
  const chatCards = chatEntries.value.flatMap(e => e.cards ?? []);
  if (chatCards.length) return {
    found: chatCards.length,
    official: chatCards.flatMap(c => Object.values(c.race.fieldSources ?? {})).filter(f => f?.sourceUrl).length,
    pending: chatCards.filter(c => c.race.conflicts.length).length,
    completeness: Math.round(chatCards.reduce((sum, c) => sum + visibleFields(c.race).length, 0)
      / (chatCards.length * AI_RACE_FIELDS.length) * 100) };
  return { found: 0, official: 0, pending: 0, completeness: 0 };
});
const taskSources = computed(() => searchResult.value?.sources ?? proposal.value?.sources ?? []);
interface PreviewRow { label: string; value: string; state: 'confirmed' | 'pending' | 'missing' | 'conflict' }
const previewRows = computed<PreviewRow[]>(() => {
  const card = searchCards.value[0] ?? chatEntries.value.flatMap(e => e.cards ?? [])[0];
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

      <div ref="chatScroll" class="chat-scroll">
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
            <Select class="model-switch" :dropdown-match-select-width="false" popup-class-name="model-dropdown" :value="selectedModel || undefined" show-search placeholder="选择模型"
              :options="modelOptions" :loading="modelsPulling" :disabled="completing"
              :filter-option="(input: string, option: any) => String(option?.value ?? '').toLowerCase().includes(input.toLowerCase())"
              @dropdown-visible-change="(open: boolean) => { if (open) pullModels(); }"
              @change="(v: any) => chooseModel(String(v ?? ''))" />
            <Button :loading="modelsPulling" title="重新拉取中转站模型列表" @click="pullModels(true)">拉取模型</Button>
            <Button :loading="racesLoading" @click="loadRaces">刷新赛事列表</Button>
            <Button type="primary" :loading="completing" :disabled="!configured || !selectedRaceId" @click="runComplete">AI 补全</Button>
          </div>
          <div v-if="completeError && !completing" class="error-card"><strong>补全失败</strong><p>{{ completeError }}</p></div>
          <template v-if="proposal && !completing">
            <p v-if="proposal.message" class="result-message">{{ proposal.message }}</p>
            <div class="confirm-card">
              <div class="confirm-head"><StudioIcon name="pen" /><strong>补全确认</strong><span>原值 → 建议值，勾选后应用</span></div>
              <AiRaceProposalTable v-model:selected="proposalSelected" :rows="proposal.rows" :disabled="appliedDone" />
            </div>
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
        <div v-if="!chatEntries.length" class="welcome">
          <div class="avatar ai-avatar big"><StudioIcon name="run" /></div>
          <h2>你好！我是跑虫管理端 AI 赛事助手</h2>
          <p>你想查询赛事、检查数据，还是为某场赛事生成补全方案？请告诉我赛事名称或查询范围。也可以直接和我聊天。</p>
          <div class="welcome-prompts">
            <button @click="chatInput = '帮我查 2027 年 4 月江苏的马拉松'">查 2027 年 4 月江苏的马拉松</button>
            <button @click="chatInput = '把横琴马拉松缺失的报名时间补上'">补上横琴马拉松缺失的报名时间</button>
            <button @click="chatInput = '找出没有举办日期的赛事'">找出没有举办日期的赛事</button>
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
              <div v-if="entry.rows?.length" class="confirm-card">
                <div class="confirm-head"><StudioIcon name="pen" /><strong>修改确认</strong><span>勾选后应用，未勾选不写入</span></div>
                <p v-if="entry.proposalMessage" class="result-message">{{ entry.proposalMessage }}</p>
                <AiRaceProposalTable v-model:selected="entry.selected" :rows="entry.rows" :disabled="entry.applied" />
                <div class="card-actions">
                  <span v-if="entry.applied" class="tag success">已应用</span>
                  <Button type="primary" :loading="entry.applying" :disabled="entry.applied || !entry.selected.length" @click="applyChatProposal(entry)">
                    确认应用所选 {{ entry.selected.length }} 个字段
                  </Button>
                </div>
              </div>
              <p v-if="entry.searchMessage && entry.cards?.length" class="result-message">{{ entry.searchMessage }}</p>
              <div v-for="(card, j) in entry.cards ?? []" :key="j" class="chat-race">
                <div class="chat-race-main">
                  <strong>{{ card.race.fields.name || '未命名赛事' }}</strong>
                  <span class="chat-race-meta">{{ [card.race.fields.raceDate, card.race.fields.province, card.race.fields.city, card.race.fields.events].filter(Boolean).join(' · ') }}</span>
                  <span v-if="card.race.existingRaceId && !card.createdId" class="tag warn">库中已有 #{{ card.race.existingRaceId }}</span>
                  <span v-if="card.createdId" class="tag success">{{ card.duplicate ? '已在库中' : '已入库' }} #{{ card.createdId }}</span>
                </div>
                <Button v-if="!card.createdId" size="small" type="primary" :loading="card.creating" :disabled="!configured" @click="createFromCard(card)">确认入库</Button>
              </div>
            </div>
          </template>
        </div>
      </template>

      <!-- 执行步骤：检索/补全的真实状态；聊天走流式占位回复内的过程行，不再重复一块 -->
      <section v-if="searching || completing" class="msg-row assistant">
        <div class="avatar ai-avatar"><StudioIcon name="run" /></div>
        <div class="msg-body">
          <div class="msg-name">跑虫 AI <span class="thinking"><i /><i /><i /></span></div>
          <p class="msg-text muted">{{ taskBusy ? `正在处理，已等待 ${busySeconds} 秒，中转站较慢时会一直等待，请勿重复提交。` : '正在回复…' }}</p>
          <ol v-if="taskBusy" class="steps">
            <li v-for="step in taskSteps" :key="step.label" :class="step.state">
              <span class="step-dot"><StudioIcon v-if="step.state === 'done'" name="check" /></span>{{ step.label }}
            </li>
          </ol>
        </div>
      </section>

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

      </div>
      <!-- 输入区 -->
      <div v-if="activeTab !== 'complete'" class="composer">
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
      <p v-if="activeTab !== 'complete'" class="composer-hint">支持自然语言提问，如：「统计近三年上海马拉松的参赛人数趋势」「找出没有举办日期的赛事」</p>
    </main>

    <!-- 右：任务详情（有任务时展开） -->
    <aside v-if="hasTask" class="task-panel panel">
      <div class="task-head"><h2>任务详情</h2><span class="task-head-actions"><span class="tag" :class="taskBusy ? 'warn' : 'success'">{{ taskBusy ? '进行中' : '已完成' }}</span><button class="task-close" title="收起任务面板" @click="taskPanelClosed = true">×</button></span></div>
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
      <p v-else class="muted small">{{ taskBusy ? '正在检索来源…' : '本次任务暂无来源链接' }}</p>
      <h3>数据提取预览</h3>
      <div v-if="previewRows.length" class="preview-list">
        <div v-for="row in previewRows" :key="row.label" class="preview-row">
          <span>{{ row.label }}</span><strong>{{ row.value }}</strong>
          <em :class="row.state">{{ previewStateLabel[row.state] }}</em>
        </div>
      </div>
      <p v-else class="muted small">{{ taskBusy ? '提取完成后在此预览' : '暂无提取数据' }}</p>
      <RouterLink to="/admin/races" class="task-detail-link">查看赛事管理 →</RouterLink>
    </aside>
  </div>
</template>

<style scoped>
.ai-workspace{display:grid;grid-template-columns:228px minmax(0,1fr);gap:20px;align-items:stretch;height:calc(100dvh - 142px);min-height:520px}
.ai-workspace.has-task{grid-template-columns:228px minmax(0,1fr) 324px}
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
/* 中间列：对话阅读宽度居中，宽屏不拉散 */
.chat-main{min-width:0;width:100%;max-width:960px;margin:0 auto;height:100%;min-height:0;display:flex;flex-direction:column}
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
.md :deep(.md-table-wrap){overflow:auto;border:1px solid var(--border);border-radius:12px;margin:10px 0}
.md :deep(table){border-collapse:collapse;width:100%;font-size:13.5px}
.md :deep(th){background:var(--soft);text-align:left;padding:9px 13px;border-bottom:1px solid var(--border);white-space:nowrap}
.md :deep(td){padding:9px 13px;border-bottom:1px solid var(--border)}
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
.field-item small{color:var(--muted);font-size:12px}
.field-value{font-size:14px;font-weight:550;overflow-wrap:anywhere}
.field-source{display:flex;gap:10px;font-size:12px;color:var(--muted)}
.card-actions{display:flex;gap:10px;justify-content:flex-end;align-items:center;margin-top:17px;flex-wrap:wrap}
.empty{color:var(--muted);font-size:13px;text-align:center;padding:22px 10px}
.complete-row{display:flex;gap:12px;flex-wrap:wrap;align-items:center}
.race-select{flex:1;min-width:280px}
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
.task-panel{padding:19px;border-radius:16px;height:100%;min-height:0;overflow-y:auto}
.task-head{display:flex;justify-content:space-between;align-items:center}
.task-head h2{font-size:17px;margin:0}.task-head-actions{display:flex;align-items:center;gap:8px}.task-close{background:none;border:none;cursor:pointer;color:var(--muted);font-size:18px;line-height:1;padding:2px 4px}.task-close:hover{color:var(--text)}
.task-panel h3{font-size:14px;margin:21px 0 11px}
.task-stats{display:grid;grid-template-columns:1fr 1fr;gap:12px;margin-top:16px}
.task-stats>div{border:1px solid var(--border);border-radius:13px;padding:14px;background:var(--soft);display:flex;flex-direction:column;gap:2px}
.task-stats svg{width:20px;height:20px;color:var(--green)}
.task-stats strong{font-size:22px;line-height:1.2}
.task-stats small{color:var(--muted);font-size:12px}
.source-list{list-style:none;margin:0;padding:0;display:flex;flex-direction:column;gap:9px;font-size:13px}
.source-list li{display:flex;gap:8px;align-items:center;min-width:0}
.source-list a{overflow:hidden;text-overflow:ellipsis;white-space:nowrap}
.preview-list{display:flex;flex-direction:column;gap:11px;font-size:13px}
.preview-row{display:grid;grid-template-columns:76px minmax(0,1fr) auto;gap:10px;align-items:center}
.preview-row span{color:var(--muted)}
.preview-row strong{font-weight:550;overflow:hidden;text-overflow:ellipsis;white-space:nowrap}
.preview-row em{font-style:normal;font-size:12px;padding:2px 9px;border-radius:99px}
.preview-row em.confirmed{background:var(--green-soft);color:var(--green)}
.preview-row em.pending{background:#fff4e0;color:#b45309}
.preview-row em.missing{background:var(--soft);color:var(--muted)}
.preview-row em.conflict{background:#fdecec;color:#b91c1c}
:root[data-theme=dark] .preview-row em.pending{background:#3a2c14;color:#fbbf24}
:root[data-theme=dark] .preview-row em.conflict{background:#3a1a1a;color:#f87171}
.task-detail-link{display:block;text-align:center;margin-top:21px;padding:11px;border:1px solid var(--green);border-radius:11px;color:var(--green);font-weight:600}
.task-detail-link:hover{text-decoration:none;background:var(--green-soft)}
.log-change,.log-detail{overflow-wrap:anywhere;font-size:13px}
.muted{color:var(--muted)}.small{font-size:12px}
@media(max-width:1280px){.ai-workspace.has-task{grid-template-columns:205px minmax(0,1fr) 288px}.quick-grid{grid-template-columns:repeat(2,minmax(0,1fr))}}
@media(max-width:980px){.ai-workspace,.ai-workspace.has-task{grid-template-columns:minmax(0,1fr);height:auto;min-height:0}.session-panel,.task-panel{height:auto}.session-list{max-height:180px;flex:none}.chat-main{max-width:none;height:calc(100dvh - 150px);min-height:480px}}
@media(max-width:640px){.quick-grid{grid-template-columns:minmax(0,1fr)}.section{padding:16px}.composer{flex-wrap:wrap}.composer-mode{display:none}.model-switch{width:100%}.user-bubble{max-width:100%}}
:global(.model-dropdown){min-width:340px;max-width:90vw}
</style>
