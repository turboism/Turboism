package dev.turboism.validation.modelingguide;

import dev.turboism.sdk.cubism.guide.ModelingGuide;
import dev.turboism.sdk.cubism.guide.ModelingGuideService;
import dev.turboism.sdk.plugin.PluginContext;
import dev.turboism.sdk.plugin.PluginLogger;
import dev.turboism.sdk.plugin.TurboismPlugin;
import dev.turboism.validation.SessionGate;
import dev.turboism.validation.shared.verdict.ProbeAssertions;
import dev.turboism.validation.shared.verdict.ProbeTerminal;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.util.List;

/**
 * Task-local real-host validation exerciser for {@code modeling-guide}.
 *
 * <p>Validates {@link ModelingGuideService} availability on the live Cubism host, exercises custom
 * guide angle mutation, verifies direction constraint toggling, and exercises explicit
 * {@link ModelingGuideService#resetGuideAngles()}.</p>
 */
public final class ModelingGuideHostValidationPlugin implements TurboismPlugin {

    private static final String FLAG_TIMEOUT_MARKER = "MODELING_GUIDE_PROBE_FLAG_TIMEOUT";
    private static final String SESSION_ENDED_MARKER = "MODELING_GUIDE_PROBE_SESSION_ENDED_WITHOUT_TURN";
    private static final String RESULT_FILE = "result.properties";
    private static final long SERVICE_WAIT_MILLIS = 60_000L;

    private PluginContext context;
    private PluginLogger logger;
    private Path stateDir;
    private final ProbeAssertions assertions = new ProbeAssertions();

    @Override
    public void init(final PluginContext context) {
        this.context = context;
        this.logger = context.logger();
        this.stateDir = context.paths().stateDir();
        final Thread runner = new Thread(this::awaitTrigger, "modeling-guide-host-exerciser");
        runner.setDaemon(true);
        runner.start();
        logger.info("MODELING_GUIDE_PROBE_READY stateDir=" + stateDir);
    }

    private void awaitTrigger() {
        SessionGate.trigger(stateDir)
                .timeoutMarker(FLAG_TIMEOUT_MARKER)
                .sessionEndedMarker(SESSION_ENDED_MARKER)
                .sessionAware()
                .log(logger::info)
                .warn(logger::warn)
                .onTrigger(this::runValidation)
                .await();
    }

    private void runValidation() {
        try {
            final ModelingGuideService service = context.services().require(ModelingGuideService.class);
            final long deadline = System.currentTimeMillis() + SERVICE_WAIT_MILLIS;
            while (!service.isAvailable() && System.currentTimeMillis() < deadline) {
                Thread.sleep(200L);
            }
            if (!service.isAvailable()) {
                assertions.record("modeling_guide_service", "available", "unavailable", ProbeTerminal.BLOCKED);
                return;
            }
            assertions.record("modeling_guide_service", "available", "available", ProbeTerminal.PASS);

            final boolean originalConstraint = service.isDirectionConstraintEnabled();
            service.setDirectionConstraintEnabled(!originalConstraint);
            final boolean toggled = service.isDirectionConstraintEnabled();
            service.setDirectionConstraintEnabled(originalConstraint);
            assertions.record(
                    "direction_constraint_toggle",
                    !originalConstraint,
                    toggled,
                    toggled != originalConstraint ? ProbeTerminal.PASS : ProbeTerminal.FAIL);

            final List<ModelingGuide> guides = service.guides();
            if (guides.isEmpty()) {
                assertions.record("live_guides", ">=1", "0", ProbeTerminal.INFO);
            } else {
                final ModelingGuide first = guides.get(0);
                final float originalAngle = first.angleDegrees();
                final boolean updated = service.setGuideAngle(first.id(), 30.0f);
                assertions.record(
                        "set_guide_angle",
                        "true",
                        Boolean.toString(updated),
                        updated ? ProbeTerminal.PASS : ProbeTerminal.FAIL);
                service.resetGuideAngles();
                assertions.record("explicit_reset_guide_angles", "invoked", "invoked", ProbeTerminal.PASS);
                service.setGuideAngle(first.id(), originalAngle);
            }
        } catch (Exception failure) {
            assertions.record("probe_execution", "no_exception", failure.toString(), ProbeTerminal.FAIL);
        } finally {
            publishResult();
        }
    }

    private void publishResult() {
        final StringBuilder out = new StringBuilder();
        out.append("probe=modeling-guide\n");
        assertions.appendPublication(out, ProbeAssertions.Records.NAMED, "status");
        final ProbeTerminal terminal = assertions.terminal();
        try {
            Files.createDirectories(stateDir);
            Files.writeString(
                    stateDir.resolve(RESULT_FILE),
                    out.toString(),
                    StandardCharsets.UTF_8,
                    StandardOpenOption.CREATE,
                    StandardOpenOption.TRUNCATE_EXISTING);
        } catch (Exception failure) {
            logger.error("Failed writing modeling-guide probe result", failure);
        }
        logger.info("MODELING_GUIDE_PROBE_TERMINAL status=" + terminal.name() + " " + assertions.counts());
        if (SessionGate.enabled()) {
            SessionGate.complete(stateDir, terminal.name());
        }
    }
}
