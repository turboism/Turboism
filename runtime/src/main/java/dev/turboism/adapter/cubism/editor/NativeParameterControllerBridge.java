package dev.turboism.adapter.cubism.editor;

import dev.turboism.adapter.cubism.editor.host.EditorHostThread;
import dev.turboism.adapter.cubism.editor.transaction.EditorAuthoringTransactionCoordinator;
import dev.turboism.adapter.cubism.editor.transaction.EditorAuthoringWrite;
import dev.turboism.adapter.cubism.optimization.baking.AnimationBakingBridge;
import dev.turboism.mapping.verification.VerifiedMemberResolver;
import dev.turboism.sdk.cubism.id.ParameterId;
import dev.turboism.sdk.cubism.model.ParameterControllerContactClamp;
import dev.turboism.sdk.cubism.model.ParameterControllerKind;
import dev.turboism.sdk.cubism.model.ParameterControllerMarker;
import dev.turboism.sdk.cubism.model.ParameterControllerPoint;
import dev.turboism.sdk.cubism.model.ParameterControllerPointKind;
import dev.turboism.sdk.cubism.model.ParameterControllerTargetTracking;
import dev.turboism.sdk.cubism.model.ParameterControllerTrackingMode;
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
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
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

    private static final String CONVERT_LINE_WRITE_LABEL = "Convert Parameter Controllers to Line";
    private static final String CONVERT_LINE_OPERATION_ID = "cubism.model.parameter-controller.convert-to-line";
    private static final String CONVERT_LINE_ACTION_NAME = "Turboism: Convert to Line Parameter Controller";
    private static final String CONVERT_LINE_REFUSAL_LABEL = "ParameterControllers.convertToLineController";

    private static final String SPLIT_LINE_WRITE_LABEL = "Split Line Parameter Controller";
    private static final String SPLIT_LINE_OPERATION_ID = "cubism.model.parameter-controller.split-line";
    private static final String SPLIT_LINE_ACTION_NAME = "Turboism: Split Line Parameter Controller";
    private static final String SPLIT_LINE_REFUSAL_LABEL = "ParameterControllers.splitLineController";

    private static final String REVERSE_LINE_WRITE_LABEL = "Reverse Line Parameter Controller Direction";
    private static final String REVERSE_LINE_OPERATION_ID = "cubism.model.parameter-controller.reverse-line-direction";
    private static final String REVERSE_LINE_ACTION_NAME = "Turboism: Reverse Line Parameter Controller Direction";
    private static final String REVERSE_LINE_REFUSAL_LABEL = "ParameterControllers.reverseLineControllerDirection";

    private static final String CALC_ORDER_WRITE_LABEL = "Set Parameter Controller Calculation Order";
    private static final String CALC_ORDER_OPERATION_ID = "cubism.model.parameter-controller.set-calculation-order";
    private static final String CALC_ORDER_ACTION_NAME = "Turboism: Set Parameter Controller Calculation Order";
    private static final String CALC_ORDER_REFUSAL_LABEL = "ParameterControllers.setCalculationOrder";

    private static final String PREVIEW_BAKE_WRITE_LABEL = "Preview Bake Parameter Controllers";
    private static final String PREVIEW_BAKE_ACTION_NAME = "Turboism: Preview Bake Parameter Controllers";

    private static final String UPSERT_POINT_WRITE_LABEL = "Upsert Parameter Controller Point";
    private static final String UPSERT_POINT_OPERATION_ID = "cubism.model.parameter-controller.upsert-point";
    private static final String UPSERT_POINT_ACTION_NAME = "Turboism: Upsert Parameter Controller Point";
    private static final String UPSERT_POINT_REFUSAL_LABEL = "ParameterControllers.upsertPoint";

    private static final String MOVE_POINT_WRITE_LABEL = "Move Parameter Controller Point";
    private static final String MOVE_POINT_OPERATION_ID = "cubism.model.parameter-controller.move-point";
    private static final String MOVE_POINT_ACTION_NAME = "Turboism: Move Parameter Controller Point";
    private static final String MOVE_POINT_REFUSAL_LABEL = "ParameterControllers.movePoint";

    private static final String REMOVE_POINT_WRITE_LABEL = "Remove Parameter Controller Point";
    private static final String REMOVE_POINT_OPERATION_ID = "cubism.model.parameter-controller.remove-point";
    private static final String REMOVE_POINT_ACTION_NAME = "Turboism: Remove Parameter Controller Point";
    private static final String REMOVE_POINT_REFUSAL_LABEL = "ParameterControllers.removePoint";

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
    private static final String ALIAS_SIMPLE_UNDO_CREATE = "cubism.editor-model.simple-undo.create";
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

    private static final String ALIAS_C_ARRAY_LIST_CREATE = "cubism.editor-model.c-array-list.create";
    private static final String ALIAS_PC_GROUP_SET_POINT = "cubism.editor-model.param-ctrl-group-set.point";
    private static final String ALIAS_PC_MARKER_TRACK_GUID = "cubism.editor-model.param-ctrl-marker.track-guid";
    private static final String ALIAS_PC_SINGLE_POINT_GUID = "cubism.editor-model.param-ctrl-single-marker.point-guid";
    private static final String ALIAS_PC_SINGLE_CREATE_WITH_POINT =
            "cubism.editor-model.param-ctrl-single-marker.create-with-point";
    private static final String ALIAS_PC_LINE_START_POINT_GUID =
            "cubism.editor-model.param-ctrl-line-marker.start-point-guid";
    private static final String ALIAS_PC_LINE_END_POINT_GUID =
            "cubism.editor-model.param-ctrl-line-marker.end-point-guid";
    private static final String ALIAS_PC_LINE_CREATE_WITH_POINTS =
            "cubism.editor-model.param-ctrl-line-marker.create-with-points";
    private static final String ALIAS_PC_GROUP_EFFECT_ADD_ATTRS =
            "cubism.editor-model.param-ctrl-group-effect.add-marker-attrs";
    private static final String ALIAS_PC_GROUP_EFFECT_REMOVE_ATTRS =
            "cubism.editor-model.param-ctrl-group-effect.remove-marker-attrs";

    private static final String ALIAS_SCENE_CALC_ORDER_SET =
            "cubism.editor-model.scene-source.param-ctrl-calc-order-set";
    private static final String ALIAS_CALC_ORDER_LIST = "cubism.editor-model.param-ctrl-calc-order-set.list";
    private static final String ALIAS_CALC_ORDER_SET_LIST = "cubism.editor-model.param-ctrl-calc-order-set.set-list";
    private static final String ALIAS_CALC_ORDER_REFRESH = "cubism.editor-model.param-ctrl-calc-order-set.refresh";
    private static final String ALIAS_CALC_ORDER_UNDO = "cubism.editor-model.param-ctrl-calc-order-set.undo";
    private static final String ALIAS_CALC_GROUP_INFO_TRACK_GUID =
            "cubism.editor-model.param-ctrl-calc-group-info.track-guid";
    private static final String ALIAS_CALC_GROUP_INFO_ENABLED =
            "cubism.editor-model.param-ctrl-calc-group-info.enabled";
    private static final String ALIAS_CALC_GROUP_INFO_SET_ENABLED =
            "cubism.editor-model.param-ctrl-calc-group-info.set-enabled";
    private static final String ALIAS_CALC_GROUP_INFO_GROUP_FROM_SCENE =
            "cubism.editor-model.param-ctrl-calc-group-info.group-from-scene";
    private static final String ALIAS_PC_GROUP_HEAD_GUID = "cubism.editor-model.param-ctrl-group.head-guid";
    private static final String ALIAS_PC_GROUP_MARKERS = "cubism.editor-model.param-ctrl-group.markers";

    private static final String ALIAS_PC_BAKE_UTILS_INSTANCE = "cubism.editor-model.param-ctrl-bake-utils.instance";
    private static final String ALIAS_PC_BAKE_UTILS_GROUPS = "cubism.editor-model.param-ctrl-bake-utils.bake-groups";
    private static final String ALIAS_PC_BAKE_UTILS_PREVIEW_BAKE =
            "cubism.editor-model.param-ctrl-bake-utils.preview-bake";

    private static final String ALIAS_TRACK_SOURCE_GUID = "cubism.editor-model.track-source.guid";
    private static final String ALIAS_DRAWABLE_ID_CREATE = "cubism.editor-model.drawable-id.create";
    private static final String ALIAS_VECTOR2_CREATE = "cubism.editor-model.vector2.create";
    private static final String ALIAS_VECTOR2_SET = "cubism.editor-model.vector2.set";
    private static final String ALIAS_VECTOR2_X = "cubism.editor-model.vector2.x";
    private static final String ALIAS_VECTOR2_Y = "cubism.editor-model.vector2.y";

    private static final String ALIAS_PC_GROUP_SET_POINT_LIST = "cubism.editor-model.param-ctrl-group-set.point-list";
    private static final String ALIAS_PC_GROUP_SET_ADD_POINT = "cubism.editor-model.param-ctrl-group-set.add-point";
    private static final String ALIAS_PC_GROUP_SET_REMOVE_POINT =
            "cubism.editor-model.param-ctrl-group-set.remove-point";
    private static final String ALIAS_PC_GROUP_SET_SET_DIRTY = "cubism.editor-model.param-ctrl-group-set.set-dirty";

    private static final String ALIAS_PC_POINT_GUID = "cubism.editor-model.param-ctrl-point.guid";
    private static final String ALIAS_PC_POINT_CAN_USE_EFFECTOR =
            "cubism.editor-model.param-ctrl-point.can-use-effector";
    private static final String ALIAS_ART_MESH_POINT_CLASS = "cubism.editor-model.art-mesh-param-ctrl-point.class";
    private static final String ALIAS_ART_MESH_POINT_CREATE = "cubism.editor-model.art-mesh-param-ctrl-point.create";
    private static final String ALIAS_ART_MESH_POINT_OWNER_ID =
            "cubism.editor-model.art-mesh-param-ctrl-point.owner-art-mesh-id";
    private static final String ALIAS_ART_MESH_POINT_SET_OWNER_ID =
            "cubism.editor-model.art-mesh-param-ctrl-point.set-owner-art-mesh-id";
    private static final String ALIAS_ART_MESH_POINT_TRIANGLE =
            "cubism.editor-model.art-mesh-param-ctrl-point.triangle";
    private static final String ALIAS_ART_MESH_POINT_SET_TRIANGLE =
            "cubism.editor-model.art-mesh-param-ctrl-point.set-triangle";
    private static final String ALIAS_ART_MESH_POINT_RECOVERY_POINT =
            "cubism.editor-model.art-mesh-param-ctrl-point.recovery-point";
    private static final String ALIAS_INSTANT_DRAG_POINT_CLASS = "cubism.editor-model.instant-drag-edit-point.class";
    private static final String ALIAS_INSTANT_DRAG_POINT_CREATE = "cubism.editor-model.instant-drag-edit-point.create";
    private static final String ALIAS_INSTANT_DRAG_POINT_CANVAS_POS =
            "cubism.editor-model.instant-drag-edit-point.canvas-pos";

    private static final String ALIAS_TRIANGLE_CREATE = "cubism.editor-model.point-in-triangle.create";
    private static final String ALIAS_TRIANGLE_PT1 = "cubism.editor-model.point-in-triangle.pt-index-1";
    private static final String ALIAS_TRIANGLE_W1 = "cubism.editor-model.point-in-triangle.weight-1";
    private static final String ALIAS_TRIANGLE_PT2 = "cubism.editor-model.point-in-triangle.pt-index-2";
    private static final String ALIAS_TRIANGLE_W2 = "cubism.editor-model.point-in-triangle.weight-2";
    private static final String ALIAS_TRIANGLE_PT3 = "cubism.editor-model.point-in-triangle.pt-index-3";
    private static final String ALIAS_TRIANGLE_W3 = "cubism.editor-model.point-in-triangle.weight-3";

    private static final String ALIAS_PC_SINGLE_SET_POINT_GUID =
            "cubism.editor-model.param-ctrl-single-marker.set-point-guid";
    private static final String ALIAS_PC_LINE_SET_START_POINT_GUID =
            "cubism.editor-model.param-ctrl-line-marker.set-start-point-guid";
    private static final String ALIAS_PC_LINE_SET_END_POINT_GUID =
            "cubism.editor-model.param-ctrl-line-marker.set-end-point-guid";

    private static final String ALIAS_PC_MARKER_MARK_COLOR = "cubism.editor-model.param-ctrl-marker.mark-color";
    private static final String ALIAS_PC_MARKER_SET_MARK_COLOR = "cubism.editor-model.param-ctrl-marker.set-mark-color";
    private static final String ALIAS_PC_MARKER_SELECTION_LOCK = "cubism.editor-model.param-ctrl-marker.selection-lock";
    private static final String ALIAS_PC_MARKER_SET_SELECTION_LOCK =
            "cubism.editor-model.param-ctrl-marker.set-selection-lock";
    private static final String ALIAS_PC_AIM_ASSESSOR_CLASS = "cubism.editor-model.param-ctrl-aim-assessor.class";
    private static final String ALIAS_PC_AIM_ASSESSOR_CREATE = "cubism.editor-model.param-ctrl-aim-assessor.create";
    private static final String ALIAS_PC_AREA_ASSESSOR_CLASS =
            "cubism.editor-model.param-ctrl-area-position-assessor.class";
    private static final String ALIAS_PC_AREA_ASSESSOR_CREATE =
            "cubism.editor-model.param-ctrl-area-position-assessor.create";
    private static final String ALIAS_PC_ASSESSOR_CONTACT_BEFORE_START =
            "cubism.editor-model.param-ctrl-target-assessor.contact-before-start";
    private static final String ALIAS_PC_ASSESSOR_SET_CONTACT_BEFORE_START =
            "cubism.editor-model.param-ctrl-target-assessor.set-contact-before-start";
    private static final String ALIAS_PC_ASSESSOR_CONTACT_AFTER_END =
            "cubism.editor-model.param-ctrl-target-assessor.contact-after-end";
    private static final String ALIAS_PC_ASSESSOR_SET_CONTACT_AFTER_END =
            "cubism.editor-model.param-ctrl-target-assessor.set-contact-after-end";

    /** Deepest animation track nesting inspected while resolving a cross-track tracking target. */
    private static final int MAX_TRACK_NESTING_DEPTH = 64;

    private NativeParameterControllerBridge() {}

    static List<ParameterControllerMarker> listControllers(
            final VerifiedMemberResolver resolver, final Object modelSource) {
        final SceneAndTrack st = findModelSceneAndTrack(resolver, modelSource);
        if (st == null) {
            return List.of();
        }
        final Object scene = st.scene();
        final Object track = st.track();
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
                final float weight = resolveMarkerWeight(weights, guid);
                if (targetGuid == null) {
                    tracking = null;
                } else {
                    final ParameterControllerTrackingMode mode = readTrackingMode(resolver, assessor, kind);
                    tracking = new ParameterControllerTargetTracking(
                            targetGuid,
                            weight,
                            mode,
                            findTargetTrackGuid(resolver, scene, groupSet, targetGuid),
                            mode.contactClampSupported() ? readContactClamp(resolver, assessor) : null);
                }
            } else {
                tracking = null;
            }
            out.add(new MarkerRecord(
                    guid,
                    name,
                    kind,
                    standAlone,
                    controlParams,
                    pointIds,
                    java.util.Optional.ofNullable(tracking),
                    readMarkColor(resolver, marker),
                    readSelectionLock(resolver, marker)));
        }
        return List.copyOf(out);
    }

    static List<ParameterControllerPoint> listPoints(final VerifiedMemberResolver resolver, final Object modelSource) {
        if (!resolver.authorizesFeature(
                dev.turboism.mapping.verification.selector.EditorParameterControllerReadSelectorContract
                        .ADAPTER_SLICE_ID,
                dev.turboism.mapping.verification.selector.EditorParameterControllerReadSelectorContract.CAPABILITY_ID,
                dev.turboism.mapping.verification.selector.EditorParameterControllerReadSelectorContract
                        .REQUIRED_ALIASES)) {
            throw new UnsupportedOperationException(
                    "Parameter Controllers point inspection requires Cubism Editor 5.2+ verified selectors.");
        }
        final Object track = findModelTrack(resolver, modelSource);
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

    static String upsertPoint(
            final VerifiedMemberResolver resolver,
            final EditorParameterCombinedAccess.ModelGuard modelGuard,
            final PhysicsAuthoringRuntime authoringRuntime,
            final String identity,
            final Object modelSource,
            final Object model,
            final ParameterControllers.PointSpec spec) {
        Objects.requireNonNull(spec, "spec");
        if (authoringRuntime == null) {
            throw new UnsupportedOperationException(
                    "Parameter Controller point authoring requires a verified authoring transaction runtime.");
        }
        return EditorHostThread.dispatch(UPSERT_POINT_WRITE_LABEL, () -> {
            modelGuard.requireCurrent(identity, model);
            final SceneAndTrack st = requireModelSceneAndTrack(resolver, modelSource);
            final Object groupSet = requireGroupSet(resolver, st.track());
            final Object existing =
                    spec.pointGuid() == null ? null : findPointByGuid(resolver, groupSet, spec.pointGuid());
            if (spec.pointGuid() != null && existing == null) {
                throw new NoSuchElementException("Parameter controller point not found: " + spec.pointGuid());
            }
            if (existing != null) {
                requireMatchingPointKind(resolver, existing, spec.kind());
            }
            final String[] resultGuid = new String[1];
            final String subjectId = identity + ":parameter-controller-point:"
                    + (spec.pointGuid() != null ? spec.pointGuid() : spec.kind().name());
            authoringRuntime
                    .authoringWriter()
                    .apply(EditorAuthoringWrite.of(UPSERT_POINT_OPERATION_ID, UPSERT_POINT_ACTION_NAME)
                            .subject(subjectId)
                            .refusalLabel(UPSERT_POINT_REFUSAL_LABEL)
                            .admit((edit, transactionLabel) -> {
                                final Object point;
                                if (existing != null) {
                                    point = existing;
                                    authoringRuntime.admitSimpleUndo(edit, transactionLabel, point, () -> {});
                                    applyPointSpecToHostPoint(resolver, point, spec);
                                } else {
                                    point = createHostPoint(resolver, spec);
                                    admitUndoIfPresent(
                                            resolver,
                                            edit,
                                            resolver.invoke(ALIAS_PC_GROUP_SET_ADD_POINT, groupSet, point),
                                            transactionLabel);
                                }
                                resultGuid[0] = guidValue(resolver, resolver.invoke(ALIAS_PC_POINT_GUID, point));
                                resolver.invoke(ALIAS_PC_GROUP_SET_SET_DIRTY, groupSet);
                            })
                            .mutate(() -> {})
                            .verifyApplied(() ->
                                    resultGuid[0] != null && findPointByGuid(resolver, groupSet, resultGuid[0]) != null)
                            .refresh(PhysicsAuthoringRuntime.PHYSICS_REFRESH_REQUIREMENTS)
                            .afterCommit(() -> authoringRuntime.notifyCommitted(subjectId, UPSERT_POINT_ACTION_NAME))
                            .build());
            modelGuard.requireCurrent(identity, model);
            return resultGuid[0];
        });
    }

    static void movePoint(
            final VerifiedMemberResolver resolver,
            final EditorParameterCombinedAccess.ModelGuard modelGuard,
            final PhysicsAuthoringRuntime authoringRuntime,
            final String identity,
            final Object modelSource,
            final Object model,
            final String pointGuid,
            final ParameterControllers.PointPosition position) {
        Objects.requireNonNull(pointGuid, "pointGuid");
        Objects.requireNonNull(position, "position");
        if (pointGuid.isBlank()) {
            throw new IllegalArgumentException("pointGuid must not be blank.");
        }
        if (authoringRuntime == null) {
            throw new UnsupportedOperationException(
                    "Parameter Controller point authoring requires a verified authoring transaction runtime.");
        }
        EditorHostThread.dispatch(MOVE_POINT_WRITE_LABEL, () -> {
            modelGuard.requireCurrent(identity, model);
            final SceneAndTrack st = requireModelSceneAndTrack(resolver, modelSource);
            final Object groupSet = requireGroupSet(resolver, st.track());
            final Object existing = findPointByGuid(resolver, groupSet, pointGuid);
            if (existing == null) {
                throw new NoSuchElementException("Parameter controller point not found: " + pointGuid);
            }
            final boolean isArtMesh = resolver.isInstance(ALIAS_ART_MESH_POINT_CLASS, existing);
            final boolean isInstantDrag = !isArtMesh && resolver.isInstance(ALIAS_INSTANT_DRAG_POINT_CLASS, existing);
            if (!isArtMesh && !isInstantDrag) {
                throw new UnsupportedOperationException(
                        "Cannot move unsupported Parameter Controller point subtype: " + pointGuid);
            }
            if (isInstantDrag) {
                if (position.drawableId() != null || position.triangle() != null) {
                    throw new IllegalArgumentException(
                            "INSTANT_DRAG points only support canvasPosition updates, not drawableId or triangle.");
                }
                if (position.canvasPosition() == null) {
                    throw new IllegalArgumentException("INSTANT_DRAG move requires non-null canvasPosition.");
                }
            }
            final String subjectId = identity + ":parameter-controller-point:" + pointGuid;
            authoringRuntime
                    .authoringWriter()
                    .apply(EditorAuthoringWrite.of(MOVE_POINT_OPERATION_ID, MOVE_POINT_ACTION_NAME)
                            .subject(subjectId)
                            .refusalLabel(MOVE_POINT_REFUSAL_LABEL)
                            .admit((edit, transactionLabel) -> {
                                authoringRuntime.admitSimpleUndo(edit, transactionLabel, existing, () -> {});
                                if (isArtMesh) {
                                    if (position.drawableId() != null) {
                                        final Object drawableIdObj =
                                                resolver.construct(ALIAS_DRAWABLE_ID_CREATE, position.drawableId());
                                        resolver.invoke(ALIAS_ART_MESH_POINT_SET_OWNER_ID, existing, drawableIdObj);
                                    }
                                    if (position.triangle() != null) {
                                        final Object triObj = createHostTriangle(resolver, position.triangle());
                                        resolver.invoke(ALIAS_ART_MESH_POINT_SET_TRIANGLE, existing, triObj);
                                    }
                                    if (position.canvasPosition() != null) {
                                        final Object recovery =
                                                resolver.invoke(ALIAS_ART_MESH_POINT_RECOVERY_POINT, existing);
                                        if (recovery != null) {
                                            resolver.invoke(
                                                    ALIAS_VECTOR2_SET,
                                                    recovery,
                                                    Float.valueOf(position.canvasPosition()
                                                            .x()),
                                                    Float.valueOf(position.canvasPosition()
                                                            .y()));
                                        }
                                    }
                                } else {
                                    final Object canvasPos =
                                            resolver.invoke(ALIAS_INSTANT_DRAG_POINT_CANVAS_POS, existing);
                                    if (canvasPos != null) {
                                        resolver.invoke(
                                                ALIAS_VECTOR2_SET,
                                                canvasPos,
                                                Float.valueOf(position.canvasPosition()
                                                        .x()),
                                                Float.valueOf(position.canvasPosition()
                                                        .y()));
                                    }
                                }
                                resolver.invoke(ALIAS_PC_GROUP_SET_SET_DIRTY, groupSet);
                            })
                            .mutate(() -> {})
                            .verifyApplied(() -> verifyPointMoved(resolver, groupSet, pointGuid, position))
                            .refresh(PhysicsAuthoringRuntime.PHYSICS_REFRESH_REQUIREMENTS)
                            .afterCommit(() -> authoringRuntime.notifyCommitted(subjectId, MOVE_POINT_ACTION_NAME))
                            .build());
            modelGuard.requireCurrent(identity, model);
            return null;
        });
    }

    static void removePoint(
            final VerifiedMemberResolver resolver,
            final EditorParameterCombinedAccess.ModelGuard modelGuard,
            final PhysicsAuthoringRuntime authoringRuntime,
            final String identity,
            final Object modelSource,
            final Object model,
            final String pointGuid) {
        Objects.requireNonNull(pointGuid, "pointGuid");
        if (pointGuid.isBlank()) {
            throw new IllegalArgumentException("pointGuid must not be blank.");
        }
        if (authoringRuntime == null) {
            throw new UnsupportedOperationException(
                    "Parameter Controller point authoring requires a verified authoring transaction runtime.");
        }
        EditorHostThread.dispatch(REMOVE_POINT_WRITE_LABEL, () -> {
            modelGuard.requireCurrent(identity, model);
            final SceneAndTrack st = requireModelSceneAndTrack(resolver, modelSource);
            final Object groupSet = requireGroupSet(resolver, st.track());
            final Object existing = findPointByGuid(resolver, groupSet, pointGuid);
            if (existing == null) {
                throw new NoSuchElementException("Parameter controller point not found: " + pointGuid);
            }
            final String referencingMarker = findReferencingMarkerGuid(resolver, groupSet, pointGuid);
            if (referencingMarker != null) {
                throw new IllegalStateException("Cannot remove Parameter Controller point '"
                        + pointGuid
                        + "' because it is still referenced by controller '"
                        + referencingMarker
                        + "'.");
            }
            final String subjectId = identity + ":parameter-controller-point:" + pointGuid;
            authoringRuntime
                    .authoringWriter()
                    .apply(EditorAuthoringWrite.of(REMOVE_POINT_OPERATION_ID, REMOVE_POINT_ACTION_NAME)
                            .subject(subjectId)
                            .refusalLabel(REMOVE_POINT_REFUSAL_LABEL)
                            .admit((edit, transactionLabel) -> {
                                admitUndoIfPresent(
                                        resolver,
                                        edit,
                                        resolver.invoke(ALIAS_PC_GROUP_SET_REMOVE_POINT, groupSet, existing),
                                        transactionLabel);
                                resolver.invoke(ALIAS_PC_GROUP_SET_SET_DIRTY, groupSet);
                            })
                            .mutate(() -> {})
                            .verifyApplied(() -> findPointByGuid(resolver, groupSet, pointGuid) == null)
                            .refresh(PhysicsAuthoringRuntime.PHYSICS_REFRESH_REQUIREMENTS)
                            .afterCommit(() -> authoringRuntime.notifyCommitted(subjectId, REMOVE_POINT_ACTION_NAME))
                            .build());
            modelGuard.requireCurrent(identity, model);
            return null;
        });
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
            final SceneAndTrack st = requireModelSceneAndTrack(resolver, modelSource);
            final Object track = st.track();
            final Object groupSet = requireGroupSet(resolver, track);
            final Object existing =
                    spec.controllerGuid() == null ? null : findMarkerByGuid(resolver, groupSet, spec.controllerGuid());
            if (spec.controllerGuid() != null && existing == null) {
                throw new NoSuchElementException("Parameter controller marker not found: " + spec.controllerGuid());
            }
            final Object targetMarker = spec.targetTracking() == null
                    ? null
                    : resolveTrackingTarget(resolver, st.scene(), groupSet, spec.targetTracking());
            if (spec.targetTracking() != null && targetMarker == null) {
                throw new NoSuchElementException("Target parameter controller marker not found: "
                        + spec.targetTracking().targetControllerGuid());
            }
            final Object existingAssessor =
                    existing == null ? null : resolver.invoke(ALIAS_PC_MARKER_ASSESSOR, existing);
            final ParameterControllerTrackingMode effectiveTrackingMode =
                    resolveEffectiveTrackingMode(resolver, spec.kind(), existingAssessor, spec.targetTracking());
            final ParameterControllerContactClamp effectiveContactClamp;
            if (spec.targetTracking() == null
                    || effectiveTrackingMode == null
                    || !effectiveTrackingMode.contactClampSupported()) {
                effectiveContactClamp = null;
            } else if (spec.targetTracking().contactClamp() != null) {
                effectiveContactClamp = spec.targetTracking().contactClamp();
            } else {
                effectiveContactClamp = existingAssessor == null ? null : readContactClamp(resolver, existingAssessor);
            }
            if (spec.targetTracking() != null) {
                validateTrackingPairing(
                        resolver,
                        spec.kind(),
                        targetMarker,
                        effectiveTrackingMode,
                        spec.targetTracking().contactClamp());
            }
            final List<Object> preResolvedPoints = new ArrayList<>();
            for (final String pointGuid : spec.pointGuids()) {
                final Object pt = findPointByGuid(resolver, groupSet, pointGuid);
                if (pt == null) {
                    throw new NoSuchElementException("Parameter controller point not found: " + pointGuid);
                }
                preResolvedPoints.add(pt);
            }
            for (final ParameterControllers.PointSpec inlinePoint : spec.points()) {
                if (inlinePoint.pointGuid() != null) {
                    final Object pt = findPointByGuid(resolver, groupSet, inlinePoint.pointGuid());
                    if (pt == null) {
                        throw new NoSuchElementException(
                                "Parameter controller point not found: " + inlinePoint.pointGuid());
                    }
                    requireMatchingPointKind(resolver, pt, inlinePoint.kind());
                }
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
                                final List<Object> boundPoints = new ArrayList<>(preResolvedPoints);
                                if (!spec.points().isEmpty()) {
                                    for (final ParameterControllers.PointSpec inlinePoint : spec.points()) {
                                        if (inlinePoint.pointGuid() != null) {
                                            final Object existingPt =
                                                    findPointByGuid(resolver, groupSet, inlinePoint.pointGuid());
                                            authoringRuntime.admitSimpleUndo(
                                                    edit, transactionLabel, existingPt, () -> {});
                                            applyPointSpecToHostPoint(resolver, existingPt, inlinePoint);
                                            boundPoints.add(existingPt);
                                        } else {
                                            final Object createdPt = createHostPoint(resolver, inlinePoint);
                                            admitUndoIfPresent(
                                                    resolver,
                                                    edit,
                                                    resolver.invoke(ALIAS_PC_GROUP_SET_ADD_POINT, groupSet, createdPt),
                                                    transactionLabel);
                                            boundPoints.add(createdPt);
                                        }
                                    }
                                }
                                final Object marker;
                                if (existing != null) {
                                    marker = existing;
                                    authoringRuntime.admitSimpleUndo(edit, transactionLabel, marker, () -> {});
                                    if (!boundPoints.isEmpty()) {
                                        applyMarkerPointBindings(resolver, marker, spec.kind(), boundPoints);
                                    }
                                } else {
                                    if (!boundPoints.isEmpty()) {
                                        final Object trackGuid = resolver.invoke(ALIAS_TRACK_SOURCE_GUID, track);
                                        marker = spec.kind() == ParameterControllerKind.DIRECTION
                                                ? resolver.construct(
                                                        ALIAS_PC_LINE_CREATE_WITH_POINTS,
                                                        trackGuid,
                                                        boundPoints.get(0),
                                                        boundPoints.get(1),
                                                        spec.name())
                                                : resolver.construct(
                                                        ALIAS_PC_SINGLE_CREATE_WITH_POINT,
                                                        trackGuid,
                                                        boundPoints.get(0),
                                                        spec.name());
                                    } else {
                                        marker = spec.kind() == ParameterControllerKind.DIRECTION
                                                ? resolver.construct(ALIAS_PC_LINE_CREATE)
                                                : resolver.construct(ALIAS_PC_SINGLE_CREATE);
                                    }
                                    addMarkerAndAttrs(resolver, edit, track, groupSet, marker, transactionLabel);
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

                                if (spec.targetTracking() != null || existing == null) {
                                    final Object assessor = buildTargetAssessor(
                                            resolver, marker, targetMarker, spec.kind(), effectiveTrackingMode);
                                    admitUndoIfPresent(
                                            resolver,
                                            edit,
                                            resolver.invoke(ALIAS_PC_MARKER_SET_ASSESSOR, marker, assessor),
                                            transactionLabel);
                                    applyContactClamp(
                                            resolver, edit, assessor, effectiveContactClamp, transactionLabel);
                                }

                                if (spec.targetTracking() != null && resultGuid[0] != null) {
                                    applyWeightAttribute(
                                            resolver,
                                            edit,
                                            track,
                                            resultGuid[0],
                                            spec.targetTracking().weight(),
                                            transactionLabel);
                                }
                                if (spec.markColor() != null) {
                                    applyMarkColor(
                                            resolver,
                                            edit,
                                            marker,
                                            spec.markColor().intValue(),
                                            transactionLabel);
                                }
                                if (spec.selectionLock() != null) {
                                    applySelectionLock(
                                            resolver,
                                            edit,
                                            marker,
                                            spec.selectionLock().booleanValue(),
                                            transactionLabel);
                                }
                                if (!boundPoints.isEmpty()) {
                                    resolver.invoke(ALIAS_PC_GROUP_SET_SET_DIRTY, groupSet);
                                }
                                refreshCalcOrderAndAdmitUndo(resolver, edit, st.scene(), transactionLabel);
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
            final SceneAndTrack st = requireModelSceneAndTrack(resolver, modelSource);
            final Object track = st.track();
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
                                removeMarkerAndAttrs(resolver, edit, track, groupSet, existing, transactionLabel);
                                refreshCalcOrderAndAdmitUndo(resolver, edit, st.scene(), transactionLabel);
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
            final List<String> beforeMarkerSignatures = markerSignatures(resolver, groupSet);
            final boolean[] undoReturned = new boolean[1];
            final String subjectId = identity + ":parameter-controller:import";
            authoringRuntime
                    .authoringWriter()
                    .apply(EditorAuthoringWrite.of(IMPORT_OPERATION_ID, IMPORT_ACTION_NAME)
                            .subject(subjectId)
                            .refusalLabel(IMPORT_REFUSAL_LABEL)
                            .admit((edit, transactionLabel) -> {
                                final Object importUndo = invokeHeadlessImport(resolver, companion, groupSet, json);
                                undoReturned[0] = importUndo != null;
                                admitUndoIfPresent(resolver, edit, importUndo, transactionLabel);
                            })
                            .mutate(() -> {})
                            .verifyApplied(() -> verifyImportApplied(
                                    resolver, groupSet, beforeMarkerSignatures, json, undoReturned[0]))
                            .refresh(PhysicsAuthoringRuntime.PHYSICS_REFRESH_REQUIREMENTS)
                            .afterCommit(() -> authoringRuntime.notifyCommitted(subjectId, IMPORT_ACTION_NAME))
                            .build());
            modelGuard.requireCurrent(identity, model);
            return null;
        });
    }

    private static List<String> markerSignatures(final VerifiedMemberResolver resolver, final Object groupSet) {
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

    private static boolean verifyImportApplied(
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

    static String convertToLineController(
            final VerifiedMemberResolver resolver,
            final EditorParameterCombinedAccess.ModelGuard modelGuard,
            final PhysicsAuthoringRuntime authoringRuntime,
            final String identity,
            final Object modelSource,
            final Object model,
            final String startControllerGuid,
            final String endControllerGuid) {
        Objects.requireNonNull(startControllerGuid, "startControllerGuid");
        Objects.requireNonNull(endControllerGuid, "endControllerGuid");
        if (startControllerGuid.isBlank() || endControllerGuid.isBlank()) {
            throw new IllegalArgumentException("startControllerGuid and endControllerGuid must be non-blank.");
        }
        if (startControllerGuid.equals(endControllerGuid)) {
            throw new IllegalArgumentException(
                    "startControllerGuid and endControllerGuid must reference two distinct controllers.");
        }
        if (authoringRuntime == null) {
            throw new UnsupportedOperationException(
                    "Parameter Controller authoring requires a verified authoring transaction runtime.");
        }
        return EditorHostThread.dispatch(CONVERT_LINE_WRITE_LABEL, () -> {
            modelGuard.requireCurrent(identity, model);
            final SceneAndTrack st = requireModelSceneAndTrack(resolver, modelSource);
            final Object groupSet = requireGroupSet(resolver, st.track());
            final Object startMarker = findMarkerByGuid(resolver, groupSet, startControllerGuid);
            if (startMarker == null) {
                throw new NoSuchElementException("Start parameter controller marker not found: " + startControllerGuid);
            }
            final Object endMarker = findMarkerByGuid(resolver, groupSet, endControllerGuid);
            if (endMarker == null) {
                throw new NoSuchElementException("End parameter controller marker not found: " + endControllerGuid);
            }
            if (!resolver.isInstance(ALIAS_PC_SINGLE_CLASS, startMarker)
                    || !resolver.isInstance(ALIAS_PC_SINGLE_CLASS, endMarker)) {
                throw new IllegalArgumentException(
                        "Converting to a line controller requires two SINGLE_POINT controllers.");
            }
            final Object trackGuid = resolver.invoke(ALIAS_PC_MARKER_TRACK_GUID, startMarker);
            final Object startPointGuid = resolver.invoke(ALIAS_PC_SINGLE_POINT_GUID, startMarker);
            final Object endPointGuid = resolver.invoke(ALIAS_PC_SINGLE_POINT_GUID, endMarker);
            final Object startPoint =
                    startPointGuid == null ? null : resolver.invoke(ALIAS_PC_GROUP_SET_POINT, groupSet, startPointGuid);
            final Object endPoint =
                    endPointGuid == null ? null : resolver.invoke(ALIAS_PC_GROUP_SET_POINT, groupSet, endPointGuid);
            if (startPoint == null || endPoint == null) {
                throw new IllegalStateException(
                        "Unable to resolve native start/end controller points for line conversion.");
            }
            final String name = stringOrEmpty(resolver.invoke(ALIAS_PC_MARKER_NAME, startMarker));
            final boolean standAlone = Boolean.TRUE.equals(resolver.invoke(ALIAS_PC_MARKER_STAND_ALONE, startMarker));
            final Set<ParameterId> mergedParams = new LinkedHashSet<>(readControlParamIds(resolver, startMarker));
            mergedParams.addAll(readControlParamIds(resolver, endMarker));
            final List<ParameterId> desiredParams = List.copyOf(mergedParams);

            final String[] createdGuid = new String[1];
            final String subjectId =
                    identity + ":parameter-controller:convert-to-line:" + startControllerGuid + ":" + endControllerGuid;
            authoringRuntime
                    .authoringWriter()
                    .apply(EditorAuthoringWrite.of(CONVERT_LINE_OPERATION_ID, CONVERT_LINE_ACTION_NAME)
                            .subject(subjectId)
                            .refusalLabel(CONVERT_LINE_REFUSAL_LABEL)
                            .admit((edit, transactionLabel) -> {
                                final Object lineMarker = resolver.construct(
                                        ALIAS_PC_LINE_CREATE_WITH_POINTS, trackGuid, startPoint, endPoint, name);
                                removeMarkerAndAttrs(
                                        resolver, edit, st.track(), groupSet, startMarker, transactionLabel);
                                removeMarkerAndAttrs(resolver, edit, st.track(), groupSet, endMarker, transactionLabel);
                                addMarkerAndAttrs(resolver, edit, st.track(), groupSet, lineMarker, transactionLabel);
                                admitUndoIfPresent(
                                        resolver,
                                        edit,
                                        resolver.invoke(
                                                ALIAS_PC_MARKER_SET_STAND_ALONE,
                                                lineMarker,
                                                Boolean.valueOf(standAlone)),
                                        transactionLabel);
                                reconcileControlParameters(resolver, edit, lineMarker, desiredParams, transactionLabel);
                                refreshCalcOrderAndAdmitUndo(resolver, edit, st.scene(), transactionLabel);
                                createdGuid[0] = guidValue(resolver, resolver.invoke(ALIAS_PC_MARKER_GUID, lineMarker));
                            })
                            .mutate(() -> {})
                            .verifyApplied(() -> createdGuid[0] != null
                                    && findMarkerByGuid(resolver, groupSet, createdGuid[0]) != null
                                    && findMarkerByGuid(resolver, groupSet, startControllerGuid) == null
                                    && findMarkerByGuid(resolver, groupSet, endControllerGuid) == null)
                            .refresh(PhysicsAuthoringRuntime.PHYSICS_REFRESH_REQUIREMENTS)
                            .afterCommit(() -> authoringRuntime.notifyCommitted(subjectId, CONVERT_LINE_ACTION_NAME))
                            .build());
            modelGuard.requireCurrent(identity, model);
            return createdGuid[0];
        });
    }

    static List<String> splitLineController(
            final VerifiedMemberResolver resolver,
            final EditorParameterCombinedAccess.ModelGuard modelGuard,
            final PhysicsAuthoringRuntime authoringRuntime,
            final String identity,
            final Object modelSource,
            final Object model,
            final String lineControllerGuid) {
        Objects.requireNonNull(lineControllerGuid, "lineControllerGuid");
        if (lineControllerGuid.isBlank()) {
            throw new IllegalArgumentException("lineControllerGuid must not be blank.");
        }
        if (authoringRuntime == null) {
            throw new UnsupportedOperationException(
                    "Parameter Controller authoring requires a verified authoring transaction runtime.");
        }
        return EditorHostThread.dispatch(SPLIT_LINE_WRITE_LABEL, () -> {
            modelGuard.requireCurrent(identity, model);
            final SceneAndTrack st = requireModelSceneAndTrack(resolver, modelSource);
            final Object groupSet = requireGroupSet(resolver, st.track());
            final Object lineMarker = findMarkerByGuid(resolver, groupSet, lineControllerGuid);
            if (lineMarker == null) {
                throw new NoSuchElementException("Line parameter controller marker not found: " + lineControllerGuid);
            }
            if (!resolver.isInstance(ALIAS_PC_LINE_CLASS, lineMarker)) {
                throw new IllegalArgumentException(
                        "Splitting requires a DIRECTION (line) parameter controller: " + lineControllerGuid);
            }
            final Object trackGuid = resolver.invoke(ALIAS_PC_MARKER_TRACK_GUID, lineMarker);
            final Object startPointGuid = resolver.invoke(ALIAS_PC_LINE_START_POINT_GUID, lineMarker);
            final Object endPointGuid = resolver.invoke(ALIAS_PC_LINE_END_POINT_GUID, lineMarker);
            final Object startPoint =
                    startPointGuid == null ? null : resolver.invoke(ALIAS_PC_GROUP_SET_POINT, groupSet, startPointGuid);
            final Object endPoint =
                    endPointGuid == null ? null : resolver.invoke(ALIAS_PC_GROUP_SET_POINT, groupSet, endPointGuid);
            if (startPoint == null || endPoint == null) {
                throw new IllegalStateException("Unable to resolve native start/end points for line controller split.");
            }
            final String baseName = stringOrEmpty(resolver.invoke(ALIAS_PC_MARKER_NAME, lineMarker));
            final boolean standAlone = Boolean.TRUE.equals(resolver.invoke(ALIAS_PC_MARKER_STAND_ALONE, lineMarker));
            final List<ParameterId> controlParams = readControlParamIds(resolver, lineMarker);

            final String[] createdGuids = new String[2];
            final String subjectId = identity + ":parameter-controller:split-line:" + lineControllerGuid;
            authoringRuntime
                    .authoringWriter()
                    .apply(EditorAuthoringWrite.of(SPLIT_LINE_OPERATION_ID, SPLIT_LINE_ACTION_NAME)
                            .subject(subjectId)
                            .refusalLabel(SPLIT_LINE_REFUSAL_LABEL)
                            .admit((edit, transactionLabel) -> {
                                final Object startSingle = resolver.construct(
                                        ALIAS_PC_SINGLE_CREATE_WITH_POINT, trackGuid, startPoint, baseName);
                                final Object endSingle = resolver.construct(
                                        ALIAS_PC_SINGLE_CREATE_WITH_POINT, trackGuid, endPoint, baseName);
                                removeMarkerAndAttrs(
                                        resolver, edit, st.track(), groupSet, lineMarker, transactionLabel);
                                addMarkerAndAttrs(resolver, edit, st.track(), groupSet, startSingle, transactionLabel);
                                addMarkerAndAttrs(resolver, edit, st.track(), groupSet, endSingle, transactionLabel);
                                admitUndoIfPresent(
                                        resolver,
                                        edit,
                                        resolver.invoke(
                                                ALIAS_PC_MARKER_SET_STAND_ALONE,
                                                startSingle,
                                                Boolean.valueOf(standAlone)),
                                        transactionLabel);
                                reconcileControlParameters(
                                        resolver, edit, startSingle, controlParams, transactionLabel);
                                refreshCalcOrderAndAdmitUndo(resolver, edit, st.scene(), transactionLabel);
                                createdGuids[0] =
                                        guidValue(resolver, resolver.invoke(ALIAS_PC_MARKER_GUID, startSingle));
                                createdGuids[1] = guidValue(resolver, resolver.invoke(ALIAS_PC_MARKER_GUID, endSingle));
                            })
                            .mutate(() -> {})
                            .verifyApplied(() -> createdGuids[0] != null
                                    && createdGuids[1] != null
                                    && findMarkerByGuid(resolver, groupSet, createdGuids[0]) != null
                                    && findMarkerByGuid(resolver, groupSet, createdGuids[1]) != null
                                    && findMarkerByGuid(resolver, groupSet, lineControllerGuid) == null)
                            .refresh(PhysicsAuthoringRuntime.PHYSICS_REFRESH_REQUIREMENTS)
                            .afterCommit(() -> authoringRuntime.notifyCommitted(subjectId, SPLIT_LINE_ACTION_NAME))
                            .build());
            modelGuard.requireCurrent(identity, model);
            return List.of(createdGuids[0], createdGuids[1]);
        });
    }

    static String reverseLineControllerDirection(
            final VerifiedMemberResolver resolver,
            final EditorParameterCombinedAccess.ModelGuard modelGuard,
            final PhysicsAuthoringRuntime authoringRuntime,
            final String identity,
            final Object modelSource,
            final Object model,
            final String lineControllerGuid) {
        Objects.requireNonNull(lineControllerGuid, "lineControllerGuid");
        if (lineControllerGuid.isBlank()) {
            throw new IllegalArgumentException("lineControllerGuid must not be blank.");
        }
        if (authoringRuntime == null) {
            throw new UnsupportedOperationException(
                    "Parameter Controller authoring requires a verified authoring transaction runtime.");
        }
        return EditorHostThread.dispatch(REVERSE_LINE_WRITE_LABEL, () -> {
            modelGuard.requireCurrent(identity, model);
            final SceneAndTrack st = requireModelSceneAndTrack(resolver, modelSource);
            final Object groupSet = requireGroupSet(resolver, st.track());
            final Object lineMarker = findMarkerByGuid(resolver, groupSet, lineControllerGuid);
            if (lineMarker == null) {
                throw new NoSuchElementException("Line parameter controller marker not found: " + lineControllerGuid);
            }
            if (!resolver.isInstance(ALIAS_PC_LINE_CLASS, lineMarker)) {
                throw new IllegalArgumentException(
                        "Reversing direction requires a DIRECTION (line) parameter controller: " + lineControllerGuid);
            }
            final Object trackGuid = resolver.invoke(ALIAS_PC_MARKER_TRACK_GUID, lineMarker);
            final Object startPointGuid = resolver.invoke(ALIAS_PC_LINE_START_POINT_GUID, lineMarker);
            final Object endPointGuid = resolver.invoke(ALIAS_PC_LINE_END_POINT_GUID, lineMarker);
            final Object startPoint =
                    startPointGuid == null ? null : resolver.invoke(ALIAS_PC_GROUP_SET_POINT, groupSet, startPointGuid);
            final Object endPoint =
                    endPointGuid == null ? null : resolver.invoke(ALIAS_PC_GROUP_SET_POINT, groupSet, endPointGuid);
            if (startPoint == null || endPoint == null) {
                throw new IllegalStateException(
                        "Unable to resolve native start/end points for line direction reversal.");
            }
            final String name = stringOrEmpty(resolver.invoke(ALIAS_PC_MARKER_NAME, lineMarker));
            final boolean standAlone = Boolean.TRUE.equals(resolver.invoke(ALIAS_PC_MARKER_STAND_ALONE, lineMarker));
            final List<ParameterId> controlParams = readControlParamIds(resolver, lineMarker);
            final Object existingAssessor = resolver.invoke(ALIAS_PC_MARKER_ASSESSOR, lineMarker);
            final String targetGuid = existingAssessor == null
                    ? null
                    : guidValue(resolver, resolver.invoke(ALIAS_PC_ASSESSOR_TARGET_GUID, existingAssessor));
            final String targetTrackGuid =
                    targetGuid == null ? null : findTargetTrackGuid(resolver, st.scene(), groupSet, targetGuid);
            final Object targetMarker = targetGuid == null
                    ? null
                    : resolveTrackingTarget(
                            resolver,
                            st.scene(),
                            groupSet,
                            new ParameterControllerTargetTracking(targetGuid, 100.0F, null, targetTrackGuid, null));
            final ParameterControllerTrackingMode mode = existingAssessor == null
                    ? null
                    : readTrackingMode(resolver, existingAssessor, ParameterControllerKind.DIRECTION);
            final ParameterControllerContactClamp clamp =
                    existingAssessor == null || mode == null || !mode.contactClampSupported()
                            ? null
                            : readContactClamp(resolver, existingAssessor);
            final Integer inheritedMarkColor =
                    readMarkColor(resolver, lineMarker).orElse(null);
            final Boolean inheritedSelectionLock =
                    readSelectionLock(resolver, lineMarker).orElse(null);
            final float inheritedWeight =
                    resolveMarkerWeight(readGroupWeights(resolver, st.track()), lineControllerGuid);

            final String[] reversedGuid = new String[1];
            final String subjectId = identity + ":parameter-controller:reverse-line:" + lineControllerGuid;
            authoringRuntime
                    .authoringWriter()
                    .apply(EditorAuthoringWrite.of(REVERSE_LINE_OPERATION_ID, REVERSE_LINE_ACTION_NAME)
                            .subject(subjectId)
                            .refusalLabel(REVERSE_LINE_REFUSAL_LABEL)
                            .admit((edit, transactionLabel) -> {
                                final Object reversed = resolver.construct(
                                        ALIAS_PC_LINE_CREATE_WITH_POINTS, trackGuid, endPoint, startPoint, name);
                                removeMarkerAndAttrs(
                                        resolver, edit, st.track(), groupSet, lineMarker, transactionLabel);
                                addMarkerAndAttrs(resolver, edit, st.track(), groupSet, reversed, transactionLabel);
                                admitUndoIfPresent(
                                        resolver,
                                        edit,
                                        resolver.invoke(
                                                ALIAS_PC_MARKER_SET_STAND_ALONE, reversed, Boolean.valueOf(standAlone)),
                                        transactionLabel);
                                reconcileControlParameters(resolver, edit, reversed, controlParams, transactionLabel);
                                if (targetMarker != null) {
                                    final Object assessor = buildTargetAssessor(
                                            resolver, reversed, targetMarker, ParameterControllerKind.DIRECTION, mode);
                                    admitUndoIfPresent(
                                            resolver,
                                            edit,
                                            resolver.invoke(ALIAS_PC_MARKER_SET_ASSESSOR, reversed, assessor),
                                            transactionLabel);
                                    applyContactClamp(resolver, edit, assessor, clamp, transactionLabel);
                                }
                                if (targetMarker != null) {
                                    final String reversedGuidValue =
                                            guidValue(resolver, resolver.invoke(ALIAS_PC_MARKER_GUID, reversed));
                                    if (reversedGuidValue != null) {
                                        applyWeightAttribute(
                                                resolver,
                                                edit,
                                                st.track(),
                                                reversedGuidValue,
                                                inheritedWeight,
                                                transactionLabel);
                                    }
                                }
                                if (inheritedMarkColor != null) {
                                    applyMarkColor(
                                            resolver, edit, reversed, inheritedMarkColor.intValue(), transactionLabel);
                                }
                                if (inheritedSelectionLock != null) {
                                    applySelectionLock(
                                            resolver,
                                            edit,
                                            reversed,
                                            inheritedSelectionLock.booleanValue(),
                                            transactionLabel);
                                }
                                refreshCalcOrderAndAdmitUndo(resolver, edit, st.scene(), transactionLabel);
                                reversedGuid[0] = guidValue(resolver, resolver.invoke(ALIAS_PC_MARKER_GUID, reversed));
                            })
                            .mutate(() -> {})
                            .verifyApplied(() -> reversedGuid[0] != null
                                    && findMarkerByGuid(resolver, groupSet, reversedGuid[0]) != null
                                    && findMarkerByGuid(resolver, groupSet, lineControllerGuid) == null)
                            .refresh(PhysicsAuthoringRuntime.PHYSICS_REFRESH_REQUIREMENTS)
                            .afterCommit(() -> authoringRuntime.notifyCommitted(subjectId, REVERSE_LINE_ACTION_NAME))
                            .build());
            modelGuard.requireCurrent(identity, model);
            return reversedGuid[0];
        });
    }

    static List<ParameterControllers.CalculationOrderEntry> calculationOrder(
            final VerifiedMemberResolver resolver, final Object modelSource) {
        if (!resolver.authorizesFeature(
                dev.turboism.mapping.verification.selector.EditorParameterControllerReadSelectorContract
                        .ADAPTER_SLICE_ID,
                dev.turboism.mapping.verification.selector.EditorParameterControllerReadSelectorContract.CAPABILITY_ID,
                dev.turboism.mapping.verification.selector.EditorParameterControllerReadSelectorContract
                        .REQUIRED_ALIASES)) {
            throw new UnsupportedOperationException(
                    "Parameter Controllers calculation order read requires Cubism Editor 5.2+ verified selectors.");
        }
        final SceneAndTrack st = findModelSceneAndTrack(resolver, modelSource);
        if (st == null) {
            return List.of();
        }
        final Object calcOrderSet = resolver.invoke(ALIAS_SCENE_CALC_ORDER_SET, st.scene());
        if (calcOrderSet == null) {
            return List.of();
        }
        resolver.invoke(ALIAS_CALC_ORDER_REFRESH, calcOrderSet, st.scene());
        return readCalculationOrderEntries(resolver, st.scene(), calcOrderSet);
    }

    static void setCalculationOrder(
            final VerifiedMemberResolver resolver,
            final EditorParameterCombinedAccess.ModelGuard modelGuard,
            final PhysicsAuthoringRuntime authoringRuntime,
            final String identity,
            final Object modelSource,
            final Object model,
            final List<ParameterControllers.CalculationOrderUpdate> order) {
        Objects.requireNonNull(order, "order");
        final Set<String> seen = new HashSet<>();
        for (final ParameterControllers.CalculationOrderUpdate update : order) {
            Objects.requireNonNull(update, "order entry");
            if (!seen.add(update.headControllerGuid())) {
                throw new IllegalArgumentException(
                        "Duplicate headControllerGuid in calculation order update: " + update.headControllerGuid());
            }
        }
        if (authoringRuntime == null) {
            throw new UnsupportedOperationException(
                    "Parameter Controller authoring requires a verified authoring transaction runtime.");
        }
        EditorHostThread.dispatch(CALC_ORDER_WRITE_LABEL, () -> {
            modelGuard.requireCurrent(identity, model);
            final SceneAndTrack st = requireModelSceneAndTrack(resolver, modelSource);
            final Object calcOrderSet = resolver.invoke(ALIAS_SCENE_CALC_ORDER_SET, st.scene());
            if (calcOrderSet == null) {
                throw new IllegalStateException("Editor ParamCtrlCalculationOrderSet is unavailable on the scene.");
            }
            resolver.invoke(ALIAS_CALC_ORDER_REFRESH, calcOrderSet, st.scene());
            final Object rawList = resolver.invoke(ALIAS_CALC_ORDER_LIST, calcOrderSet);
            if (!(rawList instanceof List<?> existingInfos)) {
                throw new IllegalStateException("Editor calculation order list is unavailable.");
            }
            final Map<String, Object> byHeadGuid = new LinkedHashMap<>();
            for (final Object info : existingInfos) {
                if (info == null) continue;
                final Object group = resolver.invoke(ALIAS_CALC_GROUP_INFO_GROUP_FROM_SCENE, info, st.scene());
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

            final String subjectId = identity + ":parameter-controller:calculation-order";
            authoringRuntime
                    .authoringWriter()
                    .apply(EditorAuthoringWrite.of(CALC_ORDER_OPERATION_ID, CALC_ORDER_ACTION_NAME)
                            .subject(subjectId)
                            .refusalLabel(CALC_ORDER_REFUSAL_LABEL)
                            .admit((edit, transactionLabel) -> {
                                final Object undo = resolver.invoke(ALIAS_CALC_ORDER_UNDO, calcOrderSet);
                                admitUndoIfPresent(resolver, edit, undo, transactionLabel);
                                for (final ParameterControllers.CalculationOrderUpdate update : order) {
                                    final Object info = byHeadGuid.get(update.headControllerGuid());
                                    resolver.invoke(
                                            ALIAS_CALC_GROUP_INFO_SET_ENABLED, info, Boolean.valueOf(update.enabled()));
                                }
                                final Object nativeList = resolver.construct(ALIAS_C_ARRAY_LIST_CREATE, reordered);
                                resolver.invoke(ALIAS_CALC_ORDER_SET_LIST, calcOrderSet, nativeList);
                            })
                            .mutate(() -> {})
                            .verifyApplied(() -> {
                                final List<ParameterControllers.CalculationOrderEntry> actual =
                                        readCalculationOrderEntries(resolver, st.scene(), calcOrderSet);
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
                            })
                            .refresh(PhysicsAuthoringRuntime.PHYSICS_REFRESH_REQUIREMENTS)
                            .afterCommit(() -> authoringRuntime.notifyCommitted(subjectId, CALC_ORDER_ACTION_NAME))
                            .build());
            modelGuard.requireCurrent(identity, model);
            return null;
        });
    }

    static ParameterControllers.PreviewBakeResult previewBake(
            final VerifiedMemberResolver resolver,
            final EditorParameterCombinedAccess.ModelGuard modelGuard,
            final EditorAuthoringTransactionCoordinator authoringCoordinator,
            final PhysicsAuthoringRuntime authoringRuntime,
            final String identity,
            final Object modelSource,
            final Object model) {
        if (!resolver.authorizesFeature(
                dev.turboism.mapping.verification.selector.EditorParameterControllerWriteSelectorContract
                        .ADAPTER_SLICE_ID,
                dev.turboism.mapping.verification.selector.EditorParameterControllerWriteSelectorContract.CAPABILITY_ID,
                dev.turboism.mapping.verification.selector.EditorParameterControllerWriteSelectorContract
                        .REQUIRED_ALIASES)) {
            throw new UnsupportedOperationException(
                    "Parameter Controllers preview bake requires Cubism Editor 5.2+ verified selectors.");
        }
        return EditorHostThread.dispatch(PREVIEW_BAKE_WRITE_LABEL, () -> {
            modelGuard.requireCurrent(identity, model);
            if (authoringCoordinator != null) {
                authoringCoordinator.requireNoAmbientTransaction(PREVIEW_BAKE_WRITE_LABEL);
            }
            final SceneAndTrack st = requireModelSceneAndTrack(resolver, modelSource);
            final Object bakeUtils = resolver.readStaticField(ALIAS_PC_BAKE_UTILS_INSTANCE);
            if (bakeUtils == null) {
                throw new IllegalStateException("Editor ParamCtrlBakeUtils instance is unavailable.");
            }
            final AnimationBakingBridge.SessionToken sessionToken =
                    AnimationBakingBridge.enterBakeSession(st.scene(), AnimationBakingBridge.BakeKind.SCENE_BAKE);
            final ParameterControllers.PreviewBakeResult result;
            try {
                final Object rawCalcGroups = resolver.invoke(ALIAS_PC_BAKE_UTILS_GROUPS, bakeUtils, st.scene());
                final List<Object> groups = new ArrayList<>();
                final List<String> headGuids = new ArrayList<>();
                if (rawCalcGroups instanceof List<?> calcGroups) {
                    for (final Object info : calcGroups) {
                        if (info == null) continue;
                        final Object group = resolver.invoke(ALIAS_CALC_GROUP_INFO_GROUP_FROM_SCENE, info, st.scene());
                        if (group == null) continue;
                        groups.add(group);
                        final String headGuid = guidValue(resolver, resolver.invoke(ALIAS_PC_GROUP_HEAD_GUID, group));
                        if (headGuid != null) {
                            headGuids.add(headGuid);
                        }
                    }
                }
                final Object rawResult =
                        resolver.invoke(ALIAS_PC_BAKE_UTILS_PREVIEW_BAKE, bakeUtils, st.scene(), groups, Boolean.TRUE);
                final boolean succeeded = Boolean.TRUE.equals(rawResult);
                modelGuard.requireCurrent(identity, model);
                result = new ParameterControllers.PreviewBakeResult(groups.size(), headGuids, succeeded);
            } finally {
                AnimationBakingBridge.exitBakeSession(sessionToken);
            }
            if (result.succeeded() && authoringRuntime != null) {
                authoringRuntime.notifyCommitted(
                        identity + ":parameter-controller:preview-bake", PREVIEW_BAKE_ACTION_NAME);
            }
            return result;
        });
    }

    private static void removeMarkerAndAttrs(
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

    private static void addMarkerAndAttrs(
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

    private static void refreshCalcOrderAndAdmitUndo(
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

    private static List<ParameterControllers.CalculationOrderEntry> readCalculationOrderEntries(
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

    private static Object resolveTrackingTarget(
            final VerifiedMemberResolver resolver,
            final Object scene,
            final Object ownGroupSet,
            final ParameterControllerTargetTracking tracking) {
        if (tracking.targetTrackGuid() == null) {
            return findMarkerByGuid(resolver, ownGroupSet, tracking.targetControllerGuid());
        }
        return findCrossTrackMarker(
                resolver, scene, ownGroupSet, tracking.targetTrackGuid(), tracking.targetControllerGuid());
    }

    private static ParameterControllerTrackingMode resolveEffectiveTrackingMode(
            final VerifiedMemberResolver resolver,
            final ParameterControllerKind ownerKind,
            final Object existingAssessor,
            final ParameterControllerTargetTracking tracking) {
        if (tracking == null) {
            return null;
        }
        if (tracking.mode() != null) {
            return tracking.mode();
        }
        if (existingAssessor != null) {
            return readTrackingMode(resolver, existingAssessor, ownerKind);
        }
        return ownerKind == ParameterControllerKind.DIRECTION
                ? ParameterControllerTrackingMode.DIRECTION
                : ParameterControllerTrackingMode.SINGLE_POINT_POSITION;
    }

    private static void validateTrackingPairing(
            final VerifiedMemberResolver resolver,
            final ParameterControllerKind ownerKind,
            final Object targetMarker,
            final ParameterControllerTrackingMode requestedMode,
            final ParameterControllerContactClamp requestedClamp) {
        final ParameterControllerTrackingMode mode = requestedMode != null
                ? requestedMode
                : (ownerKind == ParameterControllerKind.DIRECTION
                        ? ParameterControllerTrackingMode.DIRECTION
                        : ParameterControllerTrackingMode.SINGLE_POINT_POSITION);
        if (requestedClamp != null && !mode.contactClampSupported()) {
            throw new IllegalArgumentException(
                    "contactClamp is only supported for AIM and AREA_POSITION tracking, got " + mode);
        }
        final boolean ownerIsLine = ownerKind == ParameterControllerKind.DIRECTION;
        final boolean targetIsLine = resolver.isInstance(ALIAS_PC_LINE_CLASS, targetMarker);
        final boolean legal =
                switch (mode) {
                    case DIRECTION -> ownerIsLine && targetIsLine;
                    case SINGLE_POINT_POSITION -> !ownerIsLine && !targetIsLine;
                    case AIM -> !ownerIsLine && !targetIsLine;
                    case AREA_POSITION -> !ownerIsLine && targetIsLine;
                };
        if (!legal) {
            throw new IllegalArgumentException("Tracking mode " + mode + " is not a legal pairing for a "
                    + ownerKind + " owner and a "
                    + (targetIsLine ? ParameterControllerKind.DIRECTION : ParameterControllerKind.SINGLE_POINT)
                    + " target controller.");
        }
    }

    private static Object buildTargetAssessor(
            final VerifiedMemberResolver resolver,
            final Object ownerMarker,
            final Object targetMarker,
            final ParameterControllerKind kind,
            final ParameterControllerTrackingMode requestedMode) {
        if (targetMarker == null) {
            return null;
        }
        final ParameterControllerTrackingMode mode = requestedMode != null
                ? requestedMode
                : (kind == ParameterControllerKind.DIRECTION
                        ? ParameterControllerTrackingMode.DIRECTION
                        : ParameterControllerTrackingMode.SINGLE_POINT_POSITION);
        final boolean ownerIsLine = resolver.isInstance(ALIAS_PC_LINE_CLASS, ownerMarker);
        final boolean targetIsLine = resolver.isInstance(ALIAS_PC_LINE_CLASS, targetMarker);
        return switch (mode) {
            case DIRECTION -> {
                if (!ownerIsLine || !targetIsLine) {
                    throw new IllegalArgumentException(
                            "DIRECTION tracking requires both owner and target markers to be DIRECTION controllers.");
                }
                yield resolver.construct(ALIAS_PC_DIRECTION_ASSESSOR_CREATE, ownerMarker, targetMarker);
            }
            case SINGLE_POINT_POSITION -> {
                if (ownerIsLine || targetIsLine) {
                    throw new IllegalArgumentException(
                            "SINGLE_POINT_POSITION tracking requires both owner and target markers to be"
                                    + " SINGLE_POINT controllers.");
                }
                yield resolver.construct(ALIAS_PC_SINGLE_ASSESSOR_CREATE, ownerMarker, targetMarker);
            }
            case AIM -> {
                if (ownerIsLine || targetIsLine) {
                    throw new IllegalArgumentException(
                            "AIM tracking requires a SINGLE_POINT owner and a SINGLE_POINT target controller.");
                }
                requireAssessorAlias(resolver, ALIAS_PC_AIM_ASSESSOR_CREATE, mode);
                yield resolver.construct(ALIAS_PC_AIM_ASSESSOR_CREATE, ownerMarker, targetMarker);
            }
            case AREA_POSITION -> {
                if (ownerIsLine || !targetIsLine) {
                    throw new IllegalArgumentException(
                            "AREA_POSITION tracking requires a SINGLE_POINT owner and a DIRECTION target"
                                    + " controller.");
                }
                requireAssessorAlias(resolver, ALIAS_PC_AREA_ASSESSOR_CREATE, mode);
                yield resolver.construct(ALIAS_PC_AREA_ASSESSOR_CREATE, ownerMarker, targetMarker);
            }
        };
    }

    private static void requireAssessorAlias(
            final VerifiedMemberResolver resolver, final String alias, final ParameterControllerTrackingMode mode) {
        if (!resolver.hasAlias(alias)) {
            throw new UnsupportedOperationException("Parameter Controller " + mode
                    + " tracking requires Cubism Editor 5.2.00+ verified selector '" + alias + "'.");
        }
    }

    private static void applyContactClamp(
            final VerifiedMemberResolver resolver,
            final Object edit,
            final Object assessor,
            final ParameterControllerContactClamp clamp,
            final String transactionLabel) {
        if (assessor == null || clamp == null) {
            return;
        }
        if (!resolver.hasAlias(ALIAS_PC_ASSESSOR_SET_CONTACT_BEFORE_START)
                || !resolver.hasAlias(ALIAS_PC_ASSESSOR_SET_CONTACT_AFTER_END)) {
            throw new UnsupportedOperationException(
                    "Parameter Controller contact clamps require Cubism Editor 5.2.00+ verified selectors '"
                            + ALIAS_PC_ASSESSOR_SET_CONTACT_BEFORE_START + "' and '"
                            + ALIAS_PC_ASSESSOR_SET_CONTACT_AFTER_END + "'.");
        }
        admitUndoIfPresent(
                resolver,
                edit,
                resolver.construct(ALIAS_SIMPLE_UNDO_CREATE, transactionLabel, assessor, null),
                transactionLabel);
        resolver.invoke(ALIAS_PC_ASSESSOR_SET_CONTACT_BEFORE_START, assessor, Boolean.valueOf(clamp.beforeStart()));
        resolver.invoke(ALIAS_PC_ASSESSOR_SET_CONTACT_AFTER_END, assessor, Boolean.valueOf(clamp.afterEnd()));
    }

    private static void applyMarkColor(
            final VerifiedMemberResolver resolver,
            final Object edit,
            final Object marker,
            final int packedColor,
            final String transactionLabel) {
        if (!resolver.hasAlias(ALIAS_PC_MARKER_SET_MARK_COLOR)) {
            throw new UnsupportedOperationException(
                    "Parameter Controller mark colour requires Cubism Editor 5.2.00+ verified selector '"
                            + ALIAS_PC_MARKER_SET_MARK_COLOR + "'.");
        }
        admitUndoIfPresent(
                resolver,
                edit,
                resolver.construct(ALIAS_SIMPLE_UNDO_CREATE, transactionLabel, marker, null),
                transactionLabel);
        resolver.invoke(ALIAS_PC_MARKER_SET_MARK_COLOR, marker, Integer.valueOf(packedColor));
    }

    private static void applySelectionLock(
            final VerifiedMemberResolver resolver,
            final Object edit,
            final Object marker,
            final boolean locked,
            final String transactionLabel) {
        if (!resolver.hasAlias(ALIAS_PC_MARKER_SET_SELECTION_LOCK)) {
            throw new UnsupportedOperationException(
                    "Parameter Controller selection lock requires Cubism Editor 5.3.00+ verified selector '"
                            + ALIAS_PC_MARKER_SET_SELECTION_LOCK + "'.");
        }
        admitUndoIfPresent(
                resolver,
                edit,
                resolver.construct(ALIAS_SIMPLE_UNDO_CREATE, transactionLabel, marker, null),
                transactionLabel);
        resolver.invoke(ALIAS_PC_MARKER_SET_SELECTION_LOCK, marker, Boolean.valueOf(locked));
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

    private static Map<String, Double> readGroupWeights(final VerifiedMemberResolver resolver, final Object track) {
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

    private static float resolveMarkerWeight(final Map<String, Double> weights, final String markerGuid) {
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

    private static ParameterControllerTrackingMode readTrackingMode(
            final VerifiedMemberResolver resolver, final Object assessor, final ParameterControllerKind ownerKind) {
        if (resolver.hasAlias(ALIAS_PC_AIM_ASSESSOR_CLASS)
                && resolver.isInstance(ALIAS_PC_AIM_ASSESSOR_CLASS, assessor)) {
            return ParameterControllerTrackingMode.AIM;
        }
        if (resolver.hasAlias(ALIAS_PC_AREA_ASSESSOR_CLASS)
                && resolver.isInstance(ALIAS_PC_AREA_ASSESSOR_CLASS, assessor)) {
            return ParameterControllerTrackingMode.AREA_POSITION;
        }
        return ownerKind == ParameterControllerKind.DIRECTION
                ? ParameterControllerTrackingMode.DIRECTION
                : ParameterControllerTrackingMode.SINGLE_POINT_POSITION;
    }

    private static ParameterControllerContactClamp readContactClamp(
            final VerifiedMemberResolver resolver, final Object assessor) {
        if (!resolver.hasAlias(ALIAS_PC_ASSESSOR_CONTACT_BEFORE_START)
                || !resolver.hasAlias(ALIAS_PC_ASSESSOR_CONTACT_AFTER_END)) {
            return null;
        }
        final boolean beforeStart =
                Boolean.TRUE.equals(resolver.invoke(ALIAS_PC_ASSESSOR_CONTACT_BEFORE_START, assessor));
        final boolean afterEnd = Boolean.TRUE.equals(resolver.invoke(ALIAS_PC_ASSESSOR_CONTACT_AFTER_END, assessor));
        return new ParameterControllerContactClamp(beforeStart, afterEnd);
    }

    private static java.util.Optional<Integer> readMarkColor(
            final VerifiedMemberResolver resolver, final Object marker) {
        if (!resolver.hasAlias(ALIAS_PC_MARKER_MARK_COLOR)) {
            return java.util.Optional.empty();
        }
        final Object raw = resolver.invoke(ALIAS_PC_MARKER_MARK_COLOR, marker);
        return raw instanceof Number packed ? java.util.Optional.of(packed.intValue()) : java.util.Optional.empty();
    }

    private static java.util.Optional<Boolean> readSelectionLock(
            final VerifiedMemberResolver resolver, final Object marker) {
        if (!resolver.hasAlias(ALIAS_PC_MARKER_SELECTION_LOCK)) {
            return java.util.Optional.empty();
        }
        final Object raw = resolver.invoke(ALIAS_PC_MARKER_SELECTION_LOCK, marker);
        return raw instanceof Boolean locked ? java.util.Optional.of(locked) : java.util.Optional.empty();
    }

    private static String findTargetTrackGuid(
            final VerifiedMemberResolver resolver,
            final Object scene,
            final Object ownGroupSet,
            final String targetMarkerGuid) {
        if (findMarkerByGuid(resolver, ownGroupSet, targetMarkerGuid) != null) {
            return null;
        }
        final String[] trackGuid = new String[1];
        walkParamCtrlTracks(resolver, scene, 0, (foundGroupSet, guid) -> {
            if (trackGuid[0] == null
                    && guid != null
                    && !foundGroupSet.equals(ownGroupSet)
                    && findMarkerByGuid(resolver, foundGroupSet, targetMarkerGuid) != null) {
                trackGuid[0] = guid;
            }
        });
        return trackGuid[0];
    }

    private static Object findCrossTrackMarker(
            final VerifiedMemberResolver resolver,
            final Object scene,
            final Object ownGroupSet,
            final String targetTrackGuid,
            final String targetMarkerGuid) {
        final Object[] found = new Object[1];
        walkParamCtrlTracks(resolver, scene, 0, (groupSet, trackGuid) -> {
            if (found[0] == null && targetTrackGuid.equals(trackGuid)) {
                found[0] = findMarkerByGuid(resolver, groupSet, targetMarkerGuid);
            }
        });
        if (found[0] == null && ownGroupSet != null) {
            found[0] = findMarkerByGuid(resolver, ownGroupSet, targetMarkerGuid);
        }
        return found[0];
    }

    /** Visits the {@code ParamCtrlGroupSet} of every Parameter Controller track in one scene. */
    private static void walkParamCtrlTracks(
            final VerifiedMemberResolver resolver,
            final Object scene,
            final int depth,
            final ParamCtrlTrackVisitor visitor) {
        if (scene == null || depth > MAX_TRACK_NESTING_DEPTH) {
            return;
        }
        final Object rootTrack = resolver.invoke(ALIAS_SCENE_ROOT_TRACK, scene);
        walkTrack(resolver, rootTrack, depth, visitor);
    }

    private static void walkTrack(
            final VerifiedMemberResolver resolver,
            final Object track,
            final int depth,
            final ParamCtrlTrackVisitor visitor) {
        if (track == null || depth > MAX_TRACK_NESTING_DEPTH) {
            return;
        }
        if (resolver.isInstance(ALIAS_PC_TRACK_CLASS, track)) {
            final Object groupSet = resolver.invoke(ALIAS_PC_TRACK_GROUP_SET, track);
            if (groupSet != null && resolver.isInstance(ALIAS_PC_GROUP_SET_CLASS, groupSet)) {
                final String trackGuid = guidValue(resolver, resolver.invoke(ALIAS_TRACK_SOURCE_GUID, track));
                visitor.visit(groupSet, trackGuid);
            }
        }
        if (resolver.isInstance(ALIAS_TRACK_GROUP_CLASS, track)) {
            final Object rawChildren = resolver.invoke(ALIAS_TRACK_GROUP_CHILDREN, track);
            if (rawChildren instanceof List<?> children) {
                for (final Object child : children) {
                    walkTrack(resolver, child, depth + 1, visitor);
                }
            }
        }
    }

    private interface ParamCtrlTrackVisitor {
        void visit(Object groupSet, String trackGuid);
    }

    private static List<?> asAttributeList(final Object rawAttrs) {
        if (rawAttrs instanceof Object[] array) {
            return Arrays.asList(array);
        }
        if (rawAttrs instanceof List<?> list) {
            return list;
        }
        return List.of();
    }

    private static Object requireModelTrack(final VerifiedMemberResolver resolver, final Object modelSource) {
        return requireModelSceneAndTrack(resolver, modelSource).track();
    }

    private static SceneAndTrack requireModelSceneAndTrack(
            final VerifiedMemberResolver resolver, final Object modelSource) {
        final SceneAndTrack st = findModelSceneAndTrack(resolver, modelSource);
        if (st == null) {
            throw new IllegalStateException(
                    "No open animation scene track is bound to the active model for Parameter Controllers.");
        }
        return st;
    }

    private static Object requireGroupSet(final VerifiedMemberResolver resolver, final Object track) {
        final Object groupSet = resolver.invoke(ALIAS_PC_TRACK_GROUP_SET, track);
        if (groupSet == null || !resolver.isInstance(ALIAS_PC_GROUP_SET_CLASS, groupSet)) {
            throw new IllegalStateException("Editor ParamCtrlGroupSet is unavailable on the model track.");
        }
        return groupSet;
    }

    private static Object findModelTrack(final VerifiedMemberResolver resolver, final Object modelSource) {
        final SceneAndTrack st = findModelSceneAndTrack(resolver, modelSource);
        return st == null ? null : st.track();
    }

    private static SceneAndTrack findModelSceneAndTrack(
            final VerifiedMemberResolver resolver, final Object modelSource) {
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

    private record SceneAndTrack(Object scene, Object track) {}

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

    private static Object findPointByGuid(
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

    private static String findReferencingMarkerGuid(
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

    private static ParameterControllerPoint projectPoint(final VerifiedMemberResolver resolver, final Object point) {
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

    private static ParameterControllerTrianglePoint readTriangle(
            final VerifiedMemberResolver resolver, final Object rawTriangle) {
        final int pt1 = ((Number) resolver.invoke(ALIAS_TRIANGLE_PT1, rawTriangle)).intValue();
        final double w1 = ((Number) resolver.invoke(ALIAS_TRIANGLE_W1, rawTriangle)).doubleValue();
        final int pt2 = ((Number) resolver.invoke(ALIAS_TRIANGLE_PT2, rawTriangle)).intValue();
        final double w2 = ((Number) resolver.invoke(ALIAS_TRIANGLE_W2, rawTriangle)).doubleValue();
        final int pt3 = ((Number) resolver.invoke(ALIAS_TRIANGLE_PT3, rawTriangle)).intValue();
        final double w3 = ((Number) resolver.invoke(ALIAS_TRIANGLE_W3, rawTriangle)).doubleValue();
        return new ParameterControllerTrianglePoint(pt1, w1, pt2, w2, pt3, w3);
    }

    private static Point2 readPoint2(final VerifiedMemberResolver resolver, final Object vec2) {
        if (vec2 == null) {
            return null;
        }
        final float x = ((Number) resolver.invoke(ALIAS_VECTOR2_X, vec2)).floatValue();
        final float y = ((Number) resolver.invoke(ALIAS_VECTOR2_Y, vec2)).floatValue();
        return new Point2(x, y);
    }

    private static Object createHostTriangle(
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

    private static Object createHostPoint(
            final VerifiedMemberResolver resolver, final ParameterControllers.PointSpec spec) {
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

    private static void applyPointSpecToHostPoint(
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

    private static void requireMatchingPointKind(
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

    private static void applyMarkerPointBindings(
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

    private static boolean verifyPointMoved(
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
            java.util.Optional<ParameterControllerTargetTracking> targetTracking,
            java.util.Optional<Integer> markColor,
            java.util.Optional<Boolean> selectionLock)
            implements ParameterControllerMarker {}
}
