package dev.turboism.adapter.cubism.editor.ow;

import dev.turboism.adapter.cubism.editor.host.EditorHostThread;
import dev.turboism.adapter.cubism.editor.host.EditorModelGuard;
import dev.turboism.adapter.cubism.editor.physics.PhysicsAuthoringRuntime;
import dev.turboism.adapter.cubism.editor.transaction.EditorAuthoringWrite;
import dev.turboism.adapter.cubism.optimization.baking.AnimationBakingBridge;
import dev.turboism.core.runtime.work.FatalErrors;
import dev.turboism.mapping.verification.VerifiedMemberResolver;
import dev.turboism.mapping.verification.selector.EditorMotionSyncReadSelectorContract;
import dev.turboism.mapping.verification.selector.EditorMotionSyncWriteSelectorContract;
import dev.turboism.runtime.exec.RuntimeThreads;
import dev.turboism.sdk.cubism.id.ParameterId;
import dev.turboism.sdk.cubism.model.AnimationDocument;
import dev.turboism.sdk.cubism.model.AnimationScene;
import dev.turboism.sdk.cubism.model.AnimationTrack;
import dev.turboism.sdk.cubism.model.AnimationTrackMotionSyncState;
import dev.turboism.sdk.cubism.model.CubismModel;
import dev.turboism.sdk.cubism.model.MotionSyncSettings;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.OptionalInt;
import java.util.Set;
import java.util.concurrent.CancellationException;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;
import java.util.concurrent.Executor;
import java.util.concurrent.atomic.AtomicBoolean;
import javax.swing.SwingUtilities;

/**
 * Reads, replaces, and programmatically bakes Cubism 5.0.00+ MotionSync settings
 * ({@code CMotionSyncSettingSourceSet}) using verified selector contracts, native {@code SimpleUndo}
 * admission, and {@link AnimationBakingBridge} acceleration hooks without opening modal UI dialogs.
 */
public final class NativeMotionSyncBridge {

    private static final String READ_LABEL = "Read MotionSync settings";
    private static final String WRITE_LABEL = "Replace MotionSync settings";
    private static final String BAKE_LABEL = "Bake MotionSync curves";
    private static final String OPERATION_ID = "cubism.model.motion-sync.replace";
    private static final String ACTION_NAME = "Turboism: Replace MotionSync Settings";
    private static final String REFUSAL_LABEL = "CubismModel.replaceMotionSyncSettings";
    private static final float MOTIONSYNC_TIME_OFFSET_SECONDS = 0.14f;
    private static final String ALIAS_ANALYZER_CREATE = "cubism.editor-model.motion-sync-cri-analyzer.create";
    private static final String ALIAS_RESAMPLER_RESAMPLE = "cubism.editor-model.motion-sync-resampler.resample";

    private static final int BAKE_WORKER_QUEUE_CAPACITY = 16;

    private static volatile Executor bakeWorkerExecutor;

    private NativeMotionSyncBridge() {}

    private static Executor defaultBakeWorkerExecutor() {
        Executor executor = bakeWorkerExecutor;
        if (executor == null) {
            synchronized (NativeMotionSyncBridge.class) {
                executor = bakeWorkerExecutor;
                if (executor == null) {
                    executor = RuntimeThreads.serialLane(
                            BAKE_WORKER_QUEUE_CAPACITY,
                            RuntimeThreads.daemonThreads(
                                    RuntimeThreads.THREAD_NAME_PREFIX + "-motionsync-bake",
                                    RuntimeThreads.contextClassLoader(NativeMotionSyncBridge.class)));
                    bakeWorkerExecutor = executor;
                }
            }
        }
        return executor;
    }

    /**
     * Reads the current MotionSync settings from the active Cubism model source.
     *
     * @param resolver verified member resolver for the active Cubism host
     * @param modelGuard guard verifying the target model is still active
     * @param identity logical model identity string
     * @param modelSource native model source object
     * @param model native model object
     * @return current {@link MotionSyncSettings} snapshot
     */
    public static MotionSyncSettings read(
            final VerifiedMemberResolver resolver,
            final EditorModelGuard modelGuard,
            final String identity,
            final Object modelSource,
            final Object model) {
        return EditorHostThread.dispatch(READ_LABEL, () -> {
            modelGuard.requireCurrent(identity, model);
            try (GeneratedOwMotionSyncCallSites handles = GeneratedOwMotionSyncCallSites.bind(resolver)) {
                return readOnEdt(handles, modelSource);
            }
        });
    }

    /**
     * Replaces the MotionSync settings document on the active Cubism model inside an authoring transaction.
     *
     * @param resolver verified member resolver for the active Cubism host
     * @param modelGuard guard verifying the target model is still active
     * @param authoringRuntime physics authoring runtime providing undo/transaction support
     * @param identity logical model identity string
     * @param modelSource native model source object
     * @param model native model object
     * @param spec target MotionSync document specification
     * @return refreshed {@link MotionSyncSettings} snapshot
     */
    public static MotionSyncSettings replace(
            final VerifiedMemberResolver resolver,
            final EditorModelGuard modelGuard,
            final PhysicsAuthoringRuntime authoringRuntime,
            final String identity,
            final Object modelSource,
            final Object model,
            final MotionSyncSettings.DocumentSpec spec) {
        Objects.requireNonNull(spec, "spec");
        if (authoringRuntime == null) {
            throw new UnsupportedOperationException(
                    "MotionSync settings writing requires a verified authoring transaction runtime.");
        }
        return EditorHostThread.dispatch(WRITE_LABEL, () -> {
            modelGuard.requireCurrent(identity, model);
            try (GeneratedOwMotionSyncCallSites handles = GeneratedOwMotionSyncCallSites.bind(resolver)) {
                final Set<ParameterId> validParameters = activeParameterIds(handles, model);
                validateAllParameterReferences(spec, validParameters);
                final Object settingSet = resolveSettingSet(handles, modelSource);
                final List<Object> nativeSettings =
                        new ArrayList<>(spec.settings().size());
                for (final MotionSyncSettings.Setting setting : spec.settings()) {
                    nativeSettings.add(toNativeSetting(handles, setting));
                }
                final String subjectId = identity + ":motion-sync";
                authoringRuntime
                        .authoringWriter()
                        .apply(EditorAuthoringWrite.of(OPERATION_ID, ACTION_NAME)
                                .subject(subjectId)
                                .refusalLabel(REFUSAL_LABEL)
                                .admit((edit, transactionLabel) ->
                                        authoringRuntime.admitSimpleUndo(edit, transactionLabel, settingSet, () -> {
                                            try (GeneratedOwMotionSyncCallSites undoHandles =
                                                    GeneratedOwMotionSyncCallSites.bind(resolver)) {
                                                undoHandles.setUpdateModified().invoke(settingSet);
                                            }
                                        }))
                                .mutate(() -> {
                                    handles.setRemoveAll().invoke(settingSet);
                                    for (final Object nativeSetting : nativeSettings) {
                                        handles.setAddOrUpdate().invoke(settingSet, nativeSetting);
                                    }
                                    handles.setUpdateModified().invoke(settingSet);
                                })
                                .verifyApplied(() -> readOnEdt(handles, modelSource)
                                                .settings()
                                                .size()
                                        == spec.settings().size())
                                .refresh(PhysicsAuthoringRuntime.PHYSICS_REFRESH_REQUIREMENTS)
                                .afterCommit(() -> authoringRuntime.notifyCommitted(subjectId, ACTION_NAME))
                                .build());
                return readOnEdt(handles, modelSource);
            }
        });
    }

    /**
     * Runs a synchronous MotionSync bake from a background thread and optionally commits keyframes on the EDT.
     *
     * @param resolver verified member resolver for the active Cubism host
     * @param modelGuard guard verifying the target model is still active
     * @param identity logical model identity string
     * @param modelSource native model source object
     * @param model native model object
     * @param sdkModel SDK model handle used when committing animation keyframes
     * @param request MotionSync bake request parameters
     * @return completed {@link MotionSyncSettings.BakeResult}
     */
    public static MotionSyncSettings.BakeResult bake(
            final VerifiedMemberResolver resolver,
            final EditorModelGuard modelGuard,
            final String identity,
            final Object modelSource,
            final Object model,
            final CubismModel sdkModel,
            final MotionSyncSettings.BakeRequest request) {
        validateBakeRequest(request);
        if (EditorHostThread.isCurrent()) {
            throw new IllegalStateException(
                    "Synchronous bakeMotionSync cannot be invoked on the Swing EDT; use bakeMotionSyncAsync instead.");
        }

        // Stage 1: brief EDT snapshot of model readiness, sampleRate, detached setting copy, and bakeSetting.
        final BakeSnapshot snapshot = EditorHostThread.dispatch(
                BAKE_LABEL,
                () -> captureBakeSnapshotOnEdt(resolver, modelGuard, identity, modelSource, model, request));

        // Stage 2: run audio analysis, resampling, and frame stepping directly on the calling background thread.
        final BakeComputation computed = analyzeOffEdt(resolver, request, snapshot, null);

        // Stage 3: single EDT commit only when an animation target is requested.
        final int keyframesWritten = request.target().isPresent()
                ? EditorHostThread.dispatch(
                        BAKE_LABEL,
                        () -> commitBakeOnEdt(
                                modelGuard,
                                identity,
                                modelSource,
                                model,
                                sdkModel,
                                request.target().get(),
                                computed.keyframesByParam(),
                                request.startFrame(),
                                computed.frameCount(),
                                request.options()))
                : 0;

        return new MotionSyncSettings.BakeResult(
                request.settingId(),
                request.framesPerSecond(),
                request.startFrame(),
                computed.frameCount(),
                keyframesWritten,
                computed.keyframesByParam());
    }

    /**
     * Strictly event-driven asynchronous MotionSync bake for EDT or background callers: Stage 1
     * snapshots on the EDT, Stage 2 executes audio analysis/resampling/stepping on a daemon worker
     * lane, and Stage 3 commits to the timeline via callback dispatch to the Swing EDT only when a
     * target is present.
     *
     * @param resolver verified member resolver for the active Cubism host
     * @param modelGuard guard verifying the target model is still active
     * @param identity logical model identity string
     * @param modelSource native model source object
     * @param model native model object
     * @param sdkModel SDK model handle used when committing animation keyframes
     * @param request MotionSync bake request parameters
     * @return future completing with the {@link MotionSyncSettings.BakeResult}
     */
    public static CompletableFuture<MotionSyncSettings.BakeResult> bakeAsync(
            final VerifiedMemberResolver resolver,
            final EditorModelGuard modelGuard,
            final String identity,
            final Object modelSource,
            final Object model,
            final CubismModel sdkModel,
            final MotionSyncSettings.BakeRequest request) {
        return bakeAsync(
                resolver, modelGuard, identity, modelSource, model, sdkModel, request, defaultBakeWorkerExecutor());
    }

    /**
     * Strictly event-driven asynchronous MotionSync bake using a caller-provided worker executor.
     *
     * @param resolver verified member resolver for the active Cubism host
     * @param modelGuard guard verifying the target model is still active
     * @param identity logical model identity string
     * @param modelSource native model source object
     * @param model native model object
     * @param sdkModel SDK model handle used when committing animation keyframes
     * @param request MotionSync bake request parameters
     * @param workerExecutor executor for off-EDT audio analysis and frame stepping
     * @return future completing with the {@link MotionSyncSettings.BakeResult}
     */
    public static CompletableFuture<MotionSyncSettings.BakeResult> bakeAsync(
            final VerifiedMemberResolver resolver,
            final EditorModelGuard modelGuard,
            final String identity,
            final Object modelSource,
            final Object model,
            final CubismModel sdkModel,
            final MotionSyncSettings.BakeRequest request,
            final Executor workerExecutor) {
        validateBakeRequest(request);
        Objects.requireNonNull(workerExecutor, "workerExecutor");
        final AtomicBoolean cancelled = new AtomicBoolean(false);

        // Stage 1: brief EDT snapshot (runs inline when already on the EDT, or dispatches once).
        final BakeSnapshot snapshot = EditorHostThread.dispatch(
                BAKE_LABEL,
                () -> captureBakeSnapshotOnEdt(resolver, modelGuard, identity, modelSource, model, request));

        // Stage 2: off-EDT analysis on the event-driven worker executor.
        final CompletableFuture<BakeComputation> analysisFuture = CompletableFuture.supplyAsync(
                () -> analyzeOffEdt(resolver, request, snapshot, cancelled), workerExecutor);

        // Stage 3: deliver commit to the Swing EDT via invokeLater callback when a target is present.
        final CompletableFuture<MotionSyncSettings.BakeResult> resultFuture = new CompletableFuture<>();
        analysisFuture.whenComplete((computed, failure) -> {
            if (failure != null) {
                final Throwable cause =
                        failure instanceof CompletionException ce && ce.getCause() != null ? ce.getCause() : failure;
                resultFuture.completeExceptionally(cause);
                return;
            }
            if (resultFuture.isCancelled() || cancelled.get()) {
                return;
            }
            if (request.target().isEmpty()) {
                resultFuture.complete(new MotionSyncSettings.BakeResult(
                        request.settingId(),
                        request.framesPerSecond(),
                        request.startFrame(),
                        computed.frameCount(),
                        0,
                        computed.keyframesByParam()));
                return;
            }
            SwingUtilities.invokeLater(() -> {
                if (resultFuture.isCancelled() || cancelled.get()) {
                    return;
                }
                try {
                    final int keyframesWritten = commitBakeOnEdt(
                            modelGuard,
                            identity,
                            modelSource,
                            model,
                            sdkModel,
                            request.target().get(),
                            computed.keyframesByParam(),
                            request.startFrame(),
                            computed.frameCount(),
                            request.options());
                    resultFuture.complete(new MotionSyncSettings.BakeResult(
                            request.settingId(),
                            request.framesPerSecond(),
                            request.startFrame(),
                            computed.frameCount(),
                            keyframesWritten,
                            computed.keyframesByParam()));
                } catch (final Throwable commitFailure) {
                    FatalErrors.rethrowIfFatal(commitFailure);
                    resultFuture.completeExceptionally(commitFailure);
                }
            });
        });
        resultFuture.whenComplete((ignored, failure) -> {
            if (resultFuture.isCancelled()) {
                cancelled.set(true);
                analysisFuture.cancel(true);
            }
        });
        return resultFuture;
    }

    /**
     * Resolves the scene-level {@code CTemporaryMotionSyncSettingMap} for {@code sceneSource}.
     *
     * @param resolver verified member resolver for the active Cubism host
     * @param sceneSource native {@code CSceneSource} instance
     * @return native {@code CTemporaryMotionSyncSettingMap} instance
     */
    public static Object resolveTemporaryMotionSyncMap(
            final VerifiedMemberResolver resolver, final Object sceneSource) {
        try (GeneratedOwMotionSyncCallSites handles = GeneratedOwMotionSyncCallSites.bind(resolver)) {
            return resolveTemporaryMotionSyncMap(handles, sceneSource);
        }
    }

    private static Object resolveTemporaryMotionSyncMap(
            final GeneratedOwMotionSyncCallSites handles, final Object sceneSource) {
        final Object map = handles.sceneTempMotionSyncMap().invoke(sceneSource);
        if (map == null || !handles.tempMapClass().isInstance(map)) {
            throw new IllegalStateException("Editor animation scene has no CTemporaryMotionSyncSettingMap.");
        }
        return map;
    }

    /**
     * Reads the immutable track-level temporary MotionSync state from
     * {@code CTemporaryMotionSyncSettingMap} on the host EDT.
     *
     * @param resolver verified member resolver for the active Cubism host
     * @param sceneSource native {@code CSceneSource} instance
     * @param trackGuid native {@code CTrackGuid} instance
     * @return immutable {@link AnimationTrackMotionSyncState} projection
     */
    public static AnimationTrackMotionSyncState readTrackMotionSyncState(
            final VerifiedMemberResolver resolver, final Object sceneSource, final Object trackGuid) {
        try (GeneratedOwMotionSyncCallSites handles = GeneratedOwMotionSyncCallSites.bind(resolver)) {
            return readTrackMotionSyncState(handles, sceneSource, trackGuid);
        }
    }

    private static AnimationTrackMotionSyncState readTrackMotionSyncState(
            final GeneratedOwMotionSyncCallSites handles, final Object sceneSource, final Object trackGuid) {
        final Object temporaryMap = resolveTemporaryMotionSyncMap(handles, sceneSource);
        final Object accessibleRaw = handles.tempMapAccessibleSource().invoke(temporaryMap, trackGuid);
        final Optional<MotionSyncSettings.Setting> accessible;
        final boolean accessibleTemporary;
        if (accessibleRaw == null) {
            accessible = Optional.empty();
            accessibleTemporary = false;
        } else if (handles.sourceClass().isInstance(accessibleRaw)) {
            accessible = Optional.of(readSetting(handles, accessibleRaw));
            accessibleTemporary =
                    Boolean.TRUE.equals(handles.tempMapIsTemporary().invoke(temporaryMap, trackGuid, accessibleRaw));
        } else {
            throw new IllegalStateException("Unexpected accessible MotionSync source type: "
                    + accessibleRaw.getClass().getName());
        }
        final List<MotionSyncSettings.Setting> referred =
                readSettingList(handles, handles.tempMapReferredSources().invoke(temporaryMap, trackGuid));
        final Object currentTempSet = handles.tempMapCurrentTempSetting().invoke(temporaryMap, trackGuid);
        final List<MotionSyncSettings.Setting> temporary;
        if (currentTempSet == null) {
            temporary = List.of();
        } else {
            final Object rawSources = handles.setSources().invoke(currentTempSet);
            if (rawSources instanceof List<?> sources && !sources.isEmpty()) {
                final List<MotionSyncSettings.Setting> filtered = new ArrayList<>();
                for (final Object source : sources) {
                    if (source != null
                            && handles.sourceClass().isInstance(source)
                            && Boolean.TRUE.equals(
                                    handles.tempMapIsTemporary().invoke(temporaryMap, trackGuid, source))) {
                        filtered.add(readSetting(handles, source));
                    }
                }
                temporary = List.copyOf(filtered);
            } else {
                temporary = List.of();
            }
        }
        return new AnimationTrackMotionSyncState(accessible, accessibleTemporary, referred, temporary);
    }

    /**
     * Converts an ordered list of SDK MotionSync settings into native {@code CMotionSyncSettingSource}
     * objects.
     *
     * @param resolver verified member resolver for the active Cubism host
     * @param settings SDK settings to convert
     * @return mutable list of native {@code CMotionSyncSettingSource} objects
     */
    public static List<Object> toNativeSettings(
            final VerifiedMemberResolver resolver, final List<MotionSyncSettings.Setting> settings) {
        try (GeneratedOwMotionSyncCallSites handles = GeneratedOwMotionSyncCallSites.bind(resolver)) {
            final List<Object> nativeSettings = new ArrayList<>(settings.size());
            for (final MotionSyncSettings.Setting setting : settings) {
                nativeSettings.add(toNativeSetting(handles, setting));
            }
            return nativeSettings;
        }
    }

    /**
     * Finds a native {@code CMotionSyncSettingSource} matching {@code settingId} on {@code trackGuid},
     * searching the track's current temporary settings first and then its referred sources.
     *
     * @param resolver verified member resolver for the active Cubism host
     * @param temporaryMap native {@code CTemporaryMotionSyncSettingMap}
     * @param trackGuid native {@code CTrackGuid}
     * @param settingId target MotionSync setting ID
     * @return matching native {@code CMotionSyncSettingSource}, or {@code null} if not found
     */
    public static Object findTemporaryTrackSettingById(
            final VerifiedMemberResolver resolver,
            final Object temporaryMap,
            final Object trackGuid,
            final String settingId) {
        try (GeneratedOwMotionSyncCallSites handles = GeneratedOwMotionSyncCallSites.bind(resolver)) {
            return findTemporaryTrackSettingById(handles, temporaryMap, trackGuid, settingId);
        }
    }

    private static Object findTemporaryTrackSettingById(
            final GeneratedOwMotionSyncCallSites handles,
            final Object temporaryMap,
            final Object trackGuid,
            final String settingId) {
        final Object currentTempSet = handles.tempMapCurrentTempSetting().invoke(temporaryMap, trackGuid);
        if (currentTempSet != null) {
            final Object found = findSettingById(handles, currentTempSet, settingId);
            if (found != null) {
                return found;
            }
        }
        final Object referredRaw = handles.tempMapReferredSources().invoke(temporaryMap, trackGuid);
        if (referredRaw instanceof List<?> sources) {
            for (final Object source : sources) {
                if (source == null) {
                    continue;
                }
                final Object idObj = handles.sourceId().invoke(source);
                final String id =
                        idObj == null ? null : stringValue(handles.idValue().invoke(idObj));
                if (settingId.equals(id)) {
                    return source;
                }
            }
        }
        return null;
    }

    /**
     * Strictly event-driven asynchronous track-level MotionSync bake using the track's accessible
     * setting ({@code CTemporaryMotionSyncSettingMap.getAccessibleSource(CTrackGuid)}). Works for
     * both {@code LIVE2D_MODEL} and {@code MOC3} tracks without modifying source {@code .cmo3}
     * MotionSync settings.
     *
     * @param resolver verified member resolver for the active Cubism host
     * @param modelGuard guard verifying the target model is still active
     * @param identity logical model identity string
     * @param model native model object
     * @param sceneSource native {@code CSceneSource}
     * @param trackGuid native {@code CTrackGuid}
     * @param track target {@link AnimationTrack} for optional EDT keyframe commit
     * @param request track-level bake request
     * @return future completing with the {@link MotionSyncSettings.BakeResult}
     */
    public static CompletableFuture<MotionSyncSettings.BakeResult> bakeTrackAsync(
            final VerifiedMemberResolver resolver,
            final EditorModelGuard modelGuard,
            final String identity,
            final Object model,
            final Object sceneSource,
            final Object trackGuid,
            final AnimationTrack track,
            final MotionSyncSettings.TrackBakeRequest request) {
        return bakeTrackAsync(
                resolver,
                modelGuard,
                identity,
                model,
                sceneSource,
                trackGuid,
                track,
                request,
                defaultBakeWorkerExecutor());
    }

    /**
     * Strictly event-driven asynchronous track-level MotionSync bake using a caller-provided worker
     * executor.
     *
     * @param resolver verified member resolver for the active Cubism host
     * @param modelGuard guard verifying the target model is still active
     * @param identity logical model identity string
     * @param model native model object
     * @param sceneSource native {@code CSceneSource}
     * @param trackGuid native {@code CTrackGuid}
     * @param track target {@link AnimationTrack} for optional EDT keyframe commit
     * @param request track-level bake request
     * @param workerExecutor executor for off-EDT audio analysis and frame stepping
     * @return future completing with the {@link MotionSyncSettings.BakeResult}
     */
    public static CompletableFuture<MotionSyncSettings.BakeResult> bakeTrackAsync(
            final VerifiedMemberResolver resolver,
            final EditorModelGuard modelGuard,
            final String identity,
            final Object model,
            final Object sceneSource,
            final Object trackGuid,
            final AnimationTrack track,
            final MotionSyncSettings.TrackBakeRequest request,
            final Executor workerExecutor) {
        validateTrackBakeRequest(request);
        Objects.requireNonNull(track, "track");
        Objects.requireNonNull(workerExecutor, "workerExecutor");
        final AtomicBoolean cancelled = new AtomicBoolean(false);

        // Stage 1: brief EDT snapshot of the track's accessible MotionSync setting and bakeSetting.
        final TrackBakeSnapshot snapshot = EditorHostThread.dispatch(
                BAKE_LABEL,
                () -> captureTrackBakeSnapshotOnEdt(
                        resolver, modelGuard, identity, model, sceneSource, trackGuid, request));

        // Stage 2: off-EDT CRI analysis, resampling, and frame stepping on the bounded worker lane.
        final CompletableFuture<BakeComputation> analysisFuture = CompletableFuture.supplyAsync(
                () -> analyzeOffEdt(
                        resolver,
                        request.audioFile(),
                        request.framesPerSecond(),
                        request.startFrame(),
                        snapshot.bakeSnapshot(),
                        cancelled),
                workerExecutor);

        // Stage 3: deliver commit to the Swing EDT via invokeLater callback when commitToTrack is true.
        final CompletableFuture<MotionSyncSettings.BakeResult> resultFuture = new CompletableFuture<>();
        analysisFuture.whenComplete((computed, failure) -> {
            if (failure != null) {
                final Throwable cause =
                        failure instanceof CompletionException ce && ce.getCause() != null ? ce.getCause() : failure;
                resultFuture.completeExceptionally(cause);
                return;
            }
            if (resultFuture.isCancelled() || cancelled.get()) {
                return;
            }
            if (!request.commitToTrack()) {
                resultFuture.complete(new MotionSyncSettings.BakeResult(
                        snapshot.settingId(),
                        request.framesPerSecond(),
                        request.startFrame(),
                        computed.frameCount(),
                        0,
                        computed.keyframesByParam()));
                return;
            }
            SwingUtilities.invokeLater(() -> {
                if (resultFuture.isCancelled() || cancelled.get()) {
                    return;
                }
                try {
                    EditorHostThread.requireHostThread(BAKE_LABEL);
                    modelGuard.requireCurrent(identity, model);
                    final int keyframesWritten = writeToAnimationTarget(
                            track,
                            computed.keyframesByParam(),
                            request.startFrame(),
                            computed.frameCount(),
                            request.options());
                    resultFuture.complete(new MotionSyncSettings.BakeResult(
                            snapshot.settingId(),
                            request.framesPerSecond(),
                            request.startFrame(),
                            computed.frameCount(),
                            keyframesWritten,
                            computed.keyframesByParam()));
                } catch (final Throwable commitFailure) {
                    FatalErrors.rethrowIfFatal(commitFailure);
                    resultFuture.completeExceptionally(commitFailure);
                }
            });
        });
        resultFuture.whenComplete((ignored, failure) -> {
            if (resultFuture.isCancelled()) {
                cancelled.set(true);
                analysisFuture.cancel(true);
            }
        });
        return resultFuture;
    }

    private static void validateBakeRequest(final MotionSyncSettings.BakeRequest request) {
        Objects.requireNonNull(request, "request");
        if (!Files.isRegularFile(request.audioFile())) {
            throw new IllegalArgumentException(
                    "Audio file does not exist or is not a regular file: " + request.audioFile());
        }
    }

    private static void validateTrackBakeRequest(final MotionSyncSettings.TrackBakeRequest request) {
        Objects.requireNonNull(request, "request");
        if (!Files.isRegularFile(request.audioFile())) {
            throw new IllegalArgumentException(
                    "Audio file does not exist or is not a regular file: " + request.audioFile());
        }
    }

    private static void checkNotCancelled(final AtomicBoolean cancelled) {
        if ((cancelled != null && cancelled.get()) || Thread.currentThread().isInterrupted()) {
            throw new CancellationException("MotionSync bake was cancelled.");
        }
    }

    private static BakeSnapshot captureBakeSnapshotOnEdt(
            final VerifiedMemberResolver resolver,
            final EditorModelGuard modelGuard,
            final String identity,
            final Object modelSource,
            final Object model,
            final MotionSyncSettings.BakeRequest request) {
        EditorHostThread.requireHostThread(BAKE_LABEL);
        modelGuard.requireCurrent(identity, model);
        try (GeneratedOwMotionSyncCallSites handles = GeneratedOwMotionSyncCallSites.bind(resolver)) {
            final Object settingSet = resolveSettingSet(handles, modelSource);
            final Object nativeSetting = findSettingById(handles, settingSet, request.settingId());
            if (nativeSetting == null) {
                throw new IllegalArgumentException("Unknown MotionSync setting id: " + request.settingId());
            }
            if (!Boolean.TRUE.equals(handles.sourceReady().invoke(nativeSetting))) {
                throw new IllegalStateException("MotionSync setting is not ready for analysis: " + request.settingId());
            }
            final Object postProc = handles.sourcePostProc().invoke(nativeSetting);
            final double sampleRate = ((Number) handles.postProcSampleRate().invoke(postProc)).doubleValue();
            final Object detachedSetting = detachNativeSetting(resolver, handles, nativeSetting);
            final Object bakeSetting = toNativeBakeSetting(handles, request.options());
            return new BakeSnapshot(detachedSetting, bakeSetting, sampleRate);
        }
    }

    private static TrackBakeSnapshot captureTrackBakeSnapshotOnEdt(
            final VerifiedMemberResolver resolver,
            final EditorModelGuard modelGuard,
            final String identity,
            final Object model,
            final Object sceneSource,
            final Object trackGuid,
            final MotionSyncSettings.TrackBakeRequest request) {
        EditorHostThread.requireHostThread(BAKE_LABEL);
        modelGuard.requireCurrent(identity, model);
        try (GeneratedOwMotionSyncCallSites handles = GeneratedOwMotionSyncCallSites.bind(resolver)) {
            final Object temporaryMap = resolveTemporaryMotionSyncMap(handles, sceneSource);
            final Object nativeSetting = handles.tempMapAccessibleSource().invoke(temporaryMap, trackGuid);
            if (nativeSetting == null) {
                throw new IllegalStateException("Animation track has no accessible MotionSync setting.");
            }
            final Object idObj = handles.sourceId().invoke(nativeSetting);
            final String settingId = Objects.requireNonNull(
                    idObj == null ? null : stringValue(handles.idValue().invoke(idObj)), "MotionSync setting id");
            if (!Boolean.TRUE.equals(handles.sourceReady().invoke(nativeSetting))) {
                throw new IllegalStateException("MotionSync setting is not ready for analysis: " + settingId);
            }
            final Object postProc = handles.sourcePostProc().invoke(nativeSetting);
            final double sampleRate = ((Number) handles.postProcSampleRate().invoke(postProc)).doubleValue();
            final Object detachedSetting = detachNativeSetting(resolver, handles, nativeSetting);
            final Object bakeSetting = toNativeBakeSetting(handles, request.options());
            return new TrackBakeSnapshot(settingId, new BakeSnapshot(detachedSetting, bakeSetting, sampleRate));
        }
    }

    private static List<MotionSyncSettings.Setting> readSettingList(
            final GeneratedOwMotionSyncCallSites handles, final Object rawSources) {
        if (!(rawSources instanceof List<?> sources) || sources.isEmpty()) {
            return List.of();
        }
        final List<MotionSyncSettings.Setting> settings = new ArrayList<>(sources.size());
        for (final Object source : sources) {
            if (source == null || !handles.sourceClass().isInstance(source)) {
                continue;
            }
            settings.add(readSetting(handles, source));
        }
        return List.copyOf(settings);
    }

    private static Object detachNativeSetting(
            final VerifiedMemberResolver resolver,
            final GeneratedOwMotionSyncCallSites handles,
            final Object nativeSetting) {
        final boolean canDetach = resolver.authorizesFeature(
                        EditorMotionSyncReadSelectorContract.ADAPTER_SLICE_ID,
                        EditorMotionSyncReadSelectorContract.CAPABILITY_ID,
                        EditorMotionSyncReadSelectorContract.REQUIRED_ALIASES)
                && resolver.authorizesFeature(
                        EditorMotionSyncWriteSelectorContract.ADAPTER_SLICE_ID,
                        EditorMotionSyncWriteSelectorContract.CAPABILITY_ID,
                        EditorMotionSyncWriteSelectorContract.REQUIRED_ALIASES);
        if (!canDetach) {
            return nativeSetting;
        }
        return toNativeSetting(handles, readSetting(handles, nativeSetting));
    }

    private static BakeComputation analyzeOffEdt(
            final VerifiedMemberResolver resolver,
            final MotionSyncSettings.BakeRequest request,
            final BakeSnapshot snapshot,
            final AtomicBoolean cancelled) {
        return analyzeOffEdt(
                resolver, request.audioFile(), request.framesPerSecond(), request.startFrame(), snapshot, cancelled);
    }

    private static BakeComputation analyzeOffEdt(
            final VerifiedMemberResolver resolver,
            final Path audioFile,
            final double framesPerSecond,
            final int startFrame,
            final BakeSnapshot snapshot,
            final AtomicBoolean cancelled) {
        try (GeneratedOwMotionSyncCallSites handles = GeneratedOwMotionSyncCallSites.bind(resolver)) {
            return analyzeOffEdt(resolver, handles, audioFile, framesPerSecond, startFrame, snapshot, cancelled);
        }
    }

    private static BakeComputation analyzeOffEdt(
            final VerifiedMemberResolver resolver,
            final GeneratedOwMotionSyncCallSites handles,
            final Path audioFile,
            final double framesPerSecond,
            final int startFrame,
            final BakeSnapshot snapshot,
            final AtomicBoolean cancelled) {
        checkNotCancelled(cancelled);
        final Object analyzer = handles.analyzerCreate().construct(snapshot.detachedSetting());
        final Object analyzedRaw = handles.analyzerAnalyze()
                .invoke(analyzer, audioFile.toFile(), snapshot.bakeSetting(), snapshot.sampleRate());
        if (!(analyzedRaw instanceof float[][] analyzed) || analyzed.length == 0) {
            throw new IllegalStateException("MotionSync audio analysis produced no frames for " + audioFile);
        }
        checkNotCancelled(cancelled);
        final float[][] frames;
        if (Double.compare(snapshot.sampleRate(), framesPerSecond) != 0) {
            final Object resampler = resolver.verifiedSelector(ALIAS_RESAMPLER_RESAMPLE)
                            .ownerInternalName()
                            .equals(resolver.verifiedSelector(ALIAS_ANALYZER_CREATE)
                                    .ownerInternalName())
                    ? analyzer
                    : handles.resamplerInstance().readStatic();
            final Object resampledRaw =
                    handles.resamplerResample().invoke(resampler, analyzed, framesPerSecond, snapshot.sampleRate());
            if (!(resampledRaw instanceof float[][] resampled) || resampled.length == 0) {
                throw new IllegalStateException("MotionSync frame resampling produced no frames.");
            }
            frames = resampled;
        } else {
            frames = analyzed;
        }
        checkNotCancelled(cancelled);

        final int offsetFrames = (int) (MOTIONSYNC_TIME_OFFSET_SECONDS * framesPerSecond);
        final int estimatedKeyframes = Math.max(1, frames.length - offsetFrames);
        final Map<String, List<MotionSyncSettings.BakedKeyframe>> keyframesByRawId = new LinkedHashMap<>();

        // Verified MotionSync analyzer initial-state accessor returns Map<String, Float>.
        @SuppressWarnings("unchecked")
        final Map<String, Float> prevParams =
                (Map<String, Float>) handles.analyzerInitial().invoke(analyzer);
        // Verified MotionSync analyzer working-state accessor returns Map<String, Float>.
        @SuppressWarnings("unchecked")
        final Map<String, Float> workParams =
                (Map<String, Float>) handles.analyzerInitial().invoke(analyzer);
        recordFrameValues(keyframesByRawId, startFrame, prevParams, estimatedKeyframes);

        for (int i = 1; i < frames.length; i++) {
            checkNotCancelled(cancelled);
            final float[] sample = frames[i];
            if (sample == null) {
                continue;
            }
            final int evalFrame = startFrame + i;
            final int outputFrame = evalFrame - offsetFrames;
            // Verified MotionSync step invocation returns evaluated parameter Map<String, Float>.
            @SuppressWarnings("unchecked")
            final Map<String, Float> evaluated = (Map<String, Float>)
                    handles.analyzerStep().invoke(analyzer, sample, evalFrame, prevParams, workParams);
            if (evaluated == null) {
                throw new IllegalStateException("MotionSync frame evaluation failed at frame " + evalFrame);
            }
            if (outputFrame > startFrame) {
                recordFrameValues(keyframesByRawId, outputFrame, evaluated, estimatedKeyframes);
            }
        }

        final Map<ParameterId, List<MotionSyncSettings.BakedKeyframe>> keyframesByParam =
                new LinkedHashMap<>(Math.max(16, keyframesByRawId.size() * 2));
        for (final Map.Entry<String, List<MotionSyncSettings.BakedKeyframe>> entry : keyframesByRawId.entrySet()) {
            keyframesByParam.put(new ParameterId(entry.getKey()), entry.getValue());
        }
        return new BakeComputation(frames.length, keyframesByParam);
    }

    private static int commitBakeOnEdt(
            final EditorModelGuard modelGuard,
            final String identity,
            final Object modelSource,
            final Object model,
            final CubismModel sdkModel,
            final MotionSyncSettings.BakeTarget target,
            final Map<ParameterId, List<MotionSyncSettings.BakedKeyframe>> keyframesByParam,
            final int startFrame,
            final int frameCount,
            final MotionSyncSettings.BakeOptions options) {
        EditorHostThread.requireHostThread(BAKE_LABEL);
        modelGuard.requireCurrent(identity, model);
        final AnimationBakingBridge.SessionToken token =
                AnimationBakingBridge.enterBakeSession(modelSource, AnimationBakingBridge.BakeKind.MOTION_SYNC);
        try {
            final AnimationTrack track = AnimationBakingBridge.resolveParameterTrack(
                    modelSource, target, () -> resolveTargetTrack(sdkModel, target));
            return writeToAnimationTarget(track, keyframesByParam, startFrame, frameCount, options);
        } finally {
            AnimationBakingBridge.exitBakeSession(token);
        }
    }

    private static void recordFrameValues(
            final Map<String, List<MotionSyncSettings.BakedKeyframe>> out,
            final int frame,
            final Map<String, Float> values,
            final int estimatedKeyframes) {
        if (values == null) {
            return;
        }
        for (final Map.Entry<String, Float> entry : values.entrySet()) {
            final String key = entry.getKey();
            final Float value = entry.getValue();
            if (key == null || key.isBlank() || value == null || !Float.isFinite(value)) {
                continue;
            }
            out.computeIfAbsent(key, ignored -> new ArrayList<>(estimatedKeyframes))
                    .add(new MotionSyncSettings.BakedKeyframe(frame, value));
        }
    }

    private static AnimationTrack resolveTargetTrack(
            final CubismModel sdkModel, final MotionSyncSettings.BakeTarget target) {
        final AnimationDocument animDoc = sdkModel.animationDocuments().stream()
                .filter(doc -> target.animationName().equals(doc.animationName()))
                .findFirst()
                .orElseThrow(
                        () -> new IllegalArgumentException("Unknown animation document: " + target.animationName()));
        final AnimationScene scene = animDoc.scenes().stream()
                .filter(s -> target.sceneGuid().equals(s.guid()))
                .findFirst()
                .orElseThrow(() -> new IllegalArgumentException("Unknown animation scene guid: " + target.sceneGuid()));
        return findTrack(scene.tracks(), target.trackGuid())
                .orElseThrow(() -> new IllegalArgumentException("Unknown animation track guid: " + target.trackGuid()));
    }

    /**
     * Writes baked MotionSync keyframes into the target animation track.
     *
     * @param track target animation track
     * @param keyframesByParam baked keyframes keyed by parameter ID
     * @param startFrame starting frame index
     * @param frameCount total frame count
     * @param options bake write options
     * @return number of keyframes written
     */
    public static int writeToAnimationTarget(
            final AnimationTrack track,
            final Map<ParameterId, List<MotionSyncSettings.BakedKeyframe>> keyframesByParam,
            final int startFrame,
            final int frameCount,
            final MotionSyncSettings.BakeOptions options) {
        OptionalInt updatedDuration = OptionalInt.empty();
        if (options.adjustTrackLength()) {
            final int requiredEnd = startFrame + frameCount;
            final int currentEnd = track.startFrame() + track.durationFrames();
            if (requiredEnd > currentEnd) {
                updatedDuration = OptionalInt.of(requiredEnd - track.startFrame());
            }
        }

        final Map<ParameterId, Map<Integer, Double>> batchKeyframes = new LinkedHashMap<>(keyframesByParam.size());
        for (final Map.Entry<ParameterId, List<MotionSyncSettings.BakedKeyframe>> entry : keyframesByParam.entrySet()) {
            final List<MotionSyncSettings.BakedKeyframe> list = entry.getValue();
            if (list.isEmpty()) {
                continue;
            }
            final Map<Integer, Double> frameMap = new LinkedHashMap<>(list.size());
            for (final MotionSyncSettings.BakedKeyframe kf : list) {
                frameMap.put(kf.frame(), (double) kf.value());
            }
            batchKeyframes.put(entry.getKey(), frameMap);
        }

        return track.setParameterKeyframes(batchKeyframes, updatedDuration);
    }

    private static Optional<AnimationTrack> findTrack(final List<AnimationTrack> tracks, final String trackGuid) {
        for (final AnimationTrack track : tracks) {
            if (trackGuid.equals(track.guid())) {
                return Optional.of(track);
            }
            final Optional<AnimationTrack> child = findTrack(track.children(), trackGuid);
            if (child.isPresent()) {
                return child;
            }
        }
        return Optional.empty();
    }

    private static Object toNativeBakeSetting(
            final GeneratedOwMotionSyncCallSites handles, final MotionSyncSettings.BakeOptions options) {
        final Object bakeSetting = handles.bakeSettingCreate().construct();
        handles.bakeSetMakingCurve().invoke(bakeSetting, options.makingCurve());
        handles.bakeSetAdjustLen().invoke(bakeSetting, options.adjustTrackLength());
        handles.bakeSetLevelLimit().invoke(bakeSetting, options.audioLevelLimit());
        handles.bakeSetMicInput().invoke(bakeSetting, Boolean.FALSE);
        handles.bakeSetEffectRatio().invoke(bakeSetting, options.audioLevelEffectRatio());
        return bakeSetting;
    }

    private static Object findSettingById(
            final GeneratedOwMotionSyncCallSites handles, final Object settingSet, final String settingId) {
        final Object rawSources = handles.setSources().invoke(settingSet);
        if (!(rawSources instanceof List<?> sources)) {
            return null;
        }
        for (final Object source : sources) {
            if (source == null) {
                continue;
            }
            final Object idObj = handles.sourceId().invoke(source);
            final String id =
                    idObj == null ? null : stringValue(handles.idValue().invoke(idObj));
            if (settingId.equals(id)) {
                return source;
            }
        }
        return null;
    }

    private static MotionSyncSettings readOnEdt(
            final GeneratedOwMotionSyncCallSites handles, final Object modelSource) {
        final Object settingSet = resolveSettingSet(handles, modelSource);
        final Object rawSources = handles.setSources().invoke(settingSet);
        if (!(rawSources instanceof List<?> sources) || sources.isEmpty()) {
            return new Snapshot(List.of());
        }
        final List<MotionSyncSettings.Setting> settings = new ArrayList<>(sources.size());
        for (final Object source : sources) {
            if (source == null || !handles.sourceClass().isInstance(source)) {
                continue;
            }
            settings.add(readSetting(handles, source));
        }
        return new Snapshot(List.copyOf(settings));
    }

    static MotionSyncSettings.Setting readSetting(final VerifiedMemberResolver resolver, final Object source) {
        try (GeneratedOwMotionSyncCallSites handles = GeneratedOwMotionSyncCallSites.bind(resolver)) {
            return readSetting(handles, source);
        }
    }

    private static MotionSyncSettings.Setting readSetting(
            final GeneratedOwMotionSyncCallSites handles, final Object source) {
        final Object idObj = handles.sourceId().invoke(source);
        final String id = Objects.requireNonNull(
                idObj == null ? null : stringValue(handles.idValue().invoke(idObj)), "MotionSync setting id");
        final String name = Optional.ofNullable(stringValue(handles.sourceName().invoke(source)))
                .orElse("");
        final boolean ready = Boolean.TRUE.equals(handles.sourceReady().invoke(source));

        final Object postProc = handles.sourcePostProc().invoke(source);
        final MotionSyncSettings.PostProcessing postProcessing = new MotionSyncSettings.PostProcessing(
                ((Number) handles.postProcBlend().invoke(postProc)).floatValue(),
                ((Number) handles.postProcSmooth().invoke(postProc)).intValue(),
                ((Number) handles.postProcSampleRate().invoke(postProc)).floatValue());

        final Object mappingObj = handles.sourceMapping().invoke(source);
        final MotionSyncSettings.Mapping mapping = readMapping(handles, mappingObj);
        return new MotionSyncSettings.Setting(id, name, ready, postProcessing, mapping);
    }

    static MotionSyncSettings.Mapping readMapping(final VerifiedMemberResolver resolver, final Object mappingObj) {
        try (GeneratedOwMotionSyncCallSites handles = GeneratedOwMotionSyncCallSites.bind(resolver)) {
            return readMapping(handles, mappingObj);
        }
    }

    private static MotionSyncSettings.Mapping readMapping(
            final GeneratedOwMotionSyncCallSites handles, final Object mappingObj) {
        final MotionSyncSettings.SyncType syncType =
                readSyncType(handles, handles.mappingSyncType().invoke(mappingObj));
        final MotionSyncSettings.UseCaseType useCase =
                readUseCase(handles, handles.mappingUseCase().invoke(mappingObj));

        final List<MotionSyncSettings.CubismParameter> cubismParams = new ArrayList<>();
        final Object rawCubismParams = handles.mappingCubismParams().invoke(mappingObj);
        if (rawCubismParams instanceof List<?> list) {
            for (final Object cp : list) {
                if (cp == null) {
                    continue;
                }
                cubismParams.add(new MotionSyncSettings.CubismParameter(
                        new ParameterId(stringValue(handles.cubismParamId().invoke(cp))),
                        Optional.ofNullable(
                                        stringValue(handles.cubismParamName().invoke(cp)))
                                .orElse(""),
                        ((Number) handles.cubismParamMin().invoke(cp)).floatValue(),
                        ((Number) handles.cubismParamMax().invoke(cp)).floatValue(),
                        ((Number) handles.cubismParamDamper().invoke(cp)).floatValue(),
                        ((Number) handles.cubismParamSmooth().invoke(cp)).intValue()));
            }
        }

        final List<MotionSyncSettings.AudioParameter> audioParams = new ArrayList<>();
        final Object rawAudioParams = handles.mappingAudioParams().invoke(mappingObj);
        if (rawAudioParams instanceof List<?> list) {
            for (final Object ap : list) {
                if (ap == null) {
                    continue;
                }
                final Object minObj = handles.audioParamMin().invoke(ap);
                final Object maxObj = handles.audioParamMax().invoke(ap);
                audioParams.add(new MotionSyncSettings.AudioParameter(
                        stringValue(handles.audioParamId().invoke(ap)),
                        Optional.ofNullable(stringValue(handles.audioParamName().invoke(ap)))
                                .orElse(""),
                        minObj instanceof Number n ? Optional.of(n.floatValue()) : Optional.empty(),
                        maxObj instanceof Number n ? Optional.of(n.floatValue()) : Optional.empty(),
                        ((Number) handles.audioParamScale().invoke(ap)).floatValue(),
                        Boolean.TRUE.equals(handles.audioParamEnabled().invoke(ap))));
            }
        }

        final Map<String, MotionSyncSettings.MappingItem> mappingItems = new LinkedHashMap<>();
        final Object rawMap = handles.mappingMap().invoke(mappingObj);
        if (rawMap instanceof Map<?, ?> map) {
            for (final Map.Entry<?, ?> entry : map.entrySet()) {
                final String key = stringValue(entry.getKey());
                final Object itemObj = entry.getValue();
                if (key == null || key.isBlank() || itemObj == null) {
                    continue;
                }
                final String audioId = stringValue(handles.mappingItemAudioId().invoke(itemObj));
                final MotionSyncSettings.MappingType type =
                        readMappingType(handles, handles.mappingItemType().invoke(itemObj));
                final Map<ParameterId, MotionSyncSettings.MappingDetail> details = new LinkedHashMap<>();
                final Object rawDetails = handles.mappingItemDetails().invoke(itemObj);
                if (rawDetails instanceof Map<?, ?> detailMap) {
                    for (final Map.Entry<?, ?> dEntry : detailMap.entrySet()) {
                        final String paramKey = stringValue(dEntry.getKey());
                        final Object detailObj = dEntry.getValue();
                        if (paramKey == null || paramKey.isBlank() || detailObj == null) {
                            continue;
                        }
                        final String detailAudioId =
                                stringValue(handles.detailAudioId().invoke(detailObj));
                        if (handles.shapeDetailClass().isInstance(detailObj)) {
                            final float target =
                                    ((Number) handles.shapeDetailTarget().invoke(detailObj)).floatValue();
                            details.put(
                                    new ParameterId(paramKey),
                                    new MotionSyncSettings.ShapeDetail(detailAudioId, target));
                        } else if (handles.influencyDetailClass().isInstance(detailObj)) {
                            final float influence =
                                    ((Number) handles.influencyDetailInfluence().invoke(detailObj)).floatValue();
                            final float scale =
                                    ((Number) handles.influencyDetailScale().invoke(detailObj)).floatValue();
                            final boolean reverse = Boolean.TRUE.equals(
                                    handles.influencyDetailReverse().invoke(detailObj));
                            details.put(
                                    new ParameterId(paramKey),
                                    new MotionSyncSettings.InfluencyDetail(detailAudioId, influence, scale, reverse));
                        }
                    }
                }
                mappingItems.put(key, new MotionSyncSettings.MappingItem(audioId, type, details));
            }
        }

        return new MotionSyncSettings.Mapping(syncType, useCase, cubismParams, audioParams, mappingItems);
    }

    static Object toNativeSetting(final VerifiedMemberResolver resolver, final MotionSyncSettings.Setting setting) {
        try (GeneratedOwMotionSyncCallSites handles = GeneratedOwMotionSyncCallSites.bind(resolver)) {
            return toNativeSetting(handles, setting);
        }
    }

    private static Object toNativeSetting(
            final GeneratedOwMotionSyncCallSites handles, final MotionSyncSettings.Setting setting) {
        final Object nativeId = handles.settingIdCreate().construct(setting.id());
        final Object postProc = handles.postProcCreate().construct();
        handles.postProcSetBlend().invoke(postProc, setting.postProcessing().blendPercentage());
        handles.postProcSetSmooth().invoke(postProc, setting.postProcessing().smoothAmount());
        handles.postProcSetSampleRate()
                .invoke(postProc, setting.postProcessing().sampleRate());

        final Object mapping = toNativeMapping(handles, setting.mapping());

        final Object nativeSource = handles.sourceCreate().construct(nativeId, mapping, postProc);
        handles.sourceSetName().invoke(nativeSource, setting.name());
        return nativeSource;
    }

    static Object toNativeMapping(final VerifiedMemberResolver resolver, final MotionSyncSettings.Mapping mappingSpec) {
        try (GeneratedOwMotionSyncCallSites handles = GeneratedOwMotionSyncCallSites.bind(resolver)) {
            return toNativeMapping(handles, mappingSpec);
        }
    }

    private static Object toNativeMapping(
            final GeneratedOwMotionSyncCallSites handles, final MotionSyncSettings.Mapping mappingSpec) {
        final Object syncType = handles.syncTypeCri().readStatic();
        final Object mapping = handles.mappingCreate().construct(syncType);
        final Object useCase = mappingSpec.useCase() == MotionSyncSettings.UseCaseType.MOUTH
                ? handles.useCaseMouth().readStatic()
                : handles.useCaseCommon().readStatic();
        handles.mappingSetUseCase().invoke(mapping, useCase);

        // Verified MotionSync mapping accessor returns mutable Cubism parameter List<Object>.
        @SuppressWarnings("unchecked")
        final List<Object> nativeCubismParams =
                (List<Object>) handles.mappingCubismParams().invoke(mapping);
        nativeCubismParams.clear();
        for (final MotionSyncSettings.CubismParameter cp : mappingSpec.cubismParameters()) {
            nativeCubismParams.add(handles.cubismParamCreate()
                    .construct(cp.parameterId().value(), cp.min(), cp.max(), cp.name(), cp.damper(), cp.smooth()));
        }

        // Verified MotionSync mapping accessor returns mutable audio parameter List<Object>.
        @SuppressWarnings("unchecked")
        final List<Object> nativeAudioParams =
                (List<Object>) handles.mappingAudioParams().invoke(mapping);
        nativeAudioParams.clear();
        for (final MotionSyncSettings.AudioParameter ap : mappingSpec.audioParameters()) {
            nativeAudioParams.add(handles.audioParamCreate()
                    .construct(
                            ap.audioId(),
                            ap.name(),
                            ap.min().orElse(0.0f),
                            ap.max().orElse(1.0f),
                            ap.scale(),
                            ap.enabled()));
        }

        // Verified MotionSync mapping accessor returns mutable host Map<Object, Object>.
        @SuppressWarnings("unchecked")
        final Map<Object, Object> nativeMappingMap =
                (Map<Object, Object>) handles.mappingMap().invoke(mapping);
        nativeMappingMap.clear();
        for (final Map.Entry<String, MotionSyncSettings.MappingItem> entry :
                mappingSpec.mappingItems().entrySet()) {
            final MotionSyncSettings.MappingItem item = entry.getValue();
            final Object nativeItem = handles.mappingItemCreate().construct(item.audioId());
            final Object nativeType = item.type() == MotionSyncSettings.MappingType.SHAPE
                    ? handles.settingTypeShape().readStatic()
                    : handles.settingTypeInfluency().readStatic();
            handles.mappingItemSetType().invoke(nativeItem, nativeType);
            // Verified MotionSync mapping-item accessor returns mutable detail Map<Object, Object>.
            @SuppressWarnings("unchecked")
            final Map<Object, Object> nativeDetails =
                    (Map<Object, Object>) handles.mappingItemDetails().invoke(nativeItem);
            nativeDetails.clear();
            for (final Map.Entry<ParameterId, MotionSyncSettings.MappingDetail> dEntry :
                    item.details().entrySet()) {
                final MotionSyncSettings.MappingDetail detail = dEntry.getValue();
                final Object nativeDetail;
                if (detail instanceof MotionSyncSettings.ShapeDetail sd) {
                    nativeDetail = handles.shapeDetailCreate().construct(sd.audioId(), sd.target());
                } else if (detail instanceof MotionSyncSettings.InfluencyDetail id) {
                    nativeDetail = handles.influencyDetailCreate()
                            .construct(id.audioId(), id.influence(), id.scale(), id.reverse());
                } else {
                    throw new IllegalArgumentException("Unsupported MotionSync detail type: " + detail);
                }
                nativeDetails.put(dEntry.getKey().value(), nativeDetail);
            }
            nativeMappingMap.put(entry.getKey(), nativeItem);
        }
        return mapping;
    }

    private static Object resolveSettingSet(final GeneratedOwMotionSyncCallSites handles, final Object modelSource) {
        final Object set = handles.settingSet().invoke(modelSource);
        if (set == null || !handles.setClass().isInstance(set)) {
            throw new IllegalStateException("Editor model source has no CMotionSyncSettingSourceSet.");
        }
        return set;
    }

    private static void validateAllParameterReferences(
            final MotionSyncSettings.DocumentSpec spec, final Set<ParameterId> validParameters) {
        for (final MotionSyncSettings.Setting setting : spec.settings()) {
            for (final MotionSyncSettings.CubismParameter cp : setting.mapping().cubismParameters()) {
                if (!validParameters.contains(cp.parameterId())) {
                    throw new IllegalArgumentException("Unknown parameter ID in MotionSync setting '" + setting.id()
                            + "': " + cp.parameterId().value());
                }
            }
            for (final MotionSyncSettings.MappingItem item :
                    setting.mapping().mappingItems().values()) {
                for (final ParameterId paramId : item.details().keySet()) {
                    if (!validParameters.contains(paramId)) {
                        throw new IllegalArgumentException("Unknown parameter ID in MotionSync mapping '" + setting.id()
                                + "/" + item.audioId() + "': " + paramId.value());
                    }
                }
            }
        }
    }

    private static Set<ParameterId> activeParameterIds(
            final GeneratedOwMotionSyncCallSites handles, final Object model) {
        final Set<ParameterId> result = new LinkedHashSet<>();
        final Object paramSet = handles.parameterSet().invoke(model);
        final Object rawParams = paramSet == null ? null : handles.parameters().invoke(paramSet);
        if (!(rawParams instanceof List<?> params)) {
            return result;
        }
        for (final Object param : params) {
            if (param == null || !handles.parameterClass().isInstance(param)) {
                continue;
            }
            final Object idObj = handles.parameterId().invoke(param);
            final String idStr =
                    idObj == null ? null : stringValue(handles.idValue().invoke(idObj));
            if (idStr != null && !idStr.isBlank()) {
                result.add(new ParameterId(idStr));
            }
        }
        return result;
    }

    private static MotionSyncSettings.SyncType readSyncType(
            final GeneratedOwMotionSyncCallSites handles, final Object value) {
        final Object cri = handles.syncTypeCri().readStatic();
        if (Objects.equals(value, cri)) {
            return MotionSyncSettings.SyncType.CRI;
        }
        throw new IllegalStateException("Unsupported MotionSync SyncType: " + value);
    }

    private static MotionSyncSettings.UseCaseType readUseCase(
            final GeneratedOwMotionSyncCallSites handles, final Object value) {
        if (Objects.equals(value, handles.useCaseMouth().readStatic())) {
            return MotionSyncSettings.UseCaseType.MOUTH;
        }
        if (Objects.equals(value, handles.useCaseCommon().readStatic())) {
            return MotionSyncSettings.UseCaseType.COMMON;
        }
        throw new IllegalStateException("Unsupported MotionSync UseCaseType: " + value);
    }

    private static MotionSyncSettings.MappingType readMappingType(
            final GeneratedOwMotionSyncCallSites handles, final Object value) {
        if (Objects.equals(value, handles.settingTypeShape().readStatic())) {
            return MotionSyncSettings.MappingType.SHAPE;
        }
        if (Objects.equals(value, handles.settingTypeInfluency().readStatic())) {
            return MotionSyncSettings.MappingType.INFLUENCY;
        }
        throw new IllegalStateException("Unsupported MotionSync SettingType: " + value);
    }

    private static String stringValue(final Object value) {
        return value instanceof String s ? s : value == null ? null : value.toString();
    }

    private record Snapshot(List<MotionSyncSettings.Setting> settings) implements MotionSyncSettings {}

    private record BakeSnapshot(Object detachedSetting, Object bakeSetting, double sampleRate) {}

    private record TrackBakeSnapshot(String settingId, BakeSnapshot bakeSnapshot) {}

    private record BakeComputation(
            int frameCount, Map<ParameterId, List<MotionSyncSettings.BakedKeyframe>> keyframesByParam) {}
}
