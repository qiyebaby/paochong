<script setup lang="ts">
import {computed,nextTick,onActivated,onBeforeUnmount,onDeactivated,onMounted,ref,shallowRef,watch} from 'vue';
import {activityRoute,peekActivityRoute,type ActivityRoute} from '../../api/activity-route';
import {errorMessage} from '../../api/client';
import {useAuthStore} from '../../stores/auth';
import {useAppearanceStore} from '../../stores/appearance';
import {useThemeStore} from '../../stores/theme';
import {mapRuntime,type MapDisplayMode} from '../../api/settings';
import {loadAmap,type AmapMap,type AmapOverlay} from './map/amap';
import {drawRoute,routeCamera} from './map/route-drawing';
import {scheduleMap,retainMap,forgetMap} from './map/scheduler';
import {displayMode as normalizeMode,displayOptions,mapStroke} from './map/display';

const props=defineProps<{activityId:string;provider:string;sportType:string;activityName:string;routeStatus?:string}>();
const emit=defineEmits<{(event:'detail'):void}>();
const auth=useAuthStore();const appearance=useAppearanceStore();const theme=useThemeStore();
const scope=()=>auth.status?.user?.id??'anonymous';
const host=ref<HTMLElement>();const canvas=ref<HTMLElement>();
const route=shallowRef<ActivityRoute|undefined>(peekActivityRoute(scope(),props.activityId));
const busy=ref(false);const error=ref('');const tileError=ref(false);const mapReady=ref(false);
const mapMode=ref<MapDisplayMode>('SIMPLE');
let map:AmapMap|undefined;let lines:AmapOverlay[]=[];let observer:IntersectionObserver|undefined;let resize:ResizeObserver|undefined;
let dataGeneration=0;let renderGeneration=0;let active=true;let visible=false;let frame=0;
let retry:ReturnType<typeof setTimeout>|undefined;let release:ReturnType<typeof setTimeout>|undefined;let init:Promise<void>|undefined;
const indoor=computed(()=>props.sportType==='INDOOR_RUN');
const drawing=computed(()=>indoor.value?undefined:drawRoute(route.value));
const available=computed(()=>!!drawing.value);
const caption=computed(()=>indoor.value?'室内跑 · 无户外轨迹':error.value||route.value?.message||(['COROS','GARMIN','HUAWEI','FIT_FILE'].includes(props.provider)?'本次运动轨迹待获取':'此来源暂无运动轨迹'));
// Pending downloads keep a quiet, stable default image. Only real errors/limits get a badge.
const statusLabel=computed(()=>error.value?'轨迹暂不可用':['LIMITED','RATE_LIMITED'].includes(route.value?.status??'')?'系统稍后续取':route.value?.status==='PAUSED'?'自动同步已暂停':route.value?.status==='UNAVAILABLE'?'系统稍后重试':'');

function queueMap(){
 if(!active||!visible||!drawing.value||!canvas.value||map||init||error.value||mapMode.value==='ROUTE_ONLY')return;
 const id=renderGeneration;const valid=()=>active&&visible&&id===renderGeneration&&!!drawing.value&&!!canvas.value;
 const prepare=async()=>{
  const config=await mapRuntime();if(!valid())return;
  mapMode.value=normalizeMode(config.displayMode);if(mapMode.value==='ROUTE_ONLY')return;
  const AMap=await loadAmap(config);if(!valid())return;
  // Share SDK/network loading first; serialize only the expensive map constructors.
  return scheduleMap(valid,async()=>{
  const geometry=drawing.value!;tileError.value=false;
  const camera=routeCamera(geometry,canvas.value!.clientWidth,canvas.value!.clientHeight);
  const instance=new AMap.Map(canvas.value!,{viewMode:'2D',zoom:camera.zoom,center:camera.center,dragEnable:false,zoomEnable:false,doubleClickZoom:false,keyboardEnable:false,animateEnable:false,...displayOptions(mapMode.value,theme.theme)});
  map=instance;mapReady.value=false;
  lines=geometry.segments.filter(path=>path.length>1).map(path=>new AMap.Polyline({path,strokeColor:mapStroke(appearance.settings.routeColor,mapMode.value,theme.theme),strokeWeight:appearance.settings.routeWidth,strokeOpacity:1,outlineColor:'#ffffff',borderWeight:1,isOutline:true,lineJoin:'round',lineCap:'round'}));
  const overlays=[...lines,new AMap.CircleMarker({center:geometry.first,radius:4,strokeColor:'#fff',strokeWeight:1.5,fillColor:'#16a34a',fillOpacity:1}),new AMap.CircleMarker({center:geometry.last,radius:4,strokeColor:'#fff',strokeWeight:1.5,fillColor:'#ef4444',fillOpacity:1})];
  instance.add(overlays);
  let width=0,height=0;
  const fit=()=>{
   if(id!==renderGeneration||!active||map!==instance||!canvas.value)return;
   const nextWidth=canvas.value.clientWidth,nextHeight=canvas.value.clientHeight;
   if(!nextWidth||!nextHeight||nextWidth===width&&nextHeight===height)return;
   // Commit dimensions before SDK calls to avoid resize/complete/refit feedback loops.
   width=nextWidth;height=nextHeight;instance.resize?.();instance.setFitView(overlays,true,[8,26,8,8],18);
  };
  const scheduleFit=()=>{cancelAnimationFrame(frame);frame=requestAnimationFrame(fit);};
  instance.on('complete',()=>{if(id===renderGeneration&&active&&map===instance){mapReady.value=true;width=0;height=0;scheduleFit();}});
  instance.on('error',()=>{if(id===renderGeneration)tileError.value=true;});
  fit();resize=new ResizeObserver(scheduleFit);resize.observe(canvas.value!);retainMap(instance,()=>active&&visible,()=>destroyMap());
  });
 };
 const ticket=prepare();
 init=ticket;
 const clear=()=>{if(init===ticket)init=undefined;};
 void ticket.then(()=>{clear();if(valid()&&!map)queueMap();},cause=>{clear();if(id===renderGeneration&&active){error.value=errorMessage(cause);destroyMap();}});
}

async function load(){
 if(!active||!visible||busy.value||indoor.value||!['COROS','GARMIN','HUAWEI','FIT_FILE'].includes(props.provider))return;
 const id=++dataGeneration;const activityId=props.activityId;busy.value=true;error.value='';
 try{
  const value=await activityRoute(scope(),activityId,()=>active&&visible&&id===dataGeneration,value=>{if(active&&id===dataGeneration){route.value=value;void nextTick(queueMap);}});
  if(id!==dataGeneration||!active)return;route.value=value;await nextTick();queueMap();
  if(!['AVAILABLE','NO_GPS','NOT_SUPPORTED'].includes(value.status))retry=setTimeout(()=>{retry=undefined;if(active&&visible)void load();},15000);
 }catch(cause){if(id===dataGeneration)error.value=errorMessage(cause);}finally{if(id===dataGeneration)busy.value=false;}
}
function destroyMap(){renderGeneration++;init=undefined;cancelAnimationFrame(frame);resize?.disconnect();resize=undefined;if(map){forgetMap(map);map.destroy();}map=undefined;lines=[];mapReady.value=false;}
function clearTimers(){if(retry)clearTimeout(retry);retry=undefined;if(release)clearTimeout(release);release=undefined;}
function suspend(){active=false;visible=false;dataGeneration++;busy.value=false;observer?.disconnect();clearTimers();destroyMap();}
function observe(){
 observer?.disconnect();if(!host.value)return;
 observer=new IntersectionObserver(entries=>{
  visible=entries[0]?.isIntersecting??false;
  if(visible){if(release)clearTimeout(release);release=undefined;if(available.value)void nextTick(queueMap);else void load();}
  else {if(retry)clearTimeout(retry);retry=undefined;if(!release)release=setTimeout(()=>{release=undefined;if(!visible)destroyMap();},1200);}
 },{threshold:0.01});observer.observe(host.value);
}
onMounted(observe);onActivated(()=>{active=true;observe();});onDeactivated(suspend);onBeforeUnmount(suspend);
watch(()=>[props.activityId,props.sportType,props.routeStatus],()=>{dataGeneration++;busy.value=false;clearTimers();destroyMap();route.value=peekActivityRoute(scope(),props.activityId);error.value='';tileError.value=false;if(active&&visible){if(available.value)void nextTick(queueMap);else void load();}});
watch(()=>[appearance.settings.routeColor,appearance.settings.routeWidth,theme.theme],([color,width,mode],[priorColor,priorWidth,priorMode])=>{
 if(color!==priorColor||width!==priorWidth||mode!==priorMode)for(const line of lines)line.setOptions?.({strokeColor:mapStroke(appearance.settings.routeColor,mapMode.value,theme.theme),strokeWeight:appearance.settings.routeWidth});
 if(mode!==priorMode&&mapMode.value==='AUTO')map?.setMapStyle?.(displayOptions(mapMode.value,theme.theme).mapStyle);
 if(!map)void nextTick(queueMap);
});
</script>

<template>
 <div ref="host" class="route-preview" :aria-label="activityName+'的轨迹预览'" :aria-busy="busy">
  <div v-if="available" ref="canvas" class="route-map" :class="{ready:mapReady}"/>
  <svg v-if="drawing" class="route-sketch" :class="{covered:mapReady}" viewBox="0 0 160 100" aria-hidden="true">
   <path v-for="(path,index) in drawing.paths" :key="index" :d="path" class="route-sketch-outline" :style="{strokeWidth:appearance.settings.routeWidth+2}"/><path v-for="(path,index) in drawing.paths" :key="'line'+index" :d="path" class="route-sketch-line" :style="{stroke:appearance.routeInk,strokeWidth:appearance.settings.routeWidth}"/>
   <circle :cx="drawing.start.x" :cy="drawing.start.y" r="4" class="route-start"/><circle :cx="drawing.end.x" :cy="drawing.end.y" r="4" class="route-end"/>
  </svg>
  <div v-else class="route-default"><svg class="route-kaleidoscope" viewBox="0 0 80 80" aria-hidden="true"><circle class="pattern-ring" cx="40" cy="40" r="33"/><g><path v-for="angle in [0,45,90,135,180,225,270,315]" :key="angle" :transform="'rotate('+angle+' 40 40)'" d="M40 40C23 29 29 11 40 6C51 11 57 29 40 40Z"/></g><circle class="pattern-center" cx="40" cy="40" r="9"/><circle class="pattern-dot" cx="40" cy="40" r="3"/></svg></div>
  <span v-if="statusLabel&&!available" class="route-status">{{statusLabel}}</span>
  <span v-if="available&&(tileError||error)" class="route-map-status">底图暂不可用</span>
  <button type="button" class="route-open" :class="{'default-open':!mapReady}" :aria-label="'查看运动详情：'+activityName+'，'+caption" @click="emit('detail')"><span class="sr-only">查看这条运动记录的详情</span></button>
 </div>
</template>

<style scoped>
.route-preview{position:relative;width:100%;height:var(--route-preview-height,94px);min-width:0;contain:layout paint;border:1px solid var(--border);border-radius:9px;overflow:hidden;background:var(--soft);color:var(--muted)}.route-map{position:absolute;inset:0;width:100%;height:100%;z-index:0;opacity:0;transition:opacity .16s ease}.route-map.ready{opacity:1}
.route-sketch{position:absolute;inset:0;width:100%;height:100%;z-index:1;background:var(--soft);opacity:1;transition:opacity .16s ease;pointer-events:none;stroke:none;fill:none}.route-sketch.covered{opacity:0}.route-sketch-outline{fill:none;stroke:var(--surface);stroke-width:5;stroke-linecap:round;stroke-linejoin:round}.route-sketch-line{fill:none;stroke-width:2.7;stroke-linecap:round;stroke-linejoin:round}.route-start,.route-end{stroke:#fff;stroke-width:1.5}.route-start{fill:#16a34a}.route-end{fill:#ef4444}
.route-default{position:relative;display:grid;place-items:center;height:100%;background:radial-gradient(ellipse at 50% 40%,color-mix(in srgb,var(--route) 8%,var(--surface)),var(--soft));color:var(--route)}.route-kaleidoscope{width:64px;height:64px;stroke-width:1;fill:none;stroke:none}.pattern-ring{stroke:currentColor;opacity:.12}.route-kaleidoscope path{fill:currentColor;opacity:.16;stroke:currentColor;stroke-width:.6}.pattern-center{fill:var(--surface);stroke:currentColor;opacity:.8}.pattern-dot{fill:currentColor;opacity:.65}.route-status{position:absolute;bottom:3px;left:3px;right:3px;text-align:center;font-size:11px;line-height:15px;color:var(--muted);background:color-mix(in srgb,var(--surface) 88%,transparent);border-radius:3px}
.route-open{position:absolute;inset:0 0 25px;border:0;background:transparent;cursor:pointer;z-index:400}.route-open.default-open{inset:0}.route-open:focus-visible{outline:2px solid var(--blue);outline-offset:-3px}.route-map-status{position:absolute;top:3px;left:3px;right:3px;text-align:center;z-index:401;padding:1px 3px;border-radius:3px;background:var(--surface);font-size:11px;pointer-events:none}
.sr-only{position:absolute;width:1px;height:1px;padding:0;margin:-1px;overflow:hidden;clip:rect(0,0,0,0);white-space:nowrap;border:0}.route-preview :deep(.amap-container){background:var(--soft)}
@media(prefers-reduced-motion:reduce){.route-map,.route-sketch{transition:none}}
</style>
