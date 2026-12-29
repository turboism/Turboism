package dev.turboism.script.gateway;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.turboism.script.msgpack.MessagePackCodec;
import dev.turboism.sdk.cubism.command.EditorCsvEncoding;
import dev.turboism.sdk.plugin.DisposableScope;
import dev.turboism.test.plugin.FakePluginContext;
import java.math.BigDecimal;
import java.math.BigInteger;
import java.nio.charset.Charset;
import java.nio.charset.IllegalCharsetNameException;
import java.nio.charset.StandardCharsets;
import java.nio.charset.UnsupportedCharsetException;
import java.time.Duration;
import java.util.Set;
import org.junit.jupiter.api.Test;

/** Unit tests for package-private collaborators extracted from {@link GatewayWireCodec} and {@link PythonSdkGatewaySession}. */
final class GatewayWireCodecCollaboratorsTest {

    private static final String OWNER_ID = "exec:gateway-wire-codec-collaborators-test";

    private static PythonSdkGatewaySession newSession(final DisposableScope scope, final ObjectHandleRegistry handles) {
        handles.openBucket(OWNER_ID, scope);
        final FakePluginContext ctx = FakePluginContext.builder().build();
        return new PythonSdkGatewaySession(
                OWNER_ID,
                ctx,
                Set.of(),
                handles,
                GeneratedSdkDispatcher.INSTANCE,
                null,
                (cb, rootCtx, args) -> {},
                Duration.ofSeconds(3));
    }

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

    @Test
    void charsetRoundTripsAsCanonicalNameWithoutLeakingHandlesAndRejectsInvalidNames() throws Exception {
        try (DisposableScope scope = new DisposableScope()) {
            final ObjectHandleRegistry handles = new ObjectHandleRegistry();
            final PythonSdkGatewaySession session = newSession(scope, handles);
            final int initialHandles = handles.liveHandleCount();

            final Object utf8Wire =
                    MessagePackCodec.decode(MessagePackCodec.encode(session.toWire(EditorCsvEncoding.UTF_8.charset())));
            final Object shiftJisWire = MessagePackCodec.decode(
                    MessagePackCodec.encode(session.toWire(EditorCsvEncoding.SHIFT_JIS.charset())));

            assertEquals("UTF-8", utf8Wire);
            assertEquals("Shift_JIS", shiftJisWire);
            assertEquals(
                    initialHandles,
                    handles.liveHandleCount(),
                    "Charset values must serialize as canonical name strings without leaking object handles");

            assertEquals(StandardCharsets.UTF_8, session.fromWire("UTF-8", Charset.class));
            assertEquals(StandardCharsets.UTF_8, session.fromWire("utf-8", Charset.class));
            assertEquals(Charset.forName("Shift_JIS"), session.fromWire("Shift_JIS", Charset.class));
            assertEquals(StandardCharsets.ISO_8859_1, session.fromWire(StandardCharsets.ISO_8859_1, Charset.class));
            assertNull(session.fromWire(null, Charset.class));

            assertThrows(IllegalCharsetNameException.class, () -> session.fromWire("", Charset.class));
            assertThrows(IllegalCharsetNameException.class, () -> session.fromWire("   ", Charset.class));
            assertThrows(IllegalCharsetNameException.class, () -> session.fromWire("invalid charset!", Charset.class));
            assertThrows(
                    UnsupportedCharsetException.class,
                    () -> session.fromWire("X-TURBOISM-UNSUPPORTED-CHARSET", Charset.class));
            assertThrows(IllegalArgumentException.class, () -> session.fromWire(42, Charset.class));
        }
    }

    @Test
    void charsetCompatibilityScoreRanksBelowStringAndAboveObject() throws Exception {
        try (DisposableScope scope = new DisposableScope()) {
            final ObjectHandleRegistry handles = new ObjectHandleRegistry();
            final PythonSdkGatewaySession session = newSession(scope, handles);

            final int stringScore = session.compatibilityScore("UTF-8", String.class);
            final int charsetScore = session.compatibilityScore("UTF-8", Charset.class);
            final int objectScore = session.compatibilityScore("UTF-8", Object.class);

            assertEquals(10, stringScore);
            assertEquals(8, charsetScore);
            assertTrue(stringScore > charsetScore, "String overload must outrank Charset overload for string inputs");
            assertTrue(charsetScore > objectScore, "Charset overload must outrank Object fallback for string inputs");
            assertEquals(-1, session.compatibilityScore(42, Charset.class));
            assertEquals(1, session.compatibilityScore(null, Charset.class));
        }
    }
}
