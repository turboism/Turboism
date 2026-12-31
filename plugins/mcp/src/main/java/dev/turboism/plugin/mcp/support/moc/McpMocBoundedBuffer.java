package dev.turboism.plugin.mcp.support.moc;

import dev.turboism.plugin.digest.PluginSha256;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.OutputStream;
import java.security.MessageDigest;
import java.util.Arrays;
import java.util.Objects;
import java.util.function.Supplier;

/** Bounded in-memory output buffer with optional incremental SHA-256 tracking for MOC archive assembly. */
public final class McpMocBoundedBuffer extends OutputStream {
    private final DirectByteArrayOutputStream bytes = new DirectByteArrayOutputStream();
    private final int limit;
    private final MessageDigest sha256;
    private final Supplier<? extends IOException> budgetExceeded;
    private String cachedSha256Hex;

    /**
     * Creates a bounded buffer with incremental SHA-256 tracking enabled.
     *
     * @param limit maximum permitted byte count
     * @param maxLimit absolute upper bound permitted for {@code limit}
     * @param budgetExceeded factory for the exception thrown when the byte limit is exceeded
     */
    public McpMocBoundedBuffer(int limit, int maxLimit, Supplier<? extends IOException> budgetExceeded) {
        this(limit, maxLimit, true, budgetExceeded);
    }

    /**
     * Creates a bounded buffer with configurable incremental SHA-256 tracking.
     *
     * @param limit maximum permitted byte count
     * @param maxLimit absolute upper bound permitted for {@code limit}
     * @param trackSha256 whether to compute an incremental SHA-256 digest on write
     * @param budgetExceeded factory for the exception thrown when the byte limit is exceeded
     */
    public McpMocBoundedBuffer(
            int limit, int maxLimit, boolean trackSha256, Supplier<? extends IOException> budgetExceeded) {
        if (limit < 1 || limit > maxLimit) {
            throw new IllegalArgumentException();
        }
        this.limit = limit;
        this.sha256 = trackSha256 ? PluginSha256.digest() : null;
        this.budgetExceeded = Objects.requireNonNull(budgetExceeded, "budgetExceeded");
    }

    @Override
    public void write(int value) throws IOException {
        if (bytes.rawCount() >= limit) {
            throw budgetExceeded.get();
        }
        bytes.write(value);
        if (sha256 != null) {
            sha256.update((byte) value);
        }
    }

    @Override
    public void write(byte[] value, int off, int length) throws IOException {
        Objects.checkFromIndexSize(off, length, value.length);
        if ((long) bytes.rawCount() + length > limit) {
            throw budgetExceeded.get();
        }
        if (length == 0) {
            return;
        }
        bytes.write(value, off, length);
        if (sha256 != null) {
            sha256.update(value, off, length);
        }
    }

    /**
     * Returns the lowercase hexadecimal SHA-256 digest of all bytes written to this buffer.
     *
     * @return the lowercase hexadecimal SHA-256 digest
     */
    public String sha256Hex() {
        if (sha256 == null) {
            throw new IllegalStateException("SHA-256 tracking was not enabled for this buffer.");
        }
        if (cachedSha256Hex == null) {
            cachedSha256Hex = PluginSha256.hex(sha256);
        }
        return cachedSha256Hex;
    }

    /**
     * Returns the buffered bytes, avoiding an extra copy when the backing buffer matches the exact length.
     *
     * @return the written byte array
     */
    public byte[] toByteArray() {
        return bytes.toOwnedByteArray();
    }

    private static final class DirectByteArrayOutputStream extends ByteArrayOutputStream {
        int rawCount() {
            return count;
        }

        byte[] toOwnedByteArray() {
            return buf.length == count ? buf : Arrays.copyOf(buf, count);
        }
    }
}
