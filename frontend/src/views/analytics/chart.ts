import type {EChartsCoreOption} from 'echarts/core';
import type {TrendPoint} from '../../api/analytics';
export type ChartMetric='distanceM'|'averagePaceSeconds'|'averageHeartRate';
export interface ChartPalette {text:string;muted:string;border:string;surface:string;blue:string}
export function paceLabel(seconds:number):string {const rounded=Math.round(seconds);return `${Math.floor(rounded/60)}'${String(rounded%60).padStart(2,'0')}"`;}
export interface TrendOptionExtras{labels?:boolean;averageLine?:boolean;hideLegend?:boolean;incompleteLast?:boolean;periodLabel?:(period:string,index:number)=>string}
export function buildTrendOption(points:TrendPoint[],metric:ChartMetric,palette:ChartPalette,extras:TrendOptionExtras={}):EChartsCoreOption {
  const distance=metric==='distanceM',pace=metric==='averagePaceSeconds';const name=distance?'跑量':pace?'平均配速':'平均心率';const unit=distance?'公里':pace?'分/公里':'bpm';
  const format=(value:number)=>distance?value.toFixed(2):pace?paceLabel(value):String(Math.round(value));
  return {animation:false,aria:{enabled:true},color:[palette.blue],backgroundColor:'transparent',
    grid:{left:62,right:extras.averageLine?78:25,top:extras.hideLegend?34:40,bottom:points.length>31?65:38},legend:extras.hideLegend?{show:false}:{top:0,textStyle:{color:palette.muted}},
    tooltip:{trigger:'axis',backgroundColor:palette.surface,borderColor:palette.border,textStyle:{color:palette.text},
      formatter:(input:unknown)=>{const row=(Array.isArray(input)?input[0]:input) as {axisValue?:string;data?:unknown};return `${row?.axisValue??''}<br/>${name}：${typeof row?.data==='number'?format(row.data):'—'} ${unit}`;}},
    xAxis:{type:'category',data:points.map((row,index)=>extras.periodLabel?extras.periodLabel(row.period,index):row.period),boundaryGap:distance,axisLine:{lineStyle:{color:palette.border}},axisTick:{show:false},axisLabel:{color:palette.muted,hideOverlap:true}},
    yAxis:{type:'value',name:unit,nameTextStyle:{color:palette.muted},min:distance?0:'dataMin',axisLabel:{color:palette.muted,formatter:(value:number)=>pace?paceLabel(value):distance?value.toFixed(1):String(Math.round(value))},splitLine:{lineStyle:{color:palette.border,type:'dashed'}}},
    dataZoom:points.length>31?[{type:'inside'},{type:'slider',height:18,bottom:5,borderColor:palette.border,textStyle:{color:palette.muted}}]:[],
    series:[{name,type:distance?'bar':'line',data:points.map((row,index)=>{const value=row.metrics[metric];const v=value==null?null:distance?value/1000:value;return extras.incompleteLast&&index===points.length-1&&v!=null?{value:v,itemStyle:{opacity:.45}}:v;}),
      ...(extras.labels&&distance?{label:{show:true,position:'top',color:palette.muted,fontSize:11,formatter:(input:{data?:unknown})=>{const v=typeof input.data==='number'?input.data:(input.data as {value?:number}|undefined)?.value;return v==null||v===0?'':v.toFixed(1);}}}:{}),
      ...(extras.averageLine&&distance?{markLine:{silent:true,symbol:'none',lineStyle:{color:palette.muted,type:'dashed'},label:{color:palette.muted,formatter:'平均 {c}'},data:[{type:'average'}]}}:{}),
      ...(distance?{barMaxWidth:30,itemStyle:{borderRadius:[4,4,0,0]}}:{connectNulls:false,smooth:false,symbol:'circle',symbolSize:6,lineStyle:{width:2}})}]};
}
