<script setup lang="ts">
import {computed,onActivated,onMounted,ref} from 'vue';
import {useRoute,useRouter} from 'vue-router';
import {Button,Empty,message,Modal,Pagination,Spin} from 'ant-design-vue';
import {friendApi,type FriendHomepage} from '../../api/club';
import {rankingApi,type RunnerActivityDetail} from '../../api/ranking';
import {errorMessage} from '../../api/client';
import defaultAvatar from '../../assets/images/logo-mark.webp';

const props=defineProps<{id:string}>();
const router=useRouter();const route=useRoute();
const backTarget=(()=>{const from=String(route.query.from??'');
 if(from==='add')return{label:'← 返回添加跑友',path:'/profile',query:{tab:'add'}};
 if(from==='club'&&route.query.clubId)return{label:'← 返回跑团成员',path:'/club/'+String(route.query.clubId),query:{tab:'members'}};
 if(from==='ranking')return{label:'← 返回全站排行榜',path:'/ranking',query:{}};
 return{label:'← 返回我的跑友',path:'/profile',query:{tab:'friends'}};})();
const home=ref<FriendHomepage>();const loading=ref(false);const error=ref('');
const page=ref(1);const pageSize=ref(10);
const detail=ref<RunnerActivityDetail>();const detailOpen=ref(false);const detailLoading=ref(false);
const acting=ref(false);
const historyLabel=computed(()=>{
  const days=home.value?.historyDays??30;
  return days===0?'全部历史':days===180?'最近半年':days===365?'最近 1 年':'最近 '+days+' 天';
});
function km(m:number|null|undefined){return m==null?'—':(m/1000).toFixed(2);}
function pace(distanceM:number|null,durationS:number|null){
  if(!distanceM||!durationS)return '—';
  const value=durationS/(distanceM/1000);
  return Math.floor(value/60)+"'"+String(Math.round(value%60)).padStart(2,'0')+'"';
}
function duration(seconds:number|null){
  if(seconds==null)return '—';
  const h=Math.floor(seconds/3600),m=Math.floor(seconds%3600/60),s=seconds%60;
  return (h?h+':':'')+String(m).padStart(2,'0')+':'+String(s).padStart(2,'0');
}
function dateText(value:string){
  return new Date(value).toLocaleString('zh-CN',{year:'numeric',month:'numeric',day:'numeric',hour:'2-digit',minute:'2-digit'});
}
const sportLabels:Record<string,string>={OUTDOOR_RUN:'户外跑',INDOOR_RUN:'室内跑',TRAIL_RUN:'越野跑'};
async function load(){
  loading.value=true;error.value='';
  try{home.value=await friendApi.homepage(props.id,page.value,pageSize.value);}
  catch(cause){error.value=errorMessage(cause);}
  finally{loading.value=false;}
}
function pageChange(next:number,size:number){page.value=next;pageSize.value=size;void load();}
async function copyCode(){
  if(!home.value)return;
  try{await navigator.clipboard.writeText(home.value.runnerCode);message.success('跑友编码已复制');}
  catch{message.error('复制失败，请手动复制编码');}
}
async function openDetail(activityId:string){
  if(!home.value?.detailShared){message.info('对方未开放运动详情查看');return;}
  detailOpen.value=true;detailLoading.value=true;detail.value=undefined;
  try{detail.value=await rankingApi.activityDetail(props.id,activityId);}
  catch(cause){message.error(errorMessage(cause));detailOpen.value=false;}
  finally{detailLoading.value=false;}
}
async function relationAction(action:()=>Promise<{message:string}>){
  if(acting.value)return;acting.value=true;
  try{const result=await action();message.success(result.message);window.dispatchEvent(new Event('club-notifications-changed'));await load();}
  catch(cause){message.error(errorMessage(cause));}
  finally{acting.value=false;}
}
function removeFriend(){
  Modal.confirm({title:'删除跑友',content:'确定删除这位跑友吗？删除后可重新申请添加。',okText:'删除',okType:'danger',cancelText:'取消',
    onOk:()=>relationAction(()=>friendApi.remove(props.id))});
}
onMounted(load);onActivated(load);
</script>
<template>
 <div class="friend-home">
  <Button class="back-btn" @click="router.push({path:backTarget.path,query:backTarget.query})">{{backTarget.label}}</Button>
  <Spin :spinning="loading">
   <Empty v-if="error&&!home" :description="error"><Button type="primary" @click="load">重试</Button></Empty>
   <template v-if="home">
    <section class="home-hero">
     <img :src="home.avatar||defaultAvatar" alt="" referrerpolicy="no-referrer"/>
     <div class="home-identity">
      <strong>{{home.nickname}}</strong>
      <span class="code-chip">{{home.runnerCode}}
       <button type="button" class="copy-btn" title="复制编码" aria-label="复制跑友编码" @click="copyCode">
        <svg viewBox="0 0 24 24"><rect x="9" y="9" width="12" height="12" rx="2"/><path d="M5 15H4a2 2 0 0 1-2-2V4a2 2 0 0 1 2-2h9a2 2 0 0 1 2 2v1"/></svg>
       </button></span>
      <p>{{home.city||''}}{{home.city&&home.signature?' | ':''}}{{home.signature||'保持热爱，跑好每一步。'}}</p>
     </div>
     <div class="home-actions">
      <Button v-if="home.relation==='NONE'" type="primary" :loading="acting" @click="relationAction(()=>friendApi.request(id))">添加跑友</Button>
      <Button v-else-if="home.relation==='PENDING_OUT'" :loading="acting" @click="relationAction(()=>friendApi.cancel(id))">撤回申请</Button>
      <Button v-else-if="home.relation==='FRIEND'" danger :loading="acting" @click="removeFriend">删除跑友</Button>
     </div>
    </section>

    <template v-if="home.shared">
     <section class="stat-grid">
      <div><span>近30天跑量</span><strong>{{km(home.last30DistanceM)}}<small> 公里</small></strong></div>
      <div><span>共享范围跑量</span><strong>{{km(home.totalDistanceM)}}<small> 公里</small></strong></div>
      <div><span>共享跑步次数</span><strong>{{home.runCount}}<small> 次</small></strong></div>
      <div><span>所属跑团</span><strong>{{home.clubCount}}<small> 个</small></strong></div>
     </section>
     <section class="panel record-panel">
      <div class="record-head">
       <h3>运动记录</h3>
       <span>共享范围：{{historyLabel}} · 共 {{home.recentTotal}} 条{{home.detailShared?' · 点击记录查看详情':' · 对方未开放详情'}}</span>
      </div>
      <ul v-if="home.recent.length" class="record-list">
       <li v-for="item in home.recent" :key="item.activityId" :class="{clickable:home.detailShared}"
        @click="openDetail(item.activityId)">
        <div class="record-main">
         <strong>{{item.name||sportLabels[item.sportType]||'跑步'}}</strong>
         <span>{{dateText(item.startTime)}} · {{sportLabels[item.sportType]||item.sportType}}</span>
        </div>
        <div class="record-stat"><span>距离</span><strong>{{km(item.distanceM)}} km</strong></div>
        <div class="record-stat"><span>用时</span><strong>{{duration(item.durationS)}}</strong></div>
        <div class="record-stat"><span>配速</span><strong>{{pace(item.distanceM,item.durationS)}}/km</strong></div>
        <div class="record-stat"><span>平均心率</span><strong>{{item.averageHeartRate??'—'}}<small v-if="item.averageHeartRate"> bpm</small></strong></div>
        <div class="record-stat"><span>步频</span><strong>{{item.averageCadence??'—'}}<small v-if="item.averageCadence"> spm</small></strong></div>
        <span v-if="home.detailShared" class="record-arrow">›</span>
       </li>
      </ul>
      <Empty v-else description="该共享范围内暂无跑步记录"/>
      <div v-if="home.recentTotal>pageSize" class="pager">
       <Pagination :current="page" :page-size="pageSize" :total="home.recentTotal"
        :page-size-options="['10','20','50']" show-size-changer @change="pageChange"/>
      </div>
     </section>
    </template>
    <section v-else class="panel record-panel">
     <Empty description="对方未共享基础运动记录，只能查看公开资料"/>
    </section>
   </template>
  </Spin>

  <Modal v-model:open="detailOpen" :footer="null" :width="560" title="运动详情">
   <Spin :spinning="detailLoading">
    <template v-if="detail">
     <h4 class="detail-title">{{detail.activityName||'跑步'}}</h4>
     <p class="detail-date">{{dateText(detail.startTime)}} · {{sportLabels[detail.sportType]||detail.sportType}}</p>
     <div class="detail-grid">
      <div><span>距离</span><strong>{{km(detail.distanceM)}} km</strong></div>
      <div><span>总用时</span><strong>{{duration(detail.durationS)}}</strong></div>
      <div><span>移动用时</span><strong>{{duration(detail.movingDurationS)}}</strong></div>
      <div><span>平均配速</span><strong>{{pace(detail.distanceM,detail.durationS)}}/km</strong></div>
      <div><span>平均心率</span><strong>{{detail.averageHeartRate??'—'}}<small v-if="detail.averageHeartRate"> bpm</small></strong></div>
      <div><span>最大心率</span><strong>{{detail.maxHeartRate??'—'}}<small v-if="detail.maxHeartRate"> bpm</small></strong></div>
      <div><span>平均步频</span><strong>{{detail.averageCadence??'—'}}<small v-if="detail.averageCadence"> spm</small></strong></div>
      <div><span>累计爬升</span><strong>{{detail.totalAscent??'—'}}<small v-if="detail.totalAscent!=null"> m</small></strong></div>
      <div><span>卡路里</span><strong>{{detail.calories??'—'}}<small v-if="detail.calories!=null"> kcal</small></strong></div>
      <div><span>VO₂max</span><strong>{{detail.vo2max??'—'}}</strong></div>
     </div>
     <p class="detail-note">{{detail.gpsShared?'对方已共享 GPS 路线':'对方未共享 GPS 路线'}}</p>
    </template>
   </Spin>
  </Modal>
 </div>
</template>
<style scoped>
.friend-home{--eco:#269B65;--eco-deep:#197A4E;--eco-soft:#E9F5ED}
.back-btn{margin-bottom:14px}
.home-hero{display:flex;align-items:center;gap:20px;flex-wrap:wrap;padding:24px 28px;border-radius:14px;margin-bottom:16px;
 background:linear-gradient(100deg,#E9F5ED 0%,#F2F9F4 55%,#FFFFFF 100%);border:1px solid #D8EBDD;color:#26352D}
.home-hero>img{width:84px;height:84px;border-radius:50%;object-fit:cover;background:#fff;border:2px solid #fff;box-shadow:0 4px 14px #197a4e26}
.home-identity{display:flex;flex-direction:column;gap:5px;flex:1;min-width:220px}
.home-identity strong{font-size:23px}
.home-identity p{margin:0;color:#84938A;font-size:13px}
.code-chip{display:inline-flex;align-items:center;gap:2px;width:fit-content;padding:1px 4px 1px 9px;border-radius:999px;background:#fff;color:var(--eco-deep);font-size:12px;font-family:Consolas,monospace}
.copy-btn{display:grid;place-items:center;width:24px;height:24px;padding:0;border:0;border-radius:50%;background:transparent;color:#84938A;cursor:pointer}
.copy-btn svg{width:13px;height:13px}
.stat-grid{display:grid;grid-template-columns:repeat(4,1fr);gap:14px;margin-bottom:16px}
.stat-grid>div{display:flex;flex-direction:column;gap:4px;padding:18px 20px;border-radius:14px;background:var(--card,#fff);border:1px solid var(--border)}
.stat-grid span{font-size:13px;color:var(--muted)}
.stat-grid strong{font-size:25px;font-variant-numeric:tabular-nums}
.stat-grid small{font-size:13px;font-weight:400;color:var(--muted)}
.record-panel{padding:20px 26px;border-radius:14px}
.record-head{display:flex;align-items:baseline;justify-content:space-between;gap:14px;flex-wrap:wrap;margin-bottom:6px}
.record-head h3{margin:0;font-size:16px}
.record-head span{font-size:12px;color:var(--muted)}
.record-list{list-style:none;margin:0;padding:0}
.record-list li{display:flex;align-items:center;gap:18px;padding:14px 6px;border-bottom:1px solid var(--border);flex-wrap:wrap;border-radius:8px}
.record-list li:last-child{border-bottom:0}
.record-list li.clickable{cursor:pointer}
.record-list li.clickable:hover{background:var(--eco-soft)}
.record-main{flex:1;min-width:200px;display:flex;flex-direction:column;gap:2px}
.record-main strong{font-size:15px}
.record-main span{font-size:12px;color:var(--muted)}
.record-stat{display:flex;flex-direction:column;gap:2px;min-width:86px}
.record-stat span{font-size:11px;color:var(--muted)}
.record-stat strong{font-size:15px;font-variant-numeric:tabular-nums}
.record-stat small{font-weight:400;color:var(--muted)}
.record-arrow{font-size:20px;color:var(--muted)}
.pager{display:flex;justify-content:flex-end;padding-top:16px}
.detail-title{margin:0 0 4px;font-size:18px}
.detail-date{margin:0 0 16px;color:var(--muted);font-size:13px}
.detail-grid{display:grid;grid-template-columns:repeat(3,1fr);gap:12px}
.detail-grid>div{display:flex;flex-direction:column;gap:3px;padding:12px;border-radius:10px;background:var(--eco-soft)}
.detail-grid span{font-size:12px;color:var(--muted)}
.detail-grid strong{font-size:16px}
.detail-note{margin:14px 0 0;color:var(--muted);font-size:12px}
:global([data-theme='dark'] .friend-home){--eco-soft:#17301F}
:global([data-theme='dark'] .friend-home .home-hero){background:linear-gradient(100deg,#12291A 0%,#16281C 55%,#141414 100%);border-color:#245C3A;color:#E6F2E9}
:global([data-theme='dark'] .friend-home .code-chip){background:#17301F;color:#65B985}
@media(max-width:900px){.stat-grid{grid-template-columns:repeat(2,1fr)}.detail-grid{grid-template-columns:repeat(2,1fr)}}
</style>
