package dev.turboism.test.config;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.turboism.sdk.config.ConfigCodecs;
import dev.turboism.sdk.config.ConfigKey;
import dev.turboism.sdk.config.ConfigReadResult;
import dev.turboism.sdk.config.ConfigSchema;
import dev.turboism.sdk.config.ConfigValueSource;
import dev.turboism.sdk.config.ConfigWriteResult;
import dev.turboism.sdk.config.PluginConfigException;
import dev.turboism.sdk.config.PluginPreferences;
import dev.turboism.sdk.cubism.ProjectContentKind;
import dev.turboism.sdk.cubism.ProjectContentSnapshot;
import dev.turboism.sdk.cubism.ProjectFileOperation;
import dev.turboism.sdk.cubism.ProjectFileOperationResult;
import dev.turboism.sdk.cubism.ProjectFileOperationType;
import dev.turboism.sdk.plugin.DisposableScope;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

class InMemoryConfigRegistryTest {
    private enum Option {
        GRID
    }

    @Test
    void deferredProjectEditsSurviveRejectedSavesAndFailedWrites() throws Exception {
        final String path = PluginPreferences.projectPath("project-a");
        final String id = "model";
        final var save = new ProjectFileOperation(
                ProjectContentKind.MODEL, ProjectFileOperationType.SAVE, Optional.of(id), id, Optional.empty());
        final var content = new ProjectContentSnapshot(id, id, ProjectContentKind.MODEL, Optional.empty(), List.of());
        final var success = ProjectFileOperationResult.succeeded(save, content);
        try (var scope = new DisposableScope()) {
            final var options = new PluginPreferences<>(
                    Option.class, registry, scope, path, PluginPreferences.WritePolicy.DEFERRED, message -> {});
            options.put(Option.GRID, id);
            assertFalse(options.flushAfterModelSave(id, ProjectFileOperationResult.rejected(save, content)));
            assertFalse(options.flushAfterModelSave("other", success));
            assertTrue(registry.scopedStrings.isEmpty());
            registry.setFailWriteStringKey(Option.GRID.name());
            assertFalse(options.flushAfterModelSave(id, success));
            registry.setFailWriteStringKey(null);
            assertTrue(options.flushAfterModelSave(id, success));
            assertEquals(Optional.of(id), registry.getString(path, Option.GRID.name()));
            assertTrue(registry.getString(PluginPreferences.projectPath("project-b"), Option.GRID.name())
                    .isEmpty());
        }
    }

    private InMemoryConfigRegistry registry;

    @BeforeEach
    void setUp() {
        registry = new InMemoryConfigRegistry();
    }

    @Test
    void readDefaultValueWhenUnset() throws Exception {
        final ConfigKey<String> key =
                new ConfigKey<>("test.config", "my-key", "default-val", ConfigCodecs.stringValue(128));
        final ConfigReadResult<String> read =
                registry.read(key).toCompletableFuture().get();
        assertEquals("default-val", read.value().value());
        assertEquals(ConfigValueSource.DEFAULT_MISSING, read.value().source());
    }

    @Test
    void writeAndReadTypedValue() throws Exception {
        final ConfigKey<Integer> key = new ConfigKey<>("test.config", "count", 0, ConfigCodecs.boundedInt(0, 100));
        final ConfigWriteResult write1 =
                registry.write(key, 42, 0).toCompletableFuture().get();
        assertTrue(write1.written());
        assertEquals(1, write1.revision());

        final ConfigReadResult<Integer> read =
                registry.read(key).toCompletableFuture().get();
        assertEquals(42, read.value().value());
        assertEquals(ConfigValueSource.STORED, read.value().source());
        assertEquals(1, read.value().revision());

        // Optimistic concurrency failure on stale revision
        final ConfigWriteResult staleWrite =
                registry.write(key, 99, 0).toCompletableFuture().get();
        assertFalse(staleWrite.written());
    }

    @Test
    void registerSchema() throws Exception {
        final ConfigKey<String> key = new ConfigKey<>("test.config", "theme", "light", ConfigCodecs.stringValue(128));
        final ConfigSchema schema = new ConfigSchema("test.config", "settings.json", 1, List.of(key));
        registry.registerSchema(schema, List.of()).toCompletableFuture().get();
        assertEquals(schema, registry.lastSchema());
    }

    @Test
    void scopedStringReadAndWrite() throws Exception {
        registry.writeString("settings.json", "theme", "dark");
        assertEquals("dark", registry.readString("settings.json", "theme").orElseThrow());

        registry.setFailWriteStringKey("theme");
        assertThrows(PluginConfigException.class, () -> registry.writeString("settings.json", "theme", "blue"));
    }
}
