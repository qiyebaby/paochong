<script setup lang="ts">
import {computed,onActivated,onBeforeUnmount,onDeactivated,onMounted,ref,watch} from 'vue';
import {useRoute,useRouter} from 'vue-router';
import {Button,Empty,Input,message,Modal,Pagination,Spin,Switch,Tabs} from 'ant-design-vue';
import {clubApi,friendApi,type FriendHomepage,type MyRunner,type RunnerFriend,type SharingSettings} from '../../api/club';
import {profileApi,type UserProfile} from '../../api/profile';
import {errorMessage} from '../../api/client';
import {toastOnError} from '../../error-toast';
import {useAuthStore} from '../../stores/auth';
import ProfileSettings from '../../components/ProfileSettings.vue';
import ClubNotificationsView from '../club/ClubNotificationsView.vue';
import defaultAvatar from '../../assets/images/logo-mark.webp';

type CenterTab='profile'|'friends'|'add'|'sharing'|'notifications';
const route=useRoute();const router=useRouter();const auth=useAuthStore();
const hasClub=computed(()=>auth.can('club:access'));
function tabFromQuery(value:unknown):CenterTab{
  return value==='friends'||value==='add'||value==='sharing'||value==='notifications'?value:'profile';
}
const tab=ref<CenterTab>(tabFromQuery(route.query.tab));
watch(()=>route.query.tab,value=>{tab.value=tabFromQuery(value);});
function changeTab(key:string|number){
  const next=tabFromQuery(key);tab.value=next;
  void router.replace({path:'/profile',query:next==='profile'?{}:{tab:next}});
  if(next==='friends')void loadFriends();
  if(next==='add')void loadIncoming();
}

const me=ref<MyRunner>();const profile=ref<UserProfile>();const loading=ref(false);
const error=ref('');toastOnError(error);
const avatarFailed=ref(false);
const avatar=computed(()=>!avatarFailed.value&&(profile.value?.avatar||me.value?.avatar)?(profile.value?.avatar||me.value?.avatar)!:defaultAvatar);
const nickname=computed(()=>profile.value?.nickname||me.value?.nickname||'跑虫');
const clubTotal=computed(()=>(me.value?.joinedClubCount??0));
function km(meters:number|null|undefined){return meters==null?'—':(meters/1000).toFixed(1);}

async function loadOverview(){
  loading.value=true;
  try{
    profile.value=await profileApi.get();
    if(hasClub.value)me.value=await clubApi.me();
    avatarFailed.value=false;error.value='';
  }catch(cause){error.value=errorMessage(cause);}
  finally{loading.value=false;}
}
async function copyCode(code:string){
  try{await navigator.clipboard.writeText(code);}
  catch{
    const area=document.createElement('textarea');area.value=code;area.style.position='fixed';area.style.opacity='0';
    document.body.appendChild(area);area.select();
    const ok=document.execCommand('copy');area.remove();
    if(!ok){message.error('复制失败，请长按编码手动复制');return;}
  }
  message.success('跑友编码已复制：'+code);
}
async function profileSaved(value:UserProfile){
  profile.value=value;auth.profileGender(value.userId,value.gender);
  await auth.refresh();await loadOverview();
  message.success('个人资料已保存');
}

// ---- 我的跑友 ----
const friendKeyword=ref('');const friends=ref<RunnerFriend[]>([]);const friendTotal=ref(0);
const friendPage=ref(1);const friendPageSize=ref(10);const friendsLoading=ref(false);
async function loadFriends(){
  if(!hasClub.value)return;
  friendsLoading.value=true;
  try{
    const result=await friendApi.list(friendKeyword.value.trim(),friendPage.value,friendPageSize.value);
    friends.value=result.records;friendTotal.value=result.total;
    if(result.total>0&&!result.records.length&&friendPage.value>1){friendPage.value--;await loadFriends();}
  }catch(cause){error.value=errorMessage(cause);}
  finally{friendsLoading.value=false;}
}
function searchFriends(){friendPage.value=1;void loadFriends();}
function friendPageChange(page:number,pageSize:number){friendPage.value=page;friendPageSize.value=pageSize;void loadFriends();}

const acting=ref('');
async function runAction(key:string,action:()=>Promise<{message:string}>,after?:()=>Promise<void>){
  if(acting.value)return;acting.value=key;
  try{
    const result=await action();message.success(result.message);
    window.dispatchEvent(new Event('club-notifications-changed'));
    if(after)await after();
  }catch(cause){message.error(errorMessage(cause));}
  finally{acting.value='';}
}
function removeFriend(friend:RunnerFriend){
  Modal.confirm({
    title:'删除跑友',content:`确定删除跑友「${friend.nickname}」吗？删除后可重新申请添加。`,
    okText:'删除',okType:'danger',cancelText:'取消',
    onOk:()=>runAction('remove-'+friend.userId,()=>friendApi.remove(friend.userId),loadFriends),
  });
}

// ---- 查看主页 ----
const homepage=ref<FriendHomepage>();const homepageOpen=ref(false);const homepageLoading=ref(false);
async function openHomepage(friend:RunnerFriend){
  homepageOpen.value=true;homepageLoading.value=true;homepage.value=undefined;
  try{homepage.value=await friendApi.homepage(friend.userId);}
  catch(cause){error.value=errorMessage(cause);homepageOpen.value=false;}
  finally{homepageLoading.value=false;}
}
function paceText(distanceM:number|null,durationS:number|null){
  if(!distanceM||!durationS)return '—';
  const pace=durationS/(distanceM/1000);
  return Math.floor(pace/60)+"'"+String(Math.round(pace%60)).padStart(2,'0')+'"';
}
function dateText(value:string){return new Date(value).toLocaleDateString('zh-CN',{month:'numeric',day:'numeric'});}

// ---- 添加跑友 ----
const addKeyword=ref('');const searching=ref(false);const searched=ref(false);
const results=ref<RunnerFriend[]>([]);const incoming=ref<RunnerFriend[]>([]);
async function loadIncoming(){
  if(!hasClub.value)return;
  try{incoming.value=await friendApi.incoming();}
  catch(cause){error.value=errorMessage(cause);}
}
async function searchRunners(){
  const term=addKeyword.value.trim();
  if(!term){message.warning('请输入跑友编码或昵称');return;}
  searching.value=true;
  try{results.value=await friendApi.search(term);searched.value=true;}
  catch(cause){error.value=errorMessage(cause);}
  finally{searching.value=false;}
}
async function refreshAdd(){await Promise.all([loadIncoming(),searched.value?searchRunners():Promise.resolve()]);}

// ---- 数据共享 ----
const sharingItems:{key:keyof SharingSettings;label:string;hint:string}[]=[
  {key:'shareActivity',label:'共享基础运动记录',hint:'距离、时长、配速等基础数据，跑友与跑团成员可见'},
  {key:'shareDetail',label:'共享详细运动指标',hint:'分圈、步频等详细指标'},
  {key:'shareHeartRate',label:'共享心率',hint:'平均与最大心率、心率区间'},
  {key:'shareRunningDynamics',label:'共享功率与跑步动态',hint:'功率、垂直振幅、触地时间等'},
  {key:'shareGps',label:'共享 GPS 路线',hint:'精确轨迹路线，默认关闭，开启前请确认'},
  {key:'shareHistory',label:'共享历史运动记录',hint:'加入跑团之前的历史记录'},
];
const savingSharing=ref(false);
async function applySharing(key:keyof SharingSettings,value:boolean){
  if(!me.value||savingSharing.value)return;
  const previous=me.value.sharing;
  const next={...previous,[key]:value};
  me.value={...me.value,sharing:next};savingSharing.value=true;
  try{const saved=await clubApi.updateSharing(next);if(me.value)me.value={...me.value,sharing:saved};message.success('共享设置已保存');}
  catch(cause){if(me.value)me.value={...me.value,sharing:previous};error.value=errorMessage(cause);}
  finally{savingSharing.value=false;}
}
function toggleSharing(key:keyof SharingSettings,value:boolean){
  if(key==='shareGps'&&value){
    Modal.confirm({
      title:'开启 GPS 路线共享？',
      content:'开启后，跑友与跑团成员可以看到你的精确跑步轨迹，可能暴露常去地点。确定开启吗？',
      okText:'确定开启',cancelText:'取消',
      onOk:()=>applySharing(key,true),
    });
    return;
  }
  void applySharing(key,value);
}

let active=false;
function start(){
  if(active)return;active=true;
  void loadOverview();void loadFriends();void loadIncoming();
}
function stop(){active=false;}
onMounted(start);onActivated(start);onDeactivated(stop);onBeforeUnmount(stop);
</script>
<template>
 <div class="personal-center">
  <Spin :spinning="loading">
   <section class="overview-card">
    <img class="overview-avatar" :src="avatar" alt="" referrerpolicy="no-referrer" @error="avatarFailed=true"/>
    <div class="overview-identity">
     <strong>{{nickname}}</strong>
     <span v-if="me" class="runner-code">跑友编码：{{me.runnerCode}}
      <button type="button" class="copy-btn" title="复制编码" aria-label="复制跑友编码" @click="copyCode(me.runnerCode)">
       <svg viewBox="0 0 24 24"><rect x="9" y="9" width="12" height="12" rx="2"/><path d="M5 15H4a2 2 0 0 1-2-2V4a2 2 0 0 1 2-2h9a2 2 0 0 1 2 2v1"/></svg>
      </button>
     </span>
     <span v-if="profile?.signature" class="overview-sign">{{profile.signature}}</span>
    </div>
    <div class="overview-stats">
     <div><span>近30天跑量</span><strong>{{km(me?.last30DistanceM)}}<small> 公里</small></strong></div>
     <div><span>累计跑量</span><strong>{{km(me?.totalDistanceM)}}<small> 公里</small></strong></div>
     <div><span>加入/创建跑团</span><strong>{{clubTotal}}<small> 个</small></strong></div>
    </div>
   </section>
  </Spin>

  <Tabs :active-key="tab" class="center-tabs" :destroy-inactive-tab-pane="true" @change="changeTab">
   <Tabs.TabPane key="profile" tab="我的资料">
    <section class="panel tab-panel">
     <ProfileSettings v-if="profile" embedded :profile="profile" :prompt="false" @saved="profileSaved"/>
     <Empty v-else-if="!loading" description="个人资料暂时无法加载，请刷新重试"/>
    </section>
   </Tabs.TabPane>

   <Tabs.TabPane key="friends" tab="我的跑友">
    <section class="panel tab-panel">
     <template v-if="hasClub">
      <div class="search-row">
       <Input v-model:value="friendKeyword" placeholder="搜索跑友昵称或跑友编码…" allow-clear @press-enter="searchFriends"/>
       <Button type="primary" @click="searchFriends">搜索</Button>
      </div>
      <p class="list-count">共 {{friendTotal}} 位跑友</p>
      <Spin :spinning="friendsLoading">
       <ul v-if="friends.length" class="friend-list">
        <li v-for="friend in friends" :key="friend.userId">
         <img :src="friend.avatar||defaultAvatar" alt="" referrerpolicy="no-referrer"/>
         <div class="friend-main">
          <strong>{{friend.nickname}}<span class="code-chip">{{friend.runnerCode}}
           <button type="button" class="copy-btn" title="复制编码" aria-label="复制跑友编码" @click="copyCode(friend.runnerCode)">
            <svg viewBox="0 0 24 24"><rect x="9" y="9" width="12" height="12" rx="2"/><path d="M5 15H4a2 2 0 0 1-2-2V4a2 2 0 0 1 2-2h9a2 2 0 0 1 2 2v1"/></svg>
           </button></span></strong>
          <span class="friend-sub"><template v-if="friend.city">{{friend.city}}<template v-if="friend.signature"> | </template></template>{{friend.signature||''}}</span>
         </div>
         <div class="friend-stat"><span>近30天跑量</span><strong>{{km(friend.last30DistanceM)}} 公里</strong></div>
         <div class="friend-stat"><span>累计跑量</span><strong>{{km(friend.totalDistanceM)}} 公里</strong></div>
         <div class="friend-actions">
          <Button @click="openHomepage(friend)">查看主页</Button>
          <Button danger :loading="acting==='remove-'+friend.userId" @click="removeFriend(friend)">删除</Button>
         </div>
        </li>
       </ul>
       <Empty v-else-if="!friendsLoading" description="还没有跑友，去添加一位一起进步吧">
        <Button type="primary" @click="changeTab('add')">去添加跑友</Button>
       </Empty>
      </Spin>
      <div v-if="friendTotal>friendPageSize" class="pager">
       <Pagination :current="friendPage" :page-size="friendPageSize" :total="friendTotal"
        :page-size-options="['10','20','50']" show-size-changer @change="friendPageChange"/>
      </div>
     </template>
     <Empty v-else description="当前账号未开通跑团权限，暂不能使用跑友功能"/>
    </section>
   </Tabs.TabPane>

   <Tabs.TabPane key="add" tab="添加跑友">
    <section class="panel tab-panel">
     <template v-if="hasClub">
      <template v-if="incoming.length">
       <h3 class="section-title">收到的申请（{{incoming.length}}）</h3>
       <ul class="friend-list incoming-list">
        <li v-for="friend in incoming" :key="friend.userId">
         <img :src="friend.avatar||defaultAvatar" alt="" referrerpolicy="no-referrer"/>
         <div class="friend-main">
          <strong>{{friend.nickname}}<span class="code-chip">{{friend.runnerCode}}</span></strong>
          <span class="friend-sub">{{friend.city||''}}{{friend.city&&friend.signature?' | ':''}}{{friend.signature||''}}</span>
         </div>
         <div class="friend-stat"><span>近30天跑量</span><strong>{{km(friend.last30DistanceM)}} 公里</strong></div>
         <div class="friend-actions">
          <Button type="primary" :loading="acting==='accept-'+friend.requestId"
           @click="runAction('accept-'+friend.requestId,()=>friendApi.accept(friend.requestId!),refreshAdd)">同意</Button>
          <Button :loading="acting==='reject-'+friend.requestId"
           @click="runAction('reject-'+friend.requestId,()=>friendApi.reject(friend.requestId!),refreshAdd)">拒绝</Button>
         </div>
        </li>
       </ul>
      </template>
      <h3 class="section-title">搜索跑友</h3>
      <div class="search-row">
       <Input v-model:value="addKeyword" placeholder="输入跑友编码或昵称" allow-clear @press-enter="searchRunners"/>
       <Button type="primary" :loading="searching" @click="searchRunners">搜索</Button>
      </div>
      <Empty v-if="searched&&!results.length" description="没有找到匹配的跑友，请核对编码或昵称"/>
      <ul v-else-if="results.length" class="friend-list">
       <li v-for="friend in results" :key="friend.userId">
        <img :src="friend.avatar||defaultAvatar" alt="" referrerpolicy="no-referrer"/>
        <div class="friend-main">
         <strong>{{friend.nickname}}<span class="code-chip">{{friend.runnerCode}}</span></strong>
         <span class="friend-sub">{{friend.city||''}}{{friend.city&&friend.signature?' | ':''}}{{friend.signature||''}}</span>
        </div>
        <div class="friend-stat"><span>近30天跑量</span><strong>{{km(friend.last30DistanceM)}} 公里</strong></div>
        <div class="friend-stat"><span>累计跑量</span><strong>{{km(friend.totalDistanceM)}} 公里</strong></div>
        <div class="friend-actions">
         <Button v-if="friend.relation==='SELF'" disabled>我自己</Button>
         <Button v-else-if="friend.relation==='FRIEND'" disabled>已是跑友</Button>
         <template v-else-if="friend.relation==='PENDING_OUT'">
          <Button disabled>已发送申请</Button>
          <Button :loading="acting==='cancel-'+friend.userId"
           @click="runAction('cancel-'+friend.userId,()=>friendApi.cancel(friend.userId),refreshAdd)">撤回</Button>
         </template>
         <template v-else-if="friend.relation==='PENDING_IN'">
          <Button type="primary" :loading="acting==='accept-'+friend.requestId"
           @click="runAction('accept-'+friend.requestId,()=>friendApi.accept(friend.requestId!),refreshAdd)">同意申请</Button>
         </template>
         <Button v-else type="primary" :loading="acting==='request-'+friend.userId"
          @click="runAction('request-'+friend.userId,()=>friendApi.request(friend.userId),refreshAdd)">添加跑友</Button>
         <Button v-if="friend.relation!=='SELF'" @click="openHomepage(friend)">查看主页</Button>
        </div>
       </li>
      </ul>
     </template>
     <Empty v-else description="当前账号未开通跑团权限，暂不能使用跑友功能"/>
    </section>
   </Tabs.TabPane>

   <Tabs.TabPane key="sharing" tab="数据共享设置">
    <section class="panel tab-panel">
     <template v-if="hasClub&&me">
      <p class="sharing-note">加入跑友关系不代表自动公开全部运动数据，你可以自主控制共享范围；GPS 路线默认关闭。</p>
      <ul class="sharing-list">
       <li v-for="item in sharingItems" :key="item.key">
        <div><strong>{{item.label}}</strong><span>{{item.hint}}</span></div>
        <Switch :checked="me.sharing[item.key]" :disabled="savingSharing"
         @change="(value)=>toggleSharing(item.key,value===true)"/>
       </li>
      </ul>
     </template>
     <Empty v-else description="当前账号未开通跑团权限，暂不能设置数据共享"/>
    </section>
   </Tabs.TabPane>

   <Tabs.TabPane key="notifications" tab="通知">
    <ClubNotificationsView v-if="hasClub" embedded/>
    <section v-else class="panel tab-panel"><Empty description="当前账号未开通跑团权限"/></section>
   </Tabs.TabPane>
  </Tabs>

  <Modal v-model:open="homepageOpen" :footer="null" :width="520" title="跑友主页">
   <Spin :spinning="homepageLoading">
    <template v-if="homepage">
     <div class="home-head">
      <img :src="homepage.avatar||defaultAvatar" alt="" referrerpolicy="no-referrer"/>
      <div>
       <strong>{{homepage.nickname}}</strong>
       <span class="code-chip">{{homepage.runnerCode}}</span>
       <p>{{homepage.city||''}}{{homepage.city&&homepage.signature?' | ':''}}{{homepage.signature||''}}</p>
      </div>
     </div>
     <template v-if="homepage.shared">
      <div class="home-stats">
       <div><span>近30天跑量</span><strong>{{km(homepage.last30DistanceM)}} 公里</strong></div>
       <div><span>累计跑量</span><strong>{{km(homepage.totalDistanceM)}} 公里</strong></div>
       <div><span>跑步次数</span><strong>{{homepage.runCount}} 次</strong></div>
       <div><span>所属跑团</span><strong>{{homepage.clubCount}} 个</strong></div>
      </div>
      <h4 class="section-title">最近跑步</h4>
      <ul v-if="homepage.recent.length" class="recent-list">
       <li v-for="item in homepage.recent" :key="item.activityId">
        <span>{{dateText(item.startTime)}} · {{item.name||'户外跑'}}</span>
        <strong>{{km(item.distanceM)}} km</strong>
        <span>配速 {{paceText(item.distanceM,item.durationS)}}/km</span>
       </li>
      </ul>
      <Empty v-else description="暂无公开的跑步记录"/>
     </template>
     <Empty v-else description="对方未共享基础运动记录"/>
    </template>
   </Spin>
  </Modal>
 </div>
</template>
<style scoped>
.personal-center{--eco:#269B65;--eco-deep:#197A4E;--eco-soft:#E9F5ED}
.overview-card{display:flex;align-items:center;gap:22px;flex-wrap:wrap;padding:22px 28px;border-radius:14px;margin-bottom:18px;
 background:linear-gradient(100deg,#E9F5ED 0%,#F2F9F4 55%,#FFFFFF 100%);border:1px solid #D8EBDD;color:#26352D}
.overview-avatar{width:84px;height:84px;border-radius:50%;object-fit:cover;background:#fff;border:2px solid #fff;box-shadow:0 4px 14px #197a4e26;flex-shrink:0}
.overview-identity{display:flex;flex-direction:column;gap:5px;min-width:200px}
.overview-identity strong{font-size:22px;line-height:1.3}
.runner-code{display:inline-flex;align-items:center;gap:5px;font-size:13px;color:#5b6f62;font-family:Consolas,monospace;letter-spacing:.4px}
.overview-sign{font-size:13px;color:#84938A}
.copy-btn{display:grid;place-items:center;width:24px;height:24px;padding:0;border:0;border-radius:50%;background:transparent;color:#84938A;cursor:pointer}
.copy-btn:hover{background:#E9F5ED;color:#197A4E}
.copy-btn svg{width:13px;height:13px}
.overview-stats{display:flex;gap:0;margin-left:auto;flex-wrap:wrap}
.overview-stats>div{display:flex;flex-direction:column;gap:4px;padding:2px 34px;border-left:1px solid #D8EBDD}
.overview-stats>div:first-child{border-left:0}
.overview-stats span{font-size:13px;color:#5b6f62}
.overview-stats strong{font-size:26px;line-height:1.25;font-variant-numeric:tabular-nums}
.overview-stats small{font-size:13px;font-weight:400;color:#84938A}
.center-tabs :deep(.ant-tabs-nav){margin-bottom:16px}
.center-tabs :deep(.ant-tabs-tab){font-size:15px;padding:10px 4px}
.center-tabs :deep(.ant-tabs-tab-active .ant-tabs-tab-btn){color:var(--eco-deep);font-weight:600}
.center-tabs :deep(.ant-tabs-ink-bar){background:var(--eco)}
.tab-panel{padding:22px 26px;border-radius:14px}
.search-row{display:flex;gap:10px;max-width:560px;margin-bottom:8px}
.list-count{margin:10px 0 0;color:var(--muted);font-size:13px}
.section-title{margin:6px 0 12px;font-size:15px}
.friend-list{list-style:none;margin:0;padding:0}
.friend-list li{display:flex;align-items:center;gap:16px;padding:16px 4px;border-bottom:1px solid var(--border);flex-wrap:wrap}
.friend-list li:last-child{border-bottom:0}
.friend-list img{width:52px;height:52px;border-radius:50%;object-fit:cover;background:var(--eco-soft);flex-shrink:0}
.friend-main{flex:1;min-width:220px;display:flex;flex-direction:column;gap:3px}
.friend-main strong{display:flex;align-items:center;gap:8px;font-size:15px;flex-wrap:wrap}
.code-chip{display:inline-flex;align-items:center;gap:2px;padding:1px 4px 1px 8px;border-radius:999px;background:var(--eco-soft);color:var(--eco-deep);font-size:11px;font-family:Consolas,monospace;letter-spacing:.4px;font-weight:500}
.friend-sub{font-size:12px;color:var(--muted)}
.friend-stat{display:flex;flex-direction:column;gap:2px;min-width:120px}
.friend-stat span{font-size:12px;color:var(--muted)}
.friend-stat strong{font-size:16px;font-variant-numeric:tabular-nums}
.friend-actions{display:flex;gap:8px;margin-left:auto;flex-wrap:wrap}
.pager{display:flex;justify-content:flex-end;padding-top:16px}
.sharing-note{margin:0 0 8px;padding:12px 16px;border-radius:10px;background:var(--eco-soft);color:var(--eco-deep);font-size:13px}
.sharing-list{list-style:none;margin:0;padding:0}
.sharing-list li{display:flex;align-items:center;justify-content:space-between;gap:16px;padding:15px 2px;border-bottom:1px solid var(--border)}
.sharing-list li:last-child{border-bottom:0}
.sharing-list strong{display:block;font-size:14px}
.sharing-list span{font-size:12px;color:var(--muted)}
.home-head{display:flex;gap:16px;align-items:center;margin-bottom:18px}
.home-head img{width:64px;height:64px;border-radius:50%;object-fit:cover;background:var(--eco-soft)}
.home-head strong{font-size:18px;margin-right:8px}
.home-head p{margin:4px 0 0;color:var(--muted);font-size:13px}
.home-stats{display:grid;grid-template-columns:repeat(4,1fr);gap:12px;margin-bottom:18px}
.home-stats>div{display:flex;flex-direction:column;gap:3px;padding:12px;border-radius:10px;background:var(--eco-soft)}
.home-stats span{font-size:12px;color:var(--muted)}
.home-stats strong{font-size:15px}
.recent-list{list-style:none;margin:0;padding:0}
.recent-list li{display:flex;gap:14px;align-items:center;padding:10px 2px;border-bottom:1px solid var(--border);font-size:13px}
.recent-list li span:first-child{flex:1;color:var(--muted)}
:global([data-theme='dark'] .personal-center){--eco-soft:#17301F}
:global([data-theme='dark'] .personal-center .overview-card){background:linear-gradient(100deg,#12291A 0%,#16281C 55%,#141414 100%);border-color:#245C3A;color:#E6F2E9}
:global([data-theme='dark'] .personal-center .overview-stats>div){border-left-color:#245C3A}
:global([data-theme='dark'] .personal-center .overview-stats span),
:global([data-theme='dark'] .personal-center .runner-code){color:#9DB8A6}
:global([data-theme='dark'] .personal-center .code-chip){background:#17301F;color:#65B985}
:global([data-theme='dark'] .personal-center .sharing-note){background:#17301F;color:#9BD8B4}
@media(max-width:1000px){.overview-stats{margin-left:0}.overview-stats>div{padding:2px 20px}.home-stats{grid-template-columns:repeat(2,1fr)}}
@media(max-width:640px){.overview-card{padding:18px}.overview-stats>div{padding:2px 14px}.friend-stat{min-width:100px}}
</style>
