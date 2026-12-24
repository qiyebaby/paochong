export interface ApiResponse<T> { code: number; message: string; data: T; traceId: string; timestamp: string }
export interface SystemInfo { name: string; version: string; batch: string; databaseEngine: string; databaseVersion: string; databaseMode: string; javaVersion: string; schemaVersion: number; profile: string; externalServices: string[] }
export interface Health { status: string; database: string; service: string; version: string }
export interface RunningGoals { weekGoalKm:number|null; monthGoalKm:number|null; yearGoalKm:number|null; weekDoneKm:number; monthDoneKm:number; yearDoneKm:number; }
export interface Overview {
 current: import('../api/analytics').RunningOverview;
 lifetime: import('../api/analytics').RunningMetrics;
 month: import('../api/analytics').RunningMetrics;
 recentWeek: import('../api/analytics').RunningMetrics;
 week: import('../api/analytics').RunningMetrics;
 lastMonth: import('../api/analytics').RunningMetrics;
 streakDays: number;
 weeklyTrend: import('../api/analytics').TrendPoint[];
 duplicates: {startTime:string;records:import('./activity').Activity[]}[];
 goals: RunningGoals;
}
