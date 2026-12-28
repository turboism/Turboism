package dev.turboism.sdk.ui.window;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.awt.Insets;
import java.awt.Rectangle;
import java.util.List;
import org.junit.jupiter.api.Test;

final class TurboismWindowBoundsTest {

    @Test
    void workAreaSubtractsTaskbarInsetsAcrossAllScreenEdges() {
        final Rectangle primary = new Rectangle(0, 0, 2560, 1440);
        assertEquals(new Rectangle(0, 0, 2560, 1392), TurboismWindowBounds.workArea(primary, new Insets(0, 0, 48, 0)));
        assertEquals(
                new Rectangle(64, 32, 1856, 1008),
                TurboismWindowBounds.workArea(new Rectangle(0, 0, 1920, 1080), new Insets(32, 64, 40, 0)));
        assertEquals(
                new Rectangle(0, 28, 1840, 1052),
                TurboismWindowBounds.workArea(new Rectangle(0, 0, 1920, 1080), new Insets(28, 0, 0, 80)));
        assertEquals(primary, TurboismWindowBounds.workArea(primary, null));
    }

    @Test
    void workAreaSupportsRightPositiveAndLeftTopNegativeSecondaryDisplays() {
        final Rectangle rightSecondary = new Rectangle(1920, 0, 2560, 1440);
        assertEquals(
                new Rectangle(1920, 0, 2560, 1392),
                TurboismWindowBounds.workArea(rightSecondary, new Insets(0, 0, 48, 0)));

        final Rectangle leftNegative = new Rectangle(-1920, 0, 1920, 1080);
        assertEquals(
                new Rectangle(-1860, 0, 1860, 1040),
                TurboismWindowBounds.workArea(leftNegative, new Insets(0, 60, 40, 0)));

        final Rectangle topNegative = new Rectangle(0, -1080, 1920, 1080);
        assertEquals(
                new Rectangle(0, -1052, 1920, 1052),
                TurboismWindowBounds.workArea(topNegative, new Insets(28, 0, 0, 0)));
    }

    @Test
    void workAreaFallsBackToFullScreenWhenInsetsExceedDimensions() {
        final Rectangle screen = new Rectangle(-1280, -720, 1280, 720);
        assertEquals(screen, TurboismWindowBounds.workArea(screen, new Insets(400, 0, 400, 0)));
    }

    @Test
    void clampPreservesInBoundsWindowOnSecondaryAndNegativeOriginDisplays() {
        final Rectangle rightWorkArea = new Rectangle(1920, 0, 2560, 1392);
        final Rectangle rightWindow = new Rectangle(2200, 180, 960, 640);
        assertEquals(rightWindow, TurboismWindowBounds.clamp(rightWindow, rightWorkArea));

        final Rectangle leftWorkArea = new Rectangle(-1920, 0, 1920, 1040);
        final Rectangle leftWindow = new Rectangle(-1600, 120, 800, 600);
        assertEquals(leftWindow, TurboismWindowBounds.clamp(leftWindow, leftWorkArea));

        final Rectangle topWorkArea = new Rectangle(0, -1052, 1920, 1052);
        final Rectangle topWindow = new Rectangle(240, -900, 720, 500);
        assertEquals(topWindow, TurboismWindowBounds.clamp(topWindow, topWorkArea));
    }

    @Test
    void clampScalesOversizedWindowAndClampsOverflowIntoTargetWorkArea() {
        final Rectangle smallTablet = new Rectangle(-1280, 24, 1280, 776);
        final Rectangle oversized = new Rectangle(-1400, -100, 1600, 1000);
        assertEquals(smallTablet, TurboismWindowBounds.clamp(oversized, smallTablet));

        final Rectangle rightOverflow = new Rectangle(3900, 1100, 900, 600);
        final Rectangle rightWorkArea = new Rectangle(1920, 0, 2560, 1392);
        assertEquals(new Rectangle(3580, 792, 900, 600), TurboismWindowBounds.clamp(rightOverflow, rightWorkArea));
    }

    @Test
    void centerPositionsWindowOnNegativeAndPositiveOriginDisplays() {
        final Rectangle leftWorkArea = new Rectangle(-1920, 0, 1920, 1040);
        assertEquals(new Rectangle(-1460, 220, 1000, 600), TurboismWindowBounds.center(1000, 600, leftWorkArea));

        final Rectangle compactDisplay = new Rectangle(1920, 40, 800, 500);
        assertEquals(new Rectangle(1920, 40, 800, 500), TurboismWindowBounds.center(1200, 700, compactDisplay));
    }

    @Test
    void selectWorkAreaPicksLargestIntersectionAcrossConnectedMonitors() {
        final Rectangle primary = new Rectangle(0, 0, 1920, 1040);
        final Rectangle left = new Rectangle(-1920, 0, 1920, 1040);
        final Rectangle right = new Rectangle(1920, 0, 2560, 1392);
        final List<Rectangle> screens = List.of(primary, left, right);

        // Mostly on left monitor (600px on left, 200px on primary).
        final Rectangle straddlingLeft = new Rectangle(-600, 100, 800, 500);
        assertEquals(left, TurboismWindowBounds.selectWorkArea(straddlingLeft, screens, primary));

        // Entirely on right monitor.
        final Rectangle onRight = new Rectangle(2400, 200, 900, 600);
        assertEquals(right, TurboismWindowBounds.selectWorkArea(onRight, screens, primary));
    }

    @Test
    void selectWorkAreaFallsBackToOwnerScreenWhenSecondaryMonitorIsDisconnected() {
        final Rectangle primary = new Rectangle(0, 0, 1920, 1040);
        final Rectangle remainingSecondary = new Rectangle(1920, 0, 1920, 1040);
        final Rectangle windowFromDisconnectedLeft = new Rectangle(-1500, 120, 800, 600);

        final Rectangle resolved = TurboismWindowBounds.selectWorkArea(
                windowFromDisconnectedLeft, List.of(primary, remainingSecondary), remainingSecondary);
        assertEquals(remainingSecondary, resolved);

        final Rectangle recovered = TurboismWindowBounds.clamp(windowFromDisconnectedLeft, resolved);
        assertEquals(new Rectangle(1920, 120, 800, 600), recovered);
    }

    @Test
    void selectWorkAreaHandlesNullOrUnpositionedWindowAndEmptyLists() {
        final Rectangle primary = new Rectangle(0, 0, 1920, 1040);
        final Rectangle secondary = new Rectangle(-1920, 0, 1920, 1040);

        assertEquals(secondary, TurboismWindowBounds.selectWorkArea(null, List.of(primary, secondary), secondary));
        assertEquals(
                secondary,
                TurboismWindowBounds.selectWorkArea(new Rectangle(0, 0, 0, 0), List.of(primary, secondary), secondary));
        assertEquals(primary, TurboismWindowBounds.selectWorkArea(null, List.of(primary, secondary), null));
        assertNull(TurboismWindowBounds.selectWorkArea(null, List.of(), null));
    }

    @Test
    void defaultWorkAreaAndNullFitAreHeadlessSafe() {
        final Rectangle area = TurboismWindowBounds.defaultWorkArea();
        assertNotNull(area);
        assertTrue(area.width > 0);
        assertTrue(area.height > 0);

        final Rectangle fromNullRef = TurboismWindowBounds.usableBounds(null);
        assertNotNull(fromNullRef);
        assertTrue(fromNullRef.width > 0);
        assertTrue(fromNullRef.height > 0);

        // Must never throw for null windows in headless or headed environments.
        TurboismWindowBounds.fitIntoUsableArea(null);
        TurboismWindowBounds.fitIntoUsableArea(null, null);
    }
}
