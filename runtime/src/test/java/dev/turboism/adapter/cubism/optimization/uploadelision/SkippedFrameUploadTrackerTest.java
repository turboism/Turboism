package dev.turboism.adapter.cubism.optimization.uploadelision;

import static org.junit.jupiter.api.Assertions.*;

import java.lang.ref.ReferenceQueue;
import java.lang.ref.WeakReference;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.DoubleBuffer;
import java.nio.FloatBuffer;
import java.nio.IntBuffer;
import org.junit.jupiter.api.Test;

/**
 * Semantics of the skipped-frame upload tracker: a baseline is recorded by
 * every executed upload and a repeat may only be suppressed while the
 * frame-skipped flag and the leg gate are both live. Buffer name, byte size,
 * buffer object identity (identity mode) or payload bytes (content mode) and
 * position/limit all participate in the match; context changes, non-skipped
 * frames and lifecycle/exception clears wipe the table. Pass reasons and
 * per-kind counters are reconciled per scenario.
 */
public class SkippedFrameUploadTrackerTest {

    private final Object gl = new Object();
    private final IntBuffer buffer = IntBuffer.allocate(8);

    private boolean upload(
            final SkippedFrameUploadTracker tracker,
            final Object context,
            final int name,
            final long size,
            final Object payload,
            final int position,
            final int limit,
            final boolean skipped,
            final boolean armed) {
        boolean elided = tracker.consider(
                context, name, size, payload, position, limit, skipped, armed, SkippedFrameUploadTracker.Kind.INDEX);
        if (!elided) {
            tracker.uploadReturned(context);
            tracker.checkedError(context, 0);
        }
        return elided;
    }

    private boolean upload(final SkippedFrameUploadTracker tracker) {
        return upload(tracker, gl, 7, 16, buffer, 0, 8, true, true);
    }

    private boolean consult(SkippedFrameUploadTracker tracker) {
        return tracker.consider(gl, 7, 16, buffer, 0, 8, true, true, SkippedFrameUploadTracker.Kind.INDEX);
    }

    @Test
    void candidatesAndNormalReturnsCannotEstablishGpuBaseline() {
        var tracker = new SkippedFrameUploadTracker(SkippedFrameUploadTracker.Compare.CONTENT);
        assertFalse(consult(tracker));
        tracker.checkedError(gl, 0); // Check before the upload cannot confirm it.
        assertFalse(consult(tracker));
        tracker.uploadReturned(gl);
        assertFalse(consult(tracker)); // Native return alone cannot confirm it either.
        tracker.uploadReturned(gl);
        tracker.checkedError(new Object(), 0); // Wrong GL cannot confirm this upload.
        assertFalse(consult(tracker));
        tracker.uploadReturned(gl);
        tracker.checkedError(gl, 0);
        assertTrue(consult(tracker));
    }

    @Test
    void silentGlErrorsInvalidateBothConfirmedAndPendingUploads() {
        var tracker = new SkippedFrameUploadTracker(SkippedFrameUploadTracker.Compare.CONTENT);
        assertFalse(consult(tracker));
        tracker.uploadReturned(gl);
        tracker.checkedError(gl, 1282); // GL error with no Java exception.
        assertFalse(consult(tracker));
        tracker.uploadReturned(gl);
        tracker.checkedError(gl, 0);
        assertTrue(consult(tracker));
        tracker.checkedError(gl, 1285);
        assertFalse(consult(tracker));
    }

    @Test
    void lifecycleBetweenUploadAndCheckDiscardsCandidate() {
        var tracker = new SkippedFrameUploadTracker(SkippedFrameUploadTracker.Compare.CONTENT);
        assertFalse(consult(tracker));
        tracker.uploadReturned(gl);
        tracker.clearedExternally(SkippedFrameUploadTracker.ClearKind.LIFECYCLE);
        tracker.checkedError(gl, 0);
        assertFalse(consult(tracker));
    }

    @Test
    void firstUploadPassesThenMatchingRepeatElides() {
        SkippedFrameUploadTracker tracker = new SkippedFrameUploadTracker();
        assertFalse(upload(tracker), "first upload establishes the baseline");
        assertTrue(upload(tracker), "identical repeat on a skipped frame elides");
        assertTrue(upload(tracker), "further repeats still elide");
        var stats = tracker.snapshot(true);
        assertEquals(3L, stats.get("calls"));
        assertEquals(1L, stats.get("passed"));
        assertEquals(2L, stats.get("elided"));
        assertEquals(1L, stats.get("passNoBaseline"));
        assertEquals(3L, stats.get("indexCalls"));
        assertEquals(2L, stats.get("indexElided"));
        assertEquals(1L, stats.get("indexPassed"));
        assertEquals(0L, stats.get("floatCalls"));
    }

    @Test
    void disarmedGateAndNonSkippedFramesAlwaysPass() {
        SkippedFrameUploadTracker tracker = new SkippedFrameUploadTracker();
        assertFalse(upload(tracker));
        assertFalse(upload(tracker, gl, 7, 16, buffer, 0, 8, true, false), "disarmed gate never elides");
        assertFalse(upload(tracker, gl, 7, 16, buffer, 0, 8, false, true), "non-skipped frame never elides");
        var stats = tracker.snapshot(false);
        assertEquals(3L, stats.get("calls"));
        assertEquals(0L, stats.get("elided"));
        assertEquals(1L, stats.get("nonSkippedClears"));
        assertEquals(2L, stats.get("passGate"), "disarmed and non-skipped passes count as gate passes");
    }

    @Test
    void changedSignatureFieldsEachDefeatTheMatch() {
        SkippedFrameUploadTracker tracker = new SkippedFrameUploadTracker();
        // Every pass re-records the baseline, so probes interleave with
        // explicit re-baselining back to (7, 16, buffer, 0..8).
        assertFalse(upload(tracker), "first upload establishes the baseline");
        assertFalse(upload(tracker, gl, 7, 32, buffer, 0, 8, true, true), "changed byte size passes");
        assertFalse(
                upload(tracker, gl, 7, 16, buffer, 0, 8, true, true),
                "re-baseline is also a size mismatch against the recorded 32");
        assertFalse(
                upload(tracker, gl, 7, 16, IntBuffer.allocate(8), 0, 8, true, true), "changed buffer object passes");
        assertFalse(
                upload(tracker, gl, 7, 16, buffer, 0, 8, true, true),
                "the previous buffer object is now a mismatch too");
        assertFalse(upload(tracker, gl, 7, 16, buffer, 1, 8, true, true), "changed position passes");
        assertFalse(upload(tracker, gl, 7, 16, buffer, 0, 4, true, true), "changed limit passes");
        assertFalse(
                upload(tracker, gl, 7, 16, buffer, 0, 8, true, true),
                "re-baseline is a region mismatch against (1,8)→recorded (0,4)");
        assertTrue(upload(tracker), "the re-recorded signature elides");
        assertFalse(upload(tracker, gl, 8, 16, buffer, 0, 8, true, true), "changed buffer name passes");
        assertTrue(upload(tracker, gl, 8, 16, buffer, 0, 8, true, true), "the just-recorded signature still elides");
        var stats = tracker.snapshot(true);
        assertEquals(11L, stats.get("calls"));
        assertEquals(9L, stats.get("passed"));
        assertEquals(2L, stats.get("elided"));
        assertEquals(2L, stats.get("passSize"));
        assertEquals(2L, stats.get("passBuffer"));
        assertEquals(3L, stats.get("passRegion"), "position, limit and re-baseline");
        assertEquals(2L, stats.get("passNoBaseline"), "first upload plus the unseen name 8 baseline");
    }

    @Test
    void nonSkippedFrameClearsWithoutRecordingAndResumesWithOneFrameWarmup() {
        SkippedFrameUploadTracker tracker = new SkippedFrameUploadTracker();
        assertFalse(upload(tracker));
        assertTrue(upload(tracker));
        // Non-skipped frame: first call clears stale entries and does not record a baseline.
        assertFalse(upload(tracker, gl, 7, 16, buffer, 0, 8, false, true));
        assertFalse(upload(tracker, gl, 9, 16, buffer, 0, 8, false, true), "same non-skipped run does not clear again");
        var mid = tracker.snapshot(true);
        assertEquals(1L, mid.get("nonSkippedClears"), "the clear happens once per non-skipped run");
        assertEquals(0L, mid.get("entries"), "non-skipped uploads must not occupy table slots");
        assertEquals(2L, mid.get("passGate"));
        // Skipped frame resumes: first skipped frame re-establishes baselines, second elides.
        assertFalse(upload(tracker, gl, 9, 16, buffer, 0, 8, true, true));
        assertFalse(upload(tracker, gl, 7, 16, buffer, 0, 8, true, true));
        assertTrue(upload(tracker, gl, 9, 16, buffer, 0, 8, true, true));
        assertTrue(upload(tracker, gl, 7, 16, buffer, 0, 8, true, true));
    }

    @Test
    void consecutiveActiveFramesAvoidSnapshotCopiesAndSlotsThenResumeElisionOnSecondSkippedFrame() throws Exception {
        final SkippedFrameUploadTracker tracker =
                new SkippedFrameUploadTracker(SkippedFrameUploadTracker.Compare.CONTENT);
        final FloatBuffer payload = FloatBuffer.wrap(new float[] {1f, 2f, 3f, 4f});

        for (int i = 0; i < 10; i++) {
            assertFalse(
                    tracker.consider(gl, 7 + i, 16, payload, 0, 4, false, true, SkippedFrameUploadTracker.Kind.FLOAT),
                    "active frame upload must pass immediately");
            assertFalse(tracker.hasPendingCandidate(), "active frame must not leave a pending candidate");
            assertNull(field(tracker, "candidate"), "active frame must keep candidate null");
        }
        final var activeStats = tracker.snapshot(true);
        assertEquals(10L, activeStats.get("calls"));
        assertEquals(10L, activeStats.get("passed"));
        assertEquals(10L, activeStats.get("passGate"));
        assertEquals(0L, activeStats.get("elided"));
        assertEquals(0L, activeStats.get("entries"));
        assertEquals(0L, activeStats.get("peakEntries"));
        assertEquals(0L, activeStats.get("snapshotBytes"));
        assertEquals(0L, activeStats.get("snapshotBytesPeak"));
        assertEquals(0L, activeStats.get("nonSkippedClears"));

        // Transition to consecutive skipped frames: frame 1 establishes baseline, frame 2 elides after error check.
        assertFalse(
                tracker.consider(gl, 7, 16, payload, 0, 4, true, true, SkippedFrameUploadTracker.Kind.FLOAT),
                "first skipped frame establishes baseline");
        assertTrue(tracker.hasPendingCandidate());
        tracker.uploadReturned(gl);
        tracker.checkedError(gl, 0);

        assertTrue(
                tracker.consider(
                        gl,
                        7,
                        16,
                        FloatBuffer.wrap(new float[] {1f, 2f, 3f, 4f}),
                        0,
                        4,
                        true,
                        true,
                        SkippedFrameUploadTracker.Kind.FLOAT),
                "second consecutive skipped frame must elide after confirmation");
        assertFalse(tracker.hasPendingCandidate(), "elided upload must not leave a pending candidate");

        final var skippedStats = tracker.snapshot(true);
        assertEquals(12L, skippedStats.get("calls"));
        assertEquals(1L, skippedStats.get("elided"));
        assertEquals(1L, skippedStats.get("contentElided"));
        assertEquals(16L, skippedStats.get("snapshotBytes"));
        assertEquals(16L, skippedStats.get("snapshotBytesPeak"));
        assertEquals(1L, skippedStats.get("entries"));
    }

    @Test
    void contextSwitchClearsEverything() {
        SkippedFrameUploadTracker tracker = new SkippedFrameUploadTracker();
        assertFalse(upload(tracker));
        assertTrue(upload(tracker));
        Object other = new Object();
        assertFalse(
                upload(tracker, other, 7, 16, buffer, 0, 8, true, true), "new context establishes its own baseline");
        assertFalse(
                upload(tracker, gl, 7, 16, buffer, 0, 8, true, true),
                "returning to the first context cannot reuse cleared entries");
        var stats = tracker.snapshot(true);
        assertEquals(
                3L, stats.get("contextClears"), "initial null→gl adoption, switch away, and switch back each clear");
        assertEquals(1L, stats.get("elided"));
        assertEquals(3L, stats.get("passed"));
    }

    @Test
    void lifecycleAndExceptionClearsInvalidate() {
        SkippedFrameUploadTracker tracker = new SkippedFrameUploadTracker();
        assertFalse(upload(tracker));
        tracker.clearedExternally(SkippedFrameUploadTracker.ClearKind.LIFECYCLE);
        assertFalse(upload(tracker), "buffer regeneration invalidates the baseline");
        assertTrue(upload(tracker));
        tracker.clearedExternally(SkippedFrameUploadTracker.ClearKind.EXCEPTION);
        assertFalse(upload(tracker), "an upload exception invalidates the baseline");
        var stats = tracker.snapshot(true);
        assertEquals(1L, stats.get("contextClears"), "initial context adoption");
        assertEquals(1L, stats.get("lifecycleClears"));
        assertEquals(1L, stats.get("exceptionClears"));
        assertEquals(3L, stats.get("clears"));
        assertEquals(3L, stats.get("passed"));
        assertEquals(1L, stats.get("elided"));
    }

    @Test
    void entriesReflectLiveBaselinesAndCountersReconcile() {
        SkippedFrameUploadTracker tracker = new SkippedFrameUploadTracker();
        assertFalse(upload(tracker, gl, 1, 16, buffer, 0, 8, true, true));
        assertFalse(upload(tracker, gl, 2, 16, buffer, 0, 8, true, true));
        assertEquals(2L, tracker.snapshot(true).get("entries"));
        assertTrue(upload(tracker, gl, 1, 16, buffer, 0, 8, true, true));
        tracker.clearedExternally(SkippedFrameUploadTracker.ClearKind.EXCEPTION);
        assertEquals(0L, tracker.snapshot(true).get("entries"));
        var stats = tracker.snapshot(true);
        assertEquals(
                stats.get("calls").longValue(),
                stats.get("elided") + stats.get("passed"),
                "every consult either elides or passes");
    }

    @Test
    void contentModeElidesEqualBytesAcrossDifferentBufferObjects() {
        SkippedFrameUploadTracker tracker = new SkippedFrameUploadTracker(SkippedFrameUploadTracker.Compare.CONTENT);
        FloatBuffer first = FloatBuffer.wrap(new float[] {1f, 2f, 3f, 4f});
        FloatBuffer same = FloatBuffer.wrap(new float[] {1f, 2f, 3f, 4f});
        FloatBuffer different = FloatBuffer.wrap(new float[] {1f, 2f, 9f, 4f});

        assertFalse(upload(tracker, gl, 7, 16, first, 0, 4, true, true), "first upload records the snapshot");
        assertTrue(
                upload(tracker, gl, 7, 16, same, 0, 4, true, true),
                "a different buffer object with equal bytes elides in content mode");
        assertFalse(
                upload(tracker, gl, 7, 16, different, 0, 4, true, true),
                "different bytes pass and refresh the snapshot");
        assertTrue(
                upload(tracker, gl, 7, 16, FloatBuffer.wrap(new float[] {1f, 2f, 9f, 4f}), 0, 4, true, true),
                "the refreshed snapshot elides");

        var stats = tracker.snapshot(true);
        assertEquals(4L, stats.get("calls"));
        assertEquals(2L, stats.get("elided"));
        assertEquals(2L, stats.get("contentElided"), "both elisions came from compare");
        assertEquals(2L, stats.get("passed"));
        assertEquals(3L, stats.get("compares"), "compare runs on every meta-matching consult, identity included");
        assertEquals(16L, stats.get("snapshotBytes"), "one 16-byte snapshot retained");
        assertTrue(stats.get("compareNanos") >= 0L);
        assertEquals(1L, stats.get("passContent"));
        assertEquals(1L, stats.get("passNoBaseline"));
        assertEquals(1L, stats.get("mode"), "content mode marker");
    }

    @Test
    void contentModeDetectsInPlaceMutationOfTheBaselineBuffer() {
        SkippedFrameUploadTracker tracker = new SkippedFrameUploadTracker(SkippedFrameUploadTracker.Compare.CONTENT);
        float[] backing = {5f, 6f, 7f, 8f};
        FloatBuffer shared = FloatBuffer.wrap(backing);

        assertFalse(upload(tracker, gl, 7, 16, shared, 0, 4, true, true));
        backing[1] = -1f; // host refills the same buffer object in place
        assertFalse(
                upload(tracker, gl, 7, 16, shared, 0, 4, true, true),
                "identity alone must not elide in content mode — bytes changed");
        var stats = tracker.snapshot(true);
        assertEquals(1L, stats.get("passContent"));
        assertEquals(0L, stats.get("elided"));
    }

    @Test
    void contentModeComparesFloatPayloadsBitwise() {
        SkippedFrameUploadTracker tracker = new SkippedFrameUploadTracker(SkippedFrameUploadTracker.Compare.CONTENT);
        // Distinct quiet NaN payloads compare equal under FloatBuffer.mismatch;
        // upload equality must instead preserve their raw bits.
        final FloatBuffer quiet = FloatBuffer.wrap(new float[] {Float.NaN, 1f});
        final FloatBuffer payload = FloatBuffer.wrap(new float[] {Float.intBitsToFloat(0x7fc00001), 1f});
        final FloatBuffer quietRepeat = FloatBuffer.wrap(new float[] {Float.NaN, 1f});
        final FloatBuffer negativeZero = FloatBuffer.wrap(new float[] {-0.0f, 1f});
        final FloatBuffer positiveZero = FloatBuffer.wrap(new float[] {0.0f, 1f});

        assertFalse(upload(tracker, gl, 7, 8, quiet, 0, 2, true, true), "first upload records the snapshot");
        assertFalse(
                upload(tracker, gl, 7, 8, payload, 0, 2, true, true), "a different NaN payload is not the same upload");
        assertFalse(upload(tracker, gl, 7, 8, quietRepeat, 0, 2, true, true), "re-baseline after the payload-NaN pass");
        assertTrue(upload(tracker, gl, 7, 8, quietRepeat, 0, 2, true, true), "identical NaN payload bits still elide");

        assertFalse(upload(tracker, gl, 8, 8, negativeZero, 0, 2, true, true), "baseline with -0.0f");
        assertFalse(
                upload(tracker, gl, 8, 8, positiveZero, 0, 2, true, true),
                "+0.0f must not elide against a -0.0f baseline");
        assertTrue(upload(tracker, gl, 8, 8, positiveZero, 0, 2, true, true), "the re-recorded +0.0f baseline elides");

        var stats = tracker.snapshot(true);
        assertEquals(2L, stats.get("elided"));
        assertEquals(3L, stats.get("passContent"), "two NaN payload changes and one signed-zero change");
    }

    @Test
    void contentModeComparesDoublePayloadsBitwise() {
        SkippedFrameUploadTracker tracker = new SkippedFrameUploadTracker(SkippedFrameUploadTracker.Compare.CONTENT);
        final java.nio.DoubleBuffer quiet = java.nio.DoubleBuffer.wrap(new double[] {Double.NaN, 1.0});
        final java.nio.DoubleBuffer payload =
                java.nio.DoubleBuffer.wrap(new double[] {Double.longBitsToDouble(0x7ff8000000000001L), 1.0});
        assertFalse(upload(tracker, gl, 7, 16, quiet, 0, 2, true, true));
        assertFalse(upload(tracker, gl, 7, 16, payload, 0, 2, true, true), "a different NaN payload must not elide");
        assertFalse(
                upload(
                        tracker,
                        gl,
                        7,
                        16,
                        java.nio.DoubleBuffer.wrap(new double[] {Double.NaN, 1.0}),
                        0,
                        2,
                        true,
                        true),
                "re-baseline after the payload-NaN pass");
        assertTrue(
                upload(
                        tracker,
                        gl,
                        7,
                        16,
                        java.nio.DoubleBuffer.wrap(new double[] {Double.NaN, 1.0}),
                        0,
                        2,
                        true,
                        true),
                "the re-recorded baseline elides");
        assertEquals(3L, tracker.snapshot(true).get("compares"), "compare runs only on meta-matching consults");
    }

    @Test
    void contentModeComparesDoubleSignedZeroInDirectSlices() {
        SkippedFrameUploadTracker tracker = new SkippedFrameUploadTracker(SkippedFrameUploadTracker.Compare.CONTENT);
        java.nio.DoubleBuffer buffer = java.nio.ByteBuffer.allocateDirect(32).asDoubleBuffer();
        buffer.put(1, -0.0d).put(2, 1d).position(1).limit(3);
        assertFalse(upload(tracker, gl, 9, 16, buffer, 1, 3, true, true));
        assertTrue(upload(tracker, gl, 9, 16, buffer, 1, 3, true, true));
        buffer.put(1, +0.0d);
        assertFalse(upload(tracker, gl, 9, 16, buffer, 1, 3, true, true));
        assertTrue(upload(tracker, gl, 9, 16, buffer, 1, 3, true, true));
        assertEquals(1, buffer.position());
        assertEquals(3, buffer.limit());
    }

    @Test
    void contentModeDoesNotRetainTheHostBuffer() throws Exception {
        SkippedFrameUploadTracker tracker = new SkippedFrameUploadTracker(SkippedFrameUploadTracker.Compare.CONTENT);
        final FloatBuffer host = FloatBuffer.wrap(new float[] {1f, 2f});
        assertFalse(upload(tracker, gl, 7, 8, host, 0, 2, true, true));
        final Object entry = occupiedEntry(tracker);
        assertNull(field(entry, "buffer"), "content mode must not keep a strong reference to the host buffer");
        assertNotNull(field(entry, "snapshot"), "the payload snapshot is retained");
    }

    @Test
    void clearAllReleasesHostReferences() throws Exception {
        SkippedFrameUploadTracker tracker = new SkippedFrameUploadTracker();
        assertFalse(upload(tracker));
        assertFalse(upload(tracker, gl, 9, 16, IntBuffer.allocate(8), 0, 8, true, true));
        for (final Object entry : entries(tracker)) {
            assertThrows(
                    NoSuchFieldException.class,
                    () -> entry.getClass().getDeclaredField("gl"),
                    "Entry must not declare a strong gl reference field");
            break;
        }
        tracker.clearedExternally(SkippedFrameUploadTracker.ClearKind.LIFECYCLE);
        for (final Object entry : entries(tracker)) {
            assertNull(field(entry, "buffer"), "cleared entry must not retain the host buffer");
            assertNull(field(entry, "snapshot"));
        }
        assertEquals(0L, tracker.snapshot(true).get("entries"));
        assertFalse(upload(tracker), "first upload after release establishes a new baseline");
        assertTrue(upload(tracker), "the new baseline remains usable");
        tracker.observerFailed();
        for (Object entry : entries(tracker)) {
            assertNull(field(entry, "buffer"));
        }
    }

    @Test
    void weakGlIsReclaimedWithoutClearAllAndSubsequentContextDoesNotFalselyElide() throws Exception {
        final SkippedFrameUploadTracker tracker =
                new SkippedFrameUploadTracker(SkippedFrameUploadTracker.Compare.CONTENT);
        final ReferenceQueue<Object> queue = new ReferenceQueue<>();
        final WeakReference<Object> weakGl = recordTemporaryGlUpload(tracker, queue);

        boolean reclaimed = false;
        for (int attempt = 0; attempt < 20; attempt++) {
            System.gc();
            if (queue.remove(50L) == weakGl || weakGl.get() == null) {
                reclaimed = true;
                break;
            }
        }
        assertTrue(reclaimed, "GL object must be reclaimable without calling clearAll()");

        final Object replacementGl = new Object();
        final FloatBuffer repeat = FloatBuffer.wrap(new float[] {1f, 2f, 3f, 4f});
        assertFalse(
                upload(tracker, replacementGl, 7, 16, repeat, 0, 4, true, true),
                "a new GL after reclamation must clear stale entries and not elide");
        assertTrue(upload(tracker, replacementGl, 7, 16, repeat, 0, 4, true, true));
        assertEquals(2L, tracker.snapshot(true).get("contextClears"));
    }

    private WeakReference<Object> recordTemporaryGlUpload(
            final SkippedFrameUploadTracker tracker, final ReferenceQueue<Object> queue) {
        final Object temporaryGl = new Object();
        final FloatBuffer payload = FloatBuffer.wrap(new float[] {1f, 2f, 3f, 4f});
        assertFalse(upload(tracker, temporaryGl, 7, 16, payload, 0, 4, true, true));
        assertTrue(upload(tracker, temporaryGl, 7, 16, payload, 0, 4, true, true));
        return new WeakReference<>(temporaryGl, queue);
    }

    @Test
    void contentModeReusesSnapshotBufferWhenTypeAndCapacityFit() throws Exception {
        final SkippedFrameUploadTracker tracker =
                new SkippedFrameUploadTracker(SkippedFrameUploadTracker.Compare.CONTENT);
        final FloatBuffer initial = FloatBuffer.wrap(new float[] {1f, 2f, 3f, 4f, 5f, 6f, 7f, 8f});
        assertFalse(upload(tracker, gl, 7, 32, initial, 0, 8, true, true));
        final Object entry = occupiedEntry(tracker);
        final Object initialSnapshot = field(entry, "snapshot");
        assertNotNull(initialSnapshot);
        assertEquals(32L, tracker.snapshot(true).get("snapshotBytes"));
        assertEquals(32L, tracker.snapshot(true).get("snapshotBytesPeak"));

        // Same size with modified content: reuses the exact same heap FloatBuffer instance.
        final FloatBuffer modifiedSameSize = FloatBuffer.wrap(new float[] {1f, 2f, 9f, 4f, 5f, 6f, 7f, 8f});
        assertFalse(upload(tracker, gl, 7, 32, modifiedSameSize, 0, 8, true, true));
        assertSame(initialSnapshot, field(entry, "snapshot"), "same-size content change must reuse snapshot buffer");
        assertTrue(upload(tracker, gl, 7, 32, modifiedSameSize, 0, 8, true, true));
        assertEquals(32L, tracker.snapshot(true).get("snapshotBytes"));

        // Smaller payload: reuses the larger snapshot buffer and updates snapshotBytes accurately.
        final FloatBuffer smaller = FloatBuffer.wrap(new float[] {10f, 20f, 30f, 40f});
        assertFalse(upload(tracker, gl, 7, 16, smaller, 0, 4, true, true));
        assertSame(initialSnapshot, field(entry, "snapshot"), "smaller payload must reuse larger snapshot buffer");
        assertEquals(16L, tracker.snapshot(true).get("snapshotBytes"), "snapshotBytes must reflect smaller payload");
        assertEquals(32L, tracker.snapshot(true).get("snapshotBytesPeak"), "peak must retain high-water mark");
        assertTrue(upload(tracker, gl, 7, 16, FloatBuffer.wrap(new float[] {10f, 20f, 30f, 40f}), 0, 4, true, true));

        // Larger payload: allocates a new snapshot buffer and updates peak.
        final FloatBuffer larger = FloatBuffer.wrap(new float[16]);
        assertFalse(upload(tracker, gl, 7, 64, larger, 0, 16, true, true));
        final Object largerSnapshot = field(entry, "snapshot");
        assertNotSame(initialSnapshot, largerSnapshot, "larger payload must allocate a larger snapshot buffer");
        assertEquals(64L, tracker.snapshot(true).get("snapshotBytes"));
        assertEquals(64L, tracker.snapshot(true).get("snapshotBytesPeak"));
        assertTrue(upload(tracker, gl, 7, 64, FloatBuffer.wrap(new float[16]), 0, 16, true, true));

        // Different element type: allocates a snapshot of the new buffer type.
        final IntBuffer ints = IntBuffer.wrap(new int[] {1, 2, 3, 4});
        assertFalse(upload(tracker, gl, 7, 16, ints, 0, 4, true, true));
        final Object intSnapshot = field(entry, "snapshot");
        assertInstanceOf(IntBuffer.class, intSnapshot);
        assertEquals(16L, tracker.snapshot(true).get("snapshotBytes"));
        assertEquals(64L, tracker.snapshot(true).get("snapshotBytesPeak"));
        assertTrue(upload(tracker, gl, 7, 16, IntBuffer.wrap(new int[] {1, 2, 3, 4}), 0, 4, true, true));
    }

    @Test
    void contentModeComparesMultiChunkDirectFloatAndDoubleBuffersBitwise() {
        final SkippedFrameUploadTracker tracker =
                new SkippedFrameUploadTracker(SkippedFrameUploadTracker.Compare.CONTENT);

        // 600 floats (> 256 chunk size) with a non-zero slice [5..605).
        final FloatBuffer directFloats = ByteBuffer.allocateDirect(610 * Float.BYTES)
                .order(ByteOrder.nativeOrder())
                .asFloatBuffer();
        for (int i = 0; i < 610; i++) {
            directFloats.put(i, i * 0.5f);
        }
        directFloats.put(550, -0.0f);
        directFloats.put(551, Float.NaN);
        directFloats.position(5).limit(605);

        assertFalse(upload(tracker, gl, 11, 600L * Float.BYTES, directFloats, 5, 605, true, true));
        assertTrue(upload(tracker, gl, 11, 600L * Float.BYTES, directFloats, 5, 605, true, true));

        // Flip -0.0f -> +0.0f in the third chunk.
        directFloats.put(550, +0.0f);
        assertFalse(
                upload(tracker, gl, 11, 600L * Float.BYTES, directFloats, 5, 605, true, true),
                "+0.0f must not elide against -0.0f in a later direct chunk");
        assertTrue(upload(tracker, gl, 11, 600L * Float.BYTES, directFloats, 5, 605, true, true));

        // Change NaN payload bits in the third chunk.
        directFloats.put(551, Float.intBitsToFloat(0x7fc00001));
        assertFalse(
                upload(tracker, gl, 11, 600L * Float.BYTES, directFloats, 5, 605, true, true),
                "distinct float NaN payload must not elide in a later direct chunk");
        assertTrue(upload(tracker, gl, 11, 600L * Float.BYTES, directFloats, 5, 605, true, true));
        assertEquals(5, directFloats.position());
        assertEquals(605, directFloats.limit());

        // 300 doubles (> 128 chunk size) with a non-zero slice [3..303).
        final DoubleBuffer directDoubles = ByteBuffer.allocateDirect(310 * Double.BYTES)
                .order(ByteOrder.nativeOrder())
                .asDoubleBuffer();
        for (int i = 0; i < 310; i++) {
            directDoubles.put(i, i * 0.25d);
        }
        directDoubles.put(280, -0.0d);
        directDoubles.put(281, Double.NaN);
        directDoubles.position(3).limit(303);

        assertFalse(upload(tracker, gl, 12, 300L * Double.BYTES, directDoubles, 3, 303, true, true));
        assertTrue(upload(tracker, gl, 12, 300L * Double.BYTES, directDoubles, 3, 303, true, true));

        directDoubles.put(280, +0.0d);
        assertFalse(
                upload(tracker, gl, 12, 300L * Double.BYTES, directDoubles, 3, 303, true, true),
                "+0.0d must not elide against -0.0d in a later direct chunk");
        assertTrue(upload(tracker, gl, 12, 300L * Double.BYTES, directDoubles, 3, 303, true, true));

        directDoubles.put(281, Double.longBitsToDouble(0x7ff8000000000001L));
        assertFalse(
                upload(tracker, gl, 12, 300L * Double.BYTES, directDoubles, 3, 303, true, true),
                "distinct double NaN payload must not elide in a later direct chunk");
        assertTrue(upload(tracker, gl, 12, 300L * Double.BYTES, directDoubles, 3, 303, true, true));
        assertEquals(3, directDoubles.position());
        assertEquals(303, directDoubles.limit());
    }

    private static Object occupiedEntry(final SkippedFrameUploadTracker tracker) throws Exception {
        for (final Object entry : entries(tracker)) {
            if ((boolean) field(entry, "occupied")) return entry;
        }
        throw new AssertionError("no occupied entry");
    }

    private static Object[] entries(final SkippedFrameUploadTracker tracker) throws Exception {
        final java.lang.reflect.Field field = SkippedFrameUploadTracker.class.getDeclaredField("entries");
        field.setAccessible(true);
        return (Object[]) field.get(tracker);
    }

    private static Object field(final Object instance, final String name) throws Exception {
        final java.lang.reflect.Field field = instance.getClass().getDeclaredField(name);
        field.setAccessible(true);
        return field.get(instance);
    }

    @Test
    void contentModeComparesHeapSnapshotAgainstDirectSource() {
        SkippedFrameUploadTracker tracker = new SkippedFrameUploadTracker(SkippedFrameUploadTracker.Compare.CONTENT);
        // The host keeps direct buffers (A.a allocates with
        // ByteBuffer.allocateDirect); the snapshot is a heap copy. The compare
        // must dispatch on element type, never on the concrete buffer class.
        final java.nio.ByteBuffer directBytes =
                java.nio.ByteBuffer.allocateDirect(8 * 4).order(java.nio.ByteOrder.nativeOrder());
        final IntBuffer direct = directBytes.asIntBuffer();
        for (int i = 0; i < 8; i++) direct.put(100 + i);
        direct.flip(); // the host presents position=0, limit=capacity

        assertFalse(upload(tracker, gl, 7, 32, direct, 0, 8, true, true), "direct source records a heap snapshot");
        assertEquals(32L, tracker.snapshot(true).get("snapshotBytes"));

        final java.nio.ByteBuffer repeatBytes =
                java.nio.ByteBuffer.allocateDirect(8 * 4).order(java.nio.ByteOrder.nativeOrder());
        final IntBuffer repeat = repeatBytes.asIntBuffer();
        for (int i = 0; i < 8; i++) repeat.put(100 + i);
        repeat.flip();
        assertTrue(
                upload(tracker, gl, 7, 32, repeat, 0, 8, true, true),
                "equal direct bytes elide despite the class difference");

        final java.nio.ByteBuffer diffBytes =
                java.nio.ByteBuffer.allocateDirect(8 * 4).order(java.nio.ByteOrder.nativeOrder());
        final IntBuffer diff = diffBytes.asIntBuffer();
        for (int i = 0; i < 8; i++) diff.put(i == 3 ? -1 : 100 + i);
        diff.flip();
        assertFalse(upload(tracker, gl, 7, 32, diff, 0, 8, true, true), "differing direct bytes pass");

        var stats = tracker.snapshot(true);
        assertEquals(3L, stats.get("calls"));
        assertEquals(1L, stats.get("elided"));
        assertEquals(2L, stats.get("compares"), "both meta matches ran mismatch");
        assertTrue(stats.get("compareNanos") >= 0L);
        assertEquals(1L, stats.get("passContent"));
        assertEquals(1L, stats.get("contentElided"));
    }

    @Test
    void tableGrowsBeyondInitialSlotsAndReportsPeak() {
        SkippedFrameUploadTracker tracker = new SkippedFrameUploadTracker();
        final Object context = new Object();
        // Normalize identityHashCode(context) ^ name to a fixed input sequence.
        // This distribution exhausts the eight-slot probe once at the table cap,
        // independent of JVM object allocation: a legal fail-open, not data loss.
        final int nameMask = System.identityHashCode(context) ^ 733_103;
        final int distinct = 2_000; // above the 512-slot first-measure ceiling
        final boolean[] recorded = new boolean[distinct + 1];
        long failedInserts = 0L;
        for (int ordinal = 1; ordinal <= distinct; ordinal++) {
            final int name = nameMask ^ ordinal;
            assertFalse(
                    upload(tracker, context, name, 16, payload(context, name), 0, 8, true, true),
                    "first sight of name " + name + " must execute the upload");
            final long failures = tracker.snapshot(true).get("failedInserts");
            assertTrue(
                    failures == failedInserts || failures == failedInserts + 1,
                    "each first upload either records one baseline or fails open once");
            recorded[ordinal] = failures == failedInserts;
            failedInserts = failures;
        }
        var mid = tracker.snapshot(true);
        assertEquals(
                (long) distinct,
                mid.get("entries") + mid.get("failedInserts"),
                "every first upload is accounted for, including bounded-probe refusals");
        assertEquals(mid.get("entries"), mid.get("peakEntries"));
        assertEquals(1L, mid.get("failedInserts"), "the fixed distribution exercises exactly one capped-table refusal");
        assertEquals(16_384L, mid.get("capacity"), "growth reaches the table cap");
        assertEquals(5L, mid.get("grows"), "512→1024→2048→4096→8192→16384");

        // Every recorded baseline must elide after rehashing. The refused name
        // must still execute its upload: a missing baseline cannot become a hit.
        for (int ordinal = 1; ordinal <= distinct; ordinal++) {
            final int name = nameMask ^ ordinal;
            assertEquals(
                    recorded[ordinal],
                    upload(tracker, context, name, 16, payload(context, name), 0, 8, true, true),
                    "name " + name + " must elide if and only if its baseline was recorded");
        }
        var stats = tracker.snapshot(true);
        assertEquals(mid.get("entries"), stats.get("elided"));
        assertEquals((long) distinct * 2, stats.get("calls"));
        assertEquals((long) distinct + mid.get("failedInserts"), stats.get("passed"));
        assertEquals(mid.get("failedInserts") * 2, stats.get("failedInserts"));
        assertEquals(mid.get("entries"), stats.get("entries"));
        assertEquals(mid.get("peakEntries"), stats.get("peakEntries"));
        assertEquals(0L, stats.get("observerFailures"));
    }

    @Test
    void snapshotBudgetRefusesNewCopiesAndFailsOpen() {
        // Budget smaller than one payload: every snapshot refresh is refused,
        // every consult passes, and the refusal is counted.
        SkippedFrameUploadTracker tracker =
                new SkippedFrameUploadTracker(SkippedFrameUploadTracker.Compare.CONTENT, 8L);
        IntBuffer payload = IntBuffer.wrap(new int[] {1, 2, 3, 4});

        assertFalse(upload(tracker, gl, 7, 16, payload, 0, 4, true, true));
        assertFalse(upload(tracker, gl, 7, 16, payload, 0, 4, true, true), "no snapshot retained — nothing can elide");
        var stats = tracker.snapshot(true);
        assertEquals(2L, stats.get("snapshotBudgetSkips"));
        assertEquals(0L, stats.get("snapshotBytes"));
        assertEquals(0L, stats.get("elided"));
    }

    @Test
    void budgetFitsFirstBufferButNotSecond() {
        SkippedFrameUploadTracker tracker =
                new SkippedFrameUploadTracker(SkippedFrameUploadTracker.Compare.CONTENT, 16L);
        IntBuffer a = IntBuffer.wrap(new int[] {1, 2, 3, 4});
        IntBuffer b = IntBuffer.wrap(new int[] {5, 6, 7, 8});

        assertFalse(upload(tracker, gl, 7, 16, a, 0, 4, true, true));
        assertFalse(upload(tracker, gl, 8, 16, b, 0, 4, true, true));
        // a repeats: snapshot was retained → elides.
        assertTrue(upload(tracker, gl, 7, 16, a, 0, 4, true, true));
        // b repeats: over budget → passes and keeps refusing snapshots.
        assertFalse(upload(tracker, gl, 8, 16, b, 0, 4, true, true));
        var stats = tracker.snapshot(true);
        assertEquals(16L, stats.get("snapshotBytes"));
        assertEquals(2L, stats.get("snapshotBudgetSkips"));
        assertEquals(1L, stats.get("elided"));
    }

    @Test
    void consultFromSecondThreadClearsAndFailsOpen() throws Exception {
        SkippedFrameUploadTracker tracker = new SkippedFrameUploadTracker();
        IntBuffer payload = IntBuffer.allocate(8);
        assertFalse(upload(tracker, gl, 7, 16, payload, 0, 8, true, true));

        final boolean[] otherThread = new boolean[1];
        final Thread second = new Thread(() -> otherThread[0] = upload(tracker, gl, 7, 16, payload, 0, 8, true, true));
        second.start();
        second.join();
        assertFalse(otherThread[0], "a new thread can never elide on sight");

        // The cross-thread consult cleared the table: the next same-thread
        // call is itself a thread change (second clear) and a first-sight
        // baseline again, not an elision.
        assertFalse(upload(tracker, gl, 7, 16, payload, 0, 8, true, true));
        var stats = tracker.snapshot(true);
        assertEquals(2L, stats.get("threadClears"), "both direction changes clear");
        assertEquals(2L, stats.get("observerFailures"));
    }

    @Test
    void maxCapacitySinglePendingUploadConfirmsAndClearsAllReferences() throws Exception {
        final SkippedFrameUploadTracker tracker =
                new SkippedFrameUploadTracker(SkippedFrameUploadTracker.Compare.CONTENT);
        final Object context = new Object();
        final int nameMask = System.identityHashCode(context) ^ 733_103;
        final FloatBuffer seedPayload = FloatBuffer.wrap(new float[] {1f, 2f, 3f, 4f});
        for (int ordinal = 1; ordinal <= 2_000; ordinal++) {
            final int name = nameMask ^ ordinal;
            assertFalse(upload(tracker, context, name, 16, seedPayload, 0, 4, true, true));
        }
        assertEquals(16_384L, tracker.snapshot(true).get("capacity"));
        assertEquals(0, tracker.pendingUploadCount());

        // Clear all populated slots and verify every buffer/snapshot reference is released.
        tracker.clearedExternally(SkippedFrameUploadTracker.ClearKind.NON_SKIPPED);
        for (final Object entry : entries(tracker)) {
            assertNull(field(entry, "buffer"), "buffer must be released after clearAll");
            assertNull(field(entry, "snapshot"), "snapshot must be released after clearAll");
        }
        assertEquals(0L, tracker.snapshot(true).get("entries"));
        assertEquals(0L, tracker.snapshot(true).get("snapshotBytes"));
        assertEquals(0, tracker.pendingUploadCount());

        // Empty-table clearAll must remain a safe O(1) no-op on entries.
        tracker.clearedExternally(SkippedFrameUploadTracker.ClearKind.NON_SKIPPED);
        assertEquals(0L, tracker.snapshot(true).get("entries"));
        assertEquals(0L, tracker.snapshot(true).get("snapshotBytes"));

        // Stage a single upload at max capacity and confirm it via checkedError(context, 0).
        final FloatBuffer single = FloatBuffer.wrap(new float[] {9f, 8f, 7f, 6f});
        assertFalse(tracker.consider(context, 99, 16, single, 0, 4, true, true, SkippedFrameUploadTracker.Kind.FLOAT));
        assertEquals(0, tracker.pendingUploadCount(), "consult alone must not enqueue pending upload");
        tracker.uploadReturned(context);
        assertEquals(1, tracker.pendingUploadCount());
        tracker.checkedError(context, 0);
        assertEquals(0, tracker.pendingUploadCount(), "checkedError(0) must drain pending uploads");
        assertTrue(
                tracker.consider(
                        context,
                        99,
                        16,
                        FloatBuffer.wrap(new float[] {9f, 8f, 7f, 6f}),
                        0,
                        4,
                        true,
                        true,
                        SkippedFrameUploadTracker.Kind.FLOAT),
                "confirmed single upload at max capacity must elide");
    }

    @Test
    void repeatedPendingUploadsToSameSlotAreDeduplicated() {
        final SkippedFrameUploadTracker tracker =
                new SkippedFrameUploadTracker(SkippedFrameUploadTracker.Compare.CONTENT);
        final FloatBuffer v1 = FloatBuffer.wrap(new float[] {1f, 2f, 3f, 4f});
        final FloatBuffer v2 = FloatBuffer.wrap(new float[] {5f, 6f, 7f, 8f});
        final FloatBuffer v3 = FloatBuffer.wrap(new float[] {9f, 10f, 11f, 12f});

        assertFalse(tracker.consider(gl, 7, 16, v1, 0, 4, true, true, SkippedFrameUploadTracker.Kind.FLOAT));
        tracker.uploadReturned(gl);
        assertEquals(1, tracker.pendingUploadCount());

        assertFalse(tracker.consider(gl, 7, 16, v2, 0, 4, true, true, SkippedFrameUploadTracker.Kind.FLOAT));
        tracker.uploadReturned(gl);
        assertEquals(1, tracker.pendingUploadCount(), "same slot staged twice must not duplicate pending entry");

        assertFalse(tracker.consider(gl, 7, 16, v3, 0, 4, true, true, SkippedFrameUploadTracker.Kind.FLOAT));
        tracker.uploadReturned(gl);
        assertEquals(1, tracker.pendingUploadCount());

        tracker.checkedError(gl, 0);
        assertEquals(0, tracker.pendingUploadCount());
        assertFalse(
                tracker.consider(gl, 7, 16, v1, 0, 4, true, true, SkippedFrameUploadTracker.Kind.FLOAT),
                "older payload must not match the latest confirmed upload");
        tracker.uploadReturned(gl);
        tracker.checkedError(gl, 0);
        assertTrue(tracker.consider(gl, 7, 16, v1, 0, 4, true, true, SkippedFrameUploadTracker.Kind.FLOAT));
    }

    @Test
    void pendingUploadsSurviveGrowthAndRehash() {
        final SkippedFrameUploadTracker tracker =
                new SkippedFrameUploadTracker(SkippedFrameUploadTracker.Compare.IDENTITY);
        final Object context = new Object();
        final int nameMask = System.identityHashCode(context) ^ 733_103;
        final int distinct = 2_000;
        final boolean[] recorded = new boolean[distinct + 1];
        long failedInserts = 0L;

        // Stage all uploads without calling checkedError until after multiple table growths.
        for (int ordinal = 1; ordinal <= distinct; ordinal++) {
            final int name = nameMask ^ ordinal;
            assertFalse(tracker.consider(
                    context, name, 16, payload(context, name), 0, 8, true, true, SkippedFrameUploadTracker.Kind.INDEX));
            final long failures = tracker.snapshot(true).get("failedInserts");
            recorded[ordinal] = failures == failedInserts;
            failedInserts = failures;
            tracker.uploadReturned(context);
        }

        final var beforeConfirm = tracker.snapshot(true);
        assertEquals(16_384L, beforeConfirm.get("capacity"));
        assertEquals(5L, beforeConfirm.get("grows"));
        assertEquals(
                beforeConfirm.get("entries").intValue(),
                tracker.pendingUploadCount(),
                "every recorded upload must remain pending across rehashes");

        tracker.checkedError(context, 0);
        assertEquals(0, tracker.pendingUploadCount());

        for (int ordinal = 1; ordinal <= distinct; ordinal++) {
            final int name = nameMask ^ ordinal;
            assertEquals(
                    recorded[ordinal],
                    tracker.consider(
                            context,
                            name,
                            16,
                            payload(context, name),
                            0,
                            8,
                            true,
                            true,
                            SkippedFrameUploadTracker.Kind.INDEX),
                    "every upload staged before rehash must be confirmed after checkedError(0)");
        }
    }

    @Test
    void clearGenerationWrapAroundPerformsFallbackResetWithoutFalseHits() throws Exception {
        final SkippedFrameUploadTracker tracker =
                new SkippedFrameUploadTracker(SkippedFrameUploadTracker.Compare.IDENTITY);
        final java.lang.reflect.Field genField = SkippedFrameUploadTracker.class.getDeclaredField("clearGeneration");
        genField.setAccessible(true);

        // Establish a baseline in generation 1 (default initial clearGeneration is 1; first gl adoption clears to 2).
        assertFalse(upload(tracker, gl, 7, 16, buffer, 0, 8, true, true));
        assertTrue(upload(tracker, gl, 7, 16, buffer, 0, 8, true, true));

        // Force an occupied entry to carry clearGeneration == 1 and set tracker.clearGeneration = -1,
        // so the next clearAll wraps -1 -> 0 -> 1.
        final Object occupied = occupiedEntry(tracker);
        final java.lang.reflect.Field entryGenField = occupied.getClass().getDeclaredField("clearGeneration");
        entryGenField.setAccessible(true);
        entryGenField.setInt(occupied, 1);
        genField.setInt(tracker, -1);

        tracker.clearedExternally(SkippedFrameUploadTracker.ClearKind.LIFECYCLE);
        assertEquals(1, genField.getInt(tracker), "wrapped clearGeneration must reset to 1");
        for (final Object entry : entries(tracker)) {
            assertEquals(0, entryGenField.getInt(entry), "wrap-around fallback must reset every slot generation to 0");
            assertNull(field(entry, "buffer"));
            assertNull(field(entry, "snapshot"));
        }
        assertFalse(
                tracker.consider(gl, 7, 16, buffer, 0, 8, true, true, SkippedFrameUploadTracker.Kind.INDEX),
                "historical slot with generation 1 must not falsely hit after wrap-around");
    }

    // The identity-mode baseline requires the same buffer object; keep one
    // stable payload per (context, name) so repeats re-send it.
    private final java.util.Map<String, IntBuffer> payloads = new java.util.HashMap<>();

    private IntBuffer payload(final Object context, final int name) {
        return payloads.computeIfAbsent(System.identityHashCode(context) + ":" + name, k -> IntBuffer.allocate(8));
    }
}
