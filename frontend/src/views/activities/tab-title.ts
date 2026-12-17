import {sport} from './format';
export function activityTabTitle(sportType:string,startTime:string):string{
 const date=new Date(startTime);if(!Number.isFinite(date.getTime()))return '运动详情';
 const parts=new Intl.DateTimeFormat('zh-CN',{timeZone:'Asia/Shanghai',year:'numeric',month:'2-digit',day:'2-digit'}).formatToParts(date);
 const part=(type:string)=>parts.find(item=>item.type===type)?.value??'';
 return sport(sportType)+' · '+part('year')+'-'+part('month')+'-'+part('day');
}
