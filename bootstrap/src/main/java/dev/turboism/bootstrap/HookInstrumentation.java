package dev.turboism.bootstrap;

import dev.turboism.adapter.cubism.optimization.TargetedClassFileTransformer;
import dev.turboism.core.runtime.work.FatalErrors;
import dev.turboism.runtime.log.RuntimeDiagnostics;
import java.lang.instrument.ClassDefinition;
import java.lang.instrument.ClassFileTransformer;
import java.lang.instrument.Instrumentation;
import java.lang.instrument.UnmodifiableClassException;
import java.lang.ref.ReferenceQueue;
import java.lang.ref.WeakReference;
import java.security.ProtectionDomain;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Iterator;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicLong;
import java.util.jar.JarFile;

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
final class HookInstrumentation {

    private static final Map<String, Set<String>> REPORTED = new ConcurrentHashMap<>();
    private static final Object MULTIPLEXER_LOCK = new Object();
    private static final ReferenceQueue<Instrumentation> RECLAIMED_DELEGATES = new ReferenceQueue<>();
    private static final List<DelegateBinding> MULTIPLEXERS = new ArrayList<>();
    private static final ThreadLocal<List<Entry>> BATCH_PREPARE_ENTRIES = new ThreadLocal<>();

    private HookInstrumentation() {}

    /**
     * Marks a phase-level batch-prepare window during which newly registered {@code canRetransform}
     * transformers are held dormant until the single phase {@code retransformClasses} call runs.
     *
     * <p>Holding pending entries dormant prevents read-only {@code captureLoadedBytes} probes or
     * per-hook preparation rollbacks from prematurely invoking an earlier hook's transformer before
     * the phase batch retransform executes.</p>
     */
    static BatchPrepareScope beginBatchPrepare() {
        final List<Entry> existing = BATCH_PREPARE_ENTRIES.get();
        if (existing != null) {
            return new BatchPrepareScope(null);
        }
        final List<Entry> entries = new ArrayList<>();
        BATCH_PREPARE_ENTRIES.set(entries);
        return new BatchPrepareScope(entries);
    }

    static final class BatchPrepareScope implements AutoCloseable {
        private final List<Entry> entries;
        private boolean closed;

        private BatchPrepareScope(final List<Entry> entries) {
            this.entries = entries;
        }

        @Override
        public void close() {
            if (closed || entries == null) {
                return;
            }
            closed = true;
            try {
                for (final Entry entry : entries) {
                    entry.pendingBatch = false;
                }
            } finally {
                BATCH_PREPARE_ENTRIES.remove();
            }
        }
    }

    static Instrumentation wrap(final Instrumentation instrumentation, final String hookId) {
        return wrap(instrumentation, hookId, null, null);
    }

    static Instrumentation wrap(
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
     */
    static void addTargetedTransformer(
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

    /** Returns the number of active wildcard entries in the requested lane, or {@code 0} if not multiplexed. */
    static int wildcardCount(final Instrumentation instrumentation, final boolean canRetransform) {
        if (instrumentation instanceof ReportingInstrumentation reporting) {
            final Lane lane =
                    canRetransform ? reporting.multiplexer.retransformLane : reporting.multiplexer.loadTimeLane;
            return lane.wildcards.length;
        }
        return 0;
    }

    /** Returns the number of active entries in the requested lane, or {@code 0} if not multiplexed. */
    static int entryCount(final Instrumentation instrumentation, final boolean canRetransform) {
        if (instrumentation instanceof ReportingInstrumentation reporting) {
            final Lane lane =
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

    static Instrumentation unwrapBase(final Instrumentation instrumentation) {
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
    private static final class Multiplexer {
        private final Instrumentation delegate;
        private final AtomicLong nextSequence = new AtomicLong();
        private final Lane loadTimeLane;
        private final Lane retransformLane;

        private Multiplexer(final Instrumentation delegate) {
            this.delegate = delegate;
            this.loadTimeLane = new Lane(delegate, false);
            this.retransformLane = new Lane(delegate, true);
        }

        private Entry add(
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
            final Entry entry =
                    new Entry(sequence, transformer, hookId, reported, canRetransform, targeted, targets, prefixes);
            final Lane lane = canRetransform ? retransformLane : loadTimeLane;
            lane.add(entry);
            return entry;
        }

        private Entry remove(final ClassFileTransformer transformer, final boolean unregisterLaneIfEmpty) {
            if (transformer == null) {
                return null;
            }
            final Entry loadCandidate = loadTimeLane.findLatest(transformer);
            final Entry retransformCandidate = retransformLane.findLatest(transformer);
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

        private void setNativeMethodPrefix(final ClassFileTransformer transformer, final String prefix) {
            final Entry loadCandidate = loadTimeLane.findLatest(transformer);
            final Entry retransformCandidate = retransformLane.findLatest(transformer);
            final Lane targetLane;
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

    /** Single JVM transformer lane (either {@code canRetransform = false} or {@code true}). */
    private static final class Lane {
        private static final Entry[] EMPTY = new Entry[0];

        private final Instrumentation delegate;
        private final boolean canRetransform;
        private final Object mutationLock = new Object();
        private final ConcurrentHashMap<String, Entry[]> exactByName = new ConcurrentHashMap<>();
        private final ConcurrentHashMap<String, Entry[]> prefixByPackage = new ConcurrentHashMap<>();
        private volatile PrefixIndex prefixIndex = PrefixIndex.EMPTY;
        private volatile Entry[] wildcards = EMPTY;
        private volatile Entry[] allEntries = EMPTY;
        private boolean registeredWithDelegate;

        private record PrefixIndex(String[] firstSegments, int[] slashCounts) {
            private static final PrefixIndex EMPTY = new PrefixIndex(new String[0], new int[0]);
        }

        private final ClassFileTransformer laneTransformer = new ClassFileTransformer() {
            @Override
            public byte[] transform(
                    final ClassLoader loader,
                    final String className,
                    final Class<?> redefining,
                    final ProtectionDomain domain,
                    final byte[] bytes) {
                return dispatch(null, loader, className, redefining, domain, bytes);
            }

            @Override
            public byte[] transform(
                    final Module module,
                    final ClassLoader loader,
                    final String className,
                    final Class<?> redefining,
                    final ProtectionDomain domain,
                    final byte[] bytes) {
                return dispatch(module, loader, className, redefining, domain, bytes);
            }
        };

        private Lane(final Instrumentation delegate, final boolean canRetransform) {
            this.delegate = delegate;
            this.canRetransform = canRetransform;
        }

        private void add(final Entry entry) {
            synchronized (mutationLock) {
                if (!registeredWithDelegate) {
                    delegate.addTransformer(laneTransformer, canRetransform);
                    registeredWithDelegate = true;
                }
                if (entry.targets != null) {
                    for (final String target : entry.targets) {
                        exactByName.compute(target, (key, existing) -> appendSorted(existing, entry));
                    }
                }
                if (entry.prefixes != null) {
                    for (final String prefix : entry.prefixes) {
                        prefixByPackage.compute(prefix, (key, existing) -> appendSorted(existing, entry));
                    }
                    rebuildPrefixIndexLocked();
                }
                if (entry.targets == null && entry.prefixes == null) {
                    wildcards = appendSorted(wildcards, entry);
                }
                allEntries = appendSorted(allEntries, entry);
            }
        }

        private Entry findLatest(final ClassFileTransformer transformer) {
            final Entry[] snapshot = allEntries;
            for (int i = snapshot.length - 1; i >= 0; i--) {
                final Entry candidate = snapshot[i];
                if (candidate.active && candidate.original == transformer) {
                    return candidate;
                }
            }
            return null;
        }

        private boolean removeEntry(final Entry entry, final boolean unregisterLaneIfEmpty) {
            synchronized (mutationLock) {
                if (!entry.active) {
                    return false;
                }
                entry.active = false;
                if (entry.targets != null) {
                    for (final String target : entry.targets) {
                        exactByName.computeIfPresent(target, (key, existing) -> removeFromArray(existing, entry));
                    }
                }
                if (entry.prefixes != null) {
                    for (final String prefix : entry.prefixes) {
                        prefixByPackage.computeIfPresent(prefix, (key, existing) -> removeFromArray(existing, entry));
                    }
                    rebuildPrefixIndexLocked();
                }
                if (entry.targets == null && entry.prefixes == null) {
                    wildcards = removeOrEmpty(wildcards, entry);
                }
                allEntries = removeOrEmpty(allEntries, entry);
                if (unregisterLaneIfEmpty && allEntries.length == 0 && registeredWithDelegate) {
                    registeredWithDelegate = false;
                    delegate.removeTransformer(laneTransformer);
                }
                return true;
            }
        }

        private void rebuildPrefixIndexLocked() {
            if (prefixByPackage.isEmpty()) {
                prefixIndex = PrefixIndex.EMPTY;
                return;
            }
            final Set<String> firstSegments = new LinkedHashSet<>();
            final Set<Integer> slashCounts = new LinkedHashSet<>();
            for (final String prefix : prefixByPackage.keySet()) {
                final int firstSlash = prefix.indexOf('/');
                if (firstSlash >= 0) {
                    firstSegments.add(prefix.substring(0, firstSlash + 1));
                }
                int slashes = 0;
                for (int i = 0; i < prefix.length(); i++) {
                    if (prefix.charAt(i) == '/') {
                        slashes++;
                    }
                }
                if (slashes > 0) {
                    slashCounts.add(slashes);
                }
            }
            final int[] sortedSlashes = new int[slashCounts.size()];
            int idx = 0;
            for (final Integer count : slashCounts) {
                sortedSlashes[idx++] = count;
            }
            Arrays.sort(sortedSlashes);
            prefixIndex = new PrefixIndex(firstSegments.toArray(String[]::new), sortedSlashes);
        }

        private Entry[] lookupPrefixes(final String className) {
            if (className == null) {
                return null;
            }
            final PrefixIndex index = prefixIndex;
            final String[] firstSegments = index.firstSegments;
            if (firstSegments.length == 0 || !matchesAnyFirstSegment(className, firstSegments)) {
                return null;
            }
            Entry[] matched = null;
            final int[] slashCounts = index.slashCounts;
            final int maxTargetSlashes = slashCounts[slashCounts.length - 1];
            int slashCount = 0;
            int targetIdx = 0;
            final int len = className.length();
            for (int i = 0; i < len; i++) {
                if (className.charAt(i) == '/') {
                    slashCount++;
                    if (slashCount == slashCounts[targetIdx]) {
                        final Entry[] bucket = prefixByPackage.get(className.substring(0, i + 1));
                        if (bucket != null && bucket.length > 0) {
                            matched = matched == null ? bucket : mergeSortedDeduplicated(matched, bucket);
                        }
                        targetIdx++;
                        if (targetIdx == slashCounts.length) {
                            break;
                        }
                    } else if (slashCount > maxTargetSlashes) {
                        break;
                    }
                }
            }
            return matched;
        }

        private static boolean matchesAnyFirstSegment(final String className, final String[] firstSegments) {
            for (final String segment : firstSegments) {
                if (className.startsWith(segment)) {
                    return true;
                }
            }
            return false;
        }

        private static Entry[] mergeSortedDeduplicated(final Entry[] left, final Entry[] right) {
            final Entry[] merged = new Entry[left.length + right.length];
            int li = 0;
            int ri = 0;
            int out = 0;
            long lastSeq = -1L;
            while (li < left.length && ri < right.length) {
                final Entry next = left[li].sequence <= right[ri].sequence ? left[li++] : right[ri++];
                if (next.sequence != lastSeq) {
                    merged[out++] = next;
                    lastSeq = next.sequence;
                }
            }
            while (li < left.length) {
                final Entry next = left[li++];
                if (next.sequence != lastSeq) {
                    merged[out++] = next;
                    lastSeq = next.sequence;
                }
            }
            while (ri < right.length) {
                final Entry next = right[ri++];
                if (next.sequence != lastSeq) {
                    merged[out++] = next;
                    lastSeq = next.sequence;
                }
            }
            return out == merged.length ? merged : Arrays.copyOf(merged, out);
        }

        private byte[] dispatch(
                final Module module,
                final ClassLoader loader,
                final String className,
                final Class<?> redefining,
                final ProtectionDomain domain,
                final byte[] bytes) {
            final Entry[] exact = className == null ? null : exactByName.get(className);
            final Entry[] prefix = lookupPrefixes(className);
            final Entry[] wild = wildcards;
            final boolean hasExact = exact != null && exact.length > 0;
            final boolean hasPrefix = prefix != null && prefix.length > 0;
            final boolean hasWild = wild.length > 0;
            if (!hasExact && !hasPrefix && !hasWild) {
                return null;
            }

            byte[] current = bytes;
            boolean modified = false;

            if (hasExact && !hasPrefix && !hasWild) {
                for (final Entry entry : exact) {
                    final byte[] next = invokeEntry(entry, module, loader, className, redefining, domain, current);
                    if (next != null) {
                        current = next;
                        modified = true;
                    }
                }
            } else if (!hasExact && hasPrefix && !hasWild) {
                for (final Entry entry : prefix) {
                    final byte[] next = invokeEntry(entry, module, loader, className, redefining, domain, current);
                    if (next != null) {
                        current = next;
                        modified = true;
                    }
                }
            } else if (!hasExact && !hasPrefix) {
                for (final Entry entry : wild) {
                    final byte[] next = invokeEntry(entry, module, loader, className, redefining, domain, current);
                    if (next != null) {
                        current = next;
                        modified = true;
                    }
                }
            } else {
                // Multi-pointer merge preserves global registration order with zero allocations and deduplicates
                // entries that match both exact and prefix routes.
                final Entry[] a = hasExact ? exact : EMPTY;
                final Entry[] b = hasPrefix ? prefix : EMPTY;
                final Entry[] c = hasWild ? wild : EMPTY;
                int ai = 0;
                int bi = 0;
                int ci = 0;
                long lastSequence = -1L;
                while (ai < a.length || bi < b.length || ci < c.length) {
                    final long aSeq = ai < a.length ? a[ai].sequence : Long.MAX_VALUE;
                    final long bSeq = bi < b.length ? b[bi].sequence : Long.MAX_VALUE;
                    final long cSeq = ci < c.length ? c[ci].sequence : Long.MAX_VALUE;
                    final Entry nextEntry;
                    if (aSeq <= bSeq && aSeq <= cSeq) {
                        nextEntry = a[ai++];
                    } else if (bSeq <= cSeq) {
                        nextEntry = b[bi++];
                    } else {
                        nextEntry = c[ci++];
                    }
                    if (nextEntry.sequence == lastSequence) {
                        continue;
                    }
                    lastSequence = nextEntry.sequence;
                    final byte[] next = invokeEntry(nextEntry, module, loader, className, redefining, domain, current);
                    if (next != null) {
                        current = next;
                        modified = true;
                    }
                }
            }
            return modified ? current : null;
        }

        private byte[] invokeEntry(
                final Entry entry,
                final Module module,
                final ClassLoader loader,
                final String className,
                final Class<?> redefining,
                final ProtectionDomain domain,
                final byte[] current) {
            if (!entry.active || entry.pendingBatch) {
                return null;
            }
            byte[] transformed = null;
            try {
                transformed = entry.original.transform(module, loader, className, redefining, domain, current);
            } catch (Throwable failure) {
                FatalErrors.rethrowIfFatal(failure);
                if (entry.reported.add(String.valueOf(className))) {
                    RuntimeDiagnostics.error(
                            "bootstrap",
                            "Turboism transformer failed: " + entry.hookId + " class=" + className,
                            failure);
                }
            }
            maybeAutoDeregister(entry, loader, className, redefining);
            return transformed;
        }

        private void maybeAutoDeregister(
                final Entry entry, final ClassLoader loader, final String className, final Class<?> redefining) {
            if (canRetransform
                    || redefining != null
                    || className == null
                    || entry.remainingTargets == null
                    || !entry.active) {
                return;
            }
            if (entry.targeted != null && !entry.targeted.matchesExpectedLoader(loader)) {
                return;
            }
            if (entry.remainingTargets.remove(className) && entry.remainingTargets.isEmpty()) {
                // Never call delegate.removeTransformer inside a transform callback.
                removeEntry(entry, false);
            }
        }

        private static Entry[] appendSorted(final Entry[] existing, final Entry entry) {
            if (existing == null || existing.length == 0) {
                return new Entry[] {entry};
            }
            final Entry[] grown = Arrays.copyOf(existing, existing.length + 1);
            grown[existing.length] = entry;
            return grown;
        }

        private static Entry[] removeFromArray(final Entry[] existing, final Entry target) {
            final Entry[] shrunk = removeOrEmpty(existing, target);
            return shrunk.length == 0 ? null : shrunk;
        }

        private static Entry[] removeOrEmpty(final Entry[] existing, final Entry target) {
            if (existing == null || existing.length == 0) {
                return EMPTY;
            }
            int found = -1;
            for (int i = 0; i < existing.length; i++) {
                if (existing[i] == target) {
                    found = i;
                    break;
                }
            }
            if (found < 0) {
                return existing;
            }
            if (existing.length == 1) {
                return EMPTY;
            }
            final Entry[] shrunk = new Entry[existing.length - 1];
            System.arraycopy(existing, 0, shrunk, 0, found);
            System.arraycopy(existing, found + 1, shrunk, found, existing.length - found - 1);
            return shrunk;
        }
    }

    private static final class Entry {
        private final long sequence;
        private final ClassFileTransformer original;
        private final String hookId;
        private final Set<String> reported;
        private final boolean canRetransform;
        private final TargetedClassFileTransformer targeted;
        private final Set<String> targets;
        private final Set<String> prefixes;
        private final Set<String> remainingTargets;
        private volatile boolean active = true;
        private volatile boolean pendingBatch;

        private Entry(
                final long sequence,
                final ClassFileTransformer original,
                final String hookId,
                final Set<String> reported,
                final boolean canRetransform,
                final TargetedClassFileTransformer targeted,
                final Set<String> targets,
                final Set<String> prefixes) {
            this.sequence = sequence;
            this.original = original;
            this.hookId = hookId;
            this.reported = reported;
            this.canRetransform = canRetransform;
            this.targeted = targeted;
            this.targets = targets;
            this.prefixes = prefixes;
            if (!canRetransform && targets != null && prefixes == null) {
                final Set<String> remaining = ConcurrentHashMap.newKeySet(targets.size());
                remaining.addAll(targets);
                this.remainingTargets = remaining;
            } else {
                this.remainingTargets = null;
            }
        }
    }

    /** Direct delegating {@link Instrumentation} wrapper avoiding reflective proxy dispatch. */
    private static final class ReportingInstrumentation
            implements Instrumentation, dev.turboism.adapter.cubism.optimization.LoadedClassIndex.SnapshotAware {
        private final Instrumentation delegate;
        private final Multiplexer multiplexer;
        private final String hookId;
        private final Set<String> reported;
        private final LoadedClassSnapshot loadedClasses;
        private final LoadedBytesCache captureCache;

        private ReportingInstrumentation(
                final Instrumentation delegate,
                final Multiplexer multiplexer,
                final String hookId,
                final Set<String> reported,
                final LoadedClassSnapshot loadedClasses,
                final LoadedBytesCache captureCache) {
            this.delegate = delegate;
            this.multiplexer = multiplexer;
            this.hookId = hookId;
            this.reported = reported;
            this.loadedClasses = loadedClasses;
            this.captureCache = captureCache;
        }

        @Override
        public dev.turboism.adapter.cubism.optimization.LoadedClassIndex sharedLoadedClassIndex() {
            return loadedClasses == null ? null : loadedClasses.sharedIfActive();
        }

        private void addTargetedTransformer(
                final ClassFileTransformer transformer,
                final boolean canRetransform,
                final Set<String> targetInternalNames) {
            final Entry entry = multiplexer.add(transformer, canRetransform, hookId, reported, targetInternalNames);
            markPendingOrInvalidateCache(entry);
        }

        private void captureLoadedBytesRaw(
                final ClassFileTransformer observer, final Class<?>[] classes, final String removalFailureMessage)
                throws UnmodifiableClassException {
            multiplexer.add(observer, true, hookId, reported, null);
            try {
                delegate.retransformClasses(classes);
            } finally {
                if (multiplexer.remove(observer, true) == null && removalFailureMessage != null) {
                    throw new IllegalStateException(removalFailureMessage);
                }
            }
        }

        private void markPendingOrInvalidateCache(final Entry entry) {
            if (entry != null && entry.canRetransform) {
                final List<Entry> pending = BATCH_PREPARE_ENTRIES.get();
                if (pending != null) {
                    entry.pendingBatch = true;
                    pending.add(entry);
                    return;
                }
            }
            invalidateCacheForRetransformEntry(entry);
        }

        private void invalidateCacheForRetransformEntry(final Entry entry) {
            if (captureCache == null || entry == null || !entry.canRetransform) {
                return;
            }
            if (entry.targets != null && entry.prefixes == null) {
                captureCache.invalidateInternalNames(entry.targets);
            } else {
                captureCache.invalidateAll();
            }
        }

        @Override
        public void addTransformer(final ClassFileTransformer transformer, final boolean canRetransform) {
            final Entry entry = multiplexer.add(transformer, canRetransform, hookId, reported, null);
            markPendingOrInvalidateCache(entry);
        }

        @Override
        public void addTransformer(final ClassFileTransformer transformer) {
            addTransformer(transformer, false);
        }

        @Override
        public boolean removeTransformer(final ClassFileTransformer transformer) {
            final Entry removed = multiplexer.remove(transformer, true);
            if (removed != null) {
                invalidateCacheForRetransformEntry(removed);
                return true;
            }
            return delegate.removeTransformer(transformer);
        }

        @Override
        public boolean isRetransformClassesSupported() {
            return delegate.isRetransformClassesSupported();
        }

        @Override
        public void retransformClasses(final Class<?>... classes) throws UnmodifiableClassException {
            if (WeaveDeferral.isDirectRetransformForbidden()) {
                throw new IllegalStateException(
                        "Direct retransformClasses is forbidden during deferred binding; register a DeferredWeave instead: "
                                + hookId);
            }
            if (captureCache != null) {
                captureCache.invalidate(classes);
            }
            delegate.retransformClasses(classes);
        }

        @Override
        public boolean isRedefineClassesSupported() {
            return delegate.isRedefineClassesSupported();
        }

        @Override
        public void redefineClasses(final ClassDefinition... definitions)
                throws ClassNotFoundException, UnmodifiableClassException {
            if (captureCache != null && definitions != null) {
                for (final ClassDefinition definition : definitions) {
                    if (definition != null) {
                        captureCache.invalidate(definition.getDefinitionClass());
                    }
                }
            }
            delegate.redefineClasses(definitions);
        }

        @Override
        public boolean isModifiableClass(final Class<?> theClass) {
            return delegate.isModifiableClass(theClass);
        }

        @Override
        public Class<?>[] getAllLoadedClasses() {
            return delegate.getAllLoadedClasses();
        }

        @Override
        public Class<?>[] getInitiatedClasses(final ClassLoader loader) {
            return delegate.getInitiatedClasses(loader);
        }

        @Override
        public long getObjectSize(final Object objectToSize) {
            return delegate.getObjectSize(objectToSize);
        }

        @Override
        public void appendToBootstrapClassLoaderSearch(final JarFile jarfile) {
            delegate.appendToBootstrapClassLoaderSearch(jarfile);
        }

        @Override
        public void appendToSystemClassLoaderSearch(final JarFile jarfile) {
            delegate.appendToSystemClassLoaderSearch(jarfile);
        }

        @Override
        public boolean isNativeMethodPrefixSupported() {
            return delegate.isNativeMethodPrefixSupported();
        }

        @Override
        public void setNativeMethodPrefix(final ClassFileTransformer transformer, final String prefix) {
            multiplexer.setNativeMethodPrefix(transformer, prefix);
        }

        @Override
        public void redefineModule(
                final Module module,
                final Set<Module> extraReads,
                final Map<String, Set<Module>> extraExports,
                final Map<String, Set<Module>> extraOpens,
                final Set<Class<?>> extraUses,
                final Map<Class<?>, List<Class<?>>> extraProvides) {
            delegate.redefineModule(module, extraReads, extraExports, extraOpens, extraUses, extraProvides);
        }

        @Override
        public boolean isModifiableModule(final Module module) {
            return delegate.isModifiableModule(module);
        }
    }
}
