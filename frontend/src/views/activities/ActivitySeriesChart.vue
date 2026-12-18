<script setup lang="ts">
import {computed,nextTick,onMounted,onBeforeUnmount,ref,watch} from 'vue';
import {Empty} from 'ant-design-vue';
import {init,use,type EChartsType} from 'echarts/core';
import {LineChart} from 'echarts/charts';
import {GridComponent,TooltipComponent,DataZoomComponent,MarkLineComponent} from 'echarts/components';
import {SVGRenderer} from 'echarts/renderers';
import {useAppearanceStore} from '../../stores/appearance';
import {pace} from './format';
import type {SeriesMetric,SeriesPoint} from './overview-data';
use([LineChart,GridComponent,TooltipComponent,DataZoomComponent,MarkLineComponent,SVGRenderer]);
const props=defineProps<{points:SeriesPoint[];metric:SeriesMetric;source:string;average?:number|null;best?:number|null;title:string}>();
const appearance=useAppearanceStore();const host=ref<HTMLDivElement>();let chart:EChartsType|undefined;let observer:ResizeObserver|undefined;
const unit=computed(()=>props.metric==='pace'?'s/km':props.metric==='heartRate'?'bpm':props.metric==='cadence'?'rpm':'m');
const available=computed(()=>props.points.some(point=>point[props.metric]!=null));
function label(value:number|null|undefined){return value==null?'—':props.metric==='pace'?pace(value):value.toFixed(props.metric==='altitude'?1:0)+' '+unit.value;}
function render(){if(!host.value||!available.value){chart?.dispose();chart=undefined;return;}chart??=init(host.value,undefined,{renderer:'svg'});const color=props.metric==='heartRate'?'#ef646f':props.metric==='altitude'?'#36a174':appearance.primaryInk;chart.setOption({animation:false,grid:{left:58,right:22,top:25,bottom:55},tooltip:{trigger:'axis',backgroundColor:appearance.surface,borderColor:appearance.border,textStyle:{color:appearance.text},formatter:(raw:unknown)=>{const rows=raw as {value:[number,number|null]}[];const value=rows?.[0]?.value;return value?value[0].toFixed(2)+' km<br/>'+label(value[1]):'';}},xAxis:{type:'value',min:0,interval:2,name:'km',axisLabel:{color:appearance.muted},axisLine:{lineStyle:{color:appearance.border}},splitLine:{lineStyle:{color:appearance.border,type:'dashed'}}},yAxis:{type:'value',inverse:props.metric==='pace',scale:true,axisLabel:{color:appearance.muted,formatter:(value:number)=>props.metric==='pace'?pace(value).replace('/km',''):String(value)},splitLine:{lineStyle:{color:appearance.border,type:'dashed'}}},dataZoom:[{type:'inside',filterMode:'none'},{type:'slider',height:15,bottom:8,borderColor:appearance.border,textStyle:{color:appearance.muted}}],series:[{name:props.title,type:'line',showSymbol:false,connectNulls:false,smooth:.35,lineStyle:{color,width:2},areaStyle:{color,opacity:props.metric==='heartRate'?.18:.08},data:props.points.map(point=>[point.distanceM/1000,point[props.metric]]),markLine:props.average!=null?{silent:true,symbol:'none',lineStyle:{color,type:'dashed',opacity:.6},label:{show:false},data:[{yAxis:props.average}]}:undefined}]},true);chart.resize();}
onMounted(()=>{void nextTick(render);observer=new ResizeObserver(()=>chart?.resize());if(host.value)observer.observe(host.value);});watch(()=>[props.points,props.metric,props.average,appearance.settings,appearance.mode],()=>void nextTick(render),{deep:true});onBeforeUnmount(()=>{observer?.disconnect();chart?.dispose();});
</script>
<template><section class="overview-chart"><header><h2>{{title}}</h2><div><small v-if="source">{{source}}</small><span v-if="average!=null">{{metric==='pace'?'平均配速':metric==='heartRate'?'平均心率':'平均'}} <b>{{label(average)}}</b></span><span v-if="best!=null">{{metric==='pace'?'最佳配速':metric==='heartRate'?'最大心率':'最高'}} <b>{{label(best)}}</b></span></div></header><div class="overview-chart-body"><div ref="host" class="overview-chart-canvas" v-show="available"/><Empty v-if="!available" :image="Empty.PRESENTED_IMAGE_SIMPLE" description="暂未取得可用的距离采样或明确单位的分圈数据"/></div></section></template>
<style scoped>
.overview-chart{min-width:0;background:var(--surface);border:1px solid var(--border);border-radius:12px;padding:18px}.overview-chart header{display:flex;align-items:center;justify-content:space-between;gap:12px;flex-wrap:wrap}.overview-chart h2{font-size:15px;margin:0;font-weight:650}.overview-chart header>div{display:flex;align-items:center;gap:12px;flex-wrap:wrap;font-size:12px;color:var(--muted)}.overview-chart b{color:var(--blue);font-weight:600}.overview-chart small{font-size:11px}.overview-chart-body{height:230px;display:grid;align-items:center}.overview-chart-canvas{width:100%;height:230px;min-width:0}.overview-chart-canvas :deep(svg){width:100%;height:100%;fill:initial;stroke:none;stroke-width:initial}
</style>
