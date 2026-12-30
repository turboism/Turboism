package dev.turboism.plugin.mcp.domain.mesh.deformbrush;

import static org.junit.jupiter.api.Assertions.*;

import dev.turboism.plugin.mcp.domain.common.McpToolCatalog;
import dev.turboism.plugin.mcp.transport.McpExecutionBridge;
import dev.turboism.plugin.mcp.transport.McpRegisteredTool;
import dev.turboism.plugin.mcp.transport.McpRequestRegistry;
import dev.turboism.sdk.cubism.CubismFacade;
import dev.turboism.sdk.cubism.command.EditorCommand;
import dev.turboism.sdk.cubism.command.EditorCommandResult;
import dev.turboism.sdk.cubism.command.EditorCommandService;
import dev.turboism.sdk.cubism.deformbrush.DeformBrushCapabilities;
import dev.turboism.sdk.cubism.deformbrush.DeformBrushKind;
import dev.turboism.sdk.cubism.deformbrush.DeformBrushService;
import dev.turboism.sdk.cubism.deformbrush.DeformBrushSettingsSnapshot;
import dev.turboism.sdk.cubism.deformbrush.DeformBrushSettingsUpdate;
import dev.turboism.sdk.cubism.deformbrush.DeformBrushShape;
import dev.turboism.sdk.plugin.Registration;
import dev.turboism.sdk.ui.UiScheduler;
import java.lang.reflect.Proxy;
import java.time.Duration;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import org.junit.jupiter.api.Test;

final class McpDeformBrushToolsTest {

    @Test
    void registersToolsAndReadsAllOrSingleBrush() {
        final FakeDeformBrushService service = new FakeDeformBrushService();
        final List<EditorCommand> executed = new ArrayList<>();
        final McpDeformBrushTools tools = new McpDeformBrushTools(
                facade(service), editorCommands(executed), new McpExecutionBridge(directScheduler()));
        final McpToolCatalog catalog = tools.tools();

        final McpRegisteredTool getTool = catalog.registration(McpDeformBrushTools.TOOL_GET);
        final McpRegisteredTool updateTool = catalog.registration(McpDeformBrushTools.TOOL_UPDATE);
        assertNotNull(getTool);
        assertNotNull(updateTool);
        assertTrue(getTool.versionSupport().supportedVersions().contains("5.0.00"));
        assertTrue(getTool.versionSupport().supportedVersions().contains("5.3.05"));

        final Map<?, ?> allRes = call(catalog, McpDeformBrushTools.TOOL_GET, Map.of());
        assertEquals(Boolean.TRUE, allRes.get("ok"));
        assertEquals(Boolean.TRUE, allRes.get("available"));
        final Map<?, ?> brushes = (Map<?, ?>) allRes.get("brushes");
        assertEquals(4, brushes.size());
        assertTrue(brushes.containsKey("MESH_EDITOR_DEFORM"));

        final Map<?, ?> oneRes = call(catalog, McpDeformBrushTools.TOOL_GET, Map.of("kind", "DEFORM"));
        assertEquals(Boolean.TRUE, oneRes.get("ok"));
        final Map<?, ?> oneBrushes = (Map<?, ?>) oneRes.get("brushes");
        assertEquals(1, oneBrushes.size());
        assertTrue(oneBrushes.containsKey("DEFORM"));
    }

    @Test
    void updatesBrushSettingsAndOptionallyActivatesMeshEditorDeformBrush() {
        final FakeDeformBrushService service = new FakeDeformBrushService();
        final List<EditorCommand> executed = new ArrayList<>();
        final McpDeformBrushTools tools = new McpDeformBrushTools(
                facade(service), editorCommands(executed), new McpExecutionBridge(directScheduler()));
        final McpToolCatalog catalog = tools.tools();

        final Map<?, ?> shapeOnly =
                call(catalog, McpDeformBrushTools.TOOL_UPDATE, Map.of("kind", "DEFORM", "shape", "SQUARE"));
        assertEquals(Boolean.TRUE, shapeOnly.get("ok"));
        assertEquals(1, service.setShapeCalls);
        assertEquals("SQUARE", ((Map<?, ?>) shapeOnly.get("brush")).get("shape"));

        final Map<?, ?> rotateOnly =
                call(catalog, McpDeformBrushTools.TOOL_UPDATE, Map.of("kind", "DEFORM", "rotationDegrees", 35.0));
        assertEquals(Boolean.TRUE, rotateOnly.get("ok"));
        assertEquals(1, service.setRotationCalls);

        final Map<?, ?> meshUpdate = call(
                catalog,
                McpDeformBrushTools.TOOL_UPDATE,
                Map.of(
                        "kind",
                        "MESH_EDITOR_DEFORM",
                        "size",
                        90.0,
                        "hardness",
                        0.7,
                        "level",
                        0.5,
                        "pressureAdjustsSize",
                        true,
                        "activateTool",
                        true));
        assertEquals(Boolean.TRUE, meshUpdate.get("ok"));
        assertEquals(List.of(EditorCommand.TOOL_MODE_MESH_EDIT_DEFORM_BRUSH), executed);
        final Map<?, ?> activation = (Map<?, ?>) meshUpdate.get("toolActivation");
        assertNotNull(activation);
        assertEquals("TOOL_MODE_MESH_EDIT_DEFORM_BRUSH", activation.get("command"));
        assertEquals(Boolean.TRUE, activation.get("executed"));

        final Map<?, ?> invalidActivate = call(
                catalog, McpDeformBrushTools.TOOL_UPDATE, Map.of("kind", "DEFORM", "size", 50.0, "activateTool", true));
        assertEquals(Boolean.FALSE, invalidActivate.get("ok"));

        final Map<?, ?> emptyUpdate = call(catalog, McpDeformBrushTools.TOOL_UPDATE, Map.of("kind", "DEFORM"));
        assertEquals(Boolean.FALSE, emptyUpdate.get("ok"));
    }

    @SuppressWarnings("unchecked")
    private static Map<String, Object> call(
            final McpToolCatalog catalog, final String name, final Map<String, Object> args) {
        return (Map<String, Object>) McpRequestRegistry.inSession("session-deformbrush", () -> catalog.call(name, args))
                .get("structuredContent");
    }

    private static CubismFacade facade(final DeformBrushService service) {
        return (CubismFacade) Proxy.newProxyInstance(
                CubismFacade.class.getClassLoader(), new Class<?>[] {CubismFacade.class}, (proxy, method, args) -> {
                    if ("deformBrush".equals(method.getName())) {
                        return service;
                    }
                    throw new UnsupportedOperationException(method.getName());
                });
    }

    private static EditorCommandService editorCommands(final List<EditorCommand> recorded) {
        return (EditorCommandService) Proxy.newProxyInstance(
                EditorCommandService.class.getClassLoader(),
                new Class<?>[] {EditorCommandService.class},
                (proxy, method, args) -> {
                    if ("available".equals(method.getName())) {
                        return Set.of(EditorCommand.TOOL_MODE_MESH_EDIT_DEFORM_BRUSH);
                    }
                    if ("execute".equals(method.getName())
                            && args != null
                            && args.length == 1
                            && args[0] instanceof EditorCommand cmd) {
                        recorded.add(cmd);
                        return new EditorCommandResult(EditorCommandResult.Status.EXECUTED, cmd.name());
                    }
                    throw new UnsupportedOperationException(method.getName());
                });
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
                work.run();
                return () -> {};
            }
        };
    }

    private static final class FakeDeformBrushService implements DeformBrushService {
        private final DeformBrushCapabilities caps =
                new DeformBrushCapabilities(true, true, true, true, true, true, "5.3.05");
        private final EnumMap<DeformBrushKind, DeformBrushSettingsSnapshot> state =
                new EnumMap<>(DeformBrushKind.class);
        int setShapeCalls;
        int setRotationCalls;

        FakeDeformBrushService() {
            for (final DeformBrushKind kind : DeformBrushKind.values()) {
                state.put(
                        kind,
                        new DeformBrushSettingsSnapshot(
                                kind,
                                100F,
                                0.5F,
                                0.8F,
                                false,
                                Optional.of(DeformBrushShape.CIRCLE),
                                Optional.of(0F),
                                true));
            }
        }

        @Override
        public boolean isAvailable() {
            return true;
        }

        @Override
        public DeformBrushCapabilities capabilities() {
            return caps;
        }

        @Override
        public DeformBrushSettingsSnapshot read(final DeformBrushKind kind) {
            return state.get(kind);
        }

        @Override
        public Map<DeformBrushKind, DeformBrushSettingsSnapshot> readAll() {
            return Map.copyOf(state);
        }

        @Override
        public DeformBrushSettingsSnapshot update(final DeformBrushKind kind, final DeformBrushSettingsUpdate update) {
            final DeformBrushSettingsSnapshot cur = state.get(kind);
            final DeformBrushSettingsSnapshot next = new DeformBrushSettingsSnapshot(
                    kind,
                    update.size().orElse(cur.size()),
                    update.hardness().orElse(cur.hardness()),
                    update.level().orElse(cur.level()),
                    update.pressureAdjustsSize().orElse(cur.pressureAdjustsSize()),
                    update.shape().isPresent() ? update.shape() : cur.shape(),
                    update.rotationDegrees().isPresent() ? update.rotationDegrees() : cur.rotationDegrees(),
                    true);
            state.put(kind, next);
            return next;
        }

        @Override
        public DeformBrushSettingsSnapshot setShape(final DeformBrushKind kind, final DeformBrushShape shape) {
            setShapeCalls++;
            return update(kind, DeformBrushSettingsUpdate.builder().shape(shape).build());
        }

        @Override
        public DeformBrushSettingsSnapshot setRotationDegrees(final DeformBrushKind kind, final float rotationDegrees) {
            setRotationCalls++;
            return update(
                    kind,
                    DeformBrushSettingsUpdate.builder()
                            .rotationDegrees(rotationDegrees)
                            .build());
        }
    }
}
