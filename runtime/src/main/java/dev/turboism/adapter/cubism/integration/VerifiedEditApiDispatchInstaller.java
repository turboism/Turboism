package dev.turboism.adapter.cubism.integration;

import static dev.turboism.mapping.verification.contract.ReviewedResourceTable.hostSymbol;
import static dev.turboism.mapping.verification.contract.ReviewedResourceTable.optionalHostSymbol;

import dev.turboism.adapter.bytecode.RuntimeTransformerLifecycle;
import dev.turboism.adapter.cubism.weaving.BatchRetransform;
import dev.turboism.core.reflect.HostClassCache;
import dev.turboism.core.reflect.HostSlotRegistry;
import dev.turboism.core.runtime.work.FatalErrors;
import dev.turboism.mapping.verification.contract.StaticSelector;
import dev.turboism.mapping.verification.resolver.VerifiedMemberResolver;
import dev.turboism.mapping.verification.selector.EditorIntegrationWebSocketSelectorContract;
import java.lang.instrument.Instrumentation;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.BiFunction;

/**
 * Installs the single interception point for the 5.4-style editing protocol on low-version
 * hosts.
 *
 * <p>The target is the exact private dispatcher entry
 * {@code com.live2d.cubism.doc.webSocket.l.a(String, org.java_websocket.WebSocket)}
 * (flags {@code 0x0012}), evidenced across the reviewed 5.1.02–5.3.04 builds in
 * {@code host-evidence/integration-54compat/dispatcher-internals.md}. Nothing else in the
 * host's webSocket package is touched: not {@code U.onMessage}, not the JSONIC decode sites,
 * not the version tables.</p>
 *
 * <p>Admission is fail-closed: the resolver must carry the reviewed dispatch-entry selector for
 * the exact running version. Until the mapping candidate lands in a verified record,
 * {@link #fromVerifiedResolver} refuses and the feature stays inert — every message then flows
 * through the native path, which is also the safe-mode behaviour for any install failure.</p>
 *
 * <p>Kill switch: {@value #ENABLED_PROPERTY}{@code =false} skips installation and, at runtime,
 * makes the published bridge answer {@code false} for every message. The transformer's injected
 * prologue additionally degrades to native behaviour whenever the receiver is absent or
 * throws.</p>
 */
public final class VerifiedEditApiDispatchInstaller implements AutoCloseable {

    /** System-property key holding the loader-neutral receiver the injected code calls. */
    public static final String CALLBACK_KEY = EditProtocolBridge.RECEIVER_PROPERTY;

    /** Kill switch honored by both {@link #install} and {@link EditProtocolBridge}. */
    public static final String ENABLED_PROPERTY = EditProtocolBridge.ENABLED_PROPERTY;

    private static final String ADAPTER_SLICE_ID = EditorIntegrationWebSocketSelectorContract.ADAPTER_SLICE_ID;
    private static final String CAPABILITY_ID = EditorIntegrationWebSocketSelectorContract.DISPATCH_CAPABILITY_ID;
    private static final String DISPATCH_ENTRY_ALIAS = "cubism.integration.websocket.dispatch.on-message";

    private static final String DISPATCH_OWNER_SYMBOL = "dispatchOwner";
    private static final String DISPATCH_NAME = hostSymbol("dispatchName");
    private static final String DISPATCH_DESCRIPTOR = "(Ljava/lang/String;Lorg/java_websocket/WebSocket;)V";
    private static final int DISPATCH_REQUIRED_ACCESS = 0x0012; // ACC_PRIVATE | ACC_FINAL

    private final Instrumentation instrumentation;
    private final ClassLoader hostClassLoader;
    private final StaticSelector entry;
    private final EditApiDispatchTransformer transformer;
    private final List<Class<?>> transformed = new ArrayList<>();
    private final AtomicBoolean installed = new AtomicBoolean(false);
    private boolean transformerRegistered;
    private BiFunction<Object, Object, Object> publishedReceiver;
    private long stagedBeforeCount;
    private String stagedClassName;

    private VerifiedEditApiDispatchInstaller(
            final Instrumentation instrumentation, final ClassLoader hostClassLoader, final StaticSelector entry) {
        this.instrumentation = instrumentation;
        this.hostClassLoader = hostClassLoader;
        this.entry = entry;
        this.transformer = new EditApiDispatchTransformer(
                entry.ownerInternalName(), entry.memberName(), entry.descriptor(), hostClassLoader, CALLBACK_KEY);
    }

    /**
     * Builds an installer for the Cubism generation the resolver admits.
     *
     * <p>Admission is the reviewed record's: the bridge capability and the dispatch-entry alias
     * must be authorized, and the selector must resolve to the exact private
     * {@code a(String, WebSocket)} member. A compatibility-bound host is judged by the contract it
     * bound, not by its declared version string.</p>
     *
     * @param instrumentation the JVM instrumentation used to transform the host class
     * @param resolver        the verified member resolver for the running Cubism version
     * @param hostClassLoader the loader that owns the host classes to transform
     * @return a configured, not-yet-installed installer
     * @throws IllegalArgumentException if the capability or alias is not authorized, or the
     *                                  selector is not the exact reviewed member
     */
    public static VerifiedEditApiDispatchInstaller fromVerifiedResolver(
            final Instrumentation instrumentation,
            final VerifiedMemberResolver resolver,
            final ClassLoader hostClassLoader) {
        final VerifiedMemberResolver verified = Objects.requireNonNull(resolver, "resolver");
        if (!verified.authorizesFeature(ADAPTER_SLICE_ID, CAPABILITY_ID, Set.of(DISPATCH_ENTRY_ALIAS))) {
            throw new IllegalArgumentException("Edit-protocol dispatch hook is not authorized.");
        }
        final String dispatchOwner = optionalHostSymbol(verified.admittedCubismVersion(), DISPATCH_OWNER_SYMBOL)
                .orElseThrow(() -> new IllegalArgumentException(
                        "Edit-protocol dispatch hook is not supported on Cubism " + verified.admittedCubismVersion()));
        final StaticSelector selector = verified.verifiedSelector(DISPATCH_ENTRY_ALIAS);
        if (selector.kind() != StaticSelector.Kind.METHOD
                || !dispatchOwner.equals(selector.ownerInternalName())
                || !DISPATCH_NAME.equals(selector.memberName())
                || !DISPATCH_DESCRIPTOR.equals(selector.descriptor())
                || selector.requiredAccessFlags() != DISPATCH_REQUIRED_ACCESS
                || (selector.forbiddenAccessFlags() & StaticSelector.ACCESS_STATIC) == 0) {
            throw new IllegalArgumentException(
                    "Verified edit-protocol dispatch selector is invalid: " + DISPATCH_ENTRY_ALIAS);
        }
        return new VerifiedEditApiDispatchInstaller(
                Objects.requireNonNull(instrumentation, "instrumentation"),
                Objects.requireNonNull(hostClassLoader, "hostClassLoader"),
                selector);
    }

    /**
     * Publishes the receiver and instruments the dispatcher entry.
     *
     * <p>Idempotent. When the kill switch is off the install is skipped and the transformer is
     * never registered, so the host class keeps its original bytes. The transformer is added
     * retransform-capable so it applies whether {@code l} is already loaded or loads later;
     * a failure during retransformation closes the installer so nothing is left half-installed.</p>
     *
     * @param receiver the loader-neutral receiver the injected code calls; typically
     *                 {@link EditProtocolBridge#receiver()}
     * @return {@code true} when the hook was installed, {@code false} when disabled
     * @throws Exception if transforming the host class fails
     */
    public synchronized boolean install(final BiFunction<Object, Object, Object> receiver) throws Exception {
        Objects.requireNonNull(receiver, "receiver");
        if ("false".equalsIgnoreCase(System.getProperty(ENABLED_PROPERTY))) return false;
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
                    return VerifiedEditApiDispatchInstaller.this.prepareAndRegister(receiver);
                }

                @Override
                public void finishAfterRetransform() {
                    VerifiedEditApiDispatchInstaller.this.finishAfterRetransform();
                }

                @Override
                public void weave() {
                    VerifiedEditApiDispatchInstaller.this.weaveInline(receiver);
                }

                @Override
                public void resetAfterBatchRollback() {
                    VerifiedEditApiDispatchInstaller.this.close();
                }
            });
        } catch (Throwable failure) {
            FatalErrors.rethrowIfFatal(failure);
            try {
                close();
            } catch (Throwable cleanupFailure) {
                FatalErrors.rethrowIfFatal(cleanupFailure);
                failure.addSuppressed(cleanupFailure);
            }
            if (failure instanceof Exception exception) {
                throw exception;
            }
            throw new IllegalStateException("Edit dispatch hook installation failed", failure);
        }
        return true;
    }

    private synchronized List<Class<?>> prepareAndRegister(final BiFunction<Object, Object, Object> receiver) {
        installed.set(true);
        if (HostSlotRegistry.putIfAbsent(CALLBACK_KEY, receiver) != null) {
            throw new IllegalStateException("Edit dispatch callback is already owned by another installation");
        }
        publishedReceiver = receiver;
        RuntimeTransformerLifecycle.register(instrumentation, transformer, true);
        transformerRegistered = true;
        final String className = entry.ownerInternalName().replace('/', '.');
        try {
            final Class<?> loaded = HostClassCache.load(hostClassLoader, className, false);
            if (loaded.getClassLoader() != hostClassLoader || !instrumentation.isModifiableClass(loaded)) {
                throw new IllegalStateException("Edit dispatch target is not modifiable: " + className);
            }
            transformed.clear();
            transformed.add(loaded);
            stagedBeforeCount = transformer.successfulTransformationCount();
            stagedClassName = className;
            return List.of(loaded);
        } catch (Exception failure) {
            throw new IllegalStateException("Edit dispatch hook transformation failed: " + className, failure);
        }
    }

    private synchronized void finishAfterRetransform() {
        if (transformer.successfulTransformationCount() <= stagedBeforeCount) {
            throw new IllegalStateException(
                    "Edit dispatch target was not patched: " + stagedClassName + ": " + transformer.diagnostic());
        }
    }

    private synchronized void weaveInline(final BiFunction<Object, Object, Object> receiver) {
        final List<Class<?>> targets = prepareAndRegister(receiver);
        try {
            if (!targets.isEmpty()) {
                instrumentation.retransformClasses(targets.toArray(Class<?>[]::new));
            }
            finishAfterRetransform();
        } catch (Exception failure) {
            if (failure instanceof IllegalStateException ise
                    && ise.getMessage() != null
                    && ise.getMessage().startsWith("Edit dispatch target was not patched:")) {
                throw new IllegalStateException("Edit dispatch hook transformation failed: " + stagedClassName, ise);
            }
            throw new IllegalStateException("Edit dispatch hook transformation failed: " + stagedClassName, failure);
        }
    }

    /** {@return the transformer's latest outcome; diagnostics and tests} */
    public EditApiDispatchTransformer.Outcome outcome() {
        return transformer.outcome();
    }

    /** {@return transformer detail for a non-clean outcome, or the empty string} */
    public String diagnostic() {
        return transformer.diagnostic();
    }

    /** {@return whether the hook is currently installed} */
    public synchronized boolean isInstalled() {
        return installed.get();
    }

    /**
     * {@return the binary names of classes retransformed at install time}
     *
     * <p>Successful installation requires a proved transformation before plugins initialize.</p>
     */
    public synchronized List<String> transformedClassNames() {
        return transformed.stream().map(Class::getName).toList();
    }

    @Override
    public synchronized void close() {
        if (!installed.compareAndSet(true, false)) return;
        Throwable first = null;
        if (transformerRegistered) {
            try {
                instrumentation.removeTransformer(transformer);
            } catch (Throwable failure) {
                FatalErrors.rethrowIfFatal(failure);
                first = failure;
            }
            transformerRegistered = false;
        }
        if (publishedReceiver != null) {
            HostSlotRegistry.remove(CALLBACK_KEY, publishedReceiver);
            publishedReceiver = null;
        }
        final List<Class<?>> restore = List.copyOf(transformed);
        transformed.clear();
        if (first == null && BatchRetransform.isRestoreBatchActive()) {
            BatchRetransform.restoreOrDefer(
                    instrumentation,
                    restore,
                    null,
                    failure -> new IllegalStateException("Edit dispatch hook restoration failed", failure));
            return;
        }
        try {
            BatchRetransform.retransformWithFallback(instrumentation, restore);
        } catch (Throwable failure) {
            FatalErrors.rethrowIfFatal(failure);
            if (first == null) first = failure;
            else if (first != failure) first.addSuppressed(failure);
        }
        if (first != null) throw new IllegalStateException("Edit dispatch hook restoration failed", first);
    }
}
