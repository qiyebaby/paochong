<script setup lang="ts">
import {computed,onActivated,onMounted,ref,watch} from 'vue';
import {Empty,Input,Modal,Select,Spin,message} from 'ant-design-vue';
import {useRouter} from 'vue-router';
import {clubApi,clubMemberApi,operationLabels,roleLabels,type ClubApplication,type ClubMember,type ClubOperationLog,type ClubVisibility,type RunnerSearchResult} from '../../api/club';
import {errorMessage} from '../../api/client';
const props=defineProps<{clubId:string;myRole:string|null;mode:'members'|'settings'}>();
const emit=defineEmits<{(e:'changed'):void}>();
const router=useRouter();
function openHomepage(member:ClubMember){
 if(!member.self&&member.homepageVisible===false){message.info('对方已关闭跑友主页');return;}
 void router.push({path:'/profile/friend/'+member.userId,query:{from:'club',clubId:props.clubId}});
}
const visibility=ref<ClubVisibility|null>(null);const savingVisibility=ref(false);
const visibilityOptions=[{value:'MEMBER',label:'全部成员可见'},{value:'MANAGER',label:'仅团长和副团长可见'}];
const visibilityItems:{key:keyof ClubVisibility;label:string;hint:string}[]=[
 {key:'memberList',label:'成员列表',hint:'成员昵称、编码与跑量汇总'},
 {key:'feed',label:'跑团动态',hint:'成员共享的跑步记录动态与详情'},
 {key:'leaderboard',label:'跑团排行榜',hint:'本周/本月/累计排名'},
 {key:'compare',label:'数据对比',hint:'成员之间的数据对比'},
];
async function saveVisibility(){
 if(!visibility.value||savingVisibility.value)return;
 savingVisibility.value=true;
 try{visibility.value=await clubMemberApi.updateVisibility(props.clubId,visibility.value);
  message.success('跑团可见范围已保存');emit('changed');}
 catch(cause){message.error(errorMessage(cause));}
 finally{savingVisibility.value=false;}
}
const loading=ref(false);const acting=ref('');
const members=ref<ClubMember[]>([]);const applications=ref<ClubApplication[]>([]);const logs=ref<ClubOperationLog[]>([]);
const keyword=ref('');const inviteCode=ref('');const invitePreview=ref<RunnerSearchResult|null>(null);const searching=ref(false);
const isOwner=computed(()=>props.myRole==='OWNER');
const isManager=computed(()=>props.myRole==='OWNER'||props.myRole==='ADMIN');
function km(m:number){return (m/1000).toFixed(1);}
function date(v:string){return new Date(v).toLocaleDateString('zh-CN');}
function dateTime(v:string){return new Date(v).toLocaleString('zh-CN',{month:'numeric',day:'numeric',hour:'2-digit',minute:'2-digit'});}
async function load(){
 loading.value=true;
 try{
  members.value=await clubMemberApi.members(props.clubId,keyword.value.trim());
  if(props.mode==='settings'&&isManager.value){
   applications.value=await clubMemberApi.applications(props.clubId);
   logs.value=await clubMemberApi.logs(props.clubId);
   visibility.value=await clubMemberApi.visibility(props.clubId);
  }
 }catch(cause){message.error(errorMessage(cause));}
 finally{loading.value=false;}
}
async function run(key:string,action:()=>Promise<{message:string}>){
 acting.value=key;
 try{const result=await action();message.success(result.message);window.dispatchEvent(new Event('club-notifications-changed'));window.dispatchEvent(new Event('club-notifications-changed'));await load();emit('changed');}
 catch(cause){message.error(errorMessage(cause));}
 finally{acting.value='';}
}
function confirm(title:string,content:string,action:()=>Promise<{message:string}>,key:string){
 Modal.confirm({title,content,okText:'确认',cancelText:'取消',okButtonProps:{danger:true},
  onOk:()=>run(key,action)});
}
async function searchInvitee(){
 const code=inviteCode.value.trim();if(!code)return;
 searching.value=true;invitePreview.value=null;
 try{
  const results=await clubApi.search(code);
  invitePreview.value=results.find(r=>r.runnerCode.toUpperCase()===code.toUpperCase())??null;
  if(!invitePreview.value)message.warning('未找到该跑友编码对应的用户');
 }catch(cause){message.error(errorMessage(cause));}
 finally{searching.value=false;}
}
async function invite(){
 if(!invitePreview.value)return;
 await run('invite',()=>clubMemberApi.invite(props.clubId,invitePreview.value!.runnerCode));
 inviteCode.value='';invitePreview.value=null;
}
watch(()=>props.mode,load);
onMounted(load);onActivated(load);watch(()=>props.clubId,load);
defineExpose({load});
</script>
<template>
 <Spin :spinning="loading">
  <template v-if="mode==='members'">
   <div class="toolbar">
    <Input v-model:value="keyword" placeholder="搜索成员昵称或跑友编码" allow-clear style="max-width:320px" @press-enter="load" @change="keyword===''&&load()"/>
    <button type="button" class="studio-button" @click="load">搜索</button>
    <span class="hint">共 {{members.length}} 名成员，跑量只统计成员授权共享的记录</span>
   </div>
   <div v-if="members.length" class="member-table">
    <div class="row head"><span>成员</span><span>身份</span><span>近30天</span><span>本月</span><span>累计</span><span>加入时间</span><span>主页</span></div>
    <div v-for="member in members" :key="member.userId" class="row">
     <span class="person clickable" :title="member.self||member.homepageVisible!==false?'查看主页':'对方已关闭跑友主页'" @click="openHomepage(member)"><img v-if="member.avatar" :src="member.avatar" alt=""/><i v-else>{{member.nickname.slice(0,1)}}</i>
      <span><strong>{{member.nickname}}{{member.self?'（我）':''}}</strong><small>{{member.runnerCode||'—'}}</small></span></span>
     <span><em class="role" :class="member.role.toLowerCase()">{{roleLabels[member.role]??member.role}}</em></span>
     <span>{{km(member.last30DistanceM)}} km</span><span>{{km(member.monthDistanceM)}} km</span>
     <span>{{km(member.totalDistanceM)}} km</span><span>{{date(member.joinedAt)}}</span>
     <span><button v-if="member.self||member.homepageVisible!==false" type="button" class="studio-button" @click="openHomepage(member)">查看主页</button>
      <small v-else class="hint">主页已关闭</small></span>
    </div>
   </div>
   <Empty v-else description="暂无成员"/>
  </template>

  <template v-else>
   <section v-if="isManager&&visibility" class="block">
    <h3>跑团信息可见范围</h3>
    <p class="hint">设置团内信息谁能看；非成员本来就看不到以下内容。成员个人数据仍遵循各自的数据共享设置。</p>
    <div class="visibility-list">
     <div v-for="item in visibilityItems" :key="item.key" class="visibility-row">
      <span><strong>{{item.label}}</strong><small>{{item.hint}}</small></span>
      <Select v-model:value="visibility[item.key]" :options="visibilityOptions" style="width:210px"/>
     </div>
    </div>
    <button type="button" class="studio-button primary" :disabled="savingVisibility" @click="saveVisibility">{{savingVisibility?'保存中…':'保存可见范围'}}</button>
   </section>

   <section v-if="isManager" class="block">
    <h3>邀请成员</h3>
    <p class="hint">输入对方跑友编码（PC-XXXXXXXX）查询后邀请，对方在「我的跑团 · 通知」中接受，邀请 7 天有效。</p>
    <div class="toolbar">
     <Input v-model:value="inviteCode" placeholder="如 PC-8F29A6D1" style="max-width:260px" @press-enter="searchInvitee"/>
     <button type="button" class="studio-button" :disabled="searching" @click="searchInvitee">{{searching?'查询中…':'查询跑友'}}</button>
    </div>
    <div v-if="invitePreview" class="preview">
     <span class="person"><i>{{invitePreview.nickname.slice(0,1)}}</i><span><strong>{{invitePreview.nickname}}</strong>
      <small>{{invitePreview.runnerCode}} · 近30天 {{km(invitePreview.last30DistanceM)}} km · 已加入 {{invitePreview.clubCount}} 个跑团</small></span></span>
     <button type="button" class="studio-button primary" :disabled="acting==='invite'" @click="invite">邀请加入</button>
    </div>
   </section>

   <section v-if="isManager" class="block">
    <h3>入团申请<span v-if="applications.length" class="badge">{{applications.length}}</span></h3>
    <div v-if="applications.length" class="list">
     <div v-for="app in applications" :key="app.id" class="item">
      <span class="person"><i>{{app.nickname.slice(0,1)}}</i><span><strong>{{app.nickname}}</strong>
       <small>{{app.runnerCode||'—'}} · 近30天 {{km(app.last30DistanceM)}} km · 累计 {{km(app.totalDistanceM)}} km · {{dateTime(app.createdAt)}}</small>
       <small v-if="app.message">申请说明：{{app.message}}</small></span></span>
      <span class="actions">
       <button type="button" class="studio-button primary" :disabled="!!acting" @click="run('app'+app.id,()=>clubMemberApi.approve(clubId,app.id))">同意</button>
       <button type="button" class="studio-button danger" :disabled="!!acting"
        @click="confirm('拒绝申请','确定拒绝 '+app.nickname+' 的入团申请吗？',()=>clubMemberApi.reject(clubId,app.id),'app'+app.id)">拒绝</button>
      </span>
     </div>
    </div>
    <Empty v-else description="暂无待审核申请"/>
   </section>

   <section v-if="isManager" class="block">
    <h3>成员管理</h3>
    <div class="list">
     <div v-for="member in members" :key="member.userId" class="item">
      <span class="person"><i>{{member.nickname.slice(0,1)}}</i><span><strong>{{member.nickname}}{{member.self?'（我）':''}}</strong>
       <small>{{member.runnerCode||'—'}} · {{roleLabels[member.role]??member.role}} · 加入于 {{date(member.joinedAt)}}</small></span></span>
      <span class="actions">
       <button v-if="isOwner&&member.role==='MEMBER'" type="button" class="studio-button" :disabled="!!acting"
        @click="run('role'+member.userId,()=>clubMemberApi.changeRole(clubId,member.userId,'ADMIN'))">设为副团长</button>
       <button v-if="isOwner&&member.role==='ADMIN'" type="button" class="studio-button" :disabled="!!acting"
        @click="run('role'+member.userId,()=>clubMemberApi.changeRole(clubId,member.userId,'MEMBER'))">取消副团长</button>
       <button v-if="!member.self&&member.role!=='OWNER'&&(isOwner||(isManager&&member.role==='MEMBER'))" type="button" class="studio-button danger" :disabled="!!acting"
        @click="confirm('移除成员','确定将 '+member.nickname+' 移出跑团吗？其历史跑步数据不受影响。',()=>clubMemberApi.remove(clubId,member.userId),'remove'+member.userId)">移除</button>
      </span>
     </div>
    </div>
   </section>

   <section v-if="isManager" class="block">
    <h3>操作日志</h3>
    <div v-if="logs.length" class="logs">
     <div v-for="log in logs" :key="log.id" class="log-row">
      <span class="log-time">{{dateTime(log.createdAt)}}</span>
      <span><strong>{{log.operatorNickname}}</strong> {{operationLabels[log.operationType]??log.operationType}}
       <template v-if="log.targetNickname&&log.targetNickname!==log.operatorNickname"> · {{log.targetNickname}}</template>
       <small v-if="log.detail">{{log.detail}}</small></span>
     </div>
    </div>
    <Empty v-else description="暂无操作日志"/>
   </section>
  </template>
 </Spin>
</template>
<style scoped>
.toolbar{display:flex;align-items:center;gap:10px;flex-wrap:wrap;margin-bottom:14px}
.hint{color:var(--muted);font-size:12px}
.member-table{border:1px solid var(--border);border-radius:10px;overflow:hidden}
.row{display:grid;grid-template-columns:2fr 1fr 1fr 1fr 1fr 1.2fr 1fr;gap:12px;align-items:center;padding:12px 16px;border-top:1px solid var(--border);font-size:13px}
.row:first-child{border-top:0}.row.head{background:var(--blue-soft);color:var(--muted);font-size:12px;font-weight:600}
.person{display:flex;align-items:center;gap:10px;min-width:0}
.person.clickable{cursor:pointer}
.person.clickable:hover strong{color:#197A4E;text-decoration:underline}
.person img,.person i{width:36px;height:36px;border-radius:50%;object-fit:cover;flex-shrink:0}
.person i{display:grid;place-items:center;font-style:normal;font-weight:700;color:#fff;background:linear-gradient(135deg,#2563eb,#38bdf8)}
.person strong{display:block;font-size:14px}.person small{display:block;color:var(--muted);font-size:12px;margin-top:2px}
.role{font-style:normal;padding:2px 10px;border-radius:999px;background:var(--blue-soft);color:var(--blue-text);font-size:12px}
.role.owner{background:#fef3c7;color:#b45309}.role.admin{background:#dcfce7;color:#15803d}
.block{padding:18px 0;border-top:1px solid var(--border)}.block:first-child{border-top:0;padding-top:4px}
.block h3{margin:0 0 10px;font-size:16px}.badge{margin-left:8px;padding:1px 9px;border-radius:999px;background:#dc2626;color:#fff;font-size:12px;vertical-align:2px}
.preview,.item{display:flex;align-items:center;justify-content:space-between;gap:14px;padding:12px 16px;border:1px solid var(--border);border-radius:10px;margin-top:10px}
.list{display:grid;gap:10px}.list .item{margin-top:0}
.actions{display:flex;gap:8px;flex-shrink:0}
.studio-button.primary{background:var(--accent);border-color:var(--accent);color:var(--on-accent,#fff)}
.studio-button.danger{color:#dc2626;border-color:#fecaca}
.visibility-list{display:grid;gap:4px;margin:12px 0 14px}
.visibility-row{display:flex;align-items:center;justify-content:space-between;gap:16px;padding:10px 2px;border-bottom:1px solid var(--border)}
.visibility-row strong{display:block;font-size:14px}
.visibility-row small{color:var(--muted);font-size:12px}
.logs{display:grid;gap:8px;max-height:360px;overflow:auto}
.log-row{display:flex;gap:14px;font-size:13px;padding:8px 12px;border-radius:8px;background:var(--surface-muted,var(--blue-soft))}
.log-row small{display:block;color:var(--muted);margin-top:2px}.log-time{color:var(--muted);flex-shrink:0;font-size:12px;padding-top:2px}
@media(max-width:900px){.row{grid-template-columns:2fr 1fr 1fr 1fr}.row span:nth-child(5),.row span:nth-child(6){display:none}}
</style>
