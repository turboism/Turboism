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
 * Session-owned demand-gated bridge from performance sampling to the event broker.
 *
 * <p>Underlying sampling is started only while the broker has at least one active observer for
 * {@link PerformanceSampleEvent}, and stopped as soon as the last observer unsubscribes or its
 * owner begins closing. Incoming snapshots are published directly or coalesced within the
 * configured publication window without any self-rescheduling timer.</p>
 */
public final class RuntimePerformanceEventPublisher implements AutoCloseable {

    public static final Duration DEFAULT_SAMPLE_INTERVAL = Duration.ofSeconds(1);
    public static final Duration DEFAULT_PUBLICATION_INTERVAL = Duration.ofSeconds(1);

    private final PerformanceProbeService source;
    private final RuntimeEventBroker eventBroker;
    private final Duration sampleInterval;
    private final long publicationIntervalNanos;
    private final LongSupplier nanoTime;
    private final Object lifecycle = new Object();
    private Registration sampling;
    private boolean starting;
    private boolean hasPublished;
    private long lastPublishedNanos;
    private long coalescedSamples;
    private boolean closed;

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
            final LongSupplier nanoTime) {
        this.source = Objects.requireNonNull(source, "source");
        this.eventBroker = Objects.requireNonNull(eventBroker, "eventBroker");
        Objects.requireNonNull(scheduler, "scheduler");
        this.sampleInterval = requirePositive(sampleInterval, "sampleInterval");
        this.publicationIntervalNanos = toPositiveNanos(requirePositive(publicationInterval, "publicationInterval"));
        this.nanoTime = Objects.requireNonNull(nanoTime, "nanoTime");
        this.eventBroker.addSubscriptionDemandListener(this::onSubscriptionDemand);
        reconcileDemand();
    }

    private void onSubscriptionDemand(final Class<?> subscribedType) {
        if (subscribedType.isAssignableFrom(PerformanceSampleEvent.class)) {
            reconcileDemand();
        }
    }

    private void reconcileDemand() {
        while (true) {
            final Registration toClose;
            final boolean shouldStart;
            synchronized (lifecycle) {
                if (closed) {
                    toClose = sampling;
                    sampling = null;
                    resetPublicationWindowLocked();
                    shouldStart = false;
                } else if (eventBroker.hasObserversFor(PerformanceSampleEvent.class)) {
                    if (sampling != null || starting) {
                        return;
                    }
                    starting = true;
                    shouldStart = true;
                    toClose = null;
                } else {
                    if (sampling == null) {
                        return;
                    }
                    toClose = sampling;
                    sampling = null;
                    resetPublicationWindowLocked();
                    shouldStart = false;
                }
            }
            if (toClose != null) {
                toClose.close();
                continue;
            }
            if (shouldStart) {
                final Registration created;
                try {
                    created = source.sample(sampleInterval, this::offer);
                } catch (RuntimeException | Error failure) {
                    synchronized (lifecycle) {
                        starting = false;
                    }
                    throw failure;
                }
                final Registration orphan;
                synchronized (lifecycle) {
                    starting = false;
                    if (closed || !eventBroker.hasObserversFor(PerformanceSampleEvent.class)) {
                        orphan = created;
                        resetPublicationWindowLocked();
                    } else {
                        sampling = created;
                        orphan = null;
                    }
                }
                if (orphan != null) {
                    orphan.close();
                }
                continue;
            }
            return;
        }
    }

    void offer(final PerformanceSnapshot snapshot) {
        final PerformanceSnapshot value = Objects.requireNonNull(snapshot, "snapshot");
        final PerformanceSampleEvent event;
        synchronized (lifecycle) {
            if (closed || (sampling == null && !starting)) {
                return;
            }
            final long nowNanos = nanoTime.getAsLong();
            if (hasPublished && nowNanos - lastPublishedNanos < publicationIntervalNanos) {
                coalescedSamples++;
                return;
            }
            event = new PerformanceSampleEvent(value, coalescedSamples);
            coalescedSamples = 0L;
            lastPublishedNanos = nowNanos;
            hasPublished = true;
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
        final Registration activeSampling;
        synchronized (lifecycle) {
            if (closed) {
                return;
            }
            closed = true;
            activeSampling = sampling;
            sampling = null;
            resetPublicationWindowLocked();
        }
        if (activeSampling != null) {
            activeSampling.close();
        }
    }

    private void resetPublicationWindowLocked() {
        coalescedSamples = 0L;
        lastPublishedNanos = 0L;
        hasPublished = false;
    }

    private static Duration requirePositive(final Duration value, final String name) {
        final Duration duration = Objects.requireNonNull(value, name);
        if (duration.isZero() || duration.isNegative()) {
            throw new IllegalArgumentException(name + " must be positive");
        }
        return duration;
    }

    private static long toPositiveNanos(final Duration value) {
        try {
            return value.toNanos();
        } catch (ArithmeticException overflow) {
            throw new IllegalArgumentException("publicationInterval exceeds the supported nanosecond range", overflow);
        }
    }
}
