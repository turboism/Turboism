package dev.turboism.plugin.mcp.domain.animation;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.turboism.plugin.mcp.domain.common.McpToolCatalog;
import dev.turboism.plugin.mcp.transport.McpExecutionBridge;
import dev.turboism.plugin.mcp.transport.McpRequestRegistry;
import dev.turboism.sdk.cubism.CubismFacade;
import dev.turboism.sdk.cubism.owhitarea.OwHitAreaService;
import dev.turboism.sdk.cubism.owhitarea.OwHitAreaService.HitAreaSnapshot;
import dev.turboism.sdk.plugin.Registration;
import dev.turboism.sdk.ui.UiScheduler;
import java.lang.reflect.Proxy;
import java.time.Duration;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

final class McpOwHitAreaToolsTest {

    @Test
    void crudAndDrawableListingWorkEndToEnd() {
        final FakeService svc = new FakeService();
        final McpOwHitAreaTools tools = new McpOwHitAreaTools(facade(svc), new McpExecutionBridge(directScheduler()));
        final McpToolCatalog catalog = tools.tools();

        final Map<?, ?> listInitial = call(catalog, McpOwHitAreaTools.TOOL, Map.of("action", "list"));
        assertEquals(true, listInitial.get("ok"));
        assertEquals(1, ((List<?>) listInitial.get("hitAreas")).size());

        final Map<?, ?> drawables = call(catalog, McpOwHitAreaTools.TOOL, Map.of("action", "list_drawables"));
        assertEquals(true, drawables.get("ok"));
        assertEquals(List.of("ArtMeshHead", "ArtMeshBody"), drawables.get("drawables"));

        final Map<?, ?> created = call(
                catalog,
                McpOwHitAreaTools.TOOL,
                Map.of("action", "create", "drawableId", "ArtMeshBody", "name", "Body"));
        assertEquals(true, created.get("ok"));
        assertNotNull(created.get("hitArea"));

        final Map<?, ?> renamed = call(
                catalog, McpOwHitAreaTools.TOOL, Map.of("action", "rename", "idOrName", "Body", "newName", "Torso"));
        assertEquals(true, renamed.get("ok"));
        assertEquals("Torso", ((Map<?, ?>) renamed.get("hitArea")).get("name"));

        final Map<?, ?> rebound = call(
                catalog,
                McpOwHitAreaTools.TOOL,
                Map.of("action", "bind_drawable", "idOrName", "Torso", "newDrawableId", "ArtMeshHead"));
        assertEquals(true, rebound.get("ok"));
        assertEquals("ArtMeshHead", ((Map<?, ?>) rebound.get("hitArea")).get("drawableId"));

        final Map<?, ?> deleted =
                call(catalog, McpOwHitAreaTools.TOOL, Map.of("action", "delete", "idOrName", "Torso"));
        assertEquals(true, deleted.get("ok"));
        assertEquals(1, ((List<?>) deleted.get("hitAreas")).size());
    }

    @Test
    void rejectsUnknownActionCleanly() {
        final McpOwHitAreaTools tools =
                new McpOwHitAreaTools(facade(new FakeService()), new McpExecutionBridge(directScheduler()));
        final McpToolCatalog.SchemaMismatch ex = org.junit.jupiter.api.Assertions.assertThrows(
                McpToolCatalog.SchemaMismatch.class,
                () -> call(tools.tools(), McpOwHitAreaTools.TOOL, Map.of("action", "bogus")));
        assertTrue(ex.getMessage().contains("action"));
    }

    private static Map<?, ?> call(final McpToolCatalog catalog, final String tool, final Map<String, Object> args) {
        return (Map<?, ?>) McpRequestRegistry.inSession("session-hitarea", () -> catalog.call(tool, args))
                .get("structuredContent");
    }

    private static CubismFacade facade(final OwHitAreaService svc) {
        return (CubismFacade) Proxy.newProxyInstance(
                CubismFacade.class.getClassLoader(), new Class<?>[] {CubismFacade.class}, (proxy, method, args) -> {
                    if ("owHitAreas".equals(method.getName())) {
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

    private static final class FakeService implements OwHitAreaService {
        private final Map<String, HitAreaSnapshot> items = new LinkedHashMap<>();

        FakeService() {
            items.put("Head", new HitAreaSnapshot("HitHead", "Head", "ArtMeshHead"));
        }

        @Override
        public List<HitAreaSnapshot> listHitAreas() {
            return new ArrayList<>(items.values());
        }

        @Override
        public HitAreaSnapshot hitArea(final String idOrName) {
            final HitAreaSnapshot found = items.get(idOrName);
            if (found == null) {
                throw new IllegalArgumentException("Not found: " + idOrName);
            }
            return found;
        }

        @Override
        public List<String> listAvailableDrawables() {
            return List.of("ArtMeshHead", "ArtMeshBody");
        }

        @Override
        public HitAreaSnapshot createHitArea(final String drawableId, final String name) {
            final HitAreaSnapshot created = new HitAreaSnapshot("Hit_" + name, name, drawableId);
            items.put(name, created);
            return created;
        }

        @Override
        public HitAreaSnapshot renameHitArea(final String idOrName, final String newName) {
            final HitAreaSnapshot existing = hitArea(idOrName);
            items.remove(idOrName);
            final HitAreaSnapshot renamed = new HitAreaSnapshot(existing.id(), newName, existing.drawableId());
            items.put(newName, renamed);
            return renamed;
        }

        @Override
        public HitAreaSnapshot bindHitAreaDrawable(final String idOrName, final String newDrawableId) {
            final HitAreaSnapshot existing = hitArea(idOrName);
            final HitAreaSnapshot updated = new HitAreaSnapshot(existing.id(), existing.name(), newDrawableId);
            items.put(existing.name(), updated);
            return updated;
        }

        @Override
        public List<HitAreaSnapshot> deleteHitArea(final String idOrName) {
            items.remove(idOrName);
            return listHitAreas();
        }
    }
}
