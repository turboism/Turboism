package dev.turboism.adapter.cubism.editor.bridge;

import static dev.turboism.adapter.cubism.editor.bridge.ParameterControllerAliases.*;

import dev.turboism.adapter.cubism.editor.host.EditorHostThread;
import dev.turboism.adapter.cubism.editor.host.EditorModelGuard;
import dev.turboism.adapter.cubism.editor.physics.PhysicsAuthoringRuntime;
import dev.turboism.adapter.cubism.editor.transaction.EditorAuthoringTransactionCoordinator;
import dev.turboism.adapter.cubism.optimization.baking.AnimationBakingBridge;
import dev.turboism.core.runtime.work.FatalErrors;
import dev.turboism.mapping.verification.resolver.HostTableHandleBinder;
import dev.turboism.mapping.verification.resolver.VerifiedMemberResolver;
import dev.turboism.sdk.cubism.model.ParameterControllers;
import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodType;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.HashSet;
import java.util.IdentityHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.concurrent.TimeUnit;
import java.util.function.Supplier;

/** Permanent bake and non-destructive {@code PreviewSceneCache} operations for {@link NativeParameterControllerBridge}. */
final class ParameterControllerBakeAndCacheOps {

    /** Maximum frames refreshed per EDT batch when invoked from a background thread. */
    static final int PREVIEW_CACHE_BATCH_MAX_FRAMES = 16;

    /** Soft per-batch EDT execution time budget when invoked from a background thread (always advances >= 1 frame). */
    static final long PREVIEW_CACHE_BATCH_TIME_BUDGET_NANOS = TimeUnit.MILLISECONDS.toNanos(50L);

    private final ParameterControllerHostSupport support;

    ParameterControllerBakeAndCacheOps(final ParameterControllerHostSupport support) {
        this.support = Objects.requireNonNull(support, "support");
    }

    ParameterControllers.PreviewBakeResult readBake(
            final VerifiedMemberResolver resolver,
            final EditorModelGuard modelGuard,
            final EditorAuthoringTransactionCoordinator authoringCoordinator,
            final PhysicsAuthoringRuntime authoringRuntime,
            final String identity,
            final Object modelSource,
            final Object model,
            final Collection<String> headControllerGuids) {
        final Set<String> requestedGuids = normalizeRequestedHeadControllerGuids(headControllerGuids);
        support.requireParameterControllerWriteAuthorization(
                resolver, "Parameter Controllers bake requires Cubism Editor 5.2+ verified selectors.");
        return EditorHostThread.dispatch(PREVIEW_BAKE_WRITE_LABEL, () -> {
            modelGuard.requireCurrent(identity, model);
            if (authoringCoordinator != null) {
                authoringCoordinator.requireNoAmbientTransaction(PREVIEW_BAKE_WRITE_LABEL);
            }
            final ParameterControllerHostSupport.SceneAndTrack st =
                    support.requireModelSceneAndTrack(resolver, modelSource);
            return bakeOnEdt(resolver, modelGuard, authoringRuntime, identity, st.scene(), model, requestedGuids, null);
        });
    }

    ParameterControllers.PreviewBakeResult readBakeForScene(
            final VerifiedMemberResolver resolver,
            final EditorModelGuard modelGuard,
            final EditorAuthoringTransactionCoordinator authoringCoordinator,
            final PhysicsAuthoringRuntime authoringRuntime,
            final String identity,
            final Object scene,
            final Object model,
            final Collection<String> headControllerGuids,
            final Runnable afterBakeSucceeded) {
        Objects.requireNonNull(scene, "scene");
        final Set<String> requestedGuids = normalizeRequestedHeadControllerGuids(headControllerGuids);
        support.requireParameterControllerWriteAuthorization(
                resolver, "Parameter Controllers bake requires Cubism Editor 5.2+ verified selectors.");
        return EditorHostThread.dispatch(PREVIEW_BAKE_WRITE_LABEL, () -> {
            modelGuard.requireCurrent(identity, model);
            if (authoringCoordinator != null) {
                authoringCoordinator.requireNoAmbientTransaction(PREVIEW_BAKE_WRITE_LABEL);
            }
            return bakeOnEdt(
                    resolver, modelGuard, authoringRuntime, identity, scene, model, requestedGuids, afterBakeSucceeded);
        });
    }

    private static Set<String> normalizeRequestedHeadControllerGuids(final Collection<String> headControllerGuids) {
        if (headControllerGuids == null) {
            return null;
        }
        final Set<String> normalized = new LinkedHashSet<>();
        for (final String guid : headControllerGuids) {
            if (guid == null || guid.isBlank()) {
                throw new IllegalArgumentException("headControllerGuids must not contain null or blank entries.");
            }
            normalized.add(guid.trim());
        }
        return normalized;
    }

    private Object requireActiveMainFrame(final String operationLabel) {
        final Object windowHolder =
                support.handles().editorWindowHolderInstance().readStatic();
        final Object activeFrame = windowHolder == null
                ? null
                : support.handles().editorWindowHolderActiveFrame().invoke(windowHolder);
        if (activeFrame == null) {
            final String message = "Cannot execute "
                    + operationLabel
                    + " because no active Cubism Editor main window (CFrame) is available.";
            dev.turboism.runtime.log.RuntimeDiagnostics.error("parameter-controller", message, null);
            throw new IllegalStateException(message);
        }
        return activeFrame;
    }

    private ParameterControllers.PreviewBakeResult bakeOnEdt(
            final VerifiedMemberResolver resolver,
            final EditorModelGuard modelGuard,
            final PhysicsAuthoringRuntime authoringRuntime,
            final String identity,
            final Object scene,
            final Object model,
            final Set<String> requestedGuids,
            final Runnable afterBakeSucceeded) {
        if (requestedGuids != null && requestedGuids.isEmpty()) {
            modelGuard.requireCurrent(identity, model);
            return new ParameterControllers.PreviewBakeResult(0, List.of(), true);
        }
        final Object bakeUtils = support.handles().paramCtrlBakeUtilsInstance().readStatic();
        if (bakeUtils == null) {
            throw new IllegalStateException("Editor ParamCtrlBakeUtils instance is unavailable.");
        }
        final Object rawCalcGroups =
                support.handles().paramCtrlBakeUtilsBakeGroups().invoke(bakeUtils, scene);
        final List<Object> groups = new ArrayList<>();
        final List<String> headGuids = new ArrayList<>();
        final Set<String> matchedGuids = requestedGuids == null ? null : new HashSet<>();
        if (rawCalcGroups instanceof List<?> calcGroups && !calcGroups.isEmpty()) {
            final Set<Object> seenGroups = Collections.newSetFromMap(new IdentityHashMap<>());
            for (final Object info : calcGroups) {
                if (info == null) continue;
                final Object group =
                        support.handles().paramCtrlCalcGroupInfoGroupFromScene().invoke(info, scene);
                if (group == null || !seenGroups.add(group)) continue;
                final String headGuid = support.guidValue(
                        resolver, support.handles().paramCtrlGroupHeadGuid().invoke(group));
                if (requestedGuids != null) {
                    if (headGuid == null || !requestedGuids.contains(headGuid)) {
                        continue;
                    }
                    matchedGuids.add(headGuid);
                }
                groups.add(group);
                if (headGuid != null) {
                    headGuids.add(headGuid);
                }
            }
        }
        if (requestedGuids != null && matchedGuids.size() < requestedGuids.size()) {
            final List<String> missing = new ArrayList<>();
            for (final String guid : requestedGuids) {
                if (!matchedGuids.contains(guid)) {
                    missing.add(guid);
                }
            }
            throw new IllegalArgumentException(
                    "Unknown Parameter Controller calculation group headControllerGuid(s): " + missing);
        }
        if (groups.isEmpty()) {
            modelGuard.requireCurrent(identity, model);
            return new ParameterControllers.PreviewBakeResult(0, List.of(), true);
        }
        requireActiveMainFrame("Parameter Controller permanent bake");
        final AnimationBakingBridge.SessionToken sessionToken =
                AnimationBakingBridge.enterBakeSession(scene, AnimationBakingBridge.BakeKind.SCENE_BAKE);
        final ParameterControllers.PreviewBakeResult result;
        try {
            // Pass Boolean.FALSE so Cubism 5.2.00-5.3.05 executes synchronously via
            // UUMainThreadProgress.invokeNow() without modal progress dialogs or javax.swing.Timer.
            final Object rawResult =
                    support.handles().paramCtrlBakeUtilsPreviewBake().invoke(bakeUtils, scene, groups, Boolean.FALSE);
            final boolean succeeded = Boolean.TRUE.equals(rawResult);
            modelGuard.requireCurrent(identity, model);
            result = new ParameterControllers.PreviewBakeResult(groups.size(), headGuids, succeeded);
        } finally {
            AnimationBakingBridge.exitBakeSession(sessionToken);
        }
        if (result.succeeded()) {
            if (afterBakeSucceeded != null) {
                try {
                    afterBakeSucceeded.run();
                } catch (RuntimeException failure) {
                    dev.turboism.runtime.log.RuntimeDiagnostics.error(
                            "parameter-controller",
                            "Post-bake scene refresh failed safely after Parameter Controller bake",
                            failure);
                }
            }
            if (authoringRuntime != null) {
                authoringRuntime.notifyCommitted(
                        identity + ":parameter-controller:preview-bake", PREVIEW_BAKE_ACTION_NAME);
            }
        }
        return result;
    }

    boolean readHasPreviewCacheForFrame(
            final VerifiedMemberResolver resolver, final Object modelSource, final int frame) {
        if (frame < 0) {
            throw new IllegalArgumentException("frame (" + frame + ") must be >= 0");
        }
        support.requireParameterControllerReadAuthorization(
                resolver,
                "Parameter Controllers preview cache inspection requires Cubism Editor 5.2+ verified selectors.");
        return EditorHostThread.dispatch(PREVIEW_CACHE_READ_LABEL, () -> {
            final ParameterControllerHostSupport.SceneAndTrack st =
                    support.requireModelSceneAndTrack(resolver, modelSource);
            return hasPreviewCacheForFrameOnEdt(st.scene(), frame);
        });
    }

    boolean readHasPreviewCacheForFrameForScene(
            final VerifiedMemberResolver resolver, final Object scene, final int frame) {
        Objects.requireNonNull(scene, "scene");
        if (frame < 0) {
            throw new IllegalArgumentException("frame (" + frame + ") must be >= 0");
        }
        support.requireParameterControllerReadAuthorization(
                resolver,
                "Parameter Controllers preview cache inspection requires Cubism Editor 5.2+ verified selectors.");
        return EditorHostThread.dispatch(PREVIEW_CACHE_READ_LABEL, () -> hasPreviewCacheForFrameOnEdt(scene, frame));
    }

    private boolean hasPreviewCacheForFrameOnEdt(final Object scene, final int frame) {
        if (frame < 0) {
            throw new IllegalArgumentException("frame (" + frame + ") must be >= 0");
        }
        final Object bakeUtils = support.handles().paramCtrlBakeUtilsInstance().readStatic();
        if (bakeUtils == null) {
            throw new IllegalStateException("Editor ParamCtrlBakeUtils instance is unavailable.");
        }
        final Object raw =
                support.handles().paramCtrlBakeUtilsPreviewCacheFrame().invoke(bakeUtils, scene, frame);
        return Boolean.TRUE.equals(raw);
    }

    int readCountPreviewCachedFrames(
            final VerifiedMemberResolver resolver, final Object modelSource, final int startFrame, final int endFrame) {
        if (startFrame < 0) {
            throw new IllegalArgumentException("startFrame (" + startFrame + ") must be >= 0");
        }
        if (endFrame < startFrame) {
            throw new IllegalArgumentException(
                    "endFrame (" + endFrame + ") must be >= startFrame (" + startFrame + ")");
        }
        support.requireParameterControllerReadAuthorization(
                resolver,
                "Parameter Controllers preview cache inspection requires Cubism Editor 5.2+ verified selectors.");
        return EditorHostThread.dispatch(PREVIEW_CACHE_READ_LABEL, () -> {
            final ParameterControllerHostSupport.SceneAndTrack st =
                    support.requireModelSceneAndTrack(resolver, modelSource);
            return countPreviewCachedFramesOnEdt(resolver, st.scene(), startFrame, endFrame);
        });
    }

    int readCountPreviewCachedFramesForScene(
            final VerifiedMemberResolver resolver, final Object scene, final int startFrame, final int endFrame) {
        Objects.requireNonNull(scene, "scene");
        if (startFrame < 0) {
            throw new IllegalArgumentException("startFrame (" + startFrame + ") must be >= 0");
        }
        if (endFrame < startFrame) {
            throw new IllegalArgumentException(
                    "endFrame (" + endFrame + ") must be >= startFrame (" + startFrame + ")");
        }
        support.requireParameterControllerReadAuthorization(
                resolver,
                "Parameter Controllers preview cache inspection requires Cubism Editor 5.2+ verified selectors.");
        return EditorHostThread.dispatch(
                PREVIEW_CACHE_READ_LABEL, () -> countPreviewCachedFramesOnEdt(resolver, scene, startFrame, endFrame));
    }

    private int countPreviewCachedFramesOnEdt(
            final VerifiedMemberResolver resolver, final Object scene, final int startFrame, final int endFrame) {
        final Object bakeUtils = support.handles().paramCtrlBakeUtilsInstance().readStatic();
        if (bakeUtils == null) {
            throw new IllegalStateException("Editor ParamCtrlBakeUtils instance is unavailable.");
        }
        final Object intRange = createIntRange(resolver, bakeUtils, startFrame, endFrame);
        final Object raw =
                support.handles().paramCtrlBakeUtilsPreviewCacheRange().invoke(bakeUtils, scene, intRange);
        if (raw instanceof Number count) {
            return count.intValue();
        }
        throw new IllegalStateException(
                "Editor ParamCtrlBakeUtils preview cache range count returned a non-integer value.");
    }

    private static Object createIntRange(
            final VerifiedMemberResolver resolver, final Object bakeUtils, final int startFrame, final int endFrame) {
        final ClassLoader loader = bakeUtils.getClass().getClassLoader() != null
                ? bakeUtils.getClass().getClassLoader()
                : resolver.hostClassLoader();
        try {
            final MethodHandle ctor = HostTableHandleBinder.forLoader("kotlin-int-range", loader)
                    .construct("intRange.ctor", MethodType.methodType(Object.class, int.class, int.class));
            return ctor.invokeExact(startFrame, endFrame);
        } catch (Throwable e) {
            FatalErrors.rethrowIfFatal(e);
            throw new IllegalStateException(
                    "Failed to construct kotlin.ranges.IntRange(" + startFrame + ", " + endFrame + ").", e);
        }
    }

    boolean readRefreshPreviewCache(
            final VerifiedMemberResolver resolver,
            final EditorModelGuard modelGuard,
            final String identity,
            final Object modelSource,
            final Object model) {
        support.requireParameterControllerWriteAuthorization(
                resolver,
                "Parameter Controllers preview cache refresh requires Cubism Editor 5.2+ verified selectors.");
        return executeRefreshPreviewCache(
                resolver,
                modelGuard,
                identity,
                () -> support.requireModelSceneAndTrack(resolver, modelSource).scene(),
                model);
    }

    boolean readRefreshPreviewCacheForScene(
            final VerifiedMemberResolver resolver,
            final EditorModelGuard modelGuard,
            final String identity,
            final Object scene,
            final Object model) {
        Objects.requireNonNull(scene, "scene");
        support.requireParameterControllerWriteAuthorization(
                resolver,
                "Parameter Controllers preview cache refresh requires Cubism Editor 5.2+ verified selectors.");
        return executeRefreshPreviewCache(resolver, modelGuard, identity, () -> scene, model);
    }

    private boolean executeRefreshPreviewCache(
            final VerifiedMemberResolver resolver,
            final EditorModelGuard modelGuard,
            final String identity,
            final Supplier<Object> sceneOnEdt,
            final Object model) {
        if (EditorHostThread.isCurrent()) {
            return EditorHostThread.dispatch(PREVIEW_CACHE_REFRESH_LABEL, () -> {
                modelGuard.requireCurrent(identity, model);
                final PreviewCacheRefreshPlan plan =
                        preparePreviewCacheRefreshOnEdt(resolver, modelGuard, identity, sceneOnEdt.get(), model);
                if (plan == null) {
                    return true;
                }
                refreshPreviewCacheAllFramesOnEdt(modelGuard, identity, model, plan);
                return true;
            });
        }
        final PreviewCacheRefreshPlan plan = EditorHostThread.dispatch(PREVIEW_CACHE_REFRESH_LABEL, () -> {
            modelGuard.requireCurrent(identity, model);
            return preparePreviewCacheRefreshOnEdt(resolver, modelGuard, identity, sceneOnEdt.get(), model);
        });
        if (plan == null) {
            return true;
        }
        long nextFrame = plan.workspaceStart();
        while (nextFrame <= plan.workspaceEnd()) {
            if (Thread.interrupted()) {
                Thread.currentThread().interrupt();
                return false;
            }
            final long batchStartFrame = nextFrame;
            nextFrame = EditorHostThread.dispatch(
                    PREVIEW_CACHE_REFRESH_LABEL,
                    () -> refreshPreviewCacheBatchOnEdt(modelGuard, identity, model, plan, batchStartFrame));
        }
        return true;
    }

    private PreviewCacheRefreshPlan preparePreviewCacheRefreshOnEdt(
            final VerifiedMemberResolver resolver,
            final EditorModelGuard modelGuard,
            final String identity,
            final Object scene,
            final Object model) {
        final Object bakeUtils = support.handles().paramCtrlBakeUtilsInstance().readStatic();
        if (bakeUtils == null) {
            throw new IllegalStateException("Editor ParamCtrlBakeUtils instance is unavailable.");
        }
        final Object rawInstances =
                support.handles().sceneSourceSceneInstances().invoke(scene);
        Object sceneInstance = null;
        if (rawInstances instanceof List<?> instances) {
            for (final Object candidate : instances) {
                if (candidate != null) {
                    sceneInstance = candidate;
                    break;
                }
            }
        }
        if (sceneInstance == null) {
            throw new IllegalStateException(
                    "No active CSceneInstance is available for Parameter Controller preview cache refresh.");
        }
        final Object movieInfo = support.handles().sceneSourceMovieInfo().invoke(scene);
        if (movieInfo == null) {
            modelGuard.requireCurrent(identity, model);
            return null;
        }
        final Object rawStart = support.handles().movieInfoWorkspaceStart().invoke(movieInfo);
        final Object rawEnd = support.handles().movieInfoWorkspaceEnd().invoke(movieInfo);
        if (!(rawStart instanceof Number startNumber) || !(rawEnd instanceof Number endNumber)) {
            throw new IllegalStateException("Editor CMvMovieInfo workspace bounds returned a non-integer value.");
        }
        final int workspaceStart = startNumber.intValue();
        final int workspaceEnd = endNumber.intValue();
        if (workspaceEnd < workspaceStart) {
            modelGuard.requireCurrent(identity, model);
            return null;
        }
        final long totalFrames = (long) workspaceEnd - (long) workspaceStart + 1L;
        final Object intRange = createIntRange(resolver, bakeUtils, workspaceStart, workspaceEnd);
        final Object rawCached =
                support.handles().paramCtrlBakeUtilsPreviewCacheRange().invoke(bakeUtils, scene, intRange);
        if (!(rawCached instanceof Number cachedNumber)) {
            throw new IllegalStateException(
                    "Editor ParamCtrlBakeUtils preview cache range count returned a non-integer value.");
        }
        if (totalFrames - cachedNumber.intValue() <= 0L) {
            modelGuard.requireCurrent(identity, model);
            return null;
        }
        return new PreviewCacheRefreshPlan(scene, bakeUtils, sceneInstance, workspaceStart, workspaceEnd);
    }

    private void refreshPreviewCacheAllFramesOnEdt(
            final EditorModelGuard modelGuard,
            final String identity,
            final Object model,
            final PreviewCacheRefreshPlan plan) {
        final AnimationBakingBridge.SessionToken sessionToken =
                AnimationBakingBridge.enterBakeSession(plan.scene(), AnimationBakingBridge.BakeKind.SCENE_BAKE);
        try {
            for (long frame = plan.workspaceStart(); frame <= plan.workspaceEnd(); frame++) {
                support.handles()
                        .paramCtrlBakeUtilsRefreshPreviewCacheFrame()
                        .invoke(plan.bakeUtils(), plan.sceneInstance(), (int) frame);
            }
            modelGuard.requireCurrent(identity, model);
        } finally {
            AnimationBakingBridge.exitBakeSession(sessionToken);
        }
    }

    private long refreshPreviewCacheBatchOnEdt(
            final EditorModelGuard modelGuard,
            final String identity,
            final Object model,
            final PreviewCacheRefreshPlan plan,
            final long batchStartFrame) {
        modelGuard.requireCurrent(identity, model);
        final AnimationBakingBridge.SessionToken sessionToken =
                AnimationBakingBridge.enterBakeSession(plan.scene(), AnimationBakingBridge.BakeKind.SCENE_BAKE);
        long nextFrame = batchStartFrame;
        try {
            final long batchStartNanos = System.nanoTime();
            int processedInBatch = 0;
            while (nextFrame <= plan.workspaceEnd()) {
                support.handles()
                        .paramCtrlBakeUtilsRefreshPreviewCacheFrame()
                        .invoke(plan.bakeUtils(), plan.sceneInstance(), (int) nextFrame);
                nextFrame++;
                processedInBatch++;
                if (processedInBatch >= PREVIEW_CACHE_BATCH_MAX_FRAMES) {
                    break;
                }
                if (PREVIEW_CACHE_BATCH_TIME_BUDGET_NANOS > 0L
                        && (System.nanoTime() - batchStartNanos) >= PREVIEW_CACHE_BATCH_TIME_BUDGET_NANOS) {
                    break;
                }
            }
            modelGuard.requireCurrent(identity, model);
        } finally {
            AnimationBakingBridge.exitBakeSession(sessionToken);
        }
        return nextFrame;
    }

    private record PreviewCacheRefreshPlan(
            Object scene, Object bakeUtils, Object sceneInstance, int workspaceStart, int workspaceEnd) {}

    void readClearPreviewCache(
            final VerifiedMemberResolver resolver,
            final EditorModelGuard modelGuard,
            final String identity,
            final Object modelSource,
            final Object model) {
        support.requireParameterControllerWriteAuthorization(
                resolver,
                "Parameter Controllers preview cache invalidation requires Cubism Editor 5.2+ verified selectors.");
        EditorHostThread.dispatch(PREVIEW_CACHE_CLEAR_LABEL, () -> {
            modelGuard.requireCurrent(identity, model);
            final ParameterControllerHostSupport.SceneAndTrack st =
                    support.requireModelSceneAndTrack(resolver, modelSource);
            clearPreviewCacheOnEdt(modelGuard, identity, st.scene(), model);
            return null;
        });
    }

    void readClearPreviewCacheForScene(
            final VerifiedMemberResolver resolver,
            final EditorModelGuard modelGuard,
            final String identity,
            final Object scene,
            final Object model) {
        Objects.requireNonNull(scene, "scene");
        support.requireParameterControllerWriteAuthorization(
                resolver,
                "Parameter Controllers preview cache invalidation requires Cubism Editor 5.2+ verified selectors.");
        EditorHostThread.dispatch(PREVIEW_CACHE_CLEAR_LABEL, () -> {
            modelGuard.requireCurrent(identity, model);
            clearPreviewCacheOnEdt(modelGuard, identity, scene, model);
            return null;
        });
    }

    private void clearPreviewCacheOnEdt(
            final EditorModelGuard modelGuard, final String identity, final Object scene, final Object model) {
        final Object bakeUtils = support.handles().paramCtrlBakeUtilsInstance().readStatic();
        if (bakeUtils == null) {
            throw new IllegalStateException("Editor ParamCtrlBakeUtils instance is unavailable.");
        }
        support.handles().paramCtrlBakeUtilsClearPreviewCache().invoke(bakeUtils, scene);
        modelGuard.requireCurrent(identity, model);
    }
}
