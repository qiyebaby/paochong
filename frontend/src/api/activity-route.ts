import {get} from './client';
export interface ActivityRoute {status:string;message:string;coordinateSystem:'WGS84';segments:{latitude:number;longitude:number}[][];pointCount:number;fetchedAt:string|null;retryAfter:string|null;}
const cache=new Map<string,ActivityRoute>();const inFlight=new Map<string,Promise<ActivityRoute>>();
interface Subscriber {visible:()=>boolean;received?:(value:ActivityRoute)=>void}
const subscribers=new Map<string,Subscriber[]>();
function pool(limit:number){const queue:(()=>void)[]=[];let running=0;function pump(){while(running<limit&&queue.length){running++;queue.shift()!();}}return <T>(task:()=>Promise<T>):Promise<T>=>new Promise((resolve,reject)=>{queue.push(()=>{void task().then(resolve,reject).finally(()=>{running--;pump();});});pump();});}
// Only read persisted routes. Provider downloads belong to the backend sync queue.
const read=pool(4);
function fresh(value:ActivityRoute){return ['AVAILABLE','NO_GPS','NOT_SUPPORTED'].includes(value.status);}
function remember(key:string,value:ActivityRoute){cache.set(key,value);while(cache.size>300)cache.delete(cache.keys().next().value!);}
export function peekActivityRoute(scope:string,id:string):ActivityRoute|undefined{return cache.get(scope+':'+id);}
function waiting():ActivityRoute{return {status:'NOT_FETCHED',message:'等待获取轨迹',coordinateSystem:'WGS84',segments:[],pointCount:0,fetchedAt:null,retryAfter:null};}
export function activityRoute(scope:string,id:string,visible:()=>boolean=()=>true,received?:(value:ActivityRoute)=>void):Promise<ActivityRoute>{
 const key=scope+':'+id;const saved=cache.get(key);if(saved&&fresh(saved)&&!['LIMITED','PAUSED'].includes(saved.status))return Promise.resolve(saved);
 const current=subscribers.get(key)??[];current.push({visible,received});subscribers.set(key,current);
 const pending=inFlight.get(key);if(pending)return pending;
 const alive=()=>subscribers.get(key)?.some(item=>item.visible())??false;
 const task=read(async()=>{
  if(!alive())return waiting();
  const value=await get<ActivityRoute>('/activities/'+id+'/route');remember(key,value);for(const item of subscribers.get(key)??[])if(item.visible())item.received?.(value);return value;
 });
 inFlight.set(key,task);const clear=()=>{inFlight.delete(key);subscribers.delete(key);};void task.then(clear,clear);return task;
}
