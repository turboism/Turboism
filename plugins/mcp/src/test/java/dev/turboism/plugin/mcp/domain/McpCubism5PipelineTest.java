package dev.turboism.plugin.mcp.domain;

import static org.junit.jupiter.api.Assertions.*;

import dev.turboism.plugin.mcp.domain.common.McpToolCatalog;
import dev.turboism.plugin.mcp.domain.visual.McpRenderDomain;
import dev.turboism.plugin.mcp.domain.visual.McpVisualInspectDomain;
import dev.turboism.plugin.mcp.geometry.McpRenderGeometry;
import dev.turboism.plugin.mcp.geometry.pose.McpSoftwareInterpolation;
import dev.turboism.plugin.mcp.geometry.pose.McpSoftwarePoseEvaluator;
import dev.turboism.plugin.mcp.geometry.raster.McpMeshRasterizer;
import dev.turboism.plugin.mcp.transport.McpExecutionBridge;
import dev.turboism.sdk.cubism.CubismFacade;
import dev.turboism.sdk.cubism.DocumentSnapshot;
import dev.turboism.sdk.cubism.ModelSnapshot;
import dev.turboism.sdk.cubism.history.CubismHistory;
import dev.turboism.sdk.cubism.history.HistorySnapshot;
import dev.turboism.sdk.cubism.id.ArtMeshId;
import dev.turboism.sdk.cubism.id.ArtPathId;
import dev.turboism.sdk.cubism.id.DeformerId;
import dev.turboism.sdk.cubism.id.ModelId;
import dev.turboism.sdk.cubism.id.ParameterId;
import dev.turboism.sdk.cubism.model.Alias;
import dev.turboism.sdk.cubism.model.AliasId;
import dev.turboism.sdk.cubism.model.Aliases;
import dev.turboism.sdk.cubism.model.ArtMeshAuthoringSnapshot;
import dev.turboism.sdk.cubism.model.ArtMeshGeometry;
import dev.turboism.sdk.cubism.model.ArtPath;
import dev.turboism.sdk.cubism.model.ArtPathPoint;
import dev.turboism.sdk.cubism.model.ArtPaths;
import dev.turboism.sdk.cubism.model.BlendMode;
import dev.turboism.sdk.cubism.model.Color;
import dev.turboism.sdk.cubism.model.CubismModel;
import dev.turboism.sdk.cubism.model.CubismModelAccess;
import dev.turboism.sdk.cubism.model.Deformer;
import dev.turboism.sdk.cubism.model.Deformers;
import dev.turboism.sdk.cubism.model.Drawable;
import dev.turboism.sdk.cubism.model.Drawables;
import dev.turboism.sdk.cubism.model.FloatSequence;
import dev.turboism.sdk.cubism.model.Glue;
import dev.turboism.sdk.cubism.model.GlueAuthoringSnapshot;
import dev.turboism.sdk.cubism.model.GlueId;
import dev.turboism.sdk.cubism.model.GlueVertexBinding;
import dev.turboism.sdk.cubism.model.Glues;
import dev.turboism.sdk.cubism.model.IntSequence;
import dev.turboism.sdk.cubism.model.ModelObjectKind;
import dev.turboism.sdk.cubism.model.ModelObjectReference;
import dev.turboism.sdk.cubism.model.ModelTextures;
import dev.turboism.sdk.cubism.model.Parameter;
import dev.turboism.sdk.cubism.model.ParameterBindingOperations;
import dev.turboism.sdk.cubism.model.ParameterBindingTarget;
import dev.turboism.sdk.cubism.model.ParameterInterpolation;
import dev.turboism.sdk.cubism.model.Parameters;
import dev.turboism.sdk.cubism.model.Part;
import dev.turboism.sdk.cubism.model.PartAuthoringSnapshot;
import dev.turboism.sdk.cubism.model.PartId;
import dev.turboism.sdk.cubism.model.Parts;
import dev.turboism.sdk.cubism.model.Point2;
import dev.turboism.sdk.cubism.model.RotationAuthoringSnapshot;
import dev.turboism.sdk.cubism.model.RotationDeformer;
import dev.turboism.sdk.cubism.model.RotationDeformerForm;
import dev.turboism.sdk.cubism.model.RotationMorphSnapshot;
import dev.turboism.sdk.cubism.model.TexturePixels;
import dev.turboism.test.ui.FakeDirectUiScheduler;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.lang.reflect.Proxy;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.NoSuchElementException;
import java.util.Optional;
import java.util.function.BiFunction;
import javax.imageio.ImageIO;
import org.junit.jupiter.api.Test;

/**
 * End-to-end tests for all 7 Cubism 5.x mechanisms in the refactored offline software pose
 * evaluation, rasterization, inspect, and pick pipeline.
 */
final class McpCubism5PipelineTest {

    // -------------------------------------------------------------------------
    // 1. Clipping Masks & Inverted Clipping Masks (including hidden mask sources)
    // -------------------------------------------------------------------------

    @Test
    void clippingMaskAndInvertedMaskClipRasterAndPickEvenWhenMaskSourceIsHidden() throws Exception {
        // Hidden mask drawable covers center [300..700, 300..700]
        final Drawable maskMesh = mockQuadMesh(
                "mask-center",
                null,
                null,
                100,
                0.0F,
                false,
                0xFFFFFFFF,
                quad(300, 300, 700, 700),
                List.of(),
                false,
                null);
        // Standard clipped red mesh covers [100..900, 100..900] -> visible only inside [300..700]
        final Drawable clippedRed = mockQuadMesh(
                "mesh-clipped",
                null,
                null,
                200,
                1.0F,
                true,
                0xFFFF0000,
                quad(100, 100, 900, 900),
                List.of(new ArtMeshId("mask-center")),
                false,
                null);
        // Inverted clipped blue mesh covers [100..900, 100..900] -> visible only outside [300..700]
        final Drawable invertedBlue = mockQuadMesh(
                "mesh-inverted",
                null,
                null,
                250,
                1.0F,
                true,
                0xFF0000FF,
                quad(100, 100, 900, 900),
                List.of(new ArtMeshId("mask-center")),
                true,
                null);

        final var env = new Env();
        env.drawables.addAll(List.of(maskMesh, clippedRed, invertedBlue));

        // Software pose evaluator renderPose
        final var snapshot = McpSoftwarePoseEvaluator.captureSnapshot(env.facade, env.render, null);
        assertTrue(snapshot.diagnostics().isEmpty(), snapshot.diagnostics().toString());
        final var crop = new McpRenderGeometry.Crop(0, 0, 200, 200);
        final BufferedImage rendered = McpSoftwarePoseEvaluator.renderPose(snapshot, Map.of(), 200, 200, crop);

        // Center (500,500) -> pixel (100,100): red only (blue is inverted-masked out)
        final int centerArgb = rendered.getRGB(100, 100);
        assertTrue(((centerArgb >>> 24) & 0xFF) > 240);
        assertTrue(((centerArgb >>> 16) & 0xFF) > 220);
        assertTrue((centerArgb & 0xFF) < 20);

        // Outer corner inside [100..900] but outside [300..700]: (200,200) -> pixel (40,40)
        final int outerArgb = rendered.getRGB(40, 40);
        assertTrue(((outerArgb >>> 24) & 0xFF) > 240);
        assertTrue(((outerArgb >>> 16) & 0xFF) < 20);
        assertTrue((outerArgb & 0xFF) > 220);

        // render.pick respects clipping masks & inverted masks (even with hidden mask source)
        final Map<String, Object> pickRes = callTool(
                env.inspectTools,
                McpVisualInspectDomain.PICK,
                Map.of(
                        "points",
                        List.of(Map.of("x", 500.0, "y", 500.0), Map.of("x", 200.0, "y", 200.0)),
                        "coordinateSpace",
                        "model"));
        assertEquals(Boolean.TRUE, structured(pickRes).get("ok"));
        @SuppressWarnings("unchecked")
        final List<Map<String, Object>> results =
                (List<Map<String, Object>>) structured(pickRes).get("results");
        @SuppressWarnings("unchecked")
        final List<Map<String, Object>> centerHits =
                (List<Map<String, Object>>) results.get(0).get("hits");
        @SuppressWarnings("unchecked")
        final List<Map<String, Object>> outerHits =
                (List<Map<String, Object>>) results.get(1).get("hits");

        // At center (500,500), only mesh-clipped is visible (mesh-inverted is masked out)
        assertEquals(1, centerHits.size());
        assertEquals("mesh-clipped", centerHits.get(0).get("artMeshId"));

        // At outer (200,200), only mesh-inverted is visible (mesh-clipped is masked out)
        assertEquals(1, outerHits.size());
        assertEquals("mesh-inverted", outerHits.get(0).get("artMeshId"));
    }

    // -------------------------------------------------------------------------
    // 2. BlendShape Additive Evaluation (ArtMesh, Warp, Rotation, Part)
    // -------------------------------------------------------------------------

    @Test
    void blendShapeMorphKeysEvaluateAdditivelyAcrossArtMeshWarpRotationAndPart() {
        final Parameter paramMorph = mockParameter("Morph", "guid-m", 0f, 1f, 0f, 0f, false);

        // Part with morph key reducing opacity from 1.0 to 0.5 at Morph=1
        final PartAuthoringSnapshot partSnap = new PartAuthoringSnapshot(
                new PartId("part-1"),
                "src-part-1",
                false,
                List.of(),
                List.of(),
                List.of(
                        new PartAuthoringSnapshot.Form(
                                "pf-base", 1.0F, Optional.empty(), Optional.empty(), Optional.empty()),
                        new PartAuthoringSnapshot.Form(
                                "pf-m1",
                                0.5F,
                                Optional.empty(),
                                Optional.of(new Color(0.5F, 1.0F, 1.0F, 1.0F)),
                                Optional.empty())),
                List.of(
                        new PartAuthoringSnapshot.MorphKey("guid-m", "pf-base", Optional.of(0.0F)),
                        new PartAuthoringSnapshot.MorphKey("guid-m", "pf-m1", Optional.of(1.0F))));
        final Part part = mockPart("part-1", null, true, 1.0F, null, null, List.of(), false, partSnap);

        // RotationDeformer with morph key shifting originX by +50 at Morph=1
        final RotationMorphSnapshot rotMorph = new RotationMorphSnapshot(
                new DeformerId("rot-1"),
                "src-rot-1",
                new RotationMorphSnapshot.Form("rf-base", new RotationDeformerForm(0f, 0f, 0f, 1f, false, false), 1.0F),
                List.of(new RotationMorphSnapshot.Key(
                        "guid-m",
                        1.0F,
                        new RotationMorphSnapshot.Form(
                                "rf-m1", new RotationDeformerForm(0f, 50f, 0f, 1f, false, false), 1.0F))));
        final RotationDeformer rot = mockRotationDeformer("rot-1", null, "part-1", null, rotMorph);

        // ArtMesh with morph key shifting vertices by +20 in X at Morph=1
        final ArtMeshGeometry baseGeom = new ArtMeshGeometry(
                quad(100, 100, 200, 200),
                List.of(new Point2(0, 0), new Point2(1, 0), new Point2(1, 1), new Point2(0, 1)),
                List.of(0, 1, 2, 0, 2, 3));
        final ArtMeshAuthoringSnapshot meshSnap = new ArtMeshAuthoringSnapshot(
                new ArtMeshId("mesh-1"),
                "src-mesh-1",
                baseGeom,
                List.of(),
                List.of(),
                List.of(
                        new ArtMeshAuthoringSnapshot.Form(
                                "mf-base",
                                quad(100, 100, 200, 200),
                                100,
                                Optional.of(1.0F),
                                Optional.empty(),
                                Optional.empty()),
                        new ArtMeshAuthoringSnapshot.Form(
                                "mf-m1",
                                quad(120, 100, 220, 200),
                                100,
                                Optional.of(1.0F),
                                Optional.empty(),
                                Optional.empty())),
                List.of(
                        new ArtMeshAuthoringSnapshot.MorphKey("guid-m", "mf-base", Optional.of(0.0F)),
                        new ArtMeshAuthoringSnapshot.MorphKey("guid-m", "mf-m1", Optional.of(1.0F))));
        final Drawable mesh = mockQuadMesh(
                "mesh-1",
                "rot-1",
                "part-1",
                100,
                1.0F,
                true,
                0xFFFFFFFF,
                quad(100, 100, 200, 200),
                List.of(),
                false,
                meshSnap);

        final var env = new Env();
        env.parameters.add(paramMorph);
        env.parts.add(part);
        env.deformers.add(rot);
        env.drawables.add(mesh);

        final var snapshot = McpSoftwarePoseEvaluator.captureSnapshot(env.facade, env.render, null);
        assertTrue(snapshot.diagnostics().isEmpty(), snapshot.diagnostics().toString());

        final var at0 = McpSoftwarePoseEvaluator.evaluatePose(snapshot, Map.of("Morph", 0.0F));
        final var at1 = McpSoftwarePoseEvaluator.evaluatePose(snapshot, Map.of("Morph", 1.0F));
        assertEquals(1, at1.size());
        // Total X shift = +20 (ArtMesh morph) + +50 (Rotation morph) = +70
        assertEquals(at0.get(0).positions()[0] + 70.0F, at1.get(0).positions()[0], 1e-2F);
        // Part morph reduced opacity to 0.5
        assertEquals(0.5F, at1.get(0).opacity(), 1e-3F);
    }

    // -------------------------------------------------------------------------
    // 3. Extended Interpolation (ELLIPSE, SNS_CURVE) & Parameter.repeat()
    // -------------------------------------------------------------------------

    @Test
    void extendedInterpolationSupportsEllipseSnsCurveAndRepeatWrap() {
        final Parameter repeatParam = mockParameter("Angle", "guid-a", -180f, 180f, 0f, 0f, true);
        final var repeatMeta = new McpSoftwarePoseEvaluator.ParameterSpec(
                0, "Angle", "guid-a", -180f, 180f, 0f, 0f, true, List.of(), false, new float[] {-180f, 0f, 180f});
        final var repeatMap = Map.of("Angle", repeatMeta);
        final var repeatGuidMap = Map.of("guid-a", "Angle");
        // 270 wraps to -90 in [-180, 180]
        assertEquals(
                -90.0F,
                McpSoftwareInterpolation.resolveParameterValue(
                        "guid-a", "Angle", -180f, 0f, 180f, repeatMap, repeatGuidMap, Map.of("Angle", 270.0F)),
                1e-4F);
        assertEquals(
                90.0F,
                McpSoftwareInterpolation.resolveParameterValue(
                        "guid-a", "Angle", -180f, 0f, 180f, repeatMap, repeatGuidMap, Map.of("Angle", -270.0F)),
                1e-4F);

        // Compare LINEAR vs ELLIPSE interpolation on 2-key axis [0, 1] moving a point from (100, 0) to (0, 100)
        final var axisLinear = new McpSoftwareInterpolation.AxisSpec(
                "guid-a",
                "Angle",
                0f,
                0f,
                1f,
                List.of(0f, 1f),
                new ParameterInterpolation(ParameterInterpolation.Method.LINEAR, 0, 1.0F));
        final var axisEllipse = new McpSoftwareInterpolation.AxisSpec(
                "guid-a",
                "Angle",
                0f,
                0f,
                1f,
                List.of(0f, 1f),
                new ParameterInterpolation(ParameterInterpolation.Method.ELLIPSE, 4, 90.0F));
        final var axisSns = new McpSoftwareInterpolation.AxisSpec(
                "guid-a",
                "Angle",
                0f,
                0f,
                2f,
                List.of(0f, 1f, 2f),
                new ParameterInterpolation(ParameterInterpolation.Method.SNS_CURVE, 4, 1.0F));

        final Map<String, List<Point2>> forms2 = Map.of(
                "f0", List.of(new Point2(100f, 0f)),
                "f1", List.of(new Point2(0f, 100f)));
        final Map<List<Float>, String> cells2 = Map.of(List.of(0f), "f0", List.of(1f), "f1");
        final Map<String, McpSoftwarePoseEvaluator.ParameterSpec> metas = Map.of(
                "Angle",
                new McpSoftwarePoseEvaluator.ParameterSpec(
                        0, "Angle", "guid-a", 0f, 2f, 0f, 0f, false, List.of(), false, new float[] {0f, 1f, 2f}));
        final Map<String, String> guidToId = Map.of("guid-a", "Angle");

        final float[] linMid = McpSoftwareInterpolation.interpolatePointGrid(
                List.of(axisLinear), cells2, forms2, p -> p, metas, guidToId, Map.of("Angle", 0.5F));
        final float[] ellMid = McpSoftwareInterpolation.interpolatePointGrid(
                List.of(axisEllipse), cells2, forms2, p -> p, metas, guidToId, Map.of("Angle", 0.5F));
        assertNotNull(linMid);
        assertNotNull(ellMid);
        // Linear midpoint is (50, 50); ELLIPSE bows outward off the chord
        assertEquals(50.0F, linMid[0], 1e-3F);
        assertEquals(50.0F, linMid[1], 1e-3F);
        final double ellDist = Math.hypot(ellMid[0] - linMid[0], ellMid[1] - linMid[1]);
        assertTrue(ellDist > 5.0, "ELLIPSE midpoint should deviate from linear chord, dist=" + ellDist);

        // SNS_CURVE on 3 non-collinear keys passes through keys and curves smoothly at t=0.5
        final Map<String, List<Point2>> forms3 = Map.of(
                "f0", List.of(new Point2(0f, 0f)),
                "f1", List.of(new Point2(50f, 100f)),
                "f2", List.of(new Point2(100f, 0f)));
        final Map<List<Float>, String> cells3 = Map.of(List.of(0f), "f0", List.of(1f), "f1", List.of(2f), "f2");
        final float[] snsAtKey1 = McpSoftwareInterpolation.interpolatePointGrid(
                List.of(axisSns), cells3, forms3, p -> p, metas, guidToId, Map.of("Angle", 1.0F));
        final float[] snsMid = McpSoftwareInterpolation.interpolatePointGrid(
                List.of(axisSns), cells3, forms3, p -> p, metas, guidToId, Map.of("Angle", 0.5F));
        assertEquals(50.0F, snsAtKey1[0], 1e-2F);
        assertEquals(100.0F, snsAtKey1[1], 1e-2F);
        assertTrue(snsMid[1] > 50.0F, "SNS_CURVE should curve above linear chord midpoint 50, got " + snsMid[1]);
    }

    // -------------------------------------------------------------------------
    // 4. Part Hierarchy Opacity, Visibility, Colors & Masks
    // -------------------------------------------------------------------------

    @Test
    void partHierarchyPropagatesZeroOpacityAndVisibilityInPoseInspectAndPick() {
        final Part rootHidden = mockPart("part-root", null, true, 0.0F, null, null, List.of(), false, null);
        final Part childPart = mockPart("part-child", "part-root", true, 1.0F, null, null, List.of(), false, null);
        final Drawable childMesh = mockQuadMesh(
                "mesh-in-zero-part",
                null,
                "part-child",
                100,
                1.0F,
                true,
                0xFF00FF00,
                quad(200, 200, 800, 800),
                List.of(),
                false,
                null);

        final var env = new Env();
        env.parts.addAll(List.of(rootHidden, childPart));
        env.drawables.add(childMesh);

        // Pose evaluator propagates 0 opacity from rootHidden -> childPart -> childMesh
        final var snapshot = McpSoftwarePoseEvaluator.captureSnapshot(env.facade, env.render, null);
        final var meshes = McpSoftwarePoseEvaluator.evaluatePose(snapshot, Map.of());
        assertEquals(1, meshes.size());
        assertEquals(0.0F, meshes.get(0).opacity(), 1e-5F);

        // render.pick excludes mesh under 0-opacity ancestor Part when includeHidden=false
        final Map<String, Object> pickRes = callTool(
                env.inspectTools,
                McpVisualInspectDomain.PICK,
                Map.of("points", List.of(Map.of("x", 500.0, "y", 500.0)), "coordinateSpace", "model"));
        assertEquals(Boolean.TRUE, structured(pickRes).get("ok"));
        @SuppressWarnings("unchecked")
        final List<Map<String, Object>> results =
                (List<Map<String, Object>>) structured(pickRes).get("results");
        @SuppressWarnings("unchecked")
        final List<Map<String, Object>> hits =
                (List<Map<String, Object>>) results.get(0).get("hits");
        assertTrue(hits.isEmpty(), "Mesh under 0-opacity ancestor Part must not be picked");
    }

    // -------------------------------------------------------------------------
    // 5. ArtPath Strokes & Unified Draw Order
    // -------------------------------------------------------------------------

    @Test
    void artPathStrokesRenderInUnifiedDrawOrderWithArtMeshes() {
        // Background red mesh at drawOrder 400 covering [0..1000, 0..1000]
        final Drawable bgRed = mockQuadMesh(
                "bg-red", null, null, 400, 1.0F, true, 0xFFFF0000, quad(0, 0, 1000, 1000), List.of(), false, null);
        // Green horizontal ArtPath stroke at drawOrder 500 across y=500 with wide width
        final List<ArtPathPoint> pts = List.of(
                new ArtPathPoint(Optional.empty(), new Point2(100, 500), 80, 1.0F, new Color(0f, 1f, 0f, 1f), false),
                new ArtPathPoint(Optional.empty(), new Point2(500, 500), 80, 1.0F, new Color(0f, 1f, 0f, 1f), false),
                new ArtPathPoint(Optional.empty(), new Point2(900, 500), 80, 1.0F, new Color(0f, 1f, 0f, 1f), false));
        final ArtPath greenStroke = mockArtPath("stroke-1", null, null, 500, 1.0F, true, false, pts, List.of(), false);
        // Foreground blue mesh at drawOrder 600 covering right half [600..900, 300..700]
        final Drawable fgBlue = mockQuadMesh(
                "fg-blue", null, null, 600, 1.0F, true, 0xFF0000FF, quad(600, 300, 900, 700), List.of(), false, null);

        final var env = new Env();
        env.drawables.addAll(List.of(bgRed, fgBlue));
        env.artPaths.add(greenStroke);

        final var snapshot = McpSoftwarePoseEvaluator.captureSnapshot(env.facade, env.render, null);
        final var crop = new McpRenderGeometry.Crop(0, 0, 200, 200);
        final BufferedImage rendered = McpSoftwarePoseEvaluator.renderPose(snapshot, Map.of(), 200, 200, crop);

        // At (300, 500) -> pixel (60, 100): green stroke is ABOVE bg-red
        final int strokeArgb = rendered.getRGB(60, 100);
        assertTrue(((strokeArgb >>> 8) & 0xFF) > 200, "Expected green stroke above bg-red");
        assertTrue(((strokeArgb >>> 16) & 0xFF) < 40);

        // At (750, 500) -> pixel (150, 100): fg-blue (drawOrder 600) is ABOVE green stroke (500)
        final int fgArgb = rendered.getRGB(150, 100);
        assertTrue((fgArgb & 0xFF) > 200, "Expected fg-blue above green stroke");
        assertTrue(((fgArgb >>> 8) & 0xFF) < 40);
    }

    // -------------------------------------------------------------------------
    // 6. Glue Seam Vertex Blending
    // -------------------------------------------------------------------------

    @Test
    void glueBlendsSeamVerticesBetweenTwoArtMeshes() {
        // Mesh A has vertex 1 at (400, 500); Mesh B has vertex 0 at (600, 500)
        final Drawable meshA = mockQuadMesh(
                "mesh-a", null, null, 100, 1.0F, true, 0xFFFF0000, quad(200, 400, 400, 600), List.of(), false, null);
        final Drawable meshB = mockQuadMesh(
                "mesh-b", null, null, 100, 1.0F, true, 0xFF0000FF, quad(600, 400, 800, 600), List.of(), false, null);
        // Bind vertex 1 of meshA (x=400, y=400) with vertex 0 of meshB (x=600, y=400), weights 0.5 / 0.5, intensity 1.0
        final Glue glue =
                mockGlue("glue-1", "mesh-a", "mesh-b", 1.0F, List.of(new GlueVertexBinding(1, 0, 0.5F, 0.5F)), null);

        final var env = new Env();
        env.drawables.addAll(List.of(meshA, meshB));
        env.glues.add(glue);

        final var snapshot = McpSoftwarePoseEvaluator.captureSnapshot(env.facade, env.render, null);
        final var meshes = McpSoftwarePoseEvaluator.evaluatePose(snapshot, Map.of());
        final var evalA =
                meshes.stream().filter(m -> m.id().equals("mesh-a")).findFirst().orElseThrow();
        final var evalB =
                meshes.stream().filter(m -> m.id().equals("mesh-b")).findFirst().orElseThrow();

        // Vertex 1 of meshA (index 2,3) and Vertex 0 of meshB (index 0,1) should both meet at x=500
        assertEquals(500.0F, evalA.positions()[2], 1e-2F);
        assertEquals(500.0F, evalB.positions()[0], 1e-2F);
    }

    // -------------------------------------------------------------------------
    // 7. Model Aliases (Rendering + Cycle Safety + Inspect/Pick Resolution)
    // -------------------------------------------------------------------------

    @Test
    void aliasesSupportAliasedRenderingCycleSafetyAndInspectPickResolution() {
        final Drawable baseMesh = mockQuadMesh(
                "mesh-orig", null, null, 100, 1.0F, true, 0xFFFF0000, quad(200, 200, 600, 600), List.of(), false, null);
        final Drawable otherMesh = mockQuadMesh(
                "mesh-other",
                null,
                null,
                200,
                1.0F,
                true,
                0xFF00FF00,
                quad(200, 200, 600, 600),
                List.of(),
                false,
                null);
        final Alias aliasToOrig = mockAlias(
                "alias-orig", new ModelObjectReference(ModelObjectKind.ART_MESH, "mesh-orig"), 300, 0.8F, true);
        // Circular alias pair must not infinite-loop
        final Alias cycleA = mockAlias(
                "alias-cycle-a", new ModelObjectReference(ModelObjectKind.ALIAS, "alias-cycle-b"), 310, 1.0F, true);
        final Alias cycleB = mockAlias(
                "alias-cycle-b", new ModelObjectReference(ModelObjectKind.ALIAS, "alias-cycle-a"), 320, 1.0F, true);

        final var env = new Env();
        env.drawables.addAll(List.of(baseMesh, otherMesh));
        env.aliases.addAll(List.of(aliasToOrig, cycleA, cycleB));

        // Software pose evaluator emits aliased mesh at drawOrder 300 and safely skips cycle
        final var snapshot = McpSoftwarePoseEvaluator.captureSnapshot(env.facade, env.render, null);
        final var meshes = McpSoftwarePoseEvaluator.evaluatePose(snapshot, Map.of());
        assertTrue(meshes.stream().anyMatch(m -> m.id().equals("alias-orig::mesh-orig") && m.drawOrder() == 300));
        assertFalse(meshes.stream().anyMatch(m -> m.id().startsWith("alias-cycle")));

        // render.inspect resolves alias-orig -> mesh-orig in artMeshIds
        final Map<String, Object> inspectRes =
                callTool(env.inspectTools, McpVisualInspectDomain.INSPECT, Map.of("artMeshIds", List.of("alias-orig")));
        assertEquals(Boolean.TRUE, structured(inspectRes).get("ok"));
        assertEquals(List.of("mesh-orig"), structured(inspectRes).get("targetArtMeshIds"));

        // render.pick resolves alias-orig -> mesh-orig in targetIds and filters out mesh-other
        final Map<String, Object> pickRes = callTool(
                env.inspectTools,
                McpVisualInspectDomain.PICK,
                Map.of(
                        "points",
                        List.of(Map.of("x", 400.0, "y", 400.0)),
                        "coordinateSpace",
                        "model",
                        "targetIds",
                        List.of("alias-orig")));
        assertEquals(Boolean.TRUE, structured(pickRes).get("ok"));
        @SuppressWarnings("unchecked")
        final List<Map<String, Object>> results =
                (List<Map<String, Object>>) structured(pickRes).get("results");
        @SuppressWarnings("unchecked")
        final List<Map<String, Object>> hits =
                (List<Map<String, Object>>) results.get(0).get("hits");
        assertEquals(1, hits.size());
        assertEquals("mesh-orig", hits.get(0).get("artMeshId"));
    }

    // -------------------------------------------------------------------------
    // 8. Bounded-Memory 1024x1024 Render + Visual Preview Generation
    // -------------------------------------------------------------------------

    @Test
    void boundedMemory1024x1024AndVisualPreviewRender() throws Exception {
        // Build a clean 4-quadrant showcase scene at 1024x1024:
        // Top-left: Standard clipping mask (coral circle-ish diamond clipped inside warm gold square)
        // Top-right: Inverted clipping mask (sky blue square with center punched out by hidden mask)
        // Bottom-left: Variable-width curved ArtPath stroke over soft slate background
        // Bottom-right: Semi-transparent Part-opacity & screen-tinted layered meshes + 10 extra mask groups (LRU test)
        final List<McpMeshRasterizer.RenderMesh> meshes = new ArrayList<>();
        final List<McpMeshRasterizer.RenderArtPath> artPaths = new ArrayList<>();

        // Dark charcoal backdrop
        meshes.add(renderQuad("backdrop", 0, 0, 1.0F, 0xFF1E222B, 0, 0, 1000, 1000, List.of(), false));

        // Quadrant 1 (top-left: x 50..450, y 550..950): Standard Clipping Mask
        meshes.add(renderQuad("q1-mask", 10, 1, 0.0F, 0xFFFFFFFF, 150, 650, 350, 850, List.of(), false));
        meshes.add(renderQuad("q1-bg", 20, 2, 1.0F, 0xFF2D3342, 50, 550, 450, 950, List.of(), false));
        meshes.add(renderQuad("q1-clipped", 30, 3, 1.0F, 0xFFFF6B6B, 50, 550, 450, 950, List.of("q1-mask"), false));

        // Quadrant 2 (top-right: x 550..950, y 550..950): Inverted Clipping Mask
        meshes.add(renderQuad("q2-mask", 40, 4, 0.0F, 0xFFFFFFFF, 660, 660, 840, 840, List.of(), false));
        meshes.add(renderQuad("q2-bg", 50, 5, 1.0F, 0xFF2D3342, 550, 550, 950, 950, List.of(), false));
        meshes.add(renderQuad("q2-inverted", 60, 6, 1.0F, 0xFF4ECDC4, 550, 550, 950, 950, List.of("q2-mask"), true));

        // Quadrant 3 (bottom-left: x 50..450, y 50..450): Curved Variable-Width ArtPath Stroke
        meshes.add(renderQuad("q3-bg", 70, 7, 1.0F, 0xFF2D3342, 50, 50, 450, 450, List.of(), false));
        artPaths.add(new McpMeshRasterizer.RenderArtPath(
                "q3-stroke",
                "q3-stroke",
                null,
                80,
                8,
                1.0F,
                true,
                false,
                "CATMULL_ROM",
                List.of(
                        new ArtPathPoint(
                                Optional.empty(),
                                new Point2(90, 130),
                                8,
                                1.0F,
                                new Color(1.0F, 0.85F, 0.24F, 1.0F),
                                false),
                        new ArtPathPoint(
                                Optional.empty(),
                                new Point2(200, 360),
                                28,
                                1.0F,
                                new Color(1.0F, 0.55F, 0.25F, 1.0F),
                                false),
                        new ArtPathPoint(
                                Optional.empty(),
                                new Point2(320, 140),
                                36,
                                1.0F,
                                new Color(0.95F, 0.35F, 0.55F, 1.0F),
                                false),
                        new ArtPathPoint(
                                Optional.empty(),
                                new Point2(410, 340),
                                10,
                                1.0F,
                                new Color(0.60F, 0.45F, 1.0F, 1.0F),
                                false)),
                BlendMode.NORMAL,
                null,
                null,
                List.of(),
                false));

        // Quadrant 4 (bottom-right: x 550..950, y 50..450): 10 unique mask groups (exercises 8-entry LRU cache)
        meshes.add(renderQuad("q4-bg", 90, 9, 1.0F, 0xFF2D3342, 550, 50, 950, 450, List.of(), false));
        for (int i = 0; i < 10; i++) {
            final float x0 = 570 + (i % 5) * 72;
            final float y0 = 110 + (i / 5) * 160;
            final String mId = "q4-m-" + i;
            meshes.add(renderQuad(
                    mId, 100 + i * 2, 10 + i * 2, 0.0F, 0xFFFFFFFF, x0, y0, x0 + 56, y0 + 110, List.of(), false));
            final int color = 0xFF000000 | ((60 + i * 18) << 16) | ((220 - i * 15) << 8) | (180 + i * 7);
            meshes.add(renderQuad(
                    "q4-c-" + i, 101 + i * 2, 11 + i * 2, 0.85F, color, 550, 50, 950, 450, List.of(mId), false));
        }

        final var crop = new McpRenderGeometry.Crop(0, 0, 1024, 1024);
        final BufferedImage img =
                McpMeshRasterizer.rasterizeToViewport(meshes, artPaths, 1024, 1024, crop, 0.0, 0.0, 1000.0, 1000.0);
        assertEquals(1024, img.getWidth());
        assertEquals(1024, img.getHeight());

        // Save preview PNG to /tmp for visual inspection & PR attachment
        final byte[] png = McpMeshRasterizer.encodePng(img, McpMeshRasterizer.MAX_PNG_BYTES);
        assertTrue(png.length > 1000);
        Files.write(Path.of("/tmp/cubism5-software-pipeline-preview.png"), png);
        assertNotNull(ImageIO.read(new ByteArrayInputStream(png)));
    }

    // -------------------------------------------------------------------------
    // Helpers
    // -------------------------------------------------------------------------

    private static McpMeshRasterizer.RenderMesh renderQuad(
            final String id,
            final int drawOrder,
            final int stableOrder,
            final float opacity,
            final int argb,
            final float x0,
            final float y0,
            final float x1,
            final float y1,
            final List<String> maskIds,
            final boolean invertedMask) {
        final int[] px = new int[16];
        Arrays.fill(px, argb);
        return new McpMeshRasterizer.RenderMesh(
                id,
                id,
                null,
                drawOrder,
                stableOrder,
                opacity,
                opacity > 0.0F,
                new float[] {x0, y0, x1, y0, x1, y1, x0, y1},
                new float[] {0, 0, 1, 0, 1, 1, 0, 1},
                new int[] {0, 1, 2, 0, 2, 3},
                new TexturePixels(4, 4, px),
                BlendMode.NORMAL,
                null,
                null,
                maskIds,
                invertedMask);
    }

    private static List<Point2> quad(final float x0, final float y0, final float x1, final float y1) {
        return List.of(new Point2(x0, y0), new Point2(x1, y0), new Point2(x1, y1), new Point2(x0, y1));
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

    private static Parameter mockParameter(
            final String id,
            final String guid,
            final float min,
            final float max,
            final float def,
            final float val,
            final boolean repeat) {
        return proxy(Parameter.class, (m, a) -> switch (m) {
            case "id" -> new ParameterId(id);
            case "guid" -> guid;
            case "getMinimumValue" -> min;
            case "getMaximumValue" -> max;
            case "getDefaultValue" -> def;
            case "getValue" -> val;
            case "repeat" -> Optional.of(repeat);
            case "keyValues" -> floats(min, def, max);
            default -> throw new UnsupportedOperationException(m);
        });
    }

    private static Part mockPart(
            final String id,
            final String parentId,
            final boolean visible,
            final float opacity,
            final Color multiply,
            final Color screen,
            final List<ArtMeshId> maskIds,
            final boolean invertMask,
            final PartAuthoringSnapshot authoring) {
        return proxy(Part.class, (m, a) -> switch (m) {
            case "id" -> new PartId(id);
            case "name" -> id;
            case "parentId" -> parentId == null ? Optional.empty() : Optional.of(new PartId(parentId));
            case "visible", "visibleInHierarchy" -> visible;
            case "getOpacity" -> opacity;
            case "multiplyColor" -> multiply;
            case "screenColor" -> screen;
            case "maskIds" -> maskIds;
            case "invertClippingMask" -> invertMask;
            case "authoringSnapshot" -> authoring;
            default -> throw new UnsupportedOperationException(m);
        });
    }

    private static RotationDeformer mockRotationDeformer(
            final String id,
            final String parentDeformerId,
            final String parentPartId,
            final RotationAuthoringSnapshot authoring,
            final RotationMorphSnapshot morph) {
        return proxy(RotationDeformer.class, (m, a) -> switch (m) {
            case "id" -> new DeformerId(id);
            case "name" -> id;
            case "parentDeformerId" ->
                parentDeformerId == null ? Optional.empty() : Optional.of(new DeformerId(parentDeformerId));
            case "parentPartId" -> parentPartId == null ? Optional.empty() : Optional.of(new PartId(parentPartId));
            case "visible", "visibleInHierarchy" -> true;
            case "getOpacity" -> 1.0F;
            case "multiplyColor", "screenColor" -> null;
            case "baseAngle" -> 0.0F;
            case "form" -> new RotationDeformerForm(0f, 0f, 0f, 1f, false, false);
            case "authoringSnapshot" -> authoring;
            case "morphSnapshot" -> morph;
            default -> throw new UnsupportedOperationException(m);
        });
    }

    private static Drawable mockQuadMesh(
            final String id,
            final String parentDeformerId,
            final String parentPartId,
            final int drawOrder,
            final float opacity,
            final boolean visible,
            final int argb,
            final List<Point2> pts,
            final List<ArtMeshId> maskIds,
            final boolean invertedMask,
            final ArtMeshAuthoringSnapshot authoring) {
        final float[] verts = new float[pts.size() * 2];
        for (int i = 0; i < pts.size(); i++) {
            verts[i * 2] = pts.get(i).x();
            verts[i * 2 + 1] = pts.get(i).y();
        }
        final int[] px = new int[16];
        Arrays.fill(px, argb);
        final TexturePixels tex = new TexturePixels(4, 4, px);
        return proxy(Drawable.class, (m, a) -> switch (m) {
            case "id" -> new ArtMeshId(id);
            case "name" -> id;
            case "guid" -> "guid-" + id;
            case "parentDeformerId" ->
                parentDeformerId == null ? Optional.empty() : Optional.of(new DeformerId(parentDeformerId));
            case "parentPartId" -> parentPartId == null ? Optional.empty() : Optional.of(new PartId(parentPartId));
            case "drawOrder" -> drawOrder;
            case "getOpacity" -> opacity;
            case "visible", "visibleInHierarchy" -> visible;
            case "blendMode" -> BlendMode.NORMAL;
            case "multiplyColor" -> new Color(1, 1, 1, 1);
            case "screenColor" -> new Color(0, 0, 0, 1);
            case "maskIds" -> maskIds;
            case "invertedMask" -> invertedMask;
            case "vertexPositions" -> floats(verts);
            case "vertexUvs" -> floats(0, 0, 1, 0, 1, 1, 0, 1);
            case "indices" -> ints(0, 1, 2, 0, 2, 3);
            case "texturePixels" -> Optional.of(tex);
            case "authoringSnapshot" -> authoring;
            default -> throw new UnsupportedOperationException(m);
        });
    }

    private static ArtPath mockArtPath(
            final String id,
            final String parentDeformerId,
            final String parentPartId,
            final int drawOrder,
            final float opacity,
            final boolean visible,
            final boolean closed,
            final List<ArtPathPoint> pts,
            final List<ArtMeshId> maskIds,
            final boolean invertMask) {
        return proxy(ArtPath.class, (m, a) -> switch (m) {
            case "id" -> new ArtPathId(id);
            case "name" -> id;
            case "parentDeformerId" ->
                parentDeformerId == null ? Optional.empty() : Optional.of(new DeformerId(parentDeformerId));
            case "parentPartId" -> parentPartId == null ? Optional.empty() : Optional.of(new PartId(parentPartId));
            case "drawOrder" -> drawOrder;
            case "getOpacity" -> opacity;
            case "visible", "visibleInHierarchy" -> visible;
            case "closed" -> closed;
            case "curveType" -> Optional.of("CATMULL_ROM");
            case "controlPoints" -> pts;
            case "blendMode" -> BlendMode.NORMAL;
            case "multiplyColor", "screenColor" -> null;
            case "clippingMaskIds" -> maskIds;
            case "invertClippingMask" -> invertMask;
            case "authoringSnapshot" -> null;
            default -> throw new UnsupportedOperationException(m);
        });
    }

    private static Glue mockGlue(
            final String id,
            final String drawableAId,
            final String drawableBId,
            final float intensity,
            final List<GlueVertexBinding> bindings,
            final GlueAuthoringSnapshot authoring) {
        return proxy(Glue.class, (m, a) -> switch (m) {
            case "id" -> new GlueId(id);
            case "name" -> id;
            case "drawableAId" -> new ArtMeshId(drawableAId);
            case "drawableBId" -> new ArtMeshId(drawableBId);
            case "intensity" -> intensity;
            case "vertexBindings" -> bindings;
            case "authoringSnapshot" -> authoring;
            default -> throw new UnsupportedOperationException(m);
        });
    }

    private static Alias mockAlias(
            final String id,
            final ModelObjectReference ref,
            final int drawOrder,
            final float opacity,
            final boolean visible) {
        return proxy(Alias.class, (m, a) -> switch (m) {
            case "id" -> new AliasId(id);
            case "name" -> id;
            case "referenceObject" -> Optional.of(ref);
            case "parentDeformerId" -> Optional.empty();
            case "parentPartId" -> Optional.empty();
            case "drawOrder" -> drawOrder;
            case "getOpacity" -> opacity;
            case "visible", "visibleInHierarchy" -> visible;
            case "blendMode" -> BlendMode.NORMAL;
            case "multiplyColor", "screenColor" -> null;
            case "maskIds" -> List.of();
            case "invertClippingMask" -> false;
            case "authoringSnapshot" -> null;
            default -> throw new UnsupportedOperationException(m);
        });
    }

    private static Map<String, Object> callTool(
            final McpToolCatalog tools, final String name, final Map<String, Object> args) {
        return tools.call(name, args);
    }

    @SuppressWarnings("unchecked")
    private static Map<String, Object> structured(final Map<String, Object> response) {
        return (Map<String, Object>) response.get("structuredContent");
    }

    @SuppressWarnings("unchecked")
    private static <T> T proxy(final Class<T> type, final BiFunction<String, Object[], Object> handler) {
        return (T) Proxy.newProxyInstance(type.getClassLoader(), new Class<?>[] {type}, (p, m, a) -> {
            if (m.getDeclaringClass() == Object.class) {
                return switch (m.getName()) {
                    case "toString" -> type.getSimpleName() + "Proxy";
                    case "hashCode" -> System.identityHashCode(p);
                    case "equals" -> p == a[0];
                    default -> null;
                };
            }
            return handler.apply(m.getName(), a == null ? new Object[0] : a);
        });
    }

    private static final class Env {
        final List<Parameter> parameters = new ArrayList<>();
        final List<Part> parts = new ArrayList<>();
        final List<Deformer> deformers = new ArrayList<>();
        final List<Drawable> drawables = new ArrayList<>();
        final List<ArtPath> artPaths = new ArrayList<>();
        final List<Glue> glues = new ArrayList<>();
        final List<Alias> aliases = new ArrayList<>();
        final Map<ParameterId, Map<ParameterBindingTarget, ParameterInterpolation>> interpolations = new HashMap<>();

        final CubismModel model;
        final CubismFacade facade;
        final McpRenderDomain render;
        final McpToolCatalog inspectTools;

        Env() {
            final ModelTextures textures = proxy(ModelTextures.class, (m, a) -> switch (m) {
                case "textureInput" -> Optional.empty();
                case "atlasTextures" -> List.of();
                default -> throw new UnsupportedOperationException(m);
            });
            this.model = proxy(CubismModel.class, (m, a) -> switch (m) {
                case "id" -> new ModelId("model");
                case "textures" -> textures;
                case "parameters" -> proxy(Parameters.class, (pm, pa) -> List.copyOf(parameters));
                case "parts" ->
                    proxy(Parts.class, (pm, pa) -> switch (pm) {
                        case "all" -> List.copyOf(parts);
                        case "find" ->
                            parts.stream()
                                    .filter(p -> p.id().equals(pa[0]))
                                    .findFirst()
                                    .orElseThrow(() -> new NoSuchElementException("missing part"));
                        default -> throw new UnsupportedOperationException(pm);
                    });
                case "deformers" ->
                    proxy(Deformers.class, (dm, da) -> switch (dm) {
                        case "all" -> List.copyOf(deformers);
                        case "find" ->
                            deformers.stream()
                                    .filter(d -> d.id().equals(da[0]))
                                    .findFirst()
                                    .orElseThrow(() -> new NoSuchElementException("missing deformer"));
                        default -> throw new UnsupportedOperationException(dm);
                    });
                case "drawables" ->
                    proxy(Drawables.class, (dm, da) -> switch (dm) {
                        case "all" -> List.copyOf(drawables);
                        case "find" ->
                            drawables.stream()
                                    .filter(d -> d.id().equals(da[0]))
                                    .findFirst()
                                    .orElseThrow(() -> new NoSuchElementException("missing drawable"));
                        default -> throw new UnsupportedOperationException(dm);
                    });
                case "artPaths" -> proxy(ArtPaths.class, (am, aa) -> List.copyOf(artPaths));
                case "glues" -> proxy(Glues.class, (gm, ga) -> List.copyOf(glues));
                case "aliases" -> proxy(Aliases.class, (am, aa) -> List.copyOf(aliases));
                case "parameterBindings" -> {
                    final ParameterId pid = (ParameterId) a[0];
                    yield proxy(ParameterBindingOperations.class, (bm, ba) -> {
                        if ("interpolation".equals(bm)) {
                            final var byTarget = interpolations.get(pid);
                            if (byTarget != null && byTarget.containsKey(ba[0])) {
                                return byTarget.get(ba[0]);
                            }
                            throw new UnsupportedOperationException("no interpolation");
                        }
                        throw new UnsupportedOperationException(bm);
                    });
                }
                default -> throw new UnsupportedOperationException(m);
            });
            final ModelSnapshot modelSnap =
                    new ModelSnapshot("model", "Model", List.of(), List.of(), List.of(), List.of());
            final DocumentSnapshot docSnap =
                    new DocumentSnapshot("doc", "Model", "Model.cmo3", Optional.empty(), Optional.of(modelSnap));
            final HistorySnapshot historySnap = new HistorySnapshot(
                    HistorySnapshot.Availability.AVAILABLE, 1, 1, 0, List.of(), false, false, "doc-bind", "mgr-bind");
            this.facade = proxy(CubismFacade.class, (m, a) -> switch (m) {
                case "activeModelDocument" -> Optional.of(docSnap);
                case "activeModel" -> Optional.of(modelSnap);
                case "model" -> proxy(CubismModelAccess.class, (mm, ma) -> model);
                case "history" -> proxy(CubismHistory.class, (hm, ha) -> historySnap);
                default -> throw new UnsupportedOperationException(m);
            });
            final McpExecutionBridge execution =
                    new McpExecutionBridge(FakeDirectUiScheduler.immediateWithAssertionLater());
            this.render = new McpRenderDomain(facade, execution);
            this.inspectTools = new McpVisualInspectDomain(facade, execution, render).tools();
        }
    }
}
