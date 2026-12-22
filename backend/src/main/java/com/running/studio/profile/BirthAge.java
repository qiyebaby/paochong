package com.running.studio.profile;

import java.time.LocalDate;
import java.time.ZoneId;

/** 出生年月 -> 年龄动态计算。月份未知时按年份差（近似，与存量 age 迁移口径一致）。 */
public final class BirthAge {
    public static final ZoneId ZONE = ZoneId.of("Asia/Shanghai");
    private BirthAge() {}

    public static LocalDate today() { return LocalDate.now(ZONE); }

    /** 计算年龄；出生年月无效或年龄不在 1~120 返回 null。 */
    public static Integer ageOn(Integer birthYear, Integer birthMonth, LocalDate on) {
        if (birthYear == null || on == null) return null;
        if (birthMonth != null && (birthMonth < 1 || birthMonth > 12)) return null;
        int years = on.getYear() - birthYear;
        if (birthMonth != null && on.getMonthValue() < birthMonth) years--;
        return years >= 1 && years <= 120 ? years : null;
    }

    public static Integer currentAge(Integer birthYear, Integer birthMonth) {
        return ageOn(birthYear, birthMonth, today());
    }

    /** 校验出生年月合理范围：年份在 [今年-120, 今年]，月份 1~12（可空），且算出年龄 1~120。 */
    public static boolean valid(Integer birthYear, Integer birthMonth, LocalDate on) {
        if (birthYear == null) return birthMonth == null;
        int year = on.getYear();
        if (birthYear < year - 120 || birthYear > year) return false;
        if (birthMonth != null && (birthMonth < 1 || birthMonth > 12)) return false;
        return ageOn(birthYear, birthMonth, on) != null;
    }
}
