package org.ymyu.relife.engine;

import com.google.gson.Gson;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParseException;
import com.google.gson.JsonParser;

import java.io.IOException;
import java.io.InputStream;
import java.io.Reader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Consumer;

/**
 * 读取、转换并校验随插件发布的 JSON 数据（由参考仓库 xlsx 经上游 v-transform 生成后导出）。
 * 数据管理员可在 plugins/ReLife/data 中覆盖同名文件；读取失败时会回退到 JAR 内置数据。
 */
public final class GameDataLoader {
    public static final List<String> RESOURCES = List.of(
            "talents.json", "characters.json", "events.json",
            "ages.json", "achievements.json", "specialthanks.json"
    );

    private final Gson gson = new Gson();
    private final Consumer<String> warn;

    private GameDataLoader(Consumer<String> warn) {
        this.warn = warn == null ? s -> { } : warn;
    }

    /** 从 classpath 的 /data/*.json 加载内置数据。 */
    public static GameData loadBundled(Consumer<String> warn) throws DataException {
        GameDataLoader loader = new GameDataLoader(warn);
        Map<String, JsonElement> roots = new LinkedHashMap<>();
        for (String name : RESOURCES) {
            roots.put(name, loader.readBundled(name));
        }
        return loader.build(roots);
    }

    public static GameData loadBundled() throws DataException {
        return loadBundled(s -> { });
    }

    /**
     * 优先读取 dataDir 下同名 JSON；缺失或无法解析的文件回退到内置资源。
     * 跨文件引用/结构校验失败会抛出 DataException，由调用方决定回退内置整套数据。
     */
    public static GameData loadFromDirectory(Path dataDir, Consumer<String> warn) throws DataException {
        Consumer<String> w = warn == null ? s -> { } : warn;
        GameDataLoader loader = new GameDataLoader(w);
        Map<String, JsonElement> roots = new LinkedHashMap<>();
        for (String name : RESOURCES) {
            JsonElement element = null;
            Path file = dataDir == null ? null : dataDir.resolve(name);
            if (file != null && Files.isRegularFile(file)) {
                try (Reader reader = Files.newBufferedReader(file, StandardCharsets.UTF_8)) {
                    element = JsonParser.parseReader(reader);
                } catch (IOException | JsonParseException | IllegalStateException ex) {
                    w.accept("数据文件 " + file + " 无法解析，将回退到内置数据: " + ex.getMessage());
                }
            }
            if (element == null) {
                element = loader.readBundled(name);
            }
            roots.put(name, element);
        }
        return loader.build(roots);
    }

    private JsonElement readBundled(String name) throws DataException {
        String path = "/data/" + name;
        try (InputStream in = GameDataLoader.class.getResourceAsStream(path)) {
            if (in == null) {
                throw new DataException("缺少内置数据资源 " + path);
            }
            String text = new String(in.readAllBytes(), StandardCharsets.UTF_8);
            return JsonParser.parseString(text);
        } catch (IOException | JsonParseException | IllegalStateException ex) {
            throw new DataException("无法读取内置数据资源 " + path + ": " + ex.getMessage(), ex);
        }
    }

    /** 供单元测试直接注入六个 JSON 文本。 */
    public static GameData loadFromJson(Map<String, String> raw, Consumer<String> warn) throws DataException {
        GameDataLoader loader = new GameDataLoader(warn);
        Map<String, JsonElement> roots = new LinkedHashMap<>();
        for (String name : RESOURCES) {
            String text = raw.get(name);
            if (text == null) {
                throw new DataException("缺少数据: " + name);
            }
            try {
                roots.put(name, JsonParser.parseString(text));
            } catch (JsonParseException ex) {
                throw new DataException("JSON 解析失败 " + name + ": " + ex.getMessage(), ex);
            }
        }
        return loader.build(roots);
    }

    // ------------------------------------------------------------------
    // 构建各模型
    // ------------------------------------------------------------------
    private GameData build(Map<String, JsonElement> roots) throws DataException {
        List<Talent> talents = parseTalents(array(roots.get("talents.json"), "talents.json"));
        List<CharacterDef> characters = parseCharacters(array(roots.get("characters.json"), "characters.json"));
        List<EventDef> events = parseEvents(array(roots.get("events.json"), "events.json"));
        List<AgePool> ages = parseAges(array(roots.get("ages.json"), "ages.json"));
        List<AchievementDef> achievements = parseAchievements(array(roots.get("achievements.json"), "achievements.json"));
        List<SpecialThanks> thanks = parseThanks(array(roots.get("specialthanks.json"), "specialthanks.json"));
        GameData data = new GameData(talents, characters, events, ages, achievements, thanks);
        validate(data);
        return data;
    }

    private JsonArray array(JsonElement el, String name) throws DataException {
        if (el == null || !el.isJsonArray()) {
            throw new DataException(name + " 顶层必须是 JSON 数组");
        }
        return el.getAsJsonArray();
    }

    private List<Talent> parseTalents(JsonArray arr) throws DataException {
        List<Talent> result = new ArrayList<>();
        for (int i = 0; i < arr.size(); i++) {
            try {
                JsonObject o = object(arr.get(i), "talents[" + i + "]");
                int id = reqInt(o, "id");
                String name = optString(o, "name", "");
                String desc = optString(o, "description", "");
                String condition = optString(o, "condition", null);
                int grade = optInt(o, "grade", 0);
                int max = optInt(o, "max", 1);
                if (max <= 0) {
                    throw new DataException("max 必须大于 0");
                }
                boolean exclusive = optBool(o, "exclusive", false);
                Integer points = o.has("points") && !o.get("points").isJsonNull() ? intOf(o.get("points"), "points") : null;
                EnumMap<Prop, Integer> effect = new EnumMap<>(Prop.class);
                int rnd = 0;
                if (o.has("effect") && o.get("effect").isJsonObject()) {
                    for (Map.Entry<String, JsonElement> e : o.getAsJsonObject("effect").entrySet()) {
                        int value = intOf(e.getValue(), "effect." + e.getKey());
                        if ("RND".equals(e.getKey())) {
                            rnd = value;
                        } else {
                            Prop p = Prop.fromEffectKey(e.getKey());
                            if (p == null) {
                                throw new DataException("未知天赋效果键: " + e.getKey());
                            }
                            effect.put(p, value);
                        }
                    }
                }
                List<Integer> exclude = new ArrayList<>();
                if (o.has("exclude") && o.get("exclude").isJsonArray()) {
                    for (JsonElement el : o.getAsJsonArray("exclude")) {
                        exclude.add(intOf(el, "exclude"));
                    }
                }
                Replacement replacement = null;
                if (o.has("replacement") && o.get("replacement").isJsonObject()) {
                    JsonObject r = o.getAsJsonObject("replacement");
                    Integer gradeRep = r.has("grade") && !r.get("grade").isJsonNull() ? intOf(r.get("grade"), "replacement.grade") : null;
                    List<WeightedId> repTalents = new ArrayList<>();
                    if (r.has("talent") && r.get("talent").isJsonArray()) {
                        for (JsonElement item : r.getAsJsonArray("talent")) {
                            JsonArray pair = item.getAsJsonArray();
                            if (pair.size() < 2) {
                                throw new DataException("replacement.talent 数组元素格式错误");
                            }
                            repTalents.add(new WeightedId(intOf(pair.get(0), "replacement.talent.id"), doubleOf(pair.get(1), "replacement.talent.weight")));
                        }
                    }
                    replacement = new Replacement(gradeRep, repTalents);
                }
                result.add(new Talent(id, name, desc, condition, grade, exclusive, points, effect, rnd, exclude, replacement, max));
            } catch (DataException ex) {
                throw new DataException("talents.json 第 " + i + " 条无效: " + ex.getMessage(), ex);
            }
        }
        return result;
    }

    private List<EventDef> parseEvents(JsonArray arr) throws DataException {
        List<EventDef> result = new ArrayList<>();
        for (int i = 0; i < arr.size(); i++) {
            try {
                JsonObject o = object(arr.get(i), "events[" + i + "]");
                int id = reqInt(o, "id");
                String text = optString(o, "event", "");
                boolean format = optBool(o, "format", false);
                int grade = optInt(o, "grade", 0);
                String post = optString(o, "postEvent", null);
                EnumMap<Prop, Integer> effect = new EnumMap<>(Prop.class);
                int life = 0;
                int ageDelta = 0;
                if (o.has("effect") && o.get("effect").isJsonObject()) {
                    for (Map.Entry<String, JsonElement> e : o.getAsJsonObject("effect").entrySet()) {
                        int value = intOf(e.getValue(), "effect." + e.getKey());
                        if ("LIF".equals(e.getKey())) {
                            life = value;
                        } else if ("AGE".equals(e.getKey())) {
                            ageDelta = value;
                        } else {
                            Prop p = Prop.fromEffectKey(e.getKey());
                            if (p == null) {
                                throw new DataException("未知事件效果键: " + e.getKey());
                            }
                            effect.put(p, value);
                        }
                    }
                }
                boolean noRandom = optBool(o, "NoRandom", false);
                String include = optString(o, "include", null);
                String exclude = optString(o, "exclude", null);
                List<EventBranch> branches = new ArrayList<>();
                if (o.has("branch") && o.get("branch").isJsonArray()) {
                    for (JsonElement b : o.getAsJsonArray("branch")) {
                        JsonObject bo = object(b, "branch");
                        branches.add(new EventBranch(optString(bo, "condition", ""), reqInt(bo, "event")));
                    }
                }
                result.add(new EventDef(id, text, format, grade, post, effect, life, ageDelta, noRandom, include, exclude, branches));
            } catch (DataException ex) {
                throw new DataException("events.json 第 " + i + " 条无效: " + ex.getMessage(), ex);
            }
        }
        return result;
    }

    private List<AgePool> parseAges(JsonArray arr) throws DataException {
        List<AgePool> result = new ArrayList<>();
        for (int i = 0; i < arr.size(); i++) {
            try {
                JsonObject o = object(arr.get(i), "ages[" + i + "]");
                int age = reqInt(o, "age");
                List<List<WeightedId>> tiers = new ArrayList<>();
                if (o.has("event") && o.get("event").isJsonArray()) {
                    for (JsonElement tierEl : o.getAsJsonArray("event")) {
                        JsonArray tierArr = tierEl.getAsJsonArray();
                        List<WeightedId> tier = new ArrayList<>();
                        for (JsonElement item : tierArr) {
                            JsonArray pair = item.getAsJsonArray();
                            if (pair.size() < 2) {
                                throw new DataException("事件权重项格式错误");
                            }
                            tier.add(new WeightedId(intOf(pair.get(0), "event"), doubleOf(pair.get(1), "weight")));
                        }
                        tiers.add(tier);
                    }
                }
                result.add(new AgePool(age, tiers));
            } catch (DataException | RuntimeException ex) {
                throw new DataException("ages.json 第 " + i + " 条无效: " + ex.getMessage(), ex);
            }
        }
        return result;
    }

    private List<CharacterDef> parseCharacters(JsonArray arr) throws DataException {
        List<CharacterDef> result = new ArrayList<>();
        for (int i = 0; i < arr.size(); i++) {
            try {
                JsonObject o = object(arr.get(i), "characters[" + i + "]");
                int id = reqInt(o, "id");
                String name = optString(o, "name", "");
                JsonObject prop = object(o.get("property"), "characters[" + i + "].property");
                double chr = doubleOf(prop.get("CHR"), "property.CHR");
                double intel = doubleOf(prop.get("INT"), "property.INT");
                double str = doubleOf(prop.get("STR"), "property.STR");
                double mny = doubleOf(prop.get("MNY"), "property.MNY");
                List<Integer> tl = new ArrayList<>();
                if (o.has("talent") && o.get("talent").isJsonArray()) {
                    for (JsonElement t : o.getAsJsonArray("talent")) {
                        tl.add(intOf(t, "talent"));
                    }
                }
                result.add(new CharacterDef(id, name, chr, intel, str, mny, tl));
            } catch (DataException | RuntimeException ex) {
                throw new DataException("characters.json 第 " + i + " 条无效: " + ex.getMessage(), ex);
            }
        }
        return result;
    }

    private List<AchievementDef> parseAchievements(JsonArray arr) throws DataException {
        List<AchievementDef> result = new ArrayList<>();
        for (int i = 0; i < arr.size(); i++) {
            try {
                JsonObject o = object(arr.get(i), "achievements[" + i + "]");
                result.add(new AchievementDef(
                        reqInt(o, "id"),
                        optString(o, "name", ""),
                        optString(o, "description", ""),
                        optInt(o, "grade", 0),
                        optString(o, "condition", ""),
                        optBool(o, "hide", false),
                        optString(o, "opportunity", "")
                ));
            } catch (DataException | RuntimeException ex) {
                throw new DataException("achievements.json 第 " + i + " 条无效: " + ex.getMessage(), ex);
            }
        }
        return result;
    }

    private List<SpecialThanks> parseThanks(JsonArray arr) throws DataException {
        List<SpecialThanks> result = new ArrayList<>();
        for (int i = 0; i < arr.size(); i++) {
            try {
                JsonObject o = object(arr.get(i), "specialthanks[" + i + "]");
                result.add(new SpecialThanks(
                        optInt(o, "group", 1),
                        optString(o, "name", ""),
                        optString(o, "comment", null),
                        optString(o, "color", null)
                ));
            } catch (DataException | RuntimeException ex) {
                throw new DataException("specialthanks.json 第 " + i + " 条无效: " + ex.getMessage(), ex);
            }
        }
        return result;
    }

    // ------------------------------------------------------------------
    // 校验
    // ------------------------------------------------------------------
    private void validate(GameData data) throws DataException {
        if (data.talents().isEmpty() || data.characterList().isEmpty() || data.events().isEmpty()
                || data.ages().isEmpty() || data.achievements().isEmpty()) {
            throw new DataException("核心数据为空（talents/characters/events/ages/achievements 均不能为空）");
        }
        Set<Integer> talents = new LinkedHashSet<>(data.talents().keySet());
        Set<Integer> events = new LinkedHashSet<>(data.events().keySet());
        for (Talent t : data.talentList()) {
            if (t.grade() < 0 || t.grade() > 3) {
                throw new DataException("天赋 #" + t.id() + " grade 超出 0..3");
            }
            checkCondition(t.condition(), "天赋 #" + t.id() + " condition");
            for (Integer ex : t.exclude()) {
                if (!talents.contains(ex)) {
                    throw new DataException("天赋 #" + t.id() + " 的互斥目标不存在: " + ex);
                }
            }
            if (t.replacement() != null) {
                if (t.replacement().grade() != null && (t.replacement().grade() < 0 || t.replacement().grade() > 3)) {
                    throw new DataException("天赋 #" + t.id() + " replacement.grade 超出 0..3");
                }
                for (WeightedId target : t.replacement().talents()) {
                    if (!talents.contains(target.id())) {
                        throw new DataException("天赋 #" + t.id() + " 的盲盒目标不存在: " + target.id());
                    }
                    if (!Double.isFinite(target.weight()) || target.weight() < 0) {
                        throw new DataException("天赋 #" + t.id() + " 的盲盒权重非法");
                    }
                }
            }
        }
        for (CharacterDef c : data.characterList()) {
            if (!Double.isFinite(c.charm()) || !Double.isFinite(c.intelligence())
                    || !Double.isFinite(c.strength()) || !Double.isFinite(c.money())) {
                throw new DataException("角色 #" + c.id() + " 属性不是有限数值");
            }
            for (Integer tid : c.talents()) {
                if (!talents.contains(tid)) {
                    throw new DataException("角色 #" + c.id() + " 引用了不存在的天赋: " + tid);
                }
            }
        }
        for (EventDef e : data.eventList()) {
            if (e.grade() < 0 || e.grade() > 3) {
                throw new DataException("事件 #" + e.id() + " grade 超出 0..3");
            }
            checkCondition(e.include(), "事件 #" + e.id() + " include");
            checkCondition(e.exclude(), "事件 #" + e.id() + " exclude");
            for (EventBranch b : e.branches()) {
                if (!events.contains(b.event())) {
                    throw new DataException("事件 #" + e.id() + " 的分支目标不存在: " + b.event());
                }
                if (b.condition() == null || b.condition().isBlank()) {
                    throw new DataException("事件 #" + e.id() + " 存在空分支条件");
                }
                checkCondition(b.condition(), "事件 #" + e.id() + " branch");
            }
        }
        // 分支环检测（上游数据无环；管理员改坏时拒绝加载，避免递归溢出）
        Map<Integer, Integer> color = new HashMap<>();
        for (EventDef e : data.eventList()) {
            detectCycle(e.id(), data, color, new ArrayList<>());
        }
        int maxAge = -1;
        for (AgePool a : data.ages().values()) {
            maxAge = Math.max(maxAge, a.age());
            if (a.age() < 0) {
                throw new DataException("年龄池不能为负数: " + a.age());
            }
            for (List<WeightedId> tier : a.tiers()) {
                for (WeightedId item : tier) {
                    if (!events.contains(item.id())) {
                        throw new DataException("年龄 " + a.age() + " 引用了不存在的事件: " + item.id());
                    }
                    if (!Double.isFinite(item.weight()) || item.weight() < 0) {
                        throw new DataException("年龄 " + a.age() + " 事件权重非法: " + item.id());
                    }
                }
            }
        }
        if (data.age(0) == null) {
            throw new DataException("缺少 0 岁事件池");
        }
        for (AchievementDef a : data.achievementList()) {
            if (a.grade() < 0 || a.grade() > 3) {
                throw new DataException("成就 #" + a.id() + " grade 超出 0..3");
            }
            if (!Set.of("START", "TRAJECTORY", "SUMMARY", "END").contains(a.opportunity())) {
                throw new DataException("成就 #" + a.id() + " opportunity 非法: " + a.opportunity());
            }
            checkCondition(a.condition(), "成就 #" + a.id() + " condition");
        }
    }

    private void checkCondition(String condition, String where) {
        if (condition == null || condition.isBlank()) {
            return;
        }
        if (!ConditionEvaluator.isWellFormed(condition)) {
            warn.accept("条件格式异常（将按参考实现判为 false）: " + where + " -> " + condition);
            return;
        }
        for (String key : ConditionEvaluator.extractKeys(condition)) {
            if (!ConditionEvaluator.SUPPORTED_KEYS.contains(key)) {
                warn.accept("条件使用了未知属性键（将按参考实现以 0/空集处理）: " + where + " -> " + key);
            }
        }
    }

    private void detectCycle(int id, GameData data, Map<Integer, Integer> color, List<Integer> stack) throws DataException {
        int state = color.getOrDefault(id, 0);
        if (state == 1) {
            throw new DataException("事件分支存在循环: " + stack + " -> " + id);
        }
        if (state == 2) {
            return;
        }
        color.put(id, 1);
        stack.add(id);
        EventDef def = data.event(id);
        if (def != null) {
            for (EventBranch b : def.branches()) {
                detectCycle(b.event(), data, color, stack);
            }
        }
        stack.remove(stack.size() - 1);
        color.put(id, 2);
    }

    // ------------------------------------------------------------------
    // JSON 基础工具
    // ------------------------------------------------------------------
    private static JsonObject object(JsonElement el, String name) throws DataException {
        if (el == null || !el.isJsonObject()) {
            throw new DataException(name + " 必须是 JSON 对象");
        }
        return el.getAsJsonObject();
    }

    private static int reqInt(JsonObject o, String key) throws DataException {
        if (!o.has(key) || o.get(key).isJsonNull()) {
            throw new DataException("缺少字段 " + key);
        }
        return intOf(o.get(key), key);
    }

    private static int optInt(JsonObject o, String key, int def) throws DataException {
        if (!o.has(key) || o.get(key).isJsonNull()) {
            return def;
        }
        return intOf(o.get(key), key);
    }

    private static int intOf(JsonElement el, String name) throws DataException {
        if (el == null || !el.isJsonPrimitive() || !el.getAsJsonPrimitive().isNumber()) {
            throw new DataException(name + " 不是数字");
        }
        double d;
        try {
            d = el.getAsDouble();
        } catch (RuntimeException ex) {
            throw new DataException(name + " 不是合法数字", ex);
        }
        if (!Double.isFinite(d) || d != Math.rint(d) || d < Integer.MIN_VALUE || d > Integer.MAX_VALUE) {
            throw new DataException(name + " 不是 32 位整数");
        }
        return (int) d;
    }

    private static double doubleOf(JsonElement el, String name) throws DataException {
        if (el == null || !el.isJsonPrimitive() || !el.getAsJsonPrimitive().isNumber()) {
            throw new DataException(name + " 不是数字");
        }
        double d;
        try {
            d = el.getAsDouble();
        } catch (RuntimeException ex) {
            throw new DataException(name + " 不是合法数字", ex);
        }
        if (!Double.isFinite(d)) {
            throw new DataException(name + " 不是有限数值");
        }
        return d;
    }

    private static boolean optBool(JsonObject o, String key, boolean def) {
        if (!o.has(key) || o.get(key).isJsonNull()) {
            return def;
        }
        JsonElement el = o.get(key);
        if (el.isJsonPrimitive() && el.getAsJsonPrimitive().isBoolean()) {
            return el.getAsBoolean();
        }
        if (el.isJsonPrimitive() && el.getAsJsonPrimitive().isNumber()) {
            return el.getAsInt() != 0;
        }
        if (el.isJsonPrimitive() && el.getAsJsonPrimitive().isString()) {
            String s = el.getAsString().trim().toLowerCase();
            return s.equals("true") || s.equals("1");
        }
        return def;
    }

    private static String optString(JsonObject o, String key, String def) {
        if (!o.has(key) || o.get(key).isJsonNull()) {
            return def;
        }
        JsonElement el = o.get(key);
        if (el.isJsonPrimitive()) {
            return el.getAsString();
        }
        return String.valueOf(el);
    }
}
