package com.running.studio.admin.settings;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.running.studio.common.ApiException;
import org.springframework.stereotype.Service;
import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.*;
import java.util.concurrent.Semaphore;

/** Official fixed-host JS API proxy. The security code never goes to the browser. */
@Service
public class AmapGateway {
    public record Reply(byte[] body,String contentType) {}
    public record Verification(boolean reachable,boolean authorized,String message) {}
    private final MapSettingsService settings;private final ObjectMapper json;
    private final HttpClient client=HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(8)).followRedirects(HttpClient.Redirect.NEVER).build();
    private final Semaphore slots=new Semaphore(8);
    public AmapGateway(MapSettingsService settings,ObjectMapper json){this.settings=settings;this.json=json;}
    public Reply proxy(String path,Map<String,String[]> incoming){var credentials=settings.credentials();return exchange(path,incoming,credentials);}
    private Reply exchange(String path,Map<String,String[]> incoming,MapSettingsService.Credentials credentials){
        if(path==null||!path.matches("/v[345]/[A-Za-z0-9/_-]{1,160}")||path.contains("//"))throw new ApiException(400,"地图代理路径不支持");
        String host=path.startsWith("/v4/map/styles")?"webapi.amap.com":"restapi.amap.com";
        Map<String,String> query=new LinkedHashMap<>();int length=0;
        for(var item:incoming.entrySet()){String key=item.getKey();if(Set.of("key","jscode","securityJsCode").contains(key))continue;if(!key.matches("[A-Za-z0-9_-]{1,64}")||item.getValue().length!=1)throw new ApiException(400,"地图参数不合法");String value=item.getValue()[0];length+=value.length();if(length>12000)throw new ApiException(400,"地图参数过长");if(key.equals("callback")&&!value.matches("[A-Za-z_$][A-Za-z0-9_$.]{0,128}"))throw new ApiException(400,"地图回调不合法");query.put(key,value);}
        query.put("key",credentials.key());query.put("jscode",credentials.security());
        String encoded=query.entrySet().stream().map(item->URLEncoder.encode(item.getKey(),StandardCharsets.UTF_8)+"="+URLEncoder.encode(item.getValue(),StandardCharsets.UTF_8)).collect(java.util.stream.Collectors.joining("&"));
        if(!slots.tryAcquire())throw new ApiException(429,"地图服务繁忙，请稍后重试");
        try{var request=HttpRequest.newBuilder(URI.create("https://"+host+path+"?"+encoded)).timeout(Duration.ofSeconds(15)).header("User-Agent","Paochong-AMap/0.8").GET().build();var response=client.send(request,HttpResponse.BodyHandlers.ofInputStream());byte[] bytes;try(var input=response.body()){bytes=input.readNBytes(2*1024*1024+1);}if(response.statusCode()!=200||bytes.length>2*1024*1024)throw new ApiException(502,"高德地图服务暂时不可用");String type=response.headers().firstValue("content-type").orElse("application/json;charset=UTF-8");if(!type.startsWith("application/json")&&!type.startsWith("application/javascript")&&!type.startsWith("text/javascript")&&!type.startsWith("application/octet-stream"))type="application/json;charset=UTF-8";redact(bytes,credentials.security());return new Reply(bytes,type);
        }catch(ApiException error){throw error;}catch(InterruptedException error){Thread.currentThread().interrupt();throw new ApiException(503,"地图请求已中断");}catch(Exception error){throw new ApiException(503,"无法连接高德地图，请检查后端网络");}finally{slots.release();}
    }
    // Some vendor error responses echo sec_code. Never forward that credential to a client.
    private void redact(byte[] body,String security){for(String value:List.of(security,security.toLowerCase(Locale.ROOT),security.toUpperCase(Locale.ROOT))){byte[] secret=value.getBytes(StandardCharsets.UTF_8);for(int at=0;at<=body.length-secret.length;at++){boolean match=true;for(int n=0;n<secret.length;n++)if(body[at+n]!=secret[n]){match=false;break;}if(match){Arrays.fill(body,at,at+secret.length,(byte)'*');at+=secret.length-1;}}}}
    public Verification verify(){try{var reply=proxy("/v4/map/styles2",Map.of("styleid",new String[]{"normal"},"s",new String[]{"rsv3"}));var node=json.readTree(reply.body());boolean ok=node.path("status").asText().equals("1")||node.path("errcode").asInt(-1)==0;String info=node.path("info").asText(node.path("errmsg").asText(""));return new Verification(true,ok,ok?"高德 JS API 地图样式接口检查通过；真实轨迹显示请在运动记录页面确认":info.isBlank()?"高德已响应，授权未确认，请检查 Web Key、安全密钥及域名白名单":"高德返回："+info);}catch(ApiException error){return new Verification(false,false,error.getMessage());}catch(Exception error){return new Verification(true,false,"高德已响应，但返回格式未能确认授权");}}
}
