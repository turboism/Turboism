package dev.turboism.shell.shared;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.turboism.internal.core.CorePluginManagement.OperationResult;
import dev.turboism.pluginmanagement.CoordinatedPluginUpdateService.CompatibilityStatus;
import dev.turboism.pluginmanagement.CoordinatedPluginUpdateService.CoordinatedUpdateException;
import dev.turboism.pluginmanagement.CoordinatedPluginUpdateService.ExplanationReason;
import dev.turboism.pluginmanagement.CoordinatedPluginUpdateService.PluginUpdateRow;
import dev.turboism.pluginmanagement.PluginMarketService.PluginMarketStatus;
import dev.turboism.pluginmanagement.PluginMarketService.StatusType;
import dev.turboism.pluginmanagement.PluginReleaseCompatibility.CompatibilityDetail;
import dev.turboism.pluginmanagement.PluginReleaseCompatibility.Rejection;
import dev.turboism.script.host.PythonInterpreterPreflight;
import dev.turboism.sdk.i18n.PluginLocalization;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.text.MessageFormat;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Properties;
import java.util.Set;
import java.util.TreeSet;
import javax.swing.SwingUtilities;
import org.junit.jupiter.api.Test;

/**
 * Verifies resource bundle key parity across all 6 message bundles and end-to-end localization of
 * {@link ShellResultLocalizer}, {@link UpdateFailureFormatter}, and {@link ActionFeedback} across
 * all 5 supported locales without raw English leakage or internal error code prefixes.
 */
public class ShellResultLocalizerTest {

    private static final Map<String, Locale> BUNDLES = orderedBundles();

    private static Map<String, Locale> orderedBundles() {
        final Map<String, Locale> map = new LinkedHashMap<>();
        map.put("META-INF/turboism/i18n/messages.properties", Locale.ENGLISH);
        map.put("META-INF/turboism/i18n/messages_en.properties", Locale.ENGLISH);
        map.put("META-INF/turboism/i18n/messages_zh_Hans.properties", Locale.forLanguageTag("zh-Hans"));
        map.put("META-INF/turboism/i18n/messages_zh_Hant.properties", Locale.forLanguageTag("zh-Hant"));
        map.put("META-INF/turboism/i18n/messages_ja.properties", Locale.JAPANESE);
        map.put("META-INF/turboism/i18n/messages_ko.properties", Locale.KOREAN);
        return map;
    }

    @Test
    void allSixMessageBundlesHaveIdenticalKeySets() throws Exception {
        final Properties base = loadProperties("META-INF/turboism/i18n/messages.properties");
        final Set<String> baseKeys = new TreeSet<>(base.stringPropertyNames());
        for (final String bundlePath : BUNDLES.keySet()) {
            final Properties props = loadProperties(bundlePath);
            final Set<String> keys = new TreeSet<>(props.stringPropertyNames());
            final Set<String> missing = new TreeSet<>(baseKeys);
            missing.removeAll(keys);
            final Set<String> extra = new TreeSet<>(keys);
            extra.removeAll(baseKeys);
            assertTrue(missing.isEmpty(), "Missing keys in " + bundlePath + ": " + missing);
            assertTrue(extra.isEmpty(), "Extra keys in " + bundlePath + ": " + extra);
        }
    }

    @Test
    void operationResultsLocalizeAcrossAllFiveLocalesWithoutEnglishLeakage() throws Exception {
        final List<OperationResult> acceptedCases = List.of(
                OperationResult.accepted("PLUGIN_HOT_APPLIED", "Raw English hot applied"),
                OperationResult.accepted("PLUGIN_INSTALL_PENDING", "Raw English install pending"),
                OperationResult.accepted("PLUGIN_UNINSTALL_PENDING", "Raw English uninstall pending"),
                OperationResult.accepted("PLUGIN_ENABLE_PENDING", "Raw English enable pending"),
                OperationResult.accepted("PLUGIN_DISABLE_PENDING", "Raw English disable pending"),
                OperationResult.accepted("PLUGIN_DISABLE_ALL_NONE", "Raw English disable none"),
                OperationResult.accepted("PLUGIN_DISABLE_ALL_APPLIED", "Raw English disable all"),
                OperationResult.accepted("PLUGIN_DISABLE_ALL_PENDING", "Raw English disable all pending"),
                OperationResult.accepted("PLUGIN_PENDING_DISCARDED", "Raw English discarded"));

        final List<OperationResult> rejectedCases = List.of(
                OperationResult.rejected("PLUGIN_PENDING_RECOVERY_REQUIRED", "Raw English recovery"),
                OperationResult.rejected("PLUGIN_FRAMEWORK_RECOVERY_PENDING", "Raw English fw recovery"),
                OperationResult.rejected("TURBOISM_API_INCOMPATIBLE", "Raw English api mismatch"),
                OperationResult.rejected("PLUGIN_HOT_UPDATE_ROLLED_BACK", "Raw English rolled back"),
                OperationResult.rejected("PLUGIN_CORE_PROTECTED", "Raw English core protected"),
                OperationResult.rejected("PLUGIN_NOT_INSTALLED", "Raw English not installed"),
                OperationResult.rejected("PLUGIN_CONFIG_REJECTED", "Raw English config rejected"),
                OperationResult.rejected("PLUGIN_INSTALL_FAILED", "Raw English install failed"),
                OperationResult.rejected("PLUGIN_DOWNGRADE_NOT_ALLOWED", "Raw English downgrade"),
                OperationResult.rejected("PLUGIN_INCOMPATIBLE", "Raw English incompatible"),
                OperationResult.rejected("PLUGIN_DOWNLOAD_FAILED", "Raw English download failed"),
                OperationResult.rejected("PLUGIN_ARTIFACT_HASH_MISMATCH", "Raw English hash mismatch"),
                OperationResult.rejected("PLUGIN_PENDING_CONFLICT", "Raw English pending conflict"),
                OperationResult.rejected("PLUGIN_PENDING_BUSY", "Raw English pending busy"),
                OperationResult.rejected("PLUGIN_PENDING_UNAVAILABLE", "Raw English unavailable"),
                OperationResult.rejected("PLUGIN_PENDING_EMPTY", "Raw English empty"),
                OperationResult.rejected("PLUGIN_RETIRED_ID", "Raw English retired"),
                OperationResult.rejected("PLUGIN_UNSUPPORTED_PACKAGE_FORMAT", "Raw English unsupported format"),
                OperationResult.rejected("PLUGIN_DEPENDENCY_MISSING", "Raw English missing dep"),
                OperationResult.rejected("PLUGIN_DEPENDENCY_INCOMPATIBLE", "Raw English incompatible dep"),
                OperationResult.rejected("PLUGIN_BATCH_PARTIAL_FAILED", "Raw English partial batch"),
                OperationResult.rejected("PLUGIN_INSTALL_BUSY", "Raw English install busy"),
                OperationResult.rejected("PYTHON_PLUGIN_ZIP_INVALID", "Raw English zip invalid"),
                OperationResult.rejected("PLUGIN_ZIP_TOO_LARGE", "Raw English zip large"),
                OperationResult.rejected(PythonInterpreterPreflight.CODE_RUNTIME_UNAVAILABLE, "Raw English no python"),
                OperationResult.rejected(PythonInterpreterPreflight.CODE_VERSION_UNAVAILABLE, "Raw English no py ver"),
                OperationResult.rejected(
                        PythonInterpreterPreflight.CODE_VERSION_INCOMPATIBLE, "Raw English bad py ver"),
                OperationResult.rejected("UNKNOWN_INTERNAL_CODE", "Raw English secret diagnostic"));

        for (final Map.Entry<String, Locale> entry : BUNDLES.entrySet()) {
            final PluginLocalization i18n = loadLocalization(entry.getKey(), entry.getValue());
            final boolean isEnglish = "en".equalsIgnoreCase(entry.getValue().getLanguage());

            for (final OperationResult result : acceptedCases) {
                final String rendered = ShellResultLocalizer.formatAccepted(i18n, result);
                assertFalse(rendered.isBlank(), entry.getKey() + " -> " + result.code());
                assertFalse(rendered.contains("Raw English"), "Leaked raw message: " + rendered);
                assertFalse(rendered.contains(result.code()), "Leaked code: " + rendered);
            }

            for (final OperationResult result : rejectedCases) {
                final String rendered = ShellResultLocalizer.formatRejected(i18n, result);
                assertFalse(rendered.isBlank(), entry.getKey() + " -> " + result.code());
                assertFalse(rendered.contains("Raw English"), "Leaked raw message: " + rendered);
                assertFalse(rendered.contains(result.code()), "Leaked code: " + rendered);
                if (!isEnglish) {
                    assertNotEquals(result.message(), rendered);
                }
            }

            assertTrue(ShellResultLocalizer.isCancellation(
                    OperationResult.rejected("PLUGIN_INSTALL_CANCELLED", "Installation cancelled")));
            assertTrue(ShellResultLocalizer.isCancellation(
                    OperationResult.rejected("PLUGIN_DOWNLOAD_CANCELLED", "Download cancelled")));
            final String installCancelled = ShellResultLocalizer.formatCancellation(
                    i18n, OperationResult.rejected("PLUGIN_INSTALL_CANCELLED", "Installation cancelled"));
            final String downloadCancelled = ShellResultLocalizer.formatCancellation(
                    i18n, OperationResult.rejected("PLUGIN_DOWNLOAD_CANCELLED", "Download cancelled"));
            assertFalse(installCancelled.isBlank());
            assertFalse(downloadCancelled.isBlank());
            if (!isEnglish) {
                assertFalse(installCancelled.contains("Installation cancelled"));
                assertFalse(downloadCancelled.contains("Download cancelled"));
            }
        }
    }

    @Test
    void compatibilityDetailsAndCoordinatedUpdateNotesLocalizeAcrossAllFiveLocales() throws Exception {
        final List<CompatibilityDetail> details = List.of(
                new CompatibilityDetail(
                        Rejection.TURBOISM_API,
                        "API_RANGE_MISMATCH",
                        Optional.of(">=0.70.0"),
                        Optional.of("0.68.0"),
                        Optional.empty()),
                new CompatibilityDetail(
                        Rejection.CHANNEL,
                        "CHANNEL_MISMATCH",
                        Optional.of("stable"),
                        Optional.of("beta"),
                        Optional.empty()),
                new CompatibilityDetail(
                        Rejection.PLATFORM,
                        "PLATFORM_UNSUPPORTED",
                        Optional.of("windows-x64"),
                        Optional.empty(),
                        Optional.empty()),
                new CompatibilityDetail(
                        Rejection.CUBISM_HOST,
                        "CUBISM_HOST_INCOMPATIBLE",
                        Optional.empty(),
                        Optional.empty(),
                        Optional.empty()),
                new CompatibilityDetail(
                        Rejection.CUBISM_VERSION,
                        "CUBISM_VERSION_INCOMPATIBLE",
                        Optional.empty(),
                        Optional.of("5.1.00"),
                        Optional.empty()),
                new CompatibilityDetail(
                        Rejection.DEPENDENCY,
                        "DEPENDENCY_MISSING",
                        Optional.of(">=1.0.0"),
                        Optional.empty(),
                        Optional.of("dev.turboism.core")),
                new CompatibilityDetail(
                        Rejection.DEPENDENCY,
                        "DEPENDENCY_VERSION_MISMATCH",
                        Optional.of(">=2.0.0"),
                        Optional.of("1.2.0"),
                        Optional.of("dev.turboism.core")),
                new CompatibilityDetail(
                        Rejection.DEPENDENCY,
                        "DEPENDENCY_CYCLE",
                        Optional.empty(),
                        Optional.empty(),
                        Optional.of("dev.cycle.a")),
                new CompatibilityDetail(
                        Rejection.PYTHON_VERSION,
                        PythonInterpreterPreflight.CODE_RUNTIME_UNAVAILABLE,
                        Optional.of(">=3.11"),
                        Optional.empty(),
                        Optional.empty()),
                new CompatibilityDetail(
                        Rejection.PYTHON_VERSION,
                        PythonInterpreterPreflight.CODE_VERSION_UNAVAILABLE,
                        Optional.of(">=3.11"),
                        Optional.empty(),
                        Optional.empty()),
                new CompatibilityDetail(
                        Rejection.PYTHON_VERSION,
                        PythonInterpreterPreflight.CODE_VERSION_INCOMPATIBLE,
                        Optional.of(">=3.11"),
                        Optional.of("3.9.18"),
                        Optional.empty()));

        for (final Map.Entry<String, Locale> entry : BUNDLES.entrySet()) {
            final PluginLocalization i18n = loadLocalization(entry.getKey(), entry.getValue());
            final boolean isEnglish = "en".equalsIgnoreCase(entry.getValue().getLanguage());

            for (final CompatibilityDetail detail : details) {
                final PluginMarketStatus status = new PluginMarketStatus(
                        StatusType.INCOMPATIBLE,
                        Optional.empty(),
                        Optional.empty(),
                        Optional.of("Raw English incompatible reason"),
                        List.of(),
                        Optional.of(detail));
                final String rendered = ShellResultLocalizer.formatMarketStatus(i18n, status);
                assertFalse(rendered.isBlank());
                assertFalse(rendered.contains("Raw English"), "Leaked raw market reason: " + rendered);
                if (detail.rejection() == Rejection.PYTHON_VERSION) {
                    final String guidance = ShellResultLocalizer.formatPythonGuidanceDetail(i18n, detail);
                    assertFalse(guidance.isBlank());
                    assertTrue(guidance.contains(">=3.11"), "Expected requiresPython spec in guidance: " + guidance);
                }
            }

            final PluginMarketStatus loadFailed = new PluginMarketStatus(
                    StatusType.LOAD_FAILED,
                    Optional.empty(),
                    Optional.empty(),
                    Optional.of("Raw English load failure"),
                    List.of(),
                    Optional.empty());
            final String loadFailedText = ShellResultLocalizer.formatMarketStatus(i18n, loadFailed);
            assertFalse(loadFailedText.contains("Raw English"));

            for (final ExplanationReason reason : ExplanationReason.values()) {
                final PluginUpdateRow row = new PluginUpdateRow(
                        "dev.turboism.demo",
                        "Demo",
                        "1.0.0",
                        "",
                        true,
                        false,
                        CompatibilityStatus.TARGET_INCOMPATIBLE,
                        "Raw English explanation",
                        List.of(),
                        Optional.empty(),
                        Optional.of(reason),
                        reason == ExplanationReason.TARGET_API_INCOMPATIBLE ? Optional.of("0.72.0") : Optional.empty());
                final String note = ShellResultLocalizer.formatCoordinatedUpdateNote(i18n, row);
                assertFalse(note.isBlank());
                assertFalse(note.contains("Raw English"), "Leaked raw note: " + note);
                if (reason == ExplanationReason.TARGET_API_INCOMPATIBLE) {
                    assertTrue(note.contains("0.72.0"), "Expected target API version in note: " + note);
                }
            }

            final String pendingReview = UpdateFailureFormatter.format(
                    i18n,
                    new CoordinatedUpdateException(
                            CoordinatedUpdateException.CODE_PENDING_REVIEW_REQUIRED,
                            "Pending plugin changes require review before coordinated update"));
            assertFalse(
                    pendingReview.contains("PLUGIN_PENDING_REVIEW_REQUIRED"), "Leaked code prefix: " + pendingReview);
            assertFalse(
                    pendingReview.contains("Pending plugin changes require review"),
                    "Leaked English: " + pendingReview);

            final String unknownFailure =
                    UpdateFailureFormatter.format(i18n, new IllegalStateException("Opaque internal English failure"));
            if (!isEnglish) {
                assertFalse(
                        unknownFailure.contains("Opaque internal English failure"),
                        "Leaked raw English exception in " + entry.getKey() + ": " + unknownFailure);
            }
        }
    }

    @Test
    void actionFeedbackRendersCancellationInNeutralIdleTone() throws Exception {
        final PluginLocalization zh = loadLocalization(
                "META-INF/turboism/i18n/messages_zh_Hans.properties", Locale.forLanguageTag("zh-Hans"));
        SwingUtilities.invokeAndWait(() -> {
            final ActionFeedback feedback = new ActionFeedback(zh);
            feedback.showOperationResult(
                    OperationResult.rejected("PLUGIN_INSTALL_CANCELLED", "Installation cancelled"),
                    "plugins.operation.failed",
                    () -> {});
            assertTrue(feedback.isIdleTone(), "Install cancellation must use neutral idle tone");
            assertFalse(feedback.isErrorTone(), "Install cancellation must not use red error tone");
            assertFalse(feedback.retryButton().isVisible(), "Cancellation must not show Retry button");
            assertEquals(zh.text("plugins.result.install-cancelled"), feedback.statusText());

            feedback.showOperationResult(
                    OperationResult.rejected("PLUGIN_DOWNLOAD_CANCELLED", "Download cancelled"),
                    "market.status.install-failed",
                    () -> {});
            assertTrue(feedback.isIdleTone(), "Download cancellation must use neutral idle tone");
            assertFalse(feedback.isErrorTone(), "Download cancellation must not use red error tone");
            assertEquals(zh.text("market.status.cancelled"), feedback.statusText());
        });
    }

    private static Properties loadProperties(final String resourcePath) throws Exception {
        final Properties props = new Properties();
        try (InputStream in = ShellResultLocalizerTest.class.getClassLoader().getResourceAsStream(resourcePath)) {
            assertTrue(in != null, "Missing resource: " + resourcePath);
            try (InputStreamReader reader = new InputStreamReader(in, StandardCharsets.UTF_8)) {
                props.load(reader);
            }
        }
        return props;
    }

    public static PluginLocalization loadLocalizationForTest(final String resourcePath, final Locale locale)
            throws Exception {
        return loadLocalization(resourcePath, locale);
    }

    private static PluginLocalization loadLocalization(final String resourcePath, final Locale locale)
            throws Exception {
        final Properties props = loadProperties(resourcePath);
        return new PluginLocalization() {
            @Override
            public Locale locale() {
                return locale;
            }

            @Override
            public String text(final String key) {
                return props.getProperty(key, key);
            }

            @Override
            public String format(final String key, final Object... args) {
                return MessageFormat.format(text(key), args);
            }

            @Override
            public boolean contains(final String key) {
                return props.containsKey(key);
            }
        };
    }
}
