package org.ymyu.relife.engine;

/**
 * 统一随机源。方法签名对齐参考实现的 RNG(max, min)：返回闭区间 [min, max] 内的整数。
 * 引擎只调用该接口，测试可注入可复现序列或 LCG。
 */
@FunctionalInterface
public interface Rng {
    double random(double max, double min);

    static Rng system() {
        java.util.Random random = new java.util.Random();
        return (max, min) -> {
            double hi = max;
            double lo = min;
            if (hi < lo) {
                double t = hi;
                hi = lo;
                lo = t;
            }
            return Math.floor(random.nextDouble() * (hi - lo + 1.0)) + lo;
        };
    }

    /**
     * 与差分验证脚本一致的 64 位 LCG。仅用于测试/演示可复现性。
     */
    static Rng lcg(long seed) {
        final long[] state = {seed};
        return (max, min) -> {
            state[0] = state[0] * 6364136223846793005L + 1442695040888963407L;
            double hi = max;
            double lo = min;
            if (hi < lo) {
                double t = hi;
                hi = lo;
                lo = t;
            }
            double unit = (double) (state[0] >>> 11) * 0x1.0p-53;
            return Math.floor(unit * (hi - lo + 1.0)) + lo;
        };
    }
}
