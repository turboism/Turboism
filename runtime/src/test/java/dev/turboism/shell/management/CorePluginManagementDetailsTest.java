package dev.turboism.shell.management;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotSame;
import static org.junit.jupiter.api.Assertions.assertThrows;

import dev.turboism.internal.core.CorePluginManagement;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.Test;

class CorePluginManagementDetailsTest {

    @Test
    void defaultDetailsProjectsExistingPluginRow() {
        final CorePluginManagement.PluginInfo plugin = plugin();
        final CorePluginManagement management = new CorePluginManagement() {
            @Override
            public List<PluginInfo> plugins() {
                return List.of(plugin);
            }

            @Override
            public OperationResult install() {
                return rejected();
            }

            @Override
            public OperationResult uninstall(final String pluginId) {
                return rejected();
            }

            @Override
            public OperationResult setEnabled(final String pluginId, final boolean enabled) {
                return rejected();
            }
        };

        final CorePluginManagement.PluginDetails details =
                management.details(plugin.id()).orElseThrow();

        assertEquals(plugin, details.plugin());
        assertEquals(List.of(), details.authors());
        assertEquals(Optional.empty(), details.readme());
    }

    @Test
    void detailsCollectionsAreDefensivelyCopied() {
        final ArrayList<CorePluginManagement.Author> authors =
                new ArrayList<>(List.of(new CorePluginManagement.Author("Author", Optional.empty())));
        final ArrayList<String> capabilities = new ArrayList<>(List.of("example"));

        final CorePluginManagement.PluginDetails details = new CorePluginManagement.PluginDetails(
                plugin(),
                "[0.67.0,1.0.0)",
                authors,
                "MIT",
                Optional.empty(),
                List.of(),
                List.of(),
                capabilities,
                false,
                "none",
                List.of(),
                List.of(),
                "",
                List.of(),
                List.of(),
                List.of(),
                Optional.of("# README"));

        authors.clear();
        capabilities.clear();
        assertNotSame(authors, details.authors());
        assertEquals(1, details.authors().size());
        assertEquals(List.of("example"), details.capabilities());
        assertThrows(
                UnsupportedOperationException.class,
                () -> details.capabilities().add("mutated"));
    }

    @Test
    void cubismVersionDeclarationsAreImmutableAndFullVersionsMustBeSupported() {
        final ArrayList<String> supported = new ArrayList<>(List.of("5.0.00", "5.2.00"));
        final ArrayList<String> full = new ArrayList<>(List.of("5.2.00"));
        final CorePluginManagement.CubismCompatibility value =
                new CorePluginManagement.CubismCompatibility(supported, Optional.of(full));
        supported.clear();
        full.clear();
        assertEquals(List.of("5.0.00", "5.2.00"), value.supportedVersions());
        assertEquals(List.of("5.2.00"), value.fullFeatureVersions().orElseThrow());
        assertThrows(
                UnsupportedOperationException.class,
                () -> value.supportedVersions().clear());
        assertThrows(
                UnsupportedOperationException.class,
                () -> value.fullFeatureVersions().orElseThrow().clear());
        assertThrows(
                IllegalArgumentException.class,
                () -> new CorePluginManagement.CubismCompatibility(List.of("5.0.00"), Optional.of(List.of("5.2.00"))));
    }

    private static CorePluginManagement.PluginInfo plugin() {
        return new CorePluginManagement.PluginInfo(
                "example.plugin",
                "Example",
                "1.0.0",
                "Description",
                "ENABLED",
                "ENABLED",
                false,
                Optional.empty(),
                "development",
                List.of("example"));
    }

    private static CorePluginManagement.OperationResult rejected() {
        return CorePluginManagement.OperationResult.rejected("not used");
    }
}
