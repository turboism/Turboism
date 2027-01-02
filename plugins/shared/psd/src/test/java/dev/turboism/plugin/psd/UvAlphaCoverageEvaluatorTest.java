package dev.turboism.plugin.psd;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.turboism.sdk.cubism.id.ArtMeshId;
import dev.turboism.sdk.cubism.id.ModelId;
import dev.turboism.sdk.cubism.id.ModelImageId;
import dev.turboism.sdk.cubism.model.ArtMeshGeometry;
import dev.turboism.sdk.cubism.model.ArtMeshTextureInput;
import dev.turboism.sdk.cubism.model.CubismModel;
import dev.turboism.sdk.cubism.model.Drawable;
import dev.turboism.sdk.cubism.model.Drawables;
import dev.turboism.sdk.cubism.model.ModelTextures;
import dev.turboism.sdk.cubism.model.Point2;
import dev.turboism.sdk.cubism.model.TexturePixels;
import java.lang.reflect.Proxy;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.junit.jupiter.api.Test;

final class UvAlphaCoverageEvaluatorTest {

    @Test
    void fullyCoveredMeshReportsZeroUncoveredFractionAndNoAlert() {
        final ArtMeshId meshId = new ArtMeshId("mesh-full");
        final ArtMeshGeometry fullQuad = quad(0f, 0f, 1f, 1f);
        final TexturePixels opaqueTex = solidArgb(16, 16, 0xFFFFFFFF);
        final CubismModel model = stubModel(Map.of(meshId, new MeshFixture(fullQuad, Optional.of(opaqueTex))));

        final UvAlphaCoverageEvaluator.BatchReport report =
                UvAlphaCoverageEvaluator.analyzeBatch(model, List.of(meshId));

        assertEquals(UvAlphaCoverageEvaluator.Status.ANALYZED, report.status());
        assertEquals(1, report.analyzedMeshes());
        assertEquals(0, report.uncoveredAlertCount());
        assertEquals(0.0, report.maxUncoveredOpaqueFraction(), 1e-9);
        assertFalse(report.meshes().get(0).uncoveredExceeded());
    }

    @Test
    void partiallyCoveredMeshTriggersUncoveredAlert() {
        final ArtMeshId meshId = new ArtMeshId("mesh-clipped");
        // UV covers only left half [0, 0.5] x [0, 1], while full 16x16 texture is opaque.
        final ArtMeshGeometry halfQuad = quad(0f, 0f, 0.5f, 1f);
        final TexturePixels opaqueTex = solidArgb(16, 16, 0xFFFFFFFF);
        final CubismModel model = stubModel(Map.of(meshId, new MeshFixture(halfQuad, Optional.of(opaqueTex))));

        final UvAlphaCoverageEvaluator.BatchReport report =
                UvAlphaCoverageEvaluator.analyzeBatch(model, List.of(meshId));

        assertEquals(UvAlphaCoverageEvaluator.Status.ANALYZED, report.status());
        assertEquals(1, report.uncoveredAlertCount());
        assertEquals(List.of(meshId), report.alertedArtMeshIds());
        assertTrue(report.maxUncoveredOpaqueFraction() > 0.4);
        assertTrue(report.meshes().get(0).uncoveredExceeded());
    }

    @Test
    void sharedBudgetExhaustionMarksRemainingMeshesBudgetExceeded() {
        final ArtMeshId m1 = new ArtMeshId("mesh-1");
        final ArtMeshId m2 = new ArtMeshId("mesh-2");
        final ArtMeshGeometry fullQuad = quad(0f, 0f, 1f, 1f);
        final TexturePixels tex = solidArgb(32, 32, 0xFFFFFFFF);
        final CubismModel model = stubModel(Map.of(
                m1, new MeshFixture(fullQuad, Optional.of(tex)),
                m2, new MeshFixture(fullQuad, Optional.of(tex))));

        // Tiny budget (10 cells) forces budget exhaustion.
        final UvAlphaCoverageEvaluator.BatchReport report =
                UvAlphaCoverageEvaluator.analyzeBatch(model, List.of(m1, m2), 8, 0.01, 10L);

        assertEquals(UvAlphaCoverageEvaluator.Status.BUDGET_EXCEEDED, report.status());
        assertTrue(report.budgetExceededMeshes() >= 1);
    }

    @Test
    void missingTexturePixelsReportsTextureUnavailable() {
        final ArtMeshId meshId = new ArtMeshId("mesh-missing-tex");
        final CubismModel model = stubModel(Map.of(meshId, new MeshFixture(quad(0f, 0f, 1f, 1f), Optional.empty())));

        final UvAlphaCoverageEvaluator.BatchReport report =
                UvAlphaCoverageEvaluator.analyzeBatch(model, List.of(meshId));

        assertEquals(UvAlphaCoverageEvaluator.Status.TEXTURE_UNAVAILABLE, report.status());
        assertEquals(1, report.textureUnavailableMeshes());
        assertEquals(0, report.uncoveredAlertCount());
    }

    @Test
    void evaluateRasterIsolatesAtlasUvBoundsAndCountsTransparentCoveredPixels() {
        final int[] argb = new int[64 * 64];
        fillRect(argb, 64, 8, 8, 16, 16, 0xFFFF0000);
        fillRect(argb, 64, 44, 44, 60, 60, 0xFF0000FF);
        final TexturePixels atlas = new TexturePixels(64, 64, argb);
        final ArtMeshGeometry partAMesh = quad(4f / 64f, 4f / 64f, 20f / 64f, 20f / 64f);

        final UvAlphaCoverageEvaluator.RasterMetrics metrics = UvAlphaCoverageEvaluator.evaluateRaster(
                partAMesh,
                atlas,
                UvAlphaCoverageEvaluator.CoverageScope.ATLAS_UV_BOUNDS,
                UvAlphaCoverageEvaluator.DEFAULT_ALPHA_THRESHOLD,
                UvAlphaCoverageEvaluator.DEFAULT_PIXEL_TEST_BUDGET);

        assertFalse(metrics.budgetExceeded());
        assertEquals(1, metrics.pixelStep());
        assertEquals(64, metrics.opaquePixels(), "Unrelated atlas island must not be counted");
        assertEquals(0, metrics.uncoveredOpaquePixels());
        assertEquals(256, metrics.coveredPixels());
        assertEquals(192, metrics.transparentCoveredPixels());
        assertTrue(metrics.scanlinesTested() > 0L);
        assertTrue(metrics.pixelCellsTested() >= metrics.coveredPixels());
    }

    @Test
    void evaluateRasterSkipsDegenerateTrianglesWithoutCoveringPixels() {
        final TexturePixels opaqueTex = solidArgb(16, 16, 0xFFFFFFFF);
        final List<Point2> collinear = List.of(new Point2(0f, 0f), new Point2(0.5f, 0.5f), new Point2(1f, 1f));
        final ArtMeshGeometry degenerate = new ArtMeshGeometry(collinear, collinear, List.of(0, 1, 2));

        final UvAlphaCoverageEvaluator.RasterMetrics metrics = UvAlphaCoverageEvaluator.evaluateRaster(
                degenerate,
                opaqueTex,
                UvAlphaCoverageEvaluator.CoverageScope.MODEL_IMAGE_FULL,
                UvAlphaCoverageEvaluator.DEFAULT_ALPHA_THRESHOLD,
                UvAlphaCoverageEvaluator.DEFAULT_PIXEL_TEST_BUDGET);

        assertFalse(metrics.budgetExceeded());
        assertEquals(256, metrics.sampledPixels());
        assertEquals(256, metrics.opaquePixels());
        assertEquals(0, metrics.coveredPixels());
        assertEquals(256, metrics.uncoveredOpaquePixels());
        assertEquals(0, metrics.transparentCoveredPixels());
        assertEquals(0L, metrics.scanlinesTested());
        assertEquals(0L, metrics.pixelCellsTested());
    }

    @Test
    void evaluateRasterReturnsZeroMetricsWhenAtlasRoiHasNoFiniteVertices() {
        final TexturePixels opaqueTex = solidArgb(16, 16, 0xFFFFFFFF);
        final double[] px = new double[] {Double.NaN, 0.0, Double.NaN};
        final double[] py = new double[] {0.0, Double.NaN, 0.0};
        final boolean[] vertexFinite = new boolean[] {false, false, false};

        final UvAlphaCoverageEvaluator.RasterMetrics metrics = UvAlphaCoverageEvaluator.evaluateRaster(
                px,
                py,
                vertexFinite,
                List.of(0, 1, 2),
                opaqueTex,
                UvAlphaCoverageEvaluator.CoverageScope.ATLAS_UV_BOUNDS,
                UvAlphaCoverageEvaluator.DEFAULT_ALPHA_THRESHOLD,
                UvAlphaCoverageEvaluator.DEFAULT_PIXEL_TEST_BUDGET);

        assertFalse(metrics.budgetExceeded());
        assertEquals(1, metrics.pixelStep());
        assertEquals(0, metrics.sampledPixels());
        assertEquals(0, metrics.coveredPixels());
        assertEquals(0, metrics.opaquePixels());
        assertEquals(0, metrics.uncoveredOpaquePixels());
        assertEquals(0, metrics.transparentCoveredPixels());
        assertEquals(0L, metrics.scanlinesTested());
        assertEquals(0L, metrics.pixelCellsTested());
    }

    @Test
    void analyzeBatchPrefetchesTextureInputsOnceForMultipleMeshes() {
        final ArtMeshId m1 = new ArtMeshId("mesh-1");
        final ArtMeshId m2 = new ArtMeshId("mesh-2");
        final ArtMeshGeometry fullQuad = quad(0f, 0f, 1f, 1f);
        final TexturePixels opaqueTex = solidArgb(16, 16, 0xFFFFFFFF);
        final java.util.concurrent.atomic.AtomicInteger batchCalls = new java.util.concurrent.atomic.AtomicInteger();
        final java.util.concurrent.atomic.AtomicInteger singleCalls = new java.util.concurrent.atomic.AtomicInteger();

        final Map<ArtMeshId, MeshFixture> meshes = Map.of(
                m1, new MeshFixture(fullQuad, Optional.of(opaqueTex)),
                m2, new MeshFixture(fullQuad, Optional.of(opaqueTex)));
        final ModelTextures textures = (ModelTextures) Proxy.newProxyInstance(
                ModelTextures.class.getClassLoader(), new Class<?>[] {ModelTextures.class}, (proxy, method, args) -> {
                    if ("textureInputs".equals(method.getName()) && args != null && args.length == 1) {
                        batchCalls.incrementAndGet();
                        @SuppressWarnings("unchecked")
                        final java.util.Collection<ArtMeshId> ids = (java.util.Collection<ArtMeshId>) args[0];
                        final java.util.Map<ArtMeshId, Optional<ArtMeshTextureInput>> result =
                                new java.util.LinkedHashMap<>();
                        for (final ArtMeshId id : ids) {
                            result.put(
                                    id,
                                    Optional.of(new ArtMeshTextureInput(
                                            id,
                                            new ModelId("model"),
                                            1,
                                            ArtMeshTextureInput.Kind.MODEL_IMAGE,
                                            Optional.of(new ModelImageId("img-" + id.value())),
                                            Optional.empty())));
                        }
                        return result;
                    }
                    if ("textureInput".equals(method.getName())) {
                        singleCalls.incrementAndGet();
                        throw new AssertionError("per-mesh textureInput should not be called when batch succeeds");
                    }
                    throw new UnsupportedOperationException(method.getName());
                });
        final CubismModel model = stubModelWithTextures(meshes, textures);

        final UvAlphaCoverageEvaluator.BatchReport report =
                UvAlphaCoverageEvaluator.analyzeBatch(model, List.of(m1, m2));

        assertEquals(UvAlphaCoverageEvaluator.Status.ANALYZED, report.status());
        assertEquals(2, report.analyzedMeshes());
        assertEquals(1, batchCalls.get(), "batch textureInputs must be invoked once for all meshes");
        assertEquals(0, singleCalls.get(), "single-mesh textureInput must not be invoked when batch succeeds");
    }

    @Test
    void analyzeBatchFallsBackToPerMeshTextureInputWhenBatchThrows() {
        final ArtMeshId m1 = new ArtMeshId("mesh-1");
        final ArtMeshId m2 = new ArtMeshId("mesh-2");
        final ArtMeshGeometry fullQuad = quad(0f, 0f, 1f, 1f);
        final TexturePixels opaqueTex = solidArgb(16, 16, 0xFFFFFFFF);
        final java.util.concurrent.atomic.AtomicInteger batchCalls = new java.util.concurrent.atomic.AtomicInteger();
        final java.util.concurrent.atomic.AtomicInteger singleCalls = new java.util.concurrent.atomic.AtomicInteger();

        final Map<ArtMeshId, MeshFixture> meshes = Map.of(
                m1, new MeshFixture(fullQuad, Optional.of(opaqueTex)),
                m2, new MeshFixture(fullQuad, Optional.of(opaqueTex)));
        final ModelTextures textures = (ModelTextures) Proxy.newProxyInstance(
                ModelTextures.class.getClassLoader(), new Class<?>[] {ModelTextures.class}, (proxy, method, args) -> {
                    if ("textureInputs".equals(method.getName())) {
                        batchCalls.incrementAndGet();
                        throw new IllegalStateException("batch unavailable");
                    }
                    if ("textureInput".equals(method.getName()) && args != null && args.length == 1) {
                        singleCalls.incrementAndGet();
                        final ArtMeshId id = (ArtMeshId) args[0];
                        return Optional.of(new ArtMeshTextureInput(
                                id,
                                new ModelId("model"),
                                1,
                                ArtMeshTextureInput.Kind.MODEL_IMAGE,
                                Optional.of(new ModelImageId("img-" + id.value())),
                                Optional.empty()));
                    }
                    throw new UnsupportedOperationException(method.getName());
                });
        final CubismModel model = stubModelWithTextures(meshes, textures);

        final UvAlphaCoverageEvaluator.BatchReport report =
                UvAlphaCoverageEvaluator.analyzeBatch(model, List.of(m1, m2));

        assertEquals(UvAlphaCoverageEvaluator.Status.ANALYZED, report.status());
        assertEquals(2, report.analyzedMeshes());
        assertEquals(1, batchCalls.get());
        assertEquals(2, singleCalls.get(), "should fall back to per-mesh textureInput on batch failure");
    }

    private record MeshFixture(ArtMeshGeometry geometry, Optional<TexturePixels> pixels) {}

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

    private static ArtMeshGeometry quad(final float u0, final float v0, final float u1, final float v1) {
        final List<Point2> pts =
                List.of(new Point2(u0, v0), new Point2(u1, v0), new Point2(u1, v1), new Point2(u0, v1));
        return new ArtMeshGeometry(pts, pts, List.of(0, 1, 2, 0, 2, 3));
    }

    private static TexturePixels solidArgb(final int width, final int height, final int argbColor) {
        final int[] argb = new int[width * height];
        Arrays.fill(argb, argbColor);
        return new TexturePixels(width, height, argb);
    }

    private static CubismModel stubModel(final Map<ArtMeshId, MeshFixture> meshes) {
        final ModelTextures textures = (ModelTextures) Proxy.newProxyInstance(
                ModelTextures.class.getClassLoader(), new Class<?>[] {ModelTextures.class}, (proxy, method, args) -> {
                    if ("observeArtMeshTextureInput".equals(method.getName()) && args != null && args.length == 1) {
                        final ArtMeshId id = (ArtMeshId) args[0];
                        return Optional.of(new ArtMeshTextureInput(
                                id,
                                new ModelId("model"),
                                1,
                                ArtMeshTextureInput.Kind.MODEL_IMAGE,
                                Optional.of(new ModelImageId("img-" + id.value())),
                                Optional.empty()));
                    }
                    throw new UnsupportedOperationException(method.getName());
                });

        return stubModelWithTextures(meshes, textures);
    }

    private static CubismModel stubModelWithTextures(
            final Map<ArtMeshId, MeshFixture> meshes, final ModelTextures textures) {
        final Drawables drawables = (Drawables) Proxy.newProxyInstance(
                Drawables.class.getClassLoader(), new Class<?>[] {Drawables.class}, (proxy, method, args) -> {
                    if ("find".equals(method.getName()) && args != null && args.length == 1) {
                        final ArtMeshId id = (ArtMeshId) args[0];
                        final MeshFixture fixture = meshes.get(id);
                        if (fixture == null) {
                            throw new java.util.NoSuchElementException(id.value());
                        }
                        return stubDrawable(id, fixture);
                    }
                    throw new UnsupportedOperationException(method.getName());
                });

        return (CubismModel) Proxy.newProxyInstance(
                CubismModel.class.getClassLoader(),
                new Class<?>[] {CubismModel.class},
                (proxy, method, args) -> switch (method.getName()) {
                    case "textures" -> textures;
                    case "drawables" -> drawables;
                    default -> throw new UnsupportedOperationException(method.getName());
                });
    }

    private static Drawable stubDrawable(final ArtMeshId id, final MeshFixture fixture) {
        return (Drawable) Proxy.newProxyInstance(
                Drawable.class.getClassLoader(),
                new Class<?>[] {Drawable.class},
                (proxy, method, args) -> switch (method.getName()) {
                    case "id" -> id;
                    case "geometry" -> fixture.geometry();
                    case "texturePixels" -> fixture.pixels();
                    default -> throw new UnsupportedOperationException(method.getName());
                });
    }
}
