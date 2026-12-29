package dev.turboism.ui.action;

import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;

/**
 * Static guard ensuring that every first-party plugin Java source relying on
 * {@code ActionContext.uiEvent()} declares internal widget actions with
 * {@code Action.internalWidget(...)} or {@code ActionScope.INTERNAL_WIDGET}.
 */
class FirstPartyPluginActionScopeGuardTest {

    @Test
    void firstPartyPluginsUsingUiEventDeclareInternalWidgetActionScope() throws IOException {
        final Path pluginsRoot = resolvePluginsRoot();
        assertTrue(Files.isDirectory(pluginsRoot), "Expected plugins directory at " + pluginsRoot);

        final List<String> violations = new ArrayList<>();
        try (Stream<Path> walk = Files.walk(pluginsRoot)) {
            final List<Path> pluginSources = walk.filter(path -> path.toString().endsWith(".java"))
                    .filter(path -> path.toString().replace('\\', '/').contains("/src/main/java/"))
                    .sorted()
                    .toList();
            for (final Path source : pluginSources) {
                final String content = Files.readString(source);
                if (!content.contains(".uiEvent()")) {
                    continue;
                }
                final boolean declaresInternalWidget =
                        content.contains("Action.internalWidget(") || content.contains("ActionScope.INTERNAL_WIDGET");
                if (!declaresInternalWidget) {
                    violations.add(pluginsRoot.relativize(source).toString());
                }
            }
        }
        assertTrue(
                violations.isEmpty(),
                "First-party plugin sources referencing ActionContext.uiEvent() must declare internal widget actions "
                        + "via Action.internalWidget(...) or ActionScope.INTERNAL_WIDGET: "
                        + violations);
    }

    private static Path resolvePluginsRoot() {
        Path current = Path.of("").toAbsolutePath().normalize();
        for (int depth = 0; depth < 6 && current != null; depth++) {
            final Path candidate = current.resolve("plugins");
            if (Files.isDirectory(candidate) && Files.isDirectory(candidate.resolve("command-palette"))) {
                return candidate;
            }
            current = current.getParent();
        }
        throw new IllegalStateException("Unable to locate repository plugins directory");
    }
}
