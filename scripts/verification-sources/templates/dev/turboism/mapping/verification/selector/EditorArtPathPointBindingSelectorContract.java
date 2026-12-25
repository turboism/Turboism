package dev.turboism.mapping.verification.selector;

import java.util.Set;

/**
 * Exact additive selector contract for Cubism 5.0–5.3 ArtPath control-point-to-ArtMesh surface
 * bindings ({@code CArtPathPointToArtMeshExtension}, {@code CArtPathPointToArtMeshExtension_BindingData},
 * {@code CArtPathPointToArtMeshExtensionHandler}, and {@code PointInTriangle}).
 */
public final class EditorArtPathPointBindingSelectorContract {

    /** Adapter slice identifier owning the editor-model ArtPath point-binding selectors. */
    public static final String ADAPTER_SLICE_ID = "${record:cubism-5.2.03-editor-model.json:adapterSliceId}";

    /** Capability identifier required for ArtPath point-binding reads and undoable writes. */
    public static final String CAPABILITY_ID = "cubism.editor-model.art-path.authoring.write";

    /** Exact-version selectors required to read ArtPath control-point surface bindings. */
    public static final Set<String> READ_ALIASES = Set.of(
            "cubism.editor-model.parameter-controllable-source.extensions",
            "cubism.editor-model.parameter-controllable-source.id",
            "cubism.editor-model.id.value",
            "cubism.editor-model.guid.value",
            "cubism.editor-model.model-source.all-art-meshes",
            "cubism.editor-model.art-mesh-source.class",
            "cubism.editor-model.art-mesh-source.guid",
            "cubism.editor-model.art-path-source.default-key-form",
            "cubism.editor-model.art-path-form.positions",
            "cubism.editor-model.art-path-point.class",
            "cubism.editor-model.art-path-point.id",
            "cubism.editor-model.art-path-point-to-art-mesh-extension.class",
            "cubism.editor-model.art-path-point-to-art-mesh-extension.bindings",
            "cubism.editor-model.art-path-point-to-art-mesh-binding-data.class",
            "cubism.editor-model.art-path-point-to-art-mesh-binding-data.guid",
            "cubism.editor-model.art-path-point-to-art-mesh-binding-data.point-in-triangle",
            "cubism.editor-model.art-mesh-point-in-triangle.class",
            "cubism.editor-model.art-mesh-point-in-triangle.pt-index-1",
            "cubism.editor-model.art-mesh-point-in-triangle.weight-1",
            "cubism.editor-model.art-mesh-point-in-triangle.pt-index-2",
            "cubism.editor-model.art-mesh-point-in-triangle.weight-2",
            "cubism.editor-model.art-mesh-point-in-triangle.pt-index-3",
            "cubism.editor-model.art-mesh-point-in-triangle.weight-3");

    /** Exact-version selectors required to read and mutate ArtPath control-point surface bindings. */
    public static final Set<String> REQUIRED_ALIASES = Set.of(
            "cubism.editor-model.parameter-controllable-source.extensions",
            "cubism.editor-model.parameter-controllable-source.add-extension",
            "cubism.editor-model.parameter-controllable-source.id",
            "cubism.editor-model.id.value",
            "cubism.editor-model.guid.value",
            "cubism.editor-model.undo.add",
            "cubism.editor-model.model-source.all-art-meshes",
            "cubism.editor-model.art-mesh-source.class",
            "cubism.editor-model.art-mesh-source.guid",
            "cubism.editor-model.art-mesh-source.positions",
            "cubism.editor-model.art-mesh-source.indices",
            "cubism.editor-model.art-path-source.default-key-form",
            "cubism.editor-model.art-path-form.positions",
            "cubism.editor-model.art-path-point.class",
            "cubism.editor-model.art-path-point.id",
            "cubism.editor-model.art-path-point-to-art-mesh-extension.class",
            "cubism.editor-model.art-path-point-to-art-mesh-extension.create",
            "cubism.editor-model.art-path-point-to-art-mesh-extension.bindings",
            "cubism.editor-model.art-path-point-to-art-mesh-extension.handler",
            "cubism.editor-model.art-path-point-to-art-mesh-extension-handler.create-undo",
            "cubism.editor-model.art-path-point-to-art-mesh-binding-data.class",
            "cubism.editor-model.art-path-point-to-art-mesh-binding-data.create",
            "cubism.editor-model.art-path-point-to-art-mesh-binding-data.guid",
            "cubism.editor-model.art-path-point-to-art-mesh-binding-data.point-in-triangle",
            "cubism.editor-model.art-mesh-point-in-triangle.class",
            "cubism.editor-model.art-mesh-point-in-triangle.create",
            "cubism.editor-model.art-mesh-point-in-triangle.pt-index-1",
            "cubism.editor-model.art-mesh-point-in-triangle.weight-1",
            "cubism.editor-model.art-mesh-point-in-triangle.pt-index-2",
            "cubism.editor-model.art-mesh-point-in-triangle.weight-2",
            "cubism.editor-model.art-mesh-point-in-triangle.pt-index-3",
            "cubism.editor-model.art-mesh-point-in-triangle.weight-3");

    private EditorArtPathPointBindingSelectorContract() {}
}
