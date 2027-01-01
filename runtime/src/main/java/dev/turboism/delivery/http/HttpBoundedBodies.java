package dev.turboism.delivery.http;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.util.Objects;

/** Bounded HTTP response body readers with optional per-chunk deadline/cancellation checks. */
public final class HttpBoundedBodies {

    /** Default read buffer size (8 KiB). */
    public static final int DEFAULT_BUFFER_BYTES = 8192;

    private HttpBoundedBodies() {}

    /** Hook invoked before each chunk read and after EOF to enforce deadlines or cancellation. */
    @FunctionalInterface
    public interface Guard {
        /**
         * Verifies that reading may continue.
         *
         * @throws IOException if the deadline elapsed or the request was cancelled/interrupted
         */
        void check() throws IOException;
    }

    /**
     * Reads at most {@code maxBytes} from {@code input}, checking {@code guard} around every chunk.
     *
     * @param input response stream (may be {@code null}, yielding an empty byte array)
     * @param maxBytes maximum permitted response bytes (inclusive)
     * @param bufferBytes read buffer size in bytes
     * @param guard deadline/cancellation check invoked before each read and after EOF
     * @param limitMessage exception message if the stream exceeds {@code maxBytes}
     * @param interruptedMessage exception message if a runtime failure occurs while interrupted
     * @return complete response bytes within {@code maxBytes}
     * @throws IOException if the stream exceeds {@code maxBytes}, reading fails, or {@code guard} rejects
     */
    public static byte[] readBounded(
            final InputStream input,
            final int maxBytes,
            final int bufferBytes,
            final Guard guard,
            final String limitMessage,
            final String interruptedMessage)
            throws IOException {
        Objects.requireNonNull(guard, "guard");
        Objects.requireNonNull(limitMessage, "limitMessage");
        Objects.requireNonNull(interruptedMessage, "interruptedMessage");
        if (input == null) {
            return new byte[0];
        }
        final ByteArrayOutputStream output = new ByteArrayOutputStream();
        final byte[] buffer = new byte[bufferBytes];
        int total = 0;
        for (int read; ; ) {
            guard.check();
            try {
                read = input.read(buffer);
            } catch (RuntimeException failure) {
                if (Thread.currentThread().isInterrupted()) {
                    throw new IOException(interruptedMessage, failure);
                }
                throw failure;
            }
            if (read < 0) {
                break;
            }
            if (read == 0) {
                continue;
            }
            if (read > maxBytes - total) {
                throw new IOException(limitMessage);
            }
            output.write(buffer, 0, read);
            total += read;
        }
        guard.check();
        return output.toByteArray();
    }

    /**
     * Reads at most {@code maxBytes} from a synchronous response stream without a per-chunk callback.
     *
     * @param input response stream (may be {@code null}, yielding an empty byte array)
     * @param maxBytes maximum permitted response bytes (inclusive)
     * @param limitMessage exception message if the stream exceeds {@code maxBytes}
     * @return complete response bytes within {@code maxBytes}
     * @throws IOException if the stream exceeds {@code maxBytes} or reading fails
     */
    public static byte[] readBoundedSimple(
            final InputStream input, final int maxBytes, final String limitMessage) throws IOException {
        Objects.requireNonNull(limitMessage, "limitMessage");
        if (input == null) {
            return new byte[0];
        }
        final byte[] bytes = input.readNBytes(maxBytes + 1);
        if (bytes.length > maxBytes) {
            throw new IOException(limitMessage);
        }
        return bytes;
    }
}
