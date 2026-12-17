package com.running.studio.integration;
import java.util.List;
public interface RunningDataProvider {
    String code();
    String name();
    String category();
    ProviderCapabilities capabilities();
    List<String> validateSyncPrerequisites(ProviderContext context);
    void requestSync(ProviderContext context);
}
