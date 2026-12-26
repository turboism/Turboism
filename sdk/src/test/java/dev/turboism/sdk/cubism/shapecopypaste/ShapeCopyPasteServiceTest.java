package dev.turboism.sdk.cubism.shapecopypaste;

import static org.junit.jupiter.api.Assertions.*;

import dev.turboism.sdk.cubism.shapecopypaste.ShapeCopyPasteService.*;
import java.util.List;
import org.junit.jupiter.api.Test;

final class ShapeCopyPasteServiceTest {

    @Test
    void unavailableSentinelFailsClosed() {
        final ShapeCopyPasteService svc = ShapeCopyPasteService.unavailable();
        assertThrows(IllegalStateException.class, () -> svc.copyShapes(List.of("ArtMesh1")));
        assertThrows(IllegalStateException.class, svc::pasteBlendSettings);
        assertThrows(IllegalStateException.class, () -> svc.updatePasteBlendSettings(true, 0.5f));
        assertFalse(svc.releaseSession("sess-1"));

        final ShapeCopyPasteResult blend =
                svc.blendPaste(new ShapeBlendPasteRequest("sess-1", List.of("ArtMesh1"), 0.5f, true));
        assertEquals(Status.UNAVAILABLE, blend.status());
        assertFalse(blend.executed());

        final ShapeCopyPasteResult mapped = svc.mappedPaste(new ShapeMappedPasteRequest(
                "sess-1", List.of(new ShapeMappedPastePair("ArtMesh1", "ArtMesh2")), 0.75f, false));
        assertEquals(Status.UNAVAILABLE, mapped.status());
        assertFalse(mapped.executed());

        final ShapeCopyPasteResult constraint =
                svc.constraintPaste(new ShapeConstraintPasteRequest("ArtMesh1", List.of("ArtMesh2"), true));
        assertEquals(Status.UNAVAILABLE, constraint.status());
        assertFalse(constraint.executed());
    }

    @Test
    void requestRecordsValidateArguments() {
        assertThrows(
                IllegalArgumentException.class,
                () -> new ShapeBlendPasteRequest("sess", List.of("M1"), -0.1f, true));
        assertThrows(
                IllegalArgumentException.class,
                () -> new ShapeBlendPasteRequest("sess", List.of("M1"), 1.1f, true));
        assertThrows(
                IllegalArgumentException.class,
                () -> new ShapeBlendPasteRequest("sess", List.of("M1"), Float.NaN, true));
        assertThrows(
                IllegalArgumentException.class,
                () -> new ShapeBlendPasteRequest(" ", List.of("M1"), 0.5f, true));
        assertThrows(
                IllegalArgumentException.class,
                () -> new ShapeBlendPasteRequest("sess", List.of(), 0.5f, true));
        assertThrows(
                IllegalArgumentException.class,
                () -> new ShapeMappedPasteRequest("sess", List.of(), 0.5f, false));
        assertThrows(
                IllegalArgumentException.class,
                () -> new ShapeMappedPastePair("", "M2"));
        assertThrows(
                IllegalArgumentException.class,
                () -> new ShapeConstraintPasteRequest("M1", List.of(), true));
        assertThrows(
                IllegalArgumentException.class,
                () -> new PasteBlendSettingsSnapshot(true, 1.5f, true, "5.3.05"));
    }
}
