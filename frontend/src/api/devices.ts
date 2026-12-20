import { get,send,http } from './client';
import type { ApiResponse } from '../types/api';
import type { Authorization,AutoSyncResult,DeviceConfig,DeviceInput,DevicePage,LogPage,Provider,SyncCheck } from '../types/device';
export const deviceApi={
  providers:()=>get<Provider[]>('/devices/providers'),
  async list(params:Record<string,unknown>){const response=await http.get<ApiResponse<DevicePage>>('/devices',{params});if(response.data.code!==0)throw new Error(response.data.message);return response.data.data;},
  detail:(id:string)=>get<DeviceConfig>('/devices/'+id),
  authorization:(id:string)=>get<Authorization>('/devices/'+id+'/authorization'),
  create:(input:DeviceInput)=>send<DeviceConfig>('POST','/devices',input),
  update:(id:string,input:Omit<DeviceInput,'providerCode'> & {version:number})=>send<DeviceConfig>('PUT','/devices/'+id,input),
  delete:(id:string,version:number)=>send<void>('DELETE','/devices/'+id,undefined,{params:{version}}),
  check:(id:string)=>send<SyncCheck>('POST','/devices/'+id+'/sync-check',undefined,{headers:{'Idempotency-Key':crypto.randomUUID()}}),
  async logs(params:Record<string,unknown>){const response=await http.get<ApiResponse<LogPage>>('/device-sync-logs',{params});if(response.data.code!==0)throw new Error(response.data.message);return response.data.data;},
  deviceLogs:(id:string)=>get<LogPage>('/devices/'+id+'/sync-logs'),
  syncedCount:(id:string)=>get<{providerCode:string;displayName:string;activityCount:number}>('/devices/'+id+'/synced-count'),
  purgeSynced:(id:string)=>send<{deletedCount:number}>('DELETE','/devices/'+id+'/synced-data'),
  autoSync:()=>send<AutoSyncResult>('POST','/devices/auto-sync'),
  autoSyncStatus:()=>get<AutoSyncResult>('/devices/auto-sync'),
};
