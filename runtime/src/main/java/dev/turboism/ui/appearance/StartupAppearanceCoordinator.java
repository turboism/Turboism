package dev.turboism.ui.appearance;

import dev.turboism.core.io.ConfinedPaths;
import dev.turboism.runtime.log.RuntimeDiagnostics;
import dev.turboism.ui.host.EdtDispatch;
import java.awt.Color;
import java.beans.PropertyChangeListener;
import java.io.IOException;
import java.nio.file.Path;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Consumer;
import javax.swing.UIDefaults;
import javax.swing.UIManager;
import javax.swing.plaf.ColorUIResource;

/**
 * Unified, event-driven startup appearance coordinator.
 *
 * <p>Replaces the uncoordinated startup launch of {@link EarlyThemeAppearanceBootstrap} and
 * {@link LafReadinessRepair} with a single daemon thread that:</p>
 * <ol>
 *   <li>reads and validates any persisted theme selection off the Swing EDT (reusing
 *       {@link EarlyThemeAppearanceBootstrap}'s config decoding, symlink confinement, and
 *       {@code StrictZipArchive} validation);</li>
 *   <li>waits for both FlatLaf and {@code PanelUI} readiness using pure event notifications
 *       ({@link UIManager} and {@link UIDefaults} property-change listeners plus
 *       {@link SwingFlatLafHostOperations#awaitHostDefaultsSignal(long, long)});</li>
 *   <li>when a persisted theme is configured, captures the native
 *       {@code CubismCommon.gl.viewArea.background} and persists {@link ThemeRuntimeProperties}
 *       off the EDT before performing a single {@link EdtDispatch#call} that applies
 *       {@link UIManager} overrides, registers the custom defaults source, and runs
 *       {@code FlatLaf.updateUI()} once;</li>
 *   <li>when no persisted theme is configured — or when the native off-canvas background cannot be
 *       captured within its bounded timeout — safely degrades to a single {@code FlatLaf.updateUI()}
 *       pass on the EDT to repair early components built before FlatLaf defaults arrived.</li>
 * </ol>
 *
 * <p>The coordinator is one-shot, idempotent, and fail-open: any runtime failure is logged and
 * never thrown at the host.</p>
 */
public final class StartupAppearanceCoordinator {

    static final long DEFAULT_LAF_READINESS_TIMEOUT_MILLIS = 60_000L;
    static final long DEFAULT_NATIVE_CAPTURE_TIMEOUT_MILLIS = 60_000L;
    private static final String PANEL_UI_KEY = "PanelUI";
    private static final String APPEARANCE_COMPONENT = "appearance";

    private final EarlyThemeAppearanceBootstrap themeLoader;
    private final ClassLoader hostClassLoader;
    private final Runnable onThemeInjected;
    private final Consumer<String> log;
    private final long lafReadinessTimeoutMillis;
    private final long nativeCaptureTimeoutMillis;
    private final AtomicBoolean attempted = new AtomicBoolean();

    /**
     * Creates a unified startup appearance coordinator with production timeouts.
     *
     * @param home Turboism home directory containing persisted theme selection and archives
     * @param hostClassLoader host class loader owning {@code com.formdev.flatlaf.FlatLaf}
     * @param onThemeInjected callback invoked after a persisted theme is injected
     * @param log structured observability log sink
     */
    public StartupAppearanceCoordinator(
            final Path home,
            final ClassLoader hostClassLoader,
            final Runnable onThemeInjected,
            final Consumer<String> log) {
        this(
                home,
                hostClassLoader,
                onThemeInjected,
                log,
                DEFAULT_LAF_READINESS_TIMEOUT_MILLIS,
                DEFAULT_NATIVE_CAPTURE_TIMEOUT_MILLIS,
                ConfinedPaths.SYSTEM_PROBE);
    }

    /** Package-private overload with bounded timeouts and ancestor probe for deterministic tests. */
    StartupAppearanceCoordinator(
            final Path home,
            final ClassLoader hostClassLoader,
            final Runnable onThemeInjected,
            final Consumer<String> log,
            final long lafReadinessTimeoutMillis,
            final long nativeCaptureTimeoutMillis,
            final ConfinedPaths.AncestorProbe probe) {
        Objects.requireNonNull(home, "home");
        this.hostClassLoader = Objects.requireNonNull(hostClassLoader, "hostClassLoader");
        this.onThemeInjected = Objects.requireNonNull(onThemeInjected, "onThemeInjected");
        this.log = Objects.requireNonNull(log, "log");
        this.lafReadinessTimeoutMillis = Math.max(0L, lafReadinessTimeoutMillis);
        this.nativeCaptureTimeoutMillis = Math.max(0L, nativeCaptureTimeoutMillis);
        this.themeLoader = new EarlyThemeAppearanceBootstrap(home, hostClassLoader, () -> {}, probe);
    }

    /** Starts the unified startup appearance flow on a single daemon thread; never blocks startup. */
    public void start() {
        final Thread thread = new Thread(this::run, "turboism-startup-appearance");
        thread.setDaemon(true);
        thread.start();
    }

    void run() {
        if (!attempted.compareAndSet(false, true)) {
            return;
        }
        final long startedAt = System.nanoTime();
        try {
            // 1. Off-EDT persisted theme load & security validation before any Swing dependency.
            final Optional<Map<String, String>> persistedColors = themeLoader.loadPersistedThemeColors();
            final boolean hasPersistedTheme = persistedColors.isPresent();

            // 2. Pure event-driven wait for FlatLaf + PanelUI readiness.
            final long waitStartedAt = System.nanoTime();
            if (!waitForFlatLafAndPanelUi(lafReadinessTimeoutMillis)) {
                final long waitedMillis = nanosToMillis(System.nanoTime() - waitStartedAt);
                log.accept("Startup appearance coordinator: FlatLaf/PanelUI not ready within "
                        + lafReadinessTimeoutMillis + "ms; skipping (persistedTheme=" + hasPersistedTheme
                        + " waitMs=" + waitedMillis + ")");
                return;
            }
            final long waitedMillis = nanosToMillis(System.nanoTime() - waitStartedAt);

            if (hasPersistedTheme) {
                applyPersistedThemeOrDegrade(persistedColors.orElseThrow(), startedAt, waitedMillis);
            } else {
                applyPanelUiRepair(startedAt, waitedMillis, -1L, false);
            }
        } catch (RuntimeException failure) {
            log.accept("Startup appearance coordinator failed safely: " + failure);
            RuntimeDiagnostics.error(APPEARANCE_COMPONENT, "Startup appearance coordinator failed safely", failure);
        }
    }

    private void applyPersistedThemeOrDegrade(
            final Map<String, String> colors, final long startedAt, final long waitedMillis) {
        final long captureStartedAt = System.nanoTime();
        final boolean captured =
                SwingFlatLafHostOperations.tryCaptureNativeOffCanvasBackground(nativeCaptureTimeoutMillis);
        final long captureMillis = nanosToMillis(System.nanoTime() - captureStartedAt);

        if (!captured) {
            // Safe degradation: native off-canvas background did not arrive within the bounded
            // timeout, but PanelUI is ready; run the single PanelUI repair pass so early windows
            // never remain blank without clobbering an uncaptured native background.
            applyPanelUiRepair(startedAt, waitedMillis, captureMillis, true);
            return;
        }

        // Persist the shared runtime properties file off the EDT before entering Swing.
        final long persistStartedAt = System.nanoTime();
        try {
            ThemeRuntimeProperties.write(colors);
        } catch (IOException exception) {
            throw new IllegalStateException("Startup appearance failed to persist runtime properties", exception);
        }
        final long persistMillis = nanosToMillis(System.nanoTime() - persistStartedAt);

        final long[] updateUiNanos = {0L};
        EdtDispatch.call("startup appearance injection", () -> {
            try {
                for (Map.Entry<String, String> entry : colors.entrySet()) {
                    final String value = entry.getValue();
                    if (value.startsWith("#")) {
                        try {
                            UIManager.put(entry.getKey(), new ColorUIResource(Color.decode(value)));
                            continue;
                        } catch (NumberFormatException ignored) {
                            // fall through to raw value
                        }
                    }
                    UIManager.put(entry.getKey(), value);
                }
                SwingFlatLafHostOperations.invokeFlatLafRegisterCustomDefaultsSource(
                        hostClassLoader, ThemeRuntimeProperties.path().toFile());
                final long updateStartedAt = System.nanoTime();
                SwingFlatLafHostOperations.invokeFlatLafUpdateUi(hostClassLoader);
                updateUiNanos[0] = System.nanoTime() - updateStartedAt;
                return null;
            } catch (ReflectiveOperationException exception) {
                throw new IllegalStateException("Startup appearance injection failed", exception);
            }
        });
        onThemeInjected.run();
        log.accept("Startup appearance coordinator: persisted theme injected and FlatLaf.updateUI applied in "
                + nanosToMillis(System.nanoTime() - startedAt) + "ms"
                + " persistedTheme=true"
                + " waitMs=" + waitedMillis
                + " captureMs=" + captureMillis
                + " persistMs=" + persistMillis
                + " updateUiMs=" + nanosToMillis(updateUiNanos[0]));
    }

    private void applyPanelUiRepair(
            final long startedAt,
            final long waitedMillis,
            final long captureMillis,
            final boolean degradedFromNativeCapture) {
        final long[] updateUiNanos = {0L};
        final boolean repaired = EdtDispatch.call("startup appearance repair", () -> {
            if (UIManager.get(PANEL_UI_KEY) == null) {
                return false;
            }
            try {
                final long updateStartedAt = System.nanoTime();
                SwingFlatLafHostOperations.invokeFlatLafUpdateUi(hostClassLoader);
                updateUiNanos[0] = System.nanoTime() - updateStartedAt;
                return true;
            } catch (ReflectiveOperationException exception) {
                throw new IllegalStateException("FlatLaf updateUI is unavailable", exception);
            }
        });
        final long totalMillis = nanosToMillis(System.nanoTime() - startedAt);
        final long updateUiMillis = nanosToMillis(updateUiNanos[0]);
        if (degradedFromNativeCapture) {
            log.accept("Startup appearance coordinator: native off-canvas background not captured within "
                    + nativeCaptureTimeoutMillis + "ms; degraded to PanelUI repair ("
                    + (repaired ? "FlatLaf.updateUI applied" : "UI defaults not ready; skipped")
                    + ") in " + totalMillis + "ms"
                    + " persistedTheme=false"
                    + " nativeBackgroundCaptured=false"
                    + " waitMs=" + waitedMillis
                    + " captureMs=" + captureMillis
                    + " updateUiMs=" + updateUiMillis);
        } else {
            log.accept("Startup appearance coordinator: "
                    + (repaired ? "FlatLaf.updateUI applied to all windows" : "UI defaults not ready; skipped")
                    + " in " + totalMillis + "ms"
                    + " persistedTheme=false"
                    + " waitMs=" + waitedMillis
                    + " updateUiMs=" + updateUiMillis);
        }
    }

    /**
     * Waits for both FlatLaf and {@code PanelUI} using pure event notifications ({@link UIManager}
     * and {@link UIDefaults} property-change listeners plus
     * {@link SwingFlatLafHostOperations#awaitHostDefaultsSignal(long, long)}).
     *
     * @param timeoutMillis maximum wait time in milliseconds
     * @return {@code true} once FlatLaf and {@code PanelUI} are both installed
     */
    boolean waitForFlatLafAndPanelUi(final long timeoutMillis) {
        final AtomicReference<UIDefaults> watchedDefaults = new AtomicReference<>();
        final PropertyChangeListener defaultsListener = event -> SwingFlatLafHostOperations.notifyHostDefaultsReady();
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
            SwingFlatLafHostOperations.notifyHostDefaultsReady();
        };

        UIManager.addPropertyChangeListener(lafListener);
        final UIDefaults initialDefaults = UIManager.getDefaults();
        watchedDefaults.set(initialDefaults);
        if (initialDefaults != null) {
            initialDefaults.addPropertyChangeListener(defaultsListener);
        }
        try {
            final long deadlineNanos = System.nanoTime() + TimeUnit.MILLISECONDS.toNanos(Math.max(0L, timeoutMillis));
            for (; ; ) {
                final long seen = SwingFlatLafHostOperations.hostDefaultsSignalCount();
                if (isFlatLafAndPanelUiReadyOnEdt()) {
                    return true;
                }
                if (Thread.currentThread().isInterrupted()) {
                    return false;
                }
                if (!SwingFlatLafHostOperations.awaitHostDefaultsSignal(seen, deadlineNanos)) {
                    return !Thread.currentThread().isInterrupted() && isFlatLafAndPanelUiReadyOnEdt();
                }
            }
        } finally {
            UIManager.removePropertyChangeListener(lafListener);
            final UIDefaults current = watchedDefaults.getAndSet(null);
            if (current != null) {
                current.removePropertyChangeListener(defaultsListener);
            }
        }
    }

    private static boolean isFlatLafAndPanelUiReadyOnEdt() {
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

    private static long nanosToMillis(final long nanos) {
        return Math.max(0L, nanos) / 1_000_000L;
    }
}
