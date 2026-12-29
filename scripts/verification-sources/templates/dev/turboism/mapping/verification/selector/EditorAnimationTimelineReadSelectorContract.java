package dev.turboism.mapping.verification.selector;

import java.util.Set;

/**
 * Exact additive selector contract for Editor animation timeline reads:
 * scene metadata, track trees, effect attributes, and keyframe curves.
 *
 * <p>Evidence (exact public class-file observation, Cubism 5.3.02):
 * {@code CSceneSource} exposes {@code getGuid()}, {@code getTag()},
 * {@code getMarker()}, {@code getMovieInfo()}, and {@code getRootTrack()}.
 * {@code CMvMovieInfo} exposes frame range, fps, output size, loop flag, and
 * work-area bounds. {@code ICMvTrack_Source} exposes name, guid, start,
 * duration, visibility/editability/mute/repeat flags, keyframe positions, and
 * its {@code CMvEffectManager}; {@code CMvTrack_Group_Source#getChildTracks()}
 * nests the tree. Each {@code ICMvEffect} exposes id and {@code ICMvAttr[]};
 * each {@code ICMvAttr} exposes id, name, guid, flags,
 * {@code getKeyFrames()}, and {@code getValue(int)}. {@code CMvAttrF} exposes
 * {@code getValueData()} whose {@code CMutableSequence} exposes
 * {@code getCurveType(int)} by frame position and {@code getPoint(int)}
 * yielding {@code CBezierPt} with prev/next {@code CBezierCtrlPt} handles.
 * Parameter curves are attributes of {@code CMvEffect_Live2DParameter} keyed
 * by {@code live2dParam_}-prefixed ids.</p>
 */
public final class EditorAnimationTimelineReadSelectorContract {

    /** Verification contract constant {@code CUBISM_VERSION}. */
    public static final String CUBISM_VERSION = "${record:cubism-5.3.02-editor-model.json:cubismVersion}";

    /** Adapter slice identifier for this verification contract. */
    public static final String ADAPTER_SLICE_ID = "${record:cubism-5.2.03-editor-model.json:adapterSliceId}";

    /** Capability identifier governed by this verification contract. */
    public static final String CAPABILITY_ID = "cubism.editor-model.animation-timeline.read";

    /**
     * Selector aliases this contract newly contributes to the 5.3.02 record.
     * Other Cubism versions must exclude exactly this subset while keeping the
     * aliases shared with earlier features.
     */
    public static final Set<String> RECORD_ALIASES = Set.of(
            "cubism.editor-model.scene-source.guid",
            "cubism.editor-model.scene-source.tag",
            "cubism.editor-model.scene-source.marker",
            "cubism.editor-model.scene-source.movie-info",
            "cubism.editor-model.scene-source.root-track",
            "cubism.editor-model.movie-info.class",
            "cubism.editor-model.movie-info.start-frame",
            "cubism.editor-model.movie-info.duration",
            "cubism.editor-model.movie-info.fps",
            "cubism.editor-model.movie-info.width",
            "cubism.editor-model.movie-info.height",
            "cubism.editor-model.movie-info.loop-motion",
            "cubism.editor-model.movie-info.workspace-start",
            "cubism.editor-model.movie-info.workspace-end",
            "cubism.editor-model.track-source.class",
            "cubism.editor-model.track-source.name",
            "cubism.editor-model.track-source.guid",
            "cubism.editor-model.track-source.start",
            "cubism.editor-model.track-source.duration",
            "cubism.editor-model.track-source.editable",
            "cubism.editor-model.track-source.visible",
            "cubism.editor-model.track-source.mute",
            "cubism.editor-model.track-source.repeat",
            "cubism.editor-model.track-source.solo-switch",
            "cubism.editor-model.track-source.solo-or-visible",
            "cubism.editor-model.track-source.internal-offset",
            "cubism.editor-model.track-source.origin-point",
            "cubism.editor-model.track-source.key-frames",
            "cubism.editor-model.track-source.user-data",
            "cubism.editor-model.track-source.effect-manager",
            "cubism.editor-model.track-group.class",
            "cubism.editor-model.track-group.children",
            "cubism.editor-model.track-model.class",
            "cubism.editor-model.track-model.model",
            "cubism.editor-model.track-scene.class",
            "cubism.editor-model.track-scene.resource-scene-guid",
            "cubism.editor-model.track-scene.work-area-referenced",
            "cubism.editor-model.track-scene.time-remapped",
            "cubism.editor-model.track-scene.resource-scene-start-frame",
            "cubism.editor-model.track-scene.resource-scene-end-frame",
            "cubism.editor-model.track-scene.resource-scene-duration",
            "cubism.editor-model.track-scene.time-remap-range-min",
            "cubism.editor-model.track-scene.time-remap-range-max",
            "cubism.editor-model.track-scene.resource-scene-size",
            "cubism.editor-model.track-scene.scene-track-effect",
            "cubism.editor-model.effect-scene-track.class",
            "cubism.editor-model.effect-scene-track.attr-frame-no",
            "cubism.editor-model.track-image.class",
            "cubism.editor-model.track-guide-image.class",
            "cubism.editor-model.track-text.class",
            "cubism.editor-model.track-moc3.class",
            "cubism.editor-model.track-sound.class",
            "cubism.editor-model.effect-manager.class",
            "cubism.editor-model.effect-manager.effects",
            "cubism.editor-model.effect.class",
            "cubism.editor-model.effect.id",
            "cubism.editor-model.effect.attrs",
            "cubism.editor-model.effect-parameter.class",
            "cubism.editor-model.effect-parts-visible.class",
            "cubism.editor-model.attr.class",
            "cubism.editor-model.attr.id",
            "cubism.editor-model.attr.name",
            "cubism.editor-model.attr.guid",
            "cubism.editor-model.attr.active",
            "cubism.editor-model.attr.editable",
            "cubism.editor-model.attr.key-frames",
            "cubism.editor-model.attr.value",
            "cubism.editor-model.attr-f.class",
            "cubism.editor-model.attr-f.value-data",
            "cubism.editor-model.attr-i.class",
            "cubism.editor-model.attr-pt.class",
            "cubism.editor-model.mutable-sequence.class",
            "cubism.editor-model.mutable-sequence.curve-type",
            "cubism.editor-model.mutable-sequence.point",
            "cubism.editor-model.bezier-point.class",
            "cubism.editor-model.bezier-point.prev",
            "cubism.editor-model.bezier-point.next",
            "cubism.editor-model.bezier-point.force-fix-smooth-handle",
            "cubism.editor-model.bezier-ctrl-point.class",
            "cubism.editor-model.bezier-ctrl-point.pos",
            "cubism.editor-model.bezier-ctrl-point.value",
            "cubism.editor-model.bezier-ctrl-point.corner",
            "cubism.editor-model.curve-type.class",
            "cubism.editor-model.curve-type.linear",
            "cubism.editor-model.curve-type.bezier",
            "cubism.editor-model.curve-type.smooth",
            "cubism.editor-model.curve-type.step",
            "cubism.editor-model.curve-type.inverse-step",
            "cubism.editor-model.track-model.form-animation-set",
            "cubism.editor-model.track-model.form-edit",
            "cubism.editor-model.effect-form-edit.class",
            "cubism.editor-model.effect-form-edit.apply-edit-result",
            "cubism.editor-model.effect-form-edit.local-form-animation",
            "cubism.editor-model.effect-form-edit.flatten-view",
            "cubism.editor-model.form-animation-set.form-map",
            "cubism.editor-model.form-animation-set.is-same-topology",
            "cubism.editor-model.form-key-forms.guid",
            "cubism.editor-model.form-key-forms.name",
            "cubism.editor-model.form-key-forms.keyframes",
            "cubism.editor-model.form-key-forms.time-remapping",
            "cubism.editor-model.form-key-forms.parent-deformer-guid",
            "cubism.editor-model.form-key-forms.interpolated-form",
            "cubism.editor-model.form-frame.pos",
            "cubism.editor-model.form-frame.target-form",
            "cubism.editor-model.form-frame.original-form",
            "cubism.editor-model.form.all-point-ref",
            "cubism.editor-model.point-ref.pos",
            "cubism.editor-model.track-text.text-layer",
            "cubism.editor-model.text-layer.text",
            "cubism.editor-model.track-motion-exportable.class",
            "cubism.editor-model.track-model.eye-blink",
            "cubism.editor-model.track-model.lip-sync",
            "cubism.editor-model.effect.active",
            "cubism.editor-model.effect-eye-blink.class",
            "cubism.editor-model.effect-eye-blink.name",
            "cubism.editor-model.effect-eye-blink.param-attr-ids",
            "cubism.editor-model.effect-eye-blink.invert",
            "cubism.editor-model.effect-eye-blink.relative",
            "cubism.editor-model.effect-lip-sync.class",
            "cubism.editor-model.effect-lip-sync.name",
            "cubism.editor-model.effect-lip-sync.param-attr-ids",
            "cubism.editor-model.effect-lip-sync.invert",
            "cubism.editor-model.effect-lip-sync.relative",
            "cubism.editor-model.effect-lip-sync.sync-track-guid",
            "cubism.editor-model.attr-id.create",
            "cubism.editor-model.carray-list.create",
            "cubism.editor-model.attr.get-option-param",
            "cubism.editor-model.attr.option-key-fade-in-msec",
            "cubism.editor-model.attr.option-key-fade-out-msec",
            "cubism.editor-model.animation-template-data.class",
            "cubism.editor-model.animation-template-data.create",
            "cubism.editor-model.animation-template-data.rows",
            "cubism.editor-model.animation-template-data.start",
            "cubism.editor-model.animation-template-data.end",
            "cubism.editor-model.selected-attr-row-info.class",
            "cubism.editor-model.selected-attr-row-info.create",
            "cubism.editor-model.selected-attr-row-info.attr-id",
            "cubism.editor-model.selected-attr-row-info.keyframes",
            "cubism.editor-model.selected-attr-row-info.values",
            "cubism.editor-model.selected-attr-row-info.points",
            "cubism.editor-model.selected-attr-row-info.types",
            "cubism.editor-model.selected-attr-row-info.bezier-handles",
            "cubism.editor-model.selected-attr-row-info.range-min",
            "cubism.editor-model.selected-attr-row-info.range-max",
            "cubism.editor-model.selected-attr-row-info.order-number",
            "cubism.editor-model.movie-info.center",
            "cubism.editor-model.track-source.visual-effect",
            "cubism.editor-model.track-source.sound-effect",
            "cubism.editor-model.track-guide-image.guide-image-effect",
            "cubism.editor-model.effect-visual-default.class",
            "cubism.editor-model.effect-sound-default.class",
            "cubism.editor-model.effect-guide-image-default.class",
            "cubism.editor-model.ld-color.class",
            "cubism.editor-model.ld-color.red01",
            "cubism.editor-model.ld-color.green01",
            "cubism.editor-model.ld-color.blue01",
            "cubism.editor-model.ld-color.alpha01",
            "cubism.editor-model.text-layer.font",
            "cubism.editor-model.text-layer.font-size",
            "cubism.editor-model.text-layer.fill-color",
            "cubism.editor-model.text-layer.draw-color",
            "cubism.editor-model.text-layer.stroke-width",
            "cubism.editor-model.text-layer.line-feed",
            "cubism.editor-model.text-layer.vertical-line",
            "cubism.editor-model.text-layer.text-align",
            "cubism.editor-model.text-layer.cap",
            "cubism.editor-model.text-layer.join",
            "cubism.editor-model.text-layer.miter-limit",
            "cubism.editor-model.drawable-form.class",
            "cubism.editor-model.deformer-form.class",
            "cubism.editor-model.rotation-form.class",
            "cubism.editor-model.effect-parameter.parameter-group-list",
            "cubism.editor-model.mv-parameter-group.class",
            "cubism.editor-model.mv-parameter-group.id",
            "cubism.editor-model.mv-parameter-group.guid",
            "cubism.editor-model.mv-parameter-group.shy-mode",
            "cubism.editor-model.mv-parameter-group.freeze-mode",
            "cubism.editor-model.mv-parameter-group.expanded",
            "cubism.editor-model.mv-parameter-group.attr-frame-step",
            "cubism.editor-model.effect-visual-default.attr-frame-step");

    /** Aliases already carried by earlier Editor-model read contracts. */
    private static final Set<String> SHARED_ALIASES = Set.of(
            "cubism.editor-model.scene-source.class",
            "cubism.editor-model.scene-source.scene-name",
            "cubism.editor-model.track-source.guide",
            "cubism.editor-model.guid.value",
            "cubism.editor-model.id.value",
            "cubism.editor-model.model-source.guid",
            "cubism.editor-model.vector2.class",
            "cubism.editor-model.vector2.x",
            "cubism.editor-model.vector2.y",
            "cubism.editor-model.art-path-form.class",
            "cubism.editor-model.drawable-form.draw-order",
            "cubism.editor-model.drawable-form.opacity",
            "cubism.editor-model.drawable-form.multiply-color",
            "cubism.editor-model.drawable-form.screen-color",
            "cubism.editor-model.deformer-form.opacity",
            "cubism.editor-model.deformer-form.multiply-color",
            "cubism.editor-model.deformer-form.screen-color",
            "cubism.editor-model.rotation-form.angle",
            "cubism.editor-model.rotation-form.origin-x",
            "cubism.editor-model.rotation-form.origin-y",
            "cubism.editor-model.rotation-form.scale",
            "cubism.editor-model.rotation-form.reflect-x",
            "cubism.editor-model.rotation-form.reflect-y",
            "cubism.editor-model.art-path-form.positions",
            "cubism.editor-model.art-path-point.class",
            "cubism.editor-model.art-path-point.id",
            "cubism.editor-model.art-path-point.curve-position",
            "cubism.editor-model.art-path-point.width",
            "cubism.editor-model.art-path-point.opacity",
            "cubism.editor-model.art-path-point.color",
            "cubism.editor-model.art-path-point.corner",
            "cubism.editor-model.spline-curve-point.point",
            "cubism.editor-model.vector.x",
            "cubism.editor-model.vector.y",
            "cubism.editor-model.float-color.red",
            "cubism.editor-model.float-color.green",
            "cubism.editor-model.float-color.blue",
            "cubism.editor-model.float-color.alpha");

    /** Selector aliases required by this verification contract. */
    public static final Set<String> REQUIRED_ALIASES = union(RECORD_ALIASES, SHARED_ALIASES);

    private static Set<String> union(final Set<String> left, final Set<String> right) {
        final java.util.HashSet<String> values = new java.util.HashSet<>(left);
        values.addAll(right);
        return Set.copyOf(values);
    }

    private EditorAnimationTimelineReadSelectorContract() {}
}
