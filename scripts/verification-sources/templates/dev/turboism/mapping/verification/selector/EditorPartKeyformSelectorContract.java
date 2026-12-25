package dev.turboism.mapping.verification.selector;

import java.util.Set;

/**
 * Exact additive selector contract for Cubism 5.3+ offscreen Part color composition and stored
 * ordinary keyform read/write ({@code CPartSource}, {@code CPartForm}, {@code CPart}, and
 * {@code PartHandler}).
 */
public final class EditorPartKeyformSelectorContract {

    /** Adapter slice identifier owning the editor-model Part keyform selectors. */
    public static final String ADAPTER_SLICE_ID = "${record:cubism-5.3.00-editor-model.json:adapterSliceId}";
    /** Capability identifier required for Cubism 5.3+ Part ordinary keyform authoring. */
    public static final String CAPABILITY_ID = "cubism.editor-model.part-keyform.write";

    /** Exact-version selectors required to read Part color composition and stored keyforms. */
    public static final Set<String> READ_ALIASES = Set.of(
            "cubism.editor-model.part-source.class",
            "cubism.editor-model.part-source.id",
            "cubism.editor-model.part-source.keyforms",
            "cubism.editor-model.part-source.color-composition",
            "cubism.editor-model.part-form.class",
            "cubism.editor-model.part-form.draw-order",
            "cubism.editor-model.part-form.opacity",
            "cubism.editor-model.part-form.multiply-color",
            "cubism.editor-model.part-form.screen-color",
            "cubism.editor-model.art-mesh-source.guid",
            "cubism.editor-model.parameter-controllable.keyform-grid",
            "cubism.editor-model.keyform-grid.bindings",
            "cubism.editor-model.keyform-binding.parameter-guid",
            "cubism.editor-model.keyform-binding.parameter-id",
            "cubism.editor-model.keyform-binding.keys",
            "cubism.editor-model.parameter-source.minimum",
            "cubism.editor-model.parameter-source.default",
            "cubism.editor-model.parameter-source.maximum",
            "cubism.editor-history.semantic.keyform-binding.parameter",
            "cubism.editor-history.semantic.form.guid",
            "cubism.editor-history.semantic.keyform-grid.forms-for-guid",
            "cubism.editor-history.semantic.keyform-on-grid.access-key",
            "cubism.editor-history.semantic.keyform-access-key.coordinates",
            "cubism.editor-history.semantic.key-on-parameter.binding",
            "cubism.editor-history.semantic.key-on-parameter.value",
            "cubism.editor-model.parameter-controllable.morph-target-set",
            "cubism.editor-model.morph-target-set.morph-targets",
            "cubism.editor-model.morph-target.key-value",
            "cubism.editor-model.morph-target.keyform-guid",
            "cubism.editor-model.morph-target.parameter-guid",
            "cubism.editor-model.form-guid.value",
            "cubism.editor-model.guid.value",
            "cubism.editor-model.id.value",
            "cubism.editor-model.float-color.red",
            "cubism.editor-model.float-color.green",
            "cubism.editor-model.float-color.blue",
            "cubism.editor-model.float-color.alpha");

    /** Exact-version selectors required for Part color composition and stored keyform writes. */
    public static final Set<String> REQUIRED_ALIASES = Set.of(
            "cubism.editor-model.app-controller.instance",
            "cubism.editor-model.app-controller.current-document",
            "cubism.editor-model.app-controller.complete-pack",
            "cubism.editor-model.modeling-document.edit-mode",
            "cubism.editor-model.modeling-document.mark-dirty",
            "cubism.editor-model.edit-mode.begin",
            "cubism.editor-model.edit-mode.end",
            "cubism.editor-model.undo.add",
            "cubism.editor-model.undo.add-listener",
            "cubism.editor-model.undo-listener.class",
            "cubism.editor-model.model-source.update-instances",
            "cubism.editor-model.part-source.class",
            "cubism.editor-model.part-source.id",
            "cubism.editor-model.part-source.keyforms",
            "cubism.editor-model.part-source.color-composition",
            "cubism.editor-model.part-source.set-color-composition",
            "cubism.editor-model.part-source.handler",
            "cubism.editor-model.part-handler.class",
            "cubism.editor-model.part-handler.create-undo-for-all-edit",
            "cubism.editor-model.part-form.class",
            "cubism.editor-model.part-form.draw-order",
            "cubism.editor-model.part-form.set-draw-order",
            "cubism.editor-model.part-form.opacity",
            "cubism.editor-model.part-form.set-opacity",
            "cubism.editor-model.part-form.multiply-color",
            "cubism.editor-model.part-form.screen-color",
            "cubism.editor-model.art-mesh-source.guid",
            "cubism.editor-model.parameter-controllable.keyform-grid",
            "cubism.editor-model.keyform-grid.bindings",
            "cubism.editor-model.keyform-binding.parameter-guid",
            "cubism.editor-model.keyform-binding.parameter-id",
            "cubism.editor-model.keyform-binding.keys",
            "cubism.editor-model.parameter-source.minimum",
            "cubism.editor-model.parameter-source.default",
            "cubism.editor-model.parameter-source.maximum",
            "cubism.editor-history.semantic.keyform-binding.parameter",
            "cubism.editor-history.semantic.form.guid",
            "cubism.editor-history.semantic.keyform-grid.forms-for-guid",
            "cubism.editor-history.semantic.keyform-on-grid.access-key",
            "cubism.editor-history.semantic.keyform-access-key.coordinates",
            "cubism.editor-history.semantic.key-on-parameter.binding",
            "cubism.editor-history.semantic.key-on-parameter.value",
            "cubism.editor-model.parameter-controllable.morph-target-set",
            "cubism.editor-model.morph-target-set.morph-targets",
            "cubism.editor-model.morph-target.key-value",
            "cubism.editor-model.morph-target.keyform-guid",
            "cubism.editor-model.morph-target.parameter-guid",
            "cubism.editor-model.form-guid.value",
            "cubism.editor-model.guid.value",
            "cubism.editor-model.id.value",
            "cubism.editor-model.float-color.red",
            "cubism.editor-model.float-color.green",
            "cubism.editor-model.float-color.blue",
            "cubism.editor-model.float-color.alpha",
            "cubism.editor-model.float-color.set-red",
            "cubism.editor-model.float-color.set-green",
            "cubism.editor-model.float-color.set-blue",
            "cubism.editor-model.float-color.set-alpha",
            "cubism.editor-model.complete-pack.update-part-palette",
            "cubism.editor-model.complete-pack.repaint-canvas");

    private EditorPartKeyformSelectorContract() {}
}
