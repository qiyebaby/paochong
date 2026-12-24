import { get, send } from './client';

export interface AiConfig {
  city: string; level: string; genderPref: string; ageRange: string;
  distMinKm: number; distMaxKm: number; paceMinS: number; paceMaxS: number;
  weeklyDays: number; longPref: boolean; timeSlots: string[]; running: boolean;
  autoActivity: boolean; autoClub: boolean; autoCheckin: boolean; autoPost: boolean;
  probability: number; dailyMax: number; signature: string | null;
}
export interface AiUserRow {
  id: string; nickname: string; username: string; runnerCode: string | null; avatar: string | null;
  city: string; level: string; providerCode: string; totalKm: number; recent30Km: number; clubCount: number;
  activityCount: number; lastActiveAt: string | null; running: boolean; createdAt: string; config: AiConfig;
}
export interface AiOverview {
  total: number; running: number; paused: number; todayActions: number;
  todayActivities: number; masterEnabled: boolean;
}
export interface AiLog { id: string; action: string; detail: string | null; createdAt: string }
export interface AiRunResult { users: number; activities: number; clubJoins: number; checkins: number; posts: number }

export const aiUserApi = {
  overview: () => get<AiOverview>('/admin/ai-users/overview'),
  cities: () => get<string[]>('/admin/ai-users/cities'),
  list: (params: Record<string, string>) =>
    get<{ records: AiUserRow[]; total: number }>('/admin/ai-users?' + new URLSearchParams(params)),
  create: (nickname: string, config: AiConfig, historyCount = 12) =>
    send<AiUserRow>('POST', '/admin/ai-users', { nickname, config, historyCount }),
  batch: (body: { count: number; cityMode: string; city?: string; levelWeights: Record<string, number>; slotMode: string; autoEnable: boolean; historyCount?: number; historyMin?: number; historyMax?: number }) =>
    send<{ created: number }>('POST', '/admin/ai-users/batch', body),
  update: (id: string, nickname: string, config: AiConfig) =>
    send<AiUserRow>('PUT', '/admin/ai-users/' + id, { nickname, config }),
  batchAction: (ids: string[], action: string) =>
    send<{ done: number }>('POST', '/admin/ai-users/batch-action', { ids, action }),
  logs: (id: string) => get<AiLog[]>('/admin/ai-users/' + id + '/logs?limit=80'),
  control: (enabled: boolean) => send<AiOverview>('POST', '/admin/ai-users/control', { enabled }),
  impersonate: (id: string) => send<{ token: string }>('POST', '/admin/ai-users/' + id + '/impersonate'),
  runOnce: () => send<AiRunResult>('POST', '/admin/ai-users/run-once?force=false'),
};
