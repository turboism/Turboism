package dev.turboism.mapping.verification.selector;

import java.util.Set;

/**
 * Exact additive selector contract for Cubism 5.3+ Animation Parameter Controller marker
 * selection-lock reads and writes ({@code AParamCtrlMarkerSource.isSelectLock} /
 * {@code setSelectLock}) across Cubism 5.3.00 through 5.3.05.
 */
public final class EditorParameterControllerSelectLockSelectorContract {

    /** Adapter slice identifier owning the Parameter Controller select-lock verification record. */
    public static final String ADAPTER_SLICE_ID = "${record:cubism-5.3.00-editor-model.json:adapterSliceId}";

    /** Capability identifier required to authorize Parameter Controller select-lock access. */
    public static final String CAPABILITY_ID = "cubism.editor-model.parameter-controller.select-lock";

    /** Verified selector aliases required by {@link #CAPABILITY_ID}. */
    public static final Set<String> REQUIRED_ALIASES = Set.of(
            "cubism.editor-model.param-ctrl-marker.select-lock",
            "cubism.editor-model.param-ctrl-marker.set-select-lock");

    private EditorParameterControllerSelectLockSelectorContract() {}
}
