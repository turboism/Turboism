package dev.turboism.adapter.cubism.mirror;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotSame;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.turboism.adapter.cubism.mirror.MirrorEditClassifier.EditAction;
import dev.turboism.adapter.cubism.mirror.MirrorEditClassifier.EndpointDiff;
import dev.turboism.adapter.cubism.mirror.MirrorEditClassifier.FormSnapshot;
import dev.turboism.adapter.cubism.mirror.MirrorEditClassifier.ObjectSnapshot;
import dev.turboism.sdk.cubism.mirror.MirrorSyncChannels;
import java.util.Map;
import java.util.Set;
import org.junit.jupiter.api.Test;

final class MirrorEditClassifierTest {

    private static final String FORM_GUID_A = "form-a";
    private static final String FORM_GUID_B = "form-b";
    private static final String PARENT_ROOT = "";
    private static final String PARENT_DEFORMER = "deformer-new";
    private static final String STRUCTURE_KEY = "param-x:0.0,1.0;";

    @Test
    void sharesUnchangedCoordinatesAndIsolatesInPlaceEdits() {
        final int x = 0;
        final float original = 10f;
        final float edited = 15f;
        final float[] live = {original, original};
        final float[] saved = NativeMirrorSyncEngine.snapshotPositions(live, null);
        final FormSnapshot previous =
                artMeshSnapshot(FORM_GUID_A, saved, 1f, 0, PARENT_ROOT).forms().get(FORM_GUID_A);
        assertSame(saved, NativeMirrorSyncEngine.snapshotPositions(live, previous));
        live[x] = edited;
        final float[] changed = NativeMirrorSyncEngine.snapshotPositions(live, previous);
        assertNotSame(live, changed);
        assertEquals(original, saved[x]);
        assertEquals(edited, changed[x]);
    }

    @Test
    void allowsDeformerCreationAndReparentingWhenBothEndpointsSelected() {
        final ObjectSnapshot preA = artMeshSnapshot(FORM_GUID_A, new float[] {10f, 20f}, 1.0f, 500, PARENT_ROOT);
        final ObjectSnapshot preB = artMeshSnapshot(FORM_GUID_B, new float[] {-10f, 20f}, 1.0f, 500, PARENT_ROOT);
        final ObjectSnapshot curA = artMeshSnapshot(FORM_GUID_A, new float[] {0.2f, 0.4f}, 1.0f, 500, PARENT_DEFORMER);
        final ObjectSnapshot curB = artMeshSnapshot(FORM_GUID_B, new float[] {-0.2f, 0.4f}, 1.0f, 500, PARENT_DEFORMER);

        final EndpointDiff diffA = MirrorEditClassifier.classifyDelta(preA, preA, curA, MirrorSyncChannels.all());
        final EndpointDiff diffB = MirrorEditClassifier.classifyDelta(preB, preB, curB, MirrorSyncChannels.all());

        assertEquals(EditAction.PASS_THROUGH, MirrorEditClassifier.decideUpdateAction(diffA, diffB, true, false));
        assertFalse(MirrorEditClassifier.shouldBlockAtEndEdit(diffA, diffB, diffA, diffB, true));
    }

    @Test
    void allowsDrawOrderAndOpacityEditsWhenBothEndpointsSelected() {
        final ObjectSnapshot preA = artMeshSnapshot(FORM_GUID_A, new float[] {10f, 20f}, 1.0f, 500, PARENT_ROOT);
        final ObjectSnapshot preB = artMeshSnapshot(FORM_GUID_B, new float[] {-10f, 20f}, 1.0f, 500, PARENT_ROOT);
        final ObjectSnapshot curA = artMeshSnapshot(FORM_GUID_A, new float[] {10f, 20f}, 0.5f, 510, PARENT_ROOT);
        final ObjectSnapshot curB = artMeshSnapshot(FORM_GUID_B, new float[] {-10f, 20f}, 0.5f, 510, PARENT_ROOT);

        final EndpointDiff diffA = MirrorEditClassifier.classifyDelta(preA, preA, curA, MirrorSyncChannels.all());
        final EndpointDiff diffB = MirrorEditClassifier.classifyDelta(preB, preB, curB, MirrorSyncChannels.all());

        assertEquals(EditAction.PASS_THROUGH, MirrorEditClassifier.decideUpdateAction(diffA, diffB, true, false));
        assertFalse(MirrorEditClassifier.shouldBlockAtEndEdit(diffA, diffB, diffA, diffB, true));
    }

    @Test
    void allowsParameterKeyBindingWhenBothEndpointsSelectedWithoutConflict() {
        final ObjectSnapshot preA = artMeshSnapshot(FORM_GUID_A, new float[] {10f, 20f}, 1.0f, 500, PARENT_ROOT);
        final ObjectSnapshot preB = artMeshSnapshot(FORM_GUID_B, new float[] {-10f, 20f}, 1.0f, 500, PARENT_ROOT);
        final FormSnapshot existingA = preA.forms().get(FORM_GUID_A);
        final FormSnapshot addedA = new FormSnapshot(
                "form-a-new", new Object(), 1, new float[] {10f, 20f}, 1.0f, 500, 0f, 0f, 0f, 1f, false, false);
        final FormSnapshot existingB = preB.forms().get(FORM_GUID_B);
        final FormSnapshot addedB = new FormSnapshot(
                "form-b-new", new Object(), 1, new float[] {-10f, 20f}, 1.0f, 500, 0f, 0f, 0f, 1f, false, false);
        final ObjectSnapshot curA = new ObjectSnapshot(
                Map.of(FORM_GUID_A, existingA, "form-a-new", addedA),
                STRUCTURE_KEY + "param-y:-1.0,0.0,1.0;",
                PARENT_ROOT);
        final ObjectSnapshot curB = new ObjectSnapshot(
                Map.of(FORM_GUID_B, existingB, "form-b-new", addedB),
                STRUCTURE_KEY + "param-y:-1.0,0.0,1.0;",
                PARENT_ROOT);

        final EndpointDiff diffA = MirrorEditClassifier.classifyDelta(preA, preA, curA, MirrorSyncChannels.all());
        final EndpointDiff diffB = MirrorEditClassifier.classifyDelta(preB, preB, curB, MirrorSyncChannels.all());

        assertEquals(EditAction.PASS_THROUGH, MirrorEditClassifier.decideUpdateAction(diffA, diffB, true, false));
        assertFalse(MirrorEditClassifier.shouldBlockAtEndEdit(diffA, diffB, diffA, diffB, true));
    }

    @Test
    void blocksSimultaneousGeometryDeformationWhenBothEndpointsSelected() {
        final ObjectSnapshot preA = artMeshSnapshot(FORM_GUID_A, new float[] {10f, 20f}, 1.0f, 500, PARENT_ROOT);
        final ObjectSnapshot preB = artMeshSnapshot(FORM_GUID_B, new float[] {-10f, 20f}, 1.0f, 500, PARENT_ROOT);
        final ObjectSnapshot curA = artMeshSnapshot(FORM_GUID_A, new float[] {25f, 20f}, 1.0f, 500, PARENT_ROOT);
        final ObjectSnapshot curB = artMeshSnapshot(FORM_GUID_B, new float[] {5f, 20f}, 1.0f, 500, PARENT_ROOT);

        final EndpointDiff diffA = MirrorEditClassifier.classifyDelta(preA, preA, curA, MirrorSyncChannels.all());
        final EndpointDiff diffB = MirrorEditClassifier.classifyDelta(preB, preB, curB, MirrorSyncChannels.all());

        assertEquals(EditAction.BLOCK_CONFLICT, MirrorEditClassifier.decideUpdateAction(diffA, diffB, true, false));
        assertTrue(MirrorEditClassifier.shouldBlockAtEndEdit(diffA, diffB, diffA, diffB, true));

        // Explicit bulk commands such as Synthesize Corners pass through when both endpoints are selected.
        assertEquals(EditAction.PASS_THROUGH, MirrorEditClassifier.decideUpdateAction(diffA, diffB, true, false, true));
        assertFalse(MirrorEditClassifier.shouldBlockAtEndEdit(diffA, diffB, diffA, diffB, true, true));

        // Ctrl-dragging a parent deformer's default position compensates unselected child coordinates.
        assertTrue(MirrorEditClassifier.isAncestorDeformerCompensation(false, false, true, true));
        assertTrue(MirrorEditClassifier.isAncestorDeformerCompensation(false, false, true, false));
        assertFalse(MirrorEditClassifier.isAncestorDeformerCompensation(true, false, true, true));
        assertFalse(MirrorEditClassifier.isAncestorDeformerCompensation(true, true, true, true));
        assertFalse(MirrorEditClassifier.isAncestorDeformerCompensation(false, false, false, false));
    }

    @Test
    void syncsSingleSideGeometryAndEnabledAttributeWithoutBlockingAtEndEdit() {
        final ObjectSnapshot preA = artMeshSnapshot(FORM_GUID_A, new float[] {10f, 20f}, 1.0f, 500, PARENT_ROOT);
        final ObjectSnapshot preB = artMeshSnapshot(FORM_GUID_B, new float[] {-10f, 20f}, 1.0f, 500, PARENT_ROOT);
        final ObjectSnapshot curA = artMeshSnapshot(FORM_GUID_A, new float[] {10f, 20f}, 1.0f, 520, PARENT_ROOT);

        final EndpointDiff attrDiffA = MirrorEditClassifier.classifyDelta(preA, preA, curA, MirrorSyncChannels.all());
        final EndpointDiff attrDiffB = MirrorEditClassifier.classifyDelta(preB, preB, preB, MirrorSyncChannels.all());
        assertEquals(
                EditAction.SYNC_LEFT_TO_RIGHT,
                MirrorEditClassifier.decideUpdateAction(attrDiffA, attrDiffB, false, false));

        final ObjectSnapshot deformedA = artMeshSnapshot(FORM_GUID_A, new float[] {30f, 20f}, 1.0f, 500, PARENT_ROOT);
        final ObjectSnapshot mirroredB = artMeshSnapshot(FORM_GUID_B, new float[] {-30f, 20f}, 1.0f, 500, PARENT_ROOT);
        final EndpointDiff trailingA =
                MirrorEditClassifier.classifyDelta(preA, deformedA, deformedA, MirrorSyncChannels.all());
        final EndpointDiff trailingB =
                MirrorEditClassifier.classifyDelta(preB, mirroredB, mirroredB, MirrorSyncChannels.all());
        final EndpointDiff sessionA =
                MirrorEditClassifier.classifyDelta(preA, preA, deformedA, MirrorSyncChannels.all());
        final EndpointDiff sessionB =
                MirrorEditClassifier.classifyDelta(preB, preB, mirroredB, MirrorSyncChannels.all());
        assertFalse(MirrorEditClassifier.shouldBlockAtEndEdit(trailingA, trailingB, sessionA, sessionB, false));
    }

    @Test
    void ignoresSingleSideAttributeChangeWhenSyncChannelDisabled() {
        final MirrorSyncChannels geometryOnly = new MirrorSyncChannels(true, false, false, true);
        final ObjectSnapshot preA = artMeshSnapshot(FORM_GUID_A, new float[] {10f, 20f}, 1.0f, 500, PARENT_ROOT);
        final ObjectSnapshot preB = artMeshSnapshot(FORM_GUID_B, new float[] {-10f, 20f}, 1.0f, 500, PARENT_ROOT);
        final ObjectSnapshot curA = artMeshSnapshot(FORM_GUID_A, new float[] {10f, 20f}, 1.0f, 520, PARENT_ROOT);

        final EndpointDiff diffA = MirrorEditClassifier.classifyDelta(preA, preA, curA, geometryOnly);
        final EndpointDiff diffB = MirrorEditClassifier.classifyDelta(preB, preB, preB, geometryOnly);

        assertEquals(EditAction.PASS_THROUGH, MirrorEditClassifier.decideUpdateAction(diffA, diffB, false, false));
    }

    @Test
    void computesPoseOverridesOnlyForAncestorBoundParametersDifferingFromLivePose() {
        final String angleX = "param-angle-x";
        final String angleY = "param-angle-y";
        final String childOnly = "param-pupil-only";
        final String eyeROpen = "param-eye-r-open";

        final Set<String> srcAncestors = Set.of(angleX, angleY);
        final Set<String> dstAncestors = Set.of(angleX, angleY, eyeROpen);
        final Map<String, Float> live = Map.of(angleX, -30f, angleY, 10f, childOnly, 1f, eyeROpen, 1f);

        final Map<String, Float> srcPose = Map.of(angleX, -30f, angleY, 10f, childOnly, 1f);
        final Map<String, Float> dstPose = Map.of(angleX, 30f, angleY, 10f, childOnly, -1f, eyeROpen, 0f);

        assertTrue(NativeMirrorOperations.computePoseOverrides(srcPose, srcAncestors, live)
                .isEmpty());
        assertEquals(
                Map.of(angleX, 30f, eyeROpen, 0f),
                NativeMirrorOperations.computePoseOverrides(dstPose, dstAncestors, live));
    }

    @Test
    void treatsSubEpsilonCoordinateDeltaAsUnchangedAndDetectsAboveEpsilon() {
        final float[] live = {10.0f, 20.0f};
        final float[] saved = NativeMirrorSyncEngine.snapshotPositions(live, null);
        final ObjectSnapshot pre = artMeshSnapshot(FORM_GUID_A, saved, 1.0f, 500, PARENT_ROOT);
        final FormSnapshot prevForm = pre.forms().get(FORM_GUID_A);

        // Sub-epsilon perturbation must reuse saved float[] reference and classify as unchanged
        live[0] = 10.0f + MirrorEditClassifier.FLOAT_DIFF_EPSILON * 0.25f;
        assertSame(saved, NativeMirrorSyncEngine.snapshotPositions(live, prevForm));

        // Above-epsilon perturbation must clone and classify identically under fast-path and full-scan
        live[0] = 10.0f + MirrorEditClassifier.FLOAT_DIFF_EPSILON * 5.0f;
        final float[] changed = NativeMirrorSyncEngine.snapshotPositions(live, prevForm);
        assertNotSame(saved, changed);
        final ObjectSnapshot cur = artMeshSnapshot(FORM_GUID_A, changed, 1.0f, 500, PARENT_ROOT);
        final FormSnapshot curForm = cur.forms().get(FORM_GUID_A);

        final EndpointDiff fullDiff = MirrorEditClassifier.classifyDelta(pre, pre, cur, MirrorSyncChannels.all());
        final EndpointDiff fastDiff = MirrorEditClassifier.classifyDelta(pre, pre, cur, MirrorSyncChannels.all(), true);
        final EndpointDiff singleDiff = MirrorEditClassifier.classifySingleFormDelta(
                pre, pre, cur, prevForm, curForm, MirrorSyncChannels.all());

        assertTrue(fullDiff.geometryChanged());
        assertEquals(fullDiff, fastDiff);
        assertEquals(fullDiff, singleDiff);
    }

    @Test
    void singleFormFastPathMatchesFullClassificationAcrossChannels() {
        final float[] posA = {10.0f, 20.0f};
        final float[] posMoved = {15.0f, 20.0f};
        final ObjectSnapshot pre = artMeshSnapshot(FORM_GUID_A, posA, 1.0f, 500, PARENT_ROOT);
        final FormSnapshot prevForm = pre.forms().get(FORM_GUID_A);
        final MirrorSyncChannels geomOnly = new MirrorSyncChannels(true, false, false, true);

        // Opacity-only change
        final ObjectSnapshot opacityCur = artMeshSnapshot(FORM_GUID_A, posA, 0.5f, 500, PARENT_ROOT);
        assertEquals(
                MirrorEditClassifier.classifyDelta(pre, pre, opacityCur, MirrorSyncChannels.all()),
                MirrorEditClassifier.classifySingleFormDelta(
                        pre, pre, opacityCur, prevForm, opacityCur.forms().get(FORM_GUID_A), MirrorSyncChannels.all()));
        assertEquals(
                MirrorEditClassifier.classifyDelta(pre, pre, opacityCur, geomOnly),
                MirrorEditClassifier.classifySingleFormDelta(
                        pre, pre, opacityCur, prevForm, opacityCur.forms().get(FORM_GUID_A), geomOnly));

        // DrawOrder-only change
        final ObjectSnapshot drawOrderCur = artMeshSnapshot(FORM_GUID_A, posA, 1.0f, 550, PARENT_ROOT);
        assertEquals(
                MirrorEditClassifier.classifyDelta(pre, pre, drawOrderCur, MirrorSyncChannels.all()),
                MirrorEditClassifier.classifySingleFormDelta(
                        pre,
                        pre,
                        drawOrderCur,
                        prevForm,
                        drawOrderCur.forms().get(FORM_GUID_A),
                        MirrorSyncChannels.all()));
        assertEquals(
                MirrorEditClassifier.classifyDelta(pre, pre, drawOrderCur, geomOnly),
                MirrorEditClassifier.classifySingleFormDelta(
                        pre, pre, drawOrderCur, prevForm, drawOrderCur.forms().get(FORM_GUID_A), geomOnly));

        // Combined geometry + attribute change
        final ObjectSnapshot combinedCur = artMeshSnapshot(FORM_GUID_A, posMoved, 0.7f, 520, PARENT_ROOT);
        assertEquals(
                MirrorEditClassifier.classifyDelta(pre, pre, combinedCur, MirrorSyncChannels.all()),
                MirrorEditClassifier.classifySingleFormDelta(
                        pre,
                        pre,
                        combinedCur,
                        prevForm,
                        combinedCur.forms().get(FORM_GUID_A),
                        MirrorSyncChannels.all()));
        assertEquals(
                MirrorEditClassifier.classifyDelta(pre, pre, combinedCur, geomOnly),
                MirrorEditClassifier.classifySingleFormDelta(
                        pre, pre, combinedCur, prevForm, combinedCur.forms().get(FORM_GUID_A), geomOnly));
    }

    private static ObjectSnapshot artMeshSnapshot(
            final String formGuid,
            final float[] positions,
            final float opacity,
            final int drawOrder,
            final String parentDeformerGuid) {
        final FormSnapshot form = new FormSnapshot(
                formGuid, new Object(), 1, positions, opacity, drawOrder, 0f, 0f, 0f, 1f, false, false);
        return new ObjectSnapshot(Map.of(formGuid, form), STRUCTURE_KEY, parentDeformerGuid);
    }
}
