package io.github.diegot4l.claimbarter;

import me.ryanhamshire.GriefPrevention.GriefPrevention;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.serializer.plain.PlainTextComponentSerializer;
import org.bukkit.command.PluginCommand;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockbukkit.mockbukkit.MockBukkit;
import org.mockbukkit.mockbukkit.ServerMock;
import org.mockbukkit.mockbukkit.command.ConsoleCommandSenderMock;

import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;

class ClaimBarterPluginTest
{
    private ServerMock server;

    @BeforeEach
    void setUp()
    {
        server = MockBukkit.mock();
        GriefPrevention.instance = null;
    }

    @AfterEach
    void tearDown()
    {
        GriefPrevention.instance = null;
        MockBukkit.unmock();
    }

    /** Missing claim data must fail closed instead of leaving a command that trades against no pool. */
    @Test
    void disablesWhenGriefPreventionIsUnavailable()
    {
        ClaimBarterPlugin plugin = MockBukkit.load(ClaimBarterPlugin.class);

        assertFalse(plugin.isEnabled());
    }

    /** Successful enable proves the actual descriptor command and its saved default configuration are available. */
    @Test
    void enablesWithGriefPreventionAndSavesConfig()
    {
        GriefPrevention.instance = mock(GriefPrevention.class);

        ClaimBarterPlugin plugin = MockBukkit.load(ClaimBarterPlugin.class);

        assertTrue(plugin.isEnabled());
        PluginCommand command = plugin.getCommand("claimbarter");
        assertNotNull(command);
        assertInstanceOf(BarterCommand.class, command.getExecutor());
        assertInstanceOf(BarterCommand.class, command.getTabCompleter());
        assertTrue(new File(plugin.getDataFolder(), "config.yml").isFile());
    }

    /** Re-enabling from an upgraded server config with an invalid setting must fail closed. */
    @Test
    void disablesWhenEnabledWithInvalidSavedConfig() throws IOException
    {
        GriefPrevention.instance = mock(GriefPrevention.class);
        ClaimBarterPlugin plugin = MockBukkit.load(ClaimBarterPlugin.class);
        Path config = plugin.getDataFolder().toPath().resolve("config.yml");
        String original = Files.readString(config);
        server.getPluginManager().disablePlugin(plugin);
        Files.writeString(config, original.replace("blocks-per-item: 100", "blocks-per-item: 0"));

        server.getPluginManager().enablePlugin(plugin);

        assertFalse(plugin.isEnabled());
    }

    /** Invalid reload must refuse config, and a successful reload must use its replacement Messages snapshot. */
    @Test
    void reloadRejectsInvalidConfigAndUsesFreshMessagesAfterValidReload() throws IOException
    {
        GriefPrevention.instance = mock(GriefPrevention.class);
        ClaimBarterPlugin plugin = MockBukkit.load(ClaimBarterPlugin.class);
        Path config = plugin.getDataFolder().toPath().resolve("config.yml");
        String original = Files.readString(config);
        ConsoleCommandSenderMock console = server.getConsoleSender();

        Files.writeString(config, original.replace("blocks-per-item: 100", "blocks-per-item: 0"));
        server.dispatchCommand(console, "claimbarter reload");
        assertEquals("ClaimBarter: configuration is not usable, see the console.", nextMessage(console));

        String validConfig = original.replace("&aConfiguration reloaded.", "&aFresh config.");
        Files.writeString(config, validConfig);
        server.dispatchCommand(console, "claimbarter reload");
        assertEquals("[ClaimBarter] Fresh config.", nextMessage(console));
    }

    private static String nextMessage(ConsoleCommandSenderMock sender)
    {
        Component message = sender.nextComponentMessage();
        return PlainTextComponentSerializer.plainText().serialize(message);
    }
}
