package dev.turboism.adapter.cubism.command;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.turboism.adapter.cubism.lifecycle.SemanticOperationLifecycleCoordinator;
import dev.turboism.core.event.RuntimeEventBroker;
import dev.turboism.core.runtime.RuntimeScheduler;
import dev.turboism.mapping.verification.VerifiedMemberResolver;
import dev.turboism.permissions.CubismPermissionGate;
import dev.turboism.sdk.cubism.command.EditorBlendShapeRequest;
import dev.turboism.sdk.cubism.command.EditorCanvasSettingsRequest;
import dev.turboism.sdk.cubism.command.EditorCommand;
import dev.turboism.sdk.cubism.command.EditorCommandResult;
import dev.turboism.sdk.cubism.command.EditorConvertIdModelRequest;
import dev.turboism.sdk.cubism.command.EditorCreateYureRequest;
import dev.turboism.sdk.cubism.command.EditorDisplayMultiPasteShapeDialogRequest;
import dev.turboism.sdk.cubism.command.EditorModelingStatisticsRequest;
import dev.turboism.sdk.cubism.command.EditorMorphTargetConstraintEditRequest;
import dev.turboism.sdk.cubism.command.EditorParameterBookmarkSettingRequest;
import dev.turboism.sdk.cubism.command.EditorParameterGroupSettingRequest;
import dev.turboism.sdk.cubism.command.EditorParameterSettingRequest;
import dev.turboism.sdk.cubism.command.EditorParameterizedRequest;
import dev.turboism.sdk.cubism.command.EditorPasteBlendSettingRequest;
import dev.turboism.sdk.cubism.command.EditorShowViewerRequest;
import dev.turboism.sdk.cubism.command.EditorTextureAtlasRequest;
import dev.turboism.sdk.cubism.command.EditorValidateDeformerDialogRequest;
import dev.turboism.sdk.cubism.command.EditorValidateParameterMappingDialogRequest;
import dev.turboism.sdk.cubism.event.CubismOperationEvent;
import dev.turboism.sdk.cubism.event.CubismOperationLifecycleEvent;
import dev.turboism.sdk.cubism.event.CubismOperationOrigin;
import dev.turboism.test.Stubs;
import dev.turboism.testkit.RuntimeTestKit;
import java.time.Clock;
import java.util.List;
import java.util.Set;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.Test;

final class VerifiedExtendedEditorCommandsTest {

    @Test
    void sliceIsolationFailsClosedForAllFourteenExtendedCommandsWhenExtendedResolverIsAbsent() {
        final VerifiedTypedEditorCommandAdapterTest.FakeHost base =
                new VerifiedTypedEditorCommandAdapterTest.FakeHost();
        final VerifiedMemberResolver topMenu = base.resolver("5.3.05");
        final VerifiedEditorCommandAdapter adapter =
                new VerifiedEditorCommandAdapter(topMenu, topMenu, topMenu, null, null, null, null, null, null);

        final List<EditorParameterizedRequest> extendedRequests = List.of(
                new EditorCreateYureRequest(true, "TOP", false),
                new EditorBlendShapeRequest(),
                new EditorTextureAtlasRequest(2048, 2048, "Atlas0"),
                new EditorDisplayMultiPasteShapeDialogRequest(true),
                new EditorPasteBlendSettingRequest(true, 0.5f),
                new EditorParameterBookmarkSettingRequest(true, false, true, 80, 90, 100, false),
                new EditorParameterGroupSettingRequest("ParamGroup1", "Eyes", "Eye parameters"),
                new EditorParameterSettingRequest("ParamAngleX", "Angle X", -30.0f, 0.0f, 30.0f, false),
                new EditorMorphTargetConstraintEditRequest(
                        EditorMorphTargetConstraintEditRequest.Action.CLEAR, null, null, 0.0f, 0.5f),
                new EditorShowViewerRequest(true),
                new EditorValidateDeformerDialogRequest(),
                new EditorValidateParameterMappingDialogRequest(),
                new EditorConvertIdModelRequest(),
                new EditorModelingStatisticsRequest(true));

        for (EditorParameterizedRequest request : extendedRequests) {
            assertEquals(
                    EditorCommandResult.Status.UNAVAILABLE,
                    adapter.execute(request).status(),
                    "Expected UNAVAILABLE without extended slice for " + request.commandId());
        }

        // Base typed commands still execute cleanly when extended slice is absent.
        assertEquals(
                EditorCommandResult.Status.EXECUTED,
                adapter.execute(new EditorCanvasSettingsRequest(1200, 1000)).status());
    }

    @Test
    void parameterizedCommandsNotifySemanticOperationLifecycleCoordinator() throws Exception {
        final RuntimeScheduler scheduler = RuntimeTestKit.scheduler();
        final SemanticOperationLifecycleCoordinator coordinator = new SemanticOperationLifecycleCoordinator();
        try {
            final RuntimeEventBroker broker = new RuntimeEventBroker(scheduler);
            coordinator.attachEventBroker(broker);
            final RuntimeEventBroker.Owner owner = broker.admit("command.parameterized.lifecycle");
            final List<String> phases = new CopyOnWriteArrayList<>();
            final List<CubismOperationEvent> payloads = new CopyOnWriteArrayList<>();
            final CountDownLatch delivered = new CountDownLatch(3);
            broker.subscribe(owner.key(), CubismOperationLifecycleEvent.class, event -> {
                payloads.add(event.operation());
                if (event instanceof CubismOperationLifecycleEvent.Before) {
                    phases.add("BEFORE");
                } else if (event instanceof CubismOperationLifecycleEvent.On) {
                    phases.add("ON");
                } else if (event instanceof CubismOperationLifecycleEvent.After) {
                    phases.add("AFTER");
                }
                delivered.countDown();
            });
            owner.activate();

            final EditorCommandAdapter stubAdapter = new EditorCommandAdapter() {
                @Override
                public Set<EditorCommand> available() {
                    return Set.of();
                }

                @Override
                public EditorCommandResult execute(final EditorCommand command) {
                    return new EditorCommandResult(EditorCommandResult.Status.UNAVAILABLE, command.id());
                }

                @Override
                public EditorCommandResult execute(final ResolvedEditorFileCommand command) {
                    return new EditorCommandResult(
                            EditorCommandResult.Status.UNAVAILABLE,
                            command.command().id());
                }

                @Override
                public EditorCommandResult execute(final EditorParameterizedRequest request) {
                    return new EditorCommandResult(EditorCommandResult.Status.EXECUTED, request.commandId());
                }
            };

            final CubismPermissionGate gate = new CubismPermissionGate(
                    "test.extended",
                    List.of(
                            Stubs.permission(RuntimeEditorCommandService.READ_PERMISSION, "plugin", "read"),
                            Stubs.permission(RuntimeEditorCommandService.WRITE_PERMISSION, "plugin", "write")),
                    ignored -> {},
                    Clock.systemUTC());
            final RuntimeEditorCommandService service = new RuntimeEditorCommandService(
                    stubAdapter, gate, EditorFileCommandResolver.unavailable(), () -> true, coordinator);

            final EditorCommandResult result = service.execute(new EditorTextureAtlasRequest(2048, 2048, "Atlas0"));
            assertEquals(EditorCommandResult.Status.EXECUTED, result.status());
            assertTrue(delivered.await(5, TimeUnit.SECONDS), "Expected BEFORE, ON, and AFTER lifecycle events");
            assertEquals(List.of("BEFORE", "ON", "AFTER"), phases);
            assertTrue(payloads.stream().allMatch(op -> op.origin() == CubismOperationOrigin.TURBOISM_API));
            assertTrue(payloads.stream()
                    .allMatch(op -> "texture.atlas".equals(op.subjectId().orElse(""))));
        } finally {
            scheduler.shutdown();
        }
    }
}
