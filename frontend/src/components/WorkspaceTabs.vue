<script setup lang="ts">
import {computed,nextTick,onBeforeUnmount,ref,watch} from 'vue';
import {useRoute,useRouter} from 'vue-router';
import {Dropdown,Menu} from 'ant-design-vue';
import {tabPath,useTabsStore,type CloseKind} from '../stores/tabs';
import {closeWorkspaceTab,closeWorkspaceTabs} from '../router/tab-navigation';
import StudioIcon from './StudioIcon.vue';
import type {StudioIconName} from '../types/icon';

const tabs=useTabsStore();const route=useRoute();const router=useRouter();const strip=ref<HTMLElement>();
const active=computed(()=>tabPath(route.path));const changing=ref(false);const blocked=computed(()=>changing.value||!!tabs.pendingNavigation);const refreshing=ref('');const error=ref('');
let refreshTimer:ReturnType<typeof setTimeout>|undefined;let navigationAttempt=0;
function icon(path:string):StudioIconName{return path.startsWith('/activities')?'run':path==='/fit-import'?'file':path==='/devices'||path==='/admin/platforms'?'server':path==='/admin/settings'||path==='/admin/permissions'?'settings':path==='/admin/posters'?'image':'dashboard';}
async function navigate(path:string){if(changing.value||path===active.value&&!tabs.pendingNavigation)return;const attempt=++navigationAttempt;error.value='';try{const failure=await router.push(path);if(failure&&attempt===navigationAttempt&&failure.type===4)error.value='页面切换未完成，请重试';}catch{if(attempt===navigationAttempt)error.value='页面切换失败，请重试';}}
async function close(path:string){if(blocked.value)return;changing.value=true;error.value='';try{if(!await closeWorkspaceTab(tabs,router,path))error.value='标签关闭未完成，请重试';await nextTick();focusActive();}catch{error.value='标签关闭失败，请重试';}finally{changing.value=false;}}
async function many(kind:CloseKind,path=active.value){if(blocked.value)return;changing.value=true;error.value='';try{if(!await closeWorkspaceTabs(tabs,router,kind,path))error.value='标签关闭未完成，请重试';await nextTick();focusActive();}catch{error.value='标签关闭失败，请重试';}finally{changing.value=false;}}
function pin(path:string){if(!blocked.value)tabs.pin(path);}
function refresh(path=active.value){if(blocked.value||!tabs.refresh(path))return;error.value='';refreshing.value=path;if(refreshTimer)clearTimeout(refreshTimer);refreshTimer=setTimeout(()=>{refreshing.value='';refreshTimer=undefined;},500);}
function element(path:string){return [...(strip.value?.querySelectorAll<HTMLElement>('[data-tab-path]')??[])].find(item=>item.dataset.tabPath===path);}
function focusActive(){element(active.value)?.querySelector<HTMLButtonElement>('.tab-title')?.focus({preventScroll:true});}
function ensureVisible(){const parent=strip.value,item=element(active.value);if(!parent||!item)return;const left=item.offsetLeft,right=left+item.offsetWidth;if(left<parent.scrollLeft)parent.scrollLeft=left;else if(right>parent.scrollLeft+parent.clientWidth)parent.scrollLeft=right-parent.clientWidth;}
function keydown(event:KeyboardEvent){if(changing.value)return;const index=tabs.tabs.findIndex(tab=>tab.path===active.value);let next=index;
 if(event.key==='ArrowRight')next=(index+1)%tabs.tabs.length;else if(event.key==='ArrowLeft')next=(index-1+tabs.tabs.length)%tabs.tabs.length;else if(event.key==='Home')next=0;else if(event.key==='End')next=tabs.tabs.length-1;else if(event.key==='Delete'){event.preventDefault();void close(active.value);return;}else return;
 event.preventDefault();const target=tabs.tabs[next];if(target)void navigate(target.path).then(focusActive);
}
function wheel(event:WheelEvent){const parent=strip.value;if(parent&&parent.scrollWidth>parent.clientWidth&&Math.abs(event.deltaY)>Math.abs(event.deltaX)){event.preventDefault();parent.scrollLeft+=event.deltaY;}}
watch(()=>[active.value,tabs.tabs.map(tab=>tab.path+':'+tab.title).join('|')],async()=>{await nextTick();ensureVisible();},{immediate:true});
onBeforeUnmount(()=>{if(refreshTimer)clearTimeout(refreshTimer);});
</script>

<template>
 <nav class="workspace-tabs workspace-tabs-modern" aria-label="页面标签" :aria-busy="blocked">
  <div ref="strip" class="workspace-tab-strip" role="tablist" aria-orientation="horizontal" @keydown="keydown" @wheel="wheel">
   <Dropdown v-for="tab in tabs.tabs" :key="tab.path" :trigger="['contextmenu']">
    <div class="workspace-tab" :class="{selected:active===tab.path,pinned:tab.pinned}" :data-tab-path="tab.path">
     <button type="button" class="tab-title" role="tab" :aria-selected="active===tab.path" :tabindex="active===tab.path?0:-1" :aria-label="tab.title+(tab.pinned?'，已固定':'')" :title="tab.title" @click="navigate(tab.path)">
      <svg v-if="tab.pinned" class="tab-lock" viewBox="0 0 24 24" aria-hidden="true"><rect x="5" y="10" width="14" height="11" rx="2"/><path d="M8 10V7a4 4 0 0 1 8 0v3M12 14v3"/></svg><StudioIcon v-else class="tab-page-icon" :name="icon(tab.path)"/><span class="tab-caption">{{tab.title}}</span>
     </button>
     <button v-if="!tab.pinned" type="button" class="tab-close" :disabled="blocked" :tabindex="active===tab.path?0:-1" :aria-label="'关闭'+tab.title" @click.stop="close(tab.path)"><svg viewBox="0 0 24 24" aria-hidden="true"><path d="m6 6 12 12M18 6 6 18"/></svg></button>
    </div>
    <template #overlay><Menu><Menu.Item :disabled="blocked" @click="refresh(tab.path)">刷新此标签</Menu.Item><Menu.Item :disabled="blocked||tab.path===tabs.home" @click="pin(tab.path)">{{tab.pinned?'取消固定':'固定标签'}}</Menu.Item><Menu.Item :disabled="blocked||tab.pinned" @click="close(tab.path)">关闭标签</Menu.Item><Menu.Divider/><Menu.Item :disabled="blocked" @click="many('others',tab.path)">关闭其他标签</Menu.Item><Menu.Item :disabled="blocked" @click="many('left',tab.path)">关闭左侧标签</Menu.Item><Menu.Item :disabled="blocked" @click="many('right',tab.path)">关闭右侧标签</Menu.Item></Menu></template>
   </Dropdown>
  </div>
  <div class="tabs-tools"><span v-if="error" class="tabs-error" role="status">{{error}}</span><button type="button" class="tabs-tool" :class="{refreshing:refreshing===active}" :disabled="blocked||refreshing===active" title="刷新当前标签" aria-label="刷新当前标签" @click="refresh()"><StudioIcon name="refresh"/><span>刷新</span></button>
   <Dropdown :trigger="['click']"><button type="button" class="tabs-tool tabs-manager" :disabled="blocked" title="标签操作" aria-label="标签操作"><svg viewBox="0 0 24 24" aria-hidden="true"><path d="M4 6h16M4 12h16M4 18h9m3-1 3 3 3-3"/></svg></button><template #overlay><Menu><Menu.Item :disabled="blocked" @click="refresh()">刷新当前标签</Menu.Item><Menu.Item :disabled="blocked||active===tabs.home" @click="pin(active)">{{tabs.tabs.find(tab=>tab.path===active)?.pinned?'取消固定当前标签':'固定当前标签'}}</Menu.Item><Menu.Item :disabled="blocked||tabs.tabs.find(tab=>tab.path===active)?.pinned" @click="close(active)">关闭当前标签</Menu.Item><Menu.Divider/><Menu.Item :disabled="blocked" @click="many('others')">关闭其他标签</Menu.Item><Menu.Item :disabled="blocked" @click="many('all')">关闭未固定标签</Menu.Item></Menu></template></Dropdown>
  </div>
 </nav>
</template>

<style scoped>
.workspace-tabs.workspace-tabs-modern{height:46px;min-height:46px;padding:0 16px;gap:12px;align-items:stretch;background:var(--surface);border-bottom:1px solid var(--border);box-shadow:none}.workspace-tabs-modern .workspace-tab-strip{position:relative;display:flex;align-items:flex-end;gap:1px;min-width:0;overflow-x:auto;scrollbar-width:none;flex:1;overscroll-behavior-x:contain}.workspace-tab-strip::-webkit-scrollbar{display:none}
.workspace-tabs-modern .workspace-tab{position:relative;display:flex;align-items:center;flex-shrink:0;height:39px;min-width:92px;max-width:264px;border:0;border-bottom:2px solid transparent;border-radius:8px 8px 0 0;background:transparent;color:var(--muted);transition:background-color .15s,color .15s}.workspace-tabs-modern .workspace-tab::after{content:'';position:absolute;right:0;top:11px;height:15px;width:1px;background:var(--border)}.workspace-tabs-modern .workspace-tab:hover{background:var(--soft);color:var(--text)}.workspace-tabs-modern .workspace-tab.selected{background:var(--blue-soft);border-bottom-color:var(--accent,var(--blue));color:var(--blue-text)}.workspace-tabs-modern .workspace-tab.selected::after,.workspace-tabs-modern .workspace-tab:hover::after{background:transparent}
.workspace-tabs-modern .tab-title{display:flex;align-items:center;justify-content:flex-start;gap:7px;flex:1;min-width:0;max-width:none;height:100%;padding:0 12px;border:0;background:transparent;color:inherit;font-size:12px;line-height:1;font-weight:500;cursor:pointer;white-space:nowrap;overflow:hidden}.workspace-tab.selected .tab-title{font-weight:600}.tab-caption{overflow:hidden;text-overflow:ellipsis;min-width:0}.tab-lock,.tab-page-icon{width:14px;height:14px;flex-shrink:0}.tab-lock{color:var(--blue)}.tab-page-icon{opacity:.8}
.workspace-tabs-modern .tab-close{display:inline-flex;align-items:center;justify-content:center;align-self:center;flex:0 0 20px;width:20px;height:20px;margin:0 7px 0 0;padding:0;border:0;border-radius:5px;background:transparent;color:var(--muted);line-height:1;cursor:pointer}.tab-close svg{width:14px;height:14px;stroke-width:2}.workspace-tabs-modern .tab-close:hover{background:var(--surface);color:var(--text)}.tab-close:disabled{opacity:.45;cursor:default}
.tabs-tools{display:flex;align-items:center;gap:5px;flex-shrink:0;padding-left:10px;border-left:1px solid var(--border);margin:8px 0}.tabs-tool{display:inline-flex;align-items:center;justify-content:center;gap:6px;border:0;border-radius:6px;background:transparent;color:var(--muted);padding:6px 8px;min-width:30px;height:30px;font-size:11px;line-height:1;cursor:pointer}.tabs-tool:hover{background:var(--soft);color:var(--blue)}.tabs-tool:disabled{opacity:.55;cursor:default}.tabs-tool svg{width:15px;height:15px}.tabs-tool.refreshing svg{animation:tab-refresh .5s linear infinite}.tabs-error{color:var(--text);font-size:10px;max-width:180px;overflow:hidden;text-overflow:ellipsis;white-space:nowrap}.tabs-manager{padding:6px}.tab-title:focus-visible,.tab-close:focus-visible,.tabs-tool:focus-visible{outline:2px solid var(--blue);outline-offset:-2px}
@keyframes tab-refresh{to{transform:rotate(360deg)}}@media(max-width:760px){.workspace-tabs.workspace-tabs-modern{top:57px;padding:0 12px;gap:7px}.workspace-tabs-modern .workspace-tab{max-width:215px;min-width:85px}.workspace-tabs-modern .tab-title{padding:0 9px}.tabs-tools{padding-left:5px}.tabs-tool>span,.tabs-error{display:none}.tab-lock,.tab-page-icon{width:13px;height:13px}}@media(prefers-reduced-motion:reduce){.workspace-tab,.tabs-tool.refreshing svg{animation:none;transition:none}}
.workspace-tabs-modern .tab-title{font-size:13px}.tabs-tool{font-size:12px}.tabs-error{font-size:12px}
</style>
