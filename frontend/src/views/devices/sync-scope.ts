// 各平台统一同步范围：默认最近 90 天，避免一次拉取过多数据。
export const SYNC_SCOPE_OPTIONS=[
  {value:'days:90',label:'最近 90 天（默认）'},
  {value:'limit:5',label:'最新 5 条'},
  {value:'limit:10',label:'最新 10 条'},
  {value:'limit:20',label:'最新 20 条'},
  {value:'days:7',label:'最近 7 天'},
  {value:'days:30',label:'最近 30 天'},
  {value:'all',label:'全部（近3年）'},
];
export const DEFAULT_SYNC_SCOPE='days:90';
export function syncScopePayload(key:string):{limit?:number;days?:number;all?:boolean}{
  if(key.startsWith('limit:'))return{limit:Number(key.slice(6))};
  if(key.startsWith('days:'))return{days:Number(key.slice(5))};
  return{all:true};
}
export function syncScopeLabel(key:string):string{
  if(key.startsWith('limit:'))return'最新 '+key.slice(6)+' 条';
  if(key.startsWith('days:'))return'最近 '+key.slice(5)+' 天';
  return'全部（近3年）';
}
