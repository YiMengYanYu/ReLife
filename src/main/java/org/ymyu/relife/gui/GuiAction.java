package org.ymyu.relife.gui;

/** 由渲染层产生、由应用服务层执行的按钮动作；index/aux 的含义由 type 决定。 */
public record GuiAction(Type type, int index, int aux) {
    public enum Type {
        HOME_START, HOME_ACHIEVEMENTS, HOME_THANKS, HOME_HISTORY,
        MODE_CLASSIC, MODE_CELEBRITY, BACK_HOME,
        CHARA_SELECT, CHARA_REROLL, CHARA_START, CHARA_BACK,
        PICK_DRAW, PICK_TALENT, PICK_CONFIRM, PICK_BACK,
        ALLOC_CHANGE, ALLOC_RANDOM, ALLOC_START, ALLOC_BACK,
        PLAY_NEXT, PLAY_AUTO, PLAY_SUMMARY, PLAY_PREV_LOG, PLAY_NEXT_LOG,
        PLAY_PREV_PAGE, PLAY_NEXT_PAGE, PLAY_MENU,
        SUMMARY_TOGGLE_LOCK, SUMMARY_PREV, SUMMARY_NEXT, SUMMARY_CONFIRM,
        ACH_PREV, ACH_NEXT, THANKS_PREV, THANKS_NEXT, HISTORY_PREV, HISTORY_NEXT,
        CONFIRM_YES, CONFIRM_NO,
        ERROR_RETRY, ERROR_SUMMARY, ERROR_MENU
    }

    public static GuiAction of(Type type) {
        return new GuiAction(type, 0, 0);
    }

    public static GuiAction index(Type type, int index) {
        return new GuiAction(type, index, 0);
    }

    public static GuiAction change(int propOrdinal, int delta) {
        return new GuiAction(Type.ALLOC_CHANGE, propOrdinal, delta);
    }
}
