package dev.turboism.adapter.cubism.permission;

import dev.turboism.sdk.cubism.model.Parameter;
import dev.turboism.sdk.cubism.model.ParameterGroup;

/** Test-only factory for constructing package-private permission-checked parameter wrappers. */
public final class PermissionCheckedTestWrappers {

    private PermissionCheckedTestWrappers() {}

    public static Parameter wrapParameter(final PermissionCheckedFacadeSupport facade, final Parameter delegate) {
        return new PermissionCheckedParameter(facade, delegate);
    }

    public static ParameterGroup wrapParameterGroup(
            final PermissionCheckedFacadeSupport facade, final ParameterGroup delegate) {
        return new PermissionCheckedParameterGroup(facade, delegate);
    }
}
