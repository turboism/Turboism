package dev.turboism.performance;

import dev.turboism.core.event.RuntimeEventBroker;
import dev.turboism.core.runtime.RuntimeScheduler;
import dev.turboism.core.runtime.work.FatalErrors;
import dev.turboism.sdk.performance.PerformanceProbeService;
import dev.turboism.sdk.performance.PerformanceSampleEvent;
import dev.turboism.sdk.performance.PerformanceSnapshot;
import dev.turboism.sdk.plugin.Registration;
import java.time.Duration;
import java.util.Objects;
import java.util.function.LongSupplier;

/**
 * Session-owned, demand-gated latest-only bridge from performance sampling to the event broker.
 *
 * <p>Sampling starts only while {@link RuntimeEventBroker#hasObserversFor} reports at least one
 * active subscription capable of receiving {@link PerformanceSampleEvent}. When the last
 * subscription closes or its owner begins closing, the underlying probe registration is closed
 * outside the internal lock so the probe can stop its background thread and unmount the FPS hook.</p>
 */
public final class RuntimePerformanceEventPublisher implements AutoCloseable {

    /** Default sample interval. */
    public static final Duration DEFAULT_SAMPLE_INTERVAL = Duration.ofSeconds(1);
    /** Default publication interval. */
    public static final Duration DEFAULT_PUBLICATION_INTERVAL = Duration.ofSeconds(1);

    private final PerformanceProbeService source;
    private final RuntimeEventBroker eventBroker;
    private final Duration sampleInterval;
    private final long publicationIntervalNanos;
    private final LongSupplier nanoClock;
    private final Object lifecycle = new Object();
    private Registration sampling;
    private boolean reconciling;
    private boolean hasPublished;
    private long lastPublishedNanos;
    private long coalescedSamples;
    private boolean closed;

    /**
     * Creates a new {@code RuntimePerformanceEventPublisher} instance.
     *
     * @param source the source
     * @param eventBroker the event broker
     * @param scheduler the scheduler
     */
    public RuntimePerformanceEventPublisher(
            final PerformanceProbeService source,
            final RuntimeEventBroker eventBroker,
            final RuntimeScheduler scheduler) {
        this(source, eventBroker, scheduler, DEFAULT_SAMPLE_INTERVAL, DEFAULT_PUBLICATION_INTERVAL);
    }

    RuntimePerformanceEventPublisher(
            final PerformanceProbeService source,
            final RuntimeEventBroker eventBroker,
            final RuntimeScheduler scheduler,
            final Duration sampleInterval,
            final Duration publicationInterval) {
        this(source, eventBroker, scheduler, sampleInterval, publicationInterval, System::nanoTime);
    }

    RuntimePerformanceEventPublisher(
            final PerformanceProbeService source,
            final RuntimeEventBroker eventBroker,
            final RuntimeScheduler scheduler,
            final Duration sampleInterval,
            final Duration publicationInterval,
            final LongSupplier nanoClock) {
        this.source = Objects.requireNonNull(source, "source");
        this.eventBroker = Objects.requireNonNull(eventBroker, "eventBroker");
        Objects.requireNonNull(scheduler, "scheduler");
        this.sampleInterval = requirePositive(sampleInterval, "sampleInterval");
        this.publicationIntervalNanos = requirePositiveNanos(publicationInterval, "publicationInterval");
        this.nanoClock = Objects.requireNonNull(nanoClock, "nanoClock");
        this.eventBroker.addSubscriptionDemandListener(this::onSubscriptionDemand);
        reconcileDemand();
    }

    private void onSubscriptionDemand(final Class<?> subscribedType) {
        if (subscribedType.isAssignableFrom(PerformanceSampleEvent.class)) {
            reconcileDemand();
        }
    }

    private void reconcileDemand() {
        synchronized (lifecycle) {
            if (reconciling) {
                return;
            }
            reconciling = true;
        }
        try {
            while (true) {
                final Registration toClose;
                final boolean shouldStart;
                synchronized (lifecycle) {
                    final boolean hasDemand = !closed && eventBroker.hasObserversFor(PerformanceSampleEvent.class);
                    if (hasDemand && sampling == null) {
                        toClose = null;
                        shouldStart = true;
                    } else if (!hasDemand && sampling != null) {
                        toClose = sampling;
                        sampling = null;
                        resetPublicationWindowLocked();
                        shouldStart = false;
                    } else {
                        reconciling = false;
                        return;
                    }
                }
                if (shouldStart) {
                    final Registration created = source.sample(sampleInterval, this::offer);
                    final boolean keepCreated;
                    synchronized (lifecycle) {
                        keepCreated = !closed && eventBroker.hasObserversFor(PerformanceSampleEvent.class);
                        if (keepCreated) {
                            sampling = created;
                        } else {
                            resetPublicationWindowLocked();
                        }
                    }
                    if (!keepCreated && created != null) {
                        created.close();
                    }
                } else if (toClose != null) {
                    toClose.close();
                }
            }
        } catch (RuntimeException | Error failure) {
            synchronized (lifecycle) {
                reconciling = false;
            }
            throw failure;
        }
    }

    void offer(final PerformanceSnapshot snapshot) {
        final PerformanceSnapshot value = Objects.requireNonNull(snapshot, "snapshot");
        final PerformanceSampleEvent event;
        synchronized (lifecycle) {
            if (closed || (sampling == null && !reconciling)) {
                return;
            }
            final long nowNanos = nanoClock.getAsLong();
            if (hasPublished && nowNanos - lastPublishedNanos < publicationIntervalNanos) {
                coalescedSamples++;
                return;
            }
            event = new PerformanceSampleEvent(value, coalescedSamples);
            hasPublished = true;
            lastPublishedNanos = nowNanos;
            coalescedSamples = 0L;
        }
        try {
            eventBroker.publishRuntime(event);
        } catch (Throwable ignored) {
            FatalErrors.rethrowIfFatal(ignored);
            // Performance observation delivery cannot stop the shared sampler.
        }
    }

    @Override
    public void close() {
        final Registration toClose;
        synchronized (lifecycle) {
            if (closed) {
                return;
            }
            closed = true;
            toClose = sampling;
            sampling = null;
            resetPublicationWindowLocked();
        }
        if (toClose != null) {
            toClose.close();
        }
    }

    private void resetPublicationWindowLocked() {
        hasPublished = false;
        lastPublishedNanos = 0L;
        coalescedSamples = 0L;
    }

    private static Duration requirePositive(final Duration value, final String name) {
        final Duration duration = Objects.requireNonNull(value, name);
        if (duration.isZero() || duration.isNegative()) {
            throw new IllegalArgumentException(name + " must be positive");
        }
        return duration;
    }

    private static long requirePositiveNanos(final Duration value, final String name) {
        final Duration duration = requirePositive(value, name);
        try {
            return duration.toNanos();
        } catch (ArithmeticException overflow) {
            throw new IllegalArgumentException(name + " exceeds the supported nanosecond range", overflow);
        }
    }
}
