package dev.turboism.plugin.mcp;

import static dev.turboism.plugin.mcp.McpSchemas.*;
import static dev.turboism.plugin.mcp.McpWriteResults.envelope;

import dev.turboism.sdk.cubism.model.CubismModel;
import dev.turboism.sdk.cubism.model.Deformer;
import dev.turboism.sdk.cubism.model.Drawable;
import dev.turboism.sdk.cubism.model.FloatSequence;
import dev.turboism.sdk.cubism.model.Part;
import dev.turboism.sdk.cubism.model.PartId;
import dev.turboism.sdk.cubism.model.Point2;
import dev.turboism.sdk.cubism.model.RotationDeformer;
import dev.turboism.sdk.cubism.model.RotationDeformerForm;
import dev.turboism.sdk.cubism.model.WarpDeformer;
import dev.turboism.sdk.cubism.model.WarpGrid;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.function.Supplier;

/**
 * Provides a single-call spatial bounding-box summary for Parts, Deformers, and ArtMeshes.
 * Eliminates per-mesh authoring reads when sizing and placing deformers on large PSD models.
 */
final class McpSpatialSummaryDomain {

    static final String READ = "turboism.authoring.spatial_summary.read";

    private static final int MAX_PART_FILTER_IDS = 128;
    private static final int MAX_ART_MESH_ROWS = 1024;
    private static final String COORDINATE_SPACE = "native SDK model coordinates";
    private static final Set<String> ALLOWED_FIELDS = Set.of(
            "documentId", "modelId", "partIds", "includeDescendantParts", "includeArtMeshes", "includeDeformers");

    private final McpExecutionBridge execution;
    private final Supplier<McpStoredAuthoringDomain.Context> contextSupplier;

    McpSpatialSummaryDomain(
            final McpExecutionBridge execution, final Supplier<McpStoredAuthoringDomain.Context> contextSupplier) {
        this.execution = Objects.requireNonNull(execution, "execution");
        this.contextSupplier = Objects.requireNonNull(contextSupplier, "contextSupplier");
    }

    McpToolCatalog tools() {
        final List<String> versions =
                ReviewedVersions.since("5.0.00").stream().sorted().toList();
        return McpToolCatalog.of(List.of(McpRegisteredTool.typed(
                definition(),
                McpOperationEffect.READ,
                McpExecutionAffinity.UI_THREAD,
                false,
                McpVersionSupport.exact(
                        "cubism.editor-model.objects.read",
                        versions,
                        List.of(
                                McpVersionSupport.OperationSupport.available(
                                        "spatial_summary",
                                        McpOperationEffect.READ,
                                        false,
                                        McpVersionSupport.UndoVerification.NOT_APPLICABLE,
                                        versions,
                                        "Read-only bounding-box summary of Parts, Deformers, and ArtMeshes in native model coordinates."))),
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
            final boolean includeDescendants = optionalBoolean(args, "includeDescendantParts", true);
            final boolean includeArtMeshes = optionalBoolean(args, "includeArtMeshes", false);
            final boolean includeDeformers = optionalBoolean(args, "includeDeformers", true);

            final McpStoredAuthoringDomain.Context active = contextSupplier.get();
            final Map<String, Object> binding = active.binding();
            if (expectedDocumentId != null && !expectedDocumentId.equals(binding.get("documentId"))) {
                return error("STALE_STATE", "Requested documentId is not active");
            }
            if (expectedModelId != null && !expectedModelId.equals(binding.get("modelId"))) {
                return error("STALE_STATE", "Requested modelId is not active");
            }

            final CubismModel model = active.model();
            final List<Part> allParts = model.parts().all();
            final List<Drawable> allDrawables = model.drawables().all();
            final List<WarpDeformer> allWarps = model.warpDeformers().all();
            final List<RotationDeformer> allRotations =
                    model.rotationDeformers().all();

            final Map<String, List<String>> childParts = new HashMap<>();
            final Map<String, String> parentPartOfPart = new HashMap<>();
            for (Part part : allParts) {
                final String id = part.id().value();
                final String parentId = safeParentPartId(part);
                parentPartOfPart.put(id, parentId);
                if (parentId != null) {
                    childParts
                            .computeIfAbsent(parentId, ignored -> new ArrayList<>())
                            .add(id);
                }
            }

            final Set<String> allowedPartIds = resolveAllowedParts(requestedPartIds, childParts, includeDescendants);
            final BoundsAccumulator modelBounds = new BoundsAccumulator();
            final Map<String, PartStats> partStatsById = new LinkedHashMap<>();
            for (Part part : allParts) {
                partStatsById.put(part.id().value(), new PartStats());
            }

            final List<Map<String, Object>> artMeshRows = new ArrayList<>();
            boolean artMeshesTruncated = false;

            for (Drawable drawable : allDrawables) {
                final BoundsAccumulator meshBounds = boundsOfVertices(drawable.vertexPositions());
                modelBounds.include(meshBounds);

                final String partId = safeParentPartId(drawable);
                final int drawOrder = safeDrawOrder(drawable);
                if (partId != null) {
                    final PartStats direct = partStatsById.get(partId);
                    if (direct != null) {
                        direct.directMeshCount++;
                    }
                    String cursor = partId;
                    final Set<String> visited = new HashSet<>();
                    while (cursor != null && visited.add(cursor)) {
                        final PartStats stats = partStatsById.get(cursor);
                        if (stats != null) {
                            stats.totalMeshCount++;
                            stats.bounds.include(meshBounds);
                            stats.includeDrawOrder(drawOrder);
                        }
                        cursor = parentPartOfPart.get(cursor);
                    }
                }

                if (includeArtMeshes
                        && (allowedPartIds == null || (partId != null && allowedPartIds.contains(partId)))) {
                    if (artMeshRows.size() < MAX_ART_MESH_ROWS) {
                        artMeshRows.add(artMeshRow(drawable, partId, drawOrder, meshBounds));
                    } else {
                        artMeshesTruncated = true;
                    }
                }
            }

            final List<Map<String, Object>> partRows = new ArrayList<>();
            for (Part part : allParts) {
                final String id = part.id().value();
                if (allowedPartIds != null && !allowedPartIds.contains(id)) {
                    continue;
                }
                final PartStats stats = partStatsById.get(id);
                partRows.add(linked(
                        entry("id", id),
                        entry("name", safeName(part)),
                        entry("parentId", parentPartOfPart.get(id)),
                        entry("visible", safeVisible(part)),
                        entry("directArtMeshCount", stats.directMeshCount),
                        entry("totalArtMeshCount", stats.totalMeshCount),
                        entry("drawOrderMin", stats.hasDrawOrder ? stats.drawOrderMin : null),
                        entry("drawOrderMax", stats.hasDrawOrder ? stats.drawOrderMax : null),
                        entry("bounds", stats.bounds.toMapOrNull())));
            }

            final List<Map<String, Object>> deformerRows = new ArrayList<>();
            if (includeDeformers) {
                for (WarpDeformer warp : allWarps) {
                    deformerRows.add(warpRow(warp));
                }
                for (RotationDeformer rotation : allRotations) {
                    deformerRows.add(rotationRow(rotation));
                }
            }

            return envelope(linked(
                    entry("ok", true),
                    entry("state", binding),
                    entry("coordinateSpace", COORDINATE_SPACE),
                    entry("modelBounds", modelBounds.toMapOrNull()),
                    entry(
                            "counts",
                            linked(
                                    entry("parts", allParts.size()),
                                    entry("artMeshes", allDrawables.size()),
                                    entry("warpDeformers", allWarps.size()),
                                    entry("rotationDeformers", allRotations.size()))),
                    entry("parts", List.copyOf(partRows)),
                    entry("deformers", List.copyOf(deformerRows)),
                    entry("artMeshes", List.copyOf(artMeshRows)),
                    entry("artMeshesTruncated", artMeshesTruncated)));
        } catch (IllegalArgumentException failure) {
            return error("INVALID_ARGUMENT", failure.getMessage());
        } catch (RuntimeException failure) {
            return error("UNAVAILABLE", "Spatial summary is unavailable for the active model");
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
            final Drawable drawable, final String partId, final int drawOrder, final BoundsAccumulator bounds) {
        final int vertexCount = drawable.vertexPositions().size() / 2;
        return linked(
                entry("id", drawable.id().value()),
                entry("name", safeName(drawable)),
                entry("parentPartId", partId),
                entry("parentDeformerId", safeParentDeformerId(drawable)),
                entry("visible", safeVisible(drawable)),
                entry("drawOrder", drawOrder),
                entry("opacity", (double) drawable.getOpacity()),
                entry("vertexCount", vertexCount),
                entry("bounds", bounds.toMapOrNull()));
    }

    private static Map<String, Object> warpRow(final WarpDeformer warp) {
        final WarpGrid grid = warp.grid();
        final BoundsAccumulator bounds = new BoundsAccumulator();
        for (Point2 point : grid.controlPoints()) {
            bounds.includePoint(point.x(), point.y());
        }
        final ParentRef parent = parentOf(warp);
        return linked(
                entry("kind", "warp_deformer"),
                entry("id", warp.id().value()),
                entry("name", safeName(warp)),
                entry("parentKind", parent.kind()),
                entry("parentId", parent.id()),
                entry("bounds", bounds.toMapOrNull()),
                entry("originX", null),
                entry("originY", null),
                entry("angle", null),
                entry("scale", null),
                entry("rows", grid.rows()),
                entry("columns", grid.columns()));
    }

    private static Map<String, Object> rotationRow(final RotationDeformer rotation) {
        final RotationDeformerForm form = rotation.form();
        final ParentRef parent = parentOf(rotation);
        return linked(
                entry("kind", "rotation_deformer"),
                entry("id", rotation.id().value()),
                entry("name", safeName(rotation)),
                entry("parentKind", parent.kind()),
                entry("parentId", parent.id()),
                entry("bounds", null),
                entry("originX", (double) form.originX()),
                entry("originY", (double) form.originY()),
                entry("angle", (double) form.angle()),
                entry("scale", (double) form.scale()),
                entry("rows", null),
                entry("columns", null));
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

    private static BoundsAccumulator boundsOfVertices(final FloatSequence positions) {
        final BoundsAccumulator bounds = new BoundsAccumulator();
        final int count = positions.size();
        for (int index = 0; index + 1 < count; index += 2) {
            bounds.includePoint(positions.get(index), positions.get(index + 1));
        }
        return bounds;
    }

    private static String safeName(final Part part) {
        try {
            return part.name();
        } catch (UnsupportedOperationException ignored) {
            return part.id().value();
        }
    }

    private static String safeName(final Drawable drawable) {
        try {
            return drawable.name();
        } catch (UnsupportedOperationException ignored) {
            return drawable.id().value();
        }
    }

    private static String safeName(final Deformer deformer) {
        try {
            return deformer.name();
        } catch (UnsupportedOperationException ignored) {
            return deformer.id().value();
        }
    }

    private static String safeParentPartId(final Part part) {
        try {
            return part.parentId().map(PartId::value).orElse(null);
        } catch (UnsupportedOperationException ignored) {
            return null;
        }
    }

    private static String safeParentPartId(final Drawable drawable) {
        try {
            return drawable.parentPartId().map(PartId::value).orElse(null);
        } catch (UnsupportedOperationException ignored) {
            return null;
        }
    }

    private static String safeParentPartId(final Deformer deformer) {
        try {
            return deformer.parentPartId().map(PartId::value).orElse(null);
        } catch (UnsupportedOperationException ignored) {
            return null;
        }
    }

    private static String safeParentDeformerId(final Drawable drawable) {
        try {
            return drawable.parentDeformerId().map(id -> id.value()).orElse(null);
        } catch (UnsupportedOperationException ignored) {
            return null;
        }
    }

    private static String safeParentDeformerId(final Deformer deformer) {
        try {
            return deformer.parentDeformerId().map(id -> id.value()).orElse(null);
        } catch (UnsupportedOperationException ignored) {
            return null;
        }
    }

    private static boolean safeVisible(final Part part) {
        try {
            return part.visible();
        } catch (UnsupportedOperationException ignored) {
            return true;
        }
    }

    private static boolean safeVisible(final Drawable drawable) {
        try {
            return drawable.visible();
        } catch (UnsupportedOperationException ignored) {
            return true;
        }
    }

    private static int safeDrawOrder(final Drawable drawable) {
        try {
            return drawable.drawOrder();
        } catch (UnsupportedOperationException ignored) {
            return 0;
        }
    }

    private static String optionalText(final Map<String, Object> args, final String key) {
        if (!args.containsKey(key) || args.get(key) == null) {
            return null;
        }
        return McpDomainSupport.text(args.get(key), 4096);
    }

    private static boolean optionalBoolean(
            final Map<String, Object> args, final String key, final boolean defaultValue) {
        if (!args.containsKey(key) || args.get(key) == null) {
            return defaultValue;
        }
        if (!(args.get(key) instanceof Boolean value)) {
            throw new IllegalArgumentException(key + " must be a boolean");
        }
        return value;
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
            ids.add(McpDomainSupport.text(item, 256));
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

        final Map<String, Object> partRowSchema = object(properties(
                entry("id", text(256)),
                entry("name", stringSchema()),
                entry("parentId", nullableString()),
                entry("visible", booleanSchema()),
                entry("directArtMeshCount", nonNegativeInteger()),
                entry("totalArtMeshCount", nonNegativeInteger()),
                entry("drawOrderMin", nullable(Map.of("type", "integer"))),
                entry("drawOrderMax", nullable(Map.of("type", "integer"))),
                entry("bounds", nullableBounds)));

        final Map<String, Object> deformerRowSchema = object(properties(
                entry("kind", enumSchema(List.of("warp_deformer", "rotation_deformer"))),
                entry("id", text(256)),
                entry("name", stringSchema()),
                entry("parentKind", nullable(enumSchema(List.of("part", "deformer")))),
                entry("parentId", nullableString()),
                entry("bounds", nullableBounds),
                entry("originX", nullable(numberSchema())),
                entry("originY", nullable(numberSchema())),
                entry("angle", nullable(numberSchema())),
                entry("scale", nullable(numberSchema())),
                entry("rows", nullableNonNegativeInteger()),
                entry("columns", nullableNonNegativeInteger())));

        final Map<String, Object> artMeshRowSchema = object(properties(
                entry("id", text(256)),
                entry("name", stringSchema()),
                entry("parentPartId", nullableString()),
                entry("parentDeformerId", nullableString()),
                entry("visible", booleanSchema()),
                entry("drawOrder", Map.of("type", "integer")),
                entry("opacity", numberSchema()),
                entry("vertexCount", nonNegativeInteger()),
                entry("bounds", nullableBounds)));

        final Map<String, Object> okOutput = object(properties(
                entry("ok", constant(true)),
                entry("state", McpDocumentFileSchemas.state()),
                entry("coordinateSpace", stringSchema()),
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
                entry("artMeshesTruncated", booleanSchema())));

        final Map<String, Object> errOutput = object(
                properties(entry("ok", constant(false)), entry("error", text(128)), entry("message", stringSchema())));

        return linked(
                entry("name", READ),
                entry("title", "Read model spatial bounding-box summary"),
                entry(
                        "description",
                        "Returns native-coordinate bounding boxes for the active model, every Part (aggregated across its descendant ArtMeshes), all Warp and Rotation Deformers, and optionally individual ArtMeshes in one fast read. Use this before creating Warp/Rotation deformers to compute exact bounds, pivots, and headVolume profiles."),
                entry(
                        "inputSchema",
                        object(
                                properties(
                                        entry("documentId", text(4096)),
                                        entry("modelId", text(4096)),
                                        entry("partIds", boundedArray(text(256), MAX_PART_FILTER_IDS)),
                                        entry("includeDescendantParts", booleanSchema()),
                                        entry("includeArtMeshes", booleanSchema()),
                                        entry("includeDeformers", booleanSchema())),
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
            return linked(
                    entry("minX", minX),
                    entry("minY", minY),
                    entry("maxX", maxX),
                    entry("maxY", maxY),
                    entry("width", maxX - minX),
                    entry("height", maxY - minY),
                    entry("centerX", (minX + maxX) * 0.5),
                    entry("centerY", (minY + maxY) * 0.5));
        }
    }
}
