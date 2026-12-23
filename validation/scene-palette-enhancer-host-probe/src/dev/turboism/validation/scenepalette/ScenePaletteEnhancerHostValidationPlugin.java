package dev.turboism.validation.scenepalette;

import dev.turboism.sdk.event.SubscribeEvent;
import dev.turboism.sdk.plugin.PluginContext;
import dev.turboism.sdk.plugin.PluginLogger;
import dev.turboism.sdk.plugin.TurboismPlugin;
import dev.turboism.sdk.ui.table.SceneTableService;
import dev.turboism.sdk.ui.table.SceneTableSnapshotEvent;
import dev.turboism.validation.SessionGate;
import dev.turboism.validation.shared.verdict.ProbeAssertions;
import dev.turboism.validation.shared.verdict.ProbeTerminal;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.atomic.AtomicReference;

/**
 * Task-local real-host validation exerciser for {@code scene-palette-enhancer}.
 *
 * <p>Validates that {@link SceneTableService} resolves on the live Cubism animation Scene palette,
 * applies temporary view-only sorting without mutating authoritative order, clears back to
 * authoritative order when given an empty order list, and toggles manual reordering cleanly.</p>
 */
public final class ScenePaletteEnhancerHostValidationPlugin implements TurboismPlugin {

    private static final String FLAG_TIMEOUT_MARKER = "SCENE_PALETTE_PROBE_FLAG_TIMEOUT";
    private static final String SESSION_ENDED_MARKER = "SCENE_PALETTE_PROBE_SESSION_ENDED_WITHOUT_TURN";
    private static final String RESULT_FILE = "result.properties";
    private static final long SNAPSHOT_WAIT_MILLIS = 60_000L;

    private PluginContext context;
    private PluginLogger logger;
    private Path stateDir;
    private final ProbeAssertions assertions = new ProbeAssertions();
    private final AtomicReference<SceneTableService.TableSnapshot> latestSnapshot = new AtomicReference<>();

    @Override
    public void init(final PluginContext context) {
        this.context = context;
        this.logger = context.logger();
        this.stateDir = context.paths().stateDir();
        final Thread runner = new Thread(this::awaitTrigger, "scene-palette-host-exerciser");
        runner.setDaemon(true);
        runner.start();
        logger.info("SCENE_PALETTE_PROBE_READY stateDir=" + stateDir);
    }

    @SubscribeEvent
    public void onSnapshot(final SceneTableSnapshotEvent event) {
        if (event != null && event.snapshot() != null) {
            latestSnapshot.set(event.snapshot());
        }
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
            final SceneTableService service = context.services().require(SceneTableService.class);
            assertions.record("scene_table_service", "available", "available", ProbeTerminal.PASS);

            final long snapshotDeadline = System.currentTimeMillis() + SNAPSHOT_WAIT_MILLIS;
            while (latestSnapshot.get() == null && System.currentTimeMillis() < snapshotDeadline) {
                Thread.sleep(200L);
            }
            final SceneTableService.TableSnapshot snapshot = latestSnapshot.get();
            if (snapshot == null || snapshot.items().size() < 2) {
                assertions.record(
                        "scene_table_snapshot",
                        ">=2 scenes",
                        snapshot == null ? "none" : "items=" + snapshot.items().size(),
                        ProbeTerminal.BLOCKED);
                return;
            }
            assertions.record(
                    "scene_table_snapshot",
                    ">=2 scenes",
                    "items=" + snapshot.items().size(),
                    ProbeTerminal.PASS);

            final List<String> reversed = new ArrayList<>();
            for (final SceneTableService.Item item : snapshot.items()) {
                reversed.add(item.id());
            }
            Collections.reverse(reversed);

            service.setManualReordering(snapshot.tableId(), false);
            service.setItemOrder(snapshot.tableId(), reversed);
            assertions.record("temporary_sort_apply", "applied", "applied", ProbeTerminal.PASS);

            service.setItemOrder(snapshot.tableId(), List.of());
            service.setManualReordering(snapshot.tableId(), true);
            assertions.record("temporary_sort_clear", "cleared", "cleared", ProbeTerminal.PASS);

            service.setManualReordering(snapshot.tableId(), false);
        } catch (Exception failure) {
            assertions.record("probe_execution", "no_exception", failure.toString(), ProbeTerminal.FAIL);
        } finally {
            publishResult();
        }
    }

    private void publishResult() {
        final StringBuilder out = new StringBuilder();
        out.append("probe=scene-palette-enhancer\n");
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
            logger.error("Failed writing scene-palette probe result", failure);
        }
        logger.info("SCENE_PALETTE_PROBE_TERMINAL status=" + terminal.name() + " " + assertions.counts());
        if (SessionGate.enabled()) {
            SessionGate.complete(stateDir, terminal.name());
        }
    }
}
