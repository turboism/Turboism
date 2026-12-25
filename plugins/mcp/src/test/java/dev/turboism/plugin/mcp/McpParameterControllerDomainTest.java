package dev.turboism.plugin.mcp;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.turboism.sdk.cubism.id.ParameterId;
import dev.turboism.sdk.cubism.model.CubismModel;
import dev.turboism.sdk.cubism.model.ParameterControllerContactClamp;
import dev.turboism.sdk.cubism.model.ParameterControllerKind;
import dev.turboism.sdk.cubism.model.ParameterControllerMarker;
import dev.turboism.sdk.cubism.model.ParameterControllerPoint;
import dev.turboism.sdk.cubism.model.ParameterControllerPointKind;
import dev.turboism.sdk.cubism.model.ParameterControllerTargetTracking;
import dev.turboism.sdk.cubism.model.ParameterControllerTrackingMode;
import dev.turboism.sdk.cubism.model.ParameterControllers;
import dev.turboism.sdk.cubism.model.Point2;
import dev.turboism.sdk.json.Json;
import dev.turboism.sdk.permission.CubismPermissionException;
import dev.turboism.test.ui.FakeDirectUiScheduler;
import java.lang.reflect.Proxy;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.Test;

final class McpParameterControllerDomainTest {

    private static final McpExecutionBridge DIRECT =
            new McpExecutionBridge(FakeDirectUiScheduler.immediateWithUnsupportedLater());

    @Test
    void versionSupportCoversExact52Through53Only() {
        final McpParameterControllerDomain domain = new McpParameterControllerDomain(DIRECT, () -> {
            throw new AssertionError("not invoked");
        });
        final McpToolCatalog catalog = domain.tools();
        final McpRegisteredTool readTool = catalog.registration(McpParameterControllerDomain.READ);
        final McpRegisteredTool applyTool = catalog.registration(McpParameterControllerDomain.APPLY);

        assertEquals(McpOperationEffect.READ, readTool.effect());
        assertEquals(McpOperationEffect.UNDOABLE_WRITE, applyTool.effect());
        assertFalse(readTool.versionSupport().supportedVersions().contains("5.1.03"));
        assertTrue(readTool.versionSupport().supportedVersions().contains("5.2.00"));
        assertTrue(readTool.versionSupport().supportedVersions().contains("5.3.05"));
        assertFalse(applyTool.versionSupport().supportedVersions().contains("5.1.03"));
        assertTrue(applyTool.versionSupport().supportedVersions().contains("5.2.00"));
        assertTrue(applyTool.versionSupport().supportedVersions().contains("5.3.05"));
    }

    @Test
    void readUpsertRemoveAndJsonRoundTripWithStatePreconditionAndStandaloneUndo() {
        final Map<String, ParameterControllerMarker> store = new LinkedHashMap<>();
        final AtomicLong revision = new AtomicLong(1L);
        final AtomicInteger idSeq = new AtomicInteger(1);
        final AtomicReference<String> exportedJson = new AtomicReference<>("{\"Version\":3,\"Controllers\":[]}");

        final ParameterControllers handle = new ParameterControllers() {
            @Override
            public List<ParameterControllerMarker> controllers() {
                return List.copyOf(store.values());
            }

            @Override
            public List<ParameterControllerPoint> points() {
                return List.of();
            }

            @Override
            public void upsertController(final ControllerSpec spec) {
                final String guid =
                        spec.controllerGuid() != null ? spec.controllerGuid() : "guid-" + idSeq.getAndIncrement();
                final List<String> pts = spec.kind() == ParameterControllerKind.DIRECTION
                        ? List.of(guid + "-p0", guid + "-p1")
                        : List.of(guid + "-p0");
                store.put(guid, new ParameterControllerMarker() {
                    @Override
                    public String guid() {
                        return guid;
                    }

                    @Override
                    public String name() {
                        return spec.name();
                    }

                    @Override
                    public ParameterControllerKind kind() {
                        return spec.kind();
                    }

                    @Override
                    public boolean standAlone() {
                        return spec.standAlone();
                    }

                    @Override
                    public List<ParameterId> controlParameterIds() {
                        return spec.controlParameterIds();
                    }

                    @Override
                    public List<String> pointGuids() {
                        return pts;
                    }

                    @Override
                    public Optional<ParameterControllerTargetTracking> targetTracking() {
                        return Optional.ofNullable(spec.targetTracking());
                    }
                });
                revision.incrementAndGet();
            }

            @Override
            public void removeController(final String controllerGuid) {
                store.remove(controllerGuid);
                revision.incrementAndGet();
            }

            @Override
            public String exportJson() {
                return exportedJson.get();
            }

            @Override
            public void importJson(final String json) {
                exportedJson.set(json);
                revision.incrementAndGet();
            }
        };

        final CubismModel model = modelWithControllers(handle);
        final McpParameterControllerDomain domain =
                new McpParameterControllerDomain(DIRECT, () -> context(model, revision.get()));
        final McpToolCatalog catalog = domain.tools();

        final Map<String, Object> read1 =
                unwrap(catalog.call(McpParameterControllerDomain.READ, Map.of("includeJson", true)));
        assertEquals(Boolean.TRUE, read1.get("ok"));
        assertEquals(0, ((Number) read1.get("controllerCount")).intValue());
        assertEquals("{\"Version\":3,\"Controllers\":[]}", read1.get("json"));
        @SuppressWarnings("unchecked")
        final Map<String, Object> state1 = (Map<String, Object>) read1.get("state");
        assertNotNull(state1);

        final Map<String, Object> upsertResp = unwrap(catalog.call(
                McpParameterControllerDomain.APPLY,
                Map.of(
                        "expectedState",
                        state1,
                        "operation",
                        McpParameterControllerDomain.OP_UPSERT_CONTROLLER,
                        "name",
                        "HeadAim",
                        "kind",
                        "DIRECTION",
                        "standAlone",
                        true,
                        "controlParameterIds",
                        List.of("ParamAngleX", "ParamAngleY"))));
        assertEquals(Boolean.TRUE, upsertResp.get("ok"));
        assertEquals("STANDALONE_NATIVE_UNDO", upsertResp.get("undoEnvelope"));
        assertEquals(1, ((Number) upsertResp.get("controllerCount")).intValue());

        // Stale state rejected
        final Map<String, Object> staleResp = unwrap(catalog.call(
                McpParameterControllerDomain.APPLY,
                Map.of(
                        "expectedState",
                        state1,
                        "operation",
                        McpParameterControllerDomain.OP_REMOVE_CONTROLLER,
                        "controllerGuid",
                        "guid-1")));
        assertEquals("STALE_STATE", errorCode(staleResp));
        assertEquals(1, store.size());

        @SuppressWarnings("unchecked")
        final Map<String, Object> state2 = (Map<String, Object>) upsertResp.get("state");
        final Map<String, Object> importResp = unwrap(catalog.call(
                McpParameterControllerDomain.APPLY,
                Map.of(
                        "expectedState",
                        state2,
                        "operation",
                        McpParameterControllerDomain.OP_IMPORT_JSON,
                        "json",
                        "{\"Version\":3,\"Controllers\":[{\"Name\":\"Imported\"}]}")));
        assertEquals(Boolean.TRUE, importResp.get("ok"));
        assertEquals("STANDALONE_NATIVE_UNDO", importResp.get("undoEnvelope"));

        @SuppressWarnings("unchecked")
        final Map<String, Object> state3 = (Map<String, Object>) importResp.get("state");
        final Map<String, Object> removeResp = unwrap(catalog.call(
                McpParameterControllerDomain.APPLY,
                Map.of(
                        "expectedState",
                        state3,
                        "operation",
                        McpParameterControllerDomain.OP_REMOVE_CONTROLLER,
                        "controllerGuid",
                        "guid-1")));
        assertEquals(Boolean.TRUE, removeResp.get("ok"));
        assertEquals(0, ((Number) removeResp.get("controllerCount")).intValue());
    }

    @Test
    void rejectsOutOfRangeWeightUnsupportedVersionAndPermissionDenied() {
        final ParameterControllers unsupported = () -> {
            throw new UnsupportedOperationException("5.1.x unsupported");
        };
        final McpParameterControllerDomain domain =
                new McpParameterControllerDomain(DIRECT, () -> context(modelWithControllers(unsupported), 1L));
        final McpToolCatalog catalog = domain.tools();

        assertEquals("UNAVAILABLE", errorCode(unwrap(catalog.call(McpParameterControllerDomain.READ, Map.of()))));

        // Weight > 100 rejected by schema
        assertThrows(
                IllegalArgumentException.class,
                () -> catalog.call(
                        McpParameterControllerDomain.APPLY,
                        Map.of(
                                "expectedState",
                                stateMap(1L),
                                "operation",
                                McpParameterControllerDomain.OP_UPSERT_CONTROLLER,
                                "name",
                                "Eye",
                                "kind",
                                "SINGLE_POINT",
                                "targetTracking",
                                Map.of("targetControllerGuid", "g-0", "weight", 150.0))));

        final ParameterControllers denied = () -> {
            throw new CubismPermissionException("denied");
        };
        final McpParameterControllerDomain deniedDomain =
                new McpParameterControllerDomain(DIRECT, () -> context(modelWithControllers(denied), 1L));
        assertEquals(
                "PERMISSION_DENIED",
                errorCode(unwrap(deniedDomain.tools().call(McpParameterControllerDomain.READ, Map.of()))));
    }

    @Test
    void lineOperationsCalculationOrderAndPreviewBakeWorkHeadlessly() {
        final AtomicLong revision = new AtomicLong(1L);
        final AtomicReference<List<ParameterControllers.CalculationOrderEntry>> calcOrder =
                new AtomicReference<>(List.of(
                        new ParameterControllers.CalculationOrderEntry("track-a", "head-a", List.of("head-a"), true),
                        new ParameterControllers.CalculationOrderEntry("track-b", "head-b", List.of("head-b"), false)));

        final ParameterControllers handle = new ParameterControllers() {
            @Override
            public List<ParameterControllerMarker> controllers() {
                return List.of();
            }

            @Override
            public List<ParameterControllerPoint> points() {
                return List.of();
            }

            @Override
            public String convertToLineController(final String startControllerGuid, final String endControllerGuid) {
                revision.incrementAndGet();
                return "line-" + startControllerGuid + "-" + endControllerGuid;
            }

            @Override
            public List<String> splitLineController(final String lineControllerGuid) {
                revision.incrementAndGet();
                return List.of(lineControllerGuid + "-s1", lineControllerGuid + "-s2");
            }

            @Override
            public String reverseLineControllerDirection(final String lineControllerGuid) {
                revision.incrementAndGet();
                return lineControllerGuid + "-rev";
            }

            @Override
            public List<CalculationOrderEntry> calculationOrder() {
                return calcOrder.get();
            }

            @Override
            public void setCalculationOrder(final List<CalculationOrderUpdate> order) {
                calcOrder.set(order.stream()
                        .map(u -> new CalculationOrderEntry(
                                "track-" + u.headControllerGuid(),
                                u.headControllerGuid(),
                                List.of(u.headControllerGuid()),
                                u.enabled()))
                        .toList());
                revision.incrementAndGet();
            }

            @Override
            public PreviewBakeResult previewBake() {
                revision.incrementAndGet();
                return new PreviewBakeResult(2, List.of("head-a", "head-b"), true);
            }
        };

        final McpParameterControllerDomain domain =
                new McpParameterControllerDomain(DIRECT, () -> context(modelWithControllers(handle), revision.get()));
        final McpToolCatalog catalog = domain.tools();

        // Read with includeCalculationOrder=true
        final Map<String, Object> readResp =
                unwrap(catalog.call(McpParameterControllerDomain.READ, Map.of("includeCalculationOrder", true)));
        assertEquals(Boolean.TRUE, readResp.get("ok"));
        @SuppressWarnings("unchecked")
        final List<Map<String, Object>> orderList = (List<Map<String, Object>>) readResp.get("calculationOrder");
        assertEquals(2, orderList.size());
        assertEquals("track-a", orderList.get(0).get("trackGuid"));
        assertEquals("head-a", orderList.get(0).get("headControllerGuid"));
        assertEquals(Boolean.TRUE, orderList.get(0).get("enabled"));
        @SuppressWarnings("unchecked")
        final Map<String, Object> s1 = (Map<String, Object>) readResp.get("state");

        // convert_to_line
        final Map<String, Object> convResp = unwrap(catalog.call(
                McpParameterControllerDomain.APPLY,
                Map.of(
                        "expectedState",
                        s1,
                        "operation",
                        McpParameterControllerDomain.OP_CONVERT_TO_LINE,
                        "startControllerGuid",
                        "p1",
                        "endControllerGuid",
                        "p2")));
        assertEquals(Boolean.TRUE, convResp.get("ok"));
        assertEquals("line-p1-p2", convResp.get("createdControllerGuid"));
        @SuppressWarnings("unchecked")
        final Map<String, Object> s2 = (Map<String, Object>) convResp.get("state");

        // split_line
        final Map<String, Object> splitResp = unwrap(catalog.call(
                McpParameterControllerDomain.APPLY,
                Map.of(
                        "expectedState",
                        s2,
                        "operation",
                        McpParameterControllerDomain.OP_SPLIT_LINE,
                        "lineControllerGuid",
                        "line-p1-p2")));
        assertEquals(Boolean.TRUE, splitResp.get("ok"));
        assertEquals(List.of("line-p1-p2-s1", "line-p1-p2-s2"), splitResp.get("createdControllerGuids"));
        @SuppressWarnings("unchecked")
        final Map<String, Object> s3 = (Map<String, Object>) splitResp.get("state");

        // reverse_line_direction
        final Map<String, Object> revResp = unwrap(catalog.call(
                McpParameterControllerDomain.APPLY,
                Map.of(
                        "expectedState",
                        s3,
                        "operation",
                        McpParameterControllerDomain.OP_REVERSE_LINE_DIRECTION,
                        "lineControllerGuid",
                        "line-p1-p2")));
        assertEquals(Boolean.TRUE, revResp.get("ok"));
        assertEquals("line-p1-p2-rev", revResp.get("createdControllerGuid"));
        @SuppressWarnings("unchecked")
        final Map<String, Object> s4 = (Map<String, Object>) revResp.get("state");

        // set_calculation_order
        final Map<String, Object> orderResp = unwrap(catalog.call(
                McpParameterControllerDomain.APPLY,
                Map.of(
                        "expectedState",
                        s4,
                        "operation",
                        McpParameterControllerDomain.OP_SET_CALCULATION_ORDER,
                        "calculationOrder",
                        List.of(
                                Map.of("headControllerGuid", "head-b", "enabled", true),
                                Map.of("headControllerGuid", "head-a", "enabled", false)))));
        assertEquals(Boolean.TRUE, orderResp.get("ok"));
        @SuppressWarnings("unchecked")
        final List<Map<String, Object>> updatedOrder = (List<Map<String, Object>>) orderResp.get("calculationOrder");
        assertEquals(2, updatedOrder.size());
        assertEquals("head-b", updatedOrder.get(0).get("headControllerGuid"));
        assertEquals(Boolean.TRUE, updatedOrder.get(0).get("enabled"));
        @SuppressWarnings("unchecked")
        final Map<String, Object> s5 = (Map<String, Object>) orderResp.get("state");

        // preview_bake
        final Map<String, Object> bakeResp = unwrap(catalog.call(
                McpParameterControllerDomain.APPLY,
                Map.of("expectedState", s5, "operation", McpParameterControllerDomain.OP_PREVIEW_BAKE)));
        assertEquals(Boolean.TRUE, bakeResp.get("ok"));
        @SuppressWarnings("unchecked")
        final Map<String, Object> bakeObj = (Map<String, Object>) bakeResp.get("previewBake");
        assertEquals(2, ((Number) bakeObj.get("bakedGroupCount")).intValue());
        assertEquals(List.of("head-a", "head-b"), bakeObj.get("bakedHeadControllerGuids"));
        assertEquals(Boolean.TRUE, bakeObj.get("succeeded"));
        assertEquals("STANDALONE_NATIVE_UNDO", bakeResp.get("undoEnvelope"));
    }

    @Test
    void pointLifecycleAndPointBoundUpsertWorkThroughMcp() {
        final Map<String, ParameterControllerPoint> pointStore = new LinkedHashMap<>();
        final Map<String, ParameterControllerMarker> controllerStore = new LinkedHashMap<>();
        final AtomicLong revision = new AtomicLong(1L);
        final AtomicInteger pointSeq = new AtomicInteger(1);
        final AtomicInteger ctrlSeq = new AtomicInteger(1);

        final ParameterControllers handle = new ParameterControllers() {
            @Override
            public List<ParameterControllerMarker> controllers() {
                return List.copyOf(controllerStore.values());
            }

            @Override
            public List<ParameterControllerPoint> points() {
                return List.copyOf(pointStore.values());
            }

            @Override
            public String upsertPoint(final PointSpec spec) {
                final String guid = spec.pointGuid() != null ? spec.pointGuid() : "pt-" + pointSeq.getAndIncrement();
                final ParameterControllerPoint point = spec.kind() == ParameterControllerPointKind.ART_MESH
                        ? new ParameterControllerPoint(
                                guid,
                                ParameterControllerPointKind.ART_MESH,
                                true,
                                spec.drawableId(),
                                spec.triangle(),
                                spec.canvasPosition() != null ? spec.canvasPosition() : new Point2(10f, 20f))
                        : new ParameterControllerPoint(
                                guid,
                                ParameterControllerPointKind.INSTANT_DRAG,
                                false,
                                null,
                                null,
                                spec.canvasPosition());
                pointStore.put(guid, point);
                revision.incrementAndGet();
                return guid;
            }

            @Override
            public void movePoint(final String pointGuid, final PointPosition position) {
                final ParameterControllerPoint existing = pointStore.get(pointGuid);
                if (existing == null) {
                    throw new IllegalArgumentException("Unknown point: " + pointGuid);
                }
                final ParameterControllerPoint moved = existing.kind() == ParameterControllerPointKind.INSTANT_DRAG
                        ? new ParameterControllerPoint(
                                pointGuid,
                                ParameterControllerPointKind.INSTANT_DRAG,
                                false,
                                null,
                                null,
                                position.canvasPosition())
                        : new ParameterControllerPoint(
                                pointGuid,
                                ParameterControllerPointKind.ART_MESH,
                                true,
                                position.drawableId() != null ? position.drawableId() : existing.drawableId(),
                                position.triangle() != null ? position.triangle() : existing.triangle(),
                                position.canvasPosition() != null
                                        ? position.canvasPosition()
                                        : existing.canvasPosition());
                pointStore.put(pointGuid, moved);
                revision.incrementAndGet();
            }

            @Override
            public void removePoint(final String pointGuid) {
                for (final ParameterControllerMarker marker : controllerStore.values()) {
                    if (marker.pointGuids().contains(pointGuid)) {
                        throw new IllegalStateException("Point still referenced: " + pointGuid);
                    }
                }
                pointStore.remove(pointGuid);
                revision.incrementAndGet();
            }

            @Override
            public void upsertController(final ControllerSpec spec) {
                final String guid =
                        spec.controllerGuid() != null ? spec.controllerGuid() : "ctrl-" + ctrlSeq.getAndIncrement();
                final List<String> resolvedPointGuids;
                if (!spec.pointGuids().isEmpty()) {
                    resolvedPointGuids = spec.pointGuids();
                } else if (!spec.points().isEmpty()) {
                    resolvedPointGuids =
                            spec.points().stream().map(this::upsertPoint).toList();
                } else {
                    resolvedPointGuids = List.of();
                }
                controllerStore.put(guid, new ParameterControllerMarker() {
                    @Override
                    public String guid() {
                        return guid;
                    }

                    @Override
                    public String name() {
                        return spec.name();
                    }

                    @Override
                    public ParameterControllerKind kind() {
                        return spec.kind();
                    }

                    @Override
                    public boolean standAlone() {
                        return spec.standAlone();
                    }

                    @Override
                    public List<ParameterId> controlParameterIds() {
                        return spec.controlParameterIds();
                    }

                    @Override
                    public List<String> pointGuids() {
                        return resolvedPointGuids;
                    }

                    @Override
                    public Optional<ParameterControllerTargetTracking> targetTracking() {
                        return Optional.ofNullable(spec.targetTracking());
                    }
                });
                revision.incrementAndGet();
            }
        };

        final McpParameterControllerDomain domain =
                new McpParameterControllerDomain(DIRECT, () -> context(modelWithControllers(handle), revision.get()));
        final McpToolCatalog catalog = domain.tools();

        // 1. Create an ArtMesh point
        final Map<String, Object> read0 = unwrap(catalog.call(McpParameterControllerDomain.READ, Map.of()));
        assertEquals(Boolean.TRUE, read0.get("ok"));
        assertEquals(0, ((Number) read0.get("pointCount")).intValue());
        @SuppressWarnings("unchecked")
        final Map<String, Object> s0 = (Map<String, Object>) read0.get("state");

        final Map<String, Object> upsertPtResp = unwrap(catalog.call(
                McpParameterControllerDomain.APPLY,
                Map.of(
                        "expectedState",
                        s0,
                        "operation",
                        McpParameterControllerDomain.OP_UPSERT_POINT,
                        "point",
                        Map.of(
                                "kind",
                                "ART_MESH",
                                "drawableId",
                                "ArtMeshFace",
                                "triangle",
                                Map.of(
                                        "vertexIndex1",
                                        0,
                                        "weight1",
                                        0.25,
                                        "vertexIndex2",
                                        1,
                                        "weight2",
                                        0.25,
                                        "vertexIndex3",
                                        2,
                                        "weight3",
                                        0.5)))));
        assertEquals(Boolean.TRUE, upsertPtResp.get("ok"));
        assertEquals("pt-1", upsertPtResp.get("pointGuid"));
        assertEquals(1, ((Number) upsertPtResp.get("pointCount")).intValue());
        @SuppressWarnings("unchecked")
        final Map<String, Object> s1 = (Map<String, Object>) upsertPtResp.get("state");

        // 2. Upsert a SINGLE_POINT controller referencing pt-1
        final Map<String, Object> ctrlResp = unwrap(catalog.call(
                McpParameterControllerDomain.APPLY,
                Map.of(
                        "expectedState",
                        s1,
                        "operation",
                        McpParameterControllerDomain.OP_UPSERT_CONTROLLER,
                        "name",
                        "FaceAim",
                        "kind",
                        "SINGLE_POINT",
                        "pointGuids",
                        List.of("pt-1"))));
        assertEquals(Boolean.TRUE, ctrlResp.get("ok"));
        assertEquals(1, ((Number) ctrlResp.get("controllerCount")).intValue());
        @SuppressWarnings("unchecked")
        final Map<String, Object> s2 = (Map<String, Object>) ctrlResp.get("state");

        // 3. Upsert a DIRECTION controller with inline INSTANT_DRAG points
        final Map<String, Object> lineResp = unwrap(catalog.call(
                McpParameterControllerDomain.APPLY,
                Map.of(
                        "expectedState",
                        s2,
                        "operation",
                        McpParameterControllerDomain.OP_UPSERT_CONTROLLER,
                        "name",
                        "HairLine",
                        "kind",
                        "DIRECTION",
                        "points",
                        List.of(
                                Map.of("kind", "INSTANT_DRAG", "canvasPosition", Map.of("x", 0.0, "y", 10.0)),
                                Map.of("kind", "INSTANT_DRAG", "canvasPosition", Map.of("x", 0.0, "y", -10.0))))));
        assertEquals(Boolean.TRUE, lineResp.get("ok"));
        assertEquals(3, ((Number) lineResp.get("pointCount")).intValue());
        @SuppressWarnings("unchecked")
        final Map<String, Object> s3 = (Map<String, Object>) lineResp.get("state");

        // 4. Move an instant-drag point
        final Map<String, Object> moveResp = unwrap(catalog.call(
                McpParameterControllerDomain.APPLY,
                Map.of(
                        "expectedState",
                        s3,
                        "operation",
                        McpParameterControllerDomain.OP_MOVE_POINT,
                        "pointGuid",
                        "pt-2",
                        "position",
                        Map.of("canvasPosition", Map.of("x", 5.0, "y", 12.0)))));
        assertEquals(Boolean.TRUE, moveResp.get("ok"));
        @SuppressWarnings("unchecked")
        final Map<String, Object> s4 = (Map<String, Object>) moveResp.get("state");

        // 5. Create and remove an unreferenced point
        final Map<String, Object> tempPtResp = unwrap(catalog.call(
                McpParameterControllerDomain.APPLY,
                Map.of(
                        "expectedState",
                        s4,
                        "operation",
                        McpParameterControllerDomain.OP_UPSERT_POINT,
                        "point",
                        Map.of("kind", "INSTANT_DRAG", "canvasPosition", Map.of("x", 1.0, "y", 2.0)))));
        assertEquals(Boolean.TRUE, tempPtResp.get("ok"));
        final String tempGuid = (String) tempPtResp.get("pointGuid");
        @SuppressWarnings("unchecked")
        final Map<String, Object> s5 = (Map<String, Object>) tempPtResp.get("state");

        final Map<String, Object> removeResp = unwrap(catalog.call(
                McpParameterControllerDomain.APPLY,
                Map.of(
                        "expectedState",
                        s5,
                        "operation",
                        McpParameterControllerDomain.OP_REMOVE_POINT,
                        "pointGuid",
                        tempGuid)));
        assertEquals(Boolean.TRUE, removeResp.get("ok"));
        assertEquals(3, ((Number) removeResp.get("pointCount")).intValue());

        // Verify ArtMesh point projection includes canUseEffector=true and trianglePoint
        final Map<String, Object> readFinal = unwrap(catalog.call(McpParameterControllerDomain.READ, Map.of()));
        @SuppressWarnings("unchecked")
        final List<Map<String, Object>> pts = (List<Map<String, Object>>) readFinal.get("points");
        assertEquals(3, pts.size());
        assertEquals("ART_MESH", pts.get(0).get("kind"));
        assertEquals(Boolean.TRUE, pts.get(0).get("canUseEffector"));
        assertEquals("ArtMeshFace", pts.get(0).get("drawableId"));
        assertEquals("INSTANT_DRAG", pts.get(1).get("kind"));
        assertEquals(Boolean.FALSE, pts.get(1).get("canUseEffector"));
    }

    @Test
    void upsertAndReadRoundTripTrackingModeClampsMarkColorAndSelectionLock() {
        final AtomicReference<ParameterControllers.ControllerSpec> captured = new AtomicReference<>();
        final AtomicLong revision = new AtomicLong(1L);

        final ParameterControllers handle = new ParameterControllers() {
            @Override
            public List<ParameterControllerMarker> controllers() {
                final ParameterControllers.ControllerSpec spec = captured.get();
                if (spec == null) {
                    return List.of();
                }
                return List.of(new ParameterControllerMarker() {
                    @Override
                    public String guid() {
                        return "ctrl-aim";
                    }

                    @Override
                    public String name() {
                        return spec.name();
                    }

                    @Override
                    public ParameterControllerKind kind() {
                        return spec.kind();
                    }

                    @Override
                    public boolean standAlone() {
                        return spec.standAlone();
                    }

                    @Override
                    public List<ParameterId> controlParameterIds() {
                        return spec.controlParameterIds();
                    }

                    @Override
                    public List<String> pointGuids() {
                        return List.of("pt-1");
                    }

                    @Override
                    public Optional<ParameterControllerTargetTracking> targetTracking() {
                        return Optional.ofNullable(spec.targetTracking());
                    }

                    @Override
                    public Optional<Integer> markColor() {
                        return Optional.ofNullable(spec.markColor());
                    }

                    @Override
                    public Optional<Boolean> selectionLock() {
                        return Optional.ofNullable(spec.selectionLock());
                    }
                });
            }

            @Override
            public List<ParameterControllerPoint> points() {
                return List.of();
            }

            @Override
            public void upsertController(final ControllerSpec spec) {
                captured.set(spec);
                revision.incrementAndGet();
            }
        };

        final McpParameterControllerDomain domain =
                new McpParameterControllerDomain(DIRECT, () -> context(modelWithControllers(handle), revision.get()));
        final McpToolCatalog catalog = domain.tools();

        final Map<String, Object> applyResp = unwrap(catalog.call(
                McpParameterControllerDomain.APPLY,
                Map.of(
                        "expectedState",
                        stateMap(1L),
                        "operation",
                        McpParameterControllerDomain.OP_UPSERT_CONTROLLER,
                        "name",
                        "AimFollower",
                        "kind",
                        "SINGLE_POINT",
                        "targetTracking",
                        Map.of(
                                "targetControllerGuid",
                                "target-1",
                                "weight",
                                65.0,
                                "mode",
                                "AIM",
                                "targetTrackGuid",
                                "track-2",
                                "contactClamp",
                                Map.of("beforeStart", false, "afterEnd", true)),
                        "markColor",
                        0x336699,
                        "selectionLock",
                        true)));
        assertEquals(Boolean.TRUE, applyResp.get("ok"));

        final ParameterControllers.ControllerSpec spec = captured.get();
        assertNotNull(spec);
        assertEquals(Integer.valueOf(0x336699), spec.markColor());
        assertEquals(Boolean.TRUE, spec.selectionLock());
        assertEquals(ParameterControllerTrackingMode.AIM, spec.targetTracking().mode());
        assertEquals("track-2", spec.targetTracking().targetTrackGuid());
        assertEquals(
                new ParameterControllerContactClamp(false, true),
                spec.targetTracking().contactClamp());

        @SuppressWarnings("unchecked")
        final List<Map<String, Object>> controllers = (List<Map<String, Object>>) applyResp.get("controllers");
        assertEquals(1, controllers.size());
        final Map<String, Object> row = controllers.get(0);
        assertEquals(0x336699, ((Number) row.get("markColor")).intValue());
        assertEquals(Boolean.TRUE, row.get("selectionLock"));
        @SuppressWarnings("unchecked")
        final Map<String, Object> tracking = (Map<String, Object>) row.get("targetTracking");
        assertEquals("AIM", tracking.get("mode"));
        assertEquals("track-2", tracking.get("targetTrackGuid"));
        @SuppressWarnings("unchecked")
        final Map<String, Object> clamp = (Map<String, Object>) tracking.get("contactClamp");
        assertEquals(Boolean.FALSE, clamp.get("beforeStart"));
        assertEquals(Boolean.TRUE, clamp.get("afterEnd"));

        // Non-integer and out-of-range markColor must be rejected by strict schema validation
        assertThrows(
                IllegalArgumentException.class,
                () -> catalog.call(
                        McpParameterControllerDomain.APPLY,
                        Map.of(
                                "expectedState",
                                stateMap(revision.get()),
                                "operation",
                                McpParameterControllerDomain.OP_UPSERT_CONTROLLER,
                                "name",
                                "BadColor",
                                "kind",
                                "SINGLE_POINT",
                                "markColor",
                                1.5)));
    }

    private static CubismModel modelWithControllers(final ParameterControllers controllers) {
        return (CubismModel) Proxy.newProxyInstance(
                CubismModel.class.getClassLoader(), new Class<?>[] {CubismModel.class}, (proxy, method, args) -> {
                    if ("parameterControllers".equals(method.getName())) {
                        return controllers;
                    }
                    throw new UnsupportedOperationException("Unexpected call: " + method.getName());
                });
    }

    private static McpStoredAuthoringDomain.Context context(final CubismModel model, final long revision) {
        return new McpStoredAuthoringDomain.Context(model, stateMap(revision));
    }

    private static Map<String, Object> stateMap(final long revision) {
        final Map<String, Object> state = new LinkedHashMap<>();
        state.put("documentId", "doc-1");
        state.put("modelId", "model-1");
        state.put("historyGeneration", 1L);
        state.put("historyRevision", revision);
        state.put("historyDocumentBinding", "doc-binding-1");
        state.put("historyManagerBinding", "mgr-binding-1");
        return state;
    }

    @SuppressWarnings("unchecked")
    private static Map<String, Object> unwrap(final Map<String, Object> toolResult) {
        final Object structured = toolResult.get("structuredContent");
        if (structured instanceof Map<?, ?> map) {
            return (Map<String, Object>) map;
        }
        final List<Map<String, Object>> content = (List<Map<String, Object>>) toolResult.get("content");
        return (Map<String, Object>) Json.parseObject(((String) content.get(0).get("text")).getBytes());
    }

    private static String errorCode(final Map<String, Object> payload) {
        return String.valueOf(payload.get("error"));
    }
}
