package dev.turboism.kernel.context;

import dev.turboism.compatibility.policy.CubismEditorAvailabilityPolicy;
import dev.turboism.core.runtime.work.FatalErrors;
import dev.turboism.permissions.BoundaryNarrowingPolicy;
import dev.turboism.permissions.PermissionChecker;
import dev.turboism.permissions.ServiceGate;
import dev.turboism.permissions.ServiceGateInstaller;
import dev.turboism.sdk.cubism.CubismEditorApiUnavailableException;
import dev.turboism.sdk.plugin.DisposableScope;
import dev.turboism.sdk.plugin.Registration;
import java.lang.reflect.Method;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.BooleanSupplier;
import java.util.function.Supplier;

/**
 * Composable policy model governing a single {@link SdkBoundaryProxy} instance.
 *
 * <p>Combines up to four optional enforcement facets into one dispatch pass:</p>
 * <ul>
 *   <li>{@link GenerationGate}: per-generation admission fence and in-flight call accounting.</li>
 *   <li>{@link AvailabilityPolicy}: exact Cubism Editor version and capability gating with
 *       snapshot-cached verdicts.</li>
 *   <li>{@link ServiceGateEntry}: per-interface method authorization, scope liveness checks, and
 *       {@link Registration} adoption.</li>
 *   <li>{@link BoundaryNarrowingPolicy}: Python script-session permission narrowing.</li>
 * </ul>
 */
public final class BoundaryPolicy {

    /**
     * Per-generation admission gate contract implemented by {@code PluginGenerationGuard}.
     */
    public interface GenerationGate {

        /**
         * Admits a regular SDK call and increments the in-flight counter, or throws
         * {@link IllegalStateException} when the generation is fenced.
         */
        void enter();

        /**
         * Admits a terminal release or UI-teardown call bypassing the fence while still tracking
         * in-flight execution for drain notification.
         */
        void enterTerminal();

        /**
         * Completes an admitted call and fires event-driven drain callbacks if in-flight reaches
         * zero.
         */
        void exit();

        /**
         * Reports whether new non-terminal SDK calls are currently fenced.
         *
         * @return {@code true} when fenced
         */
        boolean isFenced();
    }

    /**
     * Cubism Editor version and capability availability policy with volatile snapshot verdict
     * caching.
     */
    public static final class AvailabilityPolicy {

        private final Supplier<Optional<String>> activeVersion;
        private final Supplier<Set<String>> admittedCapabilities;
        private volatile PolicySnapshot policySnapshot;

        /**
         * Creates an availability policy reading active version and admitted capabilities.
         *
         * @param activeVersion supplier of the active host Cubism Editor version
         * @param admittedCapabilities supplier of admitted capability ids
         * @param admittedGeneration supplier of contract provenance (validated non-null; never
         *     overrides host version restrictions)
         */
        public AvailabilityPolicy(
                final Supplier<Optional<String>> activeVersion,
                final Supplier<Set<String>> admittedCapabilities,
                final Supplier<Optional<String>> admittedGeneration) {
            this.activeVersion = Objects.requireNonNull(activeVersion, "activeVersion");
            this.admittedCapabilities = Objects.requireNonNull(admittedCapabilities, "admittedCapabilities");
            Objects.requireNonNull(admittedGeneration, "admittedGeneration");
        }

        void enforce(final SdkBoundaryProxy.BoundaryMethodDispatch dispatch) {
            final CubismEditorAvailabilityPolicy.Resolution resolution = dispatch.resolution();
            if (!resolution.restricted() && !dispatch.methodCapabilityRestricted()) {
                return;
            }
            final Optional<String> current = Objects.requireNonNull(activeVersion.get(), "activeVersion.get()");
            final Set<String> capabilities =
                    Objects.requireNonNull(admittedCapabilities.get(), "admittedCapabilities.get()");
            PolicySnapshot snapshot = policySnapshot;
            if (snapshot == null || !snapshot.matches(current, capabilities)) {
                snapshot = new PolicySnapshot(current, Set.copyOf(capabilities));
                policySnapshot = snapshot;
            }
            Boolean permitted = snapshot.verdicts.get(dispatch);
            if (permitted == null) {
                permitted = evaluatePermission(dispatch, snapshot.version, snapshot.capabilities);
                snapshot.verdicts.putIfAbsent(dispatch, permitted);
            }
            if (permitted) {
                return;
            }
            throw new CubismEditorApiUnavailableException(dispatch.apiId(), current, resolution.supportedVersions());
        }

        private static boolean evaluatePermission(
                final SdkBoundaryProxy.BoundaryMethodDispatch dispatch,
                final Optional<String> current,
                final Set<String> capabilities) {
            return capabilities.containsAll(dispatch.requiredCapabilities())
                    && (!dispatch.textureWrite() || capabilities.contains(SdkBoundaryProxy.textureWriteCapability()))
                    && (!dispatch.resolution().restricted()
                            || (current.isPresent() && dispatch.resolution().permits(current.orElseThrow())));
        }

        private static final class PolicySnapshot {
            private final Optional<String> version;
            private final Set<String> capabilities;
            private final ConcurrentHashMap<SdkBoundaryProxy.BoundaryMethodDispatch, Boolean> verdicts =
                    new ConcurrentHashMap<>();

            private PolicySnapshot(final Optional<String> version, final Set<String> capabilities) {
                this.version = version;
                this.capabilities = capabilities;
            }

            private boolean matches(final Optional<String> currentVersion, final Set<String> currentCapabilities) {
                return version.equals(currentVersion)
                        && (capabilities == currentCapabilities || capabilities.equals(currentCapabilities));
            }
        }
    }

    /**
     * Per-interface service-gate rule set, permission checker, and registration-adopting scope.
     */
    public static final class ServiceGateEntry {

        private final Class<?> api;
        private final PermissionChecker checker;
        private final DisposableScope scope;
        private final BooleanSupplier scopeActive;
        private final Map<String, ServiceGate> table;
        private final boolean enforceAvailability;

        /**
         * Creates a validated service-gate entry for one SDK interface with availability
         * enforcement enabled.
         *
         * @param api guarded SDK interface
         * @param checker permission checker
         * @param scope optional scope that adopts returned {@link Registration} instances
         * @param scopeActive optional liveness probe enforced on {@link ServiceGate.Access#WRITE}
         *     rows
         * @param table validated method-name-keyed gate table
         */
        public ServiceGateEntry(
                final Class<?> api,
                final PermissionChecker checker,
                final DisposableScope scope,
                final BooleanSupplier scopeActive,
                final Map<String, ServiceGate> table) {
            this(api, checker, scope, scopeActive, table, true);
        }

        /**
         * Creates a validated service-gate entry for one SDK interface.
         *
         * @param api guarded SDK interface
         * @param checker permission checker
         * @param scope optional scope that adopts returned {@link Registration} instances
         * @param scopeActive optional liveness probe enforced on {@link ServiceGate.Access#WRITE}
         *     rows
         * @param table validated method-name-keyed gate table
         * @param enforceAvailability whether {@link AvailabilityPolicy} also applies to this
         *     service interface
         */
        public ServiceGateEntry(
                final Class<?> api,
                final PermissionChecker checker,
                final DisposableScope scope,
                final BooleanSupplier scopeActive,
                final Map<String, ServiceGate> table,
                final boolean enforceAvailability) {
            this.api = Objects.requireNonNull(api, "api");
            this.checker = Objects.requireNonNull(checker, "checker");
            this.scope = scope;
            this.scopeActive = scopeActive;
            this.table = Map.copyOf(Objects.requireNonNull(table, "table"));
            this.enforceAvailability = enforceAvailability;
        }

        boolean enforceAvailability() {
            return enforceAvailability;
        }

        void enforce(final Method method, final boolean terminalVerb) {
            final ServiceGate row = table.get(method.getName());
            final boolean terminal = terminalVerb || (row != null && row.access() == ServiceGate.Access.TERMINAL);
            if (terminal) {
                return;
            }
            if (row == null) {
                throw new IllegalStateException(
                        "Service " + api.getName() + "." + method.getName() + " is not gated by this table");
            }
            if (row.access() == ServiceGate.Access.WRITE && scopeActive != null && !scopeActive.getAsBoolean()) {
                throw new IllegalStateException("Service " + api.getName() + "." + row.method()
                        + " is stale because the owning plugin is disabled.");
            }
            if (row.permissionId() != null) {
                checker.check(row.permissionId(), row.operationId());
            }
        }

        Registration adopt(final Registration registration) {
            if (scope == null) {
                return registration;
            }
            try {
                return scope.register(registration);
            } catch (RuntimeException | Error failure) {
                FatalErrors.rethrowIfFatal(failure);
                registration.close();
                throw failure;
            }
        }

        static void enforceNarrowedTable(
                final Class<?> api,
                final Method method,
                final boolean terminalVerb,
                final Map<String, ServiceGate> table,
                final PermissionChecker checker) {
            final ServiceGate row = table.get(method.getName());
            final boolean terminal = terminalVerb || (row != null && row.access() == ServiceGate.Access.TERMINAL);
            if (terminal) {
                return;
            }
            if (row == null) {
                throw new IllegalStateException(
                        "Service " + api.getName() + "." + method.getName() + " is not gated by this table");
            }
            if (row.permissionId() != null) {
                checker.check(row.permissionId(), row.operationId());
            }
        }
    }

    private final GenerationGate generationGate;
    private final AvailabilityPolicy availabilityPolicy;
    private final ConcurrentHashMap<Class<?>, ServiceGateEntry> serviceGates;
    private final BoundaryNarrowingPolicy narrowingPolicy;

    private BoundaryPolicy(
            final GenerationGate generationGate,
            final AvailabilityPolicy availabilityPolicy,
            final ConcurrentHashMap<Class<?>, ServiceGateEntry> serviceGates,
            final BoundaryNarrowingPolicy narrowingPolicy) {
        this.generationGate = generationGate;
        this.availabilityPolicy = availabilityPolicy;
        this.serviceGates = serviceGates;
        this.narrowingPolicy = narrowingPolicy;
    }

    /**
     * Creates a boundary policy with optional generation gate and availability policy.
     *
     * @param generationGate optional generation admission gate
     * @param availabilityPolicy optional Cubism Editor availability policy
     * @return a new boundary policy
     */
    public static BoundaryPolicy create(
            final GenerationGate generationGate, final AvailabilityPolicy availabilityPolicy) {
        return new BoundaryPolicy(generationGate, availabilityPolicy, new ConcurrentHashMap<>(), null);
    }

    /**
     * Creates a boundary policy enforcing only a generation gate.
     *
     * @param generationGate the generation admission gate; must not be null
     * @return a new boundary policy
     */
    public static BoundaryPolicy forGeneration(final GenerationGate generationGate) {
        return create(Objects.requireNonNull(generationGate, "generationGate"), null);
    }

    /**
     * Creates a boundary policy enforcing only Cubism Editor availability.
     *
     * @param availabilityPolicy the availability policy; must not be null
     * @return a new boundary policy
     */
    public static BoundaryPolicy forAvailability(final AvailabilityPolicy availabilityPolicy) {
        return create(null, Objects.requireNonNull(availabilityPolicy, "availabilityPolicy"));
    }

    /**
     * Creates a boundary policy enforcing only script narrowing (for standalone non-proxied
     * contexts).
     *
     * @param narrowingPolicy the narrowing policy; must not be null
     * @return a new boundary policy
     */
    public static BoundaryPolicy forNarrowing(final BoundaryNarrowingPolicy narrowingPolicy) {
        return new BoundaryPolicy(
                null, null, new ConcurrentHashMap<>(), Objects.requireNonNull(narrowingPolicy, "narrowingPolicy"));
    }

    /**
     * Registers a validated {@link ServiceGate} entry on this policy for {@code api}.
     *
     * @param api guarded SDK interface
     * @param checker permission checker
     * @param scope optional scope adopting returned registrations
     * @param scopeActive optional scope liveness probe for write rows
     * @param rows gate rows covering {@code api}
     */
    public void registerServiceGate(
            final Class<?> api,
            final PermissionChecker checker,
            final DisposableScope scope,
            final BooleanSupplier scopeActive,
            final List<ServiceGate> rows) {
        registerServiceGate(api, checker, scope, scopeActive, rows, true);
    }

    /**
     * Registers a validated {@link ServiceGate} entry on this policy for {@code api} with explicit
     * control over whether {@link AvailabilityPolicy} also applies to that interface.
     *
     * @param api guarded SDK interface
     * @param checker permission checker
     * @param scope optional scope adopting returned registrations
     * @param scopeActive optional scope liveness probe for write rows
     * @param rows gate rows covering {@code api}
     * @param enforceAvailability whether Cubism Editor availability checks apply to {@code api}
     */
    public void registerServiceGate(
            final Class<?> api,
            final PermissionChecker checker,
            final DisposableScope scope,
            final BooleanSupplier scopeActive,
            final List<ServiceGate> rows,
            final boolean enforceAvailability) {
        final Map<String, ServiceGate> table = ServiceGateInstaller.admitTable(api, rows);
        serviceGates.put(api, new ServiceGateEntry(api, checker, scope, scopeActive, table, enforceAvailability));
    }

    void registerServiceGateEntry(final Class<?> api, final ServiceGateEntry entry) {
        serviceGates.put(Objects.requireNonNull(api, "api"), Objects.requireNonNull(entry, "entry"));
    }

    /**
     * Derives a narrowed policy sharing this policy's generation gate, availability policy, and
     * base service gates while attaching {@code narrowing}.
     *
     * @param narrowing the script-session narrowing policy; must not be null
     * @return a derived narrowed policy
     */
    public BoundaryPolicy withNarrowing(final BoundaryNarrowingPolicy narrowing) {
        return new BoundaryPolicy(
                generationGate, availabilityPolicy, serviceGates, Objects.requireNonNull(narrowing, "narrowing"));
    }

    /**
     * Merges an outer policy with an inner policy so both sets of rules execute inside one single
     * boundary proxy without nesting.
     *
     * @param outer the outer policy taking precedence on shared facets
     * @param inner the inner policy contributing missing facets
     * @return the merged policy
     */
    public static BoundaryPolicy merge(final BoundaryPolicy outer, final BoundaryPolicy inner) {
        Objects.requireNonNull(outer, "outer");
        Objects.requireNonNull(inner, "inner");
        final ConcurrentHashMap<Class<?>, ServiceGateEntry> mergedGates = new ConcurrentHashMap<>(inner.serviceGates);
        mergedGates.putAll(outer.serviceGates);
        return new BoundaryPolicy(
                outer.generationGate != null ? outer.generationGate : inner.generationGate,
                outer.availabilityPolicy != null ? outer.availabilityPolicy : inner.availabilityPolicy,
                mergedGates,
                outer.narrowingPolicy != null ? outer.narrowingPolicy : inner.narrowingPolicy);
    }

    /**
     * Returns whether this policy already enforces every facet present in {@code other}.
     */
    boolean covers(final BoundaryPolicy other) {
        if (other == this) {
            return true;
        }
        if (other.generationGate != null && other.generationGate != this.generationGate) {
            return false;
        }
        if (other.availabilityPolicy != null && other.availabilityPolicy != this.availabilityPolicy) {
            return false;
        }
        if (other.narrowingPolicy != null && !other.narrowingPolicy.equals(this.narrowingPolicy)) {
            return false;
        }
        if (!other.serviceGates.isEmpty()) {
            for (final Class<?> api : other.serviceGates.keySet()) {
                if (!this.serviceGates.containsKey(api)) {
                    return false;
                }
            }
        }
        return true;
    }

    /**
     * Returns the generation gate attached to this policy, if any.
     *
     * @return the generation gate, or {@code null}
     */
    public GenerationGate generationGate() {
        return generationGate;
    }

    AvailabilityPolicy availabilityPolicy() {
        return availabilityPolicy;
    }

    ServiceGateEntry serviceGate(final Class<?> api) {
        return serviceGates.get(api);
    }

    boolean hasServiceGate(final Class<?> api) {
        return serviceGates.containsKey(api);
    }

    BoundaryNarrowingPolicy narrowingPolicy() {
        return narrowingPolicy;
    }
}
