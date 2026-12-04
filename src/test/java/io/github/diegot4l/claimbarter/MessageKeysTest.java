package io.github.diegot4l.claimbarter;

import org.bukkit.configuration.file.YamlConfiguration;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class MessageKeysTest
{
    /** A missing template renders a diagnostic to players, so key drift must fail in tests instead. */
    @Test
    void javaMessageKeysAndConfiguredKeysStayInSync() throws IOException
    {
        Pattern sendingCall = Pattern.compile("\\.send\\s*\\(|\\bResult\\s*\\.\\s*(?:ok|fail)\\s*\\(");
        Set<String> javaKeys = new HashSet<>();
        List<String> unparsedCalls = new ArrayList<>();
        int callSites = 0;
        int literalKeys = 0;
        try (Stream<Path> paths = Files.walk(Path.of("src/main/java")))
        {
            for (Path path : paths.filter(file -> file.toString().endsWith(".java")).toList())
            {
                String source = Files.readString(path);
                Matcher matcher = sendingCall.matcher(source);
                while (matcher.find())
                {
                    callSites++;
                    boolean resultCall = matcher.group().startsWith("Result");
                    List<String> arguments = arguments(source, matcher.end() - 1);
                    int keyIndex = resultCall ? 0 : 1;
                    if (arguments.size() <= keyIndex)
                    {
                        unparsedCalls.add(path + ":" + lineNumber(source, matcher.start()) + " " + matcher.group());
                        continue;
                    }
                    String keyArgument = arguments.get(keyIndex);
                    Matcher key = Pattern.compile("^\"([^\"\\\\]*)\"$").matcher(keyArgument);
                    if (key.matches())
                    {
                        javaKeys.add(key.group(1));
                        literalKeys++;
                    }
                    else if (!resultCall && keyArgument.equals("result.messageKey()"))
                    {
                        // BarterCommand forwards the key already checked at each Result.ok/fail call.
                        literalKeys++;
                    }
                    else
                    {
                        unparsedCalls.add(path + ":" + lineNumber(source, matcher.start()) + " "
                                + matcher.group() + " key argument: " + keyArgument);
                    }
                }
            }
        }
        assertTrue(unparsedCalls.isEmpty(), "Message call sites must use literal keys or the parser must be extended: "
                + unparsedCalls);
        assertEquals(callSites, literalKeys, "Every message call site must be matched by the literal-key parser");

        YamlConfiguration config = YamlConfiguration.loadConfiguration(Path.of("src/main/resources/config.yml").toFile());
        Set<String> configuredKeys = config.getConfigurationSection("messages").getKeys(false);
        configuredKeys.remove("prefix");
        Set<String> missing = new HashSet<>(javaKeys);
        missing.removeAll(configuredKeys);
        Set<String> dead = new HashSet<>(configuredKeys);
        dead.removeAll(javaKeys);

        assertTrue(missing.isEmpty(), "Java sends message keys absent under messages: in config.yml: " + missing);
        assertTrue(dead.isEmpty(), "Unused keys under messages: in config.yml: " + dead);
    }

    private static List<String> arguments(String source, int openingParenthesis)
    {
        List<String> arguments = new ArrayList<>();
        int argumentStart = openingParenthesis + 1;
        int depth = 1;
        boolean inString = false;
        boolean inCharacter = false;
        boolean escaped = false;
        for (int i = openingParenthesis + 1; i < source.length(); i++)
        {
            char current = source.charAt(i);
            if (escaped)
            {
                escaped = false;
                continue;
            }
            if ((inString || inCharacter) && current == '\\')
            {
                escaped = true;
                continue;
            }
            if (!inCharacter && current == '"')
            {
                inString = !inString;
            }
            else if (!inString && current == '\'')
            {
                inCharacter = !inCharacter;
            }
            else if (!inString && !inCharacter)
            {
                if (current == '(')
                {
                    depth++;
                }
                else if (current == ')')
                {
                    depth--;
                    if (depth == 0)
                    {
                        arguments.add(source.substring(argumentStart, i).trim());
                        return arguments;
                    }
                }
                else if (current == ',' && depth == 1)
                {
                    arguments.add(source.substring(argumentStart, i).trim());
                    argumentStart = i + 1;
                }
            }
        }
        return List.of();
    }

    private static int lineNumber(String source, int offset)
    {
        return (int) source.substring(0, offset).chars().filter(character -> character == '\n').count() + 1;
    }
}
