package dev.turboism.adapter.cubism.integration;

import static dev.turboism.mapping.verification.contract.ReviewedResourceTable.hostSymbol;
import static dev.turboism.mapping.verification.contract.ReviewedResourceTable.optionalHostSymbol;

import dev.turboism.adapter.bytecode.RuntimeTransformerLifecycle;
import dev.turboism.adapter.cubism.weaving.BatchRetransform;
import dev.turboism.adapter.cubism.weaving.LoadedClassIndex;
import dev.turboism.core.reflect.HostSlotRegistry;
import dev.turboism.core.runtime.work.FatalErrors;
import dev.turboism.mapping.verification.contract.StaticSelector;
import dev.turboism.mapping.verification.resolver.VerifiedMemberResolver;
import dev.turboism.mapping.verification.selector.EditorIntegrationSettingsDialogSelectorContract;
import java.lang.instrument.Instrumentation;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Installs the re-injection seam for the native edit checkbox: an epilogue on the
 * host dialog's private build/reuse method
 * {@code com.live2d.cubism.doc.webSocket.y.b(owner)}.
 *
 * <p>The target is the exact {@code private final void b(X|V)} evidenced across the
 * reviewed 5.1.00–5.3.04 builds in {@code host-evidence/native-edit-toggle/
 * native-toggle-internals.md} §12.1: its return runs on the EDT after the row container is
 * (re)built and before the modal show call blocks, so the installed ingress —
 * {@link NativeEditToggleInjector#ensureInjectedOnEdt()} — can (re)install the checkbox in
 * time for every dialog open. The public {@code y.a(owner)} entry is deliberately not the
 * seam: its modal show blocks until the dialog closes.</p>
 *
 * <p>Admission is fail-closed: the resolver must carry the reviewed build-method selector for
 * the exact running version under the edit-toggle capability. Without it
 * {@link #fromVerifiedResolver} refuses and the feature stays inert — the native dialog is
 * byte-for-byte untouched, which is also the safe-mode behaviour for any install failure.</p>
 *
 * <p>Kill switch: {@value NativeEditToggleInjector#ENABLED_PROPERTY}{@code =false} skips
 * installation; the transformer is never registered and the host class keeps its original
 * bytes.</p>
 */
public final class VerifiedEditToggleHookInstaller implements AutoCloseable {

    /** System-property key holding the loader-neutral ingress the injected code calls. */
    public static final String INGRESS_KEY = "dev.turboism.integration.edit-toggle.show-ingress";

    private static final String ADAPTER_SLICE_ID = EditorIntegrationSettingsDialogSelectorContract.ADAPTER_SLICE_ID;
    private static final String CAPABILITY_ID =
            EditorIntegrationSettingsDialogSelectorContract.EDIT_TOGGLE_CAPABILITY_ID;
    private static final String BUILD_HOOK_ALIAS = EditorIntegrationSettingsDialogSelectorContract.BUILD_HOOK_ALIAS;

    private static final String BUILD_OWNER_SYMBOL = "buildOwner";
    private static final String BUILD_NAME = hostSymbol("buildName");
    private static final int BUILD_REQUIRED_ACCESS = 0x0012; // ACC_PRIVATE | ACC_FINAL

    private final Instrumentation instrumentation;
    private final ClassLoader hostClassLoader;
    private final String buildOwner;
    private final NativeEditToggleShowTransformer transformer;
    private final List<Class<?>> transformed = new ArrayList<>();
    private final AtomicBoolean installed = new AtomicBoolean(false);
    private volatile Class<?> stagedTarget;

    private VerifiedEditToggleHookInstaller(
            final Instrumentation instrumentation, final ClassLoader hostClassLoader, final StaticSelector build) {
        this.instrumentation = instrumentation;
        this.hostClassLoader = hostClassLoader;
        this.buildOwner = build.ownerInternalName();
        this.transformer = new NativeEditToggleShowTransformer(
                build.ownerInternalName(), build.memberName(), build.descriptor(), hostClassLoader, INGRESS_KEY);
    }

    /**
     * Builds an installer for the Cubism generation the resolver admits.
     *
     * <p>Admission is the reviewed record's: the capability and the build alias must be authorized,
     * and the selector must resolve to the reviewed build seam. The record also carries the exact
     * per-generation dialog descriptor, so a compatibility-bound host is judged by the contract it
     * bound rather than by its declared version string.</p>
     *
     * @param instrumentation the JVM instrumentation used to transform the host class
     * @param resolver        the verified member resolver for the running Cubism version
     * @param hostClassLoader the loader that owns the host classes to transform
     * @return a configured, not-yet-installed installer
     * @throws IllegalArgumentException if the capability or alias is not authorized, or the
     *                                  selector is not the exact reviewed build method
     */
    public static VerifiedEditToggleHookInstaller fromVerifiedResolver(
            final Instrumentation instrumentation,
            final VerifiedMemberResolver resolver,
            final ClassLoader hostClassLoader) {
        final VerifiedMemberResolver verified = Objects.requireNonNull(resolver, "resolver");
        if (!verified.authorizesFeature(ADAPTER_SLICE_ID, CAPABILITY_ID, Set.of(BUILD_HOOK_ALIAS))) {
            throw new IllegalArgumentException("Edit-toggle dialog hook is not authorized.");
        }
        final String buildOwner = optionalHostSymbol(verified.admittedCubismVersion(), BUILD_OWNER_SYMBOL)
                .orElseThrow(() -> new IllegalArgumentException(
                        "Edit-toggle dialog hook is not supported on Cubism " + verified.admittedCubismVersion()));
        final StaticSelector selector = verified.verifiedSelector(BUILD_HOOK_ALIAS);
        if (selector.kind() != StaticSelector.Kind.METHOD
                || !buildOwner.equals(selector.ownerInternalName())
                || !BUILD_NAME.equals(selector.memberName())
                || selector.requiredAccessFlags() != BUILD_REQUIRED_ACCESS
                || (selector.forbiddenAccessFlags() & StaticSelector.ACCESS_STATIC) == 0) {
            throw new IllegalArgumentException("Verified edit-toggle build selector is invalid: " + BUILD_HOOK_ALIAS);
        }
        return new VerifiedEditToggleHookInstaller(
                Objects.requireNonNull(instrumentation, "instrumentation"),
                Objects.requireNonNull(hostClassLoader, "hostClassLoader"),
                selector);
    }

    /**
     * Publishes the ingress and instruments the dialog build method.
     *
     * <p>Idempotent. When the kill switch is off the install is skipped and the transformer is
     * never registered, so the host class keeps its original bytes. The transformer is added
     * retransform-capable so it applies whether {@code y} is already loaded or loads later;
     * a failure during retransformation closes the installer so nothing is left
     * half-installed.</p>
     *
     * @param ingress the loader-neutral callback the injected epilogue runs; typically
     *                {@link NativeEditToggleInjector#ensureInjectedOnEdt} — it must never
     *                throw, though the injected call site also swallows any {@code Throwable}
     * @return {@code true} when the hook was installed, {@code false} when disabled
     * @throws Exception if transforming the host class fails
     */
    public boolean install(final Runnable ingress) throws Exception {
        Objects.requireNonNull(ingress, "ingress");
        if ("false".equalsIgnoreCase(System.getProperty(NativeEditToggleInjector.ENABLED_PROPERTY))) {
            return false;
        }
        if (!installed.compareAndSet(false, true)) return true;
        if (!instrumentation.isRetransformClassesSupported()) {
            installed.set(false);
            throw new IllegalStateException("Class retransformation is unavailable.");
        }
        try {
            BatchRetransform.deferOrWeave(new BatchRetransform.Participant() {
                @Override
                public Instrumentation instrumentation() {
                    return instrumentation;
                }

                @Override
                public List<Class<?>> prepareAndRegister() {
                    return VerifiedEditToggleHookInstaller.this.prepareAndRegister(ingress);
                }

                @Override
                public void finishAfterRetransform() {
                    VerifiedEditToggleHookInstaller.this.finishAfterRetransform();
                }

                @Override
                public void weave() {
                    VerifiedEditToggleHookInstaller.this.weaveInline(ingress);
                }

                @Override
                public void resetAfterBatchRollback() {
                    VerifiedEditToggleHookInstaller.this.close();
                }
            });
        } catch (Throwable failure) {
            FatalErrors.rethrowIfFatal(failure);
            close();
            if (failure instanceof Exception exception) {
                throw exception;
            }
            throw new IllegalStateException("Edit-toggle dialog hook installation failed", failure);
        }
        return true;
    }

    private List<Class<?>> prepareAndRegister(final Runnable ingress) {
        installed.set(true);
        HostSlotRegistry.put(INGRESS_KEY, ingress);
        RuntimeTransformerLifecycle.register(instrumentation, transformer, true);
        final String className = buildOwner.replace('/', '.');
        stagedTarget = null;
        for (final Class<?> loaded : LoadedClassIndex.snapshot(instrumentation).named(className)) {
            if (loaded.getClassLoader() == hostClassLoader && instrumentation.isModifiableClass(loaded)) {
                stagedTarget = loaded;
                return List.of(loaded);
            }
        }
        // Not loaded yet: the registered transformer still applies at first definition.
        return List.of();
    }

    private void finishAfterRetransform() {
        final Class<?> loaded = stagedTarget;
        stagedTarget = null;
        if (loaded != null) {
            synchronized (transformed) {
                transformed.add(loaded);
            }
        }
    }

    private void weaveInline(final Runnable ingress) {
        final List<Class<?>> targets = prepareAndRegister(ingress);
        if (!targets.isEmpty()) {
            final Class<?> loaded = targets.get(0);
            try {
                instrumentation.retransformClasses(loaded);
            } catch (Exception failure) {
                throw new IllegalStateException(
                        "Edit-toggle dialog hook transformation failed: " + loaded.getName(), failure);
            }
            finishAfterRetransform();
        }
    }

    /** {@return the transformer's latest outcome; diagnostics and tests} */
    public NativeEditToggleShowTransformer.Outcome outcome() {
        return transformer.outcome();
    }

    /** {@return transformer detail for a non-clean outcome, or the empty string} */
    public String diagnostic() {
        return transformer.diagnostic();
    }

    /** {@return whether the hook is currently installed} */
    public boolean isInstalled() {
        return installed.get();
    }

    /**
     * {@return the binary names of classes retransformed at install time}
     *
     * <p>Empty is legitimate while {@code y} has not been loaded; the registered transformer
     * still applies to the later definition.</p>
     */
    public List<String> transformedClassNames() {
        synchronized (transformed) {
            return transformed.stream().map(Class::getName).toList();
        }
    }

    @Override
    public void close() {
        if (!installed.compareAndSet(true, false)) return;
        instrumentation.removeTransformer(transformer);
        HostSlotRegistry.remove(INGRESS_KEY);
        final List<Class<?>> restore;
        synchronized (transformed) {
            restore = List.copyOf(transformed);
            transformed.clear();
        }
        stagedTarget = null;
        if (restore.isEmpty()) {
            return;
        }
        BatchRetransform.restoreOrDefer(
                instrumentation,
                restore,
                null,
                failure -> new IllegalStateException(
                        "Edit-toggle dialog hook restoration failed: "
                                + restore.get(0).getName(),
                        failure));
    }
}
