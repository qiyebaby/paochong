<script setup lang="ts">
import {onActivated,onBeforeUnmount,onMounted,ref,watch} from 'vue';
import {useRoute,useRouter} from 'vue-router';
import {Tabs} from 'ant-design-vue';
import {clubMemberApi} from '../../api/club';
import MyClubsView from './MyClubsView.vue';
import MyRunnerView from './MyRunnerView.vue';
import ClubNotificationsView from './ClubNotificationsView.vue';

type CenterTab='clubs'|'runner'|'notifications';
const route=useRoute();const router=useRouter();
function tabFromQuery(value:unknown):CenterTab{
 return value==='runner'||value==='notifications'?value:'clubs';
}
const tab=ref<CenterTab>(tabFromQuery(route.query.tab));
watch(()=>route.query.tab,value=>{tab.value=tabFromQuery(value);});
function changeTab(key:string|number){
 const next=tabFromQuery(key);tab.value=next;
 void router.replace({path:'/club/mine',query:next==='clubs'?{club:route.query.club}:{tab:next}});
}
const pending=ref(0);
async function refreshPending(){
 try{pending.value=(await clubMemberApi.notifications()).pendingCount;}
 catch{pending.value=0;}
}
onMounted(()=>{void refreshPending();window.addEventListener('club-notifications-changed',refreshPending);window.addEventListener('focus',refreshPending);});
onActivated(()=>{tab.value=tabFromQuery(route.query.tab);void refreshPending();});
onBeforeUnmount(()=>{window.removeEventListener('club-notifications-changed',refreshPending);window.removeEventListener('focus',refreshPending);});
</script>
<template>
 <Tabs :active-key="tab" class="center-tabs" :destroy-inactive-tab-pane="true" @change="changeTab">
  <Tabs.TabPane key="clubs" tab="我的跑团">
   <MyClubsView embedded/>
  </Tabs.TabPane>
  <Tabs.TabPane key="runner" tab="我的跑友">
   <MyRunnerView/>
  </Tabs.TabPane>
  <Tabs.TabPane key="notifications">
   <template #tab><span class="notice-tab">通知<span v-if="pending" class="notice-badge">{{pending>99?'99+':pending}}</span></span></template>
   <ClubNotificationsView embedded/>
  </Tabs.TabPane>
 </Tabs>
</template>
<style scoped>
.center-tabs :deep(.ant-tabs-nav){margin-bottom:18px}
.center-tabs :deep(.ant-tabs-tab){font-size:15px;padding:10px 4px}
.notice-tab{display:inline-flex;align-items:center;gap:6px}
.notice-badge{padding:0 7px;border-radius:999px;background:#dc2626;color:#fff;font-size:11px;line-height:17px;font-weight:600}
</style>
