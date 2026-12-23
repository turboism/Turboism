package dev.turboism.automesh;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.turboism.sdk.cubism.id.ArtMeshId;
import dev.turboism.sdk.cubism.id.ModelId;
import dev.turboism.sdk.cubism.id.ModelImageId;
import dev.turboism.sdk.cubism.id.TextureAtlasId;
import dev.turboism.sdk.cubism.model.ArtMeshTextureInput;
import dev.turboism.sdk.cubism.model.TexturePixels;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Supplier;
import org.junit.jupiter.api.Test;

/**
 * Contracts of the one-per-resource texture read: a shared resource is copied once, and an
 * unreadable observation only costs the sharing.
 */
class AutoMeshTextureBatchTest {

    private static final ModelId MODEL = new ModelId("model-1");
    private static final long GENERATION = 1L;

    @Test
    void targetsOfOneResourceReadTheRasterOnce() {
        final AutoMeshTextureBatch batch = new AutoMeshTextureBatch();
        final AtomicInteger reads = new AtomicInteger();

        final Optional<TexturePixels> first = batch.pixelsOf(modelImage("ArtMesh1"), () -> {
            reads.incrementAndGet();
            return Optional.of(raster());
        });
        final Optional<TexturePixels> second = batch.pixelsOf(modelImage("ArtMesh2"), () -> {
            reads.incrementAndGet();
            return Optional.of(raster());
        });

        assertEquals(1, reads.get(), "one authored resource is copied once per batch");
        assertSame(first.orElseThrow(), second.orElseThrow(), "both targets carry the one raster");
    }

    @Test
    void differentResourcesEachReadTheirOwnRaster() {
        final AutoMeshTextureBatch batch = new AutoMeshTextureBatch();
        final AtomicInteger reads = new AtomicInteger();

        batch.pixelsOf(modelImage("ArtMesh1"), counting(reads));
        batch.pixelsOf(atlasRegion("ArtMesh2", "atlas-1"), counting(reads));

        assertEquals(2, reads.get(), "a model image and an atlas region are two resources");
    }

    @Test
    void twoAtlasPagesAreTwoResources() {
        final AutoMeshTextureBatch batch = new AutoMeshTextureBatch();
        final AtomicInteger reads = new AtomicInteger();

        batch.pixelsOf(atlasRegion("ArtMesh1", "atlas-1"), counting(reads));
        batch.pixelsOf(atlasRegion("ArtMesh2", "atlas-2"), counting(reads));

        assertEquals(2, reads.get(), "atlas pages never share a raster");
    }

    @Test
    void anUnobservedInputNeverSharesARaster() {
        final AutoMeshTextureBatch batch = new AutoMeshTextureBatch();
        final AtomicInteger reads = new AtomicInteger();

        batch.pixelsOf(Optional.empty(), counting(reads));
        batch.pixelsOf(Optional.empty(), counting(reads));

        assertEquals(2, reads.get(), "an unreadable observation falls back to one read per target");
    }

    @Test
    void anUnreadableRasterIsRememberedForItsResource() {
        final AutoMeshTextureBatch batch = new AutoMeshTextureBatch();
        final AtomicInteger reads = new AtomicInteger();

        final Optional<TexturePixels> first = batch.pixelsOf(modelImage("ArtMesh1"), () -> {
            reads.incrementAndGet();
            return Optional.empty();
        });
        final Optional<TexturePixels> second = batch.pixelsOf(modelImage("ArtMesh2"), () -> {
            reads.incrementAndGet();
            return Optional.empty();
        });

        assertEquals(1, reads.get(), "a shared resource the host cannot read is asked once");
        assertTrue(first.isEmpty() && second.isEmpty(), "sharing an absent raster stays absent");
    }

    private static Supplier<Optional<TexturePixels>> counting(final AtomicInteger reads) {
        return () -> {
            reads.incrementAndGet();
            return Optional.of(raster());
        };
    }

    private static Optional<ArtMeshTextureInput> modelImage(final String artMeshId) {
        return Optional.of(new ArtMeshTextureInput(
                new ArtMeshId(artMeshId),
                MODEL,
                GENERATION,
                ArtMeshTextureInput.Kind.MODEL_IMAGE,
                Optional.of(new ModelImageId("image-1")),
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
        return new TexturePixels(1, 1, new int[] {0}, null);
    }
}
