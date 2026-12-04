package io.github.diegot4l.claimbarter;

import net.kyori.adventure.text.Component;
import org.bukkit.Material;
import org.bukkit.configuration.file.FileConfiguration;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.inventory.ItemFactory;
import org.bukkit.inventory.ItemStack;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.mockbukkit.mockbukkit.MockBukkit;
import org.mockbukkit.mockbukkit.ServerMock;
import org.mockbukkit.mockbukkit.inventory.ItemFactoryMock;

import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.spy;

class BarterSettingsTest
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

    // A server with no customization must still charge the documented baseline item and rates.
    @Test
    void emptyConfigUsesDocumentedDefaults()
    {
        BarterSettings settings = settings(new YamlConfiguration());

        assertEquals(Material.IRON_INGOT, settings.currency().getType());
        assertEquals(1, settings.currency().getAmount());
        // MockBukkit reports hasItemMeta() for an untouched stack; similarity
        // to a fresh stack still verifies no configured components were added.
        assertTrue(settings.currency().isSimilar(new ItemStack(Material.IRON_INGOT)));
        assertEquals("iron ingots", settings.currencyPlural());
        assertEquals(100, settings.blocksPerItem());
        assertTrue(settings.sellingEnabled());
        assertEquals(0.5D, settings.refundRatio());
        assertEquals(0, settings.maxPurchasedBlocks());
    }

    // Derived plurals must remain readable across suffix rules, and ordinary lower-case input must not break reloads.
    @ParameterizedTest
    @MethodSource("derivedPlurals")
    void derivesPluralAndAcceptsLowerCaseMaterialNames(String material, String plural)
    {
        FileConfiguration config = new YamlConfiguration();
        config.set("currency.item", material);

        BarterSettings settings = settings(config);

        assertEquals(plural, settings.currencyName(2));
        assertEquals(settings.currencyName(), settings.currencyName(1));
    }

    private static Stream<Arguments> derivedPlurals()
    {
        return Stream.of(
                Arguments.of("iron_ingot", "iron ingots"),
                Arguments.of("TORCH", "torches"),
                Arguments.of("SHULKER_BOX", "shulker boxes"),
                Arguments.of("POPPY", "poppies"),
                Arguments.of("CLAY", "clays"),
                Arguments.of("GLASS", "glass"));
    }

    // Operators need an escape hatch for irregular plurals without whitespace becoming visible in chat.
    @Test
    void explicitPluralWinsAndSurroundingWhitespaceIsStripped()
    {
        FileConfiguration config = new YamlConfiguration();
        config.set("currency.item", "  TORCH  ");
        config.set("currency.item-plural", "  fire torches  ");

        BarterSettings settings = settings(config);

        assertEquals("torch", settings.currencyName());
        assertEquals("fire torches", settings.currencyName(2));
    }

    // Reject malformed settings at load time and identify the key operators need to correct.
    @ParameterizedTest
    @MethodSource("invalidSettings")
    void rejectsInvalidSettingsAndNamesTheConfigKey(String path, Object value)
    {
        FileConfiguration config = new YamlConfiguration();
        config.set(path, value);

        InvalidSettingException exception = assertThrows(InvalidSettingException.class,
                () -> BarterSettings.from(config));

        assertTrue(exception.getMessage().contains(path), exception.getMessage());
    }

    private static Stream<Arguments> invalidSettings()
    {
        // Non-item materials such as WATER are omitted because new ItemStack rejects them before BarterSettings can.
        return Stream.of(
                Arguments.of("currency.item-plural", "iron& ingots"),
                Arguments.of("currency.item-plural", "iron\u00A7a ingots"),
                Arguments.of("currency.item-plural", "iron{ ingots"),
                Arguments.of("currency.item-plural", "iron} ingots"),
                Arguments.of("currency.blocks-per-item", 0),
                Arguments.of("currency.blocks-per-item", -1),
                Arguments.of("selling.refund-ratio", -0.01D),
                Arguments.of("selling.refund-ratio", 1.01D),
                Arguments.of("limits.max-purchased-blocks", -1),
                Arguments.of("currency.item", "NOT_A_MATERIAL"),
                Arguments.of("currency.item", "AIR"));
    }

    // The full-refund and no-refund bounds are valid policy choices, not malformed configuration.
    @ParameterizedTest
    @MethodSource("acceptedRefundRatios")
    void acceptsRefundRatioEndpoints(double ratio)
    {
        FileConfiguration config = new YamlConfiguration();
        config.set("selling.refund-ratio", ratio);

        assertEquals(ratio, settings(config).refundRatio());
    }

    private static Stream<Double> acceptedRefundRatios()
    {
        return Stream.of(0.0D, 1.0D);
    }

    // Invalid /give syntax should disable bad configuration cleanly instead of leaking a parser exception.
    @Test
    void componentStringParserFailureBecomesInvalidSettingException()
    {
        ItemFactoryMock realFactory = new ItemFactoryMock();
        ItemFactory factory = spy(realFactory);
        doThrow(new IllegalArgumentException("invalid component string"))
                .when(factory).createItemStack(anyString());
        useItemFactory(factory);

        FileConfiguration config = new YamlConfiguration();
        config.set("currency.item", "minecraft:iron_ingot[minecraft:custom_data={coin:1}]");

        InvalidSettingException exception = assertThrows(InvalidSettingException.class,
                () -> BarterSettings.from(config));

        assertTrue(exception.getMessage().contains("currency.item"), exception.getMessage());
    }

    // A component-form currency that resolves to a plain stack must not silently broaden accepted currency.
    @Test
    void componentStringWithoutMetaIsRejected()
    {
        ItemStack noMeta = mock(ItemStack.class);
        doReturn(Material.IRON_INGOT).when(noMeta).getType();
        doReturn(false).when(noMeta).hasItemMeta();
        ItemFactoryMock realFactory = new ItemFactoryMock();
        ItemFactory factory = spy(realFactory);
        doReturn(noMeta).when(factory).createItemStack(anyString());
        useItemFactory(factory);

        FileConfiguration config = new YamlConfiguration();
        config.set("currency.item", "minecraft:iron_ingot[minecraft:custom_data={coin:1}]");

        InvalidSettingException exception = assertThrows(InvalidSettingException.class,
                () -> BarterSettings.from(config));

        assertTrue(exception.getMessage().contains("currency.item"), exception.getMessage());
        assertTrue(exception.getMessage().contains("carries no components"), exception.getMessage());
    }

    // Configured item names should describe minted currency, while templates stay one item for comparisons.
    @Test
    void componentItemNameDrivesCurrencyNameAndAmountIsNormalized()
    {
        ItemStack namedCurrency = new ItemStack(Material.IRON_INGOT, 32);
        var meta = namedCurrency.getItemMeta();
        meta.itemName(Component.text("Iron Penny"));
        namedCurrency.setItemMeta(meta);
        ItemFactoryMock realFactory = new ItemFactoryMock();
        ItemFactory factory = spy(realFactory);
        doReturn(namedCurrency).when(factory).createItemStack(anyString());
        useItemFactory(factory);

        FileConfiguration config = new YamlConfiguration();
        config.set("currency.item", "minecraft:iron_ingot[minecraft:item_name=\"Iron Penny\"]");

        BarterSettings settings = settings(config);

        assertEquals("iron penny", settings.currencyName());
        assertEquals(1, settings.currency().getAmount());
    }

    private static void useItemFactory(ItemFactory factory)
    {
        MockBukkit.unmock();
        MockBukkit.mock(new ItemFactoryServerMock(factory));
    }

    private static BarterSettings settings(FileConfiguration config)
    {
        try
        {
            return BarterSettings.from(config);
        }
        catch (InvalidSettingException e)
        {
            throw new AssertionError("Expected valid settings", e);
        }
    }

    private static final class ItemFactoryServerMock extends ServerMock
    {
        private final ItemFactory itemFactory;

        private ItemFactoryServerMock(ItemFactory itemFactory)
        {
            this.itemFactory = itemFactory;
        }

        @Override
        public ItemFactory getItemFactory()
        {
            return itemFactory;
        }
    }
}
