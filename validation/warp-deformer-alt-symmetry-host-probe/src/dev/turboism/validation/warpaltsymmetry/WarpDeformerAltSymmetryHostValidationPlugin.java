package dev.turboism.validation.warpaltsymmetry;

import dev.turboism.sdk.cubism.CubismPlugin;
import dev.turboism.sdk.cubism.history.CubismHistory;
import dev.turboism.sdk.cubism.history.HistoryMoveResult;
import dev.turboism.sdk.cubism.history.HistorySnapshot;
import dev.turboism.sdk.cubism.model.CubismModel;
import dev.turboism.sdk.cubism.model.Point2;
import dev.turboism.sdk.cubism.model.WarpDeformer;
import dev.turboism.sdk.cubism.model.WarpGrid;
import dev.turboism.sdk.cubism.warp.WarpAltMirrorParticipation;
import dev.turboism.sdk.plugin.PluginContext;
import dev.turboism.sdk.plugin.PluginLogger;
import dev.turboism.validation.shared.mapping.ProbeHostMappingResolver;
import dev.turboism.validation.shared.reflect.ProbeReflect;
import java.awt.GraphicsEnvironment;
import java.awt.Rectangle;
import java.awt.Robot;
import java.awt.Toolkit;
import java.awt.Window;
import java.awt.event.InputEvent;
import java.awt.event.KeyEvent;
import java.awt.image.BufferedImage;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.nio.file.StandardOpenOption;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import javax.swing.SwingUtilities;

/**
 * Task-local reconnaissance probe for Warp deformer control points on an exact
 * Cubism host.
 *
 * <p>It answers three questions that the Alt-symmetry feature depends on, using
 * only the public SDK and plain JDK AWT/Swing:</p>
 *
 * <ol>
 *   <li><b>Baseline.</b> Does {@code model.warpDeformers()} project the fixture's
 *       Warp transform grids, and with which dimensions?</li>
 *   <li><b>Write path.</b> Does a bounded {@code WarpDeformer.replaceGrid(...)}
 *       round-trip through the documented {@code DeformerHooks} override family and
 *       the native Undo manager, returning the exact grid that was requested?</li>
 *   <li><b>Native ingress.</b> When a real {@link Robot} gesture Alt-drags inside the
 *       modeling viewport, does the native control-point drag reach that same write
 *       path (hook counters change), and does the committed transform grid become
 *       mirror-symmetric about the pre-drag frame midline?</li>
 * </ol>
 *
 * <p>Question 3 is deliberately reported, not asserted: a gesture that lands on empty
 * canvas and a gesture that lands on a control point with no Alt semantics both leave
 * the grid unchanged. The probe therefore records the exact screen point, captures
 * before/after screenshots as evidence, and reports a {@code drive-verdict} for human
 * review instead of converting an inconclusive observation into a claim.</p>
 *
 * <p>All mutations are confined to the task-scoped fixture copy. The probe never saves
 * and inspects only its own process' windows. The {@code weightStroke} mode additionally
 * reflects into {@code com.live2d.*} editor objects to reproduce the toolbar's own
 * activation path for the Brush Selection tool, the modeling selector's own object
 * selection entry points, and the camera's own document→component projection, so the
 * Robot stroke lands on a real control point without relying on calibrated pixels.</p>
 */
public final class WarpDeformerAltSymmetryHostValidationPlugin implements CubismPlugin {

    private static final String MODE_PROPERTY = "turboism.validation.warpAlt.mode";
    private static final String SCREEN_PROPERTY = "turboism.validation.warpAlt.screen";
    private static final String DRAG_PROPERTY = "turboism.validation.warpAlt.drag";
    private static final String DEFORMER_PROPERTY = "turboism.validation.warpAlt.deformer";

    private static final String MODE_ANALYSE = "analyse";
    private static final String MODE_DRIVE = "drive";
    private static final String MODE_OBSERVE = "observe";
    private static final String MODE_WEIGHT_STROKE = "weightStroke";
    private static final String MODE_DRIVE_GESTURE = "driveGesture";
    private static final String MODE_DEFORM_BRUSH = "deformBrush";
    private static final String DEFORM_BRUSH_GROUP =
            "com.live2d.cubism.view.palette.tool.toolMode.deformBrush.ToolGroup_DeformBrush";
    private static final String ARROW_GROUP = "com.live2d.cubism.view.palette.tool.toolMode.arrow.ToolGroup_Arrow";
    private static final String MODE_BEZIER_HANDLE = "bezierHandle";
    private static final String AXIS_PROPERTY = "turboism.validation.warpAlt.axis";
    private static final String TOOL_PROPERTY = "turboism.validation.warpAlt.tool";
    private static final String PRESELECT_PROPERTY = "turboism.validation.warpAlt.preselect";
    private static final String STROKE2_PROPERTY = "turboism.validation.warpAlt.screen2";
    private static final String POINT_PROPERTY = "turboism.validation.warpAlt.point";
    private static final String OBSERVE_SECONDS_PROPERTY = "turboism.validation.warpAlt.observeSeconds";
    private static final long OBSERVE_POLL_MILLIS = 1_000L;
    private static final long DEFAULT_OBSERVE_SECONDS = 900L;
    private static final int DIFF_LIMIT = 12;

    private static final String RESULT_FILE_NAME = "warp-deformer-alt-symmetry-result.properties";
    private static final String PROBE_READY_MARKER = "WARP_ALT_PROBE_READY";
    private static final String PROBE_RESULT_MARKER = "WARP_ALT_PROBE_RESULT";

    private static final long MODEL_READY_TIMEOUT_MILLIS = 240_000L;
    private static final long MODEL_READY_STEP_MILLIS = 1_000L;
    private static final long SETTLE_MILLIS = 1_500L;
    private static final long GESTURE_STEP_MILLIS = 120L;
    private static final int DRIVE_STEPS = 4;
    private static final float MOVE_EPSILON = 1.0e-3f;

    /** Delay before asking the host to close, so the runner can poll the terminal result. */
    private static final long HOST_CLOSE_DELAY_MILLIS = 6_000L;
    /**
     * Bounded window for the detached graceful close before the validation JVM exits
     * explicitly. The document is dirty after the grid round-trip, so the host raises its
     * own save prompt, which keeps the close from completing; the runner's graceful-exit
     * gate is satisfied by a normal launcher exit, matching the reviewed PSD clip-mask probe.
     */
    private static final long HOST_CLOSE_GRACE_MILLIS = 12_000L;

    private static final long HOST_CLOSE_FALLBACK_MILLIS = 15_000L;
    private static final long HOST_CLOSE_FOCUS_SETTLE_MILLIS = 500L;
    private static final long HOST_CLOSE_TIMEOUT_MILLIS = 60_000L;
    private static final long HOST_CLOSE_STEP_MILLIS = 200L;

    /** Reference drag offset used when the task does not supply one. */
    private static final int DEFAULT_DRAG_DX = 48;

    private static final int BEZIER_DIM = 4;
    private static final int DEFAULT_DRAG_DY = -32;
    private static final float ARTMESH_LOCK_OFFSET_PX = 64.0f;
    private static final float ARTMESH_RESET_OFFSET_PX = 96.0f;
    private static final int ARTMESH_LOCK_DRAG_TEST_DX = 16;
    private static final int ARTMESH_LOCK_DRAG_TEST_DY = 16;
    private static final int ARTMESH_RESET_DRAG_TEST_DX = 24;
    private static final int ARTMESH_RESET_DRAG_TEST_DY = 18;
    private static final double ARTMESH_AXIS_TOLERANCE = 0.5;
    private static final double ARTMESH_ANGLE_TOLERANCE = 1.0e-3;
    private static final long ARTMESH_UI_SETTLE_MILLIS = 600L;

    private PluginContext context;
    private PluginLogger logger;

    private final AtomicInteger hookBeforeCount = new AtomicInteger();
    private final AtomicInteger hookChangedCount = new AtomicInteger();
    private final AtomicInteger hookAfterCount = new AtomicInteger();
    private final AtomicReference<String> lastHookDeformer = new AtomicReference<>("");
    private final AtomicReference<String> lastHookBeforeGrid = new AtomicReference<>("");
    private final AtomicReference<String> lastHookChangedGrid = new AtomicReference<>("");
    /** Baseline grids keyed by deformer id, captured before the observe window. */
    private final java.util.Map<String, WarpGrid> baselineGrids = new java.util.HashMap<>();

    private volatile boolean stopped;
    private Thread worker;

    @Override
    public void init(final PluginContext context) {
        this.context = context;
        this.logger = context.logger();
        worker = new Thread(this::runSafely, "warp-alt-symmetry-probe");
        worker.setDaemon(true);
        worker.start();
    }

    @Override
    public void enable() {
        logger.info("WARP_ALT_PROBE_ENABLED");
    }

    @Override
    public void disable() {
        stopped = true;
        logger.info("WARP_ALT_PROBE_DISABLED");
    }

    @Override
    public void shutdown() {
        stopped = true;
        logger.info("WARP_ALT_PROBE_SHUTDOWN");
    }

    // ------------------------------------------------------------------
    // Override-based hook observation
    // ------------------------------------------------------------------

    @Override
    public WarpGrid beforeReplaceWarpDeformerGrid(final WarpDeformer deformer, final WarpGrid grid) {
        hookBeforeCount.incrementAndGet();
        lastHookDeformer.set(safeId(deformer));
        lastHookBeforeGrid.set(fingerprint(grid));
        logger.info("WARP_ALT_HOOK before deformer=" + safeId(deformer) + " grid=" + fingerprint(grid));
        return grid;
    }

    @Override
    public void onWarpDeformerGridChanged(final WarpDeformer deformer, final WarpGrid oldGrid, final WarpGrid newGrid) {
        hookChangedCount.incrementAndGet();
        lastHookDeformer.set(safeId(deformer));
        lastHookChangedGrid.set(fingerprint(newGrid));
        logger.info("WARP_ALT_HOOK changed deformer=" + safeId(deformer)
                + " old=" + fingerprint(oldGrid) + " new=" + fingerprint(newGrid)
                + " diff=" + diffSummary(oldGrid, newGrid));
    }

    @Override
    public void afterReplaceWarpDeformerGrid(final WarpDeformer deformer, final WarpGrid grid) {
        hookAfterCount.incrementAndGet();
        lastHookDeformer.set(safeId(deformer));
        logger.info("WARP_ALT_HOOK after deformer=" + safeId(deformer) + " grid=" + fingerprint(grid));
    }

    // ------------------------------------------------------------------
    // Probe driver
    // ------------------------------------------------------------------

    private void runSafely() {
        final List<String> failures = new ArrayList<>();
        final Report report = new Report();
        try {
            report.put("mode", mode());
            recordGrantedPermissions(report);
            if (!awaitModelReady(failures)) {
                report.put("modelReady", "false");
                finish(report, failures);
                return;
            }
            report.put("modelReady", "true");
            logger.info(PROBE_READY_MARKER);

            final CubismModel model = context.cubism().model().active();
            final List<WarpDeformer> warps = model.warpDeformers().all();
            report.put("warpDeformerCount", Integer.toString(warps.size()));
            recordBaseline(warps, report);

            final WarpDeformer target = selectTarget(warps);
            if (MODE_WEIGHT_STROKE.equals(mode())) {
                // Brush-selection weight mirroring: the probe drives real Robot
                // strokes with the armed axis off (control) then on (mirror), and
                // asserts the bridge's applied counter/pairing. The grid
                // round-trip is skipped — this mode mutates selection weights,
                // not the transform grid.
                if (target != null) {
                    report.put("target.id", safeId(target));
                    report.put("target.name", safeName(target));
                }
                recordWeightStroke(target, report, failures);
            } else if (MODE_DRIVE_GESTURE.equals(mode()) || MODE_DEFORM_BRUSH.equals(mode())) {
                if (target != null) {
                    report.put("target.id", safeId(target));
                    report.put("target.name", safeName(target));
                }
                recordDriveGesture(target, report, failures, MODE_DEFORM_BRUSH.equals(mode()));
            } else if (MODE_BEZIER_HANDLE.equals(mode())) {
                // Green bezier-handle mirroring: same deterministic choreography,
                // then a real Robot drag on a projected CONTROL_* handle tip. The
                // before/after bezier-ref snapshots must pair up under the armed
                // axis' (col,row,kind) mirror map — including propagated
                // opposite-handle/neighbor writes.
                if (target != null) {
                    report.put("target.id", safeId(target));
                    report.put("target.name", safeName(target));
                }
                recordBezierHandle(target, report, failures);
            } else if (MODE_OBSERVE.equals(mode())) {
                // Human-in-the-loop mode: the probe never writes. The operator drags
                // control points in the host window while the hook family records what
                // the native ingress commits, which answers whether a real viewport
                // drag reaches the same write path the SDK round-trip proved.
                if (target != null) {
                    report.put("target.id", safeId(target));
                    report.put("target.name", safeName(target));
                }
                recordObserveWindow(report, failures);
            } else if (target == null) {
                failures.add("no Warp deformer with at least 2x2 transform divisions was readable");
            } else {
                report.put("target.id", safeId(target));
                report.put("target.name", safeName(target));
                recordRoundTrip(target, report, failures);
            }

            if (MODE_DRIVE.equals(mode()) && !stopped) {
                recordDrive(target, report, failures);
            }
        } catch (RuntimeException | Error failure) {
            failures.add("probe failed: " + failure.getClass().getName() + ": " + failure.getMessage());
            logger.warn("WARP_ALT_PROBE_FAILED " + failure.getClass().getName());
        } finally {
            finish(report, failures);
        }
    }

    /**
     * Bounded poll for an active modeling model. One present snapshot suffices; the
     * model is never mutated or saved while waiting.
     */
    /**
     * Records the permissions this plugin actually holds. The runtime registers no Deformer
     * observer without {@code turboism.cubism.model.observe} and no rewrite-capable Deformer
     * interceptor without {@code turboism.cubism.model.intercept}, so a silent hook family is
     * otherwise indistinguishable from an unwired one.
     */
    private void recordGrantedPermissions(final Report report) {
        try {
            final List<dev.turboism.sdk.permission.PluginPermission> granted = context.permissions();
            final List<String> ids = new ArrayList<>();
            for (dev.turboism.sdk.permission.PluginPermission permission : granted) {
                ids.add(permission.id());
            }
            java.util.Collections.sort(ids);
            report.put("permissions.count", Integer.toString(ids.size()));
            report.put("permissions", String.join(",", ids));
            logger.info("WARP_ALT_PERMISSIONS " + String.join(",", ids));
        } catch (RuntimeException | Error failure) {
            report.put("permissions", "unavailable:" + failure.getClass().getSimpleName());
        }
    }

    private boolean awaitModelReady(final List<String> failures) {
        final long deadline = System.currentTimeMillis() + MODEL_READY_TIMEOUT_MILLIS;
        int attempts = 0;
        while (System.currentTimeMillis() < deadline && !stopped) {
            attempts++;
            try {
                if (context.cubism().runtime().model().isPresent()) {
                    logger.info("WARP_ALT_MODEL_READY attempts=" + attempts);
                    return true;
                }
            } catch (RuntimeException | Error failure) {
                failures.add(
                        "model readiness snapshot failed: " + failure.getClass().getSimpleName());
                return false;
            }
            sleep(MODEL_READY_STEP_MILLIS);
        }
        failures.add("model readiness timeout after " + attempts + " attempts");
        logger.warn("WARP_ALT_MODEL_READY_TIMEOUT attempts=" + attempts);
        return false;
    }

    private void recordBaseline(final List<WarpDeformer> warps, final Report report) {
        for (int index = 0; index < warps.size(); index++) {
            final WarpDeformer deformer = warps.get(index);
            final String prefix = "warp." + index + ".";
            try {
                final WarpGrid grid = deformer.grid();
                if (!grid.controlPoints().isEmpty()) {
                    baselineGrids.put(safeId(deformer), grid);
                }
                report.put(prefix + "id", safeId(deformer));
                report.put(prefix + "name", safeName(deformer));
                report.put(prefix + "rows", Integer.toString(grid.rows()));
                report.put(prefix + "columns", Integer.toString(grid.columns()));
                report.put(prefix + "quadTransform", Boolean.toString(grid.quadTransform()));
                report.put(
                        prefix + "pointCount",
                        Integer.toString(grid.controlPoints().size()));
                report.put(prefix + "grid", fingerprint(grid));
                logger.info("WARP_ALT_BASELINE index=" + index
                        + " id=" + safeId(deformer)
                        + " rows=" + grid.rows() + " columns=" + grid.columns()
                        + " quad=" + grid.quadTransform()
                        + " points=" + grid.controlPoints().size());
            } catch (RuntimeException | Error failure) {
                report.put(prefix + "error", failure.getClass().getSimpleName());
                logger.warn("WARP_ALT_BASELINE_FAILED index=" + index + " type="
                        + failure.getClass().getSimpleName());
            }
        }
    }

    /** Prefers an explicit name filter, then the first grid with an odd or even split. */
    private WarpDeformer selectTarget(final List<WarpDeformer> warps) {
        final String filter = System.getProperty(DEFORMER_PROPERTY, "").strip();
        WarpDeformer fallback = null;
        for (WarpDeformer deformer : warps) {
            final WarpGrid grid;
            try {
                grid = deformer.grid();
            } catch (RuntimeException | Error failure) {
                continue;
            }
            if (grid.rows() < 2 || grid.columns() < 2) {
                continue;
            }
            if (fallback == null) {
                fallback = deformer;
            }
            if (!filter.isEmpty() && safeName(deformer).contains(filter)) {
                return deformer;
            }
        }
        return fallback;
    }

    /**
     * Moves one transform control point through the SDK, then requires the read-back to
     * match, the three documented hook overrides to fire exactly once each, native Undo
     * to restore the original grid and native Redo to reapply the requested one. The
     * original grid is written back afterwards so the document is left as found.
     */
    private void recordRoundTrip(final WarpDeformer target, final Report report, final List<String> failures) {
        final WarpGrid before;
        try {
            before = target.grid();
        } catch (RuntimeException | Error failure) {
            failures.add("target grid read failed: " + failure.getClass().getSimpleName());
            return;
        }
        if (before.controlPoints().isEmpty()) {
            failures.add("target grid has no control points");
            return;
        }

        final Point2 first = before.controlPoints().get(0);
        final WarpGrid requested = before.withControlPoint(0, first.x() + 7.5f, first.y() - 3.25f);
        report.put("roundTrip.before", fingerprint(before));
        report.put("roundTrip.requested", fingerprint(requested));

        final int beforeCounts = hookBeforeCount.get();
        final int changedCounts = hookChangedCount.get();
        final int afterCounts = hookAfterCount.get();

        try {
            target.replaceGrid(requested);
        } catch (RuntimeException | Error failure) {
            failures.add("replaceGrid failed: " + failure.getClass().getName());
            logger.warn("WARP_ALT_ROUNDTRIP_WRITE_FAILED " + failure.getClass().getName());
            return;
        }
        sleep(SETTLE_MILLIS);

        final WarpGrid after;
        try {
            after = target.grid();
        } catch (RuntimeException | Error failure) {
            failures.add("post-write grid read failed: " + failure.getClass().getSimpleName());
            return;
        }
        report.put("roundTrip.after", fingerprint(after));
        final boolean matched = samePoints(requested, after);
        report.put("roundTrip.readBackMatched", Boolean.toString(matched));
        report.put("roundTrip.hookBeforeDelta", Integer.toString(hookBeforeCount.get() - beforeCounts));
        report.put("roundTrip.hookChangedDelta", Integer.toString(hookChangedCount.get() - changedCounts));
        report.put("roundTrip.hookAfterDelta", Integer.toString(hookAfterCount.get() - afterCounts));
        logger.info("WARP_ALT_ROUNDTRIP_READBACK matched=" + matched
                + " hookBeforeDelta=" + (hookBeforeCount.get() - beforeCounts)
                + " hookChangedDelta=" + (hookChangedCount.get() - changedCounts)
                + " hookAfterDelta=" + (hookAfterCount.get() - afterCounts));
        if (!matched) {
            failures.add("replaceGrid read-back did not match the requested grid");
        }
        if (hookBeforeCount.get() - beforeCounts < 1
                || hookChangedCount.get() - changedCounts < 1
                || hookAfterCount.get() - afterCounts < 1) {
            failures.add("replaceGrid did not fire the full before/changed/after hook family");
        }

        recordUndoRedo(target, before, requested, report, failures);

        try {
            target.replaceGrid(before);
            sleep(SETTLE_MILLIS);
            report.put("roundTrip.restored", Boolean.toString(samePoints(before, target.grid())));
        } catch (RuntimeException | Error failure) {
            failures.add("grid restore failed: " + failure.getClass().getSimpleName());
        }
    }

    private void recordUndoRedo(
            final WarpDeformer target,
            final WarpGrid before,
            final WarpGrid requested,
            final Report report,
            final List<String> failures) {
        final CubismHistory history;
        try {
            history = context.cubism().history();
        } catch (RuntimeException | Error failure) {
            report.put("history.availability", "threw:" + failure.getClass().getSimpleName());
            return;
        }
        final HistorySnapshot snapshot = history.snapshot();
        report.put("history.availability", snapshot.availability().name());
        report.put("history.positionBefore", Integer.toString(snapshot.position()));
        if (snapshot.availability() != HistorySnapshot.Availability.AVAILABLE) {
            logger.warn("WARP_ALT_HISTORY_UNAVAILABLE");
            return;
        }

        final HistoryMoveResult undo = history.undo(1);
        report.put("history.undoOutcome", undo.outcome().name());
        sleep(SETTLE_MILLIS);
        final boolean undoRestored;
        try {
            undoRestored = samePoints(before, target.grid());
        } catch (RuntimeException | Error failure) {
            failures.add("post-undo grid read failed: " + failure.getClass().getSimpleName());
            return;
        }
        report.put("history.undoRestored", Boolean.toString(undoRestored));
        logger.info("WARP_ALT_UNDO outcome=" + undo.outcome().name() + " restored=" + undoRestored);

        final HistoryMoveResult redo = history.redo(1);
        report.put("history.redoOutcome", redo.outcome().name());
        sleep(SETTLE_MILLIS);
        final boolean redoReapplied;
        try {
            redoReapplied = samePoints(requested, target.grid());
        } catch (RuntimeException | Error failure) {
            failures.add("post-redo grid read failed: " + failure.getClass().getSimpleName());
            return;
        }
        report.put("history.redoReapplied", Boolean.toString(redoReapplied));
        logger.info("WARP_ALT_REDO outcome=" + redo.outcome().name() + " reapplied=" + redoReapplied);

        if (!undoRestored) {
            failures.add("native Undo did not restore the pre-write Warp grid");
        }
        if (!redoReapplied) {
            failures.add("native Redo did not reapply the requested Warp grid");
        }
    }

    /** Drives native input; asserts axis rotation and a paired ArtMesh vertex displacement. */
    private void driveArtMeshObservation(final Report report) {
        final var handles = resolveWeightHostHandles(
                selectTarget(context.cubism().model().active().warpDeformers().all()), report);
        try {
            final Class<?> bridge = ProbeReflect.loadClass(
                    "dev.turboism.adapter.cubism.warpalt.NativeArtMeshSymmetryBridge",
                    true,
                    ClassLoader.getSystemClassLoader());
            final var statesField = ProbeReflect.declaredField(bridge, "STATES");
            statesField.setAccessible(true);
            final var states = (java.util.Map<?, ?>) statesField.get(null);
            Object state;
            synchronized (states) {
                state = states.values().iterator().next();
            }
            final var axisField = ProbeReflect.declaredField(state.getClass(), "axis");
            axisField.setAccessible(true);
            Object axis = axisField.get(state);
            final var pivotMethod = ProbeReflect.declaredMethod(axis.getClass(), "pivot");
            final var angleMethod = ProbeReflect.declaredMethod(axis.getClass(), "angle");
            pivotMethod.setAccessible(true);
            angleMethod.setAccessible(true);
            Object pivot = ProbeReflect.invoke(pivotMethod, axis);
            final var xMethod = ProbeReflect.declaredMethod(pivot.getClass(), "x");
            final var yMethod = ProbeReflect.declaredMethod(pivot.getClass(), "y");
            xMethod.setAccessible(true);
            yMethod.setAccessible(true);
            float cx = ((Number) ProbeReflect.invoke(xMethod, pivot)).floatValue();
            float cy = ((Number) ProbeReflect.invoke(yMethod, pivot)).floatValue();
            Class<?> vector = (Class<?>) handles.gv2Class();
            Object screen = ProbeReflect.publicMethod(handles.cameraManager().getClass(), "documentToComponent", vector)
                    .invoke(
                            handles.cameraManager(),
                            ProbeReflect.publicConstructor(vector, float.class, float.class)
                                    .newInstance(cx, cy));
            java.awt.Point origin = handles.viewport().getLocationOnScreen();
            int sx = origin.x
                    + Math.round(
                            ((Number) ProbeReflect.publicMethod(vector, "getX").invoke(screen)).floatValue());
            int sy = origin.y
                    + Math.round(
                            ((Number) ProbeReflect.publicMethod(vector, "getY").invoke(screen)).floatValue());
            final var rotationHandleMethod =
                    ProbeReflect.declaredMethod(bridge, "rotationHandle", Object.class, Object.class, axis.getClass());
            rotationHandleMethod.setAccessible(true);
            final Object zoomAxis = axis;
            Object normalHandle =
                    rotationHandleMethod.invoke(null, handles.cameraManager(), handles.viewContext(), axis);
            double normalArm = Math.hypot(
                    ((Number) ProbeReflect.invoke(xMethod, normalHandle)).doubleValue() - (sx - origin.x),
                    ((Number) ProbeReflect.invoke(yMethod, normalHandle)).doubleValue() - (sy - origin.y));
            Object wrapper = ProbeReflect.publicMethod(handles.cameraManager().getClass(), "getCameraWrapper")
                    .invoke(handles.cameraManager());
            float originalZoom = ((Number) ProbeReflect.publicMethod(wrapper.getClass(), "getCameraScale")
                            .invoke(wrapper))
                    .floatValue();
            final var frameLines = new java.util.concurrent.atomic.AtomicInteger(-1);
            final var frameCount = new java.util.concurrent.atomic.AtomicInteger();
            final var frameFailure = new java.util.concurrent.atomic.AtomicReference<Throwable>();
            final ProbeHostMappingResolver hostMappings = ProbeHostMappingResolver.loadDefault();
            final Class<?> componentType = ProbeReflect.loadClass(
                    hostMappings.resolveClassOrThrow("warpSymmetry.contextComponent"), true, handles.hostClassLoader());
            final Object frameObserver = java.lang.reflect.Proxy.newProxyInstance(
                    handles.hostClassLoader(), new Class<?>[] {componentType}, (proxy, method, arguments) -> {
                        if (method.getDeclaringClass() == Object.class)
                            return switch (method.getName()) {
                                case "hashCode" -> System.identityHashCode(proxy);
                                case "equals" -> proxy == arguments[0];
                                default -> "ArtMeshAxisFrameObserver";
                            };
                        try {
                            Object graph = ProbeReflect.publicMethod(
                                            handles.viewContext().getClass(), "getSceneGraph")
                                    .invoke(handles.viewContext());
                            Object root = ProbeReflect.publicMethod(graph.getClass(), "getObjectsOnComponent")
                                    .invoke(graph);
                            frameLines.set(countArtMeshAxisLines(root));
                            frameCount.incrementAndGet();
                        } catch (Throwable failure) {
                            frameFailure.set(failure);
                        }
                        return null;
                    });
            SwingUtilities.invokeAndWait(() -> {
                try {
                    ProbeReflect.publicMethod(handles.viewContext().getClass(), "addComponent", componentType)
                            .invoke(handles.viewContext(), frameObserver);
                } catch (ReflectiveOperationException failure) {
                    throw new IllegalStateException(failure);
                }
            });
            try {
                SwingUtilities.invokeAndWait(() -> {
                    try {
                        ProbeReflect.publicMethod(wrapper.getClass(), "setCameraScale", float.class)
                                .invoke(wrapper, originalZoom / 2);
                        ProbeReflect.publicMethod(handles.cameraManager().getClass(), "updateCamera", boolean.class)
                                .invoke(handles.cameraManager(), true);
                        ProbeReflect.publicMethod(handles.viewContext().getClass(), "repaintCanvas")
                                .invoke(handles.viewContext());
                    } catch (ReflectiveOperationException failure) {
                        throw new IllegalStateException(failure);
                    }
                });
                sleep(600);
                Object zoomHandle =
                        rotationHandleMethod.invoke(null, handles.cameraManager(), handles.viewContext(), zoomAxis);
                Object zoomPivot = ProbeReflect.publicMethod(
                                handles.cameraManager().getClass(), "documentToComponent", vector)
                        .invoke(
                                handles.cameraManager(),
                                ProbeReflect.publicConstructor(vector, float.class, float.class)
                                        .newInstance(cx, cy));
                double zoomArm = Math.hypot(
                        ((Number) ProbeReflect.invoke(xMethod, zoomHandle)).doubleValue()
                                - ((Number) ProbeReflect.publicMethod(vector, "getX")
                                                .invoke(zoomPivot))
                                        .doubleValue(),
                        ((Number) ProbeReflect.invoke(yMethod, zoomHandle)).doubleValue()
                                - ((Number) ProbeReflect.publicMethod(vector, "getY")
                                                .invoke(zoomPivot))
                                        .doubleValue());
                if (Math.abs(zoomArm / normalArm - 2) > .05)
                    throw new IllegalStateException(
                            "Rotation arm did not follow zoom: normal=" + normalArm + " zoom=" + zoomArm);
                logger.info("ARTMESH_NATIVE_ZOOM_PASS arm=" + normalArm + " zoomedArm=" + zoomArm);
                for (float factor : new float[] {.05f, .1f, .25f, .5f, 1, 2, 4, 8, 1}) {
                    SwingUtilities.invokeAndWait(() -> {
                        try {
                            frameCount.set(0);
                            ProbeReflect.publicMethod(wrapper.getClass(), "setCameraScale", float.class)
                                    .invoke(wrapper, originalZoom / factor);
                            ProbeReflect.publicMethod(handles.cameraManager().getClass(), "updateCamera", boolean.class)
                                    .invoke(handles.cameraManager(), true);
                            ProbeReflect.publicMethod(handles.viewContext().getClass(), "repaintCanvas")
                                    .invoke(handles.viewContext());
                        } catch (ReflectiveOperationException failure) {
                            throw new IllegalStateException(failure);
                        }
                    });
                    sleep(300);
                    long frameDeadline = System.currentTimeMillis() + 2000;
                    while (frameCount.get() == 0
                            && frameFailure.get() == null
                            && System.currentTimeMillis() < frameDeadline) sleep(20);
                    if (frameFailure.get() != null)
                        throw new IllegalStateException("Frame observation failed", frameFailure.get());
                    if (axisField.get(state) != zoomAxis || frameCount.get() == 0 || frameLines.get() != 2)
                        throw new IllegalStateException("Axis lost during zoom factor=" + factor + " frames="
                                + frameCount.get() + " activeLines=" + frameLines.get());
                }
                logger.info("ARTMESH_NATIVE_ZOOM_SWEEP_PASS factors=.05,.1,.25,.5,1,2,4,8,1");
            } finally {
                SwingUtilities.invokeAndWait(() -> {
                    try {
                        ProbeReflect.publicMethod(handles.viewContext().getClass(), "removeComponent", componentType)
                                .invoke(handles.viewContext(), frameObserver);
                        ProbeReflect.publicMethod(wrapper.getClass(), "setCameraScale", float.class)
                                .invoke(wrapper, originalZoom);
                        ProbeReflect.publicMethod(handles.cameraManager().getClass(), "updateCamera", boolean.class)
                                .invoke(handles.cameraManager(), true);
                        ProbeReflect.publicMethod(handles.viewContext().getClass(), "repaintCanvas")
                                .invoke(handles.viewContext());
                    } catch (ReflectiveOperationException failure) {
                        throw new IllegalStateException(failure);
                    }
                });
                sleep(600);
            }
            origin = handles.viewport().getLocationOnScreen();
            Object restoredScreen = ProbeReflect.publicMethod(
                            handles.cameraManager().getClass(), "documentToComponent", vector)
                    .invoke(
                            handles.cameraManager(),
                            ProbeReflect.publicConstructor(vector, float.class, float.class)
                                    .newInstance(cx, cy));
            sx = origin.x
                    + Math.round(
                            ((Number) ProbeReflect.publicMethod(vector, "getX").invoke(restoredScreen)).floatValue());
            sy = origin.y
                    + Math.round(
                            ((Number) ProbeReflect.publicMethod(vector, "getY").invoke(restoredScreen)).floatValue());
            final double initialAngle = ((Number) ProbeReflect.invoke(angleMethod, axis)).doubleValue();
            final var meshesBefore = (java.util.List<?>)
                    ProbeReflect.publicMethod(handles.model().getClass(), "getAllArtMeshes")
                            .invoke(handles.model());
            Object formBefore = ProbeReflect.publicMethod(meshesBefore.get(0).getClass(), "getCalculatedForm")
                    .invoke(meshesBefore.get(0));
            float[] untouched = ((float[]) ProbeReflect.publicMethod(formBefore.getClass(), "getPositions")
                            .invoke(formBefore))
                    .clone();
            dispatchGesture(handles.viewport(), origin, sx, sy, 13, 17);
            sleep(700);
            axis = axisField.get(state);
            Object movedPivot = ProbeReflect.invoke(pivotMethod, axis);
            Object movedScreen = ProbeReflect.publicMethod(
                            handles.cameraManager().getClass(), "documentToComponent", vector)
                    .invoke(
                            handles.cameraManager(),
                            ProbeReflect.publicConstructor(vector, float.class, float.class)
                                    .newInstance(
                                            ((Number) ProbeReflect.invoke(xMethod, movedPivot)).floatValue(),
                                            ((Number) ProbeReflect.invoke(yMethod, movedPivot)).floatValue()));
            float movedX = ((Number) ProbeReflect.publicMethod(vector, "getX").invoke(movedScreen)).floatValue();
            float movedY = ((Number) ProbeReflect.publicMethod(vector, "getY").invoke(movedScreen)).floatValue();
            if (Math.hypot(movedX - (sx - origin.x + 13), movedY - (sy - origin.y + 17)) > 2
                    || Math.abs(((Number) ProbeReflect.invoke(angleMethod, axis)).doubleValue() - initialAngle) > .001)
                throw new IllegalStateException("Native center drag mismatch: expected=" + (sx - origin.x + 13) + ","
                        + (sy - origin.y + 17) + " actual=" + movedX + "," + movedY + " angle="
                        + ProbeReflect.invoke(angleMethod, axis));
            Object unchangedForm = ProbeReflect.publicMethod(meshesBefore.get(0).getClass(), "getCalculatedForm")
                    .invoke(meshesBefore.get(0));
            if (!java.util.Arrays.equals(
                    untouched, (float[]) ProbeReflect.publicMethod(unchangedForm.getClass(), "getPositions")
                            .invoke(unchangedForm)))
                throw new IllegalStateException("Moving axis changed mesh vertices");
            logger.info("ARTMESH_NATIVE_TRANSLATION_PASS delta=13,17");
            final var rotationHandle =
                    ProbeReflect.declaredMethod(bridge, "rotationHandle", Object.class, Object.class, axis.getClass());
            rotationHandle.setAccessible(true);
            Object handle = rotationHandle.invoke(null, handles.cameraManager(), handles.viewContext(), axis);
            int hx = Math.round(((Number) ProbeReflect.invoke(xMethod, handle)).floatValue());
            int hy = Math.round(((Number) ProbeReflect.invoke(yMethod, handle)).floatValue());
            dispatchGesture(
                    handles.viewport(),
                    origin,
                    origin.x + hx,
                    origin.y + hy,
                    Math.round(movedX + 45) - hx,
                    Math.round(movedY - 45) - hy);
            sleep(700);
            double angle = ((Number) ProbeReflect.invoke(angleMethod, axisField.get(state))).doubleValue();
            if (Math.abs(angle - initialAngle) < .2)
                throw new IllegalStateException("Native axis rotation did not change angle");
            logger.info("ARTMESH_NATIVE_ROTATION_PASS angle=" + angle);
            context.services()
                    .require(dev.turboism.sdk.cubism.mesh.ArtMeshMirrorService.class)
                    .resetAxis();
            sleep(500);
            final var meshes = (java.util.List<?>)
                    ProbeReflect.publicMethod(handles.model().getClass(), "getAllArtMeshes")
                            .invoke(handles.model());
            Object mesh = meshes.get(0);
            Object form = ProbeReflect.publicMethod(mesh.getClass(), "getCalculatedForm")
                    .invoke(mesh);
            float[] before = ((float[]) ProbeReflect.publicMethod(form.getClass(), "getPositions")
                            .invoke(form))
                    .clone();
            Object vertex = ProbeReflect.publicMethod(handles.cameraManager().getClass(), "documentToComponent", vector)
                    .invoke(
                            handles.cameraManager(),
                            ProbeReflect.publicConstructor(vector, float.class, float.class)
                                    .newInstance(before[0], before[1]));
            int vx = origin.x
                    + Math.round(
                            ((Number) ProbeReflect.publicMethod(vector, "getX").invoke(vertex)).floatValue());
            int vy = origin.y
                    + Math.round(
                            ((Number) ProbeReflect.publicMethod(vector, "getY").invoke(vertex)).floatValue());
            dispatchGesture(handles.viewport(), origin, vx, vy, 18, -12);
            sleep(700);
            form = ProbeReflect.publicMethod(mesh.getClass(), "getCalculatedForm")
                    .invoke(mesh);
            float[] after = (float[])
                    ProbeReflect.publicMethod(form.getClass(), "getPositions").invoke(form);
            int paired = -1;
            for (int j = 2; j < before.length; j += 2) {
                if (Math.hypot(before[j] - (2 * cx - before[0]), before[j + 1] - before[1]) < .1) paired = j;
            }
            if (paired < 0) throw new IllegalStateException("Fixture first vertex has no mirror partner");
            float dx = after[0] - before[0], dy = after[1] - before[1];
            float mx = after[paired] - before[paired], my = after[paired + 1] - before[paired + 1];
            if (Math.hypot(dx, dy) < .1 || Math.hypot(dx + mx, dy - my) > .2)
                throw new IllegalStateException(
                        "Native vertex mirror mismatch delta=" + dx + "," + dy + " counterpart=" + mx + "," + my);
            logger.info("ARTMESH_NATIVE_VERTEX_MIRROR_PASS delta=" + dx + "," + dy + " counterpart=" + mx + "," + my);
            // Repeat the native vertex gesture with a deliberately non-cardinal axis.
            // Existing vertices are only approximately mirrored around this tilted line.
            context.services()
                    .require(dev.turboism.sdk.cubism.mesh.ArtMeshMirrorService.class)
                    .resetAxis();
            sleep(500);
            Object tiltedAxis = axisField.get(state);
            Object tiltedPivot = ProbeReflect.invoke(pivotMethod, tiltedAxis);
            float tx = ((Number) ProbeReflect.invoke(xMethod, tiltedPivot)).floatValue();
            float ty = ((Number) ProbeReflect.invoke(yMethod, tiltedPivot)).floatValue();
            Object tiltedHandle =
                    rotationHandle.invoke(null, handles.cameraManager(), handles.viewContext(), tiltedAxis);
            int thx = Math.round(((Number) ProbeReflect.invoke(xMethod, tiltedHandle)).floatValue());
            int thy = Math.round(((Number) ProbeReflect.invoke(yMethod, tiltedHandle)).floatValue());
            double requestedAngle = Math.toRadians(83);
            Object tiltedTarget = ProbeReflect.publicMethod(
                            handles.cameraManager().getClass(), "documentToComponent", vector)
                    .invoke(
                            handles.cameraManager(),
                            ProbeReflect.publicConstructor(vector, float.class, float.class)
                                    .newInstance(
                                            tx + (float) Math.cos(requestedAngle) * 400,
                                            ty + (float) Math.sin(requestedAngle) * 400));
            dispatchGesture(
                    handles.viewport(),
                    origin,
                    origin.x + thx,
                    origin.y + thy,
                    Math.round(((Number) ProbeReflect.publicMethod(vector, "getX")
                                            .invoke(tiltedTarget))
                                    .floatValue())
                            - thx,
                    Math.round(((Number) ProbeReflect.publicMethod(vector, "getY")
                                            .invoke(tiltedTarget))
                                    .floatValue())
                            - thy);
            sleep(500);
            double tiltedAngle = ((Number) ProbeReflect.invoke(angleMethod, axisField.get(state))).doubleValue();
            if (Math.abs(tiltedAngle - requestedAngle) > .04)
                throw new IllegalStateException("Tilted axis rotation mismatch: " + tiltedAngle);
            Object tiltedForm = ProbeReflect.publicMethod(mesh.getClass(), "getCalculatedForm")
                    .invoke(mesh);
            float[] tiltedBefore = ((float[]) ProbeReflect.publicMethod(tiltedForm.getClass(), "getPositions")
                            .invoke(tiltedForm))
                    .clone();
            Object tiltedVertex = ProbeReflect.publicMethod(
                            handles.cameraManager().getClass(), "documentToComponent", vector)
                    .invoke(
                            handles.cameraManager(),
                            ProbeReflect.publicConstructor(vector, float.class, float.class)
                                    .newInstance(tiltedBefore[0], tiltedBefore[1]));
            dispatchGesture(
                    handles.viewport(),
                    origin,
                    origin.x
                            + Math.round(((Number) ProbeReflect.publicMethod(vector, "getX")
                                            .invoke(tiltedVertex))
                                    .floatValue()),
                    origin.y
                            + Math.round(((Number) ProbeReflect.publicMethod(vector, "getY")
                                            .invoke(tiltedVertex))
                                    .floatValue()),
                    -10,
                    8);
            sleep(700);
            tiltedForm = ProbeReflect.publicMethod(mesh.getClass(), "getCalculatedForm")
                    .invoke(mesh);
            float[] tiltedAfter = (float[]) ProbeReflect.publicMethod(tiltedForm.getClass(), "getPositions")
                    .invoke(tiltedForm);
            float tdx = tiltedAfter[0] - tiltedBefore[0], tdy = tiltedAfter[1] - tiltedBefore[1];
            float tmx = tiltedAfter[paired] - tiltedBefore[paired],
                    tmy = tiltedAfter[paired + 1] - tiltedBefore[paired + 1];
            double expectedMx = Math.cos(2 * tiltedAngle) * tdx + Math.sin(2 * tiltedAngle) * tdy;
            double expectedMy = Math.sin(2 * tiltedAngle) * tdx - Math.cos(2 * tiltedAngle) * tdy;
            if (Math.hypot(tdx, tdy) < .1 || Math.hypot(tmx - expectedMx, tmy - expectedMy) > .2)
                throw new IllegalStateException("Tilted vertex mirror mismatch angle=" + tiltedAngle + " source=" + tdx
                        + "," + tdy + " counterpart=" + tmx + "," + tmy + " expected=" + expectedMx + "," + expectedMy);
            logger.info("ARTMESH_NATIVE_TILTED_VERTEX_MIRROR_PASS angle=" + Math.toDegrees(tiltedAngle) + " source="
                    + tdx + "," + tdy + " counterpart=" + tmx + "," + tmy);
            context.services()
                    .require(dev.turboism.sdk.cubism.mesh.ArtMeshMirrorService.class)
                    .resetAxis();
            sleep(500);
            for (Object selectedMesh : java.util.List.of(meshes.get(1), meshes.get(0))) {
                Object previousAxis = axisField.get(state);
                SwingUtilities.invokeAndWait(() -> {
                    try {
                        Object source = ProbeReflect.publicMethod(selectedMesh.getClass(), "getSource")
                                .invoke(selectedMesh);
                        ProbeReflect.publicMethod(handles.selector().getClass(), "clearSelection")
                                .invoke(handles.selector());
                        ProbeReflect.publicMethod(
                                        handles.selector().getClass(),
                                        "addSelected",
                                        ProbeReflect.loadClass(
                                                "com.live2d.cubism.doc.model.ACParameterControllableSource",
                                                true,
                                                handles.hostClassLoader()),
                                        int.class)
                                .invoke(handles.selector(), source, -1);
                        ProbeReflect.publicMethod(handles.viewContext().getClass(), "repaintCanvas")
                                .invoke(handles.viewContext());
                    } catch (ReflectiveOperationException failure) {
                        throw new IllegalStateException(failure);
                    }
                });
                sleep(700);
                Object selectedAxis = axisField.get(state);
                if (selectedAxis == previousAxis)
                    throw new IllegalStateException("Selection change retained the previous mesh axis");
                Object selectedPivot = ProbeReflect.invoke(pivotMethod, selectedAxis);
                Object selectedForm = ProbeReflect.publicMethod(selectedMesh.getClass(), "getCalculatedForm")
                        .invoke(selectedMesh);
                float[] points = (float[]) ProbeReflect.publicMethod(selectedForm.getClass(), "getPositions")
                        .invoke(selectedForm);
                float minX = Float.POSITIVE_INFINITY, minY = Float.POSITIVE_INFINITY;
                float maxX = Float.NEGATIVE_INFINITY, maxY = Float.NEGATIVE_INFINITY;
                for (int j = 0; j < points.length; j += 2) {
                    minX = Math.min(minX, points[j]);
                    maxX = Math.max(maxX, points[j]);
                    minY = Math.min(minY, points[j + 1]);
                    maxY = Math.max(maxY, points[j + 1]);
                }
                float px = ((Number) ProbeReflect.invoke(xMethod, selectedPivot)).floatValue();
                float py = ((Number) ProbeReflect.invoke(yMethod, selectedPivot)).floatValue();
                if (Math.hypot(px - (minX + maxX) / 2, py - (minY + maxY) / 2) > .1)
                    throw new IllegalStateException("Selected mesh axis not centered: pivot=" + px + "," + py);
                logger.info("ARTMESH_NATIVE_SELECTION_CENTER_PASS pivot=" + px + "," + py);
            }
            verifyArtMeshLockAndResetWithScreenshots(
                    report,
                    handles,
                    bridge,
                    state,
                    axisField,
                    pivotMethod,
                    angleMethod,
                    xMethod,
                    yMethod,
                    vector,
                    origin);
        } catch (Exception failure) {
            throw new IllegalStateException("Native ArtMesh gesture validation failed: " + failure, failure);
        }
    }

    private void verifyArtMeshLockAndResetWithScreenshots(
            final Report report,
            final WeightHostHandles handles,
            final Class<?> bridge,
            final Object state,
            final java.lang.reflect.Field axisField,
            final java.lang.reflect.Method pivotMethod,
            final java.lang.reflect.Method angleMethod,
            final java.lang.reflect.Method xMethod,
            final java.lang.reflect.Method yMethod,
            final Class<?> vector,
            final java.awt.Point origin)
            throws Exception {
        context.services()
                .require(dev.turboism.sdk.cubism.mesh.ArtMeshMirrorService.class)
                .resetAxis();
        sleep(ARTMESH_UI_SETTLE_MILLIS);
        Object axis = axisField.get(state);
        Object initialPivot = ProbeReflect.invoke(pivotMethod, axis);
        float initialPivotX = ((Number) ProbeReflect.invoke(xMethod, initialPivot)).floatValue();
        float initialPivotY = ((Number) ProbeReflect.invoke(yMethod, initialPivot)).floatValue();
        double initialAngle = ((Number) ProbeReflect.invoke(angleMethod, axis)).doubleValue();

        captureScreen(report, "artmesh-axis-locked.png", "artmesh.screenshotLocked");

        float[] centerAndDir = projectAxisCenterAndDirection(
                handles, bridge, axis, initialPivotX, initialPivotY, xMethod, yMethod, vector);
        int lockScreenX = origin.x + Math.round(centerAndDir[0] - centerAndDir[2] * ARTMESH_LOCK_OFFSET_PX);
        int lockScreenY = origin.y + Math.round(centerAndDir[1] - centerAndDir[3] * ARTMESH_LOCK_OFFSET_PX);

        // The axis opens locked: a canvas drag on its centre must not move it.
        dispatchGesture(
                handles.viewport(),
                origin,
                origin.x + Math.round(centerAndDir[0]),
                origin.y + Math.round(centerAndDir[1]),
                ARTMESH_LOCK_DRAG_TEST_DX,
                ARTMESH_LOCK_DRAG_TEST_DY);
        sleep(ARTMESH_UI_SETTLE_MILLIS);
        Object lockedPivot = ProbeReflect.invoke(pivotMethod, axisField.get(state));
        float lockedPivotX = ((Number) ProbeReflect.invoke(xMethod, lockedPivot)).floatValue();
        float lockedPivotY = ((Number) ProbeReflect.invoke(yMethod, lockedPivot)).floatValue();
        if (Math.hypot(lockedPivotX - initialPivotX, lockedPivotY - initialPivotY) >= ARTMESH_AXIS_TOLERANCE) {
            throw new IllegalStateException("Axis did not open locked: " + lockedPivotX + "," + lockedPivotY);
        }

        // Clicking the lock badge unlocks it, and the same centre drag now translates the axis.
        dispatchGesture(handles.viewport(), origin, lockScreenX, lockScreenY, 0, 0);
        sleep(ARTMESH_UI_SETTLE_MILLIS);
        captureScreen(report, "artmesh-axis-unlocked.png", "artmesh.screenshotUnlocked");

        dispatchGesture(
                handles.viewport(),
                origin,
                origin.x + Math.round(centerAndDir[0]),
                origin.y + Math.round(centerAndDir[1]),
                ARTMESH_RESET_DRAG_TEST_DX,
                ARTMESH_RESET_DRAG_TEST_DY);
        sleep(ARTMESH_UI_SETTLE_MILLIS);

        Object movedAxis = axisField.get(state);
        Object movedPivot = ProbeReflect.invoke(pivotMethod, movedAxis);
        float movedPivotX = ((Number) ProbeReflect.invoke(xMethod, movedPivot)).floatValue();
        float movedPivotY = ((Number) ProbeReflect.invoke(yMethod, movedPivot)).floatValue();
        if (Math.hypot(movedPivotX - initialPivotX, movedPivotY - initialPivotY) < ARTMESH_AXIS_TOLERANCE) {
            throw new IllegalStateException("Unlocked axis did not translate after unlocking");
        }

        float[] movedCenterAndDir = projectAxisCenterAndDirection(
                handles, bridge, movedAxis, movedPivotX, movedPivotY, xMethod, yMethod, vector);
        int resetScreenX = origin.x + Math.round(movedCenterAndDir[0] - movedCenterAndDir[2] * ARTMESH_RESET_OFFSET_PX);
        int resetScreenY = origin.y + Math.round(movedCenterAndDir[1] - movedCenterAndDir[3] * ARTMESH_RESET_OFFSET_PX);
        dispatchGesture(handles.viewport(), origin, resetScreenX, resetScreenY, 0, 0);
        sleep(ARTMESH_UI_SETTLE_MILLIS);

        Object resetAxis = axisField.get(state);
        Object resetPivot = ProbeReflect.invoke(pivotMethod, resetAxis);
        float resetPivotX = ((Number) ProbeReflect.invoke(xMethod, resetPivot)).floatValue();
        float resetPivotY = ((Number) ProbeReflect.invoke(yMethod, resetPivot)).floatValue();
        double resetAngle = ((Number) ProbeReflect.invoke(angleMethod, resetAxis)).doubleValue();
        if (Math.hypot(resetPivotX - initialPivotX, resetPivotY - initialPivotY) >= ARTMESH_AXIS_TOLERANCE
                || Math.abs(resetAngle - initialAngle) >= ARTMESH_ANGLE_TOLERANCE) {
            throw new IllegalStateException("Reset button did not restore axis: pivot=" + resetPivotX + ","
                    + resetPivotY + " angle=" + resetAngle);
        }

        // Reset returns the axis to its locked default, so the next centre drag must not move it.
        float[] resetCenterAndDir = projectAxisCenterAndDirection(
                handles, bridge, resetAxis, resetPivotX, resetPivotY, xMethod, yMethod, vector);
        dispatchGesture(
                handles.viewport(),
                origin,
                origin.x + Math.round(resetCenterAndDir[0]),
                origin.y + Math.round(resetCenterAndDir[1]),
                ARTMESH_LOCK_DRAG_TEST_DX,
                ARTMESH_LOCK_DRAG_TEST_DY);
        sleep(ARTMESH_UI_SETTLE_MILLIS);
        Object afterResetPivot = ProbeReflect.invoke(pivotMethod, axisField.get(state));
        float afterResetPivotX = ((Number) ProbeReflect.invoke(xMethod, afterResetPivot)).floatValue();
        float afterResetPivotY = ((Number) ProbeReflect.invoke(yMethod, afterResetPivot)).floatValue();
        if (Math.hypot(afterResetPivotX - resetPivotX, afterResetPivotY - resetPivotY) >= ARTMESH_AXIS_TOLERANCE) {
            throw new IllegalStateException(
                    "Reset did not restore the locked default: " + afterResetPivotX + "," + afterResetPivotY);
        }
        logger.info("ARTMESH_NATIVE_LOCK_AND_RESET_PASS");
    }

    private static float[] projectAxisCenterAndDirection(
            final WeightHostHandles handles,
            final Class<?> bridge,
            final Object axis,
            final float pivotX,
            final float pivotY,
            final java.lang.reflect.Method xMethod,
            final java.lang.reflect.Method yMethod,
            final Class<?> vector)
            throws Exception {
        Object screenCenter = ProbeReflect.publicMethod(
                        handles.cameraManager().getClass(), "documentToComponent", vector)
                .invoke(
                        handles.cameraManager(),
                        ProbeReflect.publicConstructor(vector, float.class, float.class)
                                .newInstance(pivotX, pivotY));
        float cx = ((Number) ProbeReflect.publicMethod(vector, "getX").invoke(screenCenter)).floatValue();
        float cy = ((Number) ProbeReflect.publicMethod(vector, "getY").invoke(screenCenter)).floatValue();
        var rotationHandleMethod =
                ProbeReflect.declaredMethod(bridge, "rotationHandle", Object.class, Object.class, axis.getClass());
        rotationHandleMethod.setAccessible(true);
        Object handle = rotationHandleMethod.invoke(null, handles.cameraManager(), handles.viewContext(), axis);
        float hx = ((Number) ProbeReflect.invoke(xMethod, handle)).floatValue();
        float hy = ((Number) ProbeReflect.invoke(yMethod, handle)).floatValue();
        double arm = Math.hypot(hx - cx, hy - cy);
        if (!(arm > 0.0)) {
            throw new IllegalStateException("Degenerate axis screen arm");
        }
        return new float[] {cx, cy, (float) ((hx - cx) / arm), (float) ((hy - cy) / arm)};
    }

    private static int countArtMeshAxisLines(Object entity) throws ReflectiveOperationException {
        int count = 0;
        if (!Boolean.TRUE.equals(
                ProbeReflect.publicMethod(entity.getClass(), "getEnabled").invoke(entity))) return 0;
        Object renderer =
                ProbeReflect.publicMethod(entity.getClass(), "getRenderer").invoke(entity);
        if (renderer != null && renderer.getClass().getName().equals("com.live2d.graphics3d.component.GLineRenderer")) {
            int order = ((Number) ProbeReflect.publicMethod(renderer.getClass(), "getOrderInLayer")
                            .invoke(renderer))
                    .intValue();
            if (order == 90 || order == 91) count++;
        }
        for (Object child : (Iterable<?>)
                ProbeReflect.publicMethod(entity.getClass(), "getChildren").invoke(entity))
            count += countArtMeshAxisLines(child);
        return count;
    }

    private void prepareArtMeshObservation(final Report report) {
        sleep(2000); // Let the production plugin finish registering its participation.
        final var warps = context.cubism().model().active().warpDeformers().all();
        final var handles = resolveWeightHostHandles(selectTarget(warps), report);
        if (handles == null) throw new IllegalStateException("ArtMesh observation host unavailable");
        try {
            SwingUtilities.invokeAndWait(() -> {
                try {
                    final var meshes = (java.util.List<?>)
                            ProbeReflect.publicMethod(handles.model().getClass(), "getAllArtMeshes")
                                    .invoke(handles.model());
                    if (meshes.isEmpty()) throw new IllegalStateException("Fixture contains no ArtMesh");
                    final Object source = ProbeReflect.publicMethod(
                                    meshes.get(0).getClass(), "getSource")
                            .invoke(meshes.get(0));
                    ProbeReflect.publicMethod(handles.selector().getClass(), "clearSelection")
                            .invoke(handles.selector());
                    ProbeReflect.publicMethod(
                                    handles.selector().getClass(),
                                    "addSelected",
                                    ProbeReflect.loadClass(
                                            "com.live2d.cubism.doc.model.ACParameterControllableSource",
                                            true,
                                            handles.hostClassLoader()),
                                    int.class)
                            .invoke(handles.selector(), source, -1);
                    context.services()
                            .require(dev.turboism.sdk.cubism.mesh.ArtMeshMirrorService.class)
                            .setEnabled(true);
                    context.services()
                            .require(dev.turboism.sdk.ui.viewcontext.ViewContextMenuRegistry.class)
                            .updateButtonState("artmesh-mirror.toggle", 1);
                    ProbeReflect.publicMethod(handles.viewContext().getClass(), "repaintCanvas")
                            .invoke(handles.viewContext());
                    logger.info("ARTMESH_OBSERVE_SELECTED source=" + source);
                } catch (ReflectiveOperationException failure) {
                    throw new IllegalStateException(failure);
                }
            });
        } catch (Exception failure) {
            throw new IllegalStateException("ArtMesh observation setup failed", failure);
        }
    }

    /** Observes native editing; optional ArtMesh setup/gestures run only in the task fixture copy. */
    private void recordObserveWindow(final Report report, final List<String> failures) {
        final long seconds = parseLong(System.getProperty(OBSERVE_SECONDS_PROPERTY, ""), DEFAULT_OBSERVE_SECONDS);
        report.put("observe.windowSeconds", Long.toString(seconds));
        report.put("observe.instruction", "select mirror mode with the canvas strip button, then drag control points");
        logger.info("WARP_ALT_OBSERVE_WINDOW seconds=" + seconds);
        if (Boolean.getBoolean("turboism.validation.warpAlt.artMeshObserve")) {
            prepareArtMeshObservation(report);
            sleep(1500);
        }
        if (Boolean.getBoolean("turboism.validation.warpAlt.artMeshDrive")) {
            driveArtMeshObservation(report);
        }
        captureScreen(report, "warp-alt-observe-start.png", "observe.screenshotStart");
        final long deadline = System.currentTimeMillis() + seconds * 1_000L;
        int reported = 0;
        while (System.currentTimeMillis() < deadline && !stopped) {
            final int changed = hookChangedCount.get();
            if (changed != reported) {
                reported = changed;
                logger.info("WARP_ALT_OBSERVE_PROGRESS changedEvents=" + changed);
            }
            sleep(OBSERVE_POLL_MILLIS);
        }
        report.put("observe.beforeEvents", Integer.toString(hookBeforeCount.get()));
        report.put("observe.changedEvents", Integer.toString(hookChangedCount.get()));
        report.put("observe.afterEvents", Integer.toString(hookAfterCount.get()));
        logger.info("WARP_ALT_OBSERVE_DONE changedEvents=" + hookChangedCount.get());
        auditObserveSymmetry(report);
        // The native drag-tick bridge commits mirrored points inside the gesture and
        // never routes through DeformerHooks, so grid motion observed by the audit is
        // equally valid evidence. Only a fully silent window fails.
        final boolean auditMoved = Integer.parseInt(report.getOrDefault("observe.audit.movedPoints", "0")) > 0;
        if (hookChangedCount.get() == 0 && !auditMoved) {
            failures.add("observe window elapsed without any Warp grid change evidence");
        }
        captureScreen(report, "warp-alt-observe-end.png", "observe.screenshotEnd");
    }

    /**
     * Records one full-screen screenshot into the task state directory. Observe-mode
     * evidence: shows what the operator actually saw, independent of whether any
     * gesture landed on a warp control point.
     */
    private void captureScreen(final Report report, final String fileName, final String reportKey) {
        try {
            if (GraphicsEnvironment.isHeadless()) {
                report.put(reportKey, "skipped:headless");
                return;
            }
            final Robot robot = new Robot();
            final Rectangle screen = new Rectangle(Toolkit.getDefaultToolkit().getScreenSize());
            capture(robot, screen, fileName, report, reportKey);
        } catch (java.awt.AWTException | RuntimeException | Error failure) {
            report.put(reportKey, "failed:" + failure.getClass().getSimpleName());
            logger.warn("WARP_ALT_CAPTURE_FAILED " + fileName + " "
                    + failure.getClass().getSimpleName());
        }
    }

    /**
     * Post-window symmetry audit: diffs the baseline grids against the committed
     * state and reports whether the observed motion is consistent with either
     * mirror axis. Informational only — the operator may mix plain, Alt and
     * Alt+Shift gestures, undo, or drag other objects; the hook counters remain
     * the pass criterion.
     */
    private void auditObserveSymmetry(final Report report) {
        int movedTotal = 0;
        int verticalConsistent = 0;
        int verticalInconsistent = 0;
        int horizontalConsistent = 0;
        int horizontalInconsistent = 0;
        try {
            final List<WarpDeformer> warps =
                    context.cubism().model().active().warpDeformers().all();
            for (final WarpDeformer deformer : warps) {
                final WarpGrid baseline = baselineGrids.get(safeId(deformer));
                if (baseline == null) {
                    continue;
                }
                final WarpGrid current = deformer.grid();
                if (current.rows() != baseline.rows()
                        || current.columns() != baseline.columns()
                        || current.controlPoints().size()
                                != baseline.controlPoints().size()) {
                    continue;
                }
                final int width = current.columns() + 1;
                final int height = current.rows() + 1;
                for (int index = 0; index < current.controlPoints().size(); index++) {
                    final float dx = current.controlPoints().get(index).x()
                            - baseline.controlPoints().get(index).x();
                    final float dy = current.controlPoints().get(index).y()
                            - baseline.controlPoints().get(index).y();
                    if (Math.abs(dx) <= MOVE_EPSILON && Math.abs(dy) <= MOVE_EPSILON) {
                        continue;
                    }
                    movedTotal++;
                    final int row = index / width;
                    final int column = index % width;
                    final int verticalPartner = row * width + (width - 1 - column);
                    if (verticalPartner != index) {
                        final int[] verdict = classifyPartner(baseline, current, verticalPartner, -dx, dy);
                        verticalConsistent += verdict[0];
                        verticalInconsistent += verdict[1];
                    }
                    final int horizontalPartner = (height - 1 - row) * width + column;
                    if (horizontalPartner != index) {
                        final int[] verdict = classifyPartner(baseline, current, horizontalPartner, dx, -dy);
                        horizontalConsistent += verdict[0];
                        horizontalInconsistent += verdict[1];
                    }
                }
            }
        } catch (RuntimeException | Error failure) {
            report.put("observe.audit.error", failure.getClass().getSimpleName());
            logger.warn("WARP_ALT_AUDIT_FAILED " + failure.getClass().getSimpleName());
            return;
        }
        report.put("observe.audit.movedPoints", Integer.toString(movedTotal));
        report.put("observe.audit.verticalConsistent", Integer.toString(verticalConsistent));
        report.put("observe.audit.verticalInconsistent", Integer.toString(verticalInconsistent));
        report.put("observe.audit.horizontalConsistent", Integer.toString(horizontalConsistent));
        report.put("observe.audit.horizontalInconsistent", Integer.toString(horizontalInconsistent));
        logger.info("WARP_ALT_AUDIT movedPoints=" + movedTotal
                + " vertical=" + verticalConsistent + "/" + (verticalConsistent + verticalInconsistent)
                + " horizontal=" + horizontalConsistent + "/" + (horizontalConsistent + horizontalInconsistent));
    }

    /** Classifies one partner as mirror-consistent or not, given the expected delta. */
    private static int[] classifyPartner(
            final WarpGrid baseline,
            final WarpGrid current,
            final int partner,
            final float expectedDx,
            final float expectedDy) {
        final float partnerDx = current.controlPoints().get(partner).x()
                - baseline.controlPoints().get(partner).x();
        final float partnerDy = current.controlPoints().get(partner).y()
                - baseline.controlPoints().get(partner).y();
        final boolean partnerMoved = Math.abs(partnerDx) > MOVE_EPSILON || Math.abs(partnerDy) > MOVE_EPSILON;
        if (!partnerMoved) {
            return new int[] {0, 1};
        }
        final boolean consistent =
                Math.abs(partnerDx - expectedDx) <= MOVE_EPSILON && Math.abs(partnerDy - expectedDy) <= MOVE_EPSILON;
        return consistent ? new int[] {1, 0} : new int[] {0, 1};
    }

    /** Parses a non-negative long property, falling back to the default when absent. */
    private static long parseLong(final String value, final long fallback) {
        if (value == null || value.isBlank()) {
            return fallback;
        }
        try {
            return Math.max(0L, Long.parseLong(value.strip()));
        } catch (NumberFormatException notANumber) {
            return fallback;
        }
    }

    /**
     * Row-major diff of one grid change: which control points moved and by how much.
     * Capped at {@link #DIFF_LIMIT} entries; the full grids are already fingerprinted
     * on the same log line.
     */
    private static String diffSummary(final WarpGrid oldGrid, final WarpGrid newGrid) {
        if (oldGrid == null
                || newGrid == null
                || oldGrid.rows() != newGrid.rows()
                || oldGrid.columns() != newGrid.columns()
                || oldGrid.controlPoints().size() != newGrid.controlPoints().size()) {
            return "shape-change";
        }
        final List<Point2> from = oldGrid.controlPoints();
        final List<Point2> to = newGrid.controlPoints();
        final int width = newGrid.columns() + 1;
        final StringBuilder text = new StringBuilder("moved=");
        int count = 0;
        for (int index = 0; index < to.size(); index++) {
            final float dx = to.get(index).x() - from.get(index).x();
            final float dy = to.get(index).y() - from.get(index).y();
            if (Math.abs(dx) <= MOVE_EPSILON && Math.abs(dy) <= MOVE_EPSILON) {
                continue;
            }
            count++;
            if (count <= DIFF_LIMIT) {
                text.append(index)
                        .append("(r")
                        .append(index / width)
                        .append(",c")
                        .append(index % width)
                        .append(':')
                        .append(round(dx))
                        .append(',')
                        .append(round(dy))
                        .append(')');
            }
        }
        if (count == 0) {
            return "none";
        }
        if (count > DIFF_LIMIT) {
            text.append("...total=").append(count);
        }
        return text.toString();
    }

    /**
     * Opt-in real gesture. The screen point is supplied by the task because no public SDK
     * projection from canvas coordinates to screen pixels exists; the probe records the
     * point, both screenshots and the resulting grid so the observation can be reviewed
     * rather than trusted.
     */
    private void recordDrive(final WarpDeformer target, final Report report, final List<String> failures) {
        final int[] point = parsePair(System.getProperty(SCREEN_PROPERTY, "").strip());
        if (point == null) {
            report.put("drive.performed", "false");
            report.put("drive.reason", "missing-or-invalid-" + SCREEN_PROPERTY);
            logger.warn("WARP_ALT_DRIVE_SKIPPED reason=no-screen-point");
            return;
        }
        final int[] drag = parsePair(System.getProperty(DRAG_PROPERTY, "").strip());
        final int dragDx = drag == null ? DEFAULT_DRAG_DX : drag[0];
        final int dragDy = drag == null ? DEFAULT_DRAG_DY : drag[1];
        report.put("drive.screen", point[0] + "," + point[1]);
        report.put("drive.drag", dragDx + "," + dragDy);

        if (GraphicsEnvironment.isHeadless()) {
            report.put("drive.performed", "false");
            failures.add("drive mode requested but the JVM is headless");
            return;
        }
        if (target == null) {
            report.put("drive.performed", "false");
            return;
        }

        final WarpGrid before;
        try {
            before = target.grid();
        } catch (RuntimeException | Error failure) {
            failures.add(
                    "drive baseline grid read failed: " + failure.getClass().getSimpleName());
            return;
        }

        final Robot robot;
        try {
            robot = new Robot();
        } catch (Exception | Error failure) {
            report.put("drive.performed", "false");
            failures.add("Robot unavailable: " + failure.getClass().getSimpleName());
            return;
        }

        final Rectangle screen = new Rectangle(Toolkit.getDefaultToolkit().getScreenSize());
        capture(robot, screen, "warp-alt-drive-before.png", report, "drive.screenshotBefore");
        final int hookBefore = hookChangedCount.get();

        final boolean focused = focusMainWindow();
        report.put("drive.mainWindowFocused", Boolean.toString(focused));
        try {
            robot.mouseMove(point[0], point[1]);
            robot.delay((int) GESTURE_STEP_MILLIS);
            robot.keyPress(KeyEvent.VK_ALT);
            robot.delay((int) GESTURE_STEP_MILLIS);
            robot.mousePress(InputEvent.BUTTON1_DOWN_MASK);
            robot.delay((int) GESTURE_STEP_MILLIS);
            for (int step = 1; step <= 4; step++) {
                robot.mouseMove(point[0] + (dragDx * step) / 4, point[1] + (dragDy * step) / 4);
                robot.delay((int) GESTURE_STEP_MILLIS);
            }
            robot.mouseRelease(InputEvent.BUTTON1_DOWN_MASK);
            robot.delay((int) GESTURE_STEP_MILLIS);
            robot.keyRelease(KeyEvent.VK_ALT);
            robot.delay((int) GESTURE_STEP_MILLIS);
            report.put("drive.performed", "true");
        } catch (RuntimeException | Error failure) {
            report.put("drive.performed", "false");
            failures.add("gesture failed: " + failure.getClass().getName());
            return;
        } finally {
            capture(robot, screen, "warp-alt-drive-after.png", report, "drive.screenshotAfter");
        }

        sleep(SETTLE_MILLIS);
        final WarpGrid after;
        try {
            after = target.grid();
        } catch (RuntimeException | Error failure) {
            failures.add("drive result grid read failed: " + failure.getClass().getSimpleName());
            return;
        }
        report.put("drive.gridBefore", fingerprint(before));
        report.put("drive.gridAfter", fingerprint(after));
        report.put("drive.hookChangedBefore", Integer.toString(hookBefore));
        report.put("drive.hookChangedAfter", Integer.toString(hookChangedCount.get()));
        report.put("drive.hookFired", Boolean.toString(hookChangedCount.get() > hookBefore));

        final Symmetry symmetry = analyseMirror(before, after);
        report.put("drive.movedPoints", Integer.toString(symmetry.moved()));
        report.put("drive.mirrorPairsMoved", Integer.toString(symmetry.pairsMoved()));
        report.put("drive.mirrorPairsDeltaMirrored", Integer.toString(symmetry.pairsMirrored()));
        report.put("drive.selfMirroredMoved", Integer.toString(symmetry.selfMirrored()));
        report.put("drive.axisX", Float.toString(symmetry.axisX()));
        report.put("drive.axisY", Float.toString(symmetry.axisY()));
        report.put(
                "drive.verdict",
                symmetry.moved() == 0
                        ? "unchanged"
                        : (symmetry.pairsMirrored() == symmetry.pairsMoved() && symmetry.moved() > 0
                                ? "mirrored"
                                : "asymmetric"));
        logger.info("WARP_ALT_DRIVE_RESULT performed=true"
                + " moved=" + symmetry.moved()
                + " pairsMoved=" + symmetry.pairsMoved()
                + " pairsMirrored=" + symmetry.pairsMirrored()
                + " hookFired=" + (hookChangedCount.get() > hookBefore)
                + " verdict=" + report.get("drive.verdict"));
    }

    /**
     * Deterministic interactive-drag regression. Unlike {@link #recordDrive}, which
     * needs a hand-calibrated screen point and whatever tool/selection the host
     * happens to hold, this mode resolves the host object graph itself: it selects
     * the target deformer, activates the Arrow tool through {@code
     * CECompletePack.setToolGroup} (the toolbar's own entry point), projects one
     * control point to screen coordinates, then performs a real Robot Alt-drag.
     * The plugin's native Alt-drag mirror must move the source point and its
     * mirror-axis counterpart symmetrically — same assertion surface as
     * {@link #recordDrive}.
     */
    private void recordDriveGesture(
            final WarpDeformer target, final Report report, final List<String> failures, final boolean deformBrush) {
        final int axis = (int) parseLong(System.getProperty(AXIS_PROPERTY, ""), 1);
        report.put("drive.axis", Integer.toString(axis));
        final WarpAltMirrorParticipation participation;
        try {
            participation = context.services().require(WarpAltMirrorParticipation.class);
        } catch (RuntimeException | Error failure) {
            failures.add("warpAltMirrorParticipation unavailable: "
                    + failure.getClass().getSimpleName());
            return;
        }
        final int[] screen = parsePair(System.getProperty(SCREEN_PROPERTY, "").strip());
        final int[] drag = parsePair(System.getProperty(DRAG_PROPERTY, "").strip());
        final int dragDx = drag == null ? DEFAULT_DRAG_DX : drag[0];
        final int dragDy = drag == null ? DEFAULT_DRAG_DY : drag[1];
        report.put("drive.drag", dragDx + "," + dragDy);
        if (GraphicsEnvironment.isHeadless()) {
            report.put("drive.performed", "false");
            failures.add("driveGesture requested but the JVM is headless");
            return;
        }
        if (target == null) {
            report.put("drive.performed", "false");
            failures.add("driveGesture has no readable Warp target");
            return;
        }
        final Robot robot;
        try {
            robot = new Robot();
        } catch (Exception | Error failure) {
            report.put("drive.performed", "false");
            failures.add("Robot unavailable: " + failure.getClass().getSimpleName());
            return;
        }
        final WarpGrid before;
        try {
            before = target.grid();
        } catch (RuntimeException | Error failure) {
            failures.add("driveGesture baseline grid read failed: "
                    + failure.getClass().getSimpleName());
            return;
        }
        final Rectangle bounds = new Rectangle(Toolkit.getDefaultToolkit().getScreenSize());
        capture(robot, bounds, "warp-alt-drive-before.png", report, "drive.screenshotBefore");
        final int hookBefore = hookChangedCount.get();
        final int[] start;
        try {
            focusMainWindow();
            final WeightHostHandles handles = resolveWeightHostHandles(target, report);
            if (handles == null) {
                report.put("drive.performed", "false");
                failures.add("driveGesture could not resolve the host editor handles");
                return;
            }
            selectWeightTarget(handles, report);
            activateToolGroup(
                    handles,
                    report,
                    deformBrush ? "drive.brushTool" : "drive.arrowTool",
                    deformBrush ? DEFORM_BRUSH_GROUP : ARROW_GROUP);
            final int[] computed = computeStrokePoint(handles, target, report);
            start = screen != null ? screen : computed;
            if (start == null) {
                report.put("drive.performed", "false");
                failures.add("driveGesture could not project a screen point on the target grid");
                return;
            }
            report.put("drive.screen", start[0] + "," + start[1]);

            // The interactive mirror is armed-axis driven, not Alt-held: the
            // editor consumes Alt+drag before control-point drags start, so the
            // plugin arms an axis (strip button) and a plain drag
            // mirrors. The probe arms through the same participation service.
            participation.setArmedAxis(axis);
            try {
                robot.mouseMove(start[0], start[1]);
                robot.delay((int) GESTURE_STEP_MILLIS);
                robot.mousePress(InputEvent.BUTTON1_DOWN_MASK);
                try {
                    robot.delay((int) GESTURE_STEP_MILLIS);
                    for (int step = 1; step <= DRIVE_STEPS; step++) {
                        robot.mouseMove(
                                start[0] + (dragDx * step) / DRIVE_STEPS, start[1] + (dragDy * step) / DRIVE_STEPS);
                        robot.delay((int) GESTURE_STEP_MILLIS);
                    }
                    if (deformBrush) {
                        robot.waitForIdle();
                        final boolean mirrored = allMovedPairsReflect(analyseMirror(before, target.grid(), axis));
                        report.put("drive.brushMirroredBeforeRelease", Boolean.toString(mirrored));
                        if (!mirrored) {
                            failures.add("deform brush did not mirror grid movement before mouse release");
                        }
                    }
                } finally {
                    robot.mouseRelease(InputEvent.BUTTON1_DOWN_MASK);
                }
                robot.delay((int) GESTURE_STEP_MILLIS);
            } finally {
                participation.setArmedAxis(0);
            }
            report.put("drive.performed", "true");
        } catch (RuntimeException | Error failure) {
            report.put("drive.performed", "false");
            failures.add("driveGesture failed: " + failure.getClass().getName());
            return;
        } finally {
            capture(robot, bounds, "warp-alt-drive-after.png", report, "drive.screenshotAfter");
        }

        sleep(SETTLE_MILLIS);
        final WarpGrid after;
        try {
            after = target.grid();
        } catch (RuntimeException | Error failure) {
            failures.add("driveGesture result grid read failed: "
                    + failure.getClass().getSimpleName());
            return;
        }
        report.put("drive.gridBefore", fingerprint(before));
        report.put("drive.gridAfter", fingerprint(after));
        report.put("drive.hookChangedBefore", Integer.toString(hookBefore));
        report.put("drive.hookChangedAfter", Integer.toString(hookChangedCount.get()));
        report.put("drive.hookFired", Boolean.toString(hookChangedCount.get() > hookBefore));

        final Symmetry symmetry = analyseMirror(before, after, axis);
        report.put("drive.movedPoints", Integer.toString(symmetry.moved()));
        report.put("drive.mirrorPairsMoved", Integer.toString(symmetry.pairsMoved()));
        report.put("drive.mirrorPairsDeltaMirrored", Integer.toString(symmetry.pairsMirrored()));
        report.put("drive.selfMirroredMoved", Integer.toString(symmetry.selfMirrored()));
        report.put("drive.axisX", Float.toString(symmetry.axisX()));
        report.put("drive.axisY", Float.toString(symmetry.axisY()));
        final String verdict = symmetry.moved() == 0
                ? "unchanged"
                : (symmetry.pairsMirrored() == symmetry.pairsMoved() && symmetry.pairsMoved() > 0
                        ? "mirrored"
                        : "asymmetric");
        report.put("drive.verdict", verdict);
        logger.info("WARP_ALT_DRIVE_RESULT performed=true"
                + " moved=" + symmetry.moved()
                + " pairsMoved=" + symmetry.pairsMoved()
                + " pairsMirrored=" + symmetry.pairsMirrored()
                + " hookFired=" + (hookChangedCount.get() > hookBefore)
                + " verdict=" + verdict);
        if (!"mirrored".equals(verdict) || deformBrush && !allMovedPairsReflect(symmetry)) {
            failures.add("driveGesture verdict=" + verdict);
        } else if (deformBrush) {
            recordUndoRedo(target, before, after, report, failures);
            if (!"true".equals(report.getOrDefault("history.undoRestored", "false"))
                    || !"true".equals(report.getOrDefault("history.redoReapplied", "false"))) {
                failures.add("deform brush requires native Undo and Redo evidence");
            }
        }
    }

    private static boolean allMovedPairsReflect(final Symmetry symmetry) {
        return symmetry.pairsMirrored() > 0 && symmetry.pairsMirrored() + symmetry.selfMirrored() == symmetry.moved();
    }

    /**
     * Bezier-handle mirror regression. The target's live bezier controller cache
     * exposes the {@code CBezierGrid}; {@code getAllPointRef(identity-space,true)}
     * enumerates every anchor/handle ref with its local position. One CONTROL_*
     * (or ANCHOR) ref off the armed axis is projected to the screen and dragged
     * with a real Robot stroke. The before/after per-(col,row,kind) position
     * snapshots must mirror-pair under the armed axis — including the propagated
     * opposite-handle and neighbor writes, which is what distinguishes this path
     * from the old single-handle mirror.
     */
    private void recordBezierHandle(final WarpDeformer target, final Report report, final List<String> failures) {
        final int axis = (int) parseLong(System.getProperty(AXIS_PROPERTY, ""), 1);
        report.put("bezier.axis", Integer.toString(axis));
        final WarpAltMirrorParticipation participation;
        try {
            participation = context.services().require(WarpAltMirrorParticipation.class);
        } catch (RuntimeException | Error failure) {
            failures.add("warpAltMirrorParticipation unavailable: "
                    + failure.getClass().getSimpleName());
            return;
        }
        final int[] drag = parsePair(System.getProperty(DRAG_PROPERTY, "").strip());
        final int dragDx = drag == null ? DEFAULT_DRAG_DX : drag[0];
        final int dragDy = drag == null ? DEFAULT_DRAG_DY : drag[1];
        if (GraphicsEnvironment.isHeadless()) {
            report.put("bezier.performed", "false");
            failures.add("bezierHandle requested but the JVM is headless");
            return;
        }
        if (target == null) {
            report.put("bezier.performed", "false");
            failures.add("bezierHandle has no readable Warp target");
            return;
        }
        final Robot robot;
        try {
            robot = new Robot();
        } catch (Exception | Error failure) {
            report.put("bezier.performed", "false");
            failures.add("Robot unavailable: " + failure.getClass().getSimpleName());
            return;
        }
        final int hookBefore = hookChangedCount.get();
        long logMark = -1L;
        java.util.Map<String, float[]> before;
        String dragKey;
        int[] start;
        try {
            focusMainWindow();
            final WeightHostHandles handles = resolveWeightHostHandles(target, report);
            if (handles == null) {
                report.put("bezier.performed", "false");
                failures.add("bezierHandle could not resolve the host editor handles");
                return;
            }
            selectWeightTarget(handles, report);
            activateToolGroup(
                    handles,
                    report,
                    "bezier.arrowTool",
                    "com.live2d.cubism.view.palette.tool.toolMode.arrow.ToolGroup_Arrow");
            final Object grid = bezierGrid(handles, report);
            if (grid == null) {
                report.put("bezier.performed", "false");
                failures.add("bezierHandle target warp has no bezier controller cache");
                return;
            }
            before = snapshotBezierRefs(grid, handles, report);
            if (before.isEmpty()) {
                report.put("bezier.performed", "false");
                failures.add("bezierHandle could not enumerate bezier refs");
                return;
            }
            final BezierPick pick = pickBezierHandle(grid, before, axis, handles, target, report);
            if (pick == null) {
                report.put("bezier.performed", "false");
                failures.add("bezierHandle found no projectable off-axis handle ref");
                return;
            }
            dragKey = pick.key;
            start = pick.screen;
            report.put("bezier.dragRef", dragKey);
            report.put("bezier.screen", start[0] + "," + start[1]);
            logMark = runtimeLogMark();

            participation.setArmedAxis(axis);
            setActionRecording(handles, true);
            final java.util.List<String> awtSeen = new java.util.ArrayList<>();
            final java.awt.event.AWTEventListener awtListener = event -> {
                if (awtSeen.size() < 120) {
                    final String name = event instanceof java.awt.event.MouseEvent me
                            ? Integer.toString(me.getID())
                            : event.getClass().getSimpleName() + "/" + event.getID();
                    final String source = event.getSource() == null
                            ? "null"
                            : event.getSource().getClass().getName();
                    awtSeen.add(name + "@" + source.substring(source.lastIndexOf('.') + 1));
                }
            };
            java.awt.Toolkit.getDefaultToolkit()
                    .addAWTEventListener(
                            awtListener,
                            java.awt.AWTEvent.MOUSE_EVENT_MASK
                                    | java.awt.AWTEvent.MOUSE_MOTION_EVENT_MASK
                                    | java.awt.AWTEvent.MOUSE_WHEEL_EVENT_MASK
                                    | java.awt.AWTEvent.WINDOW_EVENT_MASK
                                    | java.awt.AWTEvent.FOCUS_EVENT_MASK
                                    | java.awt.AWTEvent.COMPONENT_EVENT_MASK);
            final java.awt.Component glPanel = findGlPanel();
            report.put("bezier.glPanel", describeComponent(glPanel));
            final java.awt.Point panelOrigin = glPanel == null ? null : glPanel.getLocationOnScreen();
            try {
                if (glPanel != null && panelOrigin != null) {
                    dispatchGesture(glPanel, panelOrigin, start[0], start[1], dragDx, dragDy);
                    awtSeen.add("POLL_END=" + describeDragState(handles));
                } else {
                    robot.mouseMove(start[0], start[1]);
                    robot.delay((int) GESTURE_STEP_MILLIS);
                    robot.mousePress(InputEvent.BUTTON1_DOWN_MASK);
                    robot.delay((int) GESTURE_STEP_MILLIS);
                    for (int step = 1; step <= 4; step++) {
                        robot.mouseMove(start[0] + (dragDx * step) / 4, start[1] + (dragDy * step) / 4);
                        robot.delay((int) GESTURE_STEP_MILLIS);
                        awtSeen.add("POLL" + step + "=" + describeDragState(handles));
                    }
                    robot.mouseRelease(InputEvent.BUTTON1_DOWN_MASK);
                    robot.delay((int) GESTURE_STEP_MILLIS);
                    awtSeen.add("POLL_END=" + describeDragState(handles));
                }
            } finally {
                participation.setArmedAxis(0);
                java.awt.Toolkit.getDefaultToolkit().removeAWTEventListener(awtListener);
            }
            report.put("bezier.awtEvents", String.join(";", awtSeen));
            report.put("bezier.candidates", describeActionCandidates(handles));
            setActionRecording(handles, false);
            report.put("bezier.performed", "true");
        } catch (RuntimeException | Error failure) {
            report.put("bezier.performed", "false");
            failures.add("bezierHandle failed: " + failure.getClass().getName());
            return;
        }

        sleep(SETTLE_MILLIS);
        final java.util.Map<String, float[]> after;
        try {
            final WeightHostHandles handles = resolveWeightHostHandles(target, report);
            final Object grid = handles == null ? null : bezierGrid(handles, report);
            after = grid == null ? java.util.Map.of() : snapshotBezierRefs(grid, handles, report);
        } catch (RuntimeException | Error failure) {
            failures.add(
                    "bezierHandle result read failed: " + failure.getClass().getName());
            return;
        }
        report.put("bezier.hookFired", Boolean.toString(hookChangedCount.get() > hookBefore));
        final String greenDiag = logMark < 0 ? "" : tailRuntimeLog(logMark);
        report.put("bezier.greenDiag", greenDiag.isEmpty() ? "none" : greenDiag);
        report.put("bezier.mirrorApplied", Boolean.toString(greenDiag.contains("MIRROR_GREEN_APPLIED")));

        final java.util.List<String> moved = new java.util.ArrayList<>();
        for (java.util.Map.Entry<String, float[]> entry : before.entrySet()) {
            final float[] now = after.get(entry.getKey());
            if (now == null) continue;
            final float[] was = entry.getValue();
            if (Math.abs(now[0] - was[0]) > MOVE_EPSILON || Math.abs(now[1] - was[1]) > MOVE_EPSILON) {
                moved.add(entry.getKey());
            }
        }
        java.util.Collections.sort(moved);
        report.put("bezier.moved", Integer.toString(moved.size()));
        report.put("bezier.movedKeys", String.join(";", moved));
        // Mirror pairing: for every moved ref its axis-mirrored counterpart key
        // must also have moved. A plain handle write would move only the direct
        // pair; propagation expands both sides symmetrically.
        final int bezierCol = (int) parseLong(report.get("bezier.cols"), -1);
        final int bezierRow = (int) parseLong(report.get("bezier.rows"), -1);
        int pairs = 0;
        int unmatched = 0;
        final java.util.Set<String> movedSet = new java.util.HashSet<>(moved);
        for (final String key : movedSet) {
            final String counterpart = bezierCounterpartKey(key, axis, bezierCol, bezierRow);
            if (counterpart == null || counterpart.equals(key)) {
                continue; // on-axis self-mirror
            }
            if (movedSet.contains(counterpart)) {
                pairs++;
            } else {
                unmatched++;
                failures.add("unpaired moved ref " + key + " (counterpart " + counterpart + " did not move)");
            }
        }
        report.put("bezier.pairsMoved", Integer.toString(pairs / 2));
        report.put("bezier.unpaired", Integer.toString(unmatched));
        if (moved.isEmpty()) {
            failures.add("bezierHandle drag moved no bezier ref (projection or hit-test failed)");
        } else if (unmatched > 0) {
            report.put("bezier.verdict", "asymmetric");
        } else {
            report.put("bezier.verdict", "mirrored");
        }
        logger.info("WARP_ALT_BEZIER_RESULT performed=true"
                + " dragRef=" + dragKey
                + " moved=" + moved.size()
                + " pairs=" + (pairs / 2)
                + " unpaired=" + unmatched
                + " verdict=" + report.get("bezier.verdict"));
    }

    /** (col,row,kind) mirror map for the armed axis, or null when unparseable. */
    private static String bezierCounterpartKey(
            final String key, final int axis, final int bezierCol, final int bezierRow) {
        final String[] parts = key.split(",");
        if (parts.length != 3 || bezierCol < 0 || bezierRow < 0) return null;
        final int col;
        final int row;
        try {
            col = Integer.parseInt(parts[0]);
            row = Integer.parseInt(parts[1]);
        } catch (NumberFormatException ignored) {
            return null;
        }
        final int cpCol = axis == 1 ? col : bezierCol - col;
        final int cpRow = axis == 1 ? bezierRow - row : row;
        final String kind =
                switch (parts[2]) {
                    case "CONTROL_N" -> axis == 1 ? "CONTROL_S" : "CONTROL_N";
                    case "CONTROL_S" -> axis == 1 ? "CONTROL_N" : "CONTROL_S";
                    case "CONTROL_W" -> axis == 1 ? "CONTROL_W" : "CONTROL_E";
                    case "CONTROL_E" -> axis == 1 ? "CONTROL_E" : "CONTROL_W";
                    default -> parts[2];
                };
        return cpCol + "," + cpRow + "," + kind;
    }

    /**
     * Resolves the live {@code CBezierGrid} of the target warp through
     * {@code CWarpDeformer.getBezierControllerCache(i) -> grid accessor}.
     * The cache slot is only ever filled by the WarpDeformer_Draw pass, which
     * reads the source's bezier extension and calls setupBezier itself — so
     * when the warp has no authored extension this installs one on
     * {@code _extensions} and keeps repainting until the draw path
     * materialises the same cache an authored warp would have.
     */
    private Object bezierGrid(final WeightHostHandles handles, final Report report) {
        final AtomicReference<String> state = new AtomicReference<>("skipped");
        Object found = null;
        boolean extensionInstalled = false;
        // The editor-side cache slot is populated by WarpDeformer_Draw: on each
        // draw pass it finds the warp's CWarpDeformerBezierExtension in the
        // source _extensions list and calls setupBezier + setBezierControllerCache
        // itself. A manually-assembled cache is not rendered or hittable, so
        // when the warp has no authored extension we only add the extension to
        // _extensions and let the draw path produce the real cache.
        for (int attempt = 0; attempt < 30 && found == null; attempt++) {
            if (attempt > 0) {
                sleep(400);
            }
            final AtomicReference<Object> round = new AtomicReference<>();
            final AtomicReference<String> roundState = new AtomicReference<>();
            final boolean installExtension = !extensionInstalled && attempt >= 4;
            try {
                SwingUtilities.invokeAndWait(() -> {
                    try {
                        if (installExtension) {
                            installBezierExtension(handles);
                        }
                        handles.viewport().repaint();
                        Object grid = null;
                        for (int i = 0; i < 4 && grid == null; i++) {
                            final Object cache = ProbeReflect.publicMethod(
                                            handles.warpDeformer().getClass(), "getBezierControllerCache", int.class)
                                    .invoke(handles.warpDeformer(), i);
                            if (cache != null) {
                                // 5.2.x exposes the grid as f.a(), 5.3.x as
                                // g.b() — resolve by return type instead.
                                grid = bezierGridOf(cache);
                            }
                        }
                        round.set(grid);
                    } catch (Exception | Error failure) {
                        roundState.set("failed:" + describeFailure(failure));
                    }
                });
            } catch (Exception | Error failure) {
                roundState.set("failed:" + describeFailure(failure));
            }
            if (installExtension) {
                extensionInstalled = true;
            }
            if (roundState.get() != null) {
                state.set(roundState.get());
                report.put("bezier.grid", state.get());
                return null;
            }
            found = round.get();
        }
        if (found != null) {
            state.set(extensionInstalled ? "created" : "ok");
        } else {
            state.set("absent");
        }
        report.put("bezier.grid", state.get());
        return found;
    }

    /**
     * Adds a {@code CWarpDeformerBezierExtension} to the warp source's
     * {@code _extensions} list (idempotent) so the next draw pass materializes
     * the real bezier controller cache through {@code setupBezier}.
     */
    private void installBezierExtension(final WeightHostHandles handles) throws Exception {
        final Object warp = handles.warpDeformer();
        final Object source =
                ProbeReflect.publicMethod(warp.getClass(), "getSource").invoke(warp);
        final java.lang.reflect.Field extensionsField = ProbeReflect.declaredField(source.getClass(), "_extensions");
        extensionsField.setAccessible(true);
        @SuppressWarnings("unchecked")
        final java.util.List<Object> extensions = (java.util.List<Object>) extensionsField.get(source);
        final ClassLoader loader = handles.hostClassLoader();
        final Class<?> extType = ProbeReflect.loadClass(
                "com.live2d.cubism.doc.model.extension.warpBezier.CWarpDeformerBezierExtension", true, loader);
        for (final Object existing : extensions) {
            if (extType.isInstance(existing)) {
                return;
            }
        }
        final Class<?> sourceType =
                ProbeReflect.loadClass("com.live2d.cubism.doc.model.deformer.warp.CWarpDeformerSource", true, loader);
        extensions.add(ProbeReflect.publicConstructor(extType, sourceType, int.class, int.class, int.class)
                .newInstance(source, BEZIER_DIM, BEZIER_DIM, 0));
    }

    private static String describeFailure(final Throwable failure) {
        Throwable cursor = failure;
        final StringBuilder out = new StringBuilder();
        while (cursor != null) {
            if (out.length() > 0) {
                out.append(" <- ");
            }
            out.append(cursor.getClass().getSimpleName());
            if (cursor.getMessage() != null) {
                out.append('(').append(cursor.getMessage()).append(')');
            }
            final StackTraceElement[] trace = cursor.getStackTrace();
            if (trace != null && trace.length > 0) {
                out.append('@')
                        .append(trace[0].getClassName())
                        .append('.')
                        .append(trace[0].getMethodName())
                        .append(':')
                        .append(trace[0].getLineNumber());
            }
            cursor = cursor.getCause();
            if (cursor == failure) {
                break;
            }
        }
        return out.toString();
    }

    /** {@code f.a()} on 5.2.x / {@code g.b()} on 5.3.x — resolved by return type. */
    private static Object bezierGridOf(final Object cache) throws Exception {
        for (final java.lang.reflect.Method m : ProbeReflect.publicMethods(cache.getClass())) {
            if (m.getParameterCount() == 0 && m.getReturnType().getName().endsWith("warp.bezier.CBezierGrid")) {
                return ProbeReflect.invoke(m, cache);
            }
        }
        return null;
    }

    /**
     * Byte offset of the newest {@code logs/runtime} file under the isolated
     * Turboism home, used to capture only diagnostics written after the drag.
     */
    private long runtimeLogMark() {
        final Path log = newestRuntimeLog();
        try {
            return log == null ? -1L : Files.size(log);
        } catch (IOException failure) {
            return -1L;
        }
    }

    private Path newestRuntimeLog() {
        try {
            final Path home = context.paths().stateDir().getParent().getParent();
            final Path runtimeLogs = home.resolve("logs").resolve("runtime");
            if (!Files.isDirectory(runtimeLogs)) {
                return null;
            }
            try (var dates = Files.list(runtimeLogs)) {
                Path newest = null;
                for (final Path dateDir : (Iterable<Path>) dates::iterator) {
                    try (var files = Files.list(dateDir)) {
                        for (final Path file : (Iterable<Path>) files::iterator) {
                            if (!file.getFileName().toString().endsWith(".log")) {
                                continue;
                            }
                            if (newest == null
                                    || Files.getLastModifiedTime(file).compareTo(Files.getLastModifiedTime(newest))
                                            > 0) {
                                newest = file;
                            }
                        }
                    }
                }
                return newest;
            }
        } catch (IOException | RuntimeException failure) {
            return null;
        }
    }

    private String tailRuntimeLog(final long mark) {
        final Path log = newestRuntimeLog();
        if (log == null) {
            return "";
        }
        try {
            final byte[] bytes = Files.readAllBytes(log);
            if (bytes.length <= mark) {
                return "";
            }
            final String tail = new String(bytes, (int) mark, bytes.length - (int) mark, StandardCharsets.UTF_8);
            final StringBuilder out = new StringBuilder();
            for (final String line : tail.split("\n")) {
                if (line.contains("GREEN")) {
                    if (out.length() > 0) {
                        out.append(" | ");
                    }
                    final int at = line.indexOf("WARP_ALT_MIRROR_DIAG");
                    out.append(at >= 0 ? line.substring(at).strip() : line.strip());
                }
            }
            return out.length() > 400 ? out.substring(0, 400) : out.toString();
        } catch (IOException | RuntimeException failure) {
            return "read-failed:" + failure.getClass().getSimpleName();
        }
    }

    private static java.lang.reflect.Field findField(final Class<?> type, final String name) {
        Class<?> cursor = type;
        while (cursor != null) {
            try {
                return ProbeReflect.declaredField(cursor, name);
            } catch (NoSuchFieldException ignored) {
                cursor = cursor.getSuperclass();
            }
        }
        return null;
    }

    /**
     * Enumerates {@code grid.getAllPointRef(identity-space, true)} into a
     * {@code "col,row,kind" -> local pos} snapshot. The identity selection space
     * ({@code doc.selection.d.b} companion {@code .a()}) is what the green-tick
     * converts refs into, so the positions are the local coordinates the native
     * writes compare against.
     */
    private java.util.Map<String, float[]> snapshotBezierRefs(
            final Object grid, final WeightHostHandles handles, final Report report) {
        final java.util.Map<String, float[]> out = new java.util.TreeMap<>();
        try {
            SwingUtilities.invokeAndWait(() -> {
                try {
                    final ProbeHostMappingResolver hostMappings = ProbeHostMappingResolver.loadDefault();
                    final Class<?> dType = ProbeReflect.loadClass(
                            hostMappings.resolveClassOrThrow("warpSymmetry.selectionSpace"),
                            true,
                            handles.hostClassLoader());
                    final Object companion = ProbeReflect.declaredField(
                                    dType, hostMappings.resolveFieldOrThrow("warpSymmetry.selectionSpace", "companion"))
                            .get(null);
                    final Object space = ProbeReflect.publicMethod(
                                    companion.getClass(),
                                    hostMappings.resolveMethodOrThrow(
                                            "warpSymmetry.selectionSpaceCompanion", "defaultSpace"))
                            .invoke(companion);
                    @SuppressWarnings("unchecked")
                    final java.util.List<Object> refs = (java.util.List<Object>)
                            ProbeReflect.publicMethod(grid.getClass(), "getAllPointRef", dType, boolean.class)
                                    .invoke(grid, space, true);
                    final String colMethod = hostMappings.resolveMethodOrThrow("warpSymmetry.bezierPointRef", "col");
                    final String rowMethod = hostMappings.resolveMethodOrThrow("warpSymmetry.bezierPointRef", "row");
                    final String kindMethod = hostMappings.resolveMethodOrThrow("warpSymmetry.bezierPointRef", "kind");
                    int bezierCol = -1, bezierRow = -1;
                    for (final Object ref : refs) {
                        final int col = (Integer) ProbeReflect.publicMethod(ref.getClass(), colMethod)
                                .invoke(ref);
                        final int row = (Integer) ProbeReflect.publicMethod(ref.getClass(), rowMethod)
                                .invoke(ref);
                        bezierCol = Math.max(bezierCol, col);
                        bezierRow = Math.max(bezierRow, row);
                        final String kind = String.valueOf(ProbeReflect.publicMethod(ref.getClass(), kindMethod)
                                .invoke(ref));
                        final Object pos = ProbeReflect.publicMethod(ref.getClass(), "getPos")
                                .invoke(ref);
                        out.put(col + "," + row + "," + kind, new float[] {
                            (Float) ProbeReflect.publicMethod(pos.getClass(), "getX")
                                    .invoke(pos),
                            (Float) ProbeReflect.publicMethod(pos.getClass(), "getY")
                                    .invoke(pos)
                        });
                    }
                    report.put("bezier.cols", Integer.toString(bezierCol));
                    report.put("bezier.rows", Integer.toString(bezierRow));
                    report.put("bezier.refs", Integer.toString(refs.size()));
                } catch (Exception | Error failure) {
                    report.put(
                            "bezier.snapshot",
                            "failed:" + failure.getClass().getSimpleName() + ":"
                                    + String.valueOf(failure.getMessage()));
                }
            });
        } catch (Exception | Error failure) {
            report.put("bezier.snapshot", "failed:" + failure.getClass().getSimpleName());
        }
        return out;
    }

    private record BezierPick(String key, int[] screen) {}

    /**
     * Flips {@code CEActionManager.setRecordAction} so the gesture's provider
     * candidates land in {@code actionCandidateHistory} — the exact record of
     * which action claimed the drag (bezier a$b vs quad/binder actions).
     */
    private void setActionRecording(final WeightHostHandles handles, final boolean on) {
        try {
            SwingUtilities.invokeAndWait(() -> {
                try {
                    final Object manager = ProbeReflect.publicMethod(
                                    handles.viewContext().getClass(), "getActionManager")
                            .invoke(handles.viewContext());
                    ProbeReflect.publicMethod(manager.getClass(), "setRecordAction", boolean.class)
                            .invoke(manager, on);
                    // The history gate is a private static flag; set it
                    // directly in case setRecordAction writes a different one.
                    final java.lang.reflect.Field flag =
                            ProbeReflect.declaredField(manager.getClass(), "recordActionCandidate");
                    flag.setAccessible(true);
                    flag.setBoolean(null, on);
                } catch (Exception | Error ignored) {
                }
            });
        } catch (Exception | Error ignored) {
        }
    }

    /**
     * Renders the recorded gesture candidates as
     * {@code eventN=[actionA;actionB]|...} — which providers produced which
     * action class per dispatched event.
     */
    private String describeActionCandidates(final WeightHostHandles handles) {
        final AtomicReference<String> out = new AtomicReference<>("unavailable");
        try {
            SwingUtilities.invokeAndWait(() -> {
                try {
                    final Object manager = ProbeReflect.publicMethod(
                                    handles.viewContext().getClass(), "getActionManager")
                            .invoke(handles.viewContext());
                    final StringBuilder sb = new StringBuilder();
                    final Object current = ProbeReflect.publicMethod(manager.getClass(), "getCurAction")
                            .invoke(manager);
                    sb.append("cur=")
                            .append(
                                    current == null
                                            ? "null"
                                            : current.getClass().getName());
                    for (final String historyName :
                            new String[] {"getPressActionCandidateHistory", "getActionCandidateHistory"}) {
                        final Object history = ProbeReflect.publicMethod(manager.getClass(), historyName)
                                .invoke(manager);
                        if (!(history instanceof java.util.List<?> events)) continue;
                        int i = 0;
                        for (final Object group : events) {
                            if (!(group instanceof java.util.List<?> actions)) continue;
                            final StringBuilder line = new StringBuilder();
                            for (final Object action : actions) {
                                if (line.length() > 0) line.append(';');
                                line.append(
                                        action == null
                                                ? "null"
                                                : action.getClass().getName());
                            }
                            if (line.length() > 0) {
                                sb.append(sb.length() == 0 ? "" : "|")
                                        .append(historyName.contains("Press") ? "p" : "a")
                                        .append(i++)
                                        .append("=[")
                                        .append(line)
                                        .append(']');
                            }
                        }
                    }
                    out.set(sb.length() == 0 ? "empty" : sb.toString());
                } catch (Exception | Error failure) {
                    out.set("failed:" + failure.getClass().getSimpleName());
                }
            });
        } catch (Exception | Error failure) {
            out.set("failed:" + failure.getClass().getSimpleName());
        }
        return out.get();
    }

    /** Mid-gesture state probe: current action + temporary-handler occupancy. */
    private String describeDragState(final WeightHostHandles handles) {
        final AtomicReference<String> out = new AtomicReference<>("unavailable");
        final Runnable body = () -> {
            try {
                final Object manager = ProbeReflect.publicMethod(
                                handles.viewContext().getClass(), "getActionManager")
                        .invoke(handles.viewContext());
                final Object current = ProbeReflect.publicMethod(manager.getClass(), "getCurAction")
                        .invoke(manager);
                final StringBuilder sb = new StringBuilder()
                        .append("cur=")
                        .append(current == null ? "null" : current.getClass().getSimpleName());
                final Object tempMgr = ProbeReflect.publicMethod(
                                handles.viewContext().getClass(), "getTemporaryHandlerManager")
                        .invoke(handles.viewContext());
                if (tempMgr != null) {
                    final ProbeHostMappingResolver hostMappings = ProbeHostMappingResolver.loadDefault();
                    final Object busy = ProbeReflect.publicMethod(
                                    tempMgr.getClass(),
                                    hostMappings.resolveMethodOrThrow("warpSymmetry.tempHandlerManager", "busy"))
                            .invoke(tempMgr);
                    final Object handler = ProbeReflect.publicMethod(
                                    tempMgr.getClass(),
                                    hostMappings.resolveMethodOrThrow("warpSymmetry.tempHandlerManager", "handler"))
                            .invoke(tempMgr);
                    sb.append(" tempBusy=")
                            .append(busy)
                            .append(" handler=")
                            .append(
                                    handler == null
                                            ? "null"
                                            : handler.getClass().getName());
                }
                out.set(sb.toString());
            } catch (Exception | Error failure) {
                out.set("failed:" + failure.getClass().getSimpleName());
            }
        };
        try {
            if (SwingUtilities.isEventDispatchThread()) {
                body.run();
            } else {
                SwingUtilities.invokeAndWait(body);
            }
        } catch (Exception | Error failure) {
            out.set("failed:" + failure.getClass().getSimpleName());
        }
        return out.get();
    }

    /**
     * Picks a handle ref off the armed axis whose tip projects inside the
     * viewport, preferring CONTROL_* kinds (their drags exercise the
     * opposite-handle continuity) and interior points.
     */
    private BezierPick pickBezierHandle(
            final Object grid,
            final java.util.Map<String, float[]> refs,
            final int axis,
            final WeightHostHandles handles,
            final WarpDeformer target,
            final Report report) {
        final int bezierCol = (int) parseLong(report.get("bezier.cols"), -1);
        final int bezierRow = (int) parseLong(report.get("bezier.rows"), -1);
        // Quad control points compete for the same drag event through their own
        // provider; the chosen handle tip must be isolated from them too.
        final java.util.List<float[]> quadPoints = new java.util.ArrayList<>();
        try {
            for (final Point2 p : target.grid().controlPoints()) {
                quadPoints.add(new float[] {p.x(), p.y()});
            }
        } catch (RuntimeException | Error ignored) {
            // quad isolation is best-effort; the self-resolve gate stays authoritative
        }
        report.put("bezier.quadPoints", Integer.toString(quadPoints.size()));
        final AtomicReference<BezierPick> out = new AtomicReference<>();
        try {
            SwingUtilities.invokeAndWait(() -> {
                try {
                    final ProbeHostMappingResolver hostMappings = ProbeHostMappingResolver.loadDefault();
                    final Class<?> gv2 = (Class<?>) handles.gv2Class();
                    final Class<?> dType = ProbeReflect.loadClass(
                            hostMappings.resolveClassOrThrow("warpSymmetry.selectionSpace"),
                            true,
                            handles.hostClassLoader());
                    final Class<?> cpointType =
                            ProbeReflect.loadClass("com.live2d.type.CPoint", true, handles.hostClassLoader());
                    java.lang.reflect.Constructor<?> cpointCtor = null;
                    for (final java.lang.reflect.Constructor<?> c : ProbeReflect.publicConstructors(cpointType)) {
                        if (c.getParameterCount() == 2) {
                            cpointCtor = c;
                            break;
                        }
                    }
                    if (cpointCtor == null) {
                        throw new IllegalStateException("CPoint has no 2-arg ctor");
                    }
                    final Object companion = ProbeReflect.declaredField(
                                    dType, hostMappings.resolveFieldOrThrow("warpSymmetry.selectionSpace", "companion"))
                            .get(null);
                    final Object space = ProbeReflect.publicMethod(
                                    companion.getClass(),
                                    hostMappings.resolveMethodOrThrow(
                                            "warpSymmetry.selectionSpaceCompanion", "defaultSpace"))
                            .invoke(companion);
                    final java.awt.Point origin = handles.viewport().getLocationOnScreen();
                    final java.awt.Rectangle view =
                            new java.awt.Rectangle(handles.viewport().getSize());
                    BezierPick fallback = null;
                    float fallbackScore = -1f;
                    float bestScore = -1f;
                    int resolved = 0;
                    for (java.util.Map.Entry<String, float[]> entry : refs.entrySet()) {
                        final String[] parts = entry.getKey().split(",");
                        final int col = Integer.parseInt(parts[0]);
                        final int row = Integer.parseInt(parts[1]);
                        final String kind = parts[2];
                        if ("ANCHOR".equals(kind)) continue;
                        // Skip points sitting on the mirror axis.
                        if (axis == 1 && row * 2 == bezierRow) continue;
                        if (axis == 2 && col * 2 == bezierCol) continue;
                        final float[] pos = entry.getValue();
                        final Object dst = ProbeReflect.publicConstructor(gv2, float.class, float.class)
                                .newInstance(pos[0], pos[1]);
                        final Object comp = ProbeReflect.publicMethod(
                                        handles.cameraManager().getClass(), "documentToComponent", gv2)
                                .invoke(handles.cameraManager(), dst);
                        final float cx =
                                (Float) ProbeReflect.publicMethod(gv2, "getX").invoke(comp);
                        final float cy =
                                (Float) ProbeReflect.publicMethod(gv2, "getY").invoke(comp);
                        if (cx < 20 || cy < 20 || cx > view.width - 20 || cy > view.height - 20) {
                            continue;
                        }
                        // Replicate the host hit-test at the point the Robot
                        // actually presses: project to component pixels, round
                        // like the Robot does, map back to document space, then
                        // ask getNearestPointRef. Projection rounding can push
                        // a CONTROL tip's click inside a neighbouring ANCHOR's
                        // claim radius — reject candidates that mis-resolve.
                        final int rx = Math.round(cx);
                        final int ry = Math.round(cy);
                        final Object cpoint = cpointCtor.getParameterTypes()[0] == int.class
                                ? ProbeReflect.construct(cpointCtor, rx, ry)
                                : ProbeReflect.construct(cpointCtor, (float) rx, (float) ry);
                        final Object back = ProbeReflect.publicMethod(
                                        handles.cameraManager().getClass(), "componentToDocument", cpointType)
                                .invoke(handles.cameraManager(), cpoint);
                        final Object hit = ProbeReflect.publicMethod(
                                        grid.getClass(), "getNearestPointRef", gv2, dType, boolean.class)
                                .invoke(grid, back, space, true);
                        if (hit == null) continue;
                        final String hitCol = hostMappings.resolveMethodOrThrow("warpSymmetry.bezierPointRef", "col");
                        final String hitRow = hostMappings.resolveMethodOrThrow("warpSymmetry.bezierPointRef", "row");
                        final String hitKind = hostMappings.resolveMethodOrThrow("warpSymmetry.bezierPointRef", "kind");
                        final String hitKey = ProbeReflect.publicMethod(hit.getClass(), hitCol)
                                        .invoke(hit) + ","
                                + ProbeReflect.publicMethod(hit.getClass(), hitRow)
                                        .invoke(hit) + ","
                                + ProbeReflect.publicMethod(hit.getClass(), hitKind)
                                        .invoke(hit);
                        if (!hitKey.equals(entry.getKey())) continue;
                        resolved++;
                        float isolation = Float.MAX_VALUE;
                        for (java.util.Map.Entry<String, float[]> other : refs.entrySet()) {
                            if (other.getKey().equals(entry.getKey())) {
                                continue;
                            }
                            final float[] o = other.getValue();
                            final float ddx = pos[0] - o[0];
                            final float ddy = pos[1] - o[1];
                            isolation = Math.min(isolation, ddx * ddx + ddy * ddy);
                        }
                        for (final float[] q : quadPoints) {
                            final float ddx = pos[0] - q[0];
                            final float ddy = pos[1] - q[1];
                            isolation = Math.min(isolation, ddx * ddx + ddy * ddy);
                        }
                        final BezierPick pick =
                                new BezierPick(entry.getKey(), new int[] {origin.x + rx, origin.y + ry});
                        if (kind.startsWith("CONTROL_")) {
                            if (isolation > bestScore) {
                                bestScore = isolation;
                                out.set(pick);
                            }
                            continue;
                        }
                        if (isolation > fallbackScore) {
                            fallbackScore = isolation;
                            fallback = pick;
                        }
                    }
                    report.put("bezier.selfResolved", Integer.toString(resolved));
                    if (out.get() == null && fallback != null) {
                        out.set(fallback);
                    }
                } catch (Exception | Error failure) {
                    report.put(
                            "bezier.pick",
                            "failed:" + failure.getClass().getSimpleName() + ":"
                                    + String.valueOf(failure.getMessage()));
                }
            });
        } catch (Exception | Error failure) {
            report.put("bezier.pick", "failed:" + failure.getClass().getSimpleName());
        }
        return out.get();
    }

    /**
     * Weight-mirror drive mode. Two real Robot strokes run over the modeling
     * viewport: a control stroke with the mirror axis disarmed, then a stroke
     * with the axis armed through the same participation service the plugin's
     * strip button drives. The bridge mirrors only the armed stroke, so the
     * applied counter and the last source/counterpart index pair are the
     * structured assertion surface — the counterpart must be the armed-axis
     * image of the source index on the target's grid.
     *
     * <p>Choreography is calibrated per run like {@link #recordDrive}: the
     * screen point must land on the target deformer's grid while the Brush
     * Selection Tool is active ({@code warpAlt.tool} clicks its toolbar button
     * first when supplied; {@code warpAlt.preselect} clicks a palette row to
     * select the object before stroking).</p>
     */
    private void recordWeightStroke(final WarpDeformer target, final Report report, final List<String> failures) {
        final int axis = (int) parseLong(System.getProperty(AXIS_PROPERTY, ""), 0);
        report.put("weight.axis", Integer.toString(axis));
        if (axis != 1 && axis != 2) {
            failures.add("weightStroke requires -D" + AXIS_PROPERTY + "=1|2");
            return;
        }
        final WarpAltMirrorParticipation participation;
        try {
            participation = context.services().require(WarpAltMirrorParticipation.class);
        } catch (RuntimeException | Error failure) {
            failures.add("warpAltMirrorParticipation unavailable: "
                    + failure.getClass().getSimpleName());
            return;
        }
        report.put("weight.serviceAvailable", Boolean.toString(participation.isAvailable()));
        try {
            report.put("weight.nativeMirrorActive", Boolean.toString(participation.nativeMirrorActive()));
        } catch (RuntimeException | Error failure) {
            report.put(
                    "weight.nativeMirrorActive", "threw:" + failure.getClass().getSimpleName());
        }

        final int[] screen = parsePair(System.getProperty(SCREEN_PROPERTY, "").strip());
        if (GraphicsEnvironment.isHeadless()) {
            report.put("weight.performed", "false");
            failures.add("weightStroke requested but the JVM is headless");
            return;
        }
        final Robot robot;
        try {
            robot = new Robot();
        } catch (Exception | Error failure) {
            report.put("weight.performed", "false");
            failures.add("Robot unavailable: " + failure.getClass().getSimpleName());
            return;
        }

        final int[] secondStart =
                parsePair(System.getProperty(STROKE2_PROPERTY, "").strip());
        final int[] drag = parsePair(System.getProperty(DRAG_PROPERTY, "").strip());
        final int dragDx = drag == null ? 48 : drag[0];
        final int dragDy = drag == null ? 0 : drag[1];
        final Rectangle bounds = new Rectangle(Toolkit.getDefaultToolkit().getScreenSize());
        capture(robot, bounds, "warp-alt-weight-before.png", report, "weight.screenshotBefore");

        try {
            focusMainWindow();

            // Deterministic setup inside the host JVM: resolve the editor
            // controller, select the target deformer on the modeling selector,
            // activate the Brush Selection tool through the same CECompletePack
            // entry point the toolbar button drives, and project one grid point
            // through the host camera to exact screen coordinates. Manual
            // click/screen overrides remain available for re-calibration runs.
            final WeightHostHandles handles = resolveWeightHostHandles(target, report);
            if (handles == null) {
                report.put("weight.performed", "false");
                failures.add("weightStroke could not resolve the host editor handles");
                return;
            }
            selectWeightTarget(handles, report);
            activateBrushSelectionTool(handles, report);
            final int[] computed = computeStrokePoint(handles, target, report);
            int[] start = computed != null ? computed : screen;
            if (screen != null) {
                start = screen;
            }
            if (start == null) {
                report.put("weight.performed", "false");
                failures.add("weightStroke could not project a screen point on the target grid");
                return;
            }
            report.put("weight.screen", start[0] + "," + start[1]);
            report.put("weight.drag", dragDx + "," + dragDy);

            clickAt(robot, parsePair(System.getProperty(PRESELECT_PROPERTY, "").strip()));
            clickAt(robot, parsePair(System.getProperty(TOOL_PROPERTY, "").strip()));

            report.put("weight.mapBefore", dumpWeightMap(handles));

            // Control stroke: axis disarmed — the bridge must not mirror.
            participation.setArmedAxis(0);
            final int controlBefore = participation.weightMirrorAppliedCount();
            paintStroke(robot, start[0], start[1], dragDx, dragDy);
            sleep(SETTLE_MILLIS);
            final int controlDelta = participation.weightMirrorAppliedCount() - controlBefore;
            report.put("weight.control.appliedDelta", Integer.toString(controlDelta));
            report.put("weight.mapControl", dumpWeightMap(handles));

            // Mirror stroke: armed axis — every weighted write must mirror.
            participation.setArmedAxis(axis);
            final int mirrorBefore = participation.weightMirrorAppliedCount();
            final int[] mirrorStart = secondStart != null ? secondStart : start;
            paintStroke(robot, mirrorStart[0], mirrorStart[1], dragDx, dragDy);
            sleep(SETTLE_MILLIS);
            final int mirrorDelta = participation.weightMirrorAppliedCount() - mirrorBefore;
            report.put("weight.mirror.appliedDelta", Integer.toString(mirrorDelta));
            report.put("weight.mapAfter", dumpWeightMap(handles));
            report.put("weight.mirror.lastSource", Integer.toString(participation.weightMirrorLastSourceIndex()));
            report.put(
                    "weight.mirror.lastCounterpart",
                    Integer.toString(participation.weightMirrorLastCounterpartIndex()));
            report.put("weight.performed", "true");
            logger.info("WARP_ALT_WEIGHT_RESULT controlDelta=" + controlDelta
                    + " mirrorDelta=" + mirrorDelta
                    + " pair=" + participation.weightMirrorLastSourceIndex()
                    + "->" + participation.weightMirrorLastCounterpartIndex());
            if (controlDelta != 0) {
                failures.add("control stroke mirrored writes while the axis was disarmed");
            }
            if (mirrorDelta <= 0) {
                failures.add("armed weight stroke produced no mirrored writes");
            }
            assertPairConsistency(target, axis, report, failures);
        } catch (RuntimeException | Error failure) {
            report.put("weight.performed", "false");
            failures.add("weight stroke failed: " + failure.getClass().getName());
            return;
        } finally {
            try {
                participation.setArmedAxis(0);
            } catch (RuntimeException | Error ignored) {
                // disarming must not mask the recorded result
            }
            capture(robot, bounds, "warp-alt-weight-after.png", report, "weight.screenshotAfter");
        }

        // Undo evidence is informational: the mirrored write rides the caller's
        // own selection envelope, so a single native undo is expected to revert
        // the whole stroke — the outcome is reported, not asserted.
        try {
            final HistoryMoveResult undo = context.cubism().history().undo(1);
            report.put("weight.undoOutcome", undo.outcome().name());
        } catch (RuntimeException | Error failure) {
            report.put("weight.undoOutcome", "threw:" + failure.getClass().getSimpleName());
        }
    }

    // ------------------------------------------------------------------
    // Deterministic host choreography for weightStroke
    // ------------------------------------------------------------------

    /**
     * Host handles the weight-stroke choreography needs, resolved reflectively on the
     * EDT: the app controller's own document, modeling edit mode, selector, live model,
     * complete pack, camera wrapper, viewport component and the target's host objects.
     */
    private record WeightHostHandles(
            Object appController,
            Object modelingDocument,
            Object editMode,
            Object selector,
            Object model,
            Object completePack,
            Object cameraManager,
            java.awt.Component viewport,
            Object warpSource,
            Object warpDeformer,
            Object gv2Class,
            ClassLoader hostClassLoader,
            Object viewContext) {}

    /**
     * Resolves the editor object graph the brush stroke depends on. The chain mirrors
     * the toolbar's own wiring: {@code CEAppCtrl._instance -> getCurrentDoc ->
     * getEditMode_modeling -> {getSelector, getCurrentModel}} plus
     * {@code getCompletePack} for tool activation and
     * {@code getCurrentViewContext.getCameraManager} for the
     * document→component projection. The SDK target unwraps to its {@code
     * nativeSource()} (CWarpDeformerSource) so the live deformer instance can be
     * re-bound by guid through {@code CModel.getWarpDeformer}.
     */
    private WeightHostHandles resolveWeightHostHandles(final WarpDeformer target, final Report report) {
        final AtomicReference<WeightHostHandles> out = new AtomicReference<>();
        final AtomicReference<String> step = new AtomicReference<>("start");
        try {
            SwingUtilities.invokeAndWait(() -> {
                try {
                    step.set("warpSource");
                    // The SDK view is wrapped twice: a JDK proxy around the
                    // permission-checked deformer around the editor view. Unwrap
                    // invocation handlers and delegate fields until an object
                    // exposing nativeSource() surfaces — that method hands back
                    // the CWarpDeformerSource.
                    Object node = target;
                    Object warpSource = null;
                    for (int depth = 0; depth < 8 && warpSource == null && node != null; depth++) {
                        for (Class<?> c = node.getClass(); c != null && warpSource == null; c = c.getSuperclass()) {
                            for (java.lang.reflect.Method method : ProbeReflect.declaredMethods(c)) {
                                if (method.getName().equals("nativeSource") && method.getParameterCount() == 0) {
                                    method.setAccessible(true);
                                    warpSource = ProbeReflect.invoke(method, node);
                                    break;
                                }
                            }
                        }
                        Object next = null;
                        if (java.lang.reflect.Proxy.isProxyClass(node.getClass())) {
                            next = java.lang.reflect.Proxy.getInvocationHandler(node);
                        }
                        for (Class<?> c = node.getClass(); c != null && next == null; c = c.getSuperclass()) {
                            for (final String field :
                                    new String[] {"warp", "delegate", "inner", "impl", "target", "handler"}) {
                                try {
                                    final java.lang.reflect.Field f = ProbeReflect.declaredField(c, field);
                                    f.setAccessible(true);
                                    final Object value = f.get(node);
                                    if (value != null
                                            && !value.getClass().getName().startsWith("java.")) {
                                        next = value;
                                    }
                                } catch (NoSuchFieldException ignored) {
                                }
                            }
                        }
                        if (next == node) {
                            break;
                        }
                        node = next;
                    }
                    if (warpSource == null) {
                        step.set("warpSource:no-nativeSource:"
                                + target.getClass().getName());
                        return;
                    }
                    final ClassLoader host = warpSource.getClass().getClassLoader();
                    final Class<?> appClass = ProbeReflect.loadClass("com.live2d.cubism.CEAppCtrl", true, host);
                    final Class<?> gv2 = ProbeReflect.loadClass("com.live2d.graphics3d.type.GVector2", true, host);

                    step.set("appController");
                    final java.lang.reflect.Field instanceField = ProbeReflect.declaredField(appClass, "_instance");
                    instanceField.setAccessible(true);
                    final Object app = instanceField.get(null);

                    step.set("document");
                    final Object doc =
                            ProbeReflect.publicMethod(appClass, "getCurrentDoc").invoke(app);
                    if (doc == null
                            || !doc.getClass().getName().equals("com.live2d.cubism.doc.modeling.CModelingDocument")) {
                        step.set("document:not-modeling:"
                                + (doc == null ? "null" : doc.getClass().getName()));
                        return;
                    }

                    step.set("editMode");
                    final Object editMode = ProbeReflect.publicMethod(doc.getClass(), "getEditMode_modeling")
                            .invoke(doc);
                    final Object selector = ProbeReflect.publicMethod(editMode.getClass(), "getSelector")
                            .invoke(editMode);
                    final Object model = ProbeReflect.publicMethod(editMode.getClass(), "getCurrentModel")
                            .invoke(editMode);

                    step.set("completePack");
                    final Object pack = ProbeReflect.publicMethod(appClass, "getCompletePack")
                            .invoke(app);

                    step.set("camera");
                    final Object viewContext = ProbeReflect.publicMethod(appClass, "getCurrentViewContext")
                            .invoke(app);
                    final Object cameraManager = ProbeReflect.publicMethod(viewContext.getClass(), "getCameraManager")
                            .invoke(viewContext);
                    ProbeReflect.publicMethod(cameraManager.getClass(), "getCameraWrapper")
                            .invoke(cameraManager);

                    step.set("viewport");
                    final java.awt.Component viewport = findViewportComponent();

                    step.set("warpDeformer");
                    final Object guid = ProbeReflect.publicMethod(warpSource.getClass(), "getGuid")
                            .invoke(warpSource);
                    final Object warp = ProbeReflect.publicMethod(
                                    model.getClass(),
                                    "getWarpDeformer",
                                    ProbeReflect.loadClass("com.live2d.type.CDeformerGuid", true, host))
                            .invoke(model, guid);

                    out.set(new WeightHostHandles(
                            app,
                            doc,
                            editMode,
                            selector,
                            model,
                            pack,
                            cameraManager,
                            viewport,
                            warpSource,
                            warp,
                            gv2,
                            host,
                            viewContext));
                } catch (Exception | Error failure) {
                    step.set(step.get() + ":" + failure.getClass().getSimpleName());
                }
            });
        } catch (Exception | Error failure) {
            report.put("weight.handlesError", failure.getClass().getSimpleName());
            return null;
        }
        final WeightHostHandles handles = out.get();
        report.put("weight.handles", handles == null ? "failed:" + step.get() : "ok");
        if (handles != null) {
            report.put("weight.viewport", describeComponent(handles.viewport()));
        }
        return handles;
    }

    /** Clears the modeling selection then selects the target warp's source object. */
    private void selectWeightTarget(final WeightHostHandles handles, final Report report) {
        final AtomicReference<String> state = new AtomicReference<>("skipped");
        try {
            SwingUtilities.invokeAndWait(() -> {
                try {
                    ProbeReflect.publicMethod(handles.selector().getClass(), "clearSelection")
                            .invoke(handles.selector());
                    ProbeReflect.publicMethod(
                                    handles.selector().getClass(),
                                    "addSelected",
                                    ProbeReflect.loadClass(
                                            "com.live2d.cubism.doc.model.ACParameterControllableSource",
                                            true,
                                            handles.hostClassLoader()),
                                    int.class)
                            .invoke(handles.selector(), handles.warpSource(), -1);
                    final Object count = ProbeReflect.publicMethod(
                                    handles.selector().getClass(), "getSelectedCount")
                            .invoke(handles.selector());
                    state.set("selected:" + count);
                } catch (Exception | Error failure) {
                    state.set("failed:" + failure.getClass().getSimpleName() + ":"
                            + String.valueOf(failure.getMessage()));
                }
            });
        } catch (Exception | Error failure) {
            state.set("failed:" + failure.getClass().getSimpleName() + ":" + String.valueOf(failure.getMessage()));
        }
        report.put("weight.objectSelected", state.get());
    }

    /**
     * Activates the Brush Selection tool group through {@code
     * CECompletePack.setToolGroup} — the identical entry point the toolbar toggle
     * drives — then verifies the pack's current group switched.
     */
    private void activateBrushSelectionTool(final WeightHostHandles handles, final Report report) {
        activateToolGroup(
                handles,
                report,
                "weight.brushTool",
                "com.live2d.cubism.view.palette.tool.toolMode.arrow.ToolGroup_BrushSelection");
    }

    private void activateToolGroup(
            final WeightHostHandles handles,
            final Report report,
            final String reportKey,
            final String toolGroupClassName) {
        final AtomicReference<String> state = new AtomicReference<>("skipped");
        try {
            SwingUtilities.invokeAndWait(() -> {
                try {
                    final Class<?> brushGroupClass =
                            ProbeReflect.loadClass(toolGroupClassName, true, handles.hostClassLoader());
                    final Object brushGroup = ProbeReflect.publicField(brushGroupClass, "INSTANCE")
                            .get(null);
                    ProbeReflect.publicMethod(
                                    handles.completePack().getClass(),
                                    "setToolGroup",
                                    ProbeReflect.loadClass(
                                            "com.live2d.cubism.view.palette.tool.toolMode.AToolGroup",
                                            true,
                                            handles.hostClassLoader()))
                            .invoke(handles.completePack(), brushGroup);
                    final Object current = ProbeReflect.publicMethod(
                                    handles.completePack().getClass(), "getToolGroup")
                            .invoke(handles.completePack());
                    state.set(Boolean.toString(current == brushGroup) + ":"
                            + (current == null ? "null" : current.getClass().getSimpleName()));
                } catch (Exception | Error failure) {
                    state.set("failed:" + failure.getClass().getSimpleName() + ":"
                            + String.valueOf(failure.getMessage()));
                }
            });
        } catch (Exception | Error failure) {
            state.set("failed:" + failure.getClass().getSimpleName() + ":" + String.valueOf(failure.getMessage()));
        }
        report.put(reportKey, state.get());
    }

    /**
     * Projects the target's row-1/col-1 grid point to screen coordinates:
     * local → canvas via the live deformer's transform, canvas → component via the
     * camera manager, component → screen via the viewport's location.
     */
    private int[] computeStrokePoint(final WeightHostHandles handles, final WarpDeformer target, final Report report) {
        if (handles.cameraManager() == null || handles.viewport() == null || handles.warpDeformer() == null) {
            report.put("weight.projection", "skipped:missing-camera|viewport|deformer");
            return null;
        }
        final AtomicReference<int[]> out = new AtomicReference<>();
        final AtomicReference<String> state = new AtomicReference<>("skipped");
        try {
            SwingUtilities.invokeAndWait(() -> {
                try {
                    final WarpGrid grid = target.grid();
                    final int width = grid.columns() + 1;
                    int index = width + 1; // row 1, column 1 — off both mirror axes
                    final int override = (int) parseLong(System.getProperty(POINT_PROPERTY, ""), -1);
                    if (override >= 0 && override < grid.controlPoints().size()) {
                        index = override;
                    }
                    final int pointIndex = index;
                    final Point2 local = grid.controlPoints().get(index);
                    final Class<?> gv2 = (Class<?>) handles.gv2Class();
                    final Object dst = ProbeReflect.publicConstructor(gv2, float.class, float.class)
                            .newInstance(local.x(), local.y());
                    report.put("weight.canvasPoint", local.x() + "," + local.y());
                    report.put(
                            "weight.cameraScale",
                            String.valueOf(ProbeReflect.publicMethod(
                                            handles.cameraManager().getClass(), "getScaleComponentToDocument")
                                    .invoke(handles.cameraManager())));
                    report.put(
                            "weight.componentRect",
                            String.valueOf(ProbeReflect.publicMethod(
                                            handles.cameraManager().getClass(), "getComponentRect")
                                    .invoke(handles.cameraManager())));
                    final Object comp = ProbeReflect.publicMethod(
                                    handles.cameraManager().getClass(), "documentToComponent", gv2)
                            .invoke(handles.cameraManager(), dst);
                    final float cx =
                            (Float) ProbeReflect.publicMethod(gv2, "getX").invoke(comp);
                    final float cy =
                            (Float) ProbeReflect.publicMethod(gv2, "getY").invoke(comp);
                    try {
                        final ProbeHostMappingResolver hostMappings = ProbeHostMappingResolver.loadDefault();
                        final Object nearest = ProbeReflect.publicMethod(
                                        handles.warpDeformer().getClass(), "getNearestPointRefEx", gv2)
                                .invoke(handles.warpDeformer(), dst);
                        final Object ref = ProbeReflect.publicMethod(
                                        nearest.getClass(),
                                        hostMappings.resolveMethodOrThrow("warpSymmetry.nearestPointResult", "ref"))
                                .invoke(nearest);
                        report.put(
                                "weight.nearestRef",
                                String.valueOf(ProbeReflect.publicMethod(
                                                        ref.getClass(),
                                                        hostMappings.resolveMethodOrThrow(
                                                                "warpSymmetry.warpPointRef", "index"))
                                                .invoke(ref))
                                        + ":"
                                        + ref.getClass().getName());
                    } catch (Exception | Error nearestFailure) {
                        report.put(
                                "weight.nearestRef",
                                "failed:" + nearestFailure.getClass().getSimpleName());
                    }
                    report.put("weight.gridIndex", Integer.toString(pointIndex));
                    report.put("weight.localPoint", local.x() + "," + local.y());
                    report.put("weight.componentPoint", cx + "," + cy);
                    final java.awt.Point origin = handles.viewport().getLocationOnScreen();
                    out.set(new int[] {origin.x + Math.round(cx), origin.y + Math.round(cy)});
                    state.set("ok");
                } catch (Exception | Error failure) {
                    state.set("failed:" + failure.getClass().getSimpleName() + ":"
                            + String.valueOf(failure.getMessage()));
                }
            });
        } catch (Exception | Error failure) {
            state.set("failed:" + failure.getClass().getSimpleName() + ":" + String.valueOf(failure.getMessage()));
        }
        report.put("weight.projection", state.get());
        return out.get();
    }

    /**
     * Dumps the target's {@code PointSelector.weightMap} as sorted {@code index=weight}
     * pairs — direct host-state evidence of which control-point indices carry weight.
     */
    private String dumpWeightMap(final WeightHostHandles handles) {
        final AtomicReference<String> out = new AtomicReference<>("unavailable");
        try {
            SwingUtilities.invokeAndWait(() -> {
                try {
                    final Object selection = ProbeReflect.publicMethod(
                                    handles.warpSource().getClass(), "getSelection")
                            .invoke(handles.warpSource());
                    final Object pointSelector = ProbeReflect.publicMethod(selection.getClass(), "getPointSelector")
                            .invoke(selection);
                    @SuppressWarnings("unchecked")
                    final java.util.Map<Object, Object> weightMap = (java.util.Map<Object, Object>)
                            ProbeReflect.publicMethod(pointSelector.getClass(), "getWeightMap")
                                    .invoke(pointSelector);
                    final ProbeHostMappingResolver hostMappings = ProbeHostMappingResolver.loadDefault();
                    final String indexMethod = hostMappings.resolveMethodOrThrow("warpSymmetry.warpPointRef", "index");
                    final java.util.Map<Integer, Float> byIndex = new java.util.TreeMap<>();
                    for (java.util.Map.Entry<Object, Object> entry : weightMap.entrySet()) {
                        final Object index = ProbeReflect.publicMethod(
                                        entry.getKey().getClass(), indexMethod)
                                .invoke(entry.getKey());
                        if (index instanceof Integer i) {
                            byIndex.put(i, (Float) entry.getValue());
                        }
                    }
                    final StringBuilder text = new StringBuilder();
                    for (java.util.Map.Entry<Integer, Float> entry : byIndex.entrySet()) {
                        if (text.length() > 0) {
                            text.append(' ');
                        }
                        text.append(entry.getKey()).append('=').append(entry.getValue());
                    }
                    out.set(text.length() == 0 ? "empty" : text.toString());
                } catch (Exception | Error failure) {
                    out.set("failed:" + failure.getClass().getSimpleName() + ":"
                            + String.valueOf(failure.getMessage()));
                }
            });
        } catch (Exception | Error failure) {
            out.set("failed:" + failure.getClass().getSimpleName() + ":" + String.valueOf(failure.getMessage()));
        }
        return out.get();
    }

    /** Finds the largest showing GL viewport component in this process' windows. */
    private static java.awt.Component findViewportComponent() {
        java.awt.Component best = null;
        for (final Window window : Window.getWindows()) {
            if (!window.isShowing()) {
                continue;
            }
            final java.awt.Component found = findGlComponent(window);
            if (found != null
                    && (best == null
                            || found.getWidth() * (long) found.getHeight()
                                    > best.getWidth() * (long) best.getHeight())) {
                best = found;
            }
        }
        return best;
    }

    /** Locates the visible GL canvas inside the main editor frame hierarchy. */
    private static java.awt.Component findGlPanel() {
        for (final java.awt.Frame frame : java.awt.Frame.getFrames()) {
            final java.awt.Component found = findGlComponent(frame);
            if (found != null && found.isShowing()) {
                return found;
            }
        }
        return null;
    }

    /**
     * Delivers a press/drag/release gesture straight to the GL component's own
     * dispatch path — bypasses native pointer grabs that swallow Robot events.
     */
    private static void dispatchGesture(
            final java.awt.Component panel,
            final java.awt.Point panelOrigin,
            final int screenX,
            final int screenY,
            final int dx,
            final int dy) {
        final int localX = screenX - panelOrigin.x;
        final int localY = screenY - panelOrigin.y;
        final long when = System.currentTimeMillis();
        sendMouse(panel, java.awt.event.MouseEvent.MOUSE_MOVED, localX, localY, 0, when);
        sleep(GESTURE_STEP_MILLIS);
        sendMouse(
                panel,
                java.awt.event.MouseEvent.MOUSE_PRESSED,
                localX,
                localY,
                java.awt.event.InputEvent.BUTTON1_DOWN_MASK,
                when);
        sleep(GESTURE_STEP_MILLIS);
        for (int step = 1; step <= 4; step++) {
            sendMouse(
                    panel,
                    java.awt.event.MouseEvent.MOUSE_DRAGGED,
                    localX + (dx * step) / 4,
                    localY + (dy * step) / 4,
                    java.awt.event.InputEvent.BUTTON1_DOWN_MASK,
                    when);
            sleep(GESTURE_STEP_MILLIS);
        }
        sendMouse(panel, java.awt.event.MouseEvent.MOUSE_RELEASED, localX + dx, localY + dy, 0, when);
        sleep(GESTURE_STEP_MILLIS);
    }

    private static void sendMouse(
            final java.awt.Component target,
            final int id,
            final int x,
            final int y,
            final int modifiers,
            final long when) {
        final Runnable deliver = () -> target.dispatchEvent(new java.awt.event.MouseEvent(
                target, id, when, modifiers, x, y, 1, false, java.awt.event.MouseEvent.BUTTON1));
        try {
            if (SwingUtilities.isEventDispatchThread()) {
                deliver.run();
            } else {
                SwingUtilities.invokeAndWait(deliver);
            }
        } catch (Exception | Error failure) {
            throw new IllegalStateException("mouse dispatch failed", failure);
        }
    }

    private static java.awt.Component findGlComponent(final java.awt.Component node) {
        final String name = node.getClass().getName();
        if (name.contains("GLJPanel") || name.contains("GLCanvas")) {
            return node;
        }
        if (node instanceof java.awt.Container container) {
            for (final java.awt.Component child : container.getComponents()) {
                final java.awt.Component found = findGlComponent(child);
                if (found != null) {
                    return found;
                }
            }
        }
        return null;
    }

    private static String describeComponent(final java.awt.Component component) {
        if (component == null) {
            return "none";
        }
        try {
            final java.awt.Point at = component.getLocationOnScreen();
            return component.getClass().getSimpleName() + " at " + at.x + "," + at.y + " " + component.getWidth() + "x"
                    + component.getHeight();
        } catch (RuntimeException | Error failure) {
            return component.getClass().getSimpleName() + " (not-showing)";
        }
    }

    /**
     * Asserts the last mirrored (source, counterpart) pair matches the armed-axis
     * index math on the target's grid: 垂直镜像 (axis 1) flips the row, 水平镜像
     * (axis 2) flips the column. Out-of-target pairs are reported, not failed —
     * the stroke may have painted a different deformer than the chosen target.
     */
    private void assertPairConsistency(
            final WarpDeformer target, final int axis, final Report report, final List<String> failures) {
        if (target == null) {
            report.put("weight.mirror.pairConsistent", "skipped:no-target");
            return;
        }
        try {
            final WarpGrid grid = target.grid();
            final int width = grid.columns() + 1;
            final int height = grid.rows() + 1;
            final int source = Integer.parseInt(report.getOrDefault("weight.mirror.lastSource", "-1"));
            final int counterpart = Integer.parseInt(report.getOrDefault("weight.mirror.lastCounterpart", "-1"));
            if (source < 0 || source >= width * height || counterpart < 0) {
                report.put("weight.mirror.pairConsistent", "skipped:out-of-target-range");
                return;
            }
            final int row = source / width;
            final int column = source % width;
            final int expected = axis == 1 ? (height - 1 - row) * width + column : row * width + (width - 1 - column);
            report.put("weight.mirror.expectedCounterpart", Integer.toString(expected));
            report.put("weight.mirror.pairConsistent", Boolean.toString(expected == counterpart));
            if (expected != counterpart) {
                failures.add("mirrored counterpart index inconsistent with the armed axis");
            }
        } catch (RuntimeException | Error failure) {
            report.put(
                    "weight.mirror.pairConsistent",
                    "skipped:" + failure.getClass().getSimpleName());
        }
    }

    /** One optional single click, used to select a palette row or a toolbar tool. */
    private static void clickAt(final Robot robot, final int[] point) {
        if (point == null) {
            return;
        }
        robot.mouseMove(point[0], point[1]);
        robot.delay((int) GESTURE_STEP_MILLIS);
        robot.mousePress(InputEvent.BUTTON1_DOWN_MASK);
        robot.delay(80);
        robot.mouseRelease(InputEvent.BUTTON1_DOWN_MASK);
        robot.delay((int) GESTURE_STEP_MILLIS);
    }

    /** A plain left-button drag stroke — the weight-brush paint gesture. */
    private static void paintStroke(final Robot robot, final int startX, final int startY, final int dx, final int dy) {
        robot.mouseMove(startX, startY);
        robot.delay((int) GESTURE_STEP_MILLIS);
        robot.mousePress(InputEvent.BUTTON1_DOWN_MASK);
        robot.delay((int) GESTURE_STEP_MILLIS);
        for (int step = 1; step <= 6; step++) {
            robot.mouseMove(startX + (dx * step) / 6, startY + (dy * step) / 6);
            robot.delay((int) GESTURE_STEP_MILLIS);
        }
        robot.mouseRelease(InputEvent.BUTTON1_DOWN_MASK);
        robot.delay((int) GESTURE_STEP_MILLIS);
    }

    /** Brings this process' own unique visible main window to front so the gesture lands. */
    private boolean focusMainWindow() {
        try {
            final Window host = hostWindow();
            if (host == null) {
                logger.warn("WARP_ALT_FOCUS no-host-window");
                return false;
            }
            SwingUtilities.invokeAndWait(() -> {
                host.toFront();
                host.requestFocus();
            });
            return true;
        } catch (Exception | Error failure) {
            logger.warn("WARP_ALT_FOCUS_FAILED " + failure.getClass().getSimpleName());
            return false;
        }
    }

    private static boolean isDialog(final Window window) {
        return window instanceof java.awt.Dialog;
    }

    private void capture(
            final Robot robot, final Rectangle screen, final String fileName, final Report report, final String key) {
        try {
            final BufferedImage image = robot.createScreenCapture(screen);
            final Path directory = context.paths().stateDir();
            Files.createDirectories(directory);
            final Path target = directory.resolve(fileName);
            javax.imageio.ImageIO.write(image, "png", target.toFile());
            report.put(key, target.getFileName().toString());
            logger.info("WARP_ALT_CAPTURE " + fileName);
        } catch (IOException failure) {
            throw new UncheckedIOException(failure);
        } catch (RuntimeException | Error failure) {
            report.put(key, "failed:" + failure.getClass().getSimpleName());
            logger.warn("WARP_ALT_CAPTURE_FAILED " + fileName + " "
                    + failure.getClass().getSimpleName());
        }
    }

    // ------------------------------------------------------------------
    // Host shutdown
    // ------------------------------------------------------------------

    /**
     * Asks the exact host to close once the observations and the result file are complete.
     *
     * <p>The generic runner treats a terminal result without a normal launcher exit as an
     * incomplete run, so a probe that only writes PASS cannot produce a PASS job. The close
     * route mirrors the established parameter-probe pattern: dispatch {@code WINDOW_CLOSING}
     * to this process' own largest visible non-dialog window, then resolve the unsaved-changes
     * confirmation without depending on localized button text. The document is deliberately
     * discarded rather than saved: the runner requires the staged fixture copy to keep its
     * source hash.</p>
     */
    private void requestHostClose() {
        final Window host;
        try {
            host = documentFrame();
        } catch (Exception | Error failure) {
            logger.warn("WARP_ALT_HOST_CLOSE window-lookup-failed "
                    + failure.getClass().getSimpleName());
            return;
        }
        if (host == null) {
            logger.warn("WARP_ALT_HOST_CLOSE no-host-window");
            return;
        }
        logger.info("WARP_ALT_HOST_CLOSE target=" + host.getClass().getName() + " title=" + describeTitle(host));
        bringToFront(host);

        // The reviewed in-repo route targets the visible document frame and dispatches
        // WINDOW_CLOSING to it; Alt+F4 is kept only as a fallback because the window
        // manager under Proton does not reliably deliver it to an unfocused frame.
        try {
            SwingUtilities.invokeLater(() -> host.dispatchEvent(
                    new java.awt.event.WindowEvent(host, java.awt.event.WindowEvent.WINDOW_CLOSING)));
            logger.info("WARP_ALT_HOST_CLOSE requested=window-closing");
        } catch (RuntimeException | Error failure) {
            logger.warn(
                    "WARP_ALT_HOST_CLOSE dispatch-failed " + failure.getClass().getSimpleName());
        }

        final long deadline = System.currentTimeMillis() + HOST_CLOSE_TIMEOUT_MILLIS;
        final long fallbackAt = System.currentTimeMillis() + HOST_CLOSE_FALLBACK_MILLIS;
        boolean discardClicked = false;
        boolean fallbackSent = false;
        while (System.currentTimeMillis() < deadline) {
            if (closed(host)) {
                logger.info("WARP_ALT_HOST_CLOSE " + (discardClicked ? "discarded" : "clean"));
                return;
            }
            final javax.swing.JButton discard = discardButton();
            if (discard != null) {
                try {
                    SwingUtilities.invokeAndWait(discard::doClick);
                    discardClicked = true;
                    logger.info("WARP_ALT_HOST_CLOSE_DISCARD");
                } catch (Exception | Error failure) {
                    logger.warn("WARP_ALT_HOST_CLOSE discard-failed "
                            + failure.getClass().getSimpleName());
                }
            } else if (!fallbackSent && System.currentTimeMillis() >= fallbackAt) {
                fallbackSent = true;
                try {
                    final Robot robot = new Robot();
                    robot.keyPress(KeyEvent.VK_ALT);
                    try {
                        robot.keyPress(KeyEvent.VK_F4);
                        robot.delay(80);
                        robot.keyRelease(KeyEvent.VK_F4);
                    } finally {
                        robot.keyRelease(KeyEvent.VK_ALT);
                    }
                    logger.info("WARP_ALT_HOST_CLOSE requested=alt-f4-fallback");
                } catch (Exception | Error failure) {
                    logger.warn("WARP_ALT_HOST_CLOSE alt-f4-failed "
                            + failure.getClass().getSimpleName());
                }
            }
            sleep(HOST_CLOSE_STEP_MILLIS);
        }
        logger.warn("WARP_ALT_HOST_CLOSE_TIMEOUT");
    }

    private static String describeTitle(final Window window) {
        return window instanceof java.awt.Frame frame && frame.getTitle() != null ? frame.getTitle() : "<no-title>";
    }

    /**
     * The host's visible document frame: the visible frame whose title carries the staged
     * fixture file name. Falls back to this process' largest visible non-dialog window when
     * no titled document frame is present.
     */
    private static Window documentFrame() throws Exception {
        final java.util.concurrent.atomic.AtomicReference<Window> found =
                new java.util.concurrent.atomic.AtomicReference<>();
        SwingUtilities.invokeAndWait(() -> {
            for (java.awt.Frame frame : java.awt.Frame.getFrames()) {
                if (!frame.isVisible() || !frame.isDisplayable()) {
                    continue;
                }
                final String title = frame.getTitle();
                if (title != null && title.contains(".cmo3")) {
                    found.set(frame);
                    return;
                }
            }
        });
        return found.get() != null ? found.get() : hostWindow();
    }

    /** Brings one specific window of this process to front and requests focus on the EDT. */
    private void bringToFront(final Window window) {
        try {
            SwingUtilities.invokeAndWait(() -> {
                window.toFront();
                window.requestFocus();
            });
            sleep(HOST_CLOSE_FOCUS_SETTLE_MILLIS);
        } catch (Exception | Error failure) {
            logger.warn("WARP_ALT_HOST_CLOSE focus-failed " + failure.getClass().getSimpleName());
        }
    }

    /** Largest displayable visible non-dialog window owned by this process, or null. */
    private static Window hostWindow() throws Exception {
        final java.util.concurrent.atomic.AtomicReference<Window> found =
                new java.util.concurrent.atomic.AtomicReference<>();
        SwingUtilities.invokeAndWait(() -> {
            Window best = null;
            long bestArea = -1L;
            for (Window window : Window.getWindows()) {
                if (window instanceof java.awt.Dialog || !window.isDisplayable() || !window.isVisible()) {
                    continue;
                }
                final Rectangle bounds = window.getBounds();
                final long area = (long) bounds.width * bounds.height;
                if (area > bestArea) {
                    bestArea = area;
                    best = window;
                }
            }
            found.set(best);
        });
        return found.get();
    }

    private static boolean closed(final Window window) {
        try {
            final java.util.concurrent.atomic.AtomicBoolean gone = new java.util.concurrent.atomic.AtomicBoolean(false);
            SwingUtilities.invokeAndWait(() -> gone.set(!window.isDisplayable() || !window.isVisible()));
            return gone.get();
        } catch (Exception | Error failure) {
            return false;
        }
    }

    /**
     * Returns exactly one enabled discard button when an unsaved-changes confirmation is
     * showing, and null when there is no confirmation or its intent is ambiguous.
     */
    private static javax.swing.JButton discardButton() {
        final java.util.concurrent.atomic.AtomicReference<javax.swing.JButton> found =
                new java.util.concurrent.atomic.AtomicReference<>();
        try {
            SwingUtilities.invokeAndWait(() -> {
                final Window active = java.awt.KeyboardFocusManager.getCurrentKeyboardFocusManager()
                        .getActiveWindow();
                for (Window window : Window.getWindows()) {
                    if (!(window instanceof java.awt.Dialog dialog)
                            || !dialog.isVisible()
                            || (!dialog.isModal() && window != active)) {
                        continue;
                    }
                    final javax.swing.JOptionPane pane = optionPane(window);
                    final List<javax.swing.JButton> buttons = new ArrayList<>();
                    collectButtons(window, buttons);
                    final List<javax.swing.JButton> enabled = buttons.stream()
                            .filter(button -> button.isVisible() && button.isEnabled())
                            .toList();
                    final int optionType = pane == null ? javax.swing.JOptionPane.DEFAULT_OPTION : pane.getOptionType();
                    final boolean discardable = optionType == javax.swing.JOptionPane.YES_NO_OPTION
                            || optionType == javax.swing.JOptionPane.YES_NO_CANCEL_OPTION
                            || (optionType == javax.swing.JOptionPane.DEFAULT_OPTION
                                    && (enabled.size() == 2 || enabled.size() == 3));
                    if (!discardable) {
                        return;
                    }
                    final List<javax.swing.JButton> matches = enabled.stream()
                            .filter(WarpDeformerAltSymmetryHostValidationPlugin::isDiscardAction)
                            .toList();
                    if (matches.size() == 1) {
                        found.set(matches.get(0));
                    }
                    return;
                }
            });
        } catch (Exception | Error failure) {
            return null;
        }
        return found.get();
    }

    private static javax.swing.JOptionPane optionPane(final java.awt.Component component) {
        if (component instanceof javax.swing.JOptionPane pane) {
            return pane;
        }
        if (component instanceof java.awt.Container container) {
            for (java.awt.Component child : container.getComponents()) {
                final javax.swing.JOptionPane found = optionPane(child);
                if (found != null) {
                    return found;
                }
            }
        }
        return null;
    }

    private static void collectButtons(final java.awt.Component component, final List<javax.swing.JButton> buttons) {
        if (component instanceof javax.swing.JButton button) {
            buttons.add(button);
        }
        if (component instanceof java.awt.Container container) {
            for (java.awt.Component child : container.getComponents()) {
                collectButtons(child, buttons);
            }
        }
    }

    private static boolean isDiscardAction(final javax.swing.JButton button) {
        final javax.accessibility.AccessibleContext context = button.getAccessibleContext();
        final String accessible = context == null ? null : context.getAccessibleName();
        for (String value :
                java.util.Arrays.asList(button.getActionCommand(), button.getName(), button.getText(), accessible)) {
            if (matchesDiscardValue(value)) {
                return true;
            }
        }
        return false;
    }

    private static boolean matchesDiscardValue(final String value) {
        if (value == null || value.isBlank()) {
            return false;
        }
        final String normalized = value.toLowerCase(Locale.ROOT).replaceAll("[^\\p{L}\\p{N}]", "");
        return normalized.equals("no")
                || normalized.contains("discard")
                || normalized.contains("dontsave")
                || normalized.contains("donotsave")
                || normalized.contains("nosave")
                || normalized.contains("notsave")
                || normalized.contains("不保存")
                || normalized.contains("不要保存")
                || normalized.contains("不储存")
                || normalized.contains("不要储存")
                || normalized.contains("不存盘")
                || normalized.contains("不要存盘")
                || normalized.contains("放弃")
                || normalized.contains("舍弃")
                || normalized.contains("保存" + "しない")
                || normalized.contains("セーブ" + "しない");
    }

    // ------------------------------------------------------------------
    // Terminate
    // ------------------------------------------------------------------

    private void finish(final Report report, final List<String> failures) {
        report.put("hook.beforeTotal", Integer.toString(hookBeforeCount.get()));
        report.put("hook.changedTotal", Integer.toString(hookChangedCount.get()));
        report.put("hook.afterTotal", Integer.toString(hookAfterCount.get()));
        report.put("hook.lastDeformer", lastHookDeformer.get());
        report.put("hook.lastBeforeGrid", lastHookBeforeGrid.get());
        report.put("hook.lastChangedGrid", lastHookChangedGrid.get());
        report.put("failureCount", Integer.toString(failures.size()));
        for (int index = 0; index < failures.size(); index++) {
            report.put("failure." + index, failures.get(index));
        }
        final boolean pass = failures.isEmpty();
        report.put("status", pass ? "PASS" : "FAIL");
        try {
            writeResult(report);
        } catch (IOException failure) {
            logger.warn("WARP_ALT_RESULT_WRITE_FAILED " + failure.getClass().getSimpleName());
        }
        for (String failure : failures) {
            logger.warn("WARP_ALT_FAILURE " + failure);
        }
        logger.info(PROBE_RESULT_MARKER + " status=" + (pass ? "PASS" : "FAIL"));
        // The runner treats a terminal result without a normal launcher exit as an
        // incomplete run, so the host is asked to close once the result is on disk.
        // The close runs on a detached thread: the save prompt it raises can block the
        // caller indefinitely, so the whole shutdown is bounded and then the validation
        // JVM exits explicitly. This mirrors the reviewed PSD clip-mask probe.
        sleep(HOST_CLOSE_DELAY_MILLIS);
        final Thread closer = new Thread(this::requestHostClose, "warp-alt-host-close");
        closer.setDaemon(true);
        closer.start();
        sleep(HOST_CLOSE_GRACE_MILLIS);
        logger.info("WARP_ALT_PROBE_JVM_EXIT");
        System.exit(0);
    }

    private void writeResult(final Report report) throws IOException {
        final Path stateDir = context.paths().stateDir();
        final Path directory = stateDir.getParent();
        if (directory == null) {
            throw new IOException("plugin state directory has no parent");
        }
        Files.createDirectories(directory);
        final Path result = directory.resolve(RESULT_FILE_NAME);
        final Path temporary = directory.resolve(RESULT_FILE_NAME + ".tmp");
        Files.writeString(
                temporary,
                report.render(),
                StandardCharsets.UTF_8,
                StandardOpenOption.CREATE,
                StandardOpenOption.TRUNCATE_EXISTING,
                StandardOpenOption.WRITE);
        Files.move(temporary, result, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
    }

    // ------------------------------------------------------------------
    // Pure helpers
    // ------------------------------------------------------------------

    private String mode() {
        final String configured =
                System.getProperty(MODE_PROPERTY, MODE_ANALYSE).strip();
        return configured.isEmpty() ? MODE_ANALYSE : configured;
    }

    private static int[] parsePair(final String value) {
        if (value == null || value.isBlank()) {
            return null;
        }
        final String[] parts = value.split(",");
        if (parts.length != 2) {
            return null;
        }
        try {
            return new int[] {Integer.parseInt(parts[0].strip()), Integer.parseInt(parts[1].strip())};
        } catch (NumberFormatException notAPair) {
            return null;
        }
    }

    private static String safeId(final WarpDeformer deformer) {
        try {
            return deformer.id().value();
        } catch (RuntimeException | Error failure) {
            return "unavailable:" + failure.getClass().getSimpleName();
        }
    }

    private static String safeName(final WarpDeformer deformer) {
        try {
            return deformer.name();
        } catch (RuntimeException | Error failure) {
            return "unavailable:" + failure.getClass().getSimpleName();
        }
    }

    private static boolean samePoints(final WarpGrid expected, final WarpGrid actual) {
        if (expected.rows() != actual.rows()
                || expected.columns() != actual.columns()
                || expected.quadTransform() != actual.quadTransform()) {
            return false;
        }
        final List<Point2> left = expected.controlPoints();
        final List<Point2> right = actual.controlPoints();
        if (left.size() != right.size()) {
            return false;
        }
        for (int index = 0; index < left.size(); index++) {
            if (!close(left.get(index).x(), right.get(index).x())
                    || !close(left.get(index).y(), right.get(index).y())) {
                return false;
            }
        }
        return true;
    }

    private static boolean close(final float left, final float right) {
        return Math.abs(left - right) <= 1.0e-2f;
    }

    private static String fingerprint(final WarpGrid grid) {
        if (grid == null) {
            return "null";
        }
        final StringBuilder text = new StringBuilder()
                .append(grid.rows())
                .append('x')
                .append(grid.columns())
                .append(grid.quadTransform() ? "/quad" : "/normal")
                .append(':');
        final List<Point2> points = grid.controlPoints();
        for (int index = 0; index < points.size(); index++) {
            if (index > 0) {
                text.append(' ');
            }
            text.append(round(points.get(index).x()))
                    .append(',')
                    .append(round(points.get(index).y()));
        }
        return text.toString();
    }

    private static String round(final float value) {
        return String.format(Locale.ROOT, "%.3f", value);
    }

    private static void sleep(final long millis) {
        try {
            Thread.sleep(millis);
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
        }
    }

    /**
     * Measures whether a committed grid is the mirror image of the pre-drag grid about the
     * pre-drag frame midline, using the row-major (row, column) identity of the transform
     * division grid. Column {@code c} pairs with {@code columns - c}; a mirrored move
     * negates the horizontal delta and keeps the vertical one.
     */
    static Symmetry analyseMirror(final WarpGrid before, final WarpGrid after) {
        return analyseMirror(before, after, 2);
    }

    static Symmetry analyseMirror(final WarpGrid before, final WarpGrid after, final int axis) {
        final int rows = before.rows();
        final int columns = before.columns();
        final List<Point2> from = before.controlPoints();
        final List<Point2> to = after.controlPoints();
        if (rows != after.rows() || columns != after.columns() || from.size() != to.size()) {
            return new Symmetry(0, 0, 0, 0, 0.0f, 0.0f);
        }
        float minX = Float.POSITIVE_INFINITY;
        float maxX = Float.NEGATIVE_INFINITY;
        float minY = Float.POSITIVE_INFINITY;
        float maxY = Float.NEGATIVE_INFINITY;
        for (Point2 point : from) {
            minX = Math.min(minX, point.x());
            maxX = Math.max(maxX, point.x());
            minY = Math.min(minY, point.y());
            maxY = Math.max(maxY, point.y());
        }
        final float axisX = (minX + maxX) / 2.0f;
        final float axisY = (minY + maxY) / 2.0f;

        final int width = columns + 1;
        final boolean[] moved = new boolean[to.size()];
        final float[] deltaX = new float[to.size()];
        final float[] deltaY = new float[to.size()];
        int movedCount = 0;
        for (int index = 0; index < to.size(); index++) {
            deltaX[index] = to.get(index).x() - from.get(index).x();
            deltaY[index] = to.get(index).y() - from.get(index).y();
            if (Math.abs(deltaX[index]) > MOVE_EPSILON || Math.abs(deltaY[index]) > MOVE_EPSILON) {
                moved[index] = true;
                movedCount++;
            }
        }

        int pairsMoved = 0;
        int pairsMirrored = 0;
        int selfMirrored = 0;
        for (int index = 0; index < to.size(); index++) {
            if (!moved[index]) {
                continue;
            }
            final int row = index / width;
            final int column = index % width;
            final int mirror = axis == 1 ? (rows - row) * width + column : row * width + (columns - column);
            if (mirror == index) {
                selfMirrored++;
                continue;
            }
            if (!moved[mirror]) {
                continue;
            }
            pairsMoved++;
            // Vertical mirror flips the row: deltas mirror about the horizontal
            // axis (dx same, dy negated). Horizontal mirror flips the column.
            final boolean mirrored = axis == 1
                    ? close(deltaX[mirror], deltaX[index]) && close(deltaY[mirror], -deltaY[index])
                    : close(deltaX[mirror], -deltaX[index]) && close(deltaY[mirror], deltaY[index]);
            if (mirrored) {
                pairsMirrored++;
            }
        }
        return new Symmetry(movedCount, pairsMoved, pairsMirrored, selfMirrored, axisX, axisY);
    }

    /** Validation-only mirror measurement for one grid change. */
    record Symmetry(int moved, int pairsMoved, int pairsMirrored, int selfMirrored, float axisX, float axisY) {}

    /** Ordered result properties, rendered deterministically for diffable evidence. */
    static final class Report {

        private final List<String> keys = new ArrayList<>();
        private final List<String> values = new ArrayList<>();

        void put(final String key, final String value) {
            final String safe = value == null ? "" : value;
            final int existing = keys.indexOf(key);
            if (existing >= 0) {
                values.set(existing, safe);
                return;
            }
            keys.add(key);
            values.add(safe);
        }

        String get(final String key) {
            final int index = keys.indexOf(key);
            return index < 0 ? "" : values.get(index);
        }

        String getOrDefault(final String key, final String fallback) {
            final int index = keys.indexOf(key);
            return index < 0 || values.get(index).isEmpty() ? fallback : values.get(index);
        }

        String render() {
            final StringBuilder text = new StringBuilder();
            for (int index = 0; index < keys.size(); index++) {
                text.append(keys.get(index))
                        .append('=')
                        .append(values.get(index))
                        .append('\n');
            }
            return text.toString();
        }

        @Override
        public String toString() {
            return render();
        }
    }

    /** Exposed for the offline self-check only. */
    static List<String> hooksOf(final WarpDeformerAltSymmetryHostValidationPlugin probe) {
        return Arrays.asList(
                Integer.toString(probe.hookBeforeCount.get()),
                Integer.toString(probe.hookChangedCount.get()),
                Integer.toString(probe.hookAfterCount.get()));
    }
}
