package com.running.studio.activity.route;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.running.studio.activity.entity.RunningActivity;
import com.running.studio.activity.service.ActivityService;
import com.running.studio.admin.PlatformPolicyService;
import com.running.studio.common.ApiException;
import com.running.studio.config.StudioProperties;
import com.running.studio.integration.coros.*;
import com.running.studio.security.LocalAccountService;
import org.springframework.stereotype.Service;
import java.io.InputStream;
import java.net.*;
import java.nio.file.*;
import java.time.*;
import java.time.format.DateTimeFormatter;
import java.util.*;
import java.util.concurrent.*;
import java.util.regex.Pattern;
import java.util.zip.*;

@Service
public class ActivityRouteService {
    public record View(String status,String message,String coordinateSystem,List<List<FitRouteParser.Point>> segments,int pointCount,Instant fetchedAt,Instant retryAfter) {}
    public record Samples(String status,String message,String source,List<FitRouteParser.Sample> samples,int originalCount,Double bestPaceSeconds,Integer maxHeartRate,Instant fetchedAt,Integer cacheVersion,List<FitRouteParser.Lap> laps,Map<String,Double> summary) {}
    private static final int MAX_FILE=20*1024*1024;
    private final ActivityService activities;private final LocalAccountService accounts;private final PlatformPolicyService platforms;private final ObjectMapper json;private final Path root;
    private final ActivityRouteRepository repository;private final CorosService coros;private final CorosRepository snapshots;private final CorosFitLinks links;private final FitRouteParser parser=new FitRouteParser();
    private final Map<Long,Object> locks=new ConcurrentHashMap<>();
    public ActivityRouteService(ActivityService activities,LocalAccountService accounts,PlatformPolicyService platforms,ObjectMapper json,StudioProperties properties,ActivityRouteRepository repository,CorosService coros,CorosRepository snapshots,CorosFitLinks links){this.activities=activities;this.accounts=accounts;this.platforms=platforms;this.json=json;this.repository=repository;this.coros=coros;this.snapshots=snapshots;this.links=links;root=properties.dataDirectory().toAbsolutePath().normalize().resolve("activity-routes");}
    /** UI reads only persisted data; never invokes a provider or parses a file here. */
    public View get(Long user,Long id){var record=activities.owned(user,id);repairHuaweiTrainingCampCoordinates(user,record);if(!"COROS".equals(record.getProviderCode())&&!"GARMIN".equals(record.getProviderCode())&&!"HUAWEI".equals(record.getProviderCode())&&!"FIT_FILE".equals(record.getProviderCode()))return state("NOT_SUPPORTED","此来源尚未提供轨迹同步",null);View saved=repository.get(user,id);return saved==null?state("NOT_FETCHED","轨迹由设备同步任务自动补齐",null):saved;}
    public Path original(Long user,Long id){activities.owned(user,id);for(String ext:List.of(".fit",".tcx",".gpx")){Path path=directory(user).resolve(id+ext);if(Files.isRegularFile(path))return path;}throw new ApiException(404,"原始轨迹文件尚未同步到本地");}
    public boolean hasOriginal(Long user,Long id){for(String ext:List.of(".fit",".tcx",".gpx"))if(Files.isRegularFile(directory(user).resolve(id+ext)))return true;return false;}
    public boolean hasFitOriginal(Long user,Long id){return Files.isRegularFile(directory(user).resolve(id+".fit"));}
    public Samples samples(Long user,Long id){var row=activities.owned(user,id);repairHuaweiTrainingCampCoordinates(user,row);if(!"COROS".equals(row.getProviderCode())&&!"GARMIN".equals(row.getProviderCode())&&!"HUAWEI".equals(row.getProviderCode())&&!"FIT_FILE".equals(row.getProviderCode()))return new Samples("NOT_SUPPORTED","此来源未提供FIT采样","FIT",List.of(),0,null,null,null,6,List.of(),Map.of());Path path=directory(user).resolve(id+".samples.json");if(!Files.isRegularFile(path))return new Samples("NOT_FETCHED",hasOriginal(user,id)?"已保存原始轨迹文件，后台将补齐采样缓存":"尚未同步采样，可先查看基础指标与分圈","FIT",List.of(),0,null,null,null,6,List.of(),Map.of());try{if(Files.size(path)>2*1024*1024)throw new IllegalArgumentException();Samples cached=json.readValue(Files.readAllBytes(path),Samples.class);
        // Older caches predate session summaries; reparse the local FIT once without a cloud request.
        if((cached.cacheVersion()==null||cached.cacheVersion()<6)&&hasFitOriginal(user,id)){synchronized(locks.computeIfAbsent(id,key->new Object())){Path fit=directory(user).resolve(id+".fit");if(Files.size(fit)<=MAX_FILE){byte[] bytes=Files.readAllBytes(fit);persist(user,row,bytes,parser.parse(bytes));return json.readValue(Files.readAllBytes(path),Samples.class);}}}
        return cached;}catch(ApiException e){throw e;}catch(Exception e){throw new ApiException(503,"采样缓存暂时无法读取，请稍后重试");}}
    /** Best pace at the 1st percentile: a single GPS spike must not become
     *  the headline "best instant pace" (Mi Fitness GPX showed 3'33"/km in a
     *  6'55"/km run). */
    static Double bestPace(List<FitRouteParser.Sample> samples){
        var paces=samples.stream().map(FitRouteParser.Sample::paceSeconds)
            .filter(Objects::nonNull).filter(v->v>0&&v<=1200).sorted().toList();
        if(paces.isEmpty())return null;
        return paces.get(Math.min(paces.size()-1,Math.max(0,(int)Math.floor(paces.size()*0.01))));
    }
    private boolean complete(View value){return value!=null&&List.of("AVAILABLE","NO_GPS","NOT_SUPPORTED").contains(value.status());}
    private View state(String status,String message,Instant retry){return new View(status,message,"WGS84",List.of(),0,Instant.now(),retry);}
    private Path directory(Long user){if(user==null||user<=0)throw new ApiException(400,"用户不合法");return root.resolve(user.toString());}
    private View save(Long user,Long id,View value){repository.save(user,id,value);return value;}
    private View persist(Long user,RunningActivity row,byte[] bytes,FitRouteParser.Route route)throws Exception{activities.owned(user,row.getId());Files.createDirectories(directory(user));atomic(directory(user).resolve(row.getId()+".fit"),bytes);return persistRoute(user,row.getId(),route,"FIT","本次运动的FIT原始采样","设备同步的官方FIT轨迹");}
    private View persistRoute(Long user,Long id,FitRouteParser.Route route,String source,String sampleMessage,String routeMessage)throws Exception{var all=route.samples();List<FitRouteParser.Sample> sampled=all.size()<=4000?all:java.util.stream.IntStream.range(0,4000).mapToObj(i->all.get((int)Math.round(i*(all.size()-1)/3999.0))).toList();Double best=bestPace(all);Integer max=all.stream().map(FitRouteParser.Sample::heartRate).filter(Objects::nonNull).max(Integer::compare).orElse(null);atomic(directory(user).resolve(id+".samples.json"),json.writeValueAsBytes(new Samples(all.isEmpty()?"NO_SAMPLES":"AVAILABLE",all.isEmpty()?source+"未提供记录采样":sampleMessage,source,sampled,all.size(),best,max,Instant.now(),6,route.laps(),route.summary())));return save(user,id,new View(route.pointCount()==0?"NO_GPS":"AVAILABLE",route.pointCount()==0?"此运动没有GPS轨迹":routeMessage,"WGS84",route.segments(),route.pointCount(),Instant.now(),null));}
    /** 手动导入（FIT/TCX/GPX）：保存原文件与轨迹/采样/分圈缓存，详情与列表轨迹与同步记录同等可用。 */
    public void persistImported(Long user,Long id,byte[] bytes,String format,FitRouteParser.Route route){synchronized(locks.computeIfAbsent(id,key->new Object())){try{activities.owned(user,id);Files.createDirectories(directory(user));String ext="."+format.toLowerCase(Locale.ROOT);atomic(directory(user).resolve(id+ext),bytes);persistRoute(user,id,route,format,"本次运动的手动导入采样","手动导入的轨迹");}catch(ApiException e){throw e;}catch(Exception e){throw new ApiException(502,"导入轨迹保存失败");}}}
    private View local(Long user,Long id)throws Exception{View saved=repository.get(user,id);Path fit=directory(user).resolve(id+".fit");if(complete(saved)&&(!Files.isRegularFile(fit)||Files.isRegularFile(directory(user).resolve(id+".samples.json"))))return saved;if(Files.isRegularFile(fit)){if(Files.size(fit)>MAX_FILE)throw new IllegalArgumentException("FIT文件过大");byte[] bytes=Files.readAllBytes(fit);return persist(user,activities.owned(user,id),bytes,parser.parse(bytes));}
        Path legacy=directory(user).resolve(id+".json");if(Files.isRegularFile(legacy)&&Files.size(legacy)<2*1024*1024){View value=json.readValue(Files.readAllBytes(legacy),View.class);if(complete(value))return save(user,id,value);}return null;
    }
    /** 存量纠正：修复前训练营轨迹以 GCJ-02 原样入库并标 WGS84，前端再转一次偏移几百米。
     *  旧缓存（cacheVersion<7 且来源华为训练营）读时把采样与轨迹坐标反转回 WGS84 并升版本，只执行一次。 */
    private void repairHuaweiTrainingCampCoordinates(Long user,RunningActivity row){
        if(!"HUAWEI".equals(row.getProviderCode()))return;
        Path path=directory(user).resolve(row.getId()+".samples.json");
        if(!Files.isRegularFile(path))return;
        synchronized(locks.computeIfAbsent(row.getId(),key->new Object())){try{
            Samples cached=json.readValue(Files.readAllBytes(path),Samples.class);
            if(!"华为训练营".equals(cached.source())||(cached.cacheVersion()!=null&&cached.cacheVersion()>=7))return;
            var fixed=cached.samples().stream().map(x->{
                if(x.latitude()==null||x.longitude()==null)return x;
                double[] w=Coordinates.gcj02ToWgs84(x.latitude(),x.longitude());
                return new FitRouteParser.Sample(x.timestamp(),x.distanceM(),x.paceSeconds(),x.heartRate(),x.cadence(),x.altitudeM(),w[0],w[1],x.powerW(),x.stanceTimeMs());
            }).toList();
            atomic(path,json.writeValueAsBytes(new Samples(cached.status(),cached.message(),cached.source(),fixed,cached.originalCount(),cached.bestPaceSeconds(),cached.maxHeartRate(),cached.fetchedAt(),7,cached.laps(),cached.summary())));
            View view=repository.get(user,row.getId());
            if(view!=null&&!view.segments().isEmpty()){
                var segments=view.segments().stream().map(seg->seg.stream().map(pt->{double[] w=Coordinates.gcj02ToWgs84(pt.latitude(),pt.longitude());return new FitRouteParser.Point(w[0],w[1]);}).toList()).toList();
                save(user,row.getId(),new View(view.status(),view.message(),"WGS84",segments,view.pointCount(),view.fetchedAt(),view.retryAfter()));
            }
        }catch(Exception ignored){/* 纠正失败不阻断读取，下次再试 */}}
    }
    /** 非 FIT 来源（华为分钟分段）同步后调用：保存采样/分圈缓存与轨迹（无 GPS 时明确 NO_GPS）。 */
    public void persistExternal(Long user,Long id,String source,List<FitRouteParser.Sample> samples,List<FitRouteParser.Lap> laps,Map<String,Double> summary,String noGpsMessage){
        synchronized(locks.computeIfAbsent(id,key->new Object())){try{
            activities.owned(user,id);Files.createDirectories(directory(user));
            Double best=bestPace(samples);
            Integer max=samples.stream().map(FitRouteParser.Sample::heartRate).filter(Objects::nonNull).max(Integer::compare).orElse(null);
            atomic(directory(user).resolve(id+".samples.json"),json.writeValueAsBytes(new Samples(samples.isEmpty()?"NO_SAMPLES":"AVAILABLE",samples.isEmpty()?"来源未提供采样":source+"分钟分段采样",source,samples,samples.size(),best,max,Instant.now(),7,laps,summary)));
            List<FitRouteParser.Point> points=samples.stream().filter(x->x.latitude()!=null&&x.longitude()!=null&&Math.abs(x.latitude())<=90&&Math.abs(x.longitude())<=180&&(x.latitude()!=0||x.longitude()!=0)).map(x->new FitRouteParser.Point(x.latitude(),x.longitude())).toList();
            save(user,id,new View(points.size()<2?"NO_GPS":"AVAILABLE",points.size()<2?noGpsMessage:source+"同步的GPS轨迹","WGS84",points.size()<2?List.of():List.of(points),points.size(),Instant.now(),null));
        }catch(ApiException e){throw e;}catch(Exception e){throw new ApiException(502,"采样缓存保存失败");}}}
    /** 佳明等来源同步到 FIT 后调用：解析并保存轨迹/采样/分圈缓存。 */
    public void persistFit(Long user,Long id,byte[] bytes){synchronized(locks.computeIfAbsent(id,key->new Object())){try{persist(user,activities.owned(user,id),bytes,parser.parse(bytes));}catch(ApiException e){throw e;}catch(Exception e){throw new ApiException(502,"FIT 解析失败");}}}
    /** Reuse a saved original and repair missing or old caches before downloading another copy. */
    public boolean restoreLocalFit(Long user,Long id){activities.owned(user,id);synchronized(locks.computeIfAbsent(id,key->new Object())){try{if(!hasFitOriginal(user,id))return false;local(user,id);samples(user,id);return true;}catch(ApiException e){throw e;}catch(Exception e){throw new ApiException(502,"本地FIT缓存补齐失败");}}}
    public void backfill(Long user,Long device){long after=0;while(true){var ids=repository.savedIds(user,device,after);if(ids.isEmpty())return;for(Long id:ids){after=id;try{local(user,id);}catch(Exception ignored){/* Background queue retries; no cloud requests during local migration. */}}}}
    private void allowed(Long user){if(!accounts.canSync(user))throw new ApiException(403,"当前账号未开放设备同步权限");platforms.requireEnabled("COROS");}
    private View failed(Long user,Long id,Exception error){if(error instanceof InterruptedException)Thread.currentThread().interrupt();if(error instanceof ApiException api&&api.getStatus()==409&&api.getMessage().startsWith("当前授权未提供工具"))return save(user,id,state("NOT_SUPPORTED","当前高驰授权未提供FIT轨迹工具",null));boolean limited=error instanceof ApiException api&&api.getStatus()==429;String message=limited?"高驰官方限流或文件额度暂不可用，系统稍后自动续取":error instanceof ApiException?error.getMessage():error instanceof IllegalArgumentException?error.getMessage():"轨迹同步暂未完成，系统稍后重试";return save(user,id,state(limited?"RATE_LIMITED":"UNAVAILABLE",message,Instant.now().plusSeconds(limited?3600:900)));}
    public View synchronize(Long user,Long id){activities.owned(user,id);synchronized(locks.computeIfAbsent(id,key->new Object())){try{View cached=local(user,id);if(cached!=null)return cached;View saved=repository.get(user,id);if(saved!=null&&saved.retryAfter()!=null&&saved.retryAfter().isAfter(Instant.now()))return saved;allowed(user);var row=activities.owned(user,id);if(row.getDeviceConfigId()==null||row.getExternalSportType()==null)return save(user,id,state("UNAVAILABLE","来源元数据待设备同步补齐",Instant.now().plusSeconds(900)));
        var raw=coros.invoke(user,row.getDeviceConfigId(),"queryActivityFitFileDownloadUrls",Map.of("labelId",row.getExternalActivityId(),"sportType",row.getExternalSportType()));var files=links.parse(raw);if(files.isEmpty())throw new ApiException(502,"官方暂未返回FIT文件，系统稍后重试");byte[] bytes=unpack(download(files.get(0).uri()));return persist(user,row,bytes,parser.parse(bytes));
    }catch(Exception error){return failed(user,id,error);}}}
    private RunningActivity match(CorosFitLinks.Link link,FitRouteParser.Route route,List<RunningActivity> rows){List<RunningActivity> matches=new ArrayList<>();for(var row:rows){if(link.labelId()!=null){if(link.labelId().equals(row.getExternalActivityId()))matches.add(row);continue;}if(link.filename()!=null&&Pattern.compile("(^|[^A-Za-z0-9])"+Pattern.quote(row.getExternalActivityId())+"([^A-Za-z0-9]|$)").matcher(link.filename()).find())matches.add(row);}
        if(matches.size()==1)return matches.get(0);if(!matches.isEmpty()||link.labelId()!=null||route==null||route.startedAt()==null)return null;
        for(var row:rows){Instant start=row.getStartTime().toInstant(ZoneOffset.UTC);if(Math.abs(Duration.between(start,route.startedAt()).getSeconds())>90)continue;if(row.getDurationS()!=null&&route.endedAt()!=null&&route.endedAt().isAfter(start.plusSeconds(row.getDurationS()+180L)))continue;matches.add(row);}return matches.size()==1?matches.get(0):null;
    }
    /** Official date-range FIT batches: only uniquely matched files are assigned to an activity. */
    public void synchronizeBatch(Long user,Long device,List<Long> ids,ExecutorService io){if(ids.isEmpty())return;Instant blocked=repository.blockedUntil(user,device);if(blocked!=null&&blocked.isAfter(Instant.now()))return;List<RunningActivity> missing=new ArrayList<>();for(Long id:ids){try{if(local(user,id)==null)missing.add(activities.owned(user,id));}catch(Exception error){failed(user,id,error);}}if(missing.isEmpty())return;
        if(missing.size()>1){try{allowed(user);ZoneId zone=ZoneId.of("Asia/Shanghai");LocalDate end=missing.get(0).getStartTime().toInstant(ZoneOffset.UTC).atZone(zone).toLocalDate(),start=end.minusDays(29);LocalDate oldest=missing.stream().map(row->row.getStartTime().toInstant(ZoneOffset.UTC).atZone(zone).toLocalDate()).min(LocalDate::compareTo).orElse(end);if(oldest.isAfter(start))start=oldest;
            var args=Map.<String,Object>of("startDate",start.format(DateTimeFormatter.BASIC_ISO_DATE),"endDate",end.format(DateTimeFormatter.BASIC_ISO_DATE),"limit",10);var raw=coros.invoke(user,device,"queryActivityFitFileDownloadUrls",args);snapshots.snapshot(UUID.randomUUID().toString(),user,device,"queryActivityFitFileDownloadUrls",json.writeValueAsString(args),json.writeValueAsString(raw));
            List<RunningActivity> candidates=new ArrayList<>();for(Long id:repository.between(user,device,start.atStartOfDay(zone).toInstant(),end.plusDays(1).atStartOfDay(zone).toInstant()))candidates.add(activities.owned(user,id));
            List<Future<?>> futures=new ArrayList<>();for(var file:links.parse(raw))futures.add(io.submit(()->{try{var known=match(file,null,candidates);if(known!=null&&complete(repository.get(user,known.getId())))return;byte[] bytes=unpack(download(file.uri()));var parsed=parser.parse(bytes);var row=known!=null?known:match(file,parsed,candidates);if(row==null)return;synchronized(locks.computeIfAbsent(row.getId(),key->new Object())){if(!complete(repository.get(user,row.getId())))persist(user,row,bytes,parsed);}}catch(Exception error){if(error instanceof ApiException api&&api.getStatus()==429)failed(user,ids.get(0),error);}}));for(Future<?> future:futures)future.get();
        }catch(Exception error){if(error instanceof ApiException api&&api.getStatus()==429){failed(user,ids.get(0),error);return;}/* Unsupported/ambiguous batch responses fall back to activity IDs. */}}
        blocked=repository.blockedUntil(user,device);if(blocked!=null&&blocked.isAfter(Instant.now()))return;
        List<Future<?>> pending=new ArrayList<>();for(var row:missing)if(!complete(repository.get(user,row.getId())))pending.add(io.submit(()->synchronize(user,row.getId())));for(Future<?> future:pending)try{future.get();}catch(InterruptedException error){Thread.currentThread().interrupt();return;}catch(Exception ignored){}
    }
    private void atomic(Path target,byte[] bytes)throws java.io.IOException{Path temp=target.resolveSibling(target.getFileName()+"."+UUID.randomUUID()+".tmp");try{Files.write(temp,bytes,StandardOpenOption.CREATE_NEW);try{Files.move(temp,target,StandardCopyOption.ATOMIC_MOVE,StandardCopyOption.REPLACE_EXISTING);}catch(AtomicMoveNotSupportedException ignored){Files.move(temp,target,StandardCopyOption.REPLACE_EXISTING);}}finally{Files.deleteIfExists(temp);}}
    private byte[] download(URI uri)throws Exception {
        for(int redirect=0;redirect<4;redirect++){
            validate(uri);HttpURLConnection connection=(HttpURLConnection)uri.toURL().openConnection();connection.setConnectTimeout(8000);connection.setReadTimeout(15000);connection.setInstanceFollowRedirects(false);connection.setRequestProperty("Accept","application/octet-stream");connection.setRequestProperty("User-Agent","Paochong-ActivityRoute/0.8");
            try{
                int status=connection.getResponseCode();
                if(List.of(301,302,303,307,308).contains(status)){String location=connection.getHeaderField("Location");if(location==null)throw new IllegalArgumentException("FIT 下载重定向无效");uri=uri.resolve(location);continue;}
                if(status==429)throw new ApiException(429,"高驰官方暂时限流，系统稍后续取");
                if(status!=200)throw new ApiException(502,"官方 FIT 文件下载暂时失败，请稍后重试");
                if(connection.getContentLengthLong()>MAX_FILE)throw new IllegalArgumentException("FIT 文件超过20MB");
                try(InputStream stream=connection.getInputStream()){byte[] bytes=stream.readNBytes(MAX_FILE+1);if(bytes.length>MAX_FILE)throw new IllegalArgumentException("FIT 文件超过20MB");return bytes;}
            }finally{connection.disconnect();}
        }throw new IllegalArgumentException("FIT 下载重定向过多");
    }
    private void validate(URI uri)throws Exception{if(!"https".equalsIgnoreCase(uri.getScheme())||uri.getHost()==null||uri.getUserInfo()!=null||uri.getPort()!=-1&&uri.getPort()!=443)throw new IllegalArgumentException("官方 FIT 链接格式不支持");for(InetAddress ip:InetAddress.getAllByName(uri.getHost())){byte[] address=ip.getAddress();boolean reserved=ip.isAnyLocalAddress()||ip.isLoopbackAddress()||ip.isLinkLocalAddress()||ip.isSiteLocalAddress()||ip.isMulticastAddress();if(address.length==4){int a=address[0]&255,b=address[1]&255;reserved|=a==0||a>=224||a==100&&b>=64&&b<=127||a==169&&b==254||a==198&&(b==18||b==19);}else reserved|=(address[0]&0xfe)==0xfc;if(reserved)throw new IllegalArgumentException("FIT 链接不能指向本地网络");}}
    private byte[] unpack(byte[] bytes)throws Exception{if(bytes.length>=2&&bytes[0]=='P'&&bytes[1]=='K'){try(ZipInputStream zip=new ZipInputStream(new java.io.ByteArrayInputStream(bytes))){for(int n=0;n<32;n++){var entry=zip.getNextEntry();if(entry==null)break;byte[] part=zip.readNBytes(MAX_FILE+1);if(part.length>MAX_FILE)throw new IllegalArgumentException("FIT 压缩文件过大");if(!entry.isDirectory()&&entry.getName().toLowerCase(Locale.ROOT).endsWith(".fit"))return part;}}throw new IllegalArgumentException("压缩文件没有 FIT 数据");}if(bytes.length>=2&&(bytes[0]&255)==31&&(bytes[1]&255)==139){try(InputStream gzip=new GZIPInputStream(new java.io.ByteArrayInputStream(bytes))){byte[] part=gzip.readNBytes(MAX_FILE+1);if(part.length>MAX_FILE)throw new IllegalArgumentException("FIT 压缩文件过大");return part;}}return bytes;}
}
