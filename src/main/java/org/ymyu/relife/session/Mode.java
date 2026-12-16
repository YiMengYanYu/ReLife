package org.ymyu.relife.session;

public enum Mode {
    CLASSIC, CELEBRITY;

    public static Mode parse(String value) {
        if (value == null) {
            return null;
        }
        try {
            return Mode.valueOf(value);
        } catch (IllegalArgumentException ex) {
            return null;
        }
    }
}
