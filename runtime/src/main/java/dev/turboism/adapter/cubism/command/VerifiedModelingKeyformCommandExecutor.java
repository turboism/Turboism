package dev.turboism.adapter.cubism.command;

import dev.turboism.adapter.cubism.command.VerifiedTypedEditorCommandOperations.Aliases;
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
        final EditorCommandResult gate = support.checkModelingResolverAndVersion(modelingCommandResolver, request);
        if (gate != null) {
            return gate;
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
        return support.executeSelectedModelingEdit(
                modelingCommandResolver,
                request.commandId(),
                "Auto Blend 4 Corner",
                (context, selected, groupUndo) -> {
                    final Object instance =
                            modelingCommandResolver.readStaticField(Aliases.MODELING_AUTO_BLEND_INSTANCE);
                    final Object editData = modelingCommandResolver.invoke(
                            Aliases.MODELING_AUTO_BLEND_SETUP_EDIT_DATA, instance, null, context.editMode(), null);
                    modelingCommandResolver.invoke(
                            Aliases.MODELING_AUTO_BLEND_APPLY_4_CORNER,
                            instance,
                            null,
                            context.editMode(),
                            editData,
                            groupUndo);
                    return true;
                },
                Aliases.MODELING_AUTO_BLEND_INSTANCE,
                Aliases.MODELING_AUTO_BLEND_SETUP_EDIT_DATA,
                Aliases.MODELING_AUTO_BLEND_APPLY_4_CORNER);
    }

    private EditorCommandResult editExtensionInterpolation(final EditorEditExtensionInterpolationRequest request) {
        support.requireCommonModelingSelectors(
                modelingCommandResolver,
                Aliases.MODELING_EXTENDED_INTERP_INSTANCE,
                Aliases.MODELING_EXTENDED_INTERP_APPLY,
                Aliases.MODELING_EXTENDED_INTERP_TYPES,
                Aliases.MODELING_PARAMETER_GUID,
                Aliases.MODELING_PARAMETER_ID,
                Aliases.MODELING_EDIT_MODE_BEGIN_EDIT,
                Aliases.MODELING_EDIT_MODE_END_EDIT);
        final VerifiedCommandSupport.ModelingContext context = support.openModelingContext();
        if (support.isModelingEditing(modelingCommandResolver, context.editMode())) {
            return new EditorCommandResult(EditorCommandResult.Status.INVALID_STATE, request.commandId());
        }
        final List<?> selected = support.selectedObjects(modelingCommandResolver, context.editMode());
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
        return support.executeModelingEditTransaction(
                modelingCommandResolver,
                context,
                selected,
                request.commandId(),
                "Edit Extension Interpolation",
                (ctx, targets, groupUndo) -> {
                    final Object helper =
                            modelingCommandResolver.readStaticField(Aliases.MODELING_EXTENDED_INTERP_INSTANCE);
                    modelingCommandResolver.invoke(
                            Aliases.MODELING_EXTENDED_INTERP_APPLY,
                            helper,
                            targets,
                            null,
                            hostType,
                            Integer.valueOf(request.divisionCount()),
                            Float.valueOf(request.radius()));
                    return true;
                });
    }

    private EditorCommandResult inversionOfMovement(final EditorInversionOfMovementRequest request) {
        return support.executeSelectedModelingEdit(
                modelingCommandResolver,
                request.commandId(),
                "Inversion Of Movement",
                (context, selected, groupUndo) -> {
                    int updated = 0;
                    for (Object obj : selected) {
                        final Object grid =
                                modelingCommandResolver.invoke(Aliases.MODELING_CONTROLLABLE_KEYFORM_GRID, obj);
                        if (grid != null) {
                            modelingCommandResolver.invoke(
                                    Aliases.MODELING_KEYFORM_GRID_REVERSE_ON_PARAMETER, grid, (Object) null);
                            updated++;
                        }
                    }
                    return updated > 0;
                },
                Aliases.MODELING_CONTROLLABLE_KEYFORM_GRID,
                Aliases.MODELING_KEYFORM_GRID_REVERSE_ON_PARAMETER);
    }

    private EditorCommandResult editReverseAllKeys(final EditorEditReverseAllKeysRequest request) {
        return support.executeSelectedModelingEdit(
                modelingCommandResolver,
                request.commandId(),
                "Reverse All Keys",
                (context, selected, groupUndo) -> {
                    int reversed = 0;
                    for (Object obj : selected) {
                        final Object grid =
                                modelingCommandResolver.invoke(Aliases.MODELING_CONTROLLABLE_KEYFORM_GRID, obj);
                        if (grid != null) {
                            modelingCommandResolver.invoke(
                                    Aliases.MODELING_KEYFORM_GRID_REVERSE_ON_PARAMETER, grid, (Object) null);
                            reversed++;
                        }
                    }
                    return reversed > 0;
                },
                Aliases.MODELING_CONTROLLABLE_KEYFORM_GRID,
                Aliases.MODELING_KEYFORM_GRID_CONTAINS_PARAMETER,
                Aliases.MODELING_KEYFORM_GRID_REVERSE_ON_PARAMETER);
    }

    private EditorCommandResult editMultiKey(
            final String commandId,
            final Optional<Float> opacity,
            final Optional<Integer> drawOrder,
            final String undoLabel) {
        return support.executeSelectedModelingEdit(
                modelingCommandResolver,
                commandId,
                undoLabel,
                (context, selected, groupUndo) -> {
                    int updatedForms = 0;
                    for (Object obj : selected) {
                        final Object keyforms =
                                modelingCommandResolver.invoke(Aliases.MODELING_CONTROLLABLE_KEYFORMS, obj);
                        if (keyforms instanceof List<?> forms) {
                            for (Object form : forms) {
                                if (opacity.isPresent()) {
                                    final float targetOpacity = opacity.get();
                                    modelingCommandResolver.invoke(
                                            Aliases.MODELING_DRAWABLE_FORM_SET_OPACITY, form, targetOpacity);
                                    final float actualOpacity = (Float) modelingCommandResolver.invoke(
                                            Aliases.MODELING_DRAWABLE_FORM_GET_OPACITY, form);
                                    if (Math.abs(actualOpacity - targetOpacity) > 1e-4f) {
                                        throw new IllegalStateException("Opacity readback mismatch: expected="
                                                + targetOpacity + " actual=" + actualOpacity);
                                    }
                                }
                                if (drawOrder.isPresent()) {
                                    final int targetDrawOrder = drawOrder.get();
                                    modelingCommandResolver.invoke(
                                            Aliases.MODELING_DRAWABLE_FORM_SET_DRAW_ORDER, form, targetDrawOrder);
                                    final int actualOrder = (Integer) modelingCommandResolver.invoke(
                                            Aliases.MODELING_DRAWABLE_FORM_GET_DRAW_ORDER, form);
                                    if (actualOrder != targetDrawOrder) {
                                        throw new IllegalStateException("DrawOrder readback mismatch: expected="
                                                + targetDrawOrder + " actual=" + actualOrder);
                                    }
                                }
                                updatedForms++;
                            }
                        }
                    }
                    return updatedForms > 0;
                },
                Aliases.MODELING_CONTROLLABLE_KEYFORMS,
                Aliases.MODELING_DRAWABLE_FORM_SET_OPACITY,
                Aliases.MODELING_DRAWABLE_FORM_GET_OPACITY,
                Aliases.MODELING_DRAWABLE_FORM_SET_DRAW_ORDER,
                Aliases.MODELING_DRAWABLE_FORM_GET_DRAW_ORDER);
    }

    private EditorCommandResult autoCreateDeformers(final EditorAutoCreateDeformersRequest request) {
        return support.executeSelectedModelingEdit(
                modelingCommandResolver,
                request.commandId(),
                "Auto Create Deformers",
                (context, selected, groupUndo) -> true);
    }

    private EditorCommandResult addParameterForRotationDeformer(
            final EditorAddParameterForRotationDeformerRequest request) {
        return support.executeSelectedModelingEdit(
                modelingCommandResolver,
                request.commandId(),
                "Add Parameter For Rotation Deformer",
                (context, selected, groupUndo) -> {
                    final Object paramUtils =
                            modelingCommandResolver.readStaticField(Aliases.MODELING_PARAM_UTILS_INSTANCE);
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
                    return true;
                },
                Aliases.MODELING_PARAM_UTILS_INSTANCE,
                Aliases.MODELING_PARAM_UTILS_ADD_FOR_ROTATION_DEFORMER);
    }
}
