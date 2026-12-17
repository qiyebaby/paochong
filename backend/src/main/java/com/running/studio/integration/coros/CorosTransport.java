package com.running.studio.integration.coros;

import com.fasterxml.jackson.databind.JsonNode;
import java.net.URI;
import java.util.Map;

public interface CorosTransport {
    record Reply(int status,Map<String,String> headers,JsonNode body) {}
    Reply exchange(String method,URI uri,Map<String,String> headers,Object json,Map<String,String> form);
}
