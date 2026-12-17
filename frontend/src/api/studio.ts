import { get } from './client';
import type { Health, Overview, SystemInfo } from '../types/api';
export const studioApi = {
  health: () => get<Health>('/health'),
  info: () => get<SystemInfo>('/system/info'),
  overview: (range: import('./analytics').AnalyticsRange = '30D') => get<Overview>('/dashboard/overview?range=' + range),
};
