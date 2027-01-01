package dev.turboism.adapter.cubism.edit.codec;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import org.junit.jupiter.api.Test;

final class EditSessionPercentCodecTest {

    @Test
    void opacityConversionsRoundTripAcrossBounds() {
        assertEquals(0.0, EditSessionPercentCodec.opacityToPercent(0.0f));
        assertEquals(50.0, EditSessionPercentCodec.opacityToPercent(0.5f), 1e-4);
        assertEquals(100.0, EditSessionPercentCodec.opacityToPercent(1.0f));

        assertEquals(0.0f, EditSessionPercentCodec.opacityToNative(0.0));
        assertEquals(0.5f, EditSessionPercentCodec.opacityToNative(50.0), 1e-6f);
        assertEquals(1.0f, EditSessionPercentCodec.opacityToNative(100.0));
    }

    @Test
    void scaleConversionsRoundTripAcrossBoundsIncludingFloatMinEdge() {
        assertEquals(0.01, EditSessionPercentCodec.scaleToPercent(1.0E-4f));
        assertEquals(100.0, EditSessionPercentCodec.scaleToPercent(1.0f));
        assertEquals(10000.0, EditSessionPercentCodec.scaleToPercent(100.0f));

        assertEquals(1.0E-4f, EditSessionPercentCodec.scaleToNative(0.01), 1e-7f);
        assertEquals(1.0f, EditSessionPercentCodec.scaleToNative(100.0), 1e-6f);
        assertEquals(100.0f, EditSessionPercentCodec.scaleToNative(10000.0), 1e-4f);
    }

    @Test
    void clampsOutOfRangeHostReadValuesInsteadOfThrowing() {
        assertEquals(0, EditSessionPercentCodec.clampDrawOrder(-1));
        assertEquals(0, EditSessionPercentCodec.clampDrawOrder(0));
        assertEquals(500, EditSessionPercentCodec.clampDrawOrder(500));
        assertEquals(1000, EditSessionPercentCodec.clampDrawOrder(1000));
        assertEquals(1000, EditSessionPercentCodec.clampDrawOrder(1500));

        assertEquals(0.0, EditSessionPercentCodec.opacityToPercent(-0.25f));
        assertEquals(100.0, EditSessionPercentCodec.opacityToPercent(1.25f));

        assertEquals(0.01, EditSessionPercentCodec.scaleToPercent(0.0f));
        assertEquals(0.01, EditSessionPercentCodec.scaleToPercent(-1.0f));
        assertEquals(10000.0, EditSessionPercentCodec.scaleToPercent(150.0f));
    }

    @Test
    void rejectsOutOfRangeOrNonFinitePercentInputs() {
        assertThrows(IllegalArgumentException.class, () -> EditSessionPercentCodec.opacityToPercent(Double.NaN));
        assertThrows(
                IllegalArgumentException.class, () -> EditSessionPercentCodec.scaleToPercent(Double.POSITIVE_INFINITY));
        assertThrows(IllegalArgumentException.class, () -> EditSessionPercentCodec.opacityToNative(-0.01));
        assertThrows(IllegalArgumentException.class, () -> EditSessionPercentCodec.opacityToNative(100.01));
        assertThrows(IllegalArgumentException.class, () -> EditSessionPercentCodec.opacityToNative(Double.NaN));
        assertThrows(IllegalArgumentException.class, () -> EditSessionPercentCodec.scaleToNative(0.0));
        assertThrows(IllegalArgumentException.class, () -> EditSessionPercentCodec.scaleToNative(10000.01));
        assertThrows(
                IllegalArgumentException.class, () -> EditSessionPercentCodec.scaleToNative(Double.POSITIVE_INFINITY));
    }
}
