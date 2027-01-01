package dev.turboism.plugin.acp.ui;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assumptions.assumeFalse;

import dev.turboism.plugin.acp.ui.composer.AcpThemeControls;
import dev.turboism.plugin.acp.ui.theme.AcpMotion;
import java.awt.Color;
import java.awt.GraphicsEnvironment;
import java.util.concurrent.atomic.AtomicInteger;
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
    void trackSettlesImmediatelyWithoutRunningTimer() {
        final AtomicLong clock = new AtomicLong(0L);
        final AcpMotion.Track track = new AcpMotion.Track(0.0, clock::get);
        final AtomicInteger ticks = new AtomicInteger(0);
        final AtomicInteger finishes = new AtomicInteger(0);
        track.animateTo(100.0, 200, AcpMotion.LINEAR, ticks::incrementAndGet, finishes::incrementAndGet);
        assertEquals(100.0, track.value(), 1e-6);
        assertEquals(100.0, track.target(), 1e-6);
        assertEquals(1, ticks.get());
        assertEquals(1, finishes.get());
        assertFalse(track.isRunning());

        // Retargeting settles immediately to the new target without timers.
        track.animateTo(0.0, 100, AcpMotion.LINEAR, ticks::incrementAndGet, finishes::incrementAndGet);
        assertEquals(0.0, track.value(), 1e-6);
        assertEquals(0.0, track.target(), 1e-6);
        assertEquals(2, ticks.get());
        assertEquals(2, finishes.get());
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
    void themedPopupSettlesImmediatelyWithoutRunningTimer() throws Exception {
        assumeFalse(GraphicsEnvironment.isHeadless());
        SwingUtilities.invokeAndWait(() -> {
            final AcpThemeControls.ThemedPopupMenu popup = new AcpThemeControls.ThemedPopupMenu();
            popup.addChoice("Alpha", true, null, () -> {});
            popup.addChoice("Beta", false, null, () -> {});
            popup.finish();
            popup.startOpenAnimation(true, AcpMotion.POPUP_EXPAND_MS);
            assertFalse(popup.isOpening());
            assertEquals(1.0, popup.openProgressForTest(), 1e-6);
            popup.stopAnimations();
            assertFalse(popup.isOpening());
            assertEquals(1.0, popup.openProgressForTest(), 1e-6);
        });
    }
}
