<script setup lang="ts">
import {computed} from 'vue';
import type {Activity} from '../../types/activity';
import {useAuthStore} from '../../stores/auth';
import {recordTraining} from './training';
import femaleRunner from '../../assets/images/runner-female.webp';
import maleRunner from '../../assets/images/runner-male.webp';
import femaleRunnerDark from '../../assets/images/runner-female-dark.webp';
import maleRunnerDark from '../../assets/images/runner-male-dark.webp';
import {useThemeStore} from '../../stores/theme';
import {distance,duration,pace,sport} from './format';
import StudioIcon from '../../components/StudioIcon.vue';
import SourceBrand from '../../components/SourceBrand.vue';
import ActivityRaceBadge from './ActivityRaceBadge.vue';
const props=defineProps<{activity:Activity;averagePace:number|null|undefined;showShare?:boolean}>();const emit=defineEmits<{share:[]}>();
const auth=useAuthStore();const themeStore=useThemeStore();
const runner=computed(()=>themeStore.theme==='dark'?(auth.gender==='FEMALE'?femaleRunnerDark:maleRunnerDark):(auth.gender==='FEMALE'?femaleRunner:maleRunner));
const runnerEdge=computed(()=>themeStore.theme==='dark'?(auth.gender==='FEMALE'?'#0b0d11':'#0f1415'):(auth.gender==='FEMALE'?'#fdfdfd':'#fefefe'));
const started=computed(()=>{const value=new Date(props.activity.startTime);return value.toLocaleDateString('zh-CN',{timeZone:'Asia/Shanghai',year:'numeric',month:'2-digit',day:'2-digit'})+' '+value.toLocaleTimeString('zh-CN',{timeZone:'Asia/Shanghai',hour:'2-digit',minute:'2-digit',hourCycle:'h23'});});
const source=computed(()=>sport(props.activity.sportType)+' · '+(props.activity.providerCode==='COROS'?'COROS 高驰':props.activity.sourceLabel));
// 无心率数据时不臆测训练分类（小米 GPX 无心率却显示基础有氧）；圆环改显运动类型
const ringLabel=computed(()=>(training.value??(props.activity.averageHeartRate!=null?'基础有氧':sport(props.activity.sportType))).split(' ')[0]!);
const ringFontSize=computed(()=>{const n=ringLabel.value.length;return n<=4?17:n<=6?14:n<=8?12:10;});
const training=computed(()=>props.activity.trainingLabel?props.activity.trainingLabel+(props.activity.trainingLabelEn?' '+props.activity.trainingLabelEn:''):props.activity.providerCode==='COROS'?undefined:recordTraining(props.activity)?.label);
const elapsed=computed(()=>duration(props.activity.durationS).replace(/^00:/,''));
</script>
<template>
 <section class="overview-hero" :style="{'--hero-edge':runnerEdge}" aria-label="本次运动核心指标">
  <div class="hero-art" :style="{backgroundImage:'url('+runner+')'}" aria-hidden="true"/>
  <div class="hero-content">
   <header class="hero-meta"><time :datetime="activity.startTime">{{started}}</time><SourceBrand :provider="activity.providerCode" :label="activity.sourceLabel" compact class="hero-source-brand"/><span class="hero-source" :title="source">{{source}}</span><span v-if="training" class="hero-training" :title="training">{{training}}</span><ActivityRaceBadge v-if="activity.raceEventId != null" :activity="activity"/><button v-if="showShare" type="button" class="hero-share" title="分享海报" aria-label="分享海报" @click="emit('share')"><StudioIcon name="share"/><span class="hero-share-text">分享</span></button></header>
   <div class="hero-main">
    <div class="hero-primary"><div class="hero-metric"><span>运动距离</span><strong>{{distance(activity.distanceM)}}<small>km</small></strong></div><div class="hero-metric"><span>总用时</span><strong>{{elapsed}}</strong></div><div class="hero-metric"><span>平均配速</span><strong>{{pace(averagePace).replace('/km','')}}<small v-if="averagePace!=null">/km</small></strong></div></div>
    <div v-if="activity.averageHeartRate!=null||activity.averageCadence!=null||activity.totalAscent!=null||activity.calories!=null" class="hero-secondary"><div v-if="activity.averageHeartRate!=null"><span class="hero-label"><StudioIcon name="heart" class="icon-heart"/>平均心率</span><b>{{Math.round(activity.averageHeartRate)}} <small>bpm</small></b></div><div v-if="activity.averageCadence!=null"><span class="hero-label"><StudioIcon name="footprints" class="icon-cadence"/>平均步频</span><b>{{Math.round(activity.averageCadence)}} <small>spm</small></b></div><div v-if="activity.totalAscent!=null"><span class="hero-label"><StudioIcon name="mountain" class="icon-ascent"/>累计爬升</span><b>{{Math.round(activity.totalAscent)}} <small>m</small></b></div><div v-if="activity.calories!=null"><span class="hero-label"><StudioIcon name="flame" class="icon-cal"/>卡路里</span><b>{{Math.round(activity.calories)}} <small>kcal</small></b></div></div>
<div class="hero-ring"><svg viewBox="0 0 100 100"><circle cx="50" cy="50" r="44" fill="none" stroke="var(--hero-line)" stroke-width="7"/><circle cx="50" cy="50" r="44" fill="none" stroke="#36a174" stroke-width="7" stroke-linecap="round" stroke-dasharray="276" stroke-dashoffset="60" transform="rotate(-90 50 50)"/></svg><div><strong :style="{fontSize:ringFontSize+'px'}">{{ringLabel}}</strong><span>本次训练</span></div></div></div>
  </div>
 </section>
</template>
<style scoped>
.overview-hero{--hero-art-space:clamp(100px,calc(100cqw - 860px),300px);--hero-muted:#60796b;--hero-ink:#143b2b;--hero-line:#abcdbb;container-type:inline-size;position:relative;height:156px;min-height:150px;max-height:160px;overflow:hidden;border-radius:16px;background:var(--hero-edge,#fefefe);color:var(--hero-ink);min-width:0}
.hero-art{position:absolute;inset:0 auto 0 0;width:min(610px,100%);background-repeat:no-repeat;background-size:auto 100%;background-position:left center;mask-image:linear-gradient(to right,black 55%,transparent 100%);-webkit-mask-image:linear-gradient(to right,black 55%,transparent 100%);pointer-events:none}
.hero-content{position:relative;z-index:1;height:100%;width:calc(100% - var(--hero-art-space));margin-left:var(--hero-art-space);padding:15px 32px 15px 24px;display:flex;flex-direction:column;justify-content:center;gap:12px;min-width:0}
.hero-meta{display:flex;align-items:center;gap:12px;min-width:0;line-height:20px;white-space:nowrap}
.hero-meta time{flex-shrink:0;font-size:12px;color:var(--hero-muted);font-variant-numeric:tabular-nums}
.hero-source{font-size:11px;color:var(--hero-muted);overflow:hidden;text-overflow:ellipsis;white-space:nowrap;min-width:0;flex-shrink:1}
.hero-training{flex-shrink:0;max-width:170px;padding:2px 8px;border:1px solid #8bc5a5;border-radius:6px;background:#f0fbf4;color:#26714b;font-size:11px;line-height:18px;overflow:hidden;text-overflow:ellipsis;white-space:nowrap}
.hero-main{display:flex;align-items:center;gap:clamp(24px,3cqw,56px);width:100%;min-width:0}
.hero-primary{display:flex;align-items:baseline;flex:1.7 1 0;min-width:0}
.hero-metric{display:flex;flex-direction:column;gap:4px;flex:1 1 0;min-width:0}
.hero-metric+.hero-metric{margin-left:clamp(16px,2cqw,36px);padding-left:clamp(16px,2cqw,36px);border-left:1px solid var(--hero-line)}
.hero-metric:nth-child(2){flex-grow:1.15}
.hero-metric>span{font-size:12px;line-height:16px;color:var(--hero-muted)}
.hero-metric strong{font-size:clamp(36px,3.3cqw,42px);line-height:1.18;letter-spacing:-.8px;white-space:nowrap;font-variant-numeric:tabular-nums;font-weight:700}
.hero-metric strong small{font-size:12px;font-weight:500;letter-spacing:0;margin-left:4px}
.hero-secondary{display:grid;grid-template-columns:repeat(2,minmax(0,1fr));gap:18px clamp(20px,2cqw,40px);flex:1 1 0;min-width:200px;padding-left:clamp(20px,2.4cqw,44px);border-left:1px solid var(--hero-line)}
.hero-secondary>div{display:flex;flex-direction:column;gap:3px;min-width:0}
.hero-secondary>div:last-child:nth-child(odd){grid-column:1/-1}
.hero-secondary span{font-size:11px;line-height:14px;color:var(--hero-muted);white-space:nowrap}
.hero-secondary b{font-size:16px;line-height:19px;font-weight:650;white-space:nowrap}
.hero-secondary small{font-size:10px;font-weight:400;color:var(--hero-muted)}
@container (max-width:1100px){.hero-main{gap:20px}.hero-metric+.hero-metric{margin-left:16px;padding-left:16px}.hero-secondary{min-width:180px;padding-left:20px;gap:14px 20px}}
@container (max-width:900px){.hero-art{display:none}.hero-content{width:100%;margin-left:0;padding:15px 24px}}
@container (max-width:700px){.hero-content{padding:16px 20px}.hero-main{gap:18px}.hero-metric+.hero-metric{margin-left:12px;padding-left:12px}.hero-secondary{min-width:170px;padding-left:18px;gap:12px 18px}.hero-secondary b{font-size:14px}}
@container (max-width:620px){.hero-content{padding:10px 14px;gap:8px}.hero-meta{gap:8px}.hero-meta time{font-size:11px}.hero-source{font-size:10px}.hero-training{max-width:125px;padding:1px 5px;font-size:10px}.hero-main{flex-direction:column;align-items:flex-start;gap:6px}.hero-primary{flex:0 0 auto;width:100%}.hero-metric strong{font-size:32px}.hero-metric>span{font-size:10px;line-height:12px}.hero-metric{gap:2px}.hero-metric+.hero-metric{margin-left:8px;padding-left:8px}.hero-metric:nth-child(2){min-width:0}.hero-secondary{width:100%;flex:none;min-width:0;padding-left:0;border-left:0;gap:4px 14px}.hero-secondary>div{flex-direction:row;align-items:baseline;gap:6px}.hero-secondary span{font-size:10px}.hero-secondary b{font-size:12px;line-height:16px}.hero-secondary small{font-size:9px}}
@container (max-width:380px){.hero-metric strong{font-size:28px}.hero-metric+.hero-metric{margin-left:6px;padding-left:6px}.hero-training{max-width:102px}}
:global(html[data-theme='dark'] .overview-hero){--hero-muted:#b9cec2;--hero-ink:#f4f8f5;--hero-line:#33503f;color:#f4f8f5}
:global(html[data-theme='dark'] .hero-metric strong),:global(html[data-theme='dark'] .hero-secondary b){color:#f4f8f5}
:global(html[data-theme='dark'] .hero-metric strong small),:global(html[data-theme='dark'] .hero-secondary small){color:#b9cec2}
:global(html[data-theme='dark'] .hero-training){border-color:#2f6b4a;background:#12291c;color:#7fd6a8}
.hero-label{display:flex;align-items:center;gap:4px}.hero-label svg{width:13px;height:13px;flex-shrink:0}.icon-heart{color:#ef646f}.icon-cadence{color:#e8a13a}.icon-ascent{color:#36a174}.icon-cal{color:#f0762b}
.hero-ring{position:relative;width:104px;height:104px;flex-shrink:0}.hero-ring svg{width:104px;height:104px}.hero-ring>div{position:absolute;inset:0;display:flex;flex-direction:column;align-items:center;justify-content:center;gap:2px}.hero-ring strong{font-size:17px;text-align:center;line-height:1.25;padding:0 14px;word-break:break-all}.hero-ring span{font-size:10px;color:var(--hero-muted)}@container (max-width:900px){.hero-ring{display:none}}
</style>

<style scoped>
.hero-source-brand{flex-shrink:0}.hero-meta :deep(.source-brand-mark){width:46px;height:28px;padding:3px}.hero-meta :deep(.source-brand-mark.garmin){padding:2px}.hero-meta :deep(.source-brand-mark.huawei){padding:1px}.hero-meta :deep(.source-brand-mark.manual),.hero-meta :deep(.source-brand-mark.fit_file),.hero-meta :deep(.source-brand-mark.local_import){width:30px}
</style>

<style scoped>.hero-share{display:inline-flex;align-items:center;justify-content:center;gap:5px;height:28px;padding:0 10px 0 8px;border:1px solid var(--hero-line);border-radius:8px;background:transparent;color:var(--hero-ink);cursor:pointer;flex-shrink:0}.hero-share:hover{border-color:#36a174;color:#36a174}.hero-share svg{width:15px;height:15px}.hero-share-text{font-family:'STXingkai','华文行楷','KaiTi','楷体',cursive;font-size:15px;font-style:italic;letter-spacing:2px;line-height:1}</style>
