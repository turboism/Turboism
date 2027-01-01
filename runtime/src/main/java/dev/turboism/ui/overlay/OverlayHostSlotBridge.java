package dev.turboism.ui.overlay;

import dev.turboism.core.reflect.HostSlotRegistry;
import dev.turboism.core.runtime.work.FatalErrors;
import dev.turboism.runtime.log.RuntimeDiagnostics;
import dev.turboism.sdk.plugin.Registration;
import java.util.List;
import java.util.Objects;
import java.util.Properties;
import java.util.concurrent.atomic.AtomicLong;
import java.util.concurrent.atomic.AtomicReference;

/**
 * Package-private host property-slot bridge shared by loader-neutral overlay hooks.
 *
 * <p>Manages stable hook-scoped slot registration, generation-gated handler installation with
 * transactional rollback on partial publication failure, fatal-prioritized cleanup error merging,
 * and 30-second rate-limited diagnostics reporting.</p>
 *
 * @param <H> active runtime handler type
 */
final class OverlayHostSlotBridge<H> {

    static final long FAILURE_REPORT_INTERVAL_NANOS = 30_000_000_000L;

    private final String bridgeLabel;
    private final String diagnosticsComponent;
    private final String failureMessagePrefix;
    private final AtomicReference<H> handler = new AtomicReference<>();
    private final AtomicLong nextGeneration = new AtomicLong();
    private final AtomicLong activeGeneration = new AtomicLong();
    private final AtomicLong lastFailureReport;
    private final List<Slot> stableSlots;

    OverlayHostSlotBridge(
            final String bridgeLabel,
            final String diagnosticsComponent,
            final String failureMessagePrefix,
            final AtomicLong lastFailureReport,
            final List<Slot> stableSlots) {
        this.bridgeLabel = Objects.requireNonNull(bridgeLabel, "bridgeLabel");
        this.diagnosticsComponent = Objects.requireNonNull(diagnosticsComponent, "diagnosticsComponent");
        this.failureMessagePrefix = Objects.requireNonNull(failureMessagePrefix, "failureMessagePrefix");
        this.lastFailureReport = Objects.requireNonNull(lastFailureReport, "lastFailureReport");
        this.stableSlots = List.copyOf(Objects.requireNonNull(stableSlots, "stableSlots"));
        if (this.stableSlots.isEmpty()) {
            throw new IllegalArgumentException("stableSlots must not be empty");
        }
    }

    Registration installStableSlots() {
        final Properties properties = HostSlotRegistry.backingProperties();
        synchronized (properties) {
            for (final Slot slot : stableSlots) {
                HostSlotRegistry.putIfAbsent(properties, slot.key(), slot.value());
            }
        }
        return () -> {
            synchronized (properties) {
                for (final Slot slot : stableSlots) {
                    HostSlotRegistry.remove(properties, slot.key(), slot.value());
                }
            }
        };
    }

    Registration install(final H requestedHandler, final DynamicSlotsFactory<H> dynamicSlotsFactory) {
        final H requested = Objects.requireNonNull(requestedHandler, "handler");
        Objects.requireNonNull(dynamicSlotsFactory, "dynamicSlotsFactory");
        final long generation =
                nextGeneration.updateAndGet(previous -> previous == Long.MAX_VALUE ? 1L : previous + 1L);
        if (!handler.compareAndSet(null, requested)) {
            throw new IllegalStateException(bridgeLabel + " bridge is already installed");
        }
        final Properties properties = HostSlotRegistry.backingProperties();
        final boolean usingStableSlots;
        synchronized (properties) {
            usingStableSlots = areStableSlotsInstalled(properties);
            if (usingStableSlots) {
                activeGeneration.set(generation);
            }
        }
        if (usingStableSlots) {
            return () -> {
                activeGeneration.compareAndSet(generation, 0L);
                handler.compareAndSet(requested, null);
            };
        }
        List<Slot> dynamicSlots = List.of();
        try {
            dynamicSlots = List.copyOf(dynamicSlotsFactory.create(requested, generation));
            synchronized (properties) {
                for (final Slot slot : dynamicSlots) {
                    if (properties.containsKey(slot.key())) {
                        throw new IllegalStateException(bridgeLabel + " callback property is already installed");
                    }
                }
                for (final Slot slot : dynamicSlots) {
                    HostSlotRegistry.put(properties, slot.key(), slot.value());
                }
                activeGeneration.set(generation);
            }
        } catch (RuntimeException | Error installFailure) {
            // @containment-exempt: cleans up installed properties and rethrows with fatal prioritized
            activeGeneration.compareAndSet(generation, 0L);
            Throwable toThrow = installFailure;
            synchronized (properties) {
                for (final Slot slot : dynamicSlots) {
                    toThrow = removeExpected(properties, slot.key(), slot.value(), toThrow);
                }
            }
            handler.compareAndSet(requested, null);
            throw FatalErrors.propagate(toThrow);
        }
        final List<Slot> publishedSlots = dynamicSlots;
        return () -> {
            activeGeneration.compareAndSet(generation, 0L);
            Throwable cleanupFailure = null;
            synchronized (properties) {
                for (final Slot slot : publishedSlots) {
                    cleanupFailure = removeExpected(properties, slot.key(), slot.value(), cleanupFailure);
                }
            }
            handler.compareAndSet(requested, null);
            rethrowCleanupFailure(cleanupFailure);
        };
    }

    void deactivateCallbacks() {
        activeGeneration.set(0L);
    }

    long activeGeneration() {
        return activeGeneration.get();
    }

    boolean isGenerationActive(final long generation) {
        return generation != 0L && activeGeneration.get() == generation;
    }

    H activeHandler() {
        return handler.get();
    }

    void reportFailure(final Object throwable) {
        final long now = System.nanoTime();
        final long previous = lastFailureReport.get();
        if (!shouldReport(now, previous) || !lastFailureReport.compareAndSet(previous, now)) {
            return;
        }
        final String detail = throwable == null
                ? "unknown"
                : throwable.getClass().getName()
                        + (throwable instanceof Throwable t && t.getMessage() != null ? ": " + t.getMessage() : "");
        RuntimeDiagnostics.warn(diagnosticsComponent, failureMessagePrefix + detail);
    }

    static boolean shouldReport(final long now, final long previous) {
        return previous == Long.MIN_VALUE || Long.compareUnsigned(now - previous, FAILURE_REPORT_INTERVAL_NANOS) >= 0;
    }

    private boolean areStableSlotsInstalled(final Properties properties) {
        for (final Slot slot : stableSlots) {
            if (properties.get(slot.key()) != slot.value()) {
                return false;
            }
        }
        return true;
    }

    private static Throwable removeExpected(
            final Properties properties, final String key, final Object expected, final Throwable prior) {
        try {
            HostSlotRegistry.remove(properties, key, expected);
            return prior;
        } catch (RuntimeException | Error failure) {
            // @containment-exempt: property cleanup failure is merged and rethrown by rethrowCleanupFailure with fatal
            // prioritized
            return FatalErrors.mergeForCleanup(prior, failure);
        }
    }

    private static void rethrowCleanupFailure(final Throwable failure) {
        if (failure instanceof RuntimeException runtimeFailure) {
            throw runtimeFailure;
        }
        if (failure instanceof Error error) {
            throw error;
        }
    }

    record Slot(String key, Object value) {
        Slot {
            Objects.requireNonNull(key, "key");
            Objects.requireNonNull(value, "value");
        }
    }

    @FunctionalInterface
    interface DynamicSlotsFactory<H> {
        List<Slot> create(H handler, long generation);
    }
}
