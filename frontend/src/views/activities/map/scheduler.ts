interface Job {valid:()=>boolean;run:()=>Promise<void>;resolve:()=>void;reject:(error:unknown)=>void}
const jobs:Job[]=[];let scheduled=false;
const maps=new Map<object,{visible:()=>boolean;release:()=>void}>();
export function retainMap(instance:object,visible:()=>boolean,release:()=>void){
 maps.set(instance,{visible,release});
 // Bound offscreen retention during fast scrolling; visible maps are never evicted.
 while(maps.size>10){const entry=[...maps.entries()].find(([,item])=>!item.visible());if(!entry)break;maps.delete(entry[0]);entry[1].release();}
}
export function forgetMap(instance:object){maps.delete(instance);}
type IdleWindow=Window&{requestIdleCallback?:(callback:()=>void,options:{timeout:number})=>number};
function pump(){
 if(scheduled)return;while(jobs.length&&!jobs[0]!.valid())jobs.shift()!.resolve();if(!jobs.length)return;scheduled=true;
 const start=()=>{const job=jobs.shift();if(!job){scheduled=false;return;}const run=job.valid()?job.run():Promise.resolve();void run.then(job.resolve,job.reject).finally(()=>{scheduled=false;setTimeout(pump,75);});};
 const idle=(window as IdleWindow).requestIdleCallback;if(idle)idle.call(window,start,{timeout:800});else setTimeout(start,60);
}
/** One SDK map constructor at a time, with an opportunity to paint between maps. */
export function scheduleMap(valid:()=>boolean,run:()=>Promise<void>):Promise<void>{return new Promise((resolve,reject)=>{jobs.push({valid,run,resolve,reject});pump();});}
