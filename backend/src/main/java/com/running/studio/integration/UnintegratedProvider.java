package com.running.studio.integration;

import com.running.studio.common.ApiException;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/** Describes configuration support only. Does not contact any external platform. */
public record UnintegratedProvider(String code, String name, String category) implements RunningDataProvider {
    public ProviderCapabilities capabilities() {
        String support=category.equals("PLATFORM")?"UNKNOWN":"NOT_APPLICABLE";
        return new ProviderCapabilities("NOT_IMPLEMENTED",Map.of("oauth",support,"activityRead",support,"activityDetail",support,"fitDownload",support,"workoutPush",support,"webhook",support),false,false,false);
    }
    public List<String> validateSyncPrerequisites(ProviderContext context) {
        List<String> reasons=new ArrayList<>();
        if(!context.enabled()) reasons.add("此来源未启用，请先打开启用开关");
        if(category.equals("PLATFORM")) reasons.add("该平台连接即将开放，暂时还不能同步");
        else reasons.add("文件导入即将开放，暂时还不能导入");
        return reasons;
    }
    public void requestSync(ProviderContext context) { throw new ApiException(409,"当前来源尚未接入，不能执行真实同步"); }
}
