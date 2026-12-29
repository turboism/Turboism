package dev.turboism.script.gateway;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.math.BigDecimal;
import java.math.BigInteger;
import org.junit.jupiter.api.Test;

/** Unit tests for package-private collaborators extracted from {@link GatewayWireCodec} and {@link PythonSdkGatewaySession}. */
final class GatewayWireCodecCollaboratorsTest {

    @Test
    void methodIdRemapperTranslatesAndRejectsUnmappedIds() {
        final GatewayMethodIdRemapper passthrough = new GatewayMethodIdRemapper(null, null);
        assertFalse(passthrough.isActive());
        assertEquals(42, passthrough.translate(42));

        final GatewayMethodIdRemapper remapper =
                new GatewayMethodIdRemapper(new int[] {10, -1, 25}, new String[] {"a#m0", "a#removed", "a#m2"});
        assertTrue(remapper.isActive());
        assertEquals(10, remapper.translate(0));
        assertEquals(25, remapper.translate(2));
        final IllegalArgumentException missing =
                assertThrows(IllegalArgumentException.class, () -> remapper.translate(1));
        assertTrue(missing.getMessage().contains("a#removed"));
        assertThrows(IllegalArgumentException.class, () -> remapper.translate(-1));
        assertThrows(IllegalArgumentException.class, () -> remapper.translate(3));
    }

    @Test
    void wireEncoderEncodesBigNumbersAndDetectsSentinels() {
        assertEquals(42L, GatewayWireEncoder.encodeBigInteger(BigInteger.valueOf(42L)));
        assertEquals(0L, GatewayWireEncoder.encodeBigDecimal(BigDecimal.ZERO));
        assertEquals(0.0d, GatewayWireEncoder.encodeBigDecimal(new BigDecimal("0.00")));
        assertEquals(123L, GatewayWireEncoder.encodeBigDecimal(new BigDecimal("123")));
        assertEquals(1.5d, GatewayWireEncoder.encodeBigDecimal(new BigDecimal("1.5")));
        assertFalse(GatewayWireEncoder.isUnavailableSentinel(null));
        assertFalse(GatewayWireEncoder.isUnavailableSentinel("not-an-enum"));
        assertFalse(GatewayWireEncoder.shouldSerializeEnumAsHandle(null));
    }
}
