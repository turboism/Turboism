package dev.turboism.ui.table;

import java.text.MessageFormat;
import java.util.Locale;
import java.util.MissingResourceException;
import java.util.Objects;
import java.util.ResourceBundle;

/** Framework-owned localized chrome strings for the Scene palette table overlay. */
final class SceneTableText {

    private static final String BUNDLE = "dev.turboism.ui.table.messages";

    private SceneTableText() {}

    /**
     * Resolves one Scene-table message key for {@code locale}.
     *
     * @param locale host UI locale; {@code null} resolves to English
     * @param key message bundle key
     * @return localized text, or {@code key} when absent
     */
    static String text(final Locale locale, final String key) {
        Objects.requireNonNull(key, "key");
        final ResourceBundle bundle = ResourceBundle.getBundle(BUNDLE, locale == null ? Locale.ENGLISH : locale);
        try {
            return bundle.getString(key);
        } catch (MissingResourceException missing) {
            return key;
        }
    }

    /** Formats one Scene-table message with positional arguments for {@code locale}. */
    static String format(final Locale locale, final String key, final Object... arguments) {
        return new MessageFormat(text(locale, key), Locale.ROOT).format(arguments);
    }
}
