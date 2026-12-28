package dev.turboism.script.host;

import dev.turboism.core.runtime.work.FatalErrors;
import dev.turboism.runtime.exec.RuntimeThreads;
import dev.turboism.script.gateway.SdkDispatchTable;
import dev.turboism.script.msgpack.MessagePackCodec;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import java.util.function.Consumer;

/**
 * Handshake reading, cryptographic token verification, bridge protocol version negotiation,
 * OS confinement confirmation, and {@code SYNC_TABLE} method-ID remapping for {@link PythonHostManager}.
 */
final class PythonWorkerHandshake {

    private static final int MAX_SYNC_TABLE_ENTRIES = 65_536;

    private PythonWorkerHandshake() {}

    static Object readHandshakeWithTimeout(final InputStream in, final Duration timeout, final String phase)
            throws IOException {
        final CompletableFuture<Object> handshake = new CompletableFuture<>();
        final Thread handshakeReader = new Thread(
                () -> {
                    try {
                        handshake.complete(MessagePackCodec.readFrame(in));
                    } catch (Throwable failure) {
                        FatalErrors.rethrowIfFatal(failure);
                        handshake.completeExceptionally(failure);
                    }
                },
                RuntimeThreads.THREAD_NAME_PREFIX + "-python-handshake");
        handshakeReader.setDaemon(true);
        handshakeReader.start();
        try {
            return handshake.get(timeout.toMillis(), TimeUnit.MILLISECONDS);
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
            throw new IOException("Interrupted waiting for Python worker " + phase + " handshake", interrupted);
        } catch (Exception failure) {
            throw new IOException("Timed out waiting for Python worker " + phase + " handshake", failure);
        }
    }

    static int negotiateProtocolVersion(final Map<?, ?> hello) throws IOException {
        final Object rawMin = hello.get("minV");
        final Object rawMax = hello.get("maxV");
        final int workerMin;
        final int workerMax;
        if (rawMin != null || rawMax != null) {
            if (!(rawMin instanceof Number minNum) || !(rawMax instanceof Number maxNum)) {
                throw new IOException("Incompatible Python bridge protocol version: malformed range minV="
                        + rawMin
                        + ", maxV="
                        + rawMax);
            }
            workerMin = minNum.intValue();
            workerMax = maxNum.intValue();
            if (workerMin > workerMax) {
                throw new IOException("Incompatible Python bridge protocol version: invalid range ["
                        + workerMin
                        + ", "
                        + workerMax
                        + "]");
            }
        } else {
            final Object rawVersion = hello.get("v");
            if (!(rawVersion instanceof Number versionNum)) {
                throw new IOException("Incompatible Python bridge protocol version: expected range ["
                        + PythonHostManager.MIN_PROTOCOL_VERSION
                        + ", "
                        + PythonHostManager.MAX_PROTOCOL_VERSION
                        + "], got "
                        + rawVersion);
            }
            workerMin = versionNum.intValue();
            workerMax = workerMin;
        }
        final int overlapLow = Math.max(workerMin, PythonHostManager.MIN_PROTOCOL_VERSION);
        final int overlapHigh = Math.min(workerMax, PythonHostManager.MAX_PROTOCOL_VERSION);
        if (overlapLow > overlapHigh) {
            throw new IOException("Incompatible Python bridge protocol version: host supports ["
                    + PythonHostManager.MIN_PROTOCOL_VERSION
                    + ", "
                    + PythonHostManager.MAX_PROTOCOL_VERSION
                    + "], worker supports ["
                    + workerMin
                    + ", "
                    + workerMax
                    + "]");
        }
        return overlapHigh;
    }

    static int validateHelloCore(
            final Object helloRaw, final String expectedToken, final PythonVersionSpec requiresPython)
            throws IOException {
        if (!(helloRaw instanceof Map<?, ?> hello)
                || !"HELLO".equals(hello.get("t"))
                || !constantTimeTokenEquals(expectedToken, hello.get("tok"))) {
            throw new IOException("Python worker failed cryptographic handshake verification");
        }
        final int negotiatedVersion = negotiateProtocolVersion(hello);
        if (requiresPython != null) {
            final Object rawPy = hello.get("py");
            if (!(rawPy instanceof String pyVersion) || pyVersion.isBlank()) {
                throw new IOException("Python worker HELLO handshake missing Python version required to satisfy "
                        + "requiresPython '"
                        + requiresPython
                        + "'");
            }
            final boolean matches;
            try {
                matches = requiresPython.matches(pyVersion);
            } catch (IllegalArgumentException invalidVersion) {
                throw new IOException(
                        "Python worker reported unparseable Python version '"
                                + pyVersion
                                + "' while checking requiresPython '"
                                + requiresPython
                                + "'",
                        invalidVersion);
            }
            if (!matches) {
                throw new IOException("Python interpreter version "
                        + pyVersion
                        + " does not satisfy plugin requiresPython constraint '"
                        + requiresPython
                        + "'");
            }
        }
        return negotiatedVersion;
    }

    static PythonHostManager.HelloHandshakeResult validateHelloHandshake(
            final Object helloRaw,
            final String expectedToken,
            final PythonWorkerSandbox.PreparedLaunch launch,
            final boolean failClosed,
            final Consumer<String> diagnostics,
            final PythonVersionSpec requiresPython,
            final String hostTableHash)
            throws IOException {
        final int negotiatedVersion = validateHelloCore(helloRaw, expectedToken, requiresPython);
        final Map<?, ?> hello = (Map<?, ?>) helloRaw;
        final boolean tableSyncRequired = negotiatedVersion >= PythonHostManager.PROTOCOL_VERSION_HELLO_ACK
                && hostTableHash != null
                && !hostTableHash.isEmpty()
                && !hostTableHash.equals(hello.get("tableHash"));
        final boolean workerReportedConfined = Boolean.TRUE.equals(hello.get("osConfined"));
        final String workerBackend =
                hello.get("osBackend") instanceof String s && !s.isBlank() ? s : "audit-hook-only";
        final boolean verifiedConfined = launch.osConfined() && workerReportedConfined;
        if (!verifiedConfined) {
            if (launch.osConfined()) {
                diagnostics.accept("SECURITY WARNING: Python worker did not confirm active OS confinement (requested="
                        + launch.backend()
                        + ", reported="
                        + workerBackend
                        + "); enforcing PEP 578 audit hook"
                        + (failClosed ? " — aborting due to fail-closed policy." : "."));
            }
            if (failClosed) {
                throw new IOException("Python worker did not confirm active OS confinement (backend="
                        + workerBackend
                        + ") and fail-closed policy is enabled");
            }
            return new PythonHostManager.HelloHandshakeResult(
                    false, "audit-hook-only", negotiatedVersion, tableSyncRequired);
        }
        return new PythonHostManager.HelloHandshakeResult(true, workerBackend, negotiatedVersion, tableSyncRequired);
    }

    static PythonHostManager.MethodIdRemap buildMethodIdRemap(
            final Object syncFrameRaw, final SdkDispatchTable dispatcher) throws IOException {
        if (!(syncFrameRaw instanceof Map<?, ?> frame) || !"SYNC_TABLE".equals(frame.get("t"))) {
            throw new IOException("Expected SYNC_TABLE handshake frame from Python worker");
        }
        if (!(frame.get("keys") instanceof List<?> rawKeys)) {
            throw new IOException("Malformed SYNC_TABLE frame: missing 'keys' list");
        }
        if (rawKeys.size() > MAX_SYNC_TABLE_ENTRIES) {
            throw new IOException("SYNC_TABLE frame exceeds maximum entry limit ("
                    + MAX_SYNC_TABLE_ENTRIES
                    + "): "
                    + rawKeys.size());
        }
        final int count = rawKeys.size();
        final int[] remap = new int[count];
        final String[] workerKeys = new String[count];
        for (int i = 0; i < count; i++) {
            final Object rawKey = rawKeys.get(i);
            final String key = rawKey instanceof String s ? s : "";
            workerKeys[i] = key;
            remap[i] = key.isEmpty() ? -1 : dispatcher.resolveMethodIdByKey(key);
        }
        return new PythonHostManager.MethodIdRemap(remap, workerKeys);
    }

    private static boolean constantTimeTokenEquals(final String expected, final Object actual) {
        if (!(actual instanceof String candidate)) {
            return false;
        }
        return MessageDigest.isEqual(
                expected.getBytes(StandardCharsets.UTF_8), candidate.getBytes(StandardCharsets.UTF_8));
    }
}
