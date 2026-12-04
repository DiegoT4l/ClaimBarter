package io.github.diegot4l.claimbarter;

import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.assertTrue;

class ResourceFilteringTest
{
    /** Maven replaces ${...} while packaging, so source resources must not contain accidental expressions. */
    @Test
    void onlyPluginDescriptorMayContainMavenFilteringExpressions() throws IOException
    {
        List<String> violations = new ArrayList<>();
        try (Stream<Path> paths = Files.walk(Path.of("src/main/resources")))
        {
            for (Path path : paths.filter(Files::isRegularFile).toList())
            {
                if (!path.getFileName().toString().equals("plugin.yml")
                        && Files.readString(path).contains("${"))
                {
                    violations.add(path.toString());
                }
            }
        }
        assertTrue(violations.isEmpty(), "Literal ${ is Maven-filtered in resources: " + violations);
    }
}
