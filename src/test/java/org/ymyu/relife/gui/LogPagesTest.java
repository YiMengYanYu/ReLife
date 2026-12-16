package org.ymyu.relife.gui;

import org.junit.jupiter.api.Test;
import org.ymyu.relife.engine.GameData;
import org.ymyu.relife.engine.GameDataLoader;
import org.ymyu.relife.engine.GameEngine;
import org.ymyu.relife.engine.GameLog;
import org.ymyu.relife.engine.Properties;
import org.ymyu.relife.util.TextWrap;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class LogPagesTest {
    @Test
    void wrapsCjkByVisualWidthAndKeepsColorCodes() {
        List<String> lines = TextWrap.wrap("人生重开模拟器", 6);
        assertEquals(List.of("人生重", "开模拟", "器"), lines);
        List<String> ascii = TextWrap.wrap("hello world", 5);
        assertEquals(List.of("hello", "world"), ascii);
        List<String> color = TextWrap.wrap("§c一二三四五", 6);
        assertEquals(List.of("§c一二三", "四五"), color);
        assertEquals(6, TextWrap.visualWidth("§c一二三"));
        assertEquals("人生重", TextWrap.truncate("人生重开", 6));
    }

    @Test
    void longEventIsPaginatedWithAtMostTwelveLinesPerPage() throws Exception {
        GameData data = GameDataLoader.loadBundled();
        GameEngine engine = new GameEngine(data);
        String longText = "这首歌很长。".repeat(180);
        GameLog log = new GameLog(0, 0, List.of(11503), List.of(), List.of(),
                List.of(longText), new Properties(0, 0, 0, 0, 0, 0));
        List<List<String>> pages = LogPages.build(log, data);
        assertTrue(pages.size() > 2);
        for (List<String> page : pages) {
            assertTrue(page.size() <= LogPages.LINES_PER_PAGE);
            assertFalse(page.isEmpty());
        }
        // 与上游 11503 的真实文本一起也能分页，不丢失内容
        GameLog rickroll = new GameLog(0, 0, List.of(11503), List.of(), List.of(),
                engine.buildNarratives(List.of(11503), 0, 2026), new Properties(0, 0, 0, 0, 0, 0));
        List<List<String>> realPages = LogPages.build(rickroll, data);
        assertTrue(realPages.size() > 1);
        assertTrue(realPages.stream().flatMap(List::stream).anyMatch(l -> l.contains("Never gonna give you up")));
    }

    @Test
    void orderIsTalentsThenEventsThenAchievements() throws Exception {
        GameData data = GameDataLoader.loadBundled();
        GameLog log = new GameLog(0, 1, List.of(10009), List.of(1006), List.of(101),
                List.of("事件正文"), new Properties(1, 0, 0, 0, 0, 0));
        List<String> lines = LogPages.build(log, data).get(0);
        assertTrue(lines.get(0).contains("[天赋]"));
        int eventIndex = -1;
        int achIndex = -1;
        for (int i = 0; i < lines.size(); i++) {
            if (lines.get(i).contains("事件正文")) eventIndex = i;
            if (lines.get(i).contains("[成就]")) achIndex = i;
        }
        assertTrue(eventIndex > 0);
        assertTrue(achIndex > eventIndex);
    }
}
