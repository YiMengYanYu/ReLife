package org.ymyu.relife.engine;

import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.Map;
import java.util.Set;

/**
 * 一局人生的全部状态。引擎每次推进都先深拷贝，再替换引用，保证失败不留半结算状态。
 */
public final class GameState {
    public Properties current;
    public Properties highest;
    public Properties lowest;
    public double life;
    public final LinkedHashSet<Integer> talents;
    public final LinkedHashSet<Integer> events;
    public final LinkedHashSet<Integer> achievements;
    public final LinkedHashMap<Integer, Integer> talentTriggers;

    public GameState(
            Properties current,
            Properties highest,
            Properties lowest,
            double life,
            LinkedHashSet<Integer> talents,
            LinkedHashSet<Integer> events,
            LinkedHashSet<Integer> achievements,
            LinkedHashMap<Integer, Integer> talentTriggers
    ) {
        this.current = current;
        this.highest = highest;
        this.lowest = lowest;
        this.life = life;
        this.talents = talents;
        this.events = events;
        this.achievements = achievements;
        this.talentTriggers = talentTriggers;
    }

    public static GameState create(Map<Prop, Double> allocation, Iterable<Integer> talents) {
        Properties initial = new Properties(-1, 0, 0, 0, 0, 0);
        for (Prop p : Prop.values()) {
            Double value = allocation.get(p);
            if (value != null) {
                initial = initial.with(p, value);
            }
        }
        LinkedHashSet<Integer> tl = new LinkedHashSet<>();
        if (talents != null) {
            for (Integer id : talents) {
                tl.add(id);
            }
        }
        return new GameState(
                initial,
                initial,
                initial,
                1.0,
                tl,
                new LinkedHashSet<>(),
                new LinkedHashSet<>(),
                new LinkedHashMap<>()
        );
    }

    public GameState copy() {
        return new GameState(
                current,
                highest,
                lowest,
                life,
                new LinkedHashSet<>(talents),
                new LinkedHashSet<>(events),
                new LinkedHashSet<>(achievements),
                new LinkedHashMap<>(talentTriggers)
        );
    }
}
