package dev.turboism.adapter.cubism.editor.bridge;

import static dev.turboism.adapter.cubism.editor.bridge.ParameterControllerAliases.*;

import dev.turboism.adapter.cubism.editor.physics.PhysicsAuthoringRuntime;
import dev.turboism.adapter.cubism.editor.transaction.EditorAuthoringWrite;
import dev.turboism.mapping.verification.VerifiedMemberResolver;
import dev.turboism.mapping.verification.selector.EditorParameterControllerSelectLockSelectorContract;
import dev.turboism.sdk.cubism.id.ParameterId;
import dev.turboism.sdk.cubism.model.Color;
import dev.turboism.sdk.cubism.model.ParameterControllerAssessorMode;
import dev.turboism.sdk.cubism.model.ParameterControllerKind;
import dev.turboism.sdk.cubism.model.ParameterControllerMarker;
import dev.turboism.sdk.cubism.model.ParameterControllerPoint;
import dev.turboism.sdk.cubism.model.ParameterControllerPointKind;
import dev.turboism.sdk.cubism.model.ParameterControllerTargetTracking;
import dev.turboism.sdk.cubism.model.ParameterControllerTrianglePoint;
import dev.turboism.sdk.cubism.model.ParameterControllers;
import dev.turboism.sdk.cubism.model.Point2;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.NoSuchElementException;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;

/** Host scene/track/marker/point/assessor resolution and mutation helpers for {@link NativeParameterControllerBridge}. */
final class ParameterControllerHostSupport {

    private ParameterControllerHostSupport() {}

    static void removeMarkerAndAttrs(
            final VerifiedMemberResolver resolver,
            final Object edit,
            final Object track,
            final Object groupSet,
            final Object marker,
            final String transactionLabel) {
        final Object groupEffect = resolver.invoke(ALIAS_PC_TRACK_GROUP_EFFECT, track);
        if (groupEffect != null) {
            final Object attrUndo = resolver.invoke(ALIAS_PC_GROUP_EFFECT_REMOVE_ATTRS, groupEffect, marker);
            admitUndoIfPresent(resolver, edit, attrUndo, transactionLabel);
        }
        final Object markerUndo = resolver.invoke(ALIAS_PC_GROUP_SET_REMOVE_MARKER, groupSet, marker);
        admitUndoIfPresent(resolver, edit, markerUndo, transactionLabel);
    }

    static void addMarkerAndAttrs(
            final VerifiedMemberResolver resolver,
            final Object edit,
            final Object track,
            final Object groupSet,
            final Object marker,
            final String transactionLabel) {
        final Object markerUndo = resolver.invoke(ALIAS_PC_GROUP_SET_ADD_MARKER, groupSet, marker);
        admitUndoIfPresent(resolver, edit, markerUndo, transactionLabel);
        final Object groupEffect = resolver.invoke(ALIAS_PC_TRACK_OR_ADD_EFFECT, track);
        if (groupEffect != null) {
            final Object attrUndo = resolver.invoke(ALIAS_PC_GROUP_EFFECT_ADD_ATTRS, groupEffect, marker);
            admitUndoIfPresent(resolver, edit, attrUndo, transactionLabel);
        }
    }

    static void refreshCalcOrderAndAdmitUndo(
            final VerifiedMemberResolver resolver,
            final Object edit,
            final Object scene,
            final String transactionLabel) {
        final Object calcOrderSet = resolver.invoke(ALIAS_SCENE_CALC_ORDER_SET, scene);
        if (calcOrderSet == null) {
            return;
        }
        final Object undo = resolver.invoke(ALIAS_CALC_ORDER_UNDO, calcOrderSet);
        admitUndoIfPresent(resolver, edit, undo, transactionLabel);
        resolver.invoke(ALIAS_CALC_ORDER_REFRESH, calcOrderSet, scene);
    }

    static List<ParameterControllers.CalculationOrderEntry> readCalculationOrderEntries(
            final VerifiedMemberResolver resolver, final Object scene, final Object calcOrderSet) {
        final Object rawList = resolver.invoke(ALIAS_CALC_ORDER_LIST, calcOrderSet);
        if (!(rawList instanceof List<?> infos)) {
            return List.of();
        }
        final List<ParameterControllers.CalculationOrderEntry> entries = new ArrayList<>(infos.size());
        for (final Object info : infos) {
            if (info == null) continue;
            final String trackGuid = guidValue(resolver, resolver.invoke(ALIAS_CALC_GROUP_INFO_TRACK_GUID, info));
            final boolean enabled = Boolean.TRUE.equals(resolver.invoke(ALIAS_CALC_GROUP_INFO_ENABLED, info));
            final Object group = resolver.invoke(ALIAS_CALC_GROUP_INFO_GROUP_FROM_SCENE, info, scene);
            if (group == null) continue;
            final String headGuid = guidValue(resolver, resolver.invoke(ALIAS_PC_GROUP_HEAD_GUID, group));
            if (trackGuid == null || headGuid == null) continue;
            final List<String> controllerGuids = new ArrayList<>();
            final Object rawMarkers = resolver.invoke(ALIAS_PC_GROUP_MARKERS, group);
            if (rawMarkers instanceof List<?> markers) {
                for (final Object marker : markers) {
                    if (marker == null) continue;
                    final String guid = guidValue(resolver, resolver.invoke(ALIAS_PC_MARKER_GUID, marker));
                    if (guid != null) {
                        controllerGuids.add(guid);
                    }
                }
            }
            entries.add(new ParameterControllers.CalculationOrderEntry(trackGuid, headGuid, controllerGuids, enabled));
        }
        return List.copyOf(entries);
    }

    static Object invokeHeadlessImport(
            final VerifiedMemberResolver resolver, final Object companion, final Object groupSet, final String json) {
        final String descriptor =
                resolver.verifiedSelector(ALIAS_PC_JSON_IMPORT).descriptor();
        if (descriptor != null && descriptor.contains("Ljava/io/File;")) {
            Path tempFile = null;
            try {
                tempFile = Files.createTempFile("turboism-paramctrl-", ".paramctrl3.json");
                Files.writeString(tempFile, json, StandardCharsets.UTF_8);
                return resolver.invoke(ALIAS_PC_JSON_IMPORT, companion, groupSet, tempFile.toFile(), null);
            } catch (final IOException e) {
                throw new IllegalStateException("Failed to stage temporary .paramctrl3.json file for import.", e);
            } finally {
                if (tempFile != null) {
                    try {
                        Files.deleteIfExists(tempFile);
                    } catch (final IOException ignored) {
                        // Best-effort cleanup of temp file.
                    }
                }
            }
        }
        return resolver.invoke(ALIAS_PC_JSON_IMPORT, companion, groupSet, json);
    }

    static boolean supportsSelectLock(final VerifiedMemberResolver resolver) {
        return resolver.authorizesFeature(
                EditorParameterControllerSelectLockSelectorContract.ADAPTER_SLICE_ID,
                EditorParameterControllerSelectLockSelectorContract.CAPABILITY_ID,
                EditorParameterControllerSelectLockSelectorContract.REQUIRED_ALIASES);
    }

    static ParameterControllerKind markerKind(final VerifiedMemberResolver resolver, final Object marker) {
        if (resolver.isInstance(ALIAS_PC_LINE_CLASS, marker)) {
            return ParameterControllerKind.DIRECTION;
        }
        if (resolver.isInstance(ALIAS_PC_SINGLE_CLASS, marker)) {
            return ParameterControllerKind.SINGLE_POINT;
        }
        throw new IllegalArgumentException("Unsupported Parameter Controller marker subtype.");
    }

    static ParameterControllerAssessorMode resolveAssessorMode(
            final ParameterControllerKind ownerKind,
            final ParameterControllerKind targetKind,
            final ParameterControllerAssessorMode explicitMode) {
        final ParameterControllerAssessorMode inferred =
                switch (ownerKind) {
                    case SINGLE_POINT ->
                        targetKind == ParameterControllerKind.SINGLE_POINT
                                ? ParameterControllerAssessorMode.SINGLE_POINT_POSITION
                                : ParameterControllerAssessorMode.AREA_POSITION;
                    case DIRECTION ->
                        targetKind == ParameterControllerKind.DIRECTION
                                ? ParameterControllerAssessorMode.DIRECTION
                                : ParameterControllerAssessorMode.AIM;
                };
        if (explicitMode != null && explicitMode != inferred) {
            throw new IllegalArgumentException("Requested assessor mode "
                    + explicitMode
                    + " conflicts with owner kind "
                    + ownerKind
                    + " and target kind "
                    + targetKind
                    + " (expected "
                    + inferred
                    + ").");
        }
        return inferred;
    }

    static ParameterControllerTargetTracking readTargetTracking(
            final VerifiedMemberResolver resolver, final Object assessor, final float weight) {
        if (assessor == null) {
            return null;
        }
        final String targetGuid = guidValue(resolver, resolver.invoke(ALIAS_PC_ASSESSOR_TARGET_GUID, assessor));
        if (targetGuid == null) {
            return null;
        }
        final String targetTrackGuid =
                guidValue(resolver, resolver.invoke(ALIAS_PC_ASSESSOR_TARGET_TRACK_GUID, assessor));
        final ParameterControllerAssessorMode mode;
        final boolean enablePreStartContact;
        final boolean enablePostEndContact;
        if (resolver.isInstance(ALIAS_PC_SINGLE_ASSESSOR_CLASS, assessor)) {
            mode = ParameterControllerAssessorMode.SINGLE_POINT_POSITION;
            enablePreStartContact = false;
            enablePostEndContact = false;
        } else if (resolver.isInstance(ALIAS_PC_DIRECTION_ASSESSOR_CLASS, assessor)) {
            mode = ParameterControllerAssessorMode.DIRECTION;
            enablePreStartContact = false;
            enablePostEndContact = false;
        } else if (resolver.isInstance(ALIAS_PC_AIM_ASSESSOR_CLASS, assessor)) {
            mode = ParameterControllerAssessorMode.AIM;
            enablePreStartContact = Boolean.TRUE.equals(resolver.invoke(ALIAS_PC_AIM_ASSESSOR_PRE_START, assessor));
            enablePostEndContact = Boolean.TRUE.equals(resolver.invoke(ALIAS_PC_AIM_ASSESSOR_POST_END, assessor));
        } else if (resolver.isInstance(ALIAS_PC_AREA_ASSESSOR_CLASS, assessor)) {
            mode = ParameterControllerAssessorMode.AREA_POSITION;
            enablePreStartContact = Boolean.TRUE.equals(resolver.invoke(ALIAS_PC_AREA_ASSESSOR_PRE_START, assessor));
            enablePostEndContact = Boolean.TRUE.equals(resolver.invoke(ALIAS_PC_AREA_ASSESSOR_POST_END, assessor));
        } else {
            mode = null;
            enablePreStartContact = false;
            enablePostEndContact = false;
        }
        return new ParameterControllerTargetTracking(
                targetGuid, weight, mode, enablePreStartContact, enablePostEndContact, targetTrackGuid);
    }

    static Optional<Color> readPointColor(final VerifiedMemberResolver resolver, final Object marker) {
        final Object rawColor = resolver.invoke(ALIAS_PC_MARKER_POINT_COLOR, marker);
        if (rawColor == null) {
            return Optional.empty();
        }
        final float red = ((Number) resolver.invoke(ALIAS_FLOAT_COLOR_RED, rawColor)).floatValue();
        final float green = ((Number) resolver.invoke(ALIAS_FLOAT_COLOR_GREEN, rawColor)).floatValue();
        final float blue = ((Number) resolver.invoke(ALIAS_FLOAT_COLOR_BLUE, rawColor)).floatValue();
        final float alpha = ((Number) resolver.invoke(ALIAS_FLOAT_COLOR_ALPHA, rawColor)).floatValue();
        return Optional.of(new Color(red, green, blue, alpha));
    }

    static void applyPointColor(
            final VerifiedMemberResolver resolver,
            final Object edit,
            final PhysicsAuthoringRuntime authoringRuntime,
            final Object marker,
            final Color color,
            final boolean admitUndo,
            final String transactionLabel) {
        final Object hostColor = resolver.invoke(ALIAS_PC_MARKER_POINT_COLOR, marker);
        if (hostColor == null) {
            return;
        }
        if (admitUndo) {
            authoringRuntime.admitSimpleUndo(edit, transactionLabel, hostColor, () -> {});
        }
        resolver.invoke(ALIAS_FLOAT_COLOR_SET_RED, hostColor, Float.valueOf(color.red()));
        resolver.invoke(ALIAS_FLOAT_COLOR_SET_GREEN, hostColor, Float.valueOf(color.green()));
        resolver.invoke(ALIAS_FLOAT_COLOR_SET_BLUE, hostColor, Float.valueOf(color.blue()));
        resolver.invoke(ALIAS_FLOAT_COLOR_SET_ALPHA, hostColor, Float.valueOf(color.alpha()));
    }

    static Object buildTargetAssessor(
            final VerifiedMemberResolver resolver,
            final Object ownerMarker,
            final Object targetMarker,
            final ParameterControllerTargetTracking tracking) {
        if (targetMarker == null || tracking == null) {
            return null;
        }
        final ParameterControllerKind ownerKind = markerKind(resolver, ownerMarker);
        final ParameterControllerKind targetKind = markerKind(resolver, targetMarker);
        final ParameterControllerAssessorMode mode = resolveAssessorMode(ownerKind, targetKind, tracking.mode());
        return switch (mode) {
            case SINGLE_POINT_POSITION ->
                resolver.construct(ALIAS_PC_SINGLE_ASSESSOR_CREATE, ownerMarker, targetMarker);
            case DIRECTION -> resolver.construct(ALIAS_PC_DIRECTION_ASSESSOR_CREATE, ownerMarker, targetMarker);
            case AIM -> {
                final Object assessor = resolver.construct(ALIAS_PC_AIM_ASSESSOR_CREATE, ownerMarker, targetMarker);
                resolver.invoke(
                        ALIAS_PC_AIM_ASSESSOR_SET_PRE_START,
                        assessor,
                        Boolean.valueOf(tracking.enablePreStartContact()));
                resolver.invoke(
                        ALIAS_PC_AIM_ASSESSOR_SET_POST_END, assessor, Boolean.valueOf(tracking.enablePostEndContact()));
                yield assessor;
            }
            case AREA_POSITION -> {
                final Object assessor = resolver.construct(ALIAS_PC_AREA_ASSESSOR_CREATE, ownerMarker, targetMarker);
                resolver.invoke(
                        ALIAS_PC_AREA_ASSESSOR_SET_PRE_START,
                        assessor,
                        Boolean.valueOf(tracking.enablePreStartContact()));
                resolver.invoke(
                        ALIAS_PC_AREA_ASSESSOR_SET_POST_END,
                        assessor,
                        Boolean.valueOf(tracking.enablePostEndContact()));
                yield assessor;
            }
        };
    }

    static List<Object> collectParamCtrlTracksInScene(
            final VerifiedMemberResolver resolver, final Object scene, final Object currentTrack) {
        final List<Object> tracks = new ArrayList<>();
        if (currentTrack != null) {
            tracks.add(currentTrack);
        }
        if (scene != null
                && resolver.authorizesFeature(
                        dev.turboism.mapping.verification.selector.EditorParameterControllerTimelineSelectorContract
                                .ADAPTER_SLICE_ID,
                        dev.turboism.mapping.verification.selector.EditorParameterControllerTimelineSelectorContract
                                .CAPABILITY_ID,
                        dev.turboism.mapping.verification.selector.EditorParameterControllerTimelineSelectorContract
                                .REQUIRED_ALIASES)
                && resolver.isInstance(ALIAS_PC_TRACK_PROVIDER_CLASS, scene)) {
            final Object rawTracks = resolver.invoke(ALIAS_PC_TRACK_PROVIDER_ALL_TRACKS, scene);
            if (rawTracks instanceof List<?> providedTracks) {
                for (final Object candidate : providedTracks) {
                    if (candidate != null && !containsByIdentity(tracks, candidate)) {
                        tracks.add(candidate);
                    }
                }
                return tracks;
            }
        }
        final Object rootTrack = scene == null ? null : resolver.invoke(ALIAS_SCENE_ROOT_TRACK, scene);
        collectParamCtrlTracksRecursive(resolver, rootTrack, tracks);
        return tracks;
    }

    static void collectParamCtrlTracksRecursive(
            final VerifiedMemberResolver resolver, final Object node, final List<Object> out) {
        if (node == null) {
            return;
        }
        if (resolver.isInstance(ALIAS_PC_TRACK_CLASS, node) && !containsByIdentity(out, node)) {
            out.add(node);
        }
        if (resolver.isInstance(ALIAS_TRACK_GROUP_CLASS, node)) {
            final Object rawChildren = resolver.invoke(ALIAS_TRACK_GROUP_CHILDREN, node);
            if (rawChildren instanceof List<?> children) {
                for (final Object child : children) {
                    collectParamCtrlTracksRecursive(resolver, child, out);
                }
            }
        }
    }

    static boolean containsByIdentity(final List<Object> list, final Object candidate) {
        for (final Object existing : list) {
            if (existing == candidate) {
                return true;
            }
        }
        return false;
    }

    static Object resolveTargetMarkerInScene(
            final VerifiedMemberResolver resolver,
            final Object scene,
            final Object currentTrack,
            final String targetMarkerGuid,
            final String explicitTargetTrackGuid) {
        final List<Object> tracks = collectParamCtrlTracksInScene(resolver, scene, currentTrack);
        if (explicitTargetTrackGuid != null) {
            Object matchedTrack = null;
            for (final Object candidateTrack : tracks) {
                final String candidateTrackGuid =
                        guidValue(resolver, resolver.invoke(ALIAS_TRACK_SOURCE_GUID, candidateTrack));
                if (explicitTargetTrackGuid.equals(candidateTrackGuid)) {
                    matchedTrack = candidateTrack;
                    break;
                }
            }
            if (matchedTrack == null) {
                throw new NoSuchElementException(
                        "Target parameter controller track not found in scene: " + explicitTargetTrackGuid);
            }
            final Object candidateGroupSet = resolver.invoke(ALIAS_PC_TRACK_GROUP_SET, matchedTrack);
            final Object found =
                    candidateGroupSet == null || !resolver.isInstance(ALIAS_PC_GROUP_SET_CLASS, candidateGroupSet)
                            ? null
                            : findMarkerByGuid(resolver, candidateGroupSet, targetMarkerGuid);
            if (found == null) {
                throw new NoSuchElementException("Target parameter controller marker not found on track '"
                        + explicitTargetTrackGuid
                        + "': "
                        + targetMarkerGuid);
            }
            return found;
        }

        final List<Object> matches = new ArrayList<>();
        for (final Object candidateTrack : tracks) {
            final Object candidateGroupSet = resolver.invoke(ALIAS_PC_TRACK_GROUP_SET, candidateTrack);
            if (candidateGroupSet == null || !resolver.isInstance(ALIAS_PC_GROUP_SET_CLASS, candidateGroupSet)) {
                continue;
            }
            final Object found = findMarkerByGuid(resolver, candidateGroupSet, targetMarkerGuid);
            if (found != null) {
                matches.add(found);
            }
        }
        if (matches.isEmpty()) {
            throw new NoSuchElementException("Target parameter controller marker not found: " + targetMarkerGuid);
        }
        if (matches.size() > 1) {
            throw new IllegalArgumentException("Target parameter controller marker '"
                    + targetMarkerGuid
                    + "' exists on multiple tracks in the scene; specify targetTrackGuid explicitly.");
        }
        return matches.get(0);
    }

    static Object findTargetMarkerInSceneOrNull(
            final VerifiedMemberResolver resolver,
            final Object scene,
            final Object currentTrack,
            final String targetMarkerGuid,
            final String explicitTargetTrackGuid) {
        try {
            return resolveTargetMarkerInScene(resolver, scene, currentTrack, targetMarkerGuid, explicitTargetTrackGuid);
        } catch (final NoSuchElementException | IllegalArgumentException ignored) {
            return null;
        }
    }

    static void reconcileControlParameters(
            final VerifiedMemberResolver resolver,
            final Object edit,
            final Object marker,
            final List<ParameterId> desired,
            final String transactionLabel) {
        final Set<String> currentIds = new HashSet<>();
        for (final ParameterId id : readControlParamIds(resolver, marker)) {
            currentIds.add(id.value());
        }
        final Set<String> desiredIds = new HashSet<>();
        for (final ParameterId id : desired) {
            desiredIds.add(id.value());
        }
        for (final String existing : currentIds) {
            if (!desiredIds.contains(existing)) {
                final Object nativeId = resolver.construct(ALIAS_PARAMETER_ID_CREATE, existing);
                final Object undo = resolver.invoke(ALIAS_PC_MARKER_ADD_REMOVE_PARAM, marker, nativeId, Boolean.FALSE);
                admitUndoIfPresent(resolver, edit, undo, transactionLabel);
            }
        }
        for (final ParameterId id : desired) {
            if (!currentIds.contains(id.value())) {
                final Object nativeId = resolver.construct(ALIAS_PARAMETER_ID_CREATE, id.value());
                final Object undo = resolver.invoke(ALIAS_PC_MARKER_ADD_REMOVE_PARAM, marker, nativeId, Boolean.TRUE);
                admitUndoIfPresent(resolver, edit, undo, transactionLabel);
            }
        }
    }

    static void applyWeightAttribute(
            final VerifiedMemberResolver resolver,
            final Object edit,
            final Object track,
            final String markerGuid,
            final double weight,
            final String transactionLabel) {
        final Object effect = resolver.invoke(ALIAS_PC_TRACK_OR_ADD_EFFECT, track);
        if (effect == null) {
            return;
        }
        for (final Object attr : asAttributeList(resolver.invoke(ALIAS_EFFECT_ATTRS, effect))) {
            if (attr == null) continue;
            final String attrId = idValue(resolver, resolver.invoke(ALIAS_ATTR_ID, attr));
            if (attrId != null && attrId.contains(markerGuid)) {
                final Object attrUndo = resolver.construct(ALIAS_SIMPLE_UNDO_CREATE, transactionLabel, attr, null);
                admitUndoIfPresent(resolver, edit, attrUndo, transactionLabel);
                resolver.invoke(ALIAS_ATTR_SET_VALUE_AUTO, attr, 0, Double.valueOf(weight));
                return;
            }
        }
    }

    static Map<String, Double> readGroupWeights(final VerifiedMemberResolver resolver, final Object track) {
        final Map<String, Double> weights = new HashMap<>();
        final Object effect = resolver.invoke(ALIAS_PC_TRACK_GROUP_EFFECT, track);
        if (effect == null) {
            return weights;
        }
        for (final Object attr : asAttributeList(resolver.invoke(ALIAS_EFFECT_ATTRS, effect))) {
            if (attr == null) continue;
            final String attrId = idValue(resolver, resolver.invoke(ALIAS_ATTR_ID, attr));
            final Object rawValue = resolver.invoke(ALIAS_ATTR_VALUE, attr, 0);
            if (attrId != null && rawValue instanceof Number n) {
                weights.put(attrId, n.doubleValue());
            }
        }
        return weights;
    }

    static float resolveMarkerWeight(final Map<String, Double> weights, final String markerGuid) {
        final Double exact = weights.get(markerGuid);
        if (exact != null) {
            return exact.floatValue();
        }
        for (final Map.Entry<String, Double> entry : weights.entrySet()) {
            if (entry.getKey().contains(markerGuid)) {
                return entry.getValue().floatValue();
            }
        }
        return 100.0f;
    }

    static List<?> asAttributeList(final Object rawAttrs) {
        if (rawAttrs instanceof Object[] array) {
            return Arrays.asList(array);
        }
        if (rawAttrs instanceof List<?> list) {
            return list;
        }
        return List.of();
    }

    static Object requireModelTrack(final VerifiedMemberResolver resolver, final Object modelSource) {
        return requireModelSceneAndTrack(resolver, modelSource).track();
    }

    static SceneAndTrack requireModelSceneAndTrack(final VerifiedMemberResolver resolver, final Object modelSource) {
        final SceneAndTrack st = findModelSceneAndTrack(resolver, modelSource);
        if (st == null) {
            throw new IllegalStateException(
                    "No open animation scene track is bound to the active model for Parameter Controllers.");
        }
        return st;
    }

    static Object requireGroupSet(final VerifiedMemberResolver resolver, final Object track) {
        final Object groupSet = resolver.invoke(ALIAS_PC_TRACK_GROUP_SET, track);
        if (groupSet == null || !resolver.isInstance(ALIAS_PC_GROUP_SET_CLASS, groupSet)) {
            throw new IllegalStateException("Editor ParamCtrlGroupSet is unavailable on the model track.");
        }
        return groupSet;
    }

    static Object findModelTrack(final VerifiedMemberResolver resolver, final Object modelSource) {
        final SceneAndTrack st = findModelSceneAndTrack(resolver, modelSource);
        return st == null ? null : st.track();
    }

    static SceneAndTrack findModelSceneAndTrack(final VerifiedMemberResolver resolver, final Object modelSource) {
        final Object app = resolver.invokeStatic(ALIAS_APP_INSTANCE);
        final Object project = app == null ? null : resolver.invoke(ALIAS_CURRENT_PROJECT, app);
        if (project == null || !resolver.isInstance(ALIAS_PROJECT_CLASS, project)) {
            return null;
        }
        final String modelGuid = guidValue(resolver, resolver.invoke(ALIAS_MODEL_SOURCE_GUID, modelSource));
        final Object rawChildren = resolver.invoke(ALIAS_PROJECT_CHILDREN, project);
        if (!(rawChildren instanceof List<?> children)) {
            return null;
        }
        for (final Object child : children) {
            if (child == null || !resolver.isInstance(ALIAS_ANIMATION_FILE_CLASS, child)) continue;
            final Object animation = resolver.invoke(ALIAS_ANIMATION_FILE_ANIMATION, child);
            final Object rawScenes = animation == null ? null : resolver.invoke(ALIAS_ANIMATION_SCENES, animation);
            if (!(rawScenes instanceof List<?> scenes)) continue;
            for (final Object scene : scenes) {
                if (scene == null) continue;
                final Object rootTrack = resolver.invoke(ALIAS_SCENE_ROOT_TRACK, scene);
                final Object found = findMatchingTrack(resolver, rootTrack, modelSource, modelGuid);
                if (found != null) {
                    return new SceneAndTrack(scene, found);
                }
            }
        }
        return null;
    }

    record SceneAndTrack(Object scene, Object track) {}

    static Object findMatchingTrack(
            final VerifiedMemberResolver resolver,
            final Object track,
            final Object modelSource,
            final String modelGuid) {
        if (track == null) {
            return null;
        }
        if (resolver.isInstance(ALIAS_TRACK_MODEL_CLASS, track) && resolver.isInstance(ALIAS_PC_TRACK_CLASS, track)) {
            final Object linkedModel = resolver.invoke(ALIAS_TRACK_MODEL_MODEL, track);
            if (linkedModel == modelSource) {
                return track;
            }
            if (linkedModel != null && modelGuid != null) {
                final String linkedGuid = guidValue(resolver, resolver.invoke(ALIAS_MODEL_SOURCE_GUID, linkedModel));
                if (modelGuid.equals(linkedGuid)) {
                    return track;
                }
            }
            // Also check resource-ref file path fallback when model source is unloaded.
            final Object resourceRef = resolver.invoke(ALIAS_TRACK_MODEL_RESOURCE_REF, track);
            final Object srcFile = resourceRef == null ? null : resolver.invoke(ALIAS_RESOURCE_FILE_SRC, resourceRef);
            final Object modelFile = resolver.invoke(ALIAS_FILE_CONTENT_FILE, modelSource);
            if (srcFile != null && Objects.equals(srcFile, modelFile)) {
                return track;
            }
        }
        if (resolver.isInstance(ALIAS_TRACK_GROUP_CLASS, track)) {
            final Object rawChildren = resolver.invoke(ALIAS_TRACK_GROUP_CHILDREN, track);
            if (rawChildren instanceof List<?> children) {
                for (final Object child : children) {
                    final Object found = findMatchingTrack(resolver, child, modelSource, modelGuid);
                    if (found != null) {
                        return found;
                    }
                }
            }
        }
        return null;
    }

    static Object findMarkerByGuid(
            final VerifiedMemberResolver resolver, final Object groupSet, final String markerGuid) {
        final Object rawMarkers = resolver.invoke(ALIAS_PC_GROUP_SET_MARKERS, groupSet);
        if (!(rawMarkers instanceof List<?> markers)) {
            return null;
        }
        for (final Object marker : markers) {
            if (marker == null || !resolver.isInstance(ALIAS_PC_MARKER_CLASS, marker)) continue;
            final String guid = guidValue(resolver, resolver.invoke(ALIAS_PC_MARKER_GUID, marker));
            if (markerGuid.equals(guid)) {
                return marker;
            }
        }
        return null;
    }

    static Object findPointByGuid(
            final VerifiedMemberResolver resolver, final Object groupSet, final String pointGuid) {
        final Object rawPoints = resolver.invoke(ALIAS_PC_GROUP_SET_POINT_LIST, groupSet);
        if (!(rawPoints instanceof List<?> points)) {
            return null;
        }
        for (final Object point : points) {
            if (point == null) continue;
            final String guid = guidValue(resolver, resolver.invoke(ALIAS_PC_POINT_GUID, point));
            if (pointGuid.equals(guid)) {
                return point;
            }
        }
        return null;
    }

    static String findReferencingMarkerGuid(
            final VerifiedMemberResolver resolver, final Object groupSet, final String pointGuid) {
        final Object rawMarkers = resolver.invoke(ALIAS_PC_GROUP_SET_MARKERS, groupSet);
        if (!(rawMarkers instanceof List<?> markers)) {
            return null;
        }
        for (final Object marker : markers) {
            if (marker == null || !resolver.isInstance(ALIAS_PC_MARKER_CLASS, marker)) continue;
            final List<String> bound = readPointGuids(resolver, marker);
            if (bound.contains(pointGuid)) {
                return guidValue(resolver, resolver.invoke(ALIAS_PC_MARKER_GUID, marker));
            }
        }
        return null;
    }

    static ParameterControllerPoint projectPoint(final VerifiedMemberResolver resolver, final Object point) {
        final String guid = guidValue(resolver, resolver.invoke(ALIAS_PC_POINT_GUID, point));
        if (guid == null) {
            return null;
        }
        final boolean canUseEffector = Boolean.TRUE.equals(resolver.invoke(ALIAS_PC_POINT_CAN_USE_EFFECTOR, point));
        if (resolver.isInstance(ALIAS_ART_MESH_POINT_CLASS, point)) {
            final String drawableId = idValue(resolver, resolver.invoke(ALIAS_ART_MESH_POINT_OWNER_ID, point));
            final Object rawTriangle = resolver.invoke(ALIAS_ART_MESH_POINT_TRIANGLE, point);
            final ParameterControllerTrianglePoint triangle =
                    rawTriangle == null ? null : readTriangle(resolver, rawTriangle);
            final Point2 recovery = readPoint2(resolver, resolver.invoke(ALIAS_ART_MESH_POINT_RECOVERY_POINT, point));
            return new ParameterControllerPoint(
                    guid, ParameterControllerPointKind.ART_MESH, canUseEffector, drawableId, triangle, recovery);
        }
        if (resolver.isInstance(ALIAS_INSTANT_DRAG_POINT_CLASS, point)) {
            final Point2 canvasPos = readPoint2(resolver, resolver.invoke(ALIAS_INSTANT_DRAG_POINT_CANVAS_POS, point));
            return new ParameterControllerPoint(
                    guid, ParameterControllerPointKind.INSTANT_DRAG, canUseEffector, null, null, canvasPos);
        }
        return new ParameterControllerPoint(guid, ParameterControllerPointKind.OTHER, canUseEffector, null, null, null);
    }

    static ParameterControllerTrianglePoint readTriangle(
            final VerifiedMemberResolver resolver, final Object rawTriangle) {
        final int pt1 = ((Number) resolver.invoke(ALIAS_TRIANGLE_PT1, rawTriangle)).intValue();
        final double w1 = ((Number) resolver.invoke(ALIAS_TRIANGLE_W1, rawTriangle)).doubleValue();
        final int pt2 = ((Number) resolver.invoke(ALIAS_TRIANGLE_PT2, rawTriangle)).intValue();
        final double w2 = ((Number) resolver.invoke(ALIAS_TRIANGLE_W2, rawTriangle)).doubleValue();
        final int pt3 = ((Number) resolver.invoke(ALIAS_TRIANGLE_PT3, rawTriangle)).intValue();
        final double w3 = ((Number) resolver.invoke(ALIAS_TRIANGLE_W3, rawTriangle)).doubleValue();
        return new ParameterControllerTrianglePoint(pt1, w1, pt2, w2, pt3, w3);
    }

    static Point2 readPoint2(final VerifiedMemberResolver resolver, final Object vec2) {
        if (vec2 == null) {
            return null;
        }
        final float x = ((Number) resolver.invoke(ALIAS_VECTOR2_X, vec2)).floatValue();
        final float y = ((Number) resolver.invoke(ALIAS_VECTOR2_Y, vec2)).floatValue();
        return new Point2(x, y);
    }

    static Object createHostTriangle(
            final VerifiedMemberResolver resolver, final ParameterControllerTrianglePoint triangle) {
        return resolver.construct(
                ALIAS_TRIANGLE_CREATE,
                Integer.valueOf(triangle.vertexIndex1()),
                Double.valueOf(triangle.weight1()),
                Integer.valueOf(triangle.vertexIndex2()),
                Double.valueOf(triangle.weight2()),
                Integer.valueOf(triangle.vertexIndex3()),
                Double.valueOf(triangle.weight3()));
    }

    static Object createHostPoint(final VerifiedMemberResolver resolver, final ParameterControllers.PointSpec spec) {
        if (spec.kind() == ParameterControllerPointKind.ART_MESH) {
            final Object point = resolver.construct(ALIAS_ART_MESH_POINT_CREATE);
            applyPointSpecToHostPoint(resolver, point, spec);
            return point;
        }
        final Object vec = resolver.construct(
                ALIAS_VECTOR2_CREATE,
                Float.valueOf(spec.canvasPosition().x()),
                Float.valueOf(spec.canvasPosition().y()));
        return resolver.construct(ALIAS_INSTANT_DRAG_POINT_CREATE, vec);
    }

    static void applyPointSpecToHostPoint(
            final VerifiedMemberResolver resolver, final Object point, final ParameterControllers.PointSpec spec) {
        if (spec.kind() == ParameterControllerPointKind.ART_MESH) {
            final Object drawableIdObj = resolver.construct(ALIAS_DRAWABLE_ID_CREATE, spec.drawableId());
            resolver.invoke(ALIAS_ART_MESH_POINT_SET_OWNER_ID, point, drawableIdObj);
            resolver.invoke(ALIAS_ART_MESH_POINT_SET_TRIANGLE, point, createHostTriangle(resolver, spec.triangle()));
            if (spec.canvasPosition() != null) {
                final Object recovery = resolver.invoke(ALIAS_ART_MESH_POINT_RECOVERY_POINT, point);
                if (recovery != null) {
                    resolver.invoke(
                            ALIAS_VECTOR2_SET,
                            recovery,
                            Float.valueOf(spec.canvasPosition().x()),
                            Float.valueOf(spec.canvasPosition().y()));
                }
            }
            return;
        }
        final Object canvasPos = resolver.invoke(ALIAS_INSTANT_DRAG_POINT_CANVAS_POS, point);
        if (canvasPos != null) {
            resolver.invoke(
                    ALIAS_VECTOR2_SET,
                    canvasPos,
                    Float.valueOf(spec.canvasPosition().x()),
                    Float.valueOf(spec.canvasPosition().y()));
        }
    }

    static void requireMatchingPointKind(
            final VerifiedMemberResolver resolver,
            final Object existingPoint,
            final ParameterControllerPointKind expectedKind) {
        final boolean matches =
                switch (expectedKind) {
                    case ART_MESH -> resolver.isInstance(ALIAS_ART_MESH_POINT_CLASS, existingPoint);
                    case INSTANT_DRAG -> resolver.isInstance(ALIAS_INSTANT_DRAG_POINT_CLASS, existingPoint);
                    case OTHER -> false;
                };
        if (!matches) {
            throw new IllegalArgumentException(
                    "Existing Parameter Controller point does not match requested kind " + expectedKind);
        }
    }

    static void applyMarkerPointBindings(
            final VerifiedMemberResolver resolver,
            final Object marker,
            final ParameterControllerKind kind,
            final List<Object> boundPoints) {
        if (kind == ParameterControllerKind.DIRECTION) {
            if (!resolver.isInstance(ALIAS_PC_LINE_CLASS, marker)) {
                throw new IllegalArgumentException("Cannot bind two points to a non-DIRECTION controller.");
            }
            final Object startGuid = resolver.invoke(ALIAS_PC_POINT_GUID, boundPoints.get(0));
            final Object endGuid = resolver.invoke(ALIAS_PC_POINT_GUID, boundPoints.get(1));
            resolver.invoke(ALIAS_PC_LINE_SET_START_POINT_GUID, marker, startGuid);
            resolver.invoke(ALIAS_PC_LINE_SET_END_POINT_GUID, marker, endGuid);
        } else {
            if (!resolver.isInstance(ALIAS_PC_SINGLE_CLASS, marker)) {
                throw new IllegalArgumentException("Cannot bind one point to a non-SINGLE_POINT controller.");
            }
            final Object ptGuid = resolver.invoke(ALIAS_PC_POINT_GUID, boundPoints.get(0));
            resolver.invoke(ALIAS_PC_SINGLE_SET_POINT_GUID, marker, ptGuid);
        }
    }

    static boolean verifyPointMoved(
            final VerifiedMemberResolver resolver,
            final Object groupSet,
            final String pointGuid,
            final ParameterControllers.PointPosition position) {
        final Object hostPoint = findPointByGuid(resolver, groupSet, pointGuid);
        if (hostPoint == null) {
            return false;
        }
        final ParameterControllerPoint projected = projectPoint(resolver, hostPoint);
        if (projected == null) {
            return false;
        }
        if (position.drawableId() != null && !position.drawableId().equals(projected.drawableId())) {
            return false;
        }
        if (position.triangle() != null && !position.triangle().equals(projected.triangle())) {
            return false;
        }
        if (position.canvasPosition() != null && !position.canvasPosition().equals(projected.canvasPosition())) {
            return false;
        }
        return true;
    }

    static List<ParameterId> readControlParamIds(final VerifiedMemberResolver resolver, final Object marker) {
        final Object raw = resolver.invoke(ALIAS_PC_MARKER_CONTROL_PARAMS, marker);
        if (!(raw instanceof List<?> list)) {
            return List.of();
        }
        final List<ParameterId> ids = new ArrayList<>();
        for (final Object item : list) {
            final String id = idValue(resolver, item);
            if (id != null) {
                ids.add(new ParameterId(id));
            }
        }
        return List.copyOf(ids);
    }

    static List<String> readPointGuids(final VerifiedMemberResolver resolver, final Object marker) {
        final Object raw = resolver.invoke(ALIAS_PC_MARKER_POINT_GUIDS, marker);
        if (!(raw instanceof List<?> list)) {
            return List.of();
        }
        final List<String> ids = new ArrayList<>();
        for (final Object item : list) {
            final String guid = guidValue(resolver, item);
            if (guid != null) {
                ids.add(guid);
            }
        }
        return List.copyOf(ids);
    }

    static void admitUndoIfPresent(
            final VerifiedMemberResolver resolver,
            final Object edit,
            final Object undo,
            final String transactionLabel) {
        if (undo != null) {
            EditorAuthoringWrite.requireUndoAccepted(
                    resolver.invoke(ALIAS_UNDO_ADD, edit, undo, Boolean.TRUE), transactionLabel);
        }
    }

    static String idValue(final VerifiedMemberResolver resolver, final Object idObject) {
        if (idObject == null) return null;
        final Object raw = resolver.invoke(ALIAS_ID_VALUE, idObject);
        return raw instanceof String s && !s.isBlank() ? s : null;
    }

    static String guidValue(final VerifiedMemberResolver resolver, final Object guidObject) {
        if (guidObject == null) return null;
        final Object raw = resolver.invoke(ALIAS_GUID_VALUE, guidObject);
        return raw instanceof String s && !s.isBlank() ? s : null;
    }

    static String stringOrEmpty(final Object raw) {
        return raw instanceof String s ? s : "";
    }

    record MarkerRecord(
            String guid,
            String name,
            ParameterControllerKind kind,
            boolean standAlone,
            List<ParameterId> controlParameterIds,
            List<String> pointGuids,
            Optional<ParameterControllerTargetTracking> targetTracking,
            Optional<Color> pointColor,
            Optional<Boolean> selectLock)
            implements ParameterControllerMarker {}
}
