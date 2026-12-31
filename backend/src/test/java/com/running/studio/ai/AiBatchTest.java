package com.running.studio.ai;

import static org.junit.jupiter.api.Assertions.*;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.running.studio.ai.AiRaceService.BatchItem;
import com.running.studio.ai.AiRaceService.Candidate;
import com.running.studio.ai.AiRaceService.CompleteOutcome;
import com.running.studio.ai.AiRaceService.FieldSource;
import com.running.studio.ai.AiRaceService.Row;
import com.running.studio.race.RaceService;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.junit.jupiter.api.Test;

/**
 * AI 批量补全/批量更新：确认卡 token 序列化（多卡各自标识）、去重判定、
 * 同年同名日期不同冲突不合并、只补空缺不覆盖人工、默认勾选逻辑。
 */
class AiBatchTest {

    private static RaceService.Race race(long id, String name, String date, String city,
                                         String registrationStart) {
        return new RaceService.Race(id, name, null, null,
            date == null ? null : LocalDate.parse(date), null, "广东", city, null, "中国大陆",
            null, null, "全程马拉松", 20000, null, null, "待官方确认",
            registrationStart == null ? null : LocalDate.parse(registrationStart), null, null, null,
            null, null, null, null, null, null, null, null, null, false, null, null,
            null, null, null, false, null, null, null, null, null, null);
    }

    private static Candidate candidate(Map<String, String> fields, String confidence,
                                       boolean announced, List<String> conflicts) {
        Map<String, FieldSource> sources = new java.util.LinkedHashMap<>();
        fields.keySet().forEach(f -> sources.put(f, new FieldSource("https://example.com", confidence)));
        return new Candidate(fields, sources, conflicts, announced, null, List.of());
    }

    @Test void proposalTokenSerializedPerCard() throws Exception {
        // 回归「缺少方案标识」：proposalToken 必须是 JSON 字段，且每场卡 token 独立。
        ObjectMapper json = new ObjectMapper();
        var a = new CompleteOutcome("token-a", 1, "甲马拉松", List.of(), List.of(), List.of(), "m", "t");
        var b = new CompleteOutcome("token-b", 2, "乙马拉松", List.of(), List.of(), List.of(), "m", "t");
        String ja = json.writeValueAsString(a);
        String jb = json.writeValueAsString(b);
        assertTrue(ja.contains("\"proposalToken\":\"token-a\""), ja);
        assertTrue(jb.contains("\"proposalToken\":\"token-b\""), jb);
        assertTrue(ja.contains("\"token\":\"token-a\""), ja);
    }

    @Test void dedupeSameCityDifferentRacesAndConflict() {
        List<RaceService.Race> existing = List.of(
            race(1, "2027深圳马拉松", "2027-03-07", "深圳", null),
            race(2, "2027广州马拉松", "2027-12-12", "广州", "2027-09-01"));
        // 同城不同赛事（核心名不同）不误判为已有
        assertEquals("NEW", AiRaceService.matchBatch(existing,
            Map.of("name", "2027深圳半程马拉松", "raceDate", "2027-03-21", "city", "深圳")).status());
        // 同核心名同日期 = 同一场
        assertEquals("SAME", AiRaceService.matchBatch(existing,
            Map.of("name", "深圳马拉松", "raceDate", "2027-03-07", "city", "深圳")).status());
        // 同年同名日期不同 = 冲突
        var conflict = AiRaceService.matchBatch(existing,
            Map.of("name", "2027深圳马拉松", "raceDate", "2027-03-14", "city", "深圳"));
        assertEquals("CONFLICT", conflict.status());
        assertEquals(1L, conflict.race().id());
        // 候选无日期按核心名+年份匹配
        assertEquals("SAME", AiRaceService.matchBatch(existing,
            Map.of("name", "2027广州马拉松", "city", "广州")).status());
        // 不同年份同名是新一届，不冲突
        assertEquals("NEW", AiRaceService.matchBatch(existing,
            Map.of("name", "2028深圳马拉松", "raceDate", "2028-03-05", "city", "深圳")).status());
    }

    @Test void classifyBatchStatusesAndDefaultSelection() {
        List<RaceService.Race> existing = List.of(
            race(1, "2027深圳马拉松", "2027-03-07", "深圳", null),          // 缺报名开始 -> 可更新
            race(2, "2027广州马拉松", "2027-12-12", "广州", "2027-09-01")); // 与候选一致 -> 已最新
        List<Candidate> candidates = List.of(
            candidate(Map.of("name", "2027深圳马拉松", "raceDate", "2027-03-07", "city", "深圳",
                "registrationStart", "2026-11-01"), "官方确认", true, List.of()),
            candidate(Map.of("name", "2027广州马拉松", "raceDate", "2027-12-12", "city", "广州",
                "registrationStart", "2027-09-01"), "官方确认", true, List.of()),
            candidate(Map.of("name", "2027东莞马拉松", "raceDate", "2027-04-11", "city", "东莞"),
                "单一可靠", false, List.of()),
            candidate(Map.of("name", "2027佛山马拉松", "raceDate", "2027-04-18", "city", "佛山"),
                "非官方", false, List.of()),
            candidate(Map.of("name", "2027深圳马拉松", "raceDate", "2027-03-14", "city", "深圳"),
                "官方确认", true, List.of()));
        List<BatchItem> items = AiRaceService.classifyBatch(candidates, existing, Map.of());
        // 同批同名同年两日期互标冲突，两场深圳都不默认勾选
        assertEquals(2, items.stream().filter(i -> i.name().contains("深圳")).count());
        assertTrue(items.stream().filter(i -> i.name().contains("深圳"))
            .allMatch(i -> "CONFLICT".equals(i.status()) && !i.defaultSelected()));
        BatchItem guangzhou = items.stream().filter(i -> i.name().contains("广州")).findFirst().orElseThrow();
        assertEquals("UP_TO_DATE", guangzhou.status());
        assertFalse(guangzhou.defaultSelected());
        BatchItem dongguan = items.stream().filter(i -> i.name().contains("东莞")).findFirst().orElseThrow();
        assertEquals("NEW", dongguan.status());
        assertTrue(dongguan.defaultSelected());
        BatchItem foshan = items.stream().filter(i -> i.name().contains("佛山")).findFirst().orElseThrow();
        assertEquals("NEW", foshan.status());
        assertFalse(foshan.defaultSelected()); // 低可信默认不选
    }

    @Test void classifyUpdateWhenOnlyMissingFields() {
        List<RaceService.Race> existing = List.of(
            race(1, "2027深圳马拉松", "2027-03-07", "深圳", null));
        List<BatchItem> items = AiRaceService.classifyBatch(List.of(
            candidate(Map.of("name", "2027深圳马拉松", "raceDate", "2027-03-07", "city", "深圳",
                "registrationStart", "2026-11-01"), "官方确认", true, List.of())), existing, Map.of());
        assertEquals("UPDATE", items.get(0).status());
        assertTrue(items.get(0).defaultSelected());
        assertEquals(1L, items.get(0).existingRaceId());
    }

    @Test void planUpdateOnlyFillsEmptyAndOfficialChanges() {
        Map<String, String> current = Map.of(
            "name", "2027深圳马拉松", "raceDate", "2027-03-07", "entryFee", "200元（人工填写）");
        Map<String, String> suggested = Map.of(
            "name", "深圳马拉松（检索名）", "raceDate", "2027-03-14",
            "entryFee", "260元", "registrationStart", "2026-11-01");
        Map<String, FieldSource> sources = Map.of(
            "raceDate", new FieldSource("https://gov.example", "官方确认"),
            "entryFee", new FieldSource("https://gov.example", "官方确认"),
            "registrationStart", new FieldSource("https://gov.example", "官方确认"),
            "name", new FieldSource("https://gov.example", "官方确认"));
        List<Row> rows = AiRaceService.planUpdateRows(current, suggested, sources, Set.of());
        Map<String, String> byField = new java.util.LinkedHashMap<>();
        rows.forEach(r -> byField.put(r.field(), r.status()));
        assertEquals("补全", byField.get("registrationStart"));   // 空缺可补
        assertEquals("官方变更", byField.get("raceDate"));          // 官方确认的日期变更可更新
        assertEquals("保留人工", byField.get("entryFee"));          // 人工填写不覆盖
        assertEquals("保留人工", byField.get("name"));              // 名称永不覆盖
        // 此前由 AI 写入的字段可再更新
        List<Row> rows2 = AiRaceService.planUpdateRows(current, suggested, sources, Set.of("entryFee"));
        assertEquals("官方变更", rows2.stream().filter(r -> r.field().equals("entryFee"))
            .findFirst().orElseThrow().status());
        // 非官方来源的日期变更不覆盖
        Map<String, FieldSource> weak = Map.of(
            "raceDate", new FieldSource("https://blog.example", "非官方"));
        List<Row> rows3 = AiRaceService.planUpdateRows(current,
            Map.of("raceDate", "2027-03-14"), weak, Set.of());
        assertEquals("保留人工", rows3.get(0).status());
    }

    @Test void conflictUpdateRefused() {
        RaceService.Race target = race(1, "2027深圳马拉松", "2027-03-07", "深圳", null);
        assertNotNull(AiRaceService.updateRefusalReason(target,
            Map.of("name", "2027深圳马拉松", "raceDate", "2027-03-14")));
        assertNull(AiRaceService.updateRefusalReason(target,
            Map.of("name", "2027深圳马拉松", "raceDate", "2027-03-07",
                "registrationStart", "2026-11-01")));
        assertNotNull(AiRaceService.updateRefusalReason(target,
            Map.of("name", "2027广州马拉松", "raceDate", "2027-03-07")));
    }
}
