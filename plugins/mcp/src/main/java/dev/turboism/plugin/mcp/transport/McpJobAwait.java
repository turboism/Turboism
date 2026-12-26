package dev.turboism.plugin.mcp.transport;

import dev.turboism.plugin.mcp.support.McpSchemas;
import dev.turboism.sdk.plugin.Registration;
import java.math.BigDecimal;
import java.util.Map;
import java.util.Objects;
import java.util.concurrent.CancellationException;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;

/**
 * Strictly event-driven bounded await helper for asynchronous MCP job completion handles.
 *
 * <p>Never polls or sleeps: callers block directly on a {@link CompletableFuture} that is completed
 * by the job's terminal state transition or interrupted immediately by {@code notifications/cancelled}.
 */
public final class McpJobAwait {

    /** Cross-package constant or field for param. */
    public static final String PARAM = "awaitTimeoutMs";

    static final int MAX_TIMEOUT_MS = 60_000;

    private McpJobAwait() {}

    /**
     * Handles schema property.
     *
     * @return the result
     */
    public static Map<String, Object> schemaProperty() {
        return McpSchemas.integer(0, MAX_TIMEOUT_MS);
    }

    /**
     * Handles parse timeout ms.
     *
     * @param args the args
     * @return the result
     */
    public static int parseTimeoutMs(final Map<String, Object> args) {
        if (args == null) return 0;
        final Object raw = args.get(PARAM);
        if (raw == null) return 0;
        if (!(raw instanceof Number number)) {
            throw new IllegalArgumentException(PARAM + " must be an integer between 0 and " + MAX_TIMEOUT_MS);
        }
        final int value;
        try {
            value = new BigDecimal(number.toString()).intValueExact();
        } catch (ArithmeticException failure) {
            throw new IllegalArgumentException(PARAM + " must be an integer between 0 and " + MAX_TIMEOUT_MS, failure);
        }
        if (value < 0 || value > MAX_TIMEOUT_MS) {
            throw new IllegalArgumentException(PARAM + " must be between 0 and " + MAX_TIMEOUT_MS);
        }
        return value;
    }

    /**
     * Reports whether {@code args} carries a valid positive {@link #PARAM} within
     * {@code [1, MAX_TIMEOUT_MS]}. Omitted, zero, negative, non-integer, or out-of-range values
     * return {@code false} so they stay on the synchronous transport fast path and preserve
     * existing validation errors.
     */
    static boolean hasPositiveTimeout(final Map<?, ?> args) {
        if (args == null) return false;
        final Object raw = args.get(PARAM);
        if (!(raw instanceof Number number)) return false;
        try {
            final int value = new BigDecimal(number.toString()).intValueExact();
            return value > 0 && value <= MAX_TIMEOUT_MS;
        } catch (ArithmeticException | NumberFormatException ignored) {
            return false;
        }
    }

    /**
     * Waits up to {@code timeoutMs} milliseconds for {@code completion} without polling.
     *
     * <p>Returns {@code true} if the future completed before the timeout, {@code false} on timeout,
     * and throws {@link CancellationException} if the current MCP request is cancelled.
     * @param completion the completion
     * @param timeoutMs the timeout ms
     * @return the result
     */
    public static boolean await(final CompletableFuture<Void> completion, final int timeoutMs) {
        Objects.requireNonNull(completion, "completion");
        if (timeoutMs <= 0 || completion.isDone()) {
            return completion.isDone();
        }
        McpRequestRegistry.throwIfCancelled();
        final CompletableFuture<Void> gate = new CompletableFuture<>();
        completion.whenComplete((ignored, failure) -> gate.complete(null));
        try (Registration cancelHook = McpRequestRegistry.onCancellation(() -> gate.cancel(false))) {
            gate.get(timeoutMs, TimeUnit.MILLISECONDS);
            return true;
        } catch (TimeoutException timedOut) {
            return completion.isDone();
        } catch (CancellationException cancelled) {
            throw cancelled;
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
            throw new CancellationException("MCP job await was interrupted");
        } catch (ExecutionException ignored) {
            return completion.isDone();
        }
    }
}
