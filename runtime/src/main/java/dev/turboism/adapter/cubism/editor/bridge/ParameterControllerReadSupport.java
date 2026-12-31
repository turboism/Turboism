package dev.turboism.adapter.cubism.editor.bridge;

import static dev.turboism.adapter.cubism.editor.bridge.ParameterControllerAliases.*;

import dev.turboism.adapter.cubism.editor.host.EditorHostThread;
import dev.turboism.adapter.cubism.editor.host.EditorModelGuard;
import dev.turboism.adapter.cubism.editor.physics.PhysicsAuthoringRuntime;
import dev.turboism.adapter.cubism.editor.transaction.EditorAuthoringTransactionCoordinator;
import dev.turboism.adapter.cubism.optimization.baking.AnimationBakingBridge;
import dev.turboism.core.runtime.work.FatalErrors;
import dev.turboism.mapping.verification.HostTableHandleBinder;
import dev.turboism.mapping.verification.VerifiedMemberResolver;
import dev.turboism.sdk.cubism.id.ParameterId;
import dev.turboism.sdk.cubism.model.Color;
import dev.turboism.sdk.cubism.model.ParameterControllerKind;
import dev.turboism.sdk.cubism.model.ParameterControllerMarker;
import dev.turboism.sdk.cubism.model.ParameterControllerPoint;
import dev.turboism.sdk.cubism.model.ParameterControllerTargetTracking;
import dev.turboism.sdk.cubism.model.ParameterControllers;
import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodType;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.HashSet;
import java.util.IdentityHashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.NoSuchElementException;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;

/** Read-side projections and preview bake for {@link NativeParameterControllerBridge}. */
abstract class ParameterControllerReadSupport extends ParameterControllerHostSupport {

    ParameterControllerReadSupport(final VerifiedMemberResolver resolver) {
        super(resolver);
    }

    /**
     * Checks whether the given native animation track supports Parameter Controllers.
     *
     * @param track native track object
     * @return {@code true} if the track is a Parameter Controller supported track
     */
    public boolean isParamCtrlSupportedTrack(final Object track) {
        return readIsParamCtrlSupportedTrack(resolver, track);
    }

    /**
     * Performs list controllers on the active editor adapter.
     *
     * @param modelSource model source
     * @return list controllers result
     */
    public List<ParameterControllerMarker> listControllers(final Object modelSource) {
        return readListControllers(resolver, modelSource);
    }

    /**
     * Lists Parameter Controller markers for a specific animation track.
     *
     * @param track native animation track
     * @return immutable list of Parameter Controller markers
     */
    public List<ParameterControllerMarker> listControllersForTrack(final Object track) {
        return readListControllersForTrack(resolver, track);
    }

    /**
     * Performs list points on the active editor adapter.
     *
     * @param modelSource model source
     * @return list points result
     */
    public List<ParameterControllerPoint> listPoints(final Object modelSource) {
        return readListPoints(resolver, modelSource);
    }

    /**
     * Lists Parameter Controller points for a specific animation track.
     *
     * @param track native animation track
     * @return immutable list of Parameter Controller points
     */
    public List<ParameterControllerPoint> listPointsForTrack(final Object track) {
        return readListPointsForTrack(resolver, track);
    }

    /**
     * Performs headless permanent bake on the active editor adapter for all calculation groups.
     *
     * @param modelGuard model guard
     * @param authoringCoordinator authoring coordinator
     * @param authoringRuntime authoring runtime
     * @param identity identity
     * @param modelSource model source
     * @param model model
     * @return permanent bake result
     */
    public ParameterControllers.PreviewBakeResult bake(
            final EditorModelGuard modelGuard,
            final EditorAuthoringTransactionCoordinator authoringCoordinator,
            final PhysicsAuthoringRuntime authoringRuntime,
            final String identity,
            final Object modelSource,
            final Object model) {
        return readBake(
                resolver, modelGuard, authoringCoordinator, authoringRuntime, identity, modelSource, model, null);
    }

    /**
     * Performs headless permanent bake on the active editor adapter for the specified calculation
     * groups identified by {@code headControllerGuids}.
     *
     * @param modelGuard model guard
     * @param authoringCoordinator authoring coordinator
     * @param authoringRuntime authoring runtime
     * @param identity identity
     * @param modelSource model source
     * @param model model
     * @param headControllerGuids non-null collection of head controller GUIDs to bake
     * @return permanent bake result
     */
    public ParameterControllers.PreviewBakeResult bake(
            final EditorModelGuard modelGuard,
            final EditorAuthoringTransactionCoordinator authoringCoordinator,
            final PhysicsAuthoringRuntime authoringRuntime,
            final String identity,
            final Object modelSource,
            final Object model,
            final Collection<String> headControllerGuids) {
        Objects.requireNonNull(headControllerGuids, "headControllerGuids");
        return readBake(
                resolver,
                modelGuard,
                authoringCoordinator,
                authoringRuntime,
                identity,
                modelSource,
                model,
                headControllerGuids);
    }

    /**
     * Performs preview bake on the active editor adapter (delegates to headless permanent bake).
     *
     * @param modelGuard model guard
     * @param authoringCoordinator authoring coordinator
     * @param authoringRuntime authoring runtime
     * @param identity identity
     * @param modelSource model source
     * @param model model
     * @return preview bake result
     */
    public ParameterControllers.PreviewBakeResult previewBake(
            final EditorModelGuard modelGuard,
            final EditorAuthoringTransactionCoordinator authoringCoordinator,
            final PhysicsAuthoringRuntime authoringRuntime,
            final String identity,
            final Object modelSource,
            final Object model) {
        return bake(modelGuard, authoringCoordinator, authoringRuntime, identity, modelSource, model);
    }

    /**
     * Runs Parameter Controllers headless permanent bake for a specific animation scene.
     *
     * @param modelGuard model guard
     * @param authoringCoordinator authoring coordinator
     * @param authoringRuntime authoring runtime
     * @param identity document identity
     * @param scene native scene object
     * @param model native model object
     * @return bake result
     */
    public ParameterControllers.PreviewBakeResult previewBakeForScene(
            final EditorModelGuard modelGuard,
            final EditorAuthoringTransactionCoordinator authoringCoordinator,
            final PhysicsAuthoringRuntime authoringRuntime,
            final String identity,
            final Object scene,
            final Object model) {
        return bakeForScene(modelGuard, authoringCoordinator, authoringRuntime, identity, scene, model, null, null);
    }

    /**
     * Runs Parameter Controllers headless permanent bake for a specific animation scene with an
     * optional post-bake callback invoked on the EDT before semantic commit notification when
     * baking succeeds.
     *
     * @param modelGuard model guard
     * @param authoringCoordinator authoring coordinator
     * @param authoringRuntime authoring runtime
     * @param identity document identity
     * @param scene native scene object
     * @param model native model object
     * @param afterBakeSucceeded optional callback invoked on the EDT after a successful bake
     * @return bake result
     */
    public ParameterControllers.PreviewBakeResult previewBakeForScene(
            final EditorModelGuard modelGuard,
            final EditorAuthoringTransactionCoordinator authoringCoordinator,
            final PhysicsAuthoringRuntime authoringRuntime,
            final String identity,
            final Object scene,
            final Object model,
            final Runnable afterBakeSucceeded) {
        return bakeForScene(
                modelGuard, authoringCoordinator, authoringRuntime, identity, scene, model, null, afterBakeSucceeded);
    }

    /**
     * Runs Parameter Controllers headless permanent bake for a specific animation scene, optionally
     * filtered to {@code headControllerGuids}.
     *
     * @param modelGuard model guard
     * @param authoringCoordinator authoring coordinator
     * @param authoringRuntime authoring runtime
     * @param identity document identity
     * @param scene native scene object
     * @param model native model object
     * @param headControllerGuids optional collection of head controller GUIDs ({@code null} bakes all)
     * @param afterBakeSucceeded optional callback invoked on the EDT after a successful bake
     * @return bake result
     */
    public ParameterControllers.PreviewBakeResult bakeForScene(
            final EditorModelGuard modelGuard,
            final EditorAuthoringTransactionCoordinator authoringCoordinator,
            final PhysicsAuthoringRuntime authoringRuntime,
            final String identity,
            final Object scene,
            final Object model,
            final Collection<String> headControllerGuids,
            final Runnable afterBakeSucceeded) {
        return readBakeForScene(
                resolver,
                modelGuard,
                authoringCoordinator,
                authoringRuntime,
                identity,
                scene,
                model,
                headControllerGuids,
                afterBakeSucceeded);
    }

    /**
     * Checks whether the host {@code PreviewSceneCache} has a valid preview cache for {@code frame}
     * on the active model's scene.
     *
     * @param modelSource native model source
     * @param frame zero-based frame index
     * @return {@code true} if cached
     */
    public boolean hasPreviewCacheForFrame(final Object modelSource, final int frame) {
        return readHasPreviewCacheForFrame(resolver, modelSource, frame);
    }

    /**
     * Checks whether the host {@code PreviewSceneCache} has a valid preview cache for {@code frame}
     * on a specific animation scene.
     *
     * @param scene native scene source
     * @param frame zero-based frame index
     * @return {@code true} if cached
     */
    public boolean hasPreviewCacheForFrameForScene(final Object scene, final int frame) {
        return readHasPreviewCacheForFrameForScene(resolver, scene, frame);
    }

    /**
     * Counts cached frames in {@code [startFrame, endFrame]} in the host {@code PreviewSceneCache}
     * for the active model's scene.
     *
     * @param modelSource native model source
     * @param startFrame inclusive start frame
     * @param endFrame inclusive end frame
     * @return count of cached frames
     */
    public int countPreviewCachedFrames(final Object modelSource, final int startFrame, final int endFrame) {
        return readCountPreviewCachedFrames(resolver, modelSource, startFrame, endFrame);
    }

    /**
     * Counts cached frames in {@code [startFrame, endFrame]} in the host {@code PreviewSceneCache}
     * for a specific animation scene.
     *
     * @param scene native scene source
     * @param startFrame inclusive start frame
     * @param endFrame inclusive end frame
     * @return count of cached frames
     */
    public int countPreviewCachedFramesForScene(final Object scene, final int startFrame, final int endFrame) {
        return readCountPreviewCachedFramesForScene(resolver, scene, startFrame, endFrame);
    }

    /**
     * Refreshes the non-destructive host {@code PreviewSceneCache} for the active model's scene.
     *
     * @param modelGuard model guard
     * @param identity document identity
     * @param modelSource native model source
     * @param model native model
     * @return {@code true} if refresh succeeded
     */
    public boolean refreshPreviewCache(
            final EditorModelGuard modelGuard, final String identity, final Object modelSource, final Object model) {
        return readRefreshPreviewCache(resolver, modelGuard, identity, modelSource, model);
    }

    /**
     * Refreshes the non-destructive host {@code PreviewSceneCache} for a specific animation scene.
     *
     * @param modelGuard model guard
     * @param identity document identity
     * @param scene native scene source
     * @param model native model
     * @return {@code true} if refresh succeeded
     */
    public boolean refreshPreviewCacheForScene(
            final EditorModelGuard modelGuard, final String identity, final Object scene, final Object model) {
        return readRefreshPreviewCacheForScene(resolver, modelGuard, identity, scene, model);
    }

    /**
     * Clears the non-destructive host {@code PreviewSceneCache} for the active model's scene.
     *
     * @param modelGuard model guard
     * @param identity document identity
     * @param modelSource native model source
     * @param model native model
     */
    public void clearPreviewCache(
            final EditorModelGuard modelGuard, final String identity, final Object modelSource, final Object model) {
        readClearPreviewCache(resolver, modelGuard, identity, modelSource, model);
    }

    /**
     * Clears the non-destructive host {@code PreviewSceneCache} for a specific animation scene.
     *
     * @param modelGuard model guard
     * @param identity document identity
     * @param scene native scene source
     * @param model native model
     */
    public void clearPreviewCacheForScene(
            final EditorModelGuard modelGuard, final String identity, final Object scene, final Object model) {
        readClearPreviewCacheForScene(resolver, modelGuard, identity, scene, model);
    }

    /**
     * Performs export json on the active editor adapter.
     *
     * @param modelSource model source
     * @return export json result
     */
    public String exportJson(final Object modelSource) {
        return readExportJsonForTrack(resolver, requireModelTrack(resolver, modelSource));
    }

    /**
     * Exports Parameter Controllers JSON for a specific animation track.
     *
     * @param track native animation track
     * @return serialized JSON string
     */
    public String exportJsonForTrack(final Object track) {
        return readExportJsonForTrack(resolver, track);
    }

    /**
     * Performs calculation order on the active editor adapter.
     *
     * @param modelSource model source
     * @return calculation order result
     */
    public List<ParameterControllers.CalculationOrderEntry> calculationOrder(final Object modelSource) {
        return readCalculationOrder(resolver, modelSource);
    }

    /**
     * Lists the Parameter Controller calculation order entries for a specific animation scene.
     *
     * @param scene native scene object
     * @return immutable list of calculation order entries
     */
    public List<ParameterControllers.CalculationOrderEntry> calculationOrderForScene(final Object scene) {
        return readCalculationOrderForScene(resolver, scene);
    }

    boolean readIsParamCtrlSupportedTrack(final VerifiedMemberResolver resolver, final Object track) {
        return track != null && handles().paramCtrlTrackSourceClass().isInstance(track);
    }

    List<ParameterControllerMarker> readListControllers(
            final VerifiedMemberResolver resolver, final Object modelSource) {
        final Object track = findModelTrack(resolver, modelSource);
        return readListControllersForTrack(resolver, track);
    }

    List<ParameterControllerMarker> readListControllersForTrack(
            final VerifiedMemberResolver resolver, final Object track) {
        if (track == null) {
            return List.of();
        }
        final Object groupSet = handles().paramCtrlTrackSourceGroupSet().invoke(track);
        if (groupSet == null || !handles().paramCtrlGroupSetClass().isInstance(groupSet)) {
            return List.of();
        }
        final Map<String, Double> weights = readGroupWeights(resolver, track);
        final Object rawMarkers = handles().paramCtrlGroupSetMarkers().invoke(groupSet);
        if (!(rawMarkers instanceof List<?> markers)) {
            return List.of();
        }
        final boolean canReadSelectLock = supportsSelectLock(resolver);
        final List<ParameterControllerMarker> out = new ArrayList<>();
        for (final Object marker : markers) {
            if (marker == null || !handles().paramCtrlMarkerClass().isInstance(marker)) continue;
            final String guid =
                    guidValue(resolver, handles().paramCtrlMarkerGuid().invoke(marker));
            if (guid == null) continue;
            final String name = stringOrEmpty(handles().paramCtrlMarkerName().invoke(marker));
            final ParameterControllerKind kind =
                    handles().paramCtrlLineMarkerClass().isInstance(marker)
                            ? ParameterControllerKind.DIRECTION
                            : ParameterControllerKind.SINGLE_POINT;
            final boolean standAlone =
                    Boolean.TRUE.equals(handles().paramCtrlMarkerStandAlone().invoke(marker));
            final List<ParameterId> controlParams = readControlParamIds(resolver, marker);
            final List<String> pointIds = readPointGuids(resolver, marker);
            final Object assessor = handles().paramCtrlMarkerTargetAssessor().invoke(marker);
            final ParameterControllerTargetTracking tracking =
                    readTargetTracking(resolver, assessor, resolveMarkerWeight(weights, guid));
            final Optional<Color> pointColor = readPointColor(resolver, marker);
            final Optional<Boolean> selectLock = canReadSelectLock
                    ? Optional.of(Boolean.TRUE.equals(
                            handles().paramCtrlMarkerSelectLock().invoke(marker)))
                    : Optional.empty();
            out.add(new MarkerRecord(
                    guid,
                    name,
                    kind,
                    standAlone,
                    controlParams,
                    pointIds,
                    Optional.ofNullable(tracking),
                    pointColor,
                    selectLock));
        }
        return List.copyOf(out);
    }

    List<ParameterControllerPoint> readListPoints(final VerifiedMemberResolver resolver, final Object modelSource) {
        requireParameterControllerReadAuthorization(
                resolver, "Parameter Controllers point inspection requires Cubism Editor 5.2+ verified selectors.");
        final Object track = findModelTrack(resolver, modelSource);
        return readListPointsForTrack(resolver, track);
    }

    List<ParameterControllerPoint> readListPointsForTrack(final VerifiedMemberResolver resolver, final Object track) {
        requireParameterControllerReadAuthorization(
                resolver, "Parameter Controllers point inspection requires Cubism Editor 5.2+ verified selectors.");
        if (track == null) {
            return List.of();
        }
        final Object groupSet = handles().paramCtrlTrackSourceGroupSet().invoke(track);
        if (groupSet == null || !handles().paramCtrlGroupSetClass().isInstance(groupSet)) {
            return List.of();
        }
        final Object rawPoints = handles().paramCtrlGroupSetPointList().invoke(groupSet);
        if (!(rawPoints instanceof List<?> points)) {
            return List.of();
        }
        final List<ParameterControllerPoint> out = new ArrayList<>(points.size());
        for (final Object point : points) {
            if (point == null) continue;
            final ParameterControllerPoint projected = projectPoint(resolver, point);
            if (projected != null) {
                out.add(projected);
            }
        }
        return List.copyOf(out);
    }

    String readExportJsonForTrack(final VerifiedMemberResolver resolver, final Object track) {
        Objects.requireNonNull(track, "track");
        final Object groupSet = requireGroupSet(resolver, track);
        final Object serializer = handles().paramCtrlJsonSerializerCreate().construct();
        final Object raw = handles().paramCtrlJsonSerializerExport().invoke(serializer, groupSet);
        if (!(raw instanceof String json)) {
            throw new IllegalStateException("Editor parameter controller JSON serializer returned a non-string value.");
        }
        return json;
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
        requireParameterControllerWriteAuthorization(
                resolver, "Parameter Controllers bake requires Cubism Editor 5.2+ verified selectors.");
        return EditorHostThread.dispatch(PREVIEW_BAKE_WRITE_LABEL, () -> {
            modelGuard.requireCurrent(identity, model);
            if (authoringCoordinator != null) {
                authoringCoordinator.requireNoAmbientTransaction(PREVIEW_BAKE_WRITE_LABEL);
            }
            final SceneAndTrack st = requireModelSceneAndTrack(resolver, modelSource);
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
        requireParameterControllerWriteAuthorization(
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
        final Object windowHolder = handles().editorWindowHolderInstance().readStatic();
        final Object activeFrame = windowHolder == null
                ? null
                : handles().editorWindowHolderActiveFrame().invoke(windowHolder);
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
        final Object bakeUtils = handles().paramCtrlBakeUtilsInstance().readStatic();
        if (bakeUtils == null) {
            throw new IllegalStateException("Editor ParamCtrlBakeUtils instance is unavailable.");
        }
        final Object rawCalcGroups = handles().paramCtrlBakeUtilsBakeGroups().invoke(bakeUtils, scene);
        final List<Object> groups = new ArrayList<>();
        final List<String> headGuids = new ArrayList<>();
        final Set<String> matchedGuids = requestedGuids == null ? null : new HashSet<>();
        if (rawCalcGroups instanceof List<?> calcGroups && !calcGroups.isEmpty()) {
            final Set<Object> seenGroups = Collections.newSetFromMap(new IdentityHashMap<>());
            for (final Object info : calcGroups) {
                if (info == null) continue;
                final Object group =
                        handles().paramCtrlCalcGroupInfoGroupFromScene().invoke(info, scene);
                if (group == null || !seenGroups.add(group)) continue;
                final String headGuid =
                        guidValue(resolver, handles().paramCtrlGroupHeadGuid().invoke(group));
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
                    handles().paramCtrlBakeUtilsPreviewBake().invoke(bakeUtils, scene, groups, Boolean.FALSE);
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
        requireParameterControllerReadAuthorization(
                resolver,
                "Parameter Controllers preview cache inspection requires Cubism Editor 5.2+ verified selectors.");
        return EditorHostThread.dispatch(PREVIEW_CACHE_READ_LABEL, () -> {
            final SceneAndTrack st = requireModelSceneAndTrack(resolver, modelSource);
            return hasPreviewCacheForFrameOnEdt(st.scene(), frame);
        });
    }

    boolean readHasPreviewCacheForFrameForScene(
            final VerifiedMemberResolver resolver, final Object scene, final int frame) {
        Objects.requireNonNull(scene, "scene");
        if (frame < 0) {
            throw new IllegalArgumentException("frame (" + frame + ") must be >= 0");
        }
        requireParameterControllerReadAuthorization(
                resolver,
                "Parameter Controllers preview cache inspection requires Cubism Editor 5.2+ verified selectors.");
        return EditorHostThread.dispatch(PREVIEW_CACHE_READ_LABEL, () -> hasPreviewCacheForFrameOnEdt(scene, frame));
    }

    private boolean hasPreviewCacheForFrameOnEdt(final Object scene, final int frame) {
        if (frame < 0) {
            throw new IllegalArgumentException("frame (" + frame + ") must be >= 0");
        }
        final Object bakeUtils = handles().paramCtrlBakeUtilsInstance().readStatic();
        if (bakeUtils == null) {
            throw new IllegalStateException("Editor ParamCtrlBakeUtils instance is unavailable.");
        }
        final Object raw = handles().paramCtrlBakeUtilsPreviewCacheFrame().invoke(bakeUtils, scene, frame);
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
        requireParameterControllerReadAuthorization(
                resolver,
                "Parameter Controllers preview cache inspection requires Cubism Editor 5.2+ verified selectors.");
        return EditorHostThread.dispatch(PREVIEW_CACHE_READ_LABEL, () -> {
            final SceneAndTrack st = requireModelSceneAndTrack(resolver, modelSource);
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
        requireParameterControllerReadAuthorization(
                resolver,
                "Parameter Controllers preview cache inspection requires Cubism Editor 5.2+ verified selectors.");
        return EditorHostThread.dispatch(
                PREVIEW_CACHE_READ_LABEL, () -> countPreviewCachedFramesOnEdt(resolver, scene, startFrame, endFrame));
    }

    private int countPreviewCachedFramesOnEdt(
            final VerifiedMemberResolver resolver, final Object scene, final int startFrame, final int endFrame) {
        final Object bakeUtils = handles().paramCtrlBakeUtilsInstance().readStatic();
        if (bakeUtils == null) {
            throw new IllegalStateException("Editor ParamCtrlBakeUtils instance is unavailable.");
        }
        final Object intRange = createIntRange(resolver, bakeUtils, startFrame, endFrame);
        final Object raw = handles().paramCtrlBakeUtilsPreviewCacheRange().invoke(bakeUtils, scene, intRange);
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
        requireParameterControllerWriteAuthorization(
                resolver,
                "Parameter Controllers preview cache refresh requires Cubism Editor 5.2+ verified selectors.");
        return EditorHostThread.dispatch(PREVIEW_CACHE_REFRESH_LABEL, () -> {
            modelGuard.requireCurrent(identity, model);
            final SceneAndTrack st = requireModelSceneAndTrack(resolver, modelSource);
            return refreshPreviewCacheOnEdt(modelGuard, identity, st.scene(), model);
        });
    }

    boolean readRefreshPreviewCacheForScene(
            final VerifiedMemberResolver resolver,
            final EditorModelGuard modelGuard,
            final String identity,
            final Object scene,
            final Object model) {
        Objects.requireNonNull(scene, "scene");
        requireParameterControllerWriteAuthorization(
                resolver,
                "Parameter Controllers preview cache refresh requires Cubism Editor 5.2+ verified selectors.");
        return EditorHostThread.dispatch(PREVIEW_CACHE_REFRESH_LABEL, () -> {
            modelGuard.requireCurrent(identity, model);
            return refreshPreviewCacheOnEdt(modelGuard, identity, scene, model);
        });
    }

    private boolean refreshPreviewCacheOnEdt(
            final EditorModelGuard modelGuard, final String identity, final Object scene, final Object model) {
        final Object bakeUtils = handles().paramCtrlBakeUtilsInstance().readStatic();
        if (bakeUtils == null) {
            throw new IllegalStateException("Editor ParamCtrlBakeUtils instance is unavailable.");
        }
        requireActiveMainFrame("Parameter Controller preview cache refresh");
        final Object rawInstances = handles().sceneSourceSceneInstances().invoke(scene);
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
        final Object rawResult =
                handles().paramCtrlBakeUtilsRefreshPreviewCache().invoke(bakeUtils, sceneInstance);
        modelGuard.requireCurrent(identity, model);
        return Boolean.TRUE.equals(rawResult);
    }

    void readClearPreviewCache(
            final VerifiedMemberResolver resolver,
            final EditorModelGuard modelGuard,
            final String identity,
            final Object modelSource,
            final Object model) {
        requireParameterControllerWriteAuthorization(
                resolver,
                "Parameter Controllers preview cache invalidation requires Cubism Editor 5.2+ verified selectors.");
        EditorHostThread.dispatch(PREVIEW_CACHE_CLEAR_LABEL, () -> {
            modelGuard.requireCurrent(identity, model);
            final SceneAndTrack st = requireModelSceneAndTrack(resolver, modelSource);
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
        requireParameterControllerWriteAuthorization(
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
        final Object bakeUtils = handles().paramCtrlBakeUtilsInstance().readStatic();
        if (bakeUtils == null) {
            throw new IllegalStateException("Editor ParamCtrlBakeUtils instance is unavailable.");
        }
        handles().paramCtrlBakeUtilsClearPreviewCache().invoke(bakeUtils, scene);
        modelGuard.requireCurrent(identity, model);
    }

    private void requireParameterControllerReadAuthorization(
            final VerifiedMemberResolver resolver, final String message) {
        if (!resolver.authorizesFeature(
                dev.turboism.mapping.verification.selector.EditorParameterControllerReadSelectorContract
                        .ADAPTER_SLICE_ID,
                dev.turboism.mapping.verification.selector.EditorParameterControllerReadSelectorContract.CAPABILITY_ID,
                dev.turboism.mapping.verification.selector.EditorParameterControllerReadSelectorContract
                        .REQUIRED_ALIASES)) {
            throw new UnsupportedOperationException(message);
        }
    }

    private void requireParameterControllerWriteAuthorization(
            final VerifiedMemberResolver resolver, final String message) {
        if (!resolver.authorizesFeature(
                dev.turboism.mapping.verification.selector.EditorParameterControllerWriteSelectorContract
                        .ADAPTER_SLICE_ID,
                dev.turboism.mapping.verification.selector.EditorParameterControllerWriteSelectorContract.CAPABILITY_ID,
                dev.turboism.mapping.verification.selector.EditorParameterControllerWriteSelectorContract
                        .REQUIRED_ALIASES)) {
            throw new UnsupportedOperationException(message);
        }
    }

    List<String> markerSignatures(final VerifiedMemberResolver resolver, final Object groupSet) {
        final Object rawMarkers = handles().paramCtrlGroupSetMarkers().invoke(groupSet);
        if (!(rawMarkers instanceof List<?> markers)) {
            return List.of();
        }
        final List<String> signatures = new ArrayList<>(markers.size());
        for (final Object marker : markers) {
            if (marker == null || !handles().paramCtrlMarkerClass().isInstance(marker)) continue;
            final String guid =
                    guidValue(resolver, handles().paramCtrlMarkerGuid().invoke(marker));
            final String name = stringOrEmpty(handles().paramCtrlMarkerName().invoke(marker));
            signatures.add((guid == null ? "" : guid) + ":" + name);
        }
        return List.copyOf(signatures);
    }

    boolean verifyImportApplied(
            final VerifiedMemberResolver resolver,
            final Object groupSet,
            final List<String> beforeMarkerSignatures,
            final String json,
            final boolean undoReturned) {
        final Object rawMarkers = handles().paramCtrlGroupSetMarkers().invoke(groupSet);
        if (!(rawMarkers instanceof List<?>)) {
            return false;
        }
        final List<String> afterMarkerSignatures = markerSignatures(resolver, groupSet);
        if (!afterMarkerSignatures.equals(beforeMarkerSignatures)) {
            return true;
        }
        if (!undoReturned) {
            return false;
        }
        // Re-importing an identical non-empty payload may keep the same GUID/name set while still
        // returning a valid native Undo; confirm at least one existing marker appears in the payload.
        for (final String signature : afterMarkerSignatures) {
            final int sep = signature.indexOf(':');
            final String guid = sep >= 0 ? signature.substring(0, sep) : signature;
            final String name = sep >= 0 ? signature.substring(sep + 1) : "";
            if ((!guid.isEmpty() && json.contains(guid)) || (!name.isEmpty() && json.contains(name))) {
                return true;
            }
        }
        return false;
    }

    List<ParameterControllers.CalculationOrderEntry> readCalculationOrder(
            final VerifiedMemberResolver resolver, final Object modelSource) {
        requireParameterControllerReadAuthorization(
                resolver,
                "Parameter Controllers calculation order read requires Cubism Editor 5.2+ verified selectors.");
        final SceneAndTrack st = findModelSceneAndTrack(resolver, modelSource);
        if (st == null) {
            return List.of();
        }
        return readCalculationOrderForScene(resolver, st.scene());
    }

    List<ParameterControllers.CalculationOrderEntry> readCalculationOrderForScene(
            final VerifiedMemberResolver resolver, final Object scene) {
        requireParameterControllerReadAuthorization(
                resolver,
                "Parameter Controllers calculation order read requires Cubism Editor 5.2+ verified selectors.");
        if (scene == null) {
            return List.of();
        }
        final Object calcOrderSet = handles().sceneSourceParamCtrlCalcOrderSet().invoke(scene);
        if (calcOrderSet == null) {
            return List.of();
        }
        handles().paramCtrlCalcOrderSetRefresh().invoke(calcOrderSet, scene);
        return readCalculationOrderEntries(resolver, scene, calcOrderSet);
    }

    PreparedCalculationOrder prepareCalculationOrder(
            final VerifiedMemberResolver resolver,
            final Object scene,
            final Object calcOrderSet,
            final List<ParameterControllers.CalculationOrderUpdate> order) {
        handles().paramCtrlCalcOrderSetRefresh().invoke(calcOrderSet, scene);
        final Object rawList = handles().paramCtrlCalcOrderSetList().invoke(calcOrderSet);
        if (!(rawList instanceof List<?> existingInfos)) {
            throw new IllegalStateException("Editor calculation order list is unavailable.");
        }
        final Map<String, Object> byHeadGuid = new LinkedHashMap<>();
        for (final Object info : existingInfos) {
            if (info == null) continue;
            final Object group =
                    handles().paramCtrlCalcGroupInfoGroupFromScene().invoke(info, scene);
            final String headGuid = group == null
                    ? null
                    : guidValue(resolver, handles().paramCtrlGroupHeadGuid().invoke(group));
            if (headGuid != null) {
                byHeadGuid.put(headGuid, info);
            }
        }
        final List<Object> reordered = new ArrayList<>(existingInfos.size());
        final Set<Object> placed = new HashSet<>();
        for (final ParameterControllers.CalculationOrderUpdate update : order) {
            final Object info = byHeadGuid.get(update.headControllerGuid());
            if (info == null) {
                throw new NoSuchElementException(
                        "Calculation order group not found for headControllerGuid: " + update.headControllerGuid());
            }
            reordered.add(info);
            placed.add(info);
        }
        for (final Object info : existingInfos) {
            if (info != null && !placed.contains(info)) {
                reordered.add(info);
            }
        }
        return new PreparedCalculationOrder(byHeadGuid, reordered);
    }

    boolean verifyCalculationOrderApplied(
            final VerifiedMemberResolver resolver,
            final Object scene,
            final Object calcOrderSet,
            final List<ParameterControllers.CalculationOrderUpdate> order) {
        final List<ParameterControllers.CalculationOrderEntry> actual =
                readCalculationOrderEntries(resolver, scene, calcOrderSet);
        if (actual.size() < order.size()) {
            return false;
        }
        for (int i = 0; i < order.size(); i++) {
            final ParameterControllers.CalculationOrderUpdate expected = order.get(i);
            final ParameterControllers.CalculationOrderEntry entry = actual.get(i);
            if (!expected.headControllerGuid().equals(entry.headControllerGuid())
                    || expected.enabled() != entry.enabled()) {
                return false;
            }
        }
        return true;
    }

    record PreparedCalculationOrder(Map<String, Object> byHeadGuid, List<Object> reordered) {}
}
