<script setup lang="ts">
import {onActivated,onMounted,ref} from 'vue';
import {useRouter} from 'vue-router';
import {Empty,Spin,message} from 'ant-design-vue';
import {clubMemberApi,type ClubNotificationCenter} from '../../api/club';
import {errorMessage} from '../../api/client';
import {toastOnError} from '../../error-toast';
const router=useRouter();
defineProps<{embedded?:boolean}>();
const center=ref<ClubNotificationCenter>();const loading=ref(false);const acting=ref('');
const error=ref('');toastOnError(error);
function dateTime(v:string){return new Date(v).toLocaleString('zh-CN',{month:'numeric',day:'numeric',hour:'2-digit',minute:'2-digit'});}
async function load(){
 loading.value=true;
 try{
  center.value=await clubMemberApi.notifications();error.value='';
  // 打开通知列表即标已读，红点消失；待处理事项仍保留在列表中处理。
  if(center.value.unreadCount>0){
   await clubMemberApi.markNotificationsRead().catch(()=>undefined);
   window.dispatchEvent(new Event('club-notifications-changed'));
  }
 }
 catch(cause){error.value=errorMessage(cause);}
 finally{loading.value=false;}
}
function openItem(item:{link:string|null;clubId:string|null}){
 void router.push(item.link||(item.clubId?'/club/'+item.clubId:'/profile?tab=notifications'));
}
async function respond(id:string,clubId:string,accept:boolean){
 acting.value=id;
 try{
  const result=accept?await clubMemberApi.acceptInvitation(id):await clubMemberApi.rejectInvitation(id);
  message.success(result.message);window.dispatchEvent(new Event('club-notifications-changed'));window.dispatchEvent(new Event('club-notifications-changed'));await load();
  if(accept)void router.push('/club/'+clubId);
 }catch(cause){message.error(errorMessage(cause));}
 finally{acting.value='';}
}
onMounted(load);onActivated(load);
</script>
<template>
 <section v-if="!embedded" class="page-head">
  <div><h1>跑团通知</h1><p>跑友申请、入团邀请、待审核申请和申请结果都在这里处理。</p></div>
  <span v-if="center&&center.pendingCount" class="pending">{{center.pendingCount}} 条待处理</span>
 </section>
 <Spin :spinning="loading">
  <section v-if="center&&center.invitations.length" class="panel block">
   <h2>待处理邀请</h2>
   <div v-for="invitation in center.invitations" :key="invitation.id" class="item">
    <span class="person"><img v-if="invitation.clubLogo" :src="invitation.clubLogo" alt=""/><i v-else>{{invitation.clubName.slice(0,1)}}</i>
     <span><strong>{{invitation.clubName}}</strong>
      <small>{{invitation.inviterNickname}} 邀请你加入 · {{dateTime(invitation.createdAt)}}<template v-if="invitation.expiresAt"> · 有效期至 {{dateTime(invitation.expiresAt)}}</template></small></span></span>
    <span class="actions">
     <button type="button" class="studio-button primary" :disabled="!!acting" @click="respond(invitation.id,invitation.clubId,true)">接受邀请</button>
     <button type="button" class="studio-button danger" :disabled="!!acting" @click="respond(invitation.id,invitation.clubId,false)">拒绝</button>
    </span>
   </div>
  </section>
  <section class="panel block">
   <h2>全部通知</h2>
   <div v-if="center&&center.items.length" class="list">
    <button v-for="item in center.items" :key="item.type+item.refId+item.createdAt" type="button" class="notice"
     @click="openItem(item)">
     <span><strong><i v-if="item.unread" class="unread-dot" title="未读"></i>{{item.title}}</strong><small>{{item.detail}}</small></span>
     <time>{{dateTime(item.createdAt)}}</time>
    </button>
   </div>
   <Empty v-else-if="!loading" description="暂无通知"/>
  </section>
 </Spin>
</template>
<style scoped>
.page-head{display:flex;align-items:flex-start;justify-content:space-between;gap:16px;margin-bottom:18px}
.page-head h1{margin:0;font-size:24px}.page-head p{margin:6px 0 0;color:var(--muted);font-size:13px}
.pending{padding:5px 14px;border-radius:999px;background:#fef3c7;color:#b45309;font-size:13px;font-weight:600}
.block{padding:20px 24px;border-radius:12px;margin-bottom:18px}.block h2{margin:0 0 14px;font-size:17px}
.item{display:flex;align-items:center;justify-content:space-between;gap:14px;padding:14px 16px;border:1px solid var(--border);border-radius:10px;margin-top:10px}
.person{display:flex;align-items:center;gap:12px}.person img,.person i{width:44px;height:44px;border-radius:12px;object-fit:cover;flex-shrink:0}
.person i{display:grid;place-items:center;font-style:normal;font-weight:700;font-size:18px;color:#fff;background:linear-gradient(135deg,#2563eb,#38bdf8)}
.person strong{display:block}.person small{display:block;color:var(--muted);font-size:12px;margin-top:3px}
.actions{display:flex;gap:8px;flex-shrink:0}
.studio-button.primary{background:var(--accent);border-color:var(--accent);color:var(--on-accent,#fff)}
.studio-button.danger{color:#dc2626;border-color:#fecaca}
.list{display:grid;gap:10px}
.notice{display:flex;align-items:center;justify-content:space-between;gap:14px;width:100%;padding:14px 16px;border:1px solid var(--border);border-radius:10px;background:var(--surface);color:inherit;text-align:left;cursor:pointer}
.notice:hover{border-color:var(--blue)}.notice strong{display:block;font-size:14px}
.unread-dot{display:inline-block;width:8px;height:8px;border-radius:50%;background:#dc2626;margin-right:7px;vertical-align:2px}
.notice small{display:block;color:var(--muted);font-size:12px;margin-top:3px}.notice time{color:var(--muted);font-size:12px;flex-shrink:0}
</style>
