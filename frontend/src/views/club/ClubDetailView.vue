<script setup lang="ts">
import {computed,onActivated,onBeforeUnmount,onDeactivated,onMounted,ref,watch} from 'vue';
import {useRoute,useRouter} from 'vue-router';
import {Empty,Input,Modal,Spin,Tabs,message} from 'ant-design-vue';
import {clubManageApi,clubMemberApi,clubTypeLabels,joinTypeLabels,roleLabels,type ClubCard as Club} from '../../api/club';
import {errorMessage} from '../../api/client';
import {toastOnError} from '../../error-toast';
import StudioIcon from '../../components/StudioIcon.vue';
import ClubEditor from './ClubEditor.vue';
import ClubMembersPanel from './ClubMembersPanel.vue';
import ClubFeedPanel from './ClubFeedPanel.vue';
import ClubLeaderboardPanel from './ClubLeaderboardPanel.vue';
import ClubComparePanel from './ClubComparePanel.vue';
const route=useRoute();const router=useRouter();
const club=ref<Club>();const loading=ref(false);const editorOpen=ref(false);const tab=ref('activity');
const logoFailed=ref(false);
const error=ref('');toastOnError(error);
let active=false;let request=0;
const isOwner=computed(()=>club.value?.myRole==='OWNER');
const isMember=computed(()=>!!club.value?.myRole);
const isManager=computed(()=>club.value?.myRole==='OWNER'||club.value?.myRole==='ADMIN');
const acting=ref(false);const applyOpen=ref(false);const applyMessage=ref('');
function km(m:number){return (m/1000).toFixed(1);}
function date(value:string){return new Date(value).toLocaleDateString('zh-CN',{year:'numeric',month:'long',day:'numeric'});}
async function load(){
 if(!route.params.id)return;
 const id=++request;loading.value=true;
 try{const result=await clubManageApi.detail(String(route.params.id));if(id===request){club.value=result;logoFailed.value=false;error.value='';}}
 catch(cause){if(id===request)error.value=errorMessage(cause);}
 finally{if(id===request)loading.value=false;}
}
function saved(updated:Club){club.value=updated;}
async function act(action:()=>Promise<{message:string}>){
 acting.value=true;
 try{const result=await action();message.success(result.message);window.dispatchEvent(new Event('club-notifications-changed'));window.dispatchEvent(new Event('club-notifications-changed'));await load();}
 catch(cause){message.error(errorMessage(cause));}
 finally{acting.value=false;}
}
function join(){
 if(!club.value)return;
 if(club.value.joinType==='PUBLIC')void act(()=>clubMemberApi.apply(club.value!.id,''));
 else{applyMessage.value='';applyOpen.value=true;}
}
async function submitApply(){
 if(!club.value)return;
 await act(()=>clubMemberApi.apply(club.value!.id,applyMessage.value.trim()));
 applyOpen.value=false;
}
function confirmLeave(){
 Modal.confirm({title:'退出跑团',content:'确定退出「'+(club.value?.name??'')+'」吗？退出后将失去该跑团数据访问权限。',
  okText:'退出',cancelText:'取消',okButtonProps:{danger:true},
  onOk:()=>act(()=>clubMemberApi.leave(club.value!.id))});
}
async function copyCode(){
 if(!club.value)return;
 try{await navigator.clipboard.writeText(club.value.clubCode);message.success('跑团编码已复制：'+club.value.clubCode);}
 catch{message.error('复制失败，请手动复制编码');}
}
function start(){if(active)return;active=true;void load();}
function stop(){active=false;++request;}
watch(()=>route.params.id,()=>{if(active)void load();});
onMounted(start);onActivated(start);onDeactivated(stop);onBeforeUnmount(stop);
</script>
<template>
 <Spin :spinning="loading">
  <template v-if="club">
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
    <div class="hero-actions">
     <button v-if="isManager" type="button" class="studio-button hero-edit" @click="editorOpen=true">修改资料</button>
     <button v-if="!isMember&&club.joinStatus==='NONE'&&club.joinType!=='INVITE'" type="button" class="studio-button hero-join" :disabled="acting" @click="join">{{club.joinType==='PUBLIC'?'直接加入':'申请加入'}}</button>
     <button v-if="!isMember&&club.joinStatus==='PENDING'" type="button" class="studio-button hero-edit" :disabled="acting" @click="act(()=>clubMemberApi.cancelApplication(club!.id))">撤回申请</button>
     <button v-if="!isMember&&club.joinStatus==='INVITED'" type="button" class="studio-button hero-join" @click="router.push('/club/mine?tab=notifications')">处理邀请</button>
     <span v-if="!isMember&&club.joinStatus==='NONE'&&club.joinType==='INVITE'" class="role-tag muted">仅邀请加入</span>
    </div>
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
    <Tabs v-model:active-key="tab" :destroy-inactive-tab-pane="true">
     <Tabs.TabPane key="activity" tab="跑团动态">
      <ClubFeedPanel v-if="isMember" :club-id="club.id"/>
      <Empty v-else description="加入跑团后可查看成员授权共享的跑步记录"/>
     </Tabs.TabPane>
     <Tabs.TabPane v-if="isMember" key="members" tab="成员列表">
      <ClubMembersPanel :club-id="club.id" :my-role="club.myRole" mode="members" @changed="load"/>
     </Tabs.TabPane>
     <Tabs.TabPane key="ranking" tab="排行榜">
      <ClubLeaderboardPanel v-if="isMember" :club-id="club.id"/>
      <Empty v-else description="加入跑团后可查看成员排行榜"/>
     </Tabs.TabPane>
     <Tabs.TabPane key="compare" tab="数据对比">
      <ClubComparePanel v-if="isMember" :club-id="club.id"/>
      <Empty v-else description="加入跑团后可对比成员数据"/>
     </Tabs.TabPane>
     <Tabs.TabPane v-if="isMember" key="settings" :tab="isManager?'跑团设置':'退出跑团'">
      <ClubMembersPanel :club-id="club.id" :my-role="club.myRole" mode="settings" @changed="load"/>
      <section class="leave-block">
       <div><strong>退出跑团</strong><p>{{isOwner?'团长不能直接退出，请先转让团长或解散跑团。':'退出后立即失去该跑团的数据访问权限，历史跑步数据不受影响。'}}</p></div>
       <button v-if="!isOwner" type="button" class="studio-button danger" :disabled="acting" @click="confirmLeave">退出跑团</button>
      </section>
     </Tabs.TabPane>
    </Tabs>
   </section>
  </template>
  <Empty v-else-if="!loading" description="跑团不存在或暂时无法加载">
   <button type="button" class="studio-button primary" @click="router.push('/club/plaza')">返回跑团广场</button>
  </Empty>
 </Spin>
 <ClubEditor v-model:open="editorOpen" :club="club" @saved="saved"/>
 <Modal v-model:open="applyOpen" title="申请加入跑团" ok-text="提交申请" cancel-text="取消" :confirm-loading="acting" @ok="submitApply">
  <p class="apply-hint">团长或副团长审核通过后即可加入，可填写申请说明（选填）。</p>
  <Input.TextArea v-model:value="applyMessage" :rows="3" :maxlength="500" show-count placeholder="如：每周二、四晨跑，想和大家一起训练"/>
 </Modal>
</template>
<style scoped>
.club-hero{display:flex;align-items:center;gap:16px;padding:18px 22px;border:1px solid var(--border);border-radius:14px;color:var(--text);background:linear-gradient(120deg,var(--blue-soft),var(--surface) 62%);box-shadow:var(--shadow);margin-bottom:14px}
.hero-logo{width:56px;height:56px;border-radius:14px;object-fit:cover;flex-shrink:0;background:var(--surface)}
.hero-logo.fallback{display:grid;place-items:center;font-size:24px;font-weight:700;color:#fff;background:linear-gradient(135deg,#2563eb,#38bdf8)}
.hero-main{flex:1;min-width:0}.hero-title{display:flex;align-items:center;gap:10px;flex-wrap:wrap}.hero-title h1{margin:0;font-size:20px;line-height:1.35}
.role-tag{padding:2px 10px;border-radius:999px;background:var(--blue-soft);color:var(--blue-text);font-size:12px}.role-tag.muted{background:var(--soft);color:var(--muted)}
.hero-desc{margin:4px 0 0;color:var(--muted);font-size:13px;line-height:1.55;white-space:nowrap;overflow:hidden;text-overflow:ellipsis}
.hero-meta{display:flex;align-items:center;gap:14px;flex-wrap:wrap;margin-top:8px;font-size:12px;color:var(--muted)}
.hero-meta span{display:flex;align-items:center;gap:5px}.hero-meta svg{width:14px;height:14px}
.code-button{padding:2px 10px;border:1px solid var(--border);border-radius:999px;background:var(--surface);color:var(--muted);cursor:pointer;font-size:12px;font-family:Consolas,monospace}
.code-button:hover{border-color:var(--blue);color:var(--blue-text)}
.hero-actions{display:flex;gap:10px;align-items:center;flex-shrink:0;flex-wrap:wrap}
.hero-join{background:var(--blue);border-color:var(--blue);color:#fff;font-weight:600}
.apply-hint{color:var(--muted);font-size:13px}
.leave-block{display:flex;align-items:center;justify-content:space-between;gap:16px;padding:18px 0 4px;border-top:1px solid var(--border);margin-top:6px}
.leave-block p{margin:5px 0 0;color:var(--muted);font-size:12px}
.studio-button.danger{color:#dc2626;border-color:#fecaca}
.announcement{padding:14px 22px;margin-bottom:14px;border-radius:12px}.announcement strong{font-size:14px}
.announcement p{margin:6px 0 0;color:var(--muted);font-size:13px;line-height:1.7;white-space:pre-wrap}
.stat-grid{display:grid;grid-template-columns:repeat(5,minmax(0,1fr));gap:14px;margin-bottom:14px}
.stat-card{background:var(--surface);border:1px solid var(--border);border-radius:12px;padding:18px 20px;box-shadow:var(--shadow)}
.stat-card span{display:block;font-size:12px;color:var(--muted);margin-bottom:6px}
.stat-card strong{font-size:25px;font-weight:700;color:var(--blue-text)}.stat-card small{font-size:13px;font-weight:500;color:var(--muted)}
.tab-panel{padding:8px 24px 24px;border-radius:12px}
.studio-button.primary{background:var(--blue);border-color:var(--blue);color:#fff}
@media(max-width:1100px){.stat-grid{grid-template-columns:repeat(3,minmax(0,1fr))}}
@media(max-width:760px){.stat-grid{grid-template-columns:repeat(2,minmax(0,1fr))}.club-hero{flex-wrap:wrap}}
</style>
