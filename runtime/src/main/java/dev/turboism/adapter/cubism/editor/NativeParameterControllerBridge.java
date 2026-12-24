package dev.turboism.adapter.cubism.editor;

import dev.turboism.adapter.cubism.editor.host.EditorHostThread;
import dev.turboism.adapter.cubism.editor.transaction.EditorAuthoringWrite;
import dev.turboism.mapping.verification.VerifiedMemberResolver;
import dev.turboism.sdk.cubism.id.ParameterId;
import dev.turboism.sdk.cubism.model.ParameterControllerKind;
import dev.turboism.sdk.cubism.model.ParameterControllerMarker;
import dev.turboism.sdk.cubism.model.ParameterControllerTargetTracking;
import dev.turboism.sdk.cubism.model.ParameterControllers;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.NoSuchElementException;
import java.util.Objects;
import java.util.Set;

/**
 * Reads, mutates, and imports/exports native Cubism 5.2+ Animation Parameter Controllers
 * ({@code ParamCtrlGroupSet}) on the Editor thread without opening dialogs.
 */
final class NativeParameterControllerBridge {

    private static final String UPSERT_WRITE_LABEL = "Upsert Parameter Controller";
    private static final String UPSERT_OPERATION_ID = "cubism.model.parameter-controller.upsert";
    private static final String UPSERT_ACTION_NAME = "Turboism: Upsert Parameter Controller";
    private static final String UPSERT_REFUSAL_LABEL = "ParameterControllers.upsertMarker";

    private static final String REMOVE_WRITE_LABEL = "Remove Parameter Controller";
    private static final String REMOVE_OPERATION_ID = "cubism.model.parameter-controller.remove";
    private static final String REMOVE_ACTION_NAME = "Turboism: Remove Parameter Controller";
    private static final String REMOVE_REFUSAL_LABEL = "ParameterControllers.removeMarker";

    private static final String IMPORT_WRITE_LABEL = "Import Parameter Controllers JSON";
    private static final String IMPORT_OPERATION_ID = "cubism.model.parameter-controller.import";
    private static final String IMPORT_ACTION_NAME = "Turboism: Import Parameter Controllers";
    private static final String IMPORT_REFUSAL_LABEL = "ParameterControllers.importJson";

    private static final String ALIAS_APP_INSTANCE = "cubism.editor-model.app-controller.instance";
    private static final String ALIAS_CURRENT_PROJECT = "cubism.editor-model.app-controller.current-project";
    private static final String ALIAS_PROJECT_CLASS = "cubism.editor-model.project.class";
    private static final String ALIAS_PROJECT_CHILDREN = "cubism.editor-model.project.children";
    private static final String ALIAS_ANIMATION_FILE_CLASS = "cubism.editor-model.animation-file-content.class";
    private static final String ALIAS_ANIMATION_FILE_ANIMATION = "cubism.editor-model.animation-file-content.animation";
    private static final String ALIAS_ANIMATION_SCENES = "cubism.editor-model.animation.scenes";
    private static final String ALIAS_SCENE_ROOT_TRACK = "cubism.editor-model.scene-source.root-track";
    private static final String ALIAS_TRACK_GROUP_CLASS = "cubism.editor-model.track-group.class";
    private static final String ALIAS_TRACK_GROUP_CHILDREN = "cubism.editor-model.track-group.children";
    private static final String ALIAS_TRACK_MODEL_CLASS = "cubism.editor-model.track-model.class";
    private static final String ALIAS_TRACK_MODEL_MODEL = "cubism.editor-model.track-model.model";
    private static final String ALIAS_TRACK_MODEL_RESOURCE_REF = "cubism.editor-model.track-model.resource-ref";
    private static final String ALIAS_RESOURCE_FILE_SRC = "cubism.editor-model.resource-file.src-file";
    private static final String ALIAS_FILE_CONTENT_FILE = "cubism.editor-model.file-content.file";
    private static final String ALIAS_MODEL_SOURCE_GUID = "cubism.editor-model.model-source.guid";
    private static final String ALIAS_GUID_VALUE = "cubism.editor-model.guid.value";
    private static final String ALIAS_ID_VALUE = "cubism.editor-model.id.value";
    private static final String ALIAS_PARAMETER_ID_CREATE = "cubism.editor-model.parameter-id.create";
    private static final String ALIAS_UNDO_ADD = "cubism.editor-model.undo.add";

    private static final String ALIAS_EFFECT_ATTRS = "cubism.editor-model.effect.attrs";
    private static final String ALIAS_ATTR_ID = "cubism.editor-model.attr.id";
    private static final String ALIAS_ATTR_VALUE = "cubism.editor-model.attr.value";
    private static final String ALIAS_ATTR_SET_VALUE_AUTO = "cubism.editor-model.attr.set-value-auto";

    private static final String ALIAS_PC_TRACK_CLASS = "cubism.editor-model.param-ctrl-track-source.class";
    private static final String ALIAS_PC_TRACK_GROUP_SET = "cubism.editor-model.param-ctrl-track-source.group-set";
    private static final String ALIAS_PC_TRACK_GROUP_EFFECT =
            "cubism.editor-model.param-ctrl-track-source.group-effect";
    private static final String ALIAS_PC_TRACK_OR_ADD_EFFECT =
            "cubism.editor-model.param-ctrl-track-source.or-add-group-effect";
    private static final String ALIAS_PC_GROUP_SET_CLASS = "cubism.editor-model.param-ctrl-group-set.class";
    private static final String ALIAS_PC_GROUP_SET_MARKERS = "cubism.editor-model.param-ctrl-group-set.markers";
    private static final String ALIAS_PC_GROUP_SET_ADD_MARKER = "cubism.editor-model.param-ctrl-group-set.add-marker";
    private static final String ALIAS_PC_GROUP_SET_REMOVE_MARKER =
            "cubism.editor-model.param-ctrl-group-set.remove-marker";

    private static final String ALIAS_PC_MARKER_CLASS = "cubism.editor-model.param-ctrl-marker.class";
    private static final String ALIAS_PC_MARKER_GUID = "cubism.editor-model.param-ctrl-marker.guid";
    private static final String ALIAS_PC_MARKER_NAME = "cubism.editor-model.param-ctrl-marker.name";
    private static final String ALIAS_PC_MARKER_SET_NAME = "cubism.editor-model.param-ctrl-marker.set-name";
    private static final String ALIAS_PC_MARKER_STAND_ALONE = "cubism.editor-model.param-ctrl-marker.stand-alone";
    private static final String ALIAS_PC_MARKER_SET_STAND_ALONE =
            "cubism.editor-model.param-ctrl-marker.set-stand-alone";
    private static final String ALIAS_PC_MARKER_CONTROL_PARAMS =
            "cubism.editor-model.param-ctrl-marker.control-param-ids";
    private static final String ALIAS_PC_MARKER_ADD_REMOVE_PARAM =
            "cubism.editor-model.param-ctrl-marker.add-or-remove-control-param";
    private static final String ALIAS_PC_MARKER_POINT_GUIDS = "cubism.editor-model.param-ctrl-marker.point-guids";
    private static final String ALIAS_PC_MARKER_ASSESSOR = "cubism.editor-model.param-ctrl-marker.target-assessor";
    private static final String ALIAS_PC_MARKER_SET_ASSESSOR =
            "cubism.editor-model.param-ctrl-marker.set-target-assessor";

    private static final String ALIAS_PC_SINGLE_CLASS = "cubism.editor-model.param-ctrl-single-marker.class";
    private static final String ALIAS_PC_SINGLE_CREATE = "cubism.editor-model.param-ctrl-single-marker.create";
    private static final String ALIAS_PC_LINE_CLASS = "cubism.editor-model.param-ctrl-line-marker.class";
    private static final String ALIAS_PC_LINE_CREATE = "cubism.editor-model.param-ctrl-line-marker.create";
    private static final String ALIAS_PC_ASSESSOR_TARGET_GUID =
            "cubism.editor-model.param-ctrl-target-assessor.target-marker-guid";
    private static final String ALIAS_PC_SINGLE_ASSESSOR_CREATE =
            "cubism.editor-model.param-ctrl-single-assessor.create";
    private static final String ALIAS_PC_DIRECTION_ASSESSOR_CREATE =
            "cubism.editor-model.param-ctrl-direction-assessor.create";

    private static final String ALIAS_PC_JSON_CREATE = "cubism.editor-model.param-ctrl-json-serializer.create";
    private static final String ALIAS_PC_JSON_EXPORT = "cubism.editor-model.param-ctrl-json-serializer.export";
    private static final String ALIAS_PC_JSON_COMPANION = "cubism.editor-model.param-ctrl-json-serializer.companion";
    private static final String ALIAS_PC_JSON_IMPORT = "cubism.editor-model.param-ctrl-json-serializer.import";

    private NativeParameterControllerBridge() {}

    static List<ParameterControllerMarker> listControllers(
            final VerifiedMemberResolver resolver, final Object modelSource) {
        final Object track = findModelTrack(resolver, modelSource);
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
            final ParameterControllerTargetTracking tracking;
            if (assessor != null) {
                final String targetGuid = guidValue(resolver, resolver.invoke(ALIAS_PC_ASSESSOR_TARGET_GUID, assessor));
                final float weight = weights.getOrDefault(guid, 100.0).floatValue();
                tracking = targetGuid != null ? new ParameterControllerTargetTracking(targetGuid, weight) : null;
            } else {
                tracking = null;
            }
            out.add(new MarkerRecord(
                    guid, name, kind, standAlone, controlParams, pointIds, java.util.Optional.ofNullable(tracking)));
        }
        return List.copyOf(out);
    }

    static String exportJson(final VerifiedMemberResolver resolver, final Object modelSource) {
        final Object track = requireModelTrack(resolver, modelSource);
        final Object groupSet = requireGroupSet(resolver, track);
        final Object serializer = resolver.construct(ALIAS_PC_JSON_CREATE);
        final Object raw = resolver.invoke(ALIAS_PC_JSON_EXPORT, serializer, groupSet);
        if (!(raw instanceof String json)) {
            throw new IllegalStateException("Editor parameter controller JSON serializer returned a non-string value.");
        }
        return json;
    }

    static void upsertController(
            final VerifiedMemberResolver resolver,
            final EditorParameterCombinedAccess.ModelGuard modelGuard,
            final PhysicsAuthoringRuntime authoringRuntime,
            final String identity,
            final Object modelSource,
            final Object model,
            final ParameterControllers.ControllerSpec spec) {
        Objects.requireNonNull(spec, "spec");
        if (authoringRuntime == null) {
            throw new UnsupportedOperationException(
                    "Parameter Controller authoring requires a verified authoring transaction runtime.");
        }
        EditorHostThread.dispatch(UPSERT_WRITE_LABEL, () -> {
            modelGuard.requireCurrent(identity, model);
            final Object track = requireModelTrack(resolver, modelSource);
            final Object groupSet = requireGroupSet(resolver, track);
            final Object existing =
                    spec.controllerGuid() == null ? null : findMarkerByGuid(resolver, groupSet, spec.controllerGuid());
            if (spec.controllerGuid() != null && existing == null) {
                throw new NoSuchElementException("Parameter controller marker not found: " + spec.controllerGuid());
            }
            final Object targetMarker = spec.targetTracking() == null
                    ? null
                    : findMarkerByGuid(resolver, groupSet, spec.targetTracking().targetControllerGuid());
            if (spec.targetTracking() != null && targetMarker == null) {
                throw new NoSuchElementException("Target parameter controller marker not found: "
                        + spec.targetTracking().targetControllerGuid());
            }
            final Object[] activeMarker = new Object[1];
            final String[] resultGuid = new String[1];
            final String subjectId = identity + ":parameter-controller:"
                    + (spec.controllerGuid() != null ? spec.controllerGuid() : spec.name());

            authoringRuntime
                    .authoringWriter()
                    .apply(EditorAuthoringWrite.of(UPSERT_OPERATION_ID, UPSERT_ACTION_NAME)
                            .subject(subjectId)
                            .refusalLabel(UPSERT_REFUSAL_LABEL)
                            .admit((edit, transactionLabel) -> {
                                final Object marker;
                                if (existing != null) {
                                    marker = existing;
                                    authoringRuntime.admitSimpleUndo(edit, transactionLabel, marker, () -> {});
                                } else {
                                    marker = spec.kind() == ParameterControllerKind.DIRECTION
                                            ? resolver.construct(ALIAS_PC_LINE_CREATE)
                                            : resolver.construct(ALIAS_PC_SINGLE_CREATE);
                                    final Object addUndo =
                                            resolver.invoke(ALIAS_PC_GROUP_SET_ADD_MARKER, groupSet, marker);
                                    admitUndoIfPresent(resolver, edit, addUndo, transactionLabel);
                                }
                                activeMarker[0] = marker;
                                resultGuid[0] = guidValue(resolver, resolver.invoke(ALIAS_PC_MARKER_GUID, marker));

                                resolver.invoke(ALIAS_PC_MARKER_SET_NAME, marker, spec.name());
                                admitUndoIfPresent(
                                        resolver,
                                        edit,
                                        resolver.invoke(
                                                ALIAS_PC_MARKER_SET_STAND_ALONE,
                                                marker,
                                                Boolean.valueOf(spec.standAlone())),
                                        transactionLabel);

                                reconcileControlParameters(
                                        resolver, edit, marker, spec.controlParameterIds(), transactionLabel);

                                final Object assessor =
                                        buildTargetAssessor(resolver, marker, targetMarker, spec.kind());
                                admitUndoIfPresent(
                                        resolver,
                                        edit,
                                        resolver.invoke(ALIAS_PC_MARKER_SET_ASSESSOR, marker, assessor),
                                        transactionLabel);

                                if (spec.targetTracking() != null && resultGuid[0] != null) {
                                    applyWeightAttribute(
                                            resolver,
                                            track,
                                            resultGuid[0],
                                            spec.targetTracking().weight());
                                }
                            })
                            .mutate(() -> {})
                            .verifyApplied(() -> resultGuid[0] != null
                                    && findMarkerByGuid(resolver, groupSet, resultGuid[0]) != null)
                            .refresh(PhysicsAuthoringRuntime.PHYSICS_REFRESH_REQUIREMENTS)
                            .afterCommit(() -> authoringRuntime.notifyCommitted(subjectId, UPSERT_ACTION_NAME))
                            .build());
            modelGuard.requireCurrent(identity, model);
            return null;
        });
    }

    static void removeController(
            final VerifiedMemberResolver resolver,
            final EditorParameterCombinedAccess.ModelGuard modelGuard,
            final PhysicsAuthoringRuntime authoringRuntime,
            final String identity,
            final Object modelSource,
            final Object model,
            final String markerId) {
        Objects.requireNonNull(markerId, "markerId");
        if (markerId.isBlank()) {
            throw new IllegalArgumentException("markerId must not be blank.");
        }
        if (authoringRuntime == null) {
            throw new UnsupportedOperationException(
                    "Parameter Controller authoring requires a verified authoring transaction runtime.");
        }
        EditorHostThread.dispatch(REMOVE_WRITE_LABEL, () -> {
            modelGuard.requireCurrent(identity, model);
            final Object track = requireModelTrack(resolver, modelSource);
            final Object groupSet = requireGroupSet(resolver, track);
            final Object existing = findMarkerByGuid(resolver, groupSet, markerId);
            if (existing == null) {
                return null;
            }
            final String subjectId = identity + ":parameter-controller:" + markerId;
            authoringRuntime
                    .authoringWriter()
                    .apply(EditorAuthoringWrite.of(REMOVE_OPERATION_ID, REMOVE_ACTION_NAME)
                            .subject(subjectId)
                            .refusalLabel(REMOVE_REFUSAL_LABEL)
                            .admit((edit, transactionLabel) -> {
                                final Object undo =
                                        resolver.invoke(ALIAS_PC_GROUP_SET_REMOVE_MARKER, groupSet, existing);
                                admitUndoIfPresent(resolver, edit, undo, transactionLabel);
                            })
                            .mutate(() -> {})
                            .verifyApplied(() -> findMarkerByGuid(resolver, groupSet, markerId) == null)
                            .refresh(PhysicsAuthoringRuntime.PHYSICS_REFRESH_REQUIREMENTS)
                            .afterCommit(() -> authoringRuntime.notifyCommitted(subjectId, REMOVE_ACTION_NAME))
                            .build());
            modelGuard.requireCurrent(identity, model);
            return null;
        });
    }

    static void importJson(
            final VerifiedMemberResolver resolver,
            final EditorParameterCombinedAccess.ModelGuard modelGuard,
            final PhysicsAuthoringRuntime authoringRuntime,
            final String identity,
            final Object modelSource,
            final Object model,
            final String json) {
        Objects.requireNonNull(json, "json");
        if (json.isBlank()) {
            throw new IllegalArgumentException("Parameter controller JSON must not be blank.");
        }
        if (authoringRuntime == null) {
            throw new UnsupportedOperationException(
                    "Parameter Controller authoring requires a verified authoring transaction runtime.");
        }
        EditorHostThread.dispatch(IMPORT_WRITE_LABEL, () -> {
            modelGuard.requireCurrent(identity, model);
            final Object track = requireModelTrack(resolver, modelSource);
            final Object groupSet = requireGroupSet(resolver, track);
            final Object companion = resolver.readStaticField(ALIAS_PC_JSON_COMPANION);
            if (companion == null) {
                throw new IllegalStateException("Editor parameter controller JSON importer companion is unavailable.");
            }
            final String subjectId = identity + ":parameter-controller:import";
            authoringRuntime
                    .authoringWriter()
                    .apply(EditorAuthoringWrite.of(IMPORT_OPERATION_ID, IMPORT_ACTION_NAME)
                            .subject(subjectId)
                            .refusalLabel(IMPORT_REFUSAL_LABEL)
                            .admit((edit, transactionLabel) -> {
                                final Object importUndo = invokeHeadlessImport(resolver, companion, groupSet, json);
                                admitUndoIfPresent(resolver, edit, importUndo, transactionLabel);
                            })
                            .mutate(() -> {})
                            .verifyApplied(() -> true)
                            .refresh(PhysicsAuthoringRuntime.PHYSICS_REFRESH_REQUIREMENTS)
                            .afterCommit(() -> authoringRuntime.notifyCommitted(subjectId, IMPORT_ACTION_NAME))
                            .build());
            modelGuard.requireCurrent(identity, model);
            return null;
        });
    }

    private static Object invokeHeadlessImport(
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

    private static Object buildTargetAssessor(
            final VerifiedMemberResolver resolver,
            final Object ownerMarker,
            final Object targetMarker,
            final ParameterControllerKind kind) {
        if (targetMarker == null) {
            return null;
        }
        if (kind == ParameterControllerKind.DIRECTION) {
            if (!resolver.isInstance(ALIAS_PC_LINE_CLASS, ownerMarker)
                    || !resolver.isInstance(ALIAS_PC_LINE_CLASS, targetMarker)) {
                throw new IllegalArgumentException(
                        "Direction target tracking requires both owner and target markers to be DIRECTION controllers.");
            }
            return resolver.construct(ALIAS_PC_DIRECTION_ASSESSOR_CREATE, ownerMarker, targetMarker);
        }
        if (!resolver.isInstance(ALIAS_PC_SINGLE_CLASS, ownerMarker)
                || !resolver.isInstance(ALIAS_PC_SINGLE_CLASS, targetMarker)) {
            throw new IllegalArgumentException(
                    "Single-point target tracking requires both owner and target markers to be SINGLE_POINT controllers.");
        }
        return resolver.construct(ALIAS_PC_SINGLE_ASSESSOR_CREATE, ownerMarker, targetMarker);
    }

    private static void reconcileControlParameters(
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

    private static void applyWeightAttribute(
            final VerifiedMemberResolver resolver, final Object track, final String markerGuid, final double weight) {
        final Object effect = resolver.invoke(ALIAS_PC_TRACK_OR_ADD_EFFECT, track);
        if (effect == null) {
            return;
        }
        final Object rawAttrs = resolver.invoke(ALIAS_EFFECT_ATTRS, effect);
        if (!(rawAttrs instanceof List<?> attrs)) {
            return;
        }
        for (final Object attr : attrs) {
            if (attr == null) continue;
            final String attrId = idValue(resolver, resolver.invoke(ALIAS_ATTR_ID, attr));
            if (attrId != null && attrId.contains(markerGuid)) {
                resolver.invoke(ALIAS_ATTR_SET_VALUE_AUTO, attr, Double.valueOf(weight));
                return;
            }
        }
    }

    private static Map<String, Double> readGroupWeights(final VerifiedMemberResolver resolver, final Object track) {
        final Map<String, Double> weights = new HashMap<>();
        final Object effect = resolver.invoke(ALIAS_PC_TRACK_GROUP_EFFECT, track);
        if (effect == null) {
            return weights;
        }
        final Object rawAttrs = resolver.invoke(ALIAS_EFFECT_ATTRS, effect);
        if (!(rawAttrs instanceof List<?> attrs)) {
            return weights;
        }
        for (final Object attr : attrs) {
            if (attr == null) continue;
            final String attrId = idValue(resolver, resolver.invoke(ALIAS_ATTR_ID, attr));
            final Object rawValue = resolver.invoke(ALIAS_ATTR_VALUE, attr);
            if (attrId != null && rawValue instanceof Number n) {
                weights.put(attrId, n.doubleValue());
            }
        }
        return weights;
    }

    private static Object requireModelTrack(final VerifiedMemberResolver resolver, final Object modelSource) {
        final Object track = findModelTrack(resolver, modelSource);
        if (track == null) {
            throw new IllegalStateException(
                    "No open animation scene track is bound to the active model for Parameter Controllers.");
        }
        return track;
    }

    private static Object requireGroupSet(final VerifiedMemberResolver resolver, final Object track) {
        final Object groupSet = resolver.invoke(ALIAS_PC_TRACK_GROUP_SET, track);
        if (groupSet == null || !resolver.isInstance(ALIAS_PC_GROUP_SET_CLASS, groupSet)) {
            throw new IllegalStateException("Editor ParamCtrlGroupSet is unavailable on the model track.");
        }
        return groupSet;
    }

    private static Object findModelTrack(final VerifiedMemberResolver resolver, final Object modelSource) {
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
                    return found;
                }
            }
        }
        return null;
    }

    private static Object findMatchingTrack(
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

    private static Object findMarkerByGuid(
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

    private static List<ParameterId> readControlParamIds(final VerifiedMemberResolver resolver, final Object marker) {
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

    private static List<String> readPointGuids(final VerifiedMemberResolver resolver, final Object marker) {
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

    private static void admitUndoIfPresent(
            final VerifiedMemberResolver resolver,
            final Object edit,
            final Object undo,
            final String transactionLabel) {
        if (undo != null) {
            EditorAuthoringWrite.requireUndoAccepted(
                    resolver.invoke(ALIAS_UNDO_ADD, edit, undo, Boolean.TRUE), transactionLabel);
        }
    }

    private static String idValue(final VerifiedMemberResolver resolver, final Object idObject) {
        if (idObject == null) return null;
        final Object raw = resolver.invoke(ALIAS_ID_VALUE, idObject);
        return raw instanceof String s && !s.isBlank() ? s : null;
    }

    private static String guidValue(final VerifiedMemberResolver resolver, final Object guidObject) {
        if (guidObject == null) return null;
        final Object raw = resolver.invoke(ALIAS_GUID_VALUE, guidObject);
        return raw instanceof String s && !s.isBlank() ? s : null;
    }

    private static String stringOrEmpty(final Object raw) {
        return raw instanceof String s ? s : "";
    }

    private record MarkerRecord(
            String guid,
            String name,
            ParameterControllerKind kind,
            boolean standAlone,
            List<ParameterId> controlParameterIds,
            List<String> pointGuids,
            java.util.Optional<ParameterControllerTargetTracking> targetTracking)
            implements ParameterControllerMarker {}
}
