package dev.turboism.adapter.cubism.editor.history.decoder.basicdata;

import dev.turboism.mapping.verification.selector.EditorHistorySemanticSelectorContract;
import dev.turboism.sdk.cubism.history.HistoryEditContext;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

/**
 * Declarative field-descriptor tables, selector alias sets, and field coverage manifest
 * across all 17 concrete Cubism {@code *_forUndo} and {@code *_forundo} payload classes.
 */
public final class BasicDataFieldCatalog {

    /**
     * Coverage manifest entry for a single {@code *_forUndo} payload class.
     *
     * @param boundHostFields host field names decoded by {@code BasicDataUndoDecoder}
     * @param ignoredHostFields intentionally undecoded host fields mapped to their rationale
     */
    public record FieldCoverageEntry(Set<String> boundHostFields, Map<String, String> ignoredHostFields) {}

    /** Basic-data catalog constant for basic class. */
    public static final String BASIC_CLASS = "cubism.editor-history.semantic.basic-data.class";
    /** Basic-data catalog constant for basic original. */
    public static final String BASIC_ORIGINAL = "cubism.editor-history.semantic.basic-data.original";

    private static final String BASIC_LOCAL_NAME = "cubism.editor-history.semantic.basic-data.local-name";
    private static final String BASIC_VISIBLE = "cubism.editor-history.semantic.basic-data.visible";
    private static final String BASIC_LOCKED = "cubism.editor-history.semantic.basic-data.locked";
    private static final String BASIC_TARGET_DEFORMER_GUID =
            "cubism.editor-history.semantic.basic-data.target-deformer-guid";
    private static final String BASIC_LOCKED_IN_HIERARCHY =
            "cubism.editor-history.semantic.basic-data.locked-in-hierarchy";
    private static final String BASIC_LABEL_COLOR = "cubism.editor-history.semantic.basic-data.label-color";

    /** Basic-data catalog constant for basic affecter class. */
    public static final String BASIC_AFFECTER_CLASS = "cubism.editor-history.semantic.basic-data.affecter.class";

    private static final String BASIC_AFFECTER_ID = "cubism.editor-history.semantic.basic-data.affecter.id";

    /** Basic-data catalog constant for basic deformer class. */
    public static final String BASIC_DEFORMER_CLASS = "cubism.editor-history.semantic.basic-data.deformer.class";

    private static final String BASIC_DEFORMER_ID = "cubism.editor-history.semantic.basic-data.deformer.id";

    /** Basic-data catalog constant for basic drawable class. */
    public static final String BASIC_DRAWABLE_CLASS = "cubism.editor-history.semantic.basic-data.drawable.class";

    private static final String BASIC_DRAWABLE_ID = "cubism.editor-history.semantic.basic-data.drawable.id";
    private static final String BASIC_DRAWABLE_CLIP_GUID_LIST =
            "cubism.editor-history.semantic.basic-data.drawable.clip-guid-list";
    private static final String BASIC_DRAWABLE_INVERT_CLIP =
            "cubism.editor-history.semantic.basic-data.drawable.invert-clipping-mask";

    /** Basic-data catalog constant for basic art mesh class. */
    public static final String BASIC_ART_MESH_CLASS = "cubism.editor-history.semantic.basic-data.art-mesh.class";

    private static final String BASIC_ART_MESH_CULLING = "cubism.editor-history.semantic.basic-data.art-mesh.culling";
    private static final String BASIC_ART_MESH_COLOR_COMP =
            "cubism.editor-history.semantic.basic-data.art-mesh.color-composition";
    private static final String BASIC_ART_MESH_ALPHA_COMP =
            "cubism.editor-history.semantic.basic-data.art-mesh.alpha-composition";
    private static final String BASIC_ART_MESH_USER_DATA =
            "cubism.editor-history.semantic.basic-data.art-mesh.user-data";

    /** Basic-data catalog constant for basic art path class. */
    public static final String BASIC_ART_PATH_CLASS = "cubism.editor-history.semantic.basic-data.art-path.class";

    private static final String BASIC_ART_PATH_DIV_NUM = "cubism.editor-history.semantic.basic-data.art-path.div-num";
    private static final String BASIC_ART_PATH_LINE_ALGO =
            "cubism.editor-history.semantic.basic-data.art-path.line-algorithm";
    private static final String BASIC_ART_PATH_LINE_ALIGN =
            "cubism.editor-history.semantic.basic-data.art-path.line-alignment";
    private static final String BASIC_ART_PATH_BRUSH_GUID =
            "cubism.editor-history.semantic.basic-data.art-path.brush-guid";
    private static final String BASIC_ART_PATH_CLOSED = "cubism.editor-history.semantic.basic-data.art-path.closed";

    /** Basic-data catalog constant for basic warp class. */
    public static final String BASIC_WARP_CLASS = "cubism.editor-history.semantic.basic-data.warp.class";

    private static final String BASIC_WARP_COL = "cubism.editor-history.semantic.basic-data.warp.col";
    private static final String BASIC_WARP_ROW = "cubism.editor-history.semantic.basic-data.warp.row";
    private static final String BASIC_WARP_QUAD_TRANSFORM =
            "cubism.editor-history.semantic.basic-data.warp.quad-transform";

    /** Basic-data catalog constant for basic rotation class. */
    public static final String BASIC_ROTATION_CLASS = "cubism.editor-history.semantic.basic-data.rotation.class";

    private static final String BASIC_ROTATION_BASE_ANGLE =
            "cubism.editor-history.semantic.basic-data.rotation.base-angle";
    private static final String BASIC_ROTATION_USE_BONE_UI =
            "cubism.editor-history.semantic.basic-data.rotation.use-bone-ui";
    private static final String BASIC_ROTATION_HANDLE_LENGTH =
            "cubism.editor-history.semantic.basic-data.rotation.handle-length-on-canvas";
    private static final String BASIC_ROTATION_CIRCLE_RADIUS =
            "cubism.editor-history.semantic.basic-data.rotation.circle-radius-on-canvas";

    /** Basic-data catalog constant for basic part class. */
    public static final String BASIC_PART_CLASS = "cubism.editor-history.semantic.basic-data.part.class";

    private static final String BASIC_PART_ID = "cubism.editor-history.semantic.basic-data.part.id";
    private static final String BASIC_PART_ENABLE_DRAW_ORDER_GROUP =
            "cubism.editor-history.semantic.basic-data.part.enable-draw-order-group";
    private static final String BASIC_PART_DEFAULT_ORDER =
            "cubism.editor-history.semantic.basic-data.part.default-order";
    private static final String BASIC_PART_SKETCH = "cubism.editor-history.semantic.basic-data.part.sketch";
    private static final String BASIC_PART_EDIT_COLOR = "cubism.editor-history.semantic.basic-data.part.edit-color";
    private static final String BASIC_PART_USE_OFFSCREEN =
            "cubism.editor-history.semantic.basic-data.part.use-offscreen";
    private static final String BASIC_PART_CLIP_GUID_LIST =
            "cubism.editor-history.semantic.basic-data.part.clip-guid-list";
    private static final String BASIC_PART_INVERT_CLIP =
            "cubism.editor-history.semantic.basic-data.part.invert-clipping-mask";
    private static final String BASIC_PART_COLOR_COMP =
            "cubism.editor-history.semantic.basic-data.part.color-composition";
    private static final String BASIC_PART_COLOR_OVERLAP =
            "cubism.editor-history.semantic.basic-data.part.color-overlap";

    /** Basic-data catalog constant for basic glue class. */
    public static final String BASIC_GLUE_CLASS = "cubism.editor-history.semantic.basic-data.glue.class";

    private static final String BASIC_GLUE_TARGET_A =
            "cubism.editor-history.semantic.basic-data.glue.target-art-mesh-a";
    private static final String BASIC_GLUE_TARGET_B =
            "cubism.editor-history.semantic.basic-data.glue.target-art-mesh-b";
    private static final String BASIC_GLUE_BIND_VERTEX_UIDS =
            "cubism.editor-history.semantic.basic-data.glue.bind-vertex-uids";
    private static final String BASIC_GLUE_WEIGHTS = "cubism.editor-history.semantic.basic-data.glue.weights";
    private static final String BASIC_GLUE_EDITING = "cubism.editor-history.semantic.basic-data.glue.editing";
    private static final String BASIC_GLUE_TAB_POS = "cubism.editor-history.semantic.basic-data.glue.tab-pos-on-canvas";

    /** Basic-data catalog constant for basic alias class. */
    public static final String BASIC_ALIAS_CLASS = "cubism.editor-history.semantic.basic-data.alias.class";

    private static final String BASIC_ALIAS_ID = "cubism.editor-history.semantic.basic-data.alias.id";
    private static final String BASIC_ALIAS_CLIP_GUID_LIST =
            "cubism.editor-history.semantic.basic-data.alias.clip-guid-list";
    private static final String BASIC_ALIAS_REF_GUID =
            "cubism.editor-history.semantic.basic-data.alias.reference-object-guid";
    private static final String BASIC_ALIAS_USE_OFFSCREEN =
            "cubism.editor-history.semantic.basic-data.alias.use-offscreen";
    private static final String BASIC_ALIAS_INVERT_CLIP =
            "cubism.editor-history.semantic.basic-data.alias.invert-clipping-mask";
    private static final String BASIC_ALIAS_COLOR_COMP =
            "cubism.editor-history.semantic.basic-data.alias.color-composition";
    private static final String BASIC_ALIAS_ALPHA_COMP =
            "cubism.editor-history.semantic.basic-data.alias.alpha-composition";

    /** Basic-data catalog constant for live controllable id. */
    public static final String LIVE_CONTROLLABLE_ID = "cubism.editor-model.parameter-controllable-source.id";

    private static final String LIVE_LOCAL_NAME = "cubism.editor-model.parameter-controllable-source.local-name";
    private static final String LIVE_VISIBLE = "cubism.editor-model.parameter-controllable-source.visible";
    private static final String LIVE_LOCKED = "cubism.editor-model.parameter-controllable-source.locked";
    private static final String LIVE_TARGET_DEFORMER_GUID =
            "cubism.editor-model.parameter-controllable-source.target-deformer-guid";
    private static final String LIVE_LOCKED_IN_HIERARCHY =
            "cubism.editor-model.parameter-controllable-source.locked-in-hierarchy";
    private static final String LIVE_LABEL_COLOR = "cubism.editor-model.parameter-controllable-source.label-color";

    private static final String LIVE_DRAWABLE_INVERT_CLIP = "cubism.editor-model.drawable-source.invert-clipping-mask";
    private static final String LIVE_DRAWABLE_CLIP_GUID_LIST = "cubism.editor-model.art-mesh-source.clip-guid-list";
    /** Basic-data catalog constant for live culling. */
    public static final String LIVE_CULLING = "cubism.editor-model.art-mesh-source.culling";

    private static final String LIVE_ART_MESH_COLOR_COMP = "cubism.editor-model.art-mesh-source.color-composition";
    private static final String LIVE_ART_MESH_ALPHA_COMP = "cubism.editor-model.art-mesh-source.alpha-composition";
    private static final String LIVE_ART_MESH_USER_DATA = "cubism.editor-model.art-mesh-source.user-data";

    private static final String LIVE_ART_PATH_DIV_NUM = "cubism.editor-model.art-path-source.div-num";
    private static final String LIVE_ART_PATH_LINE_ALGO = "cubism.editor-model.art-path-source.line-algorithm";
    private static final String LIVE_ART_PATH_LINE_ALIGN = "cubism.editor-model.art-path-source.line-alignment";
    private static final String LIVE_ART_PATH_BRUSH_GUID = "cubism.editor-model.art-path-source.brush-guid";
    private static final String LIVE_ART_PATH_CLOSED = "cubism.editor-model.art-path-source.closed";

    private static final String LIVE_WARP_COL = "cubism.editor-model.warp-source.col";
    private static final String LIVE_WARP_ROW = "cubism.editor-model.warp-source.row";
    private static final String LIVE_WARP_QUAD_TRANSFORM = "cubism.editor-model.warp-source.quad-transform";

    private static final String LIVE_ROTATION_BASE_ANGLE = "cubism.editor-model.rotation-source.base-angle";
    private static final String LIVE_ROTATION_USE_BONE_UI = "cubism.editor-model.rotation-source.use-bone-ui";
    private static final String LIVE_ROTATION_HANDLE_LENGTH =
            "cubism.editor-model.rotation-source.handle-length-on-canvas";
    private static final String LIVE_ROTATION_CIRCLE_RADIUS =
            "cubism.editor-model.rotation-source.circle-radius-on-canvas";

    private static final String LIVE_PART_ID = "cubism.editor-model.part-source.id";
    private static final String LIVE_PART_ENABLE_DRAW_ORDER_GROUP =
            "cubism.editor-model.part-source.enable-draw-order-group";
    private static final String LIVE_PART_DEFAULT_ORDER = "cubism.editor-model.part-source.default-order";
    private static final String LIVE_PART_SKETCH = "cubism.editor-model.part-source.sketch";
    private static final String LIVE_PART_EDIT_COLOR = "cubism.editor-model.part-source.edit-color";
    private static final String LIVE_PART_USE_OFFSCREEN = "cubism.editor-model.part-source.use-offscreen";
    private static final String LIVE_PART_CLIP_GUID_LIST = "cubism.editor-model.part-source.clip-guid-list";
    private static final String LIVE_PART_INVERT_CLIP = "cubism.editor-model.part-source.invert-clipping-mask";
    private static final String LIVE_PART_COLOR_COMP = "cubism.editor-model.part-source.color-composition";
    private static final String LIVE_PART_ALPHA_COMP = "cubism.editor-model.part-source.alpha-composition";

    private static final String LIVE_GLUE_TARGET_A = "cubism.editor-model.glue-source.target-art-mesh-a";
    private static final String LIVE_GLUE_TARGET_B = "cubism.editor-model.glue-source.target-art-mesh-b";
    private static final String LIVE_GLUE_BIND_VERTEX_UIDS = "cubism.editor-model.glue-source.bind-vertex-uids";
    private static final String LIVE_GLUE_WEIGHTS = "cubism.editor-model.glue-source.weights";
    private static final String LIVE_GLUE_EDITING = "cubism.editor-model.glue-source.editing";
    private static final String LIVE_GLUE_TAB_POS = "cubism.editor-model.glue-source.tab-pos-on-canvas";

    private static final String LIVE_ALIAS_CLIP_GUID_LIST = "cubism.editor-model.alias-source.clip-guid-list";
    private static final String LIVE_ALIAS_REF_GUID = "cubism.editor-model.alias-source.reference-object-guid";
    private static final String LIVE_ALIAS_USE_OFFSCREEN = "cubism.editor-model.alias-source.use-offscreen";
    private static final String LIVE_ALIAS_INVERT_CLIP = "cubism.editor-model.alias-source.invert-clipping-mask";
    private static final String LIVE_ALIAS_COLOR_COMP = "cubism.editor-model.alias-source.color-composition";
    private static final String LIVE_ALIAS_ALPHA_COMP = "cubism.editor-model.alias-source.alpha-composition";

    /** Basic-data catalog constant for topology class. */
    public static final String TOPOLOGY_CLASS = "cubism.editor-history.semantic.art-mesh-topology.class";
    /** Basic-data catalog constant for topology original. */
    public static final String TOPOLOGY_ORIGINAL = "cubism.editor-history.semantic.art-mesh-topology.original";
    /** Basic-data catalog constant for topology positions. */
    public static final String TOPOLOGY_POSITIONS = "cubism.editor-history.semantic.art-mesh-topology.positions";
    /** Basic-data catalog constant for topology indices. */
    public static final String TOPOLOGY_INDICES = "cubism.editor-history.semantic.art-mesh-topology.indices";
    /** Basic-data catalog constant for topology UVs. */
    public static final String TOPOLOGY_UVS = "cubism.editor-history.semantic.art-mesh-topology.uvs";
    /** Basic-data catalog constant for topology culling. */
    public static final String TOPOLOGY_CULLING = "cubism.editor-history.semantic.art-mesh-topology.culling";
    /** Basic-data catalog constant for live mesh positions. */
    public static final String LIVE_MESH_POSITIONS = "cubism.editor-model.art-mesh-source.positions";
    /** Basic-data catalog constant for live mesh indices. */
    public static final String LIVE_MESH_INDICES = "cubism.editor-model.art-mesh-source.indices";
    /** Basic-data catalog constant for live mesh UVs. */
    public static final String LIVE_MESH_UVS = "cubism.editor-model.art-mesh-source.uvs";

    /** Basic-data catalog constant for brush undo class. */
    public static final String BRUSH_UNDO_CLASS = "cubism.editor-history.semantic.art-path-brush-undo.class";
    /** Basic-data catalog constant for brush undo original. */
    public static final String BRUSH_UNDO_ORIGINAL = "cubism.editor-history.semantic.art-path-brush-undo.original";

    private static final String BRUSH_UNDO_ID = "cubism.editor-history.semantic.art-path-brush-undo.id";
    private static final String BRUSH_UNDO_NAME = "cubism.editor-history.semantic.art-path-brush-undo.name";
    private static final String BRUSH_UNDO_CURVE_TYPE =
            "cubism.editor-history.semantic.art-path-brush-undo.drawing-curve-type";
    private static final String BRUSH_UNDO_WIDTH_COEFF =
            "cubism.editor-history.semantic.art-path-brush-undo.width-coefficient";
    private static final String BRUSH_UNDO_TEXTURE_UV =
            "cubism.editor-history.semantic.art-path-brush-undo.texture-uv-data";
    private static final String BRUSH_UNDO_FIX_WIDTH =
            "cubism.editor-history.semantic.art-path-brush-undo.fix-width-data";
    private static final String BRUSH_UNDO_SPRITE = "cubism.editor-history.semantic.art-path-brush-undo.sprite-data";
    private static final String BRUSH_UNDO_TEXTURE_INPUT =
            "cubism.editor-history.semantic.art-path-brush-undo.texture-input";

    private static final String LIVE_BRUSH_ID = "cubism.editor-model.art-path-brush.id";
    private static final String LIVE_BRUSH_NAME = "cubism.editor-model.art-path-brush.name";
    private static final String LIVE_BRUSH_CURVE_TYPE = "cubism.editor-model.art-path-brush.drawing-curve-type";
    private static final String LIVE_BRUSH_WIDTH_COEFF = "cubism.editor-model.art-path-brush.width-coefficient";
    private static final String LIVE_BRUSH_TEXTURE_UV = "cubism.editor-model.art-path-brush.texture-uv-data";
    private static final String LIVE_BRUSH_FIX_WIDTH = "cubism.editor-model.art-path-brush.fix-width-data";
    private static final String LIVE_BRUSH_SPRITE = "cubism.editor-model.art-path-brush.sprite-data";
    private static final String LIVE_BRUSH_TEXTURE_INPUT = "cubism.editor-model.art-path-brush.texture-input";

    /** Basic-data catalog constant for scene basic class. */
    public static final String SCENE_BASIC_CLASS = "cubism.editor-history.semantic.scene-basic-data.class";
    /** Basic-data catalog constant for scene basic original. */
    public static final String SCENE_BASIC_ORIGINAL = "cubism.editor-history.semantic.scene-basic-data.original";

    private static final String SCENE_BASIC_NAME = "cubism.editor-history.semantic.scene-basic-data.scene-name";
    private static final String SCENE_BASIC_TAG = "cubism.editor-history.semantic.scene-basic-data.tag";
    private static final String SCENE_BASIC_LOCK_MARKER = "cubism.editor-history.semantic.scene-basic-data.lock-marker";
    private static final String SCENE_BASIC_LOCK_ONION =
            "cubism.editor-history.semantic.scene-basic-data.lock-onion-skin-marker";
    private static final String SCENE_BASIC_PARAM_CURVE =
            "cubism.editor-history.semantic.scene-basic-data.default-parameter-curve-type";
    private static final String SCENE_BASIC_PART_CURVE =
            "cubism.editor-history.semantic.scene-basic-data.default-part-curve-type";
    private static final String SCENE_BASIC_FIX_ASPECT = "cubism.editor-history.semantic.scene-basic-data.fix-aspect";
    private static final String SCENE_BASIC_TARGET_VER =
            "cubism.editor-history.semantic.scene-basic-data.target-version";
    private static final String SCENE_BASIC_EXPORT_MOTION =
            "cubism.editor-history.semantic.scene-basic-data.export-motion-file";
    private static final String SCENE_BASIC_CANVAS = "cubism.editor-history.semantic.scene-basic-data.canvas";
    private static final String SCENE_BASIC_MARKER = "cubism.editor-history.semantic.scene-basic-data.marker";
    private static final String SCENE_BASIC_ONION_SKIN_MARKER =
            "cubism.editor-history.semantic.scene-basic-data.onion-skin-marker";
    private static final String SCENE_BASIC_MOVIE_INFO = "cubism.editor-history.semantic.scene-basic-data.movie-info";
    private static final String SCENE_BASIC_LOOP_ASSIST =
            "cubism.editor-history.semantic.scene-basic-data.loop-motion-edit-assist";

    private static final String LIVE_SCENE_NAME = "cubism.editor-model.scene-source.scene-name";
    private static final String LIVE_SCENE_TAG = "cubism.editor-model.scene-source.tag";
    private static final String LIVE_SCENE_LOCK_MARKER = "cubism.editor-model.scene-source.lock-marker";
    private static final String LIVE_SCENE_LOCK_ONION = "cubism.editor-model.scene-source.lock-onion-skin-marker";
    private static final String LIVE_SCENE_PARAM_CURVE = "cubism.editor-model.scene-source.default-curve-type";
    private static final String LIVE_SCENE_PART_CURVE = "cubism.editor-model.scene-source.default-part-curve-type";
    private static final String LIVE_SCENE_FIX_ASPECT = "cubism.editor-model.scene-source.fix-aspect";
    private static final String LIVE_SCENE_TARGET_VER = "cubism.editor-model.scene-source.target-version";
    private static final String LIVE_SCENE_EXPORT_MOTION = "cubism.editor-model.scene-source.export-motion-file";
    private static final String LIVE_SCENE_CANVAS = "cubism.editor-model.scene-source.canvas";
    private static final String LIVE_SCENE_MARKER = "cubism.editor-model.scene-source.marker";
    private static final String LIVE_SCENE_ONION_SKIN_MARKER = "cubism.editor-model.scene-source.onion-skin-marker";
    private static final String LIVE_SCENE_MOVIE_INFO = "cubism.editor-model.scene-source.movie-info";
    private static final String LIVE_SCENE_LOOP_ASSIST = "cubism.editor-model.scene-source.loop-motion-edit-assist";

    /** Basic-data catalog constant for scene sel class. */
    public static final String SCENE_SEL_CLASS = "cubism.editor-history.semantic.scene-selection-info.class";
    /** Basic-data catalog constant for scene sel original. */
    public static final String SCENE_SEL_ORIGINAL = "cubism.editor-history.semantic.scene-selection-info.original";

    private static final String SCENE_SEL_START_FRAME =
            "cubism.editor-history.semantic.scene-selection-info.select-start-frame";
    private static final String SCENE_SEL_END_FRAME =
            "cubism.editor-history.semantic.scene-selection-info.select-end-frame";
    private static final String SCENE_SEL_START_ROW =
            "cubism.editor-history.semantic.scene-selection-info.select-start-row";
    private static final String SCENE_SEL_END_ROW =
            "cubism.editor-history.semantic.scene-selection-info.select-end-row";
    private static final String SCENE_SEL_ABS_START =
            "cubism.editor-history.semantic.scene-selection-info.absolute-range-start";
    private static final String SCENE_SEL_ABS_END =
            "cubism.editor-history.semantic.scene-selection-info.absolute-range-end";
    private static final String SCENE_SEL_TRACK = "cubism.editor-history.semantic.scene-selection-info.selected-track";
    private static final String SCENE_SEL_DRAG_ON = "cubism.editor-history.semantic.scene-selection-info.drag-on";
    private static final String SCENE_SEL_CUR_FRAME =
            "cubism.editor-history.semantic.scene-selection-info.current-frame-pos";
    private static final String SCENE_SEL_PREV_FRAME =
            "cubism.editor-history.semantic.scene-selection-info.previous-frame-pos";
    /** Basic-data catalog constant for live scene timeline info. */
    public static final String LIVE_SCENE_TIMELINE_INFO = "cubism.editor-model.scene-source.timeline-info";

    private static final String LIVE_TL_START_FRAME = "cubism.editor-model.scene-timeline-info.select-start-frame";
    private static final String LIVE_TL_END_FRAME = "cubism.editor-model.scene-timeline-info.select-end-frame";
    private static final String LIVE_TL_START_ROW = "cubism.editor-model.scene-timeline-info.select-start-row";
    private static final String LIVE_TL_END_ROW = "cubism.editor-model.scene-timeline-info.select-end-row";
    private static final String LIVE_TL_ABS_START = "cubism.editor-model.scene-timeline-info.absolute-range-start";
    private static final String LIVE_TL_ABS_END = "cubism.editor-model.scene-timeline-info.absolute-range-end";
    private static final String LIVE_TL_TRACK = "cubism.editor-model.scene-timeline-info.selected-track";
    private static final String LIVE_TL_DRAG_ON = "cubism.editor-model.scene-timeline-info.drag-on";
    private static final String LIVE_TL_CUR_FRAME = "cubism.editor-model.scene-timeline-info.current-frame-pos";
    private static final String LIVE_TL_PREV_FRAME = "cubism.editor-model.scene-timeline-info.previous-frame-pos";

    /** Basic-data catalog constant for track basic class. */
    public static final String TRACK_BASIC_CLASS = "cubism.editor-history.semantic.track-basic-data.class";
    /** Basic-data catalog constant for track basic original. */
    public static final String TRACK_BASIC_ORIGINAL = "cubism.editor-history.semantic.track-basic-data.original";

    private static final String TRACK_BASIC_NAME = "cubism.editor-history.semantic.track-basic-data.name";
    private static final String TRACK_BASIC_START = "cubism.editor-history.semantic.track-basic-data.start";
    private static final String TRACK_BASIC_OFFSET = "cubism.editor-history.semantic.track-basic-data.internal-offset";
    private static final String TRACK_BASIC_DURATION = "cubism.editor-history.semantic.track-basic-data.duration";
    private static final String TRACK_BASIC_EDITABLE = "cubism.editor-history.semantic.track-basic-data.editable";
    private static final String TRACK_BASIC_VISIBLE = "cubism.editor-history.semantic.track-basic-data.visible";
    private static final String TRACK_BASIC_MUTE = "cubism.editor-history.semantic.track-basic-data.mute";
    private static final String TRACK_BASIC_GUIDE = "cubism.editor-history.semantic.track-basic-data.guide";
    private static final String TRACK_BASIC_USER_DATA = "cubism.editor-history.semantic.track-basic-data.user-data";
    private static final String TRACK_BASIC_START_FRAME = "cubism.editor-history.semantic.track-basic-data.start-frame";
    private static final String LIVE_TRACK_NAME = "cubism.editor-model.track-source.name";
    private static final String LIVE_TRACK_START = "cubism.editor-model.track-source.start";
    private static final String LIVE_TRACK_OFFSET = "cubism.editor-model.track-source.internal-offset";
    private static final String LIVE_TRACK_DURATION = "cubism.editor-model.track-source.duration";
    private static final String LIVE_TRACK_EDITABLE = "cubism.editor-model.track-source.editable";
    private static final String LIVE_TRACK_VISIBLE = "cubism.editor-model.track-source.visible";
    private static final String LIVE_TRACK_MUTE = "cubism.editor-model.track-source.mute";
    private static final String LIVE_TRACK_GUIDE = "cubism.editor-model.track-source.guide";
    /** Basic-data catalog constant for live track guid. */
    public static final String LIVE_TRACK_GUID = "cubism.editor-model.track-source.guid";

    private static final String LIVE_TRACK_USER_DATA = "cubism.editor-model.track-source.user-data";
    private static final String LIVE_SOUND_TRACK_CLASS = "cubism.editor-model.sound-track.class";
    private static final String LIVE_SOUND_TRACK_START_FRAME = "cubism.editor-model.sound-track.start-frame";

    /** Basic-data catalog constant for track form anim class. */
    public static final String TRACK_FORM_ANIM_CLASS = "cubism.editor-history.semantic.track-form-animation.class";
    /** Basic-data catalog constant for track form anim original. */
    public static final String TRACK_FORM_ANIM_ORIGINAL =
            "cubism.editor-history.semantic.track-form-animation.original";
    /** Basic-data catalog constant for track form anim set. */
    public static final String TRACK_FORM_ANIM_SET =
            "cubism.editor-history.semantic.track-form-animation.form-animation-set";
    /** Basic-data catalog constant for track form anim edit effect. */
    public static final String TRACK_FORM_ANIM_EDIT_EFFECT =
            "cubism.editor-history.semantic.track-form-animation.form-edit-effect";
    /** Basic-data catalog constant for live track model class. */
    public static final String LIVE_TRACK_MODEL_CLASS = "cubism.editor-model.track-model.class";
    /** Basic-data catalog constant for live track form anim set. */
    public static final String LIVE_TRACK_FORM_ANIM_SET = "cubism.editor-model.track-model.form-animation-set";
    /** Basic-data catalog constant for live track form edit. */
    public static final String LIVE_TRACK_FORM_EDIT = "cubism.editor-model.track-model.form-edit";
    /** Basic-data catalog constant for form edit apply. */
    public static final String FORM_EDIT_APPLY = "cubism.editor-model.effect-form-edit.apply-edit-result";
    /** Basic-data catalog constant for form edit local. */
    public static final String FORM_EDIT_LOCAL = "cubism.editor-model.effect-form-edit.local-form-animation";
    /** Basic-data catalog constant for form edit flatten. */
    public static final String FORM_EDIT_FLATTEN = "cubism.editor-model.effect-form-edit.flatten-view";
    /** Basic-data catalog constant for form anim set map. */
    public static final String FORM_ANIM_SET_MAP = "cubism.editor-model.form-animation-set.form-map";
    /** Basic-data catalog constant for form key forms keyframes. */
    public static final String FORM_KEY_FORMS_KEYFRAMES = "cubism.editor-model.form-key-forms.keyframes";

    /** Basic-data catalog constant for id value. */
    public static final String ID_VALUE = "cubism.editor-model.id.value";
    /** Basic-data catalog constant for part id value. */
    public static final String PART_ID_VALUE = "cubism.editor-model.part-id.value";
    /** Basic-data catalog constant for guid value. */
    public static final String GUID_VALUE = "cubism.editor-model.guid.value";

    /** Basic-data catalog constant for color red. */
    public static final String COLOR_RED = "cubism.editor-model.color.red";
    /** Basic-data catalog constant for color green. */
    public static final String COLOR_GREEN = "cubism.editor-model.color.green";
    /** Basic-data catalog constant for color blue. */
    public static final String COLOR_BLUE = "cubism.editor-model.color.blue";
    /** Basic-data catalog constant for color alpha. */
    public static final String COLOR_ALPHA = "cubism.editor-model.color.alpha";

    private static final Set<String> COLOR_EXTRA = Set.of(COLOR_RED, COLOR_GREEN, COLOR_BLUE, COLOR_ALPHA);

    /** Basic-data catalog constant for label color type. */
    public static final String LABEL_COLOR_TYPE = "cubism.editor-model.label-color.label-type";
    /** Basic-data catalog constant for label color color. */
    public static final String LABEL_COLOR_COLOR = "cubism.editor-model.label-color.color";
    /** Basic-data catalog constant for label color customized. */
    public static final String LABEL_COLOR_CUSTOMIZED = "cubism.editor-model.label-color.customized-color";

    private static final Set<String> LABEL_COLOR_EXTRA = Set.of(
            LABEL_COLOR_TYPE,
            LABEL_COLOR_COLOR,
            LABEL_COLOR_CUSTOMIZED,
            COLOR_RED,
            COLOR_GREEN,
            COLOR_BLUE,
            COLOR_ALPHA);

    /** Basic-data catalog constant for vector x. */
    public static final String VECTOR_X = "cubism.editor-model.vector.x";
    /** Basic-data catalog constant for vector y. */
    public static final String VECTOR_Y = "cubism.editor-model.vector.y";

    private static final Set<String> VECTOR_EXTRA = Set.of(VECTOR_X, VECTOR_Y);

    /** Basic-data catalog constant for image canvas width. */
    public static final String IMAGE_CANVAS_WIDTH = "cubism.editor-model.image-canvas.width";
    /** Basic-data catalog constant for image canvas height. */
    public static final String IMAGE_CANVAS_HEIGHT = "cubism.editor-model.image-canvas.height";
    /** Basic-data catalog constant for image canvas background. */
    public static final String IMAGE_CANVAS_BACKGROUND = "cubism.editor-model.image-canvas.background";

    private static final Set<String> IMAGE_CANVAS_EXTRA = Set.of(
            IMAGE_CANVAS_WIDTH,
            IMAGE_CANVAS_HEIGHT,
            IMAGE_CANVAS_BACKGROUND,
            COLOR_RED,
            COLOR_GREEN,
            COLOR_BLUE,
            COLOR_ALPHA);

    /** Basic-data catalog constant for movie info width. */
    public static final String MOVIE_INFO_WIDTH = "cubism.editor-model.movie-info.width";
    /** Basic-data catalog constant for movie info height. */
    public static final String MOVIE_INFO_HEIGHT = "cubism.editor-model.movie-info.height";
    /** Basic-data catalog constant for movie info fps. */
    public static final String MOVIE_INFO_FPS = "cubism.editor-model.movie-info.fps";
    /** Basic-data catalog constant for movie info duration. */
    public static final String MOVIE_INFO_DURATION = "cubism.editor-model.movie-info.duration";
    /** Basic-data catalog constant for movie info start frame. */
    public static final String MOVIE_INFO_START_FRAME = "cubism.editor-model.movie-info.start-frame";
    /** Basic-data catalog constant for movie info loop motion. */
    public static final String MOVIE_INFO_LOOP_MOTION = "cubism.editor-model.movie-info.loop-motion";
    /** Basic-data catalog constant for movie info ws start. */
    public static final String MOVIE_INFO_WS_START = "cubism.editor-model.movie-info.workspace-start";
    /** Basic-data catalog constant for movie info ws end. */
    public static final String MOVIE_INFO_WS_END = "cubism.editor-model.movie-info.workspace-end";

    private static final Set<String> MOVIE_INFO_EXTRA = Set.of(
            MOVIE_INFO_WIDTH,
            MOVIE_INFO_HEIGHT,
            MOVIE_INFO_FPS,
            MOVIE_INFO_DURATION,
            MOVIE_INFO_START_FRAME,
            MOVIE_INFO_LOOP_MOTION,
            MOVIE_INFO_WS_START,
            MOVIE_INFO_WS_END);

    /** Basic-data catalog constant for tex uv in start. */
    public static final String TEX_UV_IN_START = "cubism.editor-model.art-path-texture-uv-data.in-start";
    /** Basic-data catalog constant for tex uv repeat start. */
    public static final String TEX_UV_REPEAT_START = "cubism.editor-model.art-path-texture-uv-data.repeat-start";
    /** Basic-data catalog constant for tex uv repeat end. */
    public static final String TEX_UV_REPEAT_END = "cubism.editor-model.art-path-texture-uv-data.repeat-end";
    /** Basic-data catalog constant for tex uv out end. */
    public static final String TEX_UV_OUT_END = "cubism.editor-model.art-path-texture-uv-data.out-end";
    /** Basic-data catalog constant for tex uv up. */
    public static final String TEX_UV_UP = "cubism.editor-model.art-path-texture-uv-data.up";
    /** Basic-data catalog constant for tex uv up inter. */
    public static final String TEX_UV_UP_INTER = "cubism.editor-model.art-path-texture-uv-data.up-inter";
    /** Basic-data catalog constant for tex uv center. */
    public static final String TEX_UV_CENTER = "cubism.editor-model.art-path-texture-uv-data.center";
    /** Basic-data catalog constant for tex uv down inter. */
    public static final String TEX_UV_DOWN_INTER = "cubism.editor-model.art-path-texture-uv-data.down-inter";
    /** Basic-data catalog constant for tex uv down. */
    public static final String TEX_UV_DOWN = "cubism.editor-model.art-path-texture-uv-data.down";

    private static final Set<String> TEX_UV_EXTRA = Set.of(
            TEX_UV_IN_START,
            TEX_UV_REPEAT_START,
            TEX_UV_REPEAT_END,
            TEX_UV_OUT_END,
            TEX_UV_UP,
            TEX_UV_UP_INTER,
            TEX_UV_CENTER,
            TEX_UV_DOWN_INTER,
            TEX_UV_DOWN);

    /** Basic-data catalog constant for fix width up. */
    public static final String FIX_WIDTH_UP = "cubism.editor-model.art-path-fix-width-data.up-fixed-width";
    /** Basic-data catalog constant for fix width down. */
    public static final String FIX_WIDTH_DOWN = "cubism.editor-model.art-path-fix-width-data.down-fixed-width";

    private static final Set<String> FIX_WIDTH_EXTRA = Set.of(FIX_WIDTH_UP, FIX_WIDTH_DOWN);

    /** Basic-data catalog constant for sprite density. */
    public static final String SPRITE_DENSITY = "cubism.editor-model.art-path-sprite-data.density";
    /** Basic-data catalog constant for sprite mag. */
    public static final String SPRITE_MAG = "cubism.editor-model.art-path-sprite-data.use-texture-magnification";
    /** Basic-data catalog constant for sprite atlas size. */
    public static final String SPRITE_ATLAS_SIZE = "cubism.editor-model.art-path-sprite-data.atlas-size-info";
    /** Basic-data catalog constant for sprite atlas uv. */
    public static final String SPRITE_ATLAS_UV = "cubism.editor-model.art-path-sprite-data.atlas-uv-info";

    private static final Set<String> SPRITE_EXTRA =
            Set.of(SPRITE_DENSITY, SPRITE_MAG, SPRITE_ATLAS_SIZE, SPRITE_ATLAS_UV);

    /** Basic-data catalog constant for tex input state. */
    public static final String TEX_INPUT_STATE = "cubism.editor-model.art-path-brush-texture-input.texture-state";
    /** Basic-data catalog constant for tex input color comp. */
    public static final String TEX_INPUT_COLOR_COMP =
            "cubism.editor-model.art-path-brush-texture-input.color-composition";
    /** Basic-data catalog constant for tex input inputs. */
    public static final String TEX_INPUT_INPUTS = "cubism.editor-model.art-path-brush-texture-input.inputs";

    private static final Set<String> TEX_INPUT_EXTRA = Set.of(TEX_INPUT_STATE, TEX_INPUT_COLOR_COMP, TEX_INPUT_INPUTS);

    /** Basic-data catalog constant for diagnostic unchanged. */
    public static final String DIAGNOSTIC_UNCHANGED = "history.detail.unchanged-basic-data";
    /** Basic-data catalog constant for diagnostic post unavailable. */
    public static final String DIAGNOSTIC_POST_UNAVAILABLE = "history.detail.post-state-unavailable";
    /** Basic-data catalog constant for diagnostic target unresolved. */
    public static final String DIAGNOSTIC_TARGET_UNRESOLVED = "history.target-unresolved";
    /** Basic-data catalog constant for diagnostic value unsupported. */
    public static final String DIAGNOSTIC_VALUE_UNSUPPORTED = "history.detail.value-unsupported";

    static final int COORDINATES_PER_VERTEX = 2;
    static final int INDICES_PER_TRIANGLE = 3;
    /** Basic-data catalog constant for object context. */
    public static final HistoryEditContext OBJECT_CONTEXT =
            new HistoryEditContext(HistoryEditContext.Kind.OBJECT, Optional.empty(), List.of());

    /** Basic-data catalog constant for base controllable fields. */
    public static final List<BasicDataFieldSpec> BASE_CONTROLLABLE_FIELDS = List.of(
            field("name", "localName", BASIC_LOCAL_NAME, LIVE_LOCAL_NAME, "STRING"),
            field("visible", "isVisible", BASIC_VISIBLE, LIVE_VISIBLE, "BOOLEAN"),
            field("locked", "isLocked", BASIC_LOCKED, LIVE_LOCKED, "BOOLEAN"),
            field(
                    "targetDeformer",
                    "targetDeformerGuid",
                    BASIC_TARGET_DEFORMER_GUID,
                    LIVE_TARGET_DEFORMER_GUID,
                    "GUID",
                    Set.of(GUID_VALUE)),
            field(
                    "lockedInHierarchy",
                    "_isLockedInHierarchy",
                    BASIC_LOCKED_IN_HIERARCHY,
                    LIVE_LOCKED_IN_HIERARCHY,
                    "BOOLEAN"),
            field("labelColor", "labelColor", BASIC_LABEL_COLOR, LIVE_LABEL_COLOR, "LABEL_COLOR", LABEL_COLOR_EXTRA));

    /** Basic-data catalog constant for drawable fields. */
    public static final List<BasicDataFieldSpec> DRAWABLE_FIELDS = concat(
            BASE_CONTROLLABLE_FIELDS,
            List.of(
                    field("id", "id", BASIC_DRAWABLE_ID, LIVE_CONTROLLABLE_ID, "ID", Set.of(ID_VALUE)),
                    field(
                            "clippingMasks",
                            "clipGuidList",
                            BASIC_DRAWABLE_CLIP_GUID_LIST,
                            LIVE_DRAWABLE_CLIP_GUID_LIST,
                            "CLIP_GUID_LIST",
                            Set.of(GUID_VALUE)),
                    field(
                            "invertClippingMask",
                            "invertClippingMask",
                            BASIC_DRAWABLE_INVERT_CLIP,
                            LIVE_DRAWABLE_INVERT_CLIP,
                            "BOOLEAN")));

    /** Basic-data catalog constant for art mesh fields. */
    public static final List<BasicDataFieldSpec> ART_MESH_FIELDS = concat(
            DRAWABLE_FIELDS,
            List.of(
                    field("culling", "culling", BASIC_ART_MESH_CULLING, LIVE_CULLING, "BOOLEAN"),
                    field(
                            "colorComposition",
                            "colorComposition",
                            BASIC_ART_MESH_COLOR_COMP,
                            LIVE_ART_MESH_COLOR_COMP,
                            "ENUM"),
                    field(
                            "alphaComposition",
                            "alphaComposition",
                            BASIC_ART_MESH_ALPHA_COMP,
                            LIVE_ART_MESH_ALPHA_COMP,
                            "ENUM"),
                    field(
                            "userData",
                            "userData",
                            BASIC_ART_MESH_USER_DATA,
                            LIVE_ART_MESH_USER_DATA,
                            "NULLABLE_STRING")));

    /** Basic-data catalog constant for art path fields. */
    public static final List<BasicDataFieldSpec> ART_PATH_FIELDS = concat(
            DRAWABLE_FIELDS,
            List.of(
                    field("divNum", "divNum", BASIC_ART_PATH_DIV_NUM, LIVE_ART_PATH_DIV_NUM, "INTEGER"),
                    field("lineAlgorithm", "lineAlgorithm", BASIC_ART_PATH_LINE_ALGO, LIVE_ART_PATH_LINE_ALGO, "ENUM"),
                    field(
                            "lineAlignment",
                            "lineAlignment",
                            BASIC_ART_PATH_LINE_ALIGN,
                            LIVE_ART_PATH_LINE_ALIGN,
                            "ENUM"),
                    field(
                            "brushGuid",
                            "brushGuid",
                            BASIC_ART_PATH_BRUSH_GUID,
                            LIVE_ART_PATH_BRUSH_GUID,
                            "GUID",
                            Set.of(GUID_VALUE)),
                    field("closed", "isClosed", BASIC_ART_PATH_CLOSED, LIVE_ART_PATH_CLOSED, "BOOLEAN")));

    /** Basic-data catalog constant for deformer fields. */
    public static final List<BasicDataFieldSpec> DEFORMER_FIELDS = concat(
            BASE_CONTROLLABLE_FIELDS,
            List.of(field("id", "id", BASIC_DEFORMER_ID, LIVE_CONTROLLABLE_ID, "ID", Set.of(ID_VALUE))));

    /** Basic-data catalog constant for affecter fields. */
    public static final List<BasicDataFieldSpec> AFFECTER_FIELDS = concat(
            BASE_CONTROLLABLE_FIELDS,
            List.of(field("id", "id", BASIC_AFFECTER_ID, LIVE_CONTROLLABLE_ID, "ID", Set.of(ID_VALUE))));

    /** Basic-data catalog constant for warp fields. */
    public static final List<BasicDataFieldSpec> WARP_FIELDS = concat(
            DEFORMER_FIELDS,
            List.of(
                    field("col", "col", BASIC_WARP_COL, LIVE_WARP_COL, "INTEGER"),
                    field("row", "row", BASIC_WARP_ROW, LIVE_WARP_ROW, "INTEGER"),
                    field(
                            "quadTransform",
                            "isQuadTransform",
                            BASIC_WARP_QUAD_TRANSFORM,
                            LIVE_WARP_QUAD_TRANSFORM,
                            "BOOLEAN")));

    /** Basic-data catalog constant for rotation fields. */
    public static final List<BasicDataFieldSpec> ROTATION_FIELDS = concat(
            DEFORMER_FIELDS,
            List.of(
                    field("baseAngle", "baseAngle", BASIC_ROTATION_BASE_ANGLE, LIVE_ROTATION_BASE_ANGLE, "FLOAT"),
                    field(
                            "useBoneUi",
                            "useBoneUi_testImpl",
                            BASIC_ROTATION_USE_BONE_UI,
                            LIVE_ROTATION_USE_BONE_UI,
                            "BOOLEAN"),
                    field(
                            "handleLengthOnCanvas",
                            "handleLengthOnCanvas",
                            BASIC_ROTATION_HANDLE_LENGTH,
                            LIVE_ROTATION_HANDLE_LENGTH,
                            "FLOAT"),
                    field(
                            "circleRadiusOnCanvas",
                            "circleRadiusOnCanvas",
                            BASIC_ROTATION_CIRCLE_RADIUS,
                            LIVE_ROTATION_CIRCLE_RADIUS,
                            "FLOAT")));

    /** Basic-data catalog constant for part fields. */
    public static final List<BasicDataFieldSpec> PART_FIELDS = concat(
            BASE_CONTROLLABLE_FIELDS,
            List.of(
                    field("id", "id", BASIC_PART_ID, LIVE_PART_ID, "PART_ID", Set.of(PART_ID_VALUE)),
                    field(
                            "enableDrawOrderGroup",
                            "enableDrawOrderGroup",
                            BASIC_PART_ENABLE_DRAW_ORDER_GROUP,
                            LIVE_PART_ENABLE_DRAW_ORDER_GROUP,
                            "BOOLEAN"),
                    field(
                            "defaultOrder",
                            "defaultOrder_forEditor",
                            BASIC_PART_DEFAULT_ORDER,
                            LIVE_PART_DEFAULT_ORDER,
                            "INTEGER"),
                    field("sketch", "isSketch", BASIC_PART_SKETCH, LIVE_PART_SKETCH, "BOOLEAN"),
                    field(
                            "partsEditColor",
                            "partsEditColor",
                            BASIC_PART_EDIT_COLOR,
                            LIVE_PART_EDIT_COLOR,
                            "COLOR",
                            COLOR_EXTRA),
                    field("useOffscreen", "useOffscreen", BASIC_PART_USE_OFFSCREEN, LIVE_PART_USE_OFFSCREEN, "BOOLEAN"),
                    field(
                            "clippingMasks",
                            "clipGuidList",
                            BASIC_PART_CLIP_GUID_LIST,
                            LIVE_PART_CLIP_GUID_LIST,
                            "CLIP_GUID_LIST",
                            Set.of(GUID_VALUE)),
                    field(
                            "invertClippingMask",
                            "invertClippingMask",
                            BASIC_PART_INVERT_CLIP,
                            LIVE_PART_INVERT_CLIP,
                            "BOOLEAN"),
                    field("colorComposition", "colorComposition", BASIC_PART_COLOR_COMP, LIVE_PART_COLOR_COMP, "ENUM"),
                    field("alphaComposition", "colorOverlap", BASIC_PART_COLOR_OVERLAP, LIVE_PART_ALPHA_COMP, "ENUM")));

    /** Basic-data catalog constant for glue fields. */
    public static final List<BasicDataFieldSpec> GLUE_FIELDS = concat(
            AFFECTER_FIELDS,
            List.of(
                    field(
                            "drawableA",
                            "targetArtMeshA",
                            BASIC_GLUE_TARGET_A,
                            LIVE_GLUE_TARGET_A,
                            "TARGET_OBJECT_ID",
                            Set.of(LIVE_CONTROLLABLE_ID, ID_VALUE)),
                    field(
                            "drawableB",
                            "targetArtMeshB",
                            BASIC_GLUE_TARGET_B,
                            LIVE_GLUE_TARGET_B,
                            "TARGET_OBJECT_ID",
                            Set.of(LIVE_CONTROLLABLE_ID, ID_VALUE)),
                    field(
                            "bindVertexUids",
                            "bindVertexUids",
                            BASIC_GLUE_BIND_VERTEX_UIDS,
                            LIVE_GLUE_BIND_VERTEX_UIDS,
                            "LONG_ARRAY_SUMMARY"),
                    field("weights", "weights", BASIC_GLUE_WEIGHTS, LIVE_GLUE_WEIGHTS, "FLOAT_ARRAY_SUMMARY"),
                    field("editing", "isEditing", BASIC_GLUE_EDITING, LIVE_GLUE_EDITING, "BOOLEAN"),
                    field(
                            "tabPosOnCanvas",
                            "tabPosOnCanvas",
                            BASIC_GLUE_TAB_POS,
                            LIVE_GLUE_TAB_POS,
                            "VECTOR2",
                            VECTOR_EXTRA)));

    /** Basic-data catalog constant for alias fields. */
    public static final List<BasicDataFieldSpec> ALIAS_FIELDS = concat(
            BASE_CONTROLLABLE_FIELDS,
            List.of(
                    field("id", "id", BASIC_ALIAS_ID, LIVE_CONTROLLABLE_ID, "ID", Set.of(ID_VALUE)),
                    field(
                            "clippingMasks",
                            "clipGuidList",
                            BASIC_ALIAS_CLIP_GUID_LIST,
                            LIVE_ALIAS_CLIP_GUID_LIST,
                            "CLIP_GUID_LIST",
                            Set.of(GUID_VALUE)),
                    field(
                            "referenceObjectGuid",
                            "referenceObjectGuid",
                            BASIC_ALIAS_REF_GUID,
                            LIVE_ALIAS_REF_GUID,
                            "GUID",
                            Set.of(GUID_VALUE)),
                    field(
                            "useOffscreen",
                            "useOffscreen",
                            BASIC_ALIAS_USE_OFFSCREEN,
                            LIVE_ALIAS_USE_OFFSCREEN,
                            "BOOLEAN"),
                    field(
                            "invertClippingMask",
                            "invertClippingMask",
                            BASIC_ALIAS_INVERT_CLIP,
                            LIVE_ALIAS_INVERT_CLIP,
                            "BOOLEAN"),
                    field(
                            "colorComposition",
                            "colorComposition",
                            BASIC_ALIAS_COLOR_COMP,
                            LIVE_ALIAS_COLOR_COMP,
                            "ENUM"),
                    field(
                            "alphaComposition",
                            "alphaComposition",
                            BASIC_ALIAS_ALPHA_COMP,
                            LIVE_ALIAS_ALPHA_COMP,
                            "ENUM")));

    /** Basic-data catalog constant for art path brush fields. */
    public static final List<BasicDataFieldSpec> ART_PATH_BRUSH_FIELDS = List.of(
            field("id", "id", BRUSH_UNDO_ID, LIVE_BRUSH_ID, "ID", Set.of(ID_VALUE)),
            field("name", "name", BRUSH_UNDO_NAME, LIVE_BRUSH_NAME, "STRING"),
            field("drawingCurveType", "drawingCurveType", BRUSH_UNDO_CURVE_TYPE, LIVE_BRUSH_CURVE_TYPE, "ENUM"),
            field("widthCoefficient", "widthCoefficient", BRUSH_UNDO_WIDTH_COEFF, LIVE_BRUSH_WIDTH_COEFF, "FLOAT"),
            field(
                    "textureUvData",
                    "textureUvData",
                    BRUSH_UNDO_TEXTURE_UV,
                    LIVE_BRUSH_TEXTURE_UV,
                    "TEXTURE_UV_DATA",
                    TEX_UV_EXTRA),
            field(
                    "fixWidthData",
                    "fixWidthData",
                    BRUSH_UNDO_FIX_WIDTH,
                    LIVE_BRUSH_FIX_WIDTH,
                    "FIX_WIDTH_DATA",
                    FIX_WIDTH_EXTRA),
            field("spriteData", "spriteData", BRUSH_UNDO_SPRITE, LIVE_BRUSH_SPRITE, "SPRITE_DATA", SPRITE_EXTRA),
            field(
                    "textureInput",
                    "textureInput",
                    BRUSH_UNDO_TEXTURE_INPUT,
                    LIVE_BRUSH_TEXTURE_INPUT,
                    "TEXTURE_INPUT",
                    TEX_INPUT_EXTRA));

    /** Basic-data catalog constant for scene basic fields. */
    public static final List<BasicDataFieldSpec> SCENE_BASIC_FIELDS = List.of(
            field("name", "sceneName", SCENE_BASIC_NAME, LIVE_SCENE_NAME, "STRING"),
            field("tag", "tag", SCENE_BASIC_TAG, LIVE_SCENE_TAG, "NULLABLE_STRING"),
            field("lockMarker", "lockMarker", SCENE_BASIC_LOCK_MARKER, LIVE_SCENE_LOCK_MARKER, "BOOLEAN"),
            field(
                    "lockOnionSkinMarker",
                    "lockOnionSkinMarker",
                    SCENE_BASIC_LOCK_ONION,
                    LIVE_SCENE_LOCK_ONION,
                    "BOOLEAN"),
            field(
                    "defaultParameterCurveType",
                    "defaultParameterCurveType",
                    SCENE_BASIC_PARAM_CURVE,
                    LIVE_SCENE_PARAM_CURVE,
                    "ENUM"),
            field(
                    "defaultPartCurveType",
                    "defaultPartCurveType",
                    SCENE_BASIC_PART_CURVE,
                    LIVE_SCENE_PART_CURVE,
                    "ENUM"),
            field("fixAspect", "fixAspect", SCENE_BASIC_FIX_ASPECT, LIVE_SCENE_FIX_ASPECT, "BOOLEAN"),
            field("targetVersion", "targetVersion", SCENE_BASIC_TARGET_VER, LIVE_SCENE_TARGET_VER, "ENUM"),
            field(
                    "exportMotionFile",
                    "isExportMotionFile",
                    SCENE_BASIC_EXPORT_MOTION,
                    LIVE_SCENE_EXPORT_MOTION,
                    "BOOLEAN"),
            field("canvas", "canvas", SCENE_BASIC_CANVAS, LIVE_SCENE_CANVAS, "IMAGE_CANVAS", IMAGE_CANVAS_EXTRA),
            field("marker", "marker", SCENE_BASIC_MARKER, LIVE_SCENE_MARKER, "INT_STRING_MAP_SUMMARY"),
            field(
                    "onionSkinMarker",
                    "onionSkinMarker",
                    SCENE_BASIC_ONION_SKIN_MARKER,
                    LIVE_SCENE_ONION_SKIN_MARKER,
                    "INT_LIST_SUMMARY"),
            field(
                    "movieInfo",
                    "movieInfo",
                    SCENE_BASIC_MOVIE_INFO,
                    LIVE_SCENE_MOVIE_INFO,
                    "MOVIE_INFO",
                    MOVIE_INFO_EXTRA),
            field(
                    "loopMotionEditAssist",
                    "loopMotionEditAssist",
                    SCENE_BASIC_LOOP_ASSIST,
                    LIVE_SCENE_LOOP_ASSIST,
                    "BOOLEAN"));

    /** Basic-data catalog constant for scene selection fields. */
    public static final List<BasicDataFieldSpec> SCENE_SELECTION_FIELDS = List.of(
            field(
                    "selectStartFrame",
                    "selectStartFrame",
                    SCENE_SEL_START_FRAME,
                    LIVE_TL_START_FRAME,
                    "NULLABLE_INTEGER"),
            field("selectEndFrame", "selectEndFrame", SCENE_SEL_END_FRAME, LIVE_TL_END_FRAME, "NULLABLE_INTEGER"),
            field("selectStartRow", "selectStartRow", SCENE_SEL_START_ROW, LIVE_TL_START_ROW, "NULLABLE_INTEGER"),
            field("selectEndRow", "selectEndRow", SCENE_SEL_END_ROW, LIVE_TL_END_ROW, "NULLABLE_INTEGER"),
            field(
                    "absoluteRangeStart",
                    "absoluteRangeStart",
                    SCENE_SEL_ABS_START,
                    LIVE_TL_ABS_START,
                    "NULLABLE_INTEGER"),
            field("absoluteRangeEnd", "absoluteRangeEnd", SCENE_SEL_ABS_END, LIVE_TL_ABS_END, "NULLABLE_INTEGER"),
            field(
                    "selectedTrack",
                    "selectedTrack",
                    SCENE_SEL_TRACK,
                    LIVE_TL_TRACK,
                    "TRACK_REF",
                    Set.of(LIVE_TRACK_GUID, GUID_VALUE)),
            field("dragOn", "dragOn", SCENE_SEL_DRAG_ON, LIVE_TL_DRAG_ON, "BOOLEAN"),
            field("currentFramePos", "currentFramePos", SCENE_SEL_CUR_FRAME, LIVE_TL_CUR_FRAME, "NULLABLE_INTEGER"),
            field(
                    "previousFramePos",
                    "previousFramePos",
                    SCENE_SEL_PREV_FRAME,
                    LIVE_TL_PREV_FRAME,
                    "NULLABLE_INTEGER"));

    /** Basic-data catalog constant for track basic fields. */
    public static final List<BasicDataFieldSpec> TRACK_BASIC_FIELDS = List.of(
            field("name", "name", TRACK_BASIC_NAME, LIVE_TRACK_NAME, "STRING"),
            field("start", "start", TRACK_BASIC_START, LIVE_TRACK_START, "INTEGER"),
            field("internalOffset", "internalOffset", TRACK_BASIC_OFFSET, LIVE_TRACK_OFFSET, "INTEGER"),
            field("duration", "duration", TRACK_BASIC_DURATION, LIVE_TRACK_DURATION, "INTEGER"),
            field("editable", "editable", TRACK_BASIC_EDITABLE, LIVE_TRACK_EDITABLE, "BOOLEAN"),
            field("visible", "visible", TRACK_BASIC_VISIBLE, LIVE_TRACK_VISIBLE, "BOOLEAN"),
            field("mute", "mute", TRACK_BASIC_MUTE, LIVE_TRACK_MUTE, "BOOLEAN"),
            field("guide", "isGuide", TRACK_BASIC_GUIDE, LIVE_TRACK_GUIDE, "BOOLEAN"),
            field("userData", "userData", TRACK_BASIC_USER_DATA, LIVE_TRACK_USER_DATA, "INT_STRING_MAP_SUMMARY"),
            new BasicDataFieldSpec(
                    "startFrame",
                    "startFrame",
                    TRACK_BASIC_START_FRAME,
                    LIVE_SOUND_TRACK_START_FRAME,
                    "NULLABLE_INTEGER",
                    Set.of(),
                    LIVE_SOUND_TRACK_CLASS));

    /** Basic-data catalog constant for core basic data aliases. */
    public static final Set<String> CORE_BASIC_DATA_ALIASES = Set.of(
            BASIC_CLASS,
            BASIC_ORIGINAL,
            BASIC_LOCAL_NAME,
            BASIC_VISIBLE,
            BASIC_LOCKED,
            LIVE_CONTROLLABLE_ID,
            LIVE_LOCAL_NAME,
            LIVE_VISIBLE,
            LIVE_LOCKED,
            ID_VALUE);

    /** Basic-data catalog constant for art mesh basic data aliases. */
    public static final Set<String> ART_MESH_BASIC_DATA_ALIASES = union(
            CORE_BASIC_DATA_ALIASES,
            Set.of(
                    BASIC_ART_MESH_CLASS,
                    BASIC_ART_MESH_CULLING,
                    "cubism.editor-model.art-mesh-source.class",
                    LIVE_CULLING));

    /** Basic-data catalog constant for art path basic data aliases. */
    public static final Set<String> ART_PATH_BASIC_DATA_ALIASES =
            union(CORE_BASIC_DATA_ALIASES, EditorHistorySemanticSelectorContract.BASIC_DATA_ART_PATH_REQUIRED_ALIASES);

    /** Basic-data catalog constant for warp basic data aliases. */
    public static final Set<String> WARP_BASIC_DATA_ALIASES = union(
            CORE_BASIC_DATA_ALIASES,
            Set.of(
                    BASIC_WARP_CLASS,
                    BASIC_WARP_COL,
                    BASIC_WARP_ROW,
                    "cubism.editor-model.warp-source.class",
                    LIVE_WARP_COL,
                    LIVE_WARP_ROW));

    /** Basic-data catalog constant for rotation basic data aliases. */
    public static final Set<String> ROTATION_BASIC_DATA_ALIASES =
            union(CORE_BASIC_DATA_ALIASES, Set.of(BASIC_ROTATION_CLASS, "cubism.editor-model.rotation-source.class"));

    /** Basic-data catalog constant for part basic data aliases. */
    public static final Set<String> PART_BASIC_DATA_ALIASES = union(
            CORE_BASIC_DATA_ALIASES,
            Set.of(BASIC_PART_CLASS, "cubism.editor-model.part-source.class", LIVE_PART_ID, PART_ID_VALUE));

    /** Basic-data catalog constant for glue basic data aliases. */
    public static final Set<String> GLUE_BASIC_DATA_ALIASES =
            union(CORE_BASIC_DATA_ALIASES, Set.of(BASIC_GLUE_CLASS, "cubism.editor-model.glue-source.class"));

    /** Basic-data catalog constant for drawable basic data aliases. */
    public static final Set<String> DRAWABLE_BASIC_DATA_ALIASES = union(
            CORE_BASIC_DATA_ALIASES,
            Set.of(BASIC_DRAWABLE_CLASS, BASIC_DRAWABLE_INVERT_CLIP, LIVE_DRAWABLE_INVERT_CLIP));

    /** Basic-data catalog constant for deformer basic data aliases. */
    public static final Set<String> DEFORMER_BASIC_DATA_ALIASES =
            union(CORE_BASIC_DATA_ALIASES, Set.of(BASIC_DEFORMER_CLASS));

    /** Basic-data catalog constant for affecter basic data aliases. */
    public static final Set<String> AFFECTER_BASIC_DATA_ALIASES =
            union(CORE_BASIC_DATA_ALIASES, Set.of(BASIC_AFFECTER_CLASS));

    /** Basic-data catalog constant for alias handler required aliases. */
    public static final Set<String> ALIAS_HANDLER_REQUIRED_ALIASES = union(
            CORE_BASIC_DATA_ALIASES,
            Set.of(
                    BASIC_ALIAS_CLASS,
                    BASIC_ALIAS_REF_GUID,
                    BASIC_ALIAS_USE_OFFSCREEN,
                    BASIC_ALIAS_INVERT_CLIP,
                    BASIC_ALIAS_COLOR_COMP,
                    BASIC_ALIAS_ALPHA_COMP,
                    "cubism.editor-model.alias-source.class",
                    LIVE_ALIAS_REF_GUID,
                    LIVE_ALIAS_USE_OFFSCREEN,
                    LIVE_ALIAS_INVERT_CLIP,
                    LIVE_ALIAS_COLOR_COMP,
                    LIVE_ALIAS_ALPHA_COMP,
                    GUID_VALUE));

    /** Basic-data catalog constant for brush handler required aliases. */
    public static final Set<String> BRUSH_HANDLER_REQUIRED_ALIASES = Set.of(
            BRUSH_UNDO_CLASS,
            BRUSH_UNDO_ORIGINAL,
            BRUSH_UNDO_NAME,
            BRUSH_UNDO_CURVE_TYPE,
            BRUSH_UNDO_WIDTH_COEFF,
            "cubism.editor-model.art-path-brush.class",
            LIVE_BRUSH_ID,
            "cubism.editor-model.art-path-brush.guid",
            LIVE_BRUSH_NAME,
            LIVE_BRUSH_CURVE_TYPE,
            LIVE_BRUSH_WIDTH_COEFF,
            ID_VALUE,
            GUID_VALUE);

    /** Basic-data catalog constant for scene basic handler required aliases. */
    public static final Set<String> SCENE_BASIC_HANDLER_REQUIRED_ALIASES = Set.of(
            SCENE_BASIC_CLASS,
            SCENE_BASIC_ORIGINAL,
            SCENE_BASIC_NAME,
            SCENE_BASIC_TAG,
            SCENE_BASIC_LOCK_MARKER,
            SCENE_BASIC_LOCK_ONION,
            SCENE_BASIC_PARAM_CURVE,
            SCENE_BASIC_PART_CURVE,
            SCENE_BASIC_FIX_ASPECT,
            SCENE_BASIC_TARGET_VER,
            SCENE_BASIC_EXPORT_MOTION,
            "cubism.editor-model.scene-source.class",
            "cubism.editor-model.scene-source.guid",
            LIVE_SCENE_NAME,
            LIVE_SCENE_TAG,
            LIVE_SCENE_LOCK_MARKER,
            LIVE_SCENE_LOCK_ONION,
            LIVE_SCENE_PARAM_CURVE,
            LIVE_SCENE_PART_CURVE,
            LIVE_SCENE_FIX_ASPECT,
            LIVE_SCENE_TARGET_VER,
            LIVE_SCENE_EXPORT_MOTION,
            GUID_VALUE);

    /** Basic-data catalog constant for track basic handler required aliases. */
    public static final Set<String> TRACK_BASIC_HANDLER_REQUIRED_ALIASES = Set.of(
            TRACK_BASIC_CLASS,
            TRACK_BASIC_ORIGINAL,
            TRACK_BASIC_NAME,
            TRACK_BASIC_START,
            TRACK_BASIC_OFFSET,
            TRACK_BASIC_DURATION,
            TRACK_BASIC_EDITABLE,
            TRACK_BASIC_VISIBLE,
            TRACK_BASIC_MUTE,
            TRACK_BASIC_GUIDE,
            "cubism.editor-model.track-source.class",
            LIVE_TRACK_GUID,
            LIVE_TRACK_NAME,
            LIVE_TRACK_START,
            LIVE_TRACK_OFFSET,
            LIVE_TRACK_DURATION,
            LIVE_TRACK_EDITABLE,
            LIVE_TRACK_VISIBLE,
            LIVE_TRACK_MUTE,
            LIVE_TRACK_GUIDE,
            GUID_VALUE);

    private BasicDataFieldCatalog() {}

    private static Set<String> union(final Set<String> first, final Set<String> second) {
        final LinkedHashSet<String> combined = new LinkedHashSet<>(first);
        combined.addAll(second);
        return Set.copyOf(combined);
    }

    private static List<BasicDataFieldSpec> concat(
            final List<BasicDataFieldSpec> base, final List<BasicDataFieldSpec> extra) {
        final List<BasicDataFieldSpec> combined = new ArrayList<>(base.size() + extra.size());
        combined.addAll(base);
        combined.addAll(extra);
        return List.copyOf(combined);
    }

    private static BasicDataFieldSpec field(
            final String property,
            final String hostFieldName,
            final String undoAlias,
            final String liveAlias,
            final String codecName) {
        return new BasicDataFieldSpec(property, hostFieldName, undoAlias, liveAlias, codecName, Set.of(), null);
    }

    private static BasicDataFieldSpec field(
            final String property,
            final String hostFieldName,
            final String undoAlias,
            final String liveAlias,
            final String codecName,
            final Set<String> extraAliases) {
        return new BasicDataFieldSpec(property, hostFieldName, undoAlias, liveAlias, codecName, extraAliases, null);
    }

    private static final int MAX_CHANGE_VALUE_LENGTH = 256;

    /**
     * Builds the complete host-field coverage manifest across all 17 {@code *_forUndo} payload classes.
     *
     * @return immutable-order map of payload class alias to field coverage entry
     */
    public static Map<String, FieldCoverageEntry> buildFieldCoverageManifest() {
        final Map<String, FieldCoverageEntry> manifest = new LinkedHashMap<>();
        manifest.put(
                BASIC_CLASS,
                coverageOf(BASE_CONTROLLABLE_FIELDS, Map.of("originalData", "Target reference to live source object")));
        manifest.put(
                BASIC_AFFECTER_CLASS,
                coverageOf(
                        AFFECTER_FIELDS,
                        Map.of(
                                "originalData", "Covariant target reference to live affecter source",
                                "guid", "Immutable internal GUID identity")));
        manifest.put(
                BASIC_DEFORMER_CLASS,
                coverageOf(
                        DEFORMER_FIELDS,
                        Map.of(
                                "originalData", "Covariant target reference to live deformer source",
                                "guid", "Immutable internal GUID identity")));
        manifest.put(
                BASIC_DRAWABLE_CLASS,
                coverageOf(
                        DRAWABLE_FIELDS,
                        Map.of(
                                "originalData", "Covariant target reference to live drawable source",
                                "guid", "Immutable internal GUID identity")));
        manifest.put(
                BASIC_ART_MESH_CLASS,
                coverageOf(
                        ART_MESH_FIELDS, Map.of("originalData", "Covariant target reference to live ArtMesh source")));
        manifest.put(
                BASIC_ART_PATH_CLASS,
                coverageOf(
                        ART_PATH_FIELDS, Map.of("originalData", "Covariant target reference to live ArtPath source")));
        manifest.put(
                BASIC_WARP_CLASS,
                coverageOf(
                        WARP_FIELDS, Map.of("originalData", "Covariant target reference to live WarpDeformer source")));
        manifest.put(
                BASIC_ROTATION_CLASS,
                coverageOf(
                        ROTATION_FIELDS,
                        Map.of("originalData", "Covariant target reference to live RotationDeformer source")));
        manifest.put(
                BASIC_PART_CLASS,
                coverageOf(
                        PART_FIELDS,
                        Map.of(
                                "originalData", "Covariant target reference to live Part source",
                                "guid", "Immutable internal GUID identity")));
        manifest.put(
                BASIC_GLUE_CLASS,
                coverageOf(
                        GLUE_FIELDS,
                        Map.of(
                                "originalData",
                                "Covariant target reference to live Glue source",
                                "source",
                                "Alias of originalData target reference",
                                "cached_bindVertexIndices",
                                "Derived runtime vertex index cache",
                                "isDirty_cached_bindVertexIndices",
                                "Derived runtime cache dirty flag")));
        manifest.put(
                BASIC_ALIAS_CLASS,
                coverageOf(
                        ALIAS_FIELDS,
                        Map.of(
                                "originalData", "Covariant target reference to live Alias source",
                                "guid", "Immutable internal GUID identity")));
        manifest.put(
                TOPOLOGY_CLASS,
                new FieldCoverageEntry(
                        Set.of("positions", "indices", "uvs", "culling"),
                        Map.of(
                                "originalData",
                                "Target reference to live ArtMesh source",
                                "editableMesh",
                                "Internal editor mesh helper buffer")));
        manifest.put(
                BRUSH_UNDO_CLASS,
                coverageOf(
                        ART_PATH_BRUSH_FIELDS,
                        Map.of(
                                "originalData",
                                "Target reference to live ArtPath brush source",
                                "guid",
                                "Immutable internal GUID identity")));
        manifest.put(
                SCENE_BASIC_CLASS,
                coverageOf(
                        SCENE_BASIC_FIELDS,
                        Map.of(
                                "originalData",
                                "Target reference to live scene source",
                                "guid",
                                "Immutable internal GUID identity")));
        manifest.put(
                SCENE_SEL_CLASS,
                coverageOf(SCENE_SELECTION_FIELDS, Map.of("originalData", "Target reference to live scene source")));
        manifest.put(
                TRACK_BASIC_CLASS,
                coverageOf(
                        TRACK_BASIC_FIELDS,
                        Map.of(
                                "originalData",
                                "Target reference to live track source",
                                "guid",
                                "Immutable internal GUID identity")));
        manifest.put(
                TRACK_FORM_ANIM_CLASS,
                new FieldCoverageEntry(
                        Set.of("formAnimationSet", "formEditEffect"),
                        Map.of("originalData", "Target reference to live track source")));
        return Collections.unmodifiableMap(manifest);
    }

    private static FieldCoverageEntry coverageOf(
            final List<BasicDataFieldSpec> descriptors, final Map<String, String> ignoredFields) {
        final Set<String> bound = new LinkedHashSet<>();
        for (final BasicDataFieldSpec d : descriptors) {
            bound.add(d.hostFieldName());
        }
        return new FieldCoverageEntry(Set.copyOf(bound), Map.copyOf(ignoredFields));
    }
}
