package dev.turboism.adapter.cubism.temporarydeform;

import dev.turboism.core.reflect.HostSlotRegistry;
import dev.turboism.sdk.plugin.Registration;
import java.util.Objects;
import java.util.WeakHashMap;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicLong;
import java.util.function.BiFunction;

/**
 * Runtime static bridge invoked from the woven {@code CComboBox2#setOnSelected} entry point.
 *
 * <p>Tracks active Turboism selection-listener wrappers per {@code CComboBox2} instance using weak
 * keys so rebuilt or discarded panels are garbage-collected naturally. While a wrapper is active on
 * a combo box, any host re-invocation of {@code setOnSelected} updates the stored original host
 * callback and returns the active Turboism wrapper so custom temporary deform items remain
 * intercepted without losing host callback updates.</p>
 */
public final class TemporaryDeformComboBoxCallbackBridge {

    static final String ON_COMBO_SET_ON_SELECTED_PROPERTY = "turboism.temporary-deform.on-combo-set-selected";

    private static final Object LOCK = new Object();
    private static final WeakHashMap<Object, ComboHookEntry> ENTRIES = new WeakHashMap<>();
    private static final AtomicLong NEXT_GENERATION = new AtomicLong();
    private static final AtomicLong ACTIVE_GENERATION = new AtomicLong();
    private static final OriginalCallbackState INACTIVE_STATE = new OriginalCallbackState(false, false, null);

    private TemporaryDeformComboBoxCallbackBridge() {}

    /**
     * Publishes the loader-neutral {@code CComboBox2#setOnSelected} interception slot into
     * {@link HostSlotRegistry} with generation fencing and returns a {@link Registration} that
     * removes the slot and clears tracked combo entries on teardown.
     *
     * @return registration owning the published host slot lease
     */
    public static Registration install() {
        final long generation =
                NEXT_GENERATION.updateAndGet(previous -> previous == Long.MAX_VALUE ? 1L : previous + 1L);
        if (!ACTIVE_GENERATION.compareAndSet(0L, generation)) {
            throw new IllegalStateException("temporary deform combo box callback bridge is already installed");
        }
        final BiFunction<Object, Object, Object> slot = (comboBox, incomingCallback) -> {
            if (!isGenerationActive(generation)) {
                return incomingCallback;
            }
            return interceptSetOnSelected(comboBox, incomingCallback);
        };
        final HostSlotRegistry.Lease lease;
        try {
            lease = HostSlotRegistry.publish(ON_COMBO_SET_ON_SELECTED_PROPERTY, slot);
        } catch (final RuntimeException | Error failure) {
            // @containment-exempt: resets active generation before propagating publish failure
            ACTIVE_GENERATION.compareAndSet(generation, 0L);
            throw failure;
        }
        final AtomicBoolean closed = new AtomicBoolean();
        return () -> {
            if (!closed.compareAndSet(false, true)) {
                return;
            }
            try {
                ACTIVE_GENERATION.compareAndSet(generation, 0L);
                lease.close();
            } finally {
                synchronized (LOCK) {
                    ENTRIES.clear();
                }
            }
        };
    }

    private static boolean isGenerationActive(final long generation) {
        return generation != 0L && ACTIVE_GENERATION.get() == generation;
    }

    /**
     * Snapshot of the captured host callback state for a wrapped {@code CComboBox2} instance.
     *
     * <p>Distinguishes an explicit host {@code setOnSelected(null)} clear
     * ({@code hasCapturedOriginal == true && callback == null}) from "no original callback
     * recorded" ({@code hasCapturedOriginal == false}).</p>
     *
     * @param active {@code true} if the queried wrapper was actively registered for the combo box
     * @param hasCapturedOriginal {@code true} if an initial or host-updated callback (including an
     *     explicit {@code null} clear) was captured
     * @param callback captured host callback reference, or {@code null}
     */
    public record OriginalCallbackState(boolean active, boolean hasCapturedOriginal, Object callback) {}

    /**
     * Registers or refreshes Turboism's wrapper proxy and initial host callback for
     * {@code comboBox}.
     *
     * @param comboBox host {@code CComboBox2} instance
     * @param wrapperProxy Turboism {@code Function1} wrapper proxy
     * @param initialOriginal original host {@code Function1} callback (may be {@code null})
     */
    public static void registerWrapper(final Object comboBox, final Object wrapperProxy, final Object initialOriginal) {
        Objects.requireNonNull(comboBox, "comboBox");
        Objects.requireNonNull(wrapperProxy, "wrapperProxy");
        synchronized (LOCK) {
            final ComboHookEntry existing = ENTRIES.get(comboBox);
            final boolean hasCaptured;
            final Object original;
            if (initialOriginal != null && initialOriginal != wrapperProxy) {
                hasCaptured = true;
                original = initialOriginal;
            } else if (existing != null) {
                hasCaptured = existing.hasCapturedOriginal;
                original = existing.originalCallback;
            } else {
                hasCaptured = false;
                original = null;
            }
            ENTRIES.put(comboBox, new ComboHookEntry(wrapperProxy, original, hasCaptured));
        }
    }

    /**
     * Returns the latest host callback captured for {@code comboBox} while {@code wrapperProxy} is
     * active, or {@code null} if none is recorded.
     *
     * @param comboBox host {@code CComboBox2} instance
     * @param wrapperProxy active Turboism wrapper proxy
     * @return latest original host callback, or {@code null}
     */
    public static Object currentOriginal(final Object comboBox, final Object wrapperProxy) {
        return currentOriginalState(comboBox, wrapperProxy).callback();
    }

    /**
     * Returns the full captured host callback state for {@code comboBox} while {@code wrapperProxy}
     * is active, distinguishing an explicit host {@code null} clear from no recorded callback.
     *
     * @param comboBox host {@code CComboBox2} instance
     * @param wrapperProxy active Turboism wrapper proxy
     * @return captured callback state snapshot
     */
    public static OriginalCallbackState currentOriginalState(final Object comboBox, final Object wrapperProxy) {
        if (comboBox == null || wrapperProxy == null) {
            return INACTIVE_STATE;
        }
        synchronized (LOCK) {
            final ComboHookEntry entry = ENTRIES.get(comboBox);
            if (entry == null || entry.wrapperProxy != wrapperProxy) {
                return INACTIVE_STATE;
            }
            return new OriginalCallbackState(true, entry.hasCapturedOriginal, entry.originalCallback);
        }
    }

    /**
     * Unregisters {@code wrapperProxy} for {@code comboBox} if still active and returns the latest
     * captured original host callback for restoration.
     *
     * @param comboBox host {@code CComboBox2} instance
     * @param wrapperProxy active Turboism wrapper proxy
     * @return latest original host callback, or {@code null}
     */
    public static Object unregisterWrapper(final Object comboBox, final Object wrapperProxy) {
        return unregisterWrapperState(comboBox, wrapperProxy).callback();
    }

    /**
     * Unregisters {@code wrapperProxy} for {@code comboBox} if still active and returns the full
     * captured host callback state for restoration.
     *
     * @param comboBox host {@code CComboBox2} instance
     * @param wrapperProxy active Turboism wrapper proxy
     * @return captured callback state snapshot
     */
    public static OriginalCallbackState unregisterWrapperState(final Object comboBox, final Object wrapperProxy) {
        if (comboBox == null || wrapperProxy == null) {
            return INACTIVE_STATE;
        }
        synchronized (LOCK) {
            final ComboHookEntry entry = ENTRIES.get(comboBox);
            if (entry == null || entry.wrapperProxy != wrapperProxy) {
                return INACTIVE_STATE;
            }
            ENTRIES.remove(comboBox);
            return new OriginalCallbackState(true, entry.hasCapturedOriginal, entry.originalCallback);
        }
    }

    /**
     * Runs {@code action} with interception bypassed for {@code comboBox} so Turboism can cleanly
     * restore the original host callback without re-intercepting itself.
     *
     * @param comboBox host {@code CComboBox2} instance
     * @param action restore action to execute
     */
    public static void runRestoring(final Object comboBox, final Runnable action) {
        Objects.requireNonNull(action, "action");
        if (comboBox == null) {
            action.run();
            return;
        }
        final ComboHookEntry entry;
        synchronized (LOCK) {
            entry = ENTRIES.get(comboBox);
            if (entry != null) {
                entry.restoring = true;
            }
        }
        try {
            action.run();
        } finally {
            if (entry != null) {
                synchronized (LOCK) {
                    entry.restoring = false;
                }
            }
        }
    }

    /**
     * Entry point called by woven {@code CComboBox2#setOnSelected} bytecode.
     *
     * <p>Never throws: any unexpected runtime failure falls back to {@code incomingCallback} so
     * host UI code is never disrupted.</p>
     *
     * @param comboBox host {@code CComboBox2} instance ({@code this})
     * @param incomingCallback callback passed to {@code setOnSelected} (may be {@code null})
     * @return the callback reference that {@code setOnSelected} should store
     */
    public static Object interceptSetOnSelected(final Object comboBox, final Object incomingCallback) {
        if (comboBox == null) {
            return incomingCallback;
        }
        try {
            synchronized (LOCK) {
                final ComboHookEntry entry = ENTRIES.get(comboBox);
                if (entry == null || entry.restoring || incomingCallback == entry.wrapperProxy) {
                    return incomingCallback;
                }
                entry.originalCallback = incomingCallback;
                entry.hasCapturedOriginal = true;
                return entry.wrapperProxy;
            }
        } catch (final RuntimeException ignored) {
            return incomingCallback;
        }
    }

    /** Clears all tracked entries; intended for unit test isolation. */
    static void clearForTests() {
        synchronized (LOCK) {
            ENTRIES.clear();
        }
    }

    private static final class ComboHookEntry {
        final Object wrapperProxy;
        Object originalCallback;
        boolean hasCapturedOriginal;
        boolean restoring;

        ComboHookEntry(final Object wrapperProxy, final Object originalCallback, final boolean hasCapturedOriginal) {
            this.wrapperProxy = wrapperProxy;
            this.originalCallback = originalCallback;
            this.hasCapturedOriginal = hasCapturedOriginal;
        }
    }
}
