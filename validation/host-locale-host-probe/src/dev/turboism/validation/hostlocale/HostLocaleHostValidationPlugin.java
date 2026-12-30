package dev.turboism.validation.hostlocale;

import dev.turboism.sdk.i18n.PluginLocalization;
import dev.turboism.sdk.plugin.PluginContext;
import dev.turboism.sdk.plugin.TurboismPlugin;
import dev.turboism.sdk.ui.UiHostCapabilityService;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * Task-local exerciser for the {@code hostLocale()} SDK API on an exact Cubism
 * host. It only uses the public SDK ({@code uiHost().hostLocale()}) plus plain
 * JDK APIs; it never imports or reflects {@code com.live2d.*} types.
 *
 * <p>The assertion is the contract of the API itself: the returned Locale must
 * equal the effective UI language — the locale Cubism applied from
 * {@code File → Environment Settings → General → Language} (the process
 * default locale), falling back to the host JVM {@code user.language}/
 * {@code user.country} when the process default carries no language and then
 * to DISPLAY; normalized for zh scripts (zh-CN/zh-SG → zh-Hans, zh-TW/zh-HK/
 * zh-MO → zh-Hant, other script-less zh such as Wine-rewritten zh-US →
 * zh-Hans). The launcher's {@code -Duser.language} only selects the build's
 * language version, so it must not win when the two disagree.</p>
 */
public final class HostLocaleHostValidationPlugin implements TurboismPlugin {

    private static final String RESULT_FILE = "host-locale-result.properties";
    private static final long READY_TIMEOUT_MILLIS = 180_000L;
    private static final long SETTLE_STEP_MILLIS = 2_000L;
    private static final long PASS_SETTLE_MILLIS = 3_000L;

    private PluginContext context;
    private Path stateDir;

    @Override
    public void init(final PluginContext context) {
        this.context = context;
        this.stateDir = context.paths().stateDir();
        final Thread exerciser = new Thread(this::runWhenHostReady, "host-locale-exerciser");
        exerciser.setDaemon(true);
        exerciser.start();
    }

    @Override
    public void enable() {
        context.logger().info("HOST_LOCALE_PROBE_ENABLED");
    }

    @Override
    public void disable() {
        context.logger().info("HOST_LOCALE_PROBE_DISABLED");
    }

    @Override
    public void shutdown() {
        context.logger().info("HOST_LOCALE_PROBE_SHUTDOWN");
    }

    private void runWhenHostReady() {
        if (!awaitHostReady()) {
            writeResult(
                    "readiness-timeout",
                    "FAIL",
                    "MATCHED-READY-RUNNING",
                    "missing",
                    List.of(
                            "preview-runtime-report did not reach identityState=MATCHED adapterState=READY runtimeState=RUNNING"));
            context.logger().warn("HOST_LOCALE_MATRIX_RESULT status=FAIL phase=readiness");
            Runtime.getRuntime().halt(2);
            return;
        }
        context.logger().info("HOST_LOCALE_PROBE_READY hostState=ACTIVE");
        runAssertion();
    }

    /** READY is emitted only from a non-stopped HostSession.State.ACTIVE snapshot. */
    private boolean awaitHostReady() {
        final long deadline = System.currentTimeMillis() + READY_TIMEOUT_MILLIS;
        final Path report = stateDir.getParent().resolve("runtime/preview-runtime-report.json");
        while (System.currentTimeMillis() < deadline) {
            try {
                final String json = Files.readString(report);
                if (json.contains("\"identityState\":\"MATCHED\"")
                        && json.contains("\"adapterState\":\"READY\"")
                        && json.contains("\"runtimeState\":\"RUNNING\"")) {
                    return true;
                }
            } catch (java.io.IOException unavailable) {
                // report not yet written; keep polling
            }
            try {
                Thread.sleep(SETTLE_STEP_MILLIS);
            } catch (InterruptedException interrupted) {
                Thread.currentThread().interrupt();
                return false;
            }
        }
        return false;
    }

    private void runAssertion() {
        final List<String> failures = new ArrayList<>();
        final Locale actual;
        try {
            actual = context.services()
                    .find(UiHostCapabilityService.class)
                    .orElse(UiHostCapabilityService.unavailable())
                    .hostLocale();
        } catch (RuntimeException failure) {
            writeResult(
                    "hostLocale-call",
                    "FAIL",
                    "non-throwing",
                    failure.getClass().getSimpleName(),
                    List.of("hostLocale threw " + failure.getClass().getSimpleName()));
            context.logger().warn("HOST_LOCALE_MATRIX_RESULT status=FAIL phase=api-call");
            Runtime.getRuntime().halt(2);
            return;
        }

        // Expected value follows the documented contract: the effective UI
        // language — the process default locale Cubism applied from Environment
        // Settings, then the host JVM user.language/user.country when that
        // default carries no language, then DISPLAY — followed by the same zh
        // script normalization the runtime applies. The probe must not import
        // runtime classes, so the algorithm is inlined: zh with blank script →
        // CN/SG → Hans, TW/HK/MO → Hant, everything else (incl. blank/US) → Hans;
        // non-zh unchanged.
        final Locale appliedDefault = Locale.getDefault();
        final String language = System.getProperty("user.language", "");
        final String country = System.getProperty("user.country", "");
        final Locale raw = !appliedDefault.getLanguage().isBlank()
                ? appliedDefault
                : language.isBlank() ? Locale.getDefault(Locale.Category.DISPLAY) : new Locale(language, country);
        final Locale expected;
        if ("zh".equals(raw.getLanguage()) && raw.getScript().isBlank()) {
            final String script =
                    switch (raw.getCountry()) {
                        case "CN", "SG" -> "Hans";
                        case "TW", "HK", "MO" -> "Hant";
                        default -> "Hans";
                    };
            expected = new Locale.Builder().setLanguage("zh").setScript(script).build();
        } else {
            expected = raw;
        }

        final String actualTag = actual == null ? "null" : actual.toLanguageTag();
        if (actual == null) {
            failures.add("hostLocale returned null");
        } else if (!expected.equals(actual)) {
            failures.add("locale mismatch expected=" + expected.toLanguageTag() + " actual=" + actualTag);
        }
        final PluginLocalization localization;
        final String localizedProbe;
        try {
            localization = context.localization();
            localizedProbe = localization.text("probe.label");
        } catch (RuntimeException failure) {
            failures.add("localization lookup failed: " + failure.getClass().getSimpleName());
            writeResult("hostLocale-equality", "FAIL", expected.toLanguageTag(), actualTag, failures);
            context.logger().warn("HOST_LOCALE_MATRIX_RESULT status=FAIL phase=localization");
            Runtime.getRuntime().halt(2);
            return;
        }
        final String requested = requestedLocale();
        final Locale expectedLocalization =
                "system".equalsIgnoreCase(requested) ? expected : normalize(Locale.forLanguageTag(requested));
        if (!expectedLocalization.equals(localization.locale())) {
            failures.add("localization mismatch expected=" + expectedLocalization.toLanguageTag() + " actual="
                    + localization.locale().toLanguageTag());
        }
        if (localizedProbe == null || localizedProbe.isBlank() || localizedProbe.startsWith("⟦")) {
            failures.add("probe catalog lookup was not deterministic: " + localizedProbe);
        }
        final String status = failures.isEmpty() ? "PASS" : "FAIL";
        if (!writeResult("hostLocale-equality", status, expected.toLanguageTag(), actualTag, failures)) {
            failures.add("result file could not be written");
        }
        context.logger()
                .info("HOST_LOCALE_MATRIX_RESULT status=" + status
                        + " expected=" + expected.toLanguageTag()
                        + " actual=" + actualTag
                        + " localization=" + localization.locale().toLanguageTag()
                        + " probe=" + localizedProbe
                        + " requested=" + requested
                        + " userLanguage=" + System.getProperty("user.language", "<unset>")
                        + " defaultLocale=" + Locale.getDefault().toLanguageTag()
                        + " display="
                        + Locale.getDefault(Locale.Category.DISPLAY).toLanguageTag());
        try {
            Thread.sleep(PASS_SETTLE_MILLIS);
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
        }
        Runtime.getRuntime().exit(failures.isEmpty() ? 0 : 2);
    }

    private static String requestedLocale() {
        try {
            final String value = System.getProperty("turboism.locale");
            return value == null || value.isBlank() ? "system" : value;
        } catch (SecurityException denied) {
            return "system";
        }
    }

    private static Locale normalize(final Locale locale) {
        if (!"zh".equals(locale.getLanguage()) || !locale.getScript().isBlank()) return locale;
        final String script =
                switch (locale.getCountry()) {
                    case "CN", "SG" -> "Hans";
                    case "TW", "HK", "MO" -> "Hant";
                    default -> "Hans";
                };
        return new Locale.Builder().setLanguage("zh").setScript(script).build();
    }

    private String hostLocaleTag() {
        try {
            final Locale locale = context.services()
                    .find(UiHostCapabilityService.class)
                    .orElse(UiHostCapabilityService.unavailable())
                    .hostLocale();
            return locale == null ? "null" : locale.toLanguageTag();
        } catch (RuntimeException failure) {
            return "error:" + failure.getClass().getSimpleName();
        }
    }

    private String localizationLocaleTag() {
        try {
            return context.localization().locale().toLanguageTag();
        } catch (RuntimeException failure) {
            return "error:" + failure.getClass().getSimpleName();
        }
    }

    private String localizedProbe() {
        try {
            return context.localization().text("probe.label");
        } catch (RuntimeException failure) {
            return "error:" + failure.getClass().getSimpleName();
        }
    }

    private boolean writeResult(
            final String assertion,
            final String status,
            final String expected,
            final String actual,
            final List<String> failures) {
        final StringBuilder result = new StringBuilder()
                .append("schemaVersion=1\n")
                .append("runId=")
                .append(System.getProperty("turboism.validation.runId", "unspecified"))
                .append('\n')
                .append("requestedLocaleSource=")
                .append("system".equalsIgnoreCase(requestedLocale()) ? "SYSTEM" : "JVM_PROPERTY")
                .append('\n')
                .append("requestedLocaleTag=")
                .append(requestedLocale())
                .append('\n')
                .append("hostLocale=")
                .append(hostLocaleTag())
                .append('\n')
                .append("localizationLocale=")
                .append(localizationLocaleTag())
                .append('\n')
                .append("localizedLookup=")
                .append(localizedProbe())
                .append('\n')
                .append("assertion=")
                .append(assertion)
                .append('\n')
                .append("expected=")
                .append(expected)
                .append('\n')
                .append("actual=")
                .append(actual)
                .append('\n')
                .append("status=")
                .append(status)
                .append('\n')
                .append("failures=")
                .append(failures.size())
                .append('\n');
        for (int index = 0; index < failures.size(); index++) {
            result.append("failure.")
                    .append(index)
                    .append('=')
                    .append(failures.get(index).replace('\n', ' '))
                    .append('\n');
        }
        result.append("terminal=")
                .append("FAIL".equals(status) ? "FAIL" : "PASS")
                .append('\n');
        try {
            Files.writeString(stateDir.resolve(RESULT_FILE), result);
            return true;
        } catch (java.io.IOException failure) {
            return false;
        }
    }
}
