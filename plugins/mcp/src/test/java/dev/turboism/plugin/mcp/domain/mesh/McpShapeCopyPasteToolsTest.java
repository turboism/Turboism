package dev.turboism.plugin.mcp.domain.mesh;

import static org.junit.jupiter.api.Assertions.*;

import dev.turboism.plugin.mcp.domain.common.McpToolCatalog;
import dev.turboism.plugin.mcp.domain.mesh.drawable.McpShapeCopyPasteTools;
import dev.turboism.plugin.mcp.domain.session.command.McpHistoryCommandDomain;
import dev.turboism.plugin.mcp.support.McpJsonSchema;
import dev.turboism.plugin.mcp.support.McpOutputSchemas;
import dev.turboism.plugin.mcp.transport.McpExecutionBridge;
import dev.turboism.plugin.mcp.transport.McpRegisteredTool;
import dev.turboism.plugin.mcp.transport.McpRequestRegistry;
import dev.turboism.sdk.cubism.CubismFacade;
import dev.turboism.sdk.cubism.command.EditorCommandResult;
import dev.turboism.sdk.cubism.command.EditorCommandService;
import dev.turboism.sdk.cubism.command.EditorParameterizedRequest;
import dev.turboism.sdk.cubism.command.EditorPasteBlendSettingRequest;
import dev.turboism.sdk.cubism.history.CubismHistory;
import dev.turboism.sdk.cubism.shapecopypaste.ShapeCopyPasteService;
import dev.turboism.sdk.cubism.shapecopypaste.ShapeCopyPasteService.*;
import dev.turboism.sdk.plugin.Registration;
import dev.turboism.sdk.ui.UiScheduler;
import java.lang.reflect.Proxy;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.junit.jupiter.api.Test;

final class McpShapeCopyPasteToolsTest {

    @Test
    void registersToolsWithExactVersionSupportRanges() {
        final McpShapeCopyPasteTools tools =
                new McpShapeCopyPasteTools(facade(new FakeService()), new McpExecutionBridge(directScheduler()));
        final McpToolCatalog catalog = tools.tools();

        final McpRegisteredTool copy = catalog.registration(McpShapeCopyPasteTools.TOOL_COPY);
        final McpRegisteredTool blend = catalog.registration(McpShapeCopyPasteTools.TOOL_BLEND_PASTE);
        final McpRegisteredTool mapped = catalog.registration(McpShapeCopyPasteTools.TOOL_MAPPED_PASTE);
        final McpRegisteredTool constraint = catalog.registration(McpShapeCopyPasteTools.TOOL_CONSTRAINT_PASTE);
        final McpRegisteredTool settings = catalog.registration(McpShapeCopyPasteTools.TOOL_PASTE_BLEND_SETTINGS);

        assertNotNull(copy);
        assertNotNull(blend);
        assertNotNull(mapped);
        assertNotNull(constraint);
        assertNotNull(settings);

        assertTrue(copy.versionSupport().supportedVersions().contains("5.0.00"));
        assertTrue(copy.versionSupport().supportedVersions().contains("5.3.05"));
        assertTrue(blend.versionSupport().supportedVersions().contains("5.0.00"));
        assertTrue(blend.versionSupport().supportedVersions().contains("5.3.05"));

        assertFalse(mapped.versionSupport().supportedVersions().contains("5.1.03"));
        assertTrue(mapped.versionSupport().supportedVersions().contains("5.2.00"));
        assertTrue(mapped.versionSupport().supportedVersions().contains("5.3.05"));

        assertFalse(constraint.versionSupport().supportedVersions().contains("5.2.03"));
        assertTrue(constraint.versionSupport().supportedVersions().contains("5.3.00"));
        assertTrue(constraint.versionSupport().supportedVersions().contains("5.3.05"));
    }

    @Test
    void executesHeadlessCopyBlendMappedConstraintAndSettingsTools() {
        final McpShapeCopyPasteTools tools =
                new McpShapeCopyPasteTools(facade(new FakeService()), new McpExecutionBridge(directScheduler()));
        final McpToolCatalog catalog = tools.tools();

        final Map<?, ?> copyRes =
                call(catalog, McpShapeCopyPasteTools.TOOL_COPY, Map.of("objectIds", List.of("Mesh1")));
        assertEquals(Boolean.TRUE, copyRes.get("ok"));
        final String sessionId = (String) copyRes.get("sessionId");
        assertNotNull(sessionId);

        final Map<?, ?> blendRes = call(
                catalog,
                McpShapeCopyPasteTools.TOOL_BLEND_PASTE,
                Map.of(
                        "sessionId",
                        sessionId,
                        "targetObjectIds",
                        List.of("Mesh2"),
                        "blendWeight",
                        0.5,
                        "overwriteKeyform",
                        true));
        assertEquals(Boolean.TRUE, blendRes.get("ok"));
        assertEquals("EXECUTED", blendRes.get("status"));

        final Map<?, ?> mappedRes = call(
                catalog,
                McpShapeCopyPasteTools.TOOL_MAPPED_PASTE,
                Map.of(
                        "sessionId",
                        sessionId,
                        "mappings",
                        List.of(Map.of("sourceObjectId", "Mesh1", "targetObjectId", "Mesh2")),
                        "blendWeight",
                        0.75,
                        "overwriteKeyform",
                        false));
        assertEquals(Boolean.TRUE, mappedRes.get("ok"));
        assertEquals("EXECUTED", mappedRes.get("status"));

        final Map<?, ?> constraintRes = call(
                catalog,
                McpShapeCopyPasteTools.TOOL_CONSTRAINT_PASTE,
                Map.of("sourceObjectId", "Warp1", "targetObjectIds", List.of("Warp2"), "overwriteExisting", true));
        assertEquals(Boolean.TRUE, constraintRes.get("ok"));
        assertEquals("EXECUTED", constraintRes.get("status"));

        final Map<?, ?> settingsRes = call(
                catalog,
                McpShapeCopyPasteTools.TOOL_PASTE_BLEND_SETTINGS,
                Map.of("action", "set", "overwriteKeyform", true, "blendWeight", 0.35));
        assertEquals(Boolean.TRUE, settingsRes.get("ok"));
        assertEquals(Boolean.TRUE, settingsRes.get("readbackVerified"));
        assertEquals(Boolean.TRUE, settingsRes.get("overwriteKeyform"));
    }

    @Test
    void blendAndMappedPasteForwardOptionalAttributeFilterAndMirrorConfig() {
        final FakeService fakeService = new FakeService();
        final McpShapeCopyPasteTools tools =
                new McpShapeCopyPasteTools(facade(fakeService), new McpExecutionBridge(directScheduler()));
        final McpToolCatalog catalog = tools.tools();

        final Map<?, ?> blendRes = call(
                catalog,
                McpShapeCopyPasteTools.TOOL_BLEND_PASTE,
                Map.of(
                        "sessionId",
                        "session-1",
                        "targetObjectIds",
                        List.of("Mesh2"),
                        "blendWeight",
                        0.5,
                        "overwriteKeyform",
                        true,
                        "attributeFilter",
                        Map.of("opacity", false, "drawOrder", false, "multiplyColor", false, "screenColor", false),
                        "mirror",
                        Map.of(
                                "enabled",
                                true,
                                "axis",
                                "horizontal",
                                "axisPosition",
                                10.5,
                                "adjustPointOrder",
                                true,
                                "reflectAngle",
                                true)));
        assertEquals(Boolean.TRUE, blendRes.get("ok"));
        assertNotNull(fakeService.lastBlendRequest);
        assertTrue(fakeService.lastBlendRequest.attributeFilter().positions());
        assertFalse(fakeService.lastBlendRequest.attributeFilter().opacity());
        assertFalse(fakeService.lastBlendRequest.attributeFilter().drawOrder());
        assertTrue(fakeService.lastBlendRequest.mirrorConfig().isActive());
        assertEquals(
                MirrorAxis.HORIZONTAL,
                fakeService.lastBlendRequest.mirrorConfig().axis());
        assertEquals(10.5f, fakeService.lastBlendRequest.mirrorConfig().axisPosition(), 1e-5f);
        assertTrue(fakeService.lastBlendRequest.mirrorConfig().adjustPointOrder());
        assertTrue(fakeService.lastBlendRequest.mirrorConfig().reflectAngle());

        final Map<?, ?> mappedRes = call(
                catalog,
                McpShapeCopyPasteTools.TOOL_MAPPED_PASTE,
                Map.of(
                        "sessionId",
                        "session-1",
                        "mappings",
                        List.of(Map.of("sourceObjectId", "Mesh1", "targetObjectId", "Mesh2")),
                        "blendWeight",
                        1.0,
                        "overwriteKeyform",
                        false,
                        "attributeFilter",
                        Map.of("positions", false, "artPathWidth", false),
                        "mirror",
                        Map.of("enabled", true, "axis", "vertical", "axisPosition", -4.0)));
        assertEquals(Boolean.TRUE, mappedRes.get("ok"));
        assertNotNull(fakeService.lastMappedRequest);
        assertFalse(fakeService.lastMappedRequest.attributeFilter().positions());
        assertFalse(fakeService.lastMappedRequest.attributeFilter().artPathWidth());
        assertTrue(fakeService.lastMappedRequest.attributeFilter().opacity());
        assertEquals(
                MirrorAxis.VERTICAL,
                fakeService.lastMappedRequest.mirrorConfig().axis());
        assertEquals(-4.0f, fakeService.lastMappedRequest.mirrorConfig().axisPosition(), 1e-5f);

        // Invalid mirror config (enabled without valid axis) fails closed with error envelope
        final Map<?, ?> badMirror = call(
                catalog,
                McpShapeCopyPasteTools.TOOL_BLEND_PASTE,
                Map.of(
                        "sessionId",
                        "session-1",
                        "targetObjectIds",
                        List.of("Mesh2"),
                        "blendWeight",
                        0.5,
                        "overwriteKeyform",
                        false,
                        "mirror",
                        Map.of("enabled", true, "axis", "none")));
        assertEquals(Boolean.FALSE, badMirror.get("ok"));
        assertNotNull(badMirror.get("error"));
    }

    @Test
    void openPasteBlendSettingDialogReturnsEffectiveStateAndValidatesOutputSchema() {
        final EditorCommandService commands = (EditorCommandService) Proxy.newProxyInstance(
                EditorCommandService.class.getClassLoader(),
                new Class<?>[] {EditorCommandService.class},
                (proxy, method, args) -> {
                    if ("available".equals(method.getName())) {
                        return Set.of();
                    }
                    if ("execute".equals(method.getName())
                            && args != null
                            && args.length == 1
                            && args[0] instanceof EditorParameterizedRequest request) {
                        assertInstanceOf(EditorPasteBlendSettingRequest.class, request);
                        return new EditorCommandResult(EditorCommandResult.Status.EXECUTED, request.commandId());
                    }
                    throw new UnsupportedOperationException(method.getName());
                });
        final McpHistoryCommandDomain domain = new McpHistoryCommandDomain(CubismHistory.unavailable(), commands);
        final Map<String, Object> result = domain.call(
                        McpHistoryCommandDomain.EDITOR_COMMANDS_EXECUTE,
                        Map.of(
                                "kind",
                                "open_paste_blend_setting_dialog",
                                "overwriteKeyform",
                                true,
                                "blendWeight",
                                0.65))
                .structuredContent();
        assertEquals(Boolean.TRUE, result.get("ok"));
        assertEquals("EXECUTED", result.get("status"));
        assertInstanceOf(Map.class, result.get("effectiveState"));
        final Map<?, ?> effective = (Map<?, ?>) result.get("effectiveState");
        assertEquals(Boolean.TRUE, effective.get("overwriteKeyform"));
        assertEquals(0.65f, ((Number) effective.get("blendWeight")).floatValue(), 1e-5f);
        assertEquals(Boolean.TRUE, effective.get("readbackVerified"));
        assertTrue(McpJsonSchema.validates(result, McpOutputSchemas.editorCommand()));
    }

    private static Map<?, ?> call(final McpToolCatalog catalog, final String toolName, final Map<String, Object> args) {
        return (Map<?, ?>) McpRequestRegistry.inSession("session-shapecopypaste", () -> catalog.call(toolName, args))
                .get("structuredContent");
    }

    private static UiScheduler directScheduler() {
        return new UiScheduler() {
            @Override
            public Registration runOnUiThread(final Runnable work) {
                work.run();
                return () -> {};
            }

            @Override
            public Registration runOnUiThreadLater(final Runnable work, final Duration delay) {
                throw new UnsupportedOperationException();
            }
        };
    }

    private static CubismFacade facade(final ShapeCopyPasteService service) {
        return (CubismFacade) Proxy.newProxyInstance(
                CubismFacade.class.getClassLoader(), new Class<?>[] {CubismFacade.class}, (proxy, method, args) -> {
                    if ("shapeCopyPaste".equals(method.getName())) {
                        return service;
                    }
                    throw new UnsupportedOperationException(method.getName());
                });
    }

    private static final class FakeService implements ShapeCopyPasteService {
        private boolean overwriteKeyform;
        private float blendWeight = 1.0f;
        private ShapeBlendPasteRequest lastBlendRequest;
        private ShapeMappedPasteRequest lastMappedRequest;

        @Override
        public ShapeCopySnapshot copyShapes(final List<String> objectIds) {
            return new ShapeCopySnapshot(
                    "session-1",
                    objectIds.stream()
                            .map(id -> new ShapeCopyEntry(id, ShapeObjectKind.ART_MESH, 12, 0))
                            .toList(),
                    "5.3.05");
        }

        @Override
        public ShapeCopyPasteResult blendPaste(final ShapeBlendPasteRequest request) {
            this.lastBlendRequest = request;
            return new ShapeCopyPasteResult(
                    Status.EXECUTED,
                    request.targetObjectIds(),
                    request.blendWeight(),
                    request.overwriteKeyform(),
                    "Headless Blend Paste",
                    "");
        }

        @Override
        public ShapeCopyPasteResult mappedPaste(final ShapeMappedPasteRequest request) {
            this.lastMappedRequest = request;
            return new ShapeCopyPasteResult(
                    Status.EXECUTED,
                    request.mappings().stream()
                            .map(ShapeMappedPastePair::targetObjectId)
                            .toList(),
                    request.blendWeight(),
                    request.overwriteKeyform(),
                    "Headless Mapped Paste",
                    "");
        }

        @Override
        public ShapeCopyPasteResult constraintPaste(final ShapeConstraintPasteRequest request) {
            return new ShapeCopyPasteResult(
                    Status.EXECUTED,
                    request.targetObjectIds(),
                    1.0f,
                    request.overwriteExisting(),
                    "Headless Constraint Paste",
                    "");
        }

        @Override
        public PasteBlendSettingsSnapshot pasteBlendSettings() {
            return new PasteBlendSettingsSnapshot(overwriteKeyform, blendWeight, true, "5.3.05");
        }

        @Override
        public PasteBlendSettingsSnapshot updatePasteBlendSettings(
                final boolean overwriteKeyform, final float blendWeight) {
            this.overwriteKeyform = overwriteKeyform;
            this.blendWeight = blendWeight;
            return pasteBlendSettings();
        }

        @Override
        public boolean releaseSession(final String sessionId) {
            return true;
        }
    }
}
