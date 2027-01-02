package dev.turboism.plugin.mcp.domain.animation;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.turboism.plugin.mcp.domain.common.McpFileGrantDomain;
import dev.turboism.plugin.mcp.domain.common.McpToolCatalog;
import dev.turboism.plugin.mcp.transport.McpExecutionBridge;
import dev.turboism.plugin.mcp.transport.McpRequestRegistry;
import dev.turboism.sdk.cubism.CubismFacade;
import dev.turboism.sdk.cubism.owmotion.OwMotionService;
import dev.turboism.sdk.cubism.owmotion.OwMotionService.EventMessageSnapshot;
import dev.turboism.sdk.cubism.owmotion.OwMotionService.MotionEventSnapshot;
import dev.turboism.sdk.cubism.owmotion.OwMotionService.MotionGroupSnapshot;
import dev.turboism.sdk.cubism.owmotion.OwMotionService.MotionPreviewState;
import dev.turboism.sdk.cubism.owmotion.OwMotionService.MotionSettingsUpdateRequest;
import dev.turboism.sdk.cubism.owmotion.OwMotionService.MotionSnapshot;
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
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.CompletableFuture;
import org.junit.jupiter.api.Test;

final class McpOwMotionToolsTest {

    @Test
    void grantScopedImportAudioAndPreviewOperationsWorkEndToEnd() {
        final Fixture f = new Fixture();

        final Map<?, ?> groups = f.call(McpOwMotionTools.TOOL, Map.of("action", "list_groups"));
        assertEquals(true, groups.get("ok"));
        assertEquals(1, ((List<?>) groups.get("groups")).size());

        final String importGrant = f.issueGrant("imp-motion", UserFileMode.READ, List.of("json"));
        final Map<?, ?> imported =
                f.call(McpOwMotionTools.TOOL, Map.of("action", "import", "groupName", "Tap", "grantId", importGrant));
        assertEquals(true, imported.get("ok"));
        assertEquals(1, f.service.importHandleCount);

        final String audioGrant = f.issueGrant("bind-audio", UserFileMode.READ, List.of("wav"));
        final Map<?, ?> bound = f.call(
                McpOwMotionTools.TOOL, Map.of("action", "bind_audio", "motionId", "Idle_0", "grantId", audioGrant));
        assertEquals(true, bound.get("ok"));
        assertEquals(1, f.service.bindAudioHandleCount);

        final Map<?, ?> updated = f.call(
                McpOwMotionTools.TOOL,
                Map.of("action", "update_settings", "motionId", "Idle_0", "loop", true, "fadeInOverrideMs", 120));
        assertEquals(true, updated.get("ok"));
        assertEquals(true, ((Map<?, ?>) updated.get("motion")).get("loop"));

        final Map<?, ?> played = f.call(McpOwMotionTools.TOOL, Map.of("action", "preview_play", "motionId", "Idle_0"));
        assertEquals(true, played.get("ok"));
        assertEquals(true, played.get("playing"));

        final Map<?, ?> stopped = f.call(McpOwMotionTools.TOOL, Map.of("action", "preview_stop"));
        assertEquals(true, stopped.get("ok"));
        assertEquals(false, stopped.get("playing"));

        final Map<?, ?> events = f.call(McpOwMotionTools.TOOL, Map.of("action", "list_events", "motionId", "Idle_0"));
        assertEquals(true, events.get("ok"));
        assertEquals(1, ((List<?>) events.get("events")).size());
    }

    @Test
    void rejectsMissingOrRawPathFileArguments() {
        final Fixture f = new Fixture();
        org.junit.jupiter.api.Assertions.assertThrows(
                McpToolCatalog.SchemaMismatch.class,
                () -> f.call(
                        McpOwMotionTools.TOOL, Map.of("action", "import", "groupName", "Idle", "path", "/etc/passwd")));

        final Map<?, ?> noAudioGrant =
                f.call(McpOwMotionTools.TOOL, Map.of("action", "bind_audio", "motionId", "Idle_0"));
        assertFalse(Boolean.TRUE.equals(noAudioGrant.get("ok")));
        assertTrue(String.valueOf(noAudioGrant.get("message")).contains("grantId"));
    }

    @Test
    void importHostFailureSurfacesAsErrorEnvelopeWithHostStatus() {
        final Fixture f = new Fixture();
        f.service.importFailureStatus = "FAILED_INVALID_FILE";
        final String grantId = f.issueGrant("imp-motion-rejected", UserFileMode.READ, List.of("json"));

        final Map<?, ?> failed =
                f.call(McpOwMotionTools.TOOL, Map.of("action", "import", "groupName", "Tap", "grantId", grantId));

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
        final McpOwMotionTools tools = new McpOwMotionTools(facade(service), grants, execution);
        final McpToolCatalog grantsCatalog = grants.tools();
        final McpToolCatalog motionCatalog = tools.tools();
        int handleSeq;

        Map<?, ?> call(final String toolName, final Map<String, Object> args) {
            final McpToolCatalog target = toolName.startsWith("turboism.files.") ? grantsCatalog : motionCatalog;
            return (Map<?, ?>) McpRequestRegistry.inSession("session-motion", () -> target.call(toolName, args))
                    .get("structuredContent");
        }

        String issueGrant(final String opId, final UserFileMode mode, final List<String> extensions) {
            final Map<String, Object> req = new LinkedHashMap<>();
            req.put("operationId", opId);
            req.put("mode", mode.name());
            req.put("allowedExtensions", extensions);
            req.put("purpose", "Test OW motion grant");
            call(McpFileGrantDomain.REQUEST, req);
            final FakeHandle handle = new FakeHandle("mh-" + (++handleSeq), mode);
            pendingStage.complete(
                    new UserFileRequestResult(UserFileRequestStatus.GRANTED, Optional.of(handle), Optional.empty()));
            final Map<?, ?> status = call(McpFileGrantDomain.STATUS, Map.of("operationId", opId));
            assertEquals("GRANTED", status.get("state"));
            return (String) status.get("grantId");
        }

        private static CubismFacade facade(final OwMotionService svc) {
            return (CubismFacade) Proxy.newProxyInstance(
                    CubismFacade.class.getClassLoader(), new Class<?>[] {CubismFacade.class}, (proxy, method, args) -> {
                        if ("owMotions".equals(method.getName())) {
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

    private static final class FakeService implements OwMotionService {
        private final Map<String, MotionSnapshot> motions = new LinkedHashMap<>();
        int importHandleCount;
        int bindAudioHandleCount;
        String importFailureStatus;

        FakeService() {
            motions.put(
                    "Idle_0",
                    new MotionSnapshot(
                            "Idle_0",
                            "Idle_0",
                            "Idle",
                            "idle.motion3.json",
                            2.0f,
                            false,
                            false,
                            500,
                            500,
                            null,
                            null,
                            "",
                            List.of(new MotionEventSnapshot(250, "blink"))));
        }

        @Override
        public List<MotionGroupSnapshot> listGroups() {
            return List.of(new MotionGroupSnapshot("Idle", new ArrayList<>(motions.keySet())));
        }

        @Override
        public List<MotionSnapshot> listMotions() {
            return new ArrayList<>(motions.values());
        }

        @Override
        public List<MotionSnapshot> listMotions(final String groupName) {
            return new ArrayList<>(motions.values());
        }

        @Override
        public MotionSnapshot motion(final String motionId) {
            return motions.get(motionId);
        }

        @Override
        public MotionSnapshot importMotion(final String groupName, final Path sourceFile) {
            throw new AssertionError("MCP must not call Path overload");
        }

        @Override
        public MotionSnapshot importMotion(final String groupName, final UserFileHandle sourceFile) {
            importHandleCount++;
            if (importFailureStatus != null) {
                throw new IllegalStateException("Import motion " + sourceFile.displayName()
                        + " was rejected by Cubism with host status " + importFailureStatus
                        + "; no file was imported and the OW project was left unchanged.");
            }
            final MotionSnapshot added = new MotionSnapshot(
                    "Imported_0",
                    "Imported_0",
                    groupName,
                    sourceFile.displayName(),
                    1.0f,
                    false,
                    false,
                    500,
                    500,
                    null,
                    null,
                    "",
                    List.of());
            motions.put(added.id(), added);
            return added;
        }

        @Override
        public MotionSnapshot assignGroup(final String motionId, final String targetGroupName) {
            return motions.get(motionId);
        }

        @Override
        public MotionSnapshot updateMotionSettings(final MotionSettingsUpdateRequest request) {
            final MotionSnapshot prev = motions.get(request.motionId());
            final MotionSnapshot updated = new MotionSnapshot(
                    prev.id(),
                    prev.name(),
                    prev.groupName(),
                    prev.filePath(),
                    prev.durationSeconds(),
                    request.loop() != null ? request.loop() : prev.loop(),
                    prev.fadeInAvailableInLoop(),
                    prev.fadeInMs(),
                    prev.fadeOutMs(),
                    request.fadeInOverrideMs() != null ? request.fadeInOverrideMs() : prev.fadeInOverrideMs(),
                    prev.fadeOutOverrideMs(),
                    prev.soundFilePath(),
                    prev.events());
            motions.put(updated.id(), updated);
            return updated;
        }

        @Override
        public MotionSnapshot bindAudio(final String motionId, final Path audioFile) {
            throw new AssertionError("MCP must not call Path overload");
        }

        @Override
        public MotionSnapshot bindAudio(final String motionId, final UserFileHandle audioFile) {
            bindAudioHandleCount++;
            return motions.get(motionId);
        }

        @Override
        public MotionSnapshot clearAudio(final String motionId) {
            return motions.get(motionId);
        }

        @Override
        public List<MotionSnapshot> deleteMotion(final String motionId) {
            motions.remove(motionId);
            return listMotions(null);
        }

        @Override
        public MotionPreviewState previewPlay(final String motionId) {
            return new MotionPreviewState(
                    true, motionId, motions.get(motionId).events(), List.of(new EventMessageSnapshot("blink", 100L)));
        }

        @Override
        public MotionPreviewState previewStop() {
            return new MotionPreviewState(false, "", List.of(), List.of());
        }

        @Override
        public List<MotionEventSnapshot> listEvents(final String motionId) {
            return motions.get(motionId).events();
        }

        @Override
        public List<EventMessageSnapshot> recentEventMessages() {
            return List.of(new EventMessageSnapshot("blink", 100L));
        }
    }
}
