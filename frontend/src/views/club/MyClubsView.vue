<script setup lang="ts">
import {onActivated,onBeforeUnmount,onDeactivated,onMounted,ref} from 'vue';
import {Empty,Spin} from 'ant-design-vue';
import {clubManageApi,type MyClubs} from '../../api/club';
import {errorMessage} from '../../api/client';
import {toastOnError} from '../../error-toast';
import ClubCard from './ClubCard.vue';
defineProps<{embedded?:boolean}>();
const mine=ref<MyClubs>({created:[],joined:[]});const loading=ref(false);
const error=ref('');toastOnError(error);
let active=false;let request=0;
async function load(){
 const id=++request;loading.value=true;
 try{const result=await clubManageApi.mine();if(id===request){mine.value=result;error.value='';}}
 catch(cause){if(id===request)error.value=errorMessage(cause);}
 finally{if(id===request)loading.value=false;}
}
function start(){if(active)return;active=true;void load();}
function stop(){active=false;++request;}
onMounted(start);onActivated(start);onDeactivated(stop);onBeforeUnmount(stop);
</script>
<template>
 <div v-if="!embedded" class="page-heading"><div><div class="overline">RUNNING CLUB</div><h1>我的跑团</h1></div></div>
 <Spin :spinning="loading">
  <template v-if="mine.created.length||mine.joined.length">
   <section v-if="mine.created.length" class="group">
    <div class="group-head"><h2>我创建的跑团</h2><span>{{mine.created.length}} 个</span></div>
    <div class="club-grid"><ClubCard v-for="club in mine.created" :key="club.id" :club="club" show-week/></div>
   </section>
   <section v-if="mine.joined.length" class="group">
    <div class="group-head"><h2>我加入的跑团</h2><span>{{mine.joined.length}} 个</span></div>
    <div class="club-grid"><ClubCard v-for="club in mine.joined" :key="club.id" :club="club" show-week/></div>
   </section>
  </template>
  <div v-else-if="!loading" class="empty-state"><Empty description="你还没有加入任何跑团"/></div>
 </Spin>
</template>
<style scoped>
.group{margin-bottom:30px}
.group-head{display:flex;align-items:center;gap:10px;margin:0 0 16px}
.group-head h2{margin:0;font-size:17px;font-weight:700}
.group-head span{padding:2px 9px;border-radius:999px;background:var(--blue-soft);color:var(--blue-text);font-size:12px;font-weight:600}
.group-head::after{content:'';flex:1;height:1px;background:var(--border)}
.club-grid{display:grid;grid-template-columns:repeat(auto-fill,minmax(440px,1fr));gap:20px}
.empty-state{padding:56px 20px;border:1px dashed var(--border);border-radius:14px;background:var(--surface)}
@media(max-width:900px){.club-grid{grid-template-columns:1fr}}
</style>
