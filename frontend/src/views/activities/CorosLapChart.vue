<script setup lang="ts">
import {onMounted,onBeforeUnmount,ref,watch} from 'vue';
import {Empty} from 'ant-design-vue';
import {init,use} from 'echarts/core';import type {EChartsType} from 'echarts/core';
import {LineChart} from 'echarts/charts';import {GridComponent,TooltipComponent,DataZoomComponent} from 'echarts/components';import {SVGRenderer} from 'echarts/renderers';
import {useThemeStore} from '../../stores/theme';import {paceLabel} from '../analytics/chart';
use([LineChart,GridComponent,TooltipComponent,DataZoomComponent,SVGRenderer]);
const props=defineProps<{series:{lap:string;heartRate:number|null;pace:number|null}[];metric:'heartRate'|'pace';unit:string}>();const element=ref<HTMLDivElement>();const theme=useThemeStore();let chart:EChartsType|undefined;let observer:ResizeObserver|undefined;
function render(){if(!element.value)return;chart??=init(element.value,undefined,{renderer:'svg'});const css=getComputedStyle(document.documentElement);const color=(key:string)=>css.getPropertyValue('--'+key).trim();chart.setOption({animation:false,color:[color('blue')],grid:{left:60,right:20,top:25,bottom:45},tooltip:{trigger:'axis',backgroundColor:color('surface'),borderColor:color('border'),textStyle:{color:color('text')}},xAxis:{type:'category',data:props.series.map(row=>row.lap),axisLabel:{color:color('muted')},axisLine:{lineStyle:{color:color('border')}}},yAxis:{type:'value',name:props.unit,nameTextStyle:{color:color('muted')},axisLabel:{color:color('muted'),formatter:(value:number)=>props.metric==='pace'&&props.unit==='s/km'?paceLabel(value):String(value)},splitLine:{lineStyle:{color:color('border')}}},dataZoom:props.series.length>30?[{type:'inside'}]:[],series:[{name:props.metric==='heartRate'?'分圈平均心率':'分圈配速',type:'line',connectNulls:false,smooth:false,data:props.series.map(row=>row[props.metric])}]},true);chart.resize();}
onMounted(()=>{render();observer=new ResizeObserver(()=>chart?.resize());if(element.value)observer.observe(element.value);});watch(()=>[props.series,props.unit,theme.theme],render,{deep:true,flush:'post'});onBeforeUnmount(()=>{observer?.disconnect();chart?.dispose();});
</script>
<template><div class="detail-chart"><div ref="element" class="detail-chart-canvas"/><Empty v-if="!series.some(row=>row[metric]!==null)" class="detail-chart-empty" :image="Empty.PRESENTED_IMAGE_SIMPLE" description="尚未取得或识别有效分圈数据"/></div></template>
