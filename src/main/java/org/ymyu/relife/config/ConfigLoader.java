package org.ymyu.relife.config;

import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.FileConfiguration;
import org.ymyu.relife.engine.GameConfig;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;

/**
 * 从 config.yml 读取参数；所有非法或越界项都会被安全修正并给出明确警告。
 */
public final class ConfigLoader {
    private ConfigLoader() {
    }

    public static GameConfig load(FileConfiguration fc, Consumer<String> warn) {
        Consumer<String> w = warn == null ? s -> { } : warn;
        GameConfig def = GameConfig.defaults();
        if (fc == null) {
            w.accept("config.yml 为空，使用默认配置");
            return def;
        }
        int version = fc.getInt("config-version", -1);
        if (version != GameConfig.CONFIG_VERSION) {
            w.accept("config-version=" + version + " 与当前支持的版本 " + GameConfig.CONFIG_VERSION
                    + " 不一致，将按当前版本字段读取缺失项并采用默认值");
        }

        int minPicks = readInt(fc, "game.min-talent-picks", def.minTalentPicks(), 1, 3, w);
        int maxPicks = readInt(fc, "game.max-talent-picks", def.maxTalentPicks(), 1, 3, w);
        if (minPicks > maxPicks) {
            w.accept("game.min-talent-picks 大于 game.max-talent-picks，已恢复默认 3/3");
            minPicks = def.minTalentPicks();
            maxPicks = def.maxTalentPicks();
        }
        int pullCount = readInt(fc, "game.talent-pull-count", def.talentPullCount(), 1, 10, w);
        if (pullCount < maxPicks) {
            w.accept("game.talent-pull-count 小于 max-talent-picks，已提升为 " + maxPicks);
            pullCount = maxPicks;
        }
        int lockLimit = readInt(fc, "game.lock-limit", def.lockLimit(), 0, 10, w);
        if (lockLimit > pullCount) {
            w.accept("game.lock-limit 不能超过 talent-pull-count，已限制为 " + pullCount);
            lockLimit = pullCount;
        }
        int basePoints = readInt(fc, "game.base-points", def.basePoints(), 0, 40, w);
        int allocLimit = readInt(fc, "game.allocation-limit", def.allocationLimit(), 1, 10, w);
        if (basePoints > 4 * allocLimit) {
            w.accept("game.base-points(" + basePoints + ") 超过四项属性容量 4*allocation-limit("
                    + (4 * allocLimit) + ")，可能导致无法分配完点数；建议保持默认 20/10");
        }

        int lines = readInt(fc, "game.features-unlock-runs", def.featuresUnlockRuns(), 0, 100000, w);
        int spirit = readInt(fc, "game.initial-spirit", def.initialSpirit(), -100, 100, w);
        int modeUnlock = readInt(fc, "game.mode-unlock-runs", def.modeUnlockRuns(), 0, 100000, w);
        int charaCount = readInt(fc, "game.chara-pull-count", def.charaPullCount(), 1, 6, w);
        int knife = readInt(fc, "game.chara-weight-knife", def.charaWeightKnife(), 1, 1000, w);
        int uniqueLimit = readInt(fc, "game.unique-limit", def.uniqueLimit(), 1, 10000, w);

        List<Double> rates = new ArrayList<>();
        String[] rateKeys = {"white", "blue", "purple", "orange"};
        boolean rateBad = false;
        for (int i = 0; i < 4; i++) {
            String path = "game.talent-rate-base." + rateKeys[i];
            double fallback = def.rate(i);
            double value = fc.getDouble(path, fallback);
            if (!Double.isFinite(value) || value < 0 || value > 1_000_000_000d) {
                w.accept(path + " 非法或越界，已使用默认值 " + fallback);
                value = fallback;
                rateBad = true;
            }
            rates.add(value);
        }
        double total = rates.stream().mapToDouble(Double::doubleValue).sum();
        if (rateBad || total <= 0) {
            w.accept("game.talent-rate-base 权重总和必须大于 0；已恢复全部默认权重");
            rates = new ArrayList<>(def.talentRateBase());
        }

        int autoTicks = readInt(fc, "ui.auto-interval-ticks", def.autoIntervalTicks(), 2, 200, w);
        int cooldown = readInt(fc, "ui.click-cooldown-millis", def.clickCooldownMillis(), 0, 2000, w);
        int history = readInt(fc, "storage.history-limit", def.historyLimit(), 0, 200, w);

        return new GameConfig(
                GameConfig.CONFIG_VERSION, lines, minPicks, maxPicks, pullCount,
                basePoints, allocLimit, spirit, lockLimit, modeUnlock,
                charaCount, knife, uniqueLimit, rates, autoTicks, cooldown, history
        );
    }

    private static int readInt(FileConfiguration fc, String path, int def, int min, int max, Consumer<String> warn) {
        if (!fc.isSet(path)) {
            return def;
        }
        Object raw = fc.get(path);
        long value;
        if (raw instanceof Number n) {
            double d = n.doubleValue();
            if (!Double.isFinite(d) || d != Math.rint(d) || d < Long.MIN_VALUE || d > Long.MAX_VALUE) {
                warn.accept(path + " 不是整数，已使用默认值 " + def);
                return def;
            }
            value = (long) d;
        } else if (raw instanceof String s) {
            try {
                value = Long.parseLong(s.trim());
            } catch (NumberFormatException ex) {
                warn.accept(path + " 不是整数，已使用默认值 " + def);
                return def;
            }
        } else {
            warn.accept(path + " 类型错误，已使用默认值 " + def);
            return def;
        }
        if (value < min || value > max) {
            int clamped = (int) Math.max(min, Math.min(max, value));
            warn.accept(path + "=" + value + " 超出安全范围 [" + min + "," + max + "]，已修正为 " + clamped);
            return clamped;
        }
        return (int) value;
    }
}
