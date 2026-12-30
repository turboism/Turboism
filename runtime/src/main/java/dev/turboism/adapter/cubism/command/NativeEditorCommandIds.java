package dev.turboism.adapter.cubism.command;

import dev.turboism.sdk.cubism.command.EditorCommand;
import java.util.Map;
import java.util.Optional;
import java.util.stream.Collectors;

/** Runtime-only exact native identifiers; never exposed through the SDK. */
public final class NativeEditorCommandIds {
    private static final Map<EditorCommand, String> IDS = Map.ofEntries(
            Map.entry(
                    EditorCommand.ADD_NEAR_CTRL_POINT_FOR_SELECTED_ART_MESH_COUNTER,
                    "CMD_ADD_NEAR_CTRL_POINT_FOR_SELECTED_ART_MESH_COUNTER"),
            Map.entry(EditorCommand.ADD_SCENE, "CMD_ADD_SCENE"),
            Map.entry(EditorCommand.ADD_TAB_TABBOX, "CMD_ADD_TAB_TABBOX"),
            Map.entry(EditorCommand.ADJUST_BOUNDING_BOX_ANGLE, "CMD_ADJUST_BOUNDING_BOX_ANGLE"),
            Map.entry(EditorCommand.ALL_OBJECT_SHOW, "CMD_ALL_OBJECT_SHOW"),
            Map.entry(EditorCommand.ALL_OBJECT_UNLOCK, "CMD_ALL_OBJECT_UNLOCK"),
            Map.entry(
                    EditorCommand.BIND_ART_PATH_POINT_TO_ARTMESH_EXTENSION,
                    "CMD_BIND_ART_PATH_POINT_TO_ARTMESH_EXTENSION"),
            Map.entry(
                    EditorCommand.BIND_ART_PATH_POINT_TO_ARTMESH_EXTENSION_TO_ALL,
                    "CMD_BIND_ART_PATH_POINT_TO_ARTMESH_EXTENSION_TO_ALL"),
            Map.entry(EditorCommand.CALIBRATE_ART_PATH_CTRL_POINT, "CMD_CALIBRATE_ART_PATH_CTRL_POINT"),
            Map.entry(EditorCommand.CHANGE_ARTMESH_INPUT, "CMD_CHANGE_ARTMESH_INPUT"),
            Map.entry(EditorCommand.CHANGE_DEFAULT_KEYFORM_LOCKED, "CMD_CHANGE_DEFAULT_KEYFORM_LOCKED"),
            Map.entry(EditorCommand.CHANGE_SNAP_TO_GUIDE, "CMD_CHANGE_SNAP_TO_GUIDE"),
            Map.entry(EditorCommand.CHANGE_SYNC_PARAMETER_TO_SAME_MODEL, "CMD_CHANGE_SYNC_PARAMETER_TO_SAME_MODEL"),
            Map.entry(EditorCommand.CHANGE_VISIBLE_GUIDE_IMAGE, "CMD_CHANGE_VISIBLE_GUIDE_IMAGE"),
            Map.entry(EditorCommand.COPY, "CMD_COPY"),
            Map.entry(EditorCommand.COPY_PARAMETER_BOOKMARK_LABEL, "CMD_COPY_PARAMETER_BOOKMARK_LABEL"),
            Map.entry(EditorCommand.COPY_PARAM_SET, "CMD_COPY_PARAM_SET"),
            Map.entry(EditorCommand.COPY_SHAPE, "CMD_COPY_SHAPE"),
            Map.entry(EditorCommand.CREATE_ARTMESH_FOR_HIT_TEST, "CMD_CREATE_ARTMESH_FOR_HIT_TEST"),
            Map.entry(EditorCommand.CREATE_ART_PATH_COLLECT, "CMD_CREATE_ART_PATH_COLLECT"),
            Map.entry(EditorCommand.CREATE_ART_PATH_INDIVISUALLY, "CMD_CREATE_ART_PATH_INDIVISUALLY"),
            Map.entry(
                    EditorCommand.CREATE_CONTROLLER_EXTENSION_BY_ART_PATH,
                    "CMD_CREATE_CONTROLLER_EXTENSION_BY_ART_PATH"),
            Map.entry(EditorCommand.CREATE_FORMANIMATION_KEY, "CMD_CREATE_FORMANIMATION_KEY"),
            Map.entry(
                    EditorCommand.CREATE_FREE_DEFORM_HANDLER_AS_FREE_MODE,
                    "CMD_CREATE_FREE_DEFORM_HANDLER_AS_FREE_MODE"),
            Map.entry(
                    EditorCommand.CREATE_FREE_DEFORM_HANDLER_AS_PERSPECTIVE_MODE,
                    "CMD_CREATE_FREE_DEFORM_HANDLER_AS_PERSPECTIVE_MODE"),
            Map.entry(
                    EditorCommand.CREATE_FREE_DEFORM_HANDLER_AS_ROTATE_MODE,
                    "CMD_CREATE_FREE_DEFORM_HANDLER_AS_ROTATE_MODE"),
            Map.entry(
                    EditorCommand.CREATE_FREE_DEFORM_HANDLER_AS_SCALE_MODE,
                    "CMD_CREATE_FREE_DEFORM_HANDLER_AS_SCALE_MODE"),
            Map.entry(
                    EditorCommand.CREATE_FREE_DEFORM_HANDLER_AS_WARP_MODE,
                    "CMD_CREATE_FREE_DEFORM_HANDLER_AS_WARP_MODE"),
            Map.entry(EditorCommand.CREATE_PATH_HANDLER, "CMD_CREATE_PATH_HANDLER"),
            Map.entry(EditorCommand.CREATE_WARP_HANDLER, "CMD_CREATE_WARP_HANDLER"),
            Map.entry(EditorCommand.CUT, "CMD_CUT"),
            Map.entry(EditorCommand.DEFORM_PATH_SKINNING, "CMD_DEFORM_PATH_SKINNING"),
            Map.entry(EditorCommand.DELETE, "CMD_DELETE"),
            Map.entry(EditorCommand.DELETE_DEFORMER_AND_CHILDREN, "CMD_DELETE_DEFORMER_AND_CHILDREN"),
            Map.entry(EditorCommand.DELETE_DEFORMER_AND_SET_PARAM, "CMD_DELETE_DEFORMER_AND_SET_PARAM"),
            Map.entry(EditorCommand.DELETE_DEFORMER_ORIGINAL_SHAPE, "CMD_DELETE_DEFORMER_ORIGINAL_SHAPE"),
            Map.entry(EditorCommand.DELETE_TEMPORARY_HANDLER, "CMD_DELETE_TEMPORARY_HANDLER"),
            Map.entry(EditorCommand.DESELECT_INVISIBLE_AND_LOCK_OBJECTS, "CMD_DESELECT_INVISIBLE_AND_LOCK_OBJECTS"),
            Map.entry(EditorCommand.EDIT_LEVEL_1, "CMD_EDIT_LEVEL_1"),
            Map.entry(EditorCommand.EDIT_LEVEL_2, "CMD_EDIT_LEVEL_2"),
            Map.entry(EditorCommand.EDIT_LEVEL_3, "CMD_EDIT_LEVEL_3"),
            Map.entry(EditorCommand.ENABLE_PLAYBACK_CACHE, "CMD_ENABLE_PLAYBACK_CACHE"),
            Map.entry(EditorCommand.ESC, "CMD_ESC"),
            Map.entry(EditorCommand.ESTIMATE_LINE_WIDTH, "CMD_ESTIMATE_LINE_WIDTH"),
            Map.entry(EditorCommand.EXPAND_WARPDEFORMER, "CMD_EXPAND_WARPDEFORMER"),
            Map.entry(EditorCommand.FIT_ART_MESH_CONTOUR, "CMD_FIT_ART_MESH_CONTOUR"),
            Map.entry(EditorCommand.FOCUS_ON_SELECTED_OBJECTS, "CMD_FOCUS_ON_SELECTED_OBJECTS"),
            Map.entry(EditorCommand.GENERATE_RAW_IMAGE_FROM_TEXTURE_ATLAS, "CMD_GENERATE_RAW_IMAGE_FROM_TEXTURE_ATLAS"),
            Map.entry(EditorCommand.GLUE_BIND, "CMD_GLUE_BIND"),
            Map.entry(EditorCommand.GLUE_CHANGE_ENABLE, "CMD_GLUE_CHANGE_ENABLE"),
            Map.entry(EditorCommand.GLUE_SKINNING, "CMD_GLUE_SKINNING"),
            Map.entry(EditorCommand.GLUE_UNBIND, "CMD_GLUE_UNBIND"),
            Map.entry(EditorCommand.HALF_COLUMN_WARP_HANDLER, "CMD_HALF_COLUMN_WARP_HANDLER"),
            Map.entry(EditorCommand.HALF_ROW_WARP_HANDLER, "CMD_HALF_ROW_WARP_HANDLER"),
            Map.entry(EditorCommand.HIDE_OBJECT_SELECTION, "CMD_HIDE_OBJECT_SELECTION"),
            Map.entry(EditorCommand.HIDE_OR_RESTORE_PALETTE, "CMD_HIDE_OR_RESTORE_PALETTE"),
            Map.entry(EditorCommand.HIDE_PALETTE, "CMD_HIDE_PALETTE"),
            Map.entry(EditorCommand.HIDE_PARAMETER_BOOKMARK_LABEL, "CMD_HIDE_PARAMETER_BOOKMARK_LABEL"),
            Map.entry(
                    EditorCommand.HIGHLIGHT_VERTICES_OUTSIDE_OF_PARENT_DEFORMER,
                    "CMD_HIGHLIGHT_VERTICES_OUTSIDE_OF_PARENT_DEFORMER"),
            Map.entry(EditorCommand.HIGH_LIGHT_DEFORMER_CHILD, "CMD_HIGH_LIGHT_DEFORMER_CHILD"),
            Map.entry(EditorCommand.INSERT_INTER_ART_PATH_POINTS_TO_ALL, "CMD_INSERT_INTER_ART_PATH_POINTS_TO_ALL"),
            Map.entry(
                    EditorCommand.INSERT_INTER_ART_PATH_POINTS_TO_SELECTED_POINTS,
                    "CMD_INSERT_INTER_ART_PATH_POINTS_TO_SELECTED_POINTS"),
            Map.entry(EditorCommand.LOAD_VISIBLE_MAP, "CMD_LOAD_VISIBLE_MAP"),
            Map.entry(EditorCommand.MESH_EDIT_CONNECT_AUTO, "CMD_MESH_EDIT_CONNECT_AUTO"),
            Map.entry(EditorCommand.MESH_EDIT_RESET, "CMD_MESH_EDIT_RESET"),
            Map.entry(EditorCommand.MODELING_MERGE_POINTS, "CMD_MODELING_MERGE_POINTS"),
            Map.entry(
                    EditorCommand.MODELING_REFLECTION_AXIS_FOR_MESH_EDIT, "CMD_MODELING_REFLECTION_AXIS_FOR_MESH_EDIT"),
            Map.entry(EditorCommand.MODELING_REFLECTION_H, "CMD_MODELING_REFLECTION_H"),
            Map.entry(EditorCommand.MODELING_REFLECTION_V, "CMD_MODELING_REFLECTION_V"),
            Map.entry(EditorCommand.MOVE_START, "CMD_MOVE_START"),
            Map.entry(EditorCommand.MOVE_START_WORKSPACE, "CMD_MOVE_START_WORKSPACE"),
            Map.entry(EditorCommand.MOVE_TAB_NEXT, "CMD_MOVE_TAB_NEXT"),
            Map.entry(EditorCommand.MOVE_TAB_PREV, "CMD_MOVE_TAB_PREV"),
            Map.entry(EditorCommand.MOVE_TRACK_INDICATOR, "CMD_MOVE_TRACK_INDICATOR"),
            Map.entry(EditorCommand.NEW_MODEL, "CMD_NEW_MODEL"),
            Map.entry(EditorCommand.NEXT_FRAME, "CMD_NEXT_FRAME"),
            Map.entry(EditorCommand.NEXT_KEYFRAME, "CMD_NEXT_KEYFRAME"),
            Map.entry(EditorCommand.NEXT_ONIONSKIN_MARKER, "CMD_NEXT_ONIONSKIN_MARKER"),
            Map.entry(EditorCommand.NEXT_TIMELINE_MARKER, "CMD_NEXT_TIMELINE_MARKER"),
            Map.entry(EditorCommand.NEXT_TRACK_KEYFRAME, "CMD_NEXT_TRACK_KEYFRAME"),
            Map.entry(EditorCommand.NOT_SELECTED_OBJECT_HIDE, "CMD_NOT_SELECTED_OBJECT_HIDE"),
            Map.entry(EditorCommand.NOT_SELECTED_OBJECT_LOCK, "CMD_NOT_SELECTED_OBJECT_LOCK"),
            Map.entry(EditorCommand.OPEN_ABOUT, "CMD_OPEN_ABOUT"),
            Map.entry(EditorCommand.OPEN_BACKUP_DIR, "CMD_OPEN_BACKUP_DIR"),
            Map.entry(EditorCommand.OPEN_COMMUNITY_PAGE, "CMD_OPEN_COMMUNITY_PAGE"),
            Map.entry(EditorCommand.OPEN_DOWNLOAD_PAGE, "CMD_OPEN_DOWNLOAD_PAGE"),
            Map.entry(EditorCommand.OPEN_FAQ_PAGE, "CMD_OPEN_FAQ_PAGE"),
            Map.entry(EditorCommand.OPEN_HOME_PAGE, "CMD_OPEN_HOME_PAGE"),
            Map.entry(EditorCommand.OPEN_LIVE2D_HELP_PAGE, "CMD_OPEN_LIVE2D_HELP_PAGE"),
            Map.entry(EditorCommand.OPEN_LOG_FILE, "CMD_OPEN_LOG_FILE"),
            Map.entry(EditorCommand.OPEN_MANUAL_PAGE, "CMD_OPEN_MANUAL_PAGE"),
            Map.entry(EditorCommand.OPEN_PRODUCT_PAGE, "CMD_OPEN_PRODUCT_PAGE"),
            Map.entry(EditorCommand.OPEN_SAMPLE_MODEL_PAGE, "CMD_OPEN_SAMPLE_MODEL_PAGE"),
            Map.entry(EditorCommand.OPEN_STORE_PAGE, "CMD_OPEN_STORE_PAGE"),
            Map.entry(
                    EditorCommand.PARAM_CONTROLLER_CONVERT_TO_LINE_PARAM_CTRL,
                    "CMD_PARAM_CONTROLLER_CONVERT_TO_LINE_PARAM_CTRL"),
            Map.entry(
                    EditorCommand.PARAM_CONTROLLER_LINE_PARAM_CTRL_REVERSE_DIRECTION,
                    "CMD_PARAM_CONTROLLER_LINE_PARAM_CTRL_REVERSE_DIRECTION"),
            Map.entry(EditorCommand.PARAM_CONTROLLER_PREVIEW_BAKE, "CMD_PARAM_CONTROLLER_PREVIEW_BAKE"),
            Map.entry(
                    EditorCommand.PARAM_CONTROLLER_SPLIT_LINE_PARAM_CTRL, "CMD_PARAM_CONTROLLER_SPLIT_LINE_PARAM_CTRL"),
            Map.entry(
                    EditorCommand.PART_PALETTE_CMD_CHANGE_VISIBLE_GUIDE_IMAGE,
                    "CMD_PART_PALETTE_CMD_CHANGE_VISIBLE_GUIDE_IMAGE"),
            Map.entry(EditorCommand.PASTE, "CMD_PASTE"),
            Map.entry(EditorCommand.PASTE_PARAM_SET, "CMD_PASTE_PARAM_SET"),
            Map.entry(EditorCommand.PASTE_SHAPE, "CMD_PASTE_SHAPE"),
            Map.entry(EditorCommand.PICK_ART_MESH_ALPHA_FOR_ART_PATH, "CMD_PICK_ART_MESH_ALPHA_FOR_ART_PATH"),
            Map.entry(EditorCommand.PICK_ART_MESH_COLOR_FOR_ART_PATH, "CMD_PICK_ART_MESH_COLOR_FOR_ART_PATH"),
            Map.entry(EditorCommand.PICK_ART_MESH_LINE_INFO, "CMD_PICK_ART_MESH_LINE_INFO"),
            Map.entry(EditorCommand.PLAY_STOP, "CMD_PLAY_STOP"),
            Map.entry(EditorCommand.PREVIEW_MOTIONPATH_ANIMATION, "CMD_PREVIEW_MOTIONPATH_ANIMATION"),
            Map.entry(EditorCommand.PREVIEW_ONIONSKIN_ANIMATOR, "CMD_PREVIEW_ONIONSKIN_ANIMATOR"),
            Map.entry(EditorCommand.PREVIEW_ONIONSKIN_FORM_ANIMATION, "CMD_PREVIEW_ONIONSKIN_FORM_ANIMATION"),
            Map.entry(EditorCommand.PREVIEW_ONIONSKIN_MODELER, "CMD_PREVIEW_ONIONSKIN_MODELER"),
            Map.entry(EditorCommand.PREVIEW_REDUCTION_RATIO_1, "CMD_PREVIEW_REDUCTION_RATIO_1"),
            Map.entry(EditorCommand.PREVIEW_REDUCTION_RATIO_2, "CMD_PREVIEW_REDUCTION_RATIO_2"),
            Map.entry(EditorCommand.PREVIEW_REDUCTION_RATIO_4, "CMD_PREVIEW_REDUCTION_RATIO_4"),
            Map.entry(EditorCommand.PREVIEW_REDUCTION_RATIO_8, "CMD_PREVIEW_REDUCTION_RATIO_8"),
            Map.entry(EditorCommand.PREV_FRAME, "CMD_PREV_FRAME"),
            Map.entry(EditorCommand.PREV_KEYFRAME, "CMD_PREV_KEYFRAME"),
            Map.entry(EditorCommand.PREV_ONIONSKIN_MARKER, "CMD_PREV_ONIONSKIN_MARKER"),
            Map.entry(EditorCommand.PREV_TIMELINE_MARKER, "CMD_PREV_TIMELINE_MARKER"),
            Map.entry(EditorCommand.PREV_TRACK_KEYFRAME, "CMD_PREV_TRACK_KEYFRAME"),
            Map.entry(EditorCommand.REDO, "CMD_REDO"),
            Map.entry(EditorCommand.RELOAD_MODEL, "CMD_RELOAD_MODEL"),
            Map.entry(EditorCommand.REMOVE_LABELS_ON_SELECTED_TRACKS, "CMD_REMOVE_LABELS_ON_SELECTED_TRACKS"),
            Map.entry(EditorCommand.RESET_CURRENT_WORKSPACE_LAYOUT, "CMD_RESET_CURRENT_WORKSPACE_LAYOUT"),
            Map.entry(EditorCommand.RESET_MAINCANVAS, "CMD_RESET_MAINCANVAS"),
            Map.entry(EditorCommand.RESHAPE_WARP_DEFORMER, "CMD_RESHAPE_WARP_DEFORMER"),
            Map.entry(EditorCommand.RESTORE_ORIGINAL_SHAPE, "CMD_RESTORE_ORIGINAL_SHAPE"),
            Map.entry(EditorCommand.SAVE, "CMD_SAVE"),
            Map.entry(EditorCommand.SELECTED_OBJECT_UNLOCK, "CMD_SELECTED_OBJECT_UNLOCK"),
            Map.entry(EditorCommand.SELECTED_OBJECT_VISIBLE, "CMD_SELECTED_OBJECT_VISIBLE"),
            Map.entry(EditorCommand.SELECT_ALL, "CMD_SELECT_ALL"),
            Map.entry(EditorCommand.SELECT_CHILD_ELEMENTS_OF_DEFORMER, "CMD_SELECT_CHILD_ELEMENTS_OF_DEFORMER"),
            Map.entry(EditorCommand.SELECT_CLIPPED_OBJECT, "CMD_SELECT_CLIPPED_OBJECT"),
            Map.entry(EditorCommand.SELECT_CLIPPING_OBJECT, "CMD_SELECT_CLIPPING_OBJECT"),
            Map.entry(EditorCommand.SELECT_OBJECT_BY_CURRENT_KEY_VALUE, "CMD_SELECT_OBJECT_BY_CURRENT_KEY_VALUE"),
            Map.entry(EditorCommand.SELECT_PARENT_DEFORMER, "CMD_SELECT_PARENT_DEFORMER"),
            Map.entry(EditorCommand.SETTING_GUIDES_MODELING_ADD_CENTER, "CMD_SETTING_GUIDES_MODELING_ADD_CENTER"),
            Map.entry(
                    EditorCommand.SETTING_GUIDES_MODELING_ADD_SELECTED_VERTICES,
                    "CMD_SETTING_GUIDES_MODELING_ADD_SELECTED_VERTICES"),
            Map.entry(
                    EditorCommand.SET_ALL_VIEWS_TO_SAME_DISPLAY_POSITION, "CMD_SET_ALL_VIEWS_TO_SAME_DISPLAY_POSITION"),
            Map.entry(EditorCommand.SET_DEFAULT_PARAMETERS, "CMD_SET_DEFAULT_PARAMETERS"),
            Map.entry(EditorCommand.SET_END_TRACK, "CMD_SET_END_TRACK"),
            Map.entry(EditorCommand.SET_END_WORKSPACE, "CMD_SET_END_WORKSPACE"),
            Map.entry(EditorCommand.SET_SAME_PARAMETERS_TO_ALL_SELECTED, "CMD_SET_SAME_PARAMETERS_TO_ALL_SELECTED"),
            Map.entry(EditorCommand.SET_START_TRACK, "CMD_SET_START_TRACK"),
            Map.entry(EditorCommand.SET_START_WORKSPACE, "CMD_SET_START_WORKSPACE"),
            Map.entry(EditorCommand.SHOW_ARTMESH_POINT, "CMD_SHOW_ARTMESH_POINT"),
            Map.entry(
                    EditorCommand.SHOW_CHILD_UNDER_WARP_DEFORMER_CTRL_MODE,
                    "CMD_SHOW_CHILD_UNDER_WARP_DEFORMER_CTRL_MODE"),
            Map.entry(EditorCommand.SHOW_DEFAULT_ZOOM, "CMD_SHOW_DEFAULT_ZOOM"),
            Map.entry(EditorCommand.SHOW_DEFORMER_PALETTE, "CMD_SHOW_DEFORMER_PALETTE"),
            Map.entry(EditorCommand.SHOW_FULL_SCENE, "CMD_SHOW_FULL_SCENE"),
            Map.entry(EditorCommand.SHOW_FULL_WORKSPACE, "CMD_SHOW_FULL_WORKSPACE"),
            Map.entry(EditorCommand.SHOW_GUI_GRID, "CMD_SHOW_GUI_GRID"),
            Map.entry(EditorCommand.SHOW_GUI_GUIDE, "CMD_SHOW_GUI_GUIDE"),
            Map.entry(EditorCommand.SHOW_GUI_GUIDE_FOR_MODELING, "CMD_SHOW_GUI_GUIDE_FOR_MODELING"),
            Map.entry(EditorCommand.SHOW_HOME_DIALOG, "CMD_SHOW_HOME_DIALOG"),
            Map.entry(EditorCommand.SHOW_INSPECTOR_PALETTE, "CMD_SHOW_INSPECTOR_PALETTE"),
            Map.entry(EditorCommand.SHOW_LOG_PALETTE, "CMD_SHOW_LOG_PALETTE"),
            Map.entry(EditorCommand.SHOW_MODEL_BY_RAW_IMAGE, "CMD_SHOW_MODEL_BY_RAW_IMAGE"),
            Map.entry(EditorCommand.SHOW_MODEL_BY_TEXTURE_ATLAS, "CMD_SHOW_MODEL_BY_TEXTURE_ATLAS"),
            Map.entry(
                    EditorCommand.SHOW_PARAMETER_BOOKMARK_FORM_SELECTED_ATTRIBUTE,
                    "CMD_SHOW_PARAMETER_BOOKMARK_FORM_SELECTED_ATTRIBUTE"),
            Map.entry(EditorCommand.SHOW_PARAMETER_PALETTE, "CMD_SHOW_PARAMETER_PALETTE"),
            Map.entry(EditorCommand.SHOW_PARAM_CONTROLLER_TARGET_TRACKING, "CMD_SHOW_PARAM_CONTROLLER_TARGET_TRACKING"),
            Map.entry(EditorCommand.SHOW_PARAM_CTRL_MARKER, "CMD_SHOW_PARAM_CTRL_MARKER"),
            Map.entry(EditorCommand.SHOW_PARTS_PALETTE, "CMD_SHOW_PARTS_PALETTE"),
            Map.entry(EditorCommand.SHOW_POPUP_HOVERING_OBJECT, "CMD_SHOW_POPUP_HOVERING_OBJECT"),
            Map.entry(EditorCommand.SHOW_PROJECT_PALETTE, "CMD_SHOW_PROJECT_PALETTE"),
            Map.entry(EditorCommand.SHOW_SCENE_PALETTE, "CMD_SHOW_SCENE_PALETTE"),
            Map.entry(EditorCommand.SHOW_TEMPLATE_PALETTE, "CMD_SHOW_TEMPLATE_PALETTE"),
            Map.entry(EditorCommand.SHOW_TIMELINE_PALETTE, "CMD_SHOW_TIMELINE_PALETTE"),
            Map.entry(EditorCommand.SHOW_TOOL_PALETTE, "CMD_SHOW_TOOL_PALETTE"),
            Map.entry(EditorCommand.SHOW_TUTORIAL_VIDEO, "CMD_SHOW_TUTORIAL_VIDEO"),
            Map.entry(EditorCommand.SHOW_USER_OPERATION, "CMD_SHOW_USER_OPERATION"),
            Map.entry(EditorCommand.SHOW_VERTEX_INDEX, "CMD_SHOW_VERTEX_INDEX"),
            Map.entry(EditorCommand.SOLO, "CMD_SOLO"),
            Map.entry(EditorCommand.SOLO_ENABLE_APPLY_COLOR, "CMD_SOLO_ENABLE_APPLY_COLOR"),
            Map.entry(EditorCommand.SOLO_ENABLE_APPLY_OPACITY, "CMD_SOLO_ENABLE_APPLY_OPACITY"),
            Map.entry(EditorCommand.START_OR_END_MESH_EDITOR, "CMD_START_OR_END_MESH_EDITOR"),
            Map.entry(
                    EditorCommand.STORE_CURRENT_WORKSPACE_LAYOUT_AS_DEFAULT,
                    "CMD_STORE_CURRENT_WORKSPACE_LAYOUT_AS_DEFAULT"),
            Map.entry(EditorCommand.STROKE_MESH_EDIT_ADD_SEGMENT_NUM, "CMD_STROKE_MESH_EDIT_ADD_SEGMENT_NUM"),
            Map.entry(EditorCommand.STROKE_MESH_EDIT_ADD_WIDTH, "CMD_STROKE_MESH_EDIT_ADD_WIDTH"),
            Map.entry(EditorCommand.STROKE_MESH_EDIT_ON_END_EDIT, "CMD_STROKE_MESH_EDIT_ON_END_EDIT"),
            Map.entry(EditorCommand.STROKE_MESH_EDIT_REDUCE_SEGMENT_NUM, "CMD_STROKE_MESH_EDIT_REDUCE_SEGMENT_NUM"),
            Map.entry(EditorCommand.STROKE_MESH_EDIT_REDUCE_WIDTH, "CMD_STROKE_MESH_EDIT_REDUCE_WIDTH"),
            Map.entry(EditorCommand.STROKE_MESH_EDIT_TOGGLE_TYPE, "CMD_STROKE_MESH_EDIT_TOGGLE_TYPE"),
            Map.entry(EditorCommand.SWITCH_EDIT_MODE, "CMD_SWITCH_EDIT_MODE"),
            Map.entry(EditorCommand.SWITCH_HIGHTLIGHT_CONFLICT_POLYGON, "CMD_SWITCH_HIGHTLIGHT_CONFLICT_POLYGON"),
            Map.entry(EditorCommand.SWITCH_LOOP_EDITING_SUPPORT, "CMD_SWITCH_LOOP_EDITING_SUPPORT"),
            Map.entry(EditorCommand.SYNC_PARAMETERS_ACROSS_TABS, "CMD_SYNC_PARAMETERS_ACROSS_TABS"),
            Map.entry(EditorCommand.TOGGLE_DISPLAY_BOUNDINGBOX, "CMD_TOGGLE_DISPLAY_BOUNDINGBOX"),
            Map.entry(EditorCommand.TOOL_MODE_MESH_EDIT_ARROW, "CMD_TOOL_MODE_MESH_EDIT_ARROW"),
            Map.entry(EditorCommand.TOOL_MODE_MESH_EDIT_DEFORM_BRUSH, "CMD_TOOL_MODE_MESH_EDIT_DEFORM_BRUSH"),
            Map.entry(EditorCommand.TOOL_MODE_MESH_EDIT_ERASER, "CMD_TOOL_MODE_MESH_EDIT_ERASER"),
            Map.entry(EditorCommand.TOOL_MODE_MESH_EDIT_LASSO, "CMD_TOOL_MODE_MESH_EDIT_LASSO"),
            Map.entry(EditorCommand.TOOL_MODE_MESH_EDIT_POINT_ADD, "CMD_TOOL_MODE_MESH_EDIT_POINT_ADD"),
            Map.entry(EditorCommand.TOOL_MODE_MESH_EDIT_POINT_REMOVE, "CMD_TOOL_MODE_MESH_EDIT_POINT_REMOVE"),
            Map.entry(EditorCommand.TOOL_MODE_MESH_EDIT_STROKE_MESH, "CMD_TOOL_MODE_MESH_EDIT_STROKE_MESH"),
            Map.entry(EditorCommand.TOOL_MODE_MESH_EDIT_SUBDIVIDE_MESH, "CMD_TOOL_MODE_MESH_EDIT_SUBDIVIDE_MESH"),
            Map.entry(EditorCommand.TWICE_COLUMN_WARP_HANDLER, "CMD_TWICE_COLUMN_WARP_HANDLER"),
            Map.entry(EditorCommand.TWICE_ROW_WARP_HANDLER, "CMD_TWICE_ROW_WARP_HANDLER"),
            Map.entry(
                    EditorCommand.UNBIND_ART_PATH_POINT_TO_ARTMESH_EXTENSION,
                    "CMD_UNBIND_ART_PATH_POINT_TO_ARTMESH_EXTENSION"),
            Map.entry(
                    EditorCommand.UNBIND_ART_PATH_POINT_TO_ARTMESH_EXTENSION_TO_ALL,
                    "CMD_UNBIND_ART_PATH_POINT_TO_ARTMESH_EXTENSION_TO_ALL"),
            Map.entry(EditorCommand.UNDO, "CMD_UNDO"),
            Map.entry(EditorCommand.UPDATE_DEFORMER_ORIGINAL_SHAPE, "CMD_UPDATE_DEFORMER_ORIGINAL_SHAPE"));

    private static final Map<String, EditorCommand> BY_NATIVE_ID =
            IDS.entrySet().stream().collect(Collectors.toUnmodifiableMap(Map.Entry::getValue, Map.Entry::getKey));

    static String id(final EditorCommand command) {
        return IDS.get(java.util.Objects.requireNonNull(command, "command"));
    }

    /**
     * Resolves a host native command identifier (such as {@code "CMD_SAVE"} from a Swing menu
     * item's action command) to its stable SDK {@link EditorCommand}, if mapped.
     *
     * @param nativeId raw native command id, may be {@code null} or blank
     * @return the matching {@link EditorCommand}, or empty if unrecognized
     */
    public static Optional<EditorCommand> commandForNativeId(final String nativeId) {
        if (nativeId == null || nativeId.isBlank()) {
            return Optional.empty();
        }
        return Optional.ofNullable(BY_NATIVE_ID.get(nativeId.trim()));
    }

    /**
     * Resolves a host native command identifier to its canonical {@link EditorCommand#id()}, or
     * {@code ""} if unrecognized.
     *
     * @param nativeId raw native command id, may be {@code null} or blank
     * @return canonical editor command id, or empty string if unrecognized
     */
    public static String commandIdForNativeId(final String nativeId) {
        return commandForNativeId(nativeId).map(EditorCommand::id).orElse("");
    }

    private NativeEditorCommandIds() {}
}
