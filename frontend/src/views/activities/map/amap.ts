import type {MapRuntime} from '../../../api/settings';
export type AmapPoint=[number,number];
export interface AmapOverlay {setOptions?:(options:Record<string,unknown>)=>void;on?:(event:string,callback:()=>void)=>void}
export interface AmapMap {add(overlays:AmapOverlay[]):void;setFitView(overlays:AmapOverlay[],immediately:boolean,padding:number[],maxZoom:number):void;setMapStyle?:(style:string)=>void;getZoom?:()=>number;setZoom?:(zoom:number)=>void;destroy():void;resize?():void;on(event:string,callback:(event:{message?:string;info?:string})=>void):void;}
export interface Amap {Map:new(element:HTMLElement,options:Record<string,unknown>)=>AmapMap;Polyline:new(options:Record<string,unknown>)=>AmapOverlay;CircleMarker:new(options:Record<string,unknown>)=>AmapOverlay;Marker:new(options:Record<string,unknown>)=>AmapOverlay;Pixel:new(x:number,y:number)=>unknown;}
let pending:Promise<Amap>|undefined;let loadedKey='';let requestedKey='';
export function loadAmap(config:MapRuntime):Promise<Amap>{
 if(!config.enabled||!config.apiKey)return Promise.reject(new Error(config.message||'管理员尚未启用高德地图'));
 const global=window as unknown as {AMap?:Amap;_AMapSecurityConfig?:{serviceHost:string};[key:string]:unknown};
 if((loadedKey||requestedKey)&&(loadedKey||requestedKey)!==config.apiKey)return Promise.reject(new Error('地图 Key 已更新，请刷新页面加载新配置'));
 global._AMapSecurityConfig={serviceHost:new URL(config.serviceHost,window.location.origin).toString()};
 if(global.AMap&&loadedKey===config.apiKey)return Promise.resolve(global.AMap);if(pending)return pending;
 requestedKey=config.apiKey;
 pending=new Promise<Amap>((resolve,reject)=>{
  const callback='__paochongAmapReady';const script=document.createElement('script');let settled=false;
  const cleanup=()=>{clearTimeout(timer);delete global[callback];};
  const failure=()=>{if(settled)return;settled=true;cleanup();script.remove();pending=undefined;requestedKey='';reject(new Error('高德地图加载失败，请检查网络、Key 与域名白名单'));};
  global[callback]=()=>{if(settled)return;if(!global.AMap){failure();return;}settled=true;cleanup();loadedKey=config.apiKey;resolve(global.AMap);};
  const timer=setTimeout(failure,20000);script.async=true;script.src='https://webapi.amap.com/maps?'+new URLSearchParams({v:'2.0',key:config.apiKey,callback}).toString();script.onerror=failure;document.head.appendChild(script);
 });return pending;
}
