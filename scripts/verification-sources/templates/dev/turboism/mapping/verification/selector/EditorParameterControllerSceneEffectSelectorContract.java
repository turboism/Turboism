package dev.turboism.mapping.verification.selector;

import java.util.Set;

/**
 * Exact additive selector contract for Cubism 5.2+ Animation Scene/Track Parameter Controller
 * scope enumeration ({@code IParamCtrlTrackSourceProvider}) and {@code CMvEffect_ParamCtrlGroups}
 * timeline effect projection across Cubism 5.2.00 through 5.3.05.
 */
public final class EditorParameterControllerSceneEffectSelectorContract {

    /** Adapter slice identifier owning the Parameter Controller scene/effect verification record. */
    public static final String ADAPTER_SLICE_ID = "${record:cubism-5.2.03-editor-model.json:adapterSliceId}";

    /** Capability identifier required to authorize Parameter Controller scene/effect projection. */
    public static final String CAPABILITY_ID = "cubism.editor-model.parameter-controller.scene-effect";

    /** Verified selector aliases required by {@link #CAPABILITY_ID}. */
    public static final Set<String> REQUIRED_ALIASES = Set.of(
            "cubism.editor-model.param-ctrl-track-source-provider.class",
            "cubism.editor-model.param-ctrl-track-source-provider.all-tracks",
            "cubism.editor-model.param-ctrl-track-source-provider.track-by-guid",
            "cubism.editor-model.param-ctrl-track-source.class",
            "cubism.editor-model.param-ctrl-track-source.group-set",
            "cubism.editor-model.param-ctrl-track-source.group-effect",
            "cubism.editor-model.param-ctrl-group-effect.class",
            "cubism.editor-model.param-ctrl-group-effect.name",
            "cubism.editor-model.param-ctrl-group-effect.set-name",
            "cubism.editor-model.param-ctrl-group-effect.group-list",
            "cubism.editor-model.param-ctrl-group-effect.add-marker-attrs",
            "cubism.editor-model.param-ctrl-group-effect.remove-marker-attrs",
            "cubism.editor-model.param-ctrl-group-effect.move-marker-attr",
            "cubism.editor-model.param-ctrl-group-effect.blend-attr-id-prefix",
            "cubism.editor-model.param-ctrl-group-set.class",
            "cubism.editor-model.param-ctrl-group-set.groups",
            "cubism.editor-model.param-ctrl-group.head-guid",
            "cubism.editor-model.param-ctrl-group.guid-list",
            "cubism.editor-model.param-ctrl-group.stand-alone",
            "cubism.editor-model.effect.active",
            "cubism.editor-model.effect.id",
            "cubism.editor-model.effect.attrs",
            "cubism.editor-model.id.value",
            "cubism.editor-model.guid.value");

    private EditorParameterControllerSceneEffectSelectorContract() {}
}
