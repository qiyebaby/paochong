<script setup lang="ts">
import {computed,onActivated,onBeforeUnmount,onDeactivated,onMounted,ref} from 'vue';
import {useRouter} from 'vue-router';
import {Empty,Select,Spin} from 'ant-design-vue';
import {clubManageApi,type ClubCard} from '../../api/club';
import {errorMessage} from '../../api/client';
import {toastOnError} from '../../error-toast';
import ClubLeaderboardPanel from './ClubLeaderboardPanel.vue';
const router=useRouter();
const clubs=ref<ClubCard[]>([]);const clubId=ref<string>();const loading=ref(false);
const error=ref('');toastOnError(error);
let active=false;let request=0;
const options=computed(()=>clubs.value.map(c=>({value:c.id,label:c.name+' · '+c.memberCount+' 人'})));
async function load(){
 const id=++request;loading.value=true;
 try{
  const mine=await clubManageApi.mine();
  if(id!==request)return;
  clubs.value=[...mine.created,...mine.joined];
  if(!clubId.value||!clubs.value.some(c=>c.id===clubId.value))clubId.value=clubs.value[0]?.id;
  error.value='';
 }catch(cause){if(id===request)error.value=errorMessage(cause);}
 finally{if(id===request)loading.value=false;}
}
function start(){if(active)return;active=true;void load();}
function stop(){active=false;++request;}
onMounted(start);onActivated(start);onDeactivated(stop);onBeforeUnmount(stop);
</script>
<template>
 <div class="page-heading"><div><div class="overline">RUNNING CLUB</div><h1>跑团排行榜</h1>
  <p>周、月、累计排行榜，只统计成员授权共享的有效跑步记录。</p></div>
  <Select v-if="clubs.length" v-model:value="clubId" :options="options" class="club-select" placeholder="选择跑团"/>
 </div>
 <Spin :spinning="loading">
  <section v-if="clubId" class="panel ranking-panel">
   <ClubLeaderboardPanel :key="clubId" :club-id="clubId"/>
  </section>
  <Empty v-else-if="!loading" description="你还没有加入任何跑团，加入后可查看排行榜">
   <button type="button" class="studio-button primary" @click="router.push('/club/plaza')">去跑团广场看看</button>
  </Empty>
 </Spin>
</template>
<style scoped>
.club-select{width:260px}
.ranking-panel{padding:22px 24px;border-radius:12px}
.studio-button.primary{background:var(--blue);border-color:var(--blue);color:#fff}
</style>
