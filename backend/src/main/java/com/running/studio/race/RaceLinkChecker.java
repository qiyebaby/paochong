package com.running.studio.race;

/** 官方链接可达性检查；抽成接口便于测试注入替身，不真发网络请求。 */
public interface RaceLinkChecker {
    boolean reachable(String url);
}
