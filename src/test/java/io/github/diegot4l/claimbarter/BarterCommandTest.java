package io.github.diegot4l.claimbarter;

import me.ryanhamshire.GriefPrevention.DataStore;
import me.ryanhamshire.GriefPrevention.GriefPrevention;
import me.ryanhamshire.GriefPrevention.PlayerData;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.serializer.plain.PlainTextComponentSerializer;
import org.bukkit.Material;
import org.bukkit.inventory.ItemStack;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockbukkit.mockbukkit.MockBukkit;
import org.mockbukkit.mockbukkit.ServerMock;
import org.mockbukkit.mockbukkit.command.ConsoleCommandSenderMock;
import org.mockbukkit.mockbukkit.entity.PlayerMock;

import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.spy;
import static org.mockito.Mockito.when;

class BarterCommandTest
{
    private ServerMock server;
    private ClaimBarterPlugin plugin;
    private DataStore dataStore;

    @BeforeEach
    void setUp()
    {
        server = MockBukkit.mock();
        GriefPrevention griefPrevention = mock(GriefPrevention.class);
        dataStore = mock(DataStore.class);
        griefPrevention.dataStore = dataStore;
        GriefPrevention.instance = griefPrevention;
        plugin = MockBukkit.load(ClaimBarterPlugin.class);
    }

    @AfterEach
    void tearDown()
    {
        GriefPrevention.instance = null;
        MockBukkit.unmock();
    }

    /** Missing and misspelled verbs must offer usage, while case normalization keeps established verbs usable. */
    @Test
    void noArgsAndUnknownSubcommandShowUsageAndBuyIsCaseInsensitive()
    {
        PlayerMock player = server.addPlayer();
        player.performCommand("claimbarter");
        assertEquals("[ClaimBarter] Usage: /claimbarter buy <items> | sell <blocks> | info", nextMessage(player));

        player.performCommand("claimbarter unknown");
        assertEquals("[ClaimBarter] Usage: /claimbarter buy <items> | sell <blocks> | info", nextMessage(player));

        player.addAttachment(plugin, "claimbarter.buy", true);
        player.getInventory().addItem(new ItemStack(Material.IRON_INGOT, 1));
        PlayerData data = stubPlayerData(player, 0);
        player.performCommand("claimbarter BUY 1");
        assertEquals("[ClaimBarter] Bought 100 claim blocks for 1 iron ingot.", nextMessage(player));
        assertEquals(100, data.getBonusClaimBlocks());
    }

    /** Reload permission is op-only by default but can be granted explicitly to a non-operator. */
    @Test
    void reloadRequiresPermissionAndSucceedsWhenGranted()
    {
        PlayerMock player = server.addPlayer();
        player.performCommand("claimbarter reload");
        assertEquals("[ClaimBarter] You do not have permission to do that.", nextMessage(player));

        player.addAttachment(plugin, "claimbarter.reload", true);
        player.performCommand("claimbarter reload");
        assertEquals("[ClaimBarter] Configuration reloaded.", nextMessage(player));
    }

    /** Console cannot run operations whose inputs or results belong to a player. */
    @Test
    void consoleBuySellAndInfoArePlayersOnly()
    {
        ConsoleCommandSenderMock console = server.getConsoleSender();
        for (String command : List.of("buy", "sell", "info"))
        {
            server.dispatchCommand(console, "claimbarter " + command);
            assertEquals("[ClaimBarter] This command has to be run by a player.", nextMessage(console));
        }
    }

    /** Explicit denials on both trade permissions must prevent access to either transaction path. */
    @Test
    void buyAndSellRequireTheirPermissions()
    {
        PlayerMock player = server.addPlayer();
        player.addAttachment(plugin, "claimbarter.buy", false);
        player.addAttachment(plugin, "claimbarter.sell", false);

        player.performCommand("claimbarter buy 1");
        assertEquals("[ClaimBarter] You do not have permission to do that.", nextMessage(player));
        player.performCommand("claimbarter sell 1");
        assertEquals("[ClaimBarter] You do not have permission to do that.", nextMessage(player));
    }

    /** Amount parsing must reject missing, nonnumeric, zero, and negative input before items can be charged. */
    @Test
    void buyRequiresPositiveIntegerAmount()
    {
        PlayerMock player = server.addPlayer();
        player.addAttachment(plugin, "claimbarter.buy", true);

        player.performCommand("claimbarter buy");
        assertEquals("[ClaimBarter] Usage: /claimbarter buy <items> | sell <blocks> | info", nextMessage(player));
        for (String amount : List.of("abc", "0", "-3"))
        {
            player.performCommand("claimbarter buy " + amount);
            assertEquals("[ClaimBarter] Give a whole number greater than zero.", nextMessage(player));
        }
    }

    /** A real command purchase verifies payment leaves inventory and the bonus pool gains the purchased amount. */
    @Test
    void buyConsumesItemsAndGrantsClaimBlocks()
    {
        PlayerMock player = server.addPlayer();
        player.addAttachment(plugin, "claimbarter.buy", true);
        player.getInventory().addItem(new ItemStack(Material.IRON_INGOT, 2));
        PlayerData data = stubPlayerData(player, 0);

        assertTrue(player.performCommand("claimbarter buy 2"));

        assertEquals("[ClaimBarter] Bought 200 claim blocks for 2 iron ingots.", nextMessage(player));
        assertEquals(200, data.getBonusClaimBlocks());
        assertFalse(player.getInventory().contains(Material.IRON_INGOT));
    }

    /** Sell's amount is the number of blocks handed back, matching the command's documented argument units. */
    @Test
    void sellPassesArgumentAsNumberOfBlocks()
    {
        PlayerMock player = spy(server.addPlayer());
        doReturn(true).when(player).isConnected();
        player.addAttachment(plugin, "claimbarter.sell", true);
        PlayerData data = stubPlayerData(player, 300);
        when(data.getRemainingClaimBlocks()).thenReturn(300);

        assertTrue(player.performCommand("claimbarter sell 200"));

        assertEquals("[ClaimBarter] Sold 200 claim blocks back for 1 iron ingot.", nextMessage(player));
        assertEquals(100, data.getBonusClaimBlocks());
        assertEquals(1, player.getInventory().getItem(0).getAmount());
    }

    /** Info must report the configured rate and current GriefPrevention pool through the live service. */
    @Test
    void infoShowsConfiguredRate()
    {
        PlayerMock player = server.addPlayer();
        stubPlayerData(player, 0);

        player.performCommand("claimbarter info");

        assertEquals("[ClaimBarter] Rate: 1 iron ingot = 100 claim blocks. You hold 0 purchased and 0 available.",
                nextMessage(player));
    }

    /** Completion is permission-filtered and returns no argument suggestions after a verb is entered. */
    @Test
    void tabCompletionFiltersByPrefixAndPermission()
    {
        PlayerMock player = server.addPlayer();
        player.setOp(true);
        assertEquals(List.of("buy", "sell", "info", "reload"), completions(player, ""));
        assertEquals(List.of("sell"), completions(player, "s"));
        assertEquals(List.of(), completions(player, "", "second"));

        player.setOp(false);
        player.addAttachment(plugin, "claimbarter.buy", false);
        player.addAttachment(plugin, "claimbarter.sell", false);
        player.addAttachment(plugin, "claimbarter.reload", false);
        assertEquals(List.of("info"), completions(player, ""));
    }

    private PlayerData stubPlayerData(PlayerMock player, int initialBonus)
    {
        PlayerData data = mock(PlayerData.class);
        AtomicInteger bonus = new AtomicInteger(initialBonus);
        when(data.getBonusClaimBlocks()).thenAnswer(invocation -> bonus.get());
        doAnswer(invocation ->
        {
            bonus.set(invocation.getArgument(0));
            return null;
        }).when(data).setBonusClaimBlocks(org.mockito.ArgumentMatchers.anyInt());
        when(data.getRemainingClaimBlocks()).thenAnswer(invocation -> bonus.get());
        when(dataStore.getPlayerData(player.getUniqueId())).thenReturn(data);
        return data;
    }

    private List<String> completions(PlayerMock player, String... args)
    {
        return plugin.getCommand("claimbarter").getTabCompleter()
                .onTabComplete(player, plugin.getCommand("claimbarter"), "claimbarter", args);
    }

    private static String nextMessage(PlayerMock player)
    {
        Component message = player.nextComponentMessage();
        return PlainTextComponentSerializer.plainText().serialize(message);
    }

    private static String nextMessage(ConsoleCommandSenderMock sender)
    {
        Component message = sender.nextComponentMessage();
        return PlainTextComponentSerializer.plainText().serialize(message);
    }
}
