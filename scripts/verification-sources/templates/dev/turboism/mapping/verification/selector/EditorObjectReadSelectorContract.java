package dev.turboism.mapping.verification.selector;

import java.util.Set;

/** Exact additive selector contract for Editor ArtMesh, Warp, and Rotation reads. */
public final class EditorObjectReadSelectorContract {

    /** Adapter slice identifier for this verification contract. */
    public static final String ADAPTER_SLICE_ID = "${record:cubism-5.2.03-editor-model.json:adapterSliceId}";
    /** Capability identifier governed by this verification contract. */
    public static final String CAPABILITY_ID = "cubism.editor-model.objects.read";
    /** Capability identifier constant {@code STATISTICS_CAPABILITY_ID}. */
    public static final String STATISTICS_CAPABILITY_ID = "cubism.editor-model.statistics.read";
    /** Selector alias set {@code STATISTICS_ALIASES}. */
    public static final Set<String> STATISTICS_ALIASES =
            Set.of("cubism.editor-model.art-mesh-source.texture", "cubism.editor-model.texture.guid");
    /** Selector alias set {@code OFFSCREEN_STATISTICS_ALIASES}. */
    public static final Set<String> OFFSCREEN_STATISTICS_ALIASES =
            Set.of("cubism.editor-model.part-source.use-offscreen");

    /** Capability identifier constant {@code TEXTURE_PIXELS_CAPABILITY_ID}. */
    public static final String TEXTURE_PIXELS_CAPABILITY_ID = "cubism.editor-model.texture-pixels.read";

    /**
     * Exact aliases required to determine whether an ArtMesh is bound to
     * {@code CModelImageGuid.EMPTY_MODEL_IMAGE} (a Hit-Test ArtMesh).
     */
    public static final Set<String> HIT_TEST_READ_ALIASES = Set.of(
            "cubism.editor-model.art-mesh-source.texture-input-extension",
            "cubism.editor-model.texture-input-extension.class",
            "cubism.editor-model.texture-input-extension.current-input",
            "cubism.editor-model.texture-input-model-image.class",
            "cubism.editor-model.texture-input-model-image.model-image-guid",
            "cubism.editor-model.model-image-guid.empty",
            "cubism.editor-model.guid.value");

    /**
     * ArtMesh texture-pixel read chain: the drawable's current texture input (the model image
     * when the project has no atlas, the atlas tile otherwise) to its cached image and ARGB
     * raster. Mesh uvs are normalized over that cached-image canvas.
     */
    public static final Set<String> TEXTURE_PIXELS_ALIASES = Set.of(
            "cubism.editor-model.art-mesh-source.texture-input-extension",
            "cubism.editor-model.texture-input-extension.current-texture-input-data",
            "cubism.editor-model.texture-input.cached-image",
            "cubism.editor-model.cached-image-param.companion",
            "cubism.editor-model.cached-image-param.default",
            "cubism.editor-model.cached-image.size",
            "cubism.editor-model.cached-image.resource",
            "cubism.editor-model.csize.width",
            "cubism.editor-model.csize.height",
            "cubism.editor-model.image-resource.image",
            "cubism.editor-model.cached-image.raw01-to-cached01",
            "cubism.editor-model.caffine.matrix",
            "cubism.editor-model.writable-image.width",
            "cubism.editor-model.writable-image.height",
            "cubism.editor-model.writable-image.int-buffer",
            "cubism.editor-model.writable-image.jbuffered");

    /** Selector aliases required by this verification contract. */
    public static final Set<String> REQUIRED_ALIASES = Set.of(
            "cubism.editor-model.app-controller.instance",
            "cubism.editor-model.app-controller.current-document",
            "cubism.editor-model.modeling-document.model-source",
            "cubism.editor-model.model-source.guid",
            "cubism.editor-model.model-source.current-instance",
            "cubism.editor-model.guid.value",
            "cubism.editor-model.id.value",
            "cubism.editor-model.part-id.value",
            "cubism.editor-model.model-source.parts",
            "cubism.editor-model.part-source.class",
            "cubism.editor-model.part-source.id",
            "cubism.editor-model.part-source.parent",
            "cubism.editor-model.model.parameter-set",
            "cubism.editor-model.parameter-set.parameters",
            "cubism.editor-model.parameter.class",
            "cubism.editor-model.parameter.id",
            "cubism.editor-model.model-source.all-art-meshes",
            "cubism.editor-model.model.all-art-meshes",
            "cubism.editor-model.art-mesh-source.class",
            "cubism.editor-model.art-mesh.class",
            "cubism.editor-model.parameter-controllable-source.id",
            "cubism.editor-model.parameter-controllable-source.local-name",
            "cubism.editor-model.parameter-controllable-source.visible",
            "cubism.editor-model.parameter-controllable-source.locked",
            "cubism.editor-model.parameter-controllable-source.visible-in-hierarchy",
            "cubism.editor-model.parameter-controllable-source.locked-in-hierarchy",
            "cubism.editor-model.parameter-controllable-source.target-deformer-source",
            "cubism.editor-model.art-mesh.source",
            "cubism.editor-model.art-mesh.current-keyform",
            "cubism.editor-model.drawable-form.opacity",
            "cubism.editor-model.drawable-form.draw-order",
            "cubism.editor-model.art-mesh-form.positions",
            "cubism.editor-model.art-mesh-source.guid",
            "cubism.editor-model.art-mesh-source.clip-guid-list",
            "cubism.editor-model.art-mesh-source.positions",
            "cubism.editor-model.art-mesh-source.uvs",
            "cubism.editor-model.art-mesh-source.indices",
            "cubism.editor-model.art-mesh-source.culling",
            "cubism.editor-model.art-mesh-source.user-data",
            "cubism.editor-model.art-mesh-source.inverted-mask",
            "cubism.editor-model.model-source.all-deformers",
            "cubism.editor-model.model.all-deformers",
            "cubism.editor-model.warp-source.class",
            "cubism.editor-model.warp.class",
            "cubism.editor-model.rotation-source.class",
            "cubism.editor-model.rotation.class",
            "cubism.editor-model.deformer.source",
            "cubism.editor-model.deformer.current-keyform",
            "cubism.editor-model.deformer-form.opacity",
            "cubism.editor-model.warp-source.row",
            "cubism.editor-model.warp-source.col",
            "cubism.editor-model.warp-source.quad-transform",
            "cubism.editor-model.warp-form.positions",
            "cubism.editor-model.rotation-source.base-angle",
            "cubism.editor-model.rotation-form.angle",
            "cubism.editor-model.rotation-form.origin-x",
            "cubism.editor-model.rotation-form.origin-y",
            "cubism.editor-model.rotation-form.scale",
            "cubism.editor-model.rotation-form.reflect-x",
            "cubism.editor-model.rotation-form.reflect-y",
            "cubism.editor-model.model-source.all-glues",
            "cubism.editor-model.glue-source.class",
            "cubism.editor-model.glue-source.target-art-mesh-a",
            "cubism.editor-model.glue-source.target-art-mesh-b");

    private EditorObjectReadSelectorContract() {}
}
