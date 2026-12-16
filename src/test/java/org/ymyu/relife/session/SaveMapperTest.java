package org.ymyu.relife.session;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.ymyu.relife.engine.AllocationRules;
import org.ymyu.relife.engine.BaseChara;
import org.ymyu.relife.engine.GameData;
import org.ymyu.relife.engine.GameDataLoader;
import org.ymyu.relife.engine.GameEngine;
import org.ymyu.relife.engine.GameState;
import org.ymyu.relife.engine.LifeRecord;
import org.ymyu.relife.engine.PickResult;
import org.ymyu.relife.engine.Prop;
import org.ymyu.relife.engine.Properties;
import org.ymyu.relife.engine.Rng;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class SaveMapperTest {
    private static GameData data;
    private static GameEngine engine;
    private static final Gson GSON = new GsonBuilder().serializeNulls().create();
    private static final UUID UUID_A = UUID.fromString("9f0b2f9c-0d1e-4d3a-8b7c-6a5e4f3d2c1b");
    private static final GameConfigHolder CFG = new GameConfigHolder();

    private static final class GameConfigHolder {
        org.ymyu.relife.engine.GameConfig cfg = org.ymyu.relife.engine.GameConfig.defaults();
    }

    @BeforeAll
    static void load() throws Exception {
        data = GameDataLoader.loadBundled();
        engine = new GameEngine(data);
    }

    private PlayerSession roundTrip(PlayerSession s) {
        SavedPlayer dto = SaveMapper.toDto(s);
        String json = GSON.toJson(dto);
        SavedPlayer parsed = GSON.fromJson(json, SavedPlayer.class);
        return SaveMapper.fromDto(UUID_A, parsed, data);
    }

    private static String dtoJson(PlayerSession s) {
        return GSON.toJson(SaveMapper.toDto(s));
    }

    private PlayerSession baseSession() {
        PlayerSession s = new PlayerSession(UUID_A);
        s.profile.times = 7;
        s.profile.locked = new ArrayList<>(List.of(1007));
        s.profile.talents.addAll(List.of(1001, 1007, 1145));
        s.profile.events.addAll(List.of(10001, 10003));
        s.profile.achievements.addAll(List.of(101, 228));
        s.profile.highest = new Properties(88, 12, 15, 9, 8, 6);
        s.profile.lowest = new Properties(0, -2, 1, 0, 0, -1);
        s.uniqueChara = new BaseChara(3, 4, 5, 6, List.of(1007, 1019));
        s.history.add(new LifeRecord(7, 88, 120, new Properties(88, 12, 15, 9, 8, 6),
                List.of(1001, 1007), List.of(101), "2026-12-16 20:00:00"));
        return s;
    }

    @Test
    void homeProfileUniqueAndHistoryRoundTripExactly() {
        PlayerSession s = baseSession();
        s.phase = Phase.HOME;
        PlayerSession back = roundTrip(s);
        assertEquals(dtoJson(s), dtoJson(back));
        assertEquals(s.phase, back.phase);
        assertEquals(s.uniqueChara, back.uniqueChara);
        assertEquals(s.history, back.history);
        assertEquals(s.profile.times, back.profile.times);
        assertEquals(s.profile.locked, back.profile.locked);
        assertEquals(s.profile.highest, back.profile.highest);
    }

    @Test
    void pickPhaseRoundTripsPulledAndSelectionOrder() {
        PlayerSession s = baseSession();
        s.clearRun();
        s.phase = Phase.PICK;
        s.mode = Mode.CLASSIC;
        s.pulledTalents = new ArrayList<>(List.of(1003, 1007, 1019, 1145, 1146, 1004, 1064, 1009, 1001, 1010));
        s.pickedOrder = new ArrayList<>(List.of(1007, 1019, 1145));
        PlayerSession back = roundTrip(s);
        assertEquals(Phase.PICK, back.phase);
        assertEquals(Mode.CLASSIC, back.mode);
        assertEquals(s.pulledTalents, back.pulledTalents);
        assertEquals(s.pickedOrder, back.pickedOrder);
        assertEquals(dtoJson(s), dtoJson(back));
    }

    @Test
    void allocPhaseRoundTripsPickResultChainsAndAllocation() {
        PlayerSession s = baseSession();
        s.clearRun();
        s.phase = Phase.ALLOC;
        s.mode = Mode.CLASSIC;
        s.pulledTalents = new ArrayList<>(List.of(1007, 1145, 1146));
        s.pickedOrder = new ArrayList<>(List.of(1007, 1145, 1146));
        s.pickResult = engine.pickTalents(s.pickedOrder, Rng.lcg(77));
        s.allocation = AllocationRules.zeroAllocation();
        s.allocation.put(Prop.CHARM, 6);
        s.allocation.put(Prop.INTELLIGENCE, 4);
        PlayerSession back = roundTrip(s);
        assertEquals(Phase.ALLOC, back.phase);
        assertEquals(s.pickedOrder, back.pickedOrder);
        assertEquals(new ArrayList<>(s.pickResult.talents()), new ArrayList<>(back.pickResult.talents()));
        assertEquals(s.pickResult.chains(), back.pickResult.chains());
        assertEquals(s.pickResult.additionalPoints(), back.pickResult.additionalPoints());
        assertEquals(s.pickResult.source(), back.pickResult.source());
        assertEquals(s.allocation, back.allocation);
        assertEquals(dtoJson(s), dtoJson(back));
    }

    @Test
    void celebrityCharaAndAllocRoundTripPreservesUniqueAndCounters() {
        PlayerSession s = baseSession();
        s.clearRun();
        s.phase = Phase.CHARA;
        s.mode = Mode.CELEBRITY;
        s.charaTimes = 30;
        s.charaDrawns = new LinkedHashMap<>();
        s.charaDrawns.put(13, 2);
        s.charaDrawns.put(1, 1);
        s.charaPulled = new ArrayList<>(List.of(13, 1, 64));
        s.charaSelectedType = "character";
        s.charaSelectedId = 13;
        s.charaUniqueAvailable = true;
        PlayerSession back = roundTrip(s);
        assertEquals(Phase.CHARA, back.phase);
        assertEquals(Mode.CELEBRITY, back.mode);
        assertEquals(s.charaTimes, back.charaTimes);
        assertEquals(new ArrayList<>(s.charaDrawns.entrySet()), new ArrayList<>(back.charaDrawns.entrySet()));
        assertEquals(s.charaPulled, back.charaPulled);
        assertEquals("character", back.charaSelectedType);
        assertEquals(13, back.charaSelectedId);
        assertTrue(back.charaUniqueAvailable);
        assertNotNull(back.uniqueChara);

        // 进入分配阶段后再往返，返回角色选择时计数与唯一角色仍保留
        GameEngine.CharaPullResult c = engine.pullChara(CFG.cfg, new GameEngine.CharaPulls(), Rng.lcg(3));
        s.charaPulled = new ArrayList<>(c.characters());
        s.charaSelectedType = "character";
        s.charaSelectedId = s.charaPulled.get(0);
        s.phase = Phase.ALLOC;
        s.pickedOrder = new ArrayList<>(data.character(s.charaSelectedId).talents());
        s.pickResult = engine.pickTalents(s.pickedOrder, Rng.lcg(4));
        s.allocation = AllocationRules.zeroAllocation();
        back = roundTrip(s);
        assertEquals(Phase.ALLOC, back.phase);
        assertEquals(s.charaTimes, back.charaTimes);
        assertEquals(s.charaPulled, back.charaPulled);
        assertEquals(s.charaSelectedId, back.charaSelectedId);
        assertTrue(back.charaUniqueAvailable);
        assertEquals(dtoJson(s), dtoJson(back));
    }

    @Test
    void playSummaryAndErrorRoundTripCompleteStateAndLogs() {
        PlayerSession s = baseSession();
        s.clearRun();
        s.mode = Mode.CLASSIC;
        GameEngine.StartResult start = engine.start(s.profile,
                AllocationRules.initialProperties(AllocationRules.zeroAllocation(), 20, 10, true, null, 5),
                List.of(1001, 1002, 1103));
        s.gameState = start.state();
        s.logs = new ArrayList<>();
        Rng rng = Rng.lcg(31);
        for (int i = 0; i < 5 && s.gameState.life >= 1; i++) {
            GameEngine.NextResult r = engine.next(s.gameState, s.profile, rng);
            s.logs.add(new org.ymyu.relife.engine.GameLog(i, r.age(), r.events(), r.talents(), r.achievements(),
                    engine.buildNarratives(r.events(), i, 2026), r.state().current));
            s.gameState = r.state();
        }
        s.phase = Phase.PLAY;
        PlayerSession back = roundTrip(s);
        assertEquals(Phase.PLAY, back.phase);
        assertEquals(dtoJson(s), dtoJson(back));
        assertEquals(s.logs.size(), back.logs.size());
        for (int i = 0; i < s.logs.size(); i++) {
            assertEquals(s.logs.get(i).narratives(), back.logs.get(i).narratives());
            assertEquals(s.logs.get(i).eventIds(), back.logs.get(i).eventIds());
        }

        s.summaryScore = 123;
        s.summaryLocked = new ArrayList<>(List.of(1001));
        s.phase = Phase.SUMMARY;
        back = roundTrip(s);
        assertEquals(Phase.SUMMARY, back.phase);
        assertEquals(123, back.summaryScore);
        assertEquals(List.of(1001), back.summaryLocked);
        assertEquals(dtoJson(s), dtoJson(back));

        s.phase = Phase.ERROR;
        s.errorMessage = "年龄 401 没有满足条件的事件";
        back = roundTrip(s);
        assertEquals(Phase.ERROR, back.phase);
        assertEquals(s.errorMessage, back.errorMessage);
        assertEquals(dtoJson(s), dtoJson(back));
    }

    @Test
    void informationalScreensNormalizeToHomeAndTransientUiStateIsNotPersisted() {
        PlayerSession s = baseSession();
        for (Phase p : List.of(Phase.ACHIEVEMENTS, Phase.THANKS, Phase.HISTORY)) {
            s.phase = p;
            s.uiPage = 9;
            PlayerSession back = roundTrip(s);
            assertEquals(Phase.HOME, back.phase, "screen " + p + " should normalize to HOME");
            assertEquals(0, back.autoPlay ? 1 : 0);
            assertEquals(null, back.confirmKind);
        }
        // 确认浮层与自动播放都是会话内瞬态，不会被持久化
        s.phase = Phase.PLAY;
        s.mode = Mode.CLASSIC;
        s.gameState = engine.start(s.profile,
                AllocationRules.initialProperties(AllocationRules.zeroAllocation(), 20, 10, true, null, 5),
                List.of(1001)).state();
        s.autoPlay = true;
        s.confirmKind = "ABANDON";
        s.uiPage = 4;
        PlayerSession back = roundTrip(s);
        assertEquals(Phase.PLAY, back.phase);
        assertFalse(back.autoPlay);
        assertEquals(null, back.confirmKind);
        assertEquals(0, back.uiPage);
    }

    @Test
    void damagedOrIncompleteDtoFallsBackSafely() {
        SavedPlayer dto = new SavedPlayer();
        dto.profile = null;
        dto.phase = "PLAY";
        dto.state = null;
        dto.mode = "NOT_A_MODE";
        PlayerSession s = SaveMapper.fromDto(UUID_A, dto, data);
        assertEquals(Phase.HOME, s.phase);
        assertEquals(0, s.profile.times);
        assertNotNull(s.profile.talents);
        assertTrue(s.profile.locked.isEmpty());

        SavedPlayer valid = SaveMapper.toDto(baseSession());
        valid.phase = "PICK";
        valid.mode = "CLASSIC";
        valid.pulledTalents = null;
        valid.pickedOrder = new ArrayList<>(List.of(9999));
        PlayerSession p = SaveMapper.fromDto(UUID_A, valid, data);
        assertEquals(Phase.PICK, p.phase);
        assertTrue(p.pulledTalents.isEmpty());
        assertTrue(p.pickedOrder.isEmpty());
    }
}
