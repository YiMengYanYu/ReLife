package org.ymyu.relife.engine;

import java.util.List;

/** 已结算人生的档案摘要（本插件新增的本地历史功能，不参与原版规则）。 */
public record LifeRecord(
        int runNumber,
        double age,
        double summary,
        Properties highest,
        List<Integer> talents,
        List<Integer> achievements,
        String finishedAt
) {
    public LifeRecord {
        talents = List.copyOf(talents);
        achievements = List.copyOf(achievements);
    }
}
