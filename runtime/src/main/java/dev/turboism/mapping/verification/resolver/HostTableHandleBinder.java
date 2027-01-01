package dev.turboism.mapping.verification.resolver;

import dev.turboism.core.reflect.HostClassCache;
import dev.turboism.core.reflect.HostHandles;
import dev.turboism.mapping.verification.contract.HostBindingTable;
import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodType;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Declarative binding entry point that resolves {@link HostHandles} class and member handles from
 * a verified {@link HostBindingTable}.
 *
 * <p>All production adapters bind host classes, methods, constructors, and fields through this
 * class rather than passing string literals directly to {@link HostHandles}. Every binding id
 * resolves against a JSON table statically verified over all reviewed Cubism Editor JARs.</p>
 *
 * <p>Resolution is one-shot during adapter initialization and preserves {@link HostHandles}'s
 * explicit {@link HostHandles.HostMemberRefused} semantics without polling or timers.</p>
 */
public final class HostTableHandleBinder {

    private final HostBindingTable.Table table;
    private final String cubismVersion;
    private final ClassLoader loader;
    private final Map<String, Class<?>> classCache = new ConcurrentHashMap<>();

    private HostTableHandleBinder(
            final HostBindingTable.Table table, final String cubismVersion, final ClassLoader loader) {
        this.table = Objects.requireNonNull(table, "table");
        this.cubismVersion = cubismVersion;
        this.loader = loader;
    }

    /**
     * Creates a binder backed by {@code tableName} for a specific reviewed Cubism Editor version.
     *
     * @param tableName resource base name under {@code dev/turboism/mapping/host-bindings/}
     * @param cubismVersion reviewed Cubism Editor version (e.g. {@code "5.3.05"})
     * @param loader host class loader
     * @return a new binder scoped to {@code cubismVersion} and {@code loader}
     */
    public static HostTableHandleBinder forVersion(
            final String tableName, final String cubismVersion, final ClassLoader loader) {
        Objects.requireNonNull(cubismVersion, "cubismVersion");
        return new HostTableHandleBinder(HostBindingTable.load(tableName), cubismVersion, loader);
    }

    /**
     * Creates a binder backed by {@code tableName} when only the host {@link ClassLoader} is known.
     *
     * <p>Bindings whose signatures do not vary across versions resolve directly; version-varying
     * bindings try their distinct reviewed specifications in latest-first order against
     * {@code loader}, and optional bindings degrade cleanly to {@code null} when absent.</p>
     *
     * @param tableName resource base name under {@code dev/turboism/mapping/host-bindings/}
     * @param loader host class loader
     * @return a new binder scoped to {@code loader}
     */
    public static HostTableHandleBinder forLoader(final String tableName, final ClassLoader loader) {
        return new HostTableHandleBinder(HostBindingTable.load(tableName), null, loader);
    }

    /**
     * Creates a binder against an in-memory table (for unit tests).
     *
     * @param table parsed host-binding table
     * @param cubismVersion optional reviewed Cubism version, or {@code null} for loader-probed resolution
     * @param loader host class loader
     * @return a new binder scoped to {@code table} and {@code loader}
     */
    public static HostTableHandleBinder forTable(
            final HostBindingTable.Table table, final String cubismVersion, final ClassLoader loader) {
        return new HostTableHandleBinder(table, cubismVersion, loader);
    }

    /**
     * Returns the resolved JVM descriptor declared under {@code id} in this table.
     *
     * @param id descriptor key declared in the table's {@code descriptors} block
     * @return resolved JVM descriptor string
     */
    public String descriptor(final String id) {
        return cubismVersion != null ? table.descriptor(cubismVersion, id) : table.baselineDescriptor(id);
    }

    /**
     * Resolves the declared member name for {@code bindingId}.
     *
     * @param bindingId binding key declared in the table's {@code bindings} block
     * @return resolved member name string
     */
    public String memberName(final String bindingId) {
        if (cubismVersion != null) {
            return table.requireBinding(cubismVersion, bindingId).member();
        }
        return table.bindingCandidates(bindingId).get(0).member();
    }

    /**
     * Loads a required host class declared under {@code alias}.
     *
     * @param alias class alias in the table's {@code classes} block
     * @return the loaded host class
     * @throws HostHandles.HostMemberRefused when the class cannot be loaded
     * @throws IllegalStateException when the table declares no class entry or candidates for {@code alias}
     */
    public Class<?> loadClass(final String alias) throws HostHandles.HostMemberRefused {
        if (cubismVersion != null) {
            final HostBindingTable.ClassSpec spec = table.requireClass(cubismVersion, alias);
            return loadInternalName(spec.internalName());
        }
        final List<HostBindingTable.ClassSpec> candidates = table.classCandidates(alias);
        HostHandles.HostMemberRefused lastRefusal = null;
        for (final HostBindingTable.ClassSpec spec : candidates) {
            try {
                return loadInternalName(spec.internalName());
            } catch (final HostHandles.HostMemberRefused refused) {
                lastRefusal = refused;
            }
        }
        if (lastRefusal != null) {
            throw lastRefusal;
        }
        throw new IllegalStateException(
                "host binding table '" + table.name() + "' has no candidates for class '" + alias + "'");
    }

    /**
     * Loads an optional host class declared under {@code alias}, returning {@code null} when absent
     * for the active version or unloadable.
     *
     * @param alias class alias in the table's {@code classes} block
     * @return the loaded host class, or {@code null} when unavailable
     */
    public Class<?> optionalClass(final String alias) {
        if (cubismVersion != null) {
            final Optional<HostBindingTable.ClassSpec> spec = table.optionalClass(cubismVersion, alias);
            if (spec.isEmpty()) {
                return null;
            }
            try {
                return loadInternalName(spec.get().internalName());
            } catch (final HostHandles.HostMemberRefused refused) {
                return null;
            }
        }
        for (final HostBindingTable.ClassSpec spec : table.classCandidates(alias)) {
            try {
                return loadInternalName(spec.internalName());
            } catch (final HostHandles.HostMemberRefused ignored) {
                // Try next version candidate.
            }
        }
        return null;
    }

    /**
     * Resolves a required instance method binding declared under {@code bindingId}.
     *
     * @param bindingId binding key in the table's {@code bindings} block
     * @param shape adapted {@link MethodType} required by the caller
     * @return bound {@link MethodHandle}
     * @throws HostHandles.HostMemberRefused when the owner or member cannot be bound
     */
    public MethodHandle virtual(final String bindingId, final MethodType shape) throws HostHandles.HostMemberRefused {
        return bindHandle(null, bindingId, HostBindingTable.MemberKind.VIRTUAL, shape, false);
    }

    /**
     * Resolves a required instance method binding against an already-loaded {@code owner}.
     *
     * @param owner already-loaded host owner class
     * @param bindingId binding key in the table's {@code bindings} block
     * @param shape adapted {@link MethodType} required by the caller
     * @return bound {@link MethodHandle}
     * @throws HostHandles.HostMemberRefused when the member cannot be bound
     */
    public MethodHandle virtual(final Class<?> owner, final String bindingId, final MethodType shape)
            throws HostHandles.HostMemberRefused {
        Objects.requireNonNull(owner, "owner");
        return bindHandle(owner, bindingId, HostBindingTable.MemberKind.VIRTUAL, shape, false);
    }

    /**
     * Resolves an optional instance method binding, returning {@code null} if absent in this version.
     *
     * @param bindingId binding key in the table's {@code bindings} block
     * @param shape adapted {@link MethodType} required by the caller
     * @return bound {@link MethodHandle}, or {@code null} when absent
     * @throws HostHandles.HostMemberRefused when binding is refused for a non-absence reason
     */
    public MethodHandle optionalVirtual(final String bindingId, final MethodType shape)
            throws HostHandles.HostMemberRefused {
        return bindHandle(null, bindingId, HostBindingTable.MemberKind.VIRTUAL, shape, true);
    }

    /**
     * Resolves an optional instance method binding against an already-loaded {@code owner}.
     *
     * @param owner already-loaded host owner class
     * @param bindingId binding key in the table's {@code bindings} block
     * @param shape adapted {@link MethodType} required by the caller
     * @return bound {@link MethodHandle}, or {@code null} when absent
     * @throws HostHandles.HostMemberRefused when binding is refused for a non-absence reason
     */
    public MethodHandle optionalVirtual(final Class<?> owner, final String bindingId, final MethodType shape)
            throws HostHandles.HostMemberRefused {
        Objects.requireNonNull(owner, "owner");
        return bindHandle(owner, bindingId, HostBindingTable.MemberKind.VIRTUAL, shape, true);
    }

    /**
     * Resolves a zero-argument reference-returning instance method binding against an
     * already-loaded {@code owner}, trying the exact verified descriptor first and falling back to
     * a same-named zero-argument reference overload for narrowed or external return types.
     *
     * @param owner already-loaded host or external owner class
     * @param bindingId binding key in the table's {@code bindings} block
     * @param shape adapted {@link MethodType} required by the caller
     * @param excludeList whether to skip overloads returning {@link java.util.List}
     * @return bound handle paired with the discovered declared return type
     * @throws HostHandles.HostMemberRefused when no matching method can be bound
     */
    public HostHandles.ResolvedMethod virtualZeroArgReference(
            final Class<?> owner, final String bindingId, final MethodType shape, final boolean excludeList)
            throws HostHandles.HostMemberRefused {
        Objects.requireNonNull(owner, "owner");
        Objects.requireNonNull(bindingId, "bindingId");
        Objects.requireNonNull(shape, "shape");
        final HostBindingTable.BindingSpec spec = resolveSingleSpec(bindingId, HostBindingTable.MemberKind.VIRTUAL);
        return HostHandles.virtualZeroArgReference(owner, spec.member(), spec.descriptor(), shape, excludeList);
    }

    /**
     * Resolves a zero-argument reference-returning static method binding against an already-loaded
     * {@code owner}, trying the exact verified descriptor first and falling back to a same-named
     * zero-argument static reference overload for external return types.
     *
     * @param owner already-loaded host or external owner class
     * @param bindingId binding key in the table's {@code bindings} block
     * @param shape adapted {@link MethodType} required by the caller
     * @return bound handle paired with the discovered declared return type
     * @throws HostHandles.HostMemberRefused when no matching method can be bound
     */
    public HostHandles.ResolvedMethod staticZeroArgReference(
            final Class<?> owner, final String bindingId, final MethodType shape) throws HostHandles.HostMemberRefused {
        Objects.requireNonNull(owner, "owner");
        Objects.requireNonNull(bindingId, "bindingId");
        Objects.requireNonNull(shape, "shape");
        final HostBindingTable.BindingSpec spec = resolveSingleSpec(bindingId, HostBindingTable.MemberKind.STATIC_CALL);
        return HostHandles.staticZeroArgReference(owner, spec.member(), spec.descriptor(), shape);
    }

    private HostBindingTable.BindingSpec resolveSingleSpec(
            final String bindingId, final HostBindingTable.MemberKind expectedKind) {
        final HostBindingTable.BindingSpec spec;
        if (cubismVersion != null) {
            spec = table.requireBinding(cubismVersion, bindingId);
        } else {
            final List<HostBindingTable.BindingSpec> candidates = table.bindingCandidates(bindingId);
            if (candidates.isEmpty()) {
                throw new IllegalStateException(
                        "host binding table '" + table.name() + "' has no candidates for binding '" + bindingId + "'");
            }
            spec = candidates.get(0);
        }
        if (spec.kind() != expectedKind) {
            throw new IllegalStateException("binding '" + bindingId + "' in table '" + table.name() + "' has kind "
                    + spec.kind().jsonName() + " but caller requested " + expectedKind.jsonName());
        }
        return spec;
    }

    /**
     * Resolves a required static method binding declared under {@code bindingId}.
     *
     * @param bindingId binding key in the table's {@code bindings} block
     * @param shape adapted {@link MethodType} required by the caller
     * @return bound {@link MethodHandle}
     * @throws HostHandles.HostMemberRefused when the owner or member cannot be bound
     */
    public MethodHandle staticCall(final String bindingId, final MethodType shape)
            throws HostHandles.HostMemberRefused {
        return bindHandle(null, bindingId, HostBindingTable.MemberKind.STATIC_CALL, shape, false);
    }

    /**
     * Resolves a required static method binding against an already-loaded {@code owner}.
     *
     * @param owner already-loaded host owner class
     * @param bindingId binding key in the table's {@code bindings} block
     * @param shape adapted {@link MethodType} required by the caller
     * @return bound {@link MethodHandle}
     * @throws HostHandles.HostMemberRefused when the member cannot be bound
     */
    public MethodHandle staticCall(final Class<?> owner, final String bindingId, final MethodType shape)
            throws HostHandles.HostMemberRefused {
        Objects.requireNonNull(owner, "owner");
        return bindHandle(owner, bindingId, HostBindingTable.MemberKind.STATIC_CALL, shape, false);
    }

    /**
     * Resolves an optional static method binding, returning {@code null} if absent in this version.
     *
     * @param bindingId binding key in the table's {@code bindings} block
     * @param shape adapted {@link MethodType} required by the caller
     * @return bound {@link MethodHandle}, or {@code null} when absent
     * @throws HostHandles.HostMemberRefused when binding is refused for a non-absence reason
     */
    public MethodHandle optionalStaticCall(final String bindingId, final MethodType shape)
            throws HostHandles.HostMemberRefused {
        return bindHandle(null, bindingId, HostBindingTable.MemberKind.STATIC_CALL, shape, true);
    }

    /**
     * Resolves an optional static method binding against an already-loaded {@code owner}.
     *
     * @param owner already-loaded host owner class
     * @param bindingId binding key in the table's {@code bindings} block
     * @param shape adapted {@link MethodType} required by the caller
     * @return bound {@link MethodHandle}, or {@code null} when absent
     * @throws HostHandles.HostMemberRefused when binding is refused for a non-absence reason
     */
    public MethodHandle optionalStaticCall(final Class<?> owner, final String bindingId, final MethodType shape)
            throws HostHandles.HostMemberRefused {
        Objects.requireNonNull(owner, "owner");
        return bindHandle(owner, bindingId, HostBindingTable.MemberKind.STATIC_CALL, shape, true);
    }

    /**
     * Resolves a required constructor binding declared under {@code bindingId}.
     *
     * @param bindingId binding key in the table's {@code bindings} block
     * @param shape adapted {@link MethodType} required by the caller
     * @return bound {@link MethodHandle}
     * @throws HostHandles.HostMemberRefused when the owner or constructor cannot be bound
     */
    public MethodHandle construct(final String bindingId, final MethodType shape) throws HostHandles.HostMemberRefused {
        return bindHandle(null, bindingId, HostBindingTable.MemberKind.CONSTRUCT, shape, false);
    }

    /**
     * Resolves a required constructor binding against an already-loaded {@code owner}.
     *
     * @param owner already-loaded host owner class
     * @param bindingId binding key in the table's {@code bindings} block
     * @param shape adapted {@link MethodType} required by the caller
     * @return bound {@link MethodHandle}
     * @throws HostHandles.HostMemberRefused when the constructor cannot be bound
     */
    public MethodHandle construct(final Class<?> owner, final String bindingId, final MethodType shape)
            throws HostHandles.HostMemberRefused {
        Objects.requireNonNull(owner, "owner");
        return bindHandle(owner, bindingId, HostBindingTable.MemberKind.CONSTRUCT, shape, false);
    }

    /**
     * Resolves an optional constructor binding, returning {@code null} if absent in this version.
     *
     * @param bindingId binding key in the table's {@code bindings} block
     * @param shape adapted {@link MethodType} required by the caller
     * @return bound {@link MethodHandle}, or {@code null} when absent
     * @throws HostHandles.HostMemberRefused when binding is refused for a non-absence reason
     */
    public MethodHandle optionalConstruct(final String bindingId, final MethodType shape)
            throws HostHandles.HostMemberRefused {
        return bindHandle(null, bindingId, HostBindingTable.MemberKind.CONSTRUCT, shape, true);
    }

    /**
     * Resolves an optional constructor binding against an already-loaded {@code owner}.
     *
     * @param owner already-loaded host owner class
     * @param bindingId binding key in the table's {@code bindings} block
     * @param shape adapted {@link MethodType} required by the caller
     * @return bound {@link MethodHandle}, or {@code null} when absent
     * @throws HostHandles.HostMemberRefused when binding is refused for a non-absence reason
     */
    public MethodHandle optionalConstruct(final Class<?> owner, final String bindingId, final MethodType shape)
            throws HostHandles.HostMemberRefused {
        Objects.requireNonNull(owner, "owner");
        return bindHandle(owner, bindingId, HostBindingTable.MemberKind.CONSTRUCT, shape, true);
    }

    /**
     * Resolves a required field getter binding declared under {@code bindingId}.
     *
     * @param bindingId binding key in the table's {@code bindings} block
     * @param shape adapted {@link MethodType} required by the caller
     * @return bound {@link MethodHandle}
     * @throws HostHandles.HostMemberRefused when the owner or field cannot be bound
     */
    public MethodHandle getter(final String bindingId, final MethodType shape) throws HostHandles.HostMemberRefused {
        return bindHandle(null, bindingId, HostBindingTable.MemberKind.GETTER, shape, false);
    }

    /**
     * Resolves a required field getter binding against an already-loaded {@code owner}.
     *
     * @param owner already-loaded host owner class
     * @param bindingId binding key in the table's {@code bindings} block
     * @param shape adapted {@link MethodType} required by the caller
     * @return bound {@link MethodHandle}
     * @throws HostHandles.HostMemberRefused when the field cannot be bound
     */
    public MethodHandle getter(final Class<?> owner, final String bindingId, final MethodType shape)
            throws HostHandles.HostMemberRefused {
        Objects.requireNonNull(owner, "owner");
        return bindHandle(owner, bindingId, HostBindingTable.MemberKind.GETTER, shape, false);
    }

    /**
     * Resolves an optional field getter binding, returning {@code null} if absent in this version.
     *
     * @param bindingId binding key in the table's {@code bindings} block
     * @param shape adapted {@link MethodType} required by the caller
     * @return bound {@link MethodHandle}, or {@code null} when absent
     * @throws HostHandles.HostMemberRefused when binding is refused for a non-absence reason
     */
    public MethodHandle optionalGetter(final String bindingId, final MethodType shape)
            throws HostHandles.HostMemberRefused {
        return bindHandle(null, bindingId, HostBindingTable.MemberKind.GETTER, shape, true);
    }

    /**
     * Resolves an optional field getter binding against an already-loaded {@code owner}.
     *
     * @param owner already-loaded host owner class
     * @param bindingId binding key in the table's {@code bindings} block
     * @param shape adapted {@link MethodType} required by the caller
     * @return bound {@link MethodHandle}, or {@code null} when absent
     * @throws HostHandles.HostMemberRefused when binding is refused for a non-absence reason
     */
    public MethodHandle optionalGetter(final Class<?> owner, final String bindingId, final MethodType shape)
            throws HostHandles.HostMemberRefused {
        Objects.requireNonNull(owner, "owner");
        return bindHandle(owner, bindingId, HostBindingTable.MemberKind.GETTER, shape, true);
    }

    /**
     * Resolves a required field setter binding declared under {@code bindingId}.
     *
     * @param bindingId binding key in the table's {@code bindings} block
     * @param shape adapted {@link MethodType} required by the caller
     * @return bound {@link MethodHandle}
     * @throws HostHandles.HostMemberRefused when the owner or field cannot be bound
     */
    public MethodHandle setter(final String bindingId, final MethodType shape) throws HostHandles.HostMemberRefused {
        return bindHandle(null, bindingId, HostBindingTable.MemberKind.SETTER, shape, false);
    }

    /**
     * Resolves a required field setter binding against an already-loaded {@code owner}.
     *
     * @param owner already-loaded host owner class
     * @param bindingId binding key in the table's {@code bindings} block
     * @param shape adapted {@link MethodType} required by the caller
     * @return bound {@link MethodHandle}
     * @throws HostHandles.HostMemberRefused when the field cannot be bound
     */
    public MethodHandle setter(final Class<?> owner, final String bindingId, final MethodType shape)
            throws HostHandles.HostMemberRefused {
        Objects.requireNonNull(owner, "owner");
        return bindHandle(owner, bindingId, HostBindingTable.MemberKind.SETTER, shape, false);
    }

    /**
     * Resolves an optional field setter binding, returning {@code null} if absent in this version.
     *
     * @param bindingId binding key in the table's {@code bindings} block
     * @param shape adapted {@link MethodType} required by the caller
     * @return bound {@link MethodHandle}, or {@code null} when absent
     * @throws HostHandles.HostMemberRefused when binding is refused for a non-absence reason
     */
    public MethodHandle optionalSetter(final String bindingId, final MethodType shape)
            throws HostHandles.HostMemberRefused {
        return bindHandle(null, bindingId, HostBindingTable.MemberKind.SETTER, shape, true);
    }

    /**
     * Resolves an optional field setter binding against an already-loaded {@code owner}.
     *
     * @param owner already-loaded host owner class
     * @param bindingId binding key in the table's {@code bindings} block
     * @param shape adapted {@link MethodType} required by the caller
     * @return bound {@link MethodHandle}, or {@code null} when absent
     * @throws HostHandles.HostMemberRefused when binding is refused for a non-absence reason
     */
    public MethodHandle optionalSetter(final Class<?> owner, final String bindingId, final MethodType shape)
            throws HostHandles.HostMemberRefused {
        Objects.requireNonNull(owner, "owner");
        return bindHandle(owner, bindingId, HostBindingTable.MemberKind.SETTER, shape, true);
    }

    /**
     * Resolves a required {@link HostHandles.HostField} binding declared under {@code bindingId}.
     *
     * @param bindingId binding key in the table's {@code bindings} block
     * @return bound {@link HostHandles.HostField}
     * @throws HostHandles.HostMemberRefused when the owner or field cannot be bound
     */
    public HostHandles.HostField field(final String bindingId) throws HostHandles.HostMemberRefused {
        return bindField(null, bindingId, false);
    }

    /**
     * Resolves a required {@link HostHandles.HostField} binding against an already-loaded {@code owner}.
     *
     * @param owner already-loaded host owner class
     * @param bindingId binding key in the table's {@code bindings} block
     * @return bound {@link HostHandles.HostField}
     * @throws HostHandles.HostMemberRefused when the field cannot be bound
     */
    public HostHandles.HostField field(final Class<?> owner, final String bindingId)
            throws HostHandles.HostMemberRefused {
        Objects.requireNonNull(owner, "owner");
        return bindField(owner, bindingId, false);
    }

    /**
     * Resolves an optional {@link HostHandles.HostField} binding, returning {@code null} if absent.
     *
     * @param bindingId binding key in the table's {@code bindings} block
     * @return bound {@link HostHandles.HostField}, or {@code null} when absent
     * @throws HostHandles.HostMemberRefused when binding is refused for a non-absence reason
     */
    public HostHandles.HostField optionalField(final String bindingId) throws HostHandles.HostMemberRefused {
        return bindField(null, bindingId, true);
    }

    /**
     * Resolves an optional {@link HostHandles.HostField} binding against an already-loaded {@code owner}.
     *
     * @param owner already-loaded host owner class
     * @param bindingId binding key in the table's {@code bindings} block
     * @return bound {@link HostHandles.HostField}, or {@code null} when absent
     * @throws HostHandles.HostMemberRefused when binding is refused for a non-absence reason
     */
    public HostHandles.HostField optionalField(final Class<?> owner, final String bindingId)
            throws HostHandles.HostMemberRefused {
        Objects.requireNonNull(owner, "owner");
        return bindField(owner, bindingId, true);
    }

    /**
     * Returns whether the declared owner class for {@code bindingId} loads against the binder's
     * classloader and exposes an accessible public instance method matching the table's virtual
     * binding.
     *
     * @param bindingId binding key in the table's {@code bindings} block
     * @return {@code true} when a matching public instance method exists on the resolved owner
     */
    public boolean isPublicVirtual(final String bindingId) {
        Objects.requireNonNull(bindingId, "bindingId");
        for (final HostBindingTable.BindingSpec spec : candidatesForCheck(bindingId)) {
            if (spec.kind() != HostBindingTable.MemberKind.VIRTUAL) {
                continue;
            }
            try {
                final Class<?> owner = HostClassCache.load(loader, spec.owner().replace('/', '.'), false);
                if (HostHandles.isPublicVirtual(owner, spec.member(), spec.descriptor())) {
                    return true;
                }
            } catch (final ClassNotFoundException ignored) {
                // Try remaining version candidates if any.
            }
        }
        return false;
    }

    /**
     * Returns whether {@code owner} exposes an accessible public instance method matching the
     * table's virtual binding {@code bindingId}.
     *
     * @param owner already-loaded host owner class
     * @param bindingId binding key in the table's {@code bindings} block
     * @return {@code true} when a matching public instance method exists on {@code owner}
     */
    public boolean isPublicVirtual(final Class<?> owner, final String bindingId) {
        Objects.requireNonNull(owner, "owner");
        Objects.requireNonNull(bindingId, "bindingId");
        for (final HostBindingTable.BindingSpec spec : candidatesForCheck(bindingId)) {
            if (spec.kind() == HostBindingTable.MemberKind.VIRTUAL
                    && HostHandles.isPublicVirtual(owner, spec.member(), spec.descriptor())) {
                return true;
            }
        }
        return false;
    }

    /**
     * Returns whether {@code owner} declares or inherits a {@code public} instance method
     * matching the table's virtual binding {@code bindingId}, without requiring {@code owner}
     * itself to be publicly accessible to generated bytecode.
     *
     * @param owner already-loaded host owner class
     * @param bindingId binding key in the table's {@code bindings} block
     * @return {@code true} when a matching {@code public} instance method exists on {@code owner}
     */
    public boolean hasPublicVirtualMethod(final Class<?> owner, final String bindingId) {
        Objects.requireNonNull(owner, "owner");
        Objects.requireNonNull(bindingId, "bindingId");
        for (final HostBindingTable.BindingSpec spec : candidatesForCheck(bindingId)) {
            if (spec.kind() == HostBindingTable.MemberKind.VIRTUAL
                    && HostHandles.hasPublicVirtualMethod(owner, spec.member(), spec.descriptor())) {
                return true;
            }
        }
        return false;
    }

    /**
     * Returns whether {@code owner} declares or inherits an abstract public instance method
     * matching the table's virtual binding {@code bindingId}.
     *
     * @param owner already-loaded host owner class
     * @param bindingId binding key in the table's {@code bindings} block
     * @return {@code true} when a matching abstract public instance method exists on {@code owner}
     */
    public boolean isAbstractVirtual(final Class<?> owner, final String bindingId) {
        Objects.requireNonNull(owner, "owner");
        Objects.requireNonNull(bindingId, "bindingId");
        for (final HostBindingTable.BindingSpec spec : candidatesForCheck(bindingId)) {
            if (spec.kind() == HostBindingTable.MemberKind.VIRTUAL
                    && HostHandles.isAbstractVirtual(owner, spec.member(), spec.descriptor())) {
                return true;
            }
        }
        return false;
    }

    /**
     * Returns whether {@code owner} exposes an accessible public constructor matching the table's
     * constructor binding {@code bindingId}.
     *
     * @param owner already-loaded host owner class
     * @param bindingId binding key in the table's {@code bindings} block
     * @return {@code true} when a matching public constructor exists on {@code owner}
     */
    public boolean isPublicConstruct(final Class<?> owner, final String bindingId) {
        Objects.requireNonNull(owner, "owner");
        Objects.requireNonNull(bindingId, "bindingId");
        for (final HostBindingTable.BindingSpec spec : candidatesForCheck(bindingId)) {
            if (spec.kind() == HostBindingTable.MemberKind.CONSTRUCT
                    && HostHandles.isPublicConstructor(owner, spec.descriptor())) {
                return true;
            }
        }
        return false;
    }

    private List<HostBindingTable.BindingSpec> candidatesForCheck(final String bindingId) {
        if (cubismVersion != null) {
            return table.optionalBinding(cubismVersion, bindingId).map(List::of).orElse(List.of());
        }
        return table.bindingCandidates(bindingId);
    }

    private MethodHandle bindHandle(
            final Class<?> explicitOwner,
            final String bindingId,
            final HostBindingTable.MemberKind expectedKind,
            final MethodType shape,
            final boolean optional)
            throws HostHandles.HostMemberRefused {
        Objects.requireNonNull(bindingId, "bindingId");
        Objects.requireNonNull(shape, "shape");
        if (cubismVersion != null) {
            final Optional<HostBindingTable.BindingSpec> specOpt = table.optionalBinding(cubismVersion, bindingId);
            if (specOpt.isEmpty()) {
                if (optional) {
                    return null;
                }
                throw new IllegalStateException("host binding table '" + table.name() + "' has no binding '" + bindingId
                        + "' for version " + cubismVersion);
            }
            return bindOneHandle(explicitOwner, bindingId, specOpt.get(), expectedKind, shape, optional);
        }
        final List<HostBindingTable.BindingSpec> candidates = table.bindingCandidates(bindingId);
        HostHandles.HostMemberRefused lastRefusal = null;
        for (final HostBindingTable.BindingSpec spec : candidates) {
            try {
                final MethodHandle handle = bindOneHandle(explicitOwner, bindingId, spec, expectedKind, shape, false);
                if (handle != null) {
                    return handle;
                }
            } catch (final HostHandles.HostMemberRefused refused) {
                if (refused.reason() == HostHandles.Refusal.MODULE_CLOSED
                        || refused.reason() == HostHandles.Refusal.SHAPE_MISMATCH) {
                    throw refused;
                }
                lastRefusal = refused;
            }
        }
        if (optional) {
            return null;
        }
        if (lastRefusal != null) {
            throw lastRefusal;
        }
        throw new IllegalStateException(
                "host binding table '" + table.name() + "' has no candidates for binding '" + bindingId + "'");
    }

    private MethodHandle bindOneHandle(
            final Class<?> explicitOwner,
            final String bindingId,
            final HostBindingTable.BindingSpec spec,
            final HostBindingTable.MemberKind expectedKind,
            final MethodType shape,
            final boolean allowAbsent)
            throws HostHandles.HostMemberRefused {
        if (spec.kind() != expectedKind) {
            throw new IllegalStateException("binding '" + bindingId + "' in table '" + table.name() + "' has kind "
                    + spec.kind().jsonName() + " but caller requested " + expectedKind.jsonName());
        }
        try {
            final Class<?> owner = explicitOwner != null ? explicitOwner : loadInternalName(spec.owner());
            return switch (expectedKind) {
                case VIRTUAL -> HostHandles.virtual(owner, spec.member(), spec.descriptor(), shape);
                case STATIC_CALL -> HostHandles.staticCall(owner, spec.member(), spec.descriptor(), shape);
                case CONSTRUCT -> HostHandles.construct(owner, spec.descriptor(), shape);
                case GETTER -> HostHandles.getter(owner, spec.member(), spec.descriptor(), shape);
                case SETTER -> HostHandles.setter(owner, spec.member(), spec.descriptor(), shape);
                case FIELD -> throw new IllegalStateException("field binding cannot be bound as MethodHandle");
            };
        } catch (final HostHandles.HostMemberRefused refused) {
            if (allowAbsent
                    && (refused.reason() == HostHandles.Refusal.MEMBER_ABSENT
                            || refused.reason() == HostHandles.Refusal.OWNER_UNLOADABLE)) {
                return null;
            }
            throw refused;
        }
    }

    private HostHandles.HostField bindField(
            final Class<?> explicitOwner, final String bindingId, final boolean optional)
            throws HostHandles.HostMemberRefused {
        Objects.requireNonNull(bindingId, "bindingId");
        if (cubismVersion != null) {
            final Optional<HostBindingTable.BindingSpec> specOpt = table.optionalBinding(cubismVersion, bindingId);
            if (specOpt.isEmpty()) {
                if (optional) {
                    return null;
                }
                throw new IllegalStateException("host binding table '" + table.name() + "' has no binding '" + bindingId
                        + "' for version " + cubismVersion);
            }
            return bindOneField(explicitOwner, bindingId, specOpt.get(), optional);
        }
        final List<HostBindingTable.BindingSpec> candidates = table.bindingCandidates(bindingId);
        HostHandles.HostMemberRefused lastRefusal = null;
        for (final HostBindingTable.BindingSpec spec : candidates) {
            try {
                final HostHandles.HostField field = bindOneField(explicitOwner, bindingId, spec, false);
                if (field != null) {
                    return field;
                }
            } catch (final HostHandles.HostMemberRefused refused) {
                lastRefusal = refused;
            }
        }
        if (optional) {
            return null;
        }
        if (lastRefusal != null) {
            throw lastRefusal;
        }
        throw new IllegalStateException(
                "host binding table '" + table.name() + "' has no candidates for field binding '" + bindingId + "'");
    }

    private HostHandles.HostField bindOneField(
            final Class<?> explicitOwner,
            final String bindingId,
            final HostBindingTable.BindingSpec spec,
            final boolean allowAbsent)
            throws HostHandles.HostMemberRefused {
        if (spec.kind() != HostBindingTable.MemberKind.FIELD) {
            throw new IllegalStateException("binding '" + bindingId + "' in table '" + table.name() + "' has kind "
                    + spec.kind().jsonName() + " but caller requested field");
        }
        try {
            final Class<?> owner = explicitOwner != null ? explicitOwner : loadInternalName(spec.owner());
            return HostHandles.field(owner, spec.member(), spec.descriptor());
        } catch (final HostHandles.HostMemberRefused refused) {
            if (allowAbsent
                    && (refused.reason() == HostHandles.Refusal.MEMBER_ABSENT
                            || refused.reason() == HostHandles.Refusal.OWNER_UNLOADABLE)) {
                return null;
            }
            throw refused;
        }
    }

    private Class<?> loadInternalName(final String internalName) throws HostHandles.HostMemberRefused {
        final Class<?> cached = classCache.get(internalName);
        if (cached != null) {
            return cached;
        }
        final Class<?> loaded = HostHandles.load(loader, internalName);
        final Class<?> existing = classCache.putIfAbsent(internalName, loaded);
        return existing != null ? existing : loaded;
    }
}
