package org.ymyu.relife.engine;

/** 当前年龄没有可抽取的事件（对应参考实现 next() 的异常路径）。 */
public final class NoEventException extends RuntimeException {
    public NoEventException(String message) {
        super(message);
    }
}
