package dev.turboism.mapping.verification.selector;

import java.util.Set;

/**
 * Exact additive selector contract for non-dialog Editor Apply 3D Rotation
 * ({@code CRotate3DExtension}) authoring writes across Cubism 5.1.00 through 5.3.05.
 */
public final class EditorRotate3DWriteSelectorContract {

    /** Cubism Editor version for the primary reference verification record. */
    public static final String CUBISM_VERSION = "${record:cubism-5.3.02-editor-model.json:cubismVersion}";

    /** Adapter slice identifier owning the 3D Rotation write verification record. */
    public static final String ADAPTER_SLICE_ID = "${record:cubism-5.2.03-editor-model.json:adapterSliceId}";

    /** Capability identifier required to authorize native 3D Rotation writes. */
    public static final String CAPABILITY_ID = "cubism.editor-model.rotate-3d.write";

    /** Verified selector aliases required by {@link #CAPABILITY_ID}. */
    public static final Set<String> REQUIRED_ALIASES = Set.of(
            "cubism.editor-model.app-controller.instance",
            "cubism.editor-model.app-controller.current-document",
            "cubism.editor-model.modeling-document.class",
            "cubism.editor-model.modeling-document.last-active-view",
            "cubism.editor-model.view.complete-pack",
            "cubism.editor-model.model-source.all-deformers",
            "cubism.editor-model.model-source.all-art-meshes",
            "cubism.editor-model.model-source.all-art-paths",
            "cubism.editor-model.model-source.update-instances",
            "cubism.editor-model.model.parameter-set",
            "cubism.editor-model.parameter-set.parameters",
            "cubism.editor-model.parameter.class",
            "cubism.editor-model.parameter.source",
            "cubism.editor-model.parameter.id",
            "cubism.editor-model.parameter-source.guid",
            "cubism.editor-model.parameter-controllable-source.id",
            "cubism.editor-model.parameter-controllable-source.extensions",
            "cubism.editor-model.parameter-controllable-source.add-extension",
            "cubism.editor-model.parameter-controllable-source.remove-extension",
            "cubism.editor-model.parameter-controllable-source.handler",
            "cubism.editor-model.parameter-controllable-handler.create-undo-for-keyform-edit",
            "cubism.editor-model.undo-add-remove-extension.create",
            "cubism.editor-model.simple-undo.create",
            "cubism.editor-model.undo.add",
            "cubism.editor-model.undo.add-listener",
            "cubism.editor-model.undo-listener.class",
            "cubism.editor-model.id.value",
            "cubism.editor-model.guid.value",
            "cubism.editor-model.rotate-3d-extension.class",
            "cubism.editor-model.rotate-3d-extension.create",
            "cubism.editor-model.rotate-3d-extension.set-camera-x",
            "cubism.editor-model.rotate-3d-extension.set-camera-y",
            "cubism.editor-model.rotate-3d-extension.set-center-x",
            "cubism.editor-model.rotate-3d-extension.set-center-y",
            "cubism.editor-model.rotate-3d-extension.set-rotation-range-x",
            "cubism.editor-model.rotate-3d-extension.set-rotation-range-y",
            "cubism.editor-model.rotate-3d-extension.set-symmetry-x",
            "cubism.editor-model.rotate-3d-extension.set-symmetry-y",
            "cubism.editor-model.rotate-3d-extension.set-z-offset",
            "cubism.editor-model.rotate-3d-extension.set-perspective",
            "cubism.editor-model.rotate-3d-extension.set-rotation-method",
            "cubism.editor-model.rotate-3d-extension.set-mapped-parameter-guid-0",
            "cubism.editor-model.rotate-3d-extension.set-mapped-parameter-guid-1",
            "cubism.editor-model.rotate-3d-extension.set-depth-estimation-enabled",
            "cubism.editor-model.rotate-3d-extension.set-keyform-filter-kind",
            "cubism.editor-model.rotate-3d-extension.update-keyforms",
            "cubism.editor-model.rotate-3d-extension.reset-depth-buffer",
            "cubism.editor-model.rotate-3d-method.xy-order",
            "cubism.editor-model.rotate-3d-method.yx-order",
            "cubism.editor-model.rotate-3d-method.arbitrary-axis",
            "cubism.editor-model.rotate-3d-keyform-filter.all-keyforms",
            "cubism.editor-model.rotate-3d-keyform-filter.x-direction",
            "cubism.editor-model.rotate-3d-keyform-filter.y-direction",
            "cubism.editor-model.rotate-3d-keyform-filter.corners");

    private EditorRotate3DWriteSelectorContract() {}
}
