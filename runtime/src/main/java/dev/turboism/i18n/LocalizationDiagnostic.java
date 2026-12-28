package dev.turboism.i18n;

import dev.turboism.internal.Requirements;

/**
 * Sanitized runtime-owned localization diagnostic.
 *
 * @param code the code
 * @param pluginId the plugin id
 * @param key the key
 * @param locale the locale
 * @param message the message
 */
public record LocalizationDiagnostic(String code, String pluginId, String key, String locale, String message) {
    /**
     * Creates a new {@code LocalizationDiagnostic} instance.
     *
     * @param code the code
     * @param pluginId the plugin id
     * @param key the key
     * @param locale the locale
     * @param message the message
     */
    public LocalizationDiagnostic {
        code = Requirements.text(code, "code");
        pluginId = Requirements.text(pluginId, "pluginId");
        key = key == null ? "" : key;
        locale = locale == null ? "" : locale;
        message = Requirements.text(message, "message");
    }
}
