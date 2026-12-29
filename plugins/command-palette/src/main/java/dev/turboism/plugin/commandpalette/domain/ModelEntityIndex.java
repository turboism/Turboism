package dev.turboism.plugin.commandpalette.domain;

import dev.turboism.sdk.plugin.PluginContext;
import java.util.List;
import java.util.Objects;

/**
 * Event-driven, lazy cache of active model entities for the Command Palette.
 *
 * <p>Stores only immutable {@link CommandMatcher.Entry} value records — never host model, document,
 * or Swing references. Refreshes on demand only when marked dirty by lifecycle events or when the
 * palette opens after invalidation, with zero timers or background polling threads.
 */
public final class ModelEntityIndex {

    private final Object lock = new Object();
    private volatile boolean dirty = true;
    private volatile CommandCatalog.ModelEntitySnapshot cached = CommandCatalog.ModelEntitySnapshot.NO_MODEL;

    /** Marks the cached index dirty so the next read refreshes from the active document. */
    public void invalidate() {
        dirty = true;
    }

    /** Clears all cached entries and resets active-model status (called on document close or teardown). */
    public void clear() {
        synchronized (lock) {
            cached = CommandCatalog.ModelEntitySnapshot.NO_MODEL;
            dirty = true;
        }
    }

    /**
     * Reports whether the index will rebuild on the next {@link #entries(PluginContext)} call.
     *
     * @return {@code true} if dirty
     */
    public boolean isDirty() {
        return dirty;
    }

    /** Returns the last cached active-model availability status without querying host services. */
    CommandCatalog.ModelEntityStatus status() {
        return cached.status();
    }

    /**
     * Reports whether the last cached snapshot observed an active modeling document.
     *
     * @return {@code true} if an active model was observed
     */
    public boolean hasActiveModel() {
        return cached.hasActiveModel();
    }

    /**
     * Returns the current model entity entries, rebuilding from {@code context} only when dirty.
     *
     * @param context plugin context used to query model objects and parameters
     * @return immutable list of model entity palette entries
     */
    public List<CommandMatcher.Entry> entries(final PluginContext context) {
        return snapshot(context).entries();
    }

    /**
     * Returns the current model entity snapshot, rebuilding from {@code context} only when dirty.
     *
     * @param context plugin context used to query model objects and parameters
     * @return immutable snapshot of model entity entries and active-model availability
     */
    CommandCatalog.ModelEntitySnapshot snapshot(final PluginContext context) {
        Objects.requireNonNull(context, "context");
        if (!dirty) {
            return cached;
        }
        synchronized (lock) {
            if (!dirty) {
                return cached;
            }
            final CommandCatalog.ModelEntitySnapshot rebuilt = CommandCatalog.modelEntitySnapshot(context);
            cached = rebuilt;
            dirty = false;
            return rebuilt;
        }
    }
}
