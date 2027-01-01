package dev.turboism.plugin.mcp.domain.visual;

import dev.turboism.plugin.mcp.domain.common.McpToolCatalog;
import dev.turboism.plugin.mcp.geometry.McpRenderGeometry;
import dev.turboism.plugin.mcp.geometry.raster.McpMeshRasterizer;
import dev.turboism.plugin.mcp.support.McpDigests;
import dev.turboism.plugin.mcp.support.McpDomainSupport;
import dev.turboism.plugin.mcp.support.McpJsonSupport;
import dev.turboism.plugin.mcp.support.McpOperationEffect;
import dev.turboism.plugin.mcp.support.McpToolArgParsers;
import dev.turboism.plugin.mcp.support.McpVersionSupport;
import dev.turboism.plugin.mcp.support.ReviewedVersions;
import dev.turboism.plugin.mcp.transport.McpExecutionAffinity;
import dev.turboism.plugin.mcp.transport.McpExecutionBridge;
import dev.turboism.plugin.mcp.transport.McpRegisteredTool;
import dev.turboism.plugin.mcp.transport.McpRequestRegistry;
import dev.turboism.sdk.json.Json;
import java.awt.image.BufferedImage;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Base64;
import java.util.BitSet;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

/**
 * Read-only cross-capture registered visual comparison ({@value #COMPARE}) and session capture
 * release ({@value #RELEASE_CAPTURE}) MCP domain backed by {@link McpCaptureStore}.
 */
public final class McpCaptureCompareDomain {

    /** Tool name for registered cross-capture visual diff comparison. */
    public static final String COMPARE = "turboism.render.compare";

    /** Tool name for explicit session capture release. */
    public static final String RELEASE_CAPTURE = "turboism.render.release_capture";

    private static final double TRANSFORM_EPSILON = 1.0e-6;
    private static final String MIME_PNG = "image/png";
    private static final int COLOR_INSIDE_RGB_CHANGE = 0xFF00E5FF;
    private static final int COLOR_INSIDE_ALPHA_CHANGE = 0xFFFFD600;
    private static final int COLOR_OUTSIDE_RGB_CHANGE = 0xFFFF1744;
    private static final int COLOR_OUTSIDE_ALPHA_CHANGE = 0xFFD500F9;

    private final McpExecutionBridge execution;
    private final McpCaptureStore captureStore;

    /**
     * Creates a new {@code McpCaptureCompareDomain}.
     *
     * @param execution MCP execution bridge
     * @param captureStore shared session-scoped capture store
     */
    public McpCaptureCompareDomain(final McpExecutionBridge execution, final McpCaptureStore captureStore) {
        this.execution = Objects.requireNonNull(execution, "execution");
        this.captureStore = Objects.requireNonNull(captureStore, "captureStore");
    }

    /**
     * Returns the registered MCP tools for capture comparison and release.
     *
     * @return tool catalog containing {@value #COMPARE} and {@value #RELEASE_CAPTURE}
     */
    public McpToolCatalog tools() {
        final List<String> versions =
                ReviewedVersions.since("5.0.00").stream().sorted().toList();
        final McpVersionSupport compareSupport = McpVersionSupport.exact(
                "cubism.editor-model.render.read",
                versions,
                List.of(
                        McpVersionSupport.OperationSupport.available(
                                "compare",
                                McpOperationEffect.READ,
                                true,
                                McpVersionSupport.UndoVerification.NOT_APPLICABLE,
                                versions,
                                "Read-only cross-capture registration validation and pixel-level diff analysis on retained clean software rasters.")));
        // render.release_capture uses McpOperationEffect.READ because it only frees ephemeral
        // session-scoped capture buffers and does not mutate Cubism model state or Undo history.
        final McpVersionSupport releaseSupport = McpVersionSupport.exact(
                "cubism.editor-model.render.read",
                versions,
                List.of(
                        McpVersionSupport.OperationSupport.available(
                                "release_capture",
                                McpOperationEffect.READ,
                                false,
                                McpVersionSupport.UndoVerification.NOT_APPLICABLE,
                                versions,
                                "Explicitly releases retained captures from the current MCP session's bounded capture store.")));
        return McpToolCatalog.of(List.of(
                McpRegisteredTool.typed(
                        McpCaptureCompareSchemas.compareDefinition(),
                        McpOperationEffect.READ,
                        McpExecutionAffinity.DIRECT,
                        true,
                        compareSupport,
                        execution,
                        this::compare),
                McpRegisteredTool.typed(
                        McpCaptureCompareSchemas.releaseDefinition(),
                        McpOperationEffect.READ,
                        McpExecutionAffinity.DIRECT,
                        false,
                        releaseSupport,
                        execution,
                        this::releaseCapture)));
    }

    private Map<String, Object> compare(final Map<String, Object> arguments) {
        try {
            final Map<String, Object> args = arguments == null ? Map.of() : arguments;
            final Set<String> allowed = Set.of(
                    "baselineCaptureId",
                    "candidateCaptureId",
                    "tolerance",
                    "region",
                    "visibleRuns",
                    "includeDiffImage");
            if (!args.containsKey("baselineCaptureId")
                    || !args.containsKey("candidateCaptureId")
                    || !allowed.containsAll(args.keySet())) {
                throw new IllegalArgumentException(
                        "compare requires baselineCaptureId and candidateCaptureId, and accepts optional "
                                + "tolerance, region, visibleRuns, includeDiffImage");
            }
            final String baselineId = McpDomainSupport.text(
                    args.get("baselineCaptureId"), McpCaptureCompareSchemas.MAX_CAPTURE_ID_LENGTH);
            final String candidateId = McpDomainSupport.text(
                    args.get("candidateCaptureId"), McpCaptureCompareSchemas.MAX_CAPTURE_ID_LENGTH);
            final int tolerance = McpToolArgParsers.optionalInt(args, "tolerance", 0, 0, 255);
            final boolean includeDiffImage = McpToolArgParsers.optionalBoolean(args, "includeDiffImage", false);

            final String sessionId = McpRequestRegistry.currentSessionId();
            final McpCaptureStore.StoredCapture baseline = captureStore
                    .get(sessionId, baselineId)
                    .orElseThrow(() -> new CompareFailure(
                            "CAPTURE_NOT_FOUND", "Baseline capture not found in current session: " + baselineId));
            final McpCaptureStore.StoredCapture candidate = captureStore
                    .get(sessionId, candidateId)
                    .orElseThrow(() -> new CompareFailure(
                            "CAPTURE_NOT_FOUND", "Candidate capture not found in current session: " + candidateId));

            verifyRegistration(baseline, candidate);

            final int width = baseline.width();
            final int height = baseline.height();
            final int[] region = args.containsKey("region") && args.get("region") != null
                    ? parseRegion(args.get("region"), width, height)
                    : null;
            final List<int[]> runs = args.containsKey("visibleRuns") && args.get("visibleRuns") != null
                    ? parseVisibleRuns(args.get("visibleRuns"), width, height)
                    : null;

            final BitSet mask = buildMask(width, height, region, runs);
            final int[] basePixels = baseline.pixels();
            final int[] candPixels = candidate.pixels();
            final int totalPixels = width * height;
            final int[] diffCanvas = includeDiffImage ? new int[totalPixels] : null;

            int insideTotal = 0;
            int outsideTotal = 0;
            int changedPixels = 0;
            int colorChangedPixels = 0;
            int alphaChangedPixels = 0;
            int insideChangedPixels = 0;
            int outsideChangedPixels = 0;

            int minX = width;
            int minY = height;
            int maxX = -1;
            int maxY = -1;
            int insideMinX = width;
            int insideMinY = height;
            int insideMaxX = -1;
            int insideMaxY = -1;
            int outsideMinX = width;
            int outsideMinY = height;
            int outsideMaxX = -1;
            int outsideMaxY = -1;

            for (int y = 0; y < height; y++) {
                final int rowOffset = y * width;
                for (int x = 0; x < width; x++) {
                    final int idx = rowOffset + x;
                    final boolean inside = mask == null || mask.get(idx);
                    if (inside) {
                        insideTotal++;
                    } else {
                        outsideTotal++;
                    }
                    final int a = basePixels[idx];
                    final int b = candPixels[idx];
                    final boolean alphaChanged = McpRasterValidation.alphaDiffers(a, b, tolerance);
                    final boolean colorChanged = McpRasterValidation.colorDiffers(a, b, tolerance);
                    final boolean changed = alphaChanged || colorChanged;
                    if (alphaChanged) {
                        alphaChangedPixels++;
                    }
                    if (colorChanged) {
                        colorChangedPixels++;
                    }
                    if (changed) {
                        changedPixels++;
                        if (x < minX) minX = x;
                        if (y < minY) minY = y;
                        if (x > maxX) maxX = x;
                        if (y > maxY) maxY = y;
                        if (inside) {
                            insideChangedPixels++;
                            if (x < insideMinX) insideMinX = x;
                            if (y < insideMinY) insideMinY = y;
                            if (x > insideMaxX) insideMaxX = x;
                            if (y > insideMaxY) insideMaxY = y;
                        } else {
                            outsideChangedPixels++;
                            if (x < outsideMinX) outsideMinX = x;
                            if (y < outsideMinY) outsideMinY = y;
                            if (x > outsideMaxX) outsideMaxX = x;
                            if (y > outsideMaxY) outsideMaxY = y;
                        }
                    }
                    if (diffCanvas != null) {
                        if (changed) {
                            if (inside) {
                                diffCanvas[idx] = alphaChanged && !colorChanged
                                        ? COLOR_INSIDE_ALPHA_CHANGE
                                        : COLOR_INSIDE_RGB_CHANGE;
                            } else {
                                diffCanvas[idx] = alphaChanged && !colorChanged
                                        ? COLOR_OUTSIDE_ALPHA_CHANGE
                                        : COLOR_OUTSIDE_RGB_CHANGE;
                            }
                        } else {
                            diffCanvas[idx] = dimmedGrayscale(b);
                        }
                    }
                }
            }

            final Map<String, Object> output = new LinkedHashMap<>();
            output.put("ok", true);
            output.put("baselineCaptureId", baselineId);
            output.put("candidateCaptureId", candidateId);
            output.put("baseline", baseline.metadataMap());
            output.put("candidate", candidate.metadataMap());
            output.put("registered", true);
            output.put("tolerance", tolerance);
            output.put("width", width);
            output.put("height", height);
            output.put("region", region == null ? null : List.of(region[0], region[1], region[2], region[3]));
            output.put("visibleRunsCount", runs == null ? 0 : runs.size());
            output.put("totalPixels", totalPixels);
            output.put("insideTotalPixels", insideTotal);
            output.put("outsideTotalPixels", outsideTotal);
            output.put("changedPixels", changedPixels);
            output.put("colorChangedPixels", colorChangedPixels);
            output.put("alphaChangedPixels", alphaChangedPixels);
            output.put("insideChangedPixels", insideChangedPixels);
            output.put("outsideChangedPixels", outsideChangedPixels);
            output.put("changedFraction", totalPixels > 0 ? (double) changedPixels / totalPixels : 0.0);
            output.put("insideChangedFraction", insideTotal > 0 ? (double) insideChangedPixels / insideTotal : 0.0);
            output.put("outsideChangedFraction", outsideTotal > 0 ? (double) outsideChangedPixels / outsideTotal : 0.0);
            output.put("changeBounds", changedPixels > 0 ? List.of(minX, minY, maxX + 1, maxY + 1) : null);
            output.put(
                    "insideChangeBounds",
                    insideChangedPixels > 0 ? List.of(insideMinX, insideMinY, insideMaxX + 1, insideMaxY + 1) : null);
            output.put(
                    "outsideChangeBounds",
                    outsideChangedPixels > 0
                            ? List.of(outsideMinX, outsideMinY, outsideMaxX + 1, outsideMaxY + 1)
                            : null);

            String encodedDiffPng = null;
            if (diffCanvas != null) {
                final BufferedImage diffImage = new BufferedImage(width, height, BufferedImage.TYPE_INT_ARGB);
                try {
                    diffImage.setRGB(0, 0, width, height, diffCanvas, 0, width);
                    final byte[] png = McpMeshRasterizer.encodePng(diffImage, McpRenderDomain.MAX_PNG_BYTES);
                    encodedDiffPng = Base64.getEncoder().encodeToString(png);
                    final Map<String, Object> diffMeta = new LinkedHashMap<>();
                    diffMeta.put("width", width);
                    diffMeta.put("height", height);
                    diffMeta.put("mimeType", MIME_PNG);
                    diffMeta.put("byteLength", png.length);
                    diffMeta.put("sha256", McpDigests.sha256Hex(png));
                    output.put("diffImage", Collections.unmodifiableMap(diffMeta));
                } finally {
                    diffImage.flush();
                }
            } else {
                output.put("diffImage", null);
            }

            if (Json.stringify(output).getBytes(StandardCharsets.UTF_8).length > McpPoseGridDomain.MAX_METADATA_BYTES) {
                throw new CompareFailure("BUDGET_EXCEEDED", "Compare response metadata budget exceeded");
            }
            return envelope(output, encodedDiffPng);
        } catch (CompareFailure failure) {
            return error(failure.code, failure.getMessage());
        } catch (IllegalStateException budget) {
            return error("IMAGE_BUDGET_EXCEEDED", McpJsonSupport.safeMessage(budget));
        } catch (IOException encoding) {
            return error("ENCODING_FAILED", "Diff highlight PNG encoding failed");
        } catch (IllegalArgumentException invalid) {
            return error("INVALID_ARGUMENT", McpJsonSupport.safeMessage(invalid));
        } catch (RuntimeException failure) {
            return error("COMPARE_FAILED", McpJsonSupport.safeMessage(failure));
        }
    }

    private Map<String, Object> releaseCapture(final Map<String, Object> arguments) {
        try {
            final Map<String, Object> args = arguments == null ? Map.of() : arguments;
            final Set<String> allowed = Set.of("captureId", "captureIds", "releaseAll");
            if (!allowed.containsAll(args.keySet())) {
                throw new IllegalArgumentException(
                        "release_capture accepts optional captureId, captureIds, or releaseAll");
            }
            final boolean releaseAll = McpToolArgParsers.optionalBoolean(args, "releaseAll", false);
            final String sessionId = McpRequestRegistry.currentSessionId();
            final McpCaptureStore.ReleaseResult result;
            if (releaseAll) {
                result = captureStore.releaseAll(sessionId);
            } else {
                final Set<String> ids = new LinkedHashSet<>();
                if (args.containsKey("captureId") && args.get("captureId") != null) {
                    ids.add(McpDomainSupport.text(
                            args.get("captureId"), McpCaptureCompareSchemas.MAX_CAPTURE_ID_LENGTH));
                }
                if (args.containsKey("captureIds") && args.get("captureIds") != null) {
                    if (!(args.get("captureIds") instanceof List<?> rawList)
                            || rawList.isEmpty()
                            || rawList.size() > McpCaptureCompareSchemas.MAX_RELEASE_IDS) {
                        throw new IllegalArgumentException(
                                "captureIds must contain 1.." + McpCaptureCompareSchemas.MAX_RELEASE_IDS + " IDs");
                    }
                    for (Object item : rawList) {
                        ids.add(McpDomainSupport.text(item, McpCaptureCompareSchemas.MAX_CAPTURE_ID_LENGTH));
                    }
                }
                if (ids.isEmpty()) {
                    throw new IllegalArgumentException("Provide captureId, captureIds, or releaseAll=true");
                }
                result = captureStore.release(sessionId, ids);
            }
            final Map<String, Object> output = new LinkedHashMap<>();
            output.put("ok", true);
            output.put("releasedCount", result.releasedCount());
            output.put("remainingCount", result.remainingCount());
            output.put("releasedCaptureIds", result.releasedCaptureIds());
            return envelope(output, null);
        } catch (IllegalArgumentException invalid) {
            return error("INVALID_ARGUMENT", McpJsonSupport.safeMessage(invalid));
        } catch (RuntimeException failure) {
            return error("RELEASE_FAILED", McpJsonSupport.safeMessage(failure));
        }
    }

    private static void verifyRegistration(
            final McpCaptureStore.StoredCapture baseline, final McpCaptureStore.StoredCapture candidate) {
        if (baseline.width() != candidate.width() || baseline.height() != candidate.height()) {
            throw new CompareFailure(
                    "REGISTRATION_MISMATCH",
                    "Capture dimensions differ ("
                            + baseline.width()
                            + "x"
                            + baseline.height()
                            + " vs "
                            + candidate.width()
                            + "x"
                            + candidate.height()
                            + "); re-render both captures with identical dimensions and a shared roi");
        }
        if (!Objects.equals(baseline.pixelCoordinates(), candidate.pixelCoordinates())) {
            throw new CompareFailure(
                    "REGISTRATION_MISMATCH",
                    "Capture pixel coordinate conventions differ ("
                            + baseline.pixelCoordinates()
                            + " vs "
                            + candidate.pixelCoordinates()
                            + ")");
        }
        if (!Objects.equals(baseline.alphaMode(), candidate.alphaMode())) {
            throw new CompareFailure(
                    "REGISTRATION_MISMATCH",
                    "Capture alpha compositing modes differ ("
                            + baseline.alphaMode()
                            + " vs "
                            + candidate.alphaMode()
                            + ")");
        }
        if (!transformsMatch(baseline.modelToPixelTransform(), candidate.modelToPixelTransform())) {
            throw new CompareFailure(
                    "REGISTRATION_MISMATCH",
                    "Capture modelToPixelTransform mismatch; re-render both captures with an explicit shared roi and dimensions");
        }
    }

    private static boolean transformsMatch(
            final McpMeshRasterizer.ViewTransform a, final McpMeshRasterizer.ViewTransform b) {
        if (a == null || b == null) {
            return false;
        }
        if (a.imageWidth() != b.imageWidth() || a.imageHeight() != b.imageHeight()) {
            return false;
        }
        return approxEqual(a.scale(), b.scale())
                && approxEqual(a.offsetX(), b.offsetX())
                && approxEqual(a.offsetY(), b.offsetY())
                && approxEqual(a.minModelX(), b.minModelX())
                && approxEqual(a.maxModelX(), b.maxModelX())
                && approxEqual(a.minModelY(), b.minModelY())
                && approxEqual(a.maxModelY(), b.maxModelY())
                && a.visibleRoi() != null
                && b.visibleRoi() != null
                && approxEqual(a.visibleRoi().minX(), b.visibleRoi().minX())
                && approxEqual(a.visibleRoi().minY(), b.visibleRoi().minY())
                && approxEqual(a.visibleRoi().maxX(), b.visibleRoi().maxX())
                && approxEqual(a.visibleRoi().maxY(), b.visibleRoi().maxY());
    }

    private static boolean approxEqual(final double a, final double b) {
        if (!Double.isFinite(a) || !Double.isFinite(b)) {
            return false;
        }
        final double diff = Math.abs(a - b);
        final double scale = Math.max(1.0, Math.max(Math.abs(a), Math.abs(b)));
        return diff <= TRANSFORM_EPSILON * scale;
    }

    private static int[] parseRegion(final Object raw, final int width, final int height) {
        if (raw instanceof List<?> list) {
            if (list.size() != 4) {
                throw new IllegalArgumentException("region array must be [left, top, right, bottom]");
            }
            final int left = boundedInteger(list.get(0), 0, width, "region.left");
            final int top = boundedInteger(list.get(1), 0, height, "region.top");
            final int right = boundedInteger(list.get(2), 0, width, "region.right");
            final int bottom = boundedInteger(list.get(3), 0, height, "region.bottom");
            if (left >= right || top >= bottom) {
                throw new IllegalArgumentException("region must satisfy left < right and top < bottom");
            }
            return new int[] {left, top, right, bottom};
        }
        if (raw instanceof Map<?, ?>) {
            final McpRenderGeometry.Crop crop = McpRenderDomain.crop(raw, width, height);
            return new int[] {crop.x(), crop.y(), crop.x() + crop.width(), crop.y() + crop.height()};
        }
        throw new IllegalArgumentException("region must be [left, top, right, bottom] or {x, y, width, height}");
    }

    private static List<int[]> parseVisibleRuns(final Object raw, final int width, final int height) {
        if (!(raw instanceof List<?> list)) {
            throw new IllegalArgumentException("visibleRuns must be an array of [y, xStart, xEnd] triples");
        }
        if (list.size() > McpCaptureCompareSchemas.MAX_VISIBLE_RUNS) {
            throw new IllegalArgumentException(
                    "visibleRuns exceeds maximum length " + McpCaptureCompareSchemas.MAX_VISIBLE_RUNS);
        }
        final List<int[]> runs = new ArrayList<>(list.size());
        for (Object item : list) {
            if (!(item instanceof List<?> triple) || triple.size() != 3) {
                throw new IllegalArgumentException("Each visibleRuns entry must be [y, xStart, xEnd]");
            }
            final int y = boundedInteger(triple.get(0), 0, height - 1, "visibleRuns.y");
            final int xStart = boundedInteger(triple.get(1), 0, width, "visibleRuns.xStart");
            final int xEnd = boundedInteger(triple.get(2), 0, width, "visibleRuns.xEnd");
            if (xStart >= xEnd) {
                throw new IllegalArgumentException("Each visibleRuns entry must satisfy xStart < xEnd");
            }
            runs.add(new int[] {y, xStart, xEnd});
        }
        return runs;
    }

    private static BitSet buildMask(
            final int width, final int height, final int[] region, final List<int[]> visibleRuns) {
        if (region == null && visibleRuns == null) {
            return null;
        }
        final BitSet mask = new BitSet(width * height);
        if (visibleRuns == null) {
            for (int y = region[1]; y < region[3]; y++) {
                final int row = y * width;
                mask.set(row + region[0], row + region[2]);
            }
            return mask;
        }
        for (int[] run : visibleRuns) {
            final int y = run[0];
            int x0 = run[1];
            int x1 = run[2];
            if (region != null) {
                if (y < region[1] || y >= region[3]) {
                    continue;
                }
                x0 = Math.max(x0, region[0]);
                x1 = Math.min(x1, region[2]);
                if (x0 >= x1) {
                    continue;
                }
            }
            final int row = y * width;
            mask.set(row + x0, row + x1);
        }
        return mask;
    }

    private static int dimmedGrayscale(final int argb) {
        final int a = (argb >>> 24) & 0xFF;
        if (a == 0) {
            return 0;
        }
        final int r = (argb >>> 16) & 0xFF;
        final int g = (argb >>> 8) & 0xFF;
        final int b = argb & 0xFF;
        final int luma = ((r * 77 + g * 150 + b * 29) >>> 8) / 2;
        final int outAlpha = Math.max(32, a / 2);
        return (outAlpha << 24) | (luma << 16) | (luma << 8) | luma;
    }

    private static Map<String, Object> error(final String code, final String message) {
        final Map<String, Object> output = Map.of(
                "ok",
                false,
                "error",
                Map.of("code", code, "message", message == null || message.isBlank() ? code : message));
        return envelope(output, null);
    }

    private static int boundedInteger(final Object raw, final int min, final int max, final String label) {
        final int value = McpDomainSupport.integer(raw);
        if (value < min || value > max) {
            throw new IllegalArgumentException(label + " must be between " + min + " and " + max);
        }
        return value;
    }

    private static Map<String, Object> envelope(final Map<String, Object> output, final String base64Png) {
        final Map<String, Object> safe = McpJsonSupport.encodable(output);
        final List<Map<String, Object>> content = new ArrayList<>(base64Png == null ? 1 : 2);
        content.add(Map.of("type", "text", "text", Json.stringify(safe)));
        if (base64Png != null) {
            content.add(Map.of("type", "image", "mimeType", MIME_PNG, "data", base64Png));
        }
        return Map.of(
                "content",
                List.copyOf(content),
                "structuredContent",
                safe,
                "isError",
                !Boolean.TRUE.equals(output.get("ok")));
    }

    private static final class CompareFailure extends RuntimeException {
        final String code;

        CompareFailure(final String code, final String message) {
            super(message);
            this.code = code;
        }
    }
}
