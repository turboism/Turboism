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

    private record MeshFixture(ArtMeshGeometry geometry, Optional<TexturePixels> pixels) {}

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
