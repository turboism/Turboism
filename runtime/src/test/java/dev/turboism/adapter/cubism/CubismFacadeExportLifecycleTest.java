package dev.turboism.adapter.cubism;

import static dev.turboism.adapter.cubism.CubismFacadeTestFixtures.EXPORT;
import static dev.turboism.adapter.cubism.CubismFacadeTestFixtures.EXPORT_SETTINGS;
import static dev.turboism.adapter.cubism.CubismFacadeTestFixtures.FIXED_CLOCK;
import static dev.turboism.adapter.cubism.CubismFacadeTestFixtures.permission;
import static dev.turboism.adapter.cubism.CubismFacadeTestFixtures.sampleSource;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.turboism.adapter.cubism.lifecycle.EditorObjectLifecycleCoordinator;
import dev.turboism.adapter.cubism.lifecycle.ExportLifecycleCoordinator;
import dev.turboism.core.event.EventSubscriptionPermissionCatalog;
import dev.turboism.core.event.RuntimeEventBroker;
import dev.turboism.core.runtime.RuntimeScheduler;
import dev.turboism.permissions.CubismPermissionGate;
import dev.turboism.sdk.cubism.export.ExportLifecycleEvent;
import dev.turboism.sdk.cubism.expressionpose.NativeExpressionPoseService;
import dev.turboism.sdk.cubism.id.ModelId;
import dev.turboism.sdk.cubism.model.CubismMocExport;
import dev.turboism.sdk.cubism.model.CubismMocExportSettings;
import dev.turboism.sdk.cubism.model.CubismModel;
import dev.turboism.sdk.cubism.model.CubismModelAccess;
import dev.turboism.sdk.cubism.motionsync.MotionSyncService;
import dev.turboism.sdk.cubism.owproject.OwProjectService;
import dev.turboism.sdk.cubism.physics.PhysicsSimulatorService;
import dev.turboism.sdk.permission.PermissionIds;
import dev.turboism.sdk.ui.UserFileHandle;
import dev.turboism.testkit.RuntimeTestKit;
import java.lang.reflect.Proxy;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.BiFunction;
import java.util.function.Supplier;
import org.junit.jupiter.api.Test;

/**
 * Verifies unified {@link ExportLifecycleCoordinator} coverage across all six programmatic
 * export and save-as entry points on {@link CubismFacadeImpl} and {@link PermissionCheckedModel}.
 */
class CubismFacadeExportLifecycleTest {

    private static final String VETO_REASON = "compliance-policy-blocked";

    @Test
    void exportMocHonorsVetoSuccessAndFailureLifecycle() throws Exception {
        final AtomicInteger calls = new AtomicInteger();
        final AtomicReference<RuntimeException> failureToThrow = new AtomicReference<>();
        final CubismModel delegateModel = stubModel("model-moc-1", settings -> {
            calls.incrementAndGet();
            final RuntimeException failure = failureToThrow.get();
            if (failure != null) {
                throw failure;
            }
            return EXPORT;
        });

        try (Harness harness = new Harness(delegateModel, CubismEditorBridgePort.unavailable())) {
            // 1. Veto cancels before delegate invocation and emits no Before/On/After.
            harness.vetoNext(VETO_REASON);
            final IllegalStateException vetoed = assertThrows(
                    IllegalStateException.class,
                    () -> harness.facade.model().active().exportMoc(EXPORT_SETTINGS));
            assertTrue(vetoed.getMessage().contains(VETO_REASON));
            assertEquals(0, calls.get());
            assertEquals(List.of("BeforeVeto"), harness.phases);

            // 2. Permitted success emits BeforeVeto -> Before -> On -> After(true).
            harness.reset();
            final CubismMocExport result = harness.facade.model().active().exportMoc(EXPORT_SETTINGS);
            assertSame(EXPORT, result);
            assertEquals(1, calls.get());
            harness.awaitAfter();
            assertEquals(List.of("BeforeVeto", "Before", "On", "After:true"), harness.phases);
            final ExportLifecycleEvent.Descriptor descriptor =
                    harness.lastAfter.get().descriptor();
            assertEquals(ExportLifecycleEvent.Kind.EMBEDDED_MODEL, descriptor.kind());
            assertEquals(ExportLifecycleEvent.Origin.SDK_PROGRAMMATIC_EXPORT, descriptor.origin());
            assertEquals(Optional.of("document-1"), descriptor.documentId());
            assertEquals(Optional.of("model-moc-1"), descriptor.modelId());
            assertEquals(Optional.empty(), descriptor.targetName());
            assertEquals(Optional.of("model.exportMoc"), descriptor.commandId());
            assertEquals(Optional.empty(), harness.lastAfter.get().failureSummary());

            // 3. Permitted failure emits BeforeVeto -> Before -> After(false) and rethrows.
            harness.reset();
            failureToThrow.set(new IllegalArgumentException("moc write error"));
            assertThrows(
                    IllegalArgumentException.class,
                    () -> harness.facade.model().active().exportMoc(EXPORT_SETTINGS));
            assertEquals(2, calls.get());
            harness.awaitAfter();
            assertEquals(List.of("BeforeVeto", "Before", "After:false"), harness.phases);
            assertEquals(
                    Optional.of("IllegalArgumentException"),
                    harness.lastAfter.get().failureSummary());
        }
    }

    @Test
    void exportPhysicsJsonHonorsVetoSuccessUnavailableAndExceptionLifecycle() throws Exception {
        final AtomicInteger calls = new AtomicInteger();
        final AtomicReference<Supplier<PhysicsSimulatorService.PhysicsJsonExportResult>> behavior =
                new AtomicReference<>(
                        () -> new PhysicsSimulatorService.PhysicsJsonExportResult(true, "{\"Version\":3}", List.of()));
        final PhysicsSimulatorService physicsDelegate = stubPhysicsSimulator(includeFps -> {
            calls.incrementAndGet();
            return behavior.get().get();
        });

        try (Harness harness = new Harness(null, bridgeWithPhysics(physicsDelegate))) {
            // 1. Veto
            harness.vetoNext(VETO_REASON);
            final IllegalStateException vetoed = assertThrows(
                    IllegalStateException.class,
                    () -> harness.facade.physicsSimulator().exportPhysicsJson(true));
            assertTrue(vetoed.getMessage().contains(VETO_REASON));
            assertEquals(0, calls.get());
            assertEquals(List.of("BeforeVeto"), harness.phases);

            // 2. Permitted success
            harness.reset();
            final PhysicsSimulatorService.PhysicsJsonExportResult ok =
                    harness.facade.physicsSimulator().exportPhysicsJson(true);
            assertTrue(ok.available());
            assertEquals(1, calls.get());
            harness.awaitAfter();
            assertEquals(List.of("BeforeVeto", "Before", "On", "After:true"), harness.phases);
            final ExportLifecycleEvent.Descriptor descriptor =
                    harness.lastAfter.get().descriptor();
            assertEquals(ExportLifecycleEvent.Kind.PHYSICS_SETTINGS, descriptor.kind());
            assertEquals(ExportLifecycleEvent.Origin.SDK_PROGRAMMATIC_EXPORT, descriptor.origin());
            assertEquals(Optional.of("document-1"), descriptor.documentId());
            assertEquals(Optional.of("model-1"), descriptor.modelId());
            assertEquals(Optional.empty(), descriptor.targetName());
            assertEquals(Optional.of("physics.json.export"), descriptor.commandId());

            // 3. Permitted unavailable result
            harness.reset();
            behavior.set(() -> new PhysicsSimulatorService.PhysicsJsonExportResult(false, "", List.of()));
            final PhysicsSimulatorService.PhysicsJsonExportResult unavailable =
                    harness.facade.physicsSimulator().exportPhysicsJson(false);
            assertFalse(unavailable.available());
            harness.awaitAfter();
            assertEquals(List.of("BeforeVeto", "Before", "After:false"), harness.phases);
            assertEquals(Optional.of("UNAVAILABLE"), harness.lastAfter.get().failureSummary());

            // 4. Permitted exception
            harness.reset();
            behavior.set(() -> {
                throw new IllegalStateException("physics export crashed");
            });
            assertThrows(
                    IllegalStateException.class,
                    () -> harness.facade.physicsSimulator().exportPhysicsJson(true));
            harness.awaitAfter();
            assertEquals(List.of("BeforeVeto", "Before", "After:false"), harness.phases);
            assertEquals(
                    Optional.of("IllegalStateException"),
                    harness.lastAfter.get().failureSummary());
        }
    }

    @Test
    void exportMotionSyncJsonHonorsVetoSanitizationExceptionAndNestedReentrancy() throws Exception {
        final AtomicInteger noArgCalls = new AtomicInteger();
        final AtomicInteger pathCalls = new AtomicInteger();
        final AtomicReference<RuntimeException> failureToThrow = new AtomicReference<>();
        final AtomicReference<MotionSyncService> facadeServiceRef = new AtomicReference<>();

        final MotionSyncService delegate = stubMotionSync(
                () -> {
                    noArgCalls.incrementAndGet();
                    final RuntimeException failure = failureToThrow.get();
                    if (failure != null) {
                        throw failure;
                    }
                    return new MotionSyncService.MotionSyncJsonExportResult(true, 2, "{\"Version\":1}");
                },
                outputPath -> {
                    pathCalls.incrementAndGet();
                    // Simulate nested re-entrant call back into no-arg exportMotionSyncJson()
                    final MotionSyncService facadeService = facadeServiceRef.get();
                    if (facadeService != null) {
                        return facadeService.exportMotionSyncJson();
                    }
                    final RuntimeException failure = failureToThrow.get();
                    if (failure != null) {
                        throw failure;
                    }
                    return new MotionSyncService.MotionSyncJsonExportResult(true, 2, "{\"Version\":1}");
                });

        try (Harness harness = new Harness(null, CubismEditorBridgePort.unavailable())) {
            final MotionSyncService motionSync = harness.facade.motionSync(delegate);
            facadeServiceRef.set(motionSync);

            // 1. Veto on no-arg overload
            harness.vetoNext(VETO_REASON);
            assertThrows(IllegalStateException.class, motionSync::exportMotionSyncJson);
            assertEquals(0, noArgCalls.get());
            assertEquals(List.of("BeforeVeto"), harness.phases);

            // 2. Veto on Path overload
            harness.reset();
            harness.vetoNext(VETO_REASON);
            assertThrows(
                    IllegalStateException.class,
                    () -> motionSync.exportMotionSyncJson(Path.of("/secret/dir/avatar.motionsync3.json")));
            assertEquals(0, pathCalls.get());
            assertEquals(0, noArgCalls.get());
            assertEquals(List.of("BeforeVeto"), harness.phases);

            // 3. Permitted Path overload with nested no-arg call -> publishes ONLY ONCE with sanitized targetName
            harness.reset();
            final MotionSyncService.MotionSyncJsonExportResult result =
                    motionSync.exportMotionSyncJson(Path.of("/secret/dir/avatar.motionsync3.json"));
            assertTrue(result.available());
            assertEquals(1, pathCalls.get());
            assertEquals(1, noArgCalls.get());
            harness.awaitAfter();
            assertEquals(List.of("BeforeVeto", "Before", "On", "After:true"), harness.phases);
            final ExportLifecycleEvent.Descriptor descriptor =
                    harness.lastAfter.get().descriptor();
            assertEquals(ExportLifecycleEvent.Kind.MOTION_SYNC_SETTINGS, descriptor.kind());
            assertEquals(ExportLifecycleEvent.Origin.SDK_PROGRAMMATIC_EXPORT, descriptor.origin());
            assertEquals(Optional.of("avatar.motionsync3.json"), descriptor.targetName());
            assertEquals(Optional.of("motionSync.io.export"), descriptor.commandId());

            // 4. UserFileHandle overload sanitizes resolved path
            harness.reset();
            withWriteGrant(Path.of("/private/exports/handle.motionsync3.json"), handle -> {
                final MotionSyncService.MotionSyncJsonExportResult handleResult =
                        motionSync.exportMotionSyncJson(handle);
                assertTrue(handleResult.available());
            });
            harness.awaitAfter();
            assertEquals(List.of("BeforeVeto", "Before", "On", "After:true"), harness.phases);
            assertEquals(
                    Optional.of("handle.motionsync3.json"),
                    harness.lastAfter.get().descriptor().targetName());

            // 5. Exception propagates and publishes After(false) without On
            harness.reset();
            failureToThrow.set(new IllegalStateException("disk full"));
            assertThrows(IllegalStateException.class, motionSync::exportMotionSyncJson);
            harness.awaitAfter();
            assertEquals(List.of("BeforeVeto", "Before", "After:false"), harness.phases);
            assertEquals(
                    Optional.of("IllegalStateException"),
                    harness.lastAfter.get().failureSummary());
        }
    }

    @Test
    void saveExpressionToAndSavePoseToHonorVetoSanitizationAndLifecycle() throws Exception {
        final AtomicInteger exprCalls = new AtomicInteger();
        final AtomicInteger poseCalls = new AtomicInteger();
        final AtomicReference<RuntimeException> failureToThrow = new AtomicReference<>();
        final AtomicReference<Boolean> poseAvailable = new AtomicReference<>(true);

        final NativeExpressionPoseService delegate = stubExpressionPose(
                (name, target) -> {
                    exprCalls.incrementAndGet();
                    final RuntimeException failure = failureToThrow.get();
                    if (failure != null) {
                        throw failure;
                    }
                    return new NativeExpressionPoseService.ExpressionSnapshot(
                            name, target.toString(), 500, 500, false, List.of());
                },
                target -> {
                    poseCalls.incrementAndGet();
                    final RuntimeException failure = failureToThrow.get();
                    if (failure != null) {
                        throw failure;
                    }
                    return new NativeExpressionPoseService.PoseSnapshot(
                            poseAvailable.get(), true, target.toString(), 500, false, List.of(), List.of());
                });

        try (Harness harness = new Harness(null, CubismEditorBridgePort.unavailable())) {
            final NativeExpressionPoseService service = harness.facade.expressionPose(delegate);

            // 1. saveExpressionTo(Path) veto
            harness.vetoNext(VETO_REASON);
            final IllegalStateException exprVeto = assertThrows(
                    IllegalStateException.class,
                    () -> service.saveExpressionTo("happy", Path.of("/secret/exp/happy.exp3.json")));
            assertTrue(exprVeto.getMessage().contains(VETO_REASON));
            assertEquals(0, exprCalls.get());
            assertEquals(List.of("BeforeVeto"), harness.phases);

            // 2. saveExpressionTo(Path) success
            harness.reset();
            service.saveExpressionTo("happy", Path.of("/secret/exp/happy.exp3.json"));
            assertEquals(1, exprCalls.get());
            harness.awaitAfter();
            assertEquals(List.of("BeforeVeto", "Before", "On", "After:true"), harness.phases);
            final ExportLifecycleEvent.Descriptor exprDesc =
                    harness.lastAfter.get().descriptor();
            assertEquals(ExportLifecycleEvent.Kind.EXPRESSION, exprDesc.kind());
            assertEquals(ExportLifecycleEvent.Origin.SDK_PROGRAMMATIC_EXPORT, exprDesc.origin());
            assertEquals(Optional.of("happy.exp3.json"), exprDesc.targetName());
            assertEquals(Optional.of("expressionPose.expressions.save"), exprDesc.commandId());

            // 3. saveExpressionTo(UserFileHandle) success
            harness.reset();
            withWriteGrant(Path.of("/secret/exp/smile.exp3.json"), handle -> service.saveExpressionTo("smile", handle));
            assertEquals(2, exprCalls.get());
            harness.awaitAfter();
            assertEquals(List.of("BeforeVeto", "Before", "On", "After:true"), harness.phases);
            assertEquals(
                    Optional.of("smile.exp3.json"),
                    harness.lastAfter.get().descriptor().targetName());

            // 4. savePoseTo(Path) veto
            harness.reset();
            harness.vetoNext(VETO_REASON);
            final IllegalStateException poseVeto = assertThrows(
                    IllegalStateException.class, () -> service.savePoseTo(Path.of("/secret/pose/default.pose3.json")));
            assertTrue(poseVeto.getMessage().contains(VETO_REASON));
            assertEquals(0, poseCalls.get());
            assertEquals(List.of("BeforeVeto"), harness.phases);

            // 5. savePoseTo(Path) success
            harness.reset();
            service.savePoseTo(Path.of("/secret/pose/default.pose3.json"));
            assertEquals(1, poseCalls.get());
            harness.awaitAfter();
            assertEquals(List.of("BeforeVeto", "Before", "On", "After:true"), harness.phases);
            final ExportLifecycleEvent.Descriptor poseDesc =
                    harness.lastAfter.get().descriptor();
            assertEquals(ExportLifecycleEvent.Kind.POSE, poseDesc.kind());
            assertEquals(ExportLifecycleEvent.Origin.SDK_PROGRAMMATIC_EXPORT, poseDesc.origin());
            assertEquals(Optional.of("default.pose3.json"), poseDesc.targetName());
            assertEquals(Optional.of("expressionPose.pose.save"), poseDesc.commandId());

            // 6. savePoseTo(UserFileHandle) unavailable -> After(false)
            harness.reset();
            poseAvailable.set(false);
            withWriteGrant(Path.of("/secret/pose/handle.pose3.json"), service::savePoseTo);
            assertEquals(2, poseCalls.get());
            harness.awaitAfter();
            assertEquals(List.of("BeforeVeto", "Before", "After:false"), harness.phases);
            assertEquals(
                    Optional.of("handle.pose3.json"),
                    harness.lastAfter.get().descriptor().targetName());

            // 7. Exception on saveExpressionTo -> After(false)
            harness.reset();
            failureToThrow.set(new RuntimeException("io failure"));
            assertThrows(
                    RuntimeException.class,
                    () -> service.saveExpressionTo("angry", Path.of("/secret/exp/angry.exp3.json")));
            harness.awaitAfter();
            assertEquals(List.of("BeforeVeto", "Before", "After:false"), harness.phases);
            assertEquals(
                    Optional.of("RuntimeException"), harness.lastAfter.get().failureSummary());
        }
    }

    @Test
    void owProjectSaveProjectAsHonorsVetoSanitizationAndLifecycle() throws Exception {
        final AtomicInteger calls = new AtomicInteger();
        final AtomicReference<RuntimeException> failureToThrow = new AtomicReference<>();
        final AtomicReference<Boolean> loaded = new AtomicReference<>(true);

        final OwProjectService delegate = stubOwProject(target -> {
            calls.incrementAndGet();
            final RuntimeException failure = failureToThrow.get();
            if (failure != null) {
                throw failure;
            }
            return new OwProjectService.ProjectStateSnapshot(
                    loaded.get(), target.toString(), target.getFileName().toString(), false);
        });

        try (Harness harness = new Harness(null, CubismEditorBridgePort.unavailable())) {
            final OwProjectService owProject = harness.facade.owProject(delegate);

            // 1. Veto
            harness.vetoNext(VETO_REASON);
            final IllegalStateException vetoed = assertThrows(
                    IllegalStateException.class,
                    () -> owProject.saveProjectAs(Path.of("/secret/project/character.model3.json")));
            assertTrue(vetoed.getMessage().contains(VETO_REASON));
            assertEquals(0, calls.get());
            assertEquals(List.of("BeforeVeto"), harness.phases);

            // 2. Success (Path)
            harness.reset();
            owProject.saveProjectAs(Path.of("/secret/project/character.model3.json"));
            assertEquals(1, calls.get());
            harness.awaitAfter();
            assertEquals(List.of("BeforeVeto", "Before", "On", "After:true"), harness.phases);
            final ExportLifecycleEvent.Descriptor descriptor =
                    harness.lastAfter.get().descriptor();
            assertEquals(ExportLifecycleEvent.Kind.OW_MODEL_PROJECT, descriptor.kind());
            assertEquals(ExportLifecycleEvent.Origin.SDK_PROGRAMMATIC_EXPORT, descriptor.origin());
            assertEquals(Optional.of("character.model3.json"), descriptor.targetName());
            assertEquals(Optional.of("owProject.saveProjectAs"), descriptor.commandId());

            // 3. Success (UserFileHandle)
            harness.reset();
            withWriteGrant(Path.of("/secret/project/handle.model3.json"), owProject::saveProjectAs);
            assertEquals(2, calls.get());
            harness.awaitAfter();
            assertEquals(List.of("BeforeVeto", "Before", "On", "After:true"), harness.phases);
            assertEquals(
                    Optional.of("handle.model3.json"),
                    harness.lastAfter.get().descriptor().targetName());

            // 4. Unloaded project snapshot -> After(false)
            harness.reset();
            loaded.set(false);
            owProject.saveProjectAs(Path.of("/secret/project/empty.model3.json"));
            harness.awaitAfter();
            assertEquals(List.of("BeforeVeto", "Before", "After:false"), harness.phases);
            assertEquals(Optional.of("UNAVAILABLE"), harness.lastAfter.get().failureSummary());

            // 5. Exception -> After(false) and rethrow
            harness.reset();
            failureToThrow.set(new IllegalStateException("save failed"));
            assertThrows(
                    IllegalStateException.class,
                    () -> owProject.saveProjectAs(Path.of("/secret/project/fail.model3.json")));
            harness.awaitAfter();
            assertEquals(List.of("BeforeVeto", "Before", "After:false"), harness.phases);
            assertEquals(
                    Optional.of("IllegalStateException"),
                    harness.lastAfter.get().failureSummary());
        }
    }

    @Test
    void nestedActiveExportScopeSuppressesDuplicateLifecyclePublication() throws Exception {
        final AtomicInteger mocCalls = new AtomicInteger();
        final AtomicInteger physicsCalls = new AtomicInteger();
        final CubismModel delegateModel = stubModel("model-nested", settings -> {
            mocCalls.incrementAndGet();
            return EXPORT;
        });
        final PhysicsSimulatorService physicsDelegate = stubPhysicsSimulator(includeFps -> {
            physicsCalls.incrementAndGet();
            return new PhysicsSimulatorService.PhysicsJsonExportResult(true, "{}", List.of());
        });

        try (Harness harness = new Harness(delegateModel, bridgeWithPhysics(physicsDelegate))) {
            final ExportLifecycleCoordinator coordinator = harness.lifecycle.exportLifecycle();
            final ExportLifecycleEvent.Descriptor outerDescriptor = new ExportLifecycleEvent.Descriptor(
                    ExportLifecycleEvent.Kind.EMBEDDED_MODEL,
                    ExportLifecycleEvent.Origin.PROTECTED_EXPORT_ORCHESTRATOR,
                    Optional.of("document-1"),
                    Optional.of("model-nested"),
                    Optional.of("outer.moc3"),
                    Optional.empty());
            final ExportLifecycleCoordinator.Invocation outer = coordinator.begin(outerDescriptor);
            assertFalse(outer.isCancelled());
            coordinator.runWithinActiveScope(() -> {
                // Inner programmatic exports triggered under ProtectedExportOrchestrator or
                // RuntimeEditorCommandService must not double-publish lifecycle events.
                harness.facade.model().active().exportMoc(EXPORT_SETTINGS);
                harness.facade.physicsSimulator().exportPhysicsJson(true);
                return null;
            });
            coordinator.complete(outer, true, Optional.empty());
            harness.awaitAfter();

            assertEquals(1, mocCalls.get());
            assertEquals(1, physicsCalls.get());
            assertEquals(List.of("BeforeVeto", "Before", "On", "After:true"), harness.phases);
            assertEquals(
                    ExportLifecycleEvent.Origin.PROTECTED_EXPORT_ORCHESTRATOR,
                    harness.lastAfter.get().descriptor().origin());
        }
    }

    @Test
    void beforeVetoSubscriptionStillStrictlyRequiresExportInterceptPermission() {
        assertEquals(
                Set.of(PermissionIds.TURBOISM_CUBISM_EXPORT_INTERCEPT),
                EventSubscriptionPermissionCatalog.requiredPermissions(ExportLifecycleEvent.BeforeVeto.class));
    }

    private static void withWriteGrant(
            final Path resolvedPath, final java.util.function.Consumer<UserFileHandle> body) {
        final BiFunction<String, UserFileHandle, Path> previous = readPreviousWriteResolver();
        final UserFileHandle handle = (UserFileHandle) Proxy.newProxyInstance(
                UserFileHandle.class.getClassLoader(), new Class<?>[] {UserFileHandle.class}, (proxy, method, args) -> {
                    if ("displayName".equals(method.getName())) {
                        return resolvedPath.getFileName().toString();
                    }
                    if ("toString".equals(method.getName())) {
                        return "UserFileHandle[" + resolvedPath.getFileName() + "]";
                    }
                    if ("hashCode".equals(method.getName())) {
                        return System.identityHashCode(proxy);
                    }
                    if ("equals".equals(method.getName())) {
                        return proxy == args[0];
                    }
                    throw new UnsupportedOperationException(method.getName());
                });
        EditorTrackAssetGrantBridge.registerWriteFileResolver((pluginId, h) -> h == handle ? resolvedPath : null);
        try {
            body.accept(handle);
        } finally {
            EditorTrackAssetGrantBridge.registerWriteFileResolver(previous);
        }
    }

    @SuppressWarnings("unchecked")
    private static BiFunction<String, UserFileHandle, Path> readPreviousWriteResolver() {
        try {
            final var field = EditorTrackAssetGrantBridge.class.getDeclaredField("writeFileResolver");
            field.setAccessible(true);
            return (BiFunction<String, UserFileHandle, Path>) field.get(null);
        } catch (ReflectiveOperationException exception) {
            throw new AssertionError(exception);
        }
    }

    private static final class Harness implements AutoCloseable {
        final RuntimeScheduler scheduler = RuntimeTestKit.scheduler();
        final RuntimeEventBroker broker = new RuntimeEventBroker(scheduler);
        final EditorObjectLifecycleCoordinator lifecycle = new EditorObjectLifecycleCoordinator();
        final CubismFacadeImpl facade;
        final List<String> phases = new CopyOnWriteArrayList<>();
        final AtomicReference<ExportLifecycleEvent.After> lastAfter = new AtomicReference<>();
        private final AtomicReference<String> nextVetoReason = new AtomicReference<>();
        private volatile CountDownLatch afterLatch = new CountDownLatch(1);

        Harness(final CubismModel model, final CubismEditorBridgePort bridgePort) {
            lifecycle.attachEventBroker(broker);
            final var owner = broker.pluginOwner("test.export.observer");
            broker.subscribe(owner, ExportLifecycleEvent.BeforeVeto.class, event -> {
                phases.add("BeforeVeto");
                final String veto = nextVetoReason.getAndSet(null);
                if (veto != null) {
                    event.cancel(veto);
                }
            });
            broker.subscribe(owner, ExportLifecycleEvent.Before.class, event -> phases.add("Before"));
            broker.subscribe(owner, ExportLifecycleEvent.On.class, event -> phases.add("On"));
            broker.subscribe(owner, ExportLifecycleEvent.After.class, event -> {
                phases.add("After:" + event.succeeded());
                lastAfter.set(event);
                afterLatch.countDown();
            });

            final CubismPermissionGate gate = new CubismPermissionGate(
                    "test.plugin",
                    List.of(
                            permission(PermissionIds.TURBOISM_CUBISM_PROJECT_READ),
                            permission(PermissionIds.TURBOISM_CUBISM_MODEL_READ),
                            permission(PermissionIds.TURBOISM_CUBISM_MODEL_WRITE),
                            permission(PermissionIds.TURBOISM_FILE_READ),
                            permission(PermissionIds.TURBOISM_FILE_WRITE)),
                    new ArrayList<>()::add,
                    FIXED_CLOCK);

            final CubismFacadeImpl.Builder builder = CubismFacadeImpl.builder(sampleSource(), gate)
                    .editorObjectLifecycle(lifecycle)
                    .editorBridgeServices(bridgePort);
            if (model != null) {
                builder.modelAccess(new CubismModelAccess() {
                    @Override
                    public boolean isAvailable() {
                        return true;
                    }

                    @Override
                    public CubismModel active() {
                        return model;
                    }
                });
            }
            this.facade = builder.build();
        }

        void vetoNext(final String reason) {
            nextVetoReason.set(reason);
        }

        void reset() {
            phases.clear();
            lastAfter.set(null);
            nextVetoReason.set(null);
            afterLatch = new CountDownLatch(1);
        }

        void awaitAfter() throws InterruptedException {
            assertTrue(afterLatch.await(2, TimeUnit.SECONDS), "Timed out waiting for ExportLifecycleEvent.After");
        }

        @Override
        public void close() {
            lifecycle.close();
            scheduler.shutdown();
        }
    }

    private static CubismModel stubModel(
            final String modelId,
            final java.util.function.Function<CubismMocExportSettings, CubismMocExport> exporter) {
        return (CubismModel) Proxy.newProxyInstance(
                CubismModel.class.getClassLoader(), new Class<?>[] {CubismModel.class}, (proxy, method, args) -> {
                    if ("id".equals(method.getName())) {
                        return new ModelId(modelId);
                    }
                    if ("exportMoc".equals(method.getName())) {
                        return exporter.apply((CubismMocExportSettings) args[0]);
                    }
                    throw new UnsupportedOperationException(method.getName());
                });
    }

    private static PhysicsSimulatorService stubPhysicsSimulator(
            final java.util.function.Function<Boolean, PhysicsSimulatorService.PhysicsJsonExportResult> exporter) {
        return (PhysicsSimulatorService) Proxy.newProxyInstance(
                PhysicsSimulatorService.class.getClassLoader(),
                new Class<?>[] {PhysicsSimulatorService.class},
                (proxy, method, args) -> {
                    if ("exportPhysicsJson".equals(method.getName())) {
                        return exporter.apply((Boolean) args[0]);
                    }
                    throw new UnsupportedOperationException(method.getName());
                });
    }

    private static MotionSyncService stubMotionSync(
            final Supplier<MotionSyncService.MotionSyncJsonExportResult> noArgExporter,
            final java.util.function.Function<Path, MotionSyncService.MotionSyncJsonExportResult> pathExporter) {
        return (MotionSyncService) Proxy.newProxyInstance(
                MotionSyncService.class.getClassLoader(),
                new Class<?>[] {MotionSyncService.class},
                (proxy, method, args) -> {
                    if ("exportMotionSyncJson".equals(method.getName())) {
                        if (args == null || args.length == 0) {
                            return noArgExporter.get();
                        }
                        if (args[0] instanceof Path path) {
                            return pathExporter.apply(path);
                        }
                    }
                    throw new UnsupportedOperationException(method.getName());
                });
    }

    private static NativeExpressionPoseService stubExpressionPose(
            final BiFunction<String, Path, NativeExpressionPoseService.ExpressionSnapshot> saveExpr,
            final java.util.function.Function<Path, NativeExpressionPoseService.PoseSnapshot> savePose) {
        return (NativeExpressionPoseService) Proxy.newProxyInstance(
                NativeExpressionPoseService.class.getClassLoader(),
                new Class<?>[] {NativeExpressionPoseService.class},
                (proxy, method, args) -> {
                    if ("saveExpressionTo".equals(method.getName()) && args[1] instanceof Path path) {
                        return saveExpr.apply((String) args[0], path);
                    }
                    if ("savePoseTo".equals(method.getName()) && args[0] instanceof Path path) {
                        return savePose.apply(path);
                    }
                    throw new UnsupportedOperationException(method.getName());
                });
    }

    private static OwProjectService stubOwProject(
            final java.util.function.Function<Path, OwProjectService.ProjectStateSnapshot> saveProjectAs) {
        return (OwProjectService) Proxy.newProxyInstance(
                OwProjectService.class.getClassLoader(),
                new Class<?>[] {OwProjectService.class},
                (proxy, method, args) -> {
                    if ("saveProjectAs".equals(method.getName()) && args[0] instanceof Path path) {
                        return saveProjectAs.apply(path);
                    }
                    throw new UnsupportedOperationException(method.getName());
                });
    }

    private static CubismEditorBridgePort bridgeWithPhysics(final PhysicsSimulatorService physics) {
        final CubismEditorBridgePort unavailable = CubismEditorBridgePort.unavailable();
        return (CubismEditorBridgePort) Proxy.newProxyInstance(
                CubismEditorBridgePort.class.getClassLoader(),
                new Class<?>[] {CubismEditorBridgePort.class},
                (proxy, method, args) -> {
                    if ("physicsSimulator".equals(method.getName())) {
                        return physics;
                    }
                    return method.invoke(unavailable, args);
                });
    }
}
