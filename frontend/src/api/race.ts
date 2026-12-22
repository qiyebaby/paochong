import { get, send } from './client';

export interface Race {
  id: number; name: string; shortName?: string; edition?: string; raceDate?: string; startTime?: string;
  province?: string; city?: string; district?: string; countryRegion?: string;
  startPoint?: string; finishPoint?: string; events?: string; scale?: number;
  levelWa?: string; levelCaa?: string; status: string;
  registrationStart?: string; registrationEnd?: string; lotteryDate?: string; paymentDeadline?: string;
  entryFee?: string; officialWebsite?: string; registrationUrl?: string; routeMapUrl?: string;
  statusNote?: string; sourceUrl?: string; imageUrl?: string; landmark?: string; sourceVerifiedAt?: string; favorite: boolean;
}
export interface RaceAnnouncement {
  id: number; raceId: number; category: string; title: string; url?: string;
  sourceName?: string; publishedAt?: string; official: boolean;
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

export const raceApi = {
  board: (params: Record<string, string>) => {
    const q = new URLSearchParams(Object.entries(params).filter(([, v]) => v));
    return get<RaceBoard>('/races' + (q.toString() ? '?' + q.toString() : ''));
  },
  detail: (id: string) => get<{ race: Race; announcements: RaceAnnouncement[] }>('/races/' + id),
  my: () => get<MyRaces>('/races/my'),
  favorite: (id: number) => send<void>('POST', `/races/${id}/favorite`),
  unfavorite: (id: number) => send<void>('DELETE', `/races/${id}/favorite`),
  adminList: (keyword = '') => get<Race[]>('/admin/races' + (keyword ? '?keyword=' + encodeURIComponent(keyword) : '')),
  adminCreate: (data: Partial<Race> & Record<string, unknown>) => send<number>('POST', '/admin/races', data),
  adminUpdate: (id: number, data: Partial<Race> & Record<string, unknown>) => send<void>('PUT', `/admin/races/${id}`, data),
  adminDelete: (id: number) => send<void>('DELETE', `/admin/races/${id}`),
  adminAddAnnouncement: (id: number, data: Record<string, unknown>) => send<number>('POST', `/admin/races/${id}/announcements`, data),
  adminDeleteAnnouncement: (id: number) => send<void>('DELETE', `/admin/races/announcements/${id}`),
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
