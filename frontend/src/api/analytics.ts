import {get} from './client';
import type {Activity} from '../types/activity';
export type AnalyticsRange='7D'|'30D'|'90D'|'MONTH'|'YEAR'|'ALL';
export interface RunningMetrics {runCount:number;distanceM:number|null;durationS:number|null;averagePaceSeconds:number|null;averageHeartRate:number|null;distanceSamples:number;durationSamples:number;paceSamples:number;heartRateSamples:number}
export interface TrendPoint {period:string;metrics:RunningMetrics}
export interface RunningOverview {range:AnalyticsRange;timezone:string;startDate:string;endDate:string;granularity:'DAY'|'MONTH';metrics:RunningMetrics;trend:TrendPoint[];sources:{providerCode:string;metrics:RunningMetrics}[];recentActivities:Activity[]}
export const analyticsApi={overview:(range:AnalyticsRange,provider?:string)=>get<RunningOverview>('/analytics/running-overview?'+new URLSearchParams({range,timezone:'Asia/Shanghai',...(provider?{provider}:{})}).toString())};
