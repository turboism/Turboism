package dev.turboism.plugin.mcp.geometry.pose;

import static org.junit.jupiter.api.Assertions.*;

import dev.turboism.plugin.mcp.geometry.quality.McpEvaluatedMeshQuality;
import dev.turboism.plugin.mcp.geometry.raster.McpMeshRasterizer;
import dev.turboism.sdk.cubism.id.ArtMeshId;
import dev.turboism.sdk.cubism.id.DeformerId;
import dev.turboism.sdk.cubism.id.ParameterId;
import dev.turboism.sdk.cubism.model.ArtMeshAuthoringSnapshot;
import dev.turboism.sdk.cubism.model.ArtMeshGeometry;
import dev.turboism.sdk.cubism.model.ArtPathPoint;
import dev.turboism.sdk.cubism.model.BlendMode;
import dev.turboism.sdk.cubism.model.Color;
import dev.turboism.sdk.cubism.model.GlueAuthoringSnapshot;
import dev.turboism.sdk.cubism.model.GlueId;
import dev.turboism.sdk.cubism.model.GlueVertexBinding;
import dev.turboism.sdk.cubism.model.ModelObjectKind;
import dev.turboism.sdk.cubism.model.ModelObjectReference;
import dev.turboism.sdk.cubism.model.ParameterInterpolation;
import dev.turboism.sdk.cubism.model.Point2;
import dev.turboism.sdk.cubism.model.RotationAuthoringSnapshot;
import dev.turboism.sdk.cubism.model.RotationDeformerForm;
import dev.turboism.sdk.cubism.model.RotationMorphSnapshot;
import dev.turboism.sdk.cubism.model.WarpAuthoringSnapshot;
import dev.turboism.sdk.cubism.model.WarpMorphSnapshot;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Collectors;
import org.junit.jupiter.api.Test;

final class McpGeometryPruningPipelineTest {

    // ---- 1. Dependency closure unit tests ----

    @Test
    void dependencyClosureCollectsSingleAndMultiLevelAncestorDeformersAndPrunesUnrelated() {
        final var paramX = param("X", "guid-x", 0, -1f, 1f, 0f);
        final var rootDef = staticRotationDeformer("def-root", null, 0f, 10f, 20f);
        final var midDef = staticRotationDeformer("def-mid", "def-root", 0f, 5f, 5f);
        final var leafDef = staticRotationDeformer("def-leaf", "def-mid", 0f, 1f, 1f);
        final var singleDef = staticRotationDeformer("def-single", null, 0f, 2f, 2f);
        final var unrelatedDef = staticRotationDeformer("def-unrelated", null, 0f, 99f, 99f);

        final var targetDeep = simpleQuadDrawable("mesh-deep", "def-leaf", null, 0, true, 0f, 0f, 10f, 10f);
        final var targetSingle = simpleQuadDrawable("mesh-single", "def-single", null, 1, true, 0f, 0f, 10f, 10f);
        final var unrelatedMesh = simpleQuadDrawable("mesh-other", "def-unrelated", null, 2, true, 0f, 0f, 10f, 10f);

        final var deformers = new LinkedHashMap<String, McpSoftwarePoseEvaluator.DeformerNode>();
        deformers.put(rootDef.id(), rootDef);
        deformers.put(midDef.id(), midDef);
        deformers.put(leafDef.id(), leafDef);
        deformers.put(singleDef.id(), singleDef);
        deformers.put(unrelatedDef.id(), unrelatedDef);

        final var snapshot = buildSnapshot(
                Map.of("X", paramX),
                Map.of("part-1", simplePart("part-1", null)),
                deformers,
                List.of(targetDeep, targetSingle, unrelatedMesh),
                List.of(simpleArtPath("artpath-1")),
                List.of(),
                List.of(simpleAlias("alias-1", "mesh-deep")));

        final var compiled = McpSoftwarePoseEvaluator.compileGeometry(snapshot, Set.of("mesh-deep", "mesh-single"));

        assertEquals(
                Set.of("mesh-deep", "mesh-single"),
                compiled.drawables().stream().map(d -> d.node().id()).collect(Collectors.toSet()));
        assertEquals(
                Set.of("def-root", "def-mid", "def-leaf", "def-single"),
                compiled.deformers().stream().map(d -> d.node().id()).collect(Collectors.toSet()));
        assertTrue(compiled.glues().isEmpty());
    }

    @Test
    void dependencyClosureGuardsCyclicParentDeformersAndRespectsMaxDepth() {
        final var paramX = param("X", "guid-x", 0, -1f, 1f, 0f);
        final var deformers = new LinkedHashMap<String, McpSoftwarePoseEvaluator.DeformerNode>();
        // Cycle: cyc-a -> cyc-b -> cyc-a
        deformers.put("cyc-a", staticRotationDeformer("cyc-a", "cyc-b", 0f, 1f, 0f));
        deformers.put("cyc-b", staticRotationDeformer("cyc-b", "cyc-a", 0f, 0f, 1f));

        // Deep chain of 140 deformers: deep-0 -> deep-1 -> ... -> deep-139
        for (int i = 0; i < 140; i++) {
            final String parent = (i + 1 < 140) ? ("deep-" + (i + 1)) : null;
            deformers.put("deep-" + i, staticRotationDeformer("deep-" + i, parent, 0f, 0f, 0f));
        }

        final var cyclicMesh = simpleQuadDrawable("mesh-cyc", "cyc-a", null, 0, true, 0f, 0f, 10f, 10f);
        final var deepMesh = simpleQuadDrawable("mesh-deep", "deep-0", null, 1, true, 0f, 0f, 10f, 10f);

        final var snapshot = buildSnapshot(
                Map.of("X", paramX),
                Map.of(),
                deformers,
                List.of(cyclicMesh, deepMesh),
                List.of(),
                List.of(),
                List.of());

        final var cyclicCompiled = McpSoftwarePoseEvaluator.compileGeometry(snapshot, Set.of("mesh-cyc"));
        assertEquals(
                Set.of("cyc-a", "cyc-b"),
                cyclicCompiled.deformers().stream().map(d -> d.node().id()).collect(Collectors.toSet()));

        final var deepCompiled = McpSoftwarePoseEvaluator.compileGeometry(snapshot, Set.of("mesh-deep"));
        assertEquals(
                McpSoftwarePoseEvaluator.MAX_DEFORMER_DEPTH,
                deepCompiled.deformers().size());
        assertTrue(deepCompiled.deformers().stream().anyMatch(d -> d.node().id().equals("deep-0")));
        assertTrue(deepCompiled.deformers().stream().anyMatch(d -> d.node().id().equals("deep-127")));
        assertFalse(
                deepCompiled.deformers().stream().anyMatch(d -> d.node().id().equals("deep-128")));
    }

    @Test
    void dependencyClosureExpandsMultiHopGlueChainAndPreservesOriginalGlueOrder() {
        final var paramX = param("X", "guid-x", 0, 0f, 1f, 0f);
        final var defB = staticRotationDeformer("def-b", null, 0f, 50f, 0f);
        final var defC = staticRotationDeformer("def-c", null, 0f, 0f, 50f);
        final var defUnrelated = staticRotationDeformer("def-unrelated", null, 0f, 99f, 99f);

        final var meshA = simpleQuadDrawable("mesh-a", null, null, 0, true, 0f, 0f, 100f, 100f);
        final var meshB = simpleQuadDrawable("mesh-b", "def-b", null, 1, true, 200f, 0f, 300f, 100f);
        final var meshC = simpleQuadDrawable("mesh-c", "def-c", null, 2, true, 400f, 200f, 500f, 300f);
        final var meshD = simpleQuadDrawable("mesh-d", "def-unrelated", null, 3, true, 600f, 0f, 700f, 100f);
        final var meshE = simpleQuadDrawable("mesh-e", null, null, 4, true, 800f, 0f, 900f, 100f);

        // Order-sensitive chain on vertex 0:
        // glue-1 blends (A.0, B.0) first, then glue-2 blends (B.0, C.0) second, then glue-3 blends (A.0, C.0) third.
        // Plus an empty glue to mesh-d (must be ignored) and an unrelated glue between D and E (must be pruned).
        final var glue1 =
                staticGlue("glue-1", "mesh-a", "mesh-b", 1.0f, List.of(new GlueVertexBinding(0, 0, 0.25f, 0.75f)));
        final var glueEmpty = staticGlue("glue-empty", "mesh-a", "mesh-d", 1.0f, List.of());
        final var glueUnrelated =
                staticGlue("glue-de", "mesh-d", "mesh-e", 1.0f, List.of(new GlueVertexBinding(0, 0, 0.5f, 0.5f)));
        final var glue2 =
                staticGlue("glue-2", "mesh-b", "mesh-c", 0.8f, List.of(new GlueVertexBinding(0, 0, 0.6f, 0.4f)));
        final var glue3 =
                staticGlue("glue-3", "mesh-a", "mesh-c", 0.5f, List.of(new GlueVertexBinding(0, 0, 0.3f, 0.7f)));

        final var deformers = new LinkedHashMap<String, McpSoftwarePoseEvaluator.DeformerNode>();
        deformers.put(defB.id(), defB);
        deformers.put(defC.id(), defC);
        deformers.put(defUnrelated.id(), defUnrelated);

        final var snapshot = buildSnapshot(
                Map.of("X", paramX),
                Map.of(),
                deformers,
                List.of(meshA, meshB, meshC, meshD, meshE),
                List.of(),
                List.of(glue1, glueEmpty, glueUnrelated, glue2, glue3),
                List.of());

        // Root only mesh-a: transitive closure must pull mesh-b, mesh-c, def-b, def-c, and glues [glue-1, glue-2,
        // glue-3] in exact order.
        final var compiled = McpSoftwarePoseEvaluator.compileGeometry(snapshot, Set.of("mesh-a"));
        assertEquals(
                Set.of("mesh-a", "mesh-b", "mesh-c"),
                compiled.drawables().stream().map(d -> d.node().id()).collect(Collectors.toSet()));
        assertEquals(
                Set.of("def-b", "def-c"),
                compiled.deformers().stream().map(d -> d.node().id()).collect(Collectors.toSet()));
        assertEquals(
                List.of("glue-1", "glue-2", "glue-3"),
                compiled.glues().stream().map(g -> g.node().id()).toList());

        // Verify bit-exact equivalence with full evaluatePose
        final var fullCompiled = McpSoftwarePoseEvaluator.compile(snapshot);
        final var fullById = indexRenderMeshes(McpSoftwarePoseEvaluator.evaluatePose(fullCompiled, Map.of("X", 0.5f)));
        final var prunedById = indexGeoMeshes(McpSoftwarePoseEvaluator.evaluateGeometry(compiled, Map.of("X", 0.5f)));
        assertArrayEquals(fullById.get("mesh-a"), prunedById.get("mesh-a"));
        assertArrayEquals(fullById.get("mesh-b"), prunedById.get("mesh-b"));
        assertArrayEquals(fullById.get("mesh-c"), prunedById.get("mesh-c"));

        // Sanity-check that glue ordering actually matters (reversed order gives different result for mesh-a.0)
        final var reversedSnapshot = buildSnapshot(
                Map.of("X", paramX),
                Map.of(),
                deformers,
                List.of(meshA, meshB, meshC),
                List.of(),
                List.of(glue3, glue2, glue1),
                List.of());
        final var reversedById = indexGeoMeshes(
                McpSoftwarePoseEvaluator.evaluateGeometry(reversedSnapshot, Set.of("mesh-a"), Map.of("X", 0.5f)));
        assertNotEquals(
                prunedById.get("mesh-a")[0],
                reversedById.get("mesh-a")[0],
                1e-3f,
                "Test fixture must be sensitive to Glue application order");
    }

    @Test
    void intervalScanIncludesTrackedVerticesOnNonTargetMeshAndItsGluedNeighbors() {
        final var paramX = param("X", "guid-x", 0, -1f, 1f, 0f);
        // targetMesh is stationary; trackedMesh jumps sharply in Y at X=0 and is glued to neighborMesh.
        final var targetMesh = animatedQuadDrawable(
                "mesh-target",
                null,
                0,
                List.of(-1f, 0f, 1f),
                List.of(quad(0f, 0f, 100f, 100f), quad(0f, 0f, 100f, 100f), quad(0f, 0f, 100f, 100f)),
                Map.of(),
                List.of());
        final var trackedMesh = animatedQuadDrawable(
                "mesh-tracked",
                null,
                1,
                List.of(-1f, 0f, 1f),
                List.of(quad(200f, 0f, 300f, 100f), quad(200f, 200f, 300f, 300f), quad(200f, 0f, 300f, 100f)),
                Map.of(),
                List.of());
        final var gluedNeighbor = simpleQuadDrawable("mesh-glued", null, null, 2, true, 400f, 0f, 500f, 100f);
        final var glue = staticGlue(
                "glue-track", "mesh-tracked", "mesh-glued", 0.5f, List.of(new GlueVertexBinding(0, 0, 0.5f, 0.5f)));

        final var snapshot = buildSnapshot(
                Map.of("X", paramX),
                Map.of(),
                Map.of(),
                List.of(targetMesh, trackedMesh, gluedNeighbor),
                List.of(),
                List.of(glue),
                List.of());

        final var source = new McpIntervalScanEngine.ParameterPathSource(
                List.of("X"), Map.of("X", -1f), Map.of("X", 1f), Map.of(), true);
        final var config = new McpIntervalScanEngine.ScanConfig(
                source,
                Set.of("mesh-target"),
                Set.of(),
                Set.of(),
                List.of(new McpIntervalScanEngine.TrackedVertexSpec("mesh-tracked", List.of(0))),
                new McpIntervalScanEngine.ScanThresholds(McpEvaluatedMeshQuality.Thresholds.defaults(), 5.0),
                5,
                32,
                0.05,
                5_000L,
                5,
                8);

        final var report = McpIntervalScanEngine.scan(snapshot, config, () -> false, System::nanoTime);

        assertEquals(1, report.targetMeshCount());
        assertEquals(1, report.trackedVertexCount());
        assertTrue(report.refinedSamples() > 0, "Non-target tracked mesh jump must trigger bisection");
        assertTrue(report.maxMidpointDeviation() > 5.0, "Expected midpoint deviation > 5.0");
        assertNotNull(report.worstPoses().get(0).worstTrackedVertex());
        assertEquals(
                "mesh-tracked", report.worstPoses().get(0).worstTrackedVertex().objectId());

        // Verify exact tracked vertex coordinate at X=0 matches full evaluatePose (including glue blending with
        // mesh-glued)
        final var fullAt0 = indexRenderMeshes(McpSoftwarePoseEvaluator.evaluatePose(snapshot, Map.of("X", 0f)));
        final var prunedAt0 = indexGeoMeshes(McpSoftwarePoseEvaluator.evaluateGeometry(
                snapshot, Set.of("mesh-target", "mesh-tracked"), Map.of("X", 0f)));
        assertArrayEquals(fullAt0.get("mesh-tracked"), prunedAt0.get("mesh-tracked"));
    }

    // ---- 2. Bit-exact per-vertex equivalence & ScanReport regression test ----

    @Test
    void bitExactEquivalenceAcrossWarpRotationBlendShapesEllipseGluesAndScanReport() {
        final var snapshot = buildComplexEquivalenceSnapshot();
        final Set<String> targetIds = Set.of("mesh-target");
        final Set<String> rootIds = Set.of("mesh-target", "mesh-tracked");

        final var fullCompiled = McpSoftwarePoseEvaluator.compile(snapshot);
        final var geoCompiled = McpSoftwarePoseEvaluator.compileGeometry(snapshot, rootIds);

        // Verify pruning omitted unrelated meshes, deformers, and glues
        assertFalse(geoCompiled.drawables().stream().anyMatch(d -> d.node().id().equals("mesh-unrelated")));
        assertFalse(geoCompiled.deformers().stream().anyMatch(d -> d.node().id().equals("warp-unrelated")));

        // Verify bit-for-bit identical vertex positions across a 2D pose grid
        final float[] xs = {-1.0f, -0.73f, -0.25f, 0.0f, 0.37f, 0.82f, 1.0f};
        final float[] bs = {0.0f, 0.45f, 1.0f};
        for (float x : xs) {
            for (float b : bs) {
                final Map<String, Float> pose = Map.of("X", x, "BS", b);
                final Map<String, float[]> full =
                        indexRenderMeshes(McpSoftwarePoseEvaluator.evaluatePose(fullCompiled, pose));
                final Map<String, float[]> pruned =
                        indexGeoMeshes(McpSoftwarePoseEvaluator.evaluateGeometry(geoCompiled, pose));

                for (String id : List.of("mesh-target", "mesh-glued-1", "mesh-glued-2", "mesh-tracked")) {
                    assertNotNull(full.get(id), "Missing full mesh " + id);
                    assertNotNull(pruned.get(id), "Missing pruned mesh " + id);
                    assertArrayEquals(
                            full.get(id), pruned.get(id), "Bit-exact mismatch for " + id + " at X=" + x + ", BS=" + b);
                }
            }
        }

        // Verify McpIntervalScanEngine.scan produces exact same quality metrics as full evaluatePose
        final var source = new McpIntervalScanEngine.ParameterPathSource(
                List.of("X", "BS"), Map.of("X", -1f, "BS", 0f), Map.of("X", 1f, "BS", 1f), Map.of(), false);
        final var config = new McpIntervalScanEngine.ScanConfig(
                source,
                targetIds,
                Set.of(),
                Set.of(),
                List.of(new McpIntervalScanEngine.TrackedVertexSpec("mesh-tracked", List.of(0, 2))),
                new McpIntervalScanEngine.ScanThresholds(McpEvaluatedMeshQuality.Thresholds.defaults(), 10.0),
                5,
                32,
                0.05,
                5_000L,
                5,
                8);
        final var report = McpIntervalScanEngine.scan(snapshot, config, () -> false, System::nanoTime);

        assertEquals(1, report.targetMeshCount());
        assertEquals(2, report.trackedVertexCount());
        assertFalse(report.worstPoses().isEmpty());

        // Cross-check the worst pose's quality report directly against full evaluatePose at the exact same coordinate
        final var defaultPose = Map.of("X", 0f, "BS", 0f);
        final float[] fullRest = indexRenderMeshes(McpSoftwarePoseEvaluator.evaluatePose(fullCompiled, defaultPose))
                .get("mesh-target");
        final var worstPose = report.worstPoses().get(0);
        final var fullWorstMesh = McpSoftwarePoseEvaluator.evaluatePose(fullCompiled, worstPose.parameters()).stream()
                .filter(m -> m.id().equals("mesh-target"))
                .findFirst()
                .orElseThrow();
        final var refQuality = McpEvaluatedMeshQuality.evaluateMesh(
                fullWorstMesh.id(),
                fullWorstMesh.name(),
                fullWorstMesh.positions(),
                fullRest,
                fullWorstMesh.indices(),
                config.thresholds().meshQuality(),
                config.maxWorstTrianglesPerMesh(),
                null);
        assertEquals(refQuality.flippedTriangles(), worstPose.flippedTriangles());
        assertEquals(refQuality.degenerateTriangles(), worstPose.degenerateTriangles());
        assertEquals(refQuality.maxEdgeStretch(), worstPose.maxEdgeStretch(), 0.0);
        assertEquals(refQuality.maxStrain(), worstPose.maxStrain(), 0.0);
        assertEquals(refQuality.minAngleDegrees(), worstPose.minAngleDegrees(), 0.0);
        assertEquals(refQuality.maxAspectRatio(), worstPose.maxAspectRatio(), 0.0);
    }

    // ---- 3. Reproducible performance benchmark & scaling regression test ----

    @Test
    void prunedGeometryPipelineAchievesOrderOfMagnitudeSpeedupAndScalesWithDependencies() {
        final int samples = 1024;
        final var snapshotSmall = buildLargeBenchmarkSnapshot(300, 128);
        final var snapshotLarge = buildLargeBenchmarkSnapshot(1000, 128);
        final Set<String> target5 = Set.of("mesh-0", "mesh-1", "mesh-2", "mesh-3", "mesh-4");

        // Warmup JVM JIT on both paths
        final var warmFull = McpSoftwarePoseEvaluator.compile(snapshotSmall);
        final var warmGeo = McpSoftwarePoseEvaluator.compileGeometry(snapshotSmall, target5);
        for (int i = 0; i < 64; i++) {
            final float u = -1.0f + 2.0f * (i / 63.0f);
            McpSoftwarePoseEvaluator.evaluatePose(warmFull, Map.of("X", u));
            McpSoftwarePoseEvaluator.evaluateGeometry(warmGeo, Map.of("X", u));
        }

        // Benchmark D_all = 1000, D_target = 5, 1024 samples: full vs pruned
        final long fullStart = System.nanoTime();
        final var fullCompiled = McpSoftwarePoseEvaluator.compile(snapshotLarge);
        double fullChecksum = 0.0;
        for (int i = 0; i < samples; i++) {
            final float u = -1.0f + 2.0f * (i / (float) (samples - 1));
            final var meshes = McpSoftwarePoseEvaluator.evaluatePose(fullCompiled, Map.of("X", u));
            for (var m : meshes) {
                if (target5.contains(m.id())) {
                    fullChecksum += m.positions()[0];
                }
            }
        }
        final long fullNanos = System.nanoTime() - fullStart;

        final long prunedStart = System.nanoTime();
        final var geoCompiled = McpSoftwarePoseEvaluator.compileGeometry(snapshotLarge, target5);
        double prunedChecksum = 0.0;
        for (int i = 0; i < samples; i++) {
            final float u = -1.0f + 2.0f * (i / (float) (samples - 1));
            final var meshes = McpSoftwarePoseEvaluator.evaluateGeometry(geoCompiled, Map.of("X", u));
            for (var m : meshes) {
                if (target5.contains(m.id())) {
                    prunedChecksum += m.positions()[0];
                }
            }
        }
        final long prunedNanos = System.nanoTime() - prunedStart;

        assertEquals(fullChecksum, prunedChecksum, 1e-6, "Full and pruned checksums must match");

        final double fullMs = fullNanos / 1_000_000.0;
        final double prunedMs = prunedNanos / 1_000_000.0;
        final double speedup = fullMs / Math.max(0.001, prunedMs);

        // Verify end-to-end McpIntervalScanEngine.scan completes well under DEFAULT_TIME_BUDGET_MS = 5000
        final var scanSource = new McpIntervalScanEngine.ParameterPathSource(
                List.of("X"), Map.of("X", -1f), Map.of("X", 1f), Map.of(), true);
        final var scanConfig = new McpIntervalScanEngine.ScanConfig(
                scanSource,
                target5,
                Set.of(),
                Set.of(),
                List.of(),
                McpIntervalScanEngine.ScanThresholds.defaults(),
                64,
                samples,
                1.0e-4,
                McpIntervalScanEngine.DEFAULT_TIME_BUDGET_MS,
                5,
                8);
        final long scanStart = System.nanoTime();
        final var scanReport = McpIntervalScanEngine.scan(snapshotLarge, scanConfig, () -> false, System::nanoTime);
        final double scanMs = (System.nanoTime() - scanStart) / 1_000_000.0;

        assertNotEquals(
                McpIntervalScanEngine.StopReason.TIME_BUDGET_EXCEEDED,
                scanReport.stopReason(),
                "Pruned local scan must not exhaust 5,000ms budget");
        assertTrue(
                speedup >= 10.0,
                String.format(
                        "Expected >= 10x speedup for D_all=1000, D_target=5 over 1024 samples, got %.2fx (full=%.2fms, pruned=%.2fms)",
                        speedup, fullMs, prunedMs));
        assertTrue(
                prunedMs < 500.0 && scanMs < 1000.0,
                String.format(
                        "Expected pruned eval (%.2fms) and scan (%.2fms) to be well below 5,000ms budget",
                        prunedMs, scanMs));
    }

    // ---- Fixture builders ----

    private static McpSoftwarePoseEvaluator.ModelPoseSnapshot buildComplexEquivalenceSnapshot() {
        final var paramX = param("X", "guid-x", 0, -1f, 1f, 0f);
        final var paramBs = param("BS", "guid-bs", 1, 0f, 1f, 0f);

        // Parent RotationDeformer with ordinary keyframes + RotationMorphSnapshot BlendShape
        final var rotAxis =
                new RotationAuthoringSnapshot.Axis("guid-x", new ParameterId("X"), -1f, 0f, 1f, List.of(-1f, 1f));
        final var rotSnap = new RotationAuthoringSnapshot(
                new DeformerId("rot-parent"),
                "src-rot-parent",
                0f,
                List.of(rotAxis),
                List.of(
                        new RotationAuthoringSnapshot.Cell(
                                "r0", List.of(new RotationAuthoringSnapshot.Coordinate("guid-x", -1f))),
                        new RotationAuthoringSnapshot.Cell(
                                "r1", List.of(new RotationAuthoringSnapshot.Coordinate("guid-x", 1f)))),
                List.of(
                        new RotationAuthoringSnapshot.Form(
                                "r0", new RotationDeformerForm(-15f, 400f, 400f, 1.0f, false, false), Optional.of(1f)),
                        new RotationAuthoringSnapshot.Form(
                                "r1", new RotationDeformerForm(25f, 500f, 450f, 1.1f, false, false), Optional.of(1f))));
        final var rotMorph = new RotationMorphSnapshot(
                new DeformerId("rot-parent"),
                "src-rot-parent",
                new RotationMorphSnapshot.Form("rm-base", new RotationDeformerForm(0f, 0f, 0f, 1.0f, false, false), 1f),
                List.of(new RotationMorphSnapshot.Key(
                        "guid-bs",
                        1f,
                        new RotationMorphSnapshot.Form(
                                "rm-1", new RotationDeformerForm(12f, 20f, -15f, 1.15f, false, false), 1f))));
        final var rotParent = new McpSoftwarePoseEvaluator.DeformerNode(
                "rot-parent",
                "rot-parent",
                null,
                "part-1",
                true,
                1f,
                null,
                null,
                null,
                null,
                rotSnap,
                rotMorph,
                0f,
                new RotationDeformerForm(0f, 0f, 0f, 1f, false, false),
                Map.of());

        // Child WarpDeformer with ELLIPSE interpolation + WarpMorphSnapshot BlendShape
        final var ellipse = new ParameterInterpolation(ParameterInterpolation.Method.ELLIPSE, 0, 1.0f);
        final var warpAxis =
                new WarpAuthoringSnapshot.Axis("guid-x", new ParameterId("X"), -1f, 0f, 1f, List.of(-1f, 0f, 1f));
        final var warpSnap = new WarpAuthoringSnapshot(
                new DeformerId("warp-child"),
                "src-warp-child",
                1,
                1,
                false,
                List.of(warpAxis),
                List.of(
                        new WarpAuthoringSnapshot.Cell(
                                "w0", List.of(new WarpAuthoringSnapshot.Coordinate("guid-x", -1f))),
                        new WarpAuthoringSnapshot.Cell(
                                "w1", List.of(new WarpAuthoringSnapshot.Coordinate("guid-x", 0f))),
                        new WarpAuthoringSnapshot.Cell(
                                "w2", List.of(new WarpAuthoringSnapshot.Coordinate("guid-x", 1f)))),
                List.of(
                        new WarpAuthoringSnapshot.Form("w0", grid2x2(-100f, -100f, 100f, 100f), Optional.of(1f)),
                        new WarpAuthoringSnapshot.Form("w1", grid2x2(-90f, -110f, 120f, 110f), Optional.of(1f)),
                        new WarpAuthoringSnapshot.Form("w2", grid2x2(-80f, -90f, 140f, 130f), Optional.of(1f))));
        final var warpMorph = new WarpMorphSnapshot(
                new DeformerId("warp-child"),
                "src-warp-child",
                new WarpMorphSnapshot.Form("wm-base", grid2x2(0f, 0f, 100f, 100f), 1f),
                List.of(new WarpMorphSnapshot.Key(
                        "guid-bs", 1f, new WarpMorphSnapshot.Form("wm-1", grid2x2(15f, -10f, 125f, 115f), 1f))));
        final var warpChild = new McpSoftwarePoseEvaluator.DeformerNode(
                "warp-child",
                "warp-child",
                "rot-parent",
                "part-1",
                true,
                1f,
                null,
                null,
                warpSnap,
                warpMorph,
                null,
                null,
                0f,
                null,
                Map.of("X", ellipse));

        final var warpUnrelated = staticRotationDeformer("warp-unrelated", null, 30f, 900f, 900f);

        // Target mesh inside warp-child with ELLIPSE keyframes AND ArtMesh BlendShape morph key
        final var targetMorphForm = new ArtMeshAuthoringSnapshot.Form(
                "f-morph",
                List.of(
                        new Point2(0.05f, 0.02f),
                        new Point2(0.08f, -0.03f),
                        new Point2(-0.04f, 0.06f),
                        new Point2(0.01f, -0.02f)),
                500,
                Optional.of(1f));
        final var targetMesh = animatedQuadDrawable(
                "mesh-target",
                "warp-child",
                0,
                List.of(-1f, 0f, 1f),
                List.of(quad(0.1f, 0.1f, 0.5f, 0.5f), quad(0.2f, 0.15f, 0.65f, 0.6f), quad(0.3f, 0.2f, 0.85f, 0.85f)),
                Map.of("X", ellipse),
                List.of(new MorphSpec("guid-bs", 1f, targetMorphForm)));

        // Glued neighbors forming a 2-hop chain: mesh-target <-> mesh-glued-1 <-> mesh-glued-2
        final var glued1 = simpleQuadDrawable("mesh-glued-1", "rot-parent", "part-1", 1, true, -50f, -50f, 50f, 50f);
        final var glued2 = simpleQuadDrawable("mesh-glued-2", null, "part-1", 2, true, 300f, 300f, 450f, 450f);
        // Tracked non-target mesh
        final var trackedMesh = animatedQuadDrawable(
                "mesh-tracked",
                "rot-parent",
                3,
                List.of(-1f, 0f, 1f),
                List.of(quad(0f, 0f, 40f, 40f), quad(40f, 80f, 80f, 120f), quad(80f, 0f, 120f, 40f)),
                Map.of(),
                List.of());
        // Unrelated mesh
        final var unrelatedMesh =
                simpleQuadDrawable("mesh-unrelated", "warp-unrelated", "part-1", 4, true, 0f, 0f, 50f, 50f);

        // Parameter-driven Glue 1 + static Glue 2
        final var glueAxis =
                new GlueAuthoringSnapshot.Axis("guid-x", new ParameterId("X"), -1f, 0f, 1f, List.of(-1f, 1f));
        final var glueBindings1 =
                List.of(new GlueVertexBinding(0, 0, 0.4f, 0.6f), new GlueVertexBinding(1, 1, 0.7f, 0.3f));
        final var glueSnap1 = new GlueAuthoringSnapshot(
                new GlueId("glue-1"),
                "src-glue-1",
                "guid-mesh-target",
                "guid-mesh-glued-1",
                List.of(0L, 0L, 1L, 1L),
                List.of(0.4f, 0.6f, 0.7f, 0.3f),
                List.of(glueAxis),
                List.of(
                        new GlueAuthoringSnapshot.Cell(
                                "g0", List.of(new GlueAuthoringSnapshot.Coordinate("guid-x", -1f))),
                        new GlueAuthoringSnapshot.Cell(
                                "g1", List.of(new GlueAuthoringSnapshot.Coordinate("guid-x", 1f)))),
                List.of(new GlueAuthoringSnapshot.Form("g0", 0.25f), new GlueAuthoringSnapshot.Form("g1", 0.95f)));
        final var glue1 = new McpSoftwarePoseEvaluator.GlueNode(
                "glue-1", "mesh-target", "mesh-glued-1", 0.5f, glueBindings1, glueSnap1, Map.of());
        final var glue2 = staticGlue(
                "glue-2", "mesh-glued-1", "mesh-glued-2", 0.7f, List.of(new GlueVertexBinding(0, 2, 0.5f, 0.5f)));

        final var deformers = new LinkedHashMap<String, McpSoftwarePoseEvaluator.DeformerNode>();
        deformers.put(rotParent.id(), rotParent);
        deformers.put(warpChild.id(), warpChild);
        deformers.put(warpUnrelated.id(), warpUnrelated);

        return buildSnapshot(
                Map.of("X", paramX, "BS", paramBs),
                Map.of("part-1", simplePart("part-1", null)),
                deformers,
                List.of(targetMesh, glued1, glued2, trackedMesh, unrelatedMesh),
                List.of(simpleArtPath("artpath-1")),
                List.of(glue1, glue2),
                List.of(simpleAlias("alias-1", "mesh-target")));
    }

    private static McpSoftwarePoseEvaluator.ModelPoseSnapshot buildLargeBenchmarkSnapshot(
            final int totalMeshes, final int verticesPerMesh) {
        final var paramX = param("X", "guid-x", 0, -1f, 1f, 0f);
        final var parts = new LinkedHashMap<String, McpSoftwarePoseEvaluator.PartNode>();
        final var deformers = new LinkedHashMap<String, McpSoftwarePoseEvaluator.DeformerNode>();
        final var drawables = new ArrayList<McpSoftwarePoseEvaluator.DrawableNode>(totalMeshes);
        final var artPaths = new ArrayList<McpSoftwarePoseEvaluator.ArtPathNode>(20);

        final int groupCount = Math.max(1, totalMeshes / 10);
        for (int g = 0; g < groupCount; g++) {
            final String partId = "part-" + g;
            parts.put(partId, simplePart(partId, null));
            final String defId = "def-" + g;
            final var axis =
                    new RotationAuthoringSnapshot.Axis("guid-x", new ParameterId("X"), -1f, 0f, 1f, List.of(-1f, 1f));
            final var rotSnap = new RotationAuthoringSnapshot(
                    new DeformerId(defId),
                    "src-" + defId,
                    0f,
                    List.of(axis),
                    List.of(
                            new RotationAuthoringSnapshot.Cell(
                                    "r0", List.of(new RotationAuthoringSnapshot.Coordinate("guid-x", -1f))),
                            new RotationAuthoringSnapshot.Cell(
                                    "r1", List.of(new RotationAuthoringSnapshot.Coordinate("guid-x", 1f)))),
                    List.of(
                            new RotationAuthoringSnapshot.Form(
                                    "r0", new RotationDeformerForm(-10f, 50f, 50f, 1f, false, false), Optional.of(1f)),
                            new RotationAuthoringSnapshot.Form(
                                    "r1", new RotationDeformerForm(10f, 60f, 50f, 1f, false, false), Optional.of(1f))));
            deformers.put(
                    defId,
                    new McpSoftwarePoseEvaluator.DeformerNode(
                            defId,
                            defId,
                            null,
                            partId,
                            true,
                            1f,
                            null,
                            null,
                            null,
                            null,
                            rotSnap,
                            null,
                            0f,
                            new RotationDeformerForm(0f, 0f, 0f, 1f, false, false),
                            Map.of()));
        }

        // Build a reusable grid topology with `verticesPerMesh` vertices (e.g. 16x8 = 128)
        final int cols = 16;
        final int rows = Math.max(2, verticesPerMesh / cols);
        final int vCount = cols * rows;
        final List<Point2> formLeft = new ArrayList<>(vCount);
        final List<Point2> formRight = new ArrayList<>(vCount);
        final List<Point2> uvList = new ArrayList<>(vCount);
        final float[] baseline = new float[vCount * 2];
        final float[] uvs = new float[vCount * 2];
        for (int r = 0; r < rows; r++) {
            for (int c = 0; c < cols; c++) {
                final int idx = r * cols + c;
                final float x = c * 10f;
                final float y = r * 10f;
                formLeft.add(new Point2(x, y));
                formRight.add(new Point2(x + 15f, y + 5f));
                uvList.add(new Point2((float) c / (cols - 1), (float) r / (rows - 1)));
                baseline[idx * 2] = x;
                baseline[idx * 2 + 1] = y;
                uvs[idx * 2] = (float) c / (cols - 1);
                uvs[idx * 2 + 1] = (float) r / (rows - 1);
            }
        }
        final List<Integer> idxList = new ArrayList<>((rows - 1) * (cols - 1) * 6);
        for (int r = 0; r < rows - 1; r++) {
            for (int c = 0; c < cols - 1; c++) {
                final int i00 = r * cols + c;
                final int i10 = i00 + 1;
                final int i01 = i00 + cols;
                final int i11 = i01 + 1;
                idxList.add(i00);
                idxList.add(i10);
                idxList.add(i11);
                idxList.add(i00);
                idxList.add(i11);
                idxList.add(i01);
            }
        }
        final int[] indices = idxList.stream().mapToInt(Integer::intValue).toArray();
        final var sourceGeo = new ArtMeshGeometry(formLeft, uvList, idxList);
        final var axis =
                new ArtMeshAuthoringSnapshot.Axis("guid-x", new ParameterId("X"), -1f, 0f, 1f, List.of(-1f, 1f));
        final var cells = List.of(
                new ArtMeshAuthoringSnapshot.Cell(
                        "f0", List.of(new ArtMeshAuthoringSnapshot.Coordinate("guid-x", -1f))),
                new ArtMeshAuthoringSnapshot.Cell(
                        "f1", List.of(new ArtMeshAuthoringSnapshot.Coordinate("guid-x", 1f))));
        final var forms = List.of(
                new ArtMeshAuthoringSnapshot.Form("f0", formLeft, 500, Optional.of(1f)),
                new ArtMeshAuthoringSnapshot.Form("f1", formRight, 500, Optional.of(1f)));

        for (int m = 0; m < totalMeshes; m++) {
            final String meshId = "mesh-" + m;
            final int g = m % groupCount;
            final var auth = new ArtMeshAuthoringSnapshot(
                    new ArtMeshId(meshId), "src-" + meshId, sourceGeo, List.of(axis), cells, forms, List.of());
            drawables.add(new McpSoftwarePoseEvaluator.DrawableNode(
                    meshId,
                    "guid-" + meshId,
                    meshId,
                    "def-" + g,
                    "part-" + g,
                    m,
                    500,
                    1f,
                    true,
                    BlendMode.NORMAL,
                    null,
                    null,
                    List.of(),
                    false,
                    null,
                    uvs,
                    indices,
                    baseline,
                    auth,
                    Map.of()));
        }

        for (int p = 0; p < 20; p++) {
            artPaths.add(simpleArtPath("artpath-" + p));
        }

        return buildSnapshot(Map.of("X", paramX), parts, deformers, drawables, artPaths, List.of(), List.of());
    }

    private record MorphSpec(String paramGuid, float keyValue, ArtMeshAuthoringSnapshot.Form form) {}

    private static McpSoftwarePoseEvaluator.ParameterSpec param(
            final String id, final String guid, final int ordinal, final float min, final float max, final float def) {
        return new McpSoftwarePoseEvaluator.ParameterSpec(
                ordinal, id, guid, min, max, def, def, false, List.of(), false, new float[] {min, def, max});
    }

    private static McpSoftwarePoseEvaluator.PartNode simplePart(final String id, final String parentPartId) {
        return new McpSoftwarePoseEvaluator.PartNode(
                id,
                id,
                parentPartId,
                true,
                1.0f,
                new Color(1f, 1f, 1f, 1f),
                new Color(0f, 0f, 0f, 1f),
                List.of(),
                false,
                null,
                Map.of());
    }

    private static McpSoftwarePoseEvaluator.DeformerNode staticRotationDeformer(
            final String id, final String parentDeformerId, final float angle, final float ox, final float oy) {
        return new McpSoftwarePoseEvaluator.DeformerNode(
                id,
                id,
                parentDeformerId,
                null,
                true,
                1.0f,
                null,
                null,
                null,
                null,
                null,
                null,
                angle,
                new RotationDeformerForm(angle, ox, oy, 1.0f, false, false),
                Map.of());
    }

    private static McpSoftwarePoseEvaluator.DrawableNode simpleQuadDrawable(
            final String id,
            final String parentDeformerId,
            final String parentPartId,
            final int stableOrder,
            final boolean visible,
            final float x0,
            final float y0,
            final float x1,
            final float y1) {
        final float[] pos = {x0, y0, x1, y0, x1, y1, x0, y1};
        final float[] uvs = {0f, 0f, 1f, 0f, 1f, 1f, 0f, 1f};
        final int[] indices = {0, 1, 2, 0, 2, 3};
        return new McpSoftwarePoseEvaluator.DrawableNode(
                id,
                "guid-" + id,
                id,
                parentDeformerId,
                parentPartId,
                stableOrder,
                500,
                1.0f,
                visible,
                BlendMode.NORMAL,
                null,
                null,
                List.of(),
                false,
                null,
                uvs,
                indices,
                pos,
                null,
                Map.of());
    }

    private static McpSoftwarePoseEvaluator.DrawableNode animatedQuadDrawable(
            final String id,
            final String parentDeformerId,
            final int stableOrder,
            final List<Float> keyValues,
            final List<List<Point2>> keyQuads,
            final Map<String, ParameterInterpolation> interpolations,
            final List<MorphSpec> morphs) {
        final float min = keyValues.get(0);
        final float max = keyValues.get(keyValues.size() - 1);
        final var axis = new ArtMeshAuthoringSnapshot.Axis("guid-x", new ParameterId("X"), min, 0f, max, keyValues);
        final List<ArtMeshAuthoringSnapshot.Form> forms = new ArrayList<>();
        final List<ArtMeshAuthoringSnapshot.Cell> cells = new ArrayList<>();
        for (int i = 0; i < keyValues.size(); i++) {
            final String formGuid = id + "-f-" + i;
            forms.add(new ArtMeshAuthoringSnapshot.Form(formGuid, keyQuads.get(i), 500, Optional.of(1f)));
            cells.add(new ArtMeshAuthoringSnapshot.Cell(
                    formGuid, List.of(new ArtMeshAuthoringSnapshot.Coordinate("guid-x", keyValues.get(i)))));
        }
        final List<ArtMeshAuthoringSnapshot.MorphKey> morphKeys = new ArrayList<>();
        for (MorphSpec ms : morphs) {
            forms.add(ms.form());
            morphKeys.add(new ArtMeshAuthoringSnapshot.MorphKey(
                    ms.paramGuid(), ms.form().formGuid(), Optional.of(ms.keyValue())));
        }
        final List<Point2> restQuad = keyQuads.get(0);
        final float[] restPos = new float[restQuad.size() * 2];
        for (int i = 0; i < restQuad.size(); i++) {
            restPos[i * 2] = restQuad.get(i).x();
            restPos[i * 2 + 1] = restQuad.get(i).y();
        }
        final float[] uvs = {0f, 0f, 1f, 0f, 1f, 1f, 0f, 1f};
        final int[] indices = {0, 1, 2, 0, 2, 3};
        final var sourceGeo = new ArtMeshGeometry(
                restQuad,
                List.of(new Point2(0f, 0f), new Point2(1f, 0f), new Point2(1f, 1f), new Point2(0f, 1f)),
                List.of(0, 1, 2, 0, 2, 3));
        final var auth = new ArtMeshAuthoringSnapshot(
                new ArtMeshId(id), "src-" + id, sourceGeo, List.of(axis), cells, forms, morphKeys);
        return new McpSoftwarePoseEvaluator.DrawableNode(
                id,
                "guid-" + id,
                id,
                parentDeformerId,
                "part-1",
                stableOrder,
                500,
                1.0f,
                true,
                BlendMode.NORMAL,
                null,
                null,
                List.of(),
                false,
                null,
                uvs,
                indices,
                restPos,
                auth,
                interpolations);
    }

    private static McpSoftwarePoseEvaluator.GlueNode staticGlue(
            final String id,
            final String drawableA,
            final String drawableB,
            final float intensity,
            final List<GlueVertexBinding> bindings) {
        return new McpSoftwarePoseEvaluator.GlueNode(id, drawableA, drawableB, intensity, bindings, null, Map.of());
    }

    private static McpSoftwarePoseEvaluator.ArtPathNode simpleArtPath(final String id) {
        return new McpSoftwarePoseEvaluator.ArtPathNode(
                id,
                id,
                null,
                null,
                0,
                500,
                1f,
                true,
                false,
                "linear",
                List.of(
                        new ArtPathPoint(
                                Optional.empty(), new Point2(0f, 0f), 1f, 1f, new Color(1f, 1f, 1f, 1f), false),
                        new ArtPathPoint(
                                Optional.empty(), new Point2(100f, 100f), 1f, 1f, new Color(1f, 1f, 1f, 1f), false)),
                BlendMode.NORMAL,
                null,
                null,
                List.of(),
                false,
                null,
                Map.of());
    }

    private static McpSoftwarePoseEvaluator.AliasNode simpleAlias(final String id, final String refMeshId) {
        return new McpSoftwarePoseEvaluator.AliasNode(
                id,
                id,
                null,
                0,
                new ModelObjectReference(ModelObjectKind.ART_MESH, refMeshId),
                false,
                true,
                1f,
                500,
                BlendMode.NORMAL,
                null,
                null,
                List.of(),
                false,
                null,
                Map.of());
    }

    private static McpSoftwarePoseEvaluator.ModelPoseSnapshot buildSnapshot(
            final Map<String, McpSoftwarePoseEvaluator.ParameterSpec> paramsById,
            final Map<String, McpSoftwarePoseEvaluator.PartNode> partsById,
            final Map<String, McpSoftwarePoseEvaluator.DeformerNode> deformersById,
            final List<McpSoftwarePoseEvaluator.DrawableNode> drawables,
            final List<McpSoftwarePoseEvaluator.ArtPathNode> artPaths,
            final List<McpSoftwarePoseEvaluator.GlueNode> glues,
            final List<McpSoftwarePoseEvaluator.AliasNode> aliases) {
        final Map<String, String> guidToId = new HashMap<>();
        for (var spec : paramsById.values()) {
            guidToId.put(spec.guid(), spec.id());
        }
        return new McpSoftwarePoseEvaluator.ModelPoseSnapshot(
                Map.of("documentId", "doc", "modelId", "model"),
                List.of(),
                null,
                1000.0,
                1000.0,
                new McpSoftwarePoseEvaluator.ViewportBounds(0.0, 0.0, 1000.0, 1000.0),
                paramsById,
                guidToId,
                partsById,
                deformersById,
                drawables,
                artPaths,
                glues,
                aliases,
                Set.of(),
                List.of());
    }

    private static List<Point2> quad(final float x0, final float y0, final float x1, final float y1) {
        return List.of(new Point2(x0, y0), new Point2(x1, y0), new Point2(x1, y1), new Point2(x0, y1));
    }

    private static List<Point2> grid2x2(final float x0, final float y0, final float x1, final float y1) {
        return List.of(new Point2(x0, y0), new Point2(x1, y0), new Point2(x0, y1), new Point2(x1, y1));
    }

    private static Map<String, float[]> indexRenderMeshes(final List<McpMeshRasterizer.RenderMesh> meshes) {
        final Map<String, float[]> map = new HashMap<>(meshes.size());
        for (var m : meshes) {
            map.put(m.id(), m.positions());
        }
        return map;
    }

    private static Map<String, float[]> indexGeoMeshes(
            final List<McpSoftwarePoseEvaluator.EvaluatedGeometryMesh> meshes) {
        final Map<String, float[]> map = new HashMap<>(meshes.size());
        for (var m : meshes) {
            map.put(m.id(), m.positions());
        }
        return map;
    }
}
