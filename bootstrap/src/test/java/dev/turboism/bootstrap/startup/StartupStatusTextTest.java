package dev.turboism.bootstrap.startup;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

/**
 * Contract of the window's progress catalog: every language the framework ships carries its own
 * reviewed text, an unsupported language degrades to English, and an absent key keeps the caller's
 * baseline so optional feedback can never fail the launch.
 */
class StartupStatusTextTest {

    private static final String OPERATOR_LOCALE_PROPERTY = "turboism.locale";

    /** Sentinel no catalog holds, so a missing key is reported instead of silently accepted. */
    private static final String ABSENT = "<absent>";

    @AfterEach
    void clearOperatorLocale() {
        System.clearProperty(OPERATOR_LOCALE_PROPERTY);
    }

    @Test
    void everySupportedLanguageResolvesItsOwnPluginProgressText() {
        final Map<Locale, String> expected = new LinkedHashMap<>();
        expected.put(Locale.ENGLISH, "Loading plugins…");
        expected.put(Locale.forLanguageTag("ja"), "プラグインを読み込んでいます…");
        expected.put(Locale.forLanguageTag("ko"), "플러그인을 불러오는 중…");
        expected.put(Locale.forLanguageTag("zh-Hans"), "正在加载插件…");
        expected.put(Locale.forLanguageTag("zh-Hant"), "正在載入外掛…");

        expected.forEach((locale, text) -> assertEquals(
                text,
                StartupStatusText.forLocale(locale).text(StartupLoadingWindow.Phase.PLUGINS.key, ABSENT),
                locale.toLanguageTag()));
    }

    /**
     * The code baseline must equal the English catalog value, so editing one without the other
     * cannot ship two different wordings for the same phase.
     */
    @Test
    void everyPhaseBaselineMatchesTheShippedEnglishCatalog() {
        for (final StartupLoadingWindow.Phase phase : StartupLoadingWindow.Phase.values()) {
            assertEquals(
                    phase.baseline, StartupStatusText.forLocale(Locale.ENGLISH).text(phase.key, ABSENT), phase.name());
        }
    }

    @Test
    void unsupportedLanguageFallsBackToTheEnglishCatalogInsteadOfTheMachineDefault() {
        assertEquals(
                "Loading plugins…",
                StartupStatusText.forLocale(Locale.FRENCH).text(StartupLoadingWindow.Phase.PLUGINS.key, ABSENT));
    }

    /** A script-less {@code zh} must not fall through to English: Simplified is the documented default. */
    @Test
    void scriptlessChineseResolvesSimplifiedChinese() {
        assertEquals(
                "正在加载插件…",
                StartupStatusText.forLocale(Locale.forLanguageTag("zh"))
                        .text(StartupLoadingWindow.Phase.PLUGINS.key, ABSENT));
    }

    @Test
    void absentKeyKeepsTheBaseline() {
        assertEquals(ABSENT, StartupStatusText.forLocale(Locale.ENGLISH).text("startup.status.absent", ABSENT));
    }

    @Test
    void operatorLocalePropertySelectsTheWindowLanguage() {
        System.setProperty(OPERATOR_LOCALE_PROPERTY, "ko");

        assertEquals("플러그인을 불러오는 중…", StartupStatusText.resolve().text(StartupLoadingWindow.Phase.PLUGINS.key, ABSENT));
    }
}
