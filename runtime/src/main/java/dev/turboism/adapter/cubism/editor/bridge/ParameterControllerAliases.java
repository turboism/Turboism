package dev.turboism.adapter.cubism.editor.bridge;

/** Verified selector aliases and authoring operation constants for {@link NativeParameterControllerBridge}. */
final class ParameterControllerAliases {

    private ParameterControllerAliases() {}

    static final String UPSERT_WRITE_LABEL = "Upsert Parameter Controller";
    static final String UPSERT_OPERATION_ID = "cubism.model.parameter-controller.upsert";
    static final String UPSERT_ACTION_NAME = "Turboism: Upsert Parameter Controller";
    static final String UPSERT_REFUSAL_LABEL = "ParameterControllers.upsertMarker";

    static final String REMOVE_WRITE_LABEL = "Remove Parameter Controller";
    static final String REMOVE_OPERATION_ID = "cubism.model.parameter-controller.remove";
    static final String REMOVE_ACTION_NAME = "Turboism: Remove Parameter Controller";
    static final String REMOVE_REFUSAL_LABEL = "ParameterControllers.removeMarker";

    static final String IMPORT_WRITE_LABEL = "Import Parameter Controllers JSON";
    static final String IMPORT_OPERATION_ID = "cubism.model.parameter-controller.import";
    static final String IMPORT_ACTION_NAME = "Turboism: Import Parameter Controllers";
    static final String IMPORT_REFUSAL_LABEL = "ParameterControllers.importJson";

    static final String CONVERT_LINE_WRITE_LABEL = "Convert Parameter Controllers to Line";
    static final String CONVERT_LINE_OPERATION_ID = "cubism.model.parameter-controller.convert-to-line";
    static final String CONVERT_LINE_ACTION_NAME = "Turboism: Convert to Line Parameter Controller";
    static final String CONVERT_LINE_REFUSAL_LABEL = "ParameterControllers.convertToLineController";

    static final String SPLIT_LINE_WRITE_LABEL = "Split Line Parameter Controller";
    static final String SPLIT_LINE_OPERATION_ID = "cubism.model.parameter-controller.split-line";
    static final String SPLIT_LINE_ACTION_NAME = "Turboism: Split Line Parameter Controller";
    static final String SPLIT_LINE_REFUSAL_LABEL = "ParameterControllers.splitLineController";

    static final String REVERSE_LINE_WRITE_LABEL = "Reverse Line Parameter Controller Direction";
    static final String REVERSE_LINE_OPERATION_ID = "cubism.model.parameter-controller.reverse-line-direction";
    static final String REVERSE_LINE_ACTION_NAME = "Turboism: Reverse Line Parameter Controller Direction";
    static final String REVERSE_LINE_REFUSAL_LABEL = "ParameterControllers.reverseLineControllerDirection";

    static final String CALC_ORDER_WRITE_LABEL = "Set Parameter Controller Calculation Order";
    static final String CALC_ORDER_OPERATION_ID = "cubism.model.parameter-controller.set-calculation-order";
    static final String CALC_ORDER_ACTION_NAME = "Turboism: Set Parameter Controller Calculation Order";
    static final String CALC_ORDER_REFUSAL_LABEL = "ParameterControllers.setCalculationOrder";

    static final String PREVIEW_BAKE_WRITE_LABEL = "Preview Bake Parameter Controllers";
    static final String PREVIEW_BAKE_ACTION_NAME = "Turboism: Preview Bake Parameter Controllers";

    static final String UPSERT_POINT_WRITE_LABEL = "Upsert Parameter Controller Point";
    static final String UPSERT_POINT_OPERATION_ID = "cubism.model.parameter-controller.upsert-point";
    static final String UPSERT_POINT_ACTION_NAME = "Turboism: Upsert Parameter Controller Point";
    static final String UPSERT_POINT_REFUSAL_LABEL = "ParameterControllers.upsertPoint";

    static final String MOVE_POINT_WRITE_LABEL = "Move Parameter Controller Point";
    static final String MOVE_POINT_OPERATION_ID = "cubism.model.parameter-controller.move-point";
    static final String MOVE_POINT_ACTION_NAME = "Turboism: Move Parameter Controller Point";
    static final String MOVE_POINT_REFUSAL_LABEL = "ParameterControllers.movePoint";

    static final String REMOVE_POINT_WRITE_LABEL = "Remove Parameter Controller Point";
    static final String REMOVE_POINT_OPERATION_ID = "cubism.model.parameter-controller.remove-point";
    static final String REMOVE_POINT_ACTION_NAME = "Turboism: Remove Parameter Controller Point";
    static final String REMOVE_POINT_REFUSAL_LABEL = "ParameterControllers.removePoint";

    static final String ALIAS_APP_INSTANCE = "cubism.editor-model.app-controller.instance";
    static final String ALIAS_CURRENT_PROJECT = "cubism.editor-model.app-controller.current-project";
    static final String ALIAS_PROJECT_CLASS = "cubism.editor-model.project.class";
    static final String ALIAS_PROJECT_CHILDREN = "cubism.editor-model.project.children";
    static final String ALIAS_ANIMATION_FILE_CLASS = "cubism.editor-model.animation-file-content.class";
    static final String ALIAS_ANIMATION_FILE_ANIMATION = "cubism.editor-model.animation-file-content.animation";
    static final String ALIAS_ANIMATION_SCENES = "cubism.editor-model.animation.scenes";
    static final String ALIAS_SCENE_ROOT_TRACK = "cubism.editor-model.scene-source.root-track";
    static final String ALIAS_TRACK_GROUP_CLASS = "cubism.editor-model.track-group.class";
    static final String ALIAS_TRACK_GROUP_CHILDREN = "cubism.editor-model.track-group.children";
    static final String ALIAS_TRACK_MODEL_CLASS = "cubism.editor-model.track-model.class";
    static final String ALIAS_TRACK_MODEL_MODEL = "cubism.editor-model.track-model.model";
    static final String ALIAS_TRACK_MODEL_RESOURCE_REF = "cubism.editor-model.track-model.resource-ref";
    static final String ALIAS_RESOURCE_FILE_SRC = "cubism.editor-model.resource-file.src-file";
    static final String ALIAS_FILE_CONTENT_FILE = "cubism.editor-model.file-content.file";
    static final String ALIAS_MODEL_SOURCE_GUID = "cubism.editor-model.model-source.guid";
    static final String ALIAS_GUID_VALUE = "cubism.editor-model.guid.value";
    static final String ALIAS_ID_VALUE = "cubism.editor-model.id.value";
    static final String ALIAS_PARAMETER_ID_CREATE = "cubism.editor-model.parameter-id.create";
    static final String ALIAS_SIMPLE_UNDO_CREATE = "cubism.editor-model.simple-undo.create";
    static final String ALIAS_UNDO_ADD = "cubism.editor-model.undo.add";

    static final String ALIAS_EFFECT_ATTRS = "cubism.editor-model.effect.attrs";
    static final String ALIAS_ATTR_ID = "cubism.editor-model.attr.id";
    static final String ALIAS_ATTR_VALUE = "cubism.editor-model.attr.value";
    static final String ALIAS_ATTR_SET_VALUE_AUTO = "cubism.editor-model.attr.set-value-auto";

    static final String ALIAS_PC_TRACK_CLASS = "cubism.editor-model.param-ctrl-track-source.class";
    static final String ALIAS_PC_TRACK_GROUP_SET = "cubism.editor-model.param-ctrl-track-source.group-set";
    static final String ALIAS_PC_TRACK_GROUP_EFFECT = "cubism.editor-model.param-ctrl-track-source.group-effect";
    static final String ALIAS_PC_TRACK_OR_ADD_EFFECT =
            "cubism.editor-model.param-ctrl-track-source.or-add-group-effect";
    static final String ALIAS_PC_GROUP_SET_CLASS = "cubism.editor-model.param-ctrl-group-set.class";
    static final String ALIAS_PC_GROUP_SET_MARKERS = "cubism.editor-model.param-ctrl-group-set.markers";
    static final String ALIAS_PC_GROUP_SET_ADD_MARKER = "cubism.editor-model.param-ctrl-group-set.add-marker";
    static final String ALIAS_PC_GROUP_SET_REMOVE_MARKER = "cubism.editor-model.param-ctrl-group-set.remove-marker";

    static final String ALIAS_PC_MARKER_CLASS = "cubism.editor-model.param-ctrl-marker.class";
    static final String ALIAS_PC_MARKER_GUID = "cubism.editor-model.param-ctrl-marker.guid";
    static final String ALIAS_PC_MARKER_NAME = "cubism.editor-model.param-ctrl-marker.name";
    static final String ALIAS_PC_MARKER_SET_NAME = "cubism.editor-model.param-ctrl-marker.set-name";
    static final String ALIAS_PC_MARKER_STAND_ALONE = "cubism.editor-model.param-ctrl-marker.stand-alone";
    static final String ALIAS_PC_MARKER_SET_STAND_ALONE = "cubism.editor-model.param-ctrl-marker.set-stand-alone";
    static final String ALIAS_PC_MARKER_CONTROL_PARAMS = "cubism.editor-model.param-ctrl-marker.control-param-ids";
    static final String ALIAS_PC_MARKER_ADD_REMOVE_PARAM =
            "cubism.editor-model.param-ctrl-marker.add-or-remove-control-param";
    static final String ALIAS_PC_MARKER_POINT_GUIDS = "cubism.editor-model.param-ctrl-marker.point-guids";
    static final String ALIAS_PC_MARKER_ASSESSOR = "cubism.editor-model.param-ctrl-marker.target-assessor";
    static final String ALIAS_PC_MARKER_SET_ASSESSOR = "cubism.editor-model.param-ctrl-marker.set-target-assessor";
    static final String ALIAS_PC_MARKER_POINT_COLOR = "cubism.editor-model.param-ctrl-marker.point-color";
    static final String ALIAS_PC_MARKER_SELECT_LOCK = "cubism.editor-model.param-ctrl-marker.select-lock";
    static final String ALIAS_PC_MARKER_SET_SELECT_LOCK = "cubism.editor-model.param-ctrl-marker.set-select-lock";

    static final String ALIAS_FLOAT_COLOR_RED = "cubism.editor-model.float-color.red";
    static final String ALIAS_FLOAT_COLOR_GREEN = "cubism.editor-model.float-color.green";
    static final String ALIAS_FLOAT_COLOR_BLUE = "cubism.editor-model.float-color.blue";
    static final String ALIAS_FLOAT_COLOR_ALPHA = "cubism.editor-model.float-color.alpha";
    static final String ALIAS_FLOAT_COLOR_SET_RED = "cubism.editor-model.float-color.set-red";
    static final String ALIAS_FLOAT_COLOR_SET_GREEN = "cubism.editor-model.float-color.set-green";
    static final String ALIAS_FLOAT_COLOR_SET_BLUE = "cubism.editor-model.float-color.set-blue";
    static final String ALIAS_FLOAT_COLOR_SET_ALPHA = "cubism.editor-model.float-color.set-alpha";

    static final String ALIAS_PC_SINGLE_CLASS = "cubism.editor-model.param-ctrl-single-marker.class";
    static final String ALIAS_PC_SINGLE_CREATE = "cubism.editor-model.param-ctrl-single-marker.create";
    static final String ALIAS_PC_LINE_CLASS = "cubism.editor-model.param-ctrl-line-marker.class";
    static final String ALIAS_PC_LINE_CREATE = "cubism.editor-model.param-ctrl-line-marker.create";
    static final String ALIAS_PC_ASSESSOR_TARGET_GUID =
            "cubism.editor-model.param-ctrl-target-assessor.target-marker-guid";
    static final String ALIAS_PC_ASSESSOR_TARGET_TRACK_GUID =
            "cubism.editor-model.param-ctrl-target-assessor.target-track-guid";
    static final String ALIAS_PC_SINGLE_ASSESSOR_CLASS = "cubism.editor-model.param-ctrl-single-assessor.class";
    static final String ALIAS_PC_SINGLE_ASSESSOR_CREATE = "cubism.editor-model.param-ctrl-single-assessor.create";
    static final String ALIAS_PC_DIRECTION_ASSESSOR_CLASS = "cubism.editor-model.param-ctrl-direction-assessor.class";
    static final String ALIAS_PC_DIRECTION_ASSESSOR_CREATE = "cubism.editor-model.param-ctrl-direction-assessor.create";
    static final String ALIAS_PC_AIM_ASSESSOR_CLASS = "cubism.editor-model.param-ctrl-aim-assessor.class";
    static final String ALIAS_PC_AIM_ASSESSOR_CREATE = "cubism.editor-model.param-ctrl-aim-assessor.create";
    static final String ALIAS_PC_AIM_ASSESSOR_PRE_START =
            "cubism.editor-model.param-ctrl-aim-assessor.enable-pre-start-contact";
    static final String ALIAS_PC_AIM_ASSESSOR_SET_PRE_START =
            "cubism.editor-model.param-ctrl-aim-assessor.set-enable-pre-start-contact";
    static final String ALIAS_PC_AIM_ASSESSOR_POST_END =
            "cubism.editor-model.param-ctrl-aim-assessor.enable-post-end-contact";
    static final String ALIAS_PC_AIM_ASSESSOR_SET_POST_END =
            "cubism.editor-model.param-ctrl-aim-assessor.set-enable-post-end-contact";
    static final String ALIAS_PC_AREA_ASSESSOR_CLASS = "cubism.editor-model.param-ctrl-area-assessor.class";
    static final String ALIAS_PC_AREA_ASSESSOR_CREATE = "cubism.editor-model.param-ctrl-area-assessor.create";
    static final String ALIAS_PC_AREA_ASSESSOR_PRE_START =
            "cubism.editor-model.param-ctrl-area-assessor.enable-pre-start-contact";
    static final String ALIAS_PC_AREA_ASSESSOR_SET_PRE_START =
            "cubism.editor-model.param-ctrl-area-assessor.set-enable-pre-start-contact";
    static final String ALIAS_PC_AREA_ASSESSOR_POST_END =
            "cubism.editor-model.param-ctrl-area-assessor.enable-post-end-contact";
    static final String ALIAS_PC_AREA_ASSESSOR_SET_POST_END =
            "cubism.editor-model.param-ctrl-area-assessor.set-enable-post-end-contact";

    static final String ALIAS_PC_JSON_CREATE = "cubism.editor-model.param-ctrl-json-serializer.create";
    static final String ALIAS_PC_JSON_EXPORT = "cubism.editor-model.param-ctrl-json-serializer.export";
    static final String ALIAS_PC_JSON_COMPANION = "cubism.editor-model.param-ctrl-json-serializer.companion";
    static final String ALIAS_PC_JSON_IMPORT = "cubism.editor-model.param-ctrl-json-serializer.import";

    static final String ALIAS_C_ARRAY_LIST_CREATE = "cubism.editor-model.c-array-list.create";
    static final String ALIAS_PC_GROUP_SET_POINT = "cubism.editor-model.param-ctrl-group-set.point";
    static final String ALIAS_PC_MARKER_TRACK_GUID = "cubism.editor-model.param-ctrl-marker.track-guid";
    static final String ALIAS_PC_SINGLE_POINT_GUID = "cubism.editor-model.param-ctrl-single-marker.point-guid";
    static final String ALIAS_PC_SINGLE_CREATE_WITH_POINT =
            "cubism.editor-model.param-ctrl-single-marker.create-with-point";
    static final String ALIAS_PC_LINE_START_POINT_GUID = "cubism.editor-model.param-ctrl-line-marker.start-point-guid";
    static final String ALIAS_PC_LINE_END_POINT_GUID = "cubism.editor-model.param-ctrl-line-marker.end-point-guid";
    static final String ALIAS_PC_LINE_CREATE_WITH_POINTS =
            "cubism.editor-model.param-ctrl-line-marker.create-with-points";
    static final String ALIAS_PC_GROUP_EFFECT_ADD_ATTRS =
            "cubism.editor-model.param-ctrl-group-effect.add-marker-attrs";
    static final String ALIAS_PC_GROUP_EFFECT_REMOVE_ATTRS =
            "cubism.editor-model.param-ctrl-group-effect.remove-marker-attrs";

    static final String ALIAS_SCENE_CALC_ORDER_SET = "cubism.editor-model.scene-source.param-ctrl-calc-order-set";
    static final String ALIAS_CALC_ORDER_LIST = "cubism.editor-model.param-ctrl-calc-order-set.list";
    static final String ALIAS_CALC_ORDER_SET_LIST = "cubism.editor-model.param-ctrl-calc-order-set.set-list";
    static final String ALIAS_CALC_ORDER_REFRESH = "cubism.editor-model.param-ctrl-calc-order-set.refresh";
    static final String ALIAS_CALC_ORDER_UNDO = "cubism.editor-model.param-ctrl-calc-order-set.undo";
    static final String ALIAS_CALC_GROUP_INFO_TRACK_GUID = "cubism.editor-model.param-ctrl-calc-group-info.track-guid";
    static final String ALIAS_CALC_GROUP_INFO_ENABLED = "cubism.editor-model.param-ctrl-calc-group-info.enabled";
    static final String ALIAS_CALC_GROUP_INFO_SET_ENABLED =
            "cubism.editor-model.param-ctrl-calc-group-info.set-enabled";
    static final String ALIAS_CALC_GROUP_INFO_GROUP_FROM_SCENE =
            "cubism.editor-model.param-ctrl-calc-group-info.group-from-scene";
    static final String ALIAS_PC_GROUP_HEAD_GUID = "cubism.editor-model.param-ctrl-group.head-guid";
    static final String ALIAS_PC_GROUP_MARKERS = "cubism.editor-model.param-ctrl-group.markers";

    static final String ALIAS_PC_BAKE_UTILS_INSTANCE = "cubism.editor-model.param-ctrl-bake-utils.instance";
    static final String ALIAS_PC_BAKE_UTILS_GROUPS = "cubism.editor-model.param-ctrl-bake-utils.bake-groups";
    static final String ALIAS_PC_BAKE_UTILS_PREVIEW_BAKE = "cubism.editor-model.param-ctrl-bake-utils.preview-bake";

    static final String ALIAS_TRACK_SOURCE_GUID = "cubism.editor-model.track-source.guid";
    static final String ALIAS_DRAWABLE_ID_CREATE = "cubism.editor-model.drawable-id.create";
    static final String ALIAS_VECTOR2_CREATE = "cubism.editor-model.vector2.create";
    static final String ALIAS_VECTOR2_SET = "cubism.editor-model.vector2.set";
    static final String ALIAS_VECTOR2_X = "cubism.editor-model.vector2.x";
    static final String ALIAS_VECTOR2_Y = "cubism.editor-model.vector2.y";

    static final String ALIAS_PC_GROUP_SET_POINT_LIST = "cubism.editor-model.param-ctrl-group-set.point-list";
    static final String ALIAS_PC_GROUP_SET_ADD_POINT = "cubism.editor-model.param-ctrl-group-set.add-point";
    static final String ALIAS_PC_GROUP_SET_REMOVE_POINT = "cubism.editor-model.param-ctrl-group-set.remove-point";
    static final String ALIAS_PC_GROUP_SET_SET_DIRTY = "cubism.editor-model.param-ctrl-group-set.set-dirty";

    static final String ALIAS_PC_POINT_GUID = "cubism.editor-model.param-ctrl-point.guid";
    static final String ALIAS_PC_POINT_CAN_USE_EFFECTOR = "cubism.editor-model.param-ctrl-point.can-use-effector";
    static final String ALIAS_ART_MESH_POINT_CLASS = "cubism.editor-model.art-mesh-param-ctrl-point.class";
    static final String ALIAS_ART_MESH_POINT_CREATE = "cubism.editor-model.art-mesh-param-ctrl-point.create";
    static final String ALIAS_ART_MESH_POINT_OWNER_ID =
            "cubism.editor-model.art-mesh-param-ctrl-point.owner-art-mesh-id";
    static final String ALIAS_ART_MESH_POINT_SET_OWNER_ID =
            "cubism.editor-model.art-mesh-param-ctrl-point.set-owner-art-mesh-id";
    static final String ALIAS_ART_MESH_POINT_TRIANGLE = "cubism.editor-model.art-mesh-param-ctrl-point.triangle";
    static final String ALIAS_ART_MESH_POINT_SET_TRIANGLE =
            "cubism.editor-model.art-mesh-param-ctrl-point.set-triangle";
    static final String ALIAS_ART_MESH_POINT_RECOVERY_POINT =
            "cubism.editor-model.art-mesh-param-ctrl-point.recovery-point";
    static final String ALIAS_INSTANT_DRAG_POINT_CLASS = "cubism.editor-model.instant-drag-edit-point.class";
    static final String ALIAS_INSTANT_DRAG_POINT_CREATE = "cubism.editor-model.instant-drag-edit-point.create";
    static final String ALIAS_INSTANT_DRAG_POINT_CANVAS_POS = "cubism.editor-model.instant-drag-edit-point.canvas-pos";

    static final String ALIAS_TRIANGLE_CREATE = "cubism.editor-model.point-in-triangle.create";
    static final String ALIAS_TRIANGLE_PT1 = "cubism.editor-model.point-in-triangle.pt-index-1";
    static final String ALIAS_TRIANGLE_W1 = "cubism.editor-model.point-in-triangle.weight-1";
    static final String ALIAS_TRIANGLE_PT2 = "cubism.editor-model.point-in-triangle.pt-index-2";
    static final String ALIAS_TRIANGLE_W2 = "cubism.editor-model.point-in-triangle.weight-2";
    static final String ALIAS_TRIANGLE_PT3 = "cubism.editor-model.point-in-triangle.pt-index-3";
    static final String ALIAS_TRIANGLE_W3 = "cubism.editor-model.point-in-triangle.weight-3";

    static final String ALIAS_PC_SINGLE_SET_POINT_GUID = "cubism.editor-model.param-ctrl-single-marker.set-point-guid";
    static final String ALIAS_PC_LINE_SET_START_POINT_GUID =
            "cubism.editor-model.param-ctrl-line-marker.set-start-point-guid";
    static final String ALIAS_PC_LINE_SET_END_POINT_GUID =
            "cubism.editor-model.param-ctrl-line-marker.set-end-point-guid";
    static final String ALIAS_PC_TRACK_PROVIDER_CLASS = "cubism.editor-model.param-ctrl-track-provider.class";
    static final String ALIAS_PC_TRACK_PROVIDER_ALL_TRACKS = "cubism.editor-model.param-ctrl-track-provider.all-tracks";
}
