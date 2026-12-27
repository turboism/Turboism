package dev.turboism.adapter.cubism.lifecycle;

import dev.turboism.internal.Requirements;
import java.util.Objects;

/**
 * Single-thread boolean reentrancy guard for Cubism lifecycle operations.
 *
 * <p>Tracks active execution on the calling thread via a {@link ThreadLocal} that is always
 * removed on exit so pooled or long-lived threads retain no stale state.
 */
final class LifecycleReentrancyGuard {
    private final ThreadLocal<Boolean> active = new ThreadLocal<>();
    private final String errorMessagePrefix;

    LifecycleReentrancyGuard(final String errorMessagePrefix) {
        this.errorMessagePrefix = Requirements.text(errorMessagePrefix, "errorMessagePrefix");
    }

    boolean isActive() {
        return Boolean.TRUE.equals(active.get());
    }

    void runGuarded(final Runnable operation) {
        runWithMessage(errorMessagePrefix, operation);
    }

    void runGuarded(final String operationId, final Runnable operation) {
        Objects.requireNonNull(operationId, "operationId");
        runWithMessage(errorMessagePrefix + operationId, operation);
    }

    private void runWithMessage(final String errorMessage, final Runnable operation) {
        Objects.requireNonNull(operation, "operation");
        if (Boolean.TRUE.equals(active.get())) {
            throw new IllegalStateException(errorMessage);
        }
        active.set(Boolean.TRUE);
        try {
            operation.run();
        } finally {
            active.remove();
        }
    }
}
