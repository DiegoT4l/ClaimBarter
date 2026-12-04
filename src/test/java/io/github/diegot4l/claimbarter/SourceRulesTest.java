package io.github.diegot4l.claimbarter;

import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.assertTrue;

class SourceRulesTest
{
    private static final String ALLOWED_LITERAL_MARKER =
            "// source-rules: literal allowed, messages may be unloadable here";

    /** Keep the plugin entry point loadable by Bukkit while hiding implementation types from server APIs. */
    @Test
    void onlyPluginEntryPointIsPublicTopLevelType() throws IOException
    {
        List<String> violations = new ArrayList<>();
        Pattern type = Pattern.compile("^(\\s*)(public\\s+)?(?:abstract\\s+|final\\s+)?"
                + "(?:class|record|interface|enum)\\s+(\\w+).*");
        for (Path file : javaSources())
        {
            for (String line : Files.readAllLines(file))
            {
                Matcher declaration = type.matcher(line);
                if (declaration.matches() && declaration.group(1).isEmpty())
                {
                    boolean shouldBePublic = declaration.group(3).equals("ClaimBarterPlugin");
                    if (shouldBePublic != (declaration.group(2) != null))
                    {
                        violations.add(file + ": " + line.strip());
                    }
                }
            }
        }
        assertTrue(violations.isEmpty(), "Only ClaimBarterPlugin may be a public top-level type; violations: "
                + violations);
    }

    /** Messages belong in config so existing servers can translate them without rebuilding the plugin. */
    @Test
    void playerFacingCallsDoNotContainStringLiteralArguments() throws IOException
    {
        Pattern call = Pattern.compile("\\b(?:sendMessage|sendRichMessage|text|kick|sendActionBar|sendTitle)"
                + "\\s*\\(");
        Pattern literal = Pattern.compile("\"(?:\\\\.|[^\"\\\\])*\"");
        List<String> violations = new ArrayList<>();
        for (Path file : javaSources())
        {
            String source = Files.readString(file);
            Matcher calls = call.matcher(source);
            while (calls.find())
            {
                int open = source.indexOf('(', calls.start());
                int close = matchingParen(source, open);
                String arguments = source.substring(open + 1, close);
                int firstEnd = firstArgumentEnd(arguments);
                String firstArgument = arguments.substring(0, firstEnd);
                if (literal.matcher(firstArgument).find())
                {
                    int lineStart = source.lastIndexOf('\n', calls.start()) + 1;
                    int lineEnd = source.indexOf('\n', calls.start());
                    if (lineEnd < 0)
                    {
                        lineEnd = source.length();
                    }
                    String line = source.substring(lineStart, lineEnd);
                    if (!line.contains(ALLOWED_LITERAL_MARKER))
                    {
                        violations.add(file + ": " + line.strip());
                    }
                }
            }
        }
        assertTrue(violations.isEmpty(), "Move player-facing text to a key under messages: in config.yml; "
                + "literal calls: " + violations);
    }

    /** Braces on their own lines make control flow and declarations easy to scan consistently. */
    @Test
    void declarationsAndControlStatementsUseAllmanBraces() throws IOException
    {
        Pattern inlineBlock = Pattern.compile("^\\s*(?:(?:.*\\b(?:class|record|interface|enum|if|else|for|while"
                + "|try|catch|finally|switch|do)\\b.*)|(?:.*\\([^;]*\\)\\s*))\\{\\s*$");
        List<String> violations = new ArrayList<>();
        for (Path file : javaSources())
        {
            List<String> lines = Files.readAllLines(file);
            for (int i = 0; i < lines.size(); i++)
            {
                String line = lines.get(i);
                if (inlineBlock.matcher(line).matches() && !line.strip().startsWith("//"))
                {
                    violations.add(file + ":" + (i + 1) + ": " + line.strip());
                }
            }
        }
        assertTrue(violations.isEmpty(), "Put declaration and control-statement opening braces on the next line: "
                + violations);
    }

    private static List<Path> javaSources() throws IOException
    {
        try (Stream<Path> paths = Files.walk(Path.of("src/main/java")))
        {
            return paths.filter(path -> path.toString().endsWith(".java")).sorted().toList();
        }
    }

    private static int matchingParen(String source, int open)
    {
        int depth = 0;
        boolean quoted = false;
        boolean escaped = false;
        for (int i = open; i < source.length(); i++)
        {
            char current = source.charAt(i);
            if (quoted)
            {
                if (escaped)
                {
                    escaped = false;
                }
                else if (current == '\\')
                {
                    escaped = true;
                }
                else if (current == '"')
                {
                    quoted = false;
                }
            }
            else if (current == '"')
            {
                quoted = true;
            }
            else if (current == '(')
            {
                depth++;
            }
            else if (current == ')' && --depth == 0)
            {
                return i;
            }
        }
        throw new AssertionError("Unclosed player-facing method call at source offset " + open);
    }

    private static int firstArgumentEnd(String arguments)
    {
        int parentheses = 0;
        int brackets = 0;
        int braces = 0;
        boolean quoted = false;
        boolean escaped = false;
        for (int i = 0; i < arguments.length(); i++)
        {
            char current = arguments.charAt(i);
            if (quoted)
            {
                if (escaped)
                {
                    escaped = false;
                }
                else if (current == '\\')
                {
                    escaped = true;
                }
                else if (current == '"')
                {
                    quoted = false;
                }
                continue;
            }
            if (current == '"')
            {
                quoted = true;
            }
            else if (current == '(')
            {
                parentheses++;
            }
            else if (current == ')')
            {
                parentheses--;
            }
            else if (current == '[')
            {
                brackets++;
            }
            else if (current == ']')
            {
                brackets--;
            }
            else if (current == '{')
            {
                braces++;
            }
            else if (current == '}')
            {
                braces--;
            }
            else if (current == ',' && parentheses == 0 && brackets == 0 && braces == 0)
            {
                return i;
            }
        }
        return arguments.length();
    }
}
