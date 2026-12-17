export type LatLng=[number,number];
export interface LeafletMap {fitBounds(bounds:unknown,options?:Record<string,unknown>):this;setView(point:LatLng,zoom:number):this;invalidateSize():this;remove():void;}
interface Layer {addTo(map:LeafletMap):this;on(event:string,handler:()=>void):this;}
interface Line extends Layer {getBounds():unknown;}
export interface Leaflet {map(element:HTMLElement,options:Record<string,unknown>):LeafletMap;tileLayer(url:string,options:Record<string,unknown>):Layer;polyline(points:LatLng[]|LatLng[][],options:Record<string,unknown>):Line;circleMarker(point:LatLng,options:Record<string,unknown>):Layer;}
let pending:Promise<Leaflet>|undefined;
export function loadLeaflet():Promise<Leaflet>{
 const existing=(window as unknown as {L?:Leaflet}).L;if(existing)return Promise.resolve(existing);if(pending)return pending;
 pending=new Promise<Leaflet>((resolve,reject)=>{
  const base=import.meta.env.BASE_URL+'vendor/leaflet/';
  if(!document.querySelector('[data-route-map-style]')){const link=document.createElement('link');link.rel='stylesheet';link.href=base+'leaflet.css';link.dataset.routeMapStyle='true';document.head.appendChild(link);}
  const script=document.createElement('script');script.src=base+'leaflet.js';script.async=true;
  script.onload=()=>{const api=(window as unknown as {L?:Leaflet}).L;api?resolve(api):reject(new Error('地图组件未能加载'));};
  script.onerror=()=>{script.remove();pending=undefined;reject(new Error('地图组件暂时无法加载'));};document.head.appendChild(script);
 });return pending;
}
/** Used only when a configured provider explicitly requires GCJ-02. OSM uses WGS84. */
export function wgs84ToGcj02(lat:number,lon:number):LatLng {
 if(lon<72.004||lon>137.8347||lat<.8293||lat>55.8271)return [lat,lon];
 const a=6378245,ee=.006693421622965943,x=lon-105,y=lat-35;
 let dLat=-100+2*x+3*y+.2*y*y+.1*x*y+.2*Math.sqrt(Math.abs(x));
 let dLon=300+x+2*y+.1*x*x+.1*x*y+.1*Math.sqrt(Math.abs(x));
 dLat+=(20*Math.sin(6*x*Math.PI)+20*Math.sin(2*x*Math.PI))*2/3+(20*Math.sin(y*Math.PI)+40*Math.sin(y/3*Math.PI))*2/3+(160*Math.sin(y/12*Math.PI)+320*Math.sin(y*Math.PI/30))*2/3;
 dLon+=(20*Math.sin(6*x*Math.PI)+20*Math.sin(2*x*Math.PI))*2/3+(20*Math.sin(x*Math.PI)+40*Math.sin(x/3*Math.PI))*2/3+(150*Math.sin(x/12*Math.PI)+300*Math.sin(x/30*Math.PI))*2/3;
 const radLat=lat/180*Math.PI,magic=1-ee*Math.sin(radLat)**2,sqrt=Math.sqrt(magic);
 return [lat+dLat*180/((a*(1-ee))/(magic*sqrt)*Math.PI),lon+dLon*180/(a/sqrt*Math.cos(radLat)*Math.PI)];
}
