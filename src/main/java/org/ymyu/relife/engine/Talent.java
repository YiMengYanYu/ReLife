package org.ymyu.relife.engine;

import java.util.Collections;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;

public record Talent(
        int id,
        String name,
        String description,
        String condition,
        int grade,
        boolean exclusive,
        Integer points,
        Map<Prop, Integer> effect,
        int rnd,
        List<Integer> exclude,
        Replacement replacement,
        int max
) {
    public Talent {
        EnumMap<Prop, Integer> copy = new EnumMap<>(Prop.class);
        if (effect != null) {
            copy.putAll(effect);
        }
        effect = Collections.unmodifiableMap(copy);
        exclude = exclude == null ? List.of() : List.copyOf(exclude);
    }
}
