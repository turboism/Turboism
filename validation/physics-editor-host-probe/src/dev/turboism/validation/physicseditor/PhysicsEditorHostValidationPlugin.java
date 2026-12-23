package dev.turboism.validation.physicseditor;

import dev.turboism.sdk.cubism.physics.PhysicsEditorContribution;
import dev.turboism.sdk.cubism.physics.PhysicsEditorService;
import dev.turboism.sdk.cubism.preview.PreviewFocusEvent;
import dev.turboism.sdk.cubism.preview.PreviewFrameService;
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
import java.util.concurrent.CopyOnWriteArrayList;

/**
 * Exact-host validation probe for {@code physics-editor}.
 *
 * <p>Exercises the SDK contracts used by {@code physics-editor}: typed
 * {@link PreviewFrameService#subscribeFocusChanges} event delivery and
 * {@link PhysicsEditorService#contribute} lifecycle. Publishes a shared verdict via
 * {@link ProbeAssertions#appendPublication}.</p>
 */
public final class PhysicsEditorHostValidationPlugin implements TurboismPlugin {

    private static final String FLAG_TIMEOUT_MARKER = "PHYSICS_EDITOR_PROBE_FLAG_TIMEOUT";
    private static final String SESSION_ENDED_MARKER = "PHYSICS_EDITOR_PROBE_SESSION_ENDED_WITHOUT_TURN";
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
        final StringBuilder report = new StringBuilder();
        report.append("probe=physics-editor-host-probe\n");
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
                report.append("initialFocusKind=").append(focusEvents.get(0).kind().name()).append('\n');
            }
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

    private static void sleep(final long millis) {
        try {
            Thread.sleep(millis);
        } catch (final InterruptedException interrupted) {
            Thread.currentThread().interrupt();
        }
    }
}
