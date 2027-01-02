package dev.turboism.adapter.cubism.editor.history;

import dev.turboism.mapping.verification.EditorSwingHistorySliceLoader;
import dev.turboism.mapping.verification.contract.StaticSelector;
import dev.turboism.mapping.verification.resolver.VerifiedMemberResolver;
import java.lang.instrument.Instrumentation;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.function.BiConsumer;

/**
 * Installs and owns the verified event-driven Swing and parallel sub-editor undo bytecode hooks.
 *
 * <p>Covers all verified host-class-boundary undo targets in {@code editor-swing-history}:</p>
 * <ul>
 *   <li>Primary Swing {@code UndoManager} subclass ({@code jp/noids/ui/l/n}).</li>
 *   <li>Parallel non-Swing undo manager ({@code jp/noids/ui/l/g}) implementing the shared undo
 *       interface ({@code jp/noids/ui/l/c}), mapping its clear/discard method to
 *       {@link SwingUndoBridge#OP_DISCARD_ALL_EDITS}.</li>
 *   <li>Host table and cell-editor call-site owners ({@code com/live2d/ui/swingImpl/E} and
 *       {@code E$d}) that invoke standard {@link javax.swing.undo.UndoManager} methods directly,
 *       without modifying any JDK bootstrap class.</li>
 * </ul>
 *
 * <p>All target symbols are resolved from the verified {@code editor-swing-history} slice resolver.
 * Calling {@link #close()} removes the transformer, clears the loader-neutral callback slot, and
 * retransforms every patched host class to restore its original bytecode cleanly.</p>
 */
public final class VerifiedSwingUndoHookInstaller implements AutoCloseable {

    /** System-property key holding the loader-neutral {@link BiConsumer} receiver. */
    public static final String CALLBACK_KEY = "dev.turboism.editor-swing-history.undo-manager.ingress";

    private static final String SWING_UNDO_MANAGER_OWNER = "javax/swing/undo/UndoManager";
    private static final String ADD_EDIT_NAME = "addEdit";
    private static final String ADD_EDIT_DESC = "(Ljavax/swing/undo/UndoableEdit;)Z";
    private static final String UNDO_NAME = "undo";
    private static final String REDO_NAME = "redo";
    private static final String UNDO_OR_REDO_NAME = "undoOrRedo";
    private static final String DISCARD_ALL_EDITS_NAME = "discardAllEdits";
    private static final String VOID_NO_ARGS_DESC = "()V";
    private static final String KEY_EVENT_VOID_DESC = "(Ljava/awt/event/KeyEvent;)V";
    private static final String BOOLEAN_NO_ARGS_DESC = "()Z";
    private static final String BOOLEAN_ARG_BOOLEAN_DESC = "(Z)Z";
    private static final Set<String> CHECKBOX_COMMIT_EDIT_DESCRIPTORS =
            Set.of(BOOLEAN_NO_ARGS_DESC, BOOLEAN_ARG_BOOLEAN_DESC);
    private static final String BOOLEAN_DESC = "Z";

    private static final HistoryHookLifecycle.Messages LIFECYCLE_MESSAGES = new HistoryHookLifecycle.Messages(
            "Swing undo hook installation failed",
            "Swing undo callback slot is already owned by another installation",
            "Swing undo target class is not modifiable: ",
            "Swing undo hook retransformation failed: ",
            "Swing undo target class was not patched: ",
            "Swing undo hook cleanup failed");

    private final HistoryHookLifecycle<BiConsumer<Object, Object>> lifecycle;

    private VerifiedSwingUndoHookInstaller(
            final Instrumentation instrumentation,
            final ClassLoader hostClassLoader,
            final Path hostArtifact,
            final List<SwingUndoTransformer.ClassTarget> classTargets) {
        final SwingUndoTransformer transformer = new SwingUndoTransformer(classTargets, hostClassLoader, CALLBACK_KEY);
        final List<HistoryHookLifecycle.Target> targets = new ArrayList<>(classTargets.size());
        for (int index = 0; index < classTargets.size(); index++) {
            final String owner = classTargets.get(index).ownerInternalName();
            targets.add(new HistoryHookLifecycle.Target(
                    owner, index == 0, () -> transformer.successfulTransformationCount(owner)));
        }
        this.lifecycle = new HistoryHookLifecycle<>(
                instrumentation,
                hostClassLoader,
                hostArtifact,
                CALLBACK_KEY,
                List.of(transformer),
                targets,
                HistoryHookLifecycle.RestoreMode.FILTERED_FALLBACK,
                HistoryHookLifecycle.InlineFailureFormat.JOINED_TARGETS,
                LIFECYCLE_MESSAGES);
    }

    /**
     * Builds an installer for the verified {@code editor-swing-history} resolver.
     *
     * @param instrumentation the JVM instrumentation used to retransform host classes
     * @param swingHistoryResolver verified resolver for the {@code editor-swing-history} slice
     * @param hostClassLoader loader that defines the host classes
     * @return a configured, not-yet-installed hook installer
     * @throws IllegalArgumentException if authorization or verified method selectors are invalid
     */
    public static VerifiedSwingUndoHookInstaller fromVerifiedResolver(
            final Instrumentation instrumentation,
            final VerifiedMemberResolver swingHistoryResolver,
            final ClassLoader hostClassLoader) {
        return fromVerifiedResolver(instrumentation, swingHistoryResolver, hostClassLoader, null);
    }

    /**
     * Builds an installer for the verified {@code editor-swing-history} resolver, statically
     * verifying unloaded targets against {@code hostArtifact} when supplied.
     *
     * @param instrumentation the JVM instrumentation used to retransform host classes
     * @param swingHistoryResolver verified resolver for the {@code editor-swing-history} slice
     * @param hostClassLoader loader that defines the host classes
     * @param hostArtifact optional Cubism JAR path for static verification of unloaded targets
     * @return a configured, not-yet-installed hook installer
     */
    public static VerifiedSwingUndoHookInstaller fromVerifiedResolver(
            final Instrumentation instrumentation,
            final VerifiedMemberResolver swingHistoryResolver,
            final ClassLoader hostClassLoader,
            final Path hostArtifact) {
        final VerifiedMemberResolver verified = Objects.requireNonNull(swingHistoryResolver, "swingHistoryResolver");
        if (!verified.authorizesFeature(
                EditorSwingHistorySliceLoader.ADAPTER_SLICE_ID,
                EditorSwingHistorySliceLoader.CAPABILITY_SWING_INGRESS,
                EditorSwingHistorySliceLoader.REQUIRED_HOOK_ALIASES)) {
            throw new IllegalArgumentException("Swing undo ingress hook is not authorized.");
        }
        final Map<String, ClassTargetBuilder> targetsByOwner = new LinkedHashMap<>(8);

        // 1. Primary Swing UndoManager subclass (jp/noids/ui/l/n)
        final List<SwingUndoTransformer.MethodTarget> primaryTargets = new ArrayList<>(6);
        final String primaryOwner = validateMethodSelector(
                verified, EditorSwingHistorySliceLoader.MANAGER_ADD_EDIT_ALIAS, ADD_EDIT_NAME, ADD_EDIT_DESC, null);
        primaryTargets.add(
                new SwingUndoTransformer.MethodTarget(ADD_EDIT_NAME, ADD_EDIT_DESC, SwingUndoBridge.OP_ADD_EDIT));

        validateMethodSelector(
                verified, EditorSwingHistorySliceLoader.MANAGER_UNDO_ALIAS, UNDO_NAME, VOID_NO_ARGS_DESC, primaryOwner);
        primaryTargets.add(
                new SwingUndoTransformer.MethodTarget(UNDO_NAME, VOID_NO_ARGS_DESC, SwingUndoBridge.OP_UNDO));

        validateMethodSelector(
                verified, EditorSwingHistorySliceLoader.MANAGER_REDO_ALIAS, REDO_NAME, VOID_NO_ARGS_DESC, primaryOwner);
        primaryTargets.add(
                new SwingUndoTransformer.MethodTarget(REDO_NAME, VOID_NO_ARGS_DESC, SwingUndoBridge.OP_REDO));

        validateMethodSelector(
                verified,
                EditorSwingHistorySliceLoader.MANAGER_UNDO_OR_REDO_ALIAS,
                UNDO_OR_REDO_NAME,
                VOID_NO_ARGS_DESC,
                primaryOwner);
        primaryTargets.add(new SwingUndoTransformer.MethodTarget(
                UNDO_OR_REDO_NAME, VOID_NO_ARGS_DESC, SwingUndoBridge.OP_UNDO_OR_REDO));

        validateMethodSelector(
                verified,
                EditorSwingHistorySliceLoader.MANAGER_DISCARD_ALL_EDITS_ALIAS,
                DISCARD_ALL_EDITS_NAME,
                VOID_NO_ARGS_DESC,
                primaryOwner);
        primaryTargets.add(new SwingUndoTransformer.MethodTarget(
                DISCARD_ALL_EDITS_NAME, VOID_NO_ARGS_DESC, SwingUndoBridge.OP_DISCARD_ALL_EDITS));

        final StaticSelector endGroupSelector = validateVerifiedMethodSelector(
                verified, EditorSwingHistorySliceLoader.MANAGER_END_GROUP_ALIAS, VOID_NO_ARGS_DESC, primaryOwner);
        primaryTargets.add(new SwingUndoTransformer.MethodTarget(
                endGroupSelector.memberName(), VOID_NO_ARGS_DESC, SwingUndoBridge.OP_END_GROUP));

        final StaticSelector recordingFieldSelector = validateVerifiedFieldSelector(
                verified, EditorSwingHistorySliceLoader.MANAGER_RECORDING_ENABLED_ALIAS, BOOLEAN_DESC, primaryOwner);

        addClassTarget(
                targetsByOwner,
                primaryOwner,
                primaryTargets,
                List.of(),
                new SwingUndoTransformer.RecordingFieldGuard(
                        recordingFieldSelector.ownerInternalName(),
                        recordingFieldSelector.memberName(),
                        recordingFieldSelector.descriptor()));

        // 2. Parallel non-Swing undo manager (jp/noids/ui/l/g) when authorized
        if (verified.authorizesFeature(
                EditorSwingHistorySliceLoader.ADAPTER_SLICE_ID,
                EditorSwingHistorySliceLoader.CAPABILITY_SWING_INGRESS,
                EditorSwingHistorySliceLoader.ALT_MANAGER_HOOK_ALIASES)) {
            final List<SwingUndoTransformer.MethodTarget> altTargets = new ArrayList<>(4);
            final StaticSelector altAddEdit = validateVerifiedMethodSelector(
                    verified, EditorSwingHistorySliceLoader.ALT_MANAGER_ADD_EDIT_ALIAS, ADD_EDIT_DESC, null);
            final String altOwner = altAddEdit.ownerInternalName();
            altTargets.add(new SwingUndoTransformer.MethodTarget(
                    altAddEdit.memberName(), altAddEdit.descriptor(), SwingUndoBridge.OP_ADD_EDIT));

            final StaticSelector altUndo = validateVerifiedMethodSelector(
                    verified, EditorSwingHistorySliceLoader.ALT_MANAGER_UNDO_ALIAS, VOID_NO_ARGS_DESC, altOwner);
            altTargets.add(new SwingUndoTransformer.MethodTarget(
                    altUndo.memberName(), altUndo.descriptor(), SwingUndoBridge.OP_UNDO));

            final StaticSelector altRedo = validateVerifiedMethodSelector(
                    verified, EditorSwingHistorySliceLoader.ALT_MANAGER_REDO_ALIAS, VOID_NO_ARGS_DESC, altOwner);
            altTargets.add(new SwingUndoTransformer.MethodTarget(
                    altRedo.memberName(), altRedo.descriptor(), SwingUndoBridge.OP_REDO));

            final StaticSelector altDiscard = validateVerifiedMethodSelector(
                    verified,
                    EditorSwingHistorySliceLoader.ALT_MANAGER_DISCARD_ALL_EDITS_ALIAS,
                    VOID_NO_ARGS_DESC,
                    altOwner);
            altTargets.add(new SwingUndoTransformer.MethodTarget(
                    altDiscard.memberName(), altDiscard.descriptor(), SwingUndoBridge.OP_DISCARD_ALL_EDITS));

            addClassTarget(targetsByOwner, altOwner, altTargets, List.of(), null);
        }

        // 3. Host table & cell editor call-site hooks when authorized
        if (verified.authorizesFeature(
                EditorSwingHistorySliceLoader.ADAPTER_SLICE_ID,
                EditorSwingHistorySliceLoader.CAPABILITY_SWING_INGRESS,
                EditorSwingHistorySliceLoader.TABLE_HOOK_ALIASES)) {
            final StaticSelector processKeyEvent = validateVerifiedMethodSelector(
                    verified, EditorSwingHistorySliceLoader.TABLE_PROCESS_KEY_EVENT_ALIAS, KEY_EVENT_VOID_DESC, null);
            addClassTarget(
                    targetsByOwner,
                    processKeyEvent.ownerInternalName(),
                    List.of(),
                    List.of(
                            new SwingUndoTransformer.CallSiteTarget(
                                    processKeyEvent.memberName(),
                                    processKeyEvent.descriptor(),
                                    SWING_UNDO_MANAGER_OWNER,
                                    UNDO_NAME,
                                    VOID_NO_ARGS_DESC,
                                    SwingUndoBridge.OP_UNDO,
                                    false),
                            new SwingUndoTransformer.CallSiteTarget(
                                    processKeyEvent.memberName(),
                                    processKeyEvent.descriptor(),
                                    SWING_UNDO_MANAGER_OWNER,
                                    REDO_NAME,
                                    VOID_NO_ARGS_DESC,
                                    SwingUndoBridge.OP_REDO,
                                    false)),
                    null);

            final StaticSelector stopCellEditing = validateVerifiedMethodSelector(
                    verified,
                    EditorSwingHistorySliceLoader.TABLE_CELL_EDITOR_STOP_CELL_EDITING_ALIAS,
                    BOOLEAN_NO_ARGS_DESC,
                    null);
            addAddEditCallSiteTarget(targetsByOwner, stopCellEditing);

            final StaticSelector checkboxCommitEdit = validateVerifiedMethodSelector(
                    verified,
                    EditorSwingHistorySliceLoader.TABLE_CHECKBOX_EDITOR_COMMIT_EDIT_ALIAS,
                    CHECKBOX_COMMIT_EDIT_DESCRIPTORS,
                    null);
            addAddEditCallSiteTarget(targetsByOwner, checkboxCommitEdit);
        }

        // 4. Parameter dialog table batch-edit call-site hooks (Cubism 5.3.00+) when authorized
        if (verified.authorizesFeature(
                EditorSwingHistorySliceLoader.ADAPTER_SLICE_ID,
                EditorSwingHistorySliceLoader.CAPABILITY_SWING_INGRESS,
                EditorSwingHistorySliceLoader.TABLE_PARAM_DIALOG_BATCH_HOOK_ALIASES)) {
            final StaticSelector batchCheckInvoke = validateVerifiedSingleObjectArgVoidMethodSelector(
                    verified, EditorSwingHistorySliceLoader.TABLE_PARAM_DIALOG_BATCH_CHECK_INVOKE_ALIAS);
            addAddEditCallSiteTarget(targetsByOwner, batchCheckInvoke);

            final StaticSelector batchUncheckInvoke = validateVerifiedSingleObjectArgVoidMethodSelector(
                    verified, EditorSwingHistorySliceLoader.TABLE_PARAM_DIALOG_BATCH_UNCHECK_INVOKE_ALIAS);
            addAddEditCallSiteTarget(targetsByOwner, batchUncheckInvoke);
        }

        // 5. Movie lazy-primitive edit undo() normal-return hooks when authorized
        if (verified.authorizesFeature(
                EditorSwingHistorySliceLoader.ADAPTER_SLICE_ID,
                EditorSwingHistorySliceLoader.CAPABILITY_SWING_INGRESS,
                EditorSwingHistorySliceLoader.LAZY_PRIMITIVE_AFTER_UNDO_HOOK_ALIASES)) {
            for (final String undoAlias : List.of(
                    EditorSwingHistorySliceLoader.MOVIE_START_EDIT_UNDO_ALIAS,
                    EditorSwingHistorySliceLoader.MOVIE_DURATION_EDIT_UNDO_ALIAS,
                    EditorSwingHistorySliceLoader.MOVIE_BOUNDS_EDIT_UNDO_ALIAS,
                    EditorSwingHistorySliceLoader.MOVIE_EDITOR_SCENE_BOUNDS_EDIT_UNDO_ALIAS)) {
                final String undoOwner =
                        validateMethodSelector(verified, undoAlias, UNDO_NAME, VOID_NO_ARGS_DESC, null);
                addClassTarget(
                        targetsByOwner,
                        undoOwner,
                        List.of(new SwingUndoTransformer.MethodTarget(
                                UNDO_NAME, VOID_NO_ARGS_DESC, SwingUndoBridge.OP_LAZY_PRIMITIVE_POPULATED)),
                        List.of(),
                        null);
            }
        }

        final List<SwingUndoTransformer.ClassTarget> classTargets =
                targetsByOwner.values().stream().map(ClassTargetBuilder::build).toList();

        return new VerifiedSwingUndoHookInstaller(
                Objects.requireNonNull(instrumentation, "instrumentation"),
                Objects.requireNonNull(hostClassLoader, "hostClassLoader"),
                hostArtifact,
                classTargets);
    }

    private static void addAddEditCallSiteTarget(
            final Map<String, ClassTargetBuilder> targetsByOwner, final StaticSelector callerSelector) {
        addClassTarget(
                targetsByOwner,
                callerSelector.ownerInternalName(),
                List.of(),
                List.of(new SwingUndoTransformer.CallSiteTarget(
                        callerSelector.memberName(),
                        callerSelector.descriptor(),
                        SWING_UNDO_MANAGER_OWNER,
                        ADD_EDIT_NAME,
                        ADD_EDIT_DESC,
                        SwingUndoBridge.OP_ADD_EDIT,
                        true)),
                null);
    }

    private static void addClassTarget(
            final Map<String, ClassTargetBuilder> targetsByOwner,
            final String ownerInternalName,
            final List<SwingUndoTransformer.MethodTarget> methodTargets,
            final List<SwingUndoTransformer.CallSiteTarget> callSiteTargets,
            final SwingUndoTransformer.RecordingFieldGuard recordingFieldGuard) {
        final ClassTargetBuilder builder = targetsByOwner.computeIfAbsent(ownerInternalName, ClassTargetBuilder::new);
        builder.addMethodTargets(methodTargets);
        builder.addCallSiteTargets(callSiteTargets);
        if (recordingFieldGuard != null) {
            builder.setRecordingFieldGuard(recordingFieldGuard);
        }
    }

    private static final class ClassTargetBuilder {
        private final String ownerInternalName;
        private final List<SwingUndoTransformer.MethodTarget> methodTargets = new ArrayList<>();
        private final List<SwingUndoTransformer.CallSiteTarget> callSiteTargets = new ArrayList<>();
        private SwingUndoTransformer.RecordingFieldGuard recordingFieldGuard;

        private ClassTargetBuilder(final String ownerInternalName) {
            this.ownerInternalName = ownerInternalName;
        }

        private void addMethodTargets(final List<SwingUndoTransformer.MethodTarget> targets) {
            methodTargets.addAll(targets);
        }

        private void addCallSiteTargets(final List<SwingUndoTransformer.CallSiteTarget> targets) {
            callSiteTargets.addAll(targets);
        }

        private void setRecordingFieldGuard(final SwingUndoTransformer.RecordingFieldGuard guard) {
            if (this.recordingFieldGuard != null && !Objects.equals(this.recordingFieldGuard, guard)) {
                throw new IllegalArgumentException(
                        "Conflicting recording-enabled field for owner: " + ownerInternalName);
            }
            this.recordingFieldGuard = guard;
        }

        private SwingUndoTransformer.ClassTarget build() {
            return new SwingUndoTransformer.ClassTarget(
                    ownerInternalName, List.copyOf(methodTargets), List.copyOf(callSiteTargets), recordingFieldGuard);
        }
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
        return validateVerifiedMethodSelector(verified, alias, Set.of(expectedDescriptor), expectedOwner);
    }

    private static StaticSelector validateVerifiedMethodSelector(
            final VerifiedMemberResolver verified,
            final String alias,
            final Set<String> allowedDescriptors,
            final String expectedOwner) {
        final StaticSelector selector = verified.verifiedSelector(alias);
        if (selector.kind() != StaticSelector.Kind.METHOD
                || selector.memberName() == null
                || selector.memberName().isBlank()
                || selector.descriptor() == null
                || !allowedDescriptors.contains(selector.descriptor())
                || (selector.forbiddenAccessFlags() & StaticSelector.ACCESS_STATIC) == 0) {
            throw new IllegalArgumentException("Verified Swing undo method selector is invalid: " + alias);
        }
        if (expectedOwner != null && !expectedOwner.equals(selector.ownerInternalName())) {
            throw new IllegalArgumentException("Swing undo method selectors must share one owner: " + alias);
        }
        return selector;
    }

    private static StaticSelector validateVerifiedSingleObjectArgVoidMethodSelector(
            final VerifiedMemberResolver verified, final String alias) {
        final StaticSelector selector = verified.verifiedSelector(alias);
        final String descriptor = selector.descriptor();
        if (selector.kind() != StaticSelector.Kind.METHOD
                || selector.memberName() == null
                || selector.memberName().isBlank()
                || descriptor == null
                || !isSingleObjectArgVoidDescriptor(descriptor)
                || (selector.forbiddenAccessFlags() & StaticSelector.ACCESS_STATIC) == 0) {
            throw new IllegalArgumentException("Verified Swing undo method selector is invalid: " + alias);
        }
        return selector;
    }

    private static boolean isSingleObjectArgVoidDescriptor(final String descriptor) {
        return descriptor.length() > 5
                && descriptor.startsWith("(L")
                && descriptor.endsWith(";)V")
                && descriptor.indexOf(';') == descriptor.length() - 3;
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
     * Publishes the loader-neutral callback and retransforms all verified host target classes.
     *
     * @param receiver loader-neutral callback receiving {@code (undoManager, editOrOperationToken)}
     * @throws Exception if retransformation is unavailable or fails
     */
    public synchronized void install(final BiConsumer<Object, Object> receiver) throws Exception {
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
