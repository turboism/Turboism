package dev.turboism.validation.mirrorrelation;

import dev.turboism.sdk.cubism.event.ProjectDocumentLifecycleEvent;
import dev.turboism.sdk.cubism.mirror.ObjectMirrorRelationService;
import dev.turboism.sdk.cubism.model.CubismModel;
import dev.turboism.sdk.plugin.PluginContext;
import dev.turboism.sdk.plugin.PluginLogger;
import dev.turboism.sdk.plugin.Registration;
import dev.turboism.sdk.plugin.TurboismPlugin;
import dev.turboism.sdk.ui.partstree.PartsTreeCustomObjectRegistry;
import dev.turboism.validation.SessionGate;
import dev.turboism.validation.shared.verdict.ProbeAssertions;
import dev.turboism.validation.shared.verdict.ProbeTerminal;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;

/**
 * Exact-host validation probe for {@code mirror-relation}.
 *
 * <p>Exercises the SDK contracts used by {@code mirror-relation}: active {@link CubismModel}
 * resolution, {@link ProjectDocumentLifecycleEvent.After} subscription,
 * {@link ObjectMirrorRelationService} availability, and {@link PartsTreeCustomObjectRegistry}
 * availability. Publishes a shared verdict via {@link ProbeAssertions#appendPublication}.</p>
 */
public final class MirrorRelationHostValidationPlugin implements TurboismPlugin {

    private static final String FLAG_TIMEOUT_MARKER = "MIRROR_RELATION_PROBE_FLAG_TIMEOUT";
    private static final String SESSION_ENDED_MARKER = "MIRROR_RELATION_PROBE_SESSION_ENDED_WITHOUT_TURN";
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
        final Thread exerciser = new Thread(this::awaitTrigger, "mirror-relation-host-exerciser");
        exerciser.setDaemon(true);
        exerciser.start();
        logger.info("MIRROR_RELATION_PROBE_READY stateDir=" + stateDir);
    }

    @Override
    public void enable() {
        logger.info("MIRROR_RELATION_PROBE_ENABLED");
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
        report.append("probe=mirror-relation-host-probe\n");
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
        final String modelGuid = model.id().value();
        report.append("modelGuid=").append(modelGuid).append('\n');
        assertions.record(
                "model.guid", "non-blank", modelGuid, !modelGuid.isBlank() ? ProbeTerminal.PASS : ProbeTerminal.FAIL);

        final List<ProjectDocumentLifecycleEvent.After> lifecycleEvents = new CopyOnWriteArrayList<>();
        try (Registration docSub =
                context.eventBus().subscribe(ProjectDocumentLifecycleEvent.After.class, lifecycleEvents::add)) {
            assertions.record("documentLifecycle.subscribed", true, docSub != null, ProbeTerminal.PASS);
        }

        final ObjectMirrorRelationService mirrorService =
                context.services().require(ObjectMirrorRelationService.class);
        assertions.record(
                "mirrorService.available",
                true,
                mirrorService.isAvailable(),
                mirrorService.isAvailable() ? ProbeTerminal.PASS : ProbeTerminal.FAIL);

        final PartsTreeCustomObjectRegistry partsTree =
                context.services().require(PartsTreeCustomObjectRegistry.class);
        assertions.record(
                "partsTreeRegistry.available",
                true,
                partsTree.isAvailable(),
                partsTree.isAvailable() ? ProbeTerminal.PASS : ProbeTerminal.FAIL);
    }

    private void publish(final StringBuilder report) {
        assertions.appendPublication(report, ProbeAssertions.Records.NAMED, "status");
        final ProbeTerminal terminal = assertions.terminal();
        try {
            Files.createDirectories(stateDir);
            Files.writeString(stateDir.resolve("result.properties"), report.toString(), StandardCharsets.UTF_8);
        } catch (final Exception failure) {
            logger.warn("MIRROR_RELATION_PROBE_WRITE_FAILED " + failure.getMessage());
        }
        logger.info("MIRROR_RELATION_PROBE_TERMINAL status=" + terminal.name() + " " + assertions.counts());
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
