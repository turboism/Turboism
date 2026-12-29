package dev.turboism.script.gateway;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.turboism.script.msgpack.MessagePackCodec;
import dev.turboism.sdk.cubism.AnimationSnapshot;
import dev.turboism.sdk.cubism.DocumentKind;
import dev.turboism.sdk.cubism.DocumentSnapshot;
import dev.turboism.sdk.cubism.ProjectContentKind;
import dev.turboism.sdk.cubism.ProjectContentSnapshot;
import dev.turboism.sdk.cubism.ProjectSnapshot;
import dev.turboism.sdk.cubism.backup.BackupSyncTarget;
import dev.turboism.sdk.cubism.edit.DeformerOps;
import dev.turboism.sdk.cubism.edit.EditDeformerAttachMode;
import dev.turboism.sdk.cubism.id.ArtMeshId;
import dev.turboism.sdk.cubism.mesh.automesh.AutoMeshResult;
import dev.turboism.sdk.cubism.model.BlendShapeOperations;
import dev.turboism.sdk.cubism.model.Point2;
import dev.turboism.sdk.cubism.temporarydeform.TemporaryDeformContext;
import dev.turboism.sdk.geometry.ConstrainedDelaunay;
import dev.turboism.sdk.geometry.MeshRefiner;
import dev.turboism.sdk.plugin.DisposableScope;
import dev.turboism.sdk.runtime.PluginDevReloadService;
import dev.turboism.sdk.runtime.RuntimeLogReader;
import dev.turboism.sdk.ui.CanvasHintNotification;
import dev.turboism.sdk.ui.settings.SettingsBinding;
import dev.turboism.sdk.ui.settings.SettingsControl;
import dev.turboism.test.plugin.FakePluginContext;
import java.io.IOException;
import java.lang.reflect.Method;
import java.nio.file.Path;
import java.time.Duration;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.OptionalLong;
import java.util.Set;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Function;
import java.util.function.Supplier;
import java.util.function.UnaryOperator;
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
    @SuppressWarnings("unchecked")
    void optionalLongWireCodecRoundTripsHotReloadOutcomeAndScoresOverloads() throws Exception {
        final DisposableScope scope = new DisposableScope();
        try {
            final ObjectHandleRegistry handles = new ObjectHandleRegistry();
            final PythonSdkGatewaySession session = newSession(scope, handles, (cb, ctx, args) -> {});

            final long largeGeneration = 5_000_000_000L;
            assertEquals(largeGeneration, session.toWire(OptionalLong.of(largeGeneration)));
            assertEquals(null, session.toWire(OptionalLong.empty()));

            assertEquals(OptionalLong.of(42L), session.fromWire(msgpackRoundTrip(42), OptionalLong.class));
            assertEquals(
                    OptionalLong.of(largeGeneration),
                    session.fromWire(msgpackRoundTrip(largeGeneration), OptionalLong.class));
            assertEquals(OptionalLong.empty(), session.fromWire(null, OptionalLong.class));
            assertThrows(
                    IllegalArgumentException.class,
                    () -> session.fromWire(msgpackRoundTrip("not-a-number"), OptionalLong.class));
            assertThrows(
                    IllegalArgumentException.class, () -> session.fromWire(msgpackRoundTrip(true), OptionalLong.class));

            // Overload compatibility scoring matches OptionalInt priority
            assertEquals(5, session.compatibilityScore(null, OptionalLong.class));
            assertEquals(8, session.compatibilityScore(42, OptionalLong.class));
            assertEquals(8, session.compatibilityScore(largeGeneration, OptionalLong.class));
            assertEquals(-1, session.compatibilityScore("42", OptionalLong.class));
            assertEquals(-1, session.compatibilityScore(true, OptionalLong.class));

            // HotReloadOutcome record round-trip with present 64-bit generation
            final PluginDevReloadService.HotReloadOutcome presentOutcome = new PluginDevReloadService.HotReloadOutcome(
                    true,
                    "RELOADED",
                    false,
                    OptionalLong.of(largeGeneration),
                    Optional.of("demo.plugin"),
                    Optional.of("1.2.3"),
                    "ok");
            final Map<String, Object> presentWire =
                    assertInstanceOf(Map.class, msgpackRoundTrip(session.toWire(presentOutcome)));
            assertEquals(PluginDevReloadService.HotReloadOutcome.class.getName(), presentWire.get("$r"));
            final Map<String, Object> presentFields = assertInstanceOf(Map.class, presentWire.get("f"));
            assertInstanceOf(Number.class, presentFields.get("generation"));
            assertEquals(largeGeneration, ((Number) presentFields.get("generation")).longValue());
            final PluginDevReloadService.HotReloadOutcome decodedPresent = assertInstanceOf(
                    PluginDevReloadService.HotReloadOutcome.class,
                    GeneratedSdkDispatcher.INSTANCE.decodeValueType(
                            PluginDevReloadService.HotReloadOutcome.class.getName(), presentFields, session));
            assertEquals(presentOutcome, decodedPresent);
            assertEquals(OptionalLong.of(largeGeneration), decodedPresent.generation());

            // HotReloadOutcome record round-trip with empty generation
            final PluginDevReloadService.HotReloadOutcome emptyOutcome = new PluginDevReloadService.HotReloadOutcome(
                    false,
                    "UNAVAILABLE",
                    true,
                    OptionalLong.empty(),
                    Optional.empty(),
                    Optional.empty(),
                    "unavailable");
            final Map<String, Object> emptyWire =
                    assertInstanceOf(Map.class, msgpackRoundTrip(session.toWire(emptyOutcome)));
            final Map<String, Object> emptyFields = assertInstanceOf(Map.class, emptyWire.get("f"));
            assertEquals(null, emptyFields.get("generation"));
            final PluginDevReloadService.HotReloadOutcome decodedEmpty = assertInstanceOf(
                    PluginDevReloadService.HotReloadOutcome.class,
                    GeneratedSdkDispatcher.INSTANCE.decodeValueType(
                            PluginDevReloadService.HotReloadOutcome.class.getName(), emptyFields, session));
            assertEquals(emptyOutcome, decodedEmpty);
            assertEquals(OptionalLong.empty(), decodedEmpty.generation());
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
            assertThrows(SecurityException.class, () -> session.fromWire(Map.of("$p", "invalid"), optPath));
            assertThrows(SecurityException.class, () -> session.fromWire("/etc/passwd", Path.class));
            assertThrows(SecurityException.class, () -> session.fromWire("relative/secret.can3", Path.class));
            assertThrows(SecurityException.class, () -> session.fromWire(Map.of("$h", 1L), Path.class));
            assertThrows(SecurityException.class, () -> session.fromWire(Map.of("$p", "invalid"), Path.class));
        } finally {
            scope.close();
        }
    }

    @Test
    @SuppressWarnings("unchecked")
    void hostIssuedPathTokensRoundTripAllFiveSnapshotsAndEnforceSessionIsolationAndBounds() throws Exception {
        final DisposableScope scopeA = new DisposableScope();
        final DisposableScope scopeB = new DisposableScope();
        try {
            final ObjectHandleRegistry handles = new ObjectHandleRegistry();
            final PythonSdkGatewaySession sessionA = newSession(scopeA, handles, (cb, ctx, args) -> {});

            final String ownerB = "exec:generic-coercion-test-other";
            handles.openBucket(ownerB, scopeB);
            final PythonSdkGatewaySession sessionB = new PythonSdkGatewaySession(
                    ownerB,
                    FakePluginContext.builder().build(),
                    null,
                    handles,
                    GeneratedSdkDispatcher.INSTANCE,
                    null,
                    (cb, ctx, args) -> {},
                    Duration.ofSeconds(5));

            // 1. Direct Path toWire -> $p envelope -> fromWire restores exact original Path
            final Path animPath = Path.of("anim/idle.can3");
            final Map<String, Object> pathEnvelope =
                    assertInstanceOf(Map.class, msgpackRoundTrip(sessionA.toWire(animPath)));
            final String token = assertInstanceOf(String.class, pathEnvelope.get("$p"));
            assertFalse(token.isEmpty());
            assertEquals(animPath.toString(), pathEnvelope.get("v"));

            final Map<String, Object> tokenOnlyWire = Map.of("$p", token);
            assertEquals(animPath, sessionA.fromWire(tokenOnlyWire, Path.class));
            assertEquals(
                    Optional.of(animPath),
                    sessionA.fromWire(
                            tokenOnlyWire, SdkTypeDescriptor.of(Optional.class, SdkTypeDescriptor.of(Path.class))));
            assertEquals(animPath.toString(), sessionA.fromWire(tokenOnlyWire, String.class));

            // Cross-session token must fail closed with SecurityException
            assertThrows(SecurityException.class, () -> sessionB.fromWire(tokenOnlyWire, Path.class));
            assertThrows(
                    SecurityException.class,
                    () -> sessionB.fromWire(
                            tokenOnlyWire, SdkTypeDescriptor.of(Optional.class, SdkTypeDescriptor.of(Path.class))));
            assertThrows(SecurityException.class, () -> sessionB.fromWire(tokenOnlyWire, String.class));

            // Reserved tag protection: plain map with "$p" key is wrapped as $map
            final Map<String, Object> wrappedPlainMap =
                    assertInstanceOf(Map.class, sessionA.toWire(Map.of("$p", "user-data")));
            assertTrue(wrappedPlainMap.containsKey("$map"));

            // 2. All 5 Optional<Path> snapshot records round-trip cleanly with non-empty paths
            final AnimationSnapshot anim = new AnimationSnapshot(
                    "anim-1",
                    "Idle",
                    Optional.of(Path.of("anims/idle.can3")),
                    List.of("scene-1"),
                    Optional.of("scene-1"));
            final DocumentSnapshot animDoc = new DocumentSnapshot(
                    "scene-1",
                    "Idle Scene",
                    "anims/idle.can3",
                    Optional.of(Path.of("anims/idle.can3")),
                    Optional.empty(),
                    DocumentKind.ANIMATION_SCENE,
                    Optional.of("content-anim"),
                    Optional.of(anim));
            final ProjectContentSnapshot modelContent = new ProjectContentSnapshot(
                    "content-model",
                    "Hero.cmo3",
                    ProjectContentKind.MODEL,
                    Optional.of(Path.of("models/hero.cmo3")),
                    List.of("doc-model"));
            final ProjectSnapshot project = new ProjectSnapshot(
                    "proj-1",
                    "DemoProject",
                    Optional.of(Path.of("projects/demo")),
                    List.of(animDoc),
                    List.of(modelContent));
            final RuntimeLogReader.Snapshot logSnapshot = new RuntimeLogReader.Snapshot(
                    Optional.of(Path.of("/var/log/turboism")),
                    Optional.of(Path.of("/var/log/turboism/runtime.log")),
                    List.of("started"));

            assertEquals(anim, sessionA.fromWire(msgpackRoundTrip(sessionA.toWire(anim)), AnimationSnapshot.class));
            assertEquals(
                    animDoc, sessionA.fromWire(msgpackRoundTrip(sessionA.toWire(animDoc)), DocumentSnapshot.class));
            assertEquals(
                    modelContent,
                    sessionA.fromWire(msgpackRoundTrip(sessionA.toWire(modelContent)), ProjectContentSnapshot.class));
            assertEquals(project, sessionA.fromWire(msgpackRoundTrip(sessionA.toWire(project)), ProjectSnapshot.class));
            assertEquals(
                    logSnapshot,
                    sessionA.fromWire(msgpackRoundTrip(sessionA.toWire(logSnapshot)), RuntimeLogReader.Snapshot.class));

            // 3. Bounded capacity eviction: oldest token is evicted once MAX_ISSUED_PATH_TOKENS is exceeded
            final Map<String, Object> oldestEnv =
                    assertInstanceOf(Map.class, sessionA.toWire(Path.of("evict/oldest.cmo3")));
            final String oldestToken = assertInstanceOf(String.class, oldestEnv.get("$p"));
            String newestToken = oldestToken;
            for (int i = 0; i < PythonSdkGatewaySession.MAX_ISSUED_PATH_TOKENS; i++) {
                final Map<String, Object> env =
                        assertInstanceOf(Map.class, sessionA.toWire(Path.of("evict/item-" + i + ".cmo3")));
                newestToken = assertInstanceOf(String.class, env.get("$p"));
            }
            assertThrows(SecurityException.class, () -> sessionA.fromWire(Map.of("$p", oldestToken), Path.class));
            assertEquals(
                    Path.of("evict/item-" + (PythonSdkGatewaySession.MAX_ISSUED_PATH_TOKENS - 1) + ".cmo3"),
                    sessionA.fromWire(Map.of("$p", newestToken), Path.class));

            // 4. Lifecycle cleanup: closing scope clears session path tokens immediately
            final String lastToken = newestToken;
            scopeA.close();
            assertThrows(SecurityException.class, () -> sessionA.fromWire(Map.of("$p", lastToken), Path.class));
        } finally {
            scopeA.close();
            scopeB.close();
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

    private interface GenericHookFixture {
        Optional<String> resolveOptionalPath();

        List<Integer> collectIndices();

        Map<String, Float> computeWeights();

        List<? extends Number> upperBoundedNumbers();

        List<? super Integer> lowerBoundedIntegers();

        List<?> unboundedList();

        <E extends Enum<E>> List<E> selfReferentialBound();
    }

    private static PythonSdkGatewaySession newSyncSession(
            final DisposableScope scope,
            final ObjectHandleRegistry handles,
            final Map<Integer, Object> syncResultsByCallbackId) {
        return newSession(scope, handles, new PythonSdkGatewaySession.CallbackSender() {
            @Override
            public void sendAsyncCallback(
                    final int callbackId, final long rootContextHandleId, final List<Object> wireArgs) {}

            @Override
            public Object sendSyncCallback(
                    final int callbackId,
                    final String methodName,
                    final long rootContextHandleId,
                    final List<Object> wireArgs,
                    final Duration timeout)
                    throws Exception {
                final Object raw = syncResultsByCallbackId.get(callbackId);
                return raw == null ? null : msgpackRoundTrip(raw);
            }
        });
    }

    @Test
    void callbackReturnTypeResolverHandlesWildcardsNestedGenericsSuperinterfacesAndCaching() throws Exception {
        final Method supplierGet = Supplier.class.getMethod("get");
        final SdkTypeDescriptor nestedSupplier = SdkTypeDescriptor.of(
                Supplier.class,
                SdkTypeDescriptor.of(
                        Optional.class, SdkTypeDescriptor.of(List.class, SdkTypeDescriptor.of(Integer.class))));
        final SdkTypeDescriptor resolvedNested = CallbackReturnTypeResolver.resolve(nestedSupplier, supplierGet);
        assertEquals(
                SdkTypeDescriptor.of(
                        Optional.class, SdkTypeDescriptor.of(List.class, SdkTypeDescriptor.of(Integer.class))),
                resolvedNested);
        assertTrue(
                resolvedNested == CallbackReturnTypeResolver.resolve(nestedSupplier, supplierGet),
                "Expected cached SdkTypeDescriptor instance on repeated lookup");

        // UnaryOperator<Integer> extends Function<Integer, Integer>; apply() is declared on Function
        final Method functionApply = Function.class.getMethod("apply", Object.class);
        final SdkTypeDescriptor unaryInt =
                SdkTypeDescriptor.of(UnaryOperator.class, SdkTypeDescriptor.of(Integer.class));
        assertEquals(SdkTypeDescriptor.of(Integer.class), CallbackReturnTypeResolver.resolve(unaryInt, functionApply));

        // Raw unparameterized Supplier.get() resolves safely to Object.class
        assertEquals(
                SdkTypeDescriptor.of(Object.class),
                CallbackReturnTypeResolver.resolve(SdkTypeDescriptor.of(Supplier.class), supplierGet));

        // Wildcards and self-referential type bounds
        final Method upper = GenericHookFixture.class.getMethod("upperBoundedNumbers");
        final Method lower = GenericHookFixture.class.getMethod("lowerBoundedIntegers");
        final Method unbounded = GenericHookFixture.class.getMethod("unboundedList");
        final Method selfRef = GenericHookFixture.class.getMethod("selfReferentialBound");
        assertEquals(
                SdkTypeDescriptor.of(List.class, SdkTypeDescriptor.of(Number.class)),
                CallbackReturnTypeResolver.resolve(upper));
        assertEquals(
                SdkTypeDescriptor.of(List.class, SdkTypeDescriptor.of(Object.class)),
                CallbackReturnTypeResolver.resolve(lower));
        assertEquals(
                SdkTypeDescriptor.of(List.class, SdkTypeDescriptor.of(Object.class)),
                CallbackReturnTypeResolver.resolve(unbounded));
        assertEquals(
                SdkTypeDescriptor.of(List.class, SdkTypeDescriptor.of(Enum.class)),
                CallbackReturnTypeResolver.resolve(selfRef));
        assertTrue(
                CallbackReturnTypeResolver.resolve(upper) == CallbackReturnTypeResolver.resolve(upper),
                "Expected cached Method return descriptor");
    }

    @Test
    @SuppressWarnings("unchecked")
    void genericCallbackProxiesCoerceOptionalNumericContainerAndMultiMethodReturns() throws Exception {
        final DisposableScope scope = new DisposableScope();
        try {
            final Map<Integer, Object> responses = new LinkedHashMap<>();
            responses.put(101, "/tmp/model.cmo3");
            responses.put(102, null);
            responses.put(103, 42);
            responses.put(104, 3.25);
            responses.put(105, List.of(1, 2, 3));
            responses.put(106, Map.of("alpha", 0.5, "beta", 1.25));
            responses.put(107, Boolean.TRUE);
            responses.put(108, 7);

            final PythonSdkGatewaySession session = newSyncSession(scope, new ObjectHandleRegistry(), responses);

            // Supplier<Optional<String>>: present and empty
            final SdkTypeDescriptor optStringSupplier = SdkTypeDescriptor.of(
                    Supplier.class, SdkTypeDescriptor.of(Optional.class, SdkTypeDescriptor.of(String.class)));
            final Supplier<Optional<String>> presentBrowse =
                    (Supplier<Optional<String>>) session.fromWire(Map.of("$cb", 101), optStringSupplier);
            assertEquals(Optional.of("/tmp/model.cmo3"), presentBrowse.get());

            final Supplier<Optional<String>> emptyBrowse =
                    (Supplier<Optional<String>>) session.fromWire(Map.of("$cb", 102), optStringSupplier);
            assertEquals(Optional.empty(), emptyBrowse.get());

            // Supplier<Integer>: wire Long -> Integer
            final SdkTypeDescriptor intSupplierDesc =
                    SdkTypeDescriptor.of(Supplier.class, SdkTypeDescriptor.of(Integer.class));
            final Supplier<Integer> intSupplier =
                    (Supplier<Integer>) session.fromWire(Map.of("$cb", 103), intSupplierDesc);
            final Integer intVal = intSupplier.get();
            assertEquals(Integer.valueOf(42), intVal);
            assertInstanceOf(Integer.class, intVal);

            // Supplier<Float>: wire Double -> Float
            final SdkTypeDescriptor floatSupplierDesc =
                    SdkTypeDescriptor.of(Supplier.class, SdkTypeDescriptor.of(Float.class));
            final Supplier<Float> floatSupplier =
                    (Supplier<Float>) session.fromWire(Map.of("$cb", 104), floatSupplierDesc);
            final Float floatVal = floatSupplier.get();
            assertEquals(Float.valueOf(3.25f), floatVal);
            assertInstanceOf(Float.class, floatVal);

            // Function<String, List<Integer>>: wire List<Long> -> List<Integer>
            final SdkTypeDescriptor fnListIntDesc = SdkTypeDescriptor.of(
                    Function.class,
                    SdkTypeDescriptor.of(String.class),
                    SdkTypeDescriptor.of(List.class, SdkTypeDescriptor.of(Integer.class)));
            final Function<String, List<Integer>> fnListInt =
                    (Function<String, List<Integer>>) session.fromWire(Map.of("$cb", 105), fnListIntDesc);
            final List<Integer> intList = fnListInt.apply("keys");
            assertEquals(List.of(1, 2, 3), intList);
            for (final Object elem : intList) {
                assertInstanceOf(Integer.class, elem);
            }

            // Function<String, Map<String, Float>>: wire Map<String, Double> -> Map<String, Float>
            final SdkTypeDescriptor fnMapFloatDesc = SdkTypeDescriptor.of(
                    Function.class,
                    SdkTypeDescriptor.of(String.class),
                    SdkTypeDescriptor.of(
                            Map.class, SdkTypeDescriptor.of(String.class), SdkTypeDescriptor.of(Float.class)));
            final Function<String, Map<String, Float>> fnMapFloat =
                    (Function<String, Map<String, Float>>) session.fromWire(Map.of("$cb", 106), fnMapFloatDesc);
            final Map<String, Float> floatMap = fnMapFloat.apply("weights");
            assertEquals(Map.of("alpha", 0.5f, "beta", 1.25f), floatMap);
            for (final Object val : floatMap.values()) {
                assertInstanceOf(Float.class, val);
            }

            // Multi-method generic interface SettingsBinding<Boolean> & SettingsBinding<Integer>
            final SdkTypeDescriptor boolBindingDesc =
                    SdkTypeDescriptor.of(SettingsBinding.class, SdkTypeDescriptor.of(Boolean.class));
            final SettingsBinding<Boolean> boolBinding = (SettingsBinding<Boolean>)
                    session.fromWire(Map.of("$cbm", Map.of("read", 107, "write", 199)), boolBindingDesc);
            assertEquals(Boolean.TRUE, boolBinding.read());
            assertInstanceOf(Boolean.class, boolBinding.read());

            final SdkTypeDescriptor intBindingDesc =
                    SdkTypeDescriptor.of(SettingsBinding.class, SdkTypeDescriptor.of(Integer.class));
            final SettingsBinding<Integer> intBinding = (SettingsBinding<Integer>)
                    session.fromWire(Map.of("$cbm", Map.of("read", 108, "write", 199)), intBindingDesc);
            assertEquals(Integer.valueOf(7), intBinding.read());
            assertInstanceOf(Integer.class, intBinding.read());
        } finally {
            scope.close();
        }
    }

    @Test
    void settingsControlFilePathRecordDecodesBrowseCallbackWithOptionalStringReturn() throws Exception {
        final DisposableScope scope = new DisposableScope();
        try {
            final Map<Integer, Object> responses = new LinkedHashMap<>();
            responses.put(201, "/initial/path");
            responses.put(202, "/browsed/path");
            responses.put(203, null);
            final PythonSdkGatewaySession session = newSyncSession(scope, new ObjectHandleRegistry(), responses);

            final Map<String, Object> presentFields = new LinkedHashMap<>();
            presentFields.put("id", "model-path");
            presentFields.put("label", "Model Path");
            presentFields.put("columns", 24);
            presentFields.put("binding", Map.of("$cbm", Map.of("read", 201, "write", 299)));
            presentFields.put("browse_label", "Browse...");
            presentFields.put("browse", Map.of("$cb", 202));

            final Object decodedPresent = GeneratedSdkDispatcher.INSTANCE.decodeValueType(
                    SettingsControl.FilePath.class.getName(), msgpackRoundTrip(presentFields), session);
            final SettingsControl.FilePath presentControl =
                    assertInstanceOf(SettingsControl.FilePath.class, decodedPresent);
            assertEquals("/initial/path", presentControl.binding().read());
            assertEquals(Optional.of("/browsed/path"), presentControl.browse().get());

            final Map<String, Object> emptyFields = new LinkedHashMap<>(presentFields);
            emptyFields.put("browse", Map.of("$cb", 203));
            final Object decodedEmpty = GeneratedSdkDispatcher.INSTANCE.decodeValueType(
                    SettingsControl.FilePath.class.getName(), msgpackRoundTrip(emptyFields), session);
            final SettingsControl.FilePath emptyControl =
                    assertInstanceOf(SettingsControl.FilePath.class, decodedEmpty);
            assertEquals(Optional.empty(), emptyControl.browse().get());
        } finally {
            scope.close();
        }
    }

    @Test
    @SuppressWarnings("unchecked")
    void invokeHookCallbackDecodesParameterizedGenericReturnTypes() throws Exception {
        final DisposableScope scope = new DisposableScope();
        try {
            final Map<Integer, Object> responses = new LinkedHashMap<>();
            responses.put(301, "/hook/path.moc3");
            responses.put(302, null);
            responses.put(303, List.of(10, 20, 30));
            responses.put(304, Map.of("jaw", 0.75, "eye", 1.5));
            final PythonSdkGatewaySession session = newSyncSession(scope, new ObjectHandleRegistry(), responses);

            final Method optMethod = GenericHookFixture.class.getMethod("resolveOptionalPath");
            assertEquals(Optional.of("/hook/path.moc3"), session.invokeHookCallback(optMethod, 301, new Object[0]));
            assertEquals(Optional.empty(), session.invokeHookCallback(optMethod, 302, new Object[0]));

            final Method listMethod = GenericHookFixture.class.getMethod("collectIndices");
            final List<Integer> indices = (List<Integer>) session.invokeHookCallback(listMethod, 303, new Object[0]);
            assertEquals(List.of(10, 20, 30), indices);
            for (final Object elem : indices) {
                assertInstanceOf(Integer.class, elem);
            }

            final Method mapMethod = GenericHookFixture.class.getMethod("computeWeights");
            final Map<String, Float> weights =
                    (Map<String, Float>) session.invokeHookCallback(mapMethod, 304, new Object[0]);
            assertEquals(Map.of("jaw", 0.75f, "eye", 1.5f), weights);
            for (final Object val : weights.values()) {
                assertInstanceOf(Float.class, val);
            }
        } finally {
            scope.close();
        }
    }

    @Test
    void enumEnvelopeDecodesToInterfaceTargetAndRejectsInvalidOrIncompatibleValues() throws Exception {
        final DisposableScope scope = new DisposableScope();
        try {
            final ObjectHandleRegistry handles = new ObjectHandleRegistry();
            final PythonSdkGatewaySession session = newSession(scope, handles, (cb, ctx, args) -> {});

            final Object cancelledWire =
                    msgpackRoundTrip(Map.of("$e", AutoMeshResult.Cancelled.class.getName(), "v", "INSTANCE"));
            final AutoMeshResult decodedCancelled = session.fromWire(cancelledWire, AutoMeshResult.class);
            assertSame(AutoMeshResult.Cancelled.INSTANCE, decodedCancelled);

            final Object noopWire =
                    msgpackRoundTrip(Map.of("$e", BackupSyncTarget.Noop.class.getName(), "v", "INSTANCE"));
            final BackupSyncTarget decodedNoop = session.fromWire(noopWire, BackupSyncTarget.class);
            assertSame(BackupSyncTarget.Noop.INSTANCE, decodedNoop);

            // Incompatible interface target must fail fast with ClassCastException
            assertThrows(ClassCastException.class, () -> session.fromWire(cancelledWire, BackupSyncTarget.class));

            // Invalid enum constant name must fail fast with IllegalArgumentException
            final Object invalidConstWire =
                    msgpackRoundTrip(Map.of("$e", AutoMeshResult.Cancelled.class.getName(), "v", "NON_EXISTENT"));
            assertThrows(
                    IllegalArgumentException.class, () -> session.fromWire(invalidConstWire, AutoMeshResult.class));

            // Non-admitted enum class must fail fast with IllegalArgumentException
            final Object nonAdmittedWire =
                    msgpackRoundTrip(Map.of("$e", Thread.State.class.getName(), "v", "RUNNABLE"));
            assertThrows(IllegalArgumentException.class, () -> session.fromWire(nonAdmittedWire, AutoMeshResult.class));
        } finally {
            scope.close();
        }
    }
}
