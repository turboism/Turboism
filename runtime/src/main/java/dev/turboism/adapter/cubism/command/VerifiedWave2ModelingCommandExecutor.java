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
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.Set;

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
            Aliases.EXTENDED_FORM_INTERPOLATE);
    private static final Set<String> CREATE_YURE_ALIASES = Set.of(
            Aliases.EXTENDED_AUTO_YURE_CONFIG,
            Aliases.EXTENDED_MODEL_SOURCE_GET_ALL_PARAMETERS,
            Aliases.EXTENDED_PARAMETER_GET_GUID,
            Aliases.EXTENDED_WARP_DEFORMER_CLASS,
            Aliases.EXTENDED_YURE_DEFORM_CONFIG_CTOR,
            Aliases.EXTENDED_YURE_ROOT_DIRECTION_VALUE_OF,
            Aliases.EXTENDED_AUTO_YURE_CONFIG_CTOR,
            Aliases.EXTENDED_AUTO_YURE_CONFIG_IS_SYNC_LEFT_RIGHT,
            Aliases.EXTENDED_AUTO_YURE_CONFIG_GET_ROOT_DIRECTION,
            Aliases.EXTENDED_AUTO_YURE_CONFIG_IS_FLIP,
            Aliases.EXTENDED_AUTO_YURE_EXTENSION_CLASS,
            Aliases.EXTENDED_AUTO_YURE_EXTENSION_CTOR,
            Aliases.EXTENDED_AUTO_YURE_EXTENSION_ADD_CONFIG,
            Aliases.EXTENDED_AUTO_YURE_EXTENSION_GET_CONFIG,
            Aliases.EXTENDED_CONTROLLABLE_GET_EXTENSIONS,
            Aliases.EXTENDED_CONTROLLABLE_ADD_EXTENSION,
            Aliases.EXTENDED_MODEL_SOURCE_UPDATE_INSTANCES);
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

    private final VerifiedCommandSupport support;
    private final VerifiedMemberResolver extendedCommandResolver;
    private final VerifiedMemberResolver modelingCommandResolver;

    VerifiedWave2ModelingCommandExecutor(
            final VerifiedCommandSupport support,
            final VerifiedMemberResolver extendedCommandResolver,
            final VerifiedMemberResolver modelingCommandResolver) {
        this.support = Objects.requireNonNull(support, "support");
        this.extendedCommandResolver = extendedCommandResolver;
        this.modelingCommandResolver = modelingCommandResolver;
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
        VerifiedCommandSupport.requireResolvable(extended, BLEND_SHAPE_ALIASES.toArray(String[]::new));
        VerifiedCommandSupport.requireResolvable(
                modelingCommandResolver, Aliases.MODELING_SELECTOR, Aliases.MODELING_SELECTED_OBJECTS);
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
            if (currentKeyform != null && calculatedForm != null) {
                targets.add(new BlendTarget(currentKeyform, calculatedForm));
            }
        }
        if (targets.isEmpty()) {
            return new EditorCommandResult(EditorCommandResult.Status.INVALID_STATE, request.commandId());
        }
        final int undoPosBefore = support.undoPosition(context.editMode());
        support.beginCanvasEdit(context, "Blend Shape");
        try {
            for (BlendTarget target : targets) {
                extended.invoke(
                        Aliases.EXTENDED_FORM_INTERPOLATE, target.currentKeyform(), target.calculatedForm(), 1.0f);
            }
            support.endCanvasEditAndMarkDirty(context);
            return new EditorCommandResult(EditorCommandResult.Status.EXECUTED, request.commandId());
        } catch (RuntimeException | Error failure) {
            // @containment-exempt: rollback failure merged with fatal original preserved
            throw support.rollbackOrThrow(context.editMode(), undoPosBefore, failure);
        }
    }

    private record BlendTarget(Object currentKeyform, Object calculatedForm) {}

    private EditorCommandResult createYure(final EditorCreateYureRequest request) {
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
                        CREATE_YURE_ALIASES)) {
            return new EditorCommandResult(EditorCommandResult.Status.UNAVAILABLE, request.commandId());
        }
        support.requireModelingContextSelectors();
        support.requireCanvasEditSelectors();
        VerifiedCommandSupport.requireResolvable(extended, CREATE_YURE_ALIASES.toArray(String[]::new));
        VerifiedCommandSupport.requireResolvable(
                modelingCommandResolver, Aliases.MODELING_SELECTOR, Aliases.MODELING_SELECTED_OBJECTS);
        final VerifiedCommandSupport.ModelingContext context = support.openModelingContext();
        if (support.isCanvasEditing(context.editMode())) {
            return new EditorCommandResult(EditorCommandResult.Status.INVALID_STATE, request.commandId());
        }
        final Object rawParameters =
                extended.invoke(Aliases.EXTENDED_MODEL_SOURCE_GET_ALL_PARAMETERS, context.modelSource());
        if (!(rawParameters instanceof List<?> parameters) || parameters.isEmpty()) {
            return new EditorCommandResult(EditorCommandResult.Status.INVALID_STATE, request.commandId());
        }
        final Object parameter = parameters.get(0);
        if (parameter == null) {
            return new EditorCommandResult(EditorCommandResult.Status.INVALID_STATE, request.commandId());
        }
        final Object paramGuid = extended.invoke(Aliases.EXTENDED_PARAMETER_GET_GUID, parameter);
        if (paramGuid == null) {
            return new EditorCommandResult(EditorCommandResult.Status.INVALID_STATE, request.commandId());
        }
        final Object rootDirection = parseYureRootDirection(extended, request.rootDirection());
        if (rootDirection == null) {
            return new EditorCommandResult(EditorCommandResult.Status.INVALID_STATE, request.commandId());
        }
        final List<?> selected = support.selectedObjects(modelingCommandResolver, context.editMode());
        final List<Object> warpDeformers = new ArrayList<>();
        for (Object obj : selected) {
            if (obj != null && extended.isInstance(Aliases.EXTENDED_WARP_DEFORMER_CLASS, obj)) {
                warpDeformers.add(obj);
            }
        }
        if (warpDeformers.isEmpty()) {
            return new EditorCommandResult(EditorCommandResult.Status.INVALID_STATE, request.commandId());
        }
        final Object deformConfig1 = extended.construct(Aliases.EXTENDED_YURE_DEFORM_CONFIG_CTOR);
        final Object deformConfig2 = extended.construct(Aliases.EXTENDED_YURE_DEFORM_CONFIG_CTOR);
        final Object autoYureConfig = extended.construct(
                Aliases.EXTENDED_AUTO_YURE_CONFIG_CTOR,
                deformConfig1,
                deformConfig2,
                request.syncLeftRight(),
                rootDirection,
                request.flip());
        final int undoPosBefore = support.undoPosition(context.editMode());
        support.beginCanvasEdit(context, "Create Yure");
        try {
            for (Object warpDeformer : warpDeformers) {
                final Object extension = getOrAttachAutoYureExtension(extended, warpDeformer);
                extended.invoke(Aliases.EXTENDED_AUTO_YURE_EXTENSION_ADD_CONFIG, extension, paramGuid, autoYureConfig);
                final Object readback =
                        extended.invoke(Aliases.EXTENDED_AUTO_YURE_EXTENSION_GET_CONFIG, extension, paramGuid);
                if (readback == null) {
                    throw new IllegalStateException("AutoYure config readback returned null");
                }
                final boolean actualSync =
                        (Boolean) extended.invoke(Aliases.EXTENDED_AUTO_YURE_CONFIG_IS_SYNC_LEFT_RIGHT, readback);
                final Object actualDirection =
                        extended.invoke(Aliases.EXTENDED_AUTO_YURE_CONFIG_GET_ROOT_DIRECTION, readback);
                final boolean actualFlip =
                        (Boolean) extended.invoke(Aliases.EXTENDED_AUTO_YURE_CONFIG_IS_FLIP, readback);
                if (actualSync != request.syncLeftRight()
                        || !Objects.equals(actualDirection, rootDirection)
                        || actualFlip != request.flip()) {
                    throw new IllegalStateException("AutoYure config readback mismatch");
                }
            }
            extended.invoke(Aliases.EXTENDED_MODEL_SOURCE_UPDATE_INSTANCES, context.modelSource());
            support.endCanvasEditAndMarkDirty(context);
            return new EditorCommandResult(EditorCommandResult.Status.EXECUTED, request.commandId());
        } catch (RuntimeException | Error failure) {
            // @containment-exempt: rollback failure merged with fatal original preserved
            throw support.rollbackOrThrow(context.editMode(), undoPosBefore, failure);
        }
    }

    private static final Set<String> VALID_YURE_ROOT_DIRECTIONS = Set.of("TOP", "RIGHT", "BOTTOM", "LEFT");

    private static Object parseYureRootDirection(final VerifiedMemberResolver extended, final String rawDirection) {
        if (rawDirection == null || rawDirection.isBlank()) {
            return null;
        }
        final String normalized = rawDirection.trim().toUpperCase(Locale.ROOT);
        if (!VALID_YURE_ROOT_DIRECTIONS.contains(normalized)) {
            return null;
        }
        return extended.invokeStatic(Aliases.EXTENDED_YURE_ROOT_DIRECTION_VALUE_OF, normalized);
    }

    private static Object getOrAttachAutoYureExtension(
            final VerifiedMemberResolver extended, final Object warpDeformer) {
        final Object rawExtensions = extended.invoke(Aliases.EXTENDED_CONTROLLABLE_GET_EXTENSIONS, warpDeformer);
        if (rawExtensions instanceof List<?> extensions) {
            for (Object ext : extensions) {
                if (ext != null && extended.isInstance(Aliases.EXTENDED_AUTO_YURE_EXTENSION_CLASS, ext)) {
                    return ext;
                }
            }
        }
        final Object created = extended.construct(Aliases.EXTENDED_AUTO_YURE_EXTENSION_CTOR, warpDeformer);
        extended.invoke(Aliases.EXTENDED_CONTROLLABLE_ADD_EXTENSION, warpDeformer, created, 0);
        return created;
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
        final Object atlas = atlases.get(0);
        if (atlas == null || !extended.isInstance(Aliases.EXTENDED_TEXTURE_ATLAS_CLASS, atlas)) {
            return new EditorCommandResult(EditorCommandResult.Status.INVALID_STATE, request.commandId());
        }
        final String oldName = (String) extended.invoke(Aliases.EXTENDED_TEXTURE_ATLAS_GET_NAME, atlas);
        final int oldWidth = (Integer) extended.invoke(Aliases.EXTENDED_TEXTURE_ATLAS_GET_WIDTH, atlas);
        final int oldHeight = (Integer) extended.invoke(Aliases.EXTENDED_TEXTURE_ATLAS_GET_HEIGHT, atlas);
        final int undoPosBefore = support.undoPosition(context.editMode());
        support.beginCanvasEdit(context, "Texture Atlas");
        try {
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
            // @containment-exempt: restore previous atlas fields and roll back Undo group on failure
            throw support.runCleanupOrThrow(failure, () -> {
                try {
                    if (oldName != null) {
                        extended.invoke(Aliases.EXTENDED_TEXTURE_ATLAS_SET_NAME, atlas, oldName);
                    }
                    extended.invoke(Aliases.EXTENDED_TEXTURE_ATLAS_SET_WIDTH, atlas, oldWidth);
                    extended.invoke(Aliases.EXTENDED_TEXTURE_ATLAS_SET_HEIGHT, atlas, oldHeight);
                } finally {
                    support.rollbackEdit(context.editMode(), undoPosBefore);
                }
            });
        }
    }
}
