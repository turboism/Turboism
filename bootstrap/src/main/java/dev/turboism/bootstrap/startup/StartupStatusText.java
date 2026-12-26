package dev.turboism.bootstrap.startup;

import dev.turboism.i18n.CubismHostLocale;
import dev.turboism.i18n.PluginLocaleResolver;
import java.util.Locale;
import java.util.ResourceBundle;
import java.util.function.Consumer;

/**
 * Localized progress text for the startup loading window.
 *
 * <p>The window appears before the runtime resolves its own locale, so this class resolves the
 * sources that exist that early through the runtime's frozen {@link PluginLocaleResolver}
 * precedence: the {@code turboism.locale} operator property, then the language already applied to
 * the process default by the launcher or the Cubism host, then the JVM display locale. Sharing that
 * resolver keeps the splash and the editor chrome on one language, and normalizes a script-less
 * {@code zh} to {@code zh-Hans} or {@code zh-Hant} by country. The runtime's persisted locale
 * configuration is the one source this class cannot read: the splash runs before the configuration
 * is loaded.
 *
 * <p>Catalogs ship in this package under {@link #BUNDLE} in the framework's {@code en},
 * {@code ja}, {@code ko}, {@code zh-Hans} and {@code zh-Hant} matrix. An unsupported language
 * degrades to the English baseline, and a missing or unreadable catalog degrades to the caller's
 * baseline text: optional startup feedback must never fail the bootstrap.
 */
final class StartupStatusText {

    /**
     * Catalog family in this package. The agent is a fat JAR, so the runtime's own
     * {@code META-INF/turboism/i18n/messages} bundle shares the archive: a distinct name keeps the
     * splash text and the editor chrome from resolving each other's keys.
     */
    static final String BUNDLE = "dev.turboism.bootstrap.messages";

    /**
     * Resolves without a default-locale fallback: an unsupported language must degrade to the
     * English base catalog instead of borrowing the language the build machine happened to use.
     */
    private static final ResourceBundle.Control NO_FALLBACK =
            ResourceBundle.Control.getNoFallbackControl(ResourceBundle.Control.FORMAT_DEFAULT);

    /** Receives the resolver's locale-source diagnostics; the splash has no log owner this early. */
    private static final Consumer<String> IGNORED_DIAGNOSTICS = ignored -> {};

    private final Locale locale;

    private StartupStatusText(final Locale locale) {
        this.locale = locale;
    }

    /**
     * Resolves the locale the window runs with for this launch.
     *
     * @return the localized text source for the resolved locale
     */
    static StartupStatusText resolve() {
        return new StartupStatusText(PluginLocaleResolver.resolveStartup(
                "", CubismHostLocale.resolve(), Locale.getDefault(Locale.Category.DISPLAY), IGNORED_DIAGNOSTICS));
    }

    /**
     * Test seam: fixes the locale so the rendered progress text is reproducible across machines.
     *
     * @param locale effective locale, or {@code null} for English
     * @return the localized text source for {@code locale}
     */
    static StartupStatusText forLocale(final Locale locale) {
        return new StartupStatusText(locale == null ? Locale.ENGLISH : locale);
    }

    /**
     * Looks up {@code key} in this locale's catalog.
     *
     * @param key catalog key
     * @param baseline text returned when the catalog, the key or its value is unusable
     * @return the localized text, or {@code baseline}
     */
    String text(final String key, final String baseline) {
        try {
            final ResourceBundle bundle = ResourceBundle.getBundle(BUNDLE, locale, NO_FALLBACK);
            if (!bundle.containsKey(key)) return baseline;
            final String value = bundle.getString(key);
            return value == null || value.isBlank() ? baseline : value;
        } catch (RuntimeException absentOrUnreadable) {
            // Feedback-only resource: any catalog fault falls back instead of failing the launch.
            return baseline;
        }
    }
}
