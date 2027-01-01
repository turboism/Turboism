package dev.turboism.plugin.mcp.domain.visual;

import static dev.turboism.plugin.mcp.domain.visual.McpPoseGridDomain.*;
import static dev.turboism.plugin.mcp.domain.visual.McpPoseGridSupport.*;

import dev.turboism.plugin.mcp.geometry.McpRenderGeometry;
import dev.turboism.plugin.mcp.geometry.head3d.McpHead3dRenderer;
import dev.turboism.plugin.mcp.geometry.pose.McpSoftwarePoseEvaluator;
import dev.turboism.plugin.mcp.geometry.raster.McpMeshRasterizer;
import dev.turboism.plugin.mcp.geometry.raster.McpRasterInspectTypes;
import dev.turboism.plugin.mcp.transport.McpJobEvent;
import dev.turboism.plugin.mcp.transport.McpRequestRegistry;
import dev.turboism.sdk.json.Json;
import dev.turboism.sdk.plugin.Registration;
import java.awt.image.BufferedImage;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.*;
import java.util.concurrent.CancellationException;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;

/**
 * Detached read-only pose inspection: captures one immutable model snapshot on the UI thread,
 * evaluates requested poses off-thread in software, and rasterizes frames without mutating live
 * parameters, opening authoring transactions, or adding Undo entries.
 */

/** Internal scan execution engine backing {@link McpPoseGridDomain}. */
final class McpPoseGridRunner {

    private final McpPoseGridDomain domain;

    McpPoseGridRunner(final McpPoseGridDomain domain) {
        this.domain = domain;
    }

    CapturedScan captureSnapshot(PreparedScan prepared) {
        try {
            var snapshot = McpSoftwarePoseEvaluator.captureSnapshot(
                    domain.cubism(),
                    domain.render(),
                    prepared.args().get("expectedState"),
                    requestedBindingParameterIds(prepared),
                    prepared.framing().includeHidden());
            return new CapturedScan(prepared, snapshot, null);
        } catch (RuntimeException failure) {
            return new CapturedScan(prepared, null, failure);
        }
    }

    private static Set<String> requestedBindingParameterIds(final PreparedScan prepared) {
        if (prepared.inspection() == null) {
            return Set.of();
        }
        final Map<String, Object> args = prepared.args();
        final Set<String> ids = new LinkedHashSet<>(2);
        if (args.get(McpInterpolationSchemas.PARAM) instanceof String primary && !primary.isBlank()) {
            ids.add(primary);
        }
        if (args.get(McpInterpolationSchemas.SECOND) instanceof String secondary && !secondary.isBlank()) {
            ids.add(secondary);
        }
        return ids;
    }

    Map<String, Object> computeScan(CapturedScan captured) {
        final PreparedScan prepared = captured.prepared();
        final String id = prepared.id();
        final McpInterpolation inspection = prepared.inspection();
        if (captured.snapshotError() != null) {
            return domain.preflightError(id, captured.snapshotError(), null);
        }
        final McpSoftwarePoseEvaluator.ModelPoseSnapshot snapshot = captured.snapshot();
        final Map<String, Object> args = prepared.args();
        final McpRequestRegistry.Cancellation cancellation = McpRequestRegistry.currentCancellation();
        Job job = null;
        boolean admitted = false;
        try {
            if (inspection != null) {
                inspection.prepare(args, snapshot);
            }
            final int width = inspection == null ? McpRenderDomain.dimension(args.get("width")) : inspection.width;
            final int height = inspection == null ? McpRenderDomain.dimension(args.get("height")) : inspection.height;
            final McpRenderGeometry.Crop crop = args.containsKey("crop")
                    ? McpRenderDomain.crop(args.get("crop"), width, height)
                    : new McpRenderGeometry.Crop(0, 0, width, height);
            final McpHead3dRenderer.Config headRefConfig = domain.parseHeadReference(
                    args, prepared.sessionId(), snapshot.canvasWidth(), snapshot.canvasHeight());
            final List<Pose> poses = inspection == null ? parsePoses(args.get("poses")) : inspection.poses;
            if ((long) width * height * poses.size() > MAX_TOTAL_PIXELS) {
                throw new IllegalArgumentException("Total pixel budget exceeded ("
                        + ((long) width * height * poses.size()) + " > " + MAX_TOTAL_PIXELS + ")");
            }
            if (Json.stringify(snapshot.initialParameters()).getBytes(StandardCharsets.UTF_8).length > 128 * 1024) {
                throw new IllegalArgumentException("Baseline parameter metadata budget exceeded");
            }

            final Map<String, McpSoftwarePoseEvaluator.ParameterSpec> byId = snapshot.parametersById();
            final Map<String, Float> baseline = new LinkedHashMap<>();
            for (var entry : byId.entrySet()) {
                baseline.put(entry.getKey(), entry.getValue().baselineValue());
            }

            final Set<String> targets = new LinkedHashSet<>();
            poses.forEach(p -> targets.addAll(p.values().keySet()));
            if (targets.size() > MAX_AXES) {
                throw new IllegalArgumentException(
                        "Target axis budget exceeded (" + targets.size() + " > " + MAX_AXES + ")");
            }
            for (String target : targets) {
                var spec = byId.get(target);
                if (spec == null) {
                    throw new NoSuchElementException("Unknown parameter: " + target);
                }
                if (!Float.isFinite(spec.minimum())
                        || !Float.isFinite(spec.maximum())
                        || spec.minimum() > spec.maximum()
                        || spec.baselineValue() < spec.minimum()
                        || spec.baselineValue() > spec.maximum()) {
                    throw new UnsupportedOperationException(
                            "Baseline parameter value outside valid range for " + target);
                }
            }
            for (var pose : poses) {
                for (var value : pose.values().entrySet()) {
                    var spec = byId.get(value.getKey());
                    if (spec == null) {
                        throw new NoSuchElementException("Unknown parameter: " + value.getKey());
                    }
                    if (value.getValue() < spec.minimum() || value.getValue() > spec.maximum()) {
                        throw new IllegalArgumentException("Parameter "
                                + value.getKey()
                                + " value "
                                + value.getValue()
                                + " outside ["
                                + spec.minimum()
                                + ", "
                                + spec.maximum()
                                + "]");
                    }
                }
            }

            final FramingOptions framing = prepared.framing();
            final Set<String> targetArtMeshIds = framing.hasTargets()
                    ? snapshot.resolveTargetArtMeshIds(
                            framing.artMeshIds(),
                            framing.deformerIds(),
                            framing.partIds(),
                            framing.includeChildDeformers(),
                            framing.includeChildParts())
                    : Set.of();
            if (framing.hasTargets() && targetArtMeshIds.isEmpty()) {
                throw new IllegalArgumentException("Target selection matched no ArtMeshes");
            }

            job = new Job(
                    id,
                    prepared.signature(),
                    snapshot.state(),
                    snapshot.initialParameters(),
                    poses,
                    snapshot.diagnostics(),
                    framing.framingMode());
            if (Json.stringify(job.metadata("RUNNING", true, null, null, null)).getBytes(StandardCharsets.UTF_8).length
                    > 128 * 1024) {
                throw new IllegalArgumentException("Planned metadata budget exceeded");
            }
            synchronized (domain.jobs()) {
                while (domain.jobs().size() >= MAX_JOBS) {
                    final Iterator<Map.Entry<Key, Job>> it =
                            domain.jobs().entrySet().iterator();
                    boolean evicted = false;
                    while (it.hasNext()) {
                        if (it.next().getValue().terminal) {
                            it.remove();
                            evicted = true;
                            break;
                        }
                    }
                    if (!evicted) break;
                }
                for (Job existing : domain.jobs().values()) {
                    if (existing.terminal && !existing.imagesReleased) {
                        existing.release();
                    }
                }
                domain.jobs().put(prepared.key(), job);
                admitted = true;
            }

            final Job running = job;
            final long start = domain.clock().getAsLong();
            final int timeMs = prepared.timeMs();
            String outcome;
            try {
                final boolean referenceOnly = inspection == null
                        && headRefConfig != null
                        && McpHead3dRenderer.MODE_REFERENCE_ONLY.equals(headRefConfig.mode());
                final McpSoftwarePoseEvaluator.CompiledPoseSnapshot compiledSnapshot =
                        (!referenceOnly && domain.poseRenderer() == DEFAULT_POSE_RENDERER)
                                ? McpSoftwarePoseEvaluator.compile(snapshot)
                                : null;
                if (inspection != null) {
                    executeInterpolationBatch(
                            running,
                            cancellation,
                            start,
                            timeMs,
                            snapshot,
                            compiledSnapshot,
                            baseline,
                            poses,
                            0,
                            inspection.initialCount,
                            width,
                            height,
                            inspection);
                    if (poses.size() > inspection.initialCount) {
                        executeInterpolationBatch(
                                running,
                                cancellation,
                                start,
                                timeMs,
                                snapshot,
                                compiledSnapshot,
                                baseline,
                                poses,
                                inspection.initialCount,
                                poses.size(),
                                width,
                                height,
                                inspection);
                    }
                } else {
                    final RenderPlan renderPlan = buildRenderPlan(
                            snapshot, compiledSnapshot, baseline, poses, framing, targetArtMeshIds, referenceOnly);
                    executePoseGridBatch(
                            running,
                            prepared.sessionId(),
                            cancellation,
                            start,
                            timeMs,
                            snapshot,
                            compiledSnapshot,
                            baseline,
                            poses,
                            targets,
                            width,
                            height,
                            crop,
                            headRefConfig,
                            referenceOnly,
                            framing,
                            targetArtMeshIds,
                            renderPlan);
                }
                outcome = "COMPLETED";
                running.complete(outcome, true, null, null, null);
            } catch (RuntimeException failure) {
                running.failureCode = failure instanceof ScanFailed scan ? scan.code : "RENDER_FAILED";
                outcome = running.stopReason != null ? running.stopReason : "FAILED";
                running.complete(outcome, true, null, null, null);
            }
            domain.emitJobEvent(new McpJobEvent(
                    prepared.sessionId(),
                    "render.pose_grid",
                    id,
                    outcome,
                    running.failureCode == null ? "" : running.failureCode,
                    outcome.equals("COMPLETED")));
            final Map<String, Object> response = running.result();
            if (prepared.autoRelease()) {
                running.release();
            }
            return response;
        } catch (RuntimeException failure) {
            if (admitted && job != null) {
                job.complete("FAILED", true, null, null, null);
                domain.emitJobEvent(new McpJobEvent(
                        prepared.sessionId(),
                        "render.pose_grid",
                        id,
                        "FAILED",
                        job.failureCode == null ? "FAILED" : job.failureCode,
                        false));
                return job.result();
            }
            return domain.preflightError(id, failure, null);
        }
    }

    private boolean shouldParallelize(boolean referenceOnly, int batchSize) {
        if (batchSize <= 1) {
            return false;
        }
        if (!referenceOnly && domain.poseRenderer() != DEFAULT_POSE_RENDERER) {
            return false;
        }
        return domain.poseExecutor() != DEFAULT_POSE_EXECUTOR || DEFAULT_MAX_WORKERS > 1;
    }

    private void executePoseGridBatch(
            Job running,
            String sessionId,
            McpRequestRegistry.Cancellation cancellation,
            long start,
            int timeMs,
            McpSoftwarePoseEvaluator.ModelPoseSnapshot snapshot,
            McpSoftwarePoseEvaluator.CompiledPoseSnapshot compiledSnapshot,
            Map<String, Float> baseline,
            List<Pose> poses,
            Set<String> targets,
            int width,
            int height,
            McpRenderGeometry.Crop crop,
            McpHead3dRenderer.Config headRefConfig,
            boolean referenceOnly,
            FramingOptions framing,
            Set<String> targetArtMeshIds,
            RenderPlan renderPlan) {
        final int count = poses.size();
        if (!shouldParallelize(referenceOnly, count)) {
            for (int i = 0; i < count; i++) {
                running.boundary(cancellation, domain.clock().getAsLong() - start, timeMs);
                running.currentPose = i;
                final Pose pose = poses.get(i);
                final Map<String, Float> desired = desiredPose(baseline, pose);
                running.phase = "RENDERING";
                final ComputedFrame computed = computePoseGridFrame(
                        snapshot,
                        compiledSnapshot,
                        renderPlan.preEvaluatedScene(i),
                        desired,
                        width,
                        height,
                        crop,
                        headRefConfig,
                        referenceOnly,
                        framing,
                        targetArtMeshIds,
                        renderPlan);
                final boolean retained = retainCapturedFrameIfRequested(sessionId, computed.retainedFrame());
                running.addFrame(
                        i,
                        pose,
                        withCaptureRetained(computed.frameMeta(), retained),
                        computed.frameImage(),
                        computed.desired(),
                        targets,
                        computed.headRefMetrics());
                running.boundary(cancellation, domain.clock().getAsLong() - start, timeMs);
            }
            return;
        }

        running.boundary(cancellation, domain.clock().getAsLong() - start, timeMs);
        running.phase = "RENDERING";
        final AtomicBoolean batchAborted = new AtomicBoolean();
        final List<Future<ComputedFrame>> futures = new ArrayList<>(count);
        for (int i = 0; i < count; i++) {
            final int poseIndex = i;
            final Map<String, Float> desired = desiredPose(baseline, poses.get(i));
            futures.add(domain.poseExecutor().submit(() -> {
                checkWorkerBudget(batchAborted, running, cancellation, start, timeMs);
                return computePoseGridFrame(
                        snapshot,
                        compiledSnapshot,
                        renderPlan.preEvaluatedScene(poseIndex),
                        desired,
                        width,
                        height,
                        crop,
                        headRefConfig,
                        referenceOnly,
                        framing,
                        targetArtMeshIds,
                        renderPlan);
            }));
        }

        final Registration cancelHook = McpRequestRegistry.onCancellation(() -> {
            running.cancel.set(true);
            batchAborted.set(true);
            cancelFutures(futures);
        });
        boolean completed = false;
        try {
            for (int i = 0; i < count; i++) {
                running.boundary(cancellation, domain.clock().getAsLong() - start, timeMs);
                running.currentPose = i;
                final ComputedFrame computed = awaitFuture(futures.get(i), running, start, timeMs);
                final boolean retained = retainCapturedFrameIfRequested(sessionId, computed.retainedFrame());
                running.addFrame(
                        i,
                        poses.get(i),
                        withCaptureRetained(computed.frameMeta(), retained),
                        computed.frameImage(),
                        computed.desired(),
                        targets,
                        computed.headRefMetrics());
                running.boundary(cancellation, domain.clock().getAsLong() - start, timeMs);
            }
            completed = true;
        } finally {
            cancelHook.close();
            if (!completed) {
                batchAborted.set(true);
                cancelFutures(futures);
            }
        }
    }

    private void executeInterpolationBatch(
            Job running,
            McpRequestRegistry.Cancellation cancellation,
            long start,
            int timeMs,
            McpSoftwarePoseEvaluator.ModelPoseSnapshot snapshot,
            McpSoftwarePoseEvaluator.CompiledPoseSnapshot compiledSnapshot,
            Map<String, Float> baseline,
            List<Pose> poses,
            int fromIndex,
            int toIndex,
            int width,
            int height,
            McpInterpolation inspection) {
        final int batchSize = toIndex - fromIndex;
        if (batchSize <= 0) {
            return;
        }
        final McpRenderGeometry.Crop fullCrop = new McpRenderGeometry.Crop(0, 0, width, height);
        if (!shouldParallelize(false, batchSize)) {
            for (int i = fromIndex; i < toIndex; i++) {
                running.boundary(cancellation, domain.clock().getAsLong() - start, timeMs);
                running.currentPose = i;
                final Map<String, Float> desired = desiredPose(baseline, poses.get(i));
                running.phase = "RENDERING";
                final BufferedImage rendered =
                        renderPoseSafely(snapshot, compiledSnapshot, desired, width, height, fullCrop);
                inspection.recordImage(rendered);
                running.boundary(cancellation, domain.clock().getAsLong() - start, timeMs);
            }
            return;
        }

        running.boundary(cancellation, domain.clock().getAsLong() - start, timeMs);
        running.phase = "RENDERING";
        final List<Pose> batchPoses = List.copyOf(poses.subList(fromIndex, toIndex));
        final AtomicBoolean batchAborted = new AtomicBoolean();
        final List<AtomicReference<BufferedImage>> slots = new ArrayList<>(batchSize);
        final List<Future<BufferedImage>> futures = new ArrayList<>(batchSize);
        for (int k = 0; k < batchSize; k++) {
            final Map<String, Float> desired = desiredPose(baseline, batchPoses.get(k));
            final AtomicReference<BufferedImage> slot = new AtomicReference<>();
            slots.add(slot);
            futures.add(domain.poseExecutor().submit(() -> {
                checkWorkerBudget(batchAborted, running, cancellation, start, timeMs);
                final BufferedImage rendered =
                        renderPoseSafely(snapshot, compiledSnapshot, desired, width, height, fullCrop);
                slot.set(rendered);
                if (batchAborted.get()) {
                    final BufferedImage leftover = slot.getAndSet(null);
                    if (leftover != null) {
                        leftover.flush();
                    }
                    throw new ScanFailed("CANCELLED");
                }
                return rendered;
            }));
        }

        final Registration cancelHook = McpRequestRegistry.onCancellation(() -> {
            running.cancel.set(true);
            batchAborted.set(true);
            cancelFutures(futures);
            flushSlots(slots);
        });
        boolean completed = false;
        try {
            for (int k = 0; k < batchSize; k++) {
                running.boundary(cancellation, domain.clock().getAsLong() - start, timeMs);
                running.currentPose = fromIndex + k;
                final BufferedImage awaited = awaitFuture(futures.get(k), running, start, timeMs);
                final BufferedImage rendered = slots.get(k).getAndSet(null);
                if (rendered == null) {
                    if (awaited != null) {
                        awaited.flush();
                    }
                    running.cancel.set(true);
                    running.stopReason = "CANCELLED";
                    throw new ScanFailed("CANCELLED");
                }
                inspection.recordImage(rendered);
                running.boundary(cancellation, domain.clock().getAsLong() - start, timeMs);
            }
            completed = true;
        } finally {
            cancelHook.close();
            if (!completed) {
                batchAborted.set(true);
                cancelFutures(futures);
                flushSlots(slots);
            }
        }
    }

    private ComputedFrame computePoseGridFrame(
            McpSoftwarePoseEvaluator.ModelPoseSnapshot snapshot,
            McpSoftwarePoseEvaluator.CompiledPoseSnapshot compiledSnapshot,
            McpSoftwarePoseEvaluator.EvaluatedScene preEvaluatedScene,
            Map<String, Float> desired,
            int width,
            int height,
            McpRenderGeometry.Crop crop,
            McpHead3dRenderer.Config headRefConfig,
            boolean referenceOnly,
            FramingOptions framing,
            Set<String> targetArtMeshIds,
            RenderPlan renderPlan) {
        final McpRasterInspectTypes.InspectOverlays overlays = framing.overlays();
        final boolean hasVisualOverlays = hasVisualOverlays(overlays);
        final BufferedImage finalImage;
        final int[] cleanPixels;
        final McpMeshRasterizer.ViewTransform transform;
        if (referenceOnly) {
            final McpMeshRasterizer.ModelRoi frameRoi = renderPlan.sharedRoi() != null
                    ? renderPlan.sharedRoi()
                    : padRoi(snapshot.viewportRoi(), framing.paddingModel());
            transform = computeViewportTransform(frameRoi, width, height, crop);
            finalImage = renderReferenceOnlySafely(headRefConfig, width, height, crop, desired);
            cleanPixels = framing.retainCapture() ? McpMeshRasterizer.copyImageArgb(finalImage) : null;
        } else if (compiledSnapshot != null) {
            final McpSoftwarePoseEvaluator.EvaluatedScene scene =
                    preEvaluatedScene != null ? preEvaluatedScene : evaluateSceneSafely(compiledSnapshot, desired);
            final McpMeshRasterizer.ModelRoi frameRoi =
                    resolveFrameRoi(snapshot, scene, framing, targetArtMeshIds, renderPlan);
            final BufferedImage poseImage;
            if (hasVisualOverlays) {
                transform = computeViewportTransform(frameRoi, width, height, crop);
                final McpRasterInspectTypes.InspectResult inspectResult = renderPoseWithOverlaysSafely(
                        scene,
                        transform,
                        overlays,
                        renderPlan.baselinePositionsByDrawableId(),
                        renderPlan.partIdByDrawableId(),
                        targetArtMeshIds,
                        renderPlan.targetDeformerScope(),
                        framing.includeHidden());
                poseImage = inspectResult.image();
                cleanPixels = inspectResult.cleanPixels();
            } else {
                final McpSoftwarePoseEvaluator.RenderedPose renderedPose =
                        renderEvaluatedSceneSafely(scene, frameRoi, width, height, crop, framing.includeHidden());
                poseImage = renderedPose.image();
                cleanPixels = renderedPose.cleanPixels();
                transform = renderedPose.transform();
            }
            finalImage = headRefConfig != null
                    ? compositeHeadRefSafely(poseImage, headRefConfig, width, height, crop, desired)
                    : poseImage;
        } else {
            final McpMeshRasterizer.ModelRoi frameRoi = renderPlan.sharedRoi() != null
                    ? renderPlan.sharedRoi()
                    : padRoi(snapshot.viewportRoi(), framing.paddingModel());
            transform = computeViewportTransform(frameRoi, width, height, crop);
            final BufferedImage rendered = renderPoseSafely(snapshot, null, desired, width, height, crop);
            cleanPixels = framing.retainCapture() ? McpMeshRasterizer.copyImageArgb(rendered) : null;
            finalImage = headRefConfig != null
                    ? compositeHeadRefSafely(rendered, headRefConfig, width, height, crop, desired)
                    : rendered;
        }
        final byte[] pngBytes = encodePosePng(finalImage);
        final int outWidth = headRefConfig != null && McpHead3dRenderer.MODE_SIDE_BY_SIDE.equals(headRefConfig.mode())
                ? crop.width() * 2
                : crop.width();
        final int outHeight = crop.height();
        final Map<String, Object> headRefMetrics =
                headRefConfig != null ? McpHead3dRenderer.poseMetrics(headRefConfig, desired) : null;
        final String captureId = UUID.randomUUID().toString();
        final String capturedAt = Instant.now().toString();
        final Map<String, Object> frameState = snapshot.stateForPose(desired);
        final Map<String, Object> frameMeta = buildFrameCaptureMeta(
                captureId,
                capturedAt,
                frameState,
                outWidth,
                outHeight,
                width,
                height,
                crop,
                transform,
                pngBytes,
                framing.retainCapture());
        final McpCaptureStore.StoredCapture retainedFrame = framing.retainCapture() && cleanPixels != null
                ? McpCaptureStore.ofCleanArgb(
                        captureId,
                        capturedAt,
                        SCAN,
                        frameState,
                        crop.width(),
                        crop.height(),
                        PIXEL_COORDINATES,
                        McpCaptureStore.ALPHA_MODE_STRAIGHT_ARGB,
                        transform,
                        hasVisualOverlays || (headRefConfig != null && !referenceOnly),
                        cleanPixels)
                : null;
        final Map<String, Object> frameImage = Map.of(
                "type",
                "image",
                "mimeType",
                "image/png",
                "data",
                Base64.getEncoder().encodeToString(pngBytes));
        return new ComputedFrame(desired, frameMeta, frameImage, headRefMetrics, retainedFrame);
    }

    private boolean retainCapturedFrameIfRequested(
            final String sessionId, final McpCaptureStore.StoredCapture retainedFrame) {
        return retainedFrame != null && domain.captureStore().put(sessionId, retainedFrame);
    }

    private void checkWorkerBudget(
            AtomicBoolean batchAborted,
            Job running,
            McpRequestRegistry.Cancellation cancellation,
            long start,
            int timeMs) {
        if (batchAborted.get() || running.cancel.get() || cancellation.cancelled()) {
            throw new ScanFailed("CANCELLED");
        }
        if (domain.clock().getAsLong() - start >= timeMs * 1_000_000L) {
            throw new ScanFailed("TIME_BUDGET_EXCEEDED");
        }
    }

    private <T> T awaitFuture(Future<T> future, Job running, long start, int timeMs) {
        final long remainingNanos = timeMs * 1_000_000L - (domain.clock().getAsLong() - start);
        if (remainingNanos <= 0L) {
            running.stopReason = "TIME_BUDGET_EXCEEDED";
            throw new ScanFailed("TIME_BUDGET_EXCEEDED");
        }
        try {
            return future.get(remainingNanos, TimeUnit.NANOSECONDS);
        } catch (TimeoutException timeout) {
            running.stopReason = "TIME_BUDGET_EXCEEDED";
            throw new ScanFailed("TIME_BUDGET_EXCEEDED");
        } catch (CancellationException cancelled) {
            running.cancel.set(true);
            running.stopReason = "CANCELLED";
            throw new ScanFailed("CANCELLED");
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
            running.cancel.set(true);
            running.stopReason = "CANCELLED";
            throw new ScanFailed("CANCELLED");
        } catch (ExecutionException failed) {
            final Throwable cause = failed.getCause();
            if (cause instanceof ScanFailed scan) {
                if ("CANCELLED".equals(scan.code)) {
                    running.cancel.set(true);
                    running.stopReason = "CANCELLED";
                } else if ("TIME_BUDGET_EXCEEDED".equals(scan.code)) {
                    running.stopReason = "TIME_BUDGET_EXCEEDED";
                }
                throw scan;
            }
            if (cause instanceof Error err) {
                throw err;
            }
            throw new ScanFailed("RENDER_FAILED");
        }
    }

    private BufferedImage renderPoseSafely(
            McpSoftwarePoseEvaluator.ModelPoseSnapshot snapshot,
            McpSoftwarePoseEvaluator.CompiledPoseSnapshot compiledSnapshot,
            Map<String, Float> desired,
            int width,
            int height,
            McpRenderGeometry.Crop crop) {
        try {
            final BufferedImage rendered = compiledSnapshot != null
                    ? McpSoftwarePoseEvaluator.renderPose(compiledSnapshot, desired, width, height, crop)
                    : domain.poseRenderer().render(snapshot, desired, width, height, crop);
            if (rendered == null) {
                throw new ScanFailed("RENDER_FAILED");
            }
            return rendered;
        } catch (ScanFailed failure) {
            throw failure;
        } catch (RuntimeException failure) {
            throw new ScanFailed("RENDER_FAILED");
        }
    }
}
