package dev.turboism.adapter.cubism.optimization.lineupload;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

import java.lang.management.ManagementFactory;
import java.net.URL;
import java.net.URLClassLoader;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Predicate;
import java.util.function.Supplier;
import javax.tools.ToolProvider;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * Hot-path behavior of {@link LineRendererUploadSplitBridge} against a loader-isolated host
 * stand-in.
 *
 * <p>The stand-in mirrors the reviewed member shapes: one float buffer wrapper, one int buffer
 * wrapper, the shared dirty marker and renderer getters that hand back the very arrays a host
 * mutates in place. Every assertion is about which of the three buffers the consult dirties,
 * because that is the whole observable effect of the woven entry.</p>
 */
class LineRendererUploadSplitBridgeTest {

    /** One past the bridge's 65,536 element compare budget; over budget means "always upload". */
    private static final int OVER_BUDGET = 65_537;

    private static final String MARKS = "marks";

    @TempDir
    Path directory;

    /**
     * Compiles and loads the host stand-in, installs the bridge and exposes the published slots.
     *
     * <p>The generated class names come from the reviewed target table, so the stand-in is built
     * from the same constants the bridge resolves its handles with.</p>
     */
    private final class Host implements AutoCloseable {

        final URLClassLoader loader;
        final LineRendererUploadSplitBridge bridge;
        final Object renderer;
        final Predicate<Object> predicate;
        final Supplier<Map<String, Long>> statistics;

        Host() throws Exception {
            final String base = LineRendererUploadSplitTarget.BUFFER_BASE_OWNER;
            final String floats = LineRendererUploadSplitTarget.FLOAT_BUFFER_OWNER;
            final String ints = LineRendererUploadSplitTarget.INT_BUFFER_OWNER;
            final String owner = LineRendererUploadSplitTarget.OWNER;

            final Map<String, String> sources = new LinkedHashMap<>();
            sources.put(
                    base + ".java",
                    """
                    package %s;
                    public class %s {
                        public int %s;
                        public void %s() {
                            %s++;
                        }
                    }
                    """
                            .formatted(
                                    packageOf(base),
                                    simpleOf(base),
                                    MARKS,
                                    LineRendererUploadSplitTarget.DIRTY_METHOD,
                                    MARKS));
            sources.put(floats + ".java", wrapperSource(floats, base));
            sources.put(ints + ".java", wrapperSource(ints, base));
            sources.put(
                    owner + ".java",
                    """
                    package %s;
                    public final class %s {
                        public float[] colors = new float[0];
                        public int[] indices = new int[0];
                        private final %s positions = new %s();
                        private final %s colorBuffer = new %s();
                        private final %s indexBuffer = new %s();
                        public %s getPositionsBuffer() {
                            return positions;
                        }
                        public %s getColorsBuffer() {
                            return colorBuffer;
                        }
                        public %s getIndicesBuffer() {
                            return indexBuffer;
                        }
                        public float[] getColors() {
                            return colors;
                        }
                        public int[] getIndices() {
                            return indices;
                        }
                    }
                    """
                            .formatted(
                                    packageOf(owner),
                                    simpleOf(owner),
                                    binaryOf(floats),
                                    binaryOf(floats),
                                    binaryOf(floats),
                                    binaryOf(floats),
                                    binaryOf(ints),
                                    binaryOf(ints),
                                    binaryOf(floats),
                                    binaryOf(floats),
                                    binaryOf(ints)));

            final List<String> arguments = new ArrayList<>();
            arguments.add("-d");
            arguments.add(directory.toString());
            for (final Map.Entry<String, String> source : sources.entrySet()) {
                final Path path = directory.resolve(source.getKey());
                Files.createDirectories(path.getParent());
                Files.writeString(path, source.getValue());
                arguments.add(path.toString());
            }
            assertEquals(
                    0, ToolProvider.getSystemJavaCompiler().run(null, null, null, arguments.toArray(String[]::new)));
            loader = new URLClassLoader(new URL[] {directory.toUri().toURL()}, null);
            renderer = newRenderer();
            bridge = new LineRendererUploadSplitBridge(loader);
            bridge.install();
            predicate = predicateFromSlots();
            statistics = statisticsFromSlots();
        }

        Object newRenderer() throws Exception {
            return loader.loadClass(binaryOf(LineRendererUploadSplitTarget.OWNER))
                    .getConstructor()
                    .newInstance();
        }

        void colors(final float[] value) throws Exception {
            colors(renderer, value);
        }

        void colors(final Object instance, final float[] value) throws Exception {
            instance.getClass().getField("colors").set(instance, value);
        }

        void indices(final int[] value) throws Exception {
            indices(renderer, value);
        }

        void indices(final Object instance, final int[] value) throws Exception {
            instance.getClass().getField("indices").set(instance, value);
        }

        float[] colors() throws Exception {
            return (float[]) renderer.getClass().getField("colors").get(renderer);
        }

        boolean consult() {
            return predicate.test(renderer);
        }

        boolean consult(final Object instance) {
            return predicate.test(instance);
        }

        int marks(final String getter) throws Exception {
            return marks(renderer, getter);
        }

        int marks(final Object instance, final String getter) throws Exception {
            final Object wrapper = instance.getClass().getMethod(getter).invoke(instance);
            return wrapper.getClass().getField(MARKS).getInt(wrapper);
        }

        Map<String, Long> snapshot() {
            return statistics.get();
        }

        @Override
        public void close() throws Exception {
            bridge.close();
            loader.close();
        }
    }

    @Test
    void marksOnlyTheBuffersWhoseContentChanged() throws Exception {
        try (var host = new Host()) {
            host.colors(new float[] {1f, 2f, 3f});
            host.indices(new int[] {0, 1, 2});

            assertTrue(host.consult(), "the first consult establishes both baselines");
            assertEquals(1, host.marks("getPositionsBuffer"), "positions are always dirtied");
            assertEquals(1, host.marks("getColorsBuffer"));
            assertEquals(1, host.marks("getIndicesBuffer"));

            assertTrue(host.consult());
            assertEquals(2, host.marks("getPositionsBuffer"));
            assertEquals(1, host.marks("getColorsBuffer"), "unchanged colors are not uploaded again");
            assertEquals(1, host.marks("getIndicesBuffer"));

            host.colors()[0] = 9f;
            assertTrue(host.consult(), "an in-place edit of the same array still dirties colors");
            assertEquals(2, host.marks("getColorsBuffer"));
            assertEquals(1, host.marks("getIndicesBuffer"), "an untouched indices array stays clean");

            assertTrue(host.consult());
            assertEquals(2, host.marks("getColorsBuffer"));

            final Map<String, Long> stats = host.snapshot();
            assertEquals(13, stats.size(), "the documented statistics key set stays intact");
            assertEquals(4L, stats.get("calls"));
            assertEquals(2L, stats.get("colorMarks"));
            assertEquals(1L, stats.get("indexMarks"));
            assertEquals(2L, stats.get("colorSkips"));
            assertEquals(3L, stats.get("indexSkips"));
            assertEquals(6L, stats.get("colorElements"));
            assertEquals(3L, stats.get("indexElements"));
            assertEquals(1L, stats.get("colorEntries"));
            assertEquals(1L, stats.get("indexEntries"));
            assertEquals(0L, stats.get("oversize"));
            assertEquals(0L, stats.get("failures"));
            assertEquals(0L, stats.get("clears"));
            assertEquals(1L, stats.get("active"));
        }
    }

    @Test
    void sameLengthContentChangesReuseTheCachedArrayInsteadOfCloningIt() throws Exception {
        final com.sun.management.ThreadMXBean threadMx =
                (com.sun.management.ThreadMXBean) ManagementFactory.getThreadMXBean();
        assumeTrue(
                threadMx != null && threadMx.isThreadAllocatedMemorySupported(),
                "ThreadMXBean allocation tracking unavailable");
        threadMx.setThreadAllocatedMemoryEnabled(true);
        try (var host = new Host()) {
            final float[] colors = new float[4_096];
            final int[] indices = new int[8_192];
            host.colors(colors);
            host.indices(indices);
            assertTrue(host.consult());

            for (int warmup = 0; warmup < 2_000; warmup++) {
                colors[0] = warmup;
                if (!host.consult()) throw new AssertionError("expected a split consult");
            }
            final int marksBefore = host.marks("getColorsBuffer");

            long minDelta = Long.MAX_VALUE;
            final long threadId = Thread.currentThread().getId();
            for (int pass = 0; pass < 3; pass++) {
                final long before = threadMx.getThreadAllocatedBytes(threadId);
                for (int iteration = 0; iteration < 500; iteration++) {
                    colors[0] = iteration + 1f;
                    if (!host.consult()) throw new AssertionError("expected a split consult");
                }
                minDelta = Math.min(minDelta, threadMx.getThreadAllocatedBytes(threadId) - before);
            }

            assertEquals(
                    0L,
                    minDelta,
                    "a same-length content change must overwrite the cached array; cloning it would allocate"
                            + " at least 16 KiB per consult");
            assertEquals(
                    marksBefore + 1_500, host.marks("getColorsBuffer"), "every content change is still uploaded");
            assertEquals(1, host.marks("getIndicesBuffer"), "a colors-only change never dirties indices");
        }
    }

    @Test
    void lengthChangeAndEmptyAttributeRebaseline() throws Exception {
        try (var host = new Host()) {
            host.colors(new float[] {1f, 2f});
            host.indices(new int[] {5});
            assertTrue(host.consult());
            assertEquals(1, host.marks("getColorsBuffer"));

            host.colors(new float[] {1f, 2f, 3f, 4f});
            assertTrue(host.consult());
            assertEquals(2, host.marks("getColorsBuffer"), "a length change cannot reuse the cached array");

            host.colors(new float[] {1f, 2f, 3f, 4f});
            assertTrue(host.consult());
            assertEquals(2, host.marks("getColorsBuffer"), "the new length becomes the compared baseline");

            host.colors(new float[0]);
            assertTrue(host.consult());
            assertEquals(3, host.marks("getColorsBuffer"), "an emptied attribute is uploaded once");
            assertTrue(host.consult());
            assertEquals(3, host.marks("getColorsBuffer"), "the empty baseline then elides");

            final Object fresh = host.newRenderer();
            assertTrue(host.consult(fresh));
            assertEquals(0, host.marks(fresh, "getColorsBuffer"), "empty attribute data is never uploaded");
            assertEquals(0, host.marks(fresh, "getIndicesBuffer"), "empty indices are never uploaded");
            assertEquals(1, host.marks(fresh, "getPositionsBuffer"));
        }
    }

    @Test
    void overBudgetArraysFallBackToAFullMarkAndRebaselineWhenTheyShrink() throws Exception {
        try (var host = new Host()) {
            host.colors(new float[OVER_BUDGET]);
            host.indices(new int[] {1, 2, 3});
            assertTrue(host.consult());
            assertEquals(1, host.marks("getColorsBuffer"));
            assertEquals(1, host.marks("getIndicesBuffer"));
            assertEquals(1L, host.snapshot().get("oversize"));

            assertTrue(host.consult());
            assertEquals(2, host.marks("getColorsBuffer"), "an over-budget array keeps no baseline to skip on");
            assertEquals(1, host.marks("getIndicesBuffer"), "indices keep their own baseline");
            assertEquals(2L, host.snapshot().get("oversize"));

            host.colors(new float[] {1f, 2f});
            assertTrue(host.consult());
            assertEquals(3, host.marks("getColorsBuffer"), "shrinking under the budget must upload, never skip");
            assertTrue(host.consult());
            assertEquals(3, host.marks("getColorsBuffer"));
        }
    }

    @Test
    void overBudgetColorsAndIndicesRetainNoBaselineEntry() throws Exception {
        try (var host = new Host()) {
            host.colors(new float[OVER_BUDGET]);
            host.indices(new int[OVER_BUDGET]);
            assertTrue(host.consult());
            assertEquals(2L, host.snapshot().get("oversize"));
            assertEquals(0L, host.snapshot().get("colorEntries"), "neither buffer may keep a snapshot");
            assertEquals(0L, host.snapshot().get("indexEntries"));

            assertTrue(host.consult());
            assertEquals(2, host.marks("getColorsBuffer"));
            assertEquals(2, host.marks("getIndicesBuffer"));
        }
    }

    @Test
    void threadChangeDropsBaselinesAndRefusesTheFirstConsult() throws Exception {
        try (var host = new Host()) {
            host.colors(new float[] {1f, 2f});
            host.indices(new int[] {7});
            assertTrue(host.consult());
            assertEquals(1, host.marks("getColorsBuffer"));
            assertEquals(1L, host.snapshot().get("colorEntries"));

            final AtomicReference<Throwable> failure = new AtomicReference<>();
            final Thread worker = new Thread(() -> {
                try {
                    assertFalse(host.consult(), "the first consult on another thread runs the native path");
                    assertEquals(1, host.marks("getColorsBuffer"), "a refused consult notices nothing new");
                    assertTrue(host.consult(), "the new thread re-baselines and elides again");
                    assertEquals(2, host.marks("getColorsBuffer"), "marks land on the new thread's baseline");
                } catch (Throwable problem) {
                    failure.compareAndSet(null, problem);
                }
            });
            worker.start();
            worker.join(30_000L);
            assertNull(failure.get());

            final Map<String, Long> stats = host.snapshot();
            assertEquals(1L, stats.get("clears"), "a thread change drops every baseline");
            assertEquals(1L, stats.get("colorEntries"), "the new thread's own baseline is the only entry");
        }
    }

    @Test
    void concurrentSnapshotsDuringConsultsAndCloseStayConsistent() throws Exception {
        try (var host = new Host()) {
            host.colors(new float[] {1f, 2f});
            assertTrue(host.consult());

            final AtomicReference<Throwable> failure = new AtomicReference<>();
            final AtomicBoolean rendering = new AtomicBoolean(true);
            final CountDownLatch started = new CountDownLatch(1);
            final Thread render = new Thread(() -> {
                try {
                    started.await();
                    for (int iteration = 0; iteration < 5_000; iteration++) {
                        host.consult();
                    }
                } catch (Throwable problem) {
                    failure.compareAndSet(null, problem);
                }
            });
            final Thread stats = new Thread(() -> {
                try {
                    started.await();
                    while (rendering.get()) {
                        assertNotNull(host.snapshot());
                    }
                } catch (Throwable problem) {
                    failure.compareAndSet(null, problem);
                }
            });
            render.start();
            stats.start();
            started.countDown();
            render.join(60_000L);
            assertNull(failure.get());
            host.bridge.close();
            rendering.set(false);
            stats.join(60_000L);

            assertNull(failure.get());
            assertFalse(host.consult(), "a closed bridge always answers the native path");
            assertEquals(0L, host.snapshot().get("active"));
            assertEquals(0L, host.snapshot().get("colorEntries"));
        }
    }

    @Test
    void snapshotTableStaysBoundedAndTheOverflowInvalidatesEveryBaseline() throws Exception {
        try (var host = new Host()) {
            final Object first = host.newRenderer();
            host.colors(first, new float[] {1f});
            host.indices(first, new int[] {1});
            assertTrue(host.consult(first));
            assertEquals(1, host.marks(first, "getColorsBuffer"));

            final List<Object> live = new ArrayList<>();
            boolean cleared = false;
            for (int created = 0; created < 40_000 && !cleared; created++) {
                final Object instance = host.newRenderer();
                live.add(instance);
                assertTrue(host.consult(instance));
                cleared = host.snapshot().get("clears") > 0L;
            }

            assertTrue(cleared, "the snapshot table must stay bounded");
            assertEquals(0L, host.snapshot().get("colorEntries"), "an overflow drops every baseline");

            assertTrue(host.consult(first));
            assertEquals(2, host.marks(first, "getColorsBuffer"), "a dropped baseline re-uploads instead of skipping");
            assertTrue(host.consult(first));
            assertEquals(2, host.marks(first, "getColorsBuffer"));
            assertEquals(1L, host.snapshot().get("colorEntries"));
        }
    }

    private static String wrapperSource(final String owner, final String base) {
        return """
               package %s;
               public final class %s extends %s {}
               """
                .formatted(packageOf(owner), simpleOf(owner), binaryOf(base));
    }

    private static String packageOf(final String internalName) {
        return internalName.substring(0, internalName.lastIndexOf('/')).replace('/', '.');
    }

    private static String simpleOf(final String internalName) {
        return internalName.substring(internalName.lastIndexOf('/') + 1);
    }

    private static String binaryOf(final String internalName) {
        return internalName.replace('/', '.');
    }

    @SuppressWarnings("unchecked")
    private static Predicate<Object> predicateFromSlots() {
        final Object slot = System.getProperties().get(LineRendererUploadSplitBridge.PREDICATE_PROPERTY);
        assertNotNull(slot, "install() must publish the predicate slot");
        return (Predicate<Object>) slot;
    }

    @SuppressWarnings("unchecked")
    private static Supplier<Map<String, Long>> statisticsFromSlots() {
        final Object slot = System.getProperties().get(LineRendererUploadSplitBridge.STATS_PROPERTY);
        assertNotNull(slot, "install() must publish the statistics slot");
        return (Supplier<Map<String, Long>>) slot;
    }
}
