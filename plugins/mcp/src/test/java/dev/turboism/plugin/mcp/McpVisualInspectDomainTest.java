package dev.turboism.plugin.mcp;

import static org.junit.jupiter.api.Assertions.*;

import dev.turboism.sdk.cubism.CubismFacade;
import dev.turboism.sdk.cubism.DocumentSnapshot;
import dev.turboism.sdk.cubism.ModelSnapshot;
import dev.turboism.sdk.cubism.history.HistorySnapshot;
import dev.turboism.sdk.cubism.id.ArtMeshId;
import dev.turboism.sdk.cubism.id.DeformerId;
import dev.turboism.sdk.cubism.id.ModelId;
import dev.turboism.sdk.cubism.id.TextureAtlasId;
import dev.turboism.sdk.cubism.model.*;
import dev.turboism.test.ui.FakeDirectUiScheduler;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.lang.reflect.Proxy;
import java.util.*;
import java.util.function.BiFunction;
import javax.imageio.ImageIO;
import org.junit.jupiter.api.Test;

final class McpVisualInspectDomainTest {
    @Test
    void isolatedInterpolationKeepsTheSameViewportAcrossParentAndChildPoses() {
        var f = new Fixture();
        var scope = Set.of(new ParameterBindingTarget(ParameterBindingTargetType.WARP_DEFORMER, "arm_root"));
        var sequence = new McpInterpolationIsolation(f.model, scope, 2);
        sequence.capture(f.model);
        f.drawables.put(
                "mesh_hand",
                f.drawable(
                        "mesh_hand",
                        "Hand",
                        "hand_rot",
                        200,
                        1f,
                        true,
                        new float[] {1, -.5f, 2, -.5f, 2, .5f, 1, .5f},
                        new float[] {.55f, 0, 1, 0, 1, 1, .55f, 1},
                        new int[] {0, 1, 2, 0, 2, 3}));
        sequence.capture(f.model);
        var frames = sequence.render(120, 0);
        var start = frames.get(0);
        var end = frames.get(1);
        assertEquals(start.getWidth(), end.getWidth());
        assertEquals(start.getHeight(), end.getHeight());
        int y = start.getHeight() / 2;
        assertEquals(0, start.getRGB(100, y));
        assertEquals(start.getRGB(40, y), end.getRGB(100, y));
        assertNotEquals(start.getRGB(40, y), end.getRGB(40, y));
    }

    @Test
    void rendersArtMeshTextureWithMaskAndDeformedMode() throws Exception {
        final Fixture fixture = new Fixture();
        final Map<String, Object> texResult = fixture.tools.call(
                McpVisualInspectDomain.ART_MESH,
                Map.of("artMeshId", "mesh_upper", "mode", "texture", "maxDimension", 64, "padding", 4));
        assertEquals(false, texResult.get("isError"), texResult.toString());
        final Map<?, ?> payload = (Map<?, ?>) texResult.get("structuredContent");
        assertEquals(true, payload.get("ok"));
        assertEquals("mesh_upper", payload.get("artMeshId"));
        assertEquals("Upper Arm", payload.get("name"));
        assertEquals("TEXTURE_ATLAS_REGION", payload.get("textureSourceKind"));
        assertEquals("atlas-0", payload.get("textureAtlasId"));

        final BufferedImage texImage = decodePng(texResult);
        assertEquals(payload.get("width"), texImage.getWidth());
        assertEquals(payload.get("height"), texImage.getHeight());
        // Center pixel of mesh_upper's red quadrant must be opaque red.
        final int centerArgb = texImage.getRGB(texImage.getWidth() / 2, texImage.getHeight() / 2);
        assertTrue(((centerArgb >>> 24) & 0xFF) > 200, "masked mesh interior must be opaque");
        assertTrue(((centerArgb >>> 16) & 0xFF) > 200, "mesh_upper samples red quadrant");
        assertTrue((centerArgb & 0xFF) < 40, "mesh_upper must not sample blue quadrant");

        final Map<String, Object> deformedResult = fixture.tools.call(
                McpVisualInspectDomain.ART_MESH,
                Map.of("artMeshId", "mesh_upper", "mode", "deformed", "maxDimension", 64, "padding", 4));
        assertEquals(false, deformedResult.get("isError"), deformedResult.toString());
        final Map<?, ?> deformedPayload = (Map<?, ?>) deformedResult.get("structuredContent");
        assertEquals("deformed", deformedPayload.get("mode"));
        assertNotNull(deformedPayload.get("modelToPixelTransform"));
        assertNotNull(decodePng(deformedResult));
    }

    @Test
    void rendersTextureAtlasAndRejectsWhenModelHasNoAtlas() throws Exception {
        final Fixture fixture = new Fixture();
        final Map<String, Object> result = fixture.tools.call(
                McpVisualInspectDomain.TEXTURE_ATLAS,
                Map.of("atlasId", "atlas-0", "maxDimension", 16, "showMeshBounds", true));
        assertEquals(false, result.get("isError"), result.toString());
        final Map<?, ?> payload = (Map<?, ?>) result.get("structuredContent");
        assertEquals("atlas-0", payload.get("atlasId"));
        assertEquals(3, payload.get("meshCount"));
        final BufferedImage atlasImage = decodePng(result);
        assertEquals(16, atlasImage.getWidth());
        assertEquals(16, atlasImage.getHeight());

        fixture.atlases = List.of();
        final Map<String, Object> empty = fixture.tools.call(McpVisualInspectDomain.TEXTURE_ATLAS, Map.of());
        assertEquals(true, empty.get("isError"));
        assertEquals(
                "NO_TEXTURE_ATLAS",
                ((Map<?, ?>) ((Map<?, ?>) empty.get("structuredContent")).get("error")).get("code"));
    }

    @Test
    void rendersDeformerSubtreeInCurrentKeyframeDrawOrderAndHonorsVisibility() throws Exception {
        final Fixture fixture = new Fixture();
        final Map<String, Object> result = fixture.tools.call(
                McpVisualInspectDomain.DEFORMER,
                Map.of("deformerId", "arm_root", "maxDimension", 128, "padding", 8, "showBounds", true));
        assertEquals(false, result.get("isError"), result.toString());
        final Map<?, ?> payload = (Map<?, ?>) result.get("structuredContent");
        assertEquals("arm_root", payload.get("deformerId"));
        assertEquals("warp_deformer", payload.get("deformerKind"));
        assertEquals(List.of("hand_rot"), payload.get("childDeformerIds"));
        assertEquals(3, payload.get("matchedMeshCount"));
        assertEquals(2, payload.get("renderedMeshCount"));
        assertEquals(1, payload.get("skippedHiddenCount"));
        assertNotNull(payload.get("modelToPixelTransform"));

        final List<?> meshes = (List<?>) payload.get("meshes");
        assertEquals(2, meshes.size());
        assertEquals("mesh_upper", ((Map<?, ?>) meshes.get(0)).get("id"));
        assertEquals("mesh_hand", ((Map<?, ?>) meshes.get(1)).get("id"));
        assertEquals(1, ((Map<?, ?>) meshes.get(0)).get("overlayIndex"));
        assertEquals(2, ((Map<?, ?>) meshes.get(1)).get("overlayIndex"));

        final BufferedImage composite = decodePng(result);
        // Overlap center (model 0,0) has mesh_hand (drawOrder=200, blue) over mesh_upper (drawOrder=100, red).
        final int overlapArgb = composite.getRGB(composite.getWidth() / 2, composite.getHeight() / 2);
        assertTrue((overlapArgb & 0xFF) > 180, "higher drawOrder blue mesh must win in overlap");
        assertTrue(((overlapArgb >>> 16) & 0xFF) < 60, "lower drawOrder red mesh must be occluded in overlap");

        final Map<String, Object> withHidden = fixture.tools.call(
                McpVisualInspectDomain.DEFORMER,
                Map.of("deformerId", "arm_root", "includeHidden", true, "includeChildDeformers", false));
        assertEquals(false, withHidden.get("isError"), withHidden.toString());
        final Map<?, ?> hiddenPayload = (Map<?, ?>) withHidden.get("structuredContent");
        assertEquals(List.of(), hiddenPayload.get("childDeformerIds"));
        assertEquals(2, hiddenPayload.get("renderedMeshCount"));
    }

    private static BufferedImage decodePng(final Map<String, Object> envelope) throws Exception {
        final List<?> content = (List<?>) envelope.get("content");
        assertEquals(2, content.size(), "expected text + image content blocks");
        final Map<?, ?> imageBlock = (Map<?, ?>) content.get(1);
        assertEquals("image", imageBlock.get("type"));
        assertEquals("image/png", imageBlock.get("mimeType"));
        final byte[] png = Base64.getDecoder().decode((String) imageBlock.get("data"));
        final BufferedImage image = ImageIO.read(new ByteArrayInputStream(png));
        assertNotNull(image);
        return image;
    }

    private static final class Fixture {
        final CubismModel model;
        final TexturePixels atlasRaster;
        final Map<String, Drawable> drawables = new LinkedHashMap<>();
        final Map<String, Deformer> deformers = new LinkedHashMap<>();
        List<AtlasTexture> atlases;
        final McpToolCatalog tools;

        Fixture() {
            final int size = 32;
            final int[] argb = new int[size * size];
            for (int y = 0; y < size; y++) {
                for (int x = 0; x < size; x++) {
                    // Left half = opaque red, right half = opaque blue.
                    argb[y * size + x] = x < size / 2 ? 0xFFFF2020 : 0xFF2040FF;
                }
            }
            this.atlasRaster = new TexturePixels(size, size, argb);
            this.atlases = List.of(proxy(AtlasTexture.class, (m, a) -> switch (m) {
                case "id" -> new TextureAtlasId("atlas-0");
                case "name" -> "texture_00";
                case "width" -> size;
                case "height" -> size;
                case "atlasVersion" -> 1;
                case "modelImageCount" -> 2;
                default -> throw new AssertionError(m);
            }));

            deformers.put("arm_root", deformer("arm_root", "Arm Root", null, WarpDeformer.class));
            deformers.put("hand_rot", deformer("hand_rot", "Hand Rotation", "arm_root", RotationDeformer.class));

            // mesh_upper: covers [-1..1, -1..1], red left half of atlas, drawOrder 100
            drawables.put(
                    "mesh_upper",
                    drawable(
                            "mesh_upper",
                            "Upper Arm",
                            "arm_root",
                            100,
                            1.0F,
                            true,
                            new float[] {-1, -1, 1, -1, 1, 1, -1, 1},
                            new float[] {0.0F, 0.0F, 0.45F, 0.0F, 0.45F, 1.0F, 0.0F, 1.0F},
                            new int[] {0, 1, 2, 0, 2, 3}));
            // mesh_hand: covers [-0.5..0.5, -0.5..0.5] overlapping center, blue right half of atlas, drawOrder 200
            drawables.put(
                    "mesh_hand",
                    drawable(
                            "mesh_hand",
                            "Hand",
                            "hand_rot",
                            200,
                            1.0F,
                            true,
                            new float[] {-0.5F, -0.5F, 0.5F, -0.5F, 0.5F, 0.5F, -0.5F, 0.5F},
                            new float[] {0.55F, 0.0F, 1.0F, 0.0F, 1.0F, 1.0F, 0.55F, 1.0F},
                            new int[] {0, 1, 2, 0, 2, 3}));
            // mesh_hidden: under arm_root but hidden
            drawables.put(
                    "mesh_hidden",
                    drawable(
                            "mesh_hidden",
                            "Hidden Sleeve",
                            "arm_root",
                            50,
                            1.0F,
                            false,
                            new float[] {-1, -1, 0, -1, 0, 0, -1, 0},
                            new float[] {0.0F, 0.0F, 0.45F, 0.0F, 0.45F, 1.0F, 0.0F, 1.0F},
                            new int[] {0, 1, 2, 0, 2, 3}));

            final ModelTextures textures = proxy(ModelTextures.class, (m, a) -> switch (m) {
                case "textureAtlases" -> atlases;
                case "textureInput" -> {
                    final ArtMeshId id = (ArtMeshId) a[0];
                    if (atlases.isEmpty()) {
                        yield Optional.empty();
                    }
                    yield Optional.of(new ArtMeshTextureInput(
                            id,
                            new ModelId("model"),
                            1L,
                            ArtMeshTextureInput.Kind.TEXTURE_ATLAS_REGION,
                            Optional.empty(),
                            Optional.of(new TextureAtlasId("atlas-0"))));
                }
                default -> throw new AssertionError("Unexpected ModelTextures call: " + m);
            });

            model = proxy(CubismModel.class, (m, a) -> switch (m) {
                case "id" -> new ModelId("model");
                case "parameters" -> proxy(Parameters.class, (pm, pa) -> List.of());
                case "textures" -> textures;
                case "drawables" ->
                    proxy(Drawables.class, (dm, da) -> switch (dm) {
                        case "all" -> List.copyOf(drawables.values());
                        case "find" -> {
                            final Drawable found = drawables.get(((ArtMeshId) da[0]).value());
                            if (found == null) throw new NoSuchElementException("missing mesh");
                            yield found;
                        }
                        default -> throw new AssertionError(dm);
                    });
                case "deformers" ->
                    proxy(Deformers.class, (dm, da) -> switch (dm) {
                        case "all" -> List.copyOf(deformers.values());
                        case "find" -> {
                            final Deformer found = deformers.get(((DeformerId) da[0]).value());
                            if (found == null) throw new NoSuchElementException("missing deformer");
                            yield found;
                        }
                        default -> throw new AssertionError(dm);
                    });
                default -> throw new AssertionError("Unexpected CubismModel call: " + m);
            });

            final ModelSnapshot modelSnap =
                    new ModelSnapshot("model", "Model", List.of(), List.of(), List.of(), List.of());
            final DocumentSnapshot docSnap =
                    new DocumentSnapshot("doc", "Model", "Model.cmo3", Optional.empty(), Optional.of(modelSnap));
            final HistorySnapshot historySnap =
                    new HistorySnapshot(HistorySnapshot.Availability.AVAILABLE, 1, 1, 0, List.of(), false, false);

            final CubismFacade cubism = proxy(CubismFacade.class, (m, a) -> switch (m) {
                case "activeModelDocument" -> Optional.of(docSnap);
                case "activeModel" -> Optional.of(modelSnap);
                case "model" -> proxy(dev.turboism.sdk.cubism.model.CubismModelAccess.class, (mm, ma) -> model);
                case "history" -> proxy(dev.turboism.sdk.cubism.history.CubismHistory.class, (hm, ha) -> historySnap);
                default -> throw new AssertionError("Unexpected CubismFacade call: " + m);
            });

            final McpExecutionBridge execution =
                    new McpExecutionBridge(FakeDirectUiScheduler.immediateWithAssertionLater());
            final McpRenderDomain renderDomain = new McpRenderDomain(cubism, execution);
            this.tools = new McpVisualInspectDomain(cubism, execution, renderDomain).tools();
        }

        private Deformer deformer(
                final String id, final String name, final String parentId, final Class<? extends Deformer> type) {
            return proxy(type, (m, a) -> switch (m) {
                case "id" -> new DeformerId(id);
                case "name" -> name;
                case "parentDeformerId" -> parentId == null ? Optional.empty() : Optional.of(new DeformerId(parentId));
                default -> throw new AssertionError("Unexpected Deformer call: " + m);
            });
        }

        private Drawable drawable(
                final String id,
                final String name,
                final String parentDeformerId,
                final int drawOrder,
                final float opacity,
                final boolean visible,
                final float[] positions,
                final float[] uvs,
                final int[] indices) {
            return proxy(Drawable.class, (m, a) -> switch (m) {
                case "id" -> new ArtMeshId(id);
                case "name" -> name;
                case "guid" -> "guid-" + id;
                case "parentDeformerId" ->
                    parentDeformerId == null ? Optional.empty() : Optional.of(new DeformerId(parentDeformerId));
                case "drawOrder" -> drawOrder;
                case "getOpacity" -> opacity;
                case "visible", "visibleInHierarchy" -> visible;
                case "blendMode" -> BlendMode.NORMAL;
                case "multiplyColor" -> new Color(1, 1, 1, 1);
                case "screenColor" -> new Color(0, 0, 0, 1);
                case "textureIndex" -> 0;
                case "texturePixels" -> Optional.of(atlasRaster);
                case "vertexPositions" -> floatSeq(positions);
                case "vertexUvs" -> floatSeq(uvs);
                case "indices" -> intSeq(indices);
                default -> throw new AssertionError("Unexpected Drawable call: " + m);
            });
        }

        private static FloatSequence floatSeq(final float[] values) {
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

        private static IntSequence intSeq(final int[] values) {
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
        private static <T> T proxy(final Class<T> type, final BiFunction<String, Object[], Object> fn) {
            return (T) Proxy.newProxyInstance(
                    type.getClassLoader(), new Class<?>[] {type}, (p, m, a) -> fn.apply(m.getName(), a));
        }
    }
}
