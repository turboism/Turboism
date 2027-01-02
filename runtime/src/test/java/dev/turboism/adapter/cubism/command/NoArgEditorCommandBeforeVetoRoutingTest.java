package dev.turboism.adapter.cubism.command;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.turboism.adapter.cubism.command.export.EditorCommandRouting;
import dev.turboism.adapter.cubism.command.modeling.EditorCommandLifecycleEvents;
import dev.turboism.adapter.cubism.command.modeling.EditorCommandLifecycleHooks;
import dev.turboism.adapter.cubism.command.modeling.NoArgEditorCommandLifecycleDispatcher;
import dev.turboism.adapter.cubism.lifecycle.ProjectFileLifecycleCoordinator;
import dev.turboism.adapter.cubism.lifecycle.SemanticOperationLifecycleCoordinator;
import dev.turboism.adapter.cubism.model.ModelObjectLifecycleEvents;
import dev.turboism.adapter.cubism.modeling.ModelingCommandLifecycleEvents;
import dev.turboism.adapter.cubism.shapecopypaste.ShapeCopyPasteLifecycleEvents;
import dev.turboism.adapter.cubism.tempsnapshot.ModelingTempSnapshotLifecycleEvents;
import dev.turboism.adapter.cubism.textureatlas.TextureAtlasLifecycleEvents;
import dev.turboism.adapter.host.connect.HostEditorCommandLifecycleBinding;
import dev.turboism.core.event.DeferredSemanticLifecycleScope;
import dev.turboism.core.event.RuntimeEventBroker;
import dev.turboism.core.runtime.RuntimeScheduler;
import dev.turboism.sdk.cubism.command.EditorCommand;
import dev.turboism.sdk.cubism.command.EditorCommandResult;
import dev.turboism.sdk.cubism.event.CubismOperation;
import dev.turboism.sdk.cubism.event.CubismOperationLifecycleEvent;
import dev.turboism.sdk.cubism.event.CubismOperationOrigin;
import dev.turboism.sdk.cubism.event.ModelObjectLifecycleEvent;
import dev.turboism.sdk.cubism.event.ProjectFileLifecycleEvent;
import dev.turboism.sdk.cubism.event.ShapeCopyPasteLifecycleEvent;
import dev.turboism.sdk.cubism.event.TextureAtlasLifecycleEvent;
import dev.turboism.sdk.cubism.modeling.EditorCommandLifecycleEvent;
import dev.turboism.sdk.cubism.modeling.ModelingCommandLifecycleEvent;
import dev.turboism.sdk.cubism.modeling.ModelingTempSnapshotLifecycleEvent;
import dev.turboism.sdk.permission.PermissionIds;
import dev.turboism.sdk.ui.workspace.WorkspaceOperationResult;
import dev.turboism.sdk.ui.workspace.event.WorkspaceLifecycleEvent;
import dev.turboism.testkit.RuntimeTestKit;
import dev.turboism.ui.workspace.WorkspaceCoordinator;
import java.time.Duration;
import java.util.EnumSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.Test;

/**
 * Verifies complete pre-dispatch {@code BeforeVeto} routing across all 174 write {@link
 * EditorCommand} constants, exact phase ordering and short-circuit semantics for every reused
 * domain lifecycle publisher and the generic {@link EditorCommandLifecycleEvent}, reentrancy
 * protection, and pass-through behavior for the 7 commands already guarded by native/clipboard
 * coordinators.
 */
final class NoArgEditorCommandBeforeVetoRoutingTest {

    @Test
    void allOneHundredSeventyFourWriteCommandsAreVetoGuardedAndAllNonWriteCommandsAreExcluded() {
        int writeCount = 0;
        int nonWriteCount = 0;
        for (final EditorCommand command : EditorCommand.values()) {
            final Set<String> permissions = EditorCommandRouting.permissions(command);
            final boolean isModelWrite = permissions.contains(PermissionIds.TURBOISM_CUBISM_MODEL_WRITE);
            final EditorCommandRouting.PreVetoRoute route = EditorCommandRouting.preVetoRoute(command);
            if (isModelWrite) {
                writeCount++;
                assertTrue(
                        EditorCommandRouting.isVetoGuardedCommand(command),
                        () -> "Write command must be veto-guarded: " + command);
                assertNotNull(route, () -> "Write command must declare a PreVetoRoute: " + command);
                if (route == EditorCommandRouting.PreVetoRoute.EDITOR_COMMAND) {
                    assertNotNull(
                            EditorCommandRouting.editorCommandCategory(command),
                            () -> "EDITOR_COMMAND route must declare a Category: " + command);
                }
            } else {
                nonWriteCount++;
                assertFalse(
                        EditorCommandRouting.isVetoGuardedCommand(command),
                        () -> "Non-write command must not be veto-guarded: " + command + " (" + permissions + ")");
                assertNull(route, () -> "Non-write command must not declare a PreVetoRoute: " + command);
            }
        }
        assertEquals(174, writeCount, "Expected exactly 174 TURBOISM_CUBISM_MODEL_WRITE commands");
        assertEquals(56, nonWriteCount, "Expected exactly 56 non-write commands");
        assertEquals(EditorCommand.values().length, writeCount + nonWriteCount);
    }

    @Test
    void modelObjectRouteVetoesAndAdmitsWithExactPhaseOrder() throws Exception {
        try (TestHarness harness = new TestHarness()) {
            final List<String> phases = new CopyOnWriteArrayList<>();
            final AtomicInteger clicks = new AtomicInteger();

            try (var vetoReg =
                    harness.broker.subscribe(harness.owner.key(), ModelObjectLifecycleEvent.BeforeVeto.class, event -> {
                        phases.add("BEFORE_VETO:" + event.operation() + ":" + event.kind());
                        event.cancel("model-object-blocked");
                    })) {
                harness.subscribeModelObjectObservations(phases);
                final EditorCommandResult result =
                        harness.executeWithDeferredSemantic(EditorCommand.CREATE_ALIAS, () -> {
                            clicks.incrementAndGet();
                            return new EditorCommandResult(
                                    EditorCommandResult.Status.EXECUTED, EditorCommand.CREATE_ALIAS.id());
                        });
                assertEquals(EditorCommandResult.Status.REJECTED, result.status());
                assertEquals(0, clicks.get());
                harness.broker.awaitPendingDeliveries(Duration.ofSeconds(2));
                assertEquals(List.of("BEFORE_VETO:CREATE:ALIAS"), phases);
                assertTrue(harness.semanticPhases.isEmpty(), "Veto must suppress CubismOperationLifecycleEvent");
            }

            phases.clear();
            try (var allowReg = harness.broker.subscribe(
                    harness.owner.key(),
                    ModelObjectLifecycleEvent.BeforeVeto.class,
                    event -> phases.add("BEFORE_VETO:" + event.operation() + ":" + event.kind()))) {
                final EditorCommandResult result =
                        harness.executeWithDeferredSemantic(EditorCommand.CREATE_ALIAS, () -> {
                            clicks.incrementAndGet();
                            phases.add("CLICK");
                            return new EditorCommandResult(
                                    EditorCommandResult.Status.EXECUTED, EditorCommand.CREATE_ALIAS.id());
                        });
                assertEquals(EditorCommandResult.Status.EXECUTED, result.status());
                assertEquals(1, clicks.get());
                harness.broker.awaitPendingDeliveries(Duration.ofSeconds(2));
                assertEquals(
                        List.of(
                                "BEFORE_VETO:CREATE:ALIAS",
                                "BEFORE:CREATE:ALIAS",
                                "CLICK",
                                "ON:CREATE:ALIAS",
                                "AFTER:CREATE:ALIAS:true"),
                        phases);
                assertFalse(harness.semanticPhases.isEmpty(), "Admitted execution should publish semantic phases");
            }
        }
    }

    @Test
    void shapeCopyPasteRouteVetoesAndAdmits() throws Exception {
        try (TestHarness harness = new TestHarness()) {
            final List<String> phases = new CopyOnWriteArrayList<>();
            final AtomicInteger clicks = new AtomicInteger();

            harness.broker.subscribe(
                    harness.owner.key(),
                    ShapeCopyPasteLifecycleEvent.Before.class,
                    e -> phases.add("BEFORE:" + e.operation()));
            harness.broker.subscribe(
                    harness.owner.key(), ShapeCopyPasteLifecycleEvent.On.class, e -> phases.add("ON:" + e.operation()));
            harness.broker.subscribe(
                    harness.owner.key(),
                    ShapeCopyPasteLifecycleEvent.After.class,
                    e -> phases.add("AFTER:" + e.operation() + ":" + e.succeeded()));

            try (var vetoReg =
                    harness.broker.subscribe(harness.owner.key(), ShapeCopyPasteLifecycleEvent.BeforeVeto.class, e -> {
                        phases.add("BEFORE_VETO:" + e.operation());
                        e.cancel("shape-blocked");
                    })) {
                final EditorCommandResult result = harness.executeWithDeferredSemantic(EditorCommand.COPY_SHAPE, () -> {
                    clicks.incrementAndGet();
                    return new EditorCommandResult(EditorCommandResult.Status.EXECUTED, EditorCommand.COPY_SHAPE.id());
                });
                assertEquals(EditorCommandResult.Status.REJECTED, result.status());
                assertEquals(0, clicks.get());
                harness.broker.awaitPendingDeliveries(Duration.ofSeconds(2));
                assertEquals(List.of("BEFORE_VETO:COPY_SHAPE"), phases);
                assertTrue(harness.semanticPhases.isEmpty());
            }

            phases.clear();
            try (var allowReg = harness.broker.subscribe(
                    harness.owner.key(),
                    ShapeCopyPasteLifecycleEvent.BeforeVeto.class,
                    e -> phases.add("BEFORE_VETO:" + e.operation()))) {
                final EditorCommandResult result =
                        harness.executeWithDeferredSemantic(EditorCommand.PASTE_SHAPE, () -> {
                            clicks.incrementAndGet();
                            phases.add("CLICK");
                            return new EditorCommandResult(
                                    EditorCommandResult.Status.EXECUTED, EditorCommand.PASTE_SHAPE.id());
                        });
                assertEquals(EditorCommandResult.Status.EXECUTED, result.status());
                assertEquals(1, clicks.get());
                harness.broker.awaitPendingDeliveries(Duration.ofSeconds(2));
                assertEquals(
                        List.of(
                                "BEFORE_VETO:PASTE_SHAPE",
                                "BEFORE:PASTE_SHAPE",
                                "CLICK",
                                "ON:PASTE_SHAPE",
                                "AFTER:PASTE_SHAPE:true"),
                        phases);
            }
        }
    }

    @Test
    void modelingTempSnapshotRouteVetoesAndAdmits() throws Exception {
        try (TestHarness harness = new TestHarness()) {
            final List<String> phases = new CopyOnWriteArrayList<>();
            final AtomicInteger clicks = new AtomicInteger();

            harness.broker.subscribe(
                    harness.owner.key(),
                    ModelingTempSnapshotLifecycleEvent.Before.class,
                    e -> phases.add("BEFORE:" + e.operation()));
            harness.broker.subscribe(
                    harness.owner.key(),
                    ModelingTempSnapshotLifecycleEvent.On.class,
                    e -> phases.add("ON:" + e.operation()));
            harness.broker.subscribe(
                    harness.owner.key(),
                    ModelingTempSnapshotLifecycleEvent.After.class,
                    e -> phases.add("AFTER:" + e.operation() + ":" + e.succeeded()));

            try (var vetoReg = harness.broker.subscribe(
                    harness.owner.key(), ModelingTempSnapshotLifecycleEvent.BeforeVeto.class, e -> {
                        phases.add("BEFORE_VETO:" + e.operation());
                        e.cancel("snapshot-blocked");
                    })) {
                final EditorCommandResult result =
                        harness.executeWithDeferredSemantic(EditorCommand.SAVE_TEMP_SNAP_SHOT_0, () -> {
                            clicks.incrementAndGet();
                            return new EditorCommandResult(
                                    EditorCommandResult.Status.EXECUTED, EditorCommand.SAVE_TEMP_SNAP_SHOT_0.id());
                        });
                assertEquals(EditorCommandResult.Status.REJECTED, result.status());
                assertEquals(0, clicks.get());
                harness.broker.awaitPendingDeliveries(Duration.ofSeconds(2));
                assertEquals(List.of("BEFORE_VETO:SAVE"), phases);
                assertTrue(harness.semanticPhases.isEmpty());
            }

            phases.clear();
            try (var allowReg = harness.broker.subscribe(
                    harness.owner.key(),
                    ModelingTempSnapshotLifecycleEvent.BeforeVeto.class,
                    e -> phases.add("BEFORE_VETO:" + e.operation()))) {
                final EditorCommandResult result =
                        harness.executeWithDeferredSemantic(EditorCommand.SHOW_TEMP_SNAP_SHOT_0, () -> {
                            clicks.incrementAndGet();
                            phases.add("CLICK");
                            return new EditorCommandResult(
                                    EditorCommandResult.Status.EXECUTED, EditorCommand.SHOW_TEMP_SNAP_SHOT_0.id());
                        });
                assertEquals(EditorCommandResult.Status.EXECUTED, result.status());
                assertEquals(1, clicks.get());
                harness.broker.awaitPendingDeliveries(Duration.ofSeconds(2));
                assertEquals(List.of("BEFORE_VETO:SHOW", "BEFORE:SHOW", "CLICK", "ON:SHOW", "AFTER:SHOW:true"), phases);
            }
        }
    }

    @Test
    void workspaceRouteVetoesAndAdmits() throws Exception {
        try (TestHarness harness = new TestHarness()) {
            final List<String> phases = new CopyOnWriteArrayList<>();
            final AtomicInteger clicks = new AtomicInteger();

            harness.broker.subscribe(
                    harness.owner.key(),
                    WorkspaceLifecycleEvent.Before.class,
                    e -> phases.add("BEFORE:" + e.transition().operation()));
            harness.broker.subscribe(
                    harness.owner.key(),
                    WorkspaceLifecycleEvent.On.class,
                    e -> phases.add("ON:" + e.transition().operation()));
            harness.broker.subscribe(
                    harness.owner.key(),
                    WorkspaceLifecycleEvent.After.class,
                    e -> phases.add("AFTER:" + e.transition().operation() + ":"
                            + e.result().outcome()));

            try (var vetoReg =
                    harness.broker.subscribe(harness.owner.key(), WorkspaceLifecycleEvent.BeforeVeto.class, e -> {
                        phases.add("BEFORE_VETO:" + e.transition().operation());
                        e.cancel("workspace-blocked");
                    })) {
                final EditorCommandResult result = harness.executeWithDeferredSemantic(
                        EditorCommand.STORE_CURRENT_WORKSPACE_LAYOUT_AS_DEFAULT, () -> {
                            clicks.incrementAndGet();
                            return new EditorCommandResult(
                                    EditorCommandResult.Status.EXECUTED,
                                    EditorCommand.STORE_CURRENT_WORKSPACE_LAYOUT_AS_DEFAULT.id());
                        });
                assertEquals(EditorCommandResult.Status.REJECTED, result.status());
                assertEquals(0, clicks.get());
                harness.broker.awaitPendingDeliveries(Duration.ofSeconds(2));
                assertEquals(List.of("BEFORE_VETO:UPDATE_DEFAULT"), phases);
                assertTrue(harness.semanticPhases.isEmpty());
            }

            phases.clear();
            try (var allowReg = harness.broker.subscribe(
                    harness.owner.key(),
                    WorkspaceLifecycleEvent.BeforeVeto.class,
                    e -> phases.add("BEFORE_VETO:" + e.transition().operation()))) {
                final EditorCommandResult result =
                        harness.executeWithDeferredSemantic(EditorCommand.RESET_CURRENT_WORKSPACE_LAYOUT, () -> {
                            clicks.incrementAndGet();
                            phases.add("CLICK");
                            return new EditorCommandResult(
                                    EditorCommandResult.Status.EXECUTED,
                                    EditorCommand.RESET_CURRENT_WORKSPACE_LAYOUT.id());
                        });
                assertEquals(EditorCommandResult.Status.EXECUTED, result.status());
                assertEquals(1, clicks.get());
                harness.broker.awaitPendingDeliveries(Duration.ofSeconds(2));
                assertEquals(
                        List.of(
                                "BEFORE_VETO:RESET_DEFAULT",
                                "BEFORE:RESET_DEFAULT",
                                "CLICK",
                                "ON:RESET_DEFAULT",
                                "AFTER:RESET_DEFAULT:" + WorkspaceOperationResult.Outcome.CHANGED),
                        phases);
            }
        }
    }

    @Test
    void textureAtlasRouteVetoesAndAdmits() throws Exception {
        try (TestHarness harness = new TestHarness()) {
            final List<String> phases = new CopyOnWriteArrayList<>();
            final AtomicInteger clicks = new AtomicInteger();

            harness.broker.subscribe(
                    harness.owner.key(),
                    TextureAtlasLifecycleEvent.Before.class,
                    e -> phases.add("BEFORE:" + e.operation()));
            harness.broker.subscribe(
                    harness.owner.key(), TextureAtlasLifecycleEvent.On.class, e -> phases.add("ON:" + e.operation()));
            harness.broker.subscribe(
                    harness.owner.key(),
                    TextureAtlasLifecycleEvent.After.class,
                    e -> phases.add("AFTER:" + e.operation() + ":" + e.succeeded()));

            try (var vetoReg =
                    harness.broker.subscribe(harness.owner.key(), TextureAtlasLifecycleEvent.BeforeVeto.class, e -> {
                        phases.add("BEFORE_VETO:" + e.operation());
                        e.cancel("atlas-blocked");
                    })) {
                final EditorCommandResult result =
                        harness.executeWithDeferredSemantic(EditorCommand.GENERATE_RAW_IMAGE_FROM_TEXTURE_ATLAS, () -> {
                            clicks.incrementAndGet();
                            return new EditorCommandResult(
                                    EditorCommandResult.Status.EXECUTED,
                                    EditorCommand.GENERATE_RAW_IMAGE_FROM_TEXTURE_ATLAS.id());
                        });
                assertEquals(EditorCommandResult.Status.REJECTED, result.status());
                assertEquals(0, clicks.get());
                harness.broker.awaitPendingDeliveries(Duration.ofSeconds(2));
                assertEquals(List.of("BEFORE_VETO:GENERATE_RAW_IMAGES_FROM_ATLAS"), phases);
                assertTrue(harness.semanticPhases.isEmpty());
            }

            phases.clear();
            try (var allowReg = harness.broker.subscribe(
                    harness.owner.key(),
                    TextureAtlasLifecycleEvent.BeforeVeto.class,
                    e -> phases.add("BEFORE_VETO:" + e.operation()))) {
                final EditorCommandResult result =
                        harness.executeWithDeferredSemantic(EditorCommand.PREVIEW_REDUCTION_RATIO_2, () -> {
                            clicks.incrementAndGet();
                            phases.add("CLICK");
                            return new EditorCommandResult(
                                    EditorCommandResult.Status.EXECUTED, EditorCommand.PREVIEW_REDUCTION_RATIO_2.id());
                        });
                assertEquals(EditorCommandResult.Status.EXECUTED, result.status());
                assertEquals(1, clicks.get());
                harness.broker.awaitPendingDeliveries(Duration.ofSeconds(2));
                assertEquals(
                        List.of(
                                "BEFORE_VETO:SET_PREVIEW_REDUCTION_RATIO",
                                "BEFORE:SET_PREVIEW_REDUCTION_RATIO",
                                "CLICK",
                                "ON:SET_PREVIEW_REDUCTION_RATIO",
                                "AFTER:SET_PREVIEW_REDUCTION_RATIO:true"),
                        phases);
            }
        }
    }

    @Test
    void modelingCommandRouteVetoesAndAdmits() throws Exception {
        try (TestHarness harness = new TestHarness()) {
            final List<String> phases = new CopyOnWriteArrayList<>();
            final AtomicInteger clicks = new AtomicInteger();

            harness.broker.subscribe(
                    harness.owner.key(),
                    ModelingCommandLifecycleEvent.Before.class,
                    e -> phases.add("BEFORE:" + e.operation()));
            harness.broker.subscribe(
                    harness.owner.key(),
                    ModelingCommandLifecycleEvent.On.class,
                    e -> phases.add("ON:" + e.operation()));
            harness.broker.subscribe(
                    harness.owner.key(),
                    ModelingCommandLifecycleEvent.After.class,
                    e -> phases.add("AFTER:" + e.operation() + ":" + e.succeeded()));

            try (var vetoReg =
                    harness.broker.subscribe(harness.owner.key(), ModelingCommandLifecycleEvent.BeforeVeto.class, e -> {
                        phases.add("BEFORE_VETO:" + e.operation());
                        e.cancel("merge-points-blocked");
                    })) {
                final EditorCommandResult result =
                        harness.executeWithDeferredSemantic(EditorCommand.MODELING_MERGE_POINTS, () -> {
                            clicks.incrementAndGet();
                            return new EditorCommandResult(
                                    EditorCommandResult.Status.EXECUTED, EditorCommand.MODELING_MERGE_POINTS.id());
                        });
                assertEquals(EditorCommandResult.Status.REJECTED, result.status());
                assertEquals(0, clicks.get());
                harness.broker.awaitPendingDeliveries(Duration.ofSeconds(2));
                assertEquals(List.of("BEFORE_VETO:MODELING_MERGE_POINTS"), phases);
                assertTrue(harness.semanticPhases.isEmpty());
            }

            phases.clear();
            try (var allowReg = harness.broker.subscribe(
                    harness.owner.key(),
                    ModelingCommandLifecycleEvent.BeforeVeto.class,
                    e -> phases.add("BEFORE_VETO:" + e.operation()))) {
                final EditorCommandResult result =
                        harness.executeWithDeferredSemantic(EditorCommand.MODELING_MERGE_POINTS, () -> {
                            clicks.incrementAndGet();
                            phases.add("CLICK");
                            return new EditorCommandResult(
                                    EditorCommandResult.Status.EXECUTED, EditorCommand.MODELING_MERGE_POINTS.id());
                        });
                assertEquals(EditorCommandResult.Status.EXECUTED, result.status());
                assertEquals(1, clicks.get());
                harness.broker.awaitPendingDeliveries(Duration.ofSeconds(2));
                assertEquals(
                        List.of(
                                "BEFORE_VETO:MODELING_MERGE_POINTS",
                                "BEFORE:MODELING_MERGE_POINTS",
                                "CLICK",
                                "ON:MODELING_MERGE_POINTS",
                                "AFTER:MODELING_MERGE_POINTS:true"),
                        phases);
            }
        }
    }

    @Test
    void projectFileReloadRouteVetoesAndAdmits() throws Exception {
        try (TestHarness harness = new TestHarness()) {
            final List<String> phases = new CopyOnWriteArrayList<>();
            final AtomicInteger clicks = new AtomicInteger();

            harness.broker.subscribe(
                    harness.owner.key(),
                    ProjectFileLifecycleEvent.Before.class,
                    e -> phases.add("BEFORE:" + e.operation().operation()));
            harness.broker.subscribe(
                    harness.owner.key(),
                    ProjectFileLifecycleEvent.On.class,
                    e -> phases.add("ON:" + e.operation().operation()));
            harness.broker.subscribe(
                    harness.owner.key(),
                    ProjectFileLifecycleEvent.After.class,
                    e -> phases.add("AFTER:" + e.operation().operation() + ":"
                            + e.result().succeeded()));

            try (var vetoReg =
                    harness.broker.subscribe(harness.owner.key(), ProjectFileLifecycleEvent.BeforeVeto.class, e -> {
                        phases.add("BEFORE_VETO:" + e.operation().operation());
                        e.cancel("reload-blocked");
                    })) {
                final EditorCommandResult result =
                        harness.executeWithDeferredSemantic(EditorCommand.RELOAD_MODEL, () -> {
                            clicks.incrementAndGet();
                            return new EditorCommandResult(
                                    EditorCommandResult.Status.EXECUTED, EditorCommand.RELOAD_MODEL.id());
                        });
                assertEquals(EditorCommandResult.Status.REJECTED, result.status());
                assertEquals(0, clicks.get());
                harness.broker.awaitPendingDeliveries(Duration.ofSeconds(2));
                assertEquals(List.of("BEFORE_VETO:OPEN"), phases);
                assertTrue(harness.semanticPhases.isEmpty());
            }

            phases.clear();
            try (var allowReg = harness.broker.subscribe(
                    harness.owner.key(),
                    ProjectFileLifecycleEvent.BeforeVeto.class,
                    e -> phases.add("BEFORE_VETO:" + e.operation().operation()))) {
                final EditorCommandResult result =
                        harness.executeWithDeferredSemantic(EditorCommand.RELOAD_MODEL, () -> {
                            clicks.incrementAndGet();
                            phases.add("CLICK");
                            return new EditorCommandResult(
                                    EditorCommandResult.Status.EXECUTED, EditorCommand.RELOAD_MODEL.id());
                        });
                assertEquals(EditorCommandResult.Status.EXECUTED, result.status());
                assertEquals(1, clicks.get());
                harness.broker.awaitPendingDeliveries(Duration.ofSeconds(2));
                assertEquals(List.of("BEFORE_VETO:OPEN", "BEFORE:OPEN", "CLICK", "ON:OPEN", "AFTER:OPEN:true"), phases);
            }
        }
    }

    @Test
    void genericEditorCommandRouteVetoesAdmitsAndGuardsReentrancy() throws Exception {
        try (TestHarness harness = new TestHarness()) {
            final List<String> phases = new CopyOnWriteArrayList<>();
            final AtomicInteger clicks = new AtomicInteger();

            harness.broker.subscribe(
                    harness.owner.key(),
                    EditorCommandLifecycleEvent.Before.class,
                    e -> phases.add("BEFORE:" + e.command() + ":" + e.category()));
            harness.broker.subscribe(
                    harness.owner.key(),
                    EditorCommandLifecycleEvent.On.class,
                    e -> phases.add("ON:" + e.command() + ":" + e.category()));
            harness.broker.subscribe(
                    harness.owner.key(),
                    EditorCommandLifecycleEvent.After.class,
                    e -> phases.add("AFTER:" + e.command() + ":" + e.category() + ":" + e.succeeded()));

            try (var vetoReg =
                    harness.broker.subscribe(harness.owner.key(), EditorCommandLifecycleEvent.BeforeVeto.class, e -> {
                        phases.add("BEFORE_VETO:" + e.command() + ":" + e.category());
                        e.cancel("generic-blocked");
                    })) {
                final EditorCommandResult result = harness.executeWithDeferredSemantic(EditorCommand.SELECT_ALL, () -> {
                    clicks.incrementAndGet();
                    return new EditorCommandResult(EditorCommandResult.Status.EXECUTED, EditorCommand.SELECT_ALL.id());
                });
                assertEquals(EditorCommandResult.Status.REJECTED, result.status());
                assertEquals(0, clicks.get());
                harness.broker.awaitPendingDeliveries(Duration.ofSeconds(2));
                assertEquals(List.of("BEFORE_VETO:SELECT_ALL:SELECTION"), phases);
                assertTrue(harness.semanticPhases.isEmpty());
            }

            phases.clear();
            try (var allowReg = harness.broker.subscribe(
                    harness.owner.key(),
                    EditorCommandLifecycleEvent.BeforeVeto.class,
                    e -> phases.add("BEFORE_VETO:" + e.command() + ":" + e.category()))) {
                final EditorCommandResult result = harness.executeWithDeferredSemantic(EditorCommand.SELECT_ALL, () -> {
                    clicks.incrementAndGet();
                    phases.add("OUTER_CLICK");
                    // Nested dispatch on the same thread must not publish a duplicate BeforeVeto.
                    final EditorCommandResult nested =
                            dispatch(EditorCommand.DESELECT_INVISIBLE_AND_LOCK_OBJECTS, harness.hooks, () -> {
                                phases.add("NESTED_CLICK");
                                return new EditorCommandResult(
                                        EditorCommandResult.Status.EXECUTED,
                                        EditorCommand.DESELECT_INVISIBLE_AND_LOCK_OBJECTS.id());
                            });
                    assertEquals(EditorCommandResult.Status.EXECUTED, nested.status());
                    return new EditorCommandResult(EditorCommandResult.Status.EXECUTED, EditorCommand.SELECT_ALL.id());
                });
                assertEquals(EditorCommandResult.Status.EXECUTED, result.status());
                assertEquals(1, clicks.get());
                harness.broker.awaitPendingDeliveries(Duration.ofSeconds(2));
                assertEquals(
                        List.of(
                                "BEFORE_VETO:SELECT_ALL:SELECTION",
                                "BEFORE:SELECT_ALL:SELECTION",
                                "OUTER_CLICK",
                                "NESTED_CLICK",
                                "ON:SELECT_ALL:SELECTION",
                                "AFTER:SELECT_ALL:SELECTION:true"),
                        phases);
            }
        }
    }

    @Test
    void existingSevenGuardedCommandsPassThroughWithoutDuplicateGenericVeto() throws Exception {
        final Set<EditorCommand> alreadyGuarded = EnumSet.of(
                EditorCommand.COPY,
                EditorCommand.CUT,
                EditorCommand.PASTE,
                EditorCommand.UNDO,
                EditorCommand.REDO,
                EditorCommand.SAVE,
                EditorCommand.NEW_MODEL);
        try (TestHarness harness = new TestHarness()) {
            final AtomicInteger genericVetoes = new AtomicInteger();
            harness.broker.subscribe(
                    harness.owner.key(),
                    EditorCommandLifecycleEvent.BeforeVeto.class,
                    e -> genericVetoes.incrementAndGet());

            for (final EditorCommand command : alreadyGuarded) {
                assertTrue(EditorCommandRouting.isVetoGuardedCommand(command));
                final EditorCommandResult result = dispatch(
                        command,
                        harness.hooks,
                        () -> new EditorCommandResult(EditorCommandResult.Status.EXECUTED, command.id()));
                assertEquals(EditorCommandResult.Status.EXECUTED, result.status());
            }
            harness.broker.awaitPendingDeliveries(Duration.ofSeconds(2));
            assertEquals(0, genericVetoes.get(), "Already-guarded commands must not emit EditorCommandLifecycleEvent");
        }
    }

    private static final class TestHarness implements AutoCloseable {
        final RuntimeScheduler scheduler = RuntimeTestKit.scheduler();
        final RuntimeEventBroker broker = new RuntimeEventBroker(scheduler);
        final RuntimeEventBroker.Owner owner = broker.admit("dev.example.noarg.veto");
        final SemanticOperationLifecycleCoordinator semantic = new SemanticOperationLifecycleCoordinator();
        final ModelObjectLifecycleEvents modelObjects = new ModelObjectLifecycleEvents();
        final ShapeCopyPasteLifecycleEvents shapeCopyPaste = new ShapeCopyPasteLifecycleEvents();
        final ModelingCommandLifecycleEvents modelingCommands = new ModelingCommandLifecycleEvents();
        final ModelingTempSnapshotLifecycleEvents tempSnapshots = new ModelingTempSnapshotLifecycleEvents();
        final WorkspaceCoordinator workspace = new WorkspaceCoordinator();
        final TextureAtlasLifecycleEvents textureAtlas = new TextureAtlasLifecycleEvents();
        final ProjectFileLifecycleCoordinator projectFiles = new ProjectFileLifecycleCoordinator();
        final EditorCommandLifecycleEvents editorCommands = new EditorCommandLifecycleEvents();
        final EditorCommandLifecycleHooks hooks;
        final List<String> semanticPhases = new CopyOnWriteArrayList<>();

        TestHarness() {
            owner.activate();
            semantic.attachEventBroker(broker);
            modelObjects.attachEventBroker(broker);
            shapeCopyPaste.attachEventBroker(broker);
            modelingCommands.attachEventBroker(broker);
            tempSnapshots.attachEventBroker(broker);
            workspace.attachEventBroker(broker);
            textureAtlas.attachEventBroker(broker);
            projectFiles.attachEventBroker(broker);
            editorCommands.attachEventBroker(broker);
            hooks = HostEditorCommandLifecycleBinding.hooks(
                    modelObjects,
                    shapeCopyPaste,
                    modelingCommands,
                    tempSnapshots,
                    workspace,
                    textureAtlas,
                    projectFiles,
                    () -> "model-1",
                    editorCommands);
            broker.subscribe(
                    owner.key(), CubismOperationLifecycleEvent.Before.class, e -> semanticPhases.add("SEM_BEFORE"));
            broker.subscribe(owner.key(), CubismOperationLifecycleEvent.On.class, e -> semanticPhases.add("SEM_ON"));
            broker.subscribe(
                    owner.key(), CubismOperationLifecycleEvent.After.class, e -> semanticPhases.add("SEM_AFTER"));
        }

        void subscribeModelObjectObservations(final List<String> phases) {
            broker.subscribe(
                    owner.key(),
                    ModelObjectLifecycleEvent.Before.class,
                    e -> phases.add("BEFORE:" + e.operation() + ":" + e.kind()));
            broker.subscribe(
                    owner.key(),
                    ModelObjectLifecycleEvent.On.class,
                    e -> phases.add("ON:" + e.operation() + ":" + e.kind()));
            broker.subscribe(
                    owner.key(),
                    ModelObjectLifecycleEvent.After.class,
                    e -> phases.add("AFTER:" + e.operation() + ":" + e.kind() + ":" + e.succeeded()));
        }

        EditorCommandResult executeWithDeferredSemantic(
                final EditorCommand command, final java.util.function.Supplier<EditorCommandResult> action) {
            semanticPhases.clear();
            return DeferredSemanticLifecycleScope.withDeferredSemantic(
                    admitted -> semantic.runWithOutcome(
                            CubismOperation.EXECUTE_EDITOR_COMMAND,
                            CubismOperationOrigin.TURBOISM_API,
                            Optional.of(command.id()),
                            admitted::getAsBoolean,
                            Boolean::booleanValue),
                    () -> dispatch(command, hooks, action));
        }

        @Override
        public void close() {
            workspace.close();
            scheduler.shutdown();
        }
    }

    private static EditorCommandResult dispatch(
            final EditorCommand command,
            final EditorCommandLifecycleHooks hooks,
            final java.util.function.Supplier<EditorCommandResult> action) {
        final EditorCommandRouting.PreVetoRoute route = EditorCommandRouting.preVetoRoute(command);
        return NoArgEditorCommandLifecycleDispatcher.execute(
                command,
                route == null ? null : route.name(),
                EditorCommandRouting.editorCommandCategory(command),
                hooks,
                action);
    }
}
