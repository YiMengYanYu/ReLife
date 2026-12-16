package org.ymyu.relife.engine;

import java.util.Collections;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;

public record EventDef(
        int id,
        String event,
        boolean format,
        int grade,
        String postEvent,
        Map<Prop, Integer> effect,
        int life,
        int ageDelta,
        boolean noRandom,
        String include,
        String exclude,
        List<EventBranch> branches
) {
    public EventDef {
        EnumMap<Prop, Integer> copy = new EnumMap<>(Prop.class);
        if (effect != null) {
            copy.putAll(effect);
        }
        effect = Collections.unmodifiableMap(copy);
        branches = branches == null ? List.of() : List.copyOf(branches);
    }
}
