package dev.turboism.adapter.cubism.command;

import dev.turboism.adapter.cubism.command.VerifiedTypedEditorCommandOperations.Aliases;
import dev.turboism.adapter.cubism.command.keyform.AutoBlend4CornerPropertySupport;
import dev.turboism.adapter.cubism.command.keyform.ExtendedInterpolationEditSupport;
import dev.turboism.adapter.cubism.command.keyform.ReverseAllKeysSupport;
import dev.turboism.adapter.cubism.command.modeling.EditorCommandLifecycleHooks;
import dev.turboism.adapter.cubism.command.modeling.ModelingRotationParameterSelectorContract;
import dev.turboism.adapter.cubism.command.modeling.ModelingScaleSelectorContract;
import dev.turboism.adapter.cubism.command.modeling.RotationDeformerParameterCreationSupport;
import dev.turboism.adapter.cubism.command.multikey.MultiKeyCommandAliases;
import dev.turboism.adapter.cubism.command.multikey.VerifiedModelingMultiKeyCommandExecutor;
import dev.turboism.adapter.cubism.editor.parameter.ParameterStructureLifecycleEvents;
import dev.turboism.adapter.cubism.editor.parameter.ParameterStructureVetoedException;
import dev.turboism.core.event.DeferredSemanticLifecycleScope;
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
import dev.turboism.sdk.cubism.event.ParameterStructureLifecycleEvent;
import dev.turboism.sdk.cubism.id.ArtMeshId;
import dev.turboism.sdk.cubism.id.ParameterId;
import dev.turboism.sdk.cubism.model.AutoCreateDeformersResult;
import dev.turboism.sdk.cubism.model.AutoDeformerSlot;
import dev.turboism.sdk.cubism.model.ModelObjectOperationException;
import dev.turboism.sdk.cubism.modeling.ModelingCommandLifecycleEvent;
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
import java.util.Optional;
import java.util.Set;
import java.util.function.Function;
import java.util.function.Supplier;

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

    static final String MODELING_EXTENDED_INTERP_EXTENSION_CLASS =
            ExtendedInterpolationEditSupport.MODELING_EXTENDED_INTERP_EXTENSION_CLASS;
    static final String MODELING_CONTROLLABLE_HANDLER_UNDO_ADD_REMOVE_EXTENSION_CTOR =
            ExtendedInterpolationEditSupport.MODELING_CONTROLLABLE_HANDLER_UNDO_ADD_REMOVE_EXTENSION_CTOR;
    static final String MODELING_UNDOABLE_ADD_LISTENER =
            ExtendedInterpolationEditSupport.MODELING_UNDOABLE_ADD_LISTENER;
    static final String MODELING_UNDO_LISTENER_CLASS = ExtendedInterpolationEditSupport.MODELING_UNDO_LISTENER_CLASS;

    private static final Method COLLECTION_ADD = resolveCollectionAddMethod();

    private final VerifiedCommandSupport support;
    private final VerifiedMemberResolver modelingCommandResolver;
    private final Function<Map<ArtMeshId, AutoDeformerSlot>, AutoCreateDeformersResult> autoDeformerCreator;
    private final VerifiedModelingMultiKeyCommandExecutor multiKeyExecutor;
    private volatile EditorCommandLifecycleHooks.ModelingCommandLifecycle modelingCommandLifecycle;
    private volatile ParameterStructureLifecycleEvents parameterStructureLifecycleEvents;
    private volatile Supplier<String> modelIdentitySupplier;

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

    void bindModelingCommandLifecycle(final EditorCommandLifecycleHooks.ModelingCommandLifecycle lifecycle) {
        this.modelingCommandLifecycle = lifecycle;
    }

    void bindParameterStructureLifecycleEvents(
            final ParameterStructureLifecycleEvents events, final Supplier<String> modelIdentitySupplier) {
        this.parameterStructureLifecycleEvents = Objects.requireNonNull(events, "events");
        this.modelIdentitySupplier = modelIdentitySupplier;
    }

    private EditorCommandResult executeWithModelingLifecycle(
            final ModelingCommandLifecycleEvent.Operation operation,
            final Optional<String> detail,
            final String commandId,
            final Supplier<EditorCommandResult> action) {
        return EditorCommandLifecycleHooks.executeWithModelingLifecycle(
                modelingCommandLifecycle, operation, detail, commandId, action);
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
            case AUTO_BLEND_4_CORNER -> {
                final EditorAutoBlend4CornerRequest req = (EditorAutoBlend4CornerRequest) request;
                yield executeWithModelingLifecycle(
                        ModelingCommandLifecycleEvent.Operation.AUTO_BLEND_4_CORNER,
                        Optional.of("targetScope=" + req.targetScope()),
                        request.commandId(),
                        () -> autoBlend4Corner(req));
            }
            case EDIT_EXTENSION_INTERPOLATION -> {
                final EditorEditExtensionInterpolationRequest req = (EditorEditExtensionInterpolationRequest) request;
                yield executeWithModelingLifecycle(
                        ModelingCommandLifecycleEvent.Operation.EDIT_EXTENSION_INTERPOLATION,
                        Optional.of("parameterId=" + req.parameterId()),
                        request.commandId(),
                        () -> editExtensionInterpolation(req));
            }
            case INVERSION_OF_MOVEMENT -> {
                final EditorInversionOfMovementRequest req = (EditorInversionOfMovementRequest) request;
                yield executeWithModelingLifecycle(
                        ModelingCommandLifecycleEvent.Operation.INVERSION_OF_MOVEMENT,
                        Optional.of("parameters=" + req.parameterIds().size()),
                        request.commandId(),
                        () -> inversionOfMovement(req));
            }
            case EDIT_REVERSE_ALL_KEYS ->
                executeWithModelingLifecycle(
                        ModelingCommandLifecycleEvent.Operation.EDIT_REVERSE_ALL_KEYS,
                        Optional.empty(),
                        request.commandId(),
                        () -> editReverseAllKeys((EditorEditReverseAllKeysRequest) request));
            case EDIT_MULTIKEY ->
                executeWithModelingLifecycle(
                        ModelingCommandLifecycleEvent.Operation.EDIT_MULTIKEY,
                        Optional.empty(),
                        request.commandId(),
                        () -> multiKeyExecutor.editMultiKey((EditorEditMultiKeyRequest) request));
            case EDIT_MULTIKEY_FOR_ARTPATH ->
                executeWithModelingLifecycle(
                        ModelingCommandLifecycleEvent.Operation.EDIT_MULTIKEY_FOR_ARTPATH,
                        Optional.empty(),
                        request.commandId(),
                        () -> multiKeyExecutor.editMultiKeyForArtPath((EditorEditMultiKeyForArtPathRequest) request));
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
        if (!ExtendedInterpolationEditSupport.hasAllRequiredAliases(modelingCommandResolver)) {
            return new EditorCommandResult(EditorCommandResult.Status.UNAVAILABLE, request.commandId());
        }
        support.requireCommonModelingSelectors(
                modelingCommandResolver, ExtendedInterpolationEditSupport.requiredAliases());
        support.requireResolvable(Aliases.CANVAS_GROUP_ADD);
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
        final Object helper =
                modelingSites.modelingExtendedInterpInstanceStaticField().readStatic();
        if (helper == null) {
            return new EditorCommandResult(EditorCommandResult.Status.UNAVAILABLE, request.commandId());
        }
        final GeneratedCommandKeyformCallSites keyformSites = support.keyformCallSites(modelingCommandResolver);
        final ExtendedInterpolationEditSupport.CallSites callSites = new ExtendedInterpolationEditSupport.CallSites(
                modelingSites.modelingControllableGetExtensions(),
                keyformSites.modelingExtendedInterpExtensionClass(),
                keyformSites.modelingExtendedInterpAddUndo(),
                keyformSites.modelingExtendedInterpSyncObjects(),
                modelingSites.modelingExtendedInterpApply(),
                keyformSites.modelingControllableGetHandler(),
                keyformSites.modelingControllableHandlerCreateUndoGridEdit(),
                keyformSites.modelingControllableHandlerUndoAddRemoveExtensionCtor(),
                keyformSites.modelingUndoableAddListener(),
                keyformSites.modelingModelSourceUpdateInstances());
        return support.executeModelingEditTransaction(
                modelingCommandResolver,
                context,
                controllables,
                request.commandId(),
                "Edit Extension Interpolation",
                (ctx, targets, groupUndo) -> ExtendedInterpolationEditSupport.applyInTransaction(
                        modelingCommandResolver,
                        callSites,
                        ctx.modelSource(),
                        helper,
                        targets,
                        groupUndo,
                        paramGuid,
                        hostType,
                        request.divisionCount(),
                        request.radius(),
                        undoItem -> support.admitUndoable(groupUndo, "Edit Extension Interpolation", undoItem)));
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
        } catch (ModelObjectOperationException opFailure) {
            final EditorCommandResult.Status status =
                    switch (opFailure.code()) {
                        case CONFLICT -> EditorCommandResult.Status.REJECTED;
                        case UNAVAILABLE -> EditorCommandResult.Status.UNAVAILABLE;
                        case INVALID_REQUEST, NOT_FOUND, STALE -> EditorCommandResult.Status.INVALID_STATE;
                        default -> EditorCommandResult.Status.FAILED;
                    };
            return new EditorCommandResult(status, request.commandId());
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

    private EditorCommandResult addParameterForRotationDeformer(
            final EditorAddParameterForRotationDeformerRequest request) {
        support.requireResolvable(Aliases.CANVAS_GROUP_ADD);
        support.requireCommonModelingSelectors(
                modelingCommandResolver, ModelingRotationParameterSelectorContract.coreSelectors());
        support.requireCommonModelingSelectors(
                modelingCommandResolver,
                Aliases.MODELING_EDIT_MODE_BEGIN_EDIT,
                Aliases.MODELING_EDIT_MODE_END_EDIT,
                Aliases.MODELING_ROTATION_DEFORMER_SOURCE_CLASS,
                Aliases.MODELING_DEFORMER_SOURCE_GUID,
                Aliases.MODELING_MODEL_GET_ROTATION_DEFORMER,
                Aliases.MODELING_MODEL_SOURCE_UPDATE_INSTANCES,
                Aliases.MODELING_PARAMETER_GUID,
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
                ModelingScaleSelectorContract.MODELING_ROTATION_DEFORMER_FORM_CLASS);
        final GeneratedCommandCallSites sites = support.callSites(modelingCommandResolver);
        final boolean useKeyformUtils = sites.hasModelingKeyformUtilsAddKey()
                && sites.hasModelingKeyformUtilsInstanceStaticField()
                && sites.hasNewModelingKeyformUtilsKeyParam();
        if (useKeyformUtils) {
            support.requireCommonModelingSelectors(
                    modelingCommandResolver, ModelingRotationParameterSelectorContract.keyformUtilsSelectors());
        }
        final VerifiedCommandSupport.ModelingContext context = support.openModelingContext();
        if (context.model() == null
                || context.modelSource() == null
                || support.isModelingEditing(modelingCommandResolver, context.editMode())) {
            return new EditorCommandResult(EditorCommandResult.Status.INVALID_STATE, request.commandId());
        }
        final RotationDeformerParameterCreationSupport.HostCallSites hostSites =
                toRotationParameterCallSites(sites, useKeyformUtils);
        final List<RotationDeformerParameterCreationSupport.RotationDeformerTarget> rotationTargets =
                RotationDeformerParameterCreationSupport.collectTargets(
                        support.selectedObjects(modelingCommandResolver, context.editMode()),
                        context.model(),
                        hostSites);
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
        final Supplier<EditorCommandResult> writeAction = () -> support.executeModelingEditTransaction(
                modelingCommandResolver,
                context,
                rotationTargets,
                request.commandId(),
                "Add Parameter For Rotation Deformer",
                (ctx, targets, groupUndo) -> RotationDeformerParameterCreationSupport.executeTransaction(
                        request,
                        ctx.model(),
                        ctx.modelSource(),
                        parameterId,
                        rotationTargets,
                        hostSites,
                        undoable -> support.admitUndoable(groupUndo, "Add Parameter For Rotation Deformer", undoable)));
        final ParameterStructureLifecycleEvents events = parameterStructureLifecycleEvents;
        if (events != null) {
            final String modelIdentity = resolveModelIdentity(context.modelSource());
            try {
                return events.runVetoedLifecycle(
                        ParameterStructureLifecycleEvent.Operation.CREATE_PARAMETER,
                        modelIdentity,
                        List.of(new ParameterId(request.parameterId())),
                        Optional.empty(),
                        Optional.empty(),
                        Optional.empty(),
                        "Add Parameter For Rotation Deformer",
                        writeAction,
                        result -> result != null && result.executed());
            } catch (final ParameterStructureVetoedException vetoed) {
                return new EditorCommandResult(EditorCommandResult.Status.REJECTED, request.commandId());
            }
        }
        return DeferredSemanticLifecycleScope.enterIfPresent(
                writeAction, result -> result != null && result.executed());
    }

    private static RotationDeformerParameterCreationSupport.HostCallSites toRotationParameterCallSites(
            final GeneratedCommandCallSites sites, final boolean useKeyformUtils) {
        return new RotationDeformerParameterCreationSupport.HostCallSites(
                sites.modelingRotationDeformerSourceClass(),
                sites.modelingDeformerSourceGuid(),
                sites.modelingModelGetRotationDeformer(),
                sites.modelingControllableCurrentKeyform(),
                sites.modelingRotationDeformerFormClass(),
                sites.modelingRotationDeformerFormGetAngle(),
                sites.modelingRotationDeformerFormSetAngle(),
                sites.modelingParameterSourceTypeNormalStaticField(),
                sites.newModelingParameterSource(),
                sites.modelingParameterGuid(),
                sites.modelingModelSourceRootParameterGroup(),
                sites.modelingParameterGroupChildren(),
                sites.modelingModelSourceHandler(),
                sites.modelingModelHandlerAddParameter(),
                sites.modelingControllableKeyformGrid(),
                sites.modelingKeyformGridContainsParameter(),
                sites.modelingControllableGetHandlerDynM(),
                sites.modelingControllableHandlerCreateUndoGridEdit(),
                sites.modelingKeyformGridAddKey(),
                sites.modelingModelSourceSetup(),
                sites.modelingModelSourceUpdateInstances(),
                sites.modelingModelParameterSet(),
                sites.modelingParameterSetDeepCopy(),
                sites.modelingParameterSetSetDefaultValues(),
                sites.modelingParameterSetSetValue(),
                sites.modelingKeyformGridFindKeyform(),
                sites.modelingKeyformOnGridFormGuidDynM(),
                sites.modelingControllableKeyform(),
                useKeyformUtils,
                useKeyformUtils ? sites.modelingKeyformUtilsInstanceStaticField() : null,
                useKeyformUtils ? sites.newModelingKeyformUtilsKeyParam() : null,
                useKeyformUtils ? sites.modelingKeyformUtilsAddKey() : null);
    }

    private String resolveModelIdentity(final Object modelSource) {
        final Supplier<String> supplier = this.modelIdentitySupplier;
        if (supplier != null) {
            try {
                final String identity = supplier.get();
                if (identity != null && !identity.isBlank()) {
                    return identity;
                }
            } catch (final RuntimeException ignored) {
                // Fall back to process-local model identity when the canonical supplier is unavailable.
            }
        }
        return "editor-model:" + Integer.toHexString(System.identityHashCode(modelSource));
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
