import {get} from './client';

export interface HeartRateZone{number:number;name:string;minHeartRate:number|null;maxHeartRate:number|null;lowerRatio:number|null;upperRatio:number|null;seconds:number;percent:number}
export interface HeartRateZoneSet{zoneCount:number;zones:HeartRateZone[]}
export interface HeartRateZones{
  available:boolean;message:string|null;model:'LTHR'|'HRR'|'HRMAX'|'NONE';modelLabel:string;
  age:number|null;maxHeartRate:number|null;restingHeartRate:number|null;lactateThresholdHeartRate:number|null;
  source:string|null;confidence:string;validSeconds:number;excludedSeconds:number;sets:HeartRateZoneSet[];
}
export const heartRateZoneApi={
  forActivity:(activityId:string)=>get<HeartRateZones>('/activities/'+encodeURIComponent(activityId)+'/heart-rate-zones'),
};
