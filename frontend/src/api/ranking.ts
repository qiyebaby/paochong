import {get} from './client';

export interface GlobalRankRow{
 rank:number;userId:string;nickname:string;avatar:string|null;runnerCode:string|null;self:boolean;
 runCount:number;totalDistanceM:number;averagePaceSeconds:number|null;
 longestDistanceM:number|null;bestSeconds:number|null;rankChange:number|null;
}
export interface GlobalMyRank{
 nickname:string;avatar:string|null;rank:number|null;runCount:number;
 totalDistanceM:number;bestSeconds:number|null;gapDistanceM:number|null;gapSeconds:number|null;
}
export interface GlobalBoard{
 board:string;from:string|null;to:string|null;updatedAt:string;
 participantCount:number;rows:GlobalRankRow[];mine:GlobalMyRank;
}
export interface RunnerProfileActivity{
 activityId:string;activityName:string;sportType:string;startTime:string;
 distanceM:number|null;durationS:number|null;averageHeartRate:number|null;
 averageCadence:number|null;hidden:boolean;detailAvailable:boolean;
}
export interface RunnerProfile{
 userId:string;nickname:string;avatar:string|null;runnerCode:string|null;signature:string|null;
 self:boolean;shareActivity:boolean;detailAvailable:boolean;
 last30DistanceM:number|null;totalDistanceM:number|null;runCount:number|null;
 activities:RunnerProfileActivity[];
}
export interface RunnerActivityDetail{
 activityId:string;userId:string;nickname:string;avatar:string|null;activityName:string;sportType:string;
 startTime:string;distanceM:number|null;durationS:number|null;movingDurationS:number|null;
 averageHeartRate:number|null;maxHeartRate:number|null;averageCadence:number|null;
 totalAscent:number|null;calories:number|null;vo2max:number|null;gpsShared:boolean;
 routeSegments:{latitude:number;longitude:number}[][];
}
export const rankingApi={
 board:(board:string)=>get<GlobalBoard>('/ranking?board='+encodeURIComponent(board)),
 profile:(userId:string)=>get<RunnerProfile>('/ranking/users/'+encodeURIComponent(userId)),
 activityDetail:(userId:string,activityId:string)=>get<RunnerActivityDetail>(
  '/ranking/users/'+encodeURIComponent(userId)+'/activities/'+encodeURIComponent(activityId)),
};
