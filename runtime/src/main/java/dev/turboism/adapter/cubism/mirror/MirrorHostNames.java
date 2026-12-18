package dev.turboism.adapter.cubism.mirror;

import dev.turboism.adapter.cubism.optimization.TargetClassTable;

/**
 * Reviewed per-version mirror-host selectors loaded from the dedicated target-class table.
 *
 * <p>These names were identical across the reviewed 5.x hosts, so the table baseline supplies
 * every generation without Java version branches. Callers still validate the loaded host classes
 * by reflective binding at session start.</p>
 */
final class MirrorHostNames {

    /** Resource base name of the table that scopes the mirror host classes and obfuscated names. */
    static final String TABLE = "mirror-relation";

    static final String COPY_PARAM_CLASS = TargetClassTable.baselineValue(TABLE, "copyParamClass");
    static final String COPY_MODE_CLASS = TargetClassTable.baselineValue(TABLE, "copyModeClass");
    static final String COPY_MODE_DEFAULT_FIELD = TargetClassTable.baselineValue(TABLE, "copyModeDefaultField");
    static final String COPY_PARAM_DO_COPY_METHOD = TargetClassTable.baselineValue(TABLE, "copyParamDoCopyMethod");
    static final String MODEL_HANDLER_ADD_CONTROLLABLE_METHOD =
            TargetClassTable.baselineValue(TABLE, "modelHandlerAddControllableMethod");
    static final String MODEL_HANDLER_ADD_PARAMETER_METHOD =
            TargetClassTable.baselineValue(TABLE, "modelHandlerAddParameterMethod");
    static final String KEYFORM_ON_GRID_ACCESS_KEY_METHOD =
            TargetClassTable.baselineValue(TABLE, "keyformOnGridAccessKeyMethod");
    static final String KEYFORM_ON_GRID_FORM_GUID_METHOD =
            TargetClassTable.baselineValue(TABLE, "keyformOnGridFormGuidMethod");
    static final String GRID_ACCESS_KEY_LIST_METHOD = TargetClassTable.baselineValue(TABLE, "gridAccessKeyListMethod");
    static final String PARAM_SET_GET_UPDATE_VERSION_METHOD =
            TargetClassTable.baselineValue(TABLE, "paramSetGetUpdateVersionMethod");
    static final String PARAM_SET_UPDATE_VERSION_FIELD =
            TargetClassTable.baselineValue(TABLE, "paramSetUpdateVersionField");

    /** Descriptor of the copy-context parameter accepted by Cubism deep-copy entry points. */
    static final String COPY_PARAMETER_DESCRIPTOR = "L" + COPY_PARAM_CLASS + ";";

    private MirrorHostNames() {}
}
