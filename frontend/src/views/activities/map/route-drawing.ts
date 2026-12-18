import type {ActivityRoute} from '../../../api/activity-route';
import type {AmapPoint} from './amap';
import {wgs84ToGcj02} from './leaflet';
interface XY {x:number;y:number}
export interface RouteDrawing {segments:AmapPoint[][];paths:string[];start:XY;end:XY;first:AmapPoint;last:AmapPoint;bounds:{minX:number;maxX:number;minY:number;maxY:number}}
function sample<T>(values:T[],limit=240):T[]{if(values.length<=limit)return values;return Array.from({length:limit},(_,i)=>values[Math.round(i*(values.length-1)/(limit-1))]!);}
/** Same real coordinates for the lightweight preview and SDK overlays. No fake basemap. */
export function drawRoute(route:ActivityRoute|undefined):RouteDrawing|undefined{
 if(route?.status!=='AVAILABLE')return undefined;
 const segments=route.segments.filter(segment=>segment.length).map(segment=>sample(segment).map(point=>{const [lat,lon]=wgs84ToGcj02(point.latitude,point.longitude);return [lon,lat] as AmapPoint;}));
 if(!segments.some(segment=>segment.length>1))return undefined;
 // 过滤远离轨迹主体的异常坐标点，避免缩略图被拉远
 const allPts=segments.flat();
 if(allPts.length>10){const lons=[...allPts].map(p=>p[0]).sort((a,b)=>a-b),lats=[...allPts].map(p=>p[1]).sort((a,b)=>a-b);const medLon=lons[Math.floor(lons.length/2)]!,medLat=lats[Math.floor(lats.length/2)]!;const dists=allPts.map(p=>Math.hypot(p[0]-medLon,p[1]-medLat)).sort((a,b)=>a-b);const limit=Math.max(0.02,dists[Math.floor(dists.length*0.95)]!*3);for(let i=0;i<segments.length;i++)segments[i]=segments[i]!.filter(p=>Math.hypot(p[0]-medLon,p[1]-medLat)<=limit);}
 const flat=segments.flat();if(flat.some(([lon,lat])=>!Number.isFinite(lon)||!Number.isFinite(lat)))return undefined;
 const project=([lon,lat]:AmapPoint):XY=>{const radians=Math.max(-85,Math.min(85,lat))*Math.PI/180;return {x:lon*Math.PI/180,y:Math.log(Math.tan(Math.PI/4+radians/2))};};
 const projected=segments.map(segment=>segment.map(project)),all=projected.flat();
 const xs=all.map(point=>point.x),ys=all.map(point=>point.y),minX=Math.min(...xs),maxX=Math.max(...xs),minY=Math.min(...ys),maxY=Math.max(...ys);
 const scale=Math.min(138/Math.max(maxX-minX,1e-9),65/Math.max(maxY-minY,1e-9));
 const convert=(point:XY):XY=>({x:80+(point.x-(minX+maxX)/2)*scale,y:43-((point.y-(minY+maxY)/2)*scale)});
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
