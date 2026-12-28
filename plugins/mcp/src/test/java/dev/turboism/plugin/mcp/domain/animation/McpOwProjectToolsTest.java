package dev.turboism.plugin.mcp.domain.animation;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.turboism.plugin.mcp.domain.common.McpFileGrantDomain;
import dev.turboism.plugin.mcp.domain.common.McpToolCatalog;
import dev.turboism.plugin.mcp.transport.McpExecutionBridge;
import dev.turboism.plugin.mcp.transport.McpRequestRegistry;
import dev.turboism.sdk.cubism.CubismFacade;
import dev.turboism.sdk.cubism.owproject.OwProjectService;
import dev.turboism.sdk.cubism.owproject.OwProjectService.ProjectCapabilities;
import dev.turboism.sdk.cubism.owproject.OwProjectService.ProjectStateSnapshot;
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
import java.nio.file.Path;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.CompletableFuture;
import org.junit.jupiter.api.Test;

final class McpOwProjectToolsTest {

    @Test
    void capabilitiesReadDirtySaveAndGrantScopedSaveAsWorkEndToEnd() {
        final Fixture f = new Fixture();

        final Map<?, ?> caps = f.call(McpOwProjectTools.TOOL, Map.of("action", "capabilities"));
        assertEquals(true, caps.get("ok"));
        assertEquals(true, caps.get("saveProjectAsSupported"));

        final Map<?, ?> initial = f.call(McpOwProjectTools.TOOL, Map.of("action", "read_state"));
        assertEquals(true, initial.get("ok"));
        assertEquals("haru.model3.json", initial.get("model3JsonName"));

        final Map<?, ?> dirtied = f.call(McpOwProjectTools.TOOL, Map.of("action", "set_dirty", "dirty", true));
        assertEquals(true, dirtied.get("dirty"));

        final Map<?, ?> saved = f.call(McpOwProjectTools.TOOL, Map.of("action", "save_project"));
        assertEquals(false, saved.get("dirty"));

        final String writeGrant = f.issueGrant("save-ow-as", UserFileMode.WRITE, List.of("json"));
        final Map<?, ?> savedAs =
                f.call(McpOwProjectTools.TOOL, Map.of("action", "save_project_as", "grantId", writeGrant));
        assertEquals(true, savedAs.get("ok"));
        assertNotNull(f.service.lastSaveAsHandle);
    }

    @Test
    void rejectsUnknownActionCleanly() {
        final Fixture f = new Fixture();
        final McpToolCatalog.SchemaMismatch ex = assertThrows(
                McpToolCatalog.SchemaMismatch.class, () -> f.call(McpOwProjectTools.TOOL, Map.of("action", "bogus")));
        assertTrue(ex.getMessage().contains("action"));
    }

    private static final class Fixture {
        final FakeService service = new FakeService();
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
        final McpExecutionBridge execution = new McpExecutionBridge(directScheduler());
        final McpFileGrantDomain grants = new McpFileGrantDomain(
                userFiles, execution, Clock.fixed(Instant.parse("2026-10-24T00:00:00Z"), ZoneOffset.UTC));
        final McpOwProjectTools tools = new McpOwProjectTools(facade(service), grants, execution);
        final McpToolCatalog grantsCatalog = grants.tools();
        final McpToolCatalog projectCatalog = tools.tools();
        int handleSeq;

        Map<?, ?> call(final String toolName, final Map<String, Object> args) {
            final McpToolCatalog target = toolName.startsWith("turboism.files.") ? grantsCatalog : projectCatalog;
            return (Map<?, ?>) McpRequestRegistry.inSession("session-ow-project", () -> target.call(toolName, args))
                    .get("structuredContent");
        }

        String issueGrant(final String opId, final UserFileMode mode, final List<String> extensions) {
            final Map<String, Object> req = new LinkedHashMap<>();
            req.put("operationId", opId);
            req.put("mode", mode.name());
            req.put("allowedExtensions", extensions);
            req.put("purpose", "Test OW project save-as grant");
            call(McpFileGrantDomain.REQUEST, req);
            final FakeHandle handle = new FakeHandle("owp-" + (++handleSeq), mode);
            pendingStage.complete(
                    new UserFileRequestResult(UserFileRequestStatus.GRANTED, Optional.of(handle), Optional.empty()));
            final Map<?, ?> status = call(McpFileGrantDomain.STATUS, Map.of("operationId", opId));
            assertEquals("GRANTED", status.get("state"));
            return (String) status.get("grantId");
        }
    }

    private static CubismFacade facade(final OwProjectService svc) {
        return (CubismFacade) Proxy.newProxyInstance(
                CubismFacade.class.getClassLoader(), new Class<?>[] {CubismFacade.class}, (proxy, method, args) -> {
                    if ("owProject".equals(method.getName())) {
                        return svc;
                    }
                    throw new UnsupportedOperationException(method.getName());
                });
    }

    private static UiScheduler directScheduler() {
        return new UiScheduler() {
            @Override
            public Registration runOnUiThread(final Runnable runnable) {
                runnable.run();
                return () -> {};
            }

            @Override
            public Registration runOnUiThreadLater(final Runnable runnable, final Duration delay) {
                runnable.run();
                return () -> {};
            }
        };
    }

    private static final class FakeService implements OwProjectService {
        boolean dirty;
        String path = "/tmp/haru.model3.json";
        String name = "haru.model3.json";
        UserFileHandle lastSaveAsHandle;

        @Override
        public ProjectCapabilities capabilities() {
            return new ProjectCapabilities(true, true, true, true, "");
        }

        @Override
        public ProjectStateSnapshot readState() {
            return new ProjectStateSnapshot(true, path, name, dirty);
        }

        @Override
        public ProjectStateSnapshot saveProject() {
            this.dirty = false;
            return readState();
        }

        @Override
        public ProjectStateSnapshot saveProjectAs(final Path targetFile) {
            this.path = targetFile.toString();
            this.name = targetFile.getFileName().toString();
            this.dirty = false;
            return readState();
        }

        @Override
        public ProjectStateSnapshot saveProjectAs(final UserFileHandle targetFile) {
            this.lastSaveAsHandle = targetFile;
            this.dirty = false;
            return readState();
        }

        @Override
        public ProjectStateSnapshot setDirty(final boolean dirty) {
            this.dirty = dirty;
            return readState();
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
            return "haru_copy.model3.json";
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
}
