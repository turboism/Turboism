package dev.turboism.adapter.cubism.editor;

import dev.turboism.adapter.cubism.editor.host.EditorHostThread;
import dev.turboism.adapter.cubism.editor.host.EditorModelGuard;
import dev.turboism.adapter.cubism.editor.physics.PhysicsAuthoringRuntime;
import dev.turboism.adapter.cubism.editor.transaction.EditorAuthoringTransactionCoordinator;
import dev.turboism.adapter.cubism.editor.transaction.EditorAuthoringWrite;
import dev.turboism.adapter.cubism.optimization.baking.AnimationBakingBridge;
import dev.turboism.mapping.verification.VerifiedMemberResolver;
import dev.turboism.mapping.verification.selector.EditorParameterControllerSelectLockSelectorContract;
import dev.turboism.mapping.verification.selector.EditorParameterControllerTimelineSelectorContract;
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
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.NoSuchElementException;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;

/**
 * Reads, mutates, and imports/exports native Cubism 5.2+ Animation Parameter Controllers
 * ({@code ParamCtrlGroupSet}) on the Editor thread without opening dialogs.
 */
final class NativeParameterControllerBridge implements AutoCloseable {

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

    private static final String ALIAS_PC_TRACK_PROVIDER_CLASS = "cubism.editor-model.param-ctrl-track-provider.class";
    private static final String ALIAS_PC_TRACK_PROVIDER_ALL_TRACKS =
            "cubism.editor-model.param-ctrl-track-provider.all-tracks";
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
    private static final String ALIAS_PC_MARKER_POINT_COLOR = "cubism.editor-model.param-ctrl-marker.point-color";
    private static final String ALIAS_PC_MARKER_SELECT_LOCK = "cubism.editor-model.param-ctrl-marker.select-lock";
    private static final String ALIAS_PC_MARKER_SET_SELECT_LOCK =
            "cubism.editor-model.param-ctrl-marker.set-select-lock";

    private static final String ALIAS_FLOAT_COLOR_RED = "cubism.editor-model.float-color.red";
    private static final String ALIAS_FLOAT_COLOR_GREEN = "cubism.editor-model.float-color.green";
    private static final String ALIAS_FLOAT_COLOR_BLUE = "cubism.editor-model.float-color.blue";
    private static final String ALIAS_FLOAT_COLOR_ALPHA = "cubism.editor-model.float-color.alpha";
    private static final String ALIAS_FLOAT_COLOR_SET_RED = "cubism.editor-model.float-color.set-red";
    private static final String ALIAS_FLOAT_COLOR_SET_GREEN = "cubism.editor-model.float-color.set-green";
    private static final String ALIAS_FLOAT_COLOR_SET_BLUE = "cubism.editor-model.float-color.set-blue";
    private static final String ALIAS_FLOAT_COLOR_SET_ALPHA = "cubism.editor-model.float-color.set-alpha";

    private static final String ALIAS_PC_SINGLE_CLASS = "cubism.editor-model.param-ctrl-single-marker.class";
    private static final String ALIAS_PC_SINGLE_CREATE = "cubism.editor-model.param-ctrl-single-marker.create";
    private static final String ALIAS_PC_LINE_CLASS = "cubism.editor-model.param-ctrl-line-marker.class";
    private static final String ALIAS_PC_LINE_CREATE = "cubism.editor-model.param-ctrl-line-marker.create";
    private static final String ALIAS_PC_ASSESSOR_TARGET_GUID =
            "cubism.editor-model.param-ctrl-target-assessor.target-marker-guid";
    private static final String ALIAS_PC_ASSESSOR_TARGET_TRACK_GUID =
            "cubism.editor-model.param-ctrl-target-assessor.target-track-guid";
    private static final String ALIAS_PC_SINGLE_ASSESSOR_CLASS = "cubism.editor-model.param-ctrl-single-assessor.class";
    private static final String ALIAS_PC_SINGLE_ASSESSOR_CREATE =
            "cubism.editor-model.param-ctrl-single-assessor.create";
    private static final String ALIAS_PC_DIRECTION_ASSESSOR_CLASS =
            "cubism.editor-model.param-ctrl-direction-assessor.class";
    private static final String ALIAS_PC_DIRECTION_ASSESSOR_CREATE =
            "cubism.editor-model.param-ctrl-direction-assessor.create";
    private static final String ALIAS_PC_AIM_ASSESSOR_CLASS = "cubism.editor-model.param-ctrl-aim-assessor.class";
    private static final String ALIAS_PC_AIM_ASSESSOR_CREATE = "cubism.editor-model.param-ctrl-aim-assessor.create";
    private static final String ALIAS_PC_AIM_ASSESSOR_PRE_START =
            "cubism.editor-model.param-ctrl-aim-assessor.enable-pre-start-contact";
    private static final String ALIAS_PC_AIM_ASSESSOR_SET_PRE_START =
            "cubism.editor-model.param-ctrl-aim-assessor.set-enable-pre-start-contact";
    private static final String ALIAS_PC_AIM_ASSESSOR_POST_END =
            "cubism.editor-model.param-ctrl-aim-assessor.enable-post-end-contact";
    private static final String ALIAS_PC_AIM_ASSESSOR_SET_POST_END =
            "cubism.editor-model.param-ctrl-aim-assessor.set-enable-post-end-contact";
    private static final String ALIAS_PC_AREA_ASSESSOR_CLASS = "cubism.editor-model.param-ctrl-area-assessor.class";
    private static final String ALIAS_PC_AREA_ASSESSOR_CREATE = "cubism.editor-model.param-ctrl-area-assessor.create";
    private static final String ALIAS_PC_AREA_ASSESSOR_PRE_START =
            "cubism.editor-model.param-ctrl-area-assessor.enable-pre-start-contact";
    private static final String ALIAS_PC_AREA_ASSESSOR_SET_PRE_START =
            "cubism.editor-model.param-ctrl-area-assessor.set-enable-pre-start-contact";
    private static final String ALIAS_PC_AREA_ASSESSOR_POST_END =
            "cubism.editor-model.param-ctrl-area-assessor.enable-post-end-contact";
    private static final String ALIAS_PC_AREA_ASSESSOR_SET_POST_END =
            "cubism.editor-model.param-ctrl-area-assessor.set-enable-post-end-contact";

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

    private final VerifiedMemberResolver resolver;
    private volatile NativeParameterControllerCallSites callSites;
    private volatile boolean closed;

    NativeParameterControllerBridge(final VerifiedMemberResolver resolver) {
        this.resolver = Objects.requireNonNull(resolver, "resolver");
    }

    private NativeParameterControllerCallSites handles() {
        if (closed) {
            throw new IllegalStateException("NativeParameterControllerBridge is closed.");
        }
        NativeParameterControllerCallSites current = callSites;
        if (current != null) {
            return current;
        }
        synchronized (this) {
            if (closed) {
                throw new IllegalStateException("NativeParameterControllerBridge is closed.");
            }
            current = callSites;
            if (current == null) {
                current = NativeParameterControllerCallSites.bind(resolver);
                callSites = current;
            }
            return current;
        }
    }

    @Override
    public synchronized void close() {
        closed = true;
        final NativeParameterControllerCallSites current = callSites;
        callSites = null;
        if (current != null) {
            current.close();
        }
    }

    static boolean isParamCtrlSupportedTrack(final VerifiedMemberResolver resolver, final Object track) {
        try (NativeParameterControllerBridge bridge = new NativeParameterControllerBridge(resolver)) {
            return bridge.isParamCtrlSupportedTrack(track);
        }
    }

    static List<ParameterControllerMarker> listControllers(
            final VerifiedMemberResolver resolver, final Object modelSource) {
        try (NativeParameterControllerBridge bridge = new NativeParameterControllerBridge(resolver)) {
            return bridge.listControllers(modelSource);
        }
    }

    static List<ParameterControllerMarker> listControllersForTrack(
            final VerifiedMemberResolver resolver, final Object track) {
        try (NativeParameterControllerBridge bridge = new NativeParameterControllerBridge(resolver)) {
            return bridge.listControllersForTrack(track);
        }
    }

    static List<ParameterControllerPoint> listPoints(final VerifiedMemberResolver resolver, final Object modelSource) {
        try (NativeParameterControllerBridge bridge = new NativeParameterControllerBridge(resolver)) {
            return bridge.listPoints(modelSource);
        }
    }

    static List<ParameterControllerPoint> listPointsForTrack(
            final VerifiedMemberResolver resolver, final Object track) {
        try (NativeParameterControllerBridge bridge = new NativeParameterControllerBridge(resolver)) {
            return bridge.listPointsForTrack(track);
        }
    }

    static String upsertPoint(
            final VerifiedMemberResolver resolver,
            final EditorModelGuard modelGuard,
            final PhysicsAuthoringRuntime authoringRuntime,
            final String identity,
            final Object modelSource,
            final Object model,
            final ParameterControllers.PointSpec spec) {
        try (NativeParameterControllerBridge bridge = new NativeParameterControllerBridge(resolver)) {
            return bridge.upsertPoint(modelGuard, authoringRuntime, identity, modelSource, model, spec);
        }
    }

    static String upsertPointForTrack(
            final VerifiedMemberResolver resolver,
            final EditorModelGuard modelGuard,
            final PhysicsAuthoringRuntime authoringRuntime,
            final String identity,
            final Object track,
            final Object model,
            final ParameterControllers.PointSpec spec) {
        try (NativeParameterControllerBridge bridge = new NativeParameterControllerBridge(resolver)) {
            return bridge.upsertPointForTrack(modelGuard, authoringRuntime, identity, track, model, spec);
        }
    }

    static void movePoint(
            final VerifiedMemberResolver resolver,
            final EditorModelGuard modelGuard,
            final PhysicsAuthoringRuntime authoringRuntime,
            final String identity,
            final Object modelSource,
            final Object model,
            final String pointGuid,
            final ParameterControllers.PointPosition position) {
        try (NativeParameterControllerBridge bridge = new NativeParameterControllerBridge(resolver)) {
            bridge.movePoint(modelGuard, authoringRuntime, identity, modelSource, model, pointGuid, position);
        }
    }

    static void movePointForTrack(
            final VerifiedMemberResolver resolver,
            final EditorModelGuard modelGuard,
            final PhysicsAuthoringRuntime authoringRuntime,
            final String identity,
            final Object track,
            final Object model,
            final String pointGuid,
            final ParameterControllers.PointPosition position) {
        try (NativeParameterControllerBridge bridge = new NativeParameterControllerBridge(resolver)) {
            bridge.movePointForTrack(modelGuard, authoringRuntime, identity, track, model, pointGuid, position);
        }
    }

    static void removePoint(
            final VerifiedMemberResolver resolver,
            final EditorModelGuard modelGuard,
            final PhysicsAuthoringRuntime authoringRuntime,
            final String identity,
            final Object modelSource,
            final Object model,
            final String pointGuid) {
        try (NativeParameterControllerBridge bridge = new NativeParameterControllerBridge(resolver)) {
            bridge.removePoint(modelGuard, authoringRuntime, identity, modelSource, model, pointGuid);
        }
    }

    static void removePointForTrack(
            final VerifiedMemberResolver resolver,
            final EditorModelGuard modelGuard,
            final PhysicsAuthoringRuntime authoringRuntime,
            final String identity,
            final Object track,
            final Object model,
            final String pointGuid) {
        try (NativeParameterControllerBridge bridge = new NativeParameterControllerBridge(resolver)) {
            bridge.removePointForTrack(modelGuard, authoringRuntime, identity, track, model, pointGuid);
        }
    }

    static String exportJson(final VerifiedMemberResolver resolver, final Object modelSource) {
        try (NativeParameterControllerBridge bridge = new NativeParameterControllerBridge(resolver)) {
            return bridge.exportJson(modelSource);
        }
    }

    static String exportJsonForTrack(final VerifiedMemberResolver resolver, final Object track) {
        try (NativeParameterControllerBridge bridge = new NativeParameterControllerBridge(resolver)) {
            return bridge.exportJsonForTrack(track);
        }
    }

    static void upsertController(
            final VerifiedMemberResolver resolver,
            final EditorModelGuard modelGuard,
            final PhysicsAuthoringRuntime authoringRuntime,
            final String identity,
            final Object modelSource,
            final Object model,
            final ParameterControllers.ControllerSpec spec) {
        try (NativeParameterControllerBridge bridge = new NativeParameterControllerBridge(resolver)) {
            bridge.upsertController(modelGuard, authoringRuntime, identity, modelSource, model, spec);
        }
    }

    static void upsertControllerForTrack(
            final VerifiedMemberResolver resolver,
            final EditorModelGuard modelGuard,
            final PhysicsAuthoringRuntime authoringRuntime,
            final String identity,
            final Object scene,
            final Object track,
            final Object model,
            final ParameterControllers.ControllerSpec spec) {
        try (NativeParameterControllerBridge bridge = new NativeParameterControllerBridge(resolver)) {
            bridge.upsertControllerForTrack(modelGuard, authoringRuntime, identity, scene, track, model, spec);
        }
    }

    static void removeController(
            final VerifiedMemberResolver resolver,
            final EditorModelGuard modelGuard,
            final PhysicsAuthoringRuntime authoringRuntime,
            final String identity,
            final Object modelSource,
            final Object model,
            final String markerId) {
        try (NativeParameterControllerBridge bridge = new NativeParameterControllerBridge(resolver)) {
            bridge.removeController(modelGuard, authoringRuntime, identity, modelSource, model, markerId);
        }
    }

    static void removeControllerForTrack(
            final VerifiedMemberResolver resolver,
            final EditorModelGuard modelGuard,
            final PhysicsAuthoringRuntime authoringRuntime,
            final String identity,
            final Object scene,
            final Object track,
            final Object model,
            final String markerId) {
        try (NativeParameterControllerBridge bridge = new NativeParameterControllerBridge(resolver)) {
            bridge.removeControllerForTrack(modelGuard, authoringRuntime, identity, scene, track, model, markerId);
        }
    }

    static void importJson(
            final VerifiedMemberResolver resolver,
            final EditorModelGuard modelGuard,
            final PhysicsAuthoringRuntime authoringRuntime,
            final String identity,
            final Object modelSource,
            final Object model,
            final String json) {
        try (NativeParameterControllerBridge bridge = new NativeParameterControllerBridge(resolver)) {
            bridge.importJson(modelGuard, authoringRuntime, identity, modelSource, model, json);
        }
    }

    static void importJsonForTrack(
            final VerifiedMemberResolver resolver,
            final EditorModelGuard modelGuard,
            final PhysicsAuthoringRuntime authoringRuntime,
            final String identity,
            final Object track,
            final Object model,
            final String json) {
        try (NativeParameterControllerBridge bridge = new NativeParameterControllerBridge(resolver)) {
            bridge.importJsonForTrack(modelGuard, authoringRuntime, identity, track, model, json);
        }
    }

    static String convertToLineController(
            final VerifiedMemberResolver resolver,
            final EditorModelGuard modelGuard,
            final PhysicsAuthoringRuntime authoringRuntime,
            final String identity,
            final Object modelSource,
            final Object model,
            final String startControllerGuid,
            final String endControllerGuid) {
        try (NativeParameterControllerBridge bridge = new NativeParameterControllerBridge(resolver)) {
            return bridge.convertToLineController(
                    modelGuard, authoringRuntime, identity, modelSource, model, startControllerGuid, endControllerGuid);
        }
    }

    static String convertToLineControllerForTrack(
            final VerifiedMemberResolver resolver,
            final EditorModelGuard modelGuard,
            final PhysicsAuthoringRuntime authoringRuntime,
            final String identity,
            final Object scene,
            final Object track,
            final Object model,
            final String startControllerGuid,
            final String endControllerGuid) {
        try (NativeParameterControllerBridge bridge = new NativeParameterControllerBridge(resolver)) {
            return bridge.convertToLineControllerForTrack(
                    modelGuard,
                    authoringRuntime,
                    identity,
                    scene,
                    track,
                    model,
                    startControllerGuid,
                    endControllerGuid);
        }
    }

    static List<String> splitLineController(
            final VerifiedMemberResolver resolver,
            final EditorModelGuard modelGuard,
            final PhysicsAuthoringRuntime authoringRuntime,
            final String identity,
            final Object modelSource,
            final Object model,
            final String lineControllerGuid) {
        try (NativeParameterControllerBridge bridge = new NativeParameterControllerBridge(resolver)) {
            return bridge.splitLineController(
                    modelGuard, authoringRuntime, identity, modelSource, model, lineControllerGuid);
        }
    }

    static List<String> splitLineControllerForTrack(
            final VerifiedMemberResolver resolver,
            final EditorModelGuard modelGuard,
            final PhysicsAuthoringRuntime authoringRuntime,
            final String identity,
            final Object scene,
            final Object track,
            final Object model,
            final String lineControllerGuid) {
        try (NativeParameterControllerBridge bridge = new NativeParameterControllerBridge(resolver)) {
            return bridge.splitLineControllerForTrack(
                    modelGuard, authoringRuntime, identity, scene, track, model, lineControllerGuid);
        }
    }

    static String reverseLineControllerDirection(
            final VerifiedMemberResolver resolver,
            final EditorModelGuard modelGuard,
            final PhysicsAuthoringRuntime authoringRuntime,
            final String identity,
            final Object modelSource,
            final Object model,
            final String lineControllerGuid) {
        try (NativeParameterControllerBridge bridge = new NativeParameterControllerBridge(resolver)) {
            return bridge.reverseLineControllerDirection(
                    modelGuard, authoringRuntime, identity, modelSource, model, lineControllerGuid);
        }
    }

    static String reverseLineControllerDirectionForTrack(
            final VerifiedMemberResolver resolver,
            final EditorModelGuard modelGuard,
            final PhysicsAuthoringRuntime authoringRuntime,
            final String identity,
            final Object scene,
            final Object track,
            final Object model,
            final String lineControllerGuid) {
        try (NativeParameterControllerBridge bridge = new NativeParameterControllerBridge(resolver)) {
            return bridge.reverseLineControllerDirectionForTrack(
                    modelGuard, authoringRuntime, identity, scene, track, model, lineControllerGuid);
        }
    }

    static List<ParameterControllers.CalculationOrderEntry> calculationOrder(
            final VerifiedMemberResolver resolver, final Object modelSource) {
        try (NativeParameterControllerBridge bridge = new NativeParameterControllerBridge(resolver)) {
            return bridge.calculationOrder(modelSource);
        }
    }

    static List<ParameterControllers.CalculationOrderEntry> calculationOrderForScene(
            final VerifiedMemberResolver resolver, final Object scene) {
        try (NativeParameterControllerBridge bridge = new NativeParameterControllerBridge(resolver)) {
            return bridge.calculationOrderForScene(scene);
        }
    }

    static void setCalculationOrder(
            final VerifiedMemberResolver resolver,
            final EditorModelGuard modelGuard,
            final PhysicsAuthoringRuntime authoringRuntime,
            final String identity,
            final Object modelSource,
            final Object model,
            final List<ParameterControllers.CalculationOrderUpdate> order) {
        try (NativeParameterControllerBridge bridge = new NativeParameterControllerBridge(resolver)) {
            bridge.setCalculationOrder(modelGuard, authoringRuntime, identity, modelSource, model, order);
        }
    }

    static void setCalculationOrderForScene(
            final VerifiedMemberResolver resolver,
            final EditorModelGuard modelGuard,
            final PhysicsAuthoringRuntime authoringRuntime,
            final String identity,
            final Object scene,
            final Object model,
            final List<ParameterControllers.CalculationOrderUpdate> order) {
        try (NativeParameterControllerBridge bridge = new NativeParameterControllerBridge(resolver)) {
            bridge.setCalculationOrderForScene(modelGuard, authoringRuntime, identity, scene, model, order);
        }
    }

    static ParameterControllers.PreviewBakeResult previewBake(
            final VerifiedMemberResolver resolver,
            final EditorModelGuard modelGuard,
            final EditorAuthoringTransactionCoordinator authoringCoordinator,
            final PhysicsAuthoringRuntime authoringRuntime,
            final String identity,
            final Object modelSource,
            final Object model) {
        try (NativeParameterControllerBridge bridge = new NativeParameterControllerBridge(resolver)) {
            return bridge.previewBake(modelGuard, authoringCoordinator, authoringRuntime, identity, modelSource, model);
        }
    }

    static ParameterControllers.PreviewBakeResult previewBakeForScene(
            final VerifiedMemberResolver resolver,
            final EditorModelGuard modelGuard,
            final EditorAuthoringTransactionCoordinator authoringCoordinator,
            final PhysicsAuthoringRuntime authoringRuntime,
            final String identity,
            final Object scene,
            final Object model) {
        try (NativeParameterControllerBridge bridge = new NativeParameterControllerBridge(resolver)) {
            return bridge.previewBakeForScene(
                    modelGuard, authoringCoordinator, authoringRuntime, identity, scene, model);
        }
    }

    boolean isParamCtrlSupportedTrack(final Object track) {
        return track != null && handles().paramCtrlTrackSourceClass().isInstance(track);
    }

    List<ParameterControllerMarker> listControllers(final Object modelSource) {
        final Object track = findModelTrack(resolver, modelSource);
        return listControllersForTrack(track);
    }

    List<ParameterControllerMarker> listControllersForTrack(final Object track) {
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

    List<ParameterControllerPoint> listPoints(final Object modelSource) {
        requireParameterControllerReadAuthorization(
                resolver, "Parameter Controllers point inspection requires Cubism Editor 5.2+ verified selectors.");
        final Object track = findModelTrack(resolver, modelSource);
        return listPointsForTrack(track);
    }

    List<ParameterControllerPoint> listPointsForTrack(final Object track) {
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

    String upsertPoint(
            final EditorModelGuard modelGuard,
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
            return upsertPointOnEdt(resolver, modelGuard, authoringRuntime, identity, st.track(), model, spec);
        });
    }

    String upsertPointForTrack(
            final EditorModelGuard modelGuard,
            final PhysicsAuthoringRuntime authoringRuntime,
            final String identity,
            final Object track,
            final Object model,
            final ParameterControllers.PointSpec spec) {
        Objects.requireNonNull(track, "track");
        Objects.requireNonNull(spec, "spec");
        if (authoringRuntime == null) {
            throw new UnsupportedOperationException(
                    "Parameter Controller point authoring requires a verified authoring transaction runtime.");
        }
        return EditorHostThread.dispatch(UPSERT_POINT_WRITE_LABEL, () -> {
            modelGuard.requireCurrent(identity, model);
            return upsertPointOnEdt(resolver, modelGuard, authoringRuntime, identity, track, model, spec);
        });
    }

    private String upsertPointOnEdt(
            final VerifiedMemberResolver resolver,
            final EditorModelGuard modelGuard,
            final PhysicsAuthoringRuntime authoringRuntime,
            final String identity,
            final Object track,
            final Object model,
            final ParameterControllers.PointSpec spec) {
        final Object groupSet = requireGroupSet(resolver, track);
        final Object existing = spec.pointGuid() == null ? null : findPointByGuid(resolver, groupSet, spec.pointGuid());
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
                                        handles().paramCtrlGroupSetAddPoint().invoke(groupSet, point),
                                        transactionLabel);
                            }
                            resultGuid[0] = guidValue(
                                    resolver, handles().paramCtrlPointGuid().invoke(point));
                            handles().paramCtrlGroupSetSetDirty().invoke(groupSet);
                        })
                        .mutate(() -> {})
                        .verifyApplied(() ->
                                resultGuid[0] != null && findPointByGuid(resolver, groupSet, resultGuid[0]) != null)
                        .refresh(PhysicsAuthoringRuntime.PHYSICS_REFRESH_REQUIREMENTS)
                        .afterCommit(() -> authoringRuntime.notifyCommitted(subjectId, UPSERT_POINT_ACTION_NAME))
                        .build());
        modelGuard.requireCurrent(identity, model);
        return resultGuid[0];
    }

    void movePoint(
            final EditorModelGuard modelGuard,
            final PhysicsAuthoringRuntime authoringRuntime,
            final String identity,
            final Object modelSource,
            final Object model,
            final String pointGuid,
            final ParameterControllers.PointPosition position) {
        validateMovePointArgs(pointGuid, position, authoringRuntime);
        EditorHostThread.dispatch(MOVE_POINT_WRITE_LABEL, () -> {
            modelGuard.requireCurrent(identity, model);
            final SceneAndTrack st = requireModelSceneAndTrack(resolver, modelSource);
            movePointOnEdt(resolver, modelGuard, authoringRuntime, identity, st.track(), model, pointGuid, position);
            return null;
        });
    }

    void movePointForTrack(
            final EditorModelGuard modelGuard,
            final PhysicsAuthoringRuntime authoringRuntime,
            final String identity,
            final Object track,
            final Object model,
            final String pointGuid,
            final ParameterControllers.PointPosition position) {
        Objects.requireNonNull(track, "track");
        validateMovePointArgs(pointGuid, position, authoringRuntime);
        EditorHostThread.dispatch(MOVE_POINT_WRITE_LABEL, () -> {
            modelGuard.requireCurrent(identity, model);
            movePointOnEdt(resolver, modelGuard, authoringRuntime, identity, track, model, pointGuid, position);
            return null;
        });
    }

    private void validateMovePointArgs(
            final String pointGuid,
            final ParameterControllers.PointPosition position,
            final PhysicsAuthoringRuntime authoringRuntime) {
        Objects.requireNonNull(pointGuid, "pointGuid");
        Objects.requireNonNull(position, "position");
        if (pointGuid.isBlank()) {
            throw new IllegalArgumentException("pointGuid must not be blank.");
        }
        if (authoringRuntime == null) {
            throw new UnsupportedOperationException(
                    "Parameter Controller point authoring requires a verified authoring transaction runtime.");
        }
    }

    private void movePointOnEdt(
            final VerifiedMemberResolver resolver,
            final EditorModelGuard modelGuard,
            final PhysicsAuthoringRuntime authoringRuntime,
            final String identity,
            final Object track,
            final Object model,
            final String pointGuid,
            final ParameterControllers.PointPosition position) {
        final Object groupSet = requireGroupSet(resolver, track);
        final Object existing = findPointByGuid(resolver, groupSet, pointGuid);
        if (existing == null) {
            throw new NoSuchElementException("Parameter controller point not found: " + pointGuid);
        }
        final boolean isArtMesh = handles().artMeshParamCtrlPointClass().isInstance(existing);
        final boolean isInstantDrag =
                !isArtMesh && handles().instantDragEditPointClass().isInstance(existing);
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
                                    handles()
                                            .artMeshParamCtrlPointSetOwnerArtMeshId()
                                            .invoke(existing, drawableIdObj);
                                }
                                if (position.triangle() != null) {
                                    final Object triObj = createHostTriangle(resolver, position.triangle());
                                    handles().artMeshParamCtrlPointSetTriangle().invoke(existing, triObj);
                                }
                                if (position.canvasPosition() != null) {
                                    final Object recovery = handles()
                                            .artMeshParamCtrlPointRecoveryPoint()
                                            .invoke(existing);
                                    if (recovery != null) {
                                        handles()
                                                .vector2Set()
                                                .invoke(
                                                        recovery,
                                                        Float.valueOf(position.canvasPosition()
                                                                .x()),
                                                        Float.valueOf(position.canvasPosition()
                                                                .y()));
                                    }
                                }
                            } else {
                                final Object canvasPos = handles()
                                        .instantDragEditPointCanvasPos()
                                        .invoke(existing);
                                if (canvasPos != null) {
                                    handles()
                                            .vector2Set()
                                            .invoke(
                                                    canvasPos,
                                                    Float.valueOf(position.canvasPosition()
                                                            .x()),
                                                    Float.valueOf(position.canvasPosition()
                                                            .y()));
                                }
                            }
                            handles().paramCtrlGroupSetSetDirty().invoke(groupSet);
                        })
                        .mutate(() -> {})
                        .verifyApplied(() -> verifyPointMoved(resolver, groupSet, pointGuid, position))
                        .refresh(PhysicsAuthoringRuntime.PHYSICS_REFRESH_REQUIREMENTS)
                        .afterCommit(() -> authoringRuntime.notifyCommitted(subjectId, MOVE_POINT_ACTION_NAME))
                        .build());
        modelGuard.requireCurrent(identity, model);
    }

    void removePoint(
            final EditorModelGuard modelGuard,
            final PhysicsAuthoringRuntime authoringRuntime,
            final String identity,
            final Object modelSource,
            final Object model,
            final String pointGuid) {
        validateRemovePointArgs(pointGuid, authoringRuntime);
        EditorHostThread.dispatch(REMOVE_POINT_WRITE_LABEL, () -> {
            modelGuard.requireCurrent(identity, model);
            final SceneAndTrack st = requireModelSceneAndTrack(resolver, modelSource);
            removePointOnEdt(resolver, modelGuard, authoringRuntime, identity, st.track(), model, pointGuid);
            return null;
        });
    }

    void removePointForTrack(
            final EditorModelGuard modelGuard,
            final PhysicsAuthoringRuntime authoringRuntime,
            final String identity,
            final Object track,
            final Object model,
            final String pointGuid) {
        Objects.requireNonNull(track, "track");
        validateRemovePointArgs(pointGuid, authoringRuntime);
        EditorHostThread.dispatch(REMOVE_POINT_WRITE_LABEL, () -> {
            modelGuard.requireCurrent(identity, model);
            removePointOnEdt(resolver, modelGuard, authoringRuntime, identity, track, model, pointGuid);
            return null;
        });
    }

    private void validateRemovePointArgs(final String pointGuid, final PhysicsAuthoringRuntime authoringRuntime) {
        Objects.requireNonNull(pointGuid, "pointGuid");
        if (pointGuid.isBlank()) {
            throw new IllegalArgumentException("pointGuid must not be blank.");
        }
        if (authoringRuntime == null) {
            throw new UnsupportedOperationException(
                    "Parameter Controller point authoring requires a verified authoring transaction runtime.");
        }
    }

    private void removePointOnEdt(
            final VerifiedMemberResolver resolver,
            final EditorModelGuard modelGuard,
            final PhysicsAuthoringRuntime authoringRuntime,
            final String identity,
            final Object track,
            final Object model,
            final String pointGuid) {
        final Object groupSet = requireGroupSet(resolver, track);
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
                                    handles().paramCtrlGroupSetRemovePoint().invoke(groupSet, existing),
                                    transactionLabel);
                            handles().paramCtrlGroupSetSetDirty().invoke(groupSet);
                        })
                        .mutate(() -> {})
                        .verifyApplied(() -> findPointByGuid(resolver, groupSet, pointGuid) == null)
                        .refresh(PhysicsAuthoringRuntime.PHYSICS_REFRESH_REQUIREMENTS)
                        .afterCommit(() -> authoringRuntime.notifyCommitted(subjectId, REMOVE_POINT_ACTION_NAME))
                        .build());
        modelGuard.requireCurrent(identity, model);
    }

    String exportJson(final Object modelSource) {
        final Object track = requireModelTrack(resolver, modelSource);
        return exportJsonForTrack(track);
    }

    String exportJsonForTrack(final Object track) {
        Objects.requireNonNull(track, "track");
        final Object groupSet = requireGroupSet(resolver, track);
        final Object serializer = resolver.construct(ALIAS_PC_JSON_CREATE);
        final Object raw = handles().paramCtrlJsonSerializerExport().invoke(serializer, groupSet);
        if (!(raw instanceof String json)) {
            throw new IllegalStateException("Editor parameter controller JSON serializer returned a non-string value.");
        }
        return json;
    }

    void upsertController(
            final EditorModelGuard modelGuard,
            final PhysicsAuthoringRuntime authoringRuntime,
            final String identity,
            final Object modelSource,
            final Object model,
            final ParameterControllers.ControllerSpec spec) {
        validateUpsertControllerArgs(resolver, authoringRuntime, spec);
        EditorHostThread.dispatch(UPSERT_WRITE_LABEL, () -> {
            modelGuard.requireCurrent(identity, model);
            final SceneAndTrack st = requireModelSceneAndTrack(resolver, modelSource);
            upsertControllerOnEdt(
                    resolver, modelGuard, authoringRuntime, identity, st.scene(), st.track(), model, spec);
            return null;
        });
    }

    void upsertControllerForTrack(
            final EditorModelGuard modelGuard,
            final PhysicsAuthoringRuntime authoringRuntime,
            final String identity,
            final Object scene,
            final Object track,
            final Object model,
            final ParameterControllers.ControllerSpec spec) {
        Objects.requireNonNull(scene, "scene");
        Objects.requireNonNull(track, "track");
        validateUpsertControllerArgs(resolver, authoringRuntime, spec);
        EditorHostThread.dispatch(UPSERT_WRITE_LABEL, () -> {
            modelGuard.requireCurrent(identity, model);
            upsertControllerOnEdt(resolver, modelGuard, authoringRuntime, identity, scene, track, model, spec);
            return null;
        });
    }

    private void validateUpsertControllerArgs(
            final VerifiedMemberResolver resolver,
            final PhysicsAuthoringRuntime authoringRuntime,
            final ParameterControllers.ControllerSpec spec) {
        Objects.requireNonNull(spec, "spec");
        if (authoringRuntime == null) {
            throw new UnsupportedOperationException(
                    "Parameter Controller authoring requires a verified authoring transaction runtime.");
        }
        if (spec.selectLock() != null && !supportsSelectLock(resolver)) {
            throw new UnsupportedOperationException(
                    "Parameter Controller selectLock requires Cubism Editor 5.3+ verified selectors.");
        }
    }

    private void upsertControllerOnEdt(
            final VerifiedMemberResolver resolver,
            final EditorModelGuard modelGuard,
            final PhysicsAuthoringRuntime authoringRuntime,
            final String identity,
            final Object scene,
            final Object track,
            final Object model,
            final ParameterControllers.ControllerSpec spec) {
        final Object groupSet = requireGroupSet(resolver, track);
        final Object existing =
                spec.controllerGuid() == null ? null : findMarkerByGuid(resolver, groupSet, spec.controllerGuid());
        if (spec.controllerGuid() != null && existing == null) {
            throw new NoSuchElementException("Parameter controller marker not found: " + spec.controllerGuid());
        }
        final Object targetMarker = spec.targetTracking() == null
                ? null
                : resolveTargetMarkerInScene(
                        resolver,
                        scene,
                        track,
                        spec.targetTracking().targetControllerGuid(),
                        spec.targetTracking().targetTrackGuid());
        if (targetMarker != null) {
            final ParameterControllerKind ownerKind = existing != null ? markerKind(resolver, existing) : spec.kind();
            final ParameterControllerKind targetKind = markerKind(resolver, targetMarker);
            resolveAssessorMode(ownerKind, targetKind, spec.targetTracking().mode());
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
                                        authoringRuntime.admitSimpleUndo(edit, transactionLabel, existingPt, () -> {});
                                        applyPointSpecToHostPoint(resolver, existingPt, inlinePoint);
                                        boundPoints.add(existingPt);
                                    } else {
                                        final Object createdPt = createHostPoint(resolver, inlinePoint);
                                        admitUndoIfPresent(
                                                resolver,
                                                edit,
                                                handles()
                                                        .paramCtrlGroupSetAddPoint()
                                                        .invoke(groupSet, createdPt),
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
                                    final Object trackGuid =
                                            handles().trackSourceGuid().invoke(track);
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
                            resultGuid[0] = guidValue(
                                    resolver, handles().paramCtrlMarkerGuid().invoke(marker));

                            handles().paramCtrlMarkerSetName().invoke(marker, spec.name());
                            admitUndoIfPresent(
                                    resolver,
                                    edit,
                                    handles()
                                            .paramCtrlMarkerSetStandAlone()
                                            .invoke(marker, Boolean.valueOf(spec.standAlone())),
                                    transactionLabel);

                            reconcileControlParameters(
                                    resolver, edit, marker, spec.controlParameterIds(), transactionLabel);

                            final Object assessor =
                                    buildTargetAssessor(resolver, marker, targetMarker, spec.targetTracking());
                            admitUndoIfPresent(
                                    resolver,
                                    edit,
                                    handles().paramCtrlMarkerSetTargetAssessor().invoke(marker, assessor),
                                    transactionLabel);

                            if (spec.pointColor() != null) {
                                applyPointColor(
                                        resolver,
                                        edit,
                                        authoringRuntime,
                                        marker,
                                        spec.pointColor(),
                                        existing != null,
                                        transactionLabel);
                            }
                            if (spec.selectLock() != null) {
                                handles().paramCtrlMarkerSetSelectLock().invoke(marker, spec.selectLock());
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
                            if (!boundPoints.isEmpty()) {
                                handles().paramCtrlGroupSetSetDirty().invoke(groupSet);
                            }
                            refreshCalcOrderAndAdmitUndo(resolver, edit, scene, transactionLabel);
                        })
                        .mutate(() -> {})
                        .verifyApplied(() ->
                                resultGuid[0] != null && findMarkerByGuid(resolver, groupSet, resultGuid[0]) != null)
                        .refresh(PhysicsAuthoringRuntime.PHYSICS_REFRESH_REQUIREMENTS)
                        .afterCommit(() -> authoringRuntime.notifyCommitted(subjectId, UPSERT_ACTION_NAME))
                        .build());
        modelGuard.requireCurrent(identity, model);
    }

    void removeController(
            final EditorModelGuard modelGuard,
            final PhysicsAuthoringRuntime authoringRuntime,
            final String identity,
            final Object modelSource,
            final Object model,
            final String markerId) {
        validateRemoveControllerArgs(markerId, authoringRuntime);
        EditorHostThread.dispatch(REMOVE_WRITE_LABEL, () -> {
            modelGuard.requireCurrent(identity, model);
            final SceneAndTrack st = requireModelSceneAndTrack(resolver, modelSource);
            removeControllerOnEdt(
                    resolver, modelGuard, authoringRuntime, identity, st.scene(), st.track(), model, markerId);
            return null;
        });
    }

    void removeControllerForTrack(
            final EditorModelGuard modelGuard,
            final PhysicsAuthoringRuntime authoringRuntime,
            final String identity,
            final Object scene,
            final Object track,
            final Object model,
            final String markerId) {
        Objects.requireNonNull(scene, "scene");
        Objects.requireNonNull(track, "track");
        validateRemoveControllerArgs(markerId, authoringRuntime);
        EditorHostThread.dispatch(REMOVE_WRITE_LABEL, () -> {
            modelGuard.requireCurrent(identity, model);
            removeControllerOnEdt(resolver, modelGuard, authoringRuntime, identity, scene, track, model, markerId);
            return null;
        });
    }

    private void validateRemoveControllerArgs(final String markerId, final PhysicsAuthoringRuntime authoringRuntime) {
        Objects.requireNonNull(markerId, "markerId");
        if (markerId.isBlank()) {
            throw new IllegalArgumentException("markerId must not be blank.");
        }
        if (authoringRuntime == null) {
            throw new UnsupportedOperationException(
                    "Parameter Controller authoring requires a verified authoring transaction runtime.");
        }
    }

    private void removeControllerOnEdt(
            final VerifiedMemberResolver resolver,
            final EditorModelGuard modelGuard,
            final PhysicsAuthoringRuntime authoringRuntime,
            final String identity,
            final Object scene,
            final Object track,
            final Object model,
            final String markerId) {
        final Object groupSet = requireGroupSet(resolver, track);
        final Object existing = findMarkerByGuid(resolver, groupSet, markerId);
        if (existing == null) {
            return;
        }
        final String subjectId = identity + ":parameter-controller:" + markerId;
        authoringRuntime
                .authoringWriter()
                .apply(EditorAuthoringWrite.of(REMOVE_OPERATION_ID, REMOVE_ACTION_NAME)
                        .subject(subjectId)
                        .refusalLabel(REMOVE_REFUSAL_LABEL)
                        .admit((edit, transactionLabel) -> {
                            removeMarkerAndAttrs(resolver, edit, track, groupSet, existing, transactionLabel);
                            refreshCalcOrderAndAdmitUndo(resolver, edit, scene, transactionLabel);
                        })
                        .mutate(() -> {})
                        .verifyApplied(() -> findMarkerByGuid(resolver, groupSet, markerId) == null)
                        .refresh(PhysicsAuthoringRuntime.PHYSICS_REFRESH_REQUIREMENTS)
                        .afterCommit(() -> authoringRuntime.notifyCommitted(subjectId, REMOVE_ACTION_NAME))
                        .build());
        modelGuard.requireCurrent(identity, model);
    }

    void importJson(
            final EditorModelGuard modelGuard,
            final PhysicsAuthoringRuntime authoringRuntime,
            final String identity,
            final Object modelSource,
            final Object model,
            final String json) {
        validateImportJsonArgs(json, authoringRuntime);
        EditorHostThread.dispatch(IMPORT_WRITE_LABEL, () -> {
            modelGuard.requireCurrent(identity, model);
            final Object track = requireModelTrack(resolver, modelSource);
            importJsonOnEdt(resolver, modelGuard, authoringRuntime, identity, track, model, json);
            return null;
        });
    }

    void importJsonForTrack(
            final EditorModelGuard modelGuard,
            final PhysicsAuthoringRuntime authoringRuntime,
            final String identity,
            final Object track,
            final Object model,
            final String json) {
        Objects.requireNonNull(track, "track");
        validateImportJsonArgs(json, authoringRuntime);
        EditorHostThread.dispatch(IMPORT_WRITE_LABEL, () -> {
            modelGuard.requireCurrent(identity, model);
            importJsonOnEdt(resolver, modelGuard, authoringRuntime, identity, track, model, json);
            return null;
        });
    }

    private void validateImportJsonArgs(final String json, final PhysicsAuthoringRuntime authoringRuntime) {
        Objects.requireNonNull(json, "json");
        if (json.isBlank()) {
            throw new IllegalArgumentException("Parameter controller JSON must not be blank.");
        }
        if (authoringRuntime == null) {
            throw new UnsupportedOperationException(
                    "Parameter Controller authoring requires a verified authoring transaction runtime.");
        }
    }

    private void importJsonOnEdt(
            final VerifiedMemberResolver resolver,
            final EditorModelGuard modelGuard,
            final PhysicsAuthoringRuntime authoringRuntime,
            final String identity,
            final Object track,
            final Object model,
            final String json) {
        final Object groupSet = requireGroupSet(resolver, track);
        final Object companion = handles().paramCtrlJsonSerializerCompanion().readStatic();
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
                        .verifyApplied(() ->
                                verifyImportApplied(resolver, groupSet, beforeMarkerSignatures, json, undoReturned[0]))
                        .refresh(PhysicsAuthoringRuntime.PHYSICS_REFRESH_REQUIREMENTS)
                        .afterCommit(() -> authoringRuntime.notifyCommitted(subjectId, IMPORT_ACTION_NAME))
                        .build());
        modelGuard.requireCurrent(identity, model);
    }

    private List<String> markerSignatures(final VerifiedMemberResolver resolver, final Object groupSet) {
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

    private boolean verifyImportApplied(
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

    String convertToLineController(
            final EditorModelGuard modelGuard,
            final PhysicsAuthoringRuntime authoringRuntime,
            final String identity,
            final Object modelSource,
            final Object model,
            final String startControllerGuid,
            final String endControllerGuid) {
        validateConvertToLineArgs(startControllerGuid, endControllerGuid, authoringRuntime);
        return EditorHostThread.dispatch(CONVERT_LINE_WRITE_LABEL, () -> {
            modelGuard.requireCurrent(identity, model);
            final SceneAndTrack st = requireModelSceneAndTrack(resolver, modelSource);
            return convertToLineControllerOnEdt(
                    resolver,
                    modelGuard,
                    authoringRuntime,
                    identity,
                    st.scene(),
                    st.track(),
                    model,
                    startControllerGuid,
                    endControllerGuid);
        });
    }

    String convertToLineControllerForTrack(
            final EditorModelGuard modelGuard,
            final PhysicsAuthoringRuntime authoringRuntime,
            final String identity,
            final Object scene,
            final Object track,
            final Object model,
            final String startControllerGuid,
            final String endControllerGuid) {
        Objects.requireNonNull(scene, "scene");
        Objects.requireNonNull(track, "track");
        validateConvertToLineArgs(startControllerGuid, endControllerGuid, authoringRuntime);
        return EditorHostThread.dispatch(CONVERT_LINE_WRITE_LABEL, () -> {
            modelGuard.requireCurrent(identity, model);
            return convertToLineControllerOnEdt(
                    resolver,
                    modelGuard,
                    authoringRuntime,
                    identity,
                    scene,
                    track,
                    model,
                    startControllerGuid,
                    endControllerGuid);
        });
    }

    private void validateConvertToLineArgs(
            final String startControllerGuid,
            final String endControllerGuid,
            final PhysicsAuthoringRuntime authoringRuntime) {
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
    }

    private String convertToLineControllerOnEdt(
            final VerifiedMemberResolver resolver,
            final EditorModelGuard modelGuard,
            final PhysicsAuthoringRuntime authoringRuntime,
            final String identity,
            final Object scene,
            final Object track,
            final Object model,
            final String startControllerGuid,
            final String endControllerGuid) {
        final Object groupSet = requireGroupSet(resolver, track);
        final Object startMarker = findMarkerByGuid(resolver, groupSet, startControllerGuid);
        if (startMarker == null) {
            throw new NoSuchElementException("Start parameter controller marker not found: " + startControllerGuid);
        }
        final Object endMarker = findMarkerByGuid(resolver, groupSet, endControllerGuid);
        if (endMarker == null) {
            throw new NoSuchElementException("End parameter controller marker not found: " + endControllerGuid);
        }
        if (!handles().paramCtrlSingleMarkerClass().isInstance(startMarker)
                || !handles().paramCtrlSingleMarkerClass().isInstance(endMarker)) {
            throw new IllegalArgumentException(
                    "Converting to a line controller requires two SINGLE_POINT controllers.");
        }
        final Object trackGuid = handles().paramCtrlMarkerTrackGuid().invoke(startMarker);
        final Object startPointGuid = handles().paramCtrlSingleMarkerPointGuid().invoke(startMarker);
        final Object endPointGuid = handles().paramCtrlSingleMarkerPointGuid().invoke(endMarker);
        final Object startPoint = startPointGuid == null
                ? null
                : handles().paramCtrlGroupSetPoint().invoke(groupSet, startPointGuid);
        final Object endPoint =
                endPointGuid == null ? null : handles().paramCtrlGroupSetPoint().invoke(groupSet, endPointGuid);
        if (startPoint == null || endPoint == null) {
            throw new IllegalStateException(
                    "Unable to resolve native start/end controller points for line conversion.");
        }
        final String name = stringOrEmpty(handles().paramCtrlMarkerName().invoke(startMarker));
        final boolean standAlone =
                Boolean.TRUE.equals(handles().paramCtrlMarkerStandAlone().invoke(startMarker));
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
                            removeMarkerAndAttrs(resolver, edit, track, groupSet, startMarker, transactionLabel);
                            removeMarkerAndAttrs(resolver, edit, track, groupSet, endMarker, transactionLabel);
                            addMarkerAndAttrs(resolver, edit, track, groupSet, lineMarker, transactionLabel);
                            admitUndoIfPresent(
                                    resolver,
                                    edit,
                                    handles()
                                            .paramCtrlMarkerSetStandAlone()
                                            .invoke(lineMarker, Boolean.valueOf(standAlone)),
                                    transactionLabel);
                            reconcileControlParameters(resolver, edit, lineMarker, desiredParams, transactionLabel);
                            refreshCalcOrderAndAdmitUndo(resolver, edit, scene, transactionLabel);
                            createdGuid[0] = guidValue(
                                    resolver, handles().paramCtrlMarkerGuid().invoke(lineMarker));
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
    }

    List<String> splitLineController(
            final EditorModelGuard modelGuard,
            final PhysicsAuthoringRuntime authoringRuntime,
            final String identity,
            final Object modelSource,
            final Object model,
            final String lineControllerGuid) {
        validateLineControllerGuidArgs(lineControllerGuid, authoringRuntime);
        return EditorHostThread.dispatch(SPLIT_LINE_WRITE_LABEL, () -> {
            modelGuard.requireCurrent(identity, model);
            final SceneAndTrack st = requireModelSceneAndTrack(resolver, modelSource);
            return splitLineControllerOnEdt(
                    resolver,
                    modelGuard,
                    authoringRuntime,
                    identity,
                    st.scene(),
                    st.track(),
                    model,
                    lineControllerGuid);
        });
    }

    List<String> splitLineControllerForTrack(
            final EditorModelGuard modelGuard,
            final PhysicsAuthoringRuntime authoringRuntime,
            final String identity,
            final Object scene,
            final Object track,
            final Object model,
            final String lineControllerGuid) {
        Objects.requireNonNull(scene, "scene");
        Objects.requireNonNull(track, "track");
        validateLineControllerGuidArgs(lineControllerGuid, authoringRuntime);
        return EditorHostThread.dispatch(SPLIT_LINE_WRITE_LABEL, () -> {
            modelGuard.requireCurrent(identity, model);
            return splitLineControllerOnEdt(
                    resolver, modelGuard, authoringRuntime, identity, scene, track, model, lineControllerGuid);
        });
    }

    private void validateLineControllerGuidArgs(
            final String lineControllerGuid, final PhysicsAuthoringRuntime authoringRuntime) {
        Objects.requireNonNull(lineControllerGuid, "lineControllerGuid");
        if (lineControllerGuid.isBlank()) {
            throw new IllegalArgumentException("lineControllerGuid must not be blank.");
        }
        if (authoringRuntime == null) {
            throw new UnsupportedOperationException(
                    "Parameter Controller authoring requires a verified authoring transaction runtime.");
        }
    }

    private List<String> splitLineControllerOnEdt(
            final VerifiedMemberResolver resolver,
            final EditorModelGuard modelGuard,
            final PhysicsAuthoringRuntime authoringRuntime,
            final String identity,
            final Object scene,
            final Object track,
            final Object model,
            final String lineControllerGuid) {
        final Object groupSet = requireGroupSet(resolver, track);
        final Object lineMarker = findMarkerByGuid(resolver, groupSet, lineControllerGuid);
        if (lineMarker == null) {
            throw new NoSuchElementException("Line parameter controller marker not found: " + lineControllerGuid);
        }
        if (!handles().paramCtrlLineMarkerClass().isInstance(lineMarker)) {
            throw new IllegalArgumentException(
                    "Splitting requires a DIRECTION (line) parameter controller: " + lineControllerGuid);
        }
        final Object trackGuid = handles().paramCtrlMarkerTrackGuid().invoke(lineMarker);
        final Object startPointGuid =
                handles().paramCtrlLineMarkerStartPointGuid().invoke(lineMarker);
        final Object endPointGuid = handles().paramCtrlLineMarkerEndPointGuid().invoke(lineMarker);
        final Object startPoint = startPointGuid == null
                ? null
                : handles().paramCtrlGroupSetPoint().invoke(groupSet, startPointGuid);
        final Object endPoint =
                endPointGuid == null ? null : handles().paramCtrlGroupSetPoint().invoke(groupSet, endPointGuid);
        if (startPoint == null || endPoint == null) {
            throw new IllegalStateException("Unable to resolve native start/end points for line controller split.");
        }
        final String baseName = stringOrEmpty(handles().paramCtrlMarkerName().invoke(lineMarker));
        final boolean standAlone =
                Boolean.TRUE.equals(handles().paramCtrlMarkerStandAlone().invoke(lineMarker));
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
                            removeMarkerAndAttrs(resolver, edit, track, groupSet, lineMarker, transactionLabel);
                            addMarkerAndAttrs(resolver, edit, track, groupSet, startSingle, transactionLabel);
                            addMarkerAndAttrs(resolver, edit, track, groupSet, endSingle, transactionLabel);
                            admitUndoIfPresent(
                                    resolver,
                                    edit,
                                    handles()
                                            .paramCtrlMarkerSetStandAlone()
                                            .invoke(startSingle, Boolean.valueOf(standAlone)),
                                    transactionLabel);
                            reconcileControlParameters(resolver, edit, startSingle, controlParams, transactionLabel);
                            refreshCalcOrderAndAdmitUndo(resolver, edit, scene, transactionLabel);
                            createdGuids[0] = guidValue(
                                    resolver, handles().paramCtrlMarkerGuid().invoke(startSingle));
                            createdGuids[1] = guidValue(
                                    resolver, handles().paramCtrlMarkerGuid().invoke(endSingle));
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
    }

    String reverseLineControllerDirection(
            final EditorModelGuard modelGuard,
            final PhysicsAuthoringRuntime authoringRuntime,
            final String identity,
            final Object modelSource,
            final Object model,
            final String lineControllerGuid) {
        validateLineControllerGuidArgs(lineControllerGuid, authoringRuntime);
        return EditorHostThread.dispatch(REVERSE_LINE_WRITE_LABEL, () -> {
            modelGuard.requireCurrent(identity, model);
            final SceneAndTrack st = requireModelSceneAndTrack(resolver, modelSource);
            return reverseLineControllerDirectionOnEdt(
                    resolver,
                    modelGuard,
                    authoringRuntime,
                    identity,
                    st.scene(),
                    st.track(),
                    model,
                    lineControllerGuid);
        });
    }

    String reverseLineControllerDirectionForTrack(
            final EditorModelGuard modelGuard,
            final PhysicsAuthoringRuntime authoringRuntime,
            final String identity,
            final Object scene,
            final Object track,
            final Object model,
            final String lineControllerGuid) {
        Objects.requireNonNull(scene, "scene");
        Objects.requireNonNull(track, "track");
        validateLineControllerGuidArgs(lineControllerGuid, authoringRuntime);
        return EditorHostThread.dispatch(REVERSE_LINE_WRITE_LABEL, () -> {
            modelGuard.requireCurrent(identity, model);
            return reverseLineControllerDirectionOnEdt(
                    resolver, modelGuard, authoringRuntime, identity, scene, track, model, lineControllerGuid);
        });
    }

    private String reverseLineControllerDirectionOnEdt(
            final VerifiedMemberResolver resolver,
            final EditorModelGuard modelGuard,
            final PhysicsAuthoringRuntime authoringRuntime,
            final String identity,
            final Object scene,
            final Object track,
            final Object model,
            final String lineControllerGuid) {
        final Object groupSet = requireGroupSet(resolver, track);
        final Object lineMarker = findMarkerByGuid(resolver, groupSet, lineControllerGuid);
        if (lineMarker == null) {
            throw new NoSuchElementException("Line parameter controller marker not found: " + lineControllerGuid);
        }
        if (!handles().paramCtrlLineMarkerClass().isInstance(lineMarker)) {
            throw new IllegalArgumentException(
                    "Reversing direction requires a DIRECTION (line) parameter controller: " + lineControllerGuid);
        }
        final Object trackGuid = handles().paramCtrlMarkerTrackGuid().invoke(lineMarker);
        final Object startPointGuid =
                handles().paramCtrlLineMarkerStartPointGuid().invoke(lineMarker);
        final Object endPointGuid = handles().paramCtrlLineMarkerEndPointGuid().invoke(lineMarker);
        final Object startPoint = startPointGuid == null
                ? null
                : handles().paramCtrlGroupSetPoint().invoke(groupSet, startPointGuid);
        final Object endPoint =
                endPointGuid == null ? null : handles().paramCtrlGroupSetPoint().invoke(groupSet, endPointGuid);
        if (startPoint == null || endPoint == null) {
            throw new IllegalStateException("Unable to resolve native start/end points for line direction reversal.");
        }
        final String name = stringOrEmpty(handles().paramCtrlMarkerName().invoke(lineMarker));
        final boolean standAlone =
                Boolean.TRUE.equals(handles().paramCtrlMarkerStandAlone().invoke(lineMarker));
        final List<ParameterId> controlParams = readControlParamIds(resolver, lineMarker);
        final Optional<Color> pointColor = readPointColor(resolver, lineMarker);
        final boolean canSelectLock = supportsSelectLock(resolver);
        final Boolean selectLock = canSelectLock
                ? Boolean.valueOf(Boolean.TRUE.equals(
                        handles().paramCtrlMarkerSelectLock().invoke(lineMarker)))
                : null;
        final Map<String, Double> weights = readGroupWeights(resolver, track);
        final Object existingAssessor =
                handles().paramCtrlMarkerTargetAssessor().invoke(lineMarker);
        final ParameterControllerTargetTracking existingTracking =
                readTargetTracking(resolver, existingAssessor, resolveMarkerWeight(weights, lineControllerGuid));
        final Object targetMarker = existingTracking == null
                ? null
                : findTargetMarkerInSceneOrNull(
                        resolver,
                        scene,
                        track,
                        existingTracking.targetControllerGuid(),
                        existingTracking.targetTrackGuid());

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
                            removeMarkerAndAttrs(resolver, edit, track, groupSet, lineMarker, transactionLabel);
                            addMarkerAndAttrs(resolver, edit, track, groupSet, reversed, transactionLabel);
                            admitUndoIfPresent(
                                    resolver,
                                    edit,
                                    handles()
                                            .paramCtrlMarkerSetStandAlone()
                                            .invoke(reversed, Boolean.valueOf(standAlone)),
                                    transactionLabel);
                            reconcileControlParameters(resolver, edit, reversed, controlParams, transactionLabel);
                            if (pointColor.isPresent()) {
                                applyPointColor(
                                        resolver,
                                        edit,
                                        authoringRuntime,
                                        reversed,
                                        pointColor.get(),
                                        false,
                                        transactionLabel);
                            }
                            if (selectLock != null) {
                                handles().paramCtrlMarkerSetSelectLock().invoke(reversed, selectLock);
                            }
                            final String newGuid = guidValue(
                                    resolver, handles().paramCtrlMarkerGuid().invoke(reversed));
                            if (targetMarker != null && existingTracking != null) {
                                final Object assessor =
                                        buildTargetAssessor(resolver, reversed, targetMarker, existingTracking);
                                admitUndoIfPresent(
                                        resolver,
                                        edit,
                                        handles()
                                                .paramCtrlMarkerSetTargetAssessor()
                                                .invoke(reversed, assessor),
                                        transactionLabel);
                                if (newGuid != null) {
                                    applyWeightAttribute(
                                            resolver,
                                            edit,
                                            track,
                                            newGuid,
                                            existingTracking.weight(),
                                            transactionLabel);
                                }
                            }
                            refreshCalcOrderAndAdmitUndo(resolver, edit, scene, transactionLabel);
                            reversedGuid[0] = newGuid;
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
    }

    List<ParameterControllers.CalculationOrderEntry> calculationOrder(final Object modelSource) {
        requireParameterControllerReadAuthorization(
                resolver,
                "Parameter Controllers calculation order read requires Cubism Editor 5.2+ verified selectors.");
        final SceneAndTrack st = findModelSceneAndTrack(resolver, modelSource);
        if (st == null) {
            return List.of();
        }
        return calculationOrderForScene(st.scene());
    }

    List<ParameterControllers.CalculationOrderEntry> calculationOrderForScene(final Object scene) {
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

    void setCalculationOrder(
            final EditorModelGuard modelGuard,
            final PhysicsAuthoringRuntime authoringRuntime,
            final String identity,
            final Object modelSource,
            final Object model,
            final List<ParameterControllers.CalculationOrderUpdate> order) {
        validateSetCalculationOrderArgs(order, authoringRuntime);
        EditorHostThread.dispatch(CALC_ORDER_WRITE_LABEL, () -> {
            modelGuard.requireCurrent(identity, model);
            final SceneAndTrack st = requireModelSceneAndTrack(resolver, modelSource);
            setCalculationOrderOnEdt(resolver, modelGuard, authoringRuntime, identity, st.scene(), model, order);
            return null;
        });
    }

    void setCalculationOrderForScene(
            final EditorModelGuard modelGuard,
            final PhysicsAuthoringRuntime authoringRuntime,
            final String identity,
            final Object scene,
            final Object model,
            final List<ParameterControllers.CalculationOrderUpdate> order) {
        Objects.requireNonNull(scene, "scene");
        validateSetCalculationOrderArgs(order, authoringRuntime);
        EditorHostThread.dispatch(CALC_ORDER_WRITE_LABEL, () -> {
            modelGuard.requireCurrent(identity, model);
            setCalculationOrderOnEdt(resolver, modelGuard, authoringRuntime, identity, scene, model, order);
            return null;
        });
    }

    private void validateSetCalculationOrderArgs(
            final List<ParameterControllers.CalculationOrderUpdate> order,
            final PhysicsAuthoringRuntime authoringRuntime) {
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
    }

    private void setCalculationOrderOnEdt(
            final VerifiedMemberResolver resolver,
            final EditorModelGuard modelGuard,
            final PhysicsAuthoringRuntime authoringRuntime,
            final String identity,
            final Object scene,
            final Object model,
            final List<ParameterControllers.CalculationOrderUpdate> order) {
        final Object calcOrderSet = handles().sceneSourceParamCtrlCalcOrderSet().invoke(scene);
        if (calcOrderSet == null) {
            throw new IllegalStateException("Editor ParamCtrlCalculationOrderSet is unavailable on the scene.");
        }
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

        final String subjectId = identity + ":parameter-controller:calculation-order";
        authoringRuntime
                .authoringWriter()
                .apply(EditorAuthoringWrite.of(CALC_ORDER_OPERATION_ID, CALC_ORDER_ACTION_NAME)
                        .subject(subjectId)
                        .refusalLabel(CALC_ORDER_REFUSAL_LABEL)
                        .admit((edit, transactionLabel) -> {
                            final Object undo =
                                    handles().paramCtrlCalcOrderSetUndo().invoke(calcOrderSet);
                            admitUndoIfPresent(resolver, edit, undo, transactionLabel);
                            for (final ParameterControllers.CalculationOrderUpdate update : order) {
                                final Object info = byHeadGuid.get(update.headControllerGuid());
                                handles()
                                        .paramCtrlCalcGroupInfoSetEnabled()
                                        .invoke(info, Boolean.valueOf(update.enabled()));
                            }
                            final Object nativeList = resolver.construct(ALIAS_C_ARRAY_LIST_CREATE, reordered);
                            handles().paramCtrlCalcOrderSetSetList().invoke(calcOrderSet, nativeList);
                        })
                        .mutate(() -> {})
                        .verifyApplied(() -> {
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
                        })
                        .refresh(PhysicsAuthoringRuntime.PHYSICS_REFRESH_REQUIREMENTS)
                        .afterCommit(() -> authoringRuntime.notifyCommitted(subjectId, CALC_ORDER_ACTION_NAME))
                        .build());
        modelGuard.requireCurrent(identity, model);
    }

    ParameterControllers.PreviewBakeResult previewBake(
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

    ParameterControllers.PreviewBakeResult previewBakeForScene(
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

    private ParameterControllers.PreviewBakeResult previewBakeOnEdt(
            final VerifiedMemberResolver resolver,
            final EditorModelGuard modelGuard,
            final PhysicsAuthoringRuntime authoringRuntime,
            final String identity,
            final Object scene,
            final Object model) {
        final Object bakeUtils = handles().paramCtrlBakeUtilsInstance().readStatic();
        if (bakeUtils == null) {
            throw new IllegalStateException("Editor ParamCtrlBakeUtils instance is unavailable.");
        }
        final AnimationBakingBridge.SessionToken sessionToken =
                AnimationBakingBridge.enterBakeSession(scene, AnimationBakingBridge.BakeKind.SCENE_BAKE);
        final ParameterControllers.PreviewBakeResult result;
        try {
            final Object rawCalcGroups =
                    handles().paramCtrlBakeUtilsBakeGroups().invoke(bakeUtils, scene);
            final List<Object> groups = new ArrayList<>();
            final List<String> headGuids = new ArrayList<>();
            if (rawCalcGroups instanceof List<?> calcGroups) {
                for (final Object info : calcGroups) {
                    if (info == null) continue;
                    final Object group =
                            handles().paramCtrlCalcGroupInfoGroupFromScene().invoke(info, scene);
                    if (group == null) continue;
                    groups.add(group);
                    final String headGuid = guidValue(
                            resolver, handles().paramCtrlGroupHeadGuid().invoke(group));
                    if (headGuid != null) {
                        headGuids.add(headGuid);
                    }
                }
            }
            final Object rawResult =
                    handles().paramCtrlBakeUtilsPreviewBake().invoke(bakeUtils, scene, groups, Boolean.TRUE);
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

    private void removeMarkerAndAttrs(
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

    private void addMarkerAndAttrs(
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

    private void refreshCalcOrderAndAdmitUndo(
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

    private List<ParameterControllers.CalculationOrderEntry> readCalculationOrderEntries(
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

    private Object invokeHeadlessImport(
            final VerifiedMemberResolver resolver, final Object companion, final Object groupSet, final String json) {
        final String descriptor =
                resolver.verifiedSelector(ALIAS_PC_JSON_IMPORT).descriptor();
        if (descriptor != null && descriptor.contains("Ljava/io/File;")) {
            Path tempFile = null;
            try {
                tempFile = Files.createTempFile("turboism-paramctrl-", ".paramctrl3.json");
                Files.writeString(tempFile, json, StandardCharsets.UTF_8);
                return handles().paramCtrlJsonSerializerImport().invoke(companion, groupSet, tempFile.toFile(), null);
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
        return handles().paramCtrlJsonSerializerImport().invoke(companion, groupSet, json);
    }

    private boolean supportsSelectLock(final VerifiedMemberResolver resolver) {
        return resolver.authorizesFeature(
                EditorParameterControllerSelectLockSelectorContract.ADAPTER_SLICE_ID,
                EditorParameterControllerSelectLockSelectorContract.CAPABILITY_ID,
                EditorParameterControllerSelectLockSelectorContract.REQUIRED_ALIASES);
    }

    private ParameterControllerKind markerKind(final VerifiedMemberResolver resolver, final Object marker) {
        if (handles().paramCtrlLineMarkerClass().isInstance(marker)) {
            return ParameterControllerKind.DIRECTION;
        }
        if (handles().paramCtrlSingleMarkerClass().isInstance(marker)) {
            return ParameterControllerKind.SINGLE_POINT;
        }
        throw new IllegalArgumentException("Unsupported Parameter Controller marker subtype.");
    }

    private ParameterControllerAssessorMode resolveAssessorMode(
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

    private ParameterControllerTargetTracking readTargetTracking(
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

    private Optional<Color> readPointColor(final VerifiedMemberResolver resolver, final Object marker) {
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

    private void applyPointColor(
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

    private Object buildTargetAssessor(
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
                handles()
                        .paramCtrlAimAssessorSetEnablePreStartContact()
                        .invoke(assessor, Boolean.valueOf(tracking.enablePreStartContact()));
                handles()
                        .paramCtrlAimAssessorSetEnablePostEndContact()
                        .invoke(assessor, Boolean.valueOf(tracking.enablePostEndContact()));
                yield assessor;
            }
            case AREA_POSITION -> {
                final Object assessor = resolver.construct(ALIAS_PC_AREA_ASSESSOR_CREATE, ownerMarker, targetMarker);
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

    private List<Object> collectParamCtrlTracksInScene(
            final VerifiedMemberResolver resolver, final Object scene, final Object currentTrack) {
        final List<Object> tracks = new ArrayList<>();
        if (currentTrack != null) {
            tracks.add(currentTrack);
        }
        if (scene != null
                && resolver.authorizesFeature(
                        EditorParameterControllerTimelineSelectorContract.ADAPTER_SLICE_ID,
                        EditorParameterControllerTimelineSelectorContract.CAPABILITY_ID,
                        EditorParameterControllerTimelineSelectorContract.REQUIRED_ALIASES)
                && handles().paramCtrlTrackProviderClass().isInstance(scene)) {
            final Object rawTracks = handles().paramCtrlTrackProviderAllTracks().invoke(scene);
            if (rawTracks instanceof List<?> providedTracks) {
                for (final Object candidate : providedTracks) {
                    if (candidate != null && !containsByIdentity(tracks, candidate)) {
                        tracks.add(candidate);
                    }
                }
                return tracks;
            }
        }
        final Object rootTrack =
                scene == null ? null : handles().sceneSourceRootTrack().invoke(scene);
        collectParamCtrlTracksRecursive(resolver, rootTrack, tracks);
        return tracks;
    }

    private void collectParamCtrlTracksRecursive(
            final VerifiedMemberResolver resolver, final Object node, final List<Object> out) {
        if (node == null) {
            return;
        }
        if (handles().paramCtrlTrackSourceClass().isInstance(node) && !containsByIdentity(out, node)) {
            out.add(node);
        }
        if (handles().trackGroupClass().isInstance(node)) {
            final Object rawChildren = handles().trackGroupChildren().invoke(node);
            if (rawChildren instanceof List<?> children) {
                for (final Object child : children) {
                    collectParamCtrlTracksRecursive(resolver, child, out);
                }
            }
        }
    }

    private boolean containsByIdentity(final List<Object> list, final Object candidate) {
        for (final Object existing : list) {
            if (existing == candidate) {
                return true;
            }
        }
        return false;
    }

    private Object resolveTargetMarkerInScene(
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

    private Object findTargetMarkerInSceneOrNull(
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

    private void reconcileControlParameters(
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
                final Object undo =
                        handles().paramCtrlMarkerAddOrRemoveControlParam().invoke(marker, nativeId, Boolean.FALSE);
                admitUndoIfPresent(resolver, edit, undo, transactionLabel);
            }
        }
        for (final ParameterId id : desired) {
            if (!currentIds.contains(id.value())) {
                final Object nativeId = resolver.construct(ALIAS_PARAMETER_ID_CREATE, id.value());
                final Object undo =
                        handles().paramCtrlMarkerAddOrRemoveControlParam().invoke(marker, nativeId, Boolean.TRUE);
                admitUndoIfPresent(resolver, edit, undo, transactionLabel);
            }
        }
    }

    private void applyWeightAttribute(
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
                final Object attrUndo = resolver.construct(ALIAS_SIMPLE_UNDO_CREATE, transactionLabel, attr, null);
                admitUndoIfPresent(resolver, edit, attrUndo, transactionLabel);
                handles().attrSetValueAuto().invoke(attr, 0, Double.valueOf(weight));
                return;
            }
        }
    }

    private Map<String, Double> readGroupWeights(final VerifiedMemberResolver resolver, final Object track) {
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

    private float resolveMarkerWeight(final Map<String, Double> weights, final String markerGuid) {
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

    private List<?> asAttributeList(final Object rawAttrs) {
        if (rawAttrs instanceof Object[] array) {
            return Arrays.asList(array);
        }
        if (rawAttrs instanceof List<?> list) {
            return list;
        }
        return List.of();
    }

    private Object requireModelTrack(final VerifiedMemberResolver resolver, final Object modelSource) {
        return requireModelSceneAndTrack(resolver, modelSource).track();
    }

    private SceneAndTrack requireModelSceneAndTrack(final VerifiedMemberResolver resolver, final Object modelSource) {
        final SceneAndTrack st = findModelSceneAndTrack(resolver, modelSource);
        if (st == null) {
            throw new IllegalStateException(
                    "No open animation scene track is bound to the active model for Parameter Controllers.");
        }
        return st;
    }

    private Object requireGroupSet(final VerifiedMemberResolver resolver, final Object track) {
        final Object groupSet = handles().paramCtrlTrackSourceGroupSet().invoke(track);
        if (groupSet == null || !handles().paramCtrlGroupSetClass().isInstance(groupSet)) {
            throw new IllegalStateException("Editor ParamCtrlGroupSet is unavailable on the model track.");
        }
        return groupSet;
    }

    private Object findModelTrack(final VerifiedMemberResolver resolver, final Object modelSource) {
        final SceneAndTrack st = findModelSceneAndTrack(resolver, modelSource);
        return st == null ? null : st.track();
    }

    private SceneAndTrack findModelSceneAndTrack(final VerifiedMemberResolver resolver, final Object modelSource) {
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

    private record SceneAndTrack(Object scene, Object track) {}

    private Object findMatchingTrack(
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

    private Object findMarkerByGuid(
            final VerifiedMemberResolver resolver, final Object groupSet, final String markerGuid) {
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

    private Object findPointByGuid(
            final VerifiedMemberResolver resolver, final Object groupSet, final String pointGuid) {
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

    private String findReferencingMarkerGuid(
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

    private ParameterControllerPoint projectPoint(final VerifiedMemberResolver resolver, final Object point) {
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

    private ParameterControllerTrianglePoint readTriangle(
            final VerifiedMemberResolver resolver, final Object rawTriangle) {
        final int pt1 = ((Number) handles().pointInTrianglePtIndex1().invoke(rawTriangle)).intValue();
        final double w1 = ((Number) handles().pointInTriangleWeight1().invoke(rawTriangle)).doubleValue();
        final int pt2 = ((Number) handles().pointInTrianglePtIndex2().invoke(rawTriangle)).intValue();
        final double w2 = ((Number) handles().pointInTriangleWeight2().invoke(rawTriangle)).doubleValue();
        final int pt3 = ((Number) handles().pointInTrianglePtIndex3().invoke(rawTriangle)).intValue();
        final double w3 = ((Number) handles().pointInTriangleWeight3().invoke(rawTriangle)).doubleValue();
        return new ParameterControllerTrianglePoint(pt1, w1, pt2, w2, pt3, w3);
    }

    private Point2 readPoint2(final VerifiedMemberResolver resolver, final Object vec2) {
        if (vec2 == null) {
            return null;
        }
        final float x = ((Number) handles().vector2X().invoke(vec2)).floatValue();
        final float y = ((Number) handles().vector2Y().invoke(vec2)).floatValue();
        return new Point2(x, y);
    }

    private Object createHostTriangle(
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

    private Object createHostPoint(final VerifiedMemberResolver resolver, final ParameterControllers.PointSpec spec) {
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

    private void applyPointSpecToHostPoint(
            final VerifiedMemberResolver resolver, final Object point, final ParameterControllers.PointSpec spec) {
        if (spec.kind() == ParameterControllerPointKind.ART_MESH) {
            final Object drawableIdObj = resolver.construct(ALIAS_DRAWABLE_ID_CREATE, spec.drawableId());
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

    private void requireMatchingPointKind(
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

    private void applyMarkerPointBindings(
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

    private boolean verifyPointMoved(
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

    private List<ParameterId> readControlParamIds(final VerifiedMemberResolver resolver, final Object marker) {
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

    private List<String> readPointGuids(final VerifiedMemberResolver resolver, final Object marker) {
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

    private void admitUndoIfPresent(
            final VerifiedMemberResolver resolver,
            final Object edit,
            final Object undo,
            final String transactionLabel) {
        if (undo != null) {
            EditorAuthoringWrite.requireUndoAccepted(
                    handles().undoAdd().invoke(edit, undo, Boolean.TRUE), transactionLabel);
        }
    }

    private String idValue(final VerifiedMemberResolver resolver, final Object idObject) {
        if (idObject == null) return null;
        final Object raw = handles().idValue().invoke(idObject);
        return raw instanceof String s && !s.isBlank() ? s : null;
    }

    private String guidValue(final VerifiedMemberResolver resolver, final Object guidObject) {
        if (guidObject == null) return null;
        final Object raw = handles().guidValue().invoke(guidObject);
        return raw instanceof String s && !s.isBlank() ? s : null;
    }

    private String stringOrEmpty(final Object raw) {
        return raw instanceof String s ? s : "";
    }

    private record MarkerRecord(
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
