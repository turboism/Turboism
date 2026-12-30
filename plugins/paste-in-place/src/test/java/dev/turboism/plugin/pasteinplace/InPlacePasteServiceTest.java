package dev.turboism.plugin.pasteinplace;

import dev.turboism.plugin.pasteinplace.model.InPlacePlacementPlanner;
import dev.turboism.plugin.pasteinplace.model.PaletteTree;
import dev.turboism.plugin.pasteinplace.model.PlacementPlan;
import dev.turboism.plugin.pasteinplace.model.TargetMatcher;
import dev.turboism.plugin.pasteinplace.service.InPlacePasteService;
import dev.turboism.plugin.pasteinplace.service.NativeCopyPasteInterceptor;
import dev.turboism.plugin.pasteinplace.ui.PasteToTargetsDialog;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.turboism.sdk.cubism.CubismFacade;
import dev.turboism.sdk.cubism.command.EditorCommand;
import dev.turboism.sdk.cubism.command.EditorCommandResult;
import dev.turboism.sdk.cubism.command.EditorCommandService;
import dev.turboism.sdk.cubism.command.EditorFileCommandRequest;
import dev.turboism.sdk.cubism.command.EditorParameterizedRequest;
import dev.turboism.sdk.cubism.edit.EditObjectKind;
import dev.turboism.sdk.cubism.edit.EditObjectNode;
import dev.turboism.sdk.cubism.history.CubismHistory;
import dev.turboism.sdk.cubism.history.HistoryMoveResult;
import dev.turboism.sdk.cubism.history.HistorySnapshot;
import dev.turboism.sdk.cubism.id.ModelObjectId;
import dev.turboism.sdk.cubism.model.CubismModel;
import dev.turboism.sdk.cubism.model.CubismModelAccess;
import dev.turboism.sdk.cubism.model.ModelObjectService;
import dev.turboism.sdk.cubism.service.query.SelectionQueryService;
import dev.turboism.sdk.cubism.service.query.SelectionSummary;
import dev.turboism.sdk.cubism.transaction.AuthoringTransactionService;
import dev.turboism.sdk.ui.StatusNotification;
import dev.turboism.sdk.ui.context.ContextMenuRegistry;
import dev.turboism.sdk.ui.context.ContextMenuSelection;
import dev.turboism.test.plugin.FakePluginContext;
import dev.turboism.test.plugin.NoopPluginLogger;
import java.lang.reflect.Proxy;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import org.junit.jupiter.api.Test;

class InPlacePasteServiceTest {

    private static EditObjectNode node(final String id, final EditObjectKind kind, final EditObjectNode... children) {
        return new EditObjectNode(id, new ModelObjectId(id), kind, List.of(children));
    }

    private static PaletteTree beforeTree() {
        return PaletteTree.of(node(
                "root", EditObjectKind.PART, node("partA", EditObjectKind.PART), node("partB", EditObjectKind.PART)));
    }

    private static PaletteTree afterTree() {
        return PaletteTree.of(node(
                "root",
                EditObjectKind.PART,
                node("partA", EditObjectKind.PART),
                node("copyA", EditObjectKind.PART),
                node("partB", EditObjectKind.PART)));
    }

    private static ContextMenuSelection selection(final String id) {
        return new ContextMenuSelection(
                1L,
                "doc-1",
                ContextMenuRegistry.Location.PART_TAB,
                List.of(new ContextMenuSelection.Item(ContextMenuRegistry.ObjectKind.PART, id)));
    }

    @Test
    void applyFailureAfterNativePasteDoesNotIssueAnExtraUndo() {
        final RecordingCommands commands = new RecordingCommands();
        final List<StatusNotification> notifications = new ArrayList<>();
        final TestService service = new TestService(
                context(commands, Optional.of(selectionQuery("partA")), ModelObjectService.unavailable()),
                notifications,
                List.of(beforeTree(), afterTree()));
        service.applyFailure = new IllegalStateException("unverified history");

        service.run(selection("partA"));

        assertEquals(1, service.applyCalls, "the planned move must attempt placement");
        assertEquals(List.of(EditorCommand.COPY, EditorCommand.PASTE), commands.executed);
        assertTrue(
                notifications.stream().anyMatch(notification -> "ERROR".equals(notification.severity())),
                "the failed placement must notify an error");
    }

    @Test
    void successfulPlacementMergesNativePasteAndPlacementIntoOneUndoGroup() {
        final RecordingCommands commands = new RecordingCommands();
        final List<StatusNotification> notifications = new ArrayList<>();
        final HistorySnapshot before = new HistorySnapshot(
                HistorySnapshot.Availability.AVAILABLE, 3, 1, 0, List.of(), false, false, "doc", "mgr");
        final List<HistorySnapshot> mergedSince = new ArrayList<>();
        final List<String> mergedLabels = new ArrayList<>();
        final CubismHistory history = new CubismHistory() {
            @Override
            public HistorySnapshot snapshot() {
                return before;
            }

            @Override
            public HistoryMoveResult moveTo(
                    final long expectedGeneration, final long expectedRevision, final int position) {
                throw new UnsupportedOperationException();
            }

            @Override
            public boolean mergeEntriesSince(final HistorySnapshot since, final String label) {
                mergedSince.add(since);
                mergedLabels.add(label);
                return true;
            }
        };
        final TestService service = new TestService(
                context(
                        commands,
                        Optional.of(selectionQuery("partA")),
                        ModelObjectService.unavailable(),
                        Optional.of(history)),
                notifications,
                List.of(beforeTree(), afterTree()));
        service.skipApply = true;

        service.run(selection("partA"));

        assertEquals(1, service.applyCalls);
        assertEquals(List.of(before), mergedSince);
        assertEquals(List.of("Turboism: Paste in Place"), mergedLabels);
        assertTrue(
                notifications.stream().anyMatch(notification -> "INFO".equals(notification.severity())),
                "the successful paste must report completion");
    }

    @Test
    void reparentHistoryFailureAfterAppliedReparentIsTolerated() {
        final RecordingCommands commands = new RecordingCommands();
        final List<StatusNotification> notifications = new ArrayList<>();
        final ModelObjectService modelObjects = (ModelObjectService) Proxy.newProxyInstance(
                ModelObjectService.class.getClassLoader(),
                new Class<?>[] {ModelObjectService.class},
                (proxy, method, args) -> {
                    if ("reparent".equals(method.getName())) {
                        throw new IllegalStateException("unverified history");
                    }
                    return defaultValue(method.getReturnType());
                });
        final TestService service =
                new TestService(context(commands, Optional.empty(), modelObjects), notifications, List.of(afterTree()));
        final PlacementPlan plan = new PlacementPlan(List.of(new PlacementPlan.Move("copyA", "root", 1)), List.of());

        assertDoesNotThrow(() -> service.apply(plan, List.of(), List.of(), afterTree()));
        assertTrue(notifications.isEmpty(), "tolerated history verification failures must not notify");
    }

    @Test
    void copyIsRefusedWhenEditorSelectionDiffersFromContextMenuSelection() {
        final RecordingCommands commands = new RecordingCommands();
        final List<StatusNotification> notifications = new ArrayList<>();
        final TestService service = new TestService(
                context(commands, Optional.of(selectionQuery("partB")), ModelObjectService.unavailable()),
                notifications,
                List.of(beforeTree()));

        service.run(selection("partA"));

        assertTrue(commands.executed.isEmpty(), "mismatched editor selection must not run native copy/paste");
        assertTrue(
                notifications.stream()
                        .anyMatch(notification -> "WARNING".equals(notification.severity())
                                && "status.selectionChanged".equals(notification.message())),
                "the refusal must report the changed selection");
        assertEquals(0, service.applyCalls);
    }

    private static SelectionQueryService selectionQuery(final String... ids) {
        final List<ModelObjectId> selected =
                java.util.Arrays.stream(ids).map(ModelObjectId::new).toList();
        return new SelectionQueryService() {
            @Override
            public SelectionSummary currentSelection() {
                return new SelectionSummary(
                        Optional.empty(),
                        Optional.empty(),
                        Optional.empty(),
                        List.of(),
                        List.of(),
                        List.of(),
                        selected);
            }

            @Override
            public List<ModelObjectId> selectedIds(
                    final dev.turboism.sdk.cubism.service.query.HierarchyNode.Kind kind) {
                throw new UnsupportedOperationException();
            }
        };
    }

    private static FakePluginContext context(
            final EditorCommandService commands,
            final Optional<SelectionQueryService> selectionQuery,
            final ModelObjectService modelObjects) {
        return context(commands, selectionQuery, modelObjects, Optional.empty());
    }

    private static FakePluginContext context(
            final EditorCommandService commands,
            final Optional<SelectionQueryService> selectionQuery,
            final ModelObjectService modelObjects,
            final Optional<CubismHistory> history) {
        final CubismModel model = (CubismModel) Proxy.newProxyInstance(
                CubismModel.class.getClassLoader(),
                new Class<?>[] {CubismModel.class},
                (proxy, method, args) -> defaultValue(method.getReturnType()));
        final CubismModelAccess modelAccess = () -> model;
        final CubismFacade facade = (CubismFacade) Proxy.newProxyInstance(
                CubismFacade.class.getClassLoader(),
                new Class<?>[] {CubismFacade.class},
                (proxy, method, args) -> switch (method.getName()) {
                    case "activeModel" -> Optional.of(model);
                    case "model" -> modelAccess;
                    case "activeDocument" -> Optional.empty();
                    case "history" -> history.orElse(null);
                    case "authoringTransactions" -> AuthoringTransactionService.unavailable();
                    default -> defaultValue(method.getReturnType());
                });
        final FakePluginContext.Builder builder = FakePluginContext.builder()
                .cubism(facade)
                .modelObjects(modelObjects)
                .service(EditorCommandService.class, commands)
                .localization(FakePluginContext.passThroughLocalization());
        selectionQuery.ifPresent(builder::selectionQuery);
        return builder.build();
    }

    private static Object defaultValue(final Class<?> type) {
        if (type == boolean.class) return false;
        if (type == int.class) return 0;
        if (type == long.class) return 0L;
        if (type == float.class) return 0.0F;
        if (type == double.class) return 0.0D;
        return null;
    }

    private static final class RecordingCommands implements EditorCommandService {
        private final List<EditorCommand> executed = new ArrayList<>();

        @Override
        public Set<EditorCommand> available() {
            return Set.of(EditorCommand.COPY, EditorCommand.PASTE, EditorCommand.UNDO);
        }

        @Override
        public EditorCommandResult execute(final EditorCommand command) {
            executed.add(command);
            return new EditorCommandResult(EditorCommandResult.Status.EXECUTED, command.id());
        }

        @Override
        public EditorCommandResult execute(final EditorFileCommandRequest request) {
            throw new UnsupportedOperationException();
        }

        @Override
        public EditorCommandResult execute(final EditorParameterizedRequest request) {
            throw new UnsupportedOperationException();
        }
    }

    private static final class TestService extends InPlacePasteService {
        private final List<PaletteTree> palettes;
        private final List<StatusNotification> notifications;
        private int paletteIndex;
        private int applyCalls;
        private RuntimeException applyFailure;
        private boolean skipApply;

        private TestService(
                final FakePluginContext context,
                final List<StatusNotification> notifications,
                final List<PaletteTree> palettes) {
            super(context, FakePluginContext.passThroughLocalization(), NoopPluginLogger.INSTANCE, notifications::add);
            this.notifications = notifications;
            this.palettes = palettes;
        }

        @Override
        public PaletteTree readPalette() {
            return palettes.get(Math.min(paletteIndex++, palettes.size() - 1));
        }

        @Override
        public Optional<String> activeDocumentId() {
            return Optional.of("doc-1");
        }

        @Override
        public void apply(
                final PlacementPlan plan,
                final List<DeformerAssignment> deformerAssignments,
                final List<PaletteTree.TransientDeformer> transientDeformers,
                final PaletteTree after) {
            applyCalls++;
            if (applyFailure != null) {
                throw applyFailure;
            }
            if (skipApply) {
                return;
            }
            super.apply(plan, deformerAssignments, transientDeformers, after);
        }
    }
}
