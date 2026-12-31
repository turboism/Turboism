package dev.turboism.adapter.cubism.optimization.atlas.image;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.awt.Graphics2D;
import java.awt.geom.AffineTransform;
import java.awt.image.BufferedImage;
import java.awt.image.DataBufferInt;
import java.util.List;
import java.util.concurrent.AbstractExecutorService;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import jp.noids.util.UtCache;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

/**
 * Verifies {@link AtlasTileBboxDelegate}'s bounded mask worker pool, sequential fallback on
 * saturation, and cleanup/release-order guarantees on worker failure.
 */
final class AtlasTileBboxDelegateTest {

    @AfterEach
    void resetOverrides() {
        AtlasTileBboxDelegate.setMaskWorkerPoolForTesting(null);
        UtCache.setReleaseObserver(null);
    }

    @Test
    void parallelMaskResampleUsesBoundedDaemonPoolAndMatchesSequentialFallback() {
        final BufferedImage src = sampleTile(320, 320);
        final BufferedImage parallelDst = new BufferedImage(384, 384, BufferedImage.TYPE_INT_ARGB);
        final BufferedImage fallbackDst = new BufferedImage(384, 384, BufferedImage.TYPE_INT_ARGB);

        final AtomicReference<String> workerThreadName = new AtomicReference<>();
        final AtomicBoolean workerDaemon = new AtomicBoolean();
        final ExecutorService defaultPool = AtlasTileBboxDelegate.maskWorkerPool();
        final ExecutorService observingPool = new AbstractExecutorService() {
            @Override
            public void execute(final Runnable command) {
                defaultPool.execute(() -> {
                    workerThreadName.set(Thread.currentThread().getName());
                    workerDaemon.set(Thread.currentThread().isDaemon());
                    command.run();
                });
            }

            @Override
            public void shutdown() {}

            @Override
            public List<Runnable> shutdownNow() {
                return List.of();
            }

            @Override
            public boolean isShutdown() {
                return false;
            }

            @Override
            public boolean isTerminated() {
                return false;
            }

            @Override
            public boolean awaitTermination(final long timeout, final TimeUnit unit) {
                return true;
            }
        };

        AtlasTileBboxDelegate.setMaskWorkerPoolForTesting(observingPool);
        final Graphics2D gParallel = parallelDst.createGraphics();
        try {
            gParallel.setTransform(AffineTransform.getScaleInstance(1.05, 1.05));
            AtlasTileBboxDelegate.draw(com.live2d.util.f.g.class, parallelDst, gParallel, src, 8, 8);
        } finally {
            gParallel.dispose();
        }

        assertTrue(
                workerThreadName.get() != null && workerThreadName.get().contains("turboism-atlas-tile-mask"),
                "mask task must execute on the named bounded atlas-tile-mask pool, got: " + workerThreadName.get());
        assertTrue(workerDaemon.get(), "mask worker threads must be daemon threads");

        final AtomicInteger rejections = new AtomicInteger();
        final ExecutorService rejectingPool = new AbstractExecutorService() {
            @Override
            public void execute(final Runnable command) {
                rejections.incrementAndGet();
                throw new RejectedExecutionException("saturated");
            }

            @Override
            public void shutdown() {}

            @Override
            public List<Runnable> shutdownNow() {
                return List.of();
            }

            @Override
            public boolean isShutdown() {
                return false;
            }

            @Override
            public boolean isTerminated() {
                return false;
            }

            @Override
            public boolean awaitTermination(final long timeout, final TimeUnit unit) {
                return true;
            }
        };

        AtlasTileBboxDelegate.setMaskWorkerPoolForTesting(rejectingPool);
        final Graphics2D gFallback = fallbackDst.createGraphics();
        try {
            gFallback.setTransform(AffineTransform.getScaleInstance(1.05, 1.05));
            AtlasTileBboxDelegate.draw(com.live2d.util.f.g.class, fallbackDst, gFallback, src, 8, 8);
        } finally {
            gFallback.dispose();
        }

        assertEquals(1, rejections.get(), "saturated pool must trigger RejectedExecutionException fallback");
        assertArrayEquals(
                ((DataBufferInt) parallelDst.getRaster().getDataBuffer()).getData(),
                ((DataBufferInt) fallbackDst.getRaster().getDataBuffer()).getData(),
                "sequential fallback must produce pixel-identical output to parallel mask resampling");
    }

    @Test
    void workerFailurePropagatesAndReleasesAllFourScratchBuffersInHostOrder() {
        final BufferedImage src = sampleTile(320, 320);
        final BufferedImage dst = new BufferedImage(384, 384, BufferedImage.TYPE_INT_ARGB);
        final IllegalStateException boom = new IllegalStateException("mask worker failed");
        final List<BufferedImage> released = new CopyOnWriteArrayList<>();
        UtCache.setReleaseObserver(obj -> {
            if (obj instanceof BufferedImage bi) {
                released.add(bi);
            }
        });

        final ExecutorService recordingFailingPool = new AbstractExecutorService() {
            @Override
            public void execute(final Runnable command) {
                throw new AssertionError("unreachable");
            }

            @Override
            public java.util.concurrent.Future<?> submit(final Runnable task) {
                return java.util.concurrent.CompletableFuture.failedFuture(boom);
            }

            @Override
            public void shutdown() {}

            @Override
            public List<Runnable> shutdownNow() {
                return List.of();
            }

            @Override
            public boolean isShutdown() {
                return false;
            }

            @Override
            public boolean isTerminated() {
                return false;
            }

            @Override
            public boolean awaitTermination(final long timeout, final TimeUnit unit) {
                return true;
            }
        };

        AtlasTileBboxDelegate.setMaskWorkerPoolForTesting(recordingFailingPool);
        final Graphics2D g = dst.createGraphics();
        try {
            g.setTransform(AffineTransform.getScaleInstance(1.05, 1.05));
            final IllegalStateException thrown = assertThrows(
                    IllegalStateException.class,
                    () -> AtlasTileBboxDelegate.draw(com.live2d.util.f.g.class, dst, g, src, 8, 8));
            assertSame(boom, thrown);
        } finally {
            g.dispose();
        }

        // Release order must match host order: s7 (ARGB), s8 (BYTE_GRAY), s9 (ARGB), s10 (BYTE_GRAY).
        assertEquals(4, released.size(), "all four UtCache scratch buffers must be released on failure");
        assertEquals(BufferedImage.TYPE_INT_ARGB, released.get(0).getType(), "s7 released first");
        assertEquals(BufferedImage.TYPE_BYTE_GRAY, released.get(1).getType(), "s8 released second");
        assertEquals(BufferedImage.TYPE_INT_ARGB, released.get(2).getType(), "s9 released third");
        assertEquals(BufferedImage.TYPE_BYTE_GRAY, released.get(3).getType(), "s10 released fourth");
    }

    private static BufferedImage sampleTile(final int width, final int height) {
        final BufferedImage img = new BufferedImage(width, height, BufferedImage.TYPE_INT_ARGB);
        final int[] pixels = ((DataBufferInt) img.getRaster().getDataBuffer()).getData();
        for (int y = 0; y < height; y++) {
            for (int x = 0; x < width; x++) {
                final int alpha = ((x + y) & 1) == 0 ? 220 : 140;
                final int r = (x * 255) / width;
                final int g = (y * 255) / height;
                final int b = ((x ^ y) & 0xFF);
                pixels[y * width + x] = (alpha << 24) | (r << 16) | (g << 8) | b;
            }
        }
        return img;
    }
}
