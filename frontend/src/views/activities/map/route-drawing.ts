import type {ActivityRoute} from '../../../api/activity-route';
import type {AmapPoint} from './amap';
import {wgs84ToGcj02} from './leaflet';
interface XY {x:number;y:number}
export interface RouteDrawing {segments:AmapPoint[][];paths:string[];start:XY;end:XY;first:AmapPoint;last:AmapPoint;bounds:{minX:number;maxX:number;minY:number;maxY:number}}
function sample<T>(values:T[],limit=240):T[]{if(values.length<=limit)return values;return Array.from({length:limit},(_,i)=>values[Math.round(i*(values.length-1)/(limit-1))]!);}
function quantile(sorted:number[],ratio:number):number{return sorted[Math.min(sorted.length-1,Math.max(0,Math.floor(sorted.length*ratio)))]!;}
function validPoint(latitude:number,longitude:number):boolean{
 return Number.isFinite(latitude)&&Number.isFinite(longitude)&&Math.abs(latitude)<=90&&Math.abs(longitude)<=180&&!(latitude===0&&longitude===0);
}
/**
 * Same real coordinates for the lightweight preview and SDK overlays. No fake basemap.
 * 异常坐标（无效值、0,0、远离轨迹主体的跳点）先过滤；缩放边界用分位数，
 * 避免单个异常点把缩略图/相机拉远。segments 返回清洗后的坐标，地图 fit 也用它。
 */
export function drawRoute(route:ActivityRoute|undefined):RouteDrawing|undefined{
 if(route?.status!=='AVAILABLE')return undefined;
 let segments=route.segments
  .map(segment=>sample(segment.filter(point=>validPoint(point.latitude,point.longitude)))
   .map(point=>{const [lat,lon]=wgs84ToGcj02(point.latitude,point.longitude);return [lon,lat] as AmapPoint;})
   .filter(([lon,lat])=>validPoint(lat,lon)))
  .filter(segment=>segment.length>1);
 if(!segments.length)return undefined;
 // 过滤远离轨迹主体的异常坐标点（以中位中心 + 距离分位数定界）
 const allPts=segments.flat();
 if(allPts.length>10){
  const lons=allPts.map(p=>p[0]).sort((a,b)=>a-b),lats=allPts.map(p=>p[1]).sort((a,b)=>a-b);
  const medLon=quantile(lons,0.5),medLat=quantile(lats,0.5);
  const dists=allPts.map(p=>Math.hypot(p[0]-medLon,p[1]-medLat)).sort((a,b)=>a-b);
  const limit=Math.max(0.02,quantile(dists,0.95)*3);
  const cleaned=segments
   .map(segment=>segment.filter(p=>Math.hypot(p[0]-medLon,p[1]-medLat)<=limit))
   .filter(segment=>segment.length>1);
  if(cleaned.length)segments=cleaned;
 }
 const flat=segments.flat();
 const project=([lon,lat]:AmapPoint):XY=>{const radians=Math.max(-85,Math.min(85,lat))*Math.PI/180;return {x:lon*Math.PI/180,y:Math.log(Math.tan(Math.PI/4+radians/2))};};
 const projected=segments.map(segment=>segment.map(project)),all=projected.flat();
 // 分位数边界（0.5%~99.5%）+ 少量外扩，单个残留异常点不再决定缩放
 const xs=all.map(point=>point.x).sort((a,b)=>a-b),ys=all.map(point=>point.y).sort((a,b)=>a-b);
 let minX=quantile(xs,0.005),maxX=quantile(xs,0.995),minY=quantile(ys,0.005),maxY=quantile(ys,0.995);
 const padX=Math.max((maxX-minX)*0.03,1e-6),padY=Math.max((maxY-minY)*0.03,1e-6);
 minX-=padX;maxX+=padX;minY-=padY;maxY+=padY;
 const scale=Math.min(138/Math.max(maxX-minX,1e-9),65/Math.max(maxY-minY,1e-9));
 const clamp=(value:number,low:number,high:number)=>Math.min(high,Math.max(low,value));
 const convert=(point:XY):XY=>({x:clamp(80+(point.x-(minX+maxX)/2)*scale,3,157),y:clamp(43-((point.y-(minY+maxY)/2)*scale),3,97)});
 const pixels=projected.map(segment=>segment.map(convert));
 const paths=pixels.filter(segment=>segment.length>1).map(segment=>segment.map((point,i)=>(i?'L':'M')+point.x.toFixed(2)+' '+point.y.toFixed(2)).join(' '));
 const finalSegment=pixels[pixels.length-1]!;
 return {segments,paths,start:pixels[0]![0]!,end:finalSegment[finalSegment.length-1]!,first:flat[0]!,last:flat[flat.length-1]!,bounds:{minX,maxX,minY,maxY}};
}
/** Start at the fitted camera, instead of fetching zoom-14 tiles and immediately zooming out. */
export function routeCamera(drawing:RouteDrawing,width:number,height:number):{center:AmapPoint;zoom:number}{
 const {minX,maxX,minY,maxY}=drawing.bounds;
 const scale=Math.min(Math.max(10,width-16)/Math.max(maxX-minX,1e-9),Math.max(10,height-34)/Math.max(maxY-minY,1e-9));
 const zoom=Math.max(2,Math.min(18,Math.log2(scale*2*Math.PI/256)));
 const centerX=(minX+maxX)/2,centerY=(minY+maxY)/2-9*2*Math.PI/(256*2**zoom);
 return {center:[centerX*180/Math.PI,(2*Math.atan(Math.exp(centerY))-Math.PI/2)*180/Math.PI],zoom};
}
