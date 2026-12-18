import {get,send} from './client';
export interface UserProfile {userId:string;nickname:string;avatar:string|null;age:number|null;weightKg:number|null;signature:string|null;maxHeartRate:number|null;restingHeartRate:number|null;version:number;missingFields:string[];sources:Record<string,string>;syncing:boolean;gender?:'MALE'|'FEMALE'|null}
export interface ProfileInput {nickname:string;avatar:string|null;age:number|null;weightKg:number|null;signature:string|null;maxHeartRate:number|null;restingHeartRate:number|null;version:number;fields:string[]}
export const profileApi={get:()=>get<UserProfile>('/profile'),save:(input:ProfileInput)=>send<UserProfile>('PUT','/profile',input),reminder:()=>send<{show:boolean}>('POST','/profile/reminder')};
