package com.running.studio.race;

import java.time.LocalDate;
import java.util.*;
import java.util.regex.Pattern;

/**
 * 同一赛事不同年份届次的系列判定（赛事详情年份切换用）。
 *
 * 口径（宁可漏判、不可把不同赛事串一起）：
 * 1. 管理端手填 series_key 优先：归一后相同即同系列（手动归组兜底）；
 *    手填值与另一届自动核心名相同也算同系列，方便只给一届补标识。
 * 2. 无手填时用简称 short_name（去年份）作核心名；
 * 3. 否则从全称推导：去年份/届次后，取城市或区县名最后一次出现处起的子串
 *    （冠名在城市名前被截掉，如「2026荣耀深圳马拉松」「2027建发厦门马拉松」
 *    都归一为「深圳马拉松」「厦门马拉松」；「横琴人寿保险横琴马拉松」按区县
 *    横琴最后一次出现归一为「横琴马拉松」），再去掉「暨…」后缀与末尾「赛」。
 * 4. 自动判定还要求同城（城市归一后相同，或一方未填城市），
 *    避免不同城市同名赛事串组；「南京仙林半程马拉松」与「南京半程马拉松」
 *    核心名不同，不会串组。
 */
final class RaceSeries {
    private RaceSeries() {}

    record Facts(long id, String name, String shortName, String seriesKey,
                 String city, String district, LocalDate raceDate) {}

    private static final Pattern LEADING_YEAR = Pattern.compile("^\\s*(?:19|20)\\d{2}\\s*年?\\s*");
    private static final Pattern EDITION = Pattern.compile("第[0-9一二三四五六七八九十百]+届");
    private static final Pattern YEAR_IN_NAME = Pattern.compile("(?:19|20)\\d{2}");

    /** 去空白与常见标点、统一全半角括号，供比较用。 */
    static String normalize(String s) {
        if (s == null) return "";
        return s.replaceAll("[\\s·・\\-—_，,。.、:：;；'\"“”‘’]", "")
                .replace('（', '(').replace('）', ')')
                .toLowerCase(Locale.ROOT);
    }

    static String stripYearEdition(String s) {
        if (s == null) return "";
        String t = LEADING_YEAR.matcher(s.trim()).replaceFirst("");
        t = EDITION.matcher(t).replaceAll("");
        return t.trim();
    }

    /** 城市归一：去括号备注与「市」后缀，如「眉山（仁寿县）」→「眉山」、「上海市」→「上海」。 */
    static String cityBase(String city) {
        if (city == null) return "";
        String t = city.replaceAll("[（(].*?[）)]", "").trim();
        if (t.endsWith("市") && t.length() > 2) t = t.substring(0, t.length() - 1);
        return normalize(t);
    }

    private static List<String> placeTokens(Facts f) {
        LinkedHashSet<String> tokens = new LinkedHashSet<>();
        for (String raw : new String[]{f.district(), f.city()}) {
            if (raw == null || raw.isBlank()) continue;
            String base = raw.replaceAll("[（(].*?[）)]", "").trim();
            tokens.add(base);
            String stripped = base.replaceAll("(市|区|县|新区|自治县)$", "");
            if (stripped.length() >= 2) tokens.add(stripped);
            // 「眉山（仁寿县）」括号内地名也作候选
            var m = Pattern.compile("[（(]([^）)]+)[）)]").matcher(raw);
            if (m.find()) {
                String inner = m.group(1).replaceAll("(市|区|县)$", "");
                if (inner.length() >= 2) tokens.add(inner);
            }
        }
        tokens.removeIf(t -> t.length() < 2);
        return List.copyOf(tokens);
    }

    private static String coreOf(String raw, List<String> tokens) {
        if (raw == null || raw.isBlank()) return "";
        String base = stripYearEdition(raw);
        int cut = -1;
        for (String token : tokens) {
            int idx = base.lastIndexOf(token);
            if (idx > cut) cut = idx;
        }
        if (cut > 0) base = base.substring(cut);
        int ji = base.indexOf('暨');
        if (ji > 0) base = base.substring(0, ji);
        base = base.replaceAll("[（(][^）)]*[）)]$", "").trim();
        if (base.endsWith("马拉松赛")) base = base.substring(0, base.length() - 1);
        return normalize(base);
    }

    /** 核心名：全称与简称都去年份/冠名（取城市或区县最后出现处起），简称带冠名也不影响。 */
    static String coreName(Facts f) {
        String core = coreOf(f.name(), placeTokens(f));
        return core.isBlank() ? coreOf(f.shortName(), placeTokens(f)) : core;
    }

    /** 可匹配键集合：手填系列标识 + 全称/简称核心名（用双方地名作冠名截断词）。 */
    static Set<String> matchKeys(Facts f) { return matchKeys(f, placeTokens(f)); }
    private static Set<String> matchKeys(Facts f, List<String> tokens) {
        Set<String> keys = new HashSet<>();
        if (f.seriesKey() != null && !f.seriesKey().isBlank())
            keys.add(normalize(stripYearEdition(f.seriesKey())));
        keys.add(coreOf(f.name(), tokens));
        keys.add(coreOf(f.shortName(), tokens));
        keys.remove("");
        return keys;
    }

    private static String districtBase(String d) {
        if (d == null) return "";
        return normalize(d.replaceAll("[（(].*?[）)]", "").replaceAll("(市|区|县|新区)$", "").trim());
    }

    static boolean sameSeries(Facts a, Facts b) {
        if (a.id() == b.id()) return true;
        List<String> tokens = new ArrayList<>(placeTokens(a));
        placeTokens(b).forEach(t -> { if (!tokens.contains(t)) tokens.add(t); });
        Set<String> ka = matchKeys(a, tokens), kb = matchKeys(b, tokens);
        ka.retainAll(kb);
        if (ka.isEmpty()) return false;
        boolean manualHit = (a.seriesKey() != null && !a.seriesKey().isBlank()
                && ka.contains(normalize(stripYearEdition(a.seriesKey()))))
            || (b.seriesKey() != null && !b.seriesKey().isBlank()
                && ka.contains(normalize(stripYearEdition(b.seriesKey()))));
        if (manualHit) return true;
        // 城市口径：同城，或一方城市=另一方区县（如横琴填城市 vs 珠海/横琴区），
        // 或区县相同，或核心名本身含对方城市/区县名。核心名已区分南山/宝安等同城不同赛事。
        String ca = cityBase(a.city()), cb = cityBase(b.city());
        String da = districtBase(a.district()), db = districtBase(b.district());
        if (ca.isBlank() || cb.isBlank() || ca.equals(cb)) return true;
        if (!da.isBlank() && (da.equals(db) || da.equals(cb))) return true;
        if (!db.isBlank() && db.equals(ca)) return true;
        return ka.stream().anyMatch(k -> (!ca.isBlank() && k.contains(ca)) || (!cb.isBlank() && k.contains(cb))
            || (!da.isBlank() && k.contains(da)) || (!db.isBlank() && k.contains(db)));
    }

    /** 届次年份：比赛日期优先，其次名称中的年份。 */
    static Integer yearOf(Facts f) {
        if (f.raceDate() != null) return f.raceDate().getYear();
        if (f.name() != null) {
            var m = YEAR_IN_NAME.matcher(f.name());
            if (m.find()) return Integer.parseInt(m.group());
        }
        return null;
    }
}
