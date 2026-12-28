package dev.turboism.plugin.mesheditmirroraxisenhance;

import dev.turboism.plugin.mesheditmirroraxisenhance.service.MeshInspectorService;
import dev.turboism.sdk.action.ActionRegistry;
import dev.turboism.sdk.cubism.archive.DocumentArchiveExtensionService;
import dev.turboism.sdk.cubism.archive.DocumentArchiveSettings;
import dev.turboism.sdk.cubism.archive.DocumentArchiveSettingsChangedEvent;
import dev.turboism.sdk.cubism.event.ProjectDocumentLifecycleEvent;
import dev.turboism.sdk.cubism.mesh.MeshEditContribution;
import dev.turboism.sdk.cubism.mesh.MeshEditContributionSurface;
import dev.turboism.sdk.cubism.mesh.MeshEditTool;
import dev.turboism.sdk.cubism.mesh.MeshMirrorControl;
import dev.turboism.sdk.event.SubscribeEvent;
import dev.turboism.sdk.plugin.PluginContext;
import dev.turboism.sdk.plugin.PluginLogger;
import dev.turboism.sdk.plugin.Registration;
import dev.turboism.sdk.plugin.TurboismPlugin;
import dev.turboism.sdk.storage.PluginStorage;
import dev.turboism.sdk.storage.StorageReadResult;
import dev.turboism.sdk.storage.StorageWriteResult;
import dev.turboism.sdk.ui.UiHostCapabilityService;
import java.util.LinkedHashSet;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Consumer;

/**
 * Official SDK-only plugin shell for mesh inspection and enhanced mirror-axis rotation.
 */
public final class MeshEditMirrorAxisEnhancePlugin implements TurboismPlugin {

    private PluginContext context;
    private PluginLogger logger;
    private MeshInspectorService inspectorService;
    private DocumentArchiveExtensionService archiveExtensions = DocumentArchiveExtensionService.unavailable();
    private final AtomicReference<DocumentArchiveSettings> archiveSettings =
            new AtomicReference<>(DocumentArchiveSettings.DEFAULT);
    private final Set<String> openDocumentIds = ConcurrentHashMap.newKeySet();
    private final Map<String, Float> angleByDocument = new ConcurrentHashMap<>();
    private volatile String activeDocumentId;
    private volatile float lastAngleDegrees;

    @Override
    public void init(final PluginContext context) {
        this.context = context;
        this.logger = context.logger();
        this.inspectorService = new MeshInspectorService(
                context.cubismRead(), context.services().require(UiHostCapabilityService.class));
        logger.info("MeshEditMirrorAxisEnhancePlugin initialized");
    }

    @Override
    public void enable() {
        try {
            final Optional<DocumentArchiveExtensionService> foundArchive =
                    context.services().find(DocumentArchiveExtensionService.class);
            this.archiveExtensions = foundArchive != null
                    ? foundArchive.orElse(DocumentArchiveExtensionService.unavailable())
                    : DocumentArchiveExtensionService.unavailable();
            if (this.archiveExtensions.isAvailable()) {
                this.archiveSettings.set(this.archiveExtensions.settings());
                context.disposableScope()
                        .register(this.archiveExtensions.onSettingsChanged(this::applyArchiveSettings));
            }
            registerAction(
                    MeshInspectorService.INSPECT_ACTION_ID,
                    "Inspect Meshes",
                    "Ctrl+Alt+M",
                    ignored -> inspectorService.inspect());
            final MeshMirrorControl mirror = context.services().require(MeshMirrorControl.class);
            final MeshEditContributionSurface contributions =
                    context.services().require(MeshEditContributionSurface.class);
            registerMirrorLinkedDeletion(mirror, contributions);
            context.disposableScope().register(mirror.participate());
            context.disposableScope()
                    .register(mirror.extendEligibleTools(
                            Set.of(MeshEditTool.ARROW, MeshEditTool.ERASER, MeshEditTool.LASSO)));
            context.disposableScope()
                    .register(contributions.contributeMirrorAxisAngleControl(
                            new MeshEditContributionSurface.MirrorAxisAngleControl(
                                    "mesh.mirror-axis.angle",
                                    context.localization().text("mesh.mirror-axis.angle.label"),
                                    context.localization().text("mesh.mirror-axis.angle.reset"),
                                    -180.0f,
                                    180.0f,
                                    0.1f,
                                    this::setMirrorAxisAngleDegrees)));
        } catch (RuntimeException failure) {
            closeDisposableScopeQuietly();
            throw failure;
        }
        logger.info("MeshEditMirrorAxisEnhancePlugin enabled: mesh inspector action enrolled in disposable scope");
    }

    @Override
    public void disable() {
        logger.info("MeshEditMirrorAxisEnhancePlugin disabled");
    }

    @Override
    public void shutdown() {
        logger.info("MeshEditMirrorAxisEnhancePlugin shutdown");
    }

    /**
     * Immediately reacts to Turboism archive setting changes without requiring a restart.
     *
     * @param event archive settings changed event
     */
    @SubscribeEvent
    public void onDocumentArchiveSettingsChanged(final DocumentArchiveSettingsChangedEvent event) {
        if (event != null) {
            applyArchiveSettings(event.current());
        }
    }

    /**
     * Restores or persists per-document mirror-axis angle in response to document lifecycle events.
     *
     * @param event project document lifecycle event
     */
    @SubscribeEvent
    public void onProjectDocumentLifecycle(final ProjectDocumentLifecycleEvent event) {
        if (!(event instanceof ProjectDocumentLifecycleEvent.After after) || !after.succeeded()) {
            return;
        }
        final String documentId = after.documentId().orElse(null);
        if (documentId == null || documentId.isBlank()) {
            return;
        }
        switch (after.operation()) {
            case OPEN, CREATE, SWITCH_ACTIVE -> {
                openDocumentIds.add(documentId);
                activeDocumentId = documentId;
                restoreAngleForDocument(documentId);
            }
            case SAVE -> {
                openDocumentIds.add(documentId);
                activeDocumentId = documentId;
                final float angle = angleByDocument.getOrDefault(documentId, lastAngleDegrees);
                angleByDocument.put(documentId, angle);
                persistAngleForDocument(documentId, angle);
            }
            case CLOSE -> {
                openDocumentIds.remove(documentId);
                angleByDocument.remove(documentId);
                if (documentId.equals(activeDocumentId)) {
                    activeDocumentId = null;
                }
            }
        }
    }

    /**
     * Called by the native-position mesh-edit control to update the mirror axis angle.
     *
     * @param angleDegrees mirror axis angle in degrees
     */
    public void setMirrorAxisAngleDegrees(final float angleDegrees) {
        final MeshMirrorControl mirror = context.services().require(MeshMirrorControl.class);
        mirror.setCurrentAngleDegrees(angleDegrees);
        lastAngleDegrees = mirror.currentAngleDegrees();
        final String docId = activeDocumentId;
        if (docId != null && !docId.isBlank()) {
            openDocumentIds.add(docId);
            angleByDocument.put(docId, lastAngleDegrees);
            persistAngleForDocument(docId, lastAngleDegrees);
        }
    }

    private void applyArchiveSettings(final DocumentArchiveSettings next) {
        if (next == null) {
            return;
        }
        final DocumentArchiveSettings previous = this.archiveSettings.getAndSet(next);
        if (previous.writeConfigToProjectFile() == next.writeConfigToProjectFile()) {
            return;
        }
        if (next.writeConfigToProjectFile()) {
            migrateOpenDocumentsToArchive();
        } else {
            migrateOpenDocumentsFromArchiveToData();
        }
    }

    private Set<String> openDocumentIdsSnapshot() {
        final Set<String> docs = new LinkedHashSet<>(openDocumentIds);
        final String current = activeDocumentId;
        if (current != null && !current.isBlank()) {
            docs.add(current);
        }
        return docs;
    }

    private void migrateOpenDocumentsToArchive() {
        if (archiveExtensions == null || !archiveExtensions.isAvailable()) {
            return;
        }
        final PluginStorage storage = context == null ? null : context.storage();
        for (final String docId : openDocumentIdsSnapshot()) {
            try {
                final Float knownAngle = angleByDocument.get(docId);
                String json = knownAngle != null ? MirrorAxisStore.serialize(knownAngle) : null;
                if (json == null && storage != null && storage.isAvailable()) {
                    final StorageReadResult<String> read = storage.readUtf8(
                                    MirrorAxisStore.storagePathForDocument(docId), MirrorAxisStore.MAX_STORE_BYTES)
                            .toCompletableFuture()
                            .join();
                    json = read.value().orElse(null);
                }
                if (json != null && !json.isBlank()) {
                    archiveExtensions.writeUtf8(docId, MirrorAxisStore.ARCHIVE_NAMESPACE, json);
                }
            } catch (final RuntimeException failure) {
                logger.warn("MeshEditMirrorAxisEnhancePlugin archive migration (DATA -> archive) failed for " + docId
                        + ": " + failure.getMessage());
            }
        }
    }

    private void migrateOpenDocumentsFromArchiveToData() {
        if (archiveExtensions == null || !archiveExtensions.isAvailable()) {
            return;
        }
        final PluginStorage storage = context == null ? null : context.storage();
        for (final String docId : openDocumentIdsSnapshot()) {
            try {
                final Optional<String> embedded = archiveExtensions.readUtf8(docId, MirrorAxisStore.ARCHIVE_NAMESPACE);
                final Float knownAngle = angleByDocument.get(docId);
                final String jsonToPersist = embedded.filter(s -> !s.isBlank())
                        .orElse(knownAngle != null ? MirrorAxisStore.serialize(knownAngle) : null);
                if (jsonToPersist != null && !jsonToPersist.isBlank() && storage != null && storage.isAvailable()) {
                    final StorageWriteResult result = storage.writeUtf8Atomic(
                                    MirrorAxisStore.storagePathForDocument(docId), jsonToPersist)
                            .toCompletableFuture()
                            .join();
                    if (!result.written()) {
                        logger.warn(
                                "MeshEditMirrorAxisEnhancePlugin archive migration (archive -> DATA) write failed for "
                                        + docId);
                    }
                }
                archiveExtensions.remove(docId, MirrorAxisStore.ARCHIVE_NAMESPACE);
            } catch (final RuntimeException failure) {
                logger.warn("MeshEditMirrorAxisEnhancePlugin archive migration (archive -> DATA) failed for " + docId
                        + ": " + failure.getMessage());
            }
        }
    }

    private void restoreAngleForDocument(final String documentId) {
        Optional<String> rawJson = Optional.empty();
        if (archiveExtensions != null && archiveExtensions.isAvailable()) {
            try {
                rawJson = archiveExtensions.readUtf8(documentId, MirrorAxisStore.ARCHIVE_NAMESPACE);
            } catch (final RuntimeException failure) {
                logger.warn("MeshEditMirrorAxisEnhancePlugin archive read failed: " + failure.getMessage());
            }
        }
        if (rawJson.isEmpty()) {
            final PluginStorage storage = context.storage();
            if (storage != null && storage.isAvailable()) {
                try {
                    final StorageReadResult<String> read = storage.readUtf8(
                                    MirrorAxisStore.storagePathForDocument(documentId), MirrorAxisStore.MAX_STORE_BYTES)
                            .toCompletableFuture()
                            .join();
                    rawJson = read.value();
                } catch (final RuntimeException failure) {
                    logger.warn("MeshEditMirrorAxisEnhancePlugin storage read failed: " + failure.getMessage());
                }
            }
        }
        rawJson.flatMap(MirrorAxisStore::parseAngleDegrees).ifPresent(angle -> {
            final MeshMirrorControl mirror = context.services().require(MeshMirrorControl.class);
            mirror.setCurrentAngleDegrees(angle);
            lastAngleDegrees = mirror.currentAngleDegrees();
            angleByDocument.put(documentId, lastAngleDegrees);
        });
    }

    private void persistAngleForDocument(final String documentId, final float angleDegrees) {
        final String json = MirrorAxisStore.serialize(angleDegrees);
        if (archiveExtensions != null && archiveExtensions.isAvailable()) {
            try {
                if (archiveSettings.get().writeConfigToProjectFile()) {
                    archiveExtensions.writeUtf8(documentId, MirrorAxisStore.ARCHIVE_NAMESPACE, json);
                } else {
                    archiveExtensions.remove(documentId, MirrorAxisStore.ARCHIVE_NAMESPACE);
                }
            } catch (final RuntimeException failure) {
                logger.warn("MeshEditMirrorAxisEnhancePlugin archive write failed: " + failure.getMessage());
            }
        }
        final PluginStorage storage = context.storage();
        if (storage != null && storage.isAvailable()) {
            try {
                final StorageWriteResult result = storage.writeUtf8Atomic(
                                MirrorAxisStore.storagePathForDocument(documentId), json)
                        .toCompletableFuture()
                        .join();
                if (!result.written()) {
                    logger.warn("MeshEditMirrorAxisEnhancePlugin storage write failed for " + documentId);
                }
            } catch (final RuntimeException failure) {
                logger.warn("MeshEditMirrorAxisEnhancePlugin storage write failed: " + failure.getMessage());
            }
        }
    }

    /**
     * Deletes the mirror counterparts alongside whatever the host is deleting.
     *
     * <p>Cubism does this natively from 5.3.02. On hosts that do not, the framework intercepts
     * the deletion and asks here; on hosts that do, it never intercepts, so this is simply never
     * called and the behaviour cannot be applied twice.</p>
     *
     * <p>The enable condition is the host's own mirror toggle, reported through the deletion,
     * rather than anything this plugin invents.</p>
     */
    private void registerMirrorLinkedDeletion(
            final MeshMirrorControl mirror, final MeshEditContributionSurface contributions) {
        context.disposableScope()
                .register(contributions.participate(deletion ->
                        deletion.mirrorAxis().enabled() ? mirror.mirrorOf(deletion) : MeshEditContribution.none()));
    }

    private void registerAction(
            final String id,
            final String label,
            final String defaultShortcut,
            final Consumer<ActionRegistry.ActionContext> handler) {
        final Registration registration =
                context.actions().register(id, ActionRegistry.Action.of(id, label, defaultShortcut, handler));
        context.disposableScope().register(registration);
    }

    private void closeDisposableScopeQuietly() {
        try {
            context.disposableScope().close();
        } catch (Exception closeFailure) {
            logger.warn("MeshEditMirrorAxisEnhancePlugin enable rollback close failed: " + closeFailure.getMessage());
        }
    }
}
