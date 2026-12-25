package dev.turboism.shell;

import dev.turboism.internal.TurboismEndpoints;
import dev.turboism.internal.core.CorePluginManagement;
import dev.turboism.internal.core.CoreUpdateService;
import dev.turboism.internal.core.UpdateNotesService;
import dev.turboism.sdk.i18n.PluginLocalization;
import java.util.Objects;

/** Owns the framework updates and post-update release-notes windows. */
final class UpdateWindows {

    /** Fixed first-party download page; the client never opens a URL taken from the feed. */
    static final String UPDATE_DOWNLOAD_PAGE = TurboismEndpoints.DOWNLOAD_PAGE_URL;

    private static volatile Runnable testUpdatesWindowObserver;

    private final PluginLocalization i18n;
    private final CorePluginManagement plugins;
    private final Runnable openPluginManagement;
    private final ShellWindowHost.WindowSlot<FrameworkUpdatesWindow> updatesSlot;
    private final ShellWindowHost.WindowSlot<UpdateNotesWindow> updateNotesSlot;

    UpdateWindows(final ShellWindowHost windowHost, final PluginLocalization i18n, final CorePluginManagement plugins) {
        this(windowHost, i18n, plugins, null);
    }

    UpdateWindows(
            final ShellWindowHost windowHost,
            final PluginLocalization i18n,
            final CorePluginManagement plugins,
            final Runnable openPluginManagement) {
        Objects.requireNonNull(windowHost, "windowHost");
        this.i18n = Objects.requireNonNull(i18n, "i18n");
        this.plugins = Objects.requireNonNull(plugins, "plugins");
        this.openPluginManagement = openPluginManagement;
        this.updatesSlot = windowHost.windowSlot(FrameworkUpdatesWindow::close);
        this.updateNotesSlot = windowHost.windowSlot(UpdateNotesWindow::dispose);
    }

    /** Opens or focuses the framework updates window. */
    void showUpdates(final CoreUpdateService updates) {
        final Runnable observer = testUpdatesWindowObserver;
        if (observer != null) {
            observer.run();
            return;
        }
        updatesSlot.openOrFocus(
                () -> new FrameworkUpdatesWindow(i18n, updates, plugins, openPluginManagement),
                FrameworkUpdatesWindow::show);
    }

    /**
     * Opens the post-update release-notes card.
     *
     * <p>{@code dismissed} runs once per user dismissal so the caller persists the seen version;
     * shell teardown never triggers it.</p>
     */
    void showUpdateNotes(final UpdateNotesService.ReleaseNotes notes, final Runnable dismissed) {
        Objects.requireNonNull(notes, "notes");
        Objects.requireNonNull(dismissed, "dismissed");
        updateNotesSlot.replaceAndShow(() -> new UpdateNotesWindow(i18n, notes, dismissed), UpdateNotesWindow::show);
    }

    /** Test seam: returns the active release-notes window, or {@code null} before first open. */
    UpdateNotesWindow updateNotesWindowForTesting() {
        return updateNotesSlot.current();
    }

    /**
     * Replaces the updates window with a test observer to record open requests without showing a
     * modal dialog.
     */
    static void setTestUpdatesWindowObserver(final Runnable observer) {
        testUpdatesWindowObserver = Objects.requireNonNull(observer, "observer");
    }

    /** Clears the test observer for the updates window. */
    static void clearTestUpdatesWindowObserver() {
        testUpdatesWindowObserver = null;
    }
}
