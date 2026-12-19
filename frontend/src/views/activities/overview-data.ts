import type {CorosDetail} from '../../api/coros-detail';
export interface FitSample {timestamp:string|null;distanceM:number|null;paceSeconds:number|null;heartRate:number|null;cadence:number|null;altitudeM:number|null;latitude:number|null;longitude:number|null;powerW:number|null;stanceTimeMs?:number|null}
export interface FitLap {index:number;startTime:string|null;endTime:string|null;distanceM:number|null;seconds:number|null;intensity:number|null;avgHeartRate:number|null;maxHeartRate:number|null;avgCadence:number|null;avgPowerW:number|null;totalAscentM?:number|null;totalDescentM?:number|null}
export interface ActivitySamples {status:string;message:string;source:string;samples:FitSample[];originalCount:number;bestPaceSeconds:number|null;maxHeartRate:number|null;fetchedAt:string|null;laps?:FitLap[]}
export interface SeriesPoint {distanceM:number;pace:number|null;heartRate:number|null;cadence:number|null;altitude:number|null}
export type SeriesMetric='pace'|'heartRate'|'cadence'|'altitude';
export function fitSeries(value:ActivitySamples|undefined):SeriesPoint[]{
 const rows=(value?.samples??[]).filter(sample=>sample.distanceM!=null&&Number.isFinite(sample.distanceM)&&sample.distanceM>=0);
 const median=(values:number[])=>{const sorted=[...values].sort((a,b)=>a-b);return sorted.length?sorted[Math.floor(sorted.length/2)]!:null;};
 // FIT 步频为单脚 rpm（约 80~100），整段以中位数判定是否 ×2 换算 spm，避免逐点阈值跳变
 const cadenceMedian=median(rows.map(sample=>sample.cadence).filter((v):v is number=>v!=null&&v>0));
 const cadenceFactor=cadenceMedian!=null&&cadenceMedian<=120?2:1;
 const paceMedian=median(rows.filter(sample=>sample.distanceM!>200).map(sample=>sample.paceSeconds).filter((v):v is number=>v!=null&&v>0&&v<=1200));
 return rows.map(sample=>{
  let pace=sample.paceSeconds!=null&&sample.paceSeconds>0&&sample.paceSeconds<=1200?sample.paceSeconds:null;
  // GPS 尖刺：与全程中位配速差过大视为无效（起步更严，全程也过滤
  // 单点跳变；真实间歇快段远达不到中位配速的 0.45 倍）
  if(pace!=null&&paceMedian!=null&&((sample.distanceM!<=200&&(pace>paceMedian*1.8||pace<paceMedian*0.5))||pace<paceMedian*0.45||pace>paceMedian*2.2))pace=null;
  return {distanceM:sample.distanceM!,pace,heartRate:sample.heartRate,cadence:sample.cadence==null?null:sample.cadence*cadenceFactor,altitude:sample.altitudeM};
 });
}
function first(row:Record<string,string>,keys:string[]){return keys.map(key=>row[key]).find(value=>value!=null);}
function amount(value:string|undefined,unit:'distance'|'heart'|'pace'):number|null{if(value==null)return null;const text=String(value).trim();if(unit==='distance'){const match=text.match(/^(\d+(?:\.\d+)?)\s*(km|m)$/i);return match?Number(match[1])*(match[2]!.toLowerCase()==='km'?1000:1):null;}if(unit==='heart'){const match=text.match(/^(\d+(?:\.\d+)?)\s*(?:bpm)?$/i);const value=match?Number(match[1]):0;return value>0&&value<=300?value:null;}const match=text.match(/^(\d{1,3})[:']([0-5]\d)\s*(?:"|″)?\s*\/\s*km$/i);if(match)return Number(match[1])*60+Number(match[2]);const seconds=text.match(/^(\d+(?:\.\d+)?)\s*s\/km$/i);return seconds?Number(seconds[1]):null;}
export function lapSeries(value:CorosDetail|undefined):SeriesPoint[]{let distance=0;const result:SeriesPoint[]=[];for(const row of value?.laps??[]){let length=amount(first(row,['distance','lapDistance','Distance']),'distance');for(const [key,scale] of [['distanceM',1],['lapDistanceM',1],['distanceKm',1000],['lapDistanceKm',1000]] as const)if(row[key]!=null&&Number.isFinite(Number(row[key])))length=Number(row[key])*scale;if(length==null||length<=0)return [];distance+=length;let pace=amount(first(row,['avgPace','averagePace','Average Pace']),'pace');const explicit=first(row,['averagePaceSeconds','paceSecondsPerKm']);if(explicit!=null&&Number.isFinite(Number(explicit))&&Number(explicit)>0)pace=Number(explicit);if(pace!=null&&(!Number.isFinite(pace)||pace<=0||pace>3600))pace=null;result.push({distanceM:distance,pace,heartRate:amount(first(row,['avgHr','averageHeartRate','Average Heart Rate']),'heart'),cadence:null,altitude:null});}return result;}
export function sampleSourceLabel(source:string|undefined):string{return ({FIT:'FIT 原始采样',TCX:'TCX 轨迹采样',GPX:'GPX 轨迹采样',HUAWEI:'华为分钟分段采样'} as Record<string,string>)[source??'']??'轨迹采样';}
export function seriesFor(metric:SeriesMetric,fit:SeriesPoint[],laps:SeriesPoint[],source?:string){return fit.some(point=>point[metric]!=null)?{points:fit,source:sampleSourceLabel(source)}:laps.some(point=>point[metric]!=null)?{points:laps,source:'设备分圈'}:{points:[] as SeriesPoint[],source:''};}
// 最佳配速取 1% 分位而非单点最小值，避免 GPS 尖峰冒充最佳瞬时配速
export function bestPaceOf(points:SeriesPoint[]):number|null{const values=points.map(p=>p.pace).filter((v):v is number=>v!=null&&v>0).sort((a,b)=>a-b);return values.length?values[Math.min(values.length-1,Math.floor(values.length*0.01))]!:null;}
export function paceVariation(points:SeriesPoint[]):number|null{const values=points.map(point=>point.pace).filter((value):value is number=>value!=null&&value>0);if(values.length<3)return null;const average=values.reduce((sum,value)=>sum+value,0)/values.length;return Math.sqrt(values.reduce((sum,value)=>sum+(value-average)**2,0)/values.length)/average*100;}
export function devicePerformance(detail:CorosDetail|undefined){const field=detail?.fields.find(field=>field.key.startsWith('getActivityDetail')&&/^(performance|运动表现)$/i.test(field.label));if(!field)return undefined;return ({Good:'良好',Excellent:'优秀',Fair:'一般',Poor:'较差'} as Record<string,string>)[field.value]??field.value;}

// 等强配速 GAP：Minetti 能耗模型。按 ~25m 分箱坡度把实际距离换算为等效平地距离，
// GAP = 用时 / 等效距离。上坡等效距离变长、GAP 更快；下坡反之（陡下坡能耗回升由多项式体现）。
export function gapPaceSeconds(points:{d:number;alt:number|null}[],seconds:number|null):number|null{
 if(seconds==null||seconds<=0||points.length<2)return null;
 const cost=(grade:number)=>{const i=Math.max(-0.45,Math.min(0.45,grade));return 155.4*i**5-30.4*i**4-43.3*i**3+46.3*i**2+19.5*i+3.6;};
 let equiv=0,covered=0,binStart=points[0]!,prev=points[0]!;
 const flush=(end:{d:number;alt:number|null})=>{
   const dist=end.d-binStart.d;
   if(dist<=0||binStart.alt==null||end.alt==null)return;
   equiv+=dist*cost((end.alt-binStart.alt)/dist)/cost(0);covered+=dist;
 };
 for(const point of points.slice(1)){
   if(point.alt==null||binStart.alt==null){flush(prev);binStart=point;prev=point;continue;}
   if(point.d-binStart.d>=25){flush(point);binStart=point;}
   prev=point;
 }
 flush(prev);
 const total=points[points.length-1]!.d-points[0]!.d;
 if(total<100||covered<total*0.6||equiv<=0)return null;
 return seconds/(equiv/1000);
}
