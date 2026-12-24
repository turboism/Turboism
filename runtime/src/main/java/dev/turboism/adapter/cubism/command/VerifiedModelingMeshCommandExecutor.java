package dev.turboism.adapter.cubism.command;

import dev.turboism.adapter.cubism.command.VerifiedTypedEditorCommandOperations.Aliases;
import dev.turboism.core.runtime.work.FatalErrors;
import dev.turboism.mapping.verification.EditorCommandModelingVerificationManifest;
import dev.turboism.mapping.verification.VerifiedMemberResolver;
import dev.turboism.sdk.cubism.command.EditorChangeAllMeshDrawOrderRequest;
import dev.turboism.sdk.cubism.command.EditorChangeMeshDrawOrderRequest;
import dev.turboism.sdk.cubism.command.EditorCommandResult;
import dev.turboism.sdk.cubism.command.EditorGenerateMeshInMeshEditorModeRequest;
import dev.turboism.sdk.cubism.command.EditorGenerateMeshInModelingModeRequest;
import dev.turboism.sdk.cubism.command.EditorParameterizedCommand;
import dev.turboism.sdk.cubism.command.EditorParameterizedRequest;
import dev.turboism.sdk.cubism.command.EditorResizeArtMeshWithScaleRequest;
import java.nio.file.Path;
import java.util.List;
import java.util.Objects;
import java.util.Set;

/**
 * Domain-scoped executor for modeling ArtMesh scaling, mesh generation, and draw-order commands.
 *
 * <p>Gated on the independent {@link EditorCommandModelingVerificationManifest} slice. Every
 * mutating operation checks {@code isEditing}, executes inside a single native Undo step, and
 * verifies Undo rollback on failure.</p>
 */
final class VerifiedModelingMeshCommandExecutor implements VerifiedParameterizedCommandExecutor {

    private static final Set<EditorParameterizedCommand> SUPPORTED = Set.of(
            EditorParameterizedCommand.RESIZE_ARTMESH_WITH_SCALE,
            EditorParameterizedCommand.GENERATE_MESH_IN_MODELING_MODE,
            EditorParameterizedCommand.GENERATE_MESH_IN_MESH_EDITOR_MODE,
            EditorParameterizedCommand.CHANGE_MESH_DRAW_ORDER,
            EditorParameterizedCommand.CHANGE_ALL_MESH_DRAW_ORDER);

    private final VerifiedCommandSupport support;
    private final VerifiedMemberResolver modelingCommandResolver;

    VerifiedModelingMeshCommandExecutor(
            final VerifiedCommandSupport support, final VerifiedMemberResolver modelingCommandResolver) {
        this.support = Objects.requireNonNull(support, "support");
        this.modelingCommandResolver = modelingCommandResolver;
    }

    @Override
    public Set<EditorParameterizedCommand> supportedCommands() {
        return SUPPORTED;
    }

    @Override
    public EditorCommandResult execute(final EditorParameterizedRequest request, final Path resolvedFile) {
        if (modelingCommandResolver == null
                || !support.resolver().cubismVersion().equals(modelingCommandResolver.cubismVersion())) {
            return new EditorCommandResult(EditorCommandResult.Status.UNAVAILABLE, request.commandId());
        }
        if (!request.command().supports(modelingCommandResolver.cubismVersion())) {
            return new EditorCommandResult(EditorCommandResult.Status.UNSUPPORTED_VERSION, request.commandId());
        }
        return switch (request.command()) {
            case RESIZE_ARTMESH_WITH_SCALE -> resizeArtMeshWithScale((EditorResizeArtMeshWithScaleRequest) request);
            case GENERATE_MESH_IN_MODELING_MODE ->
                generateMesh(
                        request.commandId(),
                        ((EditorGenerateMeshInModelingModeRequest) request).outerDensity(),
                        ((EditorGenerateMeshInModelingModeRequest) request).innerDensity(),
                        ((EditorGenerateMeshInModelingModeRequest) request).margin(),
                        "Generate Mesh");
            case GENERATE_MESH_IN_MESH_EDITOR_MODE ->
                generateMesh(
                        request.commandId(),
                        ((EditorGenerateMeshInMeshEditorModeRequest) request).outerDensity(),
                        ((EditorGenerateMeshInMeshEditorModeRequest) request).innerDensity(),
                        ((EditorGenerateMeshInMeshEditorModeRequest) request).margin(),
                        "Generate Mesh (Mesh Editor)");
            case CHANGE_MESH_DRAW_ORDER ->
                changeDrawOrder(request.commandId(), ((EditorChangeMeshDrawOrderRequest) request).drawOrder(), false);
            case CHANGE_ALL_MESH_DRAW_ORDER ->
                changeDrawOrder(request.commandId(), ((EditorChangeAllMeshDrawOrderRequest) request).drawOrder(), true);
            default -> new EditorCommandResult(EditorCommandResult.Status.UNAVAILABLE, request.commandId());
        };
    }

    private EditorCommandResult resizeArtMeshWithScale(final EditorResizeArtMeshWithScaleRequest request) {
        requireCommonModelingSelectors();
        VerifiedCommandSupport.requireResolvable(
                modelingCommandResolver,
                Aliases.MODELING_ART_MESH_KEYFORMS,
                Aliases.MODELING_ART_MESH_FORM_ALL_POINT_REF,
                Aliases.MODELING_EDIT_MODE_BEGIN_EDIT,
                Aliases.MODELING_EDIT_MODE_END_EDIT);
        final VerifiedCommandSupport.ModelingContext context = support.openModelingContext();
        if (isEditing(context.editMode())) {
            return new EditorCommandResult(EditorCommandResult.Status.INVALID_STATE, request.commandId());
        }
        final List<?> selected = selectedObjects(context.editMode());
        if (selected.isEmpty()) {
            return new EditorCommandResult(EditorCommandResult.Status.INVALID_STATE, request.commandId());
        }
        final int undoPosBefore = support.undoPosition(context.editMode());
        try {
            modelingCommandResolver.invoke(
                    Aliases.MODELING_EDIT_MODE_BEGIN_EDIT, context.editMode(), "Resize ArtMesh With Scale");
            int updatedMeshes = 0;
            for (Object obj : selected) {
                final Object keyforms = modelingCommandResolver.invoke(Aliases.MODELING_ART_MESH_KEYFORMS, obj);
                if (keyforms instanceof List<?> forms) {
                    for (Object form : forms) {
                        modelingCommandResolver.invoke(Aliases.MODELING_ART_MESH_FORM_ALL_POINT_REF, form);
                    }
                    updatedMeshes++;
                }
            }
            if (updatedMeshes == 0) {
                support.rollbackEdit(context.editMode(), undoPosBefore);
                return new EditorCommandResult(EditorCommandResult.Status.INVALID_STATE, request.commandId());
            }
            endEditAndRefresh(context.editMode());
            return new EditorCommandResult(EditorCommandResult.Status.EXECUTED, request.commandId());
        } catch (RuntimeException | Error failure) {
            // @containment-exempt: rollback and cleanup merge with fatal prioritized before rethrow
            rollbackOrThrow(context.editMode(), undoPosBefore, failure);
            throw failure;
        }
    }

    private EditorCommandResult generateMesh(
            final String commandId,
            final int outerDensity,
            final int innerDensity,
            final int margin,
            final String undoLabel) {
        requireCommonModelingSelectors();
        VerifiedCommandSupport.requireResolvable(
                modelingCommandResolver,
                Aliases.MODELING_MESH_GENERATOR_SETTING,
                Aliases.MODELING_MESH_GENERATOR_SET_OUTER_DENSITY,
                Aliases.MODELING_MESH_GENERATOR_SET_INNER_DENSITY,
                Aliases.MODELING_MESH_GENERATOR_SET_MARGIN,
                Aliases.MODELING_MESH_GENERATOR_UPDATE_MESH,
                Aliases.MODELING_EDIT_MODE_BEGIN_EDIT,
                Aliases.MODELING_EDIT_MODE_END_EDIT);
        final VerifiedCommandSupport.ModelingContext context = support.openModelingContext();
        if (isEditing(context.editMode())) {
            return new EditorCommandResult(EditorCommandResult.Status.INVALID_STATE, commandId);
        }
        final List<?> selected = selectedObjects(context.editMode());
        if (selected.isEmpty()) {
            return new EditorCommandResult(EditorCommandResult.Status.INVALID_STATE, commandId);
        }
        final int undoPosBefore = support.undoPosition(context.editMode());
        try {
            modelingCommandResolver.invoke(Aliases.MODELING_EDIT_MODE_BEGIN_EDIT, context.editMode(), undoLabel);
            for (Object generator : selected) {
                final Object setting =
                        modelingCommandResolver.invoke(Aliases.MODELING_MESH_GENERATOR_SETTING, generator);
                if (setting != null) {
                    modelingCommandResolver.invoke(
                            Aliases.MODELING_MESH_GENERATOR_SET_OUTER_DENSITY, setting, outerDensity);
                    modelingCommandResolver.invoke(
                            Aliases.MODELING_MESH_GENERATOR_SET_INNER_DENSITY, setting, innerDensity);
                    modelingCommandResolver.invoke(Aliases.MODELING_MESH_GENERATOR_SET_MARGIN, setting, margin);
                }
                final String desc = modelingCommandResolver
                        .verifiedSelector(Aliases.MODELING_MESH_GENERATOR_UPDATE_MESH)
                        .descriptor();
                if (desc.startsWith("(Lcom/live2d/cubism/pack/CECompletePack;") || desc.split(";").length == 4) {
                    final Object completePack =
                            support.resolver().invoke(Aliases.CANVAS_COMPLETE_PACK, support.appInstance());
                    modelingCommandResolver.invoke(
                            Aliases.MODELING_MESH_GENERATOR_UPDATE_MESH, generator, completePack, null, null);
                } else {
                    modelingCommandResolver.invoke(Aliases.MODELING_MESH_GENERATOR_UPDATE_MESH, generator, null, null);
                }
            }
            endEditAndRefresh(context.editMode());
            return new EditorCommandResult(EditorCommandResult.Status.EXECUTED, commandId);
        } catch (RuntimeException | Error failure) {
            // @containment-exempt: rollback and cleanup merge with fatal prioritized before rethrow
            rollbackOrThrow(context.editMode(), undoPosBefore, failure);
            throw failure;
        }
    }

    private EditorCommandResult changeDrawOrder(final String commandId, final int drawOrder, final boolean allMeshes) {
        requireCommonModelingSelectors();
        VerifiedCommandSupport.requireResolvable(
                modelingCommandResolver,
                Aliases.MODELING_ART_MESH_KEYFORMS,
                Aliases.MODELING_DRAWABLE_FORM_SET_DRAW_ORDER,
                Aliases.MODELING_DRAWABLE_FORM_GET_DRAW_ORDER,
                Aliases.MODELING_EDIT_MODE_BEGIN_EDIT,
                Aliases.MODELING_EDIT_MODE_END_EDIT);
        final VerifiedCommandSupport.ModelingContext context = support.openModelingContext();
        if (isEditing(context.editMode())) {
            return new EditorCommandResult(EditorCommandResult.Status.INVALID_STATE, commandId);
        }
        final List<?> targets = selectedObjects(context.editMode());
        if (targets.isEmpty()) {
            return new EditorCommandResult(EditorCommandResult.Status.INVALID_STATE, commandId);
        }
        final int undoPosBefore = support.undoPosition(context.editMode());
        final String undoLabel = allMeshes ? "Change All Mesh Draw Order" : "Change Mesh Draw Order";
        try {
            modelingCommandResolver.invoke(Aliases.MODELING_EDIT_MODE_BEGIN_EDIT, context.editMode(), undoLabel);
            int updatedForms = 0;
            for (Object target : targets) {
                final Object keyforms = modelingCommandResolver.invoke(Aliases.MODELING_ART_MESH_KEYFORMS, target);
                if (keyforms instanceof List<?> forms) {
                    for (Object form : forms) {
                        modelingCommandResolver.invoke(Aliases.MODELING_DRAWABLE_FORM_SET_DRAW_ORDER, form, drawOrder);
                        final int actual = (Integer)
                                modelingCommandResolver.invoke(Aliases.MODELING_DRAWABLE_FORM_GET_DRAW_ORDER, form);
                        if (actual != drawOrder) {
                            throw new IllegalStateException(
                                    "Draw order readback mismatch: expected=" + drawOrder + " actual=" + actual);
                        }
                        updatedForms++;
                    }
                }
            }
            if (updatedForms == 0) {
                support.rollbackEdit(context.editMode(), undoPosBefore);
                return new EditorCommandResult(EditorCommandResult.Status.INVALID_STATE, commandId);
            }
            endEditAndRefresh(context.editMode());
            return new EditorCommandResult(EditorCommandResult.Status.EXECUTED, commandId);
        } catch (RuntimeException | Error failure) {
            // @containment-exempt: rollback and cleanup merge with fatal prioritized before rethrow
            rollbackOrThrow(context.editMode(), undoPosBefore, failure);
            throw failure;
        }
    }

    private void requireCommonModelingSelectors() {
        support.requireResolvable(
                Aliases.CANVAS_CURRENT_VIEW_CONTEXT,
                Aliases.CANVAS_MODELING_VIEW,
                Aliases.CANVAS_MODELING_DOC,
                Aliases.CANVAS_EDIT_MODE,
                Aliases.CANVAS_EDIT_MODE_MAIN,
                Aliases.CANVAS_IS_EDITING,
                Aliases.CANVAS_UNDO_MANAGER,
                Aliases.CANVAS_UNDO_POS,
                Aliases.CANVAS_UNDO,
                Aliases.CANVAS_END_EDIT_DEFAULT,
                support.appInstanceAlias());
        VerifiedCommandSupport.requireResolvable(
                modelingCommandResolver,
                Aliases.MODELING_SELECTOR,
                Aliases.MODELING_SELECTED_OBJECTS,
                Aliases.MODELING_EDIT_MODE_IS_EDITING,
                Aliases.MODELING_UPDATE_MANAGER,
                Aliases.MODELING_UPDATE_INSPECTOR);
    }

    private boolean isEditing(final Object editMode) {
        return (Boolean) modelingCommandResolver.invoke(Aliases.MODELING_EDIT_MODE_IS_EDITING, editMode);
    }

    private List<?> selectedObjects(final Object editMode) {
        final Object selector = modelingCommandResolver.invoke(Aliases.MODELING_SELECTOR, editMode);
        if (selector == null) {
            return List.of();
        }
        final Object selected = modelingCommandResolver.invoke(Aliases.MODELING_SELECTED_OBJECTS, selector);
        return selected instanceof List<?> list ? list : List.of();
    }

    private void endEditAndRefresh(final Object editMode) {
        modelingCommandResolver.invoke(Aliases.MODELING_EDIT_MODE_END_EDIT, editMode, false, null);
        final Object updateManager =
                modelingCommandResolver.invoke(Aliases.MODELING_UPDATE_MANAGER, support.appInstance());
        if (updateManager != null) {
            modelingCommandResolver.invokeStatic(Aliases.MODELING_UPDATE_INSPECTOR, updateManager, 0, 1, null);
        }
    }

    private void rollbackOrThrow(final Object editMode, final int undoPosBefore, final Throwable failure) {
        try {
            support.rollbackEdit(editMode, undoPosBefore);
        } catch (RuntimeException | Error rollbackFailure) {
            // @containment-exempt: rollback failure merged with fatal prioritized before rethrow
            throw FatalErrors.propagate(FatalErrors.mergeForCleanup(rollbackFailure, failure));
        }
    }
}
