import { get, send } from './client';

/** AI 赛事助手：模型配置 + 智能检索/数据补全/AI 对话。检索与模型调用耗时长，统一 960 秒超时（中转站较慢，模型默认等待 900 秒）。 */
const AI_TIMEOUT = 960000;

export type AiModelFormat = 'OPENAI' | 'RESPONSES' | 'ANTHROPIC';

export interface AiModelSettings {
  format: AiModelFormat; baseUrl: string; configured: boolean; model: string;
  timeoutSeconds: number; maxRetries: number; temperature: number | null; userAgent: string;
  revision: number; updatedAt: string | null;
}
export interface AiModelSettingsInput {
  format: AiModelFormat; baseUrl: string; apiKey: string; clearKey?: boolean; model: string;
  timeoutSeconds: number; maxRetries: number; temperature: number | null; userAgent: string; revision: number;
}

export interface AiRaceSource { title: string; url: string; official: boolean }
export type AiRaceFieldValue = string | number | null | undefined;
export interface AiRaceFields {
  name?: AiRaceFieldValue; shortName?: AiRaceFieldValue; edition?: AiRaceFieldValue;
  raceDate?: AiRaceFieldValue; startTime?: AiRaceFieldValue;
  province?: AiRaceFieldValue; city?: AiRaceFieldValue; district?: AiRaceFieldValue;
  startPoint?: AiRaceFieldValue; finishPoint?: AiRaceFieldValue; events?: AiRaceFieldValue;
  scale?: AiRaceFieldValue; levelWa?: AiRaceFieldValue; levelCaa?: AiRaceFieldValue;
  registrationStart?: AiRaceFieldValue; registrationEnd?: AiRaceFieldValue;
  lotteryDate?: AiRaceFieldValue; paymentDeadline?: AiRaceFieldValue; entryFee?: AiRaceFieldValue;
  officialWebsite?: AiRaceFieldValue; registrationUrl?: AiRaceFieldValue; sourceUrl?: AiRaceFieldValue;
  courseIntro?: AiRaceFieldValue; elevationGain?: AiRaceFieldValue; cutoffTime?: AiRaceFieldValue;
  intro?: AiRaceFieldValue; imageUrl?: AiRaceFieldValue; routeMapUrl?: AiRaceFieldValue;
  routePageUrl?: AiRaceFieldValue; routeDescription?: AiRaceFieldValue;
  fullRouteTrackUrl?: AiRaceFieldValue; halfRouteTrackUrl?: AiRaceFieldValue;
  landmark?: AiRaceFieldValue; countryRegion?: AiRaceFieldValue; statusNote?: AiRaceFieldValue;
  seriesKey?: AiRaceFieldValue;
  [key: string]: AiRaceFieldValue;
}
export interface AiFieldSource { sourceUrl?: string | null; confidence?: number | string | null }
export interface AiSearchRace {
  fields: AiRaceFields;
  routeMapPreview?: string | null;
  fieldSources: Record<string, AiFieldSource>;
  conflicts: string[];
  existingRaceId: number | null;
  note: string;
}
export interface AiSearchResult {
  sourceCount: number; identifiedCount: number; confirmedCount: number; pendingCount: number;
  message: string; sources: AiRaceSource[]; races: AiSearchRace[];
}
export interface AiProposalRow {
  field: string; label: string; current: string | null; suggested: string | null;
  sourceUrl: string | null; confidence: number | string | null; status: string;
  preview?: string | null; previewNote?: string | null;
}
export interface AiCompleteResult {
  proposalToken?: string; token?: string; raceId: number; raceName?: string; message: string;
  sources: AiRaceSource[]; rows: AiProposalRow[]; conflicts?: string[];
}
/** 确认卡方案标识：兼容 proposalToken/token 两种字段名，缺失返回空串由界面明确提示、不发空请求。 */
export const proposalTokenOf = (r: { proposalToken?: string | null; token?: string | null } | null | undefined) =>
  (r?.proposalToken || r?.token || '').trim();
export interface AiCompleteBatchResult {
  proposals: AiCompleteResult[]; failures: string[]; message: string;
}
export type AiBatchStatus = 'NEW' | 'UPDATE' | 'UP_TO_DATE' | 'CONFLICT';
export interface AiBatchItem {
  key: string; status: AiBatchStatus; name: string; raceDate?: string | null;
  province?: string | null; city?: string | null;
  existingRaceId: number | null; existingName?: string | null;
  fields: AiRaceFields; fieldSources: Record<string, AiFieldSource>;
  conflicts: string[]; rows: AiProposalRow[]; defaultSelected: boolean;
  announced: boolean; note?: string;
}
export interface AiBatchResult {
  prompt: string; items: AiBatchItem[]; sources: AiRaceSource[];
  total: number; newCount: number; updateCount: number; upToDateCount: number;
  conflictCount: number; message: string;
}
export interface AiBatchItemResult {
  name: string; action: 'CREATED' | 'UPDATED' | 'SKIPPED' | 'CONFLICT' | 'FAILED';
  raceId: number | null; changedFields: string[]; message: string;
}
export interface AiBatchExecuteResult {
  results: AiBatchItemResult[]; created: number; updated: number; skipped: number;
  conflict: number; failed: number; message: string;
}
export interface AiApplyResult { raceId: number; appliedFields: string[]; alreadyApplied: boolean }
export interface AiCreateResult { raceId: number; duplicate: boolean; updated?: boolean; changedFields?: string[]; message?: string }
export interface AiChatMessage { role: 'user' | 'assistant' | 'system'; content: string }
export interface AiChatResult {
  reply: string; action: string | null; proposalToken: string | null;
  rows: AiProposalRow[] | null; races: AiSearchRace[] | null;
}
export interface AiRaceLog {
  id: number; actorId: number | null; action: string; raceId: number | null;
  fieldName: string | null; oldValue: string | null; newValue: string | null;
  sourceUrl: string | null; detail: string | null; createdAt: string;
}

/** 字段展示顺序与中文名（检索卡片、补全对比表共用）。 */
export const AI_RACE_FIELDS: { key: string; label: string }[] = [
  { key: 'name', label: '赛事全称' }, { key: 'shortName', label: '简称' }, { key: 'edition', label: '届次' },
  { key: 'raceDate', label: '比赛日期' }, { key: 'startTime', label: '起跑时间' },
  { key: 'province', label: '省份' }, { key: 'city', label: '城市' }, { key: 'district', label: '区县' },
  { key: 'startPoint', label: '起点' }, { key: 'finishPoint', label: '终点' },
  { key: 'events', label: '项目' }, { key: 'scale', label: '规模（人）' },
  { key: 'levelWa', label: '世界田联标牌' }, { key: 'levelCaa', label: '田协等级' },
  { key: 'registrationStart', label: '报名开始' }, { key: 'registrationEnd', label: '报名截止' },
  { key: 'lotteryDate', label: '抽签日期' }, { key: 'paymentDeadline', label: '缴费截止' },
  { key: 'entryFee', label: '报名费' }, { key: 'officialWebsite', label: '组委会官网' },
  { key: 'registrationUrl', label: '官方报名链接' }, { key: 'sourceUrl', label: '核实来源' },
  { key: 'intro', label: '赛事简介' }, { key: 'imageUrl', label: '宣传主图' },
  { key: 'routeMapUrl', label: '官方路线图' }, { key: 'routePageUrl', label: '官网比赛路线页' },
  { key: 'routeDescription', label: '官方路线文字' },
  { key: 'fullRouteTrackUrl', label: '全马官方轨迹文件' }, { key: 'halfRouteTrackUrl', label: '半马官方轨迹文件' },
  { key: 'landmark', label: '地标' },
  { key: 'elevationGain', label: '累计爬升' },
  { key: 'cutoffTime', label: '关门时间' }, { key: 'seriesKey', label: '系列标识' },
];
export const aiRaceFieldLabel = (key: string) =>
  AI_RACE_FIELDS.find(f => f.key === key)?.label ?? key;

/** 图片字段（宣传主图/官方路线图）：确认卡与清单卡显示预览而非长链接。 */
export const isAiImageField = (key: string) => key === 'imageUrl' || key === 'routeMapUrl';
/** 轨迹文件字段：确认卡显示下载链接，确认后后端下载解析入轨。 */
export const isAiTrackField = (key: string) => key === 'fullRouteTrackUrl' || key === 'halfRouteTrackUrl';
export const isImageValue = (value: unknown): value is string =>
  typeof value === 'string' && /^(https?:\/\/|data:image\/)/.test(value.trim());

export function formatConfidence(confidence: number | string | null | undefined): string {
  if (confidence === null || confidence === undefined || confidence === '') return '-';
  if (typeof confidence === 'number')
    return confidence <= 1 ? Math.round(confidence * 100) + '%' : Math.round(confidence) + '%';
  return confidence;
}

/** 可信判定：一键勾选只选高置信/已核实且有建议值的行，宁缺毋滥。 */
export function isTrustedRow(row: AiProposalRow): boolean {
  if (row.suggested === null || row.suggested === undefined || String(row.suggested).trim() === '') return false;
  if (String(row.current ?? '') === String(row.suggested)) return false;
  const status = String(row.status ?? '').toUpperCase();
  if (['CONFIRMED', 'TRUSTED', 'VERIFIED', 'OFFICIAL'].includes(status)) return true;
  if (row.status === '冲突' || row.status === '一致') return false;
  if (row.status === '补全' && (row.confidence === '官方确认' || row.confidence === '多源一致')) return true;
  if (['CONFLICT', 'PENDING', 'UNCONFIRMED', 'LOW'].includes(status)) return false;
  const c = row.confidence;
  if (typeof c === 'number') return c <= 1 ? c >= 0.8 : c >= 80;
  if (typeof c === 'string') return /^(高|high)$/i.test(c.trim());
  return false;
}

export interface AiModelTestResult {
  ok: boolean; status: number; elapsedMs: number; endpoint: string;
  format: string; model: string; message: string;
}

export interface AiModelList { models: string[]; defaultModel: string; endpoint: string }

export const aiRaceApi = {
  // 后端拉模型总预算 20 秒，前端 25 秒在其后，避免先超时误报服务不可用。
  modelList: () => get<AiModelList>('/admin/ai-race/models', { timeout: 25000 }),
  modelSettings: () => get<AiModelSettings>('/admin/settings/ai-model'),
  saveModelSettings: (body: AiModelSettingsInput) =>
    send<AiModelSettings>('PUT', '/admin/settings/ai-model', body),
  testModel: () => send<AiModelTestResult>('POST', '/admin/settings/ai-model/test', {}, { timeout: 25000 }),
  searchStream: (prompt: string, model: string | undefined, onProgress: (t: string) => void, signal?: AbortSignal) =>
    taskStream<AiSearchResult>('/api/admin/ai-race/search/stream', { prompt, model: model || undefined }, onProgress, signal),
  complete: (raceId: number, model?: string) =>
    send<AiCompleteResult>('POST', '/admin/ai-race/complete', { raceId, model: model || undefined }, { timeout: AI_TIMEOUT }),
  completeBatchStream: (raceIds: number[], model: string | undefined, onProgress: (t: string) => void, signal?: AbortSignal) =>
    taskStream<AiCompleteBatchResult>('/api/admin/ai-race/complete-batch/stream', { raceIds, model: model || undefined }, onProgress, signal),
  batchSearchStream: (body: { prompt?: string; year?: number; month?: number; province?: string; model?: string }, onProgress: (t: string) => void, signal?: AbortSignal) =>
    taskStream<AiBatchResult>('/api/admin/ai-race/batch-search/stream', body, onProgress, signal),
  batchExecute: (items: { mode: 'create' | 'update'; existingRaceId: number | null;
      fields: AiRaceFields; fieldSources: Record<string, AiFieldSource> }[]) =>
    send<AiBatchExecuteResult>('POST', '/admin/ai-race/batch-execute', { items }, { timeout: AI_TIMEOUT }),
  apply: (proposalToken: string, fields: string[]) =>
    send<AiApplyResult>('POST', '/admin/ai-race/apply', { proposalToken, fields }, { timeout: AI_TIMEOUT }),
  create: (fields: AiRaceFields) =>
    send<AiCreateResult>('POST', '/admin/ai-race/create', { fields }, { timeout: AI_TIMEOUT }),
  chat: (messages: AiChatMessage[], model?: string) =>
    send<AiChatResult>('POST', '/admin/ai-race/chat', { messages, model: model || undefined }, { timeout: AI_TIMEOUT }),
  logs: (limit = 20) => get<AiRaceLog[]>('/admin/ai-race/logs?limit=' + limit),
  // 对话记忆：后端持久化会话与消息，刷新/隔天恢复同一对话。
  conversations: (limit = 30) => get<AiConversationSummary[]>('/admin/ai-race/conversations?limit=' + limit),
  conversation: (id: string) => get<AiConversationDetail>('/admin/ai-race/conversations/' + encodeURIComponent(id)),
  deleteConversation: (id: string) => send<boolean>('DELETE', '/admin/ai-race/conversations/' + encodeURIComponent(id)),
};

export interface AiConversationSummary { id: string; title: string; updatedAt: string; messageCount: number }
export interface AiStoredMessage {
  id: string; role: string; kind: string; toolName?: string | null;
  content?: string | null; detail?: string | null; createdAt: string;
}
export interface AiConversationDetail {
  id: string; title: string; updatedAt: string; messages: AiStoredMessage[];
}

/** AI 接管 Agent 流式事件（POST /api/admin/ai-race/agent/stream，SSE）。 */
export interface AiAgentProposal {
  proposalToken?: string; token?: string; raceId: number; raceName?: string;
  message: string; rows: AiProposalRow[]; conflicts?: string[];
}
export interface AiAgentEvent {
  type: 'step' | 'tool' | 'tool_result' | 'text' | 'proposal' | 'search' | 'batch' | 'error' | 'done' | 'conversation' | 'heartbeat' | 'retry' | 'retry_recovered';
  conversationId?: string;
  text?: string; tool?: string; summary?: string; detail?: string;
  proposal?: AiAgentProposal; search?: AiSearchResult; batch?: AiBatchResult;
}

/**
 * Agent SSE 流式调用：fetch 读取（EventSource 不支持 POST 与 CSRF 头）。
 * 先取 CSRF 再带 header 发起；事件逐个回调 onEvent，中转慢时靠流式事件保活、不设前端超时。
 * HTTP 非 2xx 时把状态与响应原文抛出，由界面红色错误卡原样显示。
 */
export async function agentStream(
  messages: AiChatMessage[],
  model: string | undefined,
  onEvent: (event: AiAgentEvent) => void,
  signal?: AbortSignal,
  conversationId?: string,
): Promise<void> {
  const csrfRes = await fetch('/api/auth/csrf', { credentials: 'include', headers: { Accept: 'application/json' }, signal });
  const csrf = await csrfRes.json().catch(() => null) as
    { code?: number; data?: { token: string; headerName: string } } | null;
  if (!csrfRes.ok || csrf?.code !== 0 || !csrf.data) throw new Error('无法获取请求校验信息');
  const res = await fetch('/api/admin/ai-race/agent/stream', {
    method: 'POST',
    credentials: 'include',
    signal,
    headers: {
      'Content-Type': 'application/json',
      Accept: 'text/event-stream',
      [csrf.data.headerName]: csrf.data.token,
    },
    body: JSON.stringify({ messages, model: model || undefined, conversationId: conversationId || undefined }),
  });
  if (res.status === 401) window.dispatchEvent(new Event('studio-session-expired'));
  if (res.status === 403) window.dispatchEvent(new Event('studio-permissions-changed'));
  if (!res.ok || !res.body) {
    const raw = await res.text().catch(() => '');
    let detail = raw;
    try { detail = (JSON.parse(raw) as { message?: string }).message || raw; } catch { /* 非 JSON 原样显示 */ }
    throw new Error(`HTTP ${res.status}${detail ? '：' + detail : ''}`);
  }
  const reader = res.body.getReader();
  const decoder = new TextDecoder();
  let buffer = '';
  const dispatch = (block: string) => {
    const data = block.split(/\r?\n/)
      .filter(line => line.startsWith('data:'))
      .map(line => line.slice(5).replace(/^ /, ''))
      .join('\n').trim();
    if (!data || data === '[DONE]') return;
    try { onEvent(JSON.parse(data) as AiAgentEvent); } catch { /* 单个事件解析失败不中断整条流 */ }
  };
  for (;;) {
    const { done, value } = await reader.read();
    if (done) break;
    buffer += decoder.decode(value, { stream: true });
    let boundary: number;
    while ((boundary = buffer.search(/\r?\n\r?\n/)) >= 0) {
      const block = buffer.slice(0, boundary);
      buffer = buffer.slice(boundary).replace(/^\r?\n\r?\n/, '');
      if (block.trim()) dispatch(block);
    }
  }
  buffer += decoder.decode();
  if (buffer.trim()) dispatch(buffer);
}

/** 非对话任务流式进度：只回调当前进行中状态一行，result 为终结果，error 原文抛出，可 AbortSignal 取消。 */
export async function taskStream<T>(path: string, body: unknown,
  onProgress: (text: string) => void, signal?: AbortSignal): Promise<T> {
  const csrfRes = await fetch('/api/auth/csrf', { credentials: 'include', headers: { Accept: 'application/json' }, signal });
  const csrf = await csrfRes.json().catch(() => null) as
    { code?: number; data?: { token: string; headerName: string } } | null;
  if (!csrfRes.ok || csrf?.code !== 0 || !csrf.data) throw new Error('无法获取请求校验信息');
  const res = await fetch(path, {
    method: 'POST', credentials: 'include', signal,
    headers: { 'Content-Type': 'application/json', Accept: 'text/event-stream',
      [csrf.data.headerName]: csrf.data.token },
    body: JSON.stringify(body),
  });
  if (res.status === 401) window.dispatchEvent(new Event('studio-session-expired'));
  if (res.status === 403) window.dispatchEvent(new Event('studio-permissions-changed'));
  if (!res.ok || !res.body) {
    const raw = await res.text().catch(() => '');
    let detail = raw;
    try { detail = (JSON.parse(raw) as { message?: string }).message || raw; } catch { /* 原样 */ }
    throw new Error(`HTTP ${res.status}${detail ? '：' + detail : ''}`);
  }
  const reader = res.body.getReader(); const decoder = new TextDecoder();
  let buffer = ''; let result: T | undefined; let failure = '';
  const dispatch = (block: string) => {
    const data = block.split(/\r?\n/).filter(l => l.startsWith('data:'))
      .map(l => l.slice(5).replace(/^ /, '')).join('\n').trim();
    if (!data || data === '[DONE]') return;
    try {
      const ev = JSON.parse(data) as { type?: string; text?: string; result?: T };
      if (ev.type === 'progress' && ev.text) onProgress(ev.text);
      else if (ev.type === 'result') result = ev.result;
      else if (ev.type === 'error') failure = ev.text || '请求失败';
    } catch { /* 单事件失败不中断 */ }
  };
  for (;;) {
    const { done, value } = await reader.read();
    if (done) break;
    buffer += decoder.decode(value, { stream: true });
    let boundary: number;
    while ((boundary = buffer.search(/\r?\n\r?\n/)) >= 0) {
      const block = buffer.slice(0, boundary);
      buffer = buffer.slice(boundary).replace(/^\r?\n\r?\n/, '');
      if (block.trim()) dispatch(block);
    }
  }
  buffer += decoder.decode();
  if (buffer.trim()) dispatch(buffer);
  if (failure) throw new Error(failure);
  if (result === undefined) throw new Error('未收到结果（连接已结束），请重试');
  return result;
}
