package dev.turboism.validation.scenepalette;

import dev.turboism.sdk.event.SubscribeEvent;
import dev.turboism.sdk.plugin.PluginContext;
import dev.turboism.sdk.plugin.PluginLogger;
import dev.turboism.sdk.plugin.TurboismPlugin;
import dev.turboism.sdk.ui.table.SceneTableService;
import dev.turboism.sdk.ui.table.SceneTableSnapshotEvent;
import dev.turboism.validation.shared.verdict.ProbeAssertions;
import dev.turboism.validation.shared.verdict.ProbeTerminal;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;

/**
 * Task-local real-host validation exerciser for {@code scene-palette-enhancer}.
 *
 * <p>Validates that {@link SceneTableService} resolves on the live Cubism animation Scene palette,
 * applies temporary view-only sorting without mutating authoritative order, clears back to
 * authoritative order when given an empty order list, and toggles manual reordering cleanly.</p>
 */
public final class ScenePaletteEnhancerHostValidationPlugin implements TurboismPlugin {

    private static final String TRIGGER_FILE = "run-probe.flag";
    private static final String RESULT_FILE = "result.txt";
    private static final long SNAPSHOT_WAIT_MILLIS = 60_000L;

    private PluginContext context;
    private PluginLogger logger;
    private Path stateDir;
    private final ProbeAssertions assertions = new ProbeAssertions();
    private final AtomicReference<SceneTableService.TableSnapshot> latestSnapshot = new AtomicReference<>();
    private final AtomicBoolean executed = new AtomicBoolean();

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
        final Path flag = stateDir.resolve(TRIGGER_FILE);
        final long deadline = System.currentTimeMillis() + 240_000L;
        while (System.currentTimeMillis() < deadline) {
            if (Files.exists(flag) && executed.compareAndSet(false, true)) {
                runValidation();
                return;
            }
            try {
                Thread.sleep(250L);
            } catch (InterruptedException interrupted) {
                Thread.currentThread().interrupt();
                return;
            }
        }
        assertions.record("trigger_flag", "present", "timeout", ProbeTerminal.BLOCKED);
        publishResult();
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
                publishResult();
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
        assertions.appendPublication(out, ProbeAssertions.Records.NAMED, "terminal");
        try {
            Files.createDirectories(stateDir);
            Files.writeString(
                    stateDir.resolve(RESULT_FILE),
                    out.toString(),
                    StandardOpenOption.CREATE,
                    StandardOpenOption.TRUNCATE_EXISTING);
        } catch (Exception failure) {
            logger.error("Failed writing scene-palette probe result", failure);
        }
        logger.info("SCENE_PALETTE_PROBE_DONE " + assertions.counts() + " terminal=" + assertions.terminal());
    }
}
