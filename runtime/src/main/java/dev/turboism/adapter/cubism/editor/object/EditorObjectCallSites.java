package dev.turboism.adapter.cubism.editor.object;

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
import java.util.function.Function;

/**
 * Package-level prebound handle table for {@code dev.turboism.adapter.cubism.editor.object}.
 *
 * <p>Lazily binds verified method, constructor, field, and class-check handles inside a
 * {@link VerifiedCallSiteBundle} without holding a strong reference to the
 * {@link VerifiedMemberResolver}, releasing all bound handles when {@link #close()} is called.</p>
 */
public final class EditorObjectCallSites implements AutoCloseable {

    private record ActiveScope(VerifiedMemberResolver resolver, EditorObjectCallSites handles) {}

    private static final ThreadLocal<ActiveScope> ACTIVE_SCOPE = new ThreadLocal<>();

    private final WeakReference<VerifiedMemberResolver> resolverRef;
    private final VerifiedCallSiteBundle bundle = new VerifiedCallSiteBundle();
    private final ConcurrentHashMap<String, VerifiedMethodCallSite> methods = new ConcurrentHashMap<>();
    private final ConcurrentHashMap<String, VerifiedMethodCallSite> staticMethods = new ConcurrentHashMap<>();
    private final ConcurrentHashMap<String, VerifiedConstructorCallSite> constructors = new ConcurrentHashMap<>();
    private final ConcurrentHashMap<String, VerifiedFieldHandle> fields = new ConcurrentHashMap<>();
    private final ConcurrentHashMap<String, VerifiedFieldHandle> staticFields = new ConcurrentHashMap<>();
    private final ConcurrentHashMap<String, VerifiedClassCheck> classes = new ConcurrentHashMap<>();
    private final ConcurrentHashMap<String, String> exactOwnerBinaryNames = new ConcurrentHashMap<>();

    private EditorObjectCallSites(final VerifiedMemberResolver resolver) {
        this.resolverRef = new WeakReference<>(Objects.requireNonNull(resolver, "resolver"));
    }

    /**
     * Opens a new object call-site bundle for the supplied resolver.
     *
     * @param resolver verified member resolver
     * @return new call-site bundle
     */
    public static EditorObjectCallSites open(final VerifiedMemberResolver resolver) {
        return new EditorObjectCallSites(resolver);
    }

    static <T> T runWithScope(
            final VerifiedMemberResolver resolver,
            final EditorObjectCallSites handles,
            final Function<EditorObjectCallSites, T> action) {
        final ActiveScope previous = ACTIVE_SCOPE.get();
        ACTIVE_SCOPE.set(new ActiveScope(resolver, handles));
        try {
            return action.apply(handles);
        } finally {
            if (previous == null) {
                ACTIVE_SCOPE.remove();
            } else {
                ACTIVE_SCOPE.set(previous);
            }
        }
    }

    static <T> T withHandles(final VerifiedMemberResolver resolver, final Function<EditorObjectCallSites, T> action) {
        final ActiveScope active = ACTIVE_SCOPE.get();
        if (active != null && active.resolver() == resolver && !active.handles().isClosed()) {
            return action.apply(active.handles());
        }
        try (EditorObjectCallSites transientHandles = open(resolver)) {
            return runWithScope(resolver, transientHandles, action);
        }
    }

    boolean isClosed() {
        return bundle.isClosed();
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
        classes.clear();
        exactOwnerBinaryNames.clear();
    }

    Object invoke(final String alias, final Object target) {
        return requireMethod(alias).invoke(target);
    }

    Object invoke(final String alias, final Object target, final Object arg0) {
        return requireMethod(alias).invoke(target, arg0);
    }

    Object invoke(final String alias, final Object target, final Object arg0, final Object arg1) {
        return requireMethod(alias).invoke(target, arg0, arg1);
    }

    Object invoke(final String alias, final Object target, final Object arg0, final Object arg1, final Object arg2) {
        return requireMethod(alias).invoke(target, arg0, arg1, arg2);
    }

    Object invoke(
            final String alias,
            final Object target,
            final Object arg0,
            final Object arg1,
            final Object arg2,
            final Object arg3) {
        return requireMethod(alias).invoke(target, arg0, arg1, arg2, arg3);
    }

    Object invoke(final String alias, final Object target, final Object... arguments) {
        return requireMethod(alias).invoke(target, arguments);
    }

    Object invokeStatic(final String alias) {
        return requireStaticMethod(alias).invokeStatic();
    }

    Object invokeStatic(final String alias, final Object arg0) {
        return requireStaticMethod(alias).invokeStatic(arg0);
    }

    Object invokeStatic(final String alias, final Object arg0, final Object arg1) {
        return requireStaticMethod(alias).invokeStatic(arg0, arg1);
    }

    Object invokeStatic(final String alias, final Object arg0, final Object arg1, final Object arg2) {
        return requireStaticMethod(alias).invokeStatic(arg0, arg1, arg2);
    }

    Object invokeStatic(
            final String alias, final Object arg0, final Object arg1, final Object arg2, final Object arg3) {
        return requireStaticMethod(alias).invokeStatic(arg0, arg1, arg2, arg3);
    }

    Object invokeStatic(final String alias, final Object... arguments) {
        return requireStaticMethod(alias).invokeStatic(arguments);
    }

    Object construct(final String alias) {
        return requireConstructor(alias).construct();
    }

    Object construct(final String alias, final Object arg0) {
        return requireConstructor(alias).construct(arg0);
    }

    Object construct(final String alias, final Object arg0, final Object arg1) {
        return requireConstructor(alias).construct(arg0, arg1);
    }

    Object construct(final String alias, final Object arg0, final Object arg1, final Object arg2) {
        return requireConstructor(alias).construct(arg0, arg1, arg2);
    }

    Object construct(final String alias, final Object arg0, final Object arg1, final Object arg2, final Object arg3) {
        return requireConstructor(alias).construct(arg0, arg1, arg2, arg3);
    }

    Object construct(final String alias, final Object... arguments) {
        return requireConstructor(alias).construct(arguments);
    }

    Object readField(final String alias, final Object target) {
        return requireField(alias).read(target);
    }

    void writeField(final String alias, final Object target, final Object value) {
        requireField(alias).write(target, value);
    }

    Object readStaticField(final String alias) {
        return requireStaticField(alias).readStatic();
    }

    boolean isInstance(final String alias, final Object value) {
        return requireClassCheck(alias).isInstance(value);
    }

    boolean isExactInstance(final String alias, final Object value) {
        if (value == null) {
            return false;
        }
        final String expectedBinaryName = requireExactOwnerBinaryName(alias);
        if (!expectedBinaryName.equals(value.getClass().getName())) {
            return false;
        }
        return requireClassCheck(alias).isExactInstance(value);
    }

    VerifiedMethodCallSite artPathSourceSetDivNum() {
        return requireMethod("cubism.editor-model.art-path-source.set-div-num");
    }

    private VerifiedMethodCallSite requireMethod(final String alias) {
        final VerifiedMethodCallSite existing = methods.get(alias);
        if (existing != null) {
            return existing;
        }
        final VerifiedMemberResolver resolver = requireActiveResolver(alias);
        return methods.computeIfAbsent(alias, key -> bundle.register(resolver.bind(key)));
    }

    private VerifiedMethodCallSite requireStaticMethod(final String alias) {
        final VerifiedMethodCallSite existing = staticMethods.get(alias);
        if (existing != null) {
            return existing;
        }
        final VerifiedMemberResolver resolver = requireActiveResolver(alias);
        return staticMethods.computeIfAbsent(alias, key -> bundle.register(resolver.bindStatic(key)));
    }

    private VerifiedConstructorCallSite requireConstructor(final String alias) {
        final VerifiedConstructorCallSite existing = constructors.get(alias);
        if (existing != null) {
            return existing;
        }
        final VerifiedMemberResolver resolver = requireActiveResolver(alias);
        return constructors.computeIfAbsent(alias, key -> bundle.register(resolver.bindConstructor(key)));
    }

    private VerifiedFieldHandle requireField(final String alias) {
        final VerifiedFieldHandle existing = fields.get(alias);
        if (existing != null) {
            return existing;
        }
        final VerifiedMemberResolver resolver = requireActiveResolver(alias);
        return fields.computeIfAbsent(alias, key -> bundle.register(resolver.bindField(key)));
    }

    private VerifiedFieldHandle requireStaticField(final String alias) {
        final VerifiedFieldHandle existing = staticFields.get(alias);
        if (existing != null) {
            return existing;
        }
        final VerifiedMemberResolver resolver = requireActiveResolver(alias);
        return staticFields.computeIfAbsent(alias, key -> bundle.register(resolver.bindStaticField(key)));
    }

    private VerifiedClassCheck requireClassCheck(final String alias) {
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
                    alias,
                    VerifiedAccessException.FailureKind.RESOLUTION,
                    "EditorObjectCallSites has been closed.",
                    null);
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
