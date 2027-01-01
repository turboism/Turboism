package dev.turboism.exportsettings.dialog;

import dev.turboism.internal.Requirements;
import java.awt.Window;
import java.util.Objects;
import java.util.function.Consumer;

/**
 * Immutable, plugin-localized option snapshot carried across the native dialog boundary.
 *
 * <p>The label is resolved by the owning plugin before the snapshot is created, so the
 * native bridge never performs localization and never exposes a host or Swing type.
 * Ownership is preserved as the plugin id plus the plugin generation captured when the
 * snapshot was taken. An optional {@link SettingsAction} lets the dialog expose an inline
 * button right below the option checkbox to open the plugin's settings modal.</p>
 *
 * @param optionId the option id
 * @param label the label
 * @param pluginId the plugin id
 * @param pluginGeneration the plugin generation
 * @param settingsAction the settings action
 */
public record ExportSettingsOptionSnapshot(
        String optionId, String label, String pluginId, long pluginGeneration, SettingsAction settingsAction) {

    /**
     * Optional button action attached below an export-settings option to edit plugin settings.
     *
     * @param label the label
     * @param onOpen the on open
     */
    public record SettingsAction(String label, Consumer<Window> onOpen) {
        /**
         * Validates button label and click callback.
         *
         * @param label the label
         * @param onOpen the on open
         */
        public SettingsAction {
            label = Requirements.text(label, "label");
            onOpen = Objects.requireNonNull(onOpen, "onOpen");
        }
    }

    /**
     * Creates a new {@code ExportSettingsOptionSnapshot} instance.
     *
     * @param optionId the option id
     * @param label the label
     * @param pluginId the plugin id
     * @param pluginGeneration the plugin generation
     * @param settingsAction the settings action
     */
    public ExportSettingsOptionSnapshot {
        optionId = Requirements.text(optionId, "optionId");
        label = Objects.requireNonNull(label, "label");
        pluginId = Requirements.text(pluginId, "pluginId");
        if (pluginGeneration < 0L) {
            throw new IllegalArgumentException("pluginGeneration must not be negative");
        }
    }

    /**
     * Creates an option snapshot without an inline settings action button.
     *
     * @param optionId the option id
     * @param label the label
     * @param pluginId the plugin id
     * @param pluginGeneration the plugin generation
     */
    public ExportSettingsOptionSnapshot(
            final String optionId, final String label, final String pluginId, final long pluginGeneration) {
        this(optionId, label, pluginId, pluginGeneration, null);
    }
}
