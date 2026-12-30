package dev.turboism.plugin.mirrorrelation.domain;

import dev.turboism.sdk.cubism.archive.DocumentArchiveExtensionService;
import dev.turboism.sdk.cubism.archive.DocumentArchiveLifecycleEvent;
import dev.turboism.sdk.cubism.archive.DocumentArchiveSettings;
import dev.turboism.sdk.cubism.mirror.MirrorAxisSpec;
import dev.turboism.sdk.cubism.mirror.MirrorRelationDefinition;
import dev.turboism.sdk.cubism.model.CubismModel;
import dev.turboism.sdk.plugin.PluginContext;
import dev.turboism.sdk.plugin.PluginLogger;
import dev.turboism.sdk.storage.StorageErrorCode;
import dev.turboism.sdk.storage.StorageReadResult;
import dev.turboism.sdk.storage.StorageWriteResult;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Consumer;
import java.util.function.Function;
import java.util.function.LongSupplier;
import java.util.function.Supplier;

/**
 * Coordinates asynchronous persistence, document archive extension reads/writes, bidirectional
 * archive-to-data migration, and axis preference storage for {@code MirrorRelationPlugin}.
 */
public final class MirrorRelationPersistenceCoordinator {

    private static final long SHUTDOWN_FLUSH_TIMEOUT_SECONDS = 2L;

    private final AtomicBoolean closed;
    private final AtomicReference<DocumentArchiveSettings> archiveSettings =
            new AtomicReference<>(DocumentArchiveSettings.DEFAULT);
    private final ExecutorService storageIo = Executors.newSingleThreadExecutor(runnable -> {
        final Thread t = new Thread(runnable, "mirror-relation-storage");
        t.setDaemon(true);
        return t;
    });

    private PluginContext context;
    private PluginLogger logger;
    private DocumentArchiveExtensionService archiveExtensions = DocumentArchiveExtensionService.unavailable();
    private volatile MirrorAxisSpec lastPreferredAxis = MirrorAxisSpec.midpointVertical();
    private volatile boolean axisPreferencePersisted;

    /**
     * Creates a persistence coordinator bound to the plugin's closed flag.
     *
     * @param closed flag indicating plugin shutdown
     */
    public MirrorRelationPersistenceCoordinator(final AtomicBoolean closed) {
        this.closed = closed;
    }

    /**
     * Initializes the coordinator with the plugin context.
     *
     * @param context plugin context
     */
    public void init(final PluginContext context) {
        this.context = context;
        this.logger = context.logger();
    }

    /**
     * Binds the optional document archive extension service.
     *
     * @param openModelGuidsSupplier supplier of currently open model GUIDs
     * @param definitionSnapshotter function returning current relation definitions for a model GUID
     */
    public void bindArchiveService(
            final Supplier<Set<String>> openModelGuidsSupplier,
            final Function<String, List<MirrorRelationDefinition>> definitionSnapshotter) {
        final Optional<DocumentArchiveExtensionService> foundArchive =
                context.services().find(DocumentArchiveExtensionService.class);
        this.archiveExtensions = foundArchive != null
                ? foundArchive.orElse(DocumentArchiveExtensionService.unavailable())
                : DocumentArchiveExtensionService.unavailable();
        if (this.archiveExtensions.isAvailable()) {
            this.archiveSettings.set(this.archiveExtensions.settings());
        }
    }

    /**
     * Applies updated archive settings and triggers bidirectional migration when toggled.
     *
     * @param next new archive settings
     * @param openModelGuidsSupplier supplier of currently open model GUIDs
     * @param definitionSnapshotter function returning current relation definitions for a model GUID
     */
    public void applyArchiveSettings(
            final DocumentArchiveSettings next,
            final Supplier<Set<String>> openModelGuidsSupplier,
            final Function<String, List<MirrorRelationDefinition>> definitionSnapshotter) {
        if (next == null || closed.get()) {
            return;
        }
        final DocumentArchiveSettings previous = this.archiveSettings.getAndSet(next);
        if (previous.writeConfigToProjectFile() == next.writeConfigToProjectFile()) {
            return;
        }
        if (next.writeConfigToProjectFile()) {
            migrateOpenModelsToArchiveAsync(openModelGuidsSupplier, definitionSnapshotter);
        } else {
            migrateOpenModelsFromArchiveToDataAsync(openModelGuidsSupplier, definitionSnapshotter);
        }
    }

    /**
     * Logs failed document archive load or persist lifecycle events.
     *
     * @param event post-operation archive lifecycle event
     */
    public void observeArchiveLifecycleAfter(final DocumentArchiveLifecycleEvent.After event) {
        if (closed.get() || event == null || event.succeeded()) {
            return;
        }
        final DocumentArchiveLifecycleEvent.Descriptor descriptor = event.descriptor();
        final DocumentArchiveLifecycleEvent.Operation op = descriptor.operation();
        if (op == DocumentArchiveLifecycleEvent.Operation.LOAD
                || op == DocumentArchiveLifecycleEvent.Operation.PERSIST) {
            logger.warn("Document archive operation " + op + " failed for "
                    + descriptor.targetName().orElse("<unknown>") + ": "
                    + event.failureSummary().orElse("unknown error"));
        }
    }

    /**
     * Collects all known open model GUIDs across loaded, active, and current model references.
     *
     * @param loadedModelGuids GUIDs of models with loaded relations
     * @param activeModelGuids GUIDs of models with active registrations
     * @param lastKnownActiveModelGuid most recently observed active model GUID
     * @param activeModel currently active Cubism model, or {@code null}
     * @return deduplicated set of open model GUIDs
     */
    public Set<String> collectOpenModelGuids(
            final Set<String> loadedModelGuids,
            final Set<String> activeModelGuids,
            final String lastKnownActiveModelGuid,
            final CubismModel activeModel) {
        final Set<String> guids = new LinkedHashSet<>(loadedModelGuids);
        guids.addAll(activeModelGuids);
        if (lastKnownActiveModelGuid != null && !lastKnownActiveModelGuid.isBlank()) {
            guids.add(lastKnownActiveModelGuid);
        }
        if (activeModel != null
                && activeModel.id() != null
                && !activeModel.id().value().isBlank()) {
            guids.add(activeModel.id().value());
        }
        return guids;
    }

    /**
     * Returns the most recently preferred mirror axis specification.
     *
     * @return last preferred mirror axis
     */
    public MirrorAxisSpec lastPreferredAxis() {
        return lastPreferredAxis;
    }

    /** Asynchronously loads the persisted mirror axis preference into memory. */
    public void loadAxisPreferenceAsync() {
        if (closed.get()) {
            return;
        }
        storageIo.submit(() -> {
            if (closed.get()) {
                return;
            }
            try {
                readAxisPreferenceIntoCache();
            } catch (final RuntimeException ignored) {
                // Keep default canvas-vertical axis when preferences cannot be read.
            }
        });
    }

    /**
     * Caches and asynchronously persists the user's preferred mirror axis.
     *
     * @param axis preferred mirror axis specification
     */
    public void rememberAxisPreference(final MirrorAxisSpec axis) {
        if (axis == null) {
            return;
        }
        lastPreferredAxis = axis;
        axisPreferencePersisted = true;
        if (closed.get()) {
            return;
        }
        final String json = MirrorRelationStore.serializeAxisPreference(axis);
        storageIo.submit(() -> {
            try {
                context.storage()
                        .writeUtf8Atomic(MirrorRelationStore.preferencesStoragePath(), json)
                        .toCompletableFuture()
                        .join();
            } catch (final RuntimeException ignored) {
                // Preference persistence is best-effort.
            }
        });
    }

    /**
     * Asynchronously loads persisted mirror relations for a model and delivers them on the UI thread.
     *
     * @param modelGuid target model GUID
     * @param expectedGen expected model generation counter
     * @param currentGenSupplier supplier of the current model generation counter
     * @param uiDispatcher UI thread dispatcher
     * @param onLoadedOnUi callback invoked on the UI thread with loaded definitions
     */
    public void loadModelRelationsAsync(
            final String modelGuid,
            final long expectedGen,
            final LongSupplier currentGenSupplier,
            final Consumer<Runnable> uiDispatcher,
            final Consumer<List<MirrorRelationDefinition>> onLoadedOnUi) {
        if (closed.get() || modelGuid == null || modelGuid.isBlank()) {
            return;
        }
        storageIo.submit(() -> {
            if (closed.get() || currentGenSupplier.getAsLong() != expectedGen) {
                return;
            }
            try {
                readAxisPreferenceIntoCache();
                Optional<String> rawJson = Optional.empty();
                if (archiveExtensions != null && archiveExtensions.isAvailable()) {
                    try {
                        rawJson = archiveExtensions.readUtf8(modelGuid, MirrorRelationStore.ARCHIVE_NAMESPACE);
                    } catch (final RuntimeException archiveFailure) {
                        logger.warn("MirrorRelationPlugin archive read failed for model " + modelGuid + ": "
                                + archiveFailure.getMessage());
                    }
                }
                if (rawJson.isEmpty()) {
                    final StorageReadResult<String> read = context.storage()
                            .readUtf8(
                                    MirrorRelationStore.storagePathForModel(modelGuid),
                                    MirrorRelationStore.MAX_STORE_BYTES)
                            .toCompletableFuture()
                            .join();
                    if (read.value().isEmpty()) {
                        read.error().ifPresent(err -> {
                            if (err.code() != StorageErrorCode.NOT_FOUND) {
                                logger.warn("MirrorRelationPlugin read failed for model " + modelGuid + ": "
                                        + err.code() + " " + err.message());
                            }
                        });
                        return;
                    }
                    rawJson = read.value();
                }
                final List<MirrorRelationDefinition> loaded = MirrorRelationStore.parse(rawJson.get());
                if (loaded.isEmpty()) {
                    return;
                }
                uiDispatcher.accept(() -> {
                    if (!closed.get() && currentGenSupplier.getAsLong() == expectedGen) {
                        onLoadedOnUi.accept(loaded);
                        if (!axisPreferencePersisted) {
                            lastPreferredAxis = loaded.get(loaded.size() - 1).axis();
                        }
                        logger.info("MirrorRelationPlugin restored " + loaded.size() + " relation(s) for model "
                                + modelGuid);
                    }
                });
            } catch (final RuntimeException failure) {
                logger.warn("MirrorRelationPlugin could not load persisted relations for model " + modelGuid + ": "
                        + failure.getMessage());
            }
        });
    }

    /**
     * Asynchronously persists a model's mirror relation snapshot to storage and archive.
     *
     * @param modelGuid target model GUID
     * @param snapshot relation definitions to persist
     */
    public void persistModelRelationsAsync(final String modelGuid, final List<MirrorRelationDefinition> snapshot) {
        if (closed.get() || modelGuid == null || modelGuid.isBlank()) {
            return;
        }
        final String json = MirrorRelationStore.serialize(snapshot);
        storageIo.submit(() -> {
            try {
                if (archiveExtensions != null && archiveExtensions.isAvailable()) {
                    try {
                        if (archiveSettings.get().writeConfigToProjectFile()) {
                            archiveExtensions.writeUtf8(modelGuid, MirrorRelationStore.ARCHIVE_NAMESPACE, json);
                        } else {
                            archiveExtensions.remove(modelGuid, MirrorRelationStore.ARCHIVE_NAMESPACE);
                        }
                    } catch (final RuntimeException archiveFailure) {
                        logger.warn("MirrorRelationPlugin archive write failed: " + archiveFailure.getMessage());
                    }
                }
                final StorageWriteResult res = context.storage()
                        .writeUtf8Atomic(MirrorRelationStore.storagePathForModel(modelGuid), json)
                        .toCompletableFuture()
                        .join();
                if (!res.written()) {
                    logger.warn("MirrorRelationPlugin failed to persist relations for model " + modelGuid + ": "
                            + res.error().map(e -> e.code() + " " + e.message()).orElse("unknown"));
                }
            } catch (final RuntimeException failure) {
                logger.warn("MirrorRelationPlugin storage write failed: " + failure.getMessage());
            }
        });
    }

    /** Waits until all queued background storage I/O tasks have completed (for tests). */
    public void awaitIdleForTest() {
        try {
            storageIo.submit(() -> {}).get(SHUTDOWN_FLUSH_TIMEOUT_SECONDS, TimeUnit.SECONDS);
        } catch (final Exception failure) {
            throw new IllegalStateException("Storage I/O did not become idle.", failure);
        }
    }

    /** Shuts down the storage I/O executor, awaiting pending writes up to the flush timeout. */
    public void shutdown() {
        storageIo.shutdown();
        try {
            if (!storageIo.awaitTermination(SHUTDOWN_FLUSH_TIMEOUT_SECONDS, TimeUnit.SECONDS)) {
                storageIo.shutdownNow();
            }
        } catch (final InterruptedException interrupted) {
            Thread.currentThread().interrupt();
            storageIo.shutdownNow();
        }
    }

    private void readAxisPreferenceIntoCache() {
        final StorageReadResult<String> prefRead = context.storage()
                .readUtf8(MirrorRelationStore.preferencesStoragePath(), MirrorRelationStore.MAX_PREFERENCES_BYTES)
                .toCompletableFuture()
                .join();
        prefRead.value().flatMap(MirrorRelationStore::parseAxisPreference).ifPresent(axis -> {
            lastPreferredAxis = axis;
            axisPreferencePersisted = true;
        });
    }

    private void migrateOpenModelsToArchiveAsync(
            final Supplier<Set<String>> openModelGuidsSupplier,
            final Function<String, List<MirrorRelationDefinition>> definitionSnapshotter) {
        if (closed.get() || archiveExtensions == null || !archiveExtensions.isAvailable()) {
            return;
        }
        final Set<String> openGuids = openModelGuidsSupplier.get();
        if (openGuids.isEmpty()) {
            return;
        }
        final Map<String, String> inMemorySnapshots = collectInMemorySnapshots(openGuids, definitionSnapshotter);
        storageIo.submit(() -> {
            if (closed.get() || !archiveSettings.get().writeConfigToProjectFile()) {
                return;
            }
            for (final String modelGuid : openGuids) {
                if (closed.get() || !archiveSettings.get().writeConfigToProjectFile()) {
                    return;
                }
                try {
                    String json = inMemorySnapshots.get(modelGuid);
                    if (json == null) {
                        final StorageReadResult<String> read = context.storage()
                                .readUtf8(
                                        MirrorRelationStore.storagePathForModel(modelGuid),
                                        MirrorRelationStore.MAX_STORE_BYTES)
                                .toCompletableFuture()
                                .join();
                        json = read.value().orElse(null);
                    }
                    if (json != null && !json.isBlank()) {
                        archiveExtensions.writeUtf8(modelGuid, MirrorRelationStore.ARCHIVE_NAMESPACE, json);
                    }
                } catch (final RuntimeException failure) {
                    logger.warn("MirrorRelationPlugin archive migration (DATA -> archive) failed for model " + modelGuid
                            + ": " + failure.getMessage());
                }
            }
        });
    }

    private void migrateOpenModelsFromArchiveToDataAsync(
            final Supplier<Set<String>> openModelGuidsSupplier,
            final Function<String, List<MirrorRelationDefinition>> definitionSnapshotter) {
        if (closed.get() || archiveExtensions == null || !archiveExtensions.isAvailable()) {
            return;
        }
        final Set<String> openGuids = openModelGuidsSupplier.get();
        if (openGuids.isEmpty()) {
            return;
        }
        final Map<String, String> inMemorySnapshots = collectInMemorySnapshots(openGuids, definitionSnapshotter);
        storageIo.submit(() -> {
            if (closed.get() || archiveSettings.get().writeConfigToProjectFile()) {
                return;
            }
            for (final String modelGuid : openGuids) {
                if (closed.get() || archiveSettings.get().writeConfigToProjectFile()) {
                    return;
                }
                try {
                    final Optional<String> embedded =
                            archiveExtensions.readUtf8(modelGuid, MirrorRelationStore.ARCHIVE_NAMESPACE);
                    final String jsonToPersist =
                            embedded.filter(s -> !s.isBlank()).orElse(inMemorySnapshots.get(modelGuid));
                    if (jsonToPersist != null && !jsonToPersist.isBlank()) {
                        final StorageWriteResult res = context.storage()
                                .writeUtf8Atomic(MirrorRelationStore.storagePathForModel(modelGuid), jsonToPersist)
                                .toCompletableFuture()
                                .join();
                        if (!res.written()) {
                            logger.warn("MirrorRelationPlugin archive migration (archive -> DATA) write failed for "
                                    + modelGuid + ": "
                                    + res.error()
                                            .map(e -> e.code() + " " + e.message())
                                            .orElse("unknown"));
                        }
                    }
                    archiveExtensions.remove(modelGuid, MirrorRelationStore.ARCHIVE_NAMESPACE);
                } catch (final RuntimeException failure) {
                    logger.warn("MirrorRelationPlugin archive migration (archive -> DATA) failed for model " + modelGuid
                            + ": " + failure.getMessage());
                }
            }
        });
    }

    private static Map<String, String> collectInMemorySnapshots(
            final Set<String> openGuids, final Function<String, List<MirrorRelationDefinition>> definitionSnapshotter) {
        final Map<String, String> inMemorySnapshots = new LinkedHashMap<>();
        for (final String modelGuid : openGuids) {
            final List<MirrorRelationDefinition> active = definitionSnapshotter.apply(modelGuid);
            if (!active.isEmpty()) {
                inMemorySnapshots.put(modelGuid, MirrorRelationStore.serialize(active));
            }
        }
        return inMemorySnapshots;
    }
}
