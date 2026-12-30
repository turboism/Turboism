package dev.turboism.validation.pluginsmoke;

import dev.turboism.sdk.diagnostics.DiagnosticReport;
import dev.turboism.sdk.plugin.PluginContext;
import dev.turboism.sdk.plugin.PluginLogger;
import dev.turboism.sdk.plugin.PluginService;
import dev.turboism.sdk.plugin.TurboismPlugin;
import dev.turboism.validation.SessionGate;
import dev.turboism.validation.shared.verdict.ProbeAssertions;
import dev.turboism.validation.shared.verdict.ProbeTerminal;
import java.awt.Frame;
import java.awt.Window;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.util.List;
import java.util.Set;
import java.util.concurrent.atomic.AtomicInteger;
import javax.swing.SwingUtilities;

/**
 * Shared exact-host lifecycle, service-registration, and UI-activation smoke probe for first-party
 * Turboism plugins.
 *
 * <p>Unlike dedicated deep feature probes, this probe validates that any target plugin JAR loads
 * cleanly on a live Cubism Editor host (asserted together with the runner's lifecycle ready
 * markers), that optional SDK services are registered in {@link PluginContext#services()}, that no
 * {@link DiagnosticReport.Severity#ERROR} diagnostics were recorded, and that the Swing EDT and
 * host UI frame remain responsive after activation.</p>
 *
 * <p>Result files explicitly record {@code probeKind=lifecycle-smoke} so lifecycle smoke evidence
 * remains distinct from deep behavioral feature probes.</p>
 */
public final class PluginSmokeHostValidationPlugin implements TurboismPlugin {

    private static final String FLAG_TIMEOUT_MARKER = "PLUGIN_SMOKE_PROBE_FLAG_TIMEOUT";
    private static final String SESSION_ENDED_MARKER = "PLUGIN_SMOKE_PROBE_SESSION_ENDED_WITHOUT_TURN";
    private static final String RESULT_FILE = "result.properties";
    private static final String TARGET_DIR_PROPERTY = "turboism.validation.smoke.pluginDir";
    private static final String TARGET_ID_PROPERTY = "turboism.validation.smoke.pluginId";
    private static final String TARGET_UI_MODE_PROPERTY = "turboism.validation.smoke.uiMode";
    private static final long READY_TIMEOUT_MILLIS = 180_000L;

    private PluginContext context;
    private PluginLogger logger;
    private Path stateDir;
    private final ProbeAssertions assertions = new ProbeAssertions();

    @Override
    public void init(final PluginContext context) {
        this.context = context;
        this.logger = context.logger();
        this.stateDir = context.paths().stateDir();
        final Thread exerciser = new Thread(this::awaitTrigger, "plugin-smoke-host-exerciser");
        exerciser.setDaemon(true);
        exerciser.start();
        logger.info("PLUGIN_SMOKE_PROBE_READY stateDir=" + stateDir);
    }

    @Override
    public void enable() {
        logger.info("PLUGIN_SMOKE_PROBE_ENABLED");
    }

    private void awaitTrigger() {
        SessionGate.trigger(stateDir)
                .timeoutMarker(FLAG_TIMEOUT_MARKER)
                .sessionEndedMarker(SESSION_ENDED_MARKER)
                .sessionAware()
                .log(logger::info)
                .warn(logger::warn)
                .onTrigger(this::runSmoke)
                .await();
    }

    private void runSmoke() {
        final String targetDir = System.getProperty(TARGET_DIR_PROPERTY, "").trim();
        final String targetId = System.getProperty(TARGET_ID_PROPERTY, "").trim();
        final String targetUiMode =
                System.getProperty(TARGET_UI_MODE_PROPERTY, "none").trim();

        final StringBuilder report = new StringBuilder();
        report.append("probe=plugin-smoke-host-probe\n");
        report.append("probeKind=lifecycle-smoke\n");
        report.append("probeScope=lifecycle-service-ui-smoke\n");
        report.append("targetPluginDir=")
                .append(ProbeAssertions.singleLine(targetDir))
                .append('\n');
        report.append("targetPluginId=")
                .append(ProbeAssertions.singleLine(targetId))
                .append('\n');
        report.append("targetPluginUiMode=")
                .append(ProbeAssertions.singleLine(targetUiMode))
                .append('\n');

        try {
            assertions.record(
                    "target.pluginId",
                    "non-blank",
                    targetId.isEmpty() ? "<missing>" : targetId,
                    targetId.isEmpty() ? ProbeTerminal.FAIL : ProbeTerminal.PASS);

            if (!awaitActiveModel()) {
                assertions.record("host.activeModel", "present", "missing", ProbeTerminal.BLOCKED);
                return;
            }
            assertions.record("host.activeModel", "present", "present", ProbeTerminal.PASS);

            verifyServiceRegistration(report);
            verifyDiagnostics(report);
            verifyUiActivation(report, targetUiMode);
        } catch (final Exception failure) {
            assertions.record(
                    "smoke.unexpectedFailure",
                    "no exception",
                    failure.getClass().getSimpleName() + ": " + failure.getMessage(),
                    ProbeTerminal.FAIL);
        } finally {
            publish(report);
        }
    }

    private boolean awaitActiveModel() {
        final long deadline = System.currentTimeMillis() + READY_TIMEOUT_MILLIS;
        while (System.currentTimeMillis() < deadline) {
            try {
                if (context.cubism().activeModel().isPresent()) {
                    return true;
                }
            } catch (RuntimeException ignored) {
                // Host model not ready yet.
            }
            sleep(1000L);
        }
        return false;
    }

    private void verifyServiceRegistration(final StringBuilder report) {
        final Set<PluginService> installed = context.services().installed();
        report.append("services.installedCount=").append(installed.size()).append('\n');
        assertions.record(
                "service.directoryInstalled",
                ">=1",
                installed.size(),
                !installed.isEmpty() ? ProbeTerminal.PASS : ProbeTerminal.FAIL);

        final boolean registriesReady = context.actions() != null
                && context.menus() != null
                && context.eventBus() != null
                && context.uiScheduler() != null;
        assertions.record(
                "service.coreRegistries",
                true,
                registriesReady,
                registriesReady ? ProbeTerminal.PASS : ProbeTerminal.FAIL);
    }

    private void verifyDiagnostics(final StringBuilder report) {
        final DiagnosticReport diagnostics = context.diagnostics();
        final List<DiagnosticReport.Problem> errors = diagnostics == null
                ? List.of()
                : diagnostics.problems().stream()
                        .filter(problem -> problem.severity() == DiagnosticReport.Severity.ERROR)
                        .toList();
        report.append("diagnostics.errorCount=").append(errors.size()).append('\n');
        assertions.record(
                "diagnostics.noErrors",
                0,
                errors.isEmpty()
                        ? "0"
                        : errors.size() + ":" + errors.get(0).code() + ":"
                                + errors.get(0).message(),
                errors.isEmpty() ? ProbeTerminal.PASS : ProbeTerminal.FAIL);
    }

    private void verifyUiActivation(final StringBuilder report, final String targetUiMode) throws Exception {
        final AtomicInteger visibleFrames = new AtomicInteger();
        final AtomicInteger visibleWindows = new AtomicInteger();
        SwingUtilities.invokeAndWait(() -> {
            for (final Window window : Window.getWindows()) {
                if (!window.isDisplayable() || !window.isVisible()) {
                    continue;
                }
                visibleWindows.incrementAndGet();
                if (window instanceof Frame) {
                    visibleFrames.incrementAndGet();
                }
            }
        });
        report.append("ui.visibleFrames=").append(visibleFrames.get()).append('\n');
        report.append("ui.visibleWindows=").append(visibleWindows.get()).append('\n');
        assertions.record(
                "ui.edtResponsive",
                "visibleFrames>=1",
                "visibleFrames=" + visibleFrames.get() + ",visibleWindows=" + visibleWindows.get() + ",uiMode="
                        + targetUiMode,
                visibleFrames.get() >= 1 ? ProbeTerminal.PASS : ProbeTerminal.FAIL);
    }

    private void publish(final StringBuilder report) {
        assertions.appendPublication(report, ProbeAssertions.Records.NAMED, "status");
        final ProbeTerminal terminal = assertions.terminal();
        try {
            Files.createDirectories(stateDir);
            Files.writeString(
                    stateDir.resolve(RESULT_FILE),
                    report.toString(),
                    StandardCharsets.UTF_8,
                    StandardOpenOption.CREATE,
                    StandardOpenOption.TRUNCATE_EXISTING);
        } catch (final Exception failure) {
            logger.warn("PLUGIN_SMOKE_PROBE_WRITE_FAILED " + failure.getMessage());
        }
        logger.info("PLUGIN_SMOKE_PROBE_TERMINAL status=" + terminal.name() + " " + assertions.counts());
        if (SessionGate.enabled()) {
            SessionGate.complete(stateDir, terminal.name());
        }
    }

    private static void sleep(final long millis) {
        try {
            Thread.sleep(millis);
        } catch (final InterruptedException interrupted) {
            Thread.currentThread().interrupt();
        }
    }
}
