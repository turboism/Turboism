package dev.turboism.plugin.mcp;

import static org.junit.jupiter.api.Assertions.*;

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
        var crop = new McpRenderDomain.Crop(0, 0, 100, 100);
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
        final var crop = new McpRenderDomain.Crop(0, 0, 64, 64);
        final BufferedImage dedupImg = McpSoftwarePoseEvaluator.renderPose(dedupSnapshot, Map.of(), 64, 64, crop);
        final BufferedImage fallbackImg = McpSoftwarePoseEvaluator.renderPose(fallbackSnapshot, Map.of(), 64, 64, crop);
        for (int y = 0; y < 64; y++) {
            for (int x = 0; x < 64; x++) {
                assertEquals(
                        fallbackImg.getRGB(x, y), dedupImg.getRGB(x, y), "pixel mismatch at (" + x + "," + y + ")");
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
