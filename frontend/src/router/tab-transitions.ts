import {isNavigationFailure,NavigationFailureType,type Router} from 'vue-router';
import {useTabsStore} from '../stores/tabs';
/** Track actual router guards, including navigation initiated outside the tab strip. */
export function installTabTransitions(router:Router){
 const transitions=new WeakMap<object,number>();
 let intent=0;const originalPush=router.push,originalReplace=router.replace;
 const wrap=(navigate:Router['push']):Router['push']=>location=>{
  const request=++intent,tabs=useTabsStore(),version=tabs.navigationVersion(),context=tabs.context,path=router.resolve(location).path;
  return navigate.call(router,location).then(failure=>{if(request===intent&&context===tabs.context&&isNavigationFailure(failure,NavigationFailureType.duplicated)&&(tabs.navigationVersion()===version||tabs.pendingNavigation===path))tabs.cancelNavigation();return failure;});
 };
 router.push=wrap(originalPush);router.replace=wrap(originalReplace);
 const start=router.beforeEach(to=>{transitions.set(to,useTabsStore().beginNavigation(to.path));return true;});
 const finish=(to:object)=>{const token=transitions.get(to);if(token!==undefined)useTabsStore().finishNavigation(token);};
 const end=router.afterEach(finish);const error=router.onError((_error,to)=>finish(to));
 return ()=>{start();end();error();router.push=originalPush;router.replace=originalReplace;};
}
