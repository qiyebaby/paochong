<script setup lang="ts">
import {onMounted,onBeforeUnmount,ref,watch} from 'vue';
import {Empty} from 'ant-design-vue';
import {init,use} from 'echarts/core';
import type {EChartsType} from 'echarts/core';
import {BarChart,LineChart} from 'echarts/charts';
import {GridComponent,TooltipComponent,LegendComponent,DataZoomComponent,AriaComponent,MarkLineComponent} from 'echarts/components';
import {SVGRenderer} from 'echarts/renderers';
import {useThemeStore} from '../../stores/theme';import {useAppearanceStore} from '../../stores/appearance';
import type {TrendPoint} from '../../api/analytics';
import {buildTrendOption} from './chart';
import type {ChartMetric,TrendOptionExtras} from './chart';
use([BarChart,LineChart,GridComponent,TooltipComponent,LegendComponent,DataZoomComponent,AriaComponent,MarkLineComponent,SVGRenderer]);
const props=defineProps<{points:TrendPoint[];metric:ChartMetric;empty:boolean;label:string;extras?:TrendOptionExtras}>();
const appearance=useAppearanceStore();const element=ref<HTMLDivElement>();const theme=useThemeStore();let chart:EChartsType|undefined;let observer:ResizeObserver|undefined;
function render(){if(!element.value)return;if(!chart)chart=init(element.value,undefined,{renderer:'svg'});const css=getComputedStyle(document.documentElement);const color=(key:string)=>css.getPropertyValue('--'+key).trim();chart.setOption(buildTrendOption(props.points,props.metric,{text:color('text'),muted:color('muted'),border:color('border'),surface:color('surface'),blue:color('blue')},props.extras),true);chart.resize();}
onMounted(()=>{render();observer=new ResizeObserver(()=>chart?.resize());if(element.value)observer.observe(element.value);});
watch(()=>[props.points,props.extras,theme.theme,appearance.settings.primary,appearance.surface],render,{deep:true,flush:'post'});
onBeforeUnmount(()=>{observer?.disconnect();chart?.dispose();chart=undefined;});
</script>
<template><div class="running-chart-container"><div ref="element" class="running-chart" :class="{hidden:empty}" role="img" :aria-label="label"/><div v-if="empty" class="running-chart-empty"><Empty :image="Empty.PRESENTED_IMAGE_SIMPLE" description="该范围暂无有效数据"/></div></div></template>
