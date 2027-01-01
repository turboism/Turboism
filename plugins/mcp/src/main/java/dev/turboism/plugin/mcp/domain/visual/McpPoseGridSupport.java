package dev.turboism.plugin.mcp.domain.visual;

import static dev.turboism.plugin.mcp.domain.visual.McpPoseGridDomain.*;

import dev.turboism.plugin.mcp.geometry.McpRenderGeometry;
import dev.turboism.plugin.mcp.geometry.head3d.McpHead3dRenderer;
import dev.turboism.plugin.mcp.geometry.pose.McpSoftwarePoseEvaluator;
import dev.turboism.plugin.mcp.geometry.raster.McpMeshRasterizer;
import dev.turboism.plugin.mcp.geometry.raster.McpRasterInspectTypes;
import dev.turboism.plugin.mcp.support.McpDigests;
import dev.turboism.plugin.mcp.support.McpToolArgParsers;
import dev.turboism.plugin.mcp.transport.McpRequestRegistry;
import dev.turboism.sdk.json.Json;
import java.awt.image.BufferedImage;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.*;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.Future;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;

/**
 * Detached read-only pose inspection: captures one immutable model snapshot on the UI thread,
 * evaluates requested poses off-thread in software, and rasterizes frames without mutating live
 * parameters, opening authoring transactions, or adding Undo entries.
 */

/** Internal data types, framing/plan builders, and job state backing {@link McpPoseGridDomain}. */
final class McpPoseGridSupport {

    private McpPoseGridSupport() {}

    static Map<String, Object> withCaptureRetained(final Map<String, Object> frameMeta, final boolean retained) {
        if (Objects.equals(frameMeta.get("captureRetained"), retained)) {
            return frameMeta;
        }
        final Map<String, Object> copy = new LinkedHashMap<>(frameMeta);
        copy.put("captureRetained", retained);
        return Collections.unmodifiableMap(copy);
    }

    static McpMeshRasterizer.ViewTransform computeViewportTransform(
            final McpMeshRasterizer.ModelRoi roi,
            final int width,
            final int height,
            final McpRenderGeometry.Crop crop) {
        return McpMeshRasterizer.computeViewportTransform(
                width, height, crop, roi.minX(), roi.minY(), roi.maxX() - roi.minX(), roi.maxY() - roi.minY());
    }

    static boolean hasVisualOverlays(final McpRasterInspectTypes.InspectOverlays overlays) {
        return overlays != null
                && (overlays.wireframe()
                        || overlays.strain()
                        || overlays.deformers()
                        || overlays.bounds()
                        || overlays.isolate()
                        || overlays.dimBackground()
                        || overlays.targetOnly());
    }

    static McpMeshRasterizer.ModelRoi padRoi(final McpMeshRasterizer.ModelRoi roi, final double paddingModel) {
        if (paddingModel <= 0.0) {
            return roi;
        }
        return new McpMeshRasterizer.ModelRoi(
                roi.minX() - paddingModel,
                roi.minY() - paddingModel,
                roi.maxX() + paddingModel,
                roi.maxY() + paddingModel);
    }

    static RenderPlan buildRenderPlan(
            final McpSoftwarePoseEvaluator.ModelPoseSnapshot snapshot,
            final McpSoftwarePoseEvaluator.CompiledPoseSnapshot compiledSnapshot,
            final Map<String, Float> baseline,
            final List<Pose> poses,
            final FramingOptions framing,
            final Set<String> targetArtMeshIds,
            final boolean referenceOnly) {
        final Map<String, float[]> baselinePositions =
                hasVisualOverlays(framing.overlays()) && framing.overlays().strain()
                        ? snapshot.baselinePositionsByDrawableId()
                        : Map.of();
        final Map<String, String> partIdByDrawable =
                hasVisualOverlays(framing.overlays()) ? snapshot.partIdByDrawableId() : Map.of();
        final Set<String> targetDeformerScope = !framing.deformerIds().isEmpty()
                ? snapshot.resolveTargetDeformerScope(framing.deformerIds(), framing.includeChildDeformers())
                : Set.of();
        if (FRAMING_ROI.equals(framing.framingMode())) {
            return new RenderPlan(
                    padRoi(framing.roi(), framing.paddingModel()),
                    List.of(),
                    baselinePositions,
                    partIdByDrawable,
                    targetDeformerScope);
        }
        if (FRAMING_FULL_MODEL.equals(framing.framingMode()) || referenceOnly || compiledSnapshot == null) {
            return new RenderPlan(
                    padRoi(snapshot.viewportRoi(), framing.paddingModel()),
                    List.of(),
                    baselinePositions,
                    partIdByDrawable,
                    targetDeformerScope);
        }
        if (FRAMING_TARGETS_UNION.equals(framing.framingMode())) {
            final List<McpSoftwarePoseEvaluator.EvaluatedScene> evaluated = new ArrayList<>(poses.size());
            double minX = Double.POSITIVE_INFINITY;
            double minY = Double.POSITIVE_INFINITY;
            double maxX = Double.NEGATIVE_INFINITY;
            double maxY = Double.NEGATIVE_INFINITY;
            for (Pose pose : poses) {
                final McpSoftwarePoseEvaluator.EvaluatedScene scene =
                        evaluateSceneSafely(compiledSnapshot, desiredPose(baseline, pose));
                evaluated.add(scene);
                final McpMeshRasterizer.ModelRoi bounds =
                        McpMeshRasterizer.computeModelBounds(scene.meshes(), targetArtMeshIds);
                if (bounds != null) {
                    minX = Math.min(minX, bounds.minX());
                    minY = Math.min(minY, bounds.minY());
                    maxX = Math.max(maxX, bounds.maxX());
                    maxY = Math.max(maxY, bounds.maxY());
                }
            }
            final McpMeshRasterizer.ModelRoi unionRoi = Double.isFinite(minX)
                    ? padRoi(new McpMeshRasterizer.ModelRoi(minX, minY, maxX, maxY), framing.paddingModel())
                    : padRoi(snapshot.viewportRoi(), framing.paddingModel());
            return new RenderPlan(
                    unionRoi, List.copyOf(evaluated), baselinePositions, partIdByDrawable, targetDeformerScope);
        }
        // targets_follow computes ROI per pose
        return new RenderPlan(null, List.of(), baselinePositions, partIdByDrawable, targetDeformerScope);
    }

    static McpMeshRasterizer.ModelRoi resolveFrameRoi(
            final McpSoftwarePoseEvaluator.ModelPoseSnapshot snapshot,
            final McpSoftwarePoseEvaluator.EvaluatedScene scene,
            final FramingOptions framing,
            final Set<String> targetArtMeshIds,
            final RenderPlan renderPlan) {
        if (renderPlan.sharedRoi() != null) {
            return renderPlan.sharedRoi();
        }
        final McpMeshRasterizer.ModelRoi bounds =
                McpMeshRasterizer.computeModelBounds(scene.meshes(), targetArtMeshIds);
        return bounds != null
                ? padRoi(bounds, framing.paddingModel())
                : padRoi(snapshot.viewportRoi(), framing.paddingModel());
    }

    static McpSoftwarePoseEvaluator.EvaluatedScene evaluateSceneSafely(
            final McpSoftwarePoseEvaluator.CompiledPoseSnapshot compiledSnapshot, final Map<String, Float> desired) {
        try {
            return McpSoftwarePoseEvaluator.evaluateScene(compiledSnapshot, desired);
        } catch (RuntimeException failure) {
            throw new ScanFailed("RENDER_FAILED");
        }
    }

    static McpSoftwarePoseEvaluator.RenderedPose renderEvaluatedSceneSafely(
            final McpSoftwarePoseEvaluator.EvaluatedScene scene,
            final McpMeshRasterizer.ModelRoi roi,
            final int width,
            final int height,
            final McpRenderGeometry.Crop crop,
            final boolean includeHidden) {
        try {
            return McpSoftwarePoseEvaluator.renderEvaluatedScene(scene, roi, width, height, crop, includeHidden);
        } catch (RuntimeException failure) {
            throw new ScanFailed("RENDER_FAILED");
        }
    }

    static McpRasterInspectTypes.InspectResult renderPoseWithOverlaysSafely(
            final McpSoftwarePoseEvaluator.EvaluatedScene scene,
            final McpMeshRasterizer.ViewTransform transform,
            final McpRasterInspectTypes.InspectOverlays overlays,
            final Map<String, float[]> baselinePositionsByDrawableId,
            final Map<String, String> partIdByDrawableId,
            final Set<String> targetArtMeshIds,
            final Set<String> targetDeformerScope,
            final boolean includeHidden) {
        try {
            final List<McpRasterInspectTypes.InspectMesh> inspectMeshes =
                    new ArrayList<>(scene.meshes().size());
            final Map<String, McpMeshRasterizer.RenderMesh> extraMaskMeshes = new LinkedHashMap<>();
            for (McpMeshRasterizer.RenderMesh mesh : scene.meshes()) {
                if (!includeHidden && !mesh.visibleInHierarchy()) {
                    extraMaskMeshes.putIfAbsent(mesh.id(), mesh);
                    continue;
                }
                inspectMeshes.add(new McpRasterInspectTypes.InspectMesh(
                        mesh,
                        partIdByDrawableId.get(mesh.id()),
                        baselinePositionsByDrawableId.get(mesh.id()),
                        targetArtMeshIds.contains(mesh.id())));
            }
            final List<McpMeshRasterizer.RenderArtPath> inspectArtPaths;
            if (includeHidden && !scene.artPaths().isEmpty()) {
                final List<McpMeshRasterizer.RenderArtPath> adjusted =
                        new ArrayList<>(scene.artPaths().size());
                for (McpMeshRasterizer.RenderArtPath path : scene.artPaths()) {
                    if (path.visibleInHierarchy()) {
                        adjusted.add(path);
                    } else {
                        adjusted.add(new McpMeshRasterizer.RenderArtPath(
                                path.id(),
                                path.name(),
                                path.parentDeformerId(),
                                path.drawOrder(),
                                path.stableOrder(),
                                path.opacity(),
                                true,
                                path.closed(),
                                path.curveType(),
                                path.points(),
                                path.blendMode(),
                                path.multiplyColor(),
                                path.screenColor(),
                                path.maskIds(),
                                path.invertedMask()));
                    }
                }
                inspectArtPaths = adjusted;
            } else {
                inspectArtPaths = scene.artPaths();
            }
            final List<McpRasterInspectTypes.DeformerOverlayNode> deformerNodes;
            if (overlays.deformers() && !scene.deformers().isEmpty()) {
                if (targetDeformerScope.isEmpty()) {
                    deformerNodes = scene.deformers();
                } else {
                    final List<McpRasterInspectTypes.DeformerOverlayNode> tagged =
                            new ArrayList<>(scene.deformers().size());
                    for (McpRasterInspectTypes.DeformerOverlayNode node : scene.deformers()) {
                        final boolean isTarget = targetDeformerScope.contains(node.id());
                        tagged.add(
                                isTarget == node.isTarget()
                                        ? node
                                        : new McpRasterInspectTypes.DeformerOverlayNode(
                                                node.id(),
                                                node.name(),
                                                node.kind(),
                                                node.parentDeformerId(),
                                                node.chainRootId(),
                                                node.rows(),
                                                node.columns(),
                                                node.controlPoints(),
                                                node.originX(),
                                                node.originY(),
                                                node.angle(),
                                                node.scale(),
                                                isTarget));
                    }
                    deformerNodes = tagged;
                }
            } else {
                deformerNodes = List.of();
            }
            return McpMeshRasterizer.rasterizeInspectWithTransform(
                    inspectMeshes, inspectArtPaths, extraMaskMeshes, deformerNodes, transform, overlays, null);
        } catch (RuntimeException failure) {
            throw new ScanFailed("RENDER_FAILED");
        }
    }

    static FramingOptions parseFraming(final Map<String, Object> args, final boolean autoRelease) {
        final McpMeshRasterizer.ModelRoi roi = args.containsKey("roi") && args.get("roi") != null
                ? McpVisualInspectSupport.parseRoi(args.get("roi"))
                : null;
        final double paddingModel = McpToolArgParsers.optionalNonNegativeDouble(args, "paddingModel", 0.0);
        final List<String> artMeshIds = McpVisualInspectDomain.optionalIdList(
                args, "artMeshIds", McpVisualInspectSchemas.MAX_TARGET_ART_MESHES);
        final List<String> deformerIds = McpVisualInspectDomain.optionalIdList(
                args, "deformerIds", McpVisualInspectSchemas.MAX_TARGET_DEFORMERS);
        final List<String> partIds =
                McpVisualInspectDomain.optionalIdList(args, "partIds", McpVisualInspectSchemas.MAX_TARGET_PARTS);
        final boolean includeHidden = McpToolArgParsers.optionalBoolean(args, "includeHidden", false);
        final boolean includeChildDeformers = McpToolArgParsers.optionalBoolean(args, "includeChildDeformers", true);
        final boolean includeChildParts = McpToolArgParsers.optionalBoolean(args, "includeChildParts", true);
        final boolean hasTargets = !artMeshIds.isEmpty() || !deformerIds.isEmpty() || !partIds.isEmpty();
        final String framingMode;
        if (args.containsKey("framingMode") && args.get("framingMode") != null) {
            framingMode = text(args.get("framingMode"), 32);
            if (!FRAMING_MODES.contains(framingMode)) {
                throw new IllegalArgumentException(
                        "framingMode must be one of full_model, roi, targets_union, targets_follow");
            }
            if (FRAMING_ROI.equals(framingMode) && roi == null) {
                throw new IllegalArgumentException("framingMode 'roi' requires roi");
            }
            if (FRAMING_FULL_MODEL.equals(framingMode) && roi != null) {
                throw new IllegalArgumentException("roi cannot be specified when framingMode is 'full_model'");
            }
            if ((FRAMING_TARGETS_UNION.equals(framingMode) || FRAMING_TARGETS_FOLLOW.equals(framingMode))
                    && !hasTargets) {
                throw new IllegalArgumentException(
                        "framingMode '" + framingMode + "' requires artMeshIds, deformerIds, or partIds");
            }
        } else {
            framingMode = roi != null ? FRAMING_ROI : (hasTargets ? FRAMING_TARGETS_UNION : FRAMING_FULL_MODEL);
        }
        final McpRasterInspectTypes.InspectOverlays overlays =
                McpVisualInspectSupport.parseOverlays(args.get("overlays"));
        final boolean retainCapture = McpToolArgParsers.optionalBoolean(args, "retainCapture", false) || !autoRelease;
        return new FramingOptions(
                roi,
                paddingModel,
                artMeshIds,
                deformerIds,
                partIds,
                includeHidden,
                includeChildDeformers,
                includeChildParts,
                framingMode,
                overlays,
                retainCapture);
    }

    static Map<String, Float> desiredPose(Map<String, Float> baseline, Pose pose) {
        final Map<String, Float> desired = new LinkedHashMap<>(baseline);
        desired.putAll(pose.values());
        return desired;
    }

    static void cancelFutures(List<? extends Future<?>> futures) {
        for (Future<?> future : futures) {
            future.cancel(true);
        }
    }

    static void flushSlots(List<AtomicReference<BufferedImage>> slots) {
        for (AtomicReference<BufferedImage> slot : slots) {
            final BufferedImage leftover = slot.getAndSet(null);
            if (leftover != null) {
                leftover.flush();
            }
        }
    }

    static BufferedImage renderReferenceOnlySafely(
            McpHead3dRenderer.Config headRefConfig,
            int width,
            int height,
            McpRenderGeometry.Crop crop,
            Map<String, Float> desired) {
        try {
            return McpHead3dRenderer.renderReferenceOnly(headRefConfig, width, height, crop, desired);
        } catch (RuntimeException failure) {
            throw new ScanFailed("RENDER_FAILED");
        }
    }

    static BufferedImage compositeHeadRefSafely(
            BufferedImage rendered,
            McpHead3dRenderer.Config headRefConfig,
            int width,
            int height,
            McpRenderGeometry.Crop crop,
            Map<String, Float> desired) {
        try {
            return McpHead3dRenderer.compositePoseImage(rendered, headRefConfig, width, height, crop, desired);
        } catch (RuntimeException failure) {
            throw new ScanFailed("RENDER_FAILED");
        }
    }

    record ComputedFrame(
            Map<String, Float> desired,
            Map<String, Object> frameMeta,
            Map<String, Object> frameImage,
            Map<String, Object> headRefMetrics,
            McpCaptureStore.StoredCapture retainedFrame) {}

    static byte[] encodePosePng(BufferedImage image) {
        try {
            return McpMeshRasterizer.encodePng(image, McpRenderDomain.MAX_PNG_BYTES);
        } catch (IllegalStateException budget) {
            throw new ScanFailed("IMAGE_BUDGET_EXCEEDED");
        } catch (IOException failure) {
            throw new ScanFailed("RENDER_FAILED");
        }
    }

    static Map<String, Object> buildFrameCaptureMeta(
            String captureId,
            String capturedAt,
            Map<String, Object> frameState,
            int outWidth,
            int outHeight,
            int renderWidth,
            int renderHeight,
            McpRenderGeometry.Crop crop,
            McpMeshRasterizer.ViewTransform transform,
            byte[] pngBytes,
            boolean captureRetained) {
        final Map<String, Object> meta = new LinkedHashMap<>();
        meta.put("captureId", captureId);
        meta.put("capturedAt", capturedAt);
        meta.put("state", frameState);
        meta.put("width", outWidth);
        meta.put("height", outHeight);
        meta.put("renderWidth", renderWidth);
        meta.put("renderHeight", renderHeight);
        meta.put("crop", crop.metadata());
        meta.put("pixelCoordinates", PIXEL_COORDINATES);
        meta.put("modelToPixelTransform", transform.toMap());
        meta.put("sha256", McpDigests.sha256Hex(pngBytes));
        meta.put("byteLength", pngBytes.length);
        meta.put("captureRetained", captureRetained);
        return Collections.unmodifiableMap(meta);
    }

    static List<Pose> parsePoses(Object raw) {
        if (!(raw instanceof List<?> values) || values.isEmpty() || values.size() > MAX_POSES)
            throw new IllegalArgumentException("poses must contain 1.." + MAX_POSES + " entries");
        var result = new ArrayList<Pose>();
        var labels = new HashSet<String>();
        for (Object value : values) {
            var pose = fields(value, "label", "values");
            String label = text(pose.get("label"), 64);
            if (!labels.add(label)) throw new IllegalArgumentException("Duplicate pose label: " + label);
            var requested = new LinkedHashMap<String, Float>();
            final Object rawValues = pose.get("values");
            if (rawValues instanceof Map<?, ?> map) {
                if (map.size() > MAX_AXES) {
                    throw new IllegalArgumentException("Pose values map must contain 0.." + MAX_AXES + " entries");
                }
                for (Map.Entry<?, ?> entry : map.entrySet()) {
                    String id = text(entry.getKey(), 4096);
                    if (!(entry.getValue() instanceof Number number) || !Float.isFinite(number.floatValue()))
                        throw new IllegalArgumentException("Nonfinite pose value for " + id);
                    requested.put(id, number.floatValue());
                }
            } else if (rawValues instanceof List<?> parameters) {
                if (parameters.size() > MAX_AXES)
                    throw new IllegalArgumentException("Pose values list must contain 0.." + MAX_AXES + " entries");
                for (Object parameter : parameters) {
                    var edit = fields(parameter, "parameterId", "value");
                    String id = text(edit.get("parameterId"), 4096);
                    if (!(edit.get("value") instanceof Number number) || !Float.isFinite(number.floatValue()))
                        throw new IllegalArgumentException("Nonfinite pose value for " + id);
                    if (requested.putIfAbsent(id, number.floatValue()) != null)
                        throw new IllegalArgumentException("Duplicate pose target: " + id);
                }
            } else {
                throw new IllegalArgumentException("Pose values must be a {parameterId: value} map or list");
            }
            result.add(new Pose(label, Collections.unmodifiableMap(requested)));
        }
        return List.copyOf(result);
    }

    record FramingOptions(
            McpMeshRasterizer.ModelRoi roi,
            double paddingModel,
            List<String> artMeshIds,
            List<String> deformerIds,
            List<String> partIds,
            boolean includeHidden,
            boolean includeChildDeformers,
            boolean includeChildParts,
            String framingMode,
            McpRasterInspectTypes.InspectOverlays overlays,
            boolean retainCapture) {
        static final FramingOptions DEFAULT = new FramingOptions(
                null,
                0.0,
                List.of(),
                List.of(),
                List.of(),
                false,
                true,
                true,
                FRAMING_FULL_MODEL,
                McpVisualInspectSupport.parseOverlays(null),
                false);

        boolean hasTargets() {
            return !artMeshIds.isEmpty() || !deformerIds.isEmpty() || !partIds.isEmpty();
        }
    }

    record RenderPlan(
            McpMeshRasterizer.ModelRoi sharedRoi,
            List<McpSoftwarePoseEvaluator.EvaluatedScene> preEvaluatedScenes,
            Map<String, float[]> baselinePositionsByDrawableId,
            Map<String, String> partIdByDrawableId,
            Set<String> targetDeformerScope) {
        McpSoftwarePoseEvaluator.EvaluatedScene preEvaluatedScene(final int index) {
            return index >= 0 && index < preEvaluatedScenes.size() ? preEvaluatedScenes.get(index) : null;
        }
    }

    record PreparedScan(
            Map<String, Object> args,
            String id,
            String signature,
            String sessionId,
            Key key,
            boolean autoRelease,
            int timeMs,
            FramingOptions framing,
            McpInterpolation inspection) {}

    record CapturedScan(
            PreparedScan prepared,
            McpSoftwarePoseEvaluator.ModelPoseSnapshot snapshot,
            RuntimeException snapshotError) {}

    static final class Job {
        final String id, signature;
        final Map<String, Object> initialState;
        final List<Map<String, Object>> initialParameters;
        final int requested;
        final List<Pose> poses;
        final List<String> diagnostics;
        final String framingMode;
        final AtomicBoolean cancel = new AtomicBoolean();
        final CompletableFuture<Void> done = new CompletableFuture<>();
        final List<Map<String, Object>> frames = new ArrayList<>(), images = new ArrayList<>();
        volatile String phase = "STARTING", stopReason, failureCode;
        volatile int currentPose = -1;
        volatile boolean terminal, imagesReleased;
        Map<String, Object> completed;
        int bytes;

        Job(
                String id,
                String signature,
                Map<String, Object> state,
                List<Map<String, Object>> parameters,
                List<Pose> poses,
                List<String> diagnostics,
                String framingMode) {
            this.id = id;
            this.signature = signature;
            initialState = state;
            initialParameters = parameters;
            this.poses = poses;
            this.requested = poses.size();
            this.diagnostics = diagnostics == null ? List.of() : List.copyOf(diagnostics);
            this.framingMode = framingMode;
        }

        void boundary(McpRequestRegistry.Cancellation cancellation, long elapsed, int timeMs) {
            if (cancel.get() || cancellation.cancelled()) {
                cancel.set(true);
                stopReason = "CANCELLED";
                throw new ScanFailed("CANCELLED");
            }
            if (elapsed >= timeMs * 1_000_000L) {
                stopReason = "TIME_BUDGET_EXCEEDED";
                throw new ScanFailed("TIME_BUDGET_EXCEEDED");
            }
        }

        synchronized void addFrame(
                int index,
                Pose pose,
                Map<String, Object> capture,
                Map<String, Object> image,
                Map<String, Float> expected,
                Set<String> targets,
                Map<String, Object> headRefMetrics) {
            int size = ((Number) capture.get("byteLength")).intValue();
            if (bytes + size > McpRenderDomain.MAX_PNG_BYTES) throw new ScanFailed("IMAGE_BUDGET_EXCEEDED");
            var frame = new LinkedHashMap<String, Object>();
            frame.put("index", index);
            frame.put("label", pose.label());
            frame.put("imageContentIndex", images.size() + 1);
            frame.put("captureId", capture.get("captureId"));
            frame.put("capturedAt", capture.get("capturedAt"));
            frame.put("state", capture.get("state"));
            frame.put(
                    "parameters",
                    targets.stream()
                            .map(id -> Map.<String, Object>of("id", id, "value", expected.get(id)))
                            .toList());
            frame.put("width", capture.get("width"));
            frame.put("height", capture.get("height"));
            for (String field :
                    List.of("renderWidth", "renderHeight", "crop", "pixelCoordinates", "modelToPixelTransform"))
                frame.put(field, capture.get(field));
            frame.put("sha256", capture.get("sha256"));
            frame.put("byteLength", size);
            if (capture.containsKey("captureRetained")) {
                frame.put("captureRetained", capture.get("captureRetained"));
            }
            if (headRefMetrics != null) {
                frame.put("headReference", headRefMetrics);
            }
            frames.add(Collections.unmodifiableMap(frame));
            images.add(image);
            bytes += size;
            if (Json.stringify(metadata("RUNNING", true, null, null, null)).getBytes(StandardCharsets.UTF_8).length
                    > MAX_METADATA_BYTES - 4096) {
                frames.remove(frames.size() - 1);
                images.remove(images.size() - 1);
                bytes -= size;
                throw new ScanFailed("METADATA_BUDGET_EXCEEDED");
            }
        }

        synchronized void complete(
                String outcome, boolean restored, String tx, Map<String, Object> receipt, String diagnostic) {
            completed = metadata(outcome, restored, tx, receipt, diagnostic);
            terminal = true;
            phase = "TERMINAL";
            done.complete(null);
        }

        synchronized Map<String, Object> result() {
            return envelope(terminal ? completed : metadata("RUNNING", true, null, null, null), List.copyOf(images));
        }

        synchronized boolean release() {
            if (!terminal) return false;
            if (!imagesReleased) {
                imagesReleased = true;
                images.clear();
                bytes = 0;
                var result = new LinkedHashMap<String, Object>(completed);
                result.put("imagesReleased", true);
                result.put(
                        "frames",
                        frames.stream()
                                .map(frame -> {
                                    var copy = new LinkedHashMap<String, Object>(frame);
                                    copy.put("imageContentIndex", null);
                                    return Collections.unmodifiableMap(copy);
                                })
                                .toList());
                completed = Collections.unmodifiableMap(result);
            }
            return true;
        }

        Map<String, Object> metadata(
                String outcome, boolean restored, String tx, Map<String, Object> receipt, String diagnostic) {
            var result = new LinkedHashMap<String, Object>();
            result.put("ok", outcome.equals("COMPLETED") && restored);
            result.put("operationId", id);
            result.put("outcome", outcome);
            result.put("initialState", initialState);
            result.put("initialParameters", initialParameters);
            result.put("requestedPoses", requested);
            result.put(
                    "poses",
                    poses.stream()
                            .map(p -> Map.<String, Object>of(
                                    "label",
                                    p.label(),
                                    "values",
                                    p.values().entrySet().stream()
                                            .map(e -> Map.<String, Object>of(
                                                    "parameterId", e.getKey(), "value", e.getValue()))
                                            .toList()))
                            .toList());
            result.put("failureCode", failureCode);
            result.put("failedPoseIndex", failureCode == null || currentPose < 0 ? null : currentPose);
            result.put("frames", List.copyOf(frames));
            result.put("parametersRestored", restored);
            result.put("imagesReleased", imagesReleased);
            result.put("transactionOutcome", tx);
            result.put("receipt", receipt);
            result.put("diagnosticId", diagnostic);
            result.put("renderer", McpSoftwarePoseEvaluator.RENDERER_ID);
            result.put("diagnostics", diagnostics);
            if (framingMode != null) {
                result.put("framingMode", framingMode);
            }
            return Collections.unmodifiableMap(result);
        }
    }

    record Key(String session, String id) {}

    /** Pose definition for pose. */
    static final class ScanFailed extends IllegalStateException {
        final String code;

        ScanFailed(String code) {
            super(code);
            this.code = code;
        }
    }

    static Map<String, Object> error(String id, String code, String message) {
        return Map.of(
                "ok",
                false,
                "operationId",
                id,
                "outcome",
                "NOT_APPLIED",
                "error",
                Map.of("code", code, "message", message));
    }

    /**
     * Handles envelope.
     *
     * @param output output
     * @param images images
     * @return result of envelope
     */
    static Map<String, Object> fields(Object raw, String... keys) {
        if (!(raw instanceof Map<?, ?> map) || !map.keySet().equals(Set.of(keys)))
            throw new IllegalArgumentException("Closed schema");
        var result = new LinkedHashMap<String, Object>();
        map.forEach((k, v) -> result.put((String) k, v));
        return result;
    }

    static String text(Object raw, int max) {
        if (!(raw instanceof String s)
                || s.isBlank()
                || s.length() > max
                || s.chars().anyMatch(Character::isISOControl)) throw new IllegalArgumentException("Invalid identity");
        return s;
    }

    static int integer(Object raw, int min, int max) {
        if (!(raw instanceof Number n)) throw new IllegalArgumentException("Integer required");
        int value;
        try {
            value = new java.math.BigDecimal(n.toString()).intValueExact();
        } catch (ArithmeticException e) {
            throw new IllegalArgumentException(e);
        }
        if (value < min || value > max) throw new IllegalArgumentException("Integer budget");
        return value;
    }

    static String canonicalJson(Map<String, Object> value) {
        return Json.stringify(Map.of("value", canonical(value)));
    }

    static Object canonical(Object value) {
        if (value instanceof Map<?, ?> map) {
            var result = new TreeMap<String, Object>();
            map.forEach((k, v) -> result.put((String) k, canonical(v)));
            return result;
        }
        if (value instanceof List<?> list)
            return list.stream().map(McpPoseGridSupport::canonical).toList();
        return value;
    }
}
