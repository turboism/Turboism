package dev.turboism.plugin.mcp.domain.animation;

import static org.junit.jupiter.api.Assertions.*;

import dev.turboism.plugin.mcp.domain.common.McpFileGrantDomain;
import dev.turboism.plugin.mcp.domain.common.McpToolCatalog;
import dev.turboism.plugin.mcp.transport.McpExecutionBridge;
import dev.turboism.plugin.mcp.transport.McpRequestRegistry;
import dev.turboism.sdk.cubism.CubismFacade;
import dev.turboism.sdk.cubism.expressionpose.NativeExpressionPoseService;
import dev.turboism.sdk.cubism.expressionpose.NativeExpressionPoseService.BlendMode;
import dev.turboism.sdk.cubism.expressionpose.NativeExpressionPoseService.ExpressionParameterSnapshot;
import dev.turboism.sdk.cubism.expressionpose.NativeExpressionPoseService.ExpressionSnapshot;
import dev.turboism.sdk.cubism.expressionpose.NativeExpressionPoseService.ExpressionUpdateRequest;
import dev.turboism.sdk.cubism.expressionpose.NativeExpressionPoseService.PoseGroupSnapshot;
import dev.turboism.sdk.cubism.expressionpose.NativeExpressionPoseService.PosePartRowSnapshot;
import dev.turboism.sdk.cubism.expressionpose.NativeExpressionPoseService.PoseSnapshot;
import dev.turboism.sdk.cubism.expressionpose.NativeExpressionPoseService.PoseUpdateRequest;
import dev.turboism.sdk.cubism.expressionpose.NativeExpressionPoseService.ViewerWindowState;
import dev.turboism.sdk.plugin.Registration;
import dev.turboism.sdk.ui.UiScheduler;
import dev.turboism.sdk.ui.UserFileAccessService;
import dev.turboism.sdk.ui.UserFileHandle;
import dev.turboism.sdk.ui.UserFileHandleState;
import dev.turboism.sdk.ui.UserFileLifetime;
import dev.turboism.sdk.ui.UserFileMode;
import dev.turboism.sdk.ui.UserFileRequest;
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

final class McpExpressionPoseToolsTest {

    @Test
    void windowLifecycleAndCapabilityScopedProjectOperationsWorkEndToEnd() {
        final Fixture f = new Fixture();

        final Map<String, Object> closed = f.call(McpExpressionPoseTools.WINDOW, Map.of("action", "read_state"));
        assertEquals(true, closed.get("ok"));
        assertEquals(false, map(closed.get("window")).get("open"));

        final Map<String, Object> opened = f.call(McpExpressionPoseTools.WINDOW, Map.of("action", "open"));
        assertEquals(true, opened.get("ok"));
        assertEquals(true, map(opened.get("window")).get("open"));

        final String openGrant = f.issueGrant("open-proj", UserFileMode.READ, List.of("json"));
        final Map<String, Object> openedProject =
                f.call(McpExpressionPoseTools.WINDOW, Map.of("action", "open_project", "grantId", openGrant));
        assertEquals(true, openedProject.get("ok"));
        assertEquals(true, map(openedProject.get("window")).get("projectLoaded"));
        assertEquals(1, f.service.openProjectHandleCount);

        final Map<String, Object> saved = f.call(McpExpressionPoseTools.WINDOW, Map.of("action", "save_project"));
        assertEquals(true, saved.get("ok"));
        assertEquals(1, f.service.saveProjectCount);

        final String saveAsGrant = f.issueGrant("save-proj", UserFileMode.WRITE, List.of("json"));
        final Map<String, Object> savedAs =
                f.call(McpExpressionPoseTools.WINDOW, Map.of("action", "save_project_as", "grantId", saveAsGrant));
        assertEquals(true, savedAs.get("ok"));
        assertEquals(1, f.service.saveProjectAsHandleCount);

        final Map<String, Object> previewed =
                f.call(McpExpressionPoseTools.WINDOW, Map.of("action", "preview_expression", "name", "Smile"));
        assertEquals(true, previewed.get("ok"));
        assertEquals("Smile", map(previewed.get("window")).get("activeExpressionName"));

        final Map<String, Object> synced = f.call(McpExpressionPoseTools.WINDOW, Map.of("action", "sync_pose_preview"));
        assertEquals(true, synced.get("ok"));
        assertEquals(1, f.service.syncPoseCount);

        final Map<String, Object> closeResult = f.call(McpExpressionPoseTools.WINDOW, Map.of("action", "close"));
        assertEquals(true, closeResult.get("ok"));
        assertEquals(false, map(closeResult.get("window")).get("open"));
    }

    @Test
    void expressionsLifecycleSupportsCreateImportUpdateSaveSaveToAndDelete() {
        final Fixture f = new Fixture();
        f.service.open = true;
        f.service.projectLoaded = true;

        final Map<String, Object> created = f.call(
                McpExpressionPoseTools.EXPRESSIONS,
                Map.of("action", "create", "name", "Blush", "fileName", "Blush.exp3.json"));
        assertEquals(true, created.get("ok"));
        assertEquals("Blush", map(created.get("expression")).get("name"));

        final String importGrant = f.issueGrant("imp-expr", UserFileMode.READ, List.of("json"));
        final Map<String, Object> imported = f.call(
                McpExpressionPoseTools.EXPRESSIONS, Map.of("action", "import", "name", "Wink", "grantId", importGrant));
        assertEquals(true, imported.get("ok"));
        assertEquals("Wink", map(imported.get("expression")).get("name"));
        assertEquals(1, f.service.importExprHandleCount);

        final Map<String, Object> listed = f.call(McpExpressionPoseTools.EXPRESSIONS, Map.of("action", "list"));
        assertEquals(true, listed.get("ok"));
        assertEquals(2, listed.get("count"));

        final Map<String, Object> updated = f.call(
                McpExpressionPoseTools.EXPRESSIONS,
                Map.of(
                        "action",
                        "update",
                        "name",
                        "Blush",
                        "fadeInMs",
                        450,
                        "parameters",
                        List.of(Map.of(
                                "parameterId",
                                "ParamCheek",
                                "enabled",
                                true,
                                "blendMode",
                                "Overwrite",
                                "value",
                                0.85))));
        assertEquals(true, updated.get("ok"));
        assertEquals(450, map(updated.get("expression")).get("fadeInMs"));

        final Map<String, Object> saved =
                f.call(McpExpressionPoseTools.EXPRESSIONS, Map.of("action", "save", "name", "Blush"));
        assertEquals(true, saved.get("ok"));

        final String saveToGrant = f.issueGrant("save-expr", UserFileMode.WRITE, List.of("json"));
        final Map<String, Object> savedTo = f.call(
                McpExpressionPoseTools.EXPRESSIONS,
                Map.of("action", "save_to", "name", "Blush", "grantId", saveToGrant));
        assertEquals(true, savedTo.get("ok"));
        assertEquals(1, f.service.saveExprHandleCount);

        final Map<String, Object> deleted =
                f.call(McpExpressionPoseTools.EXPRESSIONS, Map.of("action", "delete", "name", "Blush"));
        assertEquals(true, deleted.get("ok"));
        assertEquals(1, map(deleted.get("window")).get("expressionCount"));
    }

    @Test
    void poseLifecycleSupportsCreateImportUpdateSaveSaveToAndDelete() {
        final Fixture f = new Fixture();
        f.service.open = true;
        f.service.projectLoaded = true;

        final Map<String, Object> created =
                f.call(McpExpressionPoseTools.POSE, Map.of("action", "create", "fileName", "model.pose3.json"));
        assertEquals(true, created.get("ok"));
        assertEquals(true, map(created.get("pose")).get("available"));

        final Map<String, Object> updated = f.call(
                McpExpressionPoseTools.POSE,
                Map.of(
                        "action",
                        "update",
                        "enabled",
                        true,
                        "fadeInMs",
                        350,
                        "rows",
                        List.of(Map.of("partId", "PartArmA", "groupIndex", 0, "linkPartId", "PartSleeveA"))));
        assertEquals(true, updated.get("ok"));
        assertEquals(350, map(updated.get("pose")).get("fadeInMs"));

        final Map<String, Object> saved = f.call(McpExpressionPoseTools.POSE, Map.of("action", "save"));
        assertEquals(true, saved.get("ok"));

        final String saveToGrant = f.issueGrant("save-pose", UserFileMode.WRITE, List.of("json"));
        final Map<String, Object> savedTo =
                f.call(McpExpressionPoseTools.POSE, Map.of("action", "save_to", "grantId", saveToGrant));
        assertEquals(true, savedTo.get("ok"));
        assertEquals(1, f.service.savePoseHandleCount);

        final String importGrant = f.issueGrant("imp-pose", UserFileMode.READ, List.of("json"));
        final Map<String, Object> imported =
                f.call(McpExpressionPoseTools.POSE, Map.of("action", "import", "grantId", importGrant));
        assertEquals(true, imported.get("ok"));
        assertEquals(1, f.service.importPoseHandleCount);

        final Map<String, Object> deleted = f.call(McpExpressionPoseTools.POSE, Map.of("action", "delete"));
        assertEquals(true, deleted.get("ok"));
        assertEquals(false, map(deleted.get("window")).get("poseLoaded"));
    }

    @Test
    void enforcesCapabilityGrantsAndFailsClosedWhenViewerClosed() {
        final Fixture f = new Fixture();
        // Viewer is closed: mutating/reading expressions fails closed
        final Map<String, Object> closedErr = f.call(McpExpressionPoseTools.EXPRESSIONS, Map.of("action", "list"));
        assertEquals(false, closedErr.get("ok"));

        f.service.open = true;
        f.service.projectLoaded = true;

        // Wrong mode: WRITE grant rejected for READ import
        final String wrongModeGrant = f.issueGrant("wrong-mode", UserFileMode.WRITE, List.of("json"));
        final Map<String, Object> wrongMode = f.call(
                McpExpressionPoseTools.EXPRESSIONS,
                Map.of("action", "import", "name", "Bad", "grantId", wrongModeGrant));
        assertEquals(false, wrongMode.get("ok"));
        assertEquals(0, f.service.importExprHandleCount);

        // Wrong extension: png rejected for model3.json
        final String wrongExtGrant = f.issueGrant("wrong-ext", UserFileMode.READ, List.of("png"));
        final Map<String, Object> wrongExt =
                f.call(McpExpressionPoseTools.WINDOW, Map.of("action", "open_project", "grantId", wrongExtGrant));
        assertEquals(false, wrongExt.get("ok"));
        assertEquals(0, f.service.openProjectHandleCount);
    }

    @SuppressWarnings("unchecked")
    private static Map<String, Object> map(final Object raw) {
        assertInstanceOf(Map.class, raw);
        return (Map<String, Object>) raw;
    }

    @Test
    void createHostFailureSurfacesAsErrorEnvelopeWithHostStatus() {
        final Fixture f = new Fixture();
        f.service.open = true;
        f.service.projectLoaded = true;
        f.service.createFailureStatus = "USER_CANCELLED_ON_JSON_VERSION_DIALOG";

        final Map<String, Object> failed = f.call(
                McpExpressionPoseTools.EXPRESSIONS,
                Map.of("action", "create", "name", "Smile", "fileName", "Smile.exp3.json"));

        assertFalse(Boolean.TRUE.equals(failed.get("ok")));
        final String message = String.valueOf(failed.get("message"));
        assertTrue(message.contains("host status USER_CANCELLED_ON_JSON_VERSION_DIALOG"), message);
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
                        final UserFileRequest req = (UserFileRequest) args[0];
                        assertEquals(UserFileLifetime.UNTIL_DISABLE, req.lifetime());
                        pendingStage = new CompletableFuture<>();
                        return pendingStage;
                    }
                    throw new AssertionError("Unexpected UserFileAccessService call: " + method.getName());
                });
        final McpExecutionBridge execution = new McpExecutionBridge(directScheduler());
        final McpFileGrantDomain grants = new McpFileGrantDomain(
                userFiles, execution, Clock.fixed(Instant.parse("2026-10-24T00:00:00Z"), ZoneOffset.UTC));
        final McpExpressionPoseTools tools = new McpExpressionPoseTools(facade(service), grants, execution);
        final McpToolCatalog grantsCatalog = grants.tools();
        final McpToolCatalog exprCatalog = tools.tools();
        final String session = "session-expr-pose";
        int handleSeq;

        @SuppressWarnings("unchecked")
        Map<String, Object> call(final String toolName, final Map<String, Object> args) {
            final McpToolCatalog target = toolName.startsWith("turboism.files.") ? grantsCatalog : exprCatalog;
            return (Map<String, Object>) McpRequestRegistry.inSession(session, () -> target.call(toolName, args))
                    .get("structuredContent");
        }

        String issueGrant(final String opId, final UserFileMode mode, final List<String> extensions) {
            final Map<String, Object> req = new LinkedHashMap<>();
            req.put("operationId", opId);
            req.put("mode", mode.name());
            req.put("allowedExtensions", extensions);
            req.put("purpose", "Test OW expression/pose grant");
            call(McpFileGrantDomain.REQUEST, req);
            final FakeHandle handle = new FakeHandle("h-" + (++handleSeq), mode);
            pendingStage.complete(
                    new UserFileRequestResult(UserFileRequestStatus.GRANTED, Optional.of(handle), Optional.empty()));
            final Map<String, Object> status = call(McpFileGrantDomain.STATUS, Map.of("operationId", opId));
            assertEquals("GRANTED", status.get("state"), String.valueOf(status));
            return (String) status.get("grantId");
        }

        private static CubismFacade facade(final NativeExpressionPoseService svc) {
            return (CubismFacade) Proxy.newProxyInstance(
                    CubismFacade.class.getClassLoader(), new Class<?>[] {CubismFacade.class}, (proxy, method, args) -> {
                        if ("expressionPose".equals(method.getName())) {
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
            state = UserFileHandleState.CLOSED;
        }
    }

    private static final class FakeService implements NativeExpressionPoseService {
        boolean open;
        boolean projectLoaded;
        String createFailureStatus;
        String projectPath = "";
        String activeExpression = "";
        final Map<String, ExpressionSnapshot> expressions = new LinkedHashMap<>();
        PoseSnapshot pose;
        int openProjectHandleCount;
        int saveProjectCount;
        int saveProjectAsHandleCount;
        int importExprHandleCount;
        int saveExprHandleCount;
        int importPoseHandleCount;
        int savePoseHandleCount;
        int syncPoseCount;

        @Override
        public ViewerWindowState windowState() {
            return new ViewerWindowState(
                    true, open, open, projectLoaded, projectPath, activeExpression, expressions.size(), pose != null);
        }

        @Override
        public ViewerWindowState openWindow() {
            open = true;
            return windowState();
        }

        @Override
        public ViewerWindowState closeWindow() {
            open = false;
            projectLoaded = false;
            projectPath = "";
            activeExpression = "";
            return windowState();
        }

        @Override
        public ViewerWindowState openProject(final dev.turboism.sdk.ui.UserFileHandle model3JsonFile) {
            openProjectHandleCount++;
            open = true;
            projectLoaded = true;
            projectPath = "/granted/model.model3.json";
            return windowState();
        }

        @Override
        public ViewerWindowState saveProject() {
            requireLoaded();
            saveProjectCount++;
            return windowState();
        }

        @Override
        public ViewerWindowState saveProjectAs(final dev.turboism.sdk.ui.UserFileHandle targetFile) {
            requireLoaded();
            saveProjectAsHandleCount++;
            projectPath = "/granted/model_copy.model3.json";
            return windowState();
        }

        @Override
        public ExpressionSnapshot createExpression(final String expressionName, final String fileName) {
            requireLoaded();
            if (createFailureStatus != null) {
                throw new IllegalStateException("Create native OW expression '" + expressionName
                        + "' was rejected by Cubism with host status " + createFailureStatus
                        + "; no file was imported and the OW project was left unchanged.");
            }
            final ExpressionSnapshot snap = new ExpressionSnapshot(
                    expressionName,
                    fileName == null ? "" : fileName,
                    500,
                    500,
                    true,
                    List.of(new ExpressionParameterSnapshot("ParamCheek", false, BlendMode.ADD, 0.0f)));
            expressions.put(expressionName, snap);
            return snap;
        }

        @Override
        public ExpressionSnapshot importExpression(
                final String expressionName, final dev.turboism.sdk.ui.UserFileHandle sourceFile) {
            requireLoaded();
            importExprHandleCount++;
            final ExpressionSnapshot snap =
                    new ExpressionSnapshot(expressionName, "/granted/imported.exp3.json", 500, 500, false, List.of());
            expressions.put(expressionName, snap);
            return snap;
        }

        @Override
        public ViewerWindowState deleteExpression(final String expressionName) {
            requireLoaded();
            expressions.remove(expressionName);
            return windowState();
        }

        @Override
        public PoseSnapshot createPose(final String fileName) {
            requireLoaded();
            pose = new PoseSnapshot(true, true, fileName == null ? "" : fileName, 500, true, List.of(), List.of());
            return pose;
        }

        @Override
        public PoseSnapshot importPose(final dev.turboism.sdk.ui.UserFileHandle sourceFile) {
            requireLoaded();
            importPoseHandleCount++;
            pose = new PoseSnapshot(true, true, "/granted/imported.pose3.json", 500, false, List.of(), List.of());
            return pose;
        }

        @Override
        public ViewerWindowState deletePose() {
            requireLoaded();
            pose = null;
            return windowState();
        }

        @Override
        public List<ExpressionSnapshot> listExpressions() {
            requireLoaded();
            return List.copyOf(expressions.values());
        }

        @Override
        public ExpressionSnapshot expression(final String expressionName) {
            requireLoaded();
            final ExpressionSnapshot snap = expressions.get(expressionName);
            if (snap == null) {
                throw new IllegalArgumentException("Not found: " + expressionName);
            }
            return snap;
        }

        @Override
        public ExpressionSnapshot updateExpression(final ExpressionUpdateRequest request) {
            requireLoaded();
            final ExpressionSnapshot existing = expression(request.expressionName());
            final List<ExpressionParameterSnapshot> params = new ArrayList<>();
            request.parameters()
                    .forEach(p -> params.add(new ExpressionParameterSnapshot(
                            p.parameterId(),
                            p.enabled() != null && p.enabled(),
                            p.blendMode() == null ? BlendMode.ADD : p.blendMode(),
                            p.value() == null ? 0.0f : p.value())));
            final ExpressionSnapshot updated = new ExpressionSnapshot(
                    existing.name(),
                    existing.filePath(),
                    request.fadeInMs() != null ? request.fadeInMs() : existing.fadeInMs(),
                    request.fadeOutMs() != null ? request.fadeOutMs() : existing.fadeOutMs(),
                    true,
                    params);
            expressions.put(updated.name(), updated);
            return updated;
        }

        @Override
        public ExpressionSnapshot saveExpression(final String expressionName) {
            requireLoaded();
            return expression(expressionName);
        }

        @Override
        public ExpressionSnapshot saveExpressionTo(final String expressionName, final Path targetFile) {
            requireLoaded();
            return expression(expressionName);
        }

        @Override
        public ExpressionSnapshot saveExpressionTo(
                final String expressionName, final dev.turboism.sdk.ui.UserFileHandle targetFile) {
            requireLoaded();
            saveExprHandleCount++;
            return expression(expressionName);
        }

        @Override
        public PoseSnapshot pose() {
            requireLoaded();
            return pose == null ? new PoseSnapshot(false, false, "", null, false, List.of(), List.of()) : pose;
        }

        @Override
        public PoseSnapshot updatePose(final PoseUpdateRequest request) {
            requireLoaded();
            final List<PosePartRowSnapshot> rows = request.rows().stream()
                    .map(r -> new PosePartRowSnapshot(r.partId(), r.groupIndex(), r.linkPartId()))
                    .toList();
            pose = new PoseSnapshot(
                    true,
                    request.enabled() == null || request.enabled(),
                    pose == null ? "" : pose.filePath(),
                    request.fadeInMs() != null ? request.fadeInMs() : 500,
                    true,
                    rows,
                    rows.isEmpty() ? List.of() : List.of(new PoseGroupSnapshot(0, rows)));
            return pose;
        }

        @Override
        public PoseSnapshot savePose() {
            requireLoaded();
            return pose();
        }

        @Override
        public PoseSnapshot savePoseTo(final Path targetFile) {
            requireLoaded();
            return pose();
        }

        @Override
        public PoseSnapshot savePoseTo(final dev.turboism.sdk.ui.UserFileHandle targetFile) {
            requireLoaded();
            savePoseHandleCount++;
            return pose();
        }

        @Override
        public ViewerWindowState previewExpression(final String expressionName) {
            requireLoaded();
            activeExpression = expressionName;
            return windowState();
        }

        @Override
        public ViewerWindowState syncPosePreview() {
            requireLoaded();
            syncPoseCount++;
            return windowState();
        }

        private void requireLoaded() {
            if (!open || !projectLoaded) {
                throw new IllegalStateException("OWViewer is closed or no project is loaded.");
            }
        }
    }
}
