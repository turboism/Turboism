package dev.turboism.bootstrap.weave;

import dev.turboism.adapter.cubism.optimization.ReviewedMethodShape;
import dev.turboism.adapter.cubism.optimization.TargetedClassFileTransformer;
import dev.turboism.core.runtime.work.FatalErrors;
import dev.turboism.runtime.log.RuntimeDiagnostics;
import java.lang.instrument.ClassFileTransformer;
import java.lang.instrument.Instrumentation;
import java.security.ProtectionDomain;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

/** Single JVM transformer lane (either {@code canRetransform = false} or {@code true}). */
final class TransformerLane {
    private static final Entry[] EMPTY = new Entry[0];

    private final Instrumentation delegate;
    private final boolean canRetransform;
    private final Object mutationLock = new Object();
    private final ConcurrentHashMap<String, Entry[]> exactByName = new ConcurrentHashMap<>();
    private final Map<String, Entry[]> prefixByPackage = new LinkedHashMap<>();
    private volatile PrefixTrieNode prefixRoot = PrefixTrieNode.EMPTY;
    volatile Entry[] wildcards = EMPTY;
    volatile Entry[] allEntries = EMPTY;
    private boolean registeredWithDelegate;

    /**
     * Immutable compressed prefix-trie node keyed by slash-terminated package segment runs.
     *
     * <p>{@code effectiveEntries} pre-merges and deduplicates all entries matching this node
     * and every ancestor prefix in global {@code sequence} order, so hot-path lookups allocate
     * zero objects even on multi-level nested prefix matches.</p>
     */
    private static final class PrefixTrieNode {
        private static final PrefixTrieNode[] EMPTY_CHILDREN = new PrefixTrieNode[0];
        private static final PrefixTrieNode EMPTY = new PrefixTrieNode("", '\0', null, EMPTY_CHILDREN);

        private final String edge;
        private final char firstChar;
        private final Entry[] effectiveEntries;
        private final PrefixTrieNode[] children;

        private PrefixTrieNode(
                final String edge,
                final char firstChar,
                final Entry[] effectiveEntries,
                final PrefixTrieNode[] children) {
            this.edge = edge;
            this.firstChar = firstChar;
            this.effectiveEntries = effectiveEntries;
            this.children = children;
        }
    }

    private static final class TrieBuilderNode {
        private final Map<String, TrieBuilderNode> children = new LinkedHashMap<>();
        private Entry[] ownEntries;
    }

    final ClassFileTransformer laneTransformer = new ClassFileTransformer() {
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

    TransformerLane(final Instrumentation delegate, final boolean canRetransform) {
        this.delegate = delegate;
        this.canRetransform = canRetransform;
    }

    void add(final Entry entry) {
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

    Entry findLatest(final ClassFileTransformer transformer) {
        final Entry[] snapshot = allEntries;
        for (int i = snapshot.length - 1; i >= 0; i--) {
            final Entry candidate = snapshot[i];
            if (candidate.active && candidate.original == transformer) {
                return candidate;
            }
        }
        return null;
    }

    boolean removeEntry(final Entry entry, final boolean unregisterLaneIfEmpty) {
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
            prefixRoot = PrefixTrieNode.EMPTY;
            return;
        }
        final TrieBuilderNode root = new TrieBuilderNode();
        for (final Map.Entry<String, Entry[]> bucket : prefixByPackage.entrySet()) {
            final Entry[] entries = bucket.getValue();
            if (entries == null || entries.length == 0) {
                continue;
            }
            final String prefix = bucket.getKey();
            TrieBuilderNode current = root;
            int pos = 0;
            final int len = prefix.length();
            while (pos < len) {
                final int slash = prefix.indexOf('/', pos);
                final int nextPos = slash >= 0 ? slash + 1 : len;
                final String segment = prefix.substring(pos, nextPos);
                current = current.children.computeIfAbsent(segment, ignored -> new TrieBuilderNode());
                pos = nextPos;
            }
            current.ownEntries =
                    current.ownEntries == null ? entries : mergeSortedDeduplicated(current.ownEntries, entries);
        }
        prefixRoot = freezeTrieNode("", root, null);
    }

    private static PrefixTrieNode freezeTrieNode(
            final String edge, final TrieBuilderNode builder, final Entry[] inheritedEntries) {
        final Entry[] effective;
        if (builder.ownEntries == null) {
            effective = inheritedEntries;
        } else if (inheritedEntries == null) {
            effective = builder.ownEntries;
        } else {
            effective = mergeSortedDeduplicated(inheritedEntries, builder.ownEntries);
        }
        final PrefixTrieNode[] frozenChildren;
        if (builder.children.isEmpty()) {
            frozenChildren = PrefixTrieNode.EMPTY_CHILDREN;
        } else {
            frozenChildren = new PrefixTrieNode[builder.children.size()];
            int idx = 0;
            for (final Map.Entry<String, TrieBuilderNode> childEntry : builder.children.entrySet()) {
                final StringBuilder compressedEdge = new StringBuilder(childEntry.getKey());
                TrieBuilderNode cursor = childEntry.getValue();
                while (cursor.ownEntries == null && cursor.children.size() == 1) {
                    final Map.Entry<String, TrieBuilderNode> only =
                            cursor.children.entrySet().iterator().next();
                    compressedEdge.append(only.getKey());
                    cursor = only.getValue();
                }
                final String childEdge = compressedEdge.toString();
                frozenChildren[idx++] = freezeTrieNode(childEdge, cursor, effective);
            }
        }
        final char firstChar = edge.isEmpty() ? '\0' : edge.charAt(0);
        return new PrefixTrieNode(edge, firstChar, effective, frozenChildren);
    }

    private Entry[] lookupPrefixes(final String className) {
        if (className == null) {
            return null;
        }
        PrefixTrieNode node = prefixRoot;
        PrefixTrieNode[] children = node.children;
        if (children.length == 0) {
            return null;
        }
        Entry[] matched = node.effectiveEntries;
        int offset = 0;
        final int len = className.length();
        while (children.length > 0 && offset < len) {
            final char nextChar = className.charAt(offset);
            PrefixTrieNode matchedChild = null;
            for (int i = 0; i < children.length; i++) {
                final PrefixTrieNode candidate = children[i];
                if (candidate.firstChar == nextChar
                        && className.regionMatches(offset, candidate.edge, 0, candidate.edge.length())) {
                    matchedChild = candidate;
                    break;
                }
            }
            if (matchedChild == null) {
                break;
            }
            offset += matchedChild.edge.length();
            node = matchedChild;
            if (node.effectiveEntries != null) {
                matched = node.effectiveEntries;
            }
            children = node.children;
        }
        return matched;
    }

    private static Entry[] mergeSortedDeduplicated(final Entry[] left, final Entry[] right) {
        final Entry[] merged = new Entry[left.length + right.length];
        int li = 0;
        int ri = 0;
        int out = 0;
        long lastSeq = -1L;
        while (li < left.length || ri < right.length) {
            final Entry next;
            if (ri >= right.length || (li < left.length && left[li].sequence <= right[ri].sequence)) {
                next = left[li++];
            } else {
                next = right[ri++];
            }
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

        final Entry[] single = hasExact && !hasPrefix && !hasWild
                ? exact
                : (!hasExact && hasPrefix && !hasWild ? prefix : (!hasExact && !hasPrefix ? wild : null));
        final boolean mayChain = single == null || single.length > 1;
        final ReviewedMethodShape.DispatchChainScope chainScope = (mayChain && className != null && bytes != null)
                ? ReviewedMethodShape.beginDispatchChain(className, bytes)
                : null;

        byte[] current = bytes;
        boolean modified = false;
        try {
            if (single != null) {
                for (final Entry entry : single) {
                    final byte[] next = invokeEntry(entry, module, loader, className, redefining, domain, current);
                    if (next != null) {
                        current = next;
                        modified = true;
                        if (chainScope != null) {
                            chainScope.advance(current);
                        }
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
                        if (chainScope != null) {
                            chainScope.advance(current);
                        }
                    }
                }
            }
        } finally {
            if (chainScope != null) {
                chainScope.close();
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
        if (!entry.active || (entry.pendingBatch && redefining != null)) {
            return null;
        }
        byte[] transformed = null;
        try {
            transformed = entry.original.transform(module, loader, className, redefining, domain, current);
        } catch (Throwable failure) {
            FatalErrors.rethrowIfFatal(failure);
            if (entry.reported.add(String.valueOf(className))) {
                RuntimeDiagnostics.error(
                        "bootstrap", "Turboism transformer failed: " + entry.hookId + " class=" + className, failure);
            }
        }
        maybeAutoDeregister(entry, loader, className, redefining);
        return transformed;
    }

    private void maybeAutoDeregister(
            final Entry entry, final ClassLoader loader, final String className, final Class<?> redefining) {
        if (canRetransform || redefining != null || className == null || !entry.active) {
            return;
        }
        if (entry.targets == null && entry.prefixes == null) {
            return;
        }
        if (entry.targeted != null && !entry.targeted.matchesExpectedLoader(loader)) {
            return;
        }
        if (entry.remainingTargets != null && !entry.remainingTargets.isEmpty()) {
            entry.remainingTargets.remove(className);
            if (!entry.remainingTargets.isEmpty()) {
                return;
            }
        }
        if (entry.prefixes != null && (entry.targeted == null || !entry.targeted.isPrefixWorkComplete(loader))) {
            return;
        }
        // Never call delegate.removeTransformer inside a transform callback.
        removeEntry(entry, false);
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

    static final class Entry {
        final long sequence;
        private final ClassFileTransformer original;
        private final String hookId;
        private final Set<String> reported;
        final boolean canRetransform;
        private final TargetedClassFileTransformer targeted;
        final Set<String> targets;
        final Set<String> prefixes;
        private final Set<String> remainingTargets;
        private volatile boolean active = true;
        volatile boolean pendingBatch;

        Entry(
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
            if (!canRetransform && targets != null) {
                final Set<String> remaining = ConcurrentHashMap.newKeySet(targets.size());
                remaining.addAll(targets);
                this.remainingTargets = remaining;
            } else {
                this.remainingTargets = null;
            }
        }
    }
}
