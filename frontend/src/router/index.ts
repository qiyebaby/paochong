import { createRouter, createWebHistory } from 'vue-router';
import DashboardView from '../views/dashboard/DashboardView.vue';
import {useAuthStore} from '../stores/auth';
import {safeReturnPath,accountHome,canVisit} from './navigation';
import {installTabTransitions} from './tab-transitions';

export const router = createRouter({
  history: createWebHistory(),
  routes: [
    {path:'/',component:()=>import('../views/auth/LoginView.vue')},
    { path: '/dashboard', component: DashboardView, meta: { title: '工作台',requiresAuth:true } },
    { path: '/devices', component: ()=>import('../views/devices/DevicesView.vue'), meta: { title: '设备与数据来源',requiresAuth:true } },
    { path: '/activities', component: ()=>import('../views/activities/ActivitiesView.vue'), meta: { title: '运动记录',requiresAuth:true } },
    { path: '/activities/:id', component: ()=>import('../views/activities/ActivityDetailView.vue'), props:true, meta: { title: '运动详情',requiresAuth:true } },
    { path: '/fit-import', component: ()=>import('../views/fit-import/FitImportView.vue'), meta: { title: '手动导入',requiresAuth:true } },
    { path: '/club', redirect: '/club/plaza' },
    { path: '/club/plaza', component: ()=>import('../views/club/ClubPlazaView.vue'), meta: { title: '跑团广场',requiresAuth:true } },
    { path: '/club/ranking', component: ()=>import('../views/club/ClubRankingView.vue'), meta: { title: '跑团排行榜',requiresAuth:true } },
    { path: '/club/mine', component: ()=>import('../views/club/MyClubCenterView.vue'), meta: { title: '我的跑团',requiresAuth:true } },
    { path: '/profile', component: ()=>import('../views/profile/PersonalCenterView.vue'), meta: { title: '个人中心',requiresAuth:true } },
    { path: '/profile/friend/:id', component: ()=>import('../views/profile/FriendHomeView.vue'), props:true, meta: { title: '跑友主页',requiresAuth:true } },
    { path: '/profile/friend/:id/activities/:activityId', component: ()=>import('../views/activities/ActivityDetailView.vue'), props:(route:any)=>({id:String(route.params.activityId),ownerId:String(route.params.id)}), meta: { title: '运动详情',requiresAuth:true } },
    { path: '/club/notifications', redirect: {path:'/profile',query:{tab:'notifications'}} },
    { path: '/club/my-runner', redirect: {path:'/profile',query:{tab:'friends'}} },
    { path: '/club/:id', component: ()=>import('../views/club/ClubDetailView.vue'), props:true, meta: { title: '跑团详情',requiresAuth:true } },
    { path: '/ranking', component: ()=>import('../views/ranking/GlobalRankingView.vue'), meta: { title: '全站排行榜',requiresAuth:true } },
    { path: '/races', component: ()=>import('../views/race/RaceCalendarView.vue'), meta: { title: '马拉松日历',requiresAuth:true } },
    { path: '/races/:id', component: ()=>import('../views/race/RaceDetailView.vue'), props:true, meta: { title: '赛事详情',requiresAuth:true } },
    { path: '/analytics', component: ()=>import('../views/analytics/RunningAnalyticsView.vue'), meta: { title: '跑步数据分析',requiresAuth:true } },
    {path:'/admin/users',component:()=>import('../views/admin/AdminUsersView.vue'),meta:{title:'用户管理',requiresAuth:true}},
    {path:'/admin/ai-users',component:()=>import('../views/admin/AdminAiUsersView.vue'),meta:{title:'AI 用户管理',requiresAuth:true}},
    {path:'/admin/clubs',component:()=>import('../views/admin/AdminClubsView.vue'),meta:{title:'跑团管理',requiresAuth:true}},
    {path:'/admin/races',component:()=>import('../views/admin/AdminRacesView.vue'),meta:{title:'赛事管理',requiresAuth:true}},
    {path:'/admin/ai-races',component:()=>import('../views/admin/AdminAiRaceView.vue'),meta:{title:'AI赛事助手',requiresAuth:true}},
    {path:'/admin/platforms',component:()=>import('../views/admin/AdminPlatformsView.vue'),meta:{title:'设备平台',requiresAuth:true}},
    {path:'/admin/permissions',component:()=>import('../views/admin/AdminPermissionsView.vue'),meta:{title:'权限管理',requiresAuth:true}},
    {path:'/admin/posters',component:()=>import('../views/admin/AdminPostersView.vue'),meta:{title:'分享海报管理',requiresAuth:true}},
    {path:'/admin/settings',component:()=>import('../views/admin/AdminSettingsView.vue'),meta:{title:'系统配置',requiresAuth:true}},
    {path:'/forbidden',component:()=>import('../views/auth/ForbiddenView.vue'),meta:{title:'访问权限',requiresAuth:true}},
    {path:'/register',component:()=>import('../views/auth/LoginView.vue'),meta:{title:'注册跑虫'}},
    { path: '/login', component: ()=>import('../views/auth/LoginView.vue'), meta: { title: '登录跑虫' } },
    { path: '/:pathMatch(.*)*', redirect: '/dashboard' },
  ],
});
installTabTransitions(router);
router.beforeEach(async to=>{const auth=useAuthStore();const status=await auth.navigationStatus();if(to.path==='/')return accountHome(status);if(to.meta.requiresAuth&&!status?.authenticated)return {path:'/login',query:{redirect:to.path}};if(to.meta.requiresAuth&&!canVisit(status,to.path))return to.path==='/forbidden'?true:'/forbidden';if(['/login','/register'].includes(to.path)&&status?.authenticated)return safeReturnPath(to.query.redirect,status);return true;});
