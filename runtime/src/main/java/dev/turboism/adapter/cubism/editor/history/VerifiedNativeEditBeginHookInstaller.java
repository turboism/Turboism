package dev.turboism.adapter.cubism.editor.history;

import dev.turboism.core.runtime.work.FatalErrors;
import dev.turboism.mapping.verification.StaticSelector;
import dev.turboism.mapping.verification.VerifiedMemberResolver;
import dev.turboism.mapping.verification.selector.EditorHistoryIngressSelectorContract;
import java.lang.instrument.Instrumentation;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Installs and owns the exact native {@code beginEdit} entry hooks.
 *
 * <p>Two exact methods are instrumented, because one is not enough and instrumenting more than two
 * would observe an edit twice:</p>
 *
 * <ul>
 *   <li>{@code CModelingEditMode_Main.beginEdit}, the entry the four HR-05 ingress families reach.
 *       Its form-animation branch returns through {@code CModelEditAnimationHandler} and never
 *       calls {@code super}.</li>
 *   <li>{@code ACEditMode.beginEdit}, the inherited implementation that the scene editor
 *       ({@code CSceneEditMode} declares no override) and the game-data editor reach. A plain
 *       modeling edit also reaches it, one frame deeper, which is why the bridge publishes only an
 *       outermost entry.</li>
 * </ul>
 *
 * <p>Nothing is instrumented until {@link #install()} runs, and both the capability and every
 * admitted alias are re-checked there. The hook adds a call and changes no native behaviour, so a
 * failed retransformation leaves the installer closed rather than half-installed.</p>
 */
public final class VerifiedNativeEditBeginHookInstaller implements AutoCloseable {

    /** System-property key holding the loader-neutral receiver the injected code calls. */
    public static final String CALLBACK_KEY = "dev.turboism.editor-history.begin-edit.ingress";

    private static final String EDIT_ENTRY_NAME = "beginEdit";
    private static final String EDIT_ENTRY_DESCRIPTOR = EditorHistoryIngressSelectorContract.EDIT_ENTRY_DESCRIPTOR;

    private final Instrumentation instrumentation;
    private final ClassLoader hostClassLoader;
    private final List<StaticSelector> entries;
    private final List<NativeEditBeginTransformer> transformers;
    private final List<NativeEditBeginTransformer> registeredTransformers = new ArrayList<>();
    private final List<Class<?>> transformed = new ArrayList<>();
    private final AtomicBoolean installed = new AtomicBoolean(false);
    private java.util.function.Consumer<String> publishedReceiver;

    private VerifiedNativeEditBeginHookInstaller(
            final Instrumentation instrumentation,
            final ClassLoader hostClassLoader,
            final List<StaticSelector> entries) {
        this.instrumentation = instrumentation;
        this.hostClassLoader = hostClassLoader;
        this.entries = List.copyOf(entries);
        final List<NativeEditBeginTransformer> created = new ArrayList<>();
        for (final StaticSelector entry : this.entries) {
            created.add(new NativeEditBeginTransformer(
                    entry.ownerInternalName(), entry.memberName(), entry.descriptor(), hostClassLoader, CALLBACK_KEY));
        }
        this.transformers = List.copyOf(created);
    }

    /**
     * Builds an installer for the exact Cubism version the resolver admits.
     *
     * <p>This is the admission gate: the version must be one whose records carry the reviewed
     * ingress family, the alias set must be authorized, and both hook targets must be public
     * instance methods with the exact {@code beginEdit} descriptor.</p>
     *
     * @param instrumentation the JVM instrumentation used to retransform the host classes
     * @param resolver        the verified member resolver for the running Cubism version
     * @param hostClassLoader the loader that owns the host classes to transform
     * @return a configured, not-yet-installed hook installer
     * @throws IllegalArgumentException if the host version is unsupported, the capability or
     *                                  aliases are not authorized, or a hook target is not the
     *                                  exact public instance method
     */
    public static VerifiedNativeEditBeginHookInstaller fromVerifiedResolver(
            final Instrumentation instrumentation,
            final VerifiedMemberResolver resolver,
            final ClassLoader hostClassLoader) {
        final VerifiedMemberResolver verified = Objects.requireNonNull(resolver, "resolver");
        final Set<String> aliases = Set.of(
                EditorHistoryIngressSelectorContract.MODELING_EDIT_ENTRY_ALIAS,
                EditorHistoryIngressSelectorContract.BASE_EDIT_ENTRY_ALIAS);
        if (!verified.authorizesFeature(
                EditorHistoryIngressSelectorContract.ADAPTER_SLICE_ID,
                EditorHistoryIngressSelectorContract.CAPABILITY_ID,
                aliases)) {
            throw new IllegalArgumentException("Native edit entry hook is not authorized.");
        }
        final StaticSelector modeling =
                verified.verifiedSelector(EditorHistoryIngressSelectorContract.MODELING_EDIT_ENTRY_ALIAS);
        final StaticSelector inherited =
                verified.verifiedSelector(EditorHistoryIngressSelectorContract.BASE_EDIT_ENTRY_ALIAS);
        if (!isValidEditEntry(modeling, EditorHistoryIngressSelectorContract.MODELING_EDIT_ENTRY_OWNER)) {
            throw new IllegalArgumentException("Verified native edit entry selector is invalid: "
                    + EditorHistoryIngressSelectorContract.MODELING_EDIT_ENTRY_ALIAS);
        }
        if (!isValidEditEntry(inherited, EditorHistoryIngressSelectorContract.BASE_EDIT_ENTRY_OWNER)) {
            throw new IllegalArgumentException("Verified native edit entry selector is invalid: "
                    + EditorHistoryIngressSelectorContract.BASE_EDIT_ENTRY_ALIAS);
        }
        return new VerifiedNativeEditBeginHookInstaller(
                Objects.requireNonNull(instrumentation, "instrumentation"),
                Objects.requireNonNull(hostClassLoader, "hostClassLoader"),
                List.of(modeling, inherited));
    }

    private static boolean isValidEditEntry(final StaticSelector selector, final String expectedOwner) {
        return selector.kind() == StaticSelector.Kind.METHOD
                && expectedOwner.equals(selector.ownerInternalName())
                && EDIT_ENTRY_NAME.equals(selector.memberName())
                && EDIT_ENTRY_DESCRIPTOR.equals(selector.descriptor())
                && (selector.forbiddenAccessFlags() & StaticSelector.ACCESS_STATIC) != 0;
    }

    /**
     * Publishes the receiver and retransforms the already-loaded hook targets.
     *
     * <p>Idempotent: a second call returns without doing anything, and a failure during
     * retransformation closes the installer so no property and no transformer is left behind.</p>
     *
     * @param receiver the loader-neutral receiver the injected code calls
     * @throws IllegalStateException if the JVM cannot retransform classes
     * @throws Exception if retransforming a hook target fails
     */
    public synchronized void install(final java.util.function.Consumer<String> receiver) throws Exception {
        Objects.requireNonNull(receiver, "receiver");
        if (!installed.compareAndSet(false, true)) return;
        if (!instrumentation.isRetransformClassesSupported()) {
            installed.set(false);
            throw new IllegalStateException("Class retransformation is unavailable.");
        }
        try {
            if (System.getProperties().putIfAbsent(CALLBACK_KEY, receiver) != null) {
                throw new IllegalStateException("Native edit entry callback is already owned by another installation");
            }
            publishedReceiver = receiver;
            for (final NativeEditBeginTransformer transformer : transformers) {
                instrumentation.addTransformer(transformer, true);
                registeredTransformers.add(transformer);
            }
            for (int index = 0; index < entries.size(); index++) {
                retransform(entries.get(index).ownerInternalName().replace('/', '.'), transformers.get(index));
            }
        } catch (Throwable failure) {
            FatalErrors.rethrowIfFatal(failure);
            try {
                close();
            } catch (Throwable cleanupFailure) {
                FatalErrors.rethrowIfFatal(cleanupFailure);
                failure.addSuppressed(cleanupFailure);
            }
            throw failure;
        }
    }

    private void retransform(final String className, final NativeEditBeginTransformer transformer) {
        try {
            // Define without initializing: plugin availability cannot depend on a later,
            // unobserved class load eventually applying the registered transformer.
            final Class<?> loaded = Class.forName(className, false, hostClassLoader);
            if (loaded.getClassLoader() != hostClassLoader || !instrumentation.isModifiableClass(loaded)) {
                throw new IllegalStateException("Native edit entry target is not modifiable: " + className);
            }
            synchronized (transformed) {
                transformed.add(loaded);
            }
            final long before = transformer.successfulTransformationCount();
            instrumentation.retransformClasses(loaded);
            if (transformer.successfulTransformationCount() <= before) {
                throw new IllegalStateException("Native edit entry target was not patched: " + className);
            }
        } catch (Exception failure) {
            throw new IllegalStateException("Native edit entry hook retransformation failed: " + className, failure);
        }
    }

    /** {@return whether the hooks are currently installed} */
    public synchronized boolean isInstalled() {
        return installed.get();
    }

    /**
     * {@return the binary names of the hook targets that were retransformed at install time}
     *
     * <p>A successful install verifies both targets immediately. Before installation and after
     * cleanup the result is empty.</p>
     */
    public List<String> retransformedClassNames() {
        synchronized (transformed) {
            return transformed.stream().map(Class::getName).toList();
        }
    }

    @Override
    public synchronized void close() {
        if (!installed.compareAndSet(true, false)) return;
        Throwable failure = null;
        for (final NativeEditBeginTransformer transformer : registeredTransformers) {
            try {
                instrumentation.removeTransformer(transformer);
            } catch (Throwable removalFailure) {
                FatalErrors.rethrowIfFatal(removalFailure);
                failure = appendFailure(failure, removalFailure);
            }
        }
        registeredTransformers.clear();
        if (publishedReceiver != null) {
            System.getProperties().remove(CALLBACK_KEY, publishedReceiver);
            publishedReceiver = null;
        }
        final List<Class<?>> restore;
        synchronized (transformed) {
            restore = List.copyOf(transformed);
            transformed.clear();
        }
        for (final Class<?> loaded : restore) {
            if (!instrumentation.isModifiableClass(loaded)) continue;
            try {
                instrumentation.retransformClasses(loaded);
            } catch (Throwable restorationFailure) {
                FatalErrors.rethrowIfFatal(restorationFailure);
                failure = appendFailure(failure, restorationFailure);
            }
        }
        if (failure != null) {
            throw new IllegalStateException("Native edit entry hook cleanup failed", failure);
        }
    }

    private static Throwable appendFailure(final Throwable first, final Throwable next) {
        if (first == null) return next;
        if (first != next) first.addSuppressed(next);
        return first;
    }
}
