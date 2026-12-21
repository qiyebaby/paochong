<script setup lang="ts">
import {computed,ref} from 'vue';
import {useRouter} from 'vue-router';
import {clubTypeLabels,joinTypeLabels,roleLabels,type ClubCard} from '../../api/club';
import StudioIcon from '../../components/StudioIcon.vue';
const props=defineProps<{club:ClubCard;showWeek?:boolean}>();
const router=useRouter();const logoFailed=ref(false);
const initial=computed(()=>props.club.name.trim().slice(0,1)||'跑');
const status=computed(()=>props.club.myRole?roleLabels[props.club.myRole]??'已加入'
  :props.club.joinStatus==='PENDING'?'申请待审核':props.club.joinStatus==='INVITED'?'已收到邀请':'未加入');
function km(m:number){return (m/1000).toFixed(1);}
function open(){void router.push('/club/'+props.club.id);}
</script>
<template>
 <article class="club-card">
  <div class="club-head">
   <img v-if="club.logo&&!logoFailed" class="club-logo" :src="club.logo" alt="" referrerpolicy="no-referrer" @error="logoFailed=true"/>
   <div v-else class="club-logo fallback">{{initial}}</div>
   <div class="club-title">
    <h3>{{club.name}}</h3>
    <div class="club-tags"><span v-if="club.pinned" class="pinned-tag">置顶</span><span>{{clubTypeLabels[club.clubType]??club.clubType}}</span><span>{{joinTypeLabels[club.joinType]??club.joinType}}</span><span v-if="club.region">{{club.region}}</span></div>
   </div>
   <span class="join-status" :class="{joined:!!club.myRole}">{{status}}</span>
  </div>
  <p class="club-desc">{{club.description||'这个跑团还没有填写简介。'}}</p>
  <div class="club-stats" :class="{four:showWeek}">
   <div><span>成员</span><strong>{{club.memberCount}}<small> 人</small></strong></div>
   <div v-if="showWeek"><span>本周跑量</span><strong>{{km(club.weekDistanceM)}}<small> km</small></strong></div>
   <div><span>本月跑量</span><strong>{{km(club.monthDistanceM)}}<small> km</small></strong></div>
   <div><span>本月人均</span><strong>{{km(club.monthAverageDistanceM)}}<small> km</small></strong></div>
  </div>
  <div class="club-foot">
   <span class="owner"><StudioIcon name="users"/>团长 {{club.ownerNickname}}</span>
   <span v-if="club.joinedAt" class="joined-at">加入于 {{new Date(club.joinedAt).toLocaleDateString('zh-CN')}}</span>
   <button type="button" class="studio-button primary" @click="open">进入详情</button>
  </div>
 </article>
</template>
<style scoped>
.club-card{display:flex;flex-direction:column;gap:15px;padding:21px;background:var(--surface);border:1px solid var(--border);border-radius:16px;box-shadow:var(--shadow);transition:border-color .18s,box-shadow .18s,transform .18s}
.club-card:hover{border-color:color-mix(in srgb,var(--blue) 42%,var(--border));box-shadow:0 10px 28px rgb(15 23 42 / 8%);transform:translateY(-2px)}
.club-head{display:flex;align-items:center;gap:14px}.club-logo{width:56px;height:56px;border-radius:14px;object-fit:cover;flex-shrink:0;background:var(--blue-soft)}
.club-logo.fallback{display:grid;place-items:center;font-size:24px;font-weight:700;color:#fff;background:linear-gradient(135deg,#2563eb,#38bdf8)}
.club-title{flex:1;min-width:0}.club-title h3{margin:0;font-size:17px;white-space:nowrap;overflow:hidden;text-overflow:ellipsis}
.club-tags{display:flex;gap:6px;flex-wrap:wrap;margin-top:6px}.club-tags span.pinned-tag{background:#fef3c7;color:#b45309;font-weight:600}.club-tags span{padding:2px 8px;border-radius:999px;background:var(--blue-soft);color:var(--blue-text);font-size:11px}
.join-status{flex-shrink:0;padding:3px 10px;border-radius:999px;background:var(--surface-muted,var(--blue-soft));color:var(--muted);font-size:12px}
.join-status.joined{background:#dcfce7;color:#15803d}
.club-desc{margin:0;color:var(--muted);font-size:13px;line-height:1.6;min-height:42px;display:-webkit-box;-webkit-line-clamp:2;-webkit-box-orient:vertical;overflow:hidden}
.club-stats{display:grid;grid-template-columns:repeat(3,minmax(0,1fr));gap:8px;padding:13px 14px;border-radius:12px;background:var(--blue-soft)}.club-stats.four{grid-template-columns:repeat(4,minmax(0,1fr))}
.club-stats span{display:block;font-size:11px;color:var(--muted);margin-bottom:3px}.club-stats strong{font-size:17px;color:var(--blue-text)}.club-stats small{font-size:11px;color:var(--muted);font-weight:500}
.club-foot{display:flex;align-items:center;gap:12px}.owner{display:flex;align-items:center;gap:6px;font-size:12px;color:var(--muted)}.owner svg{width:15px;height:15px}
.joined-at{font-size:12px;color:var(--muted)}.club-foot .studio-button{margin-left:auto}
.studio-button.primary{background:var(--accent);border-color:var(--accent);color:var(--on-accent,#fff)}
</style>
