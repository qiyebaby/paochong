import {defineStore} from 'pinia';
import {ref} from 'vue';

export interface WorkspaceTab {path:string;title:string;pinned:boolean;cacheId:number}
export type CloseKind='others'|'all'|'left'|'right';
export interface ClosePlan {paths:string[];target:string}
const titles:Record<string,string>={'/dashboard':'工作台','/activities':'运动记录','/analytics':'数据分析','/fit-import':'手动导入','/club/plaza':'跑团广场','/club/mine':'我的跑团','/profile':'个人中心','/club/ranking':'跑团排行榜','/ranking':'全站排行榜','/races':'马拉松日历','/devices':'设备管理','/admin/users':'用户管理','/admin/ai-users':'AI 用户管理','/admin/clubs':'跑团管理','/admin/races':'赛事管理','/admin/ai-races':'AI赛事助手','/admin/platforms':'设备平台','/admin/permissions':'权限管理','/admin/posters':'分享海报管理','/admin/settings':'系统配置','/forbidden':'访问权限'};
export function tabPath(path:string):string{return path.split(/[?#]/)[0]!.replace(/\/+$/,'')||'/';}
function valid(path:string){return Object.prototype.hasOwnProperty.call(titles,path)||/^\/activities\/[1-9]\d{0,18}$/.test(path)||/^\/club\/[1-9]\d{0,18}$/.test(path)||/^\/profile\/friend\/[1-9]\d{0,18}(\/activities\/[1-9]\d{0,18})?$/.test(path)||/^\/races\/[1-9]\d{0,18}$/.test(path);}
function titleFor(path:string,title:string){
 if(/^\/activities\//.test(path)){
  if(/^(户外跑|室内跑|越野跑|骑行|游泳|步行|力量训练|其他运动) · \d{4}-\d{2}-\d{2}$/.test(title))return title;
  // Migrate old "type · date · date" metadata without changing activity data.
  const kind=title.match(/^(户外跑|室内跑|越野跑|骑行|游泳|步行|力量训练|其他运动)\s*·/)?.[1];
  const dates=[...title.matchAll(/(\d{4})[-/](\d{1,2})[-/](\d{1,2})/g)],date=dates[dates.length-1];
  if(kind&&date&&Number(date[2])>=1&&Number(date[2])<=12&&Number(date[3])>=1&&Number(date[3])<=31)return kind+' · '+date[1]+'-'+date[2]!.padStart(2,'0')+'-'+date[3]!.padStart(2,'0');
  return '运动详情';
 }
 if(/^\/profile\/friend\/[1-9]\d*\/activities\//.test(path)){
  if(/^(户外跑|室内跑|越野跑|骑行|游泳|步行|力量训练|其他运动) · \d{4}-\d{2}-\d{2}$/.test(title))return title;
  return '运动详情';
 }
 if(/^\/profile\/friend\//.test(path))return title&&title!=='跑友主页'?title.slice(0,80):'跑友主页';
 if(/^\/club\//.test(path))return title&&title!=='跑团详情'?title.slice(0,80):'跑团详情';
 return titles[path]??title.slice(0,80);
}

export const useTabsStore=defineStore('workspace-tabs',()=>{
 const home=ref('/dashboard');const scope=ref('anonymous');const context=ref(0);
 const pendingNavigation=ref<string>();let navigationToken=0;
 let serial=0;let configured=false;let accepts=(path:string)=>valid(path);let recent:string[]=[];
 const refreshedAt=new Map<string,number>();
 const create=(path:string,title:string,pinned=false):WorkspaceTab=>({path,title:titleFor(path,title),pinned,cacheId:++serial});
 const tabs=ref<WorkspaceTab[]>([create(home.value,titles[home.value]!,true)]);
 function persist(){try{sessionStorage.setItem('paochong-tabs:'+scope.value,JSON.stringify(tabs.value.map(({path,title,pinned})=>({path,title,pinned}))));}catch{/* Metadata storage is optional. */}}
 function configure(key:string,path:string,accept:(path:string)=>boolean){
  path=tabPath(path);if(!valid(path))return;accepts=accept;
  if(configured&&scope.value===key&&home.value===path){
   const seen=new Set<string>();let changed=false;const next:WorkspaceTab[]=[];
   for(const tab of tabs.value){const canonical=tabPath(tab.path);if(!valid(canonical)||!accept(canonical)||seen.has(canonical)){changed=true;continue;}seen.add(canonical);
    if(tab.path!==canonical){tab.path=canonical;changed=true;}
    const title=titleFor(canonical,tab.title);if(tab.title!==title){tab.title=title;changed=true;}
    if(!Number.isInteger(tab.cacheId)){tab.cacheId=++serial;changed=true;}
    if(canonical===path&&!tab.pinned){tab.pinned=true;changed=true;}next.push(tab);
   }
   if(!seen.has(path)){next.unshift(create(path,titles[path]!,true));changed=true;}
   if(changed){tabs.value=next;recent=recent.filter(item=>next.some(tab=>tab.path===item));persist();}return;
  }
  configured=true;context.value++;scope.value=key;home.value=path;recent=[];refreshedAt.clear();
  const next=[create(path,titles[path]!,true)],seen=new Set([path]);
  try{const saved=JSON.parse(sessionStorage.getItem('paochong-tabs:'+key)??'[]');if(Array.isArray(saved))for(const item of saved.slice(0,80)){
   if(!item||typeof item.path!=='string')continue;const canonical=tabPath(item.path);if(!valid(canonical)||!accept(canonical)||seen.has(canonical))continue;seen.add(canonical);next.push(create(canonical,String(item.title??titles[canonical]??'运动详情'),item.pinned===true));
  }}catch{/* Ignore invalid metadata, never application data. */}
  tabs.value=next;persist();
 }
 function open(path:string,title:string){path=tabPath(path);if(!valid(path)||!accepts(path))return;
  const existing=tabs.value.find(tab=>tab.path===path);
  if(!existing){tabs.value.push(create(path,title,path===home.value));persist();}
  else{const next=titleFor(path,title);const generic=['运动详情','跑友主页','跑团详情'];
   // 来源页已用具体标题（如「户外跑 · 日期」）预开页签时，路由默认标题不能覆盖回去造成闪烁。
   if(next!==existing.title&&!(generic.includes(next)&&!generic.includes(existing.title))){existing.title=next;persist();}}
  recent=recent.filter(item=>item!==path);recent.push(path);
 }
 function rename(path:string,title:string){path=tabPath(path);const tab=tabs.value.find(item=>item.path===path);if(!tab||path===home.value)return;const normalized=titleFor(path,title);if(tab.title!==normalized){tab.title=normalized;persist();}}
 function pin(path:string){path=tabPath(path);const tab=tabs.value.find(item=>item.path===path);if(tab&&path!==home.value){tab.pinned=!tab.pinned;persist();}}
 function target(paths:string[],active:string):string{active=tabPath(active);const removed=new Set(paths);if(!removed.has(active))return active;
  for(let i=recent.length-1;i>=0;i--){const path=recent[i]!;if(!removed.has(path)&&tabs.value.some(tab=>tab.path===path))return path;}
  const index=tabs.value.findIndex(tab=>tab.path===active);for(let i=index-1;i>=0;i--)if(!removed.has(tabs.value[i]!.path))return tabs.value[i]!.path;
  return tabs.value.find(tab=>!removed.has(tab.path))?.path??home.value;
 }
 function planClose(path:string,active:string,force=false):ClosePlan{path=tabPath(path);const tab=tabs.value.find(item=>item.path===path);const paths=tab&&path!==home.value&&(!tab.pinned||force)?[path]:[];return {paths,target:target(paths,active)};}
 function planMany(kind:CloseKind,anchor:string,active:string):ClosePlan{anchor=tabPath(anchor);const index=tabs.value.findIndex(tab=>tab.path===anchor);if(kind!=='all'&&index<0)return {paths:[],target:tabPath(active)};
  const paths=tabs.value.filter((tab,i)=>!tab.pinned&&tab.path!==home.value&&(kind==='all'||kind==='others'&&tab.path!==anchor||kind==='left'&&i<index||kind==='right'&&i>index)).map(tab=>tab.path);return {paths,target:target(paths,active)};
 }
 function remove(paths:string[],force=false){const removed=new Set(paths.map(tabPath));tabs.value=tabs.value.filter(tab=>tab.path===home.value||tab.pinned&&!force||!removed.has(tab.path));recent=recent.filter(path=>tabs.value.some(tab=>tab.path===path));for(const path of removed)refreshedAt.delete(path);persist();}
 // Compatibility for programmatic callers. UI closes navigate before committing remove().
 function close(path:string,active:string){const plan=planClose(path,active);remove(plan.paths);return plan.target;}
 function closeMany(kind:CloseKind,anchor:string,active:string){const plan=planMany(kind,anchor,active);remove(plan.paths);return plan.target;}
 function refresh(path:string):boolean{path=tabPath(path);const tab=tabs.value.find(item=>item.path===path);if(!tab||Date.now()-(refreshedAt.get(path)??0)<500)return false;refreshedAt.set(path,Date.now());tab.cacheId=++serial;return true;}
 function beginNavigation(path:string){pendingNavigation.value=tabPath(path);return ++navigationToken;}
 function finishNavigation(token:number){if(token===navigationToken)pendingNavigation.value=undefined;}
 function cancelNavigation(){navigationToken++;pendingNavigation.value=undefined;}
 function navigationVersion(){return navigationToken;}
 function reset(){context.value++;navigationToken++;pendingNavigation.value=undefined;tabs.value=[create(home.value,titles[home.value]!,true)];recent=[];refreshedAt.clear();persist();configured=false;}
 return {home,context,pendingNavigation,tabs,configure,open,rename,pin,planClose,planMany,remove,close,closeMany,refresh,beginNavigation,finishNavigation,cancelNavigation,navigationVersion,reset};
});
