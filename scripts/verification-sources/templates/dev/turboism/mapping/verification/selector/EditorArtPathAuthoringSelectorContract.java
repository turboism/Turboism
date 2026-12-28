package dev.turboism.mapping.verification.selector;

import java.util.Set;

/**
 * Exact additive selector contract for Cubism 5.0–5.3 native ArtPath authoring:
 * control-point geometry projection/replacement, brush and curve-type settings,
 * closed-loop state, clipping masks, and ArtPath creation.
 */
public final class EditorArtPathAuthoringSelectorContract {

    /** Adapter slice identifier owning the editor-model ArtPath authoring selectors. */
    public static final String ADAPTER_SLICE_ID = "${record:cubism-5.2.03-editor-model.json:adapterSliceId}";

    /** Capability identifier required for ArtPath authoring writes and creation. */
    public static final String CAPABILITY_ID = "cubism.editor-model.art-path.authoring.write";

    /** Exact-version selectors required to project full control-point and clipping metadata. */
    public static final Set<String> POINT_READ_ALIASES = Set.of(
            "cubism.editor-model.art-path-source.closed",
            "cubism.editor-model.art-path-source.div-num",
            "cubism.editor-model.art-path-source.line-alignment",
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
            "cubism.editor-model.art-mesh-source.clip-guid-list",
            "cubism.editor-model.art-mesh-source.inverted-mask");

    /** Exact-version selectors required for ArtPath authoring writes and creation. */
    public static final Set<String> REQUIRED_ALIASES = Set.of(
            "cubism.editor-model.art-path-source.create",
            "cubism.editor-model.art-path-source.keyforms",
            "cubism.editor-model.art-path-source.set-brush-guid",
            "cubism.editor-model.art-path-source.set-line-algorithm",
            "cubism.editor-model.art-path-source.line-alignment",
            "cubism.editor-model.art-path-source.set-line-alignment",
            "cubism.editor-model.art-path-source.div-num",
            "cubism.editor-model.art-path-source.set-div-num",
            "cubism.editor-model.art-path-source.closed",
            "cubism.editor-model.art-path-source.set-closed",
            "cubism.editor-model.art-path-brush-guid.create",
            "cubism.editor-model.art-path-line-algorithm.value-of",
            "cubism.editor-model.art-path-line-alignment.value-of",
            "cubism.editor-model.art-path-form.create",
            "cubism.editor-model.art-path-form.set-positions",
            "cubism.editor-model.art-path-point.create",
            "cubism.editor-model.art-path-point.id",
            "cubism.editor-model.art-path-point.curve-position",
            "cubism.editor-model.art-path-point.width",
            "cubism.editor-model.art-path-point.set-width",
            "cubism.editor-model.art-path-point.opacity",
            "cubism.editor-model.art-path-point.set-opacity",
            "cubism.editor-model.art-path-point.color",
            "cubism.editor-model.art-path-point.corner",
            "cubism.editor-model.art-path-point.set-corner",
            "cubism.editor-model.spline-curve-point.point",
            "cubism.editor-model.spline-curve-point.set-point",
            "cubism.editor-model.vector.create",
            "cubism.editor-model.vector.x",
            "cubism.editor-model.vector.y",
            "cubism.editor-model.float-color.red",
            "cubism.editor-model.float-color.green",
            "cubism.editor-model.float-color.blue",
            "cubism.editor-model.float-color.alpha",
            "cubism.editor-model.float-color.set-red",
            "cubism.editor-model.float-color.set-green",
            "cubism.editor-model.float-color.set-blue",
            "cubism.editor-model.float-color.set-alpha",
            "cubism.editor-model.c-array-list.create",
            "cubism.editor-model.c-array-list.add",
            "cubism.editor-model.art-mesh-source.guid",
            "cubism.editor-model.art-mesh-source.clip-guid-list",
            "cubism.editor-model.art-mesh-source.set-clip-guid-list",
            "cubism.editor-model.art-mesh-source.inverted-mask",
            "cubism.editor-model.art-mesh-source.set-invert-clipping-mask");

    private EditorArtPathAuthoringSelectorContract() {}
}
