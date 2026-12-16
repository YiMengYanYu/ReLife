package org.ymyu.relife.gui;

import org.ymyu.relife.engine.AchievementDef;
import org.ymyu.relife.engine.EventDef;
import org.ymyu.relife.engine.GameData;
import org.ymyu.relife.engine.GameLog;
import org.ymyu.relife.engine.Talent;
import org.ymyu.relife.util.TextWrap;

import java.util.ArrayList;
import java.util.List;

/**
 * 将一岁的完整日志（[天赋]→事件→[成就]）折行、分页为可在原生工具提示中阅读的 Lore 页。
 * 纯函数，便于分页边界测试。
 */
public final class LogPages {
    public static final int LINES_PER_PAGE = 12;
    public static final int LINE_WIDTH = 34;
    public static final List<String> EMPTY = List.of("§7这一年，无事发生。");

    private LogPages() {
    }

    public static List<List<String>> build(GameLog log, GameData data) {
        List<String> lines = new ArrayList<>();
        for (Integer id : log.talentIds()) {
            Talent t = data.talent(id);
            if (t == null) {
                continue;
            }
            addBlock(lines, "[天赋] " + t.name() + " — " + t.description(), gradeColor(t.grade()));
        }
        int narrativeIndex = 0;
        int lastEvent = log.eventIds().size() - 1;
        for (int i = 0; i < log.eventIds().size(); i++) {
            EventDef def = data.event(log.eventIds().get(i));
            String color = def == null ? "§7" : gradeColor(def.grade());
            if (narrativeIndex < log.narratives().size()) {
                addBlock(lines, log.narratives().get(narrativeIndex++), color);
            }
            if (i == lastEvent && def != null && def.postEvent() != null
                    && narrativeIndex < log.narratives().size()) {
                addBlock(lines, log.narratives().get(narrativeIndex++), color);
            }
        }
        while (narrativeIndex < log.narratives().size()) {
            addBlock(lines, log.narratives().get(narrativeIndex++), "§7");
        }
        for (Integer id : log.achievementIds()) {
            AchievementDef a = data.achievement(id);
            if (a == null) {
                continue;
            }
            addBlock(lines, "[成就] " + a.name() + " — " + a.description(), gradeColor(a.grade()));
        }
        if (lines.isEmpty()) {
            return List.of(EMPTY);
        }
        List<List<String>> pages = new ArrayList<>();
        for (int i = 0; i < lines.size(); i += LINES_PER_PAGE) {
            pages.add(List.copyOf(lines.subList(i, Math.min(lines.size(), i + LINES_PER_PAGE))));
        }
        return pages;
    }

    private static void addBlock(List<String> out, String text, String color) {
        if (text == null) {
            return;
        }
        for (String line : TextWrap.wrap(text, LINE_WIDTH)) {
            out.add(color + line);
        }
    }

    public static String gradeColor(int grade) {
        return switch (grade) {
            case 1 -> "§b";
            case 2 -> "§d";
            case 3 -> "§6";
            default -> "§f";
        };
    }
}
