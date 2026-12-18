package com.running.studio.activity.route;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.time.Instant;
import java.util.Map;
import java.util.LinkedHashMap;

/** Reads standard FIT records, laps and session metrics. Coordinates are WGS84 semicircles. */
public final class FitRouteParser {
    public record Point(double latitude, double longitude) {}
    public record Sample(Instant timestamp,Double distanceM,Double paceSeconds,Integer heartRate,Integer cadence,Double altitudeM,Double latitude,Double longitude,Integer powerW,Double stanceTimeMs) {}
    /** FIT lap (global 19). intensity: 0 active,1 rest,2 warmup,3 cooldown,4 recovery,5 interval. */
    public record Lap(int index,Instant startTime,Instant endTime,Double distanceM,Double seconds,Integer intensity,Integer avgHeartRate,Integer maxHeartRate,Integer avgCadence,Double avgPowerW,Double totalAscentM,Double totalDescentM) {}
    public record Route(List<List<Point>> segments, int pointCount,Instant startedAt,Instant endedAt,List<Sample> samples,List<Lap> laps,Map<String,Double> summary) {
        public Route(List<List<Point>> segments,int pointCount,Instant startedAt,Instant endedAt){this(segments,pointCount,startedAt,endedAt,List.of(),List.of(),Map.of());}
        public Route(List<List<Point>> segments,int pointCount,Instant startedAt,Instant endedAt,List<Sample> samples){this(segments,pointCount,startedAt,endedAt,samples,List.of(),Map.of());}
    }
    private record Field(int number, int size, int type) {}
    private record Definition(boolean bigEndian, int global, List<Field> fields, int developerBytes) {}
    private static final int[] CRC_TABLE={0x0000,0xCC01,0xD801,0x1400,0xF001,0x3C00,0x2800,0xE401,0xA001,0x6C00,0x7800,0xB401,0x5000,0x9C01,0x8801,0x4400};

    public Route parse(byte[] bytes) {
        if(bytes.length<14)throw invalid("文件过短");
        int header=bytes[0]&255;
        if(header!=12&&header!=14)throw invalid("文件头不支持");
        if(!new String(bytes,8,4,StandardCharsets.US_ASCII).equals(".FIT"))throw invalid("不是 FIT 文件");
        long length=unsigned(bytes,4,4,false);long endLong=header+length;
        if(endLong+2!=bytes.length)throw invalid("文件长度不完整");
        int end=(int)endLong;
        if(header==14&&unsigned(bytes,12,2,false)!=0&&crc(bytes,12)!=unsigned(bytes,12,2,false))throw invalid("文件头校验失败");
        if(crc(bytes,end)!=unsigned(bytes,end,2,false))throw invalid("文件校验失败");
        Definition[] definitions=new Definition[16];
        List<List<Point>> segments=new ArrayList<>();List<Point> segment=new ArrayList<>();
        List<Sample> samples=new ArrayList<>();List<Lap> laps=new ArrayList<>();Double previousDistance=null;long previousSampleTime=-1;
        Map<String,Double> summary=new LinkedHashMap<>();int sessions=0;
        int cursor=header,count=0;long lastTimestamp=-1,previousGpsTimestamp=-1,sessionStart=-1,firstRecord=-1,lastRecord=-1;boolean gap=false;
        while(cursor<end) {
            int message=bytes[cursor++]&255;boolean compressed=(message&128)!=0;
            int local=compressed?(message>>5)&3:message&15;
            if(!compressed&&(message&64)!=0) {
                require(cursor,5,end);int architecture=bytes[cursor+1]&255;if(architecture>1)throw invalid("字节序不支持");
                boolean big=architecture==1;int global=(int)unsigned(bytes,cursor+2,2,big);int fields=bytes[cursor+4]&255;cursor+=5;
                require(cursor,fields*3,end);List<Field> list=new ArrayList<>();
                for(int i=0;i<fields;i++){list.add(new Field(bytes[cursor]&255,bytes[cursor+1]&255,bytes[cursor+2]&255));cursor+=3;}
                int developer=0;if((message&32)!=0){require(cursor,1,end);int n=bytes[cursor++]&255;require(cursor,n*3,end);for(int i=0;i<n;i++){developer+=bytes[cursor+1]&255;cursor+=3;}}
                definitions[local]=new Definition(big,global,List.copyOf(list),developer);continue;
            }
            Definition def=definitions[local];if(def==null)throw invalid("缺少消息定义");
            Long latitude=null,longitude=null;long timestamp=-1;
            Double distance=null,speed=null,altitude=null;Integer heartRate=null,cadence=null,power=null;Double stance=null;
            long lapStart=-1;Double lapDistance=null,lapSeconds=null,lapElapsed=null,lapPower=null;Integer lapIntensity=null,lapAvgHr=null,lapMaxHr=null,lapAvgCadence=null;Double lapAscent=null,lapDescent=null;
            Map<String,Double> session=new LinkedHashMap<>();Integer sessionSport=null;Double sessionCadence=null,sessionSpeed=null;
            if(compressed){if(lastTimestamp<0||def.fields().isEmpty()||def.fields().get(0).number()!=253||def.fields().get(0).size()!=4||(def.fields().get(0).type()&31)!=6)throw invalid("压缩时间戳定义不完整");int offset=message&31;timestamp=(lastTimestamp&~31L)+offset;if(offset<(lastTimestamp&31))timestamp+=32;}
            for(int i=0;i<def.fields().size();i++) {
                Field field=def.fields().get(i);if(compressed&&i==0)continue;
                require(cursor,field.size(),end);
                if(field.number()==253&&field.size()==4&&(field.type()&31)==6){long value=unsigned(bytes,cursor,4,def.bigEndian());if(value!=0xffffffffL)timestamp=value;}
                if(def.global()==0&&field.number()==1&&field.size()==2){long value=unsigned(bytes,cursor,2,def.bigEndian());if(value!=0xffffL)summary.put("manufacturer",(double)value);}
                if(def.global()==18&&field.number()==2&&field.size()==4&&(field.type()&31)==6){long value=unsigned(bytes,cursor,4,def.bigEndian());if(value!=0xffffffffL&&(sessionStart<0||value<sessionStart))sessionStart=value;}
                if(def.global()==18&&List.of(1,2,4).contains(field.size())&&List.of(0,2,4,6).contains(field.type()&31)){
                    long value=unsigned(bytes,cursor,field.size(),def.bigEndian());long invalid=field.size()==4?0xffffffffL:(1L<<(8*field.size()))-1;
                    if(value!=invalid)switch(field.number()){
                        case 5->{if(field.size()==1)sessionSport=(int)value;}
                        case 8->{if(field.size()==4&&value>0)session.put("durationS",value/1000.0);}
                        case 9->{if(field.size()==4)session.put("distanceM",value/100.0);}
                        case 11->{if(field.size()==2)session.put("calories",(double)value);}
                        case 14->{if(field.size()==2&&sessionSpeed==null&&value>0)sessionSpeed=value/1000.0;}
                        case 124->{if(field.size()==4&&value>0)sessionSpeed=value/1000.0;}
                        case 16->{if(field.size()==1&&value>0)session.put("averageHeartRate",(double)value);}
                        case 17->{if(field.size()==1&&value>0)session.put("maxHeartRate",(double)value);}
                        case 18->{if(field.size()==1&&value>0)sessionCadence=(double)value;}
                        case 20->{if(field.size()==2&&value<=10000)session.put("averagePowerW",(double)value);}
                        case 22->{if(field.size()==2)session.put("totalAscent",(double)value);}
                        case 23->{if(field.size()==2)session.put("totalDescentM",(double)value);}
                        case 24->{if(field.size()==1&&value<=50)session.put("aerobicTrainingEffect",value/10.0);}
                        case 137->{if(field.size()==1&&value<=50)session.put("anaerobicTrainingEffect",value/10.0);}
                        case 91->{if(field.size()==2){double ms=value/10.0;if(ms>=150&&ms<=400)session.put("averageGroundContactTimeMs",ms);}}
                        case 89->{if(field.size()==2&&value>0&&value<=500)session.put("averageVerticalOscillationCm",value/100.0);}
                        case 174->{if(field.size()==2&&value>0)session.put("averageStrideLengthM",value/10000.0);}
                        default->{}
                    }
                }
                if(def.global()==20&&field.size()==4&&(field.type()&31)==5&&(field.number()==0||field.number()==1)) {
                    int value=(int)unsigned(bytes,cursor,4,def.bigEndian());
                    if(value!=Integer.MAX_VALUE){if(field.number()==0)latitude=(long)value;else longitude=(long)value;}
                }
                if(def.global()==20&&List.of(1,2,4).contains(field.size())){
                    long value=unsigned(bytes,cursor,field.size(),def.bigEndian());long invalid=field.size()==4?0xffffffffL:(1L<<(8*field.size()))-1;
                    if(value!=invalid)switch(field.number()){
                        case 3->{if(field.size()==1&&value>0&&value<=300)heartRate=(int)value;}
                        case 4->{if(field.size()==1&&value>0)cadence=(int)value;}
                        case 5->{if(field.size()==4)distance=value/100.0;}
                        case 6->{if(field.size()==2&&speed==null)speed=value/1000.0;}
                        case 73->{if(field.size()==4)speed=value/1000.0;}
                        case 2->{if(field.size()==2&&altitude==null)altitude=value/5.0-500;}
                        case 78->{if(field.size()==4)altitude=value/5.0-500;}
                        case 7->{if(field.size()==2&&value<=10000)power=(int)value;}
                        case 41->{if(field.size()==2){double ms=value/10.0;if(ms>=150&&ms<=400)stance=ms;}} // 39=垂直振幅(mm) 41=触地时间(ms,scale10)
                        default->{}
                    }
                }
                if(def.global()==19&&List.of(1,2,4).contains(field.size())){
                    long value=unsigned(bytes,cursor,field.size(),def.bigEndian());long invalid=field.size()==4?0xffffffffL:(1L<<(8*field.size()))-1;
                    if(value!=invalid)switch(field.number()){
                        case 2->{if(field.size()==4)lapStart=value;}
                        case 8->{if(field.size()==4)lapSeconds=value/1000.0;}
                        case 7->{if(field.size()==4)lapElapsed=value/1000.0;}
                        case 9->{if(field.size()==4)lapDistance=value/100.0;}
                        case 15->{if(field.size()==1&&value>0&&value<=300)lapAvgHr=(int)value;}
                        case 16->{if(field.size()==1&&value>0&&value<=300)lapMaxHr=(int)value;}
                        case 17->{if(field.size()==1&&value>0)lapAvgCadence=(int)value;}
                        case 19->{if(field.size()==2&&value<=10000)lapPower=(double)value;}
                        case 21->{if(field.size()==2)lapAscent=(double)value;}
                        case 22->{if(field.size()==2)lapDescent=(double)value;}
                        case 23->{if(field.size()==1&&value<=20)lapIntensity=(int)value;}
                        default->{}
                    }
                }
                cursor+=field.size();
            }
            require(cursor,def.developerBytes(),end);cursor+=def.developerBytes();if(timestamp>=0)lastTimestamp=timestamp;
            if(def.global()==18){
                sessions++;
                if(sessionSport!=null)session.put("sport",(double)sessionSport);
                if(sessionCadence!=null&&sessionSport!=null){if(sessionSport==1)session.put("averageCadence",sessionCadence*2);else if(sessionSport==2)session.put("averageCadence",sessionCadence);}
                if(sessionSpeed!=null)session.put("deviceAveragePaceSeconds",1000.0/sessionSpeed);
                // A multisport FIT has separate sessions; none is an activity-level summary.
                if(sessions==1)summary.putAll(session);else summary.clear();
            }
            if(def.global()==18&&timestamp>=0)lastRecord=Math.max(lastRecord,timestamp);
            if(def.global()==19&&(lapDistance!=null||lapSeconds!=null||lapElapsed!=null)&&laps.size()<2000)laps.add(new Lap(laps.size()+1,lapStart<0?null:Instant.ofEpochSecond(lapStart+631065600L),timestamp<0?null:Instant.ofEpochSecond(timestamp+631065600L),lapDistance,lapSeconds!=null?lapSeconds:lapElapsed,lapIntensity,lapAvgHr,lapMaxHr,lapAvgCadence,lapPower,lapAscent,lapDescent));
            if(def.global()!=20)continue;if(timestamp>=0){if(firstRecord<0)firstRecord=timestamp;lastRecord=Math.max(lastRecord,timestamp);}
            Double measuredSpeed=speed;
            if(measuredSpeed==null&&distance!=null&&previousDistance!=null&&timestamp>previousSampleTime&&previousSampleTime>=0&&distance>previousDistance)measuredSpeed=(distance-previousDistance)/(timestamp-previousSampleTime);
            Double lat=latitude==null?null:latitude*180.0/2147483648.0,lon=longitude==null?null:longitude*180.0/2147483648.0;
            if(lat!=null&&Math.abs(lat)>90)lat=null;if(lon!=null&&Math.abs(lon)>180)lon=null;
            if(samples.size()>=400000)throw invalid("采样记录过多");
            samples.add(new Sample(timestamp<0?null:Instant.ofEpochSecond(timestamp+631065600L),distance,measuredSpeed!=null&&measuredSpeed>0?1000.0/measuredSpeed:null,heartRate,cadence,altitude,lat,lon,power,stance));
            previousDistance=distance;previousSampleTime=timestamp;
            if(latitude==null||longitude==null){gap=true;continue;}
            if(lat==null||lon==null){gap=true;continue;}
            if((gap||timestamp>=0&&previousGpsTimestamp>=0&&timestamp-previousGpsTimestamp>300)&&!segment.isEmpty()){segments.add(segment);segment=new ArrayList<>();if(segments.size()>256)throw invalid("轨迹分段过多");}
            segment.add(new Point(lat,lon));count++;if(count>400000)throw invalid("轨迹点数过大");gap=false;previousGpsTimestamp=timestamp;
        }
        if(!segment.isEmpty())segments.add(segment);
        List<List<Point>> sampled=new ArrayList<>();
        for(List<Point> points:segments){int limit=Math.max(2,(int)Math.ceil(points.size()*1500.0/Math.max(1,count)));sampled.add(sample(points,limit));}
        long start=sessionStart>=0?sessionStart:firstRecord;
        return new Route(List.copyOf(sampled),count,start<0?null:Instant.ofEpochSecond(start+631065600L),lastRecord<0?null:Instant.ofEpochSecond(lastRecord+631065600L),List.copyOf(samples),List.copyOf(laps),Map.copyOf(summary));
    }
    private List<Point> sample(List<Point> points,int limit){if(points.size()<=limit)return List.copyOf(points);List<Point> result=new ArrayList<>();for(int i=0;i<limit;i++)result.add(points.get((int)Math.round(i*(points.size()-1.0)/(limit-1))));return List.copyOf(result);}
    private static long unsigned(byte[] bytes,int at,int size,boolean big){long value=0;for(int i=0;i<size;i++)value|=(long)(bytes[at+i]&255)<<(8*(big?size-i-1:i));return value;}
    private static void require(int at,int size,int end){if(size<0||at>end-size)throw invalid("消息数据不完整");}
    private static int crc(byte[] bytes,int length){int crc=0;for(int i=0;i<length;i++){int value=bytes[i]&255;crc=(crc>>4)^CRC_TABLE[crc&15]^CRC_TABLE[value&15];crc=(crc>>4)^CRC_TABLE[crc&15]^CRC_TABLE[(value>>4)&15];}return crc;}
    private static IllegalArgumentException invalid(String reason){return new IllegalArgumentException("无法解析 GPS 轨迹："+reason);}
}
