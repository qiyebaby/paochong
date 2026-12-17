<script setup lang="ts">
import { computed, onMounted, onBeforeUnmount, watch, ref, defineAsyncComponent } from 'vue';
import zhCN from 'ant-design-vue/es/locale/zh_CN';
import dayjs from 'dayjs';
import 'dayjs/locale/zh-cn';
import WorkspaceTabs from './components/WorkspaceTabs.vue';
import WorkspaceView from './components/WorkspaceView.vue';
import { useTabsStore } from './stores/tabs';
import { ConfigProvider, theme as antTheme } from 'ant-design-vue';
import { useThemeStore } from './stores/theme';
import StudioIcon from './components/StudioIcon.vue';
import { useRoute, useRouter } from 'vue-router';
import { useAuthStore } from './stores/auth';
import {useAppearanceStore} from './stores/appearance';
import StudioLogo from './components/StudioLogo.vue';
import {accountHome,canVisit} from './router/navigation';
const AppearancePanel=defineAsyncComponent(()=>import('./components/AppearancePanel.vue'));
const ProfileAccount=defineAsyncComponent(()=>import('./components/ProfileAccount.vue'));
const visual=useAppearanceStore();const themePanelOpen=ref(false);
const appearance = useThemeStore();
dayjs.locale('zh-cn');
const tabs = useTabsStore();
const auth = useAuthStore(); const route = useRoute(); const router = useRouter();
const isAdmin=computed(()=>auth.status?.user?.role==='ADMIN');const home=computed(()=>accountHome(auth.status));const accountScope=computed(()=>auth.status?.user?auth.status.user.id+':'+(auth.status.user.role??'USER'):'anonymous');
const title = computed(() => String(route.meta.title ?? '跑虫'));
const signedIn = computed(() => auth.status?.authenticated && !['/login','/register'].includes(route.path));
const antConfig = computed(() => ({ algorithm: appearance.theme === 'dark' ? antTheme.darkAlgorithm : antTheme.defaultAlgorithm, token: { colorPrimary: visual.settings.primary, colorTextLightSolid:visual.buttonText, colorBgContainer:visual.surface, colorBgLayout:visual.background, colorText:visual.text, colorTextSecondary:visual.muted, colorBorder:visual.border, borderRadius:visual.settings.radius, fontSize:15,fontSizeSM:13,fontFamily: 'Segoe UI, Microsoft YaHei UI, Microsoft YaHei, sans-serif' } }));
const permissionScope=computed(()=>auth.status?.user?.permissions?.join('|')??'');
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
let reconciling=false;async function reconcile(){if(reconciling||!auth.status?.authenticated)return;reconciling=true;try{const status=await auth.refresh();if(!status?.authenticated){tabs.reset();await router.replace('/login');}else if(!canVisit(status,route.path))await router.replace(accountHome(status));}finally{reconciling=false;}}
onMounted(()=>{window.addEventListener('studio-session-expired',sessionExpired);window.addEventListener('studio-permissions-changed',reconcile);window.addEventListener('focus',reconcile);});onBeforeUnmount(()=>{window.removeEventListener('studio-session-expired',sessionExpired);window.removeEventListener('studio-permissions-changed',reconcile);window.removeEventListener('focus',reconcile);});
</script>
<template>
 <ConfigProvider :theme="antConfig" :locale="zhCN">
  <div v-if="signedIn" class="studio-app">
   <aside class="sidebar" aria-label="主导航">
    <RouterLink :to="home" class="brand"><StudioLogo/><div><strong>跑虫</strong><small>{{isAdmin?'平台管理端':'跑步数据中心'}}</small></div></RouterLink>
    <div v-if="isAdmin" class="nav-section">平台管理</div><template v-if="isAdmin"><RouterLink v-if="auth.can('user:read')" to="/admin/users" class="nav-link"><StudioIcon name="dashboard"/>用户管理</RouterLink><RouterLink v-if="auth.can('platform:read')" to="/admin/platforms" class="nav-link"><StudioIcon name="server"/>设备平台</RouterLink><RouterLink v-if="auth.can('permission:manage')" to="/admin/permissions" class="nav-link"><StudioIcon name="settings"/>权限管理</RouterLink><RouterLink v-if="auth.can('settings:read')" to="/admin/settings" class="nav-link"><StudioIcon name="settings"/>系统配置</RouterLink></template><div v-else class="nav-section">我的跑步</div>
    <RouterLink v-if="!isAdmin&&auth.can('running:access')" to="/dashboard" class="nav-link"><StudioIcon name="dashboard" />工作台</RouterLink>
    <RouterLink v-if="!isAdmin&&auth.can('running:access')" to="/activities" class="nav-link" :class="{active:route.path.startsWith('/activities')}"><StudioIcon name="run" />运动记录</RouterLink>
    <RouterLink v-if="!isAdmin&&auth.can('running:access')" to="/analytics" class="nav-link"><StudioIcon name="dashboard" />数据分析</RouterLink>
    <RouterLink v-if="!isAdmin&&auth.can('device:manage')" to="/devices" class="nav-link"><StudioIcon name="server" />设备管理</RouterLink>
    <div class="sidebar-note runner-note"><StudioIcon name="run" /><p>{{isAdmin?'让每一位跑者安心出发':'小小跑虫，坚持向前。'}}</p></div>
   </aside>
   <aside class="appearance-floating" aria-label="外观快捷设置"><button class="studio-button" type="button" aria-label="外观设置" title="外观设置" @click="themePanelOpen=true"><StudioIcon name="settings"/></button><button class="studio-button" id="theme-toggle" type="button" :aria-label="appearance.theme==='dark'?'切换到亮色模式':'切换到暗色模式'" :title="appearance.theme==='dark'?'切换到亮色模式':'切换到暗色模式'" :aria-pressed="appearance.theme==='dark'" @click="appearance.toggle"><StudioIcon :name="appearance.theme==='dark'?'sun':'moon'"/></button></aside>
   <div class="workspace">
    <header class="topbar"><div class="breadcrumb"><span>跑虫</span><span>/</span><strong>{{title}}</strong></div><div class="top-actions"><ProfileAccount :key="accountScope" @logout="logout"/></div></header>
    <WorkspaceTabs />
    <main><WorkspaceView :key="accountScope"/></main>
    <footer><span>跑虫</span><span>保持热爱，跑好每一步。</span></footer>
   </div>
  </div>
  <div v-else class="login-shell"><button class="studio-button login-theme" type="button" :aria-label="appearance.theme === 'dark' ? '切换到亮色模式' : '切换到暗色模式'" @click="appearance.toggle"><StudioIcon :name="appearance.theme === 'dark' ? 'sun' : 'moon'" />{{appearance.theme==='dark'?'亮色模式':'暗色模式'}}</button><RouterView v-if="['/login','/register'].includes(route.path)" /></div>
 <AppearancePanel v-if="themePanelOpen" v-model:open="themePanelOpen"/>
 </ConfigProvider>
</template>

<style scoped>
.appearance-floating{position:fixed;right:12px;top:48%;transform:translateY(-50%);z-index:900;display:flex;flex-direction:column;gap:4px;padding:5px;border:1px solid var(--border);border-radius:12px;background:var(--surface);box-shadow:0 4px 18px #14284a12}.appearance-floating .studio-button{display:grid;place-items:center;width:34px;height:34px;padding:0;border:0;background:transparent}.appearance-floating .studio-button:hover{background:var(--blue-soft)}.appearance-floating svg{width:18px;height:18px}@media(max-width:760px){.appearance-floating{top:auto;bottom:88px;transform:none}}
</style>