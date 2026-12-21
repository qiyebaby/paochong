<script setup lang="ts">
import {computed,onActivated,onBeforeUnmount,onDeactivated,onMounted,ref} from 'vue';
import {useRouter} from 'vue-router';
import {Empty,Pagination,Select,Spin,message} from 'ant-design-vue';
import {clubManageApi,clubMemberApi,clubTypeLabels,type ClubCard as Club,type ClubEligibility,type PlazaStats} from '../../api/club';
import {errorMessage} from '../../api/client';
import {toastOnError} from '../../error-toast';
import StudioIcon from '../../components/StudioIcon.vue';
import ClubEditor from './ClubEditor.vue';
import {plazaBanner,plazaCoverCity,plazaCoverDawn,plazaCoverForest} from '../../assets/images/club-plaza';
const router=useRouter();
const eligibility=ref<ClubEligibility>();const stats=ref<PlazaStats>();
const records=ref<Club[]>([]);const recommended=ref<Club[]>([]);
const total=ref(0);const page=ref(1);const pageSize=9;
const keyword=ref('');const sort=ref('RECOMMEND');
const clubType=ref<string>();const size=ref<string>();const joinType=ref<string>();
const loading=ref(false);const editorOpen=ref(false);const joiningId=ref('');
const error=ref('');toastOnError(error);
const covers=[plazaCoverCity,plazaCoverDawn,plazaCoverForest];
let active=false;let request=0;
const progress=computed(()=>eligibility.value?Math.min(100,eligibility.value.recentDistanceM/Math.max(1,eligibility.value.requiredDistanceM)*100):0);
const heroStyle=computed(()=>({backgroundImage:`linear-gradient(90deg,var(--plaza-hero-shade) 0%,var(--plaza-hero-shade) 34%,transparent 62%),url(${plazaBanner})`}));
function km(m:number){return (m/1000).toLocaleString('zh-CN',{maximumFractionDigits:1});}
function num(n:number){return n.toLocaleString('zh-CN');}
async function load(){
 const id=++request;loading.value=true;
 try{
  const [check,list,top,plaza]=await Promise.all([clubManageApi.eligibility(),
   clubManageApi.browse({keyword:keyword.value.trim(),sort:sort.value,size:size.value??'',
    clubType:clubType.value??'',joinType:joinType.value??'',page:page.value,pageSize}),
   clubManageApi.browse({sort:'ACTIVE',page:1,pageSize:3}),
   clubManageApi.plazaStats()]);
  if(id!==request)return;
  eligibility.value=check;records.value=list.records;total.value=list.total;
  recommended.value=top.records;stats.value=plaza;error.value='';
 }catch(cause){if(id===request)error.value=errorMessage(cause);}
 finally{if(id===request)loading.value=false;}
}
function search(){page.value=1;void load();}
function paginate(next:number){page.value=next;void load();}
function create(){
 if(!eligibility.value)return;
 if(!eligibility.value.eligible){message.warning(eligibility.value.reason??'暂未达到创建条件');return;}
 editorOpen.value=true;
}
function saved(club:Club){void router.push('/club/'+club.id);}
function open(club:Club){void router.push('/club/'+club.id);}
function joinLabel(club:Club){
 if(club.myRole)return '已加入';
 if(club.joinStatus==='PENDING')return '申请待审核';
 if(club.joinStatus==='INVITED')return '已收到邀请';
 if(club.joinType==='PUBLIC')return '加入跑团';
 if(club.joinType==='APPROVAL')return '申请加入';
 return '邀请加入';
}
function joinDisabled(club:Club){
 return !!club.myRole||club.joinStatus==='PENDING'||club.joinStatus==='INVITED'
  ||club.joinType==='INVITE'||joiningId.value===club.id;
}
async function join(club:Club){
 if(joinDisabled(club))return;
 joiningId.value=club.id;
 try{
  const result=await clubMemberApi.apply(club.id,'');
  message.success(result.message);await load();
 }catch(cause){message.error(errorMessage(cause));}
 finally{joiningId.value='';}
}
function start(){if(active)return;active=true;void load();}
function stop(){active=false;++request;}
onMounted(start);onActivated(start);onDeactivated(stop);onBeforeUnmount(stop);
</script>
<template>
 <div class="plaza">
  <section class="hero" :style="heroStyle">
   <div class="hero-main">
    <h1>跑团广场<svg class="leaf" viewBox="0 0 24 24" aria-hidden="true"><path d="M5 19C5 10 12 4 20 4c0 8-5 15-13 15M5 19c3-6 7-9 11-11" fill="none" stroke="currentColor" stroke-width="2" stroke-linecap="round"/></svg></h1>
    <p>找到志同道合的跑友，一起坚持每一步。</p>
    <div class="hero-stats">
     <div class="hero-stat"><StudioIcon name="users"/><div><span>平台跑团总数</span><strong>{{num(stats?.clubCount??0)}} <small>个</small></strong></div></div>
     <div class="hero-stat"><StudioIcon name="users"/><div><span>跑团成员总数</span><strong>{{num(stats?.memberCount??0)}} <small>人</small></strong></div></div>
    </div>
   </div>
   <button type="button" class="create-button" :disabled="!!eligibility&&!eligibility.hasCreatePermission"
    :title="eligibility&&!eligibility.hasCreatePermission?(eligibility.reason??'暂无创建跑团权限'):''" @click="create">＋ 创建跑团</button>
  </section>

  <section v-if="eligibility&&!eligibility.eligible&&eligibility.ownedClubCount<eligibility.maxOwnedClubs" class="eligibility">
   <div><strong>创建跑团条件</strong><span>{{eligibility.reason}}</span></div>
   <template v-if="eligibility.hasCreatePermission">
    <div class="progress"><i :style="{width:progress+'%'}"/></div>
    <span class="progress-text">近{{eligibility.windowDays}}天手表同步 {{km(eligibility.recentDistanceM)}} / {{km(eligibility.requiredDistanceM)}} km</span>
   </template>
  </section>

  <section class="filters">
   <div class="search-box">
    <StudioIcon name="route"/>
    <input v-model="keyword" type="text" maxlength="100" placeholder="搜索跑团名称、跑团编号或关键词…" @keyup.enter="search"/>
   </div>
   <label class="filter-item">跑团类型：
    <Select v-model:value="clubType" allow-clear placeholder="全部" class="filter-select" @change="search"
     :options="Object.entries(clubTypeLabels).map(([value,label])=>({value,label}))"/>
   </label>
   <label class="filter-item">跑团规模：
    <Select v-model:value="size" allow-clear placeholder="全部" class="filter-select" @change="search"
     :options="[{value:'UNDER10',label:'10人以下'},{value:'FROM10TO50',label:'10–50人'},{value:'FROM50TO100',label:'50–100人'},{value:'OVER100',label:'100人以上'}]"/>
   </label>
   <label class="filter-item">加入方式：
    <Select v-model:value="joinType" allow-clear placeholder="全部" class="filter-select" @change="search"
     :options="[{value:'PUBLIC',label:'直接加入'},{value:'APPROVAL',label:'申请加入'},{value:'INVITE',label:'邀请加入'}]"/>
   </label>
   <label class="filter-item">排序方式：
    <Select v-model:value="sort" class="filter-select" @change="search"
     :options="[{value:'RECOMMEND',label:'推荐排序'},{value:'MEMBERS',label:'成员最多'},{value:'NEW',label:'最新创建'},{value:'ACTIVE',label:'近期最活跃'}]"/>
   </label>
   <button type="button" class="search-button" @click="search">搜索</button>
  </section>

  <Spin :spinning="loading">
   <template v-if="recommended.length">
    <div class="section-head"><h2><svg class="leaf" viewBox="0 0 24 24" aria-hidden="true"><path d="M5 19C5 10 12 4 20 4c0 8-5 15-13 15M5 19c3-6 7-9 11-11" fill="none" stroke="currentColor" stroke-width="2" stroke-linecap="round"/></svg>推荐跑团</h2><span>发现活跃跑团，和跑友一起向前。</span></div>
    <section class="recommend-grid">
     <article v-for="(club,index) in recommended" :key="club.id" class="recommend-card">
      <img class="cover" :src="covers[index%covers.length]" alt="" @click="open(club)"/>
      <div class="recommend-body">
       <span class="tag-row"><span v-if="club.pinned" class="pinned-tag">置顶</span><span class="type-tag">{{clubTypeLabels[club.clubType]??club.clubType}}</span></span>
       <h3 @click="open(club)">{{club.name}}</h3>
       <div class="card-meta"><span><StudioIcon name="users"/>{{club.memberCount}}人</span><span><StudioIcon name="footprints"/>{{km(club.last30DistanceM)}} km</span></div>
       <p>{{club.description||'这个跑团还没有填写简介。'}}</p>
       <button type="button" class="join-button" :class="{outline:club.joinType==='APPROVAL'&&!club.myRole,disabled:joinDisabled(club)}"
        :disabled="joinDisabled(club)" @click="join(club)">{{joinLabel(club)}}</button>
      </div>
     </article>
    </section>
   </template>

   <div class="section-head"><h2><svg class="leaf" viewBox="0 0 24 24" aria-hidden="true"><path d="M5 19C5 10 12 4 20 4c0 8-5 15-13 15M5 19c3-6 7-9 11-11" fill="none" stroke="currentColor" stroke-width="2" stroke-linecap="round"/></svg>发现更多跑团</h2><span>浏览跑团，找到适合自己的跑步组织。</span></div>
   <Empty v-if="!loading&&!records.length" description="还没有符合条件的跑团，达到条件后可以创建第一个"/>
   <section v-else class="club-grid">
    <article v-for="club in records" :key="club.id" class="club-card">
     <div class="club-head">
      <img v-if="club.logo" class="club-logo" :src="club.logo" alt="" referrerpolicy="no-referrer"/>
      <div v-else class="club-logo fallback">{{club.name.trim().slice(0,1)||'跑'}}</div>
      <div class="club-title">
       <h3 @click="open(club)">{{club.name}} <small>#{{club.clubCode}}</small></h3>
       <p>{{club.description||'这个跑团还没有填写简介。'}}</p>
      </div>
      <span class="tag-row"><span v-if="club.pinned" class="pinned-tag">置顶</span><span class="type-tag">{{clubTypeLabels[club.clubType]??club.clubType}}</span></span>
     </div>
     <div class="club-foot">
      <span class="card-meta"><span><StudioIcon name="users"/>{{club.memberCount}}人</span><span><StudioIcon name="footprints"/>{{km(club.last30DistanceM)}} km</span></span>
      <span class="owner">
       <img v-if="club.ownerAvatar" :src="club.ownerAvatar" alt="" referrerpolicy="no-referrer"/>
       <i v-else>{{club.ownerNickname.trim().slice(0,1)}}</i>{{club.ownerNickname}}
      </span>
      <button type="button" class="join-button small" :class="{outline:club.joinType==='APPROVAL'&&!club.myRole,disabled:joinDisabled(club)}"
       :disabled="joinDisabled(club)" @click="join(club)">{{joinLabel(club)}}</button>
     </div>
    </article>
   </section>
   <div v-if="total>pageSize" class="pagination-row">
    <Pagination :current="page" :page-size="pageSize" :total="total" :show-total="(value:number)=>'共 '+value+' 个跑团'" @change="paginate"/>
   </div>
  </Spin>
 </div>
 <ClubEditor v-model:open="editorOpen" @saved="saved"/>
</template>
<style scoped>
.plaza{--eco:#269b65;--eco-deep:#197a4e;--eco-soft:#e9f5ed;--eco-text:#26352d;--eco-muted:#84938a;
 --plaza-hero-shade:rgba(246,249,247,.94);--plaza-card:#fff;--plaza-border:#e3efe6;--plaza-tag-bg:#e9f5ed;--plaza-tag-text:#197a4e;
 display:flex;flex-direction:column;gap:18px}
.hero{position:relative;display:flex;align-items:flex-start;justify-content:space-between;gap:20px;min-height:196px;
 padding:26px 30px;border-radius:18px;background-size:cover;background-position:center right;border:1px solid var(--plaza-border)}
.hero-main h1{margin:0;font-size:38px;font-weight:800;color:var(--eco-deep);letter-spacing:.02em}
.hero-main h1 .leaf{width:24px;height:24px;color:#65b985;vertical-align:top;margin-left:6px}
.hero-main p{margin:8px 0 18px;font-size:16px;color:var(--eco-text)}
.hero-stats{display:flex;gap:14px;flex-wrap:wrap}
.hero-stat{display:flex;align-items:center;gap:12px;padding:12px 20px;border-radius:14px;background:var(--plaza-card);box-shadow:0 4px 16px rgb(25 122 78 / 10%)}
.hero-stat svg{width:26px;height:26px;color:var(--eco)}
.hero-stat span{display:block;font-size:12px;color:var(--eco-muted)}
.hero-stat strong{font-size:24px;color:var(--eco-text)}.hero-stat small{font-size:13px;font-weight:500;color:var(--eco-muted)}
.create-button{flex-shrink:0;padding:13px 30px;border:0;border-radius:999px;background:var(--eco);color:#fff;
 font-size:16px;font-weight:600;cursor:pointer;box-shadow:0 8px 20px rgb(38 155 101 / 35%)}
.create-button:hover:not(:disabled){background:var(--eco-deep)}
.create-button:disabled{background:var(--eco-soft);color:var(--eco-muted);box-shadow:none;cursor:not-allowed}
.eligibility{display:flex;align-items:center;gap:18px;padding:14px 20px;border-radius:14px;background:var(--plaza-card);border:1px solid var(--plaza-border)}
.eligibility div:first-child{display:flex;flex-direction:column}.eligibility span{font-size:12px;color:var(--eco-muted)}
.progress{flex:1;height:8px;border-radius:999px;background:var(--eco-soft);overflow:hidden}
.progress i{display:block;height:100%;border-radius:999px;background:linear-gradient(90deg,#65b985,#269b65)}
.progress-text{font-size:12px;color:var(--eco-muted);white-space:nowrap}
.filters{display:flex;align-items:center;gap:14px;flex-wrap:wrap;padding:16px 20px;border-radius:16px;
 background:var(--plaza-card);border:1px solid var(--plaza-border)}
.search-box{display:flex;align-items:center;gap:8px;flex:1;min-width:230px;padding:0 14px;height:42px;
 border-radius:999px;background:var(--eco-soft)}
.search-box svg{width:17px;height:17px;color:var(--eco-muted);flex-shrink:0}
.search-box input{flex:1;min-width:0;border:0;background:transparent;outline:none;font:inherit;color:var(--eco-text)}
.filter-item{display:flex;align-items:center;gap:6px;font-size:13px;color:var(--eco-muted);white-space:nowrap}
.filter-select{width:128px}
.filter-select :deep(.ant-select-selector){border-radius:999px!important;background:var(--eco-soft)!important;border-color:transparent!important;color:var(--eco-deep)!important}
.search-button{padding:10px 24px;border:0;border-radius:999px;background:var(--eco);color:#fff;font-weight:600;cursor:pointer}
.search-button:hover{background:var(--eco-deep)}
.section-head{display:flex;align-items:baseline;gap:14px;margin:8px 2px 14px}
.section-head h2{margin:0;font-size:21px;color:var(--eco-text)}
.section-head h2 .leaf{width:18px;height:18px;color:var(--eco);vertical-align:-3px;margin-right:6px}
.section-head span{font-size:13px;color:var(--eco-muted)}
.recommend-grid{display:grid;grid-template-columns:repeat(3,minmax(0,1fr));gap:18px;margin-bottom:10px}
.recommend-card{display:flex;gap:16px;padding:16px;border-radius:18px;background:var(--plaza-card);
 border:1px solid var(--plaza-border);box-shadow:0 4px 18px rgb(25 122 78 / 6%)}
.cover{width:42%;min-height:150px;object-fit:cover;border-radius:14px;cursor:pointer}
.recommend-body{flex:1;min-width:0;display:flex;flex-direction:column;align-items:flex-start;gap:8px}
.recommend-body h3{margin:0;font-size:19px;color:var(--eco-text);cursor:pointer;white-space:nowrap;overflow:hidden;text-overflow:ellipsis;max-width:100%}
.recommend-body p{margin:0;font-size:13px;color:var(--eco-muted);line-height:1.55;display:-webkit-box;-webkit-line-clamp:2;-webkit-box-orient:vertical;overflow:hidden}
.type-tag{padding:3px 10px;border-radius:999px;background:var(--plaza-tag-bg);color:var(--plaza-tag-text);font-size:11px;white-space:nowrap}
.tag-row{display:inline-flex;gap:6px;align-items:center;flex-shrink:0}.pinned-tag{padding:2px 8px;border-radius:999px;background:#fef3c7;color:#b45309;font-size:11px;font-weight:700}
.card-meta{display:flex;gap:16px;font-size:13px;color:var(--eco-text);font-weight:600}
.card-meta span{display:inline-flex;align-items:center;gap:5px}
.card-meta svg{width:15px;height:15px;color:var(--eco)}
.join-button{margin-top:auto;padding:9px 34px;border:0;border-radius:999px;background:var(--eco);color:#fff;
 font-size:14px;font-weight:600;cursor:pointer}
.join-button:hover:not(:disabled){background:var(--eco-deep)}
.join-button.outline{background:transparent;border:1.5px solid var(--eco);color:var(--eco-deep)}
.join-button.disabled,.join-button:disabled{background:var(--eco-soft);color:var(--eco-muted);cursor:default}
.join-button.small{margin-top:0;margin-left:auto;padding:7px 20px;font-size:13px}
.club-grid{display:grid;grid-template-columns:repeat(3,minmax(0,1fr));gap:18px}
.club-card{display:flex;flex-direction:column;gap:14px;padding:18px;border-radius:18px;background:var(--plaza-card);
 border:1px solid var(--plaza-border);box-shadow:0 4px 18px rgb(25 122 78 / 5%);transition:transform .18s,box-shadow .18s}
.club-card:hover{transform:translateY(-2px);box-shadow:0 10px 26px rgb(25 122 78 / 12%)}
.club-head{display:flex;align-items:flex-start;gap:14px}
.club-logo{width:62px;height:62px;border-radius:50%;object-fit:cover;flex-shrink:0}
.club-logo.fallback{display:grid;place-items:center;font-size:25px;font-weight:700;color:#fff;
 background:linear-gradient(135deg,#65b985,#197a4e)}
.club-title{flex:1;min-width:0}
.club-title h3{margin:2px 0 6px;font-size:17px;color:var(--eco-text);cursor:pointer;white-space:nowrap;overflow:hidden;text-overflow:ellipsis}
.club-title h3 small{font-size:12px;font-weight:500;color:var(--eco-muted)}
.club-title p{margin:0;font-size:13px;color:var(--eco-muted);line-height:1.55;display:-webkit-box;-webkit-line-clamp:2;-webkit-box-orient:vertical;overflow:hidden}
.club-foot{display:flex;align-items:center;gap:14px;flex-wrap:wrap}
.owner{display:inline-flex;align-items:center;gap:6px;font-size:13px;color:var(--eco-muted)}
.owner img,.owner i{width:24px;height:24px;border-radius:50%;object-fit:cover}
.owner i{display:grid;place-items:center;font-style:normal;font-size:11px;color:#fff;background:var(--eco)}
.pagination-row{display:flex;justify-content:center;margin-top:22px}
:global(html[data-theme='dark'] .plaza){--eco:#3cb179;--eco-deep:#7bd3a5;--eco-soft:#173527;--eco-text:#e6f2ea;
 --eco-muted:#93a89b;--plaza-hero-shade:rgba(10,26,18,.92);--plaza-card:#141a16;--plaza-border:#24402f;
 --plaza-tag-bg:#173527;--plaza-tag-text:#7bd3a5}
:global(html[data-theme='dark'] .plaza .hero-stat){box-shadow:0 4px 16px rgb(0 0 0 / 35%)}
:global(html[data-theme='dark'] .plaza .filter-select .ant-select-selector){color:#7bd3a5!important}
:global(html[data-theme='dark'] .plaza .join-button.disabled),
:global(html[data-theme='dark'] .plaza .join-button:disabled){background:#1d2b22;color:#93a89b}
@media(max-width:1200px){.recommend-grid,.club-grid{grid-template-columns:repeat(2,minmax(0,1fr))}}
@media(max-width:760px){.recommend-grid,.club-grid{grid-template-columns:1fr}.hero{flex-direction:column}.cover{width:36%}}
</style>
