package dev.turboism.adapter.cubism.editor.history.decoder;

import dev.turboism.mapping.verification.StaticSelector;
import dev.turboism.mapping.verification.VerifiedMemberResolver;
import dev.turboism.mapping.verification.selector.EditorHistorySemanticSelectorContract;
import dev.turboism.sdk.cubism.history.HistoryAction;
import dev.turboism.sdk.cubism.history.HistoryChange;
import dev.turboism.sdk.cubism.history.HistoryEditContext;
import dev.turboism.sdk.cubism.history.HistoryEntryDetail;
import dev.turboism.sdk.cubism.history.HistoryOrigin;
import dev.turboism.sdk.cubism.history.HistoryTarget;
import dev.turboism.sdk.cubism.history.HistoryVocabulary;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;

/**
 * Decodes {@code SimpleUndo} entries backed by any of the 17 concrete Cubism {@code *_forUndo}
 * and {@code *_forundo} payload classes through a declarative field-descriptor registry.
 */
final class BasicDataUndoDecoder {

    private static final String BASIC_CLASS = "cubism.editor-history.semantic.basic-data.class";
    private static final String BASIC_ORIGINAL = "cubism.editor-history.semantic.basic-data.original";
    private static final String BASIC_LOCAL_NAME = "cubism.editor-history.semantic.basic-data.local-name";
    private static final String BASIC_VISIBLE = "cubism.editor-history.semantic.basic-data.visible";
    private static final String BASIC_LOCKED = "cubism.editor-history.semantic.basic-data.locked";
    private static final String BASIC_TARGET_DEFORMER_GUID =
            "cubism.editor-history.semantic.basic-data.target-deformer-guid";
    private static final String BASIC_LOCKED_IN_HIERARCHY =
            "cubism.editor-history.semantic.basic-data.locked-in-hierarchy";
    private static final String BASIC_LABEL_COLOR = "cubism.editor-history.semantic.basic-data.label-color";

    private static final String BASIC_AFFECTER_CLASS = "cubism.editor-history.semantic.basic-data.affecter.class";
    private static final String BASIC_AFFECTER_ID = "cubism.editor-history.semantic.basic-data.affecter.id";
    private static final String BASIC_DEFORMER_CLASS = "cubism.editor-history.semantic.basic-data.deformer.class";
    private static final String BASIC_DEFORMER_ID = "cubism.editor-history.semantic.basic-data.deformer.id";

    private static final String BASIC_DRAWABLE_CLASS = "cubism.editor-history.semantic.basic-data.drawable.class";
    private static final String BASIC_DRAWABLE_ID = "cubism.editor-history.semantic.basic-data.drawable.id";
    private static final String BASIC_DRAWABLE_CLIP_GUID_LIST =
            "cubism.editor-history.semantic.basic-data.drawable.clip-guid-list";
    private static final String BASIC_DRAWABLE_INVERT_CLIP =
            "cubism.editor-history.semantic.basic-data.drawable.invert-clipping-mask";

    private static final String BASIC_ART_MESH_CLASS = "cubism.editor-history.semantic.basic-data.art-mesh.class";
    private static final String BASIC_ART_MESH_CULLING = "cubism.editor-history.semantic.basic-data.art-mesh.culling";
    private static final String BASIC_ART_MESH_COLOR_COMP =
            "cubism.editor-history.semantic.basic-data.art-mesh.color-composition";
    private static final String BASIC_ART_MESH_ALPHA_COMP =
            "cubism.editor-history.semantic.basic-data.art-mesh.alpha-composition";
    private static final String BASIC_ART_MESH_USER_DATA =
            "cubism.editor-history.semantic.basic-data.art-mesh.user-data";

    private static final String BASIC_ART_PATH_CLASS = "cubism.editor-history.semantic.basic-data.art-path.class";
    private static final String BASIC_ART_PATH_DIV_NUM = "cubism.editor-history.semantic.basic-data.art-path.div-num";
    private static final String BASIC_ART_PATH_LINE_ALGO =
            "cubism.editor-history.semantic.basic-data.art-path.line-algorithm";
    private static final String BASIC_ART_PATH_LINE_ALIGN =
            "cubism.editor-history.semantic.basic-data.art-path.line-alignment";
    private static final String BASIC_ART_PATH_BRUSH_GUID =
            "cubism.editor-history.semantic.basic-data.art-path.brush-guid";
    private static final String BASIC_ART_PATH_CLOSED = "cubism.editor-history.semantic.basic-data.art-path.closed";

    private static final String BASIC_WARP_CLASS = "cubism.editor-history.semantic.basic-data.warp.class";
    private static final String BASIC_WARP_COL = "cubism.editor-history.semantic.basic-data.warp.col";
    private static final String BASIC_WARP_ROW = "cubism.editor-history.semantic.basic-data.warp.row";
    private static final String BASIC_WARP_QUAD_TRANSFORM =
            "cubism.editor-history.semantic.basic-data.warp.quad-transform";

    private static final String BASIC_ROTATION_CLASS = "cubism.editor-history.semantic.basic-data.rotation.class";
    private static final String BASIC_ROTATION_BASE_ANGLE =
            "cubism.editor-history.semantic.basic-data.rotation.base-angle";
    private static final String BASIC_ROTATION_USE_BONE_UI =
            "cubism.editor-history.semantic.basic-data.rotation.use-bone-ui";
    private static final String BASIC_ROTATION_HANDLE_LENGTH =
            "cubism.editor-history.semantic.basic-data.rotation.handle-length-on-canvas";
    private static final String BASIC_ROTATION_CIRCLE_RADIUS =
            "cubism.editor-history.semantic.basic-data.rotation.circle-radius-on-canvas";

    private static final String BASIC_PART_CLASS = "cubism.editor-history.semantic.basic-data.part.class";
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

    private static final String BASIC_GLUE_CLASS = "cubism.editor-history.semantic.basic-data.glue.class";
    private static final String BASIC_GLUE_TARGET_A =
            "cubism.editor-history.semantic.basic-data.glue.target-art-mesh-a";
    private static final String BASIC_GLUE_TARGET_B =
            "cubism.editor-history.semantic.basic-data.glue.target-art-mesh-b";
    private static final String BASIC_GLUE_BIND_VERTEX_UIDS =
            "cubism.editor-history.semantic.basic-data.glue.bind-vertex-uids";
    private static final String BASIC_GLUE_WEIGHTS = "cubism.editor-history.semantic.basic-data.glue.weights";
    private static final String BASIC_GLUE_EDITING = "cubism.editor-history.semantic.basic-data.glue.editing";
    private static final String BASIC_GLUE_TAB_POS = "cubism.editor-history.semantic.basic-data.glue.tab-pos-on-canvas";

    private static final String BASIC_ALIAS_CLASS = "cubism.editor-history.semantic.basic-data.alias.class";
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

    private static final String LIVE_CONTROLLABLE_ID = "cubism.editor-model.parameter-controllable-source.id";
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
    private static final String LIVE_CULLING = "cubism.editor-model.art-mesh-source.culling";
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

    private static final String TOPOLOGY_CLASS = "cubism.editor-history.semantic.art-mesh-topology.class";
    private static final String TOPOLOGY_ORIGINAL = "cubism.editor-history.semantic.art-mesh-topology.original";
    private static final String TOPOLOGY_POSITIONS = "cubism.editor-history.semantic.art-mesh-topology.positions";
    private static final String TOPOLOGY_INDICES = "cubism.editor-history.semantic.art-mesh-topology.indices";
    private static final String TOPOLOGY_UVS = "cubism.editor-history.semantic.art-mesh-topology.uvs";
    private static final String TOPOLOGY_CULLING = "cubism.editor-history.semantic.art-mesh-topology.culling";
    private static final String LIVE_MESH_POSITIONS = "cubism.editor-model.art-mesh-source.positions";
    private static final String LIVE_MESH_INDICES = "cubism.editor-model.art-mesh-source.indices";
    private static final String LIVE_MESH_UVS = "cubism.editor-model.art-mesh-source.uvs";

    private static final String BRUSH_UNDO_CLASS = "cubism.editor-history.semantic.art-path-brush-undo.class";
    private static final String BRUSH_UNDO_ORIGINAL = "cubism.editor-history.semantic.art-path-brush-undo.original";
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

    private static final String SCENE_BASIC_CLASS = "cubism.editor-history.semantic.scene-basic-data.class";
    private static final String SCENE_BASIC_ORIGINAL = "cubism.editor-history.semantic.scene-basic-data.original";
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

    private static final String SCENE_SEL_CLASS = "cubism.editor-history.semantic.scene-selection-info.class";
    private static final String SCENE_SEL_ORIGINAL = "cubism.editor-history.semantic.scene-selection-info.original";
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
    private static final String LIVE_SCENE_TIMELINE_INFO = "cubism.editor-model.scene-source.timeline-info";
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

    private static final String TRACK_BASIC_CLASS = "cubism.editor-history.semantic.track-basic-data.class";
    private static final String TRACK_BASIC_ORIGINAL = "cubism.editor-history.semantic.track-basic-data.original";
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
    private static final String LIVE_TRACK_GUID = "cubism.editor-model.track-source.guid";
    private static final String LIVE_TRACK_USER_DATA = "cubism.editor-model.track-source.user-data";
    private static final String LIVE_SOUND_TRACK_CLASS = "cubism.editor-model.sound-track.class";
    private static final String LIVE_SOUND_TRACK_START_FRAME = "cubism.editor-model.sound-track.start-frame";

    private static final String TRACK_FORM_ANIM_CLASS = "cubism.editor-history.semantic.track-form-animation.class";
    private static final String TRACK_FORM_ANIM_ORIGINAL =
            "cubism.editor-history.semantic.track-form-animation.original";
    private static final String TRACK_FORM_ANIM_SET =
            "cubism.editor-history.semantic.track-form-animation.form-animation-set";
    private static final String TRACK_FORM_ANIM_EDIT_EFFECT =
            "cubism.editor-history.semantic.track-form-animation.form-edit-effect";
    private static final String LIVE_TRACK_MODEL_CLASS = "cubism.editor-model.track-model.class";
    private static final String LIVE_TRACK_FORM_ANIM_SET = "cubism.editor-model.track-model.form-animation-set";
    private static final String LIVE_TRACK_FORM_EDIT = "cubism.editor-model.track-model.form-edit";
    private static final String FORM_EDIT_APPLY = "cubism.editor-model.effect-form-edit.apply-edit-result";
    private static final String FORM_EDIT_LOCAL = "cubism.editor-model.effect-form-edit.local-form-animation";
    private static final String FORM_EDIT_FLATTEN = "cubism.editor-model.effect-form-edit.flatten-view";
    private static final String FORM_ANIM_SET_MAP = "cubism.editor-model.form-animation-set.form-map";
    private static final String FORM_KEY_FORMS_KEYFRAMES = "cubism.editor-model.form-key-forms.keyframes";

    private static final String ID_VALUE = "cubism.editor-model.id.value";
    private static final String PART_ID_VALUE = "cubism.editor-model.part-id.value";
    private static final String GUID_VALUE = "cubism.editor-model.guid.value";

    private static final String COLOR_RED = "cubism.editor-model.color.red";
    private static final String COLOR_GREEN = "cubism.editor-model.color.green";
    private static final String COLOR_BLUE = "cubism.editor-model.color.blue";
    private static final String COLOR_ALPHA = "cubism.editor-model.color.alpha";
    private static final Set<String> COLOR_EXTRA = Set.of(COLOR_RED, COLOR_GREEN, COLOR_BLUE, COLOR_ALPHA);

    private static final String LABEL_COLOR_TYPE = "cubism.editor-model.label-color.label-type";
    private static final String LABEL_COLOR_COLOR = "cubism.editor-model.label-color.color";
    private static final String LABEL_COLOR_CUSTOMIZED = "cubism.editor-model.label-color.customized-color";
    private static final Set<String> LABEL_COLOR_EXTRA = Set.of(
            LABEL_COLOR_TYPE,
            LABEL_COLOR_COLOR,
            LABEL_COLOR_CUSTOMIZED,
            COLOR_RED,
            COLOR_GREEN,
            COLOR_BLUE,
            COLOR_ALPHA);

    private static final String VECTOR_X = "cubism.editor-model.vector.x";
    private static final String VECTOR_Y = "cubism.editor-model.vector.y";
    private static final Set<String> VECTOR_EXTRA = Set.of(VECTOR_X, VECTOR_Y);

    private static final String IMAGE_CANVAS_WIDTH = "cubism.editor-model.image-canvas.width";
    private static final String IMAGE_CANVAS_HEIGHT = "cubism.editor-model.image-canvas.height";
    private static final String IMAGE_CANVAS_BACKGROUND = "cubism.editor-model.image-canvas.background";
    private static final Set<String> IMAGE_CANVAS_EXTRA = Set.of(
            IMAGE_CANVAS_WIDTH,
            IMAGE_CANVAS_HEIGHT,
            IMAGE_CANVAS_BACKGROUND,
            COLOR_RED,
            COLOR_GREEN,
            COLOR_BLUE,
            COLOR_ALPHA);

    private static final String MOVIE_INFO_WIDTH = "cubism.editor-model.movie-info.width";
    private static final String MOVIE_INFO_HEIGHT = "cubism.editor-model.movie-info.height";
    private static final String MOVIE_INFO_FPS = "cubism.editor-model.movie-info.fps";
    private static final String MOVIE_INFO_DURATION = "cubism.editor-model.movie-info.duration";
    private static final String MOVIE_INFO_START_FRAME = "cubism.editor-model.movie-info.start-frame";
    private static final String MOVIE_INFO_LOOP_MOTION = "cubism.editor-model.movie-info.loop-motion";
    private static final String MOVIE_INFO_WS_START = "cubism.editor-model.movie-info.workspace-start";
    private static final String MOVIE_INFO_WS_END = "cubism.editor-model.movie-info.workspace-end";
    private static final Set<String> MOVIE_INFO_EXTRA = Set.of(
            MOVIE_INFO_WIDTH,
            MOVIE_INFO_HEIGHT,
            MOVIE_INFO_FPS,
            MOVIE_INFO_DURATION,
            MOVIE_INFO_START_FRAME,
            MOVIE_INFO_LOOP_MOTION,
            MOVIE_INFO_WS_START,
            MOVIE_INFO_WS_END);

    private static final String TEX_UV_IN_START = "cubism.editor-model.art-path-texture-uv-data.in-start";
    private static final String TEX_UV_REPEAT_START = "cubism.editor-model.art-path-texture-uv-data.repeat-start";
    private static final String TEX_UV_REPEAT_END = "cubism.editor-model.art-path-texture-uv-data.repeat-end";
    private static final String TEX_UV_OUT_END = "cubism.editor-model.art-path-texture-uv-data.out-end";
    private static final String TEX_UV_UP = "cubism.editor-model.art-path-texture-uv-data.up";
    private static final String TEX_UV_UP_INTER = "cubism.editor-model.art-path-texture-uv-data.up-inter";
    private static final String TEX_UV_CENTER = "cubism.editor-model.art-path-texture-uv-data.center";
    private static final String TEX_UV_DOWN_INTER = "cubism.editor-model.art-path-texture-uv-data.down-inter";
    private static final String TEX_UV_DOWN = "cubism.editor-model.art-path-texture-uv-data.down";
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

    private static final String FIX_WIDTH_UP = "cubism.editor-model.art-path-fix-width-data.up-fixed-width";
    private static final String FIX_WIDTH_DOWN = "cubism.editor-model.art-path-fix-width-data.down-fixed-width";
    private static final Set<String> FIX_WIDTH_EXTRA = Set.of(FIX_WIDTH_UP, FIX_WIDTH_DOWN);

    private static final String SPRITE_DENSITY = "cubism.editor-model.art-path-sprite-data.density";
    private static final String SPRITE_MAG = "cubism.editor-model.art-path-sprite-data.use-texture-magnification";
    private static final String SPRITE_ATLAS_SIZE = "cubism.editor-model.art-path-sprite-data.atlas-size-info";
    private static final String SPRITE_ATLAS_UV = "cubism.editor-model.art-path-sprite-data.atlas-uv-info";
    private static final Set<String> SPRITE_EXTRA =
            Set.of(SPRITE_DENSITY, SPRITE_MAG, SPRITE_ATLAS_SIZE, SPRITE_ATLAS_UV);

    private static final String TEX_INPUT_STATE = "cubism.editor-model.art-path-brush-texture-input.texture-state";
    private static final String TEX_INPUT_COLOR_COMP =
            "cubism.editor-model.art-path-brush-texture-input.color-composition";
    private static final String TEX_INPUT_INPUTS = "cubism.editor-model.art-path-brush-texture-input.inputs";
    private static final Set<String> TEX_INPUT_EXTRA = Set.of(TEX_INPUT_STATE, TEX_INPUT_COLOR_COMP, TEX_INPUT_INPUTS);

    private static final String DIAGNOSTIC_UNCHANGED = "history.detail.unchanged-basic-data";
    static final String DIAGNOSTIC_POST_UNAVAILABLE = "history.detail.post-state-unavailable";
    private static final String DIAGNOSTIC_TARGET_UNRESOLVED = "history.target-unresolved";
    private static final String DIAGNOSTIC_VALUE_UNSUPPORTED = "history.detail.value-unsupported";

    private static final int COORDINATES_PER_VERTEX = 2;
    private static final int INDICES_PER_TRIANGLE = 3;
    private static final HistoryEditContext OBJECT_CONTEXT =
            new HistoryEditContext(HistoryEditContext.Kind.OBJECT, Optional.empty(), List.of());

    private static final List<BasicDataFieldDescriptor> BASE_CONTROLLABLE_FIELDS = List.of(
            field("name", "localName", BASIC_LOCAL_NAME, LIVE_LOCAL_NAME, BasicDataValueCodec.STRING),
            field("visible", "isVisible", BASIC_VISIBLE, LIVE_VISIBLE, BasicDataValueCodec.BOOLEAN),
            field("locked", "isLocked", BASIC_LOCKED, LIVE_LOCKED, BasicDataValueCodec.BOOLEAN),
            field(
                    "targetDeformer",
                    "targetDeformerGuid",
                    BASIC_TARGET_DEFORMER_GUID,
                    LIVE_TARGET_DEFORMER_GUID,
                    BasicDataValueCodec.GUID,
                    Set.of(GUID_VALUE)),
            field(
                    "lockedInHierarchy",
                    "_isLockedInHierarchy",
                    BASIC_LOCKED_IN_HIERARCHY,
                    LIVE_LOCKED_IN_HIERARCHY,
                    BasicDataValueCodec.BOOLEAN),
            field(
                    "labelColor",
                    "labelColor",
                    BASIC_LABEL_COLOR,
                    LIVE_LABEL_COLOR,
                    BasicDataValueCodec.LABEL_COLOR,
                    LABEL_COLOR_EXTRA));

    private static final List<BasicDataFieldDescriptor> DRAWABLE_FIELDS = concat(
            BASE_CONTROLLABLE_FIELDS,
            List.of(
                    field(
                            "id",
                            "id",
                            BASIC_DRAWABLE_ID,
                            LIVE_CONTROLLABLE_ID,
                            BasicDataValueCodec.ID,
                            Set.of(ID_VALUE)),
                    field(
                            "clippingMasks",
                            "clipGuidList",
                            BASIC_DRAWABLE_CLIP_GUID_LIST,
                            LIVE_DRAWABLE_CLIP_GUID_LIST,
                            BasicDataValueCodec.CLIP_GUID_LIST,
                            Set.of(GUID_VALUE)),
                    field(
                            "invertClippingMask",
                            "invertClippingMask",
                            BASIC_DRAWABLE_INVERT_CLIP,
                            LIVE_DRAWABLE_INVERT_CLIP,
                            BasicDataValueCodec.BOOLEAN)));

    private static final List<BasicDataFieldDescriptor> ART_MESH_FIELDS = concat(
            DRAWABLE_FIELDS,
            List.of(
                    field("culling", "culling", BASIC_ART_MESH_CULLING, LIVE_CULLING, BasicDataValueCodec.BOOLEAN),
                    field(
                            "colorComposition",
                            "colorComposition",
                            BASIC_ART_MESH_COLOR_COMP,
                            LIVE_ART_MESH_COLOR_COMP,
                            BasicDataValueCodec.ENUM),
                    field(
                            "alphaComposition",
                            "alphaComposition",
                            BASIC_ART_MESH_ALPHA_COMP,
                            LIVE_ART_MESH_ALPHA_COMP,
                            BasicDataValueCodec.ENUM),
                    field(
                            "userData",
                            "userData",
                            BASIC_ART_MESH_USER_DATA,
                            LIVE_ART_MESH_USER_DATA,
                            BasicDataValueCodec.NULLABLE_STRING)));

    private static final List<BasicDataFieldDescriptor> ART_PATH_FIELDS = concat(
            DRAWABLE_FIELDS,
            List.of(
                    field(
                            "divNum",
                            "divNum",
                            BASIC_ART_PATH_DIV_NUM,
                            LIVE_ART_PATH_DIV_NUM,
                            BasicDataValueCodec.INTEGER),
                    field(
                            "lineAlgorithm",
                            "lineAlgorithm",
                            BASIC_ART_PATH_LINE_ALGO,
                            LIVE_ART_PATH_LINE_ALGO,
                            BasicDataValueCodec.ENUM),
                    field(
                            "lineAlignment",
                            "lineAlignment",
                            BASIC_ART_PATH_LINE_ALIGN,
                            LIVE_ART_PATH_LINE_ALIGN,
                            BasicDataValueCodec.ENUM),
                    field(
                            "brushGuid",
                            "brushGuid",
                            BASIC_ART_PATH_BRUSH_GUID,
                            LIVE_ART_PATH_BRUSH_GUID,
                            BasicDataValueCodec.GUID,
                            Set.of(GUID_VALUE)),
                    field(
                            "closed",
                            "isClosed",
                            BASIC_ART_PATH_CLOSED,
                            LIVE_ART_PATH_CLOSED,
                            BasicDataValueCodec.BOOLEAN)));

    private static final List<BasicDataFieldDescriptor> DEFORMER_FIELDS = concat(
            BASE_CONTROLLABLE_FIELDS,
            List.of(field(
                    "id", "id", BASIC_DEFORMER_ID, LIVE_CONTROLLABLE_ID, BasicDataValueCodec.ID, Set.of(ID_VALUE))));

    private static final List<BasicDataFieldDescriptor> AFFECTER_FIELDS = concat(
            BASE_CONTROLLABLE_FIELDS,
            List.of(field(
                    "id", "id", BASIC_AFFECTER_ID, LIVE_CONTROLLABLE_ID, BasicDataValueCodec.ID, Set.of(ID_VALUE))));

    private static final List<BasicDataFieldDescriptor> WARP_FIELDS = concat(
            DEFORMER_FIELDS,
            List.of(
                    field("col", "col", BASIC_WARP_COL, LIVE_WARP_COL, BasicDataValueCodec.INTEGER),
                    field("row", "row", BASIC_WARP_ROW, LIVE_WARP_ROW, BasicDataValueCodec.INTEGER),
                    field(
                            "quadTransform",
                            "isQuadTransform",
                            BASIC_WARP_QUAD_TRANSFORM,
                            LIVE_WARP_QUAD_TRANSFORM,
                            BasicDataValueCodec.BOOLEAN)));

    private static final List<BasicDataFieldDescriptor> ROTATION_FIELDS = concat(
            DEFORMER_FIELDS,
            List.of(
                    field(
                            "baseAngle",
                            "baseAngle",
                            BASIC_ROTATION_BASE_ANGLE,
                            LIVE_ROTATION_BASE_ANGLE,
                            BasicDataValueCodec.FLOAT),
                    field(
                            "useBoneUi",
                            "useBoneUi_testImpl",
                            BASIC_ROTATION_USE_BONE_UI,
                            LIVE_ROTATION_USE_BONE_UI,
                            BasicDataValueCodec.BOOLEAN),
                    field(
                            "handleLengthOnCanvas",
                            "handleLengthOnCanvas",
                            BASIC_ROTATION_HANDLE_LENGTH,
                            LIVE_ROTATION_HANDLE_LENGTH,
                            BasicDataValueCodec.FLOAT),
                    field(
                            "circleRadiusOnCanvas",
                            "circleRadiusOnCanvas",
                            BASIC_ROTATION_CIRCLE_RADIUS,
                            LIVE_ROTATION_CIRCLE_RADIUS,
                            BasicDataValueCodec.FLOAT)));

    private static final List<BasicDataFieldDescriptor> PART_FIELDS = concat(
            BASE_CONTROLLABLE_FIELDS,
            List.of(
                    field("id", "id", BASIC_PART_ID, LIVE_PART_ID, BasicDataValueCodec.PART_ID, Set.of(PART_ID_VALUE)),
                    field(
                            "enableDrawOrderGroup",
                            "enableDrawOrderGroup",
                            BASIC_PART_ENABLE_DRAW_ORDER_GROUP,
                            LIVE_PART_ENABLE_DRAW_ORDER_GROUP,
                            BasicDataValueCodec.BOOLEAN),
                    field(
                            "defaultOrder",
                            "defaultOrder_forEditor",
                            BASIC_PART_DEFAULT_ORDER,
                            LIVE_PART_DEFAULT_ORDER,
                            BasicDataValueCodec.INTEGER),
                    field("sketch", "isSketch", BASIC_PART_SKETCH, LIVE_PART_SKETCH, BasicDataValueCodec.BOOLEAN),
                    field(
                            "partsEditColor",
                            "partsEditColor",
                            BASIC_PART_EDIT_COLOR,
                            LIVE_PART_EDIT_COLOR,
                            BasicDataValueCodec.COLOR,
                            COLOR_EXTRA),
                    field(
                            "useOffscreen",
                            "useOffscreen",
                            BASIC_PART_USE_OFFSCREEN,
                            LIVE_PART_USE_OFFSCREEN,
                            BasicDataValueCodec.BOOLEAN),
                    field(
                            "clippingMasks",
                            "clipGuidList",
                            BASIC_PART_CLIP_GUID_LIST,
                            LIVE_PART_CLIP_GUID_LIST,
                            BasicDataValueCodec.CLIP_GUID_LIST,
                            Set.of(GUID_VALUE)),
                    field(
                            "invertClippingMask",
                            "invertClippingMask",
                            BASIC_PART_INVERT_CLIP,
                            LIVE_PART_INVERT_CLIP,
                            BasicDataValueCodec.BOOLEAN),
                    field(
                            "colorComposition",
                            "colorComposition",
                            BASIC_PART_COLOR_COMP,
                            LIVE_PART_COLOR_COMP,
                            BasicDataValueCodec.ENUM),
                    field(
                            "alphaComposition",
                            "colorOverlap",
                            BASIC_PART_COLOR_OVERLAP,
                            LIVE_PART_ALPHA_COMP,
                            BasicDataValueCodec.ENUM)));

    private static final List<BasicDataFieldDescriptor> GLUE_FIELDS = concat(
            AFFECTER_FIELDS,
            List.of(
                    field(
                            "drawableA",
                            "targetArtMeshA",
                            BASIC_GLUE_TARGET_A,
                            LIVE_GLUE_TARGET_A,
                            BasicDataValueCodec.TARGET_OBJECT_ID,
                            Set.of(LIVE_CONTROLLABLE_ID, ID_VALUE)),
                    field(
                            "drawableB",
                            "targetArtMeshB",
                            BASIC_GLUE_TARGET_B,
                            LIVE_GLUE_TARGET_B,
                            BasicDataValueCodec.TARGET_OBJECT_ID,
                            Set.of(LIVE_CONTROLLABLE_ID, ID_VALUE)),
                    field(
                            "bindVertexUids",
                            "bindVertexUids",
                            BASIC_GLUE_BIND_VERTEX_UIDS,
                            LIVE_GLUE_BIND_VERTEX_UIDS,
                            BasicDataValueCodec.LONG_ARRAY_SUMMARY),
                    field(
                            "weights",
                            "weights",
                            BASIC_GLUE_WEIGHTS,
                            LIVE_GLUE_WEIGHTS,
                            BasicDataValueCodec.FLOAT_ARRAY_SUMMARY),
                    field("editing", "isEditing", BASIC_GLUE_EDITING, LIVE_GLUE_EDITING, BasicDataValueCodec.BOOLEAN),
                    field(
                            "tabPosOnCanvas",
                            "tabPosOnCanvas",
                            BASIC_GLUE_TAB_POS,
                            LIVE_GLUE_TAB_POS,
                            BasicDataValueCodec.VECTOR2,
                            VECTOR_EXTRA)));

    private static final List<BasicDataFieldDescriptor> ALIAS_FIELDS = concat(
            BASE_CONTROLLABLE_FIELDS,
            List.of(
                    field("id", "id", BASIC_ALIAS_ID, LIVE_CONTROLLABLE_ID, BasicDataValueCodec.ID, Set.of(ID_VALUE)),
                    field(
                            "clippingMasks",
                            "clipGuidList",
                            BASIC_ALIAS_CLIP_GUID_LIST,
                            LIVE_ALIAS_CLIP_GUID_LIST,
                            BasicDataValueCodec.CLIP_GUID_LIST,
                            Set.of(GUID_VALUE)),
                    field(
                            "referenceObjectGuid",
                            "referenceObjectGuid",
                            BASIC_ALIAS_REF_GUID,
                            LIVE_ALIAS_REF_GUID,
                            BasicDataValueCodec.GUID,
                            Set.of(GUID_VALUE)),
                    field(
                            "useOffscreen",
                            "useOffscreen",
                            BASIC_ALIAS_USE_OFFSCREEN,
                            LIVE_ALIAS_USE_OFFSCREEN,
                            BasicDataValueCodec.BOOLEAN),
                    field(
                            "invertClippingMask",
                            "invertClippingMask",
                            BASIC_ALIAS_INVERT_CLIP,
                            LIVE_ALIAS_INVERT_CLIP,
                            BasicDataValueCodec.BOOLEAN),
                    field(
                            "colorComposition",
                            "colorComposition",
                            BASIC_ALIAS_COLOR_COMP,
                            LIVE_ALIAS_COLOR_COMP,
                            BasicDataValueCodec.ENUM),
                    field(
                            "alphaComposition",
                            "alphaComposition",
                            BASIC_ALIAS_ALPHA_COMP,
                            LIVE_ALIAS_ALPHA_COMP,
                            BasicDataValueCodec.ENUM)));

    private static final List<BasicDataFieldDescriptor> ART_PATH_BRUSH_FIELDS = List.of(
            field("id", "id", BRUSH_UNDO_ID, LIVE_BRUSH_ID, BasicDataValueCodec.ID, Set.of(ID_VALUE)),
            field("name", "name", BRUSH_UNDO_NAME, LIVE_BRUSH_NAME, BasicDataValueCodec.STRING),
            field(
                    "drawingCurveType",
                    "drawingCurveType",
                    BRUSH_UNDO_CURVE_TYPE,
                    LIVE_BRUSH_CURVE_TYPE,
                    BasicDataValueCodec.ENUM),
            field(
                    "widthCoefficient",
                    "widthCoefficient",
                    BRUSH_UNDO_WIDTH_COEFF,
                    LIVE_BRUSH_WIDTH_COEFF,
                    BasicDataValueCodec.FLOAT),
            field(
                    "textureUvData",
                    "textureUvData",
                    BRUSH_UNDO_TEXTURE_UV,
                    LIVE_BRUSH_TEXTURE_UV,
                    BasicDataValueCodec.TEXTURE_UV_DATA,
                    TEX_UV_EXTRA),
            field(
                    "fixWidthData",
                    "fixWidthData",
                    BRUSH_UNDO_FIX_WIDTH,
                    LIVE_BRUSH_FIX_WIDTH,
                    BasicDataValueCodec.FIX_WIDTH_DATA,
                    FIX_WIDTH_EXTRA),
            field(
                    "spriteData",
                    "spriteData",
                    BRUSH_UNDO_SPRITE,
                    LIVE_BRUSH_SPRITE,
                    BasicDataValueCodec.SPRITE_DATA,
                    SPRITE_EXTRA),
            field(
                    "textureInput",
                    "textureInput",
                    BRUSH_UNDO_TEXTURE_INPUT,
                    LIVE_BRUSH_TEXTURE_INPUT,
                    BasicDataValueCodec.TEXTURE_INPUT,
                    TEX_INPUT_EXTRA));

    private static final List<BasicDataFieldDescriptor> SCENE_BASIC_FIELDS = List.of(
            field("name", "sceneName", SCENE_BASIC_NAME, LIVE_SCENE_NAME, BasicDataValueCodec.STRING),
            field("tag", "tag", SCENE_BASIC_TAG, LIVE_SCENE_TAG, BasicDataValueCodec.NULLABLE_STRING),
            field(
                    "lockMarker",
                    "lockMarker",
                    SCENE_BASIC_LOCK_MARKER,
                    LIVE_SCENE_LOCK_MARKER,
                    BasicDataValueCodec.BOOLEAN),
            field(
                    "lockOnionSkinMarker",
                    "lockOnionSkinMarker",
                    SCENE_BASIC_LOCK_ONION,
                    LIVE_SCENE_LOCK_ONION,
                    BasicDataValueCodec.BOOLEAN),
            field(
                    "defaultParameterCurveType",
                    "defaultParameterCurveType",
                    SCENE_BASIC_PARAM_CURVE,
                    LIVE_SCENE_PARAM_CURVE,
                    BasicDataValueCodec.ENUM),
            field(
                    "defaultPartCurveType",
                    "defaultPartCurveType",
                    SCENE_BASIC_PART_CURVE,
                    LIVE_SCENE_PART_CURVE,
                    BasicDataValueCodec.ENUM),
            field("fixAspect", "fixAspect", SCENE_BASIC_FIX_ASPECT, LIVE_SCENE_FIX_ASPECT, BasicDataValueCodec.BOOLEAN),
            field(
                    "targetVersion",
                    "targetVersion",
                    SCENE_BASIC_TARGET_VER,
                    LIVE_SCENE_TARGET_VER,
                    BasicDataValueCodec.ENUM),
            field(
                    "exportMotionFile",
                    "isExportMotionFile",
                    SCENE_BASIC_EXPORT_MOTION,
                    LIVE_SCENE_EXPORT_MOTION,
                    BasicDataValueCodec.BOOLEAN),
            field(
                    "canvas",
                    "canvas",
                    SCENE_BASIC_CANVAS,
                    LIVE_SCENE_CANVAS,
                    BasicDataValueCodec.IMAGE_CANVAS,
                    IMAGE_CANVAS_EXTRA),
            field(
                    "marker",
                    "marker",
                    SCENE_BASIC_MARKER,
                    LIVE_SCENE_MARKER,
                    BasicDataValueCodec.INT_STRING_MAP_SUMMARY),
            field(
                    "onionSkinMarker",
                    "onionSkinMarker",
                    SCENE_BASIC_ONION_SKIN_MARKER,
                    LIVE_SCENE_ONION_SKIN_MARKER,
                    BasicDataValueCodec.INT_LIST_SUMMARY),
            field(
                    "movieInfo",
                    "movieInfo",
                    SCENE_BASIC_MOVIE_INFO,
                    LIVE_SCENE_MOVIE_INFO,
                    BasicDataValueCodec.MOVIE_INFO,
                    MOVIE_INFO_EXTRA),
            field(
                    "loopMotionEditAssist",
                    "loopMotionEditAssist",
                    SCENE_BASIC_LOOP_ASSIST,
                    LIVE_SCENE_LOOP_ASSIST,
                    BasicDataValueCodec.BOOLEAN));

    private static final List<BasicDataFieldDescriptor> SCENE_SELECTION_FIELDS = List.of(
            field(
                    "selectStartFrame",
                    "selectStartFrame",
                    SCENE_SEL_START_FRAME,
                    LIVE_TL_START_FRAME,
                    BasicDataValueCodec.NULLABLE_INTEGER),
            field(
                    "selectEndFrame",
                    "selectEndFrame",
                    SCENE_SEL_END_FRAME,
                    LIVE_TL_END_FRAME,
                    BasicDataValueCodec.NULLABLE_INTEGER),
            field(
                    "selectStartRow",
                    "selectStartRow",
                    SCENE_SEL_START_ROW,
                    LIVE_TL_START_ROW,
                    BasicDataValueCodec.NULLABLE_INTEGER),
            field(
                    "selectEndRow",
                    "selectEndRow",
                    SCENE_SEL_END_ROW,
                    LIVE_TL_END_ROW,
                    BasicDataValueCodec.NULLABLE_INTEGER),
            field(
                    "absoluteRangeStart",
                    "absoluteRangeStart",
                    SCENE_SEL_ABS_START,
                    LIVE_TL_ABS_START,
                    BasicDataValueCodec.NULLABLE_INTEGER),
            field(
                    "absoluteRangeEnd",
                    "absoluteRangeEnd",
                    SCENE_SEL_ABS_END,
                    LIVE_TL_ABS_END,
                    BasicDataValueCodec.NULLABLE_INTEGER),
            field(
                    "selectedTrack",
                    "selectedTrack",
                    SCENE_SEL_TRACK,
                    LIVE_TL_TRACK,
                    BasicDataValueCodec.TRACK_REF,
                    Set.of(LIVE_TRACK_GUID, GUID_VALUE)),
            field("dragOn", "dragOn", SCENE_SEL_DRAG_ON, LIVE_TL_DRAG_ON, BasicDataValueCodec.BOOLEAN),
            field(
                    "currentFramePos",
                    "currentFramePos",
                    SCENE_SEL_CUR_FRAME,
                    LIVE_TL_CUR_FRAME,
                    BasicDataValueCodec.NULLABLE_INTEGER),
            field(
                    "previousFramePos",
                    "previousFramePos",
                    SCENE_SEL_PREV_FRAME,
                    LIVE_TL_PREV_FRAME,
                    BasicDataValueCodec.NULLABLE_INTEGER));

    private static final List<BasicDataFieldDescriptor> TRACK_BASIC_FIELDS = List.of(
            field("name", "name", TRACK_BASIC_NAME, LIVE_TRACK_NAME, BasicDataValueCodec.STRING),
            field("start", "start", TRACK_BASIC_START, LIVE_TRACK_START, BasicDataValueCodec.INTEGER),
            field(
                    "internalOffset",
                    "internalOffset",
                    TRACK_BASIC_OFFSET,
                    LIVE_TRACK_OFFSET,
                    BasicDataValueCodec.INTEGER),
            field("duration", "duration", TRACK_BASIC_DURATION, LIVE_TRACK_DURATION, BasicDataValueCodec.INTEGER),
            field("editable", "editable", TRACK_BASIC_EDITABLE, LIVE_TRACK_EDITABLE, BasicDataValueCodec.BOOLEAN),
            field("visible", "visible", TRACK_BASIC_VISIBLE, LIVE_TRACK_VISIBLE, BasicDataValueCodec.BOOLEAN),
            field("mute", "mute", TRACK_BASIC_MUTE, LIVE_TRACK_MUTE, BasicDataValueCodec.BOOLEAN),
            field("guide", "isGuide", TRACK_BASIC_GUIDE, LIVE_TRACK_GUIDE, BasicDataValueCodec.BOOLEAN),
            field(
                    "userData",
                    "userData",
                    TRACK_BASIC_USER_DATA,
                    LIVE_TRACK_USER_DATA,
                    BasicDataValueCodec.INT_STRING_MAP_SUMMARY),
            new BasicDataFieldDescriptor(
                    "startFrame",
                    "startFrame",
                    TRACK_BASIC_START_FRAME,
                    LIVE_SOUND_TRACK_START_FRAME,
                    BasicDataValueCodec.NULLABLE_INTEGER,
                    Set.of(),
                    LIVE_SOUND_TRACK_CLASS));

    private static final Set<String> CORE_BASIC_DATA_ALIASES = Set.of(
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

    private static final Set<String> ART_MESH_BASIC_DATA_ALIASES = union(
            CORE_BASIC_DATA_ALIASES,
            Set.of(
                    BASIC_ART_MESH_CLASS,
                    BASIC_ART_MESH_CULLING,
                    "cubism.editor-model.art-mesh-source.class",
                    LIVE_CULLING));

    private static final Set<String> ART_PATH_BASIC_DATA_ALIASES =
            union(CORE_BASIC_DATA_ALIASES, EditorHistorySemanticSelectorContract.BASIC_DATA_ART_PATH_REQUIRED_ALIASES);

    private static final Set<String> WARP_BASIC_DATA_ALIASES = union(
            CORE_BASIC_DATA_ALIASES,
            Set.of(
                    BASIC_WARP_CLASS,
                    BASIC_WARP_COL,
                    BASIC_WARP_ROW,
                    "cubism.editor-model.warp-source.class",
                    LIVE_WARP_COL,
                    LIVE_WARP_ROW));

    private static final Set<String> ROTATION_BASIC_DATA_ALIASES =
            union(CORE_BASIC_DATA_ALIASES, Set.of(BASIC_ROTATION_CLASS, "cubism.editor-model.rotation-source.class"));

    private static final Set<String> PART_BASIC_DATA_ALIASES = union(
            CORE_BASIC_DATA_ALIASES,
            Set.of(BASIC_PART_CLASS, "cubism.editor-model.part-source.class", LIVE_PART_ID, PART_ID_VALUE));

    private static final Set<String> GLUE_BASIC_DATA_ALIASES =
            union(CORE_BASIC_DATA_ALIASES, Set.of(BASIC_GLUE_CLASS, "cubism.editor-model.glue-source.class"));

    private static final Set<String> DRAWABLE_BASIC_DATA_ALIASES = union(
            CORE_BASIC_DATA_ALIASES,
            Set.of(BASIC_DRAWABLE_CLASS, BASIC_DRAWABLE_INVERT_CLIP, LIVE_DRAWABLE_INVERT_CLIP));

    private static final Set<String> DEFORMER_BASIC_DATA_ALIASES =
            union(CORE_BASIC_DATA_ALIASES, Set.of(BASIC_DEFORMER_CLASS));

    private static final Set<String> AFFECTER_BASIC_DATA_ALIASES =
            union(CORE_BASIC_DATA_ALIASES, Set.of(BASIC_AFFECTER_CLASS));

    private static final Set<String> ALIAS_HANDLER_REQUIRED_ALIASES = union(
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

    private static final Set<String> BRUSH_HANDLER_REQUIRED_ALIASES = Set.of(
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

    private static final Set<String> SCENE_BASIC_HANDLER_REQUIRED_ALIASES = Set.of(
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

    private static final Set<String> TRACK_BASIC_HANDLER_REQUIRED_ALIASES = Set.of(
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

    private static final List<PayloadHandler> HANDLERS = List.of(
            new PayloadHandler(
                    TOPOLOGY_CLASS,
                    EditorHistorySemanticSelectorContract.ART_MESH_TOPOLOGY_REQUIRED_ALIASES,
                    BasicDataUndoDecoder::decodeTopology),
            basicControllableHandler(
                    BASIC_ART_MESH_CLASS,
                    ModelTargetProjection.TYPE_ART_MESH,
                    ART_MESH_BASIC_DATA_ALIASES,
                    ART_MESH_FIELDS),
            basicControllableHandler(
                    BASIC_ART_PATH_CLASS,
                    ModelTargetProjection.TYPE_ART_PATH,
                    ART_PATH_BASIC_DATA_ALIASES,
                    ART_PATH_FIELDS),
            basicControllableHandler(
                    BASIC_WARP_CLASS, ModelTargetProjection.TYPE_WARP_DEFORMER, WARP_BASIC_DATA_ALIASES, WARP_FIELDS),
            basicControllableHandler(
                    BASIC_ROTATION_CLASS,
                    ModelTargetProjection.TYPE_ROTATION_DEFORMER,
                    ROTATION_BASIC_DATA_ALIASES,
                    ROTATION_FIELDS),
            basicControllableHandler(
                    BASIC_PART_CLASS, ModelTargetProjection.TYPE_PART, PART_BASIC_DATA_ALIASES, PART_FIELDS),
            basicControllableHandler(
                    BASIC_GLUE_CLASS, ModelTargetProjection.TYPE_GLUE, GLUE_BASIC_DATA_ALIASES, GLUE_FIELDS),
            basicControllableHandler(
                    BASIC_ALIAS_CLASS, ModelTargetProjection.TYPE_ALIAS, ALIAS_HANDLER_REQUIRED_ALIASES, ALIAS_FIELDS),
            basicControllableHandler(BASIC_DRAWABLE_CLASS, null, DRAWABLE_BASIC_DATA_ALIASES, DRAWABLE_FIELDS),
            basicControllableHandler(BASIC_DEFORMER_CLASS, null, DEFORMER_BASIC_DATA_ALIASES, DEFORMER_FIELDS),
            basicControllableHandler(BASIC_AFFECTER_CLASS, null, AFFECTER_BASIC_DATA_ALIASES, AFFECTER_FIELDS),
            basicControllableHandler(BASIC_CLASS, null, CORE_BASIC_DATA_ALIASES, BASE_CONTROLLABLE_FIELDS),
            new PayloadHandler(
                    BRUSH_UNDO_CLASS, BRUSH_HANDLER_REQUIRED_ALIASES, BasicDataUndoDecoder::decodeArtPathBrush),
            new PayloadHandler(
                    SCENE_BASIC_CLASS,
                    SCENE_BASIC_HANDLER_REQUIRED_ALIASES,
                    BasicDataUndoDecoder::decodeSceneBasicData),
            new PayloadHandler(
                    SCENE_SEL_CLASS,
                    EditorHistorySemanticSelectorContract.SCENE_SELECTION_INFO_REQUIRED_ALIASES,
                    BasicDataUndoDecoder::decodeSceneSelectionInfo),
            new PayloadHandler(
                    TRACK_BASIC_CLASS,
                    TRACK_BASIC_HANDLER_REQUIRED_ALIASES,
                    BasicDataUndoDecoder::decodeTrackBasicData),
            new PayloadHandler(
                    TRACK_FORM_ANIM_CLASS,
                    EditorHistorySemanticSelectorContract.TRACK_FORM_ANIMATION_REQUIRED_ALIASES,
                    BasicDataUndoDecoder::decodeTrackFormAnimation));

    private static final Map<String, PayloadFieldCoverage> FIELD_COVERAGE_MANIFEST = buildFieldCoverageManifest();

    private BasicDataUndoDecoder() {}

    /** Decodes a {@code SimpleUndo} payload if it matches any of the 17 registered payload classes. */
    static Optional<NativeHistoryDecodeResult> tryDecode(
            final Object entry,
            final String label,
            final Object target,
            final Object undo,
            final Object redo,
            final NativeHistoryDecodeContext context) {
        if (undo == null || target == null) {
            return Optional.empty();
        }
        final VerifiedMemberResolver resolver = context.resolver();
        final HistoryDecoderCallSites handles = context.handles();
        for (final PayloadHandler handler : HANDLERS) {
            if (NativeHistoryDecoderRegistry.authorized(resolver, handler.requiredAliases())
                    && handles.isExactInstance(handler.classAlias(), undo)
                    && handles.isExactInstance(handler.classAlias(), target)) {
                return Optional.of(handler.decoder().decode(entry, label, target, undo, redo, context));
            }
        }
        return Optional.empty();
    }

    /**
     * Returns the declarative field coverage manifest across all 17 registered {@code *_forUndo}
     * / {@code *_forundo} payload classes, keyed by payload class selector alias.
     */
    static Map<String, PayloadFieldCoverage> fieldCoverageManifest() {
        return FIELD_COVERAGE_MANIFEST;
    }

    private static PayloadHandler basicControllableHandler(
            final String classAlias,
            final String explicitTargetType,
            final Set<String> requiredAliases,
            final List<BasicDataFieldDescriptor> descriptors) {
        return new PayloadHandler(
                classAlias,
                requiredAliases,
                (entry, label, target, undo, redo, context) -> decodeControllableBasicData(
                        entry, label, target, undo, redo, classAlias, explicitTargetType, descriptors, context));
    }

    private static NativeHistoryDecodeResult decodeControllableBasicData(
            final Object entry,
            final String label,
            final Object target,
            final Object undo,
            final Object redo,
            final String classAlias,
            final String explicitTargetType,
            final List<BasicDataFieldDescriptor> descriptors,
            final NativeHistoryDecodeContext context) {
        final VerifiedMemberResolver resolver = context.resolver();
        final Object source = readMember(resolver, context.handles(), BASIC_ORIGINAL, target);
        if (source == null) {
            return NativeHistoryDecodeResult.unsupported(DIAGNOSTIC_TARGET_UNRESOLVED);
        }
        final Optional<HistoryTarget> resolvedTarget = explicitTargetType != null
                ? Optional.of(ModelTargetProjection.resolveTyped(resolver, source, explicitTargetType))
                : ModelTargetProjection.resolve(resolver, source);
        if (resolvedTarget.isEmpty()) {
            return NativeHistoryDecodeResult.unsupported(DIAGNOSTIC_TARGET_UNRESOLVED);
        }
        return decodeDescriptorPayload(
                entry, label, undo, redo, classAlias, source, resolvedTarget.orElseThrow(), descriptors, context);
    }

    private static NativeHistoryDecodeResult decodeArtPathBrush(
            final Object entry,
            final String label,
            final Object target,
            final Object undo,
            final Object redo,
            final NativeHistoryDecodeContext context) {
        final VerifiedMemberResolver resolver = context.resolver();
        final Object source = readMember(resolver, context.handles(), BRUSH_UNDO_ORIGINAL, target);
        final Optional<HistoryTarget> resolvedTarget = ModelTargetProjection.resolveArtPathBrush(resolver, source);
        if (resolvedTarget.isEmpty()) {
            return NativeHistoryDecodeResult.unsupported(DIAGNOSTIC_TARGET_UNRESOLVED);
        }
        return decodeDescriptorPayload(
                entry,
                label,
                undo,
                redo,
                BRUSH_UNDO_CLASS,
                source,
                resolvedTarget.orElseThrow(),
                ART_PATH_BRUSH_FIELDS,
                context);
    }

    private static NativeHistoryDecodeResult decodeSceneBasicData(
            final Object entry,
            final String label,
            final Object target,
            final Object undo,
            final Object redo,
            final NativeHistoryDecodeContext context) {
        final VerifiedMemberResolver resolver = context.resolver();
        final Object source = readMember(resolver, context.handles(), SCENE_BASIC_ORIGINAL, target);
        final Optional<HistoryTarget> resolvedTarget = ModelTargetProjection.resolveScene(resolver, source);
        if (resolvedTarget.isEmpty()) {
            return NativeHistoryDecodeResult.unsupported(DIAGNOSTIC_TARGET_UNRESOLVED);
        }
        return decodeDescriptorPayload(
                entry,
                label,
                undo,
                redo,
                SCENE_BASIC_CLASS,
                source,
                resolvedTarget.orElseThrow(),
                SCENE_BASIC_FIELDS,
                context);
    }

    private static NativeHistoryDecodeResult decodeSceneSelectionInfo(
            final Object entry,
            final String label,
            final Object target,
            final Object undo,
            final Object redo,
            final NativeHistoryDecodeContext context) {
        final VerifiedMemberResolver resolver = context.resolver();
        final HistoryDecoderCallSites handles = context.handles();
        final Object source = readMember(resolver, handles, SCENE_SEL_ORIGINAL, target);
        final Optional<HistoryTarget> resolvedTarget = ModelTargetProjection.resolveScene(resolver, source);
        if (resolvedTarget.isEmpty()) {
            return NativeHistoryDecodeResult.unsupported(DIAGNOSTIC_TARGET_UNRESOLVED);
        }
        final HistoryTarget historyTarget = resolvedTarget.orElseThrow();
        final PostState postState = resolvePostState(handles, entry, SCENE_SEL_CLASS, redo, source, context);
        if (postState.kind() == PostStateKind.UNSUPPORTED_VALUE) {
            return NativeHistoryDecodeResult.unsupported(DIAGNOSTIC_VALUE_UNSUPPORTED);
        }
        if (postState.kind() == PostStateKind.UNAVAILABLE) {
            return targetOnlyResult(historyTarget, label, context);
        }
        final boolean useLivePost = postState.useLivePost();
        final Object postHolder = useLivePost ? handles.invoke(LIVE_SCENE_TIMELINE_INFO, source) : postState.holder();
        if (postHolder == null) {
            return targetOnlyResult(historyTarget, label, context);
        }
        final List<HistoryChange> changes = new ArrayList<>();
        diffDescriptors(resolver, handles, undo, postHolder, useLivePost, SCENE_SELECTION_FIELDS, changes);
        return finalizeDetail(historyTarget, label, changes, context);
    }

    private static NativeHistoryDecodeResult decodeTrackBasicData(
            final Object entry,
            final String label,
            final Object target,
            final Object undo,
            final Object redo,
            final NativeHistoryDecodeContext context) {
        final VerifiedMemberResolver resolver = context.resolver();
        final Object source = readMember(resolver, context.handles(), TRACK_BASIC_ORIGINAL, target);
        final Optional<HistoryTarget> resolvedTarget = ModelTargetProjection.resolveTrack(resolver, source);
        if (resolvedTarget.isEmpty()) {
            return NativeHistoryDecodeResult.unsupported(DIAGNOSTIC_TARGET_UNRESOLVED);
        }
        return decodeDescriptorPayload(
                entry,
                label,
                undo,
                redo,
                TRACK_BASIC_CLASS,
                source,
                resolvedTarget.orElseThrow(),
                TRACK_BASIC_FIELDS,
                context);
    }

    private static NativeHistoryDecodeResult decodeDescriptorPayload(
            final Object entry,
            final String label,
            final Object undo,
            final Object redo,
            final String classAlias,
            final Object source,
            final HistoryTarget historyTarget,
            final List<BasicDataFieldDescriptor> descriptors,
            final NativeHistoryDecodeContext context) {
        final VerifiedMemberResolver resolver = context.resolver();
        final HistoryDecoderCallSites handles = context.handles();
        final PostState postState = resolvePostState(handles, entry, classAlias, redo, source, context);
        if (postState.kind() == PostStateKind.UNSUPPORTED_VALUE) {
            return NativeHistoryDecodeResult.unsupported(DIAGNOSTIC_VALUE_UNSUPPORTED);
        }
        if (postState.kind() == PostStateKind.UNAVAILABLE) {
            return targetOnlyResult(historyTarget, label, context);
        }
        final List<HistoryChange> changes = new ArrayList<>();
        diffDescriptors(resolver, handles, undo, postState.holder(), postState.useLivePost(), descriptors, changes);
        return finalizeDetail(historyTarget, label, changes, context);
    }

    private static void diffDescriptors(
            final VerifiedMemberResolver resolver,
            final HistoryDecoderCallSites handles,
            final Object undo,
            final Object postHolder,
            final boolean useLivePost,
            final List<BasicDataFieldDescriptor> descriptors,
            final List<HistoryChange> changes) {
        for (final BasicDataFieldDescriptor descriptor : descriptors) {
            if (!isDescriptorAuthorized(resolver, useLivePost, descriptor)) {
                continue;
            }
            final Object beforeRaw = readMember(resolver, handles, descriptor.undoAlias(), undo);
            final Object afterRaw;
            if (useLivePost) {
                if (descriptor.liveInstanceGuardAlias() != null
                        && !handles.isInstance(descriptor.liveInstanceGuardAlias(), postHolder)) {
                    afterRaw = null;
                } else {
                    afterRaw = handles.invoke(descriptor.liveAlias(), postHolder);
                }
            } else {
                afterRaw = readMember(resolver, handles, descriptor.undoAlias(), postHolder);
            }
            descriptor.codec().compare(handles, changes, descriptor.property(), beforeRaw, afterRaw);
        }
    }

    private static boolean isDescriptorAuthorized(
            final VerifiedMemberResolver resolver,
            final boolean useLivePost,
            final BasicDataFieldDescriptor descriptor) {
        if (!hasPair(resolver, useLivePost, descriptor.liveAlias(), descriptor.undoAlias())) {
            return false;
        }
        if (useLivePost
                && descriptor.liveInstanceGuardAlias() != null
                && !resolver.hasAlias(descriptor.liveInstanceGuardAlias())) {
            return false;
        }
        for (final String extra : descriptor.extraAliases()) {
            if (!resolver.hasAlias(extra)) {
                return false;
            }
        }
        return true;
    }

    private static NativeHistoryDecodeResult decodeTrackFormAnimation(
            final Object entry,
            final String label,
            final Object target,
            final Object undo,
            final Object redo,
            final NativeHistoryDecodeContext context) {
        final VerifiedMemberResolver resolver = context.resolver();
        final HistoryDecoderCallSites handles = context.handles();
        final Object source = readMember(resolver, handles, TRACK_FORM_ANIM_ORIGINAL, target);
        final Optional<HistoryTarget> resolvedTarget = ModelTargetProjection.resolveTrack(resolver, source);
        if (resolvedTarget.isEmpty()) {
            return NativeHistoryDecodeResult.unsupported(DIAGNOSTIC_TARGET_UNRESOLVED);
        }
        final HistoryTarget historyTarget = resolvedTarget.orElseThrow();
        final PostState postState = resolvePostState(handles, entry, TRACK_FORM_ANIM_CLASS, redo, source, context);
        if (postState.kind() == PostStateKind.UNSUPPORTED_VALUE) {
            return NativeHistoryDecodeResult.unsupported(DIAGNOSTIC_VALUE_UNSUPPORTED);
        }
        if (postState.kind() == PostStateKind.UNAVAILABLE) {
            return targetOnlyResult(historyTarget, label, context);
        }
        final Object beforeSet = readMember(resolver, handles, TRACK_FORM_ANIM_SET, undo);
        final Object afterSet;
        if (postState.useLivePost()) {
            afterSet = handles.isInstance(LIVE_TRACK_MODEL_CLASS, source)
                    ? handles.invoke(LIVE_TRACK_FORM_ANIM_SET, source)
                    : null;
        } else {
            afterSet = readMember(resolver, handles, TRACK_FORM_ANIM_SET, postState.holder());
        }
        final List<HistoryChange> changes = new ArrayList<>();
        final String beforeSummary = formAnimationSummary(resolver, handles, beforeSet);
        final String afterSummary = formAnimationSummary(resolver, handles, afterSet);
        addChangeIfDifferent(changes, "formAnimation", beforeSummary, afterSummary);
        if (hasPair(resolver, postState.useLivePost(), LIVE_TRACK_FORM_EDIT, TRACK_FORM_ANIM_EDIT_EFFECT)
                && resolver.hasAlias(FORM_EDIT_APPLY)
                && resolver.hasAlias(FORM_EDIT_LOCAL)
                && resolver.hasAlias(FORM_EDIT_FLATTEN)) {
            final Object beforeEffect = readMember(resolver, handles, TRACK_FORM_ANIM_EDIT_EFFECT, undo);
            final Object afterEffect;
            if (postState.useLivePost()) {
                if (handles.liveTrackModelClass == null) {
                    throw HistoryDecoderCallSites.missing(LIVE_TRACK_MODEL_CLASS);
                }
                if (handles.liveTrackModelClass.isInstance(source)) {
                    if (handles.liveTrackFormEdit == null) {
                        throw HistoryDecoderCallSites.missing(LIVE_TRACK_FORM_EDIT);
                    }
                    afterEffect = handles.liveTrackFormEdit.invoke(source);
                } else {
                    afterEffect = null;
                }
            } else {
                afterEffect = readMember(resolver, handles, TRACK_FORM_ANIM_EDIT_EFFECT, postState.holder());
            }
            addChangeIfDifferent(
                    changes,
                    "formEditEffect",
                    formatFormEditEffect(handles, beforeEffect),
                    formatFormEditEffect(handles, afterEffect));
        }
        if (changes.isEmpty()) {
            return NativeHistoryDecodeResult.noChange(DIAGNOSTIC_UNCHANGED);
        }
        return finalizeDetail(historyTarget, label, changes, context);
    }

    private static NativeHistoryDecodeResult decodeTopology(
            final Object entry,
            final String label,
            final Object target,
            final Object undo,
            final Object redo,
            final NativeHistoryDecodeContext context) {
        final VerifiedMemberResolver resolver = context.resolver();
        final HistoryDecoderCallSites handles = context.handles();
        final Object source = readMember(resolver, handles, TOPOLOGY_ORIGINAL, target);
        if (source == null) {
            return NativeHistoryDecodeResult.unsupported(DIAGNOSTIC_TARGET_UNRESOLVED);
        }
        final HistoryTarget historyTarget =
                ModelTargetProjection.resolveTyped(resolver, source, ModelTargetProjection.TYPE_ART_MESH);
        final PostState postState = resolvePostState(handles, entry, TOPOLOGY_CLASS, redo, source, context);
        if (postState.kind() == PostStateKind.UNSUPPORTED_VALUE) {
            return NativeHistoryDecodeResult.unsupported(DIAGNOSTIC_VALUE_UNSUPPORTED);
        }
        if (postState.kind() == PostStateKind.UNAVAILABLE) {
            return targetOnlyResult(historyTarget, label, context);
        }
        final boolean useLivePost = postState.useLivePost();
        final Object postHolder = postState.holder();
        final Object beforePos = readMember(resolver, handles, TOPOLOGY_POSITIONS, undo);
        final Object beforeIdx = readMember(resolver, handles, TOPOLOGY_INDICES, undo);
        final Object afterPos =
                readPost(resolver, handles, useLivePost, LIVE_MESH_POSITIONS, TOPOLOGY_POSITIONS, postHolder);
        final Object afterIdx =
                readPost(resolver, handles, useLivePost, LIVE_MESH_INDICES, TOPOLOGY_INDICES, postHolder);
        if (!(beforePos instanceof float[] bPos)
                || !(beforeIdx instanceof int[] bIdx)
                || !(afterPos instanceof float[] aPos)
                || !(afterIdx instanceof int[] aIdx)) {
            return NativeHistoryDecodeResult.unsupported(DIAGNOSTIC_VALUE_UNSUPPORTED);
        }
        final List<HistoryChange> changes = new ArrayList<>();
        if (!Arrays.equals(bPos, aPos) || !Arrays.equals(bIdx, aIdx)) {
            changes.add(new HistoryChange(
                    HistoryChange.Operation.SET,
                    Optional.of(0),
                    Optional.of("meshTopology"),
                    Optional.of(topologySummary(bPos.length, bIdx.length)),
                    Optional.of(topologySummary(aPos.length, aIdx.length)),
                    OBJECT_CONTEXT));
        }
        if (hasPair(resolver, useLivePost, LIVE_MESH_UVS, TOPOLOGY_UVS)) {
            final Object beforeUvs = readMember(resolver, handles, TOPOLOGY_UVS, undo);
            final Object afterUvs = readPost(resolver, handles, useLivePost, LIVE_MESH_UVS, TOPOLOGY_UVS, postHolder);
            if (beforeUvs instanceof float[] bUvs && afterUvs instanceof float[] aUvs) {
                if (!Arrays.equals(bUvs, aUvs)) {
                    addChangeIfDifferent(changes, "uvs", formatFloatArraySummary(bUvs), formatFloatArraySummary(aUvs));
                }
            } else if ((beforeUvs == null || beforeUvs instanceof float[])
                    && (afterUvs == null || afterUvs instanceof float[])) {
                addChangeIfDifferent(
                        changes, "uvs", formatFloatArraySummary(beforeUvs), formatFloatArraySummary(afterUvs));
            }
        }
        if (hasPair(resolver, useLivePost, LIVE_CULLING, TOPOLOGY_CULLING)) {
            final Object beforeCulling = readMember(resolver, handles, TOPOLOGY_CULLING, undo);
            final Object afterCulling =
                    readPost(resolver, handles, useLivePost, LIVE_CULLING, TOPOLOGY_CULLING, postHolder);
            compareBoolean(changes, "culling", beforeCulling, afterCulling);
        }
        if (changes.isEmpty()) {
            return NativeHistoryDecodeResult.noChange(DIAGNOSTIC_UNCHANGED);
        }
        return finalizeDetail(historyTarget, label, changes, context);
    }

    private static PostState resolvePostState(
            final HistoryDecoderCallSites handles,
            final Object entry,
            final String classAlias,
            final Object redo,
            final Object source,
            final NativeHistoryDecodeContext context) {
        if (redo != null) {
            if (!handles.isExactInstance(classAlias, redo)) {
                return PostState.unsupportedValue();
            }
            return PostState.fromRedo(redo);
        }
        if (context.mayReadLiveTarget(entry)) {
            return PostState.fromLive(source);
        }
        return PostState.unavailable();
    }

    static NativeHistoryDecodeResult targetOnlyResult(
            final HistoryTarget historyTarget, final String label, final NativeHistoryDecodeContext context) {
        if (historyTarget.id().isEmpty() && historyTarget.displayName().isEmpty()) {
            return NativeHistoryDecodeResult.unsupported(DIAGNOSTIC_POST_UNAVAILABLE);
        }
        return NativeHistoryDecodeResult.decoded(new HistoryEntryDetail(
                context.boundedLabel(label),
                HistoryAction.DetailLevel.PARTIAL,
                HistoryOrigin.hostUnattributed(),
                List.of(historyTarget),
                List.of(),
                Optional.empty(),
                Optional.of(DIAGNOSTIC_POST_UNAVAILABLE)));
    }

    static NativeHistoryDecodeResult finalizeDetail(
            final HistoryTarget historyTarget,
            final String label,
            final List<HistoryChange> changes,
            final NativeHistoryDecodeContext context) {
        if (changes.isEmpty()) {
            return NativeHistoryDecodeResult.noChange(DIAGNOSTIC_UNCHANGED);
        }
        final boolean hasId = historyTarget.id().isPresent();
        return NativeHistoryDecodeResult.decoded(new HistoryEntryDetail(
                context.boundedLabel(label),
                hasId ? HistoryAction.DetailLevel.FULL : HistoryAction.DetailLevel.PARTIAL,
                HistoryOrigin.hostUnattributed(),
                List.of(historyTarget),
                List.copyOf(changes),
                Optional.empty(),
                hasId ? Optional.empty() : Optional.of(DIAGNOSTIC_TARGET_UNRESOLVED)));
    }

    static void compareString(
            final List<HistoryChange> changes, final String property, final Object beforeRaw, final Object afterRaw) {
        final String before = ModelTargetProjection.semanticString(beforeRaw);
        final String after = ModelTargetProjection.semanticString(afterRaw);
        if (before.isEmpty() || after.isEmpty() || before.equals(after)) {
            return;
        }
        changes.add(new HistoryChange(
                HistoryChange.Operation.SET,
                Optional.of(0),
                Optional.of(property),
                Optional.of(before),
                Optional.of(after),
                OBJECT_CONTEXT));
    }

    static void compareBoolean(
            final List<HistoryChange> changes, final String property, final Object beforeRaw, final Object afterRaw) {
        if (!(beforeRaw instanceof Boolean left) || !(afterRaw instanceof Boolean right)) {
            return;
        }
        if (Objects.equals(left, right)) {
            return;
        }
        changes.add(new HistoryChange(
                HistoryChange.Operation.SET,
                Optional.of(0),
                Optional.of(property),
                Optional.of(Boolean.toString(left)),
                Optional.of(Boolean.toString(right)),
                OBJECT_CONTEXT));
    }

    private static String topologySummary(final int positionFloats, final int indexCount) {
        return HistoryVocabulary.encodeValueToken(
                "MESH_TOPOLOGY",
                Integer.toString(positionFloats / COORDINATES_PER_VERTEX),
                Integer.toString(indexCount / INDICES_PER_TRIANGLE));
    }

    private static String formAnimationSummary(
            final VerifiedMemberResolver resolver,
            final HistoryDecoderCallSites handles,
            final Object formAnimationSet) {
        if (formAnimationSet == null) {
            return HistoryVocabulary.encodeValueToken("FORM_ANIMATION_ALL_FRAMES", "0", "0", "0", "0");
        }
        final FormScopeSummary global = summarizeFormScope(resolver, handles, formAnimationSet, Boolean.FALSE);
        final FormScopeSummary local = summarizeFormScope(resolver, handles, formAnimationSet, Boolean.TRUE);
        return HistoryVocabulary.encodeValueToken(
                "FORM_ANIMATION_ALL_FRAMES",
                Integer.toString(global.targets()),
                global.keyframes() + (global.truncated() ? "+" : ""),
                Integer.toString(local.targets()),
                local.keyframes() + (local.truncated() ? "+" : ""));
    }

    private static FormScopeSummary summarizeFormScope(
            final VerifiedMemberResolver resolver,
            final HistoryDecoderCallSites handles,
            final Object formAnimationSet,
            final Boolean isLocal) {
        final Object rawMap = handles.invoke(FORM_ANIM_SET_MAP, formAnimationSet, isLocal);
        if (!(rawMap instanceof Map<?, ?> formMap)) {
            return new FormScopeSummary(0, 0, false);
        }
        int targets = 0;
        int keyframes = 0;
        boolean truncated = false;
        for (final Object value : formMap.values()) {
            if (targets >= NativeHistoryDecodeContext.MAX_NODES) {
                truncated = true;
                break;
            }
            targets++;
            if (value instanceof Map<?, ?> nestedMap) {
                keyframes += nestedMap.size();
            } else if (value instanceof Collection<?> nestedCollection) {
                keyframes += nestedCollection.size();
            } else if (value != null && resolver.hasAlias(FORM_KEY_FORMS_KEYFRAMES)) {
                final Object rawList = handles.invoke(FORM_KEY_FORMS_KEYFRAMES, value);
                if (rawList instanceof Collection<?> keyformList) {
                    keyframes += keyformList.size();
                }
            }
        }
        return new FormScopeSummary(formMap.size(), keyframes, truncated);
    }

    private static boolean hasPair(
            final VerifiedMemberResolver resolver,
            final boolean useLivePost,
            final String liveAlias,
            final String undoAlias) {
        return resolver.hasAlias(undoAlias) && (!useLivePost || resolver.hasAlias(liveAlias));
    }

    private static Set<String> union(final Set<String> first, final Set<String> second) {
        final LinkedHashSet<String> combined = new LinkedHashSet<>(first);
        combined.addAll(second);
        return Set.copyOf(combined);
    }

    private static List<BasicDataFieldDescriptor> concat(
            final List<BasicDataFieldDescriptor> base, final List<BasicDataFieldDescriptor> extra) {
        final List<BasicDataFieldDescriptor> combined = new ArrayList<>(base.size() + extra.size());
        combined.addAll(base);
        combined.addAll(extra);
        return List.copyOf(combined);
    }

    private static BasicDataFieldDescriptor field(
            final String property,
            final String hostFieldName,
            final String undoAlias,
            final String liveAlias,
            final BasicDataValueCodec codec) {
        return new BasicDataFieldDescriptor(property, hostFieldName, undoAlias, liveAlias, codec, Set.of(), null);
    }

    private static BasicDataFieldDescriptor field(
            final String property,
            final String hostFieldName,
            final String undoAlias,
            final String liveAlias,
            final BasicDataValueCodec codec,
            final Set<String> extraAliases) {
        return new BasicDataFieldDescriptor(property, hostFieldName, undoAlias, liveAlias, codec, extraAliases, null);
    }

    private static final int MAX_CHANGE_VALUE_LENGTH = 256;

    private static void addChangeIfDifferent(
            final List<HistoryChange> changes, final String property, final String before, final String after) {
        if (before.equals(after)) {
            return;
        }
        changes.add(new HistoryChange(
                HistoryChange.Operation.SET,
                Optional.of(0),
                Optional.of(property),
                Optional.of(boundValue(before)),
                Optional.of(boundValue(after)),
                OBJECT_CONTEXT));
    }

    private static String boundValue(final String value) {
        if (value.length() <= MAX_CHANGE_VALUE_LENGTH) {
            return value;
        }
        return value.substring(0, MAX_CHANGE_VALUE_LENGTH - 3) + "...";
    }

    private static String guidValue(final HistoryDecoderCallSites handles, final Object guid) {
        if (guid == null) {
            return "";
        }
        return ModelTargetProjection.semanticString(handles.invoke(GUID_VALUE, guid));
    }

    private static String idValue(final HistoryDecoderCallSites handles, final String valueAlias, final Object idObj) {
        if (idObj == null) {
            return "";
        }
        return ModelTargetProjection.semanticString(handles.invoke(valueAlias, idObj));
    }

    private static String formatColor(final HistoryDecoderCallSites handles, final Object colorObj) {
        if (colorObj == null) {
            return "";
        }
        final Object rRaw = handles.invoke(COLOR_RED, colorObj);
        final Object gRaw = handles.invoke(COLOR_GREEN, colorObj);
        final Object bRaw = handles.invoke(COLOR_BLUE, colorObj);
        final Object aRaw = handles.invoke(COLOR_ALPHA, colorObj);
        if (!(rRaw instanceof Number r)
                || !(gRaw instanceof Number g)
                || !(bRaw instanceof Number b)
                || !(aRaw instanceof Number a)) {
            return "";
        }
        final int ri = clampByte(r.floatValue());
        final int gi = clampByte(g.floatValue());
        final int bi = clampByte(b.floatValue());
        final int ai = clampByte(a.floatValue());
        return String.format(Locale.ROOT, "#%02X%02X%02X%02X", ri, gi, bi, ai);
    }

    private static int clampByte(final float value) {
        if (!Float.isFinite(value)) {
            return 0;
        }
        return Math.max(0, Math.min(255, Math.round(value * 255.0f)));
    }

    private static String formatLabelColor(final HistoryDecoderCallSites handles, final Object labelColorObj) {
        if (labelColorObj == null) {
            return "";
        }
        final Object typeRaw = handles.invoke(LABEL_COLOR_TYPE, labelColorObj);
        final String typeName = typeRaw instanceof Enum<?> e
                ? HistoryEnumValueEncoder.encode(HistoryEnumValueEncoder.Domain.LABEL_COLOR_TYPE, e)
                : "";
        final String color = formatColor(handles, handles.invoke(LABEL_COLOR_COLOR, labelColorObj));
        final String custom = formatColor(handles, handles.invoke(LABEL_COLOR_CUSTOMIZED, labelColorObj));
        if (typeName.isEmpty() && color.isEmpty() && custom.isEmpty()) {
            return "";
        }
        final List<String> parts = new ArrayList<>(3);
        if (!typeName.isEmpty()) {
            parts.add(HistoryVocabulary.encodeValueToken("LABEL_COLOR_TYPE", typeName));
        }
        if (!color.isEmpty()) {
            parts.add(HistoryVocabulary.encodeValueToken("LABEL_COLOR_COLOR", color));
        }
        if (!custom.isEmpty()) {
            parts.add(HistoryVocabulary.encodeValueToken("LABEL_COLOR_CUSTOM", custom));
        }
        return encodeSummaryParts(parts);
    }

    private static String formatVector2(final HistoryDecoderCallSites handles, final Object vecObj) {
        if (vecObj == null) {
            return "";
        }
        final Object xRaw = handles.invoke(VECTOR_X, vecObj);
        final Object yRaw = handles.invoke(VECTOR_Y, vecObj);
        if (!(xRaw instanceof Number xNum) || !(yRaw instanceof Number yNum)) {
            return "";
        }
        final float x = normalizeZero(xNum.floatValue());
        final float y = normalizeZero(yNum.floatValue());
        if (!Float.isFinite(x) || !Float.isFinite(y)) {
            return "";
        }
        return x + "," + y;
    }

    private static String formatClipGuidList(final HistoryDecoderCallSites handles, final Object listObj) {
        if (!(listObj instanceof Collection<?> list) || list.isEmpty()) {
            return "";
        }
        final StringBuilder sb = new StringBuilder();
        int included = 0;
        for (final Object item : list) {
            if (included >= NativeHistoryDecodeContext.MAX_NODES) {
                break;
            }
            final String guid = guidValue(handles, item);
            if (!guid.isEmpty()) {
                if (sb.length() > 0) {
                    sb.append(',');
                }
                sb.append(guid);
                included++;
            }
        }
        if (list.size() > NativeHistoryDecodeContext.MAX_NODES) {
            if (sb.length() > 0) {
                sb.append(',');
            }
            sb.append('+').append(list.size() - NativeHistoryDecodeContext.MAX_NODES);
        }
        return sb.toString();
    }

    private static String formatLongArraySummary(final Object raw) {
        if (!(raw instanceof long[] values)) {
            return "";
        }
        if (values.length == 0) {
            return HistoryVocabulary.encodeValueToken("ITEM_COUNT", "0");
        }
        return HistoryVocabulary.encodeValueToken(
                "ARRAY_SUMMARY",
                Integer.toString(values.length),
                String.format(Locale.ROOT, "%08x", Arrays.hashCode(values)));
    }

    private static String formatFloatArraySummary(final Object raw) {
        if (!(raw instanceof float[] values)) {
            return "";
        }
        if (values.length == 0) {
            return HistoryVocabulary.encodeValueToken("ITEM_COUNT", "0");
        }
        int hash = 1;
        for (final float v : values) {
            hash = 31 * hash + Float.floatToIntBits(normalizeZero(v));
        }
        return HistoryVocabulary.encodeValueToken(
                "ARRAY_SUMMARY", Integer.toString(values.length), String.format(Locale.ROOT, "%08x", hash));
    }

    private static String formatIntArraySummary(final Object raw) {
        if (!(raw instanceof int[] values)) {
            return "";
        }
        if (values.length == 0) {
            return HistoryVocabulary.encodeValueToken("ITEM_COUNT", "0");
        }
        return HistoryVocabulary.encodeValueToken(
                "ARRAY_SUMMARY",
                Integer.toString(values.length),
                String.format(Locale.ROOT, "%08x", Arrays.hashCode(values)));
    }

    private static String formatIntStringMapSummary(final Object raw) {
        if (!(raw instanceof Map<?, ?> map) || map.isEmpty()) {
            return "";
        }
        final List<Integer> keys = new ArrayList<>();
        for (final Object key : map.keySet()) {
            if (key instanceof Integer intKey) {
                keys.add(intKey);
            }
        }
        Collections.sort(keys);
        final List<String> previewItems = new ArrayList<>(Math.min(keys.size(), NativeHistoryDecodeContext.MAX_NODES));
        int hash = 1;
        for (final Integer key : keys) {
            final String val = ModelTargetProjection.semanticString(map.get(key));
            hash = 31 * hash + Objects.hash(key, val);
            if (previewItems.size() < NativeHistoryDecodeContext.MAX_NODES) {
                previewItems.add(key + "=" + val);
            }
        }
        return encodeBoundedCollectionSummary(
                "ENTRY_COUNT", map.size(), "MAP_ENTRIES", previewItems, keys.size(), hash);
    }

    private static String formatIntListSummary(final Object raw) {
        if (!(raw instanceof Collection<?> list) || list.isEmpty()) {
            return "";
        }
        final List<String> previewItems = new ArrayList<>(Math.min(list.size(), NativeHistoryDecodeContext.MAX_NODES));
        int hash = 1;
        for (final Object item : list) {
            if (item instanceof Integer intVal) {
                hash = 31 * hash + intVal;
                if (previewItems.size() < NativeHistoryDecodeContext.MAX_NODES) {
                    previewItems.add(intVal.toString());
                }
            }
        }
        return encodeBoundedCollectionSummary("ITEM_COUNT", list.size(), "FRAME_LIST", previewItems, list.size(), hash);
    }

    private static String encodeBoundedCollectionSummary(
            final String countToken,
            final int totalCount,
            final String previewToken,
            final List<String> previewItems,
            final int totalElements,
            final int hash) {
        final String countEncoded = HistoryVocabulary.encodeValueToken(countToken, Integer.toString(totalCount));
        final String hashEncoded =
                HistoryVocabulary.encodeValueToken("VALUE_HASH", String.format(Locale.ROOT, "%08x", hash));
        for (int limit = previewItems.size(); limit >= 0; limit--) {
            final boolean truncated = limit < totalElements;
            final List<String> parts = new ArrayList<>(3);
            parts.add(countEncoded);
            if (limit > 0) {
                final StringBuilder preview = new StringBuilder();
                for (int i = 0; i < limit; i++) {
                    if (i > 0) {
                        preview.append(',');
                    }
                    preview.append(previewItems.get(i));
                }
                if (truncated) {
                    preview.append(",+").append(totalElements - limit);
                }
                parts.add(HistoryVocabulary.encodeValueToken(previewToken, preview.toString()));
            }
            if (truncated) {
                parts.add(hashEncoded);
            }
            final String encoded = encodeSummaryParts(parts);
            if (encoded.length() <= MAX_CHANGE_VALUE_LENGTH) {
                return encoded;
            }
        }
        return encodeSummaryParts(List.of(countEncoded, hashEncoded));
    }

    private static String formatImageCanvas(final HistoryDecoderCallSites handles, final Object canvas) {
        if (canvas == null) {
            return "";
        }
        final Object w = handles.invoke(IMAGE_CANVAS_WIDTH, canvas);
        final Object h = handles.invoke(IMAGE_CANVAS_HEIGHT, canvas);
        final String bg = formatColor(handles, handles.invoke(IMAGE_CANVAS_BACKGROUND, canvas));
        if (!(w instanceof Integer wi) || !(h instanceof Integer hi)) {
            return "";
        }
        final String sizeToken = HistoryVocabulary.encodeValueToken("IMAGE_SIZE", wi.toString(), hi.toString());
        if (bg.isEmpty()) {
            return sizeToken;
        }
        return HistoryVocabulary.encodeValueToken(
                "SUMMARY_LIST", List.of(sizeToken, HistoryVocabulary.encodeValueToken("CANVAS_BACKGROUND", bg)));
    }

    private static String formatMovieInfo(final HistoryDecoderCallSites handles, final Object info) {
        if (info == null) {
            return "";
        }
        final Object w = handles.invoke(MOVIE_INFO_WIDTH, info);
        final Object h = handles.invoke(MOVIE_INFO_HEIGHT, info);
        final Object fps = handles.invoke(MOVIE_INFO_FPS, info);
        final Object duration = handles.invoke(MOVIE_INFO_DURATION, info);
        final Object start = handles.invoke(MOVIE_INFO_START_FRAME, info);
        final Object loop = handles.invoke(MOVIE_INFO_LOOP_MOTION, info);
        final Object wsStart = handles.invoke(MOVIE_INFO_WS_START, info);
        final Object wsEnd = handles.invoke(MOVIE_INFO_WS_END, info);
        if (!(w instanceof Integer wi) || !(h instanceof Integer hi) || !(fps instanceof Number fpsNum)) {
            return "";
        }
        final String loopToken = loop instanceof Boolean b
                ? HistoryVocabulary.encodeBoolean(b)
                : HistoryVocabulary.encodeValueToken("UNKNOWN");
        final List<String> parts = new ArrayList<>();
        parts.add(HistoryVocabulary.encodeValueToken("IMAGE_SIZE", Integer.toString(wi), Integer.toString(hi)));
        parts.add(HistoryVocabulary.encodeValueToken("DOMAIN_FPS", Double.toString(fpsNum.doubleValue())));
        parts.add(HistoryVocabulary.encodeValueToken("DOMAIN_DURATION", formatNullableMovieNumber(duration)));
        parts.add(HistoryVocabulary.encodeValueToken("DOMAIN_START", formatNullableMovieNumber(start)));
        parts.add(HistoryVocabulary.encodeValueToken("MOVIE_LOOP", loopToken));
        if (wsStart != null || wsEnd != null) {
            parts.add(HistoryVocabulary.encodeValueToken(
                    "MOVIE_WORK_SPACE", formatNullableMovieNumber(wsStart), formatNullableMovieNumber(wsEnd)));
        }
        return HistoryVocabulary.encodeValueToken("SUMMARY_LIST", parts);
    }

    private static String formatNullableMovieNumber(final Object raw) {
        if (raw instanceof Integer i) {
            return Integer.toString(i);
        }
        if (raw instanceof Long l) {
            return Long.toString(l);
        }
        if (raw instanceof Number n) {
            final double d = n.doubleValue();
            if (Double.isFinite(d)) {
                return Double.toString(d);
            }
        }
        return HistoryVocabulary.encodeValueToken("UNKNOWN");
    }

    private static String formatTextureUvData(final HistoryDecoderCallSites handles, final Object uv) {
        if (uv == null) {
            return "";
        }
        return HistoryVocabulary.encodeValueToken(
                "SUMMARY_LIST",
                List.of(
                        HistoryVocabulary.encodeValueToken(
                                "TEXTURE_UV_RANGE",
                                formatFloatObj(handles.invoke(TEX_UV_IN_START, uv)),
                                formatFloatObj(handles.invoke(TEX_UV_REPEAT_START, uv)),
                                formatFloatObj(handles.invoke(TEX_UV_REPEAT_END, uv)),
                                formatFloatObj(handles.invoke(TEX_UV_OUT_END, uv))),
                        HistoryVocabulary.encodeValueToken(
                                "TEXTURE_UV_PROFILE",
                                formatFloatObj(handles.invoke(TEX_UV_UP, uv)),
                                formatFloatObj(handles.invoke(TEX_UV_UP_INTER, uv)),
                                formatFloatObj(handles.invoke(TEX_UV_CENTER, uv)),
                                formatFloatObj(handles.invoke(TEX_UV_DOWN_INTER, uv)),
                                formatFloatObj(handles.invoke(TEX_UV_DOWN, uv)))));
    }

    private static String formatFixWidthData(final HistoryDecoderCallSites handles, final Object fw) {
        if (fw == null) {
            return "";
        }
        return HistoryVocabulary.encodeValueToken(
                "FIX_WIDTH_RANGE",
                formatFloatObj(handles.invoke(FIX_WIDTH_UP, fw)),
                formatFloatObj(handles.invoke(FIX_WIDTH_DOWN, fw)));
    }

    private static String formatSpriteData(final HistoryDecoderCallSites handles, final Object sprite) {
        if (sprite == null) {
            return "";
        }
        final String density = formatFloatObj(handles.invoke(SPRITE_DENSITY, sprite));
        final String mag = formatFloatObj(handles.invoke(SPRITE_MAG, sprite));
        final String atlasSize = formatIntArraySummary(handles.invoke(SPRITE_ATLAS_SIZE, sprite));
        final String atlasUv = formatFloatArraySummary(handles.invoke(SPRITE_ATLAS_UV, sprite));
        final List<String> parts = new ArrayList<>(4);
        parts.add(HistoryVocabulary.encodeValueToken("SPRITE_DENSITY", density));
        parts.add(HistoryVocabulary.encodeValueToken("SPRITE_MAGNIFICATION", mag));
        if (!atlasSize.isEmpty()) {
            parts.add(HistoryVocabulary.encodeValueToken("SPRITE_ATLAS_SIZE", atlasSize));
        }
        if (!atlasUv.isEmpty()) {
            parts.add(HistoryVocabulary.encodeValueToken("SPRITE_ATLAS_UV", atlasUv));
        }
        return encodeSummaryParts(parts);
    }

    private static String formatFormEditEffect(final HistoryDecoderCallSites handles, final Object effect) {
        if (effect == null) {
            return "";
        }
        if (handles.formEditApply == null) {
            throw HistoryDecoderCallSites.missing(FORM_EDIT_APPLY);
        }
        if (handles.formEditLocal == null) {
            throw HistoryDecoderCallSites.missing(FORM_EDIT_LOCAL);
        }
        if (handles.formEditFlatten == null) {
            throw HistoryDecoderCallSites.missing(FORM_EDIT_FLATTEN);
        }
        final Object applyRaw = handles.formEditApply.invoke(effect);
        final Object localRaw = handles.formEditLocal.invoke(effect);
        final Object flattenRaw = handles.formEditFlatten.invoke(effect);
        if (!(applyRaw instanceof Boolean apply)
                || !(localRaw instanceof Boolean local)
                || !(flattenRaw instanceof Boolean flatten)) {
            return "";
        }
        return HistoryVocabulary.encodeValueToken(
                "FORM_EDIT_EFFECT_SUMMARY",
                HistoryVocabulary.encodeBoolean(apply),
                HistoryVocabulary.encodeBoolean(local),
                HistoryVocabulary.encodeBoolean(flatten));
    }

    private static String formatTextureInput(final HistoryDecoderCallSites handles, final Object texInput) {
        if (texInput == null) {
            return "";
        }
        final Object stateRaw = handles.invoke(TEX_INPUT_STATE, texInput);
        final Object colorRaw = handles.invoke(TEX_INPUT_COLOR_COMP, texInput);
        final Object inputsRaw = handles.invoke(TEX_INPUT_INPUTS, texInput);
        final String state =
                HistoryEnumValueEncoder.encodeOrUnknown(HistoryEnumValueEncoder.Domain.TEXTURE_STATE, stateRaw);
        final String color =
                HistoryEnumValueEncoder.encodeOrUnknown(HistoryEnumValueEncoder.Domain.COLOR_COMPOSITION, colorRaw);
        final int count = inputsRaw instanceof Collection<?> c ? c.size() : 0;
        return HistoryVocabulary.encodeValueToken("TEXTURE_INPUT_SUMMARY", state, color, Integer.toString(count));
    }

    private static String encodeSummaryParts(final List<String> parts) {
        if (parts.isEmpty()) {
            return "";
        }
        return parts.size() == 1 ? parts.get(0) : HistoryVocabulary.encodeValueToken("SUMMARY_LIST", parts);
    }

    private static HistoryEnumValueEncoder.Domain enumDomainForProperty(final String property) {
        return switch (property) {
            case "colorComposition" -> HistoryEnumValueEncoder.Domain.COLOR_COMPOSITION;
            case "alphaComposition" -> HistoryEnumValueEncoder.Domain.ALPHA_COMPOSITION;
            case "lineAlgorithm" -> HistoryEnumValueEncoder.Domain.LINE_ALGORITHM;
            case "lineAlignment" -> HistoryEnumValueEncoder.Domain.LINE_ALIGNMENT;
            case "drawingCurveType" -> HistoryEnumValueEncoder.Domain.DRAWING_CURVE_TYPE;
            case "defaultParameterCurveType", "defaultPartCurveType" -> HistoryEnumValueEncoder.Domain.CURVE_TYPE;
            case "targetVersion" -> HistoryEnumValueEncoder.Domain.ANIM_TARGET_VERSION;
            default -> null;
        };
    }

    private static String formatFloatObj(final Object raw) {
        if (!(raw instanceof Number num)) {
            return "";
        }
        final float f = normalizeZero(num.floatValue());
        return Float.isFinite(f) ? Float.toString(f) : "";
    }

    private static float normalizeZero(final float value) {
        return value == 0.0f ? 0.0f : value;
    }

    private static Object readPost(
            final VerifiedMemberResolver resolver,
            final HistoryDecoderCallSites handles,
            final boolean useLivePost,
            final String liveMethodAlias,
            final String payloadFieldAlias,
            final Object postHolder) {
        return useLivePost
                ? handles.invoke(liveMethodAlias, postHolder)
                : readMember(resolver, handles, payloadFieldAlias, postHolder);
    }

    private static Object readMember(
            final VerifiedMemberResolver resolver,
            final HistoryDecoderCallSites handles,
            final String alias,
            final Object instance) {
        return resolver.verifiedSelector(alias).kind() == StaticSelector.Kind.FIELD
                ? handles.readField(alias, instance)
                : handles.invoke(alias, instance);
    }

    private static Map<String, PayloadFieldCoverage> buildFieldCoverageManifest() {
        final Map<String, PayloadFieldCoverage> manifest = new LinkedHashMap<>();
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
                new PayloadFieldCoverage(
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
                new PayloadFieldCoverage(
                        Set.of("formAnimationSet", "formEditEffect"),
                        Map.of("originalData", "Target reference to live track source")));
        return Collections.unmodifiableMap(manifest);
    }

    private static PayloadFieldCoverage coverageOf(
            final List<BasicDataFieldDescriptor> descriptors, final Map<String, String> ignoredFields) {
        final Set<String> bound = new LinkedHashSet<>();
        for (final BasicDataFieldDescriptor d : descriptors) {
            bound.add(d.hostFieldName());
        }
        return new PayloadFieldCoverage(Set.copyOf(bound), Map.copyOf(ignoredFields));
    }

    /** Declarative descriptor binding one host undo field + live getter to a semantic property and codec. */
    record BasicDataFieldDescriptor(
            String property,
            String hostFieldName,
            String undoAlias,
            String liveAlias,
            BasicDataValueCodec codec,
            Set<String> extraAliases,
            String liveInstanceGuardAlias) {}

    /** Package-private coverage metadata for one {@code *_forUndo} / {@code *_forundo} payload class. */
    record PayloadFieldCoverage(Set<String> boundHostFields, Map<String, String> ignoredHostFields) {}

    /** Value codecs that compare and format bounded semantic values without invoking host {@code toString()}. */
    enum BasicDataValueCodec {
        STRING {
            @Override
            void compare(
                    final HistoryDecoderCallSites handles,
                    final List<HistoryChange> changes,
                    final String property,
                    final Object beforeRaw,
                    final Object afterRaw) {
                compareString(changes, property, beforeRaw, afterRaw);
            }
        },
        NULLABLE_STRING {
            @Override
            void compare(
                    final HistoryDecoderCallSites handles,
                    final List<HistoryChange> changes,
                    final String property,
                    final Object beforeRaw,
                    final Object afterRaw) {
                addChangeIfDifferent(
                        changes,
                        property,
                        ModelTargetProjection.semanticString(beforeRaw),
                        ModelTargetProjection.semanticString(afterRaw));
            }
        },
        BOOLEAN {
            @Override
            void compare(
                    final HistoryDecoderCallSites handles,
                    final List<HistoryChange> changes,
                    final String property,
                    final Object beforeRaw,
                    final Object afterRaw) {
                compareBoolean(changes, property, beforeRaw, afterRaw);
            }
        },
        INTEGER {
            @Override
            void compare(
                    final HistoryDecoderCallSites handles,
                    final List<HistoryChange> changes,
                    final String property,
                    final Object beforeRaw,
                    final Object afterRaw) {
                if (!(beforeRaw instanceof Integer left) || !(afterRaw instanceof Integer right)) {
                    return;
                }
                if (Objects.equals(left, right)) {
                    return;
                }
                changes.add(new HistoryChange(
                        HistoryChange.Operation.SET,
                        Optional.of(0),
                        Optional.of(property),
                        Optional.of(Integer.toString(left)),
                        Optional.of(Integer.toString(right)),
                        OBJECT_CONTEXT));
            }
        },
        NULLABLE_INTEGER {
            @Override
            void compare(
                    final HistoryDecoderCallSites handles,
                    final List<HistoryChange> changes,
                    final String property,
                    final Object beforeRaw,
                    final Object afterRaw) {
                final Integer left = beforeRaw instanceof Integer value ? value : null;
                final Integer right = afterRaw instanceof Integer value ? value : null;
                if (Objects.equals(left, right)) {
                    return;
                }
                addChangeIfDifferent(
                        changes,
                        property,
                        left == null ? "" : Integer.toString(left),
                        right == null ? "" : Integer.toString(right));
            }
        },
        FLOAT {
            @Override
            void compare(
                    final HistoryDecoderCallSites handles,
                    final List<HistoryChange> changes,
                    final String property,
                    final Object beforeRaw,
                    final Object afterRaw) {
                if (!(beforeRaw instanceof Number leftNum) || !(afterRaw instanceof Number rightNum)) {
                    return;
                }
                final float left = leftNum.floatValue();
                final float right = rightNum.floatValue();
                if (!Float.isFinite(left) || !Float.isFinite(right) || Float.compare(left, right) == 0) {
                    return;
                }
                changes.add(new HistoryChange(
                        HistoryChange.Operation.SET,
                        Optional.of(0),
                        Optional.of(property),
                        Optional.of(Float.toString(left)),
                        Optional.of(Float.toString(right)),
                        OBJECT_CONTEXT));
            }
        },
        ENUM {
            @Override
            void compare(
                    final HistoryDecoderCallSites handles,
                    final List<HistoryChange> changes,
                    final String property,
                    final Object beforeRaw,
                    final Object afterRaw) {
                final HistoryEnumValueEncoder.Domain domain = enumDomainForProperty(property);
                final String before = beforeRaw instanceof Enum<?> value
                        ? (domain != null
                                ? HistoryEnumValueEncoder.encode(domain, value)
                                : HistoryEnumValueEncoder.encodeByHostClassOrUnknown(value))
                        : "";
                final String after = afterRaw instanceof Enum<?> value
                        ? (domain != null
                                ? HistoryEnumValueEncoder.encode(domain, value)
                                : HistoryEnumValueEncoder.encodeByHostClassOrUnknown(value))
                        : "";
                addChangeIfDifferent(changes, property, before, after);
            }
        },
        GUID {
            @Override
            void compare(
                    final HistoryDecoderCallSites handles,
                    final List<HistoryChange> changes,
                    final String property,
                    final Object beforeRaw,
                    final Object afterRaw) {
                addChangeIfDifferent(changes, property, guidValue(handles, beforeRaw), guidValue(handles, afterRaw));
            }
        },
        ID {
            @Override
            void compare(
                    final HistoryDecoderCallSites handles,
                    final List<HistoryChange> changes,
                    final String property,
                    final Object beforeRaw,
                    final Object afterRaw) {
                final String before = idValue(handles, ID_VALUE, beforeRaw);
                final String after = idValue(handles, ID_VALUE, afterRaw);
                if (before.isEmpty() || after.isEmpty() || before.equals(after)) {
                    return;
                }
                addChangeIfDifferent(changes, property, before, after);
            }
        },
        PART_ID {
            @Override
            void compare(
                    final HistoryDecoderCallSites handles,
                    final List<HistoryChange> changes,
                    final String property,
                    final Object beforeRaw,
                    final Object afterRaw) {
                final String before = idValue(handles, PART_ID_VALUE, beforeRaw);
                final String after = idValue(handles, PART_ID_VALUE, afterRaw);
                if (before.isEmpty() || after.isEmpty() || before.equals(after)) {
                    return;
                }
                addChangeIfDifferent(changes, property, before, after);
            }
        },
        TRACK_REF {
            @Override
            void compare(
                    final HistoryDecoderCallSites handles,
                    final List<HistoryChange> changes,
                    final String property,
                    final Object beforeRaw,
                    final Object afterRaw) {
                final Object beforeGuid = beforeRaw == null ? null : handles.invoke(LIVE_TRACK_GUID, beforeRaw);
                final Object afterGuid = afterRaw == null ? null : handles.invoke(LIVE_TRACK_GUID, afterRaw);
                addChangeIfDifferent(changes, property, guidValue(handles, beforeGuid), guidValue(handles, afterGuid));
            }
        },
        TARGET_OBJECT_ID {
            @Override
            void compare(
                    final HistoryDecoderCallSites handles,
                    final List<HistoryChange> changes,
                    final String property,
                    final Object beforeRaw,
                    final Object afterRaw) {
                final Object beforeId = beforeRaw == null ? null : handles.invoke(LIVE_CONTROLLABLE_ID, beforeRaw);
                final Object afterId = afterRaw == null ? null : handles.invoke(LIVE_CONTROLLABLE_ID, afterRaw);
                addChangeIfDifferent(
                        changes, property, idValue(handles, ID_VALUE, beforeId), idValue(handles, ID_VALUE, afterId));
            }
        },
        CLIP_GUID_LIST {
            @Override
            void compare(
                    final HistoryDecoderCallSites handles,
                    final List<HistoryChange> changes,
                    final String property,
                    final Object beforeRaw,
                    final Object afterRaw) {
                addChangeIfDifferent(
                        changes,
                        property,
                        formatClipGuidList(handles, beforeRaw),
                        formatClipGuidList(handles, afterRaw));
            }
        },
        COLOR {
            @Override
            void compare(
                    final HistoryDecoderCallSites handles,
                    final List<HistoryChange> changes,
                    final String property,
                    final Object beforeRaw,
                    final Object afterRaw) {
                addChangeIfDifferent(
                        changes, property, formatColor(handles, beforeRaw), formatColor(handles, afterRaw));
            }
        },
        LABEL_COLOR {
            @Override
            void compare(
                    final HistoryDecoderCallSites handles,
                    final List<HistoryChange> changes,
                    final String property,
                    final Object beforeRaw,
                    final Object afterRaw) {
                addChangeIfDifferent(
                        changes, property, formatLabelColor(handles, beforeRaw), formatLabelColor(handles, afterRaw));
            }
        },
        VECTOR2 {
            @Override
            void compare(
                    final HistoryDecoderCallSites handles,
                    final List<HistoryChange> changes,
                    final String property,
                    final Object beforeRaw,
                    final Object afterRaw) {
                addChangeIfDifferent(
                        changes, property, formatVector2(handles, beforeRaw), formatVector2(handles, afterRaw));
            }
        },
        LONG_ARRAY_SUMMARY {
            @Override
            void compare(
                    final HistoryDecoderCallSites handles,
                    final List<HistoryChange> changes,
                    final String property,
                    final Object beforeRaw,
                    final Object afterRaw) {
                addChangeIfDifferent(
                        changes, property, formatLongArraySummary(beforeRaw), formatLongArraySummary(afterRaw));
            }
        },
        FLOAT_ARRAY_SUMMARY {
            @Override
            void compare(
                    final HistoryDecoderCallSites handles,
                    final List<HistoryChange> changes,
                    final String property,
                    final Object beforeRaw,
                    final Object afterRaw) {
                addChangeIfDifferent(
                        changes, property, formatFloatArraySummary(beforeRaw), formatFloatArraySummary(afterRaw));
            }
        },
        INT_STRING_MAP_SUMMARY {
            @Override
            void compare(
                    final HistoryDecoderCallSites handles,
                    final List<HistoryChange> changes,
                    final String property,
                    final Object beforeRaw,
                    final Object afterRaw) {
                addChangeIfDifferent(
                        changes, property, formatIntStringMapSummary(beforeRaw), formatIntStringMapSummary(afterRaw));
            }
        },
        INT_LIST_SUMMARY {
            @Override
            void compare(
                    final HistoryDecoderCallSites handles,
                    final List<HistoryChange> changes,
                    final String property,
                    final Object beforeRaw,
                    final Object afterRaw) {
                addChangeIfDifferent(
                        changes, property, formatIntListSummary(beforeRaw), formatIntListSummary(afterRaw));
            }
        },
        IMAGE_CANVAS {
            @Override
            void compare(
                    final HistoryDecoderCallSites handles,
                    final List<HistoryChange> changes,
                    final String property,
                    final Object beforeRaw,
                    final Object afterRaw) {
                addChangeIfDifferent(
                        changes, property, formatImageCanvas(handles, beforeRaw), formatImageCanvas(handles, afterRaw));
            }
        },
        MOVIE_INFO {
            @Override
            void compare(
                    final HistoryDecoderCallSites handles,
                    final List<HistoryChange> changes,
                    final String property,
                    final Object beforeRaw,
                    final Object afterRaw) {
                addChangeIfDifferent(
                        changes, property, formatMovieInfo(handles, beforeRaw), formatMovieInfo(handles, afterRaw));
            }
        },
        TEXTURE_UV_DATA {
            @Override
            void compare(
                    final HistoryDecoderCallSites handles,
                    final List<HistoryChange> changes,
                    final String property,
                    final Object beforeRaw,
                    final Object afterRaw) {
                addChangeIfDifferent(
                        changes,
                        property,
                        formatTextureUvData(handles, beforeRaw),
                        formatTextureUvData(handles, afterRaw));
            }
        },
        FIX_WIDTH_DATA {
            @Override
            void compare(
                    final HistoryDecoderCallSites handles,
                    final List<HistoryChange> changes,
                    final String property,
                    final Object beforeRaw,
                    final Object afterRaw) {
                addChangeIfDifferent(
                        changes,
                        property,
                        formatFixWidthData(handles, beforeRaw),
                        formatFixWidthData(handles, afterRaw));
            }
        },
        SPRITE_DATA {
            @Override
            void compare(
                    final HistoryDecoderCallSites handles,
                    final List<HistoryChange> changes,
                    final String property,
                    final Object beforeRaw,
                    final Object afterRaw) {
                addChangeIfDifferent(
                        changes, property, formatSpriteData(handles, beforeRaw), formatSpriteData(handles, afterRaw));
            }
        },
        TEXTURE_INPUT {
            @Override
            void compare(
                    final HistoryDecoderCallSites handles,
                    final List<HistoryChange> changes,
                    final String property,
                    final Object beforeRaw,
                    final Object afterRaw) {
                addChangeIfDifferent(
                        changes,
                        property,
                        formatTextureInput(handles, beforeRaw),
                        formatTextureInput(handles, afterRaw));
            }
        };

        void compare(
                final VerifiedMemberResolver resolver,
                final List<HistoryChange> changes,
                final String property,
                final Object beforeRaw,
                final Object afterRaw) {
            HistoryDecoderCallSites.withHandles(resolver, handles -> {
                compare(handles, changes, property, beforeRaw, afterRaw);
                return null;
            });
        }

        abstract void compare(
                HistoryDecoderCallSites handles,
                List<HistoryChange> changes,
                String property,
                Object beforeRaw,
                Object afterRaw);
    }

    private record FormScopeSummary(int targets, int keyframes, boolean truncated) {}

    private enum PostStateKind {
        REDO,
        LIVE,
        UNAVAILABLE,
        UNSUPPORTED_VALUE
    }

    private record PostState(PostStateKind kind, Object holder) {
        static PostState fromRedo(final Object redo) {
            return new PostState(PostStateKind.REDO, redo);
        }

        static PostState fromLive(final Object live) {
            return new PostState(PostStateKind.LIVE, live);
        }

        static PostState unavailable() {
            return new PostState(PostStateKind.UNAVAILABLE, null);
        }

        static PostState unsupportedValue() {
            return new PostState(PostStateKind.UNSUPPORTED_VALUE, null);
        }

        boolean useLivePost() {
            return kind == PostStateKind.LIVE;
        }
    }

    @FunctionalInterface
    private interface PayloadDecoder {
        NativeHistoryDecodeResult decode(
                Object entry,
                String label,
                Object target,
                Object undo,
                Object redo,
                NativeHistoryDecodeContext context);
    }

    private record PayloadHandler(String classAlias, Set<String> requiredAliases, PayloadDecoder decoder) {}
}
