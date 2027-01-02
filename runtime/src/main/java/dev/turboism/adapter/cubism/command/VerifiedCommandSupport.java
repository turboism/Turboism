package dev.turboism.adapter.cubism.command;

import dev.turboism.adapter.cubism.command.VerifiedTypedEditorCommandOperations.Aliases;
import dev.turboism.adapter.cubism.command.fade.GeneratedFadeCommandCallSites;
import dev.turboism.adapter.cubism.command.multikey.MultiKeyCommandHost;
import dev.turboism.core.reflect.HostClassCache;
import dev.turboism.core.runtime.work.FatalErrors;
import dev.turboism.mapping.verification.contract.StaticSelector;
import dev.turboism.mapping.verification.resolver.VerifiedClassCheck;
import dev.turboism.mapping.verification.resolver.VerifiedMemberResolver;
import dev.turboism.mapping.verification.resolver.VerifiedMethodCallSite;
import dev.turboism.sdk.cubism.command.EditorCommandResult;
import dev.turboism.sdk.cubism.command.EditorParameterizedRequest;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

/**
 * Shared low-level helpers for domain-scoped verified parameterized command executors:
 * pre-mutation selector verification, active modeling-context resolution, modeling edit
 * transactions, inspector refresh, and Undo rollback readback.
 */
final class VerifiedCommandSupport implements AutoCloseable {

    private final VerifiedMemberResolver resolver;
    private final java.util.IdentityHashMap<VerifiedMemberResolver, GeneratedCommandCallSites> callSitesByResolver =
            new java.util.IdentityHashMap<>();
    private final java.util.IdentityHashMap<VerifiedMemberResolver, GeneratedFadeCommandCallSites>
            fadeCallSitesByResolver = new java.util.IdentityHashMap<>();
    private final java.util.IdentityHashMap<VerifiedMemberResolver, GeneratedCommandKeyformCallSites>
            keyformCallSitesByResolver = new java.util.IdentityHashMap<>();
    private final java.util.IdentityHashMap<VerifiedMemberResolver, GeneratedCommandDomainCallSites>
            domainCallSitesByResolver = new java.util.IdentityHashMap<>();
    private final java.util.IdentityHashMap<VerifiedMemberResolver, GeneratedCommandExtendedCallSites>
            extendedCallSitesByResolver = new java.util.IdentityHashMap<>();
    private final java.util.List<AutoCloseable> ownedCloseables = new java.util.ArrayList<>();
    private final String appInstanceAlias;
    private final ActiveSceneContextResolver sceneContext;
    private volatile VerifiedClassCheck formAnimationViewClass;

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
        return CommandAppInstanceRouting.invokeAppInstance(callSites(resolver), resolver, appInstanceAlias);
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
     * before mutating {@code copyableTarget} and returns the admitted undoable for optional listener wiring.
     * Fails closed when {@code groupUndo} or {@code copyableTarget} is absent.
     */
    Object admitSimpleUndo(final Object groupUndo, final String undoLabel, final Object copyableTarget) {
        if (groupUndo == null) {
            throw new IllegalStateException("Active GroupUndo is required before mutating " + undoLabel);
        }
        if (copyableTarget == null) {
            throw new IllegalStateException("Undo target must not be null for " + undoLabel);
        }
        final Object undo = callSites(resolver).newCanvasSimpleUndo().construct(undoLabel, copyableTarget, null);
        callSites(resolver).canvasGroupAdd().invoke(groupUndo, undo);
        return undo;
    }

    /**
     * Admits a pre-constructed native {@code ACUndoable} (such as {@code Undo_atlasUpdate}) into
     * {@code groupUndo}.
     */
    void admitUndoable(final Object groupUndo, final String undoLabel, final Object undoable) {
        if (groupUndo == null) {
            throw new IllegalStateException("Active GroupUndo is required before admitting " + undoLabel);
        }
        if (undoable == null) {
            throw new IllegalStateException("Undoable must not be null for " + undoLabel);
        }
        callSites(resolver).canvasGroupAdd().invoke(groupUndo, undoable);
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
                Aliases.CANVAS_FORM_ANIMATION_VIEW,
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

    Object findParameter(final VerifiedMemberResolver owner, final Object modelSource, final String parameterId) {
        if (modelSource == null || parameterId == null) {
            return null;
        }
        final GeneratedCommandKeyformCallSites sites = keyformCallSites(owner);
        final Object rawParameters = sites.modelingModelSourceAllParameters().invoke(modelSource);
        if (!(rawParameters instanceof List<?> parameters)) {
            return null;
        }
        for (Object parameter : parameters) {
            if (parameter == null) {
                continue;
            }
            final Object idObj = sites.modelingParameterId().invoke(parameter);
            if (idObj == null) {
                continue;
            }
            final Object idString = sites.modelingIdString().invoke(idObj);
            if (parameterId.equals(idString)) {
                return parameter;
            }
        }
        return null;
    }

    boolean applyModelingReflection(
            final VerifiedMemberResolver modelingCommandResolver,
            final ModelingContext context,
            final List<?> selected,
            final Object groupUndo,
            final boolean reflectH,
            final boolean reflectV,
            final ModelingReflectionSettingCustomizer customizer) {
        final GeneratedCommandKeyformCallSites bundle = keyformCallSites(modelingCommandResolver);
        final VerifiedMethodCallSite controllableGuid = bundle.modelingControllableGuid();
        final List<Object> targetGuids = new ArrayList<>(selected.size());
        for (Object obj : selected) {
            if (obj == null) {
                continue;
            }
            final Object guid = controllableGuid.invoke(obj);
            if (guid != null) {
                targetGuids.add(guid);
            }
        }
        if (targetGuids.isEmpty()) {
            return false;
        }
        final Object reflectData = bundle.modelingReflectionReflectDataCtor().construct(context.model());
        final Object setting = bundle.modelingReflectionSettingCtor().construct(context.editMode());
        final Object mainSetting = bundle.modelingReflectionSettingMainSetting().invoke(setting);
        if (mainSetting == null) {
            return false;
        }
        bundle.modelingReflectionMainSettingSetReflectH().invoke(mainSetting, reflectH);
        bundle.modelingReflectionMainSettingSetReflectV().invoke(mainSetting, reflectV);
        if (customizer != null && !customizer.customize(bundle, setting, mainSetting)) {
            return false;
        }
        final Object reflection = bundle.modelingReflectionInstance().readStatic();
        bundle.modelingReflectionApply().invoke(reflection, reflectData, setting, targetGuids, groupUndo);
        return true;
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
                case FIELD -> owner.verifyField(alias);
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
        return openModelingContext(false);
    }

    ModelingContext openModelingContextAllowingFormAnimationView() {
        return openModelingContext(true);
    }

    private ModelingContext openModelingContext(final boolean allowFormAnimationView) {
        final Object viewContext =
                callSites(resolver).canvasCurrentViewContext().invoke(appInstance());
        if (!callSites(resolver).canvasModelingViewClass().isInstance(viewContext)) {
            throw new VerifiedTypedEditorCommandOperations.InvalidState();
        }
        if (!allowFormAnimationView && formAnimationViewClass().isInstance(viewContext)) {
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

    private VerifiedClassCheck formAnimationViewClass() {
        VerifiedClassCheck check = formAnimationViewClass;
        if (check == null) {
            check = resolver.bindClass(Aliases.CANVAS_FORM_ANIMATION_VIEW);
            formAnimationViewClass = check;
        }
        return check;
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

    @FunctionalInterface
    interface ModelingReflectionSettingCustomizer {
        boolean customize(GeneratedCommandKeyformCallSites bundle, Object setting, Object mainSetting);
    }

    record ModelingContext(
            Object viewContext, Object document, Object editMode, Object modelSource, Object canvas, Object model) {}

    synchronized GeneratedCommandCallSites callSites(final VerifiedMemberResolver targetResolver) {
        return callSitesByResolver.computeIfAbsent(
                Objects.requireNonNull(targetResolver, "resolver"), r -> GeneratedCommandCallSites.bind(r));
    }

    synchronized GeneratedFadeCommandCallSites fadeCallSites(final VerifiedMemberResolver targetResolver) {
        return fadeCallSitesByResolver.computeIfAbsent(
                Objects.requireNonNull(targetResolver, "resolver"), GeneratedFadeCommandCallSites::bind);
    }

    synchronized GeneratedCommandKeyformCallSites keyformCallSites(final VerifiedMemberResolver targetResolver) {
        return keyformCallSitesByResolver.computeIfAbsent(
                Objects.requireNonNull(targetResolver, "resolver"), GeneratedCommandKeyformCallSites::bind);
    }

    synchronized GeneratedCommandDomainCallSites domainCallSites(final VerifiedMemberResolver targetResolver) {
        return domainCallSitesByResolver.computeIfAbsent(
                Objects.requireNonNull(targetResolver, "resolver"), GeneratedCommandDomainCallSites::bind);
    }

    synchronized GeneratedCommandExtendedCallSites extendedCallSites(final VerifiedMemberResolver targetResolver) {
        return extendedCallSitesByResolver.computeIfAbsent(
                Objects.requireNonNull(targetResolver, "resolver"), GeneratedCommandExtendedCallSites::bind);
    }

    synchronized void registerCloseable(final AutoCloseable closeable) {
        ownedCloseables.add(Objects.requireNonNull(closeable, "closeable"));
    }

    @Override
    public synchronized void close() {
        RuntimeException first = null;
        for (int i = ownedCloseables.size() - 1; i >= 0; i--) {
            try {
                ownedCloseables.get(i).close();
            } catch (Exception failure) {
                final RuntimeException wrapped = failure instanceof RuntimeException re
                        ? re
                        : new IllegalStateException("Failed closing owned command resource", failure);
                if (first == null) {
                    first = wrapped;
                } else {
                    first.addSuppressed(wrapped);
                }
            }
        }
        ownedCloseables.clear();
        for (final GeneratedCommandExtendedCallSites sites : extendedCallSitesByResolver.values()) {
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
        extendedCallSitesByResolver.clear();
        for (final GeneratedCommandDomainCallSites sites : domainCallSitesByResolver.values()) {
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
        domainCallSitesByResolver.clear();
        for (final GeneratedCommandKeyformCallSites sites : keyformCallSitesByResolver.values()) {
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
        keyformCallSitesByResolver.clear();
        for (final GeneratedCommandCallSites sites : callSitesByResolver.values()) {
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
        for (final GeneratedFadeCommandCallSites sites : fadeCallSitesByResolver.values()) {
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
        fadeCallSitesByResolver.clear();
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
            public void addToCanvasGroupUndo(final Object groupUndo, final Object undoEntry) {
                VerifiedCommandSupport.this
                        .callSites(resolver())
                        .canvasGroupAdd()
                        .invoke(groupUndo, undoEntry);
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
