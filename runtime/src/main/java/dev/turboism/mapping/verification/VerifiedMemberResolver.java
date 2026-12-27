package dev.turboism.mapping.verification;

import dev.turboism.core.reflect.ReflectAccess;
import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodHandles;
import java.lang.invoke.MethodType;
import java.lang.reflect.Constructor;
import java.lang.reflect.Field;
import java.lang.reflect.InvocationHandler;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.lang.reflect.Proxy;
import java.util.Arrays;
import java.util.Objects;
import java.util.function.Function;

/** Runtime reflection gateway restricted to exact aliases in a verified access plan. */
public final class VerifiedMemberResolver {

    /** {@code ACC_FINAL} — not a {@link StaticSelector} constant because no read needs it. */
    private static final int ACC_FINAL = 0x0010;

    private final VerifiedAccessPlan accessPlan;
    private final ClassLoader hostClassLoader;
    private volatile java.util.Set<String> disabledCapabilities = java.util.Set.of();
    private final java.util.Map<String, java.util.Set<String>> pendingHooks = new java.util.HashMap<>();
    private volatile java.util.Set<String> unavailableCapabilities = java.util.Set.of();
    // The immutable access plan and defining loader belong to this resolver's lifetime.
    // Do not make this process-global: provider replacement must release cached host members.
    private final java.util.concurrent.ConcurrentMap<String, VerifiedMethodCallSite> invocationCallSites =
            new java.util.concurrent.ConcurrentHashMap<>();
    private final java.util.concurrent.ConcurrentMap<String, Field> invocationFields =
            new java.util.concurrent.ConcurrentHashMap<>();
    private final java.util.concurrent.ConcurrentMap<String, MethodHandle> fieldGetters =
            new java.util.concurrent.ConcurrentHashMap<>();
    private final java.util.concurrent.ConcurrentMap<String, FieldWriteBinding> fieldWriters =
            new java.util.concurrent.ConcurrentHashMap<>();
    private final java.util.concurrent.ConcurrentMap<String, ConstructorCallSite> constructorCallSites =
            new java.util.concurrent.ConcurrentHashMap<>();
    private final java.util.concurrent.ConcurrentMap<String, Class<?>> ownerClasses =
            new java.util.concurrent.ConcurrentHashMap<>();
    private final java.util.concurrent.ConcurrentMap<String, String> ownerBinaryNames =
            new java.util.concurrent.ConcurrentHashMap<>();
    private final java.util.concurrent.ConcurrentMap<String, MethodType> descriptorTypes =
            new java.util.concurrent.ConcurrentHashMap<>();
    private final java.util.concurrent.ConcurrentMap<Class<?>, java.util.List<Method>> declaredMethodsByOwner =
            new java.util.concurrent.ConcurrentHashMap<>();
    private final java.util.concurrent.ConcurrentMap<Class<?>, CallbackProxyMetadata> unaryCallbackProxies =
            new java.util.concurrent.ConcurrentHashMap<>();
    private final java.util.concurrent.ConcurrentMap<Class<?>, CallbackProxyMetadata> binaryCallbackProxies =
            new java.util.concurrent.ConcurrentHashMap<>();

    VerifiedMemberResolver(final VerifiedAccessPlan accessPlan, final ClassLoader hostClassLoader) {
        this.accessPlan = Objects.requireNonNull(accessPlan, "accessPlan");
        this.hostClassLoader = Objects.requireNonNull(hostClassLoader, "hostClassLoader");
    }

    /**
     * Returns whether this resolver authorises a complete adapter slice.
     *
     * <p>Authorisation is all-or-nothing: the slice id, every capability and every alias must be
     * present in the verified access plan. A partially matching plan is not authorised, so an
     * adapter can never come up with a subset of the members it declared.</p>
     *
     * @param adapterSliceId the adapter slice being claimed
     * @param capabilityIds the capabilities the slice exposes
     * @param aliases every selector alias the slice needs
     * @return {@code true} only when the plan covers all three completely
     */
    public boolean authorizes(
            final String adapterSliceId,
            final java.util.Set<String> capabilityIds,
            final java.util.Set<String> aliases) {
        return java.util.Collections.disjoint(unavailableCapabilities, capabilityIds)
                && accessPlan.authorizes(adapterSliceId, capabilityIds, aliases);
    }

    /** Checks whether one additive feature is fully covered by this verified plan. */
    public boolean authorizesFeature(
            final String adapterSliceId, final String capabilityId, final java.util.Set<String> aliases) {
        Objects.requireNonNull(adapterSliceId, "adapterSliceId");
        Objects.requireNonNull(capabilityId, "capabilityId");
        Objects.requireNonNull(aliases, "aliases");
        return !unavailableCapabilities.contains(capabilityId)
                && accessPlan.authorizesFeature(adapterSliceId, capabilityId, aliases);
    }

    /**
     * Removes capabilities whose reviewed contract requires a failed or closed runtime hook.
     * This only narrows a resolver's original authority; a later installation needs a new
     * connection rather than restoring a capability from stale evidence.
     *
     * @param hookId catalog hook identity without the {@code hook:} prefix
     * @return the capabilities requiring that hook within this resolver's admitted scope
     */
    public synchronized java.util.Set<String> disableCapabilitiesRequiringHook(final String hookId) {
        Objects.requireNonNull(hookId, "hookId");
        if (hookId.isBlank()) throw new IllegalArgumentException("hookId must not be blank");
        final java.util.Set<String> affected = accessPlan.capabilitiesRequiringHook(hookId);
        if (!affected.isEmpty()) {
            final java.util.Set<String> disabled = new java.util.HashSet<>(disabledCapabilities);
            disabled.addAll(affected);
            disabledCapabilities = java.util.Set.copyOf(disabled);
        }
        refreshUnavailableCapabilities();
        return affected;
    }

    /**
     * Keeps a statically eligible capability unavailable while its hook awaits runtime binding.
     * @param hookId catalog hook identity without the {@code hook:} prefix
     */
    public synchronized void deferCapabilitiesRequiringHook(final String hookId) {
        Objects.requireNonNull(hookId, "hookId");
        if (hookId.isBlank()) throw new IllegalArgumentException("hookId must not be blank");
        pendingHooks.put(hookId, accessPlan.capabilitiesRequiringHook(hookId));
        refreshUnavailableCapabilities();
    }

    /**
     * Completes a previously deferred binding. Failed/closed capabilities remain permanently
     * disabled, and capabilities outside the original verified plan can never be introduced.
     * @param hookId catalog hook identity whose runtime binding completed successfully
     */
    public synchronized void completeHookBinding(final String hookId) {
        pendingHooks.remove(Objects.requireNonNull(hookId, "hookId"));
        refreshUnavailableCapabilities();
    }

    private void refreshUnavailableCapabilities() {
        final java.util.Set<String> unavailable = new java.util.HashSet<>(disabledCapabilities);
        pendingHooks.values().forEach(unavailable::addAll);
        unavailableCapabilities = java.util.Set.copyOf(unavailable);
    }

    /** @return immutable ids unavailable because their hooks are pending, failed or closed */
    public java.util.Set<String> unavailableCapabilities() {
        return unavailableCapabilities;
    }

    /** @return immutable capability ids removed because their runtime dependencies are unavailable */
    public java.util.Set<String> disabledCapabilities() {
        return disabledCapabilities;
    }

    /**
     * Returns whether the admitted artifact is exactly one reviewed Cubism version.
     *
     * @param expectedVersion the version string to compare against
     * @return {@code true} only on exact equality of a reviewed (not merely
     *     compatibility-bound) artifact; no range or prefix matching
     */
    public boolean isExactCubismVersion(final String expectedVersion) {
        return accessPlan.isExactCubismVersion(expectedVersion);
    }

    /**
     * Returns whether the admitted artifact is exactly one of the given Cubism versions.
     *
     * @param expectedVersions exact version strings to compare against
     * @return {@code true} only when one of them equals the admitted version exactly
     */
    public boolean isExactCubismVersion(final String... expectedVersions) {
        for (final String expectedVersion : expectedVersions) {
            if (accessPlan.isExactCubismVersion(expectedVersion)) {
                return true;
            }
        }
        return false;
    }

    /**
     * Returns whether the bound selector contract targets the given reviewed
     * generation: the declared version for exact hosts, the bound record's
     * source version for compatibility-bound hosts. Generation-keyed member
     * selection must use this so a repacked artifact bound to its declared
     * generation keeps the same verified call surface.
     *
     * @param expectedVersion the reviewed generation to compare against
     * @return {@code true} when the bound contract was authored for that version
     */
    public boolean isAdmittedCubismVersion(final String expectedVersion) {
        return accessPlan.isAdmittedCubismVersion(expectedVersion);
    }

    /**
     * Returns the Cubism version the host itself declared.
     *
     * @return the reviewed version string for exact bindings, or the host's own
     *     declared (possibly unreviewed) version for compatibility bindings
     */
    public String cubismVersion() {
        return accessPlan.cubismVersion();
    }

    /**
     * Returns the reviewed Cubism version this resolver's selector contract was
     * authored against: identical to {@link #cubismVersion()} for exact
     * bindings and the bound record's version for compatibility bindings.
     */
    public String admittedCubismVersion() {
        return accessPlan.admittedCubismVersion();
    }

    /**
     * Returns whether this resolver was admitted through structural
     * compatibility probing rather than exact reviewed-artifact admission.
     * A compatibility-bound resolver has passed selector-level static
     * verification only; it is not real-host validation evidence.
     */
    public boolean isCompatibilityBinding() {
        return accessPlan.bindingMode() == VerifiedAccessPlan.BindingMode.COMPATIBLE;
    }

    /** Returns the defining classloader attested by this resolver without exposing host members. */
    public ClassLoader hostClassLoader() {
        return hostClassLoader;
    }

    /** Returns the exact verified selector tuple for runtime-owned instrumentation. */
    public StaticSelector verifiedSelector(final String alias) {
        return selector(alias);
    }

    /**
     * Returns an immutable snapshot of all verified selectors in this access plan.
     *
     * @return immutable list of verified selectors
     */
    public java.util.List<StaticSelector> verifiedSelectors() {
        return accessPlan.selectors();
    }

    /**
     * Reports whether this verified plan carries one selector alias.
     *
     * <p>An admission decision that only needs to know whether an alias is bound must use this
     * query: {@link #verifiedSelector(String)} throws for an unverified alias, so it cannot answer
     * a closed admission question without turning it into a failure.</p>
     *
     * @param alias the verified selector alias
     * @return {@code true} only when the plan holds that alias
     */
    public boolean hasAlias(final String alias) {
        return accessPlan.hasSelector(alias);
    }

    /**
     * Binds a verified static method for repeated invocation.
     *
     * @param alias the verified selector alias
     * @return a call site bound to the resolved static method
     * @throws VerifiedAccessException when the alias is unknown, or is not a static method
     */
    public VerifiedMethodCallSite bindStatic(final String alias) {
        final StaticSelector selector = methodSelector(alias);
        if ((selector.requiredAccessFlags() & StaticSelector.ACCESS_STATIC) == 0) {
            throw resolutionFailure(alias, "Verified alias is not a static method.");
        }
        return bindResolved(selector);
    }

    /**
     * Binds a verified instance method for repeated invocation.
     *
     * @param alias the verified selector alias
     * @return a call site bound to the resolved instance method
     * @throws VerifiedAccessException when the alias is unknown, or is not an instance method
     */
    public VerifiedMethodCallSite bind(final String alias) {
        final StaticSelector selector = methodSelector(alias);
        if ((selector.forbiddenAccessFlags() & StaticSelector.ACCESS_STATIC) == 0) {
            throw resolutionFailure(alias, "Verified alias is not an instance method.");
        }
        return bindResolved(selector);
    }

    /**
     * Binds a verified instance field for repeated reads.
     *
     * @param alias the verified field selector alias
     * @return a read-only field handle bound to the resolved instance field
     * @throws VerifiedAccessException when the alias is unknown, is not an instance field, or fails
     *     class/type/access verification
     */
    public VerifiedFieldHandle bindField(final String alias) {
        final StaticSelector selector = fieldSelector(alias);
        if ((selector.requiredAccessFlags() & StaticSelector.ACCESS_STATIC) != 0) {
            throw resolutionFailure(alias, "Verified alias is not an instance field.");
        }
        final Field field = resolveField(selector);
        return new VerifiedFieldHandle(selector, field, false);
    }

    /**
     * Binds a verified writable instance field for repeated reads and writes.
     *
     * <p>The selector must pin the field as non-static and non-final, and the resolved runtime
     * field must not be {@code final}.</p>
     *
     * @param alias the verified field selector alias
     * @return a writable field handle bound to the resolved instance field
     * @throws VerifiedAccessException when the alias is unknown, is not an instance field, is
     *     pinned static/final, or fails class/type/access verification
     */
    public VerifiedFieldHandle bindWritableField(final String alias) {
        final StaticSelector selector = fieldSelector(alias);
        if ((selector.requiredAccessFlags() & StaticSelector.ACCESS_STATIC) != 0) {
            throw resolutionFailure(alias, "Verified alias is not an instance field.");
        }
        if ((selector.forbiddenAccessFlags() & (StaticSelector.ACCESS_STATIC | ACC_FINAL))
                != (StaticSelector.ACCESS_STATIC | ACC_FINAL)) {
            throw resolutionFailure(alias, "Verified instance field is not pinned writable.");
        }
        final Field field = resolveField(selector);
        if (Modifier.isFinal(field.getModifiers())) {
            throw resolutionFailure(alias, "Verified host field is final.");
        }
        return new VerifiedFieldHandle(selector, field, true);
    }

    /**
     * Binds a verified static field for repeated reads.
     *
     * @param alias the verified field selector alias
     * @return a read-only field handle bound to the resolved static field
     * @throws VerifiedAccessException when the alias is unknown, is not a static field, or fails
     *     class/type/access verification
     */
    public VerifiedFieldHandle bindStaticField(final String alias) {
        final StaticSelector selector = fieldSelector(alias);
        if ((selector.requiredAccessFlags() & StaticSelector.ACCESS_STATIC) == 0) {
            throw resolutionFailure(alias, "Verified alias is not a static field.");
        }
        final Field field = resolveField(selector);
        return new VerifiedFieldHandle(selector, field, false);
    }

    /**
     * Binds a verified host class for repeated {@code isInstance} / {@code isExactInstance} checks.
     *
     * @param alias the verified class selector alias
     * @return a class check handle bound to the resolved host class and attested classloader
     * @throws VerifiedAccessException when the alias is unknown, is not a class, or fails
     *     classloader attestation
     */
    public VerifiedClassCheck bindClass(final String alias) {
        final StaticSelector selector = classSelector(alias);
        final Class<?> owner = resolveOwnerClass(selector);
        return new VerifiedClassCheck(selector, owner, hostClassLoader);
    }

    /**
     * Invokes a verified zero-argument static method once without allocating an argument array.
     *
     * @param alias the verified selector alias
     * @return the call's result, or null for a void method
     * @throws VerifiedAccessException when the alias is unknown, is not static, or the call fails
     */
    public Object invokeStatic(final String alias) {
        return resolveStaticCallSite(alias).invokeStatic();
    }

    /**
     * Invokes a verified single-argument static method once without allocating an argument array.
     *
     * @param alias the verified selector alias
     * @param arg0 first argument matching the verified descriptor
     * @return the call's result, or null for a void method
     * @throws VerifiedAccessException when the alias is unknown, is not static, or the call fails
     */
    public Object invokeStatic(final String alias, final Object arg0) {
        return resolveStaticCallSite(alias).invokeStatic(arg0);
    }

    /**
     * Invokes a verified two-argument static method once without allocating an argument array.
     *
     * @param alias the verified selector alias
     * @param arg0 first argument matching the verified descriptor
     * @param arg1 second argument matching the verified descriptor
     * @return the call's result, or null for a void method
     * @throws VerifiedAccessException when the alias is unknown, is not static, or the call fails
     */
    public Object invokeStatic(final String alias, final Object arg0, final Object arg1) {
        return resolveStaticCallSite(alias).invokeStatic(arg0, arg1);
    }

    /**
     * Invokes a verified three-argument static method once without allocating an argument array.
     *
     * @param alias the verified selector alias
     * @param arg0 first argument matching the verified descriptor
     * @param arg1 second argument matching the verified descriptor
     * @param arg2 third argument matching the verified descriptor
     * @return the call's result, or null for a void method
     * @throws VerifiedAccessException when the alias is unknown, is not static, or the call fails
     */
    public Object invokeStatic(final String alias, final Object arg0, final Object arg1, final Object arg2) {
        return resolveStaticCallSite(alias).invokeStatic(arg0, arg1, arg2);
    }

    /**
     * Invokes a verified four-argument static method once without allocating an argument array.
     *
     * @param alias the verified selector alias
     * @param arg0 first argument matching the verified descriptor
     * @param arg1 second argument matching the verified descriptor
     * @param arg2 third argument matching the verified descriptor
     * @param arg3 fourth argument matching the verified descriptor
     * @return the call's result, or null for a void method
     * @throws VerifiedAccessException when the alias is unknown, is not static, or the call fails
     */
    public Object invokeStatic(
            final String alias, final Object arg0, final Object arg1, final Object arg2, final Object arg3) {
        return resolveStaticCallSite(alias).invokeStatic(arg0, arg1, arg2, arg3);
    }

    /**
     * Invokes a verified static method once.
     *
     * @param alias the verified selector alias
     * @param arguments arguments matching the verified descriptor; a {@code null} array is treated
     *     as no arguments
     * @return the call's result, or null for a void method
     * @throws VerifiedAccessException when the alias is unknown, is not static, or the call fails
     */
    public Object invokeStatic(final String alias, final Object... arguments) {
        return resolveStaticCallSite(alias).invokeStatic(arguments);
    }

    private VerifiedMethodCallSite resolveStaticCallSite(final String alias) {
        final StaticSelector selector = methodSelector(alias);
        if ((selector.requiredAccessFlags() & StaticSelector.ACCESS_STATIC) == 0) {
            throw resolutionFailure(alias, "Verified alias is not a static method.");
        }
        return resolveInvocationCallSite(selector);
    }

    /**
     * Reads a verified static field once.
     *
     * @param alias the verified selector alias
     * @return the field's current value
     * @throws VerifiedAccessException when the alias is unknown, is not a static field, or the
     *     read fails
     */
    public Object readStaticField(final String alias) {
        final StaticSelector selector = fieldSelector(alias);
        if ((selector.requiredAccessFlags() & StaticSelector.ACCESS_STATIC) == 0) {
            throw resolutionFailure(alias, "Verified alias is not a static field.");
        }
        try {
            final MethodHandle getter = resolveStaticFieldGetter(selector);
            return getter.invokeExact();
        } catch (VerifiedAccessException exception) {
            throw exception;
        } catch (Throwable exception) {
            dev.turboism.core.runtime.work.FatalErrors.rethrowIfFatal(exception);
            throw resolutionFailure(alias, "Verified host field resolution failed safely.");
        }
    }

    /**
     * Invokes a verified zero-argument constructor without allocating an argument array.
     *
     * @param alias the verified selector alias
     * @return the constructed instance
     * @throws VerifiedAccessException when the alias is unknown or construction fails
     */
    public Object construct(final String alias) {
        final ConstructorCallSite site = resolveConstructorCallSite(constructorSelector(alias));
        if (site.parameterCount() != 0) {
            throw resolutionFailure(alias, "Verified host constructor resolution failed safely.");
        }
        try {
            return site.handle().invokeExact();
        } catch (InvocationTargetException exception) {
            throw handleConstructorInvocationFailure(alias, exception);
        } catch (Throwable failure) {
            dev.turboism.core.runtime.work.FatalErrors.rethrowIfFatal(failure);
            throw resolutionFailure(alias, "Verified host constructor resolution failed safely.");
        }
    }

    /**
     * Invokes a verified single-argument constructor without allocating an argument array.
     *
     * @param alias the verified selector alias
     * @param arg0 first argument matching the verified descriptor
     * @return the constructed instance
     * @throws VerifiedAccessException when the alias is unknown or construction fails
     */
    public Object construct(final String alias, final Object arg0) {
        final ConstructorCallSite site = resolveConstructorCallSite(constructorSelector(alias));
        if (site.parameterCount() != 1) {
            throw resolutionFailure(alias, "Verified host constructor resolution failed safely.");
        }
        try {
            return site.handle().invokeExact(arg0);
        } catch (InvocationTargetException exception) {
            throw handleConstructorInvocationFailure(alias, exception);
        } catch (Throwable failure) {
            dev.turboism.core.runtime.work.FatalErrors.rethrowIfFatal(failure);
            throw resolutionFailure(alias, "Verified host constructor resolution failed safely.");
        }
    }

    /**
     * Invokes a verified two-argument constructor without allocating an argument array.
     *
     * @param alias the verified selector alias
     * @param arg0 first argument matching the verified descriptor
     * @param arg1 second argument matching the verified descriptor
     * @return the constructed instance
     * @throws VerifiedAccessException when the alias is unknown or construction fails
     */
    public Object construct(final String alias, final Object arg0, final Object arg1) {
        final ConstructorCallSite site = resolveConstructorCallSite(constructorSelector(alias));
        if (site.parameterCount() != 2) {
            throw resolutionFailure(alias, "Verified host constructor resolution failed safely.");
        }
        try {
            return site.handle().invokeExact(arg0, arg1);
        } catch (InvocationTargetException exception) {
            throw handleConstructorInvocationFailure(alias, exception);
        } catch (Throwable failure) {
            dev.turboism.core.runtime.work.FatalErrors.rethrowIfFatal(failure);
            throw resolutionFailure(alias, "Verified host constructor resolution failed safely.");
        }
    }

    /**
     * Invokes a verified three-argument constructor without allocating an argument array.
     *
     * @param alias the verified selector alias
     * @param arg0 first argument matching the verified descriptor
     * @param arg1 second argument matching the verified descriptor
     * @param arg2 third argument matching the verified descriptor
     * @return the constructed instance
     * @throws VerifiedAccessException when the alias is unknown or construction fails
     */
    public Object construct(final String alias, final Object arg0, final Object arg1, final Object arg2) {
        final ConstructorCallSite site = resolveConstructorCallSite(constructorSelector(alias));
        if (site.parameterCount() != 3) {
            throw resolutionFailure(alias, "Verified host constructor resolution failed safely.");
        }
        try {
            return site.handle().invokeExact(arg0, arg1, arg2);
        } catch (InvocationTargetException exception) {
            throw handleConstructorInvocationFailure(alias, exception);
        } catch (Throwable failure) {
            dev.turboism.core.runtime.work.FatalErrors.rethrowIfFatal(failure);
            throw resolutionFailure(alias, "Verified host constructor resolution failed safely.");
        }
    }

    /**
     * Invokes a verified four-argument constructor without allocating an argument array.
     *
     * @param alias the verified selector alias
     * @param arg0 first argument matching the verified descriptor
     * @param arg1 second argument matching the verified descriptor
     * @param arg2 third argument matching the verified descriptor
     * @param arg3 fourth argument matching the verified descriptor
     * @return the constructed instance
     * @throws VerifiedAccessException when the alias is unknown or construction fails
     */
    public Object construct(
            final String alias, final Object arg0, final Object arg1, final Object arg2, final Object arg3) {
        final ConstructorCallSite site = resolveConstructorCallSite(constructorSelector(alias));
        if (site.parameterCount() != 4) {
            throw resolutionFailure(alias, "Verified host constructor resolution failed safely.");
        }
        try {
            return site.handle().invokeExact(arg0, arg1, arg2, arg3);
        } catch (InvocationTargetException exception) {
            throw handleConstructorInvocationFailure(alias, exception);
        } catch (Throwable failure) {
            dev.turboism.core.runtime.work.FatalErrors.rethrowIfFatal(failure);
            throw resolutionFailure(alias, "Verified host constructor resolution failed safely.");
        }
    }

    /**
     * Invokes a verified constructor.
     *
     * @param alias the verified selector alias
     * @param arguments arguments matching the verified descriptor; a {@code null} array is treated
     *     as no arguments
     * @return the constructed instance
     * @throws VerifiedAccessException when the alias is unknown or construction fails
     */
    public Object construct(final String alias, final Object... arguments) {
        final ConstructorCallSite site = resolveConstructorCallSite(constructorSelector(alias));
        return constructWithArray(site, alias, arguments);
    }

    private Object constructWithArray(final ConstructorCallSite site, final String alias, final Object[] arguments) {
        final int count = arguments == null ? 0 : arguments.length;
        if (count != site.parameterCount()) {
            throw resolutionFailure(alias, "Verified host constructor resolution failed safely.");
        }
        final MethodHandle handle = site.handle();
        try {
            return switch (count) {
                case 0 -> handle.invokeExact();
                case 1 -> handle.invokeExact(arguments[0]);
                case 2 -> handle.invokeExact(arguments[0], arguments[1]);
                case 3 -> handle.invokeExact(arguments[0], arguments[1], arguments[2]);
                case 4 -> handle.invokeExact(arguments[0], arguments[1], arguments[2], arguments[3]);
                default -> handle.invokeExact(arguments);
            };
        } catch (InvocationTargetException exception) {
            throw handleConstructorInvocationFailure(alias, exception);
        } catch (Throwable failure) {
            dev.turboism.core.runtime.work.FatalErrors.rethrowIfFatal(failure);
            throw resolutionFailure(alias, "Verified host constructor resolution failed safely.");
        }
    }

    private static VerifiedAccessException handleConstructorInvocationFailure(
            final String alias, final InvocationTargetException exception) {
        dev.turboism.core.runtime.work.FatalErrors.rethrowIfFatal(exception.getCause());
        return VerifiedAccessException.invocationFailure(
                alias, "Verified host constructor execution failed safely.", exception.getCause());
    }

    /**
     * Verifies that a field alias resolves against the attested host class without reading or
     * writing it.
     *
     * @param alias the verified field alias
     * @throws VerifiedAccessException when the alias is unknown, is not a field, or fails
     *     class/type/access verification
     */
    public void verifyField(final String alias) {
        resolveField(fieldSelector(alias));
    }

    /** Reads a verified instance field from the given target object. */
    public Object readField(final String alias, final Object target) {
        final StaticSelector selector = fieldSelector(alias);
        if ((selector.requiredAccessFlags() & StaticSelector.ACCESS_STATIC) != 0) {
            throw resolutionFailure(alias, "Verified alias is not an instance field.");
        }
        if (target == null) {
            throw resolutionFailure(alias, "Verified instance field target is unavailable.");
        }
        try {
            final MethodHandle getter = resolveInstanceFieldGetter(selector, target);
            return getter.invokeExact(target);
        } catch (VerifiedAccessException exception) {
            throw exception;
        } catch (Throwable exception) {
            dev.turboism.core.runtime.work.FatalErrors.rethrowIfFatal(exception);
            throw resolutionFailure(alias, "Verified host field resolution failed safely.");
        }
    }

    /**
     * Writes a verified instance field on the given target object.
     *
     * <p>Field writes are restricted to members the record pins as non-static and
     * non-final: the selector's forbidden flags must exclude {@code static} and
     * {@code final}, so a field that became immutable since review fails closed
     * before any write is attempted.</p>
     *
     * @param alias the verified field alias
     * @param target the instance to write on
     * @param value the new field value
     * @throws VerifiedAccessException when the alias is unknown, is not an instance
     *     field, is pinned static/final, or the write fails
     */
    public void writeField(final String alias, final Object target, final Object value) {
        final StaticSelector selector = fieldSelector(alias);
        if ((selector.requiredAccessFlags() & StaticSelector.ACCESS_STATIC) != 0) {
            throw resolutionFailure(alias, "Verified alias is not an instance field.");
        }
        if ((selector.forbiddenAccessFlags() & (StaticSelector.ACCESS_STATIC | ACC_FINAL))
                != (StaticSelector.ACCESS_STATIC | ACC_FINAL)) {
            throw resolutionFailure(alias, "Verified instance field is not pinned writable.");
        }
        if (target == null) {
            throw resolutionFailure(alias, "Verified instance field target is unavailable.");
        }
        try {
            final FieldWriteBinding binding = resolveInstanceFieldWriter(selector, target);
            if (!binding.owner().isInstance(target)) {
                throw resolutionFailure(alias, "Verified instance field target type does not match.");
            }
            if (binding.primitiveField() && value == null) {
                throw resolutionFailure(alias, "Verified host field resolution failed safely.");
            }
            try {
                binding.setter().invokeExact(target, value);
            } catch (ClassCastException wideningCandidate) {
                if (!binding.primitiveField()) {
                    throw wideningCandidate;
                }
                binding.field().set(target, value);
            }
        } catch (VerifiedAccessException exception) {
            throw exception;
        } catch (Throwable exception) {
            dev.turboism.core.runtime.work.FatalErrors.rethrowIfFatal(exception);
            throw resolutionFailure(alias, "Verified host field resolution failed safely.");
        }
    }

    /**
     * Creates a proxy for a verified functional host interface.
     *
     * <p>Used where a host method takes a callback: the proxy is created against the verified
     * interface rather than a guessed one, so an unverified shape cannot reach host code.</p>
     *
     * @param methodAlias the verified selector alias naming the host method
     * @param parameterIndex zero-based parameter index of the functional interface argument
     * @param callback the callback backing the proxy
     * @return a proxy implementing the verified interface
     * @throws VerifiedAccessException when the alias is unknown or the proxy cannot be created
     */
    public Object createFunctionalArgumentProxy(
            final String methodAlias, final int parameterIndex, final Function<Object, Object> callback) {
        return createFunctionalArgumentProxy(methodAlias, methodSelector(methodAlias), parameterIndex, callback);
    }

    /**
     * Invokes an existing host single-abstract-method callback whose interface type is declared at
     * {@code parameterIndex} of the verified method {@code methodAlias}.
     *
     * @param methodAlias verified method alias declaring the callback parameter type
     * @param parameterIndex zero-based parameter index of the callback interface
     * @param callbackTarget existing host callback instance to invoke (no-op when {@code null})
     * @return the callback's return value, or {@code null} when {@code callbackTarget} is null
     */
    public Object invokeFunctionalArgument(
            final String methodAlias, final int parameterIndex, final Object callbackTarget) {
        if (callbackTarget == null) {
            return null;
        }
        final StaticSelector selector = methodSelector(methodAlias);
        try {
            final MethodType type = resolveDescriptor(selector.descriptor());
            if (parameterIndex < 0 || parameterIndex >= type.parameterCount()) {
                throw resolutionFailure(methodAlias, "Verified host callback parameter index is out of range.");
            }
            final Class<?> callbackType = type.parameterType(parameterIndex);
            if (!callbackType.isInstance(callbackTarget)) {
                throw resolutionFailure(methodAlias, "Existing host callback does not match verified parameter type.");
            }
            final CallbackProxyMetadata metadata = resolveCallbackProxyMetadata(methodAlias, callbackType, 1);
            if (metadata.functionalMethod().getParameterCount() != 0) {
                throw resolutionFailure(methodAlias, "Verified host callback is not zero-argument.");
            }
            final MethodHandle zeroArgHandle = metadata.zeroArgHandle();
            if (zeroArgHandle == null) {
                throw resolutionFailure(methodAlias, "Chained host callback resolution failed safely.");
            }
            return zeroArgHandle.invokeExact(callbackTarget);
        } catch (InvocationTargetException failure) {
            dev.turboism.core.runtime.work.FatalErrors.rethrowIfFatal(failure.getCause());
            if (failure.getCause() instanceof RuntimeException runtime) {
                throw runtime;
            }
            throw resolutionFailure(methodAlias, "Chained host callback invocation failed.");
        } catch (VerifiedAccessException exception) {
            throw exception;
        } catch (Throwable exception) {
            dev.turboism.core.runtime.work.FatalErrors.rethrowIfFatal(exception);
            throw resolutionFailure(methodAlias, "Chained host callback resolution failed safely.");
        }
    }

    /**
     * Creates a host-classloader proxy for one exact parameter type in a verified constructor.
     */
    public Object createFunctionalConstructorArgumentProxy(
            final String constructorAlias, final int parameterIndex, final Function<Object, Object> callback) {
        return createFunctionalArgumentProxy(
                constructorAlias, constructorSelector(constructorAlias), parameterIndex, callback);
    }

    private Object createFunctionalArgumentProxy(
            final String alias,
            final StaticSelector selector,
            final int parameterIndex,
            final Function<Object, Object> callback) {
        Objects.requireNonNull(callback, "callback");
        try {
            final MethodType type = resolveDescriptor(selector.descriptor());
            if (parameterIndex < 0 || parameterIndex >= type.parameterCount()) {
                throw resolutionFailure(alias, "Verified host callback parameter index is out of range.");
            }
            return createFunctionalProxy(alias, type.parameterType(parameterIndex), callback);
        } catch (VerifiedAccessException exception) {
            throw exception;
        } catch (IllegalArgumentException | LinkageError exception) {
            throw resolutionFailure(alias, "Verified host callback parameter resolution failed safely.");
        }
    }

    /**
     * Creates a host-classloader proxy for one exactly verified single-abstract-method interface.
     *
     * <p>The callback receives the interface invocation's sole argument, or {@code null} for a
     * zero-argument method. Host interfaces with more than one abstract method or more than one
     * callback argument fail closed.</p>
     */
    public Object createFunctionalProxy(final String alias, final Function<Object, Object> callback) {
        Objects.requireNonNull(callback, "callback");
        final StaticSelector selector = classSelector(alias);
        return createFunctionalProxy(alias, resolveOwnerClass(selector), callback);
    }

    private Object createFunctionalProxy(
            final String alias, final Class<?> type, final Function<Object, Object> callback) {
        return createCallbackProxy(
                alias,
                type,
                1,
                arguments -> callback.apply(arguments == null || arguments.length == 0 ? null : arguments[0]));
    }

    /** Derives a two-argument notification interface from an exactly verified typed list getter. */
    public Object createBiFunctionalListElementProxy(
            final String alias, final java.util.function.BiFunction<Object, Object, Object> callback) {
        Objects.requireNonNull(callback, "callback");
        final StaticSelector selector = methodSelector(alias);
        final MethodType descriptor = resolveDescriptor(selector.descriptor());
        final Method getter = resolveInvocationMethod(selector);
        if (!matchesAccess(getter, selector)
                || descriptor.parameterCount() != 0
                || !java.util.List.class.isAssignableFrom(getter.getReturnType())
                || !(getter.getGenericReturnType() instanceof java.lang.reflect.ParameterizedType listType)
                || listType.getActualTypeArguments().length != 1
                || !(listType.getActualTypeArguments()[0] instanceof java.lang.reflect.ParameterizedType callbackType)
                || !(callbackType.getRawType() instanceof Class<?> type)) {
            throw resolutionFailure(alias, "Verified notification getter has no exact typed callback list.");
        }
        return createCallbackProxy(alias, type, 2, arguments -> callback.apply(arguments[0], arguments[1]));
    }

    private Object createCallbackProxy(
            final String alias, final Class<?> type, final int arity, final Function<Object[], Object> callback) {
        final CallbackProxyMetadata metadata = resolveCallbackProxyMetadata(alias, type, arity);
        final Method functionalMethod = metadata.functionalMethod();
        final InvocationHandler handler = (proxy, method, arguments) -> {
            if (method.getDeclaringClass() == Object.class) {
                return switch (method.getName()) {
                    case "toString" -> "VerifiedFunctionalProxy[" + alias + ']';
                    case "hashCode" -> System.identityHashCode(proxy);
                    case "equals" -> proxy == (arguments == null ? null : arguments[0]);
                    default ->
                        throw resolutionFailure(alias, "Unsupported Object method on verified host callback proxy.");
                };
            }
            if (!method.equals(functionalMethod)) {
                throw resolutionFailure(alias, "Verified host callback invoked an unexpected method.");
            }
            final Object result = callback.apply(arguments);
            return method.getReturnType() == void.class ? null : result;
        };
        final Constructor<?> proxyConstructor = metadata.proxyConstructor();
        if (proxyConstructor != null) {
            try {
                return proxyConstructor.newInstance(handler);
            } catch (InvocationTargetException failure) {
                dev.turboism.core.runtime.work.FatalErrors.rethrowIfFatal(failure.getCause());
                throw resolutionFailure(alias, "Verified host callback proxy instantiation failed safely.");
            } catch (InstantiationException | IllegalAccessException | IllegalArgumentException failure) {
                throw resolutionFailure(alias, "Verified host callback proxy instantiation failed safely.");
            }
        }
        return Proxy.newProxyInstance(hostClassLoader, new Class<?>[] {type}, handler);
    }

    private CallbackProxyMetadata resolveCallbackProxyMetadata(
            final String alias, final Class<?> type, final int arity) {
        final java.util.concurrent.ConcurrentMap<Class<?>, CallbackProxyMetadata> cache =
                arity == 1 ? unaryCallbackProxies : binaryCallbackProxies;
        final CallbackProxyMetadata cached = cache.get(type);
        if (cached != null) {
            return cached;
        }
        if (arity == 1 && type.getClassLoader() != hostClassLoader) {
            throw resolutionFailure(alias, "Verified host classloader attestation no longer matches.");
        }
        try {
            if (Class.forName(type.getName(), false, hostClassLoader) != type) {
                throw resolutionFailure(alias, "Verified host classloader attestation no longer matches.");
            }
        } catch (ClassNotFoundException failure) {
            throw resolutionFailure(alias, "Verified host callback class is unavailable.");
        }
        if (!type.isInterface()) {
            throw resolutionFailure(alias, "Verified host callback type is not an interface.");
        }
        final Method[] abstractMethods = Arrays.stream(type.getMethods())
                .filter(method -> Modifier.isAbstract(method.getModifiers()))
                .filter(method -> method.getDeclaringClass() != Object.class)
                .toArray(Method[]::new);
        if (abstractMethods.length != 1) {
            throw resolutionFailure(alias, "Verified host callback type is not a single-abstract-method interface.");
        }
        final Method functionalMethod = abstractMethods[0];
        if (functionalMethod.getParameterCount() > arity || (arity == 2 && functionalMethod.getParameterCount() != 2)) {
            throw resolutionFailure(alias, "Verified host callback method accepts too many arguments.");
        }
        final MethodHandle zeroArgHandle =
                functionalMethod.getParameterCount() == 0 ? resolveZeroArgCallbackHandle(functionalMethod) : null;
        final Constructor<?> proxyConstructor = resolveCallbackProxyConstructor(type);
        final CallbackProxyMetadata resolved =
                new CallbackProxyMetadata(functionalMethod, zeroArgHandle, proxyConstructor);
        final CallbackProxyMetadata existing = cache.putIfAbsent(type, resolved);
        return existing == null ? resolved : existing;
    }

    private static MethodHandle resolveZeroArgCallbackHandle(final Method functionalMethod) {
        try {
            Method targetMethod = functionalMethod;
            if (!Modifier.isPublic(functionalMethod.getDeclaringClass().getModifiers())
                    || !Modifier.isPublic(functionalMethod.getModifiers())) {
                // Open a fresh Method copy so the cached Method in CallbackProxyMetadata never has
                // its accessibility state mutated in place.
                targetMethod = VerifiedMethodCallSite.freshDeclaredMethodCopy(functionalMethod);
                if (targetMethod == null || !targetMethod.trySetAccessible()) {
                    return null;
                }
            }
            final MethodHandle unreflected = MethodHandles.lookup().unreflect(targetMethod);
            final MethodHandle guarded = MethodHandles.catchException(
                    unreflected,
                    Throwable.class,
                    VerifiedMethodCallSite.hostFailureWrapperFor(
                            unreflected.type().returnType()));
            return guarded.asType(MethodType.methodType(Object.class, Object.class));
        } catch (IllegalAccessException | LinkageError | RuntimeException unavailable) {
            return null;
        }
    }

    private Constructor<?> resolveCallbackProxyConstructor(final Class<?> type) {
        try {
            final Class<?> proxyClass = Proxy.newProxyInstance(
                            hostClassLoader, new Class<?>[] {type}, (proxy, method, arguments) -> null)
                    .getClass();
            final Constructor<?> constructor = ReflectAccess.publicConstructor(proxyClass, InvocationHandler.class);
            if (!constructor.canAccess(null) && !constructor.trySetAccessible()) {
                return null;
            }
            return constructor;
        } catch (NoSuchMethodException | SecurityException | IllegalArgumentException unavailable) {
            return null;
        }
    }

    private record CallbackProxyMetadata(
            Method functionalMethod, MethodHandle zeroArgHandle, Constructor<?> proxyConstructor) {}

    /** Checks a value only against the exact owner named by a verified class alias. */
    public boolean isInstance(final String alias, final Object value) {
        final StaticSelector selector = classSelector(alias);
        if (value == null) {
            return false;
        }
        return resolveOwnerClass(selector).isInstance(value);
    }

    /** Checks a value against the exact class named by a verified class alias without loading unused host classes. */
    public boolean isExactInstance(final String alias, final Object value) {
        final StaticSelector selector = classSelector(alias);
        if (value == null) {
            return false;
        }
        final Class<?> valueClass = value.getClass();
        if (valueClass.getClassLoader() != hostClassLoader) {
            return false;
        }
        return ownerBinaryName(selector).equals(valueClass.getName());
    }

    /**
     * Invokes a verified zero-argument instance method once without allocating an argument array.
     *
     * @param alias the verified selector alias
     * @param target the instance to invoke on
     * @return the call's result, or null for a void method
     * @throws VerifiedAccessException when the alias is unknown, is not an instance method, or
     *     the call fails
     */
    public Object invoke(final String alias, final Object target) {
        return resolveInstanceCallSite(alias, target).invoke(target);
    }

    /**
     * Invokes a verified single-argument instance method once without allocating an argument array.
     *
     * @param alias the verified selector alias
     * @param target the instance to invoke on
     * @param arg0 first argument matching the verified descriptor
     * @return the call's result, or null for a void method
     * @throws VerifiedAccessException when the alias is unknown, is not an instance method, or
     *     the call fails
     */
    public Object invoke(final String alias, final Object target, final Object arg0) {
        return resolveInstanceCallSite(alias, target).invoke(target, arg0);
    }

    /**
     * Invokes a verified two-argument instance method once without allocating an argument array.
     *
     * @param alias the verified selector alias
     * @param target the instance to invoke on
     * @param arg0 first argument matching the verified descriptor
     * @param arg1 second argument matching the verified descriptor
     * @return the call's result, or null for a void method
     * @throws VerifiedAccessException when the alias is unknown, is not an instance method, or
     *     the call fails
     */
    public Object invoke(final String alias, final Object target, final Object arg0, final Object arg1) {
        return resolveInstanceCallSite(alias, target).invoke(target, arg0, arg1);
    }

    /**
     * Invokes a verified three-argument instance method once without allocating an argument array.
     *
     * @param alias the verified selector alias
     * @param target the instance to invoke on
     * @param arg0 first argument matching the verified descriptor
     * @param arg1 second argument matching the verified descriptor
     * @param arg2 third argument matching the verified descriptor
     * @return the call's result, or null for a void method
     * @throws VerifiedAccessException when the alias is unknown, is not an instance method, or
     *     the call fails
     */
    public Object invoke(
            final String alias, final Object target, final Object arg0, final Object arg1, final Object arg2) {
        return resolveInstanceCallSite(alias, target).invoke(target, arg0, arg1, arg2);
    }

    /**
     * Invokes a verified four-argument instance method once without allocating an argument array.
     *
     * @param alias the verified selector alias
     * @param target the instance to invoke on
     * @param arg0 first argument matching the verified descriptor
     * @param arg1 second argument matching the verified descriptor
     * @param arg2 third argument matching the verified descriptor
     * @param arg3 fourth argument matching the verified descriptor
     * @return the call's result, or null for a void method
     * @throws VerifiedAccessException when the alias is unknown, is not an instance method, or
     *     the call fails
     */
    public Object invoke(
            final String alias,
            final Object target,
            final Object arg0,
            final Object arg1,
            final Object arg2,
            final Object arg3) {
        return resolveInstanceCallSite(alias, target).invoke(target, arg0, arg1, arg2, arg3);
    }

    /**
     * Invokes a verified instance method once.
     *
     * @param alias the verified selector alias
     * @param target the instance to invoke on
     * @param arguments arguments matching the verified descriptor; a {@code null} array is treated
     *     as no arguments
     * @return the call's result, or null for a void method
     * @throws VerifiedAccessException when the alias is unknown, is not an instance method, or
     *     the call fails
     */
    public Object invoke(final String alias, final Object target, final Object... arguments) {
        return resolveInstanceCallSite(alias, target).invoke(target, arguments);
    }

    private VerifiedMethodCallSite resolveInstanceCallSite(final String alias, final Object target) {
        final StaticSelector selector = methodSelector(alias);
        if ((selector.forbiddenAccessFlags() & StaticSelector.ACCESS_STATIC) == 0) {
            throw resolutionFailure(alias, "Verified alias is not an instance method.");
        }
        if (target == null) {
            throw resolutionFailure(alias, "Verified instance selector target is unavailable.");
        }
        return resolveInvocationCallSite(selector);
    }

    private StaticSelector methodSelector(final String alias) {
        final StaticSelector selector = selector(alias);
        if (selector.kind() != StaticSelector.Kind.METHOD) {
            throw resolutionFailure(alias, "Verified host selector is not an invocable method.");
        }
        return selector;
    }

    private StaticSelector fieldSelector(final String alias) {
        final StaticSelector selector = selector(alias);
        if (selector.kind() != StaticSelector.Kind.FIELD) {
            throw resolutionFailure(alias, "Verified host selector is not a field.");
        }
        return selector;
    }

    private StaticSelector constructorSelector(final String alias) {
        final StaticSelector selector = selector(alias);
        if (selector.kind() != StaticSelector.Kind.CONSTRUCTOR) {
            throw resolutionFailure(alias, "Verified host selector is not a constructor.");
        }
        return selector;
    }

    private StaticSelector classSelector(final String alias) {
        final StaticSelector selector = selector(alias);
        if (selector.kind() != StaticSelector.Kind.CLASS) {
            throw resolutionFailure(alias, "Verified host selector is not a class.");
        }
        return selector;
    }

    private StaticSelector selector(final String alias) {
        try {
            return accessPlan.selector(alias);
        } catch (IllegalArgumentException exception) {
            throw resolutionFailure(alias, "Verified host selector is unavailable in the access plan.");
        }
    }

    private VerifiedMethodCallSite bindResolved(final StaticSelector selector) {
        try {
            final Class<?> owner = resolveInvocationOwnerClass(selector);
            final MethodType type = resolveDescriptor(selector.descriptor());
            final Method method = declaredMethodFor(owner, selector, type);
            if (!method.getDeclaringClass().equals(owner)
                    || !method.getReturnType().equals(type.returnType())
                    || !matchesAccess(method, selector)) {
                throw resolutionFailure(
                        selector.alias(), "Verified host selector no longer matches its runtime member.");
            }
            return new VerifiedMethodCallSite(selector, method);
        } catch (VerifiedAccessException exception) {
            throw exception;
        } catch (NoSuchMethodException | IllegalArgumentException | LinkageError | SecurityException exception) {
            throw resolutionFailure(selector.alias(), "Verified host selector binding failed safely.");
        }
    }

    private Method resolveInvocationMethod(final StaticSelector selector) {
        try {
            final Class<?> owner = resolveInvocationOwnerClass(selector);
            final MethodType type = resolveDescriptor(selector.descriptor());
            final Method method = declaredMethodFor(owner, selector, type);
            if (!method.getDeclaringClass().equals(owner)
                    || !method.getReturnType().equals(type.returnType())
                    || !matchesAccess(method, selector)) {
                throw resolutionFailure(
                        selector.alias(), "Verified host selector no longer matches its runtime member.");
            }
            return method;
        } catch (VerifiedAccessException exception) {
            throw exception;
        } catch (NoSuchMethodException | IllegalArgumentException | LinkageError | SecurityException failure) {
            throw resolutionFailure(selector.alias(), "Verified host selector resolution failed safely.");
        }
    }

    /** Resolves full JVM identity, including covariant returns and compiler bridges. */
    private Method declaredMethodFor(final Class<?> owner, final StaticSelector selector, final MethodType type)
            throws NoSuchMethodException {
        final java.util.List<Method> declared =
                declaredMethodsByOwner.computeIfAbsent(owner, key -> java.util.List.of(key.getDeclaredMethods()));
        final int expectedCount = type.parameterCount();
        final Class<?> expectedReturn = type.returnType();
        final String expectedName = selector.memberName();
        for (int i = 0, size = declared.size(); i < size; i++) {
            final Method method = declared.get(i);
            if (method.getParameterCount() == expectedCount
                    && method.getName().equals(expectedName)
                    && method.getReturnType().equals(expectedReturn)
                    && parametersMatch(method.getParameterTypes(), type)) {
                return method;
            }
        }
        throw new NoSuchMethodException("no declared member matches the verified descriptor");
    }

    private static boolean parametersMatch(final Class<?>[] actual, final MethodType expected) {
        for (int i = 0; i < actual.length; i++) {
            if (!actual[i].equals(expected.parameterType(i))) {
                return false;
            }
        }
        return true;
    }

    private MethodType resolveDescriptor(final String descriptor) {
        final MethodType cached = descriptorTypes.get(descriptor);
        if (cached != null) {
            return cached;
        }
        return descriptorTypes.computeIfAbsent(
                descriptor, value -> MethodType.fromMethodDescriptorString(value, hostClassLoader));
    }

    private Field resolveField(final StaticSelector selector) {
        final Field cached = invocationFields.get(selector.alias());
        if (cached != null) {
            return cached;
        }
        return invocationFields.computeIfAbsent(selector.alias(), ignored -> resolveFieldUncached(selector));
    }

    private MethodHandle resolveStaticFieldGetter(final StaticSelector selector) {
        final MethodHandle cached = fieldGetters.get(selector.alias());
        if (cached != null) {
            return cached;
        }
        final Field field = resolveField(selector);
        if (!field.canAccess(null) && !field.trySetAccessible()) {
            throw resolutionFailure(selector.alias(), "Verified host field is not accessible.");
        }
        try {
            final MethodHandle handle =
                    MethodHandles.lookup().unreflectGetter(field).asType(MethodType.methodType(Object.class));
            final MethodHandle existing = fieldGetters.putIfAbsent(selector.alias(), handle);
            return existing != null ? existing : handle;
        } catch (IllegalAccessException | LinkageError | SecurityException exception) {
            throw resolutionFailure(selector.alias(), "Verified host field resolution failed safely.");
        }
    }

    private MethodHandle resolveInstanceFieldGetter(final StaticSelector selector, final Object target) {
        final MethodHandle cached = fieldGetters.get(selector.alias());
        if (cached != null) {
            return cached;
        }
        final Field field = resolveField(selector);
        if (!field.getDeclaringClass().isInstance(target)) {
            throw resolutionFailure(selector.alias(), "Verified host field resolution failed safely.");
        }
        if (!field.canAccess(target) && !field.trySetAccessible()) {
            throw resolutionFailure(selector.alias(), "Verified host field is not accessible.");
        }
        try {
            final MethodHandle handle = MethodHandles.lookup()
                    .unreflectGetter(field)
                    .asType(MethodType.methodType(Object.class, Object.class));
            final MethodHandle existing = fieldGetters.putIfAbsent(selector.alias(), handle);
            return existing != null ? existing : handle;
        } catch (IllegalAccessException | LinkageError | SecurityException exception) {
            throw resolutionFailure(selector.alias(), "Verified host field resolution failed safely.");
        }
    }

    private FieldWriteBinding resolveInstanceFieldWriter(final StaticSelector selector, final Object target) {
        final FieldWriteBinding cached = fieldWriters.get(selector.alias());
        if (cached != null) {
            return cached;
        }
        final Field field = resolveField(selector);
        final Class<?> owner = field.getDeclaringClass();
        if (!owner.isInstance(target)) {
            throw resolutionFailure(selector.alias(), "Verified instance field target type does not match.");
        }
        if (Modifier.isFinal(field.getModifiers())) {
            throw resolutionFailure(selector.alias(), "Verified host field is final.");
        }
        if (!field.canAccess(target) && !field.trySetAccessible()) {
            throw resolutionFailure(selector.alias(), "Verified host field is not accessible.");
        }
        try {
            final MethodHandle setter = MethodHandles.lookup()
                    .unreflectSetter(field)
                    .asType(MethodType.methodType(void.class, Object.class, Object.class));
            final FieldWriteBinding created =
                    new FieldWriteBinding(owner, field, field.getType().isPrimitive(), setter);
            final FieldWriteBinding existing = fieldWriters.putIfAbsent(selector.alias(), created);
            return existing != null ? existing : created;
        } catch (IllegalAccessException | LinkageError | SecurityException exception) {
            throw resolutionFailure(selector.alias(), "Verified host field resolution failed safely.");
        }
    }

    private record FieldWriteBinding(Class<?> owner, Field field, boolean primitiveField, MethodHandle setter) {}

    private Field resolveFieldUncached(final StaticSelector selector) {
        try {
            final Class<?> owner = resolveOwnerClass(selector);
            final Class<?> fieldType =
                    resolveDescriptor("()" + selector.descriptor()).returnType();
            Field field = null;
            for (final Field candidate : ReflectAccess.declaredFields(owner)) {
                if (candidate.getName().equals(selector.memberName())) {
                    field = candidate;
                    break;
                }
            }
            if (field == null) {
                throw new NoSuchFieldException(selector.memberName());
            }
            if (!field.getDeclaringClass().equals(owner)
                    || !field.getType().equals(fieldType)
                    || !matchesAccess(field.getModifiers(), selector)) {
                throw resolutionFailure(selector.alias(), "Verified host field no longer matches.");
            }
            return field;
        } catch (VerifiedAccessException exception) {
            throw exception;
        } catch (NoSuchFieldException | IllegalArgumentException | LinkageError | SecurityException exception) {
            throw resolutionFailure(selector.alias(), "Verified host field resolution failed safely.");
        }
    }

    private ConstructorCallSite resolveConstructorCallSite(final StaticSelector selector) {
        final ConstructorCallSite cached = constructorCallSites.get(selector.alias());
        if (cached != null) {
            return cached;
        }
        return constructorCallSites.computeIfAbsent(
                selector.alias(), ignored -> resolveConstructorCallSiteUncached(selector));
    }

    private ConstructorCallSite resolveConstructorCallSiteUncached(final StaticSelector selector) {
        try {
            final Class<?> owner = resolveOwnerClass(selector);
            final MethodType type = resolveDescriptor(selector.descriptor());
            if (!type.returnType().equals(void.class)) {
                throw resolutionFailure(selector.alias(), "Verified constructor descriptor must return void.");
            }
            Constructor<?> constructor = null;
            final int expectedCount = type.parameterCount();
            for (final Constructor<?> candidate : ReflectAccess.declaredConstructors(owner)) {
                if (candidate.getParameterCount() == expectedCount
                        && parametersMatch(candidate.getParameterTypes(), type)) {
                    constructor = candidate;
                    break;
                }
            }
            if (constructor == null) {
                throw new NoSuchMethodException("<init>");
            }
            if (!constructor.getDeclaringClass().equals(owner)
                    || !matchesAccess(constructor.getModifiers(), selector)) {
                throw resolutionFailure(selector.alias(), "Verified host constructor no longer matches.");
            }
            if (!constructor.canAccess(null)) {
                final int constructorModifiers = constructor.getModifiers();
                final boolean packagePrivateConstructor = !Modifier.isPublic(constructorModifiers)
                        && !Modifier.isProtected(constructorModifiers)
                        && !Modifier.isPrivate(constructorModifiers);
                if (!packagePrivateConstructor || !constructor.trySetAccessible()) {
                    throw resolutionFailure(selector.alias(), "Verified host constructor is not accessible.");
                }
            }
            if (Modifier.isAbstract(owner.getModifiers())) {
                throw resolutionFailure(selector.alias(), "Verified host constructor resolution failed safely.");
            }
            final MethodHandle unreflected = MethodHandles.lookup().unreflectConstructor(constructor);
            final MethodHandle guarded = MethodHandles.catchException(
                    unreflected,
                    Throwable.class,
                    VerifiedMethodCallSite.hostFailureWrapperFor(
                            unreflected.type().returnType()));
            final MethodHandle adapted;
            if (expectedCount <= VerifiedMethodCallSite.SPECIALIZED_MAX_ARITY) {
                adapted = guarded.asType(MethodType.genericMethodType(expectedCount));
            } else {
                adapted = guarded.asSpreader(Object[].class, expectedCount)
                        .asType(MethodType.methodType(Object.class, Object[].class));
            }
            return new ConstructorCallSite(adapted, expectedCount);
        } catch (VerifiedAccessException exception) {
            throw exception;
        } catch (NoSuchMethodException
                | IllegalAccessException
                | IllegalArgumentException
                | LinkageError
                | SecurityException exception) {
            throw resolutionFailure(selector.alias(), "Verified host constructor resolution failed safely.");
        }
    }

    private record ConstructorCallSite(MethodHandle handle, int parameterCount) {}

    private String ownerBinaryName(final StaticSelector selector) {
        return ownerBinaryNames.computeIfAbsent(selector.ownerInternalName(), name -> name.replace('/', '.'));
    }

    private Class<?> resolveInvocationOwnerClass(final StaticSelector selector) {
        final String ownerInternalName = selector.ownerInternalName();
        final Class<?> cached = ownerClasses.get(ownerInternalName);
        if (cached != null) {
            return cached;
        }
        try {
            final Class<?> owner = Class.forName(ownerBinaryName(selector), false, hostClassLoader);
            final ClassLoader ownerLoader = owner.getClassLoader();
            if (ownerLoader == hostClassLoader) {
                ownerClasses.putIfAbsent(ownerInternalName, owner);
                return owner;
            }
            if (ownerLoader == null) {
                return owner;
            }
            throw resolutionFailure(selector.alias(), "Verified host classloader attestation no longer matches.");
        } catch (VerifiedAccessException exception) {
            throw exception;
        } catch (ClassNotFoundException | LinkageError | SecurityException exception) {
            throw resolutionFailure(selector.alias(), "Verified host selector resolution failed safely.");
        }
    }

    private Class<?> resolveOwnerClass(final StaticSelector selector) {
        final Class<?> cached = ownerClasses.get(selector.ownerInternalName());
        if (cached != null) {
            return cached;
        }
        return ownerClasses.computeIfAbsent(
                selector.ownerInternalName(), ignored -> resolveOwnerClassUncached(selector));
    }

    private Class<?> resolveOwnerClassUncached(final StaticSelector selector) {
        try {
            final Class<?> owner = Class.forName(ownerBinaryName(selector), false, hostClassLoader);
            if (owner.getClassLoader() != hostClassLoader) {
                throw resolutionFailure(selector.alias(), "Verified host classloader attestation no longer matches.");
            }
            return owner;
        } catch (VerifiedAccessException exception) {
            throw exception;
        } catch (ClassNotFoundException | LinkageError | SecurityException exception) {
            throw resolutionFailure(selector.alias(), "Verified host class resolution failed safely.");
        }
    }

    private VerifiedMethodCallSite resolveInvocationCallSite(final StaticSelector selector) {
        final VerifiedMethodCallSite cached = invocationCallSites.get(selector.alias());
        if (cached != null) {
            return cached;
        }
        try {
            return invocationCallSites.computeIfAbsent(
                    selector.alias(),
                    ignored -> VerifiedMethodCallSite.forResolver(selector, resolveInvocationMethod(selector)));
        } catch (VerifiedAccessException exception) {
            throw exception;
        } catch (IllegalArgumentException | LinkageError | SecurityException exception) {
            throw resolutionFailure(selector.alias(), "Verified host selector resolution failed safely.");
        }
    }

    private static VerifiedAccessException resolutionFailure(final String alias, final String message) {
        return new VerifiedAccessException(alias, VerifiedAccessException.FailureKind.RESOLUTION, message, null);
    }

    private static boolean matchesAccess(final Method method, final StaticSelector selector) {
        return matchesAccess(method.getModifiers(), selector);
    }

    private static boolean matchesAccess(final int modifiers, final StaticSelector selector) {
        return (!requires(selector, StaticSelector.ACCESS_PUBLIC) || Modifier.isPublic(modifiers))
                && (!requires(selector, StaticSelector.ACCESS_PRIVATE) || Modifier.isPrivate(modifiers))
                && (!requires(selector, StaticSelector.ACCESS_PROTECTED) || Modifier.isProtected(modifiers))
                && (!requires(selector, StaticSelector.ACCESS_STATIC) || Modifier.isStatic(modifiers))
                && (!forbids(selector, StaticSelector.ACCESS_STATIC) || !Modifier.isStatic(modifiers));
    }

    private static boolean requires(final StaticSelector selector, final int flag) {
        return (selector.requiredAccessFlags() & flag) == flag;
    }

    private static boolean forbids(final StaticSelector selector, final int flag) {
        return (selector.forbiddenAccessFlags() & flag) == flag;
    }
}
