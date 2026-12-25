package dev.turboism.adapter.cubism.editor.history;

import dev.turboism.adapter.cubism.optimization.BatchRetransform;
import dev.turboism.core.runtime.work.FatalErrors;
import dev.turboism.mapping.verification.EditorSwingHistorySliceLoader;
import dev.turboism.mapping.verification.StaticSelector;
import dev.turboism.mapping.verification.VerifiedMemberResolver;
import java.lang.instrument.Instrumentation;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.BiConsumer;

/**
 * Installs and owns the verified event-driven Swing {@code UndoManager} bytecode hook.
 *
 * <p>All target symbols are resolved from the verified {@code editor-swing-history} slice resolver.
 * Calling {@link #close()} removes the transformer, clears the loader-neutral callback slot, and
 * retransforms the host class to restore its original bytecode cleanly.</p>
 */
public final class VerifiedSwingUndoHookInstaller implements AutoCloseable {

    /** System-property key holding the loader-neutral {@link BiConsumer} receiver. */
    public static final String CALLBACK_KEY = "dev.turboism.editor-swing-history.undo-manager.ingress";

    private static final String ADD_EDIT_NAME = "addEdit";
    private static final String ADD_EDIT_DESC = "(Ljavax/swing/undo/UndoableEdit;)Z";
    private static final String UNDO_NAME = "undo";
    private static final String REDO_NAME = "redo";
    private static final String UNDO_OR_REDO_NAME = "undoOrRedo";
    private static final String DISCARD_ALL_EDITS_NAME = "discardAllEdits";
    private static final String VOID_NO_ARGS_DESC = "()V";
    private static final String BOOLEAN_DESC = "Z";

    private final Instrumentation instrumentation;
    private final ClassLoader hostClassLoader;
    private final String ownerInternalName;
    private final SwingUndoTransformer transformer;
    private final AtomicBoolean installed = new AtomicBoolean(false);
    private volatile boolean transformerRegistered;
    private Class<?> transformedClass;
    private BiConsumer<Object, Object> publishedReceiver;
    private long stagedBeforeCount;
    private String stagedBinaryName;

    private VerifiedSwingUndoHookInstaller(
            final Instrumentation instrumentation,
            final ClassLoader hostClassLoader,
            final String ownerInternalName,
            final List<SwingUndoTransformer.MethodTarget> targets,
            final String recordingEnabledFieldName,
            final String recordingEnabledFieldDescriptor) {
        this.instrumentation = instrumentation;
        this.hostClassLoader = hostClassLoader;
        this.ownerInternalName = ownerInternalName;
        this.transformer = new SwingUndoTransformer(
                ownerInternalName,
                targets,
                hostClassLoader,
                CALLBACK_KEY,
                recordingEnabledFieldName,
                recordingEnabledFieldDescriptor);
    }

    /**
     * Builds an installer for the verified {@code editor-swing-history} resolver.
     *
     * @param instrumentation the JVM instrumentation used to retransform the host class
     * @param swingHistoryResolver verified resolver for the {@code editor-swing-history} slice
     * @param hostClassLoader loader that defines the host Swing {@code UndoManager} class
     * @return a configured, not-yet-installed hook installer
     * @throws IllegalArgumentException if authorization or verified method selectors are invalid
     */
    public static VerifiedSwingUndoHookInstaller fromVerifiedResolver(
            final Instrumentation instrumentation,
            final VerifiedMemberResolver swingHistoryResolver,
            final ClassLoader hostClassLoader) {
        final VerifiedMemberResolver verified = Objects.requireNonNull(swingHistoryResolver, "swingHistoryResolver");
        if (!verified.authorizesFeature(
                EditorSwingHistorySliceLoader.ADAPTER_SLICE_ID,
                EditorSwingHistorySliceLoader.CAPABILITY_SWING_INGRESS,
                EditorSwingHistorySliceLoader.REQUIRED_HOOK_ALIASES)) {
            throw new IllegalArgumentException("Swing undo ingress hook is not authorized.");
        }
        final List<SwingUndoTransformer.MethodTarget> targets = new ArrayList<>(6);
        final String owner = validateMethodSelector(
                verified, EditorSwingHistorySliceLoader.MANAGER_ADD_EDIT_ALIAS, ADD_EDIT_NAME, ADD_EDIT_DESC, null);
        targets.add(new SwingUndoTransformer.MethodTarget(ADD_EDIT_NAME, ADD_EDIT_DESC, SwingUndoBridge.OP_ADD_EDIT));

        validateMethodSelector(
                verified, EditorSwingHistorySliceLoader.MANAGER_UNDO_ALIAS, UNDO_NAME, VOID_NO_ARGS_DESC, owner);
        targets.add(new SwingUndoTransformer.MethodTarget(UNDO_NAME, VOID_NO_ARGS_DESC, SwingUndoBridge.OP_UNDO));

        validateMethodSelector(
                verified, EditorSwingHistorySliceLoader.MANAGER_REDO_ALIAS, REDO_NAME, VOID_NO_ARGS_DESC, owner);
        targets.add(new SwingUndoTransformer.MethodTarget(REDO_NAME, VOID_NO_ARGS_DESC, SwingUndoBridge.OP_REDO));

        validateMethodSelector(
                verified,
                EditorSwingHistorySliceLoader.MANAGER_UNDO_OR_REDO_ALIAS,
                UNDO_OR_REDO_NAME,
                VOID_NO_ARGS_DESC,
                owner);
        targets.add(new SwingUndoTransformer.MethodTarget(
                UNDO_OR_REDO_NAME, VOID_NO_ARGS_DESC, SwingUndoBridge.OP_UNDO_OR_REDO));

        validateMethodSelector(
                verified,
                EditorSwingHistorySliceLoader.MANAGER_DISCARD_ALL_EDITS_ALIAS,
                DISCARD_ALL_EDITS_NAME,
                VOID_NO_ARGS_DESC,
                owner);
        targets.add(new SwingUndoTransformer.MethodTarget(
                DISCARD_ALL_EDITS_NAME, VOID_NO_ARGS_DESC, SwingUndoBridge.OP_DISCARD_ALL_EDITS));

        final StaticSelector endGroupSelector = validateVerifiedMethodSelector(
                verified, EditorSwingHistorySliceLoader.MANAGER_END_GROUP_ALIAS, VOID_NO_ARGS_DESC, owner);
        targets.add(new SwingUndoTransformer.MethodTarget(
                endGroupSelector.memberName(), VOID_NO_ARGS_DESC, SwingUndoBridge.OP_END_GROUP));

        final StaticSelector recordingFieldSelector = validateVerifiedFieldSelector(
                verified, EditorSwingHistorySliceLoader.MANAGER_RECORDING_ENABLED_ALIAS, BOOLEAN_DESC, owner);

        return new VerifiedSwingUndoHookInstaller(
                Objects.requireNonNull(instrumentation, "instrumentation"),
                Objects.requireNonNull(hostClassLoader, "hostClassLoader"),
                owner,
                targets,
                recordingFieldSelector.memberName(),
                recordingFieldSelector.descriptor());
    }

    private static String validateMethodSelector(
            final VerifiedMemberResolver verified,
            final String alias,
            final String expectedName,
            final String expectedDescriptor,
            final String expectedOwner) {
        final StaticSelector selector = verified.verifiedSelector(alias);
        if (selector.kind() != StaticSelector.Kind.METHOD
                || !expectedName.equals(selector.memberName())
                || !expectedDescriptor.equals(selector.descriptor())
                || (selector.forbiddenAccessFlags() & StaticSelector.ACCESS_STATIC) == 0) {
            throw new IllegalArgumentException("Verified Swing undo method selector is invalid: " + alias);
        }
        if (expectedOwner != null && !expectedOwner.equals(selector.ownerInternalName())) {
            throw new IllegalArgumentException("Swing undo method selectors must share one owner: " + alias);
        }
        return selector.ownerInternalName();
    }

    private static StaticSelector validateVerifiedMethodSelector(
            final VerifiedMemberResolver verified,
            final String alias,
            final String expectedDescriptor,
            final String expectedOwner) {
        final StaticSelector selector = verified.verifiedSelector(alias);
        if (selector.kind() != StaticSelector.Kind.METHOD
                || selector.memberName() == null
                || selector.memberName().isBlank()
                || !expectedDescriptor.equals(selector.descriptor())
                || (selector.forbiddenAccessFlags() & StaticSelector.ACCESS_STATIC) == 0) {
            throw new IllegalArgumentException("Verified Swing undo method selector is invalid: " + alias);
        }
        if (!expectedOwner.equals(selector.ownerInternalName())) {
            throw new IllegalArgumentException("Swing undo method selectors must share one owner: " + alias);
        }
        return selector;
    }

    private static StaticSelector validateVerifiedFieldSelector(
            final VerifiedMemberResolver verified,
            final String alias,
            final String expectedDescriptor,
            final String expectedOwner) {
        final StaticSelector selector = verified.verifiedSelector(alias);
        if (selector.kind() != StaticSelector.Kind.FIELD
                || selector.memberName() == null
                || selector.memberName().isBlank()
                || !expectedDescriptor.equals(selector.descriptor())
                || (selector.forbiddenAccessFlags() & StaticSelector.ACCESS_STATIC) == 0) {
            throw new IllegalArgumentException("Verified Swing undo field selector is invalid: " + alias);
        }
        if (!expectedOwner.equals(selector.ownerInternalName())) {
            throw new IllegalArgumentException("Swing undo field selectors must share one owner: " + alias);
        }
        return selector;
    }

    /**
     * Publishes the loader-neutral callback and retransforms the host Swing {@code UndoManager}.
     *
     * @param receiver loader-neutral callback receiving {@code (undoManager, editOrOperationToken)}
     * @throws IllegalStateException if retransformation is unavailable or fails
     */
    public synchronized void install(final BiConsumer<Object, Object> receiver) throws Exception {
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
                    return VerifiedSwingUndoHookInstaller.this.prepareAndRegister(receiver);
                }

                @Override
                public void finishAfterRetransform() {
                    VerifiedSwingUndoHookInstaller.this.finishAfterRetransform();
                }

                @Override
                public void weave() {
                    VerifiedSwingUndoHookInstaller.this.weaveInline(receiver);
                }

                @Override
                public void resetAfterBatchRollback() {
                    VerifiedSwingUndoHookInstaller.this.close();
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
            throw new IllegalStateException("Swing undo hook installation failed", failure);
        }
    }

    private synchronized List<Class<?>> prepareAndRegister(final BiConsumer<Object, Object> receiver) {
        installed.set(true);
        if (System.getProperties().putIfAbsent(CALLBACK_KEY, receiver) != null) {
            throw new IllegalStateException("Swing undo callback slot is already owned by another installation");
        }
        publishedReceiver = receiver;
        instrumentation.addTransformer(transformer, true);
        transformerRegistered = true;
        final String binaryName = ownerInternalName.replace('/', '.');
        try {
            final Class<?> loaded = Class.forName(binaryName, false, hostClassLoader);
            if (loaded.getClassLoader() != hostClassLoader || !instrumentation.isModifiableClass(loaded)) {
                throw new IllegalStateException("Swing undo target class is not modifiable: " + binaryName);
            }
            transformedClass = loaded;
            stagedBeforeCount = transformer.successfulTransformationCount();
            stagedBinaryName = binaryName;
            return List.of(loaded);
        } catch (Exception failure) {
            throw new IllegalStateException("Swing undo hook retransformation failed: " + binaryName, failure);
        }
    }

    private synchronized void finishAfterRetransform() {
        if (transformer.successfulTransformationCount() <= stagedBeforeCount) {
            throw new IllegalStateException("Swing undo target class was not patched: " + stagedBinaryName);
        }
    }

    private synchronized void weaveInline(final BiConsumer<Object, Object> receiver) {
        final List<Class<?>> targets = prepareAndRegister(receiver);
        try {
            if (!targets.isEmpty()) {
                instrumentation.retransformClasses(targets.toArray(Class<?>[]::new));
            }
            finishAfterRetransform();
        } catch (Exception failure) {
            throw new IllegalStateException("Swing undo hook retransformation failed: " + stagedBinaryName, failure);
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
            System.getProperties().remove(CALLBACK_KEY, publishedReceiver);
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
                        restorationFailure ->
                                new IllegalStateException("Swing undo hook cleanup failed", restorationFailure));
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
            throw new IllegalStateException("Swing undo hook cleanup failed", failure);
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
