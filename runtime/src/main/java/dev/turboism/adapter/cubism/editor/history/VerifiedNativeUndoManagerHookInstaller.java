package dev.turboism.adapter.cubism.editor.history;

import dev.turboism.adapter.cubism.optimization.BatchRetransform;
import dev.turboism.core.reflect.HostSlotRegistry;
import dev.turboism.core.runtime.work.FatalErrors;
import dev.turboism.mapping.verification.StaticSelector;
import dev.turboism.mapping.verification.VerifiedMemberResolver;
import dev.turboism.mapping.verification.selector.EditorHistoryIngressSelectorContract;
import java.lang.instrument.Instrumentation;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.BiPredicate;

/**
 * Installs and owns the verified event-driven {@code CUndoManager} observation hook.
 *
 * <p>Instruments {@code addEdit}, {@code undo}, {@code redo}, {@code clear}, {@code revert}, and
 * {@code undoRedoTo} on the verified {@code com/live2d/undo/CUndoManager} host class so every
 * manager — the active document and standalone sub-editor managers (MotionSync, Physics group list,
 * AutoDeformer creator, manual Mesh editor, Texture editor) — consults one synchronous veto before
 * the entry runs and is observed event-driven without timers or polling. Calling {@link #close()}
 * removes the transformer, clears the callback slot, and restores the original bytecode.</p>
 */
public final class VerifiedNativeUndoManagerHookInstaller implements AutoCloseable {

    /** System-property key holding the loader-neutral {@link BiPredicate} entry decision. */
    public static final String CALLBACK_KEY = "dev.turboism.editor-history.c-undo-manager.ingress";

    private static final String ADD_EDIT_DESC = "(Lcom/live2d/undo/ACUndoable;)Z";
    private static final String VOID_NO_ARGS_DESC = "()V";
    private static final String INT_VOID_DESC = "(I)V";

    private final Instrumentation instrumentation;
    private final ClassLoader hostClassLoader;
    private final String ownerInternalName;
    private final NativeUndoManagerTransformer transformer;
    private final AtomicBoolean installed = new AtomicBoolean(false);
    private volatile boolean transformerRegistered;
    private Class<?> transformedClass;
    private BiPredicate<Object, Object> publishedReceiver;
    private long stagedBeforeCount;
    private String stagedBinaryName;

    private VerifiedNativeUndoManagerHookInstaller(
            final Instrumentation instrumentation,
            final ClassLoader hostClassLoader,
            final String ownerInternalName,
            final List<NativeUndoManagerTransformer.MethodTarget> targets) {
        this.instrumentation = instrumentation;
        this.hostClassLoader = hostClassLoader;
        this.ownerInternalName = ownerInternalName;
        this.transformer = new NativeUndoManagerTransformer(ownerInternalName, targets, hostClassLoader, CALLBACK_KEY);
    }

    /**
     * Builds an installer for the verified {@code editor-model} resolver.
     *
     * @param instrumentation JVM instrumentation used to retransform {@code CUndoManager}
     * @param resolver verified {@code editor-model} resolver
     * @param hostClassLoader loader that defines {@code CUndoManager}
     * @return a configured, not-yet-installed hook installer
     * @throws IllegalArgumentException if authorization or verified method selectors are invalid
     */
    public static VerifiedNativeUndoManagerHookInstaller fromVerifiedResolver(
            final Instrumentation instrumentation,
            final VerifiedMemberResolver resolver,
            final ClassLoader hostClassLoader) {
        final VerifiedMemberResolver verified = Objects.requireNonNull(resolver, "resolver");
        if (!verified.authorizesFeature(
                EditorHistoryIngressSelectorContract.ADAPTER_SLICE_ID,
                EditorHistoryIngressSelectorContract.CAPABILITY_ID,
                EditorHistoryIngressSelectorContract.MANAGER_HOOK_ALIASES)) {
            throw new IllegalArgumentException("Native CUndoManager observation hook is not authorized.");
        }
        final List<NativeUndoManagerTransformer.MethodTarget> targets = new ArrayList<>(6);
        final StaticSelector addEdit = validateMethodSelector(
                verified, EditorHistoryIngressSelectorContract.MANAGER_ADD_EDIT_ALIAS, ADD_EDIT_DESC, null);
        final String owner = addEdit.ownerInternalName();
        targets.add(new NativeUndoManagerTransformer.MethodTarget(
                addEdit.memberName(), addEdit.descriptor(), NativeUndoManagerBridge.OP_ADD_EDIT, true));

        final StaticSelector undo = validateMethodSelector(
                verified, EditorHistoryIngressSelectorContract.MANAGER_UNDO_ALIAS, VOID_NO_ARGS_DESC, owner);
        targets.add(new NativeUndoManagerTransformer.MethodTarget(
                undo.memberName(), undo.descriptor(), NativeUndoManagerBridge.OP_UNDO, false));

        final StaticSelector redo = validateMethodSelector(
                verified, EditorHistoryIngressSelectorContract.MANAGER_REDO_ALIAS, VOID_NO_ARGS_DESC, owner);
        targets.add(new NativeUndoManagerTransformer.MethodTarget(
                redo.memberName(), redo.descriptor(), NativeUndoManagerBridge.OP_REDO, false));

        final StaticSelector clear = validateMethodSelector(
                verified, EditorHistoryIngressSelectorContract.MANAGER_CLEAR_ALIAS, VOID_NO_ARGS_DESC, owner);
        targets.add(new NativeUndoManagerTransformer.MethodTarget(
                clear.memberName(), clear.descriptor(), NativeUndoManagerBridge.OP_CLEAR, false));

        final StaticSelector revert = validateMethodSelector(
                verified, EditorHistoryIngressSelectorContract.MANAGER_REVERT_ALIAS, VOID_NO_ARGS_DESC, owner);
        targets.add(new NativeUndoManagerTransformer.MethodTarget(
                revert.memberName(), revert.descriptor(), NativeUndoManagerBridge.OP_REVERT, false));

        final StaticSelector undoRedoTo = validateMethodSelector(
                verified, EditorHistoryIngressSelectorContract.MANAGER_UNDO_REDO_TO_ALIAS, INT_VOID_DESC, owner);
        targets.add(new NativeUndoManagerTransformer.MethodTarget(
                undoRedoTo.memberName(), undoRedoTo.descriptor(), NativeUndoManagerBridge.OP_UNDO_REDO_TO, false));

        return new VerifiedNativeUndoManagerHookInstaller(
                Objects.requireNonNull(instrumentation, "instrumentation"),
                Objects.requireNonNull(hostClassLoader, "hostClassLoader"),
                owner,
                targets);
    }

    private static StaticSelector validateMethodSelector(
            final VerifiedMemberResolver verified,
            final String alias,
            final String expectedDescriptor,
            final String expectedOwner) {
        final StaticSelector selector = verified.verifiedSelector(alias);
        if (selector.kind() != StaticSelector.Kind.METHOD
                || !expectedDescriptor.equals(selector.descriptor())
                || (selector.forbiddenAccessFlags() & StaticSelector.ACCESS_STATIC) == 0) {
            throw new IllegalArgumentException("Verified CUndoManager method selector is invalid: " + alias);
        }
        if (expectedOwner != null && !expectedOwner.equals(selector.ownerInternalName())) {
            throw new IllegalArgumentException("CUndoManager method selectors must share one owner: " + alias);
        }
        return selector;
    }

    /**
     * Publishes the loader-neutral callback and retransforms {@code CUndoManager}.
     *
     * @param receiver loader-neutral entry decision receiving {@code (manager, editOrOperationToken)} and
     *     answering {@code true} when the entry must not run
     * @throws Exception if retransformation is unavailable or fails
     */
    public synchronized void install(final BiPredicate<Object, Object> receiver) throws Exception {
        Objects.requireNonNull(receiver, "receiver");
        if (!installed.compareAndSet(false, true)) {
            return;
        }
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
                    return VerifiedNativeUndoManagerHookInstaller.this.prepareAndRegister(receiver);
                }

                @Override
                public void finishAfterRetransform() {
                    VerifiedNativeUndoManagerHookInstaller.this.finishAfterRetransform();
                }

                @Override
                public void weave() {
                    VerifiedNativeUndoManagerHookInstaller.this.weaveInline(receiver);
                }

                @Override
                public void resetAfterBatchRollback() {
                    VerifiedNativeUndoManagerHookInstaller.this.close();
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
            throw new IllegalStateException("Native CUndoManager hook installation failed", failure);
        }
    }

    private synchronized List<Class<?>> prepareAndRegister(final BiPredicate<Object, Object> receiver) {
        installed.set(true);
        if (HostSlotRegistry.putIfAbsent(CALLBACK_KEY, receiver) != null) {
            throw new IllegalStateException(
                    "Native CUndoManager callback slot is already owned by another installation");
        }
        publishedReceiver = receiver;
        instrumentation.addTransformer(transformer, true);
        transformerRegistered = true;
        final String binaryName = ownerInternalName.replace('/', '.');
        try {
            final Class<?> loaded = Class.forName(binaryName, false, hostClassLoader);
            if (loaded.getClassLoader() != hostClassLoader || !instrumentation.isModifiableClass(loaded)) {
                throw new IllegalStateException("Native CUndoManager target class is not modifiable: " + binaryName);
            }
            transformedClass = loaded;
            stagedBeforeCount = transformer.successfulTransformationCount();
            stagedBinaryName = binaryName;
            return List.of(loaded);
        } catch (Exception failure) {
            throw new IllegalStateException("Native CUndoManager hook retransformation failed: " + binaryName, failure);
        }
    }

    private synchronized void finishAfterRetransform() {
        if (transformer.successfulTransformationCount() <= stagedBeforeCount) {
            throw new IllegalStateException("Native CUndoManager target class was not patched: " + stagedBinaryName);
        }
    }

    private synchronized void weaveInline(final BiPredicate<Object, Object> receiver) {
        final List<Class<?>> targets = prepareAndRegister(receiver);
        try {
            if (!targets.isEmpty()) {
                BatchRetransform.retransformWithFallback(instrumentation, targets);
            }
            finishAfterRetransform();
        } catch (Exception failure) {
            throw new IllegalStateException(
                    "Native CUndoManager hook retransformation failed: " + stagedBinaryName, failure);
        }
    }

    /** {@return whether the hook is currently installed} */
    public synchronized boolean isInstalled() {
        return installed.get();
    }

    /** {@return the binary names of classes retransformed by this installer} */
    public synchronized List<String> retransformedClassNames() {
        return transformedClass == null ? List.of() : List.of(transformedClass.getName());
    }

    @Override
    public synchronized void close() {
        if (!installed.compareAndSet(true, false)) {
            return;
        }
        Throwable failure = null;
        if (transformerRegistered) {
            transformerRegistered = false;
            try {
                instrumentation.removeTransformer(transformer);
            } catch (Throwable removalFailure) {
                FatalErrors.rethrowIfFatal(removalFailure);
                failure = appendFailure(failure, removalFailure);
            }
        }
        if (publishedReceiver != null) {
            HostSlotRegistry.remove(CALLBACK_KEY, publishedReceiver);
            publishedReceiver = null;
        }
        final Class<?> toRestore = transformedClass;
        transformedClass = null;
        if (toRestore != null && instrumentation.isModifiableClass(toRestore)) {
            if (failure == null && BatchRetransform.isRestoreBatchActive()) {
                BatchRetransform.restoreOrDefer(
                        instrumentation,
                        List.of(toRestore),
                        null,
                        restorationFailure -> new IllegalStateException(
                                "Native CUndoManager hook cleanup failed", restorationFailure));
                return;
            }
            try {
                instrumentation.retransformClasses(toRestore);
            } catch (Throwable restorationFailure) {
                FatalErrors.rethrowIfFatal(restorationFailure);
                failure = appendFailure(failure, restorationFailure);
            }
        }
        if (failure != null) {
            throw new IllegalStateException("Native CUndoManager hook cleanup failed", failure);
        }
    }

    private static Throwable appendFailure(final Throwable first, final Throwable next) {
        if (first == null) {
            return next;
        }
        if (first != next) {
            first.addSuppressed(next);
        }
        return first;
    }
}
