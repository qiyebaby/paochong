import {get,send} from './client';
import type {Activity} from '../types/activity';
import type {ActivityRoute} from './activity-route';
import type {CorosDetail} from './coros-detail';
import type {ActivitySamples} from '../views/activities/overview-data';

export interface SharingSettings {
  shareActivity:boolean;shareDetail:boolean;shareHeartRate:boolean;
  shareRunningDynamics:boolean;shareGps:boolean;shareHistory:boolean;shareHistoryDays:number;homepageVisible:boolean;gpsDisplayMode?:'DEFAULT'|'ROUTE_ONLY'|'WITH_MAP';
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
  sharing:()=>get<SharingSettings>('/club/sharing'),
  updateSharing:(sharing:SharingSettings)=>send<SharingSettings>('PUT','/club/sharing',sharing),
};

export interface ClubEligibility {
  eligible:boolean;recentDistanceM:number;requiredDistanceM:number;windowDays:number;
  ownedClubCount:number;maxOwnedClubs:number;reason:string|null;
  hasCreatePermission:boolean;autoGrantEnabled:boolean;
  monthlySyncedDistanceM:number;autoGrantRequiredDistanceM:number;
}
export interface ClubCard {
  id:string;clubCode:string;name:string;logo:string|null;description:string|null;region:string|null;
  clubType:string;joinType:string;announcement:string|null;ownerNickname:string;ownerAvatar:string|null;memberCount:number;
  weekDistanceM:number;monthDistanceM:number;last30DistanceM:number;totalDistanceM:number;monthAverageDistanceM:number;
  monthActiveMembers:number;last30ActiveMembers:number;unreadCount:number;weekGoalDistanceM:number;myRole:string|null;joinStatus:string;joinedAt:string|null;createdAt:string;pinned:boolean;heatValue:number;
}
export interface ClubPage {records:ClubCard[];total:number;page:number;pageSize:number;}
export interface MyClubs {created:ClubCard[];joined:ClubCard[];}
export interface PlazaStats {clubCount:number;memberCount:number;}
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
  markRead:(id:string)=>send<boolean>('POST','/club/clubs/'+encodeURIComponent(id)+'/read',{}),
  regions:()=>get<string[]>('/club/regions'),
  plazaStats:()=>get<PlazaStats>('/club/plaza-stats'),
  create:(input:ClubInput)=>send<ClubCard>('POST','/club/clubs',input),
  update:(id:string,input:ClubInput)=>send<ClubCard>('PUT','/club/clubs/'+encodeURIComponent(id),input),
};
export const clubTypeLabels:Record<string,string>={GENERAL:'综合跑团',COMPETITIVE:'竞技训练',BEGINNER:'新手友好',TRAIL:'越野跑团',CITY:'城市跑团'};
export const joinTypeLabels:Record<string,string>={PUBLIC:'公开加入',APPROVAL:'审核加入',INVITE:'邀请加入'};
export const roleLabels:Record<string,string>={OWNER:'团长',ADMIN:'副团长',MEMBER:'成员'};

export interface JoinResult {status:string;message:string;}
export interface ClubMember {
  userId:string;nickname:string;avatar:string|null;runnerCode:string|null;role:string;
  last30DistanceM:number;monthDistanceM:number;totalDistanceM:number;joinedAt:string;self:boolean;
  homepageVisible:boolean;
}
export interface ClubVisibility {memberList:string;feed:string;leaderboard:string;compare:string;}
export interface ClubApplication {
  id:string;userId:string;nickname:string;avatar:string|null;runnerCode:string|null;
  last30DistanceM:number;totalDistanceM:number;message:string|null;status:string;createdAt:string;
}
export interface ClubInvitation {
  id:string;clubId:string;clubName:string;clubLogo:string|null;inviterNickname:string;
  status:string;expiresAt:string|null;createdAt:string;
}
export interface ClubOperationLog {
  id:string;operatorNickname:string;operationType:string;targetNickname:string|null;
  detail:string|null;createdAt:string;
}
export interface ClubNotification {type:string;title:string;detail:string;clubId:string|null;refId:string;createdAt:string;unread:boolean;link:string|null;}
export interface ClubNotificationCenter {pendingCount:number;unreadCount:number;invitations:ClubInvitation[];items:ClubNotification[];}
export const clubMemberApi={
  apply:(id:string,message:string)=>send<JoinResult>('POST','/club/clubs/'+encodeURIComponent(id)+'/apply',{message:message||null}),
  cancelApplication:(id:string)=>send<JoinResult>('POST','/club/clubs/'+encodeURIComponent(id)+'/cancel-application',{}),
  members:(id:string,keyword='')=>get<ClubMember[]>('/club/clubs/'+encodeURIComponent(id)+'/members'+(keyword?'?keyword='+encodeURIComponent(keyword):'')),
  applications:(id:string)=>get<ClubApplication[]>('/club/clubs/'+encodeURIComponent(id)+'/applications'),
  approve:(id:string,appId:string)=>send<JoinResult>('POST','/club/clubs/'+encodeURIComponent(id)+'/applications/'+encodeURIComponent(appId)+'/approve',{}),
  reject:(id:string,appId:string)=>send<JoinResult>('POST','/club/clubs/'+encodeURIComponent(id)+'/applications/'+encodeURIComponent(appId)+'/reject',{}),
  invite:(id:string,runnerCode:string)=>send<JoinResult>('POST','/club/clubs/'+encodeURIComponent(id)+'/invite',{runnerCode}),
  acceptInvitation:(id:string)=>send<JoinResult>('POST','/club/invitations/'+encodeURIComponent(id)+'/accept',{}),
  rejectInvitation:(id:string)=>send<JoinResult>('POST','/club/invitations/'+encodeURIComponent(id)+'/reject',{}),
  leave:(id:string)=>send<JoinResult>('POST','/club/clubs/'+encodeURIComponent(id)+'/leave',{}),
  dissolve:(id:string,confirmName:string)=>send<JoinResult>('POST','/club/clubs/'+encodeURIComponent(id)+'/dissolve',{confirmName}),
  remove:(id:string,userId:string)=>send<JoinResult>('POST','/club/clubs/'+encodeURIComponent(id)+'/members/'+encodeURIComponent(userId)+'/remove',{}),
  changeRole:(id:string,userId:string,role:string)=>send<JoinResult>('PUT','/club/clubs/'+encodeURIComponent(id)+'/members/'+encodeURIComponent(userId)+'/role',{role}),
  logs:(id:string)=>get<ClubOperationLog[]>('/club/clubs/'+encodeURIComponent(id)+'/logs'),
  notifications:()=>get<ClubNotificationCenter>('/club/notifications'),
  markNotificationsRead:()=>send<JoinResult>('POST','/club/notifications/read',{}),
  visibility:(id:string)=>get<ClubVisibility>('/club/clubs/'+encodeURIComponent(id)+'/visibility'),
  updateVisibility:(id:string,input:ClubVisibility)=>send<ClubVisibility>('PUT','/club/clubs/'+encodeURIComponent(id)+'/visibility',input),
};
export const operationLabels:Record<string,string>={CLUB_CREATED:'创建跑团',CLUB_UPDATED:'修改资料',MEMBER_JOINED:'公开加入',APPLICATION_SUBMITTED:'提交申请',APPLICATION_CANCELLED:'撤回申请',APPLICATION_APPROVED:'同意申请',APPLICATION_REJECTED:'拒绝申请',INVITATION_SENT:'发出邀请',INVITATION_ACCEPTED:'接受邀请',INVITATION_REJECTED:'拒绝邀请',MEMBER_LEFT:'退出跑团',MEMBER_REMOVED:'移除成员',ROLE_CHANGED:'角色变更',VISIBILITY_UPDATED:'修改可见范围',ADMIN_CLUB_PINNED:'管理员置顶',ADMIN_CLUB_UNPINNED:'管理员取消置顶',ADMIN_CLUB_HEAT:'管理员设置热度',ADMIN_CLUB_DISSOLVED:'管理员解散跑团'};

export interface ClubFeedItem {
  activityId:string;userId:string;nickname:string;avatar:string|null;runnerCode:string|null;
  activityName:string;sportType:string;startTime:string;distanceM:number|null;durationS:number|null;
  averageHeartRate:number|null;averageCadence:number|null;self:boolean;hidden:boolean;
  detailAvailable:boolean;gpsShared:boolean;
}
export interface ClubFeedPage {records:ClubFeedItem[];total:number;page:number;pageSize:number;}
export interface ClubActivityDetail {
  activityId:string;userId:string;nickname:string;avatar:string|null;activityName:string;sportType:string;
  startTime:string;distanceM:number|null;durationS:number|null;movingDurationS:number|null;
  averageHeartRate:number|null;maxHeartRate:number|null;averageCadence:number|null;
  totalAscent:number|null;calories:number|null;vo2max:number|null;self:boolean;hidden:boolean;
  gpsShared:boolean;routeSegments:{latitude:number;longitude:number}[][];
}
export const clubActivityApi={
  feed:(id:string,page=1,pageSize=20)=>get<ClubFeedPage>('/club/clubs/'+encodeURIComponent(id)+'/activities?page='+page+'&pageSize='+pageSize),
  detail:(id:string,activityId:string)=>get<ClubActivityDetail>('/club/clubs/'+encodeURIComponent(id)+'/activities/'+encodeURIComponent(activityId)),
  setHidden:(activityId:string,hidden:boolean)=>send<{activityId:string;hidden:boolean;message:string}>('PUT','/club/activities/'+encodeURIComponent(activityId)+'/visibility',{hidden}),
};

export interface ClubRankRow {
  rank:number;userId:string;nickname:string;avatar:string|null;runnerCode:string|null;
  role:string;self:boolean;runCount:number;totalDistanceM:number;
  totalDurationS:number|null;averagePaceSeconds:number|null;longestDistanceM:number|null;
}
export interface ClubLeaderboard {period:string;metric:string;from:string|null;to:string|null;rows:ClubRankRow[];}
export interface ClubActivityOption {activityId:string;label:string;startTime:string;distanceM:number|null;}
export interface ClubComparePerson {
  userId:string;nickname:string;avatar:string|null;runnerCode:string|null;self:boolean;
  activityId:string|null;activityLabel:string|null;
  runCount:number;totalDistanceM:number|null;averageDistanceM:number|null;
  averagePaceSeconds:number|null;averageHeartRate:number|null;averagePowerW:number|null;
  averageCadence:number|null;vo2max:number|null;longestDistanceM:number|null;
  best5kSeconds:number|null;best10kSeconds:number|null;bestHalfSeconds:number|null;bestFullSeconds:number|null;
  totalDurationS:number|null;totalAscentM:number|null;calories:number|null;
  availableActivities:ClubActivityOption[];
}
export interface ClubCompareResult {type:string;from:string|null;to:string|null;persons:ClubComparePerson[];}
export interface ClubCompareInput {
  userIds:string[];type:string;startDate:string|null;endDate:string|null;
  activityIds:Record<string,string>;
}
export const clubStatsApi={
  leaderboard:(id:string,period:string,metric:string)=>get<ClubLeaderboard>(
    '/club/clubs/'+encodeURIComponent(id)+'/leaderboard?period='+period+'&metric='+metric),
  compare:(id:string,input:ClubCompareInput)=>send<ClubCompareResult>(
    'POST','/club/clubs/'+encodeURIComponent(id)+'/compare',input),
};

export interface RunnerFriend {
  userId:string;nickname:string;avatar:string|null;runnerCode:string;
  signature:string|null;city:string|null;last30DistanceM:number;totalDistanceM:number;
  clubCount:number;relation:'SELF'|'FRIEND'|'PENDING_OUT'|'PENDING_IN'|'NONE';
  requestId:string|null;since:string|null;homepageVisible:boolean;
}
export interface RunnerFriendPage {records:RunnerFriend[];total:number;page:number;pageSize:number;}
export interface FriendHomepage {
  userId:string;nickname:string;avatar:string|null;runnerCode:string;signature:string|null;
  city:string|null;shared:boolean;detailShared:boolean;relation:string;last30DistanceM:number|null;
  totalDistanceM:number|null;runCount:number;clubCount:number;historyDays:number;
  recent:{activityId:string;name:string;sportType:string;startTime:string;distanceM:number|null;
    durationS:number|null;averageHeartRate:number|null;averageCadence:number|null;trainingLabel:string|null}[];
  recentTotal:number;page:number;pageSize:number;
}
export const friendApi={
  list:(keyword='',page=1,pageSize=10)=>get<RunnerFriendPage>('/club/friends?keyword='+encodeURIComponent(keyword)+'&page='+page+'&pageSize='+pageSize),
  search:(keyword:string)=>get<RunnerFriend[]>('/club/friends/search?keyword='+encodeURIComponent(keyword)),
  incoming:()=>get<RunnerFriend[]>('/club/friends/requests/incoming'),
  incomingCount:()=>get<number>('/club/friends/requests/incoming/count'),
  request:(userId:string)=>send<JoinResult>('POST','/club/friends/'+encodeURIComponent(userId)+'/request',{}),
  accept:(id:string)=>send<JoinResult>('POST','/club/friends/requests/'+encodeURIComponent(id)+'/accept',{}),
  reject:(id:string)=>send<JoinResult>('POST','/club/friends/requests/'+encodeURIComponent(id)+'/reject',{}),
  cancel:(userId:string)=>send<JoinResult>('DELETE','/club/friends/'+encodeURIComponent(userId)+'/request'),
  remove:(userId:string)=>send<JoinResult>('DELETE','/club/friends/'+encodeURIComponent(userId)),
  homepage:(userId:string,page=1,pageSize=10)=>get<FriendHomepage>('/club/friends/'+encodeURIComponent(userId)+'/homepage?page='+page+'&pageSize='+pageSize),
};

/** 跑友共享运动详情：与本人详情同形状，后端已按共享设置脱敏。 */
export interface SharedFullDetail{
  ownerUserId:string;ownerNickname:string;ownerAvatar:string|null;self:boolean;
  sharing:{detail:boolean;heartRate:boolean;dynamics:boolean;gps:boolean;gpsDisplayMode?:string};
  activity:Activity;providerDetail:CorosDetail|null;
  route:ActivityRoute;samples:ActivitySamples|null;
  ownerMaxHeartRate:number|null;ownerRestingHeartRate:number|null;heartRateZones:import('./hrzones').HeartRateZones|null;
}
export const sharedDetailApi={
  full:(userId:string,activityId:string)=>get<SharedFullDetail>(
    '/club/friends/'+encodeURIComponent(userId)+'/activities/'+encodeURIComponent(activityId)+'/full'),
};
