<script setup lang="ts">
import {computed,onActivated,onBeforeUnmount,onDeactivated,onMounted,ref,watch} from 'vue';
import {useRoute,useRouter} from 'vue-router';
import {Empty,Skeleton} from 'ant-design-vue';
import {clubManageApi,clubTypeLabels,roleLabels,type ClubCard,type MyClubs} from '../../api/club';
import {errorMessage} from '../../api/client';
import {toastOnError} from '../../error-toast';
import ClubDetailView from './ClubDetailView.vue';
defineProps<{embedded?:boolean}>();
const route=useRoute();const router=useRouter();
const mine=ref<MyClubs>({created:[],joined:[]});const loading=ref(true);const loaded=ref(false);
const selectedId=ref('');
const error=ref('');toastOnError(error);
let active=false;let request=0;
const clubs=computed<ClubCard[]>(()=>[...mine.value.created,...mine.value.joined]);
const selected=computed(()=>clubs.value.find(c=>c.id===selectedId.value));
async function load(){
 const id=++request;if(!loaded.value)loading.value=true;
 try{
  const result=await clubManageApi.mine();
  if(id!==request)return;
  const all=[...result.created,...result.joined];
  const wanted=typeof route.query.club==='string'?route.query.club:'';
  if(!all.some(c=>c.id===selectedId.value))
   selectedId.value=all.some(c=>c.id===wanted)?wanted:(all[0]?.id??'');
  // 选中跑团即将展示，先清未读徽标再渲染，避免红点闪现后消失
  const sel=all.find(c=>c.id===selectedId.value);const hadUnread=!!sel?.unreadCount;
  if(sel)sel.unreadCount=0;
  mine.value=result;error.value='';loaded.value=true;
  if(selectedId.value&&hadUnread)void markRead(selectedId.value,true);
 }catch(cause){if(id===request)error.value=errorMessage(cause);}
 finally{if(id===request)loading.value=false;}
}
async function markRead(id:string,force=false){
 const club=clubs.value.find(c=>c.id===id);
 if(club)club.unreadCount=0;
 if(!force&&!club)return;
 try{await clubManageApi.markRead(id);}catch{/* 已读标记失败不打扰 */}
}
function select(club:ClubCard){
 if(selectedId.value===club.id)return;
 selectedId.value=club.id;
 void router.replace({path:'/club/mine',query:{...route.query,club:club.id}});
 void markRead(club.id);
}
watch(()=>route.query.club,value=>{
 if(typeof value==='string'&&value!==selectedId.value&&clubs.value.some(c=>c.id===value)){
  selectedId.value=value;void markRead(value);
 }
});
function start(){if(active)return;active=true;void load();}
function stop(){active=false;++request;}
onMounted(start);onActivated(start);onDeactivated(stop);onBeforeUnmount(stop);
</script>
<template>
 <div v-if="!embedded" class="page-heading"><div><div class="overline">RUNNING CLUB</div><h1>我的跑团</h1></div></div>
 <div v-if="loading&&!loaded" class="my-club-layout" aria-busy="true"><aside class="club-list panel"><Skeleton active :paragraph="{rows:6}"/></aside><section class="club-main panel skeleton-main"><Skeleton active :paragraph="{rows:10}"/></section></div>
  <div v-else-if="clubs.length" class="my-club-layout">
   <aside class="club-list panel">
    <div class="list-head">
     <div><h2>我的跑团</h2><p>已加入 {{clubs.length}} 个跑团</p></div>
     <button type="button" class="join-btn" @click="router.push('/club/plaza')">+ 加入跑团</button>
    </div>
    <button v-for="club in clubs" :key="club.id" type="button" class="club-item"
      :class="{selected:club.id===selectedId}" @click="select(club)">
     <img v-if="club.logo" class="club-logo" :src="club.logo" alt="" referrerpolicy="no-referrer"/>
     <span v-else class="club-logo fallback">{{club.name.trim().slice(0,1)||'跑'}}</span>
     <span class="club-info">
      <span class="club-name">{{club.name}}</span>
      <span class="club-meta">{{club.memberCount}}人 · {{clubTypeLabels[club.clubType]??club.clubType}}</span>
     </span>
     <span v-if="club.myRole" class="role-tag" :class="{owner:club.myRole==='OWNER'}">{{roleLabels[club.myRole]??club.myRole}}</span>
     <span v-if="club.unreadCount" class="unread-badge">{{club.unreadCount>99?'99+':club.unreadCount}}</span>
    </button>
    <p class="list-tip">小小跑虫，坚持向前。每一步都算数。</p>
   </aside>
   <section class="club-main">
    <ClubDetailView v-if="selected" :key="selected.id" :club-id="selected.id" embedded @changed="load"/>
   </section>
  </div>
  <div v-else class="empty-state">
   <Empty description="你还没有加入任何跑团">
    <button type="button" class="join-btn large" @click="router.push('/club/plaza')">去跑团广场看看</button>
   </Empty>
  </div>
</template>
<style scoped>
.my-club-layout{display:grid;grid-template-columns:260px minmax(0,1fr);gap:18px;align-items:start}
.club-list{padding:18px 14px;border-radius:16px;position:sticky;top:124px}
.list-head{display:flex;align-items:flex-start;justify-content:space-between;gap:10px;padding:0 6px 14px}
.list-head h2{margin:0;font-size:17px;font-weight:700;color:var(--text)}
.list-head p{margin:3px 0 0;font-size:12px;color:var(--muted)}
.join-btn{flex-shrink:0;padding:7px 14px;border:0;border-radius:999px;background:#269B65;color:#fff;font-size:13px;font-weight:600;cursor:pointer}
.join-btn:hover{background:#197A4E}
.join-btn.large{padding:9px 22px}
.club-item{position:relative;display:flex;align-items:center;gap:11px;width:100%;padding:12px 10px;border:1px solid transparent;border-radius:12px;background:transparent;color:var(--text);cursor:pointer;text-align:left}
.club-item:hover{background:#E9F5ED}
.club-item.selected{background:#E9F5ED;border-color:#BFE3CF;box-shadow:inset 3px 0 0 #269B65}
.club-logo{width:44px;height:44px;border-radius:50%;object-fit:cover;flex-shrink:0;background:#E9F5ED}
.club-logo.fallback{display:grid;place-items:center;font-size:18px;font-weight:700;color:#fff;background:linear-gradient(135deg,#269B65,#65B985)}
.club-info{flex:1;min-width:0;display:flex;flex-direction:column;gap:2px}
.club-name{font-size:14px;font-weight:600;white-space:nowrap;overflow:hidden;text-overflow:ellipsis}
.club-meta{font-size:12px;color:var(--muted);white-space:nowrap;overflow:hidden;text-overflow:ellipsis}
.role-tag{flex-shrink:0;padding:2px 8px;border-radius:999px;background:var(--soft);color:var(--muted);font-size:11px}
.role-tag.owner{background:#E9F5ED;color:#197A4E;font-weight:600}
.unread-badge{position:absolute;top:8px;right:8px;min-width:18px;padding:0 5px;border-radius:999px;background:#dc2626;color:#fff;font-size:11px;line-height:18px;text-align:center;font-weight:600}
.list-tip{margin:14px 6px 2px;font-size:12px;color:#84938A;line-height:1.7}
.club-main{min-width:0}.skeleton-main{padding:22px;border-radius:16px}
.empty-state{padding:56px 20px;border:1px dashed var(--border);border-radius:16px;background:var(--surface)}
:global([data-theme='dark'] .club-item:hover){background:#17301F}
:global([data-theme='dark'] .club-item.selected){background:#17301F;border-color:#245C3A}
:global([data-theme='dark'] .role-tag.owner){background:#17301F;color:#65B985}
@media(max-width:1100px){.my-club-layout{grid-template-columns:1fr}.club-list{position:static}}
</style>
