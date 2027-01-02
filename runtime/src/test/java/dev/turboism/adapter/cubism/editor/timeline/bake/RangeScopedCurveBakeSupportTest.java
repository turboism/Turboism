package dev.turboism.adapter.cubism.editor.timeline.bake;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import org.junit.jupiter.api.Test;

final class RangeScopedCurveBakeSupportTest {

    @Test
    void inspectOutOfRangeKeyframesPartitionsBeforeInRangeAndAfter() {
        final FakeCurveBakeHost host = new FakeCurveBakeHost();
        final FakeAttr attr = new FakeAttr();
        attr.rawKeyFrames = new int[] {0, 5, 10, 25, 100, 105, 200};

        final RangeScopedCurveBakeSupport.OutOfRangeKeyframes summary =
                RangeScopedCurveBakeSupport.inspectOutOfRangeKeyframesOnEdt(host, attr, 10, 100);

        assertTrue(summary.hasBefore());
        assertTrue(summary.hasAfter());
        assertTrue(summary.hasAny());
        assertEquals(Set.of(0, 5, 105, 200), summary.preservedFrames());
        assertEquals(Set.of(10, 25, 100), summary.inRangeExistingFrames());
    }

    @Test
    void inspectOutOfRangeKeyframesMarksInRangeUnavailableWhenAttrKeyFramesIsNotIntArray() {
        final FakeCurveBakeHost host = new FakeCurveBakeHost();
        final FakeAttr attr = new FakeAttr();
        attr.rawKeyFrames = null;

        final RangeScopedCurveBakeSupport.OutOfRangeKeyframes nullSummary =
                RangeScopedCurveBakeSupport.inspectOutOfRangeKeyframesOnEdt(host, attr, 10, 100);
        assertFalse(nullSummary.hasBefore());
        assertFalse(nullSummary.hasAfter());
        assertFalse(nullSummary.hasAny());
        assertTrue(nullSummary.preservedFrames().isEmpty());
        assertNull(nullSummary.inRangeExistingFrames());

        attr.rawKeyFrames = "unexpected";
        final RangeScopedCurveBakeSupport.OutOfRangeKeyframes nonArraySummary =
                RangeScopedCurveBakeSupport.inspectOutOfRangeKeyframesOnEdt(host, attr, 10, 100);
        assertNull(nonArraySummary.inRangeExistingFrames());
    }

    @Test
    void emptyRangeProducesZeroDeleteCallsAcrossRawSequencePartialSpliceAndAttrFallback() {
        // 1) fitCurve=false on CMutableSequence over a wide empty range [10, 1000]
        final FakeCurveBakeHost rawHost = new FakeCurveBakeHost();
        final FakeSequence rawSeq = new FakeSequence();
        rawSeq.putPoint(0, 1.0);
        rawSeq.putPoint(1200, 2.0);
        final FakeAttr rawAttr = new FakeAttr(rawSeq);
        final RangeScopedCurveBakeSupport.OutOfRangeKeyframes rawSummary =
                RangeScopedCurveBakeSupport.inspectOutOfRangeKeyframesOnEdt(rawHost, rawAttr, 10, 1000);
        assertNotNull(rawSummary.inRangeExistingFrames());
        assertTrue(rawSummary.inRangeExistingFrames().isEmpty());

        final Map<Integer, Double> baked = new LinkedHashMap<>();
        baked.put(10, 0.25);
        baked.put(500, 0.75);
        baked.put(1000, 0.5);

        RangeScopedCurveBakeSupport.applyRangeScopedBakedCurveOnEdt(
                rawHost, rawAttr, rawSeq, 10, 1000, baked, false, null, rawSummary);

        assertTrue(rawHost.removedSequenceFrames.isEmpty());
        assertTrue(rawHost.removedAttrFrames.isEmpty());
        assertEquals(Set.of(0, 10, 500, 1000, 1200), rawSeq.points.keySet());

        // 2) Partial-range curve-fit splice (fitCurve=true with out-of-range frames)
        final FakeCurveBakeHost spliceHost = new FakeCurveBakeHost();
        final FakeSequence spliceSeq = new FakeSequence();
        spliceSeq.putPoint(0, 1.0);
        spliceSeq.putPoint(1200, 2.0);
        final FakeAttr spliceAttr = new FakeAttr(spliceSeq);
        final RangeScopedCurveBakeSupport.OutOfRangeKeyframes spliceSummary =
                RangeScopedCurveBakeSupport.inspectOutOfRangeKeyframesOnEdt(spliceHost, spliceAttr, 10, 1000);

        RangeScopedCurveBakeSupport.applyRangeScopedBakedCurveOnEdt(
                spliceHost, spliceAttr, spliceSeq, 10, 1000, baked, true, new Object(), spliceSummary);

        assertTrue(spliceHost.removedSequenceFrames.isEmpty());
        assertTrue(spliceHost.removedAttrFrames.isEmpty());
        assertEquals(Set.of(0, 10, 500, 1000, 1200), spliceSeq.points.keySet());

        // 3) Full-range curve fit without mutableSequenceClear
        final FakeCurveBakeHost noClearHost = new FakeCurveBakeHost();
        noClearHost.hasMutableSequenceClear = false;
        final FakeSequence noClearSeq = new FakeSequence();
        final FakeAttr noClearAttr = new FakeAttr(noClearSeq);
        final RangeScopedCurveBakeSupport.OutOfRangeKeyframes noClearSummary =
                RangeScopedCurveBakeSupport.inspectOutOfRangeKeyframesOnEdt(noClearHost, noClearAttr, 10, 1000);

        RangeScopedCurveBakeSupport.applyRangeScopedBakedCurveOnEdt(
                noClearHost, noClearAttr, noClearSeq, 10, 1000, baked, true, new Object(), noClearSummary);

        assertTrue(noClearHost.removedSequenceFrames.isEmpty());
        assertTrue(noClearHost.removedAttrFrames.isEmpty());
        assertEquals(Set.of(10, 500, 1000), noClearSeq.points.keySet());

        // 4) Non-CMutableSequence attr fallback
        final FakeCurveBakeHost fallbackHost = new FakeCurveBakeHost();
        final FakeAttr fallbackAttr = new FakeAttr();
        fallbackAttr.rawKeyFrames = new int[] {0, 1200};
        final RangeScopedCurveBakeSupport.OutOfRangeKeyframes fallbackSummary =
                RangeScopedCurveBakeSupport.inspectOutOfRangeKeyframesOnEdt(fallbackHost, fallbackAttr, 10, 1000);

        RangeScopedCurveBakeSupport.applyRangeScopedBakedCurveOnEdt(
                fallbackHost, fallbackAttr, null, 10, 1000, baked, false, null, fallbackSummary);

        assertTrue(fallbackHost.removedSequenceFrames.isEmpty());
        assertTrue(fallbackHost.removedAttrFrames.isEmpty());
        assertEquals(baked, fallbackAttr.writtenValues);
    }

    @Test
    void sparseExistingKeyframesOnlyRemoveExistingInRangeFramesIncludingCoincidentFrames() {
        final FakeCurveBakeHost host = new FakeCurveBakeHost();
        final FakeSequence seq = new FakeSequence();
        seq.putPoint(-5, 0.1);
        seq.putPoint(10, 0.2);
        seq.putPoint(35, 0.3);
        seq.putPoint(100, 0.4);
        seq.putPoint(150, 0.5);
        final FakeAttr attr = new FakeAttr(seq);

        final RangeScopedCurveBakeSupport.OutOfRangeKeyframes summary =
                RangeScopedCurveBakeSupport.inspectOutOfRangeKeyframesOnEdt(host, attr, 10, 100);

        final Map<Integer, Double> baked = new LinkedHashMap<>();
        baked.put(10, 0.8);
        baked.put(50, 0.9);
        baked.put(100, 1.0);

        RangeScopedCurveBakeSupport.applyRangeScopedBakedCurveOnEdt(
                host, attr, seq, 10, 100, baked, false, null, summary);

        assertEquals(List.of(10, 35, 100), host.removedSequenceFrames);
        assertTrue(host.removedAttrFrames.isEmpty());
        assertEquals(Set.of(-5, 10, 50, 100, 150), seq.points.keySet());
        assertEquals(0.1, seq.points.get(-5).value);
        assertEquals(0.8, seq.points.get(10).value);
        assertEquals(0.9, seq.points.get(50).value);
        assertEquals(1.0, seq.points.get(100).value);
        assertEquals(0.5, seq.points.get(150).value);
    }

    @Test
    void sparsePartialRangeSplicePreservesExteriorBoundaryHandlesAndOutgoingCurveType() {
        final FakeCurveBakeHost host = new FakeCurveBakeHost();
        final FakeSequence seq = new FakeSequence();
        seq.putPoint(0, 0.0);
        final FakeBezierPoint startPoint = seq.putPoint(10, 0.2);
        startPoint.prev.set(7.5f, 0.15, true);
        startPoint.next.set(12.5f, 0.25, false);
        seq.putPoint(40, 0.6);
        final FakeBezierPoint endPoint = seq.putPoint(100, 0.8);
        endPoint.prev.set(95.0f, 0.75, false);
        endPoint.next.set(110.0f, 0.85, true);
        seq.curveTypes.put(100, "STEP");
        seq.putPoint(150, 1.0);
        final FakeAttr attr = new FakeAttr(seq);

        final RangeScopedCurveBakeSupport.OutOfRangeKeyframes summary =
                RangeScopedCurveBakeSupport.inspectOutOfRangeKeyframesOnEdt(host, attr, 10, 100);

        final Map<Integer, Double> baked = new LinkedHashMap<>();
        baked.put(10, 0.3);
        baked.put(60, 0.5);
        baked.put(100, 0.9);

        RangeScopedCurveBakeSupport.applyRangeScopedBakedCurveOnEdt(
                host, attr, seq, 10, 100, baked, true, new Object(), summary);

        assertEquals(List.of(10, 40, 100), host.removedSequenceFrames);
        assertEquals(Set.of(0, 10, 60, 100, 150), seq.points.keySet());

        final FakeBezierPoint updatedStart = seq.points.get(10);
        assertEquals(7.5f, updatedStart.prev.pos);
        assertEquals(0.15, updatedStart.prev.value);
        assertTrue(updatedStart.prev.corner);

        final FakeBezierPoint updatedEnd = seq.points.get(100);
        assertEquals(110.0f, updatedEnd.next.pos);
        assertEquals(0.85, updatedEnd.next.value);
        assertTrue(updatedEnd.next.corner);
        assertEquals("STEP", seq.curveTypes.get(100));
    }

    @Test
    void sparseRawSequencePreservesExteriorBoundaryHandlesAndOutgoingCurveType() {
        final FakeCurveBakeHost host = new FakeCurveBakeHost();
        final FakeSequence seq = new FakeSequence();
        seq.putPoint(0, 0.0);
        final FakeBezierPoint startPoint = seq.putPoint(10, 0.2);
        startPoint.prev.set(6.0f, 0.1, true);
        seq.putPoint(50, 0.5);
        final FakeBezierPoint endPoint = seq.putPoint(100, 0.8);
        endPoint.next.set(112.0f, 0.9, true);
        seq.curveTypes.put(100, "INVERSE_STEP");
        seq.putPoint(150, 1.0);
        final FakeAttr attr = new FakeAttr(seq);

        final RangeScopedCurveBakeSupport.OutOfRangeKeyframes summary =
                RangeScopedCurveBakeSupport.inspectOutOfRangeKeyframesOnEdt(host, attr, 10, 100);

        final Map<Integer, Double> baked = new LinkedHashMap<>();
        baked.put(10, 0.25);
        baked.put(100, 0.75);

        RangeScopedCurveBakeSupport.applyRangeScopedBakedCurveOnEdt(
                host, attr, seq, 10, 100, baked, false, null, summary);

        assertEquals(List.of(10, 50, 100), host.removedSequenceFrames);
        final FakeBezierPoint updatedStart = seq.points.get(10);
        assertEquals(6.0f, updatedStart.prev.pos);
        assertEquals(0.1, updatedStart.prev.value);
        assertTrue(updatedStart.prev.corner);

        final FakeBezierPoint updatedEnd = seq.points.get(100);
        assertEquals(112.0f, updatedEnd.next.pos);
        assertEquals(0.9, updatedEnd.next.value);
        assertTrue(updatedEnd.next.corner);
        assertEquals("INVERSE_STEP", seq.curveTypes.get(100));
    }

    @Test
    void nullAttrKeyFramesFallsBackToFrameByFrameClearingOnSequenceAndAttrPaths() {
        // 1) Sequence path fallback
        final FakeCurveBakeHost seqHost = new FakeCurveBakeHost();
        final FakeSequence seq = new FakeSequence();
        seq.putPoint(12, 0.5);
        final FakeAttr seqAttr = new FakeAttr(seq);
        seqAttr.overrideRawKeyFrames = true;
        seqAttr.rawKeyFrames = null;

        final RangeScopedCurveBakeSupport.OutOfRangeKeyframes seqSummary =
                RangeScopedCurveBakeSupport.inspectOutOfRangeKeyframesOnEdt(seqHost, seqAttr, 10, 15);
        assertNull(seqSummary.inRangeExistingFrames());

        final Map<Integer, Double> baked = Map.of(10, 0.1, 15, 0.9);
        RangeScopedCurveBakeSupport.applyRangeScopedBakedCurveOnEdt(
                seqHost, seqAttr, seq, 10, 15, baked, false, null, seqSummary);

        assertEquals(List.of(10, 11, 12, 13, 14, 15), seqHost.removedSequenceFrames);
        assertEquals(Set.of(10, 15), seq.points.keySet());

        // 2) Non-CMutableSequence attr fallback
        final FakeCurveBakeHost attrHost = new FakeCurveBakeHost();
        final FakeAttr fallbackAttr = new FakeAttr();
        fallbackAttr.rawKeyFrames = null;

        final RangeScopedCurveBakeSupport.OutOfRangeKeyframes attrSummary =
                RangeScopedCurveBakeSupport.inspectOutOfRangeKeyframesOnEdt(attrHost, fallbackAttr, 10, 15);
        assertNull(attrSummary.inRangeExistingFrames());

        RangeScopedCurveBakeSupport.applyRangeScopedBakedCurveOnEdt(
                attrHost, fallbackAttr, null, 10, 15, baked, false, null, attrSummary);

        assertEquals(List.of(10, 11, 12, 13, 14, 15), attrHost.removedAttrFrames);
        assertEquals(baked, fallbackAttr.writtenValues);
    }

    private static final class FakeAttr {
        final FakeSequence sequence;
        boolean overrideRawKeyFrames;
        Object rawKeyFrames;
        final Map<Integer, Double> writtenValues = new LinkedHashMap<>();

        FakeAttr() {
            this.sequence = null;
            this.overrideRawKeyFrames = true;
        }

        FakeAttr(final FakeSequence sequence) {
            this.sequence = sequence;
            this.overrideRawKeyFrames = false;
        }

        Object keyFrames() {
            if (overrideRawKeyFrames) {
                return rawKeyFrames;
            }
            return sequence.points.keySet().stream().mapToInt(Integer::intValue).toArray();
        }
    }

    private static final class FakeCtrlPoint {
        float pos;
        double value;
        boolean corner;

        void set(final float pos, final double value, final boolean corner) {
            this.pos = pos;
            this.value = value;
            this.corner = corner;
        }
    }

    private static final class FakeBezierPoint {
        final int frame;
        double value;
        final FakeCtrlPoint prev = new FakeCtrlPoint();
        final FakeCtrlPoint next = new FakeCtrlPoint();

        FakeBezierPoint(final int frame, final double value) {
            this.frame = frame;
            this.value = value;
        }
    }

    private static final class FakeSequence {
        final TreeMap<Integer, FakeBezierPoint> points = new TreeMap<>();
        final Map<Integer, Object> curveTypes = new LinkedHashMap<>();

        FakeBezierPoint putPoint(final int frame, final double value) {
            final FakeBezierPoint point = new FakeBezierPoint(frame, value);
            points.put(frame, point);
            return point;
        }
    }

    private static final class FakeCurveBakeHost implements RangeScopedCurveBakeSupport.CurveBakeHost {
        final List<Integer> removedSequenceFrames = new ArrayList<>();
        final List<Integer> removedAttrFrames = new ArrayList<>();
        boolean hasMutableSequenceClear = true;

        @Override
        public Object attrKeyFrames(final Object nativeAttr) {
            return ((FakeAttr) nativeAttr).keyFrames();
        }

        @Override
        public boolean isMutableSequence(final Object valueData) {
            return valueData instanceof FakeSequence;
        }

        @Override
        public boolean hasAttrRemoveValueAuto() {
            return true;
        }

        @Override
        public void attrRemoveValueAuto(final Object nativeAttr, final int frame) {
            removedAttrFrames.add(frame);
            final FakeAttr attr = (FakeAttr) nativeAttr;
            attr.writtenValues.remove(frame);
            if (attr.sequence != null) {
                attr.sequence.points.remove(frame);
                attr.sequence.curveTypes.remove(frame);
            }
        }

        @Override
        public void attrSetValueAuto(final Object nativeAttr, final int frame, final double value) {
            final FakeAttr attr = (FakeAttr) nativeAttr;
            attr.writtenValues.put(frame, value);
            if (attr.sequence != null) {
                attr.sequence.putPoint(frame, value);
            }
        }

        @Override
        public boolean hasMutableSequenceRemoveDoubleValueAuto() {
            return true;
        }

        @Override
        public void mutableSequenceRemoveDoubleValueAuto(final Object sequence, final int frame) {
            removedSequenceFrames.add(frame);
            final FakeSequence seq = (FakeSequence) sequence;
            seq.points.remove(frame);
            seq.curveTypes.remove(frame);
        }

        @Override
        public boolean hasMutableSequenceSetDoubleValueAuto() {
            return true;
        }

        @Override
        public void mutableSequenceSetDoubleValueAuto(final Object sequence, final int frame, final double value) {
            ((FakeSequence) sequence).putPoint(frame, value);
        }

        @Override
        public boolean hasMutableSequenceClear() {
            return hasMutableSequenceClear;
        }

        @Override
        public void mutableSequenceClear(final Object sequence) {
            final FakeSequence seq = (FakeSequence) sequence;
            seq.points.clear();
            seq.curveTypes.clear();
        }

        @Override
        public boolean hasMutableSequenceForceUpdate() {
            return true;
        }

        @Override
        public void mutableSequenceForceUpdate(final Object sequence) {}

        @Override
        public Object readMutableSequenceCompanion() {
            return new Object();
        }

        @Override
        public boolean hasMutableSequenceOptimizeCurve() {
            return true;
        }

        @Override
        public void mutableSequenceOptimizeCurve(final Object companion, final Object sequence) {
            final FakeSequence seq = (FakeSequence) sequence;
            for (final FakeBezierPoint point : seq.points.values()) {
                point.prev.set(point.frame - 1.0f, point.value, false);
                point.next.set(point.frame + 1.0f, point.value, false);
                seq.curveTypes.put(point.frame, "BEZIER");
            }
        }

        @Override
        public boolean hasOutgoingCurveTypeHandles() {
            return true;
        }

        @Override
        public Object mutableSequenceCurveType(final Object sequence, final int frame) {
            return ((FakeSequence) sequence).curveTypes.get(frame);
        }

        @Override
        public void mutableSequenceSetCurveType(final Object sequence, final int frame, final Object curveType) {
            ((FakeSequence) sequence).curveTypes.put(frame, curveType);
        }

        @Override
        public boolean hasMutableSequencePoint() {
            return true;
        }

        @Override
        public Object mutableSequencePoint(final Object sequence, final int frame) {
            return ((FakeSequence) sequence).points.get(frame);
        }

        @Override
        public boolean hasBoundaryHandleHandles() {
            return true;
        }

        @Override
        public boolean hasPartialRangeSpliceHandles() {
            return true;
        }

        @Override
        public Object createMutableSequence(final Object nativeAttr, final double baseValue) {
            return new FakeSequence();
        }

        @Override
        public Object mutableSequencePoints(final Object sequence) {
            return ((FakeSequence) sequence).points.values().toArray();
        }

        @Override
        public int bezierPointPos(final Object point) {
            return ((FakeBezierPoint) point).frame;
        }

        @Override
        public double bezierPointValue(final Object point) {
            return ((FakeBezierPoint) point).value;
        }

        @Override
        public Object bezierPointPrev(final Object point) {
            return ((FakeBezierPoint) point).prev;
        }

        @Override
        public Object bezierPointNext(final Object point) {
            return ((FakeBezierPoint) point).next;
        }

        @Override
        public float bezierCtrlPointPos(final Object ctrlPoint) {
            return ((FakeCtrlPoint) ctrlPoint).pos;
        }

        @Override
        public double bezierCtrlPointValue(final Object ctrlPoint) {
            return ((FakeCtrlPoint) ctrlPoint).value;
        }

        @Override
        public boolean bezierCtrlPointCorner(final Object ctrlPoint) {
            return ((FakeCtrlPoint) ctrlPoint).corner;
        }

        @Override
        public void writeBezierCtrlPoint(
                final Object ctrlPoint, final float pos, final double value, final boolean corner) {
            ((FakeCtrlPoint) ctrlPoint).set(pos, value, corner);
        }
    }
}
