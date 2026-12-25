package dev.turboism.adapter.cubism.optimization;

import java.io.IOException;
import java.io.OutputStream;

/**
 * Lightweight registration channel allowing the export pipeline to hand pre-encoded PNG payloads to
 * the save fast path without cross-sibling package imports.
 */
public final class PreparedPngChannel {

    /** Consumes an already encoded PNG payload prepared by the export pipeline. */
    @FunctionalInterface
    public interface PreparedPngConsumer {
        /**
         * Writes a prepared PNG payload to {@code output} if one is available.
         *
         * @param output destination stream receiving encoded PNG bytes
         * @return {@code true} if a prepared PNG payload was written
         * @throws IOException if writing to {@code output} fails
         */
        boolean tryConsume(OutputStream output) throws IOException;
    }

    private static volatile PreparedPngConsumer consumer;

    private PreparedPngChannel() {}

    /**
     * Registers the prepared PNG consumer, or clears registration when {@code null}.
     *
     * @param preparedConsumer consumer handling prepared PNG payloads, or {@code null} to clear
     */
    public static void register(final PreparedPngConsumer preparedConsumer) {
        consumer = preparedConsumer;
    }

    /**
     * Attempts to drain a prepared PNG payload to {@code output}.
     *
     * @param output destination stream receiving encoded PNG bytes
     * @return {@code true} if a prepared PNG payload was written
     * @throws IOException if writing to {@code output} fails
     */
    public static boolean tryConsume(final OutputStream output) throws IOException {
        final PreparedPngConsumer active = consumer;
        return active != null && active.tryConsume(output);
    }
}
