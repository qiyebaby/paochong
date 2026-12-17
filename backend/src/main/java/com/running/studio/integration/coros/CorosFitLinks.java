package com.running.studio.integration.coros;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.stereotype.Component;
import java.net.URI;
import java.util.*;
import java.util.regex.Pattern;

@Component
public class CorosFitLinks {
    public record Link(String labelId,String filename,URI uri) {}
    private final ObjectMapper json;
    public CorosFitLinks(ObjectMapper json){this.json=json;}
    public List<Link> parse(JsonNode raw){Map<String,Link> links=new LinkedHashMap<>();walk(raw,null,null,links,0);return links.values().stream().limit(10).toList();}
    private void add(String id,String name,String value,Map<String,Link> links){try{URI uri=URI.create(value.replaceAll("[),;\\]]+$",""));if(!"https".equalsIgnoreCase(uri.getScheme())||uri.getHost()==null)return;if(name==null||name.isBlank())name=uri.getPath().substring(uri.getPath().lastIndexOf('/')+1);links.putIfAbsent(uri.toString(),new Link(id,name,uri));}catch(Exception ignored){}}
    private String text(JsonNode node,String... keys){for(String key:keys)if(node.hasNonNull(key)&&node.path(key).isValueNode())return node.path(key).asText();return null;}
    private void walk(JsonNode node,String id,String name,Map<String,Link> links,int depth){if(node==null||node.isNull()||depth>12||links.size()>=20)return;
        if(node.isObject()){String own=text(node,"labelId","labelID","activityId","externalActivityId"),filename=text(node,"fileName","filename","name");if(own!=null)id=own;if(filename!=null)name=filename;String url=text(node,"downloadUrl","downloadURL","fitUrl","url","uri");if(url!=null)add(id,name,url,links);String inherited=id,storedName=name;node.properties().forEach(entry->{if(!Set.of("downloadUrl","downloadURL","fitUrl","url","uri").contains(entry.getKey()))walk(entry.getValue(),inherited,storedName,links,depth+1);});
        }else if(node.isArray())for(JsonNode item:node)walk(item,id,name,links,depth+1);
        else if(node.isTextual()){String value=node.asText();try{JsonNode decoded=json.readTree(value);if(decoded!=null&&!decoded.equals(node)){walk(decoded,id,name,links,depth+1);return;}}catch(Exception ignored){}
            var matcher=Pattern.compile("https://[^\\s<>\"\\\\]+").matcher(value);while(matcher.find()){String prefix=value.substring(value.lastIndexOf('\n',matcher.start())+1,matcher.start());var filename=Pattern.compile("([^\\s:]+\\.fit(?:\\.gz)?)",Pattern.CASE_INSENSITIVE).matcher(prefix);add(id,filename.find()?filename.group(1):name,matcher.group(),links);}
        }
    }
}
