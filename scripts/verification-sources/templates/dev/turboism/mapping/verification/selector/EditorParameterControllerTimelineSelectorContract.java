package dev.turboism.mapping.verification.selector;

import java.util.Set;

/**
 * Exact additive selector contract for Cubism 5.2+ Animation Scene/Track Parameter Controller
 * provider enumeration and {@code CMvEffect_ParamCtrlGroups} timeline effect projection across
 * Cubism 5.2.00 through 5.3.05.
 */
public final class EditorParameterControllerTimelineSelectorContract {

    /** Adapter slice identifier owning the Parameter Controller timeline verification record. */
    public static final String ADAPTER_SLICE_ID = "${record:cubism-5.2.03-editor-model.json:adapterSliceId}";

    /** Capability identifier required to authorize Parameter Controller timeline projection. */
    public static final String CAPABILITY_ID = "cubism.editor-model.parameter-controller.timeline";

    /** Verified selector aliases required by {@link #CAPABILITY_ID}. */
    public static final Set<String> REQUIRED_ALIASES = Set.of(
            "cubism.editor-model.param-ctrl-track-provider.class",
            "cubism.editor-model.param-ctrl-track-provider.all-tracks",
            "cubism.editor-model.param-ctrl-track-provider.track-by-guid",
            "cubism.editor-model.param-ctrl-group-set.groups",
            "cubism.editor-model.param-ctrl-group-effect.class",
            "cubism.editor-model.param-ctrl-group-effect.name",
            "cubism.editor-model.param-ctrl-group-effect.group-list",
            "cubism.editor-model.param-ctrl-group-effect.move-marker-attr",
            "cubism.editor-model.param-ctrl-group-effect.blend-attr-id-prefix",
            "cubism.editor-model.mv-param-ctrl-group.class",
            "cubism.editor-model.mv-param-ctrl-group.head-guid",
            "cubism.editor-model.mv-param-ctrl-group.expanded");

    private EditorParameterControllerTimelineSelectorContract() {}
}
