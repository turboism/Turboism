package dev.turboism.mapping.verification;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** Offline unit tests for {@link HostTableJarVerifier}. */
final class HostTableJarVerifierTest {

    @TempDir
    Path tempDir;

    @Test
    void passesWhenAllCatalogClassesValuesAndSyntheticOwnersAreValid() throws Exception {
        final Map<String, Set<String>> jars = new LinkedHashMap<>();
        jars.put("5.0.00", Set.of("com/live2d/cubism/A", "com/live2d/cubism/OldOnly"));
        jars.put("5.3.05", Set.of("com/live2d/cubism/A", "com/live2d/cubism/NewOnly"));

        final Path catalog = writeFile("host-class-catalog.json", """
                {
                  "schema": "turboism.host-class-catalog/v1",
                  "symbols": {
                    "cubism.a": { "default": "com/live2d/cubism/A" },
                    "cubism.newOnly": {
                      "default": "com/live2d/cubism/NewOnly",
                      "overrides": { "5.0.00": null }
                    }
                  }
                }
                """);
        final Path hostSymbols = writeFile("host-symbols.json", """
                {
                  "schema": "turboism.host-table/v2",
                  "supportedVersions": ["5.0.00", "5.3.05"],
                  "default": ["com/live2d/cubism/A"],
                  "values": {
                    "default": {
                      "newClass": "com.live2d.cubism.NewOnly",
                      "descriptor": "(Lcom/live2d/cubism/A;)V",
                      "generatedOwner": "dev/turboism/synthetic/GeneratedCore",
                      "generatedOwner.synthetic": "true"
                    },
                    "overrides": {
                      "5.0.00": { "newClass": null }
                    }
                  }
                }
                """);
        final Path table = writeFile("sample-table.json", """
                {
                  "schema": "turboism.host-table/v2",
                  "supportedVersions": ["5.0.00", "5.3.05"],
                  "default": ["@cubism.a", "@cubism.newOnly"],
                  "overrides": {
                    "5.0.00": ["@cubism.a", "com/live2d/cubism/OldOnly"]
                  }
                }
                """);

        final var result = HostTableJarVerifier.verify(jars, catalog, hostSymbols, List.of(table));
        assertTrue(result.isSuccess(), result.formatFailureSummary());
        assertEquals(2, result.versionsChecked());
        assertEquals(2, result.tablesChecked());
        assertEquals(2, result.catalogSymbolsChecked());
    }

    @Test
    void reportsTableNameSymbolKeyClassNameAndMissingVersionsOnDrift() throws Exception {
        final Map<String, Set<String>> jars = new LinkedHashMap<>();
        jars.put("5.0.00", Set.of("com/live2d/cubism/A"));
        jars.put("5.3.05", Set.of("com/live2d/cubism/A"));

        final Path catalog = writeFile("host-class-catalog.json", """
                {
                  "schema": "turboism.host-class-catalog/v1",
                  "symbols": {
                    "cubism.missingCatalog": { "default": "com/live2d/cubism/NoSuchCatalogClass" },
                    "cubism.nullOn5000": {
                      "default": "com/live2d/cubism/A",
                      "overrides": { "5.0.00": null }
                    }
                  }
                }
                """);
        final Path hostSymbols = writeFile("host-symbols.json", """
                {
                  "schema": "turboism.host-table/v2",
                  "supportedVersions": ["5.0.00", "5.3.05"],
                  "default": ["com/live2d/cubism/A"],
                  "values": {
                    "default": {
                      "driftedValue": "com.live2d.cubism.NoSuchValueClass",
                      "driftedDescriptor": "(Lcom/live2d/cubism/NoSuchDescClass;)V",
                      "unmarkedGenerated": "dev/turboism/synthetic/MissingSynthetic"
                    }
                  }
                }
                """);
        final Path table = writeFile("drifted-table.json", """
                {
                  "schema": "turboism.host-table/v2",
                  "supportedVersions": ["5.0.00", "5.3.05"],
                  "default": ["com/live2d/cubism/NoSuchTargetClass", "@cubism.nullOn5000"]
                }
                """);

        final var result = HostTableJarVerifier.verify(jars, catalog, hostSymbols, List.of(table));
        assertFalse(result.isSuccess());
        final String summary = result.formatFailureSummary();
        assertTrue(summary.contains("host-class-catalog.json [cubism.missingCatalog]"), summary);
        assertTrue(summary.contains("com/live2d/cubism/NoSuchCatalogClass"), summary);
        assertTrue(summary.contains("host-symbols.json [values.driftedValue]"), summary);
        assertTrue(summary.contains("com/live2d/cubism/NoSuchValueClass"), summary);
        assertTrue(summary.contains("host-symbols.json [values.driftedDescriptor]"), summary);
        assertTrue(summary.contains("com/live2d/cubism/NoSuchDescClass"), summary);
        assertTrue(summary.contains("host-symbols.json [values.unmarkedGenerated]"), summary);
        assertTrue(summary.contains("drifted-table.json [classes] -> com/live2d/cubism/NoSuchTargetClass"), summary);
        assertTrue(
                summary.contains(
                        "drifted-table.json [@cubism.nullOn5000] -> <null catalog reference> missing in [5.0.00]"),
                summary);
        assertTrue(summary.contains("[5.0.00, 5.3.05]"), summary);
    }

    private Path writeFile(final String name, final String content) throws Exception {
        final Path path = tempDir.resolve(name);
        Files.writeString(path, content);
        return path;
    }
}
