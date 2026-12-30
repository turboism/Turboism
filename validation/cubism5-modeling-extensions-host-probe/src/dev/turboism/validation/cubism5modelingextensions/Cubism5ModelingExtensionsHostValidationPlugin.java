package dev.turboism.validation.cubism5modelingextensions;

import dev.turboism.sdk.cubism.model.AutoFaceModelStatus;
import dev.turboism.sdk.cubism.model.CubismModel;
import dev.turboism.sdk.cubism.model.ParameterControllerMarker;
import dev.turboism.sdk.cubism.model.Rotate3DBinding;
import dev.turboism.sdk.plugin.PluginContext;
import dev.turboism.sdk.plugin.PluginLogger;
import dev.turboism.sdk.plugin.TurboismPlugin;
import dev.turboism.validation.ActiveModelGate;
import dev.turboism.validation.SessionGate;
import dev.turboism.validation.shared.verdict.ProbeAssertions;
import dev.turboism.validation.shared.verdict.ProbeTerminal;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Optional;

/**
 * Exact-host validation probe for Cubism 5 modeling extensions: Rotate3D, ParameterControllers,
 * and AutoFace ({@code #922}).
 *
 * <p>Exercises {@link CubismModel#rotate3d()}, {@link CubismModel#parameterControllers()}, and
 * {@link CubismModel#autoFace()} read/status surfaces on Cubism 5.2.00+ hosts without mutating the
 * input {@code .cmo3} fixture.</p>
 */
public final class Cubism5ModelingExtensionsHostValidationPlugin implements TurboismPlugin {

    private static final String FLAG_TIMEOUT_MARKER = "CUBISM5_MODELING_EXTENSIONS_PROBE_FLAG_TIMEOUT";
    private static final String SESSION_ENDED_MARKER = "CUBISM5_MODELING_EXTENSIONS_PROBE_SESSION_ENDED_WITHOUT_TURN";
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
        final Thread exerciser = new Thread(this::awaitTrigger, "cubism5-modeling-extensions-host-exerciser");
        exerciser.setDaemon(true);
        exerciser.start();
        logger.info("CUBISM5_MODELING_EXTENSIONS_PROBE_READY stateDir=" + stateDir);
    }

    @Override
    public void enable() {
        logger.info("CUBISM5_MODELING_EXTENSIONS_PROBE_ENABLED");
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
        report.append("probe=cubism5-modeling-extensions-host-probe\n");
        try {
            final Optional<CubismModel> activeModel = ActiveModelGate.await(context, READY_TIMEOUT_MILLIS);
            if (activeModel.isEmpty()) {
                assertions.record("host.activeModel", "present", "missing", ProbeTerminal.BLOCKED);
            } else {
                assertions.record("host.activeModel", "present", "present", ProbeTerminal.PASS);
                exercise(activeModel.get(), report);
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

    private void exercise(final CubismModel model, final StringBuilder report) {
        final List<Rotate3DBinding> rotateBindings = model.rotate3d().bindings();
        report.append("rotate3d.bindingCount=").append(rotateBindings.size()).append('\n');
        assertions.record(
                "rotate3d.bindings.readable",
                ">=0",
                rotateBindings.size(),
                rotateBindings != null ? ProbeTerminal.PASS : ProbeTerminal.FAIL);

        final List<ParameterControllerMarker> controllers =
                model.parameterControllers().controllers();
        report.append("parameterControllers.count=").append(controllers.size()).append('\n');
        assertions.record(
                "parameterControllers.readable",
                ">=0",
                controllers.size(),
                controllers != null ? ProbeTerminal.PASS : ProbeTerminal.FAIL);

        final AutoFaceModelStatus autoFaceStatus = model.autoFace().modelStatus();
        report.append("autoFace.xyModelPresent=")
                .append(autoFaceStatus.xyModelPresent())
                .append('\n');
        report.append("autoFace.fourCornerModelPresent=")
                .append(autoFaceStatus.fourCornerModelPresent())
                .append('\n');
        assertions.record(
                "autoFace.modelStatus.readable",
                true,
                autoFaceStatus != null,
                autoFaceStatus != null ? ProbeTerminal.PASS : ProbeTerminal.FAIL);
    }

    private void publish(final StringBuilder report) {
        assertions.appendPublication(report, ProbeAssertions.Records.NAMED, "status");
        final ProbeTerminal terminal = assertions.terminal();
        try {
            Files.createDirectories(stateDir);
            Files.writeString(stateDir.resolve("result.properties"), report.toString(), StandardCharsets.UTF_8);
        } catch (final Exception failure) {
            logger.warn("CUBISM5_MODELING_EXTENSIONS_PROBE_WRITE_FAILED " + failure.getMessage());
        }
        logger.info("CUBISM5_MODELING_EXTENSIONS_PROBE_TERMINAL status=" + terminal.name() + " " + assertions.counts());
        if (SessionGate.enabled()) {
            SessionGate.complete(stateDir, terminal.name());
        }
    }
}
