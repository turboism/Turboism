package dev.turboism.ui.appearance;

import java.awt.Color;
import java.beans.PropertyChangeListener;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import javax.swing.LookAndFeel;
import javax.swing.UIDefaults;
import javax.swing.UIManager;

/**
 * Reports when Cubism's own theme colors are installed in {@code UIManager}.
 *
 * <p>Cubism resolves each {@code CubismCommon.*} color through {@code UIManager} and falls back to
 * a magenta sentinel while the key is absent, then caches the resolved color. Components that paint
 * or log with those keys therefore must not run during host startup; they poll this readiness signal
 * instead. Only the EDT reads {@code UIManager}, so a polling thread never blocks the host's theme
 * install.</p>
 */
public final class HostThemeReadiness {

    /**
     * Cubism's informational log foreground. The host paints its magenta "missing theme key"
     * sentinel for this key when the look-and-feel is installed incompletely.
     */
    public static final String LOG_INFO_FOREGROUND_KEY = "CubismCommon.tintText";

    private HostThemeReadiness() {}

    /**
     * Reports whether the host look-and-feel and its theme color keys are installed now.
     *
     * @return {@code true} if are installed succeeds
     */
    public static boolean areInstalled() {
        try {
            return SwingFlatLafHostOperations.onEdt(() -> {
                final LookAndFeel lookAndFeel = UIManager.getLookAndFeel();
                return lookAndFeel != null
                        && FlatLafClasses.isFlatLaf(lookAndFeel.getClass().getName())
                        && UIManager.get(LOG_INFO_FOREGROUND_KEY) instanceof Color;
            });
        } catch (RuntimeException unavailable) {
            // The host may still be installing the look-and-feel; a missed probe is not ready.
            return false;
        }
    }

    /**
     * Awaits {@link #areInstalled()} via {@link UIManager} and {@link UIDefaults} property-change
     * events until the host theme arrives or the deadline passes.
     *
     * @param timeoutMillis upper bound for the wait
     * @return {@code true} when the theme colors are installed
     */
    public static boolean awaitInstalled(final long timeoutMillis) {
        if (areInstalled()) {
            return true;
        }
        if (timeoutMillis <= 0L) {
            return false;
        }
        final CountDownLatch installed = new CountDownLatch(1);
        final PropertyChangeListener listener = event -> {
            if (installed.getCount() > 0L && areInstalled()) {
                installed.countDown();
            }
        };
        final UIDefaults defaults = UIManager.getDefaults();
        UIManager.addPropertyChangeListener(listener);
        defaults.addPropertyChangeListener(listener);
        try {
            if (areInstalled()) {
                return true;
            }
            return installed.await(timeoutMillis, TimeUnit.MILLISECONDS) || areInstalled();
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
            return false;
        } finally {
            UIManager.removePropertyChangeListener(listener);
            defaults.removePropertyChangeListener(listener);
        }
    }
}
