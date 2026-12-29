package dev.turboism.adapter.cubism.model;

import dev.turboism.permissions.PermissionChecker;
import dev.turboism.sdk.cubism.CubismServiceException;
import dev.turboism.sdk.cubism.command.EditorCommand;
import dev.turboism.sdk.cubism.command.EditorCommandResult;
import dev.turboism.sdk.cubism.command.EditorCommandService;
import dev.turboism.sdk.cubism.event.CubismOperation;
import dev.turboism.sdk.cubism.event.CubismOperationOrigin;
import dev.turboism.sdk.cubism.id.ParameterId;
import dev.turboism.sdk.cubism.model.ModelObjectKind;
import dev.turboism.sdk.cubism.model.ModelObjectReference;
import dev.turboism.sdk.cubism.model.ModelSelectionResult;
import dev.turboism.sdk.cubism.model.ModelSelectionService;
import dev.turboism.sdk.cubism.service.query.SelectionQueryService;
import dev.turboism.sdk.permission.CubismPermissionException;
import dev.turboism.sdk.permission.PermissionIds;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.function.BooleanSupplier;
import java.util.function.Supplier;

/**
 * Permission-checked, fail-closed runtime implementation of {@link ModelSelectionService}.
 *
 * <p>Enforces {@link PermissionIds#TURBOISM_CUBISM_MODEL_READ},
 * {@link PermissionIds#TURBOISM_CUBISM_MODEL_WRITE}, and (when targeting
 * {@link ModelObjectKind#ART_MESH}) {@link PermissionIds#TURBOISM_CUBISM_MESH_READ}, dispatches
 * selection mutations through {@link ModelSelectionWritePort}, optionally invokes
 * {@link EditorCommand#FOCUS_ON_SELECTED_OBJECTS}, degrades parameter selection to
 * {@link EditorCommand#SHOW_PARAMETER_PALETTE} when row selection is unavailable, and refreshes
 * {@link SelectionQueryService} so selection listeners observe the update immediately.
 */
public final class RuntimeModelSelectionService implements ModelSelectionService {

    private final ModelSelectionWritePort writeAccess;
    private final EditorCommandService editorCommands;
    private final SelectionQueryService selectionQuery;
    private final PermissionChecker permissions;
    private final BooleanSupplier activeScope;
    private final ModelSelectionLifecyclePort semanticLifecycle;

    /**
     * Creates a permission-checked runtime model selection service.
     *
     * @param writeAccess host-thread selection write port
     * @param editorCommands host editor command service for viewport focus and parameter palette fallback
     * @param selectionQuery selection query service refreshed after mutations
     * @param permissions plugin permission checker
     * @param activeScope supplier returning {@code true} while the plugin scope is live
     */
    public RuntimeModelSelectionService(
            final ModelSelectionWritePort writeAccess,
            final EditorCommandService editorCommands,
            final SelectionQueryService selectionQuery,
            final PermissionChecker permissions,
            final BooleanSupplier activeScope) {
        this(writeAccess, editorCommands, selectionQuery, permissions, activeScope, null);
    }

    /**
     * Creates a permission-checked runtime model selection service with optional semantic operation
     * lifecycle publication.
     *
     * @param writeAccess host-thread selection write port
     * @param editorCommands host editor command service for viewport focus and parameter palette fallback
     * @param selectionQuery selection query service refreshed after mutations
     * @param permissions plugin permission checker
     * @param activeScope supplier returning {@code true} while the plugin scope is live
     * @param semanticLifecycle optional semantic operation lifecycle port ({@code null} executes directly)
     */
    public RuntimeModelSelectionService(
            final ModelSelectionWritePort writeAccess,
            final EditorCommandService editorCommands,
            final SelectionQueryService selectionQuery,
            final PermissionChecker permissions,
            final BooleanSupplier activeScope,
            final ModelSelectionLifecyclePort semanticLifecycle) {
        this.writeAccess = Objects.requireNonNull(writeAccess, "writeAccess");
        this.editorCommands = Objects.requireNonNull(editorCommands, "editorCommands");
        this.selectionQuery = Objects.requireNonNull(selectionQuery, "selectionQuery");
        this.permissions = Objects.requireNonNull(permissions, "permissions");
        this.activeScope = Objects.requireNonNull(activeScope, "activeScope");
        this.semanticLifecycle = semanticLifecycle;
    }

    @Override
    public boolean isAvailable() {
        return activeScope.getAsBoolean() && (writeAccess.isAvailable() || editorCommands.isAvailable());
    }

    @Override
    public ModelSelectionResult selectObject(final ModelObjectReference target, final boolean focusViewport) {
        Objects.requireNonNull(target, "target");
        if (!activeScope.getAsBoolean()) {
            return ModelSelectionResult.unavailable("Plugin scope is closed.");
        }
        final ModelSelectionResult denied = checkObjectPermissions(List.of(target), "modelSelection.selectObject");
        if (denied != null) {
            return denied;
        }
        final ModelSelectionResult selected = runSemanticSelection(target.id(), () -> {
            final ModelSelectionResult result = writeAccess.selectObject(target);
            if (result != null && result.isSuccess()) {
                refreshSelectionObservation();
            }
            return result;
        });
        return finalizeObjectSelection(selected, focusViewport);
    }

    @Override
    public ModelSelectionResult selectObjects(final List<ModelObjectReference> targets, final boolean focusViewport) {
        Objects.requireNonNull(targets, "targets");
        final List<ModelObjectReference> copy = List.copyOf(targets);
        if (copy.isEmpty()) {
            return clearSelection();
        }
        if (!activeScope.getAsBoolean()) {
            return ModelSelectionResult.unavailable("Plugin scope is closed.");
        }
        final ModelSelectionResult denied = checkObjectPermissions(copy, "modelSelection.selectObjects");
        if (denied != null) {
            return denied;
        }
        final String subjectId = copy.size() == 1 ? copy.get(0).id() : null;
        final ModelSelectionResult selected = runSemanticSelection(subjectId, () -> {
            final ModelSelectionResult result = writeAccess.selectObjects(copy);
            if (result != null && result.isSuccess()) {
                refreshSelectionObservation();
            }
            return result;
        });
        return finalizeObjectSelection(selected, focusViewport);
    }

    @Override
    public ModelSelectionResult clearSelection() {
        if (!activeScope.getAsBoolean()) {
            return ModelSelectionResult.unavailable("Plugin scope is closed.");
        }
        final ModelSelectionResult denied = checkClearSelectionPermissions();
        if (denied != null) {
            return denied;
        }
        return runSemanticSelection(null, () -> {
            final ModelSelectionResult result = writeAccess.clearSelection();
            if (result != null && result.isSuccess()) {
                refreshSelectionObservation();
            }
            return result;
        });
    }

    @Override
    public ModelSelectionResult selectParameter(final ParameterId parameterId) {
        Objects.requireNonNull(parameterId, "parameterId");
        if (!activeScope.getAsBoolean()) {
            return ModelSelectionResult.unavailable("Plugin scope is closed.");
        }
        final ModelSelectionResult denied = checkParameterPermissions();
        if (denied != null) {
            return denied;
        }
        final ModelSelectionResult selected = runSemanticSelection(parameterId.value(), () -> {
            final ModelSelectionResult result = writeAccess.selectParameter(parameterId);
            if (result != null && result.isSuccess()) {
                refreshSelectionObservation();
            }
            return result;
        });
        if (selected.isSuccess()) {
            return selected;
        }
        if (selected.status() == ModelSelectionResult.SelectionStatus.UNAVAILABLE && editorCommands.isAvailable()) {
            try {
                final EditorCommandResult paletteResult = editorCommands.execute(EditorCommand.SHOW_PARAMETER_PALETTE);
                if (paletteResult != null && paletteResult.executed()) {
                    return ModelSelectionResult.degradedPaletteShown(selected.detail());
                }
            } catch (RuntimeException ignored) {
                // Fall through and return the original UNAVAILABLE result.
            }
        }
        return selected;
    }

    private ModelSelectionResult finalizeObjectSelection(
            final ModelSelectionResult selected, final boolean focusViewport) {
        if (!selected.isSuccess()) {
            return selected;
        }
        if (focusViewport && editorCommands.isAvailable()) {
            try {
                final EditorCommandResult focusResult = editorCommands.execute(EditorCommand.FOCUS_ON_SELECTED_OBJECTS);
                if (focusResult != null && focusResult.executed()) {
                    return ModelSelectionResult.selectedAndFocused();
                }
            } catch (RuntimeException ignored) {
                // Viewport focus is best-effort once the object itself is selected.
            }
        }
        return ModelSelectionResult.selected();
    }

    private ModelSelectionResult runSemanticSelection(
            final String subjectId, final Supplier<ModelSelectionResult> action) {
        if (semanticLifecycle == null) {
            return action.get();
        }
        final Optional<String> subject =
                subjectId == null || subjectId.isBlank() ? Optional.empty() : Optional.of(subjectId);
        return semanticLifecycle.runWithOutcome(
                CubismOperation.CHANGE_SELECTION,
                CubismOperationOrigin.TURBOISM_API,
                subject,
                action,
                result -> result != null && result.isSuccess());
    }

    private ModelSelectionResult checkObjectPermissions(
            final List<ModelObjectReference> targets, final String operation) {
        try {
            permissions.check(PermissionIds.TURBOISM_CUBISM_MODEL_READ, operation);
            permissions.check(PermissionIds.TURBOISM_CUBISM_MODEL_WRITE, operation);
            for (final ModelObjectReference target : targets) {
                if (target.kind() == ModelObjectKind.ART_MESH) {
                    permissions.check(PermissionIds.TURBOISM_CUBISM_MESH_READ, operation);
                    break;
                }
            }
            return null;
        } catch (CubismPermissionException error) {
            return ModelSelectionResult.denied(error.getMessage());
        }
    }

    private ModelSelectionResult checkClearSelectionPermissions() {
        try {
            permissions.check(PermissionIds.TURBOISM_CUBISM_MODEL_READ, "modelSelection.clearSelection");
            permissions.check(PermissionIds.TURBOISM_CUBISM_MODEL_WRITE, "modelSelection.clearSelection");
            return null;
        } catch (CubismPermissionException error) {
            return ModelSelectionResult.denied(error.getMessage());
        }
    }

    private ModelSelectionResult checkParameterPermissions() {
        try {
            permissions.check(PermissionIds.TURBOISM_CUBISM_MODEL_READ, "modelSelection.selectParameter");
            permissions.check(PermissionIds.TURBOISM_CUBISM_MODEL_WRITE, "modelSelection.selectParameter");
            return null;
        } catch (CubismPermissionException error) {
            return ModelSelectionResult.denied(error.getMessage());
        }
    }

    private void refreshSelectionObservation() {
        if (!selectionQuery.isAvailable()) {
            return;
        }
        try {
            selectionQuery.currentSelection();
        } catch (CubismServiceException | RuntimeException ignored) {
            // Selection write already succeeded; observation refresh is best-effort.
        }
    }
}
