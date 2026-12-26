package dev.turboism.diagnostics;

import java.util.Objects;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Consumer;

/** Process-private sink for sanitized Recent Preview host diagnostics. */
public final class RecentPreviewDiagnostics {

    private static final AtomicReference<Consumer<String>> SINK = new AtomicReference<>(ignored -> {});

    private RecentPreviewDiagnostics() {}

    /**
     * Installs the active diagnostic sink for sanitized Recent Preview diagnostics.
     *
     * @param sink consumer receiving diagnostic messages
     */
    public static void install(final Consumer<String> sink) {
        SINK.set(Objects.requireNonNull(sink, "sink"));
    }

    /** Restores the no-op diagnostic sink. */
    public static void uninstall() {
        SINK.set(ignored -> {});
    }

    /**
     * Emits one runtime-authored, path-free Recent Preview diagnostic to the active preview log.
     *
     * @param message sanitized diagnostic message
     */
    public static void emit(final String message) {
        try {
            SINK.get().accept(Objects.requireNonNull(message, "message"));
        } catch (RuntimeException ignored) {
            // Diagnostics must never alter host admission, popup cleanup, or capture behavior.
        }
    }
}
