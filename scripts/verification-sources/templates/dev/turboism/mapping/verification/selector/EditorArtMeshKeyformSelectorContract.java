package dev.turboism.mapping.verification.selector;

import java.util.Set;

/** Existing exact-5.3.02 primitives for non-default stored-form position and draw order edits. */
public final class EditorArtMeshKeyformSelectorContract {
    /** Adapter slice identifier for this verification contract. */
    public static final String ADAPTER_SLICE_ID = EditorObjectReadSelectorContract.ADAPTER_SLICE_ID;
    /** Capability identifier governed by this verification contract. */
    public static final String CAPABILITY_ID = EditorInspectorDrawableWriteSelectorContract.CAPABILITY_ID;
    /** Selector aliases required by this verification contract. */
    public static final Set<String> REQUIRED_ALIASES = Set.of(
            "cubism.editor-model.art-mesh-form.set-positions",
            "cubism.editor-model.drawable-form.draw-order",
            "cubism.editor-model.drawable-form.set-draw-order",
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

    /** Opacity is an independent extension; old geometry writers retain their admission. */
    public static final Set<String> OPACITY_REQUIRED_ALIASES;

    /** Multiply/screen colors are an independent extension; old geometry and opacity writers retain their admission. */
    public static final Set<String> COLOR_REQUIRED_ALIASES;

    static {
        final var aliases = new java.util.HashSet<>(REQUIRED_ALIASES);
        aliases.add("cubism.editor-model.drawable-form.opacity");
        aliases.add("cubism.editor-model.drawable-form.set-opacity");
        OPACITY_REQUIRED_ALIASES = Set.copyOf(aliases);

        final var colorAliases = new java.util.HashSet<>(REQUIRED_ALIASES);
        colorAliases.add("cubism.editor-model.drawable-form.multiply-color");
        colorAliases.add("cubism.editor-model.drawable-form.screen-color");
        colorAliases.add("cubism.editor-model.float-color.red");
        colorAliases.add("cubism.editor-model.float-color.green");
        colorAliases.add("cubism.editor-model.float-color.blue");
        colorAliases.add("cubism.editor-model.float-color.alpha");
        colorAliases.add("cubism.editor-model.float-color.set-red");
        colorAliases.add("cubism.editor-model.float-color.set-green");
        colorAliases.add("cubism.editor-model.float-color.set-blue");
        colorAliases.add("cubism.editor-model.float-color.set-alpha");
        COLOR_REQUIRED_ALIASES = Set.copyOf(colorAliases);
    }

    private EditorArtMeshKeyformSelectorContract() {}
}
