package dev.turboism.adapter.cubism.command;

import dev.turboism.adapter.cubism.command.VerifiedTypedEditorCommandOperations.Aliases;
import dev.turboism.core.reflect.HostHandleBinder;
import dev.turboism.mapping.verification.EditorCommandModelingVerificationManifest;
import dev.turboism.mapping.verification.VerifiedCallSiteBundle;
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
import java.util.Optional;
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

    private static final float KEY_VALUE_EPSILON = 1e-4f;
    private static final int DRAW_ORDER_MIN = 0;
    private static final int DRAW_ORDER_MAX = 1000;

    private final VerifiedCommandSupport support;
    private final VerifiedMemberResolver modelingCommandResolver;
    private final Function<Map<ArtMeshId, AutoDeformerSlot>, AutoCreateDeformersResult> autoDeformerCreator;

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
        final boolean blendGeometry = request.blendMesh() || request.blendDeformer();
        final boolean blendDrawableProps = request.blendOpacity() || request.blendDrawOrder();
        if (blendDrawableProps) {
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
        if (blendDrawableProps) {
            requiredAliases.addAll(List.of(
                    Aliases.MODELING_PARAMETER_GUID,
                    Aliases.MODELING_PARAMETER_MIN_VALUE,
                    Aliases.MODELING_PARAMETER_MAX_VALUE,
                    Aliases.MODELING_PARAMETER_DEFAULT_VALUE,
                    Aliases.MODELING_DRAWABLE_SOURCE_CLASS,
                    Aliases.MODELING_CONTROLLABLE_KEYFORM_GRID,
                    Aliases.MODELING_CONTROLLABLE_KEYFORM,
                    Aliases.MODELING_KEYFORM_GRID_KEYFORMS_ON_GRID,
                    Aliases.MODELING_KEYFORM_ON_GRID_ACCESS_KEY,
                    Aliases.MODELING_KEYFORM_ON_GRID_FORM_GUID,
                    Aliases.MODELING_KEYFORM_GRID_ACCESS_KEY_KEYS,
                    Aliases.MODELING_KEY_ON_PARAMETER_GUID,
                    Aliases.MODELING_KEY_ON_PARAMETER_VALUE,
                    Aliases.MODELING_DRAWABLE_FORM_GET_OPACITY,
                    Aliases.MODELING_DRAWABLE_FORM_SET_OPACITY,
                    Aliases.MODELING_DRAWABLE_FORM_GET_DRAW_ORDER,
                    Aliases.MODELING_DRAWABLE_FORM_SET_DRAW_ORDER));
        }
        final VerifiedCommandSupport.ModelingEditAction action = (context, selected, groupUndo) -> {
            try (VerifiedCallSiteBundle bundle = new VerifiedCallSiteBundle(modelingCommandResolver)) {
                final Object rawParameters = bundle.bind(Aliases.MODELING_MODEL_SOURCE_ALL_PARAMETERS)
                        .invoke(context.modelSource());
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

                final Object setting = bundle.bindConstructor(Aliases.MODELING_AUTO_BLEND_SETTING_CTOR)
                        .construct(context.editMode(), availableParams);
                final Object paramGroup = bundle.bind(Aliases.MODELING_AUTO_BLEND_SETTING_PARAM_GROUP)
                        .invoke(setting);
                final Object param1 = bundle.bind(Aliases.MODELING_AUTO_BLEND_PARAM_GROUP_PARAM1)
                        .invoke(paramGroup);
                final Object param2 = bundle.bind(Aliases.MODELING_AUTO_BLEND_PARAM_GROUP_PARAM2)
                        .invoke(paramGroup);
                final VerifiedMethodCallSite setParamSelection =
                        bundle.bind(Aliases.MODELING_AUTO_BLEND_PARAM_SELECTION_SET);
                setParamSelection.invoke(param1, resolvedParam1);
                setParamSelection.invoke(param2, resolvedParam2);

                final Object baseGroup = bundle.bind(Aliases.MODELING_AUTO_BLEND_SETTING_BASE_GROUP)
                        .invoke(setting);
                final String baseTypeAlias =
                        switch (request.baseType()) {
                            case USE_DEFAULT_VALUE_OF_PARAM -> Aliases.MODELING_AUTO_BLEND_BASE_TYPE_USE_DEFAULT_VALUE;
                            case USE_CENTER_OF_PARAM -> Aliases.MODELING_AUTO_BLEND_BASE_TYPE_USE_CENTER;
                        };
                final Object baseType = bundle.bindStaticField(baseTypeAlias).readStatic();
                bundle.bind(Aliases.MODELING_AUTO_BLEND_BASE_GROUP_SET_BASE_SELECTION)
                        .invoke(baseGroup, baseType);

                final Object optionGroup = bundle.bind(Aliases.MODELING_AUTO_BLEND_SETTING_OPTION_GROUP)
                        .invoke(setting);
                final String targetTypeAlias =
                        switch (request.targetScope()) {
                            case SELECTED_OBJECT -> Aliases.MODELING_AUTO_BLEND_TARGET_TYPE_SELECTED_OBJECT;
                            case ALL_OBJECT -> Aliases.MODELING_AUTO_BLEND_TARGET_TYPE_ALL_OBJECT;
                            case ALL_DRAWABLE -> Aliases.MODELING_AUTO_BLEND_TARGET_TYPE_ALL_DRAWABLE;
                            case ALL_DEFORMER -> Aliases.MODELING_AUTO_BLEND_TARGET_TYPE_ALL_DEFORMER;
                        };
                final Object targetType =
                        bundle.bindStaticField(targetTypeAlias).readStatic();
                bundle.bind(Aliases.MODELING_AUTO_BLEND_OPTION_GROUP_SET_TARGET_TYPE)
                        .invoke(optionGroup, targetType);
                bundle.bind(Aliases.MODELING_AUTO_BLEND_OPTION_GROUP_SET_IGNORE_LOCKED)
                        .invoke(optionGroup, request.ignoreLocked());
                bundle.bind(Aliases.MODELING_AUTO_BLEND_OPTION_GROUP_SET_IGNORE_INVISIBLE)
                        .invoke(optionGroup, request.ignoreInvisible());

                final Object targetKeyGroup = bundle.bind(Aliases.MODELING_AUTO_BLEND_SETTING_TARGET_KEY_GROUP)
                        .invoke(setting);
                bundle.bind(Aliases.MODELING_AUTO_BLEND_TARGET_KEY_GROUP_SET_TOP_LEFT)
                        .invoke(targetKeyGroup, request.applyTopLeft());
                bundle.bind(Aliases.MODELING_AUTO_BLEND_TARGET_KEY_GROUP_SET_TOP_RIGHT)
                        .invoke(targetKeyGroup, request.applyTopRight());
                bundle.bind(Aliases.MODELING_AUTO_BLEND_TARGET_KEY_GROUP_SET_BOTTOM_LEFT)
                        .invoke(targetKeyGroup, request.applyBottomLeft());
                bundle.bind(Aliases.MODELING_AUTO_BLEND_TARGET_KEY_GROUP_SET_BOTTOM_RIGHT)
                        .invoke(targetKeyGroup, request.applyBottomRight());

                final Object instance = bundle.bindStaticField(Aliases.MODELING_AUTO_BLEND_INSTANCE)
                        .readStatic();
                final Object editData = bundle.bind(Aliases.MODELING_AUTO_BLEND_SETUP_EDIT_DATA)
                        .invoke(instance, setting, context.editMode(), null);
                if (editData == null) {
                    return false;
                }
                final Object rawTargetObjects = bundle.bind(Aliases.MODELING_AUTO_BLEND_EDIT_DATA_TARGET_OBJECTS)
                        .invoke(editData);
                if (!(rawTargetObjects instanceof List<?> targetObjects) || targetObjects.isEmpty()) {
                    return false;
                }
                final List<Object> resolvedTargets = new ArrayList<>(targetObjects);

                boolean geometryApplied = false;
                if (blendGeometry) {
                    final VerifiedClassCheck drawableClass = bundle.bindClass(Aliases.MODELING_DRAWABLE_SOURCE_CLASS);
                    final VerifiedClassCheck deformerClass = bundle.bindClass(Aliases.MODELING_DEFORMER_SOURCE_CLASS);
                    for (Iterator<?> it = targetObjects.iterator(); it.hasNext(); ) {
                        final Object target = it.next();
                        if (target == null) {
                            it.remove();
                        } else if (!request.blendMesh() && drawableClass.isInstance(target)) {
                            it.remove();
                        } else if (!request.blendDeformer() && deformerClass.isInstance(target)) {
                            it.remove();
                        }
                    }
                    if (!targetObjects.isEmpty()) {
                        if (groupUndo == null) {
                            throw new IllegalStateException("Active GroupUndo is required before Auto Blend 4 Corner");
                        }
                        final VerifiedMethodCallSite getHandler =
                                bundle.bind(Aliases.MODELING_CONTROLLABLE_GET_HANDLER);
                        final VerifiedMethodCallSite createUndoKeyformEdit =
                                bundle.bind(Aliases.MODELING_CONTROLLABLE_HANDLER_CREATE_UNDO_KEYFORM_EDIT);
                        try (VerifiedCallSiteBundle supportBundle = new VerifiedCallSiteBundle(support.resolver())) {
                            final VerifiedMethodCallSite canvasGroupAdd = supportBundle.bind(Aliases.CANVAS_GROUP_ADD);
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
                        bundle.bind(Aliases.MODELING_AUTO_BLEND_APPLY_4_CORNER)
                                .invoke(instance, setting, context.editMode(), editData, groupUndo);
                        geometryApplied = true;
                    }
                }

                int updatedCorners = 0;
                if (blendDrawableProps) {
                    updatedCorners = applyDrawableProperty4CornerBlend(
                            bundle, resolvedTargets, resolvedParam1, resolvedParam2, request, groupUndo);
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
            final VerifiedCallSiteBundle bundle,
            final List<?> availableParams,
            final String parameter1Id,
            final String parameter2Id) {
        final Object param1;
        final Object param2;
        if (parameter1Id != null || parameter2Id != null) {
            final VerifiedMethodCallSite getParamId = bundle.bind(Aliases.MODELING_PARAMETER_ID);
            final VerifiedMethodCallSite idString = bundle.bind(Aliases.MODELING_ID_STRING);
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

    private int applyDrawableProperty4CornerBlend(
            final VerifiedCallSiteBundle bundle,
            final List<?> targetObjects,
            final Object param1,
            final Object param2,
            final EditorAutoBlend4CornerRequest request,
            final Object groupUndo) {
        final VerifiedMethodCallSite getParamGuid = bundle.bind(Aliases.MODELING_PARAMETER_GUID);
        final Object guid1 = getParamGuid.invoke(param1);
        final Object guid2 = getParamGuid.invoke(param2);
        if (guid1 == null || guid2 == null) {
            return 0;
        }
        final VerifiedMethodCallSite getMinValue = bundle.bind(Aliases.MODELING_PARAMETER_MIN_VALUE);
        final VerifiedMethodCallSite getMaxValue = bundle.bind(Aliases.MODELING_PARAMETER_MAX_VALUE);
        final VerifiedMethodCallSite getDefaultValue = bundle.bind(Aliases.MODELING_PARAMETER_DEFAULT_VALUE);
        final float min1 = (Float) getMinValue.invoke(param1);
        final float max1 = (Float) getMaxValue.invoke(param1);
        final float def1 = (Float) getDefaultValue.invoke(param1);
        final float min2 = (Float) getMinValue.invoke(param2);
        final float max2 = (Float) getMaxValue.invoke(param2);
        final float def2 = (Float) getDefaultValue.invoke(param2);
        final float base1 = request.baseType() == EditorAutoBlend4CornerRequest.BaseType.USE_CENTER_OF_PARAM
                ? (min1 + max1) / 2f
                : def1;
        final float base2 = request.baseType() == EditorAutoBlend4CornerRequest.BaseType.USE_CENTER_OF_PARAM
                ? (min2 + max2) / 2f
                : def2;

        final float[][] corners = {
            {request.applyTopLeft() ? 1f : 0f, min1, max2},
            {request.applyTopRight() ? 1f : 0f, max1, max2},
            {request.applyBottomLeft() ? 1f : 0f, min1, min2},
            {request.applyBottomRight() ? 1f : 0f, max1, min2}
        };

        final VerifiedClassCheck drawableClass = bundle.bindClass(Aliases.MODELING_DRAWABLE_SOURCE_CLASS);
        final VerifiedMethodCallSite getKeyformGrid = bundle.bind(Aliases.MODELING_CONTROLLABLE_KEYFORM_GRID);
        final VerifiedMethodCallSite getKeyform = bundle.bind(Aliases.MODELING_CONTROLLABLE_KEYFORM);
        final VerifiedMethodCallSite getKeyformsOnGrid = bundle.bind(Aliases.MODELING_KEYFORM_GRID_KEYFORMS_ON_GRID);
        final VerifiedMethodCallSite getAccessKey = bundle.bind(Aliases.MODELING_KEYFORM_ON_GRID_ACCESS_KEY);
        final VerifiedMethodCallSite getFormGuid = bundle.bind(Aliases.MODELING_KEYFORM_ON_GRID_FORM_GUID);
        final VerifiedMethodCallSite getAccessKeyKeys = bundle.bind(Aliases.MODELING_KEYFORM_GRID_ACCESS_KEY_KEYS);
        final VerifiedMethodCallSite getKeyParamGuid = bundle.bind(Aliases.MODELING_KEY_ON_PARAMETER_GUID);
        final VerifiedMethodCallSite getKeyParamValue = bundle.bind(Aliases.MODELING_KEY_ON_PARAMETER_VALUE);
        final VerifiedMethodCallSite getOpacity = bundle.bind(Aliases.MODELING_DRAWABLE_FORM_GET_OPACITY);
        final VerifiedMethodCallSite setOpacity = bundle.bind(Aliases.MODELING_DRAWABLE_FORM_SET_OPACITY);
        final VerifiedMethodCallSite getDrawOrder = bundle.bind(Aliases.MODELING_DRAWABLE_FORM_GET_DRAW_ORDER);
        final VerifiedMethodCallSite setDrawOrder = bundle.bind(Aliases.MODELING_DRAWABLE_FORM_SET_DRAW_ORDER);

        int updated = 0;
        for (Object obj : targetObjects) {
            if (obj == null || !drawableClass.isInstance(obj)) {
                continue;
            }
            final Object grid = getKeyformGrid.invoke(obj);
            if (grid == null) {
                continue;
            }
            final Object rawEntries = getKeyformsOnGrid.invoke(grid);
            if (!(rawEntries instanceof List<?> entries) || entries.isEmpty()) {
                continue;
            }
            final Map<Map<Object, Integer>, List<GridCoordinateEntry>> slices = new LinkedHashMap<>();
            for (Object entry : entries) {
                if (entry == null) {
                    continue;
                }
                final Object accessKey = getAccessKey.invoke(entry);
                final Object formGuid = getFormGuid.invoke(entry);
                if (accessKey == null || formGuid == null) {
                    continue;
                }
                final Object rawKeys = getAccessKeyKeys.invoke(accessKey);
                if (!(rawKeys instanceof List<?> keys)) {
                    continue;
                }
                Float v1 = null;
                Float v2 = null;
                final Map<Object, Integer> otherSlice = new LinkedHashMap<>();
                for (Object key : keys) {
                    if (key == null) {
                        continue;
                    }
                    final Object kGuid = getKeyParamGuid.invoke(key);
                    final float kVal = (Float) getKeyParamValue.invoke(key);
                    if (Objects.equals(guid1, kGuid)) {
                        v1 = kVal;
                    } else if (Objects.equals(guid2, kGuid)) {
                        v2 = kVal;
                    } else if (kGuid != null) {
                        otherSlice.put(kGuid, Math.round(kVal * 10_000f));
                    }
                }
                if (v1 != null && v2 != null) {
                    slices.computeIfAbsent(otherSlice, ignored -> new ArrayList<>())
                            .add(new GridCoordinateEntry(v1, v2, formGuid));
                }
            }
            for (List<GridCoordinateEntry> slice : slices.values()) {
                final Object centerGuid = findFormGuidAt(slice, base1, base2);
                if (centerGuid == null) {
                    continue;
                }
                final Object centerForm = getKeyform.invoke(obj, centerGuid);
                if (centerForm == null) {
                    continue;
                }
                for (float[] corner : corners) {
                    if (corner[0] == 0f) {
                        continue;
                    }
                    final float c1 = corner[1];
                    final float c2 = corner[2];
                    final Object edge1Guid = findFormGuidAt(slice, c1, base2);
                    final Object edge2Guid = findFormGuidAt(slice, base1, c2);
                    final Object cornerGuid = findFormGuidAt(slice, c1, c2);
                    if (edge1Guid == null || edge2Guid == null || cornerGuid == null) {
                        continue;
                    }
                    final Object edge1Form = getKeyform.invoke(obj, edge1Guid);
                    final Object edge2Form = getKeyform.invoke(obj, edge2Guid);
                    final Object cornerForm = getKeyform.invoke(obj, cornerGuid);
                    if (edge1Form == null || edge2Form == null || cornerForm == null) {
                        continue;
                    }
                    support.admitSimpleUndo(groupUndo, "Auto Blend 4 Corner", cornerForm);
                    if (request.blendOpacity()) {
                        final float centerOp = (Float) getOpacity.invoke(centerForm);
                        final float edge1Op = (Float) getOpacity.invoke(edge1Form);
                        final float edge2Op = (Float) getOpacity.invoke(edge2Form);
                        final float targetOp = Math.max(0.0f, Math.min(1.0f, edge1Op + edge2Op - centerOp));
                        setOpacity.invoke(cornerForm, targetOp);
                        final float actualOp = (Float) getOpacity.invoke(cornerForm);
                        if (Math.abs(actualOp - targetOp) > KEY_VALUE_EPSILON) {
                            throw new IllegalStateException(
                                    "4-corner opacity readback mismatch: expected=" + targetOp + " actual=" + actualOp);
                        }
                    }
                    if (request.blendDrawOrder()) {
                        final int centerOrder = (Integer) getDrawOrder.invoke(centerForm);
                        final int edge1Order = (Integer) getDrawOrder.invoke(edge1Form);
                        final int edge2Order = (Integer) getDrawOrder.invoke(edge2Form);
                        final int targetOrder = Math.max(
                                DRAW_ORDER_MIN, Math.min(DRAW_ORDER_MAX, edge1Order + edge2Order - centerOrder));
                        setDrawOrder.invoke(cornerForm, targetOrder);
                        final int actualOrder = (Integer) getDrawOrder.invoke(cornerForm);
                        if (actualOrder != targetOrder) {
                            throw new IllegalStateException("4-corner drawOrder readback mismatch: expected="
                                    + targetOrder + " actual=" + actualOrder);
                        }
                    }
                    updated++;
                }
            }
        }
        return updated;
    }

    private static Object findFormGuidAt(
            final List<GridCoordinateEntry> slice, final float target1, final float target2) {
        for (GridCoordinateEntry entry : slice) {
            if (Math.abs(entry.v1() - target1) <= KEY_VALUE_EPSILON
                    && Math.abs(entry.v2() - target2) <= KEY_VALUE_EPSILON) {
                return entry.formGuid();
            }
        }
        return null;
    }

    private record GridCoordinateEntry(float v1, float v2, Object formGuid) {}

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
        final Object paramGuid = support.callSites(modelingCommandResolver)
                .modelingParameterGuid()
                .invoke(parameter);
        if (paramGuid == null) {
            return new EditorCommandResult(EditorCommandResult.Status.INVALID_STATE, request.commandId());
        }
        final String hostTypeAlias =
                switch (request.interpolationType()) {
                    case LINEAR -> Aliases.MODELING_EXTENDED_INTERP_TYPE_LINEAR;
                    case ELLIPTICAL -> Aliases.MODELING_EXTENDED_INTERP_TYPE_ELLIPSE;
                    case SNS_CURVE -> Aliases.MODELING_EXTENDED_INTERP_TYPE_SNS_CURVE;
                };
        final Object hostType = support.callSites(modelingCommandResolver)
                .staticFieldByAlias(hostTypeAlias)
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
                        final Object parameter = VerifiedCommandSupport.findParameter(
                                modelingCommandResolver,
                                context.modelSource(),
                                parameterId,
                                Aliases.MODELING_MODEL_SOURCE_ALL_PARAMETERS,
                                Aliases.MODELING_PARAMETER_ID,
                                Aliases.MODELING_ID_STRING);
                        if (parameter == null) {
                            return false;
                        }
                        parameters.add(parameter);
                    }
                    try (VerifiedCallSiteBundle bundle = new VerifiedCallSiteBundle(modelingCommandResolver)) {
                        final VerifiedMethodCallSite controllableGuid = bundle.bind(Aliases.MODELING_CONTROLLABLE_GUID);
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
                        final Object reflectData = bundle.bindConstructor(Aliases.MODELING_REFLECTION_REFLECT_DATA_CTOR)
                                .construct(context.model());
                        final Object setting = bundle.bindConstructor(Aliases.MODELING_REFLECTION_SETTING_CTOR)
                                .construct(context.editMode());
                        final Object mainSetting = bundle.bind(Aliases.MODELING_REFLECTION_SETTING_MAIN_SETTING)
                                .invoke(setting);
                        bundle.bind(Aliases.MODELING_REFLECTION_MAIN_SETTING_SET_REFLECT_H)
                                .invoke(mainSetting, request.invertHorizontal());
                        bundle.bind(Aliases.MODELING_REFLECTION_MAIN_SETTING_SET_REFLECT_V)
                                .invoke(mainSetting, request.invertVertical());
                        final Object paramSelector = bundle.bind(Aliases.MODELING_REFLECTION_MAIN_SETTING_PARAMS)
                                .invoke(mainSetting);
                        final Object rawSelectedParams = bundle.bind(
                                        Aliases.MODELING_REFLECTION_PARAM_SELECTOR_SELECTED)
                                .invoke(paramSelector);
                        if (!(rawSelectedParams instanceof Collection<?> selectedParams)) {
                            return false;
                        }
                        for (Object parameter : parameters) {
                            addToCollection(selectedParams, parameter);
                        }
                        final Object optionSetting = bundle.bind(Aliases.MODELING_REFLECTION_SETTING_OPTION_SETTING)
                                .invoke(setting);
                        if (optionSetting == null) {
                            return false;
                        }
                        bundle.bind(Aliases.MODELING_REFLECTION_OPTION_SETTING_SET_SKIP_SETUP_CULLING)
                                .invoke(optionSetting, request.skipSetupCulling());
                        if (request.reflectRotDeformerPosition().isPresent()) {
                            bundle.bind(Aliases.MODELING_REFLECTION_OPTION_SETTING_SET_REFLECT_ROT_DEFORMER_POSITION)
                                    .invoke(
                                            optionSetting,
                                            request.reflectRotDeformerPosition().get());
                        }
                        final Object reflection = bundle.bindStaticField(Aliases.MODELING_REFLECTION_INSTANCE)
                                .readStatic();
                        bundle.bind(Aliases.MODELING_REFLECTION_APPLY)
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
        support.requireSimpleUndoSelectors();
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
                    final Object paramGuid = support.callSites(modelingCommandResolver)
                            .modelingParameterGuid()
                            .invoke(parameter);
                    if (paramGuid == null) {
                        return false;
                    }
                    int reversed = 0;
                    for (Object obj : selected) {
                        if (obj == null
                                || !support.callSites(modelingCommandResolver)
                                        .modelingParameterControllableSourceClass()
                                        .isInstance(obj)) {
                            continue;
                        }
                        final Object grid = support.callSites(modelingCommandResolver)
                                .modelingControllableKeyformGrid()
                                .invoke(obj);
                        if (grid != null
                                && Boolean.TRUE.equals(support.callSites(modelingCommandResolver)
                                        .modelingKeyformGridContainsParameter()
                                        .invoke(grid, paramGuid))) {
                            support.admitSimpleUndo(groupUndo, "Reverse All Keys", grid);
                            support.callSites(modelingCommandResolver)
                                    .modelingKeyformGridReverseOnParameter()
                                    .invoke(grid, paramGuid);
                            reversed++;
                        }
                    }
                    return reversed > 0;
                },
                Aliases.MODELING_MODEL_SOURCE_ALL_PARAMETERS,
                Aliases.MODELING_PARAMETER_ID,
                Aliases.MODELING_PARAMETER_GUID,
                Aliases.MODELING_ID_STRING,
                Aliases.MODELING_PARAMETER_CONTROLLABLE_SOURCE_CLASS,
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
        support.requireSimpleUndoSelectors();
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
            if (support.callSites(modelingCommandResolver)
                    .classByAlias(targetTypeAlias)
                    .isInstance(obj)) {
                targets.add(obj);
            }
        }
        if (targets.isEmpty()) {
            return new EditorCommandResult(EditorCommandResult.Status.INVALID_STATE, commandId);
        }
        return support.executeModelingEditTransaction(
                modelingCommandResolver, context, targets, commandId, undoLabel, (ctx, filteredTargets, groupUndo) -> {
                    int updatedForms = 0;
                    for (Object obj : filteredTargets) {
                        final Object keyforms = support.callSites(modelingCommandResolver)
                                .modelingControllableKeyforms()
                                .invoke(obj);
                        if (keyforms instanceof List<?> forms) {
                            for (Object form : forms) {
                                if (form == null) {
                                    continue;
                                }
                                support.admitSimpleUndo(groupUndo, undoLabel, form);
                                if (opacity.isPresent()) {
                                    final float targetOpacity = opacity.get();
                                    support.callSites(modelingCommandResolver)
                                            .modelingDrawableFormSetOpacity()
                                            .invoke(form, targetOpacity);
                                    final float actualOpacity = (Float) support.callSites(modelingCommandResolver)
                                            .modelingDrawableFormGetOpacity()
                                            .invoke(form);
                                    if (Math.abs(actualOpacity - targetOpacity) > 1e-4f) {
                                        throw new IllegalStateException("Opacity readback mismatch: expected="
                                                + targetOpacity + " actual=" + actualOpacity);
                                    }
                                }
                                if (drawOrder.isPresent()) {
                                    final int targetDrawOrder = drawOrder.get();
                                    support.callSites(modelingCommandResolver)
                                            .modelingDrawableFormSetDrawOrder()
                                            .invoke(form, targetDrawOrder);
                                    final int actualOrder = (Integer) support.callSites(modelingCommandResolver)
                                            .modelingDrawableFormGetDrawOrder()
                                            .invoke(form);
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
            if (!support.callSites(modelingCommandResolver)
                    .modelingRotationDeformerSourceClass()
                    .isInstance(obj)) {
                continue;
            }
            final Object guid = support.callSites(modelingCommandResolver)
                    .modelingDeformerSourceGuid()
                    .invoke(obj);
            if (guid == null) {
                continue;
            }
            final Object deformer = support.callSites(modelingCommandResolver)
                    .modelingModelGetRotationDeformer()
                    .invoke(context.model(), guid);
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
                    final Object paramUtils = support.callSites(modelingCommandResolver)
                            .modelingParamUtilsInstanceStaticField()
                            .readStatic();
                    final String desc = modelingCommandResolver
                            .verifiedSelector(Aliases.MODELING_PARAM_UTILS_ADD_FOR_ROTATION_DEFORMER)
                            .descriptor();
                    if (desc.endsWith("I)V")) {
                        support.callSites(modelingCommandResolver)
                                .modelingParamUtilsAddForRotationDeformer()
                                .invoke(
                                        paramUtils,
                                        ctx.model(),
                                        targets,
                                        request.parameterName(),
                                        request.parameterId(),
                                        request.angleRange(),
                                        groupUndo,
                                        request.insertIndex());
                    } else {
                        support.callSites(modelingCommandResolver)
                                .modelingParamUtilsAddForRotationDeformer()
                                .invoke(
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
