package dev.turboism.mapping.verification.selector;

import java.util.Set;

/** Exact 5.3.02 stored Rotation selectors; no calculated/current-form selectors. */
public final class EditorRotationAuthoringSelectorContract {
    /** Adapter slice identifier for this verification contract. */
    public static final String ADAPTER_SLICE_ID = EditorObjectReadSelectorContract.ADAPTER_SLICE_ID;
    /** Capability identifiers governed by this verification contract. */
    public static final Set<String> CAPABILITY_IDS = Set.of(
            "cubism.editor-model.objects.read",
            "cubism.editor-model.parameter-bindings.read",
            "cubism.editor-model.morph-target.read",
            "cubism.editor-model.read",
            "cubism.editor-history.semantic-read");
    /** Selector alias set {@code READ_ALIASES}. */
    public static final Set<String> READ_ALIASES = Set.of(
            "cubism.editor-model.deformer-source.guid",
            "cubism.editor-model.guid.value",
            "cubism.editor-model.id.value",
            "cubism.editor-model.form-guid.value",
            "cubism.editor-model.rotation-source.base-angle",
            "cubism.editor-model.rotation-source.keyforms",
            "cubism.editor-model.rotation-form.angle",
            "cubism.editor-model.rotation-form.origin-x",
            "cubism.editor-model.rotation-form.origin-y",
            "cubism.editor-model.rotation-form.scale",
            "cubism.editor-model.rotation-form.reflect-x",
            "cubism.editor-model.rotation-form.reflect-y",
            "cubism.editor-model.parameter-controllable.keyform-grid",
            "cubism.editor-model.keyform-grid.bindings",
            "cubism.editor-model.keyform-binding.keys",
            "cubism.editor-model.keyform-binding.parameter-guid",
            "cubism.editor-model.keyform-binding.parameter-id",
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
            "cubism.editor-model.morph-target-set.morph-targets");
    /** Capability identifier constant {@code WRITE_CAPABILITY_ID}. */
    public static final String WRITE_CAPABILITY_ID = EditorObjectWriteSelectorContract.ROTATION_CAPABILITY_ID;
    /** Selector alias set {@code WRITE_ALIASES}. */
    public static final Set<String> WRITE_ALIASES = Set.of(
            "cubism.editor-model.rotation-form.set-angle",
            "cubism.editor-model.rotation-form.set-origin-x",
            "cubism.editor-model.rotation-form.set-origin-y",
            "cubism.editor-model.rotation-form.set-scale",
            "cubism.editor-model.rotation-form.set-reflect-x",
            "cubism.editor-model.rotation-form.set-reflect-y",
            "cubism.editor-model.parameter-controllable-source.handler",
            "cubism.editor-model.parameter-controllable-handler.create-undo-for-keyform-edit",
            "cubism.editor-model.undo.add",
            "cubism.editor-model.undo.add-listener",
            "cubism.editor-model.undo-listener.class",
            "cubism.editor-model.model-source.update-instances",
            "cubism.editor-model.app-controller.instance",
            "cubism.editor-model.app-controller.complete-pack",
            "cubism.editor-model.complete-pack.update-part-palette",
            "cubism.editor-model.complete-pack.update-deformer-palette",
            "cubism.editor-model.complete-pack.repaint-canvas");

    /** Opacity is an independent extension; rotation-only writers retain their admission. */
    public static final Set<String> OPACITY_WRITE_ALIASES;

    /** Multiply/screen colors are an independent extension; rotation and opacity writers retain their admission. */
    public static final Set<String> COLOR_WRITE_ALIASES;

    static {
        final var aliases = new java.util.HashSet<>(WRITE_ALIASES);
        aliases.add("cubism.editor-model.deformer-form.opacity");
        aliases.add("cubism.editor-model.deformer-form.set-opacity");
        OPACITY_WRITE_ALIASES = Set.copyOf(aliases);

        final var colorAliases = new java.util.HashSet<>(WRITE_ALIASES);
        colorAliases.add("cubism.editor-model.deformer-form.multiply-color");
        colorAliases.add("cubism.editor-model.deformer-form.screen-color");
        colorAliases.add("cubism.editor-model.float-color.red");
        colorAliases.add("cubism.editor-model.float-color.green");
        colorAliases.add("cubism.editor-model.float-color.blue");
        colorAliases.add("cubism.editor-model.float-color.alpha");
        colorAliases.add("cubism.editor-model.float-color.set-red");
        colorAliases.add("cubism.editor-model.float-color.set-green");
        colorAliases.add("cubism.editor-model.float-color.set-blue");
        colorAliases.add("cubism.editor-model.float-color.set-alpha");
        COLOR_WRITE_ALIASES = Set.copyOf(colorAliases);
    }

    private EditorRotationAuthoringSelectorContract() {}
}
