package dev.turboism.sdk.cubism.owpreview;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.turboism.sdk.cubism.owpreview.OwPreviewService.BackgroundColorSnapshot;
import dev.turboism.sdk.cubism.owpreview.OwPreviewService.CameraScaleReadResult;
import dev.turboism.sdk.cubism.owpreview.OwPreviewService.ColorRgba;
import dev.turboism.sdk.cubism.owpreview.OwPreviewService.PreviewActionResult;
import dev.turboism.sdk.cubism.owpreview.OwPreviewService.PreviewCapabilities;
import dev.turboism.sdk.cubism.owpreview.OwPreviewService.PreviewStateSnapshot;
import org.junit.jupiter.api.Test;

final class OwPreviewServiceTest {

    @Test
    void unavailableSentinelFailsClosedOnEveryOperation() {
        final OwPreviewService unavailable = OwPreviewService.unavailable();
        assertThrows(IllegalStateException.class, unavailable::capabilities);
        assertThrows(IllegalStateException.class, unavailable::readState);
        assertThrows(IllegalStateException.class, unavailable::getCameraScale);
        assertThrows(IllegalStateException.class, () -> unavailable.setCameraScale(1.0f));
        assertThrows(IllegalStateException.class, unavailable::showFullModel);
        assertThrows(IllegalStateException.class, unavailable::centerCamera);
        assertThrows(IllegalStateException.class, unavailable::clearMouseMotion);
        assertThrows(IllegalStateException.class, unavailable::readBackgroundColor);
        assertThrows(IllegalStateException.class, () -> unavailable.setBackgroundColor(ColorRgba.rgb(0, 0, 0)));
        assertThrows(
                IllegalStateException.class, () -> unavailable.setTranslucentBackgroundColor(ColorRgba.rgb(0, 0, 0)));
        assertThrows(IllegalStateException.class, () -> unavailable.setTranslucent(true));
        assertThrows(IllegalStateException.class, () -> unavailable.setFps(60));
        assertThrows(IllegalStateException.class, () -> unavailable.onCameraScaleChanged(scale -> {}));
    }

    @Test
    void colorRgbaValidatesChannelRange() {
        final ColorRgba opaque = ColorRgba.rgb(12, 34, 56);
        assertEquals(255, opaque.alpha());
        assertThrows(IllegalArgumentException.class, () -> new ColorRgba(-1, 0, 0, 255));
        assertThrows(IllegalArgumentException.class, () -> new ColorRgba(0, 256, 0, 255));
        assertThrows(IllegalArgumentException.class, () -> new ColorRgba(0, 0, 0, 300));
    }

    @Test
    void recordDefaultsAndHelpersNormalizeNulls() {
        final PreviewCapabilities caps =
                new PreviewCapabilities(true, false, true, true, true, true, true, true, true, true, null);
        assertEquals("", caps.unavailableReason());
        assertEquals("", new CameraScaleReadResult(false, null, null).unavailableReason());
        assertEquals("", new BackgroundColorSnapshot(true, null, null, null, null).unavailableReason());
        assertTrue(PreviewActionResult.ok().applied());
        assertFalse(PreviewActionResult.unsupported("legacy").supported());
        assertThrows(NullPointerException.class, () -> new PreviewStateSnapshot(null, null, null, null));
    }
}
