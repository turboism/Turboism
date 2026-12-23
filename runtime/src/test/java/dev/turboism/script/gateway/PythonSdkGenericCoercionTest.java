package dev.turboism.script.gateway;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.turboism.script.msgpack.MessagePackCodec;
import dev.turboism.sdk.cubism.AnimationSnapshot;
import dev.turboism.sdk.cubism.edit.DeformerOps;
import dev.turboism.sdk.cubism.edit.EditDeformerAttachMode;
import dev.turboism.sdk.cubism.id.ArtMeshId;
import dev.turboism.sdk.cubism.model.BlendShapeOperations;
import dev.turboism.sdk.cubism.model.Point2;
import dev.turboism.sdk.cubism.temporarydeform.TemporaryDeformContext;
import dev.turboism.sdk.geometry.ConstrainedDelaunay;
import dev.turboism.sdk.geometry.MeshRefiner;
import dev.turboism.sdk.plugin.DisposableScope;
import dev.turboism.sdk.ui.CanvasHintNotification;
import dev.turboism.test.plugin.FakePluginContext;
import java.io.IOException;
import java.nio.file.Path;
import java.time.Duration;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.Test;

final class PythonSdkGenericCoercionTest {

    private static final String OWNER_ID = "exec:generic-coercion-test";

    private static Object msgpackRoundTrip(final Object value) throws IOException {
        return MessagePackCodec.decode(MessagePackCodec.encode(value));
    }

    private static Map<String, Object> point2Wire(final double x, final double y) {
        return Map.of("$r", Point2.class.getName(), "f", Map.of("x", x, "y", y));
    }

    private static PythonSdkGatewaySession newSession(
            final DisposableScope scope,
            final ObjectHandleRegistry handles,
            final PythonSdkGatewaySession.CallbackSender callbackSender) {
        handles.openBucket(OWNER_ID, scope);
        final FakePluginContext ctx = FakePluginContext.builder().build();
        return new PythonSdkGatewaySession(
                OWNER_ID,
                ctx,
                Set.of(),
                handles,
                GeneratedSdkDispatcher.INSTANCE,
                null,
                callbackSender,
                Duration.ofSeconds(3));
    }

    @Test
    void constrainedDelaunayTriangulateCoercesListOfIntArraysFromMessagePack() throws Exception {
        final DisposableScope scope = new DisposableScope();
        try {
            final ObjectHandleRegistry handles = new ObjectHandleRegistry();
            final PythonSdkGatewaySession session = newSession(scope, handles, (cb, ctx, args) -> {});

            final Object pointsWire = msgpackRoundTrip(
                    List.of(point2Wire(0.0, 0.0), point2Wire(1.0, 0.0), point2Wire(1.0, 1.0), point2Wire(0.0, 1.0)));
            final Object constraintsWire = msgpackRoundTrip(List.of(List.of(0, 2)));

            final int methodId = GeneratedSdkDispatcher.INSTANCE.resolveMethodId(
                    ConstrainedDelaunay.class.getName(),
                    "triangulate",
                    new Object[] {pointsWire, constraintsWire},
                    session);
            assertTrue(methodId >= 0, "Expected ConstrainedDelaunay.triangulate(List, List) methodId");

            final Object resultObj = GeneratedSdkDispatcher.INSTANCE.invoke(
                    methodId, null, new Object[] {pointsWire, constraintsWire}, session);
            final ConstrainedDelaunay.Result result = assertInstanceOf(ConstrainedDelaunay.Result.class, resultObj);
            assertEquals(4, result.points().size());
            assertEquals(6, result.triangleIndices().size());
        } finally {
            scope.close();
        }
    }

    @Test
    void meshRefinerRefineCoercesListAndSetOfIntegersFromMessagePack() throws Exception {
        final DisposableScope scope = new DisposableScope();
        try {
            final ObjectHandleRegistry handles = new ObjectHandleRegistry();
            final PythonSdkGatewaySession session = newSession(scope, handles, (cb, ctx, args) -> {});

            final Object uvsWire =
                    msgpackRoundTrip(List.of(point2Wire(0.0, 0.0), point2Wire(1.0, 0.0), point2Wire(0.0, 1.0)));
            final Object posWire =
                    msgpackRoundTrip(List.of(point2Wire(0.0, 0.0), point2Wire(100.0, 0.0), point2Wire(0.0, 100.0)));
            final Object triIndicesWire = msgpackRoundTrip(List.of(0, 1, 2));
            final Object targetTrisWire = msgpackRoundTrip(List.of(0));
            final Object optionsWire = msgpackRoundTrip(Map.of(
                    "$r",
                    MeshRefiner.Options.class.getName(),
                    "f",
                    Map.of(
                            "area_fraction", 0.5,
                            "max_aspect_ratio", 1.8,
                            "min_spacing", 0.005,
                            "max_added_points", 16)));

            final Object[] wireArgs = new Object[] {uvsWire, posWire, triIndicesWire, targetTrisWire, optionsWire};
            final int methodId = GeneratedSdkDispatcher.INSTANCE.resolveMethodId(
                    MeshRefiner.class.getName(), "refine", wireArgs, session);
            assertTrue(methodId >= 0, "Expected MeshRefiner.refine methodId");

            final Object resultObj = GeneratedSdkDispatcher.INSTANCE.invoke(methodId, null, wireArgs, session);
            final MeshRefiner.Result result = assertInstanceOf(MeshRefiner.Result.class, resultObj);
            assertTrue(result.triangleIndices().size() >= 3);
            assertTrue(result.uvs().size() >= 3);
        } finally {
            scope.close();
        }
    }

    @Test
    void temporaryDeformContextCoercesTypedMapWithIntegerKeysAndPoint2Values() throws Exception {
        final DisposableScope scope = new DisposableScope();
        try {
            final ObjectHandleRegistry handles = new ObjectHandleRegistry();
            final PythonSdkGatewaySession session = newSession(scope, handles, (cb, ctx, args) -> {});

            final AtomicReference<Map<Integer, Point2>> captured = new AtomicReference<>();
            final TemporaryDeformContext.ArtMeshTarget target = new TemporaryDeformContext.ArtMeshTarget() {
                @Override
                public ArtMeshId id() {
                    return new ArtMeshId("mesh_1");
                }

                @Override
                public int editLevel() {
                    return 2;
                }

                @Override
                public List<Point2> vertices() {
                    return List.of(new Point2(0.0f, 0.0f), new Point2(1.0f, 1.0f));
                }

                @Override
                public void applyVertexDeltas(final Map<Integer, Point2> deltaByVertexIndex) {
                    captured.set(deltaByVertexIndex);
                }
            };

            final Object mapWire = msgpackRoundTrip(Map.of(
                    "$map", List.of(List.of(0, point2Wire(2.5, -3.5)), List.of(1, point2Wire(4.0, 5.0)))));

            final int methodId = GeneratedSdkDispatcher.INSTANCE.resolveMethodId(
                    TemporaryDeformContext.ArtMeshTarget.class.getName(),
                    "applyVertexDeltas",
                    new Object[] {mapWire},
                    session);
            assertTrue(methodId >= 0, "Expected applyVertexDeltas methodId");

            GeneratedSdkDispatcher.INSTANCE.invoke(methodId, target, new Object[] {mapWire}, session);

            final Map<Integer, Point2> received = captured.get();
            assertNotNull(received);
            assertEquals(2, received.size());
            assertEquals(new Point2(2.5f, -3.5f), received.get(Integer.valueOf(0)));
            assertEquals(new Point2(4.0f, 5.0f), received.get(Integer.valueOf(1)));
            for (final Object key : received.keySet()) {
                assertInstanceOf(Integer.class, key);
            }
        } finally {
            scope.close();
        }
    }

    @Test
    void listOfFloatsCoercesDoublesFromMessagePack() throws Exception {
        final DisposableScope scope = new DisposableScope();
        try {
            final ObjectHandleRegistry handles = new ObjectHandleRegistry();
            final PythonSdkGatewaySession session = newSession(scope, handles, (cb, ctx, args) -> {});

            final AtomicReference<List<Float>> captured = new AtomicReference<>();
            final BlendShapeOperations ops = new BlendShapeOperations() {
                @Override
                public Snapshot snapshot() {
                    throw new UnsupportedOperationException();
                }

                @Override
                public void bind(final List<Float> keys) {
                    captured.set(keys);
                }

                @Override
                public void write(final float key, final Geometry geometry) {
                    throw new UnsupportedOperationException();
                }

                @Override
                public void setWeightLimits(final List<WeightLimit> limits) {
                    throw new UnsupportedOperationException();
                }
            };

            final Object floatsWire = msgpackRoundTrip(List.of(0.0, 0.5, 1.0));
            final int methodId = GeneratedSdkDispatcher.INSTANCE.resolveMethodId(
                    BlendShapeOperations.class.getName(), "bind", new Object[] {floatsWire}, session);
            assertTrue(methodId >= 0, "Expected BlendShapeOperations.bind methodId");

            GeneratedSdkDispatcher.INSTANCE.invoke(methodId, ops, new Object[] {floatsWire}, session);

            final List<Float> received = captured.get();
            assertNotNull(received);
            assertEquals(List.of(0.0f, 0.5f, 1.0f), received);
            for (final Object elem : received) {
                assertInstanceOf(Float.class, elem);
            }
        } finally {
            scope.close();
        }
    }

    @Test
    void addWarpDeformerRecordCoercesOptionalIntegerComponents() throws Exception {
        final DisposableScope scope = new DisposableScope();
        try {
            final ObjectHandleRegistry handles = new ObjectHandleRegistry();
            final PythonSdkGatewaySession session = newSession(scope, handles, (cb, ctx, args) -> {});

            final Map<String, Object> fields = new LinkedHashMap<>();
            fields.put("name", "WarpA");
            fields.put("id", null);
            fields.put("parent_id", null);
            fields.put("target_object_ids", List.of());
            fields.put("mode", EditDeformerAttachMode.AS_PARENT.name());
            fields.put("warp_div_h", 4);
            fields.put("warp_div_v", 6);
            fields.put("bezier_div_h", 2);
            fields.put("bezier_div_v", null);
            fields.put("consider_child_keyforms", true);
            fields.put("snap_center", false);

            final Object wireFields = msgpackRoundTrip(fields);
            final Object decoded = GeneratedSdkDispatcher.INSTANCE.decodeValueType(
                    DeformerOps.AddWarpDeformer.class.getName(), wireFields, session);
            final DeformerOps.AddWarpDeformer req = assertInstanceOf(DeformerOps.AddWarpDeformer.class, decoded);

            assertEquals(Optional.of("WarpA"), req.name());
            assertEquals(Optional.of(4), req.warpDivH());
            assertInstanceOf(Integer.class, req.warpDivH().orElseThrow());
            assertEquals(Optional.of(6), req.warpDivV());
            assertEquals(Optional.of(2), req.bezierDivH());
            assertEquals(Optional.empty(), req.bezierDivV());
            assertEquals(Optional.of(Boolean.TRUE), req.considerChildKeyforms());
            assertEquals(Optional.of(Boolean.FALSE), req.snapCenter());
        } finally {
            scope.close();
        }
    }

    @Test
    void canvasHintNotificationRecordCoercesOptionalRunnableCallbackProxy() throws Exception {
        final DisposableScope scope = new DisposableScope();
        try {
            final ObjectHandleRegistry handles = new ObjectHandleRegistry();
            final AtomicInteger invokedCbId = new AtomicInteger(-1);
            final PythonSdkGatewaySession session =
                    newSession(scope, handles, (cbId, ctx, args) -> invokedCbId.set(cbId));

            final Map<String, Object> fields = new LinkedHashMap<>();
            fields.put("id", "hint-1");
            fields.put("message", "Click me");
            fields.put("duration_seconds", 3.5);
            fields.put("on_click", Map.of("$cb", 77));
            fields.put("position", null);

            final Object wireFields = msgpackRoundTrip(fields);
            final Object decoded = GeneratedSdkDispatcher.INSTANCE.decodeValueType(
                    CanvasHintNotification.class.getName(), wireFields, session);
            final CanvasHintNotification notification = assertInstanceOf(CanvasHintNotification.class, decoded);

            assertTrue(notification.onClick().isPresent());
            final Runnable onClick =
                    assertInstanceOf(Runnable.class, notification.onClick().orElseThrow());
            onClick.run();
            assertEquals(77, invokedCbId.get());
            assertFalse(notification.position().isPresent());
        } finally {
            scope.close();
        }
    }

    @Test
    void optionalPathAllowsNullAsEmptyAndRejectsNonNullWithSecurityException() throws Exception {
        final DisposableScope scope = new DisposableScope();
        try {
            final ObjectHandleRegistry handles = new ObjectHandleRegistry();
            final PythonSdkGatewaySession session = newSession(scope, handles, (cb, ctx, args) -> {});

            // Record decoding with null filePath -> Optional.empty()
            final Map<String, Object> safeFields = new LinkedHashMap<>();
            safeFields.put("animation_id", "anim-1");
            safeFields.put("name", "Idle");
            safeFields.put("file_path", null);
            safeFields.put("scene_document_ids", List.of("scene-1"));
            safeFields.put("active_scene_document_id", "scene-1");

            final Object decoded = GeneratedSdkDispatcher.INSTANCE.decodeValueType(
                    AnimationSnapshot.class.getName(), msgpackRoundTrip(safeFields), session);
            final AnimationSnapshot snapshot = assertInstanceOf(AnimationSnapshot.class, decoded);
            assertEquals(Optional.empty(), snapshot.filePath());

            // Record decoding with non-null filePath -> SecurityException
            final Map<String, Object> maliciousFields = new LinkedHashMap<>(safeFields);
            maliciousFields.put("file_path", "relative/secret.can3");
            final Object maliciousWire = msgpackRoundTrip(maliciousFields);
            assertThrows(
                    SecurityException.class,
                    () -> GeneratedSdkDispatcher.INSTANCE.decodeValueType(
                            AnimationSnapshot.class.getName(), maliciousWire, session));

            // Direct fromWire check for Optional<Path> descriptor
            final SdkTypeDescriptor optPath = SdkTypeDescriptor.of(Optional.class, SdkTypeDescriptor.of(Path.class));
            assertEquals(Optional.empty(), session.fromWire(null, optPath));
            assertThrows(SecurityException.class, () -> session.fromWire("/etc/passwd", optPath));
            assertThrows(SecurityException.class, () -> session.fromWire(Map.of("$h", 1L), optPath));
        } finally {
            scope.close();
        }
    }

    @Test
    @SuppressWarnings("unchecked")
    void nestedGenericContainersCoerceRecursively() throws Exception {
        final DisposableScope scope = new DisposableScope();
        try {
            final ObjectHandleRegistry handles = new ObjectHandleRegistry();
            final PythonSdkGatewaySession session = newSession(scope, handles, (cb, ctx, args) -> {});

            // List<List<Integer>>
            final SdkTypeDescriptor listOfListOfInt = SdkTypeDescriptor.of(
                    List.class, SdkTypeDescriptor.of(List.class, SdkTypeDescriptor.of(Integer.class)));
            final Object nestedListWire = msgpackRoundTrip(List.of(List.of(1, 2), List.of(3, 4)));
            final List<List<Integer>> nestedList =
                    (List<List<Integer>>) session.fromWire(nestedListWire, listOfListOfInt);
            assertEquals(List.of(List.of(1, 2), List.of(3, 4)), nestedList);
            for (final List<Integer> inner : nestedList) {
                for (final Object elem : inner) {
                    assertInstanceOf(Integer.class, elem);
                }
            }

            // Map<String, List<Float>> (both plain map and $map wire forms)
            final SdkTypeDescriptor mapOfStringToFloatList = SdkTypeDescriptor.of(
                    Map.class,
                    SdkTypeDescriptor.of(String.class),
                    SdkTypeDescriptor.of(List.class, SdkTypeDescriptor.of(Float.class)));

            final Object plainMapWire = msgpackRoundTrip(Map.of("weights", List.of(0.25, 0.75)));
            final Map<String, List<Float>> plainMap =
                    (Map<String, List<Float>>) session.fromWire(plainMapWire, mapOfStringToFloatList);
            assertEquals(List.of(0.25f, 0.75f), plainMap.get("weights"));
            for (final Object elem : plainMap.get("weights")) {
                assertInstanceOf(Float.class, elem);
            }

            final Object typedMapWire = msgpackRoundTrip(Map.of("$map", List.of(List.of("keys", List.of(1.5, 2.5)))));
            final Map<String, List<Float>> typedMap =
                    (Map<String, List<Float>>) session.fromWire(typedMapWire, mapOfStringToFloatList);
            assertEquals(List.of(1.5f, 2.5f), typedMap.get("keys"));
            for (final Object elem : typedMap.get("keys")) {
                assertInstanceOf(Float.class, elem);
            }

            // Backward compatibility: non-generic fromWire(Object, Class<T>) still works
            assertEquals(Integer.valueOf(42), session.fromWire(42L, Integer.class));
            assertEquals(Optional.empty(), session.fromWire(null, Optional.class));

            // Multi-method callback ($cbm) inside Optional<BlendShapeOperations>
            final AtomicBoolean bindCalled = new AtomicBoolean(false);
            final PythonSdkGatewaySession cbSession =
                    newSession(scope, new ObjectHandleRegistry(), (cbId, ctx, args) -> {
                        if (cbId == 99) {
                            bindCalled.set(true);
                        }
                    });
            final SdkTypeDescriptor optOps =
                    SdkTypeDescriptor.of(Optional.class, SdkTypeDescriptor.of(BlendShapeOperations.class));
            final Optional<?> decodedOps = (Optional<?>) cbSession.fromWire(Map.of("$cbm", Map.of("bind", 99)), optOps);
            assertTrue(decodedOps.isPresent());
            final BlendShapeOperations proxyOps =
                    assertInstanceOf(BlendShapeOperations.class, decodedOps.orElseThrow());
            proxyOps.bind(List.of(0.0f, 1.0f));
            assertTrue(bindCalled.get());
        } finally {
            scope.close();
        }
    }
}
