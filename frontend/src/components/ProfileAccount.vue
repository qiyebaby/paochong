<script setup lang="ts">
import {computed,defineAsyncComponent,onBeforeUnmount,ref,watch} from 'vue';
import {Button,Dropdown,Menu,Modal} from 'ant-design-vue';
import {toastOnError} from '../error-toast';
import {profileApi,type UserProfile} from '../api/profile';
import {useAuthStore} from '../stores/auth';
import {useRoute,useRouter} from 'vue-router';
import {errorMessage} from '../api/client';
import defaultAvatar from '../assets/images/logo-mark.webp';
const ProfileSettings=defineAsyncComponent(()=>import('./ProfileSettings.vue'));
const emit=defineEmits<{(event:'logout'):void}>();
const auth=useAuthStore();const router=useRouter();const route=useRoute();const profile=ref<UserProfile>();const open=ref(false);const prompt=ref(false);const loading=ref(false);const error=ref('');toastOnError(error);const avatarFailed=ref(false);
const dropdownOpen=ref(false);const reminderOpen=ref(false);
const keyLabels:Record<string,string>={weightKg:'体重',maxHeartRate:'最大心率',restingHeartRate:'静息心率'};
const keyMissing=computed(()=>(profile.value?.missingFields??[]).filter(field=>field in keyLabels).map(field=>keyLabels[field]));
const WEEK_MS=7*24*60*60*1000;
function reminderKey(id:string){return 'paochong-profile-reminder-'+id;}
function reminderDue(id:string){try{const at=Number(localStorage.getItem(reminderKey(id))??0);return !at||Date.now()-at>=WEEK_MS;}catch{return true;}}
function recordReminder(id:string){try{localStorage.setItem(reminderKey(id),String(Date.now()));}catch{/* local record is best-effort; backend also enforces weekly */}}
function dismissReminder(){reminderOpen.value=false;if(auth.status?.user?.id)recordReminder(auth.status.user.id);}
function goCompleteProfile(){dismissReminder();void router.push('/profile?tab=profile');}
const impersonating=computed(()=>{try{return !!sessionStorage.getItem('paochong-impersonate-token');}catch{return false;}});
const nickname=computed(()=>profile.value?.nickname??(auth.status?.user?.nickname&&auth.status.user.nickname!==auth.status.user.username?auth.status.user.nickname:'跑虫'));
const avatar=computed(()=>!avatarFailed.value&&profile.value?.avatar?profile.value.avatar:defaultAvatar);
let alive=true;let generation=0;let reminder:ReturnType<typeof setTimeout>|undefined;let refresh:ReturnType<typeof setInterval>|undefined;
async function load(){const id=++generation;loading.value=true;try{const value=await profileApi.get();if(id===generation){profile.value=value;auth.profileGender(value.userId,value.gender);error.value='';}}catch(cause){if(id===generation)error.value=errorMessage(cause);}finally{if(id===generation)loading.value=false;}}
async function claim(){await load();if(!alive||profile.value?.userId!==auth.status?.user?.id||open.value||!keyMissing.value.length||auth.status?.user?.role!=='USER'||route.path==='/profile')return;const owner=auth.status.user.id;if(!reminderDue(owner))return;try{const result=await profileApi.reminder();if(alive&&auth.status?.user?.id===owner&&result.show){recordReminder(owner);reminderOpen.value=true;}}catch{/* A reminder failure must never interrupt navigation. */}}
async function edit(){if(reminder)clearTimeout(reminder);prompt.value=false;open.value=true;await load();}
function menuClick(item:{key:string|number}){dropdownOpen.value=false;if(item.key==='profile'){if(auth.status?.user?.role==='ADMIN')void edit();else void router.push('/profile');}else if(item.key==='logout')emit('logout');}
function close(){open.value=false;prompt.value=false;reminderOpen.value=false;}
async function saved(value:UserProfile){profile.value=value;auth.profileGender(value.userId,value.gender);close();await auth.refresh();}
watch(()=>auth.status?.user?.id,()=>{generation++;profile.value=undefined;close();if(reminder)clearTimeout(reminder);if(auth.status?.authenticated){void load();reminder=setTimeout(()=>{reminder=undefined;void claim();},1800);}},{immediate:true});
watch(()=>profile.value?.avatar,()=>avatarFailed.value=false);
watch(open,value=>{if(refresh)clearInterval(refresh);refresh=undefined;if(value)refresh=setInterval(()=>{if(document.visibilityState==='visible')void load();},10000);});
onBeforeUnmount(()=>{alive=false;generation++;if(reminder)clearTimeout(reminder);if(refresh)clearInterval(refresh);});
</script>
<template>
 <Dropdown v-model:open="dropdownOpen" :trigger="['click']" placement="bottomRight"><button class="profile-account-trigger" type="button" :aria-label="'账户菜单：'+nickname" aria-haspopup="menu" :aria-expanded="dropdownOpen"><img :src="avatar" alt="" referrerpolicy="no-referrer" @error="avatarFailed=true"/><span>{{nickname}}</span><svg class="profile-menu-arrow" viewBox="0 0 16 16" aria-hidden="true"><path d="m4 6 4 4 4-4"/></svg></button><template #overlay><Menu class="profile-account-menu" @click="menuClick"><Menu.Item key="identity" disabled>{{nickname}} · {{auth.status?.user?.role==='ADMIN'?'管理端':'用户端'}}</Menu.Item><Menu.Divider/><Menu.Item key="profile">{{auth.status?.user?.role==='ADMIN'?'个人信息':'个人中心'}}</Menu.Item><Menu.Item key="logout" danger>{{impersonating?'退出该身份':'退出登录'}}</Menu.Item></Menu></template></Dropdown>
 <Modal :open="reminderOpen" title="完善关键跑步数据" :footer="null" centered :width="440" @cancel="dismissReminder"><p>你还有关键数据未填写：<strong>{{keyMissing.join('、')}}</strong>。</p><p>体重、最大心率和静息心率会影响心率分区、训练负荷与功率估算，补齐后数据分析会更准确。</p><div style="display:flex;justify-content:flex-end;gap:8px;margin-top:16px"><Button @click="dismissReminder">稍后完善</Button><Button type="primary" @click="goCompleteProfile">去完善</Button></div><p style="margin:12px 0 0;color:var(--muted);font-size:12px">关闭后一周内不再提醒。</p></Modal>
 <ProfileSettings v-if="open&&profile" :profile="profile" :prompt="prompt" @close="close" @saved="saved"/>
 <Modal v-else-if="open" :open="true" title="个人信息设置" :footer="null" @cancel="close"><p>{{loading?'正在读取个人信息…':'个人信息读取失败，请重新读取'}}</p><Button :loading="loading" @click="load">重新读取</Button></Modal>
</template>
<style scoped>
.profile-account-trigger{display:flex;align-items:center;gap:8px;min-width:0;padding:5px 8px;border:1px solid transparent;border-radius:10px;background:transparent;color:var(--text);cursor:pointer}.profile-account-trigger:hover,.profile-account-trigger:focus-visible{background:var(--blue-soft);border-color:var(--blue);outline:none}.profile-account-trigger>img{width:32px;height:32px;border-radius:50%;object-fit:cover;background:white;flex-shrink:0}.profile-account-trigger>span{max-width:120px;overflow:hidden;text-overflow:ellipsis;white-space:nowrap;font-size:13px;font-weight:600}.profile-account-trigger>small{font-size:10px;padding:3px 6px;border-radius:5px;background:var(--blue-soft);color:var(--blue-text);white-space:nowrap}@media(max-width:760px){.profile-account-trigger{padding:3px;gap:5px}.profile-account-trigger>span{max-width:76px}.profile-account-trigger>small{display:none}}@media(max-width:520px){.profile-account-trigger>span{display:none}}
.profile-menu-arrow{width:14px;height:14px;fill:none;stroke:currentColor;stroke-width:1.5;flex-shrink:0}.profile-account-menu{min-width:180px}
</style>
