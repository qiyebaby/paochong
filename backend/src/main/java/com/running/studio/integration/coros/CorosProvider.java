package com.running.studio.integration.coros;
import com.running.studio.common.ApiException;
import com.running.studio.integration.*;
import java.util.List;
import java.util.Map;
public class CorosProvider implements RunningDataProvider {
    public String code(){return "COROS";}public String name(){return "COROS 高驰";}public String category(){return "PLATFORM";}
    public ProviderCapabilities capabilities(){return new ProviderCapabilities("MCP_SYNC_IMPLEMENTED",Map.of("oauth","IMPLEMENTED","activityRead","IMPLEMENTED","activityDetail","IMPLEMENTED","fitDownload","LINKS_ONLY","workoutPush","DOCUMENTED_NOT_IMPLEMENTED","webhook","NOT_SUPPORTED"),true,true,false);}
    public List<String> validateSyncPrerequisites(ProviderContext context){return context.enabled()?List.of("请确认官方授权并通过自动同步队列读取数据"):List.of("本地配置已停用");}
    public void requestSync(ProviderContext context){throw new ApiException(409,"请使用高驰原始数据读取入口，规范同步尚未验证");}
}
