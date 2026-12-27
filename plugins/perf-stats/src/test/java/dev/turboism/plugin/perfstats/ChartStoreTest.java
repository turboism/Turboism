package dev.turboism.plugin.perfstats;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import dev.turboism.sdk.performance.PerformanceSnapshot;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.Test;

final class ChartStoreTest {

    @Test
    void appendIsolatesRuntimeExceptionAndLinkageErrorAcrossListeners() {
        final ChartStore store = new ChartStore(4);
        final List<String> invoked = new ArrayList<>();

        store.addListener(() -> {
            invoked.add("first");
            throw new IllegalStateException("view refresh failed");
        });
        store.addListener(() -> {
            invoked.add("second");
            throw new NoClassDefFoundError("missing.ChartRenderer");
        });
        store.addListener(() -> invoked.add("third"));

        store.append(sampleSnapshot(12.5));

        assertEquals(List.of("first", "second", "third"), invoked);
        assertEquals(List.of(12.5), store.values(ChartStore.KEY_CPU));
    }

    @Test
    void appendPropagatesVirtualMachineErrorWithoutSwallowing() {
        final ChartStore store = new ChartStore(4);
        final AtomicInteger trailing = new AtomicInteger();

        store.addListener(() -> {
            throw new OutOfMemoryError("synthetic chart oom");
        });
        store.addListener(trailing::incrementAndGet);

        assertThrows(OutOfMemoryError.class, () -> store.append(sampleSnapshot(25.0)));
        assertEquals(0, trailing.get());
    }

    private static PerformanceSnapshot sampleSnapshot(final double cpuPercent) {
        return new PerformanceSnapshot(1_000L, cpuPercent, 1024L * 1024L, 512L * 1024L, 60.0, 10L, 0L, 0L, 0L, 0L);
    }
}
