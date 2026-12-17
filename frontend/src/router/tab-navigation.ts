import type {Router} from 'vue-router';
import type {CloseKind,ClosePlan,useTabsStore} from '../stores/tabs';
import {tabPath} from '../stores/tabs';
type Tabs=ReturnType<typeof useTabsStore>;
async function commit(tabs:Tabs,router:Router,plan:ClosePlan,force=false):Promise<boolean>{
 if(!plan.paths.length)return true;const context=tabs.context;
 if(tabPath(router.currentRoute.value.path)!==plan.target){
  const failure=await router.replace(plan.target);
  if(failure||context!==tabs.context||tabPath(router.currentRoute.value.path)!==plan.target)return false;
 }
 if(context!==tabs.context)return false;tabs.remove(plan.paths,force);return true;
}
export function closeWorkspaceTab(tabs:Tabs,router:Router,path:string,force=false):Promise<boolean>{return commit(tabs,router,tabs.planClose(path,router.currentRoute.value.path,force),force);}
export function closeWorkspaceTabs(tabs:Tabs,router:Router,kind:CloseKind,anchor:string):Promise<boolean>{return commit(tabs,router,tabs.planMany(kind,anchor,router.currentRoute.value.path));}
