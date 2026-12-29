package dev.turboism.plugin.uitheme.service;

import dev.turboism.sdk.i18n.PluginLocalization;
import dev.turboism.sdk.ui.UiHostColorMode;
import java.awt.Window;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import javax.swing.SwingUtilities;

/**
 * Service-owned view port for the theme manager window so {@link ThemeManagerService} remains
 * decoupled from concrete Swing implementations in {@code dev.turboism.plugin.uitheme.ui}.
 */
public interface ThemeManagerView {

    /** Category of a theme entry shown in the manager list. */
    enum ThemeKind {
        /** Native host appearance preset. */
        NATIVE,
        /** Bundled built-in theme package. */
        BUILTIN,
        /** User-created or imported custom theme package. */
        CUSTOM
    }

    /**
     * Immutable presentation row for one theme entry in the manager list and detail table.
     *
     * @param id the theme identifier
     * @param name the display name
     * @param kind the theme category
     * @param version the package version string
     * @param baseLabel the localized base mode label
     * @param description the theme description
     * @param author the theme author
     * @param url the optional theme homepage URL
     * @param active whether this theme is currently active
     */
    record ThemeItem(
            String id,
            String name,
            ThemeKind kind,
            String version,
            String baseLabel,
            String description,
            String author,
            String url,
            boolean active) {

        /**
         * Creates a validated {@code ThemeItem} instance with blank optional fields normalized.
         *
         * @param id the theme identifier
         * @param name the display name
         * @param kind the theme category
         * @param version the package version string
         * @param baseLabel the localized base mode label
         * @param description the theme description
         * @param author the theme author
         * @param url the optional theme homepage URL
         * @param active whether this theme is currently active
         */
        public ThemeItem {
            id = Objects.requireNonNull(id, "id");
            name = Objects.requireNonNull(name, "name");
            kind = Objects.requireNonNull(kind, "kind");
            version = version == null || version.isBlank() ? "-" : version;
            baseLabel = baseLabel == null || baseLabel.isBlank() ? "-" : baseLabel;
            description = description == null || description.isBlank() ? "-" : description;
            author = author == null || author.isBlank() ? "-" : author;
            url = url == null ? "" : url.trim();
        }

        /**
         * Convenience constructor defaulting {@code active} to {@code false}.
         *
         * @param id the theme identifier
         * @param name the display name
         * @param kind the theme category
         * @param version the package version string
         * @param baseLabel the localized base mode label
         * @param description the theme description
         * @param author the theme author
         * @param url the optional theme homepage URL
         */
        public ThemeItem(
                final String id,
                final String name,
                final ThemeKind kind,
                final String version,
                final String baseLabel,
                final String description,
                final String author,
                final String url) {
            this(id, name, kind, version, baseLabel, description, author, url, false);
        }

        /**
         * Returns {@code true} if this theme can be exported as a package.
         *
         * @return {@code true} if exportable
         */
        public boolean canExport() {
            return kind != ThemeKind.NATIVE;
        }

        /**
         * Returns {@code true} if this theme is a user custom theme that can be deleted.
         *
         * @return {@code true} if deletable
         */
        public boolean canDelete() {
            return kind == ThemeKind.CUSTOM;
        }
    }

    /** Callbacks invoked when the user triggers actions inside the theme manager view. */
    interface Actions {
        /**
         * Applies the selected theme id.
         *
         * @param themeId the theme id
         */
        void onApply(String themeId);

        /** Opens the theme editor to create a new theme. */
        void onNewTheme();

        /**
         * Opens the theme editor for the selected theme id.
         *
         * @param themeId the theme id
         */
        void onEditTheme(String themeId);

        /** Starts importing a theme package from disk. */
        void onImportPackage();

        /**
         * Starts exporting the selected theme id to a package file.
         *
         * @param themeId the theme id
         */
        void onExportTheme(String themeId);

        /**
         * Starts deleting the selected custom theme id.
         *
         * @param themeId the theme id
         */
        void onDeleteTheme(String themeId);

        /** Opens the plugin's theme directory in the host file manager. */
        void onOpenDirectory();

        /** Reloads theme packages from disk. */
        void onReload();

        /** Invoked when the dialog is closed. */
        void onClose();
    }

    /** Factory seam for creating a {@link ThemeManagerView} on the EDT. */
    @FunctionalInterface
    interface Factory {
        /**
         * Creates a theme manager view, returning empty in headless environments.
         *
         * @param owner the owner window, or {@code null}
         * @param localization the plugin localization bundle
         * @param colorMode the active host color mode
         * @param actions the action callbacks
         * @return the created view, or empty when unavailable
         */
        Optional<? extends ThemeManagerView> create(
                Window owner, PluginLocalization localization, UiHostColorMode colorMode, Actions actions);
    }

    /** Shows the dialog and brings it to front. Must be called on the EDT. */
    void showDialog();

    /**
     * Replaces the list items and selects {@code preferredSelectionId} if present.
     *
     * @param items the items to display
     * @param preferredSelectionId the preferred theme id to select, or {@code null} to preserve selection
     */
    void updateItems(List<ThemeItem> items, String preferredSelectionId);

    /**
     * Displays an inline status banner message in the dialog.
     *
     * @param level the severity level (for example {@code INFO} or {@code WARNING})
     * @param message the localized status message
     */
    void showStatus(String level, String message);

    /**
     * Toggles the busy state of the dialog while an asynchronous action is running.
     *
     * @param busy whether an action is in progress
     * @param busyMessage optional localized busy message
     */
    void setBusy(boolean busy, String busyMessage);

    /**
     * Executes {@code task} immediately on the EDT if already on it, otherwise schedules via
     * {@link SwingUtilities#invokeLater(Runnable)}.
     *
     * @param task the task to run on the EDT
     */
    static void runOnEdt(final Runnable task) {
        if (SwingUtilities.isEventDispatchThread()) {
            task.run();
        } else {
            SwingUtilities.invokeLater(task);
        }
    }
}
