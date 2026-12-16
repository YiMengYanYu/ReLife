package org.ymyu.relife.engine;

import java.util.List;

/** 一岁的人生记录；narratives 已按事件顺序格式化，最后一条事件会附带 postEvent。 */
public record GameLog(
        int index,
        double age,
        List<Integer> eventIds,
        List<Integer> talentIds,
        List<Integer> achievementIds,
        List<String> narratives,
        Properties propsAfter
) {
    public GameLog {
        eventIds = List.copyOf(eventIds);
        talentIds = List.copyOf(talentIds);
        achievementIds = List.copyOf(achievementIds);
        narratives = List.copyOf(narratives);
    }
}
