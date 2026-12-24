package dev.turboism.mapping.verification.selector;

import java.util.Set;

/**
 * Exact additive selector contract for Cubism 5.2+ Animation Parameter Controller authoring writes
 * and headless {@code .paramctrl3.json} import across Cubism 5.2.00 through 5.3.05.
 */
public final class EditorParameterControllerWriteSelectorContract {

    /** Cubism Editor version for the primary reference verification record. */
    public static final String CUBISM_VERSION = "${record:cubism-5.3.02-editor-model.json:cubismVersion}";

    /** Adapter slice identifier owning the Parameter Controller write verification record. */
    public static final String ADAPTER_SLICE_ID = "${record:cubism-5.2.03-editor-model.json:adapterSliceId}";

    /** Capability identifier required to authorize Parameter Controller writes. */
    public static final String CAPABILITY_ID = "cubism.editor-model.parameter-controller.write";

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
        "cubism.editor-model.parameter-id.create",
        "cubism.editor-model.simple-undo.create",
        "cubism.editor-model.undo.add",
        "cubism.editor-model.effect.attrs",
        "cubism.editor-model.attr.id",
        "cubism.editor-model.attr.set-value-auto",
        "cubism.editor-model.param-ctrl-track-source.class",
        "cubism.editor-model.param-ctrl-track-source.group-set",
        "cubism.editor-model.param-ctrl-track-source.group-effect",
        "cubism.editor-model.param-ctrl-track-source.or-add-group-effect",
        "cubism.editor-model.param-ctrl-group-set.class",
        "cubism.editor-model.param-ctrl-group-set.markers",
        "cubism.editor-model.param-ctrl-group-set.add-marker",
        "cubism.editor-model.param-ctrl-group-set.remove-marker",
        "cubism.editor-model.param-ctrl-marker.class",
        "cubism.editor-model.param-ctrl-marker.guid",
        "cubism.editor-model.param-ctrl-marker.set-name",
        "cubism.editor-model.param-ctrl-marker.set-stand-alone",
        "cubism.editor-model.param-ctrl-marker.control-param-ids",
        "cubism.editor-model.param-ctrl-marker.add-or-remove-control-param",
        "cubism.editor-model.param-ctrl-marker.set-target-assessor",
        "cubism.editor-model.param-ctrl-single-marker.class",
        "cubism.editor-model.param-ctrl-single-marker.create",
        "cubism.editor-model.param-ctrl-line-marker.class",
        "cubism.editor-model.param-ctrl-line-marker.create",
        "cubism.editor-model.param-ctrl-single-assessor.create",
        "cubism.editor-model.param-ctrl-direction-assessor.create",
        "cubism.editor-model.param-ctrl-json-serializer.companion",
        "cubism.editor-model.param-ctrl-json-serializer.import",
        "cubism.editor-model.c-array-list.create",
        "cubism.editor-model.param-ctrl-group-set.point",
        "cubism.editor-model.param-ctrl-marker.track-guid",
        "cubism.editor-model.param-ctrl-single-marker.point-guid",
        "cubism.editor-model.param-ctrl-single-marker.create-with-point",
        "cubism.editor-model.param-ctrl-line-marker.start-point-guid",
        "cubism.editor-model.param-ctrl-line-marker.end-point-guid",
        "cubism.editor-model.param-ctrl-line-marker.create-with-points",
        "cubism.editor-model.param-ctrl-group-effect.add-marker-attrs",
        "cubism.editor-model.param-ctrl-group-effect.remove-marker-attrs",
        "cubism.editor-model.scene-source.param-ctrl-calc-order-set",
        "cubism.editor-model.param-ctrl-calc-order-set.list",
        "cubism.editor-model.param-ctrl-calc-order-set.set-list",
        "cubism.editor-model.param-ctrl-calc-order-set.refresh",
        "cubism.editor-model.param-ctrl-calc-order-set.undo",
        "cubism.editor-model.param-ctrl-calc-group-info.track-guid",
        "cubism.editor-model.param-ctrl-calc-group-info.enabled",
        "cubism.editor-model.param-ctrl-calc-group-info.set-enabled",
        "cubism.editor-model.param-ctrl-calc-group-info.group-from-scene",
        "cubism.editor-model.param-ctrl-group.head-guid",
        "cubism.editor-model.param-ctrl-group.markers",
        "cubism.editor-model.param-ctrl-bake-utils.instance",
        "cubism.editor-model.param-ctrl-bake-utils.bake-groups",
        "cubism.editor-model.param-ctrl-bake-utils.preview-bake"
    );

    private EditorParameterControllerWriteSelectorContract() {
    }
}
