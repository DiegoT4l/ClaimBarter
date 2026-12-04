package io.github.diegot4l.claimbarter;

import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.serializer.plain.PlainTextComponentSerializer;
import org.bukkit.configuration.file.YamlConfiguration;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockbukkit.mockbukkit.MockBukkit;
import org.mockbukkit.mockbukkit.ServerMock;
import org.mockbukkit.mockbukkit.entity.PlayerMock;

import java.io.StringReader;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.logging.Handler;
import java.util.logging.Level;
import java.util.logging.LogRecord;
import java.util.logging.Logger;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class MessagesTest
{
    private ServerMock server;

    @BeforeEach
    void setUp()
    {
        server = MockBukkit.mock();
    }

    @AfterEach
    void tearDown()
    {
        MockBukkit.unmock();
    }

    // A typo should stay visible, and operator values containing replacement metacharacters must survive literally.
    @Test
    void prefixesAndSubstitutesPairsLiterallyWhileLeavingUnknownPlaceholders()
    {
        Messages messages = messages("messages:\n"
                + "  prefix: '&8[P]&r '\n"
                + "  rendered: '&7{value}|{count}|{unknown}'\n");

        Component rendered = messages.render("rendered", "value", "$5\\value", "count", 12);

        assertEquals("[P] $5\\value|12|{unknown}", plain(rendered));
    }

    // The singular key is a prefix of the plural key, so substitution must not depend on argument order.
    @Test
    void itemAndItemsPlaceholdersResolveRegardlessOfArgumentOrder()
    {
        Messages messages = messages("messages:\n  rendered: '&a{item} / {items}'\n");

        Component singularFirst = messages.render("rendered", "item", "torch", "items", "torches");
        Component pluralFirst = messages.render("rendered", "items", "torches", "item", "torch");

        assertEquals("torch / torches", plain(singularFirst));
        assertEquals(plain(singularFirst), plain(pluralFirst));
    }

    // Older configs may lack the messages section or a newer key, and malformed placeholder pairs must fail loudly.
    @Test
    void nullSectionHasNoPrefixAndMissingKeysAreVisibleAndOddPairsFail()
    {
        Messages messages = new Messages(null, logger("null-section"));

        assertEquals("Missing message: absent", plain(messages.render("absent")));
        assertThrows(IllegalArgumentException.class,
                () -> messages.render("absent", "only-one-key"));
    }

    // Color codes are part of the config interface; verify they become styling rather than visible text.
    @Test
    void legacyAmpersandColorsAreParsedIntoAdventureComponents()
    {
        Messages messages = messages("messages:\n  rendered: '&aGreen text'\n");

        Component rendered = messages.render("rendered");

        assertEquals("Green text", plain(rendered));
        assertEquals(NamedTextColor.GREEN, rendered.color());
    }

    // saveDefaultConfig does not replace old configs, so warn operators about legacy double plurals but not {items}.
    @Test
    void warnsOnceForHandPluralisationButNotForItemsPlaceholder()
    {
        Logger logger = logger("plural-warning");
        List<LogRecord> records = new ArrayList<>();
        Handler handler = new Handler()
        {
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
        };
        logger.addHandler(handler);
        try
        {
            YamlConfiguration config = yaml("messages:\n"
                    + "  prefix: ''\n"
                    + "  old-template: '{item}s'\n"
                    + "  plural-template: '{items}'\n");
            new Messages(config.getConfigurationSection("messages"), logger);
        }
        finally
        {
            logger.removeHandler(handler);
        }

        assertEquals(1, records.size());
        assertEquals(Level.WARNING, records.getFirst().getLevel());
        assertTrue(records.getFirst().getMessage().contains("old-template"));
    }

    // Command feedback must reach the player as the same prefixed, rendered component tested above.
    @Test
    void sendDeliversRenderedMessageToPlayer()
    {
        PlayerMock player = server.addPlayer();
        Messages messages = messages("messages:\n"
                + "  prefix: '&8[P]&r '\n"
                + "  greeting: '&aHello {name}'\n");

        messages.send(player, "greeting", "name", "Alex");

        assertEquals("[P] Hello Alex", plain(player.nextComponentMessage()));
    }

    private static Messages messages(String yaml)
    {
        return new Messages(yaml(yaml).getConfigurationSection("messages"), logger("messages"));
    }

    private static YamlConfiguration yaml(String contents)
    {
        return YamlConfiguration.loadConfiguration(new StringReader(contents));
    }

    private static String plain(Component component)
    {
        return PlainTextComponentSerializer.plainText().serialize(component);
    }

    private static Logger logger(String name)
    {
        Logger logger = Logger.getLogger("claimbarter-test-" + name + "-" + UUID.randomUUID());
        logger.setUseParentHandlers(false);
        logger.setLevel(Level.ALL);
        return logger;
    }
}
