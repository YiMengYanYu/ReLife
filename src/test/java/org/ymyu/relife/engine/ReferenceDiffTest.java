package org.ymyu.relife.engine;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 与参考 TypeScript 引擎的真实执行结果逐字段对比。
 * 金标准由参考仓库 VickScarlet/remake 的真实 core 源码与同一 64 位 LCG 运行生成，
 * 原始夹具见 src/test/resources/golden。
 */
class ReferenceDiffTest {
    private static GameData data;
    private static GameEngine engine;
    private static final GameConfig CFG = GameConfig.defaults();

    @BeforeAll
    static void load() throws Exception {
        data = GameDataLoader.loadBundled();
        engine = new GameEngine(data);
    }

    private static JsonElement resource(String name) throws Exception {
        try (InputStreamReader reader = new InputStreamReader(
                ReferenceDiffTest.class.getResourceAsStream("/golden/" + name), StandardCharsets.UTF_8)) {
            return JsonParser.parseReader(reader);
        }
    }

    @Test
    void serviceFunctionsMatchUpstreamGolden() throws Exception {
        JsonObject service = resource("service_golden.json").getAsJsonObject();

        for (JsonElement el : service.getAsJsonArray("pulls")) {
            JsonObject c = el.getAsJsonObject();
            ProfileState p = new ProfileState();
            p.times = c.get("times").getAsInt();
            int achCount = c.get("achCount").getAsInt();
            for (int i = 0; i < achCount; i++) {
                p.achievements.add(data.achievementList().get(i).id());
            }
            int seed = c.get("seed").getAsInt();
            List<Integer> actual = engine.pullTalents(p, CFG, Rng.lcg(seed));
            assertEquals(jsonIntList(c.getAsJsonArray("result")), actual,
                    "pull mismatch times=" + p.times + " ach=" + achCount + " seed=" + seed);
        }

        for (JsonElement el : service.getAsJsonArray("chara")) {
            JsonObject c = el.getAsJsonObject();
            Rng rng = Rng.lcg(c.get("seed").getAsInt());
            GameEngine.CharaPulls tms = new GameEngine.CharaPulls();
            for (JsonElement be : c.getAsJsonArray("batches")) {
                JsonObject b = be.getAsJsonObject();
                GameEngine.CharaPullResult actual = engine.pullChara(CFG, tms, rng);
                tms = actual.times();
                assertEquals(jsonIntList(b.getAsJsonArray("characters")), actual.characters());
                assertEquals(b.get("times").getAsInt(), tms.times);
                Map<Integer, Integer> expectedDrawns = new LinkedHashMap<>();
                for (JsonElement pair : b.getAsJsonArray("drawns")) {
                    expectedDrawns.put(pair.getAsJsonArray().get(0).getAsInt(), pair.getAsJsonArray().get(1).getAsInt());
                }
                assertEquals(new ArrayList<>(expectedDrawns.entrySet()), new ArrayList<>(tms.drawns.entrySet()));
            }
        }

        for (JsonElement el : service.getAsJsonArray("uniques")) {
            JsonObject c = el.getAsJsonObject();
            BaseChara actual = engine.uniqueGenerate(CFG, Rng.lcg(c.get("seed").getAsInt()));
            JsonObject expected = c.getAsJsonObject("unique");
            assertEquals(expected.get("property").getAsJsonObject().get("CHR").getAsDouble(), actual.charm());
            assertEquals(expected.get("property").getAsJsonObject().get("INT").getAsDouble(), actual.intelligence());
            assertEquals(expected.get("property").getAsJsonObject().get("STR").getAsDouble(), actual.strength());
            assertEquals(expected.get("property").getAsJsonObject().get("MNY").getAsDouble(), actual.money());
            assertEquals(jsonIntList(expected.getAsJsonArray("talent")), actual.talents());
        }
    }

    @Test
    void classicTracesMatchUpstreamGoldenYearByYear() throws Exception {
        JsonArray traces = resource("classic_traces.json").getAsJsonArray();
        assertTrue(traces.size() >= 8);
        for (JsonElement el : traces) {
            runTrace(el.getAsJsonObject(), false);
        }
    }

    @Test
    void celebrityTracesMatchUpstreamGoldenYearByYear() throws Exception {
        JsonArray traces = resource("celebrity_traces.json").getAsJsonArray();
        assertTrue(traces.size() >= 6);
        for (JsonElement el : traces) {
            runTrace(el.getAsJsonObject(), true);
        }
    }

    private void runTrace(JsonObject t, boolean celebrity) {
        int seed = t.get("seed").getAsInt();
        Rng rng = Rng.lcg(seed);
        ProfileState profile = new ProfileState();
        profile.times = celebrity ? 10 : 0;
        GameConfig cfg = CFG;

        List<Integer> selected;
        Map<Prop, Double> initial = new EnumMap<>(Prop.class);
        PickResult pickResult;
        if (celebrity) {
            CharacterDef ch = data.character(t.get("characterId").getAsInt());
            assertNotNull(ch);
            selected = new ArrayList<>(ch.talents());
            pickResult = engine.pickTalents(selected, rng);
            int total = pickResult.additionalPoints();
            int limit = AllocationRules.limit(total, false, cfg.allocationLimit());
            EnumMap<Prop, Integer> bonus = AllocationRules.zeroAllocation();
            assertTrue(AllocationRules.randomize(bonus, total, limit, rng));
            for (Prop p : AllocationRules.ALLOC_PROPS) {
                initial.put(p, AllocationRules.charaProperty(ch.toBase(), p) + bonus.get(p));
            }
            initial.put(Prop.SPIRIT, (double) cfg.initialSpirit());
            assertEquals(t.get("total").getAsInt(), total);
        } else {
            List<Integer> pulled = engine.pullTalents(profile, cfg, rng);
            assertEquals(jsonIntList(t.getAsJsonArray("pulled")), pulled, "pulled seed=" + seed);
            selected = List.of(pulled.get(0), pulled.get(2), pulled.get(4));
            pickResult = engine.pickTalents(selected, rng);
            int total = cfg.basePoints() + pickResult.additionalPoints();
            int limit = AllocationRules.limit(total, true, cfg.allocationLimit());
            EnumMap<Prop, Integer> alloc = AllocationRules.zeroAllocation();
            assertTrue(AllocationRules.randomize(alloc, total, limit, rng), "randomize seed=" + seed);
            for (Prop p : AllocationRules.ALLOC_PROPS) {
                initial.put(p, (double) alloc.get(p));
            }
            initial.put(Prop.SPIRIT, (double) cfg.initialSpirit());
            assertEquals(t.get("total").getAsInt(), total);
            assertEquals(t.getAsJsonObject("allocation").get("charm").getAsInt(), alloc.get(Prop.CHARM));
            assertEquals(t.getAsJsonObject("allocation").get("intelligence").getAsInt(), alloc.get(Prop.INTELLIGENCE));
            assertEquals(t.getAsJsonObject("allocation").get("strength").getAsInt(), alloc.get(Prop.STRENGTH));
            assertEquals(t.getAsJsonObject("allocation").get("money").getAsInt(), alloc.get(Prop.MONEY));
        }
        assertEquals(jsonIntList(t.getAsJsonArray("picked")), selected, "picked seed=" + seed);
        assertPick(t.getAsJsonObject("pickResult"), pickResult, seed);

        GameEngine.StartResult start = engine.start(profile, initial, pickResult.talents());
        assertEquals(jsonIntList(t.getAsJsonObject("start").getAsJsonArray("achievements")), start.achievements());
        assertState(t.getAsJsonObject("start").getAsJsonObject("state"), start.state());
        GameState state = start.state();

        JsonArray years = t.getAsJsonArray("years");
        for (int i = 0; i < years.size(); i++) {
            JsonObject expected = years.get(i).getAsJsonObject();
            GameEngine.NextResult actual = engine.next(state, profile, rng);
            String where = " seed=" + seed + " yearIndex=" + i + " age=" + actual.age();
            assertEquals(expected.get("age").getAsDouble(), actual.age(), "age" + where);
            assertEquals(jsonIntList(expected.getAsJsonArray("events")), actual.events(), "events" + where);
            assertEquals(jsonIntList(expected.getAsJsonArray("talents")), actual.talents(), "talents" + where);
            assertEquals(jsonIntList(expected.getAsJsonArray("achievements")), actual.achievements(), "achievements" + where);
            assertEquals(expected.get("end").getAsBoolean(), actual.end(), "end" + where);
            assertState(expected.getAsJsonObject("stateAfter"), actual.state());
            state = actual.state();
        }
        assertTrue(state.life < 1, "金标准轨迹应已结束");
        assertTrue(t.get("error").isJsonNull(), "金标准轨迹不应含有错误");

        GameEngine.SummaryResult sm = engine.summary(state, profile);
        JsonObject es = t.getAsJsonObject("summary");
        assertEquals(es.get("score").getAsDouble(), sm.summary(), "summary score seed=" + seed);
        assertEquals(jsonIntList(es.getAsJsonArray("achievements")), sm.achievements(), "summary achievements seed=" + seed);
        assertState(es.getAsJsonObject("stateAfter"), sm.state());

        List<Integer> locked = null;
        GameEngine.EndResult en = engine.end(sm.state(), profile, locked);
        JsonObject ee = t.getAsJsonObject("end");
        assertEquals(jsonIntList(ee.getAsJsonArray("achievements")), en.achievements(), "end achievements seed=" + seed);
        assertProfile(ee.getAsJsonObject("profileAfter"), en.profile());
    }

    private static void assertPick(JsonObject expected, PickResult actual, int seed) {
        assertEquals(jsonIntList(expected.getAsJsonArray("talents")), new ArrayList<>(actual.talents()), "pick talents seed=" + seed);
        Map<Integer, List<Integer>> chains = new LinkedHashMap<>();
        for (JsonElement c : expected.getAsJsonArray("chains")) {
            JsonArray pair = c.getAsJsonArray();
            chains.put(pair.get(0).getAsInt(), jsonIntList(pair.get(1).getAsJsonArray()));
        }
        assertEquals(chains, actual.chains(), "pick chains seed=" + seed);
        List<String> source = new ArrayList<>();
        for (AdditionalPoint p : actual.source()) {
            source.add(p.talent() + ":" + p.points());
        }
        List<String> expSource = new ArrayList<>();
        for (JsonElement e : expected.getAsJsonArray("pointsSource")) {
            expSource.add(e.getAsJsonArray().get(0).getAsInt() + ":" + e.getAsJsonArray().get(1).getAsInt());
        }
        assertEquals(expSource, source, "points source seed=" + seed);
        assertEquals(expected.get("points").getAsInt(), actual.additionalPoints());
    }

    private static void assertState(JsonObject e, GameState a) {
        assertProps(e.getAsJsonObject("current"), a.current);
        assertProps(e.getAsJsonObject("highest"), a.highest);
        assertProps(e.getAsJsonObject("lowest"), a.lowest);
        assertEquals(e.get("life").getAsDouble(), a.life, 0.0);
        assertEquals(jsonIntList(e.getAsJsonArray("talents")), new ArrayList<>(a.talents));
        assertEquals(jsonIntList(e.getAsJsonArray("events")), new ArrayList<>(a.events));
        assertEquals(jsonIntList(e.getAsJsonArray("achievements")), new ArrayList<>(a.achievements));
        Map<Integer, Integer> triggers = new LinkedHashMap<>();
        for (JsonElement t : e.getAsJsonArray("talentTriggers")) {
            triggers.put(t.getAsJsonArray().get(0).getAsInt(), t.getAsJsonArray().get(1).getAsInt());
        }
        assertEquals(triggers, new LinkedHashMap<>(a.talentTriggers));
    }

    private static void assertProps(JsonObject e, Properties a) {
        assertEquals(e.get("age").getAsDouble(), a.age(), 0.0);
        assertEquals(e.get("charm").getAsDouble(), a.charm(), 0.0);
        assertEquals(e.get("intelligence").getAsDouble(), a.intelligence(), 0.0);
        assertEquals(e.get("strength").getAsDouble(), a.strength(), 0.0);
        assertEquals(e.get("money").getAsDouble(), a.money(), 0.0);
        assertEquals(e.get("spirit").getAsDouble(), a.spirit(), 0.0);
    }

    private static void assertProfile(JsonObject e, ProfileState p) {
        assertEquals(e.get("times").getAsInt(), p.times);
        if (e.get("locked").isJsonNull()) {
            assertTrue(p.locked.isEmpty());
        } else {
            assertEquals(jsonIntList(e.getAsJsonArray("locked")), p.locked);
        }
        assertEquals(jsonIntList(e.getAsJsonArray("talents")), new ArrayList<>(p.talents));
        assertEquals(jsonIntList(e.getAsJsonArray("events")), new ArrayList<>(p.events));
        assertEquals(jsonIntList(e.getAsJsonArray("achievements")), new ArrayList<>(p.achievements));
        if (e.get("highest").isJsonNull()) {
            assertNull(p.highest);
        } else {
            assertProps(e.getAsJsonObject("highest"), p.highest);
        }
        if (e.get("lowest").isJsonNull()) {
            assertNull(p.lowest);
        } else {
            assertProps(e.getAsJsonObject("lowest"), p.lowest);
        }
    }

    private static List<Integer> jsonIntList(JsonArray arr) {
        List<Integer> out = new ArrayList<>();
        for (JsonElement e : arr) {
            out.add(e.getAsInt());
        }
        return out;
    }
}
