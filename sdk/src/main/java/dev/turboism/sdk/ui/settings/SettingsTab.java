package dev.turboism.sdk.ui.settings;

import java.util.Objects;
import java.util.OptionalInt;

/**
 * Stable identity and presentation metadata for a settings tab.
 *
 * @param id the ID
 * @param title the title
 * @param index the index
 */
public record SettingsTab(String id, String title, OptionalInt index) {
    /**
     * Creates a new {@code SettingsTab} instance.
     *
     * @param id the ID
     * @param title the title
     * @param index the index
     */
    public SettingsTab {
        Objects.requireNonNull(id, "id");
        if (!SettingsContracts.TAB_ID_PATTERN.matcher(id).matches()) {
            throw new IllegalArgumentException("id must be a lowercase settings tab id");
        }
        title = SettingsContracts.requireText(title, "title", SettingsContracts.MAX_TAB_TITLE_LENGTH);
        index = Objects.requireNonNull(index, "index");
    }

    /**
     * Creates a new {@code SettingsTab} instance.
     *
     * @param id the ID
     * @param title the title
     */
    public SettingsTab(final String id, final String title) {
        this(id, title, OptionalInt.empty());
    }
}
