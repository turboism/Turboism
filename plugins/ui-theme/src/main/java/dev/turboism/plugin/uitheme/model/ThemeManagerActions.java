package dev.turboism.plugin.uitheme.model;

/** Callbacks invoked when the user triggers actions inside the theme manager view. */
public interface ThemeManagerActions {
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
