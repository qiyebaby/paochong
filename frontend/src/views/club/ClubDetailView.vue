<script setup lang="ts">
import {computed,onActivated,onBeforeUnmount,onMounted,ref,watch} from 'vue';
import {useRoute,useRouter} from 'vue-router';
import {Empty,Spin,Tabs,message} from 'ant-design-vue';
import {clubManageApi,clubTypeLabels,joinTypeLabels,roleLabels,type ClubCard as Club} from '../../api/club';
import {errorMessage} from '../../api/client';
import {toastOnError} from '../../error-toast';
import StudioIcon from '../../components/StudioIcon.vue';
import ClubEditor from './ClubEditor.vue';
const route=useRoute();const router=useRouter();
const club=ref<Club>();const loading=ref(false);const editorOpen=ref(false);const tab=ref('activity');
const logoFailed=ref(false);
const error=ref('');toastOnError(error);
let active=false;let request=0;
const isOwner=computed(()=>club.value?.myRole==='OWNER');
const isMember=computed(()=>!!club.value?.myRole);
function km(m:number){return (m/1000).toFixed(1);}
function date(value:string){return new Date(value).toLocaleDateString('zh-CN',{year:'numeric',month:'long',day:'numeric'});}
async function load(){
 const id=++request;loading.value=true;
 try{const result=await clubManageApi.detail(String(route.params.id));if(id===request){club.value=result;logoFailed.value=false;error.value='';}}
 catch(cause){if(id===request)error.value=errorMessage(cause);}
 finally{if(id===request)loading.value=false;}
}
function saved(updated:Club){club.value=updated;}
async function copyCode(){
 if(!club.value)return;
 try{await navigator.clipboard.writeText(club.value.clubCode);message.success('跑团编码已复制：'+club.value.clubCode);}
 catch{message.error('复制失败，请手动复制编码');}
}
const tabs=[
 {key:'activity',label:'跑团动态',hint:'成员最近的跑步记录将在数据共享批次开放，届时只展示成员授权共享的记录。'},
 {key:'members',label:'成员列表',hint:'成员名单与近30天跑量将在成员管理批次开放。'},
 {key:'ranking',label:'排行榜',hint:'周、月、累计排行榜将在排行榜批次开放。'},
 {key:'compare',label:'数据对比',hint:'2～4 名成员的数据对比将在排行榜批次开放。'},
];
function start(){if(active)return;active=true;void load();}
function stop(){active=false;++request;}
watch(()=>route.params.id,()=>{if(active)void load();});
onMounted(start);onActivated(start);onBeforeUnmount(stop);
</script>
<template>
 <Spin :spinning="loading">
  <template v-if="club">
   <button type="button" class="back-button" @click="router.push('/club/plaza')">← 返回跑团广场</button>
   <section class="club-hero">
    <img v-if="club.logo&&!logoFailed" class="hero-logo" :src="club.logo" alt="" referrerpolicy="no-referrer" @error="logoFailed=true"/>
    <div v-else class="hero-logo fallback">{{club.name.trim().slice(0,1)||'跑'}}</div>
    <div class="hero-main">
     <div class="hero-title"><h1>{{club.name}}</h1>
      <span v-if="club.myRole" class="role-tag">{{roleLabels[club.myRole]??club.myRole}}</span>
      <span v-else-if="club.joinStatus==='PENDING'" class="role-tag muted">申请待审核</span>
      <span v-else-if="club.joinStatus==='INVITED'" class="role-tag muted">已收到邀请</span></div>
     <p class="hero-desc">{{club.description||'这个跑团还没有填写简介。'}}</p>
     <div class="hero-meta">
      <span><StudioIcon name="users"/>团长 {{club.ownerNickname}}</span>
      <span>{{club.memberCount}} 名成员</span>
      <span>{{clubTypeLabels[club.clubType]??club.clubType}}</span>
      <span>{{joinTypeLabels[club.joinType]??club.joinType}}</span>
      <span v-if="club.region">{{club.region}}</span>
      <span>创建于 {{date(club.createdAt)}}</span>
      <button type="button" class="code-button" @click="copyCode">编码 {{club.clubCode}} · 复制</button>
     </div>
    </div>
    <button v-if="isOwner" type="button" class="studio-button hero-edit" @click="editorOpen=true">修改资料</button>
   </section>
   <section v-if="club.announcement" class="announcement panel"><strong>跑团公告</strong><p>{{club.announcement}}</p></section>
   <section class="stat-grid">
    <div class="stat-card"><span>本周总跑量</span><strong>{{km(club.weekDistanceM)}}<small> km</small></strong></div>
    <div class="stat-card"><span>本月总跑量</span><strong>{{km(club.monthDistanceM)}}<small> km</small></strong></div>
    <div class="stat-card"><span>累计总跑量</span><strong>{{km(club.totalDistanceM)}}<small> km</small></strong></div>
    <div class="stat-card"><span>本月人均跑量</span><strong>{{km(club.monthAverageDistanceM)}}<small> km</small></strong></div>
    <div class="stat-card"><span>本月活跃成员</span><strong>{{club.monthActiveMembers}}<small> / {{club.memberCount}} 人</small></strong></div>
   </section>
   <section class="panel tab-panel">
    <Tabs v-model:active-key="tab">
     <Tabs.TabPane v-for="item in tabs" :key="item.key" :tab="item.label">
      <Empty :description="item.hint"/>
     </Tabs.TabPane>
     <Tabs.TabPane v-if="isOwner||isMember" key="settings" tab="跑团设置">
      <Empty :description="isOwner?'成员审核、邀请与副团长设置将在成员管理批次开放；跑团资料可通过右上角「修改资料」编辑。':'退出跑团等成员设置将在成员管理批次开放。'"/>
     </Tabs.TabPane>
    </Tabs>
   </section>
  </template>
  <Empty v-else-if="!loading" description="跑团不存在或暂时无法加载">
   <button type="button" class="studio-button primary" @click="router.push('/club/plaza')">返回跑团广场</button>
  </Empty>
 </Spin>
 <ClubEditor v-model:open="editorOpen" :club="club" @saved="saved"/>
</template>
<style scoped>
.back-button{margin-bottom:14px;padding:0;border:0;background:none;color:var(--blue-text);cursor:pointer;font-size:13px}
.club-hero{display:flex;align-items:center;gap:22px;padding:26px 28px;border-radius:14px;color:#fff;background:linear-gradient(120deg,#1d4ed8,#2563eb 55%,#38bdf8);box-shadow:0 10px 28px #2563eb33;margin-bottom:18px}
.hero-logo{width:84px;height:84px;border-radius:18px;object-fit:cover;flex-shrink:0;background:#fff}
.hero-logo.fallback{display:grid;place-items:center;font-size:36px;font-weight:700;color:#2563eb;background:#ffffffee}
.hero-main{flex:1;min-width:0}.hero-title{display:flex;align-items:center;gap:12px;flex-wrap:wrap}.hero-title h1{margin:0;font-size:26px}
.role-tag{padding:3px 12px;border-radius:999px;background:#ffffff33;font-size:12px}.role-tag.muted{background:#ffffff22}
.hero-desc{margin:8px 0 0;color:#dbeafe;font-size:13px;line-height:1.6}
.hero-meta{display:flex;align-items:center;gap:16px;flex-wrap:wrap;margin-top:14px;font-size:12px;color:#dbeafe}
.hero-meta span{display:flex;align-items:center;gap:5px}.hero-meta svg{width:14px;height:14px}
.code-button{padding:3px 11px;border:1px solid #ffffff88;border-radius:999px;background:#ffffff22;color:#fff;cursor:pointer;font-size:12px;font-family:Consolas,monospace}
.hero-edit{flex-shrink:0;background:#fff;border-color:#fff;color:#1d4ed8}
.announcement{padding:16px 22px;margin-bottom:18px;border-radius:12px}.announcement strong{font-size:14px}
.announcement p{margin:6px 0 0;color:var(--muted);font-size:13px;line-height:1.7;white-space:pre-wrap}
.stat-grid{display:grid;grid-template-columns:repeat(5,minmax(0,1fr));gap:16px;margin-bottom:18px}
.stat-card{background:var(--surface);border:1px solid var(--border);border-radius:12px;padding:18px 20px;box-shadow:var(--shadow)}
.stat-card span{display:block;font-size:12px;color:var(--muted);margin-bottom:6px}
.stat-card strong{font-size:25px;font-weight:700;color:var(--blue-text)}.stat-card small{font-size:13px;font-weight:500;color:var(--muted)}
.tab-panel{padding:8px 24px 24px;border-radius:12px}
.studio-button.primary{background:var(--blue);border-color:var(--blue);color:#fff}
@media(max-width:1100px){.stat-grid{grid-template-columns:repeat(3,minmax(0,1fr))}}
@media(max-width:760px){.stat-grid{grid-template-columns:repeat(2,minmax(0,1fr))}.club-hero{flex-wrap:wrap}}
</style>
