package dev.turboism.script.gateway;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.turboism.script.msgpack.MessagePackCodec;
import dev.turboism.sdk.cubism.mesh.automesh.AlgorithmParameterDescriptor;
import dev.turboism.sdk.cubism.model.CubismExportTexture;
import dev.turboism.sdk.json.Json;
import dev.turboism.sdk.plugin.DisposableScope;
import dev.turboism.test.plugin.FakePluginContext;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.OutputStream;
import java.math.BigDecimal;
import java.math.BigInteger;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.Test;

final class PythonSdkGatewayBigDecimalAndOutputStreamTest {

    private static final String OWNER_ID = "exec:bigdecimal-outputstream-test";
    private static final byte[] PNG_SIGNATURE = new byte[] {(byte) 0x89, 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A};

    private static PythonSdkGatewaySession newSession(
            final DisposableScope scope,
            final ObjectHandleRegistry handles,
            final PythonSdkGatewaySession.CallbackSender callbackSender) {
        handles.openBucket(OWNER_ID, scope);
        final FakePluginContext ctx = FakePluginContext.builder().build();
        return new PythonSdkGatewaySession(
                OWNER_ID,
                ctx,
                Set.of(),
                handles,
                GeneratedSdkDispatcher.INSTANCE,
                null,
                callbackSender,
                Duration.ofSeconds(3));
    }

    private static Object msgpackRoundTrip(final Object value) throws IOException {
        return MessagePackCodec.decode(MessagePackCodec.encode(value));
    }

    @Test
    void toWireSerializesJsonBigDecimalValuesAsNativeNumbers() throws Exception {
        final DisposableScope scope = new DisposableScope();
        try {
            final ObjectHandleRegistry handles = new ObjectHandleRegistry();
            final PythonSdkGatewaySession session = newSession(scope, handles, (cb, ctx, args) -> {});
            final int initialHandles = handles.liveHandleCount();

            final Map<String, ?> parsedObj =
                    Json.parseObject("{\"intVal\":1,\"floatOne\":1.0,\"pi\":3.14159,\"negZero\":-0.0,"
                            + "\"sciSmall\":1.5e-4,\"sciInt\":1e5,\"hugeInt\":99999999999999999999999999}");
            final Object wireObj = msgpackRoundTrip(session.toWire(parsedObj));
            final Map<?, ?> map = assertInstanceOf(Map.class, wireObj);

            assertEquals(1L, map.get("intVal"));
            assertInstanceOf(Double.class, map.get("floatOne"));
            assertEquals(1.0d, ((Double) map.get("floatOne")).doubleValue(), 0.0d);
            assertInstanceOf(Double.class, map.get("pi"));
            assertEquals(3.14159d, ((Double) map.get("pi")).doubleValue(), 1e-12d);
            assertInstanceOf(Double.class, map.get("negZero"));
            assertEquals(0.0d, ((Double) map.get("negZero")).doubleValue(), 0.0d);
            assertInstanceOf(Double.class, map.get("sciSmall"));
            assertEquals(1.5e-4d, ((Double) map.get("sciSmall")).doubleValue(), 1e-15d);
            assertEquals(100_000L, map.get("sciInt"));
            assertInstanceOf(Double.class, map.get("hugeInt"));
            assertEquals(1e26d, ((Double) map.get("hugeInt")).doubleValue(), 1e14d);

            final List<?> parsedArr = Json.parseArray("[0, 0.0, -2.5, 1e25]");
            final Object wireArr = msgpackRoundTrip(session.toWire(parsedArr));
            final List<?> list = assertInstanceOf(List.class, wireArr);
            assertEquals(0L, list.get(0));
            assertEquals(0.0d, assertInstanceOf(Double.class, list.get(1)).doubleValue(), 0.0d);
            assertEquals(-2.5d, assertInstanceOf(Double.class, list.get(2)).doubleValue(), 0.0d);
            assertEquals(1e25d, assertInstanceOf(Double.class, list.get(3)).doubleValue(), 1e13d);
            assertEquals(initialHandles, handles.liveHandleCount(), "BigDecimal values must not leak remote handles");
        } finally {
            scope.close();
        }
    }

    @Test
    void toWireSerializesBigDecimalAndBigIntegerBoundariesAndRejectsInfinityOverflow() throws Exception {
        final DisposableScope scope = new DisposableScope();
        try {
            final ObjectHandleRegistry handles = new ObjectHandleRegistry();
            final PythonSdkGatewaySession session = newSession(scope, handles, (cb, ctx, args) -> {});
            final int initialHandles = handles.liveHandleCount();

            assertEquals(Long.MIN_VALUE, session.toWire(BigInteger.valueOf(Long.MIN_VALUE)));
            assertEquals(Long.MAX_VALUE, session.toWire(BigInteger.valueOf(Long.MAX_VALUE)));
            assertEquals(Long.MIN_VALUE, session.toWire(BigDecimal.valueOf(Long.MIN_VALUE)));
            assertEquals(Long.MAX_VALUE, session.toWire(BigDecimal.valueOf(Long.MAX_VALUE)));
            assertEquals(0L, session.toWire(new BigDecimal("0E+1000000")));
            assertEquals(
                    0.0d,
                    assertInstanceOf(Double.class, session.toWire(new BigDecimal("0.0")))
                            .doubleValue());
            assertEquals(100_000L, session.toWire(new BigDecimal("1E+5")));
            assertEquals(
                    1.0d,
                    assertInstanceOf(Double.class, session.toWire(new BigDecimal("1.0")))
                            .doubleValue());

            final BigInteger justAboveLong = BigInteger.valueOf(Long.MAX_VALUE).add(BigInteger.ONE);
            final Object encodedBigInt = msgpackRoundTrip(session.toWire(justAboveLong));
            assertInstanceOf(Double.class, encodedBigInt);
            assertTrue(Double.isFinite((Double) encodedBigInt));

            final BigDecimal justAboveLongDec = new BigDecimal(justAboveLong);
            final Object encodedBigDec = msgpackRoundTrip(session.toWire(justAboveLongDec));
            assertInstanceOf(Double.class, encodedBigDec);
            assertTrue(Double.isFinite((Double) encodedBigDec));

            // DoubleParameter canonical value produces BigDecimal via AutoMeshNestedValues
            final AlgorithmParameterDescriptor.DoubleParameter param = new AlgorithmParameterDescriptor.DoubleParameter(
                    "density", "Density", "desc", 0.0, 1.0, 0.25, 2, 0.5);
            final Object encodedParamDefault =
                    msgpackRoundTrip(session.toWire(new BigDecimal(param.canonicalDefaultValue())));
            assertEquals(
                    0.5d, assertInstanceOf(Double.class, encodedParamDefault).doubleValue(), 0.0d);

            // Fail-closed on IEEE-754 double overflow to prevent silent Infinity/-Infinity
            assertThrows(IllegalArgumentException.class, () -> session.toWire(new BigDecimal("1E+400")));
            assertThrows(IllegalArgumentException.class, () -> session.toWire(new BigDecimal("-1E+400")));
            assertThrows(IllegalArgumentException.class, () -> session.toWire(BigInteger.TEN.pow(400)));
            assertEquals(initialHandles, handles.liveHandleCount());
        } finally {
            scope.close();
        }
    }

    @Test
    void outputStreamFromWireBuffersWritesForwardsFlushAndKeepsPythonStreamOpenUnlessClosed() throws Exception {
        final DisposableScope scope = new DisposableScope();
        try {
            final ObjectHandleRegistry handles = new ObjectHandleRegistry();
            final ByteArrayOutputStream sink = new ByteArrayOutputStream();
            final AtomicInteger writeCalls = new AtomicInteger();
            final AtomicInteger flushCalls = new AtomicInteger();
            final AtomicBoolean closeCalled = new AtomicBoolean();

            final PythonSdkGatewaySession.CallbackSender sender = new PythonSdkGatewaySession.CallbackSender() {
                @Override
                public void sendAsyncCallback(
                        final int callbackId, final long rootContextHandleId, final List<Object> args) {
                    throw new AssertionError("OutputStream callbacks must be synchronous");
                }

                @Override
                public Object sendSyncCallback(
                        final int callbackId,
                        final String methodName,
                        final long rootContextHandleId,
                        final List<Object> args,
                        final Duration timeout) {
                    if (callbackId == 101 && "write".equals(methodName)) {
                        writeCalls.incrementAndGet();
                        final byte[] chunk = assertInstanceOf(byte[].class, args.get(0));
                        sink.writeBytes(chunk);
                        return chunk.length;
                    }
                    if (callbackId == 102 && "flush".equals(methodName)) {
                        flushCalls.incrementAndGet();
                        return null;
                    }
                    if (callbackId == 103 && "close".equals(methodName)) {
                        closeCalled.set(true);
                        return null;
                    }
                    throw new AssertionError("Unexpected callback: " + callbackId + "#" + methodName);
                }
            };
            final PythonSdkGatewaySession session = newSession(scope, handles, sender);

            final Map<String, Object> cbm = Map.of("$cbm", Map.of("write", 101, "flush", 102, "close", 103));
            assertEquals(8, session.compatibilityScore(cbm, OutputStream.class));
            assertEquals(-1, session.compatibilityScore(cbm, ByteArrayOutputStream.class));
            assertEquals(-1, session.compatibilityScore(Map.of("$cbm", Map.of("flush", 102)), OutputStream.class));

            final OutputStream proxy = session.fromWire(cbm, OutputStream.class);
            // Write 200 single bytes: must be coalesced into buffer rather than 200 IPCs
            for (int i = 0; i < 200; i++) {
                proxy.write(i & 0xFF);
            }
            assertEquals(0, writeCalls.get(), "Small single-byte writes should be buffered until flush or full");
            proxy.flush();
            assertEquals(1, writeCalls.get());
            assertEquals(1, flushCalls.get());
            assertFalse(closeCalled.get(), "flush() must not close the Python stream");

            // Large write (> 8 KiB buffer) bypasses buffer directly
            final byte[] largePayload = new byte[12_000];
            for (int i = 0; i < largePayload.length; i++) {
                largePayload[i] = (byte) (i * 31);
            }
            proxy.write(largePayload);
            assertEquals(2, writeCalls.get());
            assertFalse(closeCalled.get());

            final byte[] received = sink.toByteArray();
            assertEquals(200 + largePayload.length, received.length);
            for (int i = 0; i < 200; i++) {
                assertEquals((byte) (i & 0xFF), received[i]);
            }
            for (int i = 0; i < largePayload.length; i++) {
                assertEquals(largePayload[i], received[200 + i]);
            }

            // Explicit close() forwards close and blocks further writes
            proxy.close();
            assertTrue(closeCalled.get());
            assertThrows(IOException.class, () -> proxy.write(1));
        } finally {
            scope.close();
        }
    }

    @Test
    void outputStreamFromWireSupportsHandleResolutionOptionalFlushAndWrapsPythonErrorsAsIOException() throws Exception {
        final DisposableScope scope = new DisposableScope();
        try {
            final ObjectHandleRegistry handles = new ObjectHandleRegistry();
            final PythonSdkGatewaySession.CallbackSender failingSender = new PythonSdkGatewaySession.CallbackSender() {
                @Override
                public void sendAsyncCallback(
                        final int callbackId, final long rootContextHandleId, final List<Object> args) {
                    throw new AssertionError("Unexpected async callback");
                }

                @Override
                public Object sendSyncCallback(
                        final int callbackId,
                        final String methodName,
                        final long rootContextHandleId,
                        final List<Object> args,
                        final Duration timeout) {
                    if (callbackId == 201) {
                        throw new IllegalStateException("disk full");
                    }
                    return null;
                }
            };
            final PythonSdkGatewaySession session = newSession(scope, handles, failingSender);

            // Handle resolution for OutputStream and non-OutputStream handle rejection
            final ByteArrayOutputStream backing = new ByteArrayOutputStream();
            final long streamHandleId = handles.register(OWNER_ID, backing, OutputStream.class.getName());
            final long nonStreamHandleId = handles.register(OWNER_ID, "not-a-stream", String.class.getName());
            assertEquals(10, session.compatibilityScore(Map.of("$h", streamHandleId), OutputStream.class));
            assertEquals(-1, session.compatibilityScore(Map.of("$h", nonStreamHandleId), OutputStream.class));

            final OutputStream resolved = session.fromWire(Map.of("$h", streamHandleId), OutputStream.class);
            resolved.write("hello".getBytes(StandardCharsets.UTF_8));
            assertEquals("hello", backing.toString(StandardCharsets.UTF_8));

            // Reject $cbm without write
            assertThrows(
                    IllegalArgumentException.class,
                    () -> session.fromWire(Map.of("$cbm", Map.of("flush", 202)), OutputStream.class));

            // Python write failure is wrapped cleanly as IOException
            final OutputStream failingProxy =
                    session.fromWire(Map.of("$cbm", Map.of("write", 201)), OutputStream.class);
            failingProxy.write(new byte[] {1, 2, 3});
            final IOException ioEx = assertThrows(IOException.class, failingProxy::flush);
            assertTrue(ioEx.getMessage().contains("disk full"), ioEx.getMessage());
        } finally {
            scope.close();
        }
    }

    @Test
    void cubismExportTextureWritePngOverloadsResolveAndStreamValidPngThroughGateway() throws Exception {
        final DisposableScope scope = new DisposableScope();
        try {
            final ObjectHandleRegistry handles = new ObjectHandleRegistry();
            final ByteArrayOutputStream sink = new ByteArrayOutputStream();
            final AtomicBoolean closeCalled = new AtomicBoolean();

            final PythonSdkGatewaySession.CallbackSender sender = new PythonSdkGatewaySession.CallbackSender() {
                @Override
                public void sendAsyncCallback(
                        final int callbackId, final long rootContextHandleId, final List<Object> args) {
                    throw new AssertionError("Unexpected async callback");
                }

                @Override
                public Object sendSyncCallback(
                        final int callbackId,
                        final String methodName,
                        final long rootContextHandleId,
                        final List<Object> args,
                        final Duration timeout) {
                    if (callbackId == 301 && "write".equals(methodName)) {
                        final byte[] chunk = assertInstanceOf(byte[].class, args.get(0));
                        sink.writeBytes(chunk);
                        return chunk.length;
                    }
                    if (callbackId == 302 && "flush".equals(methodName)) {
                        return null;
                    }
                    if (callbackId == 303 && "close".equals(methodName)) {
                        closeCalled.set(true);
                        return null;
                    }
                    throw new AssertionError("Unexpected callback: " + callbackId + "#" + methodName);
                }
            };
            final PythonSdkGatewaySession session = newSession(scope, handles, sender);

            final int[] pixels = new int[] {0xFFFF0000, 0xFF00FF00, 0xFF0000FF, 0x80FFFFFF};
            final CubismExportTexture texture = new CubismExportTexture(2, 2, pixels);
            final long textureHandle = handles.register(OWNER_ID, texture, CubismExportTexture.class.getName());
            final Map<String, Object> cbm = Map.of("$cbm", Map.of("write", 301, "flush", 302, "close", 303));

            final int oneArgId = GeneratedSdkDispatcher.INSTANCE.resolveMethodId(
                    CubismExportTexture.class.getName(), "writePng", new Object[] {cbm}, session);
            assertTrue(oneArgId >= 0, "Expected writePng(OutputStream) overload to resolve");

            final int twoArgId = GeneratedSdkDispatcher.INSTANCE.resolveMethodId(
                    CubismExportTexture.class.getName(), "writePng", new Object[] {cbm, Boolean.FALSE}, session);
            assertTrue(twoArgId >= 0, "Expected writePng(OutputStream, boolean) overload to resolve");

            final PythonSdkGatewaySession.InvokeResponse response = session.handleOverloadWithMetadata(
                    CubismExportTexture.class.getName(), "writePng", textureHandle, List.of(cbm, Boolean.FALSE));
            assertEquals(3, response.releasedCallbackIds().size(), "Call-scoped writePng callbacks should release");
            assertFalse(closeCalled.get(), "writePng must leave caller Python stream open");

            final byte[] streamedPng = sink.toByteArray();
            assertTrue(streamedPng.length > PNG_SIGNATURE.length);
            for (int i = 0; i < PNG_SIGNATURE.length; i++) {
                assertEquals(PNG_SIGNATURE[i], streamedPng[i]);
            }
            assertArrayEquals(texture.encodePng(false), streamedPng);
        } finally {
            scope.close();
        }
    }
}
