import { get, send } from './client';

/** AI 赛事助手：模型配置 + 智能检索/数据补全/AI 对话。检索与模型调用耗时长，统一 960 秒超时（中转站较慢，模型默认等待 900 秒）。 */
const AI_TIMEOUT = 960000;

export type AiModelFormat = 'OPENAI' | 'RESPONSES' | 'ANTHROPIC';

export interface AiModelSettings {
  format: AiModelFormat; baseUrl: string; configured: boolean; model: string;
  timeoutSeconds: number; maxRetries: number; temperature: number; userAgent: string;
  revision: number; updatedAt: string | null;
}
export interface AiModelSettingsInput {
  format: AiModelFormat; baseUrl: string; apiKey: string; clearKey?: boolean; model: string;
  timeoutSeconds: number; maxRetries: number; temperature: number; userAgent: string; revision: number;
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
  seriesKey?: AiRaceFieldValue;
  [key: string]: AiRaceFieldValue;
}
export interface AiFieldSource { sourceUrl?: string | null; confidence?: number | string | null }
export interface AiSearchRace {
  fields: AiRaceFields;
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
}
export interface AiCompleteResult {
  proposalToken: string; raceId: number; message: string;
  sources: AiRaceSource[]; rows: AiProposalRow[];
}
export interface AiApplyResult { raceId: number; appliedFields: string[]; alreadyApplied: boolean }
export interface AiCreateResult { raceId: number; duplicate: boolean }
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
  { key: 'courseIntro', label: '赛道介绍' }, { key: 'elevationGain', label: '累计爬升' },
  { key: 'cutoffTime', label: '关门时间' }, { key: 'seriesKey', label: '系列标识' },
];
export const aiRaceFieldLabel = (key: string) =>
  AI_RACE_FIELDS.find(f => f.key === key)?.label ?? key;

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
  search: (prompt: string, model?: string) =>
    send<AiSearchResult>('POST', '/admin/ai-race/search', { prompt, model: model || undefined }, { timeout: AI_TIMEOUT }),
  complete: (raceId: number, model?: string) =>
    send<AiCompleteResult>('POST', '/admin/ai-race/complete', { raceId, model: model || undefined }, { timeout: AI_TIMEOUT }),
  apply: (proposalToken: string, fields: string[]) =>
    send<AiApplyResult>('POST', '/admin/ai-race/apply', { proposalToken, fields }, { timeout: AI_TIMEOUT }),
  create: (fields: AiRaceFields) =>
    send<AiCreateResult>('POST', '/admin/ai-race/create', { fields }, { timeout: AI_TIMEOUT }),
  chat: (messages: AiChatMessage[], model?: string) =>
    send<AiChatResult>('POST', '/admin/ai-race/chat', { messages, model: model || undefined }, { timeout: AI_TIMEOUT }),
  logs: (limit = 20) => get<AiRaceLog[]>('/admin/ai-race/logs?limit=' + limit),
};
