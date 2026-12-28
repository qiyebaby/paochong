import {get,http,send} from './client';
import type {ApiResponse} from '../types/api';
import type {Activity,ActivityInput,ActivityPage} from '../types/activity';
export const activityApi={
  async list(params:Record<string,unknown>){const response=await http.get<ApiResponse<ActivityPage>>('/activities',{params});if(response.data.code!==0)throw new Error(response.data.message);return response.data.data;},
  detail:(id:string)=>get<Activity>('/activities/'+id),
  create:(input:ActivityInput)=>send<Activity>('POST','/activities',input),
  update:(id:string,input:ActivityInput)=>send<Activity>('PUT','/activities/'+id,input),
  delete:(id:string,version:number)=>send<void>('DELETE','/activities/'+id,undefined,{params:{version}}),
  // 赛事标注：存量补匹配 / 手动标注下拉 / 手动标注 / 取消标注（接口在 /api/activities/** 下，running:access 即可）
  raceRescan:()=>send<{scanned:number;matched:number;newlyTagged:number}>('POST','/activities/race-match/rescan'),
  raceOptions:(keyword:string,activityId?:string)=>get<RaceOption[]>('/activities/race-options?keyword='+encodeURIComponent(keyword)+(activityId?'&activityId='+activityId:'')),
  raceTagEligibility:(id:string)=>get<{eligible:boolean;category?:string|null;city?:string|null;options:RaceOption[]}>('/activities/'+id+'/race-tag-eligibility'),
  raceTag:(id:string,raceEventId:number)=>send<void>('PUT','/activities/'+id+'/race-match',{raceEventId}),
  raceDismiss:(id:string)=>send<void>('DELETE','/activities/'+id+'/race-match'),
};
export interface RaceOption { id:number;name:string;shortName?:string|null;raceDate?:string|null;city?:string|null;events?:string|null;categories:{label:string;distanceM:number}[];derivedCategory?:string|null }
