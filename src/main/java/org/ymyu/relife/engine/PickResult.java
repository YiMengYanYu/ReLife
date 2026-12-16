package org.ymyu.relife.engine;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;

/**
 * 一次“天赋→盲盒替换→额外属性点”结算的完整结果。
 */
public final class PickResult {
    private final LinkedHashSet<Integer> talents;
    private final LinkedHashMap<Integer, List<Integer>> chains;
    private final List<AdditionalPoint> source;
    private final int additionalPoints;

    public PickResult(
            LinkedHashSet<Integer> talents,
            LinkedHashMap<Integer, List<Integer>> chains,
            List<AdditionalPoint> source,
            int additionalPoints
    ) {
        this.talents = new LinkedHashSet<>(talents);
        LinkedHashMap<Integer, List<Integer>> c = new LinkedHashMap<>();
        chains.forEach((k, v) -> c.put(k, List.copyOf(v)));
        this.chains = c;
        this.source = List.copyOf(source);
        this.additionalPoints = additionalPoints;
    }

    /** 本局实际拥有的全部天赋（原始选择 + 盲盒替换），保持插入顺序。 */
    public LinkedHashSet<Integer> talents() {
        return new LinkedHashSet<>(talents);
    }

    public LinkedHashMap<Integer, List<Integer>> chains() {
        LinkedHashMap<Integer, List<Integer>> copy = new LinkedHashMap<>();
        chains.forEach((k, v) -> copy.put(k, List.copyOf(v)));
        return copy;
    }

    public List<Integer> chain(int talent) {
        return chains.getOrDefault(talent, List.of());
    }

    public List<AdditionalPoint> source() {
        return source;
    }

    public int additionalPoints() {
        return additionalPoints;
    }

    /** 持久化/缓存友好视图。 */
    public LinkedHashSet<Integer> orderedTalents() {
        return talents;
    }
}
