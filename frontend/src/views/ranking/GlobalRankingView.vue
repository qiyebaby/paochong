<script setup lang="ts">
import {computed,onActivated,onBeforeUnmount,onDeactivated,onMounted,ref} from 'vue';
import {Empty,Modal,Spin} from 'ant-design-vue';
import {rankingApi,type GlobalBoard,type GlobalRankRow,type RunnerActivityDetail,type RunnerProfile,type RunnerProfileActivity} from '../../api/ranking';
import {errorMessage} from '../../api/client';
import {toastOnError} from '../../error-toast';
import banner from '../../assets/images/ranking-banner';

const board=ref('MONTH');
const data=ref<GlobalBoard>();const loading=ref(false);const helpOpen=ref(false);
const error=ref('');toastOnError(error);
const profile=ref<RunnerProfile>();const profileOpen=ref(false);const profileLoading=ref(false);
const detail=ref<RunnerActivityDetail>();const detailOpen=ref(false);const detailLoading=ref(false);
const sportLabels:Record<string,string>={OUTDOOR_RUN:'户外跑',INDOOR_RUN:'室内跑',TRAIL_RUN:'越野跑'};
let active=false;let request=0;
const distanceBoards=[
 {value:'WEEK',label:'本周跑量榜'},{value:'MONTH',label:'本月跑量榜'},
 {value:'YEAR',label:'年度跑量榜'},{value:'TOTAL',label:'累计跑量榜'}];
const bestBoards=[
 {value:'BEST5K',label:'5KM 最佳成绩'},{value:'BEST10K',label:'10KM 最佳成绩'},
 {value:'BEST_HALF',label:'半马最佳成绩'},{value:'BEST_FULL',label:'全马最佳成绩'}];
const isBest=computed(()=>board.value.startsWith('BEST'));
const boardLabel=computed(()=>[...distanceBoards,...bestBoards].find(b=>b.value===board.value)?.label??'');
const valueLabel=computed(()=>isBest.value?'最佳成绩':
 board.value==='WEEK'?'本周跑量':board.value==='YEAR'?'年度跑量':board.value==='TOTAL'?'累计跑量':'本月跑量');
// 荣誉区视觉顺序：左第二、中间第一、右第三
const podium=computed(()=>{
 const top=data.value?.rows.slice(0,3)??[];
 return [top[1],top[0],top[2]].filter(Boolean).map(row=>({row:row as GlobalRankRow,place:(row as GlobalRankRow).rank}));
});
const updatedText=computed(()=>{
 if(!data.value)return '';
 const d=new Date(data.value.updatedAt);
 const p=(n:number)=>String(n).padStart(2,'0');
 return `${d.getFullYear()}-${p(d.getMonth()+1)}-${p(d.getDate())} ${p(d.getHours())}:${p(d.getMinutes())}`;
});
function km(m:number|null){return m==null?'—':(m/1000).toFixed(1)+' km';}
function pace(s:number|null){if(s==null)return '—';const p=Math.round(s);return Math.floor(p/60)+"'"+String(p%60).padStart(2,'0')+'"';}
function bestTime(s:number|null){
 if(s==null)return '—';
 const h=Math.floor(s/3600),m=Math.floor(s%3600/60),sec=s%60;
 const p=(n:number)=>String(n).padStart(2,'0');
 return h?`${h}:${p(m)}:${p(sec)}`:`${m}:${p(sec)}`;
}
function headline(row:GlobalRankRow){return isBest.value?bestTime(row.bestSeconds):km(row.totalDistanceM);}
function changeText(row:GlobalRankRow){
 if(row.rankChange==null)return '—';
 if(row.rankChange>0)return '▲ +'+row.rankChange;
 if(row.rankChange<0)return '▼ '+row.rankChange;
 return '—';
}
function duration(s:number|null){if(s==null)return '—';const h=Math.floor(s/3600),m=Math.floor(s%3600/60),sec=s%60;return (h?h+':':'')+String(m).padStart(2,'0')+':'+String(sec).padStart(2,'0');}
function activityPace(item:{distanceM:number|null;durationS:number|null}){if(!item.distanceM||!item.durationS)return '—';return pace(item.durationS/(item.distanceM/1000))+'/km';}
function when(value:string){return new Date(value).toLocaleString('zh-CN',{year:'numeric',month:'numeric',day:'numeric',hour:'2-digit',minute:'2-digit'});}
async function openProfile(userId:string){
 profileOpen.value=true;profileLoading.value=true;profile.value=undefined;
 try{profile.value=await rankingApi.profile(userId);}
 catch(cause){error.value=errorMessage(cause);profileOpen.value=false;}
 finally{profileLoading.value=false;}
}
async function openDetail(item:RunnerProfileActivity){
 if(!profile.value||!item.detailAvailable)return;
 detailOpen.value=true;detailLoading.value=true;detail.value=undefined;
 try{detail.value=await rankingApi.activityDetail(profile.value.userId,item.activityId);}
 catch(cause){error.value=errorMessage(cause);detailOpen.value=false;}
 finally{detailLoading.value=false;}
}
const routeSegments=computed(()=>{const segments=(detail.value?.routeSegments??[]).filter(seg=>seg.length>1);const all=segments.flat();if(all.length<2)return [];
 const lats=all.map(pt=>pt.latitude),lngs=all.map(pt=>pt.longitude);
 const minLat=Math.min(...lats),maxLat=Math.max(...lats),minLng=Math.min(...lngs),maxLng=Math.max(...lngs);
 const spanLat=Math.max(maxLat-minLat,1e-6),spanLng=Math.max(maxLng-minLng,1e-6);
 const scale=Math.min(560/spanLng,200/spanLat);
 const offsetX=(600-spanLng*scale)/2,offsetY=(240-spanLat*scale)/2;
 return segments.map(seg=>seg.map(pt=>((pt.longitude-minLng)*scale+offsetX).toFixed(1)+','+(240-((pt.latitude-minLat)*scale+offsetY)).toFixed(1)).join(' '));});
async function load(){
 const id=++request;loading.value=true;
 try{const result=await rankingApi.board(board.value);if(id!==request)return;data.value=result;error.value='';}
 catch(cause){if(id===request)error.value=errorMessage(cause);}
 finally{if(id===request)loading.value=false;}
}
function switchBoard(value:string){if(board.value===value)return;board.value=value;void load();}
function start(){if(active)return;active=true;void load();}
function stop(){active=false;++request;}
onMounted(start);onActivated(start);onDeactivated(stop);onBeforeUnmount(stop);
</script>
<template>
 <Spin :spinning="loading">
  <div class="ranking-page">
   <header class="hero" :style="{'--banner':`url(${banner})`}">
    <div class="hero-text">
     <h1>🏆 全站跑步排行榜</h1>
     <p>记录每一步进步，见证全站跑者的实力。</p>
    </div>
    <div class="hero-meta">
     <span v-if="data">⟳ 更新于 {{updatedText}}</span>
     <span v-if="data">参与人数 {{data.participantCount}} 人</span>
     <button type="button" class="help-button" @click="helpOpen=true">ⓘ 榜单说明</button>
    </div>
    <div v-if="podium.length" class="podium">
     <button v-for="{row,place} in podium" :key="row.userId" type="button" class="podium-card" :class="'place-'+place" @click="openProfile(row.userId)">
      <span class="crown">{{place===1?'👑':place}}</span>
      <img v-if="row.avatar" :src="row.avatar" alt=""/>
      <i v-else>{{row.nickname.slice(0,1)}}</i>
      <div class="podium-text">
       <strong>{{row.nickname}}{{row.self?'（我）':''}}</strong>
       <span class="podium-value">{{headline(row)}}</span>
       <small>{{valueLabel}}</small>
      </div>
     </button>
    </div>
   </header>

   <section class="panel board-panel">
    <div class="switch-row">
     <div class="switch-group">
      <span class="switch-title">跑量排行榜</span>
      <div class="pills">
       <button v-for="b in distanceBoards" :key="b.value" type="button"
        :class="{active:board===b.value}" @click="switchBoard(b.value)">{{b.label}}</button>
      </div>
     </div>
     <div class="switch-group">
      <span class="switch-title">成绩排行榜</span>
      <div class="pills">
       <button v-for="b in bestBoards" :key="b.value" type="button"
        :class="{active:board===b.value}" @click="switchBoard(b.value)">{{b.label}}</button>
      </div>
     </div>
    </div>

    <template v-if="data&&data.rows.length">
     <div class="rank-table">
      <div class="row head">
       <span>排名</span><span>跑者</span><span>跑友编码</span>
       <span>{{valueLabel}}</span><span>跑步次数</span><span>平均配速</span>
       <span>最长单次距离</span><span>排名变化</span>
      </div>
      <div v-for="row in data.rows" :key="row.rank+'-'+row.nickname" class="row"
       :class="{self:row.self,['top-'+row.rank]:row.rank<=3}">
       <span class="rank">{{row.rank<=3?['🥇','🥈','🥉'][row.rank-1]:row.rank}}</span>
       <button type="button" class="person person-link" @click="openProfile(row.userId)">
        <img v-if="row.avatar" :src="row.avatar" alt=""/><i v-else>{{row.nickname.slice(0,1)}}</i>
        <strong>{{row.nickname}}{{row.self?'（我）':''}}</strong>
       </button>
       <span class="code">{{row.runnerCode||'—'}}</span>
       <span class="value">{{headline(row)}}</span>
       <span>{{row.runCount}} 次</span>
       <span>{{pace(row.averagePaceSeconds)}}</span>
       <span>{{km(row.longestDistanceM)}}</span>
       <span class="change" :class="{up:(row.rankChange??0)>0,down:(row.rankChange??0)<0}">{{changeText(row)}}</span>
      </div>
     </div>
    </template>
    <Empty v-else-if="!loading" :description="'暂无'+boardLabel+'数据，跑起来就能上榜'"/>

    <footer v-if="data" class="my-rank">
     <strong>我的排名</strong>
     <span class="person">
      <img v-if="data.mine.avatar" :src="data.mine.avatar" alt=""/><i v-else>{{data.mine.nickname.slice(0,1)}}</i>
      <span>{{data.mine.nickname}}</span>
     </span>
     <template v-if="data.mine.rank!=null">
      <span>全站第 <b>{{data.mine.rank}}</b> 名</span>
      <span>{{valueLabel}} <b>{{isBest?bestTime(data.mine.bestSeconds):km(data.mine.totalDistanceM)}}</b></span>
      <span v-if="data.mine.gapDistanceM!=null">距前一名还差 <b>{{km(data.mine.gapDistanceM)}}</b></span>
      <span v-else-if="data.mine.gapSeconds!=null">距前一名还差 <b>{{bestTime(data.mine.gapSeconds)}}</b></span>
      <span v-else>已经是全站第一 🎉</span>
     </template>
     <span v-else class="muted">本周期暂无上榜记录，跑一次就能看到自己的排名</span>
    </footer>
   </section>
  </div>
 </Spin>
 <Modal v-model:open="profileOpen" :title="profile?profile.nickname+' 的公开资料':'跑友资料'" :footer="null" width="680px">
  <Spin :spinning="profileLoading">
   <template v-if="profile">
    <div class="profile-head">
     <img v-if="profile.avatar" :src="profile.avatar" alt=""/><i v-else>{{profile.nickname.slice(0,1)}}</i>
     <div>
      <strong>{{profile.nickname}}{{profile.self?'（我）':''}}</strong>
      <span class="profile-code">{{profile.runnerCode||'暂无跑友编码'}}</span>
      <p v-if="profile.signature">{{profile.signature}}</p>
     </div>
    </div>
    <template v-if="profile.shareActivity||profile.self">
     <div class="profile-stats">
      <div><span>近30天跑量</span><strong>{{km(profile.last30DistanceM)}}</strong></div>
      <div><span>累计跑量</span><strong>{{km(profile.totalDistanceM)}}</strong></div>
      <div><span>跑步次数</span><strong>{{profile.runCount??0}} 次</strong></div>
     </div>
     <h3 class="profile-title">最近运动记录</h3>
     <Empty v-if="!profile.activities.length" description="暂无共享的跑步记录"/>
     <ul v-else class="profile-activities">
      <li v-for="item in profile.activities" :key="item.activityId">
       <div class="profile-activity-main">
        <strong>{{item.activityName||sportLabels[item.sportType]||item.sportType}}<span v-if="item.hidden" class="tag">已隐藏</span></strong>
        <span>{{when(item.startTime)}} · {{sportLabels[item.sportType]??item.sportType}}</span>
       </div>
       <div class="profile-activity-stats">
        <strong>{{km(item.distanceM)}}</strong>
        <span>{{duration(item.durationS)}} · {{activityPace(item)}}</span>
        <span v-if="item.averageHeartRate||item.averageCadence">{{item.averageHeartRate?item.averageHeartRate+' bpm':''}}{{item.averageHeartRate&&item.averageCadence?' · ':''}}{{item.averageCadence?item.averageCadence+' spm':''}}</span>
       </div>
       <button v-if="item.detailAvailable" type="button" class="detail-button" @click="openDetail(item)">查看详情</button>
       <span v-else class="muted">未开放详情</span>
      </li>
     </ul>
    </template>
    <p v-else class="profile-private">该跑友未开放运动记录查看，仅展示公开资料。</p>
   </template>
  </Spin>
 </Modal>
 <Modal v-model:open="detailOpen" :title="detail?detail.nickname+' 的运动详情':'运动详情'" :footer="null" width="640px">
  <Spin :spinning="detailLoading">
   <template v-if="detail">
    <p class="detail-meta">{{when(detail.startTime)}} · {{sportLabels[detail.sportType]??detail.sportType}} · {{detail.activityName}}</p>
    <div class="detail-grid">
     <div><span>距离</span><strong>{{km(detail.distanceM)}}</strong></div>
     <div><span>用时</span><strong>{{duration(detail.durationS)}}</strong></div>
     <div><span>平均配速</span><strong>{{activityPace(detail)}}</strong></div>
     <div><span>平均心率</span><strong>{{detail.averageHeartRate?detail.averageHeartRate+' bpm':'未共享'}}</strong></div>
     <div><span>最大心率</span><strong>{{detail.maxHeartRate?detail.maxHeartRate+' bpm':'未共享'}}</strong></div>
     <div><span>平均步频</span><strong>{{detail.averageCadence?detail.averageCadence+' spm':'未共享'}}</strong></div>
     <div><span>累计爬升</span><strong>{{detail.totalAscent!=null?Math.round(detail.totalAscent)+' m':'—'}}</strong></div>
     <div><span>卡路里</span><strong>{{detail.calories!=null?Math.round(detail.calories)+' kcal':'—'}}</strong></div>
     <div><span>VO₂max</span><strong>{{detail.vo2max!=null?detail.vo2max.toFixed(1):'—'}}</strong></div>
    </div>
    <svg v-if="routeSegments.length" class="route-svg" viewBox="0 0 600 240"><polyline v-for="(seg,i) in routeSegments" :key="i" :points="seg"/></svg>
    <p v-else class="detail-meta">{{detail.gpsShared?'暂无 GPS 轨迹数据':'GPS 路线未共享（默认隐藏精确路线）'}}</p>
   </template>
  </Spin>
 </Modal>
 <Modal v-model:open="helpOpen" title="榜单说明" :footer="null">
  <ul class="help-list">
   <li>全站排行榜面向所有用户，只公开昵称、头像与跑友编码，不展示手机号、邮箱等隐私信息。</li>
   <li>只统计有效跑步记录；关闭「基础数据共享」或单次隐藏的记录不计入公开榜。</li>
   <li>跑量榜按自然周（周一）/自然月/自然年/累计统计（北京时间），展示前 20 名。</li>
   <li>成绩榜取距离达到目标的真实记录，按其平均配速折算最佳用时；没有达标记录不上榜。</li>
   <li>排名变化与上一周期对比；累计榜不显示变化。</li>
  </ul>
 </Modal>
</template>
<style scoped>
.ranking-page{display:flex;flex-direction:column;gap:14px;--rank-hero-border:#c7ddf7;--rank-hero-bg:#dbeafe;--rank-hero-shade:linear-gradient(100deg,rgba(147,197,253,.72) 0%,rgba(191,219,254,.48) 34%,rgba(219,234,254,.14) 62%,rgba(255,255,255,0) 82%);--rank-title:#123a6d;--rank-hero-muted:#4a6a8a;--rank-accent:#1d6fd1;--rank-accent-border:#b9d4f2;--rank-help-bg:rgba(255,255,255,.85);--rank-help-hover:#fff;--rank-card:rgba(255,255,255,.92);--rank-gold-bg:linear-gradient(160deg,#fff6da,#fff);--rank-gold-border:#f0cd6e;--rank-silver-bg:linear-gradient(160deg,#eef2f8,#fff);--rank-silver-border:#c3cede;--rank-bronze-bg:linear-gradient(160deg,#fbe9d7,#fff);--rank-bronze-border:#e2b98c;--rank-row-gold:#fff8e1;--rank-row-silver:#f4f7fb;--rank-row-bronze:#fdf1e3;--rank-up:#16a34a;--rank-down:#dc2626}
:global(html[data-theme='dark'] .ranking-page){--rank-hero-border:#1e3a5f;--rank-hero-bg:#0b1c30;--rank-hero-shade:linear-gradient(100deg,rgba(8,25,47,.93) 0%,rgba(10,35,64,.84) 34%,rgba(12,42,74,.64) 62%,rgba(10,30,54,.48) 82%);--rank-title:#e8f1fd;--rank-hero-muted:#9db8d6;--rank-accent:#75a4ff;--rank-accent-border:#2c4a73;--rank-help-bg:rgba(16,32,52,.88);--rank-help-hover:#16304f;--rank-card:rgba(20,28,40,.94);--rank-gold-bg:linear-gradient(160deg,#3a2f14,#1d1a11);--rank-gold-border:#8a6d2f;--rank-silver-bg:linear-gradient(160deg,#252d38,#161a20);--rank-silver-border:#4b5a6e;--rank-bronze-bg:linear-gradient(160deg,#38251a,#1e1712);--rank-bronze-border:#8a5a33;--rank-row-gold:#2e2712;--rank-row-silver:#20262f;--rank-row-bronze:#2e2016;--rank-up:#4ade80;--rank-down:#f87171}
.hero{position:relative;border-radius:14px;border:1px solid var(--rank-hero-border);background-image:var(--rank-hero-shade),var(--banner);background-size:cover;background-position:center right;background-color:var(--rank-hero-bg);padding:20px 24px 18px;overflow:hidden}
.hero-text h1{margin:0;font-size:26px;line-height:1.25;color:var(--rank-title)}
.hero-text p{margin:4px 0 0;color:var(--rank-hero-muted);font-size:14px}
.hero-meta{position:absolute;top:20px;right:24px;display:flex;align-items:center;gap:16px;color:var(--rank-hero-muted);font-size:13px}
.help-button{border:1px solid var(--rank-accent-border);background:var(--rank-help-bg);color:var(--rank-accent);border-radius:999px;padding:4px 14px;cursor:pointer;font-size:13px}
.help-button:hover{background:var(--rank-help-hover)}
.podium{display:flex;align-items:flex-end;justify-content:center;gap:clamp(8px,1vw,14px);margin:16px auto 0;max-width:860px;width:100%}
.podium-card{position:relative;flex:1 1 0;min-width:0;display:flex;flex-direction:column;align-items:center;justify-content:center;gap:5px;padding:14px 14px 12px;border-radius:12px;border:1px solid var(--border);background:var(--rank-card);font:inherit;color:var(--text);cursor:pointer;text-align:center;transition:transform .15s,box-shadow .15s}.podium-card:hover{transform:translateY(-2px);box-shadow:0 8px 22px rgba(29,111,209,.16)}
.podium-card.place-1{flex:1.12 1 0;padding:18px 16px 14px;background:var(--rank-gold-bg);border-color:var(--rank-gold-border);box-shadow:0 6px 18px rgba(232,169,28,.18)}
.podium-card.place-2{background:var(--rank-silver-bg);border-color:var(--rank-silver-border)}
.podium-card.place-3{background:var(--rank-bronze-bg);border-color:var(--rank-bronze-border)}
.crown{position:absolute;top:-12px;left:50%;transform:translateX(-50%);font-size:19px;line-height:1}
.place-2 .crown,.place-3 .crown{display:grid;place-items:center;width:20px;height:20px;border-radius:50%;color:#fff;font-size:11px;font-weight:800;background:#93a5bd}
.place-3 .crown{background:#c98a4b}
.podium-card img,.podium-card i{width:40px;height:40px;border-radius:50%;object-fit:cover;flex-shrink:0}
.podium-card i{display:grid;place-items:center;font-style:normal;font-weight:700;font-size:16px;color:#fff;background:linear-gradient(135deg,#2563eb,#38bdf8)}
.place-1 img,.place-1 i{width:48px;height:48px;font-size:19px}
.podium-text{display:flex;flex-direction:column;align-items:center;gap:1px;min-width:0;width:100%;text-align:center}
.podium-text strong{font-size:clamp(13px,1vw,15px);max-width:100%;white-space:nowrap;overflow:hidden;text-overflow:ellipsis}
.podium-value{font-size:clamp(17px,1.4vw,20px);font-weight:800;color:var(--rank-accent);line-height:1.2;font-variant-numeric:tabular-nums}
.place-1 .podium-value{font-size:clamp(21px,1.7vw,24px)}
.podium-text small{color:var(--muted);font-size:11px}
.board-panel{padding:16px 20px;border-radius:12px}
.switch-row{display:flex;gap:36px;flex-wrap:wrap;margin-bottom:14px}
.switch-group{display:flex;flex-direction:column;gap:8px}
.switch-title{font-size:14px;font-weight:700;color:var(--text)}
.pills{display:flex;gap:8px;flex-wrap:wrap}
.pills button{border:1px solid var(--border);background:var(--surface);color:var(--muted);border-radius:999px;padding:5px 16px;cursor:pointer;font-size:13px;transition:all .15s}
.pills button:hover{color:var(--rank-accent);border-color:var(--rank-accent-border)}
.pills button.active{background:#1d6fd1;border-color:#1d6fd1;color:#fff;font-weight:600}
.rank-table{border:1px solid var(--border);border-radius:12px;overflow:hidden;background:var(--surface)}
.row{display:grid;grid-template-columns:64px minmax(170px,1.2fr) minmax(120px,.8fr) minmax(120px,.8fr) minmax(100px,.7fr) minmax(110px,.7fr) minmax(130px,.85fr) minmax(100px,.7fr);column-gap:20px;align-items:center;height:44px;box-sizing:border-box;padding:0 20px;border-top:1px solid color-mix(in srgb,var(--border) 72%,transparent);font-size:14px}
.row>span:nth-child(n+4){text-align:right;font-variant-numeric:tabular-nums;white-space:nowrap}
.row:first-child{border-top:0}
.row.head{background:var(--blue-soft);color:var(--muted);font-size:12px;font-weight:600;height:36px}
.row:not(.head):hover{background:var(--blue-soft)}
.row.top-1{background:var(--rank-row-gold)}.row.top-2{background:var(--rank-row-silver)}.row.top-3{background:var(--rank-row-bronze)}
.row.self{box-shadow:inset 3px 0 0 var(--rank-accent)}
.rank{font-size:16px;font-weight:700;text-align:center}
.person{display:flex;align-items:center;gap:10px;min-width:0}
.person img,.person i{width:30px;height:30px;border-radius:50%;object-fit:cover;flex-shrink:0}
.person i{display:grid;place-items:center;font-style:normal;font-weight:700;font-size:14px;color:#fff;background:linear-gradient(135deg,#2563eb,#38bdf8)}
.person strong{white-space:nowrap;overflow:hidden;text-overflow:ellipsis}
.code{color:var(--muted);font-size:13px}
.value{font-weight:800;color:var(--rank-accent);font-size:15px}
.change.up{color:var(--rank-up)}.change.down{color:var(--rank-down)}
.my-rank{display:flex;align-items:center;gap:26px;flex-wrap:wrap;margin-top:14px;padding:14px 20px;border-radius:12px;background:var(--blue-soft);font-size:14px}
.my-rank b{color:var(--rank-accent);font-size:16px}
.my-rank .muted{color:var(--muted)}
.help-list{margin:0;padding-left:18px;line-height:1.9;font-size:14px}

.person-link{border:0;background:transparent;padding:0;font:inherit;color:inherit;cursor:pointer;text-align:left}
.person-link:hover strong{color:var(--rank-accent)}
.profile-head{display:flex;align-items:center;gap:16px}
.profile-head img,.profile-head i{width:64px;height:64px;border-radius:50%;object-fit:cover;flex-shrink:0}
.profile-head i{display:grid;place-items:center;font-style:normal;font-weight:700;font-size:24px;color:#fff;background:linear-gradient(135deg,#2563eb,#38bdf8)}
.profile-head strong{display:block;font-size:20px}
.profile-code{display:inline-block;margin-top:4px;padding:1px 10px;border-radius:999px;background:var(--blue-soft);color:var(--blue-text);font-size:12px}
.profile-head p{margin:6px 0 0;color:var(--muted);font-size:13px}
.profile-stats{display:grid;grid-template-columns:repeat(3,minmax(0,1fr));gap:12px;margin:18px 0 6px}
.profile-stats>div{padding:12px 14px;border-radius:10px;background:var(--blue-soft);text-align:center}
.profile-stats span{display:block;font-size:12px;color:var(--muted);margin-bottom:4px}
.profile-stats strong{font-size:18px;color:#1d6fd1}
:global(html[data-theme='dark'] .profile-stats strong){color:#75a4ff}
.profile-title{margin:16px 0 4px;font-size:15px}
.profile-activities{list-style:none;margin:0;padding:0;max-height:360px;overflow:auto}
.profile-activities li{display:flex;align-items:center;gap:14px;padding:12px 2px;border-top:1px solid var(--border)}
.profile-activity-main{flex:1;min-width:0;display:flex;flex-direction:column}
.profile-activity-main strong{font-size:14px;white-space:nowrap;overflow:hidden;text-overflow:ellipsis}
.profile-activity-main span{font-size:12px;color:var(--muted)}
.tag{margin-left:8px;padding:1px 8px;border-radius:999px;background:var(--blue-soft);color:var(--blue-text);font-size:11px;font-weight:500}
.profile-activity-stats{display:flex;flex-direction:column;text-align:right;font-size:12px;color:var(--muted)}
.profile-activity-stats strong{font-size:16px;color:var(--text)}
.detail-button{border:1px solid var(--border);background:var(--surface);border-radius:8px;padding:4px 12px;font-size:12px;cursor:pointer;white-space:nowrap}
.detail-button:hover{color:#1d6fd1;border-color:#b9d4f2}
:global(html[data-theme='dark'] .detail-button:hover){color:#75a4ff;border-color:#2c4a73}
.muted{font-size:12px;color:var(--muted);white-space:nowrap}
.profile-private{margin:18px 0 4px;padding:14px;border-radius:10px;background:var(--blue-soft);color:var(--muted);font-size:14px;text-align:center}
.detail-meta{font-size:12px;color:var(--muted)}
.detail-grid{display:grid;grid-template-columns:repeat(3,minmax(0,1fr));gap:14px;margin:14px 0}
.detail-grid span{display:block;font-size:12px;color:var(--muted);margin-bottom:4px}
.detail-grid strong{font-size:17px}
.route-svg{width:100%!important;height:220px!important;background:var(--blue-soft);border-radius:10px;stroke:none}
.route-svg polyline{fill:none;stroke:#2185f4;stroke-width:2.5;stroke-linejoin:round;stroke-linecap:round}
@media(max-width:1200px){.hero-meta{position:static;margin-top:10px}.podium{flex-wrap:wrap}}
@media(max-width:900px){.row{grid-template-columns:48px 1.6fr 1fr 1fr}.row>span:nth-child(3),.row>span:nth-child(6),.row>span:nth-child(7),.row>span:nth-child(8){display:none}.podium-card{flex:1 1 100%}}
</style>
