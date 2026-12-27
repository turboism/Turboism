package dev.turboism.mapping.verification.selector;

import java.util.Set;

/**
 * Exact additive selector contract for Cubism 5.3+ Parameter Controller group blend-weight curve
 * resolution ({@code CMvEffect_ParamCtrlGroups.findParamCtrlGroupBlendAttr}) across Cubism 5.3.00
 * through 5.3.05.
 */
public final class EditorParameterControllerGroupBlendAttrSelectorContract {

    /** Adapter slice identifier owning the Parameter Controller group blend-attribute verification record. */
    public static final String ADAPTER_SLICE_ID = "${record:cubism-5.3.00-editor-model.json:adapterSliceId}";

    /** Capability identifier required to authorize Parameter Controller group blend-attribute access. */
    public static final String CAPABILITY_ID = "cubism.editor-model.parameter-controller.group-blend-attr";

    /** Verified selector aliases required by {@link #CAPABILITY_ID}. */
    public static final Set<String> REQUIRED_ALIASES = Set.of(
            "cubism.editor-model.param-ctrl-group-effect.class",
            "cubism.editor-model.param-ctrl-group-effect.blend-attr-id-prefix",
            "cubism.editor-model.param-ctrl-group-effect.find-blend-attr");

    private EditorParameterControllerGroupBlendAttrSelectorContract() {}
}
