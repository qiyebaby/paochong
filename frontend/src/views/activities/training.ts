import type {Activity} from '../../types/activity';
import type {CorosDetail} from '../../api/coros-detail';

export interface TrainingTag {kind:'type'|'focus';label:string;english?:string}
const labels:[RegExp,string][]=[
 [/(?:长距离(?:慢)?跑|长距离训练|\blong(?:\s+slow\s+distance|\s*run)\b|\b(?:LSD|LDS)\b)/i,'长距离跑'],
 [/(?:节奏跑|\btempo(?:\s*run)?\b)/i,'节奏跑'],
 [/(?:放松跑|轻松跑|\beasy(?:\s*run)?\b)/i,'放松跑'],
 [/(?:恢复跑|\brecovery(?:\s*run)?\b)/i,'恢复跑'],
 [/(?:间歇跑|\binterval(?:\s*run|\s*training)?s?\b)/i,'间歇跑'],
 [/(?:比赛跑|\brace(?:\s*run)?\b)/i,'比赛跑'],
 [/(?:渐进跑|\bprogression(?:\s*run)?\b)/i,'渐进跑'],
 [/(?:法特莱克|\bfartlek\b)/i,'法特莱克'],
];
function recognized(value:string):string|undefined{return labels.find(([pattern])=>pattern.test(value))?.[1];}
const typeEnglish:Record<string,string>={'长距离跑':'LSD','节奏跑':'Tempo','放松跑':'Easy','恢复跑':'Recovery','间歇跑':'Intervals','比赛跑':'Race','渐进跑':'Progression','法特莱克':'Fartlek','基础':'Base'};
function typeTag(value:string):TrainingTag{const label=recognized(value)??(/^(?:base|aerobic base)$/i.test(value)?'基础':value);return {kind:'type',label,english:typeEnglish[label]};}
export function recordTraining(record:Activity):TrainingTag|undefined {
 if(!['OUTDOOR_RUN','INDOOR_RUN','TRAIL_RUN'].includes(record.sportType))return undefined;
 // Use explicitly named sessions, not pace/distance thresholds to guess training intent.
 const name=recognized(record.activityName);if(name)return typeTag(name);
 const explicit=record.notes?.match(/(?:^|\n)\s*(?:训练类型|跑步类型|workout type|training type)\s*[:：]\s*([^\n]+)/i)?.[1];
 const label=explicit&&recognized(explicit);return label?typeTag(label):undefined;
}
export function detailTraining(detail:CorosDetail):TrainingTag|undefined {
 const fields=detail.fields.filter(field=>field.key.startsWith('getActivityDetail')&&!/lap|samples|splits/i.test(field.key));
 const candidates=fields.filter(field=>/^(?:training\s*type|workout\s*type|run\s*type|训练类型|跑步类型)$/i.test(field.label)||/\.(?:trainingType|workoutType|runType)(?:\.(?:label|name|value))?$/i.test(field.key));
 for(const field of candidates){const value=field.value.trim();if(!value||/^\d+$/.test(value)||/^[{[]/.test(value)||/^(?:unknown|n\/a|none|null|未知|未标注|outdoor[_ ]?(?:run|running)|indoor[_ ]?(?:run|running)|trail[_ ]?run|running|run)$/i.test(value))continue;return typeTag(value.slice(0,32));}
 return undefined;
}
export function detailFocus(detail:CorosDetail):TrainingTag|undefined {
 const field=detail.fields.find(item=>item.key.startsWith('getActivityDetail')&&(/^(?:training\s*focus|训练重点)$/i.test(item.label)||/\.trainingFocus(?:\.(?:label|name|value))?$/i.test(item.key)));
 if(!field?.value.trim()||/^(?:unknown|n\/a|none|null|未知)$/i.test(field.value.trim()))return undefined;
 const value=field.value.trim();const key=value.toLowerCase().replace('₂','2').replace(/[_-]/g,' ').replace(/\s+/g,' ');
 const translations:Record<string,[string,string]>={'base':['基础','Base'],'aerobic base':['基础','Aerobic Base'],'recovery':['恢复','Recovery'],'vo2 max':['最大摄氧量训练','VO₂max'],'vo2max':['最大摄氧量训练','VO₂max'],'threshold':['乳酸阈值','Threshold'],'aerobic endurance':['有氧耐力','Aerobic Endurance'],'aerobic power':['有氧能力','Aerobic Power'],'anaerobic endurance':['无氧耐力','Anaerobic Endurance'],'anaerobic power':['无氧能力','Anaerobic Power'],'speed':['速度','Speed'],'tempo':['节奏','Tempo'],'easy':['轻松','Easy'],'endurance':['耐力','Endurance']};
 const translated=translations[key];return {kind:'focus',label:translated?.[0]??value.slice(0,32),english:translated?.[1]};
}
