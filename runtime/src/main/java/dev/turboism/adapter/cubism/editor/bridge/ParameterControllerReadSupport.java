package dev.turboism.adapter.cubism.editor.bridge;

import static dev.turboism.adapter.cubism.editor.bridge.ParameterControllerAliases.*;

import dev.turboism.adapter.cubism.editor.host.EditorModelGuard;
import dev.turboism.adapter.cubism.editor.physics.PhysicsAuthoringRuntime;
import dev.turboism.adapter.cubism.editor.transaction.EditorAuthoringTransactionCoordinator;
import dev.turboism.mapping.verification.resolver.VerifiedMemberResolver;
import dev.turboism.sdk.cubism.id.ParameterId;
import dev.turboism.sdk.cubism.model.Color;
import dev.turboism.sdk.cubism.model.ParameterControllerKind;
import dev.turboism.sdk.cubism.model.ParameterControllerMarker;
import dev.turboism.sdk.cubism.model.ParameterControllerPoint;
import dev.turboism.sdk.cubism.model.ParameterControllerTargetTracking;
import dev.turboism.sdk.cubism.model.ParameterControllers;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.NoSuchElementException;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;

/** Read-side projections and preview bake for {@link NativeParameterControllerBridge}. */
final class ParameterControllerReadSupport {

    private final ParameterControllerHostSupport hostSupport;
    private final ParameterControllerBakeAndCacheOps bakeAndCacheOps;

    ParameterControllerReadSupport(
            final ParameterControllerHostSupport hostSupport,
            final ParameterControllerBakeAndCacheOps bakeAndCacheOps) {
        this.hostSupport = Objects.requireNonNull(hostSupport, "hostSupport");
        this.bakeAndCacheOps = Objects.requireNonNull(bakeAndCacheOps, "bakeAndCacheOps");
    }

    /**
     * Checks whether the given native animation track supports Parameter Controllers.
     *
     * @param track native track object
     * @return {@code true} if the track is a Parameter Controller supported track
     */
    public boolean isParamCtrlSupportedTrack(final Object track) {
        return readIsParamCtrlSupportedTrack(hostSupport.resolver, track);
    }

    /**
     * Performs list controllers on the active editor adapter.
     *
     * @param modelSource model source
     * @return list controllers result
     */
    public List<ParameterControllerMarker> listControllers(final Object modelSource) {
        return readListControllers(hostSupport.resolver, modelSource);
    }

    /**
     * Lists Parameter Controller markers for a specific animation track.
     *
     * @param track native animation track
     * @return immutable list of Parameter Controller markers
     */
    public List<ParameterControllerMarker> listControllersForTrack(final Object track) {
        return readListControllersForTrack(hostSupport.resolver, track);
    }

    /**
     * Performs list points on the active editor adapter.
     *
     * @param modelSource model source
     * @return list points result
     */
    public List<ParameterControllerPoint> listPoints(final Object modelSource) {
        return readListPoints(hostSupport.resolver, modelSource);
    }

    /**
     * Lists Parameter Controller points for a specific animation track.
     *
     * @param track native animation track
     * @return immutable list of Parameter Controller points
     */
    public List<ParameterControllerPoint> listPointsForTrack(final Object track) {
        return readListPointsForTrack(hostSupport.resolver, track);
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
        return bakeAndCacheOps.readBake(
                hostSupport.resolver,
                modelGuard,
                authoringCoordinator,
                authoringRuntime,
                identity,
                modelSource,
                model,
                null);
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
        return bakeAndCacheOps.readBake(
                hostSupport.resolver,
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
        return bakeAndCacheOps.readBakeForScene(
                hostSupport.resolver,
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
        return bakeAndCacheOps.readHasPreviewCacheForFrame(hostSupport.resolver, modelSource, frame);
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
        return bakeAndCacheOps.readHasPreviewCacheForFrameForScene(hostSupport.resolver, scene, frame);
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
        return bakeAndCacheOps.readCountPreviewCachedFrames(hostSupport.resolver, modelSource, startFrame, endFrame);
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
        return bakeAndCacheOps.readCountPreviewCachedFramesForScene(hostSupport.resolver, scene, startFrame, endFrame);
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
        return bakeAndCacheOps.readRefreshPreviewCache(hostSupport.resolver, modelGuard, identity, modelSource, model);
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
        return bakeAndCacheOps.readRefreshPreviewCacheForScene(
                hostSupport.resolver, modelGuard, identity, scene, model);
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
        bakeAndCacheOps.readClearPreviewCache(hostSupport.resolver, modelGuard, identity, modelSource, model);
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
        bakeAndCacheOps.readClearPreviewCacheForScene(hostSupport.resolver, modelGuard, identity, scene, model);
    }

    /**
     * Performs export json on the active editor adapter.
     *
     * @param modelSource model source
     * @return export json result
     */
    public String exportJson(final Object modelSource) {
        return readExportJsonForTrack(
                hostSupport.resolver, hostSupport.requireModelTrack(hostSupport.resolver, modelSource));
    }

    /**
     * Exports Parameter Controllers JSON for a specific animation track.
     *
     * @param track native animation track
     * @return serialized JSON string
     */
    public String exportJsonForTrack(final Object track) {
        return readExportJsonForTrack(hostSupport.resolver, track);
    }

    /**
     * Performs calculation order on the active editor adapter.
     *
     * @param modelSource model source
     * @return calculation order result
     */
    public List<ParameterControllers.CalculationOrderEntry> calculationOrder(final Object modelSource) {
        return readCalculationOrder(hostSupport.resolver, modelSource);
    }

    /**
     * Lists the Parameter Controller calculation order entries for a specific animation scene.
     *
     * @param scene native scene object
     * @return immutable list of calculation order entries
     */
    public List<ParameterControllers.CalculationOrderEntry> calculationOrderForScene(final Object scene) {
        return readCalculationOrderForScene(hostSupport.resolver, scene);
    }

    boolean readIsParamCtrlSupportedTrack(final VerifiedMemberResolver resolver, final Object track) {
        return track != null
                && hostSupport.handles().paramCtrlTrackSourceClass().isInstance(track);
    }

    List<ParameterControllerMarker> readListControllers(
            final VerifiedMemberResolver resolver, final Object modelSource) {
        final Object track = hostSupport.findModelTrack(resolver, modelSource);
        return readListControllersForTrack(resolver, track);
    }

    List<ParameterControllerMarker> readListControllersForTrack(
            final VerifiedMemberResolver resolver, final Object track) {
        if (track == null) {
            return List.of();
        }
        final Object groupSet =
                hostSupport.handles().paramCtrlTrackSourceGroupSet().invoke(track);
        if (groupSet == null || !hostSupport.handles().paramCtrlGroupSetClass().isInstance(groupSet)) {
            return List.of();
        }
        final Map<String, Double> weights = hostSupport.readGroupWeights(resolver, track);
        final Object rawMarkers =
                hostSupport.handles().paramCtrlGroupSetMarkers().invoke(groupSet);
        if (!(rawMarkers instanceof List<?> markers)) {
            return List.of();
        }
        final boolean canReadSelectLock = hostSupport.supportsSelectLock(resolver);
        final List<ParameterControllerMarker> out = new ArrayList<>();
        for (final Object marker : markers) {
            if (marker == null || !hostSupport.handles().paramCtrlMarkerClass().isInstance(marker)) continue;
            final String guid = hostSupport.guidValue(
                    resolver, hostSupport.handles().paramCtrlMarkerGuid().invoke(marker));
            if (guid == null) continue;
            final String name = hostSupport.stringOrEmpty(
                    hostSupport.handles().paramCtrlMarkerName().invoke(marker));
            final ParameterControllerKind kind =
                    hostSupport.handles().paramCtrlLineMarkerClass().isInstance(marker)
                            ? ParameterControllerKind.DIRECTION
                            : ParameterControllerKind.SINGLE_POINT;
            final boolean standAlone = Boolean.TRUE.equals(
                    hostSupport.handles().paramCtrlMarkerStandAlone().invoke(marker));
            final List<ParameterId> controlParams = hostSupport.readControlParamIds(resolver, marker);
            final List<String> pointIds = hostSupport.readPointGuids(resolver, marker);
            final Object assessor =
                    hostSupport.handles().paramCtrlMarkerTargetAssessor().invoke(marker);
            final ParameterControllerTargetTracking tracking =
                    hostSupport.readTargetTracking(resolver, assessor, hostSupport.resolveMarkerWeight(weights, guid));
            final Optional<Color> pointColor = hostSupport.readPointColor(resolver, marker);
            final Optional<Boolean> selectLock = canReadSelectLock
                    ? Optional.of(Boolean.TRUE.equals(
                            hostSupport.handles().paramCtrlMarkerSelectLock().invoke(marker)))
                    : Optional.empty();
            out.add(new ParameterControllerHostSupport.MarkerRecord(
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
        hostSupport.requireParameterControllerReadAuthorization(
                resolver, "Parameter Controllers point inspection requires Cubism Editor 5.2+ verified selectors.");
        final Object track = hostSupport.findModelTrack(resolver, modelSource);
        return readListPointsForTrack(resolver, track);
    }

    List<ParameterControllerPoint> readListPointsForTrack(final VerifiedMemberResolver resolver, final Object track) {
        hostSupport.requireParameterControllerReadAuthorization(
                resolver, "Parameter Controllers point inspection requires Cubism Editor 5.2+ verified selectors.");
        if (track == null) {
            return List.of();
        }
        final Object groupSet =
                hostSupport.handles().paramCtrlTrackSourceGroupSet().invoke(track);
        if (groupSet == null || !hostSupport.handles().paramCtrlGroupSetClass().isInstance(groupSet)) {
            return List.of();
        }
        final Object rawPoints =
                hostSupport.handles().paramCtrlGroupSetPointList().invoke(groupSet);
        if (!(rawPoints instanceof List<?> points)) {
            return List.of();
        }
        final List<ParameterControllerPoint> out = new ArrayList<>(points.size());
        for (final Object point : points) {
            if (point == null) continue;
            final ParameterControllerPoint projected = hostSupport.projectPoint(resolver, point);
            if (projected != null) {
                out.add(projected);
            }
        }
        return List.copyOf(out);
    }

    String readExportJsonForTrack(final VerifiedMemberResolver resolver, final Object track) {
        Objects.requireNonNull(track, "track");
        final Object groupSet = hostSupport.requireGroupSet(resolver, track);
        final Object serializer =
                hostSupport.handles().paramCtrlJsonSerializerCreate().construct();
        final Object raw = hostSupport.handles().paramCtrlJsonSerializerExport().invoke(serializer, groupSet);
        if (!(raw instanceof String json)) {
            throw new IllegalStateException("Editor parameter controller JSON serializer returned a non-string value.");
        }
        return json;
    }

    List<String> markerSignatures(final VerifiedMemberResolver resolver, final Object groupSet) {
        final Object rawMarkers =
                hostSupport.handles().paramCtrlGroupSetMarkers().invoke(groupSet);
        if (!(rawMarkers instanceof List<?> markers)) {
            return List.of();
        }
        final List<String> signatures = new ArrayList<>(markers.size());
        for (final Object marker : markers) {
            if (marker == null || !hostSupport.handles().paramCtrlMarkerClass().isInstance(marker)) continue;
            final String guid = hostSupport.guidValue(
                    resolver, hostSupport.handles().paramCtrlMarkerGuid().invoke(marker));
            final String name = hostSupport.stringOrEmpty(
                    hostSupport.handles().paramCtrlMarkerName().invoke(marker));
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
        final Object rawMarkers =
                hostSupport.handles().paramCtrlGroupSetMarkers().invoke(groupSet);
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
        hostSupport.requireParameterControllerReadAuthorization(
                resolver,
                "Parameter Controllers calculation order read requires Cubism Editor 5.2+ verified selectors.");
        final ParameterControllerHostSupport.SceneAndTrack st =
                hostSupport.findModelSceneAndTrack(resolver, modelSource);
        if (st == null) {
            return List.of();
        }
        return readCalculationOrderForScene(resolver, st.scene());
    }

    List<ParameterControllers.CalculationOrderEntry> readCalculationOrderForScene(
            final VerifiedMemberResolver resolver, final Object scene) {
        hostSupport.requireParameterControllerReadAuthorization(
                resolver,
                "Parameter Controllers calculation order read requires Cubism Editor 5.2+ verified selectors.");
        if (scene == null) {
            return List.of();
        }
        final Object calcOrderSet =
                hostSupport.handles().sceneSourceParamCtrlCalcOrderSet().invoke(scene);
        if (calcOrderSet == null) {
            return List.of();
        }
        hostSupport.handles().paramCtrlCalcOrderSetRefresh().invoke(calcOrderSet, scene);
        return hostSupport.readCalculationOrderEntries(resolver, scene, calcOrderSet);
    }

    PreparedCalculationOrder prepareCalculationOrder(
            final VerifiedMemberResolver resolver,
            final Object scene,
            final Object calcOrderSet,
            final List<ParameterControllers.CalculationOrderUpdate> order) {
        hostSupport.handles().paramCtrlCalcOrderSetRefresh().invoke(calcOrderSet, scene);
        final Object rawList = hostSupport.handles().paramCtrlCalcOrderSetList().invoke(calcOrderSet);
        if (!(rawList instanceof List<?> existingInfos)) {
            throw new IllegalStateException("Editor calculation order list is unavailable.");
        }
        final Map<String, Object> byHeadGuid = new LinkedHashMap<>();
        for (final Object info : existingInfos) {
            if (info == null) continue;
            final Object group =
                    hostSupport.handles().paramCtrlCalcGroupInfoGroupFromScene().invoke(info, scene);
            final String headGuid = group == null
                    ? null
                    : hostSupport.guidValue(
                            resolver,
                            hostSupport.handles().paramCtrlGroupHeadGuid().invoke(group));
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
                hostSupport.readCalculationOrderEntries(resolver, scene, calcOrderSet);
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
