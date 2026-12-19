import {get,send} from './client';

export interface SharingSettings {
  shareActivity:boolean;shareDetail:boolean;shareHeartRate:boolean;
  shareRunningDynamics:boolean;shareGps:boolean;shareHistory:boolean;
}
export interface MyRunner {
  userId:string;nickname:string;avatar:string|null;runnerCode:string;
  last30DistanceM:number;totalDistanceM:number;
  joinedClubCount:number;createdClubCount:number;sharing:SharingSettings;
}
export interface RunnerSearchResult {
  userId:string;nickname:string;avatar:string|null;runnerCode:string;
  last30DistanceM:number;clubCount:number;self:boolean;
}
export const clubApi={
  me:()=>get<MyRunner>('/club/me'),
  search:(keyword:string)=>get<RunnerSearchResult[]>('/club/runners/search?keyword='+encodeURIComponent(keyword)),
  updateSharing:(sharing:SharingSettings)=>send<SharingSettings>('PUT','/club/sharing',sharing),
};
