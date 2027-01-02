package dev.turboism.adapter.cubism.command;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.turboism.adapter.cubism.CubismFacadeImpl;
import dev.turboism.adapter.cubism.command.export.EditorCommandRouting;
import dev.turboism.adapter.cubism.command.modeling.VerifiedConvertIdLifecycleSupport;
import dev.turboism.adapter.cubism.editor.parameter.ParameterStructureLifecycleEvents;
import dev.turboism.adapter.cubism.lifecycle.SemanticOperationLifecycleCoordinator;
import dev.turboism.adapter.cubism.model.ModelObjectLifecycleEvents;
import dev.turboism.adapter.cubism.shapecopypaste.ShapeCopyPasteLifecycleEvents;
import dev.turboism.adapter.host.connect.HostEditorCommandLifecycleBinding;
import dev.turboism.core.event.DeferredSemanticLifecycleScope;
import dev.turboism.core.event.RuntimeEventBroker;
import dev.turboism.core.runtime.RuntimeScheduler;
import dev.turboism.permissions.CubismPermissionGate;
import dev.turboism.sdk.cubism.command.EditorCommand;
import dev.turboism.sdk.cubism.command.EditorCommandResult;
import dev.turboism.sdk.cubism.command.EditorConvertIdModelRequest;
import dev.turboism.sdk.cubism.command.EditorParameterizedCommand;
import dev.turboism.sdk.cubism.command.EditorParameterizedRequest;
import dev.turboism.sdk.cubism.command.EditorPasteBlendSettingRequest;
import dev.turboism.sdk.cubism.command.EditorShowViewerRequest;
import dev.turboism.sdk.cubism.event.CubismOperation;
import dev.turboism.sdk.cubism.event.CubismOperationLifecycleEvent;
import dev.turboism.sdk.cubism.event.CubismOperationOrigin;
import dev.turboism.sdk.cubism.event.ModelObjectLifecycleEvent;
import dev.turboism.sdk.cubism.event.ParameterStructureLifecycleEvent;
import dev.turboism.sdk.cubism.event.ShapeCopyPasteLifecycleEvent;
import dev.turboism.sdk.cubism.id.ParameterId;
import dev.turboism.sdk.cubism.model.ModelObjectKind;
import dev.turboism.sdk.permission.PermissionIds;
import dev.turboism.test.Stubs;
import dev.turboism.testkit.RuntimeTestKit;
import java.time.Clock;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.Test;

/**
 * Verifies unified veto-guarded parameterized command routing, aggregated {@code CONVERT_ID_MODEL}
 * per-scope {@code BeforeVeto}, {@code OPEN_PASTE_BLEND_SETTING_DIALOG} {@link
 * ShapeCopyPasteLifecycleEvent} vetoing, and conditional {@code SHOW_VIEWER} deferred routing.
 */
final class ModelingCommandLifecycleVetoTest {

    @Test
    void editorCommandRoutingMarksAllTwentySixGuardedParameterizedCommandsAndExcludesReadOnlyCommands() {
        final List<EditorParameterizedCommand> guardedCommands = List.of(
                EditorParameterizedCommand.EXTERNAL_APP_SETTING,
                EditorParameterizedCommand.OPEN_PARAMETER_GROUP_SETTING,
                EditorParameterizedCommand.OPEN_PARAMETER_SETTING,
                EditorParameterizedCommand.OPEN_PASTE_BLEND_SETTING_DIALOG,
                EditorParameterizedCommand.OPEN_PARAMETER_BOOKMARK_SETTING,
                EditorParameterizedCommand.DISPLAY_MULTI_PASTE_SHAPE_DIALOG,
                EditorParameterizedCommand.SHOW_MORPH_TARGET_CONSTRAINT_EDIT_DIALOG,
                EditorParameterizedCommand.RESIZE_ARTMESH_WITH_SCALE,
                EditorParameterizedCommand.GENERATE_MESH_IN_MODELING_MODE,
                EditorParameterizedCommand.GENERATE_MESH_IN_MESH_EDITOR_MODE,
                EditorParameterizedCommand.CHANGE_MESH_DRAW_ORDER,
                EditorParameterizedCommand.CHANGE_ALL_MESH_DRAW_ORDER,
                EditorParameterizedCommand.AUTO_CREATE_DEFORMERS,
                EditorParameterizedCommand.ADD_PARAMETER_FOR_ROTATION_DEFORMER,
                EditorParameterizedCommand.AUTO_BLEND_4_CORNER,
                EditorParameterizedCommand.EDIT_EXTENSION_INTERPOLATION,
                EditorParameterizedCommand.INVERSION_OF_MOVEMENT,
                EditorParameterizedCommand.EDIT_REVERSE_ALL_KEYS,
                EditorParameterizedCommand.EDIT_MULTIKEY,
                EditorParameterizedCommand.EDIT_MULTIKEY_FOR_ARTPATH,
                EditorParameterizedCommand.MODEL_SETTING,
                EditorParameterizedCommand.RESIZE_MODEL_DOCUMENT,
                EditorParameterizedCommand.MODELING_REFLECTION,
                EditorParameterizedCommand.CONVERT_ID_MODEL,
                EditorParameterizedCommand.SHOW_VIEWER,
                EditorParameterizedCommand.TEXTURE_ATLAS);

        assertEquals(26, guardedCommands.size());
        for (final EditorParameterizedCommand command : guardedCommands) {
            assertTrue(
                    EditorCommandRouting.isVetoGuardedParameterizedCommand(command),
                    () -> "Expected veto-guarded routing for " + command);
        }

        // Read-only / diagnostic parameterized commands must not be marked veto-guarded.
        assertFalse(EditorCommandRouting.isVetoGuardedParameterizedCommand(
                EditorParameterizedCommand.VALIDATE_DEFORMER_DIALOG));
        assertFalse(EditorCommandRouting.isVetoGuardedParameterizedCommand(
                EditorParameterizedCommand.VALIDATE_PARAMETER_MAPPING_DIALOG));
        assertFalse(
                EditorCommandRouting.isVetoGuardedParameterizedCommand(EditorParameterizedCommand.MODELING_STATISTICS));
    }

    @Test
    void convertIdModelEmitsAggregatedPerScopeBeforeVetoAndBlocksAllWritesWhenAnyScopeIsVetoed() throws Exception {
        final RuntimeScheduler scheduler = RuntimeTestKit.scheduler();
        try {
            final RuntimeEventBroker broker = new RuntimeEventBroker(scheduler);
            final RuntimeEventBroker.Owner owner = broker.admit("dev.example.convertid.veto");
            owner.activate();

            final ModelObjectLifecycleEvents objectEvents = new ModelObjectLifecycleEvents();
            objectEvents.attachEventBroker(broker);
            final ParameterStructureLifecycleEvents paramEvents = new ParameterStructureLifecycleEvents();
            paramEvents.attachEventBroker(broker);
            final SemanticOperationLifecycleCoordinator semantic = new SemanticOperationLifecycleCoordinator();
            semantic.attachEventBroker(broker);

            final AtomicInteger objectVetoes = new AtomicInteger();
            final AtomicInteger paramVetoes = new AtomicInteger();
            final List<String> downstream = new CopyOnWriteArrayList<>();

            broker.subscribe(
                    owner.key(), ModelObjectLifecycleEvent.BeforeVeto.class, e -> objectVetoes.incrementAndGet());
            broker.subscribe(
                    owner.key(), ModelObjectLifecycleEvent.Before.class, e -> downstream.add("OBJ_BEFORE:" + e.kind()));
            broker.subscribe(
                    owner.key(), ModelObjectLifecycleEvent.On.class, e -> downstream.add("OBJ_ON:" + e.kind()));
            broker.subscribe(
                    owner.key(),
                    ModelObjectLifecycleEvent.After.class,
                    e -> downstream.add("OBJ_AFTER:" + e.kind() + ":" + e.succeeded()));
            broker.subscribe(owner.key(), ParameterStructureLifecycleEvent.BeforeVeto.class, e -> {
                paramVetoes.incrementAndGet();
                if (e.operation() == ParameterStructureLifecycleEvent.Operation.RENAME_GROUP) {
                    e.cancel("parameter group rename locked");
                }
            });
            broker.subscribe(
                    owner.key(),
                    ParameterStructureLifecycleEvent.Before.class,
                    e -> downstream.add("PARAM_BEFORE:" + e.operation()));
            broker.subscribe(
                    owner.key(),
                    ParameterStructureLifecycleEvent.On.class,
                    e -> downstream.add("PARAM_ON:" + e.operation()));
            broker.subscribe(
                    owner.key(),
                    ParameterStructureLifecycleEvent.After.class,
                    e -> downstream.add("PARAM_AFTER:" + e.operation() + ":" + e.succeeded()));
            broker.subscribe(
                    owner.key(), CubismOperationLifecycleEvent.Before.class, e -> downstream.add("SEM_BEFORE"));
            broker.subscribe(owner.key(), CubismOperationLifecycleEvent.On.class, e -> downstream.add("SEM_ON"));
            broker.subscribe(owner.key(), CubismOperationLifecycleEvent.After.class, e -> downstream.add("SEM_AFTER"));

            // 22 items across all 6 scopes -> must emit at most 1 BeforeVeto per scope (6 total, never 22).
            final List<PlannedChange> changes = new ArrayList<>();
            for (int i = 0; i < 6; i++) {
                changes.add(new PlannedChange(EditorConvertIdModelRequest.TargetScope.PARAMETER, "Param" + i));
            }
            for (int i = 0; i < 5; i++) {
                changes.add(new PlannedChange(EditorConvertIdModelRequest.TargetScope.PART, "Part" + i));
            }
            for (int i = 0; i < 4; i++) {
                changes.add(new PlannedChange(EditorConvertIdModelRequest.TargetScope.DEFORMER, "Def" + i));
            }
            for (int i = 0; i < 3; i++) {
                changes.add(new PlannedChange(EditorConvertIdModelRequest.TargetScope.ART_MESH, "Mesh" + i));
            }
            for (int i = 0; i < 2; i++) {
                changes.add(new PlannedChange(EditorConvertIdModelRequest.TargetScope.ART_PATH, "Path" + i));
            }
            for (int i = 0; i < 2; i++) {
                changes.add(new PlannedChange(EditorConvertIdModelRequest.TargetScope.PARAMETER_GROUP, "Group" + i));
            }

            final EditorConvertIdModelRequest request = new EditorConvertIdModelRequest(
                    EditorConvertIdModelRequest.Direction.TO_30,
                    Set.of(EditorConvertIdModelRequest.TargetScope.values()));
            final AtomicInteger writeCalls = new AtomicInteger();

            final EditorCommandResult vetoed = DeferredSemanticLifecycleScope.withDeferredSemantic(
                    admitted -> semantic.runWithOutcome(
                            CubismOperation.EXECUTE_EDITOR_COMMAND,
                            CubismOperationOrigin.TURBOISM_API,
                            Optional.of("CONVERT_ID_MODEL"),
                            admitted::getAsBoolean,
                            Boolean::booleanValue),
                    () -> VerifiedConvertIdLifecycleSupport.execute(
                            request,
                            changes,
                            PlannedChange::scope,
                            list -> list.stream()
                                    .map(c -> new ParameterId(c.id()))
                                    .toList(),
                            HostEditorCommandLifecycleBinding.adaptModelObject(objectEvents),
                            VerifiedValidationAndToolsCommandExecutor.adaptParameterStructureLifecycle(paramEvents),
                            "model-1",
                            () -> {
                                writeCalls.incrementAndGet();
                                return new EditorCommandResult(
                                        EditorCommandResult.Status.EXECUTED, request.commandId());
                            }));

            broker.awaitPendingDeliveries(Duration.ofSeconds(2));
            assertEquals(EditorCommandResult.Status.REJECTED, vetoed.status());
            assertEquals(0, writeCalls.get(), "Vetoed CONVERT_ID_MODEL must perform zero writes");
            assertEquals(4, objectVetoes.get(), "Expected exactly 1 BeforeVeto per object scope (4 scopes)");
            assertEquals(2, paramVetoes.get(), "Expected exactly 1 BeforeVeto for PARAMETER and 1 for PARAMETER_GROUP");
            assertTrue(
                    downstream.isEmpty(),
                    "Veto on final scope must prevent all Before/On/After and semantic events: " + downstream);
        } finally {
            scheduler.shutdown();
        }
    }

    @Test
    void convertIdModelAdmittedPathEmitsPerScopeLifecycleAndTriggersDeferredSemantic() throws Exception {
        final RuntimeScheduler scheduler = RuntimeTestKit.scheduler();
        try {
            final RuntimeEventBroker broker = new RuntimeEventBroker(scheduler);
            final RuntimeEventBroker.Owner owner = broker.admit("dev.example.convertid.admit");
            owner.activate();

            final ModelObjectLifecycleEvents objectEvents = new ModelObjectLifecycleEvents();
            objectEvents.attachEventBroker(broker);
            final ParameterStructureLifecycleEvents paramEvents = new ParameterStructureLifecycleEvents();
            paramEvents.attachEventBroker(broker);
            final SemanticOperationLifecycleCoordinator semantic = new SemanticOperationLifecycleCoordinator();
            semantic.attachEventBroker(broker);

            final List<String> trace = new CopyOnWriteArrayList<>();
            broker.subscribe(
                    owner.key(), ModelObjectLifecycleEvent.BeforeVeto.class, e -> trace.add("OBJ_VETO:" + e.kind()));
            broker.subscribe(
                    owner.key(), ModelObjectLifecycleEvent.Before.class, e -> trace.add("OBJ_BEFORE:" + e.kind()));
            broker.subscribe(owner.key(), ModelObjectLifecycleEvent.On.class, e -> trace.add("OBJ_ON:" + e.kind()));
            broker.subscribe(
                    owner.key(),
                    ModelObjectLifecycleEvent.After.class,
                    e -> trace.add("OBJ_AFTER:" + e.kind() + ":" + e.succeeded()));
            broker.subscribe(
                    owner.key(),
                    ParameterStructureLifecycleEvent.BeforeVeto.class,
                    e -> trace.add("PARAM_VETO:" + e.operation()));
            broker.subscribe(
                    owner.key(),
                    ParameterStructureLifecycleEvent.Before.class,
                    e -> trace.add("PARAM_BEFORE:" + e.operation()));
            broker.subscribe(
                    owner.key(),
                    ParameterStructureLifecycleEvent.On.class,
                    e -> trace.add("PARAM_ON:" + e.operation()));
            broker.subscribe(
                    owner.key(),
                    ParameterStructureLifecycleEvent.After.class,
                    e -> trace.add("PARAM_AFTER:" + e.operation() + ":" + e.succeeded()));
            broker.subscribe(owner.key(), CubismOperationLifecycleEvent.Before.class, e -> trace.add("SEM_BEFORE"));
            broker.subscribe(owner.key(), CubismOperationLifecycleEvent.On.class, e -> trace.add("SEM_ON"));
            broker.subscribe(
                    owner.key(),
                    CubismOperationLifecycleEvent.After.class,
                    e -> trace.add("SEM_AFTER:" + e.confirmed()));

            final List<PlannedChange> changes = List.of(
                    new PlannedChange(EditorConvertIdModelRequest.TargetScope.PARAMETER, "ParamAngleX"),
                    new PlannedChange(EditorConvertIdModelRequest.TargetScope.PARAMETER, "ParamAngleY"),
                    new PlannedChange(EditorConvertIdModelRequest.TargetScope.DEFORMER, "D_Head"),
                    new PlannedChange(EditorConvertIdModelRequest.TargetScope.ART_MESH, "M_Eye"));

            final EditorConvertIdModelRequest request = new EditorConvertIdModelRequest(
                    EditorConvertIdModelRequest.Direction.TO_30,
                    Set.of(
                            EditorConvertIdModelRequest.TargetScope.PARAMETER,
                            EditorConvertIdModelRequest.TargetScope.DEFORMER,
                            EditorConvertIdModelRequest.TargetScope.ART_MESH));

            final EditorCommandResult result = DeferredSemanticLifecycleScope.withDeferredSemantic(
                    admitted -> semantic.runWithOutcome(
                            CubismOperation.EXECUTE_EDITOR_COMMAND,
                            CubismOperationOrigin.TURBOISM_API,
                            Optional.of("CONVERT_ID_MODEL"),
                            admitted::getAsBoolean,
                            Boolean::booleanValue),
                    () -> VerifiedConvertIdLifecycleSupport.execute(
                            request,
                            changes,
                            PlannedChange::scope,
                            list -> list.stream()
                                    .map(c -> new ParameterId(c.id()))
                                    .toList(),
                            HostEditorCommandLifecycleBinding.adaptModelObject(objectEvents),
                            VerifiedValidationAndToolsCommandExecutor.adaptParameterStructureLifecycle(paramEvents),
                            "model-1",
                            () -> {
                                trace.add("HOST_WRITE");
                                return new EditorCommandResult(
                                        EditorCommandResult.Status.EXECUTED, request.commandId());
                            }));

            broker.awaitPendingDeliveries(Duration.ofSeconds(2));
            assertEquals(EditorCommandResult.Status.EXECUTED, result.status());
            assertTrue(trace.contains("PARAM_VETO:RENAME_PARAMETER"));
            assertTrue(trace.contains("OBJ_VETO:" + ModelObjectKind.WARP_DEFORMER));
            assertTrue(trace.contains("OBJ_VETO:" + ModelObjectKind.ART_MESH));
            assertTrue(trace.contains("SEM_BEFORE"));
            assertTrue(trace.contains("HOST_WRITE"));
            assertTrue(trace.contains("SEM_ON"));
            assertTrue(trace.contains("SEM_AFTER:true"));
            // All BeforeVeto checks must occur before SEM_BEFORE and HOST_WRITE.
            final int semBeforeIndex = trace.indexOf("SEM_BEFORE");
            assertTrue(trace.indexOf("PARAM_VETO:RENAME_PARAMETER") < semBeforeIndex);
            assertTrue(trace.indexOf("OBJ_VETO:" + ModelObjectKind.WARP_DEFORMER) < semBeforeIndex);
            assertTrue(trace.indexOf("OBJ_VETO:" + ModelObjectKind.ART_MESH) < semBeforeIndex);
            assertTrue(semBeforeIndex < trace.indexOf("HOST_WRITE"));
        } finally {
            scheduler.shutdown();
        }
    }

    @Test
    void pasteBlendSettingVetoBlocksHostWritesAndEmitsZeroDownstreamOrSemanticEvents() throws Exception {
        final RuntimeScheduler scheduler = RuntimeTestKit.scheduler();
        try {
            final RuntimeEventBroker broker = new RuntimeEventBroker(scheduler);
            final RuntimeEventBroker.Owner owner = broker.admit("dev.example.pasteblend.veto");
            owner.activate();

            final ShapeCopyPasteLifecycleEvents shapeEvents = new ShapeCopyPasteLifecycleEvents();
            shapeEvents.attachEventBroker(broker);
            final SemanticOperationLifecycleCoordinator semantic = new SemanticOperationLifecycleCoordinator();
            semantic.attachEventBroker(broker);

            final List<String> downstream = new CopyOnWriteArrayList<>();
            broker.subscribe(owner.key(), ShapeCopyPasteLifecycleEvent.BeforeVeto.class, e -> {
                assertEquals(ShapeCopyPasteLifecycleEvent.Operation.UPDATE_BLEND_SETTINGS, e.operation());
                e.cancel("blend settings locked");
            });
            broker.subscribe(owner.key(), ShapeCopyPasteLifecycleEvent.Before.class, e -> downstream.add("Before"));
            broker.subscribe(owner.key(), ShapeCopyPasteLifecycleEvent.On.class, e -> downstream.add("On"));
            broker.subscribe(owner.key(), ShapeCopyPasteLifecycleEvent.After.class, e -> downstream.add("After"));
            broker.subscribe(
                    owner.key(), CubismOperationLifecycleEvent.Before.class, e -> downstream.add("Semantic:Before"));
            broker.subscribe(owner.key(), CubismOperationLifecycleEvent.On.class, e -> downstream.add("Semantic:On"));
            broker.subscribe(
                    owner.key(), CubismOperationLifecycleEvent.After.class, e -> downstream.add("Semantic:After"));

            final VerifiedParameterSettingsCommandExecutorPasteBlendTest.FakeHost host =
                    new VerifiedParameterSettingsCommandExecutorPasteBlendTest.FakeHost();
            host.v52Data.weight = 0.8f;
            host.v52Data.overwrite = true;
            host.v52State.weight = 0.8f;
            host.v52State.flag = true;

            final VerifiedParameterSettingsCommandExecutor executor = host.executorV52("5.3.05");
            executor.bindShapeCopyPasteLifecycle(HostEditorCommandLifecycleBinding.adaptShapeCopyPaste(shapeEvents));

            final EditorCommandResult result = DeferredSemanticLifecycleScope.withDeferredSemantic(
                    admitted -> semantic.runWithOutcome(
                            CubismOperation.EXECUTE_EDITOR_COMMAND,
                            CubismOperationOrigin.TURBOISM_API,
                            Optional.of("OPEN_PASTE_BLEND_SETTING_DIALOG"),
                            admitted::getAsBoolean,
                            Boolean::booleanValue),
                    () -> executor.execute(new EditorPasteBlendSettingRequest(false, 0.25f), null));

            broker.awaitPendingDeliveries(Duration.ofSeconds(2));
            assertEquals(EditorCommandResult.Status.REJECTED, result.status());
            assertEquals(0.8f, host.v52Data.weight, 1e-4f);
            assertTrue(host.v52Data.overwrite);
            assertEquals(0.8f, host.v52State.weight, 1e-4f);
            assertTrue(host.v52State.flag);
            assertTrue(downstream.isEmpty(), "Vetoed paste blend setting must emit no downstream events");
        } finally {
            scheduler.shutdown();
        }
    }

    @Test
    void showViewerDeferredSemanticRoutingAppliesOnlyWhenReorganizeTrackCursorSettingsIsTrue() throws Exception {
        final RuntimeScheduler scheduler = RuntimeTestKit.scheduler();
        try {
            final RuntimeEventBroker broker = new RuntimeEventBroker(scheduler);
            final RuntimeEventBroker.Owner owner = broker.admit("dev.example.showviewer.routing");
            owner.activate();

            final SemanticOperationLifecycleCoordinator semantic = new SemanticOperationLifecycleCoordinator();
            semantic.attachEventBroker(broker);

            final List<String> semanticEvents = new CopyOnWriteArrayList<>();
            broker.subscribe(
                    owner.key(),
                    CubismOperationLifecycleEvent.Before.class,
                    e -> semanticEvents.add("Before:" + e.operation().operation()));
            broker.subscribe(
                    owner.key(),
                    CubismOperationLifecycleEvent.On.class,
                    e -> semanticEvents.add("On:" + e.operation().operation()));
            broker.subscribe(
                    owner.key(),
                    CubismOperationLifecycleEvent.After.class,
                    e -> semanticEvents.add("After:" + e.operation().operation() + ":" + e.confirmed()));

            final RuntimeEditorCommandService service = new RuntimeEditorCommandService(
                    new StubRejectedParameterizedAdapter(),
                    fullGate(),
                    EditorFileCommandResolver.unavailable(),
                    () -> true,
                    semantic);

            // reorganizeTrackCursorSettings=true -> deferred semantic routing suppresses semantic events on REJECTED.
            final EditorCommandResult vetoedReorg = service.execute(new EditorShowViewerRequest(true));
            broker.awaitPendingDeliveries(Duration.ofSeconds(2));
            assertEquals(EditorCommandResult.Status.REJECTED, vetoedReorg.status());
            assertTrue(
                    semanticEvents.isEmpty(),
                    "Vetoed SHOW_VIEWER(reorganizeTrackCursorSettings=true) must emit zero semantic events");

            // reorganizeTrackCursorSettings=false -> non-deferred launch branch still emits standard semantic wrapper.
            final EditorCommandResult launchResult = service.execute(new EditorShowViewerRequest(false));
            broker.awaitPendingDeliveries(Duration.ofSeconds(2));
            assertEquals(EditorCommandResult.Status.EXECUTED, launchResult.status());
            assertEquals(
                    List.of(
                            "Before:EXECUTE_EDITOR_COMMAND",
                            "On:EXECUTE_EDITOR_COMMAND",
                            "After:EXECUTE_EDITOR_COMMAND:true"),
                    semanticEvents);
        } finally {
            scheduler.shutdown();
        }
    }

    private static CubismPermissionGate fullGate() {
        return new CubismPermissionGate(
                "test.plugin",
                List.of(
                        Stubs.permission(CubismFacadeImpl.MODEL_READ_PERMISSION, "plugin", "test"),
                        Stubs.permission(CubismFacadeImpl.MODEL_WRITE_PERMISSION, "plugin", "test"),
                        Stubs.permission(PermissionIds.TURBOISM_FILE_READ, "plugin", "test"),
                        Stubs.permission(PermissionIds.TURBOISM_FILE_WRITE, "plugin", "test")),
                ignored -> {},
                Clock.systemUTC());
    }

    private record PlannedChange(EditorConvertIdModelRequest.TargetScope scope, String id) {}

    private static final class StubRejectedParameterizedAdapter
            implements EditorCommandAdapter, DeferredSemanticLifecycleScope.VetoGuarded {

        @Override
        public Set<EditorCommand> available() {
            return Set.of();
        }

        @Override
        public EditorCommandResult execute(final EditorCommand command) {
            return new EditorCommandResult(EditorCommandResult.Status.EXECUTED, command.id());
        }

        @Override
        public EditorCommandResult execute(final ResolvedEditorFileCommand command) {
            return new EditorCommandResult(
                    EditorCommandResult.Status.EXECUTED, command.command().id());
        }

        @Override
        public EditorCommandResult execute(final EditorParameterizedRequest request) {
            if (request instanceof EditorShowViewerRequest showViewer && showViewer.reorganizeTrackCursorSettings()) {
                return new EditorCommandResult(EditorCommandResult.Status.REJECTED, request.commandId());
            }
            return new EditorCommandResult(EditorCommandResult.Status.EXECUTED, request.commandId());
        }
    }
}
