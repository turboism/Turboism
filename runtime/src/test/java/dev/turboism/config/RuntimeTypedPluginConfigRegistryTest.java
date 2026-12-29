package dev.turboism.config;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.turboism.core.runtime.DefaultWorkBudgetPolicy;
import dev.turboism.core.runtime.RuntimeScheduler;
import dev.turboism.core.runtime.work.PluginWorkExecutorRegistry;
import dev.turboism.failure.RuntimeFailureCollector;
import dev.turboism.persistence.config.StoredDocument;
import dev.turboism.sdk.config.ConfigCodecs;
import dev.turboism.sdk.config.ConfigDocument;
import dev.turboism.sdk.config.ConfigErrorCode;
import dev.turboism.sdk.config.ConfigKey;
import dev.turboism.sdk.config.ConfigMigration;
import dev.turboism.sdk.config.ConfigReadResult;
import dev.turboism.sdk.config.ConfigRegistrationError;
import dev.turboism.sdk.config.ConfigRegistrationException;
import dev.turboism.sdk.config.ConfigSchema;
import dev.turboism.sdk.config.ConfigSchemaEditor;
import dev.turboism.sdk.config.ConfigSchemaValidationError;
import dev.turboism.sdk.config.ConfigSchemaValidationException;
import dev.turboism.sdk.config.ConfigValueSource;
import dev.turboism.sdk.config.PluginConfigException;
import dev.turboism.sdk.config.PluginConfigRegistry;
import dev.turboism.sdk.permission.PermissionIds;
import dev.turboism.sdk.plugin.DisposableScope;
import dev.turboism.sdk.plugin.Registration;
import dev.turboism.sdk.ui.settings.SettingsControl;
import dev.turboism.task.RuntimePluginTaskScheduler;
import dev.turboism.ui.settings.SettingsContributionStore;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Clock;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class RuntimeTypedPluginConfigRegistryTest {

    private enum Mode {
        SAFE,
        FAST
    }

    @TempDir
    Path temporary;

    private DisposableScope scope;
    private RuntimeScheduler runtimeScheduler;

    @AfterEach
    void cleanup() throws Exception {
        if (scope != null) {
            scope.close();
        }
        if (runtimeScheduler != null && !runtimeScheduler.isClosed()) {
            runtimeScheduler.shutdown();
        }
    }

    @Test
    void constructionPreservesIoExceptionCauseWhenTypedConfigRootIsInvalid() throws Exception {
        final Path root = temporary.resolve("typed-config");
        Files.writeString(root, "occupied-by-file");

        final IllegalStateException failure =
                assertThrows(IllegalStateException.class, () -> registry(allPermissions()));
        assertTrue(failure.getCause() instanceof java.io.IOException);
    }

    @Test
    void constructionLeavesTypedConfigRootAbsentUntilSchemaRegistrationWrites() throws Exception {
        final RuntimeTypedPluginConfigRegistry registry = registry(allPermissions());
        final Path root = temporary.resolve("typed-config");

        assertFalse(Files.exists(root));

        registry.registerSchema(
                        new ConfigSchema(
                                "main",
                                "settings/main.cfg",
                                1,
                                List.of(new ConfigKey<>("main", "enabled", true, ConfigCodecs.booleanValue()))),
                        List.of())
                .toCompletableFuture()
                .get(2, TimeUnit.SECONDS);

        assertTrue(Files.isRegularFile(root.resolve("settings/main.cfg")));
    }

    @Test
    void registersMaterializesDefaultsPersistsCasWritesAndSurvivesRestart() throws Exception {
        final ConfigKey<Boolean> enabled = new ConfigKey<>("main", "enabled", true, ConfigCodecs.booleanValue());
        final ConfigSchema schema = new ConfigSchema("main", "settings/main.cfg", 1, List.of(enabled));
        RuntimeTypedPluginConfigRegistry registry = registry(allPermissions());
        registry.registerSchema(schema, List.of()).toCompletableFuture().get(2, TimeUnit.SECONDS);

        ConfigReadResult<Boolean> materialized =
                registry.read(enabled).toCompletableFuture().get(2, TimeUnit.SECONDS);
        assertTrue(materialized.value().value());
        assertEquals(ConfigValueSource.STORED, materialized.value().source());
        assertEquals(0, materialized.value().revision());
        assertTrue(Files.isRegularFile(temporary.resolve("typed-config/settings/main.cfg")));

        var written = registry.write(enabled, false, 0).toCompletableFuture().get(2, TimeUnit.SECONDS);
        assertTrue(written.written());
        assertEquals(1, written.revision());

        var conflict = registry.write(enabled, true, 0).toCompletableFuture().get(2, TimeUnit.SECONDS);
        assertFalse(conflict.written());
        assertEquals(
                ConfigErrorCode.REVISION_CONFLICT,
                conflict.error().orElseThrow().code());
        assertEquals(1, conflict.revision());

        ConfigReadResult<Boolean> stored =
                registry.read(enabled).toCompletableFuture().get(2, TimeUnit.SECONDS);
        assertFalse(stored.value().value());
        assertEquals(ConfigValueSource.STORED, stored.value().source());
        assertEquals(1, stored.value().revision());

        scope.close();
        runtimeScheduler.shutdown();
        scope = null;
        runtimeScheduler = null;

        registry = registry(allPermissions());
        registry.registerSchema(schema, List.of()).toCompletableFuture().get(2, TimeUnit.SECONDS);
        stored = registry.read(enabled).toCompletableFuture().get(2, TimeUnit.SECONDS);
        assertFalse(stored.value().value());
        assertEquals(1, stored.value().revision());
    }

    @Test
    void validatesSchemaSynchronouslyBeforePermissionOrPublication() {
        final RuntimeTypedPluginConfigRegistry registry = registry(Set.of());
        final ConfigKey<Boolean> first = new ConfigKey<>("main", "enabled", true, ConfigCodecs.booleanValue());
        final ConfigKey<Boolean> duplicate = new ConfigKey<>("main", "enabled", false, ConfigCodecs.booleanValue());

        final ConfigSchemaValidationException duplicateFailure = assertThrows(
                ConfigSchemaValidationException.class,
                () -> registry.registerSchema(
                        new ConfigSchema("main", "main.cfg", 1, List.of(first, duplicate)), List.of()));
        assertEquals(ConfigSchemaValidationError.DUPLICATE_KEY, duplicateFailure.error());

        final ConfigSchemaValidationException pathFailure = assertThrows(
                ConfigSchemaValidationException.class,
                () -> registry.registerSchema(new ConfigSchema("main", "../escape.cfg", 1, List.of(first)), List.of()));
        assertEquals(ConfigSchemaValidationError.INVALID_PATH, pathFailure.error());

        final ConfigSchemaValidationException gapFailure = assertThrows(
                ConfigSchemaValidationException.class,
                () -> registry.registerSchema(new ConfigSchema("main", "main.cfg", 2, List.of(first)), List.of()));
        assertEquals(ConfigSchemaValidationError.MIGRATION_GAP, gapFailure.error());
    }

    @Test
    void registrationPermissionFailureUsesExactOperationalException() throws Exception {
        final RuntimeTypedPluginConfigRegistry registry = registry(Set.of());
        final ConfigSchema schema = new ConfigSchema(
                "main", "main.cfg", 1, List.of(new ConfigKey<>("main", "enabled", true, ConfigCodecs.booleanValue())));

        final ExecutionException failure = assertThrows(
                ExecutionException.class,
                () -> registry.registerSchema(schema, List.of())
                        .toCompletableFuture()
                        .get(2, TimeUnit.SECONDS));
        final ConfigRegistrationException cause = (ConfigRegistrationException) failure.getCause();
        assertEquals(ConfigRegistrationError.PERMISSION_DENIED, cause.error());
        assertEquals("typed config schema registration failed: PERMISSION_DENIED", cause.getMessage());
    }

    @Test
    void typedConfigFailuresUseExactPublicCodesWithoutExposingValuesOrPaths() throws Exception {
        final RuntimeFailureCollector failures = new RuntimeFailureCollector();
        final RuntimeTypedPluginConfigRegistry registry = registry(Set.of(), failures);
        final ConfigKey<Boolean> enabled =
                new ConfigKey<>("private-config", "enabled", true, ConfigCodecs.booleanValue());

        final ExecutionException failure = assertThrows(
                ExecutionException.class,
                () -> registry.registerSchema(
                                new ConfigSchema("private-config", "private/settings.cfg", 1, List.of(enabled)),
                                List.of())
                        .toCompletableFuture()
                        .get(2, TimeUnit.SECONDS));

        assertEquals(
                ConfigRegistrationError.PERMISSION_DENIED, ((ConfigRegistrationException) failure.getCause()).error());
        final var collected = failures.snapshot().configFailures();
        assertEquals(1, collected.size());
        assertEquals("PERMISSION_DENIED", collected.get(0).code());
        assertEquals("config.registerSchema", collected.get(0).operationId());
        assertEquals(
                PermissionIds.TURBOISM_CONFIG_PLUGIN_WRITE, collected.get(0).permissionId());
        assertEquals(null, collected.get(0).relativePath());
        assertFalse(collected.get(0).message().contains("Users"));
    }

    @Test
    void migrationFutureVersionAndMalformedPersistenceFailClosed() throws Exception {
        final ConfigKey<Boolean> enabled = new ConfigKey<>("migrated", "enabled", false, ConfigCodecs.booleanValue());
        final TypedConfigDocumentStore store = new TypedConfigDocumentStore(temporary.resolve("typed-config"));
        store.writeAtomic("migrated.cfg", new StoredDocument(1, 7, Map.of("enabled", "true")));
        final RuntimeTypedPluginConfigRegistry registry = registry(allPermissions());
        final ConfigMigration migration = new ConfigMigration() {
            @Override
            public int fromVersion() {
                return 1;
            }

            @Override
            public int toVersion() {
                return 2;
            }

            @Override
            public ConfigDocument migrate(ConfigDocument input) {
                return new ConfigDocument(2, input.encodedValues());
            }
        };
        registry.registerSchema(new ConfigSchema("migrated", "migrated.cfg", 2, List.of(enabled)), List.of(migration))
                .toCompletableFuture()
                .get(2, TimeUnit.SECONDS);

        final ConfigReadResult<Boolean> migrated =
                registry.read(enabled).toCompletableFuture().get(2, TimeUnit.SECONDS);
        assertTrue(migrated.value().value());
        assertEquals(ConfigValueSource.STORED, migrated.value().source());
        assertEquals(8, migrated.value().revision());

        store.writeAtomic("migrated.cfg", new StoredDocument(3, 8, Map.of("enabled", "false")));
        final ConfigReadResult<Boolean> future =
                registry.read(enabled).toCompletableFuture().get(2, TimeUnit.SECONDS);
        assertEquals(ConfigValueSource.DEFAULT_FUTURE_VERSION, future.value().source());
        assertEquals(
                ConfigErrorCode.FUTURE_SCHEMA_VERSION,
                future.error().orElseThrow().code());

        final ConfigKey<Boolean> broken = new ConfigKey<>("broken", "enabled", true, ConfigCodecs.booleanValue());
        store.writeAtomic("broken.cfg", new StoredDocument(1, 2, Map.of("enabled", "true")));
        registry.registerSchema(
                        new ConfigSchema("broken", "broken.cfg", 2, List.of(broken)), List.of(new ConfigMigration() {
                            @Override
                            public int fromVersion() {
                                return 1;
                            }

                            @Override
                            public int toVersion() {
                                return 2;
                            }

                            @Override
                            public ConfigDocument migrate(ConfigDocument input)
                                    throws dev.turboism.sdk.config.ConfigMigrationException {
                                throw new dev.turboism.sdk.config.ConfigMigrationException("private migration detail");
                            }
                        }))
                .toCompletableFuture()
                .get(2, TimeUnit.SECONDS);
        final ConfigReadResult<Boolean> failedMigration =
                registry.read(broken).toCompletableFuture().get(2, TimeUnit.SECONDS);
        assertEquals(
                ConfigValueSource.DEFAULT_MIGRATION_FAILED,
                failedMigration.value().source());
        assertEquals(
                ConfigErrorCode.MIGRATION_FAILED,
                failedMigration.error().orElseThrow().code());

        final ConfigKey<Boolean> malformed = new ConfigKey<>("malformed", "enabled", true, ConfigCodecs.booleanValue());
        registry.registerSchema(new ConfigSchema("malformed", "malformed.cfg", 1, List.of(malformed)), List.of())
                .toCompletableFuture()
                .get(2, TimeUnit.SECONDS);
        Files.write(temporary.resolve("typed-config/malformed.cfg"), new byte[] {(byte) 0xC3, 0x28});
        final ConfigReadResult<Boolean> malformedResult =
                registry.read(malformed).toCompletableFuture().get(2, TimeUnit.SECONDS);
        assertEquals(
                ConfigValueSource.DEFAULT_UNAVAILABLE, malformedResult.value().source());
        assertEquals(
                ConfigErrorCode.PERSISTENCE_FAILED,
                malformedResult.error().orElseThrow().code());
    }

    /**
     * Baseline hazard: the read-time migration replaced the stored document in place, so a crash or
     * a failed migration had no image of what the user actually had. The pre-migration bytes must be
     * retained as a recovery point before the destructive write.
     */
    @Test
    void readTimeMigrationRetainsThePreMigrationBytesBeforeReplacingThem() throws Exception {
        final Path configRoot = temporary.resolve("typed-config");
        final TypedConfigDocumentStore store = new TypedConfigDocumentStore(configRoot);
        store.writeAtomic("recovered.cfg", new StoredDocument(1, 7, Map.of("enabled", "true")));
        final byte[] original = Files.readAllBytes(configRoot.resolve("recovered.cfg"));
        final ConfigKey<Boolean> enabled = new ConfigKey<>("recovered", "enabled", false, ConfigCodecs.booleanValue());
        final RuntimeTypedPluginConfigRegistry registry = registry(allPermissions());
        registry.registerSchema(
                        new ConfigSchema("recovered", "recovered.cfg", 2, List.of(enabled)), List.of(versionOneToTwo()))
                .toCompletableFuture()
                .get(2, TimeUnit.SECONDS);

        final ConfigReadResult<Boolean> migrated =
                registry.read(enabled).toCompletableFuture().get(2, TimeUnit.SECONDS);

        assertTrue(migrated.value().value());
        assertEquals(ConfigValueSource.STORED, migrated.value().source());
        assertEquals(8, migrated.value().revision());
        assertEquals(2, store.read("recovered.cfg").orElseThrow().schemaVersion(), "the migration must still land");
        final List<Path> points = store.recoveryPoints("recovered.cfg");
        assertEquals(1, points.size(), "one destructive migration must retain exactly one pre-migration image");
        assertTrue(
                points.get(0).getFileName().toString().startsWith("1-r7-"),
                "the recovery point must name the schema version and revision it holds: " + points.get(0));
        assertArrayEquals(original, Files.readAllBytes(points.get(0)));
    }

    /** A write that stores a migrated document is destructive too, so it captures the image first. */
    @Test
    void writeThroughAnOlderSchemaRetainsThePreMigrationBytesBeforeReplacingThem() throws Exception {
        final Path configRoot = temporary.resolve("typed-config");
        final TypedConfigDocumentStore store = new TypedConfigDocumentStore(configRoot);
        store.writeAtomic("upgraded.cfg", new StoredDocument(1, 7, Map.of("enabled", "true")));
        final byte[] original = Files.readAllBytes(configRoot.resolve("upgraded.cfg"));
        final ConfigKey<Boolean> enabled = new ConfigKey<>("upgraded", "enabled", true, ConfigCodecs.booleanValue());
        final RuntimeTypedPluginConfigRegistry registry = registry(allPermissions());
        registry.registerSchema(
                        new ConfigSchema("upgraded", "upgraded.cfg", 2, List.of(enabled)), List.of(versionOneToTwo()))
                .toCompletableFuture()
                .get(2, TimeUnit.SECONDS);

        final var written =
                registry.write(enabled, false, 7).toCompletableFuture().get(2, TimeUnit.SECONDS);

        assertTrue(written.written());
        assertEquals(8, written.revision());
        assertEquals(2, store.read("upgraded.cfg").orElseThrow().schemaVersion());
        final List<Path> points = store.recoveryPoints("upgraded.cfg");
        assertEquals(1, points.size(), "one destructive write must retain exactly one pre-migration image");
        assertArrayEquals(original, Files.readAllBytes(points.get(0)));
    }

    /**
     * Fail-closed recovery: when the recovery area cannot accept the captured image, the migration
     * must not run. The document keeps its original bytes instead of becoming an unrecoverable v2.
     */
    @Test
    void unusableRecoveryAreaFailsTheMigrationWithoutRewritingTheDocument() throws Exception {
        final Path configRoot = temporary.resolve("typed-config");
        final TypedConfigDocumentStore store = new TypedConfigDocumentStore(configRoot);
        store.writeAtomic("blocked.cfg", new StoredDocument(1, 7, Map.of("enabled", "true")));
        final byte[] original = Files.readAllBytes(configRoot.resolve("blocked.cfg"));
        // Portable IO fault: the recovery root exists but can never become a directory.
        Files.write(configRoot.resolve(".recovery-points"), new byte[] {0x00});
        final ConfigKey<Boolean> enabled = new ConfigKey<>("blocked", "enabled", false, ConfigCodecs.booleanValue());
        final RuntimeTypedPluginConfigRegistry registry = registry(allPermissions());
        registry.registerSchema(
                        new ConfigSchema("blocked", "blocked.cfg", 2, List.of(enabled)), List.of(versionOneToTwo()))
                .toCompletableFuture()
                .get(2, TimeUnit.SECONDS);

        final ConfigReadResult<Boolean> failed =
                registry.read(enabled).toCompletableFuture().get(2, TimeUnit.SECONDS);

        assertEquals(ConfigValueSource.DEFAULT_UNAVAILABLE, failed.value().source());
        assertEquals(
                ConfigErrorCode.PERSISTENCE_FAILED, failed.error().orElseThrow().code());
        assertArrayEquals(
                original,
                Files.readAllBytes(configRoot.resolve("blocked.cfg")),
                "a migration without a recovery point must not touch the document");
        assertEquals(1, store.read("blocked.cfg").orElseThrow().schemaVersion());
    }

    private static ConfigMigration versionOneToTwo() {
        return new ConfigMigration() {
            @Override
            public int fromVersion() {
                return 1;
            }

            @Override
            public int toVersion() {
                return 2;
            }

            @Override
            public ConfigDocument migrate(final ConfigDocument input) {
                return new ConfigDocument(2, input.encodedValues());
            }
        };
    }

    @Test
    void closedRegistryReturnsStructuredRuntimeUnavailable() throws Exception {
        final ConfigKey<Boolean> enabled = new ConfigKey<>("closed", "enabled", true, ConfigCodecs.booleanValue());
        final RuntimeTypedPluginConfigRegistry registry = registry(allPermissions());
        registry.registerSchema(new ConfigSchema("closed", "closed.cfg", 1, List.of(enabled)), List.of())
                .toCompletableFuture()
                .get(2, TimeUnit.SECONDS);
        registry.close();

        final ConfigReadResult<Boolean> read =
                registry.read(enabled).toCompletableFuture().get(2, TimeUnit.SECONDS);
        assertEquals(ConfigValueSource.DEFAULT_UNAVAILABLE, read.value().source());
        assertEquals(
                ConfigErrorCode.RUNTIME_UNAVAILABLE, read.error().orElseThrow().code());
        final var write =
                registry.write(enabled, false, 0).toCompletableFuture().get(2, TimeUnit.SECONDS);
        assertEquals(
                ConfigErrorCode.RUNTIME_UNAVAILABLE, write.error().orElseThrow().code());
    }

    @Test
    void invalidWriteIsStructuredAndLateContinuationUsesPluginExecutor() throws Exception {
        final ConfigKey<Integer> count = new ConfigKey<>("main", "count", 2, ConfigCodecs.boundedInt(0, 4));
        final RuntimeTypedPluginConfigRegistry registry = registry(allPermissions());
        registry.registerSchema(new ConfigSchema("main", "main.cfg", 1, List.of(count)), List.of())
                .toCompletableFuture()
                .get(2, TimeUnit.SECONDS);

        final var invalid = registry.write(count, 9, 0).toCompletableFuture().get(2, TimeUnit.SECONDS);
        assertFalse(invalid.written());
        assertEquals(
                ConfigErrorCode.INVALID_VALUE, invalid.error().orElseThrow().code());

        final var stage = registry.read(count);
        stage.toCompletableFuture().get(2, TimeUnit.SECONDS);
        final AtomicReference<String> thread = new AtomicReference<>();
        final CountDownLatch ran = new CountDownLatch(1);
        stage.thenRun(() -> {
            thread.set(Thread.currentThread().getName());
            ran.countDown();
        });
        assertTrue(ran.await(1, TimeUnit.SECONDS));
        assertTrue(thread.get().contains("plugin.typed-config-test"));
    }

    @Test
    void registrationMaterializesEveryDeclaredDefaultBeforeCompletion() throws Exception {
        final ConfigKey<Boolean> enabled = new ConfigKey<>("widget", "enabled", true, ConfigCodecs.booleanValue());
        final ConfigKey<Integer> count = new ConfigKey<>("widget", "count", 2, ConfigCodecs.boundedInt(0, 4));
        final ConfigKey<List<String>> tags =
                new ConfigKey<>("widget", "tags", List.of("a"), ConfigCodecs.boundedStringList(8, 16));
        final RuntimeTypedPluginConfigRegistry registry = registry(allPermissions());

        registry.registerSchema(
                        new ConfigSchema("widget", "widget/settings.cfg", 1, List.of(enabled, count, tags)), List.of())
                .toCompletableFuture()
                .get(2, TimeUnit.SECONDS);

        final Path document = temporary.resolve("typed-config/widget/settings.cfg");
        assertTrue(Files.isRegularFile(document));
        final StoredDocument stored = new TypedConfigDocumentStore(temporary.resolve("typed-config"))
                .read("widget/settings.cfg")
                .orElseThrow();
        assertEquals(1, stored.schemaVersion());
        assertEquals(0, stored.revision());
        assertEquals(Map.of("enabled", "true", "count", "2", "tags", "[\"a\"]"), stored.encodedValues());

        final ConfigReadResult<Boolean> read =
                registry.read(enabled).toCompletableFuture().get(2, TimeUnit.SECONDS);
        assertTrue(read.value().value());
        assertEquals(ConfigValueSource.STORED, read.value().source());
        assertEquals(0, read.value().revision());
        assertTrue(read.error().isEmpty());

        final var written =
                registry.write(enabled, false, 0).toCompletableFuture().get(2, TimeUnit.SECONDS);
        assertTrue(written.written());
        assertEquals(1, written.revision());

        final var conflict =
                registry.write(enabled, false, 0).toCompletableFuture().get(2, TimeUnit.SECONDS);
        assertFalse(conflict.written());
        assertEquals(
                ConfigErrorCode.REVISION_CONFLICT,
                conflict.error().orElseThrow().code());
        assertEquals(1, conflict.revision());
    }

    @Test
    void registrationLeavesExistingValidDocumentByteStable() throws Exception {
        final Path root = temporary.resolve("typed-config");
        final TypedConfigDocumentStore store = new TypedConfigDocumentStore(root);
        store.writeAtomic("existing.cfg", new StoredDocument(1, 7, Map.of("enabled", "false")));
        final byte[] before = Files.readAllBytes(root.resolve("existing.cfg"));
        final ConfigKey<Boolean> enabled = new ConfigKey<>("existing", "enabled", true, ConfigCodecs.booleanValue());
        final RuntimeTypedPluginConfigRegistry registry = registry(allPermissions());

        registry.registerSchema(new ConfigSchema("existing", "existing.cfg", 1, List.of(enabled)), List.of())
                .toCompletableFuture()
                .get(2, TimeUnit.SECONDS);

        assertArrayEquals(before, Files.readAllBytes(root.resolve("existing.cfg")));
        final ConfigReadResult<Boolean> read =
                registry.read(enabled).toCompletableFuture().get(2, TimeUnit.SECONDS);
        assertFalse(read.value().value());
        assertEquals(ConfigValueSource.STORED, read.value().source());
        assertEquals(7, read.value().revision());
    }

    @Test
    void materializationFailureFailsClosedAndPublishesNothing() throws Exception {
        final RuntimeFailureCollector failures = new RuntimeFailureCollector();
        final RuntimeTypedPluginConfigRegistry registry = registry(allPermissions(), failures);
        Files.createDirectories(temporary.resolve("typed-config/blocked.cfg"));
        final ConfigKey<Boolean> enabled = new ConfigKey<>("blocked", "enabled", true, ConfigCodecs.booleanValue());

        final ExecutionException failure = assertThrows(
                ExecutionException.class,
                () -> registry.registerSchema(
                                new ConfigSchema("blocked", "blocked.cfg", 1, List.of(enabled)), List.of())
                        .toCompletableFuture()
                        .get(2, TimeUnit.SECONDS));
        assertEquals(
                ConfigRegistrationError.REGISTRATION_FAILED,
                ((ConfigRegistrationException) failure.getCause()).error());
        final var collected = failures.snapshot().configFailures();
        assertEquals(1, collected.size());
        assertEquals("REGISTRATION_FAILED", collected.get(0).code());
        assertEquals("config.registerSchema", collected.get(0).operationId());
        assertEquals(null, collected.get(0).permissionId());
        assertFalse(collected.get(0).message().contains("blocked.cfg"));

        final ConfigReadResult<Boolean> unregistered =
                registry.read(enabled).toCompletableFuture().get(2, TimeUnit.SECONDS);
        assertEquals(
                ConfigErrorCode.SCHEMA_NOT_REGISTERED,
                unregistered.error().orElseThrow().code());

        Files.delete(temporary.resolve("typed-config/blocked.cfg"));
        registry.registerSchema(new ConfigSchema("blocked", "blocked.cfg", 1, List.of(enabled)), List.of())
                .toCompletableFuture()
                .get(2, TimeUnit.SECONDS);
        final ConfigReadResult<Boolean> stored =
                registry.read(enabled).toCompletableFuture().get(2, TimeUnit.SECONDS);
        assertEquals(ConfigValueSource.STORED, stored.value().source());
        assertEquals(0, stored.value().revision());
    }

    @Test
    void editableSchemasCoalesceIntoOnePluginNamedTabAndShareRevision() throws Exception {
        final SettingsContributionStore settingsStore = new SettingsContributionStore();
        final RuntimeTypedPluginConfigRegistry registry =
                registry(allPermissions(), new RuntimeFailureCollector(), settingsStore, "Typed Config Test");
        final ConfigKey<Boolean> enabled = new ConfigKey<>("general", "enabled", true, ConfigCodecs.booleanValue());
        final ConfigKey<Integer> count = new ConfigKey<>("general", "count", 2, ConfigCodecs.boundedInt(1, 5));
        final ConfigKey<Mode> mode = new ConfigKey<>("advanced", "mode", Mode.SAFE, ConfigCodecs.enumValue(Mode.class));

        registry.registerUserEditableSchema(
                        new ConfigSchema("general", "general.cfg", 1, List.of(enabled, count)),
                        List.of(),
                        new ConfigSchemaEditor(List.of(
                                new ConfigSchemaEditor.Text("count", "Count", 6, java.util.OptionalInt.of(20)),
                                new ConfigSchemaEditor.Toggle("enabled", "Enabled", java.util.OptionalInt.of(10)))))
                .toCompletableFuture()
                .get(2, TimeUnit.SECONDS);
        registry.registerUserEditableSchema(
                        new ConfigSchema("advanced", "advanced.cfg", 1, List.of(mode)),
                        List.of(),
                        new ConfigSchemaEditor(List.of(new ConfigSchemaEditor.Choice(
                                "mode",
                                "Mode",
                                List.of(
                                        new ConfigSchemaEditor.Option("SAFE", "Safe"),
                                        new ConfigSchemaEditor.Option("FAST", "Fast")),
                                java.util.OptionalInt.empty()))))
                .toCompletableFuture()
                .get(2, TimeUnit.SECONDS);

        final var snapshot = settingsStore.snapshot();
        assertEquals(1, snapshot.size());
        assertEquals("Typed Config Test", snapshot.get(0).title());
        assertEquals(
                ConfigSchemaSettingsPublisher.tabId("dev.turboism.plugin.typed-config-test"),
                snapshot.get(0).id());
        assertEquals(
                List.of("Enabled", "Count", "Mode"),
                snapshot.get(0).contributions().stream()
                        .map(entry -> entry.contribution().control().label())
                        .toList());

        final SettingsControl.Toggle toggle = (SettingsControl.Toggle)
                snapshot.get(0).contributions().get(0).contribution().control();
        final SettingsControl.Text text = (SettingsControl.Text)
                snapshot.get(0).contributions().get(1).contribution().control();
        final SettingsControl.Choice choice = (SettingsControl.Choice)
                snapshot.get(0).contributions().get(2).contribution().control();
        assertTrue(toggle.binding().read());
        assertEquals("2", text.binding().read());
        assertEquals("SAFE", choice.binding().read());
        assertTrue(registry.write(count, 3, 0)
                .toCompletableFuture()
                .get(2, TimeUnit.SECONDS)
                .written());
        toggle.binding().write(false);
        text.binding().write("2");
        assertEquals(
                3,
                registry.read(count)
                        .toCompletableFuture()
                        .get(2, TimeUnit.SECONDS)
                        .value()
                        .value());
        text.binding().write("4");
        choice.binding().write("FAST");

        assertFalse(registry.read(enabled)
                .toCompletableFuture()
                .get(2, TimeUnit.SECONDS)
                .value()
                .value());
        final ConfigReadResult<Integer> storedCount =
                registry.read(count).toCompletableFuture().get(2, TimeUnit.SECONDS);
        assertEquals(4, storedCount.value().value());
        assertEquals(3, storedCount.value().revision());
        assertEquals(
                Mode.FAST,
                registry.read(mode)
                        .toCompletableFuture()
                        .get(2, TimeUnit.SECONDS)
                        .value()
                        .value());
        assertThrows(IllegalArgumentException.class, () -> text.binding().write("6"));

        scope.close();
        scope = null;
        assertTrue(settingsStore.snapshot().isEmpty());
    }

    @Test
    void incompatibleEditorMetadataFailsBeforeSchemaOrSettingsPublication() throws Exception {
        final SettingsContributionStore settingsStore = new SettingsContributionStore();
        final RuntimeTypedPluginConfigRegistry registry =
                registry(allPermissions(), new RuntimeFailureCollector(), settingsStore, "Typed Config Test");
        final ConfigKey<Boolean> enabled = new ConfigKey<>("main", "enabled", true, ConfigCodecs.booleanValue());
        final ConfigSchema schema = new ConfigSchema("main", "main.cfg", 1, List.of(enabled));

        final IllegalArgumentException failure = assertThrows(
                IllegalArgumentException.class,
                () -> registry.registerUserEditableSchema(
                        schema,
                        List.of(),
                        new ConfigSchemaEditor(List.of(new ConfigSchemaEditor.Text(
                                "enabled", "Enabled", 12, java.util.OptionalInt.empty())))));
        assertTrue(failure.getMessage().contains("text requires a string or bounded-int codec"));
        assertTrue(settingsStore.snapshot().isEmpty());

        final ConfigKey<String> mode = new ConfigKey<>("choice", "mode", "safe", ConfigCodecs.stringValue(16));
        final IllegalArgumentException missingDefault = assertThrows(
                IllegalArgumentException.class,
                () -> registry.registerUserEditableSchema(
                        new ConfigSchema("choice", "choice.cfg", 1, List.of(mode)),
                        List.of(),
                        new ConfigSchemaEditor(List.of(new ConfigSchemaEditor.Choice(
                                "mode",
                                "Mode",
                                List.of(new ConfigSchemaEditor.Option("fast", "Fast")),
                                java.util.OptionalInt.empty())))));
        assertTrue(missingDefault.getMessage().contains("must include the key default value"));
        assertTrue(settingsStore.snapshot().isEmpty());

        registry.registerSchema(schema, List.of()).toCompletableFuture().get(2, TimeUnit.SECONDS);
        assertTrue(registry.read(enabled)
                .toCompletableFuture()
                .get(2, TimeUnit.SECONDS)
                .value()
                .value());
    }

    @Test
    void choiceBindingFallsBackToDeclaredDefaultWithoutOverwritingLegacyValue() throws Exception {
        final TypedConfigDocumentStore documents = new TypedConfigDocumentStore(temporary.resolve("typed-config"));
        documents.writeAtomic("choice.cfg", new StoredDocument(1, 7, Map.of("mode", "legacy")));
        final SettingsContributionStore settingsStore = new SettingsContributionStore();
        final RuntimeTypedPluginConfigRegistry registry =
                registry(allPermissions(), new RuntimeFailureCollector(), settingsStore, "Typed Config Test");
        final ConfigKey<String> mode = new ConfigKey<>("choice", "mode", "safe", ConfigCodecs.stringValue(16));
        registry.registerUserEditableSchema(
                        new ConfigSchema("choice", "choice.cfg", 1, List.of(mode)),
                        List.of(),
                        new ConfigSchemaEditor(List.of(new ConfigSchemaEditor.Choice(
                                "mode",
                                "Mode",
                                List.of(
                                        new ConfigSchemaEditor.Option("safe", "Safe"),
                                        new ConfigSchemaEditor.Option("fast", "Fast")),
                                java.util.OptionalInt.empty()))))
                .toCompletableFuture()
                .get(2, TimeUnit.SECONDS);

        final SettingsControl.Choice choice = (SettingsControl.Choice) settingsStore
                .snapshot()
                .get(0)
                .contributions()
                .get(0)
                .contribution()
                .control();
        assertEquals("safe", choice.binding().read());
        choice.binding().write("safe");

        final ConfigReadResult<String> stored =
                registry.read(mode).toCompletableFuture().get(2, TimeUnit.SECONDS);
        assertEquals("legacy", stored.value().value());
        assertEquals(7, stored.value().revision());
    }

    @Test
    void schemaEditorPublishesDefaultValuesOnAllGeneratedBindings() throws Exception {
        enum DefaultsMode {
            SAFE,
            FAST
        }
        final SettingsContributionStore settingsStore = new SettingsContributionStore();
        final RuntimeTypedPluginConfigRegistry config =
                registry(allPermissions(), new RuntimeFailureCollector(), settingsStore, "Defaults Plugin");
        final ConfigKey<Boolean> enabledKey =
                new ConfigKey<>("defaults-config", "enabled", true, ConfigCodecs.booleanValue());
        final ConfigKey<String> labelKey =
                new ConfigKey<>("defaults-config", "label", "hello", ConfigCodecs.stringValue(32));
        final ConfigKey<Integer> countKey =
                new ConfigKey<>("defaults-config", "count", 42, ConfigCodecs.boundedInt(1, 100));
        final ConfigKey<DefaultsMode> modeKey = new ConfigKey<>(
                "defaults-config", "mode", DefaultsMode.SAFE, ConfigCodecs.enumValue(DefaultsMode.class));
        final ConfigSchema schema = new ConfigSchema(
                "defaults-config", "defaults.cfg", 1, List.of(enabledKey, labelKey, countKey, modeKey));
        final ConfigSchemaEditor editor = new ConfigSchemaEditor(List.of(
                new ConfigSchemaEditor.Toggle("enabled", "Enabled", java.util.OptionalInt.empty()),
                new ConfigSchemaEditor.Text("label", "Label", 16, java.util.OptionalInt.empty()),
                new ConfigSchemaEditor.Text("count", "Count", 8, java.util.OptionalInt.empty()),
                new ConfigSchemaEditor.Choice(
                        "mode",
                        "Mode",
                        List.of(
                                new ConfigSchemaEditor.Option("SAFE", "Safe"),
                                new ConfigSchemaEditor.Option("FAST", "Fast")),
                        java.util.OptionalInt.empty())));

        config.registerUserEditableSchema(schema, List.of(), editor)
                .toCompletableFuture()
                .get(2, TimeUnit.SECONDS);

        final var snapshot = settingsStore.snapshot();
        assertEquals(1, snapshot.size());
        final var entries = snapshot.get(0).contributions();
        assertEquals(4, entries.size());

        final SettingsControl.Toggle toggle =
                (SettingsControl.Toggle) entries.get(0).contribution().control();
        final SettingsControl.Text labelText =
                (SettingsControl.Text) entries.get(1).contribution().control();
        final SettingsControl.Text countText =
                (SettingsControl.Text) entries.get(2).contribution().control();
        final SettingsControl.Choice modeChoice =
                (SettingsControl.Choice) entries.get(3).contribution().control();

        assertEquals(java.util.Optional.of(Boolean.TRUE), toggle.binding().defaultValue());
        assertEquals(java.util.Optional.of("hello"), labelText.binding().defaultValue());
        assertEquals(java.util.Optional.of("42"), countText.binding().defaultValue());
        assertEquals(java.util.Optional.of("SAFE"), modeChoice.binding().defaultValue());
    }

    @Test
    void generatedPluginTabIdsAreDeterministicBoundedAndDistinct() {
        final String firstPlugin = "a".repeat(127) + "1";
        final String secondPlugin = "a".repeat(127) + "2";
        final String first = ConfigSchemaSettingsPublisher.tabId(firstPlugin);

        assertEquals(first, ConfigSchemaSettingsPublisher.tabId(firstPlugin));
        assertEquals(62, first.length());
        assertTrue(first.matches("[a-z0-9][a-z0-9._-]{0,63}"));
        assertFalse(first.equals(ConfigSchemaSettingsPublisher.tabId(secondPlugin)));
    }

    private RuntimeTypedPluginConfigRegistry registry(final Set<String> permissions) {
        return registry(permissions, new RuntimeFailureCollector());
    }

    private RuntimeTypedPluginConfigRegistry registry(
            final Set<String> permissions, final RuntimeFailureCollector failures) {
        return registry(permissions, failures, null, null);
    }

    private RuntimeTypedPluginConfigRegistry registry(
            final Set<String> permissions,
            final RuntimeFailureCollector failures,
            final SettingsContributionStore settingsStore,
            final String pluginName) {
        scope = new DisposableScope();
        runtimeScheduler = new RuntimeScheduler(
                new DefaultWorkBudgetPolicy(),
                new PluginWorkExecutorRegistry(1, 16, ignored -> {}, Clock.systemUTC()),
                ignored -> {});
        final RuntimePluginTaskScheduler tasks =
                new RuntimePluginTaskScheduler("dev.turboism.plugin.typed-config-test", runtimeScheduler, scope);
        return new RuntimeTypedPluginConfigRegistry(
                new NoopLegacyRegistry(),
                "dev.turboism.plugin.typed-config-test",
                temporary.resolve("typed-config"),
                permissions,
                tasks,
                scope,
                new dev.turboism.cleanup.CleanupEvidenceCollector(),
                failures,
                pluginName,
                settingsStore == null ? null : settingsStore::register);
    }

    private static Set<String> allPermissions() {
        return Set.of(PermissionIds.TURBOISM_CONFIG_PLUGIN_READ, PermissionIds.TURBOISM_CONFIG_PLUGIN_WRITE);
    }

    private static final class NoopLegacyRegistry implements PluginConfigRegistry {
        @Override
        public Registration readScope(String relativePath) {
            return () -> {};
        }

        @Override
        public Registration writeScope(String relativePath) {
            return () -> {};
        }

        @Override
        public Optional<String> readString(String relativePath, String key) {
            return Optional.empty();
        }

        @Override
        public void writeString(String relativePath, String key, String value) throws PluginConfigException {}
    }
}
