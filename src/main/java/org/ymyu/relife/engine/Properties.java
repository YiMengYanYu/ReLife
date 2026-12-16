package org.ymyu.relife.engine;

/**
 * 不可变属性快照。仿照参考实现使用浮点数，因为名人角色的初始属性可能含小数。
 */
public record Properties(
        double age,
        double charm,
        double intelligence,
        double strength,
        double money,
        double spirit
) {
    public static final Properties ZERO = new Properties(0, 0, 0, 0, 0, 0);

    public double get(Prop prop) {
        return switch (prop) {
            case CHARM -> charm;
            case INTELLIGENCE -> intelligence;
            case STRENGTH -> strength;
            case MONEY -> money;
            case SPIRIT -> spirit;
        };
    }

    public Properties with(Prop prop, double value) {
        return switch (prop) {
            case CHARM -> new Properties(age, value, intelligence, strength, money, spirit);
            case INTELLIGENCE -> new Properties(age, charm, value, strength, money, spirit);
            case STRENGTH -> new Properties(age, charm, intelligence, value, money, spirit);
            case MONEY -> new Properties(age, charm, intelligence, strength, value, spirit);
            case SPIRIT -> new Properties(age, charm, intelligence, strength, money, value);
        };
    }

    public Properties withAge(double value) {
        return new Properties(value, charm, intelligence, strength, money, spirit);
    }

    /** 逐项相加，用于事件/天赋的效果结算。 */
    public Properties plus(Properties delta) {
        return new Properties(
                age + delta.age,
                charm + delta.charm,
                intelligence + delta.intelligence,
                strength + delta.strength,
                money + delta.money,
                spirit + delta.spirit
        );
    }

    public static Properties highest(Properties a, Properties b) {
        if (b == null) {
            return a;
        }
        return new Properties(
                Math.max(a.age, b.age),
                Math.max(a.charm, b.charm),
                Math.max(a.intelligence, b.intelligence),
                Math.max(a.strength, b.strength),
                Math.max(a.money, b.money),
                Math.max(a.spirit, b.spirit)
        );
    }

    public static Properties lowest(Properties a, Properties b) {
        if (b == null) {
            return a;
        }
        return new Properties(
                Math.min(a.age, b.age),
                Math.min(a.charm, b.charm),
                Math.min(a.intelligence, b.intelligence),
                Math.min(a.strength, b.strength),
                Math.min(a.money, b.money),
                Math.min(a.spirit, b.spirit)
        );
    }
}
