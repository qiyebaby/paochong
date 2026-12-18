package com.running.studio.integration;

import com.running.studio.common.ApiException;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.springframework.stereotype.Component;

@Component
public class ProviderRegistry {
    public record Descriptor(String code,String name,String category,ProviderCapabilities capabilities) {}
    private final Map<String,RunningDataProvider> providers=new LinkedHashMap<>();
    public ProviderRegistry() {
        providers.put("COROS",new com.running.studio.integration.coros.CorosProvider());
        providers.put("XIAOMI",new com.running.studio.integration.xiaomi.XiaomiProvider());
        providers.put("HUAWEI",new com.running.studio.integration.huawei.HuaweiProvider());
        for(var value:List.of(new UnintegratedProvider("GARMIN","Garmin 佳明","PLATFORM"),new UnintegratedProvider("FIT_FILE","FIT 文件","FILE_IMPORT"),new UnintegratedProvider("LOCAL_IMPORT","本地导入","LOCAL_IMPORT"))) providers.put(value.code(),value);
    }
    public RunningDataProvider get(String code) { var provider=providers.get(code);if(provider==null)throw new ApiException(400,"不支持的设备来源");return provider; }
    public List<Descriptor> descriptors() { return providers.values().stream().map(provider->new Descriptor(provider.code(),provider.name(),provider.category(),provider.capabilities())).toList(); }
}
