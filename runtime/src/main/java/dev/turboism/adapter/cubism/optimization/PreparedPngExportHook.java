package dev.turboism.adapter.cubism.optimization;

import java.io.IOException;
import java.io.OutputStream;

/**
 * Minimal hook slot allowing the export pipeline to hand pre-encoded PNG payloads to the save
 * fast-path without cross-sibling package coupling.
 */
public final class PreparedPngExportHook {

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

    private static volatile PreparedPngConsumer preparedPngConsumer;

    private PreparedPngExportHook() {}

    /**
     * Registers the consumer that drains prepared PNG payloads before fallback encoding.
     *
     * @param consumer the consumer
     */
    public static void registerPreparedPngConsumer(final PreparedPngConsumer consumer) {
        preparedPngConsumer = consumer;
    }

    /**
     * Attempts to write a prepared PNG payload to {@code output}.
     *
     * @param output the output
     * @return {@code true} if try consume succeeds
     * @throws java.io.IOException if an error occurs
     */
    public static boolean tryConsume(final OutputStream output) throws IOException {
        final PreparedPngConsumer consumer = preparedPngConsumer;
        return consumer != null && consumer.tryConsume(output);
    }
}
