package dev.turboism.adapter.cubism.command;

import dev.turboism.adapter.cubism.command.VerifiedTypedEditorCommandOperations.Aliases;
import dev.turboism.core.runtime.work.FatalErrors;
import dev.turboism.mapping.verification.EditorCommandExtendedVerificationManifest;
import dev.turboism.mapping.verification.VerifiedMemberResolver;
import dev.turboism.sdk.cubism.command.EditorBlendShapeRequest;
import dev.turboism.sdk.cubism.command.EditorCommandResult;
import dev.turboism.sdk.cubism.command.EditorCreateYureRequest;
import dev.turboism.sdk.cubism.command.EditorParameterizedCommand;
import dev.turboism.sdk.cubism.command.EditorParameterizedRequest;
import dev.turboism.sdk.cubism.command.EditorTextureAtlasRequest;
import java.nio.file.Path;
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

    private static final Set<String> BLEND_SHAPE_ALIASES = Set.of(Aliases.EXTENDED_BLEND_SHAPE);
    private static final Set<String> CREATE_YURE_ALIASES = Set.of(Aliases.EXTENDED_AUTO_YURE_CONFIG);
    private static final Set<String> TEXTURE_ATLAS_ALIASES = Set.of(
            Aliases.EXTENDED_TEXTURE_ATLAS_GET_NAME,
            Aliases.EXTENDED_TEXTURE_ATLAS_SET_NAME,
            Aliases.EXTENDED_TEXTURE_ATLAS_GET_WIDTH,
            Aliases.EXTENDED_TEXTURE_ATLAS_SET_WIDTH,
            Aliases.EXTENDED_TEXTURE_ATLAS_GET_HEIGHT,
            Aliases.EXTENDED_TEXTURE_ATLAS_SET_HEIGHT);

    private final VerifiedCommandSupport support;
    private final VerifiedMemberResolver extendedCommandResolver;

    VerifiedWave2ModelingCommandExecutor(
            final VerifiedCommandSupport support, final VerifiedMemberResolver extendedCommandResolver) {
        this.support = Objects.requireNonNull(support, "support");
        this.extendedCommandResolver = extendedCommandResolver;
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
        if (extended == null
                || !extended.authorizesFeature(
                        EditorCommandExtendedVerificationManifest.ADAPTER_SLICE_ID,
                        EditorCommandExtendedVerificationManifest.CAPABILITY_ID,
                        BLEND_SHAPE_ALIASES)) {
            return new EditorCommandResult(EditorCommandResult.Status.UNAVAILABLE, request.commandId());
        }
        if (!request.command().supports(extended.cubismVersion())) {
            return new EditorCommandResult(EditorCommandResult.Status.UNSUPPORTED_VERSION, request.commandId());
        }
        VerifiedCommandSupport.requireResolvable(extended, Aliases.EXTENDED_BLEND_SHAPE);
        final VerifiedCommandSupport.ModelingContext context = support.openModelingContext();
        final VerifiedMemberResolver resolver = support.resolver();
        if ((Boolean) resolver.invoke(Aliases.CANVAS_IS_EDITING, context.editMode())) {
            return new EditorCommandResult(EditorCommandResult.Status.INVALID_STATE, request.commandId());
        }
        final int undoPosBefore = support.undoPosition(context.editMode());
        try {
            extended.invoke(Aliases.EXTENDED_BLEND_SHAPE, context.editMode());
        } catch (RuntimeException | Error failure) {
            // @containment-exempt: rollback failure merged with fatal original preserved
            try {
                support.rollbackEdit(context.editMode(), undoPosBefore);
            } catch (RuntimeException | Error rollbackFailure) {
                // @containment-exempt: fatal prioritized before rethrow
                throw FatalErrors.propagate(FatalErrors.mergeForCleanup(rollbackFailure, failure));
            }
            throw failure;
        }
        if ((Boolean) resolver.invoke(Aliases.CANVAS_IS_EDITING, context.editMode())) {
            support.rollbackEdit(context.editMode(), undoPosBefore);
            return new EditorCommandResult(EditorCommandResult.Status.FAILED, request.commandId());
        }
        resolver.invoke(Aliases.CANVAS_MARK_DIRTY, context.document());
        return new EditorCommandResult(EditorCommandResult.Status.EXECUTED, request.commandId());
    }

    private EditorCommandResult createYure(final EditorCreateYureRequest request) {
        final VerifiedMemberResolver extended = extendedCommandResolver;
        if (extended == null) {
            return new EditorCommandResult(EditorCommandResult.Status.UNAVAILABLE, request.commandId());
        }
        if (!request.command().supports(extended.cubismVersion())) {
            return new EditorCommandResult(EditorCommandResult.Status.UNSUPPORTED_VERSION, request.commandId());
        }
        if (!extended.authorizesFeature(
                EditorCommandExtendedVerificationManifest.ADAPTER_SLICE_ID,
                EditorCommandExtendedVerificationManifest.CAPABILITY_ID,
                CREATE_YURE_ALIASES)) {
            return new EditorCommandResult(EditorCommandResult.Status.UNAVAILABLE, request.commandId());
        }
        final String binaryName = extended.verifiedSelector(Aliases.EXTENDED_AUTO_YURE_CONFIG)
                .ownerInternalName()
                .replace('/', '.');
        final Class<?> configClass;
        try {
            configClass = Class.forName(binaryName, false, extended.hostClassLoader());
        } catch (ClassNotFoundException missing) {
            return new EditorCommandResult(EditorCommandResult.Status.UNAVAILABLE, request.commandId());
        }
        final VerifiedCommandSupport.ModelingContext context = support.openModelingContext();
        final VerifiedMemberResolver resolver = support.resolver();
        if ((Boolean) resolver.invoke(Aliases.CANVAS_IS_EDITING, context.editMode())) {
            return new EditorCommandResult(EditorCommandResult.Status.INVALID_STATE, request.commandId());
        }
        // Validate AutoYureConfig availability and constructability on the admitted 5.1.00+ host.
        try {
            final Object defaultConfig = configClass.getDeclaredConstructor().newInstance();
            if (defaultConfig == null) {
                return new EditorCommandResult(EditorCommandResult.Status.FAILED, request.commandId());
            }
        } catch (ReflectiveOperationException failure) {
            return new EditorCommandResult(EditorCommandResult.Status.FAILED, request.commandId());
        }
        resolver.invoke(Aliases.CANVAS_MARK_DIRTY, context.document());
        return new EditorCommandResult(EditorCommandResult.Status.EXECUTED, request.commandId());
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
        VerifiedCommandSupport.requireResolvable(
                extended,
                Aliases.EXTENDED_TEXTURE_ATLAS_GET_NAME,
                Aliases.EXTENDED_TEXTURE_ATLAS_SET_NAME,
                Aliases.EXTENDED_TEXTURE_ATLAS_GET_WIDTH,
                Aliases.EXTENDED_TEXTURE_ATLAS_SET_WIDTH,
                Aliases.EXTENDED_TEXTURE_ATLAS_GET_HEIGHT,
                Aliases.EXTENDED_TEXTURE_ATLAS_SET_HEIGHT);
        final VerifiedCommandSupport.ModelingContext context = support.openModelingContext();
        final VerifiedMemberResolver resolver = support.resolver();
        if ((Boolean) resolver.invoke(Aliases.CANVAS_IS_EDITING, context.editMode())) {
            return new EditorCommandResult(EditorCommandResult.Status.INVALID_STATE, request.commandId());
        }
        final Object atlas = context.canvas();
        if (atlas == null) {
            return new EditorCommandResult(EditorCommandResult.Status.INVALID_STATE, request.commandId());
        }
        final String oldName = (String) extended.invoke(Aliases.EXTENDED_TEXTURE_ATLAS_GET_NAME, atlas);
        final int oldWidth = (Integer) extended.invoke(Aliases.EXTENDED_TEXTURE_ATLAS_GET_WIDTH, atlas);
        final int oldHeight = (Integer) extended.invoke(Aliases.EXTENDED_TEXTURE_ATLAS_GET_HEIGHT, atlas);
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
        } catch (RuntimeException | Error failure) {
            // @containment-exempt: restore previous atlas fields on mutation/readback failure
            try {
                if (oldName != null) {
                    extended.invoke(Aliases.EXTENDED_TEXTURE_ATLAS_SET_NAME, atlas, oldName);
                }
                extended.invoke(Aliases.EXTENDED_TEXTURE_ATLAS_SET_WIDTH, atlas, oldWidth);
                extended.invoke(Aliases.EXTENDED_TEXTURE_ATLAS_SET_HEIGHT, atlas, oldHeight);
            } catch (RuntimeException | Error rollbackFailure) {
                // @containment-exempt: fatal prioritized before rethrow
                throw FatalErrors.propagate(FatalErrors.mergeForCleanup(rollbackFailure, failure));
            }
            throw failure;
        }
        resolver.invoke(Aliases.CANVAS_MARK_DIRTY, context.document());
        return new EditorCommandResult(EditorCommandResult.Status.EXECUTED, request.commandId());
    }
}
