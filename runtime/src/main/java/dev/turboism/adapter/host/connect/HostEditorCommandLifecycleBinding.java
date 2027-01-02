package dev.turboism.adapter.host.connect;

import dev.turboism.adapter.cubism.command.modeling.EditorCommandLifecycleHooks;
import dev.turboism.adapter.cubism.model.ModelObjectLifecycleEvents;
import dev.turboism.adapter.cubism.modeling.ModelingCommandLifecycleEvents;
import dev.turboism.adapter.cubism.shapecopypaste.ShapeCopyPasteLifecycleEvents;
import dev.turboism.core.event.DeferredSemanticLifecycleScope;
import dev.turboism.sdk.cubism.command.EditorCommandResult;
import dev.turboism.sdk.cubism.event.ModelObjectLifecycleEvent;
import dev.turboism.sdk.cubism.model.ModelObjectKind;
import java.util.Optional;
import java.util.function.Supplier;

/**
 * Adapts session-owned domain lifecycle publishers into decoupled
 * {@link EditorCommandLifecycleHooks} for parameterized editor commands.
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
        return new EditorCommandLifecycleHooks(
                adaptModelObject(modelObjectEvents),
                adaptShapeCopyPaste(shapeCopyPasteEvents),
                adaptModelingCommand(modelingCommandEvents));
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
