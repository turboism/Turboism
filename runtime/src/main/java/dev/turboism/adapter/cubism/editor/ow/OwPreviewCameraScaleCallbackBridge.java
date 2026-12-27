package dev.turboism.adapter.cubism.editor.ow;

import dev.turboism.core.reflect.HostSlotRegistry;
import dev.turboism.sdk.plugin.Registration;
import java.util.Objects;
import java.util.WeakHashMap;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicLong;
import java.util.function.BiFunction;

/**
 * Runtime static bridge invoked from the woven {@code OWPreviewWidget#setOnCameraScaleChanged}
 * entry point via a loader-neutral {@link HostSlotRegistry} {@link BiFunction} slot.
 *
 * <p>Tracks the single shared Turboism callback proxy per {@code OWPreviewWidget} instance using
 * weak keys so widgets can be garbage-collected naturally. While a Turboism proxy is active on a
 * widget, any host re-invocation of {@code setOnCameraScaleChanged} updates the stored host
 * delegate for chaining and returns the active Turboism proxy so the host cannot silently
 * overwrite Turboism's subscription.</p>
 */
public final class OwPreviewCameraScaleCallbackBridge {

    /** System-property slot key published for woven {@code OWPreviewWidget#setOnCameraScaleChanged} bytecode. */
    public static final String ON_SET_CAMERA_SCALE_CHANGED_PROPERTY = "turboism.ow-preview.on-set-camera-scale-changed";

    private static final Object LOCK = new Object();
    private static final WeakHashMap<Object, WidgetEntry> ENTRIES = new WeakHashMap<>();
    private static final AtomicLong NEXT_GENERATION = new AtomicLong();
    private static final AtomicLong ACTIVE_GENERATION = new AtomicLong();
    private static final UnregisterResult NOT_UNREGISTERED = new UnregisterResult(false, null);

    private OwPreviewCameraScaleCallbackBridge() {}

    /**
     * Publishes the loader-neutral {@code OWPreviewWidget#setOnCameraScaleChanged} interception
     * slot into {@link HostSlotRegistry} with generation fencing and returns a {@link Registration}
     * that removes the slot and clears tracked widget entries on teardown.
     *
     * @return registration owning the published host slot lease
     */
    public static Registration install() {
        final long generation =
                NEXT_GENERATION.updateAndGet(previous -> previous == Long.MAX_VALUE ? 1L : previous + 1L);
        if (!ACTIVE_GENERATION.compareAndSet(0L, generation)) {
            throw new IllegalStateException("OW preview camera-scale callback bridge is already installed");
        }
        final BiFunction<Object, Object, Object> slot = (widget, incomingCallback) -> {
            if (!isGenerationActive(generation)) {
                return incomingCallback;
            }
            return interceptSetOnCameraScaleChanged(widget, incomingCallback);
        };
        final HostSlotRegistry.Lease lease;
        try {
            lease = HostSlotRegistry.publish(ON_SET_CAMERA_SCALE_CHANGED_PROPERTY, slot);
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
     * Result of attempting to unregister a proxy for a widget.
     *
     * @param unregistered {@code true} if the supplied proxy was still active and was removed
     * @param hostDelegate latest captured host callback delegate, or {@code null}
     */
    public record UnregisterResult(boolean unregistered, Object hostDelegate) {}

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
        return unregisterProxyResult(widget, proxy).hostDelegate();
    }

    /**
     * Unregisters {@code proxy} for {@code widget} if it is still the active proxy, returning both
     * whether removal occurred and any captured host callback delegate.
     *
     * @param widget host {@code OWPreviewWidget} instance
     * @param proxy shared dynamic callback proxy
     * @return unregister result indicating whether {@code proxy} was still active
     */
    public static UnregisterResult unregisterProxyResult(final Object widget, final Object proxy) {
        if (widget == null || proxy == null) {
            return NOT_UNREGISTERED;
        }
        synchronized (LOCK) {
            final WidgetEntry entry = ENTRIES.get(widget);
            if (entry == null || entry.proxy != proxy) {
                return NOT_UNREGISTERED;
            }
            ENTRIES.remove(widget);
            return new UnregisterResult(true, entry.hostDelegate);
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
