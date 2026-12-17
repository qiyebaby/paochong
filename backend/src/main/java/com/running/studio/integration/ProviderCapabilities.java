package com.running.studio.integration;

import java.util.Map;

public record ProviderCapabilities(String implementationStatus, Map<String,String> officialSupport, boolean canAuthorize, boolean canSync, boolean canImport) {}
