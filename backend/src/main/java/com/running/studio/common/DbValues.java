package com.running.studio.common;

import java.math.BigDecimal;
import java.sql.Timestamp;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneOffset;

/**
 * JDBC 原生值兼容：MySQL 与 H2 返回的 Java 类型不一致，不能直接强转。
 * BOOLEAN 是 TINYINT(1)，queryForList 取回的可能是 Boolean、Byte/Integer；
 * CASE/COALESCE/COUNT/SUM 等表达式列可能是 Long/BigDecimal（H2 多为 Integer）；
 * DATETIME 列可能是 Timestamp 或 LocalDateTime。统一走这里做 Number 安全转换。
 */
public final class DbValues {
    private DbValues() {}

    public static boolean bool(Object value) {
        if (value instanceof Boolean b) return b;
        if (value instanceof Number n) return n.intValue() != 0;
        if (value instanceof String s) return "1".equals(s) || Boolean.parseBoolean(s);
        return false;
    }

    /** 数值列转 Integer，null 保持 null。兼容 Integer/Long/BigDecimal 等。 */
    public static Integer integer(Object value) {
        if (value == null) return null;
        if (value instanceof Number n) return n.intValue();
        return Integer.valueOf(value.toString().trim());
    }

    /** 数值列转 Long，null 保持 null。 */
    public static Long longValue(Object value) {
        if (value == null) return null;
        if (value instanceof Number n) return n.longValue();
        return Long.valueOf(value.toString().trim());
    }

    /** 数值列转 BigDecimal，null 保持 null。兼容 DECIMAL/SUM 的 BigDecimal 与整数类型。 */
    public static BigDecimal decimal(Object value) {
        if (value == null) return null;
        if (value instanceof BigDecimal d) return d;
        if (value instanceof Number n) return new BigDecimal(n.toString());
        return new BigDecimal(value.toString().trim());
    }

    /** DATETIME/TIMESTAMP 列转 Instant（库中按 UTC 墙钟存取），null 保持 null。 */
    public static Instant instant(Object value) {
        if (value == null) return null;
        if (value instanceof Timestamp t) return t.toInstant();
        if (value instanceof LocalDateTime t) return t.toInstant(ZoneOffset.UTC);
        if (value instanceof Instant t) return t;
        if (value instanceof java.util.Date d) return d.toInstant();
        return Instant.parse(value.toString().trim());
    }
}
