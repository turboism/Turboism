package dev.turboism.sdk.cubism.command;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;

import dev.turboism.sdk.cubism.model.NativeAutoMeshOptions;
import org.junit.jupiter.api.Test;

final class EditorGenerateMeshRequestTest {

    @Test
    void threeArgConstructorPreservesBackwardCompatibilityWithNullOptionalFields() {
        final EditorGenerateMeshInModelingModeRequest modeling = new EditorGenerateMeshInModelingModeRequest(20, 0, 5);
        assertEquals(EditorParameterizedCommand.GENERATE_MESH_IN_MODELING_MODE, modeling.command());
        assertEquals(20, modeling.outerDensity());
        assertEquals(0, modeling.innerDensity());
        assertEquals(5, modeling.margin());
        assertNull(modeling.innerMargin());
        assertNull(modeling.minMargin());
        assertNull(modeling.densityScale());
        assertNull(modeling.minBoundsPt());
        assertNull(modeling.thresholdAlpha());

        final EditorGenerateMeshInMeshEditorModeRequest meshEditor =
                new EditorGenerateMeshInMeshEditorModeRequest(30, 0, 0);
        assertEquals(EditorParameterizedCommand.GENERATE_MESH_IN_MESH_EDITOR_MODE, meshEditor.command());
        assertEquals(30, meshEditor.outerDensity());
        assertEquals(0, meshEditor.innerDensity());
        assertEquals(0, meshEditor.margin());
        assertNull(meshEditor.innerMargin());
        assertNull(meshEditor.minMargin());
        assertNull(meshEditor.densityScale());
        assertNull(meshEditor.minBoundsPt());
        assertNull(meshEditor.thresholdAlpha());
    }

    @Test
    void fromOptionsAndFromPresetPopulateAllEightFields() {
        final NativeAutoMeshOptions custom = new NativeAutoMeshOptions(40, 0, 10, 8, 3, 1.5f, 12, 200);
        final EditorGenerateMeshInModelingModeRequest fromOpts =
                EditorGenerateMeshInModelingModeRequest.fromOptions(custom);
        assertEquals(40, fromOpts.outerDensity());
        assertEquals(0, fromOpts.innerDensity());
        assertEquals(10, fromOpts.margin());
        assertEquals(8, fromOpts.innerMargin());
        assertEquals(3, fromOpts.minMargin());
        assertEquals(1.5f, fromOpts.densityScale());
        assertEquals(12, fromOpts.minBoundsPt());
        assertEquals(200, fromOpts.thresholdAlpha());

        final EditorGenerateMeshInMeshEditorModeRequest fromPreset =
                EditorGenerateMeshInMeshEditorModeRequest.fromPreset("heavy");
        final NativeAutoMeshOptions heavy = NativeAutoMeshOptions.heavy();
        assertEquals(heavy.outerDensity(), fromPreset.outerDensity());
        assertEquals(heavy.innerDensity(), fromPreset.innerDensity());
        assertEquals(heavy.margin(), fromPreset.margin());
        assertEquals(heavy.innerMargin(), fromPreset.innerMargin());
        assertEquals(heavy.minMargin(), fromPreset.minMargin());
        assertEquals(heavy.densityScale(), fromPreset.densityScale());
        assertEquals(heavy.minBoundsPt(), fromPreset.minBoundsPt());
        assertEquals(heavy.thresholdAlpha(), fromPreset.thresholdAlpha());

        assertEquals(
                NativeAutoMeshOptions.deformation().outerDensity(),
                EditorGenerateMeshInModelingModeRequest.fromPreset("DEFORMATION")
                        .outerDensity());
        assertThrows(NullPointerException.class, () -> EditorGenerateMeshInModelingModeRequest.fromOptions(null));
        assertThrows(
                IllegalArgumentException.class, () -> EditorGenerateMeshInModelingModeRequest.fromPreset("unknown"));
        assertThrows(
                IllegalArgumentException.class, () -> EditorGenerateMeshInMeshEditorModeRequest.fromPreset("unknown"));
    }

    @Test
    void rejectsInvalidBoundsOnBothRequestTypes() {
        assertThrows(IllegalArgumentException.class, () -> new EditorGenerateMeshInModelingModeRequest(0, 10, 5));
        assertThrows(IllegalArgumentException.class, () -> new EditorGenerateMeshInModelingModeRequest(10, -1, 5));
        assertThrows(IllegalArgumentException.class, () -> new EditorGenerateMeshInModelingModeRequest(10, 10, -1));
        assertThrows(
                IllegalArgumentException.class,
                () -> new EditorGenerateMeshInModelingModeRequest(10, 10, 5, -1, 0, 1.0f, 0, 0));
        assertThrows(
                IllegalArgumentException.class,
                () -> new EditorGenerateMeshInModelingModeRequest(10, 10, 5, 0, -1, 1.0f, 0, 0));
        assertThrows(
                IllegalArgumentException.class,
                () -> new EditorGenerateMeshInModelingModeRequest(10, 10, 5, 0, 0, 0.0f, 0, 0));
        assertThrows(
                IllegalArgumentException.class,
                () -> new EditorGenerateMeshInModelingModeRequest(10, 10, 5, 0, 0, -1.0f, 0, 0));
        assertThrows(
                IllegalArgumentException.class,
                () -> new EditorGenerateMeshInModelingModeRequest(10, 10, 5, 0, 0, Float.NaN, 0, 0));
        assertThrows(
                IllegalArgumentException.class,
                () -> new EditorGenerateMeshInModelingModeRequest(10, 10, 5, 0, 0, Float.POSITIVE_INFINITY, 0, 0));
        assertThrows(
                IllegalArgumentException.class,
                () -> new EditorGenerateMeshInModelingModeRequest(10, 10, 5, 0, 0, 1.0f, -1, 0));
        assertThrows(
                IllegalArgumentException.class,
                () -> new EditorGenerateMeshInModelingModeRequest(10, 10, 5, 0, 0, 1.0f, 0, -1));
        assertThrows(
                IllegalArgumentException.class,
                () -> new EditorGenerateMeshInModelingModeRequest(10, 10, 5, 0, 0, 1.0f, 0, 256));

        assertThrows(IllegalArgumentException.class, () -> new EditorGenerateMeshInMeshEditorModeRequest(0, 10, 5));
        assertThrows(IllegalArgumentException.class, () -> new EditorGenerateMeshInMeshEditorModeRequest(10, -1, 5));
        assertThrows(
                IllegalArgumentException.class,
                () -> new EditorGenerateMeshInMeshEditorModeRequest(10, 10, 5, -1, 0, 1.0f, 0, 0));
        assertThrows(
                IllegalArgumentException.class,
                () -> new EditorGenerateMeshInMeshEditorModeRequest(10, 10, 5, 0, -1, 1.0f, 0, 0));
        assertThrows(
                IllegalArgumentException.class,
                () -> new EditorGenerateMeshInMeshEditorModeRequest(10, 10, 5, 0, 0, Float.NaN, 0, 0));
        assertThrows(
                IllegalArgumentException.class,
                () -> new EditorGenerateMeshInMeshEditorModeRequest(10, 10, 5, 0, 0, 1.0f, -1, 0));
        assertThrows(
                IllegalArgumentException.class,
                () -> new EditorGenerateMeshInMeshEditorModeRequest(10, 10, 5, 0, 0, 1.0f, 0, 256));
    }
}
