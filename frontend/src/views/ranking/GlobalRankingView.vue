<script setup lang="ts">
import {computed,onActivated,onBeforeUnmount,onDeactivated,onMounted,ref} from 'vue';
import {Empty,Modal,Spin} from 'ant-design-vue';
import {rankingApi,type GlobalBoard,type GlobalRankRow} from '../../api/ranking';
import {errorMessage} from '../../api/client';
import {toastOnError} from '../../error-toast';
import banner from '../../assets/images/ranking-banner';

const board=ref('MONTH');
const data=ref<GlobalBoard>();const loading=ref(false);const helpOpen=ref(false);
const error=ref('');toastOnError(error);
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
   <header class="hero" :style="{backgroundImage:`url(${banner})`}">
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
     <div v-for="{row,place} in podium" :key="row.nickname+place" class="podium-card" :class="'place-'+place">
      <span class="crown">{{place===1?'👑':place}}</span>
      <img v-if="row.avatar" :src="row.avatar" alt=""/>
      <i v-else>{{row.nickname.slice(0,1)}}</i>
      <div class="podium-text">
       <strong>{{row.nickname}}{{row.self?'（我）':''}}</strong>
       <span class="podium-value">{{headline(row)}}</span>
       <small>{{valueLabel}}</small>
      </div>
     </div>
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
       <span class="person">
        <img v-if="row.avatar" :src="row.avatar" alt=""/><i v-else>{{row.nickname.slice(0,1)}}</i>
        <strong>{{row.nickname}}{{row.self?'（我）':''}}</strong>
       </span>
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
.ranking-page{display:flex;flex-direction:column;gap:14px}
.hero{position:relative;border-radius:14px;border:1px solid var(--border);background-size:cover;background-position:center right;background-color:#eef6ff;padding:20px 24px 18px;overflow:hidden}
.hero-text h1{margin:0;font-size:26px;line-height:1.25;color:#123a6d}
.hero-text p{margin:4px 0 0;color:#4a6a8a;font-size:14px}
.hero-meta{position:absolute;top:20px;right:24px;display:flex;align-items:center;gap:16px;color:#4a6a8a;font-size:13px}
.help-button{border:1px solid #b9d4f2;background:rgba(255,255,255,.85);color:#1d6fd1;border-radius:999px;padding:4px 14px;cursor:pointer;font-size:13px}
.help-button:hover{background:#fff}
.podium{display:flex;align-items:flex-end;justify-content:center;gap:14px;margin:18px auto 0;max-width:980px;width:100%}
.podium-card{position:relative;flex:1;display:flex;align-items:center;gap:14px;padding:14px 18px;border-radius:12px;border:1px solid var(--border);background:rgba(255,255,255,.92)}
.podium-card.place-1{flex:1.25;padding:20px 22px;background:linear-gradient(160deg,#fff6da,#fff);border-color:#f0cd6e;box-shadow:0 6px 18px rgba(232,169,28,.18)}
.podium-card.place-2{background:linear-gradient(160deg,#eef2f8,#fff);border-color:#c3cede}
.podium-card.place-3{background:linear-gradient(160deg,#fbe9d7,#fff);border-color:#e2b98c}
.crown{position:absolute;top:-14px;left:14px;font-size:20px;line-height:1}
.place-2 .crown,.place-3 .crown{display:grid;place-items:center;width:24px;height:24px;border-radius:50%;color:#fff;font-size:13px;font-weight:800;background:#93a5bd}
.place-3 .crown{background:#c98a4b}
.podium-card img,.podium-card i{width:52px;height:52px;border-radius:50%;object-fit:cover;flex-shrink:0}
.podium-card i{display:grid;place-items:center;font-style:normal;font-weight:700;font-size:20px;color:#fff;background:linear-gradient(135deg,#2563eb,#38bdf8)}
.place-1 img,.place-1 i{width:64px;height:64px;font-size:24px}
.podium-text{display:flex;flex-direction:column;gap:1px;min-width:0}
.podium-text strong{font-size:16px;white-space:nowrap;overflow:hidden;text-overflow:ellipsis}
.podium-value{font-size:22px;font-weight:800;color:#1d6fd1;line-height:1.2;font-variant-numeric:tabular-nums}
.place-1 .podium-value{font-size:27px}
.podium-text small{color:var(--muted);font-size:12px}
.board-panel{padding:16px 20px;border-radius:12px}
.switch-row{display:flex;gap:36px;flex-wrap:wrap;margin-bottom:14px}
.switch-group{display:flex;flex-direction:column;gap:8px}
.switch-title{font-size:14px;font-weight:700;color:var(--text)}
.pills{display:flex;gap:8px;flex-wrap:wrap}
.pills button{border:1px solid var(--border);background:var(--surface);color:var(--muted);border-radius:999px;padding:5px 16px;cursor:pointer;font-size:13px;transition:all .15s}
.pills button:hover{color:#1d6fd1;border-color:#b9d4f2}
.pills button.active{background:#1d6fd1;border-color:#1d6fd1;color:#fff;font-weight:600}
.rank-table{border:1px solid var(--border);border-radius:12px;overflow:hidden;background:var(--surface)}
.row{display:grid;grid-template-columns:64px minmax(170px,1.2fr) minmax(120px,.8fr) minmax(120px,.8fr) minmax(100px,.7fr) minmax(110px,.7fr) minmax(130px,.85fr) minmax(100px,.7fr);column-gap:20px;align-items:center;height:44px;box-sizing:border-box;padding:0 20px;border-top:1px solid color-mix(in srgb,var(--border) 72%,transparent);font-size:14px}
.row>span:nth-child(n+4){text-align:right;font-variant-numeric:tabular-nums;white-space:nowrap}
.row:first-child{border-top:0}
.row.head{background:var(--blue-soft);color:var(--muted);font-size:12px;font-weight:600;height:36px}
.row:not(.head):hover{background:var(--blue-soft)}
.row.top-1{background:#fff8e1}.row.top-2{background:#f4f7fb}.row.top-3{background:#fdf1e3}
.row.self{box-shadow:inset 3px 0 0 #1d6fd1}
.rank{font-size:16px;font-weight:700;text-align:center}
.person{display:flex;align-items:center;gap:10px;min-width:0}
.person img,.person i{width:30px;height:30px;border-radius:50%;object-fit:cover;flex-shrink:0}
.person i{display:grid;place-items:center;font-style:normal;font-weight:700;font-size:14px;color:#fff;background:linear-gradient(135deg,#2563eb,#38bdf8)}
.person strong{white-space:nowrap;overflow:hidden;text-overflow:ellipsis}
.code{color:var(--muted);font-size:13px}
.value{font-weight:800;color:#1d6fd1;font-size:15px}
.change.up{color:#16a34a}.change.down{color:#dc2626}
.my-rank{display:flex;align-items:center;gap:26px;flex-wrap:wrap;margin-top:14px;padding:14px 20px;border-radius:12px;background:var(--blue-soft);font-size:14px}
.my-rank b{color:#1d6fd1;font-size:16px}
.my-rank .muted{color:var(--muted)}
.help-list{margin:0;padding-left:18px;line-height:1.9;font-size:14px}
@media(max-width:1200px){.hero-meta{position:static;margin-top:10px}.podium{flex-wrap:wrap}}
@media(max-width:900px){.row{grid-template-columns:48px 1.6fr 1fr 1fr}.row>span:nth-child(3),.row>span:nth-child(6),.row>span:nth-child(7),.row>span:nth-child(8){display:none}.podium-card{flex:1 1 100%}}
</style>
