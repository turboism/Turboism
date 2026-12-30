package dev.turboism.adapter.host;

import dev.turboism.adapter.cubism.command.EditorCommandAdapter;
import dev.turboism.adapter.cubism.command.ResolvedEditorFileCommand;
import dev.turboism.adapter.cubism.lifecycle.EditorClipboardLifecycleCoordinator;
import dev.turboism.core.event.DeferredSemanticLifecycleScope;
import dev.turboism.sdk.cubism.command.EditorCommand;
import dev.turboism.sdk.cubism.command.EditorCommandResult;
import dev.turboism.sdk.cubism.command.EditorDeformerValidationResult;
import dev.turboism.sdk.cubism.command.EditorModelingStatisticsRequest;
import dev.turboism.sdk.cubism.command.EditorModelingStatisticsResult;
import dev.turboism.sdk.cubism.command.EditorParameterMappingValidationResult;
import dev.turboism.sdk.cubism.command.EditorParameterizedRequest;
import dev.turboism.sdk.cubism.command.EditorValidateDeformerDialogRequest;
import dev.turboism.sdk.cubism.command.EditorValidateParameterMappingDialogRequest;
import java.util.Objects;
import java.util.Set;

/** Stable fail-closed command view rebound with the current exact host session. */
final class DynamicEditorCommandAdapter
        implements EditorCommandAdapter, DeferredSemanticLifecycleScope.ConditionalVetoGuarded {
    private final EditorClipboardLifecycleCoordinator clipboardEvents;
    private EditorCommandAdapter current = EditorCommandAdapter.unavailable();

    DynamicEditorCommandAdapter() {
        this(null);
    }

    DynamicEditorCommandAdapter(final EditorClipboardLifecycleCoordinator clipboardEvents) {
        this.clipboardEvents = clipboardEvents;
    }

    synchronized void connect(final EditorCommandAdapter adapter) {
        current = Objects.requireNonNull(adapter, "adapter");
    }

    synchronized void deactivate() {
        current = EditorCommandAdapter.unavailable();
    }

    @Override
    public synchronized Set<EditorCommand> available() {
        return current.available();
    }

    @Override
    public synchronized EditorCommandResult execute(final EditorCommand command) {
        if (clipboardEvents != null) {
            return clipboardEvents.observeCommand(command, () -> current.execute(command));
        }
        return current.execute(command);
    }

    @Override
    public synchronized EditorCommandResult execute(final ResolvedEditorFileCommand command) {
        return current.execute(command);
    }

    @Override
    public synchronized EditorCommandResult execute(final EditorParameterizedRequest command) {
        return current.execute(command);
    }

    @Override
    public synchronized EditorModelingStatisticsResult executeModelingStatistics(
            final EditorModelingStatisticsRequest request) {
        return current.executeModelingStatistics(request);
    }

    @Override
    public synchronized EditorDeformerValidationResult executeDeformerValidation(
            final EditorValidateDeformerDialogRequest request) {
        return current.executeDeformerValidation(request);
    }

    @Override
    public synchronized EditorParameterMappingValidationResult executeParameterMappingValidation(
            final EditorValidateParameterMappingDialogRequest request) {
        return current.executeParameterMappingValidation(request);
    }

    @Override
    public synchronized boolean isAvailable() {
        return current.isAvailable();
    }

    @Override
    public synchronized boolean isVetoGuarded() {
        return DeferredSemanticLifecycleScope.isVetoGuarded(current)
                || (clipboardEvents != null && current.isAvailable());
    }
}
