package dev.turboism.adapter.cubism.optimization.warpdeform.support;

import java.lang.ref.WeakReference;
import java.util.Collection;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Set;

/**
 * Weak-reference, array-comparison, and selection-draw state utilities for warp-deformer caches.
 */
public final class TopologyAndElisionSupport {

    private static final long HASH_PRIME = 31L;
    private static final long NULL_SENTINEL_HASH = 17L;

    private TopologyAndElisionSupport() {}

    /**
     * Dereferences a nullable {@link WeakReference}.
     *
     * @param <T> referent type
     * @param ref weak reference or {@code null}
     * @return referent or {@code null}
     */
    public static <T> T deref(final WeakReference<T> ref) {
        return ref == null ? null : ref.get();
    }

    /**
     * Wraps a nullable target in a {@link WeakReference}.
     *
     * @param <T> referent type
     * @param target referent or {@code null}
     * @return weak reference or {@code null}
     */
    public static <T> WeakReference<T> toWeakRef(final T target) {
        return target == null ? null : new WeakReference<>(target);
    }

    /**
     * Reuses {@code existing} when it still references {@code target}, otherwise allocates a new reference.
     *
     * @param <T> referent type
     * @param existing prior weak reference or {@code null}
     * @param target desired referent or {@code null}
     * @return updated weak reference or {@code null}
     */
    public static <T> WeakReference<T> updateWeakRef(final WeakReference<T> existing, final T target) {
        if (target == null) {
            return null;
        }
        if (existing != null && existing.get() == target) {
            return existing;
        }
        return new WeakReference<>(target);
    }

    /**
     * Checks whether {@code ref} references {@code current} by object identity.
     *
     * @param ref weak reference or {@code null}
     * @param current candidate object
     * @return {@code true} when identities match
     */
    public static boolean matchesWeakRef(final WeakReference<?> ref, final Object current) {
        if (ref == null) {
            return current == null;
        }
        final Object recorded = ref.get();
        return recorded != null && recorded == current;
    }

    /**
     * Checks whether all elements of {@code refs} still have live referents.
     *
     * @param refs array of weak references
     * @return {@code true} when every reference is non-null and alive
     */
    public static boolean allReferentsAlive(final WeakReference<Object>[] refs) {
        for (final WeakReference<Object> ref : refs) {
            if (ref == null || ref.get() == null) {
                return false;
            }
        }
        return true;
    }

    /**
     * Allocates a typed array of {@link WeakReference} slots.
     *
     * @param length array length
     * @return newly allocated weak-reference array
     */
    // Java forbids generic array creation; array slots only store WeakReference<Object> entries.
    @SuppressWarnings("unchecked")
    public static WeakReference<Object>[] newWeakArray(final int length) {
        return (WeakReference<Object>[]) new WeakReference<?>[length];
    }

    /**
     * Copies {@code source} into {@code target} when lengths match, or allocates a new array.
     *
     * @param source source float array or {@code null}
     * @param target reusable target buffer or {@code null}
     * @return copied float array or {@code null}
     */
    public static float[] copyFloatsInto(final float[] source, final float[] target) {
        if (source == null) {
            return null;
        }
        final float[] out = target != null && target.length == source.length ? target : new float[source.length];
        System.arraycopy(source, 0, out, 0, source.length);
        return out;
    }

    /**
     * Copies {@code source} into {@code target} when lengths match, or allocates a new array.
     *
     * @param source source long array or {@code null}
     * @param target reusable target buffer or {@code null}
     * @return copied long array or {@code null}
     */
    public static long[] copyLongsInto(final long[] source, final long[] target) {
        if (source == null) {
            return null;
        }
        final long[] out = target != null && target.length == source.length ? target : new long[source.length];
        System.arraycopy(source, 0, out, 0, source.length);
        return out;
    }

    /**
     * Compares two float arrays using raw IEEE-754 bit patterns.
     *
     * @param first first float array
     * @param second second float array
     * @return {@code true} when lengths and all raw float bits match
     */
    public static boolean floatArraysRawEqual(final float[] first, final float[] second) {
        if (first == second) {
            return true;
        }
        if (first == null || second == null || first.length != second.length) {
            return false;
        }
        for (int i = 0; i < first.length; i++) {
            if (Float.floatToRawIntBits(first[i]) != Float.floatToRawIntBits(second[i])) {
                return false;
            }
        }
        return true;
    }

    /**
     * Converts a raw {@link List} into an identity-keyed {@link Set}.
     *
     * @param rawList candidate list object
     * @return identity set of non-null elements, or empty set
     */
    public static Set<Object> toIdentitySet(final Object rawList) {
        if (!(rawList instanceof List<?> list) || list.isEmpty()) {
            return Set.of();
        }
        final IdentityHashMap<Object, Boolean> map = new IdentityHashMap<>(list.size());
        for (final Object item : list) {
            if (item != null) {
                map.put(item, Boolean.TRUE);
            }
        }
        return map.keySet();
    }

    /**
     * Computes an order-sensitive identity hash for a raw {@link List}.
     *
     * @param raw candidate list object
     * @return identity hash code
     */
    public static long listIdentityHash(final Object raw) {
        if (!(raw instanceof List<?> list)) {
            return NULL_SENTINEL_HASH;
        }
        long hash = list.size();
        for (int i = 0; i < list.size(); i++) {
            hash = hash * HASH_PRIME + System.identityHashCode(list.get(i));
        }
        return hash;
    }

    /** Tracks volatile scene-graph entities added during a selection-draw pass. */
    public static class SelectionDrawState {

        /** Entities present in {@code willRender} before the pass started. */
        public final IdentityHashMap<Object, Boolean> preWillRender = new IdentityHashMap<>();

        /** Weak reference to the last rendered model. */
        public WeakReference<Object> lastModelRef;

        /** Weak reference to the last rendered action pack. */
        public WeakReference<Object> lastActionPackRef;

        /** Last committed selection-draw signature. */
        public long lastSig;

        /** Volatile entities added during the last recorded pass. */
        public WeakReference<Object>[] volatileEntityRefs;

        /** Whether the recorded state is valid for elision. */
        public boolean valid;

        /** Pending model for an in-flight pass. */
        public Object pendingModel;

        /** Pending action pack for an in-flight pass. */
        public Object pendingActionPack;

        /** Pending scene graph for an in-flight pass. */
        public Object pendingSceneGraph;

        /** Pending immediate drawer for an in-flight pass. */
        public Object pendingImmediateDrawer;

        /** Immediate-drawer signature captured before the pass. */
        public long preImmediateSig;

        /** Whether {@link #preImmediateSig} is valid. */
        public boolean preImmediateKnown;

        /** Pending selection-draw signature. */
        public long pendingSig;

        /** Whether a post-pass recording is pending. */
        public boolean pendingRecord;

        /** Creates an empty selection-draw state tracker. */
        public SelectionDrawState() {}

        /** Clears in-flight pending pass fields. */
        public void clearPending() {
            pendingRecord = false;
            pendingSceneGraph = null;
            pendingImmediateDrawer = null;
            preImmediateKnown = false;
            pendingModel = null;
            pendingActionPack = null;
        }

        /** Invalidates cached selection-draw elision state. */
        public void invalidatePending() {
            preWillRender.clear();
            volatileEntityRefs = null;
            lastModelRef = null;
            lastActionPackRef = null;
            valid = false;
        }

        /**
         * Captures entities present in {@code willRenderRaw} before the pass runs.
         *
         * @param willRenderRaw iterable of scene-graph entities
         */
        public void capturePreWillRender(final Object willRenderRaw) {
            preWillRender.clear();
            if (willRenderRaw instanceof Iterable<?> entities) {
                for (final Object entity : entities) {
                    if (entity != null) {
                        preWillRender.put(entity, Boolean.TRUE);
                    }
                }
            }
        }

        /**
         * Records entities added to {@code willRenderRaw} during the pass.
         *
         * @param willRenderRaw collection of scene-graph entities after the pass
         */
        public void recordAddedVolatiles(final Object willRenderRaw) {
            if (!(willRenderRaw instanceof Collection<?> entities)) {
                volatileEntityRefs = null;
                lastModelRef = null;
                lastActionPackRef = null;
                valid = false;
                preWillRender.clear();
                return;
            }
            int count = 0;
            for (final Object entity : entities) {
                if (entity != null && !preWillRender.containsKey(entity)) {
                    count++;
                }
            }
            final WeakReference<Object>[] added = newWeakArray(count);
            int k = 0;
            for (final Object entity : entities) {
                if (entity != null && !preWillRender.containsKey(entity)) {
                    added[k++] = new WeakReference<>(entity);
                }
            }
            preWillRender.clear();
            this.volatileEntityRefs = added;
            this.lastModelRef = updateWeakRef(this.lastModelRef, pendingModel);
            this.lastActionPackRef = updateWeakRef(this.lastActionPackRef, pendingActionPack);
            this.lastSig = pendingSig;
            this.valid = true;
        }
    }
}
