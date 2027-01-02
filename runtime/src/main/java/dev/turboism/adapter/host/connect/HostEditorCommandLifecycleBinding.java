package dev.turboism.adapter.host.connect;

import dev.turboism.adapter.cubism.command.modeling.EditorCommandLifecycleEvents;
import dev.turboism.adapter.cubism.command.modeling.EditorCommandLifecycleHooks;
import dev.turboism.adapter.cubism.lifecycle.ProjectFileLifecycleCoordinator;
import dev.turboism.adapter.cubism.model.ModelObjectLifecycleEvents;
import dev.turboism.adapter.cubism.modeling.ModelingCommandLifecycleEvents;
import dev.turboism.adapter.cubism.shapecopypaste.ShapeCopyPasteLifecycleEvents;
import dev.turboism.adapter.cubism.tempsnapshot.ModelingTempSnapshotLifecycleEvents;
import dev.turboism.adapter.cubism.textureatlas.TextureAtlasLifecycleEvents;
import dev.turboism.core.event.DeferredSemanticLifecycleScope;
import dev.turboism.sdk.cubism.ProjectContentKind;
import dev.turboism.sdk.cubism.ProjectContentSnapshot;
import dev.turboism.sdk.cubism.ProjectFileOperation;
import dev.turboism.sdk.cubism.ProjectFileOperationType;
import dev.turboism.sdk.cubism.command.EditorCommandResult;
import dev.turboism.sdk.cubism.event.ModelObjectLifecycleEvent;
import dev.turboism.sdk.cubism.model.ModelObjectKind;
import dev.turboism.ui.workspace.WorkspaceCoordinator;
import java.util.List;
import java.util.Optional;
import java.util.function.Supplier;

/**
 * Adapts session-owned domain lifecycle publishers into decoupled
 * {@link EditorCommandLifecycleHooks} for parameterized and no-argument editor commands.
 */
public final class HostEditorCommandLifecycleBinding {

    private static final ThreadLocal<Integer> SHAPE_COPY_PASTE_DEPTH = ThreadLocal.withInitial(() -> 0);
    private static final ThreadLocal<Integer> TEXTURE_ATLAS_DEPTH = ThreadLocal.withInitial(() -> 0);
    private static final ThreadLocal<Integer> PROJECT_FILE_DEPTH = ThreadLocal.withInitial(() -> 0);

    private HostEditorCommandLifecycleBinding() {}

    /**
     * Builds decoupled {@link EditorCommandLifecycleHooks} backed by the parameterized-command
     * domain publishers.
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
     * Builds decoupled {@link EditorCommandLifecycleHooks} backed by all session-owned domain
     * publishers for parameterized and no-argument write commands.
     *
     * @param modelObjectEvents optional model-object lifecycle publisher
     * @param shapeCopyPasteEvents optional shape copy/paste lifecycle publisher
     * @param modelingCommandEvents optional modeling-command lifecycle publisher
     * @param modelingTempSnapshotEvents optional temporary snapshot lifecycle publisher
     * @param workspaceCoordinator optional workspace lifecycle coordinator
     * @param textureAtlasEvents optional texture-atlas lifecycle publisher
     * @param projectFileCoordinator optional project-file lifecycle coordinator
     * @param modelIdentitySupplier optional supplier returning the active model identity
     * @param editorCommandEvents optional generic editor-command lifecycle publisher
     * @return the adapted lifecycle hooks bundle
     */
    public static EditorCommandLifecycleHooks hooks(
            final ModelObjectLifecycleEvents modelObjectEvents,
            final ShapeCopyPasteLifecycleEvents shapeCopyPasteEvents,
            final ModelingCommandLifecycleEvents modelingCommandEvents,
            final ModelingTempSnapshotLifecycleEvents modelingTempSnapshotEvents,
            final WorkspaceCoordinator workspaceCoordinator,
            final TextureAtlasLifecycleEvents textureAtlasEvents,
            final ProjectFileLifecycleCoordinator projectFileCoordinator,
            final Supplier<String> modelIdentitySupplier,
            final EditorCommandLifecycleEvents editorCommandEvents) {
        return new EditorCommandLifecycleHooks(
                adaptModelObject(modelObjectEvents),
                adaptShapeCopyPaste(shapeCopyPasteEvents),
                adaptModelingCommand(modelingCommandEvents),
                adaptModelingTempSnapshot(modelingTempSnapshotEvents),
                adaptWorkspace(workspaceCoordinator),
                adaptTextureAtlas(textureAtlasEvents),
                adaptProjectFile(projectFileCoordinator, modelIdentitySupplier),
                adaptEditorCommand(editorCommandEvents));
    }

    /**
     * Adapts a {@link ModelObjectLifecycleEvents} publisher into a model-object lifecycle hook.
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

            @Override
            public EditorCommandResult execute(
                    final ModelObjectLifecycleEvent.Operation operation,
                    final ModelObjectKind kind,
                    final Optional<String> detail,
                    final String commandId,
                    final Supplier<EditorCommandResult> action) {
                if (events.isActiveOnCurrentThread()) {
                    return DeferredSemanticLifecycleScope.enterIfPresent(
                            action, result -> result != null && result.executed());
                }
                if (events.veto(operation, kind, Optional.empty(), Optional.empty(), Optional.empty(), detail)
                        .isPresent()) {
                    return new EditorCommandResult(EditorCommandResult.Status.REJECTED, commandId);
                }
                return DeferredSemanticLifecycleScope.enterIfPresent(
                        () -> {
                            events.before(
                                    operation, kind, Optional.empty(), Optional.empty(), Optional.empty(), detail);
                            boolean succeeded = false;
                            try {
                                final EditorCommandResult result = events.runWithinActiveScope(action);
                                succeeded = result != null && result.executed();
                                if (succeeded) {
                                    events.on(
                                            operation,
                                            kind,
                                            Optional.empty(),
                                            Optional.empty(),
                                            Optional.empty(),
                                            detail);
                                }
                                return result;
                            } finally {
                                events.after(
                                        operation,
                                        kind,
                                        Optional.empty(),
                                        Optional.empty(),
                                        Optional.empty(),
                                        succeeded,
                                        detail);
                            }
                        },
                        result -> result != null && result.executed());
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
            if (SHAPE_COPY_PASTE_DEPTH.get() > 0) {
                return DeferredSemanticLifecycleScope.enterIfPresent(
                        action, result -> result != null && result.executed());
            }
            if (events.veto(operation, detail).isPresent()) {
                return new EditorCommandResult(EditorCommandResult.Status.REJECTED, commandId);
            }
            return DeferredSemanticLifecycleScope.enterIfPresent(
                    () -> {
                        events.before(operation, detail);
                        boolean succeeded = false;
                        try {
                            final EditorCommandResult result = runWithinDepth(SHAPE_COPY_PASTE_DEPTH, action);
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

    /**
     * Adapts a {@link ModelingTempSnapshotLifecycleEvents} publisher into a temporary snapshot hook.
     *
     * @param events optional temporary snapshot lifecycle publisher
     * @return the adapted hook, or {@code null} when {@code events} is {@code null}
     */
    public static EditorCommandLifecycleHooks.ModelingTempSnapshotLifecycle adaptModelingTempSnapshot(
            final ModelingTempSnapshotLifecycleEvents events) {
        if (events == null) {
            return null;
        }
        return (operation, slotIndex, detail, commandId, action) -> {
            if (events.isActiveOnCurrentThread()) {
                return DeferredSemanticLifecycleScope.enterIfPresent(
                        action, result -> result != null && result.executed());
            }
            if (events.veto(operation, slotIndex, detail).isPresent()) {
                return new EditorCommandResult(EditorCommandResult.Status.REJECTED, commandId);
            }
            return DeferredSemanticLifecycleScope.enterIfPresent(
                    () -> {
                        events.before(operation, slotIndex, detail);
                        boolean succeeded = false;
                        try {
                            final EditorCommandResult result = events.runWithinActiveScope(action);
                            succeeded = result != null && result.executed();
                            if (succeeded) {
                                events.on(operation, slotIndex, detail);
                            }
                            return result;
                        } finally {
                            events.after(operation, slotIndex, detail, succeeded);
                        }
                    },
                    result -> result != null && result.executed());
        };
    }

    /**
     * Adapts a {@link WorkspaceCoordinator} into a workspace layout lifecycle hook.
     *
     * @param coordinator optional workspace coordinator
     * @return the adapted hook, or {@code null} when {@code coordinator} is {@code null}
     */
    public static EditorCommandLifecycleHooks.WorkspaceLifecycle adaptWorkspace(
            final WorkspaceCoordinator coordinator) {
        if (coordinator == null) {
            return null;
        }
        return (operation, commandId, action) -> coordinator.runCommandLifecycle(
                operation,
                () -> new EditorCommandResult(EditorCommandResult.Status.REJECTED, commandId),
                action,
                result -> result != null && result.executed());
    }

    /**
     * Adapts a {@link TextureAtlasLifecycleEvents} publisher into a texture-atlas lifecycle hook.
     *
     * @param events optional texture-atlas lifecycle publisher
     * @return the adapted hook, or {@code null} when {@code events} is {@code null}
     */
    public static EditorCommandLifecycleHooks.TextureAtlasLifecycle adaptTextureAtlas(
            final TextureAtlasLifecycleEvents events) {
        if (events == null) {
            return null;
        }
        return (operation, algorithmId, commandId, action) -> {
            if (TEXTURE_ATLAS_DEPTH.get() > 0) {
                return DeferredSemanticLifecycleScope.enterIfPresent(
                        action, result -> result != null && result.executed());
            }
            if (events.veto(operation, algorithmId).isPresent()) {
                return new EditorCommandResult(EditorCommandResult.Status.REJECTED, commandId);
            }
            return DeferredSemanticLifecycleScope.enterIfPresent(
                    () -> {
                        events.before(operation, algorithmId);
                        boolean succeeded = false;
                        try {
                            final EditorCommandResult result = runWithinDepth(TEXTURE_ATLAS_DEPTH, action);
                            succeeded = result != null && result.executed();
                            if (succeeded) {
                                events.on(operation);
                            }
                            return result;
                        } finally {
                            events.after(operation, succeeded, algorithmId);
                        }
                    },
                    result -> result != null && result.executed());
        };
    }

    /**
     * Adapts a {@link ProjectFileLifecycleCoordinator} into a project-file reload hook.
     *
     * @param coordinator optional project-file lifecycle coordinator
     * @param modelIdentitySupplier optional supplier returning the active model identity
     * @return the adapted hook, or {@code null} when {@code coordinator} is {@code null}
     */
    public static EditorCommandLifecycleHooks.ProjectFileLifecycle adaptProjectFile(
            final ProjectFileLifecycleCoordinator coordinator, final Supplier<String> modelIdentitySupplier) {
        if (coordinator == null) {
            return null;
        }
        return (commandId, action) -> {
            if (PROJECT_FILE_DEPTH.get() > 0) {
                return DeferredSemanticLifecycleScope.enterIfPresent(
                        action, result -> result != null && result.executed());
            }
            final String resolvedId = resolveModelId(modelIdentitySupplier);
            final Optional<String> contentId =
                    resolvedId == null || resolvedId.isBlank() ? Optional.empty() : Optional.of(resolvedId);
            final String displayName = contentId.orElse("Untitled");
            final ProjectFileOperation operation = new ProjectFileOperation(
                    ProjectContentKind.MODEL, ProjectFileOperationType.OPEN, contentId, displayName, Optional.empty());
            final ProjectFileLifecycleCoordinator.Invocation invocation = coordinator.begin(operation);
            if (invocation.isCancelled()) {
                return new EditorCommandResult(EditorCommandResult.Status.REJECTED, commandId);
            }
            boolean succeeded = false;
            Throwable failure = null;
            try {
                final EditorCommandResult result = runWithinDepth(PROJECT_FILE_DEPTH, action);
                succeeded = result != null && result.executed();
                return result;
            } catch (RuntimeException error) {
                failure = error;
                throw error;
            } finally {
                final String snapshotId = contentId.orElse("active-model");
                final ProjectContentSnapshot snapshot = new ProjectContentSnapshot(
                        snapshotId, displayName, ProjectContentKind.MODEL, Optional.empty(), List.of(snapshotId));
                coordinator.complete(invocation, snapshot, succeeded, failure);
            }
        };
    }

    /**
     * Adapts an {@link EditorCommandLifecycleEvents} publisher into a generic editor-command hook.
     *
     * @param events optional generic editor-command lifecycle publisher
     * @return the adapted hook, or {@code null} when {@code events} is {@code null}
     */
    public static EditorCommandLifecycleHooks.EditorCommandLifecycle adaptEditorCommand(
            final EditorCommandLifecycleEvents events) {
        if (events == null) {
            return null;
        }
        return (command, category, detail, action) -> events.runLifecycle(
                command,
                category,
                detail,
                () -> new EditorCommandResult(EditorCommandResult.Status.REJECTED, command.id()),
                action,
                result -> result != null && result.executed());
    }

    private static String resolveModelId(final Supplier<String> supplier) {
        if (supplier == null) {
            return null;
        }
        try {
            return supplier.get();
        } catch (RuntimeException ignored) {
            return null;
        }
    }

    private static <T> T runWithinDepth(final ThreadLocal<Integer> depth, final Supplier<T> action) {
        final int previous = depth.get();
        depth.set(previous + 1);
        try {
            return action.get();
        } finally {
            if (previous == 0) {
                depth.remove();
            } else {
                depth.set(previous);
            }
        }
    }
}
