<script setup lang="ts">
import {computed,onActivated,onMounted,ref} from 'vue';
import {useRouter} from 'vue-router';
import {Button,Empty,Spin} from 'ant-design-vue';
import {rankingApi,type RunnerActivityDetail} from '../../api/ranking';
import {errorMessage} from '../../api/client';
import defaultAvatar from '../../assets/images/logo-mark.webp';

const props=defineProps<{id:string;activityId:string}>();
const router=useRouter();
const detail=ref<RunnerActivityDetail>();const loading=ref(false);const error=ref('');
const sportLabels:Record<string,string>={OUTDOOR_RUN:'户外跑',INDOOR_RUN:'室内跑',TRAIL_RUN:'越野跑'};
function km(m:number|null|undefined){return m==null?'—':(m/1000).toFixed(2);}
function pace(d:number|null,t:number|null){
  if(!d||!t)return '—';const v=t/(d/1000);
  return Math.floor(v/60)+"'"+String(Math.round(v%60)).padStart(2,'0')+'"';
}
function duration(s:number|null){
  if(s==null)return '—';const h=Math.floor(s/3600),m=Math.floor(s%3600/60);
  return (h?h+':':'')+String(m).padStart(2,'0')+':'+String(s%60).padStart(2,'0');
}
function dateText(v:string){return new Date(v).toLocaleString('zh-CN',{year:'numeric',month:'numeric',day:'numeric',hour:'2-digit',minute:'2-digit'});}
// GPS 轨迹等比投影为 SVG 折线（仅对方共享 GPS 时后端才返回坐标）
const routePaths=computed(()=>{
  const segments=(detail.value?.routeSegments??[]).filter(s=>s.length>1);
  const points=segments.flat();if(points.length<2)return [];
  const lats=points.map(p=>p.latitude),lngs=points.map(p=>p.longitude);
  const minLat=Math.min(...lats),maxLat=Math.max(...lats),minLng=Math.min(...lngs),maxLng=Math.max(...lngs);
  const w=640,h=320,pad=24;
  const sx=(w-pad*2)/Math.max(maxLng-minLng,1e-9),sy=(h-pad*2)/Math.max(maxLat-minLat,1e-9);
  const scale=Math.min(sx,sy);
  const ox=(w-(maxLng-minLng)*scale)/2,oy=(h-(maxLat-minLat)*scale)/2;
  return segments.map(seg=>seg.map(p=>((p.longitude-minLng)*scale+ox).toFixed(1)+','+(h-((p.latitude-minLat)*scale+oy)).toFixed(1)).join(' '));
});
async function load(){
  loading.value=true;error.value='';
  try{detail.value=await rankingApi.activityDetail(props.id,props.activityId);}
  catch(cause){error.value=errorMessage(cause);}
  finally{loading.value=false;}
}
onMounted(load);onActivated(load);
</script>
<template>
 <div class="shared-detail">
  <Spin :spinning="loading">
   <Empty v-if="error&&!detail" :description="error">
    <Button type="primary" @click="router.push('/profile/friend/'+id)">回跑友主页</Button>
   </Empty>
   <template v-if="detail">
    <section class="detail-hero">
     <img :src="detail.avatar||defaultAvatar" alt="" referrerpolicy="no-referrer"/>
     <div>
      <strong>{{detail.activityName||sportLabels[detail.sportType]||'跑步'}}</strong>
      <span>{{detail.nickname}} · {{dateText(detail.startTime)}} · {{sportLabels[detail.sportType]||detail.sportType}}</span>
     </div>
     <div class="hero-distance"><strong>{{km(detail.distanceM)}}</strong><span>公里</span></div>
    </section>
    <section class="metric-grid">
     <div><span>总用时</span><strong>{{duration(detail.durationS)}}</strong></div>
     <div><span>移动用时</span><strong>{{duration(detail.movingDurationS)}}</strong></div>
     <div><span>平均配速</span><strong>{{pace(detail.distanceM,detail.durationS)}}<small>/km</small></strong></div>
     <div><span>平均心率</span><strong>{{detail.averageHeartRate??'—'}}<small v-if="detail.averageHeartRate"> bpm</small></strong></div>
     <div><span>最大心率</span><strong>{{detail.maxHeartRate??'—'}}<small v-if="detail.maxHeartRate"> bpm</small></strong></div>
     <div><span>平均步频</span><strong>{{detail.averageCadence??'—'}}<small v-if="detail.averageCadence"> spm</small></strong></div>
     <div><span>累计爬升</span><strong>{{detail.totalAscent==null?'—':Math.round(detail.totalAscent)}}<small v-if="detail.totalAscent!=null"> m</small></strong></div>
     <div><span>卡路里</span><strong>{{detail.calories==null?'—':Math.round(detail.calories)}}<small v-if="detail.calories!=null"> kcal</small></strong></div>
     <div><span>VO₂max</span><strong>{{detail.vo2max??'—'}}</strong></div>
    </section>
    <section class="panel route-panel">
     <h3>GPS 轨迹</h3>
     <svg v-if="routePaths.length" viewBox="0 0 640 320" class="route-svg" role="img" aria-label="GPS 轨迹">
      <polyline v-for="(points,i) in routePaths" :key="i" :points="points" fill="none" stroke="#269B65" stroke-width="3" stroke-linejoin="round" stroke-linecap="round"/>
     </svg>
     <Empty v-else :description="detail.gpsShared?'暂无轨迹数据':'对方未共享 GPS 路线'"/>
    </section>
   </template>
  </Spin>
 </div>
</template>
<style scoped>
.shared-detail{--eco:#269B65;--eco-deep:#197A4E;--eco-soft:#E9F5ED}
.detail-hero{display:flex;align-items:center;gap:18px;flex-wrap:wrap;padding:22px 26px;border-radius:14px;margin-bottom:16px;
 background:linear-gradient(100deg,#E9F5ED 0%,#F2F9F4 55%,#FFFFFF 100%);border:1px solid #D8EBDD;color:#26352D}
.detail-hero>img{width:64px;height:64px;border-radius:50%;object-fit:cover;background:#fff}
.detail-hero>div{display:flex;flex-direction:column;gap:4px;flex:1;min-width:200px}
.detail-hero strong{font-size:21px}
.detail-hero span{color:#84938A;font-size:13px}
.hero-distance{align-items:flex-end!important;flex:0!important}
.hero-distance strong{font-size:34px;color:var(--eco-deep);font-variant-numeric:tabular-nums}
.metric-grid{display:grid;grid-template-columns:repeat(3,1fr);gap:14px;margin-bottom:16px}
.metric-grid>div{display:flex;flex-direction:column;gap:4px;padding:16px 20px;border-radius:14px;background:var(--card,#fff);border:1px solid var(--border)}
.metric-grid span{font-size:13px;color:var(--muted)}
.metric-grid strong{font-size:22px;font-variant-numeric:tabular-nums}
.metric-grid small{font-size:12px;font-weight:400;color:var(--muted)}
.route-panel{padding:20px 26px;border-radius:14px}
.route-panel h3{margin:0 0 12px;font-size:16px}
.route-svg{width:100%;height:auto;background:var(--eco-soft);border-radius:10px}
:global([data-theme='dark'] .shared-detail){--eco-soft:#17301F}
:global([data-theme='dark'] .shared-detail .detail-hero){background:linear-gradient(100deg,#12291A 0%,#16281C 55%,#141414 100%);border-color:#245C3A;color:#E6F2E9}
@media(max-width:900px){.metric-grid{grid-template-columns:repeat(2,1fr)}}
</style>
