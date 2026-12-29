package dev.turboism.mapping.verification.selector;

import dev.turboism.internal.ReviewedVersions;
import java.util.Set;

/** Additive parameter interpolation authoring contract across ArtMesh, WarpDeformer, and RotationDeformer. */
public final class EditorParameterInterpolationSelectorContract {
    /** Read capability identifier for inspecting parameter interpolation settings. */
    public static final String READ_CAPABILITY_ID = "cubism.editor-model.art-mesh.parameter-interpolation.read";

    /** Capability identifier governed by this verification contract. */
    public static final String CAPABILITY_ID = "cubism.editor-model.art-mesh.parameter-interpolation.write";
    /** Adapter slice identifier for this verification contract. */
    public static final String ADAPTER_SLICE_ID = EditorObjectReadSelectorContract.ADAPTER_SLICE_ID;

    /**
     * Reviewed generations whose Editor-model verification record admits
     * {@link #CAPABILITY_ID} and {@link #READ_CAPABILITY_ID}.
     *
     * <p>Every alias below verifies structurally on all reviewed artifacts
     * with the same owners, members and descriptors; the capabilities are admitted
     * on all reviewed 5.0.x, 5.1.x, 5.2.x, and 5.3.x generations.</p>
     */
    public static final Set<String> SUPPORTED_CUBISM_VERSIONS = ReviewedVersions.since("5.0.00");
    /** Minimum selector aliases required to read parameter interpolation settings. */
    public static final Set<String> READ_REQUIRED_ALIASES = Set.of(
            "cubism.editor-model.parameter-controllable.keyform-grid",
            "cubism.editor-model.keyform-grid.find-binding",
            "cubism.editor-model.keyform-binding.extended-type",
            "cubism.editor-model.keyform-binding.insert-count",
            "cubism.editor-model.keyform-binding.extended-scale",
            "cubism.editor-model.extended-type.linear",
            "cubism.editor-model.extended-type.ellipse",
            "cubism.editor-model.extended-type.sns-curve");

    /** Selector aliases required by this verification contract. */
    public static final Set<String> REQUIRED_ALIASES = Set.of(
            "cubism.editor-model.keyform-binding.extended-type",
            "cubism.editor-model.keyform-binding.set-extended-type",
            "cubism.editor-model.keyform-binding.insert-count",
            "cubism.editor-model.keyform-binding.set-insert-count",
            "cubism.editor-model.keyform-binding.extended-scale",
            "cubism.editor-model.keyform-binding.legacy-type",
            "cubism.editor-model.keyform-binding.illegal-extended",
            "cubism.editor-model.keyform-binding.set-extended-scale",
            "cubism.editor-model.extended-type.linear",
            "cubism.editor-model.extended-type.ellipse",
            "cubism.editor-model.extended-type.sns-curve",
            "cubism.editor-model.extended-interpolation.class",
            "cubism.editor-model.extended-interpolation.create",
            "cubism.editor-model.extended-interpolation.owner",
            "cubism.editor-model.extended-interpolation.enabled",
            "cubism.editor-model.extended-interpolation.grid",
            "cubism.editor-model.extended-interpolation.forms",
            "cubism.editor-model.extended-interpolation.setup-forms",
            "cubism.editor-model.extended-interpolation.update-forms",
            "cubism.editor-model.parameter-controllable-source.extensions",
            "cubism.editor-model.keyform-grid.find-binding",
            "cubism.editor-model.keyform-grid.bindings",
            "cubism.editor-model.keyform-grid.rows",
            "cubism.editor-model.keyform-grid-row.guid",
            "cubism.editor-history.semantic.keyform-on-grid.access-key",
            "cubism.editor-history.semantic.keyform-access-key.coordinates",
            "cubism.editor-history.semantic.key-on-parameter.binding",
            "cubism.editor-history.semantic.key-on-parameter.value",
            "cubism.editor-model.drawable-form.opacity",
            "cubism.editor-model.undo.execute-undo",
            "cubism.editor-model.undo-add-remove-extension.create",
            "cubism.editor-model.group-undo.create",
            "cubism.texture-atlas.group-undo.add",
            "cubism.texture-atlas.undo.force-redo");

    /** Morph-target cache aliases verified for objects carrying BlendShape morph targets. */
    public static final Set<String> MORPH_CACHE_ALIASES = Set.of(
            "cubism.editor-model.parameter-controllable-source.extended-morph-set",
            "cubism.editor-model.parameter-controllable.morph-target-set",
            "cubism.editor-model.morph-target-set.morph-targets",
            "cubism.editor-model.morph-target.parameter-guid",
            "cubism.editor-model.morph-target.keyform-guid",
            "cubism.editor-model.morph-target.key-value",
            "cubism.editor-model.extended-interpolation.morph-set",
            "cubism.editor-model.extended-interpolation.morph-forms",
            "cubism.editor-model.extended-morph-set.class",
            "cubism.editor-model.extended-morph-set.enabled",
            "cubism.editor-model.extended-morph-set.needs-setup",
            "cubism.editor-model.extended-morph-set.contains-illegal",
            "cubism.editor-model.extended-morph-set.setting",
            "cubism.editor-model.extended-morph-set.set-setting",
            "cubism.editor-model.extended-morph-set.remove-setting",
            "cubism.editor-model.extended-morph-set.extended-keys",
            "cubism.editor-model.extended-morph-set.bake",
            "cubism.editor-model.extended-morph-setting.class",
            "cubism.editor-model.extended-morph-setting.type",
            "cubism.editor-model.extended-morph-setting.insert-count",
            "cubism.editor-model.extended-morph-setting.scale",
            "cubism.editor-model.extended-morph-setting.illegal",
            "cubism.editor-model.simple-undo.create");

    /** Target-specific aliases required to inspect and write ArtMesh extended interpolation. */
    public static final Set<String> ART_MESH_REQUIRED_ALIASES = Set.of(
            "cubism.editor-model.art-mesh-source.keyforms",
            "cubism.editor-model.art-mesh-form.positions",
            "cubism.editor-model.drawable-form.draw-order",
            "cubism.editor-model.drawable-form.opacity",
            "cubism.editor-model.complete-pack.update-part-palette");

    /** Target-specific aliases required to inspect and write WarpDeformer extended interpolation. */
    public static final Set<String> WARP_REQUIRED_ALIASES = Set.of(
            "cubism.editor-model.warp-source.keyforms",
            "cubism.editor-model.warp-form.positions",
            "cubism.editor-model.deformer-form.opacity",
            "cubism.editor-model.complete-pack.update-deformer-palette");

    /** Target-specific aliases required to inspect and write RotationDeformer extended interpolation. */
    public static final Set<String> ROTATION_REQUIRED_ALIASES = Set.of(
            "cubism.editor-model.rotation-source.keyforms",
            "cubism.editor-model.rotation-form.angle",
            "cubism.editor-model.rotation-form.origin-x",
            "cubism.editor-model.rotation-form.origin-y",
            "cubism.editor-model.rotation-form.scale",
            "cubism.editor-model.rotation-form.reflect-x",
            "cubism.editor-model.rotation-form.reflect-y",
            "cubism.editor-model.deformer-form.opacity",
            "cubism.editor-model.complete-pack.update-deformer-palette");

    /** Capability identifier required for ArtPath extended interpolation writes on Cubism 5.0+. */
    public static final String ART_PATH_CAPABILITY_ID = "cubism.editor-model.art-path.parameter-interpolation.write";

    /** Target-specific aliases required to inspect and write ArtPath extended interpolation. */
    public static final Set<String> ART_PATH_REQUIRED_ALIASES = Set.of(
            "cubism.editor-model.art-path-source.keyforms",
            "cubism.editor-model.art-path-form.positions",
            "cubism.editor-model.drawable-form.draw-order",
            "cubism.editor-model.drawable-form.opacity",
            "cubism.editor-model.complete-pack.update-part-palette");

    private EditorParameterInterpolationSelectorContract() {}
}
