import { get, send } from './client';
import type { Health, Overview, RunningGoals, SystemInfo } from '../types/api';
export const studioApi = {
  health: () => get<Health>('/health'),
  info: () => get<SystemInfo>('/system/info'),
  overview: (range: import('./analytics').AnalyticsRange = '30D') => get<Overview>('/dashboard/overview?range=' + range),
  updateGoals: (goals:{weekGoalKm:number|null;monthGoalKm:number|null;yearGoalKm:number|null}) => send<RunningGoals>('PUT','/dashboard/goals',goals),
};
