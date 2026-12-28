package dev.turboism.script.shm;

import dev.turboism.core.reflect.HostClassCache;
import dev.turboism.core.reflect.HostHandleBinder;
import dev.turboism.core.runtime.work.FatalErrors;
import java.io.IOException;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.MappedByteBuffer;
import java.nio.channels.FileChannel;
import java.nio.file.DirectoryStream;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.time.Duration;
import java.time.Instant;
import java.util.EnumSet;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Memory-mapped shared-memory arena for zero-copy numerical array transfer between the host JVM and
 * the companion CPython worker process.
 *
 * <p>Bulk arrays ({@code float[]}, {@code double[]}, {@code int[]}, {@code byte[]}) are written
 * into or read out of a confined {@link MappedByteBuffer} backed by a temporary file inside the
 * runtime's private session directory, while MessagePack frames carry only compact slice metadata
 * ({@code path}, {@code offset}, {@code length}, {@code dtype}, {@code shape}).</p>
 */
public final class SharedMemoryArena implements AutoCloseable {

    /** Default arena capacity (16 MiB). */
    public static final int DEFAULT_CAPACITY_BYTES = 16 * 1024 * 1024;

    /** Maximum arena capacity (256 MiB). */
    public static final int MAX_CAPACITY_BYTES = 256 * 1024 * 1024;

    /** Threshold in bytes above which primitive arrays use shared memory instead of inline frames. */
    public static final int INLINE_ARRAY_THRESHOLD_BYTES = 4096;

    /** Default age threshold before orphaned arena files are swept from disk. */
    public static final Duration DEFAULT_STALE_AGE = Duration.ofHours(1);

    private static final int MIN_CAPACITY_BYTES = 1024;
    private static final String ARENA_FILE_PREFIX = "turboism-shm-";
    private static final String ARENA_FILE_SUFFIX = ".bin";
    private static final String ARENA_FILE_GLOB = ARENA_FILE_PREFIX + "*" + ARENA_FILE_SUFFIX;
    private static final String UNSAFE_CLASS_NAME = "sun.misc.Unsafe";
    private static final String UNSAFE_INSTANCE_FIELD = "theUnsafe";
    private static final String INVOKE_CLEANER_METHOD = "invokeCleaner";
    private static final Set<Path> ACTIVE_ARENA_FILES = ConcurrentHashMap.newKeySet();
    private static final Set<Path> PENDING_DELETION_FILES = ConcurrentHashMap.newKeySet();
    private static final BufferCleaner BUFFER_CLEANER = resolveBufferCleaner();

    private final Path arenaFile;
    private final FileChannel channel;
    private final MappedByteBuffer buffer;
    private final int capacity;
    private int cursor;
    private long writeSequence;
    private boolean closed;

    private SharedMemoryArena(
            final Path arenaFile, final FileChannel channel, final MappedByteBuffer buffer, final int capacity) {
        this.arenaFile = arenaFile;
        this.channel = channel;
        this.buffer = buffer;
        this.capacity = capacity;
    }

    /**
     * Opens a new confined shared-memory arena inside {@code directory}.
     *
     * @param directory private session directory owned by the host runtime
     * @param capacityBytes arena capacity in bytes (1 KiB .. {@link #MAX_CAPACITY_BYTES})
     * @return opened shared-memory arena
     * @throws IOException if the backing file cannot be created or mapped safely
     */
    public static SharedMemoryArena open(final Path directory, final int capacityBytes) throws IOException {
        Objects.requireNonNull(directory, "directory");
        if (capacityBytes < MIN_CAPACITY_BYTES || capacityBytes > MAX_CAPACITY_BYTES) {
            throw new IllegalArgumentException("Arena capacity out of bounds: " + capacityBytes);
        }
        Files.createDirectories(directory);
        if (Files.isSymbolicLink(directory)) {
            throw new IOException("Shared-memory directory must not be a symbolic link: " + directory);
        }
        drainPendingDeletions();
        final Path file = directory
                .resolve(ARENA_FILE_PREFIX + UUID.randomUUID() + ARENA_FILE_SUFFIX)
                .toAbsolutePath()
                .normalize();
        final FileChannel channel = FileChannel.open(
                file, EnumSet.of(StandardOpenOption.CREATE_NEW, StandardOpenOption.READ, StandardOpenOption.WRITE));
        try {
            channel.write(ByteBuffer.wrap(new byte[] {0}), capacityBytes - 1L);
            final MappedByteBuffer mapped = channel.map(FileChannel.MapMode.READ_WRITE, 0L, capacityBytes);
            mapped.order(ByteOrder.LITTLE_ENDIAN);
            ACTIVE_ARENA_FILES.add(file);
            return new SharedMemoryArena(file, channel, mapped, capacityBytes);
        } catch (IOException | RuntimeException failure) {
            try {
                channel.close();
            } finally {
                deleteFileOrDefer(file);
            }
            throw failure;
        }
    }

    /**
     * Sweeps orphaned arena files older than {@link #DEFAULT_STALE_AGE} in {@code directory}.
     *
     * @param directory session directory to scan
     * @return number of stale arena files deleted
     */
    public static int sweepStaleFiles(final Path directory) {
        return sweepStaleFiles(directory, DEFAULT_STALE_AGE);
    }

    /**
     * Sweeps orphaned arena files older than {@code minAge} in {@code directory}.
     *
     * @param directory session directory to scan
     * @param minAge minimum file age before deletion
     * @return number of stale arena files deleted
     */
    public static int sweepStaleFiles(final Path directory, final Duration minAge) {
        Objects.requireNonNull(directory, "directory");
        Objects.requireNonNull(minAge, "minAge");
        int removed = drainPendingDeletions();
        if (!Files.isDirectory(directory, LinkOption.NOFOLLOW_LINKS)) {
            return removed;
        }
        final Instant cutoff = Instant.now().minus(minAge);
        try (DirectoryStream<Path> stream = Files.newDirectoryStream(directory, ARENA_FILE_GLOB)) {
            for (Path candidate : stream) {
                final Path normalized = candidate.toAbsolutePath().normalize();
                if (ACTIVE_ARENA_FILES.contains(normalized)
                        || !Files.isRegularFile(normalized, LinkOption.NOFOLLOW_LINKS)) {
                    continue;
                }
                try {
                    final Instant modified = Files.getLastModifiedTime(normalized, LinkOption.NOFOLLOW_LINKS)
                            .toInstant();
                    if (!modified.isAfter(cutoff) && Files.deleteIfExists(normalized)) {
                        PENDING_DELETION_FILES.remove(normalized);
                        removed++;
                    }
                } catch (IOException ignored) {
                    // File may still be mapped by another active host process on Windows
                }
            }
        } catch (IOException ignored) {
            // Directory sweep is best-effort
        }
        return removed;
    }

    /**
     * Returns the backing file path exposed to the companion Python worker on the same host.
     *
     * @return normalized absolute path of the arena backing file
     */
    public Path path() {
        return arenaFile;
    }

    /**
     * Returns the fixed capacity of this arena in bytes.
     *
     * @return capacity in bytes
     */
    public int capacity() {
        return capacity;
    }

    /** Resets the bump-pointer cursor between independent top-level invocations. */
    public synchronized void reset() {
        ensureOpen();
        cursor = 0;
    }

    /**
     * Returns the remaining free bytes available before the bump pointer reaches capacity.
     *
     * @return remaining free bytes
     */
    public synchronized int remainingBytes() {
        ensureOpen();
        return capacity - cursor;
    }

    /**
     * Returns the monotonic count of slices written to this arena.
     *
     * @return slice write sequence number
     */
    public synchronized long writeSequence() {
        return writeSequence;
    }

    /**
     * Resets the bump-pointer cursor when remaining free space falls below {@code minRemainingBytes}.
     *
     * @param minRemainingBytes minimum free-byte threshold
     * @return {@code true} when the cursor reset ran
     */
    public synchronized boolean resetIfBelowThreshold(final int minRemainingBytes) {
        if (closed) {
            return false;
        }
        if (capacity - cursor < minRemainingBytes) {
            cursor = 0;
            return true;
        }
        return false;
    }

    /**
     * Allocates and populates a 64-bit aligned slice for {@code bytes}.
     *
     * @param bytes raw bytes to place in shared memory
     * @param dtype NumPy little-endian dtype code (for example {@code "<f8"}, {@code "<i4"}, {@code "|u1"})
     * @param shape tensor dimensions
     * @return slice descriptor for wire serialization, or {@code null} if remaining space is insufficient
     */
    public synchronized Slice writeBytes(final byte[] bytes, final String dtype, final ListShape shape) {
        Objects.requireNonNull(bytes, "bytes");
        Objects.requireNonNull(dtype, "dtype");
        Objects.requireNonNull(shape, "shape");
        ensureOpen();
        final int aligned = (cursor + 7) & ~7;
        if (bytes.length > capacity - aligned) {
            return null;
        }
        final ByteBuffer view = buffer.duplicate().order(ByteOrder.LITTLE_ENDIAN);
        view.position(aligned);
        view.put(bytes);
        cursor = aligned + bytes.length;
        writeSequence++;
        return new Slice(arenaFile.toString(), aligned, bytes.length, dtype, shape.dimensions());
    }

    /**
     * Writes a {@code double[]} into shared memory in native little-endian layout ({@code <f8}).
     *
     * @param values array values
     * @return slice descriptor, or {@code null} if remaining space is insufficient
     */
    public synchronized Slice writeDoubles(final double[] values) {
        Objects.requireNonNull(values, "values");
        ensureOpen();
        final int byteLength = Math.multiplyExact(values.length, Double.BYTES);
        final int aligned = (cursor + 7) & ~7;
        if (byteLength > capacity - aligned) {
            return null;
        }
        final ByteBuffer view = buffer.duplicate().order(ByteOrder.LITTLE_ENDIAN);
        view.position(aligned);
        view.asDoubleBuffer().put(values);
        cursor = aligned + byteLength;
        writeSequence++;
        return new Slice(arenaFile.toString(), aligned, byteLength, "<f8", new int[] {values.length});
    }

    /**
     * Writes a {@code float[]} into shared memory in native little-endian layout ({@code <f4}).
     *
     * @param values array values
     * @return slice descriptor, or {@code null} if remaining space is insufficient
     */
    public synchronized Slice writeFloats(final float[] values) {
        Objects.requireNonNull(values, "values");
        ensureOpen();
        final int byteLength = Math.multiplyExact(values.length, Float.BYTES);
        final int aligned = (cursor + 7) & ~7;
        if (byteLength > capacity - aligned) {
            return null;
        }
        final ByteBuffer view = buffer.duplicate().order(ByteOrder.LITTLE_ENDIAN);
        view.position(aligned);
        view.asFloatBuffer().put(values);
        cursor = aligned + byteLength;
        writeSequence++;
        return new Slice(arenaFile.toString(), aligned, byteLength, "<f4", new int[] {values.length});
    }

    /**
     * Writes an {@code int[]} into shared memory in native little-endian layout ({@code <i4}).
     *
     * @param values array values
     * @return slice descriptor, or {@code null} if remaining space is insufficient
     */
    public synchronized Slice writeInts(final int[] values) {
        Objects.requireNonNull(values, "values");
        ensureOpen();
        final int byteLength = Math.multiplyExact(values.length, Integer.BYTES);
        final int aligned = (cursor + 7) & ~7;
        if (byteLength > capacity - aligned) {
            return null;
        }
        final ByteBuffer view = buffer.duplicate().order(ByteOrder.LITTLE_ENDIAN);
        view.position(aligned);
        view.asIntBuffer().put(values);
        cursor = aligned + byteLength;
        writeSequence++;
        return new Slice(arenaFile.toString(), aligned, byteLength, "<i4", new int[] {values.length});
    }

    /**
     * Reads raw bytes from an arena slice produced by this arena.
     *
     * @param offset byte offset inside this arena
     * @param length byte length
     * @return copied byte array
     */
    public synchronized byte[] readBytes(final int offset, final int length) {
        ensureOpen();
        checkBounds(offset, length);
        final byte[] out = new byte[length];
        final ByteBuffer view = buffer.duplicate().order(ByteOrder.LITTLE_ENDIAN);
        view.position(offset);
        view.get(out);
        return out;
    }

    /**
     * Reads a little-endian {@code double[]} from an arena slice.
     *
     * @param offset byte offset inside this arena
     * @param byteLength byte length (must be a multiple of 8)
     * @return decoded double array
     */
    public synchronized double[] readDoubles(final int offset, final int byteLength) {
        ensureOpen();
        checkBounds(offset, byteLength);
        if (byteLength % Double.BYTES != 0) {
            throw new IllegalArgumentException("Double buffer length must be a multiple of 8: " + byteLength);
        }
        final double[] out = new double[byteLength / Double.BYTES];
        final ByteBuffer view = buffer.duplicate().order(ByteOrder.LITTLE_ENDIAN);
        view.position(offset);
        view.asDoubleBuffer().get(out);
        return out;
    }

    /**
     * Reads a little-endian {@code float[]} from an arena slice.
     *
     * @param offset byte offset inside this arena
     * @param byteLength byte length (must be a multiple of 4)
     * @return decoded float array
     */
    public synchronized float[] readFloats(final int offset, final int byteLength) {
        ensureOpen();
        checkBounds(offset, byteLength);
        if (byteLength % Float.BYTES != 0) {
            throw new IllegalArgumentException("Float buffer length must be a multiple of 4: " + byteLength);
        }
        final float[] out = new float[byteLength / Float.BYTES];
        final ByteBuffer view = buffer.duplicate().order(ByteOrder.LITTLE_ENDIAN);
        view.position(offset);
        view.asFloatBuffer().get(out);
        return out;
    }

    /**
     * Reads a little-endian {@code int[]} from an arena slice.
     *
     * @param offset byte offset inside this arena
     * @param byteLength byte length (must be a multiple of 4)
     * @return decoded int array
     */
    public synchronized int[] readInts(final int offset, final int byteLength) {
        ensureOpen();
        checkBounds(offset, byteLength);
        if (byteLength % Integer.BYTES != 0) {
            throw new IllegalArgumentException("Int buffer length must be a multiple of 4: " + byteLength);
        }
        final int[] out = new int[byteLength / Integer.BYTES];
        final ByteBuffer view = buffer.duplicate().order(ByteOrder.LITTLE_ENDIAN);
        view.position(offset);
        view.asIntBuffer().get(out);
        return out;
    }

    private void checkBounds(final int offset, final int length) {
        if (offset < 0 || length < 0 || offset > capacity - length) {
            throw new IllegalArgumentException(
                    "Shared-memory slice out of bounds: offset=" + offset + ", length=" + length + ", cap=" + capacity);
        }
    }

    private void ensureOpen() {
        if (closed || !Files.exists(arenaFile, LinkOption.NOFOLLOW_LINKS)) {
            throw new IllegalStateException("Shared-memory arena is closed");
        }
    }

    @Override
    public synchronized void close() throws IOException {
        if (closed) {
            return;
        }
        closed = true;
        ACTIVE_ARENA_FILES.remove(arenaFile);
        try {
            unmapBufferQuietly(buffer);
            channel.close();
        } finally {
            deleteFileOrDefer(arenaFile);
            drainPendingDeletions();
        }
    }

    private static void deleteFileOrDefer(final Path file) {
        try {
            Files.deleteIfExists(file);
            PENDING_DELETION_FILES.remove(file);
        } catch (IOException deferred) {
            // Windows retains a delete lock until all OS file mappings release
            if (PENDING_DELETION_FILES.add(file)) {
                file.toFile().deleteOnExit();
            }
        }
    }

    private static int drainPendingDeletions() {
        int removed = 0;
        for (Path pending : Set.copyOf(PENDING_DELETION_FILES)) {
            if (ACTIVE_ARENA_FILES.contains(pending)) {
                PENDING_DELETION_FILES.remove(pending);
                continue;
            }
            try {
                if (Files.deleteIfExists(pending)) {
                    removed++;
                }
                PENDING_DELETION_FILES.remove(pending);
            } catch (IOException stillLocked) {
                // Retry on the next arena open, close, or sweep
            }
        }
        return removed;
    }

    private static void unmapBufferQuietly(final MappedByteBuffer mapped) {
        if (mapped == null || BUFFER_CLEANER == null) {
            return;
        }
        try {
            BUFFER_CLEANER.clean(mapped);
        } catch (Throwable failure) {
            FatalErrors.rethrowIfFatal(failure);
            // Fall back to JVM Cleaner and deferred deletion
        }
    }

    private static BufferCleaner resolveBufferCleaner() {
        try {
            final Class<?> unsafeClass =
                    HostClassCache.load(SharedMemoryArena.class.getClassLoader(), UNSAFE_CLASS_NAME, true);
            final Field instanceField = HostHandleBinder.declaredField(unsafeClass, UNSAFE_INSTANCE_FIELD);
            final Object unsafe = instanceField.get(null);
            final Method invokeCleaner =
                    HostHandleBinder.publicMethod(unsafeClass, INVOKE_CLEANER_METHOD, ByteBuffer.class);
            return target -> HostHandleBinder.invokeMethod(invokeCleaner, unsafe, target);
        } catch (Throwable unavailable) {
            FatalErrors.rethrowIfFatal(unavailable);
            return null;
        }
    }

    @FunctionalInterface
    private interface BufferCleaner {
        void clean(ByteBuffer buffer) throws Throwable;
    }

    /** Compact shape wrapper for 1D and 2D numerical arrays. */
    public record ListShape(int[] dimensions) {
        /**
         * Creates a validated tensor shape.
         *
         * @param dimensions non-negative dimension sizes
         */
        public ListShape {
            Objects.requireNonNull(dimensions, "dimensions");
            dimensions = dimensions.clone();
        }
    }

    /**
     * Wire metadata describing one zero-copy region inside the shared-memory arena.
     *
     * @param path backing file path
     * @param offset byte offset from start of arena
     * @param length byte length of region
     * @param dtype NumPy dtype code
     * @param shape dimension sizes
     */
    public record Slice(String path, int offset, int length, String dtype, int[] shape) {
        /**
         * Creates an immutable slice descriptor.
         *
         * @param path backing file path
         * @param offset byte offset
         * @param length byte length
         * @param dtype NumPy dtype string
         * @param shape dimension sizes
         */
        public Slice {
            Objects.requireNonNull(path, "path");
            Objects.requireNonNull(dtype, "dtype");
            Objects.requireNonNull(shape, "shape");
            shape = shape.clone();
        }
    }
}
