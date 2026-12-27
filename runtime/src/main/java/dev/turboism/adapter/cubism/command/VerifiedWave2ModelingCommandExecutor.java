package dev.turboism.adapter.cubism.command;

import dev.turboism.adapter.cubism.command.VerifiedTypedEditorCommandOperations.Aliases;
import dev.turboism.mapping.verification.EditorCommandExtendedVerificationManifest;
import dev.turboism.mapping.verification.VerifiedMemberResolver;
import dev.turboism.sdk.cubism.command.EditorBlendShapeRequest;
import dev.turboism.sdk.cubism.command.EditorCommandResult;
import dev.turboism.sdk.cubism.command.EditorCreateYureRequest;
import dev.turboism.sdk.cubism.command.EditorParameterizedCommand;
import dev.turboism.sdk.cubism.command.EditorParameterizedRequest;
import dev.turboism.sdk.cubism.command.EditorTextureAtlasRequest;
import dev.turboism.sdk.cubism.id.DeformerId;
import dev.turboism.sdk.cubism.id.ParameterId;
import dev.turboism.sdk.cubism.model.AutoYure;
import dev.turboism.sdk.cubism.model.AutoYureConfig;
import dev.turboism.sdk.cubism.model.YureDeformConfig;
import dev.turboism.sdk.cubism.model.YureRootDirection;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Locale;
import java.util.NoSuchElementException;
import java.util.Objects;
import java.util.Set;
import java.util.function.Consumer;

/**
 * Domain-scoped executor for Wave 2 modeling commands: {@code BLEND_SHAPE}, {@code CREATE_YURE},
 * and {@code TEXTURE_ATLAS}.
 *
 * <p>All commands are gated on the independent {@link EditorCommandExtendedVerificationManifest}
 * slice so any selector drift fails closed only for Wave 2/3 extended commands.</p>
 */
final class VerifiedWave2ModelingCommandExecutor implements VerifiedParameterizedCommandExecutor {

    private static final Set<EditorParameterizedCommand> SUPPORTED = Set.of(
            EditorParameterizedCommand.BLEND_SHAPE,
            EditorParameterizedCommand.CREATE_YURE,
            EditorParameterizedCommand.TEXTURE_ATLAS);

    private static final Set<String> BLEND_SHAPE_ALIASES = Set.of(
            Aliases.EXTENDED_VIEW_CONTEXT_FORM_ANIMATION_VIEW,
            Aliases.EXTENDED_PARAMETER_CONTROLLABLE_SOURCE_CLASS,
            Aliases.EXTENDED_CONTROLLABLE_GET_GUID,
            Aliases.EXTENDED_MODEL_GET_OBJECT,
            Aliases.EXTENDED_CONTROLLABLE_INSTANCE_GET_CURRENT_KEYFORM,
            Aliases.EXTENDED_CONTROLLABLE_INSTANCE_GET_CALCULATED_FORM,
            Aliases.EXTENDED_FORM_GET_ALL_POINT_REF,
            Aliases.EXTENDED_POINT_REF_GET_POS,
            Aliases.EXTENDED_VECTOR2_GET_X,
            Aliases.EXTENDED_VECTOR2_GET_Y,
            Aliases.EXTENDED_FORM_INTERPOLATE,
            Aliases.EXTENDED_MODEL_SOURCE_UPDATE_INSTANCES);
    private static final Set<String> CREATE_YURE_ALIASES = Set.of(
            Aliases.EXTENDED_MODEL_SOURCE_GET_ALL_PARAMETERS,
            Aliases.EXTENDED_PARAMETER_GET_ID,
            Aliases.EXTENDED_ID_GET_ID_STRING,
            Aliases.EXTENDED_WARP_DEFORMER_CLASS,
            Aliases.EXTENDED_CONTROLLABLE_GET_ID);
    private static final Set<String> TEXTURE_ATLAS_ALIASES = Set.of(
            Aliases.EXTENDED_MODEL_SOURCE_GET_TEXTURE_MANAGER,
            Aliases.EXTENDED_TEXTURE_MANAGER_GET_TEXTURE_ATLASES,
            Aliases.EXTENDED_TEXTURE_ATLAS_CLASS,
            Aliases.EXTENDED_TEXTURE_ATLAS_GET_NAME,
            Aliases.EXTENDED_TEXTURE_ATLAS_SET_NAME,
            Aliases.EXTENDED_TEXTURE_ATLAS_GET_WIDTH,
            Aliases.EXTENDED_TEXTURE_ATLAS_SET_WIDTH,
            Aliases.EXTENDED_TEXTURE_ATLAS_GET_HEIGHT,
            Aliases.EXTENDED_TEXTURE_ATLAS_SET_HEIGHT);

    private static final YureDeformConfig.Spec DEFAULT_YURE_DEFORM_CONFIG =
            new YureDeformConfig.Spec(100.0f, 100.0f, 1.0f, 0.0);

    private final VerifiedCommandSupport support;
    private final VerifiedMemberResolver extendedCommandResolver;
    private final VerifiedMemberResolver modelingCommandResolver;
    private final Consumer<AutoYure.BindingSpec> autoYureApplier;

    VerifiedWave2ModelingCommandExecutor(
            final VerifiedCommandSupport support,
            final VerifiedMemberResolver extendedCommandResolver,
            final VerifiedMemberResolver modelingCommandResolver) {
        this(support, extendedCommandResolver, modelingCommandResolver, null);
    }

    VerifiedWave2ModelingCommandExecutor(
            final VerifiedCommandSupport support,
            final VerifiedMemberResolver extendedCommandResolver,
            final VerifiedMemberResolver modelingCommandResolver,
            final Consumer<AutoYure.BindingSpec> autoYureApplier) {
        this.support = Objects.requireNonNull(support, "support");
        this.extendedCommandResolver = extendedCommandResolver;
        this.modelingCommandResolver = modelingCommandResolver;
        this.autoYureApplier = autoYureApplier;
    }

    @Override
    public Set<EditorParameterizedCommand> supportedCommands() {
        return SUPPORTED;
    }

    @Override
    public EditorCommandResult execute(final EditorParameterizedRequest request, final Path resolvedFile) {
        return switch (request.command()) {
            case BLEND_SHAPE -> blendShape((EditorBlendShapeRequest) request);
            case CREATE_YURE -> createYure((EditorCreateYureRequest) request);
            case TEXTURE_ATLAS -> textureAtlas((EditorTextureAtlasRequest) request);
            default -> new EditorCommandResult(EditorCommandResult.Status.UNAVAILABLE, request.commandId());
        };
    }

    private EditorCommandResult blendShape(final EditorBlendShapeRequest request) {
        final VerifiedMemberResolver extended = extendedCommandResolver;
        if (extended == null) {
            return new EditorCommandResult(EditorCommandResult.Status.UNAVAILABLE, request.commandId());
        }
        if (!request.command().supports(extended.cubismVersion())) {
            return new EditorCommandResult(EditorCommandResult.Status.UNSUPPORTED_VERSION, request.commandId());
        }
        if (modelingCommandResolver == null
                || !extended.authorizesFeature(
                        EditorCommandExtendedVerificationManifest.ADAPTER_SLICE_ID,
                        EditorCommandExtendedVerificationManifest.CAPABILITY_ID,
                        BLEND_SHAPE_ALIASES)) {
            return new EditorCommandResult(EditorCommandResult.Status.UNAVAILABLE, request.commandId());
        }
        support.requireModelingContextSelectors();
        support.requireCanvasEditSelectors();
        support.requireSimpleUndoSelectors();
        VerifiedCommandSupport.requireResolvable(extended, BLEND_SHAPE_ALIASES.toArray(String[]::new));
        VerifiedCommandSupport.requireResolvable(
                modelingCommandResolver,
                Aliases.MODELING_SELECTOR,
                Aliases.MODELING_SELECTED_OBJECTS,
                Aliases.MODELING_UPDATE_MANAGER,
                Aliases.MODELING_UPDATE_INSPECTOR);
        final Object app = support.appInstance();
        if (app == null) {
            return new EditorCommandResult(EditorCommandResult.Status.INVALID_STATE, request.commandId());
        }
        final Object viewContext = support.resolver().invoke(Aliases.CANVAS_CURRENT_VIEW_CONTEXT, app);
        if (viewContext == null
                || extended.isInstance(Aliases.EXTENDED_VIEW_CONTEXT_FORM_ANIMATION_VIEW, viewContext)) {
            return new EditorCommandResult(EditorCommandResult.Status.INVALID_STATE, request.commandId());
        }
        final VerifiedCommandSupport.ModelingContext context = support.openModelingContext();
        if (support.isCanvasEditing(context.editMode()) || context.model() == null) {
            return new EditorCommandResult(EditorCommandResult.Status.INVALID_STATE, request.commandId());
        }
        final List<?> selected = support.selectedObjects(modelingCommandResolver, context.editMode());
        if (selected.isEmpty()) {
            return new EditorCommandResult(EditorCommandResult.Status.INVALID_STATE, request.commandId());
        }
        final List<BlendTarget> targets = new ArrayList<>();
        final Set<Object> seenKeyforms = Collections.newSetFromMap(new IdentityHashMap<>());
        for (Object obj : selected) {
            if (obj == null || !extended.isInstance(Aliases.EXTENDED_PARAMETER_CONTROLLABLE_SOURCE_CLASS, obj)) {
                continue;
            }
            final Object guid = extended.invoke(Aliases.EXTENDED_CONTROLLABLE_GET_GUID, obj);
            if (guid == null) {
                continue;
            }
            final Object instance = extended.invoke(Aliases.EXTENDED_MODEL_GET_OBJECT, context.model(), guid);
            if (instance == null) {
                continue;
            }
            final Object currentKeyform =
                    extended.invoke(Aliases.EXTENDED_CONTROLLABLE_INSTANCE_GET_CURRENT_KEYFORM, instance);
            final Object calculatedForm =
                    extended.invoke(Aliases.EXTENDED_CONTROLLABLE_INSTANCE_GET_CALCULATED_FORM, instance);
            if (currentKeyform != null && calculatedForm != null && seenKeyforms.add(currentKeyform)) {
                final List<FormPoint> beforePoints = readFormPoints(extended, currentKeyform);
                final List<FormPoint> calculatedPoints = readFormPoints(extended, calculatedForm);
                targets.add(new BlendTarget(currentKeyform, calculatedForm, beforePoints, calculatedPoints));
            }
        }
        if (targets.isEmpty()) {
            return new EditorCommandResult(EditorCommandResult.Status.INVALID_STATE, request.commandId());
        }
        final List<BlendTarget> changedTargets =
                targets.stream().filter(target -> !target.isNoOp()).toList();
        if (changedTargets.isEmpty()) {
            return new EditorCommandResult(EditorCommandResult.Status.EXECUTED, request.commandId());
        }
        final EditorCommandResult result = support.executeCanvasSimpleUndoEdit(
                context,
                request.commandId(),
                "Blend Shape",
                undoRegistrar -> {
                    for (BlendTarget target : changedTargets) {
                        undoRegistrar.admit(target.currentKeyform());
                    }
                    for (BlendTarget target : changedTargets) {
                        extended.invoke(
                                Aliases.EXTENDED_FORM_INTERPOLATE,
                                target.currentKeyform(),
                                target.calculatedForm(),
                                1.0f);
                    }
                    extended.invoke(Aliases.EXTENDED_MODEL_SOURCE_UPDATE_INSTANCES, context.modelSource());
                },
                () -> {
                    extended.invoke(Aliases.EXTENDED_MODEL_SOURCE_UPDATE_INSTANCES, context.modelSource());
                    for (BlendTarget target : changedTargets) {
                        final List<FormPoint> afterPoints = readFormPoints(extended, target.currentKeyform());
                        if (!target.beforePoints().equals(afterPoints)) {
                            throw new VerifiedTypedEditorCommandOperations.RollbackFailed(
                                    "blendShape rollback unverified: keyform values did not restore", null);
                        }
                    }
                });
        if (result.status() == EditorCommandResult.Status.EXECUTED) {
            support.refreshModelingInspector(modelingCommandResolver);
        }
        return result;
    }

    private static List<FormPoint> readFormPoints(final VerifiedMemberResolver extended, final Object form) {
        final Object rawPoints = extended.invoke(Aliases.EXTENDED_FORM_GET_ALL_POINT_REF, form);
        if (!(rawPoints instanceof List<?> points) || points.isEmpty()) {
            return List.of();
        }
        final List<FormPoint> snapshot = new ArrayList<>(points.size());
        for (Object pointRef : points) {
            if (pointRef == null) {
                continue;
            }
            final Object pos = extended.invoke(Aliases.EXTENDED_POINT_REF_GET_POS, pointRef);
            if (pos == null) {
                continue;
            }
            final float x = (Float) extended.invoke(Aliases.EXTENDED_VECTOR2_GET_X, pos);
            final float y = (Float) extended.invoke(Aliases.EXTENDED_VECTOR2_GET_Y, pos);
            snapshot.add(new FormPoint(Float.floatToIntBits(x), Float.floatToIntBits(y)));
        }
        return List.copyOf(snapshot);
    }

    private record FormPoint(int xBits, int yBits) {}

    private record BlendTarget(
            Object currentKeyform,
            Object calculatedForm,
            List<FormPoint> beforePoints,
            List<FormPoint> calculatedPoints) {
        boolean isNoOp() {
            return currentKeyform == calculatedForm
                    || (!beforePoints.isEmpty() && beforePoints.equals(calculatedPoints));
        }
    }

    private EditorCommandResult createYure(final EditorCreateYureRequest request) {
        final VerifiedMemberResolver extended = extendedCommandResolver;
        if (extended == null) {
            return new EditorCommandResult(EditorCommandResult.Status.UNAVAILABLE, request.commandId());
        }
        if (!request.command().supports(extended.cubismVersion())) {
            return new EditorCommandResult(EditorCommandResult.Status.UNSUPPORTED_VERSION, request.commandId());
        }
        if (modelingCommandResolver == null
                || autoYureApplier == null
                || !extended.authorizesFeature(
                        EditorCommandExtendedVerificationManifest.ADAPTER_SLICE_ID,
                        EditorCommandExtendedVerificationManifest.CAPABILITY_ID,
                        CREATE_YURE_ALIASES)) {
            return new EditorCommandResult(EditorCommandResult.Status.UNAVAILABLE, request.commandId());
        }
        support.requireModelingContextSelectors();
        VerifiedCommandSupport.requireResolvable(extended, CREATE_YURE_ALIASES.toArray(String[]::new));
        VerifiedCommandSupport.requireResolvable(
                modelingCommandResolver, Aliases.MODELING_SELECTOR, Aliases.MODELING_SELECTED_OBJECTS);
        final VerifiedCommandSupport.ModelingContext context = support.openModelingContext();
        if (support.isCanvasEditing(context.editMode())) {
            return new EditorCommandResult(EditorCommandResult.Status.INVALID_STATE, request.commandId());
        }
        final YureRootDirection rootDirection = parseYureRootDirection(request.rootDirection());
        if (rootDirection == null) {
            return new EditorCommandResult(EditorCommandResult.Status.INVALID_STATE, request.commandId());
        }
        final ParameterId targetParameterId =
                resolveTargetParameterId(extended, context.modelSource(), request.parameterId());
        if (targetParameterId == null) {
            return new EditorCommandResult(EditorCommandResult.Status.INVALID_STATE, request.commandId());
        }
        final List<?> selected = support.selectedObjects(modelingCommandResolver, context.editMode());
        final List<DeformerId> warpDeformerIds = new ArrayList<>();
        for (Object obj : selected) {
            if (obj != null && extended.isInstance(Aliases.EXTENDED_WARP_DEFORMER_CLASS, obj)) {
                final Object idObj = extended.invoke(Aliases.EXTENDED_CONTROLLABLE_GET_ID, obj);
                final Object idStr = idObj == null ? null : extended.invoke(Aliases.EXTENDED_ID_GET_ID_STRING, idObj);
                if (idStr instanceof String text && !text.isBlank()) {
                    warpDeformerIds.add(new DeformerId(text));
                }
            }
        }
        if (warpDeformerIds.isEmpty()) {
            return new EditorCommandResult(EditorCommandResult.Status.INVALID_STATE, request.commandId());
        }
        final YureDeformConfig.Spec leftConfig =
                request.leftConfig() != null ? request.leftConfig() : DEFAULT_YURE_DEFORM_CONFIG;
        final YureDeformConfig.Spec rightConfig = request.rightConfig() != null ? request.rightConfig() : leftConfig;
        final AutoYureConfig.Spec yureConfig = new AutoYureConfig.Spec(
                leftConfig, rightConfig, request.syncLeftRight(), rootDirection, request.flip());
        for (DeformerId deformerId : warpDeformerIds) {
            try {
                autoYureApplier.accept(new AutoYure.BindingSpec(deformerId, targetParameterId, yureConfig));
            } catch (UnsupportedOperationException unsupported) {
                return new EditorCommandResult(EditorCommandResult.Status.UNAVAILABLE, request.commandId());
            } catch (IllegalArgumentException | NoSuchElementException invalid) {
                return new EditorCommandResult(EditorCommandResult.Status.INVALID_STATE, request.commandId());
            }
        }
        return new EditorCommandResult(EditorCommandResult.Status.EXECUTED, request.commandId());
    }

    private static ParameterId resolveTargetParameterId(
            final VerifiedMemberResolver extended, final Object modelSource, final String requestedParameterId) {
        final Object rawParameters = extended.invoke(Aliases.EXTENDED_MODEL_SOURCE_GET_ALL_PARAMETERS, modelSource);
        if (!(rawParameters instanceof List<?> parameters) || parameters.isEmpty()) {
            return null;
        }
        if (requestedParameterId != null) {
            for (Object parameter : parameters) {
                if (parameter == null) {
                    continue;
                }
                final Object idObj = extended.invoke(Aliases.EXTENDED_PARAMETER_GET_ID, parameter);
                final Object idStr = idObj == null ? null : extended.invoke(Aliases.EXTENDED_ID_GET_ID_STRING, idObj);
                if (requestedParameterId.equals(idStr)) {
                    return new ParameterId(requestedParameterId);
                }
            }
            return null;
        }
        for (Object parameter : parameters) {
            if (parameter == null) {
                continue;
            }
            final Object idObj = extended.invoke(Aliases.EXTENDED_PARAMETER_GET_ID, parameter);
            final Object idStr = idObj == null ? null : extended.invoke(Aliases.EXTENDED_ID_GET_ID_STRING, idObj);
            if (idStr instanceof String text && !text.isBlank()) {
                return new ParameterId(text);
            }
        }
        return null;
    }

    private static YureRootDirection parseYureRootDirection(final String rawDirection) {
        if (rawDirection == null || rawDirection.isBlank()) {
            return null;
        }
        return switch (rawDirection.trim().toUpperCase(Locale.ROOT)) {
            case "TOP" -> YureRootDirection.TOP;
            case "RIGHT" -> YureRootDirection.RIGHT;
            case "BOTTOM" -> YureRootDirection.BOTTOM;
            case "LEFT" -> YureRootDirection.LEFT;
            default -> null;
        };
    }

    private EditorCommandResult textureAtlas(final EditorTextureAtlasRequest request) {
        final VerifiedMemberResolver extended = extendedCommandResolver;
        if (extended == null
                || !extended.authorizesFeature(
                        EditorCommandExtendedVerificationManifest.ADAPTER_SLICE_ID,
                        EditorCommandExtendedVerificationManifest.CAPABILITY_ID,
                        TEXTURE_ATLAS_ALIASES)) {
            return new EditorCommandResult(EditorCommandResult.Status.UNAVAILABLE, request.commandId());
        }
        if (!request.command().supports(extended.cubismVersion())) {
            return new EditorCommandResult(EditorCommandResult.Status.UNSUPPORTED_VERSION, request.commandId());
        }
        support.requireModelingContextSelectors();
        support.requireCanvasEditSelectors();
        support.requireSimpleUndoSelectors();
        VerifiedCommandSupport.requireResolvable(extended, TEXTURE_ATLAS_ALIASES.toArray(String[]::new));
        final VerifiedCommandSupport.ModelingContext context = support.openModelingContext();
        if (support.isCanvasEditing(context.editMode())) {
            return new EditorCommandResult(EditorCommandResult.Status.INVALID_STATE, request.commandId());
        }
        final Object textureManager =
                extended.invoke(Aliases.EXTENDED_MODEL_SOURCE_GET_TEXTURE_MANAGER, context.modelSource());
        if (textureManager == null) {
            return new EditorCommandResult(EditorCommandResult.Status.INVALID_STATE, request.commandId());
        }
        final Object rawAtlases = extended.invoke(Aliases.EXTENDED_TEXTURE_MANAGER_GET_TEXTURE_ATLASES, textureManager);
        if (!(rawAtlases instanceof List<?> atlases) || atlases.isEmpty()) {
            return new EditorCommandResult(EditorCommandResult.Status.INVALID_STATE, request.commandId());
        }
        final Object atlas = resolveTargetAtlas(extended, atlases, request);
        if (atlas == null || !extended.isInstance(Aliases.EXTENDED_TEXTURE_ATLAS_CLASS, atlas)) {
            return new EditorCommandResult(EditorCommandResult.Status.INVALID_STATE, request.commandId());
        }
        final String oldName = (String) extended.invoke(Aliases.EXTENDED_TEXTURE_ATLAS_GET_NAME, atlas);
        final int oldWidth = (Integer) extended.invoke(Aliases.EXTENDED_TEXTURE_ATLAS_GET_WIDTH, atlas);
        final int oldHeight = (Integer) extended.invoke(Aliases.EXTENDED_TEXTURE_ATLAS_GET_HEIGHT, atlas);
        final int undoPosBefore = support.undoPosition(context.editMode());
        final Object groupUndo = support.beginCanvasEdit(context, "Texture Atlas");
        try {
            support.admitSimpleUndo(groupUndo, "Texture Atlas", atlas);
            extended.invoke(Aliases.EXTENDED_TEXTURE_ATLAS_SET_NAME, atlas, request.atlasName());
            extended.invoke(Aliases.EXTENDED_TEXTURE_ATLAS_SET_WIDTH, atlas, request.width());
            extended.invoke(Aliases.EXTENDED_TEXTURE_ATLAS_SET_HEIGHT, atlas, request.height());
            final String actualName = (String) extended.invoke(Aliases.EXTENDED_TEXTURE_ATLAS_GET_NAME, atlas);
            final int actualWidth = (Integer) extended.invoke(Aliases.EXTENDED_TEXTURE_ATLAS_GET_WIDTH, atlas);
            final int actualHeight = (Integer) extended.invoke(Aliases.EXTENDED_TEXTURE_ATLAS_GET_HEIGHT, atlas);
            if (!request.atlasName().equals(actualName)
                    || actualWidth != request.width()
                    || actualHeight != request.height()) {
                throw new IllegalStateException("Texture atlas readback mismatch");
            }
            support.endCanvasEditAndMarkDirty(context);
            return new EditorCommandResult(EditorCommandResult.Status.EXECUTED, request.commandId());
        } catch (RuntimeException | Error failure) {
            // @containment-exempt: rollback and readback unified in single boundary with fatal original preserved
            throw support.rollbackOrThrow(context.editMode(), undoPosBefore, failure, () -> {
                final String nameAfter = (String) extended.invoke(Aliases.EXTENDED_TEXTURE_ATLAS_GET_NAME, atlas);
                final int widthAfter = (Integer) extended.invoke(Aliases.EXTENDED_TEXTURE_ATLAS_GET_WIDTH, atlas);
                final int heightAfter = (Integer) extended.invoke(Aliases.EXTENDED_TEXTURE_ATLAS_GET_HEIGHT, atlas);
                if (!Objects.equals(oldName, nameAfter) || widthAfter != oldWidth || heightAfter != oldHeight) {
                    throw new VerifiedTypedEditorCommandOperations.RollbackFailed(
                            "texture atlas rollback unverified: name=" + nameAfter + " size=" + widthAfter + "x"
                                    + heightAfter + " expected name=" + oldName + " size=" + oldWidth + "x"
                                    + oldHeight,
                            null);
                }
            });
        }
    }

    private static Object resolveTargetAtlas(
            final VerifiedMemberResolver extended, final List<?> atlases, final EditorTextureAtlasRequest request) {
        if (request.targetAtlasName() != null) {
            for (Object candidate : atlases) {
                if (candidate != null && extended.isInstance(Aliases.EXTENDED_TEXTURE_ATLAS_CLASS, candidate)) {
                    final Object name = extended.invoke(Aliases.EXTENDED_TEXTURE_ATLAS_GET_NAME, candidate);
                    if (request.targetAtlasName().equals(name)) {
                        return candidate;
                    }
                }
            }
            return null;
        }
        if (request.targetAtlasIndex() != null) {
            final int index = request.targetAtlasIndex();
            return index >= 0 && index < atlases.size() ? atlases.get(index) : null;
        }
        return atlases.get(0);
    }
}
