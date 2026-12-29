package dev.turboism.adapter.cubism.command;

import dev.turboism.adapter.cubism.command.VerifiedTypedEditorCommandOperations.Aliases;
import dev.turboism.adapter.cubism.command.multikey.MultiKeyCommandHost;
import dev.turboism.adapter.cubism.editor.model.NativeModelTemplateBridge;
import dev.turboism.adapter.cubism.editor.texture.PsdTextureReplaceLifecycleEvents;
import dev.turboism.core.reflect.HostClassCache;
import dev.turboism.core.runtime.work.FatalErrors;
import dev.turboism.mapping.verification.StaticSelector;
import dev.turboism.mapping.verification.VerifiedAccessException;
import dev.turboism.mapping.verification.VerifiedMemberResolver;
import dev.turboism.sdk.cubism.command.EditorCommandResult;
import dev.turboism.sdk.cubism.command.EditorParameterizedRequest;
import dev.turboism.sdk.cubism.model.CubismModel;
import java.io.File;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;
import java.util.function.Function;
import java.util.function.Supplier;

/**
 * Shared low-level helpers for domain-scoped verified parameterized command executors:
 * pre-mutation selector verification, active modeling-context resolution, modeling edit
 * transactions, inspector refresh, and Undo rollback readback.
 */
final class VerifiedCommandSupport implements AutoCloseable {

    private final VerifiedMemberResolver resolver;
    private final java.util.IdentityHashMap<VerifiedMemberResolver, VerifiedCommandCallSites> callSitesByResolver =
            new java.util.IdentityHashMap<>();
    private final String appInstanceAlias;
    private final ActiveSceneContextResolver sceneContext;

    VerifiedCommandSupport(final VerifiedMemberResolver resolver, final String appInstanceAlias) {
        this.resolver = Objects.requireNonNull(resolver, "resolver");
        this.appInstanceAlias = Objects.requireNonNull(appInstanceAlias, "appInstanceAlias");
        this.sceneContext = new ActiveSceneContextResolver(this.resolver, this.appInstanceAlias);
    }

    VerifiedMemberResolver resolver() {
        return resolver;
    }

    String appInstanceAlias() {
        return appInstanceAlias;
    }

    ActiveSceneContextResolver sceneContext() {
        return sceneContext;
    }

    Object appInstance() {
        return callSites(resolver).appInstance().invokeStatic();
    }

    Object modelingDocument(final Object viewContext) {
        if (!callSites(resolver).canvasModelingViewClass().isInstance(viewContext)) {
            return null;
        }
        return callSites(resolver).canvasModelingDoc().invoke(viewContext);
    }

    boolean isCanvasEditing(final Object editMode) {
        return (Boolean) callSites(resolver).canvasIsEditing().invoke(editMode);
    }

    int undoPosition(final Object editMode) {
        final Object undoManager = callSites(resolver).canvasUndoManager().invoke(editMode);
        return (Integer) callSites(resolver).canvasUndoPos().invoke(undoManager);
    }

    /**
     * Closes the transaction and undoes the partial group, then verifies by readback that the
     * Undo position and the edit state are back to the observed originals. Any failure or
     * mismatch throws {@link VerifiedTypedEditorCommandOperations.RollbackFailed}; rollback is
     * never silently best-effort.
     */
    void rollbackEdit(final Object editMode, final int undoPosBefore) {
        Throwable failure = null;
        try {
            callSites(resolver).canvasEndEditDefaultStatic().invokeStatic(editMode, false, null, 1, null);
        } catch (RuntimeException endFailure) {
            failure = endFailure;
        }
        try {
            final Object undoManager = callSites(resolver).canvasUndoManager().invoke(editMode);
            final int posAfter = (Integer) callSites(resolver).canvasUndoPos().invoke(undoManager);
            if (posAfter > undoPosBefore) {
                callSites(resolver).canvasUndo().invoke(undoManager);
            }
        } catch (RuntimeException undoFailure) {
            failure = failure == null ? undoFailure : failure;
        }
        final boolean posRestored;
        final boolean editingClosed;
        try {
            final Object undoManager = callSites(resolver).canvasUndoManager().invoke(editMode);
            posRestored = (Integer) callSites(resolver).canvasUndoPos().invoke(undoManager) == undoPosBefore;
            editingClosed = !(Boolean) callSites(resolver).canvasIsEditing().invoke(editMode);
        } catch (RuntimeException readbackFailure) {
            failure = failure == null ? readbackFailure : failure;
            throw new VerifiedTypedEditorCommandOperations.RollbackFailed(
                    "edit rollback could not be read back", failure);
        }
        if (failure != null || !posRestored || !editingClosed) {
            throw new VerifiedTypedEditorCommandOperations.RollbackFailed(
                    "edit rollback unverified: failure=" + failure + " undoPos=" + posRestored + " editingClosed="
                            + editingClosed,
                    failure);
        }
    }

    /**
     * Runs {@code cleanup} after an operation failure, merging any cleanup failure with
     * {@code failure} while prioritizing fatal JVM errors, then rethrows the resulting failure.
     */
    RuntimeException runCleanupOrThrow(final Throwable failure, final Runnable cleanup) {
        try {
            cleanup.run();
        } catch (RuntimeException | Error rollbackFailure) {
            // @containment-exempt: rollback failure merged with fatal prioritized before rethrow
            throw FatalErrors.propagate(FatalErrors.mergeForCleanup(rollbackFailure, failure));
        }
        throw FatalErrors.propagate(failure);
    }

    /**
     * Opens the canvas-level undo group the host expects around a modeling source mutation, so
     * every metadata edit is reversible by a single Undo.
     */
    Object beginCanvasEdit(final ModelingContext context, final String undoLabel) {
        return callSites(resolver).canvasBeginEdit().invoke(context.editMode(), undoLabel);
    }

    /** Closes the canvas-level undo group and marks the document modified. */
    void endCanvasEditAndMarkDirty(final ModelingContext context) {
        callSites(resolver).canvasEndEditDefaultStatic().invokeStatic(context.editMode(), false, null, 1, null);
        callSites(resolver).canvasMarkDirty().invoke(context.document());
    }

    /**
     * Rolls back an active edit transaction after {@code failure}, merging any rollback failure
     * with {@code failure} while prioritizing fatal JVM errors, then rethrows the resulting failure.
     */
    RuntimeException rollbackOrThrow(final Object editMode, final int undoPosBefore, final Throwable failure) {
        return runCleanupOrThrow(failure, () -> rollbackEdit(editMode, undoPosBefore));
    }

    /**
     * Rolls back an active edit transaction after {@code failure}, then verifies {@code readback}
     * observed the pre-mutation state. Both a failed rollback and an unverified readback fail
     * closed with {@link VerifiedTypedEditorCommandOperations.RollbackFailed}; the cleanup never
     * claims a restoration it could not observe.
     */
    RuntimeException rollbackOrThrow(
            final Object editMode, final int undoPosBefore, final Throwable failure, final Runnable readback) {
        return runCleanupOrThrow(failure, () -> {
            rollbackEdit(editMode, undoPosBefore);
            readback.run();
        });
    }

    /**
     * Resolves every selector the operation and its rollback may need BEFORE the first mutation.
     * A missing or drifted alias throws before any host state can change; the caller sanitizes
     * the failure to a closed result.
     */
    void requireResolvable(final String... aliases) {
        requireResolvable(resolver, aliases);
    }

    /** Verifies that canvas-edit transaction and dirty-mark selectors resolve before mutation. */
    void requireCanvasEditSelectors() {
        requireResolvable(Aliases.CANVAS_BEGIN_EDIT, Aliases.CANVAS_MARK_DIRTY);
    }

    /** Verifies that native {@code SimpleUndo} construction and {@code GroupUndo} admission resolve before mutation. */
    void requireSimpleUndoSelectors() {
        requireResolvable(Aliases.CANVAS_SIMPLE_UNDO, Aliases.CANVAS_GROUP_ADD);
    }

    /**
     * Admits a native {@code SimpleUndo} snapshot of {@code copyableTarget} into {@code groupUndo}
     * before mutating {@code copyableTarget}. Fails closed when {@code groupUndo} or
     * {@code copyableTarget} is absent.
     */
    void admitSimpleUndo(final Object groupUndo, final String undoLabel, final Object copyableTarget) {
        if (groupUndo == null) {
            throw new IllegalStateException("Active GroupUndo is required before mutating " + undoLabel);
        }
        if (copyableTarget == null) {
            throw new IllegalStateException("Undo target must not be null for " + undoLabel);
        }
        final Object undo = callSites(resolver).newCanvasSimpleUndo().construct(undoLabel, copyableTarget, null);
        callSites(resolver).canvasGroupAdd().invoke(groupUndo, undo);
    }

    /**
     * Executes an in-place {@code ICopyable} canvas edit inside a single host Undo group, enforcing
     * that at least one {@code SimpleUndo} snapshot is admitted before committing and marking the
     * document dirty. Returns {@code INVALID_STATE} if a canvas edit is already active, and rolls
     * back any partial edits on failure or when zero snapshots are admitted.
     */
    EditorCommandResult executeCanvasSimpleUndoEdit(
            final ModelingContext context,
            final String commandId,
            final String undoLabel,
            final CanvasSimpleUndoEditAction action) {
        return executeCanvasSimpleUndoEdit(context, commandId, undoLabel, action, null);
    }

    /**
     * Overload of {@link #executeCanvasSimpleUndoEdit(ModelingContext, String, String,
     * CanvasSimpleUndoEditAction)} with an optional post-rollback readback verifier.
     */
    EditorCommandResult executeCanvasSimpleUndoEdit(
            final ModelingContext context,
            final String commandId,
            final String undoLabel,
            final CanvasSimpleUndoEditAction action,
            final Runnable rollbackReadback) {
        Objects.requireNonNull(context, "context");
        Objects.requireNonNull(commandId, "commandId");
        Objects.requireNonNull(undoLabel, "undoLabel");
        Objects.requireNonNull(action, "action");
        if (isCanvasEditing(context.editMode())) {
            return new EditorCommandResult(EditorCommandResult.Status.INVALID_STATE, commandId);
        }
        final int undoPosBefore = undoPosition(context.editMode());
        final int[] admittedSnapshots = {0};
        try {
            final Object groupUndo = beginCanvasEdit(context, undoLabel);
            final SimpleUndoRegistrar registrar = copyableTarget -> {
                admitSimpleUndo(groupUndo, undoLabel, copyableTarget);
                admittedSnapshots[0]++;
            };
            action.execute(registrar);
            if (admittedSnapshots[0] <= 0) {
                throw new IllegalStateException(
                        "Canvas edit '" + undoLabel + "' must admit at least one SimpleUndo snapshot before commit");
            }
            endCanvasEditAndMarkDirty(context);
            return new EditorCommandResult(EditorCommandResult.Status.EXECUTED, commandId);
        } catch (RuntimeException | Error failure) {
            // @containment-exempt: rollback failure merged with fatal original preserved
            if (rollbackReadback != null) {
                throw rollbackOrThrow(context.editMode(), undoPosBefore, failure, rollbackReadback);
            }
            throw rollbackOrThrow(context.editMode(), undoPosBefore, failure);
        }
    }

    void requireModelingRollbackSelectors() {
        requireResolvable(
                Aliases.CANVAS_IS_EDITING,
                Aliases.CANVAS_UNDO_MANAGER,
                Aliases.CANVAS_UNDO_POS,
                Aliases.CANVAS_UNDO,
                Aliases.CANVAS_END_EDIT_DEFAULT);
    }

    void requireModelingContextSelectors() {
        requireResolvable(
                Aliases.CANVAS_CURRENT_VIEW_CONTEXT,
                Aliases.CANVAS_MODELING_VIEW,
                Aliases.CANVAS_MODELING_DOC,
                Aliases.CANVAS_EDIT_MODE,
                Aliases.CANVAS_EDIT_MODE_MAIN,
                Aliases.CANVAS_MODEL_SOURCE,
                Aliases.CANVAS_CANVAS,
                Aliases.CANVAS_MODEL,
                appInstanceAlias);
        requireModelingRollbackSelectors();
    }

    EditorCommandResult checkModelingResolverAndVersion(
            final VerifiedMemberResolver modelingCommandResolver, final EditorParameterizedRequest request) {
        if (modelingCommandResolver == null
                || !resolver.cubismVersion().equals(modelingCommandResolver.cubismVersion())) {
            return new EditorCommandResult(EditorCommandResult.Status.UNAVAILABLE, request.commandId());
        }
        if (!request.command().supports(modelingCommandResolver.cubismVersion())) {
            return new EditorCommandResult(EditorCommandResult.Status.UNSUPPORTED_VERSION, request.commandId());
        }
        return null;
    }

    void requireCommonModelingSelectors(
            final VerifiedMemberResolver modelingCommandResolver, final String... extraModelingAliases) {
        requireModelingContextSelectors();
        requireResolvable(Aliases.CANVAS_MARK_DIRTY);
        requireResolvable(
                modelingCommandResolver,
                Aliases.MODELING_SELECTOR,
                Aliases.MODELING_SELECTED_OBJECTS,
                Aliases.MODELING_EDIT_MODE_IS_EDITING,
                Aliases.MODELING_UPDATE_MANAGER,
                Aliases.MODELING_UPDATE_INSPECTOR);
        if (extraModelingAliases.length > 0) {
            requireResolvable(modelingCommandResolver, extraModelingAliases);
        }
    }

    boolean isModelingEditing(final VerifiedMemberResolver modelingCommandResolver, final Object editMode) {
        return (Boolean)
                callSites(modelingCommandResolver).modelingEditModeIsEditing().invoke(editMode);
    }

    List<?> selectedObjects(final VerifiedMemberResolver modelingCommandResolver, final Object editMode) {
        final Object selector =
                callSites(modelingCommandResolver).modelingSelector().invoke(editMode);
        if (selector == null) {
            return List.of();
        }
        final Object selected =
                callSites(modelingCommandResolver).modelingSelectedObjects().invoke(selector);
        return selected instanceof List<?> list ? list : List.of();
    }

    void refreshModelingInspector(final VerifiedMemberResolver modelingCommandResolver) {
        refreshModelingInspector(modelingCommandResolver, appInstance());
    }

    void refreshModelingInspector(final VerifiedMemberResolver modelingCommandResolver, final Object app) {
        final Object updateManager =
                callSites(modelingCommandResolver).modelingUpdateManager().invoke(app);
        if (updateManager != null) {
            callSites(modelingCommandResolver).modelingUpdateInspectorStatic().invokeStatic(updateManager, 0, 1, null);
        }
    }

    void endModelingEditAndRefresh(
            final VerifiedMemberResolver modelingCommandResolver, final Object editMode, final Object document) {
        callSites(modelingCommandResolver).modelingEditModeEndEdit().invoke(editMode, false, null);
        callSites(resolver).canvasMarkDirty().invoke(document);
        refreshModelingInspector(modelingCommandResolver);
    }

    EditorCommandResult executeSelectedModelingEdit(
            final VerifiedMemberResolver modelingCommandResolver,
            final String commandId,
            final String undoLabel,
            final ModelingEditAction action,
            final String... extraModelingAliases) {
        requireCommonModelingSelectors(modelingCommandResolver, extraModelingAliases);
        requireResolvable(
                modelingCommandResolver, Aliases.MODELING_EDIT_MODE_BEGIN_EDIT, Aliases.MODELING_EDIT_MODE_END_EDIT);
        final ModelingContext context = openModelingContext();
        if (isModelingEditing(modelingCommandResolver, context.editMode())) {
            return new EditorCommandResult(EditorCommandResult.Status.INVALID_STATE, commandId);
        }
        final List<?> selected = selectedObjects(modelingCommandResolver, context.editMode());
        if (selected.isEmpty()) {
            return new EditorCommandResult(EditorCommandResult.Status.INVALID_STATE, commandId);
        }
        return executeModelingEditTransaction(modelingCommandResolver, context, selected, commandId, undoLabel, action);
    }

    EditorCommandResult executeModelWideModelingEdit(
            final VerifiedMemberResolver modelingCommandResolver,
            final String commandId,
            final String undoLabel,
            final ModelingEditAction action,
            final String... extraModelingAliases) {
        requireCommonModelingSelectors(modelingCommandResolver, extraModelingAliases);
        requireResolvable(
                modelingCommandResolver, Aliases.MODELING_EDIT_MODE_BEGIN_EDIT, Aliases.MODELING_EDIT_MODE_END_EDIT);
        final ModelingContext context = openModelingContext();
        if (isModelingEditing(modelingCommandResolver, context.editMode())) {
            return new EditorCommandResult(EditorCommandResult.Status.INVALID_STATE, commandId);
        }
        return executeModelingEditTransaction(
                modelingCommandResolver, context, List.of(), commandId, undoLabel, action);
    }

    EditorCommandResult executeMeshEditorEdit(
            final VerifiedMemberResolver modelingCommandResolver,
            final String commandId,
            final String undoLabel,
            final ModelingEditAction action,
            final String... extraModelingAliases) {
        requireResolvable(
                Aliases.CANVAS_CURRENT_VIEW_CONTEXT,
                Aliases.CANVAS_MODELING_VIEW,
                Aliases.CANVAS_MODELING_DOC,
                Aliases.CANVAS_EDIT_MODE,
                Aliases.CANVAS_MODEL_SOURCE,
                Aliases.CANVAS_CANVAS,
                Aliases.CANVAS_MODEL,
                Aliases.CANVAS_IS_EDITING,
                Aliases.CANVAS_UNDO_POS,
                Aliases.CANVAS_UNDO,
                Aliases.CANVAS_MARK_DIRTY,
                Aliases.CANVAS_END_EDIT_DEFAULT,
                appInstanceAlias);
        requireResolvable(
                modelingCommandResolver,
                Aliases.MODELING_EDIT_MODE_IS_EDITING,
                Aliases.MODELING_UPDATE_MANAGER,
                Aliases.MODELING_UPDATE_INSPECTOR,
                Aliases.MODELING_EDIT_MODE_MESH_EDITOR_CLASS,
                Aliases.MODELING_EDIT_MODE_MESH_EDITOR_UNDO_MANAGER,
                Aliases.MODELING_EDIT_MODE_BASE_BEGIN_EDIT,
                Aliases.MODELING_EDIT_MODE_BASE_END_EDIT);
        if (extraModelingAliases.length > 0) {
            requireResolvable(modelingCommandResolver, extraModelingAliases);
        }
        final ModelingContext context = openMeshEditorContext(modelingCommandResolver);
        if (isModelingEditing(modelingCommandResolver, context.editMode())) {
            return new EditorCommandResult(EditorCommandResult.Status.INVALID_STATE, commandId);
        }
        final int undoPosBefore = meshEditorUndoPosition(modelingCommandResolver, context.editMode());
        try {
            final Object groupUndo = callSites(modelingCommandResolver)
                    .modelingEditModeBaseBeginEdit()
                    .invoke(context.editMode(), undoLabel);
            if (!action.execute(context, List.of(), groupUndo)) {
                rollbackMeshEditorEdit(modelingCommandResolver, context.editMode(), undoPosBefore);
                return new EditorCommandResult(EditorCommandResult.Status.INVALID_STATE, commandId);
            }
            callSites(modelingCommandResolver).modelingEditModeBaseEndEdit().invoke(context.editMode(), false, null);
            callSites(resolver).canvasMarkDirty().invoke(context.document());
            refreshModelingInspector(modelingCommandResolver);
            return new EditorCommandResult(EditorCommandResult.Status.EXECUTED, commandId);
        } catch (RuntimeException | Error failure) {
            // @containment-exempt: rollback and cleanup merge with fatal prioritized before rethrow
            throw runCleanupOrThrow(
                    failure, () -> rollbackMeshEditorEdit(modelingCommandResolver, context.editMode(), undoPosBefore));
        }
    }

    private int meshEditorUndoPosition(final VerifiedMemberResolver modelingCommandResolver, final Object editMode) {
        final Object undoManager = callSites(modelingCommandResolver)
                .modelingEditModeMeshEditorUndoManager()
                .invoke(editMode);
        return (Integer) callSites(resolver).canvasUndoPos().invoke(undoManager);
    }

    private void rollbackMeshEditorEdit(
            final VerifiedMemberResolver modelingCommandResolver, final Object editMode, final int undoPosBefore) {
        Throwable failure = null;
        try {
            callSites(resolver).canvasEndEditDefaultStatic().invokeStatic(editMode, false, null, 1, null);
        } catch (RuntimeException endFailure) {
            failure = endFailure;
        }
        try {
            final Object undoManager = callSites(modelingCommandResolver)
                    .modelingEditModeMeshEditorUndoManager()
                    .invoke(editMode);
            final int posAfter = (Integer) callSites(resolver).canvasUndoPos().invoke(undoManager);
            if (posAfter > undoPosBefore) {
                callSites(resolver).canvasUndo().invoke(undoManager);
            }
        } catch (RuntimeException undoFailure) {
            failure = failure == null ? undoFailure : failure;
        }
        final boolean posRestored;
        final boolean editingClosed;
        try {
            final Object undoManager = callSites(modelingCommandResolver)
                    .modelingEditModeMeshEditorUndoManager()
                    .invoke(editMode);
            posRestored = (Integer) callSites(resolver).canvasUndoPos().invoke(undoManager) == undoPosBefore;
            editingClosed = !(Boolean) callSites(resolver).canvasIsEditing().invoke(editMode);
        } catch (RuntimeException readbackFailure) {
            failure = failure == null ? readbackFailure : failure;
            throw new VerifiedTypedEditorCommandOperations.RollbackFailed(
                    "mesh-editor edit rollback could not be read back", failure);
        }
        if (failure != null || !posRestored || !editingClosed) {
            throw new VerifiedTypedEditorCommandOperations.RollbackFailed(
                    "mesh-editor edit rollback unverified: failure=" + failure + " undoPos=" + posRestored
                            + " editingClosed=" + editingClosed,
                    failure);
        }
    }

    ModelingContext openMeshEditorContext(final VerifiedMemberResolver modelingCommandResolver) {
        final Object viewContext =
                callSites(resolver).canvasCurrentViewContext().invoke(appInstance());
        if (!callSites(resolver).canvasModelingViewClass().isInstance(viewContext)) {
            throw new VerifiedTypedEditorCommandOperations.InvalidState();
        }
        final Object document = callSites(resolver).canvasModelingDoc().invoke(viewContext);
        final Object editMode = callSites(resolver).canvasEditMode().invoke(document);
        if (!callSites(modelingCommandResolver)
                .modelingEditModeMeshEditorClass()
                .isInstance(editMode)) {
            throw new VerifiedTypedEditorCommandOperations.InvalidState();
        }
        final Object modelSource = callSites(resolver).canvasModelSource().invoke(document);
        final Object canvas = callSites(resolver).canvasCanvas().invoke(modelSource);
        final Object model = callSites(resolver).canvasModel().invoke(viewContext);
        return new ModelingContext(viewContext, document, editMode, modelSource, canvas, model);
    }

    EditorCommandResult executeModelingEditTransaction(
            final VerifiedMemberResolver modelingCommandResolver,
            final ModelingContext context,
            final List<?> selected,
            final String commandId,
            final String undoLabel,
            final ModelingEditAction action) {
        final int undoPosBefore = undoPosition(context.editMode());
        try {
            final Object groupUndo = callSites(modelingCommandResolver)
                    .modelingEditModeBeginEdit()
                    .invoke(context.editMode(), undoLabel);
            if (!action.execute(context, selected, groupUndo)) {
                rollbackEdit(context.editMode(), undoPosBefore);
                return new EditorCommandResult(EditorCommandResult.Status.INVALID_STATE, commandId);
            }
            endModelingEditAndRefresh(modelingCommandResolver, context.editMode(), context.document());
            return new EditorCommandResult(EditorCommandResult.Status.EXECUTED, commandId);
        } catch (RuntimeException | Error failure) {
            // @containment-exempt: rollback and cleanup merge with fatal prioritized before rethrow
            throw rollbackOrThrow(context.editMode(), undoPosBefore, failure);
        }
    }

    static Object findParameter(
            final VerifiedMemberResolver owner,
            final Object modelSource,
            final String parameterId,
            final String allParametersAlias,
            final String parameterIdAlias,
            final String idStringAlias) {
        if (modelSource == null || parameterId == null) {
            return null;
        }
        final Object rawParameters = owner.invoke(allParametersAlias, modelSource);
        if (!(rawParameters instanceof List<?> parameters)) {
            return null;
        }
        for (Object parameter : parameters) {
            if (parameter == null) {
                continue;
            }
            final Object idObj = owner.invoke(parameterIdAlias, parameter);
            if (idObj == null) {
                continue;
            }
            final Object idString = owner.invoke(idStringAlias, idObj);
            if (parameterId.equals(idString)) {
                return parameter;
            }
        }
        return null;
    }

    static void requireResolvable(final VerifiedMemberResolver owner, final String... aliases) {
        for (String alias : aliases) {
            final StaticSelector selector = owner.verifiedSelector(alias);
            switch (selector.kind()) {
                case METHOD -> {
                    if ((selector.requiredAccessFlags() & StaticSelector.ACCESS_STATIC) != 0) {
                        owner.bindStatic(alias);
                    } else {
                        owner.bind(alias);
                    }
                }
                case FIELD -> {
                    if ((selector.requiredAccessFlags() & StaticSelector.ACCESS_STATIC) == 0) {
                        owner.verifyField(alias);
                    } else {
                        owner.readStaticField(alias);
                    }
                }
                case CONSTRUCTOR, CLASS -> {
                    try {
                        HostClassCache.load(
                                owner.hostClassLoader(),
                                selector.ownerInternalName().replace('/', '.'),
                                false);
                    } catch (ClassNotFoundException | LinkageError failure) {
                        throw new IllegalStateException(
                                "verified host type cannot be loaded for alias " + alias, failure);
                    }
                }
            }
        }
    }

    ModelingContext openModelingContext() {
        final Object viewContext =
                callSites(resolver).canvasCurrentViewContext().invoke(appInstance());
        if (!callSites(resolver).canvasModelingViewClass().isInstance(viewContext)) {
            throw new VerifiedTypedEditorCommandOperations.InvalidState();
        }
        final Object document = callSites(resolver).canvasModelingDoc().invoke(viewContext);
        final Object editMode = callSites(resolver).canvasEditMode().invoke(document);
        if (!callSites(resolver).canvasEditModeMainClass().isInstance(editMode)) {
            throw new VerifiedTypedEditorCommandOperations.InvalidState();
        }
        final Object modelSource = callSites(resolver).canvasModelSource().invoke(document);
        final Object canvas = callSites(resolver).canvasCanvas().invoke(modelSource);
        final Object model = callSites(resolver).canvasModel().invoke(viewContext);
        return new ModelingContext(viewContext, document, editMode, modelSource, canvas, model);
    }

    @FunctionalInterface
    interface SimpleUndoRegistrar {
        void admit(Object copyableTarget);
    }

    @FunctionalInterface
    interface CanvasSimpleUndoEditAction {
        void execute(SimpleUndoRegistrar undoRegistrar);
    }

    @FunctionalInterface
    interface ModelingEditAction {
        boolean execute(ModelingContext context, List<?> selected, Object groupUndo);
    }

    record ModelingContext(
            Object viewContext, Object document, Object editMode, Object modelSource, Object canvas, Object model) {}

    synchronized VerifiedCommandCallSites callSites(final VerifiedMemberResolver targetResolver) {
        return callSitesByResolver.computeIfAbsent(
                Objects.requireNonNull(targetResolver, "resolver"),
                r -> VerifiedCommandCallSites.open(r, appInstanceAlias));
    }

    @Override
    public synchronized void close() {
        RuntimeException first = null;
        for (final VerifiedCommandCallSites sites : callSitesByResolver.values()) {
            try {
                sites.close();
            } catch (RuntimeException failure) {
                if (first == null) {
                    first = failure;
                } else {
                    first.addSuppressed(failure);
                }
            }
        }
        callSitesByResolver.clear();
        try {
            sceneContext.close();
        } catch (RuntimeException failure) {
            if (first == null) {
                first = failure;
            } else {
                first.addSuppressed(failure);
            }
        }
        if (first != null) {
            throw first;
        }
    }

    MultiKeyCommandHost asMultiKeyHost() {
        return new MultiKeyCommandHost() {
            @Override
            public VerifiedMemberResolver supportResolver() {
                return resolver();
            }

            @Override
            public void requireCommonModelingSelectors(
                    final VerifiedMemberResolver modelingCommandResolver, final String... extraModelingAliases) {
                VerifiedCommandSupport.this.requireCommonModelingSelectors(
                        modelingCommandResolver, extraModelingAliases);
            }

            @Override
            public void requireSimpleUndoSelectors() {
                VerifiedCommandSupport.this.requireSimpleUndoSelectors();
            }

            @Override
            public void requireResolvable(final String... aliases) {
                VerifiedCommandSupport.this.requireResolvable(aliases);
            }

            @Override
            public MultiKeyCommandHost.ModelingContext openModelingContext() {
                final VerifiedCommandSupport.ModelingContext ctx = VerifiedCommandSupport.this.openModelingContext();
                return new MultiKeyCommandHost.ModelingContext(ctx.model(), ctx.modelSource(), ctx.editMode(), ctx);
            }

            @Override
            public boolean isModelingEditing(
                    final VerifiedMemberResolver modelingCommandResolver, final Object editMode) {
                return VerifiedCommandSupport.this.isModelingEditing(modelingCommandResolver, editMode);
            }

            @Override
            public List<?> selectedObjects(
                    final VerifiedMemberResolver modelingCommandResolver, final Object editMode) {
                return VerifiedCommandSupport.this.selectedObjects(modelingCommandResolver, editMode);
            }

            @Override
            public void admitSimpleUndo(final Object groupUndo, final String undoLabel, final Object copyableTarget) {
                VerifiedCommandSupport.this.admitSimpleUndo(groupUndo, undoLabel, copyableTarget);
            }

            @Override
            public EditorCommandResult executeModelingEditTransaction(
                    final VerifiedMemberResolver modelingCommandResolver,
                    final MultiKeyCommandHost.ModelingContext context,
                    final List<?> targets,
                    final String commandId,
                    final String undoLabel,
                    final MultiKeyCommandHost.ModelingEditAction action) {
                final VerifiedCommandSupport.ModelingContext raw =
                        (VerifiedCommandSupport.ModelingContext) context.rawContext();
                return VerifiedCommandSupport.this.executeModelingEditTransaction(
                        modelingCommandResolver,
                        raw,
                        targets,
                        commandId,
                        undoLabel,
                        (ctx, t, groupUndo) -> action.execute(
                                new MultiKeyCommandHost.ModelingContext(
                                        ctx.model(), ctx.modelSource(), ctx.editMode(), ctx),
                                t,
                                groupUndo));
            }
        };
    }

    static final class LazyAdapterState implements AutoCloseable {
        private final String appInstanceAlias;
        private final VerifiedMemberResolver resolver;
        private final VerifiedMemberResolver fileCommandResolver;
        private final VerifiedMemberResolver editorModelResolver;
        private final VerifiedMemberResolver externalAppResolver;
        private final VerifiedMemberResolver modelingCommandResolver;
        private final VerifiedMemberResolver animationCommandResolver;
        private final VerifiedMemberResolver exportCommandResolver;
        private final VerifiedMemberResolver extendedCommandResolver;
        private final dev.turboism.adapter.cubism.editor.transaction.EditorAuthoringWriter authoringWriter;
        private final Consumer<File> templateApplier;
        private final Consumer<NativeModelTemplateBridge.ExportTarget> templateExporter;
        private final Supplier<CubismModel> activeModelSupplier;
        private final BooleanSupplier headlessChecker;
        private final Function<
                        Map<dev.turboism.sdk.cubism.id.ArtMeshId, dev.turboism.sdk.cubism.model.AutoDeformerSlot>,
                        dev.turboism.sdk.cubism.model.AutoCreateDeformersResult>
                autoDeformerCreator;
        private final Consumer<dev.turboism.sdk.cubism.model.AutoYure.BindingSpec> autoYureApplier;
        private final Supplier<dev.turboism.adapter.cubism.editor.timeline.AnimationResourceLifecycleEvents>
                animationResourceLifecycleEventsSupplier;
        private final Object initLock = new Object();
        private volatile boolean closed;
        private volatile VerifiedCommandCallSites callSites;
        private volatile VerifiedTypedEditorCommandOperations typed;
        private volatile VerifiedTypedEditorCommandOperations typedFileCommands;
        private volatile PsdTextureReplaceLifecycleEvents boundPsdLifecycleEvents;
        private volatile Supplier<String> boundPsdModelIdentitySupplier;
        private volatile VerifiedEditorCommandAdapter.MeshEditCommandLifecycle boundMeshEditLifecycle;

        LazyAdapterState(
                final String appInstanceAlias,
                final VerifiedMemberResolver resolver,
                final VerifiedMemberResolver editorModelResolver,
                final VerifiedMemberResolver fileCommandResolver,
                final VerifiedMemberResolver externalAppResolver,
                final VerifiedMemberResolver modelingCommandResolver,
                final VerifiedMemberResolver animationCommandResolver,
                final VerifiedMemberResolver exportCommandResolver,
                final VerifiedMemberResolver extendedCommandResolver,
                final dev.turboism.adapter.cubism.editor.transaction.EditorAuthoringWriter authoringWriter,
                final Consumer<File> templateApplier,
                final Consumer<NativeModelTemplateBridge.ExportTarget> templateExporter,
                final Supplier<CubismModel> activeModelSupplier,
                final BooleanSupplier headlessChecker,
                final Function<
                                Map<
                                        dev.turboism.sdk.cubism.id.ArtMeshId,
                                        dev.turboism.sdk.cubism.model.AutoDeformerSlot>,
                                dev.turboism.sdk.cubism.model.AutoCreateDeformersResult>
                        autoDeformerCreator,
                final Consumer<dev.turboism.sdk.cubism.model.AutoYure.BindingSpec> autoYureApplier,
                final Supplier<dev.turboism.adapter.cubism.editor.timeline.AnimationResourceLifecycleEvents>
                        animationResourceLifecycleEventsSupplier) {
            this.appInstanceAlias = appInstanceAlias;
            this.resolver = resolver;
            this.editorModelResolver = editorModelResolver;
            this.fileCommandResolver = fileCommandResolver;
            this.externalAppResolver = externalAppResolver;
            this.modelingCommandResolver = modelingCommandResolver;
            this.animationCommandResolver = animationCommandResolver;
            this.exportCommandResolver = exportCommandResolver;
            this.extendedCommandResolver = extendedCommandResolver;
            this.authoringWriter = authoringWriter;
            this.templateApplier = templateApplier;
            this.templateExporter = templateExporter;
            this.activeModelSupplier = activeModelSupplier;
            this.headlessChecker = headlessChecker;
            this.autoDeformerCreator = autoDeformerCreator;
            this.autoYureApplier = autoYureApplier;
            this.animationResourceLifecycleEventsSupplier = animationResourceLifecycleEventsSupplier;
        }

        boolean isCallSitesInitialized() {
            return callSites != null;
        }

        boolean isTypedInitialized() {
            return typed != null;
        }

        boolean isTypedFileCommandsInitialized() {
            return typedFileCommands != null;
        }

        VerifiedCommandCallSites requireCallSites() {
            if (closed) {
                throw new VerifiedAccessException(
                        appInstanceAlias,
                        VerifiedAccessException.FailureKind.RESOLUTION,
                        "VerifiedEditorCommandAdapter has been closed.",
                        null);
            }
            VerifiedCommandCallSites current = callSites;
            if (current != null) return current;
            synchronized (initLock) {
                if (closed) {
                    throw new VerifiedAccessException(
                            appInstanceAlias,
                            VerifiedAccessException.FailureKind.RESOLUTION,
                            "VerifiedEditorCommandAdapter has been closed.",
                            null);
                }
                current = callSites;
                if (current == null) {
                    current = VerifiedCommandCallSites.open(resolver);
                    callSites = current;
                }
                return current;
            }
        }

        VerifiedTypedEditorCommandOperations typedOperations() {
            if (resolver == null) return null;
            if (closed) throw new IllegalStateException("VerifiedEditorCommandAdapter has been closed.");
            VerifiedTypedEditorCommandOperations current = typed;
            if (current != null) return current;
            synchronized (initLock) {
                if (closed) throw new IllegalStateException("VerifiedEditorCommandAdapter has been closed.");
                current = typed;
                if (current == null) {
                    current = new VerifiedTypedEditorCommandOperations(
                            resolver,
                            editorModelResolver,
                            appInstanceAlias,
                            externalAppResolver,
                            modelingCommandResolver,
                            animationCommandResolver,
                            exportCommandResolver,
                            extendedCommandResolver,
                            authoringWriter,
                            templateApplier,
                            templateExporter,
                            activeModelSupplier,
                            headlessChecker,
                            autoDeformerCreator,
                            autoYureApplier,
                            animationResourceLifecycleEventsSupplier);
                    applyBoundLifecycleEvents(current);
                    typed = current;
                }
                return current;
            }
        }

        VerifiedTypedEditorCommandOperations typedFileCommandOperations() {
            if (fileCommandResolver == null) return null;
            if (closed) throw new IllegalStateException("VerifiedEditorCommandAdapter has been closed.");
            VerifiedTypedEditorCommandOperations current = typedFileCommands;
            if (current != null) return current;
            synchronized (initLock) {
                if (closed) throw new IllegalStateException("VerifiedEditorCommandAdapter has been closed.");
                current = typedFileCommands;
                if (current == null) {
                    current = new VerifiedTypedEditorCommandOperations(
                            fileCommandResolver,
                            editorModelResolver,
                            Aliases.FILE_APP_INSTANCE,
                            null,
                            null,
                            null,
                            null,
                            null,
                            authoringWriter,
                            templateApplier,
                            templateExporter,
                            activeModelSupplier,
                            headlessChecker,
                            autoDeformerCreator,
                            autoYureApplier,
                            animationResourceLifecycleEventsSupplier);
                    applyBoundLifecycleEvents(current);
                    typedFileCommands = current;
                }
                return current;
            }
        }

        private void applyBoundLifecycleEvents(final VerifiedTypedEditorCommandOperations operations) {
            final PsdTextureReplaceLifecycleEvents psdEvents = boundPsdLifecycleEvents;
            if (psdEvents != null) {
                operations.bindPsdTextureReplaceLifecycleEvents(psdEvents, boundPsdModelIdentitySupplier);
            }
            final VerifiedEditorCommandAdapter.MeshEditCommandLifecycle meshLifecycle = boundMeshEditLifecycle;
            if (meshLifecycle != null) {
                operations.bindMeshEditCommandLifecycle(meshLifecycle);
            }
        }

        void bindPsdTextureReplaceLifecycleEvents(
                final PsdTextureReplaceLifecycleEvents events, final Supplier<String> modelIdentitySupplier) {
            Objects.requireNonNull(events, "events");
            synchronized (initLock) {
                boundPsdLifecycleEvents = events;
                boundPsdModelIdentitySupplier = modelIdentitySupplier;
                if (typed != null) typed.bindPsdTextureReplaceLifecycleEvents(events, modelIdentitySupplier);
                if (typedFileCommands != null) {
                    typedFileCommands.bindPsdTextureReplaceLifecycleEvents(events, modelIdentitySupplier);
                }
            }
        }

        void bindMeshEditCommandLifecycle(final VerifiedEditorCommandAdapter.MeshEditCommandLifecycle lifecycle) {
            Objects.requireNonNull(lifecycle, "lifecycle");
            synchronized (initLock) {
                boundMeshEditLifecycle = lifecycle;
                if (typed != null) typed.bindMeshEditCommandLifecycle(lifecycle);
                if (typedFileCommands != null) typedFileCommands.bindMeshEditCommandLifecycle(lifecycle);
            }
        }

        @Override
        public void close() {
            final VerifiedCommandCallSites currentCallSites;
            final VerifiedTypedEditorCommandOperations currentTyped;
            final VerifiedTypedEditorCommandOperations currentTypedFileCommands;
            synchronized (initLock) {
                closed = true;
                currentCallSites = callSites;
                callSites = null;
                currentTyped = typed;
                typed = null;
                currentTypedFileCommands = typedFileCommands;
                typedFileCommands = null;
                boundPsdLifecycleEvents = null;
                boundPsdModelIdentitySupplier = null;
                boundMeshEditLifecycle = null;
            }
            RuntimeException first = null;
            for (AutoCloseable resource :
                    new AutoCloseable[] {currentCallSites, currentTyped, currentTypedFileCommands}) {
                if (resource == null) continue;
                try {
                    resource.close();
                } catch (RuntimeException failure) {
                    if (first == null) first = failure;
                    else first.addSuppressed(failure);
                } catch (Exception checked) {
                    final RuntimeException wrapped =
                            new IllegalStateException("Failed closing command adapter", checked);
                    if (first == null) first = wrapped;
                    else first.addSuppressed(wrapped);
                }
            }
            if (first != null) throw first;
        }
    }
}
