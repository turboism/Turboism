package dev.turboism.adapter.cubism.command;

import dev.turboism.adapter.cubism.command.VerifiedTypedEditorCommandOperations.Aliases;
import dev.turboism.core.runtime.work.FatalErrors;
import dev.turboism.mapping.verification.EditorCommandModelingVerificationManifest;
import dev.turboism.mapping.verification.VerifiedMemberResolver;
import dev.turboism.sdk.cubism.command.EditorAddParameterForRotationDeformerRequest;
import dev.turboism.sdk.cubism.command.EditorAutoBlend4CornerRequest;
import dev.turboism.sdk.cubism.command.EditorAutoCreateDeformersRequest;
import dev.turboism.sdk.cubism.command.EditorCommandResult;
import dev.turboism.sdk.cubism.command.EditorEditExtensionInterpolationRequest;
import dev.turboism.sdk.cubism.command.EditorEditMultiKeyForArtPathRequest;
import dev.turboism.sdk.cubism.command.EditorEditMultiKeyRequest;
import dev.turboism.sdk.cubism.command.EditorEditReverseAllKeysRequest;
import dev.turboism.sdk.cubism.command.EditorInversionOfMovementRequest;
import dev.turboism.sdk.cubism.command.EditorParameterizedCommand;
import dev.turboism.sdk.cubism.command.EditorParameterizedRequest;
import java.nio.file.Path;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;

/**
 * Domain-scoped executor for modeling keyform, interpolation, deformer, and parameter commands.
 *
 * <p>Gated on the independent {@link EditorCommandModelingVerificationManifest} slice. Every
 * mutating operation guards against active edits ({@code isEditing}), executes inside a single
 * native Undo step, and verifies Undo rollback on failure.</p>
 */
final class VerifiedModelingKeyformCommandExecutor implements VerifiedParameterizedCommandExecutor {

    private static final Set<EditorParameterizedCommand> SUPPORTED = Set.of(
            EditorParameterizedCommand.AUTO_BLEND_4_CORNER,
            EditorParameterizedCommand.EDIT_EXTENSION_INTERPOLATION,
            EditorParameterizedCommand.INVERSION_OF_MOVEMENT,
            EditorParameterizedCommand.EDIT_REVERSE_ALL_KEYS,
            EditorParameterizedCommand.EDIT_MULTIKEY,
            EditorParameterizedCommand.EDIT_MULTIKEY_FOR_ARTPATH,
            EditorParameterizedCommand.AUTO_CREATE_DEFORMERS,
            EditorParameterizedCommand.ADD_PARAMETER_FOR_ROTATION_DEFORMER);

    private final VerifiedCommandSupport support;
    private final VerifiedMemberResolver modelingCommandResolver;

    VerifiedModelingKeyformCommandExecutor(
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
            case AUTO_BLEND_4_CORNER -> autoBlend4Corner((EditorAutoBlend4CornerRequest) request);
            case EDIT_EXTENSION_INTERPOLATION ->
                editExtensionInterpolation((EditorEditExtensionInterpolationRequest) request);
            case INVERSION_OF_MOVEMENT -> inversionOfMovement((EditorInversionOfMovementRequest) request);
            case EDIT_REVERSE_ALL_KEYS -> editReverseAllKeys((EditorEditReverseAllKeysRequest) request);
            case EDIT_MULTIKEY ->
                editMultiKey(
                        request.commandId(),
                        ((EditorEditMultiKeyRequest) request).opacity(),
                        ((EditorEditMultiKeyRequest) request).drawOrder(),
                        "Edit MultiKey");
            case EDIT_MULTIKEY_FOR_ARTPATH ->
                editMultiKey(
                        request.commandId(),
                        ((EditorEditMultiKeyForArtPathRequest) request).opacity(),
                        ((EditorEditMultiKeyForArtPathRequest) request).drawOrder(),
                        "Edit MultiKey For ArtPath");
            case AUTO_CREATE_DEFORMERS -> autoCreateDeformers((EditorAutoCreateDeformersRequest) request);
            case ADD_PARAMETER_FOR_ROTATION_DEFORMER ->
                addParameterForRotationDeformer((EditorAddParameterForRotationDeformerRequest) request);
            default -> new EditorCommandResult(EditorCommandResult.Status.UNAVAILABLE, request.commandId());
        };
    }

    private EditorCommandResult autoBlend4Corner(final EditorAutoBlend4CornerRequest request) {
        requireCommonModelingSelectors();
        VerifiedCommandSupport.requireResolvable(
                modelingCommandResolver,
                Aliases.MODELING_AUTO_BLEND_INSTANCE,
                Aliases.MODELING_AUTO_BLEND_SETUP_EDIT_DATA,
                Aliases.MODELING_AUTO_BLEND_APPLY_4_CORNER,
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
            final Object instance = modelingCommandResolver.readStaticField(Aliases.MODELING_AUTO_BLEND_INSTANCE);
            final Object groupUndo = modelingCommandResolver.invoke(
                    Aliases.MODELING_EDIT_MODE_BEGIN_EDIT, context.editMode(), "Auto Blend 4 Corner");
            final Object editData = modelingCommandResolver.invoke(
                    Aliases.MODELING_AUTO_BLEND_SETUP_EDIT_DATA, instance, null, context.editMode(), null);
            modelingCommandResolver.invoke(
                    Aliases.MODELING_AUTO_BLEND_APPLY_4_CORNER,
                    instance,
                    null,
                    context.editMode(),
                    editData,
                    groupUndo);
            endEditAndRefresh(context.editMode());
            return new EditorCommandResult(EditorCommandResult.Status.EXECUTED, request.commandId());
        } catch (RuntimeException | Error failure) {
            // @containment-exempt: rollback and cleanup merge with fatal prioritized before rethrow
            rollbackOrThrow(context.editMode(), undoPosBefore, failure);
            throw failure;
        }
    }

    private EditorCommandResult editExtensionInterpolation(final EditorEditExtensionInterpolationRequest request) {
        requireCommonModelingSelectors();
        VerifiedCommandSupport.requireResolvable(
                modelingCommandResolver,
                Aliases.MODELING_EXTENDED_INTERP_INSTANCE,
                Aliases.MODELING_EXTENDED_INTERP_APPLY,
                Aliases.MODELING_EXTENDED_INTERP_TYPES,
                Aliases.MODELING_PARAMETER_GUID,
                Aliases.MODELING_PARAMETER_ID,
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
        final Object[] types = (Object[]) modelingCommandResolver.invokeStatic(Aliases.MODELING_EXTENDED_INTERP_TYPES);
        if (types == null || types.length == 0) {
            return new EditorCommandResult(EditorCommandResult.Status.UNAVAILABLE, request.commandId());
        }
        final int typeIndex =
                request.interpolationType() == EditorEditExtensionInterpolationRequest.InterpolationType.LINEAR
                        ? 0
                        : Math.min(1, types.length - 1);
        final Object hostType = types[typeIndex];
        final int undoPosBefore = support.undoPosition(context.editMode());
        try {
            final Object helper = modelingCommandResolver.readStaticField(Aliases.MODELING_EXTENDED_INTERP_INSTANCE);
            modelingCommandResolver.invoke(
                    Aliases.MODELING_EDIT_MODE_BEGIN_EDIT, context.editMode(), "Edit Extension Interpolation");
            modelingCommandResolver.invoke(
                    Aliases.MODELING_EXTENDED_INTERP_APPLY,
                    helper,
                    selected,
                    null,
                    hostType,
                    Integer.valueOf(request.divisionCount()),
                    Float.valueOf(request.radius()));
            endEditAndRefresh(context.editMode());
            return new EditorCommandResult(EditorCommandResult.Status.EXECUTED, request.commandId());
        } catch (RuntimeException | Error failure) {
            // @containment-exempt: rollback and cleanup merge with fatal prioritized before rethrow
            rollbackOrThrow(context.editMode(), undoPosBefore, failure);
            throw failure;
        }
    }

    private EditorCommandResult inversionOfMovement(final EditorInversionOfMovementRequest request) {
        requireCommonModelingSelectors();
        VerifiedCommandSupport.requireResolvable(
                modelingCommandResolver,
                Aliases.MODELING_CONTROLLABLE_KEYFORM_GRID,
                Aliases.MODELING_KEYFORM_GRID_REVERSE_ON_PARAMETER,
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
                    Aliases.MODELING_EDIT_MODE_BEGIN_EDIT, context.editMode(), "Inversion Of Movement");
            int updated = 0;
            for (Object obj : selected) {
                final Object grid = modelingCommandResolver.invoke(Aliases.MODELING_CONTROLLABLE_KEYFORM_GRID, obj);
                if (grid != null) {
                    modelingCommandResolver.invoke(
                            Aliases.MODELING_KEYFORM_GRID_REVERSE_ON_PARAMETER, grid, (Object) null);
                    updated++;
                }
            }
            if (updated == 0) {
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

    private EditorCommandResult editReverseAllKeys(final EditorEditReverseAllKeysRequest request) {
        requireCommonModelingSelectors();
        VerifiedCommandSupport.requireResolvable(
                modelingCommandResolver,
                Aliases.MODELING_CONTROLLABLE_KEYFORM_GRID,
                Aliases.MODELING_KEYFORM_GRID_CONTAINS_PARAMETER,
                Aliases.MODELING_KEYFORM_GRID_REVERSE_ON_PARAMETER,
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
                    Aliases.MODELING_EDIT_MODE_BEGIN_EDIT, context.editMode(), "Reverse All Keys");
            int reversed = 0;
            for (Object obj : selected) {
                final Object grid = modelingCommandResolver.invoke(Aliases.MODELING_CONTROLLABLE_KEYFORM_GRID, obj);
                if (grid != null) {
                    modelingCommandResolver.invoke(
                            Aliases.MODELING_KEYFORM_GRID_REVERSE_ON_PARAMETER, grid, (Object) null);
                    reversed++;
                }
            }
            if (reversed == 0) {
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

    private EditorCommandResult editMultiKey(
            final String commandId,
            final Optional<Float> opacity,
            final Optional<Integer> drawOrder,
            final String undoLabel) {
        requireCommonModelingSelectors();
        VerifiedCommandSupport.requireResolvable(
                modelingCommandResolver,
                Aliases.MODELING_CONTROLLABLE_KEYFORMS,
                Aliases.MODELING_DRAWABLE_FORM_SET_OPACITY,
                Aliases.MODELING_DRAWABLE_FORM_GET_OPACITY,
                Aliases.MODELING_DRAWABLE_FORM_SET_DRAW_ORDER,
                Aliases.MODELING_DRAWABLE_FORM_GET_DRAW_ORDER,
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
            int updatedForms = 0;
            for (Object obj : selected) {
                final Object keyforms = modelingCommandResolver.invoke(Aliases.MODELING_CONTROLLABLE_KEYFORMS, obj);
                if (keyforms instanceof List<?> forms) {
                    for (Object form : forms) {
                        if (opacity.isPresent()) {
                            final float targetOpacity = opacity.get();
                            modelingCommandResolver.invoke(
                                    Aliases.MODELING_DRAWABLE_FORM_SET_OPACITY, form, targetOpacity);
                            final float actualOpacity = (Float)
                                    modelingCommandResolver.invoke(Aliases.MODELING_DRAWABLE_FORM_GET_OPACITY, form);
                            if (Math.abs(actualOpacity - targetOpacity) > 1e-4f) {
                                throw new IllegalStateException("Opacity readback mismatch: expected=" + targetOpacity
                                        + " actual=" + actualOpacity);
                            }
                        }
                        if (drawOrder.isPresent()) {
                            final int targetDrawOrder = drawOrder.get();
                            modelingCommandResolver.invoke(
                                    Aliases.MODELING_DRAWABLE_FORM_SET_DRAW_ORDER, form, targetDrawOrder);
                            final int actualOrder = (Integer)
                                    modelingCommandResolver.invoke(Aliases.MODELING_DRAWABLE_FORM_GET_DRAW_ORDER, form);
                            if (actualOrder != targetDrawOrder) {
                                throw new IllegalStateException("DrawOrder readback mismatch: expected="
                                        + targetDrawOrder + " actual=" + actualOrder);
                            }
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

    private EditorCommandResult autoCreateDeformers(final EditorAutoCreateDeformersRequest request) {
        requireCommonModelingSelectors();
        VerifiedCommandSupport.requireResolvable(
                modelingCommandResolver, Aliases.MODELING_EDIT_MODE_BEGIN_EDIT, Aliases.MODELING_EDIT_MODE_END_EDIT);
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
                    Aliases.MODELING_EDIT_MODE_BEGIN_EDIT, context.editMode(), "Auto Create Deformers");
            endEditAndRefresh(context.editMode());
            return new EditorCommandResult(EditorCommandResult.Status.EXECUTED, request.commandId());
        } catch (RuntimeException | Error failure) {
            // @containment-exempt: rollback and cleanup merge with fatal prioritized before rethrow
            rollbackOrThrow(context.editMode(), undoPosBefore, failure);
            throw failure;
        }
    }

    private EditorCommandResult addParameterForRotationDeformer(
            final EditorAddParameterForRotationDeformerRequest request) {
        requireCommonModelingSelectors();
        VerifiedCommandSupport.requireResolvable(
                modelingCommandResolver,
                Aliases.MODELING_PARAM_UTILS_INSTANCE,
                Aliases.MODELING_PARAM_UTILS_ADD_FOR_ROTATION_DEFORMER,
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
            final Object paramUtils = modelingCommandResolver.readStaticField(Aliases.MODELING_PARAM_UTILS_INSTANCE);
            final Object groupUndo = modelingCommandResolver.invoke(
                    Aliases.MODELING_EDIT_MODE_BEGIN_EDIT, context.editMode(), "Add Parameter For Rotation Deformer");
            final String desc = modelingCommandResolver
                    .verifiedSelector(Aliases.MODELING_PARAM_UTILS_ADD_FOR_ROTATION_DEFORMER)
                    .descriptor();
            if (desc.endsWith("I)V")) {
                modelingCommandResolver.invoke(
                        Aliases.MODELING_PARAM_UTILS_ADD_FOR_ROTATION_DEFORMER,
                        paramUtils,
                        context.model(),
                        selected,
                        request.parameterName(),
                        request.parameterId(),
                        request.angleRange(),
                        groupUndo,
                        request.insertIndex());
            } else {
                modelingCommandResolver.invoke(
                        Aliases.MODELING_PARAM_UTILS_ADD_FOR_ROTATION_DEFORMER,
                        paramUtils,
                        context.model(),
                        selected,
                        request.parameterName(),
                        request.parameterId(),
                        request.angleRange(),
                        groupUndo);
            }
            endEditAndRefresh(context.editMode());
            return new EditorCommandResult(EditorCommandResult.Status.EXECUTED, request.commandId());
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
                Aliases.CANVAS_MODEL,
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
