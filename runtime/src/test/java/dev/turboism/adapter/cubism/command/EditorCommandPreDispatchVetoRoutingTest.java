package dev.turboism.adapter.cubism.command;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.turboism.adapter.cubism.CubismFacadeImpl;
import dev.turboism.adapter.cubism.command.export.EditorCommandRouting;
import dev.turboism.adapter.cubism.command.modeling.EditorCommandLifecycleEvents;
import dev.turboism.adapter.cubism.command.modeling.EditorCommandLifecycleHooks;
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
import dev.turboism.permissions.CubismPermissionGate;
import dev.turboism.sdk.cubism.command.EditorCommand;
import dev.turboism.sdk.cubism.command.EditorCommandResult;
import dev.turboism.sdk.cubism.command.EditorParameterizedRequest;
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
import dev.turboism.sdk.ui.workspace.event.WorkspaceLifecycleEvent;
import dev.turboism.test.Stubs;
import dev.turboism.testkit.RuntimeTestKit;
import dev.turboism.ui.workspace.WorkspaceCoordinator;
import java.time.Clock;
import java.time.Duration;
import java.util.ArrayList;
import java.util.EnumSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.Test;

/**
 * Verifies exhaustive pre-dispatch {@code BeforeVeto} routing across all 174
 * {@code TURBOISM_CUBISM_MODEL_WRITE} {@link EditorCommand} values, domain publisher reuse,
 * synchronous veto short-circuiting, reentrancy guards, and non-duplication for native/clipboard
 * commands.
 */
final class EditorCommandPreDispatchVetoRoutingTest {

    @Test
    void everyWriteEditorCommandIsVetoGuardedAndDeclarativelyRoutedAndNoNonWriteCommandIsGuarded() {
        int writeCount = 0;
        int nonWriteCount = 0;
        final List<EditorCommand> unguardedWrites = new ArrayList<>();
        final List<EditorCommand> unroutedWrites = new ArrayList<>();
        final List<EditorCommand> guardedNonWrites = new ArrayList<>();

        for (final EditorCommand command : EditorCommand.values()) {
            final boolean isWrite =
                    EditorCommandRouting.permissions(command).contains(PermissionIds.TURBOISM_CUBISM_MODEL_WRITE);
            final boolean guarded = EditorCommandRouting.isVetoGuardedCommand(command);
            final Optional<EditorCommandRouting.NoArgVetoRoute> route = EditorCommandRouting.noArgVetoRoute(command);

            if (isWrite) {
                writeCount++;
                if (!guarded) {
                    unguardedWrites.add(command);
                }
                if (route.isEmpty()) {
                    unroutedWrites.add(command);
                }
            } else {
                nonWriteCount++;
                if (guarded || route.isPresent()) {
                    guardedNonWrites.add(command);
                }
            }
        }

        assertEquals(174, writeCount, "Expected 174 write EditorCommand values");
        assertTrue(nonWriteCount > 0, "Expected non-write EditorCommand values");
        assertTrue(unguardedWrites.isEmpty(), () -> "Unguarded write commands: " + unguardedWrites);
        assertTrue(unroutedWrites.isEmpty(), () -> "Unrouted write commands: " + unroutedWrites);
        assertTrue(guardedNonWrites.isEmpty(), () -> "Guarded non-write commands: " + guardedNonWrites);
    }

    @Test
    void reusedDomainPublishersVetoBeforeHostExecutionAndEmitFullLifecycleWhenAdmitted() throws Exception {
        final RuntimeScheduler scheduler = RuntimeTestKit.scheduler();
        try {
            final RuntimeEventBroker broker = new RuntimeEventBroker(scheduler);
            final RuntimeEventBroker.Owner owner = broker.admit("dev.example.cmd.routing.domain");
            owner.activate();

            final TestRig rig = new TestRig(broker);

            // 1. ModelObjectLifecycleEvent (CREATE_ARTMESH_FOR_HIT_TEST)
            verifyVetoAndAdmit(
                    broker,
                    owner,
                    rig,
                    EditorCommand.CREATE_ARTMESH_FOR_HIT_TEST,
                    ModelObjectLifecycleEvent.BeforeVeto.class,
                    ModelObjectLifecycleEvent.Before.class,
                    ModelObjectLifecycleEvent.On.class,
                    ModelObjectLifecycleEvent.After.class);

            // 2. ShapeCopyPasteLifecycleEvent (COPY_SHAPE)
            verifyVetoAndAdmit(
                    broker,
                    owner,
                    rig,
                    EditorCommand.COPY_SHAPE,
                    ShapeCopyPasteLifecycleEvent.BeforeVeto.class,
                    ShapeCopyPasteLifecycleEvent.Before.class,
                    ShapeCopyPasteLifecycleEvent.On.class,
                    ShapeCopyPasteLifecycleEvent.After.class);

            // 3. ModelingTempSnapshotLifecycleEvent (SAVE_TEMP_SNAP_SHOT_0)
            verifyVetoAndAdmit(
                    broker,
                    owner,
                    rig,
                    EditorCommand.SAVE_TEMP_SNAP_SHOT_0,
                    ModelingTempSnapshotLifecycleEvent.BeforeVeto.class,
                    ModelingTempSnapshotLifecycleEvent.Before.class,
                    ModelingTempSnapshotLifecycleEvent.On.class,
                    ModelingTempSnapshotLifecycleEvent.After.class);

            // 4. WorkspaceLifecycleEvent (RESET_CURRENT_WORKSPACE_LAYOUT)
            verifyVetoAndAdmit(
                    broker,
                    owner,
                    rig,
                    EditorCommand.RESET_CURRENT_WORKSPACE_LAYOUT,
                    WorkspaceLifecycleEvent.BeforeVeto.class,
                    WorkspaceLifecycleEvent.Before.class,
                    WorkspaceLifecycleEvent.On.class,
                    WorkspaceLifecycleEvent.After.class);

            // 5. TextureAtlasLifecycleEvent (GENERATE_RAW_IMAGE_FROM_TEXTURE_ATLAS)
            verifyVetoAndAdmit(
                    broker,
                    owner,
                    rig,
                    EditorCommand.GENERATE_RAW_IMAGE_FROM_TEXTURE_ATLAS,
                    TextureAtlasLifecycleEvent.BeforeVeto.class,
                    TextureAtlasLifecycleEvent.Before.class,
                    TextureAtlasLifecycleEvent.On.class,
                    TextureAtlasLifecycleEvent.After.class);

            // 6. ModelingCommandLifecycleEvent (MODELING_MERGE_POINTS)
            verifyVetoAndAdmit(
                    broker,
                    owner,
                    rig,
                    EditorCommand.MODELING_MERGE_POINTS,
                    ModelingCommandLifecycleEvent.BeforeVeto.class,
                    ModelingCommandLifecycleEvent.Before.class,
                    ModelingCommandLifecycleEvent.On.class,
                    ModelingCommandLifecycleEvent.After.class);

            // 7. ProjectFileLifecycleEvent (RELOAD_MODEL)
            verifyVetoAndAdmit(
                    broker,
                    owner,
                    rig,
                    EditorCommand.RELOAD_MODEL,
                    ProjectFileLifecycleEvent.BeforeVeto.class,
                    ProjectFileLifecycleEvent.Before.class,
                    ProjectFileLifecycleEvent.On.class,
                    ProjectFileLifecycleEvent.After.class);

            // 8. Generic EditorCommandLifecycleEvent (SELECT_ALL)
            verifyVetoAndAdmit(
                    broker,
                    owner,
                    rig,
                    EditorCommand.SELECT_ALL,
                    EditorCommandLifecycleEvent.BeforeVeto.class,
                    EditorCommandLifecycleEvent.Before.class,
                    EditorCommandLifecycleEvent.On.class,
                    EditorCommandLifecycleEvent.After.class);
        } finally {
            scheduler.shutdown();
        }
    }

    @Test
    void runtimeEditorCommandServiceRoutesNoArgWriteThroughBeforeVetoAndSuppressesOuterSemanticOnVeto()
            throws Exception {
        final RuntimeScheduler scheduler = RuntimeTestKit.scheduler();
        try {
            final RuntimeEventBroker broker = new RuntimeEventBroker(scheduler);
            final RuntimeEventBroker.Owner owner = broker.admit("dev.example.cmd.service.veto");
            owner.activate();

            final TestRig rig = new TestRig(broker);
            final AtomicInteger doClickCalls = new AtomicInteger();
            final VetoGuardedNoArgStubAdapter adapter = new VetoGuardedNoArgStubAdapter(rig.hooks, doClickCalls);

            final RuntimeEditorCommandService service = new RuntimeEditorCommandService(
                    adapter, writeGate(), EditorFileCommandResolver.unavailable(), () -> true, rig.semantic);

            final List<String> semanticPhases = new CopyOnWriteArrayList<>();
            final List<String> commandPhases = new CopyOnWriteArrayList<>();
            broker.subscribe(
                    owner.key(), CubismOperationLifecycleEvent.Before.class, e -> semanticPhases.add("SEM_BEFORE"));
            broker.subscribe(owner.key(), CubismOperationLifecycleEvent.On.class, e -> semanticPhases.add("SEM_ON"));
            broker.subscribe(
                    owner.key(), CubismOperationLifecycleEvent.After.class, e -> semanticPhases.add("SEM_AFTER"));
            broker.subscribe(
                    owner.key(),
                    EditorCommandLifecycleEvent.Before.class,
                    e -> commandPhases.add("CMD_BEFORE:" + e.command().name()));
            broker.subscribe(
                    owner.key(),
                    EditorCommandLifecycleEvent.On.class,
                    e -> commandPhases.add("CMD_ON:" + e.command().name()));
            broker.subscribe(
                    owner.key(),
                    EditorCommandLifecycleEvent.After.class,
                    e -> commandPhases.add("CMD_AFTER:" + e.command().name() + ":" + e.succeeded()));

            // Veto SELECT_ALL via BeforeVeto
            final var vetoReg = broker.subscribe(
                    owner.key(), EditorCommandLifecycleEvent.BeforeVeto.class, e -> e.cancel("blocked-by-policy"));
            try {
                final EditorCommandResult rejected = service.execute(EditorCommand.SELECT_ALL);
                broker.awaitPendingDeliveries(Duration.ofSeconds(2));
                assertEquals(EditorCommandResult.Status.REJECTED, rejected.status());
                assertEquals(0, doClickCalls.get(), "Host doClick must never run when vetoed");
                assertTrue(commandPhases.isEmpty(), () -> "Expected zero command phases on veto: " + commandPhases);
                assertTrue(
                        semanticPhases.isEmpty(),
                        () -> "Expected zero outer semantic phases on veto: " + semanticPhases);
            } finally {
                vetoReg.close();
            }

            // Now allow SELECT_ALL and verify full lifecycle + outer semantic operation
            final EditorCommandResult executed = service.execute(EditorCommand.SELECT_ALL);
            broker.awaitPendingDeliveries(Duration.ofSeconds(2));
            assertEquals(EditorCommandResult.Status.EXECUTED, executed.status());
            assertEquals(1, doClickCalls.get());
            assertEquals(
                    List.of("CMD_BEFORE:SELECT_ALL", "CMD_ON:SELECT_ALL", "CMD_AFTER:SELECT_ALL:true"), commandPhases);
            assertEquals(List.of("SEM_BEFORE", "SEM_ON", "SEM_AFTER"), semanticPhases);
        } finally {
            scheduler.shutdown();
        }
    }

    @Test
    void nativeBridgedAndClipboardCommandsDoNotDoubleEmitGenericEditorCommandLifecycleEvents() throws Exception {
        final RuntimeScheduler scheduler = RuntimeTestKit.scheduler();
        try {
            final RuntimeEventBroker broker = new RuntimeEventBroker(scheduler);
            final RuntimeEventBroker.Owner owner = broker.admit("dev.example.cmd.native.passthrough");
            owner.activate();

            final TestRig rig = new TestRig(broker);
            final AtomicInteger genericEvents = new AtomicInteger();
            broker.subscribe(
                    owner.key(), EditorCommandLifecycleEvent.BeforeVeto.class, e -> genericEvents.incrementAndGet());
            broker.subscribe(
                    owner.key(), EditorCommandLifecycleEvent.Before.class, e -> genericEvents.incrementAndGet());

            for (final EditorCommand nativeCmd : List.of(
                    EditorCommand.COPY,
                    EditorCommand.CUT,
                    EditorCommand.PASTE,
                    EditorCommand.UNDO,
                    EditorCommand.REDO,
                    EditorCommand.SAVE,
                    EditorCommand.NEW_MODEL)) {
                final AtomicInteger ran = new AtomicInteger();
                final EditorCommandResult result =
                        EditorCommandLifecycleHooks.executeNoArgCommand(rig.hooks, nativeCmd, () -> {
                            ran.incrementAndGet();
                            return new EditorCommandResult(EditorCommandResult.Status.EXECUTED, nativeCmd.id());
                        });
                assertEquals(EditorCommandResult.Status.EXECUTED, result.status());
                assertEquals(1, ran.get());
            }
            broker.awaitPendingDeliveries(Duration.ofSeconds(2));
            assertEquals(
                    0, genericEvents.get(), "Clipboard/history/native project commands must not emit generic events");
        } finally {
            scheduler.shutdown();
        }
    }

    @Test
    void reentrancyGuardSuppressesNestedDoublePublicationAcrossPublishers() throws Exception {
        final RuntimeScheduler scheduler = RuntimeTestKit.scheduler();
        try {
            final RuntimeEventBroker broker = new RuntimeEventBroker(scheduler);
            final RuntimeEventBroker.Owner owner = broker.admit("dev.example.cmd.reentrancy");
            owner.activate();

            final TestRig rig = new TestRig(broker);
            final AtomicInteger genericBeforeCount = new AtomicInteger();
            final AtomicInteger workspaceBeforeCount = new AtomicInteger();
            final AtomicInteger projectBeforeCount = new AtomicInteger();
            final AtomicInteger shapeBeforeCount = new AtomicInteger();
            final AtomicInteger atlasBeforeCount = new AtomicInteger();

            broker.subscribe(
                    owner.key(), EditorCommandLifecycleEvent.Before.class, e -> genericBeforeCount.incrementAndGet());
            broker.subscribe(
                    owner.key(), WorkspaceLifecycleEvent.Before.class, e -> workspaceBeforeCount.incrementAndGet());
            broker.subscribe(
                    owner.key(), ProjectFileLifecycleEvent.Before.class, e -> projectBeforeCount.incrementAndGet());
            broker.subscribe(
                    owner.key(), ShapeCopyPasteLifecycleEvent.Before.class, e -> shapeBeforeCount.incrementAndGet());
            broker.subscribe(
                    owner.key(), TextureAtlasLifecycleEvent.Before.class, e -> atlasBeforeCount.incrementAndGet());

            runNested(rig.hooks, EditorCommand.SELECT_ALL);
            runNested(rig.hooks, EditorCommand.RESET_CURRENT_WORKSPACE_LAYOUT);
            runNested(rig.hooks, EditorCommand.RELOAD_MODEL);
            runNested(rig.hooks, EditorCommand.COPY_SHAPE);
            runNested(rig.hooks, EditorCommand.GENERATE_RAW_IMAGE_FROM_TEXTURE_ATLAS);

            broker.awaitPendingDeliveries(Duration.ofSeconds(2));
            assertEquals(1, genericBeforeCount.get());
            assertEquals(1, workspaceBeforeCount.get());
            assertEquals(1, projectBeforeCount.get());
            assertEquals(1, shapeBeforeCount.get());
            assertEquals(1, atlasBeforeCount.get());
        } finally {
            scheduler.shutdown();
        }
    }

    private static void runNested(final EditorCommandLifecycleHooks hooks, final EditorCommand command) {
        final EditorCommandResult result = EditorCommandLifecycleHooks.executeNoArgCommand(
                hooks,
                command,
                () -> EditorCommandLifecycleHooks.executeNoArgCommand(
                        hooks,
                        command,
                        () -> new EditorCommandResult(EditorCommandResult.Status.EXECUTED, command.id())));
        assertEquals(EditorCommandResult.Status.EXECUTED, result.status());
    }

    private static <
                    V extends dev.turboism.sdk.event.CancellableEvent,
                    B extends dev.turboism.sdk.event.TurboismEvent,
                    O extends dev.turboism.sdk.event.TurboismEvent,
                    A extends dev.turboism.sdk.event.TurboismEvent>
            void verifyVetoAndAdmit(
                    final RuntimeEventBroker broker,
                    final RuntimeEventBroker.Owner owner,
                    final TestRig rig,
                    final EditorCommand command,
                    final Class<V> vetoClass,
                    final Class<B> beforeClass,
                    final Class<O> onClass,
                    final Class<A> afterClass)
                    throws Exception {
        final List<String> phases = new CopyOnWriteArrayList<>();
        final List<String> semanticPhases = new CopyOnWriteArrayList<>();
        final AtomicInteger hostCalls = new AtomicInteger();

        final var semBefore = broker.subscribe(
                owner.key(), CubismOperationLifecycleEvent.Before.class, e -> semanticPhases.add("SEM_BEFORE"));
        final var semOn = broker.subscribe(
                owner.key(), CubismOperationLifecycleEvent.On.class, e -> semanticPhases.add("SEM_ON"));
        final var semAfter = broker.subscribe(
                owner.key(), CubismOperationLifecycleEvent.After.class, e -> semanticPhases.add("SEM_AFTER"));
        final var bReg = broker.subscribe(owner.key(), beforeClass, e -> phases.add("BEFORE"));
        final var oReg = broker.subscribe(owner.key(), onClass, e -> phases.add("ON"));
        final var aReg = broker.subscribe(owner.key(), afterClass, e -> phases.add("AFTER"));

        try {
            // Phase 1: Vetoed
            final var vReg = broker.subscribe(owner.key(), vetoClass, e -> {
                phases.add("BEFORE_VETO");
                e.cancel("vetoed:" + command.name());
            });
            try {
                final EditorCommandResult rejected = DeferredSemanticLifecycleScope.withDeferredSemantic(
                        admitted -> rig.semantic.runWithOutcome(
                                CubismOperation.EXECUTE_EDITOR_COMMAND,
                                CubismOperationOrigin.TURBOISM_API,
                                Optional.of(command.id()),
                                admitted::getAsBoolean,
                                Boolean::booleanValue),
                        () -> EditorCommandLifecycleHooks.executeNoArgCommand(rig.hooks, command, () -> {
                            hostCalls.incrementAndGet();
                            phases.add("HOST_ACTION");
                            return new EditorCommandResult(EditorCommandResult.Status.EXECUTED, command.id());
                        }));
                broker.awaitPendingDeliveries(Duration.ofSeconds(2));
                assertEquals(
                        EditorCommandResult.Status.REJECTED, rejected.status(), () -> "Veto failed for " + command);
                assertEquals(0, hostCalls.get(), () -> "Host action ran despite veto for " + command);
                assertEquals(List.of("BEFORE_VETO"), phases, () -> "Unexpected phases on veto for " + command);
                assertTrue(
                        semanticPhases.isEmpty(),
                        () -> "Unexpected outer semantic phases on veto for " + command + ": " + semanticPhases);
            } finally {
                vReg.close();
            }

            // Phase 2: Admitted
            phases.clear();
            semanticPhases.clear();
            final var allowReg = broker.subscribe(owner.key(), vetoClass, e -> phases.add("BEFORE_VETO"));
            try {
                final EditorCommandResult executed = DeferredSemanticLifecycleScope.withDeferredSemantic(
                        admitted -> rig.semantic.runWithOutcome(
                                CubismOperation.EXECUTE_EDITOR_COMMAND,
                                CubismOperationOrigin.TURBOISM_API,
                                Optional.of(command.id()),
                                admitted::getAsBoolean,
                                Boolean::booleanValue),
                        () -> EditorCommandLifecycleHooks.executeNoArgCommand(rig.hooks, command, () -> {
                            hostCalls.incrementAndGet();
                            phases.add("HOST_ACTION");
                            return new EditorCommandResult(EditorCommandResult.Status.EXECUTED, command.id());
                        }));
                broker.awaitPendingDeliveries(Duration.ofSeconds(2));
                assertEquals(
                        EditorCommandResult.Status.EXECUTED, executed.status(), () -> "Admit failed for " + command);
                assertEquals(1, hostCalls.get(), () -> "Host action did not run for " + command);
                assertEquals(
                        List.of("BEFORE_VETO", "BEFORE", "HOST_ACTION", "ON", "AFTER"),
                        phases,
                        () -> "Unexpected phase order on admit for " + command);
                assertEquals(
                        List.of("SEM_BEFORE", "SEM_ON", "SEM_AFTER"),
                        semanticPhases,
                        () -> "Unexpected outer semantic phases on admit for " + command);
            } finally {
                allowReg.close();
            }
        } finally {
            semBefore.close();
            semOn.close();
            semAfter.close();
            bReg.close();
            oReg.close();
            aReg.close();
        }
    }

    private static CubismPermissionGate writeGate() {
        return new CubismPermissionGate(
                "test.plugin",
                List.of(
                        Stubs.permission(CubismFacadeImpl.MODEL_READ_PERMISSION, "plugin", "test"),
                        Stubs.permission(CubismFacadeImpl.MODEL_WRITE_PERMISSION, "plugin", "test")),
                ignored -> {},
                Clock.systemUTC());
    }

    private static final class VetoGuardedNoArgStubAdapter
            implements EditorCommandAdapter, DeferredSemanticLifecycleScope.VetoGuarded {
        private final EditorCommandLifecycleHooks hooks;
        private final AtomicInteger doClickCalls;

        VetoGuardedNoArgStubAdapter(final EditorCommandLifecycleHooks hooks, final AtomicInteger doClickCalls) {
            this.hooks = hooks;
            this.doClickCalls = doClickCalls;
        }

        @Override
        public Set<EditorCommand> available() {
            return EnumSet.allOf(EditorCommand.class);
        }

        @Override
        public EditorCommandResult execute(final EditorCommand command) {
            return EditorCommandLifecycleHooks.executeNoArgCommand(hooks, command, () -> {
                doClickCalls.incrementAndGet();
                return new EditorCommandResult(EditorCommandResult.Status.EXECUTED, command.id());
            });
        }

        @Override
        public EditorCommandResult execute(final ResolvedEditorFileCommand command) {
            return new EditorCommandResult(
                    EditorCommandResult.Status.EXECUTED, command.command().id());
        }

        @Override
        public EditorCommandResult execute(final EditorParameterizedRequest request) {
            return new EditorCommandResult(EditorCommandResult.Status.EXECUTED, request.commandId());
        }
    }

    private static final class TestRig {
        final SemanticOperationLifecycleCoordinator semantic = new SemanticOperationLifecycleCoordinator();
        final ModelObjectLifecycleEvents modelObjectEvents = new ModelObjectLifecycleEvents();
        final ShapeCopyPasteLifecycleEvents shapeCopyPasteEvents = new ShapeCopyPasteLifecycleEvents();
        final ModelingCommandLifecycleEvents modelingCommandEvents = new ModelingCommandLifecycleEvents();
        final ModelingTempSnapshotLifecycleEvents tempSnapshotEvents = new ModelingTempSnapshotLifecycleEvents();
        final WorkspaceCoordinator workspaceCoordinator = new WorkspaceCoordinator();
        final TextureAtlasLifecycleEvents textureAtlasEvents = new TextureAtlasLifecycleEvents();
        final ProjectFileLifecycleCoordinator projectFileLifecycle = new ProjectFileLifecycleCoordinator();
        final EditorCommandLifecycleEvents editorCommandEvents = new EditorCommandLifecycleEvents();
        final EditorCommandLifecycleHooks hooks;

        TestRig(final RuntimeEventBroker broker) {
            semantic.attachEventBroker(broker);
            modelObjectEvents.attachEventBroker(broker);
            shapeCopyPasteEvents.attachEventBroker(broker);
            modelingCommandEvents.attachEventBroker(broker);
            tempSnapshotEvents.attachEventBroker(broker);
            workspaceCoordinator.attachEventBroker(broker);
            textureAtlasEvents.attachEventBroker(broker);
            projectFileLifecycle.attachEventBroker(broker);
            editorCommandEvents.attachEventBroker(broker);
            hooks = HostEditorCommandLifecycleBinding.hooks(
                    modelObjectEvents,
                    shapeCopyPasteEvents,
                    modelingCommandEvents,
                    tempSnapshotEvents,
                    workspaceCoordinator,
                    textureAtlasEvents,
                    projectFileLifecycle,
                    editorCommandEvents,
                    () -> "test-model");
        }
    }
}
