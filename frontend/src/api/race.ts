import { get, send } from './client';

export interface Race {
  id: number; name: string; shortName?: string; edition?: string; raceDate?: string; startTime?: string;
  province?: string; city?: string; district?: string; countryRegion?: string;
  startPoint?: string; finishPoint?: string; events?: string; scale?: number;
  levelWa?: string; levelCaa?: string; status: string;
  registrationStart?: string; registrationEnd?: string; lotteryDate?: string; paymentDeadline?: string;
  entryFee?: string; officialWebsite?: string; registrationUrl?: string; routeMapUrl?: string;
  routePageUrl?: string; routeDescription?: string; fullRouteTrackUrl?: string; halfRouteTrackUrl?: string;
  statusNote?: string; sourceUrl?: string; imageUrl?: string; landmark?: string; sourceVerifiedAt?: string; favorite: boolean;
  courseIntro?: string; intro?: string; elevationGain?: string; cutoffTime?: string; hasRoute?: boolean; seriesKey?: string;
}
export interface RaceAnnouncement {
  id: number; raceId: number; category: string; title: string; url?: string;
  sourceName?: string; publishedAt?: string; official: boolean;
}
export interface RaceEdition {
  id: number; year: number; name: string; raceDate?: string;
  sampleCount: number; hasOfficial: boolean; label: string; current: boolean;
}
export interface RaceBoard {
  races: Race[]; provinces: string[]; monthCount: number; upcomingCount: number;
  yearCount: number; finishedCount: number; updatedAt?: string;
}
export interface RaceReminder { raceId: number; raceName: string; type: string; dueDate: string; daysLeft: number }
export interface RaceSyncLog {
  id: number; triggeredAt: string; triggerType: 'MANUAL' | 'WEEKLY';
  checkedCount: number; reachableCount: number; statusChanges: number; message?: string;
}
export interface MyRaces { favorites: Race[]; reminders: RaceReminder[] }
export interface RaceSearchResult {
  fields: Record<string, string>;
  sources: { title: string; url: string; host: string; official: boolean }[];
  candidates?: { title: string; url: string; host: string; official: boolean }[];
  engines?: { engine: string; state: string; detail: string }[];
  message: string; verifiedAt: string; note?: string;
}

export const raceApi = {
  board: (params: Record<string, string>) => {
    const q = new URLSearchParams(Object.entries(params).filter(([, v]) => v));
    return get<RaceBoard>('/races' + (q.toString() ? '?' + q.toString() : ''));
  },
  detail: (id: string) => get<{ race: Race; announcements: RaceAnnouncement[]; editions: RaceEdition[] }>('/races/' + id),
  my: () => get<MyRaces>('/races/my'),
  favorite: (id: number) => send<void>('POST', `/races/${id}/favorite`),
  unfavorite: (id: number) => send<void>('DELETE', `/races/${id}/favorite`),
  adminList: (keyword = '') => get<Race[]>('/admin/races' + (keyword ? '?keyword=' + encodeURIComponent(keyword) : '')),
  adminCreate: (data: Partial<Race> & Record<string, unknown>) => send<number>('POST', '/admin/races', data),
  adminUpdate: (id: number, data: Partial<Race> & Record<string, unknown>) => send<void>('PUT', `/admin/races/${id}`, data),
  adminDelete: (id: number) => send<void>('DELETE', `/admin/races/${id}`),
  adminAddAnnouncement: (id: number, data: Record<string, unknown>) => send<number>('POST', `/admin/races/${id}/announcements`, data),
  adminDeleteAnnouncement: (id: number) => send<void>('DELETE', `/admin/races/announcements/${id}`),
  // 检索检查优先 AI 自带联网（模型等待最长 900 秒），前端超时与 AI 助手一致。
  adminSearch: (data: { name: string; city?: string; province?: string; year?: number; anchorDate?: string; knownRaceDates?: string[] }) =>
    send<RaceSearchResult>('POST', '/admin/races/search', data, { timeout: 960000 }),
  adminSync: () => send<RaceSyncLog>('POST', '/admin/races/sync'),
  adminSyncLogs: (limit = 20) => get<RaceSyncLog[]>('/admin/races/sync-logs?limit=' + limit),
};

export const statusColor: Record<string, string> = {
  '报名中': 'green', '未开始': 'blue', '抽签中': 'orange', '待缴费': 'orange',
  '已截止': 'default', '已完赛': 'default', '延期': 'red', '取消': 'red', '待官方确认': 'gold',
};
export function weekday(date?: string): string {
  if (!date) return '';
  return '周' + '日一二三四五六'[new Date(date + 'T00:00:00').getDay()];
}

export interface RaceRouteCandidate { activityId: string; startTime: string; distanceM?: number; category?: string; hasRoute?: boolean }
export interface RaceRouteSplit {
  km: number; cumulativeKm: number;
  altitudeM?: number | null; ascentM?: number | null; descentM?: number | null;
  gradePercent?: number | null; paceAdviceSeconds?: number | null;
}
export interface RaceMeasuredSummary {
  sampleCount: number; avgDistanceKm?: number | null; avgAscentM?: number | null;
  avgDescentM?: number | null; avgMaxAltitudeM?: number | null; avgMinAltitudeM?: number | null;
  avgGradePercent?: number | null; maxGradePercent?: number | null;
}
export interface RaceRouteCategory {
  category: string; distanceM: number; sampleCount: number;
  points: [number, number][]; officialImageUrl?: string;
  myCandidates: RaceRouteCandidate[];
  myShare?: { id: number; activityId: string; status: string } | null;
  splits?: RaceRouteSplit[]; elevationProfile?: [number, number][]; hasElevation?: boolean;
  measuredSummary?: RaceMeasuredSummary | null;
}
export interface RaceRouteView { raceId: number; categories: RaceRouteCategory[] }
export interface RaceRouteReview {
  id: number; raceId: number; raceName: string; category: string; source: string;
  userNickname?: string; pointCount: number; distanceM?: number; status: string;
  createdAt?: string; points: [number, number][];
}
export interface RaceRouteAdmin {
  categories: string[]; officialImages: Record<string, string>;
  samples: { id: number; category: string; source: string; userNickname?: string;
    pointCount: number; distanceM?: number; status: string; createdAt?: string }[];
  myCandidates: RaceRouteCandidate[]; candidateCategories: Record<string, string>;
}

export const raceRouteApi = {
  view: (raceId: number) => get<RaceRouteView>(`/races/${raceId}/route`),
  share: (raceId: number, activityId: string) => send<number>('POST', `/races/${raceId}/route/share`, { activityId }),
  withdraw: (raceId: number, sampleId: number) => send<void>('DELETE', `/races/${raceId}/route/share/${sampleId}`),
  adminView: (raceId: number) => get<RaceRouteAdmin>(`/admin/races/${raceId}/route`),
  adminSetOfficial: (raceId: number, category: string, imageUrl: string) =>
    send<void>('POST', `/admin/races/${raceId}/route/official`, { category, imageUrl }),
  adminDeleteOfficial: (raceId: number, category: string) =>
    send<void>('DELETE', `/admin/races/${raceId}/route/official?category=${encodeURIComponent(category)}`),
  adminUploadSample: (raceId: number, category: string, file: File) => {
    const form = new FormData();
    form.append('category', category);
    form.append('file', file);
    return send<number>('POST', `/admin/races/${raceId}/route/sample`, form, { timeout: 60000 });
  },
  adminSampleFromActivity: (raceId: number, category: string, activityId: string) =>
    send<number>('POST', `/admin/races/${raceId}/route/sample/from-activity`, { category, activityId }),
  adminReviews: (status: string, page: number, size: number) =>
    get<{ items: RaceRouteReview[]; total: number; page: number; size: number }>(
      `/admin/races/route/reviews?status=${status}&page=${page}&size=${size}`),
  adminReview: (sampleId: number, approve: boolean) =>
    send<void>('POST', `/admin/races/route/reviews/${sampleId}`, { approve }),
  adminDeleteSample: (sampleId: number) => send<void>('DELETE', `/admin/races/route/samples/${sampleId}`),
};
