package dev.turboism.kernel.context.capability;

import dev.turboism.permissions.PermissionChecker;
import dev.turboism.permissions.ServiceGate;
import dev.turboism.sdk.plugin.DisposableScope;
import java.util.List;
import java.util.function.BooleanSupplier;

/**
 * Narrow boundary-proxy gateway implemented by {@code SdkBoundaryProxy} so capability bundles can
 * register service gates and wrap SDK service instances without importing {@code dev.turboism.kernel.context}.
 */
public interface BoundaryServiceGateway {

    /**
     * Wraps a delegate behind the shared SDK boundary proxy for the given interface.
     *
     * @param <T> SDK interface type
     * @param delegate underlying implementation
     * @param sdkInterface declared SDK interface class
     * @return boundary-wrapped service instance
     */
    <T> T wrap(T delegate, Class<T> sdkInterface);

    /**
     * Registers a validated {@link ServiceGate} table for {@code api} with availability enforcement enabled.
     *
     * @param api guarded SDK interface
     * @param checker permission checker
     * @param scope optional scope adopting returned registrations
     * @param scopeActive supplier reporting whether the owning plugin scope is still live
     * @param rows validated method-level service gate rows
     */
    default void registerServiceGate(
            final Class<?> api,
            final PermissionChecker checker,
            final DisposableScope scope,
            final BooleanSupplier scopeActive,
            final List<ServiceGate> rows) {
        registerServiceGate(api, checker, scope, scopeActive, rows, true);
    }

    /**
     * Registers a validated {@link ServiceGate} table for {@code api} with explicit availability control.
     *
     * @param api guarded SDK interface
     * @param checker permission checker
     * @param scope optional scope adopting returned registrations
     * @param scopeActive supplier reporting whether the owning plugin scope is still live
     * @param rows validated method-level service gate rows
     * @param enforceAvailability whether editor availability policy also applies to {@code api}
     */
    void registerServiceGate(
            Class<?> api,
            PermissionChecker checker,
            DisposableScope scope,
            BooleanSupplier scopeActive,
            List<ServiceGate> rows,
            boolean enforceAvailability);
}
