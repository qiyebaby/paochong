package com.running.studio.race;

import static org.junit.jupiter.api.Assertions.*;

import org.junit.jupiter.api.Test;

class RaceFieldFormatTest {
    @Test
    void cutoffTwoLinesWhenCategoriesDiffer() {
        assertEquals("全马：6小时\n半马：3小时", RaceFieldFormat.normalizeCutoff(
            "全程马拉松关门时间为分枪发令后6小时，半程马拉松关门时间为分枪发令后3小时，终点关门13:30/11:00"));
        assertEquals("全马：6小时15分\n半马：3小时15分",
            RaceFieldFormat.normalizeCutoff("全马：6小时15分\n半马：3小时15分"));
        assertTrue(RaceFieldFormat.normalizeCutoff(
            "全程马拉松关门时间为分枪发令后6小时，半程马拉松关门时间为分枪发令后3小时").length() <= 50);
    }

    @Test
    void cutoffOneLineWhenNoDistinction() {
        assertEquals("6小时", RaceFieldFormat.normalizeCutoff("关门时间为6小时"));
        assertEquals("半马：3小时10分", RaceFieldFormat.normalizeCutoff("半程马拉松关门3小时10分"));
        assertEquals("全马：13:30\n半马：11:00",
            RaceFieldFormat.normalizeCutoff("全马终点关门13:30，半马终点关门11:00"));
    }

    @Test
    void entryFeeTwoLinesOrOne() {
        assertEquals("全马：200元/人\n半马：150元/人",
            RaceFieldFormat.normalizeEntryFee("全程马拉松报名费200元/人，半程马拉松报名费150元/人"));
        assertEquals("200元/人",
            RaceFieldFormat.normalizeEntryFee("全马200元/人，半马200元/人"));
        assertEquals("198元/人", RaceFieldFormat.normalizeEntryFee("报名费198元"));
    }

    @Test
    void introCappedAt120() {
        String longIntro = "横琴马拉松创办于2018年，以环岛赛道和琴澳融合特色展现横琴的城市发展与生态风貌。"
            + "本届设置全程、半程两个项目，计划规模两万人，起终点均位于横琴金融岛中央公园。"
            + "赛道平坦开阔，串联横琴口岸、澳门大学横琴校区、天沐琴台、湿地公园和花海长廊，沿途可欣赏山海景观与澳门城市风光。"
            + "本届继续设置澳门领物服务，并推出免费官方摆渡车、赛道AI视频和琴澳美食市集等服务。";
        String intro = RaceFieldFormat.normalizeIntro(longIntro);
        assertTrue(intro.length() <= 120, intro);
        assertTrue(intro.endsWith("。"), intro);
        assertEquals("短简介。", RaceFieldFormat.normalizeIntro("短简介。"));
    }
}
