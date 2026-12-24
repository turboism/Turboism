package dev.turboism.mapping.verification.selector;

import java.util.Set;

/**
 * Exact additive selector contract for the Cubism 5.0–5.3 ArtPath read, Inspector write,
 * and deletion surface ({@code CArtPathSource}, {@code CArtPath}, {@code CArtPathForm},
 * {@code CArtPathPoint}, and {@code CModelSource.getAllArtPaths}).
 */
public final class EditorArtPathSelectorContract {

    /** Adapter slice identifier owning the editor-model ArtPath selectors. */
    public static final String ADAPTER_SLICE_ID = "${record:cubism-5.2.03-editor-model.json:adapterSliceId}";
    /** Capability identifier required for ArtPath Inspector writes and deletion. */
    public static final String CAPABILITY_ID = "cubism.editor-model.art-path-inspector.write";

    /** Exact-version selectors required to read and inspect ArtPath objects. */
    public static final Set<String> READ_ALIASES = Set.of(
        "cubism.editor-model.model-source.all-art-paths",
        "cubism.editor-model.art-path-source.class",
        "cubism.editor-model.art-path-source.brush-guid",
        "cubism.editor-model.art-path-source.line-algorithm",
        "cubism.editor-model.art-path-source.default-key-form",
        "cubism.editor-model.art-path.class",
        "cubism.editor-model.art-path.current-keyform",
        "cubism.editor-model.art-path-form.class",
        "cubism.editor-model.art-path-form.positions",
        "cubism.editor-model.art-path-point.class",
        "cubism.editor-model.model.get-object",
        "cubism.editor-model.parameter-controllable-source.id",
        "cubism.editor-model.parameter-controllable-source.local-name",
        "cubism.editor-model.parameter-controllable-source.visible",
        "cubism.editor-model.parameter-controllable-source.locked",
        "cubism.editor-model.parameter-controllable-source.visible-in-hierarchy",
        "cubism.editor-model.parameter-controllable-source.locked-in-hierarchy",
        "cubism.editor-model.parameter-controllable-source.target-deformer-id",
        "cubism.editor-model.part-source.parent",
        "cubism.editor-model.part-source.id",
        "cubism.editor-model.part-id.value",
        "cubism.editor-model.id.value",
        "cubism.editor-model.guid.value",
        "cubism.editor-model.drawable-form.opacity",
        "cubism.editor-model.drawable-form.draw-order",
        "cubism.editor-model.drawable-form.multiply-color",
        "cubism.editor-model.drawable-form.screen-color",
        "cubism.editor-model.float-color.red",
        "cubism.editor-model.float-color.green",
        "cubism.editor-model.float-color.blue",
        "cubism.editor-model.float-color.alpha",
        "cubism.editor-model.art-path-source.color-composition",
        "cubism.editor-model.art-path-source.user-data"
    );

    /** Exact-version selectors required for ArtPath reads, undoable property writes, and deletion. */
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
        "cubism.editor-model.model-source.parts",
        "cubism.editor-model.model-source.all-deformers",
        "cubism.editor-model.model-source.all-glues",
        "cubism.editor-model.model-source.all-art-meshes",
        "cubism.editor-model.model-source.all-art-paths",
        "cubism.editor-model.model-source.update-instances",
        "cubism.editor-model.model-source.verify",
        "cubism.editor-model.model-source.handler",
        "cubism.editor-model.model-handler.class",
        "cubism.editor-model.model-handler.remove-objects",
        "cubism.editor-model.art-path-source.class",
        "cubism.editor-model.art-path-source.brush-guid",
        "cubism.editor-model.art-path-source.line-algorithm",
        "cubism.editor-model.art-path-source.default-key-form",
        "cubism.editor-model.art-path-source.create-undo-for-basic-settings",
        "cubism.editor-model.art-path-source.color-composition",
        "cubism.editor-model.art-path-source.set-color-composition",
        "cubism.editor-model.art-path-source.user-data",
        "cubism.editor-model.art-path-source.set-user-data",
        "cubism.editor-model.color-composition.values",
        "cubism.editor-model.art-path.class",
        "cubism.editor-model.art-path.current-keyform",
        "cubism.editor-model.art-path-form.class",
        "cubism.editor-model.art-path-form.positions",
        "cubism.editor-model.art-path-point.class",
        "cubism.editor-model.model.get-object",
        "cubism.editor-model.drawable-source.set-id",
        "cubism.editor-model.drawable-id.create",
        "cubism.editor-model.drawable-form.opacity",
        "cubism.editor-model.drawable-form.set-opacity",
        "cubism.editor-model.drawable-form.draw-order",
        "cubism.editor-model.drawable-form.set-draw-order",
        "cubism.editor-model.drawable-form.multiply-color",
        "cubism.editor-model.drawable-form.set-multiply-color",
        "cubism.editor-model.drawable-form.screen-color",
        "cubism.editor-model.drawable-form.set-screen-color",
        "cubism.editor-model.float-color.create",
        "cubism.editor-model.float-color.red",
        "cubism.editor-model.float-color.green",
        "cubism.editor-model.float-color.blue",
        "cubism.editor-model.float-color.alpha",
        "cubism.editor-model.float-color.set-red",
        "cubism.editor-model.float-color.set-green",
        "cubism.editor-model.float-color.set-blue",
        "cubism.editor-model.float-color.set-alpha",
        "cubism.editor-model.parameter-controllable-source.id",
        "cubism.editor-model.parameter-controllable-source.local-name",
        "cubism.editor-model.parameter-controllable-source.set-local-name",
        "cubism.editor-model.parameter-controllable-source.visible",
        "cubism.editor-model.parameter-controllable-source.set-visible",
        "cubism.editor-model.parameter-controllable-source.locked",
        "cubism.editor-model.parameter-controllable-source.set-locked",
        "cubism.editor-model.parameter-controllable-source.visible-in-hierarchy",
        "cubism.editor-model.parameter-controllable-source.locked-in-hierarchy",
        "cubism.editor-model.parameter-controllable-source.target-deformer-id",
        "cubism.editor-model.parameter-controllable-source.handler",
        "cubism.editor-model.parameter-controllable-handler.class",
        "cubism.editor-model.parameter-controllable-handler.create-undo-for-all-edit",
        "cubism.editor-model.part-source.parent",
        "cubism.editor-model.part-source.id",
        "cubism.editor-model.part-id.value",
        "cubism.editor-model.id.value",
        "cubism.editor-model.guid.value",
        "cubism.editor-model.complete-pack.update-part-palette",
        "cubism.editor-model.complete-pack.update-deformer-palette",
        "cubism.editor-model.complete-pack.repaint-canvas"
    );

    private EditorArtPathSelectorContract() {
    }
}
