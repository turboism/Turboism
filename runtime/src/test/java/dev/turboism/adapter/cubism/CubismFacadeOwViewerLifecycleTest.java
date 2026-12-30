package dev.turboism.adapter.cubism;

import static dev.turboism.adapter.cubism.CubismFacadeTestFixtures.FIXED_CLOCK;
import static dev.turboism.adapter.cubism.CubismFacadeTestFixtures.sampleSource;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.turboism.adapter.cubism.lifecycle.EditorObjectLifecycleCoordinator;
import dev.turboism.adapter.cubism.permission.EditorTrackAssetGrantBridge;
import dev.turboism.core.event.PluginEventBus;
import dev.turboism.core.event.RuntimeEventBroker;
import dev.turboism.permissions.CubismPermissionGate;
import dev.turboism.sdk.cubism.animation.AnimationParameterBookmarkService;
import dev.turboism.sdk.cubism.event.CubismOperation;
import dev.turboism.sdk.cubism.event.CubismOperationLifecycleEvent;
import dev.turboism.sdk.cubism.event.CubismOperationOrigin;
import dev.turboism.sdk.cubism.event.OwViewerLifecycleEvent;
import dev.turboism.sdk.cubism.export.ExportLifecycleEvent;
import dev.turboism.sdk.cubism.expressionpose.NativeExpressionPoseService;
import dev.turboism.sdk.cubism.model.CubismModel;
import dev.turboism.sdk.cubism.motionsync.MotionSyncService;
import dev.turboism.sdk.cubism.owdiagnostics.OwDiagnosticsService;
import dev.turboism.sdk.cubism.owhitarea.OwHitAreaService;
import dev.turboism.sdk.cubism.owmodelsettings.OwModelSettingsService;
import dev.turboism.sdk.cubism.owmotion.OwMotionService;
import dev.turboism.sdk.cubism.owpreview.OwPreviewService;
import dev.turboism.sdk.cubism.owproject.OwProjectService;
import dev.turboism.sdk.cubism.owuserdata.OwUserDataService;
import dev.turboism.sdk.cubism.physics.PhysicsSimulatorService;
import dev.turboism.sdk.permission.CubismPermissionException;
import dev.turboism.sdk.permission.PermissionIds;
import dev.turboism.sdk.plugin.PluginDescriptor;
import dev.turboism.sdk.ui.UserFileHandle;
import dev.turboism.test.Stubs;
import java.lang.reflect.Proxy;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.BiFunction;
import java.util.function.Consumer;
import java.util.function.Supplier;
import org.junit.jupiter.api.Test;

/**
 * Verifies 4-phase {@link OwViewerLifecycleEvent} and paired {@link CubismOperationLifecycleEvent}
 * publication, {@link OwViewerLifecycleEvent.BeforeVeto} short-circuiting, failure settlement, and
 * {@code turboism.cubism.ow-viewer.intercept} permission enforcement across all 7 OW & MotionSync
 * preset/model-settings write services.
 */
final class CubismFacadeOwViewerLifecycleTest {

    @Test
    void allSixOwAndMotionSyncWriteServicesEmitFourPhaseLifecycleAndCubismOperation() {
        final Harness harness = new Harness();

        // 1. NativeExpressionPoseService
        harness.clear();
        harness.facade.expressionPose().openWindow();
        assertFourPhase(
                harness,
                OwViewerLifecycleEvent.Operation.OPEN_EXPRESSION_POSE_WINDOW,
                CubismOperation.MANAGE_OW_EXPRESSION_POSE);

        harness.clear();
        harness.facade.expressionPose().deleteExpression("Smile");
        assertFourPhase(
                harness, OwViewerLifecycleEvent.Operation.DELETE_EXPRESSION, CubismOperation.MANAGE_OW_EXPRESSION_POSE);
        assertEquals(Optional.of("Smile"), harness.lastOwSubjectId);

        // 2. MotionSyncService (presets & OW audio)
        harness.clear();
        harness.facade.motionSync().savePresets();
        assertFourPhase(
                harness,
                OwViewerLifecycleEvent.Operation.SAVE_MOTION_SYNC_PRESETS,
                CubismOperation.MANAGE_MOTION_SYNC_PRESETS);

        harness.clear();
        harness.facade.motionSync().resetPresets();
        assertFourPhase(
                harness,
                OwViewerLifecycleEvent.Operation.RESET_MOTION_SYNC_PRESETS,
                CubismOperation.MANAGE_MOTION_SYNC_PRESETS);

        harness.clear();
        harness.facade.motionSync().renamePreset("PresetA", "PresetB");
        assertFourPhase(
                harness,
                OwViewerLifecycleEvent.Operation.RENAME_MOTION_SYNC_PRESET,
                CubismOperation.MANAGE_MOTION_SYNC_PRESETS);

        // 3. OwHitAreaService
        harness.clear();
        harness.facade.owHitAreas().deleteHitArea("HitAreaHead");
        assertFourPhase(
                harness, OwViewerLifecycleEvent.Operation.DELETE_OW_HIT_AREA, CubismOperation.MANAGE_OW_HIT_AREAS);

        // 4. OwMotionService
        harness.clear();
        harness.facade.owMotions().previewStop();
        assertFourPhase(
                harness, OwViewerLifecycleEvent.Operation.STOP_OW_MOTION_PREVIEW, CubismOperation.MANAGE_OW_MOTIONS);

        // 5. OwUserDataService
        harness.clear();
        harness.facade.owUserData().unloadUserData();
        assertFourPhase(
                harness, OwViewerLifecycleEvent.Operation.UNLOAD_OW_USER_DATA, CubismOperation.MANAGE_OW_USER_DATA);

        // 6. OwProjectService
        harness.clear();
        harness.facade.owProject().saveProject();
        assertFourPhase(harness, OwViewerLifecycleEvent.Operation.SAVE_OW_PROJECT, CubismOperation.UPDATE_OW_PROJECT);

        harness.clear();
        harness.facade.owProject().saveProjectAs(Path.of("model.model3.json"));
        assertFourPhase(
                harness, OwViewerLifecycleEvent.Operation.SAVE_OW_PROJECT_AS, CubismOperation.UPDATE_OW_PROJECT);
        assertEquals(Optional.of("model.model3.json"), harness.lastOwSubjectId);

        harness.clear();
        harness.facade.owProject().setDirty(true);
        assertFourPhase(
                harness, OwViewerLifecycleEvent.Operation.SET_OW_PROJECT_DIRTY, CubismOperation.UPDATE_OW_PROJECT);
        assertEquals(Optional.of("dirty:true"), harness.lastOwSubjectId);

        // 7. OwModelSettingsService
        harness.clear();
        harness.facade.owModelSettings().applyPhysicsToModel(1f / 60f);
        assertFourPhase(
                harness,
                OwViewerLifecycleEvent.Operation.APPLY_OW_PHYSICS_TO_MODEL,
                CubismOperation.UPDATE_OW_MODEL_SETTINGS);

        harness.clear();
        harness.facade
                .owModelSettings()
                .updateModelSettings(
                        new OwModelSettingsService.ModelSettingsUpdateRequest(Boolean.TRUE, false, List.of()));
        assertFourPhase(
                harness,
                OwViewerLifecycleEvent.Operation.UPDATE_OW_MODEL_SETTINGS,
                CubismOperation.UPDATE_OW_MODEL_SETTINGS);

        harness.clear();
        harness.facade
                .owModelSettings()
                .updateTextureSettings(new OwModelSettingsService.TextureSettingsUpdateRequest(Boolean.TRUE, 0, null));
        assertFourPhase(
                harness,
                OwViewerLifecycleEvent.Operation.UPDATE_OW_TEXTURE_SETTINGS,
                CubismOperation.UPDATE_OW_MODEL_SETTINGS);
        assertEquals(Optional.of("texture:0"), harness.lastOwSubjectId);

        assertEquals(14, harness.delegateCalls.get());
    }

    @Test
    void beforeVetoBlocksOwModelSettingsWritesAndSuppressesAllSubsequentPhases() {
        final Harness harness = new Harness();
        harness.shouldVeto.set(true);

        final IllegalStateException physicsVeto = assertThrows(
                IllegalStateException.class,
                () -> harness.facade.owModelSettings().applyPhysicsToModel(1f / 60f));
        assertTrue(physicsVeto.getMessage().contains("blocked-by-ow-policy"));
        assertEquals(0, harness.delegateCalls.get());
        assertEquals(List.of("BeforeVeto:APPLY_OW_PHYSICS_TO_MODEL"), harness.owPhases);
        assertTrue(harness.opPhases.isEmpty());

        harness.clear();
        final IllegalStateException modelSettingsVeto = assertThrows(
                IllegalStateException.class,
                () -> harness.facade
                        .owModelSettings()
                        .updateModelSettings(new OwModelSettingsService.ModelSettingsUpdateRequest(
                                Boolean.FALSE, false, List.of())));
        assertTrue(modelSettingsVeto.getMessage().contains("blocked-by-ow-policy"));
        assertEquals(0, harness.delegateCalls.get());
        assertEquals(List.of("BeforeVeto:UPDATE_OW_MODEL_SETTINGS"), harness.owPhases);
        assertTrue(harness.opPhases.isEmpty());

        harness.clear();
        final IllegalStateException textureSettingsVeto = assertThrows(
                IllegalStateException.class,
                () -> harness.facade
                        .owModelSettings()
                        .updateTextureSettings(
                                new OwModelSettingsService.TextureSettingsUpdateRequest(Boolean.TRUE, 1, null)));
        assertTrue(textureSettingsVeto.getMessage().contains("blocked-by-ow-policy"));
        assertEquals(0, harness.delegateCalls.get());
        assertEquals(List.of("BeforeVeto:UPDATE_OW_TEXTURE_SETTINGS"), harness.owPhases);
        assertTrue(harness.opPhases.isEmpty());
    }

    @Test
    void beforeVetoBlocksHostWriteAndSuppressesAllSubsequentPhases() {
        final Harness harness = new Harness();
        harness.shouldVeto.set(true);

        final IllegalStateException veto = assertThrows(
                IllegalStateException.class, () -> harness.facade.owProject().saveProject());
        assertTrue(veto.getMessage().contains("blocked-by-ow-policy"));
        assertEquals(0, harness.delegateCalls.get(), "vetoed write must not invoke host delegate");
        assertEquals(List.of("BeforeVeto:SAVE_OW_PROJECT"), harness.owPhases);
        assertTrue(harness.opPhases.isEmpty(), "vetoed write must not publish any CubismOperationLifecycleEvent");
    }

    @Test
    void delegateFailureEmitsBeforeAndAfterFalseWithoutOn() {
        final Harness harness = new Harness();
        harness.throwOnDelegate.set(true);

        final IllegalStateException error = assertThrows(
                IllegalStateException.class, () -> harness.facade.motionSync().savePresets());
        assertEquals("simulated-host-failure", error.getMessage());
        assertEquals(1, harness.delegateCalls.get());
        assertEquals(
                List.of(
                        "BeforeVeto:SAVE_MOTION_SYNC_PRESETS",
                        "Before:SAVE_MOTION_SYNC_PRESETS",
                        "After:SAVE_MOTION_SYNC_PRESETS:false"),
                harness.owPhases);
        assertEquals(
                List.of("OpBefore:MANAGE_MOTION_SYNC_PRESETS", "OpAfter:MANAGE_MOTION_SYNC_PRESETS"), harness.opPhases);
    }

    @Test
    void permissionGateEnforcesOwViewerInterceptSeparatelyFromModelObserve() {
        final RuntimeEventBroker broker = RuntimeEventBroker.synchronousOnly();
        final EditorObjectLifecycleCoordinator coordinator = new EditorObjectLifecycleCoordinator();
        coordinator.attachEventBroker(broker);

        // Observe-only plugin: rejected from subscribing to BeforeVeto, still receives Before/On/After.
        final PluginDescriptor observerDescriptor = Stubs.pluginDescriptor(
                "plugin.ow.observer",
                List.of(
                        Stubs.permissionRef(PermissionIds.TURBOISM_EVENT_SUBSCRIBE),
                        Stubs.permissionRef(PermissionIds.TURBOISM_CUBISM_MODEL_OBSERVE)));
        final RuntimeEventBroker.Owner observer = broker.admit(observerDescriptor);
        final PluginEventBus observerBus = new PluginEventBus(broker, observer.key(), (permissionId, operation) -> {
            if (PermissionIds.TURBOISM_EVENT_SUBSCRIBE.equals(permissionId)
                    || PermissionIds.TURBOISM_CUBISM_MODEL_OBSERVE.equals(permissionId)) {
                return;
            }
            throw new CubismPermissionException("missing " + permissionId);
        });
        assertThrows(
                CubismPermissionException.class,
                () -> observerBus.subscribe(OwViewerLifecycleEvent.BeforeVeto.class, e -> {}));
        final List<String> observerEvents = new ArrayList<>();
        observerBus.subscribe(OwViewerLifecycleEvent.Before.class, e -> observerEvents.add("Before:" + e.operation()));
        observerBus.subscribe(OwViewerLifecycleEvent.On.class, e -> observerEvents.add("On:" + e.operation()));
        observerBus.subscribe(
                OwViewerLifecycleEvent.After.class,
                e -> observerEvents.add("After:" + e.operation() + ":" + e.succeeded()));
        observer.activate();

        // Intercept-granted plugin: allowed to subscribe to BeforeVeto and veto.
        final PluginDescriptor interceptorDescriptor = Stubs.pluginDescriptor(
                "plugin.ow.interceptor",
                List.of(
                        Stubs.permissionRef(PermissionIds.TURBOISM_EVENT_SUBSCRIBE),
                        Stubs.permissionRef(PermissionIds.TURBOISM_CUBISM_OW_VIEWER_INTERCEPT)));
        final RuntimeEventBroker.Owner interceptor = broker.admit(interceptorDescriptor);
        final PluginEventBus interceptorBus =
                new PluginEventBus(broker, interceptor.key(), (permissionId, operation) -> {
                    if (PermissionIds.TURBOISM_EVENT_SUBSCRIBE.equals(permissionId)
                            || PermissionIds.TURBOISM_CUBISM_OW_VIEWER_INTERCEPT.equals(permissionId)) {
                        return;
                    }
                    throw new CubismPermissionException("missing " + permissionId);
                });
        final AtomicBoolean vetoEnabled = new AtomicBoolean(false);
        interceptorBus.subscribe(OwViewerLifecycleEvent.BeforeVeto.class, e -> {
            if (vetoEnabled.get()) {
                e.cancel("interceptor-denied");
            }
        });
        interceptor.activate();

        final AtomicInteger calls = new AtomicInteger();
        final CubismFacadeImpl facade = buildFacade(coordinator, calls, new AtomicBoolean(false));

        // 1. Not vetoed -> observer receives Before/On/After
        facade.owUserData().unloadUserData();
        assertEquals(
                List.of("Before:UNLOAD_OW_USER_DATA", "On:UNLOAD_OW_USER_DATA", "After:UNLOAD_OW_USER_DATA:true"),
                observerEvents);
        assertEquals(1, calls.get());

        // 2. Vetoed by authorized interceptor -> observer sees nothing, delegate not called
        observerEvents.clear();
        vetoEnabled.set(true);
        final IllegalStateException error = assertThrows(
                IllegalStateException.class, () -> facade.owUserData().unloadUserData());
        assertTrue(error.getMessage().contains("interceptor-denied"));
        assertTrue(observerEvents.isEmpty());
        assertEquals(1, calls.get());
    }

    @Test
    void exportBeforeVetoCancelsAllEightOwExportOverloadsWithoutLeakingOuterPhases() {
        final Harness harness = new Harness();
        harness.shouldVetoExport.set(true);

        final Path projectPath = Path.of("project.model3.json");
        final Path exprPath = Path.of("smile.exp3.json");
        final Path posePath = Path.of("pose.pose3.json");

        assertExportVetoedCleanly(
                harness,
                OwViewerLifecycleEvent.Operation.SAVE_EXPRESSION_POSE_PROJECT_AS,
                ExportLifecycleEvent.Kind.OW_MODEL_PROJECT,
                () -> harness.facade.expressionPose().saveProjectAs(projectPath));
        withWriteGrant(
                projectPath,
                handle -> assertExportVetoedCleanly(
                        harness,
                        OwViewerLifecycleEvent.Operation.SAVE_EXPRESSION_POSE_PROJECT_AS,
                        ExportLifecycleEvent.Kind.OW_MODEL_PROJECT,
                        () -> harness.facade.expressionPose().saveProjectAs(handle)));

        assertExportVetoedCleanly(
                harness,
                OwViewerLifecycleEvent.Operation.SAVE_EXPRESSION_TO,
                ExportLifecycleEvent.Kind.EXPRESSION,
                () -> harness.facade.expressionPose().saveExpressionTo("Smile", exprPath));
        withWriteGrant(
                exprPath,
                handle -> assertExportVetoedCleanly(
                        harness,
                        OwViewerLifecycleEvent.Operation.SAVE_EXPRESSION_TO,
                        ExportLifecycleEvent.Kind.EXPRESSION,
                        () -> harness.facade.expressionPose().saveExpressionTo("Smile", handle)));

        assertExportVetoedCleanly(
                harness,
                OwViewerLifecycleEvent.Operation.SAVE_POSE_TO,
                ExportLifecycleEvent.Kind.POSE,
                () -> harness.facade.expressionPose().savePoseTo(posePath));
        withWriteGrant(
                posePath,
                handle -> assertExportVetoedCleanly(
                        harness,
                        OwViewerLifecycleEvent.Operation.SAVE_POSE_TO,
                        ExportLifecycleEvent.Kind.POSE,
                        () -> harness.facade.expressionPose().savePoseTo(handle)));

        assertExportVetoedCleanly(
                harness,
                OwViewerLifecycleEvent.Operation.SAVE_OW_PROJECT_AS,
                ExportLifecycleEvent.Kind.OW_MODEL_PROJECT,
                () -> harness.facade.owProject().saveProjectAs(projectPath));
        withWriteGrant(
                projectPath,
                handle -> assertExportVetoedCleanly(
                        harness,
                        OwViewerLifecycleEvent.Operation.SAVE_OW_PROJECT_AS,
                        ExportLifecycleEvent.Kind.OW_MODEL_PROJECT,
                        () -> harness.facade.owProject().saveProjectAs(handle)));
    }

    @Test
    void owViewerBeforeVetoShortCircuitsBeforeExportVetoOnOwExportOverload() {
        final Harness harness = new Harness();
        harness.shouldVeto.set(true);
        harness.shouldVetoExport.set(true);

        final IllegalStateException veto = assertThrows(
                IllegalStateException.class,
                () -> harness.facade.owProject().saveProjectAs(Path.of("project.model3.json")));
        assertTrue(veto.getMessage().contains("blocked-by-ow-policy"));
        assertEquals(0, harness.delegateCalls.get());
        assertEquals(List.of("BeforeVeto:SAVE_OW_PROJECT_AS"), harness.owPhases);
        assertTrue(harness.opPhases.isEmpty());
        assertTrue(harness.exportPhases.isEmpty(), "OW veto must short-circuit before ExportLifecycleEvent.BeforeVeto");
    }

    @Test
    void owWriteExportNormalPathEmitsFullNestedThreeFamilyLifecycle() {
        final Harness harness = new Harness();
        harness.returnValidSnapshots.set(true);

        harness.clear();
        harness.facade.expressionPose().saveProjectAs(Path.of("project.model3.json"));
        assertEquals(
                List.of(
                        "BeforeVeto:SAVE_EXPRESSION_POSE_PROJECT_AS",
                        "ExportBeforeVeto:OW_MODEL_PROJECT",
                        "Before:SAVE_EXPRESSION_POSE_PROJECT_AS",
                        "OpBefore:MANAGE_OW_EXPRESSION_POSE",
                        "ExportBefore:OW_MODEL_PROJECT",
                        "ExportOn:OW_MODEL_PROJECT",
                        "ExportAfter:OW_MODEL_PROJECT:true",
                        "OpOn:MANAGE_OW_EXPRESSION_POSE",
                        "OpAfter:MANAGE_OW_EXPRESSION_POSE",
                        "On:SAVE_EXPRESSION_POSE_PROJECT_AS",
                        "After:SAVE_EXPRESSION_POSE_PROJECT_AS:true"),
                harness.allPhases);

        harness.clear();
        harness.facade.expressionPose().saveExpressionTo("Smile", Path.of("smile.exp3.json"));
        assertEquals(
                List.of(
                        "BeforeVeto:SAVE_EXPRESSION_TO",
                        "ExportBeforeVeto:EXPRESSION",
                        "Before:SAVE_EXPRESSION_TO",
                        "OpBefore:MANAGE_OW_EXPRESSION_POSE",
                        "ExportBefore:EXPRESSION",
                        "ExportOn:EXPRESSION",
                        "ExportAfter:EXPRESSION:true",
                        "OpOn:MANAGE_OW_EXPRESSION_POSE",
                        "OpAfter:MANAGE_OW_EXPRESSION_POSE",
                        "On:SAVE_EXPRESSION_TO",
                        "After:SAVE_EXPRESSION_TO:true"),
                harness.allPhases);

        harness.clear();
        harness.facade.expressionPose().savePoseTo(Path.of("pose.pose3.json"));
        assertEquals(
                List.of(
                        "BeforeVeto:SAVE_POSE_TO",
                        "ExportBeforeVeto:POSE",
                        "Before:SAVE_POSE_TO",
                        "OpBefore:MANAGE_OW_EXPRESSION_POSE",
                        "ExportBefore:POSE",
                        "ExportOn:POSE",
                        "ExportAfter:POSE:true",
                        "OpOn:MANAGE_OW_EXPRESSION_POSE",
                        "OpAfter:MANAGE_OW_EXPRESSION_POSE",
                        "On:SAVE_POSE_TO",
                        "After:SAVE_POSE_TO:true"),
                harness.allPhases);

        harness.clear();
        harness.facade.owProject().saveProjectAs(Path.of("project.model3.json"));
        assertEquals(
                List.of(
                        "BeforeVeto:SAVE_OW_PROJECT_AS",
                        "ExportBeforeVeto:OW_MODEL_PROJECT",
                        "Before:SAVE_OW_PROJECT_AS",
                        "OpBefore:UPDATE_OW_PROJECT",
                        "ExportBefore:OW_MODEL_PROJECT",
                        "ExportOn:OW_MODEL_PROJECT",
                        "ExportAfter:OW_MODEL_PROJECT:true",
                        "OpOn:UPDATE_OW_PROJECT",
                        "OpAfter:UPDATE_OW_PROJECT",
                        "On:SAVE_OW_PROJECT_AS",
                        "After:SAVE_OW_PROJECT_AS:true"),
                harness.allPhases);
        assertEquals(4, harness.delegateCalls.get());
    }

    @Test
    void owWriteExportHostFailureEmitsPairedFailureAfterAcrossAllThreeFamilies() {
        final Harness harness = new Harness();
        harness.throwOnDelegate.set(true);

        final IllegalStateException error = assertThrows(
                IllegalStateException.class,
                () -> harness.facade.owProject().saveProjectAs(Path.of("project.model3.json")));
        assertEquals("simulated-host-failure", error.getMessage());
        assertEquals(1, harness.delegateCalls.get());
        assertEquals(
                List.of(
                        "BeforeVeto:SAVE_OW_PROJECT_AS",
                        "ExportBeforeVeto:OW_MODEL_PROJECT",
                        "Before:SAVE_OW_PROJECT_AS",
                        "OpBefore:UPDATE_OW_PROJECT",
                        "ExportBefore:OW_MODEL_PROJECT",
                        "ExportAfter:OW_MODEL_PROJECT:false",
                        "OpAfter:UPDATE_OW_PROJECT",
                        "After:SAVE_OW_PROJECT_AS:false"),
                harness.allPhases);
    }

    @Test
    void owWriteExportSkipsExportVetoAndLifecycleWhenExportScopeAlreadyActiveOnThread() {
        final Harness harness = new Harness();
        harness.shouldVetoExport.set(true);
        harness.returnValidSnapshots.set(true);

        harness.coordinator.exportLifecycle().runWithinActiveScope(() -> {
            harness.facade.owProject().saveProjectAs(Path.of("project.model3.json"));
            return null;
        });

        assertEquals(1, harness.delegateCalls.get());
        assertTrue(harness.exportPhases.isEmpty(), "reentrant export scope must skip ExportLifecycleEvent");
        assertFourPhase(
                harness, OwViewerLifecycleEvent.Operation.SAVE_OW_PROJECT_AS, CubismOperation.UPDATE_OW_PROJECT);
    }

    private static void assertExportVetoedCleanly(
            final Harness harness,
            final OwViewerLifecycleEvent.Operation expectedOwOp,
            final ExportLifecycleEvent.Kind expectedExportKind,
            final Runnable action) {
        harness.clear();
        final int callsBefore = harness.delegateCalls.get();
        final IllegalStateException veto = assertThrows(IllegalStateException.class, action::run);
        assertTrue(veto.getMessage().contains("blocked-by-export-policy"));
        assertEquals(callsBefore, harness.delegateCalls.get(), "vetoed export must not invoke host delegate");
        assertEquals(List.of("BeforeVeto:" + expectedOwOp), harness.owPhases);
        assertTrue(harness.opPhases.isEmpty(), "vetoed export must not publish any CubismOperationLifecycleEvent");
        assertEquals(List.of("ExportBeforeVeto:" + expectedExportKind), harness.exportPhases);
        assertEquals(
                List.of("BeforeVeto:" + expectedOwOp, "ExportBeforeVeto:" + expectedExportKind), harness.allPhases);
    }

    private static void withWriteGrant(final Path resolvedPath, final Consumer<UserFileHandle> body) {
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

    private static void assertFourPhase(
            final Harness harness,
            final OwViewerLifecycleEvent.Operation expectedOwOp,
            final CubismOperation expectedCubismOp) {
        assertEquals(
                List.of(
                        "BeforeVeto:" + expectedOwOp,
                        "Before:" + expectedOwOp,
                        "On:" + expectedOwOp,
                        "After:" + expectedOwOp + ":true"),
                harness.owPhases);
        assertEquals(
                List.of("OpBefore:" + expectedCubismOp, "OpOn:" + expectedCubismOp, "OpAfter:" + expectedCubismOp),
                harness.opPhases);
    }

    private static CubismFacadeImpl buildFacade(
            final EditorObjectLifecycleCoordinator coordinator,
            final AtomicInteger delegateCalls,
            final AtomicBoolean throwOnDelegate) {
        return buildFacade(coordinator, delegateCalls, throwOnDelegate, new AtomicBoolean(false));
    }

    private static CubismFacadeImpl buildFacade(
            final EditorObjectLifecycleCoordinator coordinator,
            final AtomicInteger delegateCalls,
            final AtomicBoolean throwOnDelegate,
            final AtomicBoolean returnValidSnapshots) {
        final List<dev.turboism.sdk.permission.PluginPermission> allPermissions = PermissionIds.KNOWN_IDS.stream()
                .map(CubismFacadeTestFixtures::permission)
                .toList();
        final CubismPermissionGate gate =
                new CubismPermissionGate("plugin.ow.test", allPermissions, audit -> {}, FIXED_CLOCK);
        final CubismEditorBridgePort bridge = new StubBridgePort(delegateCalls, throwOnDelegate, returnValidSnapshots);
        return CubismFacadeImpl.builder(sampleSource(), gate)
                .editorObjectLifecycle(coordinator)
                .editorBridgeServices(bridge)
                .build();
    }

    private static final class Harness {
        final RuntimeEventBroker broker = RuntimeEventBroker.synchronousOnly();
        final EditorObjectLifecycleCoordinator coordinator = new EditorObjectLifecycleCoordinator();
        final AtomicBoolean shouldVeto = new AtomicBoolean(false);
        final AtomicBoolean shouldVetoExport = new AtomicBoolean(false);
        final AtomicBoolean throwOnDelegate = new AtomicBoolean(false);
        final AtomicBoolean returnValidSnapshots = new AtomicBoolean(false);
        final AtomicInteger delegateCalls = new AtomicInteger(0);
        final List<String> owPhases = new ArrayList<>();
        final List<String> opPhases = new ArrayList<>();
        final List<String> exportPhases = new ArrayList<>();
        final List<String> allPhases = new ArrayList<>();
        Optional<String> lastOwSubjectId = Optional.empty();
        final CubismFacadeImpl facade;

        Harness() {
            coordinator.attachEventBroker(broker);
            final RuntimeEventBroker.Owner owner = broker.admit("ow.lifecycle.test");
            broker.subscribe(owner.key(), OwViewerLifecycleEvent.BeforeVeto.class, event -> {
                final String entry = "BeforeVeto:" + event.operation();
                owPhases.add(entry);
                allPhases.add(entry);
                lastOwSubjectId = event.subjectId();
                if (shouldVeto.get()) {
                    event.cancel("blocked-by-ow-policy");
                }
            });
            broker.subscribe(owner.key(), OwViewerLifecycleEvent.Before.class, event -> {
                final String entry = "Before:" + event.operation();
                owPhases.add(entry);
                allPhases.add(entry);
                lastOwSubjectId = event.subjectId();
            });
            broker.subscribe(owner.key(), OwViewerLifecycleEvent.On.class, event -> {
                final String entry = "On:" + event.operation();
                owPhases.add(entry);
                allPhases.add(entry);
                lastOwSubjectId = event.subjectId();
            });
            broker.subscribe(owner.key(), OwViewerLifecycleEvent.After.class, event -> {
                final String entry = "After:" + event.operation() + ":" + event.succeeded();
                owPhases.add(entry);
                allPhases.add(entry);
                lastOwSubjectId = event.subjectId();
            });
            broker.subscribe(owner.key(), CubismOperationLifecycleEvent.Before.class, event -> {
                assertEquals(
                        CubismOperationOrigin.TURBOISM_API, event.operation().origin());
                final String entry = "OpBefore:" + event.operation().operation();
                opPhases.add(entry);
                allPhases.add(entry);
            });
            broker.subscribe(owner.key(), CubismOperationLifecycleEvent.On.class, event -> {
                final String entry = "OpOn:" + event.operation().operation();
                opPhases.add(entry);
                allPhases.add(entry);
            });
            broker.subscribe(owner.key(), CubismOperationLifecycleEvent.After.class, event -> {
                final String entry = "OpAfter:" + event.operation().operation();
                opPhases.add(entry);
                allPhases.add(entry);
            });
            broker.subscribe(owner.key(), ExportLifecycleEvent.BeforeVeto.class, event -> {
                final String entry = "ExportBeforeVeto:" + event.descriptor().kind();
                exportPhases.add(entry);
                allPhases.add(entry);
                if (shouldVetoExport.get()) {
                    event.cancel("blocked-by-export-policy");
                }
            });
            broker.subscribe(owner.key(), ExportLifecycleEvent.Before.class, event -> {
                final String entry = "ExportBefore:" + event.descriptor().kind();
                exportPhases.add(entry);
                allPhases.add(entry);
            });
            broker.subscribe(owner.key(), ExportLifecycleEvent.On.class, event -> {
                final String entry = "ExportOn:" + event.descriptor().kind();
                exportPhases.add(entry);
                allPhases.add(entry);
            });
            broker.subscribe(owner.key(), ExportLifecycleEvent.After.class, event -> {
                final String entry = "ExportAfter:" + event.descriptor().kind() + ":" + event.succeeded();
                exportPhases.add(entry);
                allPhases.add(entry);
            });
            owner.activate();
            facade = buildFacade(coordinator, delegateCalls, throwOnDelegate, returnValidSnapshots);
        }

        void clear() {
            owPhases.clear();
            opPhases.clear();
            exportPhases.clear();
            allPhases.clear();
            lastOwSubjectId = Optional.empty();
        }
    }

    private static final class StubBridgePort implements CubismEditorBridgePort {
        private final NativeExpressionPoseService expressionPose;
        private final MotionSyncService motionSync;
        private final OwHitAreaService owHitAreas;
        private final OwMotionService owMotions;
        private final OwUserDataService owUserData;
        private final OwModelSettingsService owModelSettings;
        private final OwProjectService owProject;

        StubBridgePort(
                final AtomicInteger delegateCalls,
                final AtomicBoolean throwOnDelegate,
                final AtomicBoolean returnValidSnapshots) {
            this.expressionPose = recordingProxy(
                    NativeExpressionPoseService.class, delegateCalls, throwOnDelegate, returnValidSnapshots);
            this.motionSync =
                    recordingProxy(MotionSyncService.class, delegateCalls, throwOnDelegate, returnValidSnapshots);
            this.owHitAreas =
                    recordingProxy(OwHitAreaService.class, delegateCalls, throwOnDelegate, returnValidSnapshots);
            this.owMotions =
                    recordingProxy(OwMotionService.class, delegateCalls, throwOnDelegate, returnValidSnapshots);
            this.owUserData =
                    recordingProxy(OwUserDataService.class, delegateCalls, throwOnDelegate, returnValidSnapshots);
            this.owModelSettings =
                    recordingProxy(OwModelSettingsService.class, delegateCalls, throwOnDelegate, returnValidSnapshots);
            this.owProject =
                    recordingProxy(OwProjectService.class, delegateCalls, throwOnDelegate, returnValidSnapshots);
        }

        @SuppressWarnings("unchecked")
        private static <T> T recordingProxy(
                final Class<T> iface,
                final AtomicInteger delegateCalls,
                final AtomicBoolean throwOnDelegate,
                final AtomicBoolean returnValidSnapshots) {
            return (T) Proxy.newProxyInstance(iface.getClassLoader(), new Class<?>[] {iface}, (proxy, method, args) -> {
                if (method.getDeclaringClass() == Object.class) {
                    return switch (method.getName()) {
                        case "toString" -> iface.getSimpleName() + "Stub";
                        case "hashCode" -> System.identityHashCode(proxy);
                        case "equals" -> proxy == args[0];
                        default -> null;
                    };
                }
                delegateCalls.incrementAndGet();
                if (throwOnDelegate.get()) {
                    throw new IllegalStateException("simulated-host-failure");
                }
                final Class<?> ret = method.getReturnType();
                if (returnValidSnapshots.get()) {
                    if (ret == NativeExpressionPoseService.ViewerWindowState.class) {
                        return new NativeExpressionPoseService.ViewerWindowState(
                                true,
                                true,
                                true,
                                true,
                                "project.model3.json",
                                "",
                                0,
                                false,
                                "project.model3.json",
                                false);
                    }
                    if (ret == NativeExpressionPoseService.ExpressionSnapshot.class) {
                        return new NativeExpressionPoseService.ExpressionSnapshot(
                                "Smile", "smile.exp3.json", 500, 500, false, List.of());
                    }
                    if (ret == NativeExpressionPoseService.PoseSnapshot.class) {
                        return new NativeExpressionPoseService.PoseSnapshot(
                                true, true, "pose.pose3.json", 500, false, List.of(), List.of());
                    }
                    if (ret == OwProjectService.ProjectStateSnapshot.class) {
                        return new OwProjectService.ProjectStateSnapshot(
                                true, "project.model3.json", "project.model3.json", false);
                    }
                }
                if (ret == boolean.class) return Boolean.FALSE;
                if (ret == int.class) return 0;
                if (ret == long.class) return 0L;
                if (ret == double.class) return 0.0D;
                if (ret == float.class) return 0.0F;
                if (ret == Optional.class) return Optional.empty();
                if (ret == List.class) return List.of();
                if (ret == Set.class) return Set.of();
                return null;
            });
        }

        @Override
        public PhysicsSimulatorService physicsSimulator() {
            return PhysicsSimulatorService.unavailable();
        }

        @Override
        public NativeExpressionPoseService expressionPose() {
            return expressionPose;
        }

        @Override
        public MotionSyncService motionSync(final Supplier<CubismModel> activeModelSupplier) {
            return motionSync;
        }

        @Override
        public OwHitAreaService owHitAreas() {
            return owHitAreas;
        }

        @Override
        public OwMotionService owMotions() {
            return owMotions;
        }

        @Override
        public OwUserDataService owUserData() {
            return owUserData;
        }

        @Override
        public OwModelSettingsService owModelSettings() {
            return owModelSettings;
        }

        @Override
        public OwPreviewService owPreview() {
            return OwPreviewService.unavailable();
        }

        @Override
        public OwProjectService owProject() {
            return owProject;
        }

        @Override
        public OwDiagnosticsService owDiagnostics() {
            return OwDiagnosticsService.unavailable();
        }

        @Override
        public AnimationParameterBookmarkService animationParameterBookmarks() {
            return AnimationParameterBookmarkService.unavailable();
        }

        @Override
        public OwModelSettingsService.TextureSettingsSnapshot updateTextureSettingsResolved(
                final OwModelSettingsService target,
                final Boolean mipmapEnabled,
                final Integer textureIndex,
                final Path replacementTexturePath) {
            return null;
        }
    }
}
