package dev.turboism.sdk.cubism.command;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

class EditorResizeArtMeshWithScaleRequestTest {

    @Test
    void twoArgConstructorDefaultsCurrentKeyformOnlyToFalse() {
        EditorResizeArtMeshWithScaleRequest request = new EditorResizeArtMeshWithScaleRequest(1.5, 0.75);
        assertEquals(1.5, request.scaleX());
        assertEquals(0.75, request.scaleY());
        assertFalse(request.currentKeyformOnly());
        assertEquals(EditorParameterizedCommand.RESIZE_ARTMESH_WITH_SCALE, request.command());
    }

    @Test
    void threeArgConstructorPreservesKeyformScopeFlag() {
        EditorResizeArtMeshWithScaleRequest currentOnly = new EditorResizeArtMeshWithScaleRequest(2.0, 2.0, true);
        assertEquals(2.0, currentOnly.scaleX());
        assertEquals(2.0, currentOnly.scaleY());
        assertTrue(currentOnly.currentKeyformOnly());
        assertEquals(EditorParameterizedCommand.RESIZE_ARTMESH_WITH_SCALE, currentOnly.command());

        EditorResizeArtMeshWithScaleRequest allKeyforms = new EditorResizeArtMeshWithScaleRequest(0.5, 1.25, false);
        assertEquals(0.5, allKeyforms.scaleX());
        assertEquals(1.25, allKeyforms.scaleY());
        assertFalse(allKeyforms.currentKeyformOnly());
    }

    @Test
    void rejectsNonPositiveOrNonFiniteScaleFactors() {
        assertThrows(IllegalArgumentException.class, () -> new EditorResizeArtMeshWithScaleRequest(0.0, 1.0));
        assertThrows(IllegalArgumentException.class, () -> new EditorResizeArtMeshWithScaleRequest(-1.0, 1.0));
        assertThrows(IllegalArgumentException.class, () -> new EditorResizeArtMeshWithScaleRequest(Double.NaN, 1.0));
        assertThrows(
                IllegalArgumentException.class,
                () -> new EditorResizeArtMeshWithScaleRequest(Double.POSITIVE_INFINITY, 1.0));
        assertThrows(IllegalArgumentException.class, () -> new EditorResizeArtMeshWithScaleRequest(1.0, 0.0, true));
        assertThrows(IllegalArgumentException.class, () -> new EditorResizeArtMeshWithScaleRequest(1.0, -0.5, true));
        assertThrows(
                IllegalArgumentException.class, () -> new EditorResizeArtMeshWithScaleRequest(1.0, Double.NaN, true));
        assertThrows(
                IllegalArgumentException.class,
                () -> new EditorResizeArtMeshWithScaleRequest(1.0, Double.NEGATIVE_INFINITY, true));
    }
}
