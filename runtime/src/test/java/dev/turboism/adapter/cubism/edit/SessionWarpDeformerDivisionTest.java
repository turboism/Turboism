package dev.turboism.adapter.cubism.edit;

import static dev.turboism.adapter.cubism.edit.EditSessionTestFixtures.BezierExt;
import static dev.turboism.adapter.cubism.edit.EditSessionTestFixtures.FakeExtendedInterpolationExt;
import static dev.turboism.adapter.cubism.edit.EditSessionTestFixtures.Fixture;
import static dev.turboism.adapter.cubism.edit.EditSessionTestFixtures.WarpForm;
import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.turboism.sdk.cubism.edit.DeformerOps;
import dev.turboism.sdk.cubism.edit.EditObjectSnapshot;
import dev.turboism.sdk.cubism.edit.EditSession;
import dev.turboism.sdk.cubism.edit.EditSessionException;
import dev.turboism.sdk.cubism.edit.EditWarpDeformerData;
import dev.turboism.sdk.cubism.edit.PartObjectOps;
import dev.turboism.sdk.cubism.id.DeformerId;
import dev.turboism.sdk.cubism.model.ModelObjectKind;
import dev.turboism.sdk.cubism.model.ModelObjectReference;
import dev.turboism.sdk.cubism.model.Point2;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.Test;

final class SessionWarpDeformerDivisionTest {

    @Test
    void editWarpDeformerIncreasingDivisionsResamplesAllKeyformsAndAllowsImmediateObjectRead()
            throws EditSessionException {
        final Fixture fixture = new Fixture();
        final WarpForm ordinaryForm = (WarpForm) fixture.warp.form;
        ordinaryForm.positions = rectGrid(2, 3, 10f, 20f, 50f, 60f);

        final WarpForm blendMorphForm = new WarpForm();
        blendMorphForm.positions = rectGrid(2, 3, 15f, 25f, 55f, 65f);
        fixture.warp.keyforms.add(blendMorphForm);

        final WarpForm extNormalForm = new WarpForm();
        extNormalForm.positions = rectGrid(2, 3, 12f, 22f, 52f, 62f);
        final WarpForm extMorphForm = new WarpForm();
        extMorphForm.positions = rectGrid(2, 3, 18f, 28f, 58f, 68f);

        final FakeExtendedInterpolationExt ext = new FakeExtendedInterpolationExt(true);
        ext.normalForms.add(extNormalForm);
        ext.morphForms.add(extMorphForm);

        final List<Object> extensions = new ArrayList<>(fixture.warp.extensions);
        extensions.add(ext);
        fixture.warp.extensions = extensions;

        final EditSession session = fixture.open();
        assertTrue(session.deformers().editWarpDeformer(editDivisions(Optional.of(4), Optional.of(5))));

        assertEquals(4, fixture.warp.col);
        assertEquals(5, fixture.warp.row);
        final int expectedLen = 2 * (4 + 1) * (5 + 1);
        assertEquals(expectedLen, ordinaryForm.positions.length);
        assertEquals(expectedLen, blendMorphForm.positions.length);
        assertEquals(expectedLen, extNormalForm.positions.length);
        assertEquals(expectedLen, extMorphForm.positions.length);

        assertArrayEquals(rectGrid(4, 5, 10f, 20f, 50f, 60f), ordinaryForm.positions, 1.0e-4f);
        assertArrayEquals(rectGrid(4, 5, 15f, 25f, 55f, 65f), blendMorphForm.positions, 1.0e-4f);
        assertArrayEquals(rectGrid(4, 5, 12f, 22f, 52f, 62f), extNormalForm.positions, 1.0e-4f);
        assertArrayEquals(rectGrid(4, 5, 18f, 28f, 58f, 68f), extMorphForm.positions, 1.0e-4f);

        // Verify extended interpolation SimpleUndo and sub-selection cleanup ran
        assertEquals(
                1,
                fixture.access.callsOf("cubism.editor-model.simple-undo.create").size());
        assertEquals(
                ext,
                fixture.access
                        .callsOf("cubism.editor-model.simple-undo.create")
                        .get(0)
                        .arguments()
                        .get(1));
        assertEquals(2, fixture.access.callsOf("cubism.editor-model.undo.add").size());
        assertEquals(
                1,
                fixture.access
                        .callsOf("cubism.editor-model.selector.clear-sub-selection")
                        .size());
        assertEquals(
                4,
                fixture.access.callsOf("cubism.editor-model.form.set-updated").size());
        assertEquals(
                1,
                fixture.access
                        .callsOf("cubism.editor-model.deformer-source.set-updated-flag")
                        .size());

        // Regression check: reading the warp deformer immediately after increasing divisions must not throw
        // "Editor warp positions are malformed."
        final EditObjectSnapshot snapshot = session.partObjects()
                .object(new PartObjectOps.GetObject(
                        new ModelObjectReference(ModelObjectKind.WARP_DEFORMER, "warp1"), List.of()));
        final EditWarpDeformerData readBack = (EditWarpDeformerData) snapshot.data();
        assertEquals(4, readBack.warpDivH());
        assertEquals(5, readBack.warpDivV());
        assertEquals(new Point2(10.0f, 20.0f), readBack.rectangle().topLeft());
        assertEquals(new Point2(50.0f, 20.0f), readBack.rectangle().topRight());
        assertEquals(new Point2(10.0f, 60.0f), readBack.rectangle().bottomLeft());
        assertEquals(new Point2(50.0f, 60.0f), readBack.rectangle().bottomRight());
    }

    @Test
    void editWarpDeformerDecreasingAndSingleAxisDivisionsResampleAllKeyforms() throws EditSessionException {
        final Fixture fixture = new Fixture();
        final WarpForm ordinaryForm = (WarpForm) fixture.warp.form;
        ordinaryForm.positions = rectGrid(2, 3, 0f, 0f, 20f, 30f);

        final EditSession session = fixture.open();
        // Decrease both axes: 2x3 -> 1x2
        assertTrue(session.deformers().editWarpDeformer(editDivisions(Optional.of(1), Optional.of(2))));
        assertEquals(1, fixture.warp.col);
        assertEquals(2, fixture.warp.row);
        assertArrayEquals(rectGrid(1, 2, 0f, 0f, 20f, 30f), ordinaryForm.positions, 1.0e-4f);

        // Single-axis change: column only 1x2 -> 3x2
        assertTrue(session.deformers().editWarpDeformer(editDivisions(Optional.of(3), Optional.empty())));
        assertEquals(3, fixture.warp.col);
        assertEquals(2, fixture.warp.row);
        assertArrayEquals(rectGrid(3, 2, 0f, 0f, 20f, 30f), ordinaryForm.positions, 1.0e-4f);
    }

    @Test
    void editWarpDeformerUnchangedOrAbsentDivisionsIsNoOpForResamplingUndoAndSubSelection()
            throws EditSessionException {
        final Fixture fixture = new Fixture();
        final WarpForm ordinaryForm = (WarpForm) fixture.warp.form;
        final float[] original = rectGrid(2, 3, 10f, 20f, 50f, 60f);
        ordinaryForm.positions = original.clone();

        final FakeExtendedInterpolationExt ext = new FakeExtendedInterpolationExt(true);
        final WarpForm extForm = new WarpForm();
        extForm.positions = rectGrid(2, 3, 10f, 20f, 50f, 60f);
        ext.normalForms.add(extForm);
        final List<Object> extensions = new ArrayList<>(fixture.warp.extensions);
        extensions.add(ext);
        fixture.warp.extensions = extensions;

        final EditSession session = fixture.open();
        // Pass exact same divisions (2, 3) plus a bezier edit
        assertTrue(session.deformers()
                .editWarpDeformer(new DeformerOps.EditWarpDeformer(
                        new DeformerId("warp1"),
                        List.of(),
                        false,
                        Optional.empty(),
                        Optional.empty(),
                        Optional.empty(),
                        Optional.empty(),
                        Optional.empty(),
                        Optional.empty(),
                        Optional.empty(),
                        Optional.of(2),
                        Optional.of(3),
                        Optional.of(5),
                        Optional.empty(),
                        Optional.empty())));

        assertArrayEquals(original, ordinaryForm.positions, 1.0e-5f);
        assertEquals(5, ((BezierExt) fixture.warp.extensions.get(1)).col);
        assertFalse(fixture.access.called("cubism.editor-model.warp-source.set-col"));
        assertFalse(fixture.access.called("cubism.editor-model.warp-source.set-row"));
        assertFalse(fixture.access.called("cubism.editor-model.warp-form.set-positions"));
        assertFalse(fixture.access.callsOf("cubism.editor-model.simple-undo.create").stream()
                .anyMatch(
                        call -> call.arguments().size() > 1 && call.arguments().get(1) == ext));
        assertTrue(fixture.access.callsOf("cubism.editor-model.simple-undo.create").stream()
                .anyMatch(call ->
                        call.arguments().size() > 1 && call.arguments().get(1) == fixture.warp.extensions.get(1)));
        assertFalse(fixture.access.called("cubism.editor-model.selector.clear-sub-selection"));
    }

    @Test
    void editWarpDeformerDisabledExtendedInterpolationWithPersistedFormsStillResamplesAndRecordsUndo()
            throws EditSessionException {
        final Fixture fixture = new Fixture();
        final WarpForm ordinaryForm = (WarpForm) fixture.warp.form;
        ordinaryForm.positions = rectGrid(2, 3, 0f, 0f, 40f, 60f);

        final FakeExtendedInterpolationExt disabledExt = new FakeExtendedInterpolationExt(false);
        final WarpForm persistedMorph = new WarpForm();
        persistedMorph.positions = rectGrid(2, 3, 5f, 10f, 45f, 70f);
        disabledExt.morphForms.add(persistedMorph);
        final List<Object> extensions = new ArrayList<>(fixture.warp.extensions);
        extensions.add(disabledExt);
        fixture.warp.extensions = extensions;

        final EditSession session = fixture.open();
        assertTrue(session.deformers().editWarpDeformer(editDivisions(Optional.of(3), Optional.of(4))));

        assertArrayEquals(rectGrid(3, 4, 5f, 10f, 45f, 70f), persistedMorph.positions, 1.0e-4f);
        assertEquals(
                1,
                fixture.access.callsOf("cubism.editor-model.simple-undo.create").size());
    }

    @Test
    void editWarpDeformerFailsFastOnInvalidDivisionsOrMalformedPositionsBeforeAnyMutation()
            throws EditSessionException {
        final Fixture fixture = new Fixture();
        final EditSession session = fixture.open();

        assertThrows(
                IllegalArgumentException.class,
                () -> session.deformers().editWarpDeformer(editDivisions(Optional.of(0), Optional.of(3))));
        assertFalse(fixture.access.called("cubism.editor-model.warp-source.set-col"));
        assertFalse(fixture.access.called("cubism.editor-model.undo.add"));
        assertFalse(fixture.access.called("cubism.editor-model.selector.clear-sub-selection"));

        // Now corrupt the existing keyform positions and verify fail-fast before any mutation
        ((WarpForm) fixture.warp.form).positions = new float[] {1f, 2f, 3f};
        assertThrows(
                IllegalStateException.class,
                () -> session.deformers().editWarpDeformer(editDivisions(Optional.of(4), Optional.of(4))));
        assertEquals(2, fixture.warp.col);
        assertEquals(3, fixture.warp.row);
        assertFalse(fixture.access.called("cubism.editor-model.warp-source.set-col"));
        assertFalse(fixture.access.called("cubism.editor-model.warp-form.set-positions"));
        assertFalse(fixture.access.called("cubism.editor-model.undo.add"));
    }

    private static DeformerOps.EditWarpDeformer editDivisions(
            final Optional<Integer> cols, final Optional<Integer> rows) {
        return new DeformerOps.EditWarpDeformer(
                new DeformerId("warp1"),
                List.of(),
                false,
                Optional.empty(),
                Optional.empty(),
                Optional.empty(),
                Optional.empty(),
                Optional.empty(),
                Optional.empty(),
                Optional.empty(),
                cols,
                rows,
                Optional.empty(),
                Optional.empty(),
                Optional.empty());
    }

    private static float[] rectGrid(
            final int col, final int row, final float x0, final float y0, final float x1, final float y1) {
        final float[] out = new float[2 * (col + 1) * (row + 1)];
        int idx = 0;
        for (int r = 0; r <= row; r++) {
            final float v = (float) r / row;
            final float y = y0 + (y1 - y0) * v;
            for (int c = 0; c <= col; c++) {
                final float u = (float) c / col;
                out[idx++] = x0 + (x1 - x0) * u;
                out[idx++] = y;
            }
        }
        return out;
    }
}
