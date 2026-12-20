package dev.turboism.script.shm;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

final class SharedMemoryArenaTest {

    @TempDir
    Path tempDir;

    @Test
    void writesAndReadsAlignedPrimitiveArraysAndDeletesBackingFileOnClose() throws Exception {
        final Path backingPath;
        try (SharedMemoryArena arena = SharedMemoryArena.open(tempDir.resolve("shm"), 64 * 1024)) {
            backingPath = arena.path();
            assertTrue(Files.isRegularFile(backingPath));

            final byte[] raw = new byte[] {10, 20, 30};
            final SharedMemoryArena.Slice rawSlice =
                    arena.writeBytes(raw, "|u1", new SharedMemoryArena.ListShape(new int[] {3}));
            assertNotNull(rawSlice);
            assertEquals(0, rawSlice.offset());
            assertArrayEquals(raw, arena.readBytes(rawSlice.offset(), rawSlice.length()));

            final float[] floats = new float[] {-1.5f, 0.0f, 2.25f, 100.5f};
            final SharedMemoryArena.Slice floatSlice = arena.writeFloats(floats);
            assertNotNull(floatSlice);
            assertEquals(8, floatSlice.offset(), "Next allocation must align to 8-byte boundary");
            assertEquals("<f4", floatSlice.dtype());
            assertArrayEquals(floats, arena.readFloats(floatSlice.offset(), floatSlice.length()), 1e-6f);

            final double[] doubles = new double[] {Math.PI, -Math.E, 42.125d};
            final SharedMemoryArena.Slice doubleSlice = arena.writeDoubles(doubles);
            assertNotNull(doubleSlice);
            assertEquals("<f8", doubleSlice.dtype());
            assertArrayEquals(doubles, arena.readDoubles(doubleSlice.offset(), doubleSlice.length()), 1e-12d);

            final int[] ints = new int[] {-99, 0, 7, 1024};
            final SharedMemoryArena.Slice intSlice = arena.writeInts(ints);
            assertNotNull(intSlice);
            assertEquals("<i4", intSlice.dtype());
            assertArrayEquals(ints, arena.readInts(intSlice.offset(), intSlice.length()));

            arena.reset();
            final SharedMemoryArena.Slice afterReset = arena.writeInts(new int[] {1, 2});
            assertNotNull(afterReset);
            assertEquals(0, afterReset.offset());
        }
        assertFalse(Files.exists(backingPath), "Closing SharedMemoryArena must unlink its backing file");
    }

    @Test
    void enforcesCapacityAndSliceBoundsFailClosed() throws Exception {
        assertThrows(IllegalArgumentException.class, () -> SharedMemoryArena.open(tempDir, 512));
        try (SharedMemoryArena arena = SharedMemoryArena.open(tempDir, 1024)) {
            assertNull(arena.writeDoubles(new double[200]));
            assertThrows(IllegalArgumentException.class, () -> arena.readBytes(-1, 8));
            assertThrows(IllegalArgumentException.class, () -> arena.readBytes(1000, 64));
            assertThrows(IllegalArgumentException.class, () -> arena.readDoubles(0, 7));
            assertThrows(IllegalArgumentException.class, () -> arena.readFloats(0, 5));
        }
    }

    @Test
    void resetsWhenBelowThresholdAndSweepsStaleArenaFilesWithoutTouchingLiveArenas() throws Exception {
        final Path dir = tempDir.resolve("shm-sweep");
        Files.createDirectories(dir);
        final Path stale = Files.write(dir.resolve("turboism-shm-stale-orphan.bin"), new byte[] {1, 2, 3});
        try (SharedMemoryArena live = SharedMemoryArena.open(dir, 4096)) {
            assertFalse(live.resetIfBelowThreshold(1024));
            assertNotNull(live.writeBytes(new byte[3500], "|u1", new SharedMemoryArena.ListShape(new int[] {3500})));
            assertTrue(live.resetIfBelowThreshold(1024));
            assertEquals(4096, live.remainingBytes());

            final int swept = SharedMemoryArena.sweepStaleFiles(dir, Duration.ZERO);
            assertEquals(1, swept);
            assertFalse(Files.exists(stale));
            assertTrue(Files.exists(live.path()));
        }
    }
}
