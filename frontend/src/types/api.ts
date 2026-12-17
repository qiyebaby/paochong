export interface ApiResponse<T> { code: number; message: string; data: T; traceId: string; timestamp: string }
export interface SystemInfo { name: string; version: string; batch: string; databaseEngine: string; databaseVersion: string; databaseMode: string; javaVersion: string; schemaVersion: number; profile: string; externalServices: string[] }
export interface Health { status: string; database: string; service: string; version: string }
export interface Overview {
 current: import('../api/analytics').RunningOverview;
 lifetime: import('../api/analytics').RunningMetrics;
 month: import('../api/analytics').RunningMetrics;
 recentWeek: import('../api/analytics').RunningMetrics;
}
