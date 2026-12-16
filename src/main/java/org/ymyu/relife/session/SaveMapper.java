package org.ymyu.relife.session;

import org.ymyu.relife.engine.AdditionalPoint;
import org.ymyu.relife.engine.AllocationRules;
import org.ymyu.relife.engine.BaseChara;
import org.ymyu.relife.engine.GameData;
import org.ymyu.relife.engine.GameLog;
import org.ymyu.relife.engine.GameState;
import org.ymyu.relife.engine.LifeRecord;
import org.ymyu.relife.engine.PickResult;
import org.ymyu.relife.engine.ProfileState;
import org.ymyu.relife.engine.Prop;
import org.ymyu.relife.engine.Properties;

import java.util.ArrayList;
import java.util.EnumMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * PlayerSession 与 Gson DTO 之间的映射。所有集合在快照时深拷贝，随后可安全交给写线程。
 */
public final class SaveMapper {
    private SaveMapper() {
    }

    public static SavedPlayer toDto(PlayerSession s) {
        SavedPlayer d = new SavedPlayer();
        d.schemaVersion = SavedPlayer.SCHEMA_VERSION;
        d.profile = toProfile(s.profile);
        Phase persisted = s.phase;
        if (persisted == Phase.ACHIEVEMENTS || persisted == Phase.THANKS || persisted == Phase.HISTORY) {
            persisted = Phase.HOME;
        }
        d.phase = persisted.name();
        d.mode = s.mode == null ? null : s.mode.name();
        d.pulledTalents = new ArrayList<>(s.pulledTalents);
        d.pickedOrder = new ArrayList<>(s.pickedOrder);
        d.pickResult = toPick(s.pickResult);
        d.allocation = toAllocation(s.allocation);
        d.charaTimes = s.charaTimes;
        d.charaDrawns = new ArrayList<>();
        s.charaDrawns.forEach((k, v) -> {
            SavedPlayer.IntPairDto p = new SavedPlayer.IntPairDto();
            p.key = k;
            p.value = v;
            d.charaDrawns.add(p);
        });
        d.charaPulled = new ArrayList<>(s.charaPulled);
        d.charaSelectedType = s.charaSelectedType;
        d.charaSelectedId = s.charaSelectedId;
        d.charaUniqueAvailable = s.charaUniqueAvailable;
        d.state = toState(s.gameState);
        d.logs = new ArrayList<>();
        if (s.logs != null) {
            for (GameLog log : s.logs) {
                d.logs.add(toLog(log));
            }
        }
        d.summaryScore = s.summaryScore;
        d.summaryLocked = new ArrayList<>(s.summaryLocked);
        d.errorMessage = s.errorMessage;
        d.uniqueChara = toChara(s.uniqueChara);
        d.history = new ArrayList<>();
        if (s.history != null) {
            for (LifeRecord record : s.history) {
                d.history.add(toRecord(record));
            }
        }
        return d;
    }

    public static PlayerSession fromDto(UUID uuid, SavedPlayer d, GameData data) {
        PlayerSession s = new PlayerSession(uuid);
        ProfileState profile = fromProfile(d == null ? null : d.profile);
        s.profile.times = profile.times;
        s.profile.locked = profile.locked;
        s.profile.talents = profile.talents;
        s.profile.events = profile.events;
        s.profile.achievements = profile.achievements;
        s.profile.highest = profile.highest;
        s.profile.lowest = profile.lowest;
        if (d == null) {
            return s;
        }
        s.uniqueChara = fromChara(d.uniqueChara);
        if (d.history != null) {
            for (SavedPlayer.LifeRecordDto r : d.history) {
                if (r != null) {
                    s.history.add(fromRecord(r));
                }
            }
        }
        Phase phase;
        try {
            phase = d.phase == null ? Phase.HOME : Phase.valueOf(d.phase);
        } catch (IllegalArgumentException ex) {
            phase = Phase.HOME;
        }
        if (phase == Phase.ACHIEVEMENTS || phase == Phase.THANKS || phase == Phase.HISTORY) {
            phase = Phase.HOME;
        }
        Mode mode = Mode.parse(d.mode);
        s.phase = Phase.HOME;
        switch (phase) {
            case HOME -> s.phase = Phase.HOME;
            case MODE -> s.phase = Phase.MODE;
            case CHARA -> {
                if (mode != Mode.CELEBRITY || d.charaPulled == null || d.charaPulled.isEmpty()) {
                    s.phase = Phase.HOME;
                    break;
                }
                s.mode = mode;
                s.charaTimes = Math.max(0, d.charaTimes);
                s.charaDrawns = new LinkedHashMap<>();
                if (d.charaDrawns != null) {
                    for (SavedPlayer.IntPairDto p : d.charaDrawns) {
                        if (p != null && p.value > 0) {
                            s.charaDrawns.put(p.key, p.value);
                        }
                    }
                }
                s.charaPulled = intList(d.charaPulled);
                s.charaUniqueAvailable = d.charaUniqueAvailable || s.uniqueChara != null;
                s.charaSelectedType = d.charaSelectedType;
                s.charaSelectedId = d.charaSelectedId;
                sanitizeCharaSelection(s, data);
                s.phase = Phase.CHARA;
            }
            case PICK -> {
                if (mode == null) {
                    s.phase = Phase.HOME;
                    break;
                }
                s.mode = mode;
                if (mode == Mode.CLASSIC) {
                    s.pulledTalents = intList(d.pulledTalents);
                }
                LinkedHashSet<Integer> pulled = new LinkedHashSet<>(s.pulledTalents);
                s.pickedOrder = new ArrayList<>();
                if (d.pickedOrder != null) {
                    for (Integer id : d.pickedOrder) {
                        if (id != null && pulled.contains(id) && !s.pickedOrder.contains(id)) {
                            s.pickedOrder.add(id);
                        }
                    }
                }
                s.phase = Phase.PICK;
            }
            case ALLOC -> {
                if (mode == null || d.pickResult == null) {
                    s.phase = Phase.HOME;
                    break;
                }
                s.mode = mode;
                s.pulledTalents = intList(d.pulledTalents);
                s.pickedOrder = intList(d.pickedOrder);
                s.pickResult = fromPick(d.pickResult);
                s.allocation = fromAllocation(d.allocation);
                s.charaSelectedType = d.charaSelectedType;
                s.charaSelectedId = d.charaSelectedId;
                s.charaPulled = intList(d.charaPulled);
                s.charaTimes = Math.max(0, d.charaTimes);
                s.charaDrawns = new LinkedHashMap<>();
                if (d.charaDrawns != null) {
                    for (SavedPlayer.IntPairDto p : d.charaDrawns) {
                        if (p != null && p.value > 0) {
                            s.charaDrawns.put(p.key, p.value);
                        }
                    }
                }
                s.charaUniqueAvailable = d.charaUniqueAvailable;
                s.phase = Phase.ALLOC;
            }
            case PLAY -> {
                if (mode == null || d.state == null) {
                    s.phase = Phase.HOME;
                    break;
                }
                s.mode = mode;
                s.gameState = fromState(d.state);
                s.logs = new ArrayList<>();
                if (d.logs != null) {
                    for (SavedPlayer.LogDto l : d.logs) {
                        if (l != null) {
                            s.logs.add(fromLog(l));
                        }
                    }
                }
                s.playViewLog = -1;
                s.playViewPage = 0;
                s.phase = Phase.PLAY;
            }
            case SUMMARY -> {
                if (mode == null || d.state == null) {
                    s.phase = Phase.HOME;
                    break;
                }
                s.mode = mode;
                s.gameState = fromState(d.state);
                s.logs = new ArrayList<>();
                if (d.logs != null) {
                    for (SavedPlayer.LogDto l : d.logs) {
                        if (l != null) {
                            s.logs.add(fromLog(l));
                        }
                    }
                }
                s.summaryScore = d.summaryScore;
                s.summaryLocked = new ArrayList<>();
                if (d.summaryLocked != null) {
                    for (Integer id : d.summaryLocked) {
                        if (id != null && s.gameState.talents.contains(id) && !s.summaryLocked.contains(id)) {
                            s.summaryLocked.add(id);
                        }
                    }
                }
                s.phase = Phase.SUMMARY;
            }
            case ERROR -> {
                if (mode == null || d.state == null) {
                    s.phase = Phase.HOME;
                    break;
                }
                s.mode = mode;
                s.gameState = fromState(d.state);
                s.logs = new ArrayList<>();
                if (d.logs != null) {
                    for (SavedPlayer.LogDto l : d.logs) {
                        if (l != null) {
                            s.logs.add(fromLog(l));
                        }
                    }
                }
                s.summaryScore = d.summaryScore;
                s.summaryLocked = new ArrayList<>();
                if (d.summaryLocked != null && s.gameState != null) {
                    for (Integer id : d.summaryLocked) {
                        if (id != null && s.gameState.talents.contains(id) && !s.summaryLocked.contains(id)) {
                            s.summaryLocked.add(id);
                        }
                    }
                }
                s.errorMessage = d.errorMessage == null ? "未知的游戏状态错误" : d.errorMessage;
                s.phase = Phase.ERROR;
            }
            default -> s.phase = Phase.HOME;
        }
        s.autoPlay = false;
        s.confirmKind = null;
        return s;
    }

    private static void sanitizeCharaSelection(PlayerSession s, GameData data) {
        if (s.charaSelectedType == null) {
            s.charaSelectedId = null;
            return;
        }
        if ("unique".equals(s.charaSelectedType)) {
            s.charaSelectedId = null;
            if (s.uniqueChara == null) {
                s.charaSelectedType = null;
            }
            return;
        }
        if ("character".equals(s.charaSelectedType)) {
            if (s.charaSelectedId == null || s.charaPulled == null || !s.charaPulled.contains(s.charaSelectedId)) {
                s.charaSelectedType = null;
                s.charaSelectedId = null;
            }
            return;
        }
        s.charaSelectedType = null;
        s.charaSelectedId = null;
    }

    private static SavedPlayer.ProfileDto toProfile(ProfileState p) {
        SavedPlayer.ProfileDto d = new SavedPlayer.ProfileDto();
        d.times = p.times;
        d.locked = new ArrayList<>(p.locked);
        d.talents = new ArrayList<>(p.talents);
        d.events = new ArrayList<>(p.events);
        d.achievements = new ArrayList<>(p.achievements);
        d.highest = toProps(p.highest);
        d.lowest = toProps(p.lowest);
        return d;
    }

    private static ProfileState fromProfile(SavedPlayer.ProfileDto d) {
        ProfileState p = new ProfileState();
        if (d == null) {
            return p;
        }
        p.times = Math.max(0, d.times);
        p.locked = intList(d.locked);
        p.talents = new LinkedHashSet<>(intList(d.talents));
        p.events = new LinkedHashSet<>(intList(d.events));
        p.achievements = new LinkedHashSet<>(intList(d.achievements));
        p.highest = fromProps(d.highest);
        p.lowest = fromProps(d.lowest);
        return p;
    }

    private static SavedPlayer.PropDto toProps(Properties p) {
        if (p == null) {
            return null;
        }
        SavedPlayer.PropDto d = new SavedPlayer.PropDto();
        d.age = p.age();
        d.charm = p.charm();
        d.intelligence = p.intelligence();
        d.strength = p.strength();
        d.money = p.money();
        d.spirit = p.spirit();
        return d;
    }

    private static Properties fromProps(SavedPlayer.PropDto d) {
        if (d == null) {
            return null;
        }
        return new Properties(d.age, d.charm, d.intelligence, d.strength, d.money, d.spirit);
    }

    private static SavedPlayer.PickDto toPick(PickResult p) {
        if (p == null) {
            return null;
        }
        SavedPlayer.PickDto d = new SavedPlayer.PickDto();
        d.talents = new ArrayList<>(p.talents());
        d.chains = new ArrayList<>();
        p.chains().forEach((k, v) -> {
            SavedPlayer.ChainDto c = new SavedPlayer.ChainDto();
            c.original = k;
            c.replacements = new ArrayList<>(v);
            d.chains.add(c);
        });
        d.source = new ArrayList<>();
        for (AdditionalPoint a : p.source()) {
            SavedPlayer.PointDto pd = new SavedPlayer.PointDto();
            pd.talent = a.talent();
            pd.points = a.points();
            d.source.add(pd);
        }
        d.additionalPoints = p.additionalPoints();
        return d;
    }

    private static PickResult fromPick(SavedPlayer.PickDto d) {
        LinkedHashSet<Integer> talents = new LinkedHashSet<>(intList(d.talents));
        LinkedHashMap<Integer, List<Integer>> chains = new LinkedHashMap<>();
        if (d.chains != null) {
            for (SavedPlayer.ChainDto c : d.chains) {
                if (c != null) {
                    chains.put(c.original, intList(c.replacements));
                }
            }
        }
        List<AdditionalPoint> source = new ArrayList<>();
        if (d.source != null) {
            for (SavedPlayer.PointDto p : d.source) {
                if (p != null) {
                    source.add(new AdditionalPoint(p.talent, p.points));
                }
            }
        }
        return new PickResult(talents, chains, source, d.additionalPoints);
    }

    private static SavedPlayer.AllocationDto toAllocation(Map<Prop, Integer> alloc) {
        SavedPlayer.AllocationDto d = new SavedPlayer.AllocationDto();
        d.charm = alloc.getOrDefault(Prop.CHARM, 0);
        d.intelligence = alloc.getOrDefault(Prop.INTELLIGENCE, 0);
        d.strength = alloc.getOrDefault(Prop.STRENGTH, 0);
        d.money = alloc.getOrDefault(Prop.MONEY, 0);
        return d;
    }

    private static EnumMap<Prop, Integer> fromAllocation(SavedPlayer.AllocationDto d) {
        EnumMap<Prop, Integer> a = AllocationRules.zeroAllocation();
        if (d != null) {
            a.put(Prop.CHARM, d.charm);
            a.put(Prop.INTELLIGENCE, d.intelligence);
            a.put(Prop.STRENGTH, d.strength);
            a.put(Prop.MONEY, d.money);
        }
        return a;
    }

    private static SavedPlayer.StateDto toState(GameState s) {
        if (s == null) {
            return null;
        }
        SavedPlayer.StateDto d = new SavedPlayer.StateDto();
        d.current = toProps(s.current);
        d.highest = toProps(s.highest);
        d.lowest = toProps(s.lowest);
        d.life = s.life;
        d.talents = new ArrayList<>(s.talents);
        d.events = new ArrayList<>(s.events);
        d.achievements = new ArrayList<>(s.achievements);
        d.talentTriggers = new ArrayList<>();
        s.talentTriggers.forEach((k, v) -> {
            SavedPlayer.IntPairDto p = new SavedPlayer.IntPairDto();
            p.key = k;
            p.value = v;
            d.talentTriggers.add(p);
        });
        return d;
    }

    private static GameState fromState(SavedPlayer.StateDto d) {
        Properties cur = fromProps(d.current);
        Properties high = fromProps(d.highest);
        Properties low = fromProps(d.lowest);
        if (cur == null) {
            cur = new Properties(-1, 0, 0, 0, 0, 0);
        }
        if (high == null) {
            high = cur;
        }
        if (low == null) {
            low = cur;
        }
        LinkedHashMap<Integer, Integer> triggers = new LinkedHashMap<>();
        if (d.talentTriggers != null) {
            for (SavedPlayer.IntPairDto p : d.talentTriggers) {
                if (p != null) {
                    triggers.put(p.key, p.value);
                }
            }
        }
        return new GameState(cur, high, low, d.life,
                new LinkedHashSet<>(intList(d.talents)),
                new LinkedHashSet<>(intList(d.events)),
                new LinkedHashSet<>(intList(d.achievements)),
                triggers);
    }

    private static SavedPlayer.LogDto toLog(GameLog l) {
        SavedPlayer.LogDto d = new SavedPlayer.LogDto();
        d.index = l.index();
        d.age = l.age();
        d.eventIds = new ArrayList<>(l.eventIds());
        d.talentIds = new ArrayList<>(l.talentIds());
        d.achievementIds = new ArrayList<>(l.achievementIds());
        d.narratives = new ArrayList<>(l.narratives());
        d.propsAfter = toProps(l.propsAfter());
        return d;
    }

    private static GameLog fromLog(SavedPlayer.LogDto d) {
        return new GameLog(d.index, d.age, intList(d.eventIds), intList(d.talentIds),
                intList(d.achievementIds), stringList(d.narratives), fromProps(d.propsAfter));
    }

    private static SavedPlayer.BaseCharaDto toChara(BaseChara c) {
        if (c == null) {
            return null;
        }
        SavedPlayer.BaseCharaDto d = new SavedPlayer.BaseCharaDto();
        d.charm = c.charm();
        d.intelligence = c.intelligence();
        d.strength = c.strength();
        d.money = c.money();
        d.talents = new ArrayList<>(c.talents());
        return d;
    }

    private static BaseChara fromChara(SavedPlayer.BaseCharaDto d) {
        if (d == null) {
            return null;
        }
        return new BaseChara(d.charm, d.intelligence, d.strength, d.money, intList(d.talents));
    }

    private static SavedPlayer.LifeRecordDto toRecord(LifeRecord r) {
        SavedPlayer.LifeRecordDto d = new SavedPlayer.LifeRecordDto();
        d.runNumber = r.runNumber();
        d.age = r.age();
        d.summary = r.summary();
        d.highest = toProps(r.highest());
        d.talents = new ArrayList<>(r.talents());
        d.achievements = new ArrayList<>(r.achievements());
        d.finishedAt = r.finishedAt();
        return d;
    }

    private static LifeRecord fromRecord(SavedPlayer.LifeRecordDto d) {
        Properties highest = fromProps(d.highest);
        if (highest == null) {
            highest = Properties.ZERO;
        }
        return new LifeRecord(d.runNumber, d.age, d.summary, highest,
                intList(d.talents), intList(d.achievements), d.finishedAt == null ? "" : d.finishedAt);
    }

    private static List<Integer> intList(List<Integer> src) {
        List<Integer> out = new ArrayList<>();
        if (src != null) {
            for (Integer i : src) {
                if (i != null) {
                    out.add(i);
                }
            }
        }
        return out;
    }

    private static List<String> stringList(List<String> src) {
        List<String> out = new ArrayList<>();
        if (src != null) {
            for (String s : src) {
                if (s != null) {
                    out.add(s);
                }
            }
        }
        return out;
    }
}
