package org.ymyu.relife.engine;

import org.junit.jupiter.api.Test;

import java.util.EnumMap;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class AllocationRulesTest {
    @Test
    void zoneFitHandlesNormalAndNegativeRanges() {
        assertEquals(3, AllocationRules.zoneFit(3, 0, 5));
        assertEquals(5, AllocationRules.zoneFit(9, 0, 5));
        assertEquals(0, AllocationRules.zoneFit(-2, 0, 5));
        assertEquals(-2, AllocationRules.zoneFit(-3, 0, -2));
        assertEquals(0, AllocationRules.zoneFit(3, 0, -2));
        assertEquals(-1, AllocationRules.zoneFit(-1, 0, -2));
    }

    @Test
    void classicAdjustRespectsTotalAndPerAttributeLimit() {
        EnumMap<Prop, Integer> alloc = AllocationRules.zeroAllocation();
        int total = 20;
        int limit = 10;
        assertEquals(10, AllocationRules.adjust(alloc, Prop.CHARM, 99, total, limit));
        assertEquals(10, alloc.get(Prop.CHARM));
        assertEquals(10, AllocationRules.remaining(total, alloc));
        assertEquals(1, AllocationRules.adjust(alloc, Prop.MONEY, 1, total, limit));
        assertEquals(9, AllocationRules.remaining(total, alloc));
        assertEquals(10, AllocationRules.adjust(alloc, Prop.MONEY, 99, total, limit));
        assertEquals(10, alloc.get(Prop.MONEY));
        assertEquals(0, AllocationRules.remaining(total, alloc));
        // 已无剩余点数，再增加属性会被夹到当前上限
        assertEquals(0, AllocationRules.adjust(alloc, Prop.STRENGTH, 1, total, limit));
        assertEquals(0, alloc.get(Prop.STRENGTH));
        // 减少一项后可把点数加到另一项
        assertEquals(9, AllocationRules.adjust(alloc, Prop.CHARM, 9, total, limit));
        assertEquals(1, AllocationRules.adjust(alloc, Prop.STRENGTH, 1, total, limit));
        assertEquals(0, AllocationRules.remaining(total, alloc));
    }

    @Test
    void classicInfeasibleNegativeTotalCannotReachZero() {
        EnumMap<Prop, Integer> alloc = AllocationRules.zeroAllocation();
        int total = -13;
        int limit = 10;
        assertFalse(AllocationRules.feasible(total, limit));
        assertEquals(0, AllocationRules.adjust(alloc, Prop.CHARM, 5, total, limit));
        assertEquals(-13, AllocationRules.remaining(total, alloc));
        assertFalse(AllocationRules.randomize(alloc, total, limit, Rng.lcg(1)));
    }

    @Test
    void celebrityLimitAndNegativeBonusAllocationFollowReference() {
        assertEquals(10, AllocationRules.limit(28, false, 10));
        assertEquals(4, AllocationRules.limit(8, false, 10));
        assertEquals(1, AllocationRules.limit(1, false, 10));
        assertEquals(0, AllocationRules.limit(0, false, 10));
        assertEquals(-2, AllocationRules.limit(-3, false, 10));
        assertEquals(-5, AllocationRules.limit(-9, false, 10));

        EnumMap<Prop, Integer> alloc = AllocationRules.zeroAllocation();
        int total = -3;
        int limit = AllocationRules.limit(total, false, 10);
        assertTrue(AllocationRules.feasible(total, limit));
        assertEquals(-1, AllocationRules.adjust(alloc, Prop.CHARM, -1, total, limit));
        assertEquals(0, AllocationRules.adjust(alloc, Prop.INTELLIGENCE, 1, total, limit));
        // 负向加点时需要通过减少数值来完成分配
        assertEquals(-2, AllocationRules.adjust(alloc, Prop.INTELLIGENCE, -9, total, limit));
        assertEquals(0, AllocationRules.remaining(total, alloc));
        for (Prop p : AllocationRules.ALLOC_PROPS) {
            assertTrue(alloc.get(p) >= limit && alloc.get(p) <= 0);
        }
    }

    @Test
    void randomizeAlwaysUsesAllPointsAndStaysInRange() {
        for (long seed = 0; seed < 25; seed++) {
            EnumMap<Prop, Integer> alloc = AllocationRules.zeroAllocation();
            int total = 20;
            int limit = 10;
            assertTrue(AllocationRules.randomize(alloc, total, limit, Rng.lcg(seed)));
            assertEquals(0, AllocationRules.remaining(total, alloc));
            for (Prop p : AllocationRules.ALLOC_PROPS) {
                assertTrue(alloc.get(p) >= 0 && alloc.get(p) <= limit);
            }
        }
        EnumMap<Prop, Integer> negative = AllocationRules.zeroAllocation();
        int total = -3;
        int limit = AllocationRules.limit(total, false, 10);
        assertTrue(AllocationRules.randomize(negative, total, limit, Rng.lcg(7)));
        assertEquals(0, AllocationRules.remaining(total, negative));
        for (Prop p : AllocationRules.ALLOC_PROPS) {
            assertTrue(negative.get(p) >= limit && negative.get(p) <= 0);
        }
    }

    @Test
    void initialPropertiesCombineCharacterBaseAndSpirit() {
        EnumMap<Prop, Integer> alloc = AllocationRules.zeroAllocation();
        alloc.put(Prop.CHARM, 2);
        alloc.put(Prop.MONEY, 1);
        BaseChara chara = new BaseChara(2.0, 6.0, 2.0, 10.0, List.of());
        Map<Prop, Double> classic = AllocationRules.initialProperties(alloc, 20, 10, true, null, 5);
        assertEquals(2.0, classic.get(Prop.CHARM));
        assertEquals(1.0, classic.get(Prop.MONEY));
        assertEquals(5.0, classic.get(Prop.SPIRIT));
        Map<Prop, Double> celebrity = AllocationRules.initialProperties(alloc, 20, 10, false, chara, 5);
        assertEquals(4.0, celebrity.get(Prop.CHARM));
        assertEquals(6.0, celebrity.get(Prop.INTELLIGENCE));
        assertEquals(11.0, celebrity.get(Prop.MONEY));
        assertEquals(5.0, celebrity.get(Prop.SPIRIT));
    }
}
