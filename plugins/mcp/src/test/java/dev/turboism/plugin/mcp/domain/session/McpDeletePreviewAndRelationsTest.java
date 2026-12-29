package dev.turboism.plugin.mcp.domain.session;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.turboism.plugin.mcp.domain.common.McpToolCatalog;
import dev.turboism.plugin.mcp.domain.mesh.McpDrawableDomain;
import dev.turboism.plugin.mcp.support.McpOperationEffect;
import dev.turboism.plugin.mcp.transport.McpExecutionBridge;
import dev.turboism.sdk.cubism.CubismFacade;
import dev.turboism.sdk.cubism.DocumentKind;
import dev.turboism.sdk.cubism.DocumentSnapshot;
import dev.turboism.sdk.cubism.ModelSnapshot;
import dev.turboism.sdk.cubism.history.CubismHistory;
import dev.turboism.sdk.cubism.history.HistorySnapshot;
import dev.turboism.sdk.cubism.id.ArtMeshId;
import dev.turboism.sdk.cubism.id.DeformerId;
import dev.turboism.sdk.cubism.id.ModelId;
import dev.turboism.sdk.cubism.id.ParameterId;
import dev.turboism.sdk.cubism.model.Aliases;
import dev.turboism.sdk.cubism.model.ArtPaths;
import dev.turboism.sdk.cubism.model.CubismModel;
import dev.turboism.sdk.cubism.model.CubismModelAccess;
import dev.turboism.sdk.cubism.model.Drawable;
import dev.turboism.sdk.cubism.model.Drawables;
import dev.turboism.sdk.cubism.model.Glues;
import dev.turboism.sdk.cubism.model.ModelObjectCreateRequest;
import dev.turboism.sdk.cubism.model.ModelObjectDeletePolicy;
import dev.turboism.sdk.cubism.model.ModelObjectDescriptor;
import dev.turboism.sdk.cubism.model.ModelObjectKind;
import dev.turboism.sdk.cubism.model.ModelObjectOperationException;
import dev.turboism.sdk.cubism.model.ModelObjectReference;
import dev.turboism.sdk.cubism.model.ModelObjectService;
import dev.turboism.sdk.cubism.model.Parameter;
import dev.turboism.sdk.cubism.model.Parameters;
import dev.turboism.sdk.cubism.model.Part;
import dev.turboism.sdk.cubism.model.PartId;
import dev.turboism.sdk.cubism.model.Parts;
import dev.turboism.sdk.cubism.model.PhysicsSettings;
import dev.turboism.sdk.cubism.model.RotationDeformers;
import dev.turboism.sdk.cubism.model.WarpDeformers;
import dev.turboism.sdk.cubism.model.relations.ModelObjectDeletePreview;
import dev.turboism.sdk.cubism.model.relations.ModelObjectDeletePreviewRequest;
import dev.turboism.sdk.cubism.model.relations.ModelObjectReferenceGraph;
import dev.turboism.sdk.cubism.model.relations.ModelObjectStateToken;
import dev.turboism.sdk.cubism.model.relations.ModelReferencePage;
import dev.turboism.sdk.cubism.model.relations.ModelReferenceQuery;
import dev.turboism.sdk.cubism.service.clipmask.CubismClipMaskService;
import dev.turboism.sdk.cubism.service.query.ModelHierarchyQueryService;
import dev.turboism.sdk.cubism.service.query.SelectionQueryService;
import dev.turboism.sdk.cubism.service.read.CubismReadCapabilityService;
import dev.turboism.test.Stubs;
import dev.turboism.test.ui.FakeDirectUiScheduler;
import java.lang.reflect.Proxy;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.NoSuchElementException;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicLong;
import org.junit.jupiter.api.Test;

final class McpDeletePreviewAndRelationsTest {

    @Test
    void exposesReadOnlyDeletePreviewRelationsAndEnforcesCasOnSubsequentDelete() {
        final Harness harness = new Harness();
        final McpProductionDomainCatalog production = harness.productionCatalog();
        final McpToolCatalog drawableTools = harness.drawableDomain().tools();

        // 1. Verify read-only & idempotent tool annotations on both read tools.
        final Map<String, Object> modelReadTool = production.tools().definitions().stream()
                .filter(t -> McpProductionDomainCatalog.READ.equals(t.get("name")))
                .findFirst()
                .orElseThrow();
        final Map<String, Object> modelReadAnnotations = object(modelReadTool.get("annotations"));
        assertEquals(Boolean.TRUE, modelReadAnnotations.get("readOnlyHint"));
        assertEquals(Boolean.TRUE, modelReadAnnotations.get("idempotentHint"));

        final Map<String, Object> drawableReadTool = drawableTools.definitions().stream()
                .filter(t -> McpDrawableDomain.READ.equals(t.get("name")))
                .findFirst()
                .orElseThrow();
        final Map<String, Object> drawableReadAnnotations = object(drawableReadTool.get("annotations"));
        assertEquals(Boolean.TRUE, drawableReadAnnotations.get("readOnlyHint"));
        assertEquals(Boolean.TRUE, drawableReadAnnotations.get("idempotentHint"));
        assertEquals(
                McpOperationEffect.READ,
                drawableTools.registration(McpDrawableDomain.READ).effect());

        // 2. preview_delete on clipped ArtMeshBase -> BLOCKED under reject_referenced.
        final Map<String, Object> blockedPreview = object(production
                .call(
                        McpProductionDomainCatalog.READ,
                        Map.of(
                                "operation",
                                "preview_delete",
                                "kind",
                                "art_mesh",
                                "id",
                                "ArtMeshBase",
                                "policy",
                                "reject_referenced"))
                .get("structuredContent"));
        assertEquals(Boolean.TRUE, blockedPreview.get("ok"), blockedPreview.toString());
        assertEquals("preview_delete", blockedPreview.get("operation"));
        assertEquals("BLOCKED", blockedPreview.get("status"));
        assertEquals(1, object(blockedPreview.get("countsByCategory")).get("clip_mask"));
        final Map<String, Object> capturedState = object(blockedPreview.get("state"));
        assertNotNull(capturedState);
        assertEquals("doc-1", capturedState.get("documentId"));
        assertEquals("model-1", capturedState.get("modelId"));
        assertEquals(1L, ((Number) capturedState.get("historyGeneration")).longValue());
        assertEquals(1L, ((Number) capturedState.get("historyRevision")).longValue());
        // Preview is strictly read-only.
        assertTrue(harness.drawables.containsKey("ArtMeshBase"));

        // 3. relations query with direction=both and cursor pagination (limit=1).
        final Map<String, Object> relPage1 = object(production
                .call(
                        McpProductionDomainCatalog.READ,
                        Map.of(
                                "operation",
                                "relations",
                                "kind",
                                "art_mesh",
                                "id",
                                "ArtMeshBase",
                                "direction",
                                "both",
                                "limit",
                                1))
                .get("structuredContent"));
        assertEquals(Boolean.TRUE, relPage1.get("ok"), relPage1.toString());
        assertEquals("relations", relPage1.get("operation"));
        assertTrue(((Number) relPage1.get("totalCount")).intValue() >= 2);
        assertNotNull(relPage1.get("nextCursor"));

        final Map<String, Object> relPage2 = object(production
                .call(
                        McpProductionDomainCatalog.READ,
                        Map.of(
                                "operation",
                                "relations",
                                "kind",
                                "art_mesh",
                                "id",
                                "ArtMeshBase",
                                "direction",
                                "both",
                                "limit",
                                1,
                                "cursor",
                                relPage1.get("nextCursor")))
                .get("structuredContent"));
        assertEquals(Boolean.TRUE, relPage2.get("ok"), relPage2.toString());
        assertFalse(relPage1.get("edges").equals(relPage2.get("edges")));

        // 4. drawables.read preview_remove on leaf ArtMeshLeaf -> READY.
        final Map<String, Object> drawablePreview = object(drawableTools
                .call(McpDrawableDomain.READ, Map.of("operation", "preview_remove", "id", "ArtMeshLeaf"))
                .get("structuredContent"));
        assertEquals(Boolean.TRUE, drawablePreview.get("ok"), drawablePreview.toString());
        assertEquals("preview_remove", drawablePreview.get("operation"));
        assertEquals("READY", drawablePreview.get("status"));
        final Map<String, Object> leafState = object(drawablePreview.get("state"));
        assertNotNull(leafState);

        // 5. End-to-end CAS flow: mutate model revision -> delete with stale preview token is rejected ->
        //    re-preview -> delete with fresh token succeeds.
        harness.historyRevision.incrementAndGet();
        final Map<String, Object> staleDelete = object(production
                .call(
                        McpProductionDomainCatalog.WRITE,
                        Map.of(
                                "operation",
                                "delete",
                                "expectedState",
                                leafState,
                                "kind",
                                "art_mesh",
                                "id",
                                "ArtMeshLeaf",
                                "policy",
                                "reject_referenced",
                                "confirmDelete",
                                true))
                .get("structuredContent"));
        assertEquals(Boolean.FALSE, staleDelete.get("ok"));
        assertEquals("NOT_APPLIED", staleDelete.get("outcome"));
        assertEquals("STALE_STATE", object(staleDelete.get("error")).get("code"));
        assertTrue(harness.drawables.containsKey("ArtMeshLeaf"));

        final Map<String, Object> freshPreview = object(production
                .call(
                        McpProductionDomainCatalog.READ,
                        Map.of("operation", "preview_delete", "kind", "art_mesh", "id", "ArtMeshLeaf"))
                .get("structuredContent"));
        assertEquals("READY", freshPreview.get("status"));

        final Map<String, Object> deleted = object(production
                .call(
                        McpProductionDomainCatalog.WRITE,
                        Map.of(
                                "operation",
                                "delete",
                                "expectedState",
                                freshPreview.get("state"),
                                "kind",
                                "art_mesh",
                                "id",
                                "ArtMeshLeaf",
                                "policy",
                                "reject_referenced",
                                "confirmDelete",
                                true))
                .get("structuredContent"));
        assertEquals(Boolean.TRUE, deleted.get("ok"), deleted.toString());
        assertFalse(harness.drawables.containsKey("ArtMeshLeaf"));
    }

    @SuppressWarnings("unchecked")
    private static Map<String, Object> object(final Object value) {
        assertTrue(value instanceof Map<?, ?>, () -> "Expected JSON object, got: " + value);
        return (Map<String, Object>) value;
    }

    private static final class Harness {
        final AtomicLong historyRevision = new AtomicLong(1L);
        final Map<String, Drawable> drawables = new LinkedHashMap<>();
        final Part rootPart;
        final Parameter paramAngleX;
        final CubismModel model;
        final CubismFacade facade;
        final McpExecutionBridge execution =
                new McpExecutionBridge(FakeDirectUiScheduler.immediateWithUnsupportedLater());

        Harness() {
            this.rootPart = proxyPart("PartRoot", "Root");
            this.paramAngleX = proxyParameter("ParamAngleX", "Angle X");
            drawables.put(
                    "ArtMeshBase",
                    proxyDrawable("ArtMeshBase", "Base", Optional.of("PartRoot"), List.of(), List.of("ParamAngleX")));
            drawables.put(
                    "ArtMeshEye",
                    proxyDrawable("ArtMeshEye", "Eye", Optional.of("PartRoot"), List.of("ArtMeshBase"), List.of()));
            drawables.put("ArtMeshLeaf", proxyDrawable("ArtMeshLeaf", "Leaf", Optional.empty(), List.of(), List.of()));
            this.model = proxyModel();
            this.facade = proxyFacade();
        }

        McpProductionDomainCatalog productionCatalog() {
            final ModelObjectService service = new ModelObjectService() {
                @Override
                public List<ModelObjectDescriptor> list() {
                    return List.of();
                }

                @Override
                public ModelObjectDescriptor rename(final ModelObjectReference target, final String newName) {
                    throw new UnsupportedOperationException();
                }

                @Override
                public ModelObjectDescriptor reparent(
                        final ModelObjectReference target, final ModelObjectReference newParent, final int index) {
                    throw new UnsupportedOperationException();
                }

                @Override
                public ModelObjectDescriptor create(final ModelObjectCreateRequest request) {
                    throw new UnsupportedOperationException();
                }

                @Override
                public void delete(final ModelObjectReference target, final ModelObjectDeletePolicy policy) {
                    if (target.kind() == ModelObjectKind.ART_MESH && drawables.remove(target.id()) != null) {
                        historyRevision.incrementAndGet();
                        return;
                    }
                    throw new ModelObjectOperationException(
                            ModelObjectOperationException.Code.NOT_FOUND, "not found: " + target);
                }

                @Override
                public ModelObjectDeletePreview previewDelete(final ModelObjectDeletePreviewRequest request) {
                    return ModelObjectReferenceGraph.fromModel(model)
                            .previewDelete(
                                    request,
                                    Optional.of(
                                            new ModelObjectStateToken("doc-1", "model-1", 1L, historyRevision.get())));
                }

                @Override
                public ModelReferencePage queryRelations(final ModelReferenceQuery query) {
                    return ModelObjectReferenceGraph.fromModel(model).queryRelations(query);
                }
            };
            final McpTools tools = new McpTools(
                    service,
                    facade,
                    unsupportedProxy(ModelHierarchyQueryService.class),
                    unsupportedProxy(SelectionQueryService.class),
                    unsupportedProxy(CubismReadCapabilityService.class),
                    (CubismClipMaskService) List::of,
                    Stubs.noopLogger(),
                    execution);
            return new McpProductionDomainCatalog(tools);
        }

        McpDrawableDomain drawableDomain() {
            return new McpDrawableDomain(facade, execution);
        }

        @SuppressWarnings("unchecked")
        private static <T> T unsupportedProxy(final Class<T> iface) {
            return (T) Proxy.newProxyInstance(iface.getClassLoader(), new Class<?>[] {iface}, (p, m, a) -> {
                throw new UnsupportedOperationException(m.getName());
            });
        }

        private CubismModel proxyModel() {
            final Parts parts = (Parts) Proxy.newProxyInstance(
                    Parts.class.getClassLoader(), new Class<?>[] {Parts.class}, (p, m, a) -> switch (m.getName()) {
                        case "all" -> List.of(rootPart);
                        case "count" -> 1;
                        case "find" -> rootPart;
                        default -> throw new UnsupportedOperationException(m.getName());
                    });
            final Drawables drawableCol = (Drawables) Proxy.newProxyInstance(
                    Drawables.class.getClassLoader(),
                    new Class<?>[] {Drawables.class},
                    (p, m, a) -> switch (m.getName()) {
                        case "all" -> List.copyOf(drawables.values());
                        case "count" -> drawables.size();
                        case "find" -> {
                            final ArtMeshId id = (ArtMeshId) a[0];
                            final Drawable d = drawables.get(id.value());
                            if (d == null) {
                                throw new NoSuchElementException(id.value());
                            }
                            yield d;
                        }
                        case "remove" -> {
                            final Drawable d = (Drawable) a[0];
                            if (drawables.remove(d.id().value()) == null) {
                                throw new NoSuchElementException(d.id().value());
                            }
                            historyRevision.incrementAndGet();
                            yield null;
                        }
                        default -> throw new UnsupportedOperationException(m.getName());
                    });
            final WarpDeformers warps = emptyCollection(WarpDeformers.class);
            final RotationDeformers rotations = emptyCollection(RotationDeformers.class);
            final Glues glues = emptyCollection(Glues.class);
            final ArtPaths artPaths = emptyCollection(ArtPaths.class);
            final Aliases aliases = emptyCollection(Aliases.class);
            final Parameters params = (Parameters) Proxy.newProxyInstance(
                    Parameters.class.getClassLoader(),
                    new Class<?>[] {Parameters.class},
                    (p, m, a) -> switch (m.getName()) {
                        case "all" -> List.of(paramAngleX);
                        case "count" -> 1;
                        default -> throw new UnsupportedOperationException(m.getName());
                    });
            final PhysicsSettings physics = (PhysicsSettings) Proxy.newProxyInstance(
                    PhysicsSettings.class.getClassLoader(),
                    new Class<?>[] {PhysicsSettings.class},
                    (p, m, a) -> switch (m.getName()) {
                        case "sources" -> List.of();
                        default -> throw new UnsupportedOperationException(m.getName());
                    });
            return (CubismModel) Proxy.newProxyInstance(
                    CubismModel.class.getClassLoader(),
                    new Class<?>[] {CubismModel.class},
                    (p, m, a) -> switch (m.getName()) {
                        case "id" -> new ModelId("model-1");
                        case "openReadScope" -> (CubismModel.ReadScope) () -> {};
                        case "parts" -> parts;
                        case "drawables" -> drawableCol;
                        case "warpDeformers" -> warps;
                        case "rotationDeformers" -> rotations;
                        case "glues" -> glues;
                        case "artPaths" -> artPaths;
                        case "aliases" -> aliases;
                        case "parameters" -> params;
                        case "physicsSettings" -> physics;
                        default -> throw new UnsupportedOperationException(m.getName());
                    });
        }

        private CubismFacade proxyFacade() {
            final CubismHistory history = (CubismHistory) Proxy.newProxyInstance(
                    CubismHistory.class.getClassLoader(),
                    new Class<?>[] {CubismHistory.class},
                    (p, m, a) -> switch (m.getName()) {
                        case "snapshot" ->
                            new HistorySnapshot(
                                    HistorySnapshot.Availability.AVAILABLE,
                                    1L,
                                    historyRevision.get(),
                                    0,
                                    List.of(),
                                    false,
                                    false);
                        default -> throw new UnsupportedOperationException(m.getName());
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
                    (p, m, a) -> switch (m.getName()) {
                        case "activeDocument" -> Optional.of(doc);
                        case "history" -> history;
                        case "model" -> (CubismModelAccess) () -> model;
                        default -> throw new UnsupportedOperationException(m.getName());
                    });
        }

        @SuppressWarnings("unchecked")
        private static <T> T emptyCollection(final Class<T> iface) {
            return (T) Proxy.newProxyInstance(
                    iface.getClassLoader(), new Class<?>[] {iface}, (p, m, a) -> switch (m.getName()) {
                        case "all" -> List.of();
                        case "count" -> 0;
                        default -> throw new UnsupportedOperationException(m.getName());
                    });
        }

        private static Part proxyPart(final String id, final String name) {
            return (Part) Proxy.newProxyInstance(
                    Part.class.getClassLoader(), new Class<?>[] {Part.class}, (p, m, a) -> switch (m.getName()) {
                        case "id" -> new PartId(id);
                        case "name" -> name;
                        case "parentId" -> Optional.<PartId>empty();
                        case "maskIds" -> List.<ArtMeshId>of();
                        default -> throw new UnsupportedOperationException(m.getName());
                    });
        }

        private static Drawable proxyDrawable(
                final String id,
                final String name,
                final Optional<String> parentPartId,
                final List<String> maskIds,
                final List<String> parameterIds) {
            return (Drawable) Proxy.newProxyInstance(
                    Drawable.class.getClassLoader(),
                    new Class<?>[] {Drawable.class},
                    (p, m, a) -> switch (m.getName()) {
                        case "id" -> new ArtMeshId(id);
                        case "name" -> name;
                        case "parentPartId" -> parentPartId.map(PartId::new);
                        case "parentDeformerId" -> Optional.<DeformerId>empty();
                        case "maskIds" -> maskIds.stream().map(ArtMeshId::new).toList();
                        case "parameterIds" ->
                            parameterIds.stream().map(ParameterId::new).toList();
                        default -> throw new UnsupportedOperationException(m.getName());
                    });
        }

        private static Parameter proxyParameter(final String id, final String name) {
            return (Parameter) Proxy.newProxyInstance(
                    Parameter.class.getClassLoader(),
                    new Class<?>[] {Parameter.class},
                    (p, m, a) -> switch (m.getName()) {
                        case "id" -> new ParameterId(id);
                        case "name" -> Optional.of(name);
                        default -> throw new UnsupportedOperationException(m.getName());
                    });
        }
    }
}
