<script setup lang="ts">
import {computed,onActivated,onBeforeUnmount,onDeactivated,onMounted,ref} from 'vue';
import {useRouter} from 'vue-router';
import {Empty,Pagination,Select,Spin,message} from 'ant-design-vue';
import {clubManageApi,type ClubCard as Club,type ClubEligibility} from '../../api/club';
import {errorMessage} from '../../api/client';
import {toastOnError} from '../../error-toast';
import StudioIcon from '../../components/StudioIcon.vue';
import ClubCard from './ClubCard.vue';
import ClubEditor from './ClubEditor.vue';
const router=useRouter();
const eligibility=ref<ClubEligibility>();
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
  const [check,list,regionList]=await Promise.all([clubManageApi.eligibility(),
   clubManageApi.browse({keyword:keyword.value.trim(),sort:sort.value,region:region.value??'',size:size.value??'',page:page.value,pageSize}),
   clubManageApi.regions()]);
  if(id!==request)return;
  eligibility.value=check;records.value=list.records;total.value=list.total;regions.value=regionList;error.value='';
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
function start(){if(active)return;active=true;void load();}
function stop(){active=false;++request;}
onMounted(start);onActivated(start);onDeactivated(stop);onBeforeUnmount(stop);
</script>
<template>
 <Spin :spinning="loading">
  <section v-if="eligibility&&!eligibility.eligible&&eligibility.ownedClubCount<eligibility.maxOwnedClubs" class="eligibility panel">
   <div><strong>创建跑团条件</strong><span>{{eligibility.reason}}</span></div>
   <div class="progress"><i :style="{width:progress+'%'}"/></div>
   <span class="progress-text">近{{eligibility.windowDays}}天 {{km(eligibility.recentDistanceM)}} / {{km(eligibility.requiredDistanceM)}} km</span>
  </section>
  <section class="filters panel">
   <div class="search-row">
    <input v-model="keyword" class="search-input" type="text" maxlength="100" placeholder="搜索跑团名称、简介、地区或跑团编码" @keyup.enter="search"/>
    <button type="button" class="studio-button primary" @click="search">搜索</button>
    <button type="button" class="studio-button primary create-button" @click="create"><StudioIcon name="users"/>创建跑团</button>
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
@media(max-width:900px){.club-grid{grid-template-columns:1fr}.search-row{flex-wrap:wrap}.search-input{flex-basis:100%}}
</style>
