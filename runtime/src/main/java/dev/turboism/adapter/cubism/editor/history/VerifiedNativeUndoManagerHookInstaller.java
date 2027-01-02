package dev.turboism.adapter.cubism.editor.history;

import dev.turboism.core.reflect.HostSlotRegistry;
import dev.turboism.core.runtime.work.FatalErrors;
import dev.turboism.mapping.verification.contract.StaticSelector;
import dev.turboism.mapping.verification.resolver.VerifiedMemberResolver;
import dev.turboism.mapping.verification.selector.EditorHistoryIngressSelectorContract;
import java.lang.instrument.Instrumentation;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.function.BiConsumer;
import java.util.function.BiPredicate;

/**
 * Installs and owns the verified event-driven {@code CUndoManager} observation hook.
 *
 * <p>Instruments {@code addEdit}, {@code undo}, {@code redo}, {@code clear}, {@code revert},
 * {@code undoRedoTo}, and {@code createGroupUndoForAllHistory} on the verified
 * {@code com/live2d/undo/CUndoManager} host class with decoupled entry veto and post-return
 * observation slots. Calling {@link #close()} removes the transformer, clears both callback slots,
 * and restores the original bytecode.</p>
 */
public final class VerifiedNativeUndoManagerHookInstaller implements AutoCloseable {

    /** System-property key holding the loader-neutral {@link BiPredicate} entry veto decision. */
    public static final String CALLBACK_KEY = "dev.turboism.editor-history.c-undo-manager.ingress";

    /** System-property key holding the loader-neutral {@link BiConsumer} post-return observer. */
    public static final String OBSERVE_CALLBACK_KEY = "dev.turboism.editor-history.c-undo-manager.observe";

    private static final String ADD_EDIT_DESC = "(Lcom/live2d/undo/ACUndoable;)Z";
    private static final String VOID_NO_ARGS_DESC = "()V";
    private static final String INT_VOID_DESC = "(I)V";
    private static final String CREATE_GROUP_UNDO_DESC = "(Ljava/lang/String;Z)Lcom/live2d/undo/GroupUndo;";
    private static final String BOOLEAN_DESC = "Z";
    private static final String INT_DESC = "I";

    private static final HistoryHookLifecycle.Messages LIFECYCLE_MESSAGES = new HistoryHookLifecycle.Messages(
            "Native CUndoManager hook installation failed",
            "Native CUndoManager callback slot is already owned by another installation",
            "Native CUndoManager target class is not modifiable: ",
            "Native CUndoManager hook retransformation failed: ",
            "Native CUndoManager target class was not patched: ",
            "Native CUndoManager hook cleanup failed");

    private final HistoryHookLifecycle<BiPredicate<Object, Object>> lifecycle;
    private BiConsumer<Object, Object> publishedObserver;

    private VerifiedNativeUndoManagerHookInstaller(
            final Instrumentation instrumentation,
            final ClassLoader hostClassLoader,
            final Path hostArtifact,
            final String ownerInternalName,
            final List<NativeUndoManagerTransformer.MethodTarget> targets,
            final NativeUndoManagerTransformer.FieldTarget enabledField,
            final NativeUndoManagerTransformer.FieldTarget currentPosField) {
        final NativeUndoManagerTransformer transformer = new NativeUndoManagerTransformer(
                ownerInternalName,
                targets,
                enabledField,
                currentPosField,
                hostClassLoader,
                CALLBACK_KEY,
                OBSERVE_CALLBACK_KEY);
        this.lifecycle = new HistoryHookLifecycle<>(
                instrumentation,
                hostClassLoader,
                hostArtifact,
                CALLBACK_KEY,
                List.of(transformer),
                List.of(new HistoryHookLifecycle.Target(
                        ownerInternalName, true, transformer::successfulTransformationCount)),
                HistoryHookLifecycle.RestoreMode.DIRECT_RETRANSFORM,
                HistoryHookLifecycle.InlineFailureFormat.FIRST_TARGET,
                LIFECYCLE_MESSAGES);
    }

    /**
     * Builds an installer for the verified {@code editor-model} resolver.
     *
     * @param instrumentation JVM instrumentation used to retransform {@code CUndoManager}
     * @param resolver verified {@code editor-model} resolver
     * @param hostClassLoader loader that defines {@code CUndoManager}
     * @return a configured, not-yet-installed hook installer
     * @throws IllegalArgumentException if authorization or verified method/field selectors are invalid
     */
    public static VerifiedNativeUndoManagerHookInstaller fromVerifiedResolver(
            final Instrumentation instrumentation,
            final VerifiedMemberResolver resolver,
            final ClassLoader hostClassLoader) {
        return fromVerifiedResolver(instrumentation, resolver, hostClassLoader, null);
    }

    /**
     * Builds an installer for the verified {@code editor-model} resolver, statically verifying
     * unloaded targets against {@code hostArtifact} when supplied.
     *
     * @param instrumentation JVM instrumentation used to retransform {@code CUndoManager}
     * @param resolver verified {@code editor-model} resolver
     * @param hostClassLoader loader that defines {@code CUndoManager}
     * @param hostArtifact optional Cubism JAR path for static verification of unloaded targets
     * @return a configured, not-yet-installed hook installer
     */
    public static VerifiedNativeUndoManagerHookInstaller fromVerifiedResolver(
            final Instrumentation instrumentation,
            final VerifiedMemberResolver resolver,
            final ClassLoader hostClassLoader,
            final Path hostArtifact) {
        final VerifiedMemberResolver verified = Objects.requireNonNull(resolver, "resolver");
        if (!verified.authorizesFeature(
                EditorHistoryIngressSelectorContract.ADAPTER_SLICE_ID,
                EditorHistoryIngressSelectorContract.CAPABILITY_ID,
                EditorHistoryIngressSelectorContract.MANAGER_HOOK_ALIASES)) {
            throw new IllegalArgumentException("Native CUndoManager observation hook is not authorized.");
        }
        final List<NativeUndoManagerTransformer.MethodTarget> targets = new ArrayList<>(7);
        final StaticSelector addEdit = validateMethodSelector(
                verified, EditorHistoryIngressSelectorContract.MANAGER_ADD_EDIT_ALIAS, ADD_EDIT_DESC, null);
        final String owner = addEdit.ownerInternalName();
        targets.add(new NativeUndoManagerTransformer.MethodTarget(
                addEdit.memberName(),
                addEdit.descriptor(),
                NativeUndoManagerBridge.OP_ADD_EDIT,
                true,
                true,
                NativeUndoManagerTransformer.ReturnMode.BOOLEAN_ADD_EDIT));

        final StaticSelector undo = validateMethodSelector(
                verified, EditorHistoryIngressSelectorContract.MANAGER_UNDO_ALIAS, VOID_NO_ARGS_DESC, owner);
        targets.add(new NativeUndoManagerTransformer.MethodTarget(
                undo.memberName(),
                undo.descriptor(),
                NativeUndoManagerBridge.OP_UNDO,
                false,
                true,
                NativeUndoManagerTransformer.ReturnMode.VOID_RETURN));

        final StaticSelector redo = validateMethodSelector(
                verified, EditorHistoryIngressSelectorContract.MANAGER_REDO_ALIAS, VOID_NO_ARGS_DESC, owner);
        targets.add(new NativeUndoManagerTransformer.MethodTarget(
                redo.memberName(),
                redo.descriptor(),
                NativeUndoManagerBridge.OP_REDO,
                false,
                true,
                NativeUndoManagerTransformer.ReturnMode.VOID_RETURN));

        final StaticSelector clear = validateMethodSelector(
                verified, EditorHistoryIngressSelectorContract.MANAGER_CLEAR_ALIAS, VOID_NO_ARGS_DESC, owner);
        targets.add(new NativeUndoManagerTransformer.MethodTarget(
                clear.memberName(),
                clear.descriptor(),
                NativeUndoManagerBridge.OP_CLEAR,
                false,
                true,
                NativeUndoManagerTransformer.ReturnMode.VOID_RETURN));

        final StaticSelector revert = validateMethodSelector(
                verified, EditorHistoryIngressSelectorContract.MANAGER_REVERT_ALIAS, VOID_NO_ARGS_DESC, owner);
        targets.add(new NativeUndoManagerTransformer.MethodTarget(
                revert.memberName(),
                revert.descriptor(),
                NativeUndoManagerBridge.OP_REVERT,
                false,
                true,
                NativeUndoManagerTransformer.ReturnMode.VOID_RETURN));

        final StaticSelector undoRedoTo = validateMethodSelector(
                verified, EditorHistoryIngressSelectorContract.MANAGER_UNDO_REDO_TO_ALIAS, INT_VOID_DESC, owner);
        targets.add(new NativeUndoManagerTransformer.MethodTarget(
                undoRedoTo.memberName(),
                undoRedoTo.descriptor(),
                NativeUndoManagerBridge.OP_UNDO_REDO_TO,
                false,
                true,
                NativeUndoManagerTransformer.ReturnMode.VOID_POSITION_CHANGED));

        final StaticSelector createGroupUndo = validateMethodSelector(
                verified,
                EditorHistoryIngressSelectorContract.MANAGER_CREATE_GROUP_UNDO_FOR_ALL_HISTORY_ALIAS,
                CREATE_GROUP_UNDO_DESC,
                owner);
        targets.add(new NativeUndoManagerTransformer.MethodTarget(
                createGroupUndo.memberName(),
                createGroupUndo.descriptor(),
                NativeUndoManagerBridge.OP_GROUP_CLEAR,
                false,
                false,
                NativeUndoManagerTransformer.ReturnMode.OBJECT_RETURN));

        final StaticSelector enabled = validateFieldSelector(
                verified, EditorHistoryIngressSelectorContract.MANAGER_ENABLED_FIELD_ALIAS, BOOLEAN_DESC, owner);
        final StaticSelector currentPos = validateFieldSelector(
                verified, EditorHistoryIngressSelectorContract.MANAGER_CURRENT_POS_FIELD_ALIAS, INT_DESC, owner);

        return new VerifiedNativeUndoManagerHookInstaller(
                Objects.requireNonNull(instrumentation, "instrumentation"),
                Objects.requireNonNull(hostClassLoader, "hostClassLoader"),
                hostArtifact,
                owner,
                targets,
                new NativeUndoManagerTransformer.FieldTarget(enabled.memberName(), enabled.descriptor()),
                new NativeUndoManagerTransformer.FieldTarget(currentPos.memberName(), currentPos.descriptor()));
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

    private static StaticSelector validateFieldSelector(
            final VerifiedMemberResolver verified,
            final String alias,
            final String expectedDescriptor,
            final String expectedOwner) {
        final StaticSelector selector = verified.verifiedSelector(alias);
        if (selector.kind() != StaticSelector.Kind.FIELD
                || !expectedDescriptor.equals(selector.descriptor())
                || (selector.forbiddenAccessFlags() & StaticSelector.ACCESS_STATIC) == 0) {
            throw new IllegalArgumentException("Verified CUndoManager field selector is invalid: " + alias);
        }
        if (expectedOwner != null && !expectedOwner.equals(selector.ownerInternalName())) {
            throw new IllegalArgumentException("CUndoManager field selectors must share one owner: " + alias);
        }
        return selector;
    }

    /**
     * Publishes both loader-neutral callbacks and retransforms {@code CUndoManager}.
     *
     * @param vetoReceiver loader-neutral entry veto decision receiving {@code (manager, editOrOperationToken)}
     * @param observeReceiver loader-neutral post-return observer receiving {@code (manager, editOrOperationToken)}
     * @throws Exception if retransformation is unavailable or fails
     */
    public synchronized void install(
            final BiPredicate<Object, Object> vetoReceiver, final BiConsumer<Object, Object> observeReceiver)
            throws Exception {
        Objects.requireNonNull(vetoReceiver, "vetoReceiver");
        Objects.requireNonNull(observeReceiver, "observeReceiver");
        if (lifecycle.isInstalled()) {
            return;
        }
        if (HostSlotRegistry.putIfAbsent(OBSERVE_CALLBACK_KEY, observeReceiver) != null) {
            throw new IllegalStateException("Native CUndoManager observe callback slot is already owned");
        }
        publishedObserver = observeReceiver;
        try {
            lifecycle.install(vetoReceiver);
        } catch (final Throwable failure) {
            FatalErrors.rethrowIfFatal(failure);
            removeObserverSlot();
            if (failure instanceof Exception exception) {
                throw exception;
            }
            throw new IllegalStateException(LIFECYCLE_MESSAGES.installationFailed(), failure);
        }
    }

    /** {@return whether the hook is currently installed} */
    public synchronized boolean isInstalled() {
        return lifecycle.isInstalled();
    }

    /** {@return the binary names of classes retransformed by this installer} */
    public synchronized List<String> retransformedClassNames() {
        return lifecycle.retransformedClassNames();
    }

    @Override
    public synchronized void close() {
        try {
            lifecycle.close();
        } finally {
            removeObserverSlot();
        }
    }

    private void removeObserverSlot() {
        if (publishedObserver != null) {
            HostSlotRegistry.remove(OBSERVE_CALLBACK_KEY, publishedObserver);
            publishedObserver = null;
        }
    }
}
