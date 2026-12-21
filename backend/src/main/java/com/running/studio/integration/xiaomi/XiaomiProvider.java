package com.running.studio.integration.xiaomi;

import com.running.studio.common.ApiException;
import com.running.studio.integration.ProviderCapabilities;
import com.running.studio.integration.ProviderContext;
import com.running.studio.integration.RunningDataProvider;
import java.util.List;
import java.util.Map;

/** 小米运动健康（实验）：非官方云协议扫码同步，小米未向个人开放官方 API，协议可能失效。 */
public class XiaomiProvider implements RunningDataProvider {
    public String code() { return "XIAOMI"; }
    public String name() { return "小米运动健康（实验）"; }
    public String category() { return "PLATFORM"; }
    public ProviderCapabilities capabilities() {
        return new ProviderCapabilities("EXPERIMENTAL_UNOFFICIAL",
            Map.of("oauth", "UNOFFICIAL_QR", "activityRead", "UNOFFICIAL", "activityDetail", "NOT_IMPLEMENTED",
                "fitDownload", "NOT_SUPPORTED", "workoutPush", "NOT_SUPPORTED", "webhook", "NOT_SUPPORTED"),
            true, true, false);
    }
    public List<String> validateSyncPrerequisites(ProviderContext context) {
        return context.enabled()
            ? List.of("小米为非官方实验同步，请在卡片上扫码连接后手动同步")
            : List.of("已连接即可手动同步；自动同步只跑当前启用的来源");
    }
    public void requestSync(ProviderContext context) {
        throw new ApiException(409, "请在小米卡片上点击「小米连接 / 同步」手动同步");
    }
}
