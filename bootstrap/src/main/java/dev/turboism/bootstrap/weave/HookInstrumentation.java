package dev.turboism.bootstrap.weave;

import dev.turboism.adapter.cubism.optimization.TargetedClassFileTransformer;
import java.lang.instrument.ClassFileTransformer;
import java.lang.instrument.Instrumentation;
import java.lang.instrument.UnmodifiableClassException;
import java.lang.ref.ReferenceQueue;
import java.lang.ref.WeakReference;
import java.util.ArrayList;
import java.util.Iterator;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicLong;

/**
 * Shared hook instrumentation boundary providing:
 *
 * <ul>
 *   <li>a two-lane ({@code canRetransform = false} and {@code canRetransform = true}) class-name
 *       transformer multiplexer per underlying {@link Instrumentation}, routing exact-target
 *       transformers in O(1) while preserving global registration order across exact and wildcard
 *       entries;</li>
 *   <li>automatic load-time deregistration once every declared target of a {@code canRetransform =
 *       false} exact-target transformer has loaded under its expected loader;</li>
 *   <li>transformer exception isolation with once-per-{@code (hookId, className)} diagnostics and
 *       fatal error propagation;</li>
 *   <li>phase-scoped loaded-class snapshot and captured-bytes cache sharing.</li>
 * </ul>
 */
public final class HookInstrumentation {

    private static final Map<String, Set<String>> REPORTED = new ConcurrentHashMap<>();
    private static final Object MULTIPLEXER_LOCK = new Object();
    private static final ReferenceQueue<Instrumentation> RECLAIMED_DELEGATES = new ReferenceQueue<>();
    private static final List<DelegateBinding> MULTIPLEXERS = new ArrayList<>();
    private static final ThreadLocal<List<TransformerLane.Entry>> BATCH_PREPARE_ENTRIES = new ThreadLocal<>();

    private HookInstrumentation() {}

    static List<TransformerLane.Entry> currentBatchPrepareEntries() {
        return BATCH_PREPARE_ENTRIES.get();
    }

    /**
     * Marks a phase-level batch-prepare window during which newly registered {@code canRetransform}
     * transformers are held dormant until the single phase {@code retransformClasses} call runs.
     *
     * <p>Holding pending entries dormant prevents read-only {@code captureLoadedBytes} probes or
     * per-hook preparation rollbacks from prematurely invoking an earlier hook's transformer before
     * the phase batch retransform executes.</p>
     *
     * @return scope handle whose {@link BatchPrepareScope#close()} activates queued transformers
     */
    public static BatchPrepareScope beginBatchPrepare() {
        final List<TransformerLane.Entry> existing = BATCH_PREPARE_ENTRIES.get();
        if (existing != null) {
            return new BatchPrepareScope(null);
        }
        final List<TransformerLane.Entry> entries = new ArrayList<>();
        BATCH_PREPARE_ENTRIES.set(entries);
        return new BatchPrepareScope(entries);
    }

    /** Scope that holds newly registered retransform-lane transformers dormant until closed. */
    public static final class BatchPrepareScope implements AutoCloseable {
        private final List<TransformerLane.Entry> entries;
        private boolean closed;

        private BatchPrepareScope(final List<TransformerLane.Entry> entries) {
            this.entries = entries;
        }

        @Override
        public void close() {
            if (closed || entries == null) {
                return;
            }
            closed = true;
            try {
                for (final TransformerLane.Entry entry : entries) {
                    entry.pendingBatch = false;
                }
            } finally {
                BATCH_PREPARE_ENTRIES.remove();
            }
        }
    }

    /**
     * Wraps {@code instrumentation} with per-hook reporting and transformer multiplexing.
     *
     * @param instrumentation base JVM instrumentation, or {@code null}
     * @param hookId owning hook identifier
     * @return wrapped instrumentation, or {@code null} when {@code instrumentation} is {@code null}
     */
    public static Instrumentation wrap(final Instrumentation instrumentation, final String hookId) {
        return wrap(instrumentation, hookId, null, null);
    }

    /**
     * Wraps {@code instrumentation} with per-hook reporting, transformer multiplexing, and optional
     * phase-scoped loaded-class and bytecode caches.
     *
     * @param instrumentation base JVM instrumentation, or {@code null}
     * @param hookId owning hook identifier
     * @param loadedClasses optional phase-scoped loaded-class snapshot
     * @param captureCache optional phase-scoped bytecode capture cache
     * @return wrapped instrumentation, or {@code null} when {@code instrumentation} is {@code null}
     */
    public static Instrumentation wrap(
            final Instrumentation instrumentation,
            final String hookId,
            final LoadedClassSnapshot loadedClasses,
            final LoadedBytesCache captureCache) {
        if (instrumentation == null) {
            return null;
        }
        final Instrumentation base = unwrapBase(instrumentation);
        final Multiplexer multiplexer = multiplexerFor(base);
        final Set<String> reported = REPORTED.computeIfAbsent(hookId, ignored -> ConcurrentHashMap.newKeySet());
        return new ReportingInstrumentation(base, multiplexer, hookId, reported, loadedClasses, captureCache);
    }

    /**
     * Registers {@code transformer} with explicit exact target internal names when
     * {@code instrumentation} is multiplexed, preserving the original transformer identity for
     * {@link Instrumentation#removeTransformer(ClassFileTransformer)} and for raw non-multiplexed
     * test stubs.
     *
     * @param instrumentation the JVM instrumentation handle
     * @param transformer the class-file transformer to register
     * @param canRetransform whether the transformer participates in retransformation
     * @param targetInternalNames exact JVM internal class names routed to {@code transformer}
     */
    public static void addTargetedTransformer(
            final Instrumentation instrumentation,
            final ClassFileTransformer transformer,
            final boolean canRetransform,
            final Set<String> targetInternalNames) {
        if (instrumentation instanceof ReportingInstrumentation reporting) {
            reporting.addTargetedTransformer(transformer, canRetransform, targetInternalNames);
            return;
        }
        instrumentation.addTransformer(transformer, canRetransform);
    }

    static LoadedBytesCache captureCacheOf(final Instrumentation instrumentation) {
        if (instrumentation instanceof ReportingInstrumentation reporting) {
            return reporting.captureCache;
        }
        return null;
    }

    /**
     * Returns the number of active wildcard entries in the requested lane, or {@code 0} if not multiplexed.
     *
     * @param instrumentation wrapped or raw instrumentation instance
     * @param canRetransform {@code true} for the retransform lane, {@code false} for the load-time lane
     * @return active wildcard transformer count
     */
    public static int wildcardCount(final Instrumentation instrumentation, final boolean canRetransform) {
        if (instrumentation instanceof ReportingInstrumentation reporting) {
            final TransformerLane lane =
                    canRetransform ? reporting.multiplexer.retransformLane : reporting.multiplexer.loadTimeLane;
            return lane.wildcards.length;
        }
        return 0;
    }

    /**
     * Returns the number of active entries in the requested lane, or {@code 0} if not multiplexed.
     *
     * @param instrumentation wrapped or raw instrumentation instance
     * @param canRetransform {@code true} for the retransform lane, {@code false} for the load-time lane
     * @return total active transformer count
     */
    public static int entryCount(final Instrumentation instrumentation, final boolean canRetransform) {
        if (instrumentation instanceof ReportingInstrumentation reporting) {
            final TransformerLane lane =
                    canRetransform ? reporting.multiplexer.retransformLane : reporting.multiplexer.loadTimeLane;
            return lane.allEntries.length;
        }
        return 0;
    }

    /**
     * Runs a read-only bytecode capture retransformation without invalidating the phase
     * {@link LoadedBytesCache}.
     */
    static void captureLoadedBytesRaw(
            final Instrumentation instrumentation,
            final ClassFileTransformer observer,
            final Class<?>[] classes,
            final String removalFailureMessage)
            throws UnmodifiableClassException {
        if (instrumentation instanceof ReportingInstrumentation reporting) {
            reporting.captureLoadedBytesRaw(observer, classes, removalFailureMessage);
            return;
        }
        instrumentation.addTransformer(observer, true);
        try {
            instrumentation.retransformClasses(classes);
        } finally {
            if (!instrumentation.removeTransformer(observer) && removalFailureMessage != null) {
                throw new IllegalStateException(removalFailureMessage);
            }
        }
    }

    /**
     * Unwraps any {@code ReportingInstrumentation} layers to return the underlying JVM instrumentation.
     *
     * @param instrumentation wrapped or raw instrumentation instance
     * @return underlying base instrumentation
     */
    public static Instrumentation unwrapBase(final Instrumentation instrumentation) {
        Instrumentation current = instrumentation;
        while (current instanceof ReportingInstrumentation reporting) {
            current = reporting.delegate;
        }
        return current;
    }

    private static Multiplexer multiplexerFor(final Instrumentation delegate) {
        synchronized (MULTIPLEXER_LOCK) {
            while (RECLAIMED_DELEGATES.poll() != null) {
                // Drain queue; stale references are pruned in the scan below.
            }
            for (final Iterator<DelegateBinding> it = MULTIPLEXERS.iterator(); it.hasNext(); ) {
                final DelegateBinding binding = it.next();
                final Instrumentation candidate = binding.get();
                if (candidate == null) {
                    it.remove();
                } else if (candidate == delegate) {
                    return binding.multiplexer;
                }
            }
            final Multiplexer created = new Multiplexer(delegate);
            MULTIPLEXERS.add(new DelegateBinding(delegate, created, RECLAIMED_DELEGATES));
            return created;
        }
    }

    private static final class DelegateBinding extends WeakReference<Instrumentation> {
        private final Multiplexer multiplexer;

        private DelegateBinding(
                final Instrumentation delegate,
                final Multiplexer multiplexer,
                final ReferenceQueue<Instrumentation> queue) {
            super(delegate, queue);
            this.multiplexer = multiplexer;
        }
    }

    /** Two-lane transformer multiplexer bound to one underlying {@link Instrumentation}. */
    static final class Multiplexer {
        private final Instrumentation delegate;
        private final AtomicLong nextSequence = new AtomicLong();
        final TransformerLane loadTimeLane;
        final TransformerLane retransformLane;

        private Multiplexer(final Instrumentation delegate) {
            this.delegate = delegate;
            this.loadTimeLane = new TransformerLane(delegate, false);
            this.retransformLane = new TransformerLane(delegate, true);
        }

        TransformerLane.Entry add(
                final ClassFileTransformer transformer,
                final boolean canRetransform,
                final String hookId,
                final Set<String> reported,
                final Set<String> explicitTargets) {
            Objects.requireNonNull(transformer, "transformer");
            final TargetedClassFileTransformer targeted =
                    transformer instanceof TargetedClassFileTransformer t ? t : null;
            final Set<String> targets = targeted != null
                    ? normalizeTargets(targeted.targetInternalNames())
                    : normalizeTargets(explicitTargets);
            final Set<String> prefixes = targeted != null ? normalizePrefixes(targeted.targetPackagePrefixes()) : null;
            final long sequence = nextSequence.incrementAndGet();
            final TransformerLane.Entry entry = new TransformerLane.Entry(
                    sequence, transformer, hookId, reported, canRetransform, targeted, targets, prefixes);
            final TransformerLane lane = canRetransform ? retransformLane : loadTimeLane;
            lane.add(entry);
            return entry;
        }

        TransformerLane.Entry remove(final ClassFileTransformer transformer, final boolean unregisterLaneIfEmpty) {
            if (transformer == null) {
                return null;
            }
            final TransformerLane.Entry loadCandidate = loadTimeLane.findLatest(transformer);
            final TransformerLane.Entry retransformCandidate = retransformLane.findLatest(transformer);
            if (loadCandidate == null && retransformCandidate == null) {
                return null;
            }
            if (loadCandidate != null
                    && (retransformCandidate == null || loadCandidate.sequence > retransformCandidate.sequence)) {
                return loadTimeLane.removeEntry(loadCandidate, unregisterLaneIfEmpty) ? loadCandidate : null;
            }
            return retransformLane.removeEntry(retransformCandidate, unregisterLaneIfEmpty)
                    ? retransformCandidate
                    : null;
        }

        void setNativeMethodPrefix(final ClassFileTransformer transformer, final String prefix) {
            final TransformerLane.Entry loadCandidate = loadTimeLane.findLatest(transformer);
            final TransformerLane.Entry retransformCandidate = retransformLane.findLatest(transformer);
            final TransformerLane targetLane;
            if (loadCandidate == null && retransformCandidate == null) {
                delegate.setNativeMethodPrefix(transformer, prefix);
                return;
            } else if (loadCandidate != null
                    && (retransformCandidate == null || loadCandidate.sequence > retransformCandidate.sequence)) {
                targetLane = loadTimeLane;
            } else {
                targetLane = retransformLane;
            }
            delegate.setNativeMethodPrefix(targetLane.laneTransformer, prefix);
        }

        private static Set<String> normalizeTargets(final Set<String> declared) {
            if (declared == null || declared.isEmpty()) {
                return null;
            }
            final Set<String> normalized = new LinkedHashSet<>(declared.size());
            for (final String name : declared) {
                if (name != null && !name.isEmpty()) {
                    normalized.add(name);
                }
            }
            return normalized.isEmpty() ? null : Set.copyOf(normalized);
        }

        private static Set<String> normalizePrefixes(final Set<String> declared) {
            if (declared == null || declared.isEmpty()) {
                return null;
            }
            final Set<String> normalized = new LinkedHashSet<>(declared.size());
            for (final String prefix : declared) {
                if (prefix != null && !prefix.isEmpty()) {
                    normalized.add(prefix.endsWith("/") ? prefix : prefix + "/");
                }
            }
            return normalized.isEmpty() ? null : Set.copyOf(normalized);
        }
    }
}
