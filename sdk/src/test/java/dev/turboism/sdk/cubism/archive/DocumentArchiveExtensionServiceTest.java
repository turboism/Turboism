package dev.turboism.sdk.cubism.archive;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.turboism.sdk.runtime.RuntimeSettings;
import java.nio.charset.StandardCharsets;
import org.junit.jupiter.api.Test;

class DocumentArchiveExtensionServiceTest {

    @Test
    void validatesNamespacesAndBuildsCanonicalEntryPaths() {
        assertEquals(
                "turboism/mirror-relation.json",
                DocumentArchiveExtensionService.entryPathForNamespace("mirror-relation"));
        assertEquals("turboism/mirror-axis.json", DocumentArchiveExtensionService.entryPathForNamespace("mirror-axis"));
        assertEquals("turboism/a.b_c-1.json", DocumentArchiveExtensionService.entryPathForNamespace("a.b_c-1"));
        assertEquals(
                "turboism/mirror-relation.json",
                DocumentArchiveExtensionService.validateEntryPath("turboism/mirror-relation.json"));
    }

    @Test
    void rejectsIllegalNamespacesAndPathTraversal() {
        assertThrows(IllegalArgumentException.class, () -> DocumentArchiveExtensionService.validateNamespace(null));
        assertThrows(IllegalArgumentException.class, () -> DocumentArchiveExtensionService.validateNamespace(""));
        assertThrows(IllegalArgumentException.class, () -> DocumentArchiveExtensionService.validateNamespace("   "));
        assertThrows(
                IllegalArgumentException.class, () -> DocumentArchiveExtensionService.validateNamespace("../escape"));
        assertThrows(
                IllegalArgumentException.class, () -> DocumentArchiveExtensionService.validateNamespace("foo/bar"));
        assertThrows(
                IllegalArgumentException.class, () -> DocumentArchiveExtensionService.validateNamespace("foo\\bar"));
        assertThrows(
                IllegalArgumentException.class, () -> DocumentArchiveExtensionService.validateNamespace("UpperCase"));
        assertThrows(
                IllegalArgumentException.class,
                () -> DocumentArchiveExtensionService.validateNamespace("-leading-dash"));
        assertThrows(
                IllegalArgumentException.class,
                () -> DocumentArchiveExtensionService.validateNamespace("a".repeat(65)));

        assertThrows(
                IllegalArgumentException.class, () -> DocumentArchiveExtensionService.validateEntryPath("main_xml"));
        assertThrows(
                IllegalArgumentException.class,
                () -> DocumentArchiveExtensionService.validateEntryPath("turboism/../main_xml.json"));
        assertThrows(
                IllegalArgumentException.class,
                () -> DocumentArchiveExtensionService.validateEntryPath("turboism/mirror-relation.xml"));
        assertThrows(
                IllegalArgumentException.class,
                () -> DocumentArchiveExtensionService.validateEntryPath("other/mirror-relation.json"));
    }

    @Test
    void enforcesOneMiBPayloadLimit() {
        final String exactLimit = "a".repeat(DocumentArchiveExtensionService.MAX_ENTRY_BYTES);
        final byte[] encoded = DocumentArchiveExtensionService.validatePayloadUtf8(exactLimit);
        assertEquals(DocumentArchiveExtensionService.MAX_ENTRY_BYTES, encoded.length);
        assertArrayEquals(exactLimit.getBytes(StandardCharsets.UTF_8), encoded);

        final String overLimit = "a".repeat(DocumentArchiveExtensionService.MAX_ENTRY_BYTES + 1);
        assertThrows(
                IllegalArgumentException.class, () -> DocumentArchiveExtensionService.validatePayloadUtf8(overLimit));
        assertThrows(NullPointerException.class, () -> DocumentArchiveExtensionService.validatePayloadUtf8(null));
    }

    @Test
    void defaultsAndUnavailableSentinelBehaveFailClosed() {
        assertTrue(DocumentArchiveSettings.DEFAULT.writeConfigToProjectFile());
        assertFalse(DocumentArchiveSettings.DEFAULT.useStandaloneFormat());

        final DocumentArchiveSettings updated = new DocumentArchiveSettings(false, true);
        final DocumentArchiveSettingsChangedEvent event =
                new DocumentArchiveSettingsChangedEvent(DocumentArchiveSettings.DEFAULT, updated);
        assertEquals(DocumentArchiveSettings.DEFAULT, event.previous());
        assertEquals(updated, event.current());

        final DocumentArchiveExtensionService unavailable = DocumentArchiveExtensionService.unavailable();
        assertFalse(unavailable.isAvailable());
        assertEquals(DocumentArchiveSettings.DEFAULT, unavailable.settings());
        assertThrows(UnsupportedOperationException.class, () -> unavailable.readUtf8("doc-1", "mirror-relation"));
        assertThrows(
                UnsupportedOperationException.class, () -> unavailable.writeUtf8("doc-1", "mirror-relation", "{}"));
        assertThrows(UnsupportedOperationException.class, () -> unavailable.remove("doc-1", "mirror-relation"));
        assertThrows(UnsupportedOperationException.class, () -> unavailable.onSettingsChanged(ignored -> {}));
    }

    @Test
    void runtimeSettingsPreservesNineArgCompatibilityAndArchiveDefaults() {
        final RuntimeSettings legacy = new RuntimeSettings(false, "INFO", 100, false, false, false, false, "en", false);
        assertTrue(legacy.writeConfigToProjectFile());
        assertFalse(legacy.useStandaloneFormat());

        final RuntimeSettings explicit =
                new RuntimeSettings(false, "INFO", 100, false, false, false, false, "en", false, false, true);
        assertFalse(explicit.writeConfigToProjectFile());
        assertTrue(explicit.useStandaloneFormat());
    }
}
