package dev.turboism.plugin.mcp;

import static dev.turboism.plugin.mcp.McpSchemas.*;
import static dev.turboism.plugin.mcp.McpWriteResults.envelope;

import dev.turboism.sdk.cubism.CubismFacade;
import dev.turboism.sdk.cubism.id.ArtMeshId;
import dev.turboism.sdk.cubism.model.ArtMeshGeometry;
import dev.turboism.sdk.cubism.model.ArtMeshSourceTriangulation;
import dev.turboism.sdk.cubism.model.CubismModel;
import dev.turboism.sdk.cubism.model.Drawable;
import dev.turboism.sdk.cubism.model.Part;
import dev.turboism.sdk.cubism.model.Point2;
import dev.turboism.sdk.cubism.transaction.AuthoringTransactionOptions;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.NoSuchElementException;
import java.util.Objects;
import java.util.Set;
import java.util.function.Supplier;

/**
 * Provides ArtMesh topology authoring: LLM custom meshing (replace_geometry) and one-click batch auto-mesh.
 */
final class McpArtMeshGeometryDomain {

    static final String REPLACE_GEOMETRY = "turboism.authoring.meshes.replace_geometry";
    static final String AUTO_MESH = "turboism.authoring.meshes.auto_mesh";

    private static final int MIN_VERTICES = 3;
    private static final int MAX_VERTICES = 4096;
    private static final int MAX_TRIANGLES_INDICES = 24576;
    private static final int MAX_EXPLICIT_TARGETS = 256;
    private static final int AUTO_MESH_BATCH_SIZE = 32;
    private static final int STANDARD_GRID_STEPS = 4;
    private static final int HEAVY_GRID_STEPS = 6;
    private static final int DEFORMATION_GRID_STEPS = 8;
    private static final int MIN_CUSTOM_GRID_STEPS = 2;
    private static final int MAX_CUSTOM_GRID_STEPS = 24;
    private static final double MIN_AFFINE_DETERMINANT = 1e-6;
    private static final double MIN_DEGENERATE_SPAN = 1e-4;
    private static final int MAX_REPORTED_MESH_ROWS = 64;

    private static final String PRESET_STANDARD = "standard";
    private static final String PRESET_HEAVY = "heavy";
    private static final String PRESET_DEFORMATION = "deformation";

    private final CubismFacade cubism;
    private final McpExecutionBridge execution;
    private final Supplier<McpStoredAuthoringDomain.Context> context;

    McpArtMeshGeometryDomain(
            final CubismFacade cubism,
            final McpExecutionBridge execution,
            final Supplier<McpStoredAuthoringDomain.Context> context) {
        this.cubism = Objects.requireNonNull(cubism, "cubism");
        this.execution = Objects.requireNonNull(execution, "execution");
        this.context = Objects.requireNonNull(context, "context");
    }

    McpToolCatalog tools() {
        final List<String> versions =
                ReviewedVersions.since("5.0.00").stream().sorted().toList();
        return McpToolCatalog.of(List.of(
                McpRegisteredTool.typed(
                        replaceGeometryDefinition(),
                        McpOperationEffect.UNDOABLE_WRITE,
                        McpExecutionAffinity.UI_THREAD,
                        false,
                        McpVersionSupport.exact(
                                "cubism.editor-model.objects.write",
                                versions,
                                List.of(
                                        McpVersionSupport.OperationSupport.available(
                                                "replace_artmesh_geometry",
                                                McpOperationEffect.UNDOABLE_WRITE,
                                                false,
                                                McpVersionSupport.UndoVerification.RUNTIME_VERIFIED,
                                                versions,
                                                "Replaces an existing ArtMesh's vertex positions, UVs, and triangle topology in one Undo step."))),
                        execution,
                        this::replaceGeometry),
                McpRegisteredTool.typed(
                        autoMeshDefinition(),
                        McpOperationEffect.TRANSACTION_CONTROL,
                        McpExecutionAffinity.UI_THREAD,
                        false,
                        McpVersionSupport.exact(
                                "cubism.editor-model.objects.write",
                                versions,
                                List.of(
                                        McpVersionSupport.OperationSupport.available(
                                                "auto_mesh_batch",
                                                McpOperationEffect.TRANSACTION_CONTROL,
                                                false,
                                                McpVersionSupport.UndoVerification.RUNTIME_VERIFIED,
                                                versions,
                                                "Regenerates subdivided, triangulated ArtMesh topology across selected or all ArtMeshes in batched Undo transactions."))),
                        execution,
                        this::autoMesh)));
    }

    private Map<String, Object> replaceGeometry(final Map<String, Object> args) {
        try {
            for (String key : args.keySet()) {
                if (!Set.of("artMeshId", "positions", "uvs", "triangleIndices").contains(key)) {
                    throw new IllegalArgumentException("Unexpected argument: " + key);
                }
            }
            final String artMeshId = McpDomainSupport.text(args.get("artMeshId"), 4096);
            final List<Point2> positions = parsePoints(args.get("positions"));
            final var current = context.get();
            final CubismModel model = current.model();
            final Drawable drawable = model.drawables().find(new ArtMeshId(artMeshId));
            final ArtMeshGeometry existing = drawable.geometry();
            final List<Point2> uvs;
            final boolean uvProjected;
            if (args.containsKey("uvs") && args.get("uvs") != null) {
                uvs = parsePoints(args.get("uvs"));
                if (uvs.size() != positions.size()) {
                    throw new IllegalArgumentException("uvs length must match positions length");
                }
                uvProjected = false;
            } else {
                uvs = projectUvsFromExisting(existing, positions);
                uvProjected = true;
            }
            final List<Integer> indices;
            final boolean autoTriangulated;
            if (args.containsKey("triangleIndices") && args.get("triangleIndices") != null) {
                indices = parseIndices(args.get("triangleIndices"), positions.size());
                autoTriangulated = false;
            } else {
                final ArtMeshSourceTriangulation tri =
                        model.drawables().previewSourceTriangulation(new ArtMeshGeometry(positions, uvs, List.of()));
                if (tri == null || tri.triangleIndices().isEmpty()) {
                    throw new IllegalStateException("Auto-triangulation returned no triangles");
                }
                indices = tri.triangleIndices();
                autoTriangulated = true;
            }
            final ArtMeshGeometry nextGeometry = new ArtMeshGeometry(positions, uvs, indices);
            drawable.replaceGeometry(nextGeometry);
            final var out = new LinkedHashMap<String, Object>();
            out.put("ok", true);
            out.put("artMeshId", artMeshId);
            out.put("vertexCount", positions.size());
            out.put("triangleCount", indices.size() / 3);
            out.put("uvProjected", uvProjected);
            out.put("autoTriangulated", autoTriangulated);
            return envelope(out);
        } catch (RuntimeException failure) {
            return envelope(Map.of("ok", false, "error", errorCode(failure)));
        }
    }

    private Map<String, Object> autoMesh(final Map<String, Object> args) {
        try {
            for (String key : args.keySet()) {
                if (!Set.of(
                                "preset",
                                "columns",
                                "rows",
                                "artMeshIds",
                                "partIds",
                                "includeDescendantParts",
                                "applyToAll")
                        .contains(key)) {
                    throw new IllegalArgumentException("Unexpected argument: " + key);
                }
            }
            final String preset =
                    args.containsKey("preset") ? McpDomainSupport.text(args.get("preset"), 32) : PRESET_STANDARD;
            final int defaultSteps =
                    switch (preset) {
                        case PRESET_STANDARD -> STANDARD_GRID_STEPS;
                        case PRESET_HEAVY -> HEAVY_GRID_STEPS;
                        case PRESET_DEFORMATION -> DEFORMATION_GRID_STEPS;
                        default -> throw new IllegalArgumentException("Unsupported preset: " + preset);
                    };
            final int cols = args.containsKey("columns")
                    ? boundedInt(args.get("columns"), MIN_CUSTOM_GRID_STEPS, MAX_CUSTOM_GRID_STEPS)
                    : defaultSteps;
            final int rows = args.containsKey("rows")
                    ? boundedInt(args.get("rows"), MIN_CUSTOM_GRID_STEPS, MAX_CUSTOM_GRID_STEPS)
                    : defaultSteps;
            final boolean applyToAll = Boolean.TRUE.equals(args.get("applyToAll"));
            final boolean includeDescendants = !Boolean.FALSE.equals(args.get("includeDescendantParts"));

            final var current = context.get();
            final CubismModel model = current.model();
            final List<Drawable> targets = resolveTargets(model, args, applyToAll, includeDescendants);
            if (targets.isEmpty()) {
                return envelope(Map.of(
                        "ok",
                        true,
                        "preset",
                        preset,
                        "columns",
                        cols,
                        "rows",
                        rows,
                        "processedCount",
                        0,
                        "skippedCount",
                        0,
                        "meshesPreview",
                        List.of()));
            }

            int processed = 0;
            int skipped = 0;
            final var preview = new ArrayList<Map<String, Object>>();
            final var transactions = cubism.authoringTransactions();
            for (int start = 0; start < targets.size(); start += AUTO_MESH_BATCH_SIZE) {
                final int end = Math.min(targets.size(), start + AUTO_MESH_BATCH_SIZE);
                final List<Drawable> batch = targets.subList(start, end);
                final int[] counts = new int[2];
                transactions.execute(AuthoringTransactionOptions.of("MCP Auto-Mesh Batch"), () -> {
                    for (Drawable drawable : batch) {
                        final ArtMeshGeometry generated = buildSubdividedGeometry(model, drawable, cols, rows);
                        if (generated == null) {
                            counts[1]++;
                            continue;
                        }
                        drawable.replaceGeometry(generated);
                        counts[0]++;
                        if (preview.size() < MAX_REPORTED_MESH_ROWS) {
                            preview.add(Map.of(
                                    "artMeshId",
                                    drawable.id().value(),
                                    "vertexCount",
                                    generated.positions().size(),
                                    "triangleCount",
                                    generated.triangleIndices().size() / 3));
                        }
                    }
                    return null;
                });
                processed += counts[0];
                skipped += counts[1];
            }
            final var out = new LinkedHashMap<String, Object>();
            out.put("ok", true);
            out.put("preset", preset);
            out.put("columns", cols);
            out.put("rows", rows);
            out.put("processedCount", processed);
            out.put("skippedCount", skipped);
            out.put("meshesPreview", preview);
            return envelope(out);
        } catch (RuntimeException failure) {
            return envelope(Map.of("ok", false, "error", errorCode(failure)));
        }
    }

    private static List<Drawable> resolveTargets(
            final CubismModel model,
            final Map<String, Object> args,
            final boolean applyToAll,
            final boolean includeDescendants) {
        final List<Drawable> all = model.drawables().all();
        if (applyToAll) {
            return all;
        }
        final var byId = new LinkedHashMap<String, Drawable>(all.size());
        for (Drawable d : all) {
            byId.put(d.id().value(), d);
        }
        final var selected = new LinkedHashMap<String, Drawable>();
        if (args.containsKey("artMeshIds")) {
            for (String id : parseStringList(args.get("artMeshIds"), MAX_EXPLICIT_TARGETS)) {
                final Drawable d = byId.get(id);
                if (d == null) {
                    throw new NoSuchElementException("Unknown ArtMesh: " + id);
                }
                selected.put(id, d);
            }
        }
        if (args.containsKey("partIds")) {
            final List<String> rootPartIds = parseStringList(args.get("partIds"), MAX_EXPLICIT_TARGETS);
            final Set<String> targetParts = collectPartScope(model, rootPartIds, includeDescendants);
            for (Drawable d : all) {
                final String partId = d.parentPartId().map(p -> p.value()).orElse(null);
                if (partId != null && targetParts.contains(partId)) {
                    selected.put(d.id().value(), d);
                }
            }
        }
        if (selected.isEmpty() && !args.containsKey("artMeshIds") && !args.containsKey("partIds")) {
            throw new IllegalArgumentException("Specify artMeshIds, partIds, or applyToAll=true");
        }
        return List.copyOf(selected.values());
    }

    private static Set<String> collectPartScope(
            final CubismModel model, final List<String> rootPartIds, final boolean includeDescendants) {
        final var childrenByParent = new HashMap<String, List<String>>();
        final var knownParts = new HashSet<String>();
        for (Part part : model.parts().all()) {
            final String id = part.id().value();
            knownParts.add(id);
            part.parentId()
                    .ifPresent(parent -> childrenByParent
                            .computeIfAbsent(parent.value(), ignored -> new ArrayList<>())
                            .add(id));
        }
        final var scope = new LinkedHashSet<String>();
        final var queue = new ArrayList<String>();
        for (String id : rootPartIds) {
            if (!knownParts.contains(id)) {
                throw new NoSuchElementException("Unknown Part: " + id);
            }
            if (scope.add(id)) {
                queue.add(id);
            }
        }
        if (includeDescendants) {
            for (int i = 0; i < queue.size(); i++) {
                final String current = queue.get(i);
                for (String child : childrenByParent.getOrDefault(current, List.of())) {
                    if (scope.add(child)) {
                        queue.add(child);
                    }
                }
            }
        }
        return scope;
    }

    private static ArtMeshGeometry buildSubdividedGeometry(
            final CubismModel model, final Drawable drawable, final int cols, final int rows) {
        final ArtMeshGeometry existing = drawable.geometry();
        final List<Point2> oldPos = existing.positions();
        if (oldPos.size() < MIN_VERTICES) {
            return null;
        }
        float minX = Float.POSITIVE_INFINITY;
        float maxX = Float.NEGATIVE_INFINITY;
        float minY = Float.POSITIVE_INFINITY;
        float maxY = Float.NEGATIVE_INFINITY;
        for (Point2 p : oldPos) {
            if (p.x() < minX) minX = p.x();
            if (p.x() > maxX) maxX = p.x();
            if (p.y() < minY) minY = p.y();
            if (p.y() > maxY) maxY = p.y();
        }
        if (maxX - minX < MIN_DEGENERATE_SPAN || maxY - minY < MIN_DEGENERATE_SPAN) {
            return null;
        }
        final var positions = new ArrayList<Point2>((rows + 1) * (cols + 1));
        for (int r = 0; r <= rows; r++) {
            final float ty = (float) r / (float) rows;
            final float y = minY + (maxY - minY) * ty;
            for (int c = 0; c <= cols; c++) {
                final float tx = (float) c / (float) cols;
                final float x = minX + (maxX - minX) * tx;
                positions.add(new Point2(x, y));
            }
        }
        final List<Point2> uvs = projectUvsFromExisting(existing, positions);
        final var indices = new ArrayList<Integer>(rows * cols * 6);
        final int stride = cols + 1;
        for (int r = 0; r < rows; r++) {
            for (int c = 0; c < cols; c++) {
                final int v00 = r * stride + c;
                final int v10 = v00 + 1;
                final int v01 = v00 + stride;
                final int v11 = v01 + 1;
                indices.add(v00);
                indices.add(v10);
                indices.add(v11);
                indices.add(v00);
                indices.add(v11);
                indices.add(v01);
            }
        }
        return new ArtMeshGeometry(positions, uvs, indices);
    }

    /** Fits an affine (x, y) -> (u, v) mapping from three non-collinear source vertices. */
    static List<Point2> projectUvsFromExisting(final ArtMeshGeometry existing, final List<Point2> targetPositions) {
        final List<Point2> srcPos = existing.positions();
        final List<Point2> srcUvs = existing.uvs();
        if (srcPos.size() < MIN_VERTICES || srcPos.size() != srcUvs.size()) {
            throw new IllegalStateException("Existing ArtMesh geometry lacks valid UV basis");
        }
        int i0 = 0;
        int i1 = -1;
        int i2 = -1;
        double bestArea = 0.0;
        final Point2 p0 = srcPos.get(0);
        for (int a = 1; a < srcPos.size(); a++) {
            final double dx1 = srcPos.get(a).x() - p0.x();
            final double dy1 = srcPos.get(a).y() - p0.y();
            for (int b = a + 1; b < srcPos.size(); b++) {
                final double dx2 = srcPos.get(b).x() - p0.x();
                final double dy2 = srcPos.get(b).y() - p0.y();
                final double det = Math.abs(dx1 * dy2 - dy1 * dx2);
                if (det > bestArea) {
                    bestArea = det;
                    i1 = a;
                    i2 = b;
                }
            }
        }
        if (bestArea < MIN_AFFINE_DETERMINANT || i1 < 0 || i2 < 0) {
            throw new IllegalStateException("Existing ArtMesh vertices are collinear; supply explicit uvs");
        }
        final Point2 a = srcPos.get(i0);
        final Point2 b = srcPos.get(i1);
        final Point2 c = srcPos.get(i2);
        final Point2 ua = srcUvs.get(i0);
        final Point2 ub = srcUvs.get(i1);
        final Point2 uc = srcUvs.get(i2);
        final double x1 = b.x() - a.x();
        final double y1 = b.y() - a.y();
        final double x2 = c.x() - a.x();
        final double y2 = c.y() - a.y();
        final double det = x1 * y2 - y1 * x2;
        final double du1 = ub.x() - ua.x();
        final double du2 = uc.x() - ua.x();
        final double dv1 = ub.y() - ua.y();
        final double dv2 = uc.y() - ua.y();
        final double au = (du1 * y2 - du2 * y1) / det;
        final double bu = (x1 * du2 - x2 * du1) / det;
        final double av = (dv1 * y2 - dv2 * y1) / det;
        final double bv = (x1 * dv2 - x2 * dv1) / det;

        final var result = new ArrayList<Point2>(targetPositions.size());
        for (Point2 p : targetPositions) {
            final double dx = p.x() - a.x();
            final double dy = p.y() - a.y();
            final float u = (float) (ua.x() + au * dx + bu * dy);
            final float v = (float) (ua.y() + av * dx + bv * dy);
            result.add(new Point2(u, v));
        }
        return Collections.unmodifiableList(result);
    }

    private static List<Point2> parsePoints(final Object raw) {
        if (!(raw instanceof List<?> list) || list.size() < MIN_VERTICES || list.size() > MAX_VERTICES) {
            throw new IllegalArgumentException("positions must contain between 3 and 4096 points");
        }
        final var points = new ArrayList<Point2>(list.size());
        for (Object item : list) {
            if (!(item instanceof Map<?, ?> map)) {
                throw new IllegalArgumentException("Point must be an object with x and y");
            }
            final Object rx = map.get("x");
            final Object ry = map.get("y");
            if (!(rx instanceof Number nx) || !(ry instanceof Number ny)) {
                throw new IllegalArgumentException("Point coordinates must be finite numbers");
            }
            final float x = nx.floatValue();
            final float y = ny.floatValue();
            if (!Float.isFinite(x) || !Float.isFinite(y)) {
                throw new IllegalArgumentException("Point coordinates must be finite");
            }
            points.add(new Point2(x, y));
        }
        return points;
    }

    private static List<Integer> parseIndices(final Object raw, final int vertexCount) {
        if (!(raw instanceof List<?> list)
                || list.isEmpty()
                || list.size() > MAX_TRIANGLES_INDICES
                || list.size() % 3 != 0) {
            throw new IllegalArgumentException("triangleIndices must be a non-empty multiple of 3");
        }
        final var indices = new ArrayList<Integer>(list.size());
        for (Object item : list) {
            if (!(item instanceof Number n)) {
                throw new IllegalArgumentException("Triangle index must be an integer");
            }
            final int idx = n.intValue();
            if (idx < 0 || idx >= vertexCount) {
                throw new IllegalArgumentException("Triangle index out of bounds: " + idx);
            }
            indices.add(idx);
        }
        return indices;
    }

    private static List<String> parseStringList(final Object raw, final int maxItems) {
        if (!(raw instanceof List<?> list) || list.isEmpty() || list.size() > maxItems) {
            throw new IllegalArgumentException("Expected non-empty string list");
        }
        final var result = new ArrayList<String>(list.size());
        for (Object item : list) {
            result.add(McpDomainSupport.text(item, 4096));
        }
        return result;
    }

    private static int boundedInt(final Object raw, final int min, final int max) {
        if (!(raw instanceof Number n)) {
            throw new IllegalArgumentException("Expected integer");
        }
        final int value = n.intValue();
        if (value < min || value > max) {
            throw new IllegalArgumentException("Value out of range: " + value);
        }
        return value;
    }

    private static String errorCode(final RuntimeException failure) {
        if (failure instanceof McpStoredAuthoringDomain.NoModel) return "NO_ACTIVE_MODEL";
        if (failure instanceof NoSuchElementException) return "NOT_FOUND";
        if (failure instanceof SecurityException
                || failure instanceof dev.turboism.sdk.permission.CubismPermissionException) return "PERMISSION_DENIED";
        if (failure instanceof UnsupportedOperationException
                || failure instanceof dev.turboism.sdk.cubism.CubismEditorApiUnavailableException) return "UNAVAILABLE";
        if (failure instanceof IllegalArgumentException) return "INVALID_ARGUMENT";
        return "WRITE_FAILED";
    }

    private static Map<String, Object> replaceGeometryDefinition() {
        final var point = object(Map.of("x", Map.of("type", "number"), "y", Map.of("type", "number")));
        final var props = new LinkedHashMap<String, Object>();
        props.put("artMeshId", Map.of("type", "string", "minLength", 1, "maxLength", 4096));
        props.put("positions", array(point, MIN_VERTICES, MAX_VERTICES));
        props.put("uvs", array(point, MIN_VERTICES, MAX_VERTICES));
        props.put(
                "triangleIndices", array(Map.of("type", "integer", "minimum", 0), MIN_VERTICES, MAX_TRIANGLES_INDICES));
        final var input = Map.of(
                "type",
                "object",
                "properties",
                props,
                "required",
                List.of("artMeshId", "positions"),
                "additionalProperties",
                false);
        final var okFields = new LinkedHashMap<String, Object>();
        okFields.put("ok", Map.of("const", true));
        okFields.put("artMeshId", Map.of("type", "string", "minLength", 1, "maxLength", 4096));
        okFields.put("vertexCount", Map.of("type", "integer", "minimum", 0));
        okFields.put("triangleCount", Map.of("type", "integer", "minimum", 0));
        okFields.put("uvProjected", Map.of("type", "boolean"));
        okFields.put("autoTriangulated", Map.of("type", "boolean"));
        final var output = Map.of(
                "oneOf",
                List.of(
                        object(okFields),
                        object(Map.of(
                                "ok",
                                Map.of("const", false),
                                "error",
                                Map.of("type", "string", "minLength", 1, "maxLength", 128)))));
        return Map.of(
                "name",
                REPLACE_GEOMETRY,
                "title",
                "Replace existing ArtMesh geometry (LLM self-meshing)",
                "description",
                "Replace an existing ArtMesh's vertex positions, UVs, and triangle topology in one Undo step. Omit uvs to project UVs automatically from the existing mesh's affine transform; omit triangleIndices to run Cubism's native Delaunay triangulator automatically.",
                "inputSchema",
                input,
                "outputSchema",
                output,
                "annotations",
                Map.of(
                        "readOnlyHint",
                        false,
                        "destructiveHint",
                        false,
                        "idempotentHint",
                        true,
                        "openWorldHint",
                        false));
    }

    private static Map<String, Object> autoMeshDefinition() {
        final var props = new LinkedHashMap<String, Object>();
        props.put("preset", Map.of("enum", List.of(PRESET_STANDARD, PRESET_HEAVY, PRESET_DEFORMATION)));
        props.put("columns", integer(MIN_CUSTOM_GRID_STEPS, MAX_CUSTOM_GRID_STEPS));
        props.put("rows", integer(MIN_CUSTOM_GRID_STEPS, MAX_CUSTOM_GRID_STEPS));
        props.put(
                "artMeshIds",
                array(Map.of("type", "string", "minLength", 1, "maxLength", 4096), 1, MAX_EXPLICIT_TARGETS));
        props.put(
                "partIds", array(Map.of("type", "string", "minLength", 1, "maxLength", 4096), 1, MAX_EXPLICIT_TARGETS));
        props.put("includeDescendantParts", Map.of("type", "boolean"));
        props.put("applyToAll", Map.of("type", "boolean"));
        final var input =
                Map.of("type", "object", "properties", props, "required", List.of(), "additionalProperties", false);
        final var meshRow = object(Map.of(
                "artMeshId",
                Map.of("type", "string", "minLength", 1, "maxLength", 4096),
                "vertexCount",
                Map.of("type", "integer", "minimum", 0),
                "triangleCount",
                Map.of("type", "integer", "minimum", 0)));
        final var okFields = new LinkedHashMap<String, Object>();
        okFields.put("ok", Map.of("const", true));
        okFields.put("preset", Map.of("enum", List.of(PRESET_STANDARD, PRESET_HEAVY, PRESET_DEFORMATION)));
        okFields.put("columns", Map.of("type", "integer", "minimum", 1));
        okFields.put("rows", Map.of("type", "integer", "minimum", 1));
        okFields.put("processedCount", Map.of("type", "integer", "minimum", 0));
        okFields.put("skippedCount", Map.of("type", "integer", "minimum", 0));
        okFields.put("meshesPreview", array(meshRow, 0, MAX_REPORTED_MESH_ROWS));
        final var output = Map.of(
                "oneOf",
                List.of(
                        object(okFields),
                        object(Map.of(
                                "ok",
                                Map.of("const", false),
                                "error",
                                Map.of("type", "string", "minLength", 1, "maxLength", 128)))));
        return Map.of(
                "name",
                AUTO_MESH,
                "title",
                "Auto-generate subdivided ArtMesh topology in batch",
                "description",
                "Regenerate subdivided, triangulated mesh topology for specified artMeshIds, partIds (with optional descendants), or all ArtMeshes (applyToAll=true) using standard (4x4), heavy (6x6), or deformation (8x8) presets or custom columns/rows.",
                "inputSchema",
                input,
                "outputSchema",
                output,
                "annotations",
                Map.of(
                        "readOnlyHint",
                        false,
                        "destructiveHint",
                        false,
                        "idempotentHint",
                        true,
                        "openWorldHint",
                        false));
    }
}
