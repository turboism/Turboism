package dev.turboism.plugin.psd;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.turboism.sdk.cubism.id.ArtMeshId;
import dev.turboism.sdk.cubism.id.ModelImageId;
import dev.turboism.sdk.cubism.id.RawImageId;
import dev.turboism.sdk.cubism.id.RawLayerId;
import dev.turboism.sdk.cubism.model.ArtMeshTextureInputs;
import dev.turboism.sdk.cubism.model.ModelImageEntry;
import dev.turboism.sdk.cubism.model.ModelImageRelation;
import dev.turboism.sdk.cubism.model.RawImageDetails;
import dev.turboism.sdk.cubism.model.RawLayerDetails;
import dev.turboism.sdk.cubism.model.RawTexture;
import dev.turboism.sdk.cubism.model.TextureInputBinding;
import dev.turboism.sdk.cubism.model.TextureRelationsSnapshot;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.OptionalInt;
import org.junit.jupiter.api.Test;

final class PsdLayerRelationDiffTest {

    @Test
    void detectsAddedRemovedRetainedLayersAndAffectedDependents() {
        final RawImageId rawBefore = new RawImageId("raw-1");
        final RawImageId rawAfter = new RawImageId("raw-2");
        final ModelImageId imgA = new ModelImageId("img-a");
        final ArtMeshId mesh1 = new ArtMeshId("mesh-1");
        final ArtMeshId mesh2 = new ArtMeshId("mesh-2");

        final RawLayerDetails retainedBefore = new RawLayerDetails(
                new RawLayerId("rl-1"),
                rawBefore,
                RawLayerDetails.EntryKind.PIXEL,
                "Face",
                Optional.of("101"),
                List.of());
        final RawLayerDetails removedLayer = new RawLayerDetails(
                new RawLayerId("rl-2"),
                rawBefore,
                RawLayerDetails.EntryKind.PIXEL,
                "OldHair",
                Optional.of("102"),
                List.of());
        final RawLayerDetails retainedAfter = new RawLayerDetails(
                new RawLayerId("rl-1"),
                rawAfter,
                RawLayerDetails.EntryKind.PIXEL,
                "Face",
                Optional.of("101"),
                List.of());
        final RawLayerDetails addedLayer = new RawLayerDetails(
                new RawLayerId("rl-3"),
                rawAfter,
                RawLayerDetails.EntryKind.PIXEL,
                "NewHair",
                Optional.of("103"),
                List.of());
        final RawLayerDetails groupBefore = new RawLayerDetails(
                new RawLayerId("grp-1"),
                rawBefore,
                RawLayerDetails.EntryKind.GROUP,
                "Head",
                Optional.of("100"),
                List.of(retainedBefore, removedLayer));
        final RawLayerDetails groupAfter = new RawLayerDetails(
                new RawLayerId("grp-1"),
                rawAfter,
                RawLayerDetails.EntryKind.GROUP,
                "Head",
                Optional.of("100"),
                List.of(retainedAfter, addedLayer));

        final TextureRelationsSnapshot before = new TextureRelationsSnapshot(
                TextureRelationsSnapshot.Availability.AVAILABLE,
                "doc:1",
                1L,
                1L,
                List.of(new RawImageDetails(
                        rawTexture(rawBefore, "char.psd"),
                        RawImageDetails.SourceKind.PSD,
                        List.of(groupBefore),
                        false,
                        Optional.empty(),
                        Optional.empty(),
                        Optional.empty())),
                List.of(new ModelImageRelation(
                        imgA,
                        modelImageEntry(imgA, "Face"),
                        List.of(rawBefore),
                        Optional.of(rawBefore),
                        Map.of(),
                        List.of(mesh1))),
                List.of(),
                List.of(new ArtMeshTextureInputs(
                        mesh2, List.of(TextureInputBinding.modelImage(imgA)), OptionalInt.of(0))));

        final TextureRelationsSnapshot after = new TextureRelationsSnapshot(
                TextureRelationsSnapshot.Availability.AVAILABLE,
                "doc:1",
                1L,
                2L,
                List.of(new RawImageDetails(
                        rawTexture(rawAfter, "char.psd"),
                        RawImageDetails.SourceKind.PSD,
                        List.of(groupAfter),
                        true,
                        Optional.empty(),
                        Optional.empty(),
                        Optional.empty())),
                List.of(new ModelImageRelation(
                        imgA,
                        modelImageEntry(imgA, "Face"),
                        List.of(rawAfter),
                        Optional.of(rawAfter),
                        Map.of(),
                        List.of(mesh1))),
                List.of(),
                List.of(new ArtMeshTextureInputs(
                        mesh2, List.of(TextureInputBinding.modelImage(imgA)), OptionalInt.of(0))));

        final PsdLayerRelationDiff.Result result =
                PsdLayerRelationDiff.diff(Optional.of(before), Optional.of(after), rawBefore, rawAfter);

        assertTrue(result.beforeAvailable());
        assertTrue(result.afterAvailable());
        assertEquals(
                List.of("NewHair"),
                result.addedLayers().stream()
                        .map(PsdLayerRelationDiff.LayerSummary::name)
                        .toList());
        assertEquals(
                List.of("OldHair"),
                result.removedLayers().stream()
                        .map(PsdLayerRelationDiff.LayerSummary::name)
                        .toList());
        assertEquals(
                List.of("Head", "Face"),
                result.retainedLayers().stream()
                        .map(PsdLayerRelationDiff.LayerSummary::name)
                        .toList());
        assertEquals(List.of(imgA), result.affectedModelImageIds());
        assertEquals(List.of(mesh1, mesh2), result.affectedArtMeshIds());

        final Map<String, Object> serialized = result.toMap();
        assertEquals(1, serialized.get("addedCount"));
        assertEquals(1, serialized.get("removedCount"));
        assertEquals(2, serialized.get("retainedCount"));
        assertEquals(List.of("mesh-1", "mesh-2"), serialized.get("affectedArtMeshIds"));
    }

    @Test
    void handlesUnavailableSnapshotsGracefully() {
        final PsdLayerRelationDiff.Result result = PsdLayerRelationDiff.diff(
                Optional.empty(),
                Optional.of(TextureRelationsSnapshot.unavailable()),
                new RawImageId("raw-1"),
                new RawImageId("raw-1"));
        assertFalse(result.beforeAvailable());
        assertFalse(result.afterAvailable());
        assertTrue(result.addedLayers().isEmpty());
        assertTrue(result.removedLayers().isEmpty());
        assertTrue(result.retainedLayers().isEmpty());
        assertTrue(result.affectedArtMeshIds().isEmpty());
    }

    private static RawTexture rawTexture(final RawImageId id, final String name) {
        return new RawTexture() {
            @Override
            public RawImageId id() {
                return id;
            }

            @Override
            public String name() {
                return name;
            }

            @Override
            public int width() {
                return 512;
            }

            @Override
            public int height() {
                return 512;
            }
        };
    }

    private static ModelImageEntry modelImageEntry(final ModelImageId id, final String name) {
        return new ModelImageEntry() {
            @Override
            public ModelImageId id() {
                return id;
            }

            @Override
            public String name() {
                return name;
            }

            @Override
            public int width() {
                return 512;
            }

            @Override
            public int height() {
                return 512;
            }
        };
    }
}
