package dev.turboism.validation.modelupdate;

import dev.turboism.validation.shared.reflect.ProbeReflect;
import java.awt.Component;
import java.awt.Container;
import java.awt.EventQueue;
import java.awt.Frame;
import java.awt.KeyboardFocusManager;
import java.awt.Point;
import java.awt.Window;
import java.awt.event.InputEvent;
import java.awt.event.KeyEvent;
import java.awt.event.MouseEvent;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.concurrent.Callable;
import java.util.concurrent.FutureTask;
import java.util.concurrent.TimeUnit;
import javax.swing.JComponent;
import javax.swing.SwingUtilities;

/** Real continuous mouse drags, not SDK geometry replacement or direct camera mutation. */
final class NativeInteractionWorkload {
    private static final String ISOLATED_DESKTOP = "turboism.validation.isolatedDesktop";
    private static final String PAINT_METHOD = "paint";
    private static final String MESH_ZOOM_PROPERTY = "turboism.validation.meshPickZoom";
    private static final String INVALID_ZOOM = "Mesh pick zoom must be finite and positive";
    private static final float MIN_ZOOM = 0.0f;
    private static final String MESH_DRAG = "artmesh";
    private static final long HANDLE_TRANSITION_MILLIS = 600L;
    private static final int CENTER_DIVISOR = 2;
    private static final int NO_MODIFIERS = 0;
    private static final int MIN_CANVAS_SIZE = 100;
    private static final String INVALID_CANVAS = "invalid canvas";
    private final String fixture, kind;
    private final Path state;
    private final boolean calibration = Boolean.getBoolean("turboism.validation.modelUpdateCalibration");
    private final String factor = System.getProperty("turboism.validation.modelUpdateFactor", "uniformHook");
    private final boolean matrixComparison = factor.equals("matrixScratch");
    private final boolean elision = factor.equals("uploadElision");
    private final boolean stateElision = factor.equals("redundantState");
    private final boolean inputPath = factor.equals("inputPath");
    private final boolean composite = factor.equals("canvasComposite");
    private static final String ELISION_GATE = "turboism.upload-elision.gate";
    private static final String ELISION_STATS = "turboism.upload-elision.stats";
    private static final String STATE_CONSULT = "turboism.state-elision.consult";
    private static final String STATE_GATE = "turboism.state-elision.gate";
    private static final String STATE_STATS = "turboism.state-elision.stats";
    private static final String INPUTPATH_GATE = "turboism.input-path.gate";
    private static final String INPUTPATH_STATS = "turboism.input-path.stats";
    private static final String COMPOSITE_PREDICATE = "turboism.canvas-composite.paint";
    private static final String COMPOSITE_GATE = "turboism.canvas-composite.gate";
    private static final String COMPOSITE_STATS = "turboism.canvas-composite.stats";
    // Measurement-only clipping-mask probe: present only when the run installed it.
    private static final String CLIPMASK_STATS = "turboism.clip-mask-probe.stats";
    private Frame window;
    private JComponent canvas;
    private NativeInteractionHost host;
    private NarrowUniformTrial hook;
    private int width, height;
    private Point startPoint;
    private boolean spaceDown, mouseDown;
    private final Map<Boolean, Boolean> nativeUndoDirtyPolicy = new java.util.HashMap<>();
    private final List<String> legBaselineDigests = new ArrayList<>();
    private final List<String> legMovedDigests = new ArrayList<>();
    private final List<String> legRestoredDigests = new ArrayList<>();
    private final List<String> legFocusOwners = new ArrayList<>();
    private final List<String> legCanvasCursors = new ArrayList<>();
    private final List<String> legWindowDigests = new ArrayList<>();
    private int lastX, lastY;
    private String focusPreparation = "acquisition=not-started\n";

    NativeInteractionWorkload(String fixture, Path state, String kind) {
        if (fixture == null || fixture.isBlank() || !List.of("pan", "artmesh").contains(kind)) {
            throw new IllegalArgumentException("native interaction requires a fixture and pan/artmesh mode");
        }
        if (!List.of("uniformHook", "matrixScratch", "uploadElision", "redundantState", "inputPath", "canvasComposite")
                .contains(factor)) {
            throw new IllegalArgumentException(
                    "native interaction factor must be uniformHook, matrixScratch, uploadElision, redundantState, inputPath or canvasComposite");
        }
        if (Boolean.getBoolean("turboism.uniform-location.shadow")
                || Boolean.getBoolean("turboism.validation.modelUpdateGlCalls")
                || Boolean.getBoolean("turboism.validation.modelUpdateJfr")
                || Boolean.getBoolean("turboism.validation.allocationProfile")) {
            throw new IllegalArgumentException("native interaction throughput requires intrusive profiling off");
        }
        this.fixture = fixture;
        this.state = state;
        this.kind = kind;
    }

    void run() throws Exception {
        StringBuilder report = new StringBuilder("schemaVersion=1\nworkload=native-continuous-mouse-drag\n")
                .append("interaction=")
                .append(kind)
                .append('\n')
                .append("factor=")
                .append(factor)
                .append('\n')
                .append("matrixScratch.comparison=")
                .append(matrixComparison)
                .append('\n')
                .append("matrixScratch.uniformCacheFixedOn=")
                .append(matrixComparison)
                .append('\n')
                .append("matrixScratch.executionCounter=false\n")
                .append("calibration=")
                .append(calibration)
                .append('\n')
                .append(
                        "performanceAccepted=false\nlatencyDefinition=drag-event-to-native-paint-barrier-not-presentation\n")
                .append("geometryChecks=source-all-keyforms-interpolated-calculated-raw-bits\n")
                .append("authoringDriver=native-mouse-not-SDK-replaceGeometry\n");
        if (elision) {
            final java.util.Properties slots = ProbeReflect.systemProperties();
            if (!(slots.get("turboism.upload-elision.predicate") instanceof java.util.function.BiPredicate<?, ?>)
                    || !(slots.get(ELISION_GATE) instanceof java.util.function.Consumer<?>)) {
                throw new IllegalArgumentException(
                        "uploadElision factor requires the skippedFrameUploadElision hook installed");
            }
            report.append("uploadElision.installed=true\n");
        }
        if (stateElision) {
            final java.util.Properties slots = ProbeReflect.systemProperties();
            if (!(slots.get(STATE_CONSULT) instanceof java.lang.invoke.MethodHandle)
                    || !(slots.get(STATE_GATE) instanceof java.util.function.Consumer<?>)) {
                throw new IllegalArgumentException(
                        "redundantState factor requires the redundantStateElision hook installed");
            }
            report.append("stateElision.installed=true\n");
        }
        if (inputPath) {
            final java.util.Properties slots = ProbeReflect.systemProperties();
            if (!(slots.get("turboism.input-path.focus") instanceof java.util.function.Predicate<?>)
                    || !(slots.get(INPUTPATH_GATE) instanceof java.util.function.Consumer<?>)) {
                throw new IllegalArgumentException("inputPath factor requires the inputPathElision hook installed");
            }
            report.append("inputPath.installed=true\n");
        }
        if (composite) {
            final java.util.Properties slots = ProbeReflect.systemProperties();
            if (!(slots.get(COMPOSITE_PREDICATE) instanceof java.util.function.Predicate<?>)
                    || !(slots.get(COMPOSITE_GATE) instanceof java.util.function.Consumer<?>)) {
                throw new IllegalArgumentException(
                        "canvasComposite factor requires the canvasCompositeElision hook installed");
            }
            report.append("canvasComposite.installed=true\n");
        }
        Files.writeString(state.resolve("interaction-benchmark.txt"), report + "status=PREPARING\n");
        try {
            try (PreparationWatchdog preparation = new PreparationWatchdog(state, 30_000L)) {
                preparation.stage("discover");
                edt(
                        () -> {
                            discover();
                            return null;
                        },
                        180);
                preparation.stage("focus");
                acquireFocus();
                prepareCanvas();
                preparation.stage("attach-counter");
                edt(() -> {
                    requireFocus();
                    hook = NarrowUniformTrial.attach(canvas, matrixComparison);
                    return null;
                });
                preparation.stage("scene-inventory");
                report.append("width=")
                        .append(width)
                        .append("\nheight=")
                        .append(height)
                        .append('\n')
                        .append(edt(host::sceneInventory));
                preparation.stage("ready");
            }
            report.append("preparationWatcherStopped=true\n");
            Files.writeString(state.resolve("interaction-benchmark.txt"), report + "status=RUNNING\n");
            boolean[] variants = {false, true, true, false};
            for (int leg = 0; leg < variants.length; leg++) {
                final boolean enabled = variants[leg];
                edt(() -> {
                    // uploadElision/redundantState/inputPath/canvasComposite
                    // legs keep the uniform hook ON (production default,
                    // matching the wheel runs) and toggle only the experiment
                    // gate so the legs differ in a single variable.
                    hook.setEnabled(elision || stateElision || inputPath || composite || enabled);
                    if (elision) setElisionArmed(enabled);
                    if (stateElision) setStateElisionArmed(enabled);
                    if (inputPath) setInputPathArmed(enabled);
                    if (composite) setCompositeArmed(enabled);
                    return null;
                });
                Files.writeString(state.resolve("interaction-progress.txt"), "leg=" + leg + "\nstage=warmup\n");
                gesture(enabled, calibration ? 4 : 24, null, "warmup." + leg + ".");
                Files.writeString(state.resolve("interaction-progress.txt"), "leg=" + leg + "\nstage=measuring\n");
                gesture(enabled, calibration ? 16 : 200, report, "leg." + leg + ".");
                Files.writeString(state.resolve("interaction-benchmark.txt"), report);
            }
            // Every leg must observe the same baseline, moved and restored
            // geometry; for uploadElision legs this is the cross-leg parity
            // evidence (pan: all equal; artmesh: moved/restored equal across
            // OFF and ON legs).
            if (!legBaselineDigests.isEmpty()
                    && (legBaselineDigests.stream().distinct().count() != 1
                            || legMovedDigests.stream().distinct().count() != 1
                            || legRestoredDigests.stream().distinct().count() != 1)) {
                throw new IllegalStateException("geometry digests differ across legs: baselines="
                        + legBaselineDigests + " moved=" + legMovedDigests
                        + " restored=" + legRestoredDigests);
            }
            // The focus owner and the canvas cursor are observable Java-side
            // state the elision must never disturb: identical fingerprints on
            // every leg are a correctness gate, not just telemetry.
            if (!legFocusOwners.isEmpty()
                    && (legFocusOwners.stream().distinct().count() != 1
                            || legCanvasCursors.stream().distinct().count() != 1)) {
                throw new IllegalStateException("focus/cursor state differs across legs: owners=" + legFocusOwners
                        + " cursors=" + legCanvasCursors);
            }
            if (!legWindowDigests.isEmpty()
                    && legWindowDigests.stream().distinct().count() != 1) {
                throw new IllegalStateException("window-level screenshots differ across legs: " + legWindowDigests);
            }
            report.append("crossLegBaselineParity=")
                    .append(legBaselineDigests.stream().distinct().count() == 1)
                    .append('\n')
                    .append("crossLegMovedGeometryParity=")
                    .append(legMovedDigests.stream().distinct().count() == 1)
                    .append('\n')
                    .append("crossLegRestoredGeometryParity=")
                    .append(legRestoredDigests.stream().distinct().count() == 1)
                    .append('\n')
                    .append("crossLegFocusOwnerParity=")
                    .append(legFocusOwners.stream().distinct().count() == 1)
                    .append('\n')
                    .append("crossLegCanvasCursorParity=")
                    .append(legCanvasCursors.stream().distinct().count() == 1)
                    .append('\n')
                    .append("crossLegWindowDigestParity=")
                    .append(legWindowDigests.stream().distinct().count() == 1)
                    .append('\n')
                    .append("status=PASS\n");
        } catch (Throwable failure) {
            report.append("status=FAIL\nerror=").append(failure).append('\n');
            Files.writeString(state.resolve("interaction-benchmark.txt"), report);
            throw failure;
        } finally {
            try {
                release();
                if (host != null)
                    edt(() -> {
                        host.restoreSelection();
                        return null;
                    });
                if (hook != null)
                    edt(() -> {
                        hook.close();
                        return null;
                    });
            } catch (Throwable cleanup) {
                report.append("cleanupError=").append(cleanup).append("\nstatus=FAIL\n");
                throw cleanup;
            } finally {
                Files.writeString(state.resolve("interaction-benchmark.txt"), report);
            }
        }
    }

    private void gesture(boolean enabled, int steps, StringBuilder report, String prefix) throws Exception {
        if (kind.equals("artmesh")) acquireNativeTarget(enabled);
        else startPoint = new Point(width / CENTER_DIVISOR, height / CENTER_DIVISOR);
        drain();
        final var baseline = edt(host::geometry);
        final var cameraBefore = edt(host::camera);
        final var transformBefore = edt(host::cameraTransform);
        final String undoBefore = edt(host::undoState);
        final int undoPosition = edt(host::undoPosition);
        final List<Object> authoringBefore = edt(host::appliedAuthoringEdits);
        final boolean dirtyBefore = edt(host::modified);
        final String beforePixels =
                kind.equals("artmesh") ? edt(() -> hook.capture(canvas).digest()) : "not-required";
        final Map<String, Long> elisionBefore = report != null && elision ? uploadElisionStats() : Map.of();
        final Map<String, Long> stateBefore = report != null && stateElision ? stateElisionStats() : Map.of();
        final Map<String, Long> inputPathBefore = report != null && inputPath ? inputPathStats() : Map.of();
        final Map<String, Long> compositeBefore = report != null && composite ? compositeStats() : Map.of();
        final Map<String, Long> clipMaskBefore = report != null ? clipMaskStats() : Map.of();
        final long[] samples = new long[steps],
                queue = new long[steps],
                handler = new long[steps],
                repaint = new long[steps];
        final long[] started = {0L}, elapsed = {0L}, pressNanos = {0L}, releaseNanos = {0L};
        final List<Map<String, Long>> snapshots = new ArrayList<>();
        final List<Map<String, Long>> modelSnapshots = new ArrayList<>();
        final boolean resourcesEnabled = report != null && Boolean.getBoolean("turboism.validation.resources");
        final BenchmarkResources resources = resourcesEnabled
                ? new BenchmarkResources(
                        canvas.getClass().getClassLoader(),
                        edt(() -> Thread.currentThread().getId()))
                : null;
        try {
            NativeDragSequence.execute(steps, new NativeDragSequence.Driver() {
                @Override
                public void press() throws Exception {
                    final long began = System.nanoTime();
                    edt(() -> {
                        requireFocus();
                        mouse(MouseEvent.MOUSE_MOVED, startPoint.x, startPoint.y, 0, MouseEvent.NOBUTTON);
                        return null;
                    });
                    drain();
                    if (kind.equals("pan")) {
                        edt(() -> {
                            requireFocus();
                            spaceDown = true;
                            canvas.dispatchEvent(new KeyEvent(
                                    canvas,
                                    KeyEvent.KEY_PRESSED,
                                    System.currentTimeMillis(),
                                    0,
                                    KeyEvent.VK_SPACE,
                                    ' '));
                            mouse(MouseEvent.MOUSE_MOVED, startPoint.x, startPoint.y, 0, MouseEvent.NOBUTTON);
                            return null;
                        });
                        drain();
                    }
                    edt(() -> {
                        requireFocus();
                        mouseDown = true;
                        mouse(
                                MouseEvent.MOUSE_PRESSED,
                                startPoint.x,
                                startPoint.y,
                                InputEvent.BUTTON1_DOWN_MASK,
                                MouseEvent.BUTTON1);
                        return null;
                    });
                    drain();
                    if (kind.equals("artmesh"))
                        edt(() -> {
                            host.requireTargetSelected();
                            return null;
                        });
                    if (report == null)
                        Files.writeString(state.resolve("interaction-action-press.txt"), edt(host::actionState));
                    pressNanos[0] = System.nanoTime() - began;
                    snapshots.add(edt(hook::snapshot));
                    modelSnapshots.add(edt(NativeInteractionWorkload::modelStats));
                    if (resources != null) resources.start();
                    started[0] = System.nanoTime();
                }

                @Override
                public void drag(int step) throws Exception {
                    int offset = (step & 1) == 0 ? 8 : 16;
                    final int x = startPoint.x + offset, y = startPoint.y + offset / 2;
                    long beforeFrames = edt(() -> hook.snapshot().getOrDefault("completedDisplayFrames", 0L));
                    final long sent = System.nanoTime();
                    long[] event = edt(() -> {
                        long entered = System.nanoTime();
                        requireFocus();
                        mouse(MouseEvent.MOUSE_DRAGGED, x, y, InputEvent.BUTTON1_DOWN_MASK, MouseEvent.NOBUTTON);
                        return new long[] {entered, System.nanoTime()};
                    });
                    long[] barrier = edt(() ->
                            new long[] {hook.snapshot().getOrDefault("completedDisplayFrames", 0L), System.nanoTime()});
                    long returned = System.nanoTime();
                    if (barrier[0] <= beforeFrames)
                        throw new IllegalStateException("drag event produced no native paint: " + step);
                    samples[step] = returned - sent;
                    queue[step] = event[0] - sent;
                    handler[step] = event[1] - event[0];
                    repaint[step] = barrier[1] - event[1];
                }

                @Override
                public void release() throws Exception {
                    if (report == null)
                        Files.writeString(
                                state.resolve("interaction-action-before-release.txt"), edt(host::actionState));
                    if (started[0] != 0L) {
                        elapsed[0] = System.nanoTime() - started[0];
                        if (resources != null) resources.stop();
                        snapshots.add(edt(hook::snapshot));
                        modelSnapshots.add(edt(NativeInteractionWorkload::modelStats));
                    }
                    final long beforeRelease = System.nanoTime();
                    NativeInteractionWorkload.this.release();
                    releaseNanos[0] = System.nanoTime() - beforeRelease;
                }
            });
            if (snapshots.size() != 2) throw new IllegalStateException("gesture accounting incomplete");
            // Persist the completed timing window before untimed geometry/parity
            // checks: a later capture failure must not erase its hit/invalidation evidence.
            StringBuilder uniformEvidence =
                    new StringBuilder("steps=").append(steps).append('\n');
            snapshots
                    .get(1)
                    .forEach((key, value) -> uniformEvidence
                            .append(key)
                            .append(".before=")
                            .append(snapshots.get(0).getOrDefault(key, 0L))
                            .append('\n')
                            .append(key)
                            .append(".after=")
                            .append(value)
                            .append('\n')
                            .append(key)
                            .append(".delta=")
                            .append(NarrowUniformTrial.delta(snapshots.get(0), snapshots.get(1), key))
                            .append('\n'));
            Files.writeString(state.resolve("interaction-uniform-" + prefix + "txt"), uniformEvidence);
            hook.requireLeg(
                    snapshots.get(0),
                    snapshots.get(1),
                    elision || stateElision || inputPath || composite || enabled,
                    steps);
            final var moved = edt(host::geometry);
            List<Integer> changed = NativeInteractionHost.changed(baseline, moved);
            final var movedCamera = edt(host::camera);
            final String movedPixels =
                    kind.equals("artmesh") ? edt(() -> hook.capture(canvas).digest()) : "not-required";
            Files.writeString(
                    state.resolve("interaction-state-check.txt"),
                    "interaction=" + kind
                            + "\nchangedMeshes=" + changed + "\ntargetIndex=" + host.targetIndex()
                            + "\nundoBefore=" + undoPosition + "\nundoAfter=" + edt(host::undoPosition)
                            + "\nvisiblePixelsChanged=" + !beforePixels.equals(movedPixels)
                            + "\nwholeMeshChanged="
                            + (kind.equals("artmesh")
                                    && NativeInteractionHost.wholeMeshChanged(baseline, moved, host.targetIndex()))
                            + "\nauthoringBefore=" + authoringBefore.size() + "\nauthoringAfter="
                            + edt(host::appliedAuthoringEdits).size()
                            + "\n" + edt(host::actionState));
            if (report != null) verifyPixelsAtCurrentState(prefix + "moved");
            String restoredDigest = null;
            if (kind.equals("pan")) {
                if (cameraBefore.equals(movedCamera)
                        || !changed.isEmpty()
                        || !undoBefore.equals(edt(host::undoState))
                        || dirtyBefore != edt(host::modified)) {
                    throw new IllegalStateException("pan did not exclusively change camera: changedMeshes=" + changed);
                }
                edt(() -> {
                    host.restoreCamera(cameraBefore, transformBefore);
                    return null;
                });
                drain();
                final var restored = edt(host::geometry);
                if (!cameraBefore.equals(edt(host::camera))
                        || !NativeInteractionHost.changed(baseline, restored).isEmpty()) {
                    throw new IllegalStateException("pan restoration mismatch");
                }
                if (report != null) {
                    restoredDigest = geometryDigest(restored);
                    report.append(prefix)
                            .append("restoredGeometryDigest=")
                            .append(restoredDigest)
                            .append('\n');
                }
            } else {
                final List<Object> authoringAfter = edt(host::appliedAuthoringEdits);
                if (!changed.equals(List.of(host.targetIndex()))
                        || !cameraBefore.equals(movedCamera)
                        || !NativeInteractionHost.wholeMeshChanged(baseline, moved, host.targetIndex())
                        || beforePixels.equals(movedPixels)
                        || authoringAfter.size() != authoringBefore.size() + 1
                        || !authoringAfter.subList(0, authoringBefore.size()).equals(authoringBefore)) {
                    throw new IllegalStateException("not a single-ArtMesh authoring drag: changedMeshes=" + changed
                            + " target=" + host.targetIndex() + " undoBefore=" + undoPosition + " undoAfter="
                            + edt(host::undoPosition));
                }
                edt(() -> {
                    host.undo();
                    return null;
                });
                drain();
                if (!NativeInteractionHost.changed(baseline, edt(host::geometry))
                        .isEmpty()) throw new IllegalStateException("Undo geometry mismatch");
                edt(() -> {
                    host.redo();
                    return null;
                });
                drain();
                if (!NativeInteractionHost.changed(moved, edt(host::geometry)).isEmpty())
                    throw new IllegalStateException("Redo geometry mismatch");
                edt(() -> {
                    host.undo();
                    return null;
                });
                drain();
                final List<Integer> remainingChanges = NativeInteractionHost.changed(baseline, edt(host::geometry));
                final List<Object> remainingEdits = edt(host::appliedAuthoringEdits);
                final boolean dirtyAfterUndo = edt(host::modified);
                Files.writeString(
                        state.resolve("interaction-undo-check.txt"),
                        "remainingGeometryChanges=" + remainingChanges
                                + "\nappliedAuthoringEditsRestored=" + remainingEdits.equals(authoringBefore)
                                + "\nmodifiedBefore=" + dirtyBefore + "\nmodifiedAfterNativeUndo=" + dirtyAfterUndo
                                + "\n");
                if (!remainingChanges.isEmpty() || !remainingEdits.equals(authoringBefore)) {
                    throw new IllegalStateException("final native Undo did not restore geometry/history");
                }
                if (report != null) {
                    restoredDigest = geometryDigest(edt(host::geometry));
                    report.append(prefix)
                            .append("restoredGeometryDigest=")
                            .append(restoredDigest)
                            .append('\n');
                }
                // Native undo can keep the document's sticky modified-after-saving flag.
                // Compare ON to the observed OFF behavior, never clear that flag ourselves.
                if (!enabled) {
                    Boolean previous = nativeUndoDirtyPolicy.putIfAbsent(dirtyBefore, dirtyAfterUndo);
                    if (previous != null && previous != dirtyAfterUndo)
                        throw new IllegalStateException("native Undo dirty behavior unstable");
                } else if (!java.util.Objects.equals(nativeUndoDirtyPolicy.get(dirtyBefore), dirtyAfterUndo)) {
                    throw new IllegalStateException("cached Undo dirty behavior differs from native control");
                }
                if (report != null)
                    report.append(prefix)
                            .append("modifiedBefore=")
                            .append(dirtyBefore)
                            .append('\n')
                            .append(prefix)
                            .append("modifiedAfterNativeUndo=")
                            .append(dirtyAfterUndo)
                            .append('\n')
                            .append(prefix)
                            .append("modifiedFlagMatchesNative=true\n");
            }
            if (report != null) {
                verifyPixelsAtCurrentState(prefix + "restored");
                edt(() -> {
                    hook.setEnabled(elision || stateElision || inputPath || composite || enabled);
                    return null;
                });
                long[] sorted = samples.clone();
                Arrays.sort(sorted);
                long total = Arrays.stream(samples).sum();
                long frames = NarrowUniformTrial.delta(snapshots.get(0), snapshots.get(1), "completedDisplayFrames");
                report.append(prefix)
                        .append("enabled=")
                        .append(enabled)
                        .append('\n')
                        .append(prefix)
                        .append("variant=")
                        .append(
                                elision
                                        ? (enabled ? "upload-elision-on" : "upload-elision-off")
                                        : stateElision
                                                ? (enabled ? "state-elision-on" : "state-elision-off")
                                                : inputPath
                                                        ? (enabled ? "input-path-on" : "input-path-off")
                                                        : composite
                                                                ? (enabled
                                                                        ? "canvas-composite-on"
                                                                        : "canvas-composite-off")
                                                                : matrixComparison
                                                                        ? (enabled
                                                                                ? "locations-and-matrix-scratch"
                                                                                : "locations-only")
                                                                        : (enabled ? "narrow-locations" : "native"))
                        .append('\n')
                        .append(prefix)
                        .append("samples=")
                        .append(steps)
                        .append('\n')
                        .append(prefix)
                        .append("elapsedNanos=")
                        .append(elapsed[0])
                        .append('\n')
                        .append(prefix)
                        .append("meanNanos=")
                        .append(total / steps)
                        .append('\n')
                        .append(prefix)
                        .append("meanQueueNanos=")
                        .append(Arrays.stream(queue).sum() / steps)
                        .append('\n')
                        .append(prefix)
                        .append("meanHandlerNanos=")
                        .append(Arrays.stream(handler).sum() / steps)
                        .append('\n')
                        .append(prefix)
                        .append("meanRepaintBarrierNanos=")
                        .append(Arrays.stream(repaint).sum() / steps)
                        .append('\n')
                        .append(prefix)
                        .append("p95Nanos=")
                        .append(CanvasWheelWorkload.percentile(sorted, .95))
                        .append('\n')
                        .append(prefix)
                        .append("p99Nanos=")
                        .append(CanvasWheelWorkload.percentile(sorted, .99))
                        .append('\n')
                        .append(prefix)
                        .append("pressNanos=")
                        .append(pressNanos[0])
                        .append('\n')
                        .append(prefix)
                        .append("releaseNanos=")
                        .append(releaseNanos[0])
                        .append('\n')
                        .append(prefix)
                        .append("completedDisplayFrames=")
                        .append(frames)
                        .append('\n')
                        .append(prefix)
                        .append("renderFramesPerSecond=")
                        .append(frames * 1e9 / elapsed[0])
                        .append('\n')
                        .append(prefix)
                        .append("rawNanos=")
                        .append(Arrays.toString(samples))
                        .append('\n')
                        .append(prefix)
                        .append("changedMeshes=")
                        .append(changed)
                        .append('\n')
                        .append(prefix)
                        .append("changedMeshCount=")
                        .append(changed.size())
                        .append('\n')
                        .append(prefix)
                        .append("geometryRestored=true\n")
                        .append(prefix)
                        .append("movedStatePixelParity=true\n")
                        .append(prefix)
                        .append("restoredStatePixelParity=true\n")
                        .append(prefix)
                        .append("canvasPixelParity=true\n");
                // Measurement-only mask/group counters, reported next to the leg's
                // renderFramesPerSecond keys. Counter keys are leg deltas; the gauge
                // (active) reports the absolute reading, and the per-rendered-frame
                // values normalise the mask cost without post-processing.
                final Map<String, Long> clipMaskAfter = clipMaskStats();
                for (String key : clipMaskAfter.keySet().stream().sorted().toList()) {
                    report.append(prefix)
                            .append("clipMask.")
                            .append(key)
                            .append('=')
                            .append(
                                    key.equals("active")
                                            ? clipMaskAfter.get(key)
                                            : clipMaskAfter.get(key) - clipMaskBefore.getOrDefault(key, 0L))
                            .append('\n');
                }
                final long clipMaskFrames =
                        clipMaskAfter.getOrDefault("frames", 0L) - clipMaskBefore.getOrDefault("frames", 0L);
                if (clipMaskFrames > 0L) {
                    report.append(prefix)
                            .append("clipMask.maskPassesPerRenderedFrame=")
                            .append((double) (clipMaskAfter.getOrDefault("maskPasses", 0L)
                                            - clipMaskBefore.getOrDefault("maskPasses", 0L))
                                    / clipMaskFrames)
                            .append('\n')
                            .append(prefix)
                            .append("clipMask.maskPathNanosPerRenderedFrame=")
                            .append((double) (clipMaskAfter.getOrDefault("maskPathNanos", 0L)
                                            - clipMaskBefore.getOrDefault("maskPathNanos", 0L))
                                    / clipMaskFrames)
                            .append('\n')
                            .append(prefix)
                            .append("clipMask.groupPassesPerRenderedFrame=")
                            .append((double) (clipMaskAfter.getOrDefault("groupPasses", 0L)
                                            - clipMaskBefore.getOrDefault("groupPasses", 0L))
                                    / clipMaskFrames)
                            .append('\n');
                }
                if (kind.equals("artmesh"))
                    report.append(prefix)
                            .append("targetId=")
                            .append(edt(host::targetId))
                            .append('\n')
                            .append(prefix)
                            .append("nativeUndoRedoRestored=true\n")
                            .append(prefix)
                            .append("allTargetVerticesMoved=true\n");
                for (var value : snapshots.get(1).entrySet())
                    report.append(prefix)
                            .append("uniformHook.")
                            .append(value.getKey())
                            .append('=')
                            .append(value.getValue() - snapshots.get(0).getOrDefault(value.getKey(), 0L))
                            .append('\n');
                for (var value : modelSnapshots.get(1).entrySet())
                    report.append(prefix)
                            .append("modelUpdate.")
                            .append(value.getKey())
                            .append('=')
                            .append(value.getValue() - modelSnapshots.get(0).getOrDefault(value.getKey(), 0L))
                            .append('\n');
                if (elision) {
                    // Counters report the leg delta; gauges and high-water
                    // marks report the absolute reading (see CanvasWheelWorkload).
                    final java.util.Set<String> elisionGauges = java.util.Set.of(
                            "entries", "capacity", "peakEntries", "snapshotBytes", "snapshotBytesPeak", "mode");
                    final Map<String, Long> elisionAfter = uploadElisionStats();
                    for (String key : elisionAfter.keySet().stream().sorted().toList()) {
                        if (key.equals("armed")) continue;
                        report.append(prefix)
                                .append("uploadElision.")
                                .append(key)
                                .append('=')
                                .append(
                                        elisionGauges.contains(key)
                                                ? elisionAfter.get(key)
                                                : elisionAfter.get(key) - elisionBefore.getOrDefault(key, 0L))
                                .append('\n');
                    }
                }
                if (stateElision) {
                    final java.util.Set<String> stateGauges = java.util.Set.of("entries", "contexts", "mode");
                    final Map<String, Long> stateAfter = stateElisionStats();
                    for (String key : stateAfter.keySet().stream().sorted().toList()) {
                        if (key.equals("armed")) continue;
                        report.append(prefix)
                                .append("stateElision.")
                                .append(key)
                                .append('=')
                                .append(
                                        stateGauges.contains(key)
                                                ? stateAfter.get(key)
                                                : stateAfter.get(key) - stateBefore.getOrDefault(key, 0L))
                                .append('\n');
                    }
                }
                if (inputPath) {
                    final Map<String, Long> inputPathAfter = inputPathStats();
                    for (String key : inputPathAfter.keySet().stream().sorted().toList()) {
                        if (key.equals("armed")) continue;
                        report.append(prefix)
                                .append("inputPath.")
                                .append(key)
                                .append('=')
                                .append(inputPathAfter.get(key) - inputPathBefore.getOrDefault(key, 0L))
                                .append('\n');
                    }
                }
                if (composite) {
                    final Map<String, Long> compositeAfter = compositeStats();
                    for (String key : compositeAfter.keySet().stream().sorted().toList()) {
                        if (key.equals("armed")) continue;
                        report.append(prefix)
                                .append("canvasComposite.")
                                .append(key)
                                .append('=')
                                .append(compositeAfter.get(key) - compositeBefore.getOrDefault(key, 0L))
                                .append('\n');
                    }
                }
                final String legFocusOwner = edt(NativeInteractionWorkload::focusOwnerFingerprint);
                final String legCanvasCursor = edt(this::canvasCursorFingerprint);
                legFocusOwners.add(legFocusOwner);
                legCanvasCursors.add(legCanvasCursor);
                report.append(prefix)
                        .append("focusOwner=")
                        .append(legFocusOwner)
                        .append('\n')
                        .append(prefix)
                        .append("canvasCursor=")
                        .append(legCanvasCursor)
                        .append('\n');
                // Window-level parity: geometry/pixel digests do not observe
                // the on-screen composite. Capture the canvas parent region
                // via Robot; fall back to an offscreen paint render when
                // Robot is unavailable — paint proves the Swing paint
                // result but cannot see the real screen blit.
                final String[] windowShot = edt(this::windowSnapshot);
                legWindowDigests.add(windowShot[0]);
                report.append(prefix)
                        .append("windowDigest=")
                        .append(windowShot[0])
                        .append('\n')
                        .append(prefix)
                        .append("windowDigestMethod=")
                        .append(windowShot[1])
                        .append('\n')
                        .append(prefix)
                        .append("windowDistinctColors=")
                        .append(windowShot[2])
                        .append('\n');
                final String baselineDigest = geometryDigest(baseline);
                final String movedDigest = geometryDigest(moved);
                report.append(prefix)
                        .append("geometryDigest=")
                        .append(baselineDigest)
                        .append('\n')
                        .append(prefix)
                        .append("movedGeometryDigest=")
                        .append(movedDigest)
                        .append('\n');
                legBaselineDigests.add(baselineDigest);
                legMovedDigests.add(movedDigest);
                legRestoredDigests.add(
                        java.util.Objects.requireNonNull(restoredDigest, "restored digest missing for " + kind));
                if (resources != null)
                    resources
                            .snapshot()
                            .forEach((key, value) -> report.append(prefix)
                                    .append("resources.")
                                    .append(key)
                                    .append('=')
                                    .append(value)
                                    .append('\n'));
            }
        } finally {
            if (resources != null) resources.close();
        }
    }

    /** Triangle coverage alone is not an opaque-texture hit; let the native picker decide. */
    private void acquireNativeTarget(boolean enabled) throws Exception {
        edt(() -> {
            hook.setEnabled(true);
            return null;
        });
        List<Point> candidates = edt(host::candidatePoints);
        int attempts = 0;
        boolean selected = false;
        try {
            for (Point point : candidates) {
                startPoint = point;
                attempts++;
                edt(() -> {
                    host.clearSelection();
                    return null;
                });
                drain();
                edt(() -> {
                    requireFocus();
                    mouse(MouseEvent.MOUSE_MOVED, point.x, point.y, 0, MouseEvent.NOBUTTON);
                    mouseDown = true;
                    mouse(MouseEvent.MOUSE_PRESSED, point.x, point.y, InputEvent.BUTTON1_DOWN_MASK, MouseEvent.BUTTON1);
                    return null;
                });
                release();
                edt(() -> {
                    mouse(MouseEvent.MOUSE_CLICKED, point.x, point.y, 0, MouseEvent.BUTTON1);
                    return null;
                });
                drain();
                if (edt(() -> host.adoptSelectedTarget() && host.clearsVertexHandles(point))) {
                    selected = true;
                    break;
                }
            }
            Files.writeString(
                    state.resolve("interaction-target.txt"),
                    "nativePickAttempts=" + attempts + "\nselected=" + selected + "\npoint=" + startPoint + "\n");
            if (!selected) throw new IllegalStateException("native picker found no editable single-ArtMesh target");
            Thread.sleep(HANDLE_TRANSITION_MILLIS);
        } finally {
            edt(() -> {
                hook.setEnabled(elision || stateElision || inputPath || composite || enabled);
                return null;
            });
        }
    }

    private record ParityCapture(FrameReadback image, String before, String after) {}

    private String parityState() throws Exception {
        return "camera=" + host.camera() + "\nundo=" + host.undoState() + "\nmodified=" + host.modified() + "\n"
                + host.actionState();
    }

    private ParityCapture captureParity(boolean enabled) throws Exception {
        hook.setEnabled(enabled);
        String before = parityState();
        FrameReadback image = hook.capture(canvas);
        return new ParityCapture(image, before, parityState());
    }

    private void verifyPixelsAtCurrentState(String label) throws Exception {
        // One EDT turn prevents queued hover/action transitions between the controls.
        // It does not disable input processing or alter any measured drag event.
        // The handle transition needs both elapsed time and native repaint events outside the timed drag.
        if (MESH_DRAG.equals(kind)) {
            final long repaintIntervalMillis = 30L;
            for (long elapsed = 0; elapsed < HANDLE_TRANSITION_MILLIS; elapsed += repaintIntervalMillis) {
                edt(() -> hook.capture(canvas));
                Thread.sleep(repaintIntervalMillis);
            }
        }
        final List<ParityCapture> captures = NativeParitySequence.capture(this::captureParity);
        final ParityCapture original = captures.get(0),
                repeat = captures.get(1),
                cached = captures.get(2),
                restored = captures.get(3);
        StringBuilder diagnostics = new StringBuilder("label=").append(label).append('\n');
        int index = 0;
        boolean sameState = true;
        for (ParityCapture capture : captures) {
            diagnostics
                    .append("capture=")
                    .append(index++)
                    .append("\nbefore:\n")
                    .append(capture.before())
                    .append("after:\n")
                    .append(capture.after())
                    .append("digest=")
                    .append(capture.image().digest())
                    .append('\n');
            sameState &= original.before().equals(capture.before())
                    && capture.before().equals(capture.after());
        }
        diagnostics
                .append("sameEdtTurn=true\nstateUnchanged=")
                .append(sameState)
                .append('\n');
        diagnostics
                .append("comparison=native-native\n")
                .append(original.image().difference(repeat.image()))
                .append("comparison=native-cached\n")
                .append(repeat.image().difference(cached.image()))
                .append("comparison=cached-native\n")
                .append(cached.image().difference(restored.image()));
        Files.writeString(state.resolve("parity-" + label + ".txt"), diagnostics);
        if (!sameState) throw new IllegalStateException("native state changed during parity capture: " + label);
        if (!original.image().samePixels(repeat.image()))
            throw new IllegalStateException("native same-state pixels are unstable: " + label);
        if (!repeat.image().samePixels(cached.image()) || !cached.image().samePixels(restored.image())) {
            throw new IllegalStateException("interaction pixel parity failed: " + label);
        }
    }

    private void release() throws Exception {
        try {
            if (mouseDown) {
                mouseDown = false;
                edt(() -> {
                    host.check();
                    mouse(MouseEvent.MOUSE_RELEASED, lastX, lastY, 0, MouseEvent.BUTTON1);
                    return null;
                });
                drain();
            }
        } finally {
            if (spaceDown) {
                spaceDown = false;
                edt(() -> {
                    host.check();
                    canvas.dispatchEvent(new KeyEvent(
                            canvas, KeyEvent.KEY_RELEASED, System.currentTimeMillis(), 0, KeyEvent.VK_SPACE, ' '));
                    return null;
                });
                drain();
            }
        }
    }

    private void mouse(int id, int x, int y, int modifiers, int button) throws Exception {
        host.check();
        if (x < 0 || y < 0 || x >= width || y >= height) throw new IllegalArgumentException("gesture left canvas");
        Point origin = canvas.getLocationOnScreen();
        lastX = x;
        lastY = y;
        canvas.dispatchEvent(new MouseEvent(
                canvas,
                id,
                System.currentTimeMillis(),
                modifiers,
                x,
                y,
                origin.x + x,
                origin.y + y,
                id == MouseEvent.MOUSE_PRESSED || id == MouseEvent.MOUSE_RELEASED || id == MouseEvent.MOUSE_CLICKED
                        ? 1
                        : 0,
                false,
                button));
    }

    private void acquireFocus() throws Exception {
        var acquisition = NativeInteractionFocus.acquire(
                new NativeInteractionFocus.Driver() {
                    @Override
                    public NativeInteractionFocus.State observe() throws Exception {
                        return edt(() -> {
                            host.check();
                            return NativeInteractionFocus.observe(canvas, window);
                        });
                    }

                    @Override
                    public void requestWindow() throws Exception {
                        edt(() -> {
                            host.check();
                            window.toFront();
                            window.requestFocus();
                            return null;
                        });
                    }

                    @Override
                    public boolean requestCanvas() throws Exception {
                        return edt(() -> {
                            host.check();
                            // Record the actual AWT result; a focus change between turns
                            // is caught by the following ownership observation.
                            return canvas.requestFocusInWindow();
                        });
                    }

                    @Override
                    public void pause() throws InterruptedException {
                        Thread.sleep(50L);
                    }

                    @Override
                    public long nanoTime() {
                        return System.nanoTime();
                    }
                },
                TimeUnit.SECONDS.toNanos(3L));
        focusPreparation = acquisition.diagnostics();
        if (!acquisition.acquired()) {
            throw NativeInteractionFocus.refused(state, focusPreparation, acquisition.last());
        }
        Files.writeString(state.resolve("interaction-focus.txt"), focusPreparation);
    }

    private void requireFocus() throws Exception {
        host.check();
        // No diagnostic allocation, counters or I/O on successful timed events.
        if (!NativeInteractionFocus.owns(canvas, window)) {
            throw NativeInteractionFocus.refused(
                    state, focusPreparation, NativeInteractionFocus.observe(canvas, window));
        }
    }

    private void discover() throws Exception {
        List<Frame> matching = new ArrayList<>();
        for (Window w : Window.getWindows())
            if (w instanceof Frame frame
                    && frame.isShowing()
                    && frame.getTitle().contains(fixture)) matching.add(frame);
        if (matching.size() != 1) throw new IllegalStateException("task window count=" + matching.size());
        window = matching.get(0);
        List<JComponent> canvases = new ArrayList<>();
        collect(window, canvases, 0);
        if (canvases.size() != 1) throw new IllegalStateException("task GLJPanel count=" + canvases.size());
        canvas = canvases.get(0);
        bindCanvas();
    }
    /** The first hover can resize the canvas. Freeze the measurement dimensions after Cubism processes that event. */
    private void prepareCanvas() throws Exception {
        edt(() -> {
            requireFocus();
            mouse(
                    MouseEvent.MOUSE_MOVED,
                    width / CENTER_DIVISOR,
                    height / CENTER_DIVISOR,
                    NO_MODIFIERS,
                    MouseEvent.NOBUTTON);
            return null;
        });
        drain();
        edt(() -> {
            bindCanvas();
            final String zoom = System.getProperty(MESH_ZOOM_PROPERTY);
            if (MESH_DRAG.equals(kind) && zoom != null) {
                final float meshPickZoom = Float.parseFloat(zoom);
                if (!Float.isFinite(meshPickZoom) || meshPickZoom <= MIN_ZOOM)
                    throw new IllegalArgumentException(INVALID_ZOOM);
                final var camera = host.camera();
                host.restoreCamera(new NativeInteractionHost.Camera(
                        camera.scale() * meshPickZoom, camera.x(), camera.y(), camera.z()));
            }
            return null;
        });
    }

    private void bindCanvas() throws Exception {
        width = canvas.getWidth();
        height = canvas.getHeight();
        if (width < MIN_CANVAS_SIZE || height < MIN_CANVAS_SIZE || SwingUtilities.getWindowAncestor(canvas) != window) {
            throw new IllegalStateException(INVALID_CANVAS);
        }
        host = new NativeInteractionHost(fixture, window, canvas);
    }

    private static void collect(Component component, List<JComponent> found, int depth) {
        if (depth > 32) throw new IllegalStateException("component tree too deep");
        if (!component.isShowing()) return;
        if (component.getClass().getName().equals("com.jogamp.opengl.awt.GLJPanel")
                && component instanceof JComponent c) found.add(c);
        if (component instanceof Container container)
            for (Component child : container.getComponents()) collect(child, found, depth + 1);
    }

    private static Map<String, Long> modelStats() {
        Object slot = ProbeReflect.systemProperties().get("turboism.model-update-skip.stats");
        if (!(slot instanceof java.util.function.Supplier<?> supplier)
                || !(supplier.get() instanceof Map<?, ?> values)) {
            throw new IllegalStateException("model-update counters missing");
        }
        Map<String, Long> result = new java.util.LinkedHashMap<>();
        values.forEach((key, value) -> {
            if (key instanceof String name && value instanceof Number n) result.put(name, n.longValue());
        });
        return result;
    }
    /** Arms/disarms the upload-elision bridge for the current leg. */
    private static void setElisionArmed(final boolean enabled) {
        final Object gate = ProbeReflect.systemProperties().get(ELISION_GATE);
        if (enabled && !(gate instanceof java.util.function.Consumer)) {
            throw new IllegalStateException("upload elision gate absent");
        }
        if (gate instanceof java.util.function.Consumer consumer) {
            consumer.accept(enabled);
        }
    }

    /** Arms/disarms the redundant-state elision bridge for the current leg. */
    private static void setStateElisionArmed(final boolean enabled) {
        final Object gate = ProbeReflect.systemProperties().get(STATE_GATE);
        if (enabled && !(gate instanceof java.util.function.Consumer)) {
            throw new IllegalStateException("state elision gate absent");
        }
        if (gate instanceof java.util.function.Consumer consumer) {
            consumer.accept(enabled);
        }
    }

    private static Map<String, Long> stateElisionStats() {
        final Object callback = ProbeReflect.systemProperties().get(STATE_STATS);
        if (!(callback instanceof java.util.function.Supplier<?> supplier)
                || !(supplier.get() instanceof Map<?, ?> raw)) {
            return Map.of();
        }
        final Map<String, Long> result = new java.util.LinkedHashMap<>();
        raw.forEach((k, v) -> {
            if (k instanceof String key && v instanceof Number value) {
                result.put(key, value.longValue());
            }
        });
        return result;
    }

    private static Map<String, Long> uploadElisionStats() {
        final Object callback = ProbeReflect.systemProperties().get(ELISION_STATS);
        if (!(callback instanceof java.util.function.Supplier<?> supplier)
                || !(supplier.get() instanceof Map<?, ?> raw)) {
            return Map.of();
        }
        final Map<String, Long> result = new java.util.LinkedHashMap<>();
        raw.forEach((k, v) -> {
            if (k instanceof String key && v instanceof Number value) {
                result.put(key, value.longValue());
            }
        });
        return result;
    }

    /** Arms/disarms the input-path elision bridge for the current leg. */
    private static void setInputPathArmed(final boolean enabled) {
        final Object gate = ProbeReflect.systemProperties().get(INPUTPATH_GATE);
        if (enabled && !(gate instanceof java.util.function.Consumer)) {
            throw new IllegalStateException("input path elision gate absent");
        }
        if (gate instanceof java.util.function.Consumer consumer) {
            consumer.accept(enabled);
        }
    }

    private static Map<String, Long> inputPathStats() {
        final Object callback = ProbeReflect.systemProperties().get(INPUTPATH_STATS);
        if (!(callback instanceof java.util.function.Supplier<?> supplier)
                || !(supplier.get() instanceof Map<?, ?> raw)) {
            return Map.of();
        }
        final Map<String, Long> result = new java.util.LinkedHashMap<>();
        raw.forEach((k, v) -> {
            if (k instanceof String key && v instanceof Number value) {
                result.put(key, value.longValue());
            }
        });
        return result;
    }

    /** Arms/disarms the canvas-composite elision bridge for the current leg. */
    private static void setCompositeArmed(final boolean enabled) {
        final Object gate = ProbeReflect.systemProperties().get(COMPOSITE_GATE);
        if (enabled && !(gate instanceof java.util.function.Consumer)) {
            throw new IllegalStateException("canvas composite elision gate absent");
        }
        if (gate instanceof java.util.function.Consumer consumer) {
            consumer.accept(enabled);
        }
    }

    private static Map<String, Long> clipMaskStats() {
        final Object callback = ProbeReflect.systemProperties().get(CLIPMASK_STATS);
        if (!(callback instanceof java.util.function.Supplier<?> supplier)
                || !(supplier.get() instanceof Map<?, ?> raw)) {
            return Map.of();
        }
        final Map<String, Long> result = new java.util.LinkedHashMap<>();
        raw.forEach((k, v) -> {
            if (k instanceof String key && v instanceof Number value) {
                result.put(key, value.longValue());
            }
        });
        return result;
    }

    private static Map<String, Long> compositeStats() {
        final Object callback = ProbeReflect.systemProperties().get(COMPOSITE_STATS);
        if (!(callback instanceof java.util.function.Supplier<?> supplier)
                || !(supplier.get() instanceof Map<?, ?> raw)) {
            return Map.of();
        }
        final Map<String, Long> result = new java.util.LinkedHashMap<>();
        raw.forEach((k, v) -> {
            if (k instanceof String key && v instanceof Number value) {
                result.put(key, value.longValue());
            }
        });
        return result;
    }

    /**
     * Window-level screenshot of the canvas and its parent region. Returns
     * {@code {digest, method, distinctColors}}: {@code robot} captures real
     * on-screen pixels (preferred — proves the Wine/GDI composite result);
     * when Robot is unavailable the fallback re-renders the canvas parent
     * tree via {@code paint} (proves the Swing paint result but cannot
     * observe the actual screen blit).
     */
    private String[] windowSnapshot() {
        final Component parent = canvas.getParent() != null ? canvas.getParent() : canvas;
        if (Boolean.getBoolean(ISOLATED_DESKTOP)) return paintSnapshot(parent);
        try {
            final java.awt.Rectangle bounds = new java.awt.Rectangle(parent.getLocationOnScreen(), parent.getSize());
            final java.awt.image.BufferedImage image = new java.awt.Robot().createScreenCapture(bounds);
            return imageResult(image, "robot");
        } catch (java.awt.AWTException | SecurityException robotFailure) {
            return paintSnapshot(parent);
        }
    }

    /** Isolated desktops can expose unrelated windows to Robot. Only certify Swing output in that environment. */
    private static String[] paintSnapshot(Component parent) {
        final int w = Math.max(1, parent.getWidth());
        final int h = Math.max(1, parent.getHeight());
        final java.awt.image.BufferedImage image =
                new java.awt.image.BufferedImage(w, h, java.awt.image.BufferedImage.TYPE_INT_RGB);
        final java.awt.Graphics2D g = image.createGraphics();
        try {
            g.setClip(0, 0, w, h);
            parent.paint(g);
        } finally {
            g.dispose();
        }
        return imageResult(image, PAINT_METHOD);
    }

    private static String[] imageResult(final java.awt.image.BufferedImage image, final String method) {
        try {
            final java.security.MessageDigest digest = java.security.MessageDigest.getInstance("SHA-256");
            final java.util.HashSet<Integer> colors = new java.util.HashSet<>();
            final int[] row = new int[image.getWidth()];
            for (int y = 0; y < image.getHeight(); y++) {
                image.getRGB(0, y, image.getWidth(), 1, row, 0, image.getWidth());
                for (int px : row) {
                    colors.add(px);
                    digest.update((byte) (px >>> 16));
                    digest.update((byte) (px >>> 8));
                    digest.update((byte) px);
                }
            }
            return new String[] {
                java.util.HexFormat.of().formatHex(digest.digest()), method, Integer.toString(colors.size())
            };
        } catch (java.security.NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }

    /** Stable fingerprint of the Java-side focus owner (class + identity). */
    private static String focusOwnerFingerprint() {
        final Component owner =
                KeyboardFocusManager.getCurrentKeyboardFocusManager().getFocusOwner();
        return owner == null ? "none" : owner.getClass().getName() + "@" + System.identityHashCode(owner);
    }

    /** Stable fingerprint of the canvas cursor instance. */
    private String canvasCursorFingerprint() {
        final java.awt.Cursor cursor = canvas.getCursor();
        return cursor == null
                ? "none"
                : cursor.getClass().getName() + "@" + System.identityHashCode(cursor) + ":" + cursor.getType();
    }

    /** Stable digest over every raw float bit of a Geometry snapshot. */
    private static String geometryDigest(final NativeInteractionHost.Geometry geometry) {
        try {
            final var digest = java.security.MessageDigest.getInstance("SHA-256");
            final byte[] word = new byte[4];
            final java.util.function.Consumer<float[]> feed = array -> {
                for (final float value : array) {
                    final int bits = Float.floatToRawIntBits(value);
                    word[0] = (byte) bits;
                    word[1] = (byte) (bits >>> 8);
                    word[2] = (byte) (bits >>> 16);
                    word[3] = (byte) (bits >>> 24);
                    digest.update(word);
                }
            };
            geometry.interpolated().forEach(feed::accept);
            geometry.source().forEach(feed::accept);
            geometry.calculated().forEach(feed::accept);
            geometry.keyforms().forEach(list -> list.forEach(feed::accept));
            return java.util.HexFormat.of().formatHex(digest.digest());
        } catch (final java.security.NoSuchAlgorithmException unavailable) {
            throw new IllegalStateException(unavailable);
        }
    }

    private static void drain() throws Exception {
        edt(() -> null);
    }

    private static <T> T edt(Callable<T> action) throws Exception {
        return edt(action, 10L);
    }

    private static <T> T edt(Callable<T> action, long seconds) throws Exception {
        FutureTask<T> task = new FutureTask<>(action);
        EventQueue.invokeLater(task);
        try {
            return task.get(seconds, TimeUnit.SECONDS);
        } catch (Exception failure) {
            task.cancel(false);
            throw failure;
        }
    }
}
