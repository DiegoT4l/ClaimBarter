package io.github.diegot4l.claimbarter;

import org.bukkit.configuration.file.YamlConfiguration;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockbukkit.mockbukkit.MockBukkit;

import java.io.File;
import java.io.IOException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;

class ConfigDefaultsTest
{
    @BeforeEach
    void setUp()
    {
        MockBukkit.mock();
    }

    @AfterEach
    void tearDown()
    {
        MockBukkit.unmock();
    }

    /** Existing server configs are not overwritten on upgrade, so each Java fallback must match the shipped value. */
    @Test
    void everyBundledSettingLeafHasAnEquivalentJavaDefault() throws IOException
    {
        File bundledFile = Path.of("src/main/resources/config.yml").toFile();
        YamlConfiguration bundled = YamlConfiguration.loadConfiguration(bundledFile);
        BarterSettings expected = settings(bundled);
        List<String> leaves = bundled.getKeys(true).stream()
                .filter(key -> !key.startsWith("messages."))
                .filter(key -> !bundled.isConfigurationSection(key))
                .sorted()
                .toList();
        List<String> mismatches = new ArrayList<>();

        for (String key : leaves)
        {
            YamlConfiguration withoutKey = YamlConfiguration.loadConfiguration(bundledFile);
            withoutKey.set(key, null);
            BarterSettings actual = settings(withoutKey);
            if (!expected.equals(actual))
            {
                mismatches.add(key + " (shipped=" + expected + ", absent=" + actual + ")");
            }
        }

        assertEquals(List.of(), mismatches,
                "A missing bundled config leaf must use the same Java default: " + mismatches);
    }

    private static BarterSettings settings(YamlConfiguration config)
    {
        try
        {
            return BarterSettings.from(config);
        }
        catch (InvalidSettingException exception)
        {
            throw new AssertionError("Bundled settings should be valid", exception);
        }
    }
}
