package org.ymyu.relife.engine;

import java.util.List;

public record CharacterDef(
        int id,
        String name,
        double charm,
        double intelligence,
        double strength,
        double money,
        List<Integer> talents
) {
    public CharacterDef {
        talents = talents == null ? List.of() : List.copyOf(talents);
    }

    public BaseChara toBase() {
        return new BaseChara(charm, intelligence, strength, money, talents);
    }
}
