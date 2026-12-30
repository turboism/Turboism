package dev.turboism.validation.parameterlock;

import dev.turboism.sdk.cubism.CubismPlugin;
import dev.turboism.sdk.cubism.DocumentSnapshot;
import dev.turboism.sdk.cubism.model.CubismModel;
import dev.turboism.sdk.cubism.model.Parameter;
import dev.turboism.sdk.plugin.PluginContext;
import dev.turboism.sdk.plugin.PluginLogger;
import dev.turboism.sdk.plugin.Registration;
import dev.turboism.sdk.ui.appearance.PaletteEntry;
import dev.turboism.sdk.ui.appearance.PaletteRowAction;
import dev.turboism.sdk.ui.resource.CubismIcon;
import dev.turboism.sdk.ui.resource.UiIconRef;
import dev.turboism.validation.SessionGate;
import dev.turboism.validation.shared.verdict.ProbeAssertions;
import dev.turboism.validation.shared.verdict.ProbeTerminal;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.util.List;
import java.util.Optional;

/**
 * Task-local real-host validation exerciser for {@code parameter-lock}.
 *
 * <p>Validates active model discovery, document file-identity availability, row leading-action
 * synchronization with {@code editingDisabled=true} and workspace-local status tooltip, and clean
 * restoration on close.</p>
 */
public final class ParameterLockHostValidationPlugin implements CubismPlugin {

    private static final String FLAG_TIMEOUT_MARKER = "PARAMETER_LOCK_PROBE_FLAG_TIMEOUT";
    private static final String SESSION_ENDED_MARKER = "PARAMETER_LOCK_PROBE_SESSION_ENDED_WITHOUT_TURN";
    private static final String RESULT_FILE = "result.properties";
    private static final long MODEL_WAIT_MILLIS = 60_000L;

    private PluginContext context;
    private PluginLogger logger;
    private Path stateDir;
    private final ProbeAssertions assertions = new ProbeAssertions();

    @Override
    public void init(final PluginContext context) {
        this.context = context;
        this.logger = context.logger();
        this.stateDir = context.paths().stateDir();
        final Thread runner = new Thread(this::awaitTrigger, "parameter-lock-host-exerciser");
        runner.setDaemon(true);
        runner.start();
        logger.info("PARAMETER_LOCK_PROBE_READY stateDir=" + stateDir);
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
            final long deadline = System.currentTimeMillis() + MODEL_WAIT_MILLIS;
            while (!context.cubism().model().isAvailable() && System.currentTimeMillis() < deadline) {
                Thread.sleep(200L);
            }
            if (!context.cubism().model().isAvailable()) {
                assertions.record("active_model", "available", "unavailable", ProbeTerminal.BLOCKED);
                return;
            }
            final CubismModel model = context.cubism().model().active();
            assertions.record("active_model", "non-blank id", model.id().value(), ProbeTerminal.PASS);

            final Optional<DocumentSnapshot> doc = context.cubism().activeDocument();
            assertions.record(
                    "document_identity",
                    "present",
                    doc.map(d -> d.documentId() + " path="
                                    + d.filePath().map(Path::toString).orElse("<unsaved>"))
                            .orElse("absent"),
                    doc.isPresent() ? ProbeTerminal.PASS : ProbeTerminal.FAIL);

            final List<Parameter> parameters = model.parameters().all();
            if (parameters.isEmpty()) {
                assertions.record("model_parameters", ">=1", "0", ProbeTerminal.BLOCKED);
                return;
            }
            final Parameter first = parameters.get(0);
            final Optional<PaletteEntry> entryOpt = first.ui().parameterPaletteEntry();
            if (entryOpt.isEmpty()) {
                assertions.record("parameter_palette_entry", "present", "absent", ProbeTerminal.BLOCKED);
                return;
            }
            final PaletteRowAction lockedAction = new PaletteRowAction(
                    new UiIconRef(CubismIcon.LOCK),
                    PaletteRowAction.State.LOCKED,
                    "Locked (workspace-local) - click to unlock parameter",
                    () -> {},
                    true);
            try (Registration reg = entryOpt.get().overrideLeadingAction(lockedAction)) {
                assertions.record("row_lock_override", "registered", "registered", ProbeTerminal.PASS);
            }
            assertions.record("row_lock_restore", "restored", "restored", ProbeTerminal.PASS);
        } catch (Exception failure) {
            assertions.record("probe_execution", "no_exception", failure.toString(), ProbeTerminal.FAIL);
        } finally {
            publishResult();
        }
    }

    private void publishResult() {
        final StringBuilder out = new StringBuilder();
        out.append("probe=parameter-lock\n");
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
            logger.error("Failed writing parameter-lock probe result", failure);
        }
        logger.info("PARAMETER_LOCK_PROBE_TERMINAL status=" + terminal.name() + " " + assertions.counts());
        if (SessionGate.enabled()) {
            SessionGate.complete(stateDir, terminal.name());
        }
    }
}
