package dev.turboism.plugin.mcp;

import static dev.turboism.plugin.mcp.McpSchemas.*;
import static dev.turboism.plugin.mcp.McpWriteResults.envelope;

import dev.turboism.sdk.cubism.CubismFacade;
import dev.turboism.sdk.cubism.id.ArtMeshId;
import dev.turboism.sdk.cubism.model.ArtMeshGeometry;
import dev.turboism.sdk.cubism.model.CubismModel;
import dev.turboism.sdk.cubism.model.Drawable;
import dev.turboism.sdk.cubism.model.Part;
import dev.turboism.sdk.cubism.model.Point2;
import dev.turboism.sdk.cubism.model.TexturePixels;
import dev.turboism.sdk.cubism.transaction.AuthoringTransactionOptions;
import dev.turboism.sdk.geometry.ConstrainedDelaunay;
import dev.turboism.sdk.json.Json;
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
import java.util.Optional;
import java.util.Set;
import java.util.function.Supplier;

/**
 * Provides ArtMesh topology authoring: texture inspection, constrained custom meshing, and batch auto-mesh.
 */
final class McpArtMeshGeometryDomain {

    static final String INSPECT_TEXTURE = "turboism.authoring.meshes.inspect_texture";
    static final String REPLACE_GEOMETRY = "turboism.authoring.meshes.replace_geometry";
    static final String AUTO_MESH = "turboism.authoring.meshes.auto_mesh";

    private static final int MIN_VERTICES = 3;
    private static final int MAX_VERTICES = 4096;
    private static final int MAX_TRIANGLES_INDICES = 24576;
    private static final int MAX_CONSTRAINED_EDGES = 8192;
    private static final int MAX_POLYLINES = 512;
    private static final int MAX_DOMAIN_RINGS = 128;
    private static final int EDGE_ENDPOINT_COUNT = 2;
    private static final int MIN_POLYLINE_VERTICES = 2;
    private static final int MIN_RING_VERTICES = 3;
    private static final int MAX_EXPLICIT_TARGETS = 256;
    private static final int AUTO_MESH_BATCH_SIZE = 32;
    private static final int MAX_REPORTED_MESH_ROWS = 64;
    private static final int AFFINE_ELEMENTS = 6;
    private static final int MAX_ID_LENGTH = 4096;
    private static final int MAX_ERROR_LENGTH = 128;
    private static final int MAX_PRESET_LENGTH = 32;
    private static final int TRIANGLE_STRIDE = 3;

    private static final String PRESET_LIGHT = "light";
    private static final String PRESET_STANDARD = "standard";
    private static final String PRESET_HEAVY = "heavy";
    private static final String PRESET_DEFORMATION = "deformation";
    private static final List<String> SUPPORTED_PRESETS =
            List.of(PRESET_LIGHT, PRESET_STANDARD, PRESET_HEAVY, PRESET_DEFORMATION);
    private static final Set<String> INSPECT_TEXTURE_ARGS = Set.of(
            "artMeshId",
            "maxDimension",
            "paddingPixels",
            "fullTexture",
            "overlayMesh",
            "includeContours",
            "alphaThreshold",
            "contourTolerancePx");
    private static final Set<String> REPLACE_GEOMETRY_ARGS =
            Set.of("artMeshId", "positions", "uvs", "triangleIndices", "constrainedEdges", "polylines", "domainRings");
    private static final Set<String> AUTO_MESH_ARGS =
            Set.of("preset", "artMeshIds", "partIds", "includeDescendantParts", "applyToAll");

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
                        inspectTextureDefinition(),
                        McpOperationEffect.READ,
                        McpExecutionAffinity.UI_THREAD,
                        false,
                        McpVersionSupport.exact(
                                "cubism.editor-model.objects.read",
                                versions,
                                List.of(
                                        McpVersionSupport.OperationSupport.available(
                                                "inspect_artmesh_texture",
                                                McpOperationEffect.READ,
                                                false,
                                                McpVersionSupport.UndoVerification.NOT_APPLICABLE,
                                                versions,
                                                "Reads one ArtMesh texture raster, exact pixel-to-canvas affines, and simplified alpha contours."))),
                        execution,
                        this::inspectTexture),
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

    private Map<String, Object> inspectTexture(final Map<String, Object> args) {
        try {
            for (String key : args.keySet()) {
                if (!INSPECT_TEXTURE_ARGS.contains(key)) {
                    throw new IllegalArgumentException("Unexpected argument: " + key);
                }
            }
            final String artMeshId = McpDomainSupport.text(args.get("artMeshId"), MAX_ID_LENGTH);
            final int maxDimension = parseOptionalInt(
                    args.get("maxDimension"),
                    McpArtMeshTextureInspector.DEFAULT_IMAGE_DIMENSION,
                    McpArtMeshTextureInspector.MIN_IMAGE_DIMENSION,
                    McpArtMeshTextureInspector.MAX_IMAGE_DIMENSION,
                    "maxDimension");
            final int paddingPixels = parseOptionalInt(
                    args.get("paddingPixels"),
                    McpArtMeshTextureInspector.DEFAULT_PADDING_PIXELS,
                    0,
                    McpArtMeshTextureInspector.MAX_PADDING_PIXELS,
                    "paddingPixels");
            final boolean fullTexture = parseOptionalBoolean(args.get("fullTexture"), false, "fullTexture");
            final boolean overlayMesh = parseOptionalBoolean(args.get("overlayMesh"), false, "overlayMesh");
            final boolean includeContours = parseOptionalBoolean(args.get("includeContours"), true, "includeContours");
            final int alphaThreshold = parseOptionalInt(
                    args.get("alphaThreshold"),
                    McpArtMeshTextureInspector.DEFAULT_ALPHA_THRESHOLD,
                    McpArtMeshTextureInspector.MIN_ALPHA_THRESHOLD,
                    McpArtMeshTextureInspector.MAX_ALPHA_THRESHOLD,
                    "alphaThreshold");
            final double contourTolerancePx = parseOptionalDouble(
                    args.get("contourTolerancePx"),
                    McpArtMeshTextureInspector.DEFAULT_CONTOUR_TOLERANCE_PX,
                    McpArtMeshTextureInspector.MIN_CONTOUR_TOLERANCE_PX,
                    McpArtMeshTextureInspector.MAX_CONTOUR_TOLERANCE_PX,
                    "contourTolerancePx");

            final var current = context.get();
            final Drawable drawable = current.model().drawables().find(new ArtMeshId(artMeshId));
            final Optional<TexturePixels> maybeTexture = drawable.texturePixels();
            if (maybeTexture.isEmpty()) {
                return envelope(Map.of("ok", false, "error", "TEXTURE_UNAVAILABLE"));
            }
            final ArtMeshGeometry existing = drawable.geometry();
            final var options = new McpArtMeshTextureInspector.Options(
                    maxDimension,
                    paddingPixels,
                    fullTexture,
                    overlayMesh,
                    includeContours,
                    alphaThreshold,
                    contourTolerancePx);
            final McpArtMeshTextureInspector.InspectionResult result =
                    McpArtMeshTextureInspector.inspect(existing, maybeTexture.orElseThrow(), options);

            final var transforms = new LinkedHashMap<String, Object>();
            transforms.put("imagePixelToCanvas", result.imagePixelToCanvas().asList());
            transforms.put("canvasToImagePixel", result.canvasToImagePixel().asList());
            transforms.put("canvasToUv", result.canvasToUv().asList());
            transforms.put("uvToCanvas", result.uvToCanvas().asList());

            final var currentMesh = new LinkedHashMap<String, Object>();
            currentMesh.put("vertexCount", result.vertexCount());
            currentMesh.put("triangleCount", result.triangleCount());

            final var contourRows =
                    new ArrayList<Map<String, Object>>(result.contours().size());
            for (McpArtMeshTextureInspector.Contour contour : result.contours()) {
                contourRows.add(contour.toMap());
            }

            final var out = new LinkedHashMap<String, Object>();
            out.put("ok", true);
            out.put("artMeshId", artMeshId);
            out.put("textureWidth", result.textureWidth());
            out.put("textureHeight", result.textureHeight());
            out.put("imageWidth", result.imageWidth());
            out.put("imageHeight", result.imageHeight());
            out.put("crop", result.crop().toMap());
            out.put("scale", result.scale());
            out.put("overlayMesh", result.overlayMesh());
            out.put("meshBoundsCanvas", result.meshBoundsCanvas().toMap());
            out.put(
                    "opaqueBoundsCanvas",
                    result.opaqueBoundsCanvas() == null
                            ? null
                            : result.opaqueBoundsCanvas().toMap());
            out.put(
                    "opaqueBoundsImage",
                    result.opaqueBoundsImage() == null
                            ? null
                            : result.opaqueBoundsImage().toMap());
            out.put("transforms", Collections.unmodifiableMap(transforms));
            out.put("currentMesh", Collections.unmodifiableMap(currentMesh));
            out.put("contours", Collections.unmodifiableList(contourRows));
            return imageEnvelope(out, result.pngBase64());
        } catch (RuntimeException failure) {
            return envelope(Map.of("ok", false, "error", errorCode(failure)));
        }
    }

    private Map<String, Object> replaceGeometry(final Map<String, Object> args) {
        try {
            for (String key : args.keySet()) {
                if (!REPLACE_GEOMETRY_ARGS.contains(key)) {
                    throw new IllegalArgumentException("Unexpected argument: " + key);
                }
            }
            final String artMeshId = McpDomainSupport.text(args.get("artMeshId"), MAX_ID_LENGTH);
            final List<Point2> positions = parsePoints(args.get("positions"));
            final boolean hasExplicitIndices =
                    args.containsKey("triangleIndices") && args.get("triangleIndices") != null;
            final boolean hasConstrainedEdges =
                    args.containsKey("constrainedEdges") && args.get("constrainedEdges") != null;
            final boolean hasPolylines = args.containsKey("polylines") && args.get("polylines") != null;
            final boolean hasDomainRings = args.containsKey("domainRings") && args.get("domainRings") != null;
            if (hasExplicitIndices && (hasConstrainedEdges || hasPolylines || hasDomainRings)) {
                throw new IllegalArgumentException(
                        "Cannot combine triangleIndices with constrainedEdges, polylines, or domainRings");
            }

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
            final int constrainedEdgeCount;
            final int domainRingCount;
            if (hasExplicitIndices) {
                indices = parseIndices(args.get("triangleIndices"), positions.size());
                autoTriangulated = false;
                constrainedEdgeCount = 0;
                domainRingCount = 0;
            } else {
                final List<int[]> constraints = new ArrayList<>();
                if (hasConstrainedEdges) {
                    constraints.addAll(parseConstrainedEdges(args.get("constrainedEdges"), positions.size()));
                }
                if (hasPolylines) {
                    constraints.addAll(parsePolylinesAsEdges(args.get("polylines"), positions.size()));
                }
                final List<int[]> domainRings =
                        hasDomainRings ? parseDomainRings(args.get("domainRings"), positions.size()) : List.of();
                // Enforce every domain-ring boundary edge before domain clipping removes outside triangles.
                for (int[] ring : domainRings) {
                    for (int i = 0; i < ring.length; i++) {
                        constraints.add(new int[] {ring[i], ring[(i + 1) % ring.length]});
                    }
                }
                if (constraints.size() > MAX_CONSTRAINED_EDGES) {
                    throw new IllegalArgumentException(
                            "Total constrained edges exceed limit of " + MAX_CONSTRAINED_EDGES);
                }
                final ConstrainedDelaunay.Result triangulated =
                        ConstrainedDelaunay.triangulate(positions, constraints, null, domainRings);
                if (triangulated.triangleIndices().isEmpty()) {
                    throw new IllegalArgumentException("Points are collinear or degenerate and produced no triangles");
                }
                indices = triangulated.triangleIndices();
                autoTriangulated = true;
                constrainedEdgeCount = constraints.size();
                domainRingCount = domainRings.size();
            }
            final ArtMeshGeometry nextGeometry = new ArtMeshGeometry(positions, uvs, indices);
            drawable.replaceGeometry(nextGeometry);
            final var out = new LinkedHashMap<String, Object>();
            out.put("ok", true);
            out.put("artMeshId", artMeshId);
            out.put("vertexCount", positions.size());
            out.put("triangleCount", indices.size() / TRIANGLE_STRIDE);
            out.put("uvProjected", uvProjected);
            out.put("autoTriangulated", autoTriangulated);
            out.put("constrainedEdgeCount", constrainedEdgeCount);
            out.put("domainRingCount", domainRingCount);
            return envelope(out);
        } catch (RuntimeException failure) {
            return envelope(Map.of("ok", false, "error", errorCode(failure)));
        }
    }

    private Map<String, Object> autoMesh(final Map<String, Object> args) {
        try {
            for (String key : args.keySet()) {
                if (!AUTO_MESH_ARGS.contains(key)) {
                    throw new IllegalArgumentException("Unexpected argument: " + key);
                }
            }
            final String preset = args.containsKey("preset")
                    ? McpDomainSupport.text(args.get("preset"), MAX_PRESET_LENGTH)
                    : PRESET_STANDARD;
            if (!SUPPORTED_PRESETS.contains(preset)) {
                throw new IllegalArgumentException("Unsupported preset: " + preset);
            }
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
                        if (!drawable.autoGenerateMesh(preset)) {
                            counts[1]++;
                            continue;
                        }
                        final ArtMeshGeometry updated = drawable.geometry();
                        counts[0]++;
                        if (preview.size() < MAX_REPORTED_MESH_ROWS) {
                            preview.add(Map.of(
                                    "artMeshId",
                                    drawable.id().value(),
                                    "vertexCount",
                                    updated.positions().size(),
                                    "triangleCount",
                                    updated.triangleIndices().size() / 3));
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

    /** Fits an affine (x, y) -> (u, v) mapping from three non-collinear source vertices. */
    static List<Point2> projectUvsFromExisting(final ArtMeshGeometry existing, final List<Point2> targetPositions) {
        final McpArtMeshTextureInspector.Affine2x3 canvasToUv = McpArtMeshTextureInspector.fitCanvasToUv(existing);
        final var result = new ArrayList<Point2>(targetPositions.size());
        for (Point2 p : targetPositions) {
            result.add(canvasToUv.map(p.x(), p.y()));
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
                || list.size() % TRIANGLE_STRIDE != 0) {
            throw new IllegalArgumentException("triangleIndices must be a non-empty multiple of 3");
        }
        final var indices = new ArrayList<Integer>(list.size());
        for (Object item : list) {
            indices.add(parseVertexIndex(item, vertexCount, "Triangle index"));
        }
        return indices;
    }

    private static List<int[]> parseConstrainedEdges(final Object raw, final int vertexCount) {
        if (!(raw instanceof List<?> list) || list.size() > MAX_CONSTRAINED_EDGES) {
            throw new IllegalArgumentException("constrainedEdges must be a list of [u, v] index pairs");
        }
        final var edges = new ArrayList<int[]>(list.size());
        for (Object item : list) {
            if (!(item instanceof List<?> pair) || pair.size() != EDGE_ENDPOINT_COUNT) {
                throw new IllegalArgumentException("Each constrained edge must contain exactly 2 vertex indices");
            }
            final int u = parseVertexIndex(pair.get(0), vertexCount, "Constrained edge index");
            final int v = parseVertexIndex(pair.get(1), vertexCount, "Constrained edge index");
            if (u == v) {
                throw new IllegalArgumentException("Constrained edge endpoints must be distinct");
            }
            edges.add(new int[] {u, v});
        }
        return edges;
    }

    private static List<int[]> parsePolylinesAsEdges(final Object raw, final int vertexCount) {
        if (!(raw instanceof List<?> list) || list.size() > MAX_POLYLINES) {
            throw new IllegalArgumentException("polylines must be a list of vertex index chains");
        }
        final var edges = new ArrayList<int[]>();
        for (Object item : list) {
            if (!(item instanceof List<?> chain)
                    || chain.size() < MIN_POLYLINE_VERTICES
                    || chain.size() > MAX_VERTICES) {
                throw new IllegalArgumentException("Each polyline must contain at least 2 vertex indices");
            }
            int prev = parseVertexIndex(chain.get(0), vertexCount, "Polyline index");
            for (int i = 1; i < chain.size(); i++) {
                final int cur = parseVertexIndex(chain.get(i), vertexCount, "Polyline index");
                if (cur == prev) {
                    throw new IllegalArgumentException("Consecutive polyline indices must be distinct");
                }
                edges.add(new int[] {prev, cur});
                prev = cur;
            }
        }
        return edges;
    }

    private static List<int[]> parseDomainRings(final Object raw, final int vertexCount) {
        if (!(raw instanceof List<?> list) || list.size() > MAX_DOMAIN_RINGS) {
            throw new IllegalArgumentException("domainRings must be a list of closed vertex index loops");
        }
        final var rings = new ArrayList<int[]>(list.size());
        for (Object item : list) {
            if (!(item instanceof List<?> loop) || loop.size() < MIN_RING_VERTICES || loop.size() > MAX_VERTICES) {
                throw new IllegalArgumentException("Each domainRing must contain at least 3 vertex indices");
            }
            final int[] ring = new int[loop.size()];
            for (int i = 0; i < loop.size(); i++) {
                ring[i] = parseVertexIndex(loop.get(i), vertexCount, "Domain ring index");
            }
            for (int i = 0; i < ring.length; i++) {
                if (ring[i] == ring[(i + 1) % ring.length]) {
                    throw new IllegalArgumentException("Consecutive domainRing indices must be distinct");
                }
            }
            rings.add(ring);
        }
        return rings;
    }

    private static int parseVertexIndex(final Object raw, final int vertexCount, final String label) {
        if (!(raw instanceof Number n)) {
            throw new IllegalArgumentException(label + " must be an integer");
        }
        final int idx;
        try {
            idx = new java.math.BigDecimal(n.toString()).intValueExact();
        } catch (NumberFormatException | ArithmeticException failure) {
            throw new IllegalArgumentException(label + " must be an exact integer", failure);
        }
        if (idx < 0 || idx >= vertexCount) {
            throw new IllegalArgumentException(label + " out of bounds: " + idx);
        }
        return idx;
    }

    private static int parseOptionalInt(
            final Object raw, final int defaultValue, final int min, final int max, final String name) {
        if (raw == null) {
            return defaultValue;
        }
        if (!(raw instanceof Number n)) {
            throw new IllegalArgumentException(name + " must be an integer");
        }
        final int value;
        try {
            value = new java.math.BigDecimal(n.toString()).intValueExact();
        } catch (NumberFormatException | ArithmeticException failure) {
            throw new IllegalArgumentException(name + " must be an exact integer", failure);
        }
        if (value < min || value > max) {
            throw new IllegalArgumentException(name + " must be between " + min + " and " + max);
        }
        return value;
    }

    private static boolean parseOptionalBoolean(final Object raw, final boolean defaultValue, final String name) {
        if (raw == null) {
            return defaultValue;
        }
        if (!(raw instanceof Boolean b)) {
            throw new IllegalArgumentException(name + " must be a boolean");
        }
        return b;
    }

    private static double parseOptionalDouble(
            final Object raw, final double defaultValue, final double min, final double max, final String name) {
        if (raw == null) {
            return defaultValue;
        }
        if (!(raw instanceof Number n)) {
            throw new IllegalArgumentException(name + " must be a finite number");
        }
        final double value = n.doubleValue();
        if (!Double.isFinite(value) || value < min || value > max) {
            throw new IllegalArgumentException(name + " must be between " + min + " and " + max);
        }
        return value;
    }

    private static Map<String, Object> imageEnvelope(final Map<String, Object> output, final String pngBase64) {
        final Map<String, Object> safe = McpJsonSupport.encodable(output);
        final var content = new ArrayList<Map<String, Object>>();
        content.add(Map.of("type", "text", "text", Json.stringify(safe)));
        if (pngBase64 != null) {
            content.add(Map.of("type", "image", "mimeType", "image/png", "data", pngBase64));
        }
        return Map.of(
                "content",
                List.copyOf(content),
                "structuredContent",
                safe,
                "isError",
                !Boolean.TRUE.equals(output.get("ok")));
    }

    private static List<String> parseStringList(final Object raw, final int maxItems) {
        if (!(raw instanceof List<?> list) || list.isEmpty() || list.size() > maxItems) {
            throw new IllegalArgumentException("Expected non-empty string list");
        }
        final var result = new ArrayList<String>(list.size());
        for (Object item : list) {
            result.add(McpDomainSupport.text(item, MAX_ID_LENGTH));
        }
        return result;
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

    private static Map<String, Object> inspectTextureDefinition() {
        final var props = new LinkedHashMap<String, Object>();
        props.put("artMeshId", Map.of("type", "string", "minLength", 1, "maxLength", MAX_ID_LENGTH));
        props.put(
                "maxDimension",
                Map.of(
                        "type",
                        "integer",
                        "minimum",
                        McpArtMeshTextureInspector.MIN_IMAGE_DIMENSION,
                        "maximum",
                        McpArtMeshTextureInspector.MAX_IMAGE_DIMENSION));
        props.put(
                "paddingPixels",
                Map.of("type", "integer", "minimum", 0, "maximum", McpArtMeshTextureInspector.MAX_PADDING_PIXELS));
        props.put("fullTexture", Map.of("type", "boolean"));
        props.put("overlayMesh", Map.of("type", "boolean"));
        props.put("includeContours", Map.of("type", "boolean"));
        props.put(
                "alphaThreshold",
                Map.of(
                        "type",
                        "integer",
                        "minimum",
                        McpArtMeshTextureInspector.MIN_ALPHA_THRESHOLD,
                        "maximum",
                        McpArtMeshTextureInspector.MAX_ALPHA_THRESHOLD));
        props.put(
                "contourTolerancePx",
                Map.of(
                        "type",
                        "number",
                        "minimum",
                        McpArtMeshTextureInspector.MIN_CONTOUR_TOLERANCE_PX,
                        "maximum",
                        McpArtMeshTextureInspector.MAX_CONTOUR_TOLERANCE_PX));
        final var input = Map.of(
                "type", "object", "properties", props, "required", List.of("artMeshId"), "additionalProperties", false);

        final var point = object(Map.of("x", Map.of("type", "number"), "y", Map.of("type", "number")));
        final var bounds = object(Map.of(
                "minX",
                Map.of("type", "number"),
                "minY",
                Map.of("type", "number"),
                "maxX",
                Map.of("type", "number"),
                "maxY",
                Map.of("type", "number")));
        final var nullableBounds = Map.of("oneOf", List.of(bounds, Map.of("type", "null")));
        final var affine = array(Map.of("type", "number"), AFFINE_ELEMENTS, AFFINE_ELEMENTS);
        final var crop = object(Map.of(
                "x",
                Map.of("type", "integer", "minimum", 0),
                "y",
                Map.of("type", "integer", "minimum", 0),
                "width",
                Map.of("type", "integer", "minimum", 1),
                "height",
                Map.of("type", "integer", "minimum", 1)));
        final var transforms = object(Map.of(
                "imagePixelToCanvas",
                affine,
                "canvasToImagePixel",
                affine,
                "canvasToUv",
                affine,
                "uvToCanvas",
                affine));
        final var currentMesh = object(Map.of(
                "vertexCount",
                Map.of("type", "integer", "minimum", 0),
                "triangleCount",
                Map.of("type", "integer", "minimum", 0)));
        final var contour = object(Map.of(
                "kind",
                Map.of("enum", List.of("outer", "hole")),
                "canvasPoints",
                array(point, MIN_RING_VERTICES, McpArtMeshTextureInspector.MAX_TOTAL_CONTOUR_POINTS),
                "imagePoints",
                array(point, MIN_RING_VERTICES, McpArtMeshTextureInspector.MAX_TOTAL_CONTOUR_POINTS)));

        final var okFields = new LinkedHashMap<String, Object>();
        okFields.put("ok", Map.of("const", true));
        okFields.put("artMeshId", Map.of("type", "string", "minLength", 1, "maxLength", MAX_ID_LENGTH));
        okFields.put("textureWidth", Map.of("type", "integer", "minimum", 1));
        okFields.put("textureHeight", Map.of("type", "integer", "minimum", 1));
        okFields.put("imageWidth", Map.of("type", "integer", "minimum", 1));
        okFields.put("imageHeight", Map.of("type", "integer", "minimum", 1));
        okFields.put("crop", crop);
        okFields.put("scale", Map.of("type", "number"));
        okFields.put("overlayMesh", Map.of("type", "boolean"));
        okFields.put("meshBoundsCanvas", bounds);
        okFields.put("opaqueBoundsCanvas", nullableBounds);
        okFields.put("opaqueBoundsImage", nullableBounds);
        okFields.put("transforms", transforms);
        okFields.put("currentMesh", currentMesh);
        okFields.put("contours", array(contour, 0, McpArtMeshTextureInspector.MAX_CONTOURS));

        final var output = Map.of(
                "oneOf",
                List.of(
                        object(okFields),
                        object(Map.of(
                                "ok",
                                Map.of("const", false),
                                "error",
                                Map.of("type", "string", "minLength", 1, "maxLength", MAX_ERROR_LENGTH)))));
        return Map.of(
                "name",
                INSPECT_TEXTURE,
                "title",
                "Inspect ArtMesh texture, coordinates, and alpha contours",
                "description",
                "Returns the ArtMesh's cropped PNG texture (optional wireframe overlay via overlayMesh=true), exact 2x3 coordinate affines (imagePixelToCanvas, canvasToImagePixel, canvasToUv, uvToCanvas), opaque bounds, and simplified alpha-silhouette contours in canvas and image pixel space for custom vertex and edge placement.",
                "inputSchema",
                input,
                "outputSchema",
                output,
                "annotations",
                Map.of("readOnlyHint", true, "destructiveHint", false, "idempotentHint", true, "openWorldHint", false));
    }

    private static Map<String, Object> replaceGeometryDefinition() {
        final var point = object(Map.of("x", Map.of("type", "number"), "y", Map.of("type", "number")));
        final var nonNegInt = Map.<String, Object>of("type", "integer", "minimum", 0);
        final var edgePair = array(nonNegInt, EDGE_ENDPOINT_COUNT, EDGE_ENDPOINT_COUNT);
        final var polyline = array(nonNegInt, MIN_POLYLINE_VERTICES, MAX_VERTICES);
        final var ring = array(nonNegInt, MIN_RING_VERTICES, MAX_VERTICES);
        final var props = new LinkedHashMap<String, Object>();
        props.put("artMeshId", Map.of("type", "string", "minLength", 1, "maxLength", MAX_ID_LENGTH));
        props.put("positions", array(point, MIN_VERTICES, MAX_VERTICES));
        props.put("uvs", array(point, MIN_VERTICES, MAX_VERTICES));
        props.put("triangleIndices", array(nonNegInt, MIN_VERTICES, MAX_TRIANGLES_INDICES));
        props.put("constrainedEdges", array(edgePair, 0, MAX_CONSTRAINED_EDGES));
        props.put("polylines", array(polyline, 0, MAX_POLYLINES));
        props.put("domainRings", array(ring, 0, MAX_DOMAIN_RINGS));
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
        okFields.put("artMeshId", Map.of("type", "string", "minLength", 1, "maxLength", MAX_ID_LENGTH));
        okFields.put("vertexCount", Map.of("type", "integer", "minimum", 0));
        okFields.put("triangleCount", Map.of("type", "integer", "minimum", 0));
        okFields.put("uvProjected", Map.of("type", "boolean"));
        okFields.put("autoTriangulated", Map.of("type", "boolean"));
        okFields.put("constrainedEdgeCount", Map.of("type", "integer", "minimum", 0));
        okFields.put("domainRingCount", Map.of("type", "integer", "minimum", 0));
        final var output = Map.of(
                "oneOf",
                List.of(
                        object(okFields),
                        object(Map.of(
                                "ok",
                                Map.of("const", false),
                                "error",
                                Map.of("type", "string", "minLength", 1, "maxLength", MAX_ERROR_LENGTH)))));
        return Map.of(
                "name",
                REPLACE_GEOMETRY,
                "title",
                "Replace existing ArtMesh geometry (LLM self-meshing)",
                "description",
                "Replace an existing ArtMesh's vertex positions, UVs, and triangle topology in one Undo step. Omit uvs to project UVs automatically from the existing mesh's affine transform. Omit triangleIndices to run Constrained Delaunay Triangulation automatically, optionally enforcing constrainedEdges ([u,v] pairs), polylines (ordered vertex chains), and domainRings (closed outer/hole boundary loops that clip outside triangles).",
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
        props.put("preset", Map.of("enum", SUPPORTED_PRESETS));
        props.put(
                "artMeshIds",
                array(Map.of("type", "string", "minLength", 1, "maxLength", MAX_ID_LENGTH), 1, MAX_EXPLICIT_TARGETS));
        props.put(
                "partIds",
                array(Map.of("type", "string", "minLength", 1, "maxLength", MAX_ID_LENGTH), 1, MAX_EXPLICIT_TARGETS));
        props.put("includeDescendantParts", Map.of("type", "boolean"));
        props.put("applyToAll", Map.of("type", "boolean"));
        final var input =
                Map.of("type", "object", "properties", props, "required", List.of(), "additionalProperties", false);
        final var meshRow = object(Map.of(
                "artMeshId",
                Map.of("type", "string", "minLength", 1, "maxLength", MAX_ID_LENGTH),
                "vertexCount",
                Map.of("type", "integer", "minimum", 0),
                "triangleCount",
                Map.of("type", "integer", "minimum", 0)));
        final var okFields = new LinkedHashMap<String, Object>();
        okFields.put("ok", Map.of("const", true));
        okFields.put("preset", Map.of("enum", SUPPORTED_PRESETS));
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
                                Map.of("type", "string", "minLength", 1, "maxLength", MAX_ERROR_LENGTH)))));
        return Map.of(
                "name",
                AUTO_MESH,
                "title",
                "Run native Cubism Auto-Mesh generator in batch",
                "description",
                "Invoke Cubism's native texture-contour Auto-Mesh generator for specified artMeshIds, partIds (with optional descendants), or all ArtMeshes (applyToAll=true) using light, standard, heavy, or deformation presets.",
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
