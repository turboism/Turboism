package dev.turboism.adapter.cubism.editor.bridge;

import static dev.turboism.adapter.cubism.editor.bridge.ParameterControllerAliases.*;

import dev.turboism.adapter.cubism.editor.physics.PhysicsAuthoringRuntime;
import dev.turboism.adapter.cubism.editor.transaction.EditorAuthoringWrite;
import dev.turboism.core.io.TempFiles;
import dev.turboism.mapping.verification.resolver.VerifiedMemberResolver;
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
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.NoSuchElementException;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;

/** Host scene/track/marker/point/assessor resolution and mutation helpers for {@link NativeParameterControllerBridge}. */
final class ParameterControllerHostSupport {

    final ParameterControllerContext context;
    final VerifiedMemberResolver resolver;

    ParameterControllerHostSupport(final ParameterControllerContext context) {
        this.context = Objects.requireNonNull(context, "context");
        this.resolver = context.resolver();
    }

    GeneratedParameterControllerCallSites handles() {
        return context.handles();
    }

    /** Releases any prebound native call-site handles held by the backing context. */
    public void close() {
        context.close();
    }

    void requireParameterControllerReadAuthorization(final VerifiedMemberResolver resolver, final String message) {
        if (!resolver.authorizesFeature(
                dev.turboism.mapping.verification.selector.EditorParameterControllerReadSelectorContract
                        .ADAPTER_SLICE_ID,
                dev.turboism.mapping.verification.selector.EditorParameterControllerReadSelectorContract.CAPABILITY_ID,
                dev.turboism.mapping.verification.selector.EditorParameterControllerReadSelectorContract
                        .REQUIRED_ALIASES)) {
            throw new UnsupportedOperationException(message);
        }
    }

    void requireParameterControllerWriteAuthorization(final VerifiedMemberResolver resolver, final String message) {
        if (!resolver.authorizesFeature(
                dev.turboism.mapping.verification.selector.EditorParameterControllerWriteSelectorContract
                        .ADAPTER_SLICE_ID,
                dev.turboism.mapping.verification.selector.EditorParameterControllerWriteSelectorContract.CAPABILITY_ID,
                dev.turboism.mapping.verification.selector.EditorParameterControllerWriteSelectorContract
                        .REQUIRED_ALIASES)) {
            throw new UnsupportedOperationException(message);
        }
    }

    void removeMarkerAndAttrs(
            final VerifiedMemberResolver resolver,
            final Object edit,
            final Object track,
            final Object groupSet,
            final Object marker,
            final String transactionLabel) {
        final Object groupEffect = handles().paramCtrlTrackSourceGroupEffect().invoke(track);
        if (groupEffect != null) {
            final Object attrUndo =
                    handles().paramCtrlGroupEffectRemoveMarkerAttrs().invoke(groupEffect, marker);
            admitUndoIfPresent(resolver, edit, attrUndo, transactionLabel);
        }
        final Object markerUndo = handles().paramCtrlGroupSetRemoveMarker().invoke(groupSet, marker);
        admitUndoIfPresent(resolver, edit, markerUndo, transactionLabel);
    }

    void addMarkerAndAttrs(
            final VerifiedMemberResolver resolver,
            final Object edit,
            final Object track,
            final Object groupSet,
            final Object marker,
            final String transactionLabel) {
        final Object markerUndo = handles().paramCtrlGroupSetAddMarker().invoke(groupSet, marker);
        admitUndoIfPresent(resolver, edit, markerUndo, transactionLabel);
        final Object groupEffect =
                handles().paramCtrlTrackSourceOrAddGroupEffect().invoke(track);
        if (groupEffect != null) {
            final Object attrUndo =
                    handles().paramCtrlGroupEffectAddMarkerAttrs().invoke(groupEffect, marker);
            admitUndoIfPresent(resolver, edit, attrUndo, transactionLabel);
        }
    }

    void refreshCalcOrderAndAdmitUndo(
            final VerifiedMemberResolver resolver,
            final Object edit,
            final Object scene,
            final String transactionLabel) {
        final Object calcOrderSet = handles().sceneSourceParamCtrlCalcOrderSet().invoke(scene);
        if (calcOrderSet == null) {
            return;
        }
        final Object undo = handles().paramCtrlCalcOrderSetUndo().invoke(calcOrderSet);
        admitUndoIfPresent(resolver, edit, undo, transactionLabel);
        handles().paramCtrlCalcOrderSetRefresh().invoke(calcOrderSet, scene);
    }

    List<ParameterControllers.CalculationOrderEntry> readCalculationOrderEntries(
            final VerifiedMemberResolver resolver, final Object scene, final Object calcOrderSet) {
        final Object rawList = handles().paramCtrlCalcOrderSetList().invoke(calcOrderSet);
        if (!(rawList instanceof List<?> infos)) {
            return List.of();
        }
        final List<ParameterControllers.CalculationOrderEntry> entries = new ArrayList<>(infos.size());
        for (final Object info : infos) {
            if (info == null) continue;
            final String trackGuid = guidValue(
                    resolver, handles().paramCtrlCalcGroupInfoTrackGuid().invoke(info));
            final boolean enabled = Boolean.TRUE.equals(
                    handles().paramCtrlCalcGroupInfoEnabled().invoke(info));
            final Object group =
                    handles().paramCtrlCalcGroupInfoGroupFromScene().invoke(info, scene);
            if (group == null) continue;
            final String headGuid =
                    guidValue(resolver, handles().paramCtrlGroupHeadGuid().invoke(group));
            if (trackGuid == null || headGuid == null) continue;
            final List<String> controllerGuids = new ArrayList<>();
            final Object rawMarkers = handles().paramCtrlGroupMarkers().invoke(group);
            if (rawMarkers instanceof List<?> markers) {
                for (final Object marker : markers) {
                    if (marker == null) continue;
                    final String guid =
                            guidValue(resolver, handles().paramCtrlMarkerGuid().invoke(marker));
                    if (guid != null) {
                        controllerGuids.add(guid);
                    }
                }
            }
            entries.add(new ParameterControllers.CalculationOrderEntry(trackGuid, headGuid, controllerGuids, enabled));
        }
        return List.copyOf(entries);
    }

    Object invokeHeadlessImport(
            final VerifiedMemberResolver resolver, final Object companion, final Object groupSet, final String json) {
        final String descriptor =
                resolver.verifiedSelector(ALIAS_PC_JSON_IMPORT).descriptor();
        if (descriptor != null && descriptor.contains("Ljava/io/File;")) {
            try (TempFiles.Handle tempFile = TempFiles.create("turboism-paramctrl-", ".paramctrl3.json")) {
                Files.writeString(tempFile.path(), json, StandardCharsets.UTF_8);
                return handles()
                        .paramCtrlJsonSerializerImport()
                        .invoke(companion, groupSet, tempFile.path().toFile(), null);
            } catch (final IOException e) {
                throw new IllegalStateException("Failed to stage temporary .paramctrl3.json file for import.", e);
            }
        }
        return handles().paramCtrlJsonSerializerImport().invoke(companion, groupSet, json);
    }

    boolean supportsSelectLock(final VerifiedMemberResolver resolver) {
        return resolver.authorizesFeature(
                EditorParameterControllerSelectLockSelectorContract.ADAPTER_SLICE_ID,
                EditorParameterControllerSelectLockSelectorContract.CAPABILITY_ID,
                EditorParameterControllerSelectLockSelectorContract.REQUIRED_ALIASES);
    }

    ParameterControllerKind markerKind(final VerifiedMemberResolver resolver, final Object marker) {
        if (handles().paramCtrlLineMarkerClass().isInstance(marker)) {
            return ParameterControllerKind.DIRECTION;
        }
        if (handles().paramCtrlSingleMarkerClass().isInstance(marker)) {
            return ParameterControllerKind.SINGLE_POINT;
        }
        throw new IllegalArgumentException("Unsupported Parameter Controller marker subtype.");
    }

    ParameterControllerAssessorMode resolveAssessorMode(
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

    ParameterControllerTargetTracking readTargetTracking(
            final VerifiedMemberResolver resolver, final Object assessor, final float weight) {
        if (assessor == null) {
            return null;
        }
        final String targetGuid = guidValue(
                resolver, handles().paramCtrlTargetAssessorTargetMarkerGuid().invoke(assessor));
        if (targetGuid == null) {
            return null;
        }
        final String targetTrackGuid = guidValue(
                resolver, handles().paramCtrlTargetAssessorTargetTrackGuid().invoke(assessor));
        final ParameterControllerAssessorMode mode;
        final boolean enablePreStartContact;
        final boolean enablePostEndContact;
        if (handles().paramCtrlSingleAssessorClass().isInstance(assessor)) {
            mode = ParameterControllerAssessorMode.SINGLE_POINT_POSITION;
            enablePreStartContact = false;
            enablePostEndContact = false;
        } else if (handles().paramCtrlDirectionAssessorClass().isInstance(assessor)) {
            mode = ParameterControllerAssessorMode.DIRECTION;
            enablePreStartContact = false;
            enablePostEndContact = false;
        } else if (handles().paramCtrlAimAssessorClass().isInstance(assessor)) {
            mode = ParameterControllerAssessorMode.AIM;
            enablePreStartContact = Boolean.TRUE.equals(
                    handles().paramCtrlAimAssessorEnablePreStartContact().invoke(assessor));
            enablePostEndContact = Boolean.TRUE.equals(
                    handles().paramCtrlAimAssessorEnablePostEndContact().invoke(assessor));
        } else if (handles().paramCtrlAreaAssessorClass().isInstance(assessor)) {
            mode = ParameterControllerAssessorMode.AREA_POSITION;
            enablePreStartContact = Boolean.TRUE.equals(
                    handles().paramCtrlAreaAssessorEnablePreStartContact().invoke(assessor));
            enablePostEndContact = Boolean.TRUE.equals(
                    handles().paramCtrlAreaAssessorEnablePostEndContact().invoke(assessor));
        } else {
            mode = null;
            enablePreStartContact = false;
            enablePostEndContact = false;
        }
        return new ParameterControllerTargetTracking(
                targetGuid, weight, mode, enablePreStartContact, enablePostEndContact, targetTrackGuid);
    }

    Optional<Color> readPointColor(final VerifiedMemberResolver resolver, final Object marker) {
        final Object rawColor = handles().paramCtrlMarkerPointColor().invoke(marker);
        if (rawColor == null) {
            return Optional.empty();
        }
        final float red = ((Number) handles().floatColorRed().invoke(rawColor)).floatValue();
        final float green = ((Number) handles().floatColorGreen().invoke(rawColor)).floatValue();
        final float blue = ((Number) handles().floatColorBlue().invoke(rawColor)).floatValue();
        final float alpha = ((Number) handles().floatColorAlpha().invoke(rawColor)).floatValue();
        return Optional.of(new Color(red, green, blue, alpha));
    }

    void applyPointColor(
            final VerifiedMemberResolver resolver,
            final Object edit,
            final PhysicsAuthoringRuntime authoringRuntime,
            final Object marker,
            final Color color,
            final boolean admitUndo,
            final String transactionLabel) {
        final Object hostColor = handles().paramCtrlMarkerPointColor().invoke(marker);
        if (hostColor == null) {
            return;
        }
        if (admitUndo) {
            authoringRuntime.admitSimpleUndo(edit, transactionLabel, hostColor, () -> {});
        }
        handles().floatColorSetRed().invoke(hostColor, Float.valueOf(color.red()));
        handles().floatColorSetGreen().invoke(hostColor, Float.valueOf(color.green()));
        handles().floatColorSetBlue().invoke(hostColor, Float.valueOf(color.blue()));
        handles().floatColorSetAlpha().invoke(hostColor, Float.valueOf(color.alpha()));
    }

    Object buildTargetAssessor(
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
                handles().paramCtrlSingleAssessorCreate().construct(ownerMarker, targetMarker);
            case DIRECTION -> handles().paramCtrlDirectionAssessorCreate().construct(ownerMarker, targetMarker);
            case AIM -> {
                final Object assessor = handles().paramCtrlAimAssessorCreate().construct(ownerMarker, targetMarker);
                handles()
                        .paramCtrlAimAssessorSetEnablePreStartContact()
                        .invoke(assessor, Boolean.valueOf(tracking.enablePreStartContact()));
                handles()
                        .paramCtrlAimAssessorSetEnablePostEndContact()
                        .invoke(assessor, Boolean.valueOf(tracking.enablePostEndContact()));
                yield assessor;
            }
            case AREA_POSITION -> {
                final Object assessor = handles().paramCtrlAreaAssessorCreate().construct(ownerMarker, targetMarker);
                handles()
                        .paramCtrlAreaAssessorSetEnablePreStartContact()
                        .invoke(assessor, Boolean.valueOf(tracking.enablePreStartContact()));
                handles()
                        .paramCtrlAreaAssessorSetEnablePostEndContact()
                        .invoke(assessor, Boolean.valueOf(tracking.enablePostEndContact()));
                yield assessor;
            }
        };
    }

    List<Object> collectParamCtrlTracksInScene(
            final VerifiedMemberResolver resolver, final Object scene, final Object currentTrack) {
        final List<Object> tracks = new ArrayList<>();
        final Set<Object> seen = Collections.newSetFromMap(new IdentityHashMap<>());
        if (currentTrack != null && seen.add(currentTrack)) {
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
                && handles().paramCtrlTrackProviderClass().isInstance(scene)) {
            final Object rawTracks = handles().paramCtrlTrackProviderAllTracks().invoke(scene);
            if (rawTracks instanceof List<?> providedTracks) {
                for (final Object candidate : providedTracks) {
                    if (candidate != null && seen.add(candidate)) {
                        tracks.add(candidate);
                    }
                }
                return tracks;
            }
        }
        final Object rootTrack =
                scene == null ? null : handles().sceneSourceRootTrack().invoke(scene);
        collectParamCtrlTracksRecursive(resolver, rootTrack, tracks, seen);
        return tracks;
    }

    void collectParamCtrlTracksRecursive(
            final VerifiedMemberResolver resolver, final Object node, final List<Object> out, final Set<Object> seen) {
        if (node == null) {
            return;
        }
        if (handles().paramCtrlTrackSourceClass().isInstance(node) && seen.add(node)) {
            out.add(node);
        }
        if (handles().trackGroupClass().isInstance(node)) {
            final Object rawChildren = handles().trackGroupChildren().invoke(node);
            if (rawChildren instanceof List<?> children) {
                for (final Object child : children) {
                    collectParamCtrlTracksRecursive(resolver, child, out, seen);
                }
            }
        }
    }

    Object resolveTargetMarkerInScene(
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
                        guidValue(resolver, handles().trackSourceGuid().invoke(candidateTrack));
                if (explicitTargetTrackGuid.equals(candidateTrackGuid)) {
                    matchedTrack = candidateTrack;
                    break;
                }
            }
            if (matchedTrack == null) {
                throw new NoSuchElementException(
                        "Target parameter controller track not found in scene: " + explicitTargetTrackGuid);
            }
            final Object candidateGroupSet =
                    handles().paramCtrlTrackSourceGroupSet().invoke(matchedTrack);
            final Object found = candidateGroupSet == null
                            || !handles().paramCtrlGroupSetClass().isInstance(candidateGroupSet)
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
            final Object candidateGroupSet =
                    handles().paramCtrlTrackSourceGroupSet().invoke(candidateTrack);
            if (candidateGroupSet == null || !handles().paramCtrlGroupSetClass().isInstance(candidateGroupSet)) {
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

    Object findTargetMarkerInSceneOrNull(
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

    void reconcileControlParameters(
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
                final Object nativeId = handles().parameterIdCreate().construct(existing);
                final Object undo =
                        handles().paramCtrlMarkerAddOrRemoveControlParam().invoke(marker, nativeId, Boolean.FALSE);
                admitUndoIfPresent(resolver, edit, undo, transactionLabel);
            }
        }
        for (final ParameterId id : desired) {
            if (!currentIds.contains(id.value())) {
                final Object nativeId = handles().parameterIdCreate().construct(id.value());
                final Object undo =
                        handles().paramCtrlMarkerAddOrRemoveControlParam().invoke(marker, nativeId, Boolean.TRUE);
                admitUndoIfPresent(resolver, edit, undo, transactionLabel);
            }
        }
    }

    void applyWeightAttribute(
            final VerifiedMemberResolver resolver,
            final Object edit,
            final Object track,
            final String markerGuid,
            final double weight,
            final String transactionLabel) {
        final Object effect = handles().paramCtrlTrackSourceOrAddGroupEffect().invoke(track);
        if (effect == null) {
            return;
        }
        for (final Object attr : asAttributeList(handles().effectAttrs().invoke(effect))) {
            if (attr == null) continue;
            final String attrId = idValue(resolver, handles().attrId().invoke(attr));
            if (attrId != null && attrId.contains(markerGuid)) {
                final Object attrUndo = handles().simpleUndoCreate().construct(transactionLabel, attr, null);
                admitUndoIfPresent(resolver, edit, attrUndo, transactionLabel);
                handles().attrSetValueAuto().invoke(attr, 0, Double.valueOf(weight));
                return;
            }
        }
    }

    Map<String, Double> readGroupWeights(final VerifiedMemberResolver resolver, final Object track) {
        final Map<String, Double> weights = new HashMap<>();
        final Object effect = handles().paramCtrlTrackSourceGroupEffect().invoke(track);
        if (effect == null) {
            return weights;
        }
        for (final Object attr : asAttributeList(handles().effectAttrs().invoke(effect))) {
            if (attr == null) continue;
            final String attrId = idValue(resolver, handles().attrId().invoke(attr));
            final Object rawValue = handles().attrValue().invoke(attr, 0);
            if (attrId != null && rawValue instanceof Number n) {
                weights.put(attrId, n.doubleValue());
            }
        }
        return weights;
    }

    float resolveMarkerWeight(final Map<String, Double> weights, final String markerGuid) {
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

    List<?> asAttributeList(final Object rawAttrs) {
        if (rawAttrs instanceof Object[] array) {
            return Arrays.asList(array);
        }
        if (rawAttrs instanceof List<?> list) {
            return list;
        }
        return List.of();
    }

    Object requireModelTrack(final VerifiedMemberResolver resolver, final Object modelSource) {
        return requireModelSceneAndTrack(resolver, modelSource).track();
    }

    SceneAndTrack requireModelSceneAndTrack(final VerifiedMemberResolver resolver, final Object modelSource) {
        final SceneAndTrack st = findModelSceneAndTrack(resolver, modelSource);
        if (st == null) {
            throw new IllegalStateException(
                    "No open animation scene track is bound to the active model for Parameter Controllers.");
        }
        return st;
    }

    Object requireGroupSet(final VerifiedMemberResolver resolver, final Object track) {
        final Object groupSet = handles().paramCtrlTrackSourceGroupSet().invoke(track);
        if (groupSet == null || !handles().paramCtrlGroupSetClass().isInstance(groupSet)) {
            throw new IllegalStateException("Editor ParamCtrlGroupSet is unavailable on the model track.");
        }
        return groupSet;
    }

    Object findModelTrack(final VerifiedMemberResolver resolver, final Object modelSource) {
        final SceneAndTrack st = findModelSceneAndTrack(resolver, modelSource);
        return st == null ? null : st.track();
    }

    SceneAndTrack findModelSceneAndTrack(final VerifiedMemberResolver resolver, final Object modelSource) {
        final Object app = handles().appControllerInstance().invokeStatic();
        final Object project =
                app == null ? null : handles().appControllerCurrentProject().invoke(app);
        if (project == null || !handles().projectClass().isInstance(project)) {
            return null;
        }
        final String modelGuid = guidValue(resolver, handles().modelSourceGuid().invoke(modelSource));
        final Object rawChildren = handles().projectChildren().invoke(project);
        if (!(rawChildren instanceof List<?> children)) {
            return null;
        }
        for (final Object child : children) {
            if (child == null || !handles().animationFileContentClass().isInstance(child)) continue;
            final Object animation = handles().animationFileContentAnimation().invoke(child);
            final Object rawScenes =
                    animation == null ? null : handles().animationScenes().invoke(animation);
            if (!(rawScenes instanceof List<?> scenes)) continue;
            for (final Object scene : scenes) {
                if (scene == null) continue;
                final Object rootTrack = handles().sceneSourceRootTrack().invoke(scene);
                final Object found = findMatchingTrack(resolver, rootTrack, modelSource, modelGuid);
                if (found != null) {
                    return new SceneAndTrack(scene, found);
                }
            }
        }
        return null;
    }

    record SceneAndTrack(Object scene, Object track) {}

    Object findMatchingTrack(
            final VerifiedMemberResolver resolver,
            final Object track,
            final Object modelSource,
            final String modelGuid) {
        if (track == null) {
            return null;
        }
        if (handles().trackModelClass().isInstance(track)
                && handles().paramCtrlTrackSourceClass().isInstance(track)) {
            final Object linkedModel = handles().trackModelModel().invoke(track);
            if (linkedModel == modelSource) {
                return track;
            }
            if (linkedModel != null && modelGuid != null) {
                final String linkedGuid =
                        guidValue(resolver, handles().modelSourceGuid().invoke(linkedModel));
                if (modelGuid.equals(linkedGuid)) {
                    return track;
                }
            }
            // Also check resource-ref file path fallback when model source is unloaded.
            final Object resourceRef = handles().trackModelResourceRef().invoke(track);
            final Object srcFile =
                    resourceRef == null ? null : handles().resourceFileSrcFile().invoke(resourceRef);
            final Object modelFile = handles().fileContentFile().invoke(modelSource);
            if (srcFile != null && Objects.equals(srcFile, modelFile)) {
                return track;
            }
        }
        if (handles().trackGroupClass().isInstance(track)) {
            final Object rawChildren = handles().trackGroupChildren().invoke(track);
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

    Object findMarkerByGuid(final VerifiedMemberResolver resolver, final Object groupSet, final String markerGuid) {
        final Object rawMarkers = handles().paramCtrlGroupSetMarkers().invoke(groupSet);
        if (!(rawMarkers instanceof List<?> markers)) {
            return null;
        }
        for (final Object marker : markers) {
            if (marker == null || !handles().paramCtrlMarkerClass().isInstance(marker)) continue;
            final String guid =
                    guidValue(resolver, handles().paramCtrlMarkerGuid().invoke(marker));
            if (markerGuid.equals(guid)) {
                return marker;
            }
        }
        return null;
    }

    Object findPointByGuid(final VerifiedMemberResolver resolver, final Object groupSet, final String pointGuid) {
        final Object rawPoints = handles().paramCtrlGroupSetPointList().invoke(groupSet);
        if (!(rawPoints instanceof List<?> points)) {
            return null;
        }
        for (final Object point : points) {
            if (point == null) continue;
            final String guid =
                    guidValue(resolver, handles().paramCtrlPointGuid().invoke(point));
            if (pointGuid.equals(guid)) {
                return point;
            }
        }
        return null;
    }

    String findReferencingMarkerGuid(
            final VerifiedMemberResolver resolver, final Object groupSet, final String pointGuid) {
        final Object rawMarkers = handles().paramCtrlGroupSetMarkers().invoke(groupSet);
        if (!(rawMarkers instanceof List<?> markers)) {
            return null;
        }
        for (final Object marker : markers) {
            if (marker == null || !handles().paramCtrlMarkerClass().isInstance(marker)) continue;
            final List<String> bound = readPointGuids(resolver, marker);
            if (bound.contains(pointGuid)) {
                return guidValue(resolver, handles().paramCtrlMarkerGuid().invoke(marker));
            }
        }
        return null;
    }

    ParameterControllerPoint projectPoint(final VerifiedMemberResolver resolver, final Object point) {
        final String guid = guidValue(resolver, handles().paramCtrlPointGuid().invoke(point));
        if (guid == null) {
            return null;
        }
        final boolean canUseEffector =
                Boolean.TRUE.equals(handles().paramCtrlPointCanUseEffector().invoke(point));
        if (handles().artMeshParamCtrlPointClass().isInstance(point)) {
            final String drawableId = idValue(
                    resolver, handles().artMeshParamCtrlPointOwnerArtMeshId().invoke(point));
            final Object rawTriangle = handles().artMeshParamCtrlPointTriangle().invoke(point);
            final ParameterControllerTrianglePoint triangle =
                    rawTriangle == null ? null : readTriangle(resolver, rawTriangle);
            final Point2 recovery = readPoint2(
                    resolver, handles().artMeshParamCtrlPointRecoveryPoint().invoke(point));
            return new ParameterControllerPoint(
                    guid, ParameterControllerPointKind.ART_MESH, canUseEffector, drawableId, triangle, recovery);
        }
        if (handles().instantDragEditPointClass().isInstance(point)) {
            final Point2 canvasPos = readPoint2(
                    resolver, handles().instantDragEditPointCanvasPos().invoke(point));
            return new ParameterControllerPoint(
                    guid, ParameterControllerPointKind.INSTANT_DRAG, canUseEffector, null, null, canvasPos);
        }
        return new ParameterControllerPoint(guid, ParameterControllerPointKind.OTHER, canUseEffector, null, null, null);
    }

    ParameterControllerTrianglePoint readTriangle(final VerifiedMemberResolver resolver, final Object rawTriangle) {
        final int pt1 = ((Number) handles().pointInTrianglePtIndex1().invoke(rawTriangle)).intValue();
        final double w1 = ((Number) handles().pointInTriangleWeight1().invoke(rawTriangle)).doubleValue();
        final int pt2 = ((Number) handles().pointInTrianglePtIndex2().invoke(rawTriangle)).intValue();
        final double w2 = ((Number) handles().pointInTriangleWeight2().invoke(rawTriangle)).doubleValue();
        final int pt3 = ((Number) handles().pointInTrianglePtIndex3().invoke(rawTriangle)).intValue();
        final double w3 = ((Number) handles().pointInTriangleWeight3().invoke(rawTriangle)).doubleValue();
        return new ParameterControllerTrianglePoint(pt1, w1, pt2, w2, pt3, w3);
    }

    Point2 readPoint2(final VerifiedMemberResolver resolver, final Object vec2) {
        if (vec2 == null) {
            return null;
        }
        final float x = ((Number) handles().vector2X().invoke(vec2)).floatValue();
        final float y = ((Number) handles().vector2Y().invoke(vec2)).floatValue();
        return new Point2(x, y);
    }

    Object createHostTriangle(final VerifiedMemberResolver resolver, final ParameterControllerTrianglePoint triangle) {
        return handles()
                .pointInTriangleCreate()
                .construct(
                        Integer.valueOf(triangle.vertexIndex1()),
                        Double.valueOf(triangle.weight1()),
                        Integer.valueOf(triangle.vertexIndex2()),
                        Double.valueOf(triangle.weight2()),
                        Integer.valueOf(triangle.vertexIndex3()),
                        Double.valueOf(triangle.weight3()));
    }

    Object createHostPoint(final VerifiedMemberResolver resolver, final ParameterControllers.PointSpec spec) {
        if (spec.kind() == ParameterControllerPointKind.ART_MESH) {
            final Object point = handles().artMeshParamCtrlPointCreate().construct();
            applyPointSpecToHostPoint(resolver, point, spec);
            return point;
        }
        final Object vec = handles()
                .vector2Create()
                .construct(
                        Float.valueOf(spec.canvasPosition().x()),
                        Float.valueOf(spec.canvasPosition().y()));
        return handles().instantDragEditPointCreate().construct(vec);
    }

    void applyPointSpecToHostPoint(
            final VerifiedMemberResolver resolver, final Object point, final ParameterControllers.PointSpec spec) {
        if (spec.kind() == ParameterControllerPointKind.ART_MESH) {
            final Object drawableIdObj = handles().drawableIdCreate().construct(spec.drawableId());
            handles().artMeshParamCtrlPointSetOwnerArtMeshId().invoke(point, drawableIdObj);
            handles().artMeshParamCtrlPointSetTriangle().invoke(point, createHostTriangle(resolver, spec.triangle()));
            if (spec.canvasPosition() != null) {
                final Object recovery =
                        handles().artMeshParamCtrlPointRecoveryPoint().invoke(point);
                if (recovery != null) {
                    handles()
                            .vector2Set()
                            .invoke(
                                    recovery,
                                    Float.valueOf(spec.canvasPosition().x()),
                                    Float.valueOf(spec.canvasPosition().y()));
                }
            }
            return;
        }
        final Object canvasPos = handles().instantDragEditPointCanvasPos().invoke(point);
        if (canvasPos != null) {
            handles()
                    .vector2Set()
                    .invoke(
                            canvasPos,
                            Float.valueOf(spec.canvasPosition().x()),
                            Float.valueOf(spec.canvasPosition().y()));
        }
    }

    void requireMatchingPointKind(
            final VerifiedMemberResolver resolver,
            final Object existingPoint,
            final ParameterControllerPointKind expectedKind) {
        final boolean matches =
                switch (expectedKind) {
                    case ART_MESH -> handles().artMeshParamCtrlPointClass().isInstance(existingPoint);
                    case INSTANT_DRAG -> handles().instantDragEditPointClass().isInstance(existingPoint);
                    case OTHER -> false;
                };
        if (!matches) {
            throw new IllegalArgumentException(
                    "Existing Parameter Controller point does not match requested kind " + expectedKind);
        }
    }

    void applyMarkerPointBindings(
            final VerifiedMemberResolver resolver,
            final Object marker,
            final ParameterControllerKind kind,
            final List<Object> boundPoints) {
        if (kind == ParameterControllerKind.DIRECTION) {
            if (!handles().paramCtrlLineMarkerClass().isInstance(marker)) {
                throw new IllegalArgumentException("Cannot bind two points to a non-DIRECTION controller.");
            }
            final Object startGuid = handles().paramCtrlPointGuid().invoke(boundPoints.get(0));
            final Object endGuid = handles().paramCtrlPointGuid().invoke(boundPoints.get(1));
            handles().paramCtrlLineMarkerSetStartPointGuid().invoke(marker, startGuid);
            handles().paramCtrlLineMarkerSetEndPointGuid().invoke(marker, endGuid);
        } else {
            if (!handles().paramCtrlSingleMarkerClass().isInstance(marker)) {
                throw new IllegalArgumentException("Cannot bind one point to a non-SINGLE_POINT controller.");
            }
            final Object ptGuid = handles().paramCtrlPointGuid().invoke(boundPoints.get(0));
            handles().paramCtrlSingleMarkerSetPointGuid().invoke(marker, ptGuid);
        }
    }

    boolean verifyPointMoved(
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

    List<ParameterId> readControlParamIds(final VerifiedMemberResolver resolver, final Object marker) {
        final Object raw = handles().paramCtrlMarkerControlParamIds().invoke(marker);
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

    List<String> readPointGuids(final VerifiedMemberResolver resolver, final Object marker) {
        final Object raw = handles().paramCtrlMarkerPointGuids().invoke(marker);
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

    void admitUndoIfPresent(
            final VerifiedMemberResolver resolver,
            final Object edit,
            final Object undo,
            final String transactionLabel) {
        if (undo != null) {
            EditorAuthoringWrite.requireUndoAccepted(
                    handles().undoAdd().invoke(edit, undo, Boolean.TRUE), transactionLabel);
        }
    }

    String idValue(final VerifiedMemberResolver resolver, final Object idObject) {
        if (idObject == null) return null;
        final Object raw = handles().idValue().invoke(idObject);
        return raw instanceof String s && !s.isBlank() ? s : null;
    }

    String guidValue(final VerifiedMemberResolver resolver, final Object guidObject) {
        if (guidObject == null) return null;
        final Object raw = handles().guidValue().invoke(guidObject);
        return raw instanceof String s && !s.isBlank() ? s : null;
    }

    String stringOrEmpty(final Object raw) {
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
