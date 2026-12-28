package dev.turboism.script.gateway;

import java.io.IOException;
import java.io.InterruptedIOException;
import java.io.OutputStream;
import java.util.Arrays;
import java.util.List;
import java.util.Objects;

/**
 * Package-private {@link OutputStream} proxy forwarding buffered writes, flushes, and close calls
 * to a Python {@code $cbm} callback object via {@link GatewaySyncCallbackCoordinator}.
 */
final class GatewayCallbackOutputStream extends OutputStream {

    private static final int OUTPUT_STREAM_BUFFER_BYTES = 8 * 1024;
    private static final Object[] EMPTY_ARGS = new Object[0];

    private final GatewaySyncCallbackCoordinator syncCoordinator;
    private final int writeCallbackId;
    private final Integer flushCallbackId;
    private final Integer closeCallbackId;
    private final byte[] buffer = new byte[OUTPUT_STREAM_BUFFER_BYTES];
    private final Object lock = new Object();
    private int buffered;
    private boolean closed;

    GatewayCallbackOutputStream(
            final GatewaySyncCallbackCoordinator syncCoordinator,
            final int writeCallbackId,
            final Integer flushCallbackId,
            final Integer closeCallbackId) {
        this.syncCoordinator = Objects.requireNonNull(syncCoordinator, "syncCoordinator");
        this.writeCallbackId = writeCallbackId;
        this.flushCallbackId = flushCallbackId;
        this.closeCallbackId = closeCallbackId;
    }

    @Override
    public void write(final int b) throws IOException {
        synchronized (lock) {
            ensureOpen();
            buffer[buffered++] = (byte) b;
            if (buffered == buffer.length) {
                flushBufferLocked();
            }
        }
    }

    @Override
    public void write(final byte[] b, final int off, final int len) throws IOException {
        Objects.requireNonNull(b, "b");
        Objects.checkFromIndexSize(off, len, b.length);
        if (len == 0) {
            return;
        }
        synchronized (lock) {
            ensureOpen();
            if (len <= buffer.length - buffered) {
                System.arraycopy(b, off, buffer, buffered, len);
                buffered += len;
                if (buffered == buffer.length) {
                    flushBufferLocked();
                }
                return;
            }
            flushBufferLocked();
            if (len < buffer.length) {
                System.arraycopy(b, off, buffer, 0, len);
                buffered = len;
                return;
            }
            int cursor = off;
            int remaining = len;
            while (remaining > 0) {
                final int chunkLen = Math.min(remaining, PythonSdkGatewaySession.DEFAULT_STREAM_CHUNK_BYTES);
                final byte[] chunk = Arrays.copyOfRange(b, cursor, cursor + chunkLen);
                writeChunkLocked(chunk);
                cursor += chunkLen;
                remaining -= chunkLen;
            }
        }
    }

    @Override
    public void flush() throws IOException {
        synchronized (lock) {
            ensureOpen();
            flushBufferLocked();
            if (flushCallbackId != null) {
                invokeStreamCallback(flushCallbackId, "flush", List.of());
            }
        }
    }

    @Override
    public void close() throws IOException {
        synchronized (lock) {
            if (closed) {
                return;
            }
            try {
                flushBufferLocked();
                if (closeCallbackId != null) {
                    invokeStreamCallback(closeCallbackId, GatewaySessionRegistrations.CLOSE_MEMBER_NAME, List.of());
                }
            } finally {
                closed = true;
            }
        }
    }

    void flushBufferedOnly() throws IOException {
        synchronized (lock) {
            if (!closed) {
                flushBufferLocked();
            }
        }
    }

    private void ensureOpen() throws IOException {
        if (closed) {
            throw new IOException("Python OutputStream proxy is closed");
        }
    }

    private void flushBufferLocked() throws IOException {
        if (buffered == 0) {
            return;
        }
        final byte[] chunk = Arrays.copyOf(buffer, buffered);
        buffered = 0;
        writeChunkLocked(chunk);
    }

    private void writeChunkLocked(final byte[] chunk) throws IOException {
        invokeStreamCallback(writeCallbackId, "write", List.of(chunk));
    }

    private void invokeStreamCallback(final int callbackId, final String methodName, final List<Object> encodedArgs)
            throws IOException {
        try {
            syncCoordinator.dispatchSyncCallback(
                    "OutputStream#" + methodName, callbackId, methodName, EMPTY_ARGS, encodedArgs);
        } catch (RuntimeException failure) {
            if (failure.getCause() instanceof InterruptedException
                    || Thread.currentThread().isInterrupted()) {
                final InterruptedIOException interrupted = new InterruptedIOException(
                        "Python OutputStream." + methodName + "() interrupted: " + failure.getMessage());
                interrupted.initCause(failure);
                throw interrupted;
            }
            final String detail = failure.getMessage();
            throw new IOException(
                    "Python OutputStream."
                            + methodName
                            + "() failed"
                            + (detail != null && !detail.isBlank() ? ": " + detail : ""),
                    failure);
        }
    }
}
