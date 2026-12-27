package dev.turboism.plugin.mcp.domain;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.turboism.plugin.mcp.support.McpOperationEffect;
import dev.turboism.plugin.mcp.transport.McpExecutionBridge;
import dev.turboism.sdk.cubism.CubismFacade;
import dev.turboism.sdk.cubism.DocumentKind;
import dev.turboism.sdk.cubism.DocumentSnapshot;
import dev.turboism.sdk.cubism.ModelSnapshot;
import dev.turboism.sdk.cubism.history.CubismHistory;
import dev.turboism.sdk.cubism.history.HistorySnapshot;
import dev.turboism.sdk.cubism.id.ArtMeshId;
import dev.turboism.sdk.cubism.model.ArtMeshGeometry;
import dev.turboism.sdk.cubism.model.CubismModel;
import dev.turboism.sdk.cubism.model.CubismModelAccess;
import dev.turboism.sdk.cubism.model.Drawable;
import dev.turboism.sdk.cubism.model.Drawables;
import dev.turboism.sdk.cubism.model.Part;
import dev.turboism.sdk.cubism.model.Point2;
import dev.turboism.test.ui.FakeDirectUiScheduler;
import java.lang.reflect.Proxy;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.NoSuchElementException;
import java.util.Optional;
import org.junit.jupiter.api.Test;

/** Unit tests for typed MCP drawable read, select, and write tools. */
final class McpDrawableDomainTest {

    @Test
    void readSelectAndWriteEnforceMetadataCasAndConfirmDelete() {
        final DrawableHarness harness = new DrawableHarness();
        final McpDrawableDomain domain = new McpDrawableDomain(harness.facade(), harness.execution());
        final McpToolCatalog tools = domain.tools();

        // Metadata: read/write are UI_THREAD & transactionEligible=true; select is EXTERNAL_SIDE_EFFECT & false.
        assertTrue(tools.registration(McpDrawableDomain.READ).transactionEligible());
        assertEquals(
                McpOperationEffect.READ,
                tools.registration(McpDrawableDomain.READ).effect());
        assertFalse(tools.registration(McpDrawableDomain.SELECT).transactionEligible());
        assertEquals(
                McpOperationEffect.EXTERNAL_SIDE_EFFECT,
                tools.registration(McpDrawableDomain.SELECT).effect());
        assertTrue(tools.registration(McpDrawableDomain.WRITE).transactionEligible());
        assertEquals(
                McpOperationEffect.UNDOABLE_WRITE,
                tools.registration(McpDrawableDomain.WRITE).effect());

        // 1. Read list and find.
        final Map<String, Object> listed = object(
                tools.call(McpDrawableDomain.READ, Map.of("operation", "list")).get("structuredContent"));
        assertEquals(Boolean.TRUE, listed.get("ok"), listed.toString());
        assertEquals(1, listed.get("count"));

        final Map<String, Object> found =
                object(tools.call(McpDrawableDomain.READ, Map.of("operation", "find", "id", "ArtMesh0"))
                        .get("structuredContent"));
        assertEquals(Boolean.TRUE, found.get("ok"), found.toString());
        assertEquals("ArtMesh0", object(found.get("drawable")).get("id"));

        // 2. Select updates host selection without touching history.
        final Map<String, Object> selected = object(tools.call(
                        McpDrawableDomain.SELECT,
                        Map.of(
                                "expectedState", harness.expectedState(),
                                "artMeshIds", List.of("ArtMesh0")))
                .get("structuredContent"));
        assertEquals(Boolean.TRUE, selected.get("ok"), selected.toString());
        assertEquals(List.of(new ArtMeshId("ArtMesh0")), harness.selectedIds);

        // 3. Create single drawable.
        final Map<String, Object> geometry = Map.of(
                "positions",
                List.of(Map.of("x", 0.0, "y", 0.0), Map.of("x", 10.0, "y", 0.0), Map.of("x", 0.0, "y", 10.0)),
                "uvs",
                List.of(Map.of("u", 0.0, "v", 0.0), Map.of("u", 1.0, "v", 0.0), Map.of("u", 0.0, "v", 1.0)),
                "triangleIndices",
                List.of(0, 1, 2));
        final Map<String, Object> created = object(tools.call(
                        McpDrawableDomain.WRITE,
                        Map.of(
                                "operation",
                                "create",
                                "expectedState",
                                harness.expectedState(),
                                "name",
                                "CreatedMesh",
                                "geometry",
                                geometry))
                .get("structuredContent"));
        assertEquals(Boolean.TRUE, created.get("ok"), created.toString());
        assertEquals("ArtMesh1", created.get("id"));
        assertEquals(3, created.get("vertexCount"));
        assertEquals(1, created.get("triangleCount"));

        // 4. Create with separate source geometry.
        final Map<String, Object> createdSource = object(tools.call(
                        McpDrawableDomain.WRITE,
                        Map.of(
                                "operation",
                                "create_with_source_geometry",
                                "expectedState",
                                harness.expectedState(),
                                "name",
                                "SourceMesh",
                                "sourceGeometry",
                                geometry,
                                "defaultPositions",
                                List.of(
                                        Map.of("x", 1.0, "y", 1.0),
                                        Map.of("x", 11.0, "y", 1.0),
                                        Map.of("x", 1.0, "y", 11.0))))
                .get("structuredContent"));
        assertEquals(Boolean.TRUE, createdSource.get("ok"), createdSource.toString());
        assertEquals("ArtMesh2", createdSource.get("id"));

        // 5. Remove without confirmDelete=true is rejected.
        final Map<String, Object> missingConfirm = object(tools.call(
                        McpDrawableDomain.WRITE,
                        Map.of(
                                "operation", "remove",
                                "expectedState", harness.expectedState(),
                                "id", "ArtMesh1"))
                .get("structuredContent"));
        assertEquals(Boolean.FALSE, missingConfirm.get("ok"));
        assertEquals("CONFIRM_DELETE_REQUIRED", missingConfirm.get("code"));
        assertTrue(harness.drawables.containsKey("ArtMesh1"));

        // 6. Remove with stale expectedState is rejected.
        final Map<String, Object> staleRemove = object(tools.call(
                        McpDrawableDomain.WRITE,
                        Map.of(
                                "operation",
                                "remove",
                                "expectedState",
                                Map.of(
                                        "documentId",
                                        "doc-1",
                                        "modelId",
                                        "model-1",
                                        "historyGeneration",
                                        1,
                                        "historyRevision",
                                        999),
                                "id",
                                "ArtMesh1",
                                "confirmDelete",
                                true))
                .get("structuredContent"));
        assertEquals(Boolean.FALSE, staleRemove.get("ok"));
        assertEquals("STALE_STATE", staleRemove.get("code"));
        assertTrue(harness.drawables.containsKey("ArtMesh1"));

        // 7. Remove with confirmDelete=true succeeds.
        final Map<String, Object> removed = object(tools.call(
                        McpDrawableDomain.WRITE,
                        Map.of(
                                "operation",
                                "remove",
                                "expectedState",
                                harness.expectedState(),
                                "id",
                                "ArtMesh1",
                                "confirmDelete",
                                true))
                .get("structuredContent"));
        assertEquals(Boolean.TRUE, removed.get("ok"), removed.toString());
        assertEquals("remove", removed.get("operation"));
        assertEquals("ArtMesh1", removed.get("id"));
        assertFalse(harness.drawables.containsKey("ArtMesh1"));
    }

    @SuppressWarnings("unchecked")
    private static Map<String, Object> object(final Object value) {
        return (Map<String, Object>) value;
    }

    private static final class DrawableHarness {
        final Map<String, Drawable> drawables = new LinkedHashMap<>();
        List<ArtMeshId> selectedIds = List.of();
        int nextId = 1;

        DrawableHarness() {
            drawables.put("ArtMesh0", drawableStub("ArtMesh0", "InitialMesh"));
        }

        McpExecutionBridge execution() {
            return new McpExecutionBridge(FakeDirectUiScheduler.immediateWithUnsupportedLater());
        }

        Map<String, Object> expectedState() {
            return Map.of("documentId", "doc-1", "modelId", "model-1", "historyGeneration", 1, "historyRevision", 0);
        }

        CubismFacade facade() {
            final Drawables drawableAccess = new Drawables() {
                @Override
                public List<Drawable> all() {
                    return new ArrayList<>(drawables.values());
                }

                @Override
                public Drawable find(final ArtMeshId id) {
                    final Drawable found = drawables.get(id.value());
                    if (found == null) throw new NoSuchElementException(id.value());
                    return found;
                }

                @Override
                public void select(final List<ArtMeshId> ids) {
                    selectedIds = List.copyOf(ids);
                }

                @Override
                public Drawable create(
                        final String name, final Part parent, final int index, final ArtMeshGeometry geometry) {
                    final String id = "ArtMesh" + nextId++;
                    final Drawable created = drawableStub(id, name);
                    drawables.put(id, created);
                    return created;
                }

                @Override
                public Drawable createWithSourceGeometry(
                        final String name,
                        final Part parent,
                        final int index,
                        final ArtMeshGeometry sourceGeometry,
                        final List<Point2> defaultPositions) {
                    final String id = "ArtMesh" + nextId++;
                    final Drawable created = drawableStub(id, name);
                    drawables.put(id, created);
                    return created;
                }

                @Override
                public void remove(final Drawable drawable) {
                    drawables.remove(drawable.id().value());
                }
            };
            final CubismModel model = (CubismModel) Proxy.newProxyInstance(
                    CubismModel.class.getClassLoader(),
                    new Class<?>[] {CubismModel.class},
                    (proxy, method, args) -> switch (method.getName()) {
                        case "id" -> "model-1";
                        case "drawables" -> drawableAccess;
                        default -> throw new UnsupportedOperationException(method.getName());
                    });
            final CubismHistory history = (CubismHistory) Proxy.newProxyInstance(
                    CubismHistory.class.getClassLoader(),
                    new Class<?>[] {CubismHistory.class},
                    (proxy, method, args) -> switch (method.getName()) {
                        case "snapshot" ->
                            new HistorySnapshot(
                                    HistorySnapshot.Availability.AVAILABLE, 1L, 0L, 0, List.of(), false, false);
                        default -> throw new UnsupportedOperationException(method.getName());
                    });
            final DocumentSnapshot doc = new DocumentSnapshot(
                    "doc-1",
                    "Doc One",
                    "model.cmo3",
                    Optional.empty(),
                    Optional.of(new ModelSnapshot("model-1", "Model One", List.of(), List.of(), List.of(), List.of())),
                    DocumentKind.MODEL,
                    Optional.empty(),
                    Optional.empty());
            return (CubismFacade) Proxy.newProxyInstance(
                    CubismFacade.class.getClassLoader(),
                    new Class<?>[] {CubismFacade.class},
                    (proxy, method, args) -> switch (method.getName()) {
                        case "activeDocument" -> Optional.of(doc);
                        case "model" -> (CubismModelAccess) () -> model;
                        case "history" -> history;
                        default -> throw new UnsupportedOperationException(method.getName());
                    });
        }

        private static Drawable drawableStub(final String id, final String name) {
            return (Drawable) Proxy.newProxyInstance(
                    Drawable.class.getClassLoader(),
                    new Class<?>[] {Drawable.class},
                    (proxy, method, args) -> switch (method.getName()) {
                        case "id" -> new ArtMeshId(id);
                        case "name" -> name;
                        case "textureIndex" -> 0;
                        case "drawOrder" -> 500;
                        case "renderOrder" -> 1;
                        case "getOpacity" -> 1.0f;
                        case "blendMode" -> dev.turboism.sdk.cubism.model.BlendMode.NORMAL;
                        case "parentPartId" -> Optional.empty();
                        case "parentDeformerId" -> Optional.empty();
                        case "vertexPositions" ->
                            new dev.turboism.sdk.cubism.model.FloatSequence() {
                                private final float[] values = {0.0f, 0.0f, 10.0f, 0.0f, 0.0f, 10.0f};

                                @Override
                                public int size() {
                                    return values.length;
                                }

                                @Override
                                public float get(final int index) {
                                    return values[index];
                                }
                            };
                        case "indices" ->
                            new dev.turboism.sdk.cubism.model.IntSequence() {
                                private final int[] values = {0, 1, 2};

                                @Override
                                public int size() {
                                    return values.length;
                                }

                                @Override
                                public int get(final int index) {
                                    return values[index];
                                }
                            };
                        case "toString" -> "Drawable[" + id + "]";
                        case "hashCode" -> id.hashCode();
                        case "equals" -> proxy == args[0];
                        default -> throw new UnsupportedOperationException(method.getName());
                    });
        }
    }
}
