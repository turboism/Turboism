package dev.turboism.mapping.verification.selector;

import java.util.Set;

/**
 * Exact additive selector contract for Editor Apply 3D Rotation ({@code CRotate3DExtension})
 * evaluation reads across Cubism 5.1.00 through 5.3.05.
 */
public final class EditorRotate3DReadSelectorContract {

    /** Cubism Editor version for the primary reference verification record. */
    public static final String CUBISM_VERSION = "${record:cubism-5.3.02-editor-model.json:cubismVersion}";

    /** Adapter slice identifier owning the 3D Rotation read verification record. */
    public static final String ADAPTER_SLICE_ID = "${record:cubism-5.2.03-editor-model.json:adapterSliceId}";

    /** Capability identifier required to authorize native 3D Rotation reads. */
    public static final String CAPABILITY_ID = "cubism.editor-model.rotate-3d.read";

    /** Verified selector aliases required by {@link #CAPABILITY_ID}. */
    public static final Set<String> REQUIRED_ALIASES = Set.of(
            "cubism.editor-model.model-source.all-deformers",
            "cubism.editor-model.model-source.all-art-meshes",
            "cubism.editor-model.model-source.all-art-paths",
            "cubism.editor-model.warp-source.class",
            "cubism.editor-model.rotation-source.class",
            "cubism.editor-model.art-mesh-source.class",
            "cubism.editor-model.art-path-source.class",
            "cubism.editor-model.parameter-controllable-source.id",
            "cubism.editor-model.parameter-controllable-source.extensions",
            "cubism.editor-model.id.value",
            "cubism.editor-model.guid.value",
            "cubism.editor-model.model.parameter-set",
            "cubism.editor-model.parameter-set.parameters",
            "cubism.editor-model.parameter.class",
            "cubism.editor-model.parameter.source",
            "cubism.editor-model.parameter.id",
            "cubism.editor-model.parameter-source.guid",
            "cubism.editor-model.rotate-3d-extension.class",
            "cubism.editor-model.rotate-3d-extension.camera-x",
            "cubism.editor-model.rotate-3d-extension.camera-y",
            "cubism.editor-model.rotate-3d-extension.center-x",
            "cubism.editor-model.rotate-3d-extension.center-y",
            "cubism.editor-model.rotate-3d-extension.rotation-range-x",
            "cubism.editor-model.rotate-3d-extension.rotation-range-y",
            "cubism.editor-model.rotate-3d-extension.symmetry-x",
            "cubism.editor-model.rotate-3d-extension.symmetry-y",
            "cubism.editor-model.rotate-3d-extension.z-offset",
            "cubism.editor-model.rotate-3d-extension.perspective",
            "cubism.editor-model.rotate-3d-extension.rotation-method",
            "cubism.editor-model.rotate-3d-extension.mapped-parameter-guid-0",
            "cubism.editor-model.rotate-3d-extension.mapped-parameter-guid-1",
            "cubism.editor-model.rotate-3d-extension.depth-estimation-enabled",
            "cubism.editor-model.rotate-3d-extension.keyform-filter-kind",
            "cubism.editor-model.rotate-3d-method.class",
            "cubism.editor-model.rotate-3d-method.xy-order",
            "cubism.editor-model.rotate-3d-method.yx-order",
            "cubism.editor-model.rotate-3d-method.arbitrary-axis",
            "cubism.editor-model.rotate-3d-keyform-filter.class",
            "cubism.editor-model.rotate-3d-keyform-filter.all-keyforms",
            "cubism.editor-model.rotate-3d-keyform-filter.x-direction",
            "cubism.editor-model.rotate-3d-keyform-filter.y-direction",
            "cubism.editor-model.rotate-3d-keyform-filter.corners");

    private EditorRotate3DReadSelectorContract() {}
}
