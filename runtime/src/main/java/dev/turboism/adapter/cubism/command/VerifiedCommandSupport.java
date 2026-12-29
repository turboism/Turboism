package dev.turboism.adapter.cubism.command;

import dev.turboism.adapter.cubism.command.VerifiedTypedEditorCommandOperations.Aliases;
import dev.turboism.adapter.cubism.command.multikey.MultiKeyCommandHost;
import dev.turboism.core.reflect.HostClassCache;
import dev.turboism.core.runtime.work.FatalErrors;
import dev.turboism.mapping.verification.StaticSelector;
import dev.turboism.mapping.verification.VerifiedMemberResolver;
import dev.turboism.sdk.cubism.command.EditorCommandResult;
import dev.turboism.sdk.cubism.command.EditorParameterizedRequest;
import java.util.List;
import java.util.Objects;

/**
 * Shared low-level helpers for domain-scoped verified parameterized command executors:
 * pre-mutation selector verification, active modeling-context resolution, modeling edit
 * transactions, inspector refresh, and Undo rollback readback.
 */
final class VerifiedCommandSupport {

    private final VerifiedMemberResolver resolver;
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
        return resolver.invokeStatic(appInstanceAlias);
    }

    Object modelingDocument(final Object viewContext) {
        if (!resolver.isInstance(Aliases.CANVAS_MODELING_VIEW, viewContext)) {
            return null;
        }
        return resolver.invoke(Aliases.CANVAS_MODELING_DOC, viewContext);
    }

    boolean isCanvasEditing(final Object editMode) {
        return (Boolean) resolver.invoke(Aliases.CANVAS_IS_EDITING, editMode);
    }

    int undoPosition(final Object editMode) {
        final Object undoManager = resolver.invoke(Aliases.CANVAS_UNDO_MANAGER, editMode);
        return (Integer) resolver.invoke(Aliases.CANVAS_UNDO_POS, undoManager);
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
            resolver.invokeStatic(Aliases.CANVAS_END_EDIT_DEFAULT, editMode, false, null, 1, null);
        } catch (RuntimeException endFailure) {
            failure = endFailure;
        }
        try {
            final Object undoManager = resolver.invoke(Aliases.CANVAS_UNDO_MANAGER, editMode);
            final int posAfter = (Integer) resolver.invoke(Aliases.CANVAS_UNDO_POS, undoManager);
            if (posAfter > undoPosBefore) {
                resolver.invoke(Aliases.CANVAS_UNDO, undoManager);
            }
        } catch (RuntimeException undoFailure) {
            failure = failure == null ? undoFailure : failure;
        }
        final boolean posRestored;
        final boolean editingClosed;
        try {
            final Object undoManager = resolver.invoke(Aliases.CANVAS_UNDO_MANAGER, editMode);
            posRestored = (Integer) resolver.invoke(Aliases.CANVAS_UNDO_POS, undoManager) == undoPosBefore;
            editingClosed = !(Boolean) resolver.invoke(Aliases.CANVAS_IS_EDITING, editMode);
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
        return resolver.invoke(Aliases.CANVAS_BEGIN_EDIT, context.editMode(), undoLabel);
    }

    /** Closes the canvas-level undo group and marks the document modified. */
    void endCanvasEditAndMarkDirty(final ModelingContext context) {
        resolver.invokeStatic(Aliases.CANVAS_END_EDIT_DEFAULT, context.editMode(), false, null, 1, null);
        resolver.invoke(Aliases.CANVAS_MARK_DIRTY, context.document());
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
        final Object undo = resolver.construct(Aliases.CANVAS_SIMPLE_UNDO, undoLabel, copyableTarget, null);
        resolver.invoke(Aliases.CANVAS_GROUP_ADD, groupUndo, undo);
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
        return (Boolean) modelingCommandResolver.invoke(Aliases.MODELING_EDIT_MODE_IS_EDITING, editMode);
    }

    List<?> selectedObjects(final VerifiedMemberResolver modelingCommandResolver, final Object editMode) {
        final Object selector = modelingCommandResolver.invoke(Aliases.MODELING_SELECTOR, editMode);
        if (selector == null) {
            return List.of();
        }
        final Object selected = modelingCommandResolver.invoke(Aliases.MODELING_SELECTED_OBJECTS, selector);
        return selected instanceof List<?> list ? list : List.of();
    }

    void refreshModelingInspector(final VerifiedMemberResolver modelingCommandResolver) {
        refreshModelingInspector(modelingCommandResolver, appInstance());
    }

    void refreshModelingInspector(final VerifiedMemberResolver modelingCommandResolver, final Object app) {
        final Object updateManager = modelingCommandResolver.invoke(Aliases.MODELING_UPDATE_MANAGER, app);
        if (updateManager != null) {
            modelingCommandResolver.invokeStatic(Aliases.MODELING_UPDATE_INSPECTOR, updateManager, 0, 1, null);
        }
    }

    void endModelingEditAndRefresh(
            final VerifiedMemberResolver modelingCommandResolver, final Object editMode, final Object document) {
        modelingCommandResolver.invoke(Aliases.MODELING_EDIT_MODE_END_EDIT, editMode, false, null);
        resolver.invoke(Aliases.CANVAS_MARK_DIRTY, document);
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
            final Object groupUndo = modelingCommandResolver.invoke(
                    Aliases.MODELING_EDIT_MODE_BASE_BEGIN_EDIT, context.editMode(), undoLabel);
            if (!action.execute(context, List.of(), groupUndo)) {
                rollbackMeshEditorEdit(modelingCommandResolver, context.editMode(), undoPosBefore);
                return new EditorCommandResult(EditorCommandResult.Status.INVALID_STATE, commandId);
            }
            modelingCommandResolver.invoke(Aliases.MODELING_EDIT_MODE_BASE_END_EDIT, context.editMode(), false, null);
            resolver.invoke(Aliases.CANVAS_MARK_DIRTY, context.document());
            refreshModelingInspector(modelingCommandResolver);
            return new EditorCommandResult(EditorCommandResult.Status.EXECUTED, commandId);
        } catch (RuntimeException | Error failure) {
            // @containment-exempt: rollback and cleanup merge with fatal prioritized before rethrow
            throw runCleanupOrThrow(
                    failure, () -> rollbackMeshEditorEdit(modelingCommandResolver, context.editMode(), undoPosBefore));
        }
    }

    private int meshEditorUndoPosition(final VerifiedMemberResolver modelingCommandResolver, final Object editMode) {
        final Object undoManager =
                modelingCommandResolver.invoke(Aliases.MODELING_EDIT_MODE_MESH_EDITOR_UNDO_MANAGER, editMode);
        return (Integer) resolver.invoke(Aliases.CANVAS_UNDO_POS, undoManager);
    }

    private void rollbackMeshEditorEdit(
            final VerifiedMemberResolver modelingCommandResolver, final Object editMode, final int undoPosBefore) {
        Throwable failure = null;
        try {
            resolver.invokeStatic(Aliases.CANVAS_END_EDIT_DEFAULT, editMode, false, null, 1, null);
        } catch (RuntimeException endFailure) {
            failure = endFailure;
        }
        try {
            final Object undoManager =
                    modelingCommandResolver.invoke(Aliases.MODELING_EDIT_MODE_MESH_EDITOR_UNDO_MANAGER, editMode);
            final int posAfter = (Integer) resolver.invoke(Aliases.CANVAS_UNDO_POS, undoManager);
            if (posAfter > undoPosBefore) {
                resolver.invoke(Aliases.CANVAS_UNDO, undoManager);
            }
        } catch (RuntimeException undoFailure) {
            failure = failure == null ? undoFailure : failure;
        }
        final boolean posRestored;
        final boolean editingClosed;
        try {
            final Object undoManager =
                    modelingCommandResolver.invoke(Aliases.MODELING_EDIT_MODE_MESH_EDITOR_UNDO_MANAGER, editMode);
            posRestored = (Integer) resolver.invoke(Aliases.CANVAS_UNDO_POS, undoManager) == undoPosBefore;
            editingClosed = !(Boolean) resolver.invoke(Aliases.CANVAS_IS_EDITING, editMode);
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
        final Object viewContext = resolver.invoke(Aliases.CANVAS_CURRENT_VIEW_CONTEXT, appInstance());
        if (!resolver.isInstance(Aliases.CANVAS_MODELING_VIEW, viewContext)) {
            throw new VerifiedTypedEditorCommandOperations.InvalidState();
        }
        final Object document = resolver.invoke(Aliases.CANVAS_MODELING_DOC, viewContext);
        final Object editMode = resolver.invoke(Aliases.CANVAS_EDIT_MODE, document);
        if (!modelingCommandResolver.isInstance(Aliases.MODELING_EDIT_MODE_MESH_EDITOR_CLASS, editMode)) {
            throw new VerifiedTypedEditorCommandOperations.InvalidState();
        }
        final Object modelSource = resolver.invoke(Aliases.CANVAS_MODEL_SOURCE, document);
        final Object canvas = resolver.invoke(Aliases.CANVAS_CANVAS, modelSource);
        final Object model = resolver.invoke(Aliases.CANVAS_MODEL, viewContext);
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
            final Object groupUndo = modelingCommandResolver.invoke(
                    Aliases.MODELING_EDIT_MODE_BEGIN_EDIT, context.editMode(), undoLabel);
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
        final Object viewContext = resolver.invoke(Aliases.CANVAS_CURRENT_VIEW_CONTEXT, appInstance());
        if (!resolver.isInstance(Aliases.CANVAS_MODELING_VIEW, viewContext)) {
            throw new VerifiedTypedEditorCommandOperations.InvalidState();
        }
        final Object document = resolver.invoke(Aliases.CANVAS_MODELING_DOC, viewContext);
        final Object editMode = resolver.invoke(Aliases.CANVAS_EDIT_MODE, document);
        if (!resolver.isInstance(Aliases.CANVAS_EDIT_MODE_MAIN, editMode)) {
            throw new VerifiedTypedEditorCommandOperations.InvalidState();
        }
        final Object modelSource = resolver.invoke(Aliases.CANVAS_MODEL_SOURCE, document);
        final Object canvas = resolver.invoke(Aliases.CANVAS_CANVAS, modelSource);
        final Object model = resolver.invoke(Aliases.CANVAS_MODEL, viewContext);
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
}
