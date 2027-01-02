package dev.turboism.plugin.mcp.domain.animation;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.turboism.plugin.mcp.domain.common.McpFileGrantDomain;
import dev.turboism.plugin.mcp.domain.common.McpToolCatalog;
import dev.turboism.plugin.mcp.support.McpWriteAdmission;
import dev.turboism.plugin.mcp.transport.McpExecutionBridge;
import dev.turboism.plugin.mcp.transport.McpRequestRegistry;
import dev.turboism.sdk.cubism.CubismFacade;
import dev.turboism.sdk.cubism.owmodelsettings.OwModelSettingsService;
import dev.turboism.sdk.cubism.owmodelsettings.OwModelSettingsService.ModelSettingsCapabilities;
import dev.turboism.sdk.cubism.owmodelsettings.OwModelSettingsService.ModelSettingsSnapshot;
import dev.turboism.sdk.cubism.owmodelsettings.OwModelSettingsService.ModelSettingsUpdateRequest;
import dev.turboism.sdk.cubism.owmodelsettings.OwModelSettingsService.PartSettingSnapshot;
import dev.turboism.sdk.cubism.owmodelsettings.OwModelSettingsService.PhysicsApplyResult;
import dev.turboism.sdk.cubism.owmodelsettings.OwModelSettingsService.PhysicsSettingsSnapshot;
import dev.turboism.sdk.cubism.owmodelsettings.OwModelSettingsService.TextureEdgeColorExtendRequest;
import dev.turboism.sdk.cubism.owmodelsettings.OwModelSettingsService.TextureEdgeColorExtendResult;
import dev.turboism.sdk.cubism.owmodelsettings.OwModelSettingsService.TextureEntrySnapshot;
import dev.turboism.sdk.cubism.owmodelsettings.OwModelSettingsService.TextureSettingsSnapshot;
import dev.turboism.sdk.cubism.owmodelsettings.OwModelSettingsService.TextureSettingsUpdateRequest;
import dev.turboism.sdk.plugin.Registration;
import dev.turboism.sdk.ui.UiScheduler;
import dev.turboism.sdk.ui.UserFileAccessService;
import dev.turboism.sdk.ui.UserFileHandle;
import dev.turboism.sdk.ui.UserFileHandleState;
import dev.turboism.sdk.ui.UserFileLifetime;
import dev.turboism.sdk.ui.UserFileMode;
import dev.turboism.sdk.ui.UserFileRequestResult;
import dev.turboism.sdk.ui.UserFileRequestStatus;
import java.lang.reflect.Proxy;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.CancellationException;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.Test;

final class McpOwModelSettingsToolsTest {

    @Test
    void capabilitiesPhysicsModelAndGrantScopedTextureReplacementWorkEndToEnd() {
        final Fixture f = new Fixture();

        final Map<?, ?> caps = f.call(McpOwModelSettingsTools.TOOL, Map.of("action", "capabilities"));
        assertEquals(true, caps.get("ok"));
        assertEquals(true, caps.get("textureSettingsSupported"));
        assertEquals(true, caps.get("edgeColorExtensionSupported"));

        final Map<?, ?> physics = f.call(McpOwModelSettingsTools.TOOL, Map.of("action", "read_physics"));
        assertEquals(true, physics.get("ok"));
        assertEquals(60, physics.get("fps"));

        final Map<?, ?> applied =
                f.call(McpOwModelSettingsTools.TOOL, Map.of("action", "apply_physics", "deltaTimeSeconds", 0.016));
        assertEquals(true, applied.get("ok"));
        assertEquals(true, applied.get("applied"));

        final Map<?, ?> modelUpdated = f.call(
                McpOwModelSettingsTools.TOOL,
                Map.of(
                        "action",
                        "update_model",
                        "useOldBezier",
                        true,
                        "partUpdates",
                        List.of(Map.of("partId", "PartHead", "opacity", 0.5))));
        assertEquals(true, modelUpdated.get("ok"));
        assertEquals(true, modelUpdated.get("useOldBezier"));

        final String texGrant = f.issueGrant("rep-tex", UserFileMode.READ, List.of("png"));
        final Map<?, ?> texUpdated = f.call(
                McpOwModelSettingsTools.TOOL,
                Map.of("action", "update_textures", "textureIndex", 0, "grantId", texGrant));
        assertEquals(true, texUpdated.get("ok"));
        assertNotNull(f.service.lastReplacementHandle);

        final Map<?, ?> edgeDefault =
                f.call(McpOwModelSettingsTools.TOOL, Map.of("action", "extend_texture_edge_color", "textureIndex", 0));
        assertEquals(true, edgeDefault.get("ok"));
        assertEquals(true, edgeDefault.get("supported"));
        assertEquals(8, edgeDefault.get("extendPixels"));
        assertEquals(true, edgeDefault.get("reloadedGpuTexture"));
        assertEquals(8, f.service.lastExtendPixels);

        final Map<?, ?> edgeCustom = f.call(
                McpOwModelSettingsTools.TOOL,
                Map.of("action", "extend_texture_edge_color", "textureIndex", 0, "extendPixels", 16));
        assertEquals(true, edgeCustom.get("ok"));
        assertEquals(16, edgeCustom.get("extendPixels"));
        assertEquals(16, f.service.lastExtendPixels);

        f.service.edgeColorSupported = false;
        final Map<?, ?> edgeDegraded =
                f.call(McpOwModelSettingsTools.TOOL, Map.of("action", "extend_texture_edge_color", "textureIndex", 0));
        assertEquals(true, edgeDegraded.get("ok"));
        assertEquals(false, edgeDegraded.get("supported"));
        assertEquals(false, edgeDegraded.get("reloadedGpuTexture"));
    }

    @Test
    void textureUpdateAndEdgeColorUseDirectDispatchWithoutUiSchedulerWrapper() {
        final Fixture f = new Fixture();

        // Confirm UI-bound actions still route through uiScheduler.
        f.uiDispatchCount.set(0);
        final Map<?, ?> caps = f.call(McpOwModelSettingsTools.TOOL, Map.of("action", "capabilities"));
        assertEquals(true, caps.get("ok"));
        assertEquals(1, f.uiDispatchCount.get());

        // Heavy texture actions must execute via execution.direct without uiScheduler.runOnUiThread.
        final String texGrant = f.issueGrant("direct-tex", UserFileMode.READ, List.of("png"));
        final FakeHandle grantedHandle = f.lastIssuedHandle;
        f.uiDispatchCount.set(0);

        final Map<?, ?> texWithGrant = f.call(
                McpOwModelSettingsTools.TOOL,
                Map.of("action", "update_textures", "textureIndex", 0, "grantId", texGrant));
        assertEquals(true, texWithGrant.get("ok"));
        assertEquals(0, f.uiDispatchCount.get());
        assertEquals(UserFileHandleState.REVOKED, grantedHandle.state());

        final Map<?, ?> texMipmapOnly =
                f.call(McpOwModelSettingsTools.TOOL, Map.of("action", "update_textures", "mipmapEnabled", true));
        assertEquals(true, texMipmapOnly.get("ok"));
        assertEquals(0, f.uiDispatchCount.get());

        final Map<?, ?> edgeColor =
                f.call(McpOwModelSettingsTools.TOOL, Map.of("action", "extend_texture_edge_color", "textureIndex", 0));
        assertEquals(true, edgeColor.get("ok"));
        assertEquals(0, f.uiDispatchCount.get());
    }

    @Test
    void directTextureActionsRespectCancellationWriteAdmissionAndReleaseFileLease() {
        final Fixture f = new Fixture();
        final McpRequestRegistry requests = new McpRequestRegistry();

        // 1. Pre-cancelled request must abort before calling service.
        final String cancelGrant = f.issueGrant("cancel-tex", UserFileMode.READ, List.of("png"));
        f.service.lastReplacementHandle = null;
        f.service.lastExtendPixels = 0;
        try (McpRequestRegistry.Scope ignored = requests.enter("session-ms", 101)) {
            assertTrue(requests.cancel("session-ms", 101));
            assertThrows(
                    CancellationException.class,
                    () -> f.settingsCatalog.call(
                            McpOwModelSettingsTools.TOOL,
                            Map.of("action", "update_textures", "textureIndex", 0, "grantId", cancelGrant)));
            assertThrows(
                    CancellationException.class,
                    () -> f.settingsCatalog.call(
                            McpOwModelSettingsTools.TOOL,
                            Map.of("action", "extend_texture_edge_color", "textureIndex", 0)));
        }
        assertNull(f.service.lastReplacementHandle);
        assertEquals(0, f.service.lastExtendPixels);

        // 2. Active McpWriteAdmission guard must still run on direct paths and release lease on denial.
        final String admissionGrant = f.issueGrant("admit-tex", UserFileMode.READ, List.of("png"));
        final FakeHandle admissionHandle = f.lastIssuedHandle;
        final AtomicInteger admissionChecks = new AtomicInteger();
        final Map<?, ?> deniedUpdate = McpWriteAdmission.scoped(
                () -> {
                    admissionChecks.incrementAndGet();
                    throw new IllegalStateException("write-admission-denied");
                },
                () -> f.call(
                        McpOwModelSettingsTools.TOOL,
                        Map.of("action", "update_textures", "textureIndex", 0, "grantId", admissionGrant)));
        final Map<?, ?> deniedEdge = McpWriteAdmission.scoped(
                () -> {
                    admissionChecks.incrementAndGet();
                    throw new IllegalStateException("write-admission-denied");
                },
                () -> f.call(
                        McpOwModelSettingsTools.TOOL,
                        Map.of("action", "extend_texture_edge_color", "textureIndex", 0)));
        assertEquals(2, admissionChecks.get());
        assertEquals(false, deniedUpdate.get("ok"));
        assertEquals(false, deniedEdge.get("ok"));
        assertNull(f.service.lastReplacementHandle);
        assertEquals(0, f.service.lastExtendPixels);
        assertEquals(UserFileHandleState.REVOKED, admissionHandle.state());

        // 3. Service exception must still release the file lease.
        final String failureGrant = f.issueGrant("fail-tex", UserFileMode.READ, List.of("png"));
        final FakeHandle failureHandle = f.lastIssuedHandle;
        f.service.failNextUpdate = true;
        final Map<?, ?> failedUpdate = f.call(
                McpOwModelSettingsTools.TOOL,
                Map.of("action", "update_textures", "textureIndex", 0, "grantId", failureGrant));
        assertFalse(Boolean.TRUE.equals(failedUpdate.get("ok")));
        assertEquals(UserFileHandleState.REVOKED, failureHandle.state());
    }

    private static final class Fixture {
        public final FakeService service = new FakeService();
        CompletableFuture<UserFileRequestResult> pendingStage;
        final UserFileAccessService userFiles = (UserFileAccessService) Proxy.newProxyInstance(
                UserFileAccessService.class.getClassLoader(),
                new Class<?>[] {UserFileAccessService.class},
                (proxy, method, args) -> {
                    if ("isAvailable".equals(method.getName())) {
                        return true;
                    }
                    if ("request".equals(method.getName())) {
                        pendingStage = new CompletableFuture<>();
                        return pendingStage;
                    }
                    if ("activeHandles".equals(method.getName())) {
                        return List.of();
                    }
                    throw new AssertionError("Unexpected UserFileAccessService call: " + method.getName());
                });
        final AtomicInteger uiDispatchCount = new AtomicInteger();
        final McpExecutionBridge execution = new McpExecutionBridge(directScheduler(uiDispatchCount));
        final McpFileGrantDomain grants = new McpFileGrantDomain(
                userFiles, execution, Clock.fixed(Instant.parse("2026-10-24T00:00:00Z"), ZoneOffset.UTC));
        final McpOwModelSettingsTools tools = new McpOwModelSettingsTools(facade(service), grants, execution);
        final McpToolCatalog grantsCatalog = grants.tools();
        final McpToolCatalog settingsCatalog = tools.tools();
        int handleSeq;
        FakeHandle lastIssuedHandle;

        Map<?, ?> call(final String toolName, final Map<String, Object> args) {
            final McpToolCatalog target = toolName.startsWith("turboism.files.") ? grantsCatalog : settingsCatalog;
            return (Map<?, ?>) McpRequestRegistry.inSession("session-ms", () -> target.call(toolName, args))
                    .get("structuredContent");
        }

        String issueGrant(final String opId, final UserFileMode mode, final List<String> extensions) {
            final Map<String, Object> req = new LinkedHashMap<>();
            req.put("operationId", opId);
            req.put("mode", mode.name());
            req.put("allowedExtensions", extensions);
            req.put("purpose", "Test OW model settings grant");
            call(McpFileGrantDomain.REQUEST, req);
            final FakeHandle handle = new FakeHandle("th-" + (++handleSeq), mode);
            lastIssuedHandle = handle;
            pendingStage.complete(
                    new UserFileRequestResult(UserFileRequestStatus.GRANTED, Optional.of(handle), Optional.empty()));
            final Map<?, ?> status = call(McpFileGrantDomain.STATUS, Map.of("operationId", opId));
            assertEquals("GRANTED", status.get("state"));
            return (String) status.get("grantId");
        }

        private static CubismFacade facade(final OwModelSettingsService svc) {
            return (CubismFacade) Proxy.newProxyInstance(
                    CubismFacade.class.getClassLoader(), new Class<?>[] {CubismFacade.class}, (proxy, method, args) -> {
                        if ("owModelSettings".equals(method.getName())) {
                            return svc;
                        }
                        throw new UnsupportedOperationException(method.getName());
                    });
        }

        private static UiScheduler directScheduler(final AtomicInteger uiDispatchCount) {
            return new UiScheduler() {
                @Override
                public Registration runOnUiThread(final Runnable runnable) {
                    uiDispatchCount.incrementAndGet();
                    runnable.run();
                    return () -> {};
                }

                @Override
                public Registration runOnUiThreadLater(final Runnable runnable, final Duration delay) {
                    uiDispatchCount.incrementAndGet();
                    runnable.run();
                    return () -> {};
                }
            };
        }
    }

    private static final class FakeHandle implements UserFileHandle {
        private final String id;
        private final UserFileMode mode;
        private UserFileHandleState state = UserFileHandleState.ACTIVE;

        FakeHandle(final String id, final UserFileMode mode) {
            this.id = id;
            this.mode = mode;
        }

        @Override
        public String id() {
            return id;
        }

        @Override
        public String displayName() {
            return id;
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
            return state;
        }

        @Override
        public void revoke() {
            state = UserFileHandleState.REVOKED;
        }

        @Override
        public void close() {
            revoke();
        }
    }

    private static final class FakeService implements OwModelSettingsService {
        private boolean useOldBezier;
        boolean edgeColorSupported = true;
        boolean failNextUpdate;
        int lastExtendPixels;
        UserFileHandle lastReplacementHandle;

        @Override
        public ModelSettingsCapabilities capabilities() {
            return new ModelSettingsCapabilities(
                    true, true, true, true, edgeColorSupported ? "" : "unsupported", edgeColorSupported);
        }

        @Override
        public PhysicsSettingsSnapshot readPhysics() {
            return new PhysicsSettingsSnapshot(true, "model.physics3.json", 60, 1, List.of("PhysicsSetting1"));
        }

        @Override
        public PhysicsApplyResult applyPhysicsToModel(final float deltaTimeSeconds) {
            return new PhysicsApplyResult(true, deltaTimeSeconds, 60);
        }

        @Override
        public ModelSettingsSnapshot readModelSettings() {
            return new ModelSettingsSnapshot(
                    "model.moc3",
                    2048,
                    2048,
                    useOldBezier,
                    List.of(new PartSettingSnapshot("PartHead", "Head", 0.5f)),
                    List.of(new TextureEntrySnapshot(0, "tex_00.png")),
                    true);
        }

        @Override
        public ModelSettingsSnapshot updateModelSettings(final ModelSettingsUpdateRequest request) {
            if (request.useOldBezier() != null) {
                useOldBezier = request.useOldBezier();
            }
            return readModelSettings();
        }

        @Override
        public TextureSettingsSnapshot readTextureSettings() {
            return new TextureSettingsSnapshot(true, "", List.of(new TextureEntrySnapshot(0, "tex_00.png")));
        }

        @Override
        public TextureSettingsSnapshot updateTextureSettings(final TextureSettingsUpdateRequest request) {
            if (failNextUpdate) {
                failNextUpdate = false;
                throw new IllegalStateException("synthetic texture update failure");
            }
            lastReplacementHandle = request.replacementTexture();
            return new TextureSettingsSnapshot(
                    true,
                    "",
                    List.of(new TextureEntrySnapshot(
                            0, lastReplacementHandle == null ? "tex_00.png" : lastReplacementHandle.displayName())));
        }

        @Override
        public TextureEdgeColorExtendResult extendTextureEdgeColor(final TextureEdgeColorExtendRequest request) {
            lastExtendPixels = request.effectiveExtendPixels();
            if (!edgeColorSupported) {
                return new TextureEdgeColorExtendResult(
                        false,
                        "Native texture edge-color extension is not available in Cubism 5.0.00..5.0.02.",
                        request.textureIndex(),
                        "",
                        request.effectiveExtendPixels(),
                        false);
            }
            return new TextureEdgeColorExtendResult(
                    true, "", request.textureIndex(), "tex_00.png", request.effectiveExtendPixels(), true);
        }
    }
}
