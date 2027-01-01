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

    static final String PREVIEW_BAKE_WRITE_LABEL = "Bake Parameter Controllers";
    static final String PREVIEW_BAKE_ACTION_NAME = "Turboism: Bake Parameter Controllers";
    static final String PREVIEW_CACHE_READ_LABEL = "Read Parameter Controller Preview Cache";
    static final String PREVIEW_CACHE_REFRESH_LABEL = "Refresh Parameter Controller Preview Cache";
    static final String PREVIEW_CACHE_CLEAR_LABEL = "Clear Parameter Controller Preview Cache";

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

    static final String ALIAS_PARAMETER_ID_CREATE = "cubism.editor-model.parameter-id.create";
    static final String ALIAS_SIMPLE_UNDO_CREATE = "cubism.editor-model.simple-undo.create";

    static final String ALIAS_PC_SINGLE_CREATE = "cubism.editor-model.param-ctrl-single-marker.create";
    static final String ALIAS_PC_LINE_CREATE = "cubism.editor-model.param-ctrl-line-marker.create";
    static final String ALIAS_PC_SINGLE_ASSESSOR_CREATE = "cubism.editor-model.param-ctrl-single-assessor.create";
    static final String ALIAS_PC_DIRECTION_ASSESSOR_CREATE = "cubism.editor-model.param-ctrl-direction-assessor.create";
    static final String ALIAS_PC_AIM_ASSESSOR_CREATE = "cubism.editor-model.param-ctrl-aim-assessor.create";
    static final String ALIAS_PC_AREA_ASSESSOR_CREATE = "cubism.editor-model.param-ctrl-area-assessor.create";

    static final String ALIAS_PC_JSON_CREATE = "cubism.editor-model.param-ctrl-json-serializer.create";
    static final String ALIAS_PC_JSON_IMPORT = "cubism.editor-model.param-ctrl-json-serializer.import";

    static final String ALIAS_C_ARRAY_LIST_CREATE = "cubism.editor-model.c-array-list.create";
    static final String ALIAS_PC_SINGLE_CREATE_WITH_POINT =
            "cubism.editor-model.param-ctrl-single-marker.create-with-point";
    static final String ALIAS_PC_LINE_CREATE_WITH_POINTS =
            "cubism.editor-model.param-ctrl-line-marker.create-with-points";

    static final String ALIAS_DRAWABLE_ID_CREATE = "cubism.editor-model.drawable-id.create";
    static final String ALIAS_VECTOR2_CREATE = "cubism.editor-model.vector2.create";
    static final String ALIAS_ART_MESH_POINT_CREATE = "cubism.editor-model.art-mesh-param-ctrl-point.create";
    static final String ALIAS_INSTANT_DRAG_POINT_CREATE = "cubism.editor-model.instant-drag-edit-point.create";
    static final String ALIAS_TRIANGLE_CREATE = "cubism.editor-model.point-in-triangle.create";
}
