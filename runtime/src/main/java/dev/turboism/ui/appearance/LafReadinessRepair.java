package dev.turboism.ui.appearance;

import dev.turboism.core.reflect.HostClassCache;
import dev.turboism.core.reflect.HostHandleBinder;
import java.beans.PropertyChangeListener;
import java.util.Objects;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.Consumer;
import javax.swing.UIDefaults;
import javax.swing.UIManager;

/**
 * One-shot L&amp;F readiness repair for hosts that construct Swing windows before
 * FlatLaf's UI defaults are installed.
 *
 * <p>Cubism 5.3.02 builds its main window and early dialogs on the EDT while
 * the FlatLaf look-and-feel is still being installed, so those components get
 * no ComponentUI ("no ComponentUI class for: javax.swing.JPanel...") and stay
 * blank forever. This repair waits (daemon thread; EDT-dispatched
 * {@code UIManager} reads with sleeps on the daemon thread, same pattern as
 * {@link EarlyThemeAppearanceBootstrap}) until the host's FlatLaf look-and-feel
 * is installed and its UI defaults are populated, then runs
 * {@code FlatLaf.updateUI()} once on the EDT so every already-created component
 * gets its UI reinstalled. No colors or themes are injected. The repair is
 * one-shot (no retry after success or timeout), idempotent and fail-open: any
 * failure is logged and never thrown at the host.</p>
 */
public final class LafReadinessRepair {

    static final long DEFAULT_TIMEOUT_MILLIS = 30_000L;
    private static final String PANEL_UI_KEY = "PanelUI";
    private static final String FLAT_LAF_CLASS = "com.formdev.flatlaf.FlatLaf";

    private final ClassLoader hostClassLoader;
    private final Consumer<String> log;
    private final long timeoutMillis;
    private final AtomicBoolean attempted = new AtomicBoolean();

    /**
     * Creates a new {@code LafReadinessRepair} instance.
     *
     * @param hostClassLoader the host class loader
     * @param log the log
     */
    public LafReadinessRepair(final ClassLoader hostClassLoader, final Consumer<String> log) {
        this(hostClassLoader, log, DEFAULT_TIMEOUT_MILLIS);
    }

    /** Bounded timeout for tests; production uses {@link #DEFAULT_TIMEOUT_MILLIS}. */
    LafReadinessRepair(final ClassLoader hostClassLoader, final Consumer<String> log, final long timeoutMillis) {
        this.hostClassLoader = Objects.requireNonNull(hostClassLoader, "hostClassLoader");
        this.log = Objects.requireNonNull(log, "log");
        this.timeoutMillis = timeoutMillis;
    }

    /** Starts the wait-and-repair loop on a daemon thread; never blocks startup. */
    public void start() {
        final Thread thread = new Thread(this::run, "turboism-laf-readiness-repair");
        thread.setDaemon(true);
        thread.start();
    }

    private void run() {
        if (!attempted.compareAndSet(false, true)) {
            return; // one-shot: no retry after success or timeout
        }
        final long started = System.nanoTime();
        try {
            final long waitStartedAt = System.nanoTime();
            if (!waitForFlatLaf(timeoutMillis)) {
                log.accept("L&F readiness repair: FlatLaf not ready within " + timeoutMillis + "ms; skipping repair");
                return;
            }
            final long waitedMillis = (System.nanoTime() - waitStartedAt) / 1_000_000L;
            // The updateUI pass owns the host EDT, so its own duration decides whether the repair
            // starves the host's startup work; the wait is kept apart because it only reads state.
            final long[] updateUiNanos = {0L};
            final boolean repaired = SwingFlatLafHostOperations.onEdt(() -> {
                // UI defaults may still be empty just after the look-and-feel
                // is installed; updateUI on an unprepared tree would rethrow
                // the same "no ComponentUI class" Error it is meant to fix.
                if (javax.swing.UIManager.get(PANEL_UI_KEY) == null) {
                    return false;
                }
                final long updateStartedAt = System.nanoTime();
                updateComponentUis();
                updateUiNanos[0] = System.nanoTime() - updateStartedAt;
                return true;
            });
            log.accept("L&F readiness repair: "
                    + (repaired ? "FlatLaf.updateUI applied to all windows" : "UI defaults not ready; skipped")
                    + " in " + (System.nanoTime() - started) / 1_000_000L + "ms"
                    + " waitMs=" + waitedMillis
                    + " updateUiMs=" + updateUiNanos[0] / 1_000_000L);
        } catch (RuntimeException failure) {
            log.accept("L&F readiness repair failed safely: " + failure);
        }
    }

    boolean waitForFlatLaf(final long timeoutMillis) {
        if (isFlatLafReady()) {
            return true;
        }
        if (timeoutMillis <= 0L) {
            return false;
        }
        final CountDownLatch ready = new CountDownLatch(1);
        final PropertyChangeListener listener = event -> {
            if (ready.getCount() > 0L && isFlatLafReady()) {
                ready.countDown();
            }
        };
        final UIDefaults defaults = UIManager.getDefaults();
        UIManager.addPropertyChangeListener(listener);
        defaults.addPropertyChangeListener(listener);
        try {
            if (isFlatLafReady()) {
                return true;
            }
            return ready.await(timeoutMillis, TimeUnit.MILLISECONDS) || isFlatLafReady();
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
            return false;
        } finally {
            UIManager.removePropertyChangeListener(listener);
            defaults.removePropertyChangeListener(listener);
        }
    }

    private static boolean isFlatLafReady() {
        try {
            return SwingFlatLafHostOperations.onEdt(() -> {
                final Object lookAndFeel = UIManager.getLookAndFeel();
                return lookAndFeel != null
                        && FlatLafClasses.isFlatLaf(lookAndFeel.getClass().getName())
                        && UIManager.get(PANEL_UI_KEY) != null;
            });
        } catch (RuntimeException ignored) {
            // UIManager may not be ready while the host boots.
            return false;
        }
    }

    private void updateComponentUis() {
        try {
            final Class<?> flatLaf = HostClassCache.load(hostClassLoader, FLAT_LAF_CLASS, false);
            HostHandleBinder.invokeMethod(HostHandleBinder.publicMethod(flatLaf, "updateUI"), null);
        } catch (ReflectiveOperationException exception) {
            throw new IllegalStateException("FlatLaf updateUI is unavailable", exception);
        }
    }
}
