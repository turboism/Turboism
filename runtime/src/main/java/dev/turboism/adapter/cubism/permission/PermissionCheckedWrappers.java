package dev.turboism.adapter.cubism.permission;

import dev.turboism.permissions.PermissionChecker;
import dev.turboism.permissions.ServiceGateInstaller;
import dev.turboism.sdk.cubism.core.MocConsistency;
import dev.turboism.sdk.cubism.core.MocVersion;
import dev.turboism.sdk.cubism.core.OwnedMoc;
import dev.turboism.sdk.cubism.core.OwnedModel;
import dev.turboism.sdk.cubism.model.AnimationDocument;
import dev.turboism.sdk.cubism.model.CubismModel;
import dev.turboism.sdk.permission.PermissionIds;
import java.util.Objects;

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
     * Wraps an {@link OwnedMoc} in a declarative {@link ServiceGateInstaller}-backed permission view
     * that also gates instantiated {@link OwnedModel} handles while leaving {@code close()}
     * unguarded so plugin teardown can always release owned native allocations.
     *
     * @param facade facade permission and lifecycle support
     * @param delegate underlying owned MOC implementation
     * @return permission-checked owned MOC view
     */
    public static OwnedMoc wrapOwnedMoc(final PermissionCheckedFacadeSupport facade, final OwnedMoc delegate) {
        Objects.requireNonNull(facade, "facade");
        Objects.requireNonNull(delegate, "delegate");
        final PermissionChecker modelReadChecker = ownedHandleModelReadChecker(facade);
        final OwnedMoc adaptingDelegate = new OwnedMoc() {
            @Override
            public MocVersion version() {
                return delegate.version();
            }

            @Override
            public MocConsistency consistency() {
                return delegate.consistency();
            }

            @Override
            public long nativeHandle() {
                return delegate.nativeHandle();
            }

            @Override
            public OwnedModel instantiateModel() {
                return ServiceGateInstaller.install(
                        OwnedModel.class,
                        delegate.instantiateModel(),
                        modelReadChecker,
                        null,
                        null,
                        ServiceGateInstaller.rowsFor(OwnedModel.class));
            }

            @Override
            public void close() {
                delegate.close();
            }
        };
        return ServiceGateInstaller.install(
                OwnedMoc.class,
                adaptingDelegate,
                modelReadChecker,
                null,
                null,
                ServiceGateInstaller.rowsFor(OwnedMoc.class));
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

    private static PermissionChecker ownedHandleModelReadChecker(final CubismDomainPermissionSupport support) {
        return (permissionId, operation) -> {
            if (!PermissionIds.TURBOISM_CUBISM_MODEL_READ.equals(permissionId)) {
                throw new IllegalStateException("Unexpected permission ID for owned handle: " + permissionId);
            }
            support.requireModelRead(operation);
        };
    }
}
