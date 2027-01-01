package dev.turboism.adapter.cubism.editor.object.read;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.turboism.adapter.cubism.editor.object.EditorObjectReadCore;
import dev.turboism.sdk.cubism.model.Point2;
import java.lang.reflect.Modifier;
import java.util.List;
import org.junit.jupiter.api.Test;

class EditorObjectReadSessionContextTest {

    @Test
    void readCoreAndCollaboratorsAreFlatFinalClasses() {
        assertTrue(Modifier.isFinal(EditorObjectReadCore.class.getModifiers()));
        assertEquals(Object.class, EditorObjectReadCore.class.getSuperclass());
        assertTrue(EditorObjectReadSurface.class.isAssignableFrom(EditorObjectReadCore.class));

        assertTrue(Modifier.isFinal(EditorObjectReadSessionContext.class.getModifiers()));
        assertEquals(Object.class, EditorObjectReadSessionContext.class.getSuperclass());

        assertTrue(Modifier.isFinal(EditorObjectReadProjectionOps.class.getModifiers()));
        assertEquals(Object.class, EditorObjectReadProjectionOps.class.getSuperclass());

        assertTrue(Modifier.isFinal(EditorObjectReadArtPathOps.class.getModifiers()));
        assertEquals(Object.class, EditorObjectReadArtPathOps.class.getSuperclass());

        assertTrue(Modifier.isFinal(EditorObjectReadSnapshotOps.class.getModifiers()));
        assertEquals(Object.class, EditorObjectReadSnapshotOps.class.getSuperclass());
    }

    @Test
    void closeIsIdempotentAndFailsClosedOnSubsequentHandleAccess() {
        final EditorObjectReadSessionContext session =
                new EditorObjectReadSessionContext(null, (id, model) -> {}, null, null, null);
        assertFalse(session.isClosed());
        assertFalse(session.sourceBatchActive());

        session.close();
        assertTrue(session.isClosed());
        // Second close must be a safe no-op.
        session.close();

        final IllegalStateException error = assertThrows(IllegalStateException.class, session::handles);
        assertEquals("EditorObjectReadCore is closed.", error.getMessage());

        final IllegalStateException compError = assertThrows(IllegalStateException.class, session::composition);
        assertEquals("EditorObjectReadCore is closed.", compError.getMessage());
    }

    @Test
    void projectionValueHelpersValidateInputsConsistently() {
        final List<Point2> pts = EditorObjectReadProjectionOps.points(new float[] {1.5f, -2.0f, 3.0f, 4.5f}, "pts");
        assertEquals(2, pts.size());
        assertEquals(new Point2(1.5f, -2.0f), pts.get(0));
        assertEquals(new Point2(3.0f, 4.5f), pts.get(1));

        final float[] flattened = EditorObjectReadProjectionOps.flattenArray(pts);
        assertEquals(4, flattened.length);
        assertEquals(1.5f, flattened[0]);
        assertEquals(4.5f, flattened[3]);

        EditorObjectReadProjectionOps.validateTriangleIndices(new int[] {0, 1, 0}, 2, "tris");
        assertThrows(
                IllegalStateException.class,
                () -> EditorObjectReadProjectionOps.validateTriangleIndices(new int[] {0, 1, 2}, 2, "tris"));

        assertNotNull(EditorObjectReadProjectionOps.stale("ArtMesh", "M1"));
        assertNotNull(EditorObjectReadProjectionOps.unsupported("feature"));
    }
}
