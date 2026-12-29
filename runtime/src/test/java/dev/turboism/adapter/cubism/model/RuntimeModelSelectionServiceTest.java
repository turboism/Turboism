package dev.turboism.adapter.cubism.model;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.turboism.adapter.cubism.editor.object.selection.EditorSelectionWriteAccess;
import dev.turboism.permissions.PermissionChecker;
import dev.turboism.sdk.cubism.command.EditorCommand;
import dev.turboism.sdk.cubism.command.EditorCommandResult;
import dev.turboism.sdk.cubism.command.EditorCommandService;
import dev.turboism.sdk.cubism.command.EditorFileCommandRequest;
import dev.turboism.sdk.cubism.command.EditorParameterizedRequest;
import dev.turboism.sdk.cubism.id.ModelObjectId;
import dev.turboism.sdk.cubism.id.ParameterId;
import dev.turboism.sdk.cubism.model.ModelObjectKind;
import dev.turboism.sdk.cubism.model.ModelObjectReference;
import dev.turboism.sdk.cubism.model.ModelSelectionResult;
import dev.turboism.sdk.cubism.model.ModelSelectionService;
import dev.turboism.sdk.cubism.service.query.HierarchyNode;
import dev.turboism.sdk.cubism.service.query.SelectionQueryService;
import dev.turboism.sdk.cubism.service.query.SelectionSummary;
import dev.turboism.sdk.permission.PermissionIds;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.Test;

class RuntimeModelSelectionServiceTest {

    @Test
    void deniesWhenRequiredPermissionsMissing() {
        final PermissionChecker readOnly = grantOnly(Set.of(PermissionIds.TURBOISM_CUBISM_MODEL_READ));
        final RuntimeModelSelectionService service = new RuntimeModelSelectionService(
                EditorSelectionWriteAccess.unavailable(),
                EditorCommandService.unavailable(),
                SelectionQueryService.unavailable(),
                readOnly,
                () -> true);

        assertEquals(
                ModelSelectionResult.SelectionStatus.DENIED,
                service.selectObject(new ModelObjectReference(ModelObjectKind.WARP_DEFORMER, "Warp1"), true)
                        .status());
        assertEquals(
                ModelSelectionResult.SelectionStatus.DENIED,
                service.selectObjects(List.of(new ModelObjectReference(ModelObjectKind.GLUE, "Glue1")), false)
                        .status());
        assertEquals(
                ModelSelectionResult.SelectionStatus.DENIED,
                service.clearSelection().status());
        assertEquals(
                ModelSelectionResult.SelectionStatus.DENIED,
                service.selectParameter(new ParameterId("ParamAngleX")).status());

        // ArtMesh requires mesh.read in addition to model.read + model.write
        final PermissionChecker noMeshRead =
                grantOnly(Set.of(PermissionIds.TURBOISM_CUBISM_MODEL_READ, PermissionIds.TURBOISM_CUBISM_MODEL_WRITE));
        final RuntimeModelSelectionService noMeshService = new RuntimeModelSelectionService(
                EditorSelectionWriteAccess.unavailable(),
                EditorCommandService.unavailable(),
                SelectionQueryService.unavailable(),
                noMeshRead,
                () -> true);
        assertEquals(
                ModelSelectionResult.SelectionStatus.DENIED,
                noMeshService
                        .selectObject(new ModelObjectReference(ModelObjectKind.ART_MESH, "Mesh1"), false)
                        .status());
        assertEquals(
                ModelSelectionResult.SelectionStatus.DENIED,
                noMeshService
                        .selectObjects(
                                List.of(
                                        new ModelObjectReference(ModelObjectKind.GLUE, "Glue1"),
                                        new ModelObjectReference(ModelObjectKind.ART_MESH, "Mesh1")),
                                false)
                        .status());
        // Non-ArtMesh and clearSelection pass permission checks and reach UNAVAILABLE from fail-closed writeAccess
        assertEquals(
                ModelSelectionResult.SelectionStatus.UNAVAILABLE,
                noMeshService
                        .selectObject(new ModelObjectReference(ModelObjectKind.WARP_DEFORMER, "Warp1"), false)
                        .status());
        assertEquals(
                ModelSelectionResult.SelectionStatus.UNAVAILABLE,
                noMeshService.clearSelection().status());
    }

    private static PermissionChecker grantOnly(final Set<String> granted) {
        return (permissionId, operation) -> {
            if (!granted.contains(permissionId)) {
                throw new dev.turboism.sdk.permission.CubismPermissionException(
                        "Missing required permission " + permissionId + " for " + operation);
            }
        };
    }

    @Test
    void degradesParameterSelectionToShowParameterPaletteWhenRowSelectionUnavailable() {
        final RecordingEditorCommands commands = new RecordingEditorCommands(true);
        final RuntimeModelSelectionService service = new RuntimeModelSelectionService(
                EditorSelectionWriteAccess.unavailable(),
                commands,
                SelectionQueryService.unavailable(),
                PermissionChecker.allowAll(),
                () -> true);

        final ModelSelectionResult result = service.selectParameter(new ParameterId("ParamAngleX"));

        assertEquals(ModelSelectionResult.SelectionStatus.DEGRADED_PALETTE_SHOWN, result.status());
        assertTrue(result.isSuccess());
        assertEquals(List.of(EditorCommand.SHOW_PARAMETER_PALETTE), commands.executed);
    }

    @Test
    void failsClosedWhenPluginScopeClosed() {
        final AtomicBoolean active = new AtomicBoolean(false);
        final RecordingEditorCommands commands = new RecordingEditorCommands(true);
        final RuntimeModelSelectionService service = new RuntimeModelSelectionService(
                EditorSelectionWriteAccess.unavailable(),
                commands,
                SelectionQueryService.unavailable(),
                PermissionChecker.allowAll(),
                active::get);

        assertFalse(service.isAvailable());
        assertEquals(
                ModelSelectionResult.SelectionStatus.UNAVAILABLE,
                service.selectObject(new ModelObjectReference(ModelObjectKind.PART, "Part1"), true)
                        .status());
        assertEquals(
                ModelSelectionResult.SelectionStatus.UNAVAILABLE,
                service.selectObjects(List.of(new ModelObjectReference(ModelObjectKind.PART, "Part1")), true)
                        .status());
        assertEquals(
                ModelSelectionResult.SelectionStatus.UNAVAILABLE,
                service.clearSelection().status());
        assertEquals(
                ModelSelectionResult.SelectionStatus.UNAVAILABLE,
                service.selectParameter(new ParameterId("ParamAngleX")).status());
        assertTrue(commands.executed.isEmpty());
    }

    @Test
    void selectsBatchWithOptionalViewportFocusAndDelegatesEmptyListToClearSelection() {
        final RecordingWritePort writePort = new RecordingWritePort();
        final RecordingEditorCommands commands = new RecordingEditorCommands(true);
        final AtomicInteger selectionRefreshes = new AtomicInteger();
        final SelectionQueryService queryService = new SelectionQueryService() {
            @Override
            public SelectionSummary currentSelection() {
                selectionRefreshes.incrementAndGet();
                return SelectionSummary.empty();
            }

            @Override
            public List<ModelObjectId> selectedIds(final HierarchyNode.Kind kind) {
                return List.of();
            }
        };
        final RuntimeModelSelectionService service = new RuntimeModelSelectionService(
                writePort, commands, queryService, PermissionChecker.allowAll(), () -> true);

        final List<ModelObjectReference> batch = List.of(
                new ModelObjectReference(ModelObjectKind.GLUE, "Glue1"),
                new ModelObjectReference(ModelObjectKind.ART_PATH, "ArtPath1"));
        final ModelSelectionResult focused = service.selectObjects(batch, true);
        assertEquals(ModelSelectionResult.SelectionStatus.SELECTED_AND_FOCUSED, focused.status());
        assertEquals(List.of(batch), writePort.selectObjectsCalls);
        assertEquals(1, selectionRefreshes.get());
        assertEquals(List.of(EditorCommand.FOCUS_ON_SELECTED_OBJECTS), commands.executed);

        final ModelSelectionResult unfocused = service.selectObjects(batch, false);
        assertEquals(ModelSelectionResult.SelectionStatus.SELECTED, unfocused.status());
        assertEquals(2, selectionRefreshes.get());
        assertEquals(1, commands.executed.size());

        // Empty list delegates to clearSelection() and does not focus the viewport even when focusViewport=true
        final ModelSelectionResult clearedByEmpty = service.selectObjects(List.of(), true);
        assertEquals(ModelSelectionResult.SelectionStatus.SELECTED, clearedByEmpty.status());
        assertEquals(1, writePort.clearSelectionCalls);
        assertEquals(3, selectionRefreshes.get());
        assertEquals(1, commands.executed.size());

        final ModelSelectionResult clearedDirect = service.clearSelection();
        assertEquals(ModelSelectionResult.SelectionStatus.SELECTED, clearedDirect.status());
        assertEquals(2, writePort.clearSelectionCalls);
        assertEquals(4, selectionRefreshes.get());

        assertThrows(NullPointerException.class, () -> service.selectObjects(null, false));
        final List<ModelObjectReference> withNull = new ArrayList<>();
        withNull.add(new ModelObjectReference(ModelObjectKind.GLUE, "Glue1"));
        withNull.add(null);
        assertThrows(NullPointerException.class, () -> service.selectObjects(withNull, false));
    }

    @Test
    void unavailableSentinelFailsClosedForMultiSelectAndClearSelection() {
        final ModelSelectionService unavailable = ModelSelectionService.unavailable();
        assertFalse(unavailable.isAvailable());
        assertEquals(
                ModelSelectionResult.SelectionStatus.UNAVAILABLE,
                unavailable
                        .selectObjects(List.of(new ModelObjectReference(ModelObjectKind.ALIAS, "Alias1")), true)
                        .status());
        assertEquals(
                ModelSelectionResult.SelectionStatus.UNAVAILABLE,
                unavailable.clearSelection().status());
        assertThrows(NullPointerException.class, () -> unavailable.selectObjects(null, false));
    }

    private static final class RecordingWritePort implements ModelSelectionWritePort {
        final List<List<ModelObjectReference>> selectObjectsCalls = new ArrayList<>();
        int clearSelectionCalls;

        @Override
        public boolean isAvailable() {
            return true;
        }

        @Override
        public ModelSelectionResult selectObject(final ModelObjectReference target) {
            return selectObjects(List.of(target));
        }

        @Override
        public ModelSelectionResult selectObjects(final List<ModelObjectReference> targets) {
            selectObjectsCalls.add(List.copyOf(targets));
            return ModelSelectionResult.selected();
        }

        @Override
        public ModelSelectionResult clearSelection() {
            clearSelectionCalls++;
            return ModelSelectionResult.selected();
        }

        @Override
        public ModelSelectionResult selectParameter(final ParameterId parameterId) {
            return ModelSelectionResult.selected();
        }
    }

    @Test
    void returnsUnavailableWhenBothWriteAccessAndFallbackPaletteCommandUnavailable() {
        final RecordingEditorCommands commands = new RecordingEditorCommands(false);
        final AtomicInteger selectionRefreshes = new AtomicInteger();
        final SelectionQueryService queryService = new SelectionQueryService() {
            @Override
            public SelectionSummary currentSelection() {
                selectionRefreshes.incrementAndGet();
                return SelectionSummary.empty();
            }

            @Override
            public List<ModelObjectId> selectedIds(final HierarchyNode.Kind kind) {
                return List.of();
            }
        };
        final RuntimeModelSelectionService service = new RuntimeModelSelectionService(
                EditorSelectionWriteAccess.unavailable(),
                commands,
                queryService,
                PermissionChecker.allowAll(),
                () -> true);

        final ModelSelectionResult result = service.selectParameter(new ParameterId("ParamAngleX"));
        assertEquals(ModelSelectionResult.SelectionStatus.UNAVAILABLE, result.status());
        assertEquals(0, selectionRefreshes.get());
    }

    private static final class RecordingEditorCommands implements EditorCommandService {
        private final boolean succeed;
        final List<EditorCommand> executed = new ArrayList<>();

        RecordingEditorCommands(final boolean succeed) {
            this.succeed = succeed;
        }

        @Override
        public Set<EditorCommand> available() {
            return succeed
                    ? Set.of(EditorCommand.FOCUS_ON_SELECTED_OBJECTS, EditorCommand.SHOW_PARAMETER_PALETTE)
                    : Set.of();
        }

        @Override
        public EditorCommandResult execute(final EditorCommand command) {
            executed.add(command);
            return succeed
                    ? new EditorCommandResult(EditorCommandResult.Status.EXECUTED, command.name())
                    : new EditorCommandResult(EditorCommandResult.Status.UNAVAILABLE, command.name());
        }

        @Override
        public EditorCommandResult execute(final EditorFileCommandRequest request) {
            return new EditorCommandResult(EditorCommandResult.Status.UNAVAILABLE, "unused");
        }

        @Override
        public EditorCommandResult execute(final EditorParameterizedRequest request) {
            return new EditorCommandResult(EditorCommandResult.Status.UNAVAILABLE, "unused");
        }
    }
}
