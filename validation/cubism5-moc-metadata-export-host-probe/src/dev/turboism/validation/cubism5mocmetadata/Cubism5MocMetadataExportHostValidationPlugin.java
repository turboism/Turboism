package dev.turboism.validation.cubism5mocmetadata;

import dev.turboism.sdk.cubism.model.CubismMocExport;
import dev.turboism.sdk.cubism.model.CubismMocExportSettings;
import dev.turboism.sdk.cubism.model.CubismModel;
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
 * Exact-host validation probe for Cubism 5 UserData, HitAreas, and model-side Expression/Pose
 * export ({@code #919}).
 *
 * <p>Exercises {@link CubismModel#exportExpressionJson}, {@link CubismModel#exportPoseJson}, and
 * {@link CubismModel#exportMoc(CubismMocExportSettings)} with native {@code .model3.json},
 * {@code .userdata3.json}, and {@code HitAreas} enabled. All exports run on owned copies and leave
 * the input {@code .cmo3} fixture unchanged.</p>
 */
public final class Cubism5MocMetadataExportHostValidationPlugin implements TurboismPlugin {

    private static final String FLAG_TIMEOUT_MARKER = "CUBISM5_MOC_METADATA_PROBE_FLAG_TIMEOUT";
    private static final String SESSION_ENDED_MARKER = "CUBISM5_MOC_METADATA_PROBE_SESSION_ENDED_WITHOUT_TURN";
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
        final Thread exerciser = new Thread(this::awaitTrigger, "cubism5-moc-metadata-host-exerciser");
        exerciser.setDaemon(true);
        exerciser.start();
        logger.info("CUBISM5_MOC_METADATA_PROBE_READY stateDir=" + stateDir);
    }

    @Override
    public void enable() {
        logger.info("CUBISM5_MOC_METADATA_PROBE_ENABLED");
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
        report.append("probe=cubism5-moc-metadata-export-host-probe\n");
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
        final String exp3Json = model.exportExpressionJson(0.5, 0.5, List.of());
        final boolean exp3Valid = exp3Json != null && exp3Json.contains("Live2D Expression");
        report.append("export.exp3.length=").append(exp3Json == null ? 0 : exp3Json.length()).append('\n');
        assertions.record(
                "export.expressionJson",
                true,
                exp3Valid,
                exp3Valid ? ProbeTerminal.PASS : ProbeTerminal.FAIL);

        final String pose3Json = model.exportPoseJson(0.5, List.of());
        final boolean pose3Valid = pose3Json != null && pose3Json.contains("Live2D Pose");
        report.append("export.pose3.length=").append(pose3Json == null ? 0 : pose3Json.length()).append('\n');
        assertions.record(
                "export.poseJson",
                true,
                pose3Valid,
                pose3Valid ? ProbeTerminal.PASS : ProbeTerminal.FAIL);

        final CubismMocExportSettings settings = new CubismMocExportSettings(
                0f,
                0f,
                1000f,
                false,
                false,
                false,
                false,
                true,
                false,
                Optional.empty(),
                true,
                false,
                false,
                true,
                true);
        final CubismMocExport exported = model.exportMoc(settings);
        final boolean hasMocBytes = exported.moc3() != null && exported.moc3().length >= 64;
        final boolean hasModelJson = exported.modelJson().isPresent() && !exported.modelJson().get().isBlank();
        report.append("export.moc3.bytes=").append(exported.moc3() == null ? 0 : exported.moc3().length).append('\n');
        report.append("export.modelJson.present=").append(hasModelJson).append('\n');
        report.append("export.userDataJson.present=").append(exported.userDataJson().isPresent()).append('\n');
        assertions.record(
                "export.moc3.bytes",
                ">=64",
                exported.moc3() == null ? 0 : exported.moc3().length,
                hasMocBytes ? ProbeTerminal.PASS : ProbeTerminal.FAIL);
        assertions.record(
                "export.modelJson.present",
                true,
                hasModelJson,
                hasModelJson ? ProbeTerminal.PASS : ProbeTerminal.FAIL);
    }

    private void publish(final StringBuilder report) {
        assertions.appendPublication(report, ProbeAssertions.Records.NAMED, "status");
        final ProbeTerminal terminal = assertions.terminal();
        try {
            Files.createDirectories(stateDir);
            Files.writeString(stateDir.resolve("result.properties"), report.toString(), StandardCharsets.UTF_8);
        } catch (final Exception failure) {
            logger.warn("CUBISM5_MOC_METADATA_PROBE_WRITE_FAILED " + failure.getMessage());
        }
        logger.info("CUBISM5_MOC_METADATA_PROBE_TERMINAL status=" + terminal.name() + " " + assertions.counts());
        if (SessionGate.enabled()) {
            SessionGate.complete(stateDir, terminal.name());
        }
    }
}
