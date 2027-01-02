package dev.turboism.bootstrap.weave;

import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Phase-scoped cache of captured loaded classfile bytes so repeated verification captures of the
 * same unmodified class during one install phase avoid redundant {@code retransformClasses}
 * safepoints.
 *
 * <p>Entries are defensively cloned on both write and read so callers cannot mutate cached bytes.
 * Any retransformation, redefinition, or retransform-lane transformer mutation targeting a cached
 * class invalidates the affected entries, and {@link #endPhase()} clears all references when the
 * install phase ends.</p>
 */
public final class LoadedBytesCache {

    /** Creates an active phase-scoped loaded-classfile bytes cache. */
    public LoadedBytesCache() {}

    private final ConcurrentHashMap<Class<?>, byte[]> entries = new ConcurrentHashMap<>();
    private volatile boolean active = true;

    /**
     * Returns a defensive copy of cached bytes for {@code type}, or {@code null} on a miss or
     * after the install phase has ended.
     *
     * @param type the loaded class to look up
     * @return cloned classfile bytes, or {@code null}
     */
    byte[] get(final Class<?> type) {
        if (!active || type == null) {
            return null;
        }
        final byte[] cached = entries.get(type);
        return cached == null ? null : cached.clone();
    }

    /**
     * Stores a defensive copy of {@code bytes} for {@code type} while the install phase is active.
     *
     * @param type the loaded class whose bytes were captured
     * @param bytes the captured classfile bytes
     */
    void put(final Class<?> type, final byte[] bytes) {
        if (!active || type == null || bytes == null) {
            return;
        }
        entries.put(type, bytes.clone());
        if (!active) {
            entries.clear();
        }
    }

    /**
     * Invalidates cached bytes for the specified classes.
     *
     * @param types the classes whose definitions may have changed
     */
    void invalidate(final Class<?>... types) {
        if (types == null) {
            return;
        }
        for (final Class<?> type : types) {
            if (type != null) {
                entries.remove(type);
            }
        }
    }

    /**
     * Invalidates cached bytes for any class whose JVM internal name is in {@code internalNames}.
     *
     * @param internalNames slash-separated internal class names affected by a transformer change
     */
    void invalidateInternalNames(final Set<String> internalNames) {
        if (internalNames == null || internalNames.isEmpty() || entries.isEmpty()) {
            return;
        }
        for (final Class<?> type : entries.keySet()) {
            if (internalNames.contains(type.getName().replace('.', '/'))) {
                entries.remove(type);
            }
        }
    }

    /** Invalidates every cached entry. */
    void invalidateAll() {
        entries.clear();
    }

    /** Ends the phase and releases all cached class references and byte arrays for GC. */
    public void endPhase() {
        active = false;
        entries.clear();
    }

    boolean isActive() {
        return active;
    }
}
