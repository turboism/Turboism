package dev.turboism.plugin.mcp.geometry;

import static org.junit.jupiter.api.Assertions.*;

import dev.turboism.plugin.mcp.domain.visual.McpRenderDomain;
import dev.turboism.plugin.mcp.geometry.pose.McpSoftwarePoseEvaluator;
import dev.turboism.plugin.mcp.geometry.raster.McpMeshRasterizer;
import dev.turboism.plugin.mcp.transport.McpExecutionBridge;
import dev.turboism.sdk.cubism.*;
import dev.turboism.sdk.cubism.history.*;
import dev.turboism.sdk.cubism.id.*;
import dev.turboism.sdk.cubism.model.*;
import dev.turboism.test.ui.FakeDirectUiScheduler;
import java.awt.image.BufferedImage;
import java.lang.reflect.Proxy;
import java.util.*;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.BiFunction;
import org.junit.jupiter.api.Test;

final class McpSoftwarePoseEvaluatorTest {

    @Test
    void evaluatesSingleAxisArtMeshKeyformsAndRasterizesMovingQuad() {
        var paramX = mockParameter("X", "guid-x", -1f, 1f, 0f, 0f);
        var axisX =
                new ArtMeshAuthoringSnapshot.Axis("guid-x", new ParameterId("X"), -1f, 0f, 1f, List.of(-1f, 0f, 1f));
        var forms = List.of(
                new ArtMeshAuthoringSnapshot.Form("f-left", quad(100f, 400f, 300f, 600f), 500, Optional.of(1.0f)),
                new ArtMeshAuthoringSnapshot.Form("f-mid", quad(400f, 400f, 600f, 600f), 500, Optional.of(1.0f)),
                new ArtMeshAuthoringSnapshot.Form("f-right", quad(700f, 400f, 900f, 600f), 500, Optional.of(1.0f)));
        var cells = List.of(
                new ArtMeshAuthoringSnapshot.Cell(
                        "f-left", List.of(new ArtMeshAuthoringSnapshot.Coordinate("guid-x", -1f))),
                new ArtMeshAuthoringSnapshot.Cell(
                        "f-mid", List.of(new ArtMeshAuthoringSnapshot.Coordinate("guid-x", 0f))),
                new ArtMeshAuthoringSnapshot.Cell(
                        "f-right", List.of(new ArtMeshAuthoringSnapshot.Coordinate("guid-x", 1f))));
        var mesh = mockQuadArtMesh("mesh-1", null, List.of(axisX), cells, forms, 0xffff0000, List.of());

        var env = new TestEnv(List.of(paramX), List.of(), List.of(mesh));
        var snapshot = McpSoftwarePoseEvaluator.captureSnapshot(env.facade, env.render, null);
        assertTrue(snapshot.diagnostics().isEmpty(), snapshot.diagnostics().toString());

        // Evaluate midpoint X = 0.5 -> quad should be at [550..750, 400..600]
        var evaluated = McpSoftwarePoseEvaluator.evaluatePose(snapshot, Map.of("X", 0.5f));
        assertEquals(1, evaluated.size());
        float[] verts = evaluated.get(0).positions();
        assertEquals(550f, verts[0], 1e-3f);
        assertEquals(400f, verts[1], 1e-3f);
        assertEquals(750f, verts[2], 1e-3f);
        assertEquals(600f, verts[5], 1e-3f);

        // Rasterize X = -1 (left) and X = +1 (right) onto a 100x100 viewport
        var crop = new McpRenderGeometry.Crop(0, 0, 100, 100);
        BufferedImage leftImg = McpSoftwarePoseEvaluator.renderPose(snapshot, Map.of("X", -1f), 100, 100, crop);
        BufferedImage rightImg = McpSoftwarePoseEvaluator.renderPose(snapshot, Map.of("X", 1f), 100, 100, crop);

        // At X=-1, center of quad is (200, 500) -> pixel (20, 50) should be red, pixel (80, 50) transparent
        assertEquals(0xffff0000, leftImg.getRGB(20, 50));
        assertEquals(0, leftImg.getRGB(80, 50));

        // At X=+1, center of quad is (800, 500) -> pixel (80, 50) should be red, pixel (20, 50) transparent
        assertEquals(0xffff0000, rightImg.getRGB(80, 50));
        assertEquals(0, rightImg.getRGB(20, 50));
    }

    @Test
    void evaluatesTwoAxisBilinearKeyformsOnArtMesh() {
        var paramX = mockParameter("X", "guid-x", -1f, 1f, 0f, 0f);
        var paramY = mockParameter("Y", "guid-y", -1f, 1f, 0f, 0f);
        var axisX = new ArtMeshAuthoringSnapshot.Axis("guid-x", new ParameterId("X"), -1f, 0f, 1f, List.of(-1f, 1f));
        var axisY = new ArtMeshAuthoringSnapshot.Axis("guid-y", new ParameterId("Y"), -1f, 0f, 1f, List.of(-1f, 1f));
        var forms = List.of(
                new ArtMeshAuthoringSnapshot.Form("f00", quad(0f, 0f, 100f, 100f), 100, Optional.of(0.2f)),
                new ArtMeshAuthoringSnapshot.Form("f10", quad(200f, 0f, 300f, 100f), 200, Optional.of(0.6f)),
                new ArtMeshAuthoringSnapshot.Form("f01", quad(0f, 200f, 100f, 300f), 300, Optional.of(0.4f)),
                new ArtMeshAuthoringSnapshot.Form("f11", quad(200f, 200f, 300f, 300f), 500, Optional.of(1.0f)));
        var cells = List.of(
                new ArtMeshAuthoringSnapshot.Cell(
                        "f00",
                        List.of(
                                new ArtMeshAuthoringSnapshot.Coordinate("guid-x", -1f),
                                new ArtMeshAuthoringSnapshot.Coordinate("guid-y", -1f))),
                new ArtMeshAuthoringSnapshot.Cell(
                        "f10",
                        List.of(
                                new ArtMeshAuthoringSnapshot.Coordinate("guid-x", 1f),
                                new ArtMeshAuthoringSnapshot.Coordinate("guid-y", -1f))),
                new ArtMeshAuthoringSnapshot.Cell(
                        "f01",
                        List.of(
                                new ArtMeshAuthoringSnapshot.Coordinate("guid-x", -1f),
                                new ArtMeshAuthoringSnapshot.Coordinate("guid-y", 1f))),
                new ArtMeshAuthoringSnapshot.Cell(
                        "f11",
                        List.of(
                                new ArtMeshAuthoringSnapshot.Coordinate("guid-x", 1f),
                                new ArtMeshAuthoringSnapshot.Coordinate("guid-y", 1f))));
        var mesh = mockQuadArtMesh("mesh-2d", null, List.of(axisX, axisY), cells, forms, 0xff00ff00, List.of());

        var env = new TestEnv(List.of(paramX, paramY), List.of(), List.of(mesh));
        var snapshot = McpSoftwarePoseEvaluator.captureSnapshot(env.facade, env.render, null);

        // X = 0.5 (tX = 0.75), Y = -0.5 (tY = 0.25)
        // Expected x0 = 0.75 * 200 = 150, y0 = 0.25 * 200 = 50
        // Expected opacity = (0.25*0.75)*0.2 + (0.75*0.75)*0.6 + (0.25*0.25)*0.4 + (0.75*0.25)*1.0 = 0.5875
        var evaluated = McpSoftwarePoseEvaluator.evaluatePose(snapshot, Map.of("X", 0.5f, "Y", -0.5f));
        assertEquals(1, evaluated.size());
        float[] verts = evaluated.get(0).positions();
        assertEquals(150f, verts[0], 1e-3f);
        assertEquals(50f, verts[1], 1e-3f);
        assertEquals(0.5875f, evaluated.get(0).opacity(), 1e-3f);
    }

    @Test
    void evaluatesWarpDeformerKeyformsAndDeformsChildArtMesh() {
        var paramX = mockParameter("X", "guid-x", 0f, 1f, 0f, 0f);
        var axisX = new WarpAuthoringSnapshot.Axis("guid-x", new ParameterId("X"), 0f, 0f, 1f, List.of(0f, 1f));
        var forms = List.of(
                new WarpAuthoringSnapshot.Form("w0", grid2x2(0f, 0f, 1000f, 1000f), Optional.of(1.0f)),
                new WarpAuthoringSnapshot.Form("w1", grid2x2(100f, 50f, 1100f, 1050f), Optional.of(1.0f)));
        var cells = List.of(
                new WarpAuthoringSnapshot.Cell("w0", List.of(new WarpAuthoringSnapshot.Coordinate("guid-x", 0f))),
                new WarpAuthoringSnapshot.Cell("w1", List.of(new WarpAuthoringSnapshot.Coordinate("guid-x", 1f))));
        var warp = mockWarpDeformer("warp-1", null, List.of(axisX), cells, forms, List.of());
        // Child ArtMesh vertices are in parent WarpDeformer's normalized [0,1]x[0,1] local coordinates.
        var mesh = mockQuadArtMesh(
                "mesh-in-warp", "warp-1", List.of(), List.of(), List.of(), 0xff0000ff, List.of(), new float[] {
                    0.4f, 0.4f, 0.6f, 0.4f, 0.6f, 0.6f, 0.4f, 0.6f
                });

        var env = new TestEnv(List.of(paramX), List.of(warp), List.of(mesh));
        var snapshot = McpSoftwarePoseEvaluator.captureSnapshot(env.facade, env.render, null);

        // Local quad [0.4..0.6, 0.4..0.6] in warp [0..1000] shifted by (+50, +25) at X=0.5 -> [450..650, 425..625]
        var evaluated = McpSoftwarePoseEvaluator.evaluatePose(snapshot, Map.of("X", 0.5f));
        assertEquals(1, evaluated.size());
        float[] verts = evaluated.get(0).positions();
        assertEquals(450f, verts[0], 1e-2f);
        assertEquals(425f, verts[1], 1e-2f);
        assertEquals(650f, verts[2], 1e-2f);
        assertEquals(625f, verts[5], 1e-2f);
    }

    @Test
    void evaluatesRotationDeformerAndNestedHierarchy() {
        var paramAngle = mockParameter("Angle", "guid-angle", 0f, 1f, 0f, 0f);
        var axisA =
                new RotationAuthoringSnapshot.Axis("guid-angle", new ParameterId("Angle"), 0f, 0f, 1f, List.of(0f, 1f));
        // Parent rotation deformer rotates around (500, 500) by 90 degrees at Angle=1
        var parentRot = mockRotationDeformer(
                "rot-parent",
                null,
                List.of(axisA),
                List.of(
                        new RotationAuthoringSnapshot.Cell(
                                "p0", List.of(new RotationAuthoringSnapshot.Coordinate("guid-angle", 0f))),
                        new RotationAuthoringSnapshot.Cell(
                                "p1", List.of(new RotationAuthoringSnapshot.Coordinate("guid-angle", 1f)))),
                List.of(
                        new RotationAuthoringSnapshot.Form(
                                "p0", new RotationDeformerForm(0f, 500f, 500f, 1f, false, false), Optional.of(1.0f)),
                        new RotationAuthoringSnapshot.Form(
                                "p1", new RotationDeformerForm(90f, 500f, 500f, 1f, false, false), Optional.of(1.0f))));
        // Child rotation deformer translates by (+100, 0) in parent's local frame (scale 1, angle 0)
        var childRot = mockRotationDeformer(
                "rot-child",
                "rot-parent",
                List.of(axisA),
                List.of(
                        new RotationAuthoringSnapshot.Cell(
                                "c0", List.of(new RotationAuthoringSnapshot.Coordinate("guid-angle", 0f))),
                        new RotationAuthoringSnapshot.Cell(
                                "c1", List.of(new RotationAuthoringSnapshot.Coordinate("guid-angle", 1f)))),
                List.of(
                        new RotationAuthoringSnapshot.Form(
                                "c0", new RotationDeformerForm(0f, 0f, 0f, 1f, false, false), Optional.of(1.0f)),
                        new RotationAuthoringSnapshot.Form(
                                "c1", new RotationDeformerForm(0f, 100f, 0f, 1f, false, false), Optional.of(1.0f))));
        // Child ArtMesh vertices are local to rot-child; vertex 0 is at (0, -100)
        var mesh = mockQuadArtMesh(
                "mesh-in-rot", "rot-child", List.of(), List.of(), List.of(), 0xff00ffff, List.of(), new float[] {
                    0f, -100f, 10f, -100f, 10f, -90f, 0f, -90f
                });

        var env = new TestEnv(List.of(paramAngle), List.of(parentRot, childRot), List.of(mesh));
        var snapshot = McpSoftwarePoseEvaluator.captureSnapshot(env.facade, env.render, null);

        var evaluated = McpSoftwarePoseEvaluator.evaluatePose(snapshot, Map.of("Angle", 1f));
        assertEquals(1, evaluated.size());
        float[] verts = evaluated.get(0).positions();
        // Vertex 0 local (0, -100) -> child adds (100, 0) -> (100, -100) in parent local space
        // Parent rotates (100, -100) by +90 deg: rx = 100*0 - (-100)*1 = 100, ry = 100*1 + (-100)*0 = 100
        // Parent adds origin (500, 500) -> (600, 600)
        assertEquals(600f, verts[0], 1e-2f);
        assertEquals(600f, verts[1], 1e-2f);
    }

    @Test
    void evaluatesMorphKeysAndClippingMasksWithoutUnimplementedDiagnostics() {
        var paramX = mockParameter("X", "guid-x", -1f, 1f, 0f, 0f);
        var warpWithMorph = mockWarpDeformer(
                "warp-morph",
                null,
                List.of(),
                List.of(),
                List.of(),
                List.of(new WarpMorphSnapshot.Key(
                        "guid-x", 1f, new WarpMorphSnapshot.Form("form-m", grid2x2(100f, 0f, 1100f, 1000f), 1.0f))));
        var maskedMesh = mockQuadArtMesh(
                "mesh-masked",
                "warp-morph",
                List.of(),
                List.of(),
                List.of(),
                0xffff00ff,
                List.of(new ArtMeshId("mask-1")));

        var env = new TestEnv(List.of(paramX), List.of(warpWithMorph), List.of(maskedMesh));
        var snapshot = McpSoftwarePoseEvaluator.captureSnapshot(env.facade, env.render, null);
        assertTrue(snapshot.diagnostics().isEmpty(), snapshot.diagnostics().toString());

        var atZero = McpSoftwarePoseEvaluator.evaluatePose(snapshot, Map.of("X", 0f));
        var atOne = McpSoftwarePoseEvaluator.evaluatePose(snapshot, Map.of("X", 1f));
        assertEquals(1, atOne.size());
        assertEquals(List.of("mask-1"), atOne.get(0).maskIds());
        assertTrue(atOne.get(0).positions()[0] > atZero.get(0).positions()[0] + 50f);
    }

    @Test
    void abortsSnapshotCaptureWhenHistoryChangesDuringCapture() {
        var paramX = mockParameter("X", "guid-x", -1f, 1f, 0f, 0f);
        var env = new TestEnv(List.of(paramX), List.of(), List.of());
        env.bumpHistoryOnEveryRead = true;
        assertThrows(
                IllegalStateException.class,
                () -> McpSoftwarePoseEvaluator.captureSnapshot(env.facade, env.render, null));
    }

    // ---- Test fixture helpers ----

    private static List<Point2> quad(float x0, float y0, float x1, float y1) {
        return List.of(new Point2(x0, y0), new Point2(x1, y0), new Point2(x1, y1), new Point2(x0, y1));
    }

    private static List<Point2> grid2x2(float x0, float y0, float x1, float y1) {
        return List.of(new Point2(x0, y0), new Point2(x1, y0), new Point2(x0, y1), new Point2(x1, y1));
    }

    private static FloatSequence floats(float... values) {
        return new FloatSequence() {
            @Override
            public int size() {
                return values.length;
            }

            @Override
            public float get(int index) {
                return values[index];
            }
        };
    }

    private static IntSequence ints(int... values) {
        return new IntSequence() {
            @Override
            public int size() {
                return values.length;
            }

            @Override
            public int get(int index) {
                return values[index];
            }
        };
    }

    private static Parameter mockParameter(String id, String guid, float min, float max, float def, float val) {
        return proxy(Parameter.class, (m, a) -> switch (m) {
            case "id" -> new ParameterId(id);
            case "guid" -> guid;
            case "getMinimumValue" -> min;
            case "getMaximumValue" -> max;
            case "getDefaultValue" -> def;
            case "getValue" -> val;
            case "repeat" -> Optional.of(false);
            case "getParameterBindings" -> List.of();
            case "keyValues" -> floats(min, def, max);
            default -> throw new UnsupportedOperationException(m);
        });
    }

    private static Drawable mockQuadArtMesh(
            String id,
            String parentDeformerId,
            List<ArtMeshAuthoringSnapshot.Axis> axes,
            List<ArtMeshAuthoringSnapshot.Cell> cells,
            List<ArtMeshAuthoringSnapshot.Form> forms,
            int argb,
            List<ArtMeshId> clipMasks) {
        return mockQuadArtMesh(id, parentDeformerId, axes, cells, forms, argb, clipMasks, new float[] {
            400f, 400f, 600f, 400f, 600f, 600f, 400f, 600f
        });
    }

    private static Drawable mockQuadArtMesh(
            String id,
            String parentDeformerId,
            List<ArtMeshAuthoringSnapshot.Axis> axes,
            List<ArtMeshAuthoringSnapshot.Cell> cells,
            List<ArtMeshAuthoringSnapshot.Form> forms,
            int argb,
            List<ArtMeshId> clipMasks,
            float[] baseVerts) {
        float[] uvs = {0f, 0f, 1f, 0f, 1f, 1f, 0f, 1f};
        int[] indices = {0, 1, 2, 0, 2, 3};
        int[] texPixels = new int[16];
        Arrays.fill(texPixels, argb);
        var texture = new TexturePixels(4, 4, texPixels);
        var sourceGeom = new ArtMeshGeometry(
                quad(400f, 400f, 600f, 600f),
                List.of(new Point2(0f, 0f), new Point2(1f, 0f), new Point2(1f, 1f), new Point2(0f, 1f)),
                List.of(0, 1, 2, 0, 2, 3));
        ArtMeshAuthoringSnapshot authoring = axes.isEmpty()
                ? null
                : new ArtMeshAuthoringSnapshot(
                        new ArtMeshId(id), "src-" + id, sourceGeom, axes, cells, forms, List.of());
        return proxy(Drawable.class, (m, a) -> switch (m) {
            case "id" -> new ArtMeshId(id);
            case "name" -> id;
            case "parentDeformerId" ->
                parentDeformerId == null ? Optional.empty() : Optional.of(new DeformerId(parentDeformerId));
            case "drawOrder", "getDrawOrder" -> 500;
            case "getOpacity" -> 1.0f;
            case "visibleInHierarchy", "visible" -> true;
            case "blendMode" -> BlendMode.NORMAL;
            case "multiplyColor", "screenColor" -> null;
            case "maskIds" -> clipMasks;
            case "texturePixels" -> Optional.of(texture);
            case "vertexUvs" -> floats(uvs);
            case "indices" -> ints(indices);
            case "vertexPositions" -> floats(baseVerts);
            case "authoringSnapshot" -> authoring;
            default -> throw new UnsupportedOperationException(m);
        });
    }

    private static WarpDeformer mockWarpDeformer(
            String id,
            String parentDeformerId,
            List<WarpAuthoringSnapshot.Axis> axes,
            List<WarpAuthoringSnapshot.Cell> cells,
            List<WarpAuthoringSnapshot.Form> forms,
            List<WarpMorphSnapshot.Key> morphKeys) {
        WarpAuthoringSnapshot authoring = axes.isEmpty()
                ? null
                : new WarpAuthoringSnapshot(new DeformerId(id), "src-" + id, 1, 1, true, axes, cells, forms);
        WarpMorphSnapshot morph = morphKeys.isEmpty()
                ? null
                : new WarpMorphSnapshot(
                        new DeformerId(id),
                        "src-" + id,
                        new WarpMorphSnapshot.Form("base", grid2x2(0f, 0f, 1000f, 1000f), 1.0f),
                        morphKeys);
        return proxy(WarpDeformer.class, (m, a) -> switch (m) {
            case "id" -> new DeformerId(id);
            case "parentDeformerId" ->
                parentDeformerId == null ? Optional.empty() : Optional.of(new DeformerId(parentDeformerId));
            case "visibleInHierarchy", "visible" -> true;
            case "getOpacity" -> 1.0f;
            case "multiplyColor", "screenColor" -> null;
            case "authoringSnapshot" -> authoring;
            case "morphSnapshot" -> morph;
            default -> throw new UnsupportedOperationException(m);
        });
    }

    private static RotationDeformer mockRotationDeformer(
            String id,
            String parentDeformerId,
            List<RotationAuthoringSnapshot.Axis> axes,
            List<RotationAuthoringSnapshot.Cell> cells,
            List<RotationAuthoringSnapshot.Form> forms) {
        RotationAuthoringSnapshot authoring = axes.isEmpty()
                ? null
                : new RotationAuthoringSnapshot(new DeformerId(id), "src-" + id, 0.0f, axes, cells, forms);
        return proxy(RotationDeformer.class, (m, a) -> switch (m) {
            case "id" -> new DeformerId(id);
            case "parentDeformerId" ->
                parentDeformerId == null ? Optional.empty() : Optional.of(new DeformerId(parentDeformerId));
            case "visibleInHierarchy", "visible" -> true;
            case "getOpacity" -> 1.0f;
            case "multiplyColor", "screenColor" -> null;
            case "baseAngle" -> 0.0f;
            case "form" -> new RotationDeformerForm(0f, 500f, 500f, 1f, false, false);
            case "authoringSnapshot" -> authoring;
            case "morphSnapshot" -> null;
            default -> throw new UnsupportedOperationException(m);
        });
    }

    @Test
    void captureSnapshotDeduplicatesSharedAtlasReadsAndProducesIdenticalPoseRender() {
        final TexturePixels sharedAtlas = solidTexture(4, 4, 0xFFFF2233);
        final TexturePixels secondAtlas = solidTexture(4, 4, 0xFF2244FF);
        final AtomicInteger readsMesh1 = new AtomicInteger();
        final AtomicInteger readsMesh2 = new AtomicInteger();
        final AtomicInteger readsMesh3 = new AtomicInteger();
        final AtomicInteger readsHidden = new AtomicInteger();

        final Drawable m1 = countingQuadArtMesh("mesh-1", true, quad(100f, 100f, 400f, 400f), sharedAtlas, readsMesh1);
        final Drawable m2 = countingQuadArtMesh("mesh-2", true, quad(500f, 100f, 800f, 400f), sharedAtlas, readsMesh2);
        final Drawable m3 = countingQuadArtMesh("mesh-3", true, quad(100f, 500f, 400f, 800f), secondAtlas, readsMesh3);
        final Drawable hidden =
                countingQuadArtMesh("mesh-hidden", false, quad(500f, 500f, 800f, 800f), sharedAtlas, readsHidden);

        final Map<String, String> atlasByMesh = Map.of(
                "mesh-1", "atlas-0",
                "mesh-2", "atlas-0",
                "mesh-3", "atlas-1",
                "mesh-hidden", "atlas-0");
        final var dedupEnv = new TestEnv(List.of(), List.of(), List.of(m1, m2, m3, hidden), atlasByMesh);
        final var dedupSnapshot = McpSoftwarePoseEvaluator.captureSnapshot(dedupEnv.facade, dedupEnv.render, null);

        assertEquals(
                1,
                readsMesh1.get() + readsMesh2.get(),
                "captureSnapshot must read shared atlas-0 once across visible drawables");
        assertEquals(1, readsMesh3.get(), "captureSnapshot must read distinct atlas-1 once");
        assertEquals(0, readsHidden.get(), "hidden drawable must not read texturePixels");

        // Compare pixel-for-pixel against fallback (no ModelTextures.textureInput).
        final var fallbackEnv = new TestEnv(List.of(), List.of(), List.of(m1, m2, m3, hidden), null);
        final var fallbackSnapshot =
                McpSoftwarePoseEvaluator.captureSnapshot(fallbackEnv.facade, fallbackEnv.render, null);
        final var crop = new McpRenderGeometry.Crop(0, 0, 64, 64);
        final BufferedImage dedupImg = McpSoftwarePoseEvaluator.renderPose(dedupSnapshot, Map.of(), 64, 64, crop);
        final BufferedImage fallbackImg = McpSoftwarePoseEvaluator.renderPose(fallbackSnapshot, Map.of(), 64, 64, crop);
        for (int y = 0; y < 64; y++) {
            for (int x = 0; x < 64; x++) {
                assertEquals(
                        fallbackImg.getRGB(x, y), dedupImg.getRGB(x, y), "pixel mismatch at (" + x + "," + y + ")");
            }
        }
    }

    @Test
    void compiledSnapshotMatchesUncompiledBitForBitAcrossAxesEdgeCasesAndDeepDeformerChains() {
        var paramX = mockParameter("X", "guid-x", -1f, 1f, 0f, 0f);
        var paramY = mockParameter("Y", "guid-y", -1f, 1f, 0f, 0f);
        var paramZ = mockParameter("Z", "guid-z", 0f, 2f, 1f, 0.5f);

        // Unsorted + duplicate keys + negative zero on X, Y, Z.
        var axisX = new ArtMeshAuthoringSnapshot.Axis(
                "guid-x", new ParameterId("X"), -1f, 0f, 1f, List.of(1f, -0.0f, -1f, 0.0f, 1f));
        var axisY =
                new ArtMeshAuthoringSnapshot.Axis("guid-y", new ParameterId("Y"), -1f, 0f, 1f, List.of(1f, -1f, -1f));
        var axisZ = new ArtMeshAuthoringSnapshot.Axis(
                "guid-z", new ParameterId("Z"), 0f, 1f, 2f, List.of(2f, -0.0f, 0.0f, 1f));

        // 3D grid with missing corner (x=1, y=1, z=2) and duplicate cell overriding (-0.0f, -1f, -0.0f)
        // with (0.0f, -1f, 0.0f) to verify -0.0F normalization + last-write-wins semantics.
        var forms3d = new ArrayList<ArtMeshAuthoringSnapshot.Form>();
        var cells3d = new ArrayList<ArtMeshAuthoringSnapshot.Cell>();
        float[] xs = {-1f, -0.0f, 1f};
        float[] ys = {-1f, 1f};
        float[] zs = {-0.0f, 1f, 2f};
        int formIdx = 0;
        for (float x : xs) {
            for (float y : ys) {
                for (float z : zs) {
                    // Intentionally leave one corner missing (x=1, y=1, z=2)
                    if (x == 1f && y == 1f && z == 2f) {
                        continue;
                    }
                    String fGuid = "f3d-" + formIdx++;
                    float base = 100f + formIdx * 11.25f;
                    forms3d.add(new ArtMeshAuthoringSnapshot.Form(
                            fGuid,
                            quad(base, base + 20f, base + 120f, base + 140f),
                            100 + formIdx * 7,
                            Optional.of(0.25f + (formIdx % 5) * 0.15f),
                            Optional.of(new Color(0.9f - (formIdx % 3) * 0.1f, 0.8f, 0.7f, 1f)),
                            Optional.of(new Color(0.1f, 0.05f * (formIdx % 4), 0.2f, 1f))));
                    cells3d.add(new ArtMeshAuthoringSnapshot.Cell(
                            fGuid,
                            List.of(
                                    new ArtMeshAuthoringSnapshot.Coordinate("guid-x", x),
                                    new ArtMeshAuthoringSnapshot.Coordinate("guid-y", y),
                                    new ArtMeshAuthoringSnapshot.Coordinate("guid-z", z))));
                }
            }
        }
        // Duplicate cell at (-0.0f, -1f, 0f) -> last-write-wins with override form.
        forms3d.add(new ArtMeshAuthoringSnapshot.Form(
                "f3d-override",
                quad(222f, 333f, 444f, 555f),
                777,
                Optional.of(0.85f),
                Optional.of(new Color(0.5f, 0.6f, 0.7f, 1f)),
                Optional.of(new Color(0.2f, 0.3f, 0.1f, 1f))));
        cells3d.add(new ArtMeshAuthoringSnapshot.Cell(
                "f3d-override",
                List.of(
                        new ArtMeshAuthoringSnapshot.Coordinate("guid-x", 0.0f),
                        new ArtMeshAuthoringSnapshot.Coordinate("guid-y", -1f),
                        new ArtMeshAuthoringSnapshot.Coordinate("guid-z", 0.0f))));

        // 4-layer mixed deformer chain: rot4 (root) -> warp3 -> rot2 -> warp1
        // Mesh A attaches to warp1 (4 active layers: even buffer swaps)
        // Mesh B attaches to rot2 (3 active layers: odd buffer swaps)
        var rotAxisX = new RotationAuthoringSnapshot.Axis(
                "guid-x", new ParameterId("X"), -1f, 0f, 1f, List.of(1f, -0.0f, 0.0f, -1f));
        var warpAxisY = new WarpAuthoringSnapshot.Axis("guid-y", new ParameterId("Y"), -1f, 0f, 1f, List.of(1f, -1f));

        var rot4 = mockRotationDeformer(
                "rot-4",
                null,
                List.of(rotAxisX),
                List.of(
                        new RotationAuthoringSnapshot.Cell(
                                "r4-0", List.of(new RotationAuthoringSnapshot.Coordinate("guid-x", -1f))),
                        new RotationAuthoringSnapshot.Cell(
                                "r4-1", List.of(new RotationAuthoringSnapshot.Coordinate("guid-x", 0.0f))),
                        new RotationAuthoringSnapshot.Cell(
                                "r4-2", List.of(new RotationAuthoringSnapshot.Coordinate("guid-x", 1f)))),
                List.of(
                        new RotationAuthoringSnapshot.Form(
                                "r4-0",
                                new RotationDeformerForm(-15f, 480f, 510f, 0.9f, false, false),
                                Optional.of(0.95f)),
                        new RotationAuthoringSnapshot.Form(
                                "r4-1", new RotationDeformerForm(0f, 500f, 500f, 1.0f, false, false), Optional.of(1f)),
                        new RotationAuthoringSnapshot.Form(
                                "r4-2",
                                new RotationDeformerForm(20f, 520f, 490f, 1.1f, false, false),
                                Optional.of(0.9f))));
        var warp3 = mockWarpDeformer(
                "warp-3",
                "rot-4",
                List.of(warpAxisY),
                List.of(
                        new WarpAuthoringSnapshot.Cell(
                                "w3-0", List.of(new WarpAuthoringSnapshot.Coordinate("guid-y", -1f))),
                        new WarpAuthoringSnapshot.Cell(
                                "w3-1", List.of(new WarpAuthoringSnapshot.Coordinate("guid-y", 1f)))),
                List.of(
                        new WarpAuthoringSnapshot.Form("w3-0", grid2x2(-200f, -200f, 200f, 200f), Optional.of(0.9f)),
                        new WarpAuthoringSnapshot.Form("w3-1", grid2x2(-180f, -220f, 220f, 180f), Optional.of(1.0f))),
                List.of());
        var rot2 = mockRotationDeformer(
                "rot-2",
                "warp-3",
                List.of(rotAxisX),
                List.of(
                        new RotationAuthoringSnapshot.Cell(
                                "r2-0", List.of(new RotationAuthoringSnapshot.Coordinate("guid-x", -1f))),
                        new RotationAuthoringSnapshot.Cell(
                                "r2-1", List.of(new RotationAuthoringSnapshot.Coordinate("guid-x", 1f)))),
                List.of(
                        new RotationAuthoringSnapshot.Form(
                                "r2-0", new RotationDeformerForm(-10f, 0.45f, 0.55f, 0.5f, false, false)),
                        new RotationAuthoringSnapshot.Form(
                                "r2-1", new RotationDeformerForm(12f, 0.55f, 0.45f, 0.6f, false, false))));
        var warp1 = mockWarpDeformer(
                "warp-1",
                "rot-2",
                List.of(warpAxisY),
                List.of(
                        new WarpAuthoringSnapshot.Cell(
                                "w1-0", List.of(new WarpAuthoringSnapshot.Coordinate("guid-y", -1f))),
                        new WarpAuthoringSnapshot.Cell(
                                "w1-1", List.of(new WarpAuthoringSnapshot.Coordinate("guid-y", 1f)))),
                List.of(
                        new WarpAuthoringSnapshot.Form("w1-0", grid2x2(-0.5f, -0.5f, 0.5f, 0.5f), Optional.of(1f)),
                        new WarpAuthoringSnapshot.Form("w1-1", grid2x2(-0.4f, -0.6f, 0.6f, 0.4f), Optional.of(0.8f))),
                List.of());

        var meshEven4 = mockQuadArtMesh(
                "mesh-even-4",
                "warp-1",
                List.of(axisX, axisY, axisZ),
                cells3d,
                forms3d,
                0xffff3344,
                List.of(),
                new float[] {0.2f, 0.2f, 0.8f, 0.2f, 0.8f, 0.8f, 0.2f, 0.8f});
        var meshOdd3 = mockQuadArtMesh(
                "mesh-odd-3",
                "rot-2",
                List.of(axisX, axisY, axisZ),
                cells3d,
                forms3d,
                0xff33aa66,
                List.of(),
                new float[] {-0.3f, -0.3f, 0.3f, -0.3f, 0.3f, 0.3f, -0.3f, 0.3f});

        // Empty-key axis drawable (forces fallback to first form when cells are empty)
        var emptyKeyAxis = new ArtMeshAuthoringSnapshot.Axis("guid-x", new ParameterId("X"), -1f, 0f, 1f, List.of());
        var meshEmptyKeys = mockQuadArtMesh(
                "mesh-empty-keys",
                null,
                List.of(emptyKeyAxis),
                List.of(),
                List.of(new ArtMeshAuthoringSnapshot.Form(
                        "fe-0", quad(300f, 300f, 450f, 450f), 420, Optional.of(0.75f))),
                0xff2266ff,
                List.of());

        var env = new TestEnv(
                List.of(paramX, paramY, paramZ),
                List.of(rot4, warp3, rot2, warp1),
                List.of(meshEven4, meshOdd3, meshEmptyKeys));
        var snapshot = McpSoftwarePoseEvaluator.captureSnapshot(env.facade, env.render, null);
        var compiled = McpSoftwarePoseEvaluator.compile(snapshot);

        // Evaluate across exact keys, midpoints, -0.0F, missing-corner region, and out-of-bounds clamped values.
        List<Map<String, Float>> poses = List.of(
                Map.of("X", -0.0f, "Y", -1f, "Z", 0.0f),
                Map.of("X", 0.37f, "Y", 0.42f, "Z", 1.65f),
                Map.of("X", -5.0f, "Y", 5.0f, "Z", 9.0f),
                Map.of("X", 1.0f, "Y", 1.0f, "Z", 2.0f),
                Map.of("X", -1.0f, "Y", 1.0f, "Z", 2.0f));

        var crop = new McpRenderGeometry.Crop(0, 0, 64, 64);
        for (Map<String, Float> pose : poses) {
            var fromSnapshot = McpSoftwarePoseEvaluator.evaluatePose(snapshot, pose);
            var fromCompiled = McpSoftwarePoseEvaluator.evaluatePose(compiled, pose);
            assertRenderMeshesBitExact(fromSnapshot, fromCompiled);

            BufferedImage imgSnapshot = McpSoftwarePoseEvaluator.renderPose(snapshot, pose, 64, 64, crop);
            BufferedImage imgCompiled = McpSoftwarePoseEvaluator.renderPose(compiled, pose, 64, 64, crop);
            for (int y = 0; y < 64; y++) {
                for (int x = 0; x < 64; x++) {
                    assertEquals(
                            imgSnapshot.getRGB(x, y),
                            imgCompiled.getRGB(x, y),
                            "pixel mismatch for pose " + pose + " at (" + x + "," + y + ")");
                }
            }
        }

        // Verify empty-key axis matched the 0.0F cell (not baseline fallback).
        var emptyAxisRes = McpSoftwarePoseEvaluator.evaluatePose(compiled, Map.of("X", 0.5f)).stream()
                .filter(m -> m.id().equals("mesh-empty-keys"))
                .findFirst()
                .orElseThrow();
        assertEquals(300f, emptyAxisRes.positions()[0]);
        assertEquals(420, emptyAxisRes.drawOrder());
        assertEquals(0.75f, emptyAxisRes.opacity());

        // Verify duplicate cell override at (0, -1, 0) took effect.
        var overrideRes =
                McpSoftwarePoseEvaluator.evaluatePose(compiled, Map.of("X", -0.0f, "Y", -1f, "Z", 0.0f)).stream()
                        .filter(m -> m.id().equals("mesh-odd-3"))
                        .findFirst()
                        .orElseThrow();
        assertEquals(777, overrideRes.drawOrder());
    }

    @Test
    void oversizedDenseDimensionFallsBackToSparseGridWithoutBlowup() {
        // 4 axes * 20 keys each = 160,000 > 65,536 dense threshold -> sparse fallback.
        List<Float> keys20 = new ArrayList<>(20);
        for (int i = 0; i < 20; i++) {
            keys20.add((float) i);
        }
        var p1 = mockParameter("P1", "g1", 0f, 19f, 0f, 0f);
        var p2 = mockParameter("P2", "g2", 0f, 19f, 0f, 0f);
        var p3 = mockParameter("P3", "g3", 0f, 19f, 0f, 0f);
        var p4 = mockParameter("P4", "g4", 0f, 19f, 0f, 0f);
        var axes = List.of(
                new ArtMeshAuthoringSnapshot.Axis("g1", new ParameterId("P1"), 0f, 0f, 19f, keys20),
                new ArtMeshAuthoringSnapshot.Axis("g2", new ParameterId("P2"), 0f, 0f, 19f, keys20),
                new ArtMeshAuthoringSnapshot.Axis("g3", new ParameterId("P3"), 0f, 0f, 19f, keys20),
                new ArtMeshAuthoringSnapshot.Axis("g4", new ParameterId("P4"), 0f, 0f, 19f, keys20));
        var forms = List.of(
                new ArtMeshAuthoringSnapshot.Form("f0", quad(10f, 20f, 110f, 120f), 100, Optional.of(1f)),
                new ArtMeshAuthoringSnapshot.Form("f1", quad(210f, 220f, 310f, 320f), 200, Optional.of(0.5f)));
        var cells = List.of(
                new ArtMeshAuthoringSnapshot.Cell(
                        "f0",
                        List.of(
                                new ArtMeshAuthoringSnapshot.Coordinate("g1", 0f),
                                new ArtMeshAuthoringSnapshot.Coordinate("g2", 0f),
                                new ArtMeshAuthoringSnapshot.Coordinate("g3", 0f),
                                new ArtMeshAuthoringSnapshot.Coordinate("g4", 0f))),
                new ArtMeshAuthoringSnapshot.Cell(
                        "f1",
                        List.of(
                                new ArtMeshAuthoringSnapshot.Coordinate("g1", 1f),
                                new ArtMeshAuthoringSnapshot.Coordinate("g2", 0f),
                                new ArtMeshAuthoringSnapshot.Coordinate("g3", 0f),
                                new ArtMeshAuthoringSnapshot.Coordinate("g4", 0f))));
        var mesh = mockQuadArtMesh("mesh-sparse-4d", null, axes, cells, forms, 0xff00ff00, List.of());

        var env = new TestEnv(List.of(p1, p2, p3, p4), List.of(), List.of(mesh));
        var snapshot = McpSoftwarePoseEvaluator.captureSnapshot(env.facade, env.render, null);
        var compiled = McpSoftwarePoseEvaluator.compile(snapshot);

        var evaluated =
                McpSoftwarePoseEvaluator.evaluatePose(compiled, Map.of("P1", 0.5f, "P2", 0f, "P3", 0f, "P4", 0f));
        assertEquals(1, evaluated.size());
        assertEquals(110f, evaluated.get(0).positions()[0], 1e-4f);
        assertEquals(120f, evaluated.get(0).positions()[1], 1e-4f);
        assertEquals(150, evaluated.get(0).drawOrder());
        assertEquals(0.75f, evaluated.get(0).opacity(), 1e-4f);
    }

    @Test
    void compiledSnapshotMultiPoseReuseIsolatesVertexBuffersAcrossPoses() {
        var paramX = mockParameter("X", "guid-x", -1f, 1f, 0f, 0f);
        var axisX = new ArtMeshAuthoringSnapshot.Axis("guid-x", new ParameterId("X"), -1f, 0f, 1f, List.of(-1f, 1f));
        var rotAxis = new RotationAuthoringSnapshot.Axis("guid-x", new ParameterId("X"), -1f, 0f, 1f, List.of(-1f, 1f));
        var rotParent = mockRotationDeformer(
                "rot-parent",
                null,
                List.of(rotAxis),
                List.of(
                        new RotationAuthoringSnapshot.Cell(
                                "rp0", List.of(new RotationAuthoringSnapshot.Coordinate("guid-x", -1f))),
                        new RotationAuthoringSnapshot.Cell(
                                "rp1", List.of(new RotationAuthoringSnapshot.Coordinate("guid-x", 1f)))),
                List.of(
                        new RotationAuthoringSnapshot.Form(
                                "rp0", new RotationDeformerForm(0f, 100f, 100f, 1f, false, false)),
                        new RotationAuthoringSnapshot.Form(
                                "rp1", new RotationDeformerForm(45f, 200f, 200f, 1f, false, false))));
        var rotChild = mockRotationDeformer(
                "rot-child",
                "rot-parent",
                List.of(rotAxis),
                List.of(
                        new RotationAuthoringSnapshot.Cell(
                                "rc0", List.of(new RotationAuthoringSnapshot.Coordinate("guid-x", -1f))),
                        new RotationAuthoringSnapshot.Cell(
                                "rc1", List.of(new RotationAuthoringSnapshot.Coordinate("guid-x", 1f)))),
                List.of(
                        new RotationAuthoringSnapshot.Form(
                                "rc0", new RotationDeformerForm(0f, 10f, 0f, 1f, false, false)),
                        new RotationAuthoringSnapshot.Form(
                                "rc1", new RotationDeformerForm(15f, 20f, 5f, 1f, false, false))));

        var meshWithChain = mockQuadArtMesh(
                "mesh-chain",
                "rot-child",
                List.of(axisX),
                List.of(
                        new ArtMeshAuthoringSnapshot.Cell(
                                "mc0", List.of(new ArtMeshAuthoringSnapshot.Coordinate("guid-x", -1f))),
                        new ArtMeshAuthoringSnapshot.Cell(
                                "mc1", List.of(new ArtMeshAuthoringSnapshot.Coordinate("guid-x", 1f)))),
                List.of(
                        new ArtMeshAuthoringSnapshot.Form("mc0", quad(0f, 0f, 10f, 10f), 100),
                        new ArtMeshAuthoringSnapshot.Form("mc1", quad(50f, 50f, 60f, 60f), 100)),
                0xffff0000,
                List.of());
        var meshBaselineOnly = mockQuadArtMesh(
                "mesh-base", "rot-child", List.of(), List.of(), List.of(), 0xff00ff00, List.of(), new float[] {
                    1f, 2f, 3f, 2f, 3f, 4f, 1f, 4f
                });

        var env = new TestEnv(List.of(paramX), List.of(rotParent, rotChild), List.of(meshWithChain, meshBaselineOnly));
        var snapshot = McpSoftwarePoseEvaluator.captureSnapshot(env.facade, env.render, null);
        float[] originalBaseline =
                snapshot.drawables().get(1).baselinePositions().clone();
        var compiled = McpSoftwarePoseEvaluator.compile(snapshot);

        var poseAFirst = McpSoftwarePoseEvaluator.evaluatePose(compiled, Map.of("X", -0.5f));
        float[] poseAChainSnapshot = poseAFirst.get(0).positions().clone();
        float[] poseABaseSnapshot = poseAFirst.get(1).positions().clone();

        var poseB = McpSoftwarePoseEvaluator.evaluatePose(compiled, Map.of("X", 0.75f));
        for (int i = 0; i < poseAFirst.size(); i++) {
            assertNotSame(
                    poseAFirst.get(i).positions(),
                    poseB.get(i).positions(),
                    "Distinct poses must not share vertex position arrays");
        }

        // Mutate poseA's returned arrays aggressively and verify neither poseB, baselinePositions, nor a re-run
        // changes.
        Arrays.fill(poseAFirst.get(0).positions(), -99999f);
        Arrays.fill(poseAFirst.get(1).positions(), -99999f);

        assertArrayEquals(originalBaseline, snapshot.drawables().get(1).baselinePositions());

        var poseASecond = McpSoftwarePoseEvaluator.evaluatePose(compiled, Map.of("X", -0.5f));
        assertArrayEquals(poseAChainSnapshot, poseASecond.get(0).positions());
        assertArrayEquals(poseABaseSnapshot, poseASecond.get(1).positions());
    }

    @Test
    void compiledSnapshotSpeedsUpLargeMultiPoseEvaluationFor9And49Poses() {
        final int meshCount = 500;
        final int deformerCount = 200;
        var paramX = mockParameter("X", "guid-x", -1f, 1f, 0f, 0f);
        var paramY = mockParameter("Y", "guid-y", -1f, 1f, 0f, 0f);

        var warpAxisX =
                new WarpAuthoringSnapshot.Axis("guid-x", new ParameterId("X"), -1f, 0f, 1f, List.of(-1f, 0f, 1f));
        var warpAxisY =
                new WarpAuthoringSnapshot.Axis("guid-y", new ParameterId("Y"), -1f, 0f, 1f, List.of(-1f, 0f, 1f));
        var rotAxisX =
                new RotationAuthoringSnapshot.Axis("guid-x", new ParameterId("X"), -1f, 0f, 1f, List.of(-1f, 0f, 1f));
        var meshAxisX =
                new ArtMeshAuthoringSnapshot.Axis("guid-x", new ParameterId("X"), -1f, 0f, 1f, List.of(-1f, 0f, 1f));
        var meshAxisY =
                new ArtMeshAuthoringSnapshot.Axis("guid-y", new ParameterId("Y"), -1f, 0f, 1f, List.of(-1f, 0f, 1f));

        List<WarpAuthoringSnapshot.Form> warpForms = new ArrayList<>(9);
        List<WarpAuthoringSnapshot.Cell> warpCells = new ArrayList<>(9);
        List<ArtMeshAuthoringSnapshot.Form> meshForms = new ArrayList<>(9);
        List<ArtMeshAuthoringSnapshot.Cell> meshCells = new ArrayList<>(9);
        float[] keys = {-1f, 0f, 1f};
        for (int xi = 0; xi < 3; xi++) {
            for (int yi = 0; yi < 3; yi++) {
                String fid = "f-" + xi + "-" + yi;
                warpForms.add(new WarpAuthoringSnapshot.Form(
                        fid, grid2x2(xi * 10f, yi * 10f, 1000f + xi * 10f, 1000f + yi * 10f)));
                warpCells.add(new WarpAuthoringSnapshot.Cell(
                        fid,
                        List.of(
                                new WarpAuthoringSnapshot.Coordinate("guid-x", keys[xi]),
                                new WarpAuthoringSnapshot.Coordinate("guid-y", keys[yi]))));
                meshForms.add(new ArtMeshAuthoringSnapshot.Form(
                        fid, quad(0.2f + xi * 0.05f, 0.2f + yi * 0.05f, 0.7f, 0.7f), 500 + xi));
                meshCells.add(new ArtMeshAuthoringSnapshot.Cell(
                        fid,
                        List.of(
                                new ArtMeshAuthoringSnapshot.Coordinate("guid-x", keys[xi]),
                                new ArtMeshAuthoringSnapshot.Coordinate("guid-y", keys[yi]))));
            }
        }
        List<RotationAuthoringSnapshot.Form> rotForms = List.of(
                new RotationAuthoringSnapshot.Form("r0", new RotationDeformerForm(-10f, 500f, 500f, 1f, false, false)),
                new RotationAuthoringSnapshot.Form("r1", new RotationDeformerForm(0f, 500f, 500f, 1f, false, false)),
                new RotationAuthoringSnapshot.Form("r2", new RotationDeformerForm(10f, 500f, 500f, 1f, false, false)));
        List<RotationAuthoringSnapshot.Cell> rotCells = List.of(
                new RotationAuthoringSnapshot.Cell(
                        "r0", List.of(new RotationAuthoringSnapshot.Coordinate("guid-x", -1f))),
                new RotationAuthoringSnapshot.Cell(
                        "r1", List.of(new RotationAuthoringSnapshot.Coordinate("guid-x", 0f))),
                new RotationAuthoringSnapshot.Cell(
                        "r2", List.of(new RotationAuthoringSnapshot.Coordinate("guid-x", 1f))));

        List<Deformer> deformers = new ArrayList<>(deformerCount);
        for (int i = 0; i < deformerCount; i++) {
            String id = "def-" + i;
            // Create 4-deep chains (root -> d1 -> d2 -> d3)
            String parentId = (i % 4 == 0) ? null : "def-" + (i - 1);
            if (i % 2 == 0) {
                deformers.add(
                        mockWarpDeformer(id, parentId, List.of(warpAxisX, warpAxisY), warpCells, warpForms, List.of()));
            } else {
                deformers.add(mockRotationDeformer(id, parentId, List.of(rotAxisX), rotCells, rotForms));
            }
        }
        List<Drawable> drawables = new ArrayList<>(meshCount);
        for (int i = 0; i < meshCount; i++) {
            String parentId = "def-" + ((i % (deformerCount / 4)) * 4 + 3);
            drawables.add(mockQuadArtMesh(
                    "mesh-" + i, parentId, List.of(meshAxisX, meshAxisY), meshCells, meshForms, 0xff4488cc, List.of()));
        }

        var env = new TestEnv(List.of(paramX, paramY), deformers, drawables);
        var snapshot = McpSoftwarePoseEvaluator.captureSnapshot(env.facade, env.render, null);

        List<Map<String, Float>> poses9 = gridPoses(3);
        List<Map<String, Float>> poses49 = gridPoses(7);

        // Warmup JIT
        var warmupCompiled = McpSoftwarePoseEvaluator.compile(snapshot);
        for (int i = 0; i < 3; i++) {
            McpSoftwarePoseEvaluator.evaluatePose(warmupCompiled, poses9.get(i));
            McpSoftwarePoseEvaluator.evaluatePose(snapshot, poses9.get(i));
        }

        // Verify bit-exact match on sample pose
        assertRenderMeshesBitExact(
                McpSoftwarePoseEvaluator.evaluatePose(snapshot, poses49.get(17)),
                McpSoftwarePoseEvaluator.evaluatePose(warmupCompiled, poses49.get(17)));

        long uncompiled9Start = System.nanoTime();
        int sink = 0;
        for (Map<String, Float> p : poses9) {
            sink += McpSoftwarePoseEvaluator.evaluatePose(snapshot, p).size();
        }
        long uncompiled9Ns = System.nanoTime() - uncompiled9Start;

        long compiled9Start = System.nanoTime();
        var compiled9 = McpSoftwarePoseEvaluator.compile(snapshot);
        for (Map<String, Float> p : poses9) {
            sink += McpSoftwarePoseEvaluator.evaluatePose(compiled9, p).size();
        }
        long compiled9Ns = System.nanoTime() - compiled9Start;

        long uncompiled49Start = System.nanoTime();
        for (Map<String, Float> p : poses49) {
            sink += McpSoftwarePoseEvaluator.evaluatePose(snapshot, p).size();
        }
        long uncompiled49Ns = System.nanoTime() - uncompiled49Start;

        long compiled49Start = System.nanoTime();
        var compiled49 = McpSoftwarePoseEvaluator.compile(snapshot);
        for (Map<String, Float> p : poses49) {
            sink += McpSoftwarePoseEvaluator.evaluatePose(compiled49, p).size();
        }
        long compiled49Ns = System.nanoTime() - compiled49Start;

        assertTrue(sink > 0);
        assertTrue(
                compiled49Ns < uncompiled49Ns,
                String.format(
                        "Expected compiled 49-pose scan (%.2f ms) to beat per-pose compile (%.2f ms); "
                                + "9-pose: compiled=%.2f ms vs uncompiled=%.2f ms",
                        compiled49Ns / 1e6, uncompiled49Ns / 1e6, compiled9Ns / 1e6, uncompiled9Ns / 1e6));
    }

    @Test
    void captureSnapshotOpensReadScopeAndRespectsRequestedBindingParameterIds() {
        final int paramCount = 100;
        final AtomicInteger totalBindingReads = new AtomicInteger();
        final List<String> readBindingIds = new ArrayList<>();
        final List<Parameter> params = new ArrayList<>(paramCount);
        for (int i = 0; i < paramCount; i++) {
            final String id = "P" + i;
            final String guid = "guid-p" + i;
            params.add(proxy(Parameter.class, (m, a) -> switch (m) {
                case "id" -> new ParameterId(id);
                case "guid" -> guid;
                case "getMinimumValue" -> -1f;
                case "getMaximumValue" -> 1f;
                case "getDefaultValue" -> 0f;
                case "getValue" -> 0f;
                case "repeat" -> Optional.of(false);
                case "keyValues" -> floats(-1f, 0f, 1f);
                case "getParameterBindings" -> {
                    totalBindingReads.incrementAndGet();
                    readBindingIds.add(id);
                    yield List.of(new ParameterBinding(
                            ParameterBindingTarget.artMesh(new ArtMeshId("mesh-0")),
                            new ParameterId(id),
                            ParameterBindingFamily.KEYFORM_GRID,
                            List.of(
                                    new ParameterBindingPoint(new ParameterBindingPointId(id + ":0"), -1f),
                                    new ParameterBindingPoint(new ParameterBindingPointId(id + ":1"), 1f))));
                }
                default -> throw new UnsupportedOperationException(m);
            }));
        }

        final var axis0 =
                new ArtMeshAuthoringSnapshot.Axis("guid-p0", new ParameterId("P0"), -1f, 0f, 1f, List.of(-1f, 1f));
        final var forms = List.of(
                new ArtMeshAuthoringSnapshot.Form("f0", quad(100f, 100f, 300f, 300f), 500, Optional.of(1f)),
                new ArtMeshAuthoringSnapshot.Form("f1", quad(500f, 100f, 700f, 300f), 500, Optional.of(1f)));
        final var cells = List.of(
                new ArtMeshAuthoringSnapshot.Cell(
                        "f0", List.of(new ArtMeshAuthoringSnapshot.Coordinate("guid-p0", -1f))),
                new ArtMeshAuthoringSnapshot.Cell(
                        "f1", List.of(new ArtMeshAuthoringSnapshot.Coordinate("guid-p0", 1f))));
        final var mesh = mockQuadArtMesh("mesh-0", null, List.of(axis0), cells, forms, 0xff224466, List.of());

        final var env = new TestEnv(params, List.of(), List.of(mesh));

        // 1. Full binding capture (3-arg legacy overload) reads all 100 parameters.
        final var fullSnap = McpSoftwarePoseEvaluator.captureSnapshot(env.facade, env.render, null);
        assertEquals(paramCount, totalBindingReads.get());

        // 2. Empty set (pose_grid path) invokes getParameterBindings() 0 times and produces bit-exact evaluation.
        totalBindingReads.set(0);
        readBindingIds.clear();
        final var poseGridSnap = McpSoftwarePoseEvaluator.captureSnapshot(env.facade, env.render, null, Set.of());
        assertEquals(0, totalBindingReads.get());
        assertRenderMeshesBitExact(
                McpSoftwarePoseEvaluator.evaluatePose(fullSnap, Map.of("P0", 0.5f)),
                McpSoftwarePoseEvaluator.evaluatePose(poseGridSnap, Map.of("P0", 0.5f)));

        // 3. Targeted 2-axis set (interpolation path) invokes getParameterBindings() only for requested axes.
        totalBindingReads.set(0);
        readBindingIds.clear();
        final var interpSnap =
                McpSoftwarePoseEvaluator.captureSnapshot(env.facade, env.render, null, Set.of("P0", "P1"));
        assertEquals(2, totalBindingReads.get());
        assertEquals(List.of("P0", "P1"), readBindingIds);
        assertTrue(interpSnap.parametersById().get("P0").bindingsKnown());
        assertTrue(interpSnap.parametersById().get("P1").bindingsKnown());
        assertFalse(interpSnap.parametersById().get("P2").bindingsKnown());
        assertEquals(
                fullSnap.parametersById().get("P0").bindings(),
                interpSnap.parametersById().get("P0").bindings());
        assertEquals(
                fullSnap.parametersById().get("P1").bindings(),
                interpSnap.parametersById().get("P1").bindings());
    }

    private static List<Map<String, Float>> gridPoses(int side) {
        List<Map<String, Float>> poses = new ArrayList<>(side * side);
        for (int xi = 0; xi < side; xi++) {
            float x = -1f + 2f * xi / (side - 1);
            for (int yi = 0; yi < side; yi++) {
                float y = -1f + 2f * yi / (side - 1);
                poses.add(Map.of("X", x, "Y", y));
            }
        }
        return poses;
    }

    private static void assertRenderMeshesBitExact(
            List<McpMeshRasterizer.RenderMesh> expected, List<McpMeshRasterizer.RenderMesh> actual) {
        assertEquals(expected.size(), actual.size());
        for (int i = 0; i < expected.size(); i++) {
            var e = expected.get(i);
            var a = actual.get(i);
            assertEquals(e.id(), a.id());
            assertEquals(e.drawOrder(), a.drawOrder());
            assertEquals(e.stableOrder(), a.stableOrder());
            assertEquals(e.visibleInHierarchy(), a.visibleInHierarchy());
            assertEquals(Float.floatToRawIntBits(e.opacity()), Float.floatToRawIntBits(a.opacity()));
            assertEquals(e.multiplyColor(), a.multiplyColor());
            assertEquals(e.screenColor(), a.screenColor());
            assertEquals(e.positions().length, a.positions().length);
            for (int v = 0; v < e.positions().length; v++) {
                assertEquals(
                        Float.floatToRawIntBits(e.positions()[v]),
                        Float.floatToRawIntBits(a.positions()[v]),
                        "vertex bit mismatch at mesh " + e.id() + " index " + v);
            }
        }
    }

    private static TexturePixels solidTexture(int w, int h, int argb) {
        int[] pixels = new int[w * h];
        Arrays.fill(pixels, argb);
        return new TexturePixels(w, h, pixels);
    }

    private static Drawable countingQuadArtMesh(
            String id, boolean visible, List<Point2> pos, TexturePixels texture, AtomicInteger reads) {
        float[] uvs = {0f, 0f, 1f, 0f, 1f, 1f, 0f, 1f};
        int[] indices = {0, 1, 2, 0, 2, 3};
        float[] baseVerts = {
            pos.get(0).x(), pos.get(0).y(),
            pos.get(1).x(), pos.get(1).y(),
            pos.get(2).x(), pos.get(2).y(),
            pos.get(3).x(), pos.get(3).y()
        };
        return proxy(Drawable.class, (m, a) -> switch (m) {
            case "id" -> new ArtMeshId(id);
            case "name" -> id;
            case "parentDeformerId" -> Optional.empty();
            case "drawOrder", "getDrawOrder" -> 500;
            case "getOpacity" -> 1.0f;
            case "visibleInHierarchy", "visible" -> visible;
            case "blendMode" -> BlendMode.NORMAL;
            case "multiplyColor", "screenColor" -> null;
            case "maskIds" -> List.of();
            case "texturePixels" -> {
                reads.incrementAndGet();
                yield Optional.of(texture);
            }
            case "vertexUvs" -> floats(uvs);
            case "indices" -> ints(indices);
            case "vertexPositions" -> floats(baseVerts);
            case "authoringSnapshot" -> null;
            default -> throw new UnsupportedOperationException(m);
        });
    }

    private static final class TestEnv {
        boolean bumpHistoryOnEveryRead;
        final AtomicInteger historyRev = new AtomicInteger(1);
        final CubismFacade facade;
        final McpRenderDomain render;

        TestEnv(List<Parameter> params, List<Deformer> deformers, List<Drawable> drawables) {
            this(params, deformers, drawables, null);
        }

        TestEnv(
                List<Parameter> params,
                List<Deformer> deformers,
                List<Drawable> drawables,
                Map<String, String> atlasByMesh) {
            var parametersObj = proxy(Parameters.class, (m, a) -> {
                if ("all".equals(m)) return params;
                throw new UnsupportedOperationException(m);
            });
            var deformersObj = proxy(Deformers.class, (m, a) -> {
                if ("all".equals(m)) return deformers;
                throw new UnsupportedOperationException(m);
            });
            var drawablesObj = proxy(Drawables.class, (m, a) -> {
                if ("all".equals(m)) return drawables;
                throw new UnsupportedOperationException(m);
            });
            var canvasObj = proxy(Canvas.class, (m, a) -> switch (m) {
                case "widthPixels" -> 1000.0f;
                case "heightPixels" -> 1000.0f;
                default -> throw new UnsupportedOperationException(m);
            });
            final ModelTextures texturesObj = atlasByMesh == null
                    ? null
                    : proxy(ModelTextures.class, (m, a) -> switch (m) {
                        case "textureInput" -> {
                            final ArtMeshId id = (ArtMeshId) a[0];
                            final String atlas = atlasByMesh.get(id.value());
                            yield atlas == null
                                    ? Optional.empty()
                                    : Optional.of(new ArtMeshTextureInput(
                                            id,
                                            new ModelId("model-eval-test"),
                                            1L,
                                            ArtMeshTextureInput.Kind.TEXTURE_ATLAS_REGION,
                                            Optional.empty(),
                                            Optional.of(new TextureAtlasId(atlas))));
                        }
                        default -> throw new UnsupportedOperationException(m);
                    });
            var model = proxy(CubismModel.class, (m, a) -> switch (m) {
                case "id" -> new ModelId("model-eval-test");
                case "parameters" -> parametersObj;
                case "deformers" -> deformersObj;
                case "drawables" -> drawablesObj;
                case "canvas" -> canvasObj;
                case "textures" -> {
                    if (texturesObj == null) {
                        throw new UnsupportedOperationException(m);
                    }
                    yield texturesObj;
                }
                default -> throw new UnsupportedOperationException(m);
            });
            var snap = new ModelSnapshot("model-eval-test", "Model", List.of(), List.of(), List.of(), List.of());
            this.facade = proxy(CubismFacade.class, (m, a) -> switch (m) {
                case "activeModelDocument" ->
                    Optional.of(
                            new DocumentSnapshot("doc-1", "Model", "model.cmo3", Optional.empty(), Optional.of(snap)));
                case "activeModel" -> Optional.of(snap);
                case "model" -> (CubismModelAccess) () -> model;
                case "history" ->
                    proxy(CubismHistory.class, (n, b) -> {
                        int rev = bumpHistoryOnEveryRead ? historyRev.incrementAndGet() : historyRev.get();
                        return new HistorySnapshot(
                                HistorySnapshot.Availability.AVAILABLE,
                                1,
                                rev,
                                0,
                                List.of(),
                                false,
                                false,
                                "doc-bind",
                                "mgr-bind");
                    });
                default -> throw new UnsupportedOperationException(m);
            });
            var execution = new McpExecutionBridge(FakeDirectUiScheduler.immediateWithUnsupportedLater());
            this.render = new McpRenderDomain(facade, execution);
        }
    }

    @SuppressWarnings("unchecked")
    private static <T> T proxy(Class<T> type, BiFunction<String, Object[], Object> body) {
        return (T) Proxy.newProxyInstance(
                type.getClassLoader(), new Class<?>[] {type}, (o, m, a) -> body.apply(m.getName(), a));
    }
}
