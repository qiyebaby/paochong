import {get,http,send} from './client';
import type {ApiResponse} from '../types/api';
import type {Activity,ActivityInput,ActivityPage} from '../types/activity';
export const activityApi={
  async list(params:Record<string,unknown>){const response=await http.get<ApiResponse<ActivityPage>>('/activities',{params});if(response.data.code!==0)throw new Error(response.data.message);return response.data.data;},
  detail:(id:string)=>get<Activity>('/activities/'+id),
  create:(input:ActivityInput)=>send<Activity>('POST','/activities',input),
  update:(id:string,input:ActivityInput)=>send<Activity>('PUT','/activities/'+id,input),
  delete:(id:string,version:number)=>send<void>('DELETE','/activities/'+id,undefined,{params:{version}}),
};
