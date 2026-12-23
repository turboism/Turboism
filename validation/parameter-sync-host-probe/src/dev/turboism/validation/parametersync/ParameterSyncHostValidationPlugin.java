package dev.turboism.validation.parametersync;

import dev.turboism.sdk.cubism.event.ParameterValueEvent;
import dev.turboism.sdk.cubism.model.CubismModel;
import dev.turboism.sdk.cubism.model.Parameter;
import dev.turboism.sdk.cubism.transaction.AuthoringTransactionOptions;
import dev.turboism.sdk.cubism.transaction.AuthoringTransactionResult;
import dev.turboism.sdk.cubism.transaction.AuthoringTransactionService;
import dev.turboism.sdk.plugin.PluginContext;
import dev.turboism.sdk.plugin.PluginLogger;
import dev.turboism.sdk.plugin.Registration;
import dev.turboism.sdk.plugin.TurboismPlugin;
import dev.turboism.validation.SessionGate;
import dev.turboism.validation.shared.verdict.ProbeAssertions;
import dev.turboism.validation.shared.verdict.ProbeTerminal;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Exact-host validation probe for {@code parameter-sync}.
 *
 * <p>Exercises the SDK contracts used by {@code parameter-sync}: multi-parameter writes grouped in
 * {@link AuthoringTransactionService#execute} and live {@link ParameterValueEvent.On} observation
 * without timer polling. Restores original parameter values before finishing and publishes a shared
 * verdict via {@link ProbeAssertions#appendPublication}.</p>
 */
public final class ParameterSyncHostValidationPlugin implements TurboismPlugin {

    private static final String FLAG_TIMEOUT_MARKER = "PARAMETER_SYNC_PROBE_FLAG_TIMEOUT";
    private static final String SESSION_ENDED_MARKER = "PARAMETER_SYNC_PROBE_SESSION_ENDED_WITHOUT_TURN";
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
        final Thread exerciser = new Thread(this::awaitTrigger, "parameter-sync-host-exerciser");
        exerciser.setDaemon(true);
        exerciser.start();
        logger.info("PARAMETER_SYNC_PROBE_READY stateDir=" + stateDir);
    }

    @Override
    public void enable() {
        logger.info("PARAMETER_SYNC_PROBE_ENABLED");
    }

    private void awaitTrigger() {
        SessionGate.trigger(stateDir)
                .timeoutMarker(FLAG_TIMEOUT_MARKER)
                .sessionEndedMarker(SESSION_ENDED_MARKER)
                .sessionAware()
                .log(logger::info)
                .warn(logger::warn)
                .onTrigger(this::runMatrix)
                .await();
    }

    private void runMatrix() {
        final StringBuilder report = new StringBuilder();
        report.append("probe=parameter-sync-host-probe\n");
        try {
            if (!awaitActiveModel()) {
                assertions.record("host.activeModel", "present", "missing", ProbeTerminal.BLOCKED);
            } else {
                exercise(report);
            }
        } catch (final Throwable failure) {
            assertions.record(
                    "matrix.unexpectedFailure",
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
                // Host not ready yet.
            }
            sleep(1000L);
        }
        return false;
    }

    private void exercise(final StringBuilder report) {
        final CubismModel model = context.cubism().model().active();
        final List<Parameter> parameters = model.parameters().all();
        if (parameters.size() < 2) {
            assertions.record("fixture.parameters", ">=2", parameters.size(), ProbeTerminal.BLOCKED);
            return;
        }
        assertions.record("fixture.parameters", ">=2", parameters.size(), ProbeTerminal.PASS);

        final Parameter first = parameters.get(0);
        final Parameter second = parameters.get(1);
        final float firstOriginal = first.getValue();
        final float secondOriginal = second.getValue();
        final float firstTarget = nudge(first, firstOriginal);
        final float secondTarget = nudge(second, secondOriginal);

        final Set<String> observedIds = ConcurrentHashMap.newKeySet();
        final AuthoringTransactionService transactions = context.services()
                .find(AuthoringTransactionService.class)
                .orElseGet(AuthoringTransactionService::unavailable);

        try (Registration paramSub = context.eventBus().subscribe(ParameterValueEvent.On.class, event -> {
            if (event != null && event.parameter() != null) {
                observedIds.add(event.parameter().id().value());
            }
        })) {
            final AuthoringTransactionResult<Void> result = transactions.execute(
                    AuthoringTransactionOptions.of("Turboism: Parameter Sync Probe"), () -> {
                        first.setValue(firstTarget);
                        second.setValue(secondTarget);
                        return null;
                    });
            report.append("transactionOutcome=").append(result.outcome().name()).append('\n');
            assertions.record(
                    "transaction.successful",
                    true,
                    result.successful(),
                    result.successful() ? ProbeTerminal.PASS : ProbeTerminal.FAIL);

            final boolean observedBoth =
                    observedIds.contains(first.id().value()) && observedIds.contains(second.id().value());
            assertions.record(
                    "parameterValueEvent.observedBoth",
                    true,
                    observedBoth,
                    observedBoth ? ProbeTerminal.PASS : ProbeTerminal.FAIL);
        } finally {
            transactions.execute(AuthoringTransactionOptions.of("Turboism: Parameter Sync Probe Restore"), () -> {
                first.setValue(firstOriginal);
                second.setValue(secondOriginal);
                return null;
            });
        }
    }

    private static float nudge(final Parameter parameter, final float current) {
        final float min = parameter.getMinimumValue();
        final float max = parameter.getMaximumValue();
        final float mid = (min + max) * 0.5f;
        if (Math.abs(current - mid) > 0.05f) {
            return mid;
        }
        return Math.min(max, current + Math.max(0.1f, (max - min) * 0.1f));
    }

    private void publish(final StringBuilder report) {
        assertions.appendPublication(report, ProbeAssertions.Records.NAMED, "status");
        final ProbeTerminal terminal = assertions.terminal();
        try {
            Files.createDirectories(stateDir);
            Files.writeString(stateDir.resolve("result.properties"), report.toString(), StandardCharsets.UTF_8);
        } catch (final Exception failure) {
            logger.warn("PARAMETER_SYNC_PROBE_WRITE_FAILED " + failure.getMessage());
        }
        logger.info("PARAMETER_SYNC_PROBE_TERMINAL status=" + terminal.name() + " " + assertions.counts());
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
