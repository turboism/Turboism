package dev.turboism.plugin.acp.support;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

import dev.turboism.sdk.i18n.PluginLocalization;
import java.text.MessageFormat;
import java.util.Locale;
import java.util.Map;
import org.junit.jupiter.api.Test;

/** Resolves MCP tool ids reported by agents to the catalog's localized short names. */
final class AcpToolLabelsTest {

    private static final Map<String, String> CATALOG = Map.of(
            "tool-name.turboism.model_objects.read", "Read model objects",
            "tool-name.turboism.parameters.structure.apply", "Apply parameter folders",
            "tool-name.turboism.rotate3d.read", "Read 3D rotation",
            "tool-name.turboism.mesh_edit_mirror.apply", "Apply mesh mirror");

    @Test
    void resolvesTheDottedToolIdAnAgentReports() {
        final AcpToolLabels.Label label = AcpToolLabels.resolve(localization(), "turboism.model_objects.read");
        assertEquals("turboism.model_objects.read", label.id());
        assertEquals("Read model objects", label.name());
    }

    @Test
    void resolvesHarnessWrapperFormsAndFlattenedIds() {
        assertEquals(
                "turboism.parameters.structure.apply",
                AcpToolLabels.resolve(localization(), "turboism: turboism.parameters.structure.apply")
                        .id());
        assertEquals(
                "turboism.parameters.structure.apply",
                AcpToolLabels.resolve(localization(), "mcp__turboism__parameters_structure_apply")
                        .id());
        assertEquals(
                "turboism.parameters.structure.apply",
                AcpToolLabels.resolve(localization(), "mcp_turboism_parameters_structure_apply")
                        .id());
    }

    @Test
    void flattensToolIdsWithoutSplittingTheirOwnUnderscores() {
        // Both model_objects and mesh_edit_mirror carry an underscore of their own, so the lookup
        // must re-dot the separators exactly.
        assertEquals(
                "turboism.model_objects.read",
                AcpToolLabels.resolve(localization(), "model_objects_read").id());
        assertEquals(
                "turboism.mesh_edit_mirror.apply",
                AcpToolLabels.resolve(localization(), "mesh_edit_mirror_apply").id());
    }

    @Test
    void dropsTheSeparatorBeforeADigitToStayInsideTheCatalogKeyGrammar() {
        assertEquals("tool-name.turboism.rotate3d.read", AcpToolLabels.key("turboism.rotate_3d.read"));
        assertEquals(
                "turboism.rotate_3d.read",
                AcpToolLabels.resolve(localization(), "turboism.rotate_3d.read").id());
    }

    @Test
    void leavesAgentOwnToolsAndProseUntouched() {
        assertNull(AcpToolLabels.resolve(localization(), "Edit"));
        assertNull(AcpToolLabels.resolve(localization(), "Run the failing test"));
        assertNull(AcpToolLabels.resolve(localization(), "turboism.unknown.tool"));
        assertNull(AcpToolLabels.resolve(localization(), ""));
        assertNull(AcpToolLabels.resolve(localization(), null));
        assertNull(AcpToolLabels.resolve(localization(), "turboism." + "read".repeat(40)));
    }

    @Test
    void neverResolvesAgainstAnUnavailableCatalog() {
        assertNull(AcpToolLabels.resolve(PluginLocalization.unavailable(), "turboism.model_objects.read"));
        assertNull(AcpToolLabels.resolve(null, "turboism.model_objects.read"));
    }

    private static PluginLocalization localization() {
        return new PluginLocalization() {
            @Override
            public Locale locale() {
                return Locale.ENGLISH;
            }

            @Override
            public String text(final String key) {
                return CATALOG.getOrDefault(key, key);
            }

            @Override
            public String format(final String key, final Object... arguments) {
                return new MessageFormat(text(key), locale()).format(arguments);
            }

            @Override
            public boolean contains(final String key) {
                return CATALOG.containsKey(key);
            }
        };
    }
}
