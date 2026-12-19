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

export interface ClubEligibility {
  eligible:boolean;recentDistanceM:number;requiredDistanceM:number;windowDays:number;
  ownedClubCount:number;maxOwnedClubs:number;reason:string|null;
}
export interface ClubCard {
  id:string;clubCode:string;name:string;logo:string|null;description:string|null;region:string|null;
  clubType:string;joinType:string;announcement:string|null;ownerNickname:string;memberCount:number;
  weekDistanceM:number;monthDistanceM:number;totalDistanceM:number;monthAverageDistanceM:number;
  monthActiveMembers:number;myRole:string|null;joinStatus:string;joinedAt:string|null;createdAt:string;
}
export interface ClubPage {records:ClubCard[];total:number;page:number;pageSize:number;}
export interface MyClubs {created:ClubCard[];joined:ClubCard[];}
export interface ClubInput {
  name:string;logo:string|null;description:string|null;region:string|null;
  clubType:string;joinType:string;announcement:string|null;
}
export const clubManageApi={
  eligibility:()=>get<ClubEligibility>('/club/eligibility'),
  browse:(params:Record<string,string|number>)=>{
    const query=new URLSearchParams(Object.entries(params).filter(([,v])=>v!==''&&v!==undefined).map(([k,v])=>[k,String(v)]));
    return get<ClubPage>('/club/clubs?'+query.toString());
  },
  mine:()=>get<MyClubs>('/club/clubs/mine'),
  detail:(id:string)=>get<ClubCard>('/club/clubs/'+encodeURIComponent(id)),
  regions:()=>get<string[]>('/club/regions'),
  create:(input:ClubInput)=>send<ClubCard>('POST','/club/clubs',input),
  update:(id:string,input:ClubInput)=>send<ClubCard>('PUT','/club/clubs/'+encodeURIComponent(id),input),
};
export const clubTypeLabels:Record<string,string>={GENERAL:'综合跑团',COMPETITIVE:'竞技训练',BEGINNER:'新手友好',TRAIL:'越野跑团',CITY:'城市跑团'};
export const joinTypeLabels:Record<string,string>={PUBLIC:'公开加入',APPROVAL:'审核加入',INVITE:'邀请加入'};
export const roleLabels:Record<string,string>={OWNER:'团长',ADMIN:'副团长',MEMBER:'成员'};
