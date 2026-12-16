package org.ymyu.relife.engine;

import java.util.List;

public record AgePool(int age, List<List<WeightedId>> tiers) {
    public AgePool {
        tiers = tiers == null ? List.of() : tiers.stream().map(List::copyOf).toList();
    }
}
