import type {TrainingTag} from './training';
export type TrainingTone='base'|'recovery'|'easy'|'tempo'|'threshold'|'long'|'interval'|'fartlek'|'aerobic'|'anaerobic'|'speed'|'vo2'|'race'|'progression'|'neutral';
export function trainingTone(tag:TrainingTag|undefined):TrainingTone{
 const value=(tag?.english??'')+' '+(tag?.label??'');
 if(/vo[₂2]/i.test(value))return 'vo2';
 if(/recovery|恢复/i.test(value))return 'recovery';
 if(/easy|放松|轻松/i.test(value))return 'easy';
 if(/threshold|阈值/i.test(value))return 'threshold';
 if(/tempo|节奏/i.test(value))return 'tempo';
 if(/lsd|long|长距离/i.test(value))return 'long';
 if(/fartlek|法特莱克/i.test(value))return 'fartlek';
 if(/interval|间歇/i.test(value))return 'interval';
 if(/anaerobic|无氧/i.test(value))return 'anaerobic';
 if(/race|比赛/i.test(value))return 'race';
 if(/progression|渐进/i.test(value))return 'progression';
 if(/speed|速度/i.test(value))return 'speed';
 if(/base|基础/i.test(value))return 'base';
 if(/aerobic|endurance|有氧|耐力/i.test(value))return 'aerobic';
 return 'neutral';
}
const colors:Record<TrainingTone,[string,string]>={base:['#1d4ed8','#93c5fd'],recovery:['#15803d','#86efac'],easy:['#0f766e','#5eead4'],tempo:['#7c3aed','#c4b5fd'],threshold:['#6d28d9','#ddd6fe'],long:['#b45309','#fcd34d'],interval:['#be185d','#f9a8d4'],fartlek:['#c2410c','#fdba74'],aerobic:['#0369a1','#7dd3fc'],anaerobic:['#9f1239','#fda4af'],speed:['#a16207','#fde047'],vo2:['#0e7490','#67e8f9'],race:['#b91c1c','#fca5a5'],progression:['#4338ca','#a5b4fc'],neutral:['#475569','#cbd5e1']};
export function trainingColor(tone:TrainingTone,dark:boolean):string{return colors[tone][dark?1:0];}
