package dev.turboism.adapter.cubism.optimization.save;

import java.io.IOException;
import java.io.RandomAccessFile;
import java.lang.invoke.MethodHandles;
import java.lang.invoke.VarHandle;
import java.nio.ByteOrder;
import java.util.Arrays;
import java.util.Objects;

/**
 * Buffers sequential archive writes to {@link RandomAccessFile} while tracking logical offsets
 * and keeping caller payload arrays immutable during obfuscation.
 */
public final class BufferedRandomAccessWriter {

    private static final int WRITE_BUFFER_BYTES = 256 * 1024;
    private static final int BYTE_MASK = 0xFF;
    private static final long BYTE_LONG_MASK = 0xFFL;
    private static final long BYTE_BROADCAST_MULTIPLIER = 0x0101_0101_0101_0101L;
    private static final int LONG_HIGH_SHIFT = 32;
    private static final byte ZERO_BYTE = 0;
    private static final VarHandle LONG_VIEW =
            MethodHandles.byteArrayViewVarHandle(long[].class, ByteOrder.nativeOrder());

    private final RandomAccessFile raf;
    private final byte[] buffer = new byte[WRITE_BUFFER_BYTES];
    private long bufferStartOffset;
    private int bufferPos;
    private boolean rafOffsetDesynced;
    private boolean closed;

    /**
     * Wraps {@code raf} with an in-memory sequential write buffer.
     *
     * @param raf underlying host {@link RandomAccessFile}
     * @throws IOException if querying the initial file pointer fails
     */
    public BufferedRandomAccessWriter(final RandomAccessFile raf) throws IOException {
        this.raf = Objects.requireNonNull(raf, "raf");
        this.bufferStartOffset = this.raf.getFilePointer();
    }

    /**
     * Flushes pending bytes and returns the underlying {@link RandomAccessFile} for channel sync.
     *
     * @return flushed underlying file handle
     * @throws IOException if flushing fails
     */
    public RandomAccessFile flushAndGetFile() throws IOException {
        flush();
        this.rafOffsetDesynced = true;
        return this.raf;
    }

    /**
     * Flushes pending bytes and closes the underlying {@link RandomAccessFile}.
     *
     * @throws IOException if flushing or closing fails
     */
    public void close() throws IOException {
        if (this.closed) {
            return;
        }
        try {
            flush();
        } finally {
            this.closed = true;
            this.rafOffsetDesynced = false;
            this.raf.close();
        }
    }

    /**
     * Seeks to {@code pos}, flushing dirty buffered bytes only when moving away from EOF cursor.
     *
     * @param pos target byte offset
     * @throws IOException if seeking fails
     */
    public void seek(final long pos) throws IOException {
        if (!this.rafOffsetDesynced && pos == getFilePointer()) {
            return;
        }
        flush();
        this.raf.seek(pos);
        this.bufferStartOffset = pos;
        this.rafOffsetDesynced = false;
    }

    /**
     * Returns the logical write offset matching {@link RandomAccessFile#getFilePointer()}.
     *
     * @return logical file offset in bytes
     * @throws IOException if querying the underlying handle fails
     */
    public long getFilePointer() throws IOException {
        if (this.rafOffsetDesynced) {
            return this.raf.getFilePointer();
        }
        return this.bufferStartOffset + this.bufferPos;
    }

    /**
     * Writes {@code zeroCount} zero bytes.
     *
     * @param zeroCount number of zero bytes to append
     * @throws IOException if writing fails
     */
    public void writeZeros(final int zeroCount) throws IOException {
        if (zeroCount <= 0) {
            return;
        }
        syncExternalOffsetIfNeeded();
        int remaining = zeroCount;
        while (remaining > 0) {
            if (this.bufferPos == WRITE_BUFFER_BYTES) {
                flush();
            }
            final int run = Math.min(remaining, WRITE_BUFFER_BYTES - this.bufferPos);
            Arrays.fill(this.buffer, this.bufferPos, this.bufferPos + run, ZERO_BYTE);
            this.bufferPos += run;
            remaining -= run;
        }
    }

    /**
     * Writes a single byte XORed with {@code key}.
     *
     * @param value the value
     * @param key the key
     * @throws java.io.IOException if an error occurs
     */
    public void writeByte(final byte value, final int key) throws IOException {
        ensureSpace(1);
        this.buffer[this.bufferPos++] = (byte) (value ^ key);
    }

    /**
     * Writes a big-endian 16-bit value XORed with {@code key}.
     *
     * @param value the value
     * @param key the key
     * @throws java.io.IOException if an error occurs
     */
    public void writeShort(final short value, final int key) throws IOException {
        final int xored = value ^ key;
        ensureSpace(2);
        this.buffer[this.bufferPos++] = (byte) ((xored >>> 8) & BYTE_MASK);
        this.buffer[this.bufferPos++] = (byte) (xored & BYTE_MASK);
    }

    /**
     * Writes a big-endian 32-bit value XORed with {@code key}.
     *
     * @param value the value
     * @param key the key
     * @throws java.io.IOException if an error occurs
     */
    public void writeInt(final int value, final int key) throws IOException {
        final int xored = value ^ key;
        ensureSpace(4);
        this.buffer[this.bufferPos++] = (byte) ((xored >>> 24) & BYTE_MASK);
        this.buffer[this.bufferPos++] = (byte) ((xored >>> 16) & BYTE_MASK);
        this.buffer[this.bufferPos++] = (byte) ((xored >>> 8) & BYTE_MASK);
        this.buffer[this.bufferPos++] = (byte) (xored & BYTE_MASK);
    }

    /**
     * Writes a big-endian 64-bit value XORed with the exact Cubism sign-extended 64-bit key mask.
     *
     * @param value the value
     * @param key the key
     * @throws java.io.IOException if an error occurs
     */
    public void writeLong(final long value, final int key) throws IOException {
        // Mirror Cubism's (i2l << 32) | i2l sign-extended mask calculation verbatim.
        final long mask = (((long) key) << LONG_HIGH_SHIFT) | ((long) key);
        final long xored = value ^ mask;
        ensureSpace(8);
        this.buffer[this.bufferPos++] = (byte) ((xored >>> 56) & BYTE_MASK);
        this.buffer[this.bufferPos++] = (byte) ((xored >>> 48) & BYTE_MASK);
        this.buffer[this.bufferPos++] = (byte) ((xored >>> 40) & BYTE_MASK);
        this.buffer[this.bufferPos++] = (byte) ((xored >>> 32) & BYTE_MASK);
        this.buffer[this.bufferPos++] = (byte) ((xored >>> 24) & BYTE_MASK);
        this.buffer[this.bufferPos++] = (byte) ((xored >>> 16) & BYTE_MASK);
        this.buffer[this.bufferPos++] = (byte) ((xored >>> 8) & BYTE_MASK);
        this.buffer[this.bufferPos++] = (byte) (xored & BYTE_MASK);
    }

    /**
     * Writes a slice of {@code data}, XORing into the internal write buffer without mutating
     * {@code data} in place.
     *
     * @param data the data
     * @param off the off
     * @param len the len
     * @param key the key
     * @param ignoredRestore whether ignored restore is enabled
     * @throws java.io.IOException if an error occurs
     */
    public void writeBytes(final byte[] data, final int off, final int len, final int key, final boolean ignoredRestore)
            throws IOException {
        Objects.requireNonNull(data, "data");
        if (off < 0 || len < 0 || off > data.length - len) {
            throw new IndexOutOfBoundsException();
        }
        if (len == 0) {
            return;
        }
        syncExternalOffsetIfNeeded();
        if (key == 0) {
            writeUnmaskedBytes(data, off, len);
            return;
        }
        final long keyWord = (key & BYTE_LONG_MASK) * BYTE_BROADCAST_MULTIPLIER;
        int src = off;
        int remaining = len;
        while (remaining > 0) {
            if (this.bufferPos == WRITE_BUFFER_BYTES) {
                flush();
            }
            final int space = WRITE_BUFFER_BYTES - this.bufferPos;
            final int count = Math.min(remaining, space);
            int dst = this.bufferPos;
            final int dstEnd = dst + count;
            final int wordLimit = dstEnd - Long.BYTES;
            while (dst <= wordLimit) {
                final long word = (long) LONG_VIEW.get(data, src);
                LONG_VIEW.set(this.buffer, dst, word ^ keyWord);
                src += Long.BYTES;
                dst += Long.BYTES;
            }
            while (dst < dstEnd) {
                this.buffer[dst++] = (byte) (data[src++] ^ key);
            }
            this.bufferPos = dstEnd;
            remaining -= count;
        }
    }

    private void writeUnmaskedBytes(final byte[] data, final int off, final int len) throws IOException {
        if (len <= WRITE_BUFFER_BYTES - this.bufferPos) {
            System.arraycopy(data, off, this.buffer, this.bufferPos, len);
            this.bufferPos += len;
            return;
        }
        if (len >= WRITE_BUFFER_BYTES) {
            flush();
            this.raf.write(data, off, len);
            this.bufferStartOffset += len;
            return;
        }
        int src = off;
        int remaining = len;
        while (remaining > 0) {
            if (this.bufferPos == WRITE_BUFFER_BYTES) {
                flush();
            }
            final int count = Math.min(remaining, WRITE_BUFFER_BYTES - this.bufferPos);
            System.arraycopy(data, src, this.buffer, this.bufferPos, count);
            this.bufferPos += count;
            src += count;
            remaining -= count;
        }
    }

    private void syncExternalOffsetIfNeeded() throws IOException {
        if (this.rafOffsetDesynced) {
            this.bufferStartOffset = this.raf.getFilePointer();
            this.rafOffsetDesynced = false;
        }
    }

    private void ensureSpace(final int required) throws IOException {
        syncExternalOffsetIfNeeded();
        if (WRITE_BUFFER_BYTES - this.bufferPos < required) {
            flush();
        }
    }

    private void flush() throws IOException {
        if (this.bufferPos > 0) {
            this.raf.write(this.buffer, 0, this.bufferPos);
            this.bufferStartOffset += this.bufferPos;
            this.bufferPos = 0;
        }
    }
}
