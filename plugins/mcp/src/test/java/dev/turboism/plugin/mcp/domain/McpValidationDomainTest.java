package dev.turboism.plugin.mcp.domain;

import static org.junit.jupiter.api.Assertions.*;

import dev.turboism.plugin.mcp.support.McpJsonSchema;
import dev.turboism.plugin.mcp.transport.McpExecutionBridge;
import dev.turboism.sdk.cubism.id.ArtMeshId;
import dev.turboism.sdk.cubism.id.ModelId;
import dev.turboism.sdk.cubism.id.ModelImageId;
import dev.turboism.sdk.cubism.id.TextureAtlasId;
import dev.turboism.sdk.cubism.model.ArtMeshAuthoringSnapshot;
import dev.turboism.sdk.cubism.model.ArtMeshGeometry;
import dev.turboism.sdk.cubism.model.ArtMeshTextureInput;
import dev.turboism.sdk.cubism.model.CubismModel;
import dev.turboism.sdk.cubism.model.Drawable;
import dev.turboism.sdk.cubism.model.Drawables;
import dev.turboism.sdk.cubism.model.ModelTextures;
import dev.turboism.sdk.cubism.model.Point2;
import dev.turboism.sdk.cubism.model.TexturePixels;
import dev.turboism.test.ui.FakeDirectUiScheduler;
import java.lang.reflect.Proxy;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.NoSuchElementException;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.BiFunction;
import org.junit.jupiter.api.Test;

final class McpValidationDomainTest {

    private static final ModelId MODEL_ID = new ModelId("model-1");

    @Test
    void artMeshTextureCoverageOptInAndDefaultChecksPreserveBackwardCompatibility() {
        final int[] solid = new int[16 * 16];
        Arrays.fill(solid, 0xFFCC8844);
        final TexturePixels pixels = new TexturePixels(16, 16, solid);

        final Fixture f = new Fixture();
        final AtomicInteger pixelReads = new AtomicInteger();
        f.addMesh("mesh-ok", quad(0f, 0f, 1f, 1f), modelImage("mesh-ok", "img-1"), Optional.of(pixels), pixelReads);

        // Default checks for art_mesh preserve backward compatibility (no texture_coverage, no pixel reads)
        final Map<String, Object> defaults = f.call(Map.of("kind", "art_mesh", "objectIds", List.of("mesh-ok")));
        assertEquals(true, defaults.get("ok"), defaults.toString());
        assertEquals(List.of("geometry", "continuity"), defaults.get("checks"));
        assertEquals("PASS", defaults.get("verdict"));
        assertEquals(0, pixelReads.get());
        final Map<?, ?> defaultRow = (Map<?, ?>) ((List<?>) defaults.get("results")).get(0);
        assertFalse(defaultRow.containsKey("textureCoverage"));
        assertTrue(McpJsonSchema.validates(defaults, (Map<String, Object>) f.tools
                .registration(McpValidationDomain.CHECK)
                .publicDefinition()
                .get("outputSchema")));

        final Map<String, Object> explicit = f.call(Map.of(
                "kind", "art_mesh",
                "objectIds", List.of("mesh-ok"),
                "checks", List.of("texture_coverage")));
        assertEquals(true, explicit.get("ok"), explicit.toString());
        assertEquals("PASS", explicit.get("verdict"));
        assertEquals(0, explicit.get("totalFindings"));
        assertEquals(1, pixelReads.get());
        final Map<?, ?> row = (Map<?, ?>) ((List<?>) explicit.get("results")).get(0);
        assertEquals("PASS", row.get("verdict"));
        final Map<?, ?> coverage = (Map<?, ?>) row.get("textureCoverage");
        assertNotNull(coverage);
        assertEquals("ANALYZED", coverage.get("status"));
        assertEquals("MODEL_IMAGE_FULL", coverage.get("coverageScope"));
        assertEquals(0, coverage.get("uncoveredOpaquePixels"));
        assertEquals(0, coverage.get("outOfBoundsTriangles"));
        assertTrue(McpJsonSchema.validates(explicit, (Map<String, Object>) f.tools
                .registration(McpValidationDomain.CHECK)
                .publicDefinition()
                .get("outputSchema")));
    }

    @Test
    void batchValidationDeduplicatesSharedAtlasAndModelImageTextureReads() {
        // 64x64 atlas with Part A at [4..20, 4..20] and Part B at [40..56, 40..56]
        final int[] atlasArgb = new int[64 * 64];
        fillRect(atlasArgb, 64, 4, 4, 20, 20, 0xFFFF0000);
        fillRect(atlasArgb, 64, 40, 40, 56, 56, 0xFF00FF00);
        final TexturePixels atlas = new TexturePixels(64, 64, atlasArgb);

        final int[] modelImgArgb = new int[16 * 16];
        Arrays.fill(modelImgArgb, 0xFF0000FF);
        final TexturePixels modelImg = new TexturePixels(16, 16, modelImgArgb);

        final Fixture f = new Fixture();
        final AtomicInteger atlasReads = new AtomicInteger();
        final AtomicInteger imageReads = new AtomicInteger();
        f.addMesh(
                "atlas-a",
                quad(4f / 64f, 4f / 64f, 20f / 64f, 20f / 64f),
                atlasRegion("atlas-a", "atlas-0"),
                Optional.of(atlas),
                atlasReads);
        f.addMesh(
                "atlas-b",
                quad(40f / 64f, 40f / 64f, 56f / 64f, 56f / 64f),
                atlasRegion("atlas-b", "atlas-0"),
                Optional.of(atlas),
                atlasReads);
        f.addMesh("img-a", quad(0f, 0f, 1f, 1f), modelImage("img-a", "img-0"), Optional.of(modelImg), imageReads);
        f.addMesh("img-b", quad(0f, 0f, 1f, 1f), modelImage("img-b", "img-0"), Optional.of(modelImg), imageReads);

        final Map<String, Object> result = f.call(Map.of(
                "kind",
                "art_mesh",
                "objectIds",
                List.of("atlas-a", "atlas-b", "img-a", "img-b"),
                "checks",
                List.of("texture_coverage")));

        assertEquals(true, result.get("ok"), result.toString());
        assertEquals("PASS", result.get("verdict"));
        assertEquals(1, atlasReads.get(), "shared TEXTURE_ATLAS_REGION must read texturePixels once");
        assertEquals(1, imageReads.get(), "shared MODEL_IMAGE must read texturePixels once");
        final List<?> rows = (List<?>) result.get("results");
        assertEquals(4, rows.size());
        final Map<?, ?> atlasRowA = (Map<?, ?>) ((Map<?, ?>) rows.get(0)).get("textureCoverage");
        final Map<?, ?> atlasRowB = (Map<?, ?>) ((Map<?, ?>) rows.get(1)).get("textureCoverage");
        assertEquals("ATLAS_UV_BOUNDS", atlasRowA.get("coverageScope"));
        assertEquals("ATLAS_UV_BOUNDS", atlasRowB.get("coverageScope"));
        assertEquals(0, atlasRowA.get("uncoveredOpaquePixels"));
        assertEquals(0, atlasRowB.get("uncoveredOpaquePixels"));
    }

    @Test
    void unavailableTextureReturnsSkippedCoverageStatusWithoutBlockingGeometryChecks() {
        final Fixture f = new Fixture();
        f.addMesh("mesh-no-tex", quad(0f, 0f, 1f, 1f), modelImage("mesh-no-tex", "img-missing"), Optional.empty());

        final Map<String, Object> result = f.call(Map.of(
                "kind",
                "art_mesh",
                "objectIds",
                List.of("mesh-no-tex"),
                "checks",
                List.of("geometry", "texture_coverage")));

        assertEquals(true, result.get("ok"), result.toString());
        assertEquals("PASS", result.get("verdict"));
        final Map<?, ?> row = (Map<?, ?>) ((List<?>) result.get("results")).get(0);
        assertNull(row.get("error"));
        assertEquals("PASS", row.get("verdict"));
        final Map<?, ?> coverage = (Map<?, ?>) row.get("textureCoverage");
        assertEquals("TEXTURE_UNAVAILABLE", coverage.get("status"));
    }

    @Test
    void detectsUncoveredOpaqueExcessiveTransparentAndOutOfBoundsFindings() {
        final int[] argb = new int[16 * 16];
        Arrays.fill(argb, 0xFFFF0000);
        final TexturePixels pixels = new TexturePixels(16, 16, argb);

        final Fixture f = new Fixture();
        // Half quad with one OOB vertex
        final ArtMeshGeometry bad = new ArtMeshGeometry(
                List.of(new Point2(0f, 0f), new Point2(1f, 0f), new Point2(1f, 1f)),
                List.of(new Point2(0f, 0f), new Point2(1.2f, 0f), new Point2(1f, 1f)),
                List.of(0, 1, 2));
        f.addMesh("mesh-bad", bad, modelImage("mesh-bad", "img-1"), Optional.of(pixels));

        final Map<String, Object> result = f.call(
                Map.of("kind", "art_mesh", "objectIds", List.of("mesh-bad"), "checks", List.of("texture_coverage")));

        assertEquals(true, result.get("ok"), result.toString());
        assertEquals("FINDINGS", result.get("verdict"));
        final Map<?, ?> row = (Map<?, ?>) ((List<?>) result.get("results")).get(0);
        final List<?> findings = (List<?>) row.get("findings");
        final List<String> codes = findings.stream()
                .map(item -> String.valueOf(((Map<?, ?>) item).get("code")))
                .toList();
        assertTrue(codes.contains("UV_OUT_OF_BOUNDS"), codes.toString());
        assertTrue(codes.contains("UNCOVERED_OPAQUE_PIXELS"), codes.toString());
        assertTrue(findings.stream().allMatch(item -> "texture_coverage".equals(((Map<?, ?>) item).get("category"))));
    }

    private static ArtMeshGeometry quad(final float u0, final float v0, final float u1, final float v1) {
        final List<Point2> pts =
                List.of(new Point2(u0, v0), new Point2(u1, v0), new Point2(u1, v1), new Point2(u0, v1));
        return new ArtMeshGeometry(pts, pts, List.of(0, 1, 2, 0, 2, 3));
    }

    private static void fillRect(
            final int[] argb,
            final int width,
            final int x0,
            final int y0,
            final int x1,
            final int y1,
            final int color) {
        for (int y = y0; y < y1; y++) {
            for (int x = x0; x < x1; x++) {
                argb[y * width + x] = color;
            }
        }
    }

    private static Optional<ArtMeshTextureInput> modelImage(final String meshId, final String imageId) {
        return Optional.of(new ArtMeshTextureInput(
                new ArtMeshId(meshId),
                MODEL_ID,
                1L,
                ArtMeshTextureInput.Kind.MODEL_IMAGE,
                Optional.of(new ModelImageId(imageId)),
                Optional.empty()));
    }

    private static Optional<ArtMeshTextureInput> atlasRegion(final String meshId, final String atlasId) {
        return Optional.of(new ArtMeshTextureInput(
                new ArtMeshId(meshId),
                MODEL_ID,
                1L,
                ArtMeshTextureInput.Kind.TEXTURE_ATLAS_REGION,
                Optional.empty(),
                Optional.of(new TextureAtlasId(atlasId))));
    }

    private static final class Fixture {
        final Map<String, Drawable> drawablesById = new LinkedHashMap<>();
        final Map<String, Optional<ArtMeshTextureInput>> textureInputsById = new LinkedHashMap<>();
        final Map<String, Object> binding = Map.of(
                "documentId",
                "doc",
                "modelId",
                "model-1",
                "historyDocumentBinding",
                "hd",
                "historyManagerBinding",
                "hm",
                "historyGeneration",
                1L,
                "historyRevision",
                1L);

        final ModelTextures textures = proxy(ModelTextures.class, (name, args) -> switch (name) {
            case "textureInput" -> textureInputsById.getOrDefault(((ArtMeshId) args[0]).value(), Optional.empty());
            default -> throw new AssertionError("Unexpected ModelTextures method: " + name);
        });

        final Drawables drawables = proxy(Drawables.class, (name, args) -> switch (name) {
            case "find" -> {
                final String id = ((ArtMeshId) args[0]).value();
                final Drawable found = drawablesById.get(id);
                if (found == null) {
                    throw new NoSuchElementException("Unknown drawable: " + id);
                }
                yield found;
            }
            case "all" -> List.copyOf(drawablesById.values());
            default -> throw new AssertionError("Unexpected Drawables method: " + name);
        });

        final CubismModel model = proxy(CubismModel.class, (name, args) -> switch (name) {
            case "drawables" -> drawables;
            case "textures" -> textures;
            default -> throw new AssertionError("Unexpected CubismModel method: " + name);
        });

        final McpToolCatalog tools = new McpValidationDomain(
                        new McpExecutionBridge(FakeDirectUiScheduler.immediateWithAssertionLater()),
                        () -> new McpStoredAuthoringDomain.Context(model, binding))
                .tools();

        void addMesh(
                final String id,
                final ArtMeshGeometry geometry,
                final Optional<ArtMeshTextureInput> textureInput,
                final Optional<TexturePixels> pixels) {
            addMesh(id, geometry, textureInput, pixels, new AtomicInteger());
        }

        void addMesh(
                final String id,
                final ArtMeshGeometry geometry,
                final Optional<ArtMeshTextureInput> textureInput,
                final Optional<TexturePixels> pixels,
                final AtomicInteger pixelReads) {
            final ArtMeshAuthoringSnapshot snap = new ArtMeshAuthoringSnapshot(
                    new ArtMeshId(id), "src-" + id, geometry, List.of(), List.of(), List.of(), List.of());
            final Drawable drawable = proxy(Drawable.class, (name, args) -> switch (name) {
                case "id" -> new ArtMeshId(id);
                case "authoringSnapshot" -> snap;
                case "texturePixels" -> {
                    pixelReads.incrementAndGet();
                    yield pixels;
                }
                default -> throw new AssertionError("Unexpected Drawable method: " + name);
            });
            drawablesById.put(id, drawable);
            textureInputsById.put(id, textureInput);
        }

        @SuppressWarnings("unchecked")
        Map<String, Object> call(final Map<String, Object> args) {
            return (Map<String, Object>)
                    tools.call(McpValidationDomain.CHECK, args).get("structuredContent");
        }
    }

    @SuppressWarnings("unchecked")
    private static <T> T proxy(final Class<T> type, final BiFunction<String, Object[], Object> body) {
        return (T) Proxy.newProxyInstance(
                type.getClassLoader(), new Class<?>[] {type}, (p, m, a) -> body.apply(m.getName(), a));
    }
}
