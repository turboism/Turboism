package dev.turboism.adapter.cubism.editor.ow;

import java.util.Objects;
import java.util.WeakHashMap;

/**
 * Runtime static bridge invoked from the woven {@code OWPreviewWidget#setOnCameraScaleChanged}
 * entry point.
 *
 * <p>Tracks the single shared Turboism callback proxy per {@code OWPreviewWidget} instance using
 * weak keys so widgets can be garbage-collected naturally. While a Turboism proxy is active on a
 * widget, any host re-invocation of {@code setOnCameraScaleChanged} updates the stored host
 * delegate for chaining and returns the active Turboism proxy so the host cannot silently
 * overwrite Turboism's subscription.</p>
 */
public final class OwPreviewCameraScaleCallbackBridge {

    private static final Object LOCK = new Object();
    private static final WeakHashMap<Object, WidgetEntry> ENTRIES = new WeakHashMap<>();

    private OwPreviewCameraScaleCallbackBridge() {}

    /**
     * Registers Turboism's shared camera-scale callback proxy for {@code widget}.
     *
     * @param widget host {@code OWPreviewWidget} instance
     * @param proxy shared dynamic callback proxy
     */
    public static void registerProxy(final Object widget, final Object proxy) {
        Objects.requireNonNull(widget, "widget");
        Objects.requireNonNull(proxy, "proxy");
        synchronized (LOCK) {
            final WidgetEntry existing = ENTRIES.get(widget);
            if (existing != null && existing.proxy == proxy) {
                return;
            }
            final Object previousHostDelegate = existing != null ? existing.hostDelegate : null;
            ENTRIES.put(widget, new WidgetEntry(proxy, previousHostDelegate));
        }
    }

    /**
     * Returns the latest host callback delegate captured for {@code widget} while {@code proxy}
     * has been active, or {@code null} if none was captured.
     *
     * @param widget host {@code OWPreviewWidget} instance
     * @param proxy shared dynamic callback proxy
     * @return latest captured host callback delegate, or {@code null}
     */
    public static Object currentHostDelegate(final Object widget, final Object proxy) {
        if (widget == null || proxy == null) {
            return null;
        }
        synchronized (LOCK) {
            final WidgetEntry entry = ENTRIES.get(widget);
            if (entry == null || entry.proxy != proxy) {
                return null;
            }
            return entry.hostDelegate;
        }
    }

    /**
     * Unregisters {@code proxy} for {@code widget} if it is still the active proxy, returning any
     * captured host callback delegate for restoration.
     *
     * @param widget host {@code OWPreviewWidget} instance
     * @param proxy shared dynamic callback proxy
     * @return latest captured host callback delegate, or {@code null}
     */
    public static Object unregisterProxy(final Object widget, final Object proxy) {
        if (widget == null || proxy == null) {
            return null;
        }
        synchronized (LOCK) {
            final WidgetEntry entry = ENTRIES.get(widget);
            if (entry == null || entry.proxy != proxy) {
                return null;
            }
            ENTRIES.remove(widget);
            return entry.hostDelegate;
        }
    }

    /**
     * Runs {@code action} with interception bypassed for {@code widget} so Turboism can cleanly
     * restore the original host callback without re-intercepting itself.
     *
     * @param widget host {@code OWPreviewWidget} instance
     * @param action restore action to execute
     */
    public static void runRestoring(final Object widget, final Runnable action) {
        Objects.requireNonNull(action, "action");
        if (widget == null) {
            action.run();
            return;
        }
        final WidgetEntry entry;
        synchronized (LOCK) {
            entry = ENTRIES.get(widget);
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
     * Entry point called by woven {@code OWPreviewWidget#setOnCameraScaleChanged} bytecode.
     *
     * <p>Never throws: any unexpected runtime failure falls back to {@code incomingCallback} so
     * host UI code is never disrupted.</p>
     *
     * @param widget host {@code OWPreviewWidget} instance ({@code this})
     * @param incomingCallback callback passed to {@code setOnCameraScaleChanged} (may be {@code null})
     * @return the callback reference that {@code setOnCameraScaleChanged} should install
     */
    public static Object interceptSetOnCameraScaleChanged(final Object widget, final Object incomingCallback) {
        if (widget == null) {
            return incomingCallback;
        }
        try {
            synchronized (LOCK) {
                final WidgetEntry entry = ENTRIES.get(widget);
                if (entry == null || entry.restoring || incomingCallback == entry.proxy) {
                    return incomingCallback;
                }
                entry.hostDelegate = incomingCallback;
                return entry.proxy;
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

    private static final class WidgetEntry {
        final Object proxy;
        Object hostDelegate;
        boolean restoring;

        WidgetEntry(final Object proxy, final Object hostDelegate) {
            this.proxy = proxy;
            this.hostDelegate = hostDelegate;
        }
    }
}
