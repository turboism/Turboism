package dev.turboism.plugin.mcp.geometry;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.turboism.sdk.cubism.id.ArtMeshId;
import dev.turboism.sdk.cubism.id.ModelId;
import dev.turboism.sdk.cubism.id.ModelImageId;
import dev.turboism.sdk.cubism.id.TextureAtlasId;
import dev.turboism.sdk.cubism.model.ArtMeshTextureInput;
import dev.turboism.sdk.cubism.model.CubismModel;
import dev.turboism.sdk.cubism.model.Drawable;
import dev.turboism.sdk.cubism.model.ModelTextures;
import dev.turboism.sdk.cubism.model.TexturePixels;
import java.lang.reflect.Proxy;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.BiFunction;
import java.util.function.Supplier;
import org.junit.jupiter.api.Test;

/**
 * Unit tests for {@link McpTexturePixelBatch}: verifies single-dispatch deduplication by authored
 * resource key and safe fallback when texture-input observation is unavailable or throws.
 */
final class McpTexturePixelBatchTest {

    private static final ModelId MODEL = new ModelId("model-1");
    private static final long GENERATION = 1L;

    @Test
    void drawablesSharingAtlasOrModelImageReadPixelsOnceAndReuseReference() {
        final McpTexturePixelBatch batch = new McpTexturePixelBatch();
        final AtomicInteger atlasReads = new AtomicInteger();
        final AtomicInteger imageReads = new AtomicInteger();

        final Optional<TexturePixels> atlasFirst =
                batch.pixelsOf(atlasRegion("mesh-1", "atlas-0"), counting(atlasReads));
        final Optional<TexturePixels> atlasSecond =
                batch.pixelsOf(atlasRegion("mesh-2", "atlas-0"), counting(atlasReads));
        final Optional<TexturePixels> imageFirst = batch.pixelsOf(modelImage("mesh-3", "img-1"), counting(imageReads));
        final Optional<TexturePixels> imageSecond = batch.pixelsOf(modelImage("mesh-4", "img-1"), counting(imageReads));

        assertEquals(1, atlasReads.get(), "shared atlas must be copied once per batch");
        assertSame(atlasFirst.orElseThrow(), atlasSecond.orElseThrow(), "shared atlas must reuse exact instance");
        assertEquals(1, imageReads.get(), "shared model image must be copied once per batch");
        assertSame(imageFirst.orElseThrow(), imageSecond.orElseThrow(), "shared model image must reuse exact instance");
    }

    @Test
    void distinctAtlasPagesAndModelImagesDoNotInterfere() {
        final McpTexturePixelBatch batch = new McpTexturePixelBatch();
        final AtomicInteger reads = new AtomicInteger();

        final Optional<TexturePixels> atlas0 = batch.pixelsOf(atlasRegion("mesh-1", "atlas-0"), counting(reads));
        final Optional<TexturePixels> atlas1 = batch.pixelsOf(atlasRegion("mesh-2", "atlas-1"), counting(reads));
        final Optional<TexturePixels> image0 = batch.pixelsOf(modelImage("mesh-3", "atlas-0"), counting(reads));

        assertEquals(3, reads.get(), "each distinct (kind, modelImageId, textureAtlasId) reads independently");
        assertTrue(atlas0.orElseThrow() != atlas1.orElseThrow());
        assertTrue(atlas0.orElseThrow() != image0.orElseThrow());
    }

    @Test
    void absentInputOrThrowingObservationFallsBackToIndependentReads() {
        final AtomicInteger readsA = new AtomicInteger();
        final AtomicInteger readsB = new AtomicInteger();
        final AtomicInteger readsC = new AtomicInteger();

        final ModelTextures textures = proxy(ModelTextures.class, (method, args) -> switch (method) {
            case "textureInput" -> {
                final ArtMeshId id = (ArtMeshId) args[0];
                if ("mesh-empty".equals(id.value())) {
                    yield Optional.empty();
                }
                if ("mesh-throw".equals(id.value())) {
                    throw new IllegalStateException("texture input unavailable");
                }
                yield Optional.of(new ArtMeshTextureInput(
                        id,
                        MODEL,
                        GENERATION,
                        ArtMeshTextureInput.Kind.TEXTURE_ATLAS_REGION,
                        Optional.empty(),
                        Optional.of(new TextureAtlasId("atlas-0"))));
            }
            default -> throw new UnsupportedOperationException(method);
        });
        final CubismModel model = proxy(CubismModel.class, (method, args) -> switch (method) {
            case "textures" -> textures;
            default -> throw new UnsupportedOperationException(method);
        });

        final McpTexturePixelBatch batch = new McpTexturePixelBatch(model);
        final Drawable emptyDrawable = drawable("mesh-empty", readsA);
        final Drawable throwDrawable = drawable("mesh-throw", readsB);
        final Drawable validDrawable = drawable("mesh-valid", readsC);

        batch.pixelsOf(emptyDrawable);
        batch.pixelsOf(emptyDrawable);
        batch.pixelsOf(throwDrawable);
        batch.pixelsOf(throwDrawable);
        batch.pixelsOf(validDrawable);
        batch.pixelsOf(validDrawable);

        assertEquals(2, readsA.get(), "empty textureInput must never cache or share");
        assertEquals(2, readsB.get(), "throwing textureInput must never cache or share");
        assertEquals(1, readsC.get(), "valid textureInput must still deduplicate");
    }

    @Test
    void modelWithoutTexturesCapabilityFallsBackSafely() {
        final AtomicInteger reads = new AtomicInteger();
        final CubismModel model = proxy(CubismModel.class, (method, args) -> {
            throw new UnsupportedOperationException(method);
        });

        final McpTexturePixelBatch batch = new McpTexturePixelBatch(model);
        final Drawable d1 = drawable("mesh-1", reads);
        final Drawable d2 = drawable("mesh-2", reads);

        batch.pixelsOf(d1);
        batch.pixelsOf(d2);

        assertEquals(2, reads.get(), "unavailable model.textures() falls back to per-drawable reads");
    }

    @Test
    void emptyRasterForKnownResourceIsRememberedWithinBatch() {
        final McpTexturePixelBatch batch = new McpTexturePixelBatch();
        final AtomicInteger reads = new AtomicInteger();

        final Optional<TexturePixels> first = batch.pixelsOf(atlasRegion("mesh-1", "atlas-missing"), () -> {
            reads.incrementAndGet();
            return Optional.empty();
        });
        final Optional<TexturePixels> second = batch.pixelsOf(atlasRegion("mesh-2", "atlas-missing"), () -> {
            reads.incrementAndGet();
            return Optional.empty();
        });

        assertEquals(1, reads.get());
        assertTrue(first.isEmpty() && second.isEmpty());
    }

    @Test
    void modelBackedBatchDeduplicatesAcrossDistinctDrawableProxies() {
        final Map<String, String> atlasByMesh = Map.of(
                "mesh-1", "atlas-0",
                "mesh-2", "atlas-0",
                "mesh-3", "atlas-1");
        final ModelTextures textures = proxy(ModelTextures.class, (method, args) -> switch (method) {
            case "textureInput" -> {
                final ArtMeshId id = (ArtMeshId) args[0];
                final String atlas = atlasByMesh.get(id.value());
                yield atlas == null
                        ? Optional.empty()
                        : Optional.of(new ArtMeshTextureInput(
                                id,
                                MODEL,
                                GENERATION,
                                ArtMeshTextureInput.Kind.TEXTURE_ATLAS_REGION,
                                Optional.empty(),
                                Optional.of(new TextureAtlasId(atlas))));
            }
            default -> throw new UnsupportedOperationException(method);
        });
        final CubismModel model = proxy(CubismModel.class, (method, args) -> switch (method) {
            case "textures" -> textures;
            default -> throw new UnsupportedOperationException(method);
        });

        final AtomicInteger reads1 = new AtomicInteger();
        final AtomicInteger reads2 = new AtomicInteger();
        final AtomicInteger reads3 = new AtomicInteger();
        final McpTexturePixelBatch batch = new McpTexturePixelBatch(model);

        final Optional<TexturePixels> p1 = batch.pixelsOf(drawable("mesh-1", reads1));
        final Optional<TexturePixels> p2 = batch.pixelsOf(drawable("mesh-2", reads2));
        final Optional<TexturePixels> p3 = batch.pixelsOf(drawable("mesh-3", reads3));

        assertEquals(1, reads1.get());
        assertEquals(0, reads2.get(), "second drawable on atlas-0 must reuse cached pixels");
        assertEquals(1, reads3.get(), "drawable on atlas-1 must read its own atlas");
        assertSame(p1.orElseThrow(), p2.orElseThrow());
        assertTrue(p1.orElseThrow() != p3.orElseThrow());
    }

    @Test
    void prefetchedBatchUsesSingleTextureInputsCallAndDeduplicatesPixels() {
        final Map<String, String> atlasByMesh = Map.of(
                "mesh-1", "atlas-0",
                "mesh-2", "atlas-0",
                "mesh-3", "atlas-1");
        final AtomicInteger batchCalls = new AtomicInteger();
        final AtomicInteger singleCalls = new AtomicInteger();
        final ModelTextures textures = proxy(ModelTextures.class, (method, args) -> switch (method) {
            case "textureInputs" -> {
                batchCalls.incrementAndGet();
                @SuppressWarnings("unchecked")
                final java.util.Collection<ArtMeshId> ids = (java.util.Collection<ArtMeshId>) args[0];
                final java.util.Map<ArtMeshId, Optional<ArtMeshTextureInput>> result = new java.util.LinkedHashMap<>();
                for (final ArtMeshId id : ids) {
                    final String atlas = atlasByMesh.get(id.value());
                    result.put(
                            id,
                            atlas == null
                                    ? Optional.empty()
                                    : Optional.of(new ArtMeshTextureInput(
                                            id,
                                            MODEL,
                                            GENERATION,
                                            ArtMeshTextureInput.Kind.TEXTURE_ATLAS_REGION,
                                            Optional.empty(),
                                            Optional.of(new TextureAtlasId(atlas)))));
                }
                yield result;
            }
            case "textureInput" -> {
                singleCalls.incrementAndGet();
                throw new AssertionError("per-mesh textureInput should not be called for prefetched meshes");
            }
            default -> throw new UnsupportedOperationException(method);
        });
        final CubismModel model = proxy(CubismModel.class, (method, args) -> switch (method) {
            case "textures" -> textures;
            default -> throw new UnsupportedOperationException(method);
        });

        final AtomicInteger reads1 = new AtomicInteger();
        final AtomicInteger reads2 = new AtomicInteger();
        final AtomicInteger reads3 = new AtomicInteger();
        final Drawable d1 = drawable("mesh-1", reads1);
        final Drawable d2 = drawable("mesh-2", reads2);
        final Drawable d3 = drawable("mesh-3", reads3);
        final McpTexturePixelBatch batch = new McpTexturePixelBatch(model, java.util.List.of(d1, d2, d3));

        final Optional<TexturePixels> p1 = batch.pixelsOf(d1);
        final Optional<TexturePixels> p2 = batch.pixelsOf(d2);
        final Optional<TexturePixels> p3 = batch.pixelsOf(d3);

        assertEquals(1, batchCalls.get(), "prefetch must invoke textureInputs once");
        assertEquals(0, singleCalls.get(), "prefetched meshes must not fall back to per-mesh textureInput");
        assertEquals(1, reads1.get());
        assertEquals(0, reads2.get(), "second drawable on atlas-0 must reuse cached pixels");
        assertEquals(1, reads3.get(), "drawable on atlas-1 must read its own atlas");
        assertSame(p1.orElseThrow(), p2.orElseThrow());
        assertTrue(p1.orElseThrow() != p3.orElseThrow());
    }

    @Test
    void prefetchedBatchFallsBackToPerMeshTextureInputWhenBatchThrows() {
        final AtomicInteger batchCalls = new AtomicInteger();
        final AtomicInteger singleCalls = new AtomicInteger();
        final ModelTextures textures = proxy(ModelTextures.class, (method, args) -> switch (method) {
            case "textureInputs" -> {
                batchCalls.incrementAndGet();
                throw new IllegalStateException("batch unavailable");
            }
            case "textureInput" -> {
                singleCalls.incrementAndGet();
                final ArtMeshId id = (ArtMeshId) args[0];
                yield Optional.of(new ArtMeshTextureInput(
                        id,
                        MODEL,
                        GENERATION,
                        ArtMeshTextureInput.Kind.TEXTURE_ATLAS_REGION,
                        Optional.empty(),
                        Optional.of(new TextureAtlasId("atlas-0"))));
            }
            default -> throw new UnsupportedOperationException(method);
        });
        final CubismModel model = proxy(CubismModel.class, (method, args) -> switch (method) {
            case "textures" -> textures;
            default -> throw new UnsupportedOperationException(method);
        });

        final AtomicInteger reads1 = new AtomicInteger();
        final AtomicInteger reads2 = new AtomicInteger();
        final Drawable d1 = drawable("mesh-1", reads1);
        final Drawable d2 = drawable("mesh-2", reads2);
        final McpTexturePixelBatch batch = new McpTexturePixelBatch(model, java.util.List.of(d1, d2));

        final Optional<TexturePixels> p1 = batch.pixelsOf(d1);
        final Optional<TexturePixels> p2 = batch.pixelsOf(d2);

        assertEquals(1, batchCalls.get());
        assertEquals(2, singleCalls.get());
        assertEquals(1, reads1.get());
        assertEquals(0, reads2.get());
        assertSame(p1.orElseThrow(), p2.orElseThrow());
    }

    private static Drawable drawable(final String id, final AtomicInteger reads) {
        return proxy(Drawable.class, (method, args) -> switch (method) {
            case "id" -> new ArtMeshId(id);
            case "texturePixels" -> {
                reads.incrementAndGet();
                yield Optional.of(raster());
            }
            default -> throw new UnsupportedOperationException(method);
        });
    }

    private static Supplier<Optional<TexturePixels>> counting(final AtomicInteger reads) {
        return () -> {
            reads.incrementAndGet();
            return Optional.of(raster());
        };
    }

    private static Optional<ArtMeshTextureInput> modelImage(final String artMeshId, final String imageId) {
        return Optional.of(new ArtMeshTextureInput(
                new ArtMeshId(artMeshId),
                MODEL,
                GENERATION,
                ArtMeshTextureInput.Kind.MODEL_IMAGE,
                Optional.of(new ModelImageId(imageId)),
                Optional.empty()));
    }

    private static Optional<ArtMeshTextureInput> atlasRegion(final String artMeshId, final String atlasId) {
        return Optional.of(new ArtMeshTextureInput(
                new ArtMeshId(artMeshId),
                MODEL,
                GENERATION,
                ArtMeshTextureInput.Kind.TEXTURE_ATLAS_REGION,
                Optional.empty(),
                Optional.of(new TextureAtlasId(atlasId))));
    }

    private static TexturePixels raster() {
        return new TexturePixels(1, 1, new int[] {0xFFFF0000});
    }

    @SuppressWarnings("unchecked")
    private static <T> T proxy(final Class<T> type, final BiFunction<String, Object[], Object> body) {
        return (T) Proxy.newProxyInstance(
                type.getClassLoader(), new Class<?>[] {type}, (p, m, a) -> body.apply(m.getName(), a));
    }
}
