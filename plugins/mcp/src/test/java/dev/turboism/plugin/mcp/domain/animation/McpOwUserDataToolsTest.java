package dev.turboism.plugin.mcp.domain.animation;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.turboism.plugin.mcp.domain.common.McpFileGrantDomain;
import dev.turboism.plugin.mcp.domain.common.McpToolCatalog;
import dev.turboism.plugin.mcp.transport.McpExecutionBridge;
import dev.turboism.plugin.mcp.transport.McpRequestRegistry;
import dev.turboism.sdk.cubism.CubismFacade;
import dev.turboism.sdk.cubism.owuserdata.OwUserDataService;
import dev.turboism.sdk.cubism.owuserdata.OwUserDataService.UserDataEntrySnapshot;
import dev.turboism.sdk.cubism.owuserdata.OwUserDataService.UserDataSnapshot;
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

final class McpOwUserDataToolsTest {

    @Test
    void listGrantScopedImportAndUnloadWorkEndToEnd() {
        final Fixture f = new Fixture();

        final Map<?, ?> initial = f.call(McpOwUserDataTools.TOOL, Map.of("action", "list"));
        assertEquals(true, initial.get("ok"));
        assertEquals(false, initial.get("loaded"));

        final String grantId = f.issueGrant("imp-ud", UserFileMode.READ, List.of("json"));
        final Map<?, ?> imported = f.call(McpOwUserDataTools.TOOL, Map.of("action", "import", "grantId", grantId));
        assertEquals(true, imported.get("ok"));
        assertEquals(1, f.service.importHandleCount);
        assertEquals(true, imported.get("loaded"));

        final Map<?, ?> unloaded = f.call(McpOwUserDataTools.TOOL, Map.of("action", "unload"));
        assertEquals(true, unloaded.get("ok"));
        assertEquals(false, unloaded.get("loaded"));
    }

    @Test
    void rejectsImportWithoutGrantId() {
        final Fixture f = new Fixture();
        org.junit.jupiter.api.Assertions.assertThrows(
                McpToolCatalog.SchemaMismatch.class,
                () -> f.call(McpOwUserDataTools.TOOL, Map.of("action", "import", "path", "/tmp/evil.userdata3.json")));
        final Map<?, ?> missingGrant = f.call(McpOwUserDataTools.TOOL, Map.of("action", "import"));
        assertFalse(Boolean.TRUE.equals(missingGrant.get("ok")));
        assertTrue(String.valueOf(missingGrant.get("message")).contains("grantId"));
    }

    @Test
    void importHostFailureSurfacesAsErrorEnvelopeWithHostStatus() {
        final Fixture f = new Fixture();
        f.service.importFailureStatus = "FAILED_INVALID_FILE";
        final String grantId = f.issueGrant("imp-ud-rejected", UserFileMode.READ, List.of("json"));

        final Map<?, ?> failed = f.call(McpOwUserDataTools.TOOL, Map.of("action", "import", "grantId", grantId));

        assertFalse(Boolean.TRUE.equals(failed.get("ok")));
        final String message = String.valueOf(failed.get("message"));
        assertTrue(message.contains("host status FAILED_INVALID_FILE"), message);
        assertEquals(1, f.service.importHandleCount);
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
        final McpExecutionBridge execution = new McpExecutionBridge(directScheduler());
        final McpFileGrantDomain grants = new McpFileGrantDomain(
                userFiles, execution, Clock.fixed(Instant.parse("2026-10-24T00:00:00Z"), ZoneOffset.UTC));
        final McpOwUserDataTools tools = new McpOwUserDataTools(facade(service), grants, execution);
        final McpToolCatalog grantsCatalog = grants.tools();
        final McpToolCatalog udCatalog = tools.tools();
        int handleSeq;

        Map<?, ?> call(final String toolName, final Map<String, Object> args) {
            final McpToolCatalog target = toolName.startsWith("turboism.files.") ? grantsCatalog : udCatalog;
            return (Map<?, ?>) McpRequestRegistry.inSession("session-userdata", () -> target.call(toolName, args))
                    .get("structuredContent");
        }

        String issueGrant(final String opId, final UserFileMode mode, final List<String> extensions) {
            final Map<String, Object> req = new LinkedHashMap<>();
            req.put("operationId", opId);
            req.put("mode", mode.name());
            req.put("allowedExtensions", extensions);
            req.put("purpose", "Test OW userdata grant");
            call(McpFileGrantDomain.REQUEST, req);
            final FakeHandle handle = new FakeHandle("uh-" + (++handleSeq), mode);
            pendingStage.complete(
                    new UserFileRequestResult(UserFileRequestStatus.GRANTED, Optional.of(handle), Optional.empty()));
            final Map<?, ?> status = call(McpFileGrantDomain.STATUS, Map.of("operationId", opId));
            assertEquals("GRANTED", status.get("state"));
            return (String) status.get("grantId");
        }

        private static CubismFacade facade(final OwUserDataService svc) {
            return (CubismFacade) Proxy.newProxyInstance(
                    CubismFacade.class.getClassLoader(), new Class<?>[] {CubismFacade.class}, (proxy, method, args) -> {
                        if ("owUserData".equals(method.getName())) {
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

    private static final class FakeService implements OwUserDataService {
        private UserDataSnapshot current = new UserDataSnapshot(false, "", List.of());
        int importHandleCount;
        String importFailureStatus;

        @Override
        public UserDataSnapshot listUserData() {
            return current;
        }

        @Override
        public UserDataSnapshot importUserData(final Path sourceFile) {
            throw new AssertionError("MCP must not call Path overload");
        }

        @Override
        public UserDataSnapshot importUserData(final UserFileHandle sourceFile) {
            importHandleCount++;
            if (importFailureStatus != null) {
                throw new IllegalStateException("Import UserData " + sourceFile.displayName()
                        + " was rejected by Cubism with host status " + importFailureStatus
                        + "; no file was imported and the OW project was left unchanged.");
            }
            current = new UserDataSnapshot(
                    true,
                    sourceFile.displayName(),
                    List.of(new UserDataEntrySnapshot("ArtMesh", "D_EYE", "highlight")));
            return current;
        }

        @Override
        public UserDataSnapshot unloadUserData() {
            current = new UserDataSnapshot(false, "", List.of());
            return current;
        }
    }
}
