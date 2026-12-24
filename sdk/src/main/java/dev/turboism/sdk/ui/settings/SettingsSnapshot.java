package dev.turboism.sdk.ui.settings;

import java.util.List;
import java.util.Objects;
import java.util.OptionalInt;

/** Immutable runtime aggregate consumed by the shared settings window renderer. */
public final class SettingsSnapshot {
    private SettingsSnapshot() {}

    /**
     * One plugin-owned contribution in the rendered aggregate.
     *
     * @param pluginId the plugin ID
     * @param contribution the contribution
     */
    public record Entry(String pluginId, SettingsContribution contribution) {
        /**
         * Creates a new {@code Entry} instance.
         *
         * @param pluginId the plugin ID
         * @param contribution the contribution
         */
        public Entry {
            pluginId = Objects.requireNonNull(pluginId, "pluginId");
            contribution = Objects.requireNonNull(contribution, "contribution");
        }
    }

    /**
     * One normalized settings tab and its ordered contributions.
     *
     * @param id the ID
     * @param title the title
     * @param index the index
     * @param contributions the contributions
     */
    public record Tab(String id, String title, OptionalInt index, List<Entry> contributions) {
        /**
         * Creates a new {@code Tab} instance.
         *
         * @param id the ID
         * @param title the title
         * @param index the index
         * @param contributions the contributions
         */
        public Tab {
            id = Objects.requireNonNull(id, "id");
            title = Objects.requireNonNull(title, "title");
            index = Objects.requireNonNull(index, "index");
            contributions = List.copyOf(Objects.requireNonNull(contributions, "contributions"));
        }

        /**
         * Creates a new {@code Tab} instance.
         *
         * @param id the ID
         * @param title the title
         * @param contributions the contributions
         */
        public Tab(final String id, final String title, final List<Entry> contributions) {
            this(id, title, OptionalInt.empty(), contributions);
        }
    }
}
