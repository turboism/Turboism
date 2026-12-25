package dev.turboism.mapping.verification.selector;

import java.util.HashSet;
import java.util.Set;

/**
 * Exact-version Cubism 5.0+ primitives for non-default stored ArtPath keyform control-point,
 * draw-order, and opacity edits.
 */
public final class EditorArtPathKeyformSelectorContract {

    /** Adapter slice identifier owning the editor-model ArtPath keyform write selectors. */
    public static final String ADAPTER_SLICE_ID = EditorObjectReadSelectorContract.ADAPTER_SLICE_ID;

    /** Capability identifier required for ArtPath stored keyform writes. */
    public static final String CAPABILITY_ID = EditorArtPathAuthoringSelectorContract.CAPABILITY_ID;

    /** Exact-version selectors required for ArtPath stored keyform control-point and draw-order writes. */
    public static final Set<String> REQUIRED_ALIASES = Set.of(
            "cubism.editor-model.art-mesh-source.guid",
            "cubism.editor-model.art-path-source.keyforms",
            "cubism.editor-model.art-path-form.set-positions",
            "cubism.editor-model.art-path-point.create",
            "cubism.editor-model.art-path-point.curve-position",
            "cubism.editor-model.art-path-point.set-width",
            "cubism.editor-model.art-path-point.set-opacity",
            "cubism.editor-model.art-path-point.color",
            "cubism.editor-model.art-path-point.set-corner",
            "cubism.editor-model.spline-curve-point.set-point",
            "cubism.editor-model.vector.create",
            "cubism.editor-model.float-color.set-red",
            "cubism.editor-model.float-color.set-green",
            "cubism.editor-model.float-color.set-blue",
            "cubism.editor-model.float-color.set-alpha",
            "cubism.editor-model.c-array-list.create",
            "cubism.editor-model.c-array-list.add",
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

    /** Opacity is an additive extension; geometry-only writers retain their admission. */
    public static final Set<String> OPACITY_REQUIRED_ALIASES;

    /** Multiply/screen colors are an additive extension; geometry and opacity writers retain their admission. */
    public static final Set<String> COLOR_REQUIRED_ALIASES;

    static {
        final HashSet<String> aliases = new HashSet<>(REQUIRED_ALIASES);
        aliases.add("cubism.editor-model.drawable-form.opacity");
        aliases.add("cubism.editor-model.drawable-form.set-opacity");
        OPACITY_REQUIRED_ALIASES = Set.copyOf(aliases);

        final HashSet<String> colorAliases = new HashSet<>(REQUIRED_ALIASES);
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

    private EditorArtPathKeyformSelectorContract() {}
}
