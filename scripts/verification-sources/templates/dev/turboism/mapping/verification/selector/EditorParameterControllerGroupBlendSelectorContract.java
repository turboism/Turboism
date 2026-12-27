package dev.turboism.mapping.verification.selector;

import java.util.Set;

/**
 * Exact additive selector contract for Cubism 5.3+ Parameter Controller group blend-weight
 * timeline curve lookup ({@code CMvEffect_ParamCtrlGroups.findParamCtrlGroupBlendAttr} and
 * {@code PARAM_CTRL_GROUP_BLEND_ATTR_ID}) across Cubism 5.3.00 through 5.3.05.
 */
public final class EditorParameterControllerGroupBlendSelectorContract {

    /** Adapter slice identifier owning the Parameter Controller group blend verification record. */
    public static final String ADAPTER_SLICE_ID = "${record:cubism-5.3.00-editor-model.json:adapterSliceId}";

    /** Capability identifier required to authorize Parameter Controller group blend curve access. */
    public static final String CAPABILITY_ID = "cubism.editor-model.parameter-controller.group-blend";

    /** Verified selector aliases required by {@link #CAPABILITY_ID}. */
    public static final Set<String> REQUIRED_ALIASES = Set.of(
            "cubism.editor-model.param-ctrl-group-effect.blend-attr-id-prefix",
            "cubism.editor-model.param-ctrl-group-effect.find-blend-attr");

    private EditorParameterControllerGroupBlendSelectorContract() {}
}
