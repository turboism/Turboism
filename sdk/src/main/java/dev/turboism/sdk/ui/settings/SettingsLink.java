package dev.turboism.sdk.ui.settings;

import java.net.URI;
import java.util.Locale;
import java.util.Objects;

/**
 * One user-initiated HTTPS link offered after a settings change is rejected.
 *
 * @param label the label
 * @param uri the URI
 * @param openFailureMessage the open failure message
 */
public record SettingsLink(String label, URI uri, String openFailureMessage) {
    /**
     * Creates a new {@code SettingsLink} instance.
     *
     * @param label the label
     * @param uri the URI
     * @param openFailureMessage the open failure message
     */
    public SettingsLink {
        label = SettingsContracts.requireText(label, "label", SettingsContracts.MAX_LINK_LABEL_LENGTH);
        uri = Objects.requireNonNull(uri, "uri");
        final String scheme = uri.getScheme() == null ? "" : uri.getScheme().toLowerCase(Locale.ROOT);
        if (!"https".equals(scheme) || uri.getHost() == null || uri.getHost().isBlank()) {
            throw new IllegalArgumentException("settings links must use an absolute HTTPS URI");
        }
        openFailureMessage = SettingsContracts.requireText(
                openFailureMessage, "openFailureMessage", SettingsContracts.MAX_NOTE_LENGTH);
    }
}
