package org.ymyu.relife.engine;

/**
 * 条件表达式读取的扁平状态视图。返回值是 Double 或 Set&lt;Integer&gt;。
 */
@FunctionalInterface
public interface FlatState {
    Object get(String key);
}
