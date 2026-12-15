package dev.turboism.plugin.mcp;

import static dev.turboism.plugin.mcp.McpWriteResults.envelope;

import dev.turboism.sdk.cubism.CubismFacade;
import dev.turboism.sdk.cubism.id.DeformerId;
import dev.turboism.sdk.cubism.model.Canvas;
import dev.turboism.sdk.cubism.model.Deformer;
import dev.turboism.sdk.cubism.model.Point2;
import dev.turboism.sdk.cubism.model.WarpDeformer;
import dev.turboism.sdk.cubism.model.WarpEvaluationSnapshot;
import dev.turboism.sdk.cubism.transaction.AuthoringTransactionOptions;
import dev.turboism.sdk.json.Json;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.NoSuchElementException;
import java.util.Objects;
import java.util.Set;
import java.util.function.Supplier;

/**
 * Provides MCP read and write tools for evaluated canvas-space Warp Deformer control points.
 * Supports BlendShape-bound deformers and nested deformer chains through Cubism native transforms.
 */
final class McpEvaluatedWarpDomain {

    static final String READ = "turboism.authoring.warps.evaluated.read";
    static final String WRITE = "turboism.authoring.warps.evaluated.write";

    private static final String SNAPSHOT_KIND = "warp_deformer_evaluated";
    private static final String COORDINATE_SPACE =
            "Cubism native evaluated canvas coordinates (pixels) and direct-parent local coordinates";
    private static final String TRANSACTION_LABEL = "MCP warp canvas controls";
    private static final int MAX_PAGE_ROWS = 512;
    private static final int MAX_PAGE_BYTES = 240 * 1024;
    private static final int CHUNK_SIZE = 256;
    private static final int MAX_ID_LENGTH = 4096;
    private static final int MAX_OPERATION_ID_LENGTH = 128;
    private static final int MAX_OPERATIONS = 128;
    private static final int MAX_WRITE_POINTS = 16_384;

    private static final Set<String> READ_FIELDS =
            Set.of("documentId", "modelId", "objectId", "snapshotId", "offset", "limit");
    private static final Set<String> WRITE_FIELDS =
            Set.of("documentId", "modelId", "operationId", "objectId", "snapshotId", "canvasControlPoints");

    private final CubismFacade cubism;
    private final McpAuthoringSnapshotStore snapshots;
    private final McpExecutionBridge execution;
    private final Supplier<McpStoredAuthoringDomain.Context> contextSupplier;
    private final Map<OperationKey, Operation> operations = new HashMap<>();

    McpEvaluatedWarpDomain(
            final CubismFacade cubism,
            final McpAuthoringSnapshotStore snapshots,
            final McpExecutionBridge execution,
            final Supplier<McpStoredAuthoringDomain.Context> contextSupplier) {
        this.cubism = Objects.requireNonNull(cubism, "cubism");
        this.snapshots = Objects.requireNonNull(snapshots, "snapshots");
        this.execution = Objects.requireNonNull(execution, "execution");
        this.contextSupplier = Objects.requireNonNull(contextSupplier, "contextSupplier");
    }

    McpToolCatalog tools() {
        final List<String> versions =
                ReviewedVersions.since("5.0.00").stream().sorted().toList();
        return McpToolCatalog.of(List.of(
                McpRegisteredTool.typed(
                        McpEvaluatedWarpSchemas.readDefinition(),
                        McpOperationEffect.READ,
                        McpExecutionAffinity.UI_THREAD,
                        false,
                        McpVersionSupport.exact(
                                "cubism.editor-model.objects.read",
                                versions,
                                List.of(
                                        McpVersionSupport.OperationSupport.available(
                                                "evaluated_canvas_read",
                                                McpOperationEffect.READ,
                                                false,
                                                McpVersionSupport.UndoVerification.NOT_APPLICABLE,
                                                versions,
                                                "Read-only evaluated Warp canvas and local control points with canvas metrics."))),
                        execution,
                        this::read),
                McpRegisteredTool.typed(
                        McpEvaluatedWarpSchemas.writeDefinition(),
                        McpOperationEffect.TRANSACTION_CONTROL,
                        McpExecutionAffinity.UI_THREAD,
                        false,
                        McpVersionSupport.exact(
                                "cubism.editor-model.warp-deformer.write",
                                versions,
                                List.of(
                                        McpVersionSupport.OperationSupport.available(
                                                "evaluated_canvas_write",
                                                McpOperationEffect.TRANSACTION_CONTROL,
                                                false,
                                                McpVersionSupport.UndoVerification.RUNTIME_VERIFIED,
                                                versions,
                                                "Owned SDK authoring transaction writing canvas-space Warp controls into the current active stored keyform via native parent inverse transforms."))),
                        execution,
                        this::write)));
    }

    private Map<String, Object> read(final Map<String, Object> args) {
        try {
            if (!READ_FIELDS.containsAll(args.keySet())) {
                throw new IllegalArgumentException("Unknown argument field");
            }
            final String documentId = text(args.get("documentId"), MAX_ID_LENGTH);
            final String modelId = text(args.get("modelId"), MAX_ID_LENGTH);
            final String objectId = text(args.get("objectId"), MAX_ID_LENGTH);
            final int offset = index(args.getOrDefault("offset", 0), 0, Integer.MAX_VALUE);
            final int limit = index(args.getOrDefault("limit", 128), 1, MAX_PAGE_ROWS);

            final McpStoredAuthoringDomain.Context current = contextSupplier.get();
            if (!documentId.equals(current.binding().get("documentId"))
                    || !modelId.equals(current.binding().get("modelId"))) {
                throw new Stale("Requested document/model is not active");
            }

            final String sessionId = McpRequestRegistry.currentSessionId();
            final McpAuthoringSnapshotStore.Entry entry;
            if (args.containsKey("snapshotId")) {
                entry = snapshots.get(text(args.get("snapshotId"), MAX_ID_LENGTH), sessionId);
                if (!entry.kind().equals(SNAPSHOT_KIND)
                        || !entry.objectId().equals(objectId)
                        || !entry.binding().equals(current.binding())) {
                    throw new Stale("Snapshot target or history changed");
                }
            } else {
                if (offset != 0) {
                    throw new IllegalArgumentException("First page must start at offset zero");
                }
                entry = capture(objectId, current, sessionId);
            }

            if (offset > entry.rows().size()) {
                throw new IllegalArgumentException("Offset exceeds snapshot row count");
            }
            int end = Math.min(
                    entry.rows().size(), offset + Math.min(limit, entry.rows().size() - offset));
            Map<String, Object> output;
            while (true) {
                final var payload = new LinkedHashMap<String, Object>();
                payload.put("ok", true);
                payload.put("objectId", objectId);
                payload.put("sourceGuid", entry.sourceGuid());
                payload.put("snapshotId", entry.snapshotId());
                payload.put("state", entry.binding());
                payload.put("coordinateSpace", COORDINATE_SPACE);
                payload.put("rows", entry.rows().subList(offset, end));
                payload.put("offset", offset);
                payload.put("totalRows", entry.rows().size());
                payload.put("nextOffset", end < entry.rows().size() ? end : null);
                output = Collections.unmodifiableMap(payload);
                if (Json.stringify(output).getBytes(StandardCharsets.UTF_8).length <= MAX_PAGE_BYTES) {
                    break;
                }
                if (end - offset <= 1) {
                    throw new Budget("Single evaluated Warp row exceeds page budget");
                }
                end = offset + (end - offset) / 2;
            }
            return envelope(output);
        } catch (RuntimeException failure) {
            return envelope(Map.of(
                    "ok",
                    false,
                    "error",
                    Map.of("code", errorCode(failure, "READ_FAILED"), "message", safeMessage(failure))));
        }
    }

    private Map<String, Object> write(final Map<String, Object> args) {
        String operationId = null;
        OperationKey key = null;
        boolean reserved = false;
        try {
            if (!WRITE_FIELDS.equals(args.keySet())) {
                throw new IllegalArgumentException("Invalid write argument fields");
            }
            final String documentId = text(args.get("documentId"), MAX_ID_LENGTH);
            final String modelId = text(args.get("modelId"), MAX_ID_LENGTH);
            operationId = text(args.get("operationId"), MAX_OPERATION_ID_LENGTH);
            final String objectId = text(args.get("objectId"), MAX_ID_LENGTH);
            final String snapshotId = text(args.get("snapshotId"), MAX_ID_LENGTH);
            final List<Point2> targetCanvas = parsePoints(args.get("canvasControlPoints"));

            final String sessionId = McpRequestRegistry.currentSessionId();
            key = new OperationKey(sessionId, operationId);
            final String fingerprint = McpDigests.canonicalJsonSha256Hex(args);
            synchronized (operations) {
                final Operation previous = operations.get(key);
                if (previous != null) {
                    return envelope(
                            previous.fingerprint().equals(fingerprint)
                                    ? previous.output()
                                    : failureOutput(
                                            operationId,
                                            "NOT_APPLIED",
                                            "OPERATION_ID_CONFLICT",
                                            "Operation identity already belongs to another request"));
                }
            }

            final McpStoredAuthoringDomain.Context current = contextSupplier.get();
            if (!documentId.equals(current.binding().get("documentId"))
                    || !modelId.equals(current.binding().get("modelId"))) {
                throw new Stale("Requested document/model is not active");
            }

            final McpAuthoringSnapshotStore.Entry entry = snapshots.get(snapshotId, sessionId);
            if (!entry.kind().equals(SNAPSHOT_KIND)
                    || !entry.objectId().equals(objectId)
                    || !entry.binding().equals(current.binding())
                    || !(entry.nativeSnapshot() instanceof WarpEvaluationSnapshot expected)) {
                throw new Stale("Snapshot target or history changed");
            }
            if (targetCanvas.size() != expected.canvasControlPoints().size()) {
                throw new IllegalArgumentException("Canvas control point count does not match Warp grid");
            }

            final WarpDeformer warp = findWarp(current, objectId);
            final var transactions = cubism.authoringTransactions();
            synchronized (operations) {
                if (McpWriteResults.sessionEntryCount(operations, OperationKey::sessionId, sessionId)
                        >= MAX_OPERATIONS) {
                    return envelope(failureOutput(
                            operationId,
                            "NOT_APPLIED",
                            "RESULT_STORE_FULL",
                            "Operation result store is full for this session"));
                }
                operations.put(
                        key,
                        new Operation(
                                fingerprint,
                                failureOutput(operationId, "RUNNING", "RUNNING", "Host transaction is running")));
                reserved = true;
            }

            final var txResult = transactions.execute(AuthoringTransactionOptions.of(TRANSACTION_LABEL), () -> {
                warp.setCurrentKeyformCanvasPositions(expected, targetCanvas);
                return Boolean.TRUE;
            });

            String outcome =
                    switch (txResult.outcome()) {
                        case COMMITTED -> "APPLIED";
                        case NO_CHANGE -> "NO_CHANGE";
                        case ROLLED_BACK -> "ROLLED_BACK";
                        case RECOVERY_FAILED -> "OUTCOME_UNKNOWN";
                        default -> "NOT_APPLIED";
                    };

            boolean readbackVerified = false;
            Double maxResidual = null;
            Map<String, Object> postState = null;
            String currentKeyformGuid = expected.currentKeyformGuid().orElse(null);

            if (txResult.successful()) {
                try {
                    final McpStoredAuthoringDomain.Context afterContext = contextSupplier.get();
                    postState = afterContext.binding();
                    final WarpEvaluationSnapshot afterSnapshot =
                            findWarp(afterContext, objectId).evaluationSnapshot();
                    currentKeyformGuid = afterSnapshot.currentKeyformGuid().orElse(null);
                    maxResidual = maxResidual(afterSnapshot.canvasControlPoints(), targetCanvas);
                    readbackVerified = true;
                } catch (RuntimeException ignored) {
                    outcome = "APPLIED_WITH_READBACK_WARNING";
                }
            }

            final Map<String, Object> terminal;
            if (txResult.successful()) {
                final var payload = new LinkedHashMap<String, Object>();
                payload.put("ok", true);
                payload.put("operationId", operationId);
                payload.put("outcome", outcome);
                payload.put("objectId", objectId);
                payload.put("sourceGuid", expected.sourceGuid());
                payload.put("currentKeyformGuid", currentKeyformGuid);
                payload.put("appliedPointCount", targetCanvas.size());
                payload.put("readbackVerified", readbackVerified);
                payload.put("maxCanvasResidual", maxResidual);
                payload.put("state", postState);
                payload.put("transactionOutcome", txResult.outcome().name());
                terminal = Collections.unmodifiableMap(payload);
            } else {
                terminal = failureOutput(
                        operationId,
                        outcome,
                        "WRITE_FAILED",
                        "Canvas-space Warp write did not commit: "
                                + txResult.outcome().name());
            }
            synchronized (operations) {
                operations.put(key, new Operation(fingerprint, terminal));
            }
            return envelope(terminal);
        } catch (RuntimeException failure) {
            final Map<String, Object> output =
                    failureOutput(operationId, "NOT_APPLIED", errorCode(failure, "WRITE_FAILED"), safeMessage(failure));
            if (reserved && key != null) {
                synchronized (operations) {
                    operations.remove(key);
                }
            }
            return envelope(output);
        }
    }

    private McpAuthoringSnapshotStore.Entry capture(
            final String objectId, final McpStoredAuthoringDomain.Context current, final String sessionId) {
        final WarpDeformer warp = findWarp(current, objectId);
        final WarpEvaluationSnapshot snapshot = warp.evaluationSnapshot();
        if (!snapshot.deformerId().value().equals(objectId)) {
            throw new Stale("Warp identity changed during evaluation read");
        }
        final List<Map<String, Object>> rows = projectRows(current, warp, snapshot);
        final int bytes = Json.stringify(rows).getBytes(StandardCharsets.UTF_8).length;
        if (bytes > McpAuthoringSnapshotStore.MAX_ENTRY_BYTES) {
            throw new Budget("Evaluated Warp snapshot exceeds byte budget");
        }
        if (!current.binding().equals(contextSupplier.get().binding())) {
            throw new Stale("Document history changed during evaluation read");
        }
        return snapshots.put(
                sessionId, current.binding(), SNAPSHOT_KIND, objectId, snapshot.sourceGuid(), snapshot, rows, bytes);
    }

    private static List<Map<String, Object>> projectRows(
            final McpStoredAuthoringDomain.Context current,
            final WarpDeformer warp,
            final WarpEvaluationSnapshot snapshot) {
        final var rows = new ArrayList<Map<String, Object>>();
        final var meta = new LinkedHashMap<String, Object>();
        meta.put("kind", "warp_evaluated_meta");
        meta.put("rows", snapshot.rows());
        meta.put("columns", snapshot.columns());
        meta.put("quadTransform", snapshot.quadTransform());
        meta.put("controlPointCount", snapshot.canvasControlPoints().size());
        meta.put("parentPartId", warp.parentPartId().map(value -> value.value()).orElse(null));
        meta.put(
                "parentDeformerId",
                warp.parentDeformerId().map(value -> value.value()).orElse(null));
        meta.put("currentKeyformGuid", snapshot.currentKeyformGuid().orElse(null));
        meta.put("currentKeyformStored", snapshot.currentKeyformStored());
        meta.put("currentKeyformIsDefault", snapshot.currentKeyformIsDefault());
        meta.put("defaultKeyformLocked", snapshot.defaultKeyformLocked());
        meta.put("hasMorphTargets", snapshot.hasMorphTargets());
        meta.put("canvas", readCanvasMetrics(current));
        rows.add(Collections.unmodifiableMap(meta));

        final List<Point2> canvasPoints = snapshot.canvasControlPoints();
        final List<Point2> localPoints = snapshot.localControlPoints();
        for (int start = 0; start < canvasPoints.size(); start += CHUNK_SIZE) {
            final int end = Math.min(canvasPoints.size(), start + CHUNK_SIZE);
            final var chunk = new LinkedHashMap<String, Object>();
            chunk.put("kind", "warp_evaluated_chunk");
            chunk.put("startIndex", start);
            chunk.put("canvasControlPoints", projectPoints(canvasPoints.subList(start, end)));
            chunk.put("localControlPoints", projectPoints(localPoints.subList(start, end)));
            rows.add(Collections.unmodifiableMap(chunk));
        }
        return List.copyOf(rows);
    }

    private static Map<String, Object> readCanvasMetrics(final McpStoredAuthoringDomain.Context current) {
        try {
            final Canvas canvas = current.model().canvas();
            if (canvas == null) {
                return null;
            }
            final var map = new LinkedHashMap<String, Object>();
            map.put("widthPixels", (double) canvas.widthPixels());
            map.put("heightPixels", (double) canvas.heightPixels());
            map.put("originXPixels", (double) canvas.originXPixels());
            map.put("originYPixels", (double) canvas.originYPixels());
            map.put("pixelsPerUnit", (double) canvas.pixelsPerUnit());
            return Collections.unmodifiableMap(map);
        } catch (UnsupportedOperationException unavailable) {
            return null;
        }
    }

    private static List<Map<String, Object>> projectPoints(final List<Point2> points) {
        final var result = new ArrayList<Map<String, Object>>(points.size());
        for (Point2 point : points) {
            result.add(Map.of("x", (double) point.x(), "y", (double) point.y()));
        }
        return List.copyOf(result);
    }

    private static WarpDeformer findWarp(final McpStoredAuthoringDomain.Context current, final String objectId) {
        final Deformer deformer = current.model().deformers().find(new DeformerId(objectId));
        if (deformer instanceof WarpDeformer warp) {
            return warp;
        }
        throw new IllegalArgumentException("Object is not a Warp deformer");
    }

    private static List<Point2> parsePoints(final Object raw) {
        if (!(raw instanceof List<?> list) || list.size() < 4 || list.size() > MAX_WRITE_POINTS) {
            throw new IllegalArgumentException("Invalid canvasControlPoints list");
        }
        final var points = new ArrayList<Point2>(list.size());
        for (Object item : list) {
            if (!(item instanceof Map<?, ?> map) || !Set.of("x", "y").equals(map.keySet())) {
                throw new IllegalArgumentException("Each control point must contain finite x and y");
            }
            points.add(new Point2(finiteFloat(map.get("x")), finiteFloat(map.get("y"))));
        }
        return List.copyOf(points);
    }

    private static float finiteFloat(final Object raw) {
        if (!(raw instanceof Number number)) {
            throw new IllegalArgumentException("Coordinate must be a finite number");
        }
        final double value = number.doubleValue();
        final float converted = (float) value;
        if (!Double.isFinite(value) || !Float.isFinite(converted)) {
            throw new IllegalArgumentException("Coordinate must be a finite float");
        }
        return converted;
    }

    private static double maxResidual(final List<Point2> actual, final List<Point2> target) {
        double max = 0.0;
        final int count = Math.min(actual.size(), target.size());
        for (int i = 0; i < count; i++) {
            final double dist = Math.hypot(
                    actual.get(i).x() - target.get(i).x(),
                    actual.get(i).y() - target.get(i).y());
            if (dist > max) {
                max = dist;
            }
        }
        return max;
    }

    private static String text(final Object raw, final int maxLength) {
        if (!(raw instanceof String value)
                || value.isBlank()
                || value.length() > maxLength
                || value.chars().anyMatch(Character::isISOControl)) {
            throw new IllegalArgumentException("Invalid string argument");
        }
        return value;
    }

    private static int index(final Object raw, final int minimum, final int maximum) {
        if (!(raw instanceof Number number)) {
            throw new IllegalArgumentException("Invalid integer argument");
        }
        final int value;
        try {
            value = new BigDecimal(number.toString()).intValueExact();
        } catch (ArithmeticException | NumberFormatException failure) {
            throw new IllegalArgumentException("Invalid integer argument", failure);
        }
        if (value < minimum || value > maximum) {
            throw new IllegalArgumentException("Integer argument out of bounds");
        }
        return value;
    }

    private static Map<String, Object> failureOutput(
            final String operationId, final String outcome, final String code, final String message) {
        final var output = new LinkedHashMap<String, Object>();
        output.put("ok", false);
        output.put("operationId", operationId);
        output.put("outcome", outcome);
        output.put("error", Map.of("code", code, "message", message));
        return Collections.unmodifiableMap(output);
    }

    private static String errorCode(final RuntimeException failure, final String fallback) {
        if (failure instanceof Stale || failure instanceof McpStoredAuthoringDomain.Stale) {
            return "STALE_STATE";
        }
        if (failure instanceof McpStoredAuthoringDomain.NoModel) {
            return "NO_ACTIVE_MODEL";
        }
        if (failure instanceof NoSuchElementException) {
            return "NOT_FOUND";
        }
        if (failure instanceof Budget) {
            return "BUDGET_EXCEEDED";
        }
        if (failure instanceof SecurityException
                || failure instanceof dev.turboism.sdk.permission.CubismPermissionException) {
            return "PERMISSION_DENIED";
        }
        if (failure instanceof UnsupportedOperationException) {
            return "UNAVAILABLE";
        }
        if (failure instanceof IllegalArgumentException) {
            return "INVALID_ARGUMENT";
        }
        if (failure instanceof IllegalStateException) {
            return "PREFLIGHT_FAILED";
        }
        return fallback;
    }

    private static String safeMessage(final RuntimeException failure) {
        final String message = failure.getMessage();
        return (message == null || message.isBlank()) ? failure.getClass().getSimpleName() : message;
    }

    /** Releases every retained operation owned by a closed or expired session. */
    void dropSession(final String sessionId) {
        synchronized (operations) {
            operations.keySet().removeIf(key -> key.sessionId().equals(sessionId));
        }
    }

    private record OperationKey(String sessionId, String operationId) {}

    private record Operation(String fingerprint, Map<String, Object> output) {}

    private static final class Stale extends IllegalStateException {
        Stale(final String message) {
            super(message);
        }
    }

    private static final class Budget extends IllegalArgumentException {
        Budget(final String message) {
            super(message);
        }
    }
}
