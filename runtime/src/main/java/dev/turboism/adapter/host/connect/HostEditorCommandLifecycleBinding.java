package dev.turboism.adapter.host.connect;

import dev.turboism.adapter.cubism.command.export.EditorCommandRouting;
import dev.turboism.adapter.cubism.command.modeling.EditorCommandLifecycleEvents;
import dev.turboism.adapter.cubism.command.modeling.EditorCommandLifecycleHooks;
import dev.turboism.adapter.cubism.lifecycle.ProjectFileLifecycleCoordinator;
import dev.turboism.adapter.cubism.model.ModelObjectLifecycleEvents;
import dev.turboism.adapter.cubism.modeling.ModelingCommandLifecycleEvents;
import dev.turboism.adapter.cubism.shapecopypaste.ShapeCopyPasteLifecycleEvents;
import dev.turboism.adapter.cubism.tempsnapshot.ModelingTempSnapshotLifecycleEvents;
import dev.turboism.adapter.cubism.textureatlas.TextureAtlasLifecycleEvents;
import dev.turboism.core.event.DeferredSemanticLifecycleScope;
import dev.turboism.sdk.cubism.command.EditorCommand;
import dev.turboism.sdk.cubism.command.EditorCommandResult;
import dev.turboism.sdk.cubism.event.ModelObjectLifecycleEvent;
import dev.turboism.sdk.cubism.model.ModelObjectKind;
import dev.turboism.ui.workspace.WorkspaceCoordinator;
import java.util.Optional;
import java.util.function.Supplier;

/**
 * Adapts session-owned domain lifecycle publishers into decoupled
 * {@link EditorCommandLifecycleHooks} for parameterized and no-argument editor commands.
 */
public final class HostEditorCommandLifecycleBinding {

    private HostEditorCommandLifecycleBinding() {}

    /**
     * Builds decoupled {@link EditorCommandLifecycleHooks} backed by the given domain publishers.
     *
     * @param modelObjectEvents optional model-object lifecycle publisher
     * @param shapeCopyPasteEvents optional shape copy/paste lifecycle publisher
     * @param modelingCommandEvents optional modeling-command lifecycle publisher
     * @return the adapted lifecycle hooks bundle
     */
    public static EditorCommandLifecycleHooks hooks(
            final ModelObjectLifecycleEvents modelObjectEvents,
            final ShapeCopyPasteLifecycleEvents shapeCopyPasteEvents,
            final ModelingCommandLifecycleEvents modelingCommandEvents) {
        return hooks(
                modelObjectEvents, shapeCopyPasteEvents, modelingCommandEvents, null, null, null, null, null, null);
    }

    /**
     * Builds decoupled {@link EditorCommandLifecycleHooks} backed by the full set of session-owned
     * domain lifecycle publishers and the generic {@link EditorCommandLifecycleEvents} publisher.
     *
     * @param modelObjectEvents optional model-object lifecycle publisher
     * @param shapeCopyPasteEvents optional shape copy/paste lifecycle publisher
     * @param modelingCommandEvents optional modeling-command lifecycle publisher
     * @param tempSnapshotEvents optional temporary-snapshot lifecycle publisher
     * @param workspaceCoordinator optional workspace coordinator
     * @param textureAtlasEvents optional texture-atlas lifecycle publisher
     * @param projectFileLifecycle optional project-file lifecycle coordinator
     * @param editorCommandEvents optional generic editor-command lifecycle publisher
     * @param modelIdentitySupplier optional supplier resolving the active model identity
     * @return the adapted lifecycle hooks bundle
     */
    public static EditorCommandLifecycleHooks hooks(
            final ModelObjectLifecycleEvents modelObjectEvents,
            final ShapeCopyPasteLifecycleEvents shapeCopyPasteEvents,
            final ModelingCommandLifecycleEvents modelingCommandEvents,
            final ModelingTempSnapshotLifecycleEvents tempSnapshotEvents,
            final WorkspaceCoordinator workspaceCoordinator,
            final TextureAtlasLifecycleEvents textureAtlasEvents,
            final ProjectFileLifecycleCoordinator projectFileLifecycle,
            final EditorCommandLifecycleEvents editorCommandEvents,
            final Supplier<String> modelIdentitySupplier) {
        return new EditorCommandLifecycleHooks(
                adaptModelObject(modelObjectEvents),
                adaptShapeCopyPaste(shapeCopyPasteEvents),
                adaptModelingCommand(modelingCommandEvents),
                adaptNoArgCommand(
                        modelObjectEvents,
                        shapeCopyPasteEvents,
                        modelingCommandEvents,
                        tempSnapshotEvents,
                        workspaceCoordinator,
                        textureAtlasEvents,
                        projectFileLifecycle,
                        editorCommandEvents,
                        modelIdentitySupplier));
    }

    /**
     * Adapts session-owned domain publishers into a pre-dispatch {@link EditorCommandLifecycleHooks.NoArgCommandLifecycle}
     * interceptor routed by {@link EditorCommandRouting#noArgVetoRoute(EditorCommand)}.
     *
     * @param modelObjectEvents optional model-object lifecycle publisher
     * @param shapeCopyPasteEvents optional shape copy/paste lifecycle publisher
     * @param modelingCommandEvents optional modeling-command lifecycle publisher
     * @param tempSnapshotEvents optional temporary-snapshot lifecycle publisher
     * @param workspaceCoordinator optional workspace coordinator
     * @param textureAtlasEvents optional texture-atlas lifecycle publisher
     * @param projectFileLifecycle optional project-file lifecycle coordinator
     * @param editorCommandEvents optional generic editor-command lifecycle publisher
     * @param modelIdentitySupplier optional supplier resolving the active model identity
     * @return the adapted no-arg command interceptor
     */
    public static EditorCommandLifecycleHooks.NoArgCommandLifecycle adaptNoArgCommand(
            final ModelObjectLifecycleEvents modelObjectEvents,
            final ShapeCopyPasteLifecycleEvents shapeCopyPasteEvents,
            final ModelingCommandLifecycleEvents modelingCommandEvents,
            final ModelingTempSnapshotLifecycleEvents tempSnapshotEvents,
            final WorkspaceCoordinator workspaceCoordinator,
            final TextureAtlasLifecycleEvents textureAtlasEvents,
            final ProjectFileLifecycleCoordinator projectFileLifecycle,
            final EditorCommandLifecycleEvents editorCommandEvents,
            final Supplier<String> modelIdentitySupplier) {
        return (command, action) -> {
            final Optional<EditorCommandRouting.NoArgVetoRoute> routeOpt = EditorCommandRouting.noArgVetoRoute(command);
            if (routeOpt.isEmpty()) {
                return action.get();
            }
            final EditorCommandRouting.NoArgVetoRoute route = routeOpt.get();
            final String commandId = command.id();
            final Optional<String> detail = Optional.of(commandId);
            if (route instanceof EditorCommandRouting.NoArgVetoRoute.Clipboard
                    || route instanceof EditorCommandRouting.NoArgVetoRoute.NativeHistory
                    || route instanceof EditorCommandRouting.NoArgVetoRoute.NativeProjectFile) {
                return action.get();
            }
            if (route instanceof EditorCommandRouting.NoArgVetoRoute.ModelObject modelRoute) {
                return runModelObjectRoute(modelObjectEvents, modelRoute, detail, commandId, action);
            }
            if (route instanceof EditorCommandRouting.NoArgVetoRoute.ShapeCopyPaste shapeRoute) {
                return runShapeCopyPasteRoute(shapeCopyPasteEvents, shapeRoute, detail, commandId, action);
            }
            if (route instanceof EditorCommandRouting.NoArgVetoRoute.TempSnapshot snapshotRoute) {
                return runTempSnapshotRoute(tempSnapshotEvents, snapshotRoute, detail, commandId, action);
            }
            if (route instanceof EditorCommandRouting.NoArgVetoRoute.Workspace workspaceRoute) {
                return runWorkspaceRoute(workspaceCoordinator, workspaceRoute, commandId, action);
            }
            if (route instanceof EditorCommandRouting.NoArgVetoRoute.TextureAtlas atlasRoute) {
                return runTextureAtlasRoute(textureAtlasEvents, atlasRoute, commandId, action);
            }
            if (route instanceof EditorCommandRouting.NoArgVetoRoute.ModelingCommand modelingRoute) {
                return runModelingCommandRoute(modelingCommandEvents, modelingRoute, detail, commandId, action);
            }
            if (route instanceof EditorCommandRouting.NoArgVetoRoute.ProjectFile) {
                return runProjectFileRoute(projectFileLifecycle, modelIdentitySupplier, commandId, action);
            }
            if (route instanceof EditorCommandRouting.NoArgVetoRoute.GenericEditorCommand genericRoute) {
                return runGenericEditorCommandRoute(
                        editorCommandEvents, command, genericRoute, detail, commandId, action);
            }
            return DeferredSemanticLifecycleScope.enterIfPresent(action, HostEditorCommandLifecycleBinding::isExecuted);
        };
    }

    private static EditorCommandResult runModelObjectRoute(
            final ModelObjectLifecycleEvents events,
            final EditorCommandRouting.NoArgVetoRoute.ModelObject route,
            final Optional<String> detail,
            final String commandId,
            final Supplier<EditorCommandResult> action) {
        if (events == null || events.isActiveOnCurrentThread()) {
            return DeferredSemanticLifecycleScope.enterIfPresent(action, HostEditorCommandLifecycleBinding::isExecuted);
        }
        if (events.veto(
                        route.operation(),
                        route.kind(),
                        Optional.empty(),
                        Optional.empty(),
                        route.deletePolicy(),
                        detail)
                .isPresent()) {
            DeferredSemanticLifecycleScope.recordVeto();
            return rejected(commandId);
        }
        return DeferredSemanticLifecycleScope.enterIfPresent(
                () -> {
                    events.before(
                            route.operation(),
                            route.kind(),
                            Optional.empty(),
                            Optional.empty(),
                            route.deletePolicy(),
                            detail);
                    boolean succeeded = false;
                    try {
                        final EditorCommandResult result = events.runWithinActiveScope(action);
                        succeeded = isExecuted(result);
                        if (succeeded) {
                            events.on(
                                    route.operation(),
                                    route.kind(),
                                    Optional.empty(),
                                    Optional.empty(),
                                    route.deletePolicy(),
                                    detail);
                        }
                        return result;
                    } finally {
                        events.after(
                                route.operation(),
                                route.kind(),
                                Optional.empty(),
                                Optional.empty(),
                                route.deletePolicy(),
                                succeeded,
                                detail);
                    }
                },
                HostEditorCommandLifecycleBinding::isExecuted);
    }

    private static EditorCommandResult runShapeCopyPasteRoute(
            final ShapeCopyPasteLifecycleEvents events,
            final EditorCommandRouting.NoArgVetoRoute.ShapeCopyPaste route,
            final Optional<String> detail,
            final String commandId,
            final Supplier<EditorCommandResult> action) {
        if (events == null || events.isActiveOnCurrentThread()) {
            return DeferredSemanticLifecycleScope.enterIfPresent(action, HostEditorCommandLifecycleBinding::isExecuted);
        }
        if (events.veto(route.operation(), detail).isPresent()) {
            DeferredSemanticLifecycleScope.recordVeto();
            return rejected(commandId);
        }
        return DeferredSemanticLifecycleScope.enterIfPresent(
                () -> {
                    events.before(route.operation(), detail);
                    boolean succeeded = false;
                    try {
                        final EditorCommandResult result = events.runWithinActiveScope(action);
                        succeeded = isExecuted(result);
                        if (succeeded) {
                            events.on(route.operation(), detail);
                        }
                        return result;
                    } finally {
                        events.after(route.operation(), detail, succeeded);
                    }
                },
                HostEditorCommandLifecycleBinding::isExecuted);
    }

    private static EditorCommandResult runTempSnapshotRoute(
            final ModelingTempSnapshotLifecycleEvents events,
            final EditorCommandRouting.NoArgVetoRoute.TempSnapshot route,
            final Optional<String> detail,
            final String commandId,
            final Supplier<EditorCommandResult> action) {
        if (events == null || events.isActiveOnCurrentThread()) {
            return DeferredSemanticLifecycleScope.enterIfPresent(action, HostEditorCommandLifecycleBinding::isExecuted);
        }
        if (events.veto(route.operation(), route.slotIndex(), detail).isPresent()) {
            DeferredSemanticLifecycleScope.recordVeto();
            return rejected(commandId);
        }
        return DeferredSemanticLifecycleScope.enterIfPresent(
                () -> {
                    events.before(route.operation(), route.slotIndex(), detail);
                    boolean succeeded = false;
                    try {
                        final EditorCommandResult result = events.runWithinActiveScope(action);
                        succeeded = isExecuted(result);
                        if (succeeded) {
                            events.on(route.operation(), route.slotIndex(), detail);
                        }
                        return result;
                    } finally {
                        events.after(route.operation(), route.slotIndex(), detail, succeeded);
                    }
                },
                HostEditorCommandLifecycleBinding::isExecuted);
    }

    private static EditorCommandResult runWorkspaceRoute(
            final WorkspaceCoordinator coordinator,
            final EditorCommandRouting.NoArgVetoRoute.Workspace route,
            final String commandId,
            final Supplier<EditorCommandResult> action) {
        if (coordinator == null) {
            return DeferredSemanticLifecycleScope.enterIfPresent(action, HostEditorCommandLifecycleBinding::isExecuted);
        }
        return coordinator.runCommandLifecycle(
                route.operation(), () -> rejected(commandId), action, HostEditorCommandLifecycleBinding::isExecuted);
    }

    private static EditorCommandResult runTextureAtlasRoute(
            final TextureAtlasLifecycleEvents events,
            final EditorCommandRouting.NoArgVetoRoute.TextureAtlas route,
            final String commandId,
            final Supplier<EditorCommandResult> action) {
        if (events == null || events.isActiveOnCurrentThread()) {
            return DeferredSemanticLifecycleScope.enterIfPresent(action, HostEditorCommandLifecycleBinding::isExecuted);
        }
        if (events.veto(route.operation(), Optional.empty()).isPresent()) {
            DeferredSemanticLifecycleScope.recordVeto();
            return rejected(commandId);
        }
        return DeferredSemanticLifecycleScope.enterIfPresent(
                () -> {
                    events.before(route.operation(), Optional.empty());
                    boolean succeeded = false;
                    try {
                        final EditorCommandResult result = events.runWithinActiveScope(action);
                        succeeded = isExecuted(result);
                        if (succeeded) {
                            events.on(route.operation());
                        }
                        return result;
                    } finally {
                        events.after(route.operation(), succeeded, Optional.empty());
                    }
                },
                HostEditorCommandLifecycleBinding::isExecuted);
    }

    private static EditorCommandResult runModelingCommandRoute(
            final ModelingCommandLifecycleEvents events,
            final EditorCommandRouting.NoArgVetoRoute.ModelingCommand route,
            final Optional<String> detail,
            final String commandId,
            final Supplier<EditorCommandResult> action) {
        if (events == null) {
            return DeferredSemanticLifecycleScope.enterIfPresent(action, HostEditorCommandLifecycleBinding::isExecuted);
        }
        return events.runLifecycle(
                route.operation(),
                detail,
                () -> {
                    DeferredSemanticLifecycleScope.recordVeto();
                    return rejected(commandId);
                },
                action,
                HostEditorCommandLifecycleBinding::isExecuted);
    }

    private static EditorCommandResult runProjectFileRoute(
            final ProjectFileLifecycleCoordinator coordinator,
            final Supplier<String> modelIdentitySupplier,
            final String commandId,
            final Supplier<EditorCommandResult> action) {
        if (coordinator == null) {
            return DeferredSemanticLifecycleScope.enterIfPresent(action, HostEditorCommandLifecycleBinding::isExecuted);
        }
        final Optional<String> modelIdentity = resolveModelIdentity(modelIdentitySupplier);
        return coordinator.runReloadCommandLifecycle(
                modelIdentity, () -> rejected(commandId), action, HostEditorCommandLifecycleBinding::isExecuted);
    }

    private static EditorCommandResult runGenericEditorCommandRoute(
            final EditorCommandLifecycleEvents events,
            final EditorCommand command,
            final EditorCommandRouting.NoArgVetoRoute.GenericEditorCommand route,
            final Optional<String> detail,
            final String commandId,
            final Supplier<EditorCommandResult> action) {
        if (events == null) {
            return DeferredSemanticLifecycleScope.enterIfPresent(action, HostEditorCommandLifecycleBinding::isExecuted);
        }
        return events.runLifecycle(
                command,
                route.category(),
                detail,
                () -> rejected(commandId),
                action,
                HostEditorCommandLifecycleBinding::isExecuted);
    }

    private static Optional<String> resolveModelIdentity(final Supplier<String> supplier) {
        if (supplier == null) {
            return Optional.empty();
        }
        try {
            final String id = supplier.get();
            return id == null || id.isBlank() ? Optional.empty() : Optional.of(id);
        } catch (RuntimeException ignored) {
            return Optional.empty();
        }
    }

    private static EditorCommandResult rejected(final String commandId) {
        return new EditorCommandResult(EditorCommandResult.Status.REJECTED, commandId);
    }

    private static boolean isExecuted(final EditorCommandResult result) {
        return result != null && result.executed();
    }

    /**
     * Adapts a {@link ModelObjectLifecycleEvents} publisher into a rename lifecycle hook.
     *
     * @param events optional model-object lifecycle publisher
     * @return the adapted hook, or {@code null} when {@code events} is {@code null}
     */
    public static EditorCommandLifecycleHooks.ModelObjectLifecycle adaptModelObject(
            final ModelObjectLifecycleEvents events) {
        if (events == null) {
            return null;
        }
        return new EditorCommandLifecycleHooks.ModelObjectLifecycle() {
            @Override
            public boolean isActiveOnCurrentThread() {
                return events.isActiveOnCurrentThread();
            }

            @Override
            public Optional<String> vetoRename(final ModelObjectKind kind, final Optional<String> detail) {
                return events.veto(
                        ModelObjectLifecycleEvent.Operation.RENAME,
                        kind,
                        Optional.empty(),
                        Optional.empty(),
                        Optional.empty(),
                        detail);
            }

            @Override
            public void beforeRename(final ModelObjectKind kind, final Optional<String> detail) {
                events.before(
                        ModelObjectLifecycleEvent.Operation.RENAME,
                        kind,
                        Optional.empty(),
                        Optional.empty(),
                        Optional.empty(),
                        detail);
            }

            @Override
            public <T> T runWithinActiveScope(final Supplier<T> action) {
                return events.runWithinActiveScope(action);
            }

            @Override
            public void onRename(final ModelObjectKind kind, final Optional<String> detail) {
                events.on(
                        ModelObjectLifecycleEvent.Operation.RENAME,
                        kind,
                        Optional.empty(),
                        Optional.empty(),
                        Optional.empty(),
                        detail);
            }

            @Override
            public void afterRename(
                    final ModelObjectKind kind, final boolean succeeded, final Optional<String> detail) {
                events.after(
                        ModelObjectLifecycleEvent.Operation.RENAME,
                        kind,
                        Optional.empty(),
                        Optional.empty(),
                        Optional.empty(),
                        succeeded,
                        detail);
            }
        };
    }

    /**
     * Adapts a {@link ShapeCopyPasteLifecycleEvents} publisher into a shape copy/paste hook.
     *
     * @param events optional shape copy/paste lifecycle publisher
     * @return the adapted hook, or {@code null} when {@code events} is {@code null}
     */
    public static EditorCommandLifecycleHooks.ShapeCopyPasteLifecycle adaptShapeCopyPaste(
            final ShapeCopyPasteLifecycleEvents events) {
        if (events == null) {
            return null;
        }
        return (operation, detail, commandId, action) -> {
            if (events.veto(operation, detail).isPresent()) {
                return new EditorCommandResult(EditorCommandResult.Status.REJECTED, commandId);
            }
            return DeferredSemanticLifecycleScope.enterIfPresent(
                    () -> {
                        events.before(operation, detail);
                        boolean succeeded = false;
                        try {
                            final EditorCommandResult result = action.get();
                            succeeded = result != null && result.executed();
                            if (succeeded) {
                                events.on(operation, detail);
                            }
                            return result;
                        } finally {
                            events.after(operation, detail, succeeded);
                        }
                    },
                    result -> result != null && result.executed());
        };
    }

    /**
     * Adapts a {@link ModelingCommandLifecycleEvents} publisher into a modeling-command hook.
     *
     * @param events optional modeling-command lifecycle publisher
     * @return the adapted hook, or {@code null} when {@code events} is {@code null}
     */
    public static EditorCommandLifecycleHooks.ModelingCommandLifecycle adaptModelingCommand(
            final ModelingCommandLifecycleEvents events) {
        if (events == null) {
            return null;
        }
        return (operation, detail, commandId, action) -> events.runLifecycle(
                operation,
                detail,
                () -> new EditorCommandResult(EditorCommandResult.Status.REJECTED, commandId),
                action,
                result -> result != null && result.executed());
    }
}
