import {get,send} from './client';
export interface MapSettings {enabled:boolean;configured:boolean;keyMasked:string;securityConfigured:boolean;revision:number;updatedAt:string|null}
export type MapDisplayMode='SIMPLE'|'STANDARD'|'AUTO'|'DARK'|'ROUTE_ONLY';
export interface MapDisplay {mode:MapDisplayMode;revision:number;updatedAt:string|null}
export interface RouteDownloads {autoEnabled:boolean;dailyLimit:number;revision:number;updatedAt:string|null}
export interface MapRuntime {provider:'AMAP';enabled:boolean;apiKey:string;serviceHost:string;revision:number;message:string;displayMode?:MapDisplayMode;autoDownloadEnabled?:boolean;dailyDownloadLimit?:number}
export interface MapVerification {reachable:boolean;authorized:boolean;message:string}
export const settingsApi={maps:()=>get<MapSettings>('/admin/settings/maps'),saveMaps:(body:{enabled:boolean;apiKey:string;securityCode:string;revision:number})=>send<MapSettings>('PUT','/admin/settings/maps',body),verifyMaps:()=>send<MapVerification>('POST','/admin/settings/maps/verify',undefined,{timeout:25000}),display:()=>get<MapDisplay>('/admin/settings/activity-map'),saveDisplay:(mode:MapDisplayMode,revision:number)=>send<MapDisplay>('PUT','/admin/settings/activity-map',{mode,revision}),downloads:()=>get<RouteDownloads>('/admin/settings/activity-download'),saveDownloads:(autoEnabled:boolean,dailyLimit:number,revision:number)=>send<RouteDownloads>('PUT','/admin/settings/activity-download',{autoEnabled,dailyLimit,revision})};
let runtime:MapRuntime|undefined;let readAt=0;let pending:Promise<MapRuntime>|undefined;
export function mapRuntime(force=false):Promise<MapRuntime>{if(!force&&runtime&&Date.now()-readAt<15000)return Promise.resolve(runtime);if(pending)return pending;const task=get<MapRuntime>('/maps/config').then(value=>{runtime=value;readAt=Date.now();return value;});pending=task;void task.then(()=>{pending=undefined;},()=>{pending=undefined;});return task;}
