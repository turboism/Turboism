package dev.turboism.sdk.cubism.model;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import dev.turboism.sdk.cubism.id.ArtMeshId;
import dev.turboism.sdk.cubism.id.ArtPathId;
import java.util.Optional;
import org.junit.jupiter.api.Test;

final class ArtPathPointBindingTest {

    @Test
    void triangleSurfacePointRejectsNegativeIndicesAndNonFiniteWeights() {
        final TriangleSurfacePoint valid = new TriangleSurfacePoint(0, 0.25f, 1, 0.5f, 2, 0.25f);
        assertEquals(0, valid.vertexIndex1());
        assertEquals(0.25f, valid.weight1());
        assertEquals(1, valid.vertexIndex2());
        assertEquals(0.5f, valid.weight2());
        assertEquals(2, valid.vertexIndex3());
        assertEquals(0.25f, valid.weight3());

        assertThrows(IllegalArgumentException.class, () -> new TriangleSurfacePoint(-1, 0.5f, 1, 0.5f, 2, 0.0f));
        assertThrows(IllegalArgumentException.class, () -> new TriangleSurfacePoint(0, 0.5f, -1, 0.5f, 2, 0.0f));
        assertThrows(IllegalArgumentException.class, () -> new TriangleSurfacePoint(0, 0.5f, 1, 0.5f, -1, 0.0f));
        assertThrows(IllegalArgumentException.class, () -> new TriangleSurfacePoint(0, Float.NaN, 1, 0.5f, 2, 0.5f));
        assertThrows(
                IllegalArgumentException.class,
                () -> new TriangleSurfacePoint(0, 0.5f, 1, Float.POSITIVE_INFINITY, 2, 0.5f));
        assertThrows(
                IllegalArgumentException.class,
                () -> new TriangleSurfacePoint(0, 0.5f, 1, 0.5f, 2, Float.NEGATIVE_INFINITY));
    }

    @Test
    void artPathPointBindingValidatesFieldsAndNormalizesPointId() {
        final TriangleSurfacePoint surface = new TriangleSurfacePoint(0, 0.3f, 1, 0.3f, 2, 0.4f);
        final ArtPathPointBinding trimmed =
                new ArtPathPointBinding(0, Optional.of("  pt-guid-1  "), new ArtMeshId("ArtMesh1"), surface);
        assertEquals(Optional.of("pt-guid-1"), trimmed.pointId());

        final ArtPathPointBinding blankId =
                new ArtPathPointBinding(1, Optional.of("   "), new ArtMeshId("ArtMesh1"), surface);
        assertEquals(Optional.empty(), blankId.pointId());

        assertThrows(
                IllegalArgumentException.class,
                () -> new ArtPathPointBinding(-1, Optional.empty(), new ArtMeshId("ArtMesh1"), surface));
        assertThrows(
                NullPointerException.class, () -> new ArtPathPointBinding(0, null, new ArtMeshId("ArtMesh1"), surface));
        assertThrows(NullPointerException.class, () -> new ArtPathPointBinding(0, Optional.empty(), null, surface));
        assertThrows(
                NullPointerException.class,
                () -> new ArtPathPointBinding(0, Optional.empty(), new ArtMeshId("ArtMesh1"), null));
    }

    @Test
    void defaultArtPathPointBindingMethodsThrowUnsupportedOperation() {
        final ArtPath minimal = () -> new ArtPathId("ArtPath0");
        final TriangleSurfacePoint surface = new TriangleSurfacePoint(0, 0.2f, 1, 0.3f, 2, 0.5f);
        assertThrows(UnsupportedOperationException.class, minimal::pointBindings);
        assertThrows(UnsupportedOperationException.class, () -> minimal.pointBinding(0));
        assertThrows(
                UnsupportedOperationException.class,
                () -> minimal.bindPointToArtMesh(0, new ArtMeshId("ArtMesh0"), surface));
        assertThrows(UnsupportedOperationException.class, () -> minimal.unbindPoint(0));
        assertThrows(UnsupportedOperationException.class, minimal::unbindAllPoints);
    }
}
