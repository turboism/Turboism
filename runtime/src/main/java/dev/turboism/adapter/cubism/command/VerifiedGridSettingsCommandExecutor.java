package dev.turboism.adapter.cubism.command;

import dev.turboism.adapter.cubism.command.VerifiedTypedEditorCommandOperations.Aliases;
import dev.turboism.adapter.cubism.command.VerifiedTypedEditorCommandOperations.RollbackFailed;
import dev.turboism.core.runtime.work.FatalErrors;
import dev.turboism.mapping.verification.VerifiedMemberResolver;
import dev.turboism.sdk.cubism.command.EditorCommandResult;
import dev.turboism.sdk.cubism.command.EditorGridSettingsRequest;
import dev.turboism.sdk.cubism.command.EditorParameterizedCommand;
import dev.turboism.sdk.cubism.command.EditorParameterizedRequest;
import dev.turboism.sdk.cubism.model.Color;
import java.nio.file.Path;
import java.util.List;
import java.util.Objects;
import java.util.Set;

/** Domain-scoped executor for modeling grid spacing and color settings commands. */
final class VerifiedGridSettingsCommandExecutor implements VerifiedParameterizedCommandExecutor {

    private static final Set<EditorParameterizedCommand> SUPPORTED = Set.of(EditorParameterizedCommand.GRID_SETTING);

    private final VerifiedCommandSupport support;

    VerifiedGridSettingsCommandExecutor(final VerifiedCommandSupport support) {
        this.support = Objects.requireNonNull(support, "support");
    }

    @Override
    public Set<EditorParameterizedCommand> supportedCommands() {
        return SUPPORTED;
    }

    @Override
    public EditorCommandResult execute(final EditorParameterizedRequest request, final Path resolvedFile) {
        final EditorGridSettingsRequest settings = (EditorGridSettingsRequest) request;
        support.requireResolvable(
                Aliases.GRID_ENTITY,
                Aliases.GRID_DEVELOPER_SETTING,
                Aliases.GRID_GET_SPACING,
                Aliases.GRID_GET_COLOR,
                Aliases.GRID_GET_JCOLOR,
                Aliases.GRID_GET_BOLD,
                Aliases.GRID_SET_SPACING,
                Aliases.GRID_SET_COLOR,
                Aliases.GRID_COLOR_CREATE,
                Aliases.CANVAS_CURRENT_VIEW_CONTEXT,
                Aliases.CANVAS_MODELING_VIEW,
                Aliases.CANVAS_DOC_SIZE,
                Aliases.CANVAS_SIZE_WIDTH,
                Aliases.CANVAS_SIZE_HEIGHT,
                Aliases.CANVAS_COMPLETE_PACK,
                Aliases.GRID_ALL_VIEW_CONTEXTS,
                Aliases.GRID_MODELING_DRAW,
                Aliases.GRID_ENTITY_FROM_DRAW,
                Aliases.GRID_SET_RESET,
                Aliases.GRID_UPDATE_MANAGER,
                Aliases.GRID_REPAINT_DEFAULT,
                support.appInstanceAlias());
        final VerifiedMemberResolver resolver = support.resolver();
        final Object entity = resolver.readStaticField(Aliases.GRID_ENTITY);
        final Object developerSetting = resolver.readStaticField(Aliases.GRID_DEVELOPER_SETTING);
        final Object viewContext = resolver.invoke(Aliases.CANVAS_CURRENT_VIEW_CONTEXT, support.appInstance());
        final Object document = support.modelingDocument(viewContext);
        if (document == null) {
            return new EditorCommandResult(EditorCommandResult.Status.INVALID_STATE, request.commandId());
        }
        final int currentSpacing = (Integer) resolver.invoke(Aliases.GRID_GET_SPACING, entity);
        final int currentRgb = currentColorRgb(developerSetting);
        if (currentSpacing == settings.spacingPixels() && currentRgb == rgb(settings.color())) {
            return new EditorCommandResult(EditorCommandResult.Status.EXECUTED, request.commandId());
        }
        final int minimum = (Integer) resolver.invoke(Aliases.GRID_GET_BOLD, entity);
        if (settings.spacingPixels() < minimum) {
            return new EditorCommandResult(EditorCommandResult.Status.INVALID_STATE, request.commandId());
        }
        final Object documentSize = resolver.invoke(Aliases.CANVAS_DOC_SIZE, viewContext);
        final int documentWidth = (Integer) resolver.invoke(Aliases.CANVAS_SIZE_WIDTH, documentSize);
        final int documentHeight = (Integer) resolver.invoke(Aliases.CANVAS_SIZE_HEIGHT, documentSize);
        if (settings.spacingPixels() > Math.min(documentWidth, documentHeight)) {
            return new EditorCommandResult(EditorCommandResult.Status.INVALID_STATE, request.commandId());
        }
        final Object hostColor = resolver.construct(
                Aliases.GRID_COLOR_CREATE,
                Math.round(settings.color().red() * 255.0f),
                Math.round(settings.color().green() * 255.0f),
                Math.round(settings.color().blue() * 255.0f));
        try {
            resolver.invoke(Aliases.GRID_SET_COLOR, developerSetting, hostColor);
            resolver.invoke(Aliases.GRID_SET_SPACING, entity, settings.spacingPixels());
            refreshGrid();
        } catch (RuntimeException | Error failure) {
            // @containment-exempt: rollback failure prioritized over ordinary failure, but fatal original preserved
            try {
                rollbackGrid(developerSetting, entity, currentSpacing, currentRgb);
            } catch (RuntimeException | Error rollbackFailure) {
                // @containment-exempt: rollback failure merged with fatal prioritized before rethrow
                throw FatalErrors.propagate(FatalErrors.mergeForCleanup(rollbackFailure, failure));
            }
            throw failure;
        }
        return new EditorCommandResult(EditorCommandResult.Status.EXECUTED, request.commandId());
    }

    private void rollbackGrid(
            final Object developerSetting, final Object entity, final int oldSpacing, final int oldRgb) {
        final VerifiedMemberResolver resolver = support.resolver();
        Throwable failure = null;
        try {
            final Object oldColor = resolver.construct(
                    Aliases.GRID_COLOR_CREATE, (oldRgb >> 16) & 0xFF, (oldRgb >> 8) & 0xFF, oldRgb & 0xFF);
            resolver.invoke(Aliases.GRID_SET_COLOR, developerSetting, oldColor);
            resolver.invoke(Aliases.GRID_SET_SPACING, entity, oldSpacing);
        } catch (RuntimeException restoreFailure) {
            failure = restoreFailure;
        }
        try {
            refreshGrid();
        } catch (RuntimeException refreshFailure) {
            failure = failure == null ? refreshFailure : failure;
        }
        final boolean spacingRestored;
        final boolean colorRestored;
        try {
            spacingRestored = (Integer) resolver.invoke(Aliases.GRID_GET_SPACING, entity) == oldSpacing;
            colorRestored = currentColorRgb(developerSetting) == oldRgb;
        } catch (RuntimeException readbackFailure) {
            failure = failure == null ? readbackFailure : failure;
            throw new RollbackFailed("grid rollback could not be read back", failure);
        }
        if (failure != null || !spacingRestored || !colorRestored) {
            throw new RollbackFailed(
                    "grid rollback unverified: failure=" + failure + " spacing=" + spacingRestored + " color="
                            + colorRestored,
                    failure);
        }
    }

    private void refreshGrid() {
        final VerifiedMemberResolver resolver = support.resolver();
        final Object app = support.appInstance();
        final Object pack = resolver.invoke(Aliases.CANVAS_COMPLETE_PACK, app);
        final List<?> viewContexts = (List<?>) resolver.invoke(Aliases.GRID_ALL_VIEW_CONTEXTS, pack);
        for (Object candidate : viewContexts) {
            if (resolver.isInstance(Aliases.CANVAS_MODELING_VIEW, candidate)) {
                final Object drawImpl = resolver.invoke(Aliases.GRID_MODELING_DRAW, candidate);
                final Object gridEntity = resolver.invoke(Aliases.GRID_ENTITY_FROM_DRAW, drawImpl);
                resolver.invoke(Aliases.GRID_SET_RESET, gridEntity, true);
            }
        }
        final Object updateManager = resolver.invoke(Aliases.GRID_UPDATE_MANAGER, pack);
        resolver.invokeStatic(Aliases.GRID_REPAINT_DEFAULT, updateManager, null, 1, null);
    }

    private int currentColorRgb(final Object developerSetting) {
        final VerifiedMemberResolver resolver = support.resolver();
        final Object hostColor = resolver.invoke(Aliases.GRID_GET_COLOR, developerSetting);
        final Object jColor = resolver.invoke(Aliases.GRID_GET_JCOLOR, hostColor);
        return ((java.awt.Color) jColor).getRGB() & 0xFFFFFF;
    }

    private static int rgb(final Color color) {
        return (Math.round(color.red() * 255.0f) << 16)
                | (Math.round(color.green() * 255.0f) << 8)
                | Math.round(color.blue() * 255.0f);
    }
}
