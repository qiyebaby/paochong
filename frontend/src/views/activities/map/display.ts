import type {MapDisplayMode} from '../../../api/settings';
export const mapDisplayOptions:{value:MapDisplayMode;label:string;description:string}[]=[
 {value:'SIMPLE',label:'简洁底图',description:'浅色底图，弱化地名和兴趣点，突出运动轨迹。'},
 {value:'STANDARD',label:'标准底图',description:'保留道路、地名和兴趣点等更多地理信息。'},
 {value:'AUTO',label:'跟随主题',description:'随系统亮暗主题切换简洁浅色或深色底图。'},
 {value:'DARK',label:'深色底图',description:'固定使用深色底图，保持轨迹突出。'},
 {value:'ROUTE_ONLY',label:'仅轨迹（更轻量）',description:'只绘制真实轨迹与起终点，不加载高德底图。'},
];
export function displayMode(value:unknown):MapDisplayMode{return mapDisplayOptions.some(item=>item.value===value)?value as MapDisplayMode:'SIMPLE';}
export function displayOptions(mode:MapDisplayMode,theme:string){return {mapStyle:mode==='DARK'||mode==='AUTO'&&theme==='dark'?'amap://styles/dark':mode==='STANDARD'?'amap://styles/normal':'amap://styles/whitesmoke',showLabel:mode==='STANDARD',showPoi:mode==='STANDARD'};}
/** Keep the user's hue legible against the selected basemap, independently of page theme. */
export function mapStroke(primary:string,mode:MapDisplayMode,theme:string):string{
 const dark=displayOptions(mode,theme).mapStyle.endsWith('/dark');const target=dark?255:0;
 const rgb=[1,3,5].map(index=>parseInt(primary.slice(index,index+2),16));
 return '#'+rgb.map(value=>Math.round(value*.7+target*.3).toString(16).padStart(2,'0')).join('');
}
