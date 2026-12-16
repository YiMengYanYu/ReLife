package org.ymyu.relife.engine;

import java.util.List;

/** 名人模式角色（也用于“独一无二的我”的随机生成结果）。 */
public record BaseChara(
        double charm,
        double intelligence,
        double strength,
        double money,
        List<Integer> talents
) {
    public BaseChara {
        talents = talents == null ? List.of() : List.copyOf(talents);
    }
}
