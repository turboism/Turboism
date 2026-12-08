package dev.turboism.plugin.mcp;

import static org.junit.jupiter.api.Assertions.*;

import dev.turboism.sdk.cubism.CubismFacade;
import dev.turboism.sdk.cubism.history.HistorySnapshot;
import dev.turboism.sdk.cubism.id.ArtMeshId;
import dev.turboism.sdk.cubism.id.DeformerId;
import dev.turboism.sdk.cubism.model.*;
import dev.turboism.sdk.cubism.transaction.*;
import dev.turboism.test.ui.FakeDirectUiScheduler;
import java.lang.reflect.Proxy;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.NoSuchElementException;
import java.util.Optional;
import java.util.function.BiFunction;
import org.junit.jupiter.api.Test;

final class McpSourcePropertiesDomainTest {

    @Test
    void readsAndWritesExtendedArtMeshAndDeformerPropertiesInSingleTransaction() {
        var f = new Fixture();
        var single = f.read("art_mesh", "mesh");
        assertEquals(true, single.get("ok"), single.toString());
        assertEquals(500, ((Map<?, ?>) single.get("properties")).get("drawOrder"));

        var batchRead = f.call(
                McpSourcePropertiesDomain.READ,
                Map.of(
                        "targets",
                        List.of(
                                Map.of("kind", "art_mesh", "objectId", "mesh"),
                                Map.of("kind", "warp_deformer", "objectId", "warp"),
                                Map.of("kind", "rotation_deformer", "objectId", "rotation"))));
        assertEquals(true, batchRead.get("ok"), batchRead.toString());
        assertEquals(3, ((List<?>) batchRead.get("objects")).size());

        var write = f.write(Map.of(
                "targets",
                List.of(
                        Map.of(
                                "kind",
                                "art_mesh",
                                "objectId",
                                "mesh",
                                "properties",
                                Map.of(
                                        "visible",
                                        false,
                                        "culling",
                                        true,
                                        "opacity",
                                        0.5,
                                        "drawOrder",
                                        750,
                                        "invertedMask",
                                        true,
                                        "colorComposition",
                                        "ADD",
                                        "multiplyColor",
                                        Map.of("red", 0.9, "green", 0.8, "blue", 0.7, "alpha", 1.0))),
                        Map.of(
                                "kind",
                                "warp_deformer",
                                "objectId",
                                "warp",
                                "properties",
                                Map.of("locked", true, "opacity", 0.25)))));
        assertEquals(true, write.get("ok"), write.toString());
        assertEquals(2, write.get("appliedCount"));
        assertEquals(1, f.transactions);

        var mesh = f.entities.get("mesh");
        assertFalse(mesh.visible);
        assertTrue(mesh.culling);
        assertEquals(0.5F, mesh.opacity, 1e-5F);
        assertEquals(750, mesh.drawOrder);
        assertTrue(mesh.invertedMask);
        assertEquals(ColorComposition.ADD, mesh.colorComposition);
        assertEquals(0.9F, mesh.multiplyColor.red(), 1e-5F);

        var warp = f.entities.get("warp");
        assertTrue(warp.locked);
        assertEquals(0.25F, warp.opacity, 1e-5F);
    }

    @Test
    void rejectsOutOfRangeOpacityDrawOrderAndCrossTypePropertiesWithRollback() {
        var f = new Fixture();
        assertThrows(
                IllegalArgumentException.class,
                () -> f.write(Map.of(
                        "targets",
                        List.of(Map.of(
                                "kind", "art_mesh", "objectId", "mesh", "properties", Map.of("opacity", 1.5))))));

        var crossType = f.write(Map.of(
                "targets",
                List.of(
                        Map.of("kind", "art_mesh", "objectId", "mesh", "properties", Map.of("visible", false)),
                        Map.of("kind", "warp_deformer", "objectId", "warp", "properties", Map.of("drawOrder", 600)))));
        assertEquals(false, crossType.get("ok"));
        assertEquals("ROLLED_BACK", crossType.get("transactionOutcome"));
        assertTrue(f.entities.get("mesh").visible, "first target must roll back when second fails");
    }

    @Test
    void rejectsStaleDocumentScope() {
        var f = new Fixture();
        var out = f.readWithArgs(Map.of("documentId", "wrong", "kind", "art_mesh", "objectId", "mesh"));
        assertEquals(false, out.get("ok"));
        assertEquals("STALE_STATE", out.get("error"));
    }

    private static final class Entity {
        boolean visible = true;
        boolean locked = false;
        boolean culling = false;
        boolean invertedMask = false;
        float opacity = 1.0F;
        int drawOrder = 500;
        BlendMode blendMode = BlendMode.NORMAL;
        ColorComposition colorComposition = ColorComposition.NORMAL;
        Color multiplyColor = new Color(1.0F, 1.0F, 1.0F, 1.0F);
        Color screenColor = new Color(0.0F, 0.0F, 0.0F, 1.0F);

        Entity copy() {
            var e = new Entity();
            e.visible = visible;
            e.locked = locked;
            e.culling = culling;
            e.invertedMask = invertedMask;
            e.opacity = opacity;
            e.drawOrder = drawOrder;
            e.blendMode = blendMode;
            e.colorComposition = colorComposition;
            e.multiplyColor = multiplyColor;
            e.screenColor = screenColor;
            return e;
        }
    }

    private static final class Fixture {
        long revision = 1;
        int transactions;
        final Map<String, Entity> entities = new LinkedHashMap<>();

        final CubismModel model = proxy(CubismModel.class, (name, a) -> switch (name) {
            case "drawables" ->
                proxy(Drawables.class, (m, v) -> {
                    if (!m.equals("find")) throw new AssertionError(m);
                    return handle(((ArtMeshId) v[0]).value(), Drawable.class);
                });
            case "deformers" ->
                proxy(Deformers.class, (m, v) -> {
                    if (!m.equals("find")) throw new AssertionError(m);
                    String id = ((DeformerId) v[0]).value();
                    return id.equals("warp")
                            ? (Object) handle(id, WarpDeformer.class)
                            : handle(id, RotationDeformer.class);
                });
            default -> throw new AssertionError("Unexpected model call: " + name);
        });

        final AuthoringTransactionService service = new AuthoringTransactionService() {
            public <T> AuthoringTransactionResult<T> execute(
                    AuthoringTransactionOptions options, AuthoringTransactionWork<T> work) {
                transactions++;
                var original = new LinkedHashMap<String, Entity>();
                entities.forEach((k, v) -> original.put(k, v.copy()));
                var start = history();
                T value;
                try {
                    value = work.run();
                } catch (Exception failure) {
                    var r = new AuthoringTransactionReceipt("tx", options.label(), start, history(), Optional.empty());
                    entities.clear();
                    entities.putAll(original);
                    return AuthoringTransactionResult.rolledBack(r, failure.getMessage());
                }
                revision++;
                var r = new AuthoringTransactionReceipt("tx", options.label(), start, history(), Optional.of("entry"));
                return AuthoringTransactionResult.committed(value, r);
            }
        };

        final CubismFacade facade = proxy(CubismFacade.class, (name, a) -> {
            if (name.equals("authoringTransactions")) return service;
            throw new AssertionError(name);
        });

        final McpExecutionBridge execution =
                new McpExecutionBridge(FakeDirectUiScheduler.immediateWithAssertionLater());
        final McpToolCatalog tools = new McpSourcePropertiesDomain(
                        facade,
                        execution,
                        new McpAuthoringSnapshotStore(),
                        () -> new McpStoredAuthoringDomain.Context(model, binding()))
                .tools();

        Fixture() {
            entities.put("mesh", new Entity());
            entities.put("warp", new Entity());
            entities.put("rotation", new Entity());
        }

        <T> T handle(String id, Class<T> type) {
            if (!entities.containsKey(id)) throw new NoSuchElementException();
            return proxy(type, (name, a) -> {
                var e = entities.get(id);
                return switch (name) {
                    case "visible" -> e.visible;
                    case "locked" -> e.locked;
                    case "culling" -> e.culling;
                    case "invertedMask" -> e.invertedMask;
                    case "getOpacity" -> e.opacity;
                    case "drawOrder" -> e.drawOrder;
                    case "blendMode" -> e.blendMode;
                    case "multiplyColor" -> e.multiplyColor;
                    case "screenColor" -> e.screenColor;
                    case "setVisible" -> {
                        e.visible = (Boolean) a[0];
                        yield null;
                    }
                    case "setLocked" -> {
                        e.locked = (Boolean) a[0];
                        yield null;
                    }
                    case "setCulling" -> {
                        e.culling = (Boolean) a[0];
                        yield null;
                    }
                    case "setInvertedMask" -> {
                        e.invertedMask = (Boolean) a[0];
                        yield null;
                    }
                    case "setOpacity" -> {
                        e.opacity = (Float) a[0];
                        yield null;
                    }
                    case "setDrawOrder" -> {
                        e.drawOrder = (Integer) a[0];
                        yield null;
                    }
                    case "setColorComposition" -> {
                        e.colorComposition = (ColorComposition) a[0];
                        yield null;
                    }
                    case "setMultiplyColor" -> {
                        e.multiplyColor = (Color) a[0];
                        yield null;
                    }
                    case "setScreenColor" -> {
                        e.screenColor = (Color) a[0];
                        yield null;
                    }
                    default -> throw new AssertionError("Unexpected SDK call: " + name);
                };
            });
        }

        Map<String, Object> binding() {
            return Map.of(
                    "documentId",
                    "doc",
                    "modelId",
                    "model",
                    "historyGeneration",
                    1L,
                    "historyRevision",
                    revision,
                    "historyDocumentBinding",
                    "hd",
                    "historyManagerBinding",
                    "hm");
        }

        HistorySnapshot history() {
            return new HistorySnapshot(
                    HistorySnapshot.Availability.AVAILABLE, 1, revision, 0, List.of(), false, false, "hd", "hm");
        }

        Map<String, Object> read(String kind, String id) {
            return call(McpSourcePropertiesDomain.READ, Map.of("kind", kind, "objectId", id));
        }

        Map<String, Object> readWithArgs(Map<String, Object> args) {
            return call(McpSourcePropertiesDomain.READ, args);
        }

        Map<String, Object> write(Map<String, Object> args) {
            return call(McpSourcePropertiesDomain.WRITE, args);
        }

        @SuppressWarnings("unchecked")
        Map<String, Object> call(String name, Map<String, Object> args) {
            return (Map<String, Object>) tools.call(name, args).get("structuredContent");
        }
    }

    @SuppressWarnings("unchecked")
    static <T> T proxy(Class<T> type, BiFunction<String, Object[], Object> fn) {
        return (T) Proxy.newProxyInstance(
                type.getClassLoader(), new Class<?>[] {type}, (p, m, a) -> fn.apply(m.getName(), a));
    }
}
