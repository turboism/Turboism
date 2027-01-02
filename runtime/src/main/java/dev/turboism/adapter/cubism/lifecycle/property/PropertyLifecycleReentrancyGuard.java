package dev.turboism.adapter.cubism.lifecycle.property;

import dev.turboism.internal.Requirements;
import java.util.Objects;

/** Single-thread boolean reentrancy guard for property and model settings lifecycle coordinators. */
final class PropertyLifecycleReentrancyGuard {
    private final ThreadLocal<Boolean> active = new ThreadLocal<>();
    private final String errorMessage;

    PropertyLifecycleReentrancyGuard(final String errorMessage) {
        this.errorMessage = Requirements.text(errorMessage, "errorMessage");
    }

    void runGuarded(final Runnable operation) {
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
