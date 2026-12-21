<script setup lang="ts">
import {computed,onActivated,onMounted,ref,watch} from 'vue';
import {Empty,Modal,Pagination,Spin,message} from 'ant-design-vue';
import {clubActivityApi,clubMemberApi,type ClubActivityDetail,type ClubFeedItem,type ClubMember} from '../../api/club';
import {errorMessage} from '../../api/client';

const props=defineProps<{clubId:string;clubName?:string}>();
const joins=ref<ClubMember[]>([]);
const items=ref<ClubFeedItem[]>([]);const total=ref(0);const page=ref(1);const pageSize=10;
const loading=ref(false);const loaded=ref(false);const detail=ref<ClubActivityDetail>();const detailOpen=ref(false);const detailLoading=ref(false);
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
async function openDetail(item:ClubFeedItem){detailOpen.value=true;detailLoading.value=true;detail.value=undefined;
 try{detail.value=await clubActivityApi.detail(props.clubId,item.activityId);}
 catch(cause){message.error(errorMessage(cause));detailOpen.value=false;}finally{detailLoading.value=false;}}
async function toggleHidden(item:ClubFeedItem){try{const result=await clubActivityApi.setHidden(item.activityId,!item.hidden);
 message.success(result.message);await load();}catch(cause){message.error(errorMessage(cause));}}
const routeSegments=computed(()=>{const segments=(detail.value?.routeSegments??[]).filter(seg=>seg.length>1);const all=segments.flat();if(all.length<2)return [];
 const lats=all.map(p=>p.latitude),lngs=all.map(p=>p.longitude);
 const minLat=Math.min(...lats),maxLat=Math.max(...lats),minLng=Math.min(...lngs),maxLng=Math.max(...lngs);
 const spanLat=Math.max(maxLat-minLat,1e-6),spanLng=Math.max(maxLng-minLng,1e-6);
 const scale=Math.min(560/spanLng,200/spanLat);
 const offsetX=(600-spanLng*scale)/2,offsetY=(240-spanLat*scale)/2;
 return segments.map(seg=>seg.map(p=>((p.longitude-minLng)*scale+offsetX).toFixed(1)+','+(240-((p.latitude-minLat)*scale+offsetY)).toFixed(1)).join(' '));});
const routePoints=computed(()=>routeSegments.value.join(' '));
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
     <button v-if="item.detailAvailable" type="button" class="studio-button small" @click="openDetail(item)">查看详情</button>
     <span v-else class="muted">未开放详情</span>
     <button v-if="item.self" type="button" class="studio-button small ghost" @click="toggleHidden(item)">{{item.hidden?'取消隐藏':'隐藏此条'}}</button>
    </div>
   </li>
  </ul>
  <Pagination v-if="total>pageSize" v-model:current="page" :total="total" :page-size="pageSize" size="small" class="feed-page" @change="load"/>
 </Spin>
 <Modal v-model:open="detailOpen" :title="detail?detail.nickname+' 的运动详情':'运动详情'" :footer="null" width="640px">
  <Spin :spinning="detailLoading">
   <template v-if="detail">
    <p class="detail-meta">{{when(detail.startTime)}} · {{sportLabels[detail.sportType]??detail.sportType}} · {{detail.activityName}}</p>
    <div class="detail-grid">
     <div><span>距离</span><strong>{{km(detail.distanceM)}}</strong></div>
     <div><span>用时</span><strong>{{duration(detail.durationS)}}</strong></div>
     <div><span>平均配速</span><strong>{{pace(detail)}}</strong></div>
     <div><span>平均心率</span><strong>{{detail.averageHeartRate?detail.averageHeartRate+' bpm':'未共享'}}</strong></div>
     <div><span>最大心率</span><strong>{{detail.maxHeartRate?detail.maxHeartRate+' bpm':'未共享'}}</strong></div>
     <div><span>平均步频</span><strong>{{detail.averageCadence?detail.averageCadence+' spm':'未共享'}}</strong></div>
     <div><span>累计爬升</span><strong>{{detail.totalAscent!=null?Math.round(detail.totalAscent)+' m':'—'}}</strong></div>
     <div><span>卡路里</span><strong>{{detail.calories!=null?Math.round(detail.calories)+' kcal':'—'}}</strong></div>
     <div><span>VO₂max</span><strong>{{detail.vo2max!=null?detail.vo2max.toFixed(1):'—'}}</strong></div>
    </div>
    <svg v-if="routeSegments.length" class="route-svg" viewBox="0 0 600 240"><polyline v-for="(seg,i) in routeSegments" :key="i" :points="seg"/></svg>
    <p v-else class="detail-meta">{{detail.gpsShared?'暂无 GPS 轨迹数据':'GPS 路线未共享（成员默认隐藏精确路线）'}}</p>
   </template>
  </Spin>
 </Modal>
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
