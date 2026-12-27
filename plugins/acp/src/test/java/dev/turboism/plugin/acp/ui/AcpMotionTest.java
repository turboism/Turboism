package dev.turboism.plugin.acp.ui;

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
}
