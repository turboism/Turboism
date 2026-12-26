package dev.turboism.permissions;

import dev.turboism.sdk.permission.PluginPermission;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.function.Function;
import java.util.function.Predicate;

/**
 * Immutable narrowing policy applied by a script gateway session inside the unified SDK boundary
 * proxy.
 *
 * <p>Rather than stacking additional dynamic proxies around an already-guarded
 * {@code PluginContext} and its services, the gateway supplies this policy so a single boundary
 * proxy enforces permission filtering, service-directory visibility, direct context-accessor
 * unavailable sentinels, and narrowed {@link ServiceGate} tables in one dispatch pass.</p>
 *
 * @param filteredPermissions effective permission list visible through
 *     {@code PluginContext.permissions()}
 * @param servicePermitted predicate deciding whether a service interface is visible in the
 *     narrowed {@code PluginServiceDirectory}
 * @param narrowedChecker permission checker enforcing the narrowed permission set on
 *     {@link ServiceGate}-controlled interfaces
 * @param narrowedServiceGates per-interface validated {@link ServiceGate} tables applied under
 *     {@code narrowedChecker}
 * @param contextUnavailableOverride maps a zero-argument {@code PluginContext} accessor name to
 *     its fail-closed {@code unavailable()} sentinel when denied, or {@code null} when permitted
 */
public record BoundaryNarrowingPolicy(
        List<PluginPermission> filteredPermissions,
        Predicate<Class<?>> servicePermitted,
        PermissionChecker narrowedChecker,
        Map<Class<?>, Map<String, ServiceGate>> narrowedServiceGates,
        Function<String, Object> contextUnavailableOverride) {

    /**
     * Validates and defensively copies collection fields of a narrowing policy.
     *
     * @param filteredPermissions effective permission list; must not be null
     * @param servicePermitted service visibility predicate; must not be null
     * @param narrowedChecker narrowed permission checker; must not be null
     * @param narrowedServiceGates per-interface service-gate tables; must not be null
     * @param contextUnavailableOverride direct context-accessor unavailable override; must not be
     *     null
     */
    public BoundaryNarrowingPolicy {
        filteredPermissions = List.copyOf(Objects.requireNonNull(filteredPermissions, "filteredPermissions"));
        Objects.requireNonNull(servicePermitted, "servicePermitted");
        Objects.requireNonNull(narrowedChecker, "narrowedChecker");
        narrowedServiceGates = Map.copyOf(Objects.requireNonNull(narrowedServiceGates, "narrowedServiceGates"));
        Objects.requireNonNull(contextUnavailableOverride, "contextUnavailableOverride");
    }

    /**
     * Returns whether the given service interface is visible in this narrowed session.
     *
     * @param serviceType the SDK service interface
     * @return {@code true} when permitted
     */
    public boolean isServicePermitted(final Class<?> serviceType) {
        return servicePermitted.test(serviceType);
    }

    /**
     * Returns the narrowed {@link ServiceGate} table for the given interface, or {@code null} if
     * the interface has no narrowed service-gate table.
     *
     * @param api the SDK service interface
     * @return the method-name-keyed gate table, or {@code null}
     */
    public Map<String, ServiceGate> serviceGateTable(final Class<?> api) {
        return narrowedServiceGates.get(api);
    }

    /**
     * Returns the fail-closed unavailable sentinel for a zero-argument {@code PluginContext}
     * accessor if denied by this narrowing policy, or {@code null} if the call should proceed.
     *
     * @param methodName the zero-argument {@code PluginContext} method name
     * @return the unavailable sentinel, or {@code null} when permitted
     */
    public Object unavailableContextAccessor(final String methodName) {
        return contextUnavailableOverride.apply(methodName);
    }
}
