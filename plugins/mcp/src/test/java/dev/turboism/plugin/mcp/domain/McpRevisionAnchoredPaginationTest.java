package dev.turboism.plugin.mcp.domain;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.turboism.plugin.mcp.domain.common.McpListQuery;
import dev.turboism.plugin.mcp.domain.common.McpPromptCatalog;
import dev.turboism.plugin.mcp.domain.common.McpResourceCatalog;
import dev.turboism.plugin.mcp.domain.common.McpStoredAuthoringDomain;
import dev.turboism.plugin.mcp.domain.common.McpToolCatalog;
import dev.turboism.plugin.mcp.domain.mesh.artpath.McpArtPathDomain;
import dev.turboism.plugin.mcp.domain.mesh.artpath.McpGlueDomain;
import dev.turboism.plugin.mcp.domain.mesh.drawable.McpMaskDomain;
import dev.turboism.plugin.mcp.domain.session.McpProductionDomainCatalog;
import dev.turboism.plugin.mcp.domain.session.McpTools;
import dev.turboism.plugin.mcp.domain.session.document.McpSpatialSummaryDomain;
import dev.turboism.plugin.mcp.domain.session.parameter.McpParameterDomain;
import dev.turboism.plugin.mcp.support.McpExpectedState;
import dev.turboism.plugin.mcp.support.McpJsonSchema;
import dev.turboism.plugin.mcp.transport.McpExecutionBridge;
import dev.turboism.plugin.mcp.transport.McpHttpServerTestFixtures;
import dev.turboism.plugin.mcp.transport.McpProtocol;
import dev.turboism.sdk.cubism.CubismFacade;
import dev.turboism.sdk.cubism.CubismRuntimeSnapshot;
import dev.turboism.sdk.cubism.DocumentKind;
import dev.turboism.sdk.cubism.DocumentSnapshot;
import dev.turboism.sdk.cubism.ModelSnapshot;
import dev.turboism.sdk.cubism.ProjectSnapshot;
import dev.turboism.sdk.cubism.clipmask.PsdClipMaskDocumentSnapshot;
import dev.turboism.sdk.cubism.clipmask.PsdClipMaskDocumentSnapshot.PsdLayerSnapshot;
import dev.turboism.sdk.cubism.history.CubismHistory;
import dev.turboism.sdk.cubism.history.HistoryMoveResult;
import dev.turboism.sdk.cubism.history.HistorySnapshot;
import dev.turboism.sdk.cubism.id.ArtMeshId;
import dev.turboism.sdk.cubism.id.ArtPathId;
import dev.turboism.sdk.cubism.id.ParameterId;
import dev.turboism.sdk.cubism.model.ArtPath;
import dev.turboism.sdk.cubism.model.ArtPathBrushPreset;
import dev.turboism.sdk.cubism.model.ArtPaths;
import dev.turboism.sdk.cubism.model.CubismModel;
import dev.turboism.sdk.cubism.model.CubismModelAccess;
import dev.turboism.sdk.cubism.model.Drawable;
import dev.turboism.sdk.cubism.model.Drawables;
import dev.turboism.sdk.cubism.model.Glue;
import dev.turboism.sdk.cubism.model.GlueId;
import dev.turboism.sdk.cubism.model.Glues;
import dev.turboism.sdk.cubism.model.ModelObjectDescriptor;
import dev.turboism.sdk.cubism.model.ModelObjectKind;
import dev.turboism.sdk.cubism.model.ModelObjectReference;
import dev.turboism.sdk.cubism.model.Parameter;
import dev.turboism.sdk.cubism.model.ParameterDefinition;
import dev.turboism.sdk.cubism.model.ParameterType;
import dev.turboism.sdk.cubism.model.Parameters;
import dev.turboism.sdk.cubism.model.Part;
import dev.turboism.sdk.cubism.model.PartId;
import dev.turboism.sdk.cubism.model.Parts;
import dev.turboism.sdk.cubism.model.RotationDeformers;
import dev.turboism.sdk.cubism.model.WarpDeformers;
import dev.turboism.sdk.cubism.service.clipmask.CubismClipMaskService;
import dev.turboism.sdk.json.Json;
import dev.turboism.test.ui.FakeDirectUiScheduler;
import java.lang.reflect.Proxy;
import java.nio.charset.StandardCharsets;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicLong;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.BiFunction;
import org.junit.jupiter.api.Test;

final class McpRevisionAnchoredPaginationTest {

    @Test
    void listQueryParsesUriAnchorsAndRejectsPartialOrInvalidExpectedState() {
        final McpListQuery parsed = McpListQuery.parse(
                "turboism://active/model/parameters?page=2&pageSize=2&documentId=doc-1&modelId=model-1&historyGeneration=3&historyRevision=9");
        assertTrue(parsed.paged());
        assertTrue(parsed.hasExpectedState());

        for (String badUri : List.of(
                "turboism://active/model/parameters?documentId=doc-1",
                "turboism://active/model/parameters?documentId=doc-1&modelId=model-1&historyGeneration=3",
                "turboism://active/model/parameters?documentId=doc-1&modelId=model-1&historyGeneration=-1&historyRevision=0",
                "turboism://active/model/parameters?documentId=doc-1&modelId=model-1&historyGeneration=abc&historyRevision=0",
                "turboism://active/model/parameters?documentId=doc-1&documentId=doc-2&modelId=model-1&historyGeneration=1&historyRevision=1")) {
            final McpResourceCatalog.ResourceFailure failure =
                    assertThrows(McpResourceCatalog.ResourceFailure.class, () -> McpListQuery.parse(badUri));
            assertEquals(McpResourceCatalog.ResourceFailure.Kind.INVALID_QUERY, failure.kind());
        }

        for (Object invalidExpected : List.of(
                "not-an-object",
                Map.of("documentId", "doc-1"),
                Map.of(
                        "documentId",
                        "doc-1",
                        "modelId",
                        "model-1",
                        "historyGeneration",
                        1,
                        "historyRevision",
                        2,
                        "extra",
                        true),
                Map.of("documentId", "doc-1", "modelId", "model-1", "historyGeneration", -1, "historyRevision", 2))) {
            final Map<String, Object> args = new LinkedHashMap<>();
            args.put(McpListQuery.EXPECTED_STATE, invalidExpected);
            final McpExpectedState.ValidationException failure =
                    assertThrows(McpExpectedState.ValidationException.class, () -> new McpListQuery(args));
            assertEquals("INVALID_ARGUMENT", failure.code());
        }
    }

    @Test
    void modelOverviewAndClipMasksToolsAndResourcesEnforceRevisionAnchors() {
        final var reads = new McpHttpServerTestFixtures.FakeReadServices();
        final var service = new McpHttpServerTestFixtures.MutableObjects();
        service.put(new ModelObjectDescriptor(
                new ModelObjectReference(ModelObjectKind.PART, "PartA"), "Part A", Optional.empty()));
        service.put(new ModelObjectDescriptor(
                new ModelObjectReference(ModelObjectKind.PART, "PartB"), "Part B", Optional.empty()));
        service.put(new ModelObjectDescriptor(
                new ModelObjectReference(ModelObjectKind.PART, "PartC"), "Part C", Optional.empty()));
        reads.clipMasks.add(new CubismClipMaskService.ClipMaskRecord("MeshA", "guid-a", "Mesh A", false, List.of()));
        reads.clipMasks.add(new CubismClipMaskService.ClipMaskRecord("MeshB", "guid-b", "Mesh B", false, List.of()));
        reads.clipMasks.add(new CubismClipMaskService.ClipMaskRecord("MeshC", "guid-c", "Mesh C", false, List.of()));

        final AtomicReference<String> docId = new AtomicReference<>("DocA");
        final AtomicReference<String> modelId = new AtomicReference<>("ModelA");
        final AtomicLong generation = new AtomicLong(2L);
        final AtomicLong revision = new AtomicLong(5L);
        final AtomicReference<HistorySnapshot.Availability> availability =
                new AtomicReference<>(HistorySnapshot.Availability.AVAILABLE);

        Runnable syncFacade = () -> {
            final ModelSnapshot model =
                    new ModelSnapshot(modelId.get(), "Demo", List.of(), List.of(), List.of(), List.of());
            final DocumentSnapshot document = new DocumentSnapshot(
                    docId.get(),
                    "Demo",
                    "Models/Demo.cmo3",
                    Optional.empty(),
                    Optional.of(model),
                    DocumentKind.MODEL,
                    Optional.empty(),
                    Optional.empty());
            reads.cubism.document(document);
            reads.cubism.model(model);
            reads.cubism.history(mutableHistory(availability, generation, revision));
        };
        syncFacade.run();

        final McpTools tools = new McpTools(
                service,
                reads.cubism,
                reads.hierarchy,
                reads.selection,
                reads.read,
                reads.clipMasks,
                new McpHttpServerTestFixtures.CapturingLogger(),
                new McpExecutionBridge(FakeDirectUiScheduler.direct()));
        final McpProductionDomainCatalog catalog = new McpProductionDomainCatalog(tools);
        final McpResourceCatalog resourceCatalog = catalog.resourceCatalog();

        // 1. Tool pagination: model_overview_read
        final Map<String, Object> ovPage1 =
                structured(tools.call(McpTools.MODEL_OVERVIEW_READ, Map.of("page", 1, "pageSize", 2)));
        assertEquals(Boolean.TRUE, ovPage1.get("ok"));
        final Map<String, Object> anchor =
                object(object(ovPage1.get("pagination")).get("snapshotState"));
        assertEquals(anchor, ovPage1.get("snapshotState"));
        assertEquals("DocA", anchor.get("documentId"));
        assertEquals("ModelA", anchor.get("modelId"));
        assertEquals(2L, ((Number) anchor.get("historyGeneration")).longValue());
        assertEquals(5L, ((Number) anchor.get("historyRevision")).longValue());

        final Map<String, Object> ovPage2 = structured(
                tools.call(McpTools.MODEL_OVERVIEW_READ, Map.of("page", 2, "pageSize", 2, "expectedState", anchor)));
        assertEquals(Boolean.TRUE, ovPage2.get("ok"));
        assertEquals(1, list(ovPage2.get("objects")).size());
        assertEquals(anchor, object(ovPage2.get("pagination")).get("snapshotState"));

        // Revision bump -> STALE_STATE with recovery hint
        revision.set(6L);
        final Map<String, Object> ovStaleRev = structured(
                tools.call(McpTools.MODEL_OVERVIEW_READ, Map.of("page", 2, "pageSize", 2, "expectedState", anchor)));
        assertEquals(Boolean.FALSE, ovStaleRev.get("ok"));
        assertEquals("STALE_STATE", object(ovStaleRev.get("error")).get("code"));
        assertTrue(object(ovStaleRev.get("error")).get("message").toString().contains("page 1"));

        // Generation bump -> STALE_STATE
        revision.set(5L);
        generation.set(3L);
        final Map<String, Object> ovStaleGen = structured(
                tools.call(McpTools.MODEL_OVERVIEW_READ, Map.of("page", 2, "pageSize", 2, "expectedState", anchor)));
        assertEquals("STALE_STATE", object(ovStaleGen.get("error")).get("code"));

        // Document switch -> STALE_STATE
        generation.set(2L);
        docId.set("DocB");
        syncFacade.run();
        final Map<String, Object> ovStaleDoc = structured(
                tools.call(McpTools.MODEL_OVERVIEW_READ, Map.of("page", 2, "pageSize", 2, "expectedState", anchor)));
        assertEquals("STALE_STATE", object(ovStaleDoc.get("error")).get("code"));

        // Invalid expectedState -> INVALID_ARGUMENT
        docId.set("DocA");
        syncFacade.run();
        final Map<String, Object> ovInvalid = structured(tools.call(
                McpTools.MODEL_OVERVIEW_READ, Map.of("page", 1, "expectedState", Map.of("documentId", "DocA"))));
        assertEquals("INVALID_ARGUMENT", object(ovInvalid.get("error")).get("code"));

        // 2. Tool pagination: clip_masks_list
        final Map<String, Object> cmPage1 =
                structured(tools.call(McpTools.CLIP_MASKS_LIST, Map.of("page", 1, "pageSize", 2)));
        assertEquals(Boolean.TRUE, cmPage1.get("ok"));
        final Map<String, Object> cmAnchor =
                object(object(cmPage1.get("pagination")).get("snapshotState"));
        assertEquals(anchor, cmAnchor);
        final Map<String, Object> cmPage2 = structured(
                tools.call(McpTools.CLIP_MASKS_LIST, Map.of("page", 2, "pageSize", 2, "expectedState", cmAnchor)));
        assertEquals(Boolean.TRUE, cmPage2.get("ok"));
        assertEquals(1, list(cmPage2.get("clipMasks")).size());

        revision.set(9L);
        final Map<String, Object> cmStale = structured(
                tools.call(McpTools.CLIP_MASKS_LIST, Map.of("page", 2, "pageSize", 2, "expectedState", cmAnchor)));
        assertEquals("STALE_STATE", object(cmStale.get("error")).get("code"));
        assertTrue(object(cmStale.get("error")).get("message").toString().contains("page 1"));

        // 3. Resource pagination: overview & clip-masks + protocol STALE_STATE mapping
        final McpProtocol protocol =
                McpProtocol.forCatalogs(McpToolCatalog.empty(), resourceCatalog, McpPromptCatalog.defaults());
        revision.set(5L);
        final Map<String, Object> resPage1 =
                readResourcePayload(resourceCatalog, McpProductionDomainCatalog.MODEL_OVERVIEW + "?page=1&pageSize=2");
        assertEquals(anchor, object(resPage1.get("pagination")).get("snapshotState"));
        final Map<String, Object> resPage2 = readResourcePayload(
                resourceCatalog,
                McpProductionDomainCatalog.MODEL_OVERVIEW
                        + "?page=2&pageSize=2&documentId=DocA&modelId=ModelA&historyGeneration=2&historyRevision=5");
        assertEquals(1, list(resPage2.get("objects")).size());

        revision.set(6L);
        final Map<String, Object> rpcStale = object(protocol.handle(
                        Map.of(
                                "jsonrpc",
                                "2.0",
                                "id",
                                42,
                                "method",
                                "resources/read",
                                "params",
                                Map.of(
                                        "uri",
                                        McpProductionDomainCatalog.CLIP_MASKS
                                                + "?page=2&pageSize=2&documentId=DocA&modelId=ModelA&historyGeneration=2&historyRevision=5")))
                .body());
        final Map<String, Object> rpcError = object(rpcStale.get("error"));
        assertEquals(-32005L, ((Number) rpcError.get("code")).longValue());
        assertEquals("Resource state stale", rpcError.get("message"));
        assertEquals("STALE_STATE", object(rpcError.get("data")).get("code"));
        assertTrue(object(rpcError.get("data")).get("recovery").toString().contains("page 1"));

        // 4. History unavailable degradation boundary
        availability.set(HistorySnapshot.Availability.UNAVAILABLE);
        final Map<String, Object> unanchored =
                structured(tools.call(McpTools.MODEL_OVERVIEW_READ, Map.of("page", 1, "pageSize", 2)));
        assertEquals(Boolean.TRUE, unanchored.get("ok"));
        assertNull(unanchored.get("snapshotState"));
        assertEquals("UNAVAILABLE", unanchored.get("snapshotStateAvailability"));
        assertNull(object(unanchored.get("pagination")).get("snapshotState"));
        assertEquals("UNAVAILABLE", object(unanchored.get("pagination")).get("snapshotStateAvailability"));

        final Map<String, Object> anchoredUnavailable = structured(
                tools.call(McpTools.MODEL_OVERVIEW_READ, Map.of("page", 1, "pageSize", 2, "expectedState", anchor)));
        assertEquals(Boolean.FALSE, anchoredUnavailable.get("ok"));
        assertEquals(
                "HISTORY_UNAVAILABLE", object(anchoredUnavailable.get("error")).get("code"));
    }

    @Test
    void parameterResourceEnforcesRevisionAnchoredPagination() {
        final AtomicReference<String> docId = new AtomicReference<>("DocP");
        final AtomicReference<String> modelId = new AtomicReference<>("ModelP");
        final AtomicLong generation = new AtomicLong(1L);
        final AtomicLong revision = new AtomicLong(4L);
        final AtomicReference<HistorySnapshot.Availability> availability =
                new AtomicReference<>(HistorySnapshot.Availability.AVAILABLE);

        final List<Parameter> params =
                List.of(fakeParameter("ParamA", "A"), fakeParameter("ParamB", "B"), fakeParameter("ParamC", "C"));
        final List<ParameterDefinition> paramDefs = List.of(
                new ParameterDefinition(new ParameterId("ParamA"), "A", 0.0F, 0.0F, 10.0F, ParameterType.NORMAL, false),
                new ParameterDefinition(new ParameterId("ParamB"), "B", 0.0F, 0.0F, 10.0F, ParameterType.NORMAL, false),
                new ParameterDefinition(
                        new ParameterId("ParamC"), "C", 0.0F, 0.0F, 10.0F, ParameterType.NORMAL, false));
        final CubismModel model = proxy(CubismModel.class, (name, args) -> switch (name) {
            case "parameters" ->
                proxy(Parameters.class, (m, a) -> switch (m) {
                    case "all" -> params;
                    default -> throw new UnsupportedOperationException(m);
                });
            case "parameterDefinitions" ->
                proxy(dev.turboism.sdk.cubism.model.ParameterDefinitions.class, (m, a) -> switch (m) {
                    case "all" -> paramDefs;
                    default -> throw new UnsupportedOperationException(m);
                });
            default -> throw new UnsupportedOperationException(name);
        });
        final CubismFacade facade =
                mutableFacade(docId, modelId, availability, generation, revision, model, null, null);
        final McpParameterDomain domain =
                new McpParameterDomain(facade, new McpExecutionBridge(FakeDirectUiScheduler.direct()));
        final McpResourceCatalog catalog = domain.resourceCatalog();

        final Map<String, Object> page1 =
                readResourcePayload(catalog, McpParameterDomain.PARAMETERS_URI + "?page=1&pageSize=2");
        assertEquals(2, list(page1.get("parameters")).size());
        final Map<String, Object> anchor =
                object(object(page1.get("pagination")).get("snapshotState"));
        assertEquals("DocP", anchor.get("documentId"));
        assertEquals(4L, ((Number) anchor.get("historyRevision")).longValue());

        final Map<String, Object> page2 = readResourcePayload(
                catalog,
                McpParameterDomain.PARAMETERS_URI
                        + "?page=2&pageSize=2&documentId=DocP&modelId=ModelP&historyGeneration=1&historyRevision=4");
        assertEquals(1, list(page2.get("parameters")).size());
        assertEquals(anchor, object(page2.get("pagination")).get("snapshotState"));

        revision.set(5L);
        final McpResourceCatalog.ResourceFailure staleRev = assertThrows(
                McpResourceCatalog.ResourceFailure.class,
                () -> catalog.read(McpParameterDomain.PARAMETERS_URI
                        + "?page=2&pageSize=2&documentId=DocP&modelId=ModelP&historyGeneration=1&historyRevision=4"));
        assertEquals(McpResourceCatalog.ResourceFailure.Kind.STALE_STATE, staleRev.kind());
        assertTrue(staleRev.getMessage().contains("page 1"));

        revision.set(4L);
        generation.set(2L);
        final McpResourceCatalog.ResourceFailure staleGen = assertThrows(
                McpResourceCatalog.ResourceFailure.class,
                () -> catalog.read(McpParameterDomain.PARAMETERS_URI
                        + "?page=2&pageSize=2&documentId=DocP&modelId=ModelP&historyGeneration=1&historyRevision=4"));
        assertEquals(McpResourceCatalog.ResourceFailure.Kind.STALE_STATE, staleGen.kind());

        generation.set(1L);
        docId.set("DocOther");
        final McpResourceCatalog.ResourceFailure staleDoc = assertThrows(
                McpResourceCatalog.ResourceFailure.class,
                () -> catalog.read(McpParameterDomain.PARAMETERS_URI
                        + "?page=2&pageSize=2&documentId=DocP&modelId=ModelP&historyGeneration=1&historyRevision=4"));
        assertEquals(McpResourceCatalog.ResourceFailure.Kind.STALE_STATE, staleDoc.kind());

        docId.set("DocP");
        availability.set(HistorySnapshot.Availability.UNAVAILABLE);
        final Map<String, Object> degraded =
                readResourcePayload(catalog, McpParameterDomain.PARAMETERS_URI + "?page=1&pageSize=2");
        assertNull(degraded.get("snapshotState"));
        assertEquals("UNAVAILABLE", degraded.get("snapshotStateAvailability"));
        final McpResourceCatalog.ResourceFailure unavailable = assertThrows(
                McpResourceCatalog.ResourceFailure.class,
                () -> catalog.read(McpParameterDomain.PARAMETERS_URI
                        + "?page=1&pageSize=2&documentId=DocP&modelId=ModelP&historyGeneration=1&historyRevision=4"));
        assertEquals(McpResourceCatalog.ResourceFailure.Kind.UNAVAILABLE, unavailable.kind());
        assertTrue(unavailable.getMessage().contains("HISTORY_UNAVAILABLE"));
    }

    @Test
    void spatialSummaryEnforcesRevisionAnchoredPaginationAndOutputSchema() {
        final AtomicReference<String> docId = new AtomicReference<>("DocS");
        final AtomicReference<String> modelId = new AtomicReference<>("ModelS");
        final AtomicLong generation = new AtomicLong(1L);
        final AtomicLong revision = new AtomicLong(10L);

        final List<Part> parts = List.of(fakePart("Part1"), fakePart("Part2"), fakePart("Part3"));
        final CubismModel model = proxy(CubismModel.class, (name, args) -> switch (name) {
            case "canvas" -> throw new UnsupportedOperationException();
            case "parts" -> proxy(Parts.class, (m, a) -> parts);
            case "drawables" -> proxy(Drawables.class, (m, a) -> List.of());
            case "warpDeformers" -> proxy(WarpDeformers.class, (m, a) -> List.of());
            case "rotationDeformers" -> proxy(RotationDeformers.class, (m, a) -> List.of());
            default -> throw new UnsupportedOperationException(name);
        });
        final McpSpatialSummaryDomain domain = new McpSpatialSummaryDomain(
                new McpExecutionBridge(FakeDirectUiScheduler.direct()),
                () -> new McpStoredAuthoringDomain.Context(
                        model,
                        Map.of(
                                "documentId",
                                docId.get(),
                                "modelId",
                                modelId.get(),
                                "historyGeneration",
                                generation.get(),
                                "historyRevision",
                                revision.get(),
                                "historyDocumentBinding",
                                "hd",
                                "historyManagerBinding",
                                "hm")));
        final McpToolCatalog tools = domain.tools();
        final Map<String, Object> outputSchema =
                object(tools.definitions().get(0).get("outputSchema"));

        final Map<String, Object> page1 =
                structured(tools.call(McpSpatialSummaryDomain.READ, Map.of("page", 1, "pageSize", 2)));
        assertEquals(Boolean.TRUE, page1.get("ok"));
        assertTrue(McpJsonSchema.validates(page1, outputSchema), () -> McpJsonSchema.explain(page1, outputSchema));
        final Map<String, Object> anchor =
                object(object(page1.get("pagination")).get("snapshotState"));
        assertEquals(anchor, page1.get("snapshotState"));

        final Map<String, Object> page2 = structured(
                tools.call(McpSpatialSummaryDomain.READ, Map.of("page", 2, "pageSize", 2, "expectedState", anchor)));
        assertEquals(Boolean.TRUE, page2.get("ok"));
        assertEquals(1, list(page2.get("parts")).size());
        assertTrue(McpJsonSchema.validates(page2, outputSchema));

        revision.set(11L);
        final Map<String, Object> staleRev = structured(
                tools.call(McpSpatialSummaryDomain.READ, Map.of("page", 2, "pageSize", 2, "expectedState", anchor)));
        assertEquals(Boolean.FALSE, staleRev.get("ok"));
        assertEquals("STALE_STATE", staleRev.get("error"));
        assertTrue(staleRev.get("message").toString().contains("page 1"));

        revision.set(10L);
        generation.set(2L);
        final Map<String, Object> staleGen = structured(
                tools.call(McpSpatialSummaryDomain.READ, Map.of("page", 2, "pageSize", 2, "expectedState", anchor)));
        assertEquals("STALE_STATE", staleGen.get("error"));

        generation.set(1L);
        docId.set("DocOther");
        final Map<String, Object> staleDoc = structured(
                tools.call(McpSpatialSummaryDomain.READ, Map.of("page", 2, "pageSize", 2, "expectedState", anchor)));
        assertEquals("STALE_STATE", staleDoc.get("error"));

        docId.set("DocS");
        assertThrows(
                McpToolCatalog.SchemaMismatch.class,
                () -> tools.call(
                        McpSpatialSummaryDomain.READ,
                        Map.of("page", 1, "expectedState", Map.of("documentId", "DocS"))));
    }

    @Test
    void maskDryRunPreviewEnforcesRevisionAnchoredPaginationAndOutputSchema() {
        final AtomicReference<String> docId = new AtomicReference<>("DocM");
        final AtomicLong generation = new AtomicLong(1L);
        final AtomicLong revision = new AtomicLong(3L);

        final List<Drawable> drawables = List.of(fakeDrawable("m1"), fakeDrawable("m2"), fakeDrawable("m3"));
        final PsdClipMaskDocumentSnapshot psd = new PsdClipMaskDocumentSnapshot(
                "psd-1",
                "model.psd",
                List.of(
                        new PsdLayerSnapshot(
                                "l1", "Layer 1", false, List.of(new ArtMeshId("m1")), Optional.empty(), List.of()),
                        new PsdLayerSnapshot(
                                "l2", "Layer 2", false, List.of(new ArtMeshId("m2")), Optional.empty(), List.of()),
                        new PsdLayerSnapshot(
                                "l3", "Layer 3", false, List.of(new ArtMeshId("m3")), Optional.empty(), List.of())));
        final CubismModel model = proxy(CubismModel.class, (name, args) -> switch (name) {
            case "psdDocuments" -> List.of(psd);
            case "drawables" -> proxy(Drawables.class, (m, a) -> drawables);
            default -> throw new UnsupportedOperationException(name);
        });
        final CubismFacade facade = proxy(CubismFacade.class, (name, args) -> {
            throw new AssertionError("Unexpected facade call: " + name);
        });
        final McpMaskDomain domain = new McpMaskDomain(
                facade,
                new McpExecutionBridge(FakeDirectUiScheduler.direct()),
                () -> new McpStoredAuthoringDomain.Context(
                        model,
                        Map.of(
                                "documentId",
                                docId.get(),
                                "modelId",
                                "ModelM",
                                "historyGeneration",
                                generation.get(),
                                "historyRevision",
                                revision.get(),
                                "historyDocumentBinding",
                                "hd",
                                "historyManagerBinding",
                                "hm")));
        final McpToolCatalog tools = domain.tools();
        final Map<String, Object> outputSchema = object(tools.definitions().stream()
                .filter(d -> McpMaskDomain.IMPORT_PSD.equals(d.get("name")))
                .findFirst()
                .orElseThrow()
                .get("outputSchema"));

        final Map<String, Object> page1 =
                structured(tools.call(McpMaskDomain.IMPORT_PSD, Map.of("dryRun", true, "page", 1, "pageSize", 2)));
        assertEquals(Boolean.TRUE, page1.get("ok"));
        assertTrue(McpJsonSchema.validates(page1, outputSchema), () -> McpJsonSchema.explain(page1, outputSchema));
        final Map<String, Object> anchor =
                object(object(page1.get("pagination")).get("snapshotState"));
        assertEquals(anchor, page1.get("snapshotState"));

        final Map<String, Object> page2 = structured(tools.call(
                McpMaskDomain.IMPORT_PSD, Map.of("dryRun", true, "page", 2, "pageSize", 2, "expectedState", anchor)));
        assertEquals(Boolean.TRUE, page2.get("ok"));
        assertEquals(1, list(page2.get("layerBindings")).size());

        revision.set(4L);
        final Map<String, Object> staleRev = structured(tools.call(
                McpMaskDomain.IMPORT_PSD, Map.of("dryRun", true, "page", 2, "pageSize", 2, "expectedState", anchor)));
        assertEquals(Boolean.FALSE, staleRev.get("ok"));
        assertEquals("STALE_STATE", staleRev.get("error"));
        assertTrue(staleRev.get("message").toString().contains("page 1"));

        revision.set(3L);
        generation.set(2L);
        assertEquals(
                "STALE_STATE",
                structured(tools.call(
                                McpMaskDomain.IMPORT_PSD,
                                Map.of("dryRun", true, "page", 2, "pageSize", 2, "expectedState", anchor)))
                        .get("error"));

        generation.set(1L);
        docId.set("DocM2");
        assertEquals(
                "STALE_STATE",
                structured(tools.call(
                                McpMaskDomain.IMPORT_PSD,
                                Map.of("dryRun", true, "page", 2, "pageSize", 2, "expectedState", anchor)))
                        .get("error"));

        docId.set("DocM");
        assertThrows(
                McpToolCatalog.SchemaMismatch.class,
                () -> tools.call(
                        McpMaskDomain.IMPORT_PSD,
                        Map.of("dryRun", true, "page", 1, "expectedState", Map.of("documentId", "DocM"))));
    }

    @Test
    void artPathListBrushesAndGlueListEnforceRevisionAnchoredPagination() {
        final AtomicReference<String> docId = new AtomicReference<>("DocAG");
        final AtomicReference<String> modelId = new AtomicReference<>("ModelAG");
        final AtomicLong generation = new AtomicLong(4L);
        final AtomicLong revision = new AtomicLong(7L);
        final AtomicReference<HistorySnapshot.Availability> availability =
                new AtomicReference<>(HistorySnapshot.Availability.AVAILABLE);

        final List<ArtPath> artPaths = List.of(fakeArtPath("ap1"), fakeArtPath("ap2"), fakeArtPath("ap3"));
        final List<ArtPathBrushPreset> brushes = List.of(
                new ArtPathBrushPreset(
                        "b1",
                        "Brush 1",
                        Optional.of("B1"),
                        Optional.of("CUBIC"),
                        1.0F,
                        Optional.empty(),
                        Optional.empty(),
                        Optional.empty(),
                        Optional.empty()),
                new ArtPathBrushPreset(
                        "b2",
                        "Brush 2",
                        Optional.of("B2"),
                        Optional.of("CUBIC"),
                        1.0F,
                        Optional.empty(),
                        Optional.empty(),
                        Optional.empty(),
                        Optional.empty()),
                new ArtPathBrushPreset(
                        "b3",
                        "Brush 3",
                        Optional.of("B3"),
                        Optional.of("CUBIC"),
                        1.0F,
                        Optional.empty(),
                        Optional.empty(),
                        Optional.empty(),
                        Optional.empty()));
        final List<Glue> glues = List.of(fakeGlue("g1", 0), fakeGlue("g2", 1), fakeGlue("g3", 2));

        final ArtPaths artPathsApi = proxy(ArtPaths.class, (m, a) -> switch (m) {
            case "all" -> artPaths;
            case "brushes" -> brushes;
            case "providerVersion" -> Optional.of("5.3.05");
            default -> throw new UnsupportedOperationException(m);
        });
        final Glues gluesApi = proxy(Glues.class, (m, a) -> switch (m) {
            case "all" -> glues;
            case "providerVersion" -> Optional.of("5.3.05");
            default -> throw new UnsupportedOperationException(m);
        });
        final CubismModel model = proxy(CubismModel.class, (m, a) -> switch (m) {
            case "artPaths" -> artPathsApi;
            case "glues" -> gluesApi;
            default -> throw new UnsupportedOperationException(m);
        });
        final CubismFacade facade =
                mutableFacade(docId, modelId, availability, generation, revision, model, "5.3.05", "5.3.05");
        final McpExecutionBridge execution = new McpExecutionBridge(FakeDirectUiScheduler.direct());

        final McpToolCatalog artPathTools = new McpArtPathDomain(facade, execution).tools();
        final McpToolCatalog glueTools = new McpGlueDomain(facade, execution).tools();
        final Map<String, Object> artPathOutSchema =
                object(artPathTools.definitions().get(0).get("outputSchema"));
        final Map<String, Object> glueOutSchema =
                object(glueTools.definitions().get(0).get("outputSchema"));

        // ArtPath list & brushes
        for (String op : List.of("list", "brushes")) {
            final Map<String, Object> p1 = structured(artPathTools.call(
                    McpArtPathDomain.ART_PATHS_READ, Map.of("operation", op, "offset", 0, "limit", 2)));
            assertEquals(Boolean.TRUE, p1.get("ok"), p1::toString);
            assertTrue(
                    McpJsonSchema.validates(p1, artPathOutSchema), () -> McpJsonSchema.explain(p1, artPathOutSchema));
            final Map<String, Object> snap = object(object(p1.get("result")).get("snapshotState"));
            assertEquals("DocAG", snap.get("documentId"));
            assertEquals(7L, ((Number) snap.get("historyRevision")).longValue());

            final Map<String, Object> p2 = structured(artPathTools.call(
                    McpArtPathDomain.ART_PATHS_READ,
                    Map.of("operation", op, "offset", 2, "limit", 2, "expectedState", snap)));
            assertEquals(Boolean.TRUE, p2.get("ok"), p2::toString);
            assertEquals(1, list(object(p2.get("result")).get("items")).size());

            revision.set(8L);
            final Map<String, Object> staleRev = structured(artPathTools.call(
                    McpArtPathDomain.ART_PATHS_READ,
                    Map.of("operation", op, "offset", 2, "limit", 2, "expectedState", snap)));
            assertEquals(Boolean.FALSE, staleRev.get("ok"));
            assertEquals("STALE_STATE", object(staleRev.get("error")).get("code"));
            assertTrue(object(staleRev.get("error")).get("message").toString().contains("page 1"));

            revision.set(7L);
            generation.set(5L);
            assertEquals(
                    "STALE_STATE",
                    object(structured(artPathTools.call(
                                            McpArtPathDomain.ART_PATHS_READ,
                                            Map.of("operation", op, "offset", 2, "limit", 2, "expectedState", snap)))
                                    .get("error"))
                            .get("code"));

            generation.set(4L);
            docId.set("DocOther");
            assertEquals(
                    "STALE_STATE",
                    object(structured(artPathTools.call(
                                            McpArtPathDomain.ART_PATHS_READ,
                                            Map.of("operation", op, "offset", 2, "limit", 2, "expectedState", snap)))
                                    .get("error"))
                            .get("code"));

            docId.set("DocAG");
            assertThrows(
                    McpToolCatalog.SchemaMismatch.class,
                    () -> artPathTools.call(
                            McpArtPathDomain.ART_PATHS_READ,
                            Map.of(
                                    "operation",
                                    op,
                                    "offset",
                                    0,
                                    "limit",
                                    2,
                                    "expectedState",
                                    Map.of("documentId", "DocAG"))));
        }

        // Glue list
        final Map<String, Object> g1 = structured(
                glueTools.call(McpGlueDomain.GLUES_READ, Map.of("operation", "list", "offset", 0, "limit", 2)));
        assertEquals(Boolean.TRUE, g1.get("ok"), g1::toString);
        assertTrue(McpJsonSchema.validates(g1, glueOutSchema), () -> McpJsonSchema.explain(g1, glueOutSchema));
        final Map<String, Object> gSnap = object(object(g1.get("result")).get("snapshotState"));

        final Map<String, Object> g2 = structured(glueTools.call(
                McpGlueDomain.GLUES_READ,
                Map.of("operation", "list", "offset", 2, "limit", 2, "expectedState", gSnap)));
        assertEquals(Boolean.TRUE, g2.get("ok"), g2::toString);
        assertEquals(1, list(object(g2.get("result")).get("items")).size());

        revision.set(9L);
        final Map<String, Object> gStale = structured(glueTools.call(
                McpGlueDomain.GLUES_READ,
                Map.of("operation", "list", "offset", 2, "limit", 2, "expectedState", gSnap)));
        assertEquals("STALE_STATE", object(gStale.get("error")).get("code"));
        assertTrue(object(gStale.get("error")).get("message").toString().contains("page 1"));

        // History unavailable boundary for ArtPath & Glue
        revision.set(7L);
        availability.set(HistorySnapshot.Availability.UNAVAILABLE);
        final Map<String, Object> gDegraded = structured(
                glueTools.call(McpGlueDomain.GLUES_READ, Map.of("operation", "list", "offset", 0, "limit", 2)));
        assertEquals(Boolean.TRUE, gDegraded.get("ok"));
        assertNull(object(gDegraded.get("result")).get("snapshotState"));
        assertEquals("UNAVAILABLE", object(gDegraded.get("result")).get("snapshotStateAvailability"));
        assertTrue(McpJsonSchema.validates(gDegraded, glueOutSchema));

        final Map<String, Object> gAnchoredUnavailable = structured(glueTools.call(
                McpGlueDomain.GLUES_READ,
                Map.of("operation", "list", "offset", 0, "limit", 2, "expectedState", gSnap)));
        assertEquals(Boolean.FALSE, gAnchoredUnavailable.get("ok"));
        assertEquals(
                "HISTORY_UNAVAILABLE", object(gAnchoredUnavailable.get("error")).get("code"));
    }

    private static CubismHistory mutableHistory(
            final AtomicReference<HistorySnapshot.Availability> availability,
            final AtomicLong generation,
            final AtomicLong revision) {
        return new CubismHistory() {
            @Override
            public HistorySnapshot snapshot() {
                if (availability.get() != HistorySnapshot.Availability.AVAILABLE) {
                    return HistorySnapshot.unavailable();
                }
                return new HistorySnapshot(
                        availability.get(),
                        generation.get(),
                        revision.get(),
                        0,
                        List.of(),
                        false,
                        false,
                        "doc-binding",
                        "mgr-binding");
            }

            @Override
            public HistoryMoveResult moveTo(
                    final long expectedGeneration, final long expectedRevision, final int position) {
                throw new UnsupportedOperationException();
            }
        };
    }

    private static CubismFacade mutableFacade(
            final AtomicReference<String> docId,
            final AtomicReference<String> modelId,
            final AtomicReference<HistorySnapshot.Availability> availability,
            final AtomicLong generation,
            final AtomicLong revision,
            final CubismModel model,
            final String cubismVersion,
            final String runtimeVersion) {
        return new CubismFacade() {
            @Override
            public CubismRuntimeSnapshot runtime() {
                return null;
            }

            @Override
            public Optional<ProjectSnapshot> activeProject() {
                return Optional.empty();
            }

            @Override
            public Optional<DocumentSnapshot> activeDocument() {
                final ModelSnapshot ms =
                        new ModelSnapshot(modelId.get(), "Demo", List.of(), List.of(), List.of(), List.of());
                return Optional.of(new DocumentSnapshot(
                        docId.get(),
                        "Demo",
                        "Models/Demo.cmo3",
                        Optional.empty(),
                        Optional.of(ms),
                        DocumentKind.MODEL,
                        Optional.empty(),
                        Optional.empty()));
            }

            @Override
            public Optional<ModelSnapshot> activeModel() {
                return activeDocument().flatMap(DocumentSnapshot::model);
            }

            @Override
            public CubismHistory history() {
                return mutableHistory(availability, generation, revision);
            }

            @Override
            public CubismModelAccess model() {
                return new CubismModelAccess() {
                    @Override
                    public CubismModel active() {
                        return model;
                    }
                };
            }

            @Override
            public boolean isHostPresent() {
                return true;
            }
        };
    }

    private static Parameter fakeParameter(final String id, final String name) {
        return proxy(Parameter.class, (m, a) -> switch (m) {
            case "id" -> new ParameterId(id);
            case "name" -> Optional.of(name);
            case "value", "getValue" -> 0.0F;
            case "minimum", "getMinimumValue" -> 0.0F;
            case "maximum", "getMaximumValue" -> 10.0F;
            case "defaultValue", "getDefaultValue" -> 0.0F;
            case "definition" ->
                new ParameterDefinition(new ParameterId(id), name, 0.0F, 0.0F, 10.0F, ParameterType.NORMAL, false);
            case "groupId" -> Optional.empty();
            case "combined" -> false;
            case "decimalPlaces" -> java.util.OptionalInt.empty();
            case "snapEpsilon", "interpolationEpsilon", "description" -> Optional.empty();
            case "ui" ->
                proxy(dev.turboism.sdk.ui.appearance.model.ParameterAppearance.class, (u, ua) -> switch (u) {
                    case "parameterPaletteEntry" -> Optional.empty();
                    default -> Optional.empty();
                });
            default -> throw new UnsupportedOperationException(m);
        });
    }

    private static Part fakePart(final String id) {
        return proxy(Part.class, (m, a) -> switch (m) {
            case "id" -> new PartId(id);
            case "name" -> Optional.of(id);
            case "parentId" -> Optional.empty();
            case "visible" -> true;
            default -> throw new UnsupportedOperationException(m);
        });
    }

    private static Drawable fakeDrawable(final String id) {
        return proxy(Drawable.class, (m, a) -> switch (m) {
            case "id" -> new ArtMeshId(id);
            case "maskIds" -> List.of();
            case "invertedMask" -> false;
            default -> throw new UnsupportedOperationException(m);
        });
    }

    private static ArtPath fakeArtPath(final String id) {
        return proxy(ArtPath.class, (m, a) -> switch (m) {
            case "id" -> new ArtPathId(id);
            case "name" -> "Path " + id;
            case "index" -> 0;
            case "parentId", "parentPartId" -> Optional.empty();
            case "parentDeformerId" -> Optional.empty();
            case "visible", "visibleInHierarchy" -> true;
            case "locked", "lockedInHierarchy" -> false;
            case "opacity", "getOpacity" -> 1.0F;
            case "drawOrder" -> 500;
            case "blendMode", "colorComposition", "multiplyColor", "screenColor", "userData" -> null;
            case "brushGuid" -> Optional.empty();
            case "curveType" -> Optional.empty();
            case "lineAlignment" -> Optional.empty();
            case "divNum" -> 20;
            case "closed" -> false;
            case "controlPointCount" -> 2;
            case "controlPoints" -> List.of();
            case "clippingMaskIds" -> List.of();
            case "invertClippingMask" -> false;
            case "pointBindings" -> List.of();
            case "labelColor" -> Optional.empty();
            default -> throw new UnsupportedOperationException(m);
        });
    }

    private static Glue fakeGlue(final String id, final int index) {
        return proxy(Glue.class, (m, a) -> switch (m) {
            case "id" -> new GlueId(id);
            case "name" -> "Glue " + id;
            case "index" -> index;
            case "intensity" -> 0.5F;
            case "drawableAId" -> new ArtMeshId("ArtA");
            case "drawableBId" -> new ArtMeshId("ArtB");
            case "parameterIds" -> List.of();
            case "vertexBindings" -> List.of();
            default -> throw new UnsupportedOperationException(m);
        });
    }

    @SuppressWarnings("unchecked")
    private static Map<String, Object> readResourcePayload(final McpResourceCatalog catalog, final String uri) {
        final List<Map<String, Object>> contents = catalog.read(uri);
        assertEquals(1, contents.size());
        final String text = (String) contents.get(0).get("text");
        assertNotNull(text);
        return (Map<String, Object>) Json.parseObject(text.getBytes(StandardCharsets.UTF_8));
    }

    @SuppressWarnings("unchecked")
    private static Map<String, Object> structured(final Map<String, Object> envelope) {
        return (Map<String, Object>) envelope.get("structuredContent");
    }

    @SuppressWarnings("unchecked")
    private static Map<String, Object> object(final Object value) {
        return (Map<String, Object>) value;
    }

    @SuppressWarnings("unchecked")
    private static List<Object> list(final Object value) {
        return (List<Object>) value;
    }

    @SuppressWarnings("unchecked")
    private static <T> T proxy(final Class<T> type, final BiFunction<String, Object[], Object> fn) {
        return (T) Proxy.newProxyInstance(
                type.getClassLoader(), new Class<?>[] {type}, (p, m, a) -> fn.apply(m.getName(), a));
    }
}
