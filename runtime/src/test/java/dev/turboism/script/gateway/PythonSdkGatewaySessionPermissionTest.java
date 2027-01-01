package dev.turboism.script.gateway;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNotSame;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.turboism.adapter.cubism.GatewayAdapterSurfaceTestFixtures;
import dev.turboism.script.shm.SharedMemoryArena;
import dev.turboism.sdk.action.ActionCatalogService;
import dev.turboism.sdk.config.PluginConfigRegistry;
import dev.turboism.sdk.config.PluginConfigStore;
import dev.turboism.sdk.cubism.CubismFacade;
import dev.turboism.sdk.cubism.backup.BackupArtifactHandle;
import dev.turboism.sdk.cubism.edit.DeformerOps;
import dev.turboism.sdk.cubism.edit.EditSession;
import dev.turboism.sdk.cubism.edit.EditSessionService;
import dev.turboism.sdk.cubism.edit.ParameterKeyOps;
import dev.turboism.sdk.cubism.edit.ParameterStructureOps;
import dev.turboism.sdk.cubism.edit.PartObjectOps;
import dev.turboism.sdk.cubism.edit.SelectionOps;
import dev.turboism.sdk.cubism.expressionpose.NativeExpressionPoseService;
import dev.turboism.sdk.cubism.history.HistorySnapshot;
import dev.turboism.sdk.cubism.mesh.ArtMeshMirrorService;
import dev.turboism.sdk.cubism.mesh.MeshEditContributionSurface;
import dev.turboism.sdk.cubism.mesh.MeshEditService;
import dev.turboism.sdk.cubism.model.CubismModel;
import dev.turboism.sdk.cubism.model.Part;
import dev.turboism.sdk.cubism.physics.PhysicsEditorService;
import dev.turboism.sdk.cubism.transaction.AuthoringTransactionOptions;
import dev.turboism.sdk.cubism.transaction.AuthoringTransactionReceipt;
import dev.turboism.sdk.cubism.transaction.AuthoringTransactionResult;
import dev.turboism.sdk.cubism.transaction.AuthoringTransactionService;
import dev.turboism.sdk.cubism.transaction.AuthoringTransactionWork;
import dev.turboism.sdk.mcp.McpHttpConnection;
import dev.turboism.sdk.mcp.McpStdioLaunch;
import dev.turboism.sdk.permission.CubismPermissionException;
import dev.turboism.sdk.permission.PermissionIds;
import dev.turboism.sdk.permission.PluginPermission;
import dev.turboism.sdk.plugin.CancellationToken;
import dev.turboism.sdk.plugin.DisposableScope;
import dev.turboism.sdk.plugin.PluginContext;
import dev.turboism.sdk.plugin.PluginService;
import dev.turboism.sdk.plugin.Registration;
import dev.turboism.sdk.script.ScriptRunHandle;
import dev.turboism.sdk.task.PluginTaskScheduler;
import dev.turboism.sdk.task.TaskHandle;
import dev.turboism.sdk.ui.HostViewPanel;
import dev.turboism.sdk.ui.HostViewPanelHandle;
import dev.turboism.sdk.ui.UiHostCapabilityService;
import dev.turboism.sdk.ui.UserFileAccessService;
import dev.turboism.sdk.ui.UserFileHandle;
import dev.turboism.sdk.ui.appearance.model.DeformerAppearance;
import dev.turboism.sdk.ui.appearance.model.ParameterAppearance;
import dev.turboism.sdk.ui.surface.HostPanelSurface;
import dev.turboism.sdk.ui.surface.HostPanelSurfaceService;
import dev.turboism.sdk.ui.table.HostTableSurface;
import dev.turboism.sdk.ui.table.HostTableSurfaceService;
import dev.turboism.sdk.ui.viewcontext.ViewContextMenuRegistry;
import dev.turboism.test.plugin.FakePluginContext;
import java.io.ByteArrayInputStream;
import java.io.InputStream;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.lang.reflect.Proxy;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.TreeSet;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.Test;

final class PythonSdkGatewaySessionPermissionTest {

    private static final String OWNER_ID = "exec:perm-test";

    private static final List<String> HIGH_PRIVILEGE_PERMISSIONS = List.of(
            PermissionIds.TURBOISM_CUBISM_MODEL_READ,
            PermissionIds.TURBOISM_CUBISM_MODEL_WRITE,
            PermissionIds.TURBOISM_UI_TOOLBAR_CONTRIBUTE,
            PermissionIds.TURBOISM_UI_PANEL_CONTRIBUTE,
            PermissionIds.TURBOISM_UI_FILE_CHOOSER_REQUEST,
            PermissionIds.TURBOISM_FILE_READ,
            PermissionIds.TURBOISM_FILE_WRITE,
            PermissionIds.TURBOISM_CONFIG_PLUGIN_READ,
            PermissionIds.TURBOISM_CONFIG_PLUGIN_WRITE);

    @Test
    void readOnlyNarrowedSessionBlocksServiceGateWritesAndNonCubismServices() throws Exception {
        final DisposableScope scope = new DisposableScope();
        try {
            final RecordingDispatchTable dispatcher = new RecordingDispatchTable();
            final ObjectHandleRegistry handles = new ObjectHandleRegistry();
            handles.openBucket(OWNER_ID, scope);

            final MeshEditService meshEdit = stubService(MeshEditService.class);
            final ArtMeshMirrorService artMeshMirror = stubService(ArtMeshMirrorService.class);
            final PhysicsEditorService physicsEditor = stubService(PhysicsEditorService.class);
            final ViewContextMenuRegistry viewContextMenu = stubService(ViewContextMenuRegistry.class);
            final MeshEditContributionSurface contributionSurface = stubService(MeshEditContributionSurface.class);
            final UserFileAccessService userFiles = stubService(UserFileAccessService.class);
            final PluginConfigRegistry configRegistry = stubService(PluginConfigRegistry.class);

            final PluginContext callerContext = highPrivilegeContext(
                    scope,
                    meshEdit,
                    artMeshMirror,
                    physicsEditor,
                    viewContextMenu,
                    contributionSurface,
                    userFiles,
                    configRegistry);

            final PythonSdkGatewaySession session = new PythonSdkGatewaySession(
                    OWNER_ID,
                    callerContext,
                    Set.of(PermissionIds.TURBOISM_CUBISM_MODEL_READ),
                    handles,
                    dispatcher,
                    null,
                    (cb, ctx, args) -> {},
                    Duration.ofSeconds(3));

            final long meshHandle = handles.register(OWNER_ID, meshEdit, MeshEditService.class.getName());
            final long mirrorHandle = handles.register(OWNER_ID, artMeshMirror, ArtMeshMirrorService.class.getName());
            final long physicsHandle = handles.register(OWNER_ID, physicsEditor, PhysicsEditorService.class.getName());
            final long vcmHandle = handles.register(OWNER_ID, viewContextMenu, ViewContextMenuRegistry.class.getName());
            final long contribHandle =
                    handles.register(OWNER_ID, contributionSurface, MeshEditContributionSurface.class.getName());
            final long userFilesHandle = handles.register(OWNER_ID, userFiles, UserFileAccessService.class.getName());
            final long configHandle = handles.register(OWNER_ID, configRegistry, PluginConfigRegistry.class.getName());

            // MeshEditService mutating methods must all be blocked (including non-prefix verbs
            // addPoints/movePoints/addEdges)
            assertThrows(
                    CubismPermissionException.class,
                    () -> session.handleOverload(MeshEditService.class.getName(), "addPoints", meshHandle, List.of()));
            assertThrows(
                    CubismPermissionException.class,
                    () -> session.handleOverload(MeshEditService.class.getName(), "movePoints", meshHandle, List.of()));
            assertThrows(
                    CubismPermissionException.class,
                    () -> session.handleOverload(MeshEditService.class.getName(), "addEdges", meshHandle, List.of()));
            assertThrows(
                    CubismPermissionException.class,
                    () -> session.handleOverload(
                            MeshEditService.class.getName(), "deletePoints", meshHandle, List.of()));
            assertThrows(
                    CubismPermissionException.class,
                    () -> session.handleOverload(
                            MeshEditService.class.getName(), "deleteEdges", meshHandle, List.of()));

            // ArtMeshMirrorService write verbs must be blocked
            assertThrows(
                    CubismPermissionException.class,
                    () -> session.handleOverload(
                            ArtMeshMirrorService.class.getName(), "participate", mirrorHandle, List.of()));
            assertThrows(
                    CubismPermissionException.class,
                    () -> session.handleOverload(
                            ArtMeshMirrorService.class.getName(), "setEnabled", mirrorHandle, List.of(Boolean.TRUE)));
            assertThrows(
                    CubismPermissionException.class,
                    () -> session.handleOverload(
                            ArtMeshMirrorService.class.getName(), "resetAxis", mirrorHandle, List.of()));

            // Capability-gated PhysicsEditorService Access.WRITE verbs must require MODEL_WRITE
            assertThrows(
                    CubismPermissionException.class,
                    () -> session.handleOverload(
                            PhysicsEditorService.class.getName(), "contribute", physicsHandle, List.of()));
            assertThrows(
                    CubismPermissionException.class,
                    () -> session.handleOverload(
                            PhysicsEditorService.class.getName(), "gifCommand", physicsHandle, List.of()));

            // ViewContextMenuRegistry write verbs must require UI_TOOLBAR_CONTRIBUTE
            assertThrows(
                    CubismPermissionException.class,
                    () -> session.handleOverload(
                            ViewContextMenuRegistry.class.getName(), "contributeStateButtons", vcmHandle, List.of()));
            assertThrows(
                    CubismPermissionException.class,
                    () -> session.handleOverload(
                            ViewContextMenuRegistry.class.getName(), "updateButtonState", vcmHandle, List.of()));

            // MeshEditContributionSurface write verbs must require MODEL_WRITE / UI_PANEL_CONTRIBUTE
            assertThrows(
                    CubismPermissionException.class,
                    () -> session.handleOverload(
                            MeshEditContributionSurface.class.getName(), "participate", contribHandle, List.of()));
            assertThrows(
                    CubismPermissionException.class,
                    () -> session.handleOverload(
                            MeshEditContributionSurface.class.getName(),
                            "contributeMirrorAxisAngleControl",
                            contribHandle,
                            List.of()));

            // UserFileAccessService must require file/chooser permissions
            assertThrows(
                    CubismPermissionException.class,
                    () -> session.handleOverload(
                            UserFileAccessService.class.getName(), "request", userFilesHandle, List.of()));
            assertThrows(
                    CubismPermissionException.class,
                    () -> session.handleOverload(
                            UserFileAccessService.class.getName(), "readUtf8", userFilesHandle, List.of()));
            assertThrows(
                    CubismPermissionException.class,
                    () -> session.handleOverload(
                            UserFileAccessService.class.getName(), "writeUtf8Atomic", userFilesHandle, List.of()));

            // PluginConfigRegistry must require config read/write permissions
            assertThrows(
                    CubismPermissionException.class,
                    () -> session.handleOverload(
                            PluginConfigRegistry.class.getName(), "readScope", configHandle, List.of("a.json")));
            assertThrows(
                    CubismPermissionException.class,
                    () -> session.handleOverload(
                            PluginConfigRegistry.class.getName(),
                            "writeString",
                            configHandle,
                            List.of("a.json", "k", "v")));

            // Unknown / unmapped receiver must fail closed on a narrowed session
            final long unknownHandle = handles.register(OWNER_ID, new Object(), Object.class.getName());
            assertThrows(
                    CubismPermissionException.class,
                    () -> session.handleOverload(Object.class.getName(), "doAnything", unknownHandle, List.of()));

            // None of the blocked calls may have reached the dispatcher
            assertEquals(0, dispatcher.invocations.size(), "Blocked calls must never reach the dispatcher");

            // Read-only methods and isAvailable() probes must still succeed
            assertEquals(
                    "ok:snapshot",
                    session.handleOverload(MeshEditService.class.getName(), "snapshot", meshHandle, List.of()));
            assertEquals(
                    "ok:isAvailable",
                    session.handleOverload(MeshEditService.class.getName(), "isAvailable", meshHandle, List.of()));
            assertEquals(
                    "ok:isAvailable",
                    session.handleOverload(
                            ArtMeshMirrorService.class.getName(), "isAvailable", mirrorHandle, List.of()));
            assertEquals(
                    "ok:isEnabled",
                    session.handleOverload(ArtMeshMirrorService.class.getName(), "isEnabled", mirrorHandle, List.of()));
            assertEquals(
                    "ok:isAvailable",
                    session.handleOverload(
                            ViewContextMenuRegistry.class.getName(), "isAvailable", vcmHandle, List.of()));

            // Zero-argument terminal verbs on Registration / ScriptRunHandle must remain allowed
            final AtomicInteger closedCount = new AtomicInteger();
            final Registration reg = closedCount::incrementAndGet;
            final long regHandle = handles.register(OWNER_ID, reg, Registration.class.getName());
            assertEquals(
                    "ok:close", session.handleOverload(Registration.class.getName(), "close", regHandle, List.of()));

            final ScriptRunHandle runHandle = stubService(ScriptRunHandle.class);
            final long scriptRunHandleId = handles.register(OWNER_ID, runHandle, ScriptRunHandle.class.getName());
            assertEquals(
                    "ok:cancel",
                    session.handleOverload(ScriptRunHandle.class.getName(), "cancel", scriptRunHandleId, List.of()));
        } finally {
            scope.close();
        }
    }

    @Test
    void narrowContextReturnsUnavailableSentinelsAndNarrowedServiceGateProxies() throws Exception {
        final DisposableScope scope = new DisposableScope();
        try {
            final AtomicInteger meshAddPointsCalls = new AtomicInteger();
            final AtomicInteger meshSnapshotCalls = new AtomicInteger();
            final MeshEditService meshEdit = (MeshEditService) Proxy.newProxyInstance(
                    MeshEditService.class.getClassLoader(),
                    new Class<?>[] {MeshEditService.class},
                    (proxy, method, args) -> switch (method.getName()) {
                        case "isAvailable" -> Boolean.TRUE;
                        case "snapshot" -> {
                            meshSnapshotCalls.incrementAndGet();
                            yield null;
                        }
                        case "addPoints" -> {
                            meshAddPointsCalls.incrementAndGet();
                            yield null;
                        }
                        default -> null;
                    });
            final ArtMeshMirrorService artMeshMirror = stubService(ArtMeshMirrorService.class);
            final PhysicsEditorService physicsEditor = stubService(PhysicsEditorService.class);
            final ViewContextMenuRegistry viewContextMenu = stubService(ViewContextMenuRegistry.class);
            final MeshEditContributionSurface contributionSurface = stubService(MeshEditContributionSurface.class);
            final UserFileAccessService userFiles = stubService(UserFileAccessService.class);
            final PluginConfigRegistry configRegistry = stubService(PluginConfigRegistry.class);

            final PluginContext callerContext = highPrivilegeContext(
                    scope,
                    meshEdit,
                    artMeshMirror,
                    physicsEditor,
                    viewContextMenu,
                    contributionSurface,
                    userFiles,
                    configRegistry);

            final ObjectHandleRegistry handles = new ObjectHandleRegistry();
            handles.openBucket(OWNER_ID, scope);

            final PythonSdkGatewaySession session = new PythonSdkGatewaySession(
                    OWNER_ID,
                    callerContext,
                    Set.of(PermissionIds.TURBOISM_CUBISM_MODEL_READ),
                    handles,
                    new RecordingDispatchTable(),
                    null,
                    (cb, ctx, args) -> {},
                    Duration.ofSeconds(3));

            final PluginContext narrowed = (PluginContext) handles.resolve(OWNER_ID, session.rootContextHandleId());

            // Permissions are filtered to the narrowed set
            assertEquals(
                    List.of(PermissionIds.TURBOISM_CUBISM_MODEL_READ),
                    narrowed.permissions().stream().map(PluginPermission::id).toList());

            // Direct service accessors return fail-closed unavailable sentinels
            assertFalse(narrowed.userFiles().isAvailable(), "userFiles() must be unavailable without file permissions");
            assertFalse(narrowed.config().isAvailable(), "config() must be unavailable without config permissions");

            // Directory lookups hide unauthorized services
            assertEquals(Optional.empty(), narrowed.services().find(PhysicsEditorService.class));
            assertEquals(Optional.empty(), narrowed.services().find(ViewContextMenuRegistry.class));
            assertEquals(Optional.empty(), narrowed.services().find(UserFileAccessService.class));
            assertEquals(Optional.empty(), narrowed.services().find(PluginConfigRegistry.class));
            assertEquals(Optional.empty(), narrowed.services().find(MeshEditContributionSurface.class));
            assertEquals(Optional.empty(), narrowed.services().find(Runnable.class));

            assertFalse(narrowed.services().installed().contains(PluginService.PHYSICS_EDITOR));
            assertFalse(narrowed.services().installed().contains(PluginService.VIEW_CONTEXT_MENU));
            assertFalse(narrowed.services().installed().contains(PluginService.USER_FILES));
            assertFalse(narrowed.services().installed().contains(PluginService.CONFIG));
            assertTrue(narrowed.services().installed().contains(PluginService.MESH_EDIT));

            // Directory lookup for MeshEditService returns a narrowed ServiceGateInstaller proxy
            final MeshEditService narrowedMeshEdit =
                    narrowed.services().find(MeshEditService.class).orElseThrow();
            assertTrue(narrowedMeshEdit.isAvailable());
            narrowedMeshEdit.snapshot();
            assertEquals(1, meshSnapshotCalls.get());
            assertThrows(CubismPermissionException.class, () -> narrowedMeshEdit.addPoints(List.of()));
            assertEquals(0, meshAddPointsCalls.get(), "Narrowed proxy must block addPoints before delegate");
        } finally {
            scope.close();
        }
    }

    @Test
    void handleTransactionBatchEnforcesExplicitServicePermissionsPerOperation() throws Exception {
        final DisposableScope scope = new DisposableScope();
        try {
            final RecordingDispatchTable dispatcher = new RecordingDispatchTable();
            final ObjectHandleRegistry handles = new ObjectHandleRegistry();
            handles.openBucket(OWNER_ID, scope);

            final MeshEditService meshEdit = stubService(MeshEditService.class);
            final ViewContextMenuRegistry viewContextMenu = stubService(ViewContextMenuRegistry.class);
            final AuthoringTransactionService txService = new AuthoringTransactionService() {
                @Override
                public <T> AuthoringTransactionResult<T> execute(
                        final AuthoringTransactionOptions options, final AuthoringTransactionWork<T> work) {
                    try {
                        final T value = work.run();
                        final AuthoringTransactionReceipt receipt = new AuthoringTransactionReceipt(
                                "tx-1",
                                options.label(),
                                HistorySnapshot.unavailable(),
                                HistorySnapshot.unavailable(),
                                Optional.of("hist-1"));
                        return AuthoringTransactionResult.committed(value, receipt);
                    } catch (RuntimeException runtime) {
                        throw runtime;
                    } catch (Exception checked) {
                        throw new IllegalStateException(checked);
                    }
                }
            };
            final PluginContext callerContext = FakePluginContext.builder()
                    .disposableScope(scope)
                    .service(AuthoringTransactionService.class, txService)
                    .service(MeshEditService.class, meshEdit)
                    .service(ViewContextMenuRegistry.class, viewContextMenu)
                    .permissions(HIGH_PRIVILEGE_PERMISSIONS.stream()
                            .map(PythonSdkGatewaySessionPermissionTest::perm)
                            .toList())
                    .build();

            // Session has MODEL_READ + MODEL_WRITE, but NOT UI_TOOLBAR_CONTRIBUTE
            final PythonSdkGatewaySession session = new PythonSdkGatewaySession(
                    OWNER_ID,
                    callerContext,
                    Set.of(PermissionIds.TURBOISM_CUBISM_MODEL_READ, PermissionIds.TURBOISM_CUBISM_MODEL_WRITE),
                    handles,
                    dispatcher,
                    null,
                    (cb, ctx, args) -> {},
                    Duration.ofSeconds(3));

            final long meshHandle = handles.register(OWNER_ID, meshEdit, MeshEditService.class.getName());
            final long vcmHandle = handles.register(OWNER_ID, viewContextMenu, ViewContextMenuRegistry.class.getName());

            final int vcmContributeId =
                    dispatcher.registerMethod(ViewContextMenuRegistry.class.getName(), "contributeStateButtons");

            // Batch containing an authorized MeshEditService.addPoints succeeds
            final Map<String, Object> allowedOp = new LinkedHashMap<>();
            allowedOp.put("kind", "ov");
            allowedOp.put("o", MeshEditService.class.getName());
            allowedOp.put("n", "addPoints");
            allowedOp.put("h", meshHandle);
            allowedOp.put("a", List.of());
            final Object okResult = session.handleTransactionBatch("allowed-edit", List.of(allowedOp));
            final Map<?, ?> okWire = (Map<?, ?>) okResult;
            final AuthoringTransactionResult<?> txResult =
                    (AuthoringTransactionResult<?>) handles.resolve(OWNER_ID, ((Number) okWire.get("$h")).longValue());
            assertTrue(txResult.changed());
            assertEquals(List.of("ok:addPoints"), txResult.value().orElseThrow());

            // Batch containing an unauthorized ViewContextMenuRegistry.contributeStateButtons ("ov") must fail
            final Map<String, Object> deniedOvOp = new LinkedHashMap<>();
            deniedOvOp.put("kind", "ov");
            deniedOvOp.put("o", ViewContextMenuRegistry.class.getName());
            deniedOvOp.put("n", "contributeStateButtons");
            deniedOvOp.put("h", vcmHandle);
            deniedOvOp.put("a", List.of());
            assertThrows(
                    CubismPermissionException.class,
                    () -> session.handleTransactionBatch("denied-ov", List.of(deniedOvOp)));

            // Batch containing an unauthorized ViewContextMenuRegistry.contributeStateButtons ("id") must fail
            final Map<String, Object> deniedIdOp = new LinkedHashMap<>();
            deniedIdOp.put("kind", "id");
            deniedIdOp.put("m", vcmContributeId);
            deniedIdOp.put("h", vcmHandle);
            deniedIdOp.put("a", List.of());
            assertThrows(
                    CubismPermissionException.class,
                    () -> session.handleTransactionBatch("denied-id", List.of(deniedIdOp)));
        } finally {
            scope.close();
        }
    }

    @Test
    void handleTransactionBatchExecutesAutoCloseableCloseFallbackUnderCapabilityScope() throws Exception {
        final DisposableScope scope = new DisposableScope();
        try {
            final RecordingDispatchTable dispatcher = new RecordingDispatchTable();
            dispatcher.rejectMember("close");
            final ObjectHandleRegistry handles = new ObjectHandleRegistry();
            handles.openBucket(OWNER_ID, scope);

            final AuthoringTransactionService txService = new AuthoringTransactionService() {
                @Override
                public <T> AuthoringTransactionResult<T> execute(
                        final AuthoringTransactionOptions options, final AuthoringTransactionWork<T> work) {
                    try {
                        final T value = work.run();
                        final AuthoringTransactionReceipt receipt = new AuthoringTransactionReceipt(
                                "tx-close-1",
                                options.label(),
                                HistorySnapshot.unavailable(),
                                HistorySnapshot.unavailable(),
                                Optional.of("hist-close-1"));
                        return AuthoringTransactionResult.committed(value, receipt);
                    } catch (RuntimeException runtime) {
                        throw runtime;
                    } catch (Exception checked) {
                        throw new IllegalStateException(checked);
                    }
                }
            };
            final PluginContext callerContext = FakePluginContext.builder()
                    .disposableScope(scope)
                    .service(AuthoringTransactionService.class, txService)
                    .permissions(HIGH_PRIVILEGE_PERMISSIONS.stream()
                            .map(PythonSdkGatewaySessionPermissionTest::perm)
                            .toList())
                    .build();

            final PythonSdkGatewaySession session = new PythonSdkGatewaySession(
                    OWNER_ID,
                    callerContext,
                    Set.of(PermissionIds.TURBOISM_CUBISM_MODEL_READ, PermissionIds.TURBOISM_CUBISM_MODEL_WRITE),
                    handles,
                    dispatcher,
                    null,
                    (cb, ctx, args) -> {},
                    Duration.ofSeconds(3));

            final AtomicInteger closeCalls = new AtomicInteger();
            final java.util.concurrent.atomic.AtomicReference<HandleCapabilityScope> observedScope =
                    new java.util.concurrent.atomic.AtomicReference<>();
            final Part closeablePart = (Part) Proxy.newProxyInstance(
                    Part.class.getClassLoader(),
                    new Class<?>[] {Part.class, AutoCloseable.class},
                    (proxy, method, args) -> {
                        if ("close".equals(method.getName()) && (args == null || args.length == 0)) {
                            closeCalls.incrementAndGet();
                            final Map<?, ?> childWire = (Map<?, ?>) session.toWire(stubService(Part.class));
                            final long childId = ((Number) childWire.get("$h")).longValue();
                            observedScope.set(handles.capabilityScopeOf(OWNER_ID, childId));
                            return null;
                        }
                        return null;
                    });
            final long closeableHandle = handles.register(OWNER_ID, closeablePart, Part.class.getName());

            final Map<String, Object> closeOp = new LinkedHashMap<>();
            closeOp.put("kind", "ov");
            closeOp.put("o", Part.class.getName());
            closeOp.put("n", "close");
            closeOp.put("h", closeableHandle);
            closeOp.put("a", List.of());

            final Object wireResult = session.handleTransactionBatch("batch-close", List.of(closeOp));
            final Map<?, ?> wireMap = (Map<?, ?>) wireResult;
            final AuthoringTransactionResult<?> txResult =
                    (AuthoringTransactionResult<?>) handles.resolve(OWNER_ID, ((Number) wireMap.get("$h")).longValue());
            assertTrue(txResult.changed());
            final List<?> batchValues = (List<?>) txResult.value().orElseThrow();
            assertEquals(1, batchValues.size());
            assertNull(batchValues.get(0));
            assertEquals(1, closeCalls.get(), "AutoCloseable.close() fallback must execute once");
            assertNotNull(observedScope.get(), "close() must execute under the authorized capability scope");
            assertEquals(
                    Set.of(PermissionIds.TURBOISM_CUBISM_MODEL_WRITE),
                    observedScope.get().requiredAllPermissions());
            assertEquals(0, dispatcher.invocations.size(), "Fallback close must not invoke generated dispatcher");

            // Non-zero-argument close() must still be rejected when absent from the overload table
            final Map<String, Object> badArityCloseOp = new LinkedHashMap<>();
            badArityCloseOp.put("kind", "ov");
            badArityCloseOp.put("o", Part.class.getName());
            badArityCloseOp.put("n", "close");
            badArityCloseOp.put("h", closeableHandle);
            badArityCloseOp.put("a", List.of("unexpected-arg"));
            assertThrows(
                    IllegalArgumentException.class,
                    () -> session.handleTransactionBatch("batch-close-bad-arity", List.of(badArityCloseOp)));
            assertEquals(1, closeCalls.get(), "Rejected bad-arity close must not invoke close()");
        } finally {
            scope.close();
        }
    }

    @Test
    void narrowedSessionWithDeclaredPermissionsAllowsAuthorizedServiceCalls() throws Exception {
        final DisposableScope scope = new DisposableScope();
        try {
            final RecordingDispatchTable dispatcher = new RecordingDispatchTable();
            final ObjectHandleRegistry handles = new ObjectHandleRegistry();
            handles.openBucket(OWNER_ID, scope);

            final MeshEditService meshEdit = stubService(MeshEditService.class);
            final ArtMeshMirrorService artMeshMirror = stubService(ArtMeshMirrorService.class);
            final PhysicsEditorService physicsEditor = stubService(PhysicsEditorService.class);
            final ViewContextMenuRegistry viewContextMenu = stubService(ViewContextMenuRegistry.class);
            final MeshEditContributionSurface contributionSurface = stubService(MeshEditContributionSurface.class);
            final UserFileAccessService userFiles = stubService(UserFileAccessService.class);
            final PluginConfigRegistry configRegistry = stubService(PluginConfigRegistry.class);

            final PluginContext callerContext = highPrivilegeContext(
                    scope,
                    meshEdit,
                    artMeshMirror,
                    physicsEditor,
                    viewContextMenu,
                    contributionSurface,
                    userFiles,
                    configRegistry);

            final PythonSdkGatewaySession session = new PythonSdkGatewaySession(
                    OWNER_ID,
                    callerContext,
                    Set.copyOf(HIGH_PRIVILEGE_PERMISSIONS),
                    handles,
                    dispatcher,
                    null,
                    (cb, ctx, args) -> {},
                    Duration.ofSeconds(3));

            final long meshHandle = handles.register(OWNER_ID, meshEdit, MeshEditService.class.getName());
            final long mirrorHandle = handles.register(OWNER_ID, artMeshMirror, ArtMeshMirrorService.class.getName());
            final long physicsHandle = handles.register(OWNER_ID, physicsEditor, PhysicsEditorService.class.getName());
            final long vcmHandle = handles.register(OWNER_ID, viewContextMenu, ViewContextMenuRegistry.class.getName());
            final long contribHandle =
                    handles.register(OWNER_ID, contributionSurface, MeshEditContributionSurface.class.getName());
            final long userFilesHandle = handles.register(OWNER_ID, userFiles, UserFileAccessService.class.getName());
            final long configHandle = handles.register(OWNER_ID, configRegistry, PluginConfigRegistry.class.getName());

            assertEquals(
                    "ok:addPoints",
                    session.handleOverload(MeshEditService.class.getName(), "addPoints", meshHandle, List.of()));
            assertEquals(
                    "ok:participate",
                    session.handleOverload(
                            ArtMeshMirrorService.class.getName(), "participate", mirrorHandle, List.of()));
            assertEquals(
                    "ok:contribute",
                    session.handleOverload(
                            PhysicsEditorService.class.getName(), "contribute", physicsHandle, List.of()));
            assertEquals(
                    "ok:contributeStateButtons",
                    session.handleOverload(
                            ViewContextMenuRegistry.class.getName(), "contributeStateButtons", vcmHandle, List.of()));
            assertEquals(
                    "ok:contributeMirrorAxisAngleControl",
                    session.handleOverload(
                            MeshEditContributionSurface.class.getName(),
                            "contributeMirrorAxisAngleControl",
                            contribHandle,
                            List.of()));
            assertEquals(
                    "ok:readUtf8",
                    session.handleOverload(
                            UserFileAccessService.class.getName(), "readUtf8", userFilesHandle, List.of()));
            assertEquals(
                    "ok:readString",
                    session.handleOverload(
                            PluginConfigRegistry.class.getName(), "readString", configHandle, List.of("a.json", "k")));
        } finally {
            scope.close();
        }
    }

    @Test
    void toWireEncodesUnavailableSentinelsAsTypedHandlesAndRegularEnumsAsEnumFrames() throws Exception {
        final DisposableScope scope = new DisposableScope();
        try {
            final ObjectHandleRegistry handles = new ObjectHandleRegistry();
            handles.openBucket(OWNER_ID, scope);

            final PluginContext callerContext = FakePluginContext.builder()
                    .disposableScope(scope)
                    .permissions(HIGH_PRIVILEGE_PERMISSIONS.stream()
                            .map(PythonSdkGatewaySessionPermissionTest::perm)
                            .toList())
                    .build();

            final PythonSdkGatewaySession session = new PythonSdkGatewaySession(
                    OWNER_ID,
                    callerContext,
                    Set.of(PermissionIds.TURBOISM_CUBISM_MODEL_READ),
                    handles,
                    GeneratedSdkDispatcher.INSTANCE,
                    null,
                    (cb, ctx, args) -> {},
                    Duration.ofSeconds(3));

            // Unavailable service sentinels serialize as typed $h object handles bound to their service interface
            final Object actionWire = session.toWire(ActionCatalogService.unavailable());
            assertTrue(actionWire instanceof Map<?, ?>, "Expected wire map for unavailable sentinel");
            final Map<?, ?> actionMap = (Map<?, ?>) actionWire;
            assertTrue(actionMap.containsKey("$h"), "Unavailable sentinel must serialize as a $h handle");
            assertFalse(actionMap.containsKey("$e"), "Unavailable sentinel must not serialize as an $e enum");
            assertEquals(ActionCatalogService.class.getName(), actionMap.get("$t"));

            final long actionHandleId = ((Number) actionMap.get("$h")).longValue();
            assertEquals(
                    Boolean.FALSE,
                    session.handleOverload(
                            ActionCatalogService.class.getName(), "isAvailable", actionHandleId, List.of()));

            final Object userFilesWire = session.toWire(UserFileAccessService.unavailable());
            final Map<?, ?> userFilesMap = (Map<?, ?>) userFilesWire;
            assertEquals(UserFileAccessService.class.getName(), userFilesMap.get("$t"));
            final long userFilesHandleId = ((Number) userFilesMap.get("$h")).longValue();
            assertEquals(
                    Boolean.FALSE,
                    session.handleOverload(
                            UserFileAccessService.class.getName(), "isAvailable", userFilesHandleId, List.of()));
            assertThrows(
                    CubismPermissionException.class,
                    () -> session.handleOverload(
                            UserFileAccessService.class.getName(), "readUtf8", userFilesHandleId, List.of()));

            // Regular SDK enums continue to serialize as $e frames
            final Object enumWire = session.toWire(PluginService.MESH_EDIT);
            assertEquals(Map.of("$e", PluginService.class.getName(), "v", PluginService.MESH_EDIT.name()), enumWire);
        } finally {
            scope.close();
        }
    }

    @Test
    void cubismReadOnlyDispatchMetadataPermitsReadOnlyAndFailsClosedForWritesAndInvalidMethodIds() throws Exception {
        final DisposableScope scope = new DisposableScope();
        try {
            final RecordingDispatchTable dispatcher = new RecordingDispatchTable();
            final ObjectHandleRegistry handles = new ObjectHandleRegistry();
            handles.openBucket(OWNER_ID, scope);

            final PluginContext callerContext = FakePluginContext.builder()
                    .disposableScope(scope)
                    .permissions(HIGH_PRIVILEGE_PERMISSIONS.stream()
                            .map(PythonSdkGatewaySessionPermissionTest::perm)
                            .toList())
                    .build();

            final PythonSdkGatewaySession readOnlySession = new PythonSdkGatewaySession(
                    OWNER_ID,
                    callerContext,
                    Set.of(PermissionIds.TURBOISM_CUBISM_MODEL_READ),
                    handles,
                    dispatcher,
                    null,
                    (cb, ctx, args) -> {},
                    Duration.ofSeconds(3));

            final CubismModel model = stubService(CubismModel.class);
            final Part part = stubService(Part.class);
            final long modelHandle = handles.register(OWNER_ID, model, CubismModel.class.getName());
            final long partHandle = handles.register(OWNER_ID, part, Part.class.getName());

            final int editLevelId = dispatcher.registerMethod(CubismModel.class.getName(), "editLevel", true);
            final int setNameId = dispatcher.registerMethod(CubismModel.class.getName(), "setName", false);
            final int editColorId = dispatcher.registerMethod(Part.class.getName(), "editColor", true);
            final int setVisibleId = dispatcher.registerMethod(Part.class.getName(), "setVisible", false);

            // Read-only dispatch entries succeed via both handleInvoke and handleOverload with MODEL_READ alone
            assertEquals("ok:editLevel", readOnlySession.handleInvoke(editLevelId, modelHandle, List.of()));
            assertEquals(
                    "ok:editColor",
                    readOnlySession.handleOverload(Part.class.getName(), "editColor", partHandle, List.of()));

            // Mutating dispatch entries fail closed without MODEL_WRITE via both handleInvoke and handleOverload
            assertThrows(
                    CubismPermissionException.class,
                    () -> readOnlySession.handleInvoke(setNameId, modelHandle, List.of("next")));
            assertThrows(
                    CubismPermissionException.class,
                    () -> readOnlySession.handleOverload(
                            Part.class.getName(), "setVisible", partHandle, List.of(Boolean.TRUE)));

            // Negative, out-of-bounds, and unmapped methodIds fail closed to require MODEL_WRITE
            assertThrows(
                    CubismPermissionException.class, () -> readOnlySession.handleInvoke(-1, modelHandle, List.of()));
            assertThrows(
                    CubismPermissionException.class,
                    () -> readOnlySession.handleInvoke(99_999, modelHandle, List.of()));
            assertThrows(
                    CubismPermissionException.class,
                    () -> readOnlySession.handleOverload(
                            CubismModel.class.getName(), "unmappedMethod", modelHandle, List.of()));

            // Object methods (equals, hashCode, toString) remain permitted with MODEL_READ alone
            assertEquals(
                    "ok:toString",
                    readOnlySession.handleOverload(CubismModel.class.getName(), "toString", modelHandle, List.of()));
            assertEquals(
                    "ok:hashCode",
                    readOnlySession.handleOverload(CubismModel.class.getName(), "hashCode", modelHandle, List.of()));
            assertEquals(
                    "ok:equals",
                    readOnlySession.handleOverload(
                            CubismModel.class.getName(), "equals", modelHandle, List.of("other")));

            // Fail-closed check on setVisibleId
            assertFalse(dispatcher.isReadOnly(setVisibleId));
            assertTrue(dispatcher.isReadOnly(editColorId));
        } finally {
            scope.close();
        }
    }

    @Test
    void everyUiHostCapabilityServiceMethodHasExactPermissionEnforcementAndCompleteness() throws Exception {
        final Set<String> expectedUnprivileged =
                Set.of("canvasOverlayCapabilities", "currentColorMode", "hostLocale", "onUiHostReady", "themeTokens");
        final Map<String, String> expectedPrivileged = Map.ofEntries(
                Map.entry("contextSource", PermissionIds.TURBOISM_UI_CONTEXT_SOURCE_READ),
                Map.entry("viewport", PermissionIds.TURBOISM_UI_VIEWPORT_READ),
                Map.entry("requestFile", PermissionIds.TURBOISM_UI_FILE_CHOOSER_REQUEST),
                Map.entry("createNewAnimationProject", PermissionIds.TURBOISM_CUBISM_MODEL_WRITE),
                Map.entry("contributeSettings", PermissionIds.TURBOISM_UI_SETTINGS_CONTRIBUTE),
                Map.entry("notifyStatus", PermissionIds.TURBOISM_UI_STATUS_NOTIFY),
                Map.entry("notifyCanvasHint", PermissionIds.TURBOISM_UI_CANVAS_HINT),
                Map.entry("notifyDismissibleCanvasHint", PermissionIds.TURBOISM_UI_CANVAS_HINT),
                Map.entry("showCanvasHintWhile", PermissionIds.TURBOISM_UI_CANVAS_HINT),
                Map.entry("contributeOverlay", PermissionIds.TURBOISM_UI_OVERLAY_CONTRIBUTE),
                Map.entry("openCanvasOverlay", PermissionIds.TURBOISM_UI_OVERLAY_CONTRIBUTE),
                Map.entry("contributeBoundingBoxOverlayButton", PermissionIds.TURBOISM_UI_OVERLAY_CONTRIBUTE),
                Map.entry("openDialog", PermissionIds.TURBOISM_UI_DIALOG_CONTRIBUTE),
                Map.entry("confirmDialog", PermissionIds.TURBOISM_UI_DIALOG_CONTRIBUTE),
                Map.entry("choose", PermissionIds.TURBOISM_UI_DIALOG_CONTRIBUTE),
                Map.entry("openChoiceDialog", PermissionIds.TURBOISM_UI_DIALOG_CONTRIBUTE),
                Map.entry("openFormDialog", PermissionIds.TURBOISM_UI_DIALOG_CONTRIBUTE),
                Map.entry("openSelectionTableDialog", PermissionIds.TURBOISM_UI_DIALOG_CONTRIBUTE),
                Map.entry("openColorPicker", PermissionIds.TURBOISM_UI_DIALOG_CONTRIBUTE),
                Map.entry("openDirectory", PermissionIds.TURBOISM_UI_DIALOG_CONTRIBUTE),
                Map.entry("openProgressDialog", PermissionIds.TURBOISM_UI_DIALOG_CONTRIBUTE),
                Map.entry("openCardWindow", PermissionIds.TURBOISM_UI_DIALOG_CONTRIBUTE),
                Map.entry("contributeEmbeddedPanel", PermissionIds.TURBOISM_UI_PANEL_CONTRIBUTE),
                Map.entry("contributeRecentProjectBoard", PermissionIds.TURBOISM_UI_PANEL_CONTRIBUTE),
                Map.entry("contributeCollapsibleSection", PermissionIds.TURBOISM_UI_PANEL_CONTRIBUTE),
                Map.entry("activateEmbeddedPanel", PermissionIds.TURBOISM_UI_PANEL_CONTRIBUTE),
                Map.entry("activateEmbeddedPanelFloating", PermissionIds.TURBOISM_UI_PANEL_CONTRIBUTE),
                Map.entry("listPaletteTabs", PermissionIds.TURBOISM_UI_PANEL_CONTRIBUTE),
                Map.entry("openPaletteFlyout", PermissionIds.TURBOISM_UI_PANEL_CONTRIBUTE),
                Map.entry("contributeContextMenu", PermissionIds.TURBOISM_UI_CONTEXT_MENU_CONTRIBUTE),
                Map.entry("contributeMainToolbar", PermissionIds.TURBOISM_UI_TOOLBAR_MAIN_CONTRIBUTE),
                Map.entry("contributeHorizontalToolbar", PermissionIds.TURBOISM_UI_TOOLBAR_MAIN_CONTRIBUTE),
                Map.entry("contributeHorizontalPanel", PermissionIds.TURBOISM_UI_TOOLBAR_MAIN_CONTRIBUTE),
                Map.entry("contributeVerticalToolbar", PermissionIds.TURBOISM_UI_TOOLBAR_MAIN_CONTRIBUTE),
                Map.entry("contributePaletteToolbar", PermissionIds.TURBOISM_UI_TOOLBAR_PALETTE_CONTRIBUTE),
                Map.entry("contributePaletteFilter", PermissionIds.TURBOISM_UI_TOOLBAR_PALETTE_CONTRIBUTE));

        // Reflect over every public non-static method on UiHostCapabilityService (excluding isAvailable)
        final Set<String> reflectedMethods = new TreeSet<>();
        for (final Method method : UiHostCapabilityService.class.getMethods()) {
            if (method.getDeclaringClass() == Object.class || Modifier.isStatic(method.getModifiers())) {
                continue;
            }
            if ("isAvailable".equals(method.getName())) {
                continue;
            }
            reflectedMethods.add(method.getName());
        }

        final Set<String> classifiedMethods = new TreeSet<>();
        classifiedMethods.addAll(expectedUnprivileged);
        classifiedMethods.addAll(expectedPrivileged.keySet());
        assertEquals(
                reflectedMethods,
                classifiedMethods,
                "Every non-probe public instance method on UiHostCapabilityService must be classified");

        final Set<String> allUiHostPermissions = Set.copyOf(expectedPrivileged.values());

        final DisposableScope scope = new DisposableScope();
        try {
            final UiHostCapabilityService uiHost = stubService(UiHostCapabilityService.class);
            final PluginContext callerContext = FakePluginContext.builder()
                    .disposableScope(scope)
                    .service(UiHostCapabilityService.class, uiHost)
                    .permissions(allUiHostPermissions.stream()
                            .map(PythonSdkGatewaySessionPermissionTest::perm)
                            .toList())
                    .build();

            // 1. Unprivileged narrowed session resolves UiHostCapabilityService, allows isAvailable,
            // currentColorMode, and hostLocale, and blocks all privileged methods.
            final RecordingDispatchTable unprivilegedDispatcher = new RecordingDispatchTable();
            final ObjectHandleRegistry unprivilegedHandles = new ObjectHandleRegistry();
            unprivilegedHandles.openBucket(OWNER_ID, scope);
            final PythonSdkGatewaySession unprivilegedSession = new PythonSdkGatewaySession(
                    OWNER_ID,
                    callerContext,
                    Set.of(),
                    unprivilegedHandles,
                    unprivilegedDispatcher,
                    null,
                    (cb, ctx, args) -> {},
                    Duration.ofSeconds(3));

            final PluginContext unprivilegedNarrowed =
                    (PluginContext) unprivilegedHandles.resolve(OWNER_ID, unprivilegedSession.rootContextHandleId());
            assertTrue(
                    unprivilegedNarrowed
                            .services()
                            .find(UiHostCapabilityService.class)
                            .isPresent(),
                    "Unprivileged narrowed session must resolve UiHostCapabilityService for unprivileged reads");
            assertTrue(unprivilegedNarrowed.services().installed().contains(PluginService.UI_HOST));

            final long unprivilegedHandle =
                    unprivilegedHandles.register(OWNER_ID, uiHost, UiHostCapabilityService.class.getName());
            assertEquals(
                    "ok:isAvailable",
                    unprivilegedSession.handleOverload(
                            UiHostCapabilityService.class.getName(), "isAvailable", unprivilegedHandle, List.of()));
            for (final String methodName : expectedUnprivileged) {
                assertEquals(
                        "ok:" + methodName,
                        unprivilegedSession.handleOverload(
                                UiHostCapabilityService.class.getName(), methodName, unprivilegedHandle, List.of()),
                        "Unprivileged method must succeed without permissions: " + methodName);
            }
            for (final String methodName : expectedPrivileged.keySet()) {
                assertThrows(
                        CubismPermissionException.class,
                        () -> unprivilegedSession.handleOverload(
                                UiHostCapabilityService.class.getName(), methodName, unprivilegedHandle, List.of()),
                        "Privileged method must be denied without permissions: " + methodName);
            }

            // 2. For every privileged method, verify that holding all permissions EXCEPT the required one
            // fails closed, and holding ONLY the required permission succeeds.
            for (final Map.Entry<String, String> entry : expectedPrivileged.entrySet()) {
                final String methodName = entry.getKey();
                final String requiredPermission = entry.getValue();

                final Set<String> withoutRequired = new LinkedHashSet<>(allUiHostPermissions);
                withoutRequired.remove(requiredPermission);

                final RecordingDispatchTable deniedDispatcher = new RecordingDispatchTable();
                final ObjectHandleRegistry deniedHandles = new ObjectHandleRegistry();
                deniedHandles.openBucket(OWNER_ID, scope);
                final PythonSdkGatewaySession deniedSession = new PythonSdkGatewaySession(
                        OWNER_ID,
                        callerContext,
                        withoutRequired,
                        deniedHandles,
                        deniedDispatcher,
                        null,
                        (cb, ctx, args) -> {},
                        Duration.ofSeconds(3));
                final long deniedHandle =
                        deniedHandles.register(OWNER_ID, uiHost, UiHostCapabilityService.class.getName());
                assertThrows(
                        CubismPermissionException.class,
                        () -> deniedSession.handleOverload(
                                UiHostCapabilityService.class.getName(), methodName, deniedHandle, List.of()),
                        "Method must fail without " + requiredPermission + ": " + methodName);
                assertEquals(
                        0,
                        deniedDispatcher.invocations.size(),
                        "Denied method must not reach dispatcher: " + methodName);

                final RecordingDispatchTable allowedDispatcher = new RecordingDispatchTable();
                final ObjectHandleRegistry allowedHandles = new ObjectHandleRegistry();
                allowedHandles.openBucket(OWNER_ID, scope);
                final PythonSdkGatewaySession allowedSession = new PythonSdkGatewaySession(
                        OWNER_ID,
                        callerContext,
                        Set.of(requiredPermission),
                        allowedHandles,
                        allowedDispatcher,
                        null,
                        (cb, ctx, args) -> {},
                        Duration.ofSeconds(3));
                final PluginContext allowedNarrowed =
                        (PluginContext) allowedHandles.resolve(OWNER_ID, allowedSession.rootContextHandleId());
                assertTrue(
                        allowedNarrowed
                                .services()
                                .find(UiHostCapabilityService.class)
                                .isPresent(),
                        "Narrowed session with only " + requiredPermission + " must resolve UiHostCapabilityService");
                final long allowedHandle =
                        allowedHandles.register(OWNER_ID, uiHost, UiHostCapabilityService.class.getName());
                assertEquals(
                        "ok:" + methodName,
                        allowedSession.handleOverload(
                                UiHostCapabilityService.class.getName(), methodName, allowedHandle, List.of()),
                        "Method must succeed with " + requiredPermission + ": " + methodName);
            }

            // 3. Unknown / unmapped method on UiHostCapabilityService must still fail closed even when all
            // UI host permissions are granted.
            final RecordingDispatchTable allPermDispatcher = new RecordingDispatchTable();
            final ObjectHandleRegistry allPermHandles = new ObjectHandleRegistry();
            allPermHandles.openBucket(OWNER_ID, scope);
            final PythonSdkGatewaySession allPermSession = new PythonSdkGatewaySession(
                    OWNER_ID,
                    callerContext,
                    allUiHostPermissions,
                    allPermHandles,
                    allPermDispatcher,
                    null,
                    (cb, ctx, args) -> {},
                    Duration.ofSeconds(3));
            final long allPermHandle =
                    allPermHandles.register(OWNER_ID, uiHost, UiHostCapabilityService.class.getName());
            assertThrows(
                    CubismPermissionException.class,
                    () -> allPermSession.handleOverload(
                            UiHostCapabilityService.class.getName(), "unknownUiHostMethod", allPermHandle, List.of()));
            assertEquals(0, allPermDispatcher.invocations.size());
        } finally {
            scope.close();
        }
    }

    @Test
    void propagatedCapabilityScopesAllowReturnedChildHandlesForPanelsUserFilesAndTasks() throws Exception {
        final DisposableScope scope = new DisposableScope();
        try {
            final HostViewPanel hostViewPanel = stubService(HostViewPanel.class);
            final HostViewPanelHandle panelHandleObj = stubService(HostViewPanelHandle.class);
            final UserFileAccessService userFiles = stubService(UserFileAccessService.class);
            final UserFileHandle userFileHandleObj = stubService(UserFileHandle.class);
            final PluginTaskScheduler taskScheduler = stubService(PluginTaskScheduler.class);
            final TaskHandle taskHandleObj = stubService(TaskHandle.class);

            final RecordingDispatchTable dispatcher = new RecordingDispatchTable();
            dispatcher.setReturnValue("attach", panelHandleObj);
            dispatcher.setReturnValue("request", userFileHandleObj);
            dispatcher.setReturnValue("submit", taskHandleObj);

            final ObjectHandleRegistry handles = new ObjectHandleRegistry();
            handles.openBucket(OWNER_ID, scope);

            final PluginContext callerContext = FakePluginContext.builder()
                    .disposableScope(scope)
                    .userFiles(userFiles)
                    .service(HostViewPanel.class, hostViewPanel)
                    .service(UserFileAccessService.class, userFiles)
                    .service(PluginTaskScheduler.class, taskScheduler)
                    .permissions(HIGH_PRIVILEGE_PERMISSIONS.stream()
                            .map(PythonSdkGatewaySessionPermissionTest::perm)
                            .toList())
                    .build();

            final PythonSdkGatewaySession session = new PythonSdkGatewaySession(
                    OWNER_ID,
                    callerContext,
                    Set.of(
                            PermissionIds.TURBOISM_UI_PANEL_CONTRIBUTE,
                            PermissionIds.TURBOISM_UI_FILE_CHOOSER_REQUEST,
                            PermissionIds.TURBOISM_FILE_READ),
                    handles,
                    dispatcher,
                    null,
                    (cb, ctx, args) -> {},
                    Duration.ofSeconds(3));

            final long panelServiceHandle = handles.register(OWNER_ID, hostViewPanel, HostViewPanel.class.getName());
            final long userFilesHandle = handles.register(OWNER_ID, userFiles, UserFileAccessService.class.getName());
            final long tasksHandle = handles.register(OWNER_ID, taskScheduler, PluginTaskScheduler.class.getName());

            // HostViewPanel.attach -> HostViewPanelHandle.setContent & isVisible
            final Map<?, ?> panelWire = (Map<?, ?>)
                    session.handleOverload(HostViewPanel.class.getName(), "attach", panelServiceHandle, List.of());
            final long panelHandleId = ((Number) panelWire.get("$h")).longValue();
            assertEquals(
                    "ok:setContent",
                    session.handleOverload(
                            HostViewPanelHandle.class.getName(), "setContent", panelHandleId, List.of()));
            assertEquals(
                    "ok:isVisible",
                    session.handleOverload(HostViewPanelHandle.class.getName(), "isVisible", panelHandleId, List.of()));

            // UserFileAccessService.request -> UserFileHandle.displayName & revoke
            final Map<?, ?> fileWire = (Map<?, ?>) session.handleOverload(
                    UserFileAccessService.class.getName(), "request", userFilesHandle, List.of());
            final long fileHandleId = ((Number) fileWire.get("$h")).longValue();
            assertEquals(
                    "ok:displayName",
                    session.handleOverload(UserFileHandle.class.getName(), "displayName", fileHandleId, List.of()));
            assertEquals(
                    "ok:revoke",
                    session.handleOverload(UserFileHandle.class.getName(), "revoke", fileHandleId, List.of()));

            // PluginTaskScheduler.submit -> TaskHandle.progress & completion
            final Map<?, ?> taskWire = (Map<?, ?>)
                    session.handleOverload(PluginTaskScheduler.class.getName(), "submit", tasksHandle, List.of());
            final long taskHandleId = ((Number) taskWire.get("$h")).longValue();
            assertEquals(
                    "ok:progress",
                    session.handleOverload(TaskHandle.class.getName(), "progress", taskHandleId, List.of()));
            assertEquals(
                    "ok:completion",
                    session.handleOverload(TaskHandle.class.getName(), "completion", taskHandleId, List.of()));

            // Unscoped (forged / directly registered) HostViewPanelHandle without propagated scope must fail closed
            final long unscopedPanelHandleId =
                    handles.register(OWNER_ID, panelHandleObj, HostViewPanelHandle.class.getName());
            assertThrows(
                    CubismPermissionException.class,
                    () -> session.handleOverload(
                            HostViewPanelHandle.class.getName(), "setContent", unscopedPanelHandleId, List.of()));
        } finally {
            scope.close();
        }
    }

    @Test
    void directlyConstructedPluginConfigStoreAndValueObjectsEnforceExplicitPolicies() throws Exception {
        final DisposableScope scope = new DisposableScope();
        try {
            final RecordingDispatchTable dispatcher = new RecordingDispatchTable();
            final ObjectHandleRegistry handles = new ObjectHandleRegistry();
            handles.openBucket(OWNER_ID, scope);

            final PluginContext callerContext = FakePluginContext.builder()
                    .disposableScope(scope)
                    .permissions(HIGH_PRIVILEGE_PERMISSIONS.stream()
                            .map(PythonSdkGatewaySessionPermissionTest::perm)
                            .toList())
                    .build();

            final PluginConfigStore<SampleConfigKey> configStore = new PluginConfigStore<>(
                    SampleConfigKey.class,
                    PluginConfigRegistry.unavailable(),
                    scope,
                    "sample.properties",
                    PluginConfigStore.WritePolicy.DEFERRED,
                    ignored -> {});
            final McpHttpConnection mcpConn = new McpHttpConnection(URI.create("http://127.0.0.1:8080/mcp"), "2025-03");
            final McpStdioLaunch mcpLaunch = new McpStdioLaunch(
                    java.nio.file.Path.of("env").toAbsolutePath().toString(), List.of("python3"));
            final CancellationToken cancelToken = new CancellationToken() {
                @Override
                public boolean isCancellationRequested() {
                    return false;
                }

                @Override
                public void checkCanceled() {}
            };
            final ParameterAppearance paramAppearance = ParameterAppearance.unavailable();
            final DeformerAppearance deformerAppearance = DeformerAppearance.unavailable();

            final long storeHandle = handles.register(OWNER_ID, configStore, PluginConfigStore.class.getName());
            final long mcpConnHandle = handles.register(OWNER_ID, mcpConn, McpHttpConnection.class.getName());
            final long mcpLaunchHandle = handles.register(OWNER_ID, mcpLaunch, McpStdioLaunch.class.getName());
            final long cancelHandle = handles.register(OWNER_ID, cancelToken, CancellationToken.class.getName());
            final long paramAppHandle =
                    handles.register(OWNER_ID, paramAppearance, ParameterAppearance.class.getName());
            final long defAppHandle =
                    handles.register(OWNER_ID, deformerAppearance, DeformerAppearance.class.getName());

            // Read-only config session: get allowed, put and flush denied; value objects and read appearance allowed
            final PythonSdkGatewaySession readOnlySession = new PythonSdkGatewaySession(
                    OWNER_ID,
                    callerContext,
                    Set.of(PermissionIds.TURBOISM_CONFIG_PLUGIN_READ, PermissionIds.TURBOISM_CUBISM_MODEL_READ),
                    handles,
                    dispatcher,
                    null,
                    (cb, ctx, args) -> {},
                    Duration.ofSeconds(3));

            assertEquals(
                    "ok:get",
                    readOnlySession.handleOverload(PluginConfigStore.class.getName(), "get", storeHandle, List.of()));
            assertThrows(
                    CubismPermissionException.class,
                    () -> readOnlySession.handleOverload(
                            PluginConfigStore.class.getName(), "put", storeHandle, List.of()));
            assertThrows(
                    CubismPermissionException.class,
                    () -> readOnlySession.handleOverload(
                            PluginConfigStore.class.getName(), "flush", storeHandle, List.of()));
            assertEquals(
                    "ok:endpoint",
                    readOnlySession.handleOverload(
                            McpHttpConnection.class.getName(), "endpoint", mcpConnHandle, List.of()));
            assertEquals(
                    "ok:command",
                    readOnlySession.handleOverload(
                            McpStdioLaunch.class.getName(), "command", mcpLaunchHandle, List.of()));
            assertEquals(
                    "ok:isCancellationRequested",
                    readOnlySession.handleOverload(
                            CancellationToken.class.getName(), "isCancellationRequested", cancelHandle, List.of()));
            assertEquals(
                    "ok:visible",
                    readOnlySession.handleOverload(
                            ParameterAppearance.class.getName(), "visible", paramAppHandle, List.of()));
            assertEquals(
                    "ok:nativeLabelColor",
                    readOnlySession.handleOverload(
                            DeformerAppearance.class.getName(), "nativeLabelColor", defAppHandle, List.of()));
            assertThrows(
                    CubismPermissionException.class,
                    () -> readOnlySession.handleOverload(
                            DeformerAppearance.class.getName(), "setNativeLabelColor", defAppHandle, List.of("red")));

            // Full config + model write session: PluginConfigStore.put and flush succeed
            final PythonSdkGatewaySession readWriteSession = new PythonSdkGatewaySession(
                    OWNER_ID,
                    callerContext,
                    Set.of(
                            PermissionIds.TURBOISM_CONFIG_PLUGIN_READ,
                            PermissionIds.TURBOISM_CONFIG_PLUGIN_WRITE,
                            PermissionIds.TURBOISM_CUBISM_MODEL_WRITE),
                    handles,
                    dispatcher,
                    null,
                    (cb, ctx, args) -> {},
                    Duration.ofSeconds(3));

            assertEquals(
                    "ok:get",
                    readWriteSession.handleOverload(PluginConfigStore.class.getName(), "get", storeHandle, List.of()));
            assertEquals(
                    "ok:put",
                    readWriteSession.handleOverload(PluginConfigStore.class.getName(), "put", storeHandle, List.of()));
            assertEquals(
                    "ok:flush",
                    readWriteSession.handleOverload(
                            PluginConfigStore.class.getName(), "flush", storeHandle, List.of()));
            assertEquals(
                    "ok:setNativeLabelColor",
                    readWriteSession.handleOverload(
                            DeformerAppearance.class.getName(), "setNativeLabelColor", defAppHandle, List.of("red")));
        } finally {
            scope.close();
        }
    }

    @Test
    void readOnlyPropagationBlocksWritesAndTopLevelServicesNeverInheritPermissiveScope() throws Exception {
        final DisposableScope scope = new DisposableScope();
        try {
            final RecordingDispatchTable dispatcher = new RecordingDispatchTable();
            final ObjectHandleRegistry handles = new ObjectHandleRegistry();
            handles.openBucket(OWNER_ID, scope);

            final MeshEditService meshEdit = stubService(MeshEditService.class);
            final HostViewPanelHandle childHandleObj = stubService(HostViewPanelHandle.class);
            final ViewContextMenuRegistry vcmService = stubService(ViewContextMenuRegistry.class);
            final PluginTaskScheduler taskScheduler = stubService(PluginTaskScheduler.class);

            // Simulate a read-only parent call returning a non-record SDK child handle
            dispatcher.setReturnValue("snapshot", childHandleObj);
            // Simulate an unprivileged service returning a top-level service
            dispatcher.setReturnValue("submit", vcmService);

            final PluginContext callerContext = FakePluginContext.builder()
                    .disposableScope(scope)
                    .service(MeshEditService.class, meshEdit)
                    .service(ViewContextMenuRegistry.class, vcmService)
                    .service(PluginTaskScheduler.class, taskScheduler)
                    .permissions(HIGH_PRIVILEGE_PERMISSIONS.stream()
                            .map(PythonSdkGatewaySessionPermissionTest::perm)
                            .toList())
                    .build();

            final PythonSdkGatewaySession readOnlySession = new PythonSdkGatewaySession(
                    OWNER_ID,
                    callerContext,
                    Set.of(PermissionIds.TURBOISM_CUBISM_MODEL_READ),
                    handles,
                    dispatcher,
                    null,
                    (cb, ctx, args) -> {},
                    Duration.ofSeconds(3));

            final long meshHandle = handles.register(OWNER_ID, meshEdit, MeshEditService.class.getName());
            final Map<?, ?> childWire = (Map<?, ?>)
                    readOnlySession.handleOverload(MeshEditService.class.getName(), "snapshot", meshHandle, List.of());
            final long childHandleId = ((Number) childWire.get("$h")).longValue();

            // Read method allowed under read-only propagated scope, write method denied
            assertEquals(
                    "ok:isVisible",
                    readOnlySession.handleOverload(
                            HostViewPanelHandle.class.getName(), "isVisible", childHandleId, List.of()));
            assertThrows(
                    CubismPermissionException.class,
                    () -> readOnlySession.handleOverload(
                            HostViewPanelHandle.class.getName(), "setContent", childHandleId, List.of()));

            // Top-level service returned from an unprivileged call must NOT inherit permissive scope
            final long tasksHandle = handles.register(OWNER_ID, taskScheduler, PluginTaskScheduler.class.getName());
            final Map<?, ?> returnedTopLevelWire = (Map<?, ?>) readOnlySession.handleOverload(
                    PluginTaskScheduler.class.getName(), "submit", tasksHandle, List.of());
            final long returnedTopLevelId = ((Number) returnedTopLevelWire.get("$h")).longValue();
            assertEquals(null, handles.capabilityScopeOf(OWNER_ID, returnedTopLevelId));
            assertThrows(
                    CubismPermissionException.class,
                    () -> readOnlySession.handleOverload(
                            ViewContextMenuRegistry.class.getName(),
                            "contributeStateButtons",
                            returnedTopLevelId,
                            List.of()));

            // Non-SDK arbitrary Object must still fail closed even if registered with a scope
            final long nonSdkHandle = handles.register(
                    OWNER_ID, new Object(), Object.class.getName(), HandleCapabilityScope.unprivileged());
            assertThrows(
                    CubismPermissionException.class,
                    () -> readOnlySession.handleOverload(
                            Object.class.getName(), "doAnything", nonSdkHandle, List.of()));
        } finally {
            scope.close();
        }
    }

    @Test
    void asyncCompletionStageAndCallbacksPropagateParentCapabilityScope() throws Exception {
        final DisposableScope scope = new DisposableScope();
        try {
            final RecordingDispatchTable dispatcher = new RecordingDispatchTable();
            final ObjectHandleRegistry handles = new ObjectHandleRegistry();
            handles.openBucket(OWNER_ID, scope);

            final HostViewPanel hostViewPanel = stubService(HostViewPanel.class);
            final HostViewPanelHandle asyncPanelHandle = stubService(HostViewPanelHandle.class);
            final java.util.concurrent.CompletableFuture<HostViewPanelHandle> pending =
                    new java.util.concurrent.CompletableFuture<>();
            dispatcher.setReturnValue("attach", pending);

            final java.util.concurrent.atomic.AtomicReference<Object> completedWireValue =
                    new java.util.concurrent.atomic.AtomicReference<>();
            final java.util.concurrent.atomic.AtomicReference<List<Object>> callbackWireArgs =
                    new java.util.concurrent.atomic.AtomicReference<>();

            final PluginContext callerContext = FakePluginContext.builder()
                    .disposableScope(scope)
                    .service(HostViewPanel.class, hostViewPanel)
                    .permissions(HIGH_PRIVILEGE_PERMISSIONS.stream()
                            .map(PythonSdkGatewaySessionPermissionTest::perm)
                            .toList())
                    .build();

            final PythonSdkGatewaySession.CallbackSender sender = new PythonSdkGatewaySession.CallbackSender() {
                @Override
                public void sendAsyncCallback(
                        final int callbackId, final long rootContextHandleId, final List<Object> wireArgs) {
                    callbackWireArgs.set(wireArgs);
                }

                @Override
                public void sendFutureCompleted(
                        final long futureHandleId,
                        final boolean ok,
                        final Object wireValue,
                        final Map<String, Object> wireError) {
                    if (ok) {
                        completedWireValue.set(wireValue);
                    }
                }
            };

            final PythonSdkGatewaySession session = new PythonSdkGatewaySession(
                    OWNER_ID,
                    callerContext,
                    Set.of(PermissionIds.TURBOISM_UI_PANEL_CONTRIBUTE),
                    handles,
                    dispatcher,
                    null,
                    sender,
                    Duration.ofSeconds(3));

            // 1. Async CompletionStage completing on a separate thread propagates parent scope
            final long panelServiceHandle = handles.register(OWNER_ID, hostViewPanel, HostViewPanel.class.getName());
            session.handleOverload(HostViewPanel.class.getName(), "attach", panelServiceHandle, List.of());
            final Thread completer = new Thread(() -> pending.complete(asyncPanelHandle));
            completer.start();
            completer.join(3000L);

            final Map<?, ?> asyncWire = (Map<?, ?>) completedWireValue.get();
            final long asyncHandleId = ((Number) asyncWire.get("$h")).longValue();
            assertEquals(
                    "ok:setContent",
                    session.handleOverload(
                            HostViewPanelHandle.class.getName(), "setContent", asyncHandleId, List.of()));

            // 2. Callback registered during an authorized parent call propagates scope to callback arguments
            final java.util.concurrent.atomic.AtomicReference<java.util.function.Consumer<HostViewPanelHandle>>
                    capturedCallback = new java.util.concurrent.atomic.AtomicReference<>();
            final SdkDispatchTable callbackDispatch = new SdkDispatchTable() {
                @Override
                @SuppressWarnings("unchecked")
                public Object invoke(
                        final int methodId, final Object receiver, final Object[] args, final SdkValueBridge bridge)
                        throws Exception {
                    if (methodId == 1) {
                        capturedCallback.set(bridge.fromWire(args[0], java.util.function.Consumer.class));
                        return null;
                    }
                    return "ok:setContent";
                }

                @Override
                public boolean requiresUiThread(final int methodId) {
                    return false;
                }

                @Override
                public String memberName(final int methodId) {
                    return methodId == 1 ? "attach" : "setContent";
                }

                @Override
                public int resolveMethodId(
                        final String ownerBinaryName,
                        final String memberName,
                        final Object[] args,
                        final SdkValueBridge bridge) {
                    return "attach".equals(memberName) ? 1 : 2;
                }

                @Override
                public Object tryEncodeRecord(final Object value, final SdkValueBridge bridge) {
                    return null;
                }

                @Override
                public Object decodeValueType(
                        final String binaryTypeName, final Object wirePayload, final SdkValueBridge bridge) {
                    return wirePayload;
                }

                @Override
                public Class<?> resolveSdkClass(final String binaryName) {
                    return Object.class;
                }
            };

            final PythonSdkGatewaySession cbSession = new PythonSdkGatewaySession(
                    OWNER_ID,
                    callerContext,
                    Set.of(PermissionIds.TURBOISM_UI_PANEL_CONTRIBUTE),
                    handles,
                    callbackDispatch,
                    null,
                    sender,
                    Duration.ofSeconds(3));
            cbSession.handleOverload(
                    HostViewPanel.class.getName(), "attach", panelServiceHandle, List.of(Map.of("$cb", 42)));
            capturedCallback.get().accept(asyncPanelHandle);
            final Map<?, ?> cbArgWire = (Map<?, ?>) callbackWireArgs.get().get(0);
            final long cbHandleId = ((Number) cbArgWire.get("$h")).longValue();
            assertEquals(
                    "ok:setContent",
                    cbSession.handleOverload(HostViewPanelHandle.class.getName(), "setContent", cbHandleId, List.of()));
        } finally {
            scope.close();
        }
    }

    @Test
    void writeOnlySessionAllowsScopedAdapterCubismSurfacesAndPreservesCubismDomainChecks() throws Exception {
        final DisposableScope scope = new DisposableScope();
        try {
            final HostPanelSurfaceService panelSurfaceService = stubService(HostPanelSurfaceService.class);
            final HostTableSurfaceService tableSurfaceService = stubService(HostTableSurfaceService.class);
            final HostPanelSurface adapterPanelSurface = GatewayAdapterSurfaceTestFixtures.newPanelSurface();
            final HostTableSurface adapterTableSurface = GatewayAdapterSurfaceTestFixtures.newTableSurface();
            final Object internalAdapterObject = GatewayAdapterSurfaceTestFixtures.newInternalAdapterObject();
            final CubismModel cubismModel = stubService(CubismModel.class);

            assertTrue(adapterPanelSurface.getClass().getName().contains(".adapter.cubism"));
            assertTrue(adapterTableSurface.getClass().getName().contains(".adapter.cubism"));
            assertTrue(internalAdapterObject.getClass().getName().contains(".adapter.cubism"));

            final PluginContext callerContext = FakePluginContext.builder()
                    .disposableScope(scope)
                    .service(HostPanelSurfaceService.class, panelSurfaceService)
                    .service(HostTableSurfaceService.class, tableSurfaceService)
                    .permissions(HIGH_PRIVILEGE_PERMISSIONS.stream()
                            .map(PythonSdkGatewaySessionPermissionTest::perm)
                            .toList())
                    .build();

            final ObjectHandleRegistry handles = new ObjectHandleRegistry();
            handles.openBucket(OWNER_ID, scope);

            final java.util.concurrent.atomic.AtomicReference<java.util.function.Consumer<HostPanelSurface>>
                    panelCallback = new java.util.concurrent.atomic.AtomicReference<>();
            final java.util.concurrent.atomic.AtomicReference<java.util.function.Consumer<HostTableSurface>>
                    tableCallback = new java.util.concurrent.atomic.AtomicReference<>();
            final java.util.concurrent.atomic.AtomicReference<List<Object>> callbackWireArgs =
                    new java.util.concurrent.atomic.AtomicReference<>();

            final SdkDispatchTable callbackDispatch = new SdkDispatchTable() {
                @Override
                @SuppressWarnings("unchecked")
                public Object invoke(
                        final int methodId, final Object receiver, final Object[] args, final SdkValueBridge bridge)
                        throws Exception {
                    if (methodId == 1) {
                        panelCallback.set(bridge.fromWire(args[0], java.util.function.Consumer.class));
                        return null;
                    }
                    if (methodId == 2) {
                        tableCallback.set(bridge.fromWire(args[0], java.util.function.Consumer.class));
                        return null;
                    }
                    return "ok:" + memberName(methodId);
                }

                @Override
                public boolean requiresUiThread(final int methodId) {
                    return false;
                }

                @Override
                public String memberName(final int methodId) {
                    return switch (methodId) {
                        case 1 -> "subscribeSurfaces";
                        case 2 -> "subscribeTables";
                        case 3 -> "surfaceId";
                        case 4 -> "attachSectionedContent";
                        case 5 -> "tableId";
                        case 6 -> "applyRowEnabledStates";
                        case 7 -> "setName";
                        default -> "doInternal";
                    };
                }

                @Override
                public int resolveMethodId(
                        final String ownerBinaryName,
                        final String memberName,
                        final Object[] args,
                        final SdkValueBridge bridge) {
                    return switch (memberName) {
                        case "subscribeSurfaces" -> 1;
                        case "subscribeTables" -> 2;
                        case "surfaceId" -> 3;
                        case "attachSectionedContent" -> 4;
                        case "tableId" -> 5;
                        case "applyRowEnabledStates" -> 6;
                        case "setName" -> 7;
                        default -> 8;
                    };
                }

                @Override
                public Object tryEncodeRecord(final Object value, final SdkValueBridge bridge) {
                    return null;
                }

                @Override
                public Object decodeValueType(
                        final String binaryTypeName, final Object wirePayload, final SdkValueBridge bridge) {
                    return wirePayload;
                }

                @Override
                public Class<?> resolveSdkClass(final String binaryName) {
                    return Object.class;
                }
            };

            final PythonSdkGatewaySession writeOnlySession = new PythonSdkGatewaySession(
                    OWNER_ID,
                    callerContext,
                    Set.of(PermissionIds.TURBOISM_CUBISM_MODEL_WRITE),
                    handles,
                    callbackDispatch,
                    null,
                    (cb, ctx, args) -> callbackWireArgs.set(args),
                    Duration.ofSeconds(3));

            final PluginContext narrowed =
                    (PluginContext) handles.resolve(OWNER_ID, writeOnlySession.rootContextHandleId());
            assertTrue(narrowed.services().find(HostPanelSurfaceService.class).isPresent());
            assertTrue(narrowed.services().find(HostTableSurfaceService.class).isPresent());

            final long panelServiceHandle =
                    handles.register(OWNER_ID, panelSurfaceService, HostPanelSurfaceService.class.getName());
            final long tableServiceHandle =
                    handles.register(OWNER_ID, tableSurfaceService, HostTableSurfaceService.class.getName());

            // 1. Scoped HostPanelSurface implemented under .adapter.cubism succeeds in a write-only session
            writeOnlySession.handleOverload(
                    HostPanelSurfaceService.class.getName(),
                    "subscribeSurfaces",
                    panelServiceHandle,
                    List.of(Map.of("$cb", 101)));
            panelCallback.get().accept(adapterPanelSurface);
            final Map<?, ?> panelArgWire = (Map<?, ?>) callbackWireArgs.get().get(0);
            final long scopedPanelHandle = ((Number) panelArgWire.get("$h")).longValue();
            assertEquals(
                    "ok:surfaceId",
                    writeOnlySession.handleOverload(
                            HostPanelSurface.class.getName(), "surfaceId", scopedPanelHandle, List.of()));
            assertEquals(
                    "ok:attachSectionedContent",
                    writeOnlySession.handleOverload(
                            HostPanelSurface.class.getName(), "attachSectionedContent", scopedPanelHandle, List.of()));

            // 2. Scoped HostTableSurface implemented under .adapter.cubism succeeds in a write-only session
            writeOnlySession.handleOverload(
                    HostTableSurfaceService.class.getName(),
                    "subscribeTables",
                    tableServiceHandle,
                    List.of(Map.of("$cb", 102)));
            tableCallback.get().accept(adapterTableSurface);
            final Map<?, ?> tableArgWire = (Map<?, ?>) callbackWireArgs.get().get(0);
            final long scopedTableHandle = ((Number) tableArgWire.get("$h")).longValue();
            assertEquals(
                    "ok:tableId",
                    writeOnlySession.handleOverload(
                            HostTableSurface.class.getName(), "tableId", scopedTableHandle, List.of()));
            assertEquals(
                    "ok:applyRowEnabledStates",
                    writeOnlySession.handleOverload(
                            HostTableSurface.class.getName(), "applyRowEnabledStates", scopedTableHandle, List.of()));

            // 3. Unscoped .adapter.cubism surface handles fail closed
            final long unscopedPanelHandle =
                    handles.register(OWNER_ID, adapterPanelSurface, HostPanelSurface.class.getName());
            final long unscopedTableHandle =
                    handles.register(OWNER_ID, adapterTableSurface, HostTableSurface.class.getName());
            assertThrows(
                    CubismPermissionException.class,
                    () -> writeOnlySession.handleOverload(
                            HostPanelSurface.class.getName(), "surfaceId", unscopedPanelHandle, List.of()));
            assertThrows(
                    CubismPermissionException.class,
                    () -> writeOnlySession.handleOverload(
                            HostTableSurface.class.getName(), "tableId", unscopedTableHandle, List.of()));

            // 4. Internal non-SDK .adapter.cubism objects fail closed even with a capability scope
            final long scopedInternalHandle = handles.register(
                    OWNER_ID,
                    internalAdapterObject,
                    Object.class.getName(),
                    HandleCapabilityScope.full(PermissionIds.TURBOISM_CUBISM_MODEL_WRITE));
            assertThrows(
                    CubismPermissionException.class,
                    () -> writeOnlySession.handleOverload(
                            Object.class.getName(), "doInternal", scopedInternalHandle, List.of()));

            // 5. True dev.turboism.sdk.cubism.* handles preserve enforceCubismDomain regardless of propagated scope
            final long scopedCubismModelHandle = handles.register(
                    OWNER_ID,
                    cubismModel,
                    CubismModel.class.getName(),
                    HandleCapabilityScope.full(PermissionIds.TURBOISM_CUBISM_MODEL_WRITE));
            assertThrows(
                    CubismPermissionException.class,
                    () -> writeOnlySession.handleOverload(
                            CubismModel.class.getName(), "setName", scopedCubismModelHandle, List.of("next")));

            // 6. CubismModel with a read-only propagated scope still allows writes when read + write are granted
            final PythonSdkGatewaySession readWriteSession = new PythonSdkGatewaySession(
                    OWNER_ID,
                    callerContext,
                    Set.of(PermissionIds.TURBOISM_CUBISM_MODEL_READ, PermissionIds.TURBOISM_CUBISM_MODEL_WRITE),
                    handles,
                    callbackDispatch,
                    null,
                    (cb, ctx, args) -> {},
                    Duration.ofSeconds(3));
            final long readScopedCubismModelHandle = handles.register(
                    OWNER_ID,
                    cubismModel,
                    CubismModel.class.getName(),
                    HandleCapabilityScope.readOnly(PermissionIds.TURBOISM_CUBISM_MODEL_READ));
            assertEquals(
                    "ok:setName",
                    readWriteSession.handleOverload(
                            CubismModel.class.getName(), "setName", readScopedCubismModelHandle, List.of("next")));
        } finally {
            scope.close();
        }
    }

    private enum SampleConfigKey {
        ALPHA
    }

    private static PluginContext highPrivilegeContext(
            final DisposableScope scope,
            final MeshEditService meshEdit,
            final ArtMeshMirrorService artMeshMirror,
            final PhysicsEditorService physicsEditor,
            final ViewContextMenuRegistry viewContextMenu,
            final MeshEditContributionSurface contributionSurface,
            final UserFileAccessService userFiles,
            final PluginConfigRegistry configRegistry) {
        return FakePluginContext.builder()
                .disposableScope(scope)
                .userFiles(userFiles)
                .config(configRegistry)
                .service(MeshEditService.class, meshEdit)
                .service(ArtMeshMirrorService.class, artMeshMirror)
                .service(PhysicsEditorService.class, physicsEditor)
                .service(ViewContextMenuRegistry.class, viewContextMenu)
                .service(MeshEditContributionSurface.class, contributionSurface)
                .service(UserFileAccessService.class, userFiles)
                .service(PluginConfigRegistry.class, configRegistry)
                .permissions(HIGH_PRIVILEGE_PERMISSIONS.stream()
                        .map(PythonSdkGatewaySessionPermissionTest::perm)
                        .toList())
                .build();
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

    @SuppressWarnings("unchecked")
    private static <T> T stubService(final Class<T> api) {
        return (T) Proxy.newProxyInstance(api.getClassLoader(), new Class<?>[] {api}, (proxy, method, args) -> {
            if ("isAvailable".equals(method.getName())) {
                return Boolean.TRUE;
            }
            if (method.getReturnType() == boolean.class) {
                return Boolean.FALSE;
            }
            return null;
        });
    }

    private static final class RecordingDispatchTable implements SdkDispatchTable {

        final List<String> invocations = new ArrayList<>();
        private final Map<String, Integer> idsByKey = new LinkedHashMap<>();
        private final Map<Integer, String> ownerById = new LinkedHashMap<>();
        private final Map<Integer, String> memberById = new LinkedHashMap<>();
        private final Map<Integer, Boolean> readOnlyById = new LinkedHashMap<>();
        private final Map<Integer, Boolean> staticById = new LinkedHashMap<>();
        private final Map<String, Object> returnValuesByMember = new LinkedHashMap<>();
        private final Set<String> rejectedMembers = new LinkedHashSet<>();
        private int nextId = 1;

        void setReturnValue(final String member, final Object value) {
            returnValuesByMember.put(member, value);
        }

        void rejectMember(final String member) {
            rejectedMembers.add(member);
        }

        int registerMethod(final String owner, final String member) {
            return registerMethod(owner, member, false, false);
        }

        int registerMethod(final String owner, final String member, final boolean readOnly) {
            return registerMethod(owner, member, readOnly, false);
        }

        int registerStaticMethod(final String owner, final String member, final boolean readOnly) {
            return registerMethod(owner, member, readOnly, true);
        }

        private int registerMethod(
                final String owner, final String member, final boolean readOnly, final boolean staticCall) {
            final String key = owner + "#" + member;
            final int id = idsByKey.computeIfAbsent(key, ignored -> {
                final int assigned = nextId++;
                ownerById.put(assigned, owner);
                memberById.put(assigned, member);
                return assigned;
            });
            readOnlyById.put(id, readOnly);
            staticById.put(id, staticCall);
            return id;
        }

        @Override
        public Object invoke(
                final int methodId, final Object receiver, final Object[] args, final SdkValueBridge bridge) {
            final String member = memberById.getOrDefault(methodId, "");
            invocations.add(member);
            if (returnValuesByMember.containsKey(member)) {
                return returnValuesByMember.get(member);
            }
            return "ok:" + member;
        }

        @Override
        public boolean requiresUiThread(final int methodId) {
            return false;
        }

        @Override
        public boolean isReadOnly(final int methodId) {
            return readOnlyById.getOrDefault(methodId, Boolean.FALSE);
        }

        @Override
        public String memberName(final int methodId) {
            return memberById.getOrDefault(methodId, "");
        }

        @Override
        public String ownerBinaryName(final int methodId) {
            return ownerById.getOrDefault(methodId, "");
        }

        @Override
        public boolean isStaticCall(final int methodId) {
            return staticById.getOrDefault(methodId, Boolean.FALSE);
        }

        @Override
        public int resolveMethodId(
                final String ownerBinaryName,
                final String memberName,
                final Object[] args,
                final SdkValueBridge bridge) {
            if (rejectedMembers.contains(memberName)) {
                return -1;
            }
            final String key = ownerBinaryName + "#" + memberName;
            final Integer existing = idsByKey.get(key);
            if (existing != null) {
                return existing;
            }
            return registerMethod(ownerBinaryName, memberName, false);
        }

        @Override
        public Object tryEncodeRecord(final Object value, final SdkValueBridge bridge) {
            return null;
        }

        @Override
        public Object decodeValueType(
                final String binaryTypeName, final Object wirePayload, final SdkValueBridge bridge) {
            return wirePayload;
        }

        @Override
        public Class<?> resolveSdkClass(final String binaryName) {
            return Object.class;
        }
    }

    @Test
    void editOnlyNarrowedSessionAllowsEditSurfaceAndRejectsModelReadWrite() throws Exception {
        final DisposableScope scope = new DisposableScope();
        try {
            final RecordingDispatchTable dispatcher = new RecordingDispatchTable();
            final ObjectHandleRegistry handles = new ObjectHandleRegistry();
            handles.openBucket(OWNER_ID, scope);

            final CubismFacade facade = stubService(CubismFacade.class);
            final EditSessionService editService = stubService(EditSessionService.class);
            final EditSession editSession = stubService(EditSession.class);
            final ParameterKeyOps paramKeys = stubService(ParameterKeyOps.class);
            final ParameterStructureOps paramStructure = stubService(ParameterStructureOps.class);
            final SelectionOps selectionOps = stubService(SelectionOps.class);
            final PartObjectOps partOps = stubService(PartObjectOps.class);
            final DeformerOps deformerOps = stubService(DeformerOps.class);
            final CubismModel model = stubService(CubismModel.class);

            final PluginContext callerContext = FakePluginContext.builder()
                    .disposableScope(scope)
                    .permissions(List.of(
                            perm(PermissionIds.TURBOISM_CUBISM_EDIT),
                            perm(PermissionIds.TURBOISM_CUBISM_MODEL_READ),
                            perm(PermissionIds.TURBOISM_CUBISM_MODEL_WRITE)))
                    .build();

            final PythonSdkGatewaySession editOnlySession = new PythonSdkGatewaySession(
                    OWNER_ID,
                    callerContext,
                    Set.of(PermissionIds.TURBOISM_CUBISM_EDIT),
                    handles,
                    dispatcher,
                    null,
                    (cb, ctx, args) -> {},
                    Duration.ofSeconds(3));

            final long facadeHandle = handles.register(OWNER_ID, facade, CubismFacade.class.getName());
            final long editServiceHandle = handles.register(OWNER_ID, editService, EditSessionService.class.getName());
            final long editSessionHandle = handles.register(OWNER_ID, editSession, EditSession.class.getName());
            final long paramKeysHandle = handles.register(OWNER_ID, paramKeys, ParameterKeyOps.class.getName());
            final long paramStructureHandle =
                    handles.register(OWNER_ID, paramStructure, ParameterStructureOps.class.getName());
            final long selectionHandle = handles.register(OWNER_ID, selectionOps, SelectionOps.class.getName());
            final long partOpsHandle = handles.register(OWNER_ID, partOps, PartObjectOps.class.getName());
            final long deformerOpsHandle = handles.register(OWNER_ID, deformerOps, DeformerOps.class.getName());
            final long modelHandle = handles.register(OWNER_ID, model, CubismModel.class.getName());

            final int editId = dispatcher.registerMethod(CubismFacade.class.getName(), "edit", true);
            assertEquals("ok:edit", editOnlySession.handleInvoke(editId, facadeHandle, List.of()));
            assertEquals(
                    "ok:isEditApproved",
                    editOnlySession.handleOverload(
                            EditSessionService.class.getName(), "isEditApproved", editServiceHandle, List.of()));
            assertEquals(
                    "ok:open",
                    editOnlySession.handleOverload(
                            EditSessionService.class.getName(), "open", editServiceHandle, List.of()));
            assertEquals(
                    "ok:isOpen",
                    editOnlySession.handleOverload(
                            EditSession.class.getName(), "isOpen", editSessionHandle, List.of()));
            assertEquals(
                    "ok:close",
                    editOnlySession.handleOverload(EditSession.class.getName(), "close", editSessionHandle, List.of()));
            assertEquals(
                    "ok:cancel",
                    editOnlySession.handleOverload(
                            EditSession.class.getName(), "cancel", editSessionHandle, List.of()));
            assertEquals(
                    "ok:setValue",
                    editOnlySession.handleOverload(
                            ParameterKeyOps.class.getName(), "setValue", paramKeysHandle, List.of()));
            assertEquals(
                    "ok:createParameter",
                    editOnlySession.handleOverload(
                            ParameterStructureOps.class.getName(), "createParameter", paramStructureHandle, List.of()));
            assertEquals(
                    "ok:select",
                    editOnlySession.handleOverload(SelectionOps.class.getName(), "select", selectionHandle, List.of()));
            assertEquals(
                    "ok:rename",
                    editOnlySession.handleOverload(PartObjectOps.class.getName(), "rename", partOpsHandle, List.of()));
            assertEquals(
                    "ok:setOpacity",
                    editOnlySession.handleOverload(
                            DeformerOps.class.getName(), "setOpacity", deformerOpsHandle, List.of()));

            // Unrelated model read/write methods must remain denied
            final int activeModelId = dispatcher.registerMethod(CubismFacade.class.getName(), "activeModel", true);
            assertThrows(
                    CubismPermissionException.class,
                    () -> editOnlySession.handleInvoke(activeModelId, facadeHandle, List.of()));
            assertThrows(
                    CubismPermissionException.class,
                    () -> editOnlySession.handleOverload(
                            CubismModel.class.getName(), "parameters", modelHandle, List.of()));

            // Session with model read/write but WITHOUT edit permission must be denied edit surface
            final String noEditOwner = "exec:no-edit";
            handles.openBucket(noEditOwner, scope);
            final PythonSdkGatewaySession noEditSession = new PythonSdkGatewaySession(
                    noEditOwner,
                    callerContext,
                    Set.of(PermissionIds.TURBOISM_CUBISM_MODEL_READ, PermissionIds.TURBOISM_CUBISM_MODEL_WRITE),
                    handles,
                    dispatcher,
                    null,
                    (cb, ctx, args) -> {},
                    Duration.ofSeconds(3));
            final long noEditFacadeHandle = handles.register(noEditOwner, facade, CubismFacade.class.getName());
            final long noEditServiceHandle =
                    handles.register(noEditOwner, editService, EditSessionService.class.getName());
            assertThrows(
                    CubismPermissionException.class,
                    () -> noEditSession.handleInvoke(editId, noEditFacadeHandle, List.of()));
            assertThrows(
                    CubismPermissionException.class,
                    () -> noEditSession.handleOverload(
                            EditSessionService.class.getName(), "open", noEditServiceHandle, List.of()));
        } finally {
            scope.close();
        }
    }

    @Test
    void backupObserveNarrowedSessionAllowsBackupArtifactHandleAndFailsClosedWithoutPermission() throws Exception {
        final DisposableScope scope = new DisposableScope();
        try {
            final RecordingDispatchTable dispatcher = new RecordingDispatchTable();
            final ObjectHandleRegistry handles = new ObjectHandleRegistry();
            handles.openBucket(OWNER_ID, scope);

            final BackupArtifactHandle artifactHandle = stubService(BackupArtifactHandle.class);
            final CubismModel model = stubService(CubismModel.class);

            final PluginContext callerContext = FakePluginContext.builder()
                    .disposableScope(scope)
                    .permissions(List.of(
                            perm(PermissionIds.TURBOISM_CUBISM_BACKUP_OBSERVE),
                            perm(PermissionIds.TURBOISM_CUBISM_MODEL_READ),
                            perm(PermissionIds.TURBOISM_CUBISM_MODEL_WRITE)))
                    .build();

            final PythonSdkGatewaySession backupOnlySession = new PythonSdkGatewaySession(
                    OWNER_ID,
                    callerContext,
                    Set.of(PermissionIds.TURBOISM_CUBISM_BACKUP_OBSERVE),
                    handles,
                    dispatcher,
                    null,
                    (cb, ctx, args) -> {},
                    Duration.ofSeconds(3));

            final long handleId = handles.register(OWNER_ID, artifactHandle, BackupArtifactHandle.class.getName());
            final long modelHandle = handles.register(OWNER_ID, model, CubismModel.class.getName());

            assertEquals(
                    "ok:artifact",
                    backupOnlySession.handleOverload(
                            BackupArtifactHandle.class.getName(), "artifact", handleId, List.of()));
            assertEquals(
                    "ok:lastModifiedMillis",
                    backupOnlySession.handleOverload(
                            BackupArtifactHandle.class.getName(), "lastModifiedMillis", handleId, List.of()));
            assertEquals(
                    "ok:fileName",
                    backupOnlySession.handleOverload(
                            BackupArtifactHandle.class.getName(), "fileName", handleId, List.of()));
            assertEquals(
                    "ok:sizeBytes",
                    backupOnlySession.handleOverload(
                            BackupArtifactHandle.class.getName(), "sizeBytes", handleId, List.of()));
            assertEquals(
                    "ok:temporary",
                    backupOnlySession.handleOverload(
                            BackupArtifactHandle.class.getName(), "temporary", handleId, List.of()));
            assertEquals(
                    "ok:openStream",
                    backupOnlySession.handleOverload(
                            BackupArtifactHandle.class.getName(), "openStream", handleId, List.of()));
            assertEquals(
                    "ok:discard",
                    backupOnlySession.handleOverload(
                            BackupArtifactHandle.class.getName(), "discard", handleId, List.of()));

            // Unrelated model access remains blocked
            assertThrows(
                    CubismPermissionException.class,
                    () -> backupOnlySession.handleOverload(
                            CubismModel.class.getName(), "parameters", modelHandle, List.of()));

            // Without backup.observe permission, all BackupArtifactHandle calls fail closed
            final String noBackupOwner = "exec:no-backup";
            handles.openBucket(noBackupOwner, scope);
            final PythonSdkGatewaySession noBackupSession = new PythonSdkGatewaySession(
                    noBackupOwner,
                    callerContext,
                    Set.of(PermissionIds.TURBOISM_CUBISM_MODEL_READ, PermissionIds.TURBOISM_CUBISM_MODEL_WRITE),
                    handles,
                    dispatcher,
                    null,
                    (cb, ctx, args) -> {},
                    Duration.ofSeconds(3));
            final long noBackupHandleId =
                    handles.register(noBackupOwner, artifactHandle, BackupArtifactHandle.class.getName());
            assertThrows(
                    CubismPermissionException.class,
                    () -> noBackupSession.handleOverload(
                            BackupArtifactHandle.class.getName(), "artifact", noBackupHandleId, List.of()));
            assertThrows(
                    CubismPermissionException.class,
                    () -> noBackupSession.handleOverload(
                            BackupArtifactHandle.class.getName(), "openStream", noBackupHandleId, List.of()));
            assertThrows(
                    CubismPermissionException.class,
                    () -> noBackupSession.handleOverload(
                            BackupArtifactHandle.class.getName(), "discard", noBackupHandleId, List.of()));
        } finally {
            scope.close();
        }
    }

    @Test
    void streamHandleProtocolEnforcesOwnershipBoundsShmAndDeterministicCleanup() throws Exception {
        final DisposableScope scopeA = new DisposableScope();
        final DisposableScope scopeB = new DisposableScope();
        final Path shmDir = Files.createTempDirectory("turboism-stream-shm-test");
        try (SharedMemoryArena arena = SharedMemoryArena.open(shmDir, 64 * 1024)) {
            final RecordingDispatchTable dispatcher = new RecordingDispatchTable();
            final ObjectHandleRegistry handles = new ObjectHandleRegistry();
            handles.openBucket("owner-a", scopeA);
            handles.openBucket("owner-b", scopeB);

            final PluginContext ctxA = FakePluginContext.builder()
                    .disposableScope(scopeA)
                    .permissions(List.of(perm(PermissionIds.TURBOISM_CUBISM_BACKUP_OBSERVE)))
                    .build();
            final PluginContext ctxB = FakePluginContext.builder()
                    .disposableScope(scopeB)
                    .permissions(List.of(perm(PermissionIds.TURBOISM_CUBISM_BACKUP_OBSERVE)))
                    .build();

            final PythonSdkGatewaySession sessionA = new PythonSdkGatewaySession(
                    "owner-a",
                    ctxA,
                    Set.of(PermissionIds.TURBOISM_CUBISM_BACKUP_OBSERVE),
                    handles,
                    dispatcher,
                    arena,
                    (cb, ctx, args) -> {},
                    Duration.ofSeconds(3));
            final PythonSdkGatewaySession sessionB = new PythonSdkGatewaySession(
                    "owner-b",
                    ctxB,
                    Set.of(PermissionIds.TURBOISM_CUBISM_BACKUP_OBSERVE),
                    handles,
                    dispatcher,
                    arena,
                    (cb, ctx, args) -> {},
                    Duration.ofSeconds(3));

            final AtomicBoolean smallClosed = new AtomicBoolean(false);
            final InputStream smallStream = new ByteArrayInputStream("hello-stream".getBytes(StandardCharsets.UTF_8)) {
                @Override
                public void close() {
                    smallClosed.set(true);
                }
            };
            final Object wireObj = sessionA.toWire(smallStream);
            assertTrue(wireObj instanceof Map<?, ?>);
            final Map<?, ?> wireMap = (Map<?, ?>) wireObj;
            assertTrue(wireMap.containsKey("$stream"));
            final long streamId = ((Number) wireMap.get("$stream")).longValue();

            // Cross-owner STREAM_READ and STREAM_CLOSE must be rejected without closing owner-a's stream
            assertThrows(IllegalArgumentException.class, () -> sessionB.handleStreamRead(streamId, 8));
            assertThrows(IllegalArgumentException.class, () -> sessionB.handleStreamClose(streamId));
            assertFalse(smallClosed.get());

            // Bounds validation
            assertThrows(IllegalArgumentException.class, () -> sessionA.handleStreamRead(streamId, 0));
            assertThrows(
                    IllegalArgumentException.class,
                    () -> sessionA.handleStreamRead(streamId, PythonSdkGatewaySession.MAX_STREAM_CHUNK_BYTES + 1));

            // Inline chunk read -> EOF auto-closes stream
            final Object firstChunk = sessionA.handleStreamRead(streamId, 5);
            assertTrue(firstChunk instanceof byte[]);
            assertEquals("hello", new String((byte[]) firstChunk, StandardCharsets.UTF_8));
            assertFalse(smallClosed.get());

            final Object secondChunk = sessionA.handleStreamRead(streamId, 16);
            assertTrue(secondChunk instanceof byte[]);
            assertEquals("-stream", new String((byte[]) secondChunk, StandardCharsets.UTF_8));
            assertTrue(smallClosed.get(), "Short read at EOF must auto-close host stream");

            final Object eofChunk = sessionA.handleStreamRead(streamId, 16);
            assertTrue(eofChunk instanceof byte[] && ((byte[]) eofChunk).length == 0);
            // Idempotent close after EOF
            assertFalse(sessionA.handleStreamClose(streamId));
            // Explicit close then read must fail
            assertThrows(IllegalStateException.class, () -> sessionA.handleStreamRead(streamId, 8));

            // Large chunk (>= 4096) uses SharedMemoryArena slice
            final byte[] largePayload = new byte[SharedMemoryArena.INLINE_ARRAY_THRESHOLD_BYTES + 1024];
            for (int i = 0; i < largePayload.length; i++) {
                largePayload[i] = (byte) (i & 0xFF);
            }
            final AtomicBoolean largeClosed = new AtomicBoolean(false);
            final InputStream largeStream = new ByteArrayInputStream(largePayload) {
                @Override
                public void close() {
                    largeClosed.set(true);
                }
            };
            final long largeId = ((Number) ((Map<?, ?>) sessionA.toWire(largeStream)).get("$stream")).longValue();
            final Object shmChunk = sessionA.handleStreamRead(largeId, largePayload.length);
            assertTrue(shmChunk instanceof Map<?, ?> && ((Map<?, ?>) shmChunk).containsKey("$shm"));
            assertTrue(sessionA.handleStreamClose(largeId));
            assertFalse(sessionA.handleStreamClose(largeId));
            assertTrue(largeClosed.get());

            // Unclosed stream is deterministically closed on DisposableScope.close()
            final AtomicBoolean leakedClosed = new AtomicBoolean(false);
            final InputStream leakedStream = new ByteArrayInputStream(new byte[] {1, 2, 3}) {
                @Override
                public void close() {
                    leakedClosed.set(true);
                }
            };
            sessionA.toWire(leakedStream);
            assertFalse(leakedClosed.get());
            scopeA.close();
            assertTrue(leakedClosed.get(), "Scope disposal must close unclosed host InputStream");
        } finally {
            scopeA.close();
            scopeB.close();
            Files.deleteIfExists(shmDir);
        }
    }

    @Test
    void readOnlyNarrowedSessionRejectsPreviewExpressionUsingGeneratedDispatcher() throws Exception {
        final DisposableScope scope = new DisposableScope();
        try {
            final SdkDispatchTable dispatcher = GeneratedSdkDispatcher.INSTANCE;
            final ObjectHandleRegistry handles = new ObjectHandleRegistry();
            handles.openBucket(OWNER_ID, scope);

            final AtomicInteger previewCalls = new AtomicInteger();
            final NativeExpressionPoseService service = (NativeExpressionPoseService) Proxy.newProxyInstance(
                    NativeExpressionPoseService.class.getClassLoader(),
                    new Class<?>[] {NativeExpressionPoseService.class},
                    (proxy, method, args) -> {
                        if ("previewExpression".equals(method.getName())) {
                            previewCalls.incrementAndGet();
                            return new NativeExpressionPoseService.ViewerWindowState(
                                    true, true, true, true, "/tmp/model.model3.json", (String) args[0], 1, false);
                        }
                        if ("windowState".equals(method.getName())) {
                            return NativeExpressionPoseService.ViewerWindowState.closed(true);
                        }
                        throw new UnsupportedOperationException(method.getName());
                    });

            final PluginContext callerContext = FakePluginContext.builder()
                    .disposableScope(scope)
                    .permissions(HIGH_PRIVILEGE_PERMISSIONS.stream()
                            .map(PythonSdkGatewaySessionPermissionTest::perm)
                            .toList())
                    .build();

            final PythonSdkGatewaySession readOnlySession = new PythonSdkGatewaySession(
                    OWNER_ID,
                    callerContext,
                    Set.of(PermissionIds.TURBOISM_CUBISM_MODEL_READ),
                    handles,
                    dispatcher,
                    null,
                    (cb, ctx, args) -> {},
                    Duration.ofSeconds(3));
            final long serviceHandle = handles.register(OWNER_ID, service, NativeExpressionPoseService.class.getName());

            final int previewMethodId = dispatcher.resolveMethodIdByKey(NativeExpressionPoseService.class.getName()
                    + "#previewExpression:(Ljava/lang/String;)"
                    + "Ldev/turboism/sdk/cubism/expressionpose/NativeExpressionPoseService$ViewerWindowState;:M");
            assertTrue(previewMethodId >= 0, "previewExpression must be present in GeneratedSdkDispatcher");
            assertFalse(
                    dispatcher.isReadOnly(previewMethodId),
                    "NativeExpressionPoseService#previewExpression must be classified as mutating");

            assertThrows(
                    CubismPermissionException.class,
                    () -> readOnlySession.handleOverload(
                            NativeExpressionPoseService.class.getName(),
                            "previewExpression",
                            serviceHandle,
                            List.of("Smile")));
            assertEquals(0, previewCalls.get(), "Blocked previewExpression must not reach the host service");

            final PythonSdkGatewaySession writeSession = new PythonSdkGatewaySession(
                    OWNER_ID,
                    callerContext,
                    Set.of(PermissionIds.TURBOISM_CUBISM_MODEL_READ, PermissionIds.TURBOISM_CUBISM_MODEL_WRITE),
                    handles,
                    dispatcher,
                    null,
                    (cb, ctx, args) -> {},
                    Duration.ofSeconds(3));
            assertNotNull(writeSession.handleOverload(
                    NativeExpressionPoseService.class.getName(), "previewExpression", serviceHandle, List.of("Smile")));
            assertEquals(1, previewCalls.get());
        } finally {
            scope.close();
        }
    }

    @Test
    void handleOverloadExecutesSinglePermissionCheckOnResolvedAndUnresolvedPaths() throws Exception {
        final DisposableScope scope = new DisposableScope();
        try {
            final RecordingDispatchTable dispatcher = new RecordingDispatchTable();
            dispatcher.registerMethod(CubismModel.class.getName(), "id", true);
            dispatcher.registerMethod(MeshEditService.class.getName(), "snapshot", true);
            dispatcher.rejectMember("close");
            dispatcher.rejectMember("missingWriteMethod");

            final ObjectHandleRegistry handles = new ObjectHandleRegistry();
            handles.openBucket(OWNER_ID, scope);

            final MeshEditService meshEdit = stubService(MeshEditService.class);
            final CubismModel model = stubService(CubismModel.class);
            final AtomicBoolean closeCalled = new AtomicBoolean(false);
            final Registration closeableRegistration = () -> closeCalled.set(true);

            final PluginContext callerContext = FakePluginContext.builder()
                    .disposableScope(scope)
                    .service(MeshEditService.class, meshEdit)
                    .permissions(List.of(
                            perm(PermissionIds.TURBOISM_CUBISM_MODEL_READ),
                            perm(PermissionIds.TURBOISM_CUBISM_MODEL_WRITE),
                            perm(PermissionIds.TURBOISM_CUBISM_EDIT)))
                    .build();

            final PythonSdkGatewaySession session = new PythonSdkGatewaySession(
                    OWNER_ID,
                    callerContext,
                    Set.of(PermissionIds.TURBOISM_CUBISM_MODEL_READ),
                    handles,
                    dispatcher,
                    null,
                    (cb, ctx, args) -> {},
                    Duration.ofSeconds(3));
            final AtomicInteger checkCount = new AtomicInteger();
            session.setPermissionCheckObserverForTest(checkCount::incrementAndGet);

            final long modelHandle = handles.register(OWNER_ID, model, CubismModel.class.getName());
            final long meshHandle = handles.register(OWNER_ID, meshEdit, MeshEditService.class.getName());
            final long registrationHandle =
                    handles.register(OWNER_ID, closeableRegistration, Registration.class.getName());

            // 1. methodId >= 0 read-only overload: exactly 1 permission check (no duplicate in handleOverload)
            checkCount.set(0);
            assertEquals("ok:id", session.handleOverload(CubismModel.class.getName(), "id", modelHandle, List.of()));
            assertEquals(1, checkCount.get(), "Resolved Cubism handleOverload must execute exactly 1 permission check");

            // 2. methodId >= 0 ServiceGate overload: exactly 1 permission check
            checkCount.set(0);
            assertEquals(
                    "ok:snapshot",
                    session.handleOverload(MeshEditService.class.getName(), "snapshot", meshHandle, List.of()));
            assertEquals(
                    1, checkCount.get(), "Resolved ServiceGate handleOverload must execute exactly 1 permission check");

            // 3. methodId >= 0 denied write overload: exactly 1 permission check and fails closed
            checkCount.set(0);
            assertThrows(
                    CubismPermissionException.class,
                    () -> session.handleOverload(MeshEditService.class.getName(), "addPoints", meshHandle, List.of()));
            assertEquals(1, checkCount.get(), "Denied resolved handleOverload must execute exactly 1 permission check");

            // 4. methodId < 0 AutoCloseable.close() path: exactly 1 permission check and closes receiver
            checkCount.set(0);
            assertNull(session.handleOverload(Registration.class.getName(), "close", registrationHandle, List.of()));
            assertEquals(
                    1, checkCount.get(), "Unresolved close() handleOverload must execute exactly 1 permission check");
            assertTrue(closeCalled.get(), "AutoCloseable.close() must execute on unresolved close overload");

            // 5. methodId < 0 denied unknown method on narrowed session: exactly 1 permission check before
            // IllegalArgumentException
            checkCount.set(0);
            assertThrows(
                    CubismPermissionException.class,
                    () -> session.handleOverload(
                            CubismModel.class.getName(), "missingWriteMethod", modelHandle, List.of()));
            assertEquals(
                    1, checkCount.get(), "Unresolved denied handleOverload must execute exactly 1 permission check");
        } finally {
            scope.close();
        }
    }

    @Test
    void cachedMetadataPreservesImmutableTypesProxyEquivalenceEnumSubclassesAndFailClosedBounds() {
        final Set<String> noPerms = Set.of();
        final Set<String> readOnly = Set.of(PermissionIds.TURBOISM_CUBISM_MODEL_READ);

        // 1. collectPublicSdkTypes returns cached immutable list
        final MeshEditService meshProxy = stubService(MeshEditService.class);
        final List<Class<?>> first = GatewayPermissionPolicy.collectPublicSdkTypes(meshProxy.getClass());
        final List<Class<?>> second = GatewayPermissionPolicy.collectPublicSdkTypes(meshProxy.getClass());
        assertEquals(List.of(MeshEditService.class), first);
        assertEquals(first, second);
        assertTrue(first == second, "collectPublicSdkTypes must return the same cached immutable list instance");
        assertThrows(UnsupportedOperationException.class, () -> first.add(Object.class));
        assertTrue(GatewayPermissionPolicy.collectPublicSdkTypes(null).isEmpty());

        // 2. Dynamic proxy classes for ServiceGate and Cubism retain identical permission semantics
        final HandleCapabilityScope meshReadScope =
                GatewayPermissionPolicy.checkReceiverPermissions(meshProxy, "snapshot", 0, true, readOnly, true);
        assertNotNull(meshReadScope);
        assertTrue(meshReadScope.readOnly());
        assertThrows(
                CubismPermissionException.class,
                () -> GatewayPermissionPolicy.checkReceiverPermissions(
                        meshProxy, "addPoints", 0, false, readOnly, true));

        // 3. SDK value enum is unprivileged read-only, while top-level service Unavailable sentinel enum is NOT
        final HandleCapabilityScope enumScope = GatewayPermissionPolicy.checkReceiverPermissions(
                dev.turboism.sdk.event.EventPriority.NORMAL, "name", 0, true, noPerms, true);
        assertEquals(HandleCapabilityScope.unprivilegedReadOnly(), enumScope);

        final UserFileAccessService unavailableUserFiles = UserFileAccessService.unavailable();
        assertTrue(unavailableUserFiles instanceof Enum<?>);
        assertThrows(
                CubismPermissionException.class,
                () -> GatewayPermissionPolicy.checkReceiverPermissions(
                        unavailableUserFiles, "readUtf8", 1, true, noPerms, true));
        assertNull(GatewayPermissionPolicy.checkReceiverPermissions(
                unavailableUserFiles, "isAvailable", 0, true, noPerms, true));

        // 4. Non-SDK enum with constant-specific anonymous subclass (getClass().isEnum() == false) fails closed
        final EnumWithBody constantWithBody = EnumWithBody.SPECIAL;
        assertFalse(constantWithBody.getClass().isEnum());
        assertTrue(constantWithBody.getClass().getSuperclass().isEnum());
        assertThrows(
                CubismPermissionException.class,
                () -> GatewayPermissionPolicy.checkReceiverPermissions(
                        constantWithBody, "label", 0, true, noPerms, true));

        // 5. Synthetic unknown memberName flood on narrowed session fails closed without retaining unknown names
        final CubismModel model = stubService(CubismModel.class);
        for (int i = 0; i < 2_000; i++) {
            final String synthetic = "syntheticUnknownMethod_" + i;
            assertThrows(
                    CubismPermissionException.class,
                    () -> GatewayPermissionPolicy.checkReceiverPermissions(
                            meshProxy, synthetic, 0, false, readOnly, true));
            assertThrows(
                    CubismPermissionException.class,
                    () -> GatewayPermissionPolicy.checkReceiverPermissions(model, synthetic, 0, false, readOnly, true));
        }
    }

    @Test
    void narrowedSessionEnforcesEventBusAndCancellableEventCancelPermissions() throws Exception {
        final dev.turboism.core.runtime.RuntimeScheduler scheduler = dev.turboism.testkit.RuntimeTestKit.scheduler();
        final DisposableScope scope = new DisposableScope();
        try {
            final dev.turboism.core.event.RuntimeEventBroker broker =
                    new dev.turboism.core.event.RuntimeEventBroker(scheduler);
            final var hostOwner = broker.admit("host.plugin.event-veto");
            final List<PluginPermission> hostPermissions = List.of(
                    perm(PermissionIds.TURBOISM_EVENT_SUBSCRIBE),
                    perm(PermissionIds.TURBOISM_EVENT_PUBLISH),
                    perm(PermissionIds.TURBOISM_CUBISM_PROJECT_INTERCEPT),
                    perm(PermissionIds.TURBOISM_CUBISM_EDITOR_INTERCEPT),
                    perm(PermissionIds.TURBOISM_CUBISM_BACKUP_INTERCEPT),
                    perm(PermissionIds.TURBOISM_ACTION_INVOCATION_INTERCEPT),
                    perm(PermissionIds.TURBOISM_ACTION_INVOCATION_OBSERVE),
                    perm(PermissionIds.TURBOISM_CONFIG_PLUGIN_WRITE),
                    perm(PermissionIds.TURBOISM_CUBISM_MODEL_INTERCEPT),
                    perm(PermissionIds.TURBOISM_CUBISM_MODEL_WRITE));
            final dev.turboism.core.event.PluginEventBus hostEventBus = new dev.turboism.core.event.PluginEventBus(
                    broker, hostOwner.key(), dev.turboism.permissions.PermissionChecker.from(hostPermissions));
            final PluginContext hostContext = FakePluginContext.builder()
                    .disposableScope(scope)
                    .eventBus(hostEventBus)
                    .permissions(hostPermissions)
                    .build();

            // Parent plugin registers a normal broad subscriber before narrowing.
            final AtomicInteger parentBeforeVetoCount = new AtomicInteger();
            hostEventBus.subscribe(dev.turboism.sdk.event.TurboismEvent.class, event -> {
                if (event instanceof dev.turboism.sdk.cubism.event.ProjectFileLifecycleEvent.BeforeVeto
                        || event instanceof dev.turboism.sdk.cubism.event.EditorExitEvent.BeforeVeto
                        || event instanceof dev.turboism.sdk.cubism.backup.BackupLifecycleEvent.BeforeVeto
                        || event instanceof dev.turboism.sdk.action.ActionInvocationEvent.BeforeVeto) {
                    parentBeforeVetoCount.incrementAndGet();
                }
            });

            // 1. Narrowed session with only TURBOISM_EVENT_SUBSCRIBE
            final PluginContext narrowedContext =
                    GatewayPermissionPolicy.narrowContext(hostContext, Set.of(PermissionIds.TURBOISM_EVENT_SUBSCRIBE));
            final dev.turboism.sdk.event.EventBus narrowedBus = narrowedContext.eventBus();
            assertNotNull(narrowedBus);

            // Direct subscription to any of the 4 BeforeVeto events must be rejected.
            assertThrows(
                    CubismPermissionException.class,
                    () -> narrowedBus.subscribe(
                            dev.turboism.sdk.cubism.event.ProjectFileLifecycleEvent.BeforeVeto.class, e -> {}));
            assertThrows(
                    CubismPermissionException.class,
                    () -> narrowedBus.subscribe(
                            dev.turboism.sdk.cubism.event.EditorExitEvent.BeforeVeto.class, e -> {}));
            assertThrows(
                    CubismPermissionException.class,
                    () -> narrowedBus.subscribe(
                            dev.turboism.sdk.cubism.backup.BackupLifecycleEvent.BeforeVeto.class, e -> {}));
            assertThrows(
                    CubismPermissionException.class,
                    () -> narrowedBus.subscribe(
                            dev.turboism.sdk.action.ActionInvocationEvent.BeforeVeto.class, e -> {}));

            // publish / publishCustom must require TURBOISM_EVENT_PUBLISH.
            assertThrows(
                    CubismPermissionException.class,
                    () -> narrowedBus.publish(new dev.turboism.sdk.event.TurboismEvent() {}));
            assertThrows(CubismPermissionException.class, () -> narrowedBus.publishCustom("custom.evt", Map.of()));

            // subscribeCustom requires TURBOISM_EVENT_SUBSCRIBE (rejected when narrowed to empty permissions).
            final dev.turboism.sdk.event.EventBus noPermBus =
                    GatewayPermissionPolicy.narrowContext(hostContext, Set.of()).eventBus();
            assertThrows(
                    CubismPermissionException.class,
                    () -> noPermBus.subscribeCustom("dev.provider", "custom.evt", e -> {}));

            // Broad root subscription on narrowedBus must filter out unauthorized BeforeVeto events at delivery time,
            // while parent plugin's subscriber continues receiving all 4 (proving parent broker permissions are
            // intact).
            final AtomicInteger narrowedBeforeVetoCount = new AtomicInteger();
            narrowedBus.subscribe(dev.turboism.sdk.event.TurboismEvent.class, event -> {
                if (event instanceof dev.turboism.sdk.event.CancellableEvent cancellable) {
                    narrowedBeforeVetoCount.incrementAndGet();
                    cancellable.cancel("should never be delivered");
                }
            });
            hostOwner.activate();

            final var projectOp = new dev.turboism.sdk.cubism.ProjectFileOperation(
                    dev.turboism.sdk.cubism.ProjectContentKind.MODEL,
                    dev.turboism.sdk.cubism.ProjectFileOperationType.SAVE,
                    Optional.empty(),
                    "ModelA",
                    Optional.empty());
            final var editorSnapshot =
                    new dev.turboism.sdk.cubism.EditorLifecycleSnapshot("test-host", java.time.Instant.EPOCH);
            final var actionInvocation = new dev.turboism.sdk.action.ActionInvocationEvent(
                    "dev.example.p", "act.1", Optional.empty(), false, false);

            assertTrue(broker.publishRuntimeCancellableScoped(
                            dev.turboism.sdk.cubism.event.ProjectFileLifecycleEvent.BeforeVeto.class, () -> {
                                final var cb =
                                        dev.turboism.sdk.cubism.event.ProjectFileLifecycleEvent.BeforeVeto.openCallback(
                                                projectOp);
                                return new dev.turboism.core.event.RuntimeEventBroker.CancellableCallback() {
                                    @Override
                                    public dev.turboism.sdk.event.CancellableEvent event() {
                                        return cb.event();
                                    }

                                    @Override
                                    public void close() {
                                        cb.close();
                                    }
                                };
                            })
                    .isEmpty());
            assertTrue(broker.publishRuntimeCancellableScoped(
                            dev.turboism.sdk.cubism.event.EditorExitEvent.BeforeVeto.class, () -> {
                                final var cb = dev.turboism.sdk.cubism.event.EditorExitEvent.BeforeVeto.openCallback(
                                        editorSnapshot);
                                return new dev.turboism.core.event.RuntimeEventBroker.CancellableCallback() {
                                    @Override
                                    public dev.turboism.sdk.event.CancellableEvent event() {
                                        return cb.event();
                                    }

                                    @Override
                                    public void close() {
                                        cb.close();
                                    }
                                };
                            })
                    .isEmpty());
            assertTrue(broker.publishRuntimeCancellableScoped(
                            dev.turboism.sdk.cubism.backup.BackupLifecycleEvent.BeforeVeto.class, () -> {
                                final var cb =
                                        dev.turboism.sdk.cubism.backup.BackupLifecycleEvent.BeforeVeto.openCallback(
                                                "backupNow");
                                return new dev.turboism.core.event.RuntimeEventBroker.CancellableCallback() {
                                    @Override
                                    public dev.turboism.sdk.event.CancellableEvent event() {
                                        return cb.event();
                                    }

                                    @Override
                                    public void close() {
                                        cb.close();
                                    }
                                };
                            })
                    .isEmpty());
            assertTrue(broker.publishRuntimeCancellableScoped(
                            dev.turboism.sdk.action.ActionInvocationEvent.BeforeVeto.class, () -> {
                                final var cb = dev.turboism.sdk.action.ActionInvocationEvent.BeforeVeto.openCallback(
                                        actionInvocation);
                                return new dev.turboism.core.event.RuntimeEventBroker.CancellableCallback() {
                                    @Override
                                    public dev.turboism.sdk.event.CancellableEvent event() {
                                        return cb.event();
                                    }

                                    @Override
                                    public void close() {
                                        cb.close();
                                    }
                                };
                            })
                    .isEmpty());

            assertEquals(
                    0, narrowedBeforeVetoCount.get(), "Narrowed EventBus must not deliver unauthorized BeforeVeto");
            assertEquals(
                    4,
                    parentBeforeVetoCount.get(),
                    "Parent plugin subscriber must continue receiving all 4 BeforeVeto events");

            // 2. Direct cancel(String) gateway enforcement on event handles
            final RecordingDispatchTable dispatcher = new RecordingDispatchTable();
            final ObjectHandleRegistry handles = new ObjectHandleRegistry();
            handles.openBucket(OWNER_ID, scope);

            final PythonSdkGatewaySession subscribeOnlySession = new PythonSdkGatewaySession(
                    OWNER_ID,
                    hostContext,
                    Set.of(PermissionIds.TURBOISM_EVENT_SUBSCRIBE, PermissionIds.TURBOISM_CUBISM_MODEL_WRITE),
                    handles,
                    dispatcher,
                    null,
                    (cb, ctx, args) -> {},
                    Duration.ofSeconds(3));

            final var projectVetoEvent =
                    new dev.turboism.sdk.cubism.event.ProjectFileLifecycleEvent.BeforeVeto(projectOp);
            final var editorVetoEvent = new dev.turboism.sdk.cubism.event.EditorExitEvent.BeforeVeto(editorSnapshot);
            final var backupVetoEvent = new dev.turboism.sdk.cubism.backup.BackupLifecycleEvent.BeforeVeto("backupNow");
            final var actionVetoEvent = new dev.turboism.sdk.action.ActionInvocationEvent.BeforeVeto(actionInvocation);
            final var configBeforeEvent =
                    new dev.turboism.sdk.config.PluginConfigChangedEvent.Before("dev.p", "cfg.json", Optional.empty());
            final var unmappedCancellable = new dev.turboism.sdk.event.CancellableEvent() {
                @Override
                public void cancel(final String reason) {}

                @Override
                public boolean isCancelled() {
                    return false;
                }

                @Override
                public Optional<String> cancellationReason() {
                    return Optional.empty();
                }
            };

            final long projectHandle = handles.register(
                    OWNER_ID,
                    projectVetoEvent,
                    dev.turboism.sdk.cubism.event.ProjectFileLifecycleEvent.BeforeVeto.class.getName());
            final long editorHandle = handles.register(
                    OWNER_ID,
                    editorVetoEvent,
                    dev.turboism.sdk.cubism.event.EditorExitEvent.BeforeVeto.class.getName());
            final long backupHandle = handles.register(
                    OWNER_ID,
                    backupVetoEvent,
                    dev.turboism.sdk.cubism.backup.BackupLifecycleEvent.BeforeVeto.class.getName());
            final long actionHandle = handles.register(
                    OWNER_ID,
                    actionVetoEvent,
                    dev.turboism.sdk.action.ActionInvocationEvent.BeforeVeto.class.getName());
            final long configHandle = handles.register(
                    OWNER_ID,
                    configBeforeEvent,
                    dev.turboism.sdk.config.PluginConfigChangedEvent.Before.class.getName());
            final long unmappedHandle = handles.register(
                    OWNER_ID, unmappedCancellable, dev.turboism.sdk.event.CancellableEvent.class.getName());

            // Even with MODEL_WRITE + EVENT_SUBSCRIBE, none of the 4 BeforeVeto or PluginConfigChangedEvent.Before
            // or unmapped CancellableEvent may invoke cancel(String).
            assertThrows(
                    CubismPermissionException.class,
                    () -> subscribeOnlySession.handleOverload(
                            dev.turboism.sdk.cubism.event.ProjectFileLifecycleEvent.BeforeVeto.class.getName(),
                            "cancel",
                            projectHandle,
                            List.of("denied")));
            assertThrows(
                    CubismPermissionException.class,
                    () -> subscribeOnlySession.handleOverload(
                            dev.turboism.sdk.cubism.event.EditorExitEvent.BeforeVeto.class.getName(),
                            "cancel",
                            editorHandle,
                            List.of("denied")));
            assertThrows(
                    CubismPermissionException.class,
                    () -> subscribeOnlySession.handleOverload(
                            dev.turboism.sdk.cubism.backup.BackupLifecycleEvent.BeforeVeto.class.getName(),
                            "cancel",
                            backupHandle,
                            List.of("denied")));
            assertThrows(
                    CubismPermissionException.class,
                    () -> subscribeOnlySession.handleOverload(
                            dev.turboism.sdk.action.ActionInvocationEvent.BeforeVeto.class.getName(),
                            "cancel",
                            actionHandle,
                            List.of("denied")));
            assertThrows(
                    CubismPermissionException.class,
                    () -> subscribeOnlySession.handleOverload(
                            dev.turboism.sdk.config.PluginConfigChangedEvent.Before.class.getName(),
                            "cancel",
                            configHandle,
                            List.of("denied")));
            assertThrows(
                    CubismPermissionException.class,
                    () -> subscribeOnlySession.handleOverload(
                            dev.turboism.sdk.event.CancellableEvent.class.getName(),
                            "cancel",
                            unmappedHandle,
                            List.of("denied")));
            assertEquals(0, dispatcher.invocations.size(), "Blocked cancel() calls must never reach dispatcher");

            // Read-only methods on BeforeVeto remain accessible.
            assertEquals(
                    "ok:isCancelled",
                    subscribeOnlySession.handleOverload(
                            dev.turboism.sdk.action.ActionInvocationEvent.BeforeVeto.class.getName(),
                            "isCancelled",
                            actionHandle,
                            List.of()));
            assertEquals(
                    "ok:cancellationReason",
                    subscribeOnlySession.handleOverload(
                            dev.turboism.sdk.action.ActionInvocationEvent.BeforeVeto.class.getName(),
                            "cancellationReason",
                            actionHandle,
                            List.of()));

            // Cubism model Before cancel(String) requires MODEL_INTERCEPT or MODEL_WRITE.
            final var paramBeforeEvent = new dev.turboism.sdk.cubism.event.ParameterValueEvent.Before(
                    stubService(dev.turboism.sdk.cubism.model.Parameter.class), 0.0f, 1.0f);
            final long paramBeforeHandle = handles.register(
                    OWNER_ID,
                    paramBeforeEvent,
                    dev.turboism.sdk.cubism.event.ParameterValueEvent.Before.class.getName());
            final PythonSdkGatewaySession noModelInterceptSession = new PythonSdkGatewaySession(
                    OWNER_ID,
                    hostContext,
                    Set.of(PermissionIds.TURBOISM_EVENT_SUBSCRIBE),
                    handles,
                    dispatcher,
                    null,
                    (cb, ctx, args) -> {},
                    Duration.ofSeconds(3));
            assertThrows(
                    CubismPermissionException.class,
                    () -> noModelInterceptSession.handleOverload(
                            dev.turboism.sdk.cubism.event.ParameterValueEvent.Before.class.getName(),
                            "cancel",
                            paramBeforeHandle,
                            List.of("denied")));

            // Session granted all domain intercept + config write permissions succeeds on all mapped cancel() calls,
            // while unmapped CancellableEvent still fails closed.
            final PythonSdkGatewaySession authorizedSession = new PythonSdkGatewaySession(
                    OWNER_ID,
                    hostContext,
                    Set.of(
                            PermissionIds.TURBOISM_CUBISM_PROJECT_INTERCEPT,
                            PermissionIds.TURBOISM_CUBISM_EDITOR_INTERCEPT,
                            PermissionIds.TURBOISM_CUBISM_BACKUP_INTERCEPT,
                            PermissionIds.TURBOISM_ACTION_INVOCATION_INTERCEPT,
                            PermissionIds.TURBOISM_CONFIG_PLUGIN_WRITE,
                            PermissionIds.TURBOISM_CUBISM_MODEL_INTERCEPT),
                    handles,
                    dispatcher,
                    null,
                    (cb, ctx, args) -> {},
                    Duration.ofSeconds(3));
            assertEquals(
                    "ok:cancel",
                    authorizedSession.handleOverload(
                            dev.turboism.sdk.cubism.event.ProjectFileLifecycleEvent.BeforeVeto.class.getName(),
                            "cancel",
                            projectHandle,
                            List.of("ok")));
            assertEquals(
                    "ok:cancel",
                    authorizedSession.handleOverload(
                            dev.turboism.sdk.cubism.event.EditorExitEvent.BeforeVeto.class.getName(),
                            "cancel",
                            editorHandle,
                            List.of("ok")));
            assertEquals(
                    "ok:cancel",
                    authorizedSession.handleOverload(
                            dev.turboism.sdk.cubism.backup.BackupLifecycleEvent.BeforeVeto.class.getName(),
                            "cancel",
                            backupHandle,
                            List.of("ok")));
            assertEquals(
                    "ok:cancel",
                    authorizedSession.handleOverload(
                            dev.turboism.sdk.action.ActionInvocationEvent.BeforeVeto.class.getName(),
                            "cancel",
                            actionHandle,
                            List.of("ok")));
            assertEquals(
                    "ok:cancel",
                    authorizedSession.handleOverload(
                            dev.turboism.sdk.config.PluginConfigChangedEvent.Before.class.getName(),
                            "cancel",
                            configHandle,
                            List.of("ok")));
            assertEquals(
                    "ok:cancel",
                    authorizedSession.handleOverload(
                            dev.turboism.sdk.cubism.event.ParameterValueEvent.Before.class.getName(),
                            "cancel",
                            paramBeforeHandle,
                            List.of("ok")));
            assertThrows(
                    CubismPermissionException.class,
                    () -> authorizedSession.handleOverload(
                            dev.turboism.sdk.event.CancellableEvent.class.getName(),
                            "cancel",
                            unmappedHandle,
                            List.of("still-denied")));
        } finally {
            scope.close();
            scheduler.shutdown();
        }
    }

    @Test
    void networkOnlyPythonPluginCanAccessExternalAppLinkReadsWithoutCubismModelRead() throws Exception {
        final DisposableScope scope = new DisposableScope();
        try {
            final List<PluginPermission> hostPermissions = List.of(
                    perm(PermissionIds.TURBOISM_CUBISM_MODEL_READ),
                    perm(PermissionIds.TURBOISM_CUBISM_MODEL_WRITE),
                    perm(PermissionIds.TURBOISM_CUBISM_EDIT),
                    perm(PermissionIds.TURBOISM_NETWORK),
                    perm(PermissionIds.TURBOISM_PROCESS),
                    perm(PermissionIds.TURBOISM_FILE_WRITE));
            final dev.turboism.adapter.cubism.CubismFacadeImpl hostFacade =
                    GatewayAdapterSurfaceTestFixtures.newCubismFacade(hostPermissions);
            final PluginContext callerContext = FakePluginContext.builder()
                    .disposableScope(scope)
                    .cubism(hostFacade)
                    .permissions(hostPermissions)
                    .build();

            final ObjectHandleRegistry handles = new ObjectHandleRegistry();
            handles.openBucket(OWNER_ID, scope);

            final PythonSdkGatewaySession session = new PythonSdkGatewaySession(
                    OWNER_ID,
                    callerContext,
                    Set.of(PermissionIds.TURBOISM_NETWORK),
                    handles,
                    GeneratedSdkDispatcher.INSTANCE,
                    null,
                    (cb, ctx, args) -> {},
                    Duration.ofSeconds(3));

            final Map<?, ?> cubismWire = (Map<?, ?>) session.handleOverload(
                    PluginContext.class.getName(), "cubism", session.rootContextHandleId(), List.of());
            final long cubismHandle = ((Number) cubismWire.get("$h")).longValue();

            // Calling ctx.cubism().externalAppLink() must succeed with TURBOISM_NETWORK alone
            // (never rejected with "Missing required permission: turboism.cubism.model.read").
            final Map<?, ?> extLinkWire = (Map<?, ?>)
                    session.handleOverload(CubismFacade.class.getName(), "externalAppLink", cubismHandle, List.of());
            final long extLinkHandle = ((Number) extLinkWire.get("$h")).longValue();

            assertEquals(
                    Boolean.FALSE,
                    session.handleOverload(
                            dev.turboism.sdk.cubism.externalapp.ExternalAppLinkService.class.getName(),
                            "isAvailable",
                            extLinkHandle,
                            List.of()));
            assertNotNull(session.handleOverload(
                    dev.turboism.sdk.cubism.externalapp.ExternalAppLinkService.class.getName(),
                    "status",
                    extLinkHandle,
                    List.of()));
            assertEquals(
                    List.of(),
                    session.handleOverload(
                            dev.turboism.sdk.cubism.externalapp.ExternalAppLinkService.class.getName(),
                            "activeSessions",
                            extLinkHandle,
                            List.of()));
            assertNotNull(session.handleOverload(
                    dev.turboism.sdk.cubism.externalapp.ExternalAppLinkService.class.getName(),
                    "getAuth",
                    extLinkHandle,
                    List.of("token-1", "")));
            assertEquals(
                    List.of(),
                    session.handleOverload(
                            dev.turboism.sdk.cubism.externalapp.ExternalAppLinkService.class.getName(),
                            "listAuthorizedClients",
                            extLinkHandle,
                            List.of()));

            // Write methods on ExternalAppLinkService require TURBOISM_PROCESS and must fail.
            final dev.turboism.sdk.cubism.externalapp.ExternalAppLinkConfig linkConfig =
                    new dev.turboism.sdk.cubism.externalapp.ExternalAppLinkConfig(22033, false);
            final long configHandle = handles.register(
                    OWNER_ID, linkConfig, dev.turboism.sdk.cubism.externalapp.ExternalAppLinkConfig.class.getName());
            final Map<String, Object> configArg = Map.of("$h", configHandle);

            assertThrows(
                    CubismPermissionException.class,
                    () -> session.handleOverload(
                            dev.turboism.sdk.cubism.externalapp.ExternalAppLinkService.class.getName(),
                            "start",
                            extLinkHandle,
                            List.of(configArg)));
            assertThrows(
                    CubismPermissionException.class,
                    () -> session.handleOverload(
                            dev.turboism.sdk.cubism.externalapp.ExternalAppLinkService.class.getName(),
                            "stop",
                            extLinkHandle,
                            List.of()));
            assertThrows(
                    CubismPermissionException.class,
                    () -> session.handleOverload(
                            dev.turboism.sdk.cubism.externalapp.ExternalAppLinkService.class.getName(),
                            "restart",
                            extLinkHandle,
                            List.of(configArg)));
            assertThrows(
                    CubismPermissionException.class,
                    () -> session.handleOverload(
                            dev.turboism.sdk.cubism.externalapp.ExternalAppLinkService.class.getName(),
                            "setAuth",
                            extLinkHandle,
                            List.of("token-1", "", Boolean.TRUE)));
            assertThrows(
                    CubismPermissionException.class,
                    () -> session.handleOverload(
                            dev.turboism.sdk.cubism.externalapp.ExternalAppLinkService.class.getName(),
                            "revokeAuth",
                            extLinkHandle,
                            List.of("token-1", "")));
            assertThrows(
                    CubismPermissionException.class,
                    () -> session.handleOverload(
                            dev.turboism.sdk.cubism.externalapp.ExternalAppLinkService.class.getName(),
                            "saveAuth",
                            extLinkHandle,
                            List.of()));
            assertThrows(
                    CubismPermissionException.class,
                    () -> session.handleOverload(
                            dev.turboism.sdk.cubism.externalapp.ExternalAppLinkService.class.getName(),
                            "clearOldAuth",
                            extLinkHandle,
                            List.of()));
            assertThrows(
                    CubismPermissionException.class,
                    () -> session.handleOverload(
                            dev.turboism.sdk.cubism.externalapp.ExternalAppLinkService.class.getName(),
                            "resetAuth",
                            extLinkHandle,
                            List.of()));

            // Model access on the same CubismFacade remains denied without TURBOISM_CUBISM_MODEL_READ.
            assertThrows(
                    CubismPermissionException.class,
                    () -> session.handleOverload(CubismFacade.class.getName(), "model", cubismHandle, List.of()));
        } finally {
            scope.close();
        }
    }

    @Test
    void networkAndProcessPythonPluginCanInvokeExternalAppLinkWritesWithoutCubismPermissions() throws Exception {
        final DisposableScope scope = new DisposableScope();
        try {
            final List<PluginPermission> hostPermissions = List.of(
                    perm(PermissionIds.TURBOISM_CUBISM_MODEL_READ),
                    perm(PermissionIds.TURBOISM_CUBISM_MODEL_WRITE),
                    perm(PermissionIds.TURBOISM_NETWORK),
                    perm(PermissionIds.TURBOISM_PROCESS));
            final dev.turboism.adapter.cubism.CubismFacadeImpl hostFacade =
                    GatewayAdapterSurfaceTestFixtures.newCubismFacade(hostPermissions);
            final PluginContext callerContext = FakePluginContext.builder()
                    .disposableScope(scope)
                    .cubism(hostFacade)
                    .permissions(hostPermissions)
                    .build();

            final ObjectHandleRegistry handles = new ObjectHandleRegistry();
            handles.openBucket(OWNER_ID, scope);

            final PythonSdkGatewaySession session = new PythonSdkGatewaySession(
                    OWNER_ID,
                    callerContext,
                    Set.of(PermissionIds.TURBOISM_NETWORK, PermissionIds.TURBOISM_PROCESS),
                    handles,
                    GeneratedSdkDispatcher.INSTANCE,
                    null,
                    (cb, ctx, args) -> {},
                    Duration.ofSeconds(3));

            final Map<?, ?> cubismWire = (Map<?, ?>) session.handleOverload(
                    PluginContext.class.getName(), "cubism", session.rootContextHandleId(), List.of());
            final long cubismHandle = ((Number) cubismWire.get("$h")).longValue();
            final Map<?, ?> extLinkWire = (Map<?, ?>)
                    session.handleOverload(CubismFacade.class.getName(), "externalAppLink", cubismHandle, List.of());
            final long extLinkHandle = ((Number) extLinkWire.get("$h")).longValue();

            final dev.turboism.sdk.cubism.externalapp.ExternalAppLinkConfig linkConfig =
                    new dev.turboism.sdk.cubism.externalapp.ExternalAppLinkConfig(22033, false);
            final long configHandle = handles.register(
                    OWNER_ID, linkConfig, dev.turboism.sdk.cubism.externalapp.ExternalAppLinkConfig.class.getName());
            final Map<String, Object> configArg = Map.of("$h", configHandle);

            assertNotNull(session.handleOverload(
                    dev.turboism.sdk.cubism.externalapp.ExternalAppLinkService.class.getName(),
                    "start",
                    extLinkHandle,
                    List.of(configArg)));
            assertNotNull(session.handleOverload(
                    dev.turboism.sdk.cubism.externalapp.ExternalAppLinkService.class.getName(),
                    "stop",
                    extLinkHandle,
                    List.of()));
            assertNotNull(session.handleOverload(
                    dev.turboism.sdk.cubism.externalapp.ExternalAppLinkService.class.getName(),
                    "restart",
                    extLinkHandle,
                    List.of(configArg)));
            assertNotNull(session.handleOverload(
                    dev.turboism.sdk.cubism.externalapp.ExternalAppLinkService.class.getName(),
                    "setAuth",
                    extLinkHandle,
                    List.of("token-1", "", Boolean.TRUE)));
            assertNotNull(session.handleOverload(
                    dev.turboism.sdk.cubism.externalapp.ExternalAppLinkService.class.getName(),
                    "revokeAuth",
                    extLinkHandle,
                    List.of("token-1", "")));
            assertNotNull(session.handleOverload(
                    dev.turboism.sdk.cubism.externalapp.ExternalAppLinkService.class.getName(),
                    "saveAuth",
                    extLinkHandle,
                    List.of()));
            assertNotNull(session.handleOverload(
                    dev.turboism.sdk.cubism.externalapp.ExternalAppLinkService.class.getName(),
                    "clearOldAuth",
                    extLinkHandle,
                    List.of()));
            assertNotNull(session.handleOverload(
                    dev.turboism.sdk.cubism.externalapp.ExternalAppLinkService.class.getName(),
                    "resetAuth",
                    extLinkHandle,
                    List.of()));
        } finally {
            scope.close();
        }
    }

    @Test
    void narrowedSessionEnforcesCubismFacadeGateAndExplicitDomainsForSkinningDeformPathAndOwProject() throws Exception {
        final DisposableScope scope = new DisposableScope();
        try {
            final List<PluginPermission> hostPermissions = List.of(
                    perm(PermissionIds.TURBOISM_CUBISM_MODEL_READ),
                    perm(PermissionIds.TURBOISM_CUBISM_MODEL_WRITE),
                    perm(PermissionIds.TURBOISM_CUBISM_EDIT),
                    perm(PermissionIds.TURBOISM_NETWORK),
                    perm(PermissionIds.TURBOISM_PROCESS),
                    perm(PermissionIds.TURBOISM_FILE_WRITE));
            final dev.turboism.adapter.cubism.CubismFacadeImpl hostFacade =
                    GatewayAdapterSurfaceTestFixtures.newCubismFacade(hostPermissions);
            final PluginContext callerContext = FakePluginContext.builder()
                    .disposableScope(scope)
                    .cubism(hostFacade)
                    .permissions(hostPermissions)
                    .build();

            final ObjectHandleRegistry handles = new ObjectHandleRegistry();
            handles.openBucket(OWNER_ID, scope);

            // Narrowed session has only MODEL_READ + MODEL_WRITE (missing CUBISM_EDIT, NETWORK, PROCESS, FILE_WRITE).
            final PythonSdkGatewaySession narrowedSession = new PythonSdkGatewaySession(
                    OWNER_ID,
                    callerContext,
                    Set.of(PermissionIds.TURBOISM_CUBISM_MODEL_READ, PermissionIds.TURBOISM_CUBISM_MODEL_WRITE),
                    handles,
                    GeneratedSdkDispatcher.INSTANCE,
                    null,
                    (cb, ctx, args) -> {},
                    Duration.ofSeconds(3));

            final PluginContext narrowedCtx =
                    (PluginContext) handles.resolve(OWNER_ID, narrowedSession.rootContextHandleId());
            // Direct calls through narrowed ctx.cubism() must fail at the narrowed CubismPermissionGate.
            assertThrows(
                    CubismPermissionException.class,
                    () -> narrowedCtx.cubism().skinning().apply("mesh-1", List.of("rot-1")));
            assertThrows(
                    CubismPermissionException.class,
                    () -> narrowedCtx.cubism().deformPaths().remove("mesh-1", Optional.empty()));
            assertThrows(
                    CubismPermissionException.class,
                    () -> narrowedCtx.cubism().externalAppLink().stop());

            final UserFileHandle writeHandle = stubService(UserFileHandle.class);
            assertThrows(
                    CubismPermissionException.class,
                    () -> narrowedCtx.cubism().owProject().saveProjectAs(writeHandle));

            // Parent facade remains completely unaffected.
            assertFalse(hostFacade.externalAppLink().isAvailable());

            // Gateway calls on SkinningService / DeformPathService writes must require TURBOISM_CUBISM_EDIT.
            final RecordingDispatchTable dispatcher = new RecordingDispatchTable();
            final PythonSdkGatewaySession gatewaySession = new PythonSdkGatewaySession(
                    OWNER_ID,
                    callerContext,
                    Set.of(PermissionIds.TURBOISM_CUBISM_MODEL_READ, PermissionIds.TURBOISM_CUBISM_MODEL_WRITE),
                    handles,
                    dispatcher,
                    null,
                    (cb, ctx, args) -> {},
                    Duration.ofSeconds(3));

            final long skinningHandle = handles.register(
                    OWNER_ID,
                    stubService(dev.turboism.sdk.cubism.skinning.SkinningService.class),
                    dev.turboism.sdk.cubism.skinning.SkinningService.class.getName());
            final long deformPathHandle = handles.register(
                    OWNER_ID,
                    stubService(dev.turboism.sdk.cubism.deformpath.DeformPathService.class),
                    dev.turboism.sdk.cubism.deformpath.DeformPathService.class.getName());
            final long owProjectHandle = handles.register(
                    OWNER_ID,
                    stubService(dev.turboism.sdk.cubism.owproject.OwProjectService.class),
                    dev.turboism.sdk.cubism.owproject.OwProjectService.class.getName());
            final long userFileHandleId = handles.register(OWNER_ID, writeHandle, UserFileHandle.class.getName());
            final long pathHandleId = handles.register(OWNER_ID, Path.of("model.model3.json"), Path.class.getName());

            assertEquals(
                    "ok:inspect",
                    gatewaySession.handleOverload(
                            dev.turboism.sdk.cubism.skinning.SkinningService.class.getName(),
                            "inspect",
                            skinningHandle,
                            List.of()));
            assertThrows(
                    CubismPermissionException.class,
                    () -> gatewaySession.handleOverload(
                            dev.turboism.sdk.cubism.skinning.SkinningService.class.getName(),
                            "apply",
                            skinningHandle,
                            List.of("mesh-1", List.of("rot-1"))));

            assertEquals(
                    "ok:inspect",
                    gatewaySession.handleOverload(
                            dev.turboism.sdk.cubism.deformpath.DeformPathService.class.getName(),
                            "inspect",
                            deformPathHandle,
                            List.of()));
            assertThrows(
                    CubismPermissionException.class,
                    () -> gatewaySession.handleOverload(
                            dev.turboism.sdk.cubism.deformpath.DeformPathService.class.getName(),
                            "remove",
                            deformPathHandle,
                            List.of("mesh-1")));

            // OwProjectService.saveProjectAs(UserFileHandle) requires TURBOISM_FILE_WRITE,
            // while OwProjectService.saveProjectAs(Path) succeeds with MODEL_WRITE alone.
            assertThrows(
                    CubismPermissionException.class,
                    () -> gatewaySession.handleOverload(
                            dev.turboism.sdk.cubism.owproject.OwProjectService.class.getName(),
                            "saveProjectAs",
                            owProjectHandle,
                            List.of(Map.of("$h", userFileHandleId))));
            assertEquals(
                    "ok:saveProjectAs",
                    gatewaySession.handleOverload(
                            dev.turboism.sdk.cubism.owproject.OwProjectService.class.getName(),
                            "saveProjectAs",
                            owProjectHandle,
                            List.of(Map.of("$h", pathHandleId))));

            // Granting TURBOISM_CUBISM_EDIT and TURBOISM_FILE_WRITE allows all three writes.
            final PythonSdkGatewaySession editAndFileWriteSession = new PythonSdkGatewaySession(
                    OWNER_ID,
                    callerContext,
                    Set.of(
                            PermissionIds.TURBOISM_CUBISM_MODEL_READ,
                            PermissionIds.TURBOISM_CUBISM_MODEL_WRITE,
                            PermissionIds.TURBOISM_CUBISM_EDIT,
                            PermissionIds.TURBOISM_FILE_WRITE),
                    handles,
                    dispatcher,
                    null,
                    (cb, ctx, args) -> {},
                    Duration.ofSeconds(3));
            assertEquals(
                    "ok:apply",
                    editAndFileWriteSession.handleOverload(
                            dev.turboism.sdk.cubism.skinning.SkinningService.class.getName(),
                            "apply",
                            skinningHandle,
                            List.of("mesh-1", List.of("rot-1"))));
            assertEquals(
                    "ok:remove",
                    editAndFileWriteSession.handleOverload(
                            dev.turboism.sdk.cubism.deformpath.DeformPathService.class.getName(),
                            "remove",
                            deformPathHandle,
                            List.of("mesh-1")));
            assertEquals(
                    "ok:saveProjectAs",
                    editAndFileWriteSession.handleOverload(
                            dev.turboism.sdk.cubism.owproject.OwProjectService.class.getName(),
                            "saveProjectAs",
                            owProjectHandle,
                            List.of(Map.of("$h", userFileHandleId))));
        } finally {
            scope.close();
        }
    }

    @Test
    void pythonSessionSubscribingToExternalAppLinkStateChangedEventRequiresNetworkPermission() throws Exception {
        final DisposableScope scope = new DisposableScope();
        final dev.turboism.core.runtime.RuntimeScheduler scheduler = dev.turboism.testkit.RuntimeTestKit.scheduler();
        try {
            final dev.turboism.core.event.RuntimeEventBroker broker =
                    new dev.turboism.core.event.RuntimeEventBroker(scheduler);
            final dev.turboism.core.event.PluginEventBus hostBus = new dev.turboism.core.event.PluginEventBus(
                    broker, broker.pluginOwner("host.extapp.event"), (perm, op) -> {});
            final PluginContext hostContext = FakePluginContext.builder()
                    .disposableScope(scope)
                    .eventBus(hostBus)
                    .permissions(
                            List.of(perm(PermissionIds.TURBOISM_EVENT_SUBSCRIBE), perm(PermissionIds.TURBOISM_NETWORK)))
                    .build();

            final dev.turboism.sdk.event.EventBus subscribeOnlyBus = GatewayPermissionPolicy.narrowContext(
                            hostContext, Set.of(PermissionIds.TURBOISM_EVENT_SUBSCRIBE))
                    .eventBus();
            assertThrows(
                    CubismPermissionException.class,
                    () -> subscribeOnlyBus.subscribe(
                            dev.turboism.sdk.cubism.event.ExternalAppLinkStateChangedEvent.class, e -> {}));

            final dev.turboism.sdk.event.EventBus networkBus = GatewayPermissionPolicy.narrowContext(
                            hostContext, Set.of(PermissionIds.TURBOISM_EVENT_SUBSCRIBE, PermissionIds.TURBOISM_NETWORK))
                    .eventBus();
            networkBus.subscribe(dev.turboism.sdk.cubism.event.ExternalAppLinkStateChangedEvent.class, e -> {});
        } finally {
            scope.close();
            scheduler.shutdown();
        }
    }

    @Test
    void narrowedContextEnforcesRestrictiveFallbackProxyWhenCubismFacadeDoesNotImplementCubismFacadeNarrowable()
            throws Exception {
        final DisposableScope scope = new DisposableScope();
        try {
            final dev.turboism.sdk.cubism.owproject.OwProjectService owProjectStub =
                    stubService(dev.turboism.sdk.cubism.owproject.OwProjectService.class);
            final dev.turboism.sdk.cubism.externalapp.ExternalAppLinkService externalAppStub =
                    stubService(dev.turboism.sdk.cubism.externalapp.ExternalAppLinkService.class);
            final CubismFacade nonNarrowableFacade = (CubismFacade) java.lang.reflect.Proxy.newProxyInstance(
                    CubismFacade.class.getClassLoader(), new Class<?>[] {CubismFacade.class}, (proxy, method, args) -> {
                        if ("owProject".equals(method.getName())) {
                            return owProjectStub;
                        }
                        if ("externalAppLink".equals(method.getName())) {
                            return externalAppStub;
                        }
                        return method.getReturnType() == boolean.class ? false : null;
                    });
            final PluginContext callerContext = FakePluginContext.builder()
                    .disposableScope(scope)
                    .cubism(nonNarrowableFacade)
                    .permissions(List.of(
                            perm(PermissionIds.TURBOISM_CUBISM_MODEL_READ),
                            perm(PermissionIds.TURBOISM_CUBISM_MODEL_WRITE),
                            perm(PermissionIds.TURBOISM_CUBISM_EDIT),
                            perm(PermissionIds.TURBOISM_NETWORK),
                            perm(PermissionIds.TURBOISM_PROCESS),
                            perm(PermissionIds.TURBOISM_FILE_WRITE)))
                    .build();

            final PluginContext narrowedContext = GatewayPermissionPolicy.narrowContext(
                    callerContext,
                    Set.of(PermissionIds.TURBOISM_CUBISM_MODEL_READ, PermissionIds.TURBOISM_CUBISM_MODEL_WRITE));
            final CubismFacade narrowedFacade = narrowedContext.cubism();
            assertNotSame(
                    nonNarrowableFacade,
                    narrowedFacade,
                    "Non-narrowable CubismFacade must not be returned raw (fail-open)");

            // Allowed read call succeeds through the fallback proxy.
            assertNotNull(narrowedFacade.owProject());

            // Disallowed methods on the fallback proxy and returned sub-services fail closed.
            assertThrows(CubismPermissionException.class, narrowedFacade::edit);
            assertThrows(CubismPermissionException.class, narrowedFacade::externalAppLink);
            final UserFileHandle fileHandleStub = stubService(UserFileHandle.class);
            assertThrows(
                    CubismPermissionException.class,
                    () -> narrowedFacade.owProject().saveProjectAs(fileHandleStub));

            // Network-only narrowed session can obtain externalAppLink() and call reads, but not writes.
            final PluginContext networkOnlyContext =
                    GatewayPermissionPolicy.narrowContext(callerContext, Set.of(PermissionIds.TURBOISM_NETWORK));
            final CubismFacade networkOnlyFacade = networkOnlyContext.cubism();
            assertThrows(CubismPermissionException.class, networkOnlyFacade::activeModel);
            final dev.turboism.sdk.cubism.externalapp.ExternalAppLinkService narrowedExternalApp =
                    networkOnlyFacade.externalAppLink();
            assertNotSame(externalAppStub, narrowedExternalApp);
            narrowedExternalApp.isAvailable();
            assertThrows(CubismPermissionException.class, narrowedExternalApp::stop);

            // Empty-permission narrowed session fails closed on all CubismFacade entrypoints.
            final PluginContext emptyPermContext = GatewayPermissionPolicy.narrowContext(callerContext, Set.of());
            final CubismFacade emptyPermFacade = emptyPermContext.cubism();
            assertNotSame(nonNarrowableFacade, emptyPermFacade);
            assertThrows(CubismPermissionException.class, emptyPermFacade::activeModel);
            assertThrows(CubismPermissionException.class, emptyPermFacade::edit);
            assertThrows(CubismPermissionException.class, emptyPermFacade::externalAppLink);
            assertThrows(CubismPermissionException.class, emptyPermFacade::owProject);

            // Null delegate CubismFacade stays null per BoundaryNarrowingPolicy contract.
            final PluginContext nullCubismContext = (PluginContext) java.lang.reflect.Proxy.newProxyInstance(
                    PluginContext.class.getClassLoader(),
                    new Class<?>[] {PluginContext.class},
                    (proxy, method, args) -> {
                        if ("permissions".equals(method.getName())) {
                            return List.of(perm(PermissionIds.TURBOISM_CUBISM_MODEL_READ));
                        }
                        if ("services".equals(method.getName())) {
                            return callerContext.services();
                        }
                        return null;
                    });
            final PluginContext narrowedNullContext = GatewayPermissionPolicy.narrowContext(
                    nullCubismContext, Set.of(PermissionIds.TURBOISM_CUBISM_MODEL_READ));
            assertNull(narrowedNullContext.cubism());
        } finally {
            scope.close();
        }
    }

    @Test
    void owProjectSaveAsUsesDescriptorDrivenResolutionAndPropagatesInvalidHandleErrors() throws Exception {
        final DisposableScope scope = new DisposableScope();
        try {
            final int userFileHandleMethodId = GeneratedSdkDispatcher.INSTANCE.resolveMethodId(
                    dev.turboism.sdk.cubism.owproject.OwProjectService.class.getName(),
                    "saveProjectAs",
                    UserFileHandle.class);
            final int pathMethodId = GeneratedSdkDispatcher.INSTANCE.resolveMethodId(
                    dev.turboism.sdk.cubism.owproject.OwProjectService.class.getName(), "saveProjectAs", Path.class);
            assertTrue(userFileHandleMethodId >= 0, "Expected UserFileHandle overload methodId");
            assertEquals(-1, pathMethodId, "Path overload is excluded from Python SDK dispatch table");

            final List<PluginPermission> hostPermissions = List.of(
                    perm(PermissionIds.TURBOISM_CUBISM_MODEL_READ),
                    perm(PermissionIds.TURBOISM_CUBISM_MODEL_WRITE),
                    perm(PermissionIds.TURBOISM_FILE_WRITE));
            final PluginContext callerContext = FakePluginContext.builder()
                    .disposableScope(scope)
                    .permissions(hostPermissions)
                    .build();

            final ObjectHandleRegistry handles = new ObjectHandleRegistry();
            handles.openBucket(OWNER_ID, scope);
            final PythonSdkGatewaySession session = new PythonSdkGatewaySession(
                    OWNER_ID,
                    callerContext,
                    Set.of(PermissionIds.TURBOISM_CUBISM_MODEL_READ, PermissionIds.TURBOISM_CUBISM_MODEL_WRITE),
                    handles,
                    GeneratedSdkDispatcher.INSTANCE,
                    null,
                    (cb, ctx, args) -> {},
                    Duration.ofSeconds(3));

            final long owProjectHandle = handles.register(
                    OWNER_ID,
                    stubService(dev.turboism.sdk.cubism.owproject.OwProjectService.class),
                    dev.turboism.sdk.cubism.owproject.OwProjectService.class.getName());

            // Invoking the UserFileHandle overload directly by methodId (even with a null arg) must still
            // enforce TURBOISM_FILE_WRITE via descriptor-driven methodId resolution.
            assertThrows(
                    CubismPermissionException.class,
                    () -> session.handleInvoke(
                            userFileHandleMethodId, owProjectHandle, java.util.Collections.singletonList(null)));

            // Passing an unknown handle ID when checking isUserFileHandleWireArg must propagate
            // IllegalArgumentException instead of silently swallowing RuntimeException.
            final PythonSdkGatewaySession stubSession = new PythonSdkGatewaySession(
                    OWNER_ID,
                    callerContext,
                    Set.of(PermissionIds.TURBOISM_CUBISM_MODEL_READ, PermissionIds.TURBOISM_CUBISM_MODEL_WRITE),
                    handles,
                    new RecordingDispatchTable(),
                    null,
                    (cb, ctx, args) -> {},
                    Duration.ofSeconds(3));
            assertThrows(
                    IllegalArgumentException.class,
                    () -> stubSession.handleOverload(
                            dev.turboism.sdk.cubism.owproject.OwProjectService.class.getName(),
                            "saveProjectAs",
                            owProjectHandle,
                            List.of(Map.of("$h", 999_999L))));
        } finally {
            scope.close();
        }
    }

    @Test
    void narrowedZeroCubismSessionBlocksRuntimeExportPreflightAndDirectCubismFacadeCalls() throws Exception {
        final DisposableScope scope = new DisposableScope();
        try {
            final AtomicInteger modelCalls = new AtomicInteger();
            final AtomicInteger physicsCalls = new AtomicInteger();
            final AtomicInteger expressionPoseCalls = new AtomicInteger();
            final AtomicInteger owHitAreaCalls = new AtomicInteger();

            final CubismModel trackingModel = (CubismModel) Proxy.newProxyInstance(
                    CubismModel.class.getClassLoader(), new Class<?>[] {CubismModel.class}, (p, m, a) -> {
                        if (m.getDeclaringClass() == Object.class) {
                            return handleObjectMethod(p, m, a);
                        }
                        modelCalls.incrementAndGet();
                        return defaultReturnValue(m.getReturnType());
                    });
            final dev.turboism.sdk.cubism.model.CubismModelAccess trackingModelAccess =
                    (dev.turboism.sdk.cubism.model.CubismModelAccess) Proxy.newProxyInstance(
                            dev.turboism.sdk.cubism.model.CubismModelAccess.class.getClassLoader(),
                            new Class<?>[] {dev.turboism.sdk.cubism.model.CubismModelAccess.class},
                            (p, m, a) -> {
                                if (m.getDeclaringClass() == Object.class) {
                                    return handleObjectMethod(p, m, a);
                                }
                                if ("active".equals(m.getName())) {
                                    modelCalls.incrementAndGet();
                                    return trackingModel;
                                }
                                return defaultReturnValue(m.getReturnType());
                            });
            final dev.turboism.sdk.cubism.physics.PhysicsSimulatorService trackingPhysics =
                    (dev.turboism.sdk.cubism.physics.PhysicsSimulatorService) Proxy.newProxyInstance(
                            dev.turboism.sdk.cubism.physics.PhysicsSimulatorService.class.getClassLoader(),
                            new Class<?>[] {dev.turboism.sdk.cubism.physics.PhysicsSimulatorService.class},
                            (p, m, a) -> {
                                if (m.getDeclaringClass() == Object.class) {
                                    return handleObjectMethod(p, m, a);
                                }
                                physicsCalls.incrementAndGet();
                                return defaultReturnValue(m.getReturnType());
                            });
            final NativeExpressionPoseService trackingExpressionPose =
                    (NativeExpressionPoseService) Proxy.newProxyInstance(
                            NativeExpressionPoseService.class.getClassLoader(),
                            new Class<?>[] {NativeExpressionPoseService.class},
                            (p, m, a) -> {
                                if (m.getDeclaringClass() == Object.class) {
                                    return handleObjectMethod(p, m, a);
                                }
                                expressionPoseCalls.incrementAndGet();
                                return defaultReturnValue(m.getReturnType());
                            });
            final dev.turboism.sdk.cubism.owhitarea.OwHitAreaService trackingOwHitAreas =
                    (dev.turboism.sdk.cubism.owhitarea.OwHitAreaService) Proxy.newProxyInstance(
                            dev.turboism.sdk.cubism.owhitarea.OwHitAreaService.class.getClassLoader(),
                            new Class<?>[] {dev.turboism.sdk.cubism.owhitarea.OwHitAreaService.class},
                            (p, m, a) -> {
                                if (m.getDeclaringClass() == Object.class) {
                                    return handleObjectMethod(p, m, a);
                                }
                                owHitAreaCalls.incrementAndGet();
                                return defaultReturnValue(m.getReturnType());
                            });

            final CubismFacade hostFacade = (CubismFacade) Proxy.newProxyInstance(
                    CubismFacade.class.getClassLoader(), new Class<?>[] {CubismFacade.class}, (p, m, a) -> {
                        if (m.getDeclaringClass() == Object.class) {
                            return handleObjectMethod(p, m, a);
                        }
                        return switch (m.getName()) {
                            case "model" -> trackingModelAccess;
                            case "physicsSimulator" -> trackingPhysics;
                            case "expressionPose" -> trackingExpressionPose;
                            case "owHitAreas" -> trackingOwHitAreas;
                            case "coreRuntime" -> dev.turboism.sdk.cubism.core.CoreRuntimeInfo.unavailable();
                            case "activeDocument" -> Optional.empty();
                            case "activeProject" -> Optional.empty();
                            default -> defaultReturnValue(m.getReturnType());
                        };
                    });

            final PluginContext hostContext = FakePluginContext.builder()
                    .disposableScope(scope)
                    .permissions(List.of(
                            perm(PermissionIds.TURBOISM_CUBISM_MODEL_READ),
                            perm(PermissionIds.TURBOISM_CUBISM_PROJECT_READ),
                            perm(PermissionIds.TURBOISM_CONFIG_PLUGIN_READ)))
                    .cubism(hostFacade)
                    .build();

            final GeneratedSdkDispatcher dispatcher = GeneratedSdkDispatcher.INSTANCE;
            final ObjectHandleRegistry handles = new ObjectHandleRegistry();
            handles.openBucket(OWNER_ID, scope);

            final PythonSdkGatewaySession zeroCubismSession = new PythonSdkGatewaySession(
                    OWNER_ID,
                    hostContext,
                    Set.of(PermissionIds.TURBOISM_CONFIG_PLUGIN_READ),
                    handles,
                    dispatcher,
                    null,
                    (cb, ctx, args) -> {},
                    Duration.ofSeconds(3));

            final PluginContext narrowedCtx =
                    (PluginContext) handles.resolve(OWNER_ID, zeroCubismSession.rootContextHandleId());
            final CubismFacade narrowedFacade = narrowedCtx.cubism();
            final long narrowedFacadeHandle = handles.register(OWNER_ID, narrowedFacade, CubismFacade.class.getName());
            final long rawHostFacadeHandle = handles.register(OWNER_ID, hostFacade, CubismFacade.class.getName());

            final Map<String, Object> optionsWire = Map.of(
                    "$r", dev.turboism.sdk.cubism.export.RuntimeExportPreflightOptions.class.getName(), "f", Map.of());

            // 1. 2-arg and 3-arg RuntimeExportPreflightEngine.evaluate overloads must fail closed
            //    for both the narrowed context facade handle and a cross-passed raw host facade handle.
            for (final long handle : List.of(narrowedFacadeHandle, rawHostFacadeHandle)) {
                assertThrows(
                        CubismPermissionException.class,
                        () -> zeroCubismSession.handleOverload(
                                dev.turboism.sdk.cubism.export.RuntimeExportPreflightEngine.class.getName(),
                                "evaluate",
                                null,
                                List.of(Map.of("$h", handle), optionsWire)));
                assertThrows(
                        CubismPermissionException.class,
                        () -> zeroCubismSession.handleOverload(
                                dev.turboism.sdk.cubism.export.RuntimeExportPreflightEngine.class.getName(),
                                "evaluate",
                                null,
                                List.of(Map.of("$h", handle), optionsWire, Map.of("$cb", 1))));
            }

            // 2. Direct Java-side internal calls on context.cubism() must also fail closed.
            assertThrows(CubismPermissionException.class, narrowedFacade::model);
            assertThrows(CubismPermissionException.class, narrowedFacade::activeDocument);
            assertThrows(CubismPermissionException.class, narrowedFacade::coreRuntime);
            assertThrows(CubismPermissionException.class, narrowedFacade::physicsSimulator);
            assertThrows(CubismPermissionException.class, narrowedFacade::expressionPose);
            assertThrows(CubismPermissionException.class, narrowedFacade::owHitAreas);
            assertThrows(CubismPermissionException.class, narrowedFacade::activeModel);
            assertThrows(CubismPermissionException.class, narrowedFacade::activeProject);

            // 3. Zero invocations reached any underlying Cubism service.
            assertEquals(0, modelCalls.get());
            assertEquals(0, physicsCalls.get());
            assertEquals(0, expressionPoseCalls.get());
            assertEquals(0, owHitAreaCalls.get());
        } finally {
            scope.close();
        }
    }

    @Test
    void narrowedCubismReadSessionPermitsRuntimeExportPreflightAndEnforcesPartialBoundaries() throws Exception {
        final DisposableScope scope = new DisposableScope();
        try {
            final CubismModel stubModel = recursiveSdkStub(CubismModel.class);
            final dev.turboism.sdk.cubism.model.CubismModelAccess stubModelAccess =
                    (dev.turboism.sdk.cubism.model.CubismModelAccess) Proxy.newProxyInstance(
                            dev.turboism.sdk.cubism.model.CubismModelAccess.class.getClassLoader(),
                            new Class<?>[] {dev.turboism.sdk.cubism.model.CubismModelAccess.class},
                            (p, m, a) -> {
                                if (m.getDeclaringClass() == Object.class) {
                                    return handleObjectMethod(p, m, a);
                                }
                                if ("active".equals(m.getName())) {
                                    return stubModel;
                                }
                                return defaultReturnValue(m.getReturnType());
                            });
            final CubismFacade hostFacade = (CubismFacade) Proxy.newProxyInstance(
                    CubismFacade.class.getClassLoader(), new Class<?>[] {CubismFacade.class}, (p, m, a) -> {
                        if (m.getDeclaringClass() == Object.class) {
                            return handleObjectMethod(p, m, a);
                        }
                        return switch (m.getName()) {
                            case "model" -> stubModelAccess;
                            case "coreRuntime" -> dev.turboism.sdk.cubism.core.CoreRuntimeInfo.unavailable();
                            case "physicsSimulator" ->
                                dev.turboism.sdk.cubism.physics.PhysicsSimulatorService.unavailable();
                            case "expressionPose" -> NativeExpressionPoseService.unavailable();
                            case "owHitAreas" -> dev.turboism.sdk.cubism.owhitarea.OwHitAreaService.unavailable();
                            case "activeDocument" -> Optional.empty();
                            case "activeProject" -> Optional.empty();
                            default -> defaultReturnValue(m.getReturnType());
                        };
                    });
            final PluginContext hostContext = FakePluginContext.builder()
                    .disposableScope(scope)
                    .permissions(List.of(
                            perm(PermissionIds.TURBOISM_CUBISM_MODEL_READ),
                            perm(PermissionIds.TURBOISM_CUBISM_PROJECT_READ)))
                    .cubism(hostFacade)
                    .build();

            final GeneratedSdkDispatcher dispatcher = GeneratedSdkDispatcher.INSTANCE;
            final ObjectHandleRegistry handles = new ObjectHandleRegistry();
            handles.openBucket(OWNER_ID, scope);

            final dev.turboism.adapter.cubism.CubismFacadeImpl realHostFacade =
                    GatewayAdapterSurfaceTestFixtures.newCubismFacade(List.of(
                            perm(PermissionIds.TURBOISM_CUBISM_MODEL_READ),
                            perm(PermissionIds.TURBOISM_CUBISM_PROJECT_READ)));
            final PluginContext realHostContext = FakePluginContext.builder()
                    .disposableScope(scope)
                    .permissions(List.of(
                            perm(PermissionIds.TURBOISM_CUBISM_MODEL_READ),
                            perm(PermissionIds.TURBOISM_CUBISM_PROJECT_READ)))
                    .cubism(realHostFacade)
                    .build();

            // Partial permission: PROJECT_READ only -> activeProject allowed, model/activeDocument/preflight denied.
            final PythonSdkGatewaySession projectReadOnlySession = new PythonSdkGatewaySession(
                    OWNER_ID,
                    realHostContext,
                    Set.of(PermissionIds.TURBOISM_CUBISM_PROJECT_READ),
                    handles,
                    dispatcher,
                    null,
                    (cb, ctx, args) -> {},
                    Duration.ofSeconds(3));
            final CubismFacade projectOnlyFacade =
                    ((PluginContext) handles.resolve(OWNER_ID, projectReadOnlySession.rootContextHandleId())).cubism();
            assertNotNull(projectOnlyFacade.activeProject());
            assertThrows(CubismPermissionException.class, projectOnlyFacade::model);
            assertThrows(CubismPermissionException.class, projectOnlyFacade::activeDocument);
            final long projectOnlyHandle = handles.register(OWNER_ID, projectOnlyFacade, CubismFacade.class.getName());
            assertThrows(
                    CubismPermissionException.class,
                    () -> projectReadOnlySession.handleOverload(
                            dev.turboism.sdk.cubism.export.RuntimeExportPreflightEngine.class.getName(),
                            "evaluate",
                            null,
                            List.of(
                                    Map.of("$h", projectOnlyHandle),
                                    dev.turboism.sdk.cubism.export.RuntimeExportPreflightOptions.defaults())));

            // Full Cubism model read permission -> RuntimeExportPreflightEngine.evaluate succeeds.
            final String readOwner = OWNER_ID + ":model-read";
            handles.openBucket(readOwner, scope);
            final PythonSdkGatewaySession modelReadSession = new PythonSdkGatewaySession(
                    readOwner,
                    hostContext,
                    Set.of(PermissionIds.TURBOISM_CUBISM_MODEL_READ),
                    handles,
                    dispatcher,
                    null,
                    (cb, ctx, args) -> {},
                    Duration.ofSeconds(3));
            final CubismFacade readFacade =
                    ((PluginContext) handles.resolve(readOwner, modelReadSession.rootContextHandleId())).cubism();
            final long readFacadeHandle = handles.register(readOwner, readFacade, CubismFacade.class.getName());
            final Object wireReport = modelReadSession.handleOverload(
                    dev.turboism.sdk.cubism.export.RuntimeExportPreflightEngine.class.getName(),
                    "evaluate",
                    null,
                    List.of(
                            Map.of("$h", readFacadeHandle),
                            dev.turboism.sdk.cubism.export.RuntimeExportPreflightOptions.defaults()));
            assertNotNull(wireReport);
            assertTrue(wireReport instanceof Map<?, ?>);
            assertEquals(
                    dev.turboism.sdk.cubism.export.RuntimeExportPreflightReport.class.getName(),
                    ((Map<?, ?>) wireReport).get("$r"));
        } finally {
            scope.close();
        }
    }

    @Test
    void narrowedSessionBlocksPrivilegedStaticEntriesAndUnregisteredFallbackWhileAllowingPureFactories()
            throws Exception {
        final DisposableScope scope = new DisposableScope();
        try {
            final RecordingDispatchTable dispatcher = new RecordingDispatchTable();
            final ObjectHandleRegistry handles = new ObjectHandleRegistry();
            handles.openBucket(OWNER_ID, scope);

            final CubismFacade facade = stubService(CubismFacade.class);
            final CubismModel model = stubService(CubismModel.class);
            final dev.turboism.sdk.cubism.model.AnimationScene scene =
                    stubService(dev.turboism.sdk.cubism.model.AnimationScene.class);
            final UiHostCapabilityService uiHost = stubService(UiHostCapabilityService.class);
            final dev.turboism.sdk.ui.UiScheduler uiScheduler = stubService(dev.turboism.sdk.ui.UiScheduler.class);

            final PluginContext callerContext = FakePluginContext.builder()
                    .disposableScope(scope)
                    .permissions(List.of(
                            perm(PermissionIds.TURBOISM_CUBISM_MODEL_READ),
                            perm(PermissionIds.TURBOISM_UI_CANVAS_HINT),
                            perm(PermissionIds.TURBOISM_CONFIG_PLUGIN_READ)))
                    .cubism(facade)
                    .build();

            final PythonSdkGatewaySession zeroPermSession = new PythonSdkGatewaySession(
                    OWNER_ID,
                    callerContext,
                    Set.of(),
                    handles,
                    dispatcher,
                    null,
                    (cb, ctx, args) -> {},
                    Duration.ofSeconds(3));

            final long contextHandle = zeroPermSession.rootContextHandleId();
            final long facadeHandle = handles.register(OWNER_ID, facade, CubismFacade.class.getName());
            final long modelHandle = handles.register(OWNER_ID, model, CubismModel.class.getName());
            final long sceneHandle =
                    handles.register(OWNER_ID, scene, dev.turboism.sdk.cubism.model.AnimationScene.class.getName());
            final long uiHostHandle = handles.register(OWNER_ID, uiHost, UiHostCapabilityService.class.getName());
            final long uiSchedulerHandle =
                    handles.register(OWNER_ID, uiScheduler, dev.turboism.sdk.ui.UiScheduler.class.getName());

            // Manifest-declared privileged static methods must throw CubismPermissionException.
            assertThrows(
                    CubismPermissionException.class,
                    () -> zeroPermSession.handleOverload(
                            dev.turboism.sdk.cubism.export.RuntimeAnimationExporter.class.getName(),
                            "exportMotion3Json",
                            null,
                            List.of(Map.of("$h", sceneHandle), Map.of())));
            assertThrows(
                    CubismPermissionException.class,
                    () -> zeroPermSession.handleOverload(
                            dev.turboism.sdk.cubism.export.RuntimeAnimationExporter.class.getName(),
                            "exportPose3Json",
                            null,
                            List.of(Map.of("$h", modelHandle), Map.of())));
            assertThrows(
                    CubismPermissionException.class,
                    () -> zeroPermSession.handleOverload(
                            dev.turboism.sdk.cubism.model.DeformerContainmentValidator.class.getName(),
                            "validateAll",
                            null,
                            List.of(Map.of("$h", modelHandle))));
            assertThrows(
                    CubismPermissionException.class,
                    () -> zeroPermSession.handleOverload(
                            dev.turboism.sdk.cubism.model.ParameterMappingValidator.class.getName(),
                            "validateAll",
                            null,
                            List.of(Map.of("$h", modelHandle))));
            assertThrows(
                    CubismPermissionException.class,
                    () -> zeroPermSession.handleOverload(
                            dev.turboism.sdk.ui.ConditionalCanvasHint.class.getName(),
                            "whileTrue",
                            null,
                            List.of(Map.of("$h", uiSchedulerHandle), Map.of("$h", uiHostHandle), Map.of(), Map.of())));
            assertThrows(
                    CubismPermissionException.class,
                    () -> zeroPermSession.handleOverload(
                            dev.turboism.sdk.plugin.PluginServices.class.getName(),
                            "of",
                            null,
                            List.of(Map.of("$h", contextHandle))));

            // Fail-closed fallback: unregistered static method with privileged handle argument must be denied.
            final int unregisteredStaticId = dispatcher.registerStaticMethod(
                    "dev.turboism.sdk.cubism.export.FutureUnregisteredHelper", "inspect", true);
            assertThrows(
                    CubismPermissionException.class,
                    () -> zeroPermSession.handleInvoke(
                            unregisteredStaticId, null, List.of(Map.of("$h", facadeHandle))));

            // Unsatisfied HandleCapabilityScope on an argument handle must be denied even if manifest allows.
            final long scopedHandle = handles.register(
                    OWNER_ID,
                    model,
                    CubismModel.class.getName(),
                    HandleCapabilityScope.full(PermissionIds.TURBOISM_CUBISM_MODEL_WRITE));
            final String readOnlyOwner = OWNER_ID + ":read-only-scope-check";
            handles.openBucket(readOnlyOwner, scope);
            final long scopedHandleInReadSession = handles.register(
                    readOnlyOwner,
                    model,
                    CubismModel.class.getName(),
                    HandleCapabilityScope.full(PermissionIds.TURBOISM_CUBISM_MODEL_WRITE));
            final PythonSdkGatewaySession readOnlySession = new PythonSdkGatewaySession(
                    readOnlyOwner,
                    callerContext,
                    Set.of(PermissionIds.TURBOISM_CUBISM_MODEL_READ),
                    handles,
                    dispatcher,
                    null,
                    (cb, ctx, args) -> {},
                    Duration.ofSeconds(3));
            assertThrows(
                    CubismPermissionException.class,
                    () -> readOnlySession.handleOverload(
                            dev.turboism.sdk.cubism.model.DeformerContainmentValidator.class.getName(),
                            "validateAll",
                            null,
                            List.of(Map.of("$h", scopedHandleInReadSession))));

            // Pure value static factories must pass with zero permissions.
            assertEquals(
                    "ok:defaults",
                    zeroPermSession.handleOverload(
                            dev.turboism.sdk.cubism.export.RuntimeExportPreflightOptions.class.getName(),
                            "defaults",
                            null,
                            List.of()));
            assertEquals(
                    "ok:of",
                    zeroPermSession.handleOverload(
                            dev.turboism.sdk.cubism.id.ParameterId.class.getName(),
                            "of",
                            null,
                            List.of("ParamAngleX")));
            assertEquals(
                    "ok:exportPose3Json",
                    zeroPermSession.handleOverload(
                            dev.turboism.sdk.cubism.export.RuntimeAnimationExporter.class.getName(),
                            "exportPose3Json",
                            null,
                            List.of(Map.of())));
            assertNotNull(Long.valueOf(scopedHandle));
        } finally {
            scope.close();
        }
    }

    @Test
    @SuppressWarnings("unchecked")
    void narrowedSessionPermitsDeclarativeUnprivilegedValueObjectsBuildersAndCurveToolsEndToEnd() throws Exception {
        final DisposableScope scope = new DisposableScope();
        try {
            final GeneratedSdkDispatcher dispatcher = GeneratedSdkDispatcher.INSTANCE;
            final ObjectHandleRegistry handles = new ObjectHandleRegistry();
            handles.openBucket(OWNER_ID, scope);

            final PluginContext callerContext = FakePluginContext.builder()
                    .disposableScope(scope)
                    .permissions(HIGH_PRIVILEGE_PERMISSIONS.stream()
                            .map(PythonSdkGatewaySessionPermissionTest::perm)
                            .toList())
                    .build();

            final AtomicReference<String> bindingValue = new AtomicReference<>("initial");
            final PythonSdkGatewaySession zeroPermSession = new PythonSdkGatewaySession(
                    OWNER_ID,
                    callerContext,
                    Set.of(),
                    handles,
                    dispatcher,
                    null,
                    new PythonSdkGatewaySession.CallbackSender() {
                        @Override
                        public void sendAsyncCallback(
                                final int callbackId, final long rootContextHandleId, final List<Object> wireArgs) {
                            if (callbackId == 102 && wireArgs != null && !wireArgs.isEmpty()) {
                                bindingValue.set(String.valueOf(wireArgs.get(0)));
                            }
                        }

                        @Override
                        public Object sendSyncCallback(
                                final int callbackId,
                                final long rootContextHandleId,
                                final List<Object> wireArgs,
                                final Duration timeout) {
                            if (callbackId == 101) {
                                return bindingValue.get();
                            }
                            if (callbackId == 102 && wireArgs != null && !wireArgs.isEmpty()) {
                                bindingValue.set(String.valueOf(wireArgs.get(0)));
                            }
                            return null;
                        }
                    },
                    Duration.ofSeconds(3));

            // 1. UiInlineLabel instance methods + PanelView.text / PanelView.toggle overloads
            final Map<String, Object> labelWire = (Map<String, Object>) zeroPermSession.handleOverload(
                    dev.turboism.sdk.ui.UiInlineLabel.class.getName(), "text", null, List.of("Hello Label"));
            final long labelHandle = ((Number) labelWire.get("$h")).longValue();
            assertEquals(
                    "Hello Label",
                    zeroPermSession.handleOverload(
                            dev.turboism.sdk.ui.UiInlineLabel.class.getName(), "fallbackText", labelHandle, List.of()));
            assertNotNull(zeroPermSession.handleOverload(
                    dev.turboism.sdk.ui.PanelView.class.getName(), "text", null, List.of(Map.of("$h", labelHandle))));
            assertNotNull(zeroPermSession.handleOverload(
                    dev.turboism.sdk.ui.PanelView.class.getName(),
                    "text",
                    null,
                    List.of(Map.of("$h", labelHandle), Boolean.TRUE)));
            assertNotNull(zeroPermSession.handleOverload(
                    dev.turboism.sdk.ui.PanelView.class.getName(),
                    "toggle",
                    null,
                    List.of("toggle-1", Map.of("$h", labelHandle), Boolean.TRUE, "act.toggle")));
            assertNotNull(zeroPermSession.handleOverload(
                    dev.turboism.sdk.ui.PanelView.class.getName(),
                    "toggle",
                    null,
                    List.of("toggle-2", Map.of("$h", labelHandle), Boolean.FALSE, Boolean.TRUE, "act.toggle")));

            // 2. DeformerTreeCustomObject.Builder and PartsTreeCustomObject.Builder chained calls
            final Map<String, Object> defBuilderWire = (Map<String, Object>) zeroPermSession.handleOverload(
                    dev.turboism.sdk.ui.deformertree.DeformerTreeCustomObject.class.getName(),
                    "builder",
                    null,
                    List.of("model-1", "obj-1", "type-1", "Custom Deformer"));
            final long defBuilderHandle = ((Number) defBuilderWire.get("$h")).longValue();
            final Map<String, Object> defBuilderChained = (Map<String, Object>) zeroPermSession.handleOverload(
                    dev.turboism.sdk.ui.deformertree.DeformerTreeCustomObject.Builder.class.getName(),
                    "statusBadge",
                    defBuilderHandle,
                    List.of("NEW"));
            final long defBuilderChainedHandle = ((Number) defBuilderChained.get("$h")).longValue();
            assertNotNull(zeroPermSession.handleOverload(
                    dev.turboism.sdk.ui.deformertree.DeformerTreeCustomObject.Builder.class.getName(),
                    "build",
                    defBuilderChainedHandle,
                    List.of()));

            final Map<String, Object> partsBuilderWire = (Map<String, Object>) zeroPermSession.handleOverload(
                    dev.turboism.sdk.ui.partstree.PartsTreeCustomObject.class.getName(),
                    "builder",
                    null,
                    List.of("model-1", "part-obj-1", "type-1", "Custom Part"));
            final long partsBuilderHandle = ((Number) partsBuilderWire.get("$h")).longValue();
            final Map<String, Object> partsBuilderChained = (Map<String, Object>) zeroPermSession.handleOverload(
                    dev.turboism.sdk.ui.partstree.PartsTreeCustomObject.Builder.class.getName(),
                    "tooltip",
                    partsBuilderHandle,
                    List.of("Part tip"));
            final long partsBuilderChainedHandle = ((Number) partsBuilderChained.get("$h")).longValue();
            assertNotNull(zeroPermSession.handleOverload(
                    dev.turboism.sdk.ui.partstree.PartsTreeCustomObject.Builder.class.getName(),
                    "build",
                    partsBuilderChainedHandle,
                    List.of()));

            // 3. AnimationKeyframe (anonymous impl in dev.turboism.sdk.cubism.model) + all 6 AnimationCurveTools
            // methods
            final Map<String, Object> kf0Wire = (Map<String, Object>) zeroPermSession.handleOverload(
                    dev.turboism.sdk.cubism.model.AnimationKeyframe.class.getName(), "scalar", null, List.of(0, 0.0d));
            final Map<String, Object> kf1Wire = (Map<String, Object>) zeroPermSession.handleOverload(
                    dev.turboism.sdk.cubism.model.AnimationKeyframe.class.getName(), "scalar", null, List.of(10, 1.0d));
            final Map<String, Object> ptKfWire = (Map<String, Object>) zeroPermSession.handleOverload(
                    dev.turboism.sdk.cubism.model.AnimationKeyframe.class.getName(),
                    "point",
                    null,
                    List.of(5, 1.0f, 2.0f));
            final long kf0Handle = ((Number) kf0Wire.get("$h")).longValue();
            final long kf1Handle = ((Number) kf1Wire.get("$h")).longValue();
            final long ptKfHandle = ((Number) ptKfWire.get("$h")).longValue();
            assertEquals(
                    0,
                    ((Number) zeroPermSession.handleOverload(
                                    dev.turboism.sdk.cubism.model.AnimationKeyframe.class.getName(),
                                    "frame",
                                    kf0Handle,
                                    List.of()))
                            .intValue());
            assertEquals(
                    5,
                    ((Number) zeroPermSession.handleOverload(
                                    dev.turboism.sdk.cubism.model.AnimationKeyframe.class.getName(),
                                    "frame",
                                    ptKfHandle,
                                    List.of()))
                            .intValue());

            final List<Object> track = List.of(Map.of("$h", kf0Handle), Map.of("$h", kf1Handle));
            final String curveTools = dev.turboism.sdk.cubism.model.AnimationCurveTools.class.getName();
            final Number segVal = (Number) zeroPermSession.handleOverload(
                    curveTools,
                    "evaluateScalarSegment",
                    null,
                    List.of(Map.of("$h", kf0Handle), Map.of("$h", kf1Handle), 5.0d));
            assertEquals(0.5d, segVal.doubleValue(), 1e-6);
            final List<?> sampled = (List<?>) zeroPermSession.handleOverload(
                    curveTools, "sampleFrameStep", null, List.of(Map.of("$h", kf0Handle), Map.of("$h", kf1Handle), 5));
            assertFalse(sampled.isEmpty());
            final Number trackVal = (Number)
                    zeroPermSession.handleOverload(curveTools, "evaluateScalarTrack", null, List.of(track, 5.0d));
            assertEquals(0.5d, trackVal.doubleValue(), 1e-6);
            assertNotNull(zeroPermSession.handleOverload(
                    curveTools, "assessLoopSeamContinuity", null, List.of(track, 0, 10)));
            assertNotNull(zeroPermSession.handleOverload(
                    curveTools, "assessLoopSeamContinuity", null, List.of(track, 0, 10, 0.01d, 0.01d)));
            final Map<String, Object> loopAnchorWire = Map.of(
                    "$e",
                    dev.turboism.sdk.cubism.model.AnimationCurveTools.LoopAnchor.class.getName(),
                    "v",
                    dev.turboism.sdk.cubism.model.AnimationCurveTools.LoopAnchor.AVERAGE.name());
            assertNotNull(zeroPermSession.handleOverload(
                    curveTools, "closeScalarLoop", null, List.of(track, 0, 10, loopAnchorWire, Boolean.TRUE)));

            // 4. SettingsBinding.of instance methods
            final Map<String, Object> bindingWire = (Map<String, Object>) zeroPermSession.handleOverload(
                    dev.turboism.sdk.ui.settings.SettingsBinding.class.getName(),
                    "of",
                    null,
                    List.of(Map.of("$cb", 101), Map.of("$cb", 102)));
            final long bindingHandle = ((Number) bindingWire.get("$h")).longValue();
            assertEquals(
                    "initial",
                    zeroPermSession.handleOverload(
                            dev.turboism.sdk.ui.settings.SettingsBinding.class.getName(),
                            "read",
                            bindingHandle,
                            List.of()));
            zeroPermSession.handleOverload(
                    dev.turboism.sdk.ui.settings.SettingsBinding.class.getName(),
                    "write",
                    bindingHandle,
                    List.of("updated"));
            assertEquals("updated", bindingValue.get());

            // 5. Security boundary checks: PluginServices.builder() and PluginServices$Builder must be denied in
            // narrowed sessions
            assertThrows(
                    CubismPermissionException.class,
                    () -> zeroPermSession.handleOverload(
                            dev.turboism.sdk.plugin.PluginServices.class.getName(), "builder", null, List.of()));
            final long rawServicesBuilderHandle = handles.register(
                    OWNER_ID,
                    dev.turboism.sdk.plugin.PluginServices.builder(),
                    dev.turboism.sdk.plugin.PluginServices.Builder.class.getName());
            assertThrows(
                    CubismPermissionException.class,
                    () -> zeroPermSession.handleOverload(
                            dev.turboism.sdk.plugin.PluginServices.Builder.class.getName(),
                            "build",
                            rawServicesBuilderHandle,
                            List.of()));

            // 6. RuntimeLogReader and SettingsRegistry fail closed without matching permissions
            final long logReaderHandle = handles.register(
                    OWNER_ID,
                    dev.turboism.sdk.runtime.RuntimeLogReader.unavailable(),
                    dev.turboism.sdk.runtime.RuntimeLogReader.class.getName());
            assertThrows(
                    CubismPermissionException.class,
                    () -> zeroPermSession.handleOverload(
                            dev.turboism.sdk.runtime.RuntimeLogReader.class.getName(),
                            "snapshot",
                            logReaderHandle,
                            List.of()));
            final long settingsRegHandle = handles.register(
                    OWNER_ID,
                    dev.turboism.sdk.ui.settings.SettingsRegistry.unavailable(),
                    dev.turboism.sdk.ui.settings.SettingsRegistry.class.getName());
            assertThrows(
                    CubismPermissionException.class,
                    () -> zeroPermSession.handleOverload(
                            dev.turboism.sdk.ui.settings.SettingsRegistry.class.getName(),
                            "contribute",
                            settingsRegHandle,
                            List.of(Map.of())));
        } finally {
            scope.close();
        }
    }

    @Test
    @SuppressWarnings("unchecked")
    void narrowedSessionEnforcesPluginConfigStoreConstructorAndMethodPermissionsViaGateway() throws Exception {
        final DisposableScope scope = new DisposableScope();
        try {
            final GeneratedSdkDispatcher dispatcher = GeneratedSdkDispatcher.INSTANCE;
            final ObjectHandleRegistry handles = new ObjectHandleRegistry();
            handles.openBucket(OWNER_ID, scope);

            final PluginContext callerContext = FakePluginContext.builder()
                    .disposableScope(scope)
                    .permissions(HIGH_PRIVILEGE_PERMISSIONS.stream()
                            .map(PythonSdkGatewaySessionPermissionTest::perm)
                            .toList())
                    .build();

            final long configRegistryHandle = handles.register(
                    OWNER_ID, PluginConfigRegistry.unavailable(), PluginConfigRegistry.class.getName());
            final long scopeHandle = handles.register(OWNER_ID, scope, DisposableScope.class.getName());
            final Map<String, Object> writePolicyWire = Map.of(
                    "$e",
                    PluginConfigStore.WritePolicy.class.getName(),
                    "v",
                    PluginConfigStore.WritePolicy.DEFERRED.name());
            final Map<String, Object> keyWire = Map.of(
                    "$e",
                    PluginConfigStore.WritePolicy.class.getName(),
                    "v",
                    PluginConfigStore.WritePolicy.IMMEDIATE.name());
            final List<Object> ctorArgs = List.of(
                    PluginConfigStore.WritePolicy.class.getName(),
                    Map.of("$h", configRegistryHandle),
                    Map.of("$h", scopeHandle),
                    "sample.properties",
                    writePolicyWire,
                    Map.of("$cb", 201));

            // 1. Missing config permissions: constructor <init> must fail closed
            final PythonSdkGatewaySession noConfigSession = new PythonSdkGatewaySession(
                    OWNER_ID,
                    callerContext,
                    Set.of(PermissionIds.TURBOISM_CUBISM_MODEL_READ),
                    handles,
                    dispatcher,
                    null,
                    (cb, ctx, args) -> {},
                    Duration.ofSeconds(3));
            assertThrows(
                    CubismPermissionException.class,
                    () -> noConfigSession.handleOverload(PluginConfigStore.class.getName(), "<init>", null, ctorArgs));

            // 2. Read-only config permission: <init> and get succeed; put and flush fail closed
            final PythonSdkGatewaySession readOnlySession = new PythonSdkGatewaySession(
                    OWNER_ID,
                    callerContext,
                    Set.of(PermissionIds.TURBOISM_CONFIG_PLUGIN_READ),
                    handles,
                    dispatcher,
                    null,
                    (cb, ctx, args) -> {},
                    Duration.ofSeconds(3));
            final Map<String, Object> readStoreWire = (Map<String, Object>)
                    readOnlySession.handleOverload(PluginConfigStore.class.getName(), "<init>", null, ctorArgs);
            final long readStoreHandle = ((Number) readStoreWire.get("$h")).longValue();
            assertNull(readOnlySession.handleOverload(
                    PluginConfigStore.class.getName(), "get", readStoreHandle, List.of(keyWire)));
            assertThrows(
                    CubismPermissionException.class,
                    () -> readOnlySession.handleOverload(
                            PluginConfigStore.class.getName(), "put", readStoreHandle, List.of(keyWire, "v1")));
            assertThrows(
                    CubismPermissionException.class,
                    () -> readOnlySession.handleOverload(
                            PluginConfigStore.class.getName(), "flush", readStoreHandle, List.of()));

            // 3. Read + write config permissions: <init>, put, get, and flush all succeed
            final PythonSdkGatewaySession readWriteSession = new PythonSdkGatewaySession(
                    OWNER_ID,
                    callerContext,
                    Set.of(PermissionIds.TURBOISM_CONFIG_PLUGIN_READ, PermissionIds.TURBOISM_CONFIG_PLUGIN_WRITE),
                    handles,
                    dispatcher,
                    null,
                    (cb, ctx, args) -> {},
                    Duration.ofSeconds(3));
            final Map<String, Object> rwStoreWire = (Map<String, Object>)
                    readWriteSession.handleOverload(PluginConfigStore.class.getName(), "<init>", null, ctorArgs);
            final long rwStoreHandle = ((Number) rwStoreWire.get("$h")).longValue();
            readWriteSession.handleOverload(
                    PluginConfigStore.class.getName(), "put", rwStoreHandle, List.of(keyWire, "v2"));
            assertEquals(
                    "v2",
                    readWriteSession.handleOverload(
                            PluginConfigStore.class.getName(), "get", rwStoreHandle, List.of(keyWire)));
            readWriteSession.handleOverload(PluginConfigStore.class.getName(), "flush", rwStoreHandle, List.of());
        } finally {
            scope.close();
        }
    }

    @SuppressWarnings("unchecked")
    private static <T> T recursiveSdkStub(final Class<T> iface) {
        return (T) Proxy.newProxyInstance(iface.getClassLoader(), new Class<?>[] {iface}, (p, m, a) -> {
            if (m.getDeclaringClass() == Object.class) {
                return handleObjectMethod(p, m, a);
            }
            final Class<?> rt = m.getReturnType();
            if (rt == dev.turboism.sdk.cubism.id.ModelId.class) {
                return new dev.turboism.sdk.cubism.id.ModelId("stub-model");
            }
            if (rt == String.class) {
                return "stub";
            }
            if (rt.isEnum() && rt.getEnumConstants().length > 0) {
                return rt.getEnumConstants()[0];
            }
            if (rt.isInterface() && rt.getName().startsWith("dev.turboism.sdk.")) {
                return recursiveSdkStub(rt);
            }
            return defaultReturnValue(rt);
        });
    }

    private static Object handleObjectMethod(
            final Object proxy, final java.lang.reflect.Method method, final Object[] args) {
        return switch (method.getName()) {
            case "toString" -> proxy.getClass().getName() + "@" + Integer.toHexString(System.identityHashCode(proxy));
            case "hashCode" -> System.identityHashCode(proxy);
            case "equals" -> args != null && args.length == 1 && proxy == args[0];
            default -> null;
        };
    }

    private static Object defaultReturnValue(final Class<?> returnType) {
        if (returnType == boolean.class) {
            return false;
        }
        if (returnType == byte.class) {
            return (byte) 0;
        }
        if (returnType == short.class) {
            return (short) 0;
        }
        if (returnType == int.class) {
            return 0;
        }
        if (returnType == long.class) {
            return 0L;
        }
        if (returnType == float.class) {
            return 0.0f;
        }
        if (returnType == double.class) {
            return 0.0d;
        }
        if (returnType == char.class) {
            return '\0';
        }
        if (returnType == Optional.class) {
            return Optional.empty();
        }
        if (returnType == List.class) {
            return List.of();
        }
        if (returnType == Set.class) {
            return Set.of();
        }
        if (returnType == Map.class) {
            return Map.of();
        }
        return null;
    }

    private enum EnumWithBody {
        SPECIAL {
            @Override
            public String toString() {
                return "special";
            }
        }
    }
}
