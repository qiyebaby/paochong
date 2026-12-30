<script setup lang="ts">
import { computed, onMounted, onBeforeUnmount, watch, ref, defineAsyncComponent } from 'vue';
import zhCN from 'ant-design-vue/es/locale/zh_CN';
import dayjs from 'dayjs';
import 'dayjs/locale/zh-cn';
import WorkspaceTabs from './components/WorkspaceTabs.vue';
import WorkspaceView from './components/WorkspaceView.vue';
import { useTabsStore } from './stores/tabs';
import { ConfigProvider, message, theme as antTheme } from 'ant-design-vue';
import { backendStatus, retryBackend } from './backend-status';
import { useThemeStore } from './stores/theme';
import StudioIcon from './components/StudioIcon.vue';
import { useRoute, useRouter } from 'vue-router';
import { useAuthStore } from './stores/auth';
import {useAppearanceStore} from './stores/appearance';
import StudioLogo from './components/StudioLogo.vue';
import {accountHome,canVisit,safeReturnPath} from './router/navigation';
const AppearancePanel=defineAsyncComponent(()=>import('./components/AppearancePanel.vue'));
const ProfileAccount=defineAsyncComponent(()=>import('./components/ProfileAccount.vue'));
const visual=useAppearanceStore();const themePanelOpen=ref(false);
const appearance = useThemeStore();
dayjs.locale('zh-cn');
const tabs = useTabsStore();
const auth = useAuthStore(); const route = useRoute(); const router = useRouter();
const isAdmin=computed(()=>auth.status?.user?.role==='ADMIN');const home=computed(()=>accountHome(auth.status));const accountScope=computed(()=>auth.status?.user?auth.status.user.id+':'+(auth.status.user.role??'USER'):'anonymous');
const title = computed(() => {const tab=tabs.tabs.find(item=>item.path===route.path);return tab&&!['运动详情','跑友主页','跑团详情'].includes(tab.title)?tab.title:String(route.meta.title ?? '跑虫');});
const signedIn = computed(() => auth.status?.authenticated && !['/login','/register'].includes(route.path));
const antConfig = computed(() => ({ algorithm: appearance.theme === 'dark' ? antTheme.darkAlgorithm : antTheme.defaultAlgorithm, token: { colorPrimary: visual.settings.primary, colorTextLightSolid:visual.buttonText, colorBgContainer:visual.surface, colorBgElevated:visual.surface, colorBgLayout:visual.background, colorText:visual.text, colorTextSecondary:visual.muted, colorTextPlaceholder:visual.placeholder, colorBorder:visual.border, borderRadius:visual.settings.radius, fontSize:15,fontSizeSM:13,fontFamily: 'Segoe UI, Microsoft YaHei UI, Microsoft YaHei, sans-serif' } }));
const permissionScope=computed(()=>auth.status?.user?.permissions?.join('|')??'');
const clubPending=ref(0);
async function refreshClubPending(){if(backendStatus.offline)return;if(!auth.can('club:access')||auth.status?.user?.role==='ADMIN'){clubPending.value=0;return;}try{const {clubMemberApi}=await import('./api/club');clubPending.value=(await clubMemberApi.notifications()).unreadCount;}catch{/* 查询失败保留上次徽标，避免红点闪烁消失 */}}
watch(()=>route.path,()=>{void refreshClubPending();},{immediate:true});
let clubPendingTimer:ReturnType<typeof setInterval>|undefined;
function registerCurrentTab(){if(auth.status?.authenticated&&route.meta.requiresAuth&&canVisit(auth.status,route.path))tabs.open(route.path,String(route.meta.title??'页面'));}
watch(()=>[accountScope.value,home.value,permissionScope.value],()=>{if(auth.status?.authenticated){tabs.configure(accountScope.value,home.value,path=>canVisit(auth.status,path));registerCurrentTab();}},{immediate:true});
watch(()=>route.path,registerCurrentTab,{immediate:true});
async function logout() { if (await auth.logout()) { tabs.reset(); await router.replace('/login'); } }
function sessionExpired() {
 const destination = route.path;
 auth.clear();
 tabs.reset();
 if (destination !== '/login') void router.replace({path:'/login',query:{redirect:destination}});
}
let reconciling=false;async function reconcile(){if(reconciling||backendStatus.offline||!auth.status?.authenticated)return;reconciling=true;try{const status=await auth.refresh();if(!status?.authenticated){tabs.reset();await router.replace('/login');}else if(!canVisit(status,route.path))await router.replace(accountHome(status));}finally{reconciling=false;}}
async function backendRecovered(){
 message.success('服务已恢复');
 const status=await auth.refresh();
 if(status?.authenticated){
  if(['/login','/register'].includes(route.path)){await router.replace(safeReturnPath(route.query.redirect,status));return;}
  // 正在编辑表单时不重挂当前页，保住未保存输入；其余情况刷新当前页数据。
  const active=document.activeElement as HTMLElement|null;
  const editing=!!active&&(active.tagName==='INPUT'||active.tagName==='TEXTAREA'||active.isContentEditable);
  if(!editing)tabs.refresh(route.path);
 }else if(route.meta.requiresAuth){
  tabs.reset();await router.replace({path:'/login',query:{redirect:route.path}});
 }
}
onMounted(()=>{try{if(location.hash.includes('impersonate='))history.replaceState(null,'',location.pathname+location.search);}catch{}window.addEventListener('studio-session-expired',sessionExpired);window.addEventListener('studio-backend-recovered',backendRecovered);window.addEventListener('studio-permissions-changed',reconcile);window.addEventListener('focus',reconcile);window.addEventListener('focus',refreshClubPending);window.addEventListener('club-notifications-changed',refreshClubPending);clubPendingTimer=setInterval(()=>{if(document.visibilityState==='visible')void refreshClubPending();},20000);});onBeforeUnmount(()=>{window.removeEventListener('studio-session-expired',sessionExpired);window.removeEventListener('studio-backend-recovered',backendRecovered);window.removeEventListener('studio-permissions-changed',reconcile);window.removeEventListener('focus',reconcile);window.removeEventListener('focus',refreshClubPending);window.removeEventListener('club-notifications-changed',refreshClubPending);if(clubPendingTimer)clearInterval(clubPendingTimer);});
</script>
<template>
 <ConfigProvider :theme="antConfig" :locale="zhCN">
  <div v-if="backendStatus.offline" class="backend-offline" role="alert">
   <StudioIcon name="info"/>
   <div class="backend-offline-text"><strong>服务暂时不可用</strong><span>可能正在重启或更新，你的登录状态和当前页面已保留，正在自动重连…</span></div>
   <button type="button" class="backend-offline-retry" :disabled="backendStatus.checking" @click="retryBackend">{{backendStatus.checking?'重连中…':'立即重试'}}</button>
  </div>
  <div v-if="signedIn" class="studio-app" :class="{'records-workspace':route.path==='/activities'}">
   <aside class="sidebar" aria-label="主导航">
    <RouterLink :to="home" class="brand"><StudioLogo/><div><strong>跑虫</strong><small>{{isAdmin?'平台管理端':'跑步数据中心'}}</small></div></RouterLink>
    <div v-if="isAdmin" class="nav-section">平台管理</div><template v-if="isAdmin"><RouterLink v-if="auth.can('user:read')" to="/admin/users" class="nav-link"><StudioIcon name="dashboard"/>用户管理</RouterLink><RouterLink v-if="auth.can('ai-user:manage')||auth.can('user:write')" to="/admin/ai-users" class="nav-link"><StudioIcon name="users"/>AI 用户管理</RouterLink><RouterLink v-if="auth.can('club:admin')" to="/admin/clubs" class="nav-link"><StudioIcon name="trophy"/>跑团管理</RouterLink><RouterLink v-if="auth.can('race:admin')" to="/admin/races" class="nav-link"><StudioIcon name="trophy"/>赛事管理</RouterLink><RouterLink v-if="auth.can('race:admin')" to="/admin/ai-races" class="nav-link"><StudioIcon name="zap"/>AI 赛事助手</RouterLink><RouterLink v-if="auth.can('platform:read')" to="/admin/platforms" class="nav-link"><StudioIcon name="server"/>设备平台</RouterLink><RouterLink v-if="auth.can('permission:manage')" to="/admin/permissions" class="nav-link"><StudioIcon name="settings"/>权限管理</RouterLink><RouterLink v-if="auth.can('poster:admin')" to="/admin/posters" class="nav-link"><StudioIcon name="image"/>分享海报管理</RouterLink><RouterLink v-if="auth.can('settings:read')" to="/admin/settings" class="nav-link"><StudioIcon name="settings"/>系统配置</RouterLink></template><div v-else class="nav-section">我的跑步</div>
    <RouterLink v-if="!isAdmin&&auth.can('running:access')" to="/dashboard" class="nav-link"><StudioIcon name="dashboard" />工作台</RouterLink>
    <RouterLink v-if="!isAdmin&&auth.can('running:access')" to="/activities" class="nav-link" :class="{active:route.path.startsWith('/activities')}"><StudioIcon name="run" />运动记录</RouterLink>
    <RouterLink v-if="!isAdmin&&auth.can('running:access')" to="/analytics" class="nav-link"><StudioIcon name="dashboard" />数据分析</RouterLink>
    <RouterLink v-if="!isAdmin&&auth.can('fit:import')" to="/fit-import" class="nav-link"><StudioIcon name="file" />手动导入</RouterLink>
    <RouterLink v-if="!isAdmin&&auth.can('device:manage')" to="/devices" class="nav-link"><StudioIcon name="server" />设备管理</RouterLink>
    <RouterLink v-if="!isAdmin&&auth.can('running:access')" to="/profile" class="nav-link"><StudioIcon name="users" />个人中心<span v-if="clubPending" class="nav-badge">{{clubPending>99?'99+':clubPending}}</span></RouterLink>
    <div v-if="!isAdmin&&auth.can('club:access')" class="nav-section">跑团中心</div>
    <RouterLink v-if="!isAdmin&&auth.can('club:access')" to="/club/plaza" class="nav-link"><StudioIcon name="users" />跑团广场</RouterLink>
    <RouterLink v-if="!isAdmin&&auth.can('club:access')" to="/club/mine" class="nav-link"><StudioIcon name="trophy" />我的跑团</RouterLink>
    <RouterLink v-if="!isAdmin&&auth.can('ranking:access')" to="/ranking" class="nav-link"><StudioIcon name="trophy" />全站排行榜</RouterLink>
    <div v-if="!isAdmin&&auth.can('race:access')" class="nav-section">赛事中心</div>
    <RouterLink v-if="!isAdmin&&auth.can('race:access')" to="/races" class="nav-link" :class="{active:route.path.startsWith('/races')}"><StudioIcon name="trophy" />马拉松日历</RouterLink>
    <div class="sidebar-note runner-note"><StudioIcon name="run" /><p>{{isAdmin?'让每一位跑者安心出发':'小小跑虫，坚持向前。'}}</p></div>
   </aside>
   <div class="workspace">
    <header class="topbar"><div class="breadcrumb"><span>跑虫</span><span>/</span><strong>{{title}}</strong></div><div class="top-actions"><div class="appearance-tools" role="group" aria-label="外观快捷设置"><button class="studio-button" type="button" aria-label="外观设置" title="外观设置" @click="themePanelOpen=true"><StudioIcon name="settings"/></button><button class="studio-button" id="theme-toggle" type="button" :aria-label="appearance.theme==='dark'?'切换到亮色模式':'切换到暗色模式'" :title="appearance.theme==='dark'?'切换到亮色模式':'切换到暗色模式'" :aria-pressed="appearance.theme==='dark'" @click="appearance.toggle"><StudioIcon :name="appearance.theme==='dark'?'sun':'moon'"/></button></div><ProfileAccount :key="accountScope" @logout="logout"/></div></header>
    <WorkspaceTabs />
    <main><WorkspaceView :key="accountScope"/></main>
   </div>
  </div>
  <div v-else class="login-shell"><button class="studio-button login-theme" type="button" :aria-label="appearance.theme === 'dark' ? '切换到亮色模式' : '切换到暗色模式'" @click="appearance.toggle"><StudioIcon :name="appearance.theme === 'dark' ? 'sun' : 'moon'" />{{appearance.theme==='dark'?'亮色模式':'暗色模式'}}</button><RouterView v-if="['/login','/register'].includes(route.path)" /></div>
 <AppearancePanel v-if="themePanelOpen" v-model:open="themePanelOpen"/>
 </ConfigProvider>
</template>

<style scoped>
.backend-offline{position:fixed;top:14px;left:50%;transform:translateX(-50%);z-index:2000;display:flex;align-items:center;gap:12px;max-width:min(760px,94vw);padding:12px 16px;border:1px solid var(--border,#e5e7eb);border-radius:12px;background:var(--surface,#fff);color:var(--text,#1f2937);box-shadow:0 12px 32px rgba(0,0,0,.18)}
.backend-offline>svg{width:22px;height:22px;flex-shrink:0;color:#d97706}
.backend-offline-text{display:flex;flex-direction:column;gap:2px;font-size:13px;line-height:1.45}
.backend-offline-text span{color:var(--muted,#6b7280)}
.backend-offline-retry{flex-shrink:0;padding:7px 14px;border:0;border-radius:8px;background:var(--blue,#2563eb);color:#fff;font-size:13px;cursor:pointer}
.backend-offline-retry:disabled{opacity:.6;cursor:wait}
.nav-badge{margin-left:auto;padding:0 8px;border-radius:999px;background:#dc2626;color:#fff;font-size:11px;line-height:18px}.appearance-tools{display:flex;align-items:center;gap:4px;padding-right:10px;border-right:1px solid var(--border);flex-shrink:0}.appearance-tools .studio-button{display:grid;place-items:center;width:32px;height:32px;padding:0;border:0;border-radius:7px;background:transparent;color:var(--muted);cursor:pointer}.appearance-tools .studio-button:hover{background:var(--blue-soft);color:var(--blue)}.appearance-tools svg{width:18px;height:18px}
@media(min-width:761px){
 .records-workspace .workspace{height:100dvh;display:flex;flex-direction:column;overflow:hidden}
 .records-workspace .workspace>main{flex:1;min-height:0;display:flex;flex-direction:column;padding:10px 14px;overflow:hidden}
 .records-workspace .topbar{height:44px;flex-shrink:0;padding:0 16px}
 .records-workspace :deep(.workspace-tabs.workspace-tabs-modern){height:36px;min-height:36px;top:44px;flex-shrink:0;padding:0 14px;gap:8px}
 .records-workspace :deep(.workspace-tabs-modern .workspace-tab){height:32px}.records-workspace :deep(.tabs-tools){margin:3px 0;padding-left:8px}.records-workspace :deep(.tabs-error){max-width:120px}
}
@media(max-width:760px){.appearance-tools{padding-right:6px;gap:2px}.appearance-tools .studio-button{width:30px;height:32px}.top-actions{gap:8px}}
</style>
