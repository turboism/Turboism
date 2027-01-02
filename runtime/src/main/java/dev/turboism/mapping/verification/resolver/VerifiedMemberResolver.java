package dev.turboism.mapping.verification.resolver;

import dev.turboism.mapping.verification.contract.StaticSelector;
import java.lang.invoke.MethodHandle;
import java.lang.reflect.Constructor;
import java.lang.reflect.Field;
import java.lang.reflect.Modifier;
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
    private final VerifiedMemberBindingSupport binding;
    private final VerifiedFunctionalProxyFactory proxyFactory;

    /**
     * Creates a member resolver bound to a verified access plan and host class loader.
     *
     * @param accessPlan verified access plan authorizing member resolution
     * @param hostClassLoader host class loader used to resolve classes and members
     */
    public VerifiedMemberResolver(final VerifiedAccessPlan accessPlan, final ClassLoader hostClassLoader) {
        this.accessPlan = Objects.requireNonNull(accessPlan, "accessPlan");
        this.hostClassLoader = Objects.requireNonNull(hostClassLoader, "hostClassLoader");
        this.binding = new VerifiedMemberBindingSupport(this.hostClassLoader);
        this.proxyFactory = new VerifiedFunctionalProxyFactory(this.hostClassLoader, this.binding);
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

    /**
     * Checks whether one additive feature is fully covered by this verified plan.
     *
     * @param adapterSliceId the adapter slice id
     * @param capabilityId the capability id
     * @param aliases the aliases
     * @return {@code true} if authorizes feature succeeds
     */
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
     *
     * @return the admitted cubism version
     */
    public String admittedCubismVersion() {
        return accessPlan.admittedCubismVersion();
    }

    /**
     * Returns whether this resolver was admitted through structural
     * compatibility probing rather than exact reviewed-artifact admission.
     * A compatibility-bound resolver has passed selector-level static
     * verification only; it is not real-host validation evidence.
     *
     * @return {@code true} if is compatibility binding
     */
    public boolean isCompatibilityBinding() {
        return accessPlan.bindingMode() == VerifiedAccessPlan.BindingMode.COMPATIBLE;
    }

    /**
     * Returns the defining classloader attested by this resolver without exposing host members.
     *
     * @return the host class loader
     */
    public ClassLoader hostClassLoader() {
        return hostClassLoader;
    }

    /**
     * Returns the exact verified selector tuple for runtime-owned instrumentation.
     *
     * @param alias the alias
     * @return the verified selector
     */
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
            throw VerifiedMemberBindingSupport.resolutionFailure(alias, "Verified alias is not a static method.");
        }
        return binding.bindResolved(selector);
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
            throw VerifiedMemberBindingSupport.resolutionFailure(alias, "Verified alias is not an instance method.");
        }
        return binding.bindResolved(selector);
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
            throw VerifiedMemberBindingSupport.resolutionFailure(alias, "Verified alias is not an instance field.");
        }
        final Field field = binding.resolveField(selector);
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
            throw VerifiedMemberBindingSupport.resolutionFailure(alias, "Verified alias is not an instance field.");
        }
        if ((selector.forbiddenAccessFlags() & (StaticSelector.ACCESS_STATIC | ACC_FINAL))
                != (StaticSelector.ACCESS_STATIC | ACC_FINAL)) {
            throw VerifiedMemberBindingSupport.resolutionFailure(
                    alias, "Verified instance field is not pinned writable.");
        }
        final Field field = binding.resolveField(selector);
        if (Modifier.isFinal(field.getModifiers())) {
            throw VerifiedMemberBindingSupport.resolutionFailure(alias, "Verified host field is final.");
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
            throw VerifiedMemberBindingSupport.resolutionFailure(alias, "Verified alias is not a static field.");
        }
        final Field field = binding.resolveField(selector);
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
        final Class<?> owner = binding.resolveOwnerClass(selector);
        return new VerifiedClassCheck(selector, owner, hostClassLoader);
    }

    /**
     * Binds a verified host constructor for repeated instantiation.
     *
     * @param alias the verified constructor selector alias
     * @return a constructor call site bound to the resolved host constructor
     * @throws VerifiedAccessException when the alias is unknown, is not a constructor, or fails
     *     class/signature/access verification
     */
    public VerifiedConstructorCallSite bindConstructor(final String alias) {
        final StaticSelector selector = constructorSelector(alias);
        final Constructor<?> constructor = binding.resolveConstructor(selector);
        return new VerifiedConstructorCallSite(selector, constructor);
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
            throw VerifiedMemberBindingSupport.resolutionFailure(alias, "Verified alias is not a static method.");
        }
        return binding.resolveInvocationCallSite(selector);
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
            throw VerifiedMemberBindingSupport.resolutionFailure(alias, "Verified alias is not a static field.");
        }
        try {
            final MethodHandle getter = binding.resolveStaticFieldGetter(selector);
            return getter.invokeExact();
        } catch (VerifiedAccessException exception) {
            throw exception;
        } catch (Throwable exception) {
            dev.turboism.core.runtime.work.FatalErrors.rethrowIfFatal(exception);
            throw VerifiedMemberBindingSupport.resolutionFailure(
                    alias, "Verified host field resolution failed safely.");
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
        return binding.resolveConstructorCallSite(constructorSelector(alias)).construct();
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
        return binding.resolveConstructorCallSite(constructorSelector(alias)).construct(arg0);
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
        return binding.resolveConstructorCallSite(constructorSelector(alias)).construct(arg0, arg1);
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
        return binding.resolveConstructorCallSite(constructorSelector(alias)).construct(arg0, arg1, arg2);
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
        return binding.resolveConstructorCallSite(constructorSelector(alias)).construct(arg0, arg1, arg2, arg3);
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
        return binding.resolveConstructorCallSite(constructorSelector(alias)).construct(arguments);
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
        binding.resolveField(fieldSelector(alias));
    }

    /**
     * Reads a verified instance field from the given target object.
     *
     * @param alias the alias
     * @param target the target
     * @return the read field
     */
    public Object readField(final String alias, final Object target) {
        final StaticSelector selector = fieldSelector(alias);
        if ((selector.requiredAccessFlags() & StaticSelector.ACCESS_STATIC) != 0) {
            throw VerifiedMemberBindingSupport.resolutionFailure(alias, "Verified alias is not an instance field.");
        }
        if (target == null) {
            throw VerifiedMemberBindingSupport.resolutionFailure(
                    alias, "Verified instance field target is unavailable.");
        }
        try {
            final MethodHandle getter = binding.resolveInstanceFieldGetter(selector, target);
            return getter.invokeExact(target);
        } catch (VerifiedAccessException exception) {
            throw exception;
        } catch (Throwable exception) {
            dev.turboism.core.runtime.work.FatalErrors.rethrowIfFatal(exception);
            throw VerifiedMemberBindingSupport.resolutionFailure(
                    alias, "Verified host field resolution failed safely.");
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
            throw VerifiedMemberBindingSupport.resolutionFailure(alias, "Verified alias is not an instance field.");
        }
        if ((selector.forbiddenAccessFlags() & (StaticSelector.ACCESS_STATIC | ACC_FINAL))
                != (StaticSelector.ACCESS_STATIC | ACC_FINAL)) {
            throw VerifiedMemberBindingSupport.resolutionFailure(
                    alias, "Verified instance field is not pinned writable.");
        }
        if (target == null) {
            throw VerifiedMemberBindingSupport.resolutionFailure(
                    alias, "Verified instance field target is unavailable.");
        }
        try {
            final VerifiedMemberBindingSupport.FieldWriteBinding writeBinding =
                    binding.resolveInstanceFieldWriter(selector, target);
            if (!writeBinding.owner().isInstance(target)) {
                throw VerifiedMemberBindingSupport.resolutionFailure(
                        alias, "Verified instance field target type does not match.");
            }
            if (writeBinding.primitiveField() && value == null) {
                throw VerifiedMemberBindingSupport.resolutionFailure(
                        alias, "Verified host field resolution failed safely.");
            }
            try {
                writeBinding.setter().invokeExact(target, value);
            } catch (ClassCastException wideningCandidate) {
                if (!writeBinding.primitiveField()) {
                    throw wideningCandidate;
                }
                writeBinding.field().set(target, value);
            }
        } catch (VerifiedAccessException exception) {
            throw exception;
        } catch (Throwable exception) {
            dev.turboism.core.runtime.work.FatalErrors.rethrowIfFatal(exception);
            throw VerifiedMemberBindingSupport.resolutionFailure(
                    alias, "Verified host field resolution failed safely.");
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
        return proxyFactory.createFunctionalArgumentProxy(
                methodAlias, methodSelector(methodAlias), parameterIndex, callback);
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
        return proxyFactory.invokeFunctionalArgument(
                methodAlias, methodSelector(methodAlias), parameterIndex, callbackTarget);
    }

    /**
     * Creates a host-classloader proxy for one exact parameter type in a verified constructor.
     *
     * @param constructorAlias the constructor alias
     * @param parameterIndex the parameter index
     * @param callback the callback
     * @return the created functional constructor argument proxy
     */
    public Object createFunctionalConstructorArgumentProxy(
            final String constructorAlias, final int parameterIndex, final Function<Object, Object> callback) {
        return proxyFactory.createFunctionalArgumentProxy(
                constructorAlias, constructorSelector(constructorAlias), parameterIndex, callback);
    }

    /**
     * Creates a host-classloader proxy for one exactly verified single-abstract-method interface.
     *
     * @param alias the alias
     * @param callback the callback
     * @return the created functional proxy
     */
    public Object createFunctionalProxy(final String alias, final Function<Object, Object> callback) {
        Objects.requireNonNull(callback, "callback");
        final StaticSelector selector = classSelector(alias);
        return proxyFactory.createFunctionalProxy(alias, binding.resolveOwnerClass(selector), callback);
    }

    /**
     * Creates a host-classloader proxy for one verified two-argument single-abstract-method
     * interface whose sole method accepts two reference parameters.
     *
     * @param alias the alias
     * @param callback the callback
     * @return the created bi-functional proxy
     */
    public Object createBiFunctionalListElementProxy(
            final String alias, final java.util.function.BiFunction<Object, Object, Object> callback) {
        return proxyFactory.createBiFunctionalListElementProxy(alias, methodSelector(alias), callback);
    }

    /**
     * Checks a value only against the exact owner named by a verified class alias.
     *
     * @param alias the alias
     * @param value the value
     * @return {@code true} if is instance
     */
    public boolean isInstance(final String alias, final Object value) {
        final StaticSelector selector = classSelector(alias);
        if (value == null) {
            return false;
        }
        return binding.resolveOwnerClass(selector).isInstance(value);
    }

    /**
     * Checks a value against the exact class named by a verified class alias without loading unused host classes.
     *
     * @param alias the alias
     * @param value the value
     * @return {@code true} if is exact instance
     */
    public boolean isExactInstance(final String alias, final Object value) {
        final StaticSelector selector = classSelector(alias);
        if (value == null) {
            return false;
        }
        final Class<?> valueClass = value.getClass();
        if (valueClass.getClassLoader() != hostClassLoader) {
            return false;
        }
        return binding.ownerBinaryName(selector).equals(valueClass.getName());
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
            throw VerifiedMemberBindingSupport.resolutionFailure(alias, "Verified alias is not an instance method.");
        }
        if (target == null) {
            throw VerifiedMemberBindingSupport.resolutionFailure(
                    alias, "Verified instance selector target is unavailable.");
        }
        return binding.resolveInvocationCallSite(selector);
    }

    private StaticSelector methodSelector(final String alias) {
        final StaticSelector selector = selector(alias);
        if (selector.kind() != StaticSelector.Kind.METHOD) {
            throw VerifiedMemberBindingSupport.resolutionFailure(
                    alias, "Verified host selector is not an invocable method.");
        }
        return selector;
    }

    private StaticSelector fieldSelector(final String alias) {
        final StaticSelector selector = selector(alias);
        if (selector.kind() != StaticSelector.Kind.FIELD) {
            throw VerifiedMemberBindingSupport.resolutionFailure(alias, "Verified host selector is not a field.");
        }
        return selector;
    }

    private StaticSelector constructorSelector(final String alias) {
        final StaticSelector selector = selector(alias);
        if (selector.kind() != StaticSelector.Kind.CONSTRUCTOR) {
            throw VerifiedMemberBindingSupport.resolutionFailure(alias, "Verified host selector is not a constructor.");
        }
        return selector;
    }

    private StaticSelector classSelector(final String alias) {
        final StaticSelector selector = selector(alias);
        if (selector.kind() != StaticSelector.Kind.CLASS) {
            throw VerifiedMemberBindingSupport.resolutionFailure(alias, "Verified host selector is not a class.");
        }
        return selector;
    }

    private StaticSelector selector(final String alias) {
        try {
            return accessPlan.selector(alias);
        } catch (IllegalArgumentException exception) {
            throw VerifiedMemberBindingSupport.resolutionFailure(
                    alias, "Verified host selector is unavailable in the access plan.");
        }
    }
}
