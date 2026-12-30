package dev.turboism.adapter.cubism.editor.host;

import dev.turboism.mapping.verification.StaticSelector;
import dev.turboism.mapping.verification.VerifiedAccessException;
import dev.turboism.mapping.verification.VerifiedCallSiteBundle;
import dev.turboism.mapping.verification.VerifiedClassCheck;
import dev.turboism.mapping.verification.VerifiedConstructorCallSite;
import dev.turboism.mapping.verification.VerifiedFieldHandle;
import dev.turboism.mapping.verification.VerifiedMemberResolver;
import dev.turboism.mapping.verification.VerifiedMethodCallSite;
import java.lang.ref.WeakReference;
import java.util.Objects;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Shared resolver-scoped lazy prebound handle table for Cubism Editor adapters.
 *
 * <p>Lazily binds verified method, static method, constructor, field, static field, and
 * class-check handles inside a {@link VerifiedCallSiteBundle} without holding a strong reference
 * to the {@link VerifiedMemberResolver}, releasing all bound handles and cached entries when
 * {@link #close()} is called.</p>
 */
public final class EditorDynamicCallSiteTable implements AutoCloseable {

    private final WeakReference<VerifiedMemberResolver> resolverRef;
    private final String ownerName;
    private final VerifiedCallSiteBundle bundle = VerifiedCallSiteBundle.empty();
    private final ConcurrentHashMap<String, VerifiedMethodCallSite> methods = new ConcurrentHashMap<>();
    private final ConcurrentHashMap<String, VerifiedMethodCallSite> staticMethods = new ConcurrentHashMap<>();
    private final ConcurrentHashMap<String, VerifiedConstructorCallSite> constructors = new ConcurrentHashMap<>();
    private final ConcurrentHashMap<String, VerifiedFieldHandle> fields = new ConcurrentHashMap<>();
    private final ConcurrentHashMap<String, VerifiedFieldHandle> staticFields = new ConcurrentHashMap<>();
    private final ConcurrentHashMap<String, VerifiedFieldHandle> writableFields = new ConcurrentHashMap<>();
    private final ConcurrentHashMap<String, VerifiedClassCheck> classes = new ConcurrentHashMap<>();
    private final ConcurrentHashMap<String, String> exactOwnerBinaryNames = new ConcurrentHashMap<>();

    /**
     * Creates a new dynamic call-site table for the supplied resolver.
     *
     * @param resolver verified member resolver
     * @param ownerName owning call-site table class name used in closed-state exception messages
     */
    public EditorDynamicCallSiteTable(final VerifiedMemberResolver resolver, final String ownerName) {
        this.resolverRef = new WeakReference<>(Objects.requireNonNull(resolver, "resolver"));
        Objects.requireNonNull(ownerName, "ownerName");
        if (ownerName.isBlank()) {
            throw new IllegalArgumentException("ownerName must not be blank");
        }
        this.ownerName = ownerName;
    }

    /**
     * Returns whether this handle table has been closed.
     *
     * @return {@code true} if {@link #close()} has been called
     */
    public boolean isClosed() {
        return bundle.isClosed();
    }

    /**
     * Returns the number of lazily bound handles currently cached by this table.
     *
     * @return cached bound handle count
     */
    public int boundHandleCount() {
        return methods.size()
                + staticMethods.size()
                + constructors.size()
                + fields.size()
                + staticFields.size()
                + writableFields.size()
                + classes.size();
    }

    @Override
    public void close() {
        bundle.close();
        resolverRef.clear();
        methods.clear();
        staticMethods.clear();
        constructors.clear();
        fields.clear();
        staticFields.clear();
        writableFields.clear();
        classes.clear();
        exactOwnerBinaryNames.clear();
    }

    /**
     * Invokes a zero-argument instance method bound to {@code alias}.
     *
     * @param alias verified selector alias
     * @param target receiver instance
     * @return method return value
     */
    public Object invoke(final String alias, final Object target) {
        return requireMethod(alias).invoke(target);
    }

    /**
     * Invokes a one-argument instance method bound to {@code alias}.
     *
     * @param alias verified selector alias
     * @param target receiver instance
     * @param arg0 first argument
     * @return method return value
     */
    public Object invoke(final String alias, final Object target, final Object arg0) {
        return requireMethod(alias).invoke(target, arg0);
    }

    /**
     * Invokes a two-argument instance method bound to {@code alias}.
     *
     * @param alias verified selector alias
     * @param target receiver instance
     * @param arg0 first argument
     * @param arg1 second argument
     * @return method return value
     */
    public Object invoke(final String alias, final Object target, final Object arg0, final Object arg1) {
        return requireMethod(alias).invoke(target, arg0, arg1);
    }

    /**
     * Invokes a three-argument instance method bound to {@code alias}.
     *
     * @param alias verified selector alias
     * @param target receiver instance
     * @param arg0 first argument
     * @param arg1 second argument
     * @param arg2 third argument
     * @return method return value
     */
    public Object invoke(
            final String alias, final Object target, final Object arg0, final Object arg1, final Object arg2) {
        return requireMethod(alias).invoke(target, arg0, arg1, arg2);
    }

    /**
     * Invokes a four-argument instance method bound to {@code alias}.
     *
     * @param alias verified selector alias
     * @param target receiver instance
     * @param arg0 first argument
     * @param arg1 second argument
     * @param arg2 third argument
     * @param arg3 fourth argument
     * @return method return value
     */
    public Object invoke(
            final String alias,
            final Object target,
            final Object arg0,
            final Object arg1,
            final Object arg2,
            final Object arg3) {
        return requireMethod(alias).invoke(target, arg0, arg1, arg2, arg3);
    }

    /**
     * Invokes an instance method bound to {@code alias} with arbitrary arguments.
     *
     * @param alias verified selector alias
     * @param target receiver instance
     * @param arguments invocation arguments
     * @return method return value
     */
    public Object invoke(final String alias, final Object target, final Object... arguments) {
        return requireMethod(alias).invoke(target, arguments);
    }

    /**
     * Invokes a zero-argument static method bound to {@code alias}.
     *
     * @param alias verified selector alias
     * @return method return value
     */
    public Object invokeStatic(final String alias) {
        return requireStaticMethod(alias).invokeStatic();
    }

    /**
     * Invokes a one-argument static method bound to {@code alias}.
     *
     * @param alias verified selector alias
     * @param arg0 first argument
     * @return method return value
     */
    public Object invokeStatic(final String alias, final Object arg0) {
        return requireStaticMethod(alias).invokeStatic(arg0);
    }

    /**
     * Invokes a two-argument static method bound to {@code alias}.
     *
     * @param alias verified selector alias
     * @param arg0 first argument
     * @param arg1 second argument
     * @return method return value
     */
    public Object invokeStatic(final String alias, final Object arg0, final Object arg1) {
        return requireStaticMethod(alias).invokeStatic(arg0, arg1);
    }

    /**
     * Invokes a three-argument static method bound to {@code alias}.
     *
     * @param alias verified selector alias
     * @param arg0 first argument
     * @param arg1 second argument
     * @param arg2 third argument
     * @return method return value
     */
    public Object invokeStatic(final String alias, final Object arg0, final Object arg1, final Object arg2) {
        return requireStaticMethod(alias).invokeStatic(arg0, arg1, arg2);
    }

    /**
     * Invokes a four-argument static method bound to {@code alias}.
     *
     * @param alias verified selector alias
     * @param arg0 first argument
     * @param arg1 second argument
     * @param arg2 third argument
     * @param arg3 fourth argument
     * @return method return value
     */
    public Object invokeStatic(
            final String alias, final Object arg0, final Object arg1, final Object arg2, final Object arg3) {
        return requireStaticMethod(alias).invokeStatic(arg0, arg1, arg2, arg3);
    }

    /**
     * Invokes a static method bound to {@code alias} with arbitrary arguments.
     *
     * @param alias verified selector alias
     * @param arguments invocation arguments
     * @return method return value
     */
    public Object invokeStatic(final String alias, final Object... arguments) {
        return requireStaticMethod(alias).invokeStatic(arguments);
    }

    /**
     * Constructs an instance using a zero-argument constructor bound to {@code alias}.
     *
     * @param alias verified selector alias
     * @return constructed instance
     */
    public Object construct(final String alias) {
        return requireConstructor(alias).construct();
    }

    /**
     * Constructs an instance using a one-argument constructor bound to {@code alias}.
     *
     * @param alias verified selector alias
     * @param arg0 first argument
     * @return constructed instance
     */
    public Object construct(final String alias, final Object arg0) {
        return requireConstructor(alias).construct(arg0);
    }

    /**
     * Constructs an instance using a two-argument constructor bound to {@code alias}.
     *
     * @param alias verified selector alias
     * @param arg0 first argument
     * @param arg1 second argument
     * @return constructed instance
     */
    public Object construct(final String alias, final Object arg0, final Object arg1) {
        return requireConstructor(alias).construct(arg0, arg1);
    }

    /**
     * Constructs an instance using a three-argument constructor bound to {@code alias}.
     *
     * @param alias verified selector alias
     * @param arg0 first argument
     * @param arg1 second argument
     * @param arg2 third argument
     * @return constructed instance
     */
    public Object construct(final String alias, final Object arg0, final Object arg1, final Object arg2) {
        return requireConstructor(alias).construct(arg0, arg1, arg2);
    }

    /**
     * Constructs an instance using a four-argument constructor bound to {@code alias}.
     *
     * @param alias verified selector alias
     * @param arg0 first argument
     * @param arg1 second argument
     * @param arg2 third argument
     * @param arg3 fourth argument
     * @return constructed instance
     */
    public Object construct(
            final String alias, final Object arg0, final Object arg1, final Object arg2, final Object arg3) {
        return requireConstructor(alias).construct(arg0, arg1, arg2, arg3);
    }

    /**
     * Constructs an instance using a constructor bound to {@code alias} with arbitrary arguments.
     *
     * @param alias verified selector alias
     * @param arguments constructor arguments
     * @return constructed instance
     */
    public Object construct(final String alias, final Object... arguments) {
        return requireConstructor(alias).construct(arguments);
    }

    /**
     * Reads an instance field bound to {@code alias}.
     *
     * @param alias verified selector alias
     * @param target receiver instance
     * @return field value
     */
    public Object readField(final String alias, final Object target) {
        return requireField(alias).read(target);
    }

    /**
     * Writes an instance field bound to {@code alias}.
     *
     * @param alias verified selector alias
     * @param target receiver instance
     * @param value new field value
     */
    public void writeField(final String alias, final Object target, final Object value) {
        requireField(alias).write(target, value);
    }

    /**
     * Reads a static field bound to {@code alias}.
     *
     * @param alias verified selector alias
     * @return static field value
     */
    public Object readStaticField(final String alias) {
        return requireStaticField(alias).readStatic();
    }

    /**
     * Checks whether {@code value} is an instance of the verified class bound to {@code alias}.
     *
     * @param alias verified class selector alias
     * @param value candidate object
     * @return {@code true} if {@code value} is an instance of the target class
     */
    public boolean isInstance(final String alias, final Object value) {
        return requireClassCheck(alias).isInstance(value);
    }

    /**
     * Checks whether {@code value} is an exact runtime instance of the verified class bound to
     * {@code alias}.
     *
     * @param alias verified class selector alias
     * @param value candidate object
     * @return {@code true} if {@code value} is non-null and has the exact verified class
     */
    public boolean isExactInstance(final String alias, final Object value) {
        if (value == null) {
            return false;
        }
        final String expectedBinaryName = requireExactOwnerBinaryName(alias);
        if (!expectedBinaryName.equals(value.getClass().getName())) {
            return false;
        }
        return requireClassCheck(alias).isExactInstance(value);
    }

    /**
     * Returns the lazily bound instance method call site for {@code alias}.
     *
     * @param alias verified selector alias
     * @return bound instance method call site
     */
    public VerifiedMethodCallSite requireMethod(final String alias) {
        final VerifiedMethodCallSite existing = methods.get(alias);
        if (existing != null) {
            return existing;
        }
        final VerifiedMemberResolver resolver = requireActiveResolver(alias);
        return methods.computeIfAbsent(alias, key -> bundle.register(resolver.bind(key)));
    }

    /**
     * Returns the lazily bound static method call site for {@code alias}.
     *
     * @param alias verified selector alias
     * @return bound static method call site
     */
    public VerifiedMethodCallSite requireStaticMethod(final String alias) {
        final VerifiedMethodCallSite existing = staticMethods.get(alias);
        if (existing != null) {
            return existing;
        }
        final VerifiedMemberResolver resolver = requireActiveResolver(alias);
        return staticMethods.computeIfAbsent(alias, key -> bundle.register(resolver.bindStatic(key)));
    }

    /**
     * Returns the lazily bound instance or static method call site for {@code alias}, selecting
     * based on the verified selector's static access flag.
     *
     * @param alias verified selector alias
     * @return bound method call site
     */
    public VerifiedMethodCallSite requireMethodOrStaticMethod(final String alias) {
        final VerifiedMethodCallSite existingMethod = methods.get(alias);
        if (existingMethod != null) {
            return existingMethod;
        }
        final VerifiedMethodCallSite existingStaticMethod = staticMethods.get(alias);
        if (existingStaticMethod != null) {
            return existingStaticMethod;
        }
        final VerifiedMemberResolver resolver = requireActiveResolver(alias);
        final StaticSelector selector = resolver.verifiedSelector(alias);
        if ((selector.requiredAccessFlags() & StaticSelector.ACCESS_STATIC) != 0) {
            return staticMethods.computeIfAbsent(alias, key -> bundle.register(resolver.bindStatic(key)));
        }
        return methods.computeIfAbsent(alias, key -> bundle.register(resolver.bind(key)));
    }

    /**
     * Returns the lazily bound constructor call site for {@code alias}.
     *
     * @param alias verified selector alias
     * @return bound constructor call site
     */
    public VerifiedConstructorCallSite requireConstructor(final String alias) {
        final VerifiedConstructorCallSite existing = constructors.get(alias);
        if (existing != null) {
            return existing;
        }
        final VerifiedMemberResolver resolver = requireActiveResolver(alias);
        return constructors.computeIfAbsent(alias, key -> bundle.register(resolver.bindConstructor(key)));
    }

    /**
     * Returns the lazily bound instance field handle for {@code alias}.
     *
     * @param alias verified selector alias
     * @return bound instance field handle
     */
    public VerifiedFieldHandle requireField(final String alias) {
        final VerifiedFieldHandle existing = fields.get(alias);
        if (existing != null) {
            return existing;
        }
        final VerifiedMemberResolver resolver = requireActiveResolver(alias);
        return fields.computeIfAbsent(alias, key -> bundle.register(resolver.bindField(key)));
    }

    /**
     * Returns the lazily bound static field handle for {@code alias}.
     *
     * @param alias verified selector alias
     * @return bound static field handle
     */
    public VerifiedFieldHandle requireStaticField(final String alias) {
        final VerifiedFieldHandle existing = staticFields.get(alias);
        if (existing != null) {
            return existing;
        }
        final VerifiedMemberResolver resolver = requireActiveResolver(alias);
        return staticFields.computeIfAbsent(alias, key -> bundle.register(resolver.bindStaticField(key)));
    }

    /**
     * Returns the lazily bound instance or static field handle for {@code alias}, selecting
     * based on the verified selector's static access flag.
     *
     * @param alias verified selector alias
     * @return bound field handle
     */
    public VerifiedFieldHandle requireFieldOrStaticField(final String alias) {
        final VerifiedFieldHandle existingField = fields.get(alias);
        if (existingField != null) {
            return existingField;
        }
        final VerifiedFieldHandle existingStaticField = staticFields.get(alias);
        if (existingStaticField != null) {
            return existingStaticField;
        }
        final VerifiedMemberResolver resolver = requireActiveResolver(alias);
        final StaticSelector selector = resolver.verifiedSelector(alias);
        if ((selector.requiredAccessFlags() & StaticSelector.ACCESS_STATIC) != 0) {
            return staticFields.computeIfAbsent(alias, key -> bundle.register(resolver.bindStaticField(key)));
        }
        return fields.computeIfAbsent(alias, key -> bundle.register(resolver.bindField(key)));
    }

    /**
     * Returns the lazily bound writable instance field handle for {@code alias}.
     *
     * @param alias verified selector alias
     * @return bound writable field handle
     */
    public VerifiedFieldHandle requireWritableField(final String alias) {
        final VerifiedFieldHandle existing = writableFields.get(alias);
        if (existing != null) {
            return existing;
        }
        final VerifiedMemberResolver resolver = requireActiveResolver(alias);
        return writableFields.computeIfAbsent(alias, key -> bundle.register(resolver.bindWritableField(key)));
    }

    /**
     * Returns the lazily bound class check handle for {@code alias}.
     *
     * @param alias verified selector alias
     * @return bound class check handle
     */
    public VerifiedClassCheck requireClassCheck(final String alias) {
        final VerifiedClassCheck existing = classes.get(alias);
        if (existing != null) {
            return existing;
        }
        final VerifiedMemberResolver resolver = requireActiveResolver(alias);
        return classes.computeIfAbsent(alias, key -> bundle.register(resolver.bindClass(key)));
    }

    private String requireExactOwnerBinaryName(final String alias) {
        final String existing = exactOwnerBinaryNames.get(alias);
        if (existing != null) {
            return existing;
        }
        final VerifiedMemberResolver resolver = requireActiveResolver(alias);
        return exactOwnerBinaryNames.computeIfAbsent(alias, key -> {
            final StaticSelector selector = resolver.verifiedSelector(key);
            if (selector.kind() != StaticSelector.Kind.CLASS) {
                throw new VerifiedAccessException(
                        key,
                        VerifiedAccessException.FailureKind.RESOLUTION,
                        "Verified host selector is not a class.",
                        null);
            }
            return selector.ownerInternalName().replace('/', '.');
        });
    }

    private VerifiedMemberResolver requireActiveResolver(final String alias) {
        if (bundle.isClosed()) {
            throw new VerifiedAccessException(
                    alias, VerifiedAccessException.FailureKind.RESOLUTION, ownerName + " has been closed.", null);
        }
        final VerifiedMemberResolver resolver = resolverRef.get();
        if (resolver == null) {
            throw new VerifiedAccessException(
                    alias,
                    VerifiedAccessException.FailureKind.RESOLUTION,
                    "Verified host selector is unavailable in the access plan.",
                    null);
        }
        return resolver;
    }
}
