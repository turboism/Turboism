package dev.turboism.plugin.mcp;

import static org.junit.jupiter.api.Assertions.*;

import dev.turboism.sdk.cubism.model.Point2;
import java.awt.Color;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import javax.imageio.ImageIO;
import org.junit.jupiter.api.Test;

final class McpHead3dTest {

    private static final McpHead3dProjector.Landmarks TEST_LANDMARKS =
            new McpHead3dProjector.Landmarks(3000.0, 520.0, 1650.0, 2180.0, 2500.0, 6.0);

    @Test
    void builtInPresetsHaveValidAnatomicalProportions() {
        for (String name :
                List.of(McpHead3dMesh.PRESET_STANDARD, McpHead3dMesh.PRESET_CHIBI, McpHead3dMesh.PRESET_SHARP)) {
            final McpHead3dMesh mesh = McpHead3dMesh.preset(name);
            assertTrue(mesh.vertexCount() > 500, name);
            assertTrue(mesh.triangleCount() > 900, name);
            assertTrue(mesh.faceHalfWidth() > 0.4, name);
            assertTrue(mesh.crownY() < mesh.eyeY(), name);
            assertTrue(mesh.eyeY() < mesh.chinY(), name);
            assertTrue(mesh.chinY() < mesh.neckBaseY(), name);
        }
    }

    @Test
    void objAndGlbParsersNormalizeCustom3dHeadMeshes() {
        final String obj = """
                # Simple custom head pyramid
                v -1.0  1.5  0.0
                v  1.0  1.5  0.0
                v  0.0 -1.5  0.8
                v  0.0  0.0 -0.8
                f 1 2 3
                f 2 4 3
                f 4 1 3
                f 1 4 2
                """;
        final McpHead3dMesh fromObj = McpHead3dMesh.parseObj(obj.getBytes(StandardCharsets.UTF_8), true, 0.0);
        assertEquals(4, fromObj.vertexCount());
        assertEquals(4, fromObj.triangleCount());
        assertTrue(fromObj.crownY() < fromObj.chinY());

        final byte[] glb = buildMinimalGlb();
        final McpHead3dMesh fromGlb = McpHead3dMesh.parseGlb(glb, true, 0.0);
        assertEquals(4, fromGlb.vertexCount());
        assertEquals(2, fromGlb.triangleCount());
        assertEquals("custom_glb", fromGlb.sourceLabel());
    }

    @Test
    void projectorProducesFoldFreeForeshortenedFacePinnedNeckAndStableBackHair() {
        final McpHead3dProjector projector =
                new McpHead3dProjector(McpHead3dMesh.preset(McpHead3dMesh.PRESET_STANDARD), TEST_LANDMARKS);
        final int grid = 5;
        final List<Point2> faceCage = new ArrayList<>();
        for (int r = 0; r < grid; r++) {
            final float y = (float) (1120.0 + r * (2220.0 - 1120.0) / (grid - 1));
            for (int c = 0; c < grid; c++) {
                final float x = (float) (2420.0 + c * (3580.0 - 2420.0) / (grid - 1));
                faceCage.add(new Point2(x, y));
            }
        }
        final List<Point2> turnedRight =
                projector.projectCanvasPoints(faceCage, McpHead3dProjector.LAYER_FACE, 26.0, 20.0, 0.0, 1.0);
        final List<Point2> turnedLeft =
                projector.projectCanvasPoints(faceCage, McpHead3dProjector.LAYER_FACE, -26.0, 20.0, 0.0, 1.0);

        for (int r = 0; r < grid; r++) {
            for (int c = 0; c < grid - 1; c++) {
                assertTrue(
                        turnedRight.get(r * grid + c + 1).x()
                                > turnedRight.get(r * grid + c).x(),
                        "Row " + r + " must remain strictly monotonic in X");
            }
        }
        for (int c = 0; c < grid; c++) {
            for (int r = 0; r < grid - 1; r++) {
                assertTrue(
                        turnedRight.get((r + 1) * grid + c).y()
                                > turnedRight.get(r * grid + c).y(),
                        "Column " + c + " must remain strictly monotonic in Y");
            }
        }
        // Horizontal mirror symmetry between +26 deg and -26 deg yaw.
        for (int r = 0; r < grid; r++) {
            for (int c = 0; c < grid; c++) {
                final Point2 rp = turnedRight.get(r * grid + c);
                final Point2 lp = turnedLeft.get(r * grid + (grid - 1 - c));
                assertEquals(TEST_LANDMARKS.centerX() * 2.0 - rp.x(), lp.x(), 1.5);
                assertEquals(rp.y(), lp.y(), 1.5);
            }
        }
        final Map<String, Object> metrics = projector.poseMetrics(McpHead3dProjector.DEFAULT_YAW_DEG, 0.0, 0.0);
        final double ratio = ((Number) metrics.get("farToNearHalfRatio")).doubleValue();
        assertTrue(ratio > 0.48 && ratio < 0.78, "Expected realistic 3/4 foreshortening ratio, got " + ratio);

        // Neck collar pinned at neckBaseY while upper neck tracks the head-neck joint.
        final List<Point2> neckPts =
                List.of(new Point2(3000F, 2120F), new Point2(3000F, 2500F), new Point2(3000F, 2650F));
        final List<Point2> neckUp =
                projector.projectCanvasPoints(neckPts, McpHead3dProjector.LAYER_NECK, 26.0, 20.0, 0.0, 1.0);
        assertEquals(3000F, neckUp.get(1).x(), 1e-3F);
        assertEquals(2500F, neckUp.get(1).y(), 1e-3F);
        assertEquals(2650F, neckUp.get(2).y(), 1e-3F);
        assertTrue(Math.abs(neckUp.get(0).x() - 3000F) > 2.0F);

        // Back hair crown stays restrained on pitch down instead of ballooning upward.
        final List<Point2> crownPt = List.of(new Point2(3000F, 1200F));
        final List<Point2> crownDown =
                projector.projectCanvasPoints(crownPt, McpHead3dProjector.LAYER_HAIR_BACK, 0.0, -20.0, 0.0, 1.0);
        assertTrue(
                crownDown.get(0).y() >= 1150F,
                "Crown must not lift steeply on pitch down: " + crownDown.get(0).y());
    }

    @Test
    void rendererProducesOverlaySideBySideAndReferenceOnlyPngs() throws Exception {
        final BufferedImage blank = new BufferedImage(128, 128, BufferedImage.TYPE_INT_ARGB);
        blank.setRGB(64, 64, Color.WHITE.getRGB());
        final ByteArrayOutputStream baos = new ByteArrayOutputStream();
        assertTrue(ImageIO.write(blank, "png", baos));
        final byte[] basePng = baos.toByteArray();

        final Map<String, Object> landmarksMap = Map.of(
                "centerX", 3000.0,
                "faceHalfWidth", 520.0,
                "eyeY", 1650.0,
                "chinY", 2180.0,
                "neckBaseY", 2500.0);
        final McpRenderDomain.Crop crop = new McpRenderDomain.Crop(0, 0, 128, 128);
        final Map<String, Float> pose = Map.of("ParamAngleX", 30.0F, "ParamAngleY", -30.0F);

        for (String mode : List.of(
                McpHead3dRenderer.MODE_OVERLAY,
                McpHead3dRenderer.MODE_SIDE_BY_SIDE,
                McpHead3dRenderer.MODE_REFERENCE_ONLY)) {
            final McpHead3dRenderer.Config cfg = McpHead3dRenderer.parseConfig(
                    Map.of("preset", McpHead3dMesh.PRESET_STANDARD, "mode", mode, "landmarks", landmarksMap),
                    "sess-1",
                    McpHead3dLibrary.presetsOnly(),
                    6000.0,
                    8000.0);
            final byte[] out = McpHead3dRenderer.compositePosePng(basePng, cfg, 128, 128, crop, pose);
            final BufferedImage img = ImageIO.read(new ByteArrayInputStream(out));
            assertNotNull(img);
            assertEquals(McpHead3dRenderer.MODE_SIDE_BY_SIDE.equals(mode) ? 256 : 128, img.getWidth());
            assertEquals(128, img.getHeight());
            final Map<String, Object> metrics = McpHead3dRenderer.poseMetrics(cfg, pose);
            assertEquals(mode, metrics.get("mode"));
        }
    }

    @Test
    void libraryRegistersResolvesAndDropsSessionCustomMeshes() {
        final McpHead3dLibrary lib = McpHead3dLibrary.presetsOnly();
        final McpHead3dMesh custom = McpHead3dMesh.parseGlb(buildMinimalGlb(), true, 0.0);
        final String refId = lib.register("session-a", custom);
        assertSame(custom, lib.resolve("session-a", Map.of("referenceId", refId)));
        assertThrows(
                java.util.NoSuchElementException.class, () -> lib.resolve("session-b", Map.of("referenceId", refId)));
        lib.dropSession("session-a");
        assertThrows(
                java.util.NoSuchElementException.class, () -> lib.resolve("session-a", Map.of("referenceId", refId)));
    }

    private static byte[] buildMinimalGlb() {
        final float[] verts = {-1.0F, 1.0F, 0.2F, 1.0F, 1.0F, 0.2F, 0.0F, -1.0F, 0.6F, 0.0F, 0.0F, -0.8F};
        final short[] indices = {0, 1, 2, 1, 3, 2};
        final int vertBytes = verts.length * 4;
        final int idxBytes = indices.length * 2;
        final int binLen = ((vertBytes + idxBytes + 3) / 4) * 4;
        final ByteBuffer bin = ByteBuffer.allocate(binLen).order(ByteOrder.LITTLE_ENDIAN);
        for (float v : verts) bin.putFloat(v);
        for (short s : indices) bin.putShort(s);

        final String jsonStr = "{"
                + "\"asset\":{\"version\":\"2.0\"},"
                + "\"bufferViews\":["
                + "{\"buffer\":0,\"byteOffset\":0,\"byteLength\":" + vertBytes + "},"
                + "{\"buffer\":0,\"byteOffset\":" + vertBytes + ",\"byteLength\":" + idxBytes + "}"
                + "],"
                + "\"accessors\":["
                + "{\"bufferView\":0,\"componentType\":5126,\"count\":4,\"type\":\"VEC3\"},"
                + "{\"bufferView\":1,\"componentType\":5123,\"count\":6,\"type\":\"SCALAR\"}"
                + "],"
                + "\"meshes\":[{\"primitives\":[{\"attributes\":{\"POSITION\":0},\"indices\":1}]}]"
                + "}";
        final byte[] rawJson = jsonStr.getBytes(StandardCharsets.UTF_8);
        final int jsonLen = ((rawJson.length + 3) / 4) * 4;
        final byte[] paddedJson = new byte[jsonLen];
        System.arraycopy(rawJson, 0, paddedJson, 0, rawJson.length);
        for (int i = rawJson.length; i < jsonLen; i++) paddedJson[i] = 0x20;

        final int totalLen = 12 + 8 + jsonLen + 8 + binLen;
        final ByteBuffer glb = ByteBuffer.allocate(totalLen).order(ByteOrder.LITTLE_ENDIAN);
        glb.putInt(0x46546C67);
        glb.putInt(2);
        glb.putInt(totalLen);
        glb.putInt(jsonLen);
        glb.putInt(0x4E4F534A);
        glb.put(paddedJson);
        glb.putInt(binLen);
        glb.putInt(0x004E4942);
        glb.put(bin.array());
        return glb.array();
    }
}
