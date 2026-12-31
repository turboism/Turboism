package dev.turboism.script.gateway;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.turboism.sdk.cubism.id.ParameterId;
import dev.turboism.sdk.cubism.model.CubismModel;
import dev.turboism.sdk.cubism.model.MotionSyncSettings;
import dev.turboism.sdk.cubism.model.PhysicsSettings;
import dev.turboism.sdk.cubism.motionsync.MotionSyncService;
import dev.turboism.sdk.permission.CubismPermissionException;
import dev.turboism.sdk.permission.PermissionIds;
import dev.turboism.sdk.permission.PluginPermission;
import dev.turboism.sdk.plugin.DisposableScope;
import dev.turboism.sdk.plugin.PluginContext;
import dev.turboism.sdk.ui.UserFileHandle;
import dev.turboism.sdk.ui.UserFileHandleState;
import dev.turboism.sdk.ui.UserFileMode;
import dev.turboism.test.plugin.FakePluginContext;
import java.lang.reflect.Proxy;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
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
