package org.ymyu.relife.engine;

public record AchievementDef(
        int id,
        String name,
        String description,
        int grade,
        String condition,
        boolean hide,
        String opportunity
) {
}
