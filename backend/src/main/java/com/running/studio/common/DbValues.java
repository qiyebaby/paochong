package com.running.studio.common;

/**
 * JDBC 原生值兼容：MySQL BOOLEAN 是 TINYINT(1)，queryForList 取回的可能是
 * Boolean、Byte/Integer（表达式列如 COALESCE(x,TRUE) 尤其如此），不能用
 * Boolean.TRUE.equals 判断。统一走这里。
 */
public final class DbValues {
    private DbValues() {}

    public static boolean bool(Object value) {
        if (value instanceof Boolean b) return b;
        if (value instanceof Number n) return n.intValue() != 0;
        if (value instanceof String s) return "1".equals(s) || Boolean.parseBoolean(s);
        return false;
    }
}
