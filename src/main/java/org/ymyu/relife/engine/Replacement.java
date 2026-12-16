package org.ymyu.relife.engine;

import java.util.List;

/**
 * 天赋盲盒：要么按权重从指定天赋列表抽取（talent），要么按稀有度抽取（grade）。
 */
public record Replacement(Integer grade, List<WeightedId> talents) {
    public Replacement {
        talents = talents == null ? List.of() : List.copyOf(talents);
    }
}
