package dev.turboism.validation.physicseditor;

import dev.turboism.sdk.cubism.model.CubismModel;
import dev.turboism.sdk.cubism.physics.PhysicsEditorContribution;
import dev.turboism.sdk.cubism.physics.PhysicsEditorService;
import dev.turboism.sdk.cubism.preview.PreviewFocusEvent;
import dev.turboism.sdk.cubism.preview.PreviewFrameService;
import dev.turboism.sdk.plugin.PluginContext;
import dev.turboism.sdk.plugin.PluginLogger;
import dev.turboism.sdk.plugin.Registration;
import dev.turboism.sdk.plugin.TurboismPlugin;
import dev.turboism.sdk.ui.surface.HostPanelSurfaceService;
import dev.turboism.sdk.ui.table.HostTableSurfaceService;
import dev.turboism.validation.ActiveModelGate;
import dev.turboism.validation.SessionGate;
import dev.turboism.validation.shared.verdict.ProbeAssertions;
import dev.turboism.validation.shared.verdict.ProbeTerminal;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.CopyOnWriteArrayList;

/**
 * Exact-host validation probe for the split physics plugins
 * ({@code physics-editor-group-batch}, {@code physics-gif-recorder}, and
 * {@code physics-runtime-parameter-monitor}).
 *
 * <p>Exercises the SDK contracts used across the physics plugin family: typed
 * {@link PreviewFrameService#subscribeFocusChanges} event delivery,
 * {@link PhysicsEditorService#contribute} lifecycle, and host surface registration
 * ({@link HostTableSurfaceService} and {@link HostPanelSurfaceService}). Publishes a shared
 * verdict via {@link ProbeAssertions#appendPublication}.</p>
 */
public final class PhysicsEditorHostValidationPlugin implements TurboismPlugin {

    private static final String FLAG_TIMEOUT_MARKER = "PHYSICS_EDITOR_PROBE_FLAG_TIMEOUT";
    private static final String SESSION_ENDED_MARKER = "PHYSICS_EDITOR_PROBE_SESSION_ENDED_WITHOUT_TURN";
    private static final String TARGET_DIR_PROPERTY = "turboism.validation.physics.pluginDir";
    private static final String TARGET_ID_PROPERTY = "turboism.validation.physics.pluginId";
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
        final Thread exerciser = new Thread(this::awaitTrigger, "physics-editor-host-exerciser");
        exerciser.setDaemon(true);
        exerciser.start();
        logger.info("PHYSICS_EDITOR_PROBE_READY stateDir=" + stateDir);
    }

    @Override
    public void enable() {
        logger.info("PHYSICS_EDITOR_PROBE_ENABLED");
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
        final String targetDir = System.getProperty(TARGET_DIR_PROPERTY, "").trim();
        final String targetId = System.getProperty(TARGET_ID_PROPERTY, "").trim();
        final StringBuilder report = new StringBuilder();
        report.append("probe=physics-editor-host-probe\n");
        if (!targetDir.isEmpty()) {
            report.append("targetPluginDir=")
                    .append(ProbeAssertions.singleLine(targetDir))
                    .append('\n');
        }
        if (!targetId.isEmpty()) {
            report.append("targetPluginId=")
                    .append(ProbeAssertions.singleLine(targetId))
                    .append('\n');
        }
        try {
            final Optional<CubismModel> activeModel = ActiveModelGate.await(context, READY_TIMEOUT_MILLIS);
            if (activeModel.isEmpty()) {
                assertions.record("host.activeModel", "present", "missing", ProbeTerminal.BLOCKED);
            } else {
                assertions.record("host.activeModel", "present", "present", ProbeTerminal.PASS);
                exercise(report, targetDir);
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

    private void exercise(final StringBuilder report, final String targetDir) {
        final PhysicsEditorService physicsService = context.services().require(PhysicsEditorService.class);
        try (Registration contribution = physicsService.contribute(new PhysicsEditorContribution(true, true))) {
            assertions.record("physicsEditor.contribute", true, contribution != null, ProbeTerminal.PASS);
        }

        final PreviewFrameService previewFrames =
                context.services().find(PreviewFrameService.class).orElseGet(PreviewFrameService::unavailable);
        assertions.record(
                "previewFrames.available",
                true,
                previewFrames.isAvailable(),
                previewFrames.isAvailable() ? ProbeTerminal.PASS : ProbeTerminal.FAIL);

        final List<PreviewFocusEvent> focusEvents = new CopyOnWriteArrayList<>();
        try (Registration focusSub = previewFrames.subscribeFocusChanges(focusEvents::add)) {
            assertions.record("previewFocus.subscribed", true, focusSub != null, ProbeTerminal.PASS);
            assertions.record(
                    "previewFocus.initialEvent",
                    ">=1",
                    focusEvents.size(),
                    !focusEvents.isEmpty() ? ProbeTerminal.PASS : ProbeTerminal.FAIL);
            if (!focusEvents.isEmpty()) {
                report.append("initialFocusKind=")
                        .append(focusEvents.get(0).kind().name())
                        .append('\n');
            }
        }

        if ("physics-editor-group-batch".equals(targetDir)) {
            final boolean tablesPresent =
                    context.services().find(HostTableSurfaceService.class).isPresent();
            assertions.record(
                    "hostTableSurface.available",
                    true,
                    tablesPresent,
                    tablesPresent ? ProbeTerminal.PASS : ProbeTerminal.FAIL);
        } else if ("physics-runtime-parameter-monitor".equals(targetDir)) {
            final boolean panelsPresent =
                    context.services().find(HostPanelSurfaceService.class).isPresent();
            assertions.record(
                    "hostPanelSurface.available",
                    true,
                    panelsPresent,
                    panelsPresent ? ProbeTerminal.PASS : ProbeTerminal.FAIL);
        }
    }

    private void publish(final StringBuilder report) {
        assertions.appendPublication(report, ProbeAssertions.Records.NAMED, "status");
        final ProbeTerminal terminal = assertions.terminal();
        try {
            Files.createDirectories(stateDir);
            Files.writeString(stateDir.resolve("result.properties"), report.toString(), StandardCharsets.UTF_8);
        } catch (final Exception failure) {
            logger.warn("PHYSICS_EDITOR_PROBE_WRITE_FAILED " + failure.getMessage());
        }
        logger.info("PHYSICS_EDITOR_PROBE_TERMINAL status=" + terminal.name() + " " + assertions.counts());
        if (SessionGate.enabled()) {
            SessionGate.complete(stateDir, terminal.name());
        }
    }
}
