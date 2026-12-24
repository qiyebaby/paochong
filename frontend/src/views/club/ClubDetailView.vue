<script setup lang="ts">
import {computed,onActivated,onBeforeUnmount,onDeactivated,onMounted,ref,watch} from 'vue';
import {useRoute,useRouter} from 'vue-router';
import {Empty,Input,Modal,Spin,Tabs,message} from 'ant-design-vue';
import {clubManageApi,clubMemberApi,clubStatsApi,clubTypeLabels,joinTypeLabels,roleLabels,type ClubCard as Club,type ClubRankRow,type ClubVisibility} from '../../api/club';
import {errorMessage} from '../../api/client';
import {toastOnError} from '../../error-toast';
import StudioIcon from '../../components/StudioIcon.vue';
import {plazaCoverCity,plazaCoverDawn,plazaCoverForest} from '../../assets/images/club-plaza';
import ClubEditor from './ClubEditor.vue';
import ClubMembersPanel from './ClubMembersPanel.vue';
import ClubFeedPanel from './ClubFeedPanel.vue';
import ClubLeaderboardPanel from './ClubLeaderboardPanel.vue';
import ClubComparePanel from './ClubComparePanel.vue';
const props=defineProps<{clubId?:string;embedded?:boolean}>();
const emit=defineEmits<{(e:'changed'):void}>();
const route=useRoute();const router=useRouter();
const effectiveId=computed(()=>props.clubId??(route.params.id?String(route.params.id):''));
const club=ref<Club>();const loading=ref(false);const editorOpen=ref(false);
const CLUB_TABS=['activity','members','ranking','compare','settings'];
function storedClubTab(id:string):string{
 try{const value=sessionStorage.getItem('paochong-club-tab:'+id);return value&&CLUB_TABS.includes(value)?value:'activity';}
 catch{return 'activity';}
}
const tab=ref(CLUB_TABS.includes(String(route.query.tab))?String(route.query.tab):storedClubTab(effectiveId.value));
watch(tab,value=>{
 try{sessionStorage.setItem('paochong-club-tab:'+effectiveId.value,value);}catch{/* 存储不可用时忽略 */}
 if(!props.embedded&&route.path.startsWith('/club/'))
  void router.replace({path:route.path,query:value==='activity'?{}:{tab:value}});
});
const visibility=ref<ClubVisibility|null>(null);
function canSee(item:keyof ClubVisibility){
 if(!club.value?.myRole)return false;
 if(club.value.myRole==='OWNER'||club.value.myRole==='ADMIN')return true;
 return !visibility.value||visibility.value[item]!=='MANAGER';
}
const logoFailed=ref(false);
const activeMembers=ref<ClubRankRow[]>([]);
const error=ref('');toastOnError(error);
let active=false;let request=0;
const isOwner=computed(()=>club.value?.myRole==='OWNER');
const isMember=computed(()=>!!club.value?.myRole);
const isManager=computed(()=>club.value?.myRole==='OWNER'||club.value?.myRole==='ADMIN');
const acting=ref(false);const applyOpen=ref(false);const applyMessage=ref('');
const dissolveOpen=ref(false);const dissolveName=ref('');const dissolvedId=ref('');
const covers=[plazaCoverCity,plazaCoverDawn,plazaCoverForest];
const cover=computed(()=>covers[Math.abs([...(club.value?.id??'0')].reduce((sum,ch)=>sum+ch.charCodeAt(0),0))%covers.length]);
const goalPercent=computed(()=>{
 if(!club.value||!club.value.weekGoalDistanceM)return 0;
 return Math.min(100,Math.round(club.value.weekDistanceM/club.value.weekGoalDistanceM*100));
});
const goalRemainKm=computed(()=>club.value?Math.max(0,(club.value.weekGoalDistanceM-club.value.weekDistanceM)/1000):0);
function km(m:number){return (m/1000).toLocaleString('zh-CN',{minimumFractionDigits:1,maximumFractionDigits:1});}
function date(value:string){const d=new Date(value);return d.getFullYear()+'-'+String(d.getMonth()+1).padStart(2,'0')+'-'+String(d.getDate()).padStart(2,'0');}
async function load(){
 if(!effectiveId.value||dissolvedId.value===effectiveId.value)return;
 const id=++request;if(!club.value)loading.value=true;
 try{
  const result=await clubManageApi.detail(effectiveId.value);
  if(id!==request)return;
  club.value=result;logoFailed.value=false;error.value='';
  if(result.myRole){
   try{visibility.value=await clubMemberApi.visibility(result.id);}catch{visibility.value=null;}
   try{activeMembers.value=(await clubStatsApi.leaderboard(result.id,'MONTH','DISTANCE')).rows.slice(0,6);}
   catch{activeMembers.value=[];}
  }else activeMembers.value=[];
 }catch(cause){if(id===request)error.value=errorMessage(cause);}
 finally{if(id===request)loading.value=false;}
}
function saved(updated:Club){club.value=updated;emit('changed');}
async function act(action:()=>Promise<{message:string}>){
 acting.value=true;
 try{const result=await action();message.success(result.message);window.dispatchEvent(new Event('club-notifications-changed'));await load();emit('changed');}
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
async function submitDissolve(){
 if(!club.value||dissolveName.value.trim()!==club.value.name)return;
 acting.value=true;
 try{
  const result=await clubMemberApi.dissolve(club.value.id,dissolveName.value.trim());
  dissolvedId.value=club.value.id;++request;club.value=undefined;
  dissolveOpen.value=false;dissolveName.value='';
  message.success(result.message);
  window.dispatchEvent(new Event('club-notifications-changed'));
  emit('changed');
  if(!props.embedded)await router.push('/club/mine');
 }catch(cause){message.error(errorMessage(cause));}
 finally{acting.value=false;}
}
async function copyCode(){
 if(!club.value)return;
 try{await navigator.clipboard.writeText(club.value.clubCode);message.success('跑团编码已复制：'+club.value.clubCode);}
 catch{message.error('复制失败，请手动复制编码');}
}
function start(){if(active)return;active=true;void load();}
function stop(){active=false;++request;}
watch(effectiveId,id=>{tab.value=CLUB_TABS.includes(String(route.query.tab))?String(route.query.tab):storedClubTab(id);if(active)void load();});
onMounted(start);onActivated(start);onDeactivated(stop);onBeforeUnmount(stop);
</script>
<template>
 <Spin :spinning="loading&&!club">
  <template v-if="club">
   <section class="club-hero">
    <img class="hero-cover" :src="cover" alt=""/>
    <div class="hero-shade"></div>
    <div class="hero-content">
     <img v-if="club.logo&&!logoFailed" class="hero-logo" :src="club.logo" alt="" referrerpolicy="no-referrer" @error="logoFailed=true"/>
     <div v-else class="hero-logo fallback">{{club.name.trim().slice(0,1)||'跑'}}</div>
     <div class="hero-main">
      <div class="hero-title"><h1>{{club.name}}</h1>
       <span v-if="club.myRole" class="role-tag">{{roleLabels[club.myRole]??club.myRole}}</span>
       <span v-else-if="club.joinStatus==='PENDING'" class="role-tag muted">申请待审核</span>
       <span v-else-if="club.joinStatus==='INVITED'" class="role-tag muted">已收到邀请</span></div>
      <button type="button" class="code-line" @click="copyCode">跑团编号：{{club.clubCode}} · 复制</button>
      <p class="hero-desc">{{club.description||'热爱跑步，享受每一步。'}}</p>
      <div class="hero-meta">
       <span>创建时间：{{date(club.createdAt)}}</span>
       <span class="owner"><img v-if="club.ownerAvatar" :src="club.ownerAvatar" alt=""/><i v-else>{{club.ownerNickname.slice(0,1)}}</i>团长：{{club.ownerNickname}}</span>
       <span>成员：{{club.memberCount}}人</span>
       <span>{{clubTypeLabels[club.clubType]??club.clubType}}</span>
       <span v-if="club.region">{{club.region}}</span>
       <span v-if="club.joinedAt">加入：{{date(club.joinedAt)}}</span>
       <span v-if="club.myRole">身份：{{roleLabels[club.myRole]??club.myRole}}</span>
       <span v-else>{{joinTypeLabels[club.joinType]??club.joinType}}</span>
      </div>
     </div>
     <div class="hero-actions">
      <button v-if="isManager" type="button" class="hero-btn" @click="tab='settings'">邀请跑友</button>
      <button v-if="isManager" type="button" class="hero-btn" @click="editorOpen=true">跑团设置</button>
      <button v-if="isManager" type="button" class="hero-btn" @click="tab='settings'">管理跑团</button>
      <button v-if="isMember&&!isManager" type="button" class="hero-btn" @click="copyCode">分享跑团编码</button>
      <button v-if="!isMember&&club.joinStatus==='NONE'&&club.joinType!=='INVITE'" type="button" class="hero-btn primary" :disabled="acting" @click="join">{{club.joinType==='PUBLIC'?'直接加入':'申请加入'}}</button>
      <button v-if="!isMember&&club.joinStatus==='PENDING'" type="button" class="hero-btn" :disabled="acting" @click="act(()=>clubMemberApi.cancelApplication(club!.id))">撤回申请</button>
      <button v-if="!isMember&&club.joinStatus==='INVITED'" type="button" class="hero-btn primary" @click="router.push('/profile?tab=notifications')">处理邀请</button>
      <span v-if="!isMember&&club.joinStatus==='NONE'&&club.joinType==='INVITE'" class="role-tag muted">仅邀请加入</span>
     </div>
    </div>
   </section>
   <section class="stat-grid">
    <div class="stat-card"><span><StudioIcon name="footprints"/>本周总跑量</span><strong>{{km(club.weekDistanceM)}}<small> km</small></strong></div>
    <div class="stat-card"><span><StudioIcon name="calendar"/>本月总跑量</span><strong>{{km(club.monthDistanceM)}}<small> km</small></strong></div>
    <div class="stat-card"><span><StudioIcon name="users"/>跑团成员</span><strong>{{club.memberCount}}<small> 人</small></strong></div>
    <div class="stat-card"><span><StudioIcon name="flame"/>近30天活跃成员</span><strong>{{club.last30ActiveMembers}}<small> 人</small></strong></div>
   </section>
   <section class="panel tab-panel">
    <Tabs v-model:active-key="tab" :destroy-inactive-tab-pane="true">
     <Tabs.TabPane key="activity" tab="跑团动态">
      <Empty v-if="isMember&&!canSee('feed')" description="团长已设置跑团动态仅团长和副团长可见"/>
      <div v-else-if="isMember" class="activity-layout">
       <div class="feed-col"><ClubFeedPanel :club-id="club.id" :club-name="club.name"/></div>
       <aside class="rail">
        <section class="rail-card">
         <h3>本周跑团目标</h3>
         <div class="goal-ring" :style="{background:`conic-gradient(#269B65 ${goalPercent}%,#E9F5ED 0)`}">
          <span>{{goalPercent}}%</span>
         </div>
         <p class="goal-text">{{km(club.weekDistanceM)}} / {{km(club.weekGoalDistanceM)}} km</p>
         <div class="goal-bar"><i :style="{width:goalPercent+'%'}"></i></div>
         <p class="rail-muted">{{goalRemainKm>0?'距离目标还差 '+goalRemainKm.toFixed(1)+' km':'本周目标已达成，继续保持！'}}</p>
        </section>
        <section class="rail-card">
         <h3>本月活跃成员</h3>
         <div v-if="activeMembers.length" class="active-avatars">
          <span v-for="member in activeMembers" :key="member.userId" :title="member.nickname+' · 本月 '+km(member.totalDistanceM)+' km'">
           <img v-if="member.avatar" :src="member.avatar" alt=""/><i v-else>{{member.nickname.slice(0,1)}}</i>
          </span>
         </div>
         <p v-else class="rail-muted">本月暂无活跃成员记录</p>
         <button type="button" class="rail-link" @click="tab='ranking'">查看排行榜 ›</button>
        </section>
        <section class="rail-card">
         <h3>跑团公告</h3>
         <p class="announcement-text">{{club.announcement||'团长还没有发布公告。'}}</p>
        </section>
        <section class="rail-card">
         <h3>即将开始的活动</h3>
         <p class="rail-muted">暂无即将开始的活动，团长发布后会显示在这里。</p>
        </section>
       </aside>
      </div>
      <Empty v-else description="加入跑团后可查看成员授权共享的跑步记录"/>
     </Tabs.TabPane>
     <Tabs.TabPane v-if="isMember" key="members" tab="成员列表">
      <ClubMembersPanel v-if="canSee('memberList')" :club-id="club.id" :my-role="club.myRole" mode="members" @changed="load"/>
      <Empty v-else description="团长已设置成员列表仅团长和副团长可见"/>
     </Tabs.TabPane>
     <Tabs.TabPane key="ranking" tab="跑团排行榜">
      <ClubLeaderboardPanel v-if="isMember&&canSee('leaderboard')" :club-id="club.id"/>
      <Empty v-else-if="isMember" description="团长已设置跑团排行榜仅团长和副团长可见"/>
      <Empty v-else description="加入跑团后可查看成员排行榜"/>
     </Tabs.TabPane>
     <Tabs.TabPane key="compare" tab="数据对比">
      <ClubComparePanel v-if="isMember&&canSee('compare')" :club-id="club.id"/>
      <Empty v-else-if="isMember" description="团长已设置数据对比仅团长和副团长可见"/>
      <Empty v-else description="加入跑团后可对比成员数据"/>
     </Tabs.TabPane>
     <Tabs.TabPane v-if="isMember" key="settings" :tab="isManager?'跑团设置':'退出跑团'">
      <ClubMembersPanel :club-id="club.id" :my-role="club.myRole" mode="settings" @changed="load"/>
      <section class="leave-block">
       <div><strong>退出跑团</strong><p>{{isOwner?'团长不能直接退出；不再运营时可在下方危险区解散跑团。':'退出后立即失去该跑团的数据访问权限，历史跑步数据不受影响。'}}</p></div>
       <button v-if="!isOwner" type="button" class="studio-button danger" :disabled="acting" @click="confirmLeave">退出跑团</button>
      </section>
      <section v-if="isOwner" class="danger-zone">
       <div><strong>危险区 · 解散跑团</strong><p>解散后所有成员将被移出，跑团动态、排行榜、待处理申请与邀请一并清除且不可恢复；成员各自的运动记录不受影响。</p></div>
       <button type="button" class="studio-button danger-solid" :disabled="acting" @click="dissolveName='';dissolveOpen=true">解散跑团</button>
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
 <Modal v-model:open="dissolveOpen" title="解散跑团" ok-text="确认解散" cancel-text="取消"
  :ok-button-props="{danger:true,disabled:!club||dissolveName.trim()!==club.name}" :confirm-loading="acting" @ok="submitDissolve">
  <p class="apply-hint">解散「{{club?.name}}」后：所有成员将被移出，跑团动态、排行榜、数据对比、待处理申请与邀请、操作日志一并清除，<strong>不可恢复</strong>。成员各自的运动记录不受影响。</p>
  <p class="apply-hint">请输入跑团名称 <strong>{{club?.name}}</strong> 确认：</p>
  <Input v-model:value="dissolveName" :placeholder="club?.name" @press-enter="submitDissolve"/>
 </Modal>
 <Modal v-model:open="applyOpen" title="申请加入跑团" ok-text="提交申请" cancel-text="取消" :confirm-loading="acting" @ok="submitApply">
  <p class="apply-hint">团长或副团长审核通过后即可加入，可填写申请说明（选填）。</p>
  <Input.TextArea v-model:value="applyMessage" :rows="3" :maxlength="500" show-count placeholder="如：每周二、四晨跑，想和大家一起训练"/>
 </Modal>
</template>
<style scoped>
.club-hero{position:relative;border-radius:16px;overflow:hidden;margin-bottom:16px;box-shadow:var(--shadow);min-height:176px}
.hero-cover{position:absolute;inset:0;width:100%;height:100%;object-fit:cover}
.hero-shade{position:absolute;inset:0;background:linear-gradient(90deg,rgba(10,46,29,.78) 0%,rgba(25,122,78,.55) 52%,rgba(25,122,78,.18) 100%)}
.hero-content{position:relative;display:flex;align-items:center;gap:20px;padding:26px 28px;color:#fff}
.hero-logo{width:92px;height:92px;border-radius:50%;object-fit:cover;flex-shrink:0;background:#fff;border:4px solid rgba(255,255,255,.85)}
.hero-logo.fallback{display:grid;place-items:center;font-size:36px;font-weight:700;color:#197A4E;background:#E9F5ED}
.hero-main{flex:1;min-width:0}
.hero-title{display:flex;align-items:center;gap:10px;flex-wrap:wrap}
.hero-title h1{margin:0;font-size:26px;line-height:1.35;color:#fff;text-shadow:0 1px 8px rgba(0,0,0,.35)}
.role-tag{padding:2px 10px;border-radius:999px;background:#269B65;color:#fff;font-size:12px;font-weight:600}
.role-tag.muted{background:rgba(255,255,255,.85);color:#197A4E}
.code-line{display:block;margin-top:4px;padding:0;border:0;background:none;color:rgba(255,255,255,.88);font-size:12px;font-family:Consolas,monospace;cursor:pointer}
.code-line:hover{text-decoration:underline}
.hero-desc{margin:6px 0 0;color:rgba(255,255,255,.95);font-size:14px;white-space:nowrap;overflow:hidden;text-overflow:ellipsis}
.hero-meta{display:flex;align-items:center;gap:8px 18px;flex-wrap:wrap;margin-top:14px;font-size:12px;color:rgba(255,255,255,.92)}
.hero-meta .owner{display:inline-flex;align-items:center;gap:6px}
.hero-meta .owner img,.hero-meta .owner i{width:22px;height:22px;border-radius:50%;object-fit:cover;background:#E9F5ED;color:#197A4E;display:grid;place-items:center;font-style:normal;font-size:11px;font-weight:700}
.hero-actions{display:flex;flex-direction:column;gap:10px;flex-shrink:0}
.hero-btn{padding:9px 22px;border:0;border-radius:10px;background:rgba(255,255,255,.94);color:#26352D;font-size:13px;font-weight:600;cursor:pointer;box-shadow:0 2px 10px rgba(10,46,29,.18)}
.hero-btn:hover{background:#E9F5ED;color:#197A4E}
.hero-btn.primary{background:#269B65;color:#fff}
.hero-btn.primary:hover{background:#197A4E;color:#fff}
.apply-hint{color:var(--muted);font-size:13px}
.stat-grid{display:grid;grid-template-columns:repeat(4,minmax(0,1fr));gap:16px;margin-bottom:16px}
.stat-card{background:var(--surface);border:1px solid var(--border);border-radius:14px;padding:20px 22px;box-shadow:var(--shadow)}
.stat-card span{display:flex;align-items:center;gap:7px;font-size:13px;color:var(--muted);margin-bottom:8px}
.stat-card span :deep(svg){width:17px;height:17px;color:#269B65}
.stat-card strong{font-size:28px;font-weight:700;color:var(--text);font-variant-numeric:tabular-nums}
.stat-card small{font-size:13px;font-weight:500;color:var(--muted)}
.tab-panel{padding:8px 24px 24px;border-radius:14px}
.tab-panel :deep(.ant-tabs-tab-active .ant-tabs-tab-btn){color:#197A4E;font-weight:600}
.tab-panel :deep(.ant-tabs-ink-bar){background:#269B65}
.activity-layout{display:grid;grid-template-columns:minmax(0,1fr) 272px;gap:22px;align-items:start}
.feed-col{min-width:0}
.rail{display:grid;gap:16px}
.rail-card{border:1px solid var(--border);border-radius:14px;padding:18px;background:var(--surface)}
.rail-card h3{margin:0 0 14px;font-size:14px;font-weight:700;color:var(--text)}
.goal-ring{width:92px;height:92px;margin:0 auto 12px;border-radius:50%;display:grid;place-items:center}
.goal-ring span{width:72px;height:72px;border-radius:50%;background:var(--surface);display:grid;place-items:center;font-size:19px;font-weight:700;color:#197A4E}
.goal-text{text-align:center;font-weight:600;color:var(--text);margin:0 0 10px;font-variant-numeric:tabular-nums}
.goal-bar{height:7px;border-radius:999px;background:#E9F5ED;overflow:hidden;margin-bottom:10px}
.goal-bar i{display:block;height:100%;border-radius:999px;background:linear-gradient(90deg,#65B985,#269B65)}
.rail-muted{font-size:12px;color:var(--muted);line-height:1.7;margin:0}
.active-avatars{display:flex;flex-wrap:wrap;gap:8px;margin-bottom:12px}
.active-avatars img,.active-avatars i{width:38px;height:38px;border-radius:50%;object-fit:cover;background:#E9F5ED;color:#197A4E;display:grid;place-items:center;font-style:normal;font-weight:700}
.rail-link{padding:0;border:0;background:none;color:#269B65;font-size:12px;cursor:pointer}
.rail-link:hover{text-decoration:underline}
.announcement-text{font-size:13px;color:var(--muted);line-height:1.8;white-space:pre-wrap;margin:0}
.leave-block{display:flex;align-items:center;justify-content:space-between;gap:16px;padding:18px 0 4px;border-top:1px solid var(--border);margin-top:6px}
.leave-block p{margin:5px 0 0;color:var(--muted);font-size:12px}
.danger-zone{display:flex;align-items:center;justify-content:space-between;gap:16px;padding:16px;margin-top:16px;border:1px solid #fecaca;border-radius:12px;background:#fef2f2}
.danger-zone strong{color:#b91c1c}
.danger-zone p{margin:5px 0 0;color:var(--muted);font-size:12px;line-height:1.7}
.studio-button.danger{color:#dc2626;border-color:#fecaca}
.studio-button.danger-solid{background:#dc2626;border-color:#dc2626;color:#fff;flex-shrink:0}
:global([data-theme='dark'] .danger-zone){background:#2a1215;border-color:#5b2126}
:global([data-theme='dark'] .danger-zone strong){color:#f87171}
.studio-button.primary{background:#269B65;border-color:#269B65;color:#fff}
:global([data-theme='dark'] .hero-shade){background:linear-gradient(90deg,rgba(4,26,16,.88) 0%,rgba(13,61,38,.72) 52%,rgba(13,61,38,.38) 100%)}
:global([data-theme='dark'] .goal-ring span){color:#65B985}
:global([data-theme='dark'] .goal-bar){background:#17301F}
:global([data-theme='dark'] .active-avatars img),:global([data-theme='dark'] .active-avatars i){background:#17301F;color:#65B985}
:global([data-theme='dark'] .tab-panel .ant-tabs-tab-active .ant-tabs-tab-btn){color:#65B985}
@media(max-width:1280px){.activity-layout{grid-template-columns:1fr}.rail{grid-template-columns:repeat(auto-fit,minmax(240px,1fr))}}
@media(max-width:1100px){.stat-grid{grid-template-columns:repeat(2,minmax(0,1fr))}}
@media(max-width:760px){.hero-content{flex-wrap:wrap}.hero-actions{flex-direction:row;flex-wrap:wrap}}
</style>
