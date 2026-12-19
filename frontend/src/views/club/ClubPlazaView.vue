<script setup lang="ts">
import {computed,onActivated,onBeforeUnmount,onDeactivated,onMounted,ref} from 'vue';
import {useRouter} from 'vue-router';
import {Empty,Pagination,Select,Spin,message} from 'ant-design-vue';
import {clubApi,clubManageApi,type ClubCard as Club,type ClubEligibility,type MyRunner} from '../../api/club';
import {errorMessage} from '../../api/client';
import {toastOnError} from '../../error-toast';
import StudioIcon from '../../components/StudioIcon.vue';
import defaultAvatar from '../../assets/images/logo-mark.webp';
import ClubCard from './ClubCard.vue';
import ClubEditor from './ClubEditor.vue';
const router=useRouter();
const me=ref<MyRunner>();const eligibility=ref<ClubEligibility>();
const records=ref<Club[]>([]);const total=ref(0);const page=ref(1);const pageSize=12;
const keyword=ref('');const sort=ref('ALL');const region=ref<string>();const size=ref<string>();
const regions=ref<string[]>([]);const loading=ref(false);const editorOpen=ref(false);
const error=ref('');toastOnError(error);
let active=false;let request=0;
const progress=computed(()=>eligibility.value?Math.min(100,eligibility.value.recentDistanceM/Math.max(1,eligibility.value.requiredDistanceM)*100):0);
function km(m:number){return (m/1000).toFixed(1);}
async function load(){
 const id=++request;loading.value=true;
 try{
  const [mine,check,list,regionList]=await Promise.all([clubApi.me(),clubManageApi.eligibility(),
   clubManageApi.browse({keyword:keyword.value.trim(),sort:sort.value,region:region.value??'',size:size.value??'',page:page.value,pageSize}),
   clubManageApi.regions()]);
  if(id!==request)return;
  me.value=mine;eligibility.value=check;records.value=list.records;total.value=list.total;regions.value=regionList;error.value='';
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
async function copyCode(){
 if(!me.value)return;
 try{await navigator.clipboard.writeText(me.value.runnerCode);message.success('跑友编码已复制：'+me.value.runnerCode);}
 catch{message.error('复制失败，请手动复制编码');}
}
function start(){if(active)return;active=true;void load();}
function stop(){active=false;++request;}
onMounted(start);onActivated(start);onDeactivated(stop);onBeforeUnmount(stop);
</script>
<template>
 <div class="page-heading"><div><div class="overline">RUNNING CLUB</div><h1>跑团广场</h1><p>发现跑团、查看本月跑量，或创建属于自己的跑团。</p></div>
  <button type="button" class="studio-button primary create-button" @click="create"><StudioIcon name="users"/>创建跑团</button></div>
 <Spin :spinning="loading">
  <section v-if="me" class="identity-strip">
   <img :src="me.avatar||defaultAvatar" alt="" referrerpolicy="no-referrer"/>
   <div class="identity-main"><strong>{{me.nickname}}</strong><span>跑友编码 {{me.runnerCode}}</span></div>
   <div class="identity-stat"><span>近30天</span><strong>{{km(me.last30DistanceM)}} km</strong></div>
   <div class="identity-stat"><span>累计跑量</span><strong>{{km(me.totalDistanceM)}} km</strong></div>
   <div class="identity-stat"><span>加入 / 创建</span><strong>{{me.joinedClubCount}} / {{me.createdClubCount}}</strong></div>
   <button type="button" class="studio-button" @click="copyCode">复制编码</button>
  </section>
  <section v-if="eligibility&&!eligibility.eligible&&eligibility.ownedClubCount<eligibility.maxOwnedClubs" class="eligibility panel">
   <div><strong>创建跑团条件</strong><span>{{eligibility.reason}}</span></div>
   <div class="progress"><i :style="{width:progress+'%'}"/></div>
   <span class="progress-text">近{{eligibility.windowDays}}天 {{km(eligibility.recentDistanceM)}} / {{km(eligibility.requiredDistanceM)}} km</span>
  </section>
  <section class="filters panel">
   <div class="search-row">
    <input v-model="keyword" class="search-input" type="text" maxlength="100" placeholder="搜索跑团名称、简介、地区或跑团编码" @keyup.enter="search"/>
    <button type="button" class="studio-button primary" @click="search">搜索</button>
   </div>
   <div class="filter-row">
    <div class="sort-tabs">
     <button v-for="item in [{v:'ALL',l:'全部跑团'},{v:'HOT',l:'热门跑团'},{v:'NEW',l:'最新跑团'},{v:'ACTIVE',l:'活跃跑团'},{v:'MONTH_DISTANCE',l:'按月跑量'}]"
      :key="item.v" type="button" :class="{active:sort===item.v}" @click="sort=item.v;search()">{{item.l}}</button>
    </div>
    <Select v-model:value="region" allow-clear placeholder="全部地区" class="filter-select"
     :options="regions.map(value=>({value,label:value}))" @change="search"/>
    <Select v-model:value="size" allow-clear placeholder="成员规模" class="filter-select"
     :options="[{value:'SMALL',label:'1–10 人'},{value:'MEDIUM',label:'11–50 人'},{value:'LARGE',label:'50 人以上'}]" @change="search"/>
   </div>
  </section>
  <Empty v-if="!loading&&!records.length" description="还没有符合条件的跑团，达到条件后可以创建第一个"/>
  <section v-else class="club-grid"><ClubCard v-for="club in records" :key="club.id" :club="club"/></section>
  <div v-if="total>pageSize" class="pagination-row">
   <Pagination :current="page" :page-size="pageSize" :total="total" :show-total="(value:number)=>'共 '+value+' 个跑团'" @change="paginate"/>
  </div>
 </Spin>
 <ClubEditor v-model:open="editorOpen" @saved="saved"/>
</template>
<style scoped>
.create-button{display:flex;align-items:center;gap:7px}.create-button svg{width:16px;height:16px}
.studio-button.primary{background:var(--blue);border-color:var(--blue);color:#fff}
.identity-strip{display:flex;align-items:center;gap:18px;padding:16px 22px;margin-bottom:16px;border-radius:14px;color:#fff;background:linear-gradient(120deg,#1d4ed8,#2563eb 55%,#38bdf8);box-shadow:0 10px 28px #2563eb33}
.identity-strip img{width:54px;height:54px;border-radius:50%;object-fit:cover;background:#fff;border:2px solid #ffffff66}
.identity-main{flex:1;min-width:0;display:flex;flex-direction:column}.identity-main strong{font-size:17px}.identity-main span{font-size:12px;opacity:.88;font-family:Consolas,monospace;letter-spacing:.5px}
.identity-stat{display:flex;flex-direction:column;text-align:right}.identity-stat span{font-size:11px;opacity:.85}.identity-stat strong{font-size:16px}
.identity-strip .studio-button{background:#ffffff22;border-color:#ffffff88;color:#fff}
.eligibility{display:flex;align-items:center;gap:18px;padding:14px 20px;margin-bottom:16px;border-radius:12px}
.eligibility div:first-child{display:flex;flex-direction:column}.eligibility span{font-size:12px;color:var(--muted)}
.progress{flex:1;height:8px;border-radius:999px;background:var(--blue-soft);overflow:hidden}.progress i{display:block;height:100%;border-radius:999px;background:linear-gradient(90deg,#2563eb,#38bdf8)}
.progress-text{font-size:12px;color:var(--muted);white-space:nowrap}
.filters{padding:16px 20px;margin-bottom:18px;border-radius:12px}
.search-row{display:flex;gap:10px;margin-bottom:14px}.search-input{flex:1;min-width:0;padding:9px 13px;border:1px solid var(--border);border-radius:8px;background:var(--surface);color:var(--text);font:inherit}
.search-input:focus{outline:2px solid var(--blue);outline-offset:1px}
.filter-row{display:flex;align-items:center;gap:12px;flex-wrap:wrap}.sort-tabs{display:flex;gap:6px;flex-wrap:wrap;flex:1}
.sort-tabs button{padding:6px 14px;border:1px solid var(--border);border-radius:999px;background:var(--surface);color:var(--muted);cursor:pointer;font-size:13px}
.sort-tabs button.active{background:var(--blue);border-color:var(--blue);color:#fff}.filter-select{width:150px}
.club-grid{display:grid;grid-template-columns:repeat(auto-fill,minmax(360px,1fr));gap:18px}
.pagination-row{display:flex;justify-content:center;margin-top:22px}
@media(max-width:900px){.identity-stat{display:none}.club-grid{grid-template-columns:1fr}}
</style>
