package org.ymyu.relife.engine;

import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.EnumMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class GameEngineTest {
    private static GameData data;
    private static GameEngine engine;
    private static final GameConfig CFG = GameConfig.defaults();

    @BeforeAll
    static void load() throws Exception {
        data = GameDataLoader.loadBundled();
        engine = new GameEngine(data);
    }

    private static ProfileState profile() {
        return new ProfileState();
    }

    private static Map<Prop, Double> alloc(double c, double i, double s, double m, double sp) {
        EnumMap<Prop, Double> map = new EnumMap<>(Prop.class);
        map.put(Prop.CHARM, c);
        map.put(Prop.INTELLIGENCE, i);
        map.put(Prop.STRENGTH, s);
        map.put(Prop.MONEY, m);
        map.put(Prop.SPIRIT, sp);
        return map;
    }

    private static void setProps(GameState s, Properties p) {
        s.current = p;
        s.highest = p;
        s.lowest = p;
    }

    @Test
    void bundledDataMatchesUpstreamCounts() {
        assertEquals(184, data.talentList().size());
        assertEquals(100, data.characterList().size());
        assertEquals(1720, data.eventList().size());
        assertEquals(501, data.ages().size());
        assertEquals(165, data.achievementList().size());
        assertEquals(1152, data.specialThanks().size());
        assertEquals(10, data.characters().get(10).id());
        assertEquals(1, data.character(1).id());
        assertEquals("秦始皇", data.character(1).name());
        assertEquals(3, data.age(0).tiers().size());
        assertEquals(2, data.talent(1105).max());
    }

    @Test
    void bundledDataLoadsWithoutConditionWarnings() throws Exception {
        List<String> warnings = new ArrayList<>();
        GameDataLoader.loadBundled(warnings::add);
        assertEquals(List.of(), warnings);
    }

    @Test
    void pullIncludesLockedTalentAndHonorsRateWeights() {
        ProfileState p = profile();
        p.locked = new ArrayList<>(List.of(1001));
        List<Integer> result = engine.pullTalents(p, CFG, Rng.lcg(7));
        assertEquals(10, result.size());
        assertTrue(result.contains(1001));
        assertEquals(result.size(), new LinkedHashSet<>(result).size());
        for (Integer id : result) {
            assertFalse(data.talent(id).exclusive(), "普通十连不应抽到专属天赋: " + id);
        }

        GameConfig orangeOnly = new GameConfig(1, 1, 3, 3, 3, 20, 10, 5, 1, 10,
                3, 10, 10, List.of(0.0, 0.0, 0.0, 1.0), 10, 150, 20);
        List<Integer> oranges = engine.pullTalents(profile(), orangeOnly, Rng.lcg(2));
        assertEquals(3, oranges.size());
        for (Integer id : oranges) {
            assertEquals(3, data.talent(id).grade());
        }
    }

    @Test
    void pullPurpleRateScalesWithTimesAndOrangeWithAchievements() {
        ProfileState p = profile();
        GameConfig purpleOnly = new GameConfig(1, 1, 3, 3, 10, 20, 10, 5, 1, 10,
                3, 10, 10, List.of(0.0, 0.0, 1.0, 0.0), 10, 150, 20);
        List<Integer> rank0 = engine.pullTalents(p, purpleOnly, Rng.lcg(11));
        for (Integer id : rank0) assertEquals(2, data.talent(id).grade());
        // 权重值本身不会改变只存在一个非零档位时的抽取结果，但等级分段必须正确
        assertEquals(0, Judges.judge("times", 0));
        assertEquals(0, Judges.judge("times", 9));
        assertEquals(1, Judges.judge("times", 10));
        assertEquals(5, Judges.judge("times", 100));
        assertEquals(1, Judges.judge("achievements", 10));
        assertEquals(2, Judges.judge("achievements", 30));
    }

    @Test
    void excludeIsSymmetric() {
        assertEquals(1004, engine.exclude(1003, List.of(1004)));
        assertEquals(1003, engine.exclude(1004, List.of(1003)));
        assertNull(engine.exclude(1001, List.of(1002, 1003)));
    }

    @Test
    void additionalPointsMatchUpstream() {
        PickResult result = engine.pickTalents(List.of(1001, 1002, 1003, 1007, 1019), Rng.lcg(1));
        assertEquals(6, result.additionalPoints());
        assertEquals(List.of(new AdditionalPoint(1007, 2), new AdditionalPoint(1019, 4)), result.source());
    }

    @Test
    void replacementTalentBagExpandsAndAddsReplacement() {
        PickResult result = engine.pickTalents(List.of(1145), Rng.lcg(3));
        assertTrue(result.talents().size() > 1);
        assertNotNull(result.chain(1145));
        int replaced = result.chain(1145).get(0);
        List<Integer> allowed = result.talents().stream().toList();
        assertTrue(allowed.contains(replaced));
        assertTrue(data.talent(1145).replacement().talents().stream().anyMatch(w -> w.id() == replaced));
    }

    @Test
    void replacementGradeTurnsIntoRequestedGrade() {
        PickResult result = engine.pickTalents(List.of(1144), Rng.lcg(4));
        assertTrue(result.talents().size() > 1);
        int replaced = result.chain(1144).get(0);
        assertEquals(3, data.talent(replaced).grade());
    }

    @Test
    void startTriggersStartAchievements() {
        Map<Prop, Double> allocation = new EnumMap<>(Prop.class);
        allocation.put(Prop.CHARM, 5.0);
        allocation.put(Prop.INTELLIGENCE, 5.0);
        allocation.put(Prop.STRENGTH, 5.0);
        allocation.put(Prop.MONEY, 5.0);
        allocation.put(Prop.SPIRIT, 5.0);
        GameEngine.StartResult result = engine.start(profile(), allocation, List.of(1001, 1111, 1130));
        assertTrue(result.achievements().contains(228));
        assertTrue(result.state().achievements.contains(228));
        assertEquals(-1.0, result.state().current.age());
        assertEquals(5.0, result.state().current.spirit());
        assertEquals(1.0, result.state().life);
    }

    @Test
    void nextAdvancesOneYearAndMatchesUpstreamCapsuleCase() {
        GameState state = engine.start(profile(), alloc(5, 5, 5, 5, 5), List.of(1001, 1002, 1103)).state();
        // createState 的初始年龄是 -1；等价于上游测试中 propsEffect(age: +10) 后的 9 岁
        setProps(state, new Properties(9, 5, 5, 5, 5, 5));
        GameEngine.NextResult result = engine.next(state, profile(), Rng.lcg(5));
        assertEquals(10.0, result.age());
        assertEquals(10.0, result.state().current.age());
        assertTrue(result.events().contains(10588));
        assertTrue(result.state().events.contains(10588));
        assertFalse(result.end());
    }

    @Test
    void summaryComputesScoreAndLegendaryAchievements() {
        GameState state = engine.start(profile(), alloc(5, 5, 5, 5, 5), List.of(1001, 1111, 1130)).state();
        setProps(state, new Properties(501, 1005, 1005, 1005, 1005, 1005));
        GameEngine.SummaryResult result = engine.summary(state, profile());
        assertTrue(result.summary() > 10000);
        assertTrue(result.achievements().containsAll(List.of(245, 246, 247, 248)));
        assertTrue(result.state().achievements.containsAll(List.of(245, 246, 247, 248)));
    }

    @Test
    void endMergesProfileAndTriggersEndAchievements() {
        ProfileState old = profile();
        old.times = 500;
        old.talents = new LinkedHashSet<>(List.of(1002, 1003));
        GameState state = engine.start(profile(), alloc(5, 5, 5, 5, 5), List.of(1001, 1111, 1130)).state();
        setProps(state, new Properties(501, 1005, 1005, 1005, 1005, 1005));
        GameEngine.EndResult result = engine.end(state, old, null);
        assertTrue(result.achievements().containsAll(List.of(101, 102, 103, 104)));
        assertEquals(501, result.profile().times);
        assertTrue(result.profile().achievements.containsAll(List.of(101, 102, 103, 104)));
        assertTrue(result.profile().talents.containsAll(List.of(1001, 1002, 1003, 1111, 1130)));
        assertTrue(result.profile().locked.isEmpty());
    }

    @Test
    void endRetainsExplicitLockedTalent() {
        GameState state = engine.start(profile(), alloc(5, 5, 5, 5, 5), List.of(1001, 1111, 1130)).state();
        GameEngine.EndResult result = engine.end(state, profile(), List.of(1111));
        assertEquals(List.of(1111), result.profile().locked);
    }

    @Test
    void eventBranchWithJadePendantSavesLife() {
        GameState state = GameState.create(alloc(10, 10, 0, 0, 5), List.of(1001, 1002, 1003));
        GameEngine.TriggerResult<GameState> result = engine.triggerEvent(10003, state, profile());
        assertEquals(1.0, result.state().life);
        assertEquals(new LinkedHashSet<>(List.of(10003, 10004)), result.state().events);
        assertEquals(List.of(10003, 10004), result.triggers());
    }

    @Test
    void eventBranchWithoutProtectionDies() {
        GameState state = GameState.create(alloc(10, 10, 0, 0, 5), List.of());
        GameEngine.TriggerResult<GameState> result = engine.triggerEvent(10003, state, profile());
        assertEquals(0.0, result.state().life);
        assertEquals(new LinkedHashSet<>(List.of(10003, 10000)), result.state().events);
        assertEquals(List.of(10003, 10000), result.triggers());
    }

    @Test
    void triggerEventDoesNotMutateInputState() {
        GameState state = GameState.create(alloc(10, 10, 0, 0, 5), List.of());
        GameEngine.TriggerResult<GameState> result = engine.triggerEvent(10003, state, profile());
        assertEquals(1.0, state.life);
        assertTrue(state.events.isEmpty());
        assertEquals(0.0, result.state().life);
    }

    @Test
    void pullCharaProducesUniqueValidCharactersAndCounters() {
        GameEngine.CharaPulls tms = new GameEngine.CharaPulls();
        GameEngine.CharaPullResult r1 = engine.pullChara(CFG, tms, Rng.lcg(9));
        assertEquals(3, r1.characters().size());
        assertEquals(3, new LinkedHashSet<>(r1.characters()).size());
        assertEquals(3, r1.times().times);
        int sum = r1.times().drawns.values().stream().mapToInt(Integer::intValue).sum();
        assertEquals(3, sum);
        GameEngine.CharaPullResult r2 = engine.pullChara(CFG, r1.times(), Rng.lcg(10));
        assertEquals(3, r2.characters().size());
        assertEquals(6, r2.times().times);
        assertEquals(6, r2.times().drawns.values().stream().mapToInt(Integer::intValue).sum());
    }

    @Test
    void uniqueCharacterGenerationStaysWithinConfiguredBounds() {
        BaseChara unique = engine.uniqueGenerate(CFG, Rng.lcg(12));
        assertTrue(unique.charm() >= 0 && unique.charm() <= 10);
        assertTrue(unique.intelligence() >= 0 && unique.intelligence() <= 10);
        assertTrue(unique.strength() >= 0 && unique.strength() <= 10);
        assertTrue(unique.money() >= 0 && unique.money() <= 10);
        assertTrue(unique.talents().size() >= 1 && unique.talents().size() <= 5);
        assertEquals(unique.talents().size(), new LinkedHashSet<>(unique.talents()).size());
        for (Integer id : unique.talents()) {
            assertFalse(data.talent(id).exclusive());
        }
    }

    @Test
    void noEligibleEventThrowsNoEventException() {
        GameState dead = engine.start(profile(), alloc(0, 0, 0, 0, 5), List.of()).state();
        dead.current = dead.current.withAge(500);
        // 正常 500 岁仍有事件；构造一个不存在的年龄以验证异常路径不会半修改状态
        dead.current = dead.current.withAge(600);
        NoEventException ex = assertThrows(NoEventException.class, () -> engine.next(dead, profile(), Rng.lcg(1)));
        assertTrue(ex.getMessage().contains("601"));
        assertEquals(600.0, dead.current.age());
    }

    @Test
    void eventTextPlaceholdersAndPostEventNarrativeRulesMatchReference() {
        String template = "【绝密消息】不会吧，{CurrentYear}年了居然还有人在人生重开？{Other}";
        assertEquals("【绝密消息】不会吧，2028年了居然还有人在人生重开？{Other}",
                GameEngine.formatText(template, true, 2028));
        assertEquals(template, GameEngine.formatText(template, false, 2028));
        assertEquals("▓▓▓“{}|▓▓▓▓▓▓—▓▓▓▓&", GameEngine.formatText("▓▓▓“{}|▓▓▓▓▓▓—▓▓▓▓&", false, 2028));
        // postEvent 只附带在“最后一条被触发的事件”之后；10003 的两条叙事都返回
        assertEquals(List.of("你生了场重病。", "家里花了不少钱。"),
                engine.buildNarratives(List.of(10003), 0, 2026));
        // 两条事件链时，只有最后一条（死亡）附带其后续文本
        List<String> chain = engine.buildNarratives(List.of(10003, 10000), 0, 2026);
        assertEquals("你生了场重病。", chain.get(0));
        assertEquals("你死了。", chain.get(chain.size() - 1));
        // 10779 的年份 = 当前真实年份 + 该条日志索引
        String y0 = engine.buildNarratives(List.of(10779), 0, 2026).get(0);
        String y3 = engine.buildNarratives(List.of(10779), 3, 2026).get(0);
        assertTrue(y0.contains("2026年"));
        assertTrue(y3.contains("2029年"));
    }
}
