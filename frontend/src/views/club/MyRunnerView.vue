<script setup lang="ts">
import {computed,onActivated,onBeforeUnmount,onDeactivated,onMounted,ref} from 'vue';
import {Empty,message,Spin,Switch} from 'ant-design-vue';
import {clubApi,type MyRunner,type RunnerSearchResult,type SharingSettings} from '../../api/club';
import {errorMessage} from '../../api/client';
import {toastOnError} from '../../error-toast';
import defaultAvatar from '../../assets/images/logo-mark.webp';

const me=ref<MyRunner>();const loading=ref(false);const error=ref('');toastOnError(error);
const avatarFailed=ref(false);
const avatar=computed(()=>!avatarFailed.value&&me.value?.avatar?me.value.avatar:defaultAvatar);
const keyword=ref('');const searching=ref(false);const searched=ref(false);const results=ref<RunnerSearchResult[]>([]);
const savingSharing=ref(false);
let active=false;let request=0;

function km(meters:number){return (meters/1000).toFixed(1);}
async function load(){
  const id=++request;loading.value=true;
  try{const result=await clubApi.me();if(id===request){me.value=result;avatarFailed.value=false;error.value='';}}
  catch(cause){if(id===request)error.value=errorMessage(cause);}
  finally{if(id===request)loading.value=false;}
}
async function copyCode(code:string){
  try{await navigator.clipboard.writeText(code);}
  catch{
    const area=document.createElement('textarea');area.value=code;area.style.position='fixed';area.style.opacity='0';
    document.body.appendChild(area);area.select();
    const ok=document.execCommand('copy');area.remove();
    if(!ok){message.error('复制失败，请长按编码手动复制');return;}
  }
  message.success('跑友编码已复制：'+code);
}
async function search(){
  const term=keyword.value.trim();
  if(!term){message.warning('请输入跑友编码或昵称');return;}
  searching.value=true;
  try{results.value=await clubApi.search(term);searched.value=true;}
  catch(cause){error.value=errorMessage(cause);}
  finally{searching.value=false;}
}
const sharingItems:{key:keyof SharingSettings;label:string;hint:string}[]=[
  {key:'shareActivity',label:'共享基础运动记录',hint:'距离、时长、配速等基础数据，跑团成员可见'},
  {key:'shareDetail',label:'共享详细运动指标',hint:'分圈、步频等详细指标'},
  {key:'shareHeartRate',label:'共享心率',hint:'平均与最大心率、心率区间'},
  {key:'shareRunningDynamics',label:'共享功率与跑步动态',hint:'功率、垂直振幅、触地时间等'},
  {key:'shareGps',label:'共享 GPS 路线',hint:'精确轨迹路线，默认隐藏，开启前请确认'},
  {key:'shareHistory',label:'共享历史运动记录',hint:'加入跑团之前的历史记录'},
];
async function toggleSharing(key:keyof SharingSettings,value:boolean){
  if(!me.value||savingSharing.value)return;
  const previous=me.value.sharing;
  const next={...previous,[key]:value};
  me.value={...me.value,sharing:next};savingSharing.value=true;
  try{const saved=await clubApi.updateSharing(next);if(me.value)me.value={...me.value,sharing:saved};message.success('共享设置已保存');}
  catch(cause){if(me.value)me.value={...me.value,sharing:previous};error.value=errorMessage(cause);}
  finally{savingSharing.value=false;}
}
function start(){if(active)return;active=true;void load();}
function stop(){active=false;++request;}
onMounted(start);onActivated(start);onDeactivated(stop);onBeforeUnmount(stop);
</script>
<template>
 <Spin :spinning="loading">
  <template v-if="me">
   <section class="panel runner-card">
    <img class="runner-avatar" :src="avatar" alt="" referrerpolicy="no-referrer" @error="avatarFailed=true"/>
    <div class="runner-identity"><strong>{{me.nickname}}</strong><span>跑友编码 {{me.runnerCode}}</span></div>
    <button type="button" class="copy-button light" @click="copyCode(me.runnerCode)">复制编码</button>
    <div class="runner-summary">
     <span>近30天 <strong>{{km(me.last30DistanceM)}} km</strong></span>
     <span>累计 <strong>{{km(me.totalDistanceM)}} km</strong></span>
     <span>加入 / 创建 <strong>{{me.joinedClubCount}} / {{me.createdClubCount}}</strong></span>
    </div>
   </section>
   <div class="club-columns">
    <section class="panel club-panel">
     <h2>搜索跑友</h2>
     <p class="panel-hint">输入跑友编码（如 PC-8F29A6D1）或昵称查找跑友。</p>
     <div class="search-row">
      <input v-model="keyword" class="search-input" type="text" maxlength="100" placeholder="跑友编码或昵称" @keyup.enter="search"/>
      <button type="button" class="studio-button primary" :disabled="searching" @click="search">{{searching?'搜索中…':'搜索'}}</button>
     </div>
     <Empty v-if="searched&&!results.length" description="没有找到匹配的跑友，请核对编码或昵称"/>
     <ul v-else-if="results.length" class="runner-list">
      <li v-for="runner in results" :key="runner.userId">
       <img :src="runner.avatar||defaultAvatar" alt="" referrerpolicy="no-referrer"/>
       <div class="runner-main"><strong>{{runner.nickname}}<em v-if="runner.self">（我）</em></strong><span>{{runner.runnerCode}}</span></div>
       <div class="runner-stats"><span>近30天 {{km(runner.last30DistanceM)}} km</span><span>所属跑团 {{runner.clubCount}} 个</span></div>
       <button type="button" class="copy-button light" @click="copyCode(runner.runnerCode)">复制编码</button>
      </li>
     </ul>
    </section>
    <section class="panel club-panel">
     <h2>数据共享设置</h2>
     <p class="panel-hint">加入跑团不代表公开全部数据；默认只共享基础记录，GPS 路线默认隐藏，可随时修改。</p>
     <ul class="sharing-list">
      <li v-for="item in sharingItems" :key="item.key">
       <div><strong>{{item.label}}</strong><span>{{item.hint}}</span></div>
       <Switch :checked="me.sharing[item.key]" :disabled="savingSharing" @change="(value)=>toggleSharing(item.key,value===true)"/>
      </li>
     </ul>
    </section>
   </div>
  </template>
  <Empty v-else-if="!loading" description="跑友资料暂时无法加载，请刷新重试"/>
 </Spin>
</template>
<style scoped>
.runner-card{display:flex;align-items:center;gap:14px;padding:14px 18px;border-radius:12px;margin-bottom:18px;flex-wrap:wrap}
.runner-avatar{width:44px;height:44px;border-radius:50%;object-fit:cover;background:var(--blue-soft);flex-shrink:0}
.runner-identity{display:flex;flex-direction:column;min-width:0}.runner-identity strong{font-size:15px;line-height:1.35}
.runner-identity span{font-size:12px;color:var(--muted);font-family:Consolas,monospace;letter-spacing:.5px}
.copy-button{padding:5px 13px;border:1px solid var(--border);border-radius:999px;background:var(--surface);color:var(--blue-text);cursor:pointer;font-size:12px;flex-shrink:0}
.copy-button:hover{background:var(--blue-soft)}
.runner-summary{display:flex;gap:22px;margin-left:auto;flex-wrap:wrap}
.runner-summary span{font-size:12px;color:var(--muted)}.runner-summary strong{font-size:14px;color:var(--text);margin-left:4px}
.club-columns{display:grid;grid-template-columns:repeat(2,minmax(0,1fr));gap:18px;align-items:start}
.club-panel{padding:22px 24px;border-radius:12px}
.club-panel h2{margin:0 0 6px;font-size:17px}.panel-hint{font-size:12px;margin-bottom:16px}
.search-row{display:flex;gap:10px;margin-bottom:14px}
.search-input{flex:1;min-width:0;padding:9px 13px;border:1px solid var(--border);border-radius:8px;background:var(--surface);color:var(--text);font:inherit}
.search-input:focus{outline:2px solid var(--blue);outline-offset:1px}
.studio-button.primary{background:var(--blue);border-color:var(--blue);color:#fff}
.runner-list,.sharing-list{list-style:none;margin:0;padding:0}
.runner-list li{display:flex;align-items:center;gap:13px;padding:12px 2px;border-top:1px solid var(--border)}
.runner-list img{width:44px;height:44px;border-radius:50%;object-fit:cover;background:var(--blue-soft)}
.runner-main{flex:1;min-width:0;display:flex;flex-direction:column}.runner-main strong{font-size:14px}.runner-main em{font-style:normal;color:var(--muted);font-weight:400}
.runner-main span{font-size:12px;color:var(--muted);font-family:Consolas,monospace;letter-spacing:.5px}
.runner-stats{display:flex;flex-direction:column;text-align:right;font-size:12px;color:var(--muted)}
.sharing-list li{display:flex;align-items:center;justify-content:space-between;gap:16px;padding:13px 2px;border-top:1px solid var(--border)}
.sharing-list strong{display:block;font-size:14px;font-weight:600}.sharing-list span{font-size:12px;color:var(--muted)}
@media(max-width:1000px){.club-columns{grid-template-columns:1fr}.runner-summary{margin-left:0}}
</style>
