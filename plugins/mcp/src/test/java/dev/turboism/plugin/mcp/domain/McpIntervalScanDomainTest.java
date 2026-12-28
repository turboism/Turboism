package dev.turboism.plugin.mcp.domain;

import static org.junit.jupiter.api.Assertions.*;

import dev.turboism.plugin.mcp.domain.common.McpAuthoringSnapshotStore;
import dev.turboism.plugin.mcp.domain.common.McpStoredAuthoringDomain;
import dev.turboism.plugin.mcp.domain.common.McpToolCatalog;
import dev.turboism.plugin.mcp.domain.validation.McpGeometryValidationDomain;
import dev.turboism.plugin.mcp.domain.visual.McpRenderDomain;
import dev.turboism.plugin.mcp.support.McpOperationEffect;
import dev.turboism.plugin.mcp.transport.McpExecutionBridge;
import dev.turboism.plugin.mcp.transport.McpRequestRegistry;
import dev.turboism.sdk.cubism.CubismFacade;
import dev.turboism.sdk.cubism.DocumentSnapshot;
import dev.turboism.sdk.cubism.ModelSnapshot;
import dev.turboism.sdk.cubism.history.CubismHistory;
import dev.turboism.sdk.cubism.history.HistorySnapshot;
import dev.turboism.sdk.cubism.id.ArtMeshId;
import dev.turboism.sdk.cubism.id.ModelId;
import dev.turboism.sdk.cubism.id.ParameterId;
import dev.turboism.sdk.cubism.model.*;
import dev.turboism.sdk.json.Json;
import dev.turboism.test.ui.FakeDirectUiScheduler;
import java.lang.reflect.Proxy;
import java.nio.charset.StandardCharsets;
import java.util.*;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.Test;

final class McpIntervalScanDomainTest {

    @Test
    void intervalScanToolRegistrationIsReadOnlyTransactionEligibleAndSupportsAllVersions() {
        final var env = new DomainEnv();
        final var reg = env.catalog.registration(McpGeometryValidationDomain.INTERVAL_SCAN);
        assertEquals(McpOperationEffect.READ, reg.effect());
        assertTrue(reg.transactionEligible());
        final var annotations = (Map<?, ?>) reg.publicDefinition().get("annotations");
        assertEquals(true, annotations.get("readOnlyHint"));
        assertEquals(false, annotations.get("destructiveHint"));
        assertTrue(reg.versionSupport().supportedVersions().contains("5.0.00"));
        assertTrue(reg.versionSupport().supportedVersions().contains("5.3.05"));
    }

    @Test
    void parameterPathSingleAxisScanDetectsMidIntervalFlipWithoutMutatingLiveModel() {
        final var env = new DomainEnv();
        final Map<String, Object> result = env.call(Map.of(
                "mode",
                "parameter_path",
                "parameterId",
                "X",
                "from",
                -1.0,
                "to",
                1.0,
                "initialSamples",
                4,
                "budget",
                24,
                "minStep",
                0.02,
                "topK",
                3));

        assertEquals(true, result.get("ok"), result.toString());
        assertEquals("parameter_path", result.get("mode"));
        assertEquals(false, result.get("truncated"));
        final var summary = (Map<?, ?>) result.get("summary");
        assertTrue(((Number) summary.get("maxFlippedTriangles")).intValue() > 0);
        assertTrue(((Number) summary.get("maxEdgeStretch")).doubleValue() > 2.5);
        assertTrue(((Number) result.get("refinedSamples")).intValue() > 0);
        assertEquals(0, env.parameterSetCalls.get(), "Interval scan must never mutate live parameters");

        final var worstPoses = (List<?>) result.get("worstPoses");
        assertFalse(worstPoses.isEmpty());
        final var top = (Map<?, ?>) worstPoses.get(0);
        assertEquals(1, top.get("rank"));
        assertEquals(0.0, ((Number) top.get("coordinate")).doubleValue(), 0.05);
        assertNull(top.get("frame"));
    }

    @Test
    void parameterPathMultiAxisAndFixedParametersAreEvaluatedOffEdt() {
        final var env = new DomainEnv();
        final Map<String, Object> result = env.call(Map.of(
                "mode",
                "parameter_path",
                "startParameters",
                Map.of("X", -1.0),
                "endParameters",
                Map.of("X", 1.0),
                "fixedParameters",
                Map.of("Y", 0.0),
                "initialSamples",
                5,
                "budget",
                32));

        assertEquals(true, result.get("ok"), result.toString());
        assertEquals("parameter_path", result.get("mode"));
        assertEquals(0, env.parameterSetCalls.get());
        final var source = (Map<?, ?>) result.get("scanSource");
        assertEquals("normalized_t", source.get("coordinateSpace"));
    }

    @Test
    void animationModeEvaluatesReadOnlyAnimationCurvesWithoutMutatingEditorState() {
        final var env = new DomainEnv();
        final Map<String, Object> result = env.call(Map.of(
                "mode",
                "animation",
                "animationName",
                "TestAnim.can3",
                "sceneName",
                "Scene 1",
                "startFrame",
                0.0,
                "endFrame",
                10.0,
                "initialSamples",
                4,
                "budget",
                48,
                "minStep",
                0.25));

        assertEquals(true, result.get("ok"), result.toString());
        assertEquals("animation", result.get("mode"));
        final var summary = (Map<?, ?>) result.get("summary");
        assertTrue(((Number) summary.get("maxFlippedTriangles")).intValue() > 0);
        assertEquals(0, env.parameterSetCalls.get());

        final var source = (Map<?, ?>) result.get("scanSource");
        assertEquals("TestAnim.can3", source.get("animationName"));
        assertEquals("Scene 1", source.get("sceneName"));

        final var worstPoses = (List<?>) result.get("worstPoses");
        assertFalse(worstPoses.isEmpty());
        final var top = (Map<?, ?>) worstPoses.get(0);
        assertNotNull(top.get("frame"));
        final double frame = ((Number) top.get("frame")).doubleValue();
        assertTrue(frame > 2.5 && frame < 7.5, "Expected peak frame near 5.0, got " + frame);
    }

    @Test
    void cooperativeCancellationViaRequestRegistryStopsScanDeterministically() {
        final var env = new DomainEnv();
        final var registry = new McpRequestRegistry();
        try (var ignored = registry.enter("session-1", "req-cancel")) {
            assertTrue(registry.cancel("session-1", "req-cancel"));
            assertThrows(
                    java.util.concurrent.CancellationException.class,
                    () -> env.call(Map.of(
                            "mode",
                            "parameter_path",
                            "parameterId",
                            "X",
                            "from",
                            -1.0,
                            "to",
                            1.0,
                            "initialSamples",
                            9,
                            "budget",
                            64)));
        }
    }

    @Test
    void invalidArgumentsAndBoundsFailClosed() {
        final var env = new DomainEnv();

        // Unknown parameter
        final var missingParam =
                env.call(Map.of("mode", "parameter_path", "parameterId", "DoesNotExist", "from", -1.0, "to", 1.0));
        assertEquals(false, missingParam.get("ok"));
        assertEquals("NOT_FOUND", ((Map<?, ?>) missingParam.get("error")).get("code"));

        // Budget exceeding hard cap (> 1024) fails closed via schema validation
        assertThrows(
                IllegalArgumentException.class,
                () -> env.call(
                        Map.of("mode", "parameter_path", "parameterId", "X", "from", -1.0, "to", 1.0, "budget", 5000)));

        // Unexpected field rejected by closed schema
        assertThrows(
                IllegalArgumentException.class,
                () -> env.call(Map.of(
                        "mode",
                        "parameter_path",
                        "parameterId",
                        "X",
                        "from",
                        -1.0,
                        "to",
                        1.0,
                        "unexpectedField",
                        true)));
    }

    @Test
    void oversizedResponseIsGracefullyTruncatedWithin240KiB() {
        // Build a model with 220 flipped ArtMeshes and request topK = 32 so full output exceeds 240 KiB
        final var env = new DomainEnv(220);
        final Map<String, Object> result = env.call(Map.of(
                "mode",
                "parameter_path",
                "parameterId",
                "X",
                "from",
                -1.0,
                "to",
                1.0,
                "initialSamples",
                16,
                "budget",
                48,
                "topK",
                32,
                "maxWorstTrianglesPerMesh",
                8));

        assertEquals(true, result.get("ok"), result.toString());
        final int bytes = Json.stringify(result).getBytes(StandardCharsets.UTF_8).length;
        assertTrue(
                bytes <= McpGeometryValidationDomain.MAX_INTERVAL_SCAN_RESPONSE_BYTES,
                "Serialized payload bytes (" + bytes + ") must not exceed 240 KiB");
        assertEquals(true, result.get("truncated"), "Expected oversized payload to set truncated=true");
        // Verify that the 240 KiB byte-budget loop actually trimmed trailing poses/problemMeshes while preserving rank
        // 1
        final var worstPoses = (List<?>) result.get("worstPoses");
        final var lastPose = (Map<?, ?>) worstPoses.get(worstPoses.size() - 1);
        final var lastMeshes = (List<?>) lastPose.get("problemMeshes");
        assertTrue(
                worstPoses.size() < 32 || lastMeshes.size() < 220,
                "Expected byte-budget truncation to reduce worstPoses or trailing problemMeshes");
    }

    @Test
    void unknownAndHiddenTargetFiltersFailClosedWithDeterministicErrorCodes() {
        final var env = new DomainEnv();

        final var unknownMesh = env.call(Map.of(
                "mode",
                "parameter_path",
                "parameterId",
                "X",
                "from",
                -1.0,
                "to",
                1.0,
                "artMeshIds",
                List.of("NoSuchMesh")));
        assertEquals(false, unknownMesh.get("ok"));
        assertEquals("NOT_FOUND", ((Map<?, ?>) unknownMesh.get("error")).get("code"));

        final var unknownDef = env.call(Map.of(
                "mode",
                "parameter_path",
                "parameterId",
                "X",
                "from",
                -1.0,
                "to",
                1.0,
                "deformerIds",
                List.of("NoSuchDeformer")));
        assertEquals(false, unknownDef.get("ok"));
        assertEquals("NOT_FOUND", ((Map<?, ?>) unknownDef.get("error")).get("code"));

        final var hiddenEnv = new DomainEnv(1, false, mockAnimationDocument());
        final var hiddenOnly = hiddenEnv.call(Map.of(
                "mode",
                "parameter_path",
                "parameterId",
                "X",
                "from",
                -1.0,
                "to",
                1.0,
                "artMeshIds",
                List.of("ArtMesh_000")));
        assertEquals(false, hiddenOnly.get("ok"));
        assertEquals("INVALID_ARGUMENT", ((Map<?, ?>) hiddenOnly.get("error")).get("code"));
    }

    @Test
    void animationModeRejectsMultiModelTracksAndMutedTracksAndHonorsTrackStartFrame() {
        // 1. Multiple LIVE2D_MODEL tracks without explicit trackGuid -> INVALID_ARGUMENT
        final var trackA = mockModelTrack("track-a", "Track A", 0, 10, false, true);
        final var trackB = mockModelTrack("track-b", "Track B", 0, 10, false, true);
        final var multiEnv = new DomainEnv(1, true, mockAnimationDocumentWithTracks(List.of(trackA, trackB), 0, 10));
        final var multiRes = multiEnv.call(Map.of("mode", "animation", "startFrame", 0.0, "endFrame", 10.0));
        assertEquals(false, multiRes.get("ok"));
        assertEquals("INVALID_ARGUMENT", ((Map<?, ?>) multiRes.get("error")).get("code"));

        // 2. Muted track -> INVALID_ARGUMENT
        final var mutedTrack = mockModelTrack("track-muted", "Muted Track", 0, 10, true, true);
        final var mutedEnv = new DomainEnv(1, true, mockAnimationDocumentWithTracks(List.of(mutedTrack), 0, 10));
        final var mutedRes = mutedEnv.call(Map.of("mode", "animation", "startFrame", 0.0, "endFrame", 10.0));
        assertEquals(false, mutedRes.get("ok"));
        assertEquals("INVALID_ARGUMENT", ((Map<?, ?>) mutedRes.get("error")).get("code"));

        // 3. Shifted trackStartFrame = 20 -> peak localizes near scene frame 25 (not frame 5)
        final var shiftedTrack = mockModelTrack("track-shifted", "Shifted Track", 20, 10, false, true);
        final var shiftedEnv = new DomainEnv(1, true, mockAnimationDocumentWithTracks(List.of(shiftedTrack), 0, 30));
        final var shiftedRes = shiftedEnv.call(Map.of(
                "mode",
                "animation",
                "startFrame",
                20.0,
                "endFrame",
                30.0,
                "initialSamples",
                4,
                "budget",
                48,
                "minStep",
                0.25));
        assertEquals(true, shiftedRes.get("ok"), shiftedRes.toString());
        final var top = (Map<?, ?>) ((List<?>) shiftedRes.get("worstPoses")).get(0);
        final double peak = ((Number) top.get("frame")).doubleValue();
        assertTrue(peak > 22.5 && peak < 27.5, "Expected shifted peak near 25, got " + peak);
    }

    @Test
    void problemMeshesAreCappedAt256ItemsPerPoseEvenWhenModelHasMore() {
        final var env = new DomainEnv(270);
        final Map<String, Object> result = env.call(Map.of(
                "mode",
                "parameter_path",
                "parameterId",
                "X",
                "from",
                -1.0,
                "to",
                1.0,
                "initialSamples",
                3,
                "budget",
                4,
                "topK",
                1));

        assertEquals(true, result.get("ok"), result.toString());
        assertEquals(true, result.get("truncated"));
        final var worstPoses = (List<?>) result.get("worstPoses");
        assertFalse(worstPoses.isEmpty());
        final var firstPose = (Map<?, ?>) worstPoses.get(0);
        final var meshes = (List<?>) firstPose.get("problemMeshes");
        assertTrue(meshes.size() <= 256, "Expected problemMeshes capped at 256, got " + meshes.size());
        final int bytes = Json.stringify(result).getBytes(StandardCharsets.UTF_8).length;
        assertTrue(bytes <= McpGeometryValidationDomain.MAX_INTERVAL_SCAN_RESPONSE_BYTES);
    }

    private static final class DomainEnv {
        final AtomicInteger parameterSetCalls = new AtomicInteger(0);
        final McpToolCatalog catalog;

        DomainEnv() {
            this(1, true, mockAnimationDocument());
        }

        DomainEnv(final int meshCount) {
            this(meshCount, true, mockAnimationDocument());
        }

        DomainEnv(final int meshCount, final boolean visibleDrawables, final AnimationDocument animDoc) {
            final var paramX = mockParameter("X", "guid-x", -1f, 1f, -1f, -1f, parameterSetCalls);
            final var paramY = mockParameter("Y", "guid-y", -1f, 1f, 0f, 0f, parameterSetCalls);
            final List<Drawable> drawables = new ArrayList<>();
            for (int i = 0; i < meshCount; i++) {
                drawables.add(mockFlippingDrawable("ArtMesh_" + String.format("%03d", i), visibleDrawables));
            }
            final var canvas = proxy(Canvas.class, (name, args) -> switch (name) {
                case "widthPixels" -> 1000.0f;
                case "heightPixels" -> 1000.0f;
                default -> throw new UnsupportedOperationException(name);
            });
            final var model = proxy(CubismModel.class, (name, args) -> switch (name) {
                case "id" -> new ModelId("model");
                case "parameters" ->
                    proxy(Parameters.class, (n, a) -> switch (n) {
                        case "all" -> List.of(paramX, paramY);
                        default -> throw new UnsupportedOperationException(n);
                    });
                case "deformers" ->
                    proxy(Deformers.class, (n, a) -> switch (n) {
                        case "all" -> List.of();
                        default -> throw new UnsupportedOperationException(n);
                    });
                case "drawables" ->
                    proxy(Drawables.class, (n, a) -> switch (n) {
                        case "all" -> drawables;
                        default -> throw new UnsupportedOperationException(n);
                    });
                case "canvas" -> canvas;
                case "animationDocuments" -> List.of(animDoc);
                default -> throw new UnsupportedOperationException("CubismModel." + name);
            });
            final var snap = new ModelSnapshot("model", "Model", List.of(), List.of(), List.of(), List.of());
            final var facade = proxy(CubismFacade.class, (name, args) -> switch (name) {
                case "activeModelDocument" ->
                    Optional.of(
                            new DocumentSnapshot("doc", "Model", "model.cmo3", Optional.empty(), Optional.of(snap)));
                case "activeModel" -> Optional.of(snap);
                case "model" -> (CubismModelAccess) () -> model;
                case "history" ->
                    proxy(
                            CubismHistory.class,
                            (n, a) -> new HistorySnapshot(
                                    HistorySnapshot.Availability.AVAILABLE,
                                    1,
                                    1,
                                    0,
                                    List.of(),
                                    false,
                                    false,
                                    "doc-bind",
                                    "mgr-bind"));
                default -> throw new UnsupportedOperationException("CubismFacade." + name);
            });
            final var bridge = new McpExecutionBridge(FakeDirectUiScheduler.immediateWithAssertionLater());
            final var renderDomain = new McpRenderDomain(facade, bridge);
            final var store = new McpAuthoringSnapshotStore(() -> 0L);
            final var domain = new McpGeometryValidationDomain(
                    store,
                    bridge,
                    () -> new McpStoredAuthoringDomain.Context(model, Map.of("documentId", "doc", "modelId", "model")),
                    facade,
                    renderDomain,
                    System::nanoTime);
            this.catalog = domain.tools();
        }

        @SuppressWarnings("unchecked")
        Map<String, Object> call(final Map<String, Object> args) {
            return (Map<String, Object>) catalog.call(McpGeometryValidationDomain.INTERVAL_SCAN, args)
                    .get("structuredContent");
        }
    }

    private static Parameter mockParameter(
            final String id,
            final String guid,
            final float min,
            final float max,
            final float def,
            final float current,
            final AtomicInteger setCalls) {
        return proxy(Parameter.class, (name, args) -> switch (name) {
            case "id" -> new ParameterId(id);
            case "guid" -> guid;
            case "getMinimumValue" -> min;
            case "getMaximumValue" -> max;
            case "getDefaultValue" -> def;
            case "getValue" -> current;
            case "repeat" -> Optional.of(false);
            case "keyValues" -> floats(-1f, 0f, 1f);
            case "getParameterBindings" -> List.of();
            case "setValue" -> {
                setCalls.incrementAndGet();
                yield null;
            }
            default -> throw new UnsupportedOperationException("Parameter." + name);
        });
    }

    private static Drawable mockFlippingDrawable(final String id) {
        return mockFlippingDrawable(id, true);
    }

    private static Drawable mockFlippingDrawable(final String id, final boolean visible) {
        final var axisX =
                new ArtMeshAuthoringSnapshot.Axis("guid-x", new ParameterId("X"), -1f, 0f, 1f, List.of(-1f, 0f, 1f));
        final List<Point2> cleanQuad =
                List.of(new Point2(0f, 0f), new Point2(100f, 0f), new Point2(100f, 100f), new Point2(0f, 100f));
        final List<Point2> flippedQuad =
                List.of(new Point2(0f, 0f), new Point2(0f, 350f), new Point2(350f, 350f), new Point2(350f, 0f));
        final var forms = List.of(
                new ArtMeshAuthoringSnapshot.Form("f0", cleanQuad, 500, Optional.of(1.0f)),
                new ArtMeshAuthoringSnapshot.Form("f1", flippedQuad, 500, Optional.of(1.0f)),
                new ArtMeshAuthoringSnapshot.Form("f2", cleanQuad, 500, Optional.of(1.0f)));
        final var cells = List.of(
                new ArtMeshAuthoringSnapshot.Cell(
                        "f0", List.of(new ArtMeshAuthoringSnapshot.Coordinate("guid-x", -1f))),
                new ArtMeshAuthoringSnapshot.Cell("f1", List.of(new ArtMeshAuthoringSnapshot.Coordinate("guid-x", 0f))),
                new ArtMeshAuthoringSnapshot.Cell(
                        "f2", List.of(new ArtMeshAuthoringSnapshot.Coordinate("guid-x", 1f))));
        final var sourceGeo = new ArtMeshGeometry(
                cleanQuad,
                List.of(new Point2(0f, 0f), new Point2(1f, 0f), new Point2(1f, 1f), new Point2(0f, 1f)),
                List.of(0, 1, 2, 0, 2, 3));
        final var snapshot = new ArtMeshAuthoringSnapshot(
                new ArtMeshId(id), "src-" + id, sourceGeo, List.of(axisX), cells, forms, List.of());
        final float[] baseVerts = {0f, 0f, 100f, 0f, 100f, 100f, 0f, 100f};
        final float[] uvs = {0f, 0f, 1f, 0f, 1f, 1f, 0f, 1f};
        final int[] indices = {0, 1, 2, 0, 2, 3};
        return proxy(Drawable.class, (name, args) -> switch (name) {
            case "id" -> new ArtMeshId(id);
            case "name" -> id;
            case "parentDeformerId" -> Optional.empty();
            case "parentPartId" -> Optional.empty();
            case "drawOrder", "getDrawOrder" -> 500;
            case "getOpacity" -> 1.0f;
            case "visibleInHierarchy", "visible" -> visible;
            case "blendMode" -> BlendMode.NORMAL;
            case "multiplyColor", "screenColor" -> null;
            case "maskIds" -> List.of();
            case "texturePixels" -> Optional.empty();
            case "vertexUvs" -> floats(uvs);
            case "indices" -> ints(indices);
            case "vertexPositions" -> floats(baseVerts);
            case "authoringSnapshot" -> snapshot;
            default -> throw new UnsupportedOperationException("Drawable." + name);
        });
    }

    private static AnimationTrack mockModelTrack(
            final String guid,
            final String trackName,
            final int startFrame,
            final int durationFrames,
            final boolean muted,
            final boolean visible) {
        // Mesh flips at X = 0.0 and is clean at X = -1.0 / +1.0,
        // so animate X from -1.0 (frame 0) -> 0.0 (frame 5) -> +1.0 (frame 10)
        final var kStart = AnimationKeyframe.scalar(
                0,
                -1.0,
                AnimationCurveType.BEZIER,
                Optional.empty(),
                Optional.of(new AnimationBezierHandle(2.0f, -1.0, false)));
        final var kMid = AnimationKeyframe.scalar(
                5,
                0.0,
                AnimationCurveType.BEZIER,
                Optional.of(new AnimationBezierHandle(3.0f, 0.0, false)),
                Optional.of(new AnimationBezierHandle(7.0f, 0.0, false)));
        final var kEnd = AnimationKeyframe.scalar(
                10,
                1.0,
                AnimationCurveType.LINEAR,
                Optional.of(new AnimationBezierHandle(8.0f, 1.0, false)),
                Optional.empty());
        final var attr = proxy(AnimationAttribute.class, (name, args) -> switch (name) {
            case "kind" -> AnimationAttributeKind.FLOAT;
            case "active" -> true;
            case "parameterId" -> Optional.of(new ParameterId("X"));
            case "name" -> "X";
            case "keyframes" -> List.of(kStart, kMid, kEnd);
            case "fadeInMillis", "fadeOutMillis" -> OptionalInt.empty();
            default -> throw new UnsupportedOperationException("AnimationAttribute." + name);
        });
        return proxy(AnimationTrack.class, (name, args) -> switch (name) {
            case "guid" -> guid;
            case "name" -> trackName;
            case "kind" -> AnimationTrackKind.LIVE2D_MODEL;
            case "startFrame" -> startFrame;
            case "durationFrames" -> durationFrames;
            case "internalOffset" -> 0;
            case "repeat" -> false;
            case "muted" -> muted;
            case "visible" -> visible;
            case "solo" -> false;
            case "attributes" -> List.of(attr);
            case "children" -> List.of();
            case "formEditEffect", "eyeBlinkEffect", "lipSyncEffect", "paramCtrlGroupsEffect" -> Optional.empty();
            default -> throw new UnsupportedOperationException("AnimationTrack." + name);
        });
    }

    private static AnimationDocument mockAnimationDocumentWithTracks(
            final List<AnimationTrack> tracks, final int sceneStart, final int sceneDuration) {
        final var scene = proxy(AnimationScene.class, (name, args) -> switch (name) {
            case "guid" -> "scene-1";
            case "name" -> "Scene 1";
            case "framesPerSecond" -> 30.0;
            case "startFrame" -> sceneStart;
            case "durationFrames" -> sceneDuration;
            case "tracks" -> tracks;
            default -> throw new UnsupportedOperationException("AnimationScene." + name);
        });
        return proxy(AnimationDocument.class, (name, args) -> switch (name) {
            case "animationName" -> "TestAnim.can3";
            case "scenes" -> List.of(scene);
            case "currentSceneName" -> Optional.empty();
            default -> throw new UnsupportedOperationException("AnimationDocument." + name);
        });
    }

    private static AnimationDocument mockAnimationDocument() {
        return mockAnimationDocumentWithTracks(
                List.of(mockModelTrack("track-1", "Model Track", 0, 10, false, true)), 0, 10);
    }

    private static FloatSequence floats(final float... values) {
        return new FloatSequence() {
            @Override
            public int size() {
                return values.length;
            }

            @Override
            public float get(final int index) {
                return values[index];
            }
        };
    }

    private static IntSequence ints(final int... values) {
        return new IntSequence() {
            @Override
            public int size() {
                return values.length;
            }

            @Override
            public int get(final int index) {
                return values[index];
            }
        };
    }

    @SuppressWarnings("unchecked")
    private static <T> T proxy(
            final Class<T> type, final java.util.function.BiFunction<String, Object[], Object> handler) {
        return (T) Proxy.newProxyInstance(
                type.getClassLoader(), new Class<?>[] {type}, (p, m, a) -> handler.apply(m.getName(), a));
    }
}
