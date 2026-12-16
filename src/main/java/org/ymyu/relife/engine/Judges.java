package org.ymyu.relife.engine;

import java.util.HashMap;
import java.util.Map;

/**
 * 属性评级与天赋抽卡概率加成。阈值与文案对照 apps/web/src/config.ts 与 data/etc/display.ts。
 */
public final class Judges {
    private static final Map<String, double[]> LINES = new HashMap<>();
    private static final Map<String, int[]> GRADES = new HashMap<>();
    private static final Map<String, String[]> DISPLAY = new HashMap<>();
    private static final String[] RATE_WORDS = {"不变", "翻倍", "三倍", "四倍", "五倍", "六倍"};

    static {
        LINES.put("age", new double[]{0, 1, 10, 18, 40, 60, 70, 80, 90, 95, 100, 500});
        LINES.put("summary", new double[]{0, 41, 50, 60, 80, 100, 110, 120});
        LINES.put("times", new double[]{0, 10, 30, 50, 70, 100});
        LINES.put("achievements", new double[]{0, 10, 30, 50, 70, 100});
        LINES.put("charm", new double[]{0, 1, 2, 4, 7, 9, 11});
        LINES.put("money", new double[]{0, 1, 2, 4, 7, 9, 11});
        LINES.put("spirit", new double[]{0, 1, 2, 4, 7, 9, 11});
        LINES.put("intelligence", new double[]{0, 1, 2, 4, 7, 9, 11, 21, 131, 501});
        LINES.put("strength", new double[]{0, 1, 2, 4, 7, 9, 11, 21, 101, 401, 1001, 2001});
        LINES.put("talent", new double[]{0, 30, 60, 90});
        LINES.put("event", new double[]{0, 20, 40, 60});

        GRADES.put("age", new int[]{0, 5, 7, 9});
        GRADES.put("summary", new int[]{0, 4, 5, 6});
        GRADES.put("times", new int[]{0, 1, 3, 5});
        GRADES.put("achievements", new int[]{0, 1, 3, 5});
        for (String key : new String[]{"charm", "money", "spirit", "intelligence", "strength"}) {
            GRADES.put(key, new int[]{0, 4, 5, 6});
        }
        GRADES.put("talent", new int[]{0, 1, 2, 3});
        GRADES.put("event", new int[]{0, 1, 2, 3});

        String[] base = {"地狱", "折磨", "不佳", "普通", "优秀", "罕见", "逆天", "传说"};
        DISPLAY.put("summary", base);
        DISPLAY.put("charm", base);
        DISPLAY.put("money", base);
        DISPLAY.put("spirit", new String[]{"地狱", "折磨", "不幸", "普通", "幸福", "极乐", "天命"});
        DISPLAY.put("intelligence", new String[]{"地狱", "折磨", "不佳", "普通", "优秀", "罕见", "逆天", "传说", "识海", "元神", "仙魂"});
        DISPLAY.put("strength", new String[]{"地狱", "折磨", "不佳", "普通", "优秀", "罕见", "逆天", "传说", "凝气", "筑基", "金丹", "元婴", "仙体"});
        DISPLAY.put("age", new String[]{"胎死腹中", "早夭", "少年", "盛年", "中年", "花甲", "古稀", "杖朝", "南山", "不老", "修仙", "仙寿"});
    }

    private Judges() {
    }

    public static int judge(String key, double value) {
        double[] arr = LINES.get(key);
        if (arr == null) {
            return 0;
        }
        for (int i = arr.length - 1; i >= 0; i--) {
            if (value >= arr[i]) {
                return i;
            }
        }
        return 0;
    }

    public static int judgeGrade(String key, int level) {
        int[] arr = GRADES.get(key);
        if (arr == null) {
            return 0;
        }
        for (int i = arr.length - 1; i >= 0; i--) {
            if (level >= arr[i]) {
                return i;
            }
        }
        return 0;
    }

    public static int judgeGradeByValue(String key, double value) {
        return judgeGrade(key, judge(key, value));
    }

    public static String judgeDisplay(String key, int level) {
        String[] arr = DISPLAY.get(key);
        if (arr == null || arr.length == 0) {
            return "";
        }
        int index = Math.max(0, Math.min(level, arr.length - 1));
        return arr[index];
    }

    public static String timesRateLabel(int level) {
        return "抽到紫色概率" + RATE_WORDS[Math.max(0, Math.min(level, RATE_WORDS.length - 1))];
    }

    public static String achievementRateLabel(int level) {
        return "抽到橙色概率" + RATE_WORDS[Math.max(0, Math.min(level, RATE_WORDS.length - 1))];
    }

    public static String displayName(String key) {
        return switch (key) {
            case "charm" -> "颜值";
            case "intelligence" -> "智力";
            case "strength" -> "体质";
            case "money" -> "家境";
            case "spirit" -> "快乐";
            case "age" -> "享年";
            case "summary" -> "总评";
            default -> key;
        };
    }
}
