package dev.turboism.plugin.physicsgifrecorder.encoder;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.Test;

class OrderedParallelFramePipelineTest {

    @Test
    void deliversResultsInStrictAscendingOrderAndRespectsBoundedWindow() throws Exception {
        final int totalFrames = 24;
        final int windowSize = 4;
        final List<Path> paths = new ArrayList<>(totalFrames);
        for (int index = 0; index < totalFrames; index++) {
            paths.add(Path.of("frame_" + index + ".png"));
        }

        final AtomicInteger activeWorkers = new AtomicInteger();
        final AtomicInteger peakActive = new AtomicInteger();
        final List<Integer> consumedOrder = new ArrayList<>(totalFrames);

        OrderedParallelFramePipeline.processInOrder(
                paths,
                (index, path) -> {
                    final int now = activeWorkers.incrementAndGet();
                    peakActive.accumulateAndGet(now, Math::max);
                    try {
                        // Reverse delay on even indices to force out-of-order worker completion.
                        if (index % 2 == 0) {
                            Thread.yield();
                        }
                        return "frame:" + index + ":" + path.getFileName();
                    } finally {
                        activeWorkers.decrementAndGet();
                    }
                },
                (index, value) -> {
                    assertEquals("frame:" + index + ":frame_" + index + ".png", value);
                    consumedOrder.add(index);
                },
                4,
                windowSize);

        assertEquals(totalFrames, consumedOrder.size());
        for (int index = 0; index < totalFrames; index++) {
            assertEquals(index, consumedOrder.get(index));
        }
        assertTrue(peakActive.get() <= windowSize, "active workers must stay within bounded window");
        assertNoLiveExportWorkers();
    }

    @Test
    void propagatesIoExceptionAndShutsDownWorkersCleanly() {
        final List<Path> paths = List.of(Path.of("f0.png"), Path.of("f1.png"), Path.of("f2.png"), Path.of("f3.png"));
        final IOException thrown = assertThrows(
                IOException.class,
                () -> OrderedParallelFramePipeline.processInOrder(
                        paths,
                        (index, path) -> {
                            if (index == 1) {
                                throw new IOException("corrupt frame 1");
                            }
                            return index;
                        },
                        (index, value) -> {},
                        4,
                        4));
        assertTrue(thrown.getMessage().contains("corrupt frame 1"));
        assertNoLiveExportWorkers();
    }

    @Test
    void interruptsWorkersImmediatelyWhenCallerIsInterrupted() throws Exception {
        final List<Path> paths = List.of(Path.of("f0.png"), Path.of("f1.png"), Path.of("f2.png"), Path.of("f3.png"));
        final CountDownLatch workerStarted = new CountDownLatch(1);
        final CountDownLatch blockForever = new CountDownLatch(1);

        final Thread runner = new Thread(() -> {
            try {
                OrderedParallelFramePipeline.processInOrder(
                        paths,
                        (index, path) -> {
                            workerStarted.countDown();
                            try {
                                blockForever.await();
                            } catch (InterruptedException interrupted) {
                                Thread.currentThread().interrupt();
                            }
                            return index;
                        },
                        (index, value) -> {},
                        2,
                        2);
            } catch (InterruptedException expected) {
                Thread.currentThread().interrupt();
            } catch (IOException unexpected) {
                throw new RuntimeException(unexpected);
            }
        });
        runner.start();
        assertTrue(workerStarted.await(5, TimeUnit.SECONDS), "export worker must start");
        runner.interrupt();
        runner.join(5_000L);
        assertFalse(runner.isAlive(), "interrupted export pipeline must exit promptly");
        assertNoLiveExportWorkers();
    }

    private static void assertNoLiveExportWorkers() {
        final boolean anyAlive = Thread.getAllStackTraces().keySet().stream()
                .anyMatch(thread -> thread.getName().startsWith("turboism-physics-export-worker-") && thread.isAlive());
        assertFalse(anyAlive, "export worker threads must terminate after completion or abort");
    }
}
