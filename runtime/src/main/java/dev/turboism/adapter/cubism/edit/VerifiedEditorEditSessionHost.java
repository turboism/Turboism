package dev.turboism.adapter.cubism.edit;

import dev.turboism.adapter.cubism.editor.history.EditorHistorySnapshotProvider;
import dev.turboism.adapter.cubism.editor.host.EditorCallSiteScope;
import dev.turboism.adapter.cubism.editor.transaction.EditorAuthoringTransactionCoordinator;
import dev.turboism.adapter.cubism.editor.transaction.VerifiedEditorAuthoringTransactionHost;
import dev.turboism.mapping.verification.VerifiedMemberResolver;
import dev.turboism.mapping.verification.selector.EditorEditSessionSelectorContract;
import dev.turboism.runtime.log.RuntimeDiagnostics;
import dev.turboism.sdk.cubism.edit.EditSessionException;
import dev.turboism.sdk.cubism.edit.EditUnavailableException;
import dev.turboism.sdk.cubism.history.HistorySnapshot;
import dev.turboism.ui.host.EdtDispatch;
import dev.turboism.ui.host.EdtDispatchException;
import java.time.Duration;
import java.util.IdentityHashMap;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.function.LongSupplier;
import java.util.function.Supplier;

/**
 * Verified Editor-model implementation of the edit-session host boundary.
 *
 * <p>Every native member resolves through the {@link VerifiedMemberResolver}: session admission
 * requires the {@code cubism.editor-model.edit.session.edit-begin} capability row over {@link
 * EditorEditSessionSelectorContract#SESSION_ADMISSION_REQUIRED_ALIASES}, the revert path requires
 * the {@code cubism.editor-model.undo.revert} row, and the main-window handle requires the
 * declared {@code main-frame.main-window} / {@code main-frame.jframe} members. Any unverified
 * member fails closed — {@code admits}/{@code undoRevertVerified} return {@code false} and the
 * manager refuses the session before a mutating member is reached.</p>
 */
public final class VerifiedEditorEditSessionHost implements EditorEditSessionHost {
    private static final EditorCallSiteScope<GeneratedEditSessionCallSites> CALL_SITE_SCOPE = new EditorCallSiteScope<>(
            GeneratedEditSessionCallSites::bind,
            GeneratedEditSessionCallSites::isClosed,
            GeneratedEditSessionCallSites::close);

    /** Bounded synchronous wait for host-thread dispatch. */
    public static final long DEFAULT_DISPATCH_TIMEOUT_MS = 30_000;

    private static final String COMPONENT = "edit-session";
    private static final int DIAGNOSTIC_MESSAGE_LIMIT = 160;
    private static final String UNDO_MANAGER_ALIAS = "cubism.editor-history.document.undo-manager";
    private static final String UNDO_REVERT_ALIAS = "cubism.editor-history.manager.revert";

    private final VerifiedMemberResolver resolver;
    private final Supplier<VerifiedEditorAuthoringTransactionHost.NativeBinding> current;
    private final EditorHistorySnapshotProvider history;
    private final Object editLock = new Object();
    private final Map<Object, Object> sessionEdits = new IdentityHashMap<>();
    private final long dispatchTimeoutMs;

    /**
     * Creates a host over one reviewed Editor-model resolver.
     *
     * @param resolver verified member resolver for the active connection
     * @param current generation-bound native binding supplier (shared with the model access)
     * @param generation current model binding generation supplier
     */
    public VerifiedEditorEditSessionHost(
            final VerifiedMemberResolver resolver,
            final Supplier<VerifiedEditorAuthoringTransactionHost.NativeBinding> current,
            final LongSupplier generation) {
        this(resolver, current, generation, DEFAULT_DISPATCH_TIMEOUT_MS);
    }

    /**
     * Creates a new {@code VerifiedEditorEditSessionHost} instance.
     *
     * @param resolver the resolver
     * @param current the current
     * @param generation the generation
     * @param dispatchTimeoutMs the dispatch timeout ms
     */
    public VerifiedEditorEditSessionHost(
            final VerifiedMemberResolver resolver,
            final Supplier<VerifiedEditorAuthoringTransactionHost.NativeBinding> current,
            final LongSupplier generation,
            final long dispatchTimeoutMs) {
        this.resolver = Objects.requireNonNull(resolver, "resolver");
        this.current = Objects.requireNonNull(current, "current");
        this.history = new EditorHistorySnapshotProvider(
                () -> Optional.of(this.resolver), Objects.requireNonNull(generation, "generation"));
        if (dispatchTimeoutMs <= 0) {
            throw new IllegalArgumentException("dispatchTimeoutMs must be positive");
        }
        this.dispatchTimeoutMs = dispatchTimeoutMs;
    }

    @Override
    public Optional<EditorAuthoringTransactionCoordinator.Binding> currentBinding(final String pluginId) {
        final String owner = Objects.requireNonNull(pluginId, "pluginId").strip();
        if (owner.isEmpty()) {
            throw new IllegalArgumentException("pluginId must not be blank");
        }
        try {
            final VerifiedEditorAuthoringTransactionHost.NativeBinding binding =
                    Objects.requireNonNull(current.get(), "current binding");
            return Optional.of(new EditorAuthoringTransactionCoordinator.Binding(
                    owner,
                    binding.identity(),
                    binding.generation(),
                    binding.identity(),
                    binding.generation(),
                    Thread.currentThread()));
        } catch (RuntimeException unavailable) {
            return Optional.empty();
        }
    }

    @Override
    public boolean isCurrent(final EditorAuthoringTransactionCoordinator.Binding expected) {
        Objects.requireNonNull(expected, "expected");
        try {
            final VerifiedEditorAuthoringTransactionHost.NativeBinding active =
                    Objects.requireNonNull(current.get(), "current binding");
            return expected.documentGeneration() == active.generation()
                    && expected.modelGeneration() == active.generation()
                    && expected.documentIdentity().equals(active.identity())
                    && expected.modelIdentity().equals(active.identity());
        } catch (RuntimeException unavailable) {
            return false;
        }
    }

    @Override
    public boolean admits(final EditorAuthoringTransactionCoordinator.Binding binding) {
        Objects.requireNonNull(binding, "binding");
        try {
            return isCurrent(binding)
                    && resolver.authorizesFeature(
                            EditorEditSessionSelectorContract.ADAPTER_SLICE_ID,
                            EditorEditSessionSelectorContract.EDIT_BEGIN_CAPABILITY_ID,
                            EditorEditSessionSelectorContract.SESSION_ADMISSION_REQUIRED_ALIASES);
        } catch (RuntimeException failure) {
            return false;
        }
    }

    @Override
    public HistorySnapshot history(final EditorAuthoringTransactionCoordinator.Binding binding) {
        if (!isCurrent(binding)) {
            return HistorySnapshot.unavailable();
        }
        final HistorySnapshot snapshot = history.snapshot();
        return snapshot.availability() == HistorySnapshot.Availability.AVAILABLE
                        && snapshot.generation() == binding.documentGeneration()
                ? snapshot
                : HistorySnapshot.unavailable();
    }

    @Override
    public Object beginEdit(final EditorAuthoringTransactionCoordinator.Binding binding, final String label) {
        final VerifiedEditorAuthoringTransactionHost.NativeBinding active = currentFor(binding);
        final Object editMode = CALL_SITE_SCOPE.call(
                resolver, GeneratedEditSessionCallSites::modelingDocumentEditMode, active.document());
        final Object edit =
                CALL_SITE_SCOPE.call(resolver, GeneratedEditSessionCallSites::editModeBegin, editMode, label);
        if (edit == null) {
            throw new IllegalStateException("Editor edit session did not begin");
        }
        synchronized (editLock) {
            if (sessionEdits.put(edit, editMode) != null) {
                throw new IllegalStateException("Editor edit session token identity was reused");
            }
        }
        return edit;
    }

    @Override
    public void endEdit(
            final EditorAuthoringTransactionCoordinator.Binding binding, final Object edit, final boolean cancel) {
        final Object editMode;
        synchronized (editLock) {
            editMode = sessionEdits.get(Objects.requireNonNull(edit, "edit"));
        }
        if (editMode == null) {
            throw new IllegalArgumentException("Editor edit session token is invalid or closed");
        }
        CALL_SITE_SCOPE.call(resolver, GeneratedEditSessionCallSites::editModeEnd, editMode, cancel, null);
        // The token is evicted only after the native close succeeded — a failed endEdit keeps
        // it valid so the recovery path can retry the bracket close.
        synchronized (editLock) {
            sessionEdits.remove(edit);
        }
    }

    @Override
    public void undoEditGroup(final EditorAuthoringTransactionCoordinator.Binding binding, final Object edit) {
        synchronized (editLock) {
            if (!sessionEdits.containsKey(Objects.requireNonNull(edit, "edit"))) {
                throw new IllegalArgumentException("Editor edit session token is invalid or closed");
            }
        }
        CALL_SITE_SCOPE.call(resolver, GeneratedEditSessionCallSites::undoGroupUndo, edit);
    }

    @Override
    public Object currentEditGroup(final EditorAuthoringTransactionCoordinator.Binding binding) {
        final VerifiedEditorAuthoringTransactionHost.NativeBinding active = currentFor(binding);
        final Object editMode = CALL_SITE_SCOPE.call(
                resolver, GeneratedEditSessionCallSites::modelingDocumentEditMode, active.document());
        return CALL_SITE_SCOPE.call(resolver, GeneratedEditSessionCallSites::editModeCurrentUndo, editMode);
    }

    @Override
    public void undoGroup(final EditorAuthoringTransactionCoordinator.Binding binding, final Object group) {
        currentFor(binding);
        CALL_SITE_SCOPE.call(
                resolver, GeneratedEditSessionCallSites::undoGroupUndo, Objects.requireNonNull(group, "group"));
    }

    @Override
    public void undoRedoTo(final EditorAuthoringTransactionCoordinator.Binding binding, final int position) {
        final VerifiedEditorAuthoringTransactionHost.NativeBinding active = currentFor(binding);
        final Object manager =
                CALL_SITE_SCOPE.call(resolver, GeneratedEditSessionCallSites::documentUndoManager, active.document());
        CALL_SITE_SCOPE.call(
                resolver, GeneratedEditSessionCallSites::managerMoveTo, manager, Integer.valueOf(position));
    }

    @Override
    public boolean undoRevertVerified(final EditorAuthoringTransactionCoordinator.Binding binding) {
        Objects.requireNonNull(binding, "binding");
        try {
            return resolver.authorizesFeature(
                    EditorEditSessionSelectorContract.ADAPTER_SLICE_ID,
                    EditorEditSessionSelectorContract.UNDO_REVERT_CAPABILITY_ID,
                    EditorEditSessionSelectorContract.UNDO_REVERT_REQUIRED_ALIASES);
        } catch (RuntimeException failure) {
            return false;
        }
    }

    @Override
    public void revert(final EditorAuthoringTransactionCoordinator.Binding binding) {
        final VerifiedEditorAuthoringTransactionHost.NativeBinding active = currentFor(binding);
        final Object manager =
                CALL_SITE_SCOPE.call(resolver, GeneratedEditSessionCallSites::documentUndoManager, active.document());
        CALL_SITE_SCOPE.call(resolver, GeneratedEditSessionCallSites::managerRevert, manager);
    }

    @Override
    public Optional<Object> mainWindow(final EditorAuthoringTransactionCoordinator.Binding binding) {
        Objects.requireNonNull(binding, "binding");
        try {
            final Object app =
                    CALL_SITE_SCOPE.callStatic(resolver, GeneratedEditSessionCallSites::appControllerInstance);
            final Object mainFrame =
                    CALL_SITE_SCOPE.call(resolver, GeneratedEditSessionCallSites::appControllerMainFrame, app);
            final Object window =
                    CALL_SITE_SCOPE.call(resolver, GeneratedEditSessionCallSites::mainFrameMainWindow, mainFrame);
            final Object jframe =
                    CALL_SITE_SCOPE.call(resolver, GeneratedEditSessionCallSites::mainFrameJframe, window);
            return Optional.ofNullable(jframe);
        } catch (RuntimeException unverified) {
            return Optional.empty();
        }
    }

    @Override
    public void refreshAfterSession(final EditorAuthoringTransactionCoordinator.Binding binding) {
        final VerifiedEditorAuthoringTransactionHost.NativeBinding active = currentFor(binding);
        CALL_SITE_SCOPE.call(resolver, GeneratedEditSessionCallSites::modelSourceUpdateInstances, active.source());
        final Object app = CALL_SITE_SCOPE.callStatic(resolver, GeneratedEditSessionCallSites::appControllerInstance);
        final Object completePack =
                CALL_SITE_SCOPE.call(resolver, GeneratedEditSessionCallSites::appControllerCompletePack, app);
        // The official session refresh runs once at session end — palette updates post
        // deferred UI callbacks, so they must run after the native edit bracket closed;
        // mid-session they could open a host edit that displaces the session's group.
        CALL_SITE_SCOPE.call(
                resolver, GeneratedEditSessionCallSites::completePackUpdateParameter, completePack, Boolean.TRUE);
        CALL_SITE_SCOPE.call(
                resolver, GeneratedEditSessionCallSites::completePackUpdatePartPalette, completePack, Boolean.TRUE);
        CALL_SITE_SCOPE.call(
                resolver, GeneratedEditSessionCallSites::completePackUpdateDeformerPalette, completePack, Boolean.TRUE);
        CALL_SITE_SCOPE.call(
                resolver, GeneratedEditSessionCallSites::completePackRepaintCanvas, completePack, Boolean.TRUE);
    }

    @Override
    public EditSessionOpsAccess opsAccess(final EditorAuthoringTransactionCoordinator.Binding binding) {
        final VerifiedEditorAuthoringTransactionHost.NativeBinding active = currentFor(binding);
        return new VerifiedOpsAccess(active);
    }

    @Override
    public <T> T dispatch(final String label, final HostTask<T> task) throws EditSessionException {
        Objects.requireNonNull(label, "label");
        Objects.requireNonNull(task, "task");
        try {
            return EdtDispatch.callExact(label, Duration.ofMillis(dispatchTimeoutMs), task::run);
        } catch (EdtDispatchException dispatch) {
            final boolean interrupted = dispatch.reason() == EdtDispatchException.Reason.INTERRUPTED;
            throw new EditUnavailableException(
                    interrupted ? "cubism.edit.dispatch-interrupted" : "cubism.edit.dispatch-timeout",
                    label
                            + (interrupted
                                    ? " was interrupted waiting for the Cubism host thread"
                                    : " timed out waiting for the Cubism host thread"));
        } catch (EditSessionException session) {
            throw session;
        } catch (RuntimeException | Error failure) {
            throw failure;
        } catch (Exception impossible) {
            throw new IllegalStateException(label + " host operation failed", impossible);
        }
    }

    @Override
    public String diagnosticId(final String code, final Throwable failure) {
        final String checked = Objects.requireNonNull(code, "code");
        if (failure != null) {
            // Keep the root cause in the runtime log without widening the SDK-facing
            // identifier: exception class plus a bounded message, no host internals.
            RuntimeDiagnostics.warn(
                    COMPONENT,
                    checked
                            + " failure=" + failure.getClass().getName()
                            + " message=" + abbreviate(failure.getMessage())
                            + " suppressed=" + failure.getSuppressed().length);
        }
        return checked;
    }

    private static String abbreviate(final String message) {
        if (message == null) {
            return "none";
        }
        return message.length() <= DIAGNOSTIC_MESSAGE_LIMIT
                ? message
                : message.substring(0, DIAGNOSTIC_MESSAGE_LIMIT) + "…";
    }

    private VerifiedEditorAuthoringTransactionHost.NativeBinding currentFor(
            final EditorAuthoringTransactionCoordinator.Binding expected) {
        final VerifiedEditorAuthoringTransactionHost.NativeBinding active =
                Objects.requireNonNull(current.get(), "current binding");
        if (expected.documentGeneration() != active.generation()
                || expected.modelGeneration() != active.generation()
                || !expected.documentIdentity().equals(active.identity())
                || !expected.modelIdentity().equals(active.identity())) {
            throw new IllegalStateException("Editor edit session binding is stale");
        }
        return active;
    }

    /**
     * Verified member surface bound to one session's native binding. Every member
     * call resolves through the {@link VerifiedMemberResolver}; {@link #authorizesFeature} gates
     * each operation on its declared capability row before a member is reached.
     */
    private final class VerifiedOpsAccess implements EditSessionOpsAccess {

        private final VerifiedEditorAuthoringTransactionHost.NativeBinding binding;

        private VerifiedOpsAccess(final VerifiedEditorAuthoringTransactionHost.NativeBinding binding) {
            this.binding = binding;
        }

        @Override
        public Object document() {
            return binding.document();
        }

        @Override
        public Object modelSource() {
            return binding.source();
        }

        @Override
        public Object model() {
            return binding.model();
        }

        @Override
        public boolean authorizesFeature(final String capabilityId, final java.util.Set<String> aliases) {
            try {
                return resolver.authorizesFeature(
                        EditorEditSessionSelectorContract.ADAPTER_SLICE_ID, capabilityId, aliases);
            } catch (RuntimeException failure) {
                return false;
            }
        }

        @Override
        public Object invoke(final String alias, final Object target, final Object... arguments) {
            return EditSessionCallSiteRouting.invoke(resolver, alias, target, arguments);
        }

        @Override
        public Object invokeStatic(final String alias, final Object... arguments) {
            return EditSessionCallSiteRouting.invokeStatic(resolver, alias, arguments);
        }

        @Override
        public Object construct(final String alias, final Object... arguments) {
            return EditSessionCallSiteRouting.construct(resolver, alias, arguments);
        }

        @Override
        public Object readStaticField(final String alias) {
            return EditSessionCallSiteRouting.readStaticField(resolver, alias);
        }

        @Override
        public boolean isInstance(final String alias, final Object value) {
            return EditSessionCallSiteRouting.isInstance(resolver, alias, value);
        }
    }
}
