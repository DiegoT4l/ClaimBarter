package io.github.diegot4l.claimbarter;

import me.ryanhamshire.GriefPrevention.DataStore;
import me.ryanhamshire.GriefPrevention.GriefPrevention;
import me.ryanhamshire.GriefPrevention.PlayerData;
import net.kyori.adventure.text.Component;
import org.bukkit.Material;
import org.bukkit.enchantments.Enchantment;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.PlayerInventory;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockbukkit.mockbukkit.MockBukkit;
import org.mockbukkit.mockbukkit.ServerMock;
import org.mockbukkit.mockbukkit.entity.PlayerMock;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.Vector;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.logging.Handler;
import java.util.logging.Level;
import java.util.logging.LogRecord;
import java.util.logging.Logger;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.spy;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

class BarterServiceTest
{
    private ServerMock server;
    private PlayerMock player;
    private UUID playerId;
    private DataStore store;
    private PlayerData data;
    private AtomicInteger pool;
    private CapturingHandler logs;
    private Logger logger;
    private BarterService service;

    @BeforeEach
    void setUp()
    {
        server = MockBukkit.mock();
        // deliver() stops paying a disconnected player; MockBukkit's PlayerMock reports not connected.
        player = spy(server.addPlayer());
        playerId = player.getUniqueId();
        doReturn(true).when(player).isConnected();
        store = mock(DataStore.class);
        data = mock(PlayerData.class);
        pool = new AtomicInteger(0);
        logs = new CapturingHandler();
        logger = Logger.getLogger("BarterServiceTest-" + UUID.randomUUID());
        logger.setUseParentHandlers(false);
        logger.setLevel(Level.ALL);
        logger.addHandler(logs);
        bindPool();
        when(store.getPlayerData(playerId)).thenReturn(data);
        GriefPrevention gp = mock(GriefPrevention.class);
        gp.dataStore = store;
        GriefPrevention.instance = gp;
        service = service(0.5, 0, true);
    }

    @AfterEach
    void tearDown()
    {
        GriefPrevention.instance = null;
        if (logger != null)
        {
            logger.removeHandler(logs);
        }
        MockBukkit.unmock();
    }

    /** Invalid counts must be refused before the trade touches player currency or claim data. */
    @Test
    void buyRejectsNonPositiveAmountsWithoutTouchingInventoryOrPool()
    {
        player.getInventory().setItem(0, iron(3));

        BarterService.Result result = service.buy(player, 0);

        assertFailure(result, "invalid-amount");
        assertEquals(3, countIron(player.getInventory()));
        assertEquals(0, pool.get());
        verifyNoInteractions(store, data);
    }

    /** A short inventory must not be partially charged or grant a partial block amount. */
    @Test
    void buyRefusesWhenFewerMatchingItemsAreHeld()
    {
        player.getInventory().setItem(0, iron(2));

        BarterService.Result result = service.buy(player, 3);

        assertFailure(result, "not-enough-items", "needed", 3, "have", 2, "item", "iron ingots");
        assertEquals(2, countIron(player.getInventory()));
        assertEquals(0, pool.get());
        verifyNoInteractions(store, data);
    }

    /** Missing GP data must be detected before taking items, preventing an unbacked charge. */
    @Test
    void buyRefusesWhenGriefPreventionIsMissingBeforeTakingItems()
    {
        player.getInventory().setItem(0, iron(2));
        GriefPrevention.instance = null;

        BarterService.Result result = service.buy(player, 1);

        assertFailure(result, "data-unavailable");
        assertEquals(2, countIron(player.getInventory()));
        verifyNoInteractions(store, data);
    }

    /** A missing store must refuse the purchase before currency leaves the inventory. */
    @Test
    void buyRefusesWhenGriefPreventionHasNoDataStoreBeforeTakingItems()
    {
        player.getInventory().setItem(0, iron(2));
        GriefPrevention gp = mock(GriefPrevention.class);
        gp.dataStore = null;
        GriefPrevention.instance = gp;

        BarterService.Result result = service.buy(player, 1);

        assertFailure(result, "data-unavailable");
        assertEquals(2, countIron(player.getInventory()));
        verifyNoInteractions(store, data);
    }

    /** setBonusClaimBlocks is not durable by itself, so every grant must be saved after mutation. */
    @Test
    void buySpendsExactItemsPersistsTheBonusPoolAndReportsSingularName()
    {
        pool.set(25);
        player.getInventory().setItem(0, iron(2));
        player.getInventory().setItem(1, iron(3));

        BarterService.Result result = service.buy(player, 1);

        assertSuccess(result, "bought", "blocks", 100L, "items", 1, "item", "iron ingot");
        assertEquals(4, countIron(player.getInventory()));
        assertEquals(125, pool.get());
        verify(store).savePlayerData(playerId, data);
        verify(data).setBonusClaimBlocks(125);
        var order = inOrder(data, store);
        order.verify(data).setBonusClaimBlocks(125);
        order.verify(store).savePlayerData(playerId, data);
    }

    /** Only isSimilar currency in storage slots is spendable; meta, armor, and offhand items are protected. */
    @Test
    void buySpendsOnlyPlainMatchingMainInventoryStacks()
    {
        ItemStack renamed = iron(4);
        var meta = renamed.getItemMeta();
        meta.displayName(Component.text("keepsake"));
        renamed.setItemMeta(meta);
        ItemStack enchanted = iron(5);
        enchanted.addUnsafeEnchantment(Enchantment.UNBREAKING, 1);
        PlayerInventory inventory = player.getInventory();
        inventory.setItem(0, renamed);
        inventory.setItem(1, enchanted);
        inventory.setItemInOffHand(iron(6));
        inventory.setHelmet(iron(7));
        inventory.setItem(8, iron(1));

        BarterService.Result result = service.buy(player, 1);

        assertSuccess(result, "bought", "blocks", 100L, "items", 1, "item", "iron ingot");
        assertEquals(4, inventory.getItem(0).getAmount());
        assertEquals(5, inventory.getItem(1).getAmount());
        assertEquals(6, inventory.getItemInOffHand().getAmount());
        assertEquals(7, inventory.getHelmet().getAmount());
        assertEquals(0, countIron(inventory));
    }

    /** Ender-chest contents are not payment inventory and must remain outside the currency count and removal. */
    @Test
    void buyDoesNotCountOrTakeCurrencyFromEnderChest()
    {
        player.getEnderChest().setItem(0, iron(3));
        player.getInventory().setItem(0, iron(1));

        BarterService.Result result = service.buy(player, 2);

        assertFailure(result, "not-enough-items", "needed", 2, "have", 1, "item", "iron ingots");
        assertEquals(1, countIron(player.getInventory()));
        assertEquals(3, player.getEnderChest().getItem(0).getAmount());
        verifyNoInteractions(store, data);
    }

    /** A component template accepts only stacks with the same full item metadata, preventing forged lookalikes. */
    @Test
    void buySpendsOnlyStacksWithExactlyConfiguredComponents()
    {
        ItemStack template = iron(1);
        var configuredMeta = template.getItemMeta();
        configuredMeta.itemName(Component.text("Iron Penny"));
        template.setItemMeta(configuredMeta);
        service = new BarterService(new BarterSettings(template, "iron pennies", 100, true, 0.5, 0), logger);

        ItemStack matching = template.clone();
        matching.setAmount(2);
        ItemStack extraComponent = template.clone();
        var extraMeta = extraComponent.getItemMeta();
        extraMeta.displayName(Component.text("Lookalike"));
        extraComponent.setItemMeta(extraMeta);
        extraComponent.setAmount(3);
        PlayerInventory inventory = player.getInventory();
        inventory.setItem(0, extraComponent);
        inventory.setItem(1, matching);
        inventory.setItem(2, iron(4));

        BarterService.Result result = service.buy(player, 1);

        assertSuccess(result, "bought", "blocks", 100L, "items", 1, "item", "iron penny");
        assertEquals(3, inventory.getItem(0).getAmount());
        assertEquals(1, inventory.getItem(1).getAmount());
        assertEquals(4, inventory.getItem(2).getAmount());
    }

    /** Counting across stacks must still charge exactly the requested currency, not the entire stacks. */
    @Test
    void buyTakesTheRequestedCountAcrossSeveralMatchingStacks()
    {
        pool.set(25);
        player.getInventory().setItem(0, iron(2));
        player.getInventory().setItem(1, iron(3));

        BarterService.Result result = service.buy(player, 4);

        assertSuccess(result, "bought", "blocks", 400L, "items", 4, "item", "iron ingots");
        assertEquals(1, countIron(player.getInventory()));
        assertEquals(425, pool.get());
        verify(store).savePlayerData(playerId, data);
    }

    /** Items must be charged before the pool changes, or a failed grant could mint blocks. */
    @Test
    void buyRemovesItemsBeforeGrantingThePool()
    {
        player.getInventory().setItem(0, iron(2));
        AtomicInteger itemsAtGrant = new AtomicInteger(-1);
        doAnswer(invocation ->
        {
            itemsAtGrant.set(countIron(player.getInventory()));
            pool.set(invocation.getArgument(0));
            return null;
        }).when(data).setBonusClaimBlocks(any());

        BarterService.Result result = service.buy(player, 2);

        assertTrue(result.ok());
        assertEquals(0, itemsAtGrant.get(), "currency must be removed before the block grant");
        assertEquals(200, pool.get());
    }

    /** Ceiling refusals happen before charging, so an impossible grant cannot cost the player items. */
    @Test
    void buyRefusesOverflowAndConfiguredLimitWithoutTakingItems()
    {
        player.getInventory().setItem(0, iron(2));
        pool.set(Integer.MAX_VALUE - 50);

        assertFailure(service.buy(player, 1), "overflow");
        assertEquals(2, countIron(player.getInventory()));
        assertEquals(Integer.MAX_VALUE - 50, pool.get());
        verify(data, never()).setBonusClaimBlocks(any());

        pool.set(0);
        service = service(0.5, 150, true);
        assertFailure(service.buy(player, 2), "limit-reached", "limit", 150);
        assertEquals(2, countIron(player.getInventory()));
        assertEquals(0, pool.get());
        verify(data, never()).setBonusClaimBlocks(any());
    }

    /** If saving a grant fails, rollback and refund make the failure cost the plugin, never the player. */
    @Test
    void buyRollsBackPoolAndRefundsItemsWhenPersistenceThrows()
    {
        pool.set(50);
        player.getInventory().setItem(0, iron(2));
        doThrow(new RuntimeException("write failed")).when(store).savePlayerData(playerId, data);

        BarterService.Result result = service.buy(player, 1);

        assertFailure(result, "transaction-failed");
        assertEquals(2, countIron(player.getInventory()));
        assertEquals(50, pool.get());
        verify(store).savePlayerDataSync(playerId, data);
        assertTrue(logs.contains(Level.SEVERE));
    }

    /** Refusing a stale pool read avoids overwriting a concurrent change after charging begins. */
    @Test
    void buyRefusesIfPoolChangesBetweenWarmAndPrepareReads()
    {
        player.getInventory().setItem(0, iron(1));
        AtomicInteger reads = new AtomicInteger();
        when(data.getBonusClaimBlocks()).thenAnswer(invocation -> switch (reads.getAndIncrement())
        {
            case 0, 1 -> 10;
            default -> 11;
        });

        BarterService.Result result = service.buy(player, 1);

        assertFailure(result, "transaction-failed");
        assertEquals(1, countIron(player.getInventory()));
        verify(data, never()).setBonusClaimBlocks(any());
        assertTrue(logs.contains(Level.WARNING));
    }

    /** Trades must use GP's corrected pool rather than erase its lazy claims bookkeeping update. */
    @Test
    void buyUsesPoolCorrectedByClaimsWarmAndLogsWarning()
    {
        pool.set(10);
        player.getInventory().setItem(0, iron(1));
        doAnswer(invocation ->
        {
            pool.set(20);
            return new Vector<>();
        }).when(data).getClaims();

        BarterService.Result result = service.buy(player, 1);

        assertSuccess(result, "bought", "blocks", 100L, "items", 1, "item", "iron ingot");
        assertEquals(120, pool.get());
        assertTrue(logs.contains(Level.WARNING));
    }

    /** Disabled or unpreparable sales must not remove blocks or expose a path around configuration. */
    @Test
    void sellRejectsDisabledNonPositiveAndUnavailableRequests()
    {
        service = service(0.5, 0, false);
        assertFailure(service.sell(player, 1), "selling-disabled");

        service = service(0.5, 0, true);
        assertFailure(service.sell(player, 0), "invalid-amount");
        GriefPrevention.instance = null;
        assertFailure(service.sell(player, 1), "data-unavailable");

        GriefPrevention gp = mock(GriefPrevention.class);
        gp.dataStore = null;
        GriefPrevention.instance = gp;
        assertFailure(service.sell(player, 1), "data-unavailable");
    }

    /** Only free bonus blocks may be sold; earned or claim-reserved blocks are not currency. */
    @Test
    void sellRefusesInsufficientPoolAndBlocksInUse()
    {
        pool.set(40);
        when(data.getRemainingClaimBlocks()).thenReturn(1000);
        assertFailure(service.sell(player, 50), "not-enough-blocks", "have", 40);
        assertEquals(40, pool.get());

        pool.set(100);
        when(data.getRemainingClaimBlocks()).thenReturn(25);
        assertFailure(service.sell(player, 50), "blocks-in-use", "available", 25);
        assertEquals(100, pool.get());
        verify(data, never()).setBonusClaimBlocks(any());
    }

    /** A sale that cannot pay one item must be refused before its bonus blocks are deducted. */
    @Test
    void sellRefusesRefundSmallerThanOneItem()
    {
        pool.set(100);
        when(data.getRemainingClaimBlocks()).thenReturn(100);
        service = service(0.5, 0, true);

        assertFailure(service.sell(player, 1), "amount-too-small", "item", "iron ingot");
        assertEquals(100, pool.get());
        verify(data, never()).setBonusClaimBlocks(any());
    }

    /** The payout follows the configured floor while debiting and persisting only the bonus pool. */
    @Test
    void sellDeductsPoolAndPaysFloorOfRefundInItems()
    {
        pool.set(500);
        when(data.getRemainingClaimBlocks()).thenReturn(500);

        BarterService.Result result = service.sell(player, 250);

        assertSuccess(result, "sold", "blocks", 250, "items", 1, "item", "iron ingot");
        assertEquals(250, pool.get());
        assertEquals(1, countIron(player.getInventory()));
        verify(store).savePlayerData(playerId, data);
    }

    /** Decimal arithmetic avoids losing an item to binary floating-point rounding at the refund boundary. */
    @Test
    void sellUsesDecimalPrecisionForFractionalRefundRatio()
    {
        pool.set(10000);
        when(data.getRemainingClaimBlocks()).thenReturn(10000);
        service = service(0.29, 0, true);

        BarterService.Result result = service.sell(player, 10000);

        assertSuccess(result, "sold", "blocks", 10000, "items", 29, "item", "iron ingots");
        assertEquals(29, countIron(player.getInventory()));
    }

    /** Persisting the deduction before payout ensures a failure cannot give items without debiting blocks. */
    @Test
    void sellPersistsDeductionBeforeHandingOverItems()
    {
        pool.set(300);
        when(data.getRemainingClaimBlocks()).thenReturn(300);
        AtomicInteger poolAtSave = new AtomicInteger(-1);
        AtomicInteger itemsAtSave = new AtomicInteger(-1);
        doAnswer(invocation ->
        {
            poolAtSave.set(pool.get());
            itemsAtSave.set(countIron(player.getInventory()));
            return null;
        }).when(store).savePlayerData(playerId, data);

        BarterService.Result result = service.sell(player, 200);

        assertTrue(result.ok());
        assertEquals(100, poolAtSave.get(), "deduction must precede the durable save");
        assertEquals(0, itemsAtSave.get(), "the payout must follow the durable save");
        assertEquals(1, countIron(player.getInventory()));
    }

    /** A failed deduction save must restore blocks and withhold the items, never leave an unpaid sale. */
    @Test
    void sellRestoresPoolAndDoesNotPayItemsWhenPersistenceThrows()
    {
        pool.set(300);
        when(data.getRemainingClaimBlocks()).thenReturn(300);
        doThrow(new RuntimeException("write failed")).when(store).savePlayerData(playerId, data);

        BarterService.Result result = service.sell(player, 200);

        assertFailure(result, "transaction-failed");
        assertEquals(300, pool.get());
        assertEquals(0, countIron(player.getInventory()));
        verify(store).savePlayerDataSync(playerId, data);
        assertTrue(logs.contains(Level.SEVERE));
    }

    /** Accrued claim blocks are earned by playing and must never be sold or otherwise rewritten. */
    @Test
    void sellWritesOnlyTheBonusPoolAndNeverAccruedBlocks()
    {
        pool.set(400);
        when(data.getRemainingClaimBlocks()).thenReturn(400);

        BarterService.Result result = service.sell(player, 200);

        assertTrue(result.ok());
        verify(data).setBonusClaimBlocks(200);
        verify(data, never()).setAccruedClaimBlocks(any());
        verify(data, never()).setAccruedClaimBlocksLimit(anyInt());
    }

    /** Info must report the same bonus-pool basis as trades and refuse when GP data is unavailable. */
    @Test
    void infoReportsExchangeAndPlayerPoolOrUnavailable()
    {
        pool.set(75);
        when(data.getRemainingClaimBlocks()).thenReturn(125);

        BarterService.Result result = service.info(player);

        assertSuccess(result, "info", "item", "iron ingot", "blocks", 100,
                "purchased", 75, "available", 125);
        GriefPrevention.instance = null;
        assertFailure(service.info(player), "data-unavailable");
    }

    private void bindPool()
    {
        when(data.getBonusClaimBlocks()).thenAnswer(invocation -> pool.get());
        doAnswer(invocation ->
        {
            pool.set(invocation.getArgument(0));
            return null;
        }).when(data).setBonusClaimBlocks(any());
        when(data.getClaims()).thenReturn(new Vector<>());
        when(data.getRemainingClaimBlocks()).thenAnswer(invocation -> pool.get());
    }

    private BarterService service(double ratio, int limit, boolean sellingEnabled)
    {
        return new BarterService(new BarterSettings(
                new ItemStack(Material.IRON_INGOT), "iron ingots", 100, sellingEnabled, ratio, limit), logger);
    }

    private static ItemStack iron(int amount)
    {
        return new ItemStack(Material.IRON_INGOT, amount);
    }

    private static int countIron(PlayerInventory inventory)
    {
        int count = 0;
        for (ItemStack stack : inventory.getStorageContents())
        {
            if (stack != null && stack.isSimilar(new ItemStack(Material.IRON_INGOT)))
            {
                count += stack.getAmount();
            }
        }
        return count;
    }

    private void assertFailure(BarterService.Result result, String key, Object... placeholders)
    {
        assertFalse(result.ok(), result.messageKey() + " " + logs.messages());
        assertEquals(key, result.messageKey());
        assertArrayEquals(placeholders, result.placeholders());
    }

    private void assertSuccess(BarterService.Result result, String key, Object... placeholders)
    {
        assertTrue(result.ok(), result.messageKey() + " " + logs.messages());
        assertEquals(key, result.messageKey());
        assertArrayEquals(placeholders, result.placeholders());
    }

    private static final class CapturingHandler extends Handler
    {
        private final List<LogRecord> records = new ArrayList<>();

        @Override
        public void publish(LogRecord record)
        {
            records.add(record);
        }

        @Override
        public void flush()
        {
        }

        @Override
        public void close()
        {
        }

        boolean contains(Level level)
        {
            return records.stream().anyMatch(record -> record.getLevel().equals(level));
        }

        List<String> messages()
        {
            return records.stream().map(LogRecord::getMessage).toList();
        }
    }
}
