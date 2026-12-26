package dev.turboism.adapter.cubism.command;

import dev.turboism.adapter.cubism.command.VerifiedTypedEditorCommandOperations.Aliases;
import dev.turboism.core.reflect.ReflectAccess;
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
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collection;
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

    private static final Method COLLECTION_ADD = resolveCollectionAddMethod();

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
                        Aliases.MODELING_DRAWABLE_SOURCE_CLASS,
                        "Edit MultiKey");
            case EDIT_MULTIKEY_FOR_ARTPATH ->
                editMultiKey(
                        request.commandId(),
                        ((EditorEditMultiKeyForArtPathRequest) request).opacity(),
                        ((EditorEditMultiKeyForArtPathRequest) request).drawOrder(),
                        Aliases.MODELING_ART_PATH_SOURCE_CLASS,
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
                    final Object rawParameters = modelingCommandResolver.invoke(
                            Aliases.MODELING_MODEL_SOURCE_ALL_PARAMETERS, context.modelSource());
                    if (!(rawParameters instanceof List<?> availableParams) || availableParams.size() < 2) {
                        return false;
                    }
                    final Object setting = modelingCommandResolver.construct(
                            Aliases.MODELING_AUTO_BLEND_SETTING_CTOR, context.editMode(), availableParams);
                    final Object paramGroup =
                            modelingCommandResolver.invoke(Aliases.MODELING_AUTO_BLEND_SETTING_PARAM_GROUP, setting);
                    final Object param1 =
                            modelingCommandResolver.invoke(Aliases.MODELING_AUTO_BLEND_PARAM_GROUP_PARAM1, paramGroup);
                    final Object param2 =
                            modelingCommandResolver.invoke(Aliases.MODELING_AUTO_BLEND_PARAM_GROUP_PARAM2, paramGroup);
                    modelingCommandResolver.invoke(
                            Aliases.MODELING_AUTO_BLEND_PARAM_SELECTION_SET, param1, availableParams.get(0));
                    modelingCommandResolver.invoke(
                            Aliases.MODELING_AUTO_BLEND_PARAM_SELECTION_SET, param2, availableParams.get(1));

                    final Object optionGroup =
                            modelingCommandResolver.invoke(Aliases.MODELING_AUTO_BLEND_SETTING_OPTION_GROUP, setting);
                    final String targetTypeAlias;
                    if (request.blendMesh() && !request.blendDeformer()) {
                        targetTypeAlias = Aliases.MODELING_AUTO_BLEND_TARGET_TYPE_ALL_DRAWABLE;
                    } else if (!request.blendMesh() && request.blendDeformer()) {
                        targetTypeAlias = Aliases.MODELING_AUTO_BLEND_TARGET_TYPE_ALL_DEFORMER;
                    } else {
                        targetTypeAlias = Aliases.MODELING_AUTO_BLEND_TARGET_TYPE_SELECTED_OBJECT;
                    }
                    final Object targetType = modelingCommandResolver.readStaticField(targetTypeAlias);
                    modelingCommandResolver.invoke(
                            Aliases.MODELING_AUTO_BLEND_OPTION_GROUP_SET_TARGET_TYPE, optionGroup, targetType);

                    final Object targetKeyGroup = modelingCommandResolver.invoke(
                            Aliases.MODELING_AUTO_BLEND_SETTING_TARGET_KEY_GROUP, setting);
                    modelingCommandResolver.invoke(
                            Aliases.MODELING_AUTO_BLEND_TARGET_KEY_GROUP_SET_TOP_LEFT, targetKeyGroup, true);
                    modelingCommandResolver.invoke(
                            Aliases.MODELING_AUTO_BLEND_TARGET_KEY_GROUP_SET_TOP_RIGHT, targetKeyGroup, true);
                    modelingCommandResolver.invoke(
                            Aliases.MODELING_AUTO_BLEND_TARGET_KEY_GROUP_SET_BOTTOM_LEFT, targetKeyGroup, true);
                    modelingCommandResolver.invoke(
                            Aliases.MODELING_AUTO_BLEND_TARGET_KEY_GROUP_SET_BOTTOM_RIGHT, targetKeyGroup, true);

                    final Object instance =
                            modelingCommandResolver.readStaticField(Aliases.MODELING_AUTO_BLEND_INSTANCE);
                    final Object editData = modelingCommandResolver.invoke(
                            Aliases.MODELING_AUTO_BLEND_SETUP_EDIT_DATA, instance, setting, context.editMode(), null);
                    if (editData == null) {
                        return false;
                    }
                    modelingCommandResolver.invoke(
                            Aliases.MODELING_AUTO_BLEND_APPLY_4_CORNER,
                            instance,
                            setting,
                            context.editMode(),
                            editData,
                            groupUndo);
                    return true;
                },
                Aliases.MODELING_MODEL_SOURCE_ALL_PARAMETERS,
                Aliases.MODELING_AUTO_BLEND_SETTING_CTOR,
                Aliases.MODELING_AUTO_BLEND_SETTING_PARAM_GROUP,
                Aliases.MODELING_AUTO_BLEND_PARAM_GROUP_PARAM1,
                Aliases.MODELING_AUTO_BLEND_PARAM_GROUP_PARAM2,
                Aliases.MODELING_AUTO_BLEND_PARAM_SELECTION_SET,
                Aliases.MODELING_AUTO_BLEND_SETTING_OPTION_GROUP,
                Aliases.MODELING_AUTO_BLEND_OPTION_GROUP_SET_TARGET_TYPE,
                Aliases.MODELING_AUTO_BLEND_TARGET_TYPE_ALL_DRAWABLE,
                Aliases.MODELING_AUTO_BLEND_TARGET_TYPE_ALL_DEFORMER,
                Aliases.MODELING_AUTO_BLEND_TARGET_TYPE_SELECTED_OBJECT,
                Aliases.MODELING_AUTO_BLEND_SETTING_TARGET_KEY_GROUP,
                Aliases.MODELING_AUTO_BLEND_TARGET_KEY_GROUP_SET_TOP_LEFT,
                Aliases.MODELING_AUTO_BLEND_TARGET_KEY_GROUP_SET_TOP_RIGHT,
                Aliases.MODELING_AUTO_BLEND_TARGET_KEY_GROUP_SET_BOTTOM_LEFT,
                Aliases.MODELING_AUTO_BLEND_TARGET_KEY_GROUP_SET_BOTTOM_RIGHT,
                Aliases.MODELING_AUTO_BLEND_INSTANCE,
                Aliases.MODELING_AUTO_BLEND_SETUP_EDIT_DATA,
                Aliases.MODELING_AUTO_BLEND_APPLY_4_CORNER);
    }

    private EditorCommandResult editExtensionInterpolation(final EditorEditExtensionInterpolationRequest request) {
        support.requireCommonModelingSelectors(
                modelingCommandResolver,
                Aliases.MODELING_MODEL_SOURCE_ALL_PARAMETERS,
                Aliases.MODELING_ID_STRING,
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
        final Object parameter = VerifiedCommandSupport.findParameter(
                modelingCommandResolver,
                context.modelSource(),
                request.parameterId(),
                Aliases.MODELING_MODEL_SOURCE_ALL_PARAMETERS,
                Aliases.MODELING_PARAMETER_ID,
                Aliases.MODELING_ID_STRING);
        if (parameter == null) {
            return new EditorCommandResult(EditorCommandResult.Status.INVALID_STATE, request.commandId());
        }
        final Object paramGuid = modelingCommandResolver.invoke(Aliases.MODELING_PARAMETER_GUID, parameter);
        if (paramGuid == null) {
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
                            paramGuid,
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
                    final Object parameter = VerifiedCommandSupport.findParameter(
                            modelingCommandResolver,
                            context.modelSource(),
                            request.parameterId(),
                            Aliases.MODELING_MODEL_SOURCE_ALL_PARAMETERS,
                            Aliases.MODELING_PARAMETER_ID,
                            Aliases.MODELING_ID_STRING);
                    if (parameter == null) {
                        return false;
                    }
                    final List<Object> targetGuids = new ArrayList<>(selected.size());
                    for (Object obj : selected) {
                        final Object guid = modelingCommandResolver.invoke(Aliases.MODELING_CONTROLLABLE_GUID, obj);
                        if (guid != null) {
                            targetGuids.add(guid);
                        }
                    }
                    if (targetGuids.isEmpty()) {
                        return false;
                    }
                    final Object reflectData = modelingCommandResolver.construct(
                            Aliases.MODELING_REFLECTION_REFLECT_DATA_CTOR, context.model());
                    final Object setting = modelingCommandResolver.construct(
                            Aliases.MODELING_REFLECTION_SETTING_CTOR, context.editMode());
                    final Object mainSetting =
                            modelingCommandResolver.invoke(Aliases.MODELING_REFLECTION_SETTING_MAIN_SETTING, setting);
                    modelingCommandResolver.invoke(
                            Aliases.MODELING_REFLECTION_MAIN_SETTING_SET_REFLECT_H,
                            mainSetting,
                            request.invertHorizontal());
                    modelingCommandResolver.invoke(
                            Aliases.MODELING_REFLECTION_MAIN_SETTING_SET_REFLECT_V,
                            mainSetting,
                            request.invertVertical());
                    final Object paramSelector = modelingCommandResolver.invoke(
                            Aliases.MODELING_REFLECTION_MAIN_SETTING_PARAMS, mainSetting);
                    final Object rawSelectedParams = modelingCommandResolver.invoke(
                            Aliases.MODELING_REFLECTION_PARAM_SELECTOR_SELECTED, paramSelector);
                    if (!(rawSelectedParams instanceof Collection<?> selectedParams)) {
                        return false;
                    }
                    addToCollection(selectedParams, parameter);
                    final Object reflection =
                            modelingCommandResolver.readStaticField(Aliases.MODELING_REFLECTION_INSTANCE);
                    modelingCommandResolver.invoke(
                            Aliases.MODELING_REFLECTION_APPLY,
                            reflection,
                            reflectData,
                            setting,
                            targetGuids,
                            groupUndo);
                    return true;
                },
                Aliases.MODELING_MODEL_SOURCE_ALL_PARAMETERS,
                Aliases.MODELING_PARAMETER_ID,
                Aliases.MODELING_ID_STRING,
                Aliases.MODELING_CONTROLLABLE_GUID,
                Aliases.MODELING_REFLECTION_INSTANCE,
                Aliases.MODELING_REFLECTION_REFLECT_DATA_CTOR,
                Aliases.MODELING_REFLECTION_SETTING_CTOR,
                Aliases.MODELING_REFLECTION_SETTING_MAIN_SETTING,
                Aliases.MODELING_REFLECTION_MAIN_SETTING_SET_REFLECT_H,
                Aliases.MODELING_REFLECTION_MAIN_SETTING_SET_REFLECT_V,
                Aliases.MODELING_REFLECTION_MAIN_SETTING_PARAMS,
                Aliases.MODELING_REFLECTION_PARAM_SELECTOR_SELECTED,
                Aliases.MODELING_REFLECTION_APPLY);
    }

    private EditorCommandResult editReverseAllKeys(final EditorEditReverseAllKeysRequest request) {
        return support.executeSelectedModelingEdit(
                modelingCommandResolver,
                request.commandId(),
                "Reverse All Keys",
                (context, selected, groupUndo) -> {
                    final Object parameter = VerifiedCommandSupport.findParameter(
                            modelingCommandResolver,
                            context.modelSource(),
                            request.parameterId(),
                            Aliases.MODELING_MODEL_SOURCE_ALL_PARAMETERS,
                            Aliases.MODELING_PARAMETER_ID,
                            Aliases.MODELING_ID_STRING);
                    if (parameter == null) {
                        return false;
                    }
                    final Object paramGuid = modelingCommandResolver.invoke(Aliases.MODELING_PARAMETER_GUID, parameter);
                    if (paramGuid == null) {
                        return false;
                    }
                    int reversed = 0;
                    for (Object obj : selected) {
                        final Object grid =
                                modelingCommandResolver.invoke(Aliases.MODELING_CONTROLLABLE_KEYFORM_GRID, obj);
                        if (grid != null
                                && Boolean.TRUE.equals(modelingCommandResolver.invoke(
                                        Aliases.MODELING_KEYFORM_GRID_CONTAINS_PARAMETER, grid, paramGuid))) {
                            modelingCommandResolver.invoke(
                                    Aliases.MODELING_KEYFORM_GRID_REVERSE_ON_PARAMETER, grid, paramGuid);
                            reversed++;
                        }
                    }
                    return reversed > 0;
                },
                Aliases.MODELING_MODEL_SOURCE_ALL_PARAMETERS,
                Aliases.MODELING_PARAMETER_ID,
                Aliases.MODELING_PARAMETER_GUID,
                Aliases.MODELING_ID_STRING,
                Aliases.MODELING_CONTROLLABLE_KEYFORM_GRID,
                Aliases.MODELING_KEYFORM_GRID_CONTAINS_PARAMETER,
                Aliases.MODELING_KEYFORM_GRID_REVERSE_ON_PARAMETER);
    }

    private EditorCommandResult editMultiKey(
            final String commandId,
            final Optional<Float> opacity,
            final Optional<Integer> drawOrder,
            final String targetTypeAlias,
            final String undoLabel) {
        support.requireCommonModelingSelectors(
                modelingCommandResolver,
                Aliases.MODELING_EDIT_MODE_BEGIN_EDIT,
                Aliases.MODELING_EDIT_MODE_END_EDIT,
                targetTypeAlias,
                Aliases.MODELING_CONTROLLABLE_KEYFORMS,
                Aliases.MODELING_DRAWABLE_FORM_SET_OPACITY,
                Aliases.MODELING_DRAWABLE_FORM_GET_OPACITY,
                Aliases.MODELING_DRAWABLE_FORM_SET_DRAW_ORDER,
                Aliases.MODELING_DRAWABLE_FORM_GET_DRAW_ORDER);
        support.requireResolvable(Aliases.CANVAS_SIMPLE_UNDO, Aliases.CANVAS_GROUP_ADD);
        final VerifiedCommandSupport.ModelingContext context = support.openModelingContext();
        if (support.isModelingEditing(modelingCommandResolver, context.editMode())) {
            return new EditorCommandResult(EditorCommandResult.Status.INVALID_STATE, commandId);
        }
        if (opacity.isEmpty() && drawOrder.isEmpty()) {
            return new EditorCommandResult(EditorCommandResult.Status.INVALID_STATE, commandId);
        }
        final List<?> selected = support.selectedObjects(modelingCommandResolver, context.editMode());
        final List<Object> targets = new ArrayList<>(selected.size());
        for (Object obj : selected) {
            if (modelingCommandResolver.isInstance(targetTypeAlias, obj)) {
                targets.add(obj);
            }
        }
        if (targets.isEmpty()) {
            return new EditorCommandResult(EditorCommandResult.Status.INVALID_STATE, commandId);
        }
        final VerifiedMemberResolver canvasResolver = support.resolver();
        return support.executeModelingEditTransaction(
                modelingCommandResolver, context, targets, commandId, undoLabel, (ctx, filteredTargets, groupUndo) -> {
                    int updatedForms = 0;
                    for (Object obj : filteredTargets) {
                        final Object keyforms =
                                modelingCommandResolver.invoke(Aliases.MODELING_CONTROLLABLE_KEYFORMS, obj);
                        if (keyforms instanceof List<?> forms) {
                            for (Object form : forms) {
                                if (form == null) {
                                    continue;
                                }
                                final Object undo =
                                        canvasResolver.construct(Aliases.CANVAS_SIMPLE_UNDO, undoLabel, form, null);
                                canvasResolver.invoke(Aliases.CANVAS_GROUP_ADD, groupUndo, undo);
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
                });
    }

    private EditorCommandResult autoCreateDeformers(final EditorAutoCreateDeformersRequest request) {
        return support.executeSelectedModelingEdit(
                modelingCommandResolver,
                request.commandId(),
                "Auto Create Deformers",
                (context, selected, groupUndo) -> {
                    final List<Object> targets = new ArrayList<>(selected.size());
                    for (Object obj : selected) {
                        if (obj == null) {
                            continue;
                        }
                        if (request.includeHiddenObjects()
                                || Boolean.TRUE.equals(modelingCommandResolver.invoke(
                                        Aliases.MODELING_CONTROLLABLE_IS_VISIBLE, obj))) {
                            targets.add(obj);
                        }
                    }
                    if (targets.isEmpty()) {
                        return false;
                    }
                    final Object rootDeformer = modelingCommandResolver.construct(
                            Aliases.MODELING_WARP_DEFORMER_CTOR, context.modelSource());
                    modelingCommandResolver.invoke(
                            Aliases.MODELING_CONTROLLABLE_SET_LOCAL_NAME, rootDeformer, request.rootDeformerName());
                    modelingCommandResolver.invoke(
                            Aliases.MODELING_MODEL_SOURCE_ADD_CONTROLLABLE, context.modelSource(), rootDeformer);
                    final Object rootGuid =
                            modelingCommandResolver.invoke(Aliases.MODELING_CONTROLLABLE_GUID, rootDeformer);
                    if (rootGuid == null) {
                        throw new IllegalStateException("Auto-created deformer has null GUID");
                    }
                    for (Object target : targets) {
                        modelingCommandResolver.invoke(
                                Aliases.MODELING_CONTROLLABLE_SET_TARGET_DEFORMER_GUID, target, rootGuid);
                    }
                    modelingCommandResolver.invoke(
                            Aliases.MODELING_MODEL_SOURCE_UPDATE_INSTANCES, context.modelSource());

                    final Object actualName =
                            modelingCommandResolver.invoke(Aliases.MODELING_CONTROLLABLE_GET_LOCAL_NAME, rootDeformer);
                    if (!request.rootDeformerName().equals(actualName)) {
                        throw new IllegalStateException("Auto-created deformer name readback mismatch: expected="
                                + request.rootDeformerName() + " actual=" + actualName);
                    }
                    final Object allDeformers = modelingCommandResolver.invoke(
                            Aliases.MODELING_MODEL_SOURCE_ALL_DEFORMERS, context.modelSource());
                    if (!(allDeformers instanceof List<?> deformers) || !deformers.contains(rootDeformer)) {
                        throw new IllegalStateException("Auto-created deformer absent from model source deformers");
                    }
                    for (Object target : targets) {
                        final Object actualParent = modelingCommandResolver.invoke(
                                Aliases.MODELING_CONTROLLABLE_GET_TARGET_DEFORMER_GUID, target);
                        if (!Objects.equals(rootGuid, actualParent)) {
                            throw new IllegalStateException("Auto-created deformer parent readback mismatch");
                        }
                    }
                    return true;
                },
                Aliases.MODELING_WARP_DEFORMER_CTOR,
                Aliases.MODELING_CONTROLLABLE_SET_LOCAL_NAME,
                Aliases.MODELING_CONTROLLABLE_GET_LOCAL_NAME,
                Aliases.MODELING_CONTROLLABLE_IS_VISIBLE,
                Aliases.MODELING_CONTROLLABLE_GUID,
                Aliases.MODELING_CONTROLLABLE_SET_TARGET_DEFORMER_GUID,
                Aliases.MODELING_CONTROLLABLE_GET_TARGET_DEFORMER_GUID,
                Aliases.MODELING_MODEL_SOURCE_ADD_CONTROLLABLE,
                Aliases.MODELING_MODEL_SOURCE_ALL_DEFORMERS,
                Aliases.MODELING_MODEL_SOURCE_UPDATE_INSTANCES);
    }

    private EditorCommandResult addParameterForRotationDeformer(
            final EditorAddParameterForRotationDeformerRequest request) {
        support.requireCommonModelingSelectors(
                modelingCommandResolver,
                Aliases.MODELING_EDIT_MODE_BEGIN_EDIT,
                Aliases.MODELING_EDIT_MODE_END_EDIT,
                Aliases.MODELING_PARAM_UTILS_INSTANCE,
                Aliases.MODELING_PARAM_UTILS_ADD_FOR_ROTATION_DEFORMER,
                Aliases.MODELING_ROTATION_DEFORMER_SOURCE_CLASS,
                Aliases.MODELING_DEFORMER_SOURCE_GUID,
                Aliases.MODELING_MODEL_GET_ROTATION_DEFORMER);
        final VerifiedCommandSupport.ModelingContext context = support.openModelingContext();
        if (context.model() == null || support.isModelingEditing(modelingCommandResolver, context.editMode())) {
            return new EditorCommandResult(EditorCommandResult.Status.INVALID_STATE, request.commandId());
        }
        final List<?> selected = support.selectedObjects(modelingCommandResolver, context.editMode());
        final List<Object> rotationDeformers = new ArrayList<>(selected.size());
        for (Object obj : selected) {
            if (!modelingCommandResolver.isInstance(Aliases.MODELING_ROTATION_DEFORMER_SOURCE_CLASS, obj)) {
                continue;
            }
            final Object guid = modelingCommandResolver.invoke(Aliases.MODELING_DEFORMER_SOURCE_GUID, obj);
            if (guid == null) {
                continue;
            }
            final Object deformer =
                    modelingCommandResolver.invoke(Aliases.MODELING_MODEL_GET_ROTATION_DEFORMER, context.model(), guid);
            if (deformer != null) {
                rotationDeformers.add(deformer);
            }
        }
        if (rotationDeformers.isEmpty()) {
            return new EditorCommandResult(EditorCommandResult.Status.INVALID_STATE, request.commandId());
        }
        return support.executeModelingEditTransaction(
                modelingCommandResolver,
                context,
                rotationDeformers,
                request.commandId(),
                "Add Parameter For Rotation Deformer",
                (ctx, targets, groupUndo) -> {
                    final Object paramUtils =
                            modelingCommandResolver.readStaticField(Aliases.MODELING_PARAM_UTILS_INSTANCE);
                    final String desc = modelingCommandResolver
                            .verifiedSelector(Aliases.MODELING_PARAM_UTILS_ADD_FOR_ROTATION_DEFORMER)
                            .descriptor();
                    if (desc.endsWith("I)V")) {
                        modelingCommandResolver.invoke(
                                Aliases.MODELING_PARAM_UTILS_ADD_FOR_ROTATION_DEFORMER,
                                paramUtils,
                                ctx.model(),
                                targets,
                                request.parameterName(),
                                request.parameterId(),
                                request.angleRange(),
                                groupUndo,
                                request.insertIndex());
                    } else {
                        modelingCommandResolver.invoke(
                                Aliases.MODELING_PARAM_UTILS_ADD_FOR_ROTATION_DEFORMER,
                                paramUtils,
                                ctx.model(),
                                targets,
                                request.parameterName(),
                                request.parameterId(),
                                request.angleRange(),
                                groupUndo);
                    }
                    return true;
                });
    }

    private static Method resolveCollectionAddMethod() {
        try {
            return ReflectAccess.publicMethod(Collection.class, "add", Object.class);
        } catch (NoSuchMethodException e) {
            throw new ExceptionInInitializerError(e);
        }
    }

    private static void addToCollection(final Collection<?> collection, final Object element) {
        try {
            COLLECTION_ADD.invoke(collection, element);
        } catch (IllegalAccessException e) {
            throw new IllegalStateException("Failed to add reflection target parameter to selectedParams", e);
        } catch (InvocationTargetException e) {
            final Throwable cause = e.getCause();
            if (cause instanceof RuntimeException runtimeException) {
                throw runtimeException;
            }
            if (cause instanceof Error error) {
                throw error;
            }
            throw new IllegalStateException("Failed to add reflection target parameter to selectedParams", cause);
        }
    }
}
