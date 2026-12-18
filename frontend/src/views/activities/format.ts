export function duration(seconds:number|null|undefined):string {if(seconds==null)return '—';seconds=Math.round(seconds);const h=Math.floor(seconds/3600),m=Math.floor(seconds%3600/60),s=Math.floor(seconds%60);return `${String(h).padStart(2,'0')}:${String(m).padStart(2,'0')}:${String(s).padStart(2,'0')}`;}
export function pace(seconds:number|null|undefined):string {if(seconds==null)return '—';const value=Math.round(seconds);return `${Math.floor(value/60)}'${String(value%60).padStart(2,'0')}"/km`;}
export function distance(meters:number|null|undefined):string {return meters==null?'—':(meters/1000).toFixed(2);}
export function date(value:string|undefined):string{return value?new Date(value).toLocaleString('zh-CN',{hour12:false}):'—';}
export function sport(value:string):string{return ({OUTDOOR_RUN:'户外跑',INDOOR_RUN:'室内跑',TRAIL_RUN:'越野跑',CYCLING:'骑行',SWIMMING:'游泳',WALKING:'步行',STRENGTH:'力量训练',OTHER:'其他运动'} as Record<string,string>)[value]??value;}
export function parseDuration(value:string):number|null {if(!/^\d{1,3}:[0-5]\d:[0-5]\d$/.test(value))return null;const parts=value.split(':').map(Number);const total=parts[0]*3600+parts[1]*60+parts[2];return total>0&&total<=604800?total:null;}
export function localDateTime(value:string):string {const d=new Date(value);const pad=(n:number)=>String(n).padStart(2,'0');return `${d.getFullYear()}-${pad(d.getMonth()+1)}-${pad(d.getDate())} ${pad(d.getHours())}:${pad(d.getMinutes())}:${pad(d.getSeconds())}`;}
export function num0(v:number|null|undefined):string{return v==null||!Number.isFinite(v)?'—':String(Math.round(v));}
export function num1(v:number|null|undefined):string{return v==null||!Number.isFinite(v)?'—':v.toFixed(1);}
export function num2(v:number|null|undefined):string{return v==null||!Number.isFinite(v)?'—':v.toFixed(2);}
