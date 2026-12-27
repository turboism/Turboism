package dev.turboism.adapter.cubism.editor.bridge;

import static dev.turboism.adapter.cubism.editor.bridge.ParameterControllerAliases.*;
import static dev.turboism.adapter.cubism.editor.bridge.ParameterControllerHostSupport.*;

import dev.turboism.adapter.cubism.editor.host.EditorHostThread;
import dev.turboism.adapter.cubism.editor.host.EditorModelGuard;
import dev.turboism.adapter.cubism.editor.physics.PhysicsAuthoringRuntime;
import dev.turboism.adapter.cubism.editor.transaction.EditorAuthoringTransactionCoordinator;
import dev.turboism.adapter.cubism.optimization.baking.AnimationBakingBridge;
import dev.turboism.mapping.verification.VerifiedMemberResolver;
import dev.turboism.sdk.cubism.id.ParameterId;
import dev.turboism.sdk.cubism.model.Color;
import dev.turboism.sdk.cubism.model.ParameterControllerKind;
import dev.turboism.sdk.cubism.model.ParameterControllerMarker;
import dev.turboism.sdk.cubism.model.ParameterControllerPoint;
import dev.turboism.sdk.cubism.model.ParameterControllerTargetTracking;
import dev.turboism.sdk.cubism.model.ParameterControllers;
import java.util.ArrayList;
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

    private ParameterControllerReadSupport() {}

    static boolean isParamCtrlSupportedTrack(final VerifiedMemberResolver resolver, final Object track) {
        return track != null && resolver.isInstance(ALIAS_PC_TRACK_CLASS, track);
    }

    static List<ParameterControllerMarker> listControllers(
            final VerifiedMemberResolver resolver, final Object modelSource) {
        final Object track = findModelTrack(resolver, modelSource);
        return listControllersForTrack(resolver, track);
    }

    static List<ParameterControllerMarker> listControllersForTrack(
            final VerifiedMemberResolver resolver, final Object track) {
        if (track == null) {
            return List.of();
        }
        final Object groupSet = resolver.invoke(ALIAS_PC_TRACK_GROUP_SET, track);
        if (groupSet == null || !resolver.isInstance(ALIAS_PC_GROUP_SET_CLASS, groupSet)) {
            return List.of();
        }
        final Map<String, Double> weights = readGroupWeights(resolver, track);
        final Object rawMarkers = resolver.invoke(ALIAS_PC_GROUP_SET_MARKERS, groupSet);
        if (!(rawMarkers instanceof List<?> markers)) {
            return List.of();
        }
        final boolean canReadSelectLock = supportsSelectLock(resolver);
        final List<ParameterControllerMarker> out = new ArrayList<>();
        for (final Object marker : markers) {
            if (marker == null || !resolver.isInstance(ALIAS_PC_MARKER_CLASS, marker)) continue;
            final String guid = guidValue(resolver, resolver.invoke(ALIAS_PC_MARKER_GUID, marker));
            if (guid == null) continue;
            final String name = stringOrEmpty(resolver.invoke(ALIAS_PC_MARKER_NAME, marker));
            final ParameterControllerKind kind = resolver.isInstance(ALIAS_PC_LINE_CLASS, marker)
                    ? ParameterControllerKind.DIRECTION
                    : ParameterControllerKind.SINGLE_POINT;
            final boolean standAlone = Boolean.TRUE.equals(resolver.invoke(ALIAS_PC_MARKER_STAND_ALONE, marker));
            final List<ParameterId> controlParams = readControlParamIds(resolver, marker);
            final List<String> pointIds = readPointGuids(resolver, marker);
            final Object assessor = resolver.invoke(ALIAS_PC_MARKER_ASSESSOR, marker);
            final ParameterControllerTargetTracking tracking =
                    readTargetTracking(resolver, assessor, resolveMarkerWeight(weights, guid));
            final Optional<Color> pointColor = readPointColor(resolver, marker);
            final Optional<Boolean> selectLock = canReadSelectLock
                    ? Optional.of(Boolean.TRUE.equals(resolver.invoke(ALIAS_PC_MARKER_SELECT_LOCK, marker)))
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

    static List<ParameterControllerPoint> listPoints(final VerifiedMemberResolver resolver, final Object modelSource) {
        requireParameterControllerReadAuthorization(
                resolver, "Parameter Controllers point inspection requires Cubism Editor 5.2+ verified selectors.");
        final Object track = findModelTrack(resolver, modelSource);
        return listPointsForTrack(resolver, track);
    }

    static List<ParameterControllerPoint> listPointsForTrack(
            final VerifiedMemberResolver resolver, final Object track) {
        requireParameterControllerReadAuthorization(
                resolver, "Parameter Controllers point inspection requires Cubism Editor 5.2+ verified selectors.");
        if (track == null) {
            return List.of();
        }
        final Object groupSet = resolver.invoke(ALIAS_PC_TRACK_GROUP_SET, track);
        if (groupSet == null || !resolver.isInstance(ALIAS_PC_GROUP_SET_CLASS, groupSet)) {
            return List.of();
        }
        final Object rawPoints = resolver.invoke(ALIAS_PC_GROUP_SET_POINT_LIST, groupSet);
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

    static String exportJsonForTrack(final VerifiedMemberResolver resolver, final Object track) {
        Objects.requireNonNull(track, "track");
        final Object groupSet = requireGroupSet(resolver, track);
        final Object serializer = resolver.construct(ALIAS_PC_JSON_CREATE);
        final Object raw = resolver.invoke(ALIAS_PC_JSON_EXPORT, serializer, groupSet);
        if (!(raw instanceof String json)) {
            throw new IllegalStateException("Editor parameter controller JSON serializer returned a non-string value.");
        }
        return json;
    }

    static ParameterControllers.PreviewBakeResult previewBake(
            final VerifiedMemberResolver resolver,
            final EditorModelGuard modelGuard,
            final EditorAuthoringTransactionCoordinator authoringCoordinator,
            final PhysicsAuthoringRuntime authoringRuntime,
            final String identity,
            final Object modelSource,
            final Object model) {
        requireParameterControllerWriteAuthorization(
                resolver, "Parameter Controllers preview bake requires Cubism Editor 5.2+ verified selectors.");
        return EditorHostThread.dispatch(PREVIEW_BAKE_WRITE_LABEL, () -> {
            modelGuard.requireCurrent(identity, model);
            if (authoringCoordinator != null) {
                authoringCoordinator.requireNoAmbientTransaction(PREVIEW_BAKE_WRITE_LABEL);
            }
            final SceneAndTrack st = requireModelSceneAndTrack(resolver, modelSource);
            return previewBakeOnEdt(resolver, modelGuard, authoringRuntime, identity, st.scene(), model);
        });
    }

    static ParameterControllers.PreviewBakeResult previewBakeForScene(
            final VerifiedMemberResolver resolver,
            final EditorModelGuard modelGuard,
            final EditorAuthoringTransactionCoordinator authoringCoordinator,
            final PhysicsAuthoringRuntime authoringRuntime,
            final String identity,
            final Object scene,
            final Object model) {
        Objects.requireNonNull(scene, "scene");
        requireParameterControllerWriteAuthorization(
                resolver, "Parameter Controllers preview bake requires Cubism Editor 5.2+ verified selectors.");
        return EditorHostThread.dispatch(PREVIEW_BAKE_WRITE_LABEL, () -> {
            modelGuard.requireCurrent(identity, model);
            if (authoringCoordinator != null) {
                authoringCoordinator.requireNoAmbientTransaction(PREVIEW_BAKE_WRITE_LABEL);
            }
            return previewBakeOnEdt(resolver, modelGuard, authoringRuntime, identity, scene, model);
        });
    }

    private static ParameterControllers.PreviewBakeResult previewBakeOnEdt(
            final VerifiedMemberResolver resolver,
            final EditorModelGuard modelGuard,
            final PhysicsAuthoringRuntime authoringRuntime,
            final String identity,
            final Object scene,
            final Object model) {
        final Object bakeUtils = resolver.readStaticField(ALIAS_PC_BAKE_UTILS_INSTANCE);
        if (bakeUtils == null) {
            throw new IllegalStateException("Editor ParamCtrlBakeUtils instance is unavailable.");
        }
        final AnimationBakingBridge.SessionToken sessionToken =
                AnimationBakingBridge.enterBakeSession(scene, AnimationBakingBridge.BakeKind.SCENE_BAKE);
        final ParameterControllers.PreviewBakeResult result;
        try {
            final Object rawCalcGroups = resolver.invoke(ALIAS_PC_BAKE_UTILS_GROUPS, bakeUtils, scene);
            final List<Object> groups = new ArrayList<>();
            final List<String> headGuids = new ArrayList<>();
            if (rawCalcGroups instanceof List<?> calcGroups) {
                for (final Object info : calcGroups) {
                    if (info == null) continue;
                    final Object group = resolver.invoke(ALIAS_CALC_GROUP_INFO_GROUP_FROM_SCENE, info, scene);
                    if (group == null) continue;
                    groups.add(group);
                    final String headGuid = guidValue(resolver, resolver.invoke(ALIAS_PC_GROUP_HEAD_GUID, group));
                    if (headGuid != null) {
                        headGuids.add(headGuid);
                    }
                }
            }
            final Object rawResult =
                    resolver.invoke(ALIAS_PC_BAKE_UTILS_PREVIEW_BAKE, bakeUtils, scene, groups, Boolean.TRUE);
            final boolean succeeded = Boolean.TRUE.equals(rawResult);
            modelGuard.requireCurrent(identity, model);
            result = new ParameterControllers.PreviewBakeResult(groups.size(), headGuids, succeeded);
        } finally {
            AnimationBakingBridge.exitBakeSession(sessionToken);
        }
        if (result.succeeded() && authoringRuntime != null) {
            authoringRuntime.notifyCommitted(identity + ":parameter-controller:preview-bake", PREVIEW_BAKE_ACTION_NAME);
        }
        return result;
    }

    private static void requireParameterControllerReadAuthorization(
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

    private static void requireParameterControllerWriteAuthorization(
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

    static List<String> markerSignatures(final VerifiedMemberResolver resolver, final Object groupSet) {
        final Object rawMarkers = resolver.invoke(ALIAS_PC_GROUP_SET_MARKERS, groupSet);
        if (!(rawMarkers instanceof List<?> markers)) {
            return List.of();
        }
        final List<String> signatures = new ArrayList<>(markers.size());
        for (final Object marker : markers) {
            if (marker == null || !resolver.isInstance(ALIAS_PC_MARKER_CLASS, marker)) continue;
            final String guid = guidValue(resolver, resolver.invoke(ALIAS_PC_MARKER_GUID, marker));
            final String name = stringOrEmpty(resolver.invoke(ALIAS_PC_MARKER_NAME, marker));
            signatures.add((guid == null ? "" : guid) + ":" + name);
        }
        return List.copyOf(signatures);
    }

    static boolean verifyImportApplied(
            final VerifiedMemberResolver resolver,
            final Object groupSet,
            final List<String> beforeMarkerSignatures,
            final String json,
            final boolean undoReturned) {
        final Object rawMarkers = resolver.invoke(ALIAS_PC_GROUP_SET_MARKERS, groupSet);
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

    static List<ParameterControllers.CalculationOrderEntry> calculationOrder(
            final VerifiedMemberResolver resolver, final Object modelSource) {
        requireParameterControllerReadAuthorization(
                resolver,
                "Parameter Controllers calculation order read requires Cubism Editor 5.2+ verified selectors.");
        final SceneAndTrack st = findModelSceneAndTrack(resolver, modelSource);
        if (st == null) {
            return List.of();
        }
        return calculationOrderForScene(resolver, st.scene());
    }

    static List<ParameterControllers.CalculationOrderEntry> calculationOrderForScene(
            final VerifiedMemberResolver resolver, final Object scene) {
        requireParameterControllerReadAuthorization(
                resolver,
                "Parameter Controllers calculation order read requires Cubism Editor 5.2+ verified selectors.");
        if (scene == null) {
            return List.of();
        }
        final Object calcOrderSet = resolver.invoke(ALIAS_SCENE_CALC_ORDER_SET, scene);
        if (calcOrderSet == null) {
            return List.of();
        }
        resolver.invoke(ALIAS_CALC_ORDER_REFRESH, calcOrderSet, scene);
        return readCalculationOrderEntries(resolver, scene, calcOrderSet);
    }

    static PreparedCalculationOrder prepareCalculationOrder(
            final VerifiedMemberResolver resolver,
            final Object scene,
            final Object calcOrderSet,
            final List<ParameterControllers.CalculationOrderUpdate> order) {
        resolver.invoke(ALIAS_CALC_ORDER_REFRESH, calcOrderSet, scene);
        final Object rawList = resolver.invoke(ALIAS_CALC_ORDER_LIST, calcOrderSet);
        if (!(rawList instanceof List<?> existingInfos)) {
            throw new IllegalStateException("Editor calculation order list is unavailable.");
        }
        final Map<String, Object> byHeadGuid = new LinkedHashMap<>();
        for (final Object info : existingInfos) {
            if (info == null) continue;
            final Object group = resolver.invoke(ALIAS_CALC_GROUP_INFO_GROUP_FROM_SCENE, info, scene);
            final String headGuid =
                    group == null ? null : guidValue(resolver, resolver.invoke(ALIAS_PC_GROUP_HEAD_GUID, group));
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

    static boolean verifyCalculationOrderApplied(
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
