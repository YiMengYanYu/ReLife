package org.ymyu.relife.engine;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;

/**
 * 跨人生持久化的档案：重开次数、解锁图鉴、历史最高/最低属性、锁定天赋。
 * null 的 highest/lowest 表示尚未完成过人生。
 */
public final class ProfileState {
    public int times;
    public List<Integer> locked = new ArrayList<>();
    public LinkedHashSet<Integer> talents = new LinkedHashSet<>();
    public LinkedHashSet<Integer> events = new LinkedHashSet<>();
    public LinkedHashSet<Integer> achievements = new LinkedHashSet<>();
    public Properties highest;
    public Properties lowest;

    public ProfileState copy() {
        ProfileState p = new ProfileState();
        p.times = times;
        p.locked = new ArrayList<>(locked);
        p.talents = new LinkedHashSet<>(talents);
        p.events = new LinkedHashSet<>(events);
        p.achievements = new LinkedHashSet<>(achievements);
        p.highest = highest;
        p.lowest = lowest;
        return p;
    }
}
