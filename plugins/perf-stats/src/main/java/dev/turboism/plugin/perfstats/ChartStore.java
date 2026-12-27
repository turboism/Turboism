package dev.turboism.plugin.perfstats;

import dev.turboism.sdk.performance.PerformanceSnapshot;
import java.util.ArrayDeque;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.concurrent.CopyOnWriteArrayList;

/**
 * Thread-safe rolling value store fed by the sampling consumer. The standalone
 * window draws from the same store, so both UI forms show the same data
 * source (the runtime sampling loop).
 */
final class ChartStore {

    static final String KEY_CPU = "cpu";
    static final String KEY_MEMORY = "memory";
    static final String KEY_HEAP = "heap";
    static final String KEY_NONHEAP = "nonheap";

    private static final System.Logger LOG = System.getLogger(ChartStore.class.getName());
    private static final double BYTES_PER_MEBIBYTE = 1024.0 * 1024.0;
    private static final int MIN_CAPACITY = 2;

    private final int capacity;
    private final Map<String, ArrayDeque<Double>> series = new LinkedHashMap<>();
    private final CopyOnWriteArrayList<Runnable> listeners = new CopyOnWriteArrayList<>();

    ChartStore(final int capacity) {
        if (capacity < MIN_CAPACITY) {
            throw new IllegalArgumentException("capacity must be at least " + MIN_CAPACITY);
        }
        this.capacity = capacity;
        for (String key : List.of(KEY_CPU, KEY_HEAP, KEY_NONHEAP)) {
            series.put(key, new ArrayDeque<>());
        }
    }

    AutoCloseable addListener(final Runnable listener) {
        Objects.requireNonNull(listener, "listener");
        listeners.add(listener);
        return () -> listeners.remove(listener);
    }

    void append(final PerformanceSnapshot snapshot) {
        Objects.requireNonNull(snapshot, "snapshot");
        synchronized (series) {
            append(KEY_CPU, snapshot.cpuPercent());
            append(KEY_HEAP, bytesToMebibytes(snapshot.jvmHeapBytes()));
            append(KEY_NONHEAP, bytesToMebibytes(snapshot.jvmNonHeapBytes()));
        }
        for (Runnable listener : listeners) {
            runListenerSafely(listener);
        }
    }

    private static void runListenerSafely(final Runnable listener) {
        try {
            listener.run();
        } catch (final ThreadDeath | VirtualMachineError fatal) {
            throw fatal;
        } catch (final Throwable failure) {
            if (failure instanceof InterruptedException) {
                Thread.currentThread().interrupt();
            }
            LOG.log(System.Logger.Level.WARNING, "ChartStore view refresh listener failed", failure);
        }
    }

    private void append(final String key, final double value) {
        final ArrayDeque<Double> values = series.get(key);
        if (values.size() == capacity) {
            values.removeFirst();
        }
        values.addLast(value);
    }

    List<Double> values(final String key) {
        synchronized (series) {
            final ArrayDeque<Double> values = series.get(key);
            return values == null ? List.of() : List.copyOf(values);
        }
    }

    private static double bytesToMebibytes(final long bytes) {
        return bytes / BYTES_PER_MEBIBYTE;
    }
}
