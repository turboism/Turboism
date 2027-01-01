package dev.turboism.adapter.host;

import dev.turboism.adapter.cubism.command.VerifiedEditorCommandAdapter;
import dev.turboism.adapter.cubism.editor.EditorBackedCubismModelAccess;
import dev.turboism.sdk.cubism.command.EditorCommandResult;
import dev.turboism.sdk.cubism.externalapp.ExternalAppLinkService;
import java.util.function.Supplier;

/**
 * Binds session-owned domain lifecycle publishers onto a connected
 * {@link VerifiedEditorCommandAdapter}.
 */
final class HostEditorCommandLifecycleBinding {

    private HostEditorCommandLifecycleBinding() {}

    static void bind(
            final HostSessionCoordinators coordinators,
            final HostAdapterConnection candidate,
            final ExternalAppLinkService externalAppLinkService) {
        final var editorCommands = candidate.editorCommands();
        if (!(editorCommands instanceof VerifiedEditorCommandAdapter verifiedCommands)) {
            return;
        }
        final Supplier<String> modelIdentitySupplier =
                candidate.modelAccess() instanceof EditorBackedCubismModelAccess editorAccess
                        ? editorAccess::currentModelIdentity
                        : null;
        verifiedCommands.bindPsdTextureReplaceLifecycleEvents(
                coordinators.psdTextureReplaceLifecycleEvents(), modelIdentitySupplier);
        verifiedCommands.bindParameterStructureLifecycleEvents(
                coordinators.parameterStructureLifecycleEvents(), modelIdentitySupplier);
        verifiedCommands.bindModelObjectLifecycleEvents(coordinators.modelObjectLifecycleEvents());
        verifiedCommands.bindShapeCopyPasteLifecycleEvents(coordinators.shapeCopyPasteLifecycleEvents());
        verifiedCommands.bindModelingCommandLifecycleEvents(coordinators.modelingCommandLifecycleEvents());
        verifiedCommands.bindTextureAtlasLifecycleEvents(
                coordinators.textureAtlasLayouts().lifecycleEvents());
        final var meshEvents = coordinators.meshEditLifecycleEvents();
        verifiedCommands.bindMeshEditCommandLifecycle((operation, commandId, action) -> meshEvents.runLifecycle(
                operation,
                1,
                () -> new EditorCommandResult(EditorCommandResult.Status.REJECTED, commandId),
                action,
                result -> result != null && result.executed()));
        if (externalAppLinkService != null) {
            verifiedCommands.bindExternalAppStartDelegate(externalAppLinkService::start);
        }
    }
}
