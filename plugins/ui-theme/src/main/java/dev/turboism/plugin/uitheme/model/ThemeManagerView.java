package dev.turboism.plugin.uitheme.model;

import java.util.List;

/** View abstraction for the theme manager window, decoupling services from Swing UI types. */
public interface ThemeManagerView {

    /**
     * Replaces the list of theme items and optionally selects the preferred theme id.
     *
     * @param items the items
     * @param preferredSelectionId the preferred selection id
     */
    void updateItems(List<ThemeItem> items, String preferredSelectionId);

    /** Shows or brings the theme manager window to the front. */
    void showDialog();

    /**
     * Updates the busy state and optional status text of the window.
     *
     * @param busy whether an action is in progress
     * @param busyMessage the status message to display while busy
     */
    void setBusy(boolean busy, String busyMessage);

    /**
     * Shows an inline status banner message with the given severity level.
     *
     * @param level the severity level
     * @param message the status message
     */
    void showStatus(String level, String message);
}
