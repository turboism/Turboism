package dev.turboism.adapter.cubism.command;

import dev.turboism.adapter.cubism.command.VerifiedTypedEditorCommandOperations.Aliases;
import dev.turboism.adapter.cubism.command.keyform.AutoBlend4CornerPropertySupport;
import dev.turboism.adapter.cubism.command.keyform.ReverseAllKeysSupport;
import dev.turboism.adapter.cubism.command.modeling.ModelingRotationParameterSelectorContract;
import dev.turboism.adapter.cubism.command.modeling.ModelingScaleSelectorContract;
import dev.turboism.adapter.cubism.command.multikey.MultiKeyCommandAliases;
import dev.turboism.adapter.cubism.command.multikey.VerifiedModelingMultiKeyCommandExecutor;
import dev.turboism.core.reflect.HostHandleBinder;
import dev.turboism.mapping.verification.EditorCommandModelingVerificationManifest;
import dev.turboism.mapping.verification.VerifiedClassCheck;
import dev.turboism.mapping.verification.VerifiedMemberResolver;
import dev.turboism.mapping.verification.VerifiedMethodCallSite;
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
import dev.turboism.sdk.cubism.id.ArtMeshId;
import dev.turboism.sdk.cubism.model.AutoCreateDeformersResult;
import dev.turboism.sdk.cubism.model.AutoDeformerSlot;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.NoSuchElementException;
import java.util.Objects;
import java.util.Set;
import java.util.function.Function;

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
    private final Function<Map<ArtMeshId, AutoDeformerSlot>, AutoCreateDeformersResult> autoDeformerCreator;
    private final VerifiedModelingMultiKeyCommandExecutor multiKeyExecutor;

    VerifiedModelingKeyformCommandExecutor(
            final VerifiedCommandSupport support, final VerifiedMemberResolver modelingCommandResolver) {
        this(support, modelingCommandResolver, null);
    }

    VerifiedModelingKeyformCommandExecutor(
            final VerifiedCommandSupport support,
            final VerifiedMemberResolver modelingCommandResolver,
            final Function<Map<ArtMeshId, AutoDeformerSlot>, AutoCreateDeformersResult> autoDeformerCreator) {
        this.support = Objects.requireNonNull(support, "support");
        this.modelingCommandResolver = modelingCommandResolver;
        this.autoDeformerCreator = autoDeformerCreator;
        this.multiKeyExecutor =
                new VerifiedModelingMultiKeyCommandExecutor(this.support.asMultiKeyHost(), modelingCommandResolver);
        this.support.registerCloseable(this.multiKeyExecutor);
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
            case EDIT_MULTIKEY -> multiKeyExecutor.editMultiKey((EditorEditMultiKeyRequest) request);
            case EDIT_MULTIKEY_FOR_ARTPATH ->
                multiKeyExecutor.editMultiKeyForArtPath((EditorEditMultiKeyForArtPathRequest) request);
            case AUTO_CREATE_DEFORMERS -> autoCreateDeformers((EditorAutoCreateDeformersRequest) request);
            case ADD_PARAMETER_FOR_ROTATION_DEFORMER ->
                addParameterForRotationDeformer((EditorAddParameterForRotationDeformerRequest) request);
            default -> new EditorCommandResult(EditorCommandResult.Status.UNAVAILABLE, request.commandId());
        };
    }

    private EditorCommandResult autoBlend4Corner(final EditorAutoBlend4CornerRequest request) {
        final boolean blendGeometry = request.blendMesh() || request.blendDeformer();
        final boolean blendAttributes = request.blendOpacity()
                || request.blendDrawOrder()
                || request.blendMultiplyColor()
                || request.blendScreenColor();
        final boolean preserveDisabledAttributes = blendGeometry
                && (!request.blendOpacity()
                        || !request.blendDrawOrder()
                        || !request.blendMultiplyColor()
                        || !request.blendScreenColor());
        if (blendAttributes) {
            support.requireSimpleUndoSelectors();
        }
        if (blendGeometry) {
            support.requireResolvable(Aliases.CANVAS_GROUP_ADD);
        }
        final List<String> requiredAliases = new ArrayList<>(List.of(
                Aliases.MODELING_MODEL_SOURCE_ALL_PARAMETERS,
                Aliases.MODELING_PARAMETER_ID,
                Aliases.MODELING_ID_STRING,
                Aliases.MODELING_AUTO_BLEND_SETTING_CTOR,
                Aliases.MODELING_AUTO_BLEND_SETTING_PARAM_GROUP,
                Aliases.MODELING_AUTO_BLEND_PARAM_GROUP_PARAM1,
                Aliases.MODELING_AUTO_BLEND_PARAM_GROUP_PARAM2,
                Aliases.MODELING_AUTO_BLEND_PARAM_SELECTION_SET,
                Aliases.MODELING_AUTO_BLEND_SETTING_BASE_GROUP,
                Aliases.MODELING_AUTO_BLEND_BASE_GROUP_SET_BASE_SELECTION,
                Aliases.MODELING_AUTO_BLEND_BASE_TYPE_USE_DEFAULT_VALUE,
                Aliases.MODELING_AUTO_BLEND_BASE_TYPE_USE_CENTER,
                Aliases.MODELING_AUTO_BLEND_SETTING_OPTION_GROUP,
                Aliases.MODELING_AUTO_BLEND_OPTION_GROUP_SET_TARGET_TYPE,
                Aliases.MODELING_AUTO_BLEND_OPTION_GROUP_SET_IGNORE_LOCKED,
                Aliases.MODELING_AUTO_BLEND_OPTION_GROUP_SET_IGNORE_INVISIBLE,
                Aliases.MODELING_AUTO_BLEND_TARGET_TYPE_ALL_OBJECT,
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
                Aliases.MODELING_AUTO_BLEND_EDIT_DATA_TARGET_OBJECTS));
        if (blendGeometry) {
            requiredAliases.addAll(List.of(
                    Aliases.MODELING_AUTO_BLEND_APPLY_4_CORNER,
                    Aliases.MODELING_DRAWABLE_SOURCE_CLASS,
                    Aliases.MODELING_DEFORMER_SOURCE_CLASS,
                    Aliases.MODELING_CONTROLLABLE_GET_HANDLER,
                    Aliases.MODELING_CONTROLLABLE_HANDLER_CREATE_UNDO_KEYFORM_EDIT));
        }
        if (blendAttributes || preserveDisabledAttributes) {
            requiredAliases.addAll(List.of(
                    Aliases.MODELING_DRAWABLE_SOURCE_CLASS,
                    Aliases.MODELING_DEFORMER_SOURCE_CLASS,
                    AutoBlend4CornerPropertySupport.MODELING_PART_SOURCE_CLASS,
                    Aliases.MODELING_CONTROLLABLE_KEYFORM_GRID,
                    Aliases.MODELING_CONTROLLABLE_KEYFORM,
                    Aliases.MODELING_KEYFORM_GRID_KEYFORMS_ON_GRID,
                    Aliases.MODELING_KEYFORM_ON_GRID_FORM_GUID,
                    Aliases.MODELING_DRAWABLE_FORM_GET_OPACITY,
                    Aliases.MODELING_DRAWABLE_FORM_SET_OPACITY,
                    Aliases.MODELING_DRAWABLE_FORM_GET_DRAW_ORDER,
                    Aliases.MODELING_DRAWABLE_FORM_SET_DRAW_ORDER,
                    AutoBlend4CornerPropertySupport.MODELING_DRAWABLE_FORM_GET_MULTIPLY_COLOR,
                    AutoBlend4CornerPropertySupport.MODELING_DRAWABLE_FORM_GET_SCREEN_COLOR,
                    AutoBlend4CornerPropertySupport.MODELING_DEFORMER_FORM_GET_OPACITY,
                    AutoBlend4CornerPropertySupport.MODELING_DEFORMER_FORM_SET_OPACITY,
                    AutoBlend4CornerPropertySupport.MODELING_DEFORMER_FORM_GET_MULTIPLY_COLOR,
                    AutoBlend4CornerPropertySupport.MODELING_DEFORMER_FORM_GET_SCREEN_COLOR,
                    AutoBlend4CornerPropertySupport.MODELING_PART_FORM_GET_DRAW_ORDER,
                    AutoBlend4CornerPropertySupport.MODELING_PART_FORM_SET_DRAW_ORDER,
                    AutoBlend4CornerPropertySupport.MODELING_FLOAT_COLOR_GET_R,
                    AutoBlend4CornerPropertySupport.MODELING_FLOAT_COLOR_GET_G,
                    AutoBlend4CornerPropertySupport.MODELING_FLOAT_COLOR_GET_B,
                    AutoBlend4CornerPropertySupport.MODELING_FLOAT_COLOR_GET_A,
                    AutoBlend4CornerPropertySupport.MODELING_FLOAT_COLOR_SET_R,
                    AutoBlend4CornerPropertySupport.MODELING_FLOAT_COLOR_SET_G,
                    AutoBlend4CornerPropertySupport.MODELING_FLOAT_COLOR_SET_B,
                    AutoBlend4CornerPropertySupport.MODELING_FLOAT_COLOR_SET_A));
        }
        if (blendAttributes) {
            requiredAliases.addAll(List.of(
                    Aliases.MODELING_PARAMETER_GUID,
                    Aliases.MODELING_PARAMETER_MIN_VALUE,
                    Aliases.MODELING_PARAMETER_MAX_VALUE,
                    Aliases.MODELING_PARAMETER_DEFAULT_VALUE,
                    Aliases.MODELING_KEYFORM_ON_GRID_ACCESS_KEY,
                    Aliases.MODELING_KEYFORM_GRID_ACCESS_KEY_KEYS,
                    Aliases.MODELING_KEY_ON_PARAMETER_GUID,
                    Aliases.MODELING_KEY_ON_PARAMETER_VALUE));
        }
        final VerifiedCommandSupport.ModelingEditAction action = (context, selected, groupUndo) -> {
            final GeneratedCommandKeyformCallSites bundle = support.keyformCallSites(modelingCommandResolver);
            {
                final Object rawParameters =
                        bundle.modelingModelSourceAllParameters().invoke(context.modelSource());
                if (!(rawParameters instanceof List<?> availableParams) || availableParams.size() < 2) {
                    return false;
                }
                final Object[] resolvedParams = resolveAutoBlendParameters(
                        bundle, availableParams, request.parameter1Id(), request.parameter2Id());
                if (resolvedParams == null) {
                    return false;
                }
                final Object resolvedParam1 = resolvedParams[0];
                final Object resolvedParam2 = resolvedParams[1];

                final Object setting =
                        bundle.modelingAutoBlendSettingCtor().construct(context.editMode(), availableParams);
                final Object paramGroup =
                        bundle.modelingAutoBlendSettingParamGroup().invoke(setting);
                final Object param1 = bundle.modelingAutoBlendParamGroupParam1().invoke(paramGroup);
                final Object param2 = bundle.modelingAutoBlendParamGroupParam2().invoke(paramGroup);
                final VerifiedMethodCallSite setParamSelection = bundle.modelingAutoBlendParamSelectionSet();
                setParamSelection.invoke(param1, resolvedParam1);
                setParamSelection.invoke(param2, resolvedParam2);

                final Object baseGroup =
                        bundle.modelingAutoBlendSettingBaseGroup().invoke(setting);
                final Object baseType = (switch (request.baseType()) {
                            case USE_DEFAULT_VALUE_OF_PARAM -> bundle.modelingAutoBlendBaseTypeUseDefaultValue();
                            case USE_CENTER_OF_PARAM -> bundle.modelingAutoBlendBaseTypeUseCenter();
                        })
                        .readStatic();
                bundle.modelingAutoBlendBaseGroupSetBaseSelection().invoke(baseGroup, baseType);

                final Object optionGroup =
                        bundle.modelingAutoBlendSettingOptionGroup().invoke(setting);
                final Object targetType = (switch (request.targetScope()) {
                            case SELECTED_OBJECT -> bundle.modelingAutoBlendTargetTypeSelectedObject();
                            case ALL_OBJECT -> bundle.modelingAutoBlendTargetTypeAllObject();
                            case ALL_DRAWABLE -> bundle.modelingAutoBlendTargetTypeAllDrawable();
                            case ALL_DEFORMER -> bundle.modelingAutoBlendTargetTypeAllDeformer();
                        })
                        .readStatic();
                bundle.modelingAutoBlendOptionGroupSetTargetType().invoke(optionGroup, targetType);
                bundle.modelingAutoBlendOptionGroupSetIgnoreLocked().invoke(optionGroup, request.ignoreLocked());
                bundle.modelingAutoBlendOptionGroupSetIgnoreInvisible().invoke(optionGroup, request.ignoreInvisible());

                final Object targetKeyGroup =
                        bundle.modelingAutoBlendSettingTargetKeyGroup().invoke(setting);
                bundle.modelingAutoBlendTargetKeyGroupSetTopLeft().invoke(targetKeyGroup, request.applyTopLeft());
                bundle.modelingAutoBlendTargetKeyGroupSetTopRight().invoke(targetKeyGroup, request.applyTopRight());
                bundle.modelingAutoBlendTargetKeyGroupSetBottomLeft().invoke(targetKeyGroup, request.applyBottomLeft());
                bundle.modelingAutoBlendTargetKeyGroupSetBottomRight()
                        .invoke(targetKeyGroup, request.applyBottomRight());

                final Object instance = bundle.modelingAutoBlendInstance().readStatic();
                final Object editData =
                        bundle.modelingAutoBlendSetupEditData().invoke(instance, setting, context.editMode(), null);
                if (editData == null) {
                    return false;
                }
                final Object rawTargetObjects =
                        bundle.modelingAutoBlendEditDataTargetObjects().invoke(editData);
                if (!(rawTargetObjects instanceof List<?> targetObjects) || targetObjects.isEmpty()) {
                    return false;
                }
                final List<Object> resolvedTargets = new ArrayList<>(targetObjects);

                boolean geometryApplied = false;
                if (blendGeometry) {
                    final VerifiedClassCheck drawableClass = bundle.modelingDrawableSourceClass();
                    final VerifiedClassCheck deformerClass = bundle.modelingDeformerSourceClass();
                    for (Iterator<?> it = targetObjects.iterator(); it.hasNext(); ) {
                        final Object target = it.next();
                        final boolean keepDrawable =
                                request.blendMesh() && target != null && drawableClass.isInstance(target);
                        final boolean keepDeformer =
                                request.blendDeformer() && target != null && deformerClass.isInstance(target);
                        if (!keepDrawable && !keepDeformer) {
                            it.remove();
                        }
                    }
                    if (!targetObjects.isEmpty()) {
                        if (groupUndo == null) {
                            throw new IllegalStateException("Active GroupUndo is required before Auto Blend 4 Corner");
                        }
                        final VerifiedMethodCallSite getHandler = bundle.modelingControllableGetHandler();
                        final VerifiedMethodCallSite createUndoKeyformEdit =
                                bundle.modelingControllableHandlerCreateUndoKeyformEdit();
                        {
                            final VerifiedMethodCallSite canvasGroupAdd =
                                    support.callSites(support.resolver()).canvasGroupAdd();
                            for (Object target : targetObjects) {
                                final Object handler = getHandler.invoke(target);
                                if (handler == null) {
                                    throw new IllegalStateException(
                                            "Controllable handler is required to register Auto Blend 4 Corner keyform undo");
                                }
                                final Object keyformUndo = createUndoKeyformEdit.invoke(handler, "Auto Blend 4 Corner");
                                if (keyformUndo == null) {
                                    throw new IllegalStateException(
                                            "Keyform edit undo must not be null for Auto Blend 4 Corner");
                                }
                                canvasGroupAdd.invoke(groupUndo, keyformUndo);
                            }
                        }
                        final AutoBlend4CornerPropertySupport.CallSites propertyCallSites =
                                (preserveDisabledAttributes || blendAttributes) ? toPropertyCallSites(bundle) : null;
                        final List<AutoBlend4CornerPropertySupport.DisabledAttributeSnapshot> disabledSnapshots =
                                preserveDisabledAttributes
                                        ? AutoBlend4CornerPropertySupport.snapshotDisabledAttributes(
                                                propertyCallSites, targetObjects, request)
                                        : List.of();
                        bundle.modelingAutoBlendApply4Corner()
                                .invoke(instance, setting, context.editMode(), editData, groupUndo);
                        if (!disabledSnapshots.isEmpty()) {
                            AutoBlend4CornerPropertySupport.restoreDisabledAttributes(
                                    propertyCallSites, disabledSnapshots);
                        }
                        geometryApplied = true;
                    }
                }

                int updatedCorners = 0;
                if (blendAttributes) {
                    updatedCorners = AutoBlend4CornerPropertySupport.applyProperty4CornerBlend(
                            toPropertyCallSites(bundle),
                            support::admitSimpleUndo,
                            resolvedTargets,
                            resolvedParam1,
                            resolvedParam2,
                            request,
                            groupUndo);
                }
                return geometryApplied || updatedCorners > 0;
            }
        };
        final String[] aliases = requiredAliases.toArray(String[]::new);
        if (request.targetScope() == EditorAutoBlend4CornerRequest.TargetType.SELECTED_OBJECT) {
            return support.executeSelectedModelingEdit(
                    modelingCommandResolver, request.commandId(), "Auto Blend 4 Corner", action, aliases);
        }
        return support.executeModelWideModelingEdit(
                modelingCommandResolver, request.commandId(), "Auto Blend 4 Corner", action, aliases);
    }

    private Object[] resolveAutoBlendParameters(
            final GeneratedCommandKeyformCallSites bundle,
            final List<?> availableParams,
            final String parameter1Id,
            final String parameter2Id) {
        final Object param1;
        final Object param2;
        if (parameter1Id != null || parameter2Id != null) {
            final VerifiedMethodCallSite getParamId = bundle.modelingParameterId();
            final VerifiedMethodCallSite idString = bundle.modelingIdString();
            if (parameter1Id != null) {
                param1 = findParameterInList(getParamId, idString, availableParams, parameter1Id);
                if (param1 == null) {
                    return null;
                }
            } else {
                param1 = null;
            }
            if (parameter2Id != null) {
                param2 = findParameterInList(getParamId, idString, availableParams, parameter2Id);
                if (param2 == null) {
                    return null;
                }
            } else {
                param2 = null;
            }
        } else {
            param1 = null;
            param2 = null;
        }
        Object resolved1 = param1;
        Object resolved2 = param2;
        if (resolved1 == null) {
            for (Object candidate : availableParams) {
                if (candidate != null && candidate != resolved2) {
                    resolved1 = candidate;
                    break;
                }
            }
        }
        if (resolved2 == null) {
            for (Object candidate : availableParams) {
                if (candidate != null && candidate != resolved1) {
                    resolved2 = candidate;
                    break;
                }
            }
        }
        if (resolved1 == null || resolved2 == null || resolved1 == resolved2) {
            return null;
        }
        return new Object[] {resolved1, resolved2};
    }

    private static Object findParameterInList(
            final VerifiedMethodCallSite getParamId,
            final VerifiedMethodCallSite idString,
            final List<?> availableParams,
            final String targetId) {
        for (Object param : availableParams) {
            if (param == null) {
                continue;
            }
            final Object idObj = getParamId.invoke(param);
            if (idObj != null && targetId.equals(idString.invoke(idObj))) {
                return param;
            }
        }
        return null;
    }

    private EditorCommandResult editExtensionInterpolation(final EditorEditExtensionInterpolationRequest request) {
        if (!modelingCommandResolver.hasAlias(Aliases.MODELING_EXTENDED_INTERP_TYPE_LINEAR)
                || !modelingCommandResolver.hasAlias(Aliases.MODELING_EXTENDED_INTERP_TYPE_ELLIPSE)
                || !modelingCommandResolver.hasAlias(Aliases.MODELING_EXTENDED_INTERP_TYPE_SNS_CURVE)) {
            return new EditorCommandResult(EditorCommandResult.Status.UNAVAILABLE, request.commandId());
        }
        support.requireCommonModelingSelectors(
                modelingCommandResolver,
                Aliases.MODELING_MODEL_SOURCE_ALL_PARAMETERS,
                Aliases.MODELING_ID_STRING,
                Aliases.MODELING_PARAMETER_CONTROLLABLE_SOURCE_CLASS,
                Aliases.MODELING_EXTENDED_INTERP_INSTANCE,
                Aliases.MODELING_EXTENDED_INTERP_APPLY,
                Aliases.MODELING_EXTENDED_INTERP_TYPE_LINEAR,
                Aliases.MODELING_EXTENDED_INTERP_TYPE_ELLIPSE,
                Aliases.MODELING_EXTENDED_INTERP_TYPE_SNS_CURVE,
                Aliases.MODELING_PARAMETER_GUID,
                Aliases.MODELING_PARAMETER_ID,
                Aliases.MODELING_EDIT_MODE_BEGIN_EDIT,
                Aliases.MODELING_EDIT_MODE_END_EDIT);
        support.requireSimpleUndoSelectors();
        final VerifiedCommandSupport.ModelingContext context = support.openModelingContext();
        if (support.isModelingEditing(modelingCommandResolver, context.editMode())) {
            return new EditorCommandResult(EditorCommandResult.Status.INVALID_STATE, request.commandId());
        }
        final List<?> selected = support.selectedObjects(modelingCommandResolver, context.editMode());
        final List<Object> controllables = new ArrayList<>(selected.size());
        for (Object obj : selected) {
            if (obj != null
                    && support.callSites(modelingCommandResolver)
                            .modelingParameterControllableSourceClass()
                            .isInstance(obj)) {
                controllables.add(obj);
            }
        }
        if (controllables.isEmpty()) {
            return new EditorCommandResult(EditorCommandResult.Status.INVALID_STATE, request.commandId());
        }
        final Object parameter =
                support.findParameter(modelingCommandResolver, context.modelSource(), request.parameterId());
        if (parameter == null) {
            return new EditorCommandResult(EditorCommandResult.Status.INVALID_STATE, request.commandId());
        }
        final Object paramGuid = support.callSites(modelingCommandResolver)
                .modelingParameterGuid()
                .invoke(parameter);
        if (paramGuid == null) {
            return new EditorCommandResult(EditorCommandResult.Status.INVALID_STATE, request.commandId());
        }
        final GeneratedCommandCallSites modelingSites = support.callSites(modelingCommandResolver);
        final Object hostType = (switch (request.interpolationType()) {
                    case LINEAR -> modelingSites.modelingExtendedInterpTypeLinearStaticField();
                    case ELLIPTICAL -> modelingSites.modelingExtendedInterpTypeEllipseDynSF();
                    case SNS_CURVE -> modelingSites.modelingExtendedInterpTypeSnsCurveDynSF();
                })
                .readStatic();
        if (hostType == null) {
            return new EditorCommandResult(EditorCommandResult.Status.UNAVAILABLE, request.commandId());
        }
        return support.executeModelingEditTransaction(
                modelingCommandResolver,
                context,
                controllables,
                request.commandId(),
                "Edit Extension Interpolation",
                (ctx, targets, groupUndo) -> {
                    for (Object target : targets) {
                        support.admitSimpleUndo(groupUndo, "Edit Extension Interpolation", target);
                    }
                    final Object helper = support.callSites(modelingCommandResolver)
                            .modelingExtendedInterpInstanceStaticField()
                            .readStatic();
                    support.callSites(modelingCommandResolver)
                            .modelingExtendedInterpApply()
                            .invoke(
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
        if (request.reflectRotDeformerPosition().isPresent()
                && !modelingCommandResolver.hasAlias(
                        Aliases.MODELING_REFLECTION_OPTION_SETTING_SET_REFLECT_ROT_DEFORMER_POSITION)) {
            return new EditorCommandResult(EditorCommandResult.Status.UNSUPPORTED_VERSION, request.commandId());
        }
        return support.executeSelectedModelingEdit(
                modelingCommandResolver,
                request.commandId(),
                "Inversion Of Movement",
                (context, selected, groupUndo) -> {
                    final List<String> parameterIds = request.parameterIds();
                    final List<Object> parameters = new ArrayList<>(parameterIds.size());
                    for (String parameterId : parameterIds) {
                        final Object parameter =
                                support.findParameter(modelingCommandResolver, context.modelSource(), parameterId);
                        if (parameter == null) {
                            return false;
                        }
                        parameters.add(parameter);
                    }
                    final GeneratedCommandKeyformCallSites bundle = support.keyformCallSites(modelingCommandResolver);
                    {
                        final VerifiedMethodCallSite controllableGuid = bundle.modelingControllableGuid();
                        final List<Object> targetGuids = new ArrayList<>(selected.size());
                        for (Object obj : selected) {
                            final Object guid = controllableGuid.invoke(obj);
                            if (guid != null) {
                                targetGuids.add(guid);
                            }
                        }
                        if (targetGuids.isEmpty()) {
                            return false;
                        }
                        final Object reflectData =
                                bundle.modelingReflectionReflectDataCtor().construct(context.model());
                        final Object setting =
                                bundle.modelingReflectionSettingCtor().construct(context.editMode());
                        final Object mainSetting =
                                bundle.modelingReflectionSettingMainSetting().invoke(setting);
                        bundle.modelingReflectionMainSettingSetReflectH()
                                .invoke(mainSetting, request.invertHorizontal());
                        bundle.modelingReflectionMainSettingSetReflectV().invoke(mainSetting, request.invertVertical());
                        final Object paramSelector =
                                bundle.modelingReflectionMainSettingParams().invoke(mainSetting);
                        final Object rawSelectedParams =
                                bundle.modelingReflectionParamSelectorSelected().invoke(paramSelector);
                        if (!(rawSelectedParams instanceof Collection<?> selectedParams)) {
                            return false;
                        }
                        for (Object parameter : parameters) {
                            addToCollection(selectedParams, parameter);
                        }
                        final Object optionSetting =
                                bundle.modelingReflectionSettingOptionSetting().invoke(setting);
                        if (optionSetting == null) {
                            return false;
                        }
                        bundle.modelingReflectionOptionSettingSetSkipSetupCulling()
                                .invoke(optionSetting, request.skipSetupCulling());
                        if (request.reflectRotDeformerPosition().isPresent()) {
                            bundle.modelingReflectionOptionSettingSetReflectRotDeformerPosition()
                                    .invoke(
                                            optionSetting,
                                            request.reflectRotDeformerPosition().get());
                        }
                        final Object reflection =
                                bundle.modelingReflectionInstance().readStatic();
                        bundle.modelingReflectionApply()
                                .invoke(reflection, reflectData, setting, targetGuids, groupUndo);
                        return true;
                    }
                },
                Aliases.MODELING_MODEL_SOURCE_ALL_PARAMETERS,
                Aliases.MODELING_PARAMETER_ID,
                Aliases.MODELING_ID_STRING,
                Aliases.MODELING_CONTROLLABLE_GUID,
                Aliases.MODELING_REFLECTION_INSTANCE,
                Aliases.MODELING_REFLECTION_REFLECT_DATA_CTOR,
                Aliases.MODELING_REFLECTION_SETTING_CTOR,
                Aliases.MODELING_REFLECTION_SETTING_MAIN_SETTING,
                Aliases.MODELING_REFLECTION_SETTING_OPTION_SETTING,
                Aliases.MODELING_REFLECTION_OPTION_SETTING_SET_SKIP_SETUP_CULLING,
                Aliases.MODELING_REFLECTION_MAIN_SETTING_SET_REFLECT_H,
                Aliases.MODELING_REFLECTION_MAIN_SETTING_SET_REFLECT_V,
                Aliases.MODELING_REFLECTION_MAIN_SETTING_PARAMS,
                Aliases.MODELING_REFLECTION_PARAM_SELECTOR_SELECTED,
                Aliases.MODELING_REFLECTION_APPLY);
    }

    private EditorCommandResult editReverseAllKeys(final EditorEditReverseAllKeysRequest request) {
        if (!ReverseAllKeysSupport.hasAllRequiredAliases(modelingCommandResolver)) {
            return new EditorCommandResult(EditorCommandResult.Status.UNAVAILABLE, request.commandId());
        }
        support.requireSimpleUndoSelectors();
        return support.executeModelWideModelingEdit(
                modelingCommandResolver,
                request.commandId(),
                "Reverse All Keys",
                (context, ignoredSelected, groupUndo) -> ReverseAllKeysSupport.reverseInTransaction(
                        support.keyformCallSites(modelingCommandResolver).reverseAllKeys(),
                        context.modelSource(),
                        groupUndo,
                        grid -> support.admitSimpleUndo(groupUndo, "Reverse All Keys", grid),
                        undoItem -> support.callSites(support.resolver())
                                .canvasGroupAdd()
                                .invoke(groupUndo, undoItem),
                        request),
                ReverseAllKeysSupport.requiredAliases());
    }

    private EditorCommandResult autoCreateDeformers(final EditorAutoCreateDeformersRequest request) {
        if (autoDeformerCreator == null) {
            return new EditorCommandResult(EditorCommandResult.Status.UNAVAILABLE, request.commandId());
        }
        support.requireCommonModelingSelectors(
                modelingCommandResolver,
                Aliases.MODELING_ART_MESH_SOURCE_CLASS,
                Aliases.MODELING_CONTROLLABLE_IS_VISIBLE,
                Aliases.MODELING_CONTROLLABLE_ID,
                Aliases.MODELING_ID_STRING);
        final VerifiedCommandSupport.ModelingContext context = support.openModelingContext();
        if (support.isModelingEditing(modelingCommandResolver, context.editMode())) {
            return new EditorCommandResult(EditorCommandResult.Status.INVALID_STATE, request.commandId());
        }
        final Map<ArtMeshId, AutoDeformerSlot> assignments;
        if (!request.slotAssignments().isEmpty()) {
            assignments = request.slotAssignments();
        } else {
            final List<?> selected = support.selectedObjects(modelingCommandResolver, context.editMode());
            final Map<ArtMeshId, AutoDeformerSlot> derived = new LinkedHashMap<>();
            for (Object obj : selected) {
                if (obj == null
                        || !support.callSites(modelingCommandResolver)
                                .modelingArtMeshSourceClass()
                                .isInstance(obj)) {
                    continue;
                }
                if (!request.includeHiddenObjects()
                        && !Boolean.TRUE.equals(support.callSites(modelingCommandResolver)
                                .modelingControllableIsVisible()
                                .invoke(obj))) {
                    continue;
                }
                final Object idObj = support.callSites(modelingCommandResolver)
                        .modelingControllableId()
                        .invoke(obj);
                final Object idVal = idObj == null
                        ? null
                        : support.callSites(modelingCommandResolver)
                                .modelingIdString()
                                .invoke(idObj);
                if (idVal instanceof String idString && !idString.isBlank()) {
                    derived.put(new ArtMeshId(idString), AutoDeformerSlot.FACE);
                }
            }
            assignments = derived;
        }
        if (assignments.isEmpty()) {
            return new EditorCommandResult(EditorCommandResult.Status.INVALID_STATE, request.commandId());
        }
        final AutoCreateDeformersResult result;
        try {
            result = autoDeformerCreator.apply(assignments);
        } catch (UnsupportedOperationException unsupported) {
            return new EditorCommandResult(EditorCommandResult.Status.UNAVAILABLE, request.commandId());
        } catch (IllegalArgumentException | NoSuchElementException invalid) {
            return new EditorCommandResult(EditorCommandResult.Status.INVALID_STATE, request.commandId());
        }
        if (result == null) {
            return new EditorCommandResult(EditorCommandResult.Status.FAILED, request.commandId());
        }
        support.refreshModelingInspector(modelingCommandResolver);
        return new EditorCommandResult(EditorCommandResult.Status.EXECUTED, request.commandId());
    }

    private record RotationDeformerTarget(Object source, Object deformer) {}

    private EditorCommandResult addParameterForRotationDeformer(
            final EditorAddParameterForRotationDeformerRequest request) {
        support.requireResolvable(Aliases.CANVAS_GROUP_ADD);
        support.requireCommonModelingSelectors(
                modelingCommandResolver,
                Aliases.MODELING_EDIT_MODE_BEGIN_EDIT,
                Aliases.MODELING_EDIT_MODE_END_EDIT,
                Aliases.MODELING_ROTATION_DEFORMER_SOURCE_CLASS,
                Aliases.MODELING_DEFORMER_SOURCE_GUID,
                Aliases.MODELING_MODEL_GET_ROTATION_DEFORMER,
                ModelingRotationParameterSelectorContract.MODELING_MODEL_SOURCE_PARAMETER_SOURCE_SET,
                ModelingRotationParameterSelectorContract.MODELING_MODEL_SOURCE_ROOT_PARAMETER_GROUP,
                ModelingRotationParameterSelectorContract.MODELING_MODEL_SOURCE_HANDLER,
                ModelingRotationParameterSelectorContract.MODELING_MODEL_SOURCE_SETUP,
                Aliases.MODELING_MODEL_SOURCE_UPDATE_INSTANCES,
                ModelingRotationParameterSelectorContract.MODELING_PARAMETER_SOURCE_SET_GET_BY_ID,
                ModelingRotationParameterSelectorContract.MODELING_PARAMETER_ID_CTOR,
                ModelingRotationParameterSelectorContract.MODELING_PARAMETER_SOURCE_CTOR,
                ModelingRotationParameterSelectorContract.MODELING_PARAMETER_SOURCE_TYPE_NORMAL,
                Aliases.MODELING_PARAMETER_GUID,
                ModelingRotationParameterSelectorContract.MODELING_PARAMETER_GROUP_CHILDREN,
                ModelingRotationParameterSelectorContract.MODELING_MODEL_HANDLER_ADD_PARAMETER,
                ModelingScaleSelectorContract.MODELING_CONTROLLABLE_CURRENT_KEYFORM,
                Aliases.MODELING_CONTROLLABLE_GET_HANDLER,
                MultiKeyCommandAliases.MODELING_CONTROLLABLE_HANDLER_CREATE_UNDO_GRID_EDIT,
                Aliases.MODELING_CONTROLLABLE_KEYFORM_GRID,
                Aliases.MODELING_CONTROLLABLE_KEYFORM,
                Aliases.MODELING_KEYFORM_GRID_CONTAINS_PARAMETER,
                MultiKeyCommandAliases.MODELING_KEYFORM_GRID_ADD_KEY,
                MultiKeyCommandAliases.MODELING_KEYFORM_GRID_FIND_KEYFORM,
                Aliases.MODELING_KEYFORM_ON_GRID_FORM_GUID,
                MultiKeyCommandAliases.MODELING_MODEL_PARAMETER_SET,
                MultiKeyCommandAliases.MODELING_PARAMETER_SET_DEEP_COPY,
                MultiKeyCommandAliases.MODELING_PARAMETER_SET_SET_DEFAULT_VALUES,
                MultiKeyCommandAliases.MODELING_PARAMETER_SET_SET_VALUE,
                ModelingScaleSelectorContract.MODELING_ROTATION_DEFORMER_FORM_CLASS,
                ModelingRotationParameterSelectorContract.MODELING_ROTATION_DEFORMER_FORM_GET_ANGLE,
                ModelingRotationParameterSelectorContract.MODELING_ROTATION_DEFORMER_FORM_SET_ANGLE);
        final GeneratedCommandCallSites sites = support.callSites(modelingCommandResolver);
        final boolean useKeyformUtils = sites.hasModelingKeyformUtilsAddKey()
                && sites.hasModelingKeyformUtilsInstanceStaticField()
                && sites.hasNewModelingKeyformUtilsKeyParam();
        if (useKeyformUtils) {
            support.requireCommonModelingSelectors(
                    modelingCommandResolver,
                    ModelingRotationParameterSelectorContract.MODELING_KEYFORM_UTILS_INSTANCE,
                    ModelingRotationParameterSelectorContract.MODELING_KEYFORM_UTILS_ADD_KEY,
                    ModelingRotationParameterSelectorContract.MODELING_KEYFORM_UTILS_KEY_PARAM_CTOR);
        }
        final VerifiedCommandSupport.ModelingContext context = support.openModelingContext();
        if (context.model() == null
                || context.modelSource() == null
                || support.isModelingEditing(modelingCommandResolver, context.editMode())) {
            return new EditorCommandResult(EditorCommandResult.Status.INVALID_STATE, request.commandId());
        }
        final List<?> selected = support.selectedObjects(modelingCommandResolver, context.editMode());
        final List<RotationDeformerTarget> rotationTargets = new ArrayList<>(selected.size());
        for (Object obj : selected) {
            if (!sites.modelingRotationDeformerSourceClass().isInstance(obj)) {
                continue;
            }
            final Object guid = sites.modelingDeformerSourceGuid().invoke(obj);
            if (guid == null) {
                continue;
            }
            final Object deformer = sites.modelingModelGetRotationDeformer().invoke(context.model(), guid);
            if (deformer != null) {
                rotationTargets.add(new RotationDeformerTarget(obj, deformer));
            }
        }
        if (rotationTargets.isEmpty()) {
            return new EditorCommandResult(EditorCommandResult.Status.INVALID_STATE, request.commandId());
        }
        final Object parameterSourceSet =
                sites.modelingModelSourceParameterSourceSet().invoke(context.modelSource());
        if (parameterSourceSet == null) {
            return new EditorCommandResult(EditorCommandResult.Status.INVALID_STATE, request.commandId());
        }
        final Object parameterId = sites.newModelingParameterId().construct(request.parameterId());
        if (sites.modelingParameterSourceSetGetById().invoke(parameterSourceSet, parameterId) != null) {
            return new EditorCommandResult(EditorCommandResult.Status.INVALID_STATE, request.commandId());
        }
        return support.executeModelingEditTransaction(
                modelingCommandResolver,
                context,
                rotationTargets,
                request.commandId(),
                "Add Parameter For Rotation Deformer",
                (ctx, targets, groupUndo) -> {
                    final float[] initialAngles = new float[rotationTargets.size()];
                    for (int i = 0; i < rotationTargets.size(); i++) {
                        final Object currentKeyform = sites.modelingControllableCurrentKeyform()
                                .invoke(rotationTargets.get(i).deformer());
                        if (!sites.modelingRotationDeformerFormClass().isInstance(currentKeyform)) {
                            return false;
                        }
                        initialAngles[i] = ((Number) sites.modelingRotationDeformerFormGetAngle()
                                        .invoke(currentKeyform))
                                .floatValue();
                    }

                    final float angleRange = request.angleRange();
                    final Object normalType =
                            sites.modelingParameterSourceTypeNormalStaticField().readStatic();
                    final Object parameterSource = sites.newModelingParameterSource()
                            .construct(
                                    parameterId,
                                    request.parameterName(),
                                    -angleRange,
                                    angleRange,
                                    0.0f,
                                    "",
                                    null,
                                    normalType);
                    final Object parameterGuid = sites.modelingParameterGuid().invoke(parameterSource);
                    if (parameterGuid == null) {
                        throw new IllegalStateException("Newly constructed CParameterSource has null guid");
                    }

                    final Object rootGroup =
                            sites.modelingModelSourceRootParameterGroup().invoke(ctx.modelSource());
                    if (rootGroup == null) {
                        return false;
                    }
                    final Object rawChildren =
                            sites.modelingParameterGroupChildren().invoke(rootGroup);
                    final int childCount = rawChildren instanceof List<?> children ? children.size() : 0;
                    final int clampedIndex = Math.max(0, Math.min(request.insertIndex(), childCount));
                    final Object modelHandler =
                            sites.modelingModelSourceHandler().invoke(ctx.modelSource());
                    final Object addParamUndo = sites.modelingModelHandlerAddParameter()
                            .invoke(modelHandler, rootGroup, parameterSource, clampedIndex);
                    support.admitUndoable(groupUndo, "Add Parameter For Rotation Deformer", addParamUndo);

                    final Object keyformUtils = useKeyformUtils
                            ? sites.modelingKeyformUtilsInstanceStaticField().readStatic()
                            : null;
                    final Object keyParam = useKeyformUtils
                            ? sites.newModelingKeyformUtilsKeyParam()
                                    .construct(parameterGuid, List.of(0.0f, -angleRange, angleRange))
                            : null;
                    for (RotationDeformerTarget target : rotationTargets) {
                        final Object keyformGrid =
                                sites.modelingControllableKeyformGrid().invoke(target.source());
                        if (keyformGrid == null
                                || Boolean.TRUE.equals(sites.modelingKeyformGridContainsParameter()
                                        .invoke(keyformGrid, parameterGuid))) {
                            return false;
                        }
                        final Object handler =
                                sites.modelingControllableGetHandlerDynM().invoke(target.source());
                        final Object gridUndo = sites.modelingControllableHandlerCreateUndoGridEdit()
                                .invoke(handler, "Add Parameter For Rotation Deformer");
                        support.admitUndoable(groupUndo, "Add Parameter For Rotation Deformer", gridUndo);
                        if (useKeyformUtils) {
                            sites.modelingKeyformUtilsAddKey().invoke(keyformUtils, target.source(), keyParam);
                        } else {
                            sites.modelingKeyformGridAddKey().invoke(keyformGrid, 0.0f, parameterGuid);
                            sites.modelingKeyformGridAddKey().invoke(keyformGrid, -angleRange, parameterGuid);
                            sites.modelingKeyformGridAddKey().invoke(keyformGrid, angleRange, parameterGuid);
                        }
                    }

                    sites.modelingModelSourceSetup().invoke(ctx.modelSource());
                    sites.modelingModelSourceUpdateInstances().invoke(ctx.modelSource());

                    final Object parameterSet =
                            sites.modelingModelParameterSet().invoke(ctx.model());
                    final Object parameterSetCopy =
                            sites.modelingParameterSetDeepCopy().invoke(parameterSet, (Object) null);
                    sites.modelingParameterSetSetDefaultValues().invoke(parameterSetCopy);

                    final float[] keyValues = {-angleRange, 0.0f, angleRange};
                    for (int i = 0; i < rotationTargets.size(); i++) {
                        final Object source = rotationTargets.get(i).source();
                        final float currentAngle = initialAngles[i];
                        final Object keyformGrid =
                                sites.modelingControllableKeyformGrid().invoke(source);
                        for (float paramValue : keyValues) {
                            sites.modelingParameterSetSetValue().invoke(parameterSetCopy, parameterGuid, paramValue);
                            final Object keyformOnGrid =
                                    sites.modelingKeyformGridFindKeyform().invoke(keyformGrid, parameterSetCopy);
                            if (keyformOnGrid == null) {
                                throw new IllegalStateException(
                                        "Keyform not found on grid for parameter value " + paramValue);
                            }
                            final Object formGuid =
                                    sites.modelingKeyformOnGridFormGuidDynM().invoke(keyformOnGrid);
                            final Object keyform =
                                    sites.modelingControllableKeyform().invoke(source, formGuid);
                            if (!sites.modelingRotationDeformerFormClass().isInstance(keyform)) {
                                throw new IllegalStateException(
                                        "Expected rotation deformer keyform for form guid " + formGuid);
                            }
                            sites.modelingRotationDeformerFormSetAngle().invoke(keyform, currentAngle - paramValue);
                        }
                    }
                    return true;
                });
    }

    private static AutoBlend4CornerPropertySupport.CallSites toPropertyCallSites(
            final GeneratedCommandKeyformCallSites bundle) {
        return new AutoBlend4CornerPropertySupport.CallSites(
                bundle.hasModelingDrawableSourceClass() ? bundle.modelingDrawableSourceClass() : null,
                bundle.hasModelingDeformerSourceClass() ? bundle.modelingDeformerSourceClass() : null,
                bundle.hasModelingPartSourceClass() ? bundle.modelingPartSourceClass() : null,
                bundle.hasModelingAliasSourceClass() ? bundle.modelingAliasSourceClass() : null,
                bundle.hasModelingDrawableFormGetOpacity() ? bundle.modelingDrawableFormGetOpacity() : null,
                bundle.hasModelingDrawableFormSetOpacity() ? bundle.modelingDrawableFormSetOpacity() : null,
                bundle.hasModelingDrawableFormGetDrawOrder() ? bundle.modelingDrawableFormGetDrawOrder() : null,
                bundle.hasModelingDrawableFormSetDrawOrder() ? bundle.modelingDrawableFormSetDrawOrder() : null,
                bundle.hasModelingDrawableFormGetMultiplyColor() ? bundle.modelingDrawableFormGetMultiplyColor() : null,
                bundle.hasModelingDrawableFormGetScreenColor() ? bundle.modelingDrawableFormGetScreenColor() : null,
                bundle.hasModelingDeformerFormGetOpacity() ? bundle.modelingDeformerFormGetOpacity() : null,
                bundle.hasModelingDeformerFormSetOpacity() ? bundle.modelingDeformerFormSetOpacity() : null,
                bundle.hasModelingDeformerFormGetMultiplyColor() ? bundle.modelingDeformerFormGetMultiplyColor() : null,
                bundle.hasModelingDeformerFormGetScreenColor() ? bundle.modelingDeformerFormGetScreenColor() : null,
                bundle.hasModelingPartFormGetOpacity() ? bundle.modelingPartFormGetOpacity() : null,
                bundle.hasModelingPartFormSetOpacity() ? bundle.modelingPartFormSetOpacity() : null,
                bundle.hasModelingPartFormGetDrawOrder() ? bundle.modelingPartFormGetDrawOrder() : null,
                bundle.hasModelingPartFormSetDrawOrder() ? bundle.modelingPartFormSetDrawOrder() : null,
                bundle.hasModelingPartFormGetMultiplyColor() ? bundle.modelingPartFormGetMultiplyColor() : null,
                bundle.hasModelingPartFormGetScreenColor() ? bundle.modelingPartFormGetScreenColor() : null,
                bundle.hasModelingAliasFormGetOpacity() ? bundle.modelingAliasFormGetOpacity() : null,
                bundle.hasModelingAliasFormSetOpacity() ? bundle.modelingAliasFormSetOpacity() : null,
                bundle.hasModelingAliasFormGetDrawOrder() ? bundle.modelingAliasFormGetDrawOrder() : null,
                bundle.hasModelingAliasFormSetDrawOrder() ? bundle.modelingAliasFormSetDrawOrder() : null,
                bundle.hasModelingAliasFormGetMultiplyColor() ? bundle.modelingAliasFormGetMultiplyColor() : null,
                bundle.hasModelingAliasFormGetScreenColor() ? bundle.modelingAliasFormGetScreenColor() : null,
                bundle.hasModelingFloatColorGetR() ? bundle.modelingFloatColorGetR() : null,
                bundle.hasModelingFloatColorGetG() ? bundle.modelingFloatColorGetG() : null,
                bundle.hasModelingFloatColorGetB() ? bundle.modelingFloatColorGetB() : null,
                bundle.hasModelingFloatColorGetA() ? bundle.modelingFloatColorGetA() : null,
                bundle.hasModelingFloatColorSetR() ? bundle.modelingFloatColorSetR() : null,
                bundle.hasModelingFloatColorSetG() ? bundle.modelingFloatColorSetG() : null,
                bundle.hasModelingFloatColorSetB() ? bundle.modelingFloatColorSetB() : null,
                bundle.hasModelingFloatColorSetA() ? bundle.modelingFloatColorSetA() : null,
                bundle.hasModelingFloatColorClamp() ? bundle.modelingFloatColorClamp() : null,
                bundle.hasModelingControllableKeyformGrid() ? bundle.modelingControllableKeyformGrid() : null,
                bundle.hasModelingControllableKeyform() ? bundle.modelingControllableKeyform() : null,
                bundle.hasModelingKeyformGridKeyformsOnGrid() ? bundle.modelingKeyformGridKeyformsOnGrid() : null,
                bundle.hasModelingKeyformOnGridFormGuid() ? bundle.modelingKeyformOnGridFormGuid() : null,
                bundle.hasModelingKeyformOnGridAccessKey() ? bundle.modelingKeyformOnGridAccessKey() : null,
                bundle.hasModelingKeyformGridAccessKeyKeys() ? bundle.modelingKeyformGridAccessKeyKeys() : null,
                bundle.hasModelingKeyOnParameterGuid() ? bundle.modelingKeyOnParameterGuid() : null,
                bundle.hasModelingKeyOnParameterValue() ? bundle.modelingKeyOnParameterValue() : null,
                bundle.hasModelingParameterGuid() ? bundle.modelingParameterGuid() : null,
                bundle.hasModelingParameterMinValue() ? bundle.modelingParameterMinValue() : null,
                bundle.hasModelingParameterMaxValue() ? bundle.modelingParameterMaxValue() : null,
                bundle.hasModelingParameterDefaultValue() ? bundle.modelingParameterDefaultValue() : null);
    }

    private static Method resolveCollectionAddMethod() {
        try {
            return HostHandleBinder.publicMethod(Collection.class, "add", Object.class);
        } catch (NoSuchMethodException e) {
            throw new ExceptionInInitializerError(e);
        }
    }

    private static void addToCollection(final Collection<?> collection, final Object element) {
        try {
            HostHandleBinder.invokeMethod(COLLECTION_ADD, collection, element);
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
