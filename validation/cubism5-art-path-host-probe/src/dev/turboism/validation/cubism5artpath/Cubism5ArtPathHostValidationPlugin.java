package dev.turboism.validation.cubism5artpath;

import dev.turboism.sdk.cubism.history.CubismHistory;
import dev.turboism.sdk.cubism.model.ArtPath;
import dev.turboism.sdk.cubism.model.ArtPathBrushPreset;
import dev.turboism.sdk.cubism.model.ArtPathBrushSpec;
import dev.turboism.sdk.cubism.model.ArtPathGeometry;
import dev.turboism.sdk.cubism.model.ArtPathPoint;
import dev.turboism.sdk.cubism.model.ArtPaths;
import dev.turboism.sdk.cubism.model.BlendMode;
import dev.turboism.sdk.cubism.model.Color;
import dev.turboism.sdk.cubism.model.ColorComposition;
import dev.turboism.sdk.cubism.model.CubismModel;
import dev.turboism.sdk.cubism.model.Point2;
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
 * Exact-host validation probe for Cubism 5 ArtPath authoring surfaces ({@code #920}).
 *
 * <p>Exercises {@link CubismModel#artPaths()}, verifying ArtPath surface availability,
 * {@link ArtPaths#providerVersion()}, host-order {@link ArtPaths#all()} readback, draw-attribute
 * mutations ({@code blendMode}/{@code setColorComposition}, {@code multiplyColor},
 * {@code screenColor}, {@code userData}), custom brush CRUD ({@code createBrush},
 * {@code updateBrush}, binding, {@code removeBrush}), and native Undo/Redo restoration on Cubism
 * 5.1.00+.</p>
 */
public final class Cubism5ArtPathHostValidationPlugin implements TurboismPlugin {

    private static final String FLAG_TIMEOUT_MARKER = "CUBISM5_ART_PATH_PROBE_FLAG_TIMEOUT";
    private static final String SESSION_ENDED_MARKER = "CUBISM5_ART_PATH_PROBE_SESSION_ENDED_WITHOUT_TURN";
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
        final Thread exerciser = new Thread(this::awaitTrigger, "cubism5-art-path-host-exerciser");
        exerciser.setDaemon(true);
        exerciser.start();
        logger.info("CUBISM5_ART_PATH_PROBE_READY stateDir=" + stateDir);
    }

    @Override
    public void enable() {
        logger.info("CUBISM5_ART_PATH_PROBE_ENABLED");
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
        report.append("probe=cubism5-art-path-host-probe\n");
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
        final ArtPaths artPaths = model.artPaths();
        assertions.record(
                "artPaths.handle", true, artPaths != null, artPaths != null ? ProbeTerminal.PASS : ProbeTerminal.FAIL);
        if (artPaths == null) {
            return;
        }
        final List<ArtPath> all = artPaths.all();
        final Optional<String> providerVersion = artPaths.providerVersion();
        report.append("artPaths.count=").append(all.size()).append('\n');
        report.append("artPaths.providerVersion=")
                .append(providerVersion.orElse("<none>"))
                .append('\n');
        assertions.record(
                "artPaths.all.readable", ">=0", all.size(), all != null ? ProbeTerminal.PASS : ProbeTerminal.FAIL);
        assertions.record(
                "artPaths.providerVersion.present",
                true,
                providerVersion.isPresent(),
                providerVersion.isPresent() ? ProbeTerminal.PASS : ProbeTerminal.FAIL);
        if (providerVersion.isEmpty()) {
            return;
        }
        exerciseDrawAttributesAndBrushes(artPaths, report);
    }

    private void exerciseDrawAttributesAndBrushes(final ArtPaths artPaths, final StringBuilder report) {
        final CubismHistory history = context.cubism().history();
        final ArtPathGeometry probeGeometry = new ArtPathGeometry(
                List.of(
                        new ArtPathPoint(
                                Optional.empty(),
                                new Point2(-20.0f, 0.0f),
                                4.0f,
                                1.0f,
                                ArtPathPoint.DEFAULT_COLOR,
                                false),
                        new ArtPathPoint(
                                Optional.empty(),
                                new Point2(20.0f, 0.0f),
                                4.0f,
                                1.0f,
                                ArtPathPoint.DEFAULT_COLOR,
                                false)),
                false,
                Optional.empty(),
                Optional.empty());
        final ArtPath created = artPaths.create("ProbeArtPath", probeGeometry);
        int undoSteps = 1;
        try {
            created.setColorComposition(ColorComposition.MULTIPLY);
            undoSteps++;
            final BlendMode blendAfter = artPaths.find(created.id()).blendMode();
            assertions.record(
                    "artPath.blendMode.multiply",
                    BlendMode.MULTIPLICATIVE,
                    blendAfter,
                    blendAfter == BlendMode.MULTIPLICATIVE ? ProbeTerminal.PASS : ProbeTerminal.FAIL);

            final Color expectedMultiply = new Color(0.75f, 0.50f, 0.25f, 1.0f);
            created.setMultiplyColor(expectedMultiply);
            undoSteps++;
            final Color multiplyAfter = artPaths.find(created.id()).multiplyColor();
            assertions.record(
                    "artPath.multiplyColor.roundtrip",
                    expectedMultiply,
                    multiplyAfter,
                    colorsClose(multiplyAfter, expectedMultiply) ? ProbeTerminal.PASS : ProbeTerminal.FAIL);

            final Color expectedScreen = new Color(0.10f, 0.20f, 0.30f, 1.0f);
            created.setScreenColor(expectedScreen);
            undoSteps++;
            final Color screenAfter = artPaths.find(created.id()).screenColor();
            assertions.record(
                    "artPath.screenColor.roundtrip",
                    expectedScreen,
                    screenAfter,
                    colorsClose(screenAfter, expectedScreen) ? ProbeTerminal.PASS : ProbeTerminal.FAIL);

            created.setUserData("probe-user-data");
            undoSteps++;
            final String userDataAfter = artPaths.find(created.id()).userData();
            assertions.record(
                    "artPath.userData.roundtrip",
                    "probe-user-data",
                    userDataAfter,
                    "probe-user-data".equals(userDataAfter) ? ProbeTerminal.PASS : ProbeTerminal.FAIL);

            final ArtPathBrushPreset createdBrush = artPaths.createBrush(new ArtPathBrushSpec(
                    Optional.of("ProbeBrush"),
                    Optional.of("ProbeBrushId"),
                    Optional.of("SIMPLE"),
                    Optional.of(1.5f),
                    Optional.of(new ArtPathBrushPreset.TextureUvData(
                            0.0f, 0.25f, 0.5f, 0.75f, 1.0f, 0.0f, 0.2f, 0.8f, 1.0f)),
                    Optional.of(new ArtPathBrushPreset.FixWidthData(0.1f, 0.2f)),
                    Optional.empty()));
            undoSteps++;
            report.append("artPaths.probeBrushGuid=")
                    .append(createdBrush.guid())
                    .append('\n');
            assertions.record(
                    "artPaths.brush.create",
                    "ProbeBrush",
                    createdBrush.name(),
                    "ProbeBrush".equals(createdBrush.name()) ? ProbeTerminal.PASS : ProbeTerminal.FAIL);

            final ArtPathBrushPreset updatedBrush = artPaths.updateBrush(
                    createdBrush.guid(),
                    new ArtPathBrushSpec(
                            Optional.of("ProbeBrushUpdated"),
                            Optional.empty(),
                            Optional.empty(),
                            Optional.of(2.25f),
                            Optional.empty(),
                            Optional.empty(),
                            Optional.empty()));
            undoSteps++;
            assertions.record(
                    "artPaths.brush.update",
                    "ProbeBrushUpdated",
                    updatedBrush.name(),
                    "ProbeBrushUpdated".equals(updatedBrush.name())
                                    && Math.abs(updatedBrush.widthCoefficient() - 2.25f) < 1e-4f
                            ? ProbeTerminal.PASS
                            : ProbeTerminal.FAIL);

            created.setBrushGuid(Optional.of(createdBrush.guid()));
            undoSteps++;
            boolean blockedDelete = false;
            try {
                artPaths.removeBrush(createdBrush.guid());
            } catch (final IllegalStateException expected) {
                blockedDelete = true;
            }
            assertions.record(
                    "artPaths.brush.removeGuarded",
                    true,
                    blockedDelete,
                    blockedDelete ? ProbeTerminal.PASS : ProbeTerminal.FAIL);

            created.setBrushGuid(Optional.empty());
            undoSteps++;
            artPaths.removeBrush(createdBrush.guid());
            undoSteps++;
            final boolean removed =
                    artPaths.brushes().stream().noneMatch(b -> b.guid().equals(createdBrush.guid()));
            assertions.record(
                    "artPaths.brush.remove", true, removed, removed ? ProbeTerminal.PASS : ProbeTerminal.FAIL);

            history.undo(1);
            undoSteps--;
            final boolean restoredByUndo =
                    artPaths.brushes().stream().anyMatch(b -> b.guid().equals(createdBrush.guid()));
            assertions.record(
                    "artPaths.brush.removeUndo",
                    true,
                    restoredByUndo,
                    restoredByUndo ? ProbeTerminal.PASS : ProbeTerminal.FAIL);

            history.redo(1);
            undoSteps++;
            final boolean removedByRedo =
                    artPaths.brushes().stream().noneMatch(b -> b.guid().equals(createdBrush.guid()));
            assertions.record(
                    "artPaths.brush.removeRedo",
                    true,
                    removedByRedo,
                    removedByRedo ? ProbeTerminal.PASS : ProbeTerminal.FAIL);
        } finally {
            for (int step = 0; step < undoSteps; step++) {
                try {
                    history.undo(1);
                } catch (final RuntimeException ignored) {
                    break;
                }
            }
        }
    }

    private static boolean colorsClose(final Color actual, final Color expected) {
        if (actual == null) {
            return false;
        }
        return Math.abs(actual.red() - expected.red()) < 0.02f
                && Math.abs(actual.green() - expected.green()) < 0.02f
                && Math.abs(actual.blue() - expected.blue()) < 0.02f
                && Math.abs(actual.alpha() - expected.alpha()) < 0.02f;
    }

    private void publish(final StringBuilder report) {
        assertions.appendPublication(report, ProbeAssertions.Records.NAMED, "status");
        final ProbeTerminal terminal = assertions.terminal();
        try {
            Files.createDirectories(stateDir);
            Files.writeString(stateDir.resolve("result.properties"), report.toString(), StandardCharsets.UTF_8);
        } catch (final Exception failure) {
            logger.warn("CUBISM5_ART_PATH_PROBE_WRITE_FAILED " + failure.getMessage());
        }
        logger.info("CUBISM5_ART_PATH_PROBE_TERMINAL status=" + terminal.name() + " " + assertions.counts());
        if (SessionGate.enabled()) {
            SessionGate.complete(stateDir, terminal.name());
        }
    }
}
