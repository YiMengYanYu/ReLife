package org.ymyu.relife.engine;

/**
 * 人生的五项可分配属性。AGE（年龄）和 LIF（生命）由 GameState 单独保存。
 */
public enum Prop {
    CHARM("charm", "CHR", "颜值"),
    INTELLIGENCE("intelligence", "INT", "智力"),
    STRENGTH("strength", "STR", "体质"),
    MONEY("money", "MNY", "家境"),
    SPIRIT("spirit", "SPR", "快乐");

    private final String key;
    private final String effectKey;
    private final String displayName;

    Prop(String key, String effectKey, String displayName) {
        this.key = key;
        this.effectKey = effectKey;
        this.displayName = displayName;
    }

    public String key() {
        return key;
    }

    public String effectKey() {
        return effectKey;
    }

    public String displayName() {
        return displayName;
    }

    public static Prop fromEffectKey(String key) {
        for (Prop p : values()) {
            if (p.effectKey.equals(key)) {
                return p;
            }
        }
        return null;
    }
}
