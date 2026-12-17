import {get,send} from './client';
export interface CorosLogin {sessionId:string;status:string;loginUrl:string|null;expiresAt:string;intervalSeconds:number;message:string}
export interface CorosRead {snapshotId:string;tool:string;rawResult:unknown;mappingStatus:string;importedCount:number;message:string}
export interface CorosSnapshotSummary {id:string;tool:string;mappingStatus:string;capturedAt:string}
interface CorosSnapshot extends CorosSnapshotSummary {arguments:string;response:string}
export interface CorosDraft {externalActivityId:string;sportType:string;activityName:string;startTime:string;distanceM:number|null;durationS:number|null;averageHeartRate:number|null;maxHeartRate:number|null;averageCadence:number|null;totalAscent:number|null;calories:number|null}
export interface CorosPreview {snapshotId:string;status:string;received:number;ready:number;existing:number;records:CorosDraft[];issues:{row:number;message:string}[]}
export interface CorosImported {snapshotId:string;status:string;received:number;created:number;existing:number;rejected:number;createdIds:string[]}
const remoteRequest={timeout:120000};
export const corosApi={
  start:(id:string,region:string)=>send<CorosLogin>('POST','/devices/'+id+'/coros/authorize',{region},remoteRequest),
  status:(id:string,session:string)=>get<CorosLogin>('/devices/'+id+'/coros/authorize/'+session),
  finish:(id:string,session:string)=>send<CorosLogin>('POST','/devices/'+id+'/coros/authorize/'+session+'/finish',undefined,remoteRequest),
  read:(id:string,tool:string,startDate?:string,endDate?:string,limit=20)=>send<CorosRead>('POST','/devices/'+id+'/coros/read',{tool,startDate,endDate,limit},remoteRequest),
  snapshots:(id:string)=>get<CorosSnapshotSummary[]>('/devices/'+id+'/coros/snapshots'),
  snapshot:(id:string,snapshot:string)=>get<CorosSnapshot>('/devices/'+id+'/coros/snapshots/'+snapshot),
  preview:(id:string,snapshot:string)=>get<CorosPreview>('/devices/'+id+'/coros/snapshots/'+snapshot+'/preview'),
  importSnapshot:(id:string,snapshot:string)=>send<CorosImported>('POST','/devices/'+id+'/coros/snapshots/'+snapshot+'/import'),
  disconnect:(id:string)=>send<void>('DELETE','/devices/'+id+'/coros/authorization')
};
