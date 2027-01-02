package dev.turboism.adapter.cubism.command;

import static dev.turboism.adapter.cubism.command.VerifiedEditorFileCommandOperations.*;

import dev.turboism.adapter.cubism.command.batch.BatchSceneExportPlanner;
import dev.turboism.adapter.cubism.command.batch.GeneratedBatchSceneExportCallSites;
import dev.turboism.adapter.cubism.command.motion.MotionExportNativeContract;
import dev.turboism.adapter.cubism.editor.timeline.AnimationResourceVetoedException;
import dev.turboism.adapter.cubism.editor.timeline.EditorAnimationModelReplacementService;
import dev.turboism.adapter.cubism.editor.transaction.EditorAmbientTransactionRejection;
import dev.turboism.core.io.AtomicMoves;
import dev.turboism.mapping.verification.StaticSelector;
import dev.turboism.mapping.verification.VerifiedAccessException;
import dev.turboism.mapping.verification.VerifiedMemberResolver;
import dev.turboism.sdk.cubism.command.EditorCommandResult;
import dev.turboism.sdk.cubism.command.EditorModelTrackSelectionOptions;
import dev.turboism.sdk.cubism.command.EditorModelTrackTarget;
import dev.turboism.sdk.cubism.command.EditorMotionExportOptions;
import dev.turboism.sdk.cubism.command.EditorMotionImportOptions;
import dev.turboism.sdk.cubism.command.EditorOverwritePolicy;
import dev.turboism.sdk.cubism.command.MtnMotionNormalizer;
import dev.turboism.ui.host.EdtDispatch;
import java.io.File;
import java.io.IOException;
import java.io.Reader;
import java.io.StringReader;
import java.lang.reflect.Proxy;
import java.nio.charset.StandardCharsets;
import java.nio.file.FileAlreadyExistsException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.util.ArrayList;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicReference;

/**
 * Headless runtime operations for the typed {@link dev.turboism.sdk.cubism.command.EditorFileCommand}
 * entries. Every entry enforces {@link EditorFileUsePointGuard}, matches {@code UserFileMode},
 * validates active document state, and resolves verified native selectors before mutating or writing.
 */
final class VerifiedMotionCommandExecutor implements AutoCloseable {

    static final String REPLACE_MODEL_HOST_RESOLVE_LABEL = "Cubism animation replace model host lookup";
    static final String REPLACE_MODEL_RESOURCE_HOST_RESOLVE_LABEL =
            "Cubism animation replace model resource host lookup";
    static final String MOTION_EXPORT_HOST_LABEL = "Cubism motion export host serialize";
    static final String MOTION_BATCH_PLAN_LABEL = "Cubism motion batch export plan";
    static final String MOTION_BATCH_SCENE_LABEL = "Cubism motion batch export scene";

    private record ReplaceModelHostTarget(Object sceneDoc, Object animation, Object targetObject) {}

    private final VerifiedEditorFileCommandOperations ops;
    private final Map<VerifiedMemberResolver, GeneratedBatchSceneExportCallSites> batchExportCallSitesByResolver =
            new IdentityHashMap<>();

    VerifiedMotionCommandExecutor(final VerifiedEditorFileCommandOperations ops) {
        this.ops = ops;
    }

    synchronized GeneratedBatchSceneExportCallSites batchExportCallSites(final VerifiedMemberResolver targetResolver) {
        return batchExportCallSitesByResolver.computeIfAbsent(
                Objects.requireNonNull(targetResolver, "resolver"), GeneratedBatchSceneExportCallSites::bind);
    }

    @Override
    public synchronized void close() {
        RuntimeException first = null;
        final List<AutoCloseable> toClose = new ArrayList<>(batchExportCallSitesByResolver.values());
        batchExportCallSitesByResolver.clear();
        for (final AutoCloseable item : toClose) {
            try {
                item.close();
            } catch (Exception failure) {
                final RuntimeException re =
                        failure instanceof RuntimeException r ? r : new IllegalStateException(failure);
                if (first == null) first = re;
                else first.addSuppressed(re);
            }
        }
        if (first != null) throw first;
    }

    EditorCommandResult exportMotion(final ResolvedEditorFileCommand command) {
        if (!ops.admit(command)) return rejected(command);
        final EditorMotionExportOptions motionOptions;
        if (command.options().isPresent()) {
            if (!(command.options().get() instanceof EditorMotionExportOptions explicit)) {
                return rejected(command);
            }
            motionOptions = explicit;
        } else {
            motionOptions = EditorMotionExportOptions.defaults();
        }
        if (motionOptions.sceneScope().isMultiScene()) {
            return exportMotionBatch(command, motionOptions);
        }
        if (!ops.sceneContext.hasSceneAnimationAliases()
                || !ops.hasAll(
                        ANIMATION_CURRENT_SCENE,
                        SCENE_ALL_TRACKS,
                        TRACK_MOTION_EXPORTABLE,
                        MOTION_EXPORTER_CREATE,
                        MOTION_EXPORT_JSON)) {
            return unavailable(command);
        }
        final MotionSerializationResult serialized = EdtDispatch.call(MOTION_EXPORT_HOST_LABEL, () -> {
            final Object sceneDoc = ops.activeSceneDocument();
            if (sceneDoc == null) {
                return MotionSerializationResult.invalid();
            }
            final Object modelTrack = ops.resolveMotionExportableTrack(motionOptions.targetTrack());
            if (modelTrack == null) {
                return MotionSerializationResult.invalid();
            }
            final String json = exportMotionJsonOnEdt(sceneDoc, modelTrack, motionOptions);
            if (json == null || json.isBlank()) {
                return MotionSerializationResult.failed();
            }
            return MotionSerializationResult.ok(json);
        });
        if (serialized.invalidState()) return invalidState(command);
        if (serialized.json() == null) return failed(command);
        return VerifiedSnapshotCommandExecutor.writeUtf8(command, serialized.json());
    }

    static boolean hasBatchSceneExportAliases(final VerifiedEditorFileCommandOperations ops) {
        return ops.sceneContext.hasSceneContentAliases()
                && ops.hasAll(
                        ANIMATION_CONTENT_SCENE_DOCS,
                        BatchSceneExportPlanner.SCENE_DOC_SCENE_SOURCE,
                        BatchSceneExportPlanner.SCENE_SOURCE_IS_EXPORT_MOTION_FILE,
                        SCENE_SOURCE_SCENE_NAME,
                        SCENE_SOURCE_GUID,
                        FILE_GUID_VALUE);
    }

    static BatchSceneExportPlanner.PlanOutcome planBatchSceneExport(
            final VerifiedEditorFileCommandOperations ops,
            final ResolvedEditorFileCommand command,
            final dev.turboism.sdk.cubism.command.export.EditorSceneExportScope scope,
            final String fileExtension) {
        return BatchSceneExportPlanner.resolveTargets(
                command.bundleScoped(),
                command.file(),
                scope,
                fileExtension,
                () -> {
                    final Object activeDoc = ops.activeSceneDocument();
                    if (activeDoc == null) return List.of();
                    return BatchSceneExportPlanner.enumerateScenes(
                            ops.motions.batchExportCallSites(ops.resolver),
                            ops.sceneContext.animationContent(activeDoc));
                },
                (root, path) -> EditorFileUsePointGuard.admitBundleWrite(root, path, command.overwritePolicy())
                        .allowed());
    }

    static EditorCommandResult mapPlanFailure(
            final ResolvedEditorFileCommand command, final BatchSceneExportPlanner.OutcomeStatus status) {
        return switch (status) {
            case REJECTED -> rejected(command);
            case INVALID_STATE -> invalidState(command);
            case FAILED -> failed(command);
            case OK -> executed(command);
        };
    }

    static Object resolveTrackByClassInScene(
            final VerifiedEditorFileCommandOperations ops,
            final Object scene,
            final String trackClassAlias,
            final dev.turboism.sdk.cubism.command.EditorModelTrackTarget target) {
        if (scene == null) return null;
        final Object rawTracks =
                ops.callSites(ops.resolver).fileSceneAllTracks().invoke(scene);
        if (!(rawTracks instanceof List<?> tracks)) return null;
        final GeneratedCommandCallSites sites = ops.callSites(ops.resolver);
        final var trackClassCheck = TRACK_MOTION_EXPORTABLE.equals(trackClassAlias)
                ? sites.fileTrackMotionExportableClass()
                : sites.fileTrackLive2dModelClass();
        final List<Object> modelTracks = new ArrayList<>();
        for (Object track : tracks) {
            if (track != null && trackClassCheck.isInstance(track)) {
                modelTracks.add(track);
            }
        }
        if (modelTracks.isEmpty()) return null;
        if (target == null || (target.trackIndex().isEmpty() && target.trackId().isEmpty())) {
            return modelTracks.get(0);
        }
        if (target.trackIndex().isPresent()) {
            final int idx = target.trackIndex().getAsInt();
            return idx >= 0 && idx < modelTracks.size() ? modelTracks.get(idx) : null;
        }
        final String wanted = target.trackId().orElseThrow();
        for (Object track : modelTracks) {
            if (ops.matchesTrackId(track, wanted)) {
                return track;
            }
        }
        return null;
    }

    private EditorCommandResult exportMotionBatch(
            final ResolvedEditorFileCommand command, final EditorMotionExportOptions motionOptions) {
        if (!command.bundleScoped()) return rejected(command);
        if (!hasBatchSceneExportAliases(ops)
                || !ops.hasAll(SCENE_ALL_TRACKS, TRACK_MOTION_EXPORTABLE, MOTION_EXPORTER_CREATE, MOTION_EXPORT_JSON)) {
            return unavailable(command);
        }
        final List<StagedMotionTarget> stagedFiles = new ArrayList<>();
        try {
            if (Thread.currentThread().isInterrupted()) {
                return failed(command);
            }
            final AtomicReference<Map<Object, Boolean>> trackAvailableRef = new AtomicReference<>(Map.of());
            final BatchSceneExportPlanner.PlanOutcome plan = BatchSceneExportPlanner.resolveTargets(
                    command.bundleScoped(),
                    command.file(),
                    motionOptions.sceneScope(),
                    ".motion3.json",
                    () -> EdtDispatch.call(MOTION_BATCH_PLAN_LABEL, () -> {
                        final Object activeDoc = ops.activeSceneDocument();
                        if (activeDoc == null) {
                            return List.of();
                        }
                        final List<BatchSceneExportPlanner.SceneEntry> entries =
                                BatchSceneExportPlanner.enumerateScenes(
                                        ops.motions.batchExportCallSites(ops.resolver),
                                        ops.sceneContext.animationContent(activeDoc));
                        final Map<Object, Boolean> tracksByDoc = new IdentityHashMap<>(entries.size());
                        for (final BatchSceneExportPlanner.SceneEntry entry : entries) {
                            final boolean hasTrack = resolveTrackByClassInScene(
                                            ops,
                                            entry.sceneSource(),
                                            TRACK_MOTION_EXPORTABLE,
                                            motionOptions.targetTrack())
                                    != null;
                            tracksByDoc.put(entry.sceneDoc(), hasTrack);
                        }
                        trackAvailableRef.set(tracksByDoc);
                        return entries;
                    }),
                    (root, path) -> EditorFileUsePointGuard.admitBundleWrite(root, path, command.overwritePolicy())
                            .allowed());
            if (!plan.ok()) {
                return mapPlanFailure(command, plan.status());
            }
            final List<BatchSceneExportPlanner.PlannedScene> scenes = plan.scenes();
            final Map<Object, Boolean> trackAvailableByDoc = trackAvailableRef.get();
            for (final BatchSceneExportPlanner.PlannedScene scene : scenes) {
                if (!Boolean.TRUE.equals(trackAvailableByDoc.get(scene.sceneDoc()))) {
                    return invalidState(command);
                }
            }

            final Path bundleRoot = plan.bundleRoot();
            for (final BatchSceneExportPlanner.PlannedScene scene : scenes) {
                if (Thread.currentThread().isInterrupted()) {
                    return failed(command);
                }
                final MotionSerializationResult serialized = EdtDispatch.call(MOTION_BATCH_SCENE_LABEL, () -> {
                    if (!isSceneStillOpenOnEdt(scene.sceneDoc(), scene.sceneSource())) {
                        return MotionSerializationResult.invalid();
                    }
                    final Object modelTrack = resolveTrackByClassInScene(
                            ops, scene.sceneSource(), TRACK_MOTION_EXPORTABLE, motionOptions.targetTrack());
                    if (modelTrack == null) {
                        return MotionSerializationResult.invalid();
                    }
                    final String json = exportMotionJsonOnEdt(scene.sceneDoc(), modelTrack, motionOptions);
                    if (json == null || json.isBlank()) {
                        return MotionSerializationResult.failed();
                    }
                    return MotionSerializationResult.ok(json);
                });
                if (serialized.invalidState()) {
                    return invalidState(command);
                }
                if (serialized.json() == null) {
                    return failed(command);
                }
                if (Thread.currentThread().isInterrupted()) {
                    return failed(command);
                }
                final Path tempFile = writeStagedMotionFile(bundleRoot, serialized.json());
                stagedFiles.add(new StagedMotionTarget(tempFile, scene.outputPath()));
            }

            // Re-verify admission for every target before committing any staged file so a late
            // REJECT_EXISTING conflict leaves zero partial .motion3.json outputs behind.
            for (final StagedMotionTarget target : stagedFiles) {
                if (Thread.currentThread().isInterrupted()) {
                    return failed(command);
                }
                if (!EditorFileUsePointGuard.admitBundleWrite(
                                bundleRoot, target.outputPath(), command.overwritePolicy())
                        .allowed()) {
                    return rejected(command);
                }
            }
            for (final StagedMotionTarget target : stagedFiles) {
                if (Thread.currentThread().isInterrupted()) {
                    return failed(command);
                }
                commitStagedMotionFile(target.tempFile(), target.outputPath(), command.overwritePolicy());
            }
            return executed(command);
        } catch (FileAlreadyExistsException conflict) {
            return rejected(command);
        } catch (IOException | RuntimeException failure) {
            return failed(command);
        } finally {
            deleteStagedFilesQuietly(stagedFiles);
        }
    }

    private boolean isSceneStillOpenOnEdt(final Object targetSceneDoc, final Object targetSceneSource) {
        final Object activeDoc = ops.activeSceneDocument();
        if (activeDoc == null) {
            return false;
        }
        final Object animationContent = ops.sceneContext.animationContent(activeDoc);
        if (animationContent == null) {
            return false;
        }
        final GeneratedBatchSceneExportCallSites sites = ops.motions.batchExportCallSites(ops.resolver);
        final Object rawDocs = sites.animationContentSceneDocs().invoke(animationContent);
        if (!(rawDocs instanceof List<?> docs)) {
            return false;
        }
        for (final Object doc : docs) {
            if (doc == targetSceneDoc) {
                final Object currentSource = sites.sceneDocSceneSource().invoke(doc);
                return currentSource == targetSceneSource;
            }
        }
        return false;
    }

    private static Path writeStagedMotionFile(final Path bundleRoot, final String json) throws IOException {
        final Path tempFile = Files.createTempFile(bundleRoot, ".turboism-motion-stage-", ".tmp");
        try {
            Files.writeString(tempFile, json, StandardCharsets.UTF_8, StandardOpenOption.TRUNCATE_EXISTING);
            return tempFile;
        } catch (IOException | RuntimeException failure) {
            deleteQuietly(tempFile);
            throw failure;
        }
    }

    private static void commitStagedMotionFile(
            final Path tempFile, final Path outputPath, final EditorOverwritePolicy overwritePolicy)
            throws IOException {
        if (overwritePolicy == EditorOverwritePolicy.REJECT_EXISTING) {
            Files.move(tempFile, outputPath);
            return;
        }
        AtomicMoves.move(
                tempFile,
                outputPath,
                AtomicMoves.Atomicity.FALLBACK_NON_ATOMIC,
                AtomicMoves.ExistingTarget.REPLACE_EXISTING);
    }

    private static void deleteStagedFilesQuietly(final List<StagedMotionTarget> stagedFiles) {
        for (final StagedMotionTarget target : stagedFiles) {
            deleteQuietly(target.tempFile());
        }
    }

    private static void deleteQuietly(final Path path) {
        if (path == null) return;
        try {
            Files.deleteIfExists(path);
        } catch (IOException ignored) {
        }
    }

    private String exportMotionJsonOnEdt(
            final Object sceneDoc, final Object modelTrack, final EditorMotionExportOptions motionOptions) {
        final Object exporter =
                ops.callSites(ops.resolver).newFileMotionExporterCreate().construct();
        final Object[] args =
                MotionExportNativeContract.instance().buildInvocationArguments(sceneDoc, modelTrack, motionOptions);
        final Object rawResult =
                ops.callSites(ops.resolver).fileMotionExportJson().invoke(exporter, args);
        if (rawResult instanceof String text) {
            return text;
        }
        if (rawResult != null
                && ops.hasAll(MOTION_RESULT_SUCCESS, MOTION_RESULT_JSON)
                && ops.callSites(ops.resolver).fileMotionResultSuccessClass().isInstance(rawResult)) {
            final Object unwrapped =
                    ops.callSites(ops.resolver).fileMotionResultJson().invoke(rawResult);
            return unwrapped instanceof String text ? text : null;
        }
        return null;
    }

    EditorCommandResult importMotion(final ResolvedEditorFileCommand command) {
        if (!ops.admit(command)) return rejected(command);
        final boolean hasCallbackImporter =
                ops.hasAll(MOTION_IMPORT_CALLBACK, MOTION_IMPORT_CALLBACK_VERSION, MOTION_IMPORT_CALLBACK_ERROR);
        if (!ops.sceneContext.hasSceneAnimationAliases()
                || !ops.hasAll(
                        ANIMATION_CURRENT_SCENE,
                        SCENE_ALL_TRACKS,
                        SCENE_MOVIE_INFO,
                        MOVIE_INFO_SET_BEZIER_RESTRICTED,
                        TRACK_MOTION_EXPORTABLE,
                        MOTION_IMPORTER_INSTANCE,
                        MOTION_IMPORT_JSON,
                        MOTION_IMPORT_RESULT_DURATION,
                        MOTION_IMPORT_RESULT_BEZIER_RESTRICTED)) {
            return unavailable(command);
        }
        final Path sourcePath = command.file();
        if (sourcePath == null || !Files.isRegularFile(sourcePath)) {
            return rejected(command);
        }
        final Path fileName = sourcePath.getFileName();
        final String lowerFileName = fileName == null ? "" : fileName.toString().toLowerCase(Locale.ROOT);
        final boolean isMtn = lowerFileName.endsWith(".mtn");
        final boolean isJson = lowerFileName.endsWith(".json");
        if (!isMtn && !isJson) {
            return rejected(command);
        }
        final long fileSize;
        try {
            fileSize = Files.size(sourcePath);
        } catch (IOException failure) {
            return failed(command);
        }
        if (fileSize <= 0L || fileSize > MAX_MOTION_IMPORT_BYTES) {
            return rejected(command);
        }

        final EditorMotionImportOptions importOptions =
                command.options().orElse(null) instanceof EditorMotionImportOptions explicit
                        ? explicit
                        : EditorMotionImportOptions.defaults();
        final boolean overlayMode = !importOptions.overwriteExistingKeyframes();
        if (overlayMode && !ops.hasAll(MOTION_EXPORTER_CREATE, MOTION_EXPORT_JSON)) {
            return unavailable(command);
        }
        final EditorModelTrackTarget targetTrack = importOptions.targetTrack();

        // Phase 1 (short EDT): refuse before a worker thread spends up to MAX_MOTION_IMPORT_BYTES
        // reading, normalizing, and preflighting a source that has nowhere to land. In overlay mode,
        // also snapshot the target track's existing curves via the verified motion exporter.
        final Phase1Snapshot phase1 = EdtDispatch.call(MOTION_IMPORT_SCENE_CHECK_LABEL, () -> {
            final Object sceneDoc = ops.activeSceneDocument();
            if (sceneDoc == null) {
                return Phase1Snapshot.invalid();
            }
            final Object movieInfo = ops.activeSceneMovieInfo(sceneDoc);
            final Object modelTrack = ops.resolveMotionExportableTrack(targetTrack);
            if (movieInfo == null || modelTrack == null) {
                return Phase1Snapshot.invalid();
            }
            if (!overlayMode) {
                return Phase1Snapshot.valid(null);
            }
            final String existingJson =
                    exportMotionJsonOnEdt(sceneDoc, modelTrack, EditorMotionExportOptions.defaults());
            return Phase1Snapshot.valid(existingJson);
        });
        if (!phase1.valid()) {
            return invalidState(command);
        }

        Path temporaryMotionFile = null;
        try {
            // Phase 2 (calling worker thread): one forward read of the source feeds either the
            // .mtn normalization, overlay curve merge, or single-pass .json preflight.
            final File hostInputFile;
            if (isMtn) {
                final String mtnText = readMotionSource(sourcePath, fileSize);
                final MtnMotionNormalizer.NormalizedMotion normalized =
                        MtnMotionNormalizer.normalize(mtnText, importOptions.mtnSimplificationThreshold());
                String preparedJson = normalized.motion3Json();
                if (overlayMode) {
                    final Optional<String> mergedJson =
                            MotionJsonOverlayMerger.mergeIfExistingContent(phase1.existingMotionJson(), preparedJson);
                    if (mergedJson.isPresent()) {
                        preparedJson = mergedJson.get();
                        if (MotionJsonOverlayMerger.utf8LengthExceeds(preparedJson, MAX_MOTION_IMPORT_BYTES)) {
                            return failed(command);
                        }
                    }
                }
                temporaryMotionFile = ops.motionImportIo.writeTemporaryMotion(preparedJson);
                hostInputFile = temporaryMotionFile.toFile();
            } else if (!overlayMode) {
                final MotionJsonPreflight preflight;
                try (Reader source = ops.motionImportIo.openSource(sourcePath)) {
                    preflight = preflightMotionJson(source);
                }
                if (!preflight.validSyntax()) {
                    return failed(command);
                }
                if (!hasCallbackImporter
                        && importOptions.versionMismatchPolicy()
                                == EditorMotionImportOptions.VersionMismatchPolicy.REJECT
                        && (!preflight.hasIntegerVersion() || preflight.version() != SUPPORTED_MOTION3_VERSION)) {
                    return failed(command);
                }
                hostInputFile = sourcePath.toFile();
            } else {
                final String incomingJson = readMotionSource(sourcePath, fileSize);
                final MotionJsonPreflight preflight;
                try (Reader source = new StringReader(incomingJson)) {
                    preflight = preflightMotionJson(source);
                }
                if (!preflight.validSyntax()) {
                    return failed(command);
                }
                if (!hasCallbackImporter
                        && importOptions.versionMismatchPolicy()
                                == EditorMotionImportOptions.VersionMismatchPolicy.REJECT
                        && (!preflight.hasIntegerVersion() || preflight.version() != SUPPORTED_MOTION3_VERSION)) {
                    return failed(command);
                }
                final Optional<String> mergedJson =
                        MotionJsonOverlayMerger.mergeIfExistingContent(phase1.existingMotionJson(), incomingJson);
                if (mergedJson.isPresent()) {
                    if (MotionJsonOverlayMerger.utf8LengthExceeds(mergedJson.get(), MAX_MOTION_IMPORT_BYTES)) {
                        return failed(command);
                    }
                    temporaryMotionFile = ops.motionImportIo.writeTemporaryMotion(mergedJson.get());
                    hostInputFile = temporaryMotionFile.toFile();
                } else {
                    hostInputFile = sourcePath.toFile();
                }
            }

            // Phase 3 (short EDT): re-verify the scene and target track that the user may have
            // switched or closed while the worker prepared, then run the native import.
            return EdtDispatch.call(
                    MOTION_IMPORT_HOST_LABEL,
                    () -> importPreparedMotionOnEdt(
                            command, hostInputFile, importOptions, hasCallbackImporter, targetTrack));
        } catch (IllegalArgumentException | IOException failure) {
            return failed(command);
        } finally {
            if (temporaryMotionFile != null) {
                ops.motionImportIo.discardTemporaryMotion(temporaryMotionFile);
            }
        }
    }

    /**
     * Runs the native {@code MOTION_IMPORT_JSON} call for an already prepared source on the EDT,
     * re-validating the active scene document and target track that the worker-side preparation
     * may have outlived. Always passes {@code true} for the host Undo/UI-refresh flag and
     * synchronizes {@code AreBeziersRestricted} onto the scene's {@code CMvMovieInfo}.
     */
    private EditorCommandResult importPreparedMotionOnEdt(
            final ResolvedEditorFileCommand command,
            final File hostInputFile,
            final EditorMotionImportOptions importOptions,
            final boolean hasCallbackImporter,
            final EditorModelTrackTarget targetTrack) {
        final Object sceneDoc = ops.activeSceneDocument();
        if (sceneDoc == null) return invalidState(command);
        final Object movieInfo = ops.activeSceneMovieInfo(sceneDoc);
        final Object modelTrack = ops.resolveMotionExportableTrack(targetTrack);
        if (movieInfo == null || modelTrack == null) return invalidState(command);
        final Object importer = ops.callSites(ops.resolver)
                .fileMotionImporterInstanceStaticField()
                .readStatic();
        if (importer == null) {
            return failed(command);
        }
        final Object rawResult;
        if (hasCallbackImporter) {
            final MotionImportCallbackState callbackState = new MotionImportCallbackState(
                    importOptions.versionMismatchPolicy() == EditorMotionImportOptions.VersionMismatchPolicy.ALLOW);
            final Object callbackProxy = createMotionImportCallbackProxy(callbackState);
            rawResult = ops.callSites(ops.resolver)
                    .fileMotionImportJson()
                    .invoke(importer, modelTrack, hostInputFile, true, callbackProxy);
            if (callbackState.parseFailed || callbackState.versionRejected) {
                return failed(command);
            }
        } else {
            rawResult = ops.callSites(ops.resolver)
                    .fileMotionImportJson()
                    .invoke(importer, modelTrack, hostInputFile, true);
        }
        if (rawResult == null) {
            return failed(command);
        }
        final Object rawDuration =
                ops.callSites(ops.resolver).fileMotionImportResultDuration().invoke(rawResult);
        if (!(rawDuration instanceof Number duration) || !Double.isFinite(duration.doubleValue())) {
            return failed(command);
        }
        final GeneratedCommandMotionImportCallSites motionSites = ops.motionImportCallSites(ops.resolver);
        final Object rawBezierRestricted =
                motionSites.motionImportResultBezierRestricted().invoke(rawResult);
        if (!(rawBezierRestricted instanceof Boolean bezierRestricted)) {
            return failed(command);
        }
        motionSites.movieInfoSetBezierRestricted().invoke(movieInfo, bezierRestricted);
        return executed(command);
    }

    /** Reads one motion source as UTF-8 text, sized from the already admitted file length. */
    private String readMotionSource(final Path sourcePath, final long fileSize) throws IOException {
        final StringBuilder text = new StringBuilder((int) Math.min(fileSize, MAX_MOTION_IMPORT_BYTES));
        final char[] buffer = new char[MOTION_IMPORT_READ_CHUNK];
        try (Reader source = ops.motionImportIo.openSource(sourcePath)) {
            int read;
            while ((read = source.read(buffer)) >= 0) {
                text.append(buffer, 0, read);
            }
        }
        return text.toString();
    }

    private Object createMotionImportCallbackProxy(final MotionImportCallbackState state) {
        final StaticSelector callbackSelector = ops.resolver.verifiedSelector(MOTION_IMPORT_CALLBACK);
        final StaticSelector versionSelector = ops.resolver.verifiedSelector(MOTION_IMPORT_CALLBACK_VERSION);
        final StaticSelector errorSelector = ops.resolver.verifiedSelector(MOTION_IMPORT_CALLBACK_ERROR);
        final ClassLoader hostLoader = ops.resolver.hostClassLoader();
        final Class<?> callbackInterface;
        try {
            callbackInterface =
                    hostLoader.loadClass(callbackSelector.ownerInternalName().replace('/', '.'));
        } catch (ClassNotFoundException failure) {
            throw new IllegalStateException("Verified motion import callback interface could not be loaded", failure);
        }
        final String versionMethodName = versionSelector.memberName();
        final String errorMethodName = errorSelector.memberName();
        return Proxy.newProxyInstance(hostLoader, new Class<?>[] {callbackInterface}, (proxy, method, args) -> {
            if (method.getDeclaringClass() == Object.class) {
                return switch (method.getName()) {
                    case "toString" -> "TurboismMotionImportCallbackProxy";
                    case "hashCode" -> System.identityHashCode(proxy);
                    case "equals" -> proxy == (args == null || args.length == 0 ? null : args[0]);
                    default -> null;
                };
            }
            final int argCount = args == null ? 0 : args.length;
            if (method.getName().equals(versionMethodName) && argCount == 3) {
                state.versionMismatchObserved = true;
                if (!state.allowVersionMismatch) {
                    state.versionRejected = true;
                    return Boolean.FALSE;
                }
                return Boolean.TRUE;
            }
            if (method.getName().equals(errorMethodName) && argCount == 1) {
                state.parseFailed = true;
                return null;
            }
            return null;
        });
    }

    /**
     * Single forward pass over one {@code .motion3.json} source: validates the top-level object
     * shape and nesting bound and extracts the top-level {@code Version} integer that the mismatch
     * policy compares, so the source is read once instead of being materialized and scanned twice.
     *
     * @param source UTF-8 text stream of the candidate motion document; the caller closes it
     * @return the preflight verdict, invalid as soon as the structure breaks
     * @throws IOException when the stream cannot be decoded
     */
    static MotionJsonPreflight preflightMotionJson(final Reader source) throws IOException {
        final MotionJsonScan scan = new MotionJsonScan();
        final char[] buffer = new char[MOTION_IMPORT_READ_CHUNK];
        int read;
        while ((read = source.read(buffer)) >= 0) {
            for (int index = 0; index < read; index++) {
                if (!scan.accept(buffer[index])) {
                    return MotionJsonPreflight.invalid();
                }
            }
        }
        return scan.result();
    }

    /**
     * Fused validity and {@code Version} scan behind {@link #preflightMotionJson(Reader)}: one
     * traversal keeps the former balance/depth rules and the former top-level field lookahead that
     * used to run as a second pass over the same characters.
     */
    private static final class MotionJsonScan {
        private static final int IDLE = 0;
        private static final int AWAIT_COLON = 1;
        private static final int AWAIT_VALUE = 2;
        private static final String VERSION_FIELD = "Version";

        private final StringBuilder field = new StringBuilder(32);
        private final StringBuilder value = new StringBuilder(12);
        private int depth;
        private boolean inString;
        private boolean escaped;
        private boolean sawObjectStart;
        private boolean validSyntax = true;
        private boolean capturingField;
        private int versionState = IDLE;
        private boolean versionResolved;
        private boolean hasIntegerVersion;
        private int version;

        /**
         * Consumes one character of the source.
         *
         * @param c next character in the stream
         * @return {@code false} once the top-level structure is known to be invalid
         */
        boolean accept(final char c) {
            if (versionState != IDLE && !inString) {
                advanceVersion(c);
            }
            if (inString) {
                if (escaped) {
                    if (capturingField) field.append(c);
                    escaped = false;
                } else if (c == '\\') {
                    if (capturingField) field.append(c);
                    escaped = true;
                } else if (c == '"') {
                    inString = false;
                    closeField();
                } else if (capturingField) {
                    field.append(c);
                }
                return validSyntax;
            }
            switch (c) {
                case '"' -> {
                    inString = true;
                    capturingField = depth == 1 && !versionResolved;
                    if (capturingField) field.setLength(0);
                }
                case '{', '[' -> {
                    if (depth == 0) {
                        if (c != '{' || sawObjectStart) return invalidate();
                        sawObjectStart = true;
                    }
                    depth++;
                    if (depth > MAX_MOTION_JSON_DEPTH) return invalidate();
                }
                case '}', ']' -> {
                    depth--;
                    if (depth < 0) return invalidate();
                }
                default -> {
                    if (depth == 0 && !Character.isWhitespace(c)) return invalidate();
                }
            }
            return validSyntax;
        }

        /** @return the preflight verdict for everything consumed so far */
        MotionJsonPreflight result() {
            if (!validSyntax || inString || depth != 0 || !sawObjectStart) {
                return MotionJsonPreflight.invalid();
            }
            return hasIntegerVersion
                    ? new MotionJsonPreflight(true, true, version)
                    : new MotionJsonPreflight(true, false, 0);
        }

        private boolean invalidate() {
            validSyntax = false;
            return false;
        }

        private void closeField() {
            final boolean candidate = capturingField;
            capturingField = false;
            if (!candidate || versionResolved) return;
            if (VERSION_FIELD.contentEquals(field)) {
                versionState = AWAIT_COLON;
            }
        }

        private void advanceVersion(final char c) {
            switch (versionState) {
                case AWAIT_COLON -> {
                    if (c == ':') {
                        versionState = AWAIT_VALUE;
                    } else if (!Character.isWhitespace(c)) {
                        // Not a key separator: the previous scan kept looking for a later
                        // top-level "Version" string instead of giving up.
                        versionState = IDLE;
                    }
                }
                case AWAIT_VALUE -> {
                    if (value.isEmpty()) {
                        if (Character.isWhitespace(c)) return;
                        if (c == '-' || c == '+' || Character.isDigit(c)) {
                            value.append(c);
                            return;
                        }
                        resolveVersion(false);
                    } else if (Character.isDigit(c)) {
                        value.append(c);
                    } else if (c == ',' || c == '}' || Character.isWhitespace(c)) {
                        resolveVersion(true);
                    } else {
                        resolveVersion(false);
                    }
                }
                default -> {}
            }
        }

        private void resolveVersion(final boolean parse) {
            versionResolved = true;
            versionState = IDLE;
            if (!parse) return;
            try {
                version = Integer.parseInt(value.toString());
                hasIntegerVersion = true;
            } catch (NumberFormatException ignored) {
                // A "Version" value that overflows an int is not an integer version.
                hasIntegerVersion = false;
            }
        }
    }

    /**
     * Worker-thread file I/O of one {@code IMPORT_MOTION} run: the source read, the normalized
     * temporary {@code .motion3.json}, and its removal. Routing every file-system touch of the
     * import through one port keeps them on the calling thread rather than the EDT, and lets a test
     * hold the exact boundary: how often the source is read, and whether the EDT can still run
     * work while that read is in flight.
     */
    private static final class MotionImportCallbackState {
        final boolean allowVersionMismatch;
        boolean versionMismatchObserved;
        boolean versionRejected;
        boolean parseFailed;

        MotionImportCallbackState(final boolean allowVersionMismatch) {
            this.allowVersionMismatch = allowVersionMismatch;
        }
    }

    record MotionJsonPreflight(boolean validSyntax, boolean hasIntegerVersion, int version) {
        static MotionJsonPreflight invalid() {
            return new MotionJsonPreflight(false, false, 0);
        }
    }

    private record MotionSerializationResult(boolean invalidState, String json) {
        static MotionSerializationResult invalid() {
            return new MotionSerializationResult(true, null);
        }

        static MotionSerializationResult failed() {
            return new MotionSerializationResult(false, null);
        }

        static MotionSerializationResult ok(final String json) {
            return new MotionSerializationResult(false, json);
        }
    }

    private record StagedMotionTarget(Path tempFile, Path outputPath) {}

    private record Phase1Snapshot(boolean valid, String existingMotionJson) {
        static Phase1Snapshot invalid() {
            return new Phase1Snapshot(false, null);
        }

        static Phase1Snapshot valid(final String existingMotionJson) {
            return new Phase1Snapshot(true, existingMotionJson);
        }
    }

    EditorCommandResult replaceModel(final ResolvedEditorFileCommand command) {
        if (!ops.admit(command)) return rejected(command);
        if (!ops.sceneContext.hasSceneAnimationAliases()
                || !ops.hasAll(
                        ANIMATION_CURRENT_SCENE,
                        ANIMATION_RESOURCE_MANAGER,
                        RESOURCE_MANAGER_GET_RESOURCE_FOR,
                        RESOURCE_MANAGER_ROOT_GROUP,
                        RESOURCE_MANAGER_UPDATE_MAP,
                        RESOURCE_GROUP_ADD,
                        SCENE_ALL_TRACKS,
                        TRACK_LIVE2D_MODEL,
                        TRACK_RESET_MODEL,
                        TRACK_RESOURCE_REF,
                        RESOURCE_LINKED_MODEL,
                        RESOURCE_LINKED_MODEL_CREATE,
                        RESOURCE_LINKED_MODEL_RELOAD,
                        RESOURCE_REF_RELOAD,
                        RESOURCE_RELOAD_CONTEXT_COMPANION,
                        RESOURCE_RELOAD_CONTEXT_CREATE)
                || !EditorAnimationModelReplacementService.hasRequiredReplacementAliases(ops.editorModelResolver)) {
            return unavailable(command);
        }
        return executeModelReplacement(command, false, REPLACE_MODEL_HOST_RESOLVE_LABEL);
    }

    EditorCommandResult replaceModelResource(final ResolvedEditorFileCommand command) {
        if (!ops.admit(command)) return rejected(command);
        if (!ops.sceneContext.hasSceneAnimationAliases()
                || !ops.hasAll(
                        ANIMATION_CURRENT_SCENE,
                        ANIMATION_RESOURCE_MANAGER,
                        RESOURCE_MANAGER_UPDATE_MAP,
                        SCENE_ALL_TRACKS,
                        TRACK_LIVE2D_MODEL,
                        TRACK_RESOURCE_REF,
                        RESOURCE_FILE_BASE,
                        RESOURCE_SET_SRC_FILE,
                        RESOURCE_REF_RELOAD,
                        RESOURCE_LINKED_MODEL_RELOAD,
                        RESOURCE_RELOAD_CONTEXT_COMPANION,
                        RESOURCE_RELOAD_CONTEXT_CREATE)
                || !EditorAnimationModelReplacementService.hasRequiredRelinkAliases(ops.editorModelResolver)) {
            return unavailable(command);
        }
        return executeModelReplacement(command, true, REPLACE_MODEL_RESOURCE_HOST_RESOLVE_LABEL);
    }

    private EditorCommandResult executeModelReplacement(
            final ResolvedEditorFileCommand command, final boolean relink, final String dispatchLabel) {
        final EditorAnimationModelReplacementService.PreparedCmo3File preparedFile;
        try {
            preparedFile = EditorAnimationModelReplacementService.prepareCmo3File(command.file());
        } catch (RuntimeException invalidFile) {
            return failed(command);
        }
        final EditorModelTrackTarget target =
                command.options().orElse(null) instanceof EditorModelTrackSelectionOptions selectionOptions
                        ? selectionOptions.targetTrack()
                        : EditorModelTrackTarget.first();
        try {
            final ReplaceModelHostTarget hostTarget = EdtDispatch.call(dispatchLabel, () -> {
                final Object sceneDoc = ops.sceneContext.activeSceneDocument();
                final Object animation = sceneDoc == null ? null : ops.sceneContext.animation(sceneDoc);
                final Object modelTrack =
                        sceneDoc == null || animation == null ? null : ops.resolveLive2DModelTrack(target);
                if (modelTrack == null) return null;
                if (!relink) return new ReplaceModelHostTarget(sceneDoc, animation, modelTrack);
                final Object ref =
                        ops.callSites(ops.resolver).fileTrackResourceRef().invoke(modelTrack);
                if (ref == null
                        || !ops.callSites(ops.resolver)
                                .fileResourceFileBaseClass()
                                .isInstance(ref)) {
                    return null;
                }
                return new ReplaceModelHostTarget(sceneDoc, animation, ref);
            });
            if (hostTarget == null) return invalidState(command);
            try (EditorAnimationModelReplacementService service = new EditorAnimationModelReplacementService(
                    ops.editorModelResolver,
                    ops.authoringCoordinator(),
                    ops.animationResourceLifecycleEventsSupplier.get())) {
                if (relink) {
                    service.relinkResource(
                            hostTarget.sceneDoc(), hostTarget.animation(), hostTarget.targetObject(), preparedFile);
                } else {
                    service.replaceModelOnTrack(
                            hostTarget.sceneDoc(), hostTarget.animation(), hostTarget.targetObject(), preparedFile);
                }
                return executed(command);
            }
        } catch (AnimationResourceVetoedException vetoed) {
            return rejected(command);
        } catch (VerifiedAccessException accessFailure) {
            return accessFailure.failureKind() == VerifiedAccessException.FailureKind.RESOLUTION
                    ? unavailable(command)
                    : failed(command);
        } catch (EditorAmbientTransactionRejection rejected) {
            return invalidState(command);
        } catch (RuntimeException failure) {
            return failed(command);
        }
    }
}
