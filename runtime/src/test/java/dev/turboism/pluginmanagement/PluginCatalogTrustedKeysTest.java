package dev.turboism.pluginmanagement;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.turboism.pluginmanagement.PluginCatalogVerifier.PluginCatalogVerificationException;
import dev.turboism.pluginmanagement.PluginCatalogVerifier.TrustedKey;
import java.nio.charset.StandardCharsets;
import java.util.Map;
import org.junit.jupiter.api.Test;

class PluginCatalogTrustedKeysTest {

    private static final String SAMPLE_PEM =
            "-----BEGIN PUBLIC KEY-----\\nMCowBQYDK2VwAyEAInBe/5VBI64eUXrBC+3Wzw6NppxshBXP+ItSwNhLjfM=\\n-----END PUBLIC KEY-----\\n";

    @Test
    void loadsBundledVersionedTrustedKeysResource() {
        final Map<String, TrustedKey> keys = PluginCatalogVerifier.loadBundledTrustedKeys();
        assertEquals(2, keys.size());
        assertTrue(keys.containsKey(PluginCatalogVerifier.PRODUCTION_KEY_ID));
        assertTrue(keys.containsKey(PluginCatalogVerifier.PRODUCTION_KEY_ID_V2));
    }

    @Test
    void acceptsValidVersionedTrustedKeysDocument() {
        final String json = """
                {
                  "format": "turboism.plugin.catalog.trusted-keys",
                  "schemaVersion": 1,
                  "keys": {
                    "test-key-v1": {
                      "pem": "%s",
                      "purpose": "test"
                    }
                  }
                }
                """.formatted(SAMPLE_PEM);
        final Map<String, TrustedKey> keys =
                PluginCatalogVerifier.parseTrustedKeys(json.getBytes(StandardCharsets.UTF_8));
        assertEquals(1, keys.size());
        assertEquals("test", keys.get("test-key-v1").purpose());
    }

    @Test
    void rejectsMissingHeaderFields() {
        final String legacyJson = """
                {
                  "test-key-v1": {
                    "pem": "%s",
                    "purpose": "test"
                  }
                }
                """.formatted(SAMPLE_PEM);
        assertThrows(
                PluginCatalogVerificationException.class,
                () -> PluginCatalogVerifier.parseTrustedKeys(legacyJson.getBytes(StandardCharsets.UTF_8)));
    }

    @Test
    void rejectsWrongFormatAndWrongSchemaVersion() {
        final String badFormat = """
                {
                  "format": "turboism.wrong.format",
                  "schemaVersion": 1,
                  "keys": {
                    "test-key-v1": {
                      "pem": "%s",
                      "purpose": "test"
                    }
                  }
                }
                """.formatted(SAMPLE_PEM);
        assertThrows(
                IllegalArgumentException.class,
                () -> PluginCatalogVerifier.parseTrustedKeys(badFormat.getBytes(StandardCharsets.UTF_8)));

        final String badVersion = """
                {
                  "format": "turboism.plugin.catalog.trusted-keys",
                  "schemaVersion": 2,
                  "keys": {
                    "test-key-v1": {
                      "pem": "%s",
                      "purpose": "test"
                    }
                  }
                }
                """.formatted(SAMPLE_PEM);
        assertThrows(
                IllegalArgumentException.class,
                () -> PluginCatalogVerifier.parseTrustedKeys(badVersion.getBytes(StandardCharsets.UTF_8)));
    }
}
