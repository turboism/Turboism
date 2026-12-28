package dev.turboism.adapter.cubism.editor.history;

import dev.turboism.mapping.verification.StaticSelector;
import dev.turboism.mapping.verification.VerifiedMemberResolver;
import dev.turboism.mapping.verification.selector.EditorHistoryIngressSelectorContract;
import java.lang.instrument.Instrumentation;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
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

    private static final HistoryHookLifecycle.Messages LIFECYCLE_MESSAGES = new HistoryHookLifecycle.Messages(
            "Native CUndoManager hook installation failed",
            "Native CUndoManager callback slot is already owned by another installation",
            "Native CUndoManager target class is not modifiable: ",
            "Native CUndoManager hook retransformation failed: ",
            "Native CUndoManager target class was not patched: ",
            "Native CUndoManager hook cleanup failed");

    private final HistoryHookLifecycle<BiPredicate<Object, Object>> lifecycle;

    private VerifiedNativeUndoManagerHookInstaller(
            final Instrumentation instrumentation,
            final ClassLoader hostClassLoader,
            final String ownerInternalName,
            final List<NativeUndoManagerTransformer.MethodTarget> targets) {
        final NativeUndoManagerTransformer transformer =
                new NativeUndoManagerTransformer(ownerInternalName, targets, hostClassLoader, CALLBACK_KEY);
        this.lifecycle = new HistoryHookLifecycle<>(
                instrumentation,
                hostClassLoader,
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
        lifecycle.install(receiver);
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
        lifecycle.close();
    }
}
