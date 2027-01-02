package dev.turboism.adapter.cubism.command;

import dev.turboism.adapter.cubism.command.VerifiedTypedEditorCommandOperations.Aliases;
import dev.turboism.adapter.cubism.command.VerifiedTypedEditorCommandOperations.RollbackFailed;
import dev.turboism.core.runtime.work.FatalErrors;
import dev.turboism.mapping.verification.resolver.VerifiedMemberResolver;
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
        final Object entity =
                support.callSites(resolver).gridEntityStaticField().readStatic();
        final Object developerSetting =
                support.callSites(resolver).gridDeveloperSettingStaticField().readStatic();
        final Object viewContext =
                support.callSites(resolver).canvasCurrentViewContext().invoke(support.appInstance());
        final Object document = support.modelingDocument(viewContext);
        if (document == null) {
            return new EditorCommandResult(EditorCommandResult.Status.INVALID_STATE, request.commandId());
        }
        final int currentSpacing =
                (Integer) support.callSites(resolver).gridGetSpacing().invoke(entity);
        final int currentRgb = currentColorRgb(developerSetting);
        if (currentSpacing == settings.spacingPixels() && currentRgb == rgb(settings.color())) {
            return new EditorCommandResult(EditorCommandResult.Status.EXECUTED, request.commandId());
        }
        final int minimum = (Integer) support.callSites(resolver).gridGetBold().invoke(entity);
        if (settings.spacingPixels() < minimum) {
            return new EditorCommandResult(EditorCommandResult.Status.INVALID_STATE, request.commandId());
        }
        final Object documentSize = support.callSites(resolver).canvasDocSize().invoke(viewContext);
        final int documentWidth =
                (Integer) support.callSites(resolver).canvasSizeWidth().invoke(documentSize);
        final int documentHeight =
                (Integer) support.callSites(resolver).canvasSizeHeight().invoke(documentSize);
        if (settings.spacingPixels() > Math.min(documentWidth, documentHeight)) {
            return new EditorCommandResult(EditorCommandResult.Status.INVALID_STATE, request.commandId());
        }
        final Object hostColor = support.callSites(resolver)
                .newGridColorCreate()
                .construct(
                        Math.round(settings.color().red() * 255.0f),
                        Math.round(settings.color().green() * 255.0f),
                        Math.round(settings.color().blue() * 255.0f));
        try {
            support.callSites(resolver).gridSetColor().invoke(developerSetting, hostColor);
            support.callSites(resolver).gridSetSpacing().invoke(entity, settings.spacingPixels());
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
            final Object oldColor = support.callSites(resolver)
                    .newGridColorCreate()
                    .construct((oldRgb >> 16) & 0xFF, (oldRgb >> 8) & 0xFF, oldRgb & 0xFF);
            support.callSites(resolver).gridSetColor().invoke(developerSetting, oldColor);
            support.callSites(resolver).gridSetSpacing().invoke(entity, oldSpacing);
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
            spacingRestored =
                    (Integer) support.callSites(resolver).gridGetSpacing().invoke(entity) == oldSpacing;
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
        final Object pack = support.callSites(resolver).canvasCompletePack().invoke(app);
        final List<?> viewContexts =
                (List<?>) support.callSites(resolver).gridAllViewContexts().invoke(pack);
        for (Object candidate : viewContexts) {
            if (support.callSites(resolver).canvasModelingViewClass().isInstance(candidate)) {
                final Object drawImpl =
                        support.callSites(resolver).gridModelingDraw().invoke(candidate);
                final Object gridEntity =
                        support.callSites(resolver).gridEntityFromDraw().invoke(drawImpl);
                support.callSites(resolver).gridSetReset().invoke(gridEntity, true);
            }
        }
        final Object updateManager =
                support.callSites(resolver).gridUpdateManager().invoke(pack);
        support.callSites(resolver).gridRepaintDefaultStatic().invokeStatic(updateManager, null, 1, null);
    }

    private int currentColorRgb(final Object developerSetting) {
        final VerifiedMemberResolver resolver = support.resolver();
        final Object hostColor = support.callSites(resolver).gridGetColor().invoke(developerSetting);
        final Object jColor = support.callSites(resolver).gridGetJcolor().invoke(hostColor);
        return ((java.awt.Color) jColor).getRGB() & 0xFFFFFF;
    }

    private static int rgb(final Color color) {
        return (Math.round(color.red() * 255.0f) << 16)
                | (Math.round(color.green() * 255.0f) << 8)
                | Math.round(color.blue() * 255.0f);
    }
}
