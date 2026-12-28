package dev.turboism.ui.appearance;

import dev.turboism.core.reflect.HostClassCache;
import dev.turboism.core.reflect.HostHandleBinder;
import dev.turboism.ui.host.EdtDispatch;
import java.awt.Color;
import java.beans.PropertyChangeListener;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;
import java.util.concurrent.locks.Condition;
import java.util.concurrent.locks.ReentrantLock;
import javax.swing.UIDefaults;
import javax.swing.UIManager;
import javax.swing.plaf.ColorUIResource;

/** Runtime-owned bridge for UIManager injection, native fallback capture and FlatLaf refresh. */
public final class SwingFlatLafHostOperations implements FlatLafAppearanceHostProvider.HostOperations {

    private static final String OFF_CANVAS_BACKGROUND = "CubismCommon.gl.viewArea.background";
    private static final String NATIVE_OFF_CANVAS_BACKGROUND = "Turboism.native.CubismCommon.gl.viewArea.background";

    private final ClassLoader hostClassLoader;
    private final java.util.function.Consumer<Color> refreshOffCanvasBackground;
    private final java.util.Set<String> ownedKeys;

    /**
     * Creates Swing-only operations for callers without a native canvas binding.
     *
     * @param hostClassLoader the host FlatLaf loader
     */
    public SwingFlatLafHostOperations(final ClassLoader hostClassLoader) {
        this(hostClassLoader, color -> {});
    }

    /**
     * Creates appearance operations with a native background refresh after each FlatLaf update.
     *
     * @param hostClassLoader the host FlatLaf loader
     * @param refreshOffCanvasBackground the host-owned canvas refresh, called synchronously on the EDT
     */
    public SwingFlatLafHostOperations(
            final ClassLoader hostClassLoader, final java.util.function.Consumer<Color> refreshOffCanvasBackground) {
        this.hostClassLoader = Objects.requireNonNull(hostClassLoader, "hostClassLoader");
        this.refreshOffCanvasBackground =
                Objects.requireNonNull(refreshOffCanvasBackground, "refreshOffCanvasBackground");
        this.ownedKeys = FlatLafAppearanceHostProvider.ownedKeys();
    }

    @Override
    public Map<String, String> capture() {
        // Deferred native off-canvas capture: the constructor stays free of
        // Swing/EDT/UIManager access, so the one-shot capture runs at the first
        // restore-point capture (where Cubism has settled) instead of during
        // provider connection.
        return onEdt(() -> {
            captureNativeOffCanvasBackgroundNow();
            final LinkedHashMap<String, String> captured = new LinkedHashMap<>();
            for (String key : ownedKeys) {
                final Object value = UIManager.getDefaults().get(key);
                if (value instanceof Color color) {
                    captured.put(key, hex(color));
                } else if (value != null) {
                    captured.put(key, value.toString());
                }
            }
            return Map.copyOf(captured);
        });
    }

    private static final long NATIVE_CAPTURE_TIMEOUT_MILLIS = 60_000L;
    private static final ReentrantLock DEFAULTS_LOCK = new ReentrantLock();
    private static final Condition DEFAULTS_CHANGED = DEFAULTS_LOCK.newCondition();
    private static long defaultsSignalCount;

    /**
     * Signals that the host's FlatLaf custom defaults (or {@link UIManager} look-and-feel)
     * were updated, waking any bootstrap wait in {@link #captureNativeOffCanvasBackground()}
     * or {@link EarlyThemeAppearanceBootstrap#waitForFlatLaf()}.
     */
    public static void notifyHostDefaultsReady() {
        DEFAULTS_LOCK.lock();
        try {
            defaultsSignalCount++;
            DEFAULTS_CHANGED.signalAll();
        } finally {
            DEFAULTS_LOCK.unlock();
        }
    }

    /**
     * Returns the current monotonic host defaults-ready signal count for event-driven waits in this
     * package.
     */
    static long hostDefaultsSignalCount() {
        DEFAULTS_LOCK.lock();
        try {
            return defaultsSignalCount;
        } finally {
            DEFAULTS_LOCK.unlock();
        }
    }

    /**
     * Awaits until {@link #notifyHostDefaultsReady()} advances the signal count past {@code seen},
     * {@code deadlineNanos} elapses, or the calling thread is interrupted.
     *
     * @param seen signal count captured before the caller's latest readiness check
     * @param deadlineNanos {@link System#nanoTime()} deadline
     * @return {@code true} when a new signal arrived before the deadline; {@code false} on timeout
     *     or interruption
     */
    static boolean awaitHostDefaultsSignal(final long seen, final long deadlineNanos) {
        DEFAULTS_LOCK.lock();
        try {
            while (defaultsSignalCount == seen) {
                final long remainingNanos = deadlineNanos - System.nanoTime();
                if (remainingNanos <= 0L) {
                    return false;
                }
                try {
                    DEFAULTS_CHANGED.awaitNanos(remainingNanos);
                } catch (InterruptedException interrupted) {
                    Thread.currentThread().interrupt();
                    return false;
                }
            }
            return true;
        } finally {
            DEFAULTS_LOCK.unlock();
        }
    }

    /**
     * Captures Cubism's resolved derived GL background before any persisted
     * theme is injected (bootstrap path). Cubism registers its classpath
     * custom-defaults source while the main window initializes, later than
     * FlatLaf's look-and-feel is set, so subscribe to {@link UIManager}
     * property changes and host defaults-ready hook notifications before
     * checking the initial state, then await until the derived key resolves
     * (or the bounded timeout elapses).
     */
    static void captureNativeOffCanvasBackground() {
        captureNativeOffCanvasBackground(true, NATIVE_CAPTURE_TIMEOUT_MILLIS);
    }

    /** Package-private bounded wait overload for deterministic unit tests. */
    static void captureNativeOffCanvasBackground(final long timeoutMillis) {
        captureNativeOffCanvasBackground(true, timeoutMillis);
    }

    /**
     * Attempts to capture the host's native off-canvas background within {@code timeoutMillis}.
     *
     * @param timeoutMillis maximum wait time in milliseconds
     * @return {@code true} when the native off-canvas background was captured (or already present)
     */
    static boolean tryCaptureNativeOffCanvasBackground(final long timeoutMillis) {
        return captureNativeOffCanvasBackground(true, timeoutMillis);
    }

    /**
     * One-shot capture for the runtime provider path, where Cubism has settled:
     * exactly one source read (unless the native value is already captured),
     * stored as a {@code ColorUIResource} without overwriting an existing value.
     */
    static void captureNativeOffCanvasBackgroundNow() {
        captureNativeOffCanvasBackground(false, 0L);
    }

    private static boolean captureNativeOffCanvasBackground(final boolean awaitReady, final long timeoutMillis) {
        // Never overwrite a native value the early-theme bootstrap already captured.
        if (onEdt(() -> UIManager.get(NATIVE_OFF_CANVAS_BACKGROUND) != null)) {
            return true;
        }
        final java.util.function.Supplier<Boolean> readOnce = () -> onEdt(() -> {
            final Object value = UIManager.get(OFF_CANVAS_BACKGROUND);
            if (value instanceof Color color) {
                UIManager.put(NATIVE_OFF_CANVAS_BACKGROUND, new ColorUIResource(color));
                return true;
            }
            return false;
        });
        if (!awaitReady) {
            // One-shot capture: exactly one source read, no waiting.
            return readOnce.get();
        }
        final AtomicReference<UIDefaults> watchedDefaults = new AtomicReference<>();
        final PropertyChangeListener defaultsListener = event -> notifyHostDefaultsReady();
        final PropertyChangeListener lafListener = event -> {
            if ("lookAndFeel".equals(event.getPropertyName())) {
                final UIDefaults current = UIManager.getDefaults();
                final UIDefaults previous = watchedDefaults.getAndSet(current);
                if (previous != null) {
                    previous.removePropertyChangeListener(defaultsListener);
                }
                if (current != null) {
                    current.addPropertyChangeListener(defaultsListener);
                }
            }
            notifyHostDefaultsReady();
        };
        // Subscribe BEFORE the initial EDT read so a fast registration is never missed.
        onEdt(() -> {
            UIManager.addPropertyChangeListener(lafListener);
            final UIDefaults current = UIManager.getDefaults();
            watchedDefaults.set(current);
            if (current != null) {
                current.addPropertyChangeListener(defaultsListener);
            }
            return null;
        });
        final long deadlineNanos = System.nanoTime() + TimeUnit.MILLISECONDS.toNanos(Math.max(0L, timeoutMillis));
        try {
            for (; ; ) {
                final long seen = hostDefaultsSignalCount();
                if (readOnce.get()) {
                    return true;
                }
                if (!awaitHostDefaultsSignal(seen, deadlineNanos)) {
                    return readOnce.get();
                }
            }
        } finally {
            onEdt(() -> {
                UIManager.removePropertyChangeListener(lafListener);
                final UIDefaults current = watchedDefaults.getAndSet(null);
                if (current != null) {
                    current.removePropertyChangeListener(defaultsListener);
                }
                return null;
            });
        }
    }

    @Override
    public boolean capturedBaselineCanBeRestored() {
        return true;
    }

    @Override
    public void replace(final Map<String, String> defaults) {
        replace(defaults, true);
    }

    @Override
    public void restore(final Map<String, String> defaults) {
        replace(defaults, false);
        refresh();
    }

    private void replace(final Map<String, String> defaults, final boolean persist) {
        Objects.requireNonNull(defaults, "defaults");
        onEdt(() -> {
            removeOwnedKeys();
            defaults.forEach((key, value) -> UIManager.put(key, uiValue(value)));
            // Update authoritative in-memory publication state on the EDT alongside UIManager
            // and enqueue the file mutation onto the serialized off-EDT writer.
            if (persist) {
                ThemeRuntimeProperties.enqueueWrite(defaults);
            } else {
                ThemeRuntimeProperties.enqueueDelete();
            }
            return null;
        });
    }

    /**
     * Restores the native look: drops owned overrides, reinstates Cubism's
     * captured derived GL background, enqueues off-EDT deletion of the shared
     * custom-defaults file, and refreshes Swing components.
     */
    @Override
    public void restoreNative() {
        onEdt(() -> {
            removeOwnedKeys();
            restoreNativeOffCanvasBackground();
            ThemeRuntimeProperties.enqueueDelete();
            refresh();
            return null;
        });
    }

    private void removeOwnedKeys() {
        for (String key : ownedKeys) {
            UIManager.getDefaults().remove(key);
        }
    }

    /**
     * True once the host FlatLaf look-and-feel is installed and its UI
     * defaults are populated. All reads are EDT-dispatched (S1 pattern);
     * startup paths that must not touch {@code UIManager} while FlatLaf
     * installs poll this from a daemon thread.
     *
     * @return {@code true} if is host laf ready
     */
    public static boolean isHostLafReady() {
        return onEdt(() -> {
            final Object lookAndFeel = javax.swing.UIManager.getLookAndFeel();
            return lookAndFeel != null
                    && FlatLafClasses.isFlatLaf(lookAndFeel.getClass().getName())
                    && javax.swing.UIManager.get("PanelUI") != null;
        });
    }

    private static void restoreNativeOffCanvasBackground() {
        final Object value = UIManager.get(NATIVE_OFF_CANVAS_BACKGROUND);
        if (value instanceof Color color) {
            UIManager.put(OFF_CANVAS_BACKGROUND, new ColorUIResource(color));
        }
    }

    @Override
    public void refresh() {
        onEdt(() -> {
            try {
                // Keep the fixed file registered for look-and-feel reinstalls.
                // Runtime apply/restore update UIManager directly; FlatLaf.updateUI()
                // only refreshes component trees and does not rebuild UIDefaults.
                invokeFlatLafRegisterCustomDefaultsSource(
                        hostClassLoader, ThemeRuntimeProperties.path().toFile());
                invokeFlatLafUpdateUi(hostClassLoader);
                final Color background = UIManager.getColor(OFF_CANVAS_BACKGROUND);
                if (background != null) {
                    refreshOffCanvasBackground.accept(background);
                }
                return null;
            } catch (ReflectiveOperationException exception) {
                throw new IllegalStateException("FlatLaf updateUI is unavailable", exception);
            }
        });
    }

    static void invokeFlatLafRegisterCustomDefaultsSource(final ClassLoader hostClassLoader, final java.io.File source)
            throws ReflectiveOperationException {
        final Class<?> flatLaf = HostClassCache.load(hostClassLoader, "com.formdev.flatlaf.FlatLaf", false);
        HostHandleBinder.invokeMethod(
                HostHandleBinder.publicMethod(flatLaf, "registerCustomDefaultsSource", java.io.File.class),
                null,
                source);
    }

    static void invokeFlatLafUpdateUi(final ClassLoader hostClassLoader) throws ReflectiveOperationException {
        final Class<?> flatLaf = HostClassCache.load(hostClassLoader, "com.formdev.flatlaf.FlatLaf", false);
        HostHandleBinder.invokeMethod(HostHandleBinder.publicMethod(flatLaf, "updateUI"), null);
    }

    private static Object uiValue(final String value) {
        if (value.matches("#[0-9A-Fa-f]{6}")) {
            return new ColorUIResource(Color.decode(value));
        }
        return value;
    }

    private static String hex(final Color color) {
        return String.format("#%02X%02X%02X", color.getRed(), color.getGreen(), color.getBlue());
    }

    static <T> T onEdt(final java.util.concurrent.Callable<T> task) {
        // Theme mutations keep "call" semantics: deferring an apply/restore could run it
        // after a newer theme was applied and resurrect stale defaults.
        return EdtDispatch.call("host appearance EDT operation", task);
    }
}
