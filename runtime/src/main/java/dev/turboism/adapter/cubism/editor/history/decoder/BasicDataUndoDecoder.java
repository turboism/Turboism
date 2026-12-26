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
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;

/**
 * Decodes {@code SimpleUndo} entries backed by any of the 17 concrete Cubism {@code *_forUndo}
 * and {@code *_forundo} payload classes through a modular, independently authorized handler
 * registry.
 */
final class BasicDataUndoDecoder {

    private static final String BASIC_CLASS = "cubism.editor-history.semantic.basic-data.class";
    private static final String BASIC_ORIGINAL = "cubism.editor-history.semantic.basic-data.original";
    private static final String BASIC_LOCAL_NAME = "cubism.editor-history.semantic.basic-data.local-name";
    private static final String BASIC_VISIBLE = "cubism.editor-history.semantic.basic-data.visible";
    private static final String BASIC_LOCKED = "cubism.editor-history.semantic.basic-data.locked";
    private static final String BASIC_AFFECTER_CLASS = "cubism.editor-history.semantic.basic-data.affecter.class";
    private static final String BASIC_DEFORMER_CLASS = "cubism.editor-history.semantic.basic-data.deformer.class";
    private static final String BASIC_DRAWABLE_CLASS = "cubism.editor-history.semantic.basic-data.drawable.class";
    private static final String BASIC_DRAWABLE_INVERT_CLIP =
            "cubism.editor-history.semantic.basic-data.drawable.invert-clipping-mask";
    private static final String BASIC_ART_MESH_CLASS = "cubism.editor-history.semantic.basic-data.art-mesh.class";
    private static final String BASIC_ART_MESH_CULLING = "cubism.editor-history.semantic.basic-data.art-mesh.culling";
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
    private static final String BASIC_ROTATION_CLASS = "cubism.editor-history.semantic.basic-data.rotation.class";
    private static final String BASIC_PART_CLASS = "cubism.editor-history.semantic.basic-data.part.class";
    private static final String BASIC_GLUE_CLASS = "cubism.editor-history.semantic.basic-data.glue.class";
    private static final String BASIC_ALIAS_CLASS = "cubism.editor-history.semantic.basic-data.alias.class";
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

    private static final String LIVE_LOCAL_NAME = "cubism.editor-model.parameter-controllable-source.local-name";
    private static final String LIVE_VISIBLE = "cubism.editor-model.parameter-controllable-source.visible";
    private static final String LIVE_LOCKED = "cubism.editor-model.parameter-controllable-source.locked";
    private static final String LIVE_DRAWABLE_INVERT_CLIP = "cubism.editor-model.drawable-source.invert-clipping-mask";
    private static final String LIVE_CULLING = "cubism.editor-model.art-mesh-source.culling";
    private static final String LIVE_ART_PATH_DIV_NUM = "cubism.editor-model.art-path-source.div-num";
    private static final String LIVE_ART_PATH_LINE_ALGO = "cubism.editor-model.art-path-source.line-algorithm";
    private static final String LIVE_ART_PATH_LINE_ALIGN = "cubism.editor-model.art-path-source.line-alignment";
    private static final String LIVE_ART_PATH_BRUSH_GUID = "cubism.editor-model.art-path-source.brush-guid";
    private static final String LIVE_ART_PATH_CLOSED = "cubism.editor-model.art-path-source.closed";
    private static final String LIVE_WARP_COL = "cubism.editor-model.warp-source.col";
    private static final String LIVE_WARP_ROW = "cubism.editor-model.warp-source.row";
    private static final String LIVE_ALIAS_REF_GUID = "cubism.editor-model.alias-source.reference-object-guid";
    private static final String LIVE_ALIAS_USE_OFFSCREEN = "cubism.editor-model.alias-source.use-offscreen";
    private static final String LIVE_ALIAS_INVERT_CLIP = "cubism.editor-model.alias-source.invert-clipping-mask";
    private static final String LIVE_ALIAS_COLOR_COMP = "cubism.editor-model.alias-source.color-composition";
    private static final String LIVE_ALIAS_ALPHA_COMP = "cubism.editor-model.alias-source.alpha-composition";

    private static final String TOPOLOGY_CLASS = "cubism.editor-history.semantic.art-mesh-topology.class";
    private static final String TOPOLOGY_ORIGINAL = "cubism.editor-history.semantic.art-mesh-topology.original";
    private static final String TOPOLOGY_POSITIONS = "cubism.editor-history.semantic.art-mesh-topology.positions";
    private static final String TOPOLOGY_INDICES = "cubism.editor-history.semantic.art-mesh-topology.indices";
    private static final String LIVE_MESH_POSITIONS = "cubism.editor-model.art-mesh-source.positions";
    private static final String LIVE_MESH_INDICES = "cubism.editor-model.art-mesh-source.indices";

    private static final String BRUSH_UNDO_CLASS = "cubism.editor-history.semantic.art-path-brush-undo.class";
    private static final String BRUSH_UNDO_ORIGINAL = "cubism.editor-history.semantic.art-path-brush-undo.original";
    private static final String BRUSH_UNDO_NAME = "cubism.editor-history.semantic.art-path-brush-undo.name";
    private static final String BRUSH_UNDO_CURVE_TYPE =
            "cubism.editor-history.semantic.art-path-brush-undo.drawing-curve-type";
    private static final String BRUSH_UNDO_WIDTH_COEFF =
            "cubism.editor-history.semantic.art-path-brush-undo.width-coefficient";
    private static final String LIVE_BRUSH_NAME = "cubism.editor-model.art-path-brush.name";
    private static final String LIVE_BRUSH_CURVE_TYPE = "cubism.editor-model.art-path-brush.drawing-curve-type";
    private static final String LIVE_BRUSH_WIDTH_COEFF = "cubism.editor-model.art-path-brush.width-coefficient";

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
    private static final String LIVE_SCENE_NAME = "cubism.editor-model.scene-source.scene-name";
    private static final String LIVE_SCENE_TAG = "cubism.editor-model.scene-source.tag";
    private static final String LIVE_SCENE_LOCK_MARKER = "cubism.editor-model.scene-source.lock-marker";
    private static final String LIVE_SCENE_LOCK_ONION = "cubism.editor-model.scene-source.lock-onion-skin-marker";
    private static final String LIVE_SCENE_PARAM_CURVE = "cubism.editor-model.scene-source.default-curve-type";
    private static final String LIVE_SCENE_PART_CURVE = "cubism.editor-model.scene-source.default-part-curve-type";
    private static final String LIVE_SCENE_FIX_ASPECT = "cubism.editor-model.scene-source.fix-aspect";
    private static final String LIVE_SCENE_TARGET_VER = "cubism.editor-model.scene-source.target-version";
    private static final String LIVE_SCENE_EXPORT_MOTION = "cubism.editor-model.scene-source.export-motion-file";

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
    private static final String LIVE_TRACK_NAME = "cubism.editor-model.track-source.name";
    private static final String LIVE_TRACK_START = "cubism.editor-model.track-source.start";
    private static final String LIVE_TRACK_OFFSET = "cubism.editor-model.track-source.internal-offset";
    private static final String LIVE_TRACK_DURATION = "cubism.editor-model.track-source.duration";
    private static final String LIVE_TRACK_EDITABLE = "cubism.editor-model.track-source.editable";
    private static final String LIVE_TRACK_VISIBLE = "cubism.editor-model.track-source.visible";
    private static final String LIVE_TRACK_MUTE = "cubism.editor-model.track-source.mute";
    private static final String LIVE_TRACK_GUIDE = "cubism.editor-model.track-source.guide";
    private static final String LIVE_TRACK_GUID = "cubism.editor-model.track-source.guid";

    private static final String TRACK_FORM_ANIM_CLASS = "cubism.editor-history.semantic.track-form-animation.class";
    private static final String TRACK_FORM_ANIM_ORIGINAL =
            "cubism.editor-history.semantic.track-form-animation.original";
    private static final String TRACK_FORM_ANIM_SET =
            "cubism.editor-history.semantic.track-form-animation.form-animation-set";
    private static final String LIVE_TRACK_MODEL_CLASS = "cubism.editor-model.track-model.class";
    private static final String LIVE_TRACK_FORM_ANIM_SET = "cubism.editor-model.track-model.form-animation-set";
    private static final String FORM_ANIM_SET_MAP = "cubism.editor-model.form-animation-set.form-map";
    private static final String FORM_KEY_FORMS_KEYFRAMES = "cubism.editor-model.form-key-forms.keyframes";
    private static final String GUID_VALUE = "cubism.editor-model.guid.value";

    private static final String DIAGNOSTIC_UNCHANGED = "history.detail.unchanged-basic-data";
    static final String DIAGNOSTIC_POST_UNAVAILABLE = "history.detail.post-state-unavailable";
    private static final String DIAGNOSTIC_TARGET_UNRESOLVED = "history.target-unresolved";
    private static final String DIAGNOSTIC_VALUE_UNSUPPORTED = "history.detail.value-unsupported";

    private static final int COORDINATES_PER_VERTEX = 2;
    private static final int INDICES_PER_TRIANGLE = 3;
    private static final HistoryEditContext OBJECT_CONTEXT =
            new HistoryEditContext(HistoryEditContext.Kind.OBJECT, Optional.empty(), List.of());

    private static final Set<String> CORE_BASIC_DATA_ALIASES = Set.of(
            BASIC_CLASS,
            BASIC_ORIGINAL,
            BASIC_LOCAL_NAME,
            BASIC_VISIBLE,
            BASIC_LOCKED,
            "cubism.editor-model.parameter-controllable-source.id",
            "cubism.editor-model.parameter-controllable-source.local-name",
            LIVE_VISIBLE,
            LIVE_LOCKED,
            "cubism.editor-model.id.value");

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
            Set.of(
                    BASIC_PART_CLASS,
                    "cubism.editor-model.part-source.class",
                    "cubism.editor-model.part-source.id",
                    "cubism.editor-model.part-id.value"));

    private static final Set<String> GLUE_BASIC_DATA_ALIASES =
            union(CORE_BASIC_DATA_ALIASES, Set.of(BASIC_GLUE_CLASS, "cubism.editor-model.glue-source.class"));

    private static final Set<String> DRAWABLE_BASIC_DATA_ALIASES = union(
            CORE_BASIC_DATA_ALIASES,
            Set.of(BASIC_DRAWABLE_CLASS, BASIC_DRAWABLE_INVERT_CLIP, LIVE_DRAWABLE_INVERT_CLIP));

    private static final Set<String> DEFORMER_BASIC_DATA_ALIASES =
            union(CORE_BASIC_DATA_ALIASES, Set.of(BASIC_DEFORMER_CLASS));

    private static final Set<String> AFFECTER_BASIC_DATA_ALIASES =
            union(CORE_BASIC_DATA_ALIASES, Set.of(BASIC_AFFECTER_CLASS));

    private static final List<PayloadHandler> HANDLERS = List.of(
            new PayloadHandler(
                    TOPOLOGY_CLASS,
                    EditorHistorySemanticSelectorContract.ART_MESH_TOPOLOGY_REQUIRED_ALIASES,
                    BasicDataUndoDecoder::decodeTopology),
            basicControllableHandler(
                    BASIC_ART_MESH_CLASS,
                    ModelTargetProjection.TYPE_ART_MESH,
                    ART_MESH_BASIC_DATA_ALIASES,
                    BasicDataUndoDecoder::diffArtMesh),
            basicControllableHandler(
                    BASIC_ART_PATH_CLASS,
                    ModelTargetProjection.TYPE_ART_PATH,
                    ART_PATH_BASIC_DATA_ALIASES,
                    BasicDataUndoDecoder::diffArtPath),
            basicControllableHandler(
                    BASIC_WARP_CLASS,
                    ModelTargetProjection.TYPE_WARP_DEFORMER,
                    WARP_BASIC_DATA_ALIASES,
                    BasicDataUndoDecoder::diffWarp),
            basicControllableHandler(
                    BASIC_ROTATION_CLASS,
                    ModelTargetProjection.TYPE_ROTATION_DEFORMER,
                    ROTATION_BASIC_DATA_ALIASES,
                    BasicDataUndoDecoder::diffNoExtra),
            basicControllableHandler(
                    BASIC_PART_CLASS,
                    ModelTargetProjection.TYPE_PART,
                    PART_BASIC_DATA_ALIASES,
                    BasicDataUndoDecoder::diffNoExtra),
            basicControllableHandler(
                    BASIC_GLUE_CLASS,
                    ModelTargetProjection.TYPE_GLUE,
                    GLUE_BASIC_DATA_ALIASES,
                    BasicDataUndoDecoder::diffNoExtra),
            basicControllableHandler(
                    BASIC_ALIAS_CLASS,
                    ModelTargetProjection.TYPE_ALIAS,
                    EditorHistorySemanticSelectorContract.ALIAS_BASIC_DATA_REQUIRED_ALIASES,
                    BasicDataUndoDecoder::diffAlias),
            basicControllableHandler(
                    BASIC_DRAWABLE_CLASS, null, DRAWABLE_BASIC_DATA_ALIASES, BasicDataUndoDecoder::diffDrawable),
            basicControllableHandler(
                    BASIC_DEFORMER_CLASS, null, DEFORMER_BASIC_DATA_ALIASES, BasicDataUndoDecoder::diffNoExtra),
            basicControllableHandler(
                    BASIC_AFFECTER_CLASS, null, AFFECTER_BASIC_DATA_ALIASES, BasicDataUndoDecoder::diffNoExtra),
            basicControllableHandler(BASIC_CLASS, null, CORE_BASIC_DATA_ALIASES, BasicDataUndoDecoder::diffNoExtra),
            new PayloadHandler(
                    BRUSH_UNDO_CLASS,
                    EditorHistorySemanticSelectorContract.ART_PATH_BRUSH_UNDO_REQUIRED_ALIASES,
                    BasicDataUndoDecoder::decodeArtPathBrush),
            new PayloadHandler(
                    SCENE_BASIC_CLASS,
                    EditorHistorySemanticSelectorContract.SCENE_BASIC_DATA_REQUIRED_ALIASES,
                    BasicDataUndoDecoder::decodeSceneBasicData),
            new PayloadHandler(
                    SCENE_SEL_CLASS,
                    EditorHistorySemanticSelectorContract.SCENE_SELECTION_INFO_REQUIRED_ALIASES,
                    BasicDataUndoDecoder::decodeSceneSelectionInfo),
            new PayloadHandler(
                    TRACK_BASIC_CLASS,
                    EditorHistorySemanticSelectorContract.TRACK_BASIC_DATA_REQUIRED_ALIASES,
                    BasicDataUndoDecoder::decodeTrackBasicData),
            new PayloadHandler(
                    TRACK_FORM_ANIM_CLASS,
                    EditorHistorySemanticSelectorContract.TRACK_FORM_ANIMATION_REQUIRED_ALIASES,
                    BasicDataUndoDecoder::decodeTrackFormAnimation));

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
        for (final PayloadHandler handler : HANDLERS) {
            if (NativeHistoryDecoderRegistry.authorized(resolver, handler.requiredAliases())
                    && resolver.isExactInstance(handler.classAlias(), undo)
                    && resolver.isExactInstance(handler.classAlias(), target)) {
                return Optional.of(handler.decoder().decode(entry, label, target, undo, redo, context));
            }
        }
        return Optional.empty();
    }

    private static PayloadHandler basicControllableHandler(
            final String classAlias,
            final String explicitTargetType,
            final Set<String> requiredAliases,
            final ExtraDiffer extraDiffer) {
        return new PayloadHandler(
                classAlias,
                requiredAliases,
                (entry, label, target, undo, redo, context) -> decodeControllableBasicData(
                        entry, label, target, undo, redo, classAlias, explicitTargetType, extraDiffer, context));
    }

    private static NativeHistoryDecodeResult decodeControllableBasicData(
            final Object entry,
            final String label,
            final Object target,
            final Object undo,
            final Object redo,
            final String classAlias,
            final String explicitTargetType,
            final ExtraDiffer extraDiffer,
            final NativeHistoryDecodeContext context) {
        final VerifiedMemberResolver resolver = context.resolver();
        final Object source = readMember(resolver, BASIC_ORIGINAL, target);
        if (source == null) {
            return NativeHistoryDecodeResult.unsupported(DIAGNOSTIC_TARGET_UNRESOLVED);
        }
        final Optional<HistoryTarget> resolvedTarget = explicitTargetType != null
                ? Optional.of(ModelTargetProjection.resolveTyped(resolver, source, explicitTargetType))
                : ModelTargetProjection.resolve(resolver, source);
        if (resolvedTarget.isEmpty()) {
            return NativeHistoryDecodeResult.unsupported(DIAGNOSTIC_TARGET_UNRESOLVED);
        }
        final HistoryTarget historyTarget = resolvedTarget.orElseThrow();
        final PostState postState = resolvePostState(resolver, entry, classAlias, redo, source, context);
        if (postState.kind() == PostStateKind.UNSUPPORTED_VALUE) {
            return NativeHistoryDecodeResult.unsupported(DIAGNOSTIC_VALUE_UNSUPPORTED);
        }
        if (postState.kind() == PostStateKind.UNAVAILABLE) {
            return targetOnlyResult(historyTarget, label, context);
        }
        final boolean useLivePost = postState.useLivePost();
        final Object postHolder = postState.holder();
        final List<HistoryChange> changes = new ArrayList<>();
        compareString(
                changes,
                "name",
                readMember(resolver, BASIC_LOCAL_NAME, undo),
                readPost(resolver, useLivePost, LIVE_LOCAL_NAME, BASIC_LOCAL_NAME, postHolder));
        compareBoolean(
                changes,
                "visible",
                readMember(resolver, BASIC_VISIBLE, undo),
                readPost(resolver, useLivePost, LIVE_VISIBLE, BASIC_VISIBLE, postHolder));
        compareBoolean(
                changes,
                "locked",
                readMember(resolver, BASIC_LOCKED, undo),
                readPost(resolver, useLivePost, LIVE_LOCKED, BASIC_LOCKED, postHolder));
        extraDiffer.diff(resolver, undo, postHolder, useLivePost, changes);
        return finalizeDetail(historyTarget, label, changes, context);
    }

    private static void diffNoExtra(
            final VerifiedMemberResolver resolver,
            final Object undo,
            final Object postHolder,
            final boolean useLivePost,
            final List<HistoryChange> changes) {}

    private static void diffDrawable(
            final VerifiedMemberResolver resolver,
            final Object undo,
            final Object postHolder,
            final boolean useLivePost,
            final List<HistoryChange> changes) {
        if (!hasPair(resolver, useLivePost, LIVE_DRAWABLE_INVERT_CLIP, BASIC_DRAWABLE_INVERT_CLIP)) {
            return;
        }
        compareBoolean(
                changes,
                "invertClippingMask",
                readMember(resolver, BASIC_DRAWABLE_INVERT_CLIP, undo),
                readPost(resolver, useLivePost, LIVE_DRAWABLE_INVERT_CLIP, BASIC_DRAWABLE_INVERT_CLIP, postHolder));
    }

    private static void diffArtMesh(
            final VerifiedMemberResolver resolver,
            final Object undo,
            final Object postHolder,
            final boolean useLivePost,
            final List<HistoryChange> changes) {
        diffDrawable(resolver, undo, postHolder, useLivePost, changes);
        compareBoolean(
                changes,
                "culling",
                readMember(resolver, BASIC_ART_MESH_CULLING, undo),
                readPost(resolver, useLivePost, LIVE_CULLING, BASIC_ART_MESH_CULLING, postHolder));
    }

    private static void diffArtPath(
            final VerifiedMemberResolver resolver,
            final Object undo,
            final Object postHolder,
            final boolean useLivePost,
            final List<HistoryChange> changes) {
        diffDrawable(resolver, undo, postHolder, useLivePost, changes);
        if (hasPair(resolver, useLivePost, LIVE_ART_PATH_DIV_NUM, BASIC_ART_PATH_DIV_NUM)) {
            compareInteger(
                    changes,
                    "divNum",
                    readMember(resolver, BASIC_ART_PATH_DIV_NUM, undo),
                    readPost(resolver, useLivePost, LIVE_ART_PATH_DIV_NUM, BASIC_ART_PATH_DIV_NUM, postHolder));
        }
        if (hasPair(resolver, useLivePost, LIVE_ART_PATH_LINE_ALGO, BASIC_ART_PATH_LINE_ALGO)) {
            compareEnum(
                    changes,
                    "lineAlgorithm",
                    readMember(resolver, BASIC_ART_PATH_LINE_ALGO, undo),
                    readPost(resolver, useLivePost, LIVE_ART_PATH_LINE_ALGO, BASIC_ART_PATH_LINE_ALGO, postHolder));
        }
        if (hasPair(resolver, useLivePost, LIVE_ART_PATH_LINE_ALIGN, BASIC_ART_PATH_LINE_ALIGN)) {
            compareEnum(
                    changes,
                    "lineAlignment",
                    readMember(resolver, BASIC_ART_PATH_LINE_ALIGN, undo),
                    readPost(resolver, useLivePost, LIVE_ART_PATH_LINE_ALIGN, BASIC_ART_PATH_LINE_ALIGN, postHolder));
        }
        if (hasPair(resolver, useLivePost, LIVE_ART_PATH_BRUSH_GUID, BASIC_ART_PATH_BRUSH_GUID)
                && resolver.hasAlias(GUID_VALUE)) {
            compareGuid(
                    resolver,
                    changes,
                    "brushGuid",
                    readMember(resolver, BASIC_ART_PATH_BRUSH_GUID, undo),
                    readPost(resolver, useLivePost, LIVE_ART_PATH_BRUSH_GUID, BASIC_ART_PATH_BRUSH_GUID, postHolder));
        }
        if (hasPair(resolver, useLivePost, LIVE_ART_PATH_CLOSED, BASIC_ART_PATH_CLOSED)) {
            compareBoolean(
                    changes,
                    "closed",
                    readMember(resolver, BASIC_ART_PATH_CLOSED, undo),
                    readPost(resolver, useLivePost, LIVE_ART_PATH_CLOSED, BASIC_ART_PATH_CLOSED, postHolder));
        }
    }

    private static boolean hasPair(
            final VerifiedMemberResolver resolver,
            final boolean useLivePost,
            final String liveAlias,
            final String undoAlias) {
        return resolver.hasAlias(undoAlias) && (!useLivePost || resolver.hasAlias(liveAlias));
    }

    private static Set<String> union(final Set<String> first, final Set<String> second) {
        final java.util.LinkedHashSet<String> combined = new java.util.LinkedHashSet<>(first);
        combined.addAll(second);
        return Set.copyOf(combined);
    }

    private static void diffWarp(
            final VerifiedMemberResolver resolver,
            final Object undo,
            final Object postHolder,
            final boolean useLivePost,
            final List<HistoryChange> changes) {
        compareInteger(
                changes,
                "col",
                readMember(resolver, BASIC_WARP_COL, undo),
                readPost(resolver, useLivePost, LIVE_WARP_COL, BASIC_WARP_COL, postHolder));
        compareInteger(
                changes,
                "row",
                readMember(resolver, BASIC_WARP_ROW, undo),
                readPost(resolver, useLivePost, LIVE_WARP_ROW, BASIC_WARP_ROW, postHolder));
    }

    private static void diffAlias(
            final VerifiedMemberResolver resolver,
            final Object undo,
            final Object postHolder,
            final boolean useLivePost,
            final List<HistoryChange> changes) {
        compareGuid(
                resolver,
                changes,
                "referenceObjectGuid",
                readMember(resolver, BASIC_ALIAS_REF_GUID, undo),
                readPost(resolver, useLivePost, LIVE_ALIAS_REF_GUID, BASIC_ALIAS_REF_GUID, postHolder));
        compareBoolean(
                changes,
                "useOffscreen",
                readMember(resolver, BASIC_ALIAS_USE_OFFSCREEN, undo),
                readPost(resolver, useLivePost, LIVE_ALIAS_USE_OFFSCREEN, BASIC_ALIAS_USE_OFFSCREEN, postHolder));
        compareBoolean(
                changes,
                "invertClippingMask",
                readMember(resolver, BASIC_ALIAS_INVERT_CLIP, undo),
                readPost(resolver, useLivePost, LIVE_ALIAS_INVERT_CLIP, BASIC_ALIAS_INVERT_CLIP, postHolder));
        compareEnum(
                changes,
                "colorComposition",
                readMember(resolver, BASIC_ALIAS_COLOR_COMP, undo),
                readPost(resolver, useLivePost, LIVE_ALIAS_COLOR_COMP, BASIC_ALIAS_COLOR_COMP, postHolder));
        compareEnum(
                changes,
                "alphaComposition",
                readMember(resolver, BASIC_ALIAS_ALPHA_COMP, undo),
                readPost(resolver, useLivePost, LIVE_ALIAS_ALPHA_COMP, BASIC_ALIAS_ALPHA_COMP, postHolder));
    }

    private static NativeHistoryDecodeResult decodeArtPathBrush(
            final Object entry,
            final String label,
            final Object target,
            final Object undo,
            final Object redo,
            final NativeHistoryDecodeContext context) {
        final VerifiedMemberResolver resolver = context.resolver();
        final Object source = readMember(resolver, BRUSH_UNDO_ORIGINAL, target);
        final Optional<HistoryTarget> resolvedTarget = ModelTargetProjection.resolveArtPathBrush(resolver, source);
        if (resolvedTarget.isEmpty()) {
            return NativeHistoryDecodeResult.unsupported(DIAGNOSTIC_TARGET_UNRESOLVED);
        }
        final HistoryTarget historyTarget = resolvedTarget.orElseThrow();
        final PostState postState = resolvePostState(resolver, entry, BRUSH_UNDO_CLASS, redo, source, context);
        if (postState.kind() == PostStateKind.UNSUPPORTED_VALUE) {
            return NativeHistoryDecodeResult.unsupported(DIAGNOSTIC_VALUE_UNSUPPORTED);
        }
        if (postState.kind() == PostStateKind.UNAVAILABLE) {
            return targetOnlyResult(historyTarget, label, context);
        }
        final boolean useLivePost = postState.useLivePost();
        final Object postHolder = postState.holder();
        final List<HistoryChange> changes = new ArrayList<>();
        compareString(
                changes,
                "name",
                readMember(resolver, BRUSH_UNDO_NAME, undo),
                readPost(resolver, useLivePost, LIVE_BRUSH_NAME, BRUSH_UNDO_NAME, postHolder));
        compareEnum(
                changes,
                "drawingCurveType",
                readMember(resolver, BRUSH_UNDO_CURVE_TYPE, undo),
                readPost(resolver, useLivePost, LIVE_BRUSH_CURVE_TYPE, BRUSH_UNDO_CURVE_TYPE, postHolder));
        compareFloat(
                changes,
                "widthCoefficient",
                readMember(resolver, BRUSH_UNDO_WIDTH_COEFF, undo),
                readPost(resolver, useLivePost, LIVE_BRUSH_WIDTH_COEFF, BRUSH_UNDO_WIDTH_COEFF, postHolder));
        return finalizeDetail(historyTarget, label, changes, context);
    }

    private static NativeHistoryDecodeResult decodeSceneBasicData(
            final Object entry,
            final String label,
            final Object target,
            final Object undo,
            final Object redo,
            final NativeHistoryDecodeContext context) {
        final VerifiedMemberResolver resolver = context.resolver();
        final Object source = readMember(resolver, SCENE_BASIC_ORIGINAL, target);
        final Optional<HistoryTarget> resolvedTarget = ModelTargetProjection.resolveScene(resolver, source);
        if (resolvedTarget.isEmpty()) {
            return NativeHistoryDecodeResult.unsupported(DIAGNOSTIC_TARGET_UNRESOLVED);
        }
        final HistoryTarget historyTarget = resolvedTarget.orElseThrow();
        final PostState postState = resolvePostState(resolver, entry, SCENE_BASIC_CLASS, redo, source, context);
        if (postState.kind() == PostStateKind.UNSUPPORTED_VALUE) {
            return NativeHistoryDecodeResult.unsupported(DIAGNOSTIC_VALUE_UNSUPPORTED);
        }
        if (postState.kind() == PostStateKind.UNAVAILABLE) {
            return targetOnlyResult(historyTarget, label, context);
        }
        final boolean useLivePost = postState.useLivePost();
        final Object postHolder = postState.holder();
        final List<HistoryChange> changes = new ArrayList<>();
        compareString(
                changes,
                "name",
                readMember(resolver, SCENE_BASIC_NAME, undo),
                readPost(resolver, useLivePost, LIVE_SCENE_NAME, SCENE_BASIC_NAME, postHolder));
        compareNullableString(
                changes,
                "tag",
                readMember(resolver, SCENE_BASIC_TAG, undo),
                readPost(resolver, useLivePost, LIVE_SCENE_TAG, SCENE_BASIC_TAG, postHolder));
        compareBoolean(
                changes,
                "lockMarker",
                readMember(resolver, SCENE_BASIC_LOCK_MARKER, undo),
                readPost(resolver, useLivePost, LIVE_SCENE_LOCK_MARKER, SCENE_BASIC_LOCK_MARKER, postHolder));
        compareBoolean(
                changes,
                "lockOnionSkinMarker",
                readMember(resolver, SCENE_BASIC_LOCK_ONION, undo),
                readPost(resolver, useLivePost, LIVE_SCENE_LOCK_ONION, SCENE_BASIC_LOCK_ONION, postHolder));
        compareEnum(
                changes,
                "defaultParameterCurveType",
                readMember(resolver, SCENE_BASIC_PARAM_CURVE, undo),
                readPost(resolver, useLivePost, LIVE_SCENE_PARAM_CURVE, SCENE_BASIC_PARAM_CURVE, postHolder));
        compareEnum(
                changes,
                "defaultPartCurveType",
                readMember(resolver, SCENE_BASIC_PART_CURVE, undo),
                readPost(resolver, useLivePost, LIVE_SCENE_PART_CURVE, SCENE_BASIC_PART_CURVE, postHolder));
        compareBoolean(
                changes,
                "fixAspect",
                readMember(resolver, SCENE_BASIC_FIX_ASPECT, undo),
                readPost(resolver, useLivePost, LIVE_SCENE_FIX_ASPECT, SCENE_BASIC_FIX_ASPECT, postHolder));
        compareEnum(
                changes,
                "targetVersion",
                readMember(resolver, SCENE_BASIC_TARGET_VER, undo),
                readPost(resolver, useLivePost, LIVE_SCENE_TARGET_VER, SCENE_BASIC_TARGET_VER, postHolder));
        compareBoolean(
                changes,
                "exportMotionFile",
                readMember(resolver, SCENE_BASIC_EXPORT_MOTION, undo),
                readPost(resolver, useLivePost, LIVE_SCENE_EXPORT_MOTION, SCENE_BASIC_EXPORT_MOTION, postHolder));
        return finalizeDetail(historyTarget, label, changes, context);
    }

    private static NativeHistoryDecodeResult decodeSceneSelectionInfo(
            final Object entry,
            final String label,
            final Object target,
            final Object undo,
            final Object redo,
            final NativeHistoryDecodeContext context) {
        final VerifiedMemberResolver resolver = context.resolver();
        final Object source = readMember(resolver, SCENE_SEL_ORIGINAL, target);
        final Optional<HistoryTarget> resolvedTarget = ModelTargetProjection.resolveScene(resolver, source);
        if (resolvedTarget.isEmpty()) {
            return NativeHistoryDecodeResult.unsupported(DIAGNOSTIC_TARGET_UNRESOLVED);
        }
        final HistoryTarget historyTarget = resolvedTarget.orElseThrow();
        final PostState postState = resolvePostState(resolver, entry, SCENE_SEL_CLASS, redo, source, context);
        if (postState.kind() == PostStateKind.UNSUPPORTED_VALUE) {
            return NativeHistoryDecodeResult.unsupported(DIAGNOSTIC_VALUE_UNSUPPORTED);
        }
        if (postState.kind() == PostStateKind.UNAVAILABLE) {
            return targetOnlyResult(historyTarget, label, context);
        }
        final boolean useLivePost = postState.useLivePost();
        final Object postHolder = useLivePost ? resolver.invoke(LIVE_SCENE_TIMELINE_INFO, source) : postState.holder();
        if (postHolder == null) {
            return targetOnlyResult(historyTarget, label, context);
        }
        final List<HistoryChange> changes = new ArrayList<>();
        compareNullableInteger(
                changes,
                "selectStartFrame",
                readMember(resolver, SCENE_SEL_START_FRAME, undo),
                readPost(resolver, useLivePost, LIVE_TL_START_FRAME, SCENE_SEL_START_FRAME, postHolder));
        compareNullableInteger(
                changes,
                "selectEndFrame",
                readMember(resolver, SCENE_SEL_END_FRAME, undo),
                readPost(resolver, useLivePost, LIVE_TL_END_FRAME, SCENE_SEL_END_FRAME, postHolder));
        compareNullableInteger(
                changes,
                "selectStartRow",
                readMember(resolver, SCENE_SEL_START_ROW, undo),
                readPost(resolver, useLivePost, LIVE_TL_START_ROW, SCENE_SEL_START_ROW, postHolder));
        compareNullableInteger(
                changes,
                "selectEndRow",
                readMember(resolver, SCENE_SEL_END_ROW, undo),
                readPost(resolver, useLivePost, LIVE_TL_END_ROW, SCENE_SEL_END_ROW, postHolder));
        compareNullableInteger(
                changes,
                "absoluteRangeStart",
                readMember(resolver, SCENE_SEL_ABS_START, undo),
                readPost(resolver, useLivePost, LIVE_TL_ABS_START, SCENE_SEL_ABS_START, postHolder));
        compareNullableInteger(
                changes,
                "absoluteRangeEnd",
                readMember(resolver, SCENE_SEL_ABS_END, undo),
                readPost(resolver, useLivePost, LIVE_TL_ABS_END, SCENE_SEL_ABS_END, postHolder));
        compareTrackRef(
                resolver,
                changes,
                "selectedTrack",
                readMember(resolver, SCENE_SEL_TRACK, undo),
                readPost(resolver, useLivePost, LIVE_TL_TRACK, SCENE_SEL_TRACK, postHolder));
        compareBoolean(
                changes,
                "dragOn",
                readMember(resolver, SCENE_SEL_DRAG_ON, undo),
                readPost(resolver, useLivePost, LIVE_TL_DRAG_ON, SCENE_SEL_DRAG_ON, postHolder));
        compareNullableInteger(
                changes,
                "currentFramePos",
                readMember(resolver, SCENE_SEL_CUR_FRAME, undo),
                readPost(resolver, useLivePost, LIVE_TL_CUR_FRAME, SCENE_SEL_CUR_FRAME, postHolder));
        compareNullableInteger(
                changes,
                "previousFramePos",
                readMember(resolver, SCENE_SEL_PREV_FRAME, undo),
                readPost(resolver, useLivePost, LIVE_TL_PREV_FRAME, SCENE_SEL_PREV_FRAME, postHolder));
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
        final Object source = readMember(resolver, TRACK_BASIC_ORIGINAL, target);
        final Optional<HistoryTarget> resolvedTarget = ModelTargetProjection.resolveTrack(resolver, source);
        if (resolvedTarget.isEmpty()) {
            return NativeHistoryDecodeResult.unsupported(DIAGNOSTIC_TARGET_UNRESOLVED);
        }
        final HistoryTarget historyTarget = resolvedTarget.orElseThrow();
        final PostState postState = resolvePostState(resolver, entry, TRACK_BASIC_CLASS, redo, source, context);
        if (postState.kind() == PostStateKind.UNSUPPORTED_VALUE) {
            return NativeHistoryDecodeResult.unsupported(DIAGNOSTIC_VALUE_UNSUPPORTED);
        }
        if (postState.kind() == PostStateKind.UNAVAILABLE) {
            return targetOnlyResult(historyTarget, label, context);
        }
        final boolean useLivePost = postState.useLivePost();
        final Object postHolder = postState.holder();
        final List<HistoryChange> changes = new ArrayList<>();
        compareString(
                changes,
                "name",
                readMember(resolver, TRACK_BASIC_NAME, undo),
                readPost(resolver, useLivePost, LIVE_TRACK_NAME, TRACK_BASIC_NAME, postHolder));
        compareInteger(
                changes,
                "start",
                readMember(resolver, TRACK_BASIC_START, undo),
                readPost(resolver, useLivePost, LIVE_TRACK_START, TRACK_BASIC_START, postHolder));
        compareInteger(
                changes,
                "internalOffset",
                readMember(resolver, TRACK_BASIC_OFFSET, undo),
                readPost(resolver, useLivePost, LIVE_TRACK_OFFSET, TRACK_BASIC_OFFSET, postHolder));
        compareInteger(
                changes,
                "duration",
                readMember(resolver, TRACK_BASIC_DURATION, undo),
                readPost(resolver, useLivePost, LIVE_TRACK_DURATION, TRACK_BASIC_DURATION, postHolder));
        compareBoolean(
                changes,
                "editable",
                readMember(resolver, TRACK_BASIC_EDITABLE, undo),
                readPost(resolver, useLivePost, LIVE_TRACK_EDITABLE, TRACK_BASIC_EDITABLE, postHolder));
        compareBoolean(
                changes,
                "visible",
                readMember(resolver, TRACK_BASIC_VISIBLE, undo),
                readPost(resolver, useLivePost, LIVE_TRACK_VISIBLE, TRACK_BASIC_VISIBLE, postHolder));
        compareBoolean(
                changes,
                "mute",
                readMember(resolver, TRACK_BASIC_MUTE, undo),
                readPost(resolver, useLivePost, LIVE_TRACK_MUTE, TRACK_BASIC_MUTE, postHolder));
        compareBoolean(
                changes,
                "guide",
                readMember(resolver, TRACK_BASIC_GUIDE, undo),
                readPost(resolver, useLivePost, LIVE_TRACK_GUIDE, TRACK_BASIC_GUIDE, postHolder));
        return finalizeDetail(historyTarget, label, changes, context);
    }

    private static NativeHistoryDecodeResult decodeTrackFormAnimation(
            final Object entry,
            final String label,
            final Object target,
            final Object undo,
            final Object redo,
            final NativeHistoryDecodeContext context) {
        final VerifiedMemberResolver resolver = context.resolver();
        final Object source = readMember(resolver, TRACK_FORM_ANIM_ORIGINAL, target);
        final Optional<HistoryTarget> resolvedTarget = ModelTargetProjection.resolveTrack(resolver, source);
        if (resolvedTarget.isEmpty()) {
            return NativeHistoryDecodeResult.unsupported(DIAGNOSTIC_TARGET_UNRESOLVED);
        }
        final HistoryTarget historyTarget = resolvedTarget.orElseThrow();
        final PostState postState = resolvePostState(resolver, entry, TRACK_FORM_ANIM_CLASS, redo, source, context);
        if (postState.kind() == PostStateKind.UNSUPPORTED_VALUE) {
            return NativeHistoryDecodeResult.unsupported(DIAGNOSTIC_VALUE_UNSUPPORTED);
        }
        if (postState.kind() == PostStateKind.UNAVAILABLE) {
            return targetOnlyResult(historyTarget, label, context);
        }
        final Object beforeSet = readMember(resolver, TRACK_FORM_ANIM_SET, undo);
        final Object afterSet;
        if (postState.useLivePost()) {
            afterSet = resolver.isInstance(LIVE_TRACK_MODEL_CLASS, source)
                    ? resolver.invoke(LIVE_TRACK_FORM_ANIM_SET, source)
                    : null;
        } else {
            afterSet = readMember(resolver, TRACK_FORM_ANIM_SET, postState.holder());
        }
        final String beforeSummary = formAnimationSummary(resolver, beforeSet);
        final String afterSummary = formAnimationSummary(resolver, afterSet);
        if (beforeSummary.equals(afterSummary)) {
            return NativeHistoryDecodeResult.noChange(DIAGNOSTIC_UNCHANGED);
        }
        final HistoryChange change = new HistoryChange(
                HistoryChange.Operation.SET,
                Optional.of(0),
                Optional.of("formAnimation"),
                Optional.of(beforeSummary),
                Optional.of(afterSummary),
                OBJECT_CONTEXT);
        return finalizeDetail(historyTarget, label, List.of(change), context);
    }

    private static NativeHistoryDecodeResult decodeTopology(
            final Object entry,
            final String label,
            final Object target,
            final Object undo,
            final Object redo,
            final NativeHistoryDecodeContext context) {
        final VerifiedMemberResolver resolver = context.resolver();
        final Object source = readMember(resolver, TOPOLOGY_ORIGINAL, target);
        if (source == null) {
            return NativeHistoryDecodeResult.unsupported(DIAGNOSTIC_TARGET_UNRESOLVED);
        }
        final HistoryTarget historyTarget =
                ModelTargetProjection.resolveTyped(resolver, source, ModelTargetProjection.TYPE_ART_MESH);
        final PostState postState = resolvePostState(resolver, entry, TOPOLOGY_CLASS, redo, source, context);
        if (postState.kind() == PostStateKind.UNSUPPORTED_VALUE) {
            return NativeHistoryDecodeResult.unsupported(DIAGNOSTIC_VALUE_UNSUPPORTED);
        }
        if (postState.kind() == PostStateKind.UNAVAILABLE) {
            return targetOnlyResult(historyTarget, label, context);
        }
        final boolean useLivePost = postState.useLivePost();
        final Object postHolder = postState.holder();
        final Object beforePos = readMember(resolver, TOPOLOGY_POSITIONS, undo);
        final Object beforeIdx = readMember(resolver, TOPOLOGY_INDICES, undo);
        final Object afterPos = readPost(resolver, useLivePost, LIVE_MESH_POSITIONS, TOPOLOGY_POSITIONS, postHolder);
        final Object afterIdx = readPost(resolver, useLivePost, LIVE_MESH_INDICES, TOPOLOGY_INDICES, postHolder);
        if (!(beforePos instanceof float[] bPos)
                || !(beforeIdx instanceof int[] bIdx)
                || !(afterPos instanceof float[] aPos)
                || !(afterIdx instanceof int[] aIdx)) {
            return NativeHistoryDecodeResult.unsupported(DIAGNOSTIC_VALUE_UNSUPPORTED);
        }
        if (Arrays.equals(bPos, aPos) && Arrays.equals(bIdx, aIdx)) {
            return NativeHistoryDecodeResult.noChange(DIAGNOSTIC_UNCHANGED);
        }
        final HistoryChange change = new HistoryChange(
                HistoryChange.Operation.SET,
                Optional.of(0),
                Optional.of("meshTopology"),
                Optional.of(topologySummary(bPos.length, bIdx.length)),
                Optional.of(topologySummary(aPos.length, aIdx.length)),
                OBJECT_CONTEXT);
        return finalizeDetail(historyTarget, label, List.of(change), context);
    }

    private static PostState resolvePostState(
            final VerifiedMemberResolver resolver,
            final Object entry,
            final String classAlias,
            final Object redo,
            final Object source,
            final NativeHistoryDecodeContext context) {
        if (redo != null) {
            if (!resolver.isExactInstance(classAlias, redo)) {
                return PostState.unsupportedValue();
            }
            return PostState.fromRedo(redo);
        }
        if (context.mayReadLiveTarget(entry)) {
            return PostState.fromLive(source);
        }
        return PostState.unavailable();
    }

    private static NativeHistoryDecodeResult targetOnlyResult(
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

    private static NativeHistoryDecodeResult finalizeDetail(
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

    private static String topologySummary(final int positionFloats, final int indexCount) {
        return HistoryVocabulary.encodeValueToken(
                "MESH_TOPOLOGY",
                Integer.toString(positionFloats / COORDINATES_PER_VERTEX),
                Integer.toString(indexCount / INDICES_PER_TRIANGLE));
    }

    private static String formAnimationSummary(final VerifiedMemberResolver resolver, final Object formAnimationSet) {
        if (formAnimationSet == null) {
            return HistoryVocabulary.encodeValueToken("FORM_ANIMATION_ALL_FRAMES", "0", "0", "0", "0");
        }
        final FormScopeSummary global = summarizeFormScope(resolver, formAnimationSet, Boolean.FALSE);
        final FormScopeSummary local = summarizeFormScope(resolver, formAnimationSet, Boolean.TRUE);
        return HistoryVocabulary.encodeValueToken(
                "FORM_ANIMATION_ALL_FRAMES",
                Integer.toString(global.targets()),
                global.keyframes() + (global.truncated() ? "+" : ""),
                Integer.toString(local.targets()),
                local.keyframes() + (local.truncated() ? "+" : ""));
    }

    private static FormScopeSummary summarizeFormScope(
            final VerifiedMemberResolver resolver, final Object formAnimationSet, final Boolean isLocal) {
        final Object rawMap = resolver.invoke(FORM_ANIM_SET_MAP, formAnimationSet, isLocal);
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
                final Object rawList = resolver.invoke(FORM_KEY_FORMS_KEYFRAMES, value);
                if (rawList instanceof Collection<?> keyformList) {
                    keyframes += keyformList.size();
                }
            }
        }
        return new FormScopeSummary(formMap.size(), keyframes, truncated);
    }

    private record FormScopeSummary(int targets, int keyframes, boolean truncated) {}

    private static void compareString(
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

    private static void compareNullableString(
            final List<HistoryChange> changes, final String property, final Object beforeRaw, final Object afterRaw) {
        final String before = ModelTargetProjection.semanticString(beforeRaw);
        final String after = ModelTargetProjection.semanticString(afterRaw);
        if (before.equals(after)) {
            return;
        }
        changes.add(new HistoryChange(
                HistoryChange.Operation.SET,
                Optional.of(0),
                Optional.of(property),
                before.isEmpty() ? Optional.empty() : Optional.of(before),
                after.isEmpty() ? Optional.empty() : Optional.of(after),
                OBJECT_CONTEXT));
    }

    private static void compareBoolean(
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

    private static void compareInteger(
            final List<HistoryChange> changes, final String property, final Object beforeRaw, final Object afterRaw) {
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

    private static void compareNullableInteger(
            final List<HistoryChange> changes, final String property, final Object beforeRaw, final Object afterRaw) {
        final Integer left = beforeRaw instanceof Integer value ? value : null;
        final Integer right = afterRaw instanceof Integer value ? value : null;
        if (Objects.equals(left, right)) {
            return;
        }
        changes.add(new HistoryChange(
                HistoryChange.Operation.SET,
                Optional.of(0),
                Optional.of(property),
                left == null ? Optional.empty() : Optional.of(Integer.toString(left)),
                right == null ? Optional.empty() : Optional.of(Integer.toString(right)),
                OBJECT_CONTEXT));
    }

    private static void compareFloat(
            final List<HistoryChange> changes, final String property, final Object beforeRaw, final Object afterRaw) {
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

    private static void compareEnum(
            final List<HistoryChange> changes, final String property, final Object beforeRaw, final Object afterRaw) {
        final String before =
                beforeRaw instanceof Enum<?> value ? ModelTargetProjection.semanticString(value.name()) : "";
        final String after =
                afterRaw instanceof Enum<?> value ? ModelTargetProjection.semanticString(value.name()) : "";
        if (before.equals(after)) {
            return;
        }
        changes.add(new HistoryChange(
                HistoryChange.Operation.SET,
                Optional.of(0),
                Optional.of(property),
                before.isEmpty() ? Optional.empty() : Optional.of(before),
                after.isEmpty() ? Optional.empty() : Optional.of(after),
                OBJECT_CONTEXT));
    }

    private static void compareGuid(
            final VerifiedMemberResolver resolver,
            final List<HistoryChange> changes,
            final String property,
            final Object beforeGuid,
            final Object afterGuid) {
        final String before = guidValue(resolver, beforeGuid);
        final String after = guidValue(resolver, afterGuid);
        if (before.equals(after)) {
            return;
        }
        changes.add(new HistoryChange(
                HistoryChange.Operation.SET,
                Optional.of(0),
                Optional.of(property),
                before.isEmpty() ? Optional.empty() : Optional.of(before),
                after.isEmpty() ? Optional.empty() : Optional.of(after),
                OBJECT_CONTEXT));
    }

    private static void compareTrackRef(
            final VerifiedMemberResolver resolver,
            final List<HistoryChange> changes,
            final String property,
            final Object beforeTrack,
            final Object afterTrack) {
        final Object beforeGuid = beforeTrack == null ? null : resolver.invoke(LIVE_TRACK_GUID, beforeTrack);
        final Object afterGuid = afterTrack == null ? null : resolver.invoke(LIVE_TRACK_GUID, afterTrack);
        compareGuid(resolver, changes, property, beforeGuid, afterGuid);
    }

    private static String guidValue(final VerifiedMemberResolver resolver, final Object guid) {
        if (guid == null) {
            return "";
        }
        return ModelTargetProjection.semanticString(resolver.invoke(GUID_VALUE, guid));
    }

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

    @FunctionalInterface
    private interface ExtraDiffer {
        void diff(
                VerifiedMemberResolver resolver,
                Object undo,
                Object postHolder,
                boolean useLivePost,
                List<HistoryChange> changes);
    }

    private static Object readPost(
            final VerifiedMemberResolver resolver,
            final boolean useLivePost,
            final String liveMethodAlias,
            final String payloadFieldAlias,
            final Object postHolder) {
        return useLivePost
                ? resolver.invoke(liveMethodAlias, postHolder)
                : readMember(resolver, payloadFieldAlias, postHolder);
    }

    private static Object readMember(final VerifiedMemberResolver resolver, final String alias, final Object instance) {
        return resolver.verifiedSelector(alias).kind() == StaticSelector.Kind.FIELD
                ? resolver.readField(alias, instance)
                : resolver.invoke(alias, instance);
    }

    private record PayloadHandler(String classAlias, Set<String> requiredAliases, PayloadDecoder decoder) {}
}
