package dev.turboism.plugin.acp;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assumptions.assumeFalse;

import java.awt.Color;
import java.awt.GraphicsEnvironment;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicLong;
import javax.swing.SwingUtilities;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

final class AcpMotionTest {

    @AfterEach
    void restoreReduceMotion() {
        AcpMotion.setReduceMotionOverride(null);
    }

    @Test
    void emphasizedCurveStartsFastEndsSlowAndMatchesEndpoints() {
        assertEquals(0.0, AcpMotion.EMPHASIZED.sample(0.0), 1e-6);
        assertEquals(1.0, AcpMotion.EMPHASIZED.sample(1.0), 1e-6);
        final double early = AcpMotion.EMPHASIZED.sample(0.25);
        final double mid = AcpMotion.EMPHASIZED.sample(0.5);
        assertTrue(early > 0.45, "Emphasized curve must start fast, got " + early);
        assertTrue(mid > early && mid < 1.0, "Emphasized curve must stay monotonic");
    }

    @Test
    void trackInterruptsMidFlightFromCurrentValueWithoutWaiting() {
        final AtomicLong clock = new AtomicLong(0L);
        final AcpMotion.Track track = new AcpMotion.Track(0.0, clock::get);
        final AtomicBoolean finished = new AtomicBoolean(false);
        track.animateTo(100.0, 200, AcpMotion.LINEAR, () -> {}, () -> finished.set(true));
        clock.set(100_000_000L);
        track.step();
        assertEquals(50.0, track.value(), 1e-3);
        assertFalse(finished.get());

        // Reverse direction midway and confirm continuity from 50.0.
        track.animateTo(0.0, 100, AcpMotion.LINEAR, () -> {}, () -> finished.set(true));
        assertEquals(50.0, track.value(), 1e-3);
        clock.set(150_000_000L);
        track.step();
        assertEquals(25.0, track.value(), 1e-3);
        clock.set(200_000_000L);
        track.step();
        assertEquals(0.0, track.value(), 1e-3);
        assertTrue(finished.get());
        assertFalse(track.isRunning());
    }

    @Test
    void reduceMotionClampsDurationsAndFadeWindowsHoldContract() {
        AcpMotion.setReduceMotionOverride(true);
        assertTrue(AcpMotion.isReduceMotion());
        assertEquals(
                AcpMotion.REDUCE_MOTION_FADE_MS,
                AcpMotion.effectiveDurationMs(AcpMotion.POPUP_EXPAND_MS, AcpMotion.POPUP_EXPAND_KEYBOARD_MS));

        assertEquals(1.0F, AcpMotion.exitAlpha(0.0), 1e-4);
        assertEquals(0.0F, AcpMotion.exitAlpha(0.30), 1e-4);
        assertEquals(0.0F, AcpMotion.enterAlpha(0.45), 1e-4);
        assertEquals(1.0F, AcpMotion.enterAlpha(1.0), 1e-4);

        final Color mid = AcpMotion.blendColor(Color.BLACK, Color.WHITE, 0.5);
        assertTrue(mid.getRed() >= 127 && mid.getRed() <= 128);
    }

    @Test
    void themedPopupStopsAnimationsWhenClosed() throws Exception {
        assumeFalse(GraphicsEnvironment.isHeadless());
        SwingUtilities.invokeAndWait(() -> {
            final AcpThemeControls.ThemedPopupMenu popup = new AcpThemeControls.ThemedPopupMenu();
            popup.addChoice("Alpha", true, null, () -> {});
            popup.addChoice("Beta", false, null, () -> {});
            popup.finish();
            popup.startOpenAnimation(true, AcpMotion.POPUP_EXPAND_MS);
            assertTrue(popup.isOpening());
            popup.stopAnimations();
            assertFalse(popup.isOpening());
            assertEquals(1.0, popup.openProgressForTest(), 1e-6);
        });
    }

    @Test
    void textFadeTrackerStaggersTypewriterWaveClampsShiftsAndExpires() {
        final AtomicLong clock = new AtomicLong(0L);
        final AcpTextFadeTracker tracker = new AcpTextFadeTracker(clock::get, () -> {});
        tracker.addSpan(10, 14, 200, true);
        clock.set(30_000_000L);

        final var segments = new java.util.ArrayList<AcpTextFadeTracker.FadeSegment>();
        tracker.collectSegments(8, 16, segments);
        assertEquals(new AcpTextFadeTracker.FadeSegment(8, 10, 1.0F), segments.get(0));
        // Earlier characters in the wave have higher opacity than later characters.
        assertTrue(segments.size() >= 4);
        assertTrue(segments.get(1).alpha() > segments.get(2).alpha());
        assertEquals(0.0F, segments.get(segments.size() - 2).alpha(), 1e-4);
        assertEquals(new AcpTextFadeTracker.FadeSegment(14, 16, 1.0F), segments.get(segments.size() - 1));

        tracker.clampEntryEnd(10, 12);
        tracker.shiftFrom(10, 4);
        assertTrue(tracker.intersects(14, 16));
        assertFalse(tracker.intersects(16, 20));

        clock.set(400_000_000L);
        tracker.step();
        assertFalse(tracker.hasActiveFades());
    }

    @Test
    void textFadeTrackerUniformFadeOmitsStaggerUnderReduceMotion() {
        final AtomicLong clock = new AtomicLong(0L);
        final AcpTextFadeTracker tracker = new AcpTextFadeTracker(clock::get, () -> {});
        tracker.addSpan(0, 6, AcpMotion.REDUCE_MOTION_FADE_MS, false);
        clock.set(75_000_000L);

        final var segments = new java.util.ArrayList<AcpTextFadeTracker.FadeSegment>();
        tracker.collectSegments(0, 6, segments);
        assertEquals(1, segments.size());
        assertEquals(0, segments.get(0).startOffset());
        assertEquals(6, segments.get(0).endOffset());
        assertTrue(segments.get(0).alpha() > 0.5F && segments.get(0).alpha() < 1.0F);
    }
}
