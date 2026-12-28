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
            final Object rawParameters =
                    modelingCommandResolver.invoke(Aliases.MODELING_MODEL_SOURCE_ALL_PARAMETERS, context.modelSource());
            if (!(rawParameters instanceof List<?> availableParams) || availableParams.size() < 2) {
                return false;
            }
            final Object[] resolvedParams =
                    resolveAutoBlendParameters(availableParams, request.parameter1Id(), request.parameter2Id());
            if (resolvedParams == null) {
                return false;
            }
            final Object resolvedParam1 = resolvedParams[0];
            final Object resolvedParam2 = resolvedParams[1];

            final Object setting = modelingCommandResolver.construct(
                    Aliases.MODELING_AUTO_BLEND_SETTING_CTOR, context.editMode(), availableParams);
            final Object paramGroup =
                    modelingCommandResolver.invoke(Aliases.MODELING_AUTO_BLEND_SETTING_PARAM_GROUP, setting);
            final Object param1 =
                    modelingCommandResolver.invoke(Aliases.MODELING_AUTO_BLEND_PARAM_GROUP_PARAM1, paramGroup);
            final Object param2 =
                    modelingCommandResolver.invoke(Aliases.MODELING_AUTO_BLEND_PARAM_GROUP_PARAM2, paramGroup);
            modelingCommandResolver.invoke(Aliases.MODELING_AUTO_BLEND_PARAM_SELECTION_SET, param1, resolvedParam1);
            modelingCommandResolver.invoke(Aliases.MODELING_AUTO_BLEND_PARAM_SELECTION_SET, param2, resolvedParam2);

            final Object baseGroup =
                    modelingCommandResolver.invoke(Aliases.MODELING_AUTO_BLEND_SETTING_BASE_GROUP, setting);
            final String baseTypeAlias =
                    switch (request.baseType()) {
                        case USE_DEFAULT_VALUE_OF_PARAM -> Aliases.MODELING_AUTO_BLEND_BASE_TYPE_USE_DEFAULT_VALUE;
                        case USE_CENTER_OF_PARAM -> Aliases.MODELING_AUTO_BLEND_BASE_TYPE_USE_CENTER;
                    };
            final Object baseType = modelingCommandResolver.readStaticField(baseTypeAlias);
            modelingCommandResolver.invoke(
                    Aliases.MODELING_AUTO_BLEND_BASE_GROUP_SET_BASE_SELECTION, baseGroup, baseType);

            final Object optionGroup =
                    modelingCommandResolver.invoke(Aliases.MODELING_AUTO_BLEND_SETTING_OPTION_GROUP, setting);
            final String targetTypeAlias =
                    switch (request.targetScope()) {
                        case SELECTED_OBJECT -> Aliases.MODELING_AUTO_BLEND_TARGET_TYPE_SELECTED_OBJECT;
                        case ALL_OBJECT -> Aliases.MODELING_AUTO_BLEND_TARGET_TYPE_ALL_OBJECT;
                        case ALL_DRAWABLE -> Aliases.MODELING_AUTO_BLEND_TARGET_TYPE_ALL_DRAWABLE;
                        case ALL_DEFORMER -> Aliases.MODELING_AUTO_BLEND_TARGET_TYPE_ALL_DEFORMER;
                    };
            final Object targetType = modelingCommandResolver.readStaticField(targetTypeAlias);
            modelingCommandResolver.invoke(
                    Aliases.MODELING_AUTO_BLEND_OPTION_GROUP_SET_TARGET_TYPE, optionGroup, targetType);
            modelingCommandResolver.invoke(
                    Aliases.MODELING_AUTO_BLEND_OPTION_GROUP_SET_IGNORE_LOCKED, optionGroup, request.ignoreLocked());
            modelingCommandResolver.invoke(
                    Aliases.MODELING_AUTO_BLEND_OPTION_GROUP_SET_IGNORE_INVISIBLE,
                    optionGroup,
                    request.ignoreInvisible());

            final Object targetKeyGroup =
                    modelingCommandResolver.invoke(Aliases.MODELING_AUTO_BLEND_SETTING_TARGET_KEY_GROUP, setting);
            modelingCommandResolver.invoke(
                    Aliases.MODELING_AUTO_BLEND_TARGET_KEY_GROUP_SET_TOP_LEFT, targetKeyGroup, request.applyTopLeft());
            modelingCommandResolver.invoke(
                    Aliases.MODELING_AUTO_BLEND_TARGET_KEY_GROUP_SET_TOP_RIGHT,
                    targetKeyGroup,
                    request.applyTopRight());
            modelingCommandResolver.invoke(
                    Aliases.MODELING_AUTO_BLEND_TARGET_KEY_GROUP_SET_BOTTOM_LEFT,
                    targetKeyGroup,
                    request.applyBottomLeft());
            modelingCommandResolver.invoke(
                    Aliases.MODELING_AUTO_BLEND_TARGET_KEY_GROUP_SET_BOTTOM_RIGHT,
                    targetKeyGroup,
                    request.applyBottomRight());

            final Object instance = modelingCommandResolver.readStaticField(Aliases.MODELING_AUTO_BLEND_INSTANCE);
            final Object editData = modelingCommandResolver.invoke(
                    Aliases.MODELING_AUTO_BLEND_SETUP_EDIT_DATA, instance, setting, context.editMode(), null);
            if (editData == null) {
                return false;
            }
            final Object rawTargetObjects =
                    modelingCommandResolver.invoke(Aliases.MODELING_AUTO_BLEND_EDIT_DATA_TARGET_OBJECTS, editData);
            if (!(rawTargetObjects instanceof List<?> targetObjects) || targetObjects.isEmpty()) {
                return false;
            }
            final List<Object> resolvedTargets = new ArrayList<>(targetObjects);

            boolean geometryApplied = false;
            if (blendGeometry) {
                for (Iterator<?> it = targetObjects.iterator(); it.hasNext(); ) {
                    final Object target = it.next();
                    if (target == null) {
                        it.remove();
                    } else if (!request.blendMesh()
                            && modelingCommandResolver.isInstance(Aliases.MODELING_DRAWABLE_SOURCE_CLASS, target)) {
                        it.remove();
                    } else if (!request.blendDeformer()
                            && modelingCommandResolver.isInstance(Aliases.MODELING_DEFORMER_SOURCE_CLASS, target)) {
                        it.remove();
                    }
                }
                if (!targetObjects.isEmpty()) {
                    if (groupUndo == null) {
                        throw new IllegalStateException("Active GroupUndo is required before Auto Blend 4 Corner");
                    }
                    for (Object target : targetObjects) {
                        final Object handler =
                                modelingCommandResolver.invoke(Aliases.MODELING_CONTROLLABLE_GET_HANDLER, target);
                        if (handler == null) {
                            throw new IllegalStateException(
                                    "Controllable handler is required to register Auto Blend 4 Corner keyform undo");
                        }
                        final Object keyformUndo = modelingCommandResolver.invoke(
                                Aliases.MODELING_CONTROLLABLE_HANDLER_CREATE_UNDO_KEYFORM_EDIT,
                                handler,
                                "Auto Blend 4 Corner");
                        if (keyformUndo == null) {
                            throw new IllegalStateException(
                                    "Keyform edit undo must not be null for Auto Blend 4 Corner");
                        }
                        support.resolver().invoke(Aliases.CANVAS_GROUP_ADD, groupUndo, keyformUndo);
                    }
                    modelingCommandResolver.invoke(
                            Aliases.MODELING_AUTO_BLEND_APPLY_4_CORNER,
                            instance,
                            setting,
                            context.editMode(),
                            editData,
                            groupUndo);
                    geometryApplied = true;
                }
            }

            int updatedCorners = 0;
            if (blendDrawableProps) {
                updatedCorners = applyDrawableProperty4CornerBlend(
                        resolvedTargets, resolvedParam1, resolvedParam2, request, groupUndo);
            }
            return geometryApplied || updatedCorners > 0;
        };
        final String[] aliases = requiredAliases.toArray(String[]::new);
        if (request.targetScope() == EditorAutoBlend4CornerRequest.TargetScope.SELECTED_OBJECT) {
            return support.executeSelectedModelingEdit(
                    modelingCommandResolver, request.commandId(), "Auto Blend 4 Corner", action, aliases);
        }
        return support.executeModelWideModelingEdit(
                modelingCommandResolver, request.commandId(), "Auto Blend 4 Corner", action, aliases);
    }

    private Object[] resolveAutoBlendParameters(
            final List<?> availableParams, final String parameter1Id, final String parameter2Id) {
        final Object param1;
        final Object param2;
        if (parameter1Id != null) {
            param1 = findParameterInList(availableParams, parameter1Id);
            if (param1 == null) {
                return null;
            }
        } else {
            param1 = null;
        }
        if (parameter2Id != null) {
            param2 = findParameterInList(availableParams, parameter2Id);
            if (param2 == null) {
                return null;
            }
        } else {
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

    private Object findParameterInList(final List<?> availableParams, final String targetId) {
        for (Object param : availableParams) {
            if (param == null) {
                continue;
            }
            final Object idObj = modelingCommandResolver.invoke(Aliases.MODELING_PARAMETER_ID, param);
            if (idObj != null && targetId.equals(modelingCommandResolver.invoke(Aliases.MODELING_ID_STRING, idObj))) {
                return param;
            }
        }
        return null;
    }

    private int applyDrawableProperty4CornerBlend(
            final List<?> targetObjects,
            final Object param1,
            final Object param2,
            final EditorAutoBlend4CornerRequest request,
            final Object groupUndo) {
        final Object guid1 = modelingCommandResolver.invoke(Aliases.MODELING_PARAMETER_GUID, param1);
        final Object guid2 = modelingCommandResolver.invoke(Aliases.MODELING_PARAMETER_GUID, param2);
        if (guid1 == null || guid2 == null) {
            return 0;
        }
        final float min1 = (Float) modelingCommandResolver.invoke(Aliases.MODELING_PARAMETER_MIN_VALUE, param1);
        final float max1 = (Float) modelingCommandResolver.invoke(Aliases.MODELING_PARAMETER_MAX_VALUE, param1);
        final float def1 = (Float) modelingCommandResolver.invoke(Aliases.MODELING_PARAMETER_DEFAULT_VALUE, param1);
        final float min2 = (Float) modelingCommandResolver.invoke(Aliases.MODELING_PARAMETER_MIN_VALUE, param2);
        final float max2 = (Float) modelingCommandResolver.invoke(Aliases.MODELING_PARAMETER_MAX_VALUE, param2);
        final float def2 = (Float) modelingCommandResolver.invoke(Aliases.MODELING_PARAMETER_DEFAULT_VALUE, param2);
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

        int updated = 0;
        for (Object obj : targetObjects) {
            if (obj == null || !modelingCommandResolver.isInstance(Aliases.MODELING_DRAWABLE_SOURCE_CLASS, obj)) {
                continue;
            }
            final Object grid = modelingCommandResolver.invoke(Aliases.MODELING_CONTROLLABLE_KEYFORM_GRID, obj);
            if (grid == null) {
                continue;
            }
            final Object rawEntries =
                    modelingCommandResolver.invoke(Aliases.MODELING_KEYFORM_GRID_KEYFORMS_ON_GRID, grid);
            if (!(rawEntries instanceof List<?> entries) || entries.isEmpty()) {
                continue;
            }
            final Map<Map<Object, Integer>, List<GridCoordinateEntry>> slices = new LinkedHashMap<>();
            for (Object entry : entries) {
                if (entry == null) {
                    continue;
                }
                final Object accessKey =
                        modelingCommandResolver.invoke(Aliases.MODELING_KEYFORM_ON_GRID_ACCESS_KEY, entry);
                final Object formGuid =
                        modelingCommandResolver.invoke(Aliases.MODELING_KEYFORM_ON_GRID_FORM_GUID, entry);
                if (accessKey == null || formGuid == null) {
                    continue;
                }
                final Object rawKeys =
                        modelingCommandResolver.invoke(Aliases.MODELING_KEYFORM_GRID_ACCESS_KEY_KEYS, accessKey);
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
                    final Object kGuid = modelingCommandResolver.invoke(Aliases.MODELING_KEY_ON_PARAMETER_GUID, key);
                    final float kVal =
                            (Float) modelingCommandResolver.invoke(Aliases.MODELING_KEY_ON_PARAMETER_VALUE, key);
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
                final Object centerForm =
                        modelingCommandResolver.invoke(Aliases.MODELING_CONTROLLABLE_KEYFORM, obj, centerGuid);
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
                    final Object edge1Form =
                            modelingCommandResolver.invoke(Aliases.MODELING_CONTROLLABLE_KEYFORM, obj, edge1Guid);
                    final Object edge2Form =
                            modelingCommandResolver.invoke(Aliases.MODELING_CONTROLLABLE_KEYFORM, obj, edge2Guid);
                    final Object cornerForm =
                            modelingCommandResolver.invoke(Aliases.MODELING_CONTROLLABLE_KEYFORM, obj, cornerGuid);
                    if (edge1Form == null || edge2Form == null || cornerForm == null) {
                        continue;
                    }
                    support.admitSimpleUndo(groupUndo, "Auto Blend 4 Corner", cornerForm);
                    if (request.blendOpacity()) {
                        final float centerOp = (Float)
                                modelingCommandResolver.invoke(Aliases.MODELING_DRAWABLE_FORM_GET_OPACITY, centerForm);
                        final float edge1Op = (Float)
                                modelingCommandResolver.invoke(Aliases.MODELING_DRAWABLE_FORM_GET_OPACITY, edge1Form);
                        final float edge2Op = (Float)
                                modelingCommandResolver.invoke(Aliases.MODELING_DRAWABLE_FORM_GET_OPACITY, edge2Form);
                        final float targetOp = Math.max(0.0f, Math.min(1.0f, edge1Op + edge2Op - centerOp));
                        modelingCommandResolver.invoke(
                                Aliases.MODELING_DRAWABLE_FORM_SET_OPACITY, cornerForm, targetOp);
                        final float actualOp = (Float)
                                modelingCommandResolver.invoke(Aliases.MODELING_DRAWABLE_FORM_GET_OPACITY, cornerForm);
                        if (Math.abs(actualOp - targetOp) > KEY_VALUE_EPSILON) {
                            throw new IllegalStateException(
                                    "4-corner opacity readback mismatch: expected=" + targetOp + " actual=" + actualOp);
                        }
                    }
                    if (request.blendDrawOrder()) {
                        final int centerOrder = (Integer) modelingCommandResolver.invoke(
                                Aliases.MODELING_DRAWABLE_FORM_GET_DRAW_ORDER, centerForm);
                        final int edge1Order = (Integer) modelingCommandResolver.invoke(
                                Aliases.MODELING_DRAWABLE_FORM_GET_DRAW_ORDER, edge1Form);
                        final int edge2Order = (Integer) modelingCommandResolver.invoke(
                                Aliases.MODELING_DRAWABLE_FORM_GET_DRAW_ORDER, edge2Form);
                        final int targetOrder = Math.max(
                                DRAW_ORDER_MIN, Math.min(DRAW_ORDER_MAX, edge1Order + edge2Order - centerOrder));
                        modelingCommandResolver.invoke(
                                Aliases.MODELING_DRAWABLE_FORM_SET_DRAW_ORDER, cornerForm, targetOrder);
                        final int actualOrder = (Integer) modelingCommandResolver.invoke(
                                Aliases.MODELING_DRAWABLE_FORM_GET_DRAW_ORDER, cornerForm);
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
        support.requireCommonModelingSelectors(
                modelingCommandResolver,
                Aliases.MODELING_MODEL_SOURCE_ALL_PARAMETERS,
                Aliases.MODELING_ID_STRING,
                Aliases.MODELING_PARAMETER_CONTROLLABLE_SOURCE_CLASS,
                Aliases.MODELING_EXTENDED_INTERP_INSTANCE,
                Aliases.MODELING_EXTENDED_INTERP_APPLY,
                Aliases.MODELING_EXTENDED_INTERP_TYPES,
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
                    && modelingCommandResolver.isInstance(Aliases.MODELING_PARAMETER_CONTROLLABLE_SOURCE_CLASS, obj)) {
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
                controllables,
                request.commandId(),
                "Edit Extension Interpolation",
                (ctx, targets, groupUndo) -> {
                    for (Object target : targets) {
                        support.admitSimpleUndo(groupUndo, "Edit Extension Interpolation", target);
                    }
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
                    final Object paramGuid = modelingCommandResolver.invoke(Aliases.MODELING_PARAMETER_GUID, parameter);
                    if (paramGuid == null) {
                        return false;
                    }
                    int reversed = 0;
                    for (Object obj : selected) {
                        if (obj == null
                                || !modelingCommandResolver.isInstance(
                                        Aliases.MODELING_PARAMETER_CONTROLLABLE_SOURCE_CLASS, obj)) {
                            continue;
                        }
                        final Object grid =
                                modelingCommandResolver.invoke(Aliases.MODELING_CONTROLLABLE_KEYFORM_GRID, obj);
                        if (grid != null
                                && Boolean.TRUE.equals(modelingCommandResolver.invoke(
                                        Aliases.MODELING_KEYFORM_GRID_CONTAINS_PARAMETER, grid, paramGuid))) {
                            support.admitSimpleUndo(groupUndo, "Reverse All Keys", grid);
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
            if (modelingCommandResolver.isInstance(targetTypeAlias, obj)) {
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
                        final Object keyforms =
                                modelingCommandResolver.invoke(Aliases.MODELING_CONTROLLABLE_KEYFORMS, obj);
                        if (keyforms instanceof List<?> forms) {
                            for (Object form : forms) {
                                if (form == null) {
                                    continue;
                                }
                                support.admitSimpleUndo(groupUndo, undoLabel, form);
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
                if (obj == null || !modelingCommandResolver.isInstance(Aliases.MODELING_ART_MESH_SOURCE_CLASS, obj)) {
                    continue;
                }
                if (!request.includeHiddenObjects()
                        && !Boolean.TRUE.equals(
                                modelingCommandResolver.invoke(Aliases.MODELING_CONTROLLABLE_IS_VISIBLE, obj))) {
                    continue;
                }
                final Object idObj = modelingCommandResolver.invoke(Aliases.MODELING_CONTROLLABLE_ID, obj);
                final Object idVal =
                        idObj == null ? null : modelingCommandResolver.invoke(Aliases.MODELING_ID_STRING, idObj);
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
