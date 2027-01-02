package dev.turboism.adapter.cubism.editor.timeline;

import dev.turboism.adapter.cubism.editor.host.EditorHostThread;
import dev.turboism.adapter.cubism.editor.transaction.EditorAuthoringTransactionCoordinator;
import dev.turboism.core.event.DeferredSemanticLifecycleScope;
import dev.turboism.mapping.verification.VerifiedAccessException;
import dev.turboism.mapping.verification.VerifiedMemberResolver;
import dev.turboism.sdk.cubism.event.AnimationResourceLifecycleEvent;
import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.WeakHashMap;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Supplier;

/**
 * Unified event-driven coordinator for animation model replacement and file-backed resource
 * relinking across all 21 reviewed Cubism Editor versions (5.0.00 through 5.3.05).
 *
 * <p>All mutations execute synchronously on the host EDT inside a single native
 * {@code ACEditMode} + {@code LambdaUndo} transaction via
 * {@link EditorTimelineAccessCore#writeWithLambdaUndo}, performing preflight {@code .cmo3} archive
 * validation before invoking host reload or track reset, reusing or registering
 * {@code CResource_Linked_Model} entries in {@code CResourceManager}, triggering true memory
 * reloads via {@code reload(d)}, and symmetrically refreshing the project, canvas, optional 5.2+
 * view contexts, and modified state on execute, Undo, and Redo.</p>
 */
public final class EditorAnimationModelReplacementService implements AutoCloseable {

    static final String ANIMATION_RESOURCE_MANAGER = "cubism.editor-model.animation.resource-manager";
    static final String RESOURCE_MANAGER_CLASS = "cubism.editor-model.resource-manager.class";
    static final String RESOURCE_MANAGER_ROOT_GROUP = "cubism.editor-model.resource-manager.root-group";
    static final String RESOURCE_MANAGER_GET_RESOURCE_FOR = "cubism.editor-model.resource-manager.get-resource-for";
    static final String RESOURCE_MANAGER_UPDATE_MAP = "cubism.editor-model.resource-manager.update-map";
    static final String RESOURCE_GROUP_CLASS = "cubism.editor-model.resource-group.class";
    static final String RESOURCE_GROUP_CHILDREN = "cubism.editor-model.resource-group.children";
    static final String RESOURCE_GROUP_ADD_ENTRY = "cubism.editor-model.resource-group.add-entry";
    static final String RESOURCE_GROUP_ADD_REF = "cubism.editor-model.resource-group.add-ref";
    static final String RESOURCE_GROUP_REMOVE_ENTRY = "cubism.editor-model.resource-group.remove-entry";
    static final String RESOURCE_DATA_CLASS = "cubism.editor-model.resource-data.class";
    static final String RESOURCE_DATA_RESOURCE_REF = "cubism.editor-model.resource-data.resource-ref";
    static final String RESOURCE_REF_SRC_FILE = "cubism.editor-model.resource-ref.src-file";
    static final String RESOURCE_REF_IS_VALID = "cubism.editor-model.resource-ref.is-valid";
    static final String RESOURCE_REF_IS_AVAILABLE = "cubism.editor-model.resource-ref.is-available";
    static final String RESOURCE_REF_RELOAD = "cubism.editor-model.resource-ref.reload";
    static final String RESOURCE_FILE_CLASS = "cubism.editor-model.resource-file.class";
    static final String RESOURCE_FILE_SET_SRC_FILE = "cubism.editor-model.resource-file.set-src-file";
    static final String RESOURCE_LINKED_MODEL_CLASS = "cubism.editor-model.resource-linked-model.class";
    static final String RESOURCE_LINKED_MODEL_CREATE = "cubism.editor-model.resource-linked-model.create";
    static final String RESOURCE_LINKED_MODEL_RELOAD = "cubism.editor-model.resource-linked-model.reload";
    static final String RESOURCE_RELOAD_CONTEXT_COMPANION = "cubism.editor-model.resource-reload-context.companion";
    static final String RESOURCE_RELOAD_CONTEXT_CREATE = "cubism.editor-model.resource-reload-context.create";
    static final String TRACK_MODEL_RESOURCE_REF = "cubism.editor-model.track-model.resource-ref";
    static final String TRACK_MODEL_RESET_MODEL = "cubism.editor-model.track-model.reset-model";
    static final String SCENE_DOCUMENT_UPDATE_MODIFIED = "cubism.editor-model.scene-document.update-modified";
    static final String SCENE_DOCUMENT_RESET_ALL_VIEW_CONTEXT =
            "cubism.editor-model.scene-document.reset-all-view-context";

    private static final Set<String> REQUIRED_REPLACEMENT_ALIASES = Set.of(
            ANIMATION_RESOURCE_MANAGER,
            RESOURCE_MANAGER_CLASS,
            RESOURCE_MANAGER_ROOT_GROUP,
            RESOURCE_MANAGER_GET_RESOURCE_FOR,
            RESOURCE_MANAGER_UPDATE_MAP,
            RESOURCE_GROUP_CLASS,
            RESOURCE_GROUP_CHILDREN,
            RESOURCE_GROUP_ADD_ENTRY,
            RESOURCE_GROUP_ADD_REF,
            RESOURCE_GROUP_REMOVE_ENTRY,
            RESOURCE_DATA_CLASS,
            RESOURCE_DATA_RESOURCE_REF,
            RESOURCE_REF_SRC_FILE,
            RESOURCE_REF_RELOAD,
            RESOURCE_FILE_CLASS,
            RESOURCE_FILE_SET_SRC_FILE,
            RESOURCE_LINKED_MODEL_CLASS,
            RESOURCE_LINKED_MODEL_CREATE,
            RESOURCE_LINKED_MODEL_RELOAD,
            RESOURCE_RELOAD_CONTEXT_COMPANION,
            RESOURCE_RELOAD_CONTEXT_CREATE,
            TRACK_MODEL_RESOURCE_REF,
            TRACK_MODEL_RESET_MODEL);

    private static final Set<String> REQUIRED_RELINK_ALIASES = Set.of(
            ANIMATION_RESOURCE_MANAGER,
            RESOURCE_MANAGER_CLASS,
            RESOURCE_MANAGER_UPDATE_MAP,
            RESOURCE_REF_SRC_FILE,
            RESOURCE_REF_RELOAD,
            RESOURCE_FILE_CLASS,
            RESOURCE_FILE_SET_SRC_FILE,
            RESOURCE_LINKED_MODEL_CLASS,
            RESOURCE_LINKED_MODEL_RELOAD,
            RESOURCE_RELOAD_CONTEXT_COMPANION,
            RESOURCE_RELOAD_CONTEXT_CREATE);

    private static final byte[] CAFF_MAGIC = {'C', 'A', 'F', 'F'};
    private static final long MIN_CAFF_HEADER_BYTES = 58L;
    private static final String CMO3_EXTENSION = ".cmo3";
    private static final int APPEND_INDEX = -1;
    private static final String RELINK_UNDO_LABEL = "Turboism: Relink Animation Resource";
    private static final String REPLACE_MODEL_UNDO_LABEL = "Turboism: Replace Track Model";
    private static final String RELINK_COMMIT_DISPATCH_LABEL = "Cubism animation resource relink";
    private static final String REPLACE_MODEL_COMMIT_DISPATCH_LABEL = "Cubism animation track model replace";
    private static final String STANDALONE_IDENTITY = "animation-model-replacement";
    private static final Object STANDALONE_SUBJECT = new Object();

    private static final Set<String> OFF_EDT_PRELOAD_FALLBACK_VERSIONS = ConcurrentHashMap.newKeySet();
    private static final Map<Object, FileFingerprint> LOADED_FINGERPRINTS =
            Collections.synchronizedMap(new WeakHashMap<>());

    /**
     * Immutable file fingerprint captured off-EDT to detect whether an already-loaded
     * {@code .cmo3} resource still matches the target file on disk.
     *
     * @param normalizedPath absolute normalized file path
     * @param size file size in bytes
     * @param lastModifiedMillis last modification timestamp in epoch milliseconds
     */
    public record FileFingerprint(Path normalizedPath, long size, long lastModifiedMillis) {
        public FileFingerprint {
            Objects.requireNonNull(normalizedPath, "normalizedPath");
        }
    }

    /**
     * Prevalidated {@code .cmo3} file and its off-EDT fingerprint ready for staged model
     * replacement or resource relinking.
     *
     * @param file replacement {@code .cmo3} file
     * @param fingerprint off-EDT file fingerprint
     */
    public record PreparedCmo3File(File file, FileFingerprint fingerprint) {
        public PreparedCmo3File {
            Objects.requireNonNull(file, "file");
            Objects.requireNonNull(fingerprint, "fingerprint");
        }
    }

    @FunctionalInterface
    interface PreloadFallbackHandler {
        void onOffEdtPreloadFallback(String cubismVersion, RuntimeException failure);
    }

    private record PreparedModelReplacement(Object preloadedRef, FileFingerprint fingerprint) {
        static PreparedModelReplacement preloaded(final Object preloadedRef, final FileFingerprint fingerprint) {
            return new PreparedModelReplacement(preloadedRef, fingerprint);
        }

        static PreparedModelReplacement deferredToEdt(final FileFingerprint fingerprint) {
            return new PreparedModelReplacement(null, fingerprint);
        }
    }

    private record PreparedRelinkContext(Object prewarmedReloadContext, FileFingerprint fingerprint) {}

    private final EditorTimelineAccessCore core;
    private final VerifiedMemberResolver resolver;
    private final AnimationResourceLifecycleEvents lifecycleEvents;
    private final PreloadFallbackHandler preloadFallbackHandler;
    private final boolean ownsCore;

    EditorAnimationModelReplacementService(final EditorTimelineAccessCore core) {
        this(core, null, false, null);
    }

    EditorAnimationModelReplacementService(
            final EditorTimelineAccessCore core, final AnimationResourceLifecycleEvents lifecycleEvents) {
        this(core, lifecycleEvents, false, null);
    }

    EditorAnimationModelReplacementService(
            final EditorTimelineAccessCore core,
            final AnimationResourceLifecycleEvents lifecycleEvents,
            final PreloadFallbackHandler preloadFallbackHandler) {
        this(core, lifecycleEvents, false, preloadFallbackHandler);
    }

    private EditorAnimationModelReplacementService(
            final EditorTimelineAccessCore core,
            final AnimationResourceLifecycleEvents lifecycleEvents,
            final boolean ownsCore,
            final PreloadFallbackHandler preloadFallbackHandler) {
        this.core = Objects.requireNonNull(core, "core");
        this.resolver = core.resolver;
        this.lifecycleEvents = lifecycleEvents;
        this.ownsCore = ownsCore;
        this.preloadFallbackHandler = preloadFallbackHandler != null
                ? preloadFallbackHandler
                : EditorAnimationModelReplacementService::recordOffEdtPreloadFallbackVersion;
    }

    /**
     * Creates a replacement service backed by the given verified {@code editor-model} resolver for
     * callers outside the timeline projection that do not participate in an ambient authoring
     * coordinator.
     *
     * @param editorModelResolver verified {@code editor-model} member resolver
     */
    public EditorAnimationModelReplacementService(final VerifiedMemberResolver editorModelResolver) {
        this(editorModelResolver, null, null);
    }

    /**
     * Creates a replacement service backed by the given verified {@code editor-model} resolver and
     * active {@link EditorAuthoringTransactionCoordinator} so standalone file commands honor
     * {@code requireNoAmbientTransaction(...)} and refuse to open a detached nested edit while an
     * ambient authoring transaction is active.
     *
     * @param editorModelResolver verified {@code editor-model} member resolver
     * @param authoringCoordinator active session authoring transaction coordinator, or {@code null}
     *     when running outside a coordinated authoring session
     */
    public EditorAnimationModelReplacementService(
            final VerifiedMemberResolver editorModelResolver,
            final EditorAuthoringTransactionCoordinator authoringCoordinator) {
        this(editorModelResolver, authoringCoordinator, null);
    }

    /**
     * Creates a replacement service backed by the given verified {@code editor-model} resolver,
     * active {@link EditorAuthoringTransactionCoordinator}, and session-bound
     * {@link AnimationResourceLifecycleEvents} publisher.
     *
     * @param editorModelResolver verified {@code editor-model} member resolver
     * @param authoringCoordinator active session authoring transaction coordinator, or {@code null}
     *     when running outside a coordinated authoring session
     * @param lifecycleEvents session-bound animation-resource lifecycle publisher, or {@code null}
     *     when running without a session event bus
     */
    public EditorAnimationModelReplacementService(
            final VerifiedMemberResolver editorModelResolver,
            final EditorAuthoringTransactionCoordinator authoringCoordinator,
            final AnimationResourceLifecycleEvents lifecycleEvents) {
        this(
                new EditorTimelineAccessCore(
                        Objects.requireNonNull(editorModelResolver, "editorModelResolver"),
                        (id, model) -> {},
                        STANDALONE_IDENTITY,
                        STANDALONE_SUBJECT,
                        authoringCoordinator),
                lifecycleEvents,
                true,
                null);
    }

    /**
     * Releases any prebound timeline handles owned by a standalone replacement service instance.
     * Instances sharing an externally owned {@link EditorTimelineAccessCore} leave the shared core
     * open for its owner to close.
     */
    @Override
    public void close() {
        if (ownsCore) {
            core.close();
        }
    }

    /**
     * Returns whether {@code editorModelResolver} carries every 21/21 verified alias needed to run
     * transactional {@code REPLACE_MODEL} with resource-manager registration and real reload.
     * The 5.2.00+ {@code resetAllViewContext()} selector is intentionally optional.
     *
     * @param editorModelResolver verified {@code editor-model} member resolver to inspect
     * @return {@code true} when all required replacement and undo-envelope aliases are present
     */
    public static boolean hasRequiredReplacementAliases(final VerifiedMemberResolver editorModelResolver) {
        if (editorModelResolver == null) {
            return false;
        }
        return EditorTimelineAccessCore.hasLambdaUndoEnvelopeAliases(editorModelResolver)
                && hasAll(editorModelResolver, REQUIRED_REPLACEMENT_ALIASES);
    }

    /**
     * Returns whether {@code editorModelResolver} carries every 21/21 verified alias needed to run
     * transactional {@code REPLACE_MODEL_RESOURCE} / {@code relinkResource} with real reload.
     * The 5.2.00+ {@code resetAllViewContext()} selector is intentionally optional.
     *
     * @param editorModelResolver verified {@code editor-model} member resolver to inspect
     * @return {@code true} when all required relink and undo-envelope aliases are present
     */
    public static boolean hasRequiredRelinkAliases(final VerifiedMemberResolver editorModelResolver) {
        if (editorModelResolver == null) {
            return false;
        }
        return EditorTimelineAccessCore.hasLambdaUndoEnvelopeAliases(editorModelResolver)
                && hasAll(editorModelResolver, REQUIRED_RELINK_ALIASES);
    }

    /**
     * Synchronous lightweight preflight validation for a {@code .cmo3} Cubism Archive File Format
     * ({@code CAFF}) model file. Rejects missing, empty, truncated, non-{@code .cmo3}, or
     * corrupted files before host {@code init_exe}/{@code reload(d)}/{@code resetModel} can trigger
     * the modal {@code CUB3-1255} error dialog.
     *
     * @param file path to the candidate {@code .cmo3} model file to validate
     */
    public static void validateCmo3File(final Path file) {
        prepareCmo3File(file);
    }

    /**
     * Performs lightweight off-EDT {@code .cmo3} CAFF archive validation and captures the file's
     * normalized path, byte size, and modification timestamp for downstream preload and reuse
     * checks.
     *
     * @param file path to the candidate {@code .cmo3} model file to validate
     * @return prevalidated file wrapper and captured fingerprint
     */
    public static PreparedCmo3File prepareCmo3File(final Path file) {
        if (file == null) {
            throw new IllegalArgumentException("Replacement .cmo3 model file must not be null.");
        }
        final Path fileName = file.getFileName();
        if (fileName == null || !fileName.toString().toLowerCase(Locale.ROOT).endsWith(CMO3_EXTENSION)) {
            throw new IllegalArgumentException("Replacement model file must have .cmo3 extension: " + fileName);
        }
        if (!Files.exists(file) || !Files.isRegularFile(file) || !Files.isReadable(file)) {
            throw new IllegalArgumentException(
                    "Replacement .cmo3 model file does not exist or is unreadable: " + fileName);
        }
        try {
            final long size = Files.size(file);
            if (size < MIN_CAFF_HEADER_BYTES) {
                throw new IllegalArgumentException("Replacement .cmo3 model file is empty or truncated: " + fileName);
            }
            final byte[] header = new byte[CAFF_MAGIC.length];
            try (InputStream in = Files.newInputStream(file)) {
                int offset = 0;
                while (offset < header.length) {
                    final int read = in.read(header, offset, header.length - offset);
                    if (read < 0) {
                        throw new IllegalArgumentException(
                                "Replacement .cmo3 model file has an incomplete header: " + fileName);
                    }
                    offset += read;
                }
            }
            for (int i = 0; i < CAFF_MAGIC.length; i++) {
                if (header[i] != CAFF_MAGIC[i]) {
                    throw new IllegalArgumentException(
                            "Replacement .cmo3 model file does not have a valid CAFF archive header: " + fileName);
                }
            }
            final long lastModifiedMillis = Files.getLastModifiedTime(file).toMillis();
            final FileFingerprint fingerprint =
                    new FileFingerprint(file.toAbsolutePath().normalize(), size, lastModifiedMillis);
            return new PreparedCmo3File(file.toFile(), fingerprint);
        } catch (IOException ioError) {
            throw new IllegalArgumentException("Unable to read replacement .cmo3 model file: " + fileName, ioError);
        }
    }

    static void resetOffEdtPreloadCapabilityForTests() {
        OFF_EDT_PRELOAD_FALLBACK_VERSIONS.clear();
        LOADED_FINGERPRINTS.clear();
    }

    static boolean isOffEdtPreloadFallbackRecorded(final String cubismVersion) {
        return cubismVersion != null && OFF_EDT_PRELOAD_FALLBACK_VERSIONS.contains(cubismVersion);
    }

    private static void recordOffEdtPreloadFallbackVersion(
            final String cubismVersion, final RuntimeException ignoredFailure) {
        if (cubismVersion != null && !cubismVersion.isBlank()) {
            OFF_EDT_PRELOAD_FALLBACK_VERSIONS.add(cubismVersion);
        }
    }

    /**
     * Relinks an existing file-backed animation resource in place inside one native
     * {@code ACEditMode} + {@code LambdaUndo} transaction, invoking {@code reload(d)} rather than
     * {@code fireReloadEvent()} alone.
     *
     * @param sceneDocument active animation scene document
     * @param animation host animation object owning the resource manager
     * @param resourceRef file-backed animation resource reference to relink
     * @param newFile replacement file to bind to {@code resourceRef}
     * @param requireCmo3 whether {@code newFile} must pass {@code .cmo3} CAFF header validation
     */
    public void relinkResource(
            final Object sceneDocument,
            final Object animation,
            final Object resourceRef,
            final File newFile,
            final boolean requireCmo3) {
        final AnimationResourceLifecycleEvent.Operation operation = requireCmo3
                ? AnimationResourceLifecycleEvent.Operation.REPLACE_MODEL_RESOURCE
                : AnimationResourceLifecycleEvent.Operation.RELINK_RESOURCE;
        relinkResource(sceneDocument, animation, resourceRef, newFile, requireCmo3, operation, Optional.empty());
    }

    /**
     * Relinks an existing file-backed animation resource using a prevalidated {@code .cmo3} file
     * prepared off-EDT.
     *
     * @param sceneDocument active animation scene document
     * @param animation host animation object owning the resource manager
     * @param resourceRef file-backed animation resource reference to relink
     * @param preparedFile prevalidated {@code .cmo3} file and fingerprint
     */
    public void relinkResource(
            final Object sceneDocument,
            final Object animation,
            final Object resourceRef,
            final PreparedCmo3File preparedFile) {
        Objects.requireNonNull(preparedFile, "preparedFile");
        relinkResourceInternal(
                sceneDocument,
                animation,
                resourceRef,
                preparedFile.file(),
                true,
                preparedFile,
                AnimationResourceLifecycleEvent.Operation.REPLACE_MODEL_RESOURCE,
                Optional.empty(),
                null);
    }

    void relinkResource(
            final Object sceneDocument,
            final Object animation,
            final Object resourceRef,
            final File newFile,
            final boolean requireCmo3,
            final AnimationResourceLifecycleEvent.Operation operation,
            final Optional<String> entryGuid) {
        relinkResourceInternal(
                sceneDocument, animation, resourceRef, newFile, requireCmo3, null, operation, entryGuid, null);
    }

    <T> T relinkResourceAndReadOnEdt(
            final Object sceneDocument,
            final Object animation,
            final Object resourceRef,
            final File newFile,
            final boolean requireCmo3,
            final PreparedCmo3File preValidated,
            final AnimationResourceLifecycleEvent.Operation operation,
            final Optional<String> entryGuid,
            final Supplier<T> postCommitOnEdt) {
        return relinkResourceInternal(
                sceneDocument,
                animation,
                resourceRef,
                newFile,
                requireCmo3,
                preValidated,
                operation,
                entryGuid,
                postCommitOnEdt);
    }

    private <T> T relinkResourceInternal(
            final Object sceneDocument,
            final Object animation,
            final Object resourceRef,
            final File newFile,
            final boolean requireCmo3,
            final PreparedCmo3File preValidated,
            final AnimationResourceLifecycleEvent.Operation operation,
            final Optional<String> entryGuid,
            final Supplier<T> postCommitOnEdt) {
        Objects.requireNonNull(sceneDocument, "sceneDocument");
        Objects.requireNonNull(animation, "animation");
        Objects.requireNonNull(resourceRef, "resourceRef");
        Objects.requireNonNull(newFile, "newFile");
        Objects.requireNonNull(operation, "operation");
        Objects.requireNonNull(entryGuid, "entryGuid");
        if (!core.handles().animation().resourceFileClass().isInstance(resourceRef)) {
            throw new IllegalArgumentException(
                    "Animation resource reference is not file-backed and cannot be relinked.");
        }
        final boolean isModelResource = requireCmo3
                || core.handles().animation().resourceLinkedModelClass().isInstance(resourceRef);
        final PreparedRelinkContext prepared = prepareRelinkOffEdt(newFile, isModelResource, preValidated);
        final FileFingerprint targetFingerprint = prepared.fingerprint();

        final Optional<String> targetName = AnimationResourceLifecycleEvents.nonBlankOptional(newFile.getName());
        return EditorHostThread.dispatch(RELINK_COMMIT_DISPATCH_LABEL, () -> {
            final Object resourceManager = resourceManager(animation);
            final Object rawPreviousFile =
                    core.handles().animation().resourceRefSrcFile().invoke(resourceRef);
            final File previousFile = rawPreviousFile instanceof File file ? file : null;
            AnimationResourceLifecycleEvents.vetoOrThrow(
                    lifecycleEvents, operation, entryGuid, Optional.empty(), targetName, RELINK_UNDO_LABEL);
            DeferredSemanticLifecycleScope.enterConfirmedIfPresent(() -> {
                if (lifecycleEvents != null) {
                    lifecycleEvents.before(operation, entryGuid, Optional.empty(), targetName);
                }
                boolean succeeded = false;
                try {
                    final FileFingerprint previousLoadedFingerprint = getLoadedFingerprint(resourceRef);
                    final boolean unchangedLoadedTarget =
                            isSameLoadedFingerprintAndReady(resourceRef, previousLoadedFingerprint, targetFingerprint);
                    final AtomicReference<Object> prewarmedContextRef =
                            new AtomicReference<>(prepared.prewarmedReloadContext());
                    core.writeWithLambdaUndo(
                            sceneDocument,
                            resourceManager,
                            RELINK_UNDO_LABEL,
                            () -> {
                                core.handles()
                                        .animation()
                                        .resourceFileSetSrcFile()
                                        .invoke(resourceRef, previousFile);
                                if (previousFile != null && !unchangedLoadedTarget) {
                                    if (!isAlreadyLoadedForFile(resourceRef, previousFile, previousLoadedFingerprint)) {
                                        reloadResource(resourceRef, null);
                                        updateLoadedFingerprint(resourceRef, previousLoadedFingerprint);
                                    }
                                }
                                core.handles()
                                        .animation()
                                        .resourceManagerUpdateMap()
                                        .invoke(resourceManager);
                                refreshSceneViewIfSupported(sceneDocument);
                                core.handles()
                                        .animation()
                                        .sceneDocumentUpdateModified()
                                        .invoke(sceneDocument);
                            },
                            () -> {
                                core.handles()
                                        .animation()
                                        .resourceFileSetSrcFile()
                                        .invoke(resourceRef, newFile);
                                if (!unchangedLoadedTarget
                                        && !isAlreadyLoadedForFingerprint(resourceRef, targetFingerprint)) {
                                    reloadResource(resourceRef, null);
                                    recordLoadedFingerprint(resourceRef, targetFingerprint);
                                }
                                core.handles()
                                        .animation()
                                        .resourceManagerUpdateMap()
                                        .invoke(resourceManager);
                                refreshSceneViewIfSupported(sceneDocument);
                                core.handles()
                                        .animation()
                                        .sceneDocumentUpdateModified()
                                        .invoke(sceneDocument);
                            },
                            () -> {
                                core.handles()
                                        .animation()
                                        .resourceFileSetSrcFile()
                                        .invoke(resourceRef, newFile);
                                if (!unchangedLoadedTarget) {
                                    reloadResource(resourceRef, prewarmedContextRef.getAndSet(null));
                                    recordLoadedFingerprint(resourceRef, targetFingerprint);
                                }
                                core.handles()
                                        .animation()
                                        .resourceManagerUpdateMap()
                                        .invoke(resourceManager);
                                refreshSceneViewIfSupported(sceneDocument);
                            },
                            () -> Objects.equals(
                                    newFile,
                                    core.handles()
                                            .animation()
                                            .resourceRefSrcFile()
                                            .invoke(resourceRef)));
                    if (lifecycleEvents != null) {
                        lifecycleEvents.on(operation, entryGuid, Optional.empty(), targetName);
                    }
                    succeeded = true;
                } finally {
                    if (lifecycleEvents != null) {
                        lifecycleEvents.after(operation, entryGuid, Optional.empty(), targetName, succeeded);
                    }
                }
            });
            return postCommitOnEdt != null ? postCommitOnEdt.get() : null;
        });
    }

    /**
     * Replaces the {@code CResource_Linked_Model} bound to a Live2D model track inside one native
     * {@code ACEditMode} + {@code LambdaUndo} transaction. Performs off-EDT {@code .cmo3}
     * prevalidation, fingerprinting, and unmounted resource preloading (with automatic EDT fallback
     * if the host rejects off-EDT preloading), then atomically registers or reuses the resource in
     * {@code CResourceManager}, switches the track reference, and refreshes maps and views once on
     * the EDT.
     *
     * @param sceneDocument active animation scene document
     * @param animation host animation object owning the resource manager
     * @param modelTrack host Live2D model track whose linked model resource is replaced
     * @param newFile replacement {@code .cmo3} model file
     */
    public void replaceModelOnTrack(
            final Object sceneDocument, final Object animation, final Object modelTrack, final File newFile) {
        Objects.requireNonNull(newFile, "newFile");
        replaceModelOnTrack(sceneDocument, animation, modelTrack, prepareCmo3File(newFile.toPath()));
    }

    /**
     * Replaces the {@code CResource_Linked_Model} bound to a Live2D model track using a
     * prevalidated {@code .cmo3} file prepared off-EDT.
     *
     * @param sceneDocument active animation scene document
     * @param animation host animation object owning the resource manager
     * @param modelTrack host Live2D model track whose linked model resource is replaced
     * @param preparedFile prevalidated {@code .cmo3} file and fingerprint
     */
    public void replaceModelOnTrack(
            final Object sceneDocument,
            final Object animation,
            final Object modelTrack,
            final PreparedCmo3File preparedFile) {
        Objects.requireNonNull(sceneDocument, "sceneDocument");
        Objects.requireNonNull(animation, "animation");
        Objects.requireNonNull(modelTrack, "modelTrack");
        Objects.requireNonNull(preparedFile, "preparedFile");
        final File newFile = preparedFile.file();
        final PreparedModelReplacement prepared = prepareModelReplacementOffEdt(preparedFile);
        final FileFingerprint targetFingerprint = prepared.fingerprint();

        final AnimationResourceLifecycleEvent.Operation operation =
                AnimationResourceLifecycleEvent.Operation.REPLACE_MODEL;
        final Optional<String> targetName = AnimationResourceLifecycleEvents.nonBlankOptional(newFile.getName());
        EditorHostThread.dispatch(REPLACE_MODEL_COMMIT_DISPATCH_LABEL, () -> {
            final Object resourceManager = resourceManager(animation);
            final Object rootGroup = rootGroup(resourceManager);
            final Object previousRef =
                    core.handles().animation().trackModelResourceRef().invoke(modelTrack);
            AnimationResourceLifecycleEvents.vetoOrThrow(
                    lifecycleEvents,
                    operation,
                    Optional.empty(),
                    Optional.empty(),
                    targetName,
                    REPLACE_MODEL_UNDO_LABEL);
            DeferredSemanticLifecycleScope.enterConfirmedIfPresent(() -> {
                if (lifecycleEvents != null) {
                    lifecycleEvents.before(operation, Optional.empty(), Optional.empty(), targetName);
                }
                boolean succeeded = false;
                try {
                    final Object existing = core.handles()
                            .animation()
                            .resourceManagerGetResourceFor()
                            .invoke(resourceManager, newFile);
                    final boolean createdNew;
                    final boolean preloadedForTarget;
                    final Object targetRef;
                    if (existing != null
                            && core.handles()
                                    .animation()
                                    .resourceLinkedModelClass()
                                    .isInstance(existing)) {
                        targetRef = existing;
                        createdNew = false;
                        preloadedForTarget = false;
                    } else if (prepared.preloadedRef() != null) {
                        targetRef = prepared.preloadedRef();
                        createdNew = true;
                        preloadedForTarget = true;
                    } else {
                        targetRef = core.handles()
                                .animation()
                                .newResourceLinkedModelCreate()
                                .construct(newFile);
                        if (targetRef == null) {
                            throw new IllegalStateException(
                                    "Failed to construct linked model resource for: " + newFile.getName());
                        }
                        createdNew = true;
                        preloadedForTarget = false;
                    }
                    final AtomicReference<Object> createdEntryRef = new AtomicReference<>();

                    core.writeWithLambdaUndo(
                            sceneDocument,
                            resourceManager,
                            REPLACE_MODEL_UNDO_LABEL,
                            () -> {
                                if (previousRef != null
                                        && core.handles()
                                                        .animation()
                                                        .trackModelResourceRef()
                                                        .invoke(modelTrack)
                                                != previousRef) {
                                    core.handles()
                                            .animation()
                                            .trackModelResetModel()
                                            .invoke(modelTrack, previousRef);
                                }
                                final Object createdEntry = createdEntryRef.get();
                                if (createdNew
                                        && createdEntry != null
                                        && groupChildren(rootGroup).contains(createdEntry)) {
                                    core.handles()
                                            .animation()
                                            .resourceGroupRemoveEntry()
                                            .invoke(rootGroup, createdEntry);
                                }
                                core.handles()
                                        .animation()
                                        .resourceManagerUpdateMap()
                                        .invoke(resourceManager);
                                refreshSceneViewIfSupported(sceneDocument);
                                core.handles()
                                        .animation()
                                        .sceneDocumentUpdateModified()
                                        .invoke(sceneDocument);
                            },
                            () -> {
                                if (createdNew) {
                                    final Object createdEntry = createdEntryRef.get();
                                    if (createdEntry != null
                                            && !groupChildren(rootGroup).contains(createdEntry)) {
                                        core.handles()
                                                .animation()
                                                .resourceGroupAddEntry()
                                                .invoke(rootGroup, createdEntry, APPEND_INDEX);
                                    } else if (createdEntry == null) {
                                        core.handles()
                                                .animation()
                                                .resourceGroupAddRef()
                                                .invoke(rootGroup, targetRef, APPEND_INDEX);
                                        createdEntryRef.set(findEntryForResourceRef(rootGroup, targetRef));
                                    }
                                }
                                core.handles()
                                        .animation()
                                        .trackModelResetModel()
                                        .invoke(modelTrack, targetRef);
                                if (!isResourceReadyAndUnchanged(targetRef, targetFingerprint)) {
                                    reloadResource(targetRef, null);
                                    recordLoadedFingerprint(targetRef, targetFingerprint);
                                }
                                core.handles()
                                        .animation()
                                        .resourceManagerUpdateMap()
                                        .invoke(resourceManager);
                                refreshSceneViewIfSupported(sceneDocument);
                                core.handles()
                                        .animation()
                                        .sceneDocumentUpdateModified()
                                        .invoke(sceneDocument);
                            },
                            () -> {
                                if (createdNew) {
                                    core.handles()
                                            .animation()
                                            .resourceGroupAddRef()
                                            .invoke(rootGroup, targetRef, APPEND_INDEX);
                                    createdEntryRef.set(findEntryForResourceRef(rootGroup, targetRef));
                                }
                                core.handles()
                                        .animation()
                                        .trackModelResetModel()
                                        .invoke(modelTrack, targetRef);
                                if (preloadedForTarget) {
                                    recordLoadedFingerprint(targetRef, targetFingerprint);
                                } else if (!createdNew && isResourceReadyAndUnchanged(targetRef, targetFingerprint)) {
                                    recordLoadedFingerprint(targetRef, targetFingerprint);
                                } else {
                                    reloadResource(targetRef, null);
                                    recordLoadedFingerprint(targetRef, targetFingerprint);
                                }
                                core.handles()
                                        .animation()
                                        .resourceManagerUpdateMap()
                                        .invoke(resourceManager);
                                refreshSceneViewIfSupported(sceneDocument);
                            },
                            () -> core.handles()
                                            .animation()
                                            .trackModelResourceRef()
                                            .invoke(modelTrack)
                                    == targetRef);
                    if (lifecycleEvents != null) {
                        lifecycleEvents.on(operation, Optional.empty(), Optional.empty(), targetName);
                    }
                    succeeded = true;
                } finally {
                    if (lifecycleEvents != null) {
                        lifecycleEvents.after(operation, Optional.empty(), Optional.empty(), targetName, succeeded);
                    }
                }
            });
            return null;
        });
    }

    private PreparedModelReplacement prepareModelReplacementOffEdt(final PreparedCmo3File preparedFile) {
        final FileFingerprint fingerprint = preparedFile.fingerprint();
        if (EditorHostThread.isCurrent() || !isOffEdtPreloadAllowed()) {
            return PreparedModelReplacement.deferredToEdt(fingerprint);
        }
        try {
            final Object candidate =
                    core.handles().animation().newResourceLinkedModelCreate().construct(preparedFile.file());
            if (candidate == null) {
                return PreparedModelReplacement.deferredToEdt(fingerprint);
            }
            reloadResource(candidate, null);
            return PreparedModelReplacement.preloaded(candidate, fingerprint);
        } catch (VerifiedAccessException accessFailure) {
            if (accessFailure.failureKind() == VerifiedAccessException.FailureKind.RESOLUTION) {
                throw accessFailure;
            }
            notifyOffEdtPreloadFallback(accessFailure);
            return PreparedModelReplacement.deferredToEdt(fingerprint);
        } catch (RuntimeException failure) {
            notifyOffEdtPreloadFallback(failure);
            return PreparedModelReplacement.deferredToEdt(fingerprint);
        }
    }

    private PreparedRelinkContext prepareRelinkOffEdt(
            final File newFile, final boolean isModelResource, final PreparedCmo3File preValidated) {
        final FileFingerprint fingerprint;
        if (isModelResource) {
            final PreparedCmo3File validated = preValidated != null ? preValidated : prepareCmo3File(newFile.toPath());
            fingerprint = validated.fingerprint();
        } else {
            final Path path = newFile.toPath();
            if (!Files.exists(path)) {
                throw new IllegalArgumentException("Replacement resource file does not exist: " + newFile.getName());
            }
            fingerprint = captureFingerprintQuietly(path);
        }
        if (EditorHostThread.isCurrent() || !isOffEdtPreloadAllowed()) {
            return new PreparedRelinkContext(null, fingerprint);
        }
        try {
            return new PreparedRelinkContext(createReloadContext(), fingerprint);
        } catch (VerifiedAccessException accessFailure) {
            if (accessFailure.failureKind() == VerifiedAccessException.FailureKind.RESOLUTION) {
                throw accessFailure;
            }
            notifyOffEdtPreloadFallback(accessFailure);
            return new PreparedRelinkContext(null, fingerprint);
        } catch (RuntimeException failure) {
            notifyOffEdtPreloadFallback(failure);
            return new PreparedRelinkContext(null, fingerprint);
        }
    }

    private boolean isOffEdtPreloadAllowed() {
        final String version = resolver.cubismVersion();
        return version == null || !OFF_EDT_PRELOAD_FALLBACK_VERSIONS.contains(version);
    }

    private void notifyOffEdtPreloadFallback(final RuntimeException failure) {
        final String version = resolver.cubismVersion();
        recordOffEdtPreloadFallbackVersion(version, failure);
        preloadFallbackHandler.onOffEdtPreloadFallback(version, failure);
    }

    private boolean isResourceReadyAndUnchanged(final Object resourceRef, final FileFingerprint targetFingerprint) {
        if (resourceRef == null || targetFingerprint == null || !isResourceValidAndAvailable(resourceRef)) {
            return false;
        }
        final Object rawSrcFile =
                core.handles().animation().resourceRefSrcFile().invoke(resourceRef);
        if (!(rawSrcFile instanceof File srcFile)) {
            return false;
        }
        if (!srcFile.toPath().toAbsolutePath().normalize().equals(targetFingerprint.normalizedPath())) {
            return false;
        }
        final FileFingerprint cached = getLoadedFingerprint(resourceRef);
        return cached == null || cached.equals(targetFingerprint);
    }

    private boolean isSameLoadedFingerprintAndReady(
            final Object resourceRef,
            final FileFingerprint previousLoadedFingerprint,
            final FileFingerprint targetFingerprint) {
        return previousLoadedFingerprint != null
                && targetFingerprint != null
                && previousLoadedFingerprint.equals(targetFingerprint)
                && isResourceValidAndAvailable(resourceRef);
    }

    private boolean isAlreadyLoadedForFile(
            final Object resourceRef, final File expectedFile, final FileFingerprint expectedFingerprint) {
        if (expectedFile == null || expectedFingerprint == null || !isResourceValidAndAvailable(resourceRef)) {
            return false;
        }
        final FileFingerprint currentLoaded = getLoadedFingerprint(resourceRef);
        return currentLoaded != null && currentLoaded.equals(expectedFingerprint);
    }

    private boolean isAlreadyLoadedForFingerprint(final Object resourceRef, final FileFingerprint targetFingerprint) {
        if (targetFingerprint == null || !isResourceValidAndAvailable(resourceRef)) {
            return false;
        }
        final FileFingerprint currentLoaded = getLoadedFingerprint(resourceRef);
        return currentLoaded != null && currentLoaded.equals(targetFingerprint);
    }

    private boolean isResourceValidAndAvailable(final Object resourceRef) {
        if (!resolver.hasAlias(RESOURCE_REF_IS_VALID) || !resolver.hasAlias(RESOURCE_REF_IS_AVAILABLE)) {
            return false;
        }
        final Object valid = core.handles().animation().resourceRefIsValid().invoke(resourceRef);
        if (!Boolean.TRUE.equals(valid)) {
            return false;
        }
        final Object available =
                core.handles().animation().resourceRefIsAvailable().invoke(resourceRef);
        return Boolean.TRUE.equals(available);
    }

    private static FileFingerprint captureFingerprintQuietly(final Path path) {
        try {
            return new FileFingerprint(
                    path.toAbsolutePath().normalize(),
                    Files.size(path),
                    Files.getLastModifiedTime(path).toMillis());
        } catch (IOException ignored) {
            return null;
        }
    }

    private static FileFingerprint getLoadedFingerprint(final Object resourceRef) {
        if (resourceRef == null) {
            return null;
        }
        return LOADED_FINGERPRINTS.get(resourceRef);
    }

    private static void recordLoadedFingerprint(final Object resourceRef, final FileFingerprint fingerprint) {
        if (resourceRef != null && fingerprint != null) {
            LOADED_FINGERPRINTS.put(resourceRef, fingerprint);
        }
    }

    private static void updateLoadedFingerprint(final Object resourceRef, final FileFingerprint fingerprint) {
        if (resourceRef == null) {
            return;
        }
        if (fingerprint != null) {
            LOADED_FINGERPRINTS.put(resourceRef, fingerprint);
        } else {
            LOADED_FINGERPRINTS.remove(resourceRef);
        }
    }

    private void reloadResource(final Object resourceRef, final Object prewarmedContext) {
        final Object context = prewarmedContext != null ? prewarmedContext : createReloadContext();
        if (core.handles().animation().resourceLinkedModelClass().isInstance(resourceRef)) {
            core.handles().animation().resourceLinkedModelReload().invoke(resourceRef, context);
        } else {
            core.handles().animation().resourceRefReload().invoke(resourceRef, context);
        }
    }

    private Object createReloadContext() {
        final Object companion = core.handles()
                .animation()
                .resourceReloadContextCompanionStaticField()
                .readStatic();
        if (companion == null) {
            throw new IllegalStateException("Cubism resource reload context companion is unavailable.");
        }
        final Object context =
                core.handles().animation().resourceReloadContextCreate().invoke(companion);
        if (context == null) {
            throw new IllegalStateException("Cubism resource reload context creation returned null.");
        }
        return context;
    }

    private void refreshSceneViewIfSupported(final Object sceneDocument) {
        if (resolver.hasAlias(SCENE_DOCUMENT_RESET_ALL_VIEW_CONTEXT)) {
            core.handles().animation().sceneDocumentResetAllViewContext().invoke(sceneDocument);
        }
    }

    private Object resourceManager(final Object animation) {
        final Object manager =
                core.handles().animation().animationResourceManager().invoke(animation);
        core.requireInstance(RESOURCE_MANAGER_CLASS, manager, "Editor animation resource manager is unavailable.");
        return manager;
    }

    private Object rootGroup(final Object resourceManager) {
        final Object root =
                core.handles().animation().resourceManagerRootGroup().invoke(resourceManager);
        core.requireInstance(RESOURCE_GROUP_CLASS, root, "Editor animation resource root group is unavailable.");
        return root;
    }

    private List<?> groupChildren(final Object group) {
        return core.list(
                core.handles().animation().resourceGroupChildren().invoke(group),
                "Editor animation resource group children");
    }

    private Object findEntryForResourceRef(final Object rootGroup, final Object resourceRef) {
        final List<?> children = groupChildren(rootGroup);
        for (int i = children.size() - 1; i >= 0; i--) {
            final Object child = children.get(i);
            if (child != null && core.handles().animation().resourceDataClass().isInstance(child)) {
                final Object ref =
                        core.handles().animation().resourceDataResourceRef().invoke(child);
                if (ref == resourceRef) {
                    return child;
                }
            }
        }
        return null;
    }

    private static boolean hasAll(final VerifiedMemberResolver resolver, final Set<String> aliases) {
        for (final String alias : aliases) {
            if (!resolver.hasAlias(alias)) {
                return false;
            }
        }
        return true;
    }
}
