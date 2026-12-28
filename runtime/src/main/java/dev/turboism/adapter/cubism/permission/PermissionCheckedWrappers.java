package dev.turboism.adapter.cubism.permission;

import dev.turboism.sdk.cubism.core.OwnedMoc;
import dev.turboism.sdk.cubism.model.AnimationDocument;
import dev.turboism.sdk.cubism.model.CubismModel;

/**
 * Internal runtime bridge factory for constructing permission-checked Cubism handle wrappers from
 * {@code adapter.cubism}. Not part of the public SDK contract.
 */
public final class PermissionCheckedWrappers {

    private PermissionCheckedWrappers() {}

    /**
     * Wraps a {@link CubismModel} in a facade-scoped permission-checked view.
     *
     * @param facade facade permission and lifecycle support
     * @param delegate underlying model implementation
     * @return permission-checked model view
     */
    public static CubismModel wrapModel(final PermissionCheckedFacadeSupport facade, final CubismModel delegate) {
        return new PermissionCheckedModel(facade, delegate);
    }

    /**
     * Wraps an {@link OwnedMoc} in a facade-scoped permission-checked view.
     *
     * @param facade facade permission and lifecycle support
     * @param delegate underlying owned MOC implementation
     * @return permission-checked owned MOC view
     */
    public static OwnedMoc wrapOwnedMoc(final PermissionCheckedFacadeSupport facade, final OwnedMoc delegate) {
        return new PermissionCheckedOwnedMoc(facade, delegate);
    }

    /**
     * Wraps an {@link AnimationDocument} in a facade-scoped permission-checked view.
     *
     * @param facade facade permission and lifecycle support
     * @param delegate underlying animation document implementation
     * @return permission-checked animation document view
     */
    public static AnimationDocument wrapAnimationDocument(
            final PermissionCheckedFacadeSupport facade, final AnimationDocument delegate) {
        return new PermissionCheckedAnimationDocument(facade, delegate);
    }
}
