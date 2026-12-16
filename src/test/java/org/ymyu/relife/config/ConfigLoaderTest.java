package org.ymyu.relife.config;

import org.bukkit.configuration.file.YamlConfiguration;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.ymyu.relife.engine.GameConfig;

import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ConfigLoaderTest {
    @TempDir
    Path temp;

    private YamlConfiguration yaml(String text) throws Exception {
        Path f = temp.resolve("config-" + System.nanoTime() + ".yml");
        Files.writeString(f, text, StandardCharsets.UTF_8);
        YamlConfiguration y = new YamlConfiguration();
        y.load(f.toFile());
        return y;
    }

    @Test
    void bundledDefaultConfigEqualsUpstreamDefaultsWithoutWarnings() throws Exception {
        String text;
        try (InputStream in = getClass().getResourceAsStream("/config.yml")) {
            text = new String(in.readAllBytes(), StandardCharsets.UTF_8);
        }
        List<String> warnings = new ArrayList<>();
        GameConfig cfg = ConfigLoader.load(yaml(text), warnings::add);
        assertEquals(GameConfig.defaults(), cfg);
        assertEquals(List.of(), warnings);
    }

    @Test
    void invalidValuesAreClampedWithExplicitWarnings() throws Exception {
        String text = String.join("\n",
                "config-version: 99",
                "game:",
                "  min-talent-picks: 9",
                "  max-talent-picks: 3",
                "  talent-pull-count: 0",
                "  base-points: 999",
                "  allocation-limit: 50",
                "  initial-spirit: oops",
                "  lock-limit: 20",
                "  mode-unlock-runs: -5",
                "  chara-pull-count: 100",
                "  chara-weight-knife: 0",
                "  unique-limit: 0",
                "  talent-rate-base:",
                "    white: -1",
                "    blue: 100",
                "    purple: 10",
                "    orange: 1",
                "ui:",
                "  auto-interval-ticks: 1",
                "  click-cooldown-millis: 9000",
                "storage:",
                "  history-limit: -1");
        List<String> warnings = new ArrayList<>();
        GameConfig cfg = ConfigLoader.load(yaml(text), warnings::add);
        assertFalse(warnings.isEmpty());
        assertEquals(3, cfg.minTalentPicks());
        assertEquals(3, cfg.maxTalentPicks());
        assertEquals(3, cfg.talentPullCount());
        assertEquals(40, cfg.basePoints());
        assertEquals(10, cfg.allocationLimit());
        assertEquals(5, cfg.initialSpirit());
        assertEquals(3, cfg.lockLimit());
        assertEquals(0, cfg.modeUnlockRuns());
        assertEquals(6, cfg.charaPullCount());
        assertEquals(1, cfg.charaWeightKnife());
        assertEquals(1, cfg.uniqueLimit());
        assertEquals(GameConfig.defaults().talentRateBase(), cfg.talentRateBase());
        assertEquals(2, cfg.autoIntervalTicks());
        assertEquals(2000, cfg.clickCooldownMillis());
        assertEquals(0, cfg.historyLimit());
        assertTrue(warnings.stream().anyMatch(w -> w.contains("config-version")));
        assertTrue(warnings.stream().anyMatch(w -> w.contains("talent-rate-base.white")));
    }

    @Test
    void missingKeysFallBackToDefaults() throws Exception {
        GameConfig cfg = ConfigLoader.load(yaml("game:\n  base-points: 18\n"), w -> { });
        assertEquals(18, cfg.basePoints());
        assertEquals(GameConfig.defaults().allocationLimit(), cfg.allocationLimit());
        assertEquals(GameConfig.defaults().minTalentPicks(), cfg.minTalentPicks());
        assertEquals(GameConfig.defaults().talentRateBase(), cfg.talentRateBase());
    }
}
