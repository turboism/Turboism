package dev.turboism.permissions;

/**
 * Capability implemented by runtime service instances that can derive a permission-narrowed view
 * sharing the underlying runtime wiring while enforcing a narrowed {@link CubismPermissionGate}.
 *
 * @param <T> service type returned by {@link #withPermissionGate(CubismPermissionGate)}
 */
public interface PermissionGateNarrowable<T> {

    /**
     * Derives a lightweight view of this service bound to {@code narrowedGate} without mutating the
     * parent service's permission gate.
     *
     * @param narrowedGate narrowed Cubism permission gate; must not be null
     * @return a derived service view enforcing {@code narrowedGate}
     */
    T withPermissionGate(CubismPermissionGate narrowedGate);
}
