<script setup lang="ts">
import {onActivated,onMounted,ref,watch} from 'vue';
import {Empty,Pagination,Spin,message} from 'ant-design-vue';
import {useRouter} from 'vue-router';
import {clubActivityApi,clubMemberApi,type ClubFeedItem,type ClubMember} from '../../api/club';
import {errorMessage} from '../../api/client';
import {useTabsStore} from '../../stores/tabs';
import {activityTabTitle} from '../activities/tab-title';

const props=defineProps<{clubId:string;clubName?:string}>();
const joins=ref<ClubMember[]>([]);
const items=ref<ClubFeedItem[]>([]);const total=ref(0);const page=ref(1);const pageSize=10;
const loading=ref(false);const loaded=ref(false);const router=useRouter();const tabs=useTabsStore();
const sportLabels:Record<string,string>={OUTDOOR_RUN:'户外跑',INDOOR_RUN:'室内跑',TRAIL_RUN:'越野跑'};
function km(m:number|null){return m==null?'—':(m/1000).toFixed(2)+' km';}
function duration(s:number|null){if(s==null)return '—';const h=Math.floor(s/3600),m=Math.floor(s%3600/60),sec=s%60;return (h?h+':':'')+String(m).padStart(2,'0')+':'+String(sec).padStart(2,'0');}
function pace(item:{distanceM:number|null;durationS:number|null}){if(!item.distanceM||!item.durationS)return '—';const p=Math.round(item.durationS/(item.distanceM/1000));return Math.floor(p/60)+"'"+String(p%60).padStart(2,'0')+'"/km';}
function when(value:string){return new Date(value).toLocaleString('zh-CN',{month:'numeric',day:'numeric',hour:'2-digit',minute:'2-digit'});}
function ago(value:string){const diff=Date.now()-new Date(value).getTime();const mins=Math.floor(diff/60000);
 if(mins<1)return '刚刚';if(mins<60)return mins+'分钟前';const hours=Math.floor(mins/60);
 if(hours<24)return hours+'小时前';const days=Math.floor(hours/24);return days<30?days+'天前':when(value);}
async function load(){if(!loaded.value)loading.value=true;try{const result=await clubActivityApi.feed(props.clubId,page.value,pageSize);items.value=result.records;total.value=result.total;loaded.value=true;
  if(page.value===1){try{const members=await clubMemberApi.members(props.clubId);
   joins.value=members.filter(m=>!m.self&&Date.now()-new Date(m.joinedAt).getTime()<30*86400000)
    .sort((a,b)=>+new Date(b.joinedAt)-+new Date(a.joinedAt)).slice(0,3);}catch{joins.value=[];}}
  else joins.value=[];}
 catch(cause){message.error(errorMessage(cause));}finally{loading.value=false;}}
function openDetail(item:ClubFeedItem){const path='/profile/friend/'+item.userId+'/activities/'+item.activityId;tabs.open(path,activityTabTitle(item.sportType,item.startTime));void router.push({path,query:{from:'/club/'+props.clubId}});}
async function toggleHidden(item:ClubFeedItem){try{const result=await clubActivityApi.setHidden(item.activityId,!item.hidden);
 message.success(result.message);await load();}catch(cause){message.error(errorMessage(cause));}}
onMounted(load);onActivated(load);watch(()=>props.clubId,load);
</script>
<template>
 <Spin :spinning="loading&&!loaded">
  <p class="feed-hint">只展示成员授权共享的记录；心率、步频、GPS 按成员各自的共享设置显示，GPS 默认隐藏。自己的记录可单独隐藏。</p>
  <Empty v-if="loaded&&!items.length" description="暂无共享的跑步记录"/>
  <ul v-else class="feed-list">
   <li v-for="member in joins" :key="'join-'+member.userId" class="join-item">
    <img v-if="member.avatar" :src="member.avatar" alt=""/>
    <div v-else class="avatar-fallback">{{member.nickname.slice(0,1)}}</div>
    <div class="feed-main">
     <p class="feed-text"><strong>{{member.nickname}}</strong> 加入了{{props.clubName||'跑团'}}</p>
     <span>{{ago(member.joinedAt)}}</span>
    </div>
    <span class="join-tag">新成员</span>
   </li>
   <li v-for="item in items" :key="item.activityId" :class="{hidden:item.hidden}">
    <img v-if="item.avatar" :src="item.avatar" alt=""/>
    <div v-else class="avatar-fallback">{{item.nickname.slice(0,1)}}</div>
    <div class="feed-main">
     <p class="feed-text"><strong>{{item.nickname}}</strong><em v-if="item.self">（我）</em> 完成了一次 {{km(item.distanceM)}} 跑步，配速 {{pace(item)}}<span v-if="item.hidden" class="tag">已隐藏</span></p>
     <span>{{ago(item.startTime)}} · {{sportLabels[item.sportType]??item.sportType}} · {{item.activityName}}</span>
     <div class="chips">
      <span>{{km(item.distanceM)}}</span><span>{{duration(item.durationS)}}</span><span>{{pace(item)}}</span>
      <span v-if="item.averageHeartRate">{{item.averageHeartRate}} bpm</span>
      <span v-if="item.averageCadence">{{item.averageCadence}} spm</span>
     </div>
    </div>
    <div class="feed-actions">
     <button type="button" class="studio-button small" @click="openDetail(item)">查看详情</button>
     <button v-if="item.self" type="button" class="studio-button small ghost" @click="toggleHidden(item)">{{item.hidden?'取消隐藏':'隐藏此条'}}</button>
    </div>
   </li>
  </ul>
  <Pagination v-if="total>pageSize" v-model:current="page" :total="total" :page-size="pageSize" size="small" class="feed-page" @change="load"/>
 </Spin>
</template>
<style scoped>
.feed-hint{font-size:12px;color:var(--muted);margin:0 0 8px}
.feed-list{list-style:none;margin:0;padding:0}
.feed-list li{display:flex;align-items:center;gap:13px;padding:13px 2px;border-top:1px solid var(--border)}
.feed-list li.hidden{opacity:.55}
.feed-text{margin:0;font-size:14px;color:var(--text);line-height:1.6}.feed-text strong{font-weight:700}
.chips{display:flex;gap:8px;flex-wrap:wrap;margin-top:8px}.chips span{padding:3px 10px;border-radius:7px;background:#E9F5ED;color:#197A4E;font-size:12px;font-weight:600;font-variant-numeric:tabular-nums}
.join-tag{flex-shrink:0;padding:2px 10px;border-radius:999px;background:#E9F5ED;color:#197A4E;font-size:11px;font-weight:600}
:global([data-theme='dark'] .chips span){background:#17301F;color:#65B985}
:global([data-theme='dark'] .join-tag){background:#17301F;color:#65B985}
.feed-list img,.avatar-fallback{width:44px;height:44px;border-radius:50%;object-fit:cover;background:#E9F5ED;display:flex;align-items:center;justify-content:center;font-weight:700;color:#197A4E;flex-shrink:0}
.feed-main{flex:1;min-width:0;display:flex;flex-direction:column}
.feed-main strong{font-size:14px}.feed-main em{font-style:normal;color:var(--muted);font-weight:400}
.feed-main span{font-size:12px;color:var(--muted)}
.tag{margin-left:8px;padding:1px 8px;border-radius:999px;background:var(--blue-soft);color:var(--blue-text);font-size:11px;font-weight:500}
.feed-stats{display:flex;flex-direction:column;text-align:right;font-size:12px;color:var(--muted)}
.feed-stats strong{font-size:16px;color:var(--text)}
.feed-actions{display:flex;flex-direction:column;gap:6px;align-items:flex-end}
.studio-button.small{padding:4px 12px;font-size:12px}
.studio-button.ghost{background:transparent}
.muted{font-size:12px;color:var(--muted)}
.feed-page{margin-top:14px;text-align:right}
.detail-meta{font-size:12px;color:var(--muted)}
.detail-grid{display:grid;grid-template-columns:repeat(3,minmax(0,1fr));gap:14px;margin:14px 0}
.detail-grid span{display:block;font-size:12px;color:var(--muted);margin-bottom:4px}
.detail-grid strong{font-size:17px}
.route-svg{width:100%!important;height:220px!important;background:var(--blue-soft);border-radius:10px;stroke:none}.route-svg polyline{fill:none;stroke:#2185f4;stroke-width:2.5;stroke-linejoin:round;stroke-linecap:round}
</style>
