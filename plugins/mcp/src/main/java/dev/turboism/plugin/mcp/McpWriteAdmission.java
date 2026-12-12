package dev.turboism.plugin.mcp;

import java.util.function.Supplier;

/** Preserves write admission across the queue boundary, including a tab change before UI execution. */
final class McpWriteAdmission {
    private static final ThreadLocal<Runnable> CURRENT = new ThreadLocal<>();

    private McpWriteAdmission() {}

    static <T> T scoped(Runnable check, Supplier<T> work) {
        var previous = CURRENT.get();
        CURRENT.set(check);
        try {
            return work.get();
        } finally {
            if (previous == null) CURRENT.remove();
            else CURRENT.set(previous);
        }
    }

    static <T> Supplier<T> capture(Supplier<T> work) {
        var check = CURRENT.get();
        if (check == null) return work;
        return () -> scoped(check, () -> {
            check.run();
            return work.get();
        });
    }
}
