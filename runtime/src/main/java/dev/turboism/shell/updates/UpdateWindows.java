package dev.turboism.shell.updates;

import dev.turboism.internal.TurboismEndpoints;
import dev.turboism.internal.core.CorePluginManagement;
import dev.turboism.internal.core.CoreUpdateService;
import dev.turboism.internal.core.UpdateNotesService;
import dev.turboism.sdk.i18n.PluginLocalization;
import dev.turboism.shell.shared.ShellWindowHost;
import java.util.Objects;

/** Owns the framework updates and post-update release-notes windows. */
public final class UpdateWindows {

    /** Fixed first-party download page; the client never opens a URL taken from the feed. */
    public static final String UPDATE_DOWNLOAD_PAGE = TurboismEndpoints.DOWNLOAD_PAGE_URL;

    private static volatile Runnable testUpdatesWindowObserver;

    private final PluginLocalization i18n;
    private final CorePluginManagement plugins;
    private final Runnable openPluginManagement;
    private final ShellWindowHost.WindowSlot<FrameworkUpdatesWindow> updatesSlot;
    private final ShellWindowHost.WindowSlot<UpdateNotesWindow> updateNotesSlot;

    /**
     * Creates update window controllers without a plugin-management navigation callback.
     *
     * @param windowHost the window host
     * @param i18n the i18n
     * @param plugins the plugins
     */
    public UpdateWindows(
            final ShellWindowHost windowHost, final PluginLocalization i18n, final CorePluginManagement plugins) {
        this(windowHost, i18n, plugins, null);
    }

    /**
     * Creates update window controllers with an optional plugin-management navigation callback.
     *
     * @param windowHost the window host
     * @param i18n the i18n
     * @param plugins the plugins
     * @param openPluginManagement the open plugin management
     */
    public UpdateWindows(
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

    /**
     * Opens or focuses the framework updates window.
     *
     * @param updates the updates
     */
    public void showUpdates(final CoreUpdateService updates) {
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
     * @param notes the notes
     * @param dismissed the dismissed
     */
    public void showUpdateNotes(final UpdateNotesService.ReleaseNotes notes, final Runnable dismissed) {
        Objects.requireNonNull(notes, "notes");
        Objects.requireNonNull(dismissed, "dismissed");
        updateNotesSlot.replaceAndShow(() -> new UpdateNotesWindow(i18n, notes, dismissed), UpdateNotesWindow::show);
    }

    /**
     * Test seam: returns the active release-notes window, or {@code null} before first open.
     *
     * @return the result
     */
    public UpdateNotesWindow updateNotesWindowForTesting() {
        return updateNotesSlot.current();
    }

    /**
     * Replaces the updates window with a test observer to record open requests without showing a
     * modal dialog.
     * @param observer the observer
     */
    public static void setTestUpdatesWindowObserver(final Runnable observer) {
        testUpdatesWindowObserver = Objects.requireNonNull(observer, "observer");
    }

    /** Clears the test observer for the updates window. */
    public static void clearTestUpdatesWindowObserver() {
        testUpdatesWindowObserver = null;
    }
}
