package dev.turboism.sdk.cubism.command;

import dev.turboism.sdk.CubismEditor;
import java.util.Set;

/** Safe no-argument semantic operations discovered from the normal Cubism menus. */
@CubismEditor
public enum EditorCommand {
    /** Add near ctrl point for selected art mesh counter option. */
    ADD_NEAR_CTRL_POINT_FOR_SELECTED_ART_MESH_COUNTER(ReviewedVersions.since("5.0.00")),
    /** Add scene option. */
    ADD_SCENE(ReviewedVersions.since("5.0.00")),
    /** Add tab tabbox option. */
    ADD_TAB_TABBOX(ReviewedVersions.since("5.0.00")),
    /** Adjust bounding box angle option. */
    ADJUST_BOUNDING_BOX_ANGLE(ReviewedVersions.since("5.2.03")),
    /** All object show option. */
    ALL_OBJECT_SHOW(ReviewedVersions.since("5.0.00")),
    /** All object unlock option. */
    ALL_OBJECT_UNLOCK(ReviewedVersions.since("5.0.00")),
    /** Bind art path point to artmesh extension option. */
    BIND_ART_PATH_POINT_TO_ARTMESH_EXTENSION(ReviewedVersions.since("5.0.00")),
    /** Bind art path point to artmesh extension to all option. */
    BIND_ART_PATH_POINT_TO_ARTMESH_EXTENSION_TO_ALL(ReviewedVersions.since("5.0.00")),
    /** Calibrate art path ctrl point option. */
    CALIBRATE_ART_PATH_CTRL_POINT(ReviewedVersions.since("5.0.00")),
    /** Change artmesh input option. */
    CHANGE_ARTMESH_INPUT(ReviewedVersions.since("5.0.00")),
    /** Change default keyform locked option. */
    CHANGE_DEFAULT_KEYFORM_LOCKED(ReviewedVersions.since("5.0.00")),
    /** Change snap to guide option. */
    CHANGE_SNAP_TO_GUIDE(ReviewedVersions.since("5.0.00")),
    /** Copy option. */
    COPY(ReviewedVersions.since("5.0.00")),
    /** Copy parameter bookmark label option. */
    COPY_PARAMETER_BOOKMARK_LABEL(ReviewedVersions.since("5.0.00")),
    /** Copy param set option. */
    COPY_PARAM_SET(ReviewedVersions.since("5.0.00")),
    /** Copy shape option. */
    COPY_SHAPE(ReviewedVersions.since("5.0.00")),
    /** Create artmesh for hit test option. */
    CREATE_ARTMESH_FOR_HIT_TEST(ReviewedVersions.since("5.0.00")),
    /** Create art path collect option. */
    CREATE_ART_PATH_COLLECT(ReviewedVersions.since("5.0.00")),
    /** Create art path indivisually option. */
    CREATE_ART_PATH_INDIVISUALLY(ReviewedVersions.since("5.0.00")),
    /** Create controller extension by art path option. */
    CREATE_CONTROLLER_EXTENSION_BY_ART_PATH(ReviewedVersions.since("5.0.00")),
    /** Create formanimation key option. */
    CREATE_FORMANIMATION_KEY(ReviewedVersions.since("5.0.00")),
    /** Create free deform handler as free mode option. */
    CREATE_FREE_DEFORM_HANDLER_AS_FREE_MODE(ReviewedVersions.since("5.0.00")),
    /** Create free deform handler as perspective mode option. */
    CREATE_FREE_DEFORM_HANDLER_AS_PERSPECTIVE_MODE(ReviewedVersions.since("5.0.00")),
    /** Create free deform handler as rotate mode option. */
    CREATE_FREE_DEFORM_HANDLER_AS_ROTATE_MODE(ReviewedVersions.since("5.0.00")),
    /** Create free deform handler as scale mode option. */
    CREATE_FREE_DEFORM_HANDLER_AS_SCALE_MODE(ReviewedVersions.since("5.0.00")),
    /** Create free deform handler as warp mode option. */
    CREATE_FREE_DEFORM_HANDLER_AS_WARP_MODE(ReviewedVersions.since("5.0.00")),
    /** Create path handler option. */
    CREATE_PATH_HANDLER(ReviewedVersions.since("5.0.00")),
    /** Create warp handler option. */
    CREATE_WARP_HANDLER(ReviewedVersions.since("5.0.00")),
    /** Cut option. */
    CUT(ReviewedVersions.since("5.0.00")),
    /** Deform path skinning option. */
    DEFORM_PATH_SKINNING(ReviewedVersions.since("5.0.00")),
    /** Delete option. */
    DELETE(ReviewedVersions.since("5.0.00")),
    /** Delete deformer and children option. */
    DELETE_DEFORMER_AND_CHILDREN(ReviewedVersions.since("5.0.00")),
    /** Delete deformer and set param option. */
    DELETE_DEFORMER_AND_SET_PARAM(ReviewedVersions.since("5.0.00")),
    /** Delete deformer original shape option. */
    DELETE_DEFORMER_ORIGINAL_SHAPE(ReviewedVersions.since("5.2.00")),
    /** Delete temporary handler option. */
    DELETE_TEMPORARY_HANDLER(ReviewedVersions.since("5.0.00")),
    /** Deselect invisible and lock objects option. */
    DESELECT_INVISIBLE_AND_LOCK_OBJECTS(ReviewedVersions.since("5.0.00")),
    /** Edit level 1 option. */
    EDIT_LEVEL_1(ReviewedVersions.since("5.0.00")),
    /** Edit level 2 option. */
    EDIT_LEVEL_2(ReviewedVersions.since("5.0.00")),
    /** Edit level 3 option. */
    EDIT_LEVEL_3(ReviewedVersions.since("5.0.00")),
    /** Enable playback cache option. */
    ENABLE_PLAYBACK_CACHE(ReviewedVersions.since("5.2.00")),
    /** Esc option. */
    ESC(ReviewedVersions.since("5.0.00")),
    /** Estimate line width option. */
    ESTIMATE_LINE_WIDTH(ReviewedVersions.since("5.0.00")),
    /** Expand warpdeformer option. */
    EXPAND_WARPDEFORMER(ReviewedVersions.line("5.3")),
    /** Fit art mesh contour option. */
    FIT_ART_MESH_CONTOUR(ReviewedVersions.since("5.0.00")),
    /** Focus on selected objects option. */
    FOCUS_ON_SELECTED_OBJECTS(ReviewedVersions.since("5.0.00")),
    /** Generate raw image from texture atlas option. */
    GENERATE_RAW_IMAGE_FROM_TEXTURE_ATLAS(ReviewedVersions.since("5.0.00")),
    /** Glue bind option. */
    GLUE_BIND(ReviewedVersions.since("5.0.00")),
    /** Glue change enable option. */
    GLUE_CHANGE_ENABLE(ReviewedVersions.since("5.0.00")),
    /** Glue skinning option. */
    GLUE_SKINNING(ReviewedVersions.since("5.0.00")),
    /** Glue unbind option. */
    GLUE_UNBIND(ReviewedVersions.since("5.0.00")),
    /** Half column warp handler option. */
    HALF_COLUMN_WARP_HANDLER(ReviewedVersions.since("5.0.00")),
    /** Half row warp handler option. */
    HALF_ROW_WARP_HANDLER(ReviewedVersions.since("5.0.00")),
    /** Hide object selection option. */
    HIDE_OBJECT_SELECTION(ReviewedVersions.since("5.0.00")),
    /** Hide or restore palette option. */
    HIDE_OR_RESTORE_PALETTE(ReviewedVersions.since("5.0.03")),
    /** Hide parameter bookmark label option. */
    HIDE_PARAMETER_BOOKMARK_LABEL(ReviewedVersions.since("5.0.00")),
    /** Highlight vertices outside of parent deformer option. */
    HIGHLIGHT_VERTICES_OUTSIDE_OF_PARENT_DEFORMER(ReviewedVersions.since("5.0.00")),
    /** High light deformer child option. */
    HIGH_LIGHT_DEFORMER_CHILD(ReviewedVersions.since("5.0.00")),
    /** Insert inter art path points to all option. */
    INSERT_INTER_ART_PATH_POINTS_TO_ALL(ReviewedVersions.since("5.0.00")),
    /** Insert inter art path points to selected points option. */
    INSERT_INTER_ART_PATH_POINTS_TO_SELECTED_POINTS(ReviewedVersions.since("5.0.00")),
    /** Load visible map option. */
    LOAD_VISIBLE_MAP(ReviewedVersions.since("5.0.00")),
    /** Mesh edit connect auto option. */
    MESH_EDIT_CONNECT_AUTO(ReviewedVersions.since("5.0.00")),
    /** Mesh edit reset option. */
    MESH_EDIT_RESET(ReviewedVersions.since("5.3.02")),
    /** Modeling merge points option. */
    MODELING_MERGE_POINTS(ReviewedVersions.since("5.0.00")),
    /** Modeling reflection axis for mesh edit option. */
    MODELING_REFLECTION_AXIS_FOR_MESH_EDIT(ReviewedVersions.since("5.0.00")),
    /** Modeling reflection h option. */
    MODELING_REFLECTION_H(ReviewedVersions.since("5.0.00")),
    /** Modeling reflection v option. */
    MODELING_REFLECTION_V(ReviewedVersions.since("5.0.00")),
    /** Move start option. */
    MOVE_START(ReviewedVersions.since("5.0.00")),
    /** Move start workspace option. */
    MOVE_START_WORKSPACE(ReviewedVersions.since("5.0.00")),
    /** Move tab next option. */
    MOVE_TAB_NEXT(ReviewedVersions.since("5.0.00")),
    /** Move tab prev option. */
    MOVE_TAB_PREV(ReviewedVersions.since("5.0.00")),
    /** Move track indicator option. */
    MOVE_TRACK_INDICATOR(ReviewedVersions.since("5.0.00")),
    /** New model option. */
    NEW_MODEL(ReviewedVersions.since("5.0.00")),
    /** Next frame option. */
    NEXT_FRAME(ReviewedVersions.since("5.0.00")),
    /** Next keyframe option. */
    NEXT_KEYFRAME(ReviewedVersions.since("5.0.00")),
    /** Next onionskin marker option. */
    NEXT_ONIONSKIN_MARKER(ReviewedVersions.since("5.0.00")),
    /** Next timeline marker option. */
    NEXT_TIMELINE_MARKER(ReviewedVersions.since("5.0.00")),
    /** Next track keyframe option. */
    NEXT_TRACK_KEYFRAME(ReviewedVersions.since("5.0.00")),
    /** Not selected object hide option. */
    NOT_SELECTED_OBJECT_HIDE(ReviewedVersions.since("5.0.00")),
    /** Not selected object lock option. */
    NOT_SELECTED_OBJECT_LOCK(ReviewedVersions.since("5.0.00")),
    /** Open about option. */
    OPEN_ABOUT(ReviewedVersions.since("5.0.00")),
    /** Open backup dir option. */
    OPEN_BACKUP_DIR(ReviewedVersions.since("5.0.00")),
    /** Open community page option. */
    OPEN_COMMUNITY_PAGE(ReviewedVersions.since("5.0.00")),
    /** Open download page option. */
    OPEN_DOWNLOAD_PAGE(ReviewedVersions.since("5.0.00")),
    /** Open faq page option. */
    OPEN_FAQ_PAGE(ReviewedVersions.between("5.0.00", "5.2.03")),
    /** Open home page option. */
    OPEN_HOME_PAGE(ReviewedVersions.since("5.0.00")),
    /** Open live2d help page option. */
    OPEN_LIVE2D_HELP_PAGE(ReviewedVersions.since("5.0.00")),
    /** Open log file option. */
    OPEN_LOG_FILE(ReviewedVersions.since("5.0.00")),
    /** Open manual page option. */
    OPEN_MANUAL_PAGE(ReviewedVersions.since("5.0.00")),
    /** Open product page option. */
    OPEN_PRODUCT_PAGE(ReviewedVersions.since("5.0.00")),
    /** Open sample model page option. */
    OPEN_SAMPLE_MODEL_PAGE(ReviewedVersions.since("5.0.00")),
    /** Open store page option. */
    OPEN_STORE_PAGE(ReviewedVersions.since("5.0.00")),
    /** Param controller convert to line param ctrl option. */
    PARAM_CONTROLLER_CONVERT_TO_LINE_PARAM_CTRL(ReviewedVersions.since("5.2.00")),
    /** Param controller line param ctrl reverse direction option. */
    PARAM_CONTROLLER_LINE_PARAM_CTRL_REVERSE_DIRECTION(ReviewedVersions.since("5.2.00")),
    /** Param controller preview bake option. */
    PARAM_CONTROLLER_PREVIEW_BAKE(ReviewedVersions.since("5.2.00")),
    /** Param controller split line param ctrl option. */
    PARAM_CONTROLLER_SPLIT_LINE_PARAM_CTRL(ReviewedVersions.since("5.2.00")),
    /** Part palette cmd change visible guide image option. */
    PART_PALETTE_CMD_CHANGE_VISIBLE_GUIDE_IMAGE(ReviewedVersions.since("5.2.00")),
    /** Paste option. */
    PASTE(ReviewedVersions.since("5.0.00")),
    /** Paste param set option. */
    PASTE_PARAM_SET(ReviewedVersions.since("5.0.00")),
    /** Paste shape option. */
    PASTE_SHAPE(ReviewedVersions.since("5.0.00")),
    /** Pick art mesh alpha for art path option. */
    PICK_ART_MESH_ALPHA_FOR_ART_PATH(ReviewedVersions.since("5.0.00")),
    /** Pick art mesh color for art path option. */
    PICK_ART_MESH_COLOR_FOR_ART_PATH(ReviewedVersions.since("5.0.00")),
    /** Pick art mesh line info option. */
    PICK_ART_MESH_LINE_INFO(ReviewedVersions.since("5.0.00")),
    /** Play stop option. */
    PLAY_STOP(ReviewedVersions.since("5.0.00")),
    /** Preview motionpath animation option. */
    PREVIEW_MOTIONPATH_ANIMATION(ReviewedVersions.since("5.0.00")),
    /** Preview onionskin animator option. */
    PREVIEW_ONIONSKIN_ANIMATOR(ReviewedVersions.since("5.0.00")),
    /** Preview onionskin form animation option. */
    PREVIEW_ONIONSKIN_FORM_ANIMATION(ReviewedVersions.since("5.0.00")),
    /** Preview onionskin modeler option. */
    PREVIEW_ONIONSKIN_MODELER(ReviewedVersions.since("5.0.00")),
    /** Preview reduction ratio 1 option. */
    PREVIEW_REDUCTION_RATIO_1(ReviewedVersions.since("5.0.00")),
    /** Preview reduction ratio 2 option. */
    PREVIEW_REDUCTION_RATIO_2(ReviewedVersions.since("5.0.00")),
    /** Preview reduction ratio 4 option. */
    PREVIEW_REDUCTION_RATIO_4(ReviewedVersions.since("5.0.00")),
    /** Preview reduction ratio 8 option. */
    PREVIEW_REDUCTION_RATIO_8(ReviewedVersions.since("5.0.00")),
    /** Prev frame option. */
    PREV_FRAME(ReviewedVersions.since("5.0.00")),
    /** Prev keyframe option. */
    PREV_KEYFRAME(ReviewedVersions.since("5.0.00")),
    /** Prev onionskin marker option. */
    PREV_ONIONSKIN_MARKER(ReviewedVersions.since("5.0.00")),
    /** Prev timeline marker option. */
    PREV_TIMELINE_MARKER(ReviewedVersions.since("5.0.00")),
    /** Prev track keyframe option. */
    PREV_TRACK_KEYFRAME(ReviewedVersions.since("5.0.00")),
    /** Redo option. */
    REDO(ReviewedVersions.since("5.0.00")),
    /** Reload model option. */
    RELOAD_MODEL(ReviewedVersions.since("5.0.00")),
    /** Remove labels on selected tracks option. */
    REMOVE_LABELS_ON_SELECTED_TRACKS(ReviewedVersions.since("5.0.00")),
    /** Reset current workspace layout option. */
    RESET_CURRENT_WORKSPACE_LAYOUT(ReviewedVersions.since("5.0.00")),
    /** Reset maincanvas option. */
    RESET_MAINCANVAS(ReviewedVersions.since("5.0.00")),
    /** Reshape warp deformer option. */
    RESHAPE_WARP_DEFORMER(ReviewedVersions.since("5.0.00")),
    /** Restore original shape option. */
    RESTORE_ORIGINAL_SHAPE(ReviewedVersions.since("5.0.00")),
    /** Save option. */
    SAVE(ReviewedVersions.since("5.0.00")),
    /** Selected object unlock option. */
    SELECTED_OBJECT_UNLOCK(ReviewedVersions.since("5.0.00")),
    /** Selected object visible option. */
    SELECTED_OBJECT_VISIBLE(ReviewedVersions.since("5.0.00")),
    /** Select all option. */
    SELECT_ALL(ReviewedVersions.since("5.0.00")),
    /** Select child elements of deformer option. */
    SELECT_CHILD_ELEMENTS_OF_DEFORMER(ReviewedVersions.since("5.2.03")),
    /** Select clipped object option. */
    SELECT_CLIPPED_OBJECT(ReviewedVersions.since("5.0.00")),
    /** Select clipping object option. */
    SELECT_CLIPPING_OBJECT(ReviewedVersions.since("5.0.00")),
    /** Select object by current key value option. */
    SELECT_OBJECT_BY_CURRENT_KEY_VALUE(ReviewedVersions.since("5.2.00")),
    /** Select parent deformer option. */
    SELECT_PARENT_DEFORMER(ReviewedVersions.since("5.0.00")),
    /** Setting guides modeling add center option. */
    SETTING_GUIDES_MODELING_ADD_CENTER(ReviewedVersions.line("5.3")),
    /** Setting guides modeling add selected vertices option. */
    SETTING_GUIDES_MODELING_ADD_SELECTED_VERTICES(ReviewedVersions.since("5.0.00")),
    /** Set all views to same display position option. */
    SET_ALL_VIEWS_TO_SAME_DISPLAY_POSITION(ReviewedVersions.since("5.0.00")),
    /** Set default parameters option. */
    SET_DEFAULT_PARAMETERS(ReviewedVersions.since("5.0.00")),
    /** Set end track option. */
    SET_END_TRACK(ReviewedVersions.since("5.0.00")),
    /** Set end workspace option. */
    SET_END_WORKSPACE(ReviewedVersions.since("5.0.00")),
    /** Set same parameters to all selected option. */
    SET_SAME_PARAMETERS_TO_ALL_SELECTED(ReviewedVersions.since("5.0.00")),
    /** Set start track option. */
    SET_START_TRACK(ReviewedVersions.since("5.0.00")),
    /** Set start workspace option. */
    SET_START_WORKSPACE(ReviewedVersions.since("5.0.00")),
    /** Show artmesh point option. */
    SHOW_ARTMESH_POINT(ReviewedVersions.since("5.1.00")),
    /** Show child under warp deformer ctrl mode option. */
    SHOW_CHILD_UNDER_WARP_DEFORMER_CTRL_MODE(ReviewedVersions.since("5.0.00")),
    /** Show default zoom option. */
    SHOW_DEFAULT_ZOOM(ReviewedVersions.line("5.3")),
    /** Show deformer palette option. */
    SHOW_DEFORMER_PALETTE(ReviewedVersions.since("5.0.00")),
    /** Show full scene option. */
    SHOW_FULL_SCENE(ReviewedVersions.line("5.3")),
    /** Show full workspace option. */
    SHOW_FULL_WORKSPACE(ReviewedVersions.since("5.0.00")),
    /** Show gui grid option. */
    SHOW_GUI_GRID(ReviewedVersions.since("5.0.00")),
    /** Show gui guide option. */
    SHOW_GUI_GUIDE(ReviewedVersions.since("5.0.00")),
    /** Show gui guide for modeling option. */
    SHOW_GUI_GUIDE_FOR_MODELING(ReviewedVersions.since("5.0.00")),
    /** Show home dialog option. */
    SHOW_HOME_DIALOG(ReviewedVersions.since("5.1.00")),
    /** Show inspector palette option. */
    SHOW_INSPECTOR_PALETTE(ReviewedVersions.since("5.0.00")),
    /** Show log palette option. */
    SHOW_LOG_PALETTE(ReviewedVersions.since("5.0.00")),
    /** Show model by raw image option. */
    SHOW_MODEL_BY_RAW_IMAGE(ReviewedVersions.since("5.0.00")),
    /** Show model by texture atlas option. */
    SHOW_MODEL_BY_TEXTURE_ATLAS(ReviewedVersions.since("5.0.00")),
    /** Show parameter bookmark form selected attribute option. */
    SHOW_PARAMETER_BOOKMARK_FORM_SELECTED_ATTRIBUTE(ReviewedVersions.since("5.0.00")),
    /** Show parameter palette option. */
    SHOW_PARAMETER_PALETTE(ReviewedVersions.since("5.0.00")),
    /** Show param controller target tracking option. */
    SHOW_PARAM_CONTROLLER_TARGET_TRACKING(ReviewedVersions.since("5.2.00")),
    /** Show param ctrl marker option. */
    SHOW_PARAM_CTRL_MARKER(ReviewedVersions.since("5.2.00")),
    /** Show parts palette option. */
    SHOW_PARTS_PALETTE(ReviewedVersions.since("5.0.00")),
    /** Show popup hovering object option. */
    SHOW_POPUP_HOVERING_OBJECT(ReviewedVersions.since("5.2.03")),
    /** Show project palette option. */
    SHOW_PROJECT_PALETTE(ReviewedVersions.since("5.0.00")),
    /** Show scene palette option. */
    SHOW_SCENE_PALETTE(ReviewedVersions.since("5.0.00")),
    /** Show template palette option. */
    SHOW_TEMPLATE_PALETTE(ReviewedVersions.since("5.0.00")),
    /** Show timeline palette option. */
    SHOW_TIMELINE_PALETTE(ReviewedVersions.since("5.0.00")),
    /** Show tool palette option. */
    SHOW_TOOL_PALETTE(ReviewedVersions.since("5.0.00")),
    /** Show tutorial video option. */
    SHOW_TUTORIAL_VIDEO(ReviewedVersions.since("5.0.00")),
    /** Show user operation option. */
    SHOW_USER_OPERATION(ReviewedVersions.since("5.0.00")),
    /** Show vertex index option. */
    SHOW_VERTEX_INDEX(ReviewedVersions.since("5.0.00")),
    /** Start or end mesh editor option. */
    START_OR_END_MESH_EDITOR(ReviewedVersions.since("5.0.00")),
    /** Store current workspace layout as default option. */
    STORE_CURRENT_WORKSPACE_LAYOUT_AS_DEFAULT(ReviewedVersions.since("5.0.00")),
    /** Stroke mesh edit add segment num option. */
    STROKE_MESH_EDIT_ADD_SEGMENT_NUM(ReviewedVersions.since("5.0.00")),
    /** Stroke mesh edit add width option. */
    STROKE_MESH_EDIT_ADD_WIDTH(ReviewedVersions.since("5.0.00")),
    /** Stroke mesh edit on end edit option. */
    STROKE_MESH_EDIT_ON_END_EDIT(ReviewedVersions.since("5.0.00")),
    /** Stroke mesh edit reduce segment num option. */
    STROKE_MESH_EDIT_REDUCE_SEGMENT_NUM(ReviewedVersions.since("5.0.00")),
    /** Stroke mesh edit reduce width option. */
    STROKE_MESH_EDIT_REDUCE_WIDTH(ReviewedVersions.since("5.0.00")),
    /** Stroke mesh edit toggle type option. */
    STROKE_MESH_EDIT_TOGGLE_TYPE(ReviewedVersions.since("5.0.00")),
    /** Switch edit mode option. */
    SWITCH_EDIT_MODE(ReviewedVersions.since("5.0.00")),
    /** Switch hightlight conflict polygon option. */
    SWITCH_HIGHTLIGHT_CONFLICT_POLYGON(ReviewedVersions.line("5.3")),
    /** Switch loop editing support option. */
    SWITCH_LOOP_EDITING_SUPPORT(ReviewedVersions.since("5.2.00")),
    /** Sync parameters across tabs option. */
    SYNC_PARAMETERS_ACROSS_TABS(ReviewedVersions.since("5.0.05")),
    /** Toggle display boundingbox option. */
    TOGGLE_DISPLAY_BOUNDINGBOX(ReviewedVersions.since("5.0.00")),
    /** Tool mode mesh edit arrow option. */
    TOOL_MODE_MESH_EDIT_ARROW(ReviewedVersions.since("5.0.00")),
    /** Tool mode mesh edit eraser option. */
    TOOL_MODE_MESH_EDIT_ERASER(ReviewedVersions.since("5.0.00")),
    /** Tool mode mesh edit lasso option. */
    TOOL_MODE_MESH_EDIT_LASSO(ReviewedVersions.since("5.0.00")),
    /** Tool mode mesh edit point add option. */
    TOOL_MODE_MESH_EDIT_POINT_ADD(ReviewedVersions.since("5.0.00")),
    /** Tool mode mesh edit point remove option. */
    TOOL_MODE_MESH_EDIT_POINT_REMOVE(ReviewedVersions.since("5.0.00")),
    /** Tool mode mesh edit stroke mesh option. */
    TOOL_MODE_MESH_EDIT_STROKE_MESH(ReviewedVersions.since("5.0.00")),
    /** Tool mode mesh edit subdivide mesh option. */
    TOOL_MODE_MESH_EDIT_SUBDIVIDE_MESH(ReviewedVersions.since("5.0.00")),
    /** Twice column warp handler option. */
    TWICE_COLUMN_WARP_HANDLER(ReviewedVersions.since("5.0.00")),
    /** Twice row warp handler option. */
    TWICE_ROW_WARP_HANDLER(ReviewedVersions.since("5.0.00")),
    /** Unbind art path point to artmesh extension option. */
    UNBIND_ART_PATH_POINT_TO_ARTMESH_EXTENSION(ReviewedVersions.since("5.0.00")),
    /** Unbind art path point to artmesh extension to all option. */
    UNBIND_ART_PATH_POINT_TO_ARTMESH_EXTENSION_TO_ALL(ReviewedVersions.since("5.0.00")),
    /** Undo option. */
    UNDO(ReviewedVersions.since("5.0.00")),
    /** Update deformer original shape option. */
    UPDATE_DEFORMER_ORIGINAL_SHAPE(ReviewedVersions.since("5.2.00")),
    /** Change sync parameter to same model option. */
    CHANGE_SYNC_PARAMETER_TO_SAME_MODEL(ReviewedVersions.between("5.0.00", "5.0.04")),
    /** Change visible guide image option. */
    CHANGE_VISIBLE_GUIDE_IMAGE(ReviewedVersions.since("5.2.00")),
    /** Hide palette option. */
    HIDE_PALETTE(ReviewedVersions.between("5.0.00", "5.0.02")),
    /** Tool mode mesh edit deform brush option. */
    TOOL_MODE_MESH_EDIT_DEFORM_BRUSH(ReviewedVersions.since("5.3.04")),
    /** Deformer palette restrict drag and drop option. */
    DEFORMER_PALETTE_RESTRICT_DRAG_AND_DROP(ReviewedVersions.since("5.2.03")),
    /** Draw order ruler editable option. */
    DRAW_ORDER_RULER_EDITABLE(ReviewedVersions.since("5.2.03")),
    /** Parameter palette restrict drag and drop option. */
    PARAMETER_PALETTE_RESTRICT_DRAG_AND_DROP(ReviewedVersions.since("5.2.03")),
    /** Part palette restrict drag and drop option. */
    PART_PALETTE_RESTRICT_DRAG_AND_DROP(ReviewedVersions.since("5.2.03")),
    /** Reverse timeline display framestep option. */
    REVERSE_TIMELINE_DISPLAY_FRAMESTEP(ReviewedVersions.since("5.2.03")),
    /** Reverse timeline focus row on click option. */
    REVERSE_TIMELINE_FOCUS_ROW_ON_CLICK(ReviewedVersions.since("5.2.03")),
    /** Reverse timeline framestep ignore add or remove option. */
    REVERSE_TIMELINE_FRAMESTEP_IGNORE_ADDORREMOVE(ReviewedVersions.since("5.2.03")),
    /** Reverse timeline operation outside duration option. */
    REVERSE_TIMELINE_OPERATION_OUTSIDE_DURATION(ReviewedVersions.since("5.2.03")),
    /** Brush common shape next option. */
    BRUSH_COMMON_SHAPE_NEXT(ReviewedVersions.line("5.3")),
    /** Brush common shape prev option. */
    BRUSH_COMMON_SHAPE_PREV(ReviewedVersions.line("5.3")),
    /** Create alias option. */
    CREATE_ALIAS(ReviewedVersions.line("5.3")),
    /** Reverse enable draw indicator frame range option. */
    REVERSE_ENABLE_DRAW_INDICATOR_FRAME_RANGE(ReviewedVersions.line("5.3")),
    /** Solo enable apply color option. */
    SOLO_ENABLE_APPLY_COLOR(ReviewedVersions.line("5.3")),
    /** Solo enable apply opacity option. */
    SOLO_ENABLE_APPLY_OPACITY(ReviewedVersions.line("5.3")),
    /** Tool mode deform brush expansion brush option. */
    TOOL_MODE_DEFORM_BRUSH_EXPANSION_BRUSH(ReviewedVersions.line("5.3")),
    /** Paste as copied shape option. */
    PASTE_AS_COPIED_SHAPE(ReviewedVersions.since("5.3.03")),
    /** Play or stop random pose option. */
    PLAY_OR_STOP_RANDOM_POSE(ReviewedVersions.since("5.3.03")),
    /** Reverse timeline enable scroll to param ctrl option. */
    REVERSE_TIMELINE_ENABLE_SCROLL_TO_PARAM_CTRL(ReviewedVersions.since("5.3.03")),
    /** Set current parameter as default option. */
    SET_CURRENT_PARAMETER_AS_DEFAULT(ReviewedVersions.since("5.3.03")),
    /** Tool mode param ctrl target edit option. */
    TOOL_MODE_PARAM_CTRL_TARGET_EDIT(ReviewedVersions.since("5.3.03")),
    /** Palette move here option. */
    PALETTE_MOVE_HERE(ReviewedVersions.since("5.3.04")),
    /** Palette set move target option. */
    PALETTE_SET_MOVE_TARGET(ReviewedVersions.since("5.3.04")),
    /** Solo display mode toggle option. */
    SOLO(ReviewedVersions.since("5.0.00")),
    /** Save temporary snapshot slot 0 option. */
    SAVE_TEMP_SNAP_SHOT_0(ReviewedVersions.since("5.0.00")),
    /** Save temporary snapshot slot 1 option. */
    SAVE_TEMP_SNAP_SHOT_1(ReviewedVersions.since("5.0.00")),
    /** Save temporary snapshot slot 2 option. */
    SAVE_TEMP_SNAP_SHOT_2(ReviewedVersions.since("5.0.00")),
    /** Save temporary snapshot slot 3 option. */
    SAVE_TEMP_SNAP_SHOT_3(ReviewedVersions.since("5.0.00")),
    /** Show or toggle temporary snapshot slot 0 option. */
    SHOW_TEMP_SNAP_SHOT_0(ReviewedVersions.since("5.0.00")),
    /** Show or toggle temporary snapshot slot 1 option. */
    SHOW_TEMP_SNAP_SHOT_1(ReviewedVersions.since("5.0.00")),
    /** Show or toggle temporary snapshot slot 2 option. */
    SHOW_TEMP_SNAP_SHOT_2(ReviewedVersions.since("5.0.00")),
    /** Show or toggle temporary snapshot slot 3 option. */
    SHOW_TEMP_SNAP_SHOT_3(ReviewedVersions.since("5.0.00"));

    private final Set<String> supportedVersions;

    EditorCommand(final Set<String> supportedVersions) {
        this.supportedVersions = Set.copyOf(supportedVersions);
    }

    /**
     * @return the host command identifier: the constant name lowercased and dot-separated
     *     (for example {@code UNDO} becomes {@code undo}), computed with {@code Locale.ROOT} so it
     *     is stable under a Turkish or other locale-sensitive default
     */
    public String id() {
        return name().toLowerCase(java.util.Locale.ROOT).replace('_', '.');
    }

    /**
     * @return the Cubism Editor versions this command was observed on, as an unmodifiable copy
     *     taken at construction; entries include only exact reviewed versions on which the native
     *     command was observed
     */
    public Set<String> supportedVersions() {
        return supportedVersions;
    }

    /**
     * @param cubismVersion an exact Editor version string such as {@code "5.3.02"}; not parsed or
     *     range-matched, only compared for equality
     * @return whether this command is admitted on that version
     */
    public boolean supports(final String cubismVersion) {
        return supportedVersions.contains(cubismVersion);
    }
}
