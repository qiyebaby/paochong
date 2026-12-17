package com.running.studio.integration.coros;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.running.studio.common.ApiException;
import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.stream.Collectors;
import org.springframework.stereotype.Component;

@Component
public class CorosHttpTransport implements CorosTransport {
    private static final org.slf4j.Logger LOG=org.slf4j.LoggerFactory.getLogger(CorosHttpTransport.class);
    private final HttpClient client=HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(8)).followRedirects(HttpClient.Redirect.NEVER).build();
    private final ObjectMapper mapper;
    public CorosHttpTransport(ObjectMapper mapper){this.mapper=mapper;}
    public Reply exchange(String method,URI uri,Map<String,String> headers,Object json,Map<String,String> form){
        try{
            var request=HttpRequest.newBuilder(uri).timeout(Duration.ofSeconds(15));headers.forEach(request::header);
            String data="";
            if(json!=null){data=mapper.writeValueAsString(json);request.header("Content-Type","application/json");}
            if(form!=null){data=form.entrySet().stream().map(entry->URLEncoder.encode(entry.getKey(),StandardCharsets.UTF_8)+"="+URLEncoder.encode(entry.getValue(),StandardCharsets.UTF_8)).collect(Collectors.joining("&"));request.header("Content-Type","application/x-www-form-urlencoded");}
            request.method(method,data.isEmpty()?HttpRequest.BodyPublishers.noBody():HttpRequest.BodyPublishers.ofString(data));
            var response=client.send(request.build(),HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
            // Never log URL queries, headers, request bodies or response data containing credentials.
            LOG.info("COROS request method={} host={} endpoint={} status={}",method,uri.getHost(),uri.getPath().startsWith("/api/v1/cli/login-sessions/")?"/api/v1/cli/login-sessions/{session}/claim":uri.getPath(),response.statusCode());
            if(response.body().length()>4_000_000)throw new ApiException(502,"高驰响应过大，请缩小查询范围");
            Map<String,String> resultHeaders=new LinkedHashMap<>();response.headers().firstValue("location").ifPresent(value->resultHeaders.put("Location",value));
            JsonNode body=mapper.createObjectNode();String text=response.body();
            if(!text.isBlank()&&!text.stripLeading().startsWith("<")){
                if(response.headers().firstValue("Content-Type").orElse("").contains("text/event-stream")){
                    StringBuilder current=new StringBuilder();String last="";
                    for(String line:text.split("\\R")){if(line.isBlank()){if(current.length()>0){last=current.toString();current.setLength(0);}}else if(line.startsWith("data:")){if(current.length()>0)current.append('\n');current.append(line.substring(5).stripLeading());}}
                    if(current.length()>0)last=current.toString();if(!last.isBlank())body=mapper.readTree(last);
                }else body=mapper.readTree(text);
            }
            return new Reply(response.statusCode(),resultHeaders,body);
        }catch(ApiException exception){throw exception;}catch(InterruptedException exception){Thread.currentThread().interrupt();throw new ApiException(503,"高驰请求已中断，请重试");}catch(Exception exception){throw new ApiException(503,"无法连接或读取高驰官方服务，请确认后端外网访问权限后重试");}
    }
}
