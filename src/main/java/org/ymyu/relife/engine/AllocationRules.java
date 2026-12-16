package org.ymyu.relife.engine;

import java.util.ArrayList;
import java.util.Collections;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;

/**
 * 属性点分配规则，对应 packages/hooks/src/alloc.ts。
 */
public final class AllocationRules {
    public static final List<Prop> ALLOC_PROPS = List.of(
            Prop.CHARM, Prop.INTELLIGENCE, Prop.STRENGTH, Prop.MONEY
    );

    private AllocationRules() {
    }

    public static EnumMap<Prop, Integer> zeroAllocation() {
        EnumMap<Prop, Integer> alloc = new EnumMap<>(Prop.class);
        for (Prop p : ALLOC_PROPS) {
            alloc.put(p, 0);
        }
        return alloc;
    }

    public static int allocated(Map<Prop, Integer> alloc) {
        int sum = 0;
        for (Prop p : ALLOC_PROPS) {
            sum += alloc.getOrDefault(p, 0);
        }
        return sum;
    }

    public static int zoneFit(int value, int a, int b) {
        int max = Math.max(a, b);
        if (value > max) {
            return max;
        }
        int min = Math.min(a, b);
        if (value < min) {
            return min;
        }
        return value;
    }

    /**
     * 每项当前可分配到的上限。注意：为忠实于参考实现，它返回的是 zoneFit 后的值，
     * 在总点数为负时结果可能为负数。
     */
    public static int maxFor(Map<Prop, Integer> alloc, Prop key, int total, int limit) {
        int last = alloc.getOrDefault(key, 0);
        int left = total - allocated(alloc) + last;
        return zoneFit(left, 0, limit);
    }

    public static int adjust(Map<Prop, Integer> alloc, Prop key, int requestedValue, int total, int limit) {
        int last = alloc.getOrDefault(key, 0);
        int left = total - allocated(alloc) + last;
        int max = zoneFit(left, 0, limit);
        int value = zoneFit(requestedValue, 0, max);
        alloc.put(key, value);
        return value;
    }

    public static int remaining(int total, Map<Prop, Integer> alloc) {
        return total - allocated(alloc);
    }

    /**
     * 每项允许的区间：limit >= 0 时 [0, limit]；limit < 0 时 [limit, 0]。
     * 总点数落在这个区间总和之外时不存在合法分配（参考实现会卡死，本插件允许返回重选天赋）。
     */
    public static int limit(int total, boolean classic, int allocateLimit) {
        if (classic) {
            return allocateLimit;
        }
        boolean positive = total >= 0;
        int lim = Math.min((int) Math.ceil(Math.abs(total) / 2.0), allocateLimit);
        return positive ? lim : -lim;
    }

    public static boolean feasible(int total, int limit) {
        int lo = 4 * Math.min(0, limit);
        int hi = 4 * Math.max(0, limit);
        return total >= lo && total <= hi;
    }

    /** 对应 usePointRandomizer：先洗牌四个属性，再倒序逐个分配。 */
    public static boolean randomize(Map<Prop, Integer> alloc, int total, int limit, Rng rng) {
        if (!feasible(total, limit)) {
            return false;
        }
        List<Prop> shuffled = new ArrayList<>(ALLOC_PROPS);
        for (int i = shuffled.size() - 1; i > 0; i--) {
            double jDouble = rng.random(i, 0);
            int j = Math.max(0, Math.min(i, (int) jDouble));
            Collections.swap(shuffled, i, j);
        }
        for (Prop p : ALLOC_PROPS) {
            alloc.put(p, 0);
        }
        int left = total;
        while (!shuffled.isEmpty()) {
            Prop key = shuffled.remove(shuffled.size() - 1);
            int n = shuffled.size();
            int max = zoneFit(limit, 0, left);
            int min = zoneFit(left - n * limit, 0, limit);
            int value = (int) rng.random(max, min);
            alloc.put(key, value);
            left -= value;
        }
        return remaining(total, alloc) == 0;
    }

    /**
     * 生成交给引擎的最终初始属性：经典模式 = 加点；名人模式 = 名人基础 + 加点；
     * 快乐固定取配置 initialSpirit（与参考 useStart 一致）。
     */
    public static Map<Prop, Double> initialProperties(
            Map<Prop, Integer> alloc,
            int total,
            int limit,
            boolean classic,
            BaseChara chara,
            int initialSpirit
    ) {
        EnumMap<Prop, Double> props = new EnumMap<>(Prop.class);
        for (Prop p : ALLOC_PROPS) {
            int points = alloc.getOrDefault(p, 0);
            double base = (!classic && chara != null) ? charaProperty(chara, p) : 0.0;
            props.put(p, base + points);
        }
        props.put(Prop.SPIRIT, (double) initialSpirit);
        return props;
    }

    public static double charaProperty(BaseChara chara, Prop prop) {
        return switch (prop) {
            case CHARM -> chara.charm();
            case INTELLIGENCE -> chara.intelligence();
            case STRENGTH -> chara.strength();
            case MONEY -> chara.money();
            case SPIRIT -> 0;
        };
    }
}
