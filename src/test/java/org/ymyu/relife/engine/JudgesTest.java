package org.ymyu.relife.engine;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

class JudgesTest {
    @Test
    void judgeThresholdsMatchReferenceTables() {
        assertEquals(0, Judges.judge("age", 0));
        assertEquals(1, Judges.judge("age", 1));
        assertEquals(2, Judges.judge("age", 10));
        assertEquals(11, Judges.judge("age", 500));
        assertEquals(11, Judges.judge("age", 9999));

        assertEquals(0, Judges.judge("summary", 40));
        assertEquals(1, Judges.judge("summary", 41));
        assertEquals(7, Judges.judge("summary", 120));

        assertEquals(0, Judges.judge("charm", 0));
        assertEquals(3, Judges.judge("charm", 4));
        assertEquals(6, Judges.judge("charm", 11));
        assertEquals(6, Judges.judge("charm", 1000));

        assertEquals(9, Judges.judge("intelligence", 501));
        assertEquals(11, Judges.judge("strength", 2001));
        assertEquals(0, Judges.judge("times", 9));
        assertEquals(1, Judges.judge("times", 10));
        assertEquals(5, Judges.judge("times", 100));
        assertEquals(2, Judges.judge("talent", 60));
        assertEquals(3, Judges.judge("event", 60));
    }

    @Test
    void gradeAndDisplayMatchReference() {
        assertEquals(0, Judges.judgeGrade("summary", 0));
        assertEquals(1, Judges.judgeGrade("summary", 4));
        assertEquals(1, Judges.judgeGrade("age", 5));
        assertEquals(3, Judges.judgeGrade("strength", 6));
        assertEquals(0, Judges.judgeGrade("talent", 0));
        assertEquals(3, Judges.judgeGrade("talent", 3));
        assertEquals("地狱", Judges.judgeDisplay("summary", 0));
        assertEquals("传说", Judges.judgeDisplay("summary", 7));
        assertEquals("天命", Judges.judgeDisplay("spirit", 6));
        assertEquals("元神", Judges.judgeDisplay("intelligence", 9));
        assertEquals("仙魂", Judges.judgeDisplay("intelligence", 10));
        assertEquals("仙体", Judges.judgeDisplay("strength", 12));
        assertEquals("胎死腹中", Judges.judgeDisplay("age", 0));
        assertEquals("仙寿", Judges.judgeDisplay("age", 11));
        assertEquals("抽到紫色概率不变", Judges.timesRateLabel(0));
        assertEquals("抽到紫色概率六倍", Judges.timesRateLabel(5));
        assertEquals("抽到橙色概率翻倍", Judges.achievementRateLabel(1));
    }
}
