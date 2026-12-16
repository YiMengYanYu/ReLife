package org.ymyu.relife.engine;

import com.google.gson.JsonElement;
import com.google.gson.JsonParser;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

/**
 * 参考实现 packages/condition/index.ts 的 Java 移植：
 * 支持 &amp; | 括号、&gt; &lt; &gt;= &lt;= = != 数值比较，以及 ? ! 集合包含判断。
 * 解析失败、未知属性或畸形表达式一律安全地判为 false（未知数值属性按 0 处理）。
 */
public final class ConditionEvaluator {
    public static final Set<String> SUPPORTED_KEYS = Set.of(
            "AGE", "CHR", "INT", "STR", "MNY", "SPR",
            "HAGE", "HCHR", "HINT", "HSTR", "HMNY", "HSPR",
            "LAGE", "LCHR", "LINT", "LSTR", "LMNY", "LSPR",
            "LIF", "TLT", "EVT", "TMS", "AEVT", "ATLT", "AACH", "SUM"
    );
    private static final Set<String> OPERATORS = Set.of("&", "|");
    private static final Map<String, Object> CACHE = new ConcurrentHashMap<>();
    private static final Object INVALID = new Object();

    private ConditionEvaluator() {
    }

    public static boolean check(FlatState state, String condition) {
        if (condition == null || condition.isBlank()) {
            return true;
        }
        Object parsed = parsed(condition);
        if (parsed == INVALID) {
            return false;
        }
        return evaluate(state, parsed);
    }

    /** 返回真实结果；解析失败时返回 false。 */
    public static boolean isWellFormed(String condition) {
        if (condition == null) {
            return false;
        }
        int depth = 0;
        for (int i = 0; i < condition.length(); i++) {
            char c = condition.charAt(i);
            if (c == '(') {
                depth++;
            } else if (c == ')') {
                depth--;
                if (depth < 0) {
                    return false;
                }
            }
        }
        if (depth != 0) {
            return false;
        }
        Object parsed = parsed(condition);
        if (parsed == INVALID) {
            return false;
        }
        List<String> bad = new ArrayList<>();
        validateNode(parsed, bad);
        return bad.isEmpty();
    }

    /** 提取条件中出现的所有属性键（包括未知键），供数据校验使用。 */
    public static Set<String> extractKeys(String condition) {
        Set<String> keys = new LinkedHashSet<>();
        if (condition == null) {
            return keys;
        }
        Object parsed = parsed(condition);
        if (parsed != INVALID) {
            collectKeys(parsed, keys);
        }
        return keys;
    }

    private static Object parsed(String condition) {
        Object cached = CACHE.get(condition);
        if (cached != null) {
            return cached;
        }
        Object node;
        try {
            node = parse(condition);
        } catch (RuntimeException ex) {
            node = INVALID;
        }
        CACHE.put(condition, node);
        return node;
    }

    private static void collectKeys(Object node, Set<String> keys) {
        if (node instanceof String s) {
            if (!OPERATORS.contains(s)) {
                int i = firstOperator(s);
                if (i > 0) {
                    keys.add(s.substring(0, i));
                }
            }
            return;
        }
        if (node instanceof List<?> list) {
            for (Object child : list) {
                collectKeys(child, keys);
            }
        }
    }

    private static void validateNode(Object node, List<String> bad) {
        if (node instanceof String s) {
            if (OPERATORS.contains(s)) {
                return;
            }
            if (!wellFormedAtom(s)) {
                bad.add(s);
            }
            return;
        }
        if (node instanceof List<?> list) {
            if (list.isEmpty()) {
                return;
            }
            if (list.size() == 1) {
                validateNode(list.get(0), bad);
                return;
            }
            validateNode(list.get(0), bad);
            for (int i = 1; i < list.size(); i += 2) {
                if (i + 1 >= list.size()) {
                    bad.add("missing operand");
                    return;
                }
                Object op = list.get(i);
                if (!(op instanceof String s) || !OPERATORS.contains(s)) {
                    bad.add("bad operator: " + op);
                    return;
                }
                validateNode(list.get(i + 1), bad);
            }
        }
    }

    private static boolean wellFormedAtom(String atom) {
        int i = firstOperator(atom);
        if (i <= 0) {
            return false;
        }
        boolean dbl = i + 1 < atom.length() && atom.charAt(i + 1) == '=';
        String symbol = atom.substring(i, i + (dbl ? 2 : 1));
        String d = atom.substring(i + (dbl ? 2 : 1));
        if (d.isEmpty()) {
            return false;
        }
        if (d.charAt(0) == '[') {
            return parseArray(d) != null;
        }
        try {
            Double.parseDouble(d);
            return true;
        } catch (NumberFormatException ex) {
            return false;
        }
    }

    public static Object parse(String condition) {
        if (condition == null) {
            return INVALID;
        }
        List<Object> root = new ArrayList<>();
        Deque<List<Object>> stack = new ArrayDeque<>();
        stack.push(root);
        int[] cursor = {0};
        int length = condition.length();
        for (int i = 0; i < length; i++) {
            char c = condition.charAt(i);
            switch (c) {
                case ' ' -> {
                    // 与参考实现一致：只忽略普通空格，保留其他字符
                }
                case '(' -> {
                    catchString(condition, i, cursor, stack);
                    cursor[0]++;
                    List<Object> sub = new ArrayList<>();
                    stack.peek().add(sub);
                    stack.push(sub);
                }
                case ')' -> {
                    catchString(condition, i, cursor, stack);
                    cursor[0]++;
                    if (stack.size() > 1) {
                        stack.pop();
                    }
                }
                case '|', '&' -> {
                    catchString(condition, i, cursor, stack);
                    catchString(condition, i + 1, cursor, stack);
                }
                default -> {
                    // 普通字符，等待 catchString 切成原子表达式
                }
            }
        }
        catchString(condition, length, cursor, stack);
        return root;
    }

    private static void catchString(String condition, int i, int[] cursor, Deque<List<Object>> stack) {
        String str = condition.substring(cursor[0], i).trim();
        cursor[0] = i;
        if (!str.isEmpty() && !stack.isEmpty()) {
            stack.peek().add(str);
        }
    }

    private static boolean evaluate(FlatState state, Object node) {
        if (node instanceof String s) {
            return checkAtom(state, s);
        }
        if (!(node instanceof List<?> list)) {
            return false;
        }
        if (list.isEmpty()) {
            return true;
        }
        if (list.size() == 1) {
            return evaluate(state, list.get(0));
        }
        boolean ret = evaluate(state, list.get(0));
        for (int i = 1; i < list.size(); i += 2) {
            if (i + 1 >= list.size()) {
                return false;
            }
            Object op = list.get(i);
            Object next = list.get(i + 1);
            if ("&".equals(op)) {
                if (ret) {
                    ret = evaluate(state, next);
                }
            } else if ("|".equals(op)) {
                if (ret) {
                    return true;
                }
                ret = evaluate(state, next);
            } else {
                return false;
            }
        }
        return ret;
    }

    private static boolean checkAtom(FlatState state, String condition) {
        int i = firstOperator(condition);
        if (i == -1) {
            return false;
        }
        String prop = condition.substring(0, i);
        boolean dbl = i + 1 < condition.length() && condition.charAt(i + 1) == '=';
        String symbol = condition.substring(i, i + (dbl ? 2 : 1));
        String d = condition.substring(i + (dbl ? 2 : 1));
        Object propData = state.get(prop);
        Object conditionData;
        if (!d.isEmpty() && d.charAt(0) == '[') {
            conditionData = parseArray(d);
            if (conditionData == null) {
                return false;
            }
        } else {
            try {
                conditionData = Double.parseDouble(d);
            } catch (NumberFormatException ex) {
                return false;
            }
        }
        return switch (symbol) {
            case ">" -> asNumber(propData) > asNumber(conditionData);
            case "<" -> asNumber(propData) < asNumber(conditionData);
            case ">=" -> asNumber(propData) >= asNumber(conditionData);
            case "<=" -> asNumber(propData) <= asNumber(conditionData);
            case "=" -> equalsValue(propData, conditionData);
            case "!=" -> !equalsValue(propData, conditionData);
            case "?" -> containsValue(propData, conditionData);
            case "!" -> !containsValue(propData, conditionData);
            default -> false;
        };
    }

    private static boolean equalsValue(Object propData, Object target) {
        if (propData instanceof Set<?> set) {
            return target instanceof Double d && containsNumber(set, d);
        }
        if (propData instanceof List<?> list) {
            return target instanceof Double d && listContainsNumber(list, d);
        }
        return asNumber(propData) == asNumber(target);
    }

    /**
     * 参考实现中 "?" 对 Set 只遍历“条件数组”并检查元素是否在集合中；
     * "!" 是其否定。注意它并不是通用的子集判断，这里保持同样的语义。
     */
    private static boolean containsValue(Object propData, Object target) {
        if (propData instanceof Set<?> set) {
            if (target instanceof List<?> list) {
                for (Object c : list) {
                    if (c instanceof Double d && containsNumber(set, d)) {
                        return true;
                    }
                }
            }
            return false;
        }
        if (propData instanceof List<?> list) {
            if (target instanceof List<?> targetList) {
                for (Object p : list) {
                    if (p instanceof Double d && listContainsNumber(targetList, d)) {
                        return true;
                    }
                }
            }
            return false;
        }
        if (target instanceof List<?> targetList) {
            return propData instanceof Double d && listContainsNumber(targetList, d);
        }
        return false;
    }

    private static boolean containsNumber(Set<?> set, double value) {
        if (value != Math.rint(value) || Double.isInfinite(value)) {
            return false;
        }
        long l = (long) value;
        if (l < Integer.MIN_VALUE || l > Integer.MAX_VALUE) {
            return false;
        }
        return set.contains((int) l);
    }

    private static boolean listContainsNumber(List<?> list, double value) {
        for (Object item : list) {
            if (item instanceof Double d && d == value) {
                return true;
            }
            if (item instanceof Number n && n.doubleValue() == value) {
                return true;
            }
        }
        return false;
    }

    private static double asNumber(Object value) {
        if (value instanceof Number n) {
            return n.doubleValue();
        }
        if (value instanceof List<?> list && list.size() == 1) {
            return asNumber(list.get(0));
        }
        // undefined / null / 集合 / 数组在参考实现的数值比较中会得到 NaN 或 0；
        // 实际数据只对数值属性使用大小比较，未知数值属性按 0 处理。
        return 0.0;
    }

    private static int firstOperator(String s) {
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            if (c == '>' || c == '<' || c == '!' || c == '?' || c == '=') {
                return i;
            }
        }
        return -1;
    }

    private static List<Double> parseArray(String raw) {
        try {
            JsonElement el = JsonParser.parseString(raw);
            if (!el.isJsonArray()) {
                return null;
            }
            List<Double> values = new ArrayList<>();
            for (JsonElement item : el.getAsJsonArray()) {
                if (!item.isJsonPrimitive() || !item.getAsJsonPrimitive().isNumber()) {
                    return null;
                }
                values.add(item.getAsDouble());
            }
            return values;
        } catch (RuntimeException ex) {
            return null;
        }
    }
}
