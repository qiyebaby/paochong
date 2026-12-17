package com.running.studio.security;

import com.running.studio.common.ApiException;
import java.util.concurrent.ConcurrentHashMap;
import org.springframework.stereotype.Component;

@Component
public class LoginLimiter {
    private record Attempts(int count, long expires) {}
    private final ConcurrentHashMap<String, Attempts> entries = new ConcurrentHashMap<>();
    public void check(String key) {
        long now = System.currentTimeMillis(); entries.entrySet().removeIf(item -> item.getValue().expires() < now);
        var value = entries.get(key); if (value != null && value.count() >= 10) throw new ApiException(429, "登录尝试过于频繁，请5分钟后重试");
    }
    public void failed(String key) { if (entries.size() < 1024 || entries.containsKey(key)) entries.compute(key, (ignored, previous) -> new Attempts(previous == null ? 1 : previous.count() + 1, System.currentTimeMillis() + 300000)); }
    public void succeeded(String key) { entries.remove(key); }
}
