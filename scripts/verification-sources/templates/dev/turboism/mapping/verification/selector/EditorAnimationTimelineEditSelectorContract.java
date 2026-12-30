package dev.turboism.mapping.verification.selector;

import java.util.HashSet;
import java.util.Set;

/**
 * Exact additive selector contract for Editor animation timeline writes:
 * keyframe upsert/removal/transforms on effect attributes and scene renames.
 *
 * <p>Evidence (exact public class-file observation, Cubism 5.3.02):
 * {@code CAnimationFileContent#getSceneDocs()} yields the {@code CSceneDocument}
 * list; each scene document exposes {@code getSceneSource()},
 * {@code getCurrentEditMode()} and {@code getCompletePack()}. Scene edits run
 * inside the shared {@code ACEditMode} envelope: {@code beginEdit(String)}
 * returns the {@code GroupUndo}, child {@code ACUndoable} entries attach via
 * {@code GroupUndo#addEdit(ACUndoable, boolean)}, and {@code endEdit} commits.
 * {@code SimpleUndo(String, ICopyable, a)} snapshots the attribute's pre-edit
 * state at construction, so a batch of {@code ICMvAttr#setValueAuto(int,Object)},
 * {@code CMvAttrF#setValueAndCurveType}, {@code CMvAttrI#setValueAuto(int,double)},
 * {@code CMvAttrPt#setValueAuto(int,float,float)} and
 * {@code ICMvAttr#removeValueAuto(int)} calls stay atomic and undoable. Stored
 * bezier handles restore through {@code CBezierCtrlPt#setPosF},
 * {@code setDoubleValue$cubism} and {@code setCorner$cubism}; the sequence
 * re-derives via {@code CMutableSequence#forceUpdate()}. Scene renames write
 * through {@code CSceneSource#setSceneName} with the same undo envelope.</p>
 */
public final class EditorAnimationTimelineEditSelectorContract {

    /** Adapter slice identifier for this verification contract. */
    public static final String ADAPTER_SLICE_ID = "${record:cubism-5.2.03-editor-model.json:adapterSliceId}";

    /** Capability identifier constant {@code WRITE_CAPABILITY_ID}. */
    public static final String WRITE_CAPABILITY_ID = "cubism.editor-model.animation-timeline.write";

    /** Optional 5.2+ single-call value+curve-type fast-path alias. */
    public static final String SET_VALUE_CURVE_FAST_PATH_ALIAS = "cubism.editor-model.attr-f.set-value-curve";

    /** Optional 5.2+ extension aliases; absent on 5.0-5.1 where core write composes set-value-auto and set-curve-type. */
    public static final Set<String> SET_VALUE_CURVE_EXTENSION_ALIASES = Set.of(SET_VALUE_CURVE_FAST_PATH_ALIAS);

    /**
     * Additive 5.0+ extension aliases used by {@code AnimationScene#pasteKeysWithCurves} for
     * attribute scalar range inspection and automatic missing {@code live2dParam_} creation.
     */
    public static final Set<String> PASTE_PARAMETER_EXTENSION_ALIASES = Set.of(
            "cubism.editor-model.attr-f.range-min",
            "cubism.editor-model.attr-f.range-max",
            "cubism.editor-model.effect-parameter.add-attr",
            "cubism.editor-model.effect-parameter.attr-by-param-id");

    /**
     * Core 5.0+ selector aliases this contract newly contributes to the editor-model record.
     */
    public static final Set<String> RECORD_ALIASES = Set.of(
            "cubism.editor-model.animation-file-content.scene-docs",
            "cubism.editor-model.scene-document.class",
            "cubism.editor-model.scene-document.scene-source",
            "cubism.editor-model.scene-document.current-edit-mode",
            "cubism.editor-model.scene-document.complete-pack",
            "cubism.editor-model.scene-document.update-modified",
            "cubism.editor-model.edit-mode-base.begin",
            "cubism.editor-model.edit-mode-base.end",
            "cubism.editor-model.attr.set-value-auto",
            "cubism.editor-model.attr.set-active",
            "cubism.editor-model.attr.freeze-mode",
            "cubism.editor-model.attr.set-freeze-mode",
            "cubism.editor-model.attr.shy-mode",
            "cubism.editor-model.attr.set-shy-mode",
            "cubism.editor-model.attr.adapt-type",
            "cubism.editor-model.attr.set-adapt-type",
            "cubism.editor-model.attr-adapt-type.class",
            "cubism.editor-model.attr-adapt-type.undefined",
            "cubism.editor-model.attr-adapt-type.absolute",
            "cubism.editor-model.attr-adapt-type.relative",
            "cubism.editor-model.attr.remove-value-auto",
            "cubism.editor-model.attr.track",
            "cubism.editor-model.attr-f.read-only",
            "cubism.editor-model.attr-f.set-read-only",
            "cubism.editor-model.attr-f.repeat",
            "cubism.editor-model.attr-f.set-repeat",
            "cubism.editor-model.attr-f.repeat-min",
            "cubism.editor-model.attr-f.set-repeat-min",
            "cubism.editor-model.attr-f.repeat-max",
            "cubism.editor-model.attr-f.set-repeat-max",
            "cubism.editor-model.attr-i.set-value-auto",
            "cubism.editor-model.attr-pt.set-value-auto",
            "cubism.editor-model.xy-tns-sequence.set-dirty",
            "cubism.editor-model.pt-tns.set-corner",
            "cubism.editor-model.bezier-ctrl-point.set-pos",
            "cubism.editor-model.bezier-ctrl-point.set-value",
            "cubism.editor-model.bezier-ctrl-point.set-corner",
            "cubism.editor-model.bezier-point.set-force-fix-smooth-handle",
            "cubism.editor-model.mutable-sequence.force-update",
            "cubism.editor-model.mutable-sequence.set-curve-type",
            "cubism.editor-model.scene-source.set-scene-name",
            "cubism.editor-model.track-source.set-name",
            "cubism.editor-model.track-source.set-start",
            "cubism.editor-model.track-source.set-duration",
            "cubism.editor-model.track-source.set-visible",
            "cubism.editor-model.track-source.set-editable",
            "cubism.editor-model.track-source.set-mute",
            "cubism.editor-model.track-source.set-repeat",
            "cubism.editor-model.track-source.set-guide",
            "cubism.editor-model.track-source.set-solo-switch",
            "cubism.editor-model.track-source.set-internal-offset",
            "cubism.editor-model.track-source.set-origin-point",
            "cubism.editor-model.track-source.set-user-data",
            "cubism.editor-model.track-source.set-guid",
            "cubism.editor-model.track-source.parent",
            "cubism.editor-model.track-guid.create",
            "cubism.editor-model.track-group.create",
            "cubism.editor-model.track-model.create",
            "cubism.editor-model.track-moc3.create",
            "cubism.editor-model.track-scene.create",
            "cubism.editor-model.track-image.create",
            "cubism.editor-model.track-guide-image.create",
            "cubism.editor-model.track-text.create",
            "cubism.editor-model.track-sound.create",
            "cubism.editor-model.track-group.add-child",
            "cubism.editor-model.track-group.remove-child",
            "cubism.editor-model.complete-pack.update-project",
            "cubism.editor-model.form-animation-set.create-keyframe",
            "cubism.editor-model.form-animation-set.remove-keyframe",
            "cubism.editor-model.form-animation-set.reset-keyframe",
            "cubism.editor-model.form-animation-set.update-track-instance",
            "cubism.editor-model.form-animation-set.prepare-undo",
            "cubism.editor-model.effect-form-edit.set-apply-edit-result",
            "cubism.editor-model.effect-form-edit.set-local-form-animation",
            "cubism.editor-model.effect-form-edit.set-flatten-view",
            "cubism.editor-model.point-ref.move-to-local",
            "cubism.editor-model.vector2.create",
            "cubism.editor-model.param-controllable-guid.create",
            "cubism.editor-model.resource-linked-sound.create",
            "cubism.editor-model.track-sound.replace-resource",
            "cubism.editor-model.resource-linked-image.create",
            "cubism.editor-model.track-image.replace-resource",
            "cubism.editor-model.resource-linked-guide-images.create",
            "cubism.editor-model.track-guide-image.replace-resource",
            "cubism.editor-model.resource-linked-model.create",
            "cubism.editor-model.track-model.set-model",
            "cubism.editor-model.resource-linked-moc3.create",
            "cubism.editor-model.track-moc3.set-moc3",
            "cubism.editor-model.text-layer.create-sample",
            "cubism.editor-model.text-layer.set-text",
            "cubism.editor-model.track-text.set-text-layer",
            "cubism.editor-model.scene-guid.from-string",
            "cubism.editor-model.track-scene.replace-scene",
            "cubism.editor-model.track-scene.set-work-area-referenced",
            "cubism.editor-model.track-scene.add-time-remap-effect",
            "cubism.editor-model.track-scene.remove-time-remap-effect",
            "cubism.editor-model.effect.set-active",
            "cubism.editor-model.effect-eye-blink.set-name",
            "cubism.editor-model.effect-eye-blink.set-param-attr-ids",
            "cubism.editor-model.effect-lip-sync.set-name",
            "cubism.editor-model.effect-lip-sync.set-param-attr-ids",
            "cubism.editor-model.effect-lip-sync.set-invert",
            "cubism.editor-model.effect-lip-sync.set-relative",
            "cubism.editor-model.track-guid.from-uuid",
            "cubism.editor-model.attr.set-option-param",
            "cubism.editor-model.attr.option-param",
            "cubism.editor-model.track-source.setup",
            "cubism.editor-model.track-source.setup-visual-handler",
            "cubism.editor-model.track-source.setup-sound-handler",
            "cubism.editor-model.track-source.set-dirty",
            "cubism.editor-model.track-image.set-image",
            "cubism.editor-model.track-sound.set-movie",
            "cubism.editor-model.track-sound.resource-duration",
            "cubism.editor-model.track-guide-image.set-guide-images",
            "cubism.editor-model.track-guide-image.set-guide-image-effect",
            "cubism.editor-model.track-text.set-layout",
            "cubism.editor-model.effect-manager.add-effect",
            "cubism.editor-model.effect-guide-image-default.create",
            "cubism.editor-model.resource-linked-guide-images.create-empty",
            "cubism.editor-model.ld-color.create-rgba",
            "cubism.editor-model.text-layer.set-font",
            "cubism.editor-model.text-layer.set-font-size",
            "cubism.editor-model.text-layer.set-fill-color",
            "cubism.editor-model.text-layer.set-draw-color",
            "cubism.editor-model.text-layer.set-stroke-width",
            "cubism.editor-model.text-layer.set-line-feed",
            "cubism.editor-model.text-layer.set-vertical-line",
            "cubism.editor-model.text-layer.set-text-align",
            "cubism.editor-model.text-layer.set-cap",
            "cubism.editor-model.text-layer.set-join",
            "cubism.editor-model.text-layer.set-miter-limit",
            "cubism.editor-model.text-layer.set-dirty",
            "cubism.editor-model.mv-parameter-group.set-shy-mode",
            "cubism.editor-model.mv-parameter-group.set-freeze-mode",
            "cubism.editor-model.mv-parameter-group.set-expanded",
            "cubism.editor-model.mv-parameter-group.get-or-create-frame-step-attr",
            "cubism.editor-model.mv-parameter-group.set-frame-step-attr",
            "cubism.editor-model.mv-parameter-group.delete-frame-step-attr",
            "cubism.editor-model.effect-visual-default.set-attr-frame-step",
            "cubism.editor-model.undo-add-or-remove-step-frame.create",
            "cubism.editor-model.mutable-sequence.remove-double-value-auto");

    /**
     * The alias subset every envelope-based animation write consumes:
     * scene document resolution plus the native edit-mode/Undo transaction.
     * Shared by the scene-operation contracts.
     */
    public static final Set<String> ENVELOPE_ALIASES = Set.of(
            "cubism.editor-model.animation-file-content.scene-docs",
            "cubism.editor-model.scene-document.class",
            "cubism.editor-model.scene-document.scene-source",
            "cubism.editor-model.scene-document.current-edit-mode",
            "cubism.editor-model.scene-document.complete-pack",
            "cubism.editor-model.scene-document.update-modified",
            "cubism.editor-model.edit-mode-base.begin",
            "cubism.editor-model.edit-mode-base.end",
            "cubism.editor-model.simple-undo.create",
            "cubism.editor-model.undo.add",
            "cubism.editor-model.undo.add-listener",
            "cubism.editor-model.undo.group-undo",
            "cubism.editor-model.undo-listener.class",
            "cubism.editor-model.complete-pack.update-project",
            "cubism.editor-model.complete-pack.repaint-canvas");

    /** Aliases already carried by earlier Editor-model contracts. */
    private static final Set<String> SHARED_ALIASES = Set.of(
            "cubism.editor-model.simple-undo.create",
            "cubism.editor-model.lambda-undo.create",
            "cubism.editor-model.undo.add",
            "cubism.editor-model.undo.add-listener",
            "cubism.editor-model.undo.group-undo",
            "cubism.editor-model.undo-listener.class",
            "cubism.editor-model.complete-pack.repaint-canvas",
            "cubism.editor-model.form.set-updated",
            "cubism.editor-model.drawable-form.set-draw-order",
            "cubism.editor-model.drawable-form.set-opacity",
            "cubism.editor-model.deformer-form.set-opacity",
            "cubism.editor-model.rotation-form.set-angle",
            "cubism.editor-model.rotation-form.set-origin-x",
            "cubism.editor-model.rotation-form.set-origin-y",
            "cubism.editor-model.rotation-form.set-scale",
            "cubism.editor-model.rotation-form.set-reflect-x",
            "cubism.editor-model.rotation-form.set-reflect-y",
            "cubism.editor-model.art-path-point.set-width",
            "cubism.editor-model.art-path-point.set-opacity",
            "cubism.editor-model.art-path-point.set-corner",
            "cubism.editor-model.spline-curve-point.set-point",
            "cubism.editor-model.vector.create",
            "cubism.editor-model.float-color.set-red",
            "cubism.editor-model.float-color.set-green",
            "cubism.editor-model.float-color.set-blue",
            "cubism.editor-model.float-color.set-alpha");

    /** Required selector aliases for {@code WRITE_REQUIRED_ALIASES}. */
    public static final Set<String> WRITE_REQUIRED_ALIASES =
            union(union(EditorAnimationTimelineReadSelectorContract.REQUIRED_ALIASES, RECORD_ALIASES), SHARED_ALIASES);

    private static Set<String> union(final Set<String> left, final Set<String> right) {
        final HashSet<String> values = new HashSet<>(left);
        values.addAll(right);
        return Set.copyOf(values);
    }

    private EditorAnimationTimelineEditSelectorContract() {}
}
