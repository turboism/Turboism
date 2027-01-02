package dev.turboism.adapter.cubism.edit;

import dev.turboism.adapter.cubism.editor.history.EditorHistorySnapshotProvider;
import dev.turboism.adapter.cubism.editor.transaction.EditorAuthoringTransactionCoordinator;
import dev.turboism.adapter.cubism.editor.transaction.VerifiedEditorAuthoringTransactionHost;
import dev.turboism.core.runtime.work.FatalErrors;
import dev.turboism.mapping.callsite.CallSiteScope;
import dev.turboism.mapping.verification.HostTableHandleBinder;
import dev.turboism.mapping.verification.VerifiedAccessException;
import dev.turboism.mapping.verification.VerifiedMemberResolver;
import dev.turboism.mapping.verification.selector.EditorEditSessionSelectorContract;
import dev.turboism.runtime.log.RuntimeDiagnostics;
import dev.turboism.sdk.cubism.edit.EditSessionException;
import dev.turboism.sdk.cubism.edit.EditUnavailableException;
import dev.turboism.sdk.cubism.history.HistorySnapshot;
import dev.turboism.ui.host.EdtDispatch;
import dev.turboism.ui.host.EdtDispatchException;
import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodType;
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
    private static final CallSiteScope<GeneratedEditSessionCallSites> CALL_SITE_SCOPE = new CallSiteScope<>(
            GeneratedEditSessionCallSites::bind,
            GeneratedEditSessionCallSites::isClosed,
            GeneratedEditSessionCallSites::close);

    /** Bounded synchronous wait for host-thread dispatch. */
    public static final long DEFAULT_DISPATCH_TIMEOUT_MS = 30_000;

    private static final String COMPONENT = "edit-session";
    private static final int DIAGNOSTIC_MESSAGE_LIMIT = 160;
    private static final String UNDO_MANAGER_ALIAS = "cubism.editor-history.document.undo-manager";
    private static final String UNDO_REVERT_ALIAS = "cubism.editor-history.manager.revert";
    private static final String EDIT_SUBTREE_BINDING_TABLE = "edit-subtree";
    private static final String REMOVE_MORPH_CONSTRAINTS_BINDING = "morphTargetConstraintRemoveByParam";

    private final VerifiedMemberResolver resolver;
    private final Supplier<VerifiedEditorAuthoringTransactionHost.NativeBinding> current;
    private final EditorHistorySnapshotProvider history;
    private final Object editLock = new Object();
    private final Map<Object, Object> sessionEdits = new IdentityHashMap<>();
    private final long dispatchTimeoutMs;
    private volatile boolean removeMorphConstraintsBound;
    private volatile MethodHandle removeMorphConstraintsHandle;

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
            return CALL_SITE_SCOPE.withHandles(
                    resolver,
                    h -> (switch (alias) {
                                case "cubism.editor-history.document.undo-manager" -> h.documentUndoManager();
                                case "cubism.editor-history.manager.move-to" -> h.managerMoveTo();
                                case "cubism.editor-history.manager.revert" -> h.managerRevert();
                                case "cubism.editor-history.semantic.form.guid" -> h.semanticFormGuid();
                                case "cubism.editor-model.app-controller.complete-pack" ->
                                    h.appControllerCompletePack();
                                case "cubism.editor-model.app-controller.main-frame" -> h.appControllerMainFrame();
                                case "cubism.editor-model.app-controller.update-manager" ->
                                    h.appControllerUpdateManager();
                                case "cubism.editor-model.art-mesh-form.positions" -> h.artMeshFormPositions();
                                case "cubism.editor-model.art-mesh-source.alpha-composition" ->
                                    h.artMeshSourceAlphaComposition();
                                case "cubism.editor-model.art-mesh-source.clip-guid-list" ->
                                    h.artMeshSourceClipGuidList();
                                case "cubism.editor-model.art-mesh-source.color-composition" ->
                                    h.artMeshSourceColorComposition();
                                case "cubism.editor-model.art-mesh-source.culling" -> h.artMeshSourceCulling();
                                case "cubism.editor-model.art-mesh-source.guid" -> h.artMeshSourceGuid();
                                case "cubism.editor-model.art-mesh-source.inverted-mask" ->
                                    h.artMeshSourceInvertedMask();
                                case "cubism.editor-model.art-mesh-source.keyforms" -> h.artMeshSourceKeyforms();
                                case "cubism.editor-model.art-mesh-source.positions" -> h.artMeshSourcePositions();
                                case "cubism.editor-model.art-mesh-source.set-alpha-composition" ->
                                    h.artMeshSourceSetAlphaComposition();
                                case "cubism.editor-model.art-mesh-source.set-color-composition" ->
                                    h.artMeshSourceSetColorComposition();
                                case "cubism.editor-model.art-mesh-source.set-culling" -> h.artMeshSourceSetCulling();
                                case "cubism.editor-model.art-mesh-source.set-invert-clipping-mask" ->
                                    h.artMeshSourceSetInvertClippingMask();
                                case "cubism.editor-model.art-mesh.current-keyform" -> h.artMeshCurrentKeyform();
                                case "cubism.editor-model.art-mesh.source" -> h.artMeshSource();
                                case "cubism.editor-model.art-path-form.positions" -> h.artPathFormPositions();
                                case "cubism.editor-model.art-path-source.brush-guid" -> h.artPathSourceBrushGuid();
                                case "cubism.editor-model.art-path-source.color-composition" ->
                                    h.artPathSourceColorComposition();
                                case "cubism.editor-model.art-path-source.default-key-form" ->
                                    h.artPathSourceDefaultKeyForm();
                                case "cubism.editor-model.art-path-source.div-num" -> h.artPathSourceDivNum();
                                case "cubism.editor-model.art-path-source.keyforms" -> h.artPathSourceKeyforms();
                                case "cubism.editor-model.art-path-source.line-algorithm" ->
                                    h.artPathSourceLineAlgorithm();
                                case "cubism.editor-model.art-path-source.line-alignment" ->
                                    h.artPathSourceLineAlignment();
                                case "cubism.editor-model.art-path-source.user-data" -> h.artPathSourceUserData();
                                case "cubism.editor-model.art-path.current-keyform" -> h.artPathCurrentKeyform();
                                case "cubism.editor-model.c-array-list.add" -> h.cArrayListAdd();
                                case "cubism.editor-model.complete-pack.repaint-canvas" ->
                                    h.completePackRepaintCanvas();
                                case "cubism.editor-model.complete-pack.update-deformer-palette" ->
                                    h.completePackUpdateDeformerPalette();
                                case "cubism.editor-model.complete-pack.update-parameter" ->
                                    h.completePackUpdateParameter();
                                case "cubism.editor-model.complete-pack.update-part-palette" ->
                                    h.completePackUpdatePartPalette();
                                case "cubism.editor-model.deformer-form.multiply-color" ->
                                    h.deformerFormMultiplyColor();
                                case "cubism.editor-model.deformer-form.opacity" -> h.deformerFormOpacity();
                                case "cubism.editor-model.deformer-form.screen-color" -> h.deformerFormScreenColor();
                                case "cubism.editor-model.deformer-form.set-opacity" -> h.deformerFormSetOpacity();
                                case "cubism.editor-model.deformer-source.guid" -> h.deformerSourceGuid();
                                case "cubism.editor-model.deformer-source.set-id" -> h.deformerSourceSetId();
                                case "cubism.editor-model.deformer-source.set-updated-flag" ->
                                    h.deformerSourceSetUpdatedFlag();
                                case "cubism.editor-model.deformer.current-keyform" -> h.deformerCurrentKeyform();
                                case "cubism.editor-model.deformer.source" -> h.deformerSource();
                                case "cubism.editor-model.drawable-form.draw-order" -> h.drawableFormDrawOrder();
                                case "cubism.editor-model.drawable-form.multiply-color" ->
                                    h.drawableFormMultiplyColor();
                                case "cubism.editor-model.drawable-form.opacity" -> h.drawableFormOpacity();
                                case "cubism.editor-model.drawable-form.screen-color" -> h.drawableFormScreenColor();
                                case "cubism.editor-model.drawable-form.set-draw-order" -> h.drawableFormSetDrawOrder();
                                case "cubism.editor-model.drawable-form.set-opacity" -> h.drawableFormSetOpacity();
                                case "cubism.editor-model.drawable-source.set-id" -> h.drawableSourceSetId();
                                case "cubism.editor-model.edit-mode.begin" -> h.editModeBegin();
                                case "cubism.editor-model.edit-mode.current-undo" -> h.editModeCurrentUndo();
                                case "cubism.editor-model.edit-mode.end" -> h.editModeEnd();
                                case "cubism.editor-model.extended-interpolation.enabled" ->
                                    h.extendedInterpolationEnabled();
                                case "cubism.editor-model.extended-interpolation.forms" ->
                                    h.extendedInterpolationForms();
                                case "cubism.editor-model.extended-interpolation.morph-forms" ->
                                    h.extendedInterpolationMorphForms();
                                case "cubism.editor-model.extended-interpolation.setup-forms" ->
                                    h.extendedInterpolationSetupForms();
                                case "cubism.editor-model.extended-interpolation.update-forms" ->
                                    h.extendedInterpolationUpdateForms();
                                case "cubism.editor-model.float-color.alpha" -> h.floatColorAlpha();
                                case "cubism.editor-model.float-color.blue" -> h.floatColorBlue();
                                case "cubism.editor-model.float-color.green" -> h.floatColorGreen();
                                case "cubism.editor-model.float-color.hex-rgb" -> h.floatColorHexRgb();
                                case "cubism.editor-model.float-color.red" -> h.floatColorRed();
                                case "cubism.editor-model.float-color.set-alpha" -> h.floatColorSetAlpha();
                                case "cubism.editor-model.float-color.set-blue" -> h.floatColorSetBlue();
                                case "cubism.editor-model.float-color.set-green" -> h.floatColorSetGreen();
                                case "cubism.editor-model.float-color.set-red" -> h.floatColorSetRed();
                                case "cubism.editor-model.form-guid.value" -> h.formGuidValue();
                                case "cubism.editor-model.form.set-guid" -> h.formSetGuid();
                                case "cubism.editor-model.form.set-updated" -> h.formSetUpdated();
                                case "cubism.editor-model.glue-form.intensity" -> h.glueFormIntensity();
                                case "cubism.editor-model.glue-form.set-intensity" -> h.glueFormSetIntensity();
                                case "cubism.editor-model.glue-source.keyforms" -> h.glueSourceKeyforms();
                                case "cubism.editor-model.glue-source.local-name" -> h.glueSourceLocalName();
                                case "cubism.editor-model.glue-source.set-id" -> h.glueSourceSetId();
                                case "cubism.editor-model.glue-source.set-local-name" -> h.glueSourceSetLocalName();
                                case "cubism.editor-model.glue.current-keyform" -> h.glueCurrentKeyform();
                                case "cubism.editor-model.guid.value" -> h.guidValue();
                                case "cubism.editor-model.id-list.add-all" -> h.idListAddAll();
                                case "cubism.editor-model.id-list.clear" -> h.idListClear();
                                case "cubism.editor-model.id-map.contains" -> h.idMapContains();
                                case "cubism.editor-model.id.value" -> h.idValue();
                                case "cubism.editor-model.keyform-binding.keys" -> h.keyformBindingKeys();
                                case "cubism.editor-model.keyform-binding.parameter-guid" ->
                                    h.keyformBindingParameterGuid();
                                case "cubism.editor-model.keyform-binding.parameter-id" ->
                                    h.keyformBindingParameterId();
                                case "cubism.editor-model.keyform-grid-source.import-cubism21" ->
                                    h.keyformGridSourceImportCubism21();
                                case "cubism.editor-model.keyform-grid-source.set-initial-keyform" ->
                                    h.keyformGridSourceSetInitialKeyform();
                                case "cubism.editor-model.keyform-grid.add-key" -> h.keyformGridAddKey();
                                case "cubism.editor-model.keyform-grid.bindings" -> h.keyformGridBindings();
                                case "cubism.editor-model.keyform-grid.find-binding" -> h.keyformGridFindBinding();
                                case "cubism.editor-model.keyform-grid.rearrange-keys" -> h.keyformGridRearrangeKeys();
                                case "cubism.editor-model.keyform-grid.remove-all-key" -> h.keyformGridRemoveAllKey();
                                case "cubism.editor-model.keyform-grid.remove-key" -> h.keyformGridRemoveKey();
                                case "cubism.editor-model.label-color.color" -> h.labelColorColor();
                                case "cubism.editor-model.label-color.customized-color" ->
                                    h.labelColorCustomizedColor();
                                case "cubism.editor-model.label-color.label-type" -> h.labelColorLabelType();
                                case "cubism.editor-model.label-color.set-color" -> h.labelColorSetColor();
                                case "cubism.editor-model.label-color.set-label-type" -> h.labelColorSetLabelType();
                                case "cubism.editor-model.main-frame.jframe" -> h.mainFrameJframe();
                                case "cubism.editor-model.main-frame.main-window" -> h.mainFrameMainWindow();
                                case "cubism.editor-model.main-frame.parameter-palette" ->
                                    h.mainFrameParameterPalette();
                                case "cubism.editor-model.model-handler.add-source-undo" ->
                                    h.modelHandlerAddSourceUndo();
                                case "cubism.editor-model.model-handler.id-map" -> h.modelHandlerIdMap();
                                case "cubism.editor-model.model-handler.move-parameter" ->
                                    h.modelHandlerMoveParameter();
                                case "cubism.editor-model.model-handler.remove-objects" ->
                                    h.modelHandlerRemoveObjects();
                                case "cubism.editor-model.model-handler.remove-parameter" ->
                                    h.modelHandlerRemoveParameter();
                                case "cubism.editor-model.model-source.all-art-meshes" -> h.modelSourceAllArtMeshes();
                                case "cubism.editor-model.model-source.all-deformers" -> h.modelSourceAllDeformers();
                                case "cubism.editor-model.model-source.all-glues" -> h.modelSourceAllGlues();
                                case "cubism.editor-model.model-source.all-objects" -> h.modelSourceAllObjects();
                                case "cubism.editor-model.model-source.handler" -> h.modelSourceHandler();
                                case "cubism.editor-model.model-source.parts" -> h.modelSourceParts();
                                case "cubism.editor-model.model-source.root-parameter-group" ->
                                    h.modelSourceRootParameterGroup();
                                case "cubism.editor-model.model-source.root-part" -> h.modelSourceRootPart();
                                case "cubism.editor-model.model-source.update-instances" ->
                                    h.modelSourceUpdateInstances();
                                case "cubism.editor-model.model.all-art-meshes" -> h.modelAllArtMeshes();
                                case "cubism.editor-model.model.all-deformers" -> h.modelAllDeformers();
                                case "cubism.editor-model.model.get-object" -> h.modelGetObject();
                                case "cubism.editor-model.model.parameter-set" -> h.modelParameterSet();
                                case "cubism.editor-model.model.parts" -> h.modelParts();
                                case "cubism.editor-model.modeling-document.edit-mode" -> h.modelingDocumentEditMode();
                                case "cubism.editor-model.modeling-document.mark-dirty" ->
                                    h.modelingDocumentMarkDirty();
                                case "cubism.editor-model.modeling-document.selector" -> h.modelingDocumentSelector();
                                case "cubism.editor-model.morph-authoring-utils.create-key" ->
                                    h.morphAuthoringUtilsCreateKey();
                                case "cubism.editor-model.morph-target-set.can-add-key" -> h.morphTargetSetCanAddKey();
                                case "cubism.editor-model.morph-target-set.constraints" ->
                                    h.morphTargetSetConstraints();
                                case "cubism.editor-model.morph-target-set.create-undo" -> h.morphTargetSetCreateUndo();
                                case "cubism.editor-model.morph-target-set.morph-targets" ->
                                    h.morphTargetSetMorphTargets();
                                case "cubism.editor-model.morph-target-set.remove" -> h.morphTargetSetRemove();
                                case "cubism.editor-model.morph-target.change-parameter" ->
                                    h.morphTargetChangeParameter();
                                case "cubism.editor-model.morph-target.key-value" -> h.morphTargetKeyValue();
                                case "cubism.editor-model.morph-target.keyform-guid" -> h.morphTargetKeyformGuid();
                                case "cubism.editor-model.morph-target.parameter-guid" -> h.morphTargetParameterGuid();
                                case "cubism.editor-model.parameter-controllable-handler.change-target-deformer-guid" ->
                                    h.parameterControllableHandlerChangeTargetDeformerGuid();
                                case "cubism.editor-model.parameter-controllable-handler.create-undo-for-all-edit" ->
                                    h.parameterControllableHandlerCreateUndoForAllEdit();
                                case "cubism.editor-model.parameter-controllable-source.add-extension" ->
                                    h.parameterControllableSourceAddExtension();
                                case "cubism.editor-model.parameter-controllable-source.extensions" ->
                                    h.parameterControllableSourceExtensions();
                                case "cubism.editor-model.parameter-controllable-source.guid" ->
                                    h.parameterControllableSourceGuid();
                                case "cubism.editor-model.parameter-controllable-source.handler" ->
                                    h.parameterControllableSourceHandler();
                                case "cubism.editor-model.parameter-controllable-source.id" ->
                                    h.parameterControllableSourceId();
                                case "cubism.editor-model.parameter-controllable-source.label-color" ->
                                    h.parameterControllableSourceLabelColor();
                                case "cubism.editor-model.parameter-controllable-source.local-name" ->
                                    h.parameterControllableSourceLocalName();
                                case "cubism.editor-model.parameter-controllable-source.name-or-id-string" ->
                                    h.parameterControllableSourceNameOrIdString();
                                case "cubism.editor-model.parameter-controllable-source.set-keyform-grid-source" ->
                                    h.parameterControllableSourceSetKeyformGridSource();
                                case "cubism.editor-model.parameter-controllable-source.set-local-name" ->
                                    h.parameterControllableSourceSetLocalName();
                                case "cubism.editor-model.parameter-controllable-source.set-target-deformer-guid" ->
                                    h.parameterControllableSourceSetTargetDeformerGuid();
                                case "cubism.editor-model.parameter-controllable-source.target-deformer-id" ->
                                    h.parameterControllableSourceTargetDeformerId();
                                case "cubism.editor-model.parameter-controllable-source.target-deformer-source" ->
                                    h.parameterControllableSourceTargetDeformerSource();
                                case "cubism.editor-model.parameter-controllable.interpolated-form" ->
                                    h.parameterControllableInterpolatedForm();
                                case "cubism.editor-model.parameter-controllable.keyform-grid" ->
                                    h.parameterControllableKeyformGrid();
                                case "cubism.editor-model.parameter-controllable.morph-target-set" ->
                                    h.parameterControllableMorphTargetSet();
                                case "cubism.editor-model.parameter-group-handler.add-group-child" ->
                                    h.parameterGroupHandlerAddGroupChild();
                                case "cubism.editor-model.parameter-group-handler.add-parameter-child" ->
                                    h.parameterGroupHandlerAddParameterChild();
                                case "cubism.editor-model.parameter-group-handler.remove-descendant" ->
                                    h.parameterGroupHandlerRemoveDescendant();
                                case "cubism.editor-model.parameter-group.children" -> h.parameterGroupChildren();
                                case "cubism.editor-model.parameter-group.guid" -> h.parameterGroupGuid();
                                case "cubism.editor-model.parameter-group.handler" -> h.parameterGroupHandler();
                                case "cubism.editor-model.parameter-group.id" -> h.parameterGroupId();
                                case "cubism.editor-model.parameter-group.label-color" -> h.parameterGroupLabelColor();
                                case "cubism.editor-model.parameter-group.name" -> h.parameterGroupName();
                                case "cubism.editor-model.parameter-group.parent" -> h.parameterGroupParent();
                                case "cubism.editor-model.parameter-group.remove" -> h.parameterGroupRemove();
                                case "cubism.editor-model.parameter-group.set-folder-opened" ->
                                    h.parameterGroupSetFolderOpened();
                                case "cubism.editor-model.parameter-group.set-id" -> h.parameterGroupSetId();
                                case "cubism.editor-model.parameter-group.set-name" -> h.parameterGroupSetName();
                                case "cubism.editor-model.parameter-operation.set-value" ->
                                    h.parameterOperationSetValue();
                                case "cubism.editor-model.parameter-palette-view.operation" ->
                                    h.parameterPaletteViewOperation();
                                case "cubism.editor-model.parameter-palette.view" -> h.parameterPaletteView();
                                case "cubism.editor-model.parameter-set.parameters" -> h.parameterSetParameters();
                                case "cubism.editor-model.parameter-source.default" -> h.parameterSourceDefault();
                                case "cubism.editor-model.parameter-source.guid" -> h.parameterSourceGuid();
                                case "cubism.editor-model.parameter-source.id" -> h.parameterSourceId();
                                case "cubism.editor-model.parameter-source.maximum" -> h.parameterSourceMaximum();
                                case "cubism.editor-model.parameter-source.minimum" -> h.parameterSourceMinimum();
                                case "cubism.editor-model.parameter-source.morph-target" ->
                                    h.parameterSourceMorphTarget();
                                case "cubism.editor-model.parameter-source.name" -> h.parameterSourceName();
                                case "cubism.editor-model.parameter-source.repeat" -> h.parameterSourceRepeat();
                                case "cubism.editor-model.parameter-source.set-default" ->
                                    h.parameterSourceSetDefault();
                                case "cubism.editor-model.parameter-source.set-id" -> h.parameterSourceSetId();
                                case "cubism.editor-model.parameter-source.set-maximum" ->
                                    h.parameterSourceSetMaximum();
                                case "cubism.editor-model.parameter-source.set-minimum" ->
                                    h.parameterSourceSetMinimum();
                                case "cubism.editor-model.parameter-source.set-name" -> h.parameterSourceSetName();
                                case "cubism.editor-model.parameter-source.set-repeat" -> h.parameterSourceSetRepeat();
                                case "cubism.editor-model.parameter-validator.allow-repeat" ->
                                    h.parameterValidatorAllowRepeat();
                                case "cubism.editor-model.parameter-validator.default-change-affects-morph-target" ->
                                    h.parameterValidatorDefaultChangeAffectsMorphTarget();
                                case "cubism.editor-model.parameter-validator.keys-outside-range" ->
                                    h.parameterValidatorKeysOutsideRange();
                                case "cubism.editor-model.parameter-validator.valid-id" ->
                                    h.parameterValidatorValidId();
                                case "cubism.editor-model.parameter.source" -> h.parameterSource();
                                case "cubism.editor-model.parameter.value" -> h.parameterValue();
                                case "cubism.editor-model.part-form.draw-order" -> h.partFormDrawOrder();
                                case "cubism.editor-model.part-form.multiply-color" -> h.partFormMultiplyColor();
                                case "cubism.editor-model.part-form.opacity" -> h.partFormOpacity();
                                case "cubism.editor-model.part-form.screen-color" -> h.partFormScreenColor();
                                case "cubism.editor-model.part-form.set-draw-order" -> h.partFormSetDrawOrder();
                                case "cubism.editor-model.part-form.set-opacity" -> h.partFormSetOpacity();
                                case "cubism.editor-model.part-handler.add-part-child" -> h.partHandlerAddPartChild();
                                case "cubism.editor-model.part-id.value" -> h.partIdValue();
                                case "cubism.editor-model.part-source.alpha-composition" ->
                                    h.partSourceAlphaComposition();
                                case "cubism.editor-model.part-source.children" -> h.partSourceChildren();
                                case "cubism.editor-model.part-source.clip-guid-list" -> h.partSourceClipGuidList();
                                case "cubism.editor-model.part-source.color-composition" ->
                                    h.partSourceColorComposition();
                                case "cubism.editor-model.part-source.enable-draw-order-group" ->
                                    h.partSourceEnableDrawOrderGroup();
                                case "cubism.editor-model.part-source.handler" -> h.partSourceHandler();
                                case "cubism.editor-model.part-source.id" -> h.partSourceId();
                                case "cubism.editor-model.part-source.invert-clipping-mask" ->
                                    h.partSourceInvertClippingMask();
                                case "cubism.editor-model.part-source.keyforms" -> h.partSourceKeyforms();
                                case "cubism.editor-model.part-source.parent" -> h.partSourceParent();
                                case "cubism.editor-model.part-source.set-alpha-composition" ->
                                    h.partSourceSetAlphaComposition();
                                case "cubism.editor-model.part-source.set-color-composition" ->
                                    h.partSourceSetColorComposition();
                                case "cubism.editor-model.part-source.set-default-order" ->
                                    h.partSourceSetDefaultOrder();
                                case "cubism.editor-model.part-source.set-enable-draw-order-group" ->
                                    h.partSourceSetEnableDrawOrderGroup();
                                case "cubism.editor-model.part-source.set-guid" -> h.partSourceSetGuid();
                                case "cubism.editor-model.part-source.set-id" -> h.partSourceSetId();
                                case "cubism.editor-model.part-source.set-invert-clipping-mask" ->
                                    h.partSourceSetInvertClippingMask();
                                case "cubism.editor-model.part-source.set-local-name" -> h.partSourceSetLocalName();
                                case "cubism.editor-model.part-source.set-sketch" -> h.partSourceSetSketch();
                                case "cubism.editor-model.part-source.set-use-offscreen" ->
                                    h.partSourceSetUseOffscreen();
                                case "cubism.editor-model.part-source.sketch" -> h.partSourceSketch();
                                case "cubism.editor-model.part-source.use-offscreen" -> h.partSourceUseOffscreen();
                                case "cubism.editor-model.part.current-keyform" -> h.partCurrentKeyform();
                                case "cubism.editor-model.part.source" -> h.partSource();
                                case "cubism.editor-model.rotation-form.angle" -> h.rotationFormAngle();
                                case "cubism.editor-model.rotation-form.origin-x" -> h.rotationFormOriginX();
                                case "cubism.editor-model.rotation-form.origin-y" -> h.rotationFormOriginY();
                                case "cubism.editor-model.rotation-form.scale" -> h.rotationFormScale();
                                case "cubism.editor-model.rotation-form.set-angle" -> h.rotationFormSetAngle();
                                case "cubism.editor-model.rotation-form.set-origin-x" -> h.rotationFormSetOriginX();
                                case "cubism.editor-model.rotation-form.set-origin-y" -> h.rotationFormSetOriginY();
                                case "cubism.editor-model.rotation-form.set-reflect-x" -> h.rotationFormSetReflectX();
                                case "cubism.editor-model.rotation-form.set-reflect-y" -> h.rotationFormSetReflectY();
                                case "cubism.editor-model.rotation-form.set-scale" -> h.rotationFormSetScale();
                                case "cubism.editor-model.rotation-source.base-angle" -> h.rotationSourceBaseAngle();
                                case "cubism.editor-model.rotation-source.keyforms" -> h.rotationSourceKeyforms();
                                case "cubism.editor-model.rotation-source.set-base-angle" ->
                                    h.rotationSourceSetBaseAngle();
                                case "cubism.editor-model.selector.clear-sub-selection" ->
                                    h.selectorClearSubSelection();
                                case "cubism.editor-model.undo.add" -> h.undoAdd();
                                case "cubism.editor-model.undo.add-listener" -> h.undoAddListener();
                                case "cubism.editor-model.undo.group-undo" -> h.undoGroupUndo();
                                case "cubism.editor-model.update-manager.selection-guid-list" ->
                                    h.updateManagerSelectionGuidList();
                                case "cubism.editor-model.update-manager.set-selection" ->
                                    h.updateManagerSetSelection();
                                case "cubism.editor-model.warp-bezier-extension.bezier-col" ->
                                    h.warpBezierExtensionBezierCol();
                                case "cubism.editor-model.warp-bezier-extension.bezier-row" ->
                                    h.warpBezierExtensionBezierRow();
                                case "cubism.editor-model.warp-bezier-extension.edit-level" ->
                                    h.warpBezierExtensionEditLevel();
                                case "cubism.editor-model.warp-bezier-extension.set-bezier-col" ->
                                    h.warpBezierExtensionSetBezierCol();
                                case "cubism.editor-model.warp-bezier-extension.set-bezier-row" ->
                                    h.warpBezierExtensionSetBezierRow();
                                case "cubism.editor-model.warp-form.positions" -> h.warpFormPositions();
                                case "cubism.editor-model.warp-form.set-positions" -> h.warpFormSetPositions();
                                case "cubism.editor-model.warp-source.col" -> h.warpSourceCol();
                                case "cubism.editor-model.warp-source.keyforms" -> h.warpSourceKeyforms();
                                case "cubism.editor-model.warp-source.row" -> h.warpSourceRow();
                                case "cubism.editor-model.warp-source.set-col" -> h.warpSourceSetCol();
                                case "cubism.editor-model.warp-source.set-quad-transform" ->
                                    h.warpSourceSetQuadTransform();
                                case "cubism.editor-model.warp-source.set-row" -> h.warpSourceSetRow();
                                default ->
                                    throw new VerifiedAccessException(
                                            alias,
                                            VerifiedAccessException.FailureKind.RESOLUTION,
                                            "Unregistered edit-session method alias: " + alias,
                                            null);
                            })
                            .invoke(target, arguments));
        }

        @Override
        public Object invokeStatic(final String alias, final Object... arguments) {
            return CALL_SITE_SCOPE.withHandles(
                    resolver,
                    h -> (switch (alias) {
                                case "cubism.editor-model.app-controller.instance" -> h.appControllerInstance();
                                case "cubism.editor-model.coord-type.canvas" -> h.coordTypeCanvas();
                                case "cubism.editor-model.model-handler.create-free-id-default" ->
                                    h.modelHandlerCreateFreeIdDefault();
                                case "cubism.editor-model.model-source.verify" -> h.modelSourceVerify();
                                case "cubism.editor-model.parameter-operation.validator" ->
                                    h.parameterOperationValidator();
                                default ->
                                    throw new VerifiedAccessException(
                                            alias,
                                            VerifiedAccessException.FailureKind.RESOLUTION,
                                            "Unregistered edit-session static method alias: " + alias,
                                            null);
                            })
                            .invokeStatic(arguments));
        }

        @Override
        public Object construct(final String alias, final Object... arguments) {
            return CALL_SITE_SCOPE.withHandles(
                    resolver,
                    h -> (switch (alias) {
                                case "cubism.editor-model.color.create" -> h.colorCreate();
                                case "cubism.editor-model.deformer-id.create" -> h.deformerIdCreate();
                                case "cubism.editor-model.drawable-id.create" -> h.drawableIdCreate();
                                case "cubism.editor-model.form-guid.create" -> h.formGuidCreate();
                                case "cubism.editor-model.glue-id.create" -> h.glueIdCreate();
                                case "cubism.editor-model.keyform-grid-source.create" -> h.keyformGridSourceCreate();
                                case "cubism.editor-model.parameter-group-guid.create" -> h.parameterGroupGuidCreate();
                                case "cubism.editor-model.parameter-group-id.create" -> h.parameterGroupIdCreate();
                                case "cubism.editor-model.parameter-group.create" -> h.parameterGroupCreate();
                                case "cubism.editor-model.parameter-id.create" -> h.parameterIdCreate();
                                case "cubism.editor-model.parameter-source.create" -> h.parameterSourceCreate();
                                case "cubism.editor-model.part-form.create" -> h.partFormCreate();
                                case "cubism.editor-model.part-guid.create" -> h.partGuidCreate();
                                case "cubism.editor-model.part-id.create" -> h.partIdCreate();
                                case "cubism.editor-model.part-source.create" -> h.partSourceCreate();
                                case "cubism.editor-model.rotation-form.create" -> h.rotationFormCreate();
                                case "cubism.editor-model.rotation-source.create" -> h.rotationSourceCreate();
                                case "cubism.editor-model.simple-undo.create" -> h.simpleUndoCreate();
                                case "cubism.editor-model.warp-bezier-extension.create" ->
                                    h.warpBezierExtensionCreate();
                                case "cubism.editor-model.warp-form.create" -> h.warpFormCreate();
                                case "cubism.editor-model.warp-source.create" -> h.warpSourceCreate();
                                default ->
                                    throw new VerifiedAccessException(
                                            alias,
                                            VerifiedAccessException.FailureKind.RESOLUTION,
                                            "Unregistered edit-session constructor alias: " + alias,
                                            null);
                            })
                            .construct(arguments));
        }

        @Override
        public Object readStaticField(final String alias) {
            return CALL_SITE_SCOPE.withHandles(
                    resolver,
                    h -> (switch (alias) {
                                case "cubism.editor-model.label-color-type.custom" -> h.labelColorTypeCustom();
                                case "cubism.editor-model.morph-authoring-utils.instance" ->
                                    h.morphAuthoringUtilsInstance();
                                case "cubism.editor-model.morph-target-utils.instance" -> h.morphTargetUtilsInstance();
                                default ->
                                    throw new VerifiedAccessException(
                                            alias,
                                            VerifiedAccessException.FailureKind.RESOLUTION,
                                            "Unregistered edit-session static field alias: " + alias,
                                            null);
                            })
                            .readStatic());
        }

        @Override
        public boolean isInstance(final String alias, final Object value) {
            return CALL_SITE_SCOPE.withHandles(
                    resolver,
                    h -> (switch (alias) {
                                case "cubism.editor-model.art-mesh-source.class" -> h.artMeshSourceClass();
                                case "cubism.editor-model.art-path-form.class" -> h.artPathFormClass();
                                case "cubism.editor-model.art-path-point.class" -> h.artPathPointClass();
                                case "cubism.editor-model.art-path-source.class" -> h.artPathSourceClass();
                                case "cubism.editor-model.art-path.class" -> h.artPathClass();
                                case "cubism.editor-model.deformer-source.class" -> h.deformerSourceClass();
                                case "cubism.editor-model.extended-interpolation.class" ->
                                    h.extendedInterpolationClass();
                                case "cubism.editor-model.glue-source.class" -> h.glueSourceClass();
                                case "cubism.editor-model.label-color.class" -> h.labelColorClass();
                                case "cubism.editor-model.morph-target-set.class" -> h.morphTargetSetClass();
                                case "cubism.editor-model.parameter-controllable-handler.class" ->
                                    h.parameterControllableHandlerClass();
                                case "cubism.editor-model.parameter-group-handler.class" ->
                                    h.parameterGroupHandlerClass();
                                case "cubism.editor-model.parameter-group.class" -> h.parameterGroupClass();
                                case "cubism.editor-model.parameter-source.class" -> h.parameterSourceClass();
                                case "cubism.editor-model.part-handler.class" -> h.partHandlerClass();
                                case "cubism.editor-model.part-source.class" -> h.partSourceClass();
                                case "cubism.editor-model.rotation-source.class" -> h.rotationSourceClass();
                                case "cubism.editor-model.warp-bezier-extension.class" -> h.warpBezierExtensionClass();
                                case "cubism.editor-model.warp-source.class" -> h.warpSourceClass();
                                default ->
                                    throw new VerifiedAccessException(
                                            alias,
                                            VerifiedAccessException.FailureKind.RESOLUTION,
                                            "Unregistered edit-session class alias: " + alias,
                                            null);
                            })
                            .isInstance(value));
        }

        @Override
        public void removeMorphConstraints(final Object constraintSet, final Object parameterGuid) {
            if (constraintSet == null || parameterGuid == null) {
                return;
            }
            final MethodHandle handle = resolveRemoveMorphConstraintsHandle();
            if (handle == null) {
                return;
            }
            try {
                handle.invokeExact(constraintSet, parameterGuid);
            } catch (final Throwable failure) {
                FatalErrors.rethrowIfFatal(failure);
                if (failure instanceof RuntimeException runtime) {
                    throw runtime;
                }
                throw new IllegalStateException("Failed to remove BlendShape weight constraints.", failure);
            }
        }

        @Override
        public void registerExtendedInterpolationUndoListener(final Object editToken, final Object controllableSource) {
            if (editToken == null || !hasExtendedInterpolation(controllableSource)) {
                return;
            }
            final Object listener =
                    resolver.createFunctionalProxy("cubism.editor-model.undo-listener.class", ignored -> {
                        rebuildExtendedInterpolation(controllableSource);
                        return null;
                    });
            invoke("cubism.editor-model.undo.add-listener", editToken, listener);
        }
    }

    private MethodHandle resolveRemoveMorphConstraintsHandle() {
        if (removeMorphConstraintsBound) {
            return removeMorphConstraintsHandle;
        }
        synchronized (editLock) {
            if (!removeMorphConstraintsBound) {
                try {
                    final HostTableHandleBinder binder =
                            HostTableHandleBinder.forLoader(EDIT_SUBTREE_BINDING_TABLE, resolver.hostClassLoader());
                    removeMorphConstraintsHandle = binder.optionalVirtual(
                            REMOVE_MORPH_CONSTRAINTS_BINDING,
                            MethodType.methodType(void.class, Object.class, Object.class));
                } catch (final ReflectiveOperationException unavailable) {
                    removeMorphConstraintsHandle = null;
                }
                removeMorphConstraintsBound = true;
            }
            return removeMorphConstraintsHandle;
        }
    }
}
