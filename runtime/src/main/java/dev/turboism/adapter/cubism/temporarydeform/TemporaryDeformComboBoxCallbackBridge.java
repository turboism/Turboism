package dev.turboism.adapter.cubism.temporarydeform;

import dev.turboism.core.reflect.HostSlotRegistry;
import java.util.Objects;
import java.util.Properties;
import java.util.WeakHashMap;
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
    private static final BiFunction<Object, Object, Object> INTERCEPT_SLOT =
            TemporaryDeformComboBoxCallbackBridge::interceptSetOnSelected;

    static {
        ensureSlotInstalled();
    }

    private TemporaryDeformComboBoxCallbackBridge() {}

    static void ensureSlotInstalled() {
        final Properties properties = HostSlotRegistry.backingProperties();
        synchronized (properties) {
            if (properties.get(ON_COMBO_SET_ON_SELECTED_PROPERTY) != INTERCEPT_SLOT) {
                HostSlotRegistry.put(properties, ON_COMBO_SET_ON_SELECTED_PROPERTY, INTERCEPT_SLOT);
            }
        }
    }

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
        ensureSlotInstalled();
        synchronized (LOCK) {
            final ComboHookEntry existing = ENTRIES.get(comboBox);
            final Object original = initialOriginal != null && initialOriginal != wrapperProxy
                    ? initialOriginal
                    : (existing != null ? existing.originalCallback : null);
            ENTRIES.put(comboBox, new ComboHookEntry(wrapperProxy, original));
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
        if (comboBox == null || wrapperProxy == null) {
            return null;
        }
        synchronized (LOCK) {
            final ComboHookEntry entry = ENTRIES.get(comboBox);
            if (entry == null || entry.wrapperProxy != wrapperProxy) {
                return null;
            }
            return entry.originalCallback;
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
        if (comboBox == null || wrapperProxy == null) {
            return null;
        }
        synchronized (LOCK) {
            final ComboHookEntry entry = ENTRIES.get(comboBox);
            if (entry == null || entry.wrapperProxy != wrapperProxy) {
                return null;
            }
            ENTRIES.remove(comboBox);
            return entry.originalCallback;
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
        boolean restoring;

        ComboHookEntry(final Object wrapperProxy, final Object originalCallback) {
            this.wrapperProxy = wrapperProxy;
            this.originalCallback = originalCallback;
        }
    }
}
