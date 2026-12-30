package com.running.studio.race;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 赛事短字段统一格式：AI 提取、规则检索兜底、后台保存共用。
 * 关门时间/报名费有全马半马区分时固定两行「全马：x\n半马：y」，
 * 无区分（或两组别同值）只一行，避免长句撑爆 50 字列与详情排版。
 */
public final class RaceFieldFormat {
    private RaceFieldFormat() {}

    private static final Pattern DURATION = Pattern.compile("(\\d{1,2})\\s*小时(?:\\s*(\\d{1,2})\\s*分(?:钟)?)?");
    private static final Pattern CLOCK = Pattern.compile("(?<!\\d)(\\d{1,2})[:：](\\d{2})(?!\\d)");
    private static final Pattern FEE = Pattern.compile("(\\d{2,5}(?:\\.\\d{1,2})?)\\s*元(?:\\s*/\\s*人)?");

    /** 关门时间：优先提取时长，其次钟点；冗长说明只保留组别与值。 */
    public static String normalizeCutoff(String raw) {
        if (raw == null || raw.isBlank()) return null;
        String text = clean(raw);
        String full = labeled(text, true, DURATION, true);
        String half = labeled(text, false, DURATION, true);
        if (full == null && half == null) {
            full = labeled(text, true, CLOCK, false);
            half = labeled(text, false, CLOCK, false);
        }
        if (full != null || half != null) return join(full, half);
        List<String> values = values(text, DURATION, true);
        if (values.isEmpty()) values = values(text, CLOCK, false);
        if (!values.isEmpty()) return cap(String.join("、", new LinkedHashSet<>(values)), 50);
        return cap(text, 50);
    }

    /** 报名费：优先提取组别金额；同值合并一行，不同值两行。 */
    public static String normalizeEntryFee(String raw) {
        if (raw == null || raw.isBlank()) return null;
        String text = clean(raw);
        String full = labeled(text, true, FEE, false);
        String half = labeled(text, false, FEE, false);
        if (full != null || half != null) return join(full, half);
        List<String> values = values(text, FEE, false);
        if (!values.isEmpty()) return cap(String.join("、", new LinkedHashSet<>(values)), 50);
        return cap(text, 50);
    }

    /** 赛事简介：一段话最多 120 字，优先在句末/分句处收尾，不硬截半句。 */
    public static String normalizeIntro(String raw) {
        if (raw == null || raw.isBlank()) return null;
        String text = raw.replaceAll("\\s+", " ").trim();
        if (text.length() <= 120) return text;
        String head = text.substring(0, 120);
        int cut = Math.max(head.lastIndexOf('。'), Math.max(head.lastIndexOf('；'), head.lastIndexOf('！')));
        if (cut >= 60) return head.substring(0, cut + 1);
        cut = Math.max(head.lastIndexOf('，'), head.lastIndexOf('、'));
        if (cut >= 80) return head.substring(0, cut) + "。";
        return head.substring(0, 119) + "。";
    }

    private static String join(String full, String half) {
        if (full != null && half != null) {
            if (full.equals(half)) return full;
            return "全马：" + full + "\n半马：" + half;
        }
        if (full != null) return "全马：" + full;
        return "半马：" + half;
    }

    /**
     * 在组别标签附近找值：标签后 40 字内优先；找不到再看值前紧邻标签（如「6小时（全马）」）。
     * 全马标签需排除「半程马拉松」里的马拉松，避免串组别。
     */
    private static String labeled(String text, boolean full, Pattern valuePattern, boolean duration) {
        Pattern label = full
            ? Pattern.compile("全马|全程(?:马拉松)?|(?<!半程)(?<!半)马拉松")
            : Pattern.compile("半马|半程(?:马拉松)?");
        Matcher labels = label.matcher(text);
        while (labels.find()) {
            String after = text.substring(labels.end(), Math.min(text.length(), labels.end() + 48));
            // 标签后若先出现另一组别，说明本段无值，跳过
            int other = otherLabelIndex(after, full);
            if (other >= 0) after = after.substring(0, other);
            Matcher value = valuePattern.matcher(after);
            if (value.find()) return format(value, duration, valuePattern == FEE);
        }
        Matcher values = valuePattern.matcher(text);
        while (values.find()) {
            String around = text.substring(Math.max(0, values.start() - 16),
                Math.min(text.length(), values.end() + 16));
            if (label.matcher(around).find()) return format(values, duration, valuePattern == FEE);
        }
        return null;
    }

    private static int otherLabelIndex(String text, boolean full) {
        Matcher other = (full ? Pattern.compile("半马|半程") : Pattern.compile("全马|全程")).matcher(text);
        return other.find() ? other.start() : -1;
    }

    private static List<String> values(String text, Pattern pattern, boolean duration) {
        List<String> out = new ArrayList<>();
        Matcher matcher = pattern.matcher(text);
        while (matcher.find()) out.add(format(matcher, duration, pattern == FEE));
        return out;
    }

    private static String format(Matcher matcher, boolean duration, boolean fee) {
        if (duration) {
            int minutes = matcher.group(2) == null ? 0 : Integer.parseInt(matcher.group(2));
            return matcher.group(1) + "小时" + (minutes > 0 ? minutes + "分" : "");
        }
        if (fee) {
            String amount = matcher.group(1).replaceAll("\\.0+$", "");
            return amount + "元/人";
        }
        return String.format("%02d:%s", Integer.parseInt(matcher.group(1)), matcher.group(2));
    }

    private static String clean(String raw) {
        return raw.replace('\r', '\n').replaceAll("[ \\t]+", " ").trim();
    }

    private static String cap(String text, int max) {
        String value = text.trim();
        return value.length() <= max ? value : value.substring(0, max);
    }
}
