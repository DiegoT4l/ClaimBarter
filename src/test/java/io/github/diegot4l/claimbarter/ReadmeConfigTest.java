package io.github.diegot4l.claimbarter;

import org.bukkit.configuration.file.YamlConfiguration;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.io.StringReader;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Set;
import java.util.TreeSet;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import static org.junit.jupiter.api.Assertions.assertTrue;

class ReadmeConfigTest
{
    private static final Pattern YAML_BLOCK = Pattern.compile("(?ms)^```yaml\\s*\\R(.*?)^```\\s*$");

    /** Settings documented here are easy to miss when config grows, so keep the README block in sync with shipped defaults. */
    @Test
    void readmeConfigBlockDocumentsEverySettingKey() throws IOException
    {
        YamlConfiguration bundled = YamlConfiguration.loadConfiguration(
                Path.of("src/main/resources/config.yml").toFile());
        YamlConfiguration documented = readmeConfigBlock();
        Set<String> bundledKeys = leafKeys(bundled);
        Set<String> documentedKeys = leafKeys(documented);
        Set<String> missing = new TreeSet<>(bundledKeys);
        missing.removeAll(documentedKeys);
        Set<String> stale = new TreeSet<>(documentedKeys);
        stale.removeAll(bundledKeys);

        assertTrue(missing.isEmpty() && stale.isEmpty(),
                "Config keys missing from README: " + missing + "; stale keys in README: " + stale
                        + ". Update the README config block.");
    }

    private static YamlConfiguration readmeConfigBlock() throws IOException
    {
        String readme = Files.readString(Path.of("README.md"));
        Matcher matcher = YAML_BLOCK.matcher(readme);
        while (matcher.find())
        {
            YamlConfiguration candidate = YamlConfiguration.loadConfiguration(new StringReader(matcher.group(1)));
            if (candidate.isConfigurationSection("currency"))
            {
                return candidate;
            }
        }

        throw new AssertionError("README has no fenced yaml config block containing currency; update the README config block.");
    }

    private static Set<String> leafKeys(YamlConfiguration configuration)
    {
        Set<String> keys = new TreeSet<>();
        for (String key : configuration.getKeys(true))
        {
            if (!key.startsWith("messages.") && !configuration.isConfigurationSection(key))
            {
                keys.add(key);
            }
        }
        return keys;
    }
}
