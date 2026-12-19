<script setup lang="ts">
import {onActivated,onBeforeUnmount,onDeactivated,onMounted,ref} from 'vue';
import {useRouter} from 'vue-router';
import {Empty,Spin} from 'ant-design-vue';
import {clubManageApi,type MyClubs} from '../../api/club';
import {errorMessage} from '../../api/client';
import {toastOnError} from '../../error-toast';
import ClubCard from './ClubCard.vue';
const router=useRouter();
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
 <div v-if="!embedded" class="page-heading"><div><div class="overline">RUNNING CLUB</div><h1>我的跑团</h1><p>我创建的跑团与我加入的跑团。</p></div>
  <button type="button" class="studio-button primary" @click="router.push('/club/plaza')">去跑团广场</button></div>
 <div v-else class="embedded-actions"><button type="button" class="studio-button primary" @click="router.push('/club/plaza')">去跑团广场</button></div>
 <Spin :spinning="loading">
  <template v-if="mine.created.length||mine.joined.length">
   <section v-if="mine.created.length" class="group">
    <h2>我创建的跑团</h2>
    <div class="club-grid"><ClubCard v-for="club in mine.created" :key="club.id" :club="club" show-week/></div>
   </section>
   <section v-if="mine.joined.length" class="group">
    <h2>我加入的跑团</h2>
    <div class="club-grid"><ClubCard v-for="club in mine.joined" :key="club.id" :club="club" show-week/></div>
   </section>
  </template>
  <Empty v-else-if="!loading" description="你还没有加入任何跑团">
   <button type="button" class="studio-button primary" @click="router.push('/club/plaza')">去跑团广场看看</button>
  </Empty>
 </Spin>
</template>
<style scoped>
.studio-button.primary{background:var(--blue);border-color:var(--blue);color:#fff}
.embedded-actions{display:flex;justify-content:flex-end;margin-bottom:16px}
.group{margin-bottom:26px}.group h2{margin:0 0 14px;font-size:17px}
.club-grid{display:grid;grid-template-columns:repeat(auto-fill,minmax(360px,1fr));gap:18px}
@media(max-width:900px){.club-grid{grid-template-columns:1fr}}
</style>
