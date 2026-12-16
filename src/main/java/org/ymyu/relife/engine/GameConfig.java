package org.ymyu.relife.engine;

import java.util.List;

/**
 * 与 Minecraft API 解耦的游戏参数。默认值严格对应参考项目 apps/web/src/config.ts。
 */
public record GameConfig(
        int configVersion,
        int featuresUnlockRuns,
        int minTalentPicks,
        int maxTalentPicks,
        int talentPullCount,
        int basePoints,
        int allocationLimit,
        int initialSpirit,
        int lockLimit,
        int modeUnlockRuns,
        int charaPullCount,
        int charaWeightKnife,
        int uniqueLimit,
        List<Double> talentRateBase,
        int autoIntervalTicks,
        int clickCooldownMillis,
        int historyLimit
) {
    public static final int CONFIG_VERSION = 1;

    public GameConfig {
        talentRateBase = List.copyOf(talentRateBase);
        if (talentRateBase.size() != 4) {
            throw new IllegalArgumentException("talentRateBase must contain four grades");
        }
    }

    public static GameConfig defaults() {
        return new GameConfig(
                1, 1, 3, 3, 10, 20, 10, 5, 1, 10,
                3, 10, 10, List.of(889.0, 100.0, 10.0, 1.0),
                10, 150, 20
        );
    }

    public double rate(int grade) {
        return talentRateBase.get(grade);
    }
}
