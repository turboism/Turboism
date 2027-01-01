package dev.turboism.script.gateway;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.turboism.sdk.cubism.expressionpose.NativeExpressionPoseService;
import dev.turboism.sdk.cubism.history.HistorySnapshot;
import dev.turboism.sdk.cubism.id.ParameterId;
import dev.turboism.sdk.cubism.model.CubismModel;
import dev.turboism.sdk.cubism.model.CubismModelAccess;
import dev.turboism.sdk.cubism.model.MotionSyncSettings;
import dev.turboism.sdk.cubism.model.PhysicsSettings;
import dev.turboism.sdk.cubism.motionsync.MotionSyncService;
import dev.turboism.sdk.cubism.physics.PhysicsSimulatorService;
import dev.turboism.sdk.cubism.textureatlas.TextureAtlasEditorSession;
import dev.turboism.sdk.cubism.textureatlas.TextureAtlasSummary;
import dev.turboism.sdk.cubism.transaction.AuthoringTransactionOptions;
import dev.turboism.sdk.cubism.transaction.AuthoringTransactionReceipt;
import dev.turboism.sdk.cubism.transaction.AuthoringTransactionResult;
import dev.turboism.sdk.cubism.transaction.AuthoringTransactionService;
import dev.turboism.sdk.cubism.transaction.AuthoringTransactionWork;
import dev.turboism.sdk.event.EventBus;
import dev.turboism.sdk.permission.CubismPermissionException;
import dev.turboism.sdk.permission.PermissionIds;
import dev.turboism.sdk.permission.PluginPermission;
import dev.turboism.sdk.plugin.DisposableScope;
import dev.turboism.sdk.plugin.PluginContext;
import dev.turboism.sdk.plugin.Registration;
import dev.turboism.sdk.ui.UserFileHandle;
import dev.turboism.sdk.ui.UserFileHandleState;
import dev.turboism.sdk.ui.UserFileMode;
import dev.turboism.test.plugin.FakePluginContext;
import java.lang.reflect.Proxy;
import java.nio.file.Path;
import java.time.Duration;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Predicate;
import javax.swing.SwingUtilities;
import org.junit.jupiter.api.Test;

/**
 * Regression tests for explicit non-EDT thread affinity dispatch on synchronous baking methods
 * ({@link CubismModel#bakeMotionSync} and {@link CubismModel#bakePhysics}).
 */
final class PythonSdkGatewayOffEdtDispatchTest {

    private static final String OWNER_ID = "exec:off-edt-dispatch-test";
    private static final String MODEL_BINARY = CubismModel.class.getName();
    private static final String MOTION_SYNC_BINARY = MotionSyncService.class.getName();
    private static final String TEXTURE_ATLAS_BINARY = TextureAtlasEditorSession.class.getName();
    private static final String PHYSICS_SIM_BINARY = PhysicsSimulatorService.class.getName();
    private static final String OW_POSE_BINARY = NativeExpressionPoseService.class.getName();

    private static final String BAKE_MOTION_SYNC_GRANT_KEY = MODEL_BINARY
            + "#bakeMotionSync:(Ldev/turboism/sdk/cubism/model/MotionSyncSettings$UserFileBakeRequest;)"
            + "Ldev/turboism/sdk/cubism/model/MotionSyncSettings$BakeResult;:M";
    private static final String BAKE_PHYSICS_KEY = MODEL_BINARY
            + "#bakePhysics:(Ldev/turboism/sdk/cubism/model/PhysicsSettings$PhysicsBakeRequest;)"
            + "Ldev/turboism/sdk/cubism/model/PhysicsSettings$PhysicsBakeResult;:M";
    private static final String BAKE_MOTION_SYNC_ASYNC_GRANT_KEY = MODEL_BINARY
            + "#bakeMotionSyncAsync:(Ldev/turboism/sdk/cubism/model/MotionSyncSettings$UserFileBakeRequest;)"
            + "Ljava/util/concurrent/CompletionStage;:M";
    private static final String BAKE_PHYSICS_ASYNC_KEY = MODEL_BINARY
            + "#bakePhysicsAsync:(Ldev/turboism/sdk/cubism/model/PhysicsSettings$PhysicsBakeRequest;)"
            + "Ljava/util/concurrent/CompletionStage;:M";
    private static final String PARAMETERS_KEY =
            MODEL_BINARY + "#parameters:()Ldev/turboism/sdk/cubism/model/Parameters;:M";
    private static final String ANALYZE_AUDIO_HEADLESS_KEY = MOTION_SYNC_BINARY
            + "#analyzeAudioHeadless:(Ldev/turboism/sdk/cubism/motionsync/MotionSyncService$HeadlessAnalysisRequest;)"
            + "Ldev/turboism/sdk/cubism/motionsync/MotionSyncService$HeadlessAnalysisResult;:M";
    private static final String ANALYZE_AUDIO_HEADLESS_ASYNC_KEY = MOTION_SYNC_BINARY
            + "#analyzeAudioHeadlessAsync:(Ldev/turboism/sdk/cubism/motionsync/MotionSyncService$HeadlessAnalysisRequest;)"
            + "Ljava/util/concurrent/CompletionStage;:M";
    private static final String HEADLESS_ENGINE_INFO_KEY = MOTION_SYNC_BINARY
            + "#headlessEngineInfo:()Ldev/turboism/sdk/cubism/motionsync/MotionSyncService$HeadlessEngineInfo;:M";
    private static final String LIST_PRESETS_KEY = MOTION_SYNC_BINARY
            + "#listPresets:()Ldev/turboism/sdk/cubism/motionsync/MotionSyncService$PresetCatalog;:M";
    private static final String CONTROL_OW_AUDIO_KEY = MOTION_SYNC_BINARY
            + "#controlOwAudio:(Ldev/turboism/sdk/cubism/motionsync/MotionSyncService$OwAudioControlRequest;)"
            + "Ldev/turboism/sdk/cubism/motionsync/MotionSyncService$OwAudioPreviewState;:M";
    private static final String ATLAS_OPEN_EDITOR_KEY = TEXTURE_ATLAS_BINARY + "#openEditor:()Z:M";
    private static final String ATLAS_CONFIRM_EDITOR_KEY = TEXTURE_ATLAS_BINARY + "#confirmEditor:()Z:M";
    private static final String ATLAS_CANCEL_EDITOR_KEY = TEXTURE_ATLAS_BINARY + "#cancelEditor:()Z:M";
    private static final String ATLAS_IS_WINDOW_OPEN_KEY = TEXTURE_ATLAS_BINARY + "#isWindowOpen:()Z:M";
    private static final String PHYSICS_OPEN_WINDOW_KEY = PHYSICS_SIM_BINARY
            + "#openWindow:()Ldev/turboism/sdk/cubism/physics/PhysicsSimulatorService$SimulatorWindowState;:M";
    private static final String PHYSICS_CLOSE_WINDOW_KEY = PHYSICS_SIM_BINARY + "#closeWindow:()Z:M";
    private static final String OW_OPEN_WINDOW_KEY = OW_POSE_BINARY
            + "#openWindow:()Ldev/turboism/sdk/cubism/expressionpose/NativeExpressionPoseService$ViewerWindowState;:M";
    private static final String OW_CLOSE_WINDOW_KEY = OW_POSE_BINARY
            + "#closeWindow:()Ldev/turboism/sdk/cubism/expressionpose/NativeExpressionPoseService$ViewerWindowState;:M";
    private static final String OW_OPEN_PROJECT_PATH_KEY = OW_POSE_BINARY
            + "#openProject:(Ljava/nio/file/Path;)"
            + "Ldev/turboism/sdk/cubism/expressionpose/NativeExpressionPoseService$ViewerWindowState;:M";
    private static final String OW_OPEN_PROJECT_HANDLE_KEY = OW_POSE_BINARY
            + "#openProject:(Ldev/turboism/sdk/ui/UserFileHandle;)"
            + "Ldev/turboism/sdk/cubism/expressionpose/NativeExpressionPoseService$ViewerWindowState;:M";
    private static final String OW_WINDOW_STATE_KEY = OW_POSE_BINARY
            + "#windowState:()Ldev/turboism/sdk/cubism/expressionpose/NativeExpressionPoseService$ViewerWindowState;:M";

    @Test
    void generatedDispatcherMarksSyncBakeMethodsAsForbiddingUiThread() {
        final GeneratedSdkDispatcher dispatcher = GeneratedSdkDispatcher.INSTANCE;

        final int msGrantId = dispatcher.resolveMethodIdByKey(BAKE_MOTION_SYNC_GRANT_KEY);
        final int physId = dispatcher.resolveMethodIdByKey(BAKE_PHYSICS_KEY);
        assertTrue(msGrantId >= 0, "Expected bakeMotionSync(UserFileBakeRequest) methodId");
        assertTrue(physId >= 0, "Expected bakePhysics(PhysicsBakeRequest) methodId");

        for (final int id : new int[] {msGrantId, physId}) {
            assertFalse(dispatcher.requiresUiThread(id), "Sync bake method must not require UI thread: " + id);
            assertTrue(dispatcher.forbidsUiThread(id), "Sync bake method must forbid UI thread: " + id);
            assertFalse(dispatcher.isReadOnly(id), "Sync bake method must remain mutating: " + id);
        }

        // Fail-closed bounds checks
        assertFalse(dispatcher.forbidsUiThread(-1));
        assertFalse(dispatcher.forbidsUiThread(Integer.MAX_VALUE));

        // Async bake methods and standard CubismModel methods retain requiresUiThread=true, forbidsUiThread=false
        for (final String key : List.of(BAKE_MOTION_SYNC_ASYNC_GRANT_KEY, BAKE_PHYSICS_ASYNC_KEY, PARAMETERS_KEY)) {
            final int id = dispatcher.resolveMethodIdByKey(key);
            assertTrue(id >= 0, "Expected methodId for " + key);
            assertTrue(dispatcher.requiresUiThread(id), "Expected requiresUiThread=true for " + key);
            assertFalse(dispatcher.forbidsUiThread(id), "Expected forbidsUiThread=false for " + key);
        }
    }

    @Test
    void backgroundRpcInvokesSyncBakeMethodsOffEdtAndEnforcesPermissions() throws Exception {
        final DisposableScope scope = new DisposableScope();
        try {
            final ObjectHandleRegistry handles = new ObjectHandleRegistry();
            handles.openBucket(OWNER_ID, scope);

            final AtomicInteger invocations = new AtomicInteger();
            final AtomicReference<Thread> lastInvocationThread = new AtomicReference<>();
            final CubismModel model = stubModel(invocations, lastInvocationThread);
            final long modelHandle = handles.register(OWNER_ID, model, MODEL_BINARY);

            final UserFileHandle readGrant = stubReadGrant();
            final long grantHandle = handles.register(OWNER_ID, readGrant, UserFileHandle.class.getName());

            final PluginContext context = FakePluginContext.builder()
                    .disposableScope(scope)
                    .permissions(List.of(
                            perm(PermissionIds.TURBOISM_CUBISM_MODEL_READ),
                            perm(PermissionIds.TURBOISM_CUBISM_MODEL_WRITE),
                            perm(PermissionIds.TURBOISM_FILE_READ)))
                    .build();

            final PythonSdkGatewaySession writeSession = new PythonSdkGatewaySession(
                    OWNER_ID,
                    context,
                    Set.of(
                            PermissionIds.TURBOISM_CUBISM_MODEL_READ,
                            PermissionIds.TURBOISM_CUBISM_MODEL_WRITE,
                            PermissionIds.TURBOISM_FILE_READ),
                    handles,
                    GeneratedSdkDispatcher.INSTANCE,
                    null,
                    (cb, ctx, args) -> {},
                    Duration.ofSeconds(3));

            final int msGrantId = GeneratedSdkDispatcher.INSTANCE.resolveMethodIdByKey(BAKE_MOTION_SYNC_GRANT_KEY);
            final int physId = GeneratedSdkDispatcher.INSTANCE.resolveMethodIdByKey(BAKE_PHYSICS_KEY);

            final Object msGrantWireArg = writeSession.toWire(new MotionSyncSettings.UserFileBakeRequest(
                    "setting-grant", readGrant, 30.0, 0, MotionSyncSettings.BakeOptions.defaults(), Optional.empty()));
            final Object physWireArg = writeSession.toWire(new PhysicsSettings.PhysicsBakeRequest(
                    new PhysicsSettings.PhysicsBakeTarget("Anim", "scene-1", "track-1"),
                    Optional.of(0),
                    Optional.of(10),
                    Set.of(),
                    Set.of(),
                    Optional.of(30.0),
                    false,
                    PhysicsSettings.CurveMode.EVERY_FRAME,
                    false));

            // Execute on a dedicated background RPC worker thread (non-EDT)
            final CompletableFuture<Void> rpcFuture = CompletableFuture.runAsync(() -> {
                final Thread workerThread = Thread.currentThread();
                assertFalse(SwingUtilities.isEventDispatchThread());
                try {
                    final Object msGrantRaw =
                            writeSession.handleInvoke(msGrantId, modelHandle, List.of(msGrantWireArg));
                    assertSame(workerThread, lastInvocationThread.get());
                    final Map<?, ?> msGrantMap = assertInstanceOf(Map.class, msGrantRaw);
                    assertEquals(MotionSyncSettings.BakeResult.class.getName(), msGrantMap.get("$r"));
                    final Map<?, ?> msGrantFields = assertInstanceOf(Map.class, msGrantMap.get("f"));
                    assertEquals("setting-grant", msGrantFields.get("setting_id"));
                    assertEquals(12, ((Number) msGrantFields.get("frame_count")).intValue());

                    final Object physRaw = writeSession.handleInvoke(physId, modelHandle, List.of(physWireArg));
                    assertSame(workerThread, lastInvocationThread.get());
                    final Map<?, ?> physMap = assertInstanceOf(Map.class, physRaw);
                    assertEquals(PhysicsSettings.PhysicsBakeResult.class.getName(), physMap.get("$r"));
                    final Map<?, ?> physFields = assertInstanceOf(Map.class, physMap.get("f"));
                    assertEquals("Anim", physFields.get("animation_name"));
                    assertEquals(11, ((Number) physFields.get("total_keyframes_written")).intValue());
                } catch (Exception ex) {
                    throw new RuntimeException(ex);
                }
            });
            rpcFuture.get(5, TimeUnit.SECONDS);
            assertEquals(2, invocations.get());

            // Read-only narrowed session must still be blocked by checkReceiverPermissions
            final PythonSdkGatewaySession readOnlySession = new PythonSdkGatewaySession(
                    OWNER_ID,
                    context,
                    Set.of(PermissionIds.TURBOISM_CUBISM_MODEL_READ),
                    handles,
                    GeneratedSdkDispatcher.INSTANCE,
                    null,
                    (cb, ctx, args) -> {},
                    Duration.ofSeconds(3));
            assertThrows(
                    CubismPermissionException.class,
                    () -> readOnlySession.handleInvoke(msGrantId, modelHandle, List.of(msGrantWireArg)));
            assertThrows(
                    CubismPermissionException.class,
                    () -> readOnlySession.handleInvoke(physId, modelHandle, List.of(physWireArg)));
            assertEquals(2, invocations.get(), "Blocked read-only calls must never reach the model");
            assertTrue(grantHandle > 0);
        } finally {
            scope.close();
        }
    }

    @Test
    void syncBakeMethodsFailFastDuringActiveEdtCallbackAndOnSwingEdt() throws Exception {
        final DisposableScope scope = new DisposableScope();
        try {
            final ObjectHandleRegistry handles = new ObjectHandleRegistry();
            handles.openBucket(OWNER_ID, scope);

            final AtomicInteger invocations = new AtomicInteger();
            final AtomicReference<Thread> lastInvocationThread = new AtomicReference<>();
            final CubismModel model = stubModel(invocations, lastInvocationThread);
            final long modelHandle = handles.register(OWNER_ID, model, MODEL_BINARY);

            final UserFileHandle readGrant = stubReadGrant();
            handles.register(OWNER_ID, readGrant, UserFileHandle.class.getName());

            final PluginContext context = FakePluginContext.builder()
                    .disposableScope(scope)
                    .permissions(List.of(
                            perm(PermissionIds.TURBOISM_CUBISM_MODEL_READ),
                            perm(PermissionIds.TURBOISM_CUBISM_MODEL_WRITE),
                            perm(PermissionIds.TURBOISM_FILE_READ)))
                    .build();

            final int msGrantId = GeneratedSdkDispatcher.INSTANCE.resolveMethodIdByKey(BAKE_MOTION_SYNC_GRANT_KEY);
            final int physId = GeneratedSdkDispatcher.INSTANCE.resolveMethodIdByKey(BAKE_PHYSICS_KEY);

            final AtomicReference<PythonSdkGatewaySession> sessionRef = new AtomicReference<>();
            final AtomicReference<Object> msGrantWireArgRef = new AtomicReference<>();
            final AtomicReference<Object> physWireArgRef = new AtomicReference<>();

            final PythonSdkGatewaySession.CallbackSender sender = new PythonSdkGatewaySession.CallbackSender() {
                @Override
                public void sendAsyncCallback(
                        final int callbackId, final long rootContextHandleId, final List<Object> wireArgs) {}

                @Override
                public Object sendSyncCallback(
                        final int callbackId,
                        final long rootContextHandleId,
                        final List<Object> wireArgs,
                        final Duration timeout)
                        throws Exception {
                    // Simulate Python invoking sync bake RPCs from a background RPC worker thread while
                    // the Swing EDT is blocked inside this synchronous Python callback.
                    final PythonSdkGatewaySession activeSession = sessionRef.get();
                    CompletableFuture.runAsync(() -> {
                                final IllegalStateException msGrantErr = assertThrows(
                                        IllegalStateException.class,
                                        () -> activeSession.handleInvoke(
                                                msGrantId, modelHandle, List.of(msGrantWireArgRef.get())));
                                assertTrue(
                                        msGrantErr.getMessage().contains("bakeMotionSyncAsync"),
                                        "Expected async hint in error: " + msGrantErr.getMessage());
                                assertTrue(
                                        msGrantErr.getMessage().contains("bake_motion_sync_async"),
                                        "Expected Python async hint in error: " + msGrantErr.getMessage());

                                final IllegalStateException physErr = assertThrows(
                                        IllegalStateException.class,
                                        () -> activeSession.handleInvoke(
                                                physId, modelHandle, List.of(physWireArgRef.get())));
                                assertTrue(
                                        physErr.getMessage().contains("bakePhysicsAsync"),
                                        "Expected async hint in error: " + physErr.getMessage());
                                assertTrue(
                                        physErr.getMessage().contains("bake_physics_async"),
                                        "Expected Python async hint in error: " + physErr.getMessage());
                            })
                            .get(2, TimeUnit.SECONDS);
                    return Boolean.TRUE;
                }
            };

            final PythonSdkGatewaySession session = new PythonSdkGatewaySession(
                    OWNER_ID,
                    context,
                    Set.of(
                            PermissionIds.TURBOISM_CUBISM_MODEL_READ,
                            PermissionIds.TURBOISM_CUBISM_MODEL_WRITE,
                            PermissionIds.TURBOISM_FILE_READ),
                    handles,
                    GeneratedSdkDispatcher.INSTANCE,
                    null,
                    sender,
                    Duration.ofSeconds(3),
                    Duration.ofSeconds(2));
            sessionRef.set(session);

            msGrantWireArgRef.set(session.toWire(new MotionSyncSettings.UserFileBakeRequest(
                    "setting-grant", readGrant, 30.0, 0, MotionSyncSettings.BakeOptions.defaults(), Optional.empty())));
            physWireArgRef.set(session.toWire(new PhysicsSettings.PhysicsBakeRequest(
                    new PhysicsSettings.PhysicsBakeTarget("Anim", "scene-1", "track-1"),
                    Optional.of(0),
                    Optional.of(10),
                    Set.of(),
                    Set.of(),
                    Optional.of(30.0),
                    false,
                    PhysicsSettings.CurveMode.EVERY_FRAME,
                    false)));

            @SuppressWarnings("unchecked")
            final Predicate<String> edtCallback = session.fromWire(Map.of("$cb", 201), Predicate.class);
            final AtomicReference<Boolean> callbackResult = new AtomicReference<>();
            SwingUtilities.invokeAndWait(() -> callbackResult.set(edtCallback.test("trigger")));
            assertEquals(Boolean.TRUE, callbackResult.get());
            assertEquals(0, invocations.get(), "Fail-fast EDT callback guard must prevent invoking the model");

            // Direct invocation on Swing EDT (even without an active callback) must also fail fast
            SwingUtilities.invokeAndWait(() -> {
                final IllegalStateException msErr = assertThrows(
                        IllegalStateException.class,
                        () -> session.handleInvoke(msGrantId, modelHandle, List.of(msGrantWireArgRef.get())));
                assertTrue(msErr.getMessage().contains("bakeMotionSyncAsync"));

                final IllegalStateException physErr = assertThrows(
                        IllegalStateException.class,
                        () -> session.handleInvoke(physId, modelHandle, List.of(physWireArgRef.get())));
                assertTrue(physErr.getMessage().contains("bakePhysicsAsync"));
            });
            assertEquals(0, invocations.get(), "Direct Swing EDT guard must prevent invoking the model");
        } finally {
            scope.close();
        }
    }

    @Test
    void generatedDispatcherMarksMotionSyncHeadlessMethodsWithExpectedThreadAffinity() {
        final GeneratedSdkDispatcher dispatcher = GeneratedSdkDispatcher.INSTANCE;

        final int syncId = dispatcher.resolveMethodIdByKey(ANALYZE_AUDIO_HEADLESS_KEY);
        final int asyncId = dispatcher.resolveMethodIdByKey(ANALYZE_AUDIO_HEADLESS_ASYNC_KEY);
        final int infoId = dispatcher.resolveMethodIdByKey(HEADLESS_ENGINE_INFO_KEY);
        assertTrue(syncId >= 0, "Expected analyzeAudioHeadless methodId");
        assertTrue(asyncId >= 0, "Expected analyzeAudioHeadlessAsync methodId");
        assertTrue(infoId >= 0, "Expected headlessEngineInfo methodId");

        assertFalse(dispatcher.requiresUiThread(syncId), "analyzeAudioHeadless must not require UI thread");
        assertTrue(dispatcher.forbidsUiThread(syncId), "analyzeAudioHeadless must forbid UI thread");
        assertTrue(dispatcher.isReadOnly(syncId), "analyzeAudioHeadless must remain read-only");

        for (final int exemptId : new int[] {asyncId, infoId}) {
            assertFalse(dispatcher.requiresUiThread(exemptId), "Headless exempt method must not require UI thread");
            assertFalse(dispatcher.forbidsUiThread(exemptId), "Headless exempt method must not forbid UI thread");
            assertTrue(dispatcher.isReadOnly(exemptId), "Headless exempt method must remain read-only");
        }

        // OWViewer / host-state MotionSyncService methods retain requiresUiThread=true
        for (final String key : List.of(LIST_PRESETS_KEY, CONTROL_OW_AUDIO_KEY)) {
            final int id = dispatcher.resolveMethodIdByKey(key);
            assertTrue(id >= 0, "Expected methodId for " + key);
            assertTrue(dispatcher.requiresUiThread(id), "Expected requiresUiThread=true for " + key);
            assertFalse(dispatcher.forbidsUiThread(id), "Expected forbidsUiThread=false for " + key);
        }
    }

    @Test
    void backgroundRpcInvokesMotionSyncHeadlessMethodsOffEdtAndEnforcesPermissions() throws Exception {
        final DisposableScope scope = new DisposableScope();
        try {
            final ObjectHandleRegistry handles = new ObjectHandleRegistry();
            handles.openBucket(OWNER_ID, scope);

            final AtomicInteger invocations = new AtomicInteger();
            final AtomicReference<Thread> lastInvocationThread = new AtomicReference<>();
            final MotionSyncService motionSync = stubMotionSyncService(invocations, lastInvocationThread);
            final long serviceHandle = handles.register(OWNER_ID, motionSync, MOTION_SYNC_BINARY);

            final UserFileHandle readGrant = stubReadGrant();
            handles.register(OWNER_ID, readGrant, UserFileHandle.class.getName());

            final PluginContext context = FakePluginContext.builder()
                    .disposableScope(scope)
                    .permissions(List.of(
                            perm(PermissionIds.TURBOISM_CUBISM_MODEL_READ), perm(PermissionIds.TURBOISM_FILE_READ)))
                    .build();

            final PythonSdkGatewaySession authorizedSession = new PythonSdkGatewaySession(
                    OWNER_ID,
                    context,
                    Set.of(PermissionIds.TURBOISM_CUBISM_MODEL_READ, PermissionIds.TURBOISM_FILE_READ),
                    handles,
                    GeneratedSdkDispatcher.INSTANCE,
                    null,
                    (cb, ctx, args) -> {},
                    Duration.ofSeconds(3));

            final int syncId = GeneratedSdkDispatcher.INSTANCE.resolveMethodIdByKey(ANALYZE_AUDIO_HEADLESS_KEY);
            final int asyncId = GeneratedSdkDispatcher.INSTANCE.resolveMethodIdByKey(ANALYZE_AUDIO_HEADLESS_ASYNC_KEY);
            final int infoId = GeneratedSdkDispatcher.INSTANCE.resolveMethodIdByKey(HEADLESS_ENGINE_INFO_KEY);

            final Object requestWireArg = authorizedSession.toWire(
                    MotionSyncService.HeadlessAnalysisRequest.forUserFile(readGrant, "setting-headless", 30.0));

            final CompletableFuture<Void> rpcFuture = CompletableFuture.runAsync(() -> {
                final Thread workerThread = Thread.currentThread();
                assertFalse(SwingUtilities.isEventDispatchThread());
                try {
                    final Object infoRaw = authorizedSession.handleInvoke(infoId, serviceHandle, List.of());
                    assertSame(workerThread, lastInvocationThread.get());
                    final Map<?, ?> infoMap = assertInstanceOf(Map.class, infoRaw);
                    assertEquals(MotionSyncService.HeadlessEngineInfo.class.getName(), infoMap.get("$r"));

                    final Object syncRaw =
                            authorizedSession.handleInvoke(syncId, serviceHandle, List.of(requestWireArg));
                    assertSame(workerThread, lastInvocationThread.get());
                    final Map<?, ?> syncMap = assertInstanceOf(Map.class, syncRaw);
                    assertEquals(MotionSyncService.HeadlessAnalysisResult.class.getName(), syncMap.get("$r"));
                    final Map<?, ?> syncFields = assertInstanceOf(Map.class, syncMap.get("f"));
                    assertEquals(Boolean.TRUE, syncFields.get("available"));
                    assertEquals(1, ((Number) syncFields.get("total_frame_count")).intValue());

                    final Object asyncRaw =
                            authorizedSession.handleInvoke(asyncId, serviceHandle, List.of(requestWireArg));
                    assertSame(workerThread, lastInvocationThread.get());
                    assertInstanceOf(Map.class, asyncRaw);
                } catch (Exception ex) {
                    throw new RuntimeException(ex);
                }
            });
            rpcFuture.get(5, TimeUnit.SECONDS);
            assertEquals(3, invocations.get());

            // Session without model.read permission must still be blocked by checkReceiverPermissions
            final PythonSdkGatewaySession unprivilegedSession = new PythonSdkGatewaySession(
                    OWNER_ID,
                    context,
                    Set.of(),
                    handles,
                    GeneratedSdkDispatcher.INSTANCE,
                    null,
                    (cb, ctx, args) -> {},
                    Duration.ofSeconds(3));
            assertThrows(
                    CubismPermissionException.class,
                    () -> unprivilegedSession.handleInvoke(infoId, serviceHandle, List.of()));
            assertThrows(
                    CubismPermissionException.class,
                    () -> unprivilegedSession.handleInvoke(syncId, serviceHandle, List.of(requestWireArg)));
            assertThrows(
                    CubismPermissionException.class,
                    () -> unprivilegedSession.handleInvoke(asyncId, serviceHandle, List.of(requestWireArg)));
            assertEquals(3, invocations.get(), "Blocked unprivileged calls must never reach MotionSyncService");
        } finally {
            scope.close();
        }
    }

    @Test
    void analyzeAudioHeadlessFailsFastDuringActiveEdtCallbackWhileExemptHeadlessMethodsSucceed() throws Exception {
        final DisposableScope scope = new DisposableScope();
        try {
            final ObjectHandleRegistry handles = new ObjectHandleRegistry();
            handles.openBucket(OWNER_ID, scope);

            final AtomicInteger syncInvocations = new AtomicInteger();
            final AtomicInteger exemptInvocations = new AtomicInteger();
            final AtomicReference<Thread> lastInvocationThread = new AtomicReference<>();
            final MotionSyncService motionSync =
                    stubMotionSyncService(syncInvocations, exemptInvocations, lastInvocationThread);
            final long serviceHandle = handles.register(OWNER_ID, motionSync, MOTION_SYNC_BINARY);

            final UserFileHandle readGrant = stubReadGrant();
            handles.register(OWNER_ID, readGrant, UserFileHandle.class.getName());

            final PluginContext context = FakePluginContext.builder()
                    .disposableScope(scope)
                    .permissions(List.of(
                            perm(PermissionIds.TURBOISM_CUBISM_MODEL_READ), perm(PermissionIds.TURBOISM_FILE_READ)))
                    .build();

            final int syncId = GeneratedSdkDispatcher.INSTANCE.resolveMethodIdByKey(ANALYZE_AUDIO_HEADLESS_KEY);
            final int asyncId = GeneratedSdkDispatcher.INSTANCE.resolveMethodIdByKey(ANALYZE_AUDIO_HEADLESS_ASYNC_KEY);
            final int infoId = GeneratedSdkDispatcher.INSTANCE.resolveMethodIdByKey(HEADLESS_ENGINE_INFO_KEY);

            final AtomicReference<PythonSdkGatewaySession> sessionRef = new AtomicReference<>();
            final AtomicReference<Object> requestWireArgRef = new AtomicReference<>();

            final PythonSdkGatewaySession.CallbackSender sender = new PythonSdkGatewaySession.CallbackSender() {
                @Override
                public void sendAsyncCallback(
                        final int callbackId, final long rootContextHandleId, final List<Object> wireArgs) {}

                @Override
                public Object sendSyncCallback(
                        final int callbackId,
                        final long rootContextHandleId,
                        final List<Object> wireArgs,
                        final Duration timeout)
                        throws Exception {
                    final PythonSdkGatewaySession activeSession = sessionRef.get();
                    CompletableFuture.runAsync(() -> {
                                final IllegalStateException syncErr = assertThrows(
                                        IllegalStateException.class,
                                        () -> activeSession.handleInvoke(
                                                syncId, serviceHandle, List.of(requestWireArgRef.get())));
                                assertTrue(
                                        syncErr.getMessage().contains("analyzeAudioHeadlessAsync"),
                                        "Expected Java async hint in error: " + syncErr.getMessage());
                                assertTrue(
                                        syncErr.getMessage().contains("analyze_audio_headless_async"),
                                        "Expected Python async hint in error: " + syncErr.getMessage());

                                try {
                                    final Object infoRaw = activeSession.handleInvoke(infoId, serviceHandle, List.of());
                                    assertInstanceOf(Map.class, infoRaw);
                                    final Object asyncRaw = activeSession.handleInvoke(
                                            asyncId, serviceHandle, List.of(requestWireArgRef.get()));
                                    assertInstanceOf(Map.class, asyncRaw);
                                } catch (Exception ex) {
                                    throw new RuntimeException(ex);
                                }
                            })
                            .get(2, TimeUnit.SECONDS);
                    return Boolean.TRUE;
                }
            };

            final PythonSdkGatewaySession session = new PythonSdkGatewaySession(
                    OWNER_ID,
                    context,
                    Set.of(PermissionIds.TURBOISM_CUBISM_MODEL_READ, PermissionIds.TURBOISM_FILE_READ),
                    handles,
                    GeneratedSdkDispatcher.INSTANCE,
                    null,
                    sender,
                    Duration.ofSeconds(3),
                    Duration.ofSeconds(2));
            sessionRef.set(session);
            requestWireArgRef.set(session.toWire(
                    MotionSyncService.HeadlessAnalysisRequest.forUserFile(readGrant, "setting-headless", 30.0)));

            @SuppressWarnings("unchecked")
            final Predicate<String> edtCallback = session.fromWire(Map.of("$cb", 202), Predicate.class);
            final AtomicReference<Boolean> callbackResult = new AtomicReference<>();
            SwingUtilities.invokeAndWait(() -> callbackResult.set(edtCallback.test("trigger")));
            assertEquals(Boolean.TRUE, callbackResult.get());
            assertEquals(0, syncInvocations.get(), "Active EDT callback guard must prevent sync headless analysis");
            assertEquals(2, exemptInvocations.get(), "UI-thread-exempt headless methods must succeed during callback");

            // Direct invocation on Swing EDT: sync analyzeAudioHeadless fails fast; exempt methods succeed.
            SwingUtilities.invokeAndWait(() -> {
                final IllegalStateException syncErr = assertThrows(
                        IllegalStateException.class,
                        () -> session.handleInvoke(syncId, serviceHandle, List.of(requestWireArgRef.get())));
                assertTrue(syncErr.getMessage().contains("analyzeAudioHeadlessAsync"));
                assertTrue(syncErr.getMessage().contains("analyze_audio_headless_async"));

                try {
                    assertInstanceOf(Map.class, session.handleInvoke(infoId, serviceHandle, List.of()));
                    assertInstanceOf(
                            Map.class, session.handleInvoke(asyncId, serviceHandle, List.of(requestWireArgRef.get())));
                } catch (Exception ex) {
                    throw new RuntimeException(ex);
                }
            });
            assertEquals(0, syncInvocations.get(), "Direct Swing EDT guard must prevent sync headless analysis");
            assertEquals(4, exemptInvocations.get(), "UI-thread-exempt headless methods must succeed on Swing EDT");
        } finally {
            scope.close();
        }
    }

    @Test
    void transactionBatchIdOperationsRejectSyncBakeBeforeEdtAndReleaseCallbacks() throws Exception {
        final DisposableScope scope = new DisposableScope();
        try {
            final ObjectHandleRegistry handles = new ObjectHandleRegistry();
            handles.openBucket(OWNER_ID, scope);

            final AtomicInteger bakeInvocations = new AtomicInteger();
            final AtomicInteger txExecutions = new AtomicInteger();
            final AtomicInteger txCommits = new AtomicInteger();
            final AtomicInteger paramReads = new AtomicInteger();
            final AtomicReference<Thread> lastInvocationThread = new AtomicReference<>();
            final CubismModel model = stubModel(bakeInvocations, lastInvocationThread, paramReads);
            final long modelHandle = handles.register(OWNER_ID, model, MODEL_BINARY);

            final UserFileHandle readGrant = stubReadGrant();
            handles.register(OWNER_ID, readGrant, UserFileHandle.class.getName());

            final AuthoringTransactionService txService = countingTransactionService(txExecutions, txCommits);
            final List<List<Integer>> releasedCallbacks = new CopyOnWriteArrayList<>();
            final PythonSdkGatewaySession.CallbackSender sender = new PythonSdkGatewaySession.CallbackSender() {
                @Override
                public void sendAsyncCallback(
                        final int callbackId, final long rootContextHandleId, final List<Object> wireArgs) {}

                @Override
                public void sendReleaseCallbacks(final List<Integer> callbackIds) {
                    releasedCallbacks.add(List.copyOf(callbackIds));
                }
            };

            final PluginContext context = FakePluginContext.builder()
                    .disposableScope(scope)
                    .service(AuthoringTransactionService.class, txService)
                    .permissions(List.of(
                            perm(PermissionIds.TURBOISM_CUBISM_MODEL_READ),
                            perm(PermissionIds.TURBOISM_CUBISM_MODEL_WRITE),
                            perm(PermissionIds.TURBOISM_FILE_READ)))
                    .build();

            final int msGrantId = GeneratedSdkDispatcher.INSTANCE.resolveMethodIdByKey(BAKE_MOTION_SYNC_GRANT_KEY);
            final int physId = GeneratedSdkDispatcher.INSTANCE.resolveMethodIdByKey(BAKE_PHYSICS_KEY);
            final int paramsId = GeneratedSdkDispatcher.INSTANCE.resolveMethodIdByKey(PARAMETERS_KEY);

            // Remap worker IDs 0 -> physId, 1 -> msGrantId, 2 -> paramsId to verify translateMethodId in precheck
            final int[] remap = new int[] {physId, msGrantId, paramsId};
            final String[] remappedKeys = new String[] {BAKE_PHYSICS_KEY, BAKE_MOTION_SYNC_GRANT_KEY, PARAMETERS_KEY};

            final PythonSdkGatewaySession session = new PythonSdkGatewaySession(
                    OWNER_ID,
                    context,
                    Set.of(
                            PermissionIds.TURBOISM_CUBISM_MODEL_READ,
                            PermissionIds.TURBOISM_CUBISM_MODEL_WRITE,
                            PermissionIds.TURBOISM_FILE_READ),
                    handles,
                    GeneratedSdkDispatcher.INSTANCE,
                    null,
                    sender,
                    Duration.ofSeconds(3),
                    Duration.ofSeconds(2),
                    remap,
                    remappedKeys);

            final Object msGrantWireArg = session.toWire(new MotionSyncSettings.UserFileBakeRequest(
                    "setting-grant", readGrant, 30.0, 0, MotionSyncSettings.BakeOptions.defaults(), Optional.empty()));
            final Object physWireArg = session.toWire(new PhysicsSettings.PhysicsBakeRequest(
                    new PhysicsSettings.PhysicsBakeTarget("Anim", "scene-1", "track-1"),
                    Optional.of(0),
                    Optional.of(10),
                    Set.of(),
                    Set.of(),
                    Optional.of(30.0),
                    false,
                    PhysicsSettings.CurveMode.EVERY_FRAME,
                    false));

            // Execute from a background (non-EDT) thread: pre-check must reject BEFORE runOnEdtOrActiveTurn
            CompletableFuture.runAsync(() -> {
                        assertFalse(SwingUtilities.isEventDispatchThread());

                        final Map<String, Object> physIdOp = new LinkedHashMap<>();
                        physIdOp.put("kind", "id");
                        physIdOp.put("m", 0); // remapped -> physId
                        physIdOp.put("h", modelHandle);
                        physIdOp.put("a", List.of(physWireArg));

                        final IllegalStateException physErr = assertThrows(
                                IllegalStateException.class,
                                () -> session.handleTransactionBatchWithMetadata("id-phys", List.of(physIdOp)));
                        assertTrue(
                                physErr.getMessage().contains("bakePhysicsAsync"),
                                "Expected Java async hint: " + physErr.getMessage());
                        assertTrue(
                                physErr.getMessage().contains("bake_physics_async"),
                                "Expected Python async hint: " + physErr.getMessage());

                        final Map<String, Object> msIdOp = new LinkedHashMap<>();
                        msIdOp.put("kind", "id");
                        msIdOp.put("m", 1); // remapped -> msGrantId
                        msIdOp.put("h", modelHandle);
                        msIdOp.put("a", List.of(msGrantWireArg));

                        final IllegalStateException msErr = assertThrows(
                                IllegalStateException.class,
                                () -> session.handleTransactionBatchWithMetadata("id-ms", List.of(msIdOp)));
                        assertTrue(
                                msErr.getMessage().contains("bakeMotionSyncAsync"),
                                "Expected Java async hint: " + msErr.getMessage());
                        assertTrue(
                                msErr.getMessage().contains("bake_motion_sync_async"),
                                "Expected Python async hint: " + msErr.getMessage());

                        // Mixed batch: preceding op carrying a callback + forbidden id op
                        final Map<String, Object> precedingOp = new LinkedHashMap<>();
                        precedingOp.put("kind", "id");
                        precedingOp.put("m", 2); // remapped -> paramsId
                        precedingOp.put("h", modelHandle);
                        precedingOp.put("a", List.of(Map.of("$cb", 701)));

                        final IllegalStateException mixedErr = assertThrows(
                                IllegalStateException.class,
                                () -> session.handleTransactionBatchWithMetadata(
                                        "id-mixed", List.of(precedingOp, physIdOp)));
                        assertTrue(mixedErr.getMessage().contains("bakePhysicsAsync"));
                        assertTrue(mixedErr.getMessage().contains("bake_physics_async"));
                    })
                    .get(5, TimeUnit.SECONDS);

            assertEquals(0, txExecutions.get(), "Pre-check must reject id batches before entering transaction service");
            assertEquals(0, txCommits.get(), "Rejected id batches must never commit");
            assertEquals(0, bakeInvocations.get(), "Rejected sync bake methods must never be invoked");
            assertEquals(0, paramReads.get(), "Preceding operations must not execute when pre-check rejects batch");
            assertEquals(
                    List.of(List.of(701)),
                    releasedCallbacks,
                    "Batch failure cleanup must release callbacks declared in rejected id batch");
        } finally {
            scope.close();
        }
    }

    @Test
    void transactionBatchOverloadOperationsRejectSyncBakeWithTxRefAndCleanUpIntermediateState() throws Exception {
        final DisposableScope scope = new DisposableScope();
        try {
            final ObjectHandleRegistry handles = new ObjectHandleRegistry();
            handles.openBucket(OWNER_ID, scope);

            final AtomicInteger bakeInvocations = new AtomicInteger();
            final AtomicInteger txExecutions = new AtomicInteger();
            final AtomicInteger txCommits = new AtomicInteger();
            final AtomicInteger registrationCloses = new AtomicInteger();
            final AtomicReference<Thread> lastInvocationThread = new AtomicReference<>();
            final CubismModel model = stubModel(bakeInvocations, lastInvocationThread, new AtomicInteger());
            final long modelHandle = handles.register(OWNER_ID, model, MODEL_BINARY);

            final CubismModelAccess modelAccess = () -> model;
            final long modelAccessHandle = handles.register(OWNER_ID, modelAccess, CubismModelAccess.class.getName());

            final EventBus stubBus = (EventBus) Proxy.newProxyInstance(
                    EventBus.class.getClassLoader(), new Class<?>[] {EventBus.class}, (proxy, method, args) -> {
                        if (method.getDeclaringClass() == Object.class) {
                            return switch (method.getName()) {
                                case "toString" -> "StubEventBus";
                                case "hashCode" -> System.identityHashCode(proxy);
                                case "equals" -> proxy == args[0];
                                default -> null;
                            };
                        }
                        if ("subscribe".equals(method.getName())) {
                            return (Registration) registrationCloses::incrementAndGet;
                        }
                        throw new UnsupportedOperationException("Unexpected EventBus call: " + method.getName());
                    });
            final long busHandle = handles.register(OWNER_ID, stubBus, EventBus.class.getName());

            final UserFileHandle readGrant = stubReadGrant();
            handles.register(OWNER_ID, readGrant, UserFileHandle.class.getName());

            final AuthoringTransactionService txService = countingTransactionService(txExecutions, txCommits);
            final List<List<Integer>> releasedCallbacks = new CopyOnWriteArrayList<>();
            final PythonSdkGatewaySession.CallbackSender sender = new PythonSdkGatewaySession.CallbackSender() {
                @Override
                public void sendAsyncCallback(
                        final int callbackId, final long rootContextHandleId, final List<Object> wireArgs) {}

                @Override
                public void sendReleaseCallbacks(final List<Integer> callbackIds) {
                    releasedCallbacks.add(List.copyOf(callbackIds));
                }
            };

            final PluginContext context = FakePluginContext.builder()
                    .disposableScope(scope)
                    .eventBus(stubBus)
                    .service(AuthoringTransactionService.class, txService)
                    .permissions(List.of(
                            perm(PermissionIds.TURBOISM_CUBISM_MODEL_READ),
                            perm(PermissionIds.TURBOISM_CUBISM_MODEL_WRITE),
                            perm(PermissionIds.TURBOISM_FILE_READ),
                            perm(PermissionIds.TURBOISM_EVENT_SUBSCRIBE),
                            perm(PermissionIds.TURBOISM_UI_APPEARANCE_OBSERVE)))
                    .build();

            final PythonSdkGatewaySession session = new PythonSdkGatewaySession(
                    OWNER_ID,
                    context,
                    Set.of(
                            PermissionIds.TURBOISM_CUBISM_MODEL_READ,
                            PermissionIds.TURBOISM_CUBISM_MODEL_WRITE,
                            PermissionIds.TURBOISM_FILE_READ,
                            PermissionIds.TURBOISM_EVENT_SUBSCRIBE,
                            PermissionIds.TURBOISM_UI_APPEARANCE_OBSERVE),
                    handles,
                    GeneratedSdkDispatcher.INSTANCE,
                    null,
                    sender,
                    Duration.ofSeconds(3));

            final Object msGrantWireArg = session.toWire(new MotionSyncSettings.UserFileBakeRequest(
                    "setting-grant", readGrant, 30.0, 0, MotionSyncSettings.BakeOptions.defaults(), Optional.empty()));
            final Object physWireArg = session.toWire(new PhysicsSettings.PhysicsBakeRequest(
                    new PhysicsSettings.PhysicsBakeTarget("Anim", "scene-1", "track-1"),
                    Optional.of(0),
                    Optional.of(10),
                    Set.of(),
                    Set.of(),
                    Optional.of(30.0),
                    false,
                    PhysicsSettings.CurveMode.EVERY_FRAME,
                    false));

            final int baselineLiveRegistrations = session.liveRegistrationCount();

            // 1. Single-op "ov" batch targeting CubismModel#bakePhysics directly
            final Map<String, Object> singleOvPhys = new LinkedHashMap<>();
            singleOvPhys.put("kind", "ov");
            singleOvPhys.put("o", MODEL_BINARY);
            singleOvPhys.put("n", "bakePhysics");
            singleOvPhys.put("h", modelHandle);
            singleOvPhys.put("a", List.of(physWireArg));

            final IllegalStateException singlePhysErr = assertThrows(
                    IllegalStateException.class,
                    () -> session.handleTransactionBatchWithMetadata("ov-single-phys", List.of(singleOvPhys)));
            assertTrue(singlePhysErr.getMessage().contains("bakePhysicsAsync"));
            assertTrue(singlePhysErr.getMessage().contains("bake_physics_async"));

            // 2. Multi-op "ov" batch: op 0 creates intermediate Registration with callback 801,
            //    op 1 resolves CubismModel via CubismModelAccess#active,
            //    op 2 invokes CubismModel#bakeMotionSync via $tx_ref -> must fail, close Registration, release 801
            final Map<String, Object> subscribeOp = new LinkedHashMap<>();
            subscribeOp.put("kind", "ov");
            subscribeOp.put("o", EventBus.class.getName());
            subscribeOp.put("n", "subscribe");
            subscribeOp.put("h", busHandle);
            subscribeOp.put(
                    "a",
                    List.of(
                            Map.of("$cls", dev.turboism.sdk.appearance.AppearanceChangedEvent.class.getName()),
                            Map.of("$cb", 801)));

            final Map<String, Object> activeModelOp = new LinkedHashMap<>();
            activeModelOp.put("kind", "ov");
            activeModelOp.put("o", CubismModelAccess.class.getName());
            activeModelOp.put("n", "active");
            activeModelOp.put("h", modelAccessHandle);
            activeModelOp.put("a", List.of());

            final Map<String, Object> txRefMsOp = new LinkedHashMap<>();
            txRefMsOp.put("kind", "ov");
            txRefMsOp.put("o", MODEL_BINARY);
            txRefMsOp.put("n", "bakeMotionSync");
            txRefMsOp.put("h", Map.of("$tx_ref", 1));
            txRefMsOp.put("a", List.of(msGrantWireArg));

            final IllegalStateException mixedOvErr = assertThrows(
                    IllegalStateException.class,
                    () -> session.handleTransactionBatchWithMetadata(
                            "ov-mixed-txref-ms", List.of(subscribeOp, activeModelOp, txRefMsOp)));
            assertTrue(
                    mixedOvErr.getMessage().contains("bakeMotionSyncAsync"),
                    "Expected Java async hint: " + mixedOvErr.getMessage());
            assertTrue(
                    mixedOvErr.getMessage().contains("bake_motion_sync_async"),
                    "Expected Python async hint: " + mixedOvErr.getMessage());

            assertEquals(2, txExecutions.get(), "Dynamic ov batches enter transaction execution to resolve overloads");
            assertEquals(0, txCommits.get(), "Rejected ov batches must never commit");
            assertEquals(0, bakeInvocations.get(), "Rejected sync bake methods must never be invoked");
            assertEquals(
                    1,
                    registrationCloses.get(),
                    "Intermediate AutoCloseable registration handle must be closed on batch rejection");
            assertEquals(
                    baselineLiveRegistrations,
                    session.liveRegistrationCount(),
                    "No live registrations may leak after batch rejection");
            assertEquals(
                    List.of(List.of(801)),
                    releasedCallbacks,
                    "All batch callback IDs must be released on ov batch rejection");
        } finally {
            scope.close();
        }
    }

    private static AuthoringTransactionService countingTransactionService(
            final AtomicInteger executions, final AtomicInteger commits) {
        return new AuthoringTransactionService() {
            @Override
            public <T> AuthoringTransactionResult<T> execute(
                    final AuthoringTransactionOptions options, final AuthoringTransactionWork<T> work) {
                executions.incrementAndGet();
                try {
                    final T value = work.run();
                    commits.incrementAndGet();
                    final AuthoringTransactionReceipt receipt = new AuthoringTransactionReceipt(
                            "tx-" + commits.get(),
                            options.label(),
                            HistorySnapshot.unavailable(),
                            HistorySnapshot.unavailable(),
                            Optional.of("hist-" + commits.get()));
                    return AuthoringTransactionResult.committed(value, receipt);
                } catch (RuntimeException runtime) {
                    throw runtime;
                } catch (Exception checked) {
                    throw new IllegalStateException(checked);
                }
            }
        };
    }

    @Test
    void generatedDispatcherMarksWindowLifecycleMethodsAsUiThreadExempt() {
        final GeneratedSdkDispatcher dispatcher = GeneratedSdkDispatcher.INSTANCE;

        final List<String> exemptKeys = List.of(
                ATLAS_OPEN_EDITOR_KEY,
                ATLAS_CONFIRM_EDITOR_KEY,
                ATLAS_CANCEL_EDITOR_KEY,
                PHYSICS_OPEN_WINDOW_KEY,
                OW_OPEN_WINDOW_KEY,
                OW_CLOSE_WINDOW_KEY,
                OW_OPEN_PROJECT_HANDLE_KEY);

        for (final String key : exemptKeys) {
            final int id = dispatcher.resolveMethodIdByKey(key);
            assertTrue(id >= 0, "Expected methodId for " + key);
            assertFalse(dispatcher.requiresUiThread(id), "Expected requiresUiThread=false for " + key);
            assertFalse(dispatcher.forbidsUiThread(id), "Expected forbidsUiThread=false for " + key);
            assertFalse(dispatcher.isReadOnly(id), "Expected isReadOnly=false for " + key);
        }

        // Raw Path overload is intentionally omitted from Python SDK admission in favor of UserFileHandle.
        assertEquals(-1, dispatcher.resolveMethodIdByKey(OW_OPEN_PROJECT_PATH_KEY));

        // PhysicsSimulatorService.closeWindow has no async wait branch and stays UI-thread-bound;
        // read-only window state queries also stay UI-thread-bound.
        for (final String key : List.of(PHYSICS_CLOSE_WINDOW_KEY, ATLAS_IS_WINDOW_OPEN_KEY, OW_WINDOW_STATE_KEY)) {
            final int id = dispatcher.resolveMethodIdByKey(key);
            assertTrue(id >= 0, "Expected methodId for " + key);
            assertTrue(dispatcher.requiresUiThread(id), "Expected requiresUiThread=true for " + key);
            assertFalse(dispatcher.forbidsUiThread(id), "Expected forbidsUiThread=false for " + key);
        }
    }

    @Test
    void backgroundRpcInvokesWindowLifecycleMethodsOffEdtAndEnforcesPermissions() throws Exception {
        final DisposableScope scope = new DisposableScope();
        try {
            final ObjectHandleRegistry handles = new ObjectHandleRegistry();
            handles.openBucket(OWNER_ID, scope);

            final AtomicInteger invocations = new AtomicInteger();
            final AtomicInteger eventDrivenWaits = new AtomicInteger();
            final AtomicReference<Thread> lastInvocationThread = new AtomicReference<>();

            final TextureAtlasEditorSession atlas =
                    stubTextureAtlasSession(invocations, eventDrivenWaits, lastInvocationThread);
            final PhysicsSimulatorService physics =
                    stubPhysicsSimulatorService(invocations, eventDrivenWaits, lastInvocationThread);
            final NativeExpressionPoseService ow =
                    stubExpressionPoseService(invocations, eventDrivenWaits, lastInvocationThread);

            final long atlasHandle = handles.register(OWNER_ID, atlas, TEXTURE_ATLAS_BINARY);
            final long physicsHandle = handles.register(OWNER_ID, physics, PHYSICS_SIM_BINARY);
            final long owHandle = handles.register(OWNER_ID, ow, OW_POSE_BINARY);

            final UserFileHandle readGrant = stubReadGrant();
            final long grantHandle = handles.register(OWNER_ID, readGrant, UserFileHandle.class.getName());

            final PluginContext context = FakePluginContext.builder()
                    .disposableScope(scope)
                    .permissions(List.of(
                            perm(PermissionIds.TURBOISM_CUBISM_MODEL_READ),
                            perm(PermissionIds.TURBOISM_CUBISM_MODEL_WRITE),
                            perm(PermissionIds.TURBOISM_FILE_READ)))
                    .build();

            final PythonSdkGatewaySession writeSession = new PythonSdkGatewaySession(
                    OWNER_ID,
                    context,
                    Set.of(
                            PermissionIds.TURBOISM_CUBISM_MODEL_READ,
                            PermissionIds.TURBOISM_CUBISM_MODEL_WRITE,
                            PermissionIds.TURBOISM_FILE_READ),
                    handles,
                    GeneratedSdkDispatcher.INSTANCE,
                    null,
                    (cb, ctx, args) -> {},
                    Duration.ofSeconds(3));

            final GeneratedSdkDispatcher dispatcher = GeneratedSdkDispatcher.INSTANCE;
            final int atlasOpenId = dispatcher.resolveMethodIdByKey(ATLAS_OPEN_EDITOR_KEY);
            final int atlasConfirmId = dispatcher.resolveMethodIdByKey(ATLAS_CONFIRM_EDITOR_KEY);
            final int atlasCancelId = dispatcher.resolveMethodIdByKey(ATLAS_CANCEL_EDITOR_KEY);
            final int physOpenId = dispatcher.resolveMethodIdByKey(PHYSICS_OPEN_WINDOW_KEY);
            final int owOpenId = dispatcher.resolveMethodIdByKey(OW_OPEN_WINDOW_KEY);
            final int owCloseId = dispatcher.resolveMethodIdByKey(OW_CLOSE_WINDOW_KEY);
            final int owOpenHandleId = dispatcher.resolveMethodIdByKey(OW_OPEN_PROJECT_HANDLE_KEY);

            final Object handleWireArg = writeSession.toWire(readGrant);

            final CompletableFuture<Void> rpcFuture = CompletableFuture.runAsync(() -> {
                final Thread workerThread = Thread.currentThread();
                assertFalse(SwingUtilities.isEventDispatchThread());
                try {
                    assertEquals(Boolean.TRUE, writeSession.handleInvoke(atlasOpenId, atlasHandle, List.of()));
                    assertSame(workerThread, lastInvocationThread.get());
                    assertEquals(Boolean.TRUE, writeSession.handleInvoke(atlasConfirmId, atlasHandle, List.of()));
                    assertSame(workerThread, lastInvocationThread.get());
                    assertEquals(Boolean.TRUE, writeSession.handleInvoke(atlasCancelId, atlasHandle, List.of()));
                    assertSame(workerThread, lastInvocationThread.get());

                    final Map<?, ?> physMap = assertInstanceOf(
                            Map.class, writeSession.handleInvoke(physOpenId, physicsHandle, List.of()));
                    assertSame(workerThread, lastInvocationThread.get());
                    final Map<?, ?> physFields = assertInstanceOf(Map.class, physMap.get("f"));
                    assertEquals(Boolean.TRUE, physFields.get("open"));

                    final Map<?, ?> owOpenMap =
                            assertInstanceOf(Map.class, writeSession.handleInvoke(owOpenId, owHandle, List.of()));
                    assertSame(workerThread, lastInvocationThread.get());
                    assertEquals(
                            Boolean.TRUE,
                            assertInstanceOf(Map.class, owOpenMap.get("f")).get("open"));

                    final Map<?, ?> owCloseMap =
                            assertInstanceOf(Map.class, writeSession.handleInvoke(owCloseId, owHandle, List.of()));
                    assertSame(workerThread, lastInvocationThread.get());
                    assertEquals(
                            Boolean.FALSE,
                            assertInstanceOf(Map.class, owCloseMap.get("f")).get("open"));

                    final Map<?, ?> owHandleMap = assertInstanceOf(
                            Map.class, writeSession.handleInvoke(owOpenHandleId, owHandle, List.of(handleWireArg)));
                    assertSame(workerThread, lastInvocationThread.get());
                    assertEquals(
                            Boolean.TRUE,
                            assertInstanceOf(Map.class, owHandleMap.get("f")).get("project_loaded"));
                } catch (Exception ex) {
                    throw new RuntimeException(ex);
                }
            });
            rpcFuture.get(5, TimeUnit.SECONDS);
            assertEquals(7, invocations.get());
            assertEquals(7, eventDrivenWaits.get(), "All 7 off-EDT calls must complete event-driven wait path");

            // Read-only narrowed session must still be blocked for all 7 admitted mutating window lifecycle methods.
            final PythonSdkGatewaySession readOnlySession = new PythonSdkGatewaySession(
                    OWNER_ID,
                    context,
                    Set.of(PermissionIds.TURBOISM_CUBISM_MODEL_READ, PermissionIds.TURBOISM_FILE_READ),
                    handles,
                    GeneratedSdkDispatcher.INSTANCE,
                    null,
                    (cb, ctx, args) -> {},
                    Duration.ofSeconds(3));
            assertThrows(
                    CubismPermissionException.class,
                    () -> readOnlySession.handleInvoke(atlasOpenId, atlasHandle, List.of()));
            assertThrows(
                    CubismPermissionException.class,
                    () -> readOnlySession.handleInvoke(atlasConfirmId, atlasHandle, List.of()));
            assertThrows(
                    CubismPermissionException.class,
                    () -> readOnlySession.handleInvoke(atlasCancelId, atlasHandle, List.of()));
            assertThrows(
                    CubismPermissionException.class,
                    () -> readOnlySession.handleInvoke(physOpenId, physicsHandle, List.of()));
            assertThrows(
                    CubismPermissionException.class, () -> readOnlySession.handleInvoke(owOpenId, owHandle, List.of()));
            assertThrows(
                    CubismPermissionException.class,
                    () -> readOnlySession.handleInvoke(owCloseId, owHandle, List.of()));
            assertThrows(
                    CubismPermissionException.class,
                    () -> readOnlySession.handleInvoke(owOpenHandleId, owHandle, List.of(handleWireArg)));
            assertEquals(7, invocations.get(), "Blocked read-only calls must never reach window services");
            assertTrue(grantHandle > 0);
        } finally {
            scope.close();
        }
    }

    @Test
    void windowLifecycleExemptMethodsAllowEdtInvocationWithoutForbidsUiThreadRejection() throws Exception {
        final DisposableScope scope = new DisposableScope();
        try {
            final ObjectHandleRegistry handles = new ObjectHandleRegistry();
            handles.openBucket(OWNER_ID, scope);

            final AtomicInteger invocations = new AtomicInteger();
            final AtomicInteger eventDrivenWaits = new AtomicInteger();
            final AtomicReference<Thread> lastInvocationThread = new AtomicReference<>();

            final long atlasHandle = handles.register(
                    OWNER_ID,
                    stubTextureAtlasSession(invocations, eventDrivenWaits, lastInvocationThread),
                    TEXTURE_ATLAS_BINARY);
            final long physicsHandle = handles.register(
                    OWNER_ID,
                    stubPhysicsSimulatorService(invocations, eventDrivenWaits, lastInvocationThread),
                    PHYSICS_SIM_BINARY);
            final long owHandle = handles.register(
                    OWNER_ID,
                    stubExpressionPoseService(invocations, eventDrivenWaits, lastInvocationThread),
                    OW_POSE_BINARY);
            final UserFileHandle readGrant = stubReadGrant();
            handles.register(OWNER_ID, readGrant, UserFileHandle.class.getName());

            final PluginContext context = FakePluginContext.builder()
                    .disposableScope(scope)
                    .permissions(List.of(
                            perm(PermissionIds.TURBOISM_CUBISM_MODEL_READ),
                            perm(PermissionIds.TURBOISM_CUBISM_MODEL_WRITE),
                            perm(PermissionIds.TURBOISM_FILE_READ)))
                    .build();

            final PythonSdkGatewaySession session = new PythonSdkGatewaySession(
                    OWNER_ID,
                    context,
                    Set.of(
                            PermissionIds.TURBOISM_CUBISM_MODEL_READ,
                            PermissionIds.TURBOISM_CUBISM_MODEL_WRITE,
                            PermissionIds.TURBOISM_FILE_READ),
                    handles,
                    GeneratedSdkDispatcher.INSTANCE,
                    null,
                    (cb, ctx, args) -> {},
                    Duration.ofSeconds(3));

            final GeneratedSdkDispatcher dispatcher = GeneratedSdkDispatcher.INSTANCE;
            final int atlasOpenId = dispatcher.resolveMethodIdByKey(ATLAS_OPEN_EDITOR_KEY);
            final int atlasConfirmId = dispatcher.resolveMethodIdByKey(ATLAS_CONFIRM_EDITOR_KEY);
            final int atlasCancelId = dispatcher.resolveMethodIdByKey(ATLAS_CANCEL_EDITOR_KEY);
            final int physOpenId = dispatcher.resolveMethodIdByKey(PHYSICS_OPEN_WINDOW_KEY);
            final int owOpenId = dispatcher.resolveMethodIdByKey(OW_OPEN_WINDOW_KEY);
            final int owCloseId = dispatcher.resolveMethodIdByKey(OW_CLOSE_WINDOW_KEY);
            final int owOpenHandleId = dispatcher.resolveMethodIdByKey(OW_OPEN_PROJECT_HANDLE_KEY);

            final Object handleWireArg = session.toWire(readGrant);

            // Direct Swing EDT invocation must NOT be rejected by FORBIDS_UI_THREAD; it runs the
            // non-blocking EDT fast-path safely on the EDT without throwing IllegalStateException.
            SwingUtilities.invokeAndWait(() -> {
                assertTrue(SwingUtilities.isEventDispatchThread());
                try {
                    assertEquals(Boolean.FALSE, session.handleInvoke(atlasOpenId, atlasHandle, List.of()));
                    assertEquals(Boolean.FALSE, session.handleInvoke(atlasConfirmId, atlasHandle, List.of()));
                    assertEquals(Boolean.FALSE, session.handleInvoke(atlasCancelId, atlasHandle, List.of()));
                    assertInstanceOf(Map.class, session.handleInvoke(physOpenId, physicsHandle, List.of()));
                    assertInstanceOf(Map.class, session.handleInvoke(owOpenId, owHandle, List.of()));
                    assertInstanceOf(Map.class, session.handleInvoke(owCloseId, owHandle, List.of()));
                    assertInstanceOf(Map.class, session.handleInvoke(owOpenHandleId, owHandle, List.of(handleWireArg)));
                } catch (Exception ex) {
                    throw new RuntimeException(ex);
                }
            });
            assertEquals(7, invocations.get(), "All 7 admitted UI_THREAD_EXEMPT methods must succeed on EDT");
            assertEquals(0, eventDrivenWaits.get(), "EDT path must remain non-blocking");
        } finally {
            scope.close();
        }
    }

    private static void awaitSimulatedEdtLifecycleEvent(final AtomicInteger eventDrivenWaits) {
        final CompletableFuture<Boolean> eventFired = new CompletableFuture<>();
        SwingUtilities.invokeLater(() -> eventFired.complete(Boolean.TRUE));
        try {
            assertTrue(eventFired.get(3, TimeUnit.SECONDS));
            eventDrivenWaits.incrementAndGet();
        } catch (Exception ex) {
            throw new RuntimeException(ex);
        }
    }

    private static TextureAtlasEditorSession stubTextureAtlasSession(
            final AtomicInteger invocations,
            final AtomicInteger eventDrivenWaits,
            final AtomicReference<Thread> lastInvocationThread) {
        return new TextureAtlasEditorSession() {
            @Override
            public Optional<TextureAtlasSummary> summary() {
                return Optional.empty();
            }

            @Override
            public Optional<TextureAtlasSummary> selectedTexture() {
                return Optional.empty();
            }

            @Override
            public boolean openEditor() {
                return runWindowOp();
            }

            @Override
            public boolean confirmEditor() {
                return runWindowOp();
            }

            @Override
            public boolean cancelEditor() {
                return runWindowOp();
            }

            private boolean runWindowOp() {
                invocations.incrementAndGet();
                lastInvocationThread.set(Thread.currentThread());
                if (SwingUtilities.isEventDispatchThread()) {
                    return false;
                }
                awaitSimulatedEdtLifecycleEvent(eventDrivenWaits);
                return true;
            }
        };
    }

    private static PhysicsSimulatorService stubPhysicsSimulatorService(
            final AtomicInteger invocations,
            final AtomicInteger eventDrivenWaits,
            final AtomicReference<Thread> lastInvocationThread) {
        return (PhysicsSimulatorService) Proxy.newProxyInstance(
                PhysicsSimulatorService.class.getClassLoader(),
                new Class<?>[] {PhysicsSimulatorService.class},
                (proxy, method, args) -> {
                    if (method.getDeclaringClass() == Object.class) {
                        return switch (method.getName()) {
                            case "toString" -> "StubPhysicsSimulatorService";
                            case "hashCode" -> System.identityHashCode(proxy);
                            case "equals" -> proxy == args[0];
                            default -> null;
                        };
                    }
                    if ("openWindow".equals(method.getName())) {
                        invocations.incrementAndGet();
                        lastInvocationThread.set(Thread.currentThread());
                        final boolean opened;
                        if (SwingUtilities.isEventDispatchThread()) {
                            opened = false;
                        } else {
                            awaitSimulatedEdtLifecycleEvent(eventDrivenWaits);
                            opened = true;
                        }
                        return new PhysicsSimulatorService.SimulatorWindowState(
                                true,
                                opened,
                                PhysicsSimulatorService.SimulatorTab.PHYSICS,
                                "",
                                true,
                                false,
                                false,
                                false,
                                false,
                                false,
                                false,
                                false,
                                60,
                                1.0f,
                                PhysicsSimulatorService.PreviewMode.MODE_A,
                                false,
                                false,
                                false,
                                PhysicsSimulatorService.FadeType.NONE,
                                0,
                                0,
                                "",
                                "");
                    }
                    throw new UnsupportedOperationException("Unexpected call: " + method.getName());
                });
    }

    private static NativeExpressionPoseService stubExpressionPoseService(
            final AtomicInteger invocations,
            final AtomicInteger eventDrivenWaits,
            final AtomicReference<Thread> lastInvocationThread) {
        return (NativeExpressionPoseService) Proxy.newProxyInstance(
                NativeExpressionPoseService.class.getClassLoader(),
                new Class<?>[] {NativeExpressionPoseService.class},
                (proxy, method, args) -> {
                    if (method.getDeclaringClass() == Object.class) {
                        return switch (method.getName()) {
                            case "toString" -> "StubNativeExpressionPoseService";
                            case "hashCode" -> System.identityHashCode(proxy);
                            case "equals" -> proxy == args[0];
                            default -> null;
                        };
                    }
                    return switch (method.getName()) {
                        case "windowState" ->
                            new NativeExpressionPoseService.ViewerWindowState(
                                    true, false, false, false, "", "", 0, false, "", false);
                        case "openWindow" -> {
                            invocations.incrementAndGet();
                            lastInvocationThread.set(Thread.currentThread());
                            if (SwingUtilities.isEventDispatchThread()) {
                                yield new NativeExpressionPoseService.ViewerWindowState(
                                        true, false, false, false, "", "", 0, false, "", false);
                            }
                            awaitSimulatedEdtLifecycleEvent(eventDrivenWaits);
                            yield new NativeExpressionPoseService.ViewerWindowState(
                                    true, true, true, false, "", "", 0, false, "", false);
                        }
                        case "closeWindow" -> {
                            invocations.incrementAndGet();
                            lastInvocationThread.set(Thread.currentThread());
                            if (!SwingUtilities.isEventDispatchThread()) {
                                awaitSimulatedEdtLifecycleEvent(eventDrivenWaits);
                            }
                            yield new NativeExpressionPoseService.ViewerWindowState(
                                    true, false, false, false, "", "", 0, false, "", false);
                        }
                        case "openProject" -> {
                            invocations.incrementAndGet();
                            lastInvocationThread.set(Thread.currentThread());
                            final String pathLabel =
                                    args[0] instanceof Path p ? p.toString() : ((UserFileHandle) args[0]).displayName();
                            if (SwingUtilities.isEventDispatchThread()) {
                                yield new NativeExpressionPoseService.ViewerWindowState(
                                        true, false, false, false, "", "", 0, false, "", false);
                            }
                            awaitSimulatedEdtLifecycleEvent(eventDrivenWaits);
                            yield new NativeExpressionPoseService.ViewerWindowState(
                                    true, true, true, true, pathLabel, "", 0, false, "demo.model3.json", false);
                        }
                        default -> throw new UnsupportedOperationException("Unexpected call: " + method.getName());
                    };
                });
    }

    private static MotionSyncService stubMotionSyncService(
            final AtomicInteger invocations, final AtomicReference<Thread> lastInvocationThread) {
        return stubMotionSyncService(invocations, invocations, lastInvocationThread);
    }

    private static MotionSyncService stubMotionSyncService(
            final AtomicInteger syncInvocations,
            final AtomicInteger exemptInvocations,
            final AtomicReference<Thread> lastInvocationThread) {
        final MotionSyncService.HeadlessEngineInfo engineInfo =
                new MotionSyncService.HeadlessEngineInfo(true, "cri", "CRI", Optional.empty(), true, "ready");
        final MotionSyncService.HeadlessAnalysisResult analysisResult = new MotionSyncService.HeadlessAnalysisResult(
                true,
                Optional.empty(),
                44100,
                32,
                30.0,
                1,
                0,
                1,
                List.of("ParamMouthOpenY"),
                List.of(new MotionSyncService.AnalyzedFrame(0, Map.of("ParamMouthOpenY", 0.5f))),
                "ok");
        return (MotionSyncService) Proxy.newProxyInstance(
                MotionSyncService.class.getClassLoader(),
                new Class<?>[] {MotionSyncService.class},
                (proxy, method, args) -> {
                    if (method.getDeclaringClass() == Object.class) {
                        return switch (method.getName()) {
                            case "toString" -> "StubMotionSyncService";
                            case "hashCode" -> System.identityHashCode(proxy);
                            case "equals" -> proxy == args[0];
                            default -> null;
                        };
                    }
                    return switch (method.getName()) {
                        case "headlessEngineInfo" -> {
                            exemptInvocations.incrementAndGet();
                            lastInvocationThread.set(Thread.currentThread());
                            yield engineInfo;
                        }
                        case "analyzeAudioHeadless" -> {
                            assertFalse(
                                    SwingUtilities.isEventDispatchThread(),
                                    "analyzeAudioHeadless must execute off the Swing EDT");
                            syncInvocations.incrementAndGet();
                            lastInvocationThread.set(Thread.currentThread());
                            yield analysisResult;
                        }
                        case "analyzeAudioHeadlessAsync" -> {
                            exemptInvocations.incrementAndGet();
                            lastInvocationThread.set(Thread.currentThread());
                            yield CompletableFuture.completedFuture(analysisResult);
                        }
                        default -> throw new UnsupportedOperationException("Unexpected call: " + method.getName());
                    };
                });
    }

    private static CubismModel stubModel(
            final AtomicInteger invocations, final AtomicReference<Thread> lastInvocationThread) {
        return stubModel(invocations, lastInvocationThread, new AtomicInteger());
    }

    private static CubismModel stubModel(
            final AtomicInteger invocations,
            final AtomicReference<Thread> lastInvocationThread,
            final AtomicInteger paramReads) {
        return (CubismModel) Proxy.newProxyInstance(
                CubismModel.class.getClassLoader(), new Class<?>[] {CubismModel.class}, (proxy, method, args) -> {
                    if (method.getDeclaringClass() == Object.class) {
                        return switch (method.getName()) {
                            case "toString" -> "StubCubismModel";
                            case "hashCode" -> System.identityHashCode(proxy);
                            case "equals" -> proxy == args[0];
                            default -> null;
                        };
                    }
                    if ("parameters".equals(method.getName())) {
                        paramReads.incrementAndGet();
                        return null;
                    }
                    if ("bakeMotionSync".equals(method.getName())) {
                        assertFalse(
                                SwingUtilities.isEventDispatchThread(),
                                "bakeMotionSync must execute off the Swing EDT");
                        invocations.incrementAndGet();
                        lastInvocationThread.set(Thread.currentThread());
                        final String settingId = args[0] instanceof MotionSyncSettings.BakeRequest req
                                ? req.settingId()
                                : ((MotionSyncSettings.UserFileBakeRequest) args[0]).settingId();
                        return new MotionSyncSettings.BakeResult(
                                settingId,
                                30.0,
                                0,
                                12,
                                0,
                                Map.of(
                                        new ParameterId("ParamMouthOpenY"),
                                        List.of(new MotionSyncSettings.BakedKeyframe(0, 0.5f))));
                    }
                    if ("bakePhysics".equals(method.getName())) {
                        assertFalse(
                                SwingUtilities.isEventDispatchThread(), "bakePhysics must execute off the Swing EDT");
                        invocations.incrementAndGet();
                        lastInvocationThread.set(Thread.currentThread());
                        final PhysicsSettings.PhysicsBakeRequest req = (PhysicsSettings.PhysicsBakeRequest) args[0];
                        return new PhysicsSettings.PhysicsBakeResult(
                                req.target().animationName(),
                                req.target().sceneGuid(),
                                req.target().trackGuid(),
                                0,
                                10,
                                30.0,
                                req.curveMode(),
                                Optional.empty(),
                                11,
                                Map.of(new ParameterId("ParamHairFront"), 11));
                    }
                    throw new UnsupportedOperationException("Unexpected call: " + method.getName());
                });
    }

    private static UserFileHandle stubReadGrant() {
        return (UserFileHandle) Proxy.newProxyInstance(
                UserFileHandle.class.getClassLoader(), new Class<?>[] {UserFileHandle.class}, (proxy, method, args) -> {
                    if (method.getDeclaringClass() == Object.class) {
                        return switch (method.getName()) {
                            case "toString" -> "StubUserFileHandle";
                            case "hashCode" -> System.identityHashCode(proxy);
                            case "equals" -> proxy == args[0];
                            default -> null;
                        };
                    }
                    return switch (method.getName()) {
                        case "state" -> UserFileHandleState.ACTIVE;
                        case "mode" -> UserFileMode.READ;
                        case "displayName" -> "voice.wav";
                        default -> null;
                    };
                });
    }

    private static PluginPermission perm(final String id) {
        return new PluginPermission() {
            @Override
            public String id() {
                return id;
            }

            @Override
            public String scope() {
                return "test";
            }

            @Override
            public String reason() {
                return "test";
            }
        };
    }
}
