import {get,send} from './client';
export interface AdminUser{id:string;username:string;nickname:string;role:'ADMIN'|'USER';enabled:boolean;version:number;permissionsCustom:boolean;permissions:string[];createdAt:string;lastLoginAt:string|null}
export interface AdminRole{code:'ADMIN'|'USER';name:string;permissions:string[];available:Record<string,string>}
export interface PlatformPolicy{code:string;name:string;enabled:boolean;version:number;integrated:boolean;description:string}
export const adminApi={users:(page=1,pageSize=10,keyword='',role?:string,enabled?:boolean,userType?:string,sort?:string)=>get<{records:AdminUser[];total:number}>('/admin/users?'+new URLSearchParams({page:String(page),pageSize:String(pageSize),keyword,...(role?{role}:{}),...(enabled!==undefined?{enabled:String(enabled)}:{}),...(userType?{userType}:{}),...(sort?{sort}:{})})),impersonateUser:(id:string)=>send<{token:string}>('POST','/admin/users/'+id+'/impersonate'),updateUser:(id:string,body:{nickname:string;role:string;enabled:boolean;version:number;permissions:string[]|null})=>send<void>('PUT','/admin/users/'+id,body),roles:()=>get<AdminRole[]>('/admin/roles'),updateRole:(role:string,permissions:string[])=>send<void>('PUT','/admin/roles/'+role,{permissions}),platforms:()=>get<PlatformPolicy[]>('/admin/platforms'),platform:(code:string,enabled:boolean,version:number)=>send<void>('PUT','/admin/platforms/'+code,{enabled,version}),userPlatforms:()=>get<PlatformPolicy[]>('/platforms')};

export interface AdminClub{id:string;clubCode:string;name:string;logo:string|null;description:string|null;region:string|null;clubType:string;joinType:string;announcement:string|null;ownerId:string;ownerNickname:string;ownerUsername:string;memberCount:number;status:string;pinned:boolean;heatValue:number;createdAt:string;updatedAt:string}
export interface AdminClubMember{userId:string;username:string;nickname:string;avatar:string|null;runnerCode:string|null;role:string;status:string;ai:boolean;joinedAt:string|null}
export interface AdminClubDetail{club:AdminClub;members:AdminClubMember[]}
export const adminClubApi={
  list:(page=1,pageSize=10,keyword='',status?:string,pinned?:boolean,sort?:string)=>get<{records:AdminClub[];total:number;page:number;pageSize:number}>('/admin/clubs?'+new URLSearchParams({page:String(page),pageSize:String(pageSize),keyword,...(status?{status}:{}),...(pinned!==undefined?{pinned:String(pinned)}:{}),...(sort?{sort}:{})})),
  detail:(id:string)=>get<AdminClubDetail>('/admin/clubs/'+encodeURIComponent(id)),
  pin:(id:string,pinned:boolean)=>send<AdminClub>('PUT','/admin/clubs/'+encodeURIComponent(id)+'/pin',{pinned}),
  heat:(id:string,heatValue:number)=>send<AdminClub>('PUT','/admin/clubs/'+encodeURIComponent(id)+'/heat',{heatValue}),
  dissolve:(id:string,confirmName:string)=>send<{status:string;message:string}>('POST','/admin/clubs/'+encodeURIComponent(id)+'/dissolve',{confirmName}),
};
