package org.ymyu.relife.engine;

import org.junit.jupiter.api.Test;

import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ConditionEvaluatorTest {
    private static FlatState state() {
        Map<String, Object> props = new LinkedHashMap<>();
        props.put("n1", 0.0);
        props.put("n2", -10.0);
        props.put("n3", 10.0);
        props.put("nl1", new LinkedHashSet<>(List.of(1, 2, 3)));
        props.put("nl2", new LinkedHashSet<>(List.of(0)));
        props.put("nl3", new LinkedHashSet<>());
        return props::get;
    }

    private static boolean check(String condition) {
        return ConditionEvaluator.check(state(), condition);
    }

    @Test
    void comparisonOperatorsMatchUpstream() {
        assertFalse(check("n3>11"));
        assertFalse(check("n3>10"));
        assertTrue(check("n3>9"));
        assertFalse(check("n3>=11"));
        assertTrue(check("n3>=10"));
        assertTrue(check("n3>=9"));
        assertFalse(check("n3<9"));
        assertFalse(check("n3<10"));
        assertTrue(check("n3<11"));
        assertFalse(check("n3<=9"));
        assertTrue(check("n3<=10"));
        assertTrue(check("n3<=11"));
    }

    @Test
    void equalityOperatorsMatchUpstream() {
        assertFalse(check("n3=9"));
        assertTrue(check("n3=10"));
        assertFalse(check("n3=11"));
        assertFalse(check("nl1=0"));
        assertTrue(check("nl1=1"));
        assertTrue(check("nl1=2"));
        assertTrue(check("nl1=3"));
        assertTrue(check("n3!=9"));
        assertFalse(check("n3!=10"));
        assertTrue(check("n3!=11"));
        assertTrue(check("nl1!=0"));
        assertFalse(check("nl1!=1"));
        assertFalse(check("nl1!=2"));
        assertFalse(check("nl1!=3"));
    }

    @Test
    void inAndNotInOperatorsMatchUpstream() {
        assertFalse(check("n3?[1,2,3]"));
        assertTrue(check("n3?[10,11,12]"));
        assertTrue(check("nl1?[0,1]"));
        assertFalse(check("nl2?[1,2,3]"));
        assertFalse(check("nl3?[1,2,3]"));
        assertFalse(check("nl2?[]"));
        assertFalse(check("nl3?[]"));
        assertTrue(check("n3![1,2,3]"));
        assertFalse(check("n3![10,11,12]"));
        assertFalse(check("nl1![0,1]"));
        assertTrue(check("nl2![1,2,3]"));
        assertTrue(check("nl3![1,2,3]"));
        assertTrue(check("nl2![]"));
        assertTrue(check("nl3![]"));
    }

    @Test
    void booleanOperatorsAndPrecedenceMatchUpstream() {
        assertTrue(check("n1>=0&n2<0"));
        assertFalse(check("n2>0&n3>0"));
        assertFalse(check("n2<0&n3<0"));
        assertTrue(check("n2<0&n3>0"));
        assertTrue(check("n1=0&n2<0&n3>0"));
        assertFalse(check("n1=0&n2>0&n3>0"));
        assertTrue(check("n1>=0|n2<0"));
        assertTrue(check("n2>0|n3>0"));
        assertTrue(check("n2<0|n3<0"));
        assertTrue(check("n2<0|n3>0"));
        assertFalse(check("n2>0|n3<0"));
        assertTrue(check("n1=0|n2<0|n3>0"));
        assertTrue(check("n1=0|n2>0|n3>0"));
        assertFalse(check("n1!=0|n2>0|n3<0"));
    }

    @Test
    void mixedParenthesesMatchUpstream() {
        assertTrue(check("(n1=0|n2<0|n3>0)&(n1=0|n2>0|n3>0)"));
        assertFalse(check("(n1=0|n2<0|n3>0)&(n1!=0|n2>0|n3<0)"));
        assertTrue(check("n1=0|n2<0|n3>0&n1!=0|n2>0|n3<0"));
        assertTrue(check("(n1>0|n1?[-10,0])&(n2>0|n3![0,1])"));
        assertTrue(check("(n1>0&n1?[-10,0])|(n2<0&n3![0,1])"));
    }

    @Test
    void emptyOrMalformedConditionsAreSafe() {
        assertTrue(check(""));
        assertTrue(check("   "));
        assertFalse(check("n3"));
        assertFalse(check("n3>"));
        assertFalse(check("n3?[oops]"));
        assertFalse(check(">5"));
        // 与参考一致：未知数值属性按 0 处理
        assertFalse(check("UNKNOWN>0"));
        assertTrue(check("UNKNOWN=0"));
        assertFalse(check("UNKNOWN?[0]"));
        assertTrue(check("UNKNOWN![0]"));
    }

    @Test
    void extractsKeysForValidation() {
        Set<String> keys = ConditionEvaluator.extractKeys("(AGE![500])&(TLT?[1148])&(EVT![20001])");
        assertEquals(Set.of("AGE", "TLT", "EVT"), keys);
        assertTrue(ConditionEvaluator.isWellFormed("(AGE![500])&(TLT?[1148])"));
        assertFalse(ConditionEvaluator.isWellFormed("(AGE>1"));
    }
}
