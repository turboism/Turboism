package dev.turboism.plugin.mcp.domain.session;

import static dev.turboism.plugin.mcp.support.McpSchemas.*;
import static dev.turboism.plugin.mcp.support.McpWriteResults.envelope;

import dev.turboism.plugin.ioutils.PluginSha256;
import dev.turboism.plugin.mcp.domain.common.McpListQuery;
import dev.turboism.plugin.mcp.domain.common.McpStoredAuthoringDomain;
import dev.turboism.plugin.mcp.domain.common.McpToolCatalog;
import dev.turboism.plugin.mcp.geometry.McpBoundsUtils;
import dev.turboism.plugin.mcp.support.McpDomainSupport;
import dev.turboism.plugin.mcp.support.McpExpectedState;
import dev.turboism.plugin.mcp.support.McpOperationEffect;
import dev.turboism.plugin.mcp.support.McpToolArgParsers;
import dev.turboism.plugin.mcp.support.McpVersionSupport;
import dev.turboism.plugin.mcp.support.ReviewedVersions;
import dev.turboism.plugin.mcp.transport.McpExecutionAffinity;
import dev.turboism.plugin.mcp.transport.McpExecutionBridge;
import dev.turboism.plugin.mcp.transport.McpRegisteredTool;
import dev.turboism.sdk.cubism.event.ProjectDocumentLifecycleEvent;
import dev.turboism.sdk.cubism.model.Canvas;
import dev.turboism.sdk.cubism.model.CubismModel;
import dev.turboism.sdk.cubism.model.Deformer;
import dev.turboism.sdk.cubism.model.Drawable;
import dev.turboism.sdk.cubism.model.Parameter;
import dev.turboism.sdk.cubism.model.Part;
import dev.turboism.sdk.cubism.model.PartId;
import dev.turboism.sdk.cubism.model.Point2;
import dev.turboism.sdk.cubism.model.RotationDeformer;
import dev.turboism.sdk.cubism.model.RotationDeformerForm;
import dev.turboism.sdk.cubism.model.WarpDeformer;
import dev.turboism.sdk.cubism.model.WarpGrid;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.function.Supplier;

/**
 * Provides a resilient single-call spatial summary for Parts, Deformers, and ArtMeshes.
 * Computes canvas-space bounding boxes even for empty layers and deformer-nested meshes.
 */
public final class McpSpatialSummaryDomain {

    /** Cross-package constant or field for read. */
    public static final String READ = "turboism.authoring.spatial_summary.read";

    /** Constant or field for default max cache entries. */
    public static final int DEFAULT_MAX_CACHE_ENTRIES = 8;

    private static final float CACHE_LOAD_FACTOR = 0.75f;
    private static final int MAX_PART_FILTER_IDS = 128;
    private static final int MAX_ART_MESH_ROWS = 1024;
    private static final int MAX_TEXT_LENGTH = 4096;
    private static final int MAX_ID_LENGTH = 256;
    private static final double HALF = 0.5;
    private static final String COORDINATE_SPACE = "native SDK canvas coordinates";
    private static final Set<String> ALLOWED_FIELDS = Set.of(
            McpListQuery.CONTAINS,
            McpListQuery.PAGE,
            McpListQuery.SIZE,
            McpListQuery.EXPECTED_STATE,
            "documentId",
            "modelId",
            "partIds",
            "nameContains",
            "includeDescendantParts",
            "includeArtMeshes",
            "includeDeformers",
            "includeBindings");

    private final McpExecutionBridge execution;
    private final Supplier<McpStoredAuthoringDomain.Context> contextSupplier;
    private final int maxCacheEntries;
    private final LinkedHashMap<SnapshotCacheKey, SpatialSnapshot> snapshotCache;

    /**
     * Creates a new {@code McpSpatialSummaryDomain} instance.
     *
     * @param execution the execution
     * @param contextSupplier the context supplier
     */
    public McpSpatialSummaryDomain(
            final McpExecutionBridge execution, final Supplier<McpStoredAuthoringDomain.Context> contextSupplier) {
        this(execution, contextSupplier, DEFAULT_MAX_CACHE_ENTRIES);
    }

    /**
     * Creates a new {@link McpSpatialSummaryDomain} instance.
     *
     * @param execution execution
     * @param contextSupplier context supplier
     * @param maxCacheEntries max cache entries
     */
    public McpSpatialSummaryDomain(
            final McpExecutionBridge execution,
            final Supplier<McpStoredAuthoringDomain.Context> contextSupplier,
            final int maxCacheEntries) {
        this.execution = Objects.requireNonNull(execution, "execution");
        this.contextSupplier = Objects.requireNonNull(contextSupplier, "contextSupplier");
        if (maxCacheEntries < 0) {
            throw new IllegalArgumentException("maxCacheEntries must be non-negative");
        }
        this.maxCacheEntries = maxCacheEntries;
        this.snapshotCache = new LinkedHashMap<>(Math.max(1, maxCacheEntries) + 1, CACHE_LOAD_FACTOR, true) {
            @Override
            protected boolean removeEldestEntry(final Map.Entry<SnapshotCacheKey, SpatialSnapshot> eldest) {
                return size() > McpSpatialSummaryDomain.this.maxCacheEntries;
            }
        };
    }

    /**
     * Invalidates cached spatial summaries when a project document lifecycle transition occurs.
     *
     * @param event the completed project document lifecycle event
     */
    public void onProjectDocumentLifecycle(final ProjectDocumentLifecycleEvent.After event) {
        if (event == null || !event.succeeded()) {
            return;
        }
        if (event.operation() != ProjectDocumentLifecycleEvent.Operation.SAVE) {
            clearCache();
        }
    }

    void clearCache() {
        synchronized (snapshotCache) {
            snapshotCache.clear();
        }
    }

    int cacheSizeForTests() {
        synchronized (snapshotCache) {
            return snapshotCache.size();
        }
    }

    /**
     * Handles tools.
     *
     * @return the result
     */
    public McpToolCatalog tools() {
        final List<String> versions =
                ReviewedVersions.since("5.0.00").stream().sorted().toList();
        return McpToolCatalog.of(List.of(McpRegisteredTool.typed(
                definition(),
                McpOperationEffect.READ,
                McpExecutionAffinity.UI_THREAD,
                true,
                McpVersionSupport.exact(
                        "cubism.editor-model.objects.read",
                        versions,
                        List.of(McpVersionSupport.OperationSupport.available(
                                "spatial_summary",
                                McpOperationEffect.READ,
                                true,
                                McpVersionSupport.UndoVerification.NOT_APPLICABLE,
                                versions,
                                "Read-only canvas bounding-box summary of Parts, Deformers, and ArtMeshes."))),
                execution,
                this::read)));
    }

    private Map<String, Object> read(final Map<String, Object> args) {
        try {
            if (!ALLOWED_FIELDS.containsAll(args.keySet())) {
                return error("INVALID_ARGUMENT", "Unknown argument field");
            }
            final String expectedDocumentId = optionalText(args, "documentId");
            final String expectedModelId = optionalText(args, "modelId");
            final List<String> requestedPartIds = optionalPartIds(args);
            final String nameFilter = optionalText(args, "nameContains");
            final var query = new McpListQuery(args, nameFilter);
            final boolean includeDescendants = McpToolArgParsers.optionalBoolean(args, "includeDescendantParts", true);
            final boolean includeArtMeshes = McpToolArgParsers.optionalBoolean(args, "includeArtMeshes", false);
            final boolean includeDeformers = McpToolArgParsers.optionalBoolean(args, "includeDeformers", true);
            final boolean includeBindings = McpToolArgParsers.optionalBoolean(args, "includeBindings", false);

            final McpStoredAuthoringDomain.Context active = contextSupplier.get();
            final Map<String, Object> binding = active.binding();
            if (expectedDocumentId != null && !expectedDocumentId.equals(binding.get("documentId"))) {
                return error("STALE_STATE", "Requested documentId is not active. " + McpListQuery.STALE_RECOVERY_HINT);
            }
            if (expectedModelId != null && !expectedModelId.equals(binding.get("modelId"))) {
                return error("STALE_STATE", "Requested modelId is not active. " + McpListQuery.STALE_RECOVERY_HINT);
            }
            final McpExpectedState.Snapshot snapshot = query.resolveState(binding);

            final CubismModel model = active.model();
            final SpatialSnapshot spatialSnapshot = resolveSpatialSnapshot(model, snapshot, includeBindings);

            final Set<String> allowedPartIds =
                    resolveAllowedParts(requestedPartIds, spatialSnapshot.childParts(), includeDescendants);

            final List<Map<String, Object>> artMeshRows = new ArrayList<>();
            boolean artMeshesTruncated = false;
            if (includeArtMeshes) {
                for (ArtMeshEntry entry : spatialSnapshot.artMeshes()) {
                    final String partId = entry.partId();
                    if ((allowedPartIds == null || (partId != null && allowedPartIds.contains(partId)))
                            && query.accept(entry.id(), entry.name())) {
                        if (artMeshRows.size() < MAX_ART_MESH_ROWS) {
                            artMeshRows.add(entry.row());
                        } else {
                            artMeshesTruncated = true;
                        }
                    }
                }
            }

            final List<Map<String, Object>> partRows = new ArrayList<>();
            for (PartEntry entry : spatialSnapshot.parts()) {
                if (allowedPartIds != null && !allowedPartIds.contains(entry.id())) {
                    continue;
                }
                if (!query.accept(entry.id(), entry.name())) {
                    continue;
                }
                partRows.add(entry.row());
            }

            final List<Map<String, Object>> deformerRows = new ArrayList<>();
            if (includeDeformers) {
                for (DeformerEntry entry : spatialSnapshot.warpDeformers()) {
                    if (query.accept(entry.id(), entry.name())) {
                        deformerRows.add(entry.row());
                    }
                }
                for (DeformerEntry entry : spatialSnapshot.rotationDeformers()) {
                    if (query.accept(entry.id(), entry.name())) {
                        deformerRows.add(entry.row());
                    }
                }
            }

            return envelope(query.finish(
                    linked(
                            entry("ok", true),
                            entry("state", binding),
                            entry("coordinateSpace", COORDINATE_SPACE),
                            entry("canvas", spatialSnapshot.canvasInfo()),
                            entry("modelBounds", spatialSnapshot.modelBounds()),
                            entry("counts", spatialSnapshot.counts()),
                            entry("parts", List.copyOf(partRows)),
                            entry("deformers", List.copyOf(deformerRows)),
                            entry("artMeshes", List.copyOf(artMeshRows)),
                            entry("artMeshesTruncated", artMeshesTruncated)),
                    snapshot));
        } catch (McpExpectedState.ValidationException failure) {
            return error(failure.code(), failure.getMessage());
        } catch (IllegalArgumentException failure) {
            return error("INVALID_ARGUMENT", failure.getMessage());
        } catch (UnsupportedOperationException failure) {
            if (args.containsKey(McpListQuery.EXPECTED_STATE)) {
                return error("HISTORY_UNAVAILABLE", "Native Undo history is unavailable");
            }
            final String detail =
                    failure.getMessage() == null ? failure.getClass().getSimpleName() : failure.getMessage();
            return error("UNAVAILABLE", "Spatial summary is unavailable for the active model: " + detail);
        } catch (RuntimeException failure) {
            final String detail =
                    failure.getMessage() == null ? failure.getClass().getSimpleName() : failure.getMessage();
            return error("UNAVAILABLE", "Spatial summary is unavailable for the active model: " + detail);
        }
    }

    private SpatialSnapshot resolveSpatialSnapshot(
            final CubismModel model, final McpExpectedState.Snapshot snapshot, final boolean includeBindings) {
        if (snapshot == null || maxCacheEntries == 0) {
            return buildSpatialSnapshot(model, includeBindings);
        }
        final String parameterFingerprint = computeParameterFingerprint(model);
        if (parameterFingerprint == null) {
            return buildSpatialSnapshot(model, includeBindings);
        }
        final SnapshotCacheKey key = new SnapshotCacheKey(snapshot, parameterFingerprint, includeBindings);
        synchronized (snapshotCache) {
            final SpatialSnapshot cached = snapshotCache.get(key);
            if (cached != null) {
                return cached;
            }
        }
        final SpatialSnapshot computed = buildSpatialSnapshot(model, includeBindings);
        synchronized (snapshotCache) {
            snapshotCache.put(key, computed);
        }
        return computed;
    }

    private static String computeParameterFingerprint(final CubismModel model) {
        try {
            final List<Parameter> parameters = model.parameters().all();
            final MessageDigest digest = PluginSha256.digest();
            updateInt(digest, parameters.size());
            for (Parameter parameter : parameters) {
                final byte[] idBytes = parameter.id().value().getBytes(StandardCharsets.UTF_8);
                updateInt(digest, idBytes.length);
                digest.update(idBytes);
                updateInt(digest, Float.floatToRawIntBits(parameter.getValue()));
            }
            return PluginSha256.hex(digest);
        } catch (RuntimeException ignored) {
            return null;
        }
    }

    private static void updateInt(final MessageDigest digest, final int value) {
        digest.update((byte) (value >>> 24));
        digest.update((byte) (value >>> 16));
        digest.update((byte) (value >>> 8));
        digest.update((byte) value);
    }

    private static SpatialSnapshot buildSpatialSnapshot(final CubismModel model, final boolean includeBindings) {
        final Map<String, Object> canvasInfo = safeCanvas(model);
        final List<Part> allParts = model.parts().all();
        final List<Drawable> allDrawables = model.drawables().all();
        final List<WarpDeformer> allWarps = model.warpDeformers().all();
        final List<RotationDeformer> allRotations = model.rotationDeformers().all();

        final Map<String, List<String>> mutableChildParts = new HashMap<>();
        final Map<String, String> parentPartOfPart = new HashMap<>(allParts.size());
        for (Part part : allParts) {
            final String id = part.id().value();
            final String parentId = safeParentPartId(part);
            parentPartOfPart.put(id, parentId);
            if (parentId != null) {
                mutableChildParts
                        .computeIfAbsent(parentId, ignored -> new ArrayList<>())
                        .add(id);
            }
        }
        final Map<String, List<String>> immutableChildParts = new HashMap<>(mutableChildParts.size());
        for (Map.Entry<String, List<String>> entry : mutableChildParts.entrySet()) {
            immutableChildParts.put(entry.getKey(), List.copyOf(entry.getValue()));
        }

        final Map<String, List<String>> ancestorsByPart = computeAncestorsByPart(parentPartOfPart);
        final BoundsAccumulator modelBounds = new BoundsAccumulator();
        final Map<String, PartStats> partStatsById = new LinkedHashMap<>(allParts.size());
        for (Part part : allParts) {
            partStatsById.put(part.id().value(), new PartStats());
        }

        final List<ArtMeshEntry> artMeshes = new ArrayList<>(allDrawables.size());
        for (Drawable drawable : allDrawables) {
            final String parentDeformerId = safeParentDeformerId(drawable);
            final McpBoundsUtils.MeshMeasurement measured =
                    McpBoundsUtils.measureDrawable(drawable, parentDeformerId != null);
            final BoundsAccumulator meshBounds = new BoundsAccumulator();
            measured.bounds().ifPresent(b -> {
                meshBounds.includePoint(b.minX(), b.minY());
                meshBounds.includePoint(b.maxX(), b.maxY());
            });
            modelBounds.include(meshBounds);

            final String partId = safeParentPartId(drawable);
            final int drawOrder = safeDrawOrder(drawable);
            if (partId != null) {
                final PartStats direct = partStatsById.get(partId);
                if (direct != null) {
                    direct.directMeshCount++;
                }
                final List<String> ancestors = ancestorsByPart.get(partId);
                if (ancestors != null) {
                    for (String ancestorId : ancestors) {
                        final PartStats stats = partStatsById.get(ancestorId);
                        if (stats != null) {
                            stats.totalMeshCount++;
                            stats.bounds.include(meshBounds);
                            stats.includeDrawOrder(drawOrder);
                        }
                    }
                }
            }

            final String drawableId = drawable.id().value();
            final String drawableName = safeName(drawable);
            artMeshes.add(new ArtMeshEntry(
                    drawableId,
                    drawableName,
                    partId,
                    artMeshRow(
                            drawableId,
                            drawableName,
                            drawable,
                            partId,
                            parentDeformerId,
                            drawOrder,
                            measured.vertexCount(),
                            meshBounds,
                            includeBindings)));
        }

        final List<PartEntry> parts = new ArrayList<>(allParts.size());
        for (Part part : allParts) {
            final String id = part.id().value();
            final String name = safeName(part);
            final PartStats stats = partStatsById.get(id);
            final Map<String, Object> row = Collections.unmodifiableMap(linked(
                    entry("id", id),
                    entry("name", name),
                    entry("parentId", parentPartOfPart.get(id)),
                    entry("visible", safeVisible(part)),
                    entry("directArtMeshCount", stats.directMeshCount),
                    entry("totalArtMeshCount", stats.totalMeshCount),
                    entry("drawOrderMin", stats.hasDrawOrder ? stats.drawOrderMin : null),
                    entry("drawOrderMax", stats.hasDrawOrder ? stats.drawOrderMax : null),
                    entry("bounds", stats.bounds.toMapOrNull())));
            parts.add(new PartEntry(id, name, row));
        }

        final Set<String> warpIds = new HashSet<>(allWarps.size());
        for (WarpDeformer warp : allWarps) {
            warpIds.add(warp.id().value());
        }
        final List<DeformerEntry> warpDeformers = new ArrayList<>(allWarps.size());
        for (WarpDeformer warp : allWarps) {
            final String id = warp.id().value();
            final String name = safeName(warp);
            warpDeformers.add(new DeformerEntry(id, name, warpRow(id, name, warp, warpIds, includeBindings)));
        }
        final List<DeformerEntry> rotationDeformers = new ArrayList<>(allRotations.size());
        for (RotationDeformer rotation : allRotations) {
            final String id = rotation.id().value();
            final String name = safeName(rotation);
            rotationDeformers.add(
                    new DeformerEntry(id, name, rotationRow(id, name, rotation, warpIds, includeBindings)));
        }

        final Map<String, Object> counts = Collections.unmodifiableMap(linked(
                entry("parts", allParts.size()),
                entry("artMeshes", allDrawables.size()),
                entry("warpDeformers", allWarps.size()),
                entry("rotationDeformers", allRotations.size())));

        return new SpatialSnapshot(
                canvasInfo,
                modelBounds.toMapOrNull(),
                counts,
                Map.copyOf(immutableChildParts),
                List.copyOf(parts),
                List.copyOf(artMeshes),
                List.copyOf(warpDeformers),
                List.copyOf(rotationDeformers));
    }

    /**
     * Precomputes cycle-safe ancestor part chains (inclusive of the part itself) for every known part ID.
     * Uses an iterative walk with memoization so deep trees never overflow the call stack.
     */
    static Map<String, List<String>> computeAncestorsByPart(final Map<String, String> parentPartOfPart) {
        final Map<String, List<String>> ancestorsByPart = new HashMap<>(parentPartOfPart.size());
        final List<String> path = new ArrayList<>();
        final Map<String, Integer> indexInPath = new HashMap<>();
        for (String startId : parentPartOfPart.keySet()) {
            if (ancestorsByPart.containsKey(startId)) {
                continue;
            }
            path.clear();
            indexInPath.clear();
            String cursor = startId;
            while (cursor != null
                    && parentPartOfPart.containsKey(cursor)
                    && !ancestorsByPart.containsKey(cursor)
                    && !indexInPath.containsKey(cursor)) {
                indexInPath.put(cursor, path.size());
                path.add(cursor);
                cursor = parentPartOfPart.get(cursor);
            }

            if (cursor != null && indexInPath.containsKey(cursor)) {
                final int cycleStart = indexInPath.get(cursor);
                final int pathSize = path.size();
                final int cycleLen = pathSize - cycleStart;
                for (int k = cycleStart; k < pathSize; k++) {
                    final List<String> cycleChain = new ArrayList<>(cycleLen);
                    for (int j = k; j < pathSize; j++) {
                        cycleChain.add(path.get(j));
                    }
                    for (int j = cycleStart; j < k; j++) {
                        cycleChain.add(path.get(j));
                    }
                    ancestorsByPart.put(path.get(k), List.copyOf(cycleChain));
                }
                for (int i = cycleStart - 1; i >= 0; i--) {
                    ancestorsByPart.put(path.get(i), List.copyOf(path.subList(i, pathSize)));
                }
            } else {
                final List<String> tail = cursor == null ? List.of() : ancestorsByPart.getOrDefault(cursor, List.of());
                final int pathSize = path.size();
                for (int i = pathSize - 1; i >= 0; i--) {
                    if (tail.isEmpty()) {
                        ancestorsByPart.put(path.get(i), List.copyOf(path.subList(i, pathSize)));
                    } else {
                        final List<String> chain = new ArrayList<>((pathSize - i) + tail.size());
                        for (int j = i; j < pathSize; j++) {
                            chain.add(path.get(j));
                        }
                        chain.addAll(tail);
                        ancestorsByPart.put(path.get(i), List.copyOf(chain));
                    }
                }
            }
        }
        return ancestorsByPart;
    }

    private static Map<String, Object> safeCanvas(final CubismModel model) {
        try {
            final Canvas canvas = model.canvas();
            return Collections.unmodifiableMap(linked(
                    entry("widthPixels", (double) canvas.widthPixels()),
                    entry("heightPixels", (double) canvas.heightPixels()),
                    entry("pixelsPerUnit", (double) canvas.pixelsPerUnit()),
                    entry("originXPixels", (double) canvas.originXPixels()),
                    entry("originYPixels", (double) canvas.originYPixels())));
        } catch (RuntimeException ignored) {
            return null;
        }
    }

    private static Set<String> resolveAllowedParts(
            final List<String> requestedPartIds,
            final Map<String, List<String>> childParts,
            final boolean includeDescendants) {
        if (requestedPartIds == null) {
            return null;
        }
        final Set<String> allowed = new HashSet<>(requestedPartIds);
        if (!includeDescendants) {
            return allowed;
        }
        final ArrayDeque<String> queue = new ArrayDeque<>(requestedPartIds);
        while (!queue.isEmpty()) {
            final String current = queue.poll();
            for (String child : childParts.getOrDefault(current, List.of())) {
                if (allowed.add(child)) {
                    queue.add(child);
                }
            }
        }
        return allowed;
    }

    private static Map<String, Object> artMeshRow(
            final String id,
            final String name,
            final Drawable drawable,
            final String partId,
            final String parentDeformerId,
            final int drawOrder,
            final int vertexCount,
            final BoundsAccumulator bounds,
            final boolean includeBindings) {
        final LinkedHashMap<String, Object> row = linked(
                entry("id", id),
                entry("name", name),
                entry("parentPartId", partId),
                entry("parentDeformerId", parentDeformerId),
                entry("visible", safeVisible(drawable)),
                entry("drawOrder", drawOrder),
                entry("opacity", safeOpacity(drawable)),
                entry("vertexCount", vertexCount),
                entry("bounds", bounds.toMapOrNull()));
        if (includeBindings) {
            row.put("parameterIds", safeParameterIds(drawable));
        }
        return Collections.unmodifiableMap(row);
    }

    private static Map<String, Object> warpRow(
            final String id,
            final String name,
            final WarpDeformer warp,
            final Set<String> warpIds,
            final boolean includeBindings) {
        final BoundsAccumulator bounds = new BoundsAccumulator();
        Integer rows = null;
        Integer columns = null;
        try {
            final WarpGrid grid = warp.grid();
            rows = grid.rows();
            columns = grid.columns();
            for (Point2 point : grid.controlPoints()) {
                bounds.includePoint(point.x(), point.y());
            }
        } catch (RuntimeException ignored) {
            // Preserve deformer metadata even if grid read fails on a specific host object.
        }
        final ParentRef parent = parentOf(warp);
        final String coordSpace =
                "deformer".equals(parent.kind()) && warpIds.contains(parent.id()) ? "WARP_NORMALIZED" : "LOCAL_PIXELS";
        final LinkedHashMap<String, Object> row = linked(
                entry("kind", "warp_deformer"),
                entry("id", id),
                entry("name", name),
                entry("parentKind", parent.kind()),
                entry("parentId", parent.id()),
                entry("storedCoordinateSpace", coordSpace),
                entry("bounds", bounds.toMapOrNull()),
                entry("originX", null),
                entry("originY", null),
                entry("angle", null),
                entry("scale", null),
                entry("rows", rows),
                entry("columns", columns));
        if (includeBindings) {
            row.put("parameterIds", safeParameterIds(warp));
        }
        return Collections.unmodifiableMap(row);
    }

    private static Map<String, Object> rotationRow(
            final String id,
            final String name,
            final RotationDeformer rotation,
            final Set<String> warpIds,
            final boolean includeBindings) {
        Double originX = null;
        Double originY = null;
        Double angle = null;
        Double scale = null;
        try {
            final RotationDeformerForm form = rotation.form();
            originX = (double) form.originX();
            originY = (double) form.originY();
            angle = (double) form.angle();
            scale = (double) form.scale();
        } catch (RuntimeException ignored) {
            // Preserve deformer metadata if form read fails.
        }
        final ParentRef parent = parentOf(rotation);
        final String coordSpace =
                "deformer".equals(parent.kind()) && warpIds.contains(parent.id()) ? "WARP_NORMALIZED" : "LOCAL_PIXELS";
        final LinkedHashMap<String, Object> row = linked(
                entry("kind", "rotation_deformer"),
                entry("id", id),
                entry("name", name),
                entry("parentKind", parent.kind()),
                entry("parentId", parent.id()),
                entry("storedCoordinateSpace", coordSpace),
                entry("bounds", null),
                entry("originX", originX),
                entry("originY", originY),
                entry("angle", angle),
                entry("scale", scale),
                entry("rows", null),
                entry("columns", null));
        if (includeBindings) {
            row.put("parameterIds", safeParameterIds(rotation));
        }
        return Collections.unmodifiableMap(row);
    }

    private static List<String> safeParameterIds(final Drawable drawable) {
        try {
            return drawable.parameterIds().stream().map(id -> id.value()).toList();
        } catch (RuntimeException ignored) {
            return List.of();
        }
    }

    private static List<String> safeParameterIds(final Deformer deformer) {
        try {
            return deformer.parameterIds().stream().map(id -> id.value()).toList();
        } catch (RuntimeException ignored) {
            return List.of();
        }
    }

    private static ParentRef parentOf(final Deformer deformer) {
        final String parentDeformer = safeParentDeformerId(deformer);
        if (parentDeformer != null) {
            return new ParentRef("deformer", parentDeformer);
        }
        final String parentPart = safeParentPartId(deformer);
        if (parentPart != null) {
            return new ParentRef("part", parentPart);
        }
        return new ParentRef(null, null);
    }

    private static String safeName(final Part part) {
        try {
            return part.name();
        } catch (RuntimeException ignored) {
            return part.id().value();
        }
    }

    private static String safeName(final Drawable drawable) {
        try {
            return drawable.name();
        } catch (RuntimeException ignored) {
            return drawable.id().value();
        }
    }

    private static String safeName(final Deformer deformer) {
        try {
            return deformer.name();
        } catch (RuntimeException ignored) {
            return deformer.id().value();
        }
    }

    private static String safeParentPartId(final Part part) {
        try {
            return part.parentId().map(PartId::value).orElse(null);
        } catch (RuntimeException ignored) {
            return null;
        }
    }

    private static String safeParentPartId(final Drawable drawable) {
        try {
            return drawable.parentPartId().map(PartId::value).orElse(null);
        } catch (RuntimeException ignored) {
            return null;
        }
    }

    private static String safeParentPartId(final Deformer deformer) {
        try {
            return deformer.parentPartId().map(PartId::value).orElse(null);
        } catch (RuntimeException ignored) {
            return null;
        }
    }

    private static String safeParentDeformerId(final Drawable drawable) {
        try {
            return drawable.parentDeformerId().map(id -> id.value()).orElse(null);
        } catch (RuntimeException ignored) {
            return null;
        }
    }

    private static String safeParentDeformerId(final Deformer deformer) {
        try {
            return deformer.parentDeformerId().map(id -> id.value()).orElse(null);
        } catch (RuntimeException ignored) {
            return null;
        }
    }

    private static boolean safeVisible(final Part part) {
        try {
            return part.visible();
        } catch (RuntimeException ignored) {
            return true;
        }
    }

    private static boolean safeVisible(final Drawable drawable) {
        try {
            return drawable.visible();
        } catch (RuntimeException ignored) {
            return true;
        }
    }

    private static int safeDrawOrder(final Drawable drawable) {
        try {
            return drawable.drawOrder();
        } catch (RuntimeException ignored) {
            return 0;
        }
    }

    private static double safeOpacity(final Drawable drawable) {
        try {
            return drawable.getOpacity();
        } catch (RuntimeException ignored) {
            return 1.0;
        }
    }

    private static String optionalText(final Map<String, Object> args, final String key) {
        if (!args.containsKey(key) || args.get(key) == null) {
            return null;
        }
        return McpDomainSupport.text(args.get(key), MAX_TEXT_LENGTH);
    }

    private static List<String> optionalPartIds(final Map<String, Object> args) {
        if (!args.containsKey("partIds") || args.get("partIds") == null) {
            return null;
        }
        if (!(args.get("partIds") instanceof List<?> raw) || raw.size() > MAX_PART_FILTER_IDS) {
            throw new IllegalArgumentException("partIds must be a list of at most " + MAX_PART_FILTER_IDS + " IDs");
        }
        final List<String> ids = new ArrayList<>(raw.size());
        for (Object item : raw) {
            ids.add(McpDomainSupport.text(item, MAX_ID_LENGTH));
        }
        return List.copyOf(ids);
    }

    private static Map<String, Object> error(final String code, final String message) {
        return envelope(
                linked(entry("ok", false), entry("error", code), entry("message", message == null ? code : message)));
    }

    private static Map<String, Object> definition() {
        final Map<String, Object> boundsSchema = object(properties(
                entry("minX", numberSchema()),
                entry("minY", numberSchema()),
                entry("maxX", numberSchema()),
                entry("maxY", numberSchema()),
                entry("width", numberSchema()),
                entry("height", numberSchema()),
                entry("centerX", numberSchema()),
                entry("centerY", numberSchema())));
        final Map<String, Object> nullableBounds = nullable(boundsSchema);

        final Map<String, Object> canvasSchema = nullable(object(properties(
                entry("widthPixels", numberSchema()),
                entry("heightPixels", numberSchema()),
                entry("pixelsPerUnit", numberSchema()),
                entry("originXPixels", numberSchema()),
                entry("originYPixels", numberSchema()))));

        final Map<String, Object> partRowSchema = object(properties(
                entry("id", text(MAX_ID_LENGTH)),
                entry("name", stringSchema()),
                entry("parentId", nullableString()),
                entry("visible", booleanSchema()),
                entry("directArtMeshCount", nonNegativeInteger()),
                entry("totalArtMeshCount", nonNegativeInteger()),
                entry("drawOrderMin", nullable(Map.of("type", "integer"))),
                entry("drawOrderMax", nullable(Map.of("type", "integer"))),
                entry("bounds", nullableBounds)));

        final Map<String, Object> deformerRowSchema = object(
                properties(
                        entry("kind", enumSchema(List.of("warp_deformer", "rotation_deformer"))),
                        entry("id", text(MAX_ID_LENGTH)),
                        entry("name", stringSchema()),
                        entry("parentKind", nullable(enumSchema(List.of("part", "deformer")))),
                        entry("parentId", nullableString()),
                        entry("storedCoordinateSpace", enumSchema(List.of("WARP_NORMALIZED", "LOCAL_PIXELS"))),
                        entry("bounds", nullableBounds),
                        entry("originX", nullable(numberSchema())),
                        entry("originY", nullable(numberSchema())),
                        entry("angle", nullable(numberSchema())),
                        entry("scale", nullable(numberSchema())),
                        entry("rows", nullableNonNegativeInteger()),
                        entry("columns", nullableNonNegativeInteger()),
                        entry("parameterIds", array(stringSchema()))),
                List.of(
                        "kind",
                        "id",
                        "name",
                        "parentKind",
                        "parentId",
                        "bounds",
                        "originX",
                        "originY",
                        "angle",
                        "scale",
                        "rows",
                        "columns"));

        final Map<String, Object> artMeshRowSchema = object(
                properties(
                        entry("id", text(MAX_ID_LENGTH)),
                        entry("name", stringSchema()),
                        entry("parentPartId", nullableString()),
                        entry("parentDeformerId", nullableString()),
                        entry("visible", booleanSchema()),
                        entry("drawOrder", Map.of("type", "integer")),
                        entry("opacity", numberSchema()),
                        entry("vertexCount", nonNegativeInteger()),
                        entry("bounds", nullableBounds),
                        entry("parameterIds", array(stringSchema()))),
                List.of(
                        "id",
                        "name",
                        "parentPartId",
                        "parentDeformerId",
                        "visible",
                        "drawOrder",
                        "opacity",
                        "vertexCount",
                        "bounds"));

        final Map<String, Object> outputFields = properties(
                entry("ok", constant(true)),
                entry("state", McpDocumentFileSchemas.state()),
                entry("coordinateSpace", stringSchema()),
                entry("canvas", canvasSchema),
                entry("modelBounds", nullableBounds),
                entry(
                        "counts",
                        object(properties(
                                entry("parts", nonNegativeInteger()),
                                entry("artMeshes", nonNegativeInteger()),
                                entry("warpDeformers", nonNegativeInteger()),
                                entry("rotationDeformers", nonNegativeInteger())))),
                entry("parts", array(partRowSchema)),
                entry("deformers", array(deformerRowSchema)),
                entry("artMeshes", array(artMeshRowSchema)),
                entry("artMeshesTruncated", booleanSchema()));
        final var requiredFields = List.copyOf(outputFields.keySet());
        outputFields.put(McpListQuery.META, McpListQuery.metadataSchema());
        outputFields.put(McpListQuery.SNAPSHOT_STATE, nullable(McpExpectedState.schema()));
        outputFields.put(McpListQuery.SNAPSHOT_STATE_AVAILABILITY, enumSchema(List.of("AVAILABLE", "UNAVAILABLE")));
        final var okOutput = object(outputFields, requiredFields);

        final Map<String, Object> errOutput = object(
                properties(entry("ok", constant(false)), entry("error", text(128)), entry("message", stringSchema())));

        return linked(
                entry("name", READ),
                entry("title", "Read model spatial bounding-box summary"),
                entry(
                        "description",
                        "Returns model bounds and counts. Supports partIds and nameContains. " + McpListQuery.HELP
                                + " Choose contains or nameContains. Pages span enabled ArtMeshes, Parts, Warp and Rotation Deformers in that order."),
                entry(
                        "inputSchema",
                        object(
                                McpListQuery.inputs(properties(
                                        entry("documentId", text(MAX_TEXT_LENGTH)),
                                        entry("modelId", text(MAX_TEXT_LENGTH)),
                                        entry("partIds", boundedArray(text(MAX_ID_LENGTH), MAX_PART_FILTER_IDS)),
                                        entry("nameContains", text(MAX_ID_LENGTH)),
                                        entry("includeDescendantParts", booleanSchema()),
                                        entry("includeArtMeshes", booleanSchema()),
                                        entry("includeDeformers", booleanSchema()),
                                        entry("includeBindings", booleanSchema()))),
                                List.of())),
                entry("outputSchema", oneOf(okOutput, errOutput)),
                entry(
                        "annotations",
                        Map.of(
                                "readOnlyHint", true,
                                "destructiveHint", false,
                                "idempotentHint", true,
                                "openWorldHint", false)));
    }

    private record SnapshotCacheKey(
            McpExpectedState.Snapshot snapshot, String parameterFingerprint, boolean includeBindings) {}

    private record SpatialSnapshot(
            Map<String, Object> canvasInfo,
            Map<String, Object> modelBounds,
            Map<String, Object> counts,
            Map<String, List<String>> childParts,
            List<PartEntry> parts,
            List<ArtMeshEntry> artMeshes,
            List<DeformerEntry> warpDeformers,
            List<DeformerEntry> rotationDeformers) {}

    private record PartEntry(String id, String name, Map<String, Object> row) {}

    private record ArtMeshEntry(String id, String name, String partId, Map<String, Object> row) {}

    private record DeformerEntry(String id, String name, Map<String, Object> row) {}

    private record ParentRef(String kind, String id) {}

    private static final class PartStats {
        int directMeshCount;
        int totalMeshCount;
        boolean hasDrawOrder;
        int drawOrderMin = Integer.MAX_VALUE;
        int drawOrderMax = Integer.MIN_VALUE;
        final BoundsAccumulator bounds = new BoundsAccumulator();

        void includeDrawOrder(final int drawOrder) {
            hasDrawOrder = true;
            if (drawOrder < drawOrderMin) drawOrderMin = drawOrder;
            if (drawOrder > drawOrderMax) drawOrderMax = drawOrder;
        }
    }

    private static final class BoundsAccumulator {
        private boolean populated;
        private double minX = Double.POSITIVE_INFINITY;
        private double minY = Double.POSITIVE_INFINITY;
        private double maxX = Double.NEGATIVE_INFINITY;
        private double maxY = Double.NEGATIVE_INFINITY;

        void includePoint(final double x, final double y) {
            if (!Double.isFinite(x) || !Double.isFinite(y)) {
                return;
            }
            populated = true;
            if (x < minX) minX = x;
            if (y < minY) minY = y;
            if (x > maxX) maxX = x;
            if (y > maxY) maxY = y;
        }

        void include(final BoundsAccumulator other) {
            if (!other.populated) {
                return;
            }
            includePoint(other.minX, other.minY);
            includePoint(other.maxX, other.maxY);
        }

        Map<String, Object> toMapOrNull() {
            if (!populated) {
                return null;
            }
            return Collections.unmodifiableMap(linked(
                    entry("minX", minX),
                    entry("minY", minY),
                    entry("maxX", maxX),
                    entry("maxY", maxY),
                    entry("width", maxX - minX),
                    entry("height", maxY - minY),
                    entry("centerX", (minX + maxX) * HALF),
                    entry("centerY", (minY + maxY) * HALF)));
        }
    }
}
