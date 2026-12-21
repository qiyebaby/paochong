import {defineStore} from 'pinia';
import {ref} from 'vue';
import {authApi} from '../api/auth';
import {errorMessage} from '../api/client';
import {backendStatus,isBackendSuspected,isBackendUnavailable} from '../backend-status';
import type {AuthStatus} from '../types/device';
export const useAuthStore=defineStore('auth',()=>{
 const status=ref<AuthStatus>();const error=ref('');const loading=ref(false);
 const gender=ref<'MALE'|'FEMALE'|null>(null);
 function profileGender(userId:string,value:'MALE'|'FEMALE'|null|undefined){if(status.value?.user?.id===userId)gender.value=value??null;}
 let generation=0;let checkedAt=0;let pending:Promise<AuthStatus|undefined>|undefined;
 function accept(value:AuthStatus){generation++;pending=undefined;if(status.value?.user?.id!==value.user?.id)gender.value=null;status.value=value;checkedAt=Date.now();error.value='';loading.value=false;}
 function clear(){generation++;pending=undefined;status.value=undefined;gender.value=null;checkedAt=0;error.value='';loading.value=false;}
 function refresh():Promise<AuthStatus|undefined>{
  if(pending)return pending;const current=++generation;loading.value=true;error.value='';
  const task=(async()=>{try{const value=await authApi.status();if(current===generation){if(status.value?.user?.id!==value.user?.id)gender.value=null;status.value=value;checkedAt=Date.now();}return status.value;}catch(cause){if(current===generation){if(isBackendUnavailable(cause)||isBackendSuspected(cause)){/* 后端重启/不可达：保留登录态与当前页面，横幅提示自动重连，不跳登录 */error.value='';}else{error.value=errorMessage(cause);status.value=undefined;gender.value=null;checkedAt=0;}}return status.value;}finally{if(current===generation)loading.value=false;}})();
  pending=task;const done=()=>{if(pending===task)pending=undefined;};void task.then(done,done);return task;
 }
 // UI navigation reuses a recently verified status; every business API still enforces server permissions.
 function navigationStatus():Promise<AuthStatus|undefined>{if(pending)return pending;return status.value?.authenticated&&(backendStatus.offline||Date.now()-checkedAt<15000)?Promise.resolve(status.value):refresh();}
 async function logout(){generation++;pending=undefined;checkedAt=0;try{if(sessionStorage.getItem('paochong-impersonate-token')){sessionStorage.removeItem('paochong-impersonate-token');window.close();await refresh();return true;}await authApi.logout();await refresh();return true;}catch(cause){error.value=errorMessage(cause);return false;}}
 function can(permission:string){return !!status.value?.authenticated&&(status.value.user?.permissions??(status.value.user?.role?[]:['running:access','device:manage'])).includes(permission);}
 return {status,error,loading,gender,profileGender,refresh,navigationStatus,logout,can,accept,clear};
});
