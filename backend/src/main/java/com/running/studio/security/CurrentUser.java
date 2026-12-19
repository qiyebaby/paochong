package com.running.studio.security;

import com.running.studio.common.ApiException;
import org.springframework.security.core.Authentication;

public final class CurrentUser {
    private CurrentUser() {}
    public static Long id(Authentication authentication) {
        if (authentication == null || !(authentication.getPrincipal() instanceof StudioPrincipal user)) throw new ApiException(401, "请先登录");
        return user.getId();
    }
    public static String username(Authentication authentication) {
        if (authentication == null || !(authentication.getPrincipal() instanceof StudioPrincipal user)) throw new ApiException(401, "请先登录");
        return user.getUsername();
    }
}
