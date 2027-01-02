package dev.turboism.adapter.cubism.command;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.turboism.adapter.cubism.archive.RuntimeDocumentArchiveService;
import dev.turboism.adapter.cubism.command.export.ImportLifecycleCoordinator;
import dev.turboism.adapter.cubism.command.export.RuntimeModelExportHooks;
import dev.turboism.adapter.cubism.editor.EditorTestFixtures;
import dev.turboism.adapter.cubism.editor.object.EditorModelObjectLifecycleSupport;
import dev.turboism.adapter.cubism.editor.parameter.ParameterStructureLifecycleEvents;
import dev.turboism.adapter.cubism.lifecycle.ExportLifecycleCoordinator;
import dev.turboism.adapter.cubism.lifecycle.ProjectFileLifecycleCoordinator;
import dev.turboism.adapter.cubism.lifecycle.SemanticOperationLifecycleCoordinator;
import dev.turboism.adapter.cubism.mesh.MeshEditLifecycleEvents;
import dev.turboism.adapter.cubism.model.ModelObjectLifecycleEvents;
import dev.turboism.adapter.cubism.textureatlas.TextureAtlasLifecycleEvents;
import dev.turboism.core.event.DeferredSemanticLifecycleScope;
import dev.turboism.core.event.LifecycleOperationVetoedException;
import dev.turboism.core.event.RuntimeEventBroker;
import dev.turboism.core.runtime.RuntimeScheduler;
import dev.turboism.mapping.verification.TestVerifiedResolvers;
import dev.turboism.mapping.verification.VerifiedMemberResolver;
import dev.turboism.permissions.CubismPermissionGate;
import dev.turboism.sdk.cubism.ProjectContentKind;
import dev.turboism.sdk.cubism.ProjectContentSnapshot;
import dev.turboism.sdk.cubism.ProjectFileOperation;
import dev.turboism.sdk.cubism.ProjectFileOperationType;
import dev.turboism.sdk.cubism.archive.DocumentArchiveLifecycleEvent;
import dev.turboism.sdk.cubism.command.EditorAutoCreateDeformersRequest;
import dev.turboism.sdk.cubism.command.EditorCanvasSettingsRequest;
import dev.turboism.sdk.cubism.command.EditorCommand;
import dev.turboism.sdk.cubism.command.EditorCommandResult;
import dev.turboism.sdk.cubism.command.EditorCsvEncoding;
import dev.turboism.sdk.cubism.command.EditorCsvParameterImportOptions;
import dev.turboism.sdk.cubism.command.EditorExportModelAsPngRequest;
import dev.turboism.sdk.cubism.command.EditorExportModelAsPsdRequest;
import dev.turboism.sdk.cubism.command.EditorExternalAppSettingsRequest;
import dev.turboism.sdk.cubism.command.EditorFileCommand;
import dev.turboism.sdk.cubism.command.EditorFileCommandRequest;
import dev.turboism.sdk.cubism.command.EditorGenerateMeshInMeshEditorModeRequest;
import dev.turboism.sdk.cubism.command.EditorGenerateMeshInModelingModeRequest;
import dev.turboism.sdk.cubism.command.EditorGridSettingsRequest;
import dev.turboism.sdk.cubism.command.EditorModelPartPackageImportOptions;
import dev.turboism.sdk.cubism.command.EditorModelTrackTarget;
import dev.turboism.sdk.cubism.command.EditorModelingStatisticsRequest;
import dev.turboism.sdk.cubism.command.EditorMotionImportOptions;
import dev.turboism.sdk.cubism.command.EditorOverwritePolicy;
import dev.turboism.sdk.cubism.command.EditorParameterGroupSettingRequest;
import dev.turboism.sdk.cubism.command.EditorParameterizedCommand;
import dev.turboism.sdk.cubism.command.EditorParameterizedRequest;
import dev.turboism.sdk.cubism.command.EditorResizeArtMeshWithScaleRequest;
import dev.turboism.sdk.cubism.command.EditorResizeModelRequest;
import dev.turboism.sdk.cubism.command.EditorTextureAtlasRequest;
import dev.turboism.sdk.cubism.event.CubismOperation;
import dev.turboism.sdk.cubism.event.CubismOperationEvent;
import dev.turboism.sdk.cubism.event.CubismOperationLifecycleEvent;
import dev.turboism.sdk.cubism.event.CubismOperationOrigin;
import dev.turboism.sdk.cubism.event.MeshEditLifecycleEvent;
import dev.turboism.sdk.cubism.event.ModelObjectLifecycleEvent;
import dev.turboism.sdk.cubism.event.ParameterStructureLifecycleEvent;
import dev.turboism.sdk.cubism.event.TextureAtlasLifecycleEvent;
import dev.turboism.sdk.cubism.export.ExportLifecycleEvent;
import dev.turboism.sdk.cubism.hook.SemanticOperationHooks;
import dev.turboism.sdk.cubism.id.ArtMeshId;
import dev.turboism.sdk.cubism.model.AutoDeformerSlot;
import dev.turboism.sdk.cubism.model.Color;
import dev.turboism.sdk.cubism.model.ModelObjectKind;
import dev.turboism.sdk.cubism.model.ModelObjectReference;
import dev.turboism.sdk.cubism.modeling.ImportLifecycleEvent;
import dev.turboism.sdk.permission.PermissionIds;
import dev.turboism.sdk.permission.PluginPermission;
import dev.turboism.sdk.ui.UserFileHandle;
import dev.turboism.sdk.ui.UserFileHandleState;
import dev.turboism.sdk.ui.UserFileLifetime;
import dev.turboism.sdk.ui.UserFileMode;
import dev.turboism.test.Stubs;
import dev.turboism.testkit.RuntimeTestKit;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Clock;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class RuntimeEditorCommandServiceTest {
    @Test
    void availabilityFollowsTheAdapterProbeAndScope() {
        final RuntimeEditorCommandService unavailable =
                new RuntimeEditorCommandService(EditorCommandAdapter.unavailable(), gate(List.of()));
        assertFalse(unavailable.isAvailable());

        final RuntimeEditorCommandService live =
                new RuntimeEditorCommandService(adapter(new AtomicInteger()), gate(List.of()));
        assertTrue(live.isAvailable());

        final AtomicBoolean scopeActive = new AtomicBoolean(true);
        final RuntimeEditorCommandService scoped = new RuntimeEditorCommandService(
                adapter(new AtomicInteger()),
                gate(List.of()),
                EditorFileCommandResolver.unavailable(),
                scopeActive::get);
        assertTrue(scoped.isAvailable());
        scopeActive.set(false);
        assertFalse(scoped.isAvailable(), "a sealed plugin scope must report the service unavailable");
    }

    @Test
    void aThrowingAvailabilityProbeReportsUnavailableInsteadOfThrowing() {
        final EditorCommandAdapter probeThrows = new EditorCommandAdapter() {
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
                return new EditorCommandResult(EditorCommandResult.Status.UNAVAILABLE, command.commandId());
            }

            @Override
            public EditorCommandResult execute(final EditorParameterizedRequest command) {
                return new EditorCommandResult(EditorCommandResult.Status.UNAVAILABLE, command.commandId());
            }

            @Override
            public boolean isAvailable() {
                // A delegate mid-teardown can throw here; the service contract
                // is total, so the throw must become "unavailable".
                throw new IllegalStateException("host command surface teardown");
            }
        };
        final RuntimeEditorCommandService service = new RuntimeEditorCommandService(probeThrows, gate(List.of()));
        assertFalse(service.isAvailable(), "a throwing probe is an unavailable host, never an escaping failure");
    }

    @Test
    void deniesBeforeInvokingTheHostAdapter() {
        AtomicInteger calls = new AtomicInteger();
        RuntimeEditorCommandService service = new RuntimeEditorCommandService(adapter(calls), gate(List.of()));

        assertEquals(
                EditorCommandResult.Status.PERMISSION_DENIED,
                service.execute(EditorCommand.NEXT_FRAME).status());
        assertEquals(0, calls.get());
    }

    @Test
    void separatesNavigationFromAuthoringAndFileWrites() {
        AtomicInteger calls = new AtomicInteger();
        RuntimeEditorCommandService readOnly = new RuntimeEditorCommandService(
                adapter(calls),
                gate(List.of(permission(dev.turboism.adapter.cubism.CubismFacadeImpl.MODEL_READ_PERMISSION))));

        assertEquals(
                Set.of(
                        EditorCommand.NEXT_FRAME,
                        EditorCommand.SHOW_FULL_WORKSPACE,
                        EditorCommand.SHOW_PARAMETER_PALETTE,
                        EditorCommand.OPEN_ABOUT),
                readOnly.available());
        assertEquals(
                EditorCommandResult.Status.EXECUTED,
                readOnly.execute(EditorCommand.NEXT_FRAME).status());
        assertEquals(
                EditorCommandResult.Status.PERMISSION_DENIED,
                readOnly.execute(EditorCommand.DELETE).status());
        assertEquals(1, calls.get());

        RuntimeEditorCommandService modelWriter = new RuntimeEditorCommandService(
                adapter(calls),
                gate(List.of(
                        permission(dev.turboism.adapter.cubism.CubismFacadeImpl.MODEL_READ_PERMISSION),
                        permission(dev.turboism.adapter.cubism.CubismFacadeImpl.MODEL_WRITE_PERMISSION))));
        assertEquals(
                EditorCommandResult.Status.PERMISSION_DENIED,
                modelWriter.execute(EditorCommand.SAVE).status());

        RuntimeEditorCommandService fileWriter = new RuntimeEditorCommandService(
                adapter(calls),
                gate(List.of(
                        permission(dev.turboism.adapter.cubism.CubismFacadeImpl.MODEL_WRITE_PERMISSION),
                        permission(dev.turboism.sdk.permission.PermissionIds.TURBOISM_FILE_WRITE))));
        assertEquals(
                EditorCommandResult.Status.EXECUTED,
                fileWriter.execute(EditorCommand.SAVE).status());
    }

    @Test
    void allFileExportCommandsPublishExportLifecycleAndHonorBeforeVetoShortCircuit() throws Exception {
        final List<EditorFileCommand> exportCommands = List.of(
                EditorFileCommand.EXPORT_EMBEDDED_MODEL,
                EditorFileCommand.EXPORT_AS_TEMPLATE,
                EditorFileCommand.EXPORT_MOTION,
                EditorFileCommand.EXPORT_PHYSICS_SETTINGS,
                EditorFileCommand.EXPORT_VIDEO,
                EditorFileCommand.EXPORT_ANIMATED_GIF,
                EditorFileCommand.EXPORT_PNG_SEQUENCE,
                EditorFileCommand.EXPORT_COLLECTED_ANIMATION,
                EditorFileCommand.EXPORT_MODEL_PART_PACKAGE);

        for (final EditorFileCommand command : exportCommands) {
            final RuntimeScheduler scheduler = RuntimeTestKit.scheduler();
            try {
                final RuntimeEventBroker broker = new RuntimeEventBroker(scheduler);
                final SemanticOperationLifecycleCoordinator semantic = new SemanticOperationLifecycleCoordinator();
                semantic.attachEventBroker(broker);
                final ExportLifecycleCoordinator exportLifecycle = new ExportLifecycleCoordinator(broker);

                final List<String> exportPhases = new CopyOnWriteArrayList<>();
                final List<String> semanticPhases = new CopyOnWriteArrayList<>();
                final AtomicBoolean shouldVeto = new AtomicBoolean(true);
                final CountDownLatch allowedSettled = new CountDownLatch(1);
                final var vetoOwner = broker.pluginOwner("test.veto");
                final var obsOwner = broker.pluginOwner("test.obs");
                final var semOwner = broker.pluginOwner("test.sem");

                broker.subscribe(vetoOwner, ExportLifecycleEvent.BeforeVeto.class, e -> {
                    exportPhases.add("BeforeVeto:" + e.descriptor().kind());
                    if (shouldVeto.get()) {
                        e.cancel("blocked-" + command.id());
                    }
                });
                broker.subscribe(obsOwner, ExportLifecycleEvent.Before.class, e -> exportPhases.add("Before"));
                broker.subscribe(obsOwner, ExportLifecycleEvent.On.class, e -> exportPhases.add("On"));
                broker.subscribe(obsOwner, ExportLifecycleEvent.After.class, e -> {
                    exportPhases.add("After:" + e.succeeded());
                    allowedSettled.countDown();
                });
                broker.subscribe(
                        semOwner, CubismOperationLifecycleEvent.Before.class, e -> semanticPhases.add("SemBefore"));
                broker.subscribe(semOwner, CubismOperationLifecycleEvent.On.class, e -> semanticPhases.add("SemOn"));
                broker.subscribe(
                        semOwner, CubismOperationLifecycleEvent.After.class, e -> semanticPhases.add("SemAfter"));

                final AtomicInteger adapterCalls = new AtomicInteger();
                final EditorFileCommandResolver resolver = req -> new ResolvedEditorFileCommand(
                        req.command(), Path.of("/tmp/secret/output.bin"), req.overwritePolicy());
                final RuntimeEditorCommandService service = new RuntimeEditorCommandService(
                        adapter(adapterCalls),
                        gate(List.of(
                                permission(dev.turboism.adapter.cubism.CubismFacadeImpl.MODEL_READ_PERMISSION),
                                permission(dev.turboism.adapter.cubism.CubismFacadeImpl.MODEL_WRITE_PERMISSION),
                                permission(PermissionIds.TURBOISM_FILE_READ),
                                permission(PermissionIds.TURBOISM_FILE_WRITE),
                                permission(PermissionIds.TURBOISM_PROCESS))),
                        resolver,
                        () -> true,
                        semantic,
                        exportLifecycle,
                        () -> new RuntimeEditorCommandService.ExportIdentity(
                                Optional.of("doc-x"), Optional.of("model-x")));

                final boolean bundleGrant = command == EditorFileCommand.EXPORT_EMBEDDED_MODEL
                        || command == EditorFileCommand.EXPORT_PNG_SEQUENCE;
                final EditorFileCommandRequest request = new EditorFileCommandRequest(
                        command,
                        handle(UserFileMode.WRITE, "output.bin", bundleGrant),
                        EditorOverwritePolicy.REPLACE_EXISTING);

                // 1. Vetoed path: REJECTED, adapter never invoked, zero subsequent export or semantic events.
                final EditorCommandResult vetoed = service.execute(request);
                assertEquals(EditorCommandResult.Status.REJECTED, vetoed.status(), command.id());
                assertEquals(0, adapterCalls.get(), command.id());
                assertEquals(1, exportPhases.size(), command.id());
                assertTrue(semanticPhases.isEmpty(), command.id());

                // 2. Allowed path: EXECUTED, all four export phases published.
                exportPhases.clear();
                shouldVeto.set(false);
                final EditorCommandResult executed = service.execute(request);
                assertEquals(EditorCommandResult.Status.EXECUTED, executed.status(), command.id());
                assertEquals(1, adapterCalls.get(), command.id());
                assertTrue(allowedSettled.await(2, TimeUnit.SECONDS), command.id());
                assertEquals(4, exportPhases.size(), command.id());
                assertEquals("Before", exportPhases.get(1));
                assertEquals("On", exportPhases.get(2));
                assertEquals("After:true", exportPhases.get(3));
            } finally {
                scheduler.shutdown();
            }
        }
    }

    @Test
    void everyExportFileAndParameterizedCommandMapsToAnExportLifecycleKind() {
        for (final EditorFileCommand command : EditorFileCommand.values()) {
            final ExportLifecycleEvent.Kind mapped = RuntimeEditorCommandService.exportKindOf(command);
            if (command.name().contains("EXPORT")) {
                assertTrue(
                        mapped != null,
                        () -> "Export file command must map to an ExportLifecycleEvent.Kind: " + command);
            } else {
                assertTrue(
                        mapped == null,
                        () -> "Non-export file command must not map to an ExportLifecycleEvent.Kind: " + command);
            }
        }
        assertEquals(
                ExportLifecycleEvent.Kind.MODEL_PART_PACKAGE,
                RuntimeEditorCommandService.exportKindOf(EditorFileCommand.EXPORT_MODEL_PART_PACKAGE));

        for (final EditorParameterizedCommand command : EditorParameterizedCommand.values()) {
            final ExportLifecycleEvent.Kind mapped = RuntimeEditorCommandService.exportKindOf(command);
            if (command.name().startsWith("EXPORT_")) {
                assertTrue(
                        mapped != null,
                        () -> "Export parameterized command must map to an ExportLifecycleEvent.Kind: " + command);
            } else {
                assertTrue(
                        mapped == null,
                        () -> "Non-export parameterized command must not map to an ExportLifecycleEvent.Kind: "
                                + command);
            }
        }
    }

    @Test
    void allParameterizedExportCommandsPublishExportLifecycleAndHonorBeforeVetoShortCircuit() throws Exception {
        final UserFileHandle writeHandle = handle(UserFileMode.WRITE, "frame.png", false);
        final List<EditorParameterizedRequest> requests = List.of(
                new EditorExportModelAsPngRequest(writeHandle, EditorOverwritePolicy.REPLACE_EXISTING, 512, 512),
                new EditorExportModelAsPsdRequest(writeHandle, EditorOverwritePolicy.REPLACE_EXISTING, 512, 512));

        for (final EditorParameterizedRequest request : requests) {
            final RuntimeScheduler scheduler = RuntimeTestKit.scheduler();
            try {
                final RuntimeEventBroker broker = new RuntimeEventBroker(scheduler);
                final SemanticOperationLifecycleCoordinator semantic = new SemanticOperationLifecycleCoordinator();
                semantic.attachEventBroker(broker);
                final ExportLifecycleCoordinator exportLifecycle = new ExportLifecycleCoordinator(broker);

                final List<String> exportPhases = new CopyOnWriteArrayList<>();
                final List<String> semanticPhases = new CopyOnWriteArrayList<>();
                final AtomicBoolean shouldVeto = new AtomicBoolean(true);
                final CountDownLatch allowedSettled = new CountDownLatch(1);
                final var vetoOwner = broker.pluginOwner("test.veto");
                final var obsOwner = broker.pluginOwner("test.obs");
                final var semOwner = broker.pluginOwner("test.sem");

                broker.subscribe(vetoOwner, ExportLifecycleEvent.BeforeVeto.class, e -> {
                    exportPhases.add("BeforeVeto:" + e.descriptor().origin());
                    if (shouldVeto.get()) {
                        e.cancel("blocked-" + request.commandId());
                    }
                });
                broker.subscribe(obsOwner, ExportLifecycleEvent.Before.class, e -> exportPhases.add("Before"));
                broker.subscribe(obsOwner, ExportLifecycleEvent.On.class, e -> exportPhases.add("On"));
                broker.subscribe(obsOwner, ExportLifecycleEvent.After.class, e -> {
                    exportPhases.add("After:" + e.succeeded());
                    allowedSettled.countDown();
                });
                broker.subscribe(
                        semOwner, CubismOperationLifecycleEvent.Before.class, e -> semanticPhases.add("SemBefore"));

                final AtomicInteger adapterCalls = new AtomicInteger();
                final EditorFileCommandResolver writeTargetResolver = new EditorFileCommandResolver() {
                    @Override
                    public ResolvedEditorFileCommand resolve(final EditorFileCommandRequest req) {
                        return null;
                    }

                    @Override
                    public Path resolveWriteTarget(
                            final UserFileHandle file, final EditorOverwritePolicy overwritePolicy) {
                        return Path.of("/tmp/secret/" + file.displayName());
                    }
                };
                final RuntimeEditorCommandService service = new RuntimeEditorCommandService(
                        adapter(adapterCalls),
                        fullFileAndModelGate(),
                        writeTargetResolver,
                        () -> true,
                        semantic,
                        exportLifecycle,
                        () -> new RuntimeEditorCommandService.ExportIdentity(
                                Optional.of("doc-p"), Optional.of("model-p")));

                // 1. Vetoed path.
                final EditorCommandResult vetoed = service.execute(request);
                assertEquals(EditorCommandResult.Status.REJECTED, vetoed.status(), request.commandId());
                assertEquals(0, adapterCalls.get(), request.commandId());
                assertEquals(List.of("BeforeVeto:SDK_PARAMETERIZED_COMMAND"), exportPhases, request.commandId());
                assertTrue(semanticPhases.isEmpty(), request.commandId());

                // 2. Allowed path.
                exportPhases.clear();
                shouldVeto.set(false);
                final EditorCommandResult executed = service.execute(request);
                assertEquals(EditorCommandResult.Status.EXECUTED, executed.status(), request.commandId());
                assertEquals(1, adapterCalls.get(), request.commandId());
                assertTrue(allowedSettled.await(2, TimeUnit.SECONDS), request.commandId());
                assertEquals(
                        List.of("BeforeVeto:SDK_PARAMETERIZED_COMMAND", "Before", "On", "After:true"),
                        exportPhases,
                        request.commandId());
            } finally {
                scheduler.shutdown();
            }
        }
    }

    @Test
    void gatesClosedExternalAndRuntimeResourcesWithoutExposingUrisOrPaths() {
        AtomicInteger calls = new AtomicInteger();
        RuntimeEditorCommandService readOnly = new RuntimeEditorCommandService(
                adapter(calls),
                gate(List.of(permission(dev.turboism.adapter.cubism.CubismFacadeImpl.MODEL_READ_PERMISSION))));

        assertEquals(
                EditorCommandResult.Status.PERMISSION_DENIED,
                readOnly.execute(EditorCommand.OPEN_MANUAL_PAGE).status());
        assertEquals(
                EditorCommandResult.Status.PERMISSION_DENIED,
                readOnly.execute(EditorCommand.OPEN_LOG_FILE).status());
        assertEquals(
                EditorCommandResult.Status.EXECUTED,
                readOnly.execute(EditorCommand.OPEN_ABOUT).status());

        RuntimeEditorCommandService admitted = new RuntimeEditorCommandService(
                adapter(calls),
                gate(List.of(
                        permission(dev.turboism.adapter.cubism.CubismFacadeImpl.MODEL_READ_PERMISSION),
                        permission(dev.turboism.sdk.permission.PermissionIds.TURBOISM_NETWORK),
                        permission(dev.turboism.sdk.permission.PermissionIds.TURBOISM_PROCESS))));
        assertEquals(
                EditorCommandResult.Status.EXECUTED,
                admitted.execute(EditorCommand.OPEN_MANUAL_PAGE).status());
        assertEquals(
                EditorCommandResult.Status.EXECUTED,
                admitted.execute(EditorCommand.OPEN_LOG_FILE).status());
    }

    @Test
    void resizeModelRequiresModelWriteAndSanitizesAdapterFailures() {
        AtomicInteger calls = new AtomicInteger();
        EditorResizeModelRequest request = new EditorResizeModelRequest(100);
        RuntimeEditorCommandService denied = new RuntimeEditorCommandService(
                adapter(calls),
                gate(List.of(permission(dev.turboism.adapter.cubism.CubismFacadeImpl.MODEL_READ_PERMISSION))));
        assertEquals(
                EditorCommandResult.Status.PERMISSION_DENIED,
                denied.execute(request).status());
        assertEquals(0, calls.get());

        RuntimeEditorCommandService allowed = new RuntimeEditorCommandService(
                adapter(calls),
                gate(List.of(permission(dev.turboism.adapter.cubism.CubismFacadeImpl.MODEL_WRITE_PERMISSION))));
        assertEquals(
                EditorCommandResult.Status.EXECUTED, allowed.execute(request).status());
        assertEquals(1, calls.get());
    }

    @Test
    void separatesUiGridSettingsFromAuthoringCanvasSettings() {
        AtomicInteger calls = new AtomicInteger();
        RuntimeEditorCommandService readOnly = new RuntimeEditorCommandService(
                adapter(calls),
                gate(List.of(permission(dev.turboism.adapter.cubism.CubismFacadeImpl.MODEL_READ_PERMISSION))));
        assertEquals(
                EditorCommandResult.Status.EXECUTED,
                readOnly.execute(new EditorGridSettingsRequest(50, new Color(0.5f, 0.5f, 0.5f, 1.0f)))
                        .status());
        assertEquals(
                EditorCommandResult.Status.PERMISSION_DENIED,
                readOnly.execute(new EditorCanvasSettingsRequest(1000, 1000)).status());
        assertEquals(1, calls.get());
    }

    @Test
    void treatsModelingStatisticsAsUiConfiguration() {
        AtomicInteger calls = new AtomicInteger();
        RuntimeEditorCommandService service = new RuntimeEditorCommandService(
                adapter(calls),
                gate(List.of(permission(dev.turboism.adapter.cubism.CubismFacadeImpl.MODEL_READ_PERMISSION))));
        assertEquals(
                EditorCommandResult.Status.EXECUTED,
                service.execute(new EditorModelingStatisticsRequest(true)).status());
        assertEquals(1, calls.get());
    }

    @Test
    void externalAppSettingsRequireNetworkAndProcessPermissions() {
        AtomicInteger calls = new AtomicInteger();
        EditorExternalAppSettingsRequest request = new EditorExternalAppSettingsRequest(22033, false);
        RuntimeEditorCommandService networkOnly = new RuntimeEditorCommandService(
                adapter(calls), gate(List.of(permission(dev.turboism.sdk.permission.PermissionIds.TURBOISM_NETWORK))));
        assertEquals(
                EditorCommandResult.Status.PERMISSION_DENIED,
                networkOnly.execute(request).status());
        assertEquals(0, calls.get());

        RuntimeEditorCommandService admitted = new RuntimeEditorCommandService(
                adapter(calls),
                gate(List.of(
                        permission(dev.turboism.sdk.permission.PermissionIds.TURBOISM_NETWORK),
                        permission(dev.turboism.sdk.permission.PermissionIds.TURBOISM_PROCESS))));
        assertEquals(
                EditorCommandResult.Status.EXECUTED, admitted.execute(request).status());
        assertEquals(1, calls.get());
    }

    @Test
    void wave1ModelingAndAnimationRequireModelWriteOnly() {
        AtomicInteger calls = new AtomicInteger();
        var reflect = new dev.turboism.sdk.cubism.command.EditorModelingReflectionRequest(
                dev.turboism.sdk.cubism.command.EditorModelingReflectionRequest.Axis.HORIZONTAL);
        var newAnim = new dev.turboism.sdk.cubism.command.EditorNewAnimationRequest("Scene 1");

        RuntimeEditorCommandService readOnly = new RuntimeEditorCommandService(
                adapter(calls),
                gate(List.of(permission(dev.turboism.adapter.cubism.CubismFacadeImpl.MODEL_READ_PERMISSION))));
        assertEquals(
                EditorCommandResult.Status.PERMISSION_DENIED,
                readOnly.execute(reflect).status());
        assertEquals(
                EditorCommandResult.Status.PERMISSION_DENIED,
                readOnly.execute(newAnim).status());
        assertEquals(0, calls.get());

        RuntimeEditorCommandService writer = new RuntimeEditorCommandService(
                adapter(calls),
                gate(List.of(permission(dev.turboism.adapter.cubism.CubismFacadeImpl.MODEL_WRITE_PERMISSION))));
        assertEquals(
                EditorCommandResult.Status.EXECUTED, writer.execute(reflect).status());
        assertEquals(
                EditorCommandResult.Status.EXECUTED, writer.execute(newAnim).status());
        assertEquals(2, calls.get());
    }

    @Test
    void wave1ExportsRequireModelReadAndFileWriteAndResolveWriteGrants() {
        AtomicInteger calls = new AtomicInteger();
        var png = new dev.turboism.sdk.cubism.command.EditorExportModelAsPngRequest(
                handle(UserFileMode.WRITE, "out.png", false), EditorOverwritePolicy.REJECT_EXISTING, 512, 512);
        var psd = new dev.turboism.sdk.cubism.command.EditorExportModelAsPsdRequest(
                handle(UserFileMode.WRITE, "out.psd", false), EditorOverwritePolicy.REPLACE_EXISTING, 512, 512);

        RuntimeEditorCommandService readOnly = new RuntimeEditorCommandService(
                adapter(calls),
                gate(List.of(permission(dev.turboism.adapter.cubism.CubismFacadeImpl.MODEL_READ_PERMISSION))));
        assertEquals(
                EditorCommandResult.Status.PERMISSION_DENIED,
                readOnly.execute(png).status());
        assertEquals(
                EditorCommandResult.Status.PERMISSION_DENIED,
                readOnly.execute(psd).status());

        RuntimeEditorCommandService fileWriteOnly = new RuntimeEditorCommandService(
                adapter(calls), gate(List.of(permission(PermissionIds.TURBOISM_FILE_WRITE))));
        assertEquals(
                EditorCommandResult.Status.PERMISSION_DENIED,
                fileWriteOnly.execute(png).status());
        assertEquals(0, calls.get());

        EditorFileCommandResolver resolver = new EditorFileCommandResolver() {
            @Override
            public ResolvedEditorFileCommand resolve(final EditorFileCommandRequest request) {
                return null;
            }

            @Override
            public Path resolveWriteTarget(final UserFileHandle file, final EditorOverwritePolicy overwritePolicy) {
                return Path.of("/tmp/" + file.displayName());
            }
        };
        RuntimeEditorCommandService exporter = new RuntimeEditorCommandService(
                adapter(calls),
                gate(List.of(
                        permission(dev.turboism.adapter.cubism.CubismFacadeImpl.MODEL_READ_PERMISSION),
                        permission(PermissionIds.TURBOISM_FILE_WRITE))),
                resolver);
        assertEquals(EditorCommandResult.Status.EXECUTED, exporter.execute(png).status());
        assertEquals(EditorCommandResult.Status.EXECUTED, exporter.execute(psd).status());
        assertEquals(2, calls.get());

        RuntimeEditorCommandService rejecting = new RuntimeEditorCommandService(
                adapter(calls),
                gate(List.of(
                        permission(dev.turboism.adapter.cubism.CubismFacadeImpl.MODEL_READ_PERMISSION),
                        permission(PermissionIds.TURBOISM_FILE_WRITE))),
                EditorFileCommandResolver.unavailable());
        assertEquals(EditorCommandResult.Status.REJECTED, rejecting.execute(png).status());
        assertEquals(2, calls.get());
    }

    @Test
    void openingRequiresModelWriteBeforeResolvingTheHandle() {
        AtomicInteger calls = new AtomicInteger();
        AtomicInteger resolutions = new AtomicInteger();
        var service = new RuntimeEditorCommandService(
                adapter(calls),
                gate(List.of(
                        permission(dev.turboism.adapter.cubism.CubismFacadeImpl.MODEL_READ_PERMISSION),
                        permission(dev.turboism.sdk.permission.PermissionIds.TURBOISM_FILE_READ))),
                request -> {
                    resolutions.incrementAndGet();
                    throw new AssertionError("must not consume handle");
                });
        var request = new EditorFileCommandRequest(
                EditorFileCommand.OPEN, handle(UserFileMode.READ), EditorOverwritePolicy.REJECT_EXISTING);
        assertEquals(
                EditorCommandResult.Status.PERMISSION_DENIED,
                service.execute(request).status());
        assertEquals(0, resolutions.get());
        assertEquals(0, calls.get());
    }

    @Test
    void replaceModelCommandsRequireModelWriteInAdditionToFileRead() {
        for (EditorFileCommand command :
                List.of(EditorFileCommand.REPLACE_MODEL, EditorFileCommand.REPLACE_MODEL_RESOURCE)) {
            AtomicInteger calls = new AtomicInteger();
            AtomicInteger resolutions = new AtomicInteger();
            var readOnlyService = new RuntimeEditorCommandService(
                    adapter(calls),
                    gate(List.of(
                            permission(dev.turboism.adapter.cubism.CubismFacadeImpl.MODEL_READ_PERMISSION),
                            permission(PermissionIds.TURBOISM_FILE_READ))),
                    request -> {
                        resolutions.incrementAndGet();
                        return new ResolvedEditorFileCommand(
                                request.command(), Path.of("fixture.cmo3"), request.overwritePolicy());
                    });
            var request = new EditorFileCommandRequest(
                    command, handle(UserFileMode.READ), EditorOverwritePolicy.REJECT_EXISTING);
            assertEquals(
                    EditorCommandResult.Status.PERMISSION_DENIED,
                    readOnlyService.execute(request).status(),
                    command.id() + " must require cubism.write");
            assertEquals(0, resolutions.get(), command.id() + " must not consume file handle on permission denial");
            assertEquals(0, calls.get());

            var writeService = new RuntimeEditorCommandService(
                    adapter(calls),
                    gate(List.of(
                            permission(dev.turboism.adapter.cubism.CubismFacadeImpl.MODEL_READ_PERMISSION),
                            permission(dev.turboism.adapter.cubism.CubismFacadeImpl.MODEL_WRITE_PERMISSION),
                            permission(PermissionIds.TURBOISM_FILE_READ))),
                    req -> new ResolvedEditorFileCommand(
                            req.command(), Path.of("fixture.cmo3"), req.overwritePolicy()));
            assertEquals(
                    EditorCommandResult.Status.EXECUTED,
                    writeService.execute(request).status(),
                    command.id() + " must execute when cubism.write and file.read are granted");
            assertEquals(1, calls.get());
        }
    }

    @Test
    void csvImportCommandsRequireModelWriteInAdditionToFileRead() {
        for (EditorFileCommand command :
                List.of(EditorFileCommand.CSV_IMPORT_MODEL_IDS, EditorFileCommand.CSV_IMPORT_MODEL_IDS_PARAMETER)) {
            AtomicInteger calls = new AtomicInteger();
            AtomicInteger resolutions = new AtomicInteger();
            var readOnlyService = new RuntimeEditorCommandService(
                    adapter(calls),
                    gate(List.of(
                            permission(dev.turboism.adapter.cubism.CubismFacadeImpl.MODEL_READ_PERMISSION),
                            permission(PermissionIds.TURBOISM_FILE_READ))),
                    request -> {
                        resolutions.incrementAndGet();
                        return new ResolvedEditorFileCommand(
                                request.command(), Path.of("fixture.csv"), request.overwritePolicy());
                    });
            var request = new EditorFileCommandRequest(
                    command, handle(UserFileMode.READ, "fixture.csv", false), EditorOverwritePolicy.REJECT_EXISTING);
            assertEquals(
                    EditorCommandResult.Status.PERMISSION_DENIED,
                    readOnlyService.execute(request).status(),
                    command.id() + " must require cubism.write");
            assertEquals(0, resolutions.get(), command.id() + " must not consume file handle on permission denial");
            assertEquals(0, calls.get());

            var writeService = new RuntimeEditorCommandService(
                    adapter(calls),
                    gate(List.of(
                            permission(dev.turboism.adapter.cubism.CubismFacadeImpl.MODEL_READ_PERMISSION),
                            permission(dev.turboism.adapter.cubism.CubismFacadeImpl.MODEL_WRITE_PERMISSION),
                            permission(PermissionIds.TURBOISM_FILE_READ))),
                    req -> new ResolvedEditorFileCommand(req.command(), Path.of("fixture.csv"), req.overwritePolicy()));
            assertEquals(
                    EditorCommandResult.Status.EXECUTED,
                    writeService.execute(request).status(),
                    command.id() + " must execute when cubism.write and file.read are granted");
            assertEquals(1, calls.get());
        }
    }

    @Test
    void documentMutatingImportCommandsRequireModelWriteInAdditionToFileRead() {
        for (EditorFileCommand command : List.of(
                EditorFileCommand.IMPORT_SCENE_FROM_ANIMATION,
                EditorFileCommand.MODELING_TEMPLATE,
                EditorFileCommand.IMPORT_MOTION)) {
            AtomicInteger calls = new AtomicInteger();
            AtomicInteger resolutions = new AtomicInteger();
            var readOnlyService = new RuntimeEditorCommandService(
                    adapter(calls),
                    gate(List.of(
                            permission(dev.turboism.adapter.cubism.CubismFacadeImpl.MODEL_READ_PERMISSION),
                            permission(PermissionIds.TURBOISM_FILE_READ))),
                    request -> {
                        resolutions.incrementAndGet();
                        return new ResolvedEditorFileCommand(
                                request.command(), Path.of("fixture.bin"), request.overwritePolicy());
                    });
            var request = new EditorFileCommandRequest(
                    command, handle(UserFileMode.READ, "fixture.bin", false), EditorOverwritePolicy.REJECT_EXISTING);
            assertEquals(
                    EditorCommandResult.Status.PERMISSION_DENIED,
                    readOnlyService.execute(request).status(),
                    command.id() + " must require cubism.write");
            assertEquals(0, resolutions.get(), command.id() + " must not consume file handle on permission denial");
            assertEquals(0, calls.get());

            var writeService = new RuntimeEditorCommandService(
                    adapter(calls),
                    gate(List.of(
                            permission(dev.turboism.adapter.cubism.CubismFacadeImpl.MODEL_READ_PERMISSION),
                            permission(dev.turboism.adapter.cubism.CubismFacadeImpl.MODEL_WRITE_PERMISSION),
                            permission(PermissionIds.TURBOISM_FILE_READ))),
                    req -> new ResolvedEditorFileCommand(req.command(), Path.of("fixture.bin"), req.overwritePolicy()));
            assertEquals(
                    EditorCommandResult.Status.EXECUTED,
                    writeService.execute(request).status(),
                    command.id() + " must execute when cubism.write and file.read are granted");
            assertEquals(1, calls.get());
        }
    }

    @Test
    void everyEditorFileCommandDeclaresExpectedPermissionSet() {
        for (final EditorFileCommand command : EditorFileCommand.values()) {
            final Set<String> required = RuntimeEditorCommandService.filePermissions(command);
            if (command.mode() == UserFileMode.READ) {
                assertEquals(
                        Set.of(
                                RuntimeEditorCommandService.WRITE_PERMISSION,
                                RuntimeEditorCommandService.READ_PERMISSION,
                                PermissionIds.TURBOISM_FILE_READ),
                        required,
                        () -> "READ file command must require model write, model read, and file read: " + command);
            } else if (command == EditorFileCommand.EXPORT_VIDEO) {
                assertEquals(
                        Set.of(
                                PermissionIds.TURBOISM_PROCESS,
                                RuntimeEditorCommandService.WRITE_PERMISSION,
                                PermissionIds.TURBOISM_FILE_WRITE),
                        required,
                        () -> "EXPORT_VIDEO must require process, model write, and file write: " + command);
            } else {
                assertEquals(
                        Set.of(RuntimeEditorCommandService.WRITE_PERMISSION, PermissionIds.TURBOISM_FILE_WRITE),
                        required,
                        () -> "WRITE file command must require model write and file write: " + command);
            }
        }
    }

    @Test
    void fileRequestsRequireModelAndMatchingFilePermission() {
        AtomicInteger calls = new AtomicInteger();
        EditorFileCommandRequest open = new EditorFileCommandRequest(
                EditorFileCommand.OPEN, handle(UserFileMode.READ), EditorOverwritePolicy.REJECT_EXISTING);
        RuntimeEditorCommandService denied = new RuntimeEditorCommandService(
                adapter(calls),
                gate(List.of(permission(dev.turboism.adapter.cubism.CubismFacadeImpl.MODEL_READ_PERMISSION))));
        assertEquals(
                EditorCommandResult.Status.PERMISSION_DENIED,
                denied.execute(open).status());
        assertEquals(0, calls.get());

        RuntimeEditorCommandService allowed = new RuntimeEditorCommandService(
                adapter(calls),
                gate(List.of(
                        permission(dev.turboism.adapter.cubism.CubismFacadeImpl.MODEL_READ_PERMISSION),
                        permission(dev.turboism.adapter.cubism.CubismFacadeImpl.MODEL_WRITE_PERMISSION),
                        permission(dev.turboism.sdk.permission.PermissionIds.TURBOISM_FILE_READ))),
                request -> new ResolvedEditorFileCommand(
                        request.command(), java.nio.file.Path.of("fixture.cmo3"), request.overwritePolicy()));
        assertEquals(EditorCommandResult.Status.EXECUTED, allowed.execute(open).status());
        assertEquals(1, calls.get());

        RuntimeEditorCommandService rejecting = new RuntimeEditorCommandService(
                adapter(calls),
                gate(List.of(
                        permission(dev.turboism.adapter.cubism.CubismFacadeImpl.MODEL_READ_PERMISSION),
                        permission(dev.turboism.adapter.cubism.CubismFacadeImpl.MODEL_WRITE_PERMISSION),
                        permission(dev.turboism.sdk.permission.PermissionIds.TURBOISM_FILE_READ))),
                request -> {
                    throw new IllegalStateException("private path detail");
                });
        assertEquals(
                EditorCommandResult.Status.REJECTED, rejecting.execute(open).status());
    }

    @Test
    void inactiveServiceFailsClosedWithoutTouchingAdapterOrResolver() {
        AtomicInteger calls = new AtomicInteger();
        AtomicInteger resolverCalls = new AtomicInteger();
        RuntimeEditorCommandService inactive = new RuntimeEditorCommandService(
                adapter(calls),
                gate(List.of(
                        permission(dev.turboism.adapter.cubism.CubismFacadeImpl.MODEL_READ_PERMISSION),
                        permission(dev.turboism.adapter.cubism.CubismFacadeImpl.MODEL_WRITE_PERMISSION),
                        permission(dev.turboism.sdk.permission.PermissionIds.TURBOISM_FILE_READ))),
                request -> {
                    resolverCalls.incrementAndGet();
                    return null;
                },
                () -> false);

        assertEquals(Set.of(), inactive.available());
        assertEquals(
                EditorCommandResult.Status.UNAVAILABLE,
                inactive.execute(EditorCommand.NEXT_FRAME).status());
        assertEquals(
                EditorCommandResult.Status.UNAVAILABLE,
                inactive.execute(new EditorFileCommandRequest(
                                EditorFileCommand.OPEN,
                                handle(UserFileMode.READ),
                                EditorOverwritePolicy.REJECT_EXISTING))
                        .status());
        assertEquals(
                EditorCommandResult.Status.UNAVAILABLE,
                inactive.execute(new EditorResizeModelRequest(100)).status());
        assertEquals(0, calls.get());
        assertEquals(0, resolverCalls.get());
    }

    @Test
    void sanitizesAdapterAndResolverFailuresToClosedResults() {
        EditorCommandAdapter failing = new EditorCommandAdapter() {
            @Override
            public Set<EditorCommand> available() {
                throw new IllegalStateException("private host menu detail");
            }

            @Override
            public EditorCommandResult execute(final EditorCommand command) {
                throw new IllegalStateException("private host execute detail");
            }

            @Override
            public EditorCommandResult execute(final ResolvedEditorFileCommand command) {
                throw new IllegalStateException("private host file detail");
            }

            @Override
            public EditorCommandResult execute(final EditorParameterizedRequest command) {
                throw new IllegalStateException("private host parameterized detail");
            }
        };
        RuntimeEditorCommandService service = new RuntimeEditorCommandService(
                failing,
                gate(List.of(
                        permission(dev.turboism.adapter.cubism.CubismFacadeImpl.MODEL_READ_PERMISSION),
                        permission(dev.turboism.adapter.cubism.CubismFacadeImpl.MODEL_WRITE_PERMISSION),
                        permission(dev.turboism.sdk.permission.PermissionIds.TURBOISM_FILE_READ),
                        permission(dev.turboism.sdk.permission.PermissionIds.TURBOISM_FILE_WRITE))),
                request -> new ResolvedEditorFileCommand(
                        request.command(), java.nio.file.Path.of("fixture.cmo3"), request.overwritePolicy()));

        assertEquals(Set.of(), service.available());
        EditorCommandResult direct = service.execute(EditorCommand.NEXT_FRAME);
        assertEquals(EditorCommandResult.Status.FAILED, direct.status());
        assertEquals("next.frame", direct.commandId());
        assertFalse(direct.toString().contains("private"));
        EditorCommandResult file = service.execute(new EditorFileCommandRequest(
                EditorFileCommand.SAVE_AS, handle(UserFileMode.WRITE), EditorOverwritePolicy.REPLACE_EXISTING));
        assertEquals(EditorCommandResult.Status.FAILED, file.status());
        assertFalse(file.toString().contains("private"));
        assertEquals(
                EditorCommandResult.Status.FAILED,
                service.execute(new EditorResizeModelRequest(100)).status());

        RuntimeEditorCommandService rejecting = new RuntimeEditorCommandService(
                adapter(new AtomicInteger()),
                gate(List.of(
                        permission(dev.turboism.adapter.cubism.CubismFacadeImpl.MODEL_READ_PERMISSION),
                        permission(dev.turboism.adapter.cubism.CubismFacadeImpl.MODEL_WRITE_PERMISSION),
                        permission(dev.turboism.sdk.permission.PermissionIds.TURBOISM_FILE_READ))),
                request -> null);
        assertEquals(
                EditorCommandResult.Status.REJECTED,
                rejecting
                        .execute(new EditorFileCommandRequest(
                                EditorFileCommand.OPEN,
                                handle(UserFileMode.READ),
                                EditorOverwritePolicy.REJECT_EXISTING))
                        .status());
    }

    @Test
    void publishesOrderedLifecycleForAllSixCommandBackedOperationsOnSuccess() throws Exception {
        final RuntimeScheduler scheduler = RuntimeTestKit.scheduler();
        final SemanticOperationLifecycleCoordinator coordinator = new SemanticOperationLifecycleCoordinator();
        try {
            final RuntimeEventBroker broker = new RuntimeEventBroker(scheduler);
            coordinator.attachEventBroker(broker);
            final RuntimeEventBroker.Owner owner = broker.admit("command.lifecycle.success");
            final List<String> phases = new CopyOnWriteArrayList<>();
            final List<CubismOperationEvent> payloads = new CopyOnWriteArrayList<>();
            final java.util.concurrent.Semaphore delivered = new java.util.concurrent.Semaphore(0);
            broker.subscribe(owner.key(), CubismOperationLifecycleEvent.class, event -> {
                payloads.add(event.operation());
                if (event instanceof CubismOperationLifecycleEvent.Before) {
                    phases.add("BEFORE:" + event.operation().operation() + ":"
                            + event.operation().subjectId().orElse(""));
                } else if (event instanceof CubismOperationLifecycleEvent.On) {
                    phases.add("ON:" + event.operation().operation() + ":"
                            + event.operation().subjectId().orElse(""));
                } else if (event instanceof CubismOperationLifecycleEvent.After after) {
                    phases.add("AFTER:" + event.operation().operation() + ":" + after.confirmed() + ":"
                            + event.operation().subjectId().orElse(""));
                }
                delivered.release();
            });
            owner.activate();

            final RuntimeEditorCommandService service = new RuntimeEditorCommandService(
                    adapter(new AtomicInteger()),
                    fullFileAndModelGate(),
                    request -> new ResolvedEditorFileCommand(
                            request.command(),
                            Path.of("/secret/private/" + request.file().displayName()),
                            request.overwritePolicy(),
                            request.file().isBundleGrant()),
                    () -> true,
                    coordinator);

            // Before runs synchronously on the caller thread while On/After drain asynchronously,
            // so settle each command's 3-phase deliveries before starting the next command.
            assertEquals(
                    EditorCommandResult.Status.EXECUTED,
                    service.execute(EditorCommand.RELOAD_MODEL).status());
            assertTrue(delivered.tryAcquire(3, 5, TimeUnit.SECONDS));
            assertEquals(
                    EditorCommandResult.Status.EXECUTED,
                    service.execute(new EditorFileCommandRequest(
                                    EditorFileCommand.SAVE_AS,
                                    handle(UserFileMode.WRITE, "out.cmo3", false),
                                    EditorOverwritePolicy.REPLACE_EXISTING))
                            .status());
            assertTrue(delivered.tryAcquire(3, 5, TimeUnit.SECONDS));
            assertEquals(
                    EditorCommandResult.Status.EXECUTED,
                    service.execute(new EditorFileCommandRequest(
                                    EditorFileCommand.OPEN,
                                    handle(UserFileMode.READ, "model.cmo3", false),
                                    EditorOverwritePolicy.REJECT_EXISTING))
                            .status());
            assertEquals(
                    EditorCommandResult.Status.EXECUTED,
                    service.execute(new EditorFileCommandRequest(
                                    EditorFileCommand.OPEN,
                                    handle(UserFileMode.READ, "art.PSD", false),
                                    EditorOverwritePolicy.REJECT_EXISTING))
                            .status());
            assertTrue(delivered.tryAcquire(3, 5, TimeUnit.SECONDS));
            assertEquals(
                    EditorCommandResult.Status.EXECUTED,
                    service.execute(new EditorFileCommandRequest(
                                    EditorFileCommand.IMPORT_SCENE_FROM_ANIMATION,
                                    handle(UserFileMode.READ, "scene.can3", false),
                                    EditorOverwritePolicy.REJECT_EXISTING))
                            .status());
            assertTrue(delivered.tryAcquire(3, 5, TimeUnit.SECONDS));
            assertEquals(
                    EditorCommandResult.Status.EXECUTED,
                    service.execute(new EditorFileCommandRequest(
                                    EditorFileCommand.MODELING_TEMPLATE,
                                    handle(UserFileMode.READ, "tpl.cmo3", false),
                                    EditorOverwritePolicy.REJECT_EXISTING))
                            .status());
            assertTrue(delivered.tryAcquire(3, 5, TimeUnit.SECONDS));
            assertEquals(
                    EditorCommandResult.Status.EXECUTED,
                    service.execute(new EditorFileCommandRequest(
                                    EditorFileCommand.EXPORT_EMBEDDED_MODEL,
                                    handle(UserFileMode.WRITE, "bundle", true),
                                    EditorOverwritePolicy.REPLACE_EXISTING))
                            .status());
            assertTrue(delivered.tryAcquire(3, 5, TimeUnit.SECONDS));
            assertEquals(
                    EditorCommandResult.Status.EXECUTED,
                    service.execute(new EditorFileCommandRequest(
                                    EditorFileCommand.EXPORT_AS_TEMPLATE,
                                    handle(UserFileMode.WRITE, "tpl.cmo3", false),
                                    EditorOverwritePolicy.REPLACE_EXISTING))
                            .status());
            assertTrue(delivered.tryAcquire(3, 5, TimeUnit.SECONDS));
            assertEquals(
                    EditorCommandResult.Status.EXECUTED,
                    service.execute(new EditorFileCommandRequest(
                                    EditorFileCommand.EXPORT_MOTION,
                                    handle(UserFileMode.WRITE, "m.motion3.json", false),
                                    EditorOverwritePolicy.REPLACE_EXISTING))
                            .status());
            assertTrue(delivered.tryAcquire(3, 5, TimeUnit.SECONDS));
            assertEquals(
                    EditorCommandResult.Status.EXECUTED,
                    service.execute(new EditorFileCommandRequest(
                                    EditorFileCommand.EXPORT_PHYSICS_SETTINGS,
                                    handle(UserFileMode.WRITE, "p.physics3.json", false),
                                    EditorOverwritePolicy.REPLACE_EXISTING))
                            .status());
            assertTrue(delivered.tryAcquire(3, 5, TimeUnit.SECONDS));
            assertEquals(
                    EditorCommandResult.Status.EXECUTED,
                    service.execute(new EditorFileCommandRequest(
                                    EditorFileCommand.CSV_IMPORT_MODEL_IDS,
                                    handle(UserFileMode.READ, "model-ids.csv", false),
                                    EditorOverwritePolicy.REJECT_EXISTING))
                            .status());
            assertTrue(delivered.tryAcquire(3, 5, TimeUnit.SECONDS));
            assertEquals(
                    EditorCommandResult.Status.EXECUTED,
                    service.execute(new EditorFileCommandRequest(
                                    EditorFileCommand.CSV_IMPORT_MODEL_IDS_PARAMETER,
                                    handle(UserFileMode.READ, "params.csv", false),
                                    EditorOverwritePolicy.REJECT_EXISTING))
                            .status());
            assertTrue(delivered.tryAcquire(3, 5, TimeUnit.SECONDS));
            assertEquals(
                    EditorCommandResult.Status.EXECUTED,
                    service.execute(new EditorFileCommandRequest(
                                    EditorFileCommand.CSV_EXPORT_MODEL_IDS_PARAMETER,
                                    handle(UserFileMode.WRITE, "params.csv", false),
                                    EditorOverwritePolicy.REPLACE_EXISTING))
                            .status());
            assertTrue(delivered.tryAcquire(3, 5, TimeUnit.SECONDS));
            assertEquals(
                    List.of(
                            "BEFORE:RELOAD_DOCUMENT:reload.model",
                            "ON:RELOAD_DOCUMENT:reload.model",
                            "AFTER:RELOAD_DOCUMENT:true:reload.model",
                            "BEFORE:SAVE_DOCUMENT_AS:save.as",
                            "ON:SAVE_DOCUMENT_AS:save.as",
                            "AFTER:SAVE_DOCUMENT_AS:true:save.as",
                            "BEFORE:IMPORT_PROJECT:open",
                            "ON:IMPORT_PROJECT:open",
                            "AFTER:IMPORT_PROJECT:true:open",
                            "BEFORE:IMPORT_PROJECT:import.scene.from.animation",
                            "ON:IMPORT_PROJECT:import.scene.from.animation",
                            "AFTER:IMPORT_PROJECT:true:import.scene.from.animation",
                            "BEFORE:IMPORT_PROJECT:modeling.template",
                            "ON:IMPORT_PROJECT:modeling.template",
                            "AFTER:IMPORT_PROJECT:true:modeling.template",
                            "BEFORE:EXPORT_PROJECT:export.embedded.model",
                            "ON:EXPORT_PROJECT:export.embedded.model",
                            "AFTER:EXPORT_PROJECT:true:export.embedded.model",
                            "BEFORE:EXPORT_PROJECT:export.as.template",
                            "ON:EXPORT_PROJECT:export.as.template",
                            "AFTER:EXPORT_PROJECT:true:export.as.template",
                            "BEFORE:EXPORT_PROJECT:export.motion",
                            "ON:EXPORT_PROJECT:export.motion",
                            "AFTER:EXPORT_PROJECT:true:export.motion",
                            "BEFORE:EXPORT_PROJECT:export.physics.settings",
                            "ON:EXPORT_PROJECT:export.physics.settings",
                            "AFTER:EXPORT_PROJECT:true:export.physics.settings",
                            "BEFORE:IMPORT_MODEL_IDS:csv.import.model.ids",
                            "ON:IMPORT_MODEL_IDS:csv.import.model.ids",
                            "AFTER:IMPORT_MODEL_IDS:true:csv.import.model.ids",
                            "BEFORE:IMPORT_PARAMETER_VALUES:csv.import.model.ids.parameter",
                            "ON:IMPORT_PARAMETER_VALUES:csv.import.model.ids.parameter",
                            "AFTER:IMPORT_PARAMETER_VALUES:true:csv.import.model.ids.parameter",
                            "BEFORE:EXPORT_PARAMETER_VALUES:csv.export.model.ids.parameter",
                            "ON:EXPORT_PARAMETER_VALUES:csv.export.model.ids.parameter",
                            "AFTER:EXPORT_PARAMETER_VALUES:true:csv.export.model.ids.parameter"),
                    phases);
            for (CubismOperationEvent payload : payloads) {
                assertEquals(CubismOperationOrigin.TURBOISM_API, payload.origin());
                assertFalse(
                        payload.subjectId().orElse("").contains("secret"),
                        "subjectId must never contain raw file paths");
            }
        } finally {
            coordinator.close();
            scheduler.shutdown();
        }
    }

    @Test
    void publishesAfterFalseWithoutOnForNonExecutedStatusesAndNothingOnPermissionDenied() throws Exception {
        final RuntimeScheduler scheduler = RuntimeTestKit.scheduler();
        final SemanticOperationLifecycleCoordinator coordinator = new SemanticOperationLifecycleCoordinator();
        try {
            final RuntimeEventBroker broker = new RuntimeEventBroker(scheduler);
            coordinator.attachEventBroker(broker);
            final RuntimeEventBroker.Owner owner = broker.admit("command.lifecycle.failure");
            final List<String> phases = new CopyOnWriteArrayList<>();
            final List<EditorCommandResult.Status> failureStatuses = List.of(
                    EditorCommandResult.Status.FAILED,
                    EditorCommandResult.Status.REJECTED,
                    EditorCommandResult.Status.INVALID_STATE,
                    EditorCommandResult.Status.UNAVAILABLE,
                    EditorCommandResult.Status.UNSUPPORTED_VERSION);
            final java.util.concurrent.Semaphore delivered = new java.util.concurrent.Semaphore(0);
            broker.subscribe(owner.key(), CubismOperationLifecycleEvent.class, event -> {
                if (event instanceof CubismOperationLifecycleEvent.Before) {
                    phases.add("BEFORE:" + event.operation().operation());
                } else if (event instanceof CubismOperationLifecycleEvent.On) {
                    phases.add("ON:" + event.operation().operation());
                } else if (event instanceof CubismOperationLifecycleEvent.After after) {
                    phases.add("AFTER:" + event.operation().operation() + ":" + after.confirmed());
                }
                delivered.release();
            });
            owner.activate();

            // Permission denied must publish nothing.
            final RuntimeEditorCommandService denied = new RuntimeEditorCommandService(
                    adapter(new AtomicInteger()),
                    gate(List.of()),
                    EditorFileCommandResolver.unavailable(),
                    () -> true,
                    coordinator);
            assertEquals(
                    EditorCommandResult.Status.PERMISSION_DENIED,
                    denied.execute(EditorCommand.RELOAD_MODEL).status());
            assertEquals(
                    EditorCommandResult.Status.PERMISSION_DENIED,
                    denied.execute(new EditorFileCommandRequest(
                                    EditorFileCommand.SAVE_AS,
                                    handle(UserFileMode.WRITE, "out.cmo3", false),
                                    EditorOverwritePolicy.REPLACE_EXISTING))
                            .status());
            assertEquals(
                    EditorCommandResult.Status.PERMISSION_DENIED,
                    denied.execute(new EditorFileCommandRequest(
                                    EditorFileCommand.CSV_IMPORT_MODEL_IDS,
                                    handle(UserFileMode.READ, "model-ids.csv", false),
                                    EditorOverwritePolicy.REJECT_EXISTING))
                            .status());

            for (EditorCommandResult.Status status : failureStatuses) {
                final RuntimeEditorCommandService failingService = new RuntimeEditorCommandService(
                        fixedStatusAdapter(status),
                        fullFileAndModelGate(),
                        request -> new ResolvedEditorFileCommand(
                                request.command(), Path.of("out.cmo3"), request.overwritePolicy()),
                        () -> true,
                        coordinator);
                assertEquals(
                        status,
                        failingService
                                .execute(new EditorFileCommandRequest(
                                        EditorFileCommand.SAVE_AS,
                                        handle(UserFileMode.WRITE, "out.cmo3", false),
                                        EditorOverwritePolicy.REPLACE_EXISTING))
                                .status());
                assertTrue(delivered.tryAcquire(2, 5, TimeUnit.SECONDS));
            }

            // Resolver rejection also emits Before + After(false) without On.
            final RuntimeEditorCommandService resolverRejected = new RuntimeEditorCommandService(
                    adapter(new AtomicInteger()), fullFileAndModelGate(), request -> null, () -> true, coordinator);
            assertEquals(
                    EditorCommandResult.Status.REJECTED,
                    resolverRejected
                            .execute(new EditorFileCommandRequest(
                                    EditorFileCommand.CSV_IMPORT_MODEL_IDS,
                                    handle(UserFileMode.READ, "model-ids.csv", false),
                                    EditorOverwritePolicy.REJECT_EXISTING))
                            .status());
            assertTrue(delivered.tryAcquire(2, 5, TimeUnit.SECONDS));
            assertEquals(
                    EditorCommandResult.Status.REJECTED,
                    resolverRejected
                            .execute(new EditorFileCommandRequest(
                                    EditorFileCommand.CSV_EXPORT_MODEL_IDS_PARAMETER,
                                    handle(UserFileMode.WRITE, "params.csv", false),
                                    EditorOverwritePolicy.REPLACE_EXISTING))
                            .status());

            assertTrue(delivered.tryAcquire(2, 5, TimeUnit.SECONDS));
            assertEquals(
                    List.of(
                            "BEFORE:SAVE_DOCUMENT_AS",
                            "AFTER:SAVE_DOCUMENT_AS:false",
                            "BEFORE:SAVE_DOCUMENT_AS",
                            "AFTER:SAVE_DOCUMENT_AS:false",
                            "BEFORE:SAVE_DOCUMENT_AS",
                            "AFTER:SAVE_DOCUMENT_AS:false",
                            "BEFORE:SAVE_DOCUMENT_AS",
                            "AFTER:SAVE_DOCUMENT_AS:false",
                            "BEFORE:SAVE_DOCUMENT_AS",
                            "AFTER:SAVE_DOCUMENT_AS:false",
                            "BEFORE:IMPORT_MODEL_IDS",
                            "AFTER:IMPORT_MODEL_IDS:false",
                            "BEFORE:EXPORT_PARAMETER_VALUES",
                            "AFTER:EXPORT_PARAMETER_VALUES:false"),
                    phases);
        } finally {
            coordinator.close();
            scheduler.shutdown();
        }
    }

    @Test
    void saveAsSuppressesDuplicateSaveDocumentSemanticEventOnSameThread() throws Exception {
        final RuntimeScheduler scheduler = RuntimeTestKit.scheduler();
        final SemanticOperationLifecycleCoordinator semanticCoordinator = new SemanticOperationLifecycleCoordinator();
        final ProjectFileLifecycleCoordinator fileCoordinator = new ProjectFileLifecycleCoordinator();
        try {
            final RuntimeEventBroker broker = new RuntimeEventBroker(scheduler);
            semanticCoordinator.attachEventBroker(broker);
            fileCoordinator.attachEventBroker(broker);
            final RuntimeEventBroker.Owner owner = broker.admit("command.save.as.dedup");
            final List<CubismOperation> operations = new CopyOnWriteArrayList<>();
            final CountDownLatch saveAsDelivered = new CountDownLatch(3);
            final CountDownLatch delivered = new CountDownLatch(6);
            broker.subscribe(owner.key(), CubismOperationLifecycleEvent.class, event -> {
                operations.add(event.operation().operation());
                saveAsDelivered.countDown();
                delivered.countDown();
            });
            owner.activate();

            final ProjectFileOperation saveOp = new ProjectFileOperation(
                    ProjectContentKind.MODEL,
                    ProjectFileOperationType.SAVE,
                    Optional.of("ModelA"),
                    "Model A",
                    Optional.of("model.cmo3"));
            final ProjectContentSnapshot content = new ProjectContentSnapshot(
                    "ModelA", "Model A", ProjectContentKind.MODEL, Optional.of(Path.of("model.cmo3")), List.of("DocA"));

            final EditorCommandAdapter saveAsAdapter = new EditorCommandAdapter() {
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
                    final ProjectFileLifecycleCoordinator.Invocation inv = fileCoordinator.begin(saveOp);
                    fileCoordinator.complete(inv, content, true, null);
                    return new EditorCommandResult(EditorCommandResult.Status.EXECUTED, command.commandId());
                }

                @Override
                public EditorCommandResult execute(final EditorParameterizedRequest command) {
                    return new EditorCommandResult(EditorCommandResult.Status.UNAVAILABLE, command.commandId());
                }
            };

            final RuntimeEditorCommandService service = new RuntimeEditorCommandService(
                    saveAsAdapter,
                    fullFileAndModelGate(),
                    request -> new ResolvedEditorFileCommand(
                            request.command(), Path.of("copy.cmo3"), request.overwritePolicy()),
                    () -> true,
                    semanticCoordinator);

            assertEquals(
                    EditorCommandResult.Status.EXECUTED,
                    service.execute(new EditorFileCommandRequest(
                                    EditorFileCommand.SAVE_AS,
                                    handle(UserFileMode.WRITE, "copy.cmo3", false),
                                    EditorOverwritePolicy.REPLACE_EXISTING))
                            .status());

            // Drain asynchronous SAVE_DOCUMENT_AS phases before the standalone save emits its
            // synchronous semantic Before.
            assertTrue(saveAsDelivered.await(5, TimeUnit.SECONDS));

            // A standalone save outside SAVE_AS still emits SAVE_DOCUMENT (Before + On + After).
            final ProjectFileLifecycleCoordinator.Invocation standalone = fileCoordinator.begin(saveOp);
            fileCoordinator.complete(standalone, content, true, null);

            assertTrue(delivered.await(5, TimeUnit.SECONDS));
            assertEquals(
                    List.of(
                            CubismOperation.SAVE_DOCUMENT_AS,
                            CubismOperation.SAVE_DOCUMENT_AS,
                            CubismOperation.SAVE_DOCUMENT_AS,
                            CubismOperation.SAVE_DOCUMENT,
                            CubismOperation.SAVE_DOCUMENT,
                            CubismOperation.SAVE_DOCUMENT),
                    operations);
        } finally {
            fileCoordinator.close();
            semanticCoordinator.close();
            scheduler.shutdown();
        }
    }

    @Test
    void observerFailureNeverAltersReturnedEditorCommandResult() {
        final SemanticOperationLifecycleCoordinator coordinator = new SemanticOperationLifecycleCoordinator();
        try {
            coordinator.register(new SemanticOperationLifecycleCoordinator.PluginHooks(
                    dev.turboism.test.plugin.PluginDescriptorBuilder.forId("observer.throws")
                            .build(),
                    List.of(new SemanticOperationHooks() {
                        @Override
                        public void beforeCubismOperation(final CubismOperationEvent event) {
                            throw new IllegalStateException("observer exploded");
                        }
                    }),
                    Stubs.noopLogger()));

            final RuntimeEditorCommandService service = new RuntimeEditorCommandService(
                    adapter(new AtomicInteger()),
                    fullFileAndModelGate(),
                    EditorFileCommandResolver.unavailable(),
                    () -> true,
                    coordinator);

            final EditorCommandResult result = service.execute(EditorCommand.RELOAD_MODEL);
            assertEquals(EditorCommandResult.Status.EXECUTED, result.status());
            assertEquals("reload.model", result.commandId());
        } finally {
            coordinator.close();
        }
    }

    private static CubismPermissionGate fullFileAndModelGate() {
        return gate(List.of(
                permission(dev.turboism.adapter.cubism.CubismFacadeImpl.MODEL_READ_PERMISSION),
                permission(dev.turboism.adapter.cubism.CubismFacadeImpl.MODEL_WRITE_PERMISSION),
                permission(PermissionIds.TURBOISM_FILE_READ),
                permission(PermissionIds.TURBOISM_FILE_WRITE)));
    }

    private static EditorCommandAdapter fixedStatusAdapter(final EditorCommandResult.Status status) {
        return new EditorCommandAdapter() {
            @Override
            public Set<EditorCommand> available() {
                return Set.of();
            }

            @Override
            public EditorCommandResult execute(final EditorCommand command) {
                return new EditorCommandResult(status, command.id());
            }

            @Override
            public EditorCommandResult execute(final ResolvedEditorFileCommand command) {
                return new EditorCommandResult(status, command.commandId());
            }

            @Override
            public EditorCommandResult execute(final EditorParameterizedRequest command) {
                return new EditorCommandResult(status, command.commandId());
            }
        };
    }

    private static EditorCommandAdapter adapter(final AtomicInteger calls) {
        return new EditorCommandAdapter() {
            @Override
            public Set<EditorCommand> available() {
                return Set.of(
                        EditorCommand.NEXT_FRAME,
                        EditorCommand.DELETE,
                        EditorCommand.SAVE,
                        EditorCommand.SHOW_FULL_WORKSPACE,
                        EditorCommand.SHOW_PARAMETER_PALETTE,
                        EditorCommand.OPEN_ABOUT,
                        EditorCommand.OPEN_MANUAL_PAGE,
                        EditorCommand.OPEN_LOG_FILE);
            }

            @Override
            public EditorCommandResult execute(final EditorCommand command) {
                calls.incrementAndGet();
                return new EditorCommandResult(EditorCommandResult.Status.EXECUTED, command.id());
            }

            @Override
            public EditorCommandResult execute(final ResolvedEditorFileCommand command) {
                calls.incrementAndGet();
                return new EditorCommandResult(EditorCommandResult.Status.EXECUTED, command.commandId());
            }

            @Override
            public EditorCommandResult execute(final EditorParameterizedRequest command) {
                calls.incrementAndGet();
                return new EditorCommandResult(EditorCommandResult.Status.EXECUTED, command.commandId());
            }
        };
    }

    private static CubismPermissionGate gate(final List<PluginPermission> permissions) {
        return new CubismPermissionGate("test.plugin", permissions, ignored -> {}, Clock.systemUTC());
    }

    private static PluginPermission permission(final String id) {
        return Stubs.permission(id, "plugin", "test");
    }

    private static UserFileHandle handle(final UserFileMode mode) {
        return handle(mode, "fixture.cmo3", false);
    }

    private static UserFileHandle handle(final UserFileMode mode, final String displayName, final boolean bundleGrant) {
        return new UserFileHandle() {
            @Override
            public String id() {
                return "grant";
            }

            @Override
            public String displayName() {
                return displayName;
            }

            @Override
            public UserFileMode mode() {
                return mode;
            }

            @Override
            public UserFileLifetime lifetime() {
                return UserFileLifetime.UNTIL_DISABLE;
            }

            @Override
            public UserFileHandleState state() {
                return UserFileHandleState.ACTIVE;
            }

            @Override
            public boolean isBundleGrant() {
                return bundleGrant;
            }

            @Override
            public void revoke() {}

            @Override
            public void close() {}
        };
    }

    @Test
    void structuredDiagnosticMethodsEnforcePermissionsScopeAndReturnPayloads() {
        final dev.turboism.sdk.cubism.model.ModelStatistics stats = new dev.turboism.sdk.cubism.model.ModelStatistics(
                4, 2, 3, 3, 2, 12, 6, 1, 0, 0, java.util.OptionalInt.empty(), java.util.OptionalInt.empty());
        final dev.turboism.sdk.cubism.model.DeformerValidationReport deformerReport =
                new dev.turboism.sdk.cubism.model.DeformerValidationReport(2, List.of(), List.of());
        final dev.turboism.sdk.cubism.model.ParameterMappingReport mappingReport =
                new dev.turboism.sdk.cubism.model.ParameterMappingReport(5, 2, List.of());

        final EditorCommandAdapter structuredAdapter = new EditorCommandAdapter() {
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
                return new EditorCommandResult(EditorCommandResult.Status.EXECUTED, command.commandId());
            }

            @Override
            public EditorCommandResult execute(final EditorParameterizedRequest command) {
                return new EditorCommandResult(EditorCommandResult.Status.EXECUTED, command.commandId());
            }

            @Override
            public dev.turboism.sdk.cubism.command.EditorModelingStatisticsResult executeModelingStatistics(
                    final EditorModelingStatisticsRequest request) {
                return new dev.turboism.sdk.cubism.command.EditorModelingStatisticsResult(
                        new EditorCommandResult(EditorCommandResult.Status.EXECUTED, request.commandId()),
                        Optional.of(stats));
            }

            @Override
            public dev.turboism.sdk.cubism.command.EditorDeformerValidationResult executeDeformerValidation(
                    final dev.turboism.sdk.cubism.command.EditorValidateDeformerDialogRequest request) {
                return new dev.turboism.sdk.cubism.command.EditorDeformerValidationResult(
                        new EditorCommandResult(EditorCommandResult.Status.EXECUTED, request.commandId()),
                        Optional.of(deformerReport));
            }

            @Override
            public dev.turboism.sdk.cubism.command.EditorParameterMappingValidationResult
                    executeParameterMappingValidation(
                            final dev.turboism.sdk.cubism.command.EditorValidateParameterMappingDialogRequest request) {
                return new dev.turboism.sdk.cubism.command.EditorParameterMappingValidationResult(
                        new EditorCommandResult(EditorCommandResult.Status.EXECUTED, request.commandId()),
                        Optional.of(mappingReport));
            }
        };

        final RuntimeEditorCommandService denied = new RuntimeEditorCommandService(structuredAdapter, gate(List.of()));
        assertEquals(
                EditorCommandResult.Status.PERMISSION_DENIED,
                denied.executeModelingStatistics(new EditorModelingStatisticsRequest(true))
                        .commandResult()
                        .status());
        assertEquals(
                EditorCommandResult.Status.PERMISSION_DENIED,
                denied.executeDeformerValidation(
                                new dev.turboism.sdk.cubism.command.EditorValidateDeformerDialogRequest())
                        .commandResult()
                        .status());
        assertEquals(
                EditorCommandResult.Status.PERMISSION_DENIED,
                denied.executeParameterMappingValidation(
                                new dev.turboism.sdk.cubism.command.EditorValidateParameterMappingDialogRequest())
                        .commandResult()
                        .status());

        final AtomicBoolean active = new AtomicBoolean(true);
        final RuntimeEditorCommandService allowed = new RuntimeEditorCommandService(
                structuredAdapter,
                gate(List.of(permission(dev.turboism.adapter.cubism.CubismFacadeImpl.MODEL_READ_PERMISSION))),
                EditorFileCommandResolver.unavailable(),
                active::get);

        assertEquals(
                Optional.of(stats),
                allowed.executeModelingStatistics(new EditorModelingStatisticsRequest(true))
                        .statistics());
        assertEquals(
                Optional.of(deformerReport),
                allowed.executeDeformerValidation(
                                new dev.turboism.sdk.cubism.command.EditorValidateDeformerDialogRequest())
                        .report());
        assertEquals(
                Optional.of(mappingReport),
                allowed.executeParameterMappingValidation(
                                new dev.turboism.sdk.cubism.command.EditorValidateParameterMappingDialogRequest())
                        .report());

        active.set(false);
        assertEquals(
                EditorCommandResult.Status.UNAVAILABLE,
                allowed.executeModelingStatistics(new EditorModelingStatisticsRequest(true))
                        .commandResult()
                        .status());
        assertEquals(
                EditorCommandResult.Status.UNAVAILABLE,
                allowed.executeDeformerValidation(
                                new dev.turboism.sdk.cubism.command.EditorValidateDeformerDialogRequest())
                        .commandResult()
                        .status());
        assertEquals(
                EditorCommandResult.Status.UNAVAILABLE,
                allowed.executeParameterMappingValidation(
                                new dev.turboism.sdk.cubism.command.EditorValidateParameterMappingDialogRequest())
                        .commandResult()
                        .status());
    }

    @Test
    void csvExportFileCommandsPublishFourPhaseExportLifecycleAndHonorBeforeVeto() throws Exception {
        final RuntimeScheduler scheduler = RuntimeTestKit.scheduler();
        final dev.turboism.adapter.cubism.lifecycle.ExportLifecycleCoordinator exportCoordinator =
                new dev.turboism.adapter.cubism.lifecycle.ExportLifecycleCoordinator();
        try {
            final RuntimeEventBroker broker = new RuntimeEventBroker(scheduler);
            exportCoordinator.attachEventBroker(broker);
            final RuntimeEventBroker.Owner vetoOwner = broker.admit("csv.export.veto");
            final RuntimeEventBroker.Owner observer = broker.admit("csv.export.observe");
            final AtomicBoolean shouldVeto = new AtomicBoolean(false);
            final List<String> phases = new CopyOnWriteArrayList<>();
            final java.util.concurrent.atomic.AtomicReference<CountDownLatch> settled =
                    new java.util.concurrent.atomic.AtomicReference<>(new CountDownLatch(1));
            broker.subscribe(
                    vetoOwner.key(), dev.turboism.sdk.cubism.export.ExportLifecycleEvent.BeforeVeto.class, e -> {
                        phases.add("BeforeVeto:" + e.descriptor().kind() + ":"
                                + e.descriptor().targetName().orElse(""));
                        if (shouldVeto.get()) {
                            e.cancel("csv blocked");
                        }
                    });
            broker.subscribe(observer.key(), dev.turboism.sdk.cubism.export.ExportLifecycleEvent.Before.class, e -> {
                phases.add("Before:" + e.descriptor().kind());
            });
            broker.subscribe(observer.key(), dev.turboism.sdk.cubism.export.ExportLifecycleEvent.On.class, e -> {
                phases.add("On:" + e.descriptor().kind());
            });
            broker.subscribe(observer.key(), dev.turboism.sdk.cubism.export.ExportLifecycleEvent.After.class, e -> {
                phases.add("After:" + e.descriptor().kind() + ":" + e.succeeded());
                settled.get().countDown();
            });
            vetoOwner.activate();
            observer.activate();

            final AtomicInteger calls = new AtomicInteger();
            final RuntimeEditorCommandService service = new RuntimeEditorCommandService(
                    adapter(calls),
                    fullFileAndModelGate(),
                    request -> new ResolvedEditorFileCommand(
                            request.command(),
                            Path.of("/secret/dir/" + request.file().displayName()),
                            request.overwritePolicy(),
                            false),
                    () -> true,
                    null,
                    exportCoordinator);

            // 1. CSV_EXPORT_MODEL_IDS -> Kind.CSV_MODEL_IDS
            assertEquals(
                    EditorCommandResult.Status.EXECUTED,
                    service.execute(new EditorFileCommandRequest(
                                    EditorFileCommand.CSV_EXPORT_MODEL_IDS,
                                    handle(UserFileMode.WRITE, "ids.csv", false),
                                    EditorOverwritePolicy.REPLACE_EXISTING))
                            .status());
            assertTrue(settled.get().await(3, TimeUnit.SECONDS));
            assertEquals(
                    List.of(
                            "BeforeVeto:CSV_MODEL_IDS:ids.csv",
                            "Before:CSV_MODEL_IDS",
                            "On:CSV_MODEL_IDS",
                            "After:CSV_MODEL_IDS:true"),
                    phases);

            // 2. CSV_EXPORT_MODEL_IDS_PARAMETER -> Kind.CSV_PARAMETER_VALUES
            phases.clear();
            settled.set(new CountDownLatch(1));
            assertEquals(
                    EditorCommandResult.Status.EXECUTED,
                    service.execute(new EditorFileCommandRequest(
                                    EditorFileCommand.CSV_EXPORT_MODEL_IDS_PARAMETER,
                                    handle(UserFileMode.WRITE, "params.csv", false),
                                    EditorOverwritePolicy.REPLACE_EXISTING))
                            .status());
            assertTrue(settled.get().await(3, TimeUnit.SECONDS));
            assertEquals(
                    List.of(
                            "BeforeVeto:CSV_PARAMETER_VALUES:params.csv",
                            "Before:CSV_PARAMETER_VALUES",
                            "On:CSV_PARAMETER_VALUES",
                            "After:CSV_PARAMETER_VALUES:true"),
                    phases);

            // 3. BeforeVeto cancels CSV export without calling adapter or publishing Before/On/After
            phases.clear();
            shouldVeto.set(true);
            final int beforeCalls = calls.get();
            assertEquals(
                    EditorCommandResult.Status.REJECTED,
                    service.execute(new EditorFileCommandRequest(
                                    EditorFileCommand.CSV_EXPORT_MODEL_IDS,
                                    handle(UserFileMode.WRITE, "blocked.csv", false),
                                    EditorOverwritePolicy.REPLACE_EXISTING))
                            .status());
            assertEquals(beforeCalls, calls.get());
            assertEquals(List.of("BeforeVeto:CSV_MODEL_IDS:blocked.csv"), phases);
        } finally {
            scheduler.shutdown();
        }
    }

    @Test
    void replaceModelFileCommandsPublishManageAnimationResourcesSemanticOperation() {
        final RuntimeEventBroker broker = RuntimeEventBroker.synchronousOnly();
        final SemanticOperationLifecycleCoordinator semanticCoordinator = new SemanticOperationLifecycleCoordinator();
        semanticCoordinator.attachEventBroker(broker);
        final RuntimeEventBroker.Owner observer = broker.admit("semantic.anim.observe");
        final List<CubismOperation> observedOperations = new CopyOnWriteArrayList<>();
        broker.subscribe(
                observer.key(),
                CubismOperationLifecycleEvent.Before.class,
                event -> observedOperations.add(event.operation().operation()));
        observer.activate();

        final AtomicInteger calls = new AtomicInteger();
        final RuntimeEditorCommandService service = new RuntimeEditorCommandService(
                adapter(calls),
                fullFileAndModelGate(),
                request -> new ResolvedEditorFileCommand(
                        request.command(),
                        Path.of("/tmp/" + request.file().displayName()),
                        request.overwritePolicy(),
                        false),
                () -> true,
                semanticCoordinator);

        assertEquals(
                EditorCommandResult.Status.EXECUTED,
                service.execute(new EditorFileCommandRequest(
                                EditorFileCommand.REPLACE_MODEL,
                                handle(UserFileMode.READ, "hero.cmo3", false),
                                EditorOverwritePolicy.REPLACE_EXISTING))
                        .status());
        assertEquals(
                EditorCommandResult.Status.EXECUTED,
                service.execute(new EditorFileCommandRequest(
                                EditorFileCommand.REPLACE_MODEL_RESOURCE,
                                handle(UserFileMode.READ, "hero.cmo3", false),
                                EditorOverwritePolicy.REPLACE_EXISTING))
                        .status());
        assertEquals(
                List.of(CubismOperation.MANAGE_ANIMATION_RESOURCES, CubismOperation.MANAGE_ANIMATION_RESOURCES),
                observedOperations);
    }

    @Test
    void publishesSemanticLifecycleForMappedAndFallbackEditorCommandsOnSuccessFailureAndRejection() {
        final RuntimeEventBroker broker = RuntimeEventBroker.synchronousOnly();
        final SemanticOperationLifecycleCoordinator semanticCoordinator = new SemanticOperationLifecycleCoordinator();
        semanticCoordinator.attachEventBroker(broker);
        final RuntimeEventBroker.Owner observer = broker.admit("semantic.editor-commands.observe");
        final List<String> phases = new CopyOnWriteArrayList<>();
        final List<CubismOperationOrigin> origins = new CopyOnWriteArrayList<>();
        broker.subscribe(observer.key(), CubismOperationLifecycleEvent.class, event -> {
            origins.add(event.operation().origin());
            if (event instanceof CubismOperationLifecycleEvent.Before) {
                phases.add("BEFORE:" + event.operation().operation() + ":"
                        + event.operation().subjectId().orElse(""));
            } else if (event instanceof CubismOperationLifecycleEvent.On) {
                phases.add("ON:" + event.operation().operation() + ":"
                        + event.operation().subjectId().orElse(""));
            } else if (event instanceof CubismOperationLifecycleEvent.After after) {
                phases.add("AFTER:" + event.operation().operation() + ":" + after.confirmed() + ":"
                        + event.operation().subjectId().orElse(""));
            }
        });
        observer.activate();

        final AtomicReference<EditorCommandResult.Status> nextStatus =
                new AtomicReference<>(EditorCommandResult.Status.EXECUTED);
        final EditorCommandAdapter controllableAdapter = new EditorCommandAdapter() {
            @Override
            public Set<EditorCommand> available() {
                return Set.of(EditorCommand.values());
            }

            @Override
            public EditorCommandResult execute(final EditorCommand command) {
                return new EditorCommandResult(nextStatus.get(), command.id());
            }

            @Override
            public EditorCommandResult execute(final ResolvedEditorFileCommand command) {
                return new EditorCommandResult(
                        nextStatus.get(), command.command().id());
            }

            @Override
            public EditorCommandResult execute(final EditorParameterizedRequest request) {
                return new EditorCommandResult(nextStatus.get(), request.commandId());
            }
        };

        final RuntimeEditorCommandService service = new RuntimeEditorCommandService(
                controllableAdapter, fullFileAndModelGate(), request -> null, () -> true, semanticCoordinator);

        // 1. Success for explicitly mapped commands and representative fallback commands
        assertEquals(
                EditorCommandResult.Status.EXECUTED,
                service.execute(EditorCommand.RELOAD_MODEL).status());
        assertEquals(
                EditorCommandResult.Status.EXECUTED,
                service.execute(EditorCommand.SAVE).status());
        assertEquals(
                EditorCommandResult.Status.EXECUTED,
                service.execute(EditorCommand.NEW_MODEL).status());
        assertEquals(
                EditorCommandResult.Status.EXECUTED,
                service.execute(EditorCommand.UNDO).status());
        assertEquals(
                EditorCommandResult.Status.EXECUTED,
                service.execute(EditorCommand.REDO).status());
        assertEquals(
                EditorCommandResult.Status.EXECUTED,
                service.execute(EditorCommand.DELETE).status());
        assertEquals(
                EditorCommandResult.Status.EXECUTED,
                service.execute(EditorCommand.PASTE).status());

        assertEquals(
                List.of(
                        "BEFORE:RELOAD_DOCUMENT:reload.model",
                        "ON:RELOAD_DOCUMENT:reload.model",
                        "AFTER:RELOAD_DOCUMENT:true:reload.model",
                        "BEFORE:SAVE_DOCUMENT:save",
                        "ON:SAVE_DOCUMENT:save",
                        "AFTER:SAVE_DOCUMENT:true:save",
                        "BEFORE:OPEN_DOCUMENT:new.model",
                        "ON:OPEN_DOCUMENT:new.model",
                        "AFTER:OPEN_DOCUMENT:true:new.model",
                        "BEFORE:UNDO:undo",
                        "ON:UNDO:undo",
                        "AFTER:UNDO:true:undo",
                        "BEFORE:REDO:redo",
                        "ON:REDO:redo",
                        "AFTER:REDO:true:redo",
                        "BEFORE:EXECUTE_EDITOR_COMMAND:delete",
                        "ON:EXECUTE_EDITOR_COMMAND:delete",
                        "AFTER:EXECUTE_EDITOR_COMMAND:true:delete",
                        "BEFORE:EXECUTE_EDITOR_COMMAND:paste",
                        "ON:EXECUTE_EDITOR_COMMAND:paste",
                        "AFTER:EXECUTE_EDITOR_COMMAND:true:paste"),
                List.copyOf(phases));
        assertTrue(origins.stream().allMatch(origin -> origin == CubismOperationOrigin.TURBOISM_API));

        // 2. Failure and rejection emit Before + After(false) without On
        phases.clear();
        nextStatus.set(EditorCommandResult.Status.FAILED);
        assertEquals(
                EditorCommandResult.Status.FAILED,
                service.execute(EditorCommand.SAVE).status());
        nextStatus.set(EditorCommandResult.Status.REJECTED);
        assertEquals(
                EditorCommandResult.Status.REJECTED,
                service.execute(EditorCommand.DELETE).status());
        assertEquals(
                List.of(
                        "BEFORE:SAVE_DOCUMENT:save",
                        "AFTER:SAVE_DOCUMENT:false:save",
                        "BEFORE:EXECUTE_EDITOR_COMMAND:delete",
                        "AFTER:EXECUTE_EDITOR_COMMAND:false:delete"),
                List.copyOf(phases));

        // 3. Permission denied and unavailable emit no semantic lifecycle events
        phases.clear();
        final RuntimeEditorCommandService deniedService = new RuntimeEditorCommandService(
                controllableAdapter, gate(List.of()), request -> null, () -> true, semanticCoordinator);
        assertEquals(
                EditorCommandResult.Status.PERMISSION_DENIED,
                deniedService.execute(EditorCommand.SAVE).status());
        final RuntimeEditorCommandService inactiveService = new RuntimeEditorCommandService(
                controllableAdapter, fullFileAndModelGate(), request -> null, () -> false, semanticCoordinator);
        assertEquals(
                EditorCommandResult.Status.UNAVAILABLE,
                inactiveService.execute(EditorCommand.DELETE).status());
        assertTrue(phases.isEmpty());
    }

    @Test
    void csvExportModelIdsPublishesExportProjectLifecycleOnSuccessFailureRejectionAndSkipsOnVeto() {
        final RuntimeEventBroker broker = RuntimeEventBroker.synchronousOnly();
        final SemanticOperationLifecycleCoordinator semanticCoordinator = new SemanticOperationLifecycleCoordinator();
        semanticCoordinator.attachEventBroker(broker);
        final ExportLifecycleCoordinator exportCoordinator = new ExportLifecycleCoordinator();
        exportCoordinator.attachEventBroker(broker);

        final RuntimeEventBroker.Owner observer = broker.admit("semantic.csv-export.observe");
        final List<String> semanticPhases = new CopyOnWriteArrayList<>();
        broker.subscribe(observer.key(), CubismOperationLifecycleEvent.class, event -> {
            if (event instanceof CubismOperationLifecycleEvent.Before) {
                semanticPhases.add("BEFORE:" + event.operation().operation() + ":"
                        + event.operation().subjectId().orElse(""));
            } else if (event instanceof CubismOperationLifecycleEvent.On) {
                semanticPhases.add("ON:" + event.operation().operation() + ":"
                        + event.operation().subjectId().orElse(""));
            } else if (event instanceof CubismOperationLifecycleEvent.After after) {
                semanticPhases.add("AFTER:" + event.operation().operation() + ":" + after.confirmed() + ":"
                        + event.operation().subjectId().orElse(""));
            }
        });
        observer.activate();

        final AtomicBoolean shouldVeto = new AtomicBoolean(false);
        final RuntimeEventBroker.Owner vetoOwner = broker.admit("semantic.csv-export.veto");
        broker.subscribe(vetoOwner.key(), ExportLifecycleEvent.BeforeVeto.class, event -> {
            if (shouldVeto.get()) {
                event.cancel("blocked by test");
            }
        });
        vetoOwner.activate();

        final AtomicReference<EditorCommandResult.Status> nextStatus =
                new AtomicReference<>(EditorCommandResult.Status.EXECUTED);
        final AtomicBoolean failResolve = new AtomicBoolean(false);
        final AtomicInteger adapterCalls = new AtomicInteger();
        final EditorCommandAdapter controllableAdapter = new EditorCommandAdapter() {
            @Override
            public Set<EditorCommand> available() {
                return Set.of();
            }

            @Override
            public EditorCommandResult execute(final EditorCommand command) {
                return new EditorCommandResult(nextStatus.get(), command.id());
            }

            @Override
            public EditorCommandResult execute(final ResolvedEditorFileCommand command) {
                adapterCalls.incrementAndGet();
                return new EditorCommandResult(
                        nextStatus.get(), command.command().id());
            }

            @Override
            public EditorCommandResult execute(final EditorParameterizedRequest request) {
                return new EditorCommandResult(nextStatus.get(), request.commandId());
            }
        };

        final RuntimeEditorCommandService service = new RuntimeEditorCommandService(
                controllableAdapter,
                fullFileAndModelGate(),
                request -> failResolve.get()
                        ? null
                        : new ResolvedEditorFileCommand(
                                request.command(),
                                Path.of("/tmp/" + request.file().displayName()),
                                request.overwritePolicy(),
                                false),
                () -> true,
                semanticCoordinator,
                exportCoordinator);

        final EditorFileCommandRequest request = new EditorFileCommandRequest(
                EditorFileCommand.CSV_EXPORT_MODEL_IDS,
                handle(UserFileMode.WRITE, "ids.csv", false),
                EditorOverwritePolicy.REPLACE_EXISTING);

        // 1. Success -> Before, On, After(true)
        assertEquals(
                EditorCommandResult.Status.EXECUTED, service.execute(request).status());
        assertEquals(
                List.of(
                        "BEFORE:EXPORT_PROJECT:csv.export.model.ids",
                        "ON:EXPORT_PROJECT:csv.export.model.ids",
                        "AFTER:EXPORT_PROJECT:true:csv.export.model.ids"),
                List.copyOf(semanticPhases));

        // 2. Failure -> Before, After(false) without On
        semanticPhases.clear();
        nextStatus.set(EditorCommandResult.Status.FAILED);
        assertEquals(EditorCommandResult.Status.FAILED, service.execute(request).status());
        assertEquals(
                List.of(
                        "BEFORE:EXPORT_PROJECT:csv.export.model.ids",
                        "AFTER:EXPORT_PROJECT:false:csv.export.model.ids"),
                List.copyOf(semanticPhases));

        // 3. Resolution rejection -> publishRejectedIfMapped emits Before, After(false)
        semanticPhases.clear();
        nextStatus.set(EditorCommandResult.Status.EXECUTED);
        failResolve.set(true);
        assertEquals(
                EditorCommandResult.Status.REJECTED, service.execute(request).status());
        assertEquals(
                List.of(
                        "BEFORE:EXPORT_PROJECT:csv.export.model.ids",
                        "AFTER:EXPORT_PROJECT:false:csv.export.model.ids"),
                List.copyOf(semanticPhases));

        // 4. BeforeVeto cancellation -> no adapter call and no semantic lifecycle event
        semanticPhases.clear();
        failResolve.set(false);
        shouldVeto.set(true);
        final int callsBeforeVeto = adapterCalls.get();
        assertEquals(
                EditorCommandResult.Status.REJECTED, service.execute(request).status());
        assertEquals(callsBeforeVeto, adapterCalls.get());
        assertTrue(semanticPhases.isEmpty(), "ExportLifecycleEvent.BeforeVeto must suppress semantic lifecycle");
    }

    @Test
    void openParameterGroupSettingCoordinatesBeforeVetoWithDeferredSemanticLifecycle() throws Exception {
        final RuntimeScheduler scheduler = RuntimeTestKit.scheduler();
        try {
            final RuntimeEventBroker broker = new RuntimeEventBroker(scheduler);
            final SemanticOperationLifecycleCoordinator semanticCoordinator =
                    new SemanticOperationLifecycleCoordinator();
            semanticCoordinator.attachEventBroker(broker);
            final ParameterStructureLifecycleEvents paramEvents = new ParameterStructureLifecycleEvents();
            paramEvents.attachEventBroker(broker);

            final List<String> paramPhases = new CopyOnWriteArrayList<>();
            final List<String> semanticPhases = new CopyOnWriteArrayList<>();
            final AtomicBoolean shouldVeto = new AtomicBoolean(true);
            final CountDownLatch[] paramAfterLatch = {new CountDownLatch(1)};
            final CountDownLatch[] semAfterLatch = {new CountDownLatch(1)};

            final RuntimeEventBroker.Owner vetoOwner = broker.admit("cmd.param-group.veto");
            broker.subscribe(vetoOwner.key(), ParameterStructureLifecycleEvent.BeforeVeto.class, event -> {
                paramPhases.add("BEFORE_VETO");
                if (shouldVeto.get()) {
                    event.cancel("blocked by policy");
                }
            });
            vetoOwner.activate();

            final RuntimeEventBroker.Owner obsOwner = broker.admit("cmd.param-group.obs");
            broker.subscribe(
                    obsOwner.key(), ParameterStructureLifecycleEvent.Before.class, e -> paramPhases.add("BEFORE"));
            broker.subscribe(obsOwner.key(), ParameterStructureLifecycleEvent.On.class, e -> paramPhases.add("ON"));
            broker.subscribe(obsOwner.key(), ParameterStructureLifecycleEvent.After.class, e -> {
                paramPhases.add("AFTER:" + e.succeeded());
                paramAfterLatch[0].countDown();
            });
            broker.subscribe(
                    obsOwner.key(),
                    CubismOperationLifecycleEvent.Before.class,
                    e -> semanticPhases.add("SEM_BEFORE:" + e.operation().operation()));
            broker.subscribe(
                    obsOwner.key(),
                    CubismOperationLifecycleEvent.On.class,
                    e -> semanticPhases.add("SEM_ON:" + e.operation().operation()));
            broker.subscribe(obsOwner.key(), CubismOperationLifecycleEvent.After.class, e -> {
                semanticPhases.add("SEM_AFTER:" + e.operation().operation() + ":" + e.confirmed());
                semAfterLatch[0].countDown();
            });
            obsOwner.activate();

            final VerifiedExtendedEditorCommandsTest.FakeHost host = new VerifiedExtendedEditorCommandsTest.FakeHost();
            try (VerifiedEditorCommandAdapter verifiedAdapter = host.commandAdapter()) {
                verifiedAdapter.bindParameterStructureLifecycleEvents(paramEvents, () -> "model-cmd-1");
                final RuntimeEditorCommandService service = new RuntimeEditorCommandService(
                        verifiedAdapter,
                        fullFileAndModelGate(),
                        EditorFileCommandResolver.unavailable(),
                        () -> true,
                        semanticCoordinator);

                // 1. Vetoed rename -> REJECTED, zero CubismOperationLifecycleEvent leaked.
                final EditorCommandResult vetoed = service.execute(
                        new EditorParameterGroupSettingRequest("ParamGroup2", "Blocked Name", "Desc", "ParamGroupNew"));
                assertEquals(EditorCommandResult.Status.REJECTED, vetoed.status());
                assertEquals(List.of("BEFORE_VETO"), List.copyOf(paramPhases));
                assertTrue(
                        semanticPhases.isEmpty(),
                        "Vetoed OPEN_PARAMETER_GROUP_SETTING must not leak CubismOperationLifecycleEvent");

                // 2. Admitted rename -> both ParameterStructureLifecycleEvent and CubismOperationLifecycleEvent fire.
                paramPhases.clear();
                semanticPhases.clear();
                shouldVeto.set(false);
                paramAfterLatch[0] = new CountDownLatch(1);
                semAfterLatch[0] = new CountDownLatch(1);
                final EditorCommandResult admitted = service.execute(new EditorParameterGroupSettingRequest(
                        "ParamGroup2", "Brows Updated", "Desc", "ParamGroupNew"));
                assertEquals(EditorCommandResult.Status.EXECUTED, admitted.status());
                assertTrue(paramAfterLatch[0].await(5, TimeUnit.SECONDS));
                assertTrue(semAfterLatch[0].await(5, TimeUnit.SECONDS));
                assertEquals(List.of("BEFORE_VETO", "BEFORE", "ON", "AFTER:true"), List.copyOf(paramPhases));
                assertEquals(
                        List.of(
                                "SEM_BEFORE:MANAGE_PARAMETER_GROUPS",
                                "SEM_ON:MANAGE_PARAMETER_GROUPS",
                                "SEM_AFTER:MANAGE_PARAMETER_GROUPS:true"),
                        List.copyOf(semanticPhases));

                // 3. Vetoed description-only edit -> REJECTED with SET_GROUP_DESCRIPTION and zero semantic leak.
                paramPhases.clear();
                semanticPhases.clear();
                shouldVeto.set(true);
                final EditorCommandResult descVetoed = service.execute(
                        new EditorParameterGroupSettingRequest("ParamGroupNew", "Brows Updated", "Blocked desc"));
                assertEquals(EditorCommandResult.Status.REJECTED, descVetoed.status());
                assertEquals(List.of("BEFORE_VETO"), List.copyOf(paramPhases));
                assertTrue(
                        semanticPhases.isEmpty(),
                        "Vetoed description-only OPEN_PARAMETER_GROUP_SETTING must not leak CubismOperationLifecycleEvent");

                // 4. Admitted description-only edit -> fires SET_GROUP_DESCRIPTION 4-phase lifecycle and semantic
                // lifecycle.
                paramPhases.clear();
                semanticPhases.clear();
                shouldVeto.set(false);
                paramAfterLatch[0] = new CountDownLatch(1);
                semAfterLatch[0] = new CountDownLatch(1);
                final EditorCommandResult descOnly = service.execute(
                        new EditorParameterGroupSettingRequest("ParamGroupNew", "Brows Updated", "Only desc changed"));
                assertEquals(EditorCommandResult.Status.EXECUTED, descOnly.status());
                assertTrue(paramAfterLatch[0].await(5, TimeUnit.SECONDS));
                assertTrue(semAfterLatch[0].await(5, TimeUnit.SECONDS));
                assertEquals(List.of("BEFORE_VETO", "BEFORE", "ON", "AFTER:true"), List.copyOf(paramPhases));
                assertEquals(
                        List.of(
                                "SEM_BEFORE:MANAGE_PARAMETER_GROUPS",
                                "SEM_ON:MANAGE_PARAMETER_GROUPS",
                                "SEM_AFTER:MANAGE_PARAMETER_GROUPS:true"),
                        List.copyOf(semanticPhases));
            }
        } finally {
            scheduler.shutdown();
        }
    }

    @Test
    void textureAtlasCoordinatesBeforeVetoWithDeferredSemanticLifecycle() throws Exception {
        final RuntimeScheduler scheduler = RuntimeTestKit.scheduler();
        try {
            final RuntimeEventBroker broker = new RuntimeEventBroker(scheduler);
            final SemanticOperationLifecycleCoordinator semanticCoordinator =
                    new SemanticOperationLifecycleCoordinator();
            semanticCoordinator.attachEventBroker(broker);
            final TextureAtlasLifecycleEvents atlasEvents = new TextureAtlasLifecycleEvents();
            atlasEvents.attachEventBroker(broker);

            final List<String> atlasPhases = new CopyOnWriteArrayList<>();
            final List<String> semanticPhases = new CopyOnWriteArrayList<>();
            final AtomicBoolean shouldVeto = new AtomicBoolean(true);
            final CountDownLatch[] atlasAfterLatch = {new CountDownLatch(1)};
            final CountDownLatch[] semAfterLatch = {new CountDownLatch(1)};

            final RuntimeEventBroker.Owner vetoOwner = broker.admit("cmd.texture-atlas.veto");
            broker.subscribe(vetoOwner.key(), TextureAtlasLifecycleEvent.BeforeVeto.class, event -> {
                atlasPhases.add("BEFORE_VETO:" + event.operation());
                if (shouldVeto.get()) {
                    event.cancel("blocked by policy");
                }
            });
            vetoOwner.activate();

            final RuntimeEventBroker.Owner obsOwner = broker.admit("cmd.texture-atlas.obs");
            broker.subscribe(
                    obsOwner.key(),
                    TextureAtlasLifecycleEvent.Before.class,
                    e -> atlasPhases.add("BEFORE:" + e.operation()));
            broker.subscribe(
                    obsOwner.key(), TextureAtlasLifecycleEvent.On.class, e -> atlasPhases.add("ON:" + e.operation()));
            broker.subscribe(obsOwner.key(), TextureAtlasLifecycleEvent.After.class, e -> {
                atlasPhases.add("AFTER:" + e.operation() + ":" + e.succeeded());
                atlasAfterLatch[0].countDown();
            });
            broker.subscribe(
                    obsOwner.key(),
                    CubismOperationLifecycleEvent.Before.class,
                    e -> semanticPhases.add("SEM_BEFORE:" + e.operation().operation()));
            broker.subscribe(
                    obsOwner.key(),
                    CubismOperationLifecycleEvent.On.class,
                    e -> semanticPhases.add("SEM_ON:" + e.operation().operation()));
            broker.subscribe(obsOwner.key(), CubismOperationLifecycleEvent.After.class, e -> {
                semanticPhases.add("SEM_AFTER:" + e.operation().operation() + ":" + e.confirmed());
                semAfterLatch[0].countDown();
            });
            obsOwner.activate();

            final VerifiedExtendedEditorCommandsTest.FakeHost host = new VerifiedExtendedEditorCommandsTest.FakeHost();
            try (VerifiedEditorCommandAdapter verifiedAdapter = host.commandAdapter()) {
                verifiedAdapter.bindTextureAtlasLifecycleEvents(atlasEvents);
                final RuntimeEditorCommandService service = new RuntimeEditorCommandService(
                        verifiedAdapter,
                        fullFileAndModelGate(),
                        EditorFileCommandResolver.unavailable(),
                        () -> true,
                        semanticCoordinator);

                // 1. Vetoed existing-atlas update -> REJECTED, zero semantic events leaked.
                final EditorCommandResult vetoedUpdate =
                        service.execute(new EditorTextureAtlasRequest(2048, 2048, "BlockedUpdate"));
                assertEquals(EditorCommandResult.Status.REJECTED, vetoedUpdate.status());
                assertEquals(List.of("BEFORE_VETO:RESIZE_TEXTURE_ATLAS"), List.copyOf(atlasPhases));
                assertTrue(
                        semanticPhases.isEmpty(),
                        "Vetoed TEXTURE_ATLAS update must not leak CubismOperationLifecycleEvent");

                // 2. Admitted existing-atlas update -> both atlas and semantic lifecycles fire.
                atlasPhases.clear();
                semanticPhases.clear();
                shouldVeto.set(false);
                atlasAfterLatch[0] = new CountDownLatch(1);
                semAfterLatch[0] = new CountDownLatch(1);
                final EditorCommandResult admittedUpdate =
                        service.execute(new EditorTextureAtlasRequest(2048, 2048, "AllowedUpdate"));
                assertEquals(EditorCommandResult.Status.EXECUTED, admittedUpdate.status());
                assertTrue(atlasAfterLatch[0].await(5, TimeUnit.SECONDS));
                assertTrue(semAfterLatch[0].await(5, TimeUnit.SECONDS));
                assertEquals(
                        List.of(
                                "BEFORE_VETO:RESIZE_TEXTURE_ATLAS",
                                "BEFORE:RESIZE_TEXTURE_ATLAS",
                                "ON:RESIZE_TEXTURE_ATLAS",
                                "AFTER:RESIZE_TEXTURE_ATLAS:true"),
                        List.copyOf(atlasPhases));
                assertEquals(
                        List.of(
                                "SEM_BEFORE:UPDATE_MODEL_TEXTURES",
                                "SEM_ON:UPDATE_MODEL_TEXTURES",
                                "SEM_AFTER:UPDATE_MODEL_TEXTURES:true"),
                        List.copyOf(semanticPhases));
            }
        } finally {
            scheduler.shutdown();
        }
    }

    @Test
    void deferredFileCommandsSuppressSemanticEventsOnDownstreamVetoAndEmitWhenAdmitted() {
        final List<EditorFileCommand> guardedFileCommands = List.of(
                EditorFileCommand.REIMPORT_PSD,
                EditorFileCommand.REPLACE_MODEL,
                EditorFileCommand.REPLACE_MODEL_RESOURCE,
                EditorFileCommand.MODELING_TEMPLATE);

        for (final EditorFileCommand command : guardedFileCommands) {
            final RuntimeEventBroker broker = RuntimeEventBroker.synchronousOnly();
            final SemanticOperationLifecycleCoordinator semanticCoordinator =
                    new SemanticOperationLifecycleCoordinator();
            semanticCoordinator.attachEventBroker(broker);

            final List<String> events = new CopyOnWriteArrayList<>();
            final RuntimeEventBroker.Owner observer = broker.admit("deferred.file." + command.name());
            broker.subscribe(observer.key(), CubismOperationLifecycleEvent.class, event -> {
                if (event instanceof CubismOperationLifecycleEvent.Before) {
                    events.add("SEM_BEFORE:" + event.operation().operation());
                } else if (event instanceof CubismOperationLifecycleEvent.On) {
                    events.add("SEM_ON:" + event.operation().operation());
                } else if (event instanceof CubismOperationLifecycleEvent.After after) {
                    events.add("SEM_AFTER:" + event.operation().operation() + ":" + after.confirmed());
                }
            });
            observer.activate();

            final AtomicBoolean vetoDownstream = new AtomicBoolean(true);
            final EditorCommandAdapter vetoGuardedAdapter = new VetoGuardedTestAdapter(
                    resolved -> {
                        if (vetoDownstream.get()) {
                            return new EditorCommandResult(EditorCommandResult.Status.REJECTED, resolved.commandId());
                        }
                        return DeferredSemanticLifecycleScope.enterIfPresent(
                                () -> {
                                    events.add(
                                            "DOMAIN_WORK:" + resolved.command().name());
                                    return new EditorCommandResult(
                                            EditorCommandResult.Status.EXECUTED, resolved.commandId());
                                },
                                EditorCommandResult::executed);
                    },
                    req -> new EditorCommandResult(EditorCommandResult.Status.UNAVAILABLE, req.commandId()));

            final RuntimeEditorCommandService service = new RuntimeEditorCommandService(
                    vetoGuardedAdapter,
                    fullFileAndModelGate(),
                    req -> new ResolvedEditorFileCommand(
                            req.command(), Path.of("/tmp/" + req.file().displayName()), req.overwritePolicy(), false),
                    () -> true,
                    semanticCoordinator);

            final EditorFileCommandRequest request = new EditorFileCommandRequest(
                    command, handle(UserFileMode.READ, "sample.cmo3", false), EditorOverwritePolicy.REJECT_EXISTING);

            // 1. Downstream veto -> REJECTED and zero CubismOperationLifecycleEvent phases
            final EditorCommandResult vetoed = service.execute(request);
            assertEquals(EditorCommandResult.Status.REJECTED, vetoed.status(), command.id());
            assertTrue(events.isEmpty(), "Downstream veto must leak zero semantic events for " + command.id());

            // 2. Downstream admit -> Semantic Before wraps domain work, followed by On and After(true)
            vetoDownstream.set(false);
            final EditorCommandResult executed = service.execute(request);
            assertEquals(EditorCommandResult.Status.EXECUTED, executed.status(), command.id());
            assertEquals(4, events.size(), command.id() + " -> " + events);
            assertTrue(events.get(0).startsWith("SEM_BEFORE:"), command.id());
            assertEquals("DOMAIN_WORK:" + command.name(), events.get(1), command.id());
            assertTrue(events.get(2).startsWith("SEM_ON:"), command.id());
            assertTrue(events.get(3).endsWith(":true"), command.id());
        }
    }

    @Test
    void modelingTemplateVetoExceptionMapsToRejectedInsteadOfInvalidState(@TempDir final Path tempDir)
            throws IOException {
        final Path templateFile = tempDir.resolve("tpl.cmo3");
        Files.writeString(templateFile, "stub", StandardCharsets.UTF_8);

        final RuntimeEventBroker broker = RuntimeEventBroker.synchronousOnly();
        final SemanticOperationLifecycleCoordinator semanticCoordinator = new SemanticOperationLifecycleCoordinator();
        semanticCoordinator.attachEventBroker(broker);
        final List<String> semanticEvents = new CopyOnWriteArrayList<>();
        final RuntimeEventBroker.Owner observer = broker.admit("modeling-template.veto.observe");
        broker.subscribe(observer.key(), CubismOperationLifecycleEvent.class, e -> semanticEvents.add(e.toString()));
        observer.activate();

        final VerifiedMemberResolver minimalResolver = TestVerifiedResolvers.create(
                "5.3.05",
                "adapter.editor-ui.file-commands",
                Set.of("cubism.editor-ui.file-commands"),
                List.of(EditorTestFixtures.method("dummy.method", Object.class, "toString", "()Ljava/lang/String;")),
                RuntimeEditorCommandServiceTest.class.getClassLoader());
        final VerifiedEditorFileCommandOperations fileOps =
                new VerifiedEditorFileCommandOperations(minimalResolver, null, "app", null, file -> {
                    throw new LifecycleOperationVetoedException("Model template file apply", "blocked-by-policy");
                });
        final VerifiedSnapshotCommandExecutor snapshotExecutor = new VerifiedSnapshotCommandExecutor(fileOps);
        final EditorCommandAdapter vetoGuardedAdapter = new VetoGuardedTestAdapter(
                snapshotExecutor::modelingTemplate,
                req -> new EditorCommandResult(EditorCommandResult.Status.UNAVAILABLE, req.commandId()));
        final RuntimeEditorCommandService service = new RuntimeEditorCommandService(
                vetoGuardedAdapter,
                fullFileAndModelGate(),
                req -> new ResolvedEditorFileCommand(req.command(), templateFile, req.overwritePolicy(), false),
                () -> true,
                semanticCoordinator);
        final EditorFileCommandRequest request = new EditorFileCommandRequest(
                EditorFileCommand.MODELING_TEMPLATE,
                handle(UserFileMode.READ, "tpl.cmo3", false),
                EditorOverwritePolicy.REJECT_EXISTING);

        final EditorCommandResult result = service.execute(request);
        assertEquals(EditorCommandResult.Status.REJECTED, result.status());
        assertTrue(semanticEvents.isEmpty(), "MODELING_TEMPLATE veto must leak zero semantic lifecycle events");
    }

    @Test
    void exportEmbeddedModelCoordinatesTwoPhaseExportAndArchiveVetoWithoutLeakage(@TempDir final Path tempDir)
            throws IOException {
        final RuntimeEventBroker broker = RuntimeEventBroker.synchronousOnly();
        final SemanticOperationLifecycleCoordinator semanticCoordinator = new SemanticOperationLifecycleCoordinator();
        semanticCoordinator.attachEventBroker(broker);
        final ExportLifecycleCoordinator exportCoordinator = new ExportLifecycleCoordinator(broker);
        final RuntimeDocumentArchiveService archiveService = new RuntimeDocumentArchiveService();
        archiveService.attachEventBroker(broker);

        final List<String> trace = new CopyOnWriteArrayList<>();
        final AtomicBoolean vetoExport = new AtomicBoolean(false);
        final AtomicBoolean vetoArchive = new AtomicBoolean(false);

        final RuntimeEventBroker.Owner vetoOwner = broker.admit("two-phase.export.veto");
        broker.subscribe(vetoOwner.key(), ExportLifecycleEvent.BeforeVeto.class, event -> {
            trace.add("EXPORT_BEFORE_VETO");
            if (vetoExport.get()) {
                event.cancel("outer-export-veto");
            }
        });
        broker.subscribe(vetoOwner.key(), DocumentArchiveLifecycleEvent.BeforeVeto.class, event -> {
            trace.add("ARCHIVE_BEFORE_VETO");
            if (vetoArchive.get()) {
                event.cancel("inner-archive-veto");
            }
        });
        vetoOwner.activate();

        final RuntimeEventBroker.Owner observer = broker.admit("two-phase.export.observe");
        broker.subscribe(observer.key(), ExportLifecycleEvent.Before.class, e -> trace.add("EXPORT_BEFORE"));
        broker.subscribe(observer.key(), ExportLifecycleEvent.On.class, e -> trace.add("EXPORT_ON"));
        broker.subscribe(
                observer.key(), ExportLifecycleEvent.After.class, e -> trace.add("EXPORT_AFTER:" + e.succeeded()));
        broker.subscribe(observer.key(), CubismOperationLifecycleEvent.Before.class, e -> trace.add("SEM_BEFORE"));
        broker.subscribe(observer.key(), CubismOperationLifecycleEvent.On.class, e -> trace.add("SEM_ON"));
        broker.subscribe(
                observer.key(),
                CubismOperationLifecycleEvent.After.class,
                e -> trace.add("SEM_AFTER:" + e.confirmed()));
        broker.subscribe(observer.key(), DocumentArchiveLifecycleEvent.Before.class, e -> trace.add("ARCHIVE_BEFORE"));
        broker.subscribe(observer.key(), DocumentArchiveLifecycleEvent.On.class, e -> trace.add("ARCHIVE_ON"));
        broker.subscribe(
                observer.key(),
                DocumentArchiveLifecycleEvent.After.class,
                e -> trace.add("ARCHIVE_AFTER:" + e.succeeded()));
        observer.activate();

        final AtomicInteger adapterCalls = new AtomicInteger();
        final Path companionPath = tempDir.resolve("model.model3.json");
        final EditorCommandAdapter vetoGuardedAdapter = new VetoGuardedTestAdapter(
                resolved -> {
                    adapterCalls.incrementAndGet();
                    try {
                        final Path effectivePath = RuntimeModelExportHooks.resolveEffectivePath(resolved.file());
                        final boolean written = RuntimeModelExportHooks.writeExportBundle(
                                "doc-embed",
                                resolved.file(),
                                effectivePath,
                                new byte[] {1, 2, 3, 4},
                                Map.of(companionPath, "{\"Version\":3}".getBytes(StandardCharsets.UTF_8)),
                                path -> true);
                        return new EditorCommandResult(
                                written ? EditorCommandResult.Status.EXECUTED : EditorCommandResult.Status.REJECTED,
                                resolved.commandId());
                    } catch (IOException failure) {
                        return new EditorCommandResult(EditorCommandResult.Status.FAILED, resolved.commandId());
                    }
                },
                req -> new EditorCommandResult(EditorCommandResult.Status.UNAVAILABLE, req.commandId()));

        final Path moc3Target = tempDir.resolve("model.moc3");
        final RuntimeEditorCommandService service = new RuntimeEditorCommandService(
                vetoGuardedAdapter,
                fullFileAndModelGate(),
                req -> new ResolvedEditorFileCommand(req.command(), moc3Target, req.overwritePolicy(), true),
                () -> true,
                semanticCoordinator,
                exportCoordinator,
                () -> new RuntimeEditorCommandService.ExportIdentity(Optional.of("doc-embed"), Optional.of("model-1")));
        final EditorFileCommandRequest request = new EditorFileCommandRequest(
                EditorFileCommand.EXPORT_EMBEDDED_MODEL,
                handle(UserFileMode.WRITE, "model.moc3", true),
                EditorOverwritePolicy.REPLACE_EXISTING);

        final RuntimeModelExportHooks.Hook previousHook = RuntimeModelExportHooks.active();
        final RuntimeModelExportHooks.Hook archiveHook = new RuntimeModelExportHooks.Hook() {
            @Override
            public Path resolveTargetSavePath(final Path requestedPath) {
                return requestedPath;
            }

            @Override
            public Path exportRuntimeModel(
                    final String documentId, final Path requestedMoc3Path, final byte[] moc3Payload)
                    throws IOException {
                return archiveService.exportRuntimeModel(documentId, requestedMoc3Path, moc3Payload);
            }
        };
        try {
            RuntimeModelExportHooks.set(archiveHook);

            // 1. Outer ExportLifecycleEvent.BeforeVeto cancels: immediate REJECTED, adapter & archive veto never run
            vetoExport.set(true);
            vetoArchive.set(false);
            assertEquals(
                    EditorCommandResult.Status.REJECTED,
                    service.execute(request).status());
            assertEquals(0, adapterCalls.get());
            assertEquals(List.of("EXPORT_BEFORE_VETO"), List.copyOf(trace));
            assertFalse(Files.exists(moc3Target));
            assertFalse(Files.exists(companionPath));

            // 2. Inner DocumentArchiveLifecycleEvent.BeforeVeto cancels: zero Before/On/After on export, semantic, or
            // archive; zero disk writes
            trace.clear();
            vetoExport.set(false);
            vetoArchive.set(true);
            assertEquals(
                    EditorCommandResult.Status.REJECTED,
                    service.execute(request).status());
            assertEquals(1, adapterCalls.get());
            assertEquals(List.of("EXPORT_BEFORE_VETO", "ARCHIVE_BEFORE_VETO"), List.copyOf(trace));
            assertFalse(Files.exists(moc3Target));
            assertFalse(Files.exists(companionPath));

            // 3. Both allow: nested Before (Export -> Semantic -> Archive) and symmetric On/After(true)
            trace.clear();
            vetoArchive.set(false);
            assertEquals(
                    EditorCommandResult.Status.EXECUTED,
                    service.execute(request).status());
            assertEquals(
                    List.of(
                            "EXPORT_BEFORE_VETO",
                            "ARCHIVE_BEFORE_VETO",
                            "EXPORT_BEFORE",
                            "SEM_BEFORE",
                            "ARCHIVE_BEFORE",
                            "ARCHIVE_ON",
                            "ARCHIVE_AFTER:true",
                            "SEM_ON",
                            "SEM_AFTER:true",
                            "EXPORT_ON",
                            "EXPORT_AFTER:true"),
                    List.copyOf(trace));
            assertTrue(Files.exists(moc3Target));
            assertTrue(Files.exists(companionPath));

            // 4. Unbound RuntimeModelExportHooks (hook == null): still emits complete Export + Semantic lifecycle
            Files.deleteIfExists(moc3Target);
            Files.deleteIfExists(companionPath);
            trace.clear();
            RuntimeModelExportHooks.set(null);
            assertEquals(
                    EditorCommandResult.Status.EXECUTED,
                    service.execute(request).status());
            assertEquals(
                    List.of(
                            "EXPORT_BEFORE_VETO",
                            "EXPORT_BEFORE",
                            "SEM_BEFORE",
                            "SEM_ON",
                            "SEM_AFTER:true",
                            "EXPORT_ON",
                            "EXPORT_AFTER:true"),
                    List.copyOf(trace));
            assertTrue(Files.exists(moc3Target));
            assertTrue(Files.exists(companionPath));
        } finally {
            RuntimeModelExportHooks.set(previousHook);
        }
    }

    @Test
    void exportEmbeddedModelNizimaCoordinatesDeferredLifecycleAndVetoWithoutLeakage(@TempDir final Path tempDir)
            throws IOException {
        final RuntimeEventBroker broker = RuntimeEventBroker.synchronousOnly();
        final SemanticOperationLifecycleCoordinator semanticCoordinator = new SemanticOperationLifecycleCoordinator();
        semanticCoordinator.attachEventBroker(broker);
        final ExportLifecycleCoordinator exportCoordinator = new ExportLifecycleCoordinator(broker);

        final List<String> trace = new CopyOnWriteArrayList<>();
        final AtomicBoolean vetoExport = new AtomicBoolean(false);
        final AtomicBoolean throwArchiveVeto = new AtomicBoolean(false);

        final RuntimeEventBroker.Owner vetoOwner = broker.admit("nizima.export.veto");
        broker.subscribe(vetoOwner.key(), ExportLifecycleEvent.BeforeVeto.class, event -> {
            trace.add("EXPORT_BEFORE_VETO");
            if (vetoExport.get()) {
                event.cancel("nizima-export-veto");
            }
        });
        vetoOwner.activate();

        final RuntimeEventBroker.Owner observer = broker.admit("nizima.export.observe");
        broker.subscribe(observer.key(), ExportLifecycleEvent.Before.class, e -> trace.add("EXPORT_BEFORE"));
        broker.subscribe(observer.key(), ExportLifecycleEvent.On.class, e -> trace.add("EXPORT_ON"));
        broker.subscribe(
                observer.key(), ExportLifecycleEvent.After.class, e -> trace.add("EXPORT_AFTER:" + e.succeeded()));
        broker.subscribe(observer.key(), CubismOperationLifecycleEvent.Before.class, e -> trace.add("SEM_BEFORE"));
        broker.subscribe(observer.key(), CubismOperationLifecycleEvent.On.class, e -> trace.add("SEM_ON"));
        broker.subscribe(
                observer.key(),
                CubismOperationLifecycleEvent.After.class,
                e -> trace.add("SEM_AFTER:" + e.confirmed()));
        observer.activate();

        final Path bundleDir = Files.createDirectory(tempDir.resolve("nizima-lifecycle"));
        final Path moc3Target = bundleDir.resolve("model.moc3");
        final Path exportZip = bundleDir.resolve("export.zip");
        final Path previewZip = bundleDir.resolve("preview.zip");
        final Path originalZip = bundleDir.resolve("original.zip");
        final AtomicInteger adapterCalls = new AtomicInteger();

        final EditorCommandAdapter vetoGuardedAdapter = new VetoGuardedTestAdapter(
                resolved -> {
                    adapterCalls.incrementAndGet();
                    return switch (dev.turboism.adapter.cubism.command.export.NizimaThreeBundleZipExporter
                            .writeThreeBundleZips(
                                    bundleDir,
                                    exportZip,
                                    previewZip,
                                    originalZip,
                                    Map.of("model.moc3", new byte[] {1, 2, 3}),
                                    Map.of("model.moc3", new byte[] {1, 2, 3}),
                                    Map.of("model.cmo3", new byte[] {4, 5, 6}),
                                    path -> EditorFileUsePointGuard.admitBundleWrite(
                                                    bundleDir, path, resolved.overwritePolicy())
                                            .allowed(),
                                    (source, target) -> {
                                        if (throwArchiveVeto.get()) {
                                            throw new dev.turboism.core.event.DocumentArchiveExportVetoedException(
                                                    "nizima-archive-veto");
                                        }
                                        Files.move(source, target, java.nio.file.StandardCopyOption.REPLACE_EXISTING);
                                    })) {
                        case EXECUTED ->
                            new EditorCommandResult(EditorCommandResult.Status.EXECUTED, resolved.commandId());
                        case REJECTED ->
                            new EditorCommandResult(EditorCommandResult.Status.REJECTED, resolved.commandId());
                        case INVALID_STATE ->
                            new EditorCommandResult(EditorCommandResult.Status.INVALID_STATE, resolved.commandId());
                        case FAILED -> new EditorCommandResult(EditorCommandResult.Status.FAILED, resolved.commandId());
                    };
                },
                req -> new EditorCommandResult(EditorCommandResult.Status.UNAVAILABLE, req.commandId()));

        final RuntimeEditorCommandService service = new RuntimeEditorCommandService(
                vetoGuardedAdapter,
                fullFileAndModelGate(),
                req -> new ResolvedEditorFileCommand(req.command(), moc3Target, req.overwritePolicy(), true),
                () -> true,
                semanticCoordinator,
                exportCoordinator,
                () -> new RuntimeEditorCommandService.ExportIdentity(
                        Optional.of("doc-nizima"), Optional.of("model-1")));
        final EditorFileCommandRequest request = new EditorFileCommandRequest(
                EditorFileCommand.EXPORT_EMBEDDED_MODEL,
                handle(UserFileMode.WRITE, "model.moc3", true),
                EditorOverwritePolicy.REPLACE_EXISTING);

        // 1. Outer ExportLifecycleEvent.BeforeVeto cancels: immediate REJECTED, zero adapter calls, zero files
        vetoExport.set(true);
        assertEquals(
                EditorCommandResult.Status.REJECTED, service.execute(request).status());
        assertEquals(0, adapterCalls.get());
        assertEquals(List.of("EXPORT_BEFORE_VETO"), List.copyOf(trace));
        assertFalse(Files.exists(exportZip));
        assertFalse(Files.exists(previewZip));
        assertFalse(Files.exists(originalZip));

        // 2. DocumentArchiveExportVetoedException maps to REJECTED with zero files or temp leaks
        trace.clear();
        vetoExport.set(false);
        throwArchiveVeto.set(true);
        assertEquals(
                EditorCommandResult.Status.REJECTED, service.execute(request).status());
        assertEquals(1, adapterCalls.get());
        assertFalse(Files.exists(exportZip));
        assertFalse(Files.exists(previewZip));
        assertFalse(Files.exists(originalZip));
        try (var stream = Files.list(bundleDir)) {
            assertEquals(0L, stream.count(), "vetoed NIZIMA export must leave zero temp files");
        }

        // 3. Allowed execution emits full deferred Export + Semantic lifecycle and writes all 3 ZIPs
        trace.clear();
        throwArchiveVeto.set(false);
        assertEquals(
                EditorCommandResult.Status.EXECUTED, service.execute(request).status());
        assertEquals(
                List.of(
                        "EXPORT_BEFORE_VETO",
                        "EXPORT_BEFORE",
                        "SEM_BEFORE",
                        "SEM_ON",
                        "SEM_AFTER:true",
                        "EXPORT_ON",
                        "EXPORT_AFTER:true"),
                List.copyOf(trace));
        assertTrue(Files.isRegularFile(exportZip));
        assertTrue(Files.isRegularFile(previewZip));
        assertTrue(Files.isRegularFile(originalZip));
        assertFalse(Files.exists(moc3Target));
    }

    @Test
    void deferredParameterizedCommandsSuppressSemanticEventsOnDomainVetoAndEmitWhenAdmitted() {
        final RuntimeEventBroker broker = RuntimeEventBroker.synchronousOnly();
        final SemanticOperationLifecycleCoordinator semanticCoordinator = new SemanticOperationLifecycleCoordinator();
        semanticCoordinator.attachEventBroker(broker);
        final MeshEditLifecycleEvents meshEvents = new MeshEditLifecycleEvents();
        meshEvents.attachEventBroker(broker);
        final ModelObjectLifecycleEvents objectEvents = new ModelObjectLifecycleEvents();
        objectEvents.attachEventBroker(broker);

        final List<String> trace = new CopyOnWriteArrayList<>();
        final AtomicBoolean vetoMesh = new AtomicBoolean(true);
        final AtomicBoolean vetoObject = new AtomicBoolean(true);

        final RuntimeEventBroker.Owner vetoOwner = broker.admit("deferred.param.veto");
        broker.subscribe(vetoOwner.key(), MeshEditLifecycleEvent.BeforeVeto.class, event -> {
            trace.add("MESH_BEFORE_VETO:" + event.operation());
            if (vetoMesh.get()) {
                event.cancel("mesh-blocked");
            }
        });
        broker.subscribe(vetoOwner.key(), ModelObjectLifecycleEvent.BeforeVeto.class, event -> {
            trace.add("OBJECT_BEFORE_VETO:" + event.operation());
            if (vetoObject.get()) {
                event.cancel("object-blocked");
            }
        });
        vetoOwner.activate();

        final RuntimeEventBroker.Owner observer = broker.admit("deferred.param.observe");
        broker.subscribe(observer.key(), CubismOperationLifecycleEvent.Before.class, e -> trace.add("SEM_BEFORE"));
        broker.subscribe(observer.key(), CubismOperationLifecycleEvent.On.class, e -> trace.add("SEM_ON"));
        broker.subscribe(
                observer.key(),
                CubismOperationLifecycleEvent.After.class,
                e -> trace.add("SEM_AFTER:" + e.confirmed()));
        broker.subscribe(observer.key(), MeshEditLifecycleEvent.Before.class, e -> trace.add("MESH_BEFORE"));
        broker.subscribe(observer.key(), MeshEditLifecycleEvent.On.class, e -> trace.add("MESH_ON"));
        broker.subscribe(
                observer.key(), MeshEditLifecycleEvent.After.class, e -> trace.add("MESH_AFTER:" + e.succeeded()));
        broker.subscribe(observer.key(), ModelObjectLifecycleEvent.Before.class, e -> trace.add("OBJECT_BEFORE"));
        broker.subscribe(observer.key(), ModelObjectLifecycleEvent.On.class, e -> trace.add("OBJECT_ON"));
        broker.subscribe(
                observer.key(), ModelObjectLifecycleEvent.After.class, e -> trace.add("OBJECT_AFTER:" + e.succeeded()));
        observer.activate();

        final EditorCommandAdapter vetoGuardedAdapter = new VetoGuardedTestAdapter(
                resolved -> new EditorCommandResult(EditorCommandResult.Status.UNAVAILABLE, resolved.commandId()),
                request -> switch (request.command()) {
                    case RESIZE_ARTMESH_WITH_SCALE ->
                        meshEvents.runLifecycle(
                                MeshEditLifecycleEvent.Operation.RESIZE_WITH_SCALE,
                                1,
                                () -> new EditorCommandResult(EditorCommandResult.Status.REJECTED, request.commandId()),
                                () -> new EditorCommandResult(EditorCommandResult.Status.EXECUTED, request.commandId()),
                                EditorCommandResult::executed);
                    case GENERATE_MESH_IN_MODELING_MODE, GENERATE_MESH_IN_MESH_EDITOR_MODE ->
                        meshEvents.runLifecycle(
                                MeshEditLifecycleEvent.Operation.GENERATE_MESH,
                                1,
                                () -> new EditorCommandResult(EditorCommandResult.Status.REJECTED, request.commandId()),
                                () -> new EditorCommandResult(EditorCommandResult.Status.EXECUTED, request.commandId()),
                                EditorCommandResult::executed);
                    case AUTO_CREATE_DEFORMERS ->
                        EditorModelObjectLifecycleSupport.runCreateHeterogeneousBatch(
                                objectEvents,
                                List.of(new EditorModelObjectLifecycleSupport.CreateRequest(
                                        ModelObjectKind.WARP_DEFORMER, Optional.empty(), Optional.of("AutoDeformer"))),
                                () -> new EditorCommandResult(EditorCommandResult.Status.EXECUTED, request.commandId()),
                                result -> List.of(new EditorModelObjectLifecycleSupport.CreatedObject(
                                        ModelObjectKind.WARP_DEFORMER,
                                        new ModelObjectReference(ModelObjectKind.WARP_DEFORMER, "D_AUTO_1"),
                                        Optional.of("AutoDeformer"))));
                    default -> new EditorCommandResult(EditorCommandResult.Status.UNAVAILABLE, request.commandId());
                });

        final RuntimeEditorCommandService service = new RuntimeEditorCommandService(
                vetoGuardedAdapter, fullFileAndModelGate(), req -> null, () -> true, semanticCoordinator);

        final List<EditorParameterizedRequest> requests = List.of(
                new EditorResizeArtMeshWithScaleRequest(1.5, 1.5),
                new EditorGenerateMeshInModelingModeRequest(20, 20, 5),
                new EditorGenerateMeshInModelingModeRequest(20, 0, 5, 4, 2, 1.25f, 8, 64),
                EditorGenerateMeshInMeshEditorModeRequest.fromPreset("standard"),
                new EditorAutoCreateDeformersRequest(
                        "auto", true, Map.of(new ArtMeshId("ArtMesh1"), AutoDeformerSlot.FACE)));

        for (final EditorParameterizedRequest request : requests) {
            trace.clear();
            vetoMesh.set(true);
            vetoObject.set(true);
            final boolean isObject = request.command() == EditorParameterizedCommand.AUTO_CREATE_DEFORMERS;
            final EditorCommandResult vetoed = service.execute(request);
            assertEquals(
                    isObject ? EditorCommandResult.Status.FAILED : EditorCommandResult.Status.REJECTED,
                    vetoed.status(),
                    request.commandId());
            assertTrue(
                    trace.stream().noneMatch(entry -> entry.startsWith("SEM_")),
                    "Vetoed parameterized command must leak zero semantic events: " + request.commandId() + " -> "
                            + trace);

            trace.clear();
            vetoMesh.set(false);
            vetoObject.set(false);
            final EditorCommandResult executed = service.execute(request);
            assertEquals(EditorCommandResult.Status.EXECUTED, executed.status(), request.commandId());
            assertEquals(
                    isObject
                            ? List.of(
                                    "OBJECT_BEFORE_VETO:CREATE",
                                    "SEM_BEFORE",
                                    "OBJECT_BEFORE",
                                    "OBJECT_ON",
                                    "OBJECT_AFTER:true",
                                    "SEM_ON",
                                    "SEM_AFTER:true")
                            : List.of(
                                    "MESH_BEFORE_VETO:"
                                            + (request.command() == EditorParameterizedCommand.RESIZE_ARTMESH_WITH_SCALE
                                                    ? "RESIZE_WITH_SCALE"
                                                    : "GENERATE_MESH"),
                                    "SEM_BEFORE",
                                    "MESH_BEFORE",
                                    "MESH_ON",
                                    "MESH_AFTER:true",
                                    "SEM_ON",
                                    "SEM_AFTER:true"),
                    List.copyOf(trace),
                    request.commandId());
        }
    }

    @Test
    void unclaimedDeferredScopeDefensiveFallbackEmitsLifecycleOnExecutedAndExportCoordinatorIsIdempotent() {
        final RuntimeEventBroker broker = RuntimeEventBroker.synchronousOnly();
        final SemanticOperationLifecycleCoordinator semanticCoordinator = new SemanticOperationLifecycleCoordinator();
        semanticCoordinator.attachEventBroker(broker);
        final ExportLifecycleCoordinator exportCoordinator = new ExportLifecycleCoordinator(broker);

        final List<String> trace = new CopyOnWriteArrayList<>();
        final RuntimeEventBroker.Owner observer = broker.admit("deferred.fallback.observe");
        broker.subscribe(observer.key(), ExportLifecycleEvent.Before.class, e -> trace.add("EXPORT_BEFORE"));
        broker.subscribe(observer.key(), ExportLifecycleEvent.On.class, e -> trace.add("EXPORT_ON"));
        broker.subscribe(
                observer.key(), ExportLifecycleEvent.After.class, e -> trace.add("EXPORT_AFTER:" + e.succeeded()));
        broker.subscribe(observer.key(), CubismOperationLifecycleEvent.Before.class, e -> trace.add("SEM_BEFORE"));
        broker.subscribe(observer.key(), CubismOperationLifecycleEvent.On.class, e -> trace.add("SEM_ON"));
        broker.subscribe(
                observer.key(),
                CubismOperationLifecycleEvent.After.class,
                e -> trace.add("SEM_AFTER:" + e.confirmed()));
        observer.activate();

        // 1. Defensive fallback on VetoGuarded adapter that returns EXECUTED without claiming
        // DeferredSemanticLifecycleScope
        final EditorCommandAdapter unclaimedAdapter = new VetoGuardedTestAdapter(
                resolved -> new EditorCommandResult(EditorCommandResult.Status.EXECUTED, resolved.commandId()),
                req -> new EditorCommandResult(EditorCommandResult.Status.EXECUTED, req.commandId()));
        final RuntimeEditorCommandService service = new RuntimeEditorCommandService(
                unclaimedAdapter,
                fullFileAndModelGate(),
                req -> new ResolvedEditorFileCommand(
                        req.command(), Path.of("/tmp/" + req.file().displayName()), req.overwritePolicy(), true),
                () -> true,
                semanticCoordinator,
                exportCoordinator);

        assertEquals(
                EditorCommandResult.Status.EXECUTED,
                service.execute(new EditorFileCommandRequest(
                                EditorFileCommand.EXPORT_EMBEDDED_MODEL,
                                handle(UserFileMode.WRITE, "fallback.moc3", true),
                                EditorOverwritePolicy.REPLACE_EXISTING))
                        .status());
        assertEquals(
                List.of("EXPORT_BEFORE", "SEM_BEFORE", "SEM_ON", "SEM_AFTER:true", "EXPORT_ON", "EXPORT_AFTER:true"),
                List.copyOf(trace));

        // 2. ExportLifecycleCoordinator.beginDeferred: unactivated complete is no-op; activateBefore is idempotent
        trace.clear();
        final ExportLifecycleEvent.Descriptor descriptor = new ExportLifecycleEvent.Descriptor(
                ExportLifecycleEvent.Kind.EMBEDDED_MODEL,
                ExportLifecycleEvent.Origin.SDK_FILE_COMMAND,
                Optional.empty(),
                Optional.empty(),
                Optional.of("a.moc3"),
                Optional.of("export.embedded.model"));
        final ExportLifecycleCoordinator.Invocation unactivated = exportCoordinator.beginDeferred(descriptor);
        assertFalse(unactivated.isCancelled());
        assertFalse(unactivated.isBeforePublished());
        exportCoordinator.complete(unactivated, false, Optional.of("REJECTED"));
        assertTrue(trace.isEmpty(), "Unactivated deferred export invocation must be a strict no-op on complete");

        final ExportLifecycleCoordinator.Invocation activated = exportCoordinator.beginDeferred(descriptor);
        assertTrue(exportCoordinator.activateBefore(activated));
        assertFalse(exportCoordinator.activateBefore(activated), "activateBefore must be idempotent");
        assertTrue(activated.isBeforePublished());
        exportCoordinator.complete(activated, true, Optional.empty());
        assertEquals(List.of("EXPORT_BEFORE", "EXPORT_ON", "EXPORT_AFTER:true"), List.copyOf(trace));

        // 3. VerifiedEditorCommandAdapter is detected as VetoGuarded
        assertTrue(
                DeferredSemanticLifecycleScope.VetoGuarded.class.isAssignableFrom(VerifiedEditorCommandAdapter.class));
    }

    private static final class VetoGuardedTestAdapter
            implements EditorCommandAdapter, DeferredSemanticLifecycleScope.VetoGuarded {
        private final java.util.function.Function<ResolvedEditorFileCommand, EditorCommandResult> fileHandler;
        private final java.util.function.Function<EditorParameterizedRequest, EditorCommandResult> paramHandler;

        private VetoGuardedTestAdapter(
                final java.util.function.Function<ResolvedEditorFileCommand, EditorCommandResult> fileHandler,
                final java.util.function.Function<EditorParameterizedRequest, EditorCommandResult> paramHandler) {
            this.fileHandler = fileHandler;
            this.paramHandler = paramHandler;
        }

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
            return fileHandler.apply(command);
        }

        @Override
        public EditorCommandResult execute(final EditorParameterizedRequest command) {
            return paramHandler.apply(command);
        }
    }

    @Test
    void everyImportFileCommandMapsToAnImportLifecycleKind() {
        final Set<EditorFileCommand> expectedImportCommands = Set.of(
                EditorFileCommand.CSV_IMPORT_MODEL_IDS,
                EditorFileCommand.CSV_IMPORT_MODEL_IDS_PARAMETER,
                EditorFileCommand.IMPORT_MODEL_PART_PACKAGE,
                EditorFileCommand.IMPORT_SCENE_FROM_ANIMATION,
                EditorFileCommand.IMPORT_MOTION);
        for (final EditorFileCommand command : EditorFileCommand.values()) {
            final ImportLifecycleEvent.Kind mapped = RuntimeEditorCommandService.importKindOf(command);
            if (expectedImportCommands.contains(command)) {
                assertTrue(
                        mapped != null,
                        () -> "Import file command must map to an ImportLifecycleEvent.Kind: " + command);
            } else {
                assertTrue(
                        mapped == null,
                        () -> "Non-import file command must not map to an ImportLifecycleEvent.Kind: " + command);
            }
        }
        assertEquals(
                ImportLifecycleEvent.Kind.CSV_MODEL_IDS,
                RuntimeEditorCommandService.importKindOf(EditorFileCommand.CSV_IMPORT_MODEL_IDS));
        assertEquals(
                ImportLifecycleEvent.Kind.CSV_PARAMETER_VALUES,
                RuntimeEditorCommandService.importKindOf(EditorFileCommand.CSV_IMPORT_MODEL_IDS_PARAMETER));
        assertEquals(
                ImportLifecycleEvent.Kind.MODEL_PART_PACKAGE,
                RuntimeEditorCommandService.importKindOf(EditorFileCommand.IMPORT_MODEL_PART_PACKAGE));
        assertEquals(
                ImportLifecycleEvent.Kind.ANIMATION_SCENE,
                RuntimeEditorCommandService.importKindOf(EditorFileCommand.IMPORT_SCENE_FROM_ANIMATION));
        assertEquals(
                ImportLifecycleEvent.Kind.MOTION,
                RuntimeEditorCommandService.importKindOf(EditorFileCommand.IMPORT_MOTION));
    }

    @Test
    void allImportFileCommandsPublishImportLifecycleAndHonorBeforeVetoShortCircuit() throws Exception {
        final List<EditorFileCommand> importCommands = List.of(
                EditorFileCommand.CSV_IMPORT_MODEL_IDS,
                EditorFileCommand.CSV_IMPORT_MODEL_IDS_PARAMETER,
                EditorFileCommand.IMPORT_MODEL_PART_PACKAGE,
                EditorFileCommand.IMPORT_SCENE_FROM_ANIMATION,
                EditorFileCommand.IMPORT_MOTION);
        for (final EditorFileCommand command : importCommands) {
            final RuntimeScheduler scheduler = RuntimeTestKit.scheduler();
            try {
                final RuntimeEventBroker broker = new RuntimeEventBroker(scheduler);
                final SemanticOperationLifecycleCoordinator semantic = new SemanticOperationLifecycleCoordinator();
                semantic.attachEventBroker(broker);
                final ImportLifecycleCoordinator importLifecycle = new ImportLifecycleCoordinator(broker);

                final List<String> importPhases = new CopyOnWriteArrayList<>();
                final List<String> semanticPhases = new CopyOnWriteArrayList<>();
                final AtomicBoolean shouldVeto = new AtomicBoolean(true);
                final CountDownLatch allowedSettled = new CountDownLatch(1);
                final var vetoOwner = broker.pluginOwner("test.import.veto");
                final var obsOwner = broker.pluginOwner("test.import.obs");
                final var semOwner = broker.pluginOwner("test.import.sem");

                broker.subscribe(vetoOwner, ImportLifecycleEvent.BeforeVeto.class, e -> {
                    importPhases.add("BeforeVeto:" + e.descriptor().kind() + ":"
                            + e.descriptor().origin() + ":"
                            + e.descriptor().sourceName().orElse(""));
                    if (shouldVeto.get()) {
                        e.cancel("blocked-" + command.id());
                    }
                });
                broker.subscribe(obsOwner, ImportLifecycleEvent.Before.class, e -> importPhases.add("Before"));
                broker.subscribe(obsOwner, ImportLifecycleEvent.On.class, e -> importPhases.add("On"));
                broker.subscribe(obsOwner, ImportLifecycleEvent.After.class, e -> {
                    importPhases.add("After:" + e.succeeded());
                    allowedSettled.countDown();
                });
                broker.subscribe(
                        semOwner, CubismOperationLifecycleEvent.Before.class, e -> semanticPhases.add("SemBefore"));
                broker.subscribe(semOwner, CubismOperationLifecycleEvent.On.class, e -> semanticPhases.add("SemOn"));
                broker.subscribe(
                        semOwner, CubismOperationLifecycleEvent.After.class, e -> semanticPhases.add("SemAfter"));

                final AtomicInteger adapterCalls = new AtomicInteger();
                final EditorFileCommandResolver resolver = req -> new ResolvedEditorFileCommand(
                        req.command(), Path.of("/tmp/secret/input.bin"), req.overwritePolicy());
                final RuntimeEditorCommandService service = new RuntimeEditorCommandService(
                        adapter(adapterCalls),
                        gate(List.of(
                                permission(dev.turboism.adapter.cubism.CubismFacadeImpl.MODEL_READ_PERMISSION),
                                permission(dev.turboism.adapter.cubism.CubismFacadeImpl.MODEL_WRITE_PERMISSION),
                                permission(PermissionIds.TURBOISM_FILE_READ),
                                permission(PermissionIds.TURBOISM_FILE_WRITE),
                                permission(PermissionIds.TURBOISM_PROCESS))),
                        resolver,
                        () -> true,
                        semantic,
                        new ExportLifecycleCoordinator(broker),
                        importLifecycle,
                        () -> new RuntimeEditorCommandService.ExportIdentity(
                                Optional.of("doc-import"), Optional.of("model-import")));

                final EditorFileCommandRequest request = new EditorFileCommandRequest(
                        command, handle(UserFileMode.READ, "input.bin", false), EditorOverwritePolicy.REJECT_EXISTING);

                // 1. Vetoed path: REJECTED, adapter never invoked, zero subsequent import or semantic events.
                final EditorCommandResult vetoed = service.execute(request);
                assertEquals(EditorCommandResult.Status.REJECTED, vetoed.status(), command.id());
                assertEquals(0, adapterCalls.get(), command.id());
                assertEquals(1, importPhases.size(), command.id());
                assertTrue(semanticPhases.isEmpty(), command.id());

                // 2. Allowed path: EXECUTED, all four import phases published.
                importPhases.clear();
                shouldVeto.set(false);
                final EditorCommandResult executed = service.execute(request);
                assertEquals(EditorCommandResult.Status.EXECUTED, executed.status(), command.id());
                assertEquals(1, adapterCalls.get(), command.id());
                assertTrue(allowedSettled.await(2, TimeUnit.SECONDS), command.id());
                assertEquals(4, importPhases.size(), command.id());
                assertEquals(
                        "BeforeVeto:" + RuntimeEditorCommandService.importKindOf(command)
                                + ":SDK_FILE_COMMAND:input.bin",
                        importPhases.get(0));
                assertEquals("Before", importPhases.get(1));
                assertEquals("On", importPhases.get(2));
                assertEquals("After:true", importPhases.get(3));
            } finally {
                scheduler.shutdown();
            }
        }
    }

    @Test
    void importLifecycleDescriptorReflectsDestructiveReplaceForCsvParameterAndMotionImports() throws Exception {
        final RuntimeScheduler scheduler = RuntimeTestKit.scheduler();
        try {
            final RuntimeEventBroker broker = new RuntimeEventBroker(scheduler);
            final ImportLifecycleCoordinator importLifecycle = new ImportLifecycleCoordinator(broker);
            final List<ImportLifecycleEvent.Descriptor> descriptors = new CopyOnWriteArrayList<>();
            final var obsOwner = broker.pluginOwner("test.import.destructive");
            broker.subscribe(obsOwner, ImportLifecycleEvent.Before.class, e -> descriptors.add(e.descriptor()));

            final AtomicInteger adapterCalls = new AtomicInteger();
            final EditorFileCommandResolver resolver = req -> new ResolvedEditorFileCommand(
                    req.command(), Path.of("/tmp/secret/" + req.file().displayName()), req.overwritePolicy());
            final RuntimeEditorCommandService service = new RuntimeEditorCommandService(
                    adapter(adapterCalls),
                    fullFileAndModelGate(),
                    resolver,
                    () -> true,
                    null,
                    new ExportLifecycleCoordinator(broker),
                    importLifecycle,
                    () -> new RuntimeEditorCommandService.ExportIdentity(Optional.of("doc-1"), Optional.of("model-1")));

            // CSV parameter import: replaceExisting = false -> destructiveReplace = false
            service.execute(new EditorFileCommandRequest(
                    EditorFileCommand.CSV_IMPORT_MODEL_IDS_PARAMETER,
                    handle(UserFileMode.READ, "params.csv", false),
                    EditorOverwritePolicy.REJECT_EXISTING,
                    Optional.of(new EditorCsvParameterImportOptions(EditorCsvEncoding.UTF_8, false))));
            // CSV parameter import: replaceExisting = true -> destructiveReplace = true
            service.execute(new EditorFileCommandRequest(
                    EditorFileCommand.CSV_IMPORT_MODEL_IDS_PARAMETER,
                    handle(UserFileMode.READ, "params.csv", false),
                    EditorOverwritePolicy.REJECT_EXISTING,
                    Optional.of(new EditorCsvParameterImportOptions(EditorCsvEncoding.UTF_8, true))));
            // Motion import: overwriteExistingKeyframes = false -> destructiveReplace = false
            service.execute(new EditorFileCommandRequest(
                    EditorFileCommand.IMPORT_MOTION,
                    handle(UserFileMode.READ, "walk.motion3.json", false),
                    EditorOverwritePolicy.REJECT_EXISTING,
                    Optional.of(new EditorMotionImportOptions(
                            EditorModelTrackTarget.first(),
                            false,
                            EditorMotionImportOptions.DEFAULT_MTN_SIMPLIFICATION_THRESHOLD,
                            EditorMotionImportOptions.VersionMismatchPolicy.REJECT))));
            // Motion import: overwriteExistingKeyframes = true -> destructiveReplace = true
            service.execute(new EditorFileCommandRequest(
                    EditorFileCommand.IMPORT_MOTION,
                    handle(UserFileMode.READ, "walk.motion3.json", false),
                    EditorOverwritePolicy.REJECT_EXISTING,
                    Optional.of(EditorMotionImportOptions.defaults())));
            // Motion import: omitted options -> defaults().overwriteExistingKeyframes() == true
            service.execute(new EditorFileCommandRequest(
                    EditorFileCommand.IMPORT_MOTION,
                    handle(UserFileMode.READ, "walk.motion3.json", false),
                    EditorOverwritePolicy.REJECT_EXISTING));

            assertEquals(5, descriptors.size());
            assertFalse(descriptors.get(0).destructiveReplace());
            assertTrue(descriptors.get(1).destructiveReplace());
            assertFalse(descriptors.get(2).destructiveReplace());
            assertTrue(descriptors.get(3).destructiveReplace());
            assertTrue(descriptors.get(4).destructiveReplace());
        } finally {
            scheduler.shutdown();
        }
    }

    @Test
    void partPackageServiceImportPartsEmitsSingleFourPhaseImportLifecycleAndHonorsBeforeVeto() throws Exception {
        final RuntimeScheduler scheduler = RuntimeTestKit.scheduler();
        try {
            final RuntimeEventBroker broker = new RuntimeEventBroker(scheduler);
            final ImportLifecycleCoordinator importLifecycle = new ImportLifecycleCoordinator(broker);
            final List<String> phases = new CopyOnWriteArrayList<>();
            final AtomicBoolean shouldVeto = new AtomicBoolean(true);
            final CountDownLatch settled = new CountDownLatch(1);
            final var vetoOwner = broker.pluginOwner("test.partpkg.veto");
            final var obsOwner = broker.pluginOwner("test.partpkg.obs");

            broker.subscribe(vetoOwner, ImportLifecycleEvent.BeforeVeto.class, e -> {
                phases.add("BeforeVeto:" + e.descriptor().kind() + ":"
                        + e.descriptor().origin() + ":"
                        + e.descriptor().sourceName().orElse(""));
                if (shouldVeto.get()) {
                    e.cancel("part-import-vetoed");
                }
            });
            broker.subscribe(obsOwner, ImportLifecycleEvent.Before.class, e -> phases.add("Before"));
            broker.subscribe(obsOwner, ImportLifecycleEvent.On.class, e -> phases.add("On"));
            broker.subscribe(obsOwner, ImportLifecycleEvent.After.class, e -> {
                phases.add("After:" + e.succeeded());
                settled.countDown();
            });

            final AtomicInteger adapterCalls = new AtomicInteger();
            final EditorFileCommandResolver resolver = req -> new ResolvedEditorFileCommand(
                    req.command(), Path.of("/tmp/secret/" + req.file().displayName()), req.overwritePolicy());
            final var permissionsGate = fullFileAndModelGate();
            final EditorCommandAdapter commandAdapter = adapter(adapterCalls);
            final RuntimeEditorCommandService commandService = new RuntimeEditorCommandService(
                    commandAdapter,
                    permissionsGate,
                    resolver,
                    () -> true,
                    null,
                    new ExportLifecycleCoordinator(broker),
                    importLifecycle,
                    () -> new RuntimeEditorCommandService.ExportIdentity(Optional.of("doc-p"), Optional.of("model-p")));
            final RuntimePartPackageService partPackages = new RuntimePartPackageService(
                    commandService,
                    commandAdapter,
                    resolver,
                    permissionsGate,
                    () -> true,
                    importLifecycle,
                    () -> new RuntimeEditorCommandService.ExportIdentity(Optional.of("doc-p"), Optional.of("model-p")));

            final UserFileHandle source = handle(UserFileMode.READ, "eyes.cmp3", false);
            final EditorModelPartPackageImportOptions options = EditorModelPartPackageImportOptions.defaults();

            // 1. Vetoed path: REJECTED, 0 adapter calls, single BeforeVeto with SDK_PART_PACKAGE_SERVICE.
            final EditorCommandResult vetoed = partPackages.importParts(source, options);
            assertEquals(EditorCommandResult.Status.REJECTED, vetoed.status());
            assertEquals(0, adapterCalls.get());
            assertEquals(List.of("BeforeVeto:MODEL_PART_PACKAGE:SDK_PART_PACKAGE_SERVICE:eyes.cmp3"), phases);

            // 2. Allowed path: EXECUTED, 1 adapter call, exactly ONE 4-phase ImportLifecycleEvent (no duplicate).
            phases.clear();
            shouldVeto.set(false);
            final EditorCommandResult executed = partPackages.importParts(source, options);
            assertEquals(EditorCommandResult.Status.EXECUTED, executed.status());
            assertEquals(1, adapterCalls.get());
            assertTrue(settled.await(2, TimeUnit.SECONDS));
            assertEquals(
                    List.of(
                            "BeforeVeto:MODEL_PART_PACKAGE:SDK_PART_PACKAGE_SERVICE:eyes.cmp3",
                            "Before",
                            "On",
                            "After:true"),
                    phases);
        } finally {
            scheduler.shutdown();
        }
    }

    @Test
    void resolveActiveIdentityLogsWarningAndFallsBackToEmptyOnSupplierFailure() {
        final List<System.Logger.Level> loggedLevels = new CopyOnWriteArrayList<>();
        final List<Throwable> loggedThrowables = new CopyOnWriteArrayList<>();
        final List<String> diagnostics = new CopyOnWriteArrayList<>();
        final System.Logger recordingLogger = new System.Logger() {
            @Override
            public String getName() {
                return "test.identity";
            }

            @Override
            public boolean isLoggable(final Level level) {
                return true;
            }

            @Override
            public void log(
                    final Level level,
                    final java.util.ResourceBundle bundle,
                    final String msg,
                    final Throwable thrown) {
                loggedLevels.add(level);
                if (thrown != null) {
                    loggedThrowables.add(thrown);
                }
            }

            @Override
            public void log(
                    final Level level,
                    final java.util.ResourceBundle bundle,
                    final String format,
                    final Object... params) {
                loggedLevels.add(level);
            }
        };

        final RuntimeException boom = new IllegalStateException("workspace-unavailable");
        dev.turboism.runtime.log.RuntimeDiagnostics.clear();
        dev.turboism.runtime.log.RuntimeDiagnostics.install(
                (level, component, message, failure) -> diagnostics.add(level + ":" + component + ":" + message));
        try {
            final RuntimeEditorCommandService.ExportIdentity resolved =
                    RuntimeEditorCommandService.resolveActiveIdentity(
                            () -> {
                                throw boom;
                            },
                            recordingLogger);

            assertEquals(RuntimeEditorCommandService.ExportIdentity.EMPTY, resolved);
            assertEquals(List.of(System.Logger.Level.WARNING), loggedLevels);
            assertEquals(List.of(boom), loggedThrowables);
            assertTrue(
                    diagnostics.stream()
                            .anyMatch(entry -> entry.startsWith("WARN:editor-command:")
                                    && entry.contains("IllegalStateException")
                                    && entry.contains("workspace-unavailable")),
                    () -> "Expected RuntimeDiagnostics WARN entry, got: " + diagnostics);
        } finally {
            dev.turboism.runtime.log.RuntimeDiagnostics.clear();
        }
    }

    @Test
    void partPackageImportContinuesAndEmitsDiagnosticWhenActiveIdentitySupplierFails() throws Exception {
        final RuntimeScheduler scheduler = RuntimeTestKit.scheduler();
        final List<String> diagnostics = new CopyOnWriteArrayList<>();
        dev.turboism.runtime.log.RuntimeDiagnostics.clear();
        dev.turboism.runtime.log.RuntimeDiagnostics.install(
                (level, component, message, failure) -> diagnostics.add(level + ":" + component + ":" + message));
        try {
            final RuntimeEventBroker broker = new RuntimeEventBroker(scheduler);
            final ImportLifecycleCoordinator importLifecycle = new ImportLifecycleCoordinator(broker);
            final List<String> phases = new CopyOnWriteArrayList<>();
            final List<ImportLifecycleEvent.Descriptor> descriptors = new CopyOnWriteArrayList<>();
            final CountDownLatch settled = new CountDownLatch(1);
            final var owner = broker.pluginOwner("test.partpkg.identity.fail");

            broker.subscribe(owner, ImportLifecycleEvent.BeforeVeto.class, e -> {
                phases.add("BeforeVeto");
                descriptors.add(e.descriptor());
            });
            broker.subscribe(owner, ImportLifecycleEvent.Before.class, e -> phases.add("Before"));
            broker.subscribe(owner, ImportLifecycleEvent.On.class, e -> phases.add("On"));
            broker.subscribe(owner, ImportLifecycleEvent.After.class, e -> {
                phases.add("After:" + e.succeeded());
                settled.countDown();
            });

            final AtomicInteger adapterCalls = new AtomicInteger();
            final EditorFileCommandResolver resolver = req -> new ResolvedEditorFileCommand(
                    req.command(), Path.of("/tmp/secret/" + req.file().displayName()), req.overwritePolicy());
            final var permissionsGate = fullFileAndModelGate();
            final EditorCommandAdapter commandAdapter = adapter(adapterCalls);
            final java.util.function.Supplier<RuntimeEditorCommandService.ExportIdentity> failingSupplier = () -> {
                throw new IllegalStateException("workspace-identity-boom");
            };
            final RuntimeEditorCommandService commandService = new RuntimeEditorCommandService(
                    commandAdapter,
                    permissionsGate,
                    resolver,
                    () -> true,
                    null,
                    new ExportLifecycleCoordinator(broker),
                    importLifecycle,
                    failingSupplier);
            final RuntimePartPackageService partPackages = new RuntimePartPackageService(
                    commandService,
                    commandAdapter,
                    resolver,
                    permissionsGate,
                    () -> true,
                    importLifecycle,
                    failingSupplier);

            final UserFileHandle source = handle(UserFileMode.READ, "hair.cmp3", false);
            final EditorCommandResult outcome =
                    partPackages.importParts(source, EditorModelPartPackageImportOptions.defaults());

            assertEquals(EditorCommandResult.Status.EXECUTED, outcome.status());
            assertEquals(1, adapterCalls.get());
            assertTrue(settled.await(2, TimeUnit.SECONDS));
            assertEquals(List.of("BeforeVeto", "Before", "On", "After:true"), phases);
            assertEquals(1, descriptors.size());
            assertEquals(Optional.empty(), descriptors.get(0).documentId());
            assertEquals(Optional.empty(), descriptors.get(0).modelId());
            assertTrue(
                    diagnostics.stream()
                            .anyMatch(entry -> entry.startsWith("WARN:editor-command:")
                                    && entry.contains("IllegalStateException")
                                    && entry.contains("workspace-identity-boom")),
                    () -> "Expected RuntimeDiagnostics WARN entry, got: " + diagnostics);
        } finally {
            dev.turboism.runtime.log.RuntimeDiagnostics.clear();
            scheduler.shutdown();
        }
    }
}
