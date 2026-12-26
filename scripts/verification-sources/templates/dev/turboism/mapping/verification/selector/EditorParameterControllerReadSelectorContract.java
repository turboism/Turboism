package dev.turboism.mapping.verification.selector;

import java.util.Set;

/**
 * Exact additive selector contract for Cubism 5.2+ Animation Parameter Controller reads and
 * headless {@code .paramctrl3.json} export across Cubism 5.2.00 through 5.3.05.
 */
public final class EditorParameterControllerReadSelectorContract {

    /** Cubism Editor version for the primary reference verification record. */
    public static final String CUBISM_VERSION = "${record:cubism-5.3.02-editor-model.json:cubismVersion}";

    /** Adapter slice identifier owning the Parameter Controller read verification record. */
    public static final String ADAPTER_SLICE_ID = "${record:cubism-5.2.03-editor-model.json:adapterSliceId}";

    /** Capability identifier required to authorize Parameter Controller reads. */
    public static final String CAPABILITY_ID = "cubism.editor-model.parameter-controller.read";

    /** Verified selector aliases required by {@link #CAPABILITY_ID}. */
    public static final Set<String> REQUIRED_ALIASES = Set.of(
            "cubism.editor-model.app-controller.instance",
            "cubism.editor-model.app-controller.current-document",
            "cubism.editor-model.app-controller.current-project",
            "cubism.editor-model.project.class",
            "cubism.editor-model.project.children",
            "cubism.editor-model.animation-file-content.class",
            "cubism.editor-model.animation-file-content.animation",
            "cubism.editor-model.animation.scenes",
            "cubism.editor-model.scene-source.scene-name",
            "cubism.editor-model.scene-source.root-track",
            "cubism.editor-model.track-group.class",
            "cubism.editor-model.track-group.children",
            "cubism.editor-model.track-model.class",
            "cubism.editor-model.track-model.model",
            "cubism.editor-model.track-model.resource-ref",
            "cubism.editor-model.resource-file.src-file",
            "cubism.editor-model.file-content.file",
            "cubism.editor-model.model-source.guid",
            "cubism.editor-model.guid.value",
            "cubism.editor-model.id.value",
            "cubism.editor-model.effect.attrs",
            "cubism.editor-model.attr.id",
            "cubism.editor-model.attr.value",
            "cubism.editor-model.param-ctrl-track-source.class",
            "cubism.editor-model.param-ctrl-track-source.group-set",
            "cubism.editor-model.param-ctrl-track-source.group-effect",
            "cubism.editor-model.param-ctrl-group-set.class",
            "cubism.editor-model.param-ctrl-group-set.markers",
            "cubism.editor-model.param-ctrl-marker.class",
            "cubism.editor-model.param-ctrl-marker.guid",
            "cubism.editor-model.param-ctrl-marker.name",
            "cubism.editor-model.param-ctrl-marker.stand-alone",
            "cubism.editor-model.param-ctrl-marker.control-param-ids",
            "cubism.editor-model.param-ctrl-marker.point-guids",
            "cubism.editor-model.param-ctrl-marker.target-assessor",
            "cubism.editor-model.param-ctrl-single-marker.class",
            "cubism.editor-model.param-ctrl-line-marker.class",
            "cubism.editor-model.param-ctrl-single-assessor.class",
            "cubism.editor-model.param-ctrl-direction-assessor.class",
            "cubism.editor-model.param-ctrl-aim-assessor.class",
            "cubism.editor-model.param-ctrl-aim-assessor.enable-pre-start-contact",
            "cubism.editor-model.param-ctrl-aim-assessor.enable-post-end-contact",
            "cubism.editor-model.param-ctrl-area-assessor.class",
            "cubism.editor-model.param-ctrl-area-assessor.enable-pre-start-contact",
            "cubism.editor-model.param-ctrl-area-assessor.enable-post-end-contact",
            "cubism.editor-model.param-ctrl-target-assessor.target-marker-guid",
            "cubism.editor-model.param-ctrl-target-assessor.target-track-guid",
            "cubism.editor-model.param-ctrl-marker.point-color",
            "cubism.editor-model.float-color.red",
            "cubism.editor-model.float-color.green",
            "cubism.editor-model.float-color.blue",
            "cubism.editor-model.float-color.alpha",
            "cubism.editor-model.track-source.guid",
            "cubism.editor-model.param-ctrl-json-serializer.create",
            "cubism.editor-model.param-ctrl-json-serializer.export",
            "cubism.editor-model.scene-source.param-ctrl-calc-order-set",
            "cubism.editor-model.param-ctrl-calc-order-set.list",
            "cubism.editor-model.param-ctrl-calc-order-set.refresh",
            "cubism.editor-model.param-ctrl-calc-group-info.track-guid",
            "cubism.editor-model.param-ctrl-calc-group-info.enabled",
            "cubism.editor-model.param-ctrl-calc-group-info.group-from-scene",
            "cubism.editor-model.param-ctrl-group.head-guid",
            "cubism.editor-model.param-ctrl-group.markers",
            "cubism.editor-model.param-ctrl-group-set.point-list",
            "cubism.editor-model.param-ctrl-point.guid",
            "cubism.editor-model.param-ctrl-point.can-use-effector",
            "cubism.editor-model.art-mesh-param-ctrl-point.class",
            "cubism.editor-model.art-mesh-param-ctrl-point.owner-art-mesh-id",
            "cubism.editor-model.art-mesh-param-ctrl-point.triangle",
            "cubism.editor-model.art-mesh-param-ctrl-point.recovery-point",
            "cubism.editor-model.instant-drag-edit-point.class",
            "cubism.editor-model.instant-drag-edit-point.canvas-pos",
            "cubism.editor-model.point-in-triangle.pt-index-1",
            "cubism.editor-model.point-in-triangle.weight-1",
            "cubism.editor-model.point-in-triangle.pt-index-2",
            "cubism.editor-model.point-in-triangle.weight-2",
            "cubism.editor-model.point-in-triangle.pt-index-3",
            "cubism.editor-model.point-in-triangle.weight-3",
            "cubism.editor-model.vector2.x",
            "cubism.editor-model.vector2.y");

    private EditorParameterControllerReadSelectorContract() {}
}
