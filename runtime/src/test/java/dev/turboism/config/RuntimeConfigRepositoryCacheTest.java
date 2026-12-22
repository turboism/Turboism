package dev.turboism.config;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.fasterxml.jackson.databind.node.ObjectNode;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.FileTime;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** Verifies stat-validated shared caching, detached copies, tolerance replay, and symlink safety. */
class RuntimeConfigRepositoryCacheTest {

    @TempDir
    Path temporary;

    @Test
    void sharedCacheReturnsDetachedCopiesAndDetectsExternalEditsAcrossInstances() throws Exception {
        final Path home = temporary.resolve("home");
        final List<String> diagnostics = new ArrayList<>();
        final RuntimeConfigRepository first = new RuntimeConfigRepository(home, diagnostics::add);
        final RuntimeConfigRepository second = new RuntimeConfigRepository(home, diagnostics::add);

        final ObjectNode initial = first.read();
        initial.put(RuntimeConfigKeys.LOG_LEVEL, "DEBUG");
        // Mutating the returned ObjectNode must not corrupt the shared cache.
        assertEquals("INFO", second.read().path(RuntimeConfigKeys.LOG_LEVEL).asText());
        assertEquals(Set.of(), second.disabledPlugins());

        first.setPluginEnabled("example.alpha", false);
        assertEquals(Set.of("example.alpha"), second.disabledPlugins());
        assertThrows(
                UnsupportedOperationException.class,
                () -> second.disabledPlugins().add("example.beta"));

        // External modification to config.json must invalidate the stat-validated cache.
        final Path configFile = home.resolve("config.json");
        final ObjectNode external = first.read();
        external.put(RuntimeConfigKeys.LOG_LEVEL, "WARN");
        external.putArray(RuntimeConfigKeys.DISABLED_PLUGINS).add("example.beta");
        Files.writeString(configFile, external.toPrettyString());
        Files.setLastModifiedTime(configFile, FileTime.from(Instant.now().plusSeconds(5)));

        assertEquals("WARN", second.read().path(RuntimeConfigKeys.LOG_LEVEL).asText());
        assertEquals(Set.of("example.beta"), first.disabledPlugins());
        assertTrue(diagnostics.isEmpty());
    }

    @Test
    void cacheHitsReplayToleranceDiagnosticsAndPreserveToleratedValuesAcrossUpdate() throws Exception {
        final Path home = Files.createDirectories(temporary.resolve("tolerated-home"));
        final ObjectNode raw = RuntimeConfigRepository.defaults();
        raw.put(RuntimeConfigKeys.LOCALE, "tlh-Klingon");
        final ObjectNode launcher = (ObjectNode) raw.path(RuntimeConfigKeys.LAUNCHER);
        launcher.put(RuntimeConfigKeys.GC, "future-gc");
        launcher.put(RuntimeConfigKeys.MEMORY_PROFILE, "future-profile");
        Files.writeString(home.resolve("config.json"), raw.toPrettyString());

        final List<String> firstDiagnostics = new ArrayList<>();
        final List<String> secondDiagnostics = new ArrayList<>();
        final RuntimeConfigRepository first = new RuntimeConfigRepository(home, firstDiagnostics::add);
        final RuntimeConfigRepository second = new RuntimeConfigRepository(home, secondDiagnostics::add);

        // Cache miss populates cache and reports diagnostics.
        final ObjectNode read1 = first.read();
        assertFalse(read1.has(RuntimeConfigKeys.LOCALE));
        assertFalse(read1.path(RuntimeConfigKeys.LAUNCHER).has(RuntimeConfigKeys.GC));
        assertFalse(read1.path(RuntimeConfigKeys.LAUNCHER).has(RuntimeConfigKeys.MEMORY_PROFILE));
        assertEquals(
                List.of("RUNTIME_CONFIG_BAD_LOCALE", "RUNTIME_CONFIG_BAD_GC", "RUNTIME_CONFIG_BAD_MEMORY_PROFILE"),
                firstDiagnostics);

        // Cache hit on a second repository instance must replay the same diagnostics.
        final ObjectNode read2 = second.read();
        assertFalse(read2.has(RuntimeConfigKeys.LOCALE));
        assertEquals(
                List.of("RUNTIME_CONFIG_BAD_LOCALE", "RUNTIME_CONFIG_BAD_GC", "RUNTIME_CONFIG_BAD_MEMORY_PROFILE"),
                secondDiagnostics);

        // An unrelated update must preserve tolerated values on disk and keep cache coherent.
        first.update(doc -> {
            doc.put(RuntimeConfigKeys.SAFE_MODE, true);
            return doc;
        });
        secondDiagnostics.clear();
        final ObjectNode afterUpdate = second.read();
        assertTrue(afterUpdate.path(RuntimeConfigKeys.SAFE_MODE).asBoolean());
        assertFalse(afterUpdate.has(RuntimeConfigKeys.LOCALE));
        assertEquals(
                List.of("RUNTIME_CONFIG_BAD_LOCALE", "RUNTIME_CONFIG_BAD_GC", "RUNTIME_CONFIG_BAD_MEMORY_PROFILE"),
                secondDiagnostics);
        final String persisted = Files.readString(home.resolve("config.json"));
        assertTrue(persisted.contains("tlh-Klingon"));
        assertTrue(persisted.contains("future-gc"));
        assertTrue(persisted.contains("future-profile"));
    }

    @Test
    void symlinkReplacementAfterCacheWarmupStillFailsClosed() throws Exception {
        final Path home = Files.createDirectories(temporary.resolve("symlink-home"));
        final Path outside = Files.writeString(
                temporary.resolve("outside.json"),
                RuntimeConfigRepository.defaults().toPrettyString());
        final List<String> diagnostics = new ArrayList<>();
        final RuntimeConfigRepository repository = new RuntimeConfigRepository(home, diagnostics::add);

        // Warm cache.
        assertEquals("INFO", repository.read().path(RuntimeConfigKeys.LOG_LEVEL).asText());

        // Replace config.json with a symlink.
        final Path configFile = home.resolve("config.json");
        Files.delete(configFile);
        Files.createSymbolicLink(configFile, outside);

        assertThrows(IllegalStateException.class, repository::read);
        assertThrows(IllegalStateException.class, repository::disabledPlugins);
    }
}
