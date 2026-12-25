package dev.turboism.mapping.verification.selector;

import java.util.Set;

/**
 * Exact-version Cubism 5.0+ read selectors required for one detached ArtPath stored-authoring
 * snapshot observation.
 */
public final class EditorArtPathAuthoringReadSelectorContract {

    /** Adapter slice identifier owning the editor-model ArtPath authoring read selectors. */
    public static final String ADAPTER_SLICE_ID = EditorObjectReadSelectorContract.ADAPTER_SLICE_ID;

    /** Capability identifiers required for detached ArtPath stored-authoring reads. */
    public static final Set<String> CAPABILITY_IDS = Set.of(
            "cubism.editor-model.objects.read",
            "cubism.editor-model.parameter-bindings.read",
            "cubism.editor-model.morph-target.read",
            "cubism.editor-model.read",
            "cubism.editor-history.semantic-read",
            EditorArtPathSelectorContract.CAPABILITY_ID);

    /** Exact-version selectors required to decode all stored ArtPath keyforms and grid rows. */
    public static final Set<String> REQUIRED_ALIASES = Set.of(
            "cubism.editor-model.art-mesh-source.guid",
            "cubism.editor-model.guid.value",
            "cubism.editor-model.id.value",
            "cubism.editor-model.form-guid.value",
            "cubism.editor-model.art-path-source.keyforms",
            "cubism.editor-model.art-path-source.closed",
            "cubism.editor-model.art-path-source.brush-guid",
            "cubism.editor-model.art-path-source.line-algorithm",
            "cubism.editor-model.art-path-form.class",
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
            "cubism.editor-model.float-color.alpha",
            "cubism.editor-model.drawable-form.draw-order",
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
            "cubism.editor-model.morph-target-set.morph-targets",
            "cubism.editor-model.morph-target.key-value",
            "cubism.editor-model.morph-target.keyform-guid",
            "cubism.editor-model.morph-target.parameter-guid");

    private EditorArtPathAuthoringReadSelectorContract() {}
}
