package dev.turboism.shell.management;

import dev.turboism.internal.core.CorePluginManagement;
import dev.turboism.sdk.i18n.PluginLocalization;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.RejectedExecutionException;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;

/**
 * Coordinates off-EDT plugin discovery, pending-change and restricted-mode snapshots,
 * and startup-summary formatting for the installed-plugins dialog.
 */
public final class PluginRefreshCoordinator {

    /** Snapshot delivered back to the EDT after a background refresh succeeds. */
    public record RefreshSnapshot(
            long requestId,
            List<CorePluginManagement.PluginInfo> installed,
            CorePluginManagement.PendingChanges pendingChanges,
            CorePluginManagement.RestrictedModeStatus restrictedModeStatus,
            Optional<CorePluginManagement.StartupSummary> startupSummary,
            boolean preserveFeedback) {}

    private static final String PLUGINS_REFRESHING_KEY = "plugins.refreshing";
    private static final String PLUGINS_STARTUP_SUMMARY_KEY = "plugins.startup-summary";
    private static final String PLUGINS_STARTUP_SUMMARY_WITH_EDT_KEY = "plugins.startup-summary.with-edt";

    private final PluginLocalization i18n;
    private final CorePluginManagement plugins;
    private final ExecutorService executor;
    private final PluginFeedbackSink feedback;
    private final boolean sessionSafeMode;
    private final BooleanSupplier sessionSafeModeReleased;
    private final String pendingUnavailableCode;
    private final Consumer<List<CorePluginManagement.PluginInfo>> displayNameCacher;

    private long refreshRequest;

    /**
     * Creates a refresh coordinator for the installed-plugins dialog.
     *
     * @param i18n localization helper for status and summary strings
     * @param plugins core plugin management service
     * @param executor serial background executor
     * @param feedback dialog feedback sink
     * @param sessionSafeMode whether the current session started in safe mode
     * @param sessionSafeModeReleased supplier indicating whether session safe mode has been released
     * @param pendingUnavailableCode fallback status code when pending-change retrieval fails
     * @param displayNameCacher callback that caches plugin display names off the EDT
     */
    public PluginRefreshCoordinator(
            final PluginLocalization i18n,
            final CorePluginManagement plugins,
            final ExecutorService executor,
            final PluginFeedbackSink feedback,
            final boolean sessionSafeMode,
            final BooleanSupplier sessionSafeModeReleased,
            final String pendingUnavailableCode,
            final Consumer<List<CorePluginManagement.PluginInfo>> displayNameCacher) {
        this.i18n = Objects.requireNonNull(i18n, "i18n");
        this.plugins = Objects.requireNonNull(plugins, "plugins");
        this.executor = Objects.requireNonNull(executor, "executor");
        this.feedback = Objects.requireNonNull(feedback, "feedback");
        this.sessionSafeMode = sessionSafeMode;
        this.sessionSafeModeReleased = Objects.requireNonNull(sessionSafeModeReleased, "sessionSafeModeReleased");
        this.pendingUnavailableCode = Objects.requireNonNull(pendingUnavailableCode, "pendingUnavailableCode");
        this.displayNameCacher = Objects.requireNonNull(displayNameCacher, "displayNameCacher");
    }

    /**
     * Returns the monotonically increasing identifier of the most recent refresh request.
     *
     * @return latest refresh request identifier
     */
    public long currentRequestId() {
        return refreshRequest;
    }

    /**
     * Loads plugin, pending-change, restricted-mode, and startup-summary snapshots off the EDT.
     *
     * @param preserveFeedback {@code true} to keep any existing feedback banner message while refreshing
     * @param onLoaded EDT callback invoked with the loaded snapshot
     * @param onFailed EDT callback invoked with the request identifier and failure when loading fails
     */
    public void refresh(
            final boolean preserveFeedback,
            final Consumer<RefreshSnapshot> onLoaded,
            final java.util.function.BiConsumer<Long, Throwable> onFailed) {
        if (feedback.isClosed()) {
            return;
        }
        final long request = ++refreshRequest;
        feedback.setOperationBusy(true, preserveFeedback ? null : i18n.text(PLUGINS_REFRESHING_KEY));
        try {
            executor.execute(() -> {
                final List<CorePluginManagement.PluginInfo> installed;
                try {
                    installed = plugins.plugins();
                    displayNameCacher.accept(installed);
                } catch (RuntimeException failure) {
                    feedback.onEdt(() -> onFailed.accept(request, failure));
                    return;
                }
                CorePluginManagement.PendingChanges pending;
                try {
                    pending = plugins.pendingChanges();
                } catch (RuntimeException unavailable) {
                    pending = new CorePluginManagement.PendingChanges("", pendingUnavailableCode, List.of());
                }
                final RefreshSnapshot snapshot = new RefreshSnapshot(
                        request,
                        installed,
                        pending,
                        safeRestrictedModeStatus(),
                        safeStartupSummary(),
                        preserveFeedback);
                feedback.onEdt(() -> onLoaded.accept(snapshot));
            });
        } catch (RejectedExecutionException rejected) {
            feedback.setOperationBusy(false, null);
        }
    }

    /**
     * Returns the initial restricted-mode status before the first background refresh completes.
     *
     * @return initial restricted-mode status reflecting session safe mode if active
     */
    public CorePluginManagement.RestrictedModeStatus initialRestrictedModeStatus() {
        if (sessionSafeMode && !sessionSafeModeReleased.getAsBoolean()) {
            return new CorePluginManagement.RestrictedModeStatus(false, true, true, 0, 0);
        }
        return CorePluginManagement.RestrictedModeStatus.inactive();
    }

    /**
     * Queries the current restricted-mode status, falling back safely if the service throws.
     *
     * @return observed restricted-mode status, never {@code null}
     */
    public CorePluginManagement.RestrictedModeStatus safeRestrictedModeStatus() {
        CorePluginManagement.RestrictedModeStatus observed;
        try {
            observed = plugins.restrictedModeStatus();
        } catch (RuntimeException unavailable) {
            observed = null;
        }
        if (observed == null) {
            observed = CorePluginManagement.RestrictedModeStatus.inactive();
        }
        if (sessionSafeMode
                && !sessionSafeModeReleased.getAsBoolean()
                && !observed.active()
                && !observed.persistedSafeMode()
                && !observed.sessionSafeMode()) {
            return new CorePluginManagement.RestrictedModeStatus(
                    false, true, true, observed.pausedCount(), observed.restartRequiredCount());
        }
        return observed;
    }

    /**
     * Queries the plugin startup timing summary, returning empty if unavailable or on failure.
     *
     * @return optional startup timing summary
     */
    public Optional<CorePluginManagement.StartupSummary> safeStartupSummary() {
        try {
            final Optional<CorePluginManagement.StartupSummary> summary = plugins.startupSummary();
            return summary == null ? Optional.empty() : summary;
        } catch (RuntimeException unavailable) {
            return Optional.empty();
        }
    }

    /**
     * Formats a plugin startup timing summary for display in the dialog header.
     *
     * @param summary startup timing summary
     * @return localized startup summary string
     */
    public String formatStartupSummary(final CorePluginManagement.StartupSummary summary) {
        final String windowText = Long.toString(summary.loadWindowMillis());
        if (summary.edtWaitMillis() > 0L) {
            final String edtText = Long.toString(summary.edtWaitMillis());
            return i18n.contains(PLUGINS_STARTUP_SUMMARY_WITH_EDT_KEY)
                    ? i18n.format(PLUGINS_STARTUP_SUMMARY_WITH_EDT_KEY, windowText, edtText)
                    : "Startup: " + windowText + " ms (EDT wait: " + edtText + " ms)";
        }
        return i18n.contains(PLUGINS_STARTUP_SUMMARY_KEY)
                ? i18n.format(PLUGINS_STARTUP_SUMMARY_KEY, windowText)
                : "Startup: " + windowText + " ms";
    }
}
