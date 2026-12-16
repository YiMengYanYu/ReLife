package org.ymyu.relife.engine;

import java.util.ArrayList;
import java.util.Collections;
import java.util.EnumMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 纯 Java 人生模拟引擎，直接对应参考仓库 packages/core/src 下的规则实现。
 * 不依赖任何 Bukkit/Spigot 类型，可在单元测试中独立运行。
 */
public final class GameEngine {
    public static final String OPP_START = "START";
    public static final String OPP_TRAJECTORY = "TRAJECTORY";
    public static final String OPP_SUMMARY = "SUMMARY";
    public static final String OPP_END = "END";
    private static final Pattern PLACEHOLDER = Pattern.compile("\\{([^}]+)}");
    private static final Prop[] RANDOM_PROPS = {
            Prop.MONEY, Prop.STRENGTH, Prop.INTELLIGENCE, Prop.CHARM, Prop.SPIRIT
    };
    private static final List<WeightedId> UNIQUE_PROP_WEIGHTS = wg(0, 10);
    private static final List<WeightedId> UNIQUE_TALENT_WEIGHTS = wg(1, 5);

    private final GameData data;
    private final Map<Integer, List<Integer>> gradePools;

    public GameEngine(GameData data) {
        this.data = data;
        LinkedHashMap<Integer, List<Integer>> pools = new LinkedHashMap<>();
        for (int g = 0; g <= 3; g++) {
            pools.put(g, new ArrayList<>());
        }
        for (Talent t : data.talentList()) {
            if (!t.exclusive() && t.grade() >= 0 && t.grade() <= 3) {
                pools.get(t.grade()).add(t.id());
            }
        }
        LinkedHashMap<Integer, List<Integer>> frozen = new LinkedHashMap<>();
        pools.forEach((g, ids) -> frozen.put(g, List.copyOf(ids)));
        this.gradePools = Collections.unmodifiableMap(frozen);
    }

    public GameData data() {
        return data;
    }

    private static List<WeightedId> wg(int s, int e) {
        int length = e - s + 1;
        List<WeightedId> result = new ArrayList<>();
        for (int i = 0; i < length; i++) {
            result.add(new WeightedId(s + i, Math.min(i + 1, length - i)));
        }
        return List.copyOf(result);
    }

    // ------------------------------------------------------------------
    // 结果对象
    // ------------------------------------------------------------------
    public record TriggerResult<T>(T state, List<Integer> triggers) {
    }

    public record NextResult(
            GameState state,
            double age,
            List<Integer> achievements,
            List<Integer> events,
            List<Integer> talents,
            boolean end
    ) {
    }

    public record StartResult(GameState state, List<Integer> achievements) {
    }

    public record SummaryResult(GameState state, double summary, List<Integer> achievements) {
    }

    public record EndResult(ProfileState profile, List<Integer> achievements) {
    }

    public static final class CharaPulls {
        public int times;
        public LinkedHashMap<Integer, Integer> drawns;

        public CharaPulls() {
            this(0, new LinkedHashMap<>());
        }

        public CharaPulls(int times, Map<Integer, Integer> drawns) {
            this.times = times;
            this.drawns = new LinkedHashMap<>(drawns);
        }

        public CharaPulls copy() {
            return new CharaPulls(times, drawns);
        }
    }

    public record CharaPullResult(List<Integer> characters, CharaPulls times) {
    }

    // ------------------------------------------------------------------
    // 扁平状态与数值工具
    // ------------------------------------------------------------------
    public FlatState flat(GameState game, ProfileState profile) {
        return key -> switch (key) {
            case "AGE" -> game.current.age();
            case "CHR" -> game.current.charm();
            case "INT" -> game.current.intelligence();
            case "STR" -> game.current.strength();
            case "MNY" -> game.current.money();
            case "SPR" -> game.current.spirit();
            case "HAGE" -> game.highest.age();
            case "HCHR" -> game.highest.charm();
            case "HINT" -> game.highest.intelligence();
            case "HSTR" -> game.highest.strength();
            case "HMNY" -> game.highest.money();
            case "HSPR" -> game.highest.spirit();
            case "LAGE" -> game.lowest.age();
            case "LCHR" -> game.lowest.charm();
            case "LINT" -> game.lowest.intelligence();
            case "LSTR" -> game.lowest.strength();
            case "LMNY" -> game.lowest.money();
            case "LSPR" -> game.lowest.spirit();
            case "LIF" -> game.life;
            case "TLT" -> game.talents;
            case "EVT" -> game.events;
            case "TMS" -> (double) profile.times;
            case "AEVT" -> profile.events;
            case "ATLT" -> profile.talents;
            case "AACH" -> profile.achievements;
            case "SUM" -> summaryOf(game);
            default -> null;
        };
    }

    public static double summaryOf(GameState state) {
        Properties h = state.highest;
        double others = h.charm() + h.intelligence() + h.strength() + h.money() + h.spirit();
        return Math.floor(others * 2.0 + h.age() / 2.0);
    }

    public static Integer pick(List<Integer> items, Rng rng) {
        if (items.isEmpty()) {
            return null;
        }
        int index = (int) rng.random(items.size() - 1, 0);
        if (index < 0) {
            index = 0;
        } else if (index >= items.size()) {
            index = items.size() - 1;
        }
        return items.get(index);
    }

    public static Integer pickWeight(List<WeightedId> items, Rng rng) {
        if (items.isEmpty()) {
            return null;
        }
        double totalWeight = 0;
        for (WeightedId item : items) {
            totalWeight += item.weight();
        }
        double mark = rng.random(totalWeight - 1, 0);
        for (WeightedId item : items) {
            if (mark < item.weight()) {
                return item.id();
            }
            mark -= item.weight();
        }
        return null;
    }

    private static void applyPropsEffect(GameState state, Map<Prop, Double> effect) {
        for (Prop prop : Prop.values()) {
            Double delta = effect.get(prop);
            if (delta == null || delta == 0.0) {
                continue;
            }
            double newValue = state.current.get(prop) + delta;
            state.current = state.current.with(prop, newValue);
            state.highest = state.highest.with(prop, Math.max(state.highest.get(prop), newValue));
            state.lowest = state.lowest.with(prop, Math.min(state.lowest.get(prop), newValue));
        }
    }

    private static void applyAgeEffect(GameState state, double delta) {
        if (delta == 0.0) {
            return;
        }
        double newValue = state.current.age() + delta;
        state.current = state.current.withAge(newValue);
        state.highest = state.highest.withAge(Math.max(state.highest.age(), newValue));
        state.lowest = state.lowest.withAge(Math.min(state.lowest.age(), newValue));
    }

    // ------------------------------------------------------------------
    // 天赋抽取
    // ------------------------------------------------------------------
    public List<Integer> pullTalents(ProfileState profile, GameConfig cfg, Rng rng) {
        double[] additions = {1, 1, 1, 1};
        int timesLevel = Judges.judge("times", profile.times);
        additions[2] *= (timesLevel + 1);
        int achievementLevel = Judges.judge("achievements", profile.achievements.size());
        additions[3] *= (achievementLevel + 1);

        List<WeightedId> rates = new ArrayList<>();
        for (int grade = 0; grade < 4; grade++) {
            rates.add(new WeightedId(grade, Math.max(cfg.rate(grade) * additions[grade], 0)));
        }

        List<Integer> result = new ArrayList<>();
        Integer[] pickedGrades = new Integer[4];
        for (int i = 0; i < 4; i++) pickedGrades[i] = 0;
        if (!profile.locked.isEmpty()) {
            result.addAll(profile.locked);
            if (result.size() >= cfg.talentPullCount()) {
                return result;
            }
            for (Integer id : profile.locked) {
                Talent t = data.talent(id);
                if (t != null) {
                    pickedGrades[t.grade()] = pickedGrades[t.grade()] + 1;
                }
            }
        }

        Map<Integer, LinkedHashSet<Integer>> pools = new LinkedHashMap<>();
        for (int grade = 0; grade < 4; grade++) {
            pools.put(grade, new LinkedHashSet<>(gradePools.get(grade)));
        }
        if (!profile.locked.isEmpty()) {
            for (Integer id : profile.locked) {
                Talent t = data.talent(id);
                if (t != null && t.grade() >= 0 && t.grade() <= 3) {
                    pools.get(t.grade()).remove(id);
                }
            }
        }

        for (int remaining = cfg.talentPullCount() - result.size(); remaining > 0; remaining--) {
            Integer pickedGrade = pickWeight(rates, rng);
            int grade = pickedGrade == null ? 0 : pickedGrade;
            if (grade < 0 || grade > 3) {
                grade = 0;
            }
            LinkedHashSet<Integer> pool = pools.get(grade);
            if (pool.isEmpty()) {
                continue;
            }
            List<Integer> candidates = new ArrayList<>(pool);
            Integer id = pick(candidates, rng);
            if (id == null) {
                continue;
            }
            result.add(id);
            pool.remove(id);
        }
        return result;
    }

    // ------------------------------------------------------------------
    // 天赋互斥、盲盒替换、额外属性点
    // ------------------------------------------------------------------
    public Integer exclude(int talentId, Iterable<Integer> list) {
        Talent talent = data.talent(talentId);
        if (talent == null) {
            return null;
        }
        for (Integer other : list) {
            if (other == null) {
                continue;
            }
            if (talent.exclude().contains(other)) {
                return other;
            }
            Talent otherTalent = data.talent(other);
            if (otherTalent != null && otherTalent.exclude().contains(talentId)) {
                return other;
            }
        }
        return null;
    }

    private List<Integer> chainReplace(int talentId, Set<Integer> current, Rng rng) {
        Talent talent = data.talent(talentId);
        if (talent == null || talent.replacement() == null) {
            return null;
        }
        Replacement r = talent.replacement();
        Integer picked = null;
        if (!r.talents().isEmpty()) {
            List<WeightedId> filtered = new ArrayList<>();
            for (WeightedId candidate : r.talents()) {
                if (current.contains(candidate.id())) {
                    continue;
                }
                if (exclude(candidate.id(), current) != null) {
                    continue;
                }
                filtered.add(candidate);
            }
            picked = pickWeight(filtered, rng);
        } else if (r.grade() != null && r.grade() != 0) {
            List<Integer> filtered = new ArrayList<>();
            for (Integer id : gradePools.getOrDefault(r.grade(), List.of())) {
                if (current.contains(id)) {
                    continue;
                }
                if (exclude(id, current) != null) {
                    continue;
                }
                filtered.add(id);
            }
            picked = pick(filtered, rng);
        }
        if (picked == null) {
            return null;
        }
        LinkedHashSet<Integer> nextSet = new LinkedHashSet<>(current);
        nextSet.add(picked);
        List<Integer> chain = new ArrayList<>();
        chain.add(picked);
        List<Integer> next = chainReplace(picked, nextSet, rng);
        if (next != null) {
            chain.addAll(next);
        }
        return chain;
    }

    public PickResult pickTalents(List<Integer> pickedOriginal, Rng rng) {
        LinkedHashSet<Integer> set = new LinkedHashSet<>(pickedOriginal);
        LinkedHashMap<Integer, List<Integer>> chains = new LinkedHashMap<>();
        for (Integer talent : pickedOriginal) {
            List<Integer> chain = chainReplace(talent, set, rng);
            if (chain == null) {
                continue;
            }
            chains.put(talent, chain);
            set.addAll(chain);
        }
        List<AdditionalPoint> source = new ArrayList<>();
        int total = 0;
        for (Integer id : set) {
            Talent t = data.talent(id);
            if (t == null || t.points() == null || t.points() == 0) {
                continue;
            }
            source.add(new AdditionalPoint(id, t.points()));
            total += t.points();
        }
        return new PickResult(set, chains, source, total);
    }

    // ------------------------------------------------------------------
    // 名人模式：角色抽取与唯一角色生成
    // ------------------------------------------------------------------
    private List<WeightedId> deriveCharacterWeightMap(int times, int knife, Map<Integer, Integer> drawns) {
        int max = 0;
        for (Integer count : drawns.values()) {
            if (count != null && count > max) {
                max = count;
            }
        }
        int divisor = knife == 0 ? 1 : knife;
        int base = times - knife * Math.floorDiv(times - max, divisor);
        if (base == 0) {
            base = 1;
        }
        List<WeightedId> weights = new ArrayList<>();
        for (CharacterDef c : data.characterList()) {
            weights.add(new WeightedId(c.id(), base - drawns.getOrDefault(c.id(), 0)));
        }
        return weights;
    }

    public CharaPullResult pullChara(GameConfig cfg, CharaPulls input, Rng rng) {
        CharaPulls tms = input == null ? new CharaPulls() : input.copy();
        int count = Math.max(0, cfg.charaPullCount());
        LinkedHashSet<Integer> picked = new LinkedHashSet<>();
        for (int i = 0; i < count; i++) {
            List<WeightedId> weightMap = deriveCharacterWeightMap(tms.times + i, cfg.charaWeightKnife(), tms.drawns);
            List<WeightedId> filtered = new ArrayList<>();
            for (WeightedId item : weightMap) {
                if (!picked.contains(item.id())) {
                    filtered.add(item);
                }
            }
            Integer id = pickWeight(filtered, rng);
            if (id == null) {
                // 参考实现依赖权重恒正；若管理员改了 knife/count 导致权重异常，
                // 这里退化为从剩余角色中按权重（再退化到顺序）挑选，避免写入 null。
                WeightedId best = null;
                for (WeightedId item : filtered) {
                    if (item.weight() > 0 && (best == null || item.weight() > best.weight())) {
                        best = item;
                    }
                }
                id = best != null ? best.id() : (filtered.isEmpty() ? null : filtered.get(0).id());
            }
            if (id == null) {
                break;
            }
            picked.add(id);
            tms.drawns.merge(id, 1, Integer::sum);
        }
        return new CharaPullResult(new ArrayList<>(picked), new CharaPulls(tms.times + count, tms.drawns));
    }

    public BaseChara uniqueGenerate(GameConfig cfg, Rng rng) {
        Integer chr = pickWeight(UNIQUE_PROP_WEIGHTS, rng);
        Integer intel = pickWeight(UNIQUE_PROP_WEIGHTS, rng);
        Integer str = pickWeight(UNIQUE_PROP_WEIGHTS, rng);
        Integer mny = pickWeight(UNIQUE_PROP_WEIGHTS, rng);
        Integer countPicked = pickWeight(UNIQUE_TALENT_WEIGHTS, rng);
        int count = countPicked == null ? 0 : countPicked;
        List<Integer> ids = new ArrayList<>(data.talents().keySet());
        LinkedHashSet<Integer> picked = new LinkedHashSet<>();
        int guard = 0;
        while (count > 0 && guard++ < 100_000) {
            Integer t = pick(ids, rng);
            if (t == null) {
                break;
            }
            Talent talent = data.talent(t);
            if (talent == null || talent.exclusive() || picked.contains(t)) {
                continue;
            }
            picked.add(t);
            count--;
        }
        return new BaseChara(
                chr == null ? 0 : chr,
                intel == null ? 0 : intel,
                str == null ? 0 : str,
                mny == null ? 0 : mny,
                new ArrayList<>(picked)
        );
    }

    // ------------------------------------------------------------------
    // 人生开始、每年推进、总结与重开
    // ------------------------------------------------------------------
    public StartResult start(ProfileState profile, Map<Prop, Double> allocation, Iterable<Integer> talents) {
        GameState state = GameState.create(allocation, talents);
        List<Integer> achievements = triggerAchievements(OPP_START, state, profile);
        return new StartResult(state, achievements);
    }

    private List<Integer> triggerTalents(GameState state, ProfileState profile, Rng rng) {
        FlatState flat = flat(state, profile);
        List<Integer> triggers = new ArrayList<>();
        for (Integer id : state.talents) {
            Talent t = data.talent(id);
            if (t == null) {
                continue;
            }
            int used = state.talentTriggers.getOrDefault(id, 0);
            if (used >= t.max()) {
                continue;
            }
            if (t.condition() != null && !ConditionEvaluator.check(flat, t.condition())) {
                continue;
            }
            triggers.add(id);
        }
        if (triggers.isEmpty()) {
            return triggers;
        }
        for (Integer id : triggers) {
            Talent t = data.talent(id);
            if (t == null) {
                continue;
            }
            int times = state.talentTriggers.getOrDefault(id, 0);
            state.talentTriggers.put(id, times + 1);
            Map<Prop, Double> effect = new EnumMap<>(Prop.class);
            for (Map.Entry<Prop, Integer> entry : t.effect().entrySet()) {
                if (entry.getValue() != null && entry.getValue() != 0) {
                    effect.put(entry.getKey(), entry.getValue().doubleValue());
                }
            }
            if (t.rnd() != 0) {
                List<Integer> indices = new ArrayList<>();
                for (int i = 0; i < RANDOM_PROPS.length; i++) {
                    indices.add(i);
                }
                Integer index = pick(indices, rng);
                Prop key = RANDOM_PROPS[index == null ? 0 : index];
                double existing = effect.getOrDefault(key, 0.0);
                if (existing == 0.0) {
                    effect.put(key, (double) t.rnd());
                }
            }
            applyPropsEffect(state, effect);
        }
        return triggers;
    }

    private boolean checkEvent(int eventId, GameState state, ProfileState profile) {
        EventDef def = data.event(eventId);
        if (def == null || def.noRandom()) {
            return false;
        }
        FlatState flat = flat(state, profile);
        if (def.exclude() != null && ConditionEvaluator.check(flat, def.exclude())) {
            return false;
        }
        if (def.include() != null) {
            return ConditionEvaluator.check(flat, def.include());
        }
        return true;
    }

    /** 暴露给测试/调试：以事务方式触发指定事件（会拷贝状态，不修改入参）。 */
    public TriggerResult<GameState> triggerEvent(int eventId, GameState state, ProfileState profile) {
        GameState s = state.copy();
        List<Integer> triggers = triggerEventInternal(eventId, s, profile, 0);
        return new TriggerResult<>(s, triggers);
    }

    private List<Integer> triggerEventInternal(int eventId, GameState state, ProfileState profile, int depth) {
        if (depth > 128) {
            throw new IllegalStateException("事件分支链过深，可能存在循环: " + eventId);
        }
        EventDef def = data.event(eventId);
        if (def == null) {
            throw new IllegalStateException("未知事件 ID: " + eventId);
        }
        state.events.add(eventId);
        if (def.life() != 0) {
            state.life += def.life();
        }
        if (def.ageDelta() != 0) {
            applyAgeEffect(state, def.ageDelta());
        }
        Map<Prop, Double> effect = new EnumMap<>(Prop.class);
        for (Map.Entry<Prop, Integer> entry : def.effect().entrySet()) {
            if (entry.getValue() != null && entry.getValue() != 0) {
                effect.put(entry.getKey(), entry.getValue().doubleValue());
            }
        }
        applyPropsEffect(state, effect);
        FlatState flat = flat(state, profile);
        for (EventBranch branch : def.branches()) {
            if (ConditionEvaluator.check(flat, branch.condition())) {
                List<Integer> triggers = new ArrayList<>();
                triggers.add(eventId);
                triggers.addAll(triggerEventInternal(branch.event(), state, profile, depth + 1));
                return triggers;
            }
        }
        return new ArrayList<>(List.of(eventId));
    }

    private List<Integer> triggerAchievements(String opportunity, GameState state, ProfileState profile) {
        FlatState flat = flat(state, profile);
        List<Integer> triggers = new ArrayList<>();
        for (AchievementDef a : data.achievementsAt(opportunity)) {
            if (state.achievements.contains(a.id()) || profile.achievements.contains(a.id())) {
                continue;
            }
            if (ConditionEvaluator.check(flat, a.condition())) {
                triggers.add(a.id());
            }
        }
        if (!triggers.isEmpty()) {
            state.achievements.addAll(triggers);
        }
        return triggers;
    }

    public NextResult next(GameState state, ProfileState profile, Rng rng) {
        GameState s = state.copy();
        applyAgeEffect(s, 1.0);
        double ageValue = s.current.age();
        int age = (int) Math.floor(ageValue);
        if (!Double.isFinite(ageValue) || ageValue != age) {
            throw new NoEventException("当前年龄不是有效的整数岁数: " + ageValue);
        }
        AgePool pool = data.age(age);
        if (pool == null) {
            throw new NoEventException("年龄 " + age + " 没有可用的年龄事件池");
        }
        List<Integer> talentTriggers = triggerTalents(s, profile, rng);

        Integer eventId = null;
        for (List<WeightedId> tier : pool.tiers()) {
            List<WeightedId> eligible = new ArrayList<>();
            for (WeightedId item : tier) {
                if (checkEvent(item.id(), s, profile)) {
                    eligible.add(item);
                }
            }
            if (eligible.isEmpty()) {
                continue;
            }
            eventId = pickWeight(eligible, rng);
            break;
        }
        if (eventId == null) {
            throw new NoEventException("年龄 " + age + " 没有满足条件的事件");
        }
        List<Integer> eventTriggers = triggerEventInternal(eventId, s, profile, 0);
        List<Integer> achievementTriggers = triggerAchievements(OPP_TRAJECTORY, s, profile);
        boolean end = s.life < 1;
        return new NextResult(s, ageValue, achievementTriggers, eventTriggers, talentTriggers, end);
    }

    public SummaryResult summary(GameState state, ProfileState profile) {
        GameState s = state.copy();
        List<Integer> achievements = triggerAchievements(OPP_SUMMARY, s, profile);
        double score = summaryOf(s);
        return new SummaryResult(s, score, achievements);
    }

    public EndResult end(GameState state, ProfileState profile, List<Integer> locked) {
        GameState s = state.copy();
        List<Integer> achievements = triggerAchievements(OPP_END, s, profile);
        ProfileState p = new ProfileState();
        p.times = profile.times + 1;
        p.locked = locked == null ? new ArrayList<>() : new ArrayList<>(locked);
        p.talents = union(profile.talents, s.talents);
        p.events = union(profile.events, s.events);
        p.achievements = union(profile.achievements, s.achievements);
        p.highest = Properties.highest(s.highest, profile.highest);
        p.lowest = Properties.lowest(s.lowest, profile.lowest);
        return new EndResult(p, achievements);
    }

    private static LinkedHashSet<Integer> union(Set<Integer> a, Set<Integer> b) {
        LinkedHashSet<Integer> result = new LinkedHashSet<>(a);
        result.addAll(b);
        return result;
    }

    // ------------------------------------------------------------------
    // 事件文本与日志
    // ------------------------------------------------------------------
    public static String formatText(String text, boolean format, int currentYear) {
        if (text == null || !format) {
            return text;
        }
        Matcher m = PLACEHOLDER.matcher(text);
        StringBuffer sb = new StringBuffer();
        while (m.find()) {
            String key = m.group(1);
            String replacement = "CurrentYear".equals(key) ? Integer.toString(currentYear) : m.group(0);
            m.appendReplacement(sb, Matcher.quoteReplacement(replacement));
        }
        m.appendTail(sb);
        return sb.toString();
    }

    public List<String> buildNarratives(List<Integer> eventIds, int logIndex, int currentCalendarYear) {
        List<String> narratives = new ArrayList<>();
        int shownYear = currentCalendarYear + logIndex;
        for (int i = 0; i < eventIds.size(); i++) {
            EventDef def = data.event(eventIds.get(i));
            if (def == null) {
                narratives.add("（未知事件 #" + eventIds.get(i) + "）");
                continue;
            }
            narratives.add(formatText(def.event(), def.format(), shownYear));
            if (i == eventIds.size() - 1 && def.postEvent() != null) {
                narratives.add(formatText(def.postEvent(), def.format(), shownYear));
            }
        }
        return narratives;
    }
}
